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
        void onMode(int mode);
        void onClip(int type);
        void onVideoMode(int[] m);
        void onSpeed(int times);
        void onTenBit();
        void onTapFocus(float u, float v);
        void onShutter();
        void onThumb();
        void onDiagnostics();
        void onSample();
        void onBurst(boolean start);
        void onMemory(int index);
        void onSaveMemory();
        void onEditMemory(int index);
        void onTick();
    }

    static final int T_TORCH = 0, T_PEAK = 1, T_LOUPE = 2, T_MEMORY = 3, T_MENU = 4, T_GRID = 5, T_LEVEL = 6,
            T_HISTOGRAM = 7, T_ZEBRA = 8, T_RAW = 9, T_TIMER = 10, T_UPDATE = 11, T_MODE = 12, T_MARK = 13, T_FLIP = 14, T_VIDEO = 15, T_PAUSE = 16, T_QUALITY = 17, T_STABILIZE = 18, T_SOUND = 19, T_SAMPLE = 20, T_NOW = 21, T_ASPECT = 22, T_LOCATION = 23, T_KEEP = 24;
    private static final String[] MENU = {"Grelha", "Nível", "Histograma", "Zebras", "RAW", "Temporizador", "Formato", "Localização", "Original", "Estabilizar", "Som", "Amostra RAW", "Autoatualizar", "Atualizar já"};
    private static final int[] ITEMS = {T_GRID, T_LEVEL, T_HISTOGRAM, T_ZEBRA, T_RAW, T_TIMER, T_ASPECT, T_LOCATION, T_KEEP, T_STABILIZE, T_SOUND, T_SAMPLE, T_UPDATE, T_NOW};
    static final int NONE = 0, SHEET_MENU = 1, SHEET_MEMORY = 2, SHEET_MODE = 3, SHEET_CLIP = 4;
    private static final float[] SPACING = {9, 11, 16, 24, 16, 92, 96};
    private static final int WHITE = 0xFFFFFFFF, DIM = 0xFF9AA09C, DARK = 0xFF101411;

    final Settings s;
    final Host host;
    int accent = 0xFFBFE8C8;

    /** Visor em píxeis. */
    final RectF view = new RectF();
    Bitmap thumb, peakBitmap;
    /** Painel aberto por cima do visor. */
    int sheet = NONE;
    /** Versão nova disponível, ou null. */
    String update;
    boolean autoUpdate;
    float[] histogram;
    /** Inclinação em graus (0 = direito) e, com o telemóvel deitado, desvio do plano. */
    float roll, flatX, flatY;
    boolean flat;
    /** Progresso da captura (à volta do obturador) e da junção (à volta da miniatura), -1 = nada. */
    float shotProgress = -1, joinProgress = -1;
    /** Fotos a juntar, contando as que estão à espera. */
    int jobs;
    /** Captura longa, que acaba com outro toque, e o que dizer entretanto. */
    boolean running;
    String status;
    /** Primeira foto de uma dupla exposição, já na posição do visor. */
    Bitmap ghost;
    int burst;
    /** Parado e com pouca luz: a Limpa vai usar exposições longas. */
    boolean tripod;
    /** Panorâmica em curso, e a tira do que já se varreu: stripK píxeis por radiano, com o início no meio. */
    Sweep sweep;
    Bitmap strip;
    float stripK;
    boolean recording, paused;
    long recordedMs;
    float audio;
    private static final int RED = 0xFFFF4B3E;
    /** Ecrã todo claro, a servir de flash nas selfies. */
    boolean screenFlash;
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
        if (s.video) { float side = (w - vh * 9 / 16) / 2; view.left = side; view.right = w - side; }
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

    void showToast(String text) { toast = text; toastUntil = now() + Math.max(1600, 55 * text.length()); invalidate(); }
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

        if (peakBitmap != null && (s.peaking || s.zebra) && blackout == 0) {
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
        if (ghost != null && !s.video) {
            float k = s.appCrop() * (s.loupe ? Settings.LOUPE : 1), hw = view.width() / 2 * k, hh = view.height() / 2 * k;
            c.save();
            c.clipRect(view);
            r.set(view.centerX() - hw, view.centerY() - hh, view.centerX() + hw, view.centerY() + hh);
            src.set(0, 0, ghost.getWidth(), ghost.getHeight());
            fill(0x80FFFFFF);
            c.drawBitmap(ghost, src, r, p);
            c.restore();
        }
        if (!s.video) drawFrame(c);
        if (s.grid) drawGrid(c);
        if (s.level) drawLevel(c);
        if (s.histogram && histogram != null) drawHistogram(c);
        if (flash > 0) {
            fill((int) (flash * 200) << 24);
            c.drawRect(view.left, view.top, view.right, view.bottom, p);
            flash = Math.max(0, flash - 0.1f); again = true;
        }

        fill(0xFF000000);
        c.drawRect(0, 0, w, view.top, p);
        c.drawRect(0, view.bottom, w, h, p);
        if (view.left > 0) { c.drawRect(0, view.top, view.left, view.bottom, p); c.drawRect(view.right, view.top, w, view.bottom, p); }
        c.drawPath(corners, p);

        long t = now();
        if (t < reticleUntil) { drawReticle(c); again = true; }
        drawBar(c);
        if (sweep != null) drawSweep(c); else drawChips(c);
        drawDial(c);
        drawTabs(c);
        drawShutterRow(c);

        if (sheet != NONE) drawSheet(c);
        if (recording) drawRecording(c);
        if (running && status != null) pill(c, status, view.centerX(), view.top + 34 * d, 14);
        if (burst > 0) pill(c, burst == 1 ? "1 foto" : burst + " fotos", view.centerX(), view.top + 34 * d, 14);
        if (countdown > 0) {
            p.setTextAlign(Paint.Align.CENTER);
            text(c, String.valueOf(countdown), view.centerX(), view.centerY(), 96, WHITE, medium, true);
        }
        if (message != null) {
            pill(c, message, view.centerX(), view.centerY(), 15);
        } else if (t < toastUntil && toast != null && !toast.isEmpty()) {
            // Com um painel aberto o aviso vai para baixo, e cresce para cima para não tapar as lentes.
            pill(c, toast, view.centerX(), sheet == NONE ? view.top + (recording || running && status != null ? 78 : 34) * d : view.bottom - (90 + 19 * (lines(toast, 14).size() - 1)) * d, 14);
            again = true;
        }
        if (screenFlash) { fill(0xFFFFF6EC); c.drawRect(0, 0, w, h, p); }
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

    /** Aviso com fundo. y = meio da primeira linha; o que não couber na largura do ecrã continua por baixo. */
    private void pill(Canvas c, String t, float x, float y, float sp) {
        java.util.List<String> all = lines(t, sp);
        float hw = 0, step = (sp + 5) * d;
        for (String l : all) hw = Math.max(hw, p.measureText(l) / 2 + 16 * d);
        fill(0xCC101411);
        r.set(x - hw, y - 18 * d, x + hw, y + 18 * d + (all.size() - 1) * step);
        c.drawRoundRect(r, 18 * d, 18 * d, p);
        p.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < all.size(); i++) text(c, all.get(i), x, y + i * step, sp, WHITE, medium, false);
    }

    /** O texto partido pelas palavras para caber no ecrã, com linhas de tamanho parecido. */
    java.util.List<String> lines(String t, float sp) {
        p.setTypeface(medium); p.setTextSize(sp * d);
        float most = getWidth() - 56 * d;
        java.util.List<String> best = wrap(t, most);
        for (float w = most * 0.95f; best.size() > 1 && w > most * 0.4f; w *= 0.95f) {
            java.util.List<String> k = wrap(t, w);
            if (k.size() > best.size()) break;
            best = k;
        }
        return best;
    }

    private java.util.List<String> wrap(String t, float w) {
        java.util.List<String> o = new java.util.ArrayList<String>();
        String line = "";
        for (String word : t.split(" ")) {
            String more = line.isEmpty() ? word : line + " " + word;
            if (!line.isEmpty() && p.measureText(more) > w) { o.add(line); line = word; } else line = more;
        }
        o.add(line);
        return o;
    }

    /** A parte do visor que fica na fotografia. */
    void frame(RectF o) {
        o.set(view);
        float k = s.video || s.mode == Settings.PANO ? 0 : s.ratio();
        if (k <= 0) return;
        float w = view.width(), h = view.height();
        if (h / w > k) { float cut = (h - w * k) / 2; o.top += cut; o.bottom -= cut; } else { float cut = (w - h / k) / 2; o.left += cut; o.right -= cut; }
    }

    private final RectF part = new RectF();

    private void drawFrame(Canvas c) {
        frame(part);
        if (part.width() >= view.width() - 1 && part.height() >= view.height() - 1) return;
        fill(0xB8000000);
        if (part.top > view.top) { c.drawRect(view.left, view.top, view.right, part.top, p); c.drawRect(view.left, part.bottom, view.right, view.bottom, p); }
        if (part.left > view.left) { c.drawRect(view.left, view.top, part.left, view.bottom, p); c.drawRect(part.right, view.top, view.right, view.bottom, p); }
    }

    private void drawGrid(Canvas c) {
        stroke(0x66FFFFFF, 0.8f);
        frame(part);
        for (int i = 1; i < 3; i++) {
            float x = part.left + part.width() * i / 3, y = part.top + part.height() * i / 3;
            c.drawLine(x, part.top, x, part.bottom, p);
            c.drawLine(part.left, y, part.right, y, p);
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
        boolean[] on = {s.light != Settings.LIGHT_OFF, s.peaking, s.loupe, sheet == SHEET_MEMORY, sheet == SHEET_MENU};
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
            if (i == T_MENU && update != null) { fill(0xFFFF5C39); c.drawCircle(x + 13 * d, barY - 11 * d, 4 * d, p); }
        }
    }

    private void drawSweep(Canvas c) {
        Sweep w = sweep;
        boolean x = w.way[0] != 0;
        float dir = (float) (x ? w.way[0] : w.way[1]), at = dir * (float) w.now, half = (float) w.along / 2;
        float a = dir * (float) w.from, b = dir * (float) w.to, lo = Math.min(at, Math.min(a, b)) - half, hi = Math.max(at, Math.max(a, b)) + half;
        float room = x ? view.width() - 28 * d : view.height() - 150 * d, k = Math.min(64 * d / (float) w.across, room / (hi - lo));
        float thick = (float) w.across * k / 2, cx = x ? view.centerX() : view.right - 46 * d, cy = x ? view.bottom - 52 * d : view.centerY(), zero = (x ? cx : cy) - (lo + hi) / 2 * k;
        boolean fast = w.fast(), astray = Math.abs(w.off) > 0.12 * w.across;
        fill(0x99101411);
        if (x) r.set(zero + lo * k - 4 * d, cy - thick - 4 * d, zero + hi * k + 4 * d, cy + thick + 4 * d); else r.set(cx - thick - 4 * d, zero + lo * k - 4 * d, cx + thick + 4 * d, zero + hi * k + 4 * d);
        c.drawRoundRect(r, 8 * d, 8 * d, p);
        if (strip != null) {
            float mid = (x ? strip.getWidth() : strip.getHeight()) / 2f;
            int s0 = Math.max(0, (int) (mid + lo * stripK)), s1 = Math.min(x ? strip.getWidth() : strip.getHeight(), (int) (mid + hi * stripK));
            float v0 = zero + (s0 - mid) / stripK * k, v1 = zero + (s1 - mid) / stripK * k;
            if (x) { src.set(s0, 0, s1, strip.getHeight()); r.set(v0, cy - thick, v1, cy + thick); } else { src.set(0, s0, strip.getWidth(), s1); r.set(cx - thick, v0, cx + thick, v1); }
            p.setColor(WHITE);
            c.drawBitmap(strip, src, r, p);
        }
        // A linha a seguir e a moldura de onde se está.
        stroke(0x99FFFFFF, 1.2f);
        if (x) c.drawLine(zero + lo * k, cy, zero + hi * k, cy, p); else c.drawLine(cx, zero + lo * k, cx, zero + hi * k, p);
        float off = Optics.clamp((float) ((x ? w.cross[1] : w.cross[0]) * w.off) * k, -thick, thick);
        stroke(fast || astray ? 0xFFFF9F45 : accent, 2.6f);
        if (x) r.set(zero + (at - half) * k, cy - thick + off, zero + (at + half) * k, cy + thick + off); else r.set(cx - thick + off, zero + (at - half) * k, cx + thick + off, zero + (at + half) * k);
        c.drawRoundRect(r, 5 * d, 5 * d, p);
        String t = fast ? "Mais devagar" : astray ? "Volta à linha" : !w.decided ? "Roda devagar para um dos lados" : Math.round(Math.toDegrees(w.to - w.from + w.along)) + "°";
        pill(c, t, view.centerX(), view.top + 34 * d, 15);
    }

    private void drawRecording(Canvas c) {
        long t = recordedMs / 1000;
        String l = (t >= 3600 ? t / 3600 + ":" + (t / 60 % 60 < 10 ? "0" : "") : "") + t / 60 % 60 + ":" + (t % 60 < 10 ? "0" : "") + t % 60;
        float x = view.centerX(), y = view.top + 34 * d, hw = 50 * d;
        fill(paused ? 0xCC101411 : RED);
        r.set(x - hw, y - 17 * d, x + hw, y + 17 * d);
        c.drawRoundRect(r, 17 * d, 17 * d, p);
        p.setTextAlign(Paint.Align.CENTER);
        text(c, l, x, y - (audio >= 0 ? 2 * d : 0), 16, WHITE, medium, false);
        if (s.clip == Settings.LAPSE) pill(c, "dá " + Optics.comma(recordedMs / 1000f / s.speed, 1) + " s de vídeo", x, y + 42 * d, 13);
        if (audio >= 0) {
            fill(0x59FFFFFF);
            r.set(x - 32 * d, y + 9 * d, x + 32 * d, y + 11.5f * d);
            c.drawRoundRect(r, 1.2f * d, 1.2f * d, p);
            fill(WHITE);
            r.right = r.left + 64 * d * Optics.clamp(audio, 0, 1);
            c.drawRoundRect(r, 1.2f * d, 1.2f * d, p);
        }
    }

    // ---- painéis ----

    private int tiles() {
        if (sheet == SHEET_MODE) return Settings.ORDER.length;
        if (sheet == SHEET_CLIP) return clips().size();
        return sheet == SHEET_MENU ? MENU.length : s.memories.size() + (s.memories.size() < Settings.MAX_MEMORIES ? 1 : 0);
    }

    /** Um botão do painel do vídeo. */
    private static final class Clip { String label, sub; boolean on; int type = -1, speed; int[] mode; boolean ten; }

    private java.util.List<Clip> clips() {
        java.util.List<Clip> all = new java.util.ArrayList<Clip>();
        for (int i = 0; i < 3; i++) {
            if (i == Settings.SLOW && !s.canSlow()) continue;
            Clip k = new Clip();
            k.type = i; k.on = s.clip == i;
            k.label = i == 0 ? "Normal" : i == 1 ? "Lenta" : "Time-lapse";
            k.sub = i == 0 ? "com som" : i == 1 ? "câmara lenta" : "acelerado";
            all.add(k);
        }
        while (all.size() % 3 != 0) all.add(new Clip());
        int[] now = s.videoMode();
        if (s.clip == Settings.LAPSE) for (int v : Settings.SPEEDS) {
            Clip k = new Clip();
            k.speed = v; k.on = s.speed == v; k.label = v + "×";
            k.sub = v < 60 ? v + " s num segundo" : v / 60 + " min num segundo";
            all.add(k);
        }
        int seen = 0;
        if (s.lens != null) for (int[] m : s.clip == Settings.SLOW ? s.lens.fastModes : s.lens.videoModes) {
            if (s.clip == Settings.LAPSE && (m[2] != 30 || seen == m[1])) continue;
            seen = m[1];
            Clip k = new Clip();
            k.mode = m; k.on = now != null && now[1] == m[1] && now[2] == m[2];
            k.label = s.clip == Settings.LAPSE ? (m[1] >= 2160 ? "4K" : m[1] + "p") : Settings.videoLabel(m);
            k.sub = s.clip == Settings.SLOW ? m[2] / 30 + "× mais lento" : s.clip == Settings.LAPSE ? "tamanho" : m[2] == 24 ? "cinema" : m[2] == 60 ? "fluido" : "normal";
            all.add(k);
        }
        if (s.clip == Settings.NORMAL && s.lens != null && s.lens.tenBit) { Clip k = new Clip(); k.ten = true; k.on = s.tenBit; k.label = "10 bits"; k.sub = "HDR (HLG)"; all.add(k); }
        return all;
    }

    private void tile(int i, RectF o) {
        float w = (getWidth() - 56 * d) / 3, h = (sheet == SHEET_CLIP ? 62 : 74) * d, x = 20 * d + (i % 3) * (w + 8 * d), y = view.top + 18 * d + (i / 3) * (h + 8 * d);
        o.set(x, y, x + w, y + h);
    }

    private void drawSheet(Canvas c) {
        int n = tiles();
        tile(n - 1, r);
        r.set(12 * d, view.top + 10 * d, getWidth() - 12 * d, r.bottom + 8 * d);
        fill(0xF2161B18);
        c.drawRoundRect(r, 24 * d, 24 * d, p);
        p.setTextAlign(Paint.Align.CENTER);
        boolean[] on = {s.grid, s.level, s.histogram, s.zebra, s.raw, s.timer > 0, s.aspect > 0, s.location, s.keepPlain, s.stabilize, s.sound, false, autoUpdate, update != null};
        java.util.List<Clip> clips = sheet == SHEET_CLIP ? clips() : null;
        for (int i = 0; i < n; i++) {
            tile(i, r);
            float x = r.centerX(), y = r.centerY(), w = r.width() - 12 * d;
            if (clips != null) {
                Clip k = clips.get(i);
                if (k.label == null) continue;
                fill(k.on ? accent : 0xFF2A302C);
                c.drawRoundRect(r, 18 * d, 18 * d, p);
                text(c, k.label, x, y - 9 * d, 15, k.on ? DARK : WHITE, medium, false);
                text(c, fit(k.sub, 11, w), x, y + 12 * d, 11, k.on ? 0xFF3A423D : 0xFFB4BBB6, regular, false);
            } else if (sheet == SHEET_MODE) {
                int m = Settings.ORDER[i];
                boolean here = m == s.mode, can = s.modeProblem(m) == null;
                fill(here ? accent : 0xFF2A302C);
                c.drawRoundRect(r, 18 * d, 18 * d, p);
                int col = here ? DARK : can ? WHITE : 0xFF6F7772;
                modeIcon(c, m, x, y - 11 * d, col);
                p.setTextAlign(Paint.Align.CENTER);
                text(c, Settings.MODES[m], x, y + 20 * d, 12.5f, col, medium, false);
            } else if (sheet == SHEET_MENU) {
                fill(on[i] ? accent : 0xFF2A302C);
                c.drawRoundRect(r, 18 * d, 18 * d, p);
                int col = on[i] ? DARK : WHITE;
                icon(c, menuItem(i), x, y - 11 * d, col);
                p.setTextAlign(Paint.Align.CENTER);
                String l = ITEMS[i] == T_TIMER && s.timer > 0 ? "Tempo " + s.timer + " s" : ITEMS[i] == T_ASPECT ? "Formato " + Settings.ASPECTS[s.aspect] : ITEMS[i] == T_NOW && update != null ? "Instalar " + update : MENU[i];
                text(c, l, x, y + 20 * d, 12.5f, col, medium, false);
            } else if (i < s.memories.size()) {
                fill(0xFF2A302C);
                c.drawRoundRect(r, 18 * d, 18 * d, p);
                text(c, fit(s.memories.get(i)[0], 15, w), x, y - 10 * d, 15, WHITE, medium, false);
                text(c, fit(Settings.summary(s.memories.get(i)[1]), 11, w), x, y + 13 * d, 11, 0xFFB4BBB6, regular, false);
            } else {
                stroke(0xFF5B625D, 1.4f);
                c.drawRoundRect(r, 18 * d, 18 * d, p);
                c.drawLine(x - 7 * d, y - 11 * d, x + 7 * d, y - 11 * d, p);
                c.drawLine(x, y - 18 * d, x, y - 4 * d, p);
                text(c, "Guardar atual", x, y + 17 * d, 12.5f, WHITE, medium, false);
            }
        }
    }

    private static int menuItem(int i) { return ITEMS[i]; }

    private String fit(String t, float sp, float w) {
        p.setTypeface(medium); p.setTextSize(sp * d);
        if (p.measureText(t) <= w) return t;
        while (t.length() > 1 && p.measureText(t + "…") > w) t = t.substring(0, t.length() - 1);
        return t.trim() + "…";
    }

    private int tileAt(float x, float y) {
        for (int i = 0; i < tiles(); i++) { tile(i, r); if (x >= r.left && x <= r.right && y >= r.top && y <= r.bottom) return i; }
        return -1;
    }

    // ---- ajudas no visor ----

    private void drawLevel(Canvas c) {
        float x = view.centerX(), y = view.centerY();
        if (flat) {
            boolean ok = flatX * flatX + flatY * flatY < 0.0004f;
            stroke(ok ? accent : 0xB3FFFFFF, 1.8f);
            c.drawCircle(x, y, 16 * d, p);
            c.drawCircle(x + Optics.clamp(flatX * 260, -90, 90) * d, y - Optics.clamp(flatY * 260, -90, 90) * d, 11 * d, p);
            return;
        }
        float near = Math.round(roll / 90) * 90;
        boolean ok = Math.abs(roll - near) < 0.8f;
        c.save();
        c.rotate(near, x, y);
        stroke(ok ? accent : 0x99FFFFFF, 1.8f);
        c.drawLine(x - 92 * d, y, x - 70 * d, y, p);
        c.drawLine(x + 70 * d, y, x + 92 * d, y, p);
        c.restore();
        c.save();
        c.rotate(ok ? near : roll, x, y);
        stroke(ok ? accent : WHITE, 1.8f);
        c.drawLine(x - 62 * d, y, x + 62 * d, y, p);
        c.restore();
    }

    private void drawHistogram(Canvas c) {
        float w = 116 * d, h = 52 * d, x = view.right - w - 14 * d, y = view.top + 14 * d;
        fill(0x99101411);
        r.set(x, y, x + w, y + h);
        c.drawRoundRect(r, 12 * d, 12 * d, p);
        int n = histogram.length;
        float bw = (w - 16 * d) / n, base = y + h - 7 * d, top = h - 14 * d;
        for (int i = 0; i < n; i++) {
            boolean edge = (i == 0 || i == n - 1) && histogram[i] > 0.25f;
            fill(edge ? 0xFFFF5C39 : 0xE6FFFFFF);
            c.drawRect(x + 8 * d + i * bw, base - Math.max(0.6f * d, histogram[i] * top), x + 8 * d + (i + 0.82f) * bw, base, p);
        }
    }

    private void icon(Canvas c, int which, float x, float y, int color) {
        float u = d;
        stroke(color, 1.8f);
        switch (which) {
            case T_TORCH:
                if (s.light == Settings.LIGHT_TORCH) {
                    c.drawCircle(x, y, 4 * u, p);
                    for (int i = 0; i < 8; i++) {
                        float cs = (float) Math.cos(i * Math.PI / 4), sn = (float) Math.sin(i * Math.PI / 4);
                        c.drawLine(x + cs * 7.2f * u, y + sn * 7.2f * u, x + cs * 10 * u, y + sn * 10 * u, p);
                    }
                    break;
                }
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
                text(c, "RAW", x, y, 14, color, medium, false);
                break;
            case T_MEMORY:
                tmp.reset();
                tmp.moveTo(x - 6.5f * u, y - 9 * u); tmp.lineTo(x + 6.5f * u, y - 9 * u); tmp.lineTo(x + 6.5f * u, y + 9 * u);
                tmp.lineTo(x, y + 4 * u); tmp.lineTo(x - 6.5f * u, y + 9 * u); tmp.close();
                c.drawPath(tmp, p);
                break;
            case T_MENU:
                for (int i = -1; i <= 1; i++) {
                    float k = i == 0 ? 4 * u : -4 * u;
                    c.drawLine(x - 9 * u, y + i * 6.5f * u, x + 9 * u, y + i * 6.5f * u, p);
                    c.drawCircle(x + k, y + i * 6.5f * u, 1.6f * u, p);
                }
                break;
            case T_LEVEL:
                c.drawLine(x - 11 * u, y, x - 6 * u, y, p);
                c.drawLine(x + 6 * u, y, x + 11 * u, y, p);
                c.drawCircle(x, y, 5.5f * u, p);
                break;
            case T_HISTOGRAM: {
                float[] b = {4, 9, 15, 11, 6};
                stroke(color, 2.6f);
                for (int i = 0; i < 5; i++) c.drawLine(x + (i - 2) * 4.4f * u, y + 8 * u, x + (i - 2) * 4.4f * u, y + (8 - b[i]) * u, p);
                break;
            }
            case T_ZEBRA:
                for (int i = -1; i <= 1; i++) c.drawLine(x + (i * 6 - 4) * u, y + 8 * u, x + (i * 6 + 4) * u, y - 8 * u, p);
                break;
            case T_FLIP:
                for (int i = 0; i < 2; i++) {
                    c.save();
                    c.rotate(180 * i, x, y);
                    r.set(x - 8.5f * u, y - 8.5f * u, x + 8.5f * u, y + 8.5f * u);
                    c.drawArc(r, 195, 130, false, p);
                    float ex = x + 8.5f * u * 0.819f, ey = y - 8.5f * u * 0.574f;
                    c.drawLine(ex, ey, ex + 0.6f * u, ey - 5 * u, p);
                    c.drawLine(ex, ey, ex - 4.8f * u, ey - 0.6f * u, p);
                    c.restore();
                }
                break;
            case T_VIDEO:
                if (s.video) {   // volta às fotos
                    r.set(x - 9.5f * u, y - 5.5f * u, x + 9.5f * u, y + 7.5f * u);
                    c.drawRoundRect(r, 3 * u, 3 * u, p);
                    c.drawCircle(x, y + 1 * u, 3.4f * u, p);
                    c.drawLine(x - 3 * u, y - 8.3f * u, x + 3 * u, y - 8.3f * u, p);
                } else {
                    r.set(x - 10 * u, y - 6 * u, x + 4 * u, y + 6 * u);
                    c.drawRoundRect(r, 3 * u, 3 * u, p);
                    tmp.reset();
                    tmp.moveTo(x + 4 * u, y - 1.2f * u); tmp.lineTo(x + 10 * u, y - 5 * u); tmp.lineTo(x + 10 * u, y + 5 * u); tmp.lineTo(x + 4 * u, y + 1.2f * u);
                    c.drawPath(tmp, p);
                }
                break;
            case T_PAUSE:
                fill(color);
                if (paused) c.drawCircle(x, y, 7 * u, p);
                else for (int i = -1; i <= 1; i += 2) c.drawRect(x + (i * 4 - 1.8f) * u, y - 7 * u, x + (i * 4 + 1.8f) * u, y + 7 * u, p);
                break;
            case T_STABILIZE:
                r.set(x - 5 * u, y - 7.5f * u, x + 5 * u, y + 7.5f * u);
                c.drawRoundRect(r, 2.5f * u, 2.5f * u, p);
                for (int i = -1; i <= 1; i += 2) c.drawLine(x + i * 9 * u, y - 4 * u, x + i * 9 * u, y + 4 * u, p);
                break;
            case T_SOUND:
                r.set(x - 3.2f * u, y - 9 * u, x + 3.2f * u, y + 2 * u);
                c.drawRoundRect(r, 3.2f * u, 3.2f * u, p);
                r.set(x - 6.8f * u, y - 8 * u, x + 6.8f * u, y + 5.6f * u);
                c.drawArc(r, 10, 160, false, p);
                c.drawLine(x, y + 5.6f * u, x, y + 9 * u, p);
                break;
            case T_SAMPLE:   // ficheiro a sair da caixa
                c.drawLine(x, y + 3 * u, x, y - 9 * u, p);
                c.drawLine(x - 4.5f * u, y - 4.5f * u, x, y - 9 * u, p);
                c.drawLine(x + 4.5f * u, y - 4.5f * u, x, y - 9 * u, p);
                c.drawLine(x - 9 * u, y + 1 * u, x - 9 * u, y + 8 * u, p);
                c.drawLine(x - 9 * u, y + 8 * u, x + 9 * u, y + 8 * u, p);
                c.drawLine(x + 9 * u, y + 8 * u, x + 9 * u, y + 1 * u, p);
                break;
            case T_NOW:
                r.set(x - 8 * u, y - 8 * u, x + 8 * u, y + 8 * u);
                c.drawArc(r, -60, 290, false, p);
                c.drawLine(x + 4 * u, y - 7 * u, x + 4.6f * u, y - 11.6f * u, p);
                c.drawLine(x + 4 * u, y - 7 * u, x + 8.6f * u, y - 6.2f * u, p);
                break;
            case T_UPDATE:
                c.drawLine(x, y - 9 * u, x, y + 4 * u, p);
                c.drawLine(x - 5 * u, y - 1 * u, x, y + 4 * u, p);
                c.drawLine(x + 5 * u, y - 1 * u, x, y + 4 * u, p);
                c.drawLine(x - 8 * u, y + 9 * u, x + 8 * u, y + 9 * u, p);
                break;
            case T_MODE: modeIcon(c, s.mode, x, y, color); break;
            case T_ASPECT: {
                float k = s.ratio() == 0 ? 4 / 3f : s.ratio(), a = k > 1.5f ? 9.5f : 8, b = a / k;
                r.set(x - a * u, y - b * u, x + a * u, y + b * u);
                c.drawRoundRect(r, 2 * u, 2 * u, p);
                break;
            }
            case T_KEEP:
                r.set(x - 9 * u, y - 7 * u, x + 4 * u, y + 7 * u);
                c.drawRoundRect(r, 2.5f * u, 2.5f * u, p);
                c.drawLine(x + 8 * u, y - 5 * u, x + 8 * u, y + 5 * u, p);
                c.drawLine(x - 5.5f * u, y + 0.5f * u, x - 3.2f * u, y + 2.8f * u, p);
                c.drawLine(x - 3.2f * u, y + 2.8f * u, x + 0.8f * u, y - 2.6f * u, p);
                break;
            case T_LOCATION:
                tmp.reset();
                tmp.moveTo(x, y + 9.5f * u); tmp.lineTo(x - 5.6f * u, y + 0.6f * u);
                tmp.moveTo(x, y + 9.5f * u); tmp.lineTo(x + 5.6f * u, y + 0.6f * u);
                c.drawPath(tmp, p);
                r.set(x - 6.6f * u, y - 9.6f * u, x + 6.6f * u, y + 3.6f * u);
                c.drawArc(r, 148, 244, false, p);
                c.drawCircle(x, y - 3 * u, 2.2f * u, p);
                break;
            default:
                c.drawCircle(x, y + 1 * u, 9 * u, p);
                c.drawLine(x, y + 1 * u, x, y - 4 * u, p);
                c.drawLine(x - 3 * u, y - 11.5f * u, x + 3 * u, y - 11.5f * u, p);
        }
    }

    private void modeIcon(Canvas c, int mode, float x, float y, int color) {
        float u = d;
        stroke(color, 1.8f);
        switch (mode) {
            case Settings.PHOTO:
                r.set(x - 9 * u, y - 7 * u, x + 9 * u, y + 7 * u);
                c.drawRoundRect(r, 3 * u, 3 * u, p);
                break;
            case Settings.CLEAN:
                r.set(x - 9 * u, y - 4 * u, x + 4 * u, y + 7 * u);
                c.drawRoundRect(r, 2.5f * u, 2.5f * u, p);
                c.drawLine(x - 4 * u, y - 7.5f * u, x + 6 * u, y - 7.5f * u, p);
                c.drawLine(x + 7.8f * u, y - 5.5f * u, x + 7.8f * u, y + 3 * u, p);
                break;
            case Settings.PANO:
                tmp.reset();
                for (int i = 0; i <= 10; i++) { float t = i / 5f - 1, q = (1 - t * t) * 2.6f; if (i == 0) tmp.moveTo(x - 10.5f * u, y - 6.5f * u); else tmp.lineTo(x + t * 10.5f * u, y + (q - 6.5f) * u); }
                for (int i = 10; i >= 0; i--) { float t = i / 5f - 1, q = (1 - t * t) * 2.6f; tmp.lineTo(x + t * 10.5f * u, y + (6.5f - q) * u); }
                tmp.close();
                c.drawPath(tmp, p);
                break;
            case Settings.TRAIL:   // água a correr
                for (int j = -1; j <= 1; j++) {
                    tmp.reset();
                    for (int i = 0; i <= 16; i++) { float t = i / 8f - 1, q = (float) Math.sin(t * Math.PI * 1.5 + j * 0.5) * 2.2f; if (i == 0) tmp.moveTo(x - 10 * u, y + (j * 5.5f + q) * u); else tmp.lineTo(x + t * 10 * u, y + (j * 5.5f + q) * u); }
                    c.drawPath(tmp, p);
                }
                break;
            case Settings.STARS:
                star(c, x - 2.5f * u, y + 1.5f * u, 8 * u);
                star(c, x + 7.5f * u, y - 6.5f * u, 3.6f * u);
                break;
            case Settings.DOUBLE:
                c.drawCircle(x - 3.6f * u, y, 6.4f * u, p);
                c.drawCircle(x + 3.6f * u, y, 6.4f * u, p);
                break;
            case Settings.PORTRAIT:
                c.drawCircle(x, y - 4 * u, 4.4f * u, p);
                r.set(x - 8.5f * u, y + 3 * u, x + 8.5f * u, y + 20 * u);
                c.drawArc(r, 190, 160, false, p);
                break;
            default:
                for (int i = -1; i <= 1; i++) {
                    tmp.reset();
                    tmp.moveTo(x - 9 * u, y + i * 4.5f * u); tmp.lineTo(x, y + (i * 4.5f - 4.5f) * u);
                    tmp.lineTo(x + 9 * u, y + i * 4.5f * u); tmp.lineTo(x, y + (i * 4.5f + 4.5f) * u); tmp.close();
                    c.drawPath(tmp, p);
                }
        }
    }

    private void star(Canvas c, float x, float y, float s) {
        tmp.reset();
        for (int i = 0; i < 8; i++) { double a = i * Math.PI / 4 - Math.PI / 2, k = i % 2 == 0 ? s : s * 0.36; float px = x + (float) (Math.cos(a) * k), py = y + (float) (Math.sin(a) * k); if (i == 0) tmp.moveTo(px, py); else tmp.lineTo(px, py); }
        tmp.close();
        c.drawPath(tmp, p);
    }

    /** Ícone para os atalhos do ecrã inicial: which = um T_, ou -1 - modo. */
    Bitmap shortcut(int which) {
        int n = 192;
        Bitmap b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        fill(0xFF1C211E);
        c.drawRect(0, 0, n, n, p);
        c.save();
        float k = n / (64 * d);
        c.scale(k, k);
        if (which == T_MEMORY) flower(c, 32 * d, 32 * d, accent, 0xFF1C211E); else if (which < 0) modeIcon(c, -1 - which, 32 * d, 32 * d, accent); else icon(c, which, 32 * d, 32 * d, accent);
        c.restore();
        return b;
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
            boolean reset = tab == Settings.ZOOM || tab == Settings.EV || tab == Settings.FX;
            String label = reset ? "Repor" : "Auto";
            if (!reset || !auto) {
                if (auto) fill(accent); else stroke(0xFF5B625D, 1.2f);
                c.drawRoundRect(r, 15 * d, 15 * d, p);
                text(c, label, r.centerX(), r.centerY(), 13, auto ? DARK : WHITE, medium, false);
            }
        }
        boolean marks = markVisible();
        if (marks) {
            r.set(w - 120 * d, valueY - 15 * d, w - 16 * d, valueY + 15 * d);
            stroke(0xFF5B625D, 1.2f);
            c.drawRoundRect(r, 15 * d, 15 * d, p);
            text(c, s.stackA < 0 ? "Marcar início" : s.stackB < 0 ? "Marcar fim" : "Limpar", r.centerX(), r.centerY(), 13, WHITE, medium, false);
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
        if (marks && s.stackA >= 0) {
            float a = cx + (s.stackA * steps - pos) * gap, b = s.stackB >= 0 ? cx + (s.stackB * steps - pos) * gap : cx;
            stroke(accent, 3);
            c.drawLine(Optics.clamp(Math.min(a, b), 0, w), rulerY - 6 * d, Optics.clamp(Math.max(a, b), 0, w), rulerY - 6 * d, p);
        }
        stroke(accent, 3);
        c.drawLine(cx, rulerY - 5 * d, cx, rulerY + 15 * d, p);
    }

    private boolean markVisible() {
        return !s.video && s.mode == Settings.STACK && s.tab == Settings.FOCUS && s.lens != null && s.lens.minFocus > 0;
    }

    private float tabX(int i) { return 12 * d + (getWidth() - 24 * d) * (i + 0.5f) / Settings.TABS.length; }

    private void drawTabs(Canvas c) {
        p.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < Settings.TABS.length; i++) {
            float x = tabX(i);
            boolean on = i == s.tab;
            if (on) {
                fill(0xFF2A302C);
                r.set(x - 27 * d, tabsY - 16 * d, x + 27 * d, tabsY + 16 * d);
                c.drawRoundRect(r, 16 * d, 16 * d, p);
            }
            text(c, Settings.TABS[i], x, tabsY, 14, on ? WHITE : DIM, medium, false);
            if (!s.auto(i) && i != Settings.ZOOM && (s.enabled(i))) { fill(accent); c.drawCircle(x, tabsY + 21 * d, 2.2f * d, p); }
        }
    }

    private float thumbX() { return getWidth() * 0.12f; }
    private float modeX() { return getWidth() * 0.29f; }
    private float flipX() { return getWidth() * 0.88f; }
    private float videoX() { return getWidth() * 0.71f; }

    private void drawShutterRow(Canvas c) {
        float cx = getWidth() / 2f, y = shutterY;
        stroke(WHITE, 3.5f);
        c.drawCircle(cx, y, 36 * d, p);
        fill(busy ? 0xFF8A908C : s.video ? RED : WHITE);
        if (recording || sweep != null || running) {
            if (!recording) fill(accent);
            r.set(cx - 14 * d, y - 14 * d, cx + 14 * d, y + 14 * d);
            c.drawRoundRect(r, 6 * d, 6 * d, p);
        } else c.drawCircle(cx, y, (pressed == Z_SHUTTER ? 26 : 29.5f) * d, p);
        if (s.timer > 0 && !recording && sweep == null && !running) { p.setTextAlign(Paint.Align.CENTER); text(c, s.timer + " s", cx, y, 15, s.video ? WHITE : DARK, medium, true); }
        if (shotProgress >= 0) {
            stroke(accent, 5);
            r.set(cx - 36 * d, y - 36 * d, cx + 36 * d, y + 36 * d);
            c.drawArc(r, -90, 360 * shotProgress, false, p);
        }

        if (sweep != null || running) return;
        float tx = thumbX(), rad = 23 * d;
        if (recording) {
            fill(0xFF1C211E);
            c.drawCircle(modeX(), y, rad, p);
            icon(c, T_PAUSE, modeX(), y, paused ? RED : WHITE);
            return;
        }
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

        if (joinProgress >= 0) {
            stroke(accent, 3);
            r.set(tx - rad - 4 * d, y - rad - 4 * d, tx + rad + 4 * d, y + rad + 4 * d);
            c.drawArc(r, -90, 360 * joinProgress, false, p);
            if (jobs > 1) {
                fill(accent);
                c.drawCircle(tx + 18 * d, y - 18 * d, 9.5f * d, p);
                p.setTextAlign(Paint.Align.CENTER);
                text(c, String.valueOf(jobs), tx + 18 * d, y - 18 * d, 12, DARK, medium, true);
            }
        }

        fill(0xFF1C211E);
        c.drawCircle(videoX(), y, rad, p);
        c.save(); c.rotate(angle, videoX(), y); icon(c, T_VIDEO, videoX(), y, WHITE); c.restore();
        if (s.hasFront()) {
            float fx = flipX();
            fill(0xFF1C211E);
            c.drawCircle(fx, y, rad, p);
            c.save(); c.rotate(angle, fx, y); icon(c, T_FLIP, fx, y, WHITE); c.restore();
        }
        p.setTextAlign(Paint.Align.CENTER);

        float rx = modeX();
        if (s.video) {
            String[] m = s.videoButton();
            if (m == null) return;
            boolean special = s.clip != Settings.NORMAL || sheet == SHEET_CLIP;
            fill(special ? accent : 0xFF1C211E);
            c.drawCircle(rx, y, rad, p);
            c.save(); c.rotate(angle, rx, y);
            text(c, m[0], rx, y - 6 * d, 13, special ? DARK : WHITE, medium, false);
            text(c, m[1], rx, y + 8 * d, 10.5f, special ? 0xFF3A423D : 0xFFB4BBB6, medium, false);
            c.restore();
            return;
        }
        fill(s.mode != Settings.PHOTO ? accent : 0xFF1C211E);
        c.drawCircle(rx, y - 7 * d, rad, p);
        c.save(); c.rotate(angle, rx, y - 7 * d); icon(c, T_MODE, rx, y - 7 * d, s.mode != Settings.PHOTO ? DARK : WHITE); c.restore();
        p.setTextAlign(Paint.Align.CENTER);
        text(c, s.mode == Settings.CLEAN && tripod ? "Tripé" : Settings.MODES[s.mode], rx, y + 27 * d, 12, s.mode != Settings.PHOTO ? accent : 0xFFB4BBB6, medium, false);
    }

    // ---- toques ----

    private static final int Z_NONE = 0, Z_DIAL = 1, Z_VIEW = 2, Z_SHUTTER = 3, Z_OTHER = 4, Z_SHEET = 5;
    private boolean bursting, onMode;
    private int held;
    private int pressed;
    private float downX, downY, lastX, pinch, dragPos;
    private boolean moved, pinched;
    private int lastTick;
    private final Runnable longPress = new Runnable() {
        @Override public void run() {
            if (moved) return;
            if (pressed == Z_SHUTTER) { bursting = true; host.onBurst(true); }
            else if (pressed == Z_SHEET) { pressed = Z_NONE; host.onEditMemory(held); }
            else if (pressed == Z_OTHER) { pressed = Z_NONE; if (onMode) host.onSample(); else host.onDiagnostics(); }
        }
    };

    private boolean near(float x, float y, float cx, float cy, float rad) {
        return Math.abs(x - cx) < rad * d && Math.abs(y - cy) < rad * d;
    }

    private int zone(float x, float y) {
        if (near(x, y, getWidth() / 2f, shutterY, 44)) return Z_SHUTTER;
        if (near(x, y, getWidth() / 2f, barY, 9999) && Math.abs(y - barY) < 25 * d) return Z_OTHER;
        if (sheet != NONE && y > view.top && y < view.bottom) return Z_SHEET;
        if (chipAt(x, y) >= 0) return Z_OTHER;
        if (y > view.top && y < view.bottom) return Z_VIEW;
        if (y > valueY - 24 * d && y < tabsY - 18 * d && !autoHit(x, y) && !markHit(x, y)) return Z_DIAL;
        return Z_OTHER;
    }

    private boolean autoHit(float x, float y) { return x < 88 * d && Math.abs(y - valueY) < 22 * d; }

    private boolean markHit(float x, float y) { return markVisible() && x > getWidth() - 126 * d && Math.abs(y - valueY) < 22 * d; }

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
                if ((sweep != null || running) && pressed != Z_SHUTTER) { pressed = Z_NONE; return true; }
                if (pressed == Z_DIAL && s.lens != null) { dragPos = s.pos(s.tab); lastTick = tick(); }
                bursting = false;
                if (pressed == Z_SHUTTER && !s.video && s.mode == Settings.PHOTO && countdown == 0) postDelayed(longPress, 380);
                else if (pressed == Z_SHEET && sheet == SHEET_MEMORY) { held = tileAt(x, y); if (held >= 0 && held < s.memories.size()) postDelayed(longPress, 600); }
                onMode = pressed == Z_OTHER && !s.video && s.mode == Settings.CLEAN && near(x, y, modeX(), shutterY, 34);
                if (onMode || pressed == Z_OTHER && chipAt(x, y) >= 0) postDelayed(longPress, 900);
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
                removeCallbacks(longPress); pressed = Z_NONE;
                if (bursting) { bursting = false; host.onBurst(false); }
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                removeCallbacks(longPress);
                int z = pressed;
                pressed = Z_NONE;
                if (bursting) { bursting = false; host.onBurst(false); }
                else if (!moved && !pinched && z != Z_NONE) tap(z, x, y);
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
        if (z == Z_SHEET) {
            int i = tileAt(x, y);
            if (i < 0) sheet = NONE;
            else if (sheet == SHEET_MENU) host.onToggle(menuItem(i));
            else if (sheet == SHEET_MODE) { sheet = NONE; host.onMode(Settings.ORDER[i]); }
            else if (sheet == SHEET_CLIP) {
                Clip k = clips().get(i);
                if (k.type >= 0) host.onClip(k.type); else if (k.mode != null) host.onVideoMode(k.mode); else if (k.speed > 0) host.onSpeed(k.speed); else if (k.ten) host.onTenBit();
            }
            else if (i < s.memories.size()) { sheet = NONE; host.onMemory(i); }
            else { sheet = NONE; host.onSaveMemory(); }
            return;
        }
        if (z == Z_VIEW) {
            frame(part);
            if (x < part.left || x > part.right || y < part.top || y > part.bottom) return;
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
        if (Math.abs(y - barY) < 25 * d) {
            int i = Math.max(0, Math.min(4, (int) (x / (getWidth() / 5f))));
            int open = i == T_MENU ? SHEET_MENU : i == T_MEMORY ? SHEET_MEMORY : NONE;
            if (open == NONE) host.onToggle(i); else { sheet = sheet == open ? NONE : open; host.onTick(); }
            return;
        }
        if (markHit(x, y)) { s.markStack(); host.onToggle(T_MARK); return; }
        if (autoHit(x, y)) { s.toggleAuto(s.tab); host.onTick(); host.onSettings(); return; }
        if (Math.abs(y - tabsY) < 20 * d) {
            int i = (int) ((x - 12 * d) / ((getWidth() - 24 * d) / Settings.TABS.length));
            s.tab = Math.max(0, Math.min(Settings.TABS.length - 1, i));
            host.onTick();
            return;
        }
        if (recording) { if (near(x, y, modeX(), shutterY, 36)) host.onToggle(T_PAUSE); return; }
        if (near(x, y, videoX(), shutterY, 30)) host.onToggle(T_VIDEO);
        else if (s.hasFront() && near(x, y, flipX(), shutterY, 32)) host.onToggle(T_FLIP);
        else if (near(x, y, thumbX(), shutterY, 29)) host.onThumb();
        else if (near(x, y, modeX(), shutterY, 34)) { int open = s.video ? SHEET_CLIP : SHEET_MODE; sheet = sheet == open ? NONE : open; host.onTick(); }
    }
}
