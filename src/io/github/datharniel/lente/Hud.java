package io.github.datharniel.lente;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/** Toda a interface: desenha por cima do visor e trata os toques. */
final class Hud extends View {
    interface Host {
        void onChip(int index);
        void onSettings();
        void onToggle(int which);
        void onTapFocus(float u, float v);
        void onShutter();
        void onThumb();
        void onDiagnostics();
        void onTick();
    }

    static final int T_TORCH = 0, T_GRID = 1, T_PEAK = 2, T_LOUPE = 3, T_RAW = 4, T_TIMER = 5;
    private static final float[] SPACING = {9, 11, 16, 24, 16, 92};
    private static final int WHITE = 0xFFFFFFFF, DIM = 0xFF9AA09C, DARK = 0xFF101411;

    final Settings s;
    final Host host;
    int accent = 0xFFBFE8C8;

    /** Visor em píxeis. */
    final RectF view = new RectF();
    Bitmap thumb, peakBitmap;
    int countdown;
    boolean busy;
    String message;

    private final float d;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface regular, medium;
    private final Path corners = new Path(), tmp = new Path();
    private final RectF r = new RectF();
    private final Rect src = new Rect();
    private int insetTop, insetBottom;
    private float barY, valueY, rulerY, tabsY, shutterY, chipsY;
    private float angle, targetAngle;
    private float blackout, flash;
    private long toastUntil, reticleUntil;
    private String toast;
    private float reticleX, reticleY;
    private int reticleState;

    Hud(Context c, Settings s, Host host) {
        super(c);
        this.s = s;
        this.host = host;
        d = c.getResources().getDisplayMetrics().density;
        regular = Typeface.create("google-sans", Typeface.NORMAL);
        medium = Typeface.create("google-sans-medium", Typeface.NORMAL);
    }

    // ---- disposição ----

    void setInsets(int top, int bottom) { insetTop = top; insetBottom = bottom; relayout(getWidth(), getHeight()); }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { relayout(w, h); }

    void relayout(int w, int h) {
        if (w == 0 || h == 0) return;
        float vh = w * 4f / 3f, need = 232 * d;
        float top = insetTop + 52 * d;
        float free = h - insetBottom - top - vh;
        if (free < need) top = Math.max(insetTop, top - (need - free));
        view.set(0, top, w, top + vh);
        barY = Math.min(insetTop + 26 * d, top + 26 * d);
        float below = Math.max(need, h - insetBottom - view.bottom);
        float base = h - insetBottom - below, extra = (below - need) / 4;
        valueY = base + 26 * d + extra;
        rulerY = valueY + 24 * d;
        tabsY = rulerY + 54 * d + extra;
        shutterY = tabsY + 68 * d + extra;
        chipsY = view.bottom - 38 * d;
        corners.reset();
        corners.setFillType(Path.FillType.EVEN_ODD);
        corners.addRect(view, Path.Direction.CW);
        corners.addRoundRect(view, 22 * d, 22 * d, Path.Direction.CW);
        invalidate();
    }

    // ---- estado vindo de fora ----

    void setDeviceRotation(int degrees) {
        float t = -degrees;
        while (t - angle > 180) t -= 360;
        while (t - angle < -180) t += 360;
        targetAngle = t;
        invalidate();
    }

    void showToast(String text) { toast = text; toastUntil = now() + 1600; invalidate(); }
    void switching(boolean on) { blackout = on ? 1 : Math.min(blackout, 0.99f); invalidate(); }
    void shot() { flash = 1; invalidate(); }

    /** 0 a focar, 1 focado, 2 falhou. */
    void reticle(int state) {
        reticleState = state;
        reticleUntil = now() + (state == 0 ? 3000 : 900);
        invalidate();
    }

    private static long now() { return System.nanoTime() / 1000000L; }

    // ---- desenho ----

    @Override protected void onDraw(Canvas c) {
        boolean again = false;
        int w = getWidth(), h = getHeight();
        if (Math.abs(targetAngle - angle) > 0.5f) { angle += (targetAngle - angle) * 0.25f; again = true; } else angle = targetAngle;

        if (peakBitmap != null && s.peaking && blackout == 0) {
            float k = s.appCrop() * (s.loupe ? Settings.LOUPE : 1);
            c.save();
            c.clipRect(view);
            float hw = view.width() / 2 * k, hh = view.height() / 2 * k;
            r.set(view.centerX() - hw, view.centerY() - hh, view.centerX() + hw, view.centerY() + hh);
            src.set(0, 0, peakBitmap.getWidth(), peakBitmap.getHeight());
            p.setColor(WHITE);
            c.drawBitmap(peakBitmap, src, r, p);
            c.restore();
        }
        if (blackout > 0) {
            fill(((int) (blackout * 235) << 24));
            c.drawRect(view.left, view.top, view.right, view.bottom, p);
            if (blackout < 1) { blackout = Math.max(0, blackout - 0.09f); again = true; }
        }
        if (s.grid) drawGrid(c);
        if (flash > 0) {
            fill((int) (flash * 200) << 24);
            c.drawRect(view.left, view.top, view.right, view.bottom, p);
            flash = Math.max(0, flash - 0.1f); again = true;
        }

        fill(0xFF000000);
        c.drawRect(0, 0, w, view.top, p);
        c.drawRect(0, view.bottom, w, h, p);
        c.drawPath(corners, p);

        long t = now();
        if (t < reticleUntil) { drawReticle(c); again = true; }
        drawBar(c);
        drawChips(c);
        drawDial(c);
        drawTabs(c);
        drawShutterRow(c);

        if (countdown > 0) {
            p.setTextAlign(Paint.Align.CENTER);
            text(c, String.valueOf(countdown), view.centerX(), view.centerY(), 96, WHITE, medium, true);
        }
        if (message != null) {
            pill(c, message, view.centerX(), view.centerY(), 15);
        } else if (t < toastUntil && toast != null) {
            pill(c, toast, view.centerX(), view.top + 34 * d, 14);
            again = true;
        }
        if (again) postInvalidateOnAnimation();
    }

    private void fill(int color) { p.setStyle(Paint.Style.FILL); p.setColor(color); }

    private void stroke(int color, float width) {
        p.setStyle(Paint.Style.STROKE); p.setColor(color); p.setStrokeWidth(width * d); p.setStrokeCap(Paint.Cap.ROUND);
    }

    /** Texto centrado na vertical em y. */
    private void text(Canvas c, String t, float x, float y, float sp, int color, Typeface f, boolean rotate) {
        fill(color);
        p.setTypeface(f);
        p.setTextSize(sp * d);
        float dy = -(p.ascent() + p.descent()) / 2;
        if (rotate) { c.save(); c.rotate(angle, x, y); }
        c.drawText(t, x, y + dy, p);
        if (rotate) c.restore();
    }

    private void pill(Canvas c, String t, float x, float y, float sp) {
        p.setTypeface(medium); p.setTextSize(sp * d);
        float hw = p.measureText(t) / 2 + 16 * d;
        fill(0xCC101411);
        r.set(x - hw, y - 18 * d, x + hw, y + 18 * d);
        c.drawRoundRect(r, 18 * d, 18 * d, p);
        p.setTextAlign(Paint.Align.CENTER);
        text(c, t, x, y, sp, WHITE, medium, false);
    }

    private void drawGrid(Canvas c) {
        stroke(0x66FFFFFF, 0.8f);
        for (int i = 1; i < 3; i++) {
            float x = view.left + view.width() * i / 3, y = view.top + view.height() * i / 3;
            c.drawLine(x, view.top, x, view.bottom, p);
            c.drawLine(view.left, y, view.right, y, p);
        }
    }

    private void drawReticle(Canvas c) {
        stroke(reticleState == 2 ? 0xFFFFB4AB : reticleState == 1 ? accent : WHITE, 1.8f);
        c.drawCircle(reticleX, reticleY, (reticleState == 0 ? 34 : 30) * d, p);
        fill(p.getColor());
        c.drawCircle(reticleX, reticleY, 2 * d, p);
    }

    private float barX(int i) { return getWidth() * (i + 0.5f) / 5f; }

    private void drawBar(Canvas c) {
        boolean[] on = {s.torch, s.grid, s.peaking, s.loupe, s.raw};
        for (int i = 0; i < 5; i++) {
            float x = barX(i);
            if (on[i]) {
                fill(accent);
                r.set(x - 26 * d, barY - 17 * d, x + 26 * d, barY + 17 * d);
                c.drawRoundRect(r, 17 * d, 17 * d, p);
            }
            c.save();
            c.rotate(angle, x, barY);
            icon(c, i, x, barY, on[i] ? DARK : WHITE);
            c.restore();
        }
    }

    private void icon(Canvas c, int which, float x, float y, int color) {
        float u = d;
        stroke(color, 1.8f);
        switch (which) {
            case T_TORCH:
                tmp.reset();
                tmp.moveTo(x + 2 * u, y - 10 * u); tmp.lineTo(x - 6 * u, y + 2 * u); tmp.lineTo(x - 0.5f * u, y + 2 * u);
                tmp.lineTo(x - 2 * u, y + 10 * u); tmp.lineTo(x + 6 * u, y - 2 * u); tmp.lineTo(x + 0.5f * u, y - 2 * u);
                tmp.close();
                fill(color);
                c.drawPath(tmp, p);
                break;
            case T_GRID:
                r.set(x - 9 * u, y - 9 * u, x + 9 * u, y + 9 * u);
                c.drawRoundRect(r, 3 * u, 3 * u, p);
                c.drawLine(x - 3 * u, y - 9 * u, x - 3 * u, y + 9 * u, p);
                c.drawLine(x + 3 * u, y - 9 * u, x + 3 * u, y + 9 * u, p);
                c.drawLine(x - 9 * u, y - 3 * u, x + 9 * u, y - 3 * u, p);
                c.drawLine(x - 9 * u, y + 3 * u, x + 9 * u, y + 3 * u, p);
                break;
            case T_PEAK:
                for (int sx = -1; sx <= 1; sx += 2) for (int sy = -1; sy <= 1; sy += 2) {
                    c.drawLine(x + sx * 10 * u, y + sy * 9 * u, x + sx * 5.5f * u, y + sy * 9 * u, p);
                    c.drawLine(x + sx * 10 * u, y + sy * 9 * u, x + sx * 10 * u, y + sy * 4.5f * u, p);
                }
                tmp.reset();
                tmp.moveTo(x - 5.5f * u, y + 4 * u); tmp.lineTo(x, y - 5 * u); tmp.lineTo(x + 5.5f * u, y + 4 * u); tmp.close();
                c.drawPath(tmp, p);
                break;
            case T_LOUPE:
                c.drawCircle(x - 2 * u, y - 2 * u, 7 * u, p);
                c.drawLine(x + 3.2f * u, y + 3.2f * u, x + 9 * u, y + 9 * u, p);
                c.drawLine(x - 5 * u, y - 2 * u, x + 1 * u, y - 2 * u, p);
                c.drawLine(x - 2 * u, y - 5 * u, x - 2 * u, y + 1 * u, p);
                break;
            case T_RAW:
                p.setTextAlign(Paint.Align.CENTER);
                text(c, "RAW", x, y, 13, color, medium, false);
                break;
            default:
                c.drawCircle(x, y + 1 * u, 9 * u, p);
                c.drawLine(x, y + 1 * u, x, y - 4 * u, p);
                c.drawLine(x - 3 * u, y - 11.5f * u, x + 3 * u, y - 11.5f * u, p);
        }
    }

    private void flower(Canvas c, float x, float y, int color, int hole) {
        fill(color);
        for (int i = 0; i < 5; i++) {
            double a = Math.PI * 2 * i / 5 - Math.PI / 2;
            c.drawCircle(x + (float) Math.cos(a) * 5.6f * d, y + (float) Math.sin(a) * 5.6f * d, 4.3f * d, p);
        }
        fill(hole);
        c.drawCircle(x, y, 2.9f * d, p);
    }

    private float chipX(int i) { return view.centerX() + (i - (s.chips.size() - 1) / 2f) * 48 * d; }

    private void drawChips(Canvas c) {
        int n = s.chips.size();
        if (n == 0) return;
        r.set(chipX(0) - 25 * d, chipsY - 25 * d, chipX(n - 1) + 25 * d, chipsY + 25 * d);
        fill(0x8C101411);
        c.drawRoundRect(r, 25 * d, 25 * d, p);
        for (int i = 0; i < n; i++) {
            Settings.Chip chip = s.chips.get(i);
            boolean on = i == s.chip;
            float x = chipX(i);
            if (on) { fill(accent); c.drawCircle(x, chipsY, 21 * d, p); }
            if (chip.macro) {
                c.save(); c.rotate(angle, x, chipsY);
                flower(c, x, chipsY, on ? DARK : WHITE, on ? accent : DARK);
                c.restore();
            } else {
                p.setTextAlign(Paint.Align.CENTER);
                text(c, on ? Optics.zoomLabel(s.zoom) + "×" : chip.label, x, chipsY, on ? 13.5f : 14, on ? DARK : WHITE, medium, true);
            }
        }
    }

    private void drawDial(Canvas c) {
        if (s.lens == null) return;
        int tab = s.tab, w = getWidth();
        boolean en = s.enabled(tab), auto = s.auto(tab);
        float cx = w / 2f;
        p.setTextAlign(Paint.Align.CENTER);
        text(c, s.value(tab), cx, valueY, 20, !en ? DIM : auto ? WHITE : accent, medium, false);

        if (en) {
            // botão A: ligado = automático
            r.set(16 * d, valueY - 15 * d, (tab == Settings.ZOOM ? 80 : 72) * d, valueY + 15 * d);
            String label = tab == Settings.ZOOM || tab == Settings.EV ? "Repor" : "Auto";
            boolean reset = tab == Settings.ZOOM || tab == Settings.EV;
            if (!reset || !auto) {
                if (auto) fill(accent); else stroke(0xFF5B625D, 1.2f);
                c.drawRoundRect(r, 15 * d, 15 * d, p);
                text(c, label, r.centerX(), r.centerY(), 13, auto ? DARK : WHITE, medium, false);
            }
        }
        if (!en) return;
        int steps = s.steps(tab);
        float gap = SPACING[tab] * d, pos = s.pos(tab) * steps;
        int every = Math.max(1, (int) Math.ceil(58 * d / gap));
        if (tab == Settings.FOCUS) every = 10;
        for (int i = Math.max(0, (int) (pos - cx / gap)); i <= Math.min(steps, pos + cx / gap + 1); i++) {
            float x = cx + (i - pos) * gap;
            float fade = 1 - Math.min(1, Math.abs(x - cx) / (cx * 0.98f));
            int a = (int) (255 * Math.min(1, fade * 1.7f));
            boolean major = i % every == 0;
            stroke((a << 24) | (major ? 0xFFFFFF : 0x7A827D), major ? 2 : 1.4f);
            c.drawLine(x, rulerY + (major ? 0 : 4) * d, x, rulerY + 14 * d, p);
            if (major) text(c, s.labelAt(tab, i / (float) steps), x, rulerY + 27 * d, 11.5f, (a << 24) | 0xB4BBB6, regular, false);
        }
        stroke(accent, 3);
        c.drawLine(cx, rulerY - 5 * d, cx, rulerY + 15 * d, p);
    }

    private float tabX(int i) { return 12 * d + (getWidth() - 24 * d) * (i + 0.5f) / Settings.TABS.length; }

    private void drawTabs(Canvas c) {
        p.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < Settings.TABS.length; i++) {
            float x = tabX(i);
            boolean on = i == s.tab;
            if (on) {
                fill(0xFF2A302C);
                r.set(x - 30 * d, tabsY - 16 * d, x + 30 * d, tabsY + 16 * d);
                c.drawRoundRect(r, 16 * d, 16 * d, p);
            }
            text(c, Settings.TABS[i], x, tabsY, 14, on ? WHITE : DIM, medium, false);
            if (!s.auto(i) && i != Settings.ZOOM && (s.enabled(i))) { fill(accent); c.drawCircle(x, tabsY + 21 * d, 2.2f * d, p); }
        }
    }

    private float thumbX() { return getWidth() * 0.17f; }
    private float timerX() { return getWidth() * 0.83f; }

    private void drawShutterRow(Canvas c) {
        float cx = getWidth() / 2f, y = shutterY;
        stroke(WHITE, 3.5f);
        c.drawCircle(cx, y, 36 * d, p);
        fill(busy ? 0xFF8A908C : WHITE);
        c.drawCircle(cx, y, (pressed == Z_SHUTTER ? 26 : 29.5f) * d, p);

        float tx = thumbX(), rad = 23 * d;
        if (thumb != null) {
            c.save();
            tmp.reset(); tmp.addCircle(tx, y, rad, Path.Direction.CW);
            c.clipPath(tmp);
            int m = Math.min(thumb.getWidth(), thumb.getHeight());
            int ox = (thumb.getWidth() - m) / 2, oy = (thumb.getHeight() - m) / 2;
            src.set(ox, oy, ox + m, oy + m);
            r.set(tx - rad, y - rad, tx + rad, y + rad);
            p.setColor(WHITE);
            c.drawBitmap(thumb, src, r, p);
            c.restore();
        } else { fill(0xFF1C211E); c.drawCircle(tx, y, rad, p); }

        float rx = timerX();
        fill(s.timer > 0 ? accent : 0xFF1C211E);
        c.drawCircle(rx, y, rad, p);
        if (s.timer > 0) { p.setTextAlign(Paint.Align.CENTER); text(c, s.timer + " s", rx, y, 14, DARK, medium, true); }
        else { c.save(); c.rotate(angle, rx, y); icon(c, T_TIMER, rx, y, WHITE); c.restore(); }
    }

    // ---- toques ----

    private static final int Z_NONE = 0, Z_DIAL = 1, Z_VIEW = 2, Z_SHUTTER = 3, Z_OTHER = 4;
    private int pressed;
    private float downX, downY, lastX, pinch, dragPos;
    private boolean moved, pinched;
    private int lastTick;
    private final Runnable longPress = new Runnable() {
        @Override public void run() { if (!moved && pressed == Z_OTHER) { pressed = Z_NONE; host.onDiagnostics(); } }
    };

    private boolean near(float x, float y, float cx, float cy, float rad) {
        return Math.abs(x - cx) < rad * d && Math.abs(y - cy) < rad * d;
    }

    private int zone(float x, float y) {
        if (near(x, y, getWidth() / 2f, shutterY, 44)) return Z_SHUTTER;
        if (near(x, y, getWidth() / 2f, barY, 9999) && Math.abs(y - barY) < 25 * d) return Z_OTHER;
        if (chipAt(x, y) >= 0) return Z_OTHER;
        if (y > view.top && y < view.bottom) return Z_VIEW;
        if (y > valueY - 24 * d && y < tabsY - 18 * d && !autoHit(x, y)) return Z_DIAL;
        return Z_OTHER;
    }

    private boolean autoHit(float x, float y) { return x < 88 * d && Math.abs(y - valueY) < 22 * d; }

    private int chipAt(float x, float y) {
        if (Math.abs(y - chipsY) > 28 * d) return -1;
        for (int i = 0; i < s.chips.size(); i++) if (Math.abs(x - chipX(i)) < 24 * d) return i;
        return -1;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = x; downY = y; moved = pinched = false;
                pressed = zone(x, y);
                if (pressed == Z_DIAL && s.lens != null) { dragPos = s.pos(s.tab); lastTick = tick(); }
                if (chipAt(x, y) >= 0) postDelayed(longPress, 900);
                invalidate();
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (pressed == Z_VIEW && e.getPointerCount() == 2) { pinch = span(e); pinched = true; }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(x - downX) > 8 * d || Math.abs(y - downY) > 8 * d) moved = true;
                if (pinched && e.getPointerCount() >= 2 && s.lens != null) {
                    float now = span(e);
                    if (pinch > 0) {
                        s.zoom = Optics.clamp(s.zoom * now / pinch, s.lens.zoomMin, s.lens.zoomMax);
                        host.onSettings();
                    }
                    pinch = now;
                } else if (pressed == Z_DIAL && s.lens != null && s.enabled(s.tab) && moved) {
                    dragPos = Optics.clamp(dragPos - (x - lastX) / (SPACING[s.tab] * d * s.steps(s.tab)), 0, 1);
                    s.setPos(s.tab, dragPos);
                    int t = tick();
                    if (t != lastTick) { lastTick = t; host.onTick(); }
                    host.onSettings();
                }
                lastX = x;
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPress); pressed = Z_NONE; invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                removeCallbacks(longPress);
                int z = pressed;
                pressed = Z_NONE;
                if (!moved && !pinched && z != Z_NONE) tap(z, x, y);
                invalidate();
                return true;
            default: return true;
        }
    }

    private int tick() { return Math.round(dragPos * s.steps(s.tab)); }

    private static float span(MotionEvent e) {
        float dx = e.getX(0) - e.getX(1), dy = e.getY(0) - e.getY(1);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private void tap(int z, float x, float y) {
        if (z == Z_SHUTTER) { host.onShutter(); return; }
        if (z == Z_VIEW) {
            float k = s.appCrop() * (s.loupe ? Settings.LOUPE : 1);
            float u = 0.5f + ((x - view.left) / view.width() - 0.5f) / k;
            float v = 0.5f + ((y - view.top) / view.height() - 0.5f) / k;
            reticleX = x; reticleY = y;
            reticle(0);
            host.onTapFocus(u, v);
            return;
        }
        if (z == Z_DIAL) return;
        int chip = chipAt(x, y);
        if (chip >= 0) { host.onChip(chip); return; }
        if (Math.abs(y - barY) < 25 * d) { host.onToggle(Math.max(0, Math.min(4, (int) (x / (getWidth() / 5f))))); return; }
        if (autoHit(x, y)) { s.toggleAuto(s.tab); host.onTick(); host.onSettings(); return; }
        if (Math.abs(y - tabsY) < 20 * d) {
            int i = (int) ((x - 12 * d) / ((getWidth() - 24 * d) / Settings.TABS.length));
            s.tab = Math.max(0, Math.min(Settings.TABS.length - 1, i));
            host.onTick();
            return;
        }
        if (near(x, y, thumbX(), shutterY, 32)) host.onThumb();
        else if (near(x, y, timerX(), shutterY, 32)) host.onToggle(T_TIMER);
    }
}
