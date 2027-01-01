package io.github.datharniel.lente;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Junta várias fotos numa: média alinhada (menos grão) e empilhamento de foco (mais zona nítida).
 * Java puro, para se poder testar fora do telemóvel. Só uma imagem inteira de cada vez em memória, além da referência.
 */
final class Fusion {
    /** Imagem RGB lida e escrita por faixas de linhas. */
    interface Img {
        int w();
        int h();
        void get(int[] out, int y, int rows);
        void set(int[] in, int y, int rows);
    }

    interface Source {
        int count();
        Img open(int i) throws Exception;
        void close(Img i);
        /** Destino com o tamanho da referência. */
        Img create(int w, int h) throws Exception;
        void progress(float p);
    }

    static final int THREADS = Math.max(2, Math.min(6, Runtime.getRuntime().availableProcessors()));
    private static final int STRIP = 64;

    // ---- execução em faixas ----

    interface Strip { void run(int y0, int y1); }

    static void strips(final int h, final Strip s) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(THREADS);
        try {
            List<Future<Object>> f = new ArrayList<Future<Object>>();
            for (int y = 0; y < h; y += STRIP) {
                final int y0 = y;
                f.add(ex.submit(new Callable<Object>() {
                    @Override public Object call() { s.run(y0, Math.min(h, y0 + STRIP)); return null; }
                }));
            }
            for (Future<Object> x : f) x.get();
        } finally { ex.shutdownNow(); }
    }

    private static int luma(int c) { return (((c >> 16) & 255) * 77 + ((c >> 8) & 255) * 150 + (c & 255) * 29) >> 8; }

    // ---- alinhamento ----

    static final class Gray {
        final int w, h; final float[] p;
        Gray(int w, int h) { this.w = w; this.h = h; p = new float[w * h]; }
    }

    /** Luminância a 1/4 do tamanho. */
    static Gray quarter(final Img m) throws Exception {
        final Gray g = new Gray(m.w() / 4, m.h() / 4);
        strips(g.h * 4, new Strip() { @Override public void run(int y0, int y1) {
            int w = m.w();
            int[] b = new int[w * (y1 - y0)];
            m.get(b, y0, y1 - y0);
            for (int y = y0; y < y1; y++) {
                int o = (y / 4) * g.w, i = (y - y0) * w;
                for (int x = 0; x < g.w * 4; x++) g.p[o + (x >> 2)] += luma(b[i + x]) / 16f;
            }
        } });
        return g;
    }

    static Gray half(Gray a) {
        Gray g = new Gray(a.w / 2, a.h / 2);
        for (int y = 0; y < g.h; y++) for (int x = 0; x < g.w; x++) {
            int i = 2 * y * a.w + 2 * x;
            g.p[y * g.w + x] = (a.p[i] + a.p[i + 1] + a.p[i + a.w] + a.p[i + a.w + 1]) / 4;
        }
        return g;
    }

    static Gray[] pyramid(Gray q) { Gray a = half(q), b = half(a); return new Gray[]{q, a, b, half(b)}; }

    /** Energia de detalhe fino na zona central. */
    static double sharpness(Gray g) {
        double s = 0;
        int n = 0;
        for (int y = g.h / 5; y < g.h * 4 / 5; y++) for (int x = g.w / 5; x < g.w * 4 / 5; x++) {
            int i = y * g.w + x;
            float v = 4 * g.p[i] - g.p[i - 1] - g.p[i + 1] - g.p[i - g.w] - g.p[i + g.w];
            s += v * v; n++;
        }
        return s / Math.max(1, n);
    }

    /** Transformação afim: coordenadas da referência para a outra foto, em píxeis do tamanho inteiro. */
    static double[] identity() { return new double[]{1, 0, 0, 0, 1, 0}; }

    static double[] compose(double[] outer, double[] inner) {
        return new double[]{
                outer[0] * inner[0] + outer[1] * inner[3], outer[0] * inner[1] + outer[1] * inner[4],
                outer[0] * inner[2] + outer[1] * inner[5] + outer[2],
                outer[3] * inner[0] + outer[4] * inner[3], outer[3] * inner[1] + outer[4] * inner[4],
                outer[3] * inner[2] + outer[4] * inner[5] + outer[5]};
    }

    /** O centro do píxel x num nível reduzido por k fica em (x + 0,5)k - 0,5 no tamanho inteiro. */
    static double up(double v, double k) { return (v + 0.5) * k - 0.5; }
    static double down(double v, double k) { return (v + 0.5) / k - 0.5; }

    static double[] align(Img refImg, Gray[] ref, Img curImg, Gray[] cur) {
        // acerto final com as fotos inteiras
        return refine(patches(refImg), patches(curImg), refImg.w(), refImg.h(), 1, 64, 4, 12, coarse(ref, cur));
    }

    /**
     * Alinhamento quando parte grande da cena se mexe toda para o mesmo lado, como um rio: experimenta também a partir
     * da posição da foto anterior, e fica com o que acerta em mais zonas da imagem.
     */
    static double[] align(Img refImg, Gray[] ref, Img curImg, Gray[] cur, double[] guess) {
        double[] a = coarse(ref, cur), b = blocks(ref, cur, guess, 4);
        double[] best = agree(ref[0], cur[0], b) <= agree(ref[0], cur[0], a) * 1.02 ? b : a;
        return refine(patches(refImg), patches(curImg), refImg.w(), refImg.h(), 1, 64, 4, 12, best);
    }

    /** Diferença típica entre zonas correspondentes: a mediana não liga ao que se mexe em menos de metade da foto. */
    static double agree(Gray a, Gray b, double[] t) {
        int cols = 16, rows = 12, k = 0;
        double[] all = new double[cols * rows];
        for (int j = 0; j < rows; j++) for (int i = 0; i < cols; i++) {
            int x0 = a.w * i / cols, x1 = a.w * (i + 1) / cols, y0 = a.h * j / rows, y1 = a.h * (j + 1) / rows, n = 0;
            double s = 0, m = 0;
            for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
                double fx = up(x, 4), fy = up(y, 4);
                double qx = down(t[0] * fx + t[1] * fy + t[2], 4), qy = down(t[3] * fx + t[4] * fy + t[5], 4);
                int px = (int) Math.floor(qx), py = (int) Math.floor(qy), q = py * b.w + px;
                if (px < 0 || py < 0 || px >= b.w - 1 || py >= b.h - 1) continue;
                float u = (float) (qx - px), v = (float) (qy - py), d = a.p[y * a.w + x] - ((b.p[q] * (1 - u) + b.p[q + 1] * u) * (1 - v) + (b.p[q + b.w] * (1 - u) + b.p[q + b.w + 1] * u) * v);
                s += d * d; m += d; n++;
            }
            if (n > 20) all[k++] = s / n - (m / n) * (m / n);
        }
        if (k == 0) return Double.MAX_VALUE;
        Arrays.sort(all, 0, k);
        return all[k / 2];
    }

    /** Alinhamento só com as pirâmides (de 1/32 a 1/4 do tamanho). */
    static double[] coarse(Gray[] ref, Gray[] cur) {
        double[] t = identity();
        // 1. deslocamento global, na versão mais pequena
        Gray a = ref[3], b = cur[3];
        int range = Math.min(14, a.w / 5);
        double best = Double.MAX_VALUE;
        int bx = 0, by = 0;
        for (int dy = -range; dy <= range; dy++) for (int dx = -range; dx <= range; dx++) {
            double s = 0, m = 0; int n = 0;
            for (int y = Math.max(0, -dy); y < Math.min(a.h, a.h - dy); y++)
                for (int x = Math.max(0, -dx); x < Math.min(a.w, a.w - dx); x++) {
                    float d = a.p[y * a.w + x] - b.p[(y + dy) * b.w + x + dx];
                    s += d * d; m += d; n++;
                }
            if (n == 0) continue;
            double v = s / n - (m / n) * (m / n) + 0.0005 * (dx * dx + dy * dy);
            if (v < best) { best = v; bx = dx; by = dy; }
        }
        t[2] = bx * 32; t[5] = by * 32;
        return blocks(ref, cur, t, 1);
    }

    /** Blocos, cada vez com mais detalhe, a partir de uma posição aproximada. */
    private static double[] blocks(Gray[] ref, Gray[] cur, double[] t, int least) {
        int[] tile = {32, 32, 24}, search = {2, 3, 3};
        // least: níveis tão pequenos que só levam uns blocos decidem mal quando algo grande se mexe.
        for (int l = 2; l >= 0; l--) if (ref[l].w >= least * tile[l]) t = refine(patches(ref[l]), patches(cur[l]), ref[l].w, ref[l].h, 4 << l, tile[l], search[l], l == 0 ? 20 : 14, t);
        return t;
    }

    interface Patches { void get(float[] out, int x, int y, int w, int h); }

    static Patches patches(final Gray g) {
        return new Patches() { @Override public void get(float[] o, int x, int y, int w, int h) {
            for (int r = 0; r < h; r++) System.arraycopy(g.p, (y + r) * g.w + x, o, r * w, w);
        } };
    }

    private static Patches patches(final Img m) {
        return new Patches() {
            private int[] rows = new int[0];
            private int have = -1, count;
            @Override public void get(float[] o, int x, int y, int w, int h) {
                int iw = m.w();
                if (have < 0 || y < have || y + h > have + count) {
                    // margem, porque os blocos vizinhos pedem linhas quase iguais
                    have = Math.max(0, y - 24); count = Math.min(m.h(), y + h + 24) - have;
                    if (rows.length < count * iw) rows = new int[count * iw];
                    m.get(rows, have, count);
                }
                for (int r = 0; r < h; r++) for (int c = 0; c < w; c++) o[r * w + c] = luma(rows[(y - have + r) * iw + x + c]);
            }
        };
    }

    static double[] refine(Patches ref, Patches cur, int w, int h, int k, int n, int r, int cols, double[] t) {
        int rowsN = Math.max(3, cols * h / w), m = n + 2 * r;
        float[] a = new float[n * n], b = new float[m * m];
        List<double[]> pts = new ArrayList<double[]>();
        double[] cost = new double[(2 * r + 1) * (2 * r + 1)];
        for (int j = 0; j < rowsN; j++) for (int i = 0; i < cols; i++) {
            int x = (int) ((w - n) * (i + 0.5) / cols), y = (int) ((h - n) * (j + 0.5) / rowsN);
            double cx = x + (n - 1) / 2.0, cy = y + (n - 1) / 2.0, fx = up(cx, k), fy = up(cy, k);
            double px = down(t[0] * fx + t[1] * fy + t[2], k), py = down(t[3] * fx + t[4] * fy + t[5], k);
            int ox = (int) Math.round(px - cx), oy = (int) Math.round(py - cy);
            if (x + ox - r < 0 || y + oy - r < 0 || x + ox + n + r > w || y + oy + n + r > h) continue;
            ref.get(a, x, y, n, n);
            double gx = 0, gy = 0;
            for (int q = 0; q < n - 1; q++) for (int c = 0; c < n - 1; c++) {
                float v = a[q * n + c], dx = a[q * n + c + 1] - v, dy = a[(q + 1) * n + c] - v;
                gx += dx * dx; gy += dy * dy;
            }
            double texture = Math.min(gx, gy) / (n * n);
            if (texture < 1.5) continue;
            cur.get(b, x + ox - r, y + oy - r, m, m);
            int bi = 0;
            for (int s = 0; s < cost.length; s++) {
                int dx = s % (2 * r + 1), dy = s / (2 * r + 1);
                double ss = 0, sm = 0;
                for (int q = 0; q < n; q++) {
                    int u = q * n, v = (q + dy) * m + dx;
                    for (int c = 0; c < n; c++) { float d = a[u + c] - b[v + c]; ss += d * d; sm += d; }
                }
                cost[s] = ss - sm * sm / (n * n);
                if (cost[s] < cost[bi]) bi = s;
            }
            int dx = bi % (2 * r + 1), dy = bi / (2 * r + 1), sw = 2 * r + 1;
            if (dx == 0 || dy == 0 || dx == 2 * r || dy == 2 * r) continue;
            double sx = dx + peak(cost[bi - 1], cost[bi], cost[bi + 1]), sy = dy + peak(cost[bi - sw], cost[bi], cost[bi + sw]);
            pts.add(new double[]{fx, fy, up(cx + ox - r + sx, k), up(cy + oy - r + sy, k), Math.min(1, texture / 30)});
        }
        double[] f = fit(pts, w * k / 2.0, h * k / 2.0, 0.35 * k);
        return f != null ? f : t;
    }

    static double peak(double l, double c, double r) {
        double d = l - 2 * c + r;
        return d <= 0 ? 0 : Math.max(-0.5, Math.min(0.5, 0.5 * (l - r) / d));
    }

    /** Mínimos quadrados robustos: blocos que não concordam (movimento na cena) perdem peso. */
    private static double[] fit(List<double[]> pts, double cx, double cy, double scale) {
        int n = pts.size();
        if (n < 5) return null;
        double[] rx = new double[n], ry = new double[n];
        for (int i = 0; i < n; i++) { rx[i] = pts.get(i)[2] - pts.get(i)[0]; ry[i] = pts.get(i)[3] - pts.get(i)[1]; }
        Arrays.sort(rx); Arrays.sort(ry);
        double[] t = {1, 0, rx[n / 2], 0, 1, ry[n / 2]};
        if (n < 14) return t;
        double loose = scale * 12;
        for (int it = 0; it < 12; it++) {
            double[][] m = new double[3][3];
            double[] vx = new double[3], vy = new double[3];
            double s = Math.max(scale, loose);
            loose *= 0.6;
            for (double[] p : pts) {
                double ex = t[0] * p[0] + t[1] * p[1] + t[2] - p[2], ey = t[3] * p[0] + t[4] * p[1] + t[5] - p[3];
                double w = p[4] / Math.pow(1 + (ex * ex + ey * ey) / (s * s), 2);
                double[] q = {(p[0] - cx) / cx, (p[1] - cy) / cx, 1};
                for (int i = 0; i < 3; i++) {
                    for (int j = 0; j < 3; j++) m[i][j] += w * q[i] * q[j];
                    vx[i] += w * q[i] * (p[2] - p[0]); vy[i] += w * q[i] * (p[3] - p[1]);
                }
            }
            // ligeira preferência por não deformar
            m[0][0] += 0.02; m[1][1] += 0.02; m[2][2] += 1e-6;
            double[] sx = solve(m, vx), sy = solve(m, vy);
            if (sx == null || sy == null) return t;
            t = new double[]{1 + sx[0] / cx, sx[1] / cx, sx[2] - sx[0] - sx[1] * cy / cx,
                    sy[0] / cx, 1 + sy[1] / cx, sy[2] - sy[0] - sy[1] * cy / cx};
        }
        return t;
    }

    private static double[] solve(double[][] m, double[] v) {
        double d = det(m);
        if (Math.abs(d) < 1e-12) return null;
        double[] o = new double[3];
        for (int c = 0; c < 3; c++) {
            double[][] k = {m[0].clone(), m[1].clone(), m[2].clone()};
            for (int r = 0; r < 3; r++) k[r][c] = v[r];
            o[c] = det(k) / d;
        }
        return o;
    }

    private static double det(double[][] m) {
        return m[0][0] * (m[1][1] * m[2][2] - m[1][2] * m[2][1]) - m[0][1] * (m[1][0] * m[2][2] - m[1][2] * m[2][0])
                + m[0][2] * (m[1][0] * m[2][1] - m[1][1] * m[2][0]);
    }

    // ---- reamostragem ----

    /** Linhas y0..y1 da referência lidas da foto alinhada. Alfa 0 = fora da foto. */
    static int[] warp(Img src, double[] t, int w, int y0, int y1) {
        int sw = src.w(), sh = src.h();
        int[] out = new int[w * (y1 - y0)];
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
        for (int c = 0; c < 4; c++) {
            double sy = t[3] * ((c & 1) * (w - 1)) + t[4] * (c < 2 ? y0 : y1 - 1) + t[5];
            lo = Math.min(lo, sy); hi = Math.max(hi, sy);
        }
        int r0 = Math.max(0, (int) Math.floor(lo) - 1), r1 = Math.min(sh, (int) Math.floor(hi) + 3);
        if (r1 - r0 < 2) return out;
        int[] s = new int[sw * (r1 - r0)];
        src.get(s, r0, r1 - r0);
        for (int y = y0; y < y1; y++) {
            double sx = t[1] * y + t[2], sy = t[4] * y + t[5];
            int o = (y - y0) * w;
            for (int x = 0; x < w; x++) {
                double ux = sx + t[0] * x, uy = sy + t[3] * x;
                int ix = (int) Math.floor(ux), iy = (int) Math.floor(uy);
                if (ix < 0 || iy < 0 || ix > sw - 2 || iy > sh - 2) {
                    if (ux < -0.5 || uy < -0.5 || ux > sw - 0.5 || uy > sh - 0.5) continue;
                    ix = Math.max(0, Math.min(sw - 2, ix)); iy = Math.max(0, Math.min(sh - 2, iy));
                }
                int fx = Math.max(0, Math.min(16, (int) ((ux - ix) * 16 + 0.5))), fy = Math.max(0, Math.min(16, (int) ((uy - iy) * 16 + 0.5)));
                int i = (iy - r0) * sw + ix;
                int a = s[i], b = s[i + 1], c = s[i + sw], d = s[i + sw + 1];
                int wa = (16 - fx) * (16 - fy), wb = fx * (16 - fy), wc = (16 - fx) * fy, wd = fx * fy;
                int rb = 0, g = (((a >> 8) & 255) * wa + ((b >> 8) & 255) * wb + ((c >> 8) & 255) * wc + ((d >> 8) & 255) * wd + 128) >> 8;
                int r = (((a >> 16) & 255) * wa + ((b >> 16) & 255) * wb + ((c >> 16) & 255) * wc + ((d >> 16) & 255) * wd + 128) >> 8;
                rb = ((a & 255) * wa + (b & 255) * wb + (c & 255) * wc + (d & 255) * wd + 128) >> 8;
                out[o + x] = 0xFF000000 | r << 16 | g << 8 | rb;
            }
        }
        return out;
    }

    /** Desvio do grão, pela mediana da segunda derivada diagonal (quase cega a contornos). */
    static float noise(Img m) {
        int w = m.w();
        int[] hist = new int[1024], b = new int[w * 3];
        int n = 0;
        for (int y = 2; y < m.h() - 3; y += Math.max(3, m.h() / 120)) {
            m.get(b, y, 3);
            for (int x = 1; x < w - 1; x += 3) {
                int v = 0;
                for (int j = 0; j < 3; j++) for (int i = -1; i <= 1; i++) {
                    int k = (j == 1 ? 2 : 1) * (i == 0 ? 2 : 1);
                    v += ((j + i + 1) % 2 == 0 ? k : -k) * luma(b[j * w + x + i]);
                }
                hist[Math.min(1023, Math.abs(v))]++; n++;
            }
        }
        int c = 0, i = 0;
        while (i < 1023 && (c += hist[i]) < n / 2) i++;
        return i / (0.6745f * 6f);
    }

    // ---- média de várias fotos ----

    /** Referência = a mais nítida. As zonas que se mexeram ficam só com a referência. */
    static Img average(final Source src) throws Exception {
        int n = src.count(), refI = 0;
        final Gray[][] pyr = new Gray[n][];
        double[] sharp = new double[n];
        for (int i = 0; i < n; i++) {
            Img m = src.open(i);
            Gray q = quarter(m);
            src.close(m);
            sharp[i] = sharpness(q);
            pyr[i] = pyramid(q);
            if (sharp[i] > sharp[refI]) refI = i;
            src.progress(0.3f * (i + 1) / n);
        }
        final Img ref = src.open(refI);
        final int w = ref.w(), h = ref.h();
        final char[][] acc = {new char[w * h], new char[w * h], new char[w * h], new char[w * h]};
        final float sigma = noise(ref), t1 = 2f + 0.7f * sigma, t2 = 2 * t1 + 2;
        strips(h, new Strip() { @Override public void run(int y0, int y1) {
            int[] b = new int[w * (y1 - y0)];
            ref.get(b, y0, y1 - y0);
            for (int i = 0, o = y0 * w; i < b.length; i++, o++) add(acc, o, b[i], 16);
        } });
        int used = 1;
        for (int i = 0; i < n; i++) {
            if (i != refI && sharp[i] > 0.45 * sharp[refI]) {
                final Img cur = src.open(i);
                final double[] t = align(ref, pyr[refI], cur, pyr[i]);
                strips(h, new Strip() { @Override public void run(int y0, int y1) { addAligned(acc, ref, cur, t, w, h, y0, y1, t1, t2); } });
                src.close(cur);
                used++;
            }
            pyr[i] = i == refI ? pyr[i] : null;
            src.progress(0.3f + 0.6f * (i + 1) / n);
        }
        src.close(ref);
        final Img out = src.create(w, h);
        finish(acc, out, w, h, used >= 4 ? 0.45f : 0);
        src.progress(1);
        return out;
    }

    private static void add(char[][] acc, int o, int c, int k) {
        acc[0][o] += ((c >> 16) & 255) * k; acc[1][o] += ((c >> 8) & 255) * k; acc[2][o] += (c & 255) * k; acc[3][o] += k;
    }

    private static final int CELL = 8;

    private static void addAligned(char[][] acc, Img ref, Img cur, double[] t, int w, int h, int y0, int y1, float t1, float t2) {
        int a0 = Math.max(0, y0 - 2 * CELL), a1 = Math.min(h, y1 + 2 * CELL), rows = a1 - a0;
        int[] r = new int[w * rows], c = warp(cur, t, w, a0, a1);
        ref.get(r, a0, rows);
        int gw = (w + CELL - 1) / CELL, gh = (rows + CELL - 1) / CELL;
        float[] weight = new float[gw * gh];
        for (int gy = 0; gy < gh; gy++) for (int gx = 0; gx < gw; gx++) {
            float worst = 0;
            boolean missing = false;
            for (int q = 0; q < 4; q++) {
                int x = gx * CELL + (q & 1) * 4, y = gy * CELL + (q >> 1) * 4, n = 0, dr = 0, dg = 0, db = 0;
                for (int j = y; j < Math.min(rows, y + 4); j++) for (int i = x; i < Math.min(w, x + 4); i++) {
                    int p = r[j * w + i], s = c[j * w + i];
                    if (s == 0) { missing = true; continue; }
                    dr += ((p >> 16) & 255) - ((s >> 16) & 255); dg += ((p >> 8) & 255) - ((s >> 8) & 255); db += (p & 255) - (s & 255); n++;
                }
                if (n > 0) worst = Math.max(worst, Math.max(Math.abs(dg), Math.max(Math.abs(dr), Math.abs(db)) * 0.7f) / n);
            }
            weight[gy * gw + gx] = missing ? 0 : Optics.clamp((t2 - worst) / (t2 - t1), 0, 1);
        }
        weight = erode(weight, gw, gh);
        for (int y = y0; y < y1; y++) {
            int o = y * w, i = (y - a0) * w;
            for (int x = 0; x < w; x++) {
                int s = c[i + x];
                if (s == 0) continue;
                int k = (int) (16 * sample(weight, gw, gh, (x + 0.5f) / CELL - 0.5f, (y - a0 + 0.5f) / CELL - 0.5f) + 0.5f);
                if (k > 0) add(acc, o + x, s, k);
            }
        }
    }

    /** Uma célula com movimento contagia as vizinhas, para o contorno não ficar roído. */
    private static float[] erode(float[] g, int gw, int gh) {
        float[] o = new float[g.length];
        for (int y = 0; y < gh; y++) for (int x = 0; x < gw; x++) {
            float m = 1;
            for (int j = Math.max(0, y - 1); j <= Math.min(gh - 1, y + 1); j++)
                for (int i = Math.max(0, x - 1); i <= Math.min(gw - 1, x + 1); i++) m = Math.min(m, g[j * gw + i]);
            o[y * gw + x] = m;
        }
        return o;
    }

    private static float sample(float[] g, int gw, int gh, float x, float y) {
        x = Math.max(0, Math.min(gw - 1, x)); y = Math.max(0, Math.min(gh - 1, y));
        int ix = Math.min((int) x, Math.max(0, gw - 2)), iy = Math.min((int) y, Math.max(0, gh - 2)), i = iy * gw + ix;
        int r = gw > 1 ? 1 : 0, d = gh > 1 ? gw : 0;
        float fx = x - ix, fy = y - iy;
        return (g[i] * (1 - fx) + g[i + r] * fx) * (1 - fy) + (g[i + d] * (1 - fx) + g[i + d + r] * fx) * fy;
    }

    /** Divide pelo peso e devolve um pouco da nitidez que a reamostragem tira. */
    private static void finish(final char[][] acc, final Img out, final int w, final int h, final float sharpen) throws Exception {
        strips(h, new Strip() { @Override public void run(int y0, int y1) {
            int a0 = Math.max(0, y0 - 1), a1 = Math.min(h, y1 + 1);
            int[] p = new int[w * (a1 - a0)], o = new int[w * (y1 - y0)];
            for (int i = 0, k = a0 * w; i < p.length; i++, k++) {
                int d = Math.max(1, acc[3][k]);
                p[i] = 0xFF000000 | (acc[0][k] + d / 2) / d << 16 | (acc[1][k] + d / 2) / d << 8 | (acc[2][k] + d / 2) / d;
            }
            for (int y = y0; y < y1; y++) for (int x = 0; x < w; x++) {
                int i = (y - a0) * w + x, c = p[i];
                if (sharpen > 0 && x > 0 && x < w - 1 && y > 0 && y < h - 1) {
                    int blur = 4 * luma(c) + 2 * (luma(p[i - 1]) + luma(p[i + 1]) + luma(p[i - w]) + luma(p[i + w]))
                            + luma(p[i - w - 1]) + luma(p[i - w + 1]) + luma(p[i + w - 1]) + luma(p[i + w + 1]);
                    int e = Math.round((luma(c) - blur / 16f) * sharpen);
                    c = 0xFF000000 | b8(((c >> 16) & 255) + e) << 16 | b8(((c >> 8) & 255) + e) << 8 | b8((c & 255) + e);
                }
                o[(y - y0) * w + x] = c;
            }
            out.set(o, y0, y1 - y0);
        } });
    }

    private static int b8(int v) { return v < 0 ? 0 : Math.min(255, v); }

    // ---- empilhamento de foco ----

    /** As fotos vêm por ordem de foco. De cada zona fica a foto em que ela está nítida. */
    static Img stack(final Source src) throws Exception {
        final int n = src.count();
        double[][] t = new double[n][];
        final float[][] sharp = new float[n][];
        Img prev = src.open(0);
        final int w = prev.w(), h = prev.h(), gw = (w + 3) / 4, gh = (h + 3) / 4;
        Gray[] prevPyr = pyramid(quarter(prev));
        t[0] = identity();
        for (int i = 0; i < n; i++) {
            Img cur = prev;
            if (i > 0) {
                cur = src.open(i);
                Gray[] pyr = pyramid(quarter(cur));
                t[i] = compose(align(prev, prevPyr, cur, pyr), t[i - 1]);
                src.close(prev);
                prev = cur; prevPyr = pyr;
            }
            sharp[i] = detail(cur, t[i], w, h, gw, gh);
            src.progress(0.6f * (i + 1) / n);
        }
        src.close(prev);

        // Pesos por zona: ganha a mais nítida, com transição suave.
        for (int k = 0; k < gw * gh; k++) {
            float max = 1e-3f;
            for (int i = 0; i < n; i++) max = Math.max(max, sharp[i][k]);
            for (int i = 0; i < n; i++) { float v = sharp[i][k] / max; v *= v; v *= v; v *= v; sharp[i][k] = v * v + 1e-6f; }
        }
        for (int i = 0; i < n; i++) sharp[i] = blur(sharp[i], gw, gh, 1);
        for (int k = 0; k < gw * gh; k++) {
            float sum = 0;
            for (int i = 0; i < n; i++) sum += sharp[i][k];
            for (int i = 0; i < n; i++) sharp[i][k] = sharp[i][k] / sum;
        }

        final char[][] acc = {new char[w * h], new char[w * h], new char[w * h], new char[w * h]};
        for (int i = 0; i < n; i++) {
            final Img cur = src.open(i);
            final double[] ti = t[i];
            final float[] g = sharp[i];
            strips(h, new Strip() { @Override public void run(int y0, int y1) {
                int[] c = warp(cur, ti, w, y0, y1);
                for (int y = y0; y < y1; y++) for (int x = 0; x < w; x++) {
                    int s = c[(y - y0) * w + x];
                    if (s == 0) continue;
                    int k = (int) (250 * sample(g, gw, gh, (x + 0.5f) / 4 - 0.5f, (y + 0.5f) / 4 - 0.5f));
                    if (k > 0) add(acc, y * w + x, s, k);
                }
            } });
            src.close(cur);
            src.progress(0.6f + 0.35f * (i + 1) / n);
        }
        final Img out = src.create(w, h);
        finish(acc, out, w, h, 0.25f);
        src.progress(1);
        return out;
    }

    /** Detalhe fino em blocos de 4×4, já nas coordenadas da referência. */
    private static float[] detail(final Img cur, final double[] t, final int w, final int h, final int gw, final int gh) throws Exception {
        final float[] g = new float[gw * gh];
        strips(h, new Strip() { @Override public void run(int y0, int y1) {
            int a0 = Math.max(0, y0 - 2), a1 = Math.min(h, y1 + 2);
            int[] c = warp(cur, t, w, a0, a1);
            for (int i = 0; i < c.length; i++) c[i] = c[i] == 0 ? -1 : luma(c[i]);
            for (int y = Math.max(2, y0); y < Math.min(h - 2, y1); y++) for (int x = 2; x < w - 2; x++) {
                int i = (y - a0) * w + x;
                if (c[i] < 0 || c[i - 2] < 0 || c[i + 2] < 0 || c[i - 2 * w] < 0 || c[i + 2 * w] < 0) continue;
                // dois passos: detalhe fino e médio, menos sensível ao grão
                int f = Math.abs(2 * c[i] - c[i - 1] - c[i + 1]) + Math.abs(2 * c[i] - c[i - w] - c[i + w]);
                int m = Math.abs(2 * c[i] - c[i - 2] - c[i + 2]) + Math.abs(2 * c[i] - c[i - 2 * w] - c[i + 2 * w]);
                g[(y / 4) * gw + x / 4] += f + m;
            }
        } });
        // Onde há pouca textura decide a vizinhança.
        float[] near = blur(g, gw, gh, 2), wide = blur(near, gw, gh, 12);
        for (int i = 0; i < near.length; i++) near[i] += 0.15f * wide[i];
        return near;
    }

    /** Média em caixa, duas passagens. */
    static float[] blur(float[] a, int w, int h, int r) { return blur(a, w, h, r, true); }
    /** Igual, com o nome a lembrar que aceita valores negativos. */
    static float[] blur2(float[] a, int w, int h, int r) { return blur(a, w, h, r, false); }

    private static float[] blur(float[] a, int w, int h, int r, boolean positive) {
        float[] b = new float[a.length], c = new float[a.length];
        for (int y = 0; y < h; y++) {
            float s = 0;
            for (int x = -r; x < w; x++) {
                if (x + r < w) s += a[y * w + x + r];
                if (x - r - 1 >= 0) s -= a[y * w + x - r - 1];
                if (x >= 0) b[y * w + x] = s / (Math.min(w - 1, x + r) - Math.max(0, x - r) + 1);
            }
        }
        // Por linhas e não por colunas: a memória agradece e o resultado é o mesmo.
        float[] s = new float[w];
        for (int y = -r; y < h; y++) {
            if (y + r < h) for (int x = 0, i = (y + r) * w; x < w; x++, i++) s[x] += b[i];
            if (y - r - 1 >= 0) for (int x = 0, i = (y - r - 1) * w; x < w; x++, i++) s[x] -= b[i];
            if (y < 0) continue;
            int n = Math.min(h - 1, y + r) - Math.max(0, y - r) + 1;
            for (int x = 0, i = y * w; x < w; x++, i++) { float v = s[x] / n; c[i] = positive ? Math.max(0, v) : v; }
        }
        return c;
    }
}
