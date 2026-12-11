package org.retromax;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Rodapé: Mover / Selecionar / Voltar / Menu. */
public class BottomBarView extends View {
    public static final int MOVE = 0, SELECT = 1, BACK = 2, MENU = 3;
    public interface Listener { void onAction(int a); }

    private static final float[][] BTN = {{40, 250}, {262, 505}, {515, 702}, {712, 930}};
    private final Bitmap bmp;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint hi = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int pressed = -1;
    private Listener listener;

    public BottomBarView(Context c) {
        super(c);
        bmp = BitmapFactory.decodeResource(getResources(), R.drawable.bottom);
        hi.setColor(0x40FFFFFF);
    }

    public void setListener(Listener l) { listener = l; }

    @Override protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        setMeasuredDimension(width, Math.round(210f * width / 941f));
    }

    private int hit(float x, float y) {
        float s = getWidth() / 941f;
        if (y < 95 * s) return -1;
        float dx = x / s;
        for (int i = 0; i < 4; i++) if (dx >= BTN[i][0] && dx <= BTN[i][1]) return i;
        return -1;
    }

    @Override protected void onDraw(Canvas cv) {
        float s = getWidth() / 941f;
        cv.drawBitmap(bmp, null, new RectF(0, 0, getWidth(), getHeight()), paint);
        if (pressed >= 0) {
            cv.drawRoundRect(new RectF(BTN[pressed][0] * s, 108 * s, BTN[pressed][1] * s, 202 * s), 24 * s, 24 * s, hi);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed = hit(e.getX(), e.getY());
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (pressed >= 0 && hit(e.getX(), e.getY()) != pressed) { pressed = -1; invalidate(); }
                return true;
            case MotionEvent.ACTION_UP: {
                int p = pressed;
                pressed = -1;
                invalidate();
                if (p >= 0 && p == hit(e.getX(), e.getY()) && listener != null) listener.onAction(p);
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                pressed = -1;
                invalidate();
                return true;
        }
        return super.onTouchEvent(e);
    }
}
