package org.bostwickenator.googlephotos;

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
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;

public class GooglePhotosClient {
    final Credential credential;
    private SSLSocketFactory tls;
    public GooglePhotosClient(Credential credential) { this.credential = credential; }

    void refreshAuthorization() throws IOException {
        Long expires = credential.getExpiresInSeconds();
        if (credential.getAccessToken() == null || (expires != null && expires <= 60)) {
            if (!credential.refreshToken()) throw new UploadFailure("Sign-in expired. Sign in again.");
        }
    }
    private HttpsURLConnection open(String path, String contentType) throws IOException {
        if (tls == null) tls = TlsSupport.create();
        HttpsURLConnection connection = (HttpsURLConnection)
                new URL("https://photoslibrary.googleapis.com/v1/" + path).openConnection();
        connection.setSSLSocketFactory(tls);
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(45000);
        connection.setUseCaches(false);
        connection.setRequestMethod("POST");
        connection.setDoOutput(true);
        connection.setRequestProperty("Authorization", "Bearer " + credential.getAccessToken());
        connection.setRequestProperty("Content-Type", contentType);
        return connection;
    }
    public void httpPhotoPost(File file) throws Exception {
        refreshAuthorization();
        HttpsURLConnection connection = open("uploads", "application/octet-stream");
        try {
            connection.setChunkedStreamingMode(64 * 1024);
            connection.setRequestProperty("X-Goog-Upload-File-Name", file.getName());
            connection.setRequestProperty("X-Goog-Upload-Protocol", "raw");
            InputStream input = new FileInputStream(file);
            try {
                OutputStream output = connection.getOutputStream();
                try { copy(input, output); } finally { output.close(); }
            } finally { input.close(); }
            String token = response(connection, "Photo upload").trim();
            if (token.isEmpty()) throw new UploadFailure("Photo upload returned no upload token.");
            createMediaItem(token);
        } finally { connection.disconnect(); }
    }
    public void createMediaItem(String uploadToken) throws Exception {
        JsonObject simple = new JsonObject(); simple.addProperty("uploadToken", uploadToken);
        JsonObject item = new JsonObject(); item.add("simpleMediaItem", simple);
        JsonArray items = new JsonArray(); items.add(item);
        JsonObject body = new JsonObject(); body.add("newMediaItems", items);
        byte[] bytes = body.toString().getBytes("UTF-8");
        HttpsURLConnection connection = open("mediaItems:batchCreate", "application/json");
        try {
            connection.setFixedLengthStreamingMode(bytes.length);
            OutputStream output = connection.getOutputStream();
            try { output.write(bytes); } finally { output.close(); }
            validateMediaResponse(response(connection, "Saving photo"));
        } finally { connection.disconnect(); }
    }
    private String response(HttpsURLConnection connection, String stage) throws IOException {
        int status = connection.getResponseCode();
        if (status < 200 || status >= 300) throw new UploadFailure(httpMessage(stage, status));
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
    static void copy(InputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[64 * 1024]; int read;
        while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
    }
    static class UploadFailure extends IOException {
        UploadFailure(String message) { super(message); }
    }
}
