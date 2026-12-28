package org.bostwickenator.googlephotos;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** QR decoding and stored-photo naming, free of Android classes. */
final class QrReader {
    /** Returns the code's text, or null when the picture holds no readable code. */
    static String decode(byte[] luminance, int width, int height) {
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, Collections.singletonList(BarcodeFormat.QR_CODE));
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        PlanarYUVLuminanceSource source = new PlanarYUVLuminanceSource(luminance, width, height,
                0, 0, width, height, false);
        try {
            return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source)), hints).getText();
        } catch (ReaderException unreadable) { return null; }
    }
    static byte luminance(int argb) {
        return (byte) ((((argb >> 16) & 255) * 77 + ((argb >> 8) & 255) * 150 + (argb & 255) * 29) >> 8);
    }
    /** Largest power-of-two JPEG reduction that keeps at least the target width. */
    static int sampleSize(int width, int target) {
        int sample = 1;
        while (width / (sample * 2) >= target) sample *= 2;
        return sample;
    }
    /** The last JPEG path, in name order, that is on the card now but was not before; null for none. */
    static String added(Set<String> before, Set<String> now) {
        String last = null;
        for (String path : now) {
            if (before.contains(path) || !path.toUpperCase(Locale.US).endsWith(".JPG")) continue;
            if (last == null || path.compareTo(last) > 0) last = path;
        }
        return last;
    }
    private QrReader() {}
}
