package io.github.datharniel.lente;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Junta fotos tiradas a rodar o telemóvel numa panorâmica cilíndrica, na horizontal ou na vertical.
 * O giroscópio dá a posição aproximada de cada foto; as imagens acertam-na ao píxel. Java puro, para se medir fora do
 * telemóvel. Coordenadas da câmara: x para a direita da imagem, y para baixo, z em frente. Mundo: z para cima.
 */
final class Panorama {
    private Panorama() {}

    static final class Result {
        int w, h;
        int[] px;
        /** A panorâmica foi de baixo para cima: a imagem está deitada e precisa de EXIF 6. */
        boolean vertical;
        int used;
        double degrees, focal, error;
        /** Posições finais, câmara para panorâmica, pela ordem das fotos. */
        double[][] r;
    }

    interface Progress { void at(float p); }

    /** A câmara que tira as fotos: píxeis na orientação do sensor, sem rodar. */
    static final class Camera {
        int w, h;
        /** Distância focal em píxeis das fotos. */
        double focal;
        /** Dos eixos da câmara para os do telemóvel (x direita, y cima, z para quem olha o ecrã). */
        double[] toDevice;
        /** Do carimbo de tempo da foto para o meio da exposição, no relógio dos sensores. */
        long shift;
        double exposure;
        /** Rotação EXIF de uma foto solta. */
        int exif;
        String name;
    }

    /** sensor = graus que a imagem roda para a direita até ficar direita com o telemóvel ao alto. */
    static double[] toDevice(int sensor, boolean front) {
        double a = Math.toRadians(sensor), c = Math.cos(a), s = Math.sin(a), m = front ? -1 : 1;
        return new double[]{m * c, -m * s, 0, -s, -c, 0, 0, 0, -m};
    }

    private static final int MAX_WIDTH = 20000;

    // ---- matrizes 3×3, por linhas ----

    static double[] mul(double[] a, double[] b) {
        double[] o = new double[9];
        for (int r = 0; r < 3; r++) for (int c = 0; c < 3; c++) o[3 * r + c] = a[3 * r] * b[c] + a[3 * r + 1] * b[3 + c] + a[3 * r + 2] * b[6 + c];
        return o;
    }
    static double[] transpose(double[] a) { return new double[]{a[0], a[3], a[6], a[1], a[4], a[7], a[2], a[5], a[8]}; }
    static double[] apply(double[] a, double x, double y, double z) {
        return new double[]{a[0] * x + a[1] * y + a[2] * z, a[3] * x + a[4] * y + a[5] * z, a[6] * x + a[7] * y + a[8] * z};
    }
    static double[] exp(double x, double y, double z) {
        double t = Math.sqrt(x * x + y * y + z * z), a = t < 1e-9 ? 1 : Math.sin(t) / t, b = t < 1e-9 ? 0.5 : (1 - Math.cos(t)) / (t * t);
        return new double[]{1 - b * (y * y + z * z), b * x * y - a * z, b * x * z + a * y, b * x * y + a * z, 1 - b * (x * x + z * z), b * y * z - a * x,
                b * x * z - a * y, b * y * z + a * x, 1 - b * (x * x + y * y)};
    }
    private static double[] cross(double[] a, double[] b) { return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]}; }
    private static double dot(double[] a, double[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
    private static double[] unit(double[] a) { double n = Math.sqrt(dot(a, a)); return n < 1e-12 ? a : new double[]{a[0] / n, a[1] / n, a[2] / n}; }

    /** Do mundo para a panorâmica: linhas = início, sentido da direita, eixo. */
    static double[] basis(double[][] r, boolean[] vertical) {
        int n = r.length;
        double[][] f = new double[n][];
        for (int i = 0; i < n; i++) f[i] = apply(r[i], 0, 0, 1);
        double[] up = {0, 0, 1}, turn = {0, 0, 0};
        for (int i = 1; i < n; i++) { double[] c = cross(f[i - 1], f[i]); for (int k = 0; k < 3; k++) turn[k] += c[k]; }
        double flat = Math.sqrt(turn[0] * turn[0] + turn[1] * turn[1]);
        // Apontar para cima ou para baixo também inclina o eixo de uma volta horizontal: compara-se com essa inclinação.
        double el = 0;
        for (double[] v : f) el += Math.asin(Math.max(-1, Math.min(1, v[2]))) / n;
        vertical[0] = flat > Math.abs(turn[2]) * (1 + 2 * Math.abs(Math.tan(el)));
        double[] axis = up;
        if (vertical[0]) {
            axis = unit(new double[]{turn[0], turn[1], 0});
            double[] h = Math.abs(f[0][2]) < Math.abs(f[n - 1][2]) ? f[0] : f[n - 1];
            if (dot(axis, cross(new double[]{h[0], h[1], 0}, up)) < 0) axis = new double[]{-axis[0], -axis[1], 0};
        }
        double[] m = f[n / 2];
        double k = dot(m, axis);
        double[] e1 = unit(new double[]{m[0] - k * axis[0], m[1] - k * axis[1], m[2] - k * axis[2]}), e2 = cross(e1, axis);
        return new double[]{e1[0], e1[1], e1[2], e2[0], e2[1], e2[2], axis[0], axis[1], axis[2]};
    }

    // ---- acerto das posições ----

    /** Ponto de uma foto e o mesmo ponto noutra, em píxeis a contar do centro. */
    private static final class Match { int i, j; double px, py, qx, qy, w; }

    private static void match(Fusion.Gray a, Fusion.Gray b, double f, double k, double[] ra, double[] rb, int i, int j, int radius, List<Match> out) {
        // f e posições no tamanho de trabalho; k = redução deste nível da pirâmide
        double[] h = mul(transpose(rb), ra);
        int n = 20, m = n + 2 * radius, side = 2 * radius + 1, cols = 9, rows = 9;
        float[] pa = new float[n * n], pb = new float[m * m];
        double[] cost = new double[side * side];
        double fk = f / k, ax = a.w / 2.0, ay = a.h / 2.0;
        for (int gy = 0; gy < rows; gy++) for (int gx = 0; gx < cols; gx++) {
            int x0 = (int) ((a.w - n) * (gx + 0.5) / cols), y0 = (int) ((a.h - n) * (gy + 0.5) / rows);
            double gxx = 0, gyy = 0;
            for (int y = 0; y < n; y++) System.arraycopy(a.p, (y0 + y) * a.w + x0, pa, y * n, n);
            for (int y = 0; y < n - 1; y++) for (int x = 0; x < n - 1; x++) { float v = pa[y * n + x], dx = pa[y * n + x + 1] - v, dy = pa[(y + 1) * n + x] - v; gxx += dx * dx; gyy += dy * dy; }
            double texture = Math.min(gxx, gyy) / (n * n);
            if (texture < 1.2) continue;
            boolean inside = true;
            for (int y = 0; y < m && inside; y++) for (int x = 0; x < m; x++) {
                double u = (x0 + x - radius + 0.5 - ax) / fk, v = (y0 + y - radius + 0.5 - ay) / fk;
                double z = h[6] * u + h[7] * v + h[8];
                double qx = fk * (h[0] * u + h[1] * v + h[2]) / z + b.w / 2.0 - 0.5, qy = fk * (h[3] * u + h[4] * v + h[5]) / z + b.h / 2.0 - 0.5;
                int ix = (int) Math.floor(qx), iy = (int) Math.floor(qy);
                if (z < 0.1 || ix < 0 || iy < 0 || ix > b.w - 2 || iy > b.h - 2) { inside = false; break; }
                float s = (float) (qx - ix), t = (float) (qy - iy);
                int o = iy * b.w + ix;
                pb[y * m + x] = (b.p[o] * (1 - s) + b.p[o + 1] * s) * (1 - t) + (b.p[o + b.w] * (1 - s) + b.p[o + b.w + 1] * s) * t;
            }
            if (!inside) continue;
            int best = 0;
            for (int s = 0; s < cost.length; s++) {
                int dx = s % side, dy = s / side;
                double ss = 0, sm = 0;
                for (int y = 0; y < n; y++) for (int x = 0, u = y * n, v = (y + dy) * m + dx; x < n; x++) { float d = pa[u + x] - pb[v + x]; ss += d * d; sm += d; }
                cost[s] = ss - sm * sm / (n * n);
                if (cost[s] < cost[best]) best = s;
            }
            int dx = best % side, dy = best / side;
            if (dx == 0 || dy == 0 || dx == side - 1 || dy == side - 1) continue;
            double sx = dx - radius + Fusion.peak(cost[best - 1], cost[best], cost[best + 1]), sy = dy - radius + Fusion.peak(cost[best - side], cost[best], cost[best + side]);
            Match q = new Match();
            q.i = i; q.j = j;
            q.px = (x0 + n / 2.0 - ax) * k; q.py = (y0 + n / 2.0 - ay) * k;
            double u = (q.px / k + sx) / fk, v = (q.py / k + sy) / fk, z = h[6] * u + h[7] * v + h[8];
            q.qx = f * (h[0] * u + h[1] * v + h[2]) / z; q.qy = f * (h[3] * u + h[4] * v + h[5]) / z;
            q.w = Math.min(1, texture / 20) * Math.max(0.05, 1 - cost[best] / (n * n * Math.max(4, texture * 4)));
            out.add(q);
        }
    }

    /** Pequenas rotações que fazem coincidir os pares; devolve o erro típico em píxeis. */
    private static double solve(List<Match> m, double[][] r, double f, double trust) {
        int n = r.length, d = 3 * n;
        double scale = 12;
        double err = 0;
        for (int it = 0; it < 14; it++) {
            double[][] a = new double[d][d + 1];
            // O giroscópio puxa de leve: segura o horizonte e as fotos sem nada que as ligue.
            for (int i = 0; i < d; i++) a[i][i] = trust;
            double se = 0, sw = 0;
            for (Match q : m) {
                double[] u = unit(apply(r[q.i], q.px / f, q.py / f, 1)), v = unit(apply(r[q.j], q.qx / f, q.qy / f, 1));
                double ex = (u[0] - v[0]) * f, ey = (u[1] - v[1]) * f, ez = (u[2] - v[2]) * f, e2 = ex * ex + ey * ey + ez * ez;
                double w = q.w / Math.pow(1 + e2 / (scale * scale), 2);
                se += w * e2; sw += w;
                // e + [−u]× ωi − [−v]× ωj = 0, com ω × u = −[u]× ω
                double[][] ji = {{0, u[2], -u[1]}, {-u[2], 0, u[0]}, {u[1], -u[0], 0}}, jj = {{0, -v[2], v[1]}, {v[2], 0, -v[0]}, {-v[1], v[0], 0}};
                double[] e = {ex / f, ey / f, ez / f};
                int oi = 3 * q.i, oj = 3 * q.j;
                for (int row = 0; row < 3; row++) for (int x = 0; x < 3; x++) {
                    double gi = ji[row][x] * w, gj = jj[row][x] * w;
                    for (int y = 0; y < 3; y++) { a[oi + x][oi + y] += gi * ji[row][y]; a[oi + x][oj + y] += gi * jj[row][y]; a[oj + x][oi + y] += gj * ji[row][y]; a[oj + x][oj + y] += gj * jj[row][y]; }
                    a[oi + x][d] -= gi * e[row]; a[oj + x][d] -= gj * e[row];
                }
            }
            err = sw > 0 ? Math.sqrt(se / sw) : 0;
            double[] x = gauss(a);
            for (int i = 0; i < n; i++) r[i] = mul(exp(x[3 * i], x[3 * i + 1], x[3 * i + 2]), r[i]);
            scale = Math.max(1.5, scale * 0.7);
        }
        return err;
    }

    private static double[] gauss(double[][] a) {
        int n = a.length;
        for (int c = 0; c < n; c++) {
            int p = c;
            for (int i = c + 1; i < n; i++) if (Math.abs(a[i][c]) > Math.abs(a[p][c])) p = i;
            double[] t = a[c]; a[c] = a[p]; a[p] = t;
            if (Math.abs(a[c][c]) < 1e-14) continue;
            for (int i = c + 1; i < n; i++) {
                double k = a[i][c] / a[c][c];
                if (k != 0) for (int j = c; j <= n; j++) a[i][j] -= k * a[c][j];
            }
        }
        double[] x = new double[n];
        for (int i = n - 1; i >= 0; i--) {
            double s = a[i][n];
            for (int j = i + 1; j < n; j++) s -= a[i][j] * x[j];
            x[i] = Math.abs(a[i][i]) < 1e-14 ? 0 : s / a[i][i];
        }
        return x;
    }

    // ---- junção ----

    /** focal em píxeis das fotos que src abre; r = posição de cada foto, câmara para mundo. */
    static Result stitch(final Fusion.Source src, double focal, double[][] r, int maxPixels, final Progress progress) throws Exception {
        final int n = src.count();
        boolean[] vertical = new boolean[1];
        double[] base = basis(r, vertical);
        final double[][] p = new double[n][];
        for (int i = 0; i < n; i++) p[i] = mul(base, r[i]);

        // 1. pirâmides em cinzento
        Fusion.Gray[][] g = new Fusion.Gray[n][];
        int fw = 0, fh = 0;
        for (int i = 0; i < n; i++) {
            Fusion.Img m = src.open(i);
            fw = m.w(); fh = m.h();
            g[i] = Fusion.pyramid(Fusion.quarter(m));
            g[i][3] = null;
            src.close(m);
            progress.at(0.3f * (i + 1) / n);
        }
        // 2. pares que se sobrepõem
        double reach = 0.72 * 2 * Math.atan(Math.min(fw, fh) / 2.0 / focal);
        double[][] gyro = new double[n][];
        for (int i = 0; i < n; i++) gyro[i] = p[i].clone();
        double error = 0;
        for (int level = 2; level >= 0; level--) {
            List<Match> all = new ArrayList<Match>();
            for (int i = 0; i < n; i++) for (int j = i + 1; j < n; j++) {
                double c = p[i][2] * p[j][2] + p[i][5] * p[j][5] + p[i][8] * p[j][8];
                if (Math.acos(Math.max(-1, Math.min(1, c))) > reach || j > i + 2 && j - i < n - 3) continue;
                match(g[i][level], g[j][level], focal, 4 << level, p[i], p[j], i, j, level == 2 ? 7 : 4, all);
            }
            if (all.size() < 6) continue;
            error = solve(all, p, focal, 0.02);
            if (level < 2 && n > 2) {
                // A distância focal da ficha falha uns 2 %, mais na ultra grande angular: escolhe-se a que faz as fotos baterem melhor.
                double best = 1, low = cost(all, p, focal, 1);
                for (double step = level == 1 ? 0.016 : 0.004; step > 0.0009; step /= 2)
                    for (int k = -1; k <= 1; k += 2) {
                        double c;
                        while (Math.abs(best + k * step - 1) < 0.12 && (c = cost(all, p, focal, best + k * step)) < low * 0.9995) { low = c; best += k * step; }
                    }
                if (best != 1) { focal *= best; error = solve(all, p, focal, 0.02); }
            }
        }
        g = null;
        // Se alguma foto fugiu muito do giroscópio, foi um engano: volta ao sítio.
        for (int i = 0; i < n; i++) {
            double[] d = mul(transpose(gyro[i]), p[i]);
            if (Math.acos(Math.max(-1, Math.min(1, (d[0] + d[4] + d[8] - 1) / 2))) > Math.toRadians(6)) p[i] = gyro[i];
        }
        progress.at(0.36f);

        // 3. ordem da esquerda para a direita e tamanho
        final double[] angle = new double[n];
        for (int i = 0; i < n; i++) {
            angle[i] = Math.atan2(p[i][5], p[i][2]);
            if (i > 0) { while (angle[i] - angle[i - 1] > Math.PI) angle[i] -= 2 * Math.PI; while (angle[i] - angle[i - 1] < -Math.PI) angle[i] += 2 * Math.PI; }
        }
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        Arrays.sort(order, new java.util.Comparator<Integer>() { @Override public int compare(Integer a, Integer b) { return Double.compare(angle[a], angle[b]); } });
        double[] lo = new double[n], hi = new double[n];
        double left = 1e9, right = -1e9, top = -1e9, bottom = 1e9;
        for (int i = 0; i < n; i++) {
            lo[i] = 1e9; hi[i] = -1e9;
            for (int k = 0; k < 4 * 16; k++) {
                double t = (k % 16) / 15.0 - 0.5, x = (k / 16 == 0 ? t : k / 16 == 1 ? t : k / 16 == 2 ? -0.5 : 0.5) * fw, y = (k / 16 == 0 ? -0.5 : k / 16 == 1 ? 0.5 : t) * fh;
                double[] q = apply(p[i], x / focal, y / focal, 1);
                double a = Math.atan2(q[1], q[0]) - angle[i];
                a = Math.atan2(Math.sin(a), Math.cos(a)) + angle[i];
                double e = q[2] / Math.max(0.2, Math.sqrt(q[0] * q[0] + q[1] * q[1]));
                lo[i] = Math.min(lo[i], a); hi[i] = Math.max(hi[i], a);
                top = Math.max(top, e); bottom = Math.min(bottom, e);
            }
            left = Math.min(left, lo[i]); right = Math.max(right, hi[i]);
        }
        if (right - left > 2 * Math.PI) {
            // Volta completa: começa-se um pouco para dentro, porque a borda da primeira foto é curva.
            left += Math.min(0.2, (right - left - 2 * Math.PI) / 2);
            right = left + 2 * Math.PI;
        }
        double s = focal * Math.min(1, Math.min(MAX_WIDTH / ((right - left) * focal), Math.sqrt(maxPixels / ((right - left) * (top - bottom) * focal * focal))));
        final int W = (int) ((right - left) * s), H = (int) ((top - bottom) * s);
        final int[] canvas = new int[W * H];

        // 4. colar uma a uma
        int end = 0;
        for (int k = 0; k < n; k++) {
            int i = order[k];
            int x0 = Math.max(0, (int) ((lo[i] - left) * s)), x1 = Math.min(W, (int) Math.ceil((hi[i] - left) * s));
            if (x1 - x0 < 8) continue;
            Fusion.Img m = src.open(i);
            int[] patch = warp(m, p[i], focal, s, left, top, x0, x1 - x0, H);
            src.close(m);
            paste(canvas, W, H, patch, x0, x1 - x0, k == 0);
            end = Math.max(end, x1);
            progress.at(0.36f + 0.58f * (k + 1) / n);
        }
        int[] c = inner(canvas, W, H);
        Result o = new Result();
        o.w = c[2] - c[0]; o.h = c[3] - c[1];
        o.px = canvas;
        // Recorta no próprio vetor, para não precisar do dobro da memória.
        for (int y = 0; y < o.h; y++) System.arraycopy(canvas, (c[1] + y) * W + c[0], canvas, y * o.w, o.w);
        o.vertical = vertical[0];
        o.used = n;
        o.degrees = Math.toDegrees((c[2] - c[0]) / s);
        o.focal = focal;
        o.error = error;
        o.r = p;
        progress.at(1);
        return o;
    }

    /** Custo robusto dos pares para outra focal, voltando a acertar as posições numa cópia. */
    private static double cost(List<Match> m, double[][] p, double f, double k) {
        double[][] r = new double[p.length][];
        for (int i = 0; i < r.length; i++) r[i] = p[i].clone();
        solve(m, r, f * k, 0.02);
        double s = 0;
        for (Match q : m) {
            double[] u = unit(apply(r[q.i], q.px / (f * k), q.py / (f * k), 1)), v = unit(apply(r[q.j], q.qx / (f * k), q.qy / (f * k), 1));
            double e = ((u[0] - v[0]) * (u[0] - v[0]) + (u[1] - v[1]) * (u[1] - v[1]) + (u[2] - v[2]) * (u[2] - v[2])) * f * f;
            s += q.w * e / (1 + e / 9);
        }
        return s;
    }

    /** A foto i projetada no cilindro, nas colunas x0..x0+w. Alfa 0 = fora da foto. */
    private static int[] warp(final Fusion.Img m, double[] r, final double f, final double s, final double left, final double top, final int x0, final int w, final int h) throws Exception {
        final int iw = m.w(), ih = m.h();
        final int[] in = new int[iw * ih], out = new int[w * h];
        m.get(in, 0, ih);
        final double[] t = transpose(r);
        final float[][] cubic = new float[65][4];
        for (int i = 0; i <= 64; i++) {
            float x = i / 64f;
            cubic[i] = new float[]{((-0.5f * x + 1) * x - 0.5f) * x, (1.5f * x - 2.5f) * x * x + 1, ((-1.5f * x + 2) * x + 0.5f) * x, (0.5f * x - 0.5f) * x * x};
        }
        final double[] cos = new double[w], sin = new double[w];
        for (int x = 0; x < w; x++) { double a = left + (x0 + x + 0.5) / s; cos[x] = Math.cos(a); sin[x] = Math.sin(a); }
        Fusion.strips(h, new Fusion.Strip() { @Override public void run(int y0, int y1) {
            for (int y = y0; y < y1; y++) {
                double e = top - (y + 0.5) / s;
                for (int x = 0, o = y * w; x < w; x++, o++) {
                    double z = t[6] * cos[x] + t[7] * sin[x] + t[8] * e;
                    if (z < 0.05) continue;
                    double u = f * (t[0] * cos[x] + t[1] * sin[x] + t[2] * e) / z + iw / 2.0 - 0.5, v = f * (t[3] * cos[x] + t[4] * sin[x] + t[5] * e) / z + ih / 2.0 - 0.5;
                    int ix = (int) Math.floor(u), iy = (int) Math.floor(v);
                    if (ix < 1 || iy < 1 || ix > iw - 3 || iy > ih - 3) continue;
                    float[] cx = cubic[(int) ((u - ix) * 64 + 0.5)], cy = cubic[(int) ((v - iy) * 64 + 0.5)];
                    float cr = 0, cg = 0, cb = 0;
                    for (int j = 0; j < 4; j++) {
                        int q = (iy + j - 1) * iw + ix - 1;
                        int a = in[q], b = in[q + 1], c = in[q + 2], d = in[q + 3];
                        cr += cy[j] * (((a >> 16) & 255) * cx[0] + ((b >> 16) & 255) * cx[1] + ((c >> 16) & 255) * cx[2] + ((d >> 16) & 255) * cx[3]);
                        cg += cy[j] * (((a >> 8) & 255) * cx[0] + ((b >> 8) & 255) * cx[1] + ((c >> 8) & 255) * cx[2] + ((d >> 8) & 255) * cx[3]);
                        cb += cy[j] * ((a & 255) * cx[0] + (b & 255) * cx[1] + (c & 255) * cx[2] + (d & 255) * cx[3]);
                    }
                    out[o] = 0xFF000000 | b8(cr) << 16 | b8(cg) << 8 | b8(cb);
                }
            }
        } });
        return out;
    }

    private static int b8(float v) { return v <= 0 ? 0 : v >= 255 ? 255 : (int) (v + 0.5f); }

    private static final int CELL = 16, COARSE = 4;

    /**
     * Cola uma foto à direita do que já existe. A emenda segue o caminho onde as duas mais se parecem, por isso não
     * corta pessoas ao meio; as diferenças de luz diluem-se ao longo de toda a zona comum, e o detalhe não.
     */
    private static void paste(final int[] canvas, final int W, final int H, final int[] patch, final int x0, final int w, boolean first) throws Exception {
        if (first) { for (int y = 0; y < H; y++) System.arraycopy(patch, y * w, canvas, y * W + x0, w); return; }
        // Zona comum, linha a linha.
        final int[] from = new int[H], to = new int[H];
        int maxTo = 0;
        for (int y = 0; y < H; y++) {
            int a = 0, b = w - 1;
            while (a < w && patch[y * w + a] == 0) a++;
            while (b >= 0 && canvas[y * W + x0 + b] == 0) b--;
            from[y] = a; to[y] = b + 1;
            if (b + 1 > a) maxTo = Math.max(maxTo, b + 1);
        }
        final int gw = maxTo / CELL + 2, gh = H / CELL + 2;
        final float[][] diff = new float[3][gw * gh];
        final float[] weight = new float[gw * gh];
        if (maxTo > 0) {
            for (int gy = 0; gy < gh; gy++) for (int gx = 0; gx < gw; gx++) {
                long dr = 0, dg = 0, db = 0;
                int c = 0;
                for (int y = gy * CELL; y < Math.min(H, (gy + 1) * CELL); y += 2) for (int x = gx * CELL; x < Math.min(maxTo, (gx + 1) * CELL); x += 2) {
                    int p = patch[y * w + x], q = canvas[y * W + x0 + x];
                    if (p == 0 || q == 0) continue;
                    dr += ((p >> 16) & 255) - ((q >> 16) & 255); dg += ((p >> 8) & 255) - ((q >> 8) & 255); db += (p & 255) - (q & 255); c++;
                }
                int k = gy * gw + gx;
                if (c > 8) { diff[0][k] = dr / (float) c; diff[1][k] = dg / (float) c; diff[2][k] = db / (float) c; weight[k] = c / (CELL * CELL / 4f); }
            }
            // O que se mexeu dá diferenças que não são de luz: pesa pouco.
            float[] sorted = new float[gw * gh];
            int m = 0;
            for (int k = 0; k < weight.length; k++) if (weight[k] > 0) sorted[m++] = diff[1][k];
            Arrays.sort(sorted, 0, m);
            float mid = m > 0 ? sorted[m / 2] : 0, spread = m > 0 ? Math.max(4, sorted[m * 4 / 5] - sorted[m / 5]) : 4;
            for (int k = 0; k < weight.length; k++) { float d = (diff[1][k] - mid) / (1.5f * spread); weight[k] *= 1 / (1 + d * d * d * d); for (int c = 0; c < 3; c++) diff[c][k] *= weight[k]; }
            float[] ws = weight;
            for (int pass = 0; pass < 2; pass++) { ws = Fusion.blur2(ws, gw, gh, 3); for (int c = 0; c < 3; c++) diff[c] = Fusion.blur2(diff[c], gw, gh, 3); }
            for (int k = 0; k < ws.length; k++) for (int c = 0; c < 3; c++) diff[c][k] = ws[k] > 1e-5f ? diff[c][k] / ws[k] : 0;
        }
        final int[] seam = seam(canvas, W, H, patch, x0, w, from, to, maxTo, diff, gw);
        Fusion.strips(H, new Fusion.Strip() { @Override public void run(int y0, int y1) {
            for (int y = y0; y < y1; y++) {
                float span = Math.max(1, to[y] - from[y]), fy = Math.max(0, (y + 0.5f) / CELL - 0.5f);
                int iy = Math.min(gh - 2, (int) fy);
                float ty = fy - iy;
                for (int x = 0; x < w; x++) {
                    int p = patch[y * w + x], o = y * W + x0 + x;
                    if (p == 0) continue;
                    int q = canvas[o];
                    if (q == 0) { canvas[o] = p; continue; }
                    float a = Math.max(0, Math.min(1, (x - from[y]) / span)), mix = Math.max(0, Math.min(1, (x - seam[y]) / 12f + 0.5f));
                    a = a * a * (3 - 2 * a);
                    float fx = Math.max(0, (x + 0.5f) / CELL - 0.5f);
                    int ix = Math.min(gw - 2, (int) fx), k = iy * gw + ix;
                    float tx = fx - ix, w0 = (1 - tx) * (1 - ty), w1 = tx * (1 - ty), w2 = (1 - tx) * ty, w3 = tx * ty;
                    int v = 0xFF000000;
                    for (int c = 0; c < 3; c++) {
                        int sh = 16 - 8 * c;
                        float d = diff[c][k] * w0 + diff[c][k + 1] * w1 + diff[c][k + gw] * w2 + diff[c][k + gw + 1] * w3;
                        v |= b8((((q >> sh) & 255) + a * d) * (1 - mix) + (((p >> sh) & 255) - (1 - a) * d) * mix) << sh;
                    }
                    canvas[o] = v;
                }
            }
        } });
    }

    /** Caminho de cima a baixo por onde passa a emenda, em colunas da foto nova. */
    private static int[] seam(int[] canvas, int W, int H, int[] patch, int x0, int w, int[] from, int[] to, int maxTo, float[][] diff, int gw) {
        int cw = Math.max(1, maxTo / COARSE), ch = H / COARSE;
        int[] out = new int[H];
        if (maxTo < 3 * COARSE || ch < 2) { for (int y = 0; y < H; y++) out[y] = Math.max(from[y], (from[y] + to[y]) / 2); return out; }
        float[] cost = new float[cw * ch];
        for (int y = 0; y < ch; y++) for (int x = 0; x < cw; x++) {
            float s = 0;
            int n = 0, fy = y * COARSE, mid = (from[fy] + to[fy]) / 2, half = Math.max(1, (to[fy] - from[fy]) / 2), k = Math.min(H / CELL, fy / CELL) * gw + x * COARSE / CELL;
            for (int j = 0; j < COARSE; j++) for (int i = 0; i < COARSE; i++) {
                int p = patch[(fy + j) * w + x * COARSE + i], q = canvas[(fy + j) * W + x0 + x * COARSE + i];
                if (p == 0 || q == 0) continue;
                for (int c = 0; c < 3; c++) { int sh = 16 - 8 * c; s += Math.abs(((p >> sh) & 255) - ((q >> sh) & 255) - diff[c][k]); }
                n++;
            }
            float off = Math.abs(x * COARSE - mid) / (float) half;
            // Fora da zona comum não se pode passar; perto das pontas também não convém.
            cost[y * cw + x] = n < COARSE * COARSE ? 4000 + 400 * off : s / (3 * n) * s / (3 * n) * 0.15f + s / (3 * n) + 1.5f + 6 * off * off * off * off;
        }
        float[] sum = cost.clone();
        byte[] step = new byte[cw * ch];
        for (int y = 1; y < ch; y++) for (int x = 0; x < cw; x++) {
            float best = Float.MAX_VALUE;
            int b = 0;
            for (int d = -2; d <= 2; d++) {
                int q = x + d;
                if (q < 0 || q >= cw) continue;
                float v = sum[(y - 1) * cw + q] + Math.abs(d) * 0.8f;
                if (v < best) { best = v; b = d; }
            }
            sum[y * cw + x] += best;
            step[y * cw + x] = (byte) b;
        }
        int x = 0;
        for (int i = 1; i < cw; i++) if (sum[(ch - 1) * cw + i] < sum[(ch - 1) * cw + x]) x = i;
        int[] path = new int[ch];
        for (int y = ch - 1; y >= 0; y--) { path[y] = x; x += step[y * cw + x]; }
        for (int y = 0; y < H; y++) {
            float f = Math.max(0, Math.min(ch - 1.001f, (y + 0.5f) / COARSE - 0.5f));
            int i = (int) f;
            out[y] = (int) ((path[i] + (path[Math.min(ch - 1, i + 1)] - path[i]) * (f - i)) * COARSE + COARSE / 2);
        }
        return out;
    }

    /** Maior retângulo sem bordas vazias: {x0, y0, x1, y1}. */
    private static int[] inner(int[] px, int W, int H) {
        int q = Math.max(2, Math.min(W, H) / 400), w = W / q, h = H / q;
        int[] tall = new int[w + 1], stack = new int[w + 2], best = {0, 0, W, H};
        long area = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                boolean full = true;
                for (int j = 0; j < q && full; j += Math.max(1, q - 1)) for (int i = 0; i < q; i += Math.max(1, q - 1)) if (px[(y * q + j) * W + x * q + i] == 0) { full = false; break; }
                tall[x] = full ? tall[x] + 1 : 0;
            }
            tall[w] = 0;
            int n = 0;
            for (int x = 0; x <= w; x++) {
                while (n > 0 && tall[stack[n - 1]] >= tall[x]) {
                    int t = tall[stack[--n]], l = n == 0 ? 0 : stack[n - 1] + 1;
                    if ((long) t * (x - l) > area) { area = (long) t * (x - l); best = new int[]{l * q, (y - t + 1) * q, x * q, (y + 1) * q}; }
                }
                stack[n++] = x;
            }
        }
        return best;
    }
}
