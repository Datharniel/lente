package io.github.datharniel.lente;
import java.util.*;

/** Água a mexer e uma luz a passar por cima de uma cena parada, à mão. */
public class TrailTest {
    static void ok(boolean b, String m) { if (!b) throw new AssertionError(m); }
    public static void main(String[] a) throws Exception {
        for (int night = 0; night < 2; night++) {
            int w = 640, h = 480, n = 24; java.awt.image.BufferedImage big = FusionTest.scene(900, 700); double dark = night == 1 ? .28 : 1; List<FusionTest.Mem> l = new ArrayList<FusionTest.Mem>(); Random r = new Random(2); double[] mv = new double[2], first = null;
            for (int k = 0; k < n; k++) { FusionTest.Mem m = new FusionTest.Mem(w, h); Random z = new Random(k); for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { double sx = x + 120 + mv[0], sy = y + 100 + mv[1]; int ix = (int) sx, iy = (int) sy; double u = sx - ix, v = sy - iy; int o = 0; boolean water = sy > 330 && sy < 430; double wave = water ? 60 * Math.sin(sx / 5 + k * 2.3 + Math.sin(sy / 3 + k)) : 0; boolean lamp = night == 1 && Math.hypot(sx - 150 - k * 22, sy - 250) < 12;
                    for (int s = 0; s < 24; s += 8) { double c = ((big.getRGB(ix, iy) >> s) & 255) * (1 - u) * (1 - v) + ((big.getRGB(ix + 1, iy) >> s) & 255) * u * (1 - v) + ((big.getRGB(ix, iy + 1) >> s) & 255) * (1 - u) * v + ((big.getRGB(ix + 1, iy + 1) >> s) & 255) * u * v; if (water) c = 110 + wave; c = lamp ? 245 : c * dark; o |= (int) Math.max(0, Math.min(255, c + z.nextGaussian() * 5)) << s; } m.p[y * w + x] = 0xFF000000 | o; } l.add(m); mv[0] += r.nextGaussian() * 1.5; mv[1] += r.nextGaussian() * 1.5; }
            FusionTest.Mem o = (FusionTest.Mem) Trail.run(new FusionTest.Src(l), night == 1); FusionTest.save(o, "arrasto-" + night); double best = 1e9; FusionTest.Mem ref = null;
            for (FusionTest.Mem m : l) { double s = 0; int c = 0; for (int y = 60; y < 120; y++) for (int x = 60; x < w - 60; x++, c++) { double d = ((o.p[y * w + x] >> 8) & 255) - ((m.p[y * w + x] >> 8) & 255); s += d * d; } s = Math.sqrt(s / c); if (s < best) { best = s; ref = m; } }
            double vo = var(o, 260, 300), vr = var(ref, 260, 300); System.out.printf("arrasto %s: parado a %.1f da referência, água com %.0f%% da ondulação%n", night == 1 ? "noite" : "dia", best, 100 * vo / vr); ok(best < 9, "parado"); ok(vo < vr * .45, "água");
            if (night == 1) { int on = 0; for (int x = 60; x < w - 60; x++) { int top = 0; for (int y = 130; y < 170; y++) top = Math.max(top, (o.p[y * w + x] >> 8) & 255); if (top > 190) on++; } System.out.println("rasto em " + 100 * on / (w - 120) + "% da largura"); ok(on > (w - 120) * .75, "rasto"); }
        }
        System.out.println("arrasto OK");
    }
    static double var(FusionTest.Mem m, int y0, int y1) { double s = 0, q = 0; int n = 0; for (int y = y0; y < y1; y++) for (int x = 60; x < m.w() - 60; x++, n++) { double v = (m.p[y * m.w() + x] >> 8) & 255; s += v; q += v * v; } return Math.sqrt(q / n - s / n * s / n); }
}
