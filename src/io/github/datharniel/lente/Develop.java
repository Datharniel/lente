package io.github.datharniel.lente;

import java.util.Arrays;

/** Revelação: do resultado linear da RawFusion para uma fotografia. Tira o grão que sobra, abre as sombras, segura as luzes e afia. */
final class Develop {
    private Develop() {}

    static final class Look {
        /** Brilho médio pretendido (0..1, em sRGB), ou menor que 0 para escolher sozinho. */
        float target = -1;
        /** Quanto grão tirar: 0 nada, 1 tudo o que se conseguir. */
        float luma = 0.7f, chroma = 1;
        /** Contraste de texturas: 0 = tal como foram vistas. */
        float clarity = 0.22f;
        float sharpen = 0.8f, shadows = 1, saturation = 1.06f;
        /** Brilhos (0..255, por ordem) da foto normal da mesma cena; a revelação aproxima-se da distribuição deles. */
        float[] reference;
        float match = 0.6f;
        /** Só para medir: sem tons nem nitidez, com este ganho. */
        float plain = 0;
        /** Um ponto isolado pode ser uma estrela: não se apaga. */
        boolean stars;
        /** Tons já decididos noutra foto da mesma série, para saírem todas iguais; se vier vazio, fica com os desta. */
        Fixed fixed;
        /** Para Ultra HDR: preenche-se com o que as luzes desta foto tinham a mais. */
        Glow glow;
    }

    static final class Fixed { float exposure, black, stretch; float[] curve; boolean set; }

    /** Mapa de ganho a um quarto do tamanho: 0..255 = 0..max stops a mais num ecrã HDR. */
    static final class Glow { int w, h; byte[] map; float max; }

    private static final int GLOW = 4;
    private static final float GLOW_MAX = 2.3f;

    private static final float SCALE = 65535 / 2.9f;   // raiz de RANGE + folga cabe em 2,9

    static void run(final RawFusion.Linear in, final RawFusion.Meta m, final Look look, final Fusion.Img out, final RawFusion.Progress progress) throws Exception {
        final int w = in.w, h = in.h, hw = w / 2, hh = h / 2;
        // A raiz com esta folga torna o grão igual em sombras e luzes.
        final float bias = Math.max(1e-6f, m.o / m.s);
        final float unit = (float) Math.sqrt(m.s) / 2;
        final float sr = unit * (float) Math.sqrt(m.wb[0]) * 1.15f, sg = unit * (float) Math.sqrt(m.wb[1]), sb = unit * (float) Math.sqrt(m.wb[2]) * 1.15f;
        final float sigmaL = (float) Math.sqrt(sr * sr + 4 * sg * sg + sb * sb) / 4;
        final float sigmaC = (float) Math.sqrt((sr * sr + sb * sb) / 2 + sg * sg) / 1.6f;

        final float[] dec = new float[65536];
        for (int i = 0; i < dec.length; i++) { float v = i / 65535f; dec[i] = v * v * RawFusion.RANGE - RawFusion.LIFT; }

        // Luminância inteira, cor a metade: a vista não nota e o grão de cor desaparece muito melhor.
        char[] luma = new char[w * h];
        float[] u = new float[hw * hh], v = new float[hw * hh];
        final char[] l0 = luma;
        final float[] u0 = u, v0 = v;
        final float biasL = bias * (m.wb[0] + 2 * m.wb[1] + m.wb[2]) / 4, residual = residual(in);
        final float br = bias * m.wb[0], bg = bias * m.wb[1], bb = bias * m.wb[2];
        Fusion.strips(h, new Fusion.Strip() { @Override public void run(int a, int z) {
            for (int y = a; y < z; y++) for (int x = 0, i = y * w; x < w; x++, i++) {
                float r = root(dec[in.r[i]] + br), g = root(dec[in.g[i]] + bg), b = root(dec[in.b[i]] + bb);
                l0[i] = code((r + 2 * g + b) / 4);
                if (x / 2 < hw && y / 2 < hh) { int k = (y / 2) * hw + x / 2; u0[k] += (r - g) / 4; v0[k] += (b - g) / 4; }
            }
        } });
        in.r = in.g = in.b = null;
        progress.at(0.79f);

        final float[] half = shrink(luma, w, h);
        if (look.chroma > 0) {
            float[] u1 = new float[u.length], v1 = new float[u.length];
            for (int step = 1; step <= 16; step *= 2) {
                chroma(half, u, v, u1, v1, hw, hh, step, in.grain, (w + 1) / 2, sigmaL, sigmaC * (step == 1 ? 1 : 0.75f));
                float[] t = u; u = u1; u1 = t; t = v; v = v1; v1 = t;
            }
        }
        progress.at(0.84f);
        if (look.luma > 0) {
            char[] a = luma, b = new char[luma.length];
            int steps = 0;
            if (!look.stars) { despeckle(a, b, w, h, in.grain, (w + 1) / 2, sigmaL); char[] t = a; a = b; b = t; }
            // Nas sombras em que o sinal mal se distingue do grão, o filtro aperta: ali não há detalhe a perder.
            float[] weak = Fusion.blur2(half, hw, hh, 2);
            for (int i = 0; i < weak.length; i++) {
                float n = (in.grain[(i / hw) * ((w + 1) / 2) + i % hw] & 255) / 100f + 0.01f, l = Math.max(1e-3f, weak[i]);
                float snr = Math.max(0, l * l - biasL) / (2 * l * sigmaL * n);
                weak[i] = Math.max(0, Math.min(1, 1 - snr / 9));
            }
            weak = Fusion.blur2(weak, hw, hh, 2);
            for (int step = 1; step <= 16; step *= 2) {
                luma(a, b, w, h, step, in.grain, (w + 1) / 2, sigmaL, look.luma * (step == 1 ? 1 : step <= 4 ? 0.8f : sigmaL * residual > 0.006f && step == 8 ? 0.8f : 0), weak, hw, hh);
                char[] t = a; a = b; b = t; steps++;
            }
            luma = a;
        }
        progress.at(0.9f);

        final char[] lf = luma;
        final float[] uf = u, vf = v;
        final Tone tone = look.plain > 0 ? null : new Tone(lf, uf, vf, w, h, hw, hh, m, bias, in.frames, look);
        progress.at(0.93f);
        final float[] c = m.ccm;
        final Glow glow = tone == null ? null : look.glow;
        if (glow != null) { glow.w = w / GLOW; glow.h = h / GLOW; glow.map = new byte[glow.w * glow.h]; }
        final float[] all = tone == null ? null : new float[]{c[0], c[1], c[2], c[3], c[4], c[5], c[6], c[7], c[8], br, bg, bb, look.sharpen, sigmaL, SCALE, tone.exposure, tone.shadows, tone.saturation, tone.clarity, tone.floor, tone.black, tone.stretch, 0};
        Fusion.strips(h, new Fusion.Strip() { @Override public void run(int y0, int y1) {
            int[] o = new int[w * (y1 - y0)];
            if (Native.ON && tone != null && Native.finish(new int[]{w, h, hw, hh, y0, y1, tone.w, tone.h}, all, lf, uf, vf, tone.a, tone.b, SRGB, tone.curve, o)) {
                if (glow != null) glow(glow, tone, lf, uf, vf, w, hw, br, bg, bb, c, o, y0, y1);
                out.set(o, y0, y1 - y0);
                return;
            }
            for (int y = y0; y < y1; y++) {
                float cy = (y - 0.5f) / 2;
                int jy = Math.max(0, Math.min(hh - 2, (int) Math.floor(cy)));
                float fy = Math.max(0, Math.min(1, cy - jy));
                int seed = y * 7919 + 17;
                for (int x = 0; x < w; x++) {
                    int i = y * w + x;
                    float l = lf[i] / SCALE;
                    float cx = (x - 0.5f) / 2;
                    int jx = Math.max(0, Math.min(hw - 2, (int) Math.floor(cx)));
                    float fx = Math.max(0, Math.min(1, cx - jx));
                    int k = jy * hw + jx;
                    float a = (1 - fx) * (1 - fy), b = fx * (1 - fy), d = (1 - fx) * fy, e = fx * fy;
                    float cu = uf[k] * a + uf[k + 1] * b + uf[k + hw] * d + uf[k + hw + 1] * e;
                    float cv = vf[k] * a + vf[k + 1] * b + vf[k + hw] * d + vf[k + hw + 1] * e;
                    if (tone != null && look.sharpen > 0) l = sharpen(lf, w, h, x, y, l, look.sharpen, sigmaL);
                    float g = l - (cu + cv) / 4, r = Math.max(0, g + cu), bl = Math.max(0, g + cv);
                    g = Math.max(0, g);
                    r = r * r - br; g = g * g - bg; bl = bl * bl - bb;
                    float rr = c[0] * r + c[1] * g + c[2] * bl, gg = c[3] * r + c[4] * g + c[5] * bl, b2 = c[6] * r + c[7] * g + c[8] * bl;
                    int px;
                    if (tone == null) px = pack(rr * look.plain, gg * look.plain, b2 * look.plain, 0);
                    else {
                        seed = seed * 1103515245 + 12345;
                        px = tone.apply(rr, gg, b2, x, y, ((seed >> 16) & 255) / 255f - 0.5f);
                    }
                    o[(y - y0) * w + x] = px;
                }
            }
            if (glow != null) glow(glow, tone, lf, uf, vf, w, hw, br, bg, bb, c, o, y0, y1);
            out.set(o, y0, y1 - y0);
        } });
        if (glow != null) {
            int top = 0;
            for (byte b : glow.map) top = Math.max(top, b & 255);
            // Uma cena sem luzes fortes fica igual em qualquer ecrã: não leva mapa.
            glow.max = GLOW_MAX * top / 255;
            if (glow.max < 0.35f) glow.map = null;
            else for (int i = 0; i < glow.map.length; i++) glow.map[i] = (byte) ((glow.map[i] & 255) * 255 / top);
        }
        progress.at(1);
    }

    private static final float[] LINEAR = new float[256];
    static { for (int i = 0; i < 256; i++) { double v = i / 255.0; LINEAR[i] = (float) (v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4)); } }

    /** Quantos stops a fotografia comprimiu em cada zona clara: é isso que um ecrã HDR pode devolver. */
    private static void glow(Glow g, Tone tone, char[] l, float[] u, float[] v, int w, int hw, float br, float bg, float bb, float[] c, int[] o, int y0, int y1) {
        for (int y = y0 / GLOW; y < Math.min(g.h, y1 / GLOW); y++) for (int x = 0; x < g.w; x++) {
            float s = 0, su = 0, sv = 0, shown = 0;
            for (int j = 0; j < GLOW; j++) for (int i = 0, k = (y * GLOW + j) * w + x * GLOW, q = (y * GLOW + j - y0) * w + x * GLOW; i < GLOW; i++, k++, q++) {
                s += l[k];
                shown += 0.2126f * LINEAR[(o[q] >> 16) & 255] + 0.7152f * LINEAR[(o[q] >> 8) & 255] + 0.0722f * LINEAR[o[q] & 255];
            }
            for (int j = 0; j < GLOW / 2; j++) for (int i = 0; i < GLOW / 2; i++) { int k = (y * GLOW / 2 + j) * hw + x * GLOW / 2 + i; su += u[k]; sv += v[k]; }
            s /= GLOW * GLOW * SCALE; su /= GLOW * GLOW / 4f; sv /= GLOW * GLOW / 4f; shown /= GLOW * GLOW;
            float gr = Math.max(0, s - (su + sv) / 4), r = Math.max(0, s - (su + sv) / 4 + su), b = Math.max(0, s - (su + sv) / 4 + sv);
            float scene = Tone.luminance(c, r * r - br, gr * gr - bg, b * b - bb);
            float extra = Tone.log(Math.max(1e-4f, scene)) + tone.exposure - Tone.log(Math.max(1e-4f, shown));
            // Só as luzes: os tons médios ficam iguais aos da fotografia normal.
            float k = Math.max(0, Math.min(1, (shown - 0.3f) / 0.3f)), stops = 0.8f * Math.max(0, extra - 0.35f) * k * k * (3 - 2 * k);
            g.map[y * g.w + x] = (byte) Math.round(255 * Math.min(1, stops / GLOW_MAX));
        }
    }

    /** Grão médio que sobrou, face a uma só foto. */
    private static float residual(RawFusion.Linear in) {
        long s = 0;
        for (int i = 0; i < in.grain.length; i += 16) s += in.grain[i] & 255;
        return s / (100f * Math.max(1, in.grain.length / 16));
    }

    private static float root(float x) { return x <= 0 ? 0 : (float) Math.sqrt(x); }
    private static char code(float l) { return (char) Math.max(0, Math.min(65535, l * SCALE + 0.5f)); }

    private static float[] shrink(char[] l, int w, int h) {
        int hw = w / 2, hh = h / 2;
        float[] o = new float[hw * hh];
        for (int y = 0; y < hh; y++) for (int x = 0, i = 2 * y * w; x < hw; x++, i += 2)
            o[y * hw + x] = (l[i] + l[i + 1] + l[i + w] + l[i + w + 1]) / (4 * SCALE);
        return o;
    }

    /** Cor: média alargada que não atravessa contornos de luz nem de cor. */
    private static void chroma(final float[] l, final float[] u, final float[] v, final float[] ou, final float[] ov, final int w, final int h, final int step,
                               final byte[] grain, final int gw, final float sigmaL, final float sigmaC) throws Exception {
        Fusion.strips(h, new Fusion.Strip() { @Override public void run(int y0, int y1) {
            if (Native.ON) {   // cada faixa no seu vetor: o JNI não garante que vários threads escrevam no mesmo
                int n = (y1 - y0) * w;
                float[] a = new float[n], b = new float[n];
                if (Native.chroma(l, u, v, a, b, w, h, y0, y1, step, grain, gw, sigmaL, sigmaC)) { System.arraycopy(a, 0, ou, y0 * w, n); System.arraycopy(b, 0, ov, y0 * w, n); return; }
            }
            for (int y = y0; y < y1; y++) for (int x = 0; x < w; x++) {
                int i = y * w + x;
                float n = (grain[y * gw + x] & 255) / 100f + 0.02f;
                float kl = 1 / (sq(3.2f * sigmaL * n) + 1e-7f), kc = 1 / (sq(3.0f * sigmaC * n) + 1e-7f);
                float sw = 4, su = 4 * u[i], sv = 4 * v[i];
                for (int j = -1; j <= 1; j++) {
                    int yy = y + j * step;
                    if (yy < 0 || yy >= h) continue;
                    for (int q = -1; q <= 1; q++) {
                        int xx = x + q * step;
                        if ((j | q) == 0 || xx < 0 || xx >= w) continue;
                        int k = yy * w + xx;
                        float d = sq(l[k] - l[i]) * kl + (sq(u[k] - u[i]) + sq(v[k] - v[i])) * kc;
                        if (d > 9) continue;
                        float f = (j == 0 || q == 0 ? 2 : 1) * RawFusion.exp(d);
                        sw += f; su += f * u[k]; sv += f * v[k];
                    }
                }
                ou[i] = su / sw; ov[i] = sv / sw;
            }
        } });
    }

    private static float sq(float x) { return x * x; }

    /**
     * Onde algo se mexeu só há uma foto, e o grão dela traz pontos isolados que o filtro seguinte não apaga por serem
     * demasiado diferentes dos vizinhos. Aqui encostam-se ao segundo vizinho mais extremo. Onde há várias fotos
     * juntas não se mexe: um ponto pode ser uma estrela.
     */
    private static void despeckle(final char[] l, final char[] out, final int w, final int h, final byte[] grain, final int gw, final float sigma) throws Exception {
        Fusion.strips(h, new Fusion.Strip() { @Override public void run(int y0, int y1) {
            for (int y = y0; y < y1; y++) for (int x = 0; x < w; x++) {
                int i = y * w + x, c = l[i];
                out[i] = (char) c;
                float n = (grain[(y >> 1) * gw + (x >> 1)] & 255) / 100f;
                if (n < 0.45f || x < 1 || y < 1 || x >= w - 1 || y >= h - 1) continue;
                int lo = 65535, lo2 = 65535, hi = 0, hi2 = 0;
                for (int j = -w; j <= w; j += w) for (int q = -1; q <= 1; q++) {
                    if ((j | q) == 0) continue;
                    int v = l[i + j + q];
                    if (v < lo) { lo2 = lo; lo = v; } else if (v < lo2) lo2 = v;
                    if (v > hi) { hi2 = hi; hi = v; } else if (v > hi2) hi2 = v;
                }
                float k = Math.min(1, (n - 0.45f) * 5);
                if (c < lo2) out[i] = (char) (c + (lo2 - c) * k); else if (c > hi2) out[i] = (char) (c + (hi2 - c) * k);
            }
        } });
    }

    private static void luma(final char[] l, final char[] out, final int w, final int h, final int step, final byte[] grain, final int gw, final float sigma, final float strength,
                             final float[] weak, final int hw, final int hh) throws Exception {
        Fusion.strips(h, new Fusion.Strip() { @Override public void run(int y0, int y1) {
            if (Native.ON) {
                char[] a = new char[(y1 - y0) * w];
                if (Native.luma(l, a, w, h, y0, y1, step, grain, gw, sigma * SCALE, strength, weak, hw, hh)) { System.arraycopy(a, 0, out, y0 * w, a.length); return; }
            }
            for (int y = y0; y < y1; y++) for (int x = 0; x < w; x++) {
                int i = y * w + x;
                float n = (grain[(y >> 1) * gw + (x >> 1)] & 255) / 100f + 0.01f;
                float d0 = weak[Math.min(hh - 1, y >> 1) * hw + Math.min(hw - 1, x >> 1)];
                // Uma só foto tem mais grão do que o resto da imagem: limpa-se quase por completo, para não se notar a emenda.
                float amount = strength <= 0 && d0 <= 0 ? 0 : strength + (1 - strength) * Math.max(d0, strength > 0 ? Math.min(0.8f, Math.max(0, (n - 0.45f) * 3)) : 0);
                if (amount <= 0.01f) { out[i] = l[i]; continue; }
                float fall = step == 1 ? 1 : step == 2 ? 1.6f : step == 4 ? 2.6f : 4;
                float k2 = 1 / sq((2.4f + 0.5f * d0) * sigma * n * SCALE / (fall + (1.3f - fall) * d0) + 1);
                float c = l[i], sw = 4, s = 4 * c;
                for (int j = -1; j <= 1; j++) {
                    int yy = y + j * step;
                    if (yy < 0 || yy >= h) continue;
                    for (int q = -1; q <= 1; q++) {
                        int xx = x + q * step;
                        if ((j | q) == 0 || xx < 0 || xx >= w) continue;
                        float v = l[yy * w + xx], d = sq(v - c) * k2;
                        if (d > 9) continue;
                        float f = (j == 0 || q == 0 ? 2 : 1) * RawFusion.exp(d);
                        sw += f; s += f * v;
                    }
                }
                out[i] = (char) (c + (s / sw - c) * amount + 0.5f);
            }
        } });
    }

    /** Nitidez em dois raios, só acima do grão e sem auréolas. */
    private static float sharpen(char[] l, int w, int h, int x, int y, float c, float amount, float sigma) {
        if (x < 2 || y < 2 || x >= w - 2 || y >= h - 2) return c;
        int i = y * w + x;
        float n = l[i - w], s = l[i + w], e = l[i + 1], o = l[i - 1];
        float ne = l[i - w + 1], no = l[i - w - 1], se = l[i + w + 1], so = l[i + w - 1];
        float near = (4 * l[i] + 2 * (n + s + e + o) + ne + no + se + so) / 16;
        float far = (n + s + e + o + ne + no + se + so + l[i - 2] + l[i + 2] + l[i - 2 * w] + l[i + 2 * w]) / 12;
        float d = (l[i] - near) * 1.5f + (l[i] - far) * 0.6f, floor = sigma * SCALE * 0.35f;
        d = d > floor ? d - floor : d < -floor ? d + floor : 0;
        float hi = Math.max(l[i], Math.max(Math.max(n, s), Math.max(e, o))), lo = Math.min(l[i], Math.min(Math.min(n, s), Math.min(e, o)));
        float room = (hi - lo) * 0.18f;
        return Math.max(0, Math.max(lo - room, Math.min(hi + room, l[i] + d * amount)) / SCALE);
    }

    private static final int GAMMA = 4096;
    private static final float[] SRGB = new float[GAMMA + 2];
    static {
        for (int i = 0; i < SRGB.length; i++) { double v = i / (double) GAMMA; v *= v; SRGB[i] = (float) (v <= 0.0031308 ? v * 12.92 : 1.055 * Math.pow(v, 1 / 2.4) - 0.055); }
    }
    /** Linear 0..1 para sRGB 0..1; a tabela é em raiz, para ter resolução nas sombras. */
    static float srgb(float v) {
        if (v <= 0) return 0;
        if (v >= 1) return 1;
        float p = (float) Math.sqrt(v) * GAMMA;
        int i = (int) p;
        return SRGB[i] + (SRGB[i + 1] - SRGB[i]) * (p - i);
    }

    private static int pack(float r, float g, float b, float dither) {
        return 0xFF000000 | b8(srgb(r) * 255 + dither) << 16 | b8(srgb(g) * 255 + dither) << 8 | b8(srgb(b) * 255 + dither);
    }
    private static int b8(float v) { return v <= 0 ? 0 : v >= 255 ? 255 : (int) (v + 0.5f); }

    /** Tons: uma curva global sobre a luz de cada zona, com o detalhe intacto por cima. */
    private static final class Tone {
        private static final int D = 8;
        final int w, h;
        /** Base local em log2, como a·l + b (filtro guiado), em baixa resolução. */
        final float[] a, b;
        float exposure;
        final float shadows, saturation, clarity;
        /** Abaixo disto é tudo grão: as curvas não o tratam como luz. */
        final float floor;

        Tone(final char[] l, final float[] u, final float[] v, final int fw, final int fh, final int hw, final int hh, final RawFusion.Meta m, final float bias, int frames, Look look) throws Exception {
            w = Math.max(2, fw / D); h = Math.max(2, fh / D);
            shadows = look.shadows; saturation = look.saturation; clarity = look.clarity;
            floor = 5e-5f + 0.06f * bias / (float) Math.sqrt(Math.max(1, frames));
            final float[] lum = new float[w * h];
            final float[] c = m.ccm;
            Fusion.strips(h, new Fusion.Strip() { @Override public void run(int y0, int y1) { for (int y = y0; y < y1; y++) for (int x = 0; x < w; x++) {
                float s = 0, su = 0, sv = 0;
                for (int j = 0; j < D; j++) for (int i = 0; i < D; i++) s += l[Math.min(fh - 1, y * D + j) * fw + Math.min(fw - 1, x * D + i)];
                for (int j = 0; j < D / 2; j++) for (int i = 0; i < D / 2; i++) { int k = Math.min(hh - 1, y * D / 2 + j) * hw + Math.min(hw - 1, x * D / 2 + i); su += u[k]; sv += v[k]; }
                s /= D * D * SCALE; su /= D * D / 4f; sv /= D * D / 4f;
                float g = s - (su + sv) / 4, r = Math.max(0, g + su), bl = Math.max(0, g + sv);
                g = Math.max(0, g);
                r = r * r - bias * m.wb[0]; g = g * g - bias * m.wb[1]; bl = bl * bl - bias * m.wb[2];
                lum[y * w + x] = log(Math.max(0, luminance(c, r, g, bl)) + floor);
            } } });
            // Filtro guiado: separa a luz de cada zona dos pormenores sem criar auréolas.
            int rad = Math.max(4, Math.max(w, h) / 18);
            float[] sq = new float[lum.length];
            for (int i = 0; i < sq.length; i++) sq[i] = lum[i] * lum[i];
            float[] mean = Fusion.blur2(lum, w, h, rad), var = Fusion.blur2(sq, w, h, rad);
            float[] ka = new float[lum.length], kb = new float[lum.length];
            for (int i = 0; i < ka.length; i++) { float s = Math.max(0, var[i] - mean[i] * mean[i]); ka[i] = s / (s + 0.35f); kb[i] = mean[i] * (1 - ka[i]); }
            a = Fusion.blur2(ka, w, h, rad); b = Fusion.blur2(kb, w, h, rad);

            if (look.fixed != null && look.fixed.set) {
                stat = statBase = null;
                exposure = look.fixed.exposure; black = look.fixed.black; stretch = look.fixed.stretch; curve = look.fixed.curve;
                return;
            }
            float target = look.target > 0 ? Math.max(0.12f, Math.min(0.62f, look.target)) : 0.42f;
            // Para as estatísticas chega uma zona em cada cinco, espalhadas.
            int few = lum.length > 60000 ? 5 : 1;
            stat = new float[lum.length / few]; statBase = new float[stat.length];
            for (int i = 0; i < stat.length; i++) { int k = i * few; stat[i] = lum[k]; statBase[i] = a[k] * lum[k] + b[k]; }
            for (int round = 0; round < 3; round++) { expose(target); levels(); }
            expose(target);
            if (look.reference != null && look.reference.length > 200) follow(look.reference, look.match);
            if (look.fixed != null) { look.fixed.exposure = exposure; look.fixed.black = black; look.fixed.stretch = stretch; look.fixed.curve = curve; look.fixed.set = true; }
        }

        /** Luz e luz da zona de alguns pontos, em log2. */
        private final float[] stat, statBase;

        /** Curva final, em sRGB, de 256 passos; null = nenhuma. */
        private float[] curve;

        /**
         * Aproxima a distribuição de brilhos à da foto normal, que já traz o gosto do fabricante para esta cena, sem
         * lhe herdar os defeitos: nunca empurra luzes para o branco e a inclinação fica entre limites.
         */
        private void follow(float[] ref, float amount) {
            float[] v = new float[stat.length];
            for (int i = 0; i < v.length; i++) v[i] = level(tone(i));
            Arrays.sort(v);
            float[] c = new float[257];
            int k = 0;
            for (int i = 0; i <= 256; i++) {
                float x = i / 256f;
                while (k < v.length && v[k] < x) k++;
                float q = k / (float) v.length * (ref.length - 1);
                int j = Math.min(ref.length - 2, (int) q);
                float y = (ref[j] + (ref[j + 1] - ref[j]) * (q - j)) / 255f;
                c[i] = x + (y - x) * amount;
            }
            // Fora do que a cena tem, a curva segue a direito até ao preto e ao branco.
            int a = Math.max(1, (int) (v[(int) (v.length * 0.01f)] * 256)), b = Math.min(255, (int) (v[(int) (v.length * 0.99f)] * 256));
            for (int i = 0; i < a; i++) c[i] = c[a] * i / a;
            float top = Math.min(1, Math.max(c[b], 0.97f));
            for (int i = b + 1; i <= 256; i++) c[i] = c[b] + (top - c[b]) * (i - b) / (256f - b);
            // Alisa e limita a inclinação.
            for (int round = 0; round < 3; round++) {
                float[] s = c.clone();
                for (int i = 1; i < 256; i++) { float m = 0; int n = 0; for (int j = Math.max(0, i - 8); j <= Math.min(256, i + 8); j++) { m += c[j]; n++; } s[i] = m / n; }
                c = s;
            }
            curve = new float[257];
            curve[0] = 0;
            for (int i = 1; i <= 256; i++) curve[i] = curve[i - 1] + Math.max(0.45f, Math.min(1.9f, (c[i] - c[i - 1]) * 256)) / 256;
            // Se os limites desviaram a curva, acerta-se o meio da cena.
            float mid = v[v.length / 2], off = at(c, mid) - at(curve, mid);
            for (int i = 1; i <= 256; i++) { float x = i / 256f; curve[i] = Math.max(0, Math.min(1, curve[i] + off * Math.min(1, 4 * x) * Math.min(1, 4 * (1 - x)))); }
        }

        private static float at(float[] c, float x) {
            x = Math.max(0, Math.min(0.99999f, x)) * 256;
            int i = (int) x;
            return c[i] + (c[i + 1] - c[i]) * (x - i);
        }

        /** Preto e branco da fotografia, em sRGB: r' = (r - black) · stretch. */
        private float black, stretch = 1;

        private void expose(float target) {
            float lo = -6, hi = 12;
            for (int it = 0; it < 18; it++) {
                exposure = (lo + hi) / 2;
                double s = 0;
                for (int i = 0; i < stat.length; i++) s += level(tone(i));
                if (s / stat.length < target) lo = exposure; else hi = exposure;
            }
        }

        private float tone(int i) { return srgb(knee((float) ((Math.exp(stat[i] * 0.6931472) - floor) * Math.exp(gain(statBase[i]) * 0.6931472)))); }

        private float level(float v) { return Math.max(0, Math.min(1, (v - black) * stretch)); }

        /** Dá um preto e um branco à cena, sem exagerar quando ela não os tem. */
        private void levels() {
            float[] v = new float[stat.length];
            for (int i = 0; i < v.length; i++) v[i] = tone(i);
            Arrays.sort(v);
            float low = v[(int) (v.length * 0.003f)], high = v[(int) (v.length * 0.996f)];
            black = Math.max(0, Math.min(0.09f, low - 0.02f));
            stretch = 1 / (Math.max(0.84f, Math.min(1, high + 0.025f)) - black);
        }

        private static float luminance(float[] c, float r, float g, float b) {
            return 0.2126f * (c[0] * r + c[1] * g + c[2] * b) + 0.7152f * (c[3] * r + c[4] * g + c[5] * b) + 0.0722f * (c[6] * r + c[7] * g + c[8] * b);
        }

        private static float log(float y) { return (float) (Math.log(Math.max(2e-5f, y)) * 1.442695); }

        /** Ganho em stops para uma zona cuja luz é base. */
        private float gain(float base) {
            float e = base + exposure + 2.474f;   // 0 = cinzento médio
            float t = e > 0 ? 2.45f * (1 - (float) Math.exp(-e / 2.45f)) : -8.5f / shadows * (1 - (float) Math.exp(e * shadows / 8.5f));
            // Contraste à volta do meio, para não ficar com ar de HDR.
            t += 0.2f * e * (float) Math.exp(-e * e / 5);
            return t - base - 2.474f;
        }

        private static float knee(float v) { return v < 0.75f ? v : 0.75f + 0.25f * (1 - (float) Math.exp(-(v - 0.75f) / 0.25f)); }

        int apply(float r, float g, float bl, int x, int y, float dither) {
            float lum = Math.max(0, 0.2126f * r + 0.7152f * g + 0.0722f * bl), l = log(lum + floor), real = lum / (lum + floor);
            float gx = Math.max(0, Math.min(w - 1.001f, (x + 0.5f) / D - 0.5f)), gy = Math.max(0, Math.min(h - 1.001f, (y + 0.5f) / D - 0.5f));
            int ix = (int) gx, iy = (int) gy, i = iy * w + ix;
            float fx = gx - ix, fy = gy - iy, w0 = (1 - fx) * (1 - fy), w1 = fx * (1 - fy), w2 = (1 - fx) * fy, w3 = fx * fy;
            float ka = a[i] * w0 + a[i + 1] * w1 + a[i + w] * w2 + a[i + w + 1] * w3, kb = b[i] * w0 + b[i + 1] * w1 + b[i + w] * w2 + b[i + w + 1] * w3;
            // O que se afasta da luz da zona é textura: realça-se um pouco, menos onde já só há grão.
            float base = ka * l + kb, detail = Math.max(-1.2f, Math.min(1.2f, l - base)) * clarity * real;
            float k = (float) Math.exp((gain(base) + detail) * 0.6931472f);
            r *= k; g *= k; bl *= k; lum *= k;
            // Nas sombras profundas a cor já não é informação, é grão.
            float sat = saturation * Math.min(1, 0.55f + lum * 22) * real;
            r = lum + (r - lum) * sat; g = lum + (g - lum) * sat; bl = lum + (bl - lum) * sat;
            float top = Math.max(r, Math.max(g, bl));
            if (top > 0.75f) {
                float t = knee(top), q = t / top;
                // Ao chegar ao branco as cores fortes clareiam em vez de saltarem para uma cor pura.
                float wash = Math.min(1, Math.max(0, top - 1) * 0.35f);
                r = r * q; g = g * q; bl = bl * q;
                r += (t - r) * wash; g += (t - g) * wash; bl += (t - bl) * wash;
            }
            r = (srgb(r) - black) * stretch; g = (srgb(g) - black) * stretch; bl = (srgb(bl) - black) * stretch;
            if (curve != null) {
                // Na luminância, e a cor acompanha; por canal as cores fortes mudavam de tom.
                float y0 = Math.max(0.002f, 0.2126f * r + 0.7152f * g + 0.0722f * bl), y1 = at(curve, y0), q = y1 / y0;
                float s = q > 1 ? 1 + (q - 1) * 0.55f : q + (1 - q) * 0.35f;
                r = y1 + (r - y0) * s; g = y1 + (g - y0) * s; bl = y1 + (bl - y0) * s;
            }
            return 0xFF000000 | b8(r * 255 + dither) << 16 | b8(g * 255 + dither) << 8 | b8(bl * 255 + dither);
        }
    }
}
