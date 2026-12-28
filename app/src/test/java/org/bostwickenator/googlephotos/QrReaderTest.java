package org.bostwickenator.googlephotos;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class QrReaderTest {
    private static final int WIDTH = 750, HEIGHT = 500;
    /** About as long as a sign-in code. */
    private static String text() {
        StringBuilder text = new StringBuilder(SignInRequest.CODE_PREFIX);
        while (text.length() < 140) text.append((char) ('a' + text.length() * 7 % 26));
        return text.toString();
    }
    /** A lit phone screen, tilted in a dim room, at the size a camera photo is first read. */
    private static byte[] scene(double degrees, double size) throws Exception {
        BitMatrix code = new QRCodeWriter().encode(text(), BarcodeFormat.QR_CODE, 0, 0);
        double cos = Math.cos(Math.toRadians(degrees)), sin = Math.sin(Math.toRadians(degrees));
        byte[] luminance = new byte[WIDTH * HEIGHT];
        for (int y = 0; y < HEIGHT; y++) for (int x = 0; x < WIDTH; x++) {
            double dx = x - WIDTH / 2.0, dy = y - HEIGHT / 2.0;
            int column = (int) Math.floor(((dx * cos + dy * sin) / size + .5) * code.getWidth());
            int row = (int) Math.floor(((dy * cos - dx * sin) / size + .5) * code.getHeight());
            boolean inside = column >= 0 && row >= 0 && column < code.getWidth() && row < code.getHeight();
            luminance[y * WIDTH + x] = (byte) (!inside ? 55 : code.get(column, row) ? 30 : 220);
        }
        return luminance;
    }
    @Test public void readsTheTestCodeFromPhotoSizedScenes() throws Exception {
        for (double angle : new double[] {0, 8, -15, 90})
            assertEquals("angle " + angle, text(), QrReader.decode(scene(angle, 300), WIDTH, HEIGHT));
    }
    @Test public void picturesWithoutACodeReturnNull() {
        assertNull(QrReader.decode(new byte[WIDTH * HEIGHT], WIDTH, HEIGHT));
    }
    @Test public void sampleSizesKeepTheTargetWidth() {
        assertEquals(8, QrReader.sampleSize(6000, 750));
        assertEquals(4, QrReader.sampleSize(6000, 1500));
        assertEquals(1, QrReader.sampleSize(640, 750));
    }
    @Test public void addedFindsOnlyNewJpegs() {
        java.util.Set<String> before = new java.util.HashSet<>(Arrays.asList("101MSDCF/DSC00001.JPG"));
        java.util.Set<String> now = new java.util.HashSet<>(before);
        assertNull(QrReader.added(before, now));
        now.add("101MSDCF/DSC00002.ARW");
        assertNull(QrReader.added(before, now));
        now.add("101MSDCF/DSC00002.JPG");
        now.add("101MSDCF/DSC00003.JPG");
        assertEquals("101MSDCF/DSC00003.JPG", QrReader.added(before, now));
    }
}
