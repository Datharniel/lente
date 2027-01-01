package io.github.datharniel.lente;

import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Random;

/**
 * Céu noturno num tripé. Durante minutos o céu roda e o chão não: faz-se uma junção a seguir as estrelas, outra com tudo
 * parado, e cada zona da foto fica com a que lhe serve. A rotação mede-se nas próprias estrelas.
 */
final class Stars {
    private Stars() {}

    /** Rotação da Terra, em radianos por segundo. */
    static final double TURN = 7.292115e-5;

    static final class Sky {
        /** Rotação do céu vista pela câmara, em radianos por segundo. */
        double[] omega;
        int stars;
        /** Erro típico em píxeis a meia resolução. */
        double error;
    }

    /** times = meio de cada foto, em segundos. Devolve null em sky.omega se não houver estrelas que cheguem. */
    static RawFusion.Linear merge(List<ShortBuffer> frames, double[] times, RawFusion.Meta m, Sky sky, final RawFusion.Progress progress) throws Exception {
        int n = frames.size(), ref = n / 2;
        Fusion.Gray[] g = new Fusion.Gray[n];
        if (times[n - 1] - times[0] > 20) m.hot = hot(Arrays.asList(frames.get(0), frames.get(ref), frames.get(n - 1)), m);
        List<double[]>[] found = lists(n);
        for (int i = 0; i < n; i++) { g[i] = RawFusion.gray(frames.get(i), m); found[i] = points(g[i]); if (i != ref && i != 0 && i != n - 1 && i != n / 4 && i != 3 * n / 4) g[i] = null; progress.at(0.15f * (i + 1) / n); }
        track(found, times, ref, m, sky);

        double[][] still = new double[n][];
        RawFusion.Flow[] none = new RawFusion.Flow[n];
        for (int i = 0; i < n; i++) { still[i] = new double[]{1, 0, 0, 0, 1, 0}; none[i] = flow(m, null, 0); }
        RawFusion.Linear ground = RawFusion.combine(frames, m, ref, g[ref], still, none, n, part(progress, 0.15f, 0.4f));
        if (sky.omega == null) return ground;
        RawFusion.Flow[] turn = new RawFusion.Flow[n];
        for (int i = 0; i < n; i++) turn[i] = flow(m, sky.omega, times[i] - times[ref]);
        RawFusion.Linear up = RawFusion.combine(frames, m, ref, g[ref], still, turn, n, part(progress, 0.4f, 0.65f));
        float[] mask = mask(g, turn, ref, m);
        blend(ground, up, mask, g[ref].w, g[ref].h, m);
        progress.at(0.72f);
        return ground;
    }

    @SuppressWarnings("unchecked")
    private static List<double[]>[] lists(int n) { return new List[n]; }

    private static RawFusion.Progress part(final RawFusion.Progress p, final float a, final float b) { return new RawFusion.Progress() { @Override public void at(float v) { p.at(a + (b - a) * Math.min(1, v)); } }; }

    /** Pontos demasiado claros no mesmo sítio do sensor em todas as fotos: são defeitos, as estrelas andam. */
    static BitSet hot(List<ShortBuffer> f, RawFusion.Meta m) {
        int w = m.w, h = m.h;
        BitSet all = new BitSet(w * h);
        short[][] row = new short[5][w];
        float limit = (m.white - m.black[0]) * (10 * (float) Math.sqrt(m.s * 0.02f + m.o) + 0.004f);
        for (int k = 0; k < f.size(); k++) {
            ShortBuffer b = f.get(k).duplicate();
            BitSet here = new BitSet(w * h);
            for (int y = 0; y < h; y++) {
                if (y + 2 < h) { b.position((y + 2) * w); b.get(row[(y + 2) % 5]); }
                if (y < 2) { b.position(y * w); b.get(row[y]); }
                if (y < 2 || y >= h - 2) continue;
                short[] a = row[(y - 2) % 5], c = row[y % 5], d = row[(y + 2) % 5];
                for (int x = 2; x < w - 2; x++) {
                    int v = c[x] & 0xFFFF;
                    if (k > 0 && !all.get(y * w + x)) continue;
                    int near = Math.max(Math.max(a[x] & 0xFFFF, d[x] & 0xFFFF), Math.max(c[x - 2] & 0xFFFF, c[x + 2] & 0xFFFF));
                    if (v > near + limit) here.set(y * w + x);
                }
            }
            all = here;
        }
        return all;
    }

    /** Pontos claros isolados a meia resolução: {x, y, força}. */
    static List<double[]> points(Fusion.Gray g) {
        int w = g.w, h = g.h;
        float[] soft = Fusion.blur2(g.p, w, h, 4), d = new float[w * h];
        for (int i = 0; i < d.length; i++) d[i] = g.p[i] - soft[i];
        float[] some = new float[d.length / 37];
        for (int i = 0; i < some.length; i++) some[i] = Math.abs(d[i * 37]);
        Arrays.sort(some);
        float sigma = some[some.length / 2] / 0.6745f + 1e-3f, limit = 5.5f * sigma;
        List<double[]> all = new ArrayList<double[]>();
        for (int y = 6; y < h - 6; y++) for (int x = 6; x < w - 6; x++) {
            int i = y * w + x;
            float v = d[i];
            if (v < limit) continue;
            boolean peak = true;
            for (int j = -2; j <= 2 && peak; j++) for (int k = -2; k <= 2; k++) if (d[i + j * w + k] > v || d[i + j * w + k] == v && (j < 0 || j == 0 && k < 0)) { peak = false; break; }
            if (!peak) continue;
            double s = 0, sx = 0, sy = 0;
            for (int j = -2; j <= 2; j++) for (int k = -2; k <= 2; k++) { double q = Math.max(0, d[i + j * w + k] - sigma); s += q; sx += q * k; sy += q * j; }
            all.add(new double[]{x + sx / s, y + sy / s, v});
        }
        java.util.Collections.sort(all, new java.util.Comparator<double[]>() { @Override public int compare(double[] a, double[] b) { return Double.compare(b[2], a[2]); } });
        return all.size() > 500 ? new ArrayList<double[]>(all.subList(0, 500)) : all;
    }

    // ---- óptica ----

    private static double[] optics(RawFusion.Meta m) {
        if (m.intrinsic != null) return new double[]{m.intrinsic[0], m.intrinsic[1], m.intrinsic[2], m.intrinsic[3]};
        double f = m.focal > 0 ? m.focal : m.w * 0.72;
        return new double[]{f, f, m.w / 2.0, m.h / 2.0};
    }

    private static double[] bend(RawFusion.Meta m, double u, double v) {
        float[] k = m.distortion;
        if (k == null) return new double[]{u, v};
        double r2 = u * u + v * v, q = 1 + r2 * (k[0] + r2 * (k[1] + r2 * k[2]));
        return new double[]{u * q + k[3] * 2 * u * v + k[4] * (r2 + 2 * u * u), v * q + k[4] * 2 * u * v + k[3] * (r2 + 2 * v * v)};
    }

    /** Direção de um píxel do sensor. */
    static double[] ray(RawFusion.Meta m, double x, double y) {
        double[] o = optics(m);
        double a = (x + 0.5 - o[2]) / o[0], b = (y + 0.5 - o[3]) / o[1], u = a, v = b;
        for (int i = 0; i < 8 && m.distortion != null; i++) { double[] q = bend(m, u, v); u += a - q[0]; v += b - q[1]; }
        double n = Math.sqrt(u * u + v * v + 1);
        return new double[]{u / n, v / n, 1 / n};
    }

    static double[] pixel(RawFusion.Meta m, double[] r) {
        double[] o = optics(m), q = bend(m, r[0] / r[2], r[1] / r[2]);
        return new double[]{q[0] * o[0] + o[2] - 0.5, q[1] * o[1] + o[3] - 0.5};
    }

    /** Para onde vai cada zona do sensor ao fim de dt segundos. */
    private static RawFusion.Flow flow(RawFusion.Meta m, double[] omega, double dt) {
        RawFusion.Flow f = new RawFusion.Flow();
        f.w = m.w / 64 + 1; f.h = m.h / 64 + 1;
        f.x = new float[f.w * f.h]; f.y = new float[f.w * f.h];
        if (omega == null || dt == 0) return f;
        double[] r = Panorama.exp(omega[0] * dt, omega[1] * dt, omega[2] * dt);
        for (int j = 0; j < f.h; j++) for (int i = 0; i < f.w; i++) {
            double[] a = ray(m, i * 64, j * 64), p = pixel(m, Panorama.apply(r, a[0], a[1], a[2]));
            f.x[j * f.w + i] = (float) (p[0] - i * 64); f.y[j * f.w + i] = (float) (p[1] - j * 64);
        }
        return f;
    }

    // ---- rotação do céu ----

    /** Segue cada ponto de foto em foto e procura a rotação única que explica o maior número deles. */
    static void track(List<double[]>[] found, double[] times, int ref, RawFusion.Meta m, Sky sky) {
        int n = found.length;
        double fh = optics(m)[0] / 2;
        List<double[]> tracks = new ArrayList<double[]>();   // {x da referência, y, dx/dt, dy/dt} a meia resolução
        List<double[][]> paths = new ArrayList<double[][]>();
        for (double[] s : found[ref]) {
            double[][] path = new double[n][];
            path[ref] = s;
            int have = 1;
            for (int way = -1; way <= 1; way += 2) {
                double x = s[0], y = s[1], vx = 0, vy = 0, t = times[ref];
                int seen = 0;
                for (int i = ref + way; i >= 0 && i < n; i += way) {
                    double dt = times[i] - t, px = x + vx * dt, py = y + vy * dt, reach = (seen < 2 ? TURN * 1.3 * fh * Math.abs(dt) : 0.4) + 0.8, best = reach * reach;
                    double[] hit = null;
                    for (double[] q : found[i]) { double ex = q[0] - px, ey = q[1] - py, e = ex * ex + ey * ey; if (e < best) { best = e; hit = q; } }
                    if (hit == null) continue;
                    path[i] = hit; have++; seen++;
                    vx = (hit[0] - s[0]) / (times[i] - times[ref]); vy = (hit[1] - s[1]) / (times[i] - times[ref]);
                    x = hit[0]; y = hit[1]; t = times[i];
                }
            }
            if (have < Math.max(3, n * 6 / 10)) continue;
            double st = 0, stt = 0, sx = 0, sy = 0, stx = 0, sty = 0;
            for (int i = 0; i < n; i++) if (path[i] != null) { double t = times[i] - times[ref]; st += t; stt += t * t; sx += path[i][0]; sy += path[i][1]; stx += t * path[i][0]; sty += t * path[i][1]; }
            double det = have * stt - st * st;
            if (det <= 0) continue;
            double vx = (have * stx - st * sx) / det, vy = (have * sty - st * sy) / det;
            tracks.add(new double[]{(sx - vx * st) / have, (sy - vy * st) / have, vx, vy});
            paths.add(path);
        }
        double span = times[n - 1] - times[0];
        List<Integer> moving = new ArrayList<Integer>();
        for (int i = 0; i < tracks.size(); i++) if (Math.hypot(tracks.get(i)[2], tracks.get(i)[3]) * span > 1.2) moving.add(i);
        if (moving.size() < 8) return;
        double[][] rays = new double[tracks.size()][];
        for (int i : moving) rays[i] = ray(m, 2 * tracks.get(i)[0] + 0.5, 2 * tracks.get(i)[1] + 0.5);
        Random r = new Random(1);
        double[] best = null;
        int most = 0;
        double limit = 1.0 / span + 0.004;   // um píxel a meia resolução ao fim de tudo
        for (int it = 0; it < 600; it++) {
            int a = moving.get(r.nextInt(moving.size())), b = moving.get(r.nextInt(moving.size()));
            if (a == b) continue;
            double[] w = solve(Arrays.asList(a, b), tracks, rays, m);
            if (w == null) continue;
            double size = Math.sqrt(w[0] * w[0] + w[1] * w[1] + w[2] * w[2]) / TURN;
            if (size < 0.8 || size > 1.2) continue;
            int in = 0;
            for (int i : moving) if (miss(w, tracks.get(i), rays[i], m) < limit) in++;
            if (in > most) { most = in; best = w; }
        }
        if (most < 8) return;
        for (int round = 0; round < 3; round++) {
            List<Integer> good = new ArrayList<Integer>();
            for (int i : moving) if (miss(best, tracks.get(i), rays[i], m) < limit) good.add(i);
            double[] w = solve(good, tracks, rays, m);
            if (w == null || good.size() < 8) break;
            best = w; most = good.size();
        }
        double size = Math.sqrt(best[0] * best[0] + best[1] * best[1] + best[2] * best[2]) / TURN, s = 0;
        int c = 0;
        if (size < 0.85 || size > 1.15) return;
        for (int i : moving) { double e = miss(best, tracks.get(i), rays[i], m); if (e < limit) { s += e * span / 2; c++; } }
        sky.omega = best; sky.stars = most; sky.error = s / Math.max(1, c);
    }

    /** Velocidade prevista menos a medida, em píxeis a meia resolução por segundo. */
    private static double miss(double[] w, double[] t, double[] r, RawFusion.Meta m) {
        double dt = 20;
        double[] p = pixel(m, Panorama.apply(Panorama.exp(w[0] * dt, w[1] * dt, w[2] * dt), r[0], r[1], r[2]));
        return Math.hypot((p[0] - 2 * t[0] - 0.5) / 2 / dt - t[2], (p[1] - 2 * t[1] - 0.5) / 2 / dt - t[3]);
    }

    /** Mínimos quadrados: d(direção)/dt = ω × direção. */
    private static double[] solve(List<Integer> use, List<double[]> tracks, double[][] rays, RawFusion.Meta m) {
        double[][] a = new double[3][4];
        for (int i : use) {
            double[] t = tracks.get(i), r = rays[i], q = ray(m, 2 * (t[0] + 20 * t[2]) + 0.5, 2 * (t[1] + 20 * t[3]) + 0.5);
            double[] v = {(q[0] - r[0]) / 20, (q[1] - r[1]) / 20, (q[2] - r[2]) / 20};
            double[][] j = {{0, r[2], -r[1]}, {-r[2], 0, r[0]}, {r[1], -r[0], 0}};
            for (int row = 0; row < 3; row++) for (int x = 0; x < 3; x++) { for (int y = 0; y < 3; y++) a[x][y] += j[row][x] * j[row][y]; a[x][3] += j[row][x] * v[row]; }
        }
        for (int c = 0; c < 3; c++) {
            int p = c;
            for (int i = c + 1; i < 3; i++) if (Math.abs(a[i][c]) > Math.abs(a[p][c])) p = i;
            double[] s = a[c]; a[c] = a[p]; a[p] = s;
            if (Math.abs(a[c][c]) < 1e-9) return null;
            for (int i = 0; i < 3; i++) if (i != c) { double k = a[i][c] / a[c][c]; for (int y = c; y < 4; y++) a[i][y] -= k * a[c][y]; }
        }
        return new double[]{a[0][3] / a[0][0], a[1][3] / a[1][1], a[2][3] / a[2][2]};
    }

    // ---- céu ou chão ----

    /** 1 = céu. Cada zona fica com a explicação que melhor prevê as outras fotos; onde não há nada para ver, a dos vizinhos. */
    static float[] mask(Fusion.Gray[] g, RawFusion.Flow[] turn, int ref, RawFusion.Meta m) {
        final Fusion.Gray a = g[ref];
        final int w = a.w, h = a.h, n = w * h;
        float[] still = new float[n], moved = new float[n];
        int used = 0;
        for (int i = 0; i < g.length; i++) {
            if (i == ref || g[i] == null) continue;
            used++;
            RawFusion.Flow f = turn[i];
            float[] c = g[i].p;
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int k = y * w + x;
                float d = a.p[k] - c[k];
                still[k] += d * d;
                float gx = Math.min(f.w - 1.001f, x / 32f), gy = Math.min(f.h - 1.001f, y / 32f);
                int ix = (int) gx, iy = (int) gy, q = iy * f.w + ix;
                float u = gx - ix, v = gy - iy, w0 = (1 - u) * (1 - v), w1 = u * (1 - v), w2 = (1 - u) * v, w3 = u * v;
                float px = x + (f.x[q] * w0 + f.x[q + 1] * w1 + f.x[q + f.w] * w2 + f.x[q + f.w + 1] * w3) / 2, py = y + (f.y[q] * w0 + f.y[q + 1] * w1 + f.y[q + f.w] * w2 + f.y[q + f.w + 1] * w3) / 2;
                int jx = (int) Math.floor(px), jy = (int) Math.floor(py);
                if (jx < 0 || jy < 0 || jx >= w - 1 || jy >= h - 1) { moved[k] += d * d; continue; }
                float s = px - jx, t = py - jy;
                int o = jy * w + jx;
                // A interpolação alisa o grão: compensa-se, para não parecer melhor do que é.
                float keep = (s * s + (1 - s) * (1 - s)) * (t * t + (1 - t) * (1 - t));
                d = a.p[k] - ((c[o] * (1 - s) + c[o + 1] * s) * (1 - t) + (c[o + w] * (1 - s) + c[o + w + 1] * s) * t);
                moved[k] += d * d + (1 - keep) * 255f * 255 * m.s / 16;
            }
        }
        float noise = 2 * 255f * 255 * m.s / 16 * Math.max(1, used) * 0.35f;
        still = Fusion.blur2(still, w, h, 3); moved = Fusion.blur2(moved, w, h, 3);
        float[] l = new float[n], sure = new float[n];
        for (int i = 0; i < n; i++) {
            float d = still[i] - moved[i], c = Math.max(0, Math.abs(d) - noise) / (noise * 2);
            sure[i] = Math.min(1, c);
            l[i] = Math.signum(d) * sure[i];
        }
        float[] out = null;
        for (int r : new int[]{90, 30, 10, 4}) {
            float[] a1 = Fusion.blur2(l, w, h, r), b1 = Fusion.blur2(sure, w, h, r);
            if (out == null) { out = new float[n]; for (int i = 0; i < n; i++) out[i] = a1[i] / (b1[i] + 1e-4f); }
            else for (int i = 0; i < n; i++) { float k = Math.min(1, b1[i] * 6); out[i] += (a1[i] / (b1[i] + 1e-4f) - out[i]) * k; }
        }
        out = Fusion.blur2(out, w, h, 2);
        for (int i = 0; i < n; i++) { float t = Optics.clamp(out[i] / 0.7f + 0.5f, 0, 1); out[i] = t * t * (3 - 2 * t); }
        return out;
    }

    private static void blend(final RawFusion.Linear a, final RawFusion.Linear b, final float[] mask, final int mw, final int mh, final RawFusion.Meta m) throws Exception {
        final int gw = (a.w + 1) / 2;
        Fusion.strips(a.h, new Fusion.Strip() { @Override public void run(int y0, int y1) {
            float[] p = new float[2], q = new float[2];
            for (int y = y0; y < y1; y++) for (int x = 0; x < a.w; x += 16) {
                // A máscara está nas coordenadas do sensor; a distorção varia tão devagar que chega um ponto em 16.
                RawFusion.toSensor(m, a.w, a.h, x, y, p); RawFusion.toSensor(m, a.w, a.h, x + 16, y, q);
                for (int i = 0; i < 16 && x + i < a.w; i++) {
                    float sx = (p[0] + (q[0] - p[0]) * i / 16) / 2, sy = (p[1] + (q[1] - p[1]) * i / 16) / 2;
                    float k = mask[Math.max(0, Math.min(mh - 1, Math.round(sy))) * mw + Math.max(0, Math.min(mw - 1, Math.round(sx)))];
                    int o = y * a.w + x + i;
                    a.r[o] += (b.r[o] - a.r[o]) * k; a.g[o] += (b.g[o] - a.g[o]) * k; a.b[o] += (b.b[o] - a.b[o]) * k;
                    if ((o & 1) == (y * a.w & 1) && (y & 1) == 0) { int z = y / 2 * gw + (x + i) / 2; a.grain[z] = (byte) Math.round((a.grain[z] & 255) * (1 - k) + (b.grain[z] & 255) * k); }
                }
            }
        } });
        b.r = b.g = b.b = null;
    }
}
