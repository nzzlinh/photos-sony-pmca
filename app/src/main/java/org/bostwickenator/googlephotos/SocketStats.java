package org.bostwickenator.googlephotos;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * What the kernel says about one sending connection, for the log. A queue that stays at the size of the send buffer
 * with a larger window means the buffer is the limit; a small window with resent packets means the Wi-Fi is.
 */
final class SocketStats {
    private final File proc;
    private final long[] packetsBefore;
    private int samples, port = -1;
    private long queued, mostQueued, window, threshold = -1;

    SocketStats(File proc) {
        this.proc = proc;
        packetsBefore = packets();
    }
    /** Looks the connection up by its local port; costs a few milliseconds, so once a second is enough. */
    void sample(int localPort) {
        if (localPort <= 0) return;
        port = localPort;
        // Java sockets may be listed as IPv6 even when they talk IPv4.
        if (!sample("net/tcp")) sample("net/tcp6");
    }
    private boolean sample(String table) {
        String suffix = String.format(java.util.Locale.US, ":%04X", port);
        try {
            RandomAccessFile file = new RandomAccessFile(new File(proc, table), "r");
            try {
                for (String line; (line = file.readLine()) != null; ) {
                    String[] values = line.trim().split(" +");
                    // Port and state 01: established.
                    if (values.length < 17 || !values[1].endsWith(suffix) || !"01".equals(values[3])) continue;
                    long waiting = Long.parseLong(values[4].substring(0, values[4].indexOf(':')), 16);
                    window += Long.parseLong(values[15]);
                    threshold = Long.parseLong(values[16]);
                    queued += waiting;
                    mostQueued = Math.max(mostQueued, waiting);
                    samples++;
                    return true;
                }
            } finally { file.close(); }
        } catch (Exception unavailable) { /* Only the log misses it. */ }
        return false;
    }
    /** Bytes sent but not yet acknowledged, the congestion window in packets, and packets of the whole camera. */
    String report() {
        StringBuilder text = new StringBuilder("samples=" + samples);
        if (samples > 0) text.append(" queuedAvg=").append(queued / samples).append(" queuedMax=").append(mostQueued)
                .append(" windowAvg=").append(window / samples).append(" threshold=").append(threshold);
        long[] after = packets();
        if (packetsBefore != null && after != null)
            text.append(" packets=").append(after[0] - packetsBefore[0]).append(" resent=").append(after[1] - packetsBefore[1]);
        return text.toString();
    }
    /** Sent and resent TCP packets since the camera started, or null. */
    private long[] packets() {
        try {
            RandomAccessFile file = new RandomAccessFile(new File(proc, "net/snmp"), "r");
            try {
                String[] names = null;
                for (String line; (line = file.readLine()) != null; ) {
                    if (!line.startsWith("Tcp:")) continue;
                    String[] values = line.trim().split(" +");
                    if (names == null) { names = values; continue; }
                    long[] packets = {-1, -1};
                    for (int i = 1; i < names.length && i < values.length; i++) {
                        if ("OutSegs".equals(names[i])) packets[0] = Long.parseLong(values[i]);
                        else if ("RetransSegs".equals(names[i])) packets[1] = Long.parseLong(values[i]);
                    }
                    return packets[0] < 0 || packets[1] < 0 ? null : packets;
                }
            } finally { file.close(); }
        } catch (Exception unavailable) { /* Only the log misses it. */ }
        return null;
    }
    /** The size a send buffer grows to by itself; the one firmware 3.21 sets when the kernel does not tell. */
    static long automaticSendBuffer(File proc) {
        try { return Long.parseLong(firstLine(new File(proc, "sys/net/ipv4/tcp_wmem")).trim().split("\\s+")[2]); }
        catch (Exception unavailable) { return 110208; }
    }
    /** The most the kernel accepts when asked for a size, before doubling it; -1 when it does not tell. */
    static long sendBufferCap(File proc) {
        try { return Long.parseLong(firstLine(new File(proc, "sys/net/core/wmem_max")).trim()); }
        catch (Exception unavailable) { return -1; }
    }
    /** In one read: files in /proc/sys end after the first, and readLine asks for one byte at a time. */
    private static String firstLine(File path) throws IOException {
        RandomAccessFile file = new RandomAccessFile(path, "r");
        try {
            byte[] text = new byte[256];
            return new String(text, 0, Math.max(0, file.read(text)), "US-ASCII").split("\n")[0];
        }
        finally { file.close(); }
    }
}
