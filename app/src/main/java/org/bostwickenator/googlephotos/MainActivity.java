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
import android.os.Build;
import android.os.StatFs;
import android.os.SystemClock;
import android.os.PowerManager;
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
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Bundled presentation adapter. Existing authentication, transport and persistence are reused. */
public class MainActivity extends BaseActivity {
    private static final String PAGE = "file:///android_asset/ui/index.html";
    private WebView web;
    private final List<File> photos = new ArrayList<>();
    private final Set<File> newPhotos = new HashSet<>();
    private UploadTask upload;
    private AsyncTask<Void, Void, List<File>> scanner;
    private boolean loaded;
    private boolean destroyed;
    private boolean permissionAsked;
    private boolean foreground;
    private WifiKeeper wifiKeeper;
    private PowerManager.WakeLock awake;
    private boolean wakeLockDenied;
    private Boolean autoPowerOff;
    private PhotoDates photoDates = new PhotoDates();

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
        web = new WebView(this);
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
                    view.loadUrl("javascript:STG.resize()");
                    refresh();
                }
            }
        });
        setContentView(web);
        web.loadUrl(PAGE);
        web.requestFocus();
    }

    private void send(String method, JSONObject value) {
        if (loaded && !destroyed) web.loadUrl("javascript:STG." + method + "(" +
                value.toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029") + ")");
    }
    private void status(String stage, String detail, int completed, int total, String filename, long bytes, long started) {
        try {
            send("progress", new JSONObject().put("stage", stage).put("detail", detail)
                    .put("completed", completed).put("total", total).put("filename", filename)
                    .put("bytes", bytes).put("seconds", Math.max(1, (SystemClock.elapsedRealtime() - started) / 1000)));
        } catch (Exception e) { Logger.error("Unable to update upload display"); }
    }
    private boolean connected() {
        ConnectivityManager manager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        NetworkInfo info = manager.getActiveNetworkInfo();
        return info != null && info.isConnected();
    }
    private void refresh() {
        if (scanner != null || upload != null || destroyed) return;
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            if (!permissionAsked) {
                permissionAsked = true;
                requestPermissions(new String[] {Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
            } else send("storageDenied", new JSONObject());
            return;
        }
        AppInit.initApp();
        send("loading", new JSONObject());
        scanner = new AsyncTask<Void, Void, List<File>>() {
            private PhotoDates dates;
            @Override protected List<File> doInBackground(Void... args) {
                long started = SystemClock.elapsedRealtime();
                boolean raw = SettingsStore.getSettingsStore().getBoolean(SettingsActivity.SETTING_UPLOAD_RAW, true);
                List<File> files = FilesystemScanner.getMediaFiles(android.os.Environment.getExternalStorageDirectory(), true,
                        SettingsStore.getSettingsStore().getBoolean(SettingsActivity.SETTING_UPLOAD_VIDEOS, false));
                long listed = SystemClock.elapsedRealtime();
                dates = PhotoDates.read(MainActivity.this, files);
                Logger.info("Index: files=" + files.size() + " listingMs=" + (listed - started)
                        + " datesMs=" + (SystemClock.elapsedRealtime() - listed));
                if (!raw) {
                    java.util.Iterator<File> iterator = files.iterator();
                    while (iterator.hasNext()) if (iterator.next().getName().toLowerCase(java.util.Locale.US).endsWith(".arw")) iterator.remove();
                }
                Collections.sort(files, new Comparator<File>() {
                    @Override public int compare(File a, File b) { return a.getAbsolutePath().compareTo(b.getAbsolutePath()); }
                });
                return files;
            }
            @Override protected void onPostExecute(List<File> files) {
                scanner = null;
                if (destroyed) return;
                photos.clear(); photos.addAll(files);
                photoDates = dates;
                List<File> pending = new ArrayList<>(files);
                UploadRecordDatabase.getInstance().filterFileList(pending);
                newPhotos.clear(); newPhotos.addAll(pending);
                publishLibrary();
            }
        }.execute();
    }
    private void publishLibrary() {
        try {
            JSONArray files = new JSONArray();
            for (int i = 0; i < photos.size(); i++) {
                File file = photos.get(i);
                files.put(new JSONObject().put("id", i).put("name", file.getName())
                        .put("synced", !newPhotos.contains(file))
                        .put("today", PhotoDates.sameDay(photoDates.captures.get(file), photoDates.latest)));
            }
            SettingsStore settings = SettingsStore.getSettingsStore();
            JSONObject data = new JSONObject().put("files", files)
                    .put("raw", settings.getBoolean(SettingsActivity.SETTING_UPLOAD_RAW, true))
                    .put("keepAlive", settings.getBoolean("wifi_keep_alive", true)).put("wifi", connected())
                    .put("photoDate", photoDates.latest.isEmpty() ? "" : photoDates.latest.substring(0, 10));
            StatFs storage = new StatFs(android.os.Environment.getExternalStorageDirectory().getPath());
            data.put("freeGb", (double) storage.getAvailableBlocks() * storage.getBlockSize() / 1073741824.0);
            Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int level = battery == null ? -1 : battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = battery == null ? -1 : battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            data.put("battery", level < 0 || scale <= 0 ? -1 : level * 100 / scale);
            send("library", data);
        } catch (Exception e) { status("error", "Unable to read camera storage", 0, 0, "", 0, SystemClock.elapsedRealtime()); }
    }

    public final class UiBridge {
        public void action(final String name, final String argument) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    if (destroyed) return;
                    if ("cancel".equals(name)) {
                        if (upload != null) {
                            upload.stopRequested = true;
                            status("stopping", "Stopping after the current request...", upload.completed,
                                    upload.batch.size(), "", upload.bytes, upload.started);
                        }
                    } else if ("exit".equals(name)) {
                        if (upload == null) finish();
                    } else if ("refresh".equals(name)) {
                        refresh();
                    } else if ("raw".equals(name) || "keepAlive".equals(name)) {
                        if (upload != null || scanner != null) return;
                        SettingsStore settings = SettingsStore.getSettingsStore();
                        String key = "raw".equals(name) ? SettingsActivity.SETTING_UPLOAD_RAW : "wifi_keep_alive";
                        settings.putBoolean(key, !settings.getBoolean(key, true));
                        updateConnection();
                        refresh();
                    } else if ("signin".equals(name) && upload == null) {
                        new AlertDialog.Builder(MainActivity.this).setTitle("Sign in again?")
                                .setMessage("Replace saved Google sign-in? Photo history is kept.")
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Sign in", new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface dialog, int which) {
                                        try {
                                            AuthenticationManager.resetAuthorization();
                                            startActivity(new Intent(MainActivity.this, LoginActivity.class));
                                        } catch (Exception e) {
                                            status("error", "Unable to reset sign-in. Check card storage.", 0, 0, "", 0, SystemClock.elapsedRealtime());
                                        }
                                    }
                                }).show();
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
                            for (File file : photos) if (newPhotos.contains(file) &&
                                    PhotoDates.sameDay(photoDates.captures.get(file), photoDates.latest)) batch.add(file);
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
                        upload = new UploadTask(batch);
                        upload.execute();
                    }
                }
            });
        }
    }
    private class UploadTask extends AsyncTask<Void, JSONObject, Void> {
        final List<File> batch;
        volatile boolean stopRequested;
        int completed;
        int fileProgress;
        long bytes;
        long started = SystemClock.elapsedRealtime();
        String error;
        String stage = "Network";
        UploadTask(List<File> files) { batch = files; }
        @Override protected void onPreExecute() {
            updateConnection();
            wifiKeeper.refresh();
            status("connecting", "Checking network...", 0, batch.size(), "", 0, started);
        }
        private void report(String stage, String detail, String filename) throws Exception {
            publishProgress(new JSONObject().put("stage", stage).put("detail", detail)
                    .put("completed", completed).put("total", batch.size()).put("filename", filename)
                    .put("fileProgress", fileProgress).put("bytes", bytes).put("seconds", Math.max(1, (SystemClock.elapsedRealtime() - started) / 1000)));
        }
        @Override protected Void doInBackground(Void... args) {
            try {
                if (!connected()) {
                    report("connecting", "Reconnecting Wi-Fi...", "");
                    long deadline = SystemClock.elapsedRealtime() + 15000;
                    while (!stopRequested && !connected() && SystemClock.elapsedRealtime() < deadline)
                        Thread.sleep(250);
                }
                if (stopRequested) return null;
                if (!connected()) throw new GooglePhotosClient.UploadFailure("Wi-Fi disconnected. Open Wi-Fi settings and reconnect.");
                wifiKeeper.setTransferActive(true);
                stage = "Sign-in";
                Logger.info("Upload phase: sign-in");
                report("connecting", "Signing in...", "");
                GooglePhotosClient client = AuthenticationManager.authorize(MainActivity.this);
                for (File file : batch) {
                    if (stopRequested) break;
                    final File currentFile = file;
                    fileProgress = 0;
                    stage = "Upload " + file.getName();
                    report("uploading", "Sending " + (completed + 1) + " of " + batch.size(), file.getName());
                    long size = file.length();
                    client.httpPhotoPost(file, new GooglePhotosClient.UploadControl() {
                        @Override public boolean isCancelled() { return stopRequested; }
                        @Override public void progress(long sent, long total, long elapsed) throws Exception {
                            fileProgress = (int) (sent * 100 / total);
                            report("uploading", String.format(java.util.Locale.US, "%d%% · %.2f MB/s", fileProgress,
                                    sent * 1000.0 / Math.max(1, elapsed) / 1048576), currentFile.getName());
                        }
                        @Override public void recoverConnection() throws java.io.IOException {
                            wifiKeeper.setTransferActive(false);
                            try {
                                runOnUiThread(new Runnable() { @Override public void run() { wifiKeeper.refresh(); } });
                                long deadline = SystemClock.elapsedRealtime() + 15000;
                                while (!stopRequested && !connected() && SystemClock.elapsedRealtime() < deadline) Thread.sleep(250);
                                if (stopRequested) throw new java.io.InterruptedIOException("Upload stopped");
                                if (!connected()) throw new GooglePhotosClient.UploadFailure("Wi-Fi disconnected. Reconnect and retry.");
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                throw new java.io.InterruptedIOException("Upload stopped");
                            } finally { wifiKeeper.setTransferActive(true); }
                        }
                    });
                    // Record a completed request even if stopping was requested during transport.
                    if (SettingsStore.getSettingsStore().getBoolean(SettingsActivity.SETTING_DELETE_AFTER_UPLOAD, false))
                        file.delete();
                    else UploadRecordDatabase.getInstance().addFile(file);
                    bytes += size; completed++; fileProgress = 0;
                    report("uploading", "Uploaded " + completed + " of " + batch.size(), file.getName());
                }
            } catch (Exception e) {
                if (stopRequested) Logger.info("Upload stopped between blocks");
                else {
                    error = stage + ": " + UploadErrors.describe(e);
                    Logger.error(error + " [" + e.getClass().getSimpleName() + "]");
                }
            } finally {
                wifiKeeper.setTransferActive(false);
            }
            return null;
        }
        @Override protected void onProgressUpdate(JSONObject... values) {
            if (!stopRequested) send("progress", values[0]);
        }
        @Override protected void onPostExecute(Void result) {
            upload = null;
            updateConnection();
            wifiKeeper.refresh();
            status(error != null ? "error" : "done", error != null ? error :
                    stopRequested ? "Stopped" : "Complete",
                    completed, batch.size(), "", bytes, started);
            if (SettingsStore.getSettingsStore().getBoolean(SettingsActivity.SETTING_DELETE_AFTER_UPLOAD, false)) refresh();
            else {
                List<File> pending = new ArrayList<>(photos);
                UploadRecordDatabase.getInstance().filterFileList(pending);
                newPhotos.clear(); newPhotos.addAll(pending);
                publishLibrary();
            }
        }
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (loaded && web.hasFocus()) {
            String key = null;
            int scan = event.getScanCode(), code = event.getKeyCode();
            if (scan == ScalarInput.ISV_KEY_UP || code == KeyEvent.KEYCODE_DPAD_UP) key = "up";
            else if (scan == ScalarInput.ISV_KEY_DOWN || code == KeyEvent.KEYCODE_DPAD_DOWN) key = "down";
            else if (scan == ScalarInput.ISV_KEY_LEFT || code == KeyEvent.KEYCODE_DPAD_LEFT) key = "left";
            else if (scan == ScalarInput.ISV_KEY_RIGHT || code == KeyEvent.KEYCODE_DPAD_RIGHT) key = "right";
            else if (scan == ScalarInput.ISV_KEY_ENTER || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) key = "enter";
            else if (scan == ScalarInput.ISV_KEY_FN || code == KeyEvent.KEYCODE_F) key = "fn";
            else if (scan == ScalarInput.ISV_KEY_CUSTOM1 || code == KeyEvent.KEYCODE_C) key = "filter";
            else if (scan == ScalarInput.ISV_KEY_MENU || scan == ScalarInput.ISV_KEY_SK1 || code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_M || code == KeyEvent.KEYCODE_ESCAPE) key = "menu";
            if (key != null) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) web.loadUrl("javascript:STG.key(" + JSONObject.quote(key) + ")");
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
        boolean keep = !destroyed && (upload != null || (foreground &&
                SettingsStore.getSettingsStore().getBoolean("wifi_keep_alive", true)));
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
        if (loaded) refresh();
    }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == 1) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) refresh();
            else send("storageDenied", new JSONObject());
        }
    }
    @Override protected void onStop() {
        super.onStop();
        foreground = false;
        if (upload != null) upload.stopRequested = true;
        updateConnection();
    }
    @Override protected void onDestroy() {
        destroyed = true;
        updateConnection();
        if (upload != null) upload.stopRequested = true;
        if (scanner != null) scanner.cancel(false);
        web.destroy();
        super.onDestroy();
    }
}
