package org.retromax;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Tela inicial: imagem do design + áreas de toque sobre os 4 cartões. */
public class HomeView extends View {
    public interface Listener { void onSystem(String sys); }

    // imagem recortada: 941 x 1594
    private static final float IW = 941f, IH = 1594f;
    private static final String[] SYS = {"gba", "snes", "md", "n64"};
    private static final float[][] CARDS = {
            {25, 437, 458, 890},
            {485, 437, 918, 890},
            {25, 920, 458, 1360},
            {485, 920, 918, 1360}};

    private final Bitmap bg;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint press = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float scale = 1f, ox = 0f, oy = 0f;
    private int pressed = -1;
    private Listener listener;

    public HomeView(Context c) {
        super(c);
        bg = BitmapFactory.decodeResource(getResources(), R.drawable.bg_home);
        press.setColor(0x33FFFFFF);
        setBackgroundColor(Color.BLACK);
    }

    public void setListener(Listener l) { listener = l; }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        scale = Math.min(w / IW, h / IH);
        ox = (w - IW * scale) / 2f;
        oy = (h - IH * scale) / 2f;
    }

    private RectF rect(int i) {
        float[] r = CARDS[i];
        return new RectF(ox + r[0] * scale, oy + r[1] * scale, ox + r[2] * scale, oy + r[3] * scale);
    }

    private int hit(float x, float y) {
        for (int i = 0; i < CARDS.length; i++) if (rect(i).contains(x, y)) return i;
        return -1;
    }

    @Override protected void onDraw(Canvas cv) {
        RectF dst = new RectF(ox, oy, ox + IW * scale, oy + IH * scale);
        cv.drawBitmap(bg, null, dst, paint);
        if (pressed >= 0) cv.drawRoundRect(rect(pressed), 28 * scale, 28 * scale, press);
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
            case MotionEvent.ACTION_UP:
                int p = pressed;
                pressed = -1;
                invalidate();
                if (p >= 0 && p == hit(e.getX(), e.getY()) && listener != null) listener.onSystem(SYS[p]);
                return true;
            case MotionEvent.ACTION_CANCEL:
                pressed = -1;
                invalidate();
                return true;
        }
        return super.onTouchEvent(e);
    }
}
