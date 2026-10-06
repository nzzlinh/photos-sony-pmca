package org.bostwickenator.googlephotos;

import com.github.ma1co.pmcademo.app.Logger;
import com.google.api.client.auth.oauth2.Credential;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.io.InterruptedIOException;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;

public class GooglePhotosClient {
    final Credential credential;
    public GooglePhotosClient(Credential credential) { this.credential = credential; }

    void refreshAuthorization() throws IOException {
        Long expires = credential.getExpiresInSeconds();
        if (credential.getAccessToken() == null || (expires != null && expires <= 60)) {
            if (!credential.refreshToken()) throw new UploadFailure("Sign-in expired. Sign in again.");
        }
    }
    public interface UploadControl {
        boolean isCancelled();
        void progress(long sent, long total, long elapsedMillis) throws Exception;
        void recoverConnection() throws IOException;
    }
    protected int uploadCap() {
        return SettingsStore.getSettingsStore().getBoolean("upload_large_blocks", false) ? 4 * 1024 * 1024 : 2 * 1024 * 1024;
    }
    protected boolean freshConnections() {
        return SettingsStore.getSettingsStore().getBoolean("upload_fresh_connections", false);
    }
    protected void log(String message) { Logger.info(message); }
    protected HttpsURLConnection open(URL url, String contentType) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(45000);
        connection.setUseCaches(false);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestMethod("POST");
        connection.setDoOutput(true);
        connection.setRequestProperty("Authorization", "Bearer " + credential.getAccessToken());
        connection.setRequestProperty("Content-Type", contentType);
        connection.setRequestProperty("Connection", freshConnections() ? "close" : "keep-alive");
        return connection;
    }
    private HttpsURLConnection open(String path, String type) throws IOException {
        return open(new URL("https://photoslibrary.googleapis.com/v1/" + path), type);
    }
    public void httpPhotoPost(File file) throws Exception { httpPhotoPost(file, null); }
    public void httpPhotoPost(File file, UploadControl control) throws Exception {
        checkCancelled(control);
        log("Upload phase: token check");
        refreshAuthorization();
        String token = resumable(file, control);
        checkCancelled(control);
        createMediaItem(token);
    }
    private static void checkCancelled(UploadControl control) throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted() || (control != null && control.isCancelled()))
            throw new InterruptedIOException("Upload stopped");
    }
    private static long milliseconds() { return System.nanoTime() / 1000000; }
    static URL sessionUrl(String value) throws IOException {
        try {
            URL url = new URL(value);
            if (!"https".equals(url.getProtocol()) || !"photoslibrary.googleapis.com".equals(url.getHost())
                    || url.getUserInfo() != null || (url.getPort() != -1 && url.getPort() != 443)) throw new IOException();
            return url;
        } catch (Exception e) { throw new UploadFailure("Invalid Google upload session URL."); }
    }
    static int nextBlock(int current, int granularity, int cap, long elapsed) {
        long target = elapsed < 8000 ? (long) current * 2 : elapsed > 20000 ? current / 2 : current;
        return (int) Math.max(granularity, Math.min(cap, target) / granularity * granularity);
    }
    private static class Reply {
        String body, session, granularity, status, received;
    }
    private Reply post(HttpsURLConnection connection, RandomAccessFile input, int count, String stage) throws IOException {
        boolean success = false;
        OutputStream output = null;
        long started = milliseconds();
        try {
            // Default buffered requests avoid the streaming paths active during the observed resets.
            // Buffering is bounded by one resumable block, never the entire photo.
            connection.setRequestProperty("Content-Length", Integer.toString(count));
            log("Upload phase: " + stage + " connect");
            output = connection.getOutputStream();
            long connected = milliseconds();
            copyBlock(input, output, count);
            output.flush();
            long copied = milliseconds();
            log("Upload phase: " + stage + " response");
            Reply reply = new Reply();
            reply.body = response(connection, stage);
            reply.session = connection.getHeaderField("X-Goog-Upload-URL");
            reply.granularity = connection.getHeaderField("X-Goog-Upload-Chunk-Granularity");
            reply.status = connection.getHeaderField("X-Goog-Upload-Status");
            reply.received = connection.getHeaderField("X-Goog-Upload-Size-Received");
            success = true;
            log("Upload timing: " + stage + " connectMs=" + (connected - started)
                    + " copyMs=" + (copied - connected) + " responseMs=" + (milliseconds() - copied));
            return reply;
        } finally {
            if (output != null) { try { output.close(); } catch (IOException ignored) {} }
            // A drained response can return its TLS connection to the native pool.
            if (!success || freshConnections()) connection.disconnect();
        }
    }
    private String resumable(File file, UploadControl control) throws Exception {
        long size = file.length(), started = milliseconds();
        if (size <= 0) throw new UploadFailure("Photo is empty or unavailable.");
        HttpsURLConnection start = open("uploads", "application/octet-stream");
        start.setRequestProperty("X-Goog-Upload-Protocol", "resumable");
        start.setRequestProperty("X-Goog-Upload-Command", "start");
        start.setRequestProperty("X-Goog-Upload-Raw-Size", Long.toString(size));
        start.setRequestProperty("X-Goog-Upload-File-Name", file.getName());
        String name = file.getName().toLowerCase(java.util.Locale.US);
        start.setRequestProperty("X-Goog-Upload-Content-Type", name.endsWith(".jpg") ? "image/jpeg" :
                name.endsWith(".mp4") ? "video/mp4" : "application/octet-stream");
        Reply initial = post(start, null, 0, "Session");
        URL session = sessionUrl(initial.session);
        int granularity;
        try { granularity = Integer.parseInt(initial.granularity); }
        catch (Exception e) { throw new UploadFailure("Google returned an invalid upload block size."); }
        long headroom = Runtime.getRuntime().maxMemory() - Runtime.getRuntime().totalMemory() + Runtime.getRuntime().freeMemory();
        int cap = (int) Math.min(uploadCap(), Math.max(0, headroom / 4));
        if (granularity <= 0 || granularity > cap) throw new UploadFailure("Insufficient memory for Google's upload block size.");
        cap = cap / granularity * granularity;
        int block = Math.max(granularity, Math.min(cap, 256 * 1024) / granularity * granularity);
        long offset = 0;
        int recoveries = 0;
        log("Upload mode: resumable granularity=" + granularity + " cap=" + cap + " fresh=" + freshConnections());
        RandomAccessFile input = new RandomAccessFile(file, "r");
        try {
            while (true) {
                checkCancelled(control);
                if (input.length() != size) throw new UploadFailure("Photo size changed during upload.");
                int count = (int) Math.min(block, size - offset);
                boolean last = offset + count == size;
                input.seek(offset);
                HttpsURLConnection request = open(session, "application/octet-stream");
                request.setRequestProperty("X-Goog-Upload-Command", last ? "upload, finalize" : "upload");
                request.setRequestProperty("X-Goog-Upload-Offset", Long.toString(offset));
                long blockStarted = milliseconds();
                log("Upload block: offset=" + offset + " bytes=" + count);
                Reply reply;
                try { reply = post(request, input, count, "Block"); }
                catch (IOException e) {
                    checkCancelled(control);
                    if (e instanceof UploadFailure && (((UploadFailure) e).httpCode < 500)) throw e;
                    if (++recoveries > 2) throw e;
                    log("Upload phase: recover and query accepted offset");
                    if (control != null) control.recoverConnection();
                    HttpsURLConnection query = open(session, "application/octet-stream");
                    query.setRequestProperty("X-Goog-Upload-Command", "query");
                    Reply state = post(query, null, 0, "Query");
                    if (!"active".equals(state.status)) throw new UploadFailure("Upload session ended without a token; retry this file.");
                    try { offset = Long.parseLong(state.received); }
                    catch (Exception invalid) { throw new UploadFailure("Invalid Google upload offset."); }
                    if (offset < 0 || offset > size) throw new UploadFailure("Google upload offset exceeds the file.");
                    block = Math.max(granularity, block / 2 / granularity * granularity);
                    continue;
                }
                offset += count;
                long elapsed = milliseconds() - started, blockElapsed = milliseconds() - blockStarted;
                log("Upload block accepted: bytes=" + count + " ms=" + blockElapsed + " bytesPerSecond="
                        + count * 1000L / Math.max(1, blockElapsed) + " accepted=" + offset + "/" + size);
                if (control != null) control.progress(offset, size, elapsed);
                if (last) {
                    String token = reply.body.trim();
                    if (token.isEmpty()) throw new UploadFailure("Google returned no final upload token.");
                    log("Upload bytes complete: bytes=" + size + " ms=" + elapsed + " bytesPerSecond="
                            + size * 1000L / Math.max(1, elapsed));
                    return token;
                }
                block = nextBlock(block, granularity, cap, blockElapsed);
            }
        } finally { input.close(); }
    }
    public void createMediaItem(String uploadToken) throws Exception {
        JsonObject simple = new JsonObject(); simple.addProperty("uploadToken", uploadToken);
        JsonObject item = new JsonObject(); item.add("simpleMediaItem", simple);
        JsonArray items = new JsonArray(); items.add(item);
        JsonObject body = new JsonObject(); body.add("newMediaItems", items);
        byte[] bytes = body.toString().getBytes("UTF-8");
        log("Upload phase: create media request");
        HttpsURLConnection connection = open("mediaItems:batchCreate", "application/json");
        boolean success = false;
        try {
            OutputStream output = connection.getOutputStream();
            try {
                output.write(bytes); output.flush();
                log("Upload phase: read media response");
                validateMediaResponse(response(connection, "Saving photo"));
                log("Upload phase: media confirmed");
                success = true;
            } finally { try { output.close(); } catch (IOException ignored) {} }
        } finally { if (!success || freshConnections()) connection.disconnect(); }
    }
    private String response(HttpsURLConnection connection, String stage) throws IOException {
        int status = connection.getResponseCode();
        if (status < 200 || status >= 300) throw new UploadFailure(httpMessage(stage, status), status);
        InputStream input = connection.getInputStream();
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096]; int read;
            while ((read = input.read(buffer)) != -1) {
                if (bytes.size() + read > 1024 * 1024) throw new UploadFailure("Server response too large.");
                bytes.write(buffer, 0, read);
            }
            return new String(bytes.toByteArray(), "UTF-8");
        } finally { input.close(); }
    }
    static String httpMessage(String stage, int code) {
        String reason = code == 401 ? "Sign-in expired; sign in again." :
                code == 403 ? "Access denied; check account, API access and permissions." :
                code == 429 ? "Google quota reached; retry later." :
                code >= 500 ? "Google server error; retry later." : "Request rejected; check file type and size.";
        return stage + " HTTP " + code + ": " + reason;
    }
    static void validateMediaResponse(String body) throws IOException {
        try {
            JsonArray results = new JsonParser().parse(body).getAsJsonObject().getAsJsonArray("newMediaItemResults");
            if (results == null || results.size() != 1) throw new UploadFailure("Saving photo returned no confirmed result.");
            JsonObject result = results.get(0).getAsJsonObject();
            JsonObject status = result.getAsJsonObject("status");
            int code = status != null && status.has("code") ? status.get("code").getAsInt() : 0;
            if (code != 0) {
                String reason = code == 3 ? "Unsupported file or invalid upload token." :
                        code == 7 ? "Account access denied." : code == 8 ? "Quota or storage limit reached." :
                        code == 16 ? "Sign-in expired." : "Google could not create this photo.";
                throw new UploadFailure("Saving photo status " + code + ": " + reason);
            }
            JsonObject media = result.getAsJsonObject("mediaItem");
            if (media == null || !media.has("id") || media.get("id").getAsString().isEmpty())
                throw new UploadFailure("Saving photo was not confirmed. Check Google Photos before retrying.");
        } catch (UploadFailure e) { throw e; }
        catch (RuntimeException e) { throw new UploadFailure("Invalid response while saving photo. Check Google Photos before retrying."); }
    }
    static void copyBlock(RandomAccessFile input, OutputStream output, int count) throws IOException {
        byte[] buffer = new byte[Math.min(64 * 1024, Math.max(1, count))];
        int remaining = count;
        while (remaining > 0) {
            int read = input.read(buffer, 0, Math.min(buffer.length, remaining));
            if (read < 0) throw new UploadFailure("Photo changed or ended during upload.");
            output.write(buffer, 0, read);
            remaining -= read;
        }
    }
    static class UploadFailure extends IOException {
        final int httpCode;
        UploadFailure(String message) { this(message, 0); }
        UploadFailure(String message, int code) { super(message); httpCode = code; }
    }
}
