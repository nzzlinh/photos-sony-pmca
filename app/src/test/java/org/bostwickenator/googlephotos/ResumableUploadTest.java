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
        assertEquals(Integer.valueOf(262144), client.blocks.get(0));
        assertTrue(client.blocks.contains(1048576));
        for (int i = 0; i < client.blocks.size() - 1; i++) assertEquals(0, client.blocks.get(i) % 262144);
        for (int block : client.blocks) assertTrue(block <= 1048576);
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
        assertEquals(262144, client.accepted);
        assertEquals(0, client.created);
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
        int created, queries;
        boolean loseAck;
        List<Integer> blocks = new ArrayList<>();
        Client(long total, boolean loseAck) {
            super(new Credential(BearerToken.authorizationHeaderAccessMethod()).setAccessToken("test"));
            this.total = total; this.loseAck = loseAck;
        }
        protected int uploadCap() { return 1048576; }
        protected boolean freshConnections() { return false; }
        protected void log(String message) {}
        protected HttpsURLConnection open(URL url, String type) { return new Connection(url); }
        private class Connection extends HttpsURLConnection {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            Map<String, String> headers = new HashMap<>();
            String body = "";
            Connection(URL url) { super(url); }
            public OutputStream getOutputStream() { return output; }
            public int getResponseCode() throws IOException {
                if (url.getPath().endsWith("mediaItems:batchCreate")) {
                    assertEquals(total, accepted); created++;
                    body = "{\"newMediaItemResults\":[{\"mediaItem\":{\"id\":\"confirmed\"}}]}";
                    return 200;
                }
                String command = getRequestProperty("X-Goog-Upload-Command");
                assertEquals(output.size(), Integer.parseInt(getRequestProperty("Content-Length")));
                if ("start".equals(command)) {
                    assertEquals("resumable", getRequestProperty("X-Goog-Upload-Protocol"));
                    headers.put("X-Goog-Upload-URL", "https://photoslibrary.googleapis.com/v1/uploads?upload_id=test");
                    headers.put("X-Goog-Upload-Chunk-Granularity", "262144");
                } else if ("query".equals(command)) {
                    queries++;
                    headers.put("X-Goog-Upload-Status", "active");
                    headers.put("X-Goog-Upload-Size-Received", Long.toString(accepted));
                } else {
                    assertEquals(accepted, Long.parseLong(getRequestProperty("X-Goog-Upload-Offset")));
                    byte[] bytes = output.toByteArray();
                    for (int i = 0; i < bytes.length; i++) assertEquals((byte) ((accepted + i) % 251), bytes[i]);
                    blocks.add(bytes.length); accepted += bytes.length;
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
