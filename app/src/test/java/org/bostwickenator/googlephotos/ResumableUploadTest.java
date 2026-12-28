package org.bostwickenator.googlephotos;

import com.google.api.client.auth.oauth2.BearerToken;
import com.google.api.client.auth.oauth2.Credential;
import java.io.*;
import java.net.*;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class ResumableUploadTest {
    @Rule public TemporaryFolder directory = new TemporaryFolder();
    private File photo(int size) throws Exception {
        File file = directory.newFile("photo.JPG");
        FileOutputStream output = new FileOutputStream(file);
        byte[] data = new byte[size];
        for (int i = 0; i < size; i++) data[i] = (byte) (i % 251);
        output.write(data); output.close();
        return file;
    }
    @Test public void boundedAlignedBlocksPreserveBytesAndCreateExactlyOneMediaItem() throws Exception {
        File file = photo(2400003);
        Client client = new Client(file.length(), false);
        client.httpPhotoPost(file);
        assertEquals(file.length(), client.accepted);
        assertEquals(1, client.created);
        assertTrue(client.blocks.size() > 2);
        assertEquals(Integer.valueOf(1048576), client.blocks.get(0));
        assertTrue(client.blocks.contains(1048576));
        for (int i = 0; i < client.blocks.size() - 1; i++) assertEquals(0, client.blocks.get(i) % 262144);
        for (int block : client.blocks) assertTrue(block <= 1048576);
    }
    @Test public void largerBudgetReducesRequestsWithoutExceedingCap() throws Exception {
        File file = photo(4 * 1024 * 1024 + 131072);
        Client client = new Client(file.length(), false);
        client.cap = 2304 * 1024;
        client.httpPhotoPost(file);
        assertEquals(2, client.blocks.size());
        assertEquals(Integer.valueOf(client.cap), client.blocks.get(0));
        assertEquals(file.length(), client.accepted);
        assertEquals(1, client.created);
        for (int block : client.blocks) assertTrue(block <= client.cap);
    }
    @Test public void lostAcknowledgementQueriesServerInsteadOfResendingAcceptedBytes() throws Exception {
        File file = photo(1300001);
        Client client = new Client(file.length(), true);
        client.httpPhotoPost(file);
        assertEquals(1, client.queries);
        assertEquals(file.length(), client.accepted);
        assertEquals(1, client.created);
    }
    @Test public void stopAfterFirstBlockDoesNotCreateMedia() throws Exception {
        File file = photo(1300001);
        Client client = new Client(file.length(), false);
        final boolean[] stop = {false};
        try {
            client.httpPhotoPost(file, new GooglePhotosClient.UploadControl() {
                public boolean isCancelled() { return stop[0]; }
                public void progress(long sent, long total, long elapsed) { stop[0] = true; }
                public void recoverConnection() {}
            });
            fail("Cancelled upload completed");
        } catch (InterruptedIOException expected) {}
        assertEquals(1048576, client.accepted);
        assertEquals(0, client.created);
    }
    @Test public void manualRetryQueriesRetainedSessionAfterAutomaticRecoveriesAreExhausted() throws Exception {
        File file = photo(8 * 1024 * 1024 + 3);
        Client client = interruptedClient(file);
        long acceptedBeforeRetry = client.accepted;
        final long[] resumedAt = {-1};
        client.httpPhotoPost(file, new GooglePhotosClient.UploadControl() {
            public boolean isCancelled() { return false; }
            public void progress(long sent, long total, long elapsed) { if (resumedAt[0] < 0) resumedAt[0] = sent; }
            public void recoverConnection() {}
        });
        assertEquals(acceptedBeforeRetry, resumedAt[0]);
        assertEquals(1, client.sessions);
        assertEquals(3, client.queries);
        assertEquals(file.length(), client.accepted);
        assertEquals(1, client.created);
    }
    @Test public void changedSourceAndTerminatedSessionsRestartOnlyTheInterruptedFile() throws Exception {
        File file = photo(8 * 1024 * 1024 + 3);
        Client changed = interruptedClient(file);
        assertTrue(file.setLastModified(file.lastModified() + 2000));
        changed.httpPhotoPost(file);
        assertEquals(2, changed.sessions);
        assertEquals(2, changed.queries);
        assertEquals(1, changed.created);
        Client ended = interruptedClient(file);
        ended.queryStatus = "final";
        ended.httpPhotoPost(file);
        assertEquals(2, ended.sessions);
        assertEquals(3, ended.queries);
        assertEquals(1, ended.created);
    }
    @Test public void manualRetryRejectsAnOffsetBeyondTheSource() throws Exception {
        File file = photo(8 * 1024 * 1024 + 3);
        Client client = interruptedClient(file);
        client.queryOffset = Long.toString(file.length() + 1);
        int blocksBeforeRetry = client.blocks.size();
        try { client.httpPhotoPost(file); fail("Invalid resume offset accepted"); }
        catch (IOException expected) { assertTrue(expected.getMessage().contains("offset")); }
        assertEquals(blocksBeforeRetry, client.blocks.size());
        assertEquals(1, client.sessions);
        assertEquals(0, client.created);
    }
    @Test public void expiredSessionCanRestartWithoutRepeatingMediaCreation() throws Exception {
        File file = photo(8 * 1024 * 1024 + 3);
        Client client = interruptedClient(file);
        client.queryHttpCode = 410;
        client.httpPhotoPost(file);
        assertEquals(2, client.sessions);
        assertEquals(3, client.queries);
        assertEquals(file.length(), client.accepted);
        assertEquals(1, client.created);
    }
    private Client interruptedClient(File file) throws Exception {
        Client client = new Client(file.length(), false);
        client.blockFailures = 3;
        try { client.httpPhotoPost(file); fail("Network failure was ignored"); }
        catch (SocketTimeoutException expected) {}
        assertEquals(2, client.queries);
        assertTrue(client.accepted > 0 && client.accepted < file.length());
        assertEquals(0, client.created);
        return client;
    }
    @Test public void smallPhotoSkipsSessionAndConfirmsOnlyAfterToken() throws Exception {
        File file = photo(700003);
        Client client = new Client(file.length(), false);
        client.httpPhotoPost(file);
        assertEquals(0, client.sessions);
        assertEquals(file.length(), client.accepted);
        assertEquals(1, client.blocks.size());
        assertEquals(1, client.created);
        client = new Client(file.length(), false);
        client.emptyToken = true;
        try { client.httpPhotoPost(file); fail("Missing token accepted"); }
        catch (IOException expected) { assertTrue(expected.getMessage().contains("token")); }
        assertEquals(0, client.created);
    }
    @Test public void directNetworkFailureFallsBackToResumableAndMemoryCapReservesHeadroom() throws Exception {
        File file = photo(700003);
        Client client = new Client(file.length(), true);
        client.httpPhotoPost(file);
        assertEquals(1, client.sessions);
        assertEquals(1, client.created);
        assertEquals(file.length(), client.accepted);
        assertEquals(0, client.queries);
        assertEquals(5 * 1024 * 1024, GooglePhotosClient.boundedCap(6 * 1024 * 1024, 20L * 1024 * 1024));
        assertEquals(2 * 1024 * 1024, GooglePhotosClient.boundedCap(2 * 1024 * 1024, 20L * 1024 * 1024));
        assertEquals(0, GooglePhotosClient.boundedCap(6 * 1024 * 1024, -1));
    }
    @Test public void largePhotoCanUseRawChunkedStreamWithoutSession() throws Exception {
        File file = photo(1300001);
        Client client = new Client(file.length(), false);
        client.streamRaw = true;
        client.httpPhotoPost(file);
        assertEquals(0, client.sessions);
        assertEquals(file.length(), client.accepted);
        assertEquals(1, client.blocks.size());
        assertEquals(1, client.created);
    }
    @Test public void fastStreamIsUsedFirstAndFallsBackWithoutCreatingTwice() throws Exception {
        File file = photo(1300001);
        final int[] status = {200};
        final int[] calls = {0};
        PhotoStream stream = new PhotoStream("localhost", 1) {
            @Override Upload begin(String path, String headers, File source, boolean keepAlive,
                                   GooglePhotosClient.UploadControl control) {
                calls[0]++;
                assertEquals("/v1/uploads", path);
                assertTrue(headers.contains("X-Goog-Upload-Protocol: raw\r\n"));
                assertTrue(headers.contains("X-Goog-Upload-Content-Type: image/jpeg\r\n"));
                return new Upload(path, headers, source, keepAlive) {
                    @Override Response finish(GooglePhotosClient.UploadControl control) throws IOException {
                        if (status[0] == 0) throw new SocketTimeoutException("stalled");
                        Response response = new Response();
                        response.status = status[0]; response.body = "fast-token\n";
                        return response;
                    }
                };
            }
        };
        Client client = new Client(0, false); // The fake server sees the media request only.
        client.stream = stream;
        client.httpPhotoPost(file);
        assertEquals(1, client.created);
        assertEquals(0, client.sessions + client.blocks.size());

        client = new Client(file.length(), false);
        client.stream = stream;
        status[0] = 0;
        client.httpPhotoPost(file);
        assertEquals(1, client.sessions);
        assertEquals(1, client.created);
        client.httpPhotoPost(file);
        client.httpPhotoPost(file);
        assertEquals("Fast upload must rest after two failures", 3, calls[0]);
        assertEquals(3, client.created);

        client = new Client(file.length(), false);
        client.stream = stream;
        status[0] = 401;
        try { client.httpPhotoPost(file); fail("Rejected sign-in accepted"); }
        catch (GooglePhotosClient.UploadFailure expected) { assertEquals(401, expected.httpCode); }
        assertEquals(0, client.created + client.sessions);
    }
    @Test public void uploadWaitsForTheNetworkInsteadOfGivingUp() throws Exception {
        File file = photo(1300001);
        PhotoStream offline = new PhotoStream("localhost", 1) {
            @Override Upload begin(String path, String headers, File source, boolean keepAlive,
                                   GooglePhotosClient.UploadControl control) throws IOException {
                throw new ConnectException("Network is unreachable");
            }
        };
        final int[] waits = {0};
        final boolean[] stop = {false};
        GooglePhotosClient.UploadControl control = new GooglePhotosClient.UploadControl() {
            public boolean isCancelled() { return stop[0]; }
            public void progress(long sent, long total, long elapsed) {}
            public void recoverConnection() { waits[0]++; }
        };
        Client client = new Client(file.length(), false);
        client.stream = offline;
        client.startFailures = 2;
        client.httpPhotoPost(file, control);
        assertEquals(3, waits[0]);
        assertEquals(1, client.sessions);
        assertEquals(1, client.created);

        waits[0] = 0;
        client.startFailures = 100;
        try { client.httpPhotoPost(file, control); fail("Missing network ignored"); }
        catch (ConnectException expected) {}
        assertEquals("Waiting must end", 4, waits[0]);
        assertEquals(1, client.created);

        // A lost network says nothing about the fast upload, so it is still tried first.
        final int[] begun = {0};
        client.stream = new PhotoStream("localhost", 1) {
            @Override Upload begin(String path, String headers, File source, boolean keepAlive,
                                   GooglePhotosClient.UploadControl control) throws IOException {
                begun[0]++;
                throw new ConnectException("Network is unreachable");
            }
        };
        Client other = new Client(file.length(), false);
        other.stream = client.stream;
        for (int i = 0; i < 3; i++) other.httpPhotoPost(file, control);
        assertEquals(3, begun[0]);

        waits[0] = 0;
        other.startFailures = 100;
        stop[0] = true;
        try { other.httpPhotoPost(file, control); fail("Stopped upload completed"); }
        catch (InterruptedIOException expected) {}
        assertEquals(0, waits[0]);
    }
    @Test public void networkLostDuringABlockResumesFromTheAcceptedBytes() throws Exception {
        File file = photo(8 * 1024 * 1024 + 3);
        Client client = new Client(file.length(), true);
        client.stream = new PhotoStream("localhost", 1) {
            @Override Upload begin(String path, String headers, File source, boolean keepAlive,
                                   GooglePhotosClient.UploadControl control) throws IOException {
                throw new ConnectException("Network is unreachable");
            }
        };
        client.queryFailures = 2;
        client.httpPhotoPost(file, new GooglePhotosClient.UploadControl() {
            public boolean isCancelled() { return false; }
            public void progress(long sent, long total, long elapsed) {}
            public void recoverConnection() {}
        });
        assertEquals(1, client.sessions);
        assertEquals(file.length(), client.accepted);
        assertEquals(1, client.created);
    }
    @Test public void mediaBatchSendsAllTokensInOneConfirmation() throws Exception {
        Client client = new Client(0, false);
        client.createMediaItems(Arrays.asList("one", "two", "three"));
        assertEquals(1, client.mediaRequests);
        assertEquals(3, client.mediaItems);
    }
    @Test public void sessionTargetsAndAdaptiveSizesAreValidated() throws Exception {
        assertEquals("photoslibrary.googleapis.com", GooglePhotosClient.sessionUrl("https://photoslibrary.googleapis.com/v1/uploads?upload_id=test").getHost());
        for (String value : new String[] {"http://photoslibrary.googleapis.com/", "https://example.com/", "https://user@photoslibrary.googleapis.com/", "https://photoslibrary.googleapis.com:8080/", "invalid"}) {
            try { GooglePhotosClient.sessionUrl(value); fail("Untrusted session accepted"); }
            catch (IOException expected) {}
        }
        assertEquals(524288, GooglePhotosClient.nextBlock(262144, 262144, 1048576, 1000));
        assertEquals(1048576, GooglePhotosClient.nextBlock(1048576, 262144, 1048576, 1000));
        assertEquals(262144, GooglePhotosClient.nextBlock(524288, 262144, 1048576, 25000));
    }
    @Test public void partialReadsPreserveBlockBoundariesAndPrematureEofFails() throws Exception {
        File file = photo(200000);
        RandomAccessFile input = new RandomAccessFile(file, "r") {
            @Override public int read(byte[] buffer, int offset, int length) throws IOException {
                return super.read(buffer, offset, Math.min(length, 137));
            }
        };
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            GooglePhotosClient.copyBlock(input, output, 150001);
            assertEquals(150001, input.getFilePointer());
            byte[] bytes = output.toByteArray();
            assertEquals(150001, bytes.length);
            for (int i = 0; i < bytes.length; i++) assertEquals((byte) (i % 251), bytes[i]);
            try { GooglePhotosClient.copyBlock(input, new ByteArrayOutputStream(), 50000); fail("Truncated source accepted"); }
            catch (IOException expected) { assertTrue(expected.getMessage().contains("ended")); }
        } finally { input.close(); }
    }
    private static class Client extends GooglePhotosClient {
        final long total;
        long accepted;
        int created, queries, sessions, mediaRequests, mediaItems;
        int cap = 1048576;
        boolean loseAck, emptyToken, streamRaw;
        PhotoStream stream;
        int blockFailures, startFailures, queryFailures, queryHttpCode = 200;
        String queryStatus = "active", queryOffset;
        List<Integer> blocks = new ArrayList<>();
        Client(long total, boolean loseAck) {
            super(new Credential(BearerToken.authorizationHeaderAccessMethod()).setAccessToken("test"));
            this.total = total; this.loseAck = loseAck;
        }
        protected int uploadCap() { return cap; }
        protected boolean freshConnections() { return false; }
        protected boolean rawStreaming() { return streamRaw; }
        protected boolean fastUpload() { return stream != null; }
        protected PhotoStream createStream() { return stream; }
        protected void log(String message) {}
        protected HttpsURLConnection open(URL url, String type) { return new Connection(url); }
        private class Connection extends HttpsURLConnection {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            Map<String, String> headers = new HashMap<>();
            Map<String, String> requestHeaders = new HashMap<>();
            String body = "";
            Connection(URL url) { super(url); }
            public void setRequestProperty(String name, String value) { requestHeaders.put(name, value); }
            public String getRequestProperty(String name) { return requestHeaders.get(name); }
            public OutputStream getOutputStream() { return output; }
            public int getResponseCode() throws IOException {
                if (url.getPath().endsWith("mediaItems:batchCreate")) {
                    assertEquals(output.size(), Integer.parseInt(getRequestProperty("Content-Length")));
                    assertEquals(total, accepted); created++;
                    String request = new String(output.toByteArray(), "UTF-8");
                    int count = 0, position = -1;
                    while ((position = request.indexOf("\"uploadToken\"", position + 1)) >= 0) count++;
                    mediaRequests++; mediaItems += count;
                    StringBuilder results = new StringBuilder("{\"newMediaItemResults\":[");
                    for (int i = 0; i < count; i++) {
                        if (i > 0) results.append(',');
                        results.append("{\"mediaItem\":{\"id\":\"confirmed\"}}");
                    }
                    body = results.append("]}").toString();
                    return 200;
                }
                String command = getRequestProperty("X-Goog-Upload-Command");
                boolean raw = "raw".equals(getRequestProperty("X-Goog-Upload-Protocol"));
                if (!(raw && "chunked".equals(getRequestProperty("Transfer-Encoding"))))
                    assertEquals(output.size(), Integer.parseInt(getRequestProperty("Content-Length")));
                if (raw) {
                    assertEquals("image/jpeg", getRequestProperty("X-Goog-Upload-Content-Type"));
                    if ("chunked".equals(getRequestProperty("Transfer-Encoding")))
                        assertNull(getRequestProperty("Content-Length"));
                    assertEquals(total, output.size());
                    byte[] bytes = output.toByteArray();
                    for (int i = 0; i < bytes.length; i++) assertEquals((byte) (i % 251), bytes[i]);
                    accepted = bytes.length; blocks.add(bytes.length);
                    if (loseAck) { loseAck = false; throw new SocketTimeoutException("Lost response"); }
                    body = emptyToken ? "" : "test-token";
                } else if ("start".equals(command)) {
                    if (startFailures > 0) { startFailures--; throw new ConnectException("Network is unreachable"); }
                    sessions++; accepted = 0;
                    assertEquals("resumable", getRequestProperty("X-Goog-Upload-Protocol"));
                    headers.put("X-Goog-Upload-URL", "https://photoslibrary.googleapis.com/v1/uploads?upload_id=test");
                    headers.put("X-Goog-Upload-Chunk-Granularity", "262144");
                } else if ("query".equals(command)) {
                    if (queryFailures > 0) { queryFailures--; throw new ConnectException("Network is unreachable"); }
                    queries++;
                    headers.put("X-Goog-Upload-Status", queryStatus);
                    headers.put("X-Goog-Upload-Size-Received", queryOffset == null ? Long.toString(accepted) : queryOffset);
                    return queryHttpCode;
                } else {
                    assertEquals(accepted, Long.parseLong(getRequestProperty("X-Goog-Upload-Offset")));
                    byte[] bytes = output.toByteArray();
                    for (int i = 0; i < bytes.length; i++) assertEquals((byte) ((accepted + i) % 251), bytes[i]);
                    blocks.add(bytes.length); accepted += bytes.length;
                    if (blockFailures > 0) { blockFailures--; throw new SocketTimeoutException("Network disconnected"); }
                    if (loseAck) { loseAck = false; throw new SocketTimeoutException("Lost response"); }
                    if (command.contains("finalize")) { assertEquals(total, accepted); body = "test-token"; }
                }
                return 200;
            }
            public InputStream getInputStream() throws IOException { return new ByteArrayInputStream(body.getBytes("UTF-8")); }
            public String getHeaderField(String name) { return headers.get(name); }
            public void setFixedLengthStreamingMode(int size) { throw new AssertionError("Native streaming must not be enabled"); }
            public void setChunkedStreamingMode(int size) { throw new AssertionError("Native streaming must not be enabled"); }
            public String getCipherSuite() { return "test"; }
            public java.security.cert.Certificate[] getLocalCertificates() { return null; }
            public java.security.cert.Certificate[] getServerCertificates() { return null; }
            public void disconnect() {}
            public boolean usingProxy() { return false; }
            public void connect() { throw new AssertionError("Test must not use the network"); }
        }
    }
}
