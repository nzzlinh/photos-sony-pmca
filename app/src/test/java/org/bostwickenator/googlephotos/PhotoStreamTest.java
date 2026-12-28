package org.bostwickenator.googlephotos;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

/** Runs the real sender against a local server; only TLS is left out. */
public class PhotoStreamTest {
    @Rule public TemporaryFolder directory = new TemporaryFolder();
    private static final String OK = "HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\ntoken";
    private Server server;
    private Stream stream;

    @After public void stop() throws Exception {
        if (stream != null) stream.close();
        if (server != null) server.close();
    }
    private File photo(int size) throws Exception {
        File file = directory.newFile();
        byte[] data = new byte[size];
        for (int i = 0; i < size; i++) data[i] = (byte) (i % 251);
        FileOutputStream output = new FileOutputStream(file);
        output.write(data); output.close();
        return file;
    }
    private void serve(String... answers) throws Exception {
        server = new Server(answers);
        stream = new Stream(server.socket.getLocalPort());
    }

    @Test public void everyByteArrivesInOrderOverOneKeptConnection() throws Exception {
        serve(OK, "HTTP/1.1 100 Continue\r\n\r\nHTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n3;x=1\r\ntok\r\n2\r\nen\r\n0\r\nTrailer: 1\r\n\r\n",
                "HTTP/1.1 503 Busy\r\nConnection: close\r\n\r\nlater", OK);
        for (int size : new int[] {1, PhotoStream.BLOCK_SIZE, 3 * 1024 * 1024 + 17, 700001}) {
            PhotoStream.Response response = stream.send("/v1/uploads", "X-Test: 1\r\n", photo(size), true, null);
            boolean busy = size > 1024 * 1024;
            assertEquals(busy ? 503 : 200, response.status);
            assertEquals(busy ? "later" : "token", response.body);
        }
        assertEquals(Arrays.asList(1, 65536, 3145745, 700001), server.sizes);
        assertEquals("The closing answer must end the first connection", 2, server.connections.get());
        assertNull(server.problem);
        assertTrue(server.head.startsWith("POST /v1/uploads HTTP/1.1\r\nHost: localhost\r\nX-Test: 1\r\nContent-Length: 700001\r\n"));
    }
    @Test public void nextPhotoIsSentWhileTheAnswerIsDue() throws Exception {
        serve(OK, "HTTP/1.1 200 OK\r\nContent-Length: 6\r\n\r\nsecond", OK);
        server.parallel = true;
        server.answerDelay = 800;
        long started = System.nanoTime();
        PhotoStream.Upload first = stream.begin("/", "", photo(300001), true, null);
        assertTrue("begin must not wait for the answer", System.nanoTime() - started < 600000000L);
        PhotoStream.Upload second = stream.begin("/", "", photo(300002), true, null);
        assertEquals("token", first.finish(null).body);
        assertEquals("second", second.finish(null).body);
        assertTrue("Both answers must be awaited together", System.nanoTime() - started < 1500000000L);
        stream.send("/", "", photo(300003), true, null);
        assertEquals("Both connections stay usable", 2, server.connections.get());
        assertEquals(Arrays.asList(300001, 300002, 300003), server.sizes);
        assertNull(server.problem);
        stream.begin("/", "", photo(10), true, null);
        stream.close(); // Must end the unfinished upload as well.
        for (int i = 0; i < 20 && senders() > 0; i++) Thread.sleep(100);
        assertEquals(0, senders());
    }
    @Test public void sendBufferIsOnlyFixedWhenThatEnlargesIt() throws Exception {
        // What the socket grants (-1: refuses), and how many sockets one upload then takes.
        for (int[] expected : new int[][] {{Integer.MAX_VALUE, 1}, {1000, 2}, {-1, 2}}) {
            final int granted = expected[0];
            final List<Socket> sockets = new ArrayList<Socket>();
            final StringBuilder log = new StringBuilder();
            server = new Server(OK);
            stream = new Stream(server.socket.getLocalPort()) {
                @Override protected void log(String message) { log.append(message).append('\n'); }
                @Override protected Socket newSocket() {
                    Socket socket = new Socket() {
                        @Override public void setSendBufferSize(int size) throws SocketException {
                            if (granted < 0) throw new SocketException("not allowed");
                        }
                        @Override public int getSendBufferSize() { return granted; }
                    };
                    sockets.add(socket);
                    return socket;
                }
            };
            assertEquals(200, stream.send("/", "", photo(300001), true, null).status);
            assertEquals(expected[1], sockets.size());
            assertTrue("The last one is in use", sockets.get(sockets.size() - 1).isConnected());
            if (sockets.size() > 1) assertTrue("The first one is released", sockets.get(0).isClosed());
            assertTrue(log.toString(), log.indexOf("Upload buffer: asked=262144 granted=" + granted + " ") >= 0
                    && log.indexOf(" kept=" + (expected[1] == 1)) >= 0
                    && log.indexOf("refused=java.net.SocketException: not allowed") >= 0 == granted < 0);
            stop();
        }
    }
    @Test public void droppedKeptConnectionIsReplacedOnce() throws Exception {
        serve(OK, OK);
        server.dropAfterAnswer = true;
        stream.send("/", "", photo(1000), true, null);
        Thread.sleep(100);
        assertEquals(200, stream.send("/", "", photo(400000), true, null).status);
        assertEquals(2, server.connections.get());
        try { stream.send("/", "", photo(10), true, null); fail("Endless retry"); }
        catch (IOException expected) {}
    }
    @Test public void stoppingInterruptsABlockedWriteAndASilentServer() throws Exception {
        serve();
        server.stall = true;
        final long[] started = {System.nanoTime()};
        try {
            stream.send("/", "", photo(30 * 1024 * 1024), true, new Control() {
                public boolean isCancelled() { return System.nanoTime() - started[0] > 500000000L; }
            });
            fail("Cancelled upload completed");
        } catch (InterruptedIOException expected) { assertEquals("Upload stopped", expected.getMessage()); }
        assertTrue(System.nanoTime() - started[0] < 3000000000L);
        stream.stall = 700;
        try { stream.send("/", "", photo(30 * 1024 * 1024), true, null); fail("Stalled upload completed"); }
        catch (SocketTimeoutException expected) {}
        try { stream.send("/", "", photo(10), true, null); fail("Missing answer accepted"); }
        catch (SocketTimeoutException expected) {}
        for (int i = 0; i < 20 && senders() > 0; i++) Thread.sleep(100);
        assertEquals("Sender threads must end", 0, senders());
    }
    @Test public void progressIsLiveAndBrokenAnswersFail() throws Exception {
        serve(OK, "HTTP/1.1 200 OK\r\nContent-Length: 50\r\n\r\nshort", "nonsense\r\n\r\n",
                "HTTP/1.1 200 OK\r\nContent-Length: 99999999\r\n\r\n");
        server.slow = true;
        final List<Long> reports = new ArrayList<Long>();
        File file = photo(24 * 1024 * 1024);
        stream.send("/", "", file, false, new Control() {
            public void progress(long sent, long total, long elapsed) { reports.add(sent); }
        });
        server.slow = false;
        assertTrue("Reports: " + reports, reports.size() >= 1 && reports.get(0) < file.length());
        for (int i = 0; i < 3; i++) {
            try { stream.send("/", "", photo(1000), true, null); fail("Broken answer accepted"); }
            catch (IOException expected) {}
        }
    }
    @Test public void runningOutOfMemoryIsAFailure() throws Exception {
        server = new Server(OK);
        stream = new Stream(server.socket.getLocalPort()) {
            @Override protected long cpuNanos() { throw new OutOfMemoryError(); }
        };
        try { stream.send("/", "", photo(1000), true, null); fail("Crashed sender reported success"); }
        catch (IOException expected) { assertTrue(expected.getMessage().contains("OutOfMemoryError")); }
    }
    @Test public void headersCannotBeSplit() throws Exception {
        assertEquals("A: b c\r\n", PhotoStream.header("A", "b c"));
        for (String value : new String[] {"a\r\nB: c", "\u1ea3nh.JPG"}) {
            try { PhotoStream.header("A", value); fail("Unsafe header accepted"); }
            catch (IOException expected) {}
        }
    }

    private static int senders() {
        int count = 0;
        for (Thread thread : Thread.getAllStackTraces().keySet()) if (thread.getName().equals("photo-sender")) count++;
        return count;
    }
    private static class Control implements GooglePhotosClient.UploadControl {
        public boolean isCancelled() { return false; }
        public void progress(long sent, long total, long elapsed) {}
        public void recoverConnection() {}
    }
    private static class Stream extends PhotoStream {
        int stall = 10000;
        Stream(int port) { super("localhost", port); }
        @Override protected int stallTimeout() { return stall; }
        @Override protected int reportInterval() { return 1000; }
        @Override protected void log(String message) {}
        @Override protected long cpuNanos() { return 0; }
        @Override protected long appCpuMillis() { return 0; }
        @Override protected Socket secure(Socket raw) { return raw; }
    }
    private static class Server extends Thread {
        final ServerSocket socket = new ServerSocket(0, 50, InetAddress.getByName("localhost"));
        final Queue<String> answers;
        final List<Integer> sizes = new ArrayList<Integer>();
        final AtomicInteger connections = new AtomicInteger();
        final List<Socket> held = new ArrayList<Socket>();
        volatile boolean dropAfterAnswer, stall, slow, parallel;
        volatile int answerDelay;
        volatile String head, problem;
        Server(String... answers) throws IOException {
            this.answers = new LinkedList<String>(Arrays.asList(answers));
            setDaemon(true); start();
        }
        void close() throws IOException { socket.close(); for (Socket client : held) client.close(); }
        @Override public void run() {
            while (!socket.isClosed()) {
                try {
                    Socket client = socket.accept();
                    held.add(client);
                    connections.incrementAndGet();
                    if (stall) continue;
                    if (parallel) {
                        final Socket own = client;
                        new Thread() { @Override public void run() { try { talk(own); } catch (IOException ignored) {} } }.start();
                    } else talk(client);
                } catch (IOException ignored) {}
            }
        }
        private void talk(Socket client) throws IOException {
            try { while (answer(client)) { } } finally { client.close(); }
        }
        private boolean answer(Socket client) throws IOException {
            InputStream input = client.getInputStream();
            StringBuilder request = new StringBuilder();
            while (request.indexOf("\r\n\r\n") < 0) {
                int next = input.read();
                if (next < 0) return false;
                request.append((char) next);
            }
            head = request.toString();
            int size = Integer.parseInt(head.replaceAll("(?s).*Content-Length: (\\d+).*", "$1")), count = 0;
            byte[] buffer = new byte[65536];
            while (count < size) {
                int read = input.read(buffer, 0, Math.min(buffer.length, size - count));
                if (read < 0) return false;
                for (int i = 0; i < read; i++)
                    if (buffer[i] != (byte) ((count + i) % 251)) problem = "Wrong byte at " + (count + i);
                count += read;
                if (slow) try { Thread.sleep(6); } catch (InterruptedException e) { return false; }
            }
            String answer;
            synchronized (sizes) { sizes.add(size); answer = answers.poll(); }
            if (answerDelay > 0) try { Thread.sleep(answerDelay); } catch (InterruptedException e) { return false; }
            if (answer == null) return false;
            client.getOutputStream().write(answer.getBytes("UTF-8"));
            return !dropAfterAnswer && !answer.contains("Connection: close") && !answer.contains("short") && !head.contains("Connection: close");
        }
    }
}
