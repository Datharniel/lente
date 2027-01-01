package io.github.datharniel.lente;
import java.nio.ShortBuffer; import java.util.*;

/** Um céu que roda à velocidade certa por cima de um chão parado, com grão e píxeis quentes. */
public class StarsTest {
    static void ok(boolean b, String m) { if (!b) throw new AssertionError(m); }
    static double ground(int x, int y, int w, int h) { double line = h * .68 + 30 * Math.sin(x / 90.0) + 14 * Math.sin(x / 23.0) + (x % 210 < 16 ? -90 : 0); if (y < line) return -1; return .012 + .010 * ((x / 9 + y / 7) % 2) + (Math.hypot(x % 300 - 150, y - h * .85) < 7 ? .35 : 0); }

    public static void main(String[] a) throws Exception {
        int w = 1000, h = 752, n = 15; double f = 720, gap = 20, expo = 8; RawFusion.Meta m = RawFusionTest.meta(w, h, 0, 1600); m.focal = (float) (f * 1.02); m.shading = null; m.ccm = new float[]{1, 0, 0, 0, 1, 0, 0, 0, 1}; m.wb = new float[]{1, 1, 1};
        double[] pole = {.3, -.75, .59}; double q = Math.sqrt(pole[0] * pole[0] + pole[1] * pole[1] + pole[2] * pole[2]); double[] om = new double[3]; for (int i = 0; i < 3; i++) om[i] = pole[i] / q * Stars.TURN;
        RawFusion.Meta truth = RawFusionTest.meta(w, h, 0, 1600); truth.focal = (float) f; Random r = new Random(4); List<double[]> stars = new ArrayList<double[]>(); for (int i = 0; i < 420; i++) { double[] s = Stars.ray(truth, r.nextDouble() * w * 1.1 - 50, r.nextDouble() * h * .8 - 30); double mag = Math.pow(r.nextDouble(), 3); stars.add(new double[]{s[0], s[1], s[2], .03 + .9 * mag}); }
        int[] hot = new int[300]; for (int i = 0; i < hot.length; i++) hot[i] = r.nextInt(w * h);
        List<ShortBuffer> fr = new ArrayList<ShortBuffer>(); double[] times = new double[n]; int ref = n / 2; float[][] clean = new float[n][];
        for (int k = 0; k < n; k++) {
            float[] v = new float[w * h]; times[k] = 100 + k * gap;
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { double g = ground(x, y, w, h); v[y * w + x] = (float) (g < 0 ? .010 + .006 * y / h : g); }
            for (double[] s : stars) for (int t = 0; t < 8; t++) { double dt = (k - ref) * gap + (t - 3.5) / 8 * expo; double[] p = Stars.pixel(truth, Panorama.apply(Panorama.exp(om[0] * dt, om[1] * dt, om[2] * dt), s[0], s[1], s[2])); int px = (int) Math.round(p[0]), py = (int) Math.round(p[1]);
                for (int j = -3; j <= 3; j++) for (int i = -3; i <= 3; i++) { int x = px + i, y = py + j; if (x < 0 || y < 0 || x >= w || y >= h || ground(x, y, w, h) >= 0) continue; double d = (x - p[0]) * (x - p[0]) + (y - p[1]) * (y - p[1]); v[y * w + x] += s[3] / 8 * Math.exp(-d / 1.6); } }
            clean[k] = v; short[] o = new short[w * h]; for (int i = 0; i < o.length; i++) o[i] = (short) Math.max(0, Math.min(1023, Math.round(64 + 959 * (v[i] + r.nextGaussian() * Math.sqrt(m.s * v[i] + m.o))))); for (int i : hot) o[i] = (short) 600; fr.add(ShortBuffer.wrap(o));
        }
        RawFusion.Progress none = new RawFusion.Progress() { public void at(float p) {} }; Stars.Sky sky = new Stars.Sky(); long t0 = System.nanoTime(); RawFusion.Linear l = Stars.merge(fr, times, m, sky, none);
        ok(sky.omega != null, "não encontrou a rotação"); double e = 0, size = 0; for (int i = 0; i < 3; i++) { e += Math.pow(sky.omega[i] - om[i], 2); size += sky.omega[i] * sky.omega[i]; }
        System.out.printf("céu: %d estrelas, rotação %.2f da certa, erro do eixo %.1f%%, %.2f px, %.1f s%n", sky.stars, Math.sqrt(size) / Stars.TURN, 100 * Math.sqrt(e) / Stars.TURN, sky.error, (System.nanoTime() - t0) / 1e9); ok(Math.sqrt(e) / Stars.TURN < .06, "eixo");
        float[] one = new float[1]; double signal = 0, want = 0, bg = 0, bg1 = 0, gerr = 0, gerr1 = 0; int c = 0, nb = 0, ng = 0; float[] p = new float[2]; short[] raw = fr.get(ref).array();
        for (int y = 20; y < l.h - 20; y += 1) for (int x = 20; x < l.w - 20; x += 1) { RawFusion.toSensor(m, l.w, l.h, x, y, p); int sx = Math.round(p[0]), sy = Math.round(p[1]); double v = Math.pow(l.g[y * l.w + x] / 65535.0, 2) * RawFusion.RANGE - RawFusion.LIFT, tr = clean[ref][sy * w + sx], rw = (raw[sy * w + sx] - 64) / 959.0;
            if (ground(sx, sy, w, h) < 0) { if (tr > .2) { signal += v; want += tr; c++; } else if (tr < .0161) { bg += (v - tr) * (v - tr); if (((sx + sy) & 1) == 1) { bg1 += (rw - tr) * (rw - tr); nb++; } } } else if (sy > h * .78) { gerr += (v - tr) * (v - tr); if (((sx + sy) & 1) == 1) gerr1 += (rw - tr) * (rw - tr); ng++; } }
        bg = Math.sqrt(bg / 2 / nb); bg1 = Math.sqrt(bg1 / nb); gerr = Math.sqrt(gerr / ng); gerr1 = Math.sqrt(gerr1 * 2 / ng);
        System.out.printf("estrelas com %.0f%% da luz, grão do céu %.5f -> %.5f, chão %.5f -> %.5f%n", 100 * signal / want, bg1, bg, gerr1, gerr); ok(signal / want > .6, "estrelas esborratadas"); ok(bg < bg1 / 3, "grão do céu"); ok(gerr < gerr1 * .62, "chão");
        Develop.Look k = new Develop.Look(); k.target = .24f; k.stars = true; FusionTest.Mem o = new FusionTest.Mem(l.w, l.h); Develop.run(l, m, k, o, none); FusionTest.save(o, "estrelas");
        RawFusion.Meta m1 = RawFusionTest.meta(w, h, 0, 1600); m1.shading = null; m1.ccm = m.ccm; m1.wb = m.wb; RawFusion.Linear l1 = RawFusion.merge(fr, m1, none); k = new Develop.Look(); k.target = .24f; o = new FusionTest.Mem(l1.w, l1.h); Develop.run(l1, m1, k, o, none); FusionTest.save(o, "estrelas-sem");
        // sem estrelas, fica tudo parado e não inventa rotação
        List<ShortBuffer> flat = new ArrayList<ShortBuffer>(); for (int i = 0; i < 5; i++) { short[] z = new short[w * h]; for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) z[y * w + x] = (short) Math.max(0, 64 + 959 * (Math.max(.012, ground(x, y, w, h)) + r.nextGaussian() * .006)); flat.add(ShortBuffer.wrap(z)); } sky = new Stars.Sky(); Stars.merge(flat, new double[]{0, 20, 40, 60, 80}, m, sky, none); ok(sky.omega == null, "rotação inventada");
        System.out.println("estrelas OK");
    }
}
