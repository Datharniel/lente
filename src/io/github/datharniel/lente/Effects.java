package io.github.datharniel.lente;

import java.util.Random;

/**
 * Efeitos: cada um é uma receita de cor (que vira uma tabela de 32×32×32) e, por cima, o que depende do sítio da imagem:
 * grão, halos, vinheta, linhas, desfoque em faixa, espelho e traço. Aqui faz-se a fotografia, em Java puro; o visor faz o
 * mesmo com um shader (LiveFx), a partir da mesma receita.
 */
final class Effects {
    private Effects() {}

    static final class Fx {
        final String name;
        /** Pesos de vermelho, verde e azul para preto e branco, ou null a cores. */
        float[] mono;
        boolean infra;
        float contrast, pivot = 0.45f, saturation = 1;
        float[] gamma = {1, 1, 1}, low = {0, 0, 0}, high = {1, 1, 1}, shadows = {0, 0, 0}, lights = {0, 0, 0};
        /** Cores por brilho, do preto ao branco: {posição, r, g, b}. */
        float[][] map;
        float grain, vignette, halo, band, shift, lines;
        float[] glow = {1, 1, 1};
        boolean mirror;
        /** 0 nenhum, 1 banda desenhada, 2 lápis. */
        int ink;
        /** Pinta os pontos pequenos e escuros que não sejam pelos: pulgas, e a sujidade que deixam. */
        boolean spots;

        Fx(String name) { this.name = name; }
        Fx tone(float contrast, float pivot, float saturation) { this.contrast = contrast; this.pivot = pivot; this.saturation = saturation; return this; }
        Fx gamma(float r, float g, float b) { gamma = new float[]{r, g, b}; return this; }
        Fx range(float r0, float g0, float b0, float r1, float g1, float b1) { low = new float[]{r0, g0, b0}; high = new float[]{r1, g1, b1}; return this; }
        Fx split(float r0, float g0, float b0, float r1, float g1, float b1) { shadows = new float[]{r0, g0, b0}; lights = new float[]{r1, g1, b1}; return this; }
        Fx mono(float r, float g, float b) { mono = new float[]{r, g, b}; return this; }
        Fx map(float[]... stops) { map = stops; return this; }
        Fx look(float grain, float vignette) { this.grain = grain; this.vignette = vignette; return this; }
        Fx halo(float amount, float r, float g, float b) { halo = amount; glow = new float[]{r, g, b}; return this; }

        /** Precisa de ser redesenhado mesmo que nada mude, para o grão não parecer sujidade no vidro. */
        boolean alive() { return grain > 0 || shift > 0; }
    }

    static final int NONE = 0;
    static final Fx[] ALL = {
        new Fx("Sem efeito"),
        new Fx("Película").tone(0.18f, 0.42f, 0.95f).gamma(0.94f, 1, 1.05f).range(0.035f, 0.035f, 0.045f, 1, 0.985f, 0.94f).split(-0.02f, 0.012f, 0.02f, 0.03f, 0.012f, -0.025f).look(0.45f, 0.12f),
        new Fx("Diapositivo").tone(0.42f, 0.44f, 1.28f).split(-0.01f, 0, 0.025f, 0.02f, 0.005f, -0.02f).look(0.12f, 0.15f),
        new Fx("Cinema").tone(0.34f, 0.42f, 0.9f).split(-0.09f, 0.025f, 0.085f, 0.10f, 0.025f, -0.085f).range(0.02f, 0.03f, 0.04f, 1, 0.98f, 0.95f).look(0.25f, 0.25f).halo(0.35f, 1, 0.55f, 0.3f),
        new Fx("Desbotada").tone(-0.25f, 0.5f, 0.68f).range(0.13f, 0.12f, 0.14f, 0.97f, 0.95f, 0.9f).split(0.01f, 0, 0.03f, 0.03f, 0.015f, -0.02f).look(0.3f, 0),
        new Fx("Instantânea").tone(0.16f, 0.5f, 0.8f).gamma(0.86f, 0.90f, 0.98f).range(0.05f, 0.085f, 0.10f, 1, 0.965f, 0.84f).split(-0.02f, 0.025f, 0.02f, 0.02f, 0.01f, -0.03f).look(0.3f, 0.38f),
        new Fx("P&B").mono(0.30f, 0.56f, 0.14f).tone(0.28f, 0.45f, 1).look(0.2f, 0.1f),
        new Fx("Noir").mono(0.52f, 0.38f, 0.10f).tone(0.78f, 0.40f, 1).look(0.75f, 0.5f),
        new Fx("Sépia").mono(0.33f, 0.5f, 0.17f).tone(0.15f, 0.5f, 1).map(new float[]{0, 0.07f, 0.04f, 0.025f}, new float[]{0.5f, 0.56f, 0.42f, 0.29f}, new float[]{1, 0.98f, 0.93f, 0.81f}).look(0.35f, 0.35f),
        new Fx("Cianotipia").mono(0.25f, 0.5f, 0.25f).tone(0.2f, 0.45f, 1).map(new float[]{0, 0.01f, 0.07f, 0.20f}, new float[]{0.45f, 0.10f, 0.33f, 0.55f}, new float[]{0.8f, 0.62f, 0.80f, 0.90f}, new float[]{1, 0.95f, 0.98f, 0.98f}).look(0.25f, 0.2f),
        new Fx("Infravermelho").look(0.3f, 0.15f).tone(0.25f, 0.5f, 1),
        new Fx("Néon").tone(0.45f, 0.38f, 1.25f).split(0.02f, -0.04f, 0.12f, 0.06f, -0.03f, 0.05f).gamma(1, 1.06f, 0.9f).look(0.15f, 0.35f).halo(0.9f, 1, 0.45f, 0.95f),
        new Fx("Concerto").mono(0.45f, 0.4f, 0.15f).tone(0.45f, 0.42f, 1).map(new float[]{0, 0.03f, 0.01f, 0.09f}, new float[]{0.35f, 0.36f, 0.05f, 0.48f}, new float[]{0.68f, 0.95f, 0.30f, 0.33f}, new float[]{1, 1, 0.90f, 0.62f}).look(0.35f, 0.3f).halo(0.4f, 1, 0.5f, 0.4f),
        new Fx("VHS").tone(-0.05f, 0.5f, 0.85f).range(0.06f, 0.05f, 0.09f, 0.97f, 0.96f, 0.98f).split(0.01f, -0.01f, 0.04f, 0.02f, 0, 0.01f).look(0.55f, 0.15f),
        new Fx("Miniatura").tone(0.28f, 0.45f, 1.32f),
        new Fx("Espelho"),
        new Fx("BD").tone(0.2f, 0.45f, 1.45f),
        new Fx("Lápis").mono(0.3f, 0.55f, 0.15f),
        new Fx("Pulgas").tone(0, 0.5f, 0.15f).range(0.10f, 0.10f, 0.10f, 1, 1, 1),
    };
    static final int MIRROR, INK, PENCIL;
    static {
        Fx v = byName("VHS"); v.shift = 1; v.lines = 1;
        byName("Miniatura").band = 1;
        byName("Espelho").mirror = true;
        byName("BD").ink = 1;
        byName("Lápis").ink = 2;
        byName("Infravermelho").infra = true;
        byName("Pulgas").spots = true;
        MIRROR = index("Espelho"); INK = index("BD"); PENCIL = index("Lápis");
    }

    private static int index(String n) { for (int i = 0; i < ALL.length; i++) if (ALL[i].name.equals(n)) return i; return 0; }
    static Fx byName(String n) { return ALL[index(n)]; }

    // ---- cor ----

    private static float luma(float r, float g, float b) { return 0.2126f * r + 0.7152f * g + 0.0722f * b; }
    private static float clamp(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
    static float smooth(float a, float b, float x) { x = clamp((x - a) / (b - a)); return x * x * (3 - 2 * x); }

    /** A receita de cor de um efeito, num ponto, em sRGB 0..1. */
    static void colour(Fx f, float r, float g, float b, float[] o) {
        float[] c = {r, g, b};
        if (f.infra) {   // a folhagem devolve muito infravermelho e o céu quase nenhum
            float leaf = clamp((g - Math.max(b, r * 0.72f)) * 3.2f), sky = clamp((b - r) * 2.6f), l = luma(r, g, b);
            float v = l * (1 + 0.75f * leaf) + 0.12f * leaf;
            v = (v > 0.6f ? 0.6f + 0.36f * (1 - (float) Math.exp(-(v - 0.6f) / 0.36f)) : v) * (1 - 0.45f * sky);
            c[0] = v + 0.07f * leaf + Math.max(0, r - l) * 0.25f; c[1] = v - 0.05f * leaf; c[2] = v + 0.01f * leaf + 0.05f * sky;
        }
        if (f.mono != null) c[0] = c[1] = c[2] = f.mono[0] * r + f.mono[1] * g + f.mono[2] * b;
        for (int k = 0; k < 3; k++) {
            float x = clamp(c[k]);
            // Curva em S à volta do pivô, sem cortar nas pontas.
            float p = f.pivot, s = x < p ? p * sq(x / p) : 1 - (1 - p) * sq((1 - x) / (1 - p));
            x = f.contrast >= 0 ? x + (s - x) * f.contrast : x + (p + (x - p) * 0.55f - x) * -f.contrast;
            c[k] = (float) Math.pow(clamp(x), f.gamma[k]);
        }
        float l = luma(c[0], c[1], c[2]);
        if (f.map != null) {
            int i = 1;
            while (i < f.map.length - 1 && l > f.map[i][0]) i++;
            float[] a = f.map[i - 1], z = f.map[i];
            float t = clamp((l - a[0]) / (z[0] - a[0]));
            for (int k = 0; k < 3; k++) c[k] = a[k + 1] + (z[k + 1] - a[k + 1]) * t;
        } else {
            // Cores já fortes ganham menos, para a pele e os azuis não rebentarem.
            float top = Math.max(c[0], Math.max(c[1], c[2])), low = Math.min(c[0], Math.min(c[1], c[2])), sat = top <= 0 ? 0 : (top - low) / top;
            float k0 = f.saturation > 1 ? 1 + (f.saturation - 1) * (1 - 0.6f * sat) : f.saturation;
            for (int k = 0; k < 3; k++) c[k] = l + (c[k] - l) * k0;
            float dark = (1 - l) * (1 - l) * smooth(0, 0.12f, l), light = l * (float) Math.sqrt(l) * (1 - 0.6f * smooth(0.8f, 1, l));
            for (int k = 0; k < 3; k++) c[k] += f.shadows[k] * dark + f.lights[k] * light;
        }
        for (int k = 0; k < 3; k++) o[k] = clamp(f.low[k] + clamp(c[k]) * (f.high[k] - f.low[k]));
    }

    private static float sq(float x) { return x * x; }

    static final int N = 32;

    /** Tabela de cor, com o vermelho a andar mais depressa: o[3 * (b * N * N + g * N + r) + canal]. */
    static float[] table(Fx f, float strength) {
        float[] o = new float[3 * N * N * N], c = new float[3];
        int i = 0;
        for (int b = 0; b < N; b++) for (int g = 0; g < N; g++) for (int r = 0; r < N; r++) {
            float x = r / (N - 1f), y = g / (N - 1f), z = b / (N - 1f);
            colour(f, x, y, z, c);
            o[i++] = x + (c[0] - x) * strength; o[i++] = y + (c[1] - y) * strength; o[i++] = z + (c[2] - z) * strength;
        }
        return o;
    }

    /** A mesma tabela como imagem de N * N por N, para o shader: uma fatia por cada azul. */
    static int[] strip(float[] t) {
        int[] o = new int[N * N * N];
        for (int b = 0; b < N; b++) for (int g = 0; g < N; g++) for (int r = 0; r < N; r++) {
            int i = 3 * (b * N * N + g * N + r);
            o[g * N * N + b * N + r] = 0xFF000000 | b8(t[i] * 255) << 16 | b8(t[i + 1] * 255) << 8 | b8(t[i + 2] * 255);
        }
        return o;
    }

    /** A matriz de cor mais parecida com a tabela (4 colunas por 3 linhas), para telemóveis sem shaders. */
    static float[] matrix(float[] t) {
        double[][] a = new double[4][4], v = new double[3][4];
        int i = 0;
        for (int b = 0; b < N; b++) for (int g = 0; g < N; g++) for (int r = 0; r < N; r++, i += 3) {
            double[] x = {r / (N - 1.0), g / (N - 1.0), b / (N - 1.0), 1};
            // Os cinzentos e as cores suaves contam mais do que as que nunca aparecem.
            double w = 0.05 + Math.exp(-6 * (Math.max(x[0], Math.max(x[1], x[2])) - Math.min(x[0], Math.min(x[1], x[2]))));
            for (int p = 0; p < 4; p++) { for (int q = 0; q < 4; q++) a[p][q] += w * x[p] * x[q]; for (int k = 0; k < 3; k++) v[k][p] += w * x[p] * t[i + k]; }
        }
        float[] o = new float[12];
        for (int k = 0; k < 3; k++) { double[] s = solve(a, v[k]); for (int p = 0; p < 4; p++) o[4 * k + p] = (float) s[p]; }
        return o;
    }

    private static double[] solve(double[][] m, double[] v) {
        int n = v.length;
        double[][] a = new double[n][n + 1];
        for (int i = 0; i < n; i++) { System.arraycopy(m[i], 0, a[i], 0, n); a[i][n] = v[i]; }
        for (int i = 0; i < n; i++) {
            int p = i;
            for (int j = i + 1; j < n; j++) if (Math.abs(a[j][i]) > Math.abs(a[p][i])) p = j;
            double[] t = a[i]; a[i] = a[p]; a[p] = t;
            for (int j = 0; j < n; j++) if (j != i) { double k = a[j][i] / a[i][i]; for (int q = i; q <= n; q++) a[j][q] -= k * a[i][q]; }
        }
        double[] o = new double[n];
        for (int i = 0; i < n; i++) o[i] = a[i][n] / a[i][i];
        return o;
    }

    private static int b8(float v) { return v <= 0 ? 0 : v >= 255 ? 255 : (int) (v + 0.5f); }

    // ---- fotografia ----

    /** Medidas do que depende do sítio, em frações do lado comprido; o shader usa as mesmas. */
    static final float BLUR = 0.014f, HALO = 0.020f, SPLIT = 0.0032f, EDGE = 1 / 1100f, DOT = 1 / 150f, GRAIN = 1 / 1700f;

    /** Versão reduzida, com os canais em 0..1. */
    private static final class Small {
        final int w, h, q; final float[][] c;
        Small(final int[] px, final int iw, final int ih, final int q) throws Exception {
            this.q = q; w = Math.max(1, iw / q); h = Math.max(1, ih / q); c = new float[3][w * h];
            Fusion.strips(h, new Fusion.Strip() { @Override public void run(int y0, int y1) {
                float n = 1 / (255f * q * q);
                for (int y = y0; y < y1; y++) for (int x = 0; x < w; x++) {
                    int r = 0, g = 0, b = 0;
                    for (int j = 0; j < q; j++) for (int i = 0, k = (y * q + j) * iw + x * q; i < q; i++, k++) { int p = px[k]; r += (p >> 16) & 255; g += (p >> 8) & 255; b += p & 255; }
                    int o = y * w + x;
                    c[0][o] = r * n; c[1][o] = g * n; c[2][o] = b * n;
                }
            } });
        }
        /** Valor num ponto da imagem inteira. */
        static float at(float[] a, int w, int h, float x, float y) {
            x = Math.max(0, Math.min(w - 1.001f, x)); y = Math.max(0, Math.min(h - 1.001f, y));
            int ix = (int) x, iy = (int) y, i = iy * w + ix, r = w > 1 ? 1 : 0, d = h > 1 ? w : 0;
            float fx = x - ix, fy = y - iy;
            return (a[i] * (1 - fx) + a[i + r] * fx) * (1 - fy) + (a[i + d] * (1 - fx) + a[i + d + r] * fx) * fy;
        }
    }

    /** Ruído suave, sempre o mesmo, que se repete sem emendas. */
    private static final int TILE = 512;
    private static float[] noise;
    private static synchronized float[] noise() {
        if (noise != null) return noise;
        Random r = new Random(1839);
        float[] a = new float[TILE * TILE], o = new float[a.length];
        for (int i = 0; i < a.length; i++) a[i] = (float) r.nextGaussian();
        double s = 0;
        for (int y = 0; y < TILE; y++) for (int x = 0; x < TILE; x++) {
            float v = 0;
            for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) v += a[((y + j) & TILE - 1) * TILE + ((x + i) & TILE - 1)] * (i == 0 ? 2 : 1) * (j == 0 ? 2 : 1);
            o[y * TILE + x] = v; s += v * v;
        }
        float k = (float) Math.sqrt(a.length / s);
        for (int i = 0; i < o.length; i++) o[i] *= k;
        return noise = o;
    }

    /** O passo de uma linha de VHS para o lado, em frações da largura. */
    static float jitter(float v) {
        float row = (float) Math.floor(v * 240), a = fract((float) Math.sin(row * 12.9898f) * 43758.547f) - 0.5f;
        return a * 0.0016f + (float) Math.sin(v * 21) * 0.0007f;
    }

    static float fract(float x) { return x - (float) Math.floor(x); }

    interface Progress { void at(float p); }

    /**
     * Aplica o efeito. turn = graus que a imagem tem de rodar para a direita para ficar de pé: o espelho, a faixa e as
     * linhas são em relação à fotografia, e não ao ficheiro. in e out têm o mesmo tamanho.
     */
    static void apply(Fusion.Img in, final Fusion.Img out, final Fx f, final float strength, int turn, Progress progress) throws Exception {
        final int w = in.w(), h = in.h(), t = ((turn % 360) + 360) % 360, big = Math.max(w, h);
        final int[] px = all(in);
        final float[] lut = table(f, strength);
        final int[] cell = new int[256];
        final float[] frac = new float[256];
        for (int i = 0; i < 256; i++) { float p = i / 255f * (N - 1); cell[i] = Math.min(N - 2, (int) p); frac[i] = p - cell[i]; }
        progress.at(0.1f);

        // Desfoque em faixa: duas forças, e mistura-se conforme a distância ao meio.
        final int q = Math.max(1, Math.round(big / 1100f));
        final Small small = f.band > 0 || f.ink > 0 || f.spots ? new Small(px, w, h, q) : null;
        final float[][] near, far;
        if (f.band > 0) {
            float[] one = new float[small.w * small.h];
            java.util.Arrays.fill(one, 1);
            float r = big * BLUR / q;
            near = Portrait.disc(small.c, one, small.w, small.h, Math.max(1, r / 3));
            far = Portrait.disc(small.c, one, small.w, small.h, Math.max(1.5f, r));
        } else near = far = null;
        final float[] grey = f.ink > 0 || f.spots ? new float[small.w * small.h] : null;
        if (grey != null) for (int i = 0; i < grey.length; i++) grey[i] = luma(small.c[0][i], small.c[1][i], small.c[2][i]);
        progress.at(0.35f);

        // Halo: só o que é muito claro, espalhado.
        final int hq = Math.max(1, Math.round(big / 500f));
        final Small wide = f.halo > 0 ? new Small(px, w, h, hq) : null;
        final float[] halo = wide == null ? null : new float[wide.w * wide.h];
        if (halo != null) {
            for (int i = 0; i < halo.length; i++) halo[i] = bright(luma(wide.c[0][i], wide.c[1][i], wide.c[2][i]));
            int r = Math.max(1, Math.round(big * HALO / hq / 2));
            float[] a = Fusion.blur2(Fusion.blur2(halo, wide.w, wide.h, r), wide.w, wide.h, r);
            System.arraycopy(a, 0, halo, 0, a.length);
        }
        progress.at(0.5f);

        final boolean side = t % 180 != 0;
        final int uw = side ? h : w, uh = side ? w : h;
        final float[] tile = f.grain > 0 ? noise() : null;
        final float step = Math.max(1, big * GRAIN), amount = f.grain * strength * 0.085f, vig = f.vignette * strength, hal = f.halo * strength;
        final float cut = Math.max(1, big * SPLIT) * f.shift * strength, scan = f.lines * strength;
        final int[] done = {0};
        final Progress p = progress;
        Fusion.strips(h, new Fusion.Strip() { @Override public void run(int y0, int y1) {
            int[] o = new int[w * (y1 - y0)];
            float[] c = new float[3];
            for (int y = y0; y < y1; y++) for (int x = 0; x < w; x++) {
                // Sítio na fotografia de pé, em píxeis, e de volta ao ficheiro.
                int U = t == 0 ? x : t == 90 ? h - 1 - y : t == 180 ? w - 1 - x : y, V = t == 0 ? y : t == 90 ? x : t == 180 ? h - 1 - y : w - 1 - x, sx = x, sy = y;
                if (f.mirror && U > (uw - 1) / 2) { int m = uw - 1 - U; sx = t == 0 ? m : t == 90 ? x : t == 180 ? w - 1 - m : x; sy = t == 0 ? y : t == 90 ? h - 1 - m : t == 180 ? y : m; }
                float u = (U + 0.5f) / uw, v = (V + 0.5f) / uh;
                int z = px[sy * w + sx], r8 = (z >> 16) & 255, g8 = (z >> 8) & 255, b8 = z & 255;
                if (cut > 0) {
                    float j = jitter(v) * uw * strength;
                    r8 = (px[shifted(w, h, t, uw, U + j + cut, V)] >> 16) & 255;
                    g8 = (px[shifted(w, h, t, uw, U + j, V)] >> 8) & 255;
                    b8 = px[shifted(w, h, t, uw, U + j - cut, V)] & 255;
                }
                if (near != null) {
                    float d = strength * smooth(0.10f, 0.42f, Math.abs(v - 0.52f));
                    if (d > 0.01f) {
                        float X = (x + 0.5f) / q - 0.5f, Y = (y + 0.5f) / q - 0.5f, a = Math.min(1, d * 3), b = clamp((d - 1 / 3f) * 1.5f);
                        for (int k = 0; k < 3; k++) { float n = Small.at(near[k], small.w, small.h, X, Y); c[k] = b > 0 ? n + (Small.at(far[k], small.w, small.h, X, Y) - n) * b : n; }
                        r8 = b8(r8 + (c[0] * 255 - r8) * a); g8 = b8(g8 + (c[1] * 255 - g8) * a); b8 = b8(b8 + (c[2] * 255 - b8) * a);
                    }
                }
                look(lut, cell, frac, r8, g8, b8, c);
                if (f.ink > 0) {
                    float X = (sx + 0.5f) / q - 0.5f, Y = (sy + 0.5f) / q - 0.5f, e = Math.max(1, big * EDGE / q);
                    float a = Small.at(grey, small.w, small.h, X - e, Y - e), b = Small.at(grey, small.w, small.h, X, Y - e), d = Small.at(grey, small.w, small.h, X + e, Y - e), g = Small.at(grey, small.w, small.h, X - e, Y);
                    float i = Small.at(grey, small.w, small.h, X + e, Y), j = Small.at(grey, small.w, small.h, X - e, Y + e), k = Small.at(grey, small.w, small.h, X, Y + e), l = Small.at(grey, small.w, small.h, X + e, Y + e), m = Small.at(grey, small.w, small.h, X, Y);
                    float gx = d + 2 * i + l - a - 2 * g - j, gy = j + 2 * k + l - a - 2 * b - d;
                    ink(f.ink, (float) Math.sqrt(gx * gx + gy * gy) / (0.25f + m), m, U / (float) big, V / (float) big, strength, r8 / 255f, g8 / 255f, b8 / 255f, c);
                }
                if (f.spots) {
                    float X = (x + 0.5f) / q - 0.5f, Y = (y + 0.5f) / q - 0.5f, e = Math.max(1, big * 0.0016f / q), m = Small.at(grey, small.w, small.h, X, Y) * 2;
                    for (int k = 0; k < 8; k += 4) m += Small.at(grey, small.w, small.h, X + RING[2 * k] * e, Y + RING[2 * k + 1] * e) + Small.at(grey, small.w, small.h, X - RING[2 * k] * e, Y - RING[2 * k + 1] * e);
                    m /= 6;
                    float a = 0, wideSide = 0;
                    for (int s = 0; s < 2; s++) {
                        float R = big * SPOT[s] / q, least = 9;
                        for (int k = 0; k < 8; k++) { float two = (Small.at(grey, small.w, small.h, X + RING[2 * k] * R, Y + RING[2 * k + 1] * R) + Small.at(grey, small.w, small.h, X - RING[2 * k] * R, Y - RING[2 * k + 1] * R)) / 2; least = Math.min(least, two); if (s == 0) wideSide = Math.max(wideSide, two); }
                        // Um ponto grande é escuro para todos os lados; um pelo só é escuro ao comprido.
                        a = Math.max(a, s == 0 ? spot(least, m) : spot(least, m) * (1 - smooth(0.3f, 0.5f, (wideSide - m) / (wideSide + 0.05f))));
                    }
                    a *= strength;
                    for (int k = 0; k < 3; k++) c[k] += (MARK[k] - c[k]) * a;
                }
                if (hal > 0) {
                    float a = hal * Small.at(halo, wide.w, wide.h, (x + 0.5f) / hq - 0.5f, (y + 0.5f) / hq - 0.5f);
                    for (int k = 0; k < 3; k++) c[k] = 1 - (1 - c[k]) * (1 - Math.min(1, a * f.glow[k]));
                }
                float gain = 1;
                if (scan > 0) gain *= 1 - 0.13f * scan * (0.5f + 0.5f * (float) Math.cos(v * 2 * Math.PI * 240));
                if (vig > 0) gain *= shade(vig, u, v);
                float n = 0;
                if (tile != null) {
                    float X = x / step, Y = y / step, l = luma(c[0], c[1], c[2]);
                    int ix = (int) X, iy = (int) Y, a = (iy & TILE - 1) * TILE, b = ((iy + 1) & TILE - 1) * TILE, i0 = ix & TILE - 1, i1 = (ix + 1) & TILE - 1;
                    float fx = X - ix, fy = Y - iy;
                    n = ((tile[a + i0] * (1 - fx) + tile[a + i1] * fx) * (1 - fy) + (tile[b + i0] * (1 - fx) + tile[b + i1] * fx) * fy) * amount * weight(l);
                }
                o[(y - y0) * w + x] = 0xFF000000 | b8((c[0] * gain + n) * 255) << 16 | b8((c[1] * gain + n) * 255) << 8 | b8((c[2] * gain + n) * 255);
            }
            out.set(o, y0, y1 - y0);
            synchronized (done) { done[0] += y1 - y0; p.at(0.5f + 0.5f * done[0] / h); }
        } });
    }

    private static int[] all(Fusion.Img in) {
        if (in instanceof Pixels) return ((Pixels) in).p;
        int[] o = new int[in.w() * in.h()];
        in.get(o, 0, in.h());
        return o;
    }

    private static int shifted(int w, int h, int t, int uw, float U, int V) {
        int u = Math.max(0, Math.min(uw - 1, Math.round(U)));
        int x = t == 0 ? u : t == 90 ? V : t == 180 ? w - 1 - u : w - 1 - V, y = t == 0 ? V : t == 90 ? h - 1 - u : t == 180 ? h - 1 - V : u;
        return y * w + x;
    }

    /** Oito direções, para comparar um ponto com os dois lados opostos: num pelo, pelo menos um par também é escuro. */
    private static final float[] RING = new float[16];
    static { for (int k = 0; k < 8; k++) { RING[2 * k] = (float) Math.cos(k * Math.PI / 8); RING[2 * k + 1] = (float) Math.sin(k * Math.PI / 8); } }
    static final float[] SPOT = {0.009f, 0.024f}, MARK = {1, 0.16f, 0.30f};
    static float spot(float around, float middle) { return around < 0.16f ? 0 : smooth(0.22f, 0.42f, (around - middle) / (around + 0.05f)); }

    static float bright(float l) { return sq(smooth(0.62f, 1, l)); }
    /** O grão vê-se sobretudo nos meios-tons. */
    static float weight(float l) { return 0.35f + 2.6f * l * (1 - l); }
    static float shade(float amount, float u, float v) { float a = (u - 0.5f) * 2, b = (v - 0.5f) * 2, d = (float) Math.sqrt((a * a + b * b) / 2); return 1 - amount * smooth(0.45f, 1.05f, d); }

    /** Traço: c traz a cor já com a tabela e sai com o desenho. edge = força do contorno; u, v em frações do lado comprido. */
    static void ink(int kind, float edge, float l, float u, float v, float strength, float r, float g, float b, float[] c) {
        if (kind == 1) {
            // Três ou quatro tons por cor, pontos de impressão nas sombras e contorno a preto.
            float top = Math.max(0.02f, luma(c[0], c[1], c[2])), s = top * 4.5f, whole = (float) Math.floor(s), flat = (whole + smooth(0.35f, 0.65f, s - whole) + 0.25f) / 4.6f, k = flat / top;
            float a = (u + v) * 0.70711f / DOT, d = (u - v) * 0.70711f / DOT, x = fract(a) - 0.5f, y = fract(d) - 0.5f;
            float size = 0.46f * (float) Math.sqrt(clamp((0.52f - l) / 0.42f)), dot = 1 - 0.34f * (1 - smooth(size - 0.07f, size + 0.07f, (float) Math.sqrt(x * x + y * y))) * (size > 0.05f ? 1 : 0);
            float line = 1 - 0.94f * smooth(0.42f, 0.95f, edge);
            for (int i = 0; i < 3; i++) c[i] = clamp(c[i] * k * dot * line);
        } else {
            // Papel, contorno a lápis e tracejado onde há sombra.
            float line = smooth(0.10f, 0.85f, edge), a = (u + v * 1.25f) * 210, d = (u * 1.2f - v) * 190;
            float wave = 0.5f + 0.5f * (float) Math.cos(a * 2 * Math.PI), wave2 = 0.5f + 0.5f * (float) Math.cos(d * 2 * Math.PI);
            float dark = 0.42f * clamp((0.58f - l) / 0.5f) * (0.35f + 0.65f * wave) + 0.38f * clamp((0.30f - l) / 0.3f) * (0.3f + 0.7f * wave2);
            float paper = 0.965f - 0.06f * clamp(1 - l * 1.25f), t = clamp(paper * (1 - 0.86f * line) * (1 - dark));
            c[0] = r + (t - r) * strength; c[1] = g + (t * 0.99f - g) * strength; c[2] = b + (t * 0.965f - b) * strength;
            return;
        }
        if (strength < 1) { /* a cor já vem misturada pela tabela; o traço mistura-se aqui */ c[0] = r + (c[0] - r) * strength; c[1] = g + (c[1] - g) * strength; c[2] = b + (c[2] - b) * strength; }
    }

    /** Interpolação na tabela, para um ponto de 8 bits. */
    static void look(float[] t, int[] cell, float[] frac, int r, int g, int b, float[] o) {
        int i = 3 * (cell[b] * N * N + cell[g] * N + cell[r]), dg = 3 * N, db = 3 * N * N;
        float x = frac[r], y = frac[g], z = frac[b];
        for (int k = 0; k < 3; k++, i++) {
            float a = t[i] + (t[i + 3] - t[i]) * x, c = t[i + dg] + (t[i + dg + 3] - t[i + dg]) * x, d = t[i + db] + (t[i + db + 3] - t[i + db]) * x, e = t[i + db + dg] + (t[i + db + dg + 3] - t[i + db + dg]) * x;
            a += (c - a) * y; d += (e - d) * y;
            o[k] = a + (d - a) * z;
        }
    }

    // ---- mini planeta ----

    /**
     * Enrola uma panorâmica num planeta: o chão ao meio e o céu à volta. A emenda entre as pontas dissolve-se, e por isso
     * também funciona com panorâmicas que não dão a volta toda. out é quadrada.
     */
    static void planet(Fusion.Img in, final Fusion.Img out, Progress progress) throws Exception {
        final int w = in.w(), h = in.h(), n = out.w();
        final int[] px = all(in);
        progress.at(0.3f);
        final int seam = Math.max(4, w / 14), turn = w - seam;
        Fusion.strips(n, new Fusion.Strip() { @Override public void run(int y0, int y1) {
            int[] o = new int[n * (y1 - y0)];
            for (int y = y0; y < y1; y++) for (int x = 0; x < n; x++) {
                int r = 0, g = 0, b = 0;
                // Quatro amostras por ponto: perto do meio a panorâmica fica muito apertada.
                for (int s = 0; s < 4; s++) {
                    double a = (x + 0.25 + 0.5 * (s & 1)) / n * 2 - 1, c = (y + 0.25 + 0.5 * (s >> 1)) / n * 2 - 1, d = Math.sqrt(a * a + c * c);
                    double at = Math.atan2(a, -c) / (2 * Math.PI) + 0.5, up = d / 1.42;
                    // O chão ocupa o meio; para fora, o céu estica devagar.
                    double v = (1 - Math.pow(Math.min(1, up), 0.72)) * (h - 1), u = at * turn;
                    int p = pick(px, w, h, u, v);
                    if (u < seam) { float k = (float) (u / seam); p = mix(pick(px, w, h, u + turn, v), p, k * k * (3 - 2 * k)); }
                    r += (p >> 16) & 255; g += (p >> 8) & 255; b += p & 255;
                }
                o[(y - y0) * n + x] = 0xFF000000 | (r + 2 >> 2) << 16 | (g + 2 >> 2) << 8 | b + 2 >> 2;
            }
            out.set(o, y0, y1 - y0);
        } });
        progress.at(1);
    }

    private static int pick(int[] p, int w, int h, double x, double y) {
        int ix = (int) Math.max(0, Math.min(w - 2, x)), iy = (int) Math.max(0, Math.min(h - 2, y)), i = iy * w + ix;
        float fx = (float) Math.max(0, Math.min(1, x - ix)), fy = (float) Math.max(0, Math.min(1, y - iy));
        return mix(mix(p[i], p[i + 1], fx), mix(p[i + w], p[i + w + 1], fx), fy);
    }

    private static int mix(int a, int b, float k) {
        int o = 0;
        for (int s = 0; s < 24; s += 8) { int x = (a >> s) & 255, y = (b >> s) & 255; o |= Math.round(x + (y - x) * k) << s; }
        return o;
    }

    // ---- dupla exposição ----

    /** Junta a luz de duas fotos, cada uma com um pouco menos, para o conjunto não rebentar. */
    static void both(final Fusion.Img a, final Fusion.Img b, final Fusion.Img out) throws Exception {
        final int w = a.w(), h = a.h();
        if (b.w() != w || b.h() != h) throw new Exception("tamanhos diferentes");
        final int[] dim = new int[256];
        for (int i = 0; i < 256; i++) dim[i] = Math.round(255 * (1 - 0.86f * (float) Math.pow(i / 255f, 1.12)));
        final Object lock = new Object();
        Fusion.strips(h, new Fusion.Strip() { @Override public void run(int y0, int y1) {
            int[] p = new int[w * (y1 - y0)], q = new int[p.length];
            synchronized (lock) { a.get(p, y0, y1 - y0); b.get(q, y0, y1 - y0); }
            for (int i = 0; i < p.length; i++) {
                int o = 0xFF000000;
                for (int s = 0; s < 24; s += 8) o |= Math.min(255, 255 - dim[(p[i] >> s) & 255] * dim[(q[i] >> s) & 255] / 255) << s;
                p[i] = o;
            }
            out.set(p, y0, y1 - y0);
        } });
    }
}
