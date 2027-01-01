package io.github.datharniel.lente;
import java.awt.image.BufferedImage; import java.nio.ShortBuffer; import java.util.*;

/** Um sensor simulado (mosaico, grão, vinhetagem, tremura) fotografa uma cena conhecida; o motor RAW tem de a recuperar. */
public class RawFusionTest {
    static final float[] CCM = {1.65f, -.5f, -.15f, -.2f, 1.4f, -.2f, .02f, -.52f, 1.5f};
    static float[][] S; static int SW, SH;
    static void ok(boolean b, String m) { if (!b) throw new AssertionError(m); }
    static double lin(double v) { return v <= .04045 ? v / 12.92 : Math.pow((v + .055) / 1.055, 2.4); }
    static double gam(double v) { v = Math.max(0, Math.min(1, v)); return v <= .0031308 ? v * 12.92 : 1.055 * Math.pow(v, 1 / 2.4) - .055; }
    static float at(int c, double x, double y) { x = Math.max(0, Math.min(SW - 1.01, x)); y = Math.max(0, Math.min(SH - 1.01, y)); int ix = (int) x, iy = (int) y, i = iy * SW + ix; double u = x - ix, v = y - iy; return (float) ((S[c][i] * (1 - u) + S[c][i + 1] * u) * (1 - v) + (S[c][i + SW] * (1 - u) + S[c][i + SW + 1] * u) * v); }
    static double[] pos(double x, double y, double[] m, int w, int h) { double dx = x - w / 2.0, dy = y - h / 2.0, c = Math.cos(m[2]), s = Math.sin(m[2]); return new double[]{SW / 2.0 + 1.6 * (c * dx - s * dy + m[0]), SH / 2.0 + 1.6 * (s * dx + c * dy + m[1])}; }

    static RawFusion.Meta meta(int w, int h, int cfa, double iso) {
        RawFusion.Meta m = new RawFusion.Meta(); m.w = w; m.h = h; m.cfa = cfa; m.s = (float) (1.6e-4 * iso / 100); m.o = (float) Math.exp(2.18 * Math.log(m.s) + 1.2); m.wb = new float[]{1.9f, 1, 1.8f}; m.ccm = CCM;
        m.shadingW = 17; m.shadingH = 13; m.shading = new float[17 * 13 * 4];
        for (int j = 0; j < 13; j++) for (int i = 0; i < 17; i++) { double x = i * (w - 1) / 16.0 - w / 2.0, y = j * (h - 1) / 12.0 - h / 2.0, r = Math.hypot(x, y) / (w / 2.0); for (int c = 0; c < 4; c++) m.shading[4 * (j * 17 + i) + c] = (float) (1 + .6 * r * r); }
        return m;
    }
    static ShortBuffer shoot(RawFusion.Meta m, double[] mv, double expo, long seed, double ball) {
        Random R = new Random(seed); short[] o = new short[m.w * m.h]; int[] cf = RawFusion.colors(m.cfa); double[] inv = Dng.invert(CCM);
        for (int y = 0; y < m.h; y++) for (int x = 0; x < m.w; x++) {
            int c = cf[(y & 1) * 2 + (x & 1)]; double r = 0, g = 0, b = 0; double[] p = pos(x, y, mv, m.w, m.h);
            for (int k = 0; k < 4; k++) { double u = p[0] + ((k & 1) - .5) * .8, v = p[1] + ((k >> 1) - .5) * .8; r += at(0, u, v) / 4; g += at(1, u, v) / 4; b += at(2, u, v) / 4; }
            if (Math.hypot(p[0] - ball, p[1] - SH * .5) < 60) { r = .7; g = .08; b = .05; }
            double q = Math.hypot(x - m.w / 2.0, y - m.h / 2.0) / (m.w / 2.0), e = Math.max(0, (inv[3 * c] * r + inv[3 * c + 1] * g + inv[3 * c + 2] * b) / m.wb[c] * expo / (1 + .6 * q * q));
            o[y * m.w + x] = (short) Math.max(0, Math.min(1023, Math.round((e + R.nextGaussian() * Math.sqrt(m.s * e + m.o)) * 959 + 64)));
        }
        return ShortBuffer.wrap(o);
    }
    static double error(int[] p, int w, int h, RawFusion.Meta m, double[] mv, int x0, int y0, int x1, int y1) {
        double s = 0, k = m.w / m.zoom / w, ox = (m.w - m.w / m.zoom) / 2, oy = (m.h - k * h) / 2; int n = 0;
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) { double[] q = pos(ox + (x + .5) * k - .5, oy + (y + .5) * k - .5, mv, m.w, m.h); for (int c = 0; c < 3; c++) { double d = ((p[y * w + x] >> (16 - 8 * c)) & 255) / 255.0 - gam(at(c, q[0], q[1])); s += d * d; n++; } }
        return 255 * Math.sqrt(s / n);
    }
    static FusionTest.Mem develop(RawFusion.Linear l, RawFusion.Meta m, double expo, boolean plain) throws Exception {
        FusionTest.Mem o = new FusionTest.Mem(l.w, l.h); Develop.Look k = new Develop.Look(); if (plain) k.plain = (float) (1 / expo); Develop.run(l, m, k, o, new RawFusion.Progress() { public void at(float p) {} }); return o;
    }

    static void world() throws Exception {
        BufferedImage b = FusionTest.gauss(FusionTest.scene(1500, 1150), .8); SW = b.getWidth(); SH = b.getHeight(); S = new float[3][SW * SH];
        for (int i = 0; i < SW * SH; i++) { int c = b.getRGB(i % SW, i / SW); for (int k = 0; k < 3; k++) S[k][i] = (float) lin(((c >> (16 - 8 * k)) & 255) / 255.0); }
    }
    public static void main(String[] a) throws Exception {
        world();
        RawFusion.Progress none = new RawFusion.Progress() { public void at(float p) {} };
        for (int cfa = 0; cfa < 4; cfa++) for (float zoom : cfa == 0 ? new float[]{1, 2} : new float[]{1}) {
            RawFusion.Meta m = meta(800, 608, cfa, 1600); m.zoom = zoom; Random r = new Random(5); List<ShortBuffer> f = new ArrayList<ShortBuffer>(); List<double[]> mv = new ArrayList<double[]>(); double dx = 0, dy = 0, ro = 0;
            for (int i = 0; i < 8; i++) { double[] v = {dx, dy, ro}; mv.add(v); f.add(shoot(m, v, .5, i, SW * .4 + i * 12)); dx += r.nextGaussian() * 3; dy += r.nextGaussian() * 3; ro += r.nextGaussian() * .0006; }
            FusionTest.Mem one = develop(RawFusion.merge(f.subList(0, 1), m, none), m, .5, true); RawFusion.Linear l = RawFusion.merge(f, m, none); ok(l.frames == 8, "fotos usadas " + l.frames);
            if (cfa == 0 && zoom == 1) { java.io.File d = new java.io.File("build/ui/teste.dng"); d.getParentFile().mkdirs(); java.io.FileOutputStream o = new java.io.FileOutputStream(d); Dng.write(l, m, 1, "Teste", "2026:12:31 00:00:00", o); o.close(); ok(d.length() > 2L * l.w * l.h, "dng"); }
            FusionTest.Mem out = develop(l, m, .5, true); int w = out.w, h = out.h, best = 0; double e1 = 1e9;
            for (int i = 0; i < 4; i++) { double e = error(out.p, w, h, m, mv.get(i), w / 8, h / 8, w * 7 / 8, h / 3); if (e < e1) { e1 = e; best = i; } }
            double before = error(one.p, w, h, m, mv.get(0), 30, 30, w - 30, h / 3), after = error(out.p, w, h, m, mv.get(best), 30, 30, w - 30, h / 3);
            System.out.printf("raw cfa %d zoom %.0f: %dx%d erro %.1f -> %.1f%n", cfa, zoom, w, h, before, after); ok(after < before * .75, "raw não melhorou"); ok(after < 14, "raw erro alto");
            if (zoom == 1) { double ghost = error(out.p, w, h, m, mv.get(best), w / 4, h * 5 / 12, w * 3 / 4, h * 7 / 12); // a bola não está na cena verdadeira: só conta fora dela
                double x0 = (SW * .4 + best * 12 - SW / 2.0) / 1.6 + w / 2.0; double trail = error(out.p, w, h, m, mv.get(best), (int) x0 + 48, h / 2 - 20, (int) x0 + 100, h / 2 + 20); ok(trail < before * 1.5, "rasto da bola " + trail); }
            if (cfa == 0) { // comparação com a foto normal: enquadramento certo parecido, errado diferente
                float[] th = new float[RawFusion.TW * RawFusion.TH]; float mean = RawFusion.shrink(out.p, w, h, 1, th); Fusion.Gray g = RawFusion.gray(f.get(best), m); float same = RawFusion.match(g, m, zoom, th), other = RawFusion.match(g, m, zoom == 1 ? 2 : 1, th);
                System.out.printf("semelhanca %.2f, com zoom errado %.2f, brilho %.2f%n", same, other, mean); ok(same > .7 && same > other + .2, "régua");
                FusionTest.save(develop(RawFusion.merge(f, m, none), m, .5, false), "raw-" + (int) zoom);
            }
        }
        // com distorção (valores do género dos de um Pixel) não pode ficar moldura preta
        RawFusion.Meta m = meta(800, 608, 0, 200); m.distortion = new float[]{.03f, -.05f, .02f, 0, 0}; m.intrinsic = new float[]{560, 560, 402, 303, 0}; List<ShortBuffer> f = new ArrayList<ShortBuffer>(); for (int i = 0; i < 3; i++) f.add(shoot(m, new double[]{i * 2, -i * 3, 0}, .5, i, -999));
        FusionTest.Mem o = develop(RawFusion.merge(f, m, none), m, .5, false); int dark = 0; for (int x = 0; x < o.w; x++) for (int y : new int[]{0, 1, o.h - 2, o.h - 1}) if ((o.p[y * o.w + x] & 0xFFFFFF) == 0) dark++; for (int y = 0; y < o.h; y++) for (int x : new int[]{0, 1, o.w - 2, o.w - 1}) if ((o.p[y * o.w + x] & 0xFFFFFF) == 0) dark++;
        System.out.printf("distorcao: enquadramento %.3f, pixeis pretos na borda %d%n", m.zoom, dark); ok(dark == 0 && m.zoom > 1 && m.zoom < 1.1, "moldura");
        System.out.println("raw OK");
    }
}
