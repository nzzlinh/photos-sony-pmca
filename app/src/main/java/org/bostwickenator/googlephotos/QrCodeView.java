package org.bostwickenator.googlephotos;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.util.Collections;

/** A QR code with whole-pixel modules, as wide as its height needs. */
public class QrCodeView extends View {
    private final Paint black = new Paint();
    private BitMatrix code;
    private float pixelAspect = 1;
    private int unitWidth, unitHeight;

    public QrCodeView(Context context, AttributeSet attributes) { super(context, attributes); }

    /** @param pixelAspect width of a screen pixel relative to its height; the a6000 stretches 4:3 to 16:9. */
    void setCode(String text, float pixelAspect) {
        code = encode(text);
        this.pixelAspect = pixelAspect;
        requestLayout();
        invalidate();
    }
    /** One bit per module, including the white margin. */
    static BitMatrix encode(String text) {
        try {
            return new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0,
                    Collections.singletonMap(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.L));
        } catch (WriterException e) { throw new IllegalArgumentException(e); }
    }
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int modules = code == null ? 1 : code.getWidth();
        unitHeight = Math.max(1, MeasureSpec.getSize(heightSpec) / modules);
        unitWidth = Math.max(1, Math.round(unitHeight / pixelAspect));
        setMeasuredDimension(unitWidth * modules, unitHeight * modules);
    }
    @Override protected void onDraw(Canvas canvas) {
        canvas.drawColor(0xffffffff);
        if (code == null) return;
        for (int y = 0; y < code.getHeight(); y++) for (int x = 0; x < code.getWidth(); x++)
            if (code.get(x, y)) canvas.drawRect(x * unitWidth, y * unitHeight, (x + 1) * unitWidth, (y + 1) * unitHeight, black);
    }
}
