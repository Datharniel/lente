package io.github.datharniel.lente;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/** Ecrã de edição: a foto ao meio, uma régua e os ajustes por baixo. Guarda sempre uma cópia. */
final class Editor extends View {
    interface Host {
        /** Pede uma nova imagem com os ajustes atuais, no tamanho dado. */
        void onPreview(int w, int h);
        void onSaveEdit();
        void onCancelEdit();
        void onTick();
    }

    private static final int WHITE = 0xFFFFFFFF, GREY = 0xFF9AA09C, DARK = 0xFF101411;
    static final float[] RATIOS = {0, 1, 4 / 5f, 3 / 4f, 4 / 3f, 16 / 9f, 9 / 16f};
    private static final String[] RATIO_NAMES = {"Original", "1:1", "4:5", "3:4", "4:3", "16:9", "9:16"};
    private final Host host;
    private final float d;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), image = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Typeface regular, medium;
    private final Rect src = new Rect();
    private final RectF r = new RectF();
    Edit edit = new Edit();
    int tab = Edit.LIGHT;
    int accent = 0xFFBFE8C8;
    /** Foto com os ajustes, e a mesma sem eles para comparar. */
    Bitmap shown;
    boolean saving;
    private int photoW = 4, photoH = 3, insetTop, insetBottom, insetSide;

    Editor(Context c, Host host) {
        super(c);
        this.host = host;
        d = c.getResources().getDisplayMetrics().density;
        regular = Typeface.create("google-sans", Typeface.NORMAL);
        medium = Typeface.create("google-sans-medium", Typeface.NORMAL);
    }

    void setInsets(int top, int bottom, int side) { insetTop = top; insetBottom = bottom; insetSide = side; invalidate(); }

    /** w × h = tamanho da foto de pé. */
    void open(Bitmap base, int w, int h) { edit = new Edit(); tab = Edit.LIGHT; shown = base; photoW = w; photoH = h; saving = false; changed(); }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { if (photoW > 0 && w > 0) changed(); }

    private float topY() { return insetTop + 28 * d; }
    private float tabsY() { return getHeight() - insetBottom - 34 * d; }
    private float rulerY() { return tabsY() - 62 * d; }
    private float ratioY() { return rulerY() - 52 * d; }

    /** Onde fica a foto no ecrã. */
    void place(RectF o) {
        float[] f = edit.frame(photoW, photoH);
        float x0 = 14 * d, x1 = getWidth() - 14 * d, y0 = topY() + 34 * d, y1 = ratioY() - 26 * d, k = Math.min((x1 - x0) / f[0], Math.max(40 * d, y1 - y0) / f[1]);
        float w = f[0] * k, h = f[1] * k, cx = (x0 + x1) / 2, cy = (y0 + y1) / 2;
        o.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
    }

    private void changed() {
        if (getWidth() == 0) return;
        place(r);
        host.onPreview(Math.max(16, Math.round(r.width())), Math.max(16, Math.round(r.height())));
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        fill(0xFF000000);
        c.drawRect(0, 0, w, h, p);
        p.setTextAlign(Paint.Align.CENTER);
        place(r);
        if (shown != null) { src.set(0, 0, shown.getWidth(), shown.getHeight()); c.drawBitmap(shown, src, r, image); }
        if (tab == Edit.STRAIGHTEN) {
            place(r);
            stroke(0x80FFFFFF, 0.8f);
            for (int i = 1; i < 3; i++) { float x = r.left + r.width() * i / 3, y = r.top + r.height() * i / 3; c.drawLine(x, r.top, x, r.bottom, p); c.drawLine(r.left, y, r.right, y, p); }
            stroke(WHITE, 2);
            c.drawRect(r.left, r.top, r.right, r.bottom, p);
        }
        button(c, "Cancelar", insetSide + 62 * d, topY(), false);
        button(c, saving ? "A guardar…" : "Guardar cópia", w - insetSide - 76 * d, topY(), !edit.plain());

        float y = ratioY();
        if (tab == Edit.STRAIGHTEN) {
            p.setTextAlign(Paint.Align.CENTER);
            for (int i = 0; i <= RATIOS.length; i++) {
                float x = ratioX(i);
                boolean on = i < RATIOS.length && edit.ratio == RATIOS[i];
                if (on) { fill(accent); r.set(x - w / 17f, y - 13 * d, x + w / 17f, y + 13 * d); c.drawRoundRect(r, 13 * d, 13 * d, p); }
                if (i < RATIOS.length) text(c, RATIO_NAMES[i], x, y, i == 0 ? 10.5f : 12, on ? DARK : WHITE, medium);
                else { stroke(WHITE, 1.8f); r.set(x - 7 * d, y - 7 * d, x + 7 * d, y + 7 * d); c.drawArc(r, -60, 290, false, p); c.drawLine(x + 3.5f * d, y - 6 * d, x + 4 * d, y - 10 * d, p); c.drawLine(x + 3.5f * d, y - 6 * d, x + 7.6f * d, y - 5.4f * d, p); }
            }
        } else {
            p.setTextAlign(Paint.Align.CENTER);
            text(c, label(), w / 2f, y, 19, edit.v[tab] == 0 ? WHITE : accent, medium);
        }
        drawRuler(c);
        for (int i = 0; i < Edit.NAMES.length; i++) {
            float x = tabX(i);
            boolean on = i == tab;
            p.setTextAlign(Paint.Align.CENTER);
            text(c, Edit.NAMES[i], x, tabsY(), 12, on ? WHITE : GREY, medium);
            boolean used = i == 0 ? edit.geometry() : edit.v[i] != 0;
            if (on) { stroke(accent, 2.4f); c.drawLine(x - 12 * d, tabsY() + 15 * d, x + 12 * d, tabsY() + 15 * d, p); }
            else if (used) { fill(accent); c.drawCircle(x, tabsY() + 15 * d, 2.2f * d, p); }
        }
    }

    private String label() {
        if (tab == Edit.STRAIGHTEN) { float a = edit.v[0] * Edit.MAX_ANGLE; return (a < 0 ? "−" : "") + Optics.comma(Math.abs(a), 1) + "°"; }
        int v = Math.round(edit.v[tab] * 100);
        return v > 0 ? "+" + v : v < 0 ? "−" + -v : "0";
    }

    private void drawRuler(Canvas c) {
        float cx = getWidth() / 2f, y = rulerY(), gap = 7 * d, pos = edit.v[tab] * 50;
        for (int i = -50; i <= 50; i++) {
            float x = cx + (i - pos) * gap, fade = 1 - Math.min(1, Math.abs(x - cx) / cx);
            if (fade <= 0) continue;
            boolean major = i % 10 == 0;
            stroke((int) (255 * Math.min(1, fade * 1.7f)) << 24 | (major ? 0xFFFFFF : 0x7A827D), major ? 2 : 1.3f);
            c.drawLine(x, y - (major ? 9 : 5) * d, x, y + (major ? 9 : 5) * d, p);
        }
        stroke(accent, 3);
        c.drawLine(cx, y - 13 * d, cx, y + 13 * d, p);
        if (tab == Edit.STRAIGHTEN) { p.setTextAlign(Paint.Align.CENTER); text(c, label(), cx, y + 24 * d, 12, edit.v[0] == 0 ? GREY : accent, medium); }
    }

    private float tabX(int i) { return getWidth() * (i + 0.5f) / Edit.NAMES.length; }
    private float ratioX(int i) { return getWidth() * (i + 0.5f) / (RATIOS.length + 1); }

    private void button(Canvas c, String t, float x, float y, boolean strong) {
        p.setTypeface(medium); p.setTextSize(14 * d);
        float hw = p.measureText(t) / 2 + 14 * d;
        if (strong) { fill(accent); r.set(x - hw, y - 17 * d, x + hw, y + 17 * d); c.drawRoundRect(r, 17 * d, 17 * d, p); }
        text(c, t, x, y, 14, strong ? DARK : x > getWidth() / 2f ? 0xFF6F7772 : WHITE, medium);
    }

    private void fill(int color) { p.setStyle(Paint.Style.FILL); p.setColor(color); }
    private void stroke(int color, float width) { p.setStyle(Paint.Style.STROKE); p.setColor(color); p.setStrokeWidth(width * d); p.setStrokeCap(Paint.Cap.ROUND); }
    private void text(Canvas c, String t, float x, float y, float sp, int color, Typeface f) {
        fill(color); p.setTypeface(f); p.setTextSize(sp * d);
        c.drawText(t, x, y - (p.ascent() + p.descent()) / 2, p);
    }

    // ---- toques ----

    private static final int NONE = 0, RULER = 1, PHOTO = 2;
    private int zone;
    private float downX, downY, lastX, lastY, pinch, startZoom;
    private boolean moved, pinched;
    private int tick;

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = x; downY = lastY = y; moved = pinched = false;
                zone = saving ? NONE : Math.abs(y - rulerY()) < 28 * d ? RULER : y > topY() + 30 * d && y < ratioY() - 20 * d ? PHOTO : NONE;
                tick = Math.round(edit.v[tab] * 50);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (zone == PHOTO && tab == Edit.STRAIGHTEN && e.getPointerCount() == 2) { pinched = true; pinch = span(e); startZoom = edit.zoom; }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (pinched) {
                    if (e.getPointerCount() >= 2) { edit.zoom = Optics.clamp(startZoom * span(e) / Math.max(1, pinch), 1, 6); moved = true; changed(); }
                    return true;
                }
                if (!moved && Math.abs(x - downX) < 6 * d && Math.abs(y - downY) < 6 * d) return true;
                if (!moved) { moved = true; lastX = x; lastY = y; return true; }
                if (zone == RULER) {
                    drag = Optics.clamp((Float.isNaN(drag) ? edit.v[tab] : drag) - (x - lastX) / (7 * d * 50), -1, 1);
                    // O zero prende um bocadinho, para se voltar a ele sem esforço.
                    edit.v[tab] = Math.abs(drag) < 0.012f ? 0 : drag;
                    int t = Math.round(edit.v[tab] * 50);
                    if (t != tick) { tick = t; host.onTick(); }
                    changed();
                } else if (zone == PHOTO && tab == Edit.STRAIGHTEN) {
                    float[] a = edit.frame(photoW, photoH);
                    place(r);
                    float k = a[0] / r.width(), w = edit.turn % 180 != 0 ? photoH : photoW, h = edit.turn % 180 != 0 ? photoW : photoH;
                    double q = Math.toRadians(edit.v[0] * Edit.MAX_ANGLE), cs = Math.cos(q), sn = Math.abs(Math.sin(q));
                    double roomX = (w - (a[0] * cs + a[1] * sn)) / 2, roomY = (h - (a[0] * sn + a[1] * cs)) / 2;
                    if (roomX > 1) edit.x = Optics.clamp((float) (edit.x - (x - lastX) * k / roomX), -1, 1);
                    if (roomY > 1) edit.y = Optics.clamp((float) (edit.y - (y - lastY) * k / roomY), -1, 1);
                    changed();
                }
                lastX = x; lastY = y;
                return true;
            case MotionEvent.ACTION_UP:
                drag = Float.NaN;
                if (!moved && !pinched) tap(x, y);
                zone = NONE;
                return true;
            case MotionEvent.ACTION_CANCEL:
                drag = Float.NaN; zone = NONE;
                return true;
            default: return true;
        }
    }
    private float drag = Float.NaN;

    private void tap(float x, float y) {
        if (y < topY() + 28 * d) {
            if (x < getWidth() * 0.35f) host.onCancelEdit();
            else if (x > getWidth() * 0.55f && !edit.plain() && !saving) { saving = true; invalidate(); host.onSaveEdit(); }
            return;
        }
        if (saving) return;
        if (Math.abs(y - tabsY()) < 26 * d) { tab = Math.max(0, Math.min(Edit.NAMES.length - 1, (int) (x / getWidth() * Edit.NAMES.length))); host.onTick(); invalidate(); return; }
        if (Math.abs(y - ratioY()) < 22 * d) {
            if (tab == Edit.STRAIGHTEN) {
                int i = Math.max(0, Math.min(RATIOS.length, (int) (x / getWidth() * (RATIOS.length + 1))));
                if (i == RATIOS.length) edit.turn = (edit.turn + 90) % 360; else edit.ratio = RATIOS[i];
                edit.zoom = 1; edit.x = edit.y = 0;
            } else edit.v[tab] = 0;   // tocar no valor repõe
            host.onTick();
            changed();
        }
    }

    private static float span(MotionEvent e) { float x = e.getX(0) - e.getX(1), y = e.getY(0) - e.getY(1); return (float) Math.sqrt(x * x + y * y); }
}
