package io.github.datharniel.lente;

/**
 * Arrasto: muitas fotos seguidas numa só exposição comprida, à mão. O que está parado fica nítido porque as fotos se
 * alinham primeiro; a água, as nuvens e as pessoas desfazem-se na média. De noite, as luzes que passam deixam rasto.
 */
final class Trail {
    private Trail() {}

    private static final int[] LINEAR = new int[256];
    private static final byte[] SRGB = new byte[4097];
    static {
        for (int i = 0; i < 256; i++) { double v = i / 255.0; LINEAR[i] = (int) Math.round(65535 * (v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4))); }
        // A tabela de volta é em raiz, para ter resolução nas sombras.
        for (int i = 0; i <= 4096; i++) { double v = i / 4096.0; v *= v; SRGB[i] = (byte) Math.round(255 * (v <= 0.0031308 ? v * 12.92 : 1.055 * Math.pow(v, 1 / 2.4) - 0.055)); }
    }

    private static int back(float linear) { return SRGB[(int) (Math.sqrt(Math.max(0, Math.min(1, linear / 65535))) * 4096)] & 255; }
    private static int light(int c) { return (54 * ((c >> 16) & 255) + 183 * ((c >> 8) & 255) + 19 * (c & 255)) >> 8; }

    /** lights: guardar o rasto das luzes, para cenas escuras. */
    static Fusion.Img run(final Fusion.Source src, final boolean lights) throws Exception {
        final int n = src.count();
        final Fusion.Gray[][] pyr = new Fusion.Gray[n][];
        double[] sharp = new double[n];
        int refI = 0;
        for (int i = 0; i < n; i++) {
            Fusion.Img m = src.open(i);
            Fusion.Gray q = Fusion.quarter(m);
            src.close(m);
            sharp[i] = Fusion.sharpness(q);
            pyr[i] = Fusion.pyramid(q);
            if (sharp[i] > sharp[refI]) refI = i;
            src.progress(0.3f * (i + 1) / n);
        }
        final Fusion.Img ref = src.open(refI);
        final int w = ref.w(), h = ref.h(), size = w * h;
        // Somas em luz linear: é assim que uma exposição comprida junta a luz.
        final int[] r = new int[size], g = new int[size], b = new int[size], top = lights ? new int[size] : null;
        final byte[] count = new byte[size];
        double[] before = Fusion.identity();
        double close = Double.MAX_VALUE;
        // Da referência para trás e depois para a frente, para a posição anterior ser sempre a de uma foto vizinha.
        for (int q = 0; q < n; q++) {
            int i = q <= refI ? refI - q : q;
            if (q == refI + 1) before = Fusion.identity();
            final Fusion.Img cur = i == refI ? ref : src.open(i);
            // Uma foto muito tremida só estragava o que está parado.
            if (i == refI || sharp[i] > 0.35 * sharp[refI]) {
                final double[] t = i == refI ? new double[]{1, 0, 0, 0, 1, 0} : Fusion.align(ref, pyr[refI], cur, pyr[i], before);
                // Uma foto mal alinhada punha sombras à volta do que está parado: antes menos fotos do que essa.
                double off = i == refI ? 0 : Fusion.agree(pyr[refI][0], pyr[i][0], t);
                if (i != refI) close = Math.min(close, off);
                final boolean good = off <= close * 2.5 + 3;
                if (good) before = t;
                // Para o rasto das luzes um desvio de uns píxeis não se nota, e uma falha sim.
                if ((good || lights) && Math.abs(t[0] - 1) < 0.08 && Math.abs(t[4] - 1) < 0.08) Fusion.strips(h, new Fusion.Strip() { @Override public void run(int y0, int y1) {
                    int[] p = Fusion.warp(cur, t, w, y0, y1);
                    for (int k = 0, o = y0 * w; k < p.length; k++, o++) {
                        int c = p[k];
                        if (c == 0) continue;
                        if (top != null && (top[o] == 0 || light(c) > light(top[o]))) top[o] = c;
                        if (!good) continue;
                        r[o] += LINEAR[(c >> 16) & 255] >> 2; g[o] += LINEAR[(c >> 8) & 255] >> 2; b[o] += LINEAR[c & 255] >> 2;
                        count[o]++;
                    }
                } });
            }
            if (i != refI) { src.close(cur); pyr[i] = null; }
            src.progress(0.3f + 0.65f * (q + 1) / n);
        }
        src.close(ref);
        final Fusion.Img out = src.create(w, h);
        Fusion.strips(h, new Fusion.Strip() { @Override public void run(int y0, int y1) {
            int a0 = Math.max(0, y0 - 1), a1 = Math.min(h, y1 + 1);
            int[] p = new int[w * (a1 - a0)], o = new int[w * (y1 - y0)];
            for (int i = 0, k = a0 * w; i < p.length; i++, k++) {
                float q = 4f / Math.max(1, count[k]);
                int c = back(r[k] * q) << 16 | back(g[k] * q) << 8 | back(b[k] * q);
                if (top != null) {
                    // Rasto: onde passou uma luz muito mais clara do que o resto do tempo.
                    int hi = light(top[k]), lo = light(c);
                    float a = Optics.clamp((hi - lo - 45) / 60f, 0, 1) * Optics.clamp((hi - 130) / 60f, 0, 1);
                    if (a > 0) { int z = 0; for (int s = 0; s < 24; s += 8) z |= Math.round(((c >> s) & 255) * (1 - a) + ((top[k] >> s) & 255) * a) << s; c = z; }
                }
                p[i] = 0xFF000000 | c;
            }
            // A média tira grão e um pouco de nitidez: devolve-se metade dela.
            for (int y = y0; y < y1; y++) for (int x = 0; x < w; x++) {
                int i = (y - a0) * w + x, c = p[i];
                if (x > 0 && x < w - 1 && y > 0 && y < h - 1) {
                    int near = (light(p[i - 1]) + light(p[i + 1]) + light(p[i - w]) + light(p[i + w])) / 4, e = Math.round((light(c) - near) * 0.45f);
                    c = 0xFF000000 | b8(((c >> 16) & 255) + e) << 16 | b8(((c >> 8) & 255) + e) << 8 | b8((c & 255) + e);
                }
                o[(y - y0) * w + x] = c;
            }
            out.set(o, y0, y1 - y0);
        } });
        src.progress(1);
        return out;
    }

    private static int b8(int v) { return v < 0 ? 0 : Math.min(255, v); }
}
