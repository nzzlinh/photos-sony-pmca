package org.bostwickenator.googlephotos;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Aiming guide over the live view: a yellow square with darker surroundings. The whole photo is still read. */
class QrFrameView extends View {
    private final Paint shade = new Paint(), line = new Paint();
    QrFrameView(Context context) {
        super(context);
        shade.setColor(0x90000000);
        line.setColor(0xffffcc00);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(4);
    }
    @Override protected void onDraw(Canvas canvas) {
        int width = getWidth(), height = getHeight(), side = height * 62 / 100;
        int left = (width - side) / 2, top = height * 6 / 100, right = left + side, bottom = top + side;
        canvas.drawRect(0, 0, width, top, shade);
        canvas.drawRect(0, bottom, width, height, shade);
        canvas.drawRect(0, top, left, bottom, shade);
        canvas.drawRect(right, top, width, bottom, shade);
        canvas.drawRect(left, top, right, bottom, line);
    }
}
