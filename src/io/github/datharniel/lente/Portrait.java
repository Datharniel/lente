package io.github.datharniel.lente;

import java.util.Random;

/**
 * Retrato: recorta as pessoas com uma rede neuronal no telemóvel, acerta o contorno pela própria fotografia, e desfoca o
 * resto em luz linear, com um disco, para as luzes do fundo ficarem bolas e não manchas.
 */
final class Portrait {
    private Portrait() {}

    interface Progress { void at(float p); }

    private static final float[] LINEAR = new float[256];
    private static final byte[] SRGB = new byte[4097];
    static {
        for (int i = 0; i < 256; i++) { double v = i / 255.0; LINEAR[i] = (float) (v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4)); }
        for (int i = 0; i <= 4096; i++) { double v = i / 4096.0; v *= v; SRGB[i] = (byte) Math.round(255 * (v <= 0.0031308 ? v * 12.92 : 1.055 * Math.pow(v, 1 / 2.4) - 0.055)); }
    }

    /**
     * turn = graus que a foto tem de rodar para a direita para ficar de pé. strength: 1 = como uma objetiva de retrato.
     * Devolve false, sem escrever nada, se não houver ninguém na fotografia.
     */
    static boolean run(final Fusion.Img in, final Fusion.Img out, int turn, Net net, float strength, final Progress progress) throws Exception {
        final int w = in.w(), h = in.h(), q = Math.max(1, Math.round(Math.max(w, h) / 1100f)), lw = w / q, lh = h / q, n = lw * lh;
        // 1. versão reduzida, em sRGB 0..1 e em luz linear
        final float[][] s = new float[3][n], l = new float[3][n];
        Fusion.strips(lh, new Fusion.Strip() { @Override public void run(int y0, int y1) {
            int[] b = new int[w * q];
            for (int y = y0; y < y1; y++) {
                in.get(b, y * q, q);
                for (int x = 0; x < lw; x++) {
                    float[] a = new float[6];
                    for (int j = 0; j < q; j++) for (int i = 0; i < q; i++) { int c = b[j * w + x * q + i]; for (int k = 0; k < 3; k++) { int v = (c >> (16 - 8 * k)) & 255; a[k] += v; a[k + 3] += LINEAR[v]; } }
                    for (int k = 0; k < 3; k++) { s[k][y * lw + x] = a[k] / (255 * q * q); l[k][y * lw + x] = a[k + 3] / (q * q); }
                }
            }
        } });
        progress.at(0.1f);
        // 2. quem está na fotografia
        float[] mask = people(s, lw, lh, turn, net);
        if (mask == null) return false;
        progress.at(0.4f);
        doubt(s, mask, lw, lh);
        // 3. contorno pela fotografia
        final float[][] fit = refine(s, mask, lw, lh, Math.max(4, Math.max(lw, lh) / 110));
        final float[] alpha = new float[n];
        for (int i = 0; i < n; i++) alpha[i] = edge(fit[0][i] * s[0][i] + fit[1][i] * s[1][i] + fit[2][i] * s[2][i] + fit[3][i], mask[i]);
        islands(alpha, lw, lh);
        progress.at(0.5f);
        // 4. fundo desfocado, sem levar consigo a cor da pessoa
        float size = Math.max(lw, lh) * 0.021f * strength;
        final float[] weight = new float[n];
        for (int i = 0; i < n; i++) {
            float top = Math.max(l[0][i], Math.max(l[1][i], l[2][i])), glow = Optics.clamp((top - 0.6f) / 0.4f, 0, 1);
            weight[i] = (1 - alpha[i]) * (1 - alpha[i]) + 1e-5f;
            // As luzes do fundo estavam cortadas no branco: um pouco mais de força para aparecerem como bolas.
            glow = 1 + 2.5f * glow * glow * (1 - alpha[i]);
            for (int k = 0; k < 3; k++) l[k][i] *= glow;
        }
        final float[][] near = disc(l, weight, lw, lh, Math.max(1, size / 3));
        progress.at(0.62f);
        final float[][] far = disc(l, weight, lw, lh, Math.max(1.5f, size));
        progress.at(0.75f);
        final float[] depth = ground(alpha, lw, lh, turn);
        for (int i = 0; i < n; i++) {
            float d = depth[i], a = Math.min(1, d * 3), b = Optics.clamp((d - 1 / 3f) * 1.5f, 0, 1);
            for (int k = 0; k < 3; k++) { float v = near[k][i] + (far[k][i] - near[k][i]) * b; far[k][i] = v; }
            near[0][i] = a;   // quanto deste ponto é desfoque
        }
        final float[] amount = near[0];
        final float grain = Math.min(6, Fusion.noise(in)) * 0.7f;
        // 5. no tamanho inteiro
        final int[] done = {0};
        Fusion.strips(h, new Fusion.Strip() { @Override public void run(int y0, int y1) {
            int[] b = new int[w * (y1 - y0)];
            in.get(b, y0, y1 - y0);
            Random r = new Random(y0 * 31L + 7);
            float[] v = new float[9];
            for (int y = y0; y < y1; y++) for (int x = 0; x < w; x++) {
                int o = (y - y0) * w + x, c = b[o];
                float gx = Math.max(0, Math.min(lw - 1.001f, (x + 0.5f) / q - 0.5f)), gy = Math.max(0, Math.min(lh - 1.001f, (y + 0.5f) / q - 0.5f));
                int ix = (int) gx, iy = (int) gy, i = iy * lw + ix;
                float u = gx - ix, t = gy - iy, w0 = (1 - u) * (1 - t), w1 = u * (1 - t), w2 = (1 - u) * t, w3 = u * t;
                for (int k = 0; k < 4; k++) v[k] = fit[k][i] * w0 + fit[k][i + 1] * w1 + fit[k][i + lw] * w2 + fit[k][i + lw + 1] * w3;
                float m = maskAt(alpha, i, lw, w0, w1, w2, w3), am = maskAt(amount, i, lw, w0, w1, w2, w3);
                float a = edge((v[0] * ((c >> 16) & 255) + v[1] * ((c >> 8) & 255) + v[2] * (c & 255)) / 255 + v[3], m);
                float back = (1 - a) * am;
                if (back <= 0.004f) continue;
                int px = 0xFF000000;
                float noise = grain * (float) r.nextGaussian() * back;
                for (int k = 0; k < 3; k++) {
                    float f = far[k][i] * w0 + far[k][i + 1] * w1 + far[k][i + lw] * w2 + far[k][i + lw + 1] * w3;
                    float z = LINEAR[(c >> (16 - 8 * k)) & 255] * (1 - back) + f * back;
                    int e = (SRGB[(int) (Math.sqrt(Math.max(0, Math.min(1, z))) * 4096)] & 255) + Math.round(noise);
                    px |= Math.max(0, Math.min(255, e)) << (16 - 8 * k);
                }
                b[o] = px;
            }
            out.set(b, y0, y1 - y0);
            synchronized (done) { done[0] += y1 - y0; progress.at(0.78f + 0.22f * done[0] / h); }
        } });
        return true;
    }

    /** Apaga os pontinhos soltos do fundo que ficaram nítidos à volta das pessoas. */
    static void islands(float[] alpha, int w, int h) {
        int n = w * h, biggest = 0, groups = 0;
        int[] group = new int[n], queue = new int[n], size = new int[n / 2 + 2];
        for (int s = 0; s < n; s++) {
            if (group[s] != 0 || alpha[s] < 0.12f) continue;
            int id = ++groups, head = 0, tail = 0;
            group[s] = id;
            queue[tail++] = s;
            while (head < tail) {
                int i = queue[head++], x = i % w;
                if (x > 0 && group[i - 1] == 0 && alpha[i - 1] >= 0.12f) { group[i - 1] = id; queue[tail++] = i - 1; }
                if (x < w - 1 && group[i + 1] == 0 && alpha[i + 1] >= 0.12f) { group[i + 1] = id; queue[tail++] = i + 1; }
                if (i >= w && group[i - w] == 0 && alpha[i - w] >= 0.12f) { group[i - w] = id; queue[tail++] = i - w; }
                if (i < n - w && group[i + w] == 0 && alpha[i + w] >= 0.12f) { group[i + w] = id; queue[tail++] = i + w; }
            }
            size[id] = tail;
            biggest = Math.max(biggest, tail);
        }
        for (int i = 0; i < n; i++) if (group[i] != 0 ? size[group[i]] < biggest * 0.01f : alpha[i] > 0 && alpha[i] < 0.12f && lonely(group, size, biggest, i, w, n)) alpha[i] = 0;
    }

    /** Um resto de contorno que já não toca em ninguém. */
    private static boolean lonely(int[] group, int[] size, int biggest, int i, int w, int n) {
        for (int j = -3; j <= 3; j++) for (int k = -3; k <= 3; k++) { int q = i + j * w + k; if (q >= 0 && q < n && group[q] != 0 && size[group[q]] >= biggest * 0.01f) return false; }
        return true;
    }

    private static float maskAt(float[] a, int i, int w, float w0, float w1, float w2, float w3) { return a[i] * w0 + a[i + 1] * w1 + a[i + w] * w2 + a[i + w + 1] * w3; }

    /** Firma o contorno, e longe dele fica com o que a rede disse. */
    private static float edge(float a, float m) {
        a = Optics.clamp((a - 0.5f) * 1.6f + 0.5f, 0, 1);
        if (m > 0.97f) { float k = (m - 0.97f) / 0.03f; a += (1 - a) * Math.min(1, k); }
        if (m < 0.03f) a *= Math.max(0, m / 0.03f);
        return a;
    }

    // ---- recorte ----

    /** 0..1 por ponto da versão reduzida; null se não houver ninguém. */
    static float[] people(float[][] s, int w, int h, int turn, Net net) throws Exception {
        float[] first = look(s, w, h, turn, net, 0, 0, w, h), all = new float[w * h];
        float x0 = w, y0 = h, x1 = 0, y1 = 0;
        double sum = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            float v = first[y * w + x];
            sum += v;
            if (v > 0.5f) { x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y); }
        }
        if (sum < 0.012 * w * h || x1 <= x0 || y1 <= y0) return null;
        // Uma pessoa pequena na foto vê-se melhor de perto: segunda passagem só na zona dela.
        float mx = Math.max(w * 0.04f, (x1 - x0) * 0.15f), my = Math.max(h * 0.04f, (y1 - y0) * 0.15f);
        int a = (int) Math.max(0, x0 - mx), b = (int) Math.max(0, y0 - my), c = (int) Math.min(w, x1 + mx + 1), d = (int) Math.min(h, y1 + my + 1);
        if ((c - a) * (long) (d - b) > 0.72 * w * h) return first;
        float[] close = look(s, w, h, turn, net, a, b, c - a, d - b);
        for (int y = b; y < d; y++) for (int x = a; x < c; x++) all[y * w + x] = close[(y - b) * (c - a) + x - a];
        // Nas margens do recorte vale a primeira passagem, para não haver um corte a direito.
        int soft = Math.max(3, Math.min(w, h) / 50);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int edge = Math.min(Math.min(a == 0 ? 9999 : x - a, c == w ? 9999 : c - 1 - x), Math.min(b == 0 ? 9999 : y - b, d == h ? 9999 : d - 1 - y));
            float k = Optics.clamp(edge / (float) soft, 0, 1);
            all[y * w + x] = first[y * w + x] * (1 - k) + all[y * w + x] * k;
        }
        return all;
    }

    /**
     * Onde a rede hesita, as cores decidem: compara cada ponto com a pessoa e com o fundo que estão à volta. Tira os
     * bocados de parede agarrados à cabeça sem mexer no que já era certo.
     */
    private static void doubt(float[][] s, float[] m, int w, int h) {
        int n = w * h, r = Math.max(6, Math.max(w, h) / 26);
        float[] t = new float[n];
        float[][][] stat = new float[2][][];
        float[][] count = new float[2][];
        for (int side = 0; side < 2; side++) {
            float[] sure = new float[n];
            for (int i = 0; i < n; i++) sure[i] = side == 0 ? Optics.clamp((m[i] - 0.9f) * 10, 0, 1) : Optics.clamp((0.1f - m[i]) * 10, 0, 1);
            count[side] = Fusion.blur2(sure, w, h, r);
            stat[side] = new float[6][];
            for (int k = 0; k < 3; k++) {
                for (int i = 0; i < n; i++) t[i] = s[k][i] * sure[i];
                stat[side][k] = Fusion.blur2(t, w, h, r);
                for (int i = 0; i < n; i++) t[i] *= s[k][i];
                stat[side][k + 3] = Fusion.blur2(t, w, h, r);
            }
        }
        for (int i = 0; i < n; i++) {
            float a = m[i];
            if (a < 0.02f || a > 0.985f || count[0][i] < 0.03f || count[1][i] < 0.03f) continue;
            double[] far = new double[2];
            for (int side = 0; side < 2; side++) for (int k = 0; k < 3; k++) {
                double mean = stat[side][k][i] / count[side][i], var = Math.max(0, stat[side][k + 3][i] / count[side][i] - mean * mean) + 0.0012, d = s[k][i] - mean;
                far[side] += d * d / var + Math.log(var);
            }
            double push = Math.max(-3.5, Math.min(3.5, 0.5 * (far[1] - far[0]))) * 4 * a * (1 - a), z = Math.log(Math.max(1e-4, a) / Math.max(1e-4, 1 - a)) + 1.3 * push;
            m[i] = (float) (1 / (1 + Math.exp(-z)));
        }
    }

    /** Passa pela rede a zona (x0, y0, cw, ch), posta de pé, e devolve o resultado no tamanho dela. */
    private static float[] look(float[][] s, int w, int h, int turn, Net net, int x0, int y0, int cw, int ch) throws Exception {
        int nw = net.w, nh = net.h;
        float[] in = new float[nw * nh * 3];
        boolean side = turn % 180 != 0;
        float kx = (side ? ch : cw) / (float) nw, ky = (side ? cw : ch) / (float) nh;
        float[] p = new float[2];
        for (int y = 0; y < nh; y++) for (int x = 0; x < nw; x++) {
            float[] c = new float[3];
            for (int j = 0; j < 3; j++) for (int i = 0; i < 3; i++) {
                back((x + (i + 0.5f) / 3) * kx, (y + (j + 0.5f) / 3) * ky, cw, ch, turn, p);
                int k = Math.min(h - 1, y0 + (int) p[1]) * w + Math.min(w - 1, x0 + (int) p[0]);
                for (int q = 0; q < 3; q++) c[q] += s[q][k];
            }
            for (int q = 0; q < 3; q++) in[(y * nw + x) * 3 + q] = c[q] / 9;
        }
        float[] m = net.run(in), o = new float[cw * ch];
        for (int y = 0; y < ch; y++) for (int x = 0; x < cw; x++) {
            there(x + 0.5f, y + 0.5f, cw, ch, turn, p);
            float gx = Math.max(0, Math.min(nw - 1.001f, p[0] / kx - 0.5f)), gy = Math.max(0, Math.min(nh - 1.001f, p[1] / ky - 0.5f));
            int ix = (int) gx, iy = (int) gy, i = iy * nw + ix;
            float u = gx - ix, v = gy - iy;
            o[y * cw + x] = (m[i] * (1 - u) + m[i + 1] * u) * (1 - v) + (m[i + nw] * (1 - u) + m[i + nw + 1] * u) * v;
        }
        return o;
    }

    /** De um ponto da foto de pé para o da foto deitada (w × h), e ao contrário. */
    private static void back(float x, float y, int w, int h, int turn, float[] p) {
        if (turn == 90) { p[0] = y; p[1] = h - x; } else if (turn == 180) { p[0] = w - x; p[1] = h - y; } else if (turn == 270) { p[0] = w - y; p[1] = x; } else { p[0] = x; p[1] = y; }
        p[0] = Math.max(0, Math.min(w - 0.01f, p[0])); p[1] = Math.max(0, Math.min(h - 0.01f, p[1]));
    }
    private static void there(float x, float y, int w, int h, int turn, float[] p) {
        if (turn == 90) { p[0] = h - y; p[1] = x; } else if (turn == 180) { p[0] = w - x; p[1] = h - y; } else if (turn == 270) { p[0] = y; p[1] = w - x; } else { p[0] = x; p[1] = y; }
    }

    /** Filtro guiado a cores: a máscara passa a ser, em cada zona, uma combinação das cores da foto. {r, g, b, constante} */
    static float[][] refine(float[][] s, float[] m, int w, int h, int r) {
        int n = w * h;
        float[][] mean = new float[3][], cross = new float[3][], var = new float[6][];
        float[] mm = Fusion.blur2(m, w, h, r), t = new float[n];
        for (int k = 0; k < 3; k++) {
            mean[k] = Fusion.blur2(s[k], w, h, r);
            for (int i = 0; i < n; i++) t[i] = s[k][i] * m[i];
            cross[k] = Fusion.blur2(t, w, h, r);
        }
        int[][] pair = {{0, 0}, {0, 1}, {0, 2}, {1, 1}, {1, 2}, {2, 2}};
        for (int k = 0; k < 6; k++) { float[] a = s[pair[k][0]], b = s[pair[k][1]]; for (int i = 0; i < n; i++) t[i] = a[i] * b[i]; var[k] = Fusion.blur2(t, w, h, r); }
        float[][] o = new float[4][n];
        float eps = 1e-3f;
        for (int i = 0; i < n; i++) {
            float a = var[0][i] - mean[0][i] * mean[0][i] + eps, b = var[1][i] - mean[0][i] * mean[1][i], c = var[2][i] - mean[0][i] * mean[2][i];
            float d = var[3][i] - mean[1][i] * mean[1][i] + eps, e = var[4][i] - mean[1][i] * mean[2][i], f = var[5][i] - mean[2][i] * mean[2][i] + eps;
            float x = cross[0][i] - mean[0][i] * mm[i], y = cross[1][i] - mean[1][i] * mm[i], z = cross[2][i] - mean[2][i] * mm[i];
            float A = d * f - e * e, B = c * e - b * f, C = b * e - c * d, det = a * A + b * B + c * C;
            if (det > 1e-13f) {
                float k = 1 / det;
                o[0][i] = k * (A * x + B * y + C * z);
                o[1][i] = k * (B * x + (a * f - c * c) * y + (b * c - a * e) * z);
                o[2][i] = k * (C * x + (b * c - a * e) * y + (a * d - b * b) * z);
            }
            o[3][i] = mm[i] - o[0][i] * mean[0][i] - o[1][i] * mean[1][i] - o[2][i] * mean[2][i];
        }
        for (int k = 0; k < 4; k++) o[k] = Fusion.blur2(o[k], w, h, r);
        return o;
    }

    // ---- desfoque ----

    /** Média num disco, pesada. Com somas acumuladas por linha, o custo só cresce com o raio e não com a área. */
    static float[][] disc(final float[][] c, final float[] weight, final int w, final int h, final float radius) throws Exception {
        final int r = (int) Math.ceil(radius);
        final int[] half = new int[2 * r + 1];
        for (int j = -r; j <= r; j++) { float z = radius * radius - j * j; half[j + r] = z < 0 ? -1 : (int) Math.round(Math.sqrt(z)); }
        final double[][] sums = new double[4][h * (w + 1)];
        Fusion.strips(h, new Fusion.Strip() { @Override public void run(int y0, int y1) {
            for (int y = y0; y < y1; y++) for (int x = 0, i = y * w, o = y * (w + 1); x < w; x++, i++, o++) {
                for (int k = 0; k < 3; k++) sums[k][o + 1] = sums[k][o] + c[k][i] * weight[i];
                sums[3][o + 1] = sums[3][o] + weight[i];
            }
        } });
        final float[][] out = new float[3][w * h];
        Fusion.strips(h, new Fusion.Strip() { @Override public void run(int y0, int y1) {
            for (int y = y0; y < y1; y++) for (int x = 0; x < w; x++) {
                double a = 0, b = 0, d = 0, e = 0;
                for (int j = Math.max(-r, -y); j <= Math.min(r, h - 1 - y); j++) {
                    int k = half[j + r];
                    if (k < 0) continue;
                    int row = (y + j) * (w + 1), i0 = row + Math.max(0, x - k), i1 = row + Math.min(w, x + k + 1);
                    a += sums[0][i1] - sums[0][i0]; b += sums[1][i1] - sums[1][i0]; d += sums[2][i1] - sums[2][i0]; e += sums[3][i1] - sums[3][i0];
                }
                int o = y * w + x;
                out[0][o] = (float) (a / e); out[1][o] = (float) (b / e); out[2][o] = (float) (d / e);
            }
        } });
        return out;
    }

    /**
     * Distância de cada ponto à pessoa, 0..1. De corpo inteiro, o chão junto aos pés está à mesma distância que eles e
     * não pode ficar desfocado; nas outras fotos todo o fundo está longe.
     */
    private static float[] ground(float[] alpha, int w, int h, int turn) {
        boolean side = turn % 180 != 0;
        int uh = side ? w : h, uw = side ? h : w, feet = 0;
        float[] p = new float[2], line = new float[uh], o = new float[w * h];
        for (int y = uh - 1; y > 0; y--) {
            int n = 0;
            for (int x = 0; x < uw; x += 2) { back(x + 0.5f, y + 0.5f, w, h, turn, p); if (alpha[(int) p[1] * w + (int) p[0]] > 0.5f) n++; }
            if (n * 2 > uw * 0.03f) { feet = y; break; }
        }
        boolean standing = feet > uh * 0.4f && feet < uh * 0.93f;
        for (int y = 0; y < uh; y++) line[y] = !standing ? 1 : Optics.clamp(Math.abs(y - feet) / (uh * (y < feet ? 0.22f : 0.3f)), 0, 1);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { there(x + 0.5f, y + 0.5f, w, h, turn, p); o[y * w + x] = line[Math.max(0, Math.min(uh - 1, (int) p[1]))]; }
        return o;
    }
}
