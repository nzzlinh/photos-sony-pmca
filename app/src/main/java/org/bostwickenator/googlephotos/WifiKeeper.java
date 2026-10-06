package org.bostwickenator.googlephotos;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import com.github.ma1co.pmcademo.app.Logger;

/** Foreground Wi-Fi lock and a bounded reconnect check; never cycles a healthy radio. */
final class WifiKeeper {
    private final WifiManager wifi;
    private final ConnectivityManager connectivity;
    private final WifiManager.WifiLock lock;
    private final Handler handler = new Handler();
    private boolean running;
    private final Runnable updated;
    WifiKeeper(Context context, Runnable updated) {
        this.updated = updated;
        wifi = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        connectivity = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        lock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL, "STGUploader:foreground");
        lock.setReferenceCounted(false);
    }
    private final Runnable check = new Runnable() {
        @Override public void run() {
            if (!running) return;
            try {
                NetworkInfo info = connectivity.getNetworkInfo(ConnectivityManager.TYPE_WIFI);
                if (!wifi.isWifiEnabled()) wifi.setWifiEnabled(true);
                else if (info == null || (!info.isConnected() && !info.isConnectedOrConnecting())) wifi.reconnect();
            } catch (SecurityException e) { Logger.error("Wi-Fi keep-alive permission denied"); }
            updated.run();
            handler.postDelayed(this, 30000);
        }
    };
    void start() {
        if (running) return;
        try { lock.acquire(); }
        catch (SecurityException e) { Logger.error("Wi-Fi lock permission denied"); }
        running = true;
        handler.post(check);
    }
    void refresh() {
        if (!running) return;
        handler.removeCallbacks(check);
        handler.post(check);
    }
    void stop() {
        running = false;
        handler.removeCallbacks(check);
        if (lock.isHeld()) lock.release();
    }
}
