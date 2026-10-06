package org.bostwickenator.googlephotos;

import android.os.SystemClock;
import com.github.ma1co.pmcademo.app.Logger;
import java.net.URL;
import java.net.Socket;
import java.util.Arrays;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocket;

/** Temporary, unauthenticated probes. Never upload photos or change the TLS provider. */
final class HttpsDiagnostics {
    static String run() {
        StringBuilder result = new StringBuilder();
        try {
            Socket socket = HttpsURLConnection.getDefaultSSLSocketFactory().createSocket();
            try {
                if (socket instanceof SSLSocket) {
                    SSLSocket ssl = (SSLSocket) socket;
                    Logger.info("HTTPS check: Java advertised=" + Arrays.toString(ssl.getSupportedProtocols())
                            + " enabled=" + Arrays.toString(ssl.getEnabledProtocols()));
                }
            } finally { socket.close(); }
        } catch (Exception e) { Logger.info("HTTPS check: Java protocol listing unavailable [" + e.getClass().getSimpleName() + "]"); }
        // Advertised protocols are informational; actual native HTTPS is tested separately.
        for (String[] endpoint : new String[][] {
                {"Photos", "https://photoslibrary.googleapis.com/v1/uploads"},
                {"Sign-in", "https://www.googleapis.com/oauth2/v4/token"}}) {
            if (Thread.currentThread().isInterrupted()) break;
            HttpsURLConnection connection = null;
            long started = SystemClock.elapsedRealtime();
            try {
                Logger.info("HTTPS check: starting " + endpoint[0]);
                connection = (HttpsURLConnection) new URL(endpoint[1]).openConnection();
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setRequestProperty("Connection", "close");
                int code = connection.getResponseCode();
                if (code < 100 || code > 599) throw new java.io.IOException("No valid HTTP response");
                String cipher;
                try { cipher = connection.getCipherSuite(); }
                catch (Exception unavailable) { cipher = "unavailable"; }
                String message = endpoint[0] + " HTTPS OK: HTTP " + code + ", "
                        + (SystemClock.elapsedRealtime() - started) + " ms";
                result.append(message).append("\n");
                Logger.info("HTTPS check: " + message + ", cipher=" + cipher);
            } catch (Exception e) {
                String message = endpoint[0] + ": " + UploadErrors.describe(e);
                result.append(message).append("\n");
                Logger.error("HTTPS check: " + message);
            } finally { if (connection != null) connection.disconnect(); }
        }
        return result.toString() + "Details: PRIVATE/STG/LOG.TXT";
    }
}
