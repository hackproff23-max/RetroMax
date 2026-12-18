package org.retromax;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Janela "Menu" neon: 5 opções + Fechar. */
public class MenuPanelView extends View {
    public static final int N = 6;  // 0..4 = opções, 5 = Fechar
    public interface Listener { void onItem(int i); }

    // retângulos na imagem do painel (857 x 858)
    private static final float[][] RECTS = {
            {38, 155, 815, 272}, {38, 287, 815, 390}, {38, 402, 815, 505},
            {38, 518, 815, 620}, {38, 632, 815, 735}, {260, 752, 585, 835}};
    private final Bitmap panel;
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int pressed = -1, focus = -1;
    private Listener listener;

    public MenuPanelView(Context c) {
        super(c);
        panel = BitmapFactory.decodeResource(getResources(), R.drawable.menu_panel);
        shade.setColor(0x33FFFFFF);
        ring.setStyle(Paint.Style.STROKE);
        ring.setColor(0xFFFFFFFF);
    }

    public void setListener(Listener l) { listener = l; }

    public void moveFocus(int d) {
        focus = focus < 0 ? 0 : (focus + d + N) % N;
        invalidate();
    }

    public void activate() {
        if (focus < 0) { focus = 0; invalidate(); return; }
        if (listener != null) listener.onItem(focus);
    }

    @Override protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        setMeasuredDimension(width, Math.round(858f * width / 857f));
    }

    private RectF rect(int i) {
        float s = getWidth() / 857f;
        return new RectF(RECTS[i][0] * s, RECTS[i][1] * s, RECTS[i][2] * s, RECTS[i][3] * s);
    }

    private int hit(float x, float y) {
        for (int i = 0; i < N; i++) if (rect(i).contains(x, y)) return i;
        return -1;
    }

    @Override protected void onDraw(Canvas cv) {
        float s = getWidth() / 857f;
        cv.drawBitmap(panel, null, new RectF(0, 0, getWidth(), getHeight()), bmp);
        if (pressed >= 0) cv.drawRoundRect(rect(pressed), 24 * s, 24 * s, shade);
        if (focus >= 0) {
            ring.setStrokeWidth(3.5f * s);
            cv.drawRoundRect(rect(focus), 24 * s, 24 * s, ring);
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
                if (p >= 0 && p == hit(e.getX(), e.getY()) && listener != null) listener.onItem(p);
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
