package org.retromax;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/** "Emuladores Disponíveis": 4 cartões com contagem real de ROMs. */
public class CardsView extends View {
    public interface Listener { void onSystem(int sys); }

    private static final float[] PILL_Y = {412, 412, 397, 402};  // centro do "Roms: N" dentro do cartão
    private final Bitmap[] card = new Bitmap[4];
    private final Bitmap title;
    private final int[] count = new int[4];
    private final RectF[] rc = new RectF[4];
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float sc = 1f, titleY = 0f;
    private int focus = -1, pressed = -1;
    private Listener listener;

    public CardsView(Context c) {
        super(c);
        card[0] = BitmapFactory.decodeResource(getResources(), R.drawable.card_gba);
        card[1] = BitmapFactory.decodeResource(getResources(), R.drawable.card_snes);
        card[2] = BitmapFactory.decodeResource(getResources(), R.drawable.card_md);
        card[3] = BitmapFactory.decodeResource(getResources(), R.drawable.card_n64);
        title = BitmapFactory.decodeResource(getResources(), R.drawable.title);
        for (int i = 0; i < 4; i++) rc[i] = new RectF();
        txt.setColor(0xFFFFFFFF);
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC));
        ring.setStyle(Paint.Style.STROKE);
        shade.setColor(0x33FFFFFF);
    }

    public void setListener(Listener l) { listener = l; }

    public void setCounts(int[] c) {
        for (int i = 0; i < 4; i++) count[i] = c[i];
        invalidate();
    }

    // ---- foco (controle / botões Mover e Selecionar) ----
    public void moveFocus(int dx, int dy) {
        if (focus < 0) focus = 0;
        else {
            int col = Math.max(0, Math.min(1, focus % 2 + dx));
            int row = Math.max(0, Math.min(1, focus / 2 + dy));
            focus = row * 2 + col;
        }
        invalidate();
    }

    public void cycleFocus() { focus = (focus + 1) % 4; invalidate(); }

    public void activateFocus() {
        if (focus < 0) { focus = 0; invalidate(); return; }
        if (listener != null) listener.onSystem(focus);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        sc = Math.min(w / 941f, h / 1030f);
        float ct = 992 * sc;
        float g = Math.min(90 * sc, (h - ct) / 4f);
        float top = (h - (ct + 2 * g)) / 2f;
        float ox = (w - 941 * sc) / 2f;
        titleY = top;
        float y1 = titleY + 58 * sc + g;
        float y2 = y1 + 467 * sc + g;
        for (int i = 0; i < 4; i++) {
            float x = ox + (i % 2 == 0 ? 18 : 478) * sc;
            float y = i < 2 ? y1 : y2;
            rc[i].set(x, y, x + 446 * sc, y + 467 * sc);
        }
    }

    @Override protected void onDraw(Canvas cv) {
        float ox = (getWidth() - 941 * sc) / 2f;
        cv.drawBitmap(title, null, new RectF(ox, titleY, ox + 941 * sc, titleY + 58 * sc), bmp);
        for (int i = 0; i < 4; i++) {
            cv.drawBitmap(card[i], null, rc[i], bmp);
            txt.setTextSize(30 * sc);
            float cx = rc[i].left + 266 * sc, cy = rc[i].top + PILL_Y[i] * sc;
            cv.drawText("Roms: " + count[i], cx, cy + 10.5f * sc, txt);
            if (i == pressed) cv.drawRoundRect(rc[i], 34 * sc, 34 * sc, shade);
            if (i == focus) {
                RectF f = new RectF(rc[i].left + 6 * sc, rc[i].top + 6 * sc, rc[i].right - 6 * sc, rc[i].bottom - 6 * sc);
                ring.setColor(0x66FFFFFF);
                ring.setStrokeWidth(14 * sc);
                cv.drawRoundRect(f, 34 * sc, 34 * sc, ring);
                ring.setColor(0xFFFFFFFF);
                ring.setStrokeWidth(5 * sc);
                cv.drawRoundRect(f, 34 * sc, 34 * sc, ring);
            }
        }
    }

    private int hit(float x, float y) {
        for (int i = 0; i < 4; i++) if (rc[i].contains(x, y)) return i;
        return -1;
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
                if (p >= 0 && p == hit(e.getX(), e.getY()) && listener != null) {
                    focus = -1;
                    listener.onSystem(p);
                }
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
