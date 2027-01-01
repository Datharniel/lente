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
import java.util.ArrayList;
import java.util.List;

/** As fotos já tiradas, por cima da câmara: passar com o dedo, ampliar até ao píxel, partilhar e apagar. */
final class Viewer extends View {
    interface Host {
        void onLoad(int i);
        /** Pede a zona visível com mais detalhe, em píxeis da foto direita. */
        void onDetail(int i, int left, int top, int right, int bottom, int sample);
        void onShare(int i);
        void onRemove(int i);
        /** Toca um vídeo, ou abre a foto na galeria do telemóvel. */
        void onOpen(int i);
        void onClose();
        void onEdit(int i);
    }

    static final class Page {
        Bitmap base, detail;
        /** Tamanho verdadeiro, já direita, e quanto se rodou para isso. */
        int w, h, turn;
        final Rect area = new Rect();
    }

    static final class Entry {
        final String title; final boolean video;
        Page page;
        boolean asked, failed;
        Entry(String title, boolean video) { this.title = title; this.video = video; }
    }

    private static final int WHITE = 0xFFFFFFFF, GREY = 0xFFB4BBB6;
    private static final String[] BUTTONS = {"Partilhar", "Editar", "Apagar", "Galeria"};

    private final Host host;
    private final float d;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), image = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Typeface regular, medium;
    private final Rect src = new Rect();
    private final RectF r = new RectF();
    private final Path tmp = new Path();
    final List<Entry> all = new ArrayList<Entry>();
    int index;
    float scale = 1, ox, oy;
    boolean chrome = true;
    private int insetTop, insetBottom, insetSide;
    private float drag, goal, fall;
    private boolean moving;

    Viewer(Context c, Host host) {
        super(c);
        this.host = host;
        d = c.getResources().getDisplayMetrics().density;
        regular = Typeface.create("google-sans", Typeface.NORMAL);
        medium = Typeface.create("google-sans-medium", Typeface.NORMAL);
    }

    void setInsets(int top, int bottom, int side) { insetTop = top; insetBottom = bottom; insetSide = side; invalidate(); }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { reset(); }

    void show(List<Entry> entries, int at) {
        all.clear();
        all.addAll(entries);
        index = Math.max(0, Math.min(all.size() - 1, at));
        chrome = true;
        drag = goal = fall = 0;
        moving = false;
        reset();
        want();
    }

    private void reset() { scale = 1; ox = oy = 0; invalidate(); }

    /** Depois de apagar: fica a seguinte. */
    void removed(int i) {
        if (i < 0 || i >= all.size()) return;
        all.remove(i);
        if (index > i || index >= all.size()) index = Math.max(0, index - 1);
        reset();
        want();
    }

    /** Pede as vizinhas e larga as que já ficaram longe. */
    private void want() {
        for (int i = 0; i < all.size(); i++) {
            Entry e = all.get(i);
            if (Math.abs(i - index) > 2) { if (e.page != null) { e.page = null; e.asked = false; } }
            else if (i != index && e.page != null) e.page.detail = null;
        }
        for (int k : new int[]{0, 1, -1}) {
            int i = index + k;
            if (i >= 0 && i < all.size() && !all.get(i).asked) { all.get(i).asked = true; host.onLoad(i); }
        }
    }

    private Page page() { return index < all.size() ? all.get(index).page : null; }

    private float fit(Page g) { return Math.min(getWidth() / (float) g.w, getHeight() / (float) g.h); }

    /** Ampliação de um toque duplo: pelo menos 2,5×, e numa panorâmica o que encher o ecrã. */
    private float closer(Page g) {
        float f = fit(g);
        return Math.max(2.5f, Math.max(getWidth() / (g.w * f), getHeight() / (g.h * f)));
    }

    /** Até cada píxel da foto ocupar três do ecrã. */
    private float most(Page g) { return Math.max(closer(g), 3 / fit(g)); }

    private void clamp(Page g) {
        float f = fit(g) * scale, mx = Math.max(0, (g.w * f - getWidth()) / 2), my = Math.max(0, (g.h * f - getHeight()) / 2);
        ox = Math.max(-mx, Math.min(mx, ox));
        oy = Math.max(-my, Math.min(my, oy));
    }

    private void zoomAt(Page g, float to, float x, float y) {
        to = Math.max(1, Math.min(most(g), to));
        float k = to / scale, px = x - getWidth() / 2f, py = y - getHeight() / 2f;
        ox = px - (px - ox) * k;
        oy = py - (py - oy) * k;
        scale = to;
        clamp(g);
        invalidate();
    }

    /** De uma zona da foto direita para a do ficheiro, que pode estar deitado. */
    static int[] source(int l, int t, int r, int b, int w, int h, int turn) {
        switch (turn) {
            case 90: return new int[]{t, h - r, b, h - l};
            case 180: return new int[]{w - r, h - b, w - l, h - t};
            case 270: return new int[]{w - b, l, w - t, r};
            default: return new int[]{l, t, r, b};
        }
    }

    private void askDetail() {
        Page g = page();
        if (g == null || all.get(index).video) return;
        float f = fit(g) * scale;
        if (g.w * f < g.base.getWidth() * 1.15f) { g.detail = null; return; }
        float left = g.w / 2f - (getWidth() / 2f + ox) / f, top = g.h / 2f - (getHeight() / 2f + oy) / f;
        int l = Math.max(0, (int) left), t = Math.max(0, (int) top), rr = Math.min(g.w, (int) (left + getWidth() / f) + 1), b = Math.min(g.h, (int) (top + getHeight() / f) + 1);
        if (rr - l < 8 || b - t < 8) return;
        int sample = 1;
        while (1 / f >= sample * 2) sample *= 2;
        host.onDetail(index, l, t, rr, b, sample);
    }

    // ---- desenho ----

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        boolean again = false;
        if (moving) {
            drag += (goal - drag) * 0.3f;
            if (Math.abs(goal - drag) < 1.5f) {
                moving = false;
                if (goal != 0) { index += goal < 0 ? 1 : -1; scale = 1; ox = oy = 0; want(); }
                drag = goal = 0;
            }
            again = true;
        }
        fill(((int) (255 * (1 - Math.min(0.6f, fall / h)))) << 24);
        c.drawRect(0, 0, w, h, p);
        float gap = 18 * d;
        drawPage(c, index, drag);
        if (drag > 0) drawPage(c, index - 1, drag - w - gap);
        if (drag < 0) drawPage(c, index + 1, drag + w + gap);
        if (chrome && fall == 0) drawChrome(c);
        if (again) postInvalidateOnAnimation();
    }

    private void drawPage(Canvas c, int i, float dx) {
        if (i < 0 || i >= all.size()) return;
        Entry e = all.get(i);
        float cx = getWidth() / 2f + dx, cy = getHeight() / 2f + (i == index ? fall : 0);
        p.setTextAlign(Paint.Align.CENTER);
        if (e.page == null) { text(c, e.failed ? "Não consegui abrir esta" : "A abrir…", cx, cy, 15, GREY, medium); return; }
        Page g = e.page;
        boolean here = i == index;
        float f = fit(g) * (here ? scale : 1);
        if (here) { cx += ox; cy += oy; }
        r.set(cx - g.w * f / 2, cy - g.h * f / 2, cx + g.w * f / 2, cy + g.h * f / 2);
        src.set(0, 0, g.base.getWidth(), g.base.getHeight());
        c.drawBitmap(g.base, src, r, image);
        if (here && g.detail != null) {
            float x0 = r.left, y0 = r.top;
            r.set(x0 + g.area.left * f, y0 + g.area.top * f, x0 + g.area.right * f, y0 + g.area.bottom * f);
            src.set(0, 0, g.detail.getWidth(), g.detail.getHeight());
            c.drawBitmap(g.detail, src, r, image);
        }
        if (e.video) {
            fill(0xB3101411);
            c.drawCircle(cx, cy, 34 * d, p);
            tmp.reset();
            tmp.moveTo(cx - 9 * d, cy - 14 * d); tmp.lineTo(cx + 15 * d, cy); tmp.lineTo(cx - 9 * d, cy + 14 * d); tmp.close();
            fill(WHITE);
            c.drawPath(tmp, p);
        }
    }

    private float topY() { return insetTop + 30 * d; }
    private float bottomY() { return getHeight() - insetBottom - 44 * d; }
    private float buttonX(int i) { return getWidth() / 2f + (i - 1.5f) * Math.min(100 * d, getWidth() / 4.2f); }

    private void drawChrome(Canvas c) {
        int w = getWidth(), h = getHeight();
        fill(0x99000000);
        c.drawRect(0, 0, w, topY() + 30 * d, p);
        c.drawRect(0, bottomY() - 32 * d, w, h, p);
        float x = insetSide + 30 * d, y = topY();
        stroke(WHITE, 2);
        c.drawLine(x - 8 * d, y, x + 8 * d, y, p);
        c.drawLine(x - 8 * d, y, x - 1 * d, y - 7 * d, p);
        c.drawLine(x - 8 * d, y, x - 1 * d, y + 7 * d, p);
        p.setTextAlign(Paint.Align.CENTER);
        if (all.isEmpty()) return;
        text(c, all.get(index).title, w / 2f, y - 8 * d, 15, WHITE, medium);
        text(c, (index + 1) + " de " + all.size(), w / 2f, y + 11 * d, 12, GREY, regular);
        for (int i = 0; i < 4; i++) {
            if (i == 1 && all.get(index).video) continue;
            float bx = buttonX(i), by = bottomY() - 8 * d;
            stroke(WHITE, 1.8f);
            if (i == 0) {
                c.drawCircle(bx + 6 * d, by - 7 * d, 3 * d, p); c.drawCircle(bx - 7 * d, by, 3 * d, p); c.drawCircle(bx + 6 * d, by + 7 * d, 3 * d, p);
                c.drawLine(bx - 4.3f * d, by - 1.5f * d, bx + 3.4f * d, by - 5.5f * d, p);
                c.drawLine(bx - 4.3f * d, by + 1.5f * d, bx + 3.4f * d, by + 5.5f * d, p);
            } else if (i == 1) {
                c.drawLine(bx - 7 * d, by + 7 * d, bx + 5 * d, by - 5 * d, p);
                c.drawLine(bx - 7 * d, by + 7 * d, bx - 8.5f * d, by + 8.5f * d, p);
                tmp.reset();
                tmp.moveTo(bx - 8.5f * d, by + 8.5f * d); tmp.lineTo(bx - 7.5f * d, by + 3 * d); tmp.lineTo(bx + 4 * d, by - 8.5f * d); tmp.lineTo(bx + 8.5f * d, by - 4 * d); tmp.lineTo(bx - 3 * d, by + 7.5f * d); tmp.close();
                c.drawPath(tmp, p);
            } else if (i == 2) {
                c.drawLine(bx - 8 * d, by - 6 * d, bx + 8 * d, by - 6 * d, p);
                c.drawLine(bx - 3 * d, by - 9 * d, bx + 3 * d, by - 9 * d, p);
                r.set(bx - 6 * d, by - 6 * d, bx + 6 * d, by + 9 * d);
                c.drawRoundRect(r, 2.5f * d, 2.5f * d, p);
            } else {
                r.set(bx - 9 * d, by - 8 * d, bx + 9 * d, by + 8 * d);
                c.drawRoundRect(r, 3 * d, 3 * d, p);
                tmp.reset();
                tmp.moveTo(bx - 8 * d, by + 5 * d); tmp.lineTo(bx - 2.5f * d, by - 1.5f * d); tmp.lineTo(bx + 2 * d, by + 3.5f * d); tmp.lineTo(bx + 4.5f * d, by + 1 * d); tmp.lineTo(bx + 8.5f * d, by + 5 * d);
                c.drawPath(tmp, p);
                c.drawCircle(bx + 4 * d, by - 3.5f * d, 1.3f * d, p);
            }
            text(c, BUTTONS[i], bx, by + 24 * d, 12, WHITE, medium);
        }
    }

    private void fill(int color) { p.setStyle(Paint.Style.FILL); p.setColor(color); }

    private void stroke(int color, float width) { p.setStyle(Paint.Style.STROKE); p.setColor(color); p.setStrokeWidth(width * d); p.setStrokeCap(Paint.Cap.ROUND); }

    private void text(Canvas c, String t, float x, float y, float sp, int color, Typeface f) {
        fill(color);
        p.setTypeface(f);
        p.setTextSize(sp * d);
        c.drawText(t, x, y - (p.ascent() + p.descent()) / 2, p);
    }

    // ---- toques ----

    private float downX, downY, lastX, lastY, pinch, startScale;
    private long downAt, tappedAt;
    private boolean moved, pinched, again;
    /** 0 por decidir, 1 passar de foto, 2 puxar para fechar, 3 mover a foto ampliada. */
    private int way;
    private final Runnable single = new Runnable() { @Override public void run() { tappedAt = 0; chrome = !chrome; invalidate(); } };

    private static long now() { return System.nanoTime() / 1000000L; }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        Page g = page();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (moving) { drag = goal; moving = false; if (goal != 0) { index += goal < 0 ? 1 : -1; drag = goal = 0; reset(); want(); } }
                downX = lastX = x; downY = lastY = y; downAt = now();
                moved = pinched = again = false;
                way = 0;
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (g != null && e.getPointerCount() == 2 && drag == 0 && fall == 0) { pinched = true; pinch = span(e); startScale = scale; lastX = midX(e); lastY = midY(e); }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (pinched) {
                    if (e.getPointerCount() < 2) { lastX = x; lastY = y; again = true; return true; }
                    if (again) { pinch = span(e); startScale = scale; again = false; lastX = midX(e); lastY = midY(e); }
                    if (g == null) return true;
                    float mx = midX(e), my = midY(e);
                    ox += mx - lastX; oy += my - lastY;
                    lastX = mx; lastY = my;
                    zoomAt(g, startScale * span(e) / Math.max(1, pinch), mx, my);
                    return true;
                }
                if (!moved && Math.abs(x - downX) < 8 * d && Math.abs(y - downY) < 8 * d) return true;
                moved = true;
                if (way == 0) way = scale > 1.01f ? 3 : Math.abs(x - downX) >= Math.abs(y - downY) ? 1 : 2;
                float dx = x - lastX, dy = y - lastY;
                lastX = x; lastY = y;
                if (way == 3 && g != null) {
                    float before = ox;
                    if (drag == 0) { ox += dx; oy += dy; clamp(g); dx -= ox - before; }
                    // Na borda da foto ampliada, continuar a puxar passa para a seguinte.
                    if (drag != 0 || Math.abs(dx) > 0.5f && Math.abs(x - downX) > Math.abs(y - downY)) pull(dx);
                } else if (way == 1) pull(dx);
                else if (way == 2) fall = Math.max(0, fall + dy);
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL:
                settle(0);
                return true;
            case MotionEvent.ACTION_UP:
                if (pinched) { askDetail(); return true; }
                if (!moved) { tap(x, y, g); return true; }
                if (way == 2) {
                    boolean close = fall > 110 * d;
                    fall = 0;
                    if (close) host.onClose();
                    invalidate();
                    return true;
                }
                if (drag != 0) {
                    boolean quick = now() - downAt < 260 && Math.abs(x - downX) > 30 * d;
                    settle(Math.abs(drag) > getWidth() * 0.25f || quick ? drag : 0);
                } else askDetail();
                return true;
            default: return true;
        }
    }

    private void pull(float dx) {
        float was = drag;
        boolean end = drag + dx > 0 && index == 0 || drag + dx < 0 && index >= all.size() - 1;
        drag += end ? dx * 0.25f : dx;
        if (was != 0 && was * drag < 0) drag = 0;
    }

    private void settle(float to) {
        if (to > 0 && index == 0 || to < 0 && index >= all.size() - 1) to = 0;
        goal = to == 0 ? 0 : Math.signum(to) * (getWidth() + 18 * d);
        moving = true;
        fall = 0;
        invalidate();
    }

    private void tap(float x, float y, Page g) {
        if (chrome) {
            if (y < topY() + 30 * d) { if (x < insetSide + 80 * d) host.onClose(); return; }
            if (y > bottomY() - 32 * d) {
                for (int i = 0; i < 4; i++) if (Math.abs(x - buttonX(i)) < 44 * d && !all.isEmpty()) { if (i == 0) host.onShare(index); else if (i == 1) { if (!all.get(index).video) host.onEdit(index); } else if (i == 2) host.onRemove(index); else host.onOpen(index); return; }
                return;
            }
        }
        if (all.isEmpty()) return;
        if (all.get(index).video && Math.abs(x - getWidth() / 2f) < 60 * d && Math.abs(y - getHeight() / 2f) < 60 * d) { host.onOpen(index); return; }
        long t = now();
        if (g != null && !all.get(index).video && t - tappedAt < 280) {
            removeCallbacks(single);
            tappedAt = 0;
            if (scale > 1.01f) { scale = 1; ox = oy = 0; g.detail = null; invalidate(); } else { zoomAt(g, closer(g), x, y); askDetail(); }
            return;
        }
        tappedAt = t;
        postDelayed(single, 290);
    }

    private static float span(MotionEvent e) { float x = e.getX(0) - e.getX(1), y = e.getY(0) - e.getY(1); return (float) Math.sqrt(x * x + y * y); }
    private static float midX(MotionEvent e) { return (e.getX(0) + e.getX(1)) / 2; }
    private static float midY(MotionEvent e) { return (e.getY(0) + e.getY(1)) / 2; }
}
