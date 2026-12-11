package org.retromax;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;

public class PadView extends View {
    public static final int B = 1, Y = 2, SEL = 4, STA = 8, UP = 16, DN = 32, LF = 64, RT = 128,
            A = 256, X = 512, L = 1024, R = 2048, L2 = 4096, R2 = 8192;
    private static final int BTN = 0, DPAD = 1, STICK = 2, CBTN = 3;

    private static class Ctl {
        int kind, bit, dx, dy;
        float cx, cy, r, hw, sx, sy;
        String label;
        boolean down;
    }

    private final ArrayList<Ctl> ctls = new ArrayList<Ctl>();
    private final String system;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int touchMask, tlx, tly, trx, try_, extraMask;
    private float axX, axY;

    public PadView(Context c, String system) {
        super(c);
        this.system = system;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(3f);
        line.setColor(0x99FFFFFF);
        text.setColor(0xDDFFFFFF);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
    }

    public void setExtra(int bit, boolean on) {
        extraMask = on ? (extraMask | bit) : (extraMask & ~bit);
        push();
    }

    public void setAxes(float x, float y) {
        axX = Math.abs(x) < 0.15f ? 0 : x;
        axY = Math.abs(y) < 0.15f ? 0 : y;
        push();
    }

    private void push() {
        int lx = tlx != 0 ? tlx : (int) (axX * 32767);
        int ly = tly != 0 ? tly : (int) (axY * 32767);
        Native.input(touchMask | extraMask, lx, ly, trx, try_);
    }

    private Ctl add(int kind, float cx, float cy, float r, float hw, int bit, String label) {
        Ctl c = new Ctl();
        c.kind = kind; c.cx = cx; c.cy = cy; c.r = r; c.hw = hw; c.bit = bit; c.label = label;
        ctls.add(c);
        return c;
    }

    private void btn(float cx, float cy, float r, int bit, String label) { add(BTN, cx, cy, r, r, bit, label); }

    private void cbtn(float cx, float cy, float r, int dx, int dy, String label) {
        Ctl c = add(CBTN, cx, cy, r, r, 0, label);
        c.dx = dx; c.dy = dy;
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        ctls.clear();
        boolean land = w > h;
        float u = land ? h / 8f : w / 9f;
        float top = land ? 0 : h * 0.52f;
        float yb = h - 3.0f * u;
        float xL = 2.6f * u, xR = w - 2.6f * u;
        boolean n64 = system.equals("n64");

        if (n64) {
            add(STICK, xL, yb, 1.4f * u, 0, 0, "");
            add(DPAD, xL + 2.7f * u, yb + 0.9f * u, 0.9f * u, 0, 0, "");
            btn(xR + 0.8f * u, yb + 0.9f * u, 0.8f * u, B, "A");
            btn(xR - 0.7f * u, yb + 1.1f * u, 0.65f * u, Y, "B");
            float cy = yb - 1.5f * u, o = 0.9f * u, cr = 0.5f * u;
            cbtn(xR, cy - o, cr, 0, -1, "C▲");
            cbtn(xR, cy + o, cr, 0, 1, "C▼");
            cbtn(xR - o, cy, cr, -1, 0, "C◀");
            cbtn(xR + o, cy, cr, 1, 0, "C▶");
            btn(1.3f * u, top + 1.0f * u, 0.75f * u, L, "L");
            btn(1.3f * u, top + 2.6f * u, 0.7f * u, L2, "Z");
            btn(w - 1.3f * u, top + 1.0f * u, 0.75f * u, R, "R");
            add(BTN, w / 2f, h - 0.9f * u, 0.45f * u, 1.0f * u, STA, "START");
            return;
        }

        add(DPAD, xL, yb, 1.5f * u, 0, 0, "");
        if (system.equals("gba")) {
            btn(xR + 0.9f * u, yb - 0.4f * u, 0.85f * u, A, "A");
            btn(xR - 0.9f * u, yb + 0.5f * u, 0.85f * u, B, "B");
        } else if (system.equals("snes")) {
            float o = 1.3f * u, r = 0.75f * u;
            btn(xR + o, yb, r, A, "A");
            btn(xR, yb + o, r, B, "B");
            btn(xR, yb - o, r, X, "X");
            btn(xR - o, yb, r, Y, "Y");
        } else {  // md: A B C / X Y Z
            float o = 1.4f * u, r = 0.65f * u;
            btn(xR - o, yb + 0.9f * u, r, Y, "A");
            btn(xR, yb + 0.9f * u, r, B, "B");
            btn(xR + o, yb + 0.9f * u, r, A, "C");
            btn(xR - o, yb - 0.9f * u, r, L, "X");
            btn(xR, yb - 0.9f * u, r, X, "Y");
            btn(xR + o, yb - 0.9f * u, r, R, "Z");
        }
        if (!system.equals("md")) {
            btn(1.3f * u, top + 1.0f * u, 0.8f * u, L, "L");
            btn(w - 1.3f * u, top + 1.0f * u, 0.8f * u, R, "R");
        }
        add(BTN, w / 2f - 1.3f * u, h - 0.9f * u, 0.45f * u, 1.0f * u, SEL, "SELECT");
        add(BTN, w / 2f + 1.3f * u, h - 0.9f * u, 0.45f * u, 1.0f * u, STA, "START");
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int act = e.getActionMasked();
        boolean ending = act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL;
        int skip = act == MotionEvent.ACTION_POINTER_UP ? e.getActionIndex() : -1;
        int mask = 0, lx = 0, ly = 0, rx = 0, ry = 0;
        for (Ctl c : ctls) { c.down = false; c.sx = 0; c.sy = 0; }
        if (!ending) {
            for (int i = 0; i < e.getPointerCount(); i++) {
                if (i == skip) continue;
                float px = e.getX(i), py = e.getY(i);
                for (Ctl c : ctls) {
                    float dx = px - c.cx, dy = py - c.cy;
                    float d = (float) Math.hypot(dx, dy);
                    switch (c.kind) {
                        case BTN:
                            boolean hit = c.hw > c.r
                                    ? (Math.abs(dx) <= c.hw * 1.15f && Math.abs(dy) <= c.r * 1.2f)
                                    : d <= c.r * 1.2f;
                            if (hit) { mask |= c.bit; c.down = true; }
                            break;
                        case DPAD:
                            if (d < c.r * 1.6f && d > c.r * 0.2f) {
                                if (dx > 0.38f * d) mask |= RT;
                                if (dx < -0.38f * d) mask |= LF;
                                if (dy > 0.38f * d) mask |= DN;
                                if (dy < -0.38f * d) mask |= UP;
                                c.down = true;
                            }
                            break;
                        case STICK:
                            if (d < c.r * 2.0f && d > 0) {
                                float k = Math.min(1f, d / c.r);
                                c.sx = dx / d * k; c.sy = dy / d * k;
                                lx = (int) (c.sx * 32767); ly = (int) (c.sy * 32767);
                                c.down = true;
                            }
                            break;
                        case CBTN:
                            if (d <= c.r * 1.2f) { rx += c.dx * 32767; ry += c.dy * 32767; c.down = true; }
                            break;
                    }
                }
            }
        }
        touchMask = mask; tlx = lx; tly = ly;
        trx = Math.max(-32767, Math.min(32767, rx));
        try_ = Math.max(-32767, Math.min(32767, ry));
        push();
        invalidate();
        return true;
    }

    @Override protected void onDraw(Canvas cv) {
        for (Ctl c : ctls) {
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(c.down ? 0x99FFFFFF : 0x44FFFFFF);
            switch (c.kind) {
                case DPAD: {
                    float r = c.r, t = r * 0.62f;
                    cv.drawRoundRect(new RectF(c.cx - r, c.cy - t / 2, c.cx + r, c.cy + t / 2), 12, 12, fill);
                    cv.drawRoundRect(new RectF(c.cx - t / 2, c.cy - r, c.cx + t / 2, c.cy + r), 12, 12, fill);
                    cv.drawRoundRect(new RectF(c.cx - r, c.cy - t / 2, c.cx + r, c.cy + t / 2), 12, 12, line);
                    cv.drawRoundRect(new RectF(c.cx - t / 2, c.cy - r, c.cx + t / 2, c.cy + r), 12, 12, line);
                    break;
                }
                case STICK: {
                    cv.drawCircle(c.cx, c.cy, c.r, fill);
                    cv.drawCircle(c.cx, c.cy, c.r, line);
                    fill.setColor(0x88B58CFF);
                    cv.drawCircle(c.cx + c.sx * c.r * 0.6f, c.cy + c.sy * c.r * 0.6f, c.r * 0.5f, fill);
                    break;
                }
                default: {
                    if (c.hw > c.r) {
                        RectF rc = new RectF(c.cx - c.hw, c.cy - c.r, c.cx + c.hw, c.cy + c.r);
                        cv.drawRoundRect(rc, c.r, c.r, fill);
                        cv.drawRoundRect(rc, c.r, c.r, line);
                        text.setTextSize(c.r * 0.9f);
                    } else {
                        cv.drawCircle(c.cx, c.cy, c.r, fill);
                        cv.drawCircle(c.cx, c.cy, c.r, line);
                        text.setTextSize(c.r * 0.9f);
                    }
                    cv.drawText(c.label, c.cx, c.cy + text.getTextSize() * 0.35f, text);
                }
            }
        }
    }
}
