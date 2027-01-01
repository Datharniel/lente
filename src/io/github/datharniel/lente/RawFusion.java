package io.github.datharniel.lente;

import java.nio.ShortBuffer;
import java.util.Arrays;
import java.util.List;

/**
 * Motor RAW: junta várias fotos do sensor diretamente numa imagem a cores, sem passar por JPEG.
 * Cada píxel de saída é uma média pesada das amostras vermelhas, verdes e azuis que caíram perto dele em todas
 * as fotos. A tremura da mão faz com que caiam em sítios diferentes, e é daí que vem o detalhe extra.
 * Java puro, para se medir fora do telemóvel. Trabalha por faixas: as fotos ficam em disco, mapeadas.
 */
final class RawFusion {
    private RawFusion() {}

    static final class Meta {
        int w, h;
        /** 0 RGGB, 1 GRBG, 2 GBRG, 3 BGGR. */
        int cfa;
        /** Por posição no quadrado 2×2, na ordem das linhas. */
        float[] black = {64, 64, 64, 64};
        float white = 1023;
        /** Ruído em sinal normalizado: variância = s·x + o. */
        float s = 1e-3f, o = 1e-5f;
        /** Ganhos R, G, B do equilíbrio de brancos. */
        float[] wb = {2, 1, 2};
        /** Sensor (já com ganhos) para sRGB linear, por linhas. */
        float[] ccm = {1, 0, 0, 0, 1, 0, 0, 0, 1};
        /** Correção de vinhetagem: 4 valores (R, Gpar, Gímpar, B) por ponto, ou null. */
        float[] shading;
        int shadingW, shadingH;
        /** k1 k2 k3 radiais, k4 k5 tangenciais, com fx fy cx cy; null = sem distorção. */
        float[] distortion, intrinsic;
        /** Zoom: recorte central. */
        float zoom = 1;
        /** Passa a descrever a soma de g fotos: é dar g vezes mais luz ao mesmo sensor. */
        void summed(int g) {
            if (g <= 1) return;
            white *= g;
            for (int i = 0; i < 4; i++) black[i] *= g;
            s /= g; o /= g;
        }

        /** Distância focal em píxeis deste RAW, aproximada. */
        float focal;
        /** Píxeis quentes já localizados; sem mapa procuram-se em cada foto, o que com estrelas não serve. */
        java.util.BitSet hot;
    }

    interface Progress { void at(float p); }

    /** Junta mais uma foto à soma; stride em amostras. */
    static void sum(ShortBuffer in, int stride, int w, int h, short[] o, boolean fresh) {
        short[] row = new short[w];
        for (int y = 0; y < h; y++) {
            in.position(y * stride);
            in.get(row);
            int k = y * w;
            if (fresh) System.arraycopy(row, 0, o, k, w); else for (int x = 0; x < w; x++) o[k + x] += row[x];
        }
    }

    /**
     * Imagem linear nas cores do sensor, já com brancos e vinhetagem: valor = (c / 65535)² · RANGE - LIFT.
     * A folga LIFT guarda os negativos do grão; cortá-los aqui deixaria as sombras acinzentadas.
     */
    static final class Linear {
        final int w, h;
        char[] r, g, b;
        /** Grão que sobra, relativo a uma só foto e já com a vinhetagem (100 = igual a uma foto), a meia resolução. */
        final byte[] grain;
        float sigma;
        int frames;
        Linear(int w, int h) {
            this.w = w; this.h = h;
            r = new char[w * h]; g = new char[w * h]; b = new char[w * h];
            grain = new byte[((w + 1) / 2) * ((h + 1) / 2)];
        }
    }

    static final float RANGE = 8, LIFT = 1 / 32f;
    private static final int STRIP = 32, NODE = 16, FLOW = 64;

    static char enc(float x) { x += LIFT; return x <= 0 ? 0 : (char) Math.min(65535, Math.sqrt(x / RANGE) * 65535 + 0.5); }

    // ---- leitura do sensor ----

    /** Cor (0 R, 1 G, 2 B) de cada posição do quadrado 2×2. */
    static int[] colors(int cfa) {
        int[][] c = {{0, 1, 1, 2}, {1, 0, 2, 1}, {1, 2, 0, 1}, {2, 1, 1, 0}};
        return c[cfa];
    }

    /** Linhas normalizadas (preto = 0, branco = 1), com píxeis quentes isolados corrigidos. */
    private static final class Rows {
        final ShortBuffer src;
        final Meta m;
        final float[] scale = new float[4];
        short[] raw = new short[0];
        float[] v = new float[0];
        int y0, rows;
        final float hot;

        Rows(ShortBuffer b, Meta m) {
            src = b.duplicate();
            this.m = m;
            for (int i = 0; i < 4; i++) scale[i] = 1 / (m.white - m.black[i]);
            hot = m.hot != null ? 1e9f : 12 * (float) Math.sqrt(m.s * 0.05f + m.o) + 0.02f;
        }

        void load(int y, int n) {
            y = Math.max(0, y);
            n = Math.min(m.h, y + n) - y;
            y0 = y; rows = Math.max(0, n);
            int w = m.w, size = w * rows;
            if (raw.length < size) { raw = new short[size]; v = new float[size]; }
            if (size == 0) return;
            src.position(y * w);
            src.get(raw, 0, size);
            if (Native.ON && Native.normal(raw, v, w, rows, y, m.black, scale, hot)) { cool(); return; }
            for (int r = 0; r < rows; r++) {
                int q = ((y + r) & 1) * 2, i = r * w;
                for (int x = 0; x < w; x++, i++) {
                    int k = q | (x & 1);
                    v[i] = ((raw[i] & 0xFFFF) - m.black[k]) * scale[k];
                }
            }
            for (int r = 2; r < rows - 2; r++) for (int x = 2, i = r * w + 2; x < w - 2; x++, i++) {
                float c = v[i];
                if (c < hot || c < 2.5f * v[i - 2] + hot) continue;
                float a = Math.max(Math.max(v[i - 2], v[i + 2]), Math.max(v[i - 2 * w], v[i + 2 * w]));
                if (c > 2.5f * a + hot) v[i] = a;
            }
            cool();
        }

        private void cool() {
            if (m.hot == null) return;
            int w = m.w;
            for (int k = m.hot.nextSetBit(y0 * w); k >= 0 && k < (y0 + rows) * w; k = m.hot.nextSetBit(k + 1)) {
                int i = k - y0 * w, x = k % w, n = 0;
                float s = 0;
                if (x >= 2) { s += v[i - 2]; n++; }
                if (x < w - 2) { s += v[i + 2]; n++; }
                if (i >= 2 * w) { s += v[i - 2 * w]; n++; }
                if (i + 2 * w < rows * w) { s += v[i + 2 * w]; n++; }
                if (n > 0) v[i] = s / n;
            }
        }
    }

    /** Raiz que torna o ruído constante: desvio = sqrt(s)/2 em qualquer brilho. */
    private static float root(float v, float bias) { v += bias; return v <= 0 ? 0 : (float) Math.sqrt(v); }

    /** Cinzento a meia resolução, 0..255 em raiz. */
    static Fusion.Gray gray(final ShortBuffer b, final Meta m) throws Exception {
        final Fusion.Gray g = new Fusion.Gray(m.w / 2, m.h / 2);
        final float bias = m.o / m.s;
        Fusion.strips(g.h, new Fusion.Strip() { @Override public void run(int a, int z) {
            Rows r = new Rows(b, m);
            r.load(2 * a, 2 * (z - a));
            for (int y = a; y < z; y++) for (int x = 0, i = (2 * (y - a)) * m.w, o = y * g.w; x < g.w; x++, i += 2, o++)
                g.p[o] = 255 * root((r.v[i] + r.v[i + 1] + r.v[i + m.w] + r.v[i + m.w + 1]) / 4, bias);
        } });
        return g;
    }

    // ---- comparação com a foto normal ----

    static final int TW = 64, TH = 48;

    /** Mede uma foto RAW: {zona mais clara, fração rebentada}, no centro que o zoom deixa ver. stride em amostras. */
    static float[] meter(ShortBuffer b, int stride, int w, int h, float black, float white, float zoom) {
        int[] hist = new int[1001];
        int n = 0, x0 = (int) (w - w / zoom) / 2, y0 = (int) (h - h / zoom) / 2, at = b.position();
        for (int y = y0; y < h - y0 - 1; y += 15) for (int x = x0; x < w - x0 - 1; x += 15, n++) {   // passo ímpar: passa pelas quatro cores
            float v = ((b.get(at + y * stride + x) & 0xFFFF) - black) / (white - black);
            hist[v <= 0 ? 0 : v >= 1 ? 1000 : (int) (v * 1000)]++;
        }
        int over = 0, c = 0, k = 1000;
        for (int i = 970; i <= 1000; i++) over += hist[i];
        while (k > 0 && (c += hist[k]) <= n / 1000) k--;
        return new float[]{k / 1000f, over / (float) Math.max(1, n)};
    }

    /** Reduz uma foto a TW×TH em cinzento, com recorte central; devolve o brilho médio (0..1, sRGB). */
    static float shrink(int[] px, int w, int h, float crop, float[] out) {
        double x0 = (w - w / crop) / 2, y0 = (h - h / crop) / 2, sx = w / crop / TW, sy = h / crop / TH, all = 0;
        for (int y = 0; y < TH; y++) for (int x = 0; x < TW; x++) {
            int a0 = (int) (x0 + x * sx), a1 = Math.max(a0 + 1, (int) (x0 + (x + 1) * sx)), b0 = (int) (y0 + y * sy), b1 = Math.max(b0 + 1, (int) (y0 + (y + 1) * sy));
            long s = 0;
            int n = 0;
            for (int b = b0; b < Math.min(h, b1); b++) for (int a = a0; a < Math.min(w, a1); a++) { int c = px[b * w + a]; s += ((c >> 16) & 255) * 54 + ((c >> 8) & 255) * 183 + (c & 255) * 19; n++; }
            out[y * TW + x] = n == 0 ? 0 : s / (256f * n);
            all += out[y * TW + x];
        }
        return (float) (all / (TW * TH * 255.0));
    }

    /** Semelhança (-1..1) entre o RAW com um dado zoom e a miniatura da foto. Uma cena quase lisa conta como igual. */
    static float match(Fusion.Gray g, Meta m, float zoom, float[] thumb) {
        double w = g.w / zoom, h = Math.min(g.h / zoom, w * TH / TW), x0 = (g.w - w) / 2, y0 = (g.h - h) / 2;
        double[] v = new double[TW * TH];
        double mb = 0;
        for (int y = 0; y < TH; y++) for (int x = 0; x < TW; x++) {
            double s = 0;
            int n = 0, a1 = (int) (x0 + (x + 1) * w / TW), b1 = (int) (y0 + (y + 1) * h / TH);
            for (int b = (int) (y0 + y * h / TH); b < Math.min(g.h, b1); b += 2) for (int a = (int) (x0 + x * w / TW); a < Math.min(g.w, a1); a += 2) { s += g.p[b * g.w + a]; n++; }
            double k = 1;
            if (m.shading != null) {
                int sx = (int) Math.min(m.shadingW - 1, (x0 + (x + 0.5) * w / TW) / g.w * m.shadingW), sy = (int) Math.min(m.shadingH - 1, (y0 + (y + 0.5) * h / TH) / g.h * m.shadingH);
                k = Math.sqrt(m.shading[4 * (sy * m.shadingW + sx) + 1]);
            }
            v[y * TW + x] = n == 0 ? 0 : s / n * k;
            mb += thumb[y * TW + x];
        }
        mb /= v.length;
        double bb = 0;
        for (int i = 0; i < v.length; i++) { double q = thumb[i] - mb; bb += q * q; }
        if (Math.sqrt(bb / v.length) < 4) return 0.9f;
        // Compara a ordem dos brilhos e não os valores: a foto normal já traz as curvas de tom do telemóvel.
        double[] t = new double[v.length];
        for (int i = 0; i < t.length; i++) t[i] = thumb[i];
        double[] a = ranks(v), c = ranks(t);
        double mean = (v.length - 1) / 2.0, ab = 0, aa = 0, cc = 0;
        for (int i = 0; i < a.length; i++) { double p = a[i] - mean, q = c[i] - mean; ab += p * q; aa += p * p; cc += q * q; }
        return (float) (ab / Math.sqrt(aa * cc + 1e-9));
    }

    private static double[] ranks(final double[] v) {
        Integer[] o = new Integer[v.length];
        for (int i = 0; i < o.length; i++) o[i] = i;
        Arrays.sort(o, new java.util.Comparator<Integer>() { @Override public int compare(Integer a, Integer b) { return Double.compare(v[a], v[b]); } });
        double[] r = new double[v.length];
        for (int i = 0; i < o.length; ) {
            int j = i;
            while (j < o.length && v[o[j]] == v[o[i]]) j++;
            for (int k = i; k < j; k++) r[o[k]] = (i + j - 1) / 2.0;
            i = j;
        }
        return r;
    }

    // ---- movimento local ----

    /** Desvios em relação ao alinhamento global, em píxeis do sensor, numa grelha de FLOW píxeis. */
    static final class Flow { int w, h; float[] x, y; }

    static Flow flow(final Fusion.Gray ref, final Fusion.Gray cur, final double[] t, Meta m) throws Exception {
        final Flow f = new Flow();
        f.w = m.w / FLOW + 1; f.h = m.h / FLOW + 1;
        final float[] rx = new float[f.w * f.h], ry = new float[f.w * f.h], conf = new float[f.w * f.h];
        final double noise = 255.0 * 255 * m.s / 16;
        final int n = 32, r = 3, side = 2 * r + 1;
        Fusion.strips(f.h * 64, new Fusion.Strip() { @Override public void run(int a, int z) {
            double[] cost = new double[side * side];
            for (int j = a / 64; j < z / 64; j++) for (int i = 0; i < f.w; i++) {
                int x = Math.max(0, Math.min(ref.w - n, i * FLOW / 2 - n / 2)), y = Math.max(0, Math.min(ref.h - n, j * FLOW / 2 - n / 2));
                double cx = Fusion.up(x + (n - 1) / 2.0, 2), cy = Fusion.up(y + (n - 1) / 2.0, 2);
                double px = Fusion.down(t[0] * cx + t[1] * cy + t[2], 2) - (n - 1) / 2.0, py = Fusion.down(t[3] * cx + t[4] * cy + t[5], 2) - (n - 1) / 2.0;
                int bx = (int) Math.round(px), by = (int) Math.round(py);
                if (bx < r || by < r || bx + n + r > cur.w || by + n + r > cur.h) continue;
                int best = 0;
                if (Native.ON && Native.costs(ref.p, ref.w, ref.h, x, y, cur.p, cur.w, cur.h, bx, by, n, r, cost)) { for (int s = 1; s < cost.length; s++) if (cost[s] < cost[best]) best = s; }
                else for (int s = 0; s < cost.length; s++) {
                    int ox = bx + s % side - r, oy = by + s / side - r;
                    double ss = 0, sm = 0;
                    for (int q = 0; q < n; q++) {
                        int u = (y + q) * ref.w + x, v = (oy + q) * cur.w + ox;
                        for (int c = 0; c < n; c++) { float d = ref.p[u + c] - cur.p[v + c]; ss += d * d; sm += d; }
                    }
                    cost[s] = ss - sm * sm / (n * n);
                    if (cost[s] < cost[best]) best = s;
                }
                int dx = best % side, dy = best / side;
                if (dx == 0 || dy == 0 || dx == side - 1 || dy == side - 1) continue;
                double floor = 2 * n * n * noise, c0 = cost[best];
                double kx = cost[best - 1] + cost[best + 1] - 2 * c0, ky = cost[best - side] + cost[best + side] - 2 * c0;
                double curve = Math.min(kx, ky);
                if (curve < 0.35 * floor) continue;
                double fx = bx + dx - r + Fusion.peak(cost[best - 1], c0, cost[best + 1]) - px, fy = by + dy - r + Fusion.peak(cost[best - side], c0, cost[best + side]) - py;
                int k = j * f.w + i;
                rx[k] = (float) (2 * fx); ry[k] = (float) (2 * fy);
                conf[k] = (float) Math.min(1, curve / (2 * floor));
            }
        } });
        f.x = new float[rx.length]; f.y = new float[rx.length];
        for (int j = 0; j < f.h; j++) for (int i = 0; i < f.w; i++) {
            float w = 0.6f, sx = 0, sy = 0;   // o 0,6 puxa para o alinhamento global
            for (int b = Math.max(0, j - 1); b <= Math.min(f.h - 1, j + 1); b++) for (int a = Math.max(0, i - 1); a <= Math.min(f.w - 1, i + 1); a++) {
                int k = b * f.w + a;
                float c = conf[k] * (a == i && b == j ? 2 : a == i || b == j ? 1 : 0.5f);
                w += c; sx += c * rx[k]; sy += c * ry[k];
            }
            f.x[j * f.w + i] = sx / w; f.y[j * f.w + i] = sy / w;
        }
        return f;
    }

    private static float bilinear(float[] g, int gw, int gh, float x, float y) {
        x = Math.max(0, Math.min(gw - 1.001f, x)); y = Math.max(0, Math.min(gh - 1.001f, y));
        int ix = (int) x, iy = (int) y, i = iy * gw + ix;
        float fx = x - ix, fy = y - iy;
        return (g[i] * (1 - fx) + g[i + 1] * fx) * (1 - fy) + (g[i + gw] * (1 - fx) + g[i + gw + 1] * fx) * fy;
    }

    // ---- junção ----

    private static final int LUT = 1024;
    private static final float LUT_MAX = 9;
    private static final float[] EXP = new float[LUT + 1];
    static { for (int i = 0; i <= LUT; i++) EXP[i] = (float) Math.exp(-i * LUT_MAX / LUT); }
    static float exp(float x) { return x >= LUT_MAX ? 0 : EXP[(int) (x * (LUT / LUT_MAX))]; }

    /** Tamanho de saída: até 2× mais píxeis por lado do que o recorte do sensor, sem passar o tamanho do sensor. */
    static int[] outSize(Meta m) {
        double cw = m.w / m.zoom, k = Math.min(Math.min(2, m.zoom), m.w / cw);
        return new int[]{(int) Math.round(cw * k) / 2 * 2, (int) Math.round(m.h / m.zoom * k) / 2 * 2};
    }

    static Linear merge(final List<ShortBuffer> frames, final Meta m, final Progress progress) throws Exception {
        final int n = frames.size();
        // Referência: a mais nítida das primeiras.
        int refI = 0;
        Fusion.Gray refGray = null;
        double sharp = -1;
        for (int i = 0; i < Math.min(n, 4); i++) {
            Fusion.Gray g = gray(frames.get(i), m);
            double s = Fusion.sharpness(Fusion.half(g));
            if (s > sharp * 1.05) { sharp = s; refI = i; refGray = g; }
        }
        progress.at(0.08f);
        final Fusion.Gray ref = refGray;
        Fusion.Gray[] refPyr = Fusion.pyramid(Fusion.half(ref));
        final double[][] t = new double[n][];
        final Flow[] flows = new Flow[n];
        int used = 1;
        for (int i = 0; i < n; i++) {
            if (i != refI) {
                Fusion.Gray g = gray(frames.get(i), m);
                double[] a = Fusion.coarse(refPyr, Fusion.pyramid(Fusion.half(g)));
                a = Fusion.refine(Fusion.patches(ref), Fusion.patches(g), ref.w, ref.h, 2, 48, 3, 20, a);
                // Uma foto muito tremida só estraga; e um alinhamento absurdo também.
                if (Fusion.sharpness(Fusion.half(g)) > 0.4 * sharp && Math.abs(a[0] - 1) < 0.05 && Math.abs(a[4] - 1) < 0.05) {
                    t[i] = a;
                    flows[i] = flow(ref, g, a, m);
                    used++;
                }
            }
            progress.at(0.08f + 0.27f * (i + 1) / n);
        }
        return combine(frames, m, refI, ref, t, flows, used, progress);
    }

    /** Junta fotos cujo alinhamento já se sabe: t[i] e flows[i] levam da referência para a foto i; null = não usar. */
    static Linear combine(final List<ShortBuffer> frames, final Meta m, int refI, final Fusion.Gray ref, final double[][] t, final Flow[] flows, int used, final Progress progress) throws Exception {
        fit(m);   // também sem distorção: o último píxel do sensor não tem vizinhos para a cor
        final int[] size = outSize(m);
        final Linear out = new Linear(size[0], size[1]);
        out.frames = used;
        out.sigma = (float) Math.sqrt(m.s) / 2;
        final int refIndex = refI;
        final int[] done = {0};
        final char[] refColor = colorHalf(frames.get(refI), m);
        Fusion.strips(out.h * 2, new Fusion.Strip() { @Override public void run(int a, int z) {
            // Fusion.strips dá faixas de 64: aqui correspondem a STRIP linhas de saída.
            mergeStrip(frames, m, out, ref, refColor, refIndex, t, flows, a / 2, z / 2);
            synchronized (done) { done[0] += (z - a) / 2; progress.at(0.35f + 0.4f * done[0] / out.h); }
        } });
        return out;
    }

    /** R, G, B em raiz a meia resolução, para comparar fotos. */
    private static char[] colorHalf(final ShortBuffer b, final Meta m) throws Exception {
        final int w = m.w / 2, h = m.h / 2;
        final char[] o = new char[w * h * 3];
        Fusion.strips(h, new Fusion.Strip() { @Override public void run(int y0, int y1) {
            Rows r = new Rows(b, m);
            r.load(2 * y0, 2 * (y1 - y0));
            float[] line = new float[w * 3];
            for (int y = y0; y < y1; y++) {
                half(r, m, y, line);
                for (int i = 0, k = y * w * 3; i < line.length; i++) o[k + i] = (char) (line[i] * 60000);
            }
        } });
        return o;
    }

    /** Uma linha a meia resolução: R, G, B em raiz. */
    private static void half(Rows r, Meta m, int y, float[] out) {
        int[] c = colors(m.cfa);
        float bias = m.o / m.s;
        int i = (2 * y - r.y0) * m.w, w = m.w / 2;
        for (int x = 0; x < w; x++, i += 2) {
            float red = 0, green = 0, blue = 0;
            for (int k = 0; k < 4; k++) {
                float v = r.v[i + (k & 1) + (k >> 1) * m.w];
                if (c[k] == 0) red = v; else if (c[k] == 2) blue = v; else green += v / 2;
            }
            out[3 * x] = Math.min(1.09f, root(red, bias)); out[3 * x + 1] = Math.min(1.09f, root(green, bias)); out[3 * x + 2] = Math.min(1.09f, root(blue, bias));
        }
    }

    /** Coordenadas do sensor de um píxel de saída, com a distorção da lente corrigida. */
    static void toSensor(Meta m, int outW, int outH, float x, float y, float[] p) {
        double s = m.w / m.zoom / outW, ox = (m.w - m.w / m.zoom) / 2, oy = (m.h - (double) s * outH) / 2;
        double rx = ox + (x + 0.5) * s - 0.5, ry = oy + (y + 0.5) * s - 0.5;
        if (m.distortion != null && m.intrinsic != null) {
            double fx = m.intrinsic[0], fy = m.intrinsic[1], cx = m.intrinsic[2], cy = m.intrinsic[3];
            double u = (rx + 0.5 - cx) / fx, v = (ry + 0.5 - cy) / fy, r2 = u * u + v * v;
            float[] k = m.distortion;
            double q = 1 + r2 * (k[0] + r2 * (k[1] + r2 * k[2]));
            double uc = u * q + k[3] * 2 * u * v + k[4] * (r2 + 2 * u * u), vc = v * q + k[4] * 2 * u * v + k[3] * (r2 + 2 * v * v);
            rx = uc * fx + cx - 0.5; ry = vc * fy + cy - 0.5;
        }
        p[0] = (float) rx; p[1] = (float) ry;
    }

    /**
     * Endireitar a distorção puxa píxeis de fora do sensor para as bordas, que ficariam pretas.
     * Aperta o enquadramento o mínimo para caber tudo dentro.
     */
    static void fit(Meta m) {
        float zoom = m.zoom, margin = m.distortion != null && m.intrinsic != null ? 3 : 1.5f;
        float[] p = new float[2];
        for (int i = 0; i <= 100; i++) {
            m.zoom = zoom * (1 + i * 0.002f);
            int[] s = outSize(m);
            boolean ok = true;
            for (int k = 0; k <= 64 && ok; k++) for (int side = 0; side < 4 && ok; side++) {
                float a = k / 64f;
                toSensor(m, s[0], s[1], side == 0 ? 0 : side == 1 ? s[0] - 1 : a * (s[0] - 1), side == 2 ? 0 : side == 3 ? s[1] - 1 : a * (s[1] - 1), p);
                ok = p[0] >= margin && p[1] >= margin && p[0] <= m.w - 1 - margin && p[1] <= m.h - 1 - margin;
            }
            if (ok) return;
        }
        // Uma calibração que não se resolve com 20 % de recorte não é de confiança.
        m.zoom = zoom;
        m.distortion = null;
    }

    private static void mergeStrip(List<ShortBuffer> frames, Meta m, Linear out, Fusion.Gray ref, char[] refColor, int refI, double[][] t, Flow[] flows, int y0, int y1) {
        final int w = out.w, rows = y1 - y0, n = w * rows;
        // Por píxel: soma e peso do vermelho, do verde e do azul, e a soma dos quadrados dos pesos do verde.
        float[] acc = new float[8 * n];
        final int nx = w / NODE + 2, ny = rows / NODE + 2;
        // Nós da grelha: posição no sensor de referência.
        float[] gx = new float[nx * ny], gy = new float[nx * ny], p = new float[2];
        float minY = 1e9f, maxY = -1e9f;
        for (int j = 0; j < ny; j++) for (int i = 0; i < nx; i++) {
            toSensor(m, w, out.h, i * NODE, y0 + j * NODE, p);
            gx[j * nx + i] = p[0]; gy[j * nx + i] = p[1];
            if (j * NODE <= rows + NODE - 1) { minY = Math.min(minY, p[1]); maxY = Math.max(maxY, p[1]); }
        }
        // Zona da referência, a meia resolução, que esta faixa usa.
        int hw = ref.w, h0 = Math.max(0, (int) Math.floor(minY / 2) - 3), h1 = Math.min(ref.h, (int) Math.ceil(maxY / 2) + 4);
        if (h1 - h0 < 3) return;
        float[] ka = new float[hw * (h1 - h0)], kb = new float[ka.length], kc = new float[ka.length];
        double scale = m.w / m.zoom / w;
        kernels(ref, h0, h1, ka, kb, kc, m, scale < 0.75);
        Expect expect = new Expect(refColor, m, h0, h1);
        float[] robust = new float[ka.length], fx = new float[nx * ny], fy = new float[nx * ny];
        int[] cfa = colors(m.cfa), dims = {w, rows, nx, m.w, 0, 0, hw, h0, h1};
        int c00 = cfa[0], c01 = cfa[1], c10 = cfa[2], c11 = cfa[3];
        for (int f = 0; f < frames.size(); f++) {
            boolean isRef = f == refI;
            if (!isRef && t[f] == null) continue;
            float lo = 1e9f, hi = -1e9f;
            for (int k = 0; k < gx.length; k++) {
                float x = gx[k], y = gy[k];
                if (isRef) { fx[k] = x; fy[k] = y; }
                else {
                    double[] a = t[f];
                    Flow fl = flows[f];
                    fx[k] = (float) (a[0] * x + a[1] * y + a[2]) + bilinear(fl.x, fl.w, fl.h, x / FLOW, y / FLOW);
                    fy[k] = (float) (a[3] * x + a[4] * y + a[5]) + bilinear(fl.y, fl.w, fl.h, x / FLOW, y / FLOW);
                }
                lo = Math.min(lo, fy[k]); hi = Math.max(hi, fy[k]);
            }
            Rows r = new Rows(frames.get(f), m);
            int a0 = Math.max(0, (int) Math.floor(lo) - 10) & ~1;
            r.load(a0, (int) Math.ceil(hi) + 12 - a0);
            if (r.rows < 4) continue;
            if (isRef) Arrays.fill(robust, 1); else robustness(expect, r, m, t[f], flows[f], robust);
            dims[4] = r.y0; dims[5] = r.rows;
            if (Native.ON && Native.gather(dims, cfa, fx, fy, gx, gy, robust, ka, kb, kc, r.v, acc)) continue;
            float[] v = r.v;
            int mw = m.w, ymin = r.y0 + 1, ymax = r.y0 + r.rows - 2;
            for (int y = 0; y < rows; y++) {
                int jn = y / NODE;
                float fj = (y % NODE) / (float) NODE;
                for (int in = 0, o = y * w; in * NODE < w; in++) {
                    int k = jn * nx + in;
                    float sx = fx[k] + (fx[k + nx] - fx[k]) * fj, ex = fx[k + 1] + (fx[k + nx + 1] - fx[k + 1]) * fj;
                    float sy = fy[k] + (fy[k + nx] - fy[k]) * fj, ey = fy[k + 1] + (fy[k + nx + 1] - fy[k + 1]) * fj;
                    float rx = gx[k] + (gx[k + nx] - gx[k]) * fj, rex = gx[k + 1] + (gx[k + nx + 1] - gx[k + 1]) * fj;
                    float ry = gy[k] + (gy[k + nx] - gy[k]) * fj, rey = gy[k + 1] + (gy[k + nx + 1] - gy[k + 1]) * fj;
                    float dsx = (ex - sx) / NODE, dsy = (ey - sy) / NODE, drx = (rex - rx) / NODE, dry = (rey - ry) / NODE;
                    for (int x = in * NODE, end = Math.min(w, x + NODE); x < end; x++, o++, sx += dsx, sy += dsy, rx += drx, ry += dry) {
                        int ix = (int) (sx + 0.5f), iy = (int) (sy + 0.5f);
                        if (ix < 1 || iy < ymin || ix > mw - 2 || iy > ymax) continue;
                        int hx = Math.min(hw - 1, Math.max(0, (int) (rx + 0.5f) >> 1)), hy = Math.min(h1 - 1, Math.max(h0, (int) (ry + 0.5f) >> 1));
                        int hk = (hy - h0) * hw + hx;
                        float rob = robust[hk];
                        if (rob <= 0.004f) continue;
                        float a = ka[hk], b = kb[hk], c = kc[hk];
                        int t8 = 8 * o;
                        for (int j = -1; j <= 1; j++) {
                            float dy = iy + j - sy;
                            int row = (iy + j - r.y0) * mw + ix, odd = (iy + j) & 1;
                            float cyy = c * dy * dy, b2 = 2 * b * dy;
                            for (int i = -1; i <= 1; i++) {
                                float dx = ix + i - sx, q = dx * (a * dx + b2) + cyy;
                                int col = odd == 0 ? (((ix + i) & 1) == 0 ? c00 : c01) : (((ix + i) & 1) == 0 ? c10 : c11);
                                float val = v[row + i];
                                if (col == 1) { float e = rob * exp(q) + 1e-7f * rob; acc[t8 + 2] += e * val; acc[t8 + 3] += e; acc[t8 + 6] += e * e; }
                                else {
                                    // R e B têm metade das amostras: núcleo mais largo
                                    float e = rob * exp(q * 0.45f) + 1e-7f * rob;
                                    if (col == 0) { acc[t8] += e * val; acc[t8 + 1] += e; } else { acc[t8 + 4] += e * val; acc[t8 + 5] += e; }
                                }
                            }
                        }
                    }
                }
            }
        }
        colour(m, out, y0, y1, gx, gy, nx, acc);
    }

    /** Forma do núcleo em cada ponto: estreito em detalhe, alongado ao longo de contornos, largo em zonas lisas. */
    private static void kernels(Fusion.Gray g, int h0, int h1, float[] ka, float[] kb, float[] kc, Meta m, boolean fine) {
        int w = g.w;
        float sigma = 255 * (float) Math.sqrt(m.s) / 4;   // desvio de um ponto a meia resolução
        if (Native.ON && Native.kernels(g.p, w, g.h, h0, h1, ka, kb, kc, sigma, fine ? 0.34f : 0.42f)) return;
        for (int y = h0; y < h1; y++) for (int x = 0; x < w; x++) {
            float xx = 0, xy = 0, yy = 0;
            int cy = Math.max(2, Math.min(g.h - 3, y)), cx = Math.max(2, Math.min(w - 3, x));
            for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) {
                int k = (cy + j) * w + cx + i;
                float dx = (g.p[k + 1] - g.p[k - 1]) / 2, dy = (g.p[k + w] - g.p[k - w]) / 2;
                xx += dx * dx; xy += dx * dy; yy += dy * dy;
            }
            xx /= 9; xy /= 9; yy /= 9;
            float floor = sigma * sigma / 2;
            float tr = xx + yy, dif = (float) Math.sqrt((xx - yy) * (xx - yy) + 4 * xy * xy);
            float l1 = Math.max(0, (tr + dif) / 2 - floor), l2 = Math.max(0, (tr - dif) / 2 - floor);
            float detail = Optics.clamp((float) Math.sqrt(l1 / floor) * 0.45f - 0.25f, 0, 1);
            float coh = l1 + l2 > 0 ? (l1 - l2) / (l1 + l2 + floor) : 0;
            float sharp = fine ? 0.34f : 0.42f, flat = 0.85f;
            float across = flat + (sharp - flat) * detail, along = Math.min(flat, across * (1 + 1.1f * coh * coh * detail));
            float c = dif > 0 ? (xx - yy) / dif : 1, s = dif > 0 ? 2 * xy / dif : 0;   // do dobro do ângulo do contorno
            float p = 0.5f / (across * across), q = 0.5f / (along * along), mid = (p + q) / 2, off = (p - q) / 2;
            int o = (y - h0) * w + x;
            ka[o] = mid + off * c; kc[o] = mid - off * c; kb[o] = off * s;
        }
    }

    /** Cores da referência numa faixa e a diferença que se perdoa em cada ponto por causa de contornos. */
    private static final class Expect {
        float[] ref, tol;
        final int w, rows, h0;
        /** Áreas de trabalho, reaproveitadas de foto para foto. */
        float[] diff, tmp, z, min;
        /** Para a versão em C: o mesmo com quatro casas por ponto. */
        private float[] ref4, tol4, nodes, work;

        Expect(char[] color, Meta m, int h0, int h1) {
            w = m.w / 2; rows = h1 - h0; this.h0 = h0;
            int n = w * rows;
            float var = m.s / 4, four = 4 * (float) Math.sqrt(var);
            if (Native.ON) {
                ref4 = new float[4 * n]; tol4 = new float[4 * n]; nodes = new float[2 * (w / 16 + 2) * rows];
                if (Native.expect(color, w, h0, h1, four, ref4, tol4)) return;
                ref4 = null;
            }
            ref = new float[3 * n]; tol = new float[3 * n];
            for (int i = 0, k = h0 * w * 3; i < ref.length; i++) ref[i] = color[k + i] / 60000f;
            for (int y = 0; y < rows; y++) for (int x = 0; x < w; x++) for (int c = 0; c < 3; c++) {
                float lo = 9, hi = -9;
                for (int j = Math.max(0, y - 1); j <= Math.min(rows - 1, y + 1); j++) for (int i = Math.max(0, x - 1); i <= Math.min(w - 1, x + 1); i++) {
                    float q = ref[3 * (j * w + i) + c];
                    lo = Math.min(lo, q); hi = Math.max(hi, q);
                }
                tol[3 * (y * w + x) + c] = 0.10f * Math.max(0, hi - lo - four);
            }
        }

        boolean fast(Rows r, Meta m, double[] t, Flow fl, float[] out) {
            if (ref4 == null) return false;
            int k = w / 16 + 2, have = (r.y0 + r.rows) / 2 - (r.y0 + 1) / 2, size = 4 * w * have + 10 * w * rows;
            if (have < 2) return false;
            if (work == null || work.length < size) work = new float[size];
            for (int y = 0; y < rows; y++) {
                float ry = 2 * (y + h0) + 0.5f;
                for (int i = 0; i < k; i++) {
                    float rx = 32 * i + 0.5f;
                    nodes[2 * k * y + i] = ((float) (t[0] * rx + t[1] * ry + t[2]) + bilinear(fl.x, fl.w, fl.h, rx / FLOW, ry / FLOW) - 0.5f) / 2;
                    nodes[2 * k * y + k + i] = ((float) (t[3] * rx + t[4] * ry + t[5]) + bilinear(fl.y, fl.w, fl.h, rx / FLOW, ry / FLOW) - 0.5f) / 2;
                }
            }
            return Native.robust(r.v, m.w, r.y0, r.rows, ref4, tol4, w, rows, nodes, colors(m.cfa), m.s, m.o / m.s, work, out);
        }

        /** Área de trabalho da versão em Java, e as cores nas três casas que ela usa. */
        void space() {
            if (ref == null) { int n = w * rows; ref = new float[3 * n]; tol = new float[3 * n]; for (int i = 0; i < n; i++) for (int c = 0; c < 3; c++) { ref[3 * i + c] = ref4[4 * i + c]; tol[3 * i + c] = tol4[4 * i + c]; } }
            if (diff == null) { int n = w * rows; diff = new float[3 * n]; tmp = new float[3 * n]; z = new float[n]; min = new float[n]; }
        }
    }

    /** Peso de cada zona de uma foto: 1 se coincide com a referência dentro do grão, 0 se algo se mexeu. */
    private static void robustness(Expect e, Rows r, Meta m, double[] t, Flow fl, float[] out) {
        if (e.fast(r, m, t, fl, out)) return;
        e.space();
        final int w = e.w, rows = e.rows, avail0 = (r.y0 + 1) / 2, avail1 = (r.y0 + r.rows) / 2, step = 16, gone = 1000;
        float[] diff = e.diff, tmp = e.tmp, z = e.z, min = e.min, ref = e.ref;
        float[][] cur = new float[Math.max(0, avail1 - avail0)][];
        float[] nx = new float[w / step + 2], ny = new float[nx.length];
        for (int y = 0; y < rows; y++) {
            float ry = 2 * (y + e.h0) + 0.5f;
            for (int k = 0; k < nx.length; k++) {
                float rx = 2 * k * step + 0.5f;
                nx[k] = ((float) (t[0] * rx + t[1] * ry + t[2]) + bilinear(fl.x, fl.w, fl.h, rx / FLOW, ry / FLOW) - 0.5f) / 2;
                ny[k] = ((float) (t[3] * rx + t[4] * ry + t[5]) + bilinear(fl.y, fl.w, fl.h, rx / FLOW, ry / FLOW) - 0.5f) / 2 - avail0;
            }
            for (int k = 0, x = 0, o = 3 * y * w; x < w; k++) {
                float hx = nx[k], hy = ny[k], dx = (nx[k + 1] - hx) / step, dy = (ny[k + 1] - hy) / step;
                for (int end = Math.min(w, x + step); x < end; x++, o += 3, hx += dx, hy += dy) {
                    if (hx < 0 || hy < 0 || hx >= w - 1 || hy >= cur.length - 1) { diff[o] = diff[o + 1] = diff[o + 2] = gone; continue; }
                    int ix = (int) hx, iy = (int) hy, i = 3 * ix;
                    float[] a = cur[iy], b = cur[iy + 1];
                    if (a == null) half(r, m, avail0 + iy, a = cur[iy] = new float[w * 3]);
                    if (b == null) half(r, m, avail0 + iy + 1, b = cur[iy + 1] = new float[w * 3]);
                    float u = hx - ix, v = hy - iy, w00 = (1 - u) * (1 - v), w10 = u * (1 - v), w01 = (1 - u) * v, w11 = u * v;
                    diff[o] = ref[o] - (a[i] * w00 + a[i + 3] * w10 + b[i] * w01 + b[i + 3] * w11);
                    diff[o + 1] = ref[o + 1] - (a[i + 1] * w00 + a[i + 4] * w10 + b[i + 1] * w01 + b[i + 4] * w11);
                    diff[o + 2] = ref[o + 2] - (a[i + 2] * w00 + a[i + 5] * w10 + b[i + 2] * w01 + b[i + 5] * w11);
                }
            }
        }
        // Média 3×3 das diferenças, em duas passagens.
        int row = 3 * w;
        for (int y = 0; y < rows; y++) for (int o = y * row, q = 0; q < row; q++, o++) tmp[o] = diff[q < 3 ? o : o - 3] + diff[o] + diff[q >= row - 3 ? o : o + 3];
        float var = m.s / 4;
        float kr = 1 / ((float) Math.sqrt(var * 1.6f / 9) + 0.0012f), kg = 1 / ((float) Math.sqrt(var * 0.8f / 9) + 0.0012f);
        for (int y = 0; y < rows; y++) {
            int up = y == 0 ? 0 : -row, down = y == rows - 1 ? 0 : row;
            for (int x = 0, o = y * row, k = y * w; x < w; x++, o += 3, k++) {
                float a = (Math.abs(tmp[o + up] + tmp[o] + tmp[o + down]) / 9 - e.tol[o]) * kr;
                float b = (Math.abs(tmp[o + 1 + up] + tmp[o + 1] + tmp[o + 1 + down]) / 9 - e.tol[o + 1]) * kg;
                float c = (Math.abs(tmp[o + 2 + up] + tmp[o + 2] + tmp[o + 2 + down]) / 9 - e.tol[o + 2]) * kr;
                float q = (6.5f - Math.max(a, Math.max(b, c))) / 3.5f;
                z[k] = q < 0 ? 0 : q > 1 ? 1 : q;
            }
        }
        // Uma zona suspeita contagia as vizinhas.
        for (int y = 0; y < rows; y++) for (int k = y * w, x = 0; x < w; x++, k++) min[k] = Math.min(z[k], Math.min(z[x == 0 ? k : k - 1], z[x == w - 1 ? k : k + 1]));
        for (int y = 0; y < rows; y++) for (int k = y * w, x = 0; x < w; x++, k++) out[k] = Math.min(min[k], Math.min(min[y == 0 ? k : k - w], min[y == rows - 1 ? k : k + w]));
    }

    /** Vinhetagem, equilíbrio de brancos e altas luzes. */
    private static void colour(Meta m, Linear out, int y0, int y1, float[] gx, float[] gy, int nx, float[] acc) {
        int w = out.w;
        for (int y = 0; y < y1 - y0; y++) {
            float fj = (y % NODE) / (float) NODE;
            for (int x = 0, o = y * w, q = (y + y0) * w; x < w; x++, o++, q++) {
                int t = 8 * o;
                float dr = acc[t + 1], dg = acc[t + 3], db = acc[t + 5];
                if (dg <= 0 || dr <= 0 || db <= 0) continue;
                float r = acc[t] / dr, g = acc[t + 2] / dg, b = acc[t + 4] / db;
                float top = Math.max(r, Math.max(g, b));
                float lr = 1, lg = 1, lb = 1;
                if (m.shading != null) {
                    int k = (y / NODE) * nx + x / NODE;
                    float fi = (x % NODE) / (float) NODE;
                    float sx = (gx[k] * (1 - fi) + gx[k + 1] * fi) * (1 - fj) + (gx[k + nx] * (1 - fi) + gx[k + nx + 1] * fi) * fj;
                    float sy = (gy[k] * (1 - fi) + gy[k + 1] * fi) * (1 - fj) + (gy[k + nx] * (1 - fi) + gy[k + nx + 1] * fi) * fj;
                    float u = Math.max(0, Math.min(m.shadingW - 1.001f, sx / (m.w - 1) * (m.shadingW - 1))), v = Math.max(0, Math.min(m.shadingH - 1.001f, sy / (m.h - 1) * (m.shadingH - 1)));
                    int iu = (int) u, iv = (int) v, i = 4 * (iv * m.shadingW + iu), e = 4 * m.shadingW;
                    float fu = u - iu, fv = v - iv, w00 = (1 - fu) * (1 - fv), w10 = fu * (1 - fv), w01 = (1 - fu) * fv, w11 = fu * fv;
                    float[] s = m.shading;
                    lr = s[i] * w00 + s[i + 4] * w10 + s[i + e] * w01 + s[i + e + 4] * w11;
                    lg = (s[i + 1] + s[i + 2]) / 2 * w00 + (s[i + 5] + s[i + 6]) / 2 * w10 + (s[i + e + 1] + s[i + e + 2]) / 2 * w01 + (s[i + e + 5] + s[i + e + 6]) / 2 * w11;
                    lb = s[i + 3] * w00 + s[i + 7] * w10 + s[i + e + 3] * w01 + s[i + e + 7] * w11;
                }
                r *= m.wb[0] * lr; g *= m.wb[1] * lg; b *= m.wb[2] * lb;
                if (top > 0.88f) {
                    // Canal saturado: a cor deixa de ser de confiança, passa a neutro.
                    float k = Math.min(1, (top - 0.88f) / 0.1f), white = Math.max(g, Math.max((r + b) / 2, (r + g + b) / 3));
                    k = k * k * (3 - 2 * k);
                    r += (white - r) * k; g += (white - g) * k; b += (white - b) * k;
                }
                out.r[q] = enc(r); out.g[q] = enc(g); out.b[q] = enc(b);
                if (((y + y0) & 1) == 0 && (x & 1) == 0)
                    out.grain[((y + y0) / 2) * ((w + 1) / 2) + x / 2] = (byte) Math.min(255, Math.round(100 * Math.sqrt(acc[t + 6] * lg) / dg));
            }
        }
    }
}
