package org.bostwickenator.googlephotos;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocket;

/**
 * Sends a photo in one HTTP request over the camera's own TLS socket.
 *
 * The camera's HttpURLConnection either buffers the whole body or cuts it into 1017 byte chunks, each
 * costing three TLS records. Here the calling thread reads the card into a few reused buffers while a
 * second thread sends them, so memory use is fixed and neither waits for the other's every step.
 */
class PhotoStream {
    static final int BLOCK_SIZE = 64 * 1024, BLOCKS = 8;
    private static final int CONNECT_TIMEOUT = 15000, POLL = 200;
    /** Each report repaints the screen on the one core that also encrypts the photo. */
    private static final int REPORT = 5000;
    /** Firmware 3.21 lets a send buffer grow to 110 KB, little for the way to Google. */
    private static final int SEND_BUFFER = 256 * 1024, SAMPLE = 1000;
    private static final File PROC = new File("/proc");
    /** Longer idle connections have probably been dropped by the server. */
    private static final int KEEP_ALIVE = 60000;
    private static final int MAX_LINE = 16 * 1024, MAX_BODY = 1024 * 1024;

    static class Response {
        int status;
        String body;
    }
    private static class Block {
        final byte[] data = new byte[BLOCK_SIZE];
        int length;
    }
    private static class Connection {
        Socket raw, socket;
        InputStream input;
        OutputStream output;
        long idleSince;
        void close() {
            try { socket.close(); } catch (IOException ignored) {}
            try { raw.close(); } catch (IOException ignored) {}
        }
        /** Wakes a native read or write blocked in another thread, without freeing what it still uses. */
        void shutdown() {
            try { raw.shutdownInput(); } catch (IOException ignored) {}
            try { raw.shutdownOutput(); } catch (IOException ignored) {}
        }
    }

    private final String host;
    private final int port;
    private final List<Connection> idle = new ArrayList<Connection>();
    private final List<Upload> open = new ArrayList<Upload>();

    PhotoStream(String host, int port) { this.host = host; this.port = port; }

    protected int stallTimeout() { return 45000; }
    protected void log(String message) { com.github.ma1co.pmcademo.app.Logger.info(message); }

    /** Adds TLS with the same certificate, host name and SNI handling as the camera's HttpsURLConnection. */
    protected Socket secure(Socket raw) throws IOException {
        SSLSocket socket = (SSLSocket) HttpsURLConnection.getDefaultSSLSocketFactory().createSocket(raw, host, port, true);
        boolean verified = false;
        try {
            enableSni(socket);
            socket.setSoTimeout(stallTimeout());
            socket.startHandshake();
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, socket.getSession()))
                throw new IOException("Server name was not verified");
            verified = true;
            return socket;
        } finally {
            if (!verified) { try { socket.close(); } catch (IOException ignored) {} }
        }
    }
    /** Android 2.3 has no public SNI API, but its socket class has the setter HttpsURLConnection uses. */
    protected void enableSni(SSLSocket socket) throws IOException {
        try { socket.getClass().getMethod("setHostname", String.class).invoke(socket, host); }
        catch (Exception e) { throw new IOException("Server name cannot be sent"); }
    }

    /**
     * Returns once the whole photo has been handed to the network; the answer is read in the background so that
     * another photo can start meanwhile. Headers are complete lines ending in CRLF, without Host, Content-Length
     * and Connection.
     */
    Upload begin(String path, String headers, File file, boolean keepAlive,
                 GooglePhotosClient.UploadControl control) throws Exception {
        Upload upload = new Upload(path, headers, file, keepAlive);
        open.add(upload);
        while (true) {
            upload.transmit(control);
            if (!upload.sender.done || upload.sender.failure == null) return upload;
            upload.renew();
        }
    }
    Response send(String path, String headers, File file, boolean keepAlive,
                  GooglePhotosClient.UploadControl control) throws Exception {
        return begin(path, headers, file, keepAlive, control).finish(control);
    }

    /** Ends unfinished uploads and releases the kept connections. */
    void close() {
        for (Upload upload : new ArrayList<Upload>(open)) upload.abort();
        for (Connection connection : idle) connection.close();
        idle.clear();
    }

    private Connection takeIdle() {
        while (!idle.isEmpty()) {
            Connection connection = idle.remove(idle.size() - 1);
            if (milliseconds() - connection.idleSince <= KEEP_ALIVE) return connection;
            connection.close();
        }
        return null;
    }

    class Upload {
        private final String path, headers;
        private final File file;
        private final boolean keepAlive;
        private Sender sender = new Sender(takeIdle());
        private long size, reading;
        private String networkReport;

        Upload(String path, String headers, File file, boolean keepAlive) {
            this.path = path;
            this.headers = headers;
            this.file = file;
            this.keepAlive = keepAlive;
        }

        /** Waits for the answer. Call it once, from the thread that called begin. */
        Response finish(GooglePhotosClient.UploadControl control) throws Exception {
            boolean finished = false;
            try {
                while (true) {
                    if (!sender.started) transmit(control);
                    while (!sender.done) {
                        check(control);
                        sender.join(POLL);
                    }
                    if (sender.failure == null) break;
                    renew();
                }
                finished = true;
            } catch (InterruptedException e) {
                throw interrupted();
            } finally {
                if (!finished) abort();
            }
            open.remove(this);
            log("Upload stream: bytes=" + size + " reused=" + sender.reused + " connectMs=" + sender.connectMs
                    + " sendMs=" + sender.sendMs + " responseMs=" + sender.responseMs + " cardMs=" + reading
                    + " cardWaitMs=" + sender.waitMs + " cpuMs=" + sender.cpuMs + " appCpuMs=" + sender.appCpuMs
                    + " coreBusy=" + sender.coreBusy + "% systemBusy=" + sender.systemBusy + "%");
            if (sender.bufferReport != null) log("Upload buffer: " + sender.bufferReport);
            log("Upload network: sendBuffer=" + sender.sendBuffer + " tcpMs=" + sender.tcpMs + " " + networkReport);
            if (sender.reusable && keepAlive) {
                sender.connection.idleSince = milliseconds();
                idle.add(sender.connection);
            } else sender.connection.close();
            return sender.response;
        }

        void abort() {
            open.remove(this);
            sender.abort();
        }

        /** Only a kept connection the server had already dropped is worth a second attempt here. */
        private void renew() throws IOException {
            if (!sender.connectionLost) {
                open.remove(this);
                throw sender.failure;
            }
            log("Upload stream: kept connection was closed, reconnecting");
            sender = new Sender(null);
        }

        private void check(GooglePhotosClient.UploadControl control) throws IOException {
            if (control != null && control.isCancelled()) throw new InterruptedIOException("Upload stopped");
            if (milliseconds() - sender.activity > stallTimeout())
                throw new SocketTimeoutException("Upload made no progress");
        }

        private void transmit(GooglePhotosClient.UploadControl control) throws Exception {
            RandomAccessFile input = null;
            boolean finished = false;
            try {
                input = new RandomAccessFile(file, "r");
                size = input.length();
                reading = 0;
                long started = milliseconds(), remaining = size, reported = 0, reportedAt = started, sampledAt = started;
                SocketStats network = new SocketStats(PROC);
                sender.size = size;
                sender.head = ("POST " + path + " HTTP/1.1\r\nHost: " + host + "\r\n" + headers + "Content-Length: "
                        + size + "\r\nConnection: " + (keepAlive ? "keep-alive" : "close") + "\r\n\r\n").getBytes("UTF-8");
                sender.started = true;
                sender.start();
                while (!sender.done && sender.sent < size) {
                    check(control);
                    // Every sent block comes back here, so this also wakes up when the last one is out.
                    Block block = sender.empty.poll(POLL, TimeUnit.MILLISECONDS);
                    if (block != null && remaining > 0) {
                        long before = milliseconds();
                        block.length = (int) Math.min(BLOCK_SIZE, remaining);
                        try { input.readFully(block.data, 0, block.length); }
                        catch (EOFException e) { throw new GooglePhotosClient.UploadFailure("Photo changed or ended during upload."); }
                        remaining -= block.length;
                        reading += milliseconds() - before;
                        sender.full.add(block);
                    }
                    long now = milliseconds(), sent = sender.sent;
                    if (sent > 0 && now - sampledAt >= SAMPLE) {
                        sampledAt = now;
                        Connection current = sender.connection;
                        if (current != null) network.sample(current.raw.getLocalPort());
                    }
                    if (control != null && sent != reported && now - reportedAt >= reportInterval()) {
                        reported = sent;
                        reportedAt = now;
                        control.progress(sent, size, Math.max(1, now - started));
                    }
                }
                networkReport = network.report();
                finished = true;
            } catch (InterruptedException e) {
                throw interrupted();
            } finally {
                if (!finished) abort();
                if (input != null) input.close();
            }
        }
    }
    private static InterruptedIOException interrupted() {
        Thread.currentThread().interrupt();
        return new InterruptedIOException("Upload stopped");
    }
    protected Socket newSocket() { return new Socket(); }
    private static int sendBufferSize(Socket raw) {
        try { return raw.getSendBufferSize(); }
        catch (IOException unavailable) { return -1; }
    }
    /** Processor time used by the calling thread. */
    protected long cpuNanos() { return android.os.Debug.threadCpuTimeNanos(); }
    protected int reportInterval() { return REPORT; }
    /** Processor time used by the whole app. */
    protected long appCpuMillis() { return android.os.Process.getElapsedCpuTime(); }
    /**
     * Busy and total processor ticks, or null: of the whole camera, then of the one core this app runs on.
     * Firmware 3.21 starts Android on a single core and keeps the others for the camera itself.
     */
    private static long[] systemTicks() {
        try {
            String self = firstLine("/proc/self/stat");
            // The program name may hold spaces; the core is the 37th value after it.
            String core = "cpu" + self.substring(self.lastIndexOf(')') + 2).split(" ")[36];
            long[] ticks = new long[4];
            RandomAccessFile stat = new RandomAccessFile("/proc/stat", "r");
            try {
                for (String line; (line = stat.readLine()) != null && line.startsWith("cpu"); ) {
                    String[] values = line.split(" +");
                    int at = "cpu".equals(values[0]) ? 0 : core.equals(values[0]) ? 2 : -1;
                    for (int i = 1; at >= 0 && i < values.length && i <= 8; i++) {
                        long value = Long.parseLong(values[i]);
                        ticks[at + 1] += value;
                        if (i != 4 && i != 5) ticks[at] += value; // Not idle or waiting for storage.
                    }
                }
            } finally { stat.close(); }
            return ticks;
        } catch (Exception unavailable) { return null; }
    }
    private static String firstLine(String path) throws IOException {
        RandomAccessFile file = new RandomAccessFile(path, "r");
        try { return file.readLine(); }
        finally { file.close(); }
    }
    private static long busy(long[] before, long[] after, int at) {
        if (before == null || after == null || after[at + 1] <= before[at + 1]) return -1;
        return (after[at] - before[at]) * 100 / (after[at + 1] - before[at + 1]);
    }

    private class Sender extends Thread {
        final BlockingQueue<Block> empty = new LinkedBlockingQueue<Block>(), full = new LinkedBlockingQueue<Block>();
        private final Object end = new Object();
        final boolean reused;
        boolean started;
        byte[] head;
        long size;
        volatile Connection connection;
        volatile boolean done, aborted;
        volatile long sent, activity = milliseconds();
        // Read by the other thread only after done is set.
        IOException failure;
        Response response;
        boolean reusable, connectionLost;
        String bufferReport;
        long tcpMs, sendBuffer, connectMs, sendMs, responseMs, waitMs, cpuMs, appCpuMs, coreBusy = -1, systemBusy = -1;

        Sender(Connection connection) {
            super("photo-sender");
            setDaemon(true);
            this.connection = connection;
            reused = connection != null;
            for (int i = 0; i < BLOCKS; i++) empty.add(new Block());
        }

        @Override public void run() {
            boolean answered = false;
            try {
                long startedAt = milliseconds();
                if (!reused) connect();
                long connected = progress();
                connectMs = connected - startedAt;
                long cpu = cpuNanos(), appCpu = appCpuMillis();
                long[] ticks = systemTicks();
                Connection current = connection;
                current.raw.setTcpNoDelay(false);
                current.output.write(head);
                while (sent < size) {
                    long before = milliseconds();
                    Block block = full.take();
                    waitMs += milliseconds() - before;
                    checkAborted();
                    current.output.write(block.data, 0, block.length);
                    sent += block.length;
                    progress();
                    empty.add(block);
                }
                current.output.flush();
                current.raw.setTcpNoDelay(true); // Sends the last partial packet without waiting for an acknowledgement.
                long written = progress();
                sendBuffer = sendBufferSize(current.raw);
                sendMs = written - connected;
                cpuMs = (cpuNanos() - cpu) / 1000000;
                appCpuMs = appCpuMillis() - appCpu;
                long[] after = systemTicks();
                systemBusy = busy(ticks, after, 0);
                coreBusy = busy(ticks, after, 2);
                String status = readLine(current.input);
                answered = true;
                readResponse(current.input, status);
                responseMs = milliseconds() - written;
            } catch (IOException e) {
                failure = e;
                connectionLost = reused && !answered && !aborted && !(e instanceof SocketTimeoutException);
            } catch (InterruptedException e) {
                failure = new InterruptedIOException("Upload stopped");
            } catch (Throwable e) { // Also running out of memory: the other thread must never see success.
                failure = new IOException("Upload connection failed: " + e.getClass().getSimpleName());
            } finally {
                synchronized (end) {
                    if ((failure != null || aborted) && connection != null) {
                        connection.shutdown(); // A dead connection must not delay closing.
                        connection.close();
                    }
                    done = true;
                }
            }
        }

        void abort() {
            aborted = true;
            interrupt();
            Connection current = connection;
            if (current != null) current.shutdown();
            synchronized (end) {
                if (done && connection != null) connection.close();
            }
        }

        private long progress() { return activity = milliseconds(); }
        private void checkAborted() throws IOException {
            if (aborted) throw new InterruptedIOException("Upload stopped");
        }

        private void connect() throws IOException {
            // The stall timeout covers the lookup and all addresses together.
            InetAddress[] addresses = InetAddress.getAllByName(host);
            IOException last = new IOException("Server address unavailable");
            for (InetAddress address : addresses) {
                checkAborted();
                Connection next = new Connection();
                next.raw = next.socket = openSocket();
                try {
                    long before = milliseconds();
                    next.raw.connect(new InetSocketAddress(address, port), CONNECT_TIMEOUT);
                    tcpMs = milliseconds() - before; // About one round trip.
                    next.raw.setSoTimeout(stallTimeout());
                } catch (IOException e) {
                    next.close();
                    last = e;
                    continue;
                }
                connection = next; // From here on run() closes it.
                checkAborted();
                progress();
                next.socket = secure(next.raw);
                next.input = new BufferedInputStream(next.socket.getInputStream(), 4096);
                next.output = next.socket.getOutputStream();
                return;
            }
            throw last;
        }

        /**
         * A socket with the larger send buffer. Asking ends the kernel's own growth, so when it grants no more than
         * it would have grown to, or refuses, an untouched socket takes its place.
         */
        private Socket openSocket() {
            long automatic = SocketStats.automaticSendBuffer(PROC);
            int granted = -1;
            String refused = "";
            Socket socket = newSocket();
            try {
                socket.setSendBufferSize(SEND_BUFFER);
                granted = socket.getSendBufferSize();
            } catch (Exception e) { refused = " refused=" + e; }
            boolean kept = granted > automatic;
            bufferReport = "asked=" + SEND_BUFFER + " granted=" + granted + " automatic=" + automatic
                    + " cap=" + SocketStats.sendBufferCap(PROC) + " kept=" + kept + refused;
            if (kept) return socket;
            try { socket.close(); } catch (IOException ignored) {}
            return newSocket();
        }

        private void readResponse(InputStream input, String status) throws IOException {
            Response result = new Response();
            String version;
            long length;
            boolean chunked, close;
            while (true) {
                String[] parts = status.split(" ", 3);
                version = parts[0];
                try {
                    if (!version.startsWith("HTTP/1.")) throw new IOException("Unexpected server response");
                    result.status = Integer.parseInt(parts[1]);
                } catch (RuntimeException e) { throw new IOException("Unexpected server response"); }
                length = -1;
                chunked = false;
                close = !"HTTP/1.1".equals(version);
                String line;
                for (int lines = 0; (line = readLine(input)).length() > 0; lines++) {
                    int colon = line.indexOf(':');
                    if (colon <= 0 || lines > 100) throw new IOException("Unexpected server response");
                    String name = line.substring(0, colon).trim().toLowerCase(Locale.US);
                    String value = line.substring(colon + 1).trim().toLowerCase(Locale.US);
                    if ("content-length".equals(name)) length = number(value, 10);
                    else if ("transfer-encoding".equals(name)) chunked = value.endsWith("chunked");
                    else if ("connection".equals(name) && value.contains("close")) close = true;
                }
                if (result.status >= 200) break;
                status = readLine(input); // An interim 1xx answer comes before the real one.
            }
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            if (chunked) {
                while (true) {
                    String line = readLine(input);
                    int extension = line.indexOf(';');
                    long count = number((extension < 0 ? line : line.substring(0, extension)).trim(), 16);
                    if (count == 0) break;
                    read(input, body, count);
                    if (readLine(input).length() > 0) throw new IOException("Unexpected server response");
                }
                while (readLine(input).length() > 0) { } // Trailers
            } else if (length >= 0) read(input, body, length);
            else if (result.status != 204) {
                read(input, body, -1);
                close = true;
            }
            result.body = new String(body.toByteArray(), "UTF-8");
            reusable = !close;
            response = result;
        }
    }

    private static long number(String value, int radix) throws IOException {
        try {
            long number = Long.parseLong(value, radix);
            if (number >= 0) return number;
        } catch (NumberFormatException ignored) {}
        throw new IOException("Unexpected server response");
    }
    /** Reads count bytes, or everything up to the end of the connection when count is negative. */
    private static void read(InputStream input, ByteArrayOutputStream body, long count) throws IOException {
        if (count > MAX_BODY - body.size()) throw new IOException("Server response too large");
        byte[] buffer = new byte[4096];
        while (count != 0) {
            int read = input.read(buffer, 0, count < 0 ? buffer.length : (int) Math.min(buffer.length, count));
            if (read < 0) {
                if (count < 0) return;
                throw new EOFException("Server closed the connection");
            }
            if (body.size() + read > MAX_BODY) throw new IOException("Server response too large");
            body.write(buffer, 0, read);
            if (count > 0) count -= read;
        }
    }
    private static String readLine(InputStream input) throws IOException {
        StringBuilder line = new StringBuilder();
        while (true) {
            int next = input.read();
            if (next < 0) throw new EOFException("Server closed the connection");
            if (next == '\n') break;
            if (line.length() >= MAX_LINE) throw new IOException("Unexpected server response");
            line.append((char) next);
        }
        int length = line.length();
        if (length > 0 && line.charAt(length - 1) == '\r') line.setLength(length - 1);
        return line.toString();
    }
    static String header(String name, String value) throws IOException {
        for (int i = 0; i < value.length(); i++)
            if (value.charAt(i) < ' ' || value.charAt(i) > '~') throw new IOException("Unsupported character in " + name);
        return name + ": " + value + "\r\n";
    }
    private static long milliseconds() { return System.nanoTime() / 1000000; }
}
