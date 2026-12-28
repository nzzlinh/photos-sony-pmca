package org.bostwickenator.googlephotos;

import android.Manifest;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiManager;
import android.os.AsyncTask;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Debug;
import android.os.Build;
import android.os.StatFs;
import android.os.SystemClock;
import android.os.PowerManager;
import android.util.Base64;
import android.view.KeyEvent;
import android.view.Window;
import android.view.WindowManager;
import android.net.Uri;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import com.github.ma1co.pmcademo.app.BaseActivity;
import com.github.ma1co.pmcademo.app.Logger;
import com.sony.scalar.sysutil.ScalarInput;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Bundled presentation adapter. Existing authentication, transport and persistence are reused. */
public class MainActivity extends BaseActivity {
    private static final String PAGE = "file:///android_asset/ui/index.html";
    private WebView web;
    private final List<File> photos = new ArrayList<>();
    private final Set<File> newPhotos = new HashSet<>();
    private UploadTask upload;
    private UploadTask retryUpload;
    private boolean uploadAfterSignIn;
    private boolean signInNeeded;
    /** The last completed scan, before the RAW setting is applied; null until the user has scanned. */
    private List<File> library;
    private Set<File> latestDay = new HashSet<>();
    private java.util.Map<File, String> days = new java.util.HashMap<>();
    private String photoDate = "";
    private boolean libraryRaw;
    private boolean libraryVideos;
    private int libraryUploaded;
    private ScanTask scanner;
    private boolean loaded;
    private boolean destroyed;
    private boolean permissionAsked;
    private boolean foreground;
    private WifiKeeper wifiKeeper;
    private PowerManager.WakeLock awake;
    private boolean wakeLockDenied;
    private Boolean autoPowerOff;
    private final ExecutorService thumbnailWorker = Executors.newSingleThreadExecutor();
    private Future<?> thumbnailJob;
    private static final int THUMBNAIL_ROW = 6;
    private final Thumbnails thumbnails = new Thumbnails(); // Thumbnail worker only.
    private int thumbnailRequest = -1;
    private long thumbnailsRequested;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        wifiKeeper = new WifiKeeper(this, new Runnable() {
            @Override public void run() {
                try { send("network", new JSONObject().put("wifi", connected())); }
                catch (Exception e) { Logger.error("Unable to update Wi-Fi status"); }
            }
        });
        awake = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK, "STGUploader:active");
        awake.setReferenceCounted(false);
        web = new WebView(this) {
            @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
                super.onSizeChanged(width, height, oldWidth, oldHeight);
                post(new Runnable() { @Override public void run() { resizeUi(); } });
            }
        };
        web.setBackgroundColor(0xff121214);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setUseWideViewPort(false);
        web.getSettings().setLoadWithOverviewMode(false);
        web.getSettings().setSupportZoom(false);
        // URL callbacks avoid the reflection exposure of pre-17 JavaScript interfaces.
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                Uri uri = Uri.parse(url);
                if (loaded && "stg".equals(uri.getScheme()) && "action".equals(uri.getHost())) {
                    new UiBridge().action(uri.getQueryParameter("name"), uri.getQueryParameter("argument"));
                }
                return !PAGE.equals(url);
            }
            @Override public void onPageFinished(WebView view, String url) {
                if (PAGE.equals(url)) {
                    loaded = true;
                    resizeUi();
                    sendDevice();
                }
            }
        });
        setContentView(web);
        web.loadUrl(PAGE);
        web.requestFocus();
    }

    private void resizeUi() {
        if (!loaded || destroyed || web.getWidth() <= 0 || web.getHeight() <= 0) return;
        // WebView's page scale converts physical pixels to CSS pixels on API 10.
        float scale = web.getScale();
        if (scale <= 0) return;
        Logger.info("UI viewport: " + web.getWidth() + "x" + web.getHeight() + " scale=" + scale);
        web.loadUrl("javascript:STG.resize(" + (web.getWidth() / scale) + "," + (web.getHeight() / scale) + ")");
    }

    private void send(String method, JSONObject value) {
        if (loaded && !destroyed) web.loadUrl("javascript:STG." + method + "(" +
                value.toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029") + ")");
    }
    private void status(String stage, String detail, int completed, int total, String filename, long bytes, long started) {
        try {
            send("progress", new JSONObject().put("stage", stage).put("detail", detail)
                    .put("completed", completed).put("total", total).put("filename", filename)
                    .put("transferred", upload == null ? completed : upload.transferred)
                    .put("retryAvailable", "error".equals(stage) && retryUpload != null)
                    .put("signIn", "error".equals(stage) && signInNeeded)
                    .put("fileProgress", upload == null ? 0 : upload.fileProgress)
                    .put("bytes", bytes).put("seconds", Math.max(1, (SystemClock.elapsedRealtime() - started) / 1000)));
        } catch (Exception e) { Logger.error("Unable to update upload display"); }
    }
    private boolean connected() {
        ConnectivityManager manager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        NetworkInfo info = manager.getActiveNetworkInfo();
        return info != null && info.isConnected();
    }
    /** Scans only when asked: reading a full card is slow and competes with the camera for it. */
    private void scan() {
        if (scanner != null || upload != null || destroyed || !foreground) return;
        cancelThumbnails();
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            if (!permissionAsked) {
                permissionAsked = true;
                requestPermissions(new String[] {Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
            } else send("storageDenied", new JSONObject());
            return;
        }
        sendScanning("Finding photos…");
        scanner = new ScanTask();
        scanner.execute();
    }
    private void stopScan() { if (scanner != null) scanner.control.stop(); }
    private void sendScanning(String detail) {
        try { send("scanning", new JSONObject().put("detail", detail)); }
        catch (Exception e) { Logger.error("Unable to update scan display"); }
    }

    private class ScanTask extends AsyncTask<Void, String, Boolean> {
        final ScanControl control = new ScanControl() {
            @Override void progress(String detail) { publishProgress(detail); }
        };
        private final boolean videos = SettingsStore.getSettingsStore().getBoolean(SettingsActivity.SETTING_UPLOAD_VIDEOS, false);
        private List<File> files;
        private PhotoDates dates;
        @Override protected Boolean doInBackground(Void... args) {
            long started = SystemClock.elapsedRealtime();
            try {
                AppInit.initApp();
                // The date index moved to the card; the old copies only take up scarce internal storage.
                new File(getFilesDir(), "photo-dates.idx").delete();
                new File(getFilesDir(), "photo-dates.idx.tmp").delete();
                File[] oldThumbnails = new File(getCacheDir(), "stg-thumbnails").listFiles();
                if (oldThumbnails != null) for (File file : oldThumbnails) file.delete();
                files = FilesystemScanner.scan(android.os.Environment.getExternalStorageDirectory(), videos, control);
                long listed = SystemClock.elapsedRealtime();
                publishProgress(files.size() + " photos found");
                dates = PhotoDates.read(MainActivity.this, files, control);
                UploadRecordDatabase.getInstance();
                control.check();
                Logger.info("Scan: files=" + files.size() + " listingMs=" + (listed - started)
                        + " totalMs=" + (SystemClock.elapsedRealtime() - started));
                return true;
            } catch (java.io.InterruptedIOException stopped) {
                Logger.info("Scan: stopped ms=" + (SystemClock.elapsedRealtime() - started));
            } catch (Exception e) { Logger.error("Scan failed: " + e.getClass().getSimpleName()); }
            return false;
        }
        @Override protected void onProgressUpdate(String... detail) {
            if (scanner == this && foreground) sendScanning(detail[detail.length - 1]);
        }
        @Override protected void onPostExecute(Boolean complete) {
            scanner = null;
            if (destroyed) return;
            if (complete) {
                library = files;
                libraryVideos = videos;
                latestDay = dates.latestDay;
                days = dates.days;
                photoDate = dates.latest.isEmpty() ? "" : dates.latest.substring(0, 10);
            }
            publishLibrary();
        }
    }

    /** Shows the last scan with the current RAW setting and upload history, without touching the photos again. */
    private void publishLibrary() {
        SettingsStore settings = SettingsStore.getSettingsStore();
        if (library != null && libraryVideos != settings.getBoolean(SettingsActivity.SETTING_UPLOAD_VIDEOS, false)) library = null;
        photos.clear();
        newPhotos.clear();
        if (library == null) {
            latestDay = new HashSet<>();
            days = new java.util.HashMap<>();
            send("unscanned", new JSONObject());
            sendDevice();
            return;
        }
        try {
            UploadRecordDatabase history = UploadRecordDatabase.getInstance();
            libraryRaw = settings.getBoolean(SettingsActivity.SETTING_UPLOAD_RAW, true);
            libraryUploaded = history.getUploadedCount();
            // One string per property keeps thousands of photos small enough for the camera's WebView.
            StringBuilder names = new StringBuilder(library.size() * 14), flags = new StringBuilder(library.size());
            List<String> shownDays = new ArrayList<>(library.size());
            for (File file : library) {
                if (!libraryRaw && FilesystemScanner.isRaw(file)) continue;
                boolean uploaded = history.contains(file);
                if (!photos.isEmpty()) names.append('/');
                names.append(file.getName());
                flags.append((char) ('0' + (uploaded ? 1 : 0) + (latestDay.contains(file) ? 2 : 0)));
                shownDays.add(days.get(file));
                photos.add(file);
                if (!uploaded) newPhotos.add(file);
            }
            send("library", new JSONObject().put("names", names.toString()).put("flags", flags.toString())
                    .put("days", PhotoDates.runs(shownDays)).put("photoDate", photoDate));
            sendDevice();
        } catch (Exception e) { status("error", "Unable to read camera storage", 0, 0, "", 0, SystemClock.elapsedRealtime()); }
    }
    private void sendDevice() {
        try {
            SettingsStore settings = SettingsStore.getSettingsStore();
            JSONObject data = new JSONObject().put("raw", settings.getBoolean(SettingsActivity.SETTING_UPLOAD_RAW, true))
                    .put("keepAlive", settings.getBoolean("wifi_keep_alive", true)).put("wifi", connected())
                    .put("signedIn", AuthenticationManager.signedIn());
            StatFs storage = new StatFs(android.os.Environment.getExternalStorageDirectory().getPath());
            data.put("freeGb", (double) storage.getAvailableBlocks() * storage.getBlockSize() / 1073741824.0);
            Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int level = battery == null ? -1 : battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = battery == null ? -1 : battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            data.put("battery", level < 0 || scale <= 0 ? -1 : level * 100 / scale);
            send("device", data);
        } catch (Exception e) { Logger.error("Unable to update camera status"); }
    }

    public final class UiBridge {
        public void action(final String name, final String argument) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    if (destroyed) return;
                    if ("thumbnails".equals(name)) {
                        loadThumbnails(argument);
                    } else if ("thumbnailsShown".equals(name)) {
                        Logger.info("Thumbnails: shownMs=" + (SystemClock.elapsedRealtime() - thumbnailsRequested));
                    } else if ("cancelThumbnails".equals(name)) {
                        cancelThumbnails();
                    } else if ("cancel".equals(name)) {
                        if (upload != null) {
                            upload.stopRequested = true;
                            status("stopping", "Stopping after the current request...", upload.completed,
                                    upload.batch.size(), "", upload.bytes, upload.started);
                        }
                    } else if ("exit".equals(name)) {
                        if (upload == null) finish();
                    } else if ("scan".equals(name)) {
                        scan();
                    } else if ("stopScan".equals(name)) {
                        stopScan();
                    } else if ("retryUpload".equals(name)) {
                        retryUpload();
                    } else if ("raw".equals(name) || "keepAlive".equals(name)) {
                        if (upload != null || scanner != null) return;
                        SettingsStore settings = SettingsStore.getSettingsStore();
                        String key = "raw".equals(name) ? SettingsActivity.SETTING_UPLOAD_RAW : "wifi_keep_alive";
                        settings.putBoolean(key, !settings.getBoolean(key, true));
                        updateConnection();
                        if ("raw".equals(name)) publishLibrary(); else sendDevice();
                    } else if ("signin".equals(name)) {
                        if (upload != null || scanner != null) return;
                        if (AuthenticationManager.signedIn()) accountDialog();
                        else signIn(retryUpload != null);
                    } else if ("legacySettings".equals(name)) {
                        if (upload == null) startActivity(new Intent(MainActivity.this, SettingsActivity.class));
                    } else if ("wifi".equals(name)) {
                        if (upload == null) {
                            try { startActivity(new Intent("com.sony.scalar.app.wifisettings.WifiSettings")); }
                            catch (android.content.ActivityNotFoundException e) {
                                startActivity(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS));
                            }
                        }
                    } else if ("upload".equals(name) && upload == null && scanner == null) {
                        List<File> batch = new ArrayList<>();
                        if ("today".equals(argument)) {
                            for (File file : photos) if (newPhotos.contains(file) && latestDay.contains(file)) batch.add(file);
                        } else {
                            try {
                                JSONArray ids = new JSONArray(argument);
                                Set<Integer> seen = new HashSet<>();
                                for (int i = 0; i < ids.length(); i++) {
                                    int id = ids.getInt(i);
                                    if (id < 0 || id >= photos.size()) return;
                                    if (seen.add(id)) batch.add(photos.get(id));
                                }
                            } catch (Exception e) { return; }
                        }
                        if (batch.isEmpty()) { status("error", "No photos selected", 0, 0, "", 0, SystemClock.elapsedRealtime()); return; }
                        cancelThumbnails();
                        if (!AuthenticationManager.signedIn()) {
                            // Continues by itself after signing in.
                            retryUpload = new UploadTask(batch);
                            signIn(true);
                            return;
                        }
                        retryUpload = null;
                        upload = new UploadTask(batch);
                        upload.execute();
                    }
                }
            });
        }
    }

    private void cancelThumbnails() {
        thumbnailRequest = -1;
        if (thumbnailJob != null) thumbnailJob.cancel(true);
        thumbnailJob = null;
    }

    private void retryUpload() {
        if (upload != null || scanner != null || retryUpload == null || !foreground) return;
        UploadTask previous = retryUpload;
        retryUpload = null;
        cancelThumbnails();
        upload = new UploadTask(previous);
        upload.execute();
    }
    private void signIn(boolean thenUpload) {
        uploadAfterSignIn = thenUpload;
        startActivityForResult(new Intent(this, SignInActivity.class), 2);
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != 2) return;
        if (result != RESULT_OK) {
            uploadAfterSignIn = false;
            retryUpload = null;
        }
    }
    private void accountDialog() {
        new AlertDialog.Builder(this).setTitle("Google account")
                .setMessage("This camera is signed in to Google Photos.")
                .setPositiveButton("Close", null)
                .setNeutralButton("Change account", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { signIn(false); }
                })
                .setNegativeButton("Sign out", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        try { AuthenticationManager.signOut(); }
                        catch (java.io.IOException e) { Logger.error("Sign-in: unable to sign out"); }
                        retryUpload = null;
                        sendDevice();
                    }
                }).show();
    }

    private void loadThumbnails(String argument) {
        if (scanner != null || !foreground) return;
        final int request;
        final Map<Integer, File> page, ahead;
        try {
            JSONObject data = new JSONObject(argument);
            request = data.getInt("request");
            page = thumbnailFiles(data.getJSONArray("ids"));
            ahead = thumbnailFiles(data.optJSONArray("ahead"));
            if (request < 0) return;
            if (upload != null && (upload.stopRequested || page.size() != 1 || !ahead.isEmpty() ||
                    !upload.batch.contains(page.values().iterator().next()))) return;
        } catch (Exception invalid) { return; }
        cancelThumbnails();
        thumbnailRequest = request;
        thumbnailJob = thumbnailWorker.submit(new Runnable() {
            @Override public void run() {
                readThumbnails(request, page, "Thumbnails: ");
                // Opening a file in a large folder takes the camera about 180 ms: do it before the page is turned.
                readThumbnails(request, ahead, "Thumbnails ahead: ");
            }
        });
    }
    private Map<Integer, File> thumbnailFiles(JSONArray ids) throws Exception {
        Map<Integer, File> files = new LinkedHashMap<>();
        if (ids == null) return files;
        if (ids.length() > 18) throw new IllegalArgumentException();
        for (int i = 0; i < ids.length(); i++) files.put(ids.getInt(i), photos.get(ids.getInt(i)));
        return files;
    }
    private void readThumbnails(int request, Map<Integer, File> files, String label) {
        if (files.isEmpty()) return;
        long started = SystemClock.elapsedRealtime(), cpu = Debug.threadCpuTimeNanos(), encoding = 0;
        int loadedCount = 0, position = 0;
        JSONArray previews = new JSONArray();
        thumbnails.openNanos = thumbnails.readNanos = 0;
        for (Map.Entry<Integer, File> entry : files.entrySet()) {
            if (Thread.currentThread().isInterrupted()) return;
            try {
                byte[] preview = FilesystemScanner.isFileAVideo(entry.getValue()) ? null : thumbnails.read(entry.getValue());
                if (preview != null) { // Otherwise the file name stays visible.
                    long before = System.nanoTime();
                    previews.put(new JSONObject().put("id", entry.getKey()).put("url", "data:image/jpeg;base64,"
                            + Base64.encodeToString(preview, Base64.NO_WRAP)));
                    encoding += System.nanoTime() - before;
                    loadedCount++;
                }
            } catch (Exception unavailable) { /* The file name stays visible. */ }
            if (++position % THUMBNAIL_ROW == 0 || position == files.size()) {
                if (previews.length() > 0) sendThumbnails(request, previews, started);
                previews = new JSONArray();
            }
        }
        Logger.info(label + "loaded=" + loadedCount + " requested=" + files.size()
                + " totalMs=" + (SystemClock.elapsedRealtime() - started) + " openMs=" + thumbnails.openNanos / 1000000
                + " readMs=" + thumbnails.readNanos / 1000000 + " encodeMs=" + encoding / 1000000
                + " cpuMs=" + (Debug.threadCpuTimeNanos() - cpu) / 1000000);
    }
    /** One gallery row at a time: each message costs a repaint, but the first pictures should not wait for the last. */
    private void sendThumbnails(final int request, final JSONArray previews, final long started) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (thumbnailRequest != request || !foreground) return;
                thumbnailsRequested = started;
                try { send("thumbnails", new JSONObject().put("request", request).put("items", previews)); }
                catch (Exception e) { Logger.error("Unable to show thumbnails"); }
            }
        });
    }

    private class UploadTask extends AsyncTask<Void, JSONObject, Void> {
        private static final int MEDIA_BATCH_SIZE = 10;
        final List<File> batch;
        final Set<File> saved = new HashSet<>();
        final List<File> pendingFiles = new ArrayList<>();
        final List<String> pendingTokens = new ArrayList<>();
        final List<Long> pendingSizes = new ArrayList<>();
        boolean retrying;
        boolean mediaUncertain;
        /** Photos Google did not save, and the one to show. They stay unsaved, so a retry sends them again. */
        int rejected;
        String rejectedName, rejectedReason;
        volatile boolean stopRequested;
        int completed;
        int transferred;
        int fileProgress;
        long bytes;
        long started = SystemClock.elapsedRealtime();
        String error;
        boolean signIn;
        String stage = "Network";
        UploadTask(List<File> files) { batch = files; }
        UploadTask(UploadTask previous) {
            batch = new ArrayList<>(previous.batch);
            saved.addAll(previous.saved);
            pendingFiles.addAll(previous.pendingFiles);
            pendingTokens.addAll(previous.pendingTokens);
            pendingSizes.addAll(previous.pendingSizes);
            completed = previous.completed;
            transferred = previous.transferred;
            bytes = previous.bytes;
            retrying = true;
        }
        @Override protected void onPreExecute() {
            updateConnection();
            if (retrying) Logger.info("Upload retry: saved=" + completed + " queued=" + pendingTokens.size() + " total=" + batch.size());
            if (retrying) wifiKeeper.reconnect(); else wifiKeeper.refresh();
            status("connecting", retrying ? "Reconnecting Wi-Fi..." : "Checking network...",
                    completed, batch.size(), "", bytes, started);
        }
        private void report(String stage, String detail, File file) throws Exception {
            publishProgress(new JSONObject().put("stage", stage).put("detail", detail)
                    .put("completed", completed).put("transferred", transferred).put("total", batch.size())
                    .put("filename", file == null ? "" : file.getName()).put("photoId", file == null ? -1 : photos.indexOf(file))
                    .put("fileProgress", fileProgress).put("bytes", bytes).put("seconds", Math.max(1, (SystemClock.elapsedRealtime() - started) / 1000)));
        }
        private void confirmMediaBatch(GooglePhotosClient client, List<File> files, List<String> tokens,
                                       List<Long> sizes) throws Exception {
            if (tokens.isEmpty()) return;
            stage = tokens.size() == 1 ? "Saving photo" : "Saving photos";
            report("uploading", "Confirming " + tokens.size() + " photo" + (tokens.size() == 1 ? "" : "s"),
                    files.get(0));
            mediaUncertain = true;
            List<GooglePhotosClient.MediaResult> results = client.createMediaItems(new ArrayList<>(tokens));
            boolean uncertain = false, ends = false;
            boolean delete = SettingsStore.getSettingsStore().getBoolean(SettingsActivity.SETTING_DELETE_AFTER_UPLOAD, false);
            for (int i = 0; i < files.size(); i++) {
                File file = files.get(i);
                GooglePhotosClient.MediaResult result = results.get(i);
                if (result.problem != null) {
                    Logger.error("Photo not saved: " + file.getName() + ": " + result.problem);
                    if (rejected++ == 0 || result.ends && !ends) {
                        rejectedName = file.getName();
                        rejectedReason = result.problem;
                    }
                    transferred--;
                    uncertain |= result.uncertain;
                    ends |= result.ends;
                    continue;
                }
                // A photo that could not be deleted must still be remembered, or it is uploaded again.
                if (!delete || !file.delete()) UploadRecordDatabase.getInstance().addFile(file);
                saved.add(file);
                bytes += sizes.get(i);
                completed++;
                fileProgress = 0;
                report("uploading", "Uploaded " + completed + " of " + batch.size(), file);
            }
            files.clear();
            tokens.clear();
            sizes.clear();
            mediaUncertain = uncertain;
            if (ends) throw rejection();
        }
        private GooglePhotosClient.UploadFailure rejection() {
            stage = rejectedName;
            return new GooglePhotosClient.UploadFailure(rejectedReason + (rejected == 1 ? "" : " " + (rejected - 1) + " more not saved."));
        }
        /** Collects the token of a sent photo. Once the batch is ending, only an answer that is nearly here counts. */
        private void queue(GooglePhotosClient client, GooglePhotosClient.MediaUpload upload, File shown,
                           final boolean ending) throws Exception {
            final long deadline = SystemClock.elapsedRealtime() + 3000;
            String token = client.finishMedia(upload, new TransferControl(upload.file) {
                @Override public boolean isCancelled() {
                    return (ending || stopRequested) && SystemClock.elapsedRealtime() > deadline;
                }
                @Override public void recoverConnection() throws java.io.IOException {
                    if (ending) throw new java.io.InterruptedIOException("Upload stopped");
                    super.recoverConnection();
                }
            });
            pendingFiles.add(upload.file);
            pendingTokens.add(token);
            pendingSizes.add(upload.size);
            transferred++;
            if (upload.file.equals(shown)) fileProgress = 0;
            report("uploading", "Queued for media confirmation", shown);
        }
        /** After a Wi-Fi drop: how long to wait, how often to ask for a reconnect, and how long it must hold. */
        private static final int WIFI_WAIT = 60000, WIFI_CHECK = 10000, WIFI_STEADY = 3000;
        private class TransferControl implements GooglePhotosClient.UploadControl {
            private final File file;
            TransferControl(File file) { this.file = file; }
            @Override public boolean isCancelled() { return stopRequested; }
            @Override public void progress(long sent, long total, long elapsed) throws Exception {
                fileProgress = (int) (sent * 100 / total);
                report("uploading", String.format(java.util.Locale.US, "%d%% · %.2f MB/s", fileProgress,
                        sent * 1000.0 / Math.max(1, elapsed) / 1048576), file);
            }
            @Override public void recoverConnection() throws java.io.IOException {
                wifiKeeper.setTransferActive(false);
                try {
                    long started = SystemClock.elapsedRealtime(), now = started, connectedSince = -1, nextCheck = started;
                    boolean lost = false;
                    // After a drop Android still reports the old connection for a moment, so it must last.
                    while (!stopRequested && (connectedSince < 0 || now - connectedSince < WIFI_STEADY)) {
                        if (now - started > WIFI_WAIT) throw new GooglePhotosClient.UploadFailure("Wi-Fi disconnected. Reconnect and retry.");
                        if (now >= nextCheck) {
                            runOnUiThread(new Runnable() { @Override public void run() { wifiKeeper.refresh(); } });
                            nextCheck = now + WIFI_CHECK;
                        }
                        if (!connected()) {
                            connectedSince = -1;
                            if (!lost) try { report("uploading", "Waiting for Wi-Fi...", file); } catch (Exception ignored) {}
                            lost = true;
                        } else if (connectedSince < 0) connectedSince = now;
                        Thread.sleep(250);
                        now = SystemClock.elapsedRealtime();
                    }
                    if (stopRequested) throw new java.io.InterruptedIOException("Upload stopped");
                    if (lost) Logger.info("Upload phase: Wi-Fi back after ms=" + (now - started));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new java.io.InterruptedIOException("Upload stopped");
                } finally { wifiKeeper.setTransferActive(true); }
            }
        }
        @Override protected Void doInBackground(Void... args) {
            GooglePhotosClient client = null;
            ThreadTimes threads = null;
            try {
                if (!connected()) {
                    report("connecting", "Reconnecting Wi-Fi...", null);
                    long deadline = SystemClock.elapsedRealtime() + 15000;
                    while (!stopRequested && !connected() && SystemClock.elapsedRealtime() < deadline)
                        Thread.sleep(250);
                }
                if (stopRequested) return null;
                if (!connected()) throw new GooglePhotosClient.UploadFailure("Wi-Fi disconnected. Open Wi-Fi settings and reconnect.");
                wifiKeeper.setTransferActive(true);
                stage = "Sign-in";
                Logger.info("Upload phase: sign-in");
                report("connecting", "Signing in...", null);
                client = AuthenticationManager.authorize();
                if (!pendingTokens.isEmpty()) confirmMediaBatch(client, pendingFiles, pendingTokens, pendingSizes);
                GooglePhotosClient.MediaUpload sent = null; // Waits for Google's answer while the next photo is sent.
                long transferStarted = SystemClock.elapsedRealtime(), transferBytes = 0;
                threads = new ThreadTimes();
                Logger.info("Upload Wi-Fi: " + wifiKeeper.link());
                for (File file : batch) {
                    if (stopRequested) break;
                    if (saved.contains(file)) continue;
                    fileProgress = 0;
                    stage = "Upload " + file.getName();
                    report("uploading", "Sending " + (completed + rejected + pendingFiles.size() + (sent == null ? 1 : 2)) + " of " + batch.size(), file);
                    GooglePhotosClient.MediaUpload next;
                    try { next = client.beginMedia(file, new TransferControl(file)); }
                    catch (Exception e) {
                        if (sent != null) {
                            try { queue(client, sent, file, true); }
                            catch (Exception lost) { Logger.error("Unable to finish the previous photo"); }
                        }
                        throw e;
                    }
                    transferBytes += next.size;
                    if (sent != null) queue(client, sent, file, false);
                    sent = next;
                    if (sent.finished()) {
                        queue(client, sent, file, false);
                        sent = null;
                    }
                    if (pendingTokens.size() >= MEDIA_BATCH_SIZE) {
                        confirmMediaBatch(client, pendingFiles, pendingTokens, pendingSizes);
                    }
                }
                if (sent != null) queue(client, sent, sent.file, false);
                fileProgress = 0;
                long transferMs = Math.max(1, SystemClock.elapsedRealtime() - transferStarted);
                Logger.info("Upload batch: bytes=" + transferBytes + " ms=" + transferMs + " bytesPerSecond=" + transferBytes * 1000 / transferMs);
                Logger.info("Upload Wi-Fi: " + wifiKeeper.link());
                Logger.info("Upload threads: " + threads.report());
                threads = null;
                if (!pendingTokens.isEmpty()) {
                    confirmMediaBatch(client, pendingFiles, pendingTokens, pendingSizes);
                }
                if (rejected > 0) throw rejection();
            } catch (Exception e) {
                if (stopRequested && !mediaUncertain && !pendingTokens.isEmpty()) {
                    try { if (client != null) confirmMediaBatch(client, pendingFiles, pendingTokens, pendingSizes); }
                    catch (Exception save) { Logger.error("Unable to confirm queued photos"); }
                }
                if (stopRequested) Logger.info("Upload stopped between blocks");
                else {
                    signIn = AuthenticationManager.needsSignIn(e);
                    error = signIn ? UploadErrors.describe(e) : stage + ": " + UploadErrors.describe(e);
                    if (mediaUncertain) error += " Check Google Photos before retrying this batch.";
                    Logger.error(error + " [" + e.getClass().getSimpleName() + "]");
                }
            } finally {
                if (threads != null) Logger.info("Upload threads: " + threads.report()); // Stopped or failed.
                if (client != null) client.close();
                wifiKeeper.setTransferActive(false);
            }
            return null;
        }
        @Override protected void onProgressUpdate(JSONObject... values) {
            if (!stopRequested) send("progress", values[0]);
        }
        @Override protected void onPostExecute(Void result) {
            retryUpload = !destroyed && error != null && !stopRequested && !mediaUncertain && completed < batch.size() ? this : null;
            upload = null;
            signInNeeded = signIn;
            updateConnection();
            wifiKeeper.refresh();
            status(error != null ? "error" : "done", error != null ? error :
                    stopRequested ? "Stopped" : "Complete",
                    completed, batch.size(), "", bytes, started);
            signInNeeded = false;
            if (library != null) {
                List<File> remaining = new ArrayList<>(library.size());
                // Saved photos missing from the history were deleted after upload.
                for (File file : library)
                    if (!saved.contains(file) || UploadRecordDatabase.getInstance().contains(file)) remaining.add(file);
                library = remaining;
            }
            publishLibrary();
        }
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (loaded && web.hasFocus()) {
            int scan = event.getScanCode(), code = event.getKeyCode();
            // The a6000 has the top dial and the wheel on the back; other bodies number their wheels differently.
            boolean dial = scan == ScalarInput.ISV_DIAL_1_CLOCKWISE || scan == ScalarInput.ISV_DIAL_1_COUNTERCW;
            boolean clockwise = scan == ScalarInput.ISV_DIAL_1_CLOCKWISE || scan == ScalarInput.ISV_DIAL_KURU_CLOCKWISE
                    || scan == ScalarInput.ISV_DIAL_2_CLOCKWISE || scan == ScalarInput.ISV_DIAL_3_CLOCKWISE;
            if (dial || clockwise || scan == ScalarInput.ISV_DIAL_KURU_COUNTERCW
                    || scan == ScalarInput.ISV_DIAL_2_COUNTERCW || scan == ScalarInput.ISV_DIAL_3_COUNTERCW) {
                if (event.getAction() == KeyEvent.ACTION_DOWN)
                    web.loadUrl("javascript:STG.dial('" + (dial ? "page" : "wheel") + "'," + (clockwise ? 1 : -1) + ")");
                return true;
            }
            String key = null;
            if (scan == ScalarInput.ISV_KEY_UP || code == KeyEvent.KEYCODE_DPAD_UP) key = "up";
            else if (scan == ScalarInput.ISV_KEY_DOWN || code == KeyEvent.KEYCODE_DPAD_DOWN) key = "down";
            else if (scan == ScalarInput.ISV_KEY_LEFT || code == KeyEvent.KEYCODE_DPAD_LEFT) key = "left";
            else if (scan == ScalarInput.ISV_KEY_RIGHT || code == KeyEvent.KEYCODE_DPAD_RIGHT) key = "right";
            else if (scan == ScalarInput.ISV_KEY_ENTER || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) key = "enter";
            else if (scan == ScalarInput.ISV_KEY_FN || code == KeyEvent.KEYCODE_F) key = "fn";
            else if (scan == ScalarInput.ISV_KEY_MENU || scan == ScalarInput.ISV_KEY_SK1 || code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_M || code == KeyEvent.KEYCODE_ESCAPE) key = "menu";
            else if (scan == ScalarInput.ISV_KEY_CUSTOM1 || code == KeyEvent.KEYCODE_C) key = "upload";
            else if (scan == ScalarInput.ISV_KEY_AEL) key = "filter";
            else if (scan == ScalarInput.ISV_KEY_DELETE || scan == ScalarInput.ISV_KEY_SK2 || scan == ScalarInput.ISV_KEY_CUSTOM2) key = "ticks";
            else if (scan == ScalarInput.ISV_KEY_PLAY) key = "day";
            if (key != null) {
                boolean moves = "up".equals(key) || "down".equals(key) || "left".equals(key) || "right".equals(key);
                // Held down, only movement repeats.
                if (event.getAction() == KeyEvent.ACTION_DOWN && (moves || event.getRepeatCount() == 0))
                    web.loadUrl("javascript:STG.key(" + JSONObject.quote(key) + ")");
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }
    @Override public void onBackPressed() {
        if (loaded) web.loadUrl("javascript:STG.key('menu')");
        else super.onBackPressed();
    }
    private void updateConnection() {
        boolean keep = !destroyed && foreground && (upload != null ||
                SettingsStore.getSettingsStore().getBoolean("wifi_keep_alive", true));
        if (keep) {
            wifiKeeper.start();
            if (!awake.isHeld() && !wakeLockDenied) {
                try { awake.acquire(); }
                catch (SecurityException e) { wakeLockDenied = true; Logger.error("Keep-alive wake lock permission denied"); }
            }
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            wifiKeeper.stop();
            if (awake.isHeld()) awake.release();
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        if (autoPowerOff == null || autoPowerOff.booleanValue() != !keep) {
            setAutoPowerOffMode(!keep);
            autoPowerOff = !keep;
        }
    }
    @Override protected void onResume() {
        super.onResume();
        foreground = true;
        updateConnection();
        if (!loaded || upload != null || scanner != null) return;
        if (uploadAfterSignIn) {
            uploadAfterSignIn = false;
            sendDevice();
            retryUpload();
            return;
        }
        SettingsStore settings = SettingsStore.getSettingsStore();
        if (library != null && (libraryVideos != settings.getBoolean(SettingsActivity.SETTING_UPLOAD_VIDEOS, false)
                || libraryRaw != settings.getBoolean(SettingsActivity.SETTING_UPLOAD_RAW, true)
                || libraryUploaded != UploadRecordDatabase.getInstance().getUploadedCount())) publishLibrary();
        else sendDevice();
    }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == 1) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) scan();
            else send("storageDenied", new JSONObject());
        }
    }
    @Override protected void onStop() {
        super.onStop();
        cancelThumbnails();
        foreground = false;
        if (upload != null) upload.stopRequested = true;
        updateConnection();
    }
    @Override protected void onPause() {
        foreground = false;
        stopScan(); // Never keep reading the card behind another screen or after leaving the app.
        cancelThumbnails();
        updateConnection();
        super.onPause();
    }
    @Override protected void onDestroy() {
        destroyed = true;
        retryUpload = null;
        cancelThumbnails();
        thumbnailWorker.shutdownNow();
        updateConnection();
        if (upload != null) upload.stopRequested = true;
        stopScan();
        web.destroy();
        super.onDestroy();
    }
}
