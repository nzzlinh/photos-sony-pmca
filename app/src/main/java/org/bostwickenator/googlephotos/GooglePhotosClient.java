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
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.net.ssl.HttpsURLConnection;

public class GooglePhotosClient {
    private static final int COPY_BUFFER_SIZE = 64 * 1024;
    private static final String HOST = "photoslibrary.googleapis.com";
    static final String SETTING_FAST_UPLOAD = "upload_fast";
    final Credential credential;
    private UploadSession interruptedUpload;
    private PhotoStream photoStream;
    private UploadGuard guard;
    private int streamFailures;
    private static final int RECONNECTS = 4;
    private static class UploadSession {
        final File file;
        final long size, modified;
        final URL url;
        final int granularity;
        UploadSession(File file, long size, long modified, URL url, int granularity) {
            this.file = file; this.size = size; this.modified = modified;
            this.url = url; this.granularity = granularity;
        }
        boolean matches(File photo) {
            return file.equals(photo) && size == photo.length() && modified == photo.lastModified();
        }
    }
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
        return SettingsStore.getSettingsStore().getBoolean("upload_small_blocks", false) ? 2 * 1024 * 1024 : 6 * 1024 * 1024;
    }
    protected boolean freshConnections() {
        return SettingsStore.getSettingsStore().getBoolean("upload_fresh_connections", false);
    }
    protected boolean rawStreaming() {
        return SettingsStore.getSettingsStore().getBoolean("upload_raw_streaming", false);
    }
    protected boolean fastUpload() {
        SettingsStore settings = SettingsStore.getSettingsStore();
        if (!settings.getBoolean(SETTING_FAST_UPLOAD, true)) return false;
        try {
            if (guard == null) guard = new UploadGuard(FileGetter.getFile("FAST.TMP"));
            if (guard.begin()) return true;
            log("Upload mode: fast upload turned off, the camera restarted during the last one");
            settings.putBoolean(SETTING_FAST_UPLOAD, false);
        } catch (IOException e) { log("Upload mode: fast upload unavailable, card marker not written"); }
        return false;
    }
    protected PhotoStream createStream() { return new PhotoStream(HOST, 443); }
    protected void log(String message) { Logger.info(message); }
    /** Releases the kept connection once a batch has ended. */
    void close() {
        if (photoStream != null) photoStream.close();
        photoStream = null;
        streamFailures = 0;
        if (guard != null) guard.end();
    }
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
        return open(new URL("https://" + HOST + "/v1/" + path), type);
    }
    public void httpPhotoPost(File file) throws Exception { httpPhotoPost(file, null); }
    public void httpPhotoPost(File file, UploadControl control) throws Exception {
        long started = milliseconds(), size = file.length();
        String token = uploadMedia(file, control);
        checkCancelled(control);
        long saving = milliseconds();
        createMediaItem(token);
        long elapsed = milliseconds() - started;
        log("Upload file confirmed: bytes=" + size + " ms=" + elapsed + " saveMs="
                + (milliseconds() - saving) + " bytesPerSecond=" + size * 1000L / Math.max(1, elapsed));
    }
    String uploadMedia(File file, UploadControl control) throws Exception {
        return finishMedia(beginMedia(file, control), control);
    }
    /** A photo whose bytes are sent. The token is still missing while Google's answer to a fast upload is due. */
    static class MediaUpload {
        final File file;
        final long size, started = milliseconds();
        private PhotoStream.Upload stream;
        private String token;
        MediaUpload(File file) { this.file = file; size = file.length(); }
        boolean finished() { return token != null; }
    }
    MediaUpload beginMedia(File file, UploadControl control) throws Exception {
        MediaUpload upload = new MediaUpload(file);
        checkCancelled(control);
        log("Upload phase: token check");
        refreshAuthorization();
        long size = upload.size;
        if (size <= 0) throw new UploadFailure("Photo is empty or unavailable.");
        int cap = memoryCap();
        if (interruptedUpload != null && !interruptedUpload.matches(file)) interruptedUpload = null;
        boolean fast = interruptedUpload == null && streamFailures < 2 && fastUpload();
        if (interruptedUpload == null && (fast || size <= cap || (rawStreaming() && size <= Integer.MAX_VALUE))) {
            try {
                if (fast) upload.stream = stream(file, control);
                else upload.token = size <= cap ? direct(file, control, upload.started, cap)
                        : rawStream(file, control, upload.started);
            } catch (IOException e) {
                upload.token = retryResumable(file, control, fast ? "fast stream" : size <= cap ? "direct" : "raw stream", e);
            }
        } else upload.token = resumable(file, control);
        return upload; // Even after a stop: all bytes are there, so the photo can still be saved.
    }
    /** Returns the upload token. Uploads must be finished in the order they were begun. */
    String finishMedia(MediaUpload upload, UploadControl control) throws Exception {
        if (upload.token != null) return upload.token;
        try {
            PhotoStream.Response reply = upload.stream.finish(control);
            if (reply.status < 200 || reply.status >= 300)
                throw new UploadFailure(httpMessage("Fast stream", reply.status), reply.status);
            String token = reply.body.trim();
            if (token.isEmpty()) throw new UploadFailure("Google returned no final upload token.");
            streamFailures = 0;
            long elapsed = milliseconds() - upload.started;
            log("Upload bytes complete: bytes=" + upload.size + " ms=" + elapsed + " bytesPerSecond="
                    + upload.size * 1000L / Math.max(1, elapsed));
            upload.token = token;
        } catch (IOException e) {
            upload.token = retryResumable(upload.file, control, "fast stream", e);
        }
        return upload.token;
    }
    private String retryResumable(File file, UploadControl control, String mode, IOException e) throws Exception {
        checkCancelled(control);
        if (e instanceof UploadFailure && ((UploadFailure) e).httpCode < 500) throw e;
        // No media item exists yet; failed raw bytes can be restarted safely.
        if ("fast stream".equals(mode) && !unreachable(e)) streamFailures++;
        log("Upload phase: " + mode + " failed [" + e.getClass().getSimpleName() + ": " + e.getMessage()
                + "], retry with resumable upload");
        for (int attempt = 1; ; attempt++) {
            if (control != null) control.recoverConnection();
            try { return resumable(file, control); }
            catch (IOException lost) {
                checkCancelled(control);
                if (control == null || attempt == RECONNECTS || !unreachable(lost)) throw lost;
                log("Upload phase: network still unreachable [" + lost.getClass().getSimpleName() + "], attempt=" + attempt);
            }
        }
    }
    /** The network itself is gone, as after a Wi-Fi drop; the camera may report it as connected for a few seconds more. */
    static boolean unreachable(IOException e) {
        return e instanceof ConnectException || e instanceof NoRouteToHostException || e instanceof UnknownHostException;
    }
    static int boundedCap(int requested, long headroom) {
        // Reserve three quarters for the UI, TLS and firmware-dependent copies.
        return (int) Math.min(requested, Math.max(0, headroom / 4));
    }
    private int memoryCap() {
        Runtime runtime = Runtime.getRuntime();
        long headroom = runtime.maxMemory() - runtime.totalMemory() + runtime.freeMemory();
        int cap = boundedCap(uploadCap(), headroom);
        log("Upload memory: headroom=" + headroom + " cap=" + cap);
        return cap;
    }
    private static String contentType(File file) {
        String name = file.getName().toLowerCase(java.util.Locale.US);
        return name.endsWith(".jpg") ? "image/jpeg" : name.endsWith(".mp4") ? "video/mp4" : "application/octet-stream";
    }
    private String direct(File file, UploadControl control, long started, int cap) throws Exception {
        RandomAccessFile input = new RandomAccessFile(file, "r");
        try {
            int count = (int) input.length();
            if (count <= 0 || count != file.length() || count > cap)
                throw new UploadFailure("Photo size or available memory changed; retry this file.");
            checkCancelled(control);
            log("Upload mode: direct bytes=" + count);
            HttpsURLConnection request = open("uploads", "application/octet-stream");
            request.setRequestProperty("X-Goog-Upload-Protocol", "raw");
            request.setRequestProperty("X-Goog-Upload-File-Name", file.getName());
            request.setRequestProperty("X-Goog-Upload-Content-Type", contentType(file));
            String token = post(request, input, count, "Direct", new byte[COPY_BUFFER_SIZE]).body.trim();
            if (token.isEmpty()) throw new UploadFailure("Google returned no final upload token.");
            long elapsed = milliseconds() - started;
            log("Upload bytes complete: bytes=" + count + " ms=" + elapsed + " bytesPerSecond="
                    + count * 1000L / Math.max(1, elapsed));
            if (control != null) control.progress(count, count, elapsed);
            return token;
        } finally { input.close(); }
    }
    private PhotoStream.Upload stream(File file, UploadControl control) throws Exception {
        long size = file.length(), started = milliseconds();
        log("Upload mode: fast stream bytes=" + size);
        if (photoStream == null) photoStream = createStream();
        PhotoStream.Upload upload = photoStream.begin("/v1/uploads",
                PhotoStream.header("Authorization", "Bearer " + credential.getAccessToken())
                        + PhotoStream.header("Content-Type", "application/octet-stream")
                        + PhotoStream.header("X-Goog-Upload-Protocol", "raw")
                        + PhotoStream.header("X-Goog-Upload-File-Name", file.getName())
                        + PhotoStream.header("X-Goog-Upload-Content-Type", contentType(file)),
                file, !freshConnections(), control);
        if (control != null) control.progress(size, size, Math.max(1, milliseconds() - started));
        return upload;
    }
    private String rawStream(File file, UploadControl control, long started) throws Exception {
        RandomAccessFile input = new RandomAccessFile(file, "r");
        try {
            int count = (int) input.length();
            if (count <= 0 || count != file.length())
                throw new UploadFailure("Photo size changed before upload; retry this file.");
            checkCancelled(control);
            log("Upload mode: raw-stream bytes=" + count);
            HttpsURLConnection request = open("uploads", "application/octet-stream");
            request.setRequestProperty("X-Goog-Upload-Protocol", "raw");
            request.setRequestProperty("X-Goog-Upload-File-Name", file.getName());
            request.setRequestProperty("X-Goog-Upload-Content-Type", contentType(file));
            String token = post(request, input, count, "Raw stream", new byte[COPY_BUFFER_SIZE], true).body.trim();
            if (token.isEmpty()) throw new UploadFailure("Google returned no final upload token.");
            long elapsed = milliseconds() - started;
            log("Upload bytes complete: bytes=" + count + " ms=" + elapsed + " bytesPerSecond="
                    + count * 1000L / Math.max(1, elapsed));
            if (control != null) control.progress(count, count, elapsed);
            return token;
        } finally { input.close(); }
    }
    private static void checkCancelled(UploadControl control) throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted() || (control != null && control.isCancelled()))
            throw new InterruptedIOException("Upload stopped");
    }
    private static long milliseconds() { return System.nanoTime() / 1000000; }
    static URL sessionUrl(String value) throws IOException {
        try {
            URL url = new URL(value);
            if (!"https".equals(url.getProtocol()) || !HOST.equals(url.getHost())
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
    private Reply post(HttpsURLConnection connection, RandomAccessFile input, int count, String stage,
                       byte[] copyBuffer) throws IOException {
        return post(connection, input, count, stage, copyBuffer, false);
    }
    private Reply post(HttpsURLConnection connection, RandomAccessFile input, int count, String stage,
                       byte[] copyBuffer, boolean chunked) throws IOException {
        boolean success = false;
        OutputStream output = null;
        long started = milliseconds();
        try {
            if (chunked) {
                // Android 2.3 honors this header without activating its newer streaming APIs.
                // Those APIs caused camera resets during earlier hardware tests.
                connection.setRequestProperty("Transfer-Encoding", "chunked");
            } else {
                // Default buffered requests avoid the streaming paths active during the observed resets.
                // Resumable requests are bounded by one block; raw requests are admitted only when
                // the entire request fits the memory budget.
                connection.setRequestProperty("Content-Length", Integer.toString(count));
            }
            log("Upload phase: " + stage + " connect");
            output = connection.getOutputStream();
            long connected = milliseconds();
            if (input != null) copyBlock(input, output, count, copyBuffer);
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
        long size = file.length(), modified = file.lastModified(), started = milliseconds();
        if (size <= 0) throw new UploadFailure("Photo is empty or unavailable.");
        long offset = 0;
        if (interruptedUpload != null && !interruptedUpload.matches(file)) interruptedUpload = null;
        if (interruptedUpload != null) {
            try {
                Reply state = queryUpload(interruptedUpload.url);
                if ("active".equals(state.status)) {
                    offset = acceptedOffset(state, size);
                    log("Upload retry: resumed accepted=" + offset + "/" + size);
                    if (control != null) control.progress(offset, size, Math.max(1, milliseconds() - started));
                } else interruptedUpload = null; // No media was created; restart terminated byte sessions safely.
            } catch (UploadFailure e) {
                if (e.httpCode != 404 && e.httpCode != 410) throw e;
                interruptedUpload = null;
            }
        }
        if (interruptedUpload == null) {
            HttpsURLConnection start = open("uploads", "application/octet-stream");
            start.setRequestProperty("X-Goog-Upload-Protocol", "resumable");
            start.setRequestProperty("X-Goog-Upload-Command", "start");
            start.setRequestProperty("X-Goog-Upload-Raw-Size", Long.toString(size));
            start.setRequestProperty("X-Goog-Upload-File-Name", file.getName());
            start.setRequestProperty("X-Goog-Upload-Content-Type", contentType(file));
            Reply initial = post(start, null, 0, "Session", null);
            URL session = sessionUrl(initial.session);
            int granularity;
            try { granularity = Integer.parseInt(initial.granularity); }
            catch (Exception e) { throw new UploadFailure("Google returned an invalid upload block size."); }
            interruptedUpload = new UploadSession(file, size, modified, session, granularity);
        }
        URL session = interruptedUpload.url;
        int granularity = interruptedUpload.granularity;
        int cap = memoryCap();
        if (granularity <= 0 || granularity > cap) throw new UploadFailure("Insufficient memory for Google's upload block size.");
        cap = cap / granularity * granularity;
        int block = cap;
        int recoveries = 0;
        log("Upload mode: resumable granularity=" + granularity + " cap=" + cap + " fresh=" + freshConnections());
        RandomAccessFile input = new RandomAccessFile(file, "r");
        byte[] copyBuffer = new byte[COPY_BUFFER_SIZE];
        try {
            while (true) {
                checkCancelled(control);
                if (input.length() != size || file.lastModified() != modified) throw new UploadFailure("Photo changed during upload.");
                int count = (int) Math.min(block, size - offset);
                boolean last = offset + count == size;
                input.seek(offset);
                HttpsURLConnection request = open(session, "application/octet-stream");
                request.setRequestProperty("X-Goog-Upload-Command", last ? "upload, finalize" : "upload");
                request.setRequestProperty("X-Goog-Upload-Offset", Long.toString(offset));
                long blockStarted = milliseconds();
                log("Upload block: offset=" + offset + " bytes=" + count);
                Reply reply;
                try { reply = post(request, input, count, "Block", copyBuffer); }
                catch (IOException e) {
                    checkCancelled(control);
                    if (e instanceof UploadFailure && (((UploadFailure) e).httpCode < 500)) throw e;
                    if (++recoveries > 2) throw e;
                    log("Upload phase: recover and query accepted offset");
                    if (control != null) control.recoverConnection();
                    Reply state = queryUpload(session);
                    if (!"active".equals(state.status)) throw new UploadFailure("Upload session ended without a token; retry this file.");
                    offset = acceptedOffset(state, size);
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
                    interruptedUpload = null;
                    log("Upload bytes complete: bytes=" + size + " ms=" + elapsed + " bytesPerSecond="
                            + size * 1000L / Math.max(1, elapsed));
                    return token;
                }
                block = nextBlock(block, granularity, cap, blockElapsed);
            }
        } finally { input.close(); }
    }
    private Reply queryUpload(URL session) throws IOException {
        HttpsURLConnection query = open(session, "application/octet-stream");
        query.setRequestProperty("X-Goog-Upload-Command", "query");
        return post(query, null, 0, "Query", null);
    }
    private static long acceptedOffset(Reply state, long size) throws IOException {
        long offset;
        try { offset = Long.parseLong(state.received); }
        catch (Exception invalid) { throw new UploadFailure("Invalid Google upload offset."); }
        if (offset < 0 || offset > size) throw new UploadFailure("Google upload offset exceeds the file.");
        return offset;
    }
    public void createMediaItem(String uploadToken) throws Exception {
        MediaResult result = createMediaItems(Collections.singletonList(uploadToken)).get(0);
        if (result.problem != null) throw new UploadFailure("Saving photo: " + result.problem
                + (result.uncertain ? " Check Google Photos before retrying." : ""));
    }
    /** Google decides about each photo on its own: some may be saved and others not. */
    List<MediaResult> createMediaItems(List<String> uploadTokens) throws Exception {
        if (uploadTokens == null || uploadTokens.isEmpty()) throw new UploadFailure("No upload tokens to save.");
        refreshAuthorization(); // Large files can outlast the access token.
        JsonArray items = new JsonArray();
        for (String uploadToken : uploadTokens) {
            if (uploadToken == null || uploadToken.trim().isEmpty()) throw new UploadFailure("Google returned no upload token.");
            JsonObject simple = new JsonObject(); simple.addProperty("uploadToken", uploadToken);
            JsonObject item = new JsonObject(); item.add("simpleMediaItem", simple);
            items.add(item);
        }
        JsonObject body = new JsonObject(); body.add("newMediaItems", items);
        byte[] bytes = body.toString().getBytes("UTF-8");
        String stage = uploadTokens.size() == 1 ? "Saving photo" : "Saving photos";
        long started = milliseconds();
        log("Upload phase: create media request count=" + uploadTokens.size());
        HttpsURLConnection connection = open("mediaItems:batchCreate", "application/json");
        boolean success = false;
        try {
            connection.setRequestProperty("Content-Length", Integer.toString(bytes.length));
            OutputStream output = connection.getOutputStream();
            try {
                output.write(bytes); output.flush();
                log("Upload phase: read media response");
                List<MediaResult> results = mediaResults(response(connection, stage), uploadTokens);
                int confirmed = 0;
                for (MediaResult result : results) if (result.problem == null) confirmed++;
                log("Upload phase: media confirmed count=" + confirmed + " of=" + uploadTokens.size() + " ms=" + (milliseconds() - started));
                success = true;
                return results;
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
    /** What Google answered about one photo. */
    static class MediaResult {
        /** Null once saved. */
        final String problem;
        /** The photo may have been saved without Google saying so. */
        final boolean uncertain;
        /** The next photos would fail in the same way. */
        final boolean ends;
        MediaResult(String problem, boolean uncertain, boolean ends) {
            this.problem = problem; this.uncertain = uncertain; this.ends = ends;
        }
    }
    /** One result per token, in their order. Fails only when the answer does not cover every photo. */
    static List<MediaResult> mediaResults(String body, List<String> uploadTokens) throws IOException {
        try {
            int expected = uploadTokens.size();
            JsonArray answers = new JsonParser().parse(body).getAsJsonObject().getAsJsonArray("newMediaItemResults");
            MediaResult[] results = new MediaResult[expected];
            if (expected == 0 || answers == null || answers.size() != expected) throw incomplete(expected);
            for (int i = 0; i < expected; i++) {
                JsonObject answer = answers.get(i).getAsJsonObject();
                int index = answer.has("uploadToken") ? uploadTokens.indexOf(answer.get("uploadToken").getAsString()) : i;
                if (index < 0 || results[index] != null) throw incomplete(expected);
                results[index] = mediaResult(answer);
            }
            return Arrays.asList(results);
        } catch (UploadFailure e) { throw e; }
        catch (RuntimeException e) { throw new UploadFailure("Invalid response while saving photo. Check Google Photos before retrying."); }
    }
    private static UploadFailure incomplete(int expected) {
        return new UploadFailure(expected == 1 ? "Saving photo returned no confirmed result." : "Saving photos returned an incomplete result.");
    }
    private static MediaResult mediaResult(JsonObject answer) {
        JsonObject status = answer.getAsJsonObject("status");
        int code = status != null && status.has("code") ? status.get("code").getAsInt() : 0;
        if (code != 0) {
            String reason = code == 3 ? "Unsupported file or invalid upload token." :
                    code == 7 ? "Account access denied." : code == 8 ? "Quota or storage limit reached." :
                    code == 16 ? "Sign-in expired." : "Google could not create this photo.";
            return new MediaResult(reason + " (status " + code + ")", false, code == 7 || code == 8 || code == 16);
        }
        JsonObject media = answer.getAsJsonObject("mediaItem");
        if (media == null || !media.has("id") || media.get("id").getAsString().isEmpty())
            return new MediaResult("Not confirmed by Google.", true, true);
        return new MediaResult(null, false, false);
    }
    static void copyBlock(RandomAccessFile input, OutputStream output, int count) throws IOException {
        copyBlock(input, output, count, new byte[Math.min(COPY_BUFFER_SIZE, Math.max(1, count))]);
    }
    private static void copyBlock(RandomAccessFile input, OutputStream output, int count, byte[] buffer) throws IOException {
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
