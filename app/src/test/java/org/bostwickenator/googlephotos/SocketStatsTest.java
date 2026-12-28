package org.bostwickenator.googlephotos;

import java.io.File;
import java.io.FileOutputStream;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class SocketStatsTest {
    private static final String HEADER = "  sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode\n";
    @Rule public TemporaryFolder proc = new TemporaryFolder();
    private void write(String path, String text) throws Exception {
        File file = new File(proc.getRoot(), path);
        assertTrue(file.getParentFile().isDirectory() || file.getParentFile().mkdirs());
        FileOutputStream output = new FileOutputStream(file);
        output.write(text.getBytes("UTF-8"));
        output.close();
    }
    private static String row(String port, String state, String queue, int window, int threshold) {
        return "   3: 0100A8C0:" + port + " 0472D9AC:01BB " + state + " " + queue
                + ":00000000 01:00000014 00000000  1000        0 5120 2 c0000000 24 4 30 " + window + " " + threshold + "\n";
    }
    private static String snmp(int sent, int resent) {
        return "Ip: Forwarding\nIp: 1\nTcp: RtoMin InSegs OutSegs RetransSegs\nTcp: 200 7 " + sent + " " + resent + "\n";
    }
    @Test public void followsOnlyItsOwnConnection() throws Exception {
        write("net/snmp", snmp(1000, 5));
        write("net/tcp", HEADER + row("C351", "01", "0000FFFF", 99, 99) + row("C350", "06", "0000FFFF", 99, 99)
                + row("C350", "01", "00001000", 20, 15));
        SocketStats stats = new SocketStats(proc.getRoot());
        stats.sample(-1);
        stats.sample(0xC350);
        write("net/tcp", HEADER);
        write("net/tcp6", HEADER + row("C350", "01", "00003000", 40, -1));
        stats.sample(0xC350);
        write("net/snmp", snmp(1600, 12));
        assertEquals("samples=2 queuedAvg=8192 queuedMax=12288 windowAvg=30 threshold=-1 packets=600 resent=7", stats.report());
    }
    @Test public void missingInformationIsNotAFailure() {
        SocketStats stats = new SocketStats(new File(proc.getRoot(), "none"));
        stats.sample(80);
        assertEquals("samples=0", stats.report());
        assertEquals(110208, SocketStats.automaticSendBuffer(new File(proc.getRoot(), "none")));
        assertEquals(-1, SocketStats.sendBufferCap(new File(proc.getRoot(), "none")));
    }
    @Test public void readsTheKernelLimits() throws Exception {
        write("sys/net/ipv4/tcp_wmem", "4096\t16384\t220416\n");
        write("sys/net/core/wmem_max", "110592\n");
        assertEquals(220416, SocketStats.automaticSendBuffer(proc.getRoot()));
        assertEquals(110592, SocketStats.sendBufferCap(proc.getRoot()));
    }
    @Test public void readsRealKernelFilesWhole() {
        // Unlike ordinary files, these give nothing after the first read.
        File real = new File("/proc");
        Assume.assumeTrue(new File(real, "sys/net/core/wmem_max").canRead());
        assertTrue(SocketStats.sendBufferCap(real) > 1000);
        assertTrue(SocketStats.automaticSendBuffer(real) > 1000);
    }
}
