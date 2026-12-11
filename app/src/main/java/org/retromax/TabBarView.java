package org.retromax;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

/** Barra de abas: Início / Roms / Favoritos / Histórico. */
public class TabBarView extends View {
    public interface Listener { void onTab(int i); }

    private static final float[][] SEG = {{18, 238}, {245, 465}, {470, 703}, {708, 930}};
    private final Bitmap[] g = new Bitmap[4];
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint div = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final PorterDuffColorFilter white = new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
    private final PorterDuffColorFilter dim = new PorterDuffColorFilter(0xFFC9C4E6, PorterDuff.Mode.SRC_IN);
    private int sel = 0;
    private Listener listener;

    public TabBarView(Context c) {
        super(c);
        g[0] = BitmapFactory.decodeResource(getResources(), R.drawable.g_inicio);
        g[1] = BitmapFactory.decodeResource(getResources(), R.drawable.g_roms);
        g[2] = BitmapFactory.decodeResource(getResources(), R.drawable.g_fav);
        g[3] = BitmapFactory.decodeResource(getResources(), R.drawable.g_hist);
        stroke.setStyle(Paint.Style.STROKE);
        div.setColor(0xFF3A3560);
    }

    public void setListener(Listener l) { listener = l; }

    public void setSel(int i) { sel = i; invalidate(); }

    @Override protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        setMeasuredDimension(width, Math.round(116f * width / 941f));
    }

    private static Path chamfer(float l, float t, float r, float b, float c) {
        Path p = new Path();
        p.moveTo(l + c, t); p.lineTo(r - c, t); p.lineTo(r, t + c); p.lineTo(r, b - c);
        p.lineTo(r - c, b); p.lineTo(l + c, b); p.lineTo(l, b - c); p.lineTo(l, t + c);
        p.close();
        return p;
    }

    @Override protected void onDraw(Canvas cv) {
        float s = getWidth() / 941f;
        Path bar = chamfer(10 * s, 6 * s, 931 * s, 110 * s, 30 * s);
        fill.setShader(null);
        fill.setColor(0xFF0A0820);
        cv.drawPath(bar, fill);
        LinearGradient edge = new LinearGradient(10 * s, 0, 931 * s, 0, 0xFF8A3DFF, 0xFF2F7BFF, Shader.TileMode.CLAMP);
        stroke.setShader(edge);
        stroke.setAlpha(70);
        stroke.setStrokeWidth(10 * s);
        cv.drawPath(bar, stroke);
        stroke.setAlpha(255);
        stroke.setStrokeWidth(3.5f * s);
        cv.drawPath(bar, stroke);

        // aba selecionada
        Path pill = chamfer(SEG[sel][0] * s, 12 * s, SEG[sel][1] * s, 104 * s, 20 * s);
        fill.setShader(new LinearGradient(0, 12 * s, 0, 104 * s, 0xFF9340FF, 0xFF3A10C8, Shader.TileMode.CLAMP));
        cv.drawPath(pill, fill);
        fill.setShader(null);
        stroke.setShader(null);
        stroke.setColor(0x66C9A8FF);
        stroke.setStrokeWidth(9 * s);
        cv.drawPath(pill, stroke);
        stroke.setColor(0xFFD7BFFF);
        stroke.setStrokeWidth(3 * s);
        cv.drawPath(pill, stroke);

        // divisórias
        div.setStrokeWidth(2 * s);
        if (sel != 1 && sel != 2) cv.drawLine(465 * s, 30 * s, 465 * s, 86 * s, div);
        if (sel != 2 && sel != 3) cv.drawLine(703 * s, 30 * s, 703 * s, 86 * s, div);

        // ícones + rótulos
        for (int i = 0; i < 4; i++) {
            Bitmap b = g[i];
            float w = b.getWidth() * s, h = b.getHeight() * s;
            float cx = (SEG[i][0] + SEG[i][1]) / 2f * s, cy = 58 * s;
            gp.setColorFilter(i == sel ? white : dim);
            cv.drawBitmap(b, null, new RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2), gp);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) return true;
        if (e.getActionMasked() == MotionEvent.ACTION_UP) {
            float x = e.getX() / (getWidth() / 941f);
            for (int i = 0; i < 4; i++) {
                if (x >= SEG[i][0] - 4 && x <= SEG[i][1] + 4) {
                    if (listener != null) listener.onTab(i);
                    break;
                }
            }
            return true;
        }
        return super.onTouchEvent(e);
    }
}
