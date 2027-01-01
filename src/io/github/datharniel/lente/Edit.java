package io.github.datharniel.lente;

/** Ajustes de uma foto já tirada: corte, direção, luz e cor. Java puro; a original nunca é alterada. */
final class Edit {
    static final int STRAIGHTEN = 0, LIGHT = 1, CONTRAST = 2, SHADOWS = 3, HIGHLIGHTS = 4, COLOR = 5, WARMTH = 6;
    static final String[] NAMES = {"Cortar", "Luz", "Contraste", "Sombras", "Claros", "Cor", "Calor"};
    /** -1..1; o endireitar vai de -MAX_ANGLE a MAX_ANGLE graus. */
    final float[] v = new float[7];
    static final float MAX_ANGLE = 15;
    /** Graus que se roda para a direita, além do que a foto já pede. */
    int turn;
    /** Largura a dividir pela altura do corte; 0 = a da foto. */
    float ratio;
    /** Ampliação do corte (1 = o maior possível) e desvio do centro, em frações do que há para andar (-1..1). */
    float zoom = 1, x, y;

    /** Efeito (índice em Effects.ALL) e a força dele, 0..1. */
    int fx;
    float force = 1;
    /** Em vez de um efeito: a panorâmica enrolada num planeta. */
    static final int PLANET = 1000;

    boolean geometry() { return v[STRAIGHTEN] != 0 || turn % 360 != 0 || ratio != 0 || zoom > 1.001f; }
    boolean colour() { for (int i = 1; i < v.length; i++) if (v[i] != 0) return true; return false; }
    boolean plain() { return !geometry() && !colour() && fx == 0; }

    /** Corte em píxeis da foto já rodada: {largura, altura, centro x, centro y}, com o meio da foto em (0, 0). */
    float[] frame(float w, float h) {
        if (turn % 180 != 0) { float t = w; w = h; h = t; }
        double a = Math.toRadians(v[STRAIGHTEN] * MAX_ANGLE), c = Math.cos(a), s = Math.abs(Math.sin(a));
        float k = ratio > 0 ? ratio : w / h;
        // O maior retângulo com esta forma que, rodado, ainda cabe na foto.
        double ch = Math.min(w / (k * c + s), h / (k * s + c)), cw = ch * k;
        cw /= zoom; ch /= zoom;
        double roomX = Math.max(0, w - (cw * c + ch * s)) / 2, roomY = Math.max(0, h - (cw * s + ch * c)) / 2;
        return new float[]{(float) cw, (float) ch, (float) (x * roomX), (float) (y * roomY)};
    }

    private static final float[] LINEAR = new float[256];
    static { for (int i = 0; i < 256; i++) { double q = i / 255.0; LINEAR[i] = (float) (q <= 0.04045 ? q / 12.92 : Math.pow((q + 0.055) / 1.055, 2.4)); } }

    /** Curva de um canal (0 vermelho, 1 verde, 2 azul). */
    int[] curve(int channel) {
        int[] o = new int[256];
        double gain = Math.pow(2, v[LIGHT] * 1.4 + v[WARMTH] * (channel == 0 ? 0.35 : channel == 2 ? -0.35 : 0.02));
        for (int i = 0; i < 256; i++) {
            double l = LINEAR[i] * gain;
            // Ao clarear, as luzes encostam ao branco devagar em vez de rebentarem.
            if (gain > 1 && l > 0.6) l = 0.6 + 0.4 * (1 - Math.exp(-(l - 0.6) / 0.4)) / (1 - Math.exp(-(gain - 0.6) / 0.4));
            double x = l <= 0.0031308 ? l * 12.92 : 1.055 * Math.pow(l, 1 / 2.4) - 0.055;
            x = Math.max(0, Math.min(1, x));
            double dark = (1 - x) * (1 - x), light = x * x;
            x += v[SHADOWS] * 0.9 * x * dark * (v[SHADOWS] > 0 ? 1 : 0.9);
            x += v[HIGHLIGHTS] * 0.55 * (1 - x) * light * (v[HIGHLIGHTS] > 0 ? 1.4 : 0) + (v[HIGHLIGHTS] < 0 ? v[HIGHLIGHTS] * 0.22 * light * x : 0);
            double d = x - 0.46;
            x = 0.46 + d * (1 + v[CONTRAST] * (v[CONTRAST] > 0 ? 0.9 * (1 - Math.min(1, 1.9 * Math.abs(d))) : 0.55));
            o[i] = (int) Math.round(255 * Math.max(0, Math.min(1, x)));
        }
        return o;
    }

    /** Largura e altura a mostrar, para uma foto de pé de w por h. */
    float[] shape(float w, float h) { float[] f = frame(w, h); return fx == PLANET ? new float[]{1, 1} : f; }

    private static final Effects.Progress QUIET = new Effects.Progress() { @Override public void at(float p) {} };

    /** base = rotação que a foto pede (EXIF). Escreve em out, seja qual for o tamanho dele. */
    void render(Fusion.Img in, int base, Fusion.Img out) throws Exception {
        if (fx == 0) { adjust(in, base, out); return; }
        int w = out.w(), h = out.h();
        if (fx == PLANET) {
            boolean side = base % 180 != 0;
            float[] f = frame(side ? in.h() : in.w(), side ? in.w() : in.h());
            float k = Math.min(1, Math.max(h * 0.55f, 200) / f[1]);
            w = Math.max(16, Math.round(f[0] * k)); h = Math.max(16, Math.round(f[1] * k));
        }
        Pixels mid = new Pixels(w, h);
        adjust(in, base, mid);
        if (fx == PLANET) Effects.planet(mid, out, QUIET); else Effects.apply(mid, out, Effects.ALL[fx], force, 0, QUIET);
    }

    private void adjust(final Fusion.Img in, final int base, final Fusion.Img out) throws Exception {
        final int w = in.w(), h = in.h(), ow = out.w(), oh = out.h(), full = ((base + turn) % 360 + 360) % 360;
        final boolean side = base % 180 != 0;
        final float[] f = frame(side ? h : w, side ? w : h);
        final double a = Math.toRadians(v[STRAIGHTEN] * MAX_ANGLE), c = Math.cos(a), s = Math.sin(a), k = f[0] / ow;
        final int[] r = curve(0), g = curve(1), b = curve(2);
        final boolean tint = colour();
        final float sat = 1 + v[COLOR] * (v[COLOR] > 0 ? 0.9f : 1);
        final int[] px = new int[w * h];
        in.get(px, 0, h);
        final boolean exact = Math.abs(k - 1) < 1e-3 && v[STRAIGHTEN] == 0;
        Fusion.strips(oh, new Fusion.Strip() { @Override public void run(int y0, int y1) {
            int[] o = new int[ow * (y1 - y0)];
            for (int y = y0; y < y1; y++) for (int x = 0; x < ow; x++) {
                // Do corte para a foto rodada, e daí para o ficheiro.
                double u = (x + 0.5 - ow / 2.0) * k, v = (y + 0.5 - oh / 2.0) * f[1] / oh, p = f[2] + u * c + v * s, q = f[3] - u * s + v * c, sx, sy;
                switch (full) {
                    case 90: sx = q; sy = -p; break;
                    case 180: sx = -p; sy = -q; break;
                    case 270: sx = -q; sy = p; break;
                    default: sx = p; sy = q;
                }
                sx += w / 2.0 - 0.5; sy += h / 2.0 - 0.5;
                int z = exact ? px[clamp((int) Math.round(sy), h) * w + clamp((int) Math.round(sx), w)] : sample(px, w, h, sx, sy, k);
                if (tint) {
                    float cr = r[(z >> 16) & 255], cg = g[(z >> 8) & 255], cb = b[z & 255], l = 0.2126f * cr + 0.7152f * cg + 0.0722f * cb;
                    z = 0xFF000000 | b8(l + (cr - l) * sat) << 16 | b8(l + (cg - l) * sat) << 8 | b8(l + (cb - l) * sat);
                }
                o[(y - y0) * ow + x] = z | 0xFF000000;
            }
            out.set(o, y0, y1 - y0);
        } });
    }

    private static int clamp(int v, int n) { return v < 0 ? 0 : v >= n ? n - 1 : v; }
    private static int b8(float v) { return v <= 0 ? 0 : v >= 255 ? 255 : (int) (v + 0.5f); }

    /** Cúbica a ampliar ou a rodar; média de vários pontos a reduzir. */
    private static int sample(int[] p, int w, int h, double x, double y, double k) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        float fx = (float) (x - ix), fy = (float) (y - iy), r = 0, g = 0, b = 0;
        if (k > 1.6) {
            int n = (int) Math.min(4, Math.round(k));
            for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) { int c = p[clamp((int) Math.round(y + ((j + 0.5) / n - 0.5) * k), h) * w + clamp((int) Math.round(x + ((i + 0.5) / n - 0.5) * k), w)]; r += (c >> 16) & 255; g += (c >> 8) & 255; b += c & 255; }
            n *= n;
            return b8(r / n) << 16 | b8(g / n) << 8 | b8(b / n);
        }
        for (int j = -1; j <= 2; j++) {
            float wy = cubic(j - fy);
            int row = clamp(iy + j, h) * w;
            for (int i = -1; i <= 2; i++) { float q = wy * cubic(i - fx); int c = p[row + clamp(ix + i, w)]; r += q * ((c >> 16) & 255); g += q * ((c >> 8) & 255); b += q * (c & 255); }
        }
        return b8(r) << 16 | b8(g) << 8 | b8(b);
    }

    private static float cubic(float x) { x = Math.abs(x); return x < 1 ? (1.5f * x - 2.5f) * x * x + 1 : x < 2 ? ((-0.5f * x + 2.5f) * x - 4) * x + 2 : 0; }

    /** Recorte ao centro {x0, y0, x1, y1}, em múltiplos de 8 para o mapa de ganho, a um quarto, bater certo. */
    static int[] centre(int w, int h, float k, float ratio) {
        double cw = w / (double) Math.max(1, k), ch = h / (double) Math.max(1, k);
        if (ratio > 0) {
            double want = w >= h ? ratio : 1 / ratio;
            if (cw / ch > want) cw = ch * want; else ch = cw / want;
        } else if (k <= 1.01f) return new int[]{0, 0, w, h};
        int x0 = (int) Math.round((w - cw) / 16) * 8, y0 = (int) Math.round((h - ch) / 16) * 8, nw = Math.min(w - x0, (int) Math.round(cw / 8) * 8), nh = Math.min(h - y0, (int) Math.round(ch / 8) * 8);
        return new int[]{x0, y0, x0 + nw, y0 + nh};
    }

    Edit copy() {
        Edit e = new Edit();
        System.arraycopy(v, 0, e.v, 0, v.length);
        e.turn = turn; e.ratio = ratio; e.zoom = zoom; e.x = x; e.y = y; e.fx = fx; e.force = force;
        return e;
    }

    /** Tamanho da foto final, a partir do tamanho do ficheiro. */
    int[] size(int w, int h, int base) {
        boolean side = base % 180 != 0;
        float[] f = frame(side ? h : w, side ? w : h);
        if (fx == PLANET) { int n = Math.max(64, Math.min(3000, Math.round(f[1] * 1.8f))); return new int[]{n, n}; }
        return new int[]{Math.max(8, Math.round(f[0])), Math.max(8, Math.round(f[1]))};
    }
}
