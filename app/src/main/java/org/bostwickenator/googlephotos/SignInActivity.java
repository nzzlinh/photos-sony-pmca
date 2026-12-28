package org.bostwickenator.googlephotos;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.github.ma1co.openmemories.framework.DeviceInfo;
import com.github.ma1co.openmemories.framework.DisplayManager;
import com.github.ma1co.pmcademo.app.BaseActivity;
import com.github.ma1co.pmcademo.app.Logger;
import com.sony.scalar.hardware.CameraEx;
import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Sign-in with a phone: the camera shows a link, then photographs the code the phone shows after signing in.
 * The camera is used as plainly as possible: no picture review control, shutter or JPEG listener. Builds 28 to 32 set
 * some of these, and on the a6000 their photos were not stored while the app ran.
 */
public class SignInActivity extends BaseActivity implements SurfaceHolder.Callback {
    private static final int LINK = 0, CAMERA = 1, EXCHANGE = 2, FAILED = 3;
    private static final int PHOTO_TIMEOUT = 20000, POLL_INTERVAL = 200, WIFI_TIMEOUT = 20000;
    /** Kept when this screen is left, so the phone's code still fits after coming back. */
    private static SignInRequest request;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private WifiKeeper wifi;
    private CameraEx camera;
    private SurfaceView preview;
    private TextView message;
    private int step = LINK;
    private String code;
    private boolean busy;
    private boolean enterPressed;
    private volatile boolean awaitingPhoto;
    private volatile boolean active;
    private Set<String> known = new HashSet<>(); // Worker thread only.

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        wifi = new WifiKeeper(this, new Runnable() { @Override public void run() { showNetwork(); } });
    }
    @Override protected void onResume() {
        super.onResume();
        active = true;
        setAutoPowerOffMode(false);
        if (step == CAMERA) showCamera();
        else if (step == LINK) showLink();
        else wifi.start();
    }
    @Override protected void onPause() {
        active = false;
        awaitingPhoto = false;
        closeCamera();
        wifi.stop();
        setAutoPowerOffMode(true);
        super.onPause();
    }
    @Override protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    private void showLink() {
        step = LINK;
        closeCamera();
        try { if (request == null) request = SignInRequest.create(); }
        catch (IOException e) {
            showMessage(FAILED, getString(R.string.sign_in_failed, UploadErrors.describe(e)));
            return;
        }
        setContentView(R.layout.activity_sign_in);
        QrCodeView link = (QrCodeView) findViewById(R.id.signInCode);
        link.getLayoutParams().height = getResources().getDisplayMetrics().heightPixels * 78 / 100;
        link.setCode(request.link(), pixelAspect());
        wifi.start();
        showNetwork();
    }
    private void showNetwork() {
        TextView network = (TextView) findViewById(R.id.signInNetwork);
        if (step == LINK && network != null) network.setText(connected() ? R.string.sign_in_online : R.string.sign_in_offline);
    }
    private void showMessage(int next, String text) {
        step = next;
        setContentView(R.layout.activity_sign_in_message);
        ((TextView) findViewById(R.id.signInMessage)).setText(text);
    }
    private float pixelAspect() {
        DisplayManager.DisplayInfo display = getDisplayManager().getActiveDisplayInfo();
        int width = getResources().getDisplayMetrics().widthPixels, height = getResources().getDisplayMetrics().heightPixels;
        if (display == null || display.aspectRatio <= 0 || width <= 0) return 1;
        float aspect = display.aspectRatio * height / width;
        Logger.info("Sign-in: screen " + width + "x" + height + " aspect=" + display.aspectRatio);
        return aspect > 0.5f && aspect < 2 ? aspect : 1;
    }
    private boolean connected() {
        NetworkInfo info = ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).getActiveNetworkInfo();
        return info != null && info.isConnected();
    }

    @SuppressWarnings("deprecation") // Sony's API 10 preview requires push buffers.
    private void showCamera() {
        if (!DeviceInfo.getInstance().isCamera()) return; // Sony's camera classes exist only on the camera.
        step = CAMERA;
        busy = false;
        wifi.stop();
        setColorDepth(false); // The live view does not need the gallery's high colour depth.
        FrameLayout layout = new FrameLayout(this);
        preview = new SurfaceView(this);
        preview.getHolder().setType(SurfaceHolder.SURFACE_TYPE_PUSH_BUFFERS);
        preview.getHolder().addCallback(this);
        layout.addView(preview);
        layout.addView(new QrFrameView(this));
        message = new TextView(this);
        message.setTextSize(18);
        message.setTextColor(0xffffffff);
        message.setGravity(Gravity.CENTER);
        message.setPadding(24, 8, 24, 16);
        message.setText(R.string.sign_in_camera);
        layout.addView(message, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        setContentView(layout);
        try { camera = CameraEx.open(0, null); }
        catch (Exception e) { fail("camera open", e); }
        worker.execute(new Runnable() { @Override public void run() { known = photos(); } });
    }
    private void closeCamera() {
        if (camera == null) return;
        try {
            camera.cancelTakePicture(); // An exposure request must not outlive the camera.
            camera.getNormalCamera().stopPreview();
        } catch (Exception e) { Logger.error("Sign-in: stop camera " + e.getClass().getSimpleName()); }
        camera.release();
        camera = null;
        setColorDepth(true);
    }
    @Override public void surfaceCreated(SurfaceHolder holder) {
        if (camera == null) return;
        try {
            camera.getNormalCamera().setPreviewDisplay(holder);
            camera.getNormalCamera().startPreview();
        } catch (Exception e) { fail("preview", e); }
    }
    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}
    @Override public void surfaceDestroyed(SurfaceHolder holder) {}

    /** Repeats of a key still held from the previous screen do not count as a press here. */
    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        return event.getRepeatCount() > 0 || super.onKeyDown(keyCode, event);
    }
    @Override protected boolean onEnterKeyDown() { return enterPressed = true; }
    /** Home opens this screen when OK goes down, so its release arrives here and must not skip the QR code. */
    @Override protected boolean onEnterKeyUp() {
        if (!enterPressed) return true;
        enterPressed = false;
        if (step == LINK) showCamera();
        else if (step == FAILED && code != null) exchange();
        else if (step == FAILED) showLink();
        return true;
    }
    /** Leaving waits for the shot to be stored, at most PHOTO_TIMEOUT: letting go of the camera earlier may lose it. */
    @Override protected boolean onMenuKeyUp() {
        if (awaitingPhoto || step == EXCHANGE) return true;
        if (step != CAMERA) return super.onMenuKeyUp();
        showLink();
        return true;
    }
    @Override protected boolean onFocusKeyDown() {
        if (camera == null || busy) return true;
        try { camera.getNormalCamera().autoFocus(null); }
        catch (Exception e) { fail("focus", e); }
        return true;
    }
    @Override protected boolean onFocusKeyUp() {
        if (camera == null) return true;
        try { camera.getNormalCamera().cancelAutoFocus(); }
        catch (Exception e) { fail("focus", e); }
        return true;
    }
    @Override protected boolean onShutterKeyDown() {
        if (camera == null || busy) return true;
        busy = true;
        awaitingPhoto = true;
        message.setText(R.string.sign_in_reading);
        final long shotAt = SystemClock.elapsedRealtime();
        try { camera.getNormalCamera().takePicture(null, null, null); }
        catch (Exception e) {
            awaitingPhoto = false;
            fail("shutter", e);
            return true;
        }
        worker.execute(new Runnable() { @Override public void run() { awaitFile(shotAt); } });
        return true;
    }
    /** Sony keeps shooting until the exposure request is cancelled. */
    @Override protected boolean onShutterKeyUp() {
        if (camera != null) camera.cancelTakePicture();
        return true;
    }

    /** Watches for the shot's file and reads it once its size settles. */
    private void awaitFile(long shotAt) {
        try {
            long size = -1;
            while (active && SystemClock.elapsedRealtime() - shotAt < PHOTO_TIMEOUT) {
                String path = QrReader.added(known, photos());
                File file = path == null ? null : new File(dcim(), path);
                long length = file == null ? 0 : file.length();
                if (length > 0 && length == size) {
                    awaitingPhoto = false;
                    Logger.info("Sign-in: photo bytes=" + length + " ms=" + (SystemClock.elapsedRealtime() - shotAt));
                    read(file);
                    return;
                }
                size = length;
                Thread.sleep(POLL_INTERVAL);
            }
            if (!active) return;
            Logger.error("Sign-in: photo not stored in time");
            show(getString(R.string.sign_in_no_photo));
        } catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
        catch (Throwable e) { fail("card", e); }
        finally { awaitingPhoto = false; }
    }
    private static File dcim() { return new File(Environment.getExternalStorageDirectory(), "DCIM"); }
    /** Photo paths under DCIM. Names only: asking for each file's details takes several seconds. */
    private Set<String> photos() {
        Set<String> result = new HashSet<>();
        String[] folders = dcim().list();
        if (folders == null) return result;
        for (String folder : folders) {
            String[] names = active ? new File(dcim(), folder).list() : null;
            if (names != null) for (String name : names) result.add(folder + "/" + name);
        }
        return result;
    }
    private void read(File file) {
        long started = SystemClock.elapsedRealtime();
        // Pictures of the phone are not worth uploading, nor is the RAW stored with them.
        UploadRecordDatabase history = UploadRecordDatabase.getInstance();
        history.addFile(file);
        history.addFile(new File(file.getParentFile(), file.getName().replaceAll("(?i)\\.jpg$", ".ARW")));
        String text = decode(file, 750);
        if (text == null) text = decode(file, 1500);
        known = photos();
        Logger.info("Sign-in: code found=" + (text != null) + " ms=" + (SystemClock.elapsedRealtime() - started));
        final String answer = text == null ? null : request.code(text);
        if (text == null) show(getString(R.string.sign_in_unreadable));
        else if (answer == null) show(getString(SignInRequest.isCode(text) ? R.string.sign_in_old_code : R.string.sign_in_other_code));
        else runOnUiThread(new Runnable() {
            @Override public void run() {
                if (!active) return;
                code = answer;
                closeCamera();
                exchange();
            }
        });
    }
    private static String decode(File photo, int target) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(photo.getPath(), options);
        if (options.outWidth <= 0 || options.outHeight <= 0) return null;
        options.inJustDecodeBounds = false;
        options.inSampleSize = QrReader.sampleSize(options.outWidth, target);
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap bitmap = BitmapFactory.decodeFile(photo.getPath(), options);
        if (bitmap == null) return null;
        int width = bitmap.getWidth(), height = bitmap.getHeight();
        byte[] luminance;
        try {
            // One row at a time: a whole ARGB copy would not fit the camera's 24 MiB heap.
            luminance = new byte[width * height];
            int[] row = new int[width];
            for (int y = 0; y < height; y++) {
                bitmap.getPixels(row, 0, width, 0, y, width, 1);
                for (int x = 0; x < width; x++) luminance[y * width + x] = QrReader.luminance(row[x]);
            }
        } finally { bitmap.recycle(); }
        return QrReader.decode(luminance, width, height);
    }

    private void exchange() {
        showMessage(EXCHANGE, getString(R.string.sign_in_exchange));
        wifi.start();
        final SignInRequest answered = request;
        final String answer = code;
        worker.execute(new Runnable() {
            @Override public void run() {
                Exception problem = null;
                try {
                    long deadline = SystemClock.elapsedRealtime() + WIFI_TIMEOUT;
                    while (active && !connected() && SystemClock.elapsedRealtime() < deadline) Thread.sleep(250);
                    if (!connected()) throw new GooglePhotosClient.UploadFailure("Wi-Fi is not connected.");
                    AuthenticationManager.exchange(answered, answer);
                } catch (InterruptedException stopped) { return; }
                catch (Exception e) { problem = e; }
                final Exception failure = problem;
                runOnUiThread(new Runnable() { @Override public void run() { exchanged(failure); } });
            }
        });
    }
    private void exchanged(Exception failure) {
        if (failure == null) {
            request = null;
            if (isFinishing()) return;
            Toast.makeText(this, R.string.sign_in_done, Toast.LENGTH_LONG).show();
            setResult(RESULT_OK);
            finish();
            return;
        }
        Logger.error("Sign-in: " + UploadErrors.describe(failure));
        String detail = UploadErrors.describe(failure);
        if (AuthenticationManager.isRevoked(failure)) {
            // Google codes work once and only for a few minutes.
            request = null;
            code = null;
            detail = getString(R.string.sign_in_expired);
        }
        if (!isFinishing()) showMessage(FAILED, getString(R.string.sign_in_failed, detail));
    }

    private void fail(String part, Throwable error) {
        Logger.error("Sign-in: " + part + " failed " + error.getClass().getSimpleName());
        show(getString(R.string.sign_in_camera_failed, part));
    }
    private void show(final String text) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (!active || step != CAMERA) return;
                busy = false;
                message.setText(text);
                // A shot can leave the live view stopped.
                try { if (camera != null) camera.getNormalCamera().startPreview(); }
                catch (Exception e) { Logger.error("Sign-in: resume preview " + e.getClass().getSimpleName()); }
            }
        });
    }
}
