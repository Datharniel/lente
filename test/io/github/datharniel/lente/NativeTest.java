package io.github.datharniel.lente;
import java.nio.ShortBuffer; import java.util.*;

/** O C e o Java têm de dar a mesma fotografia, e o C tem de recusar tamanhos errados em vez de sair dos vetores. */
public class NativeTest {
    static void ok(boolean b, String m) { if (!b) throw new AssertionError(m); }
    public static void main(String[] a) throws Exception {
        ok(Native.ON, "sem biblioteca: native/host.sh"); RawFusionTest.world();
        RawFusion.Progress none = new RawFusion.Progress() { public void at(float p) {} };
        for (int cfa = 0; cfa < 4; cfa++) for (float zoom : new float[]{1, 1.7f}) {
            RawFusion.Meta m = RawFusionTest.meta(800, 608, cfa, cfa == 1 ? 200 : 1600); m.zoom = zoom; if (cfa == 2) { m.distortion = new float[]{.04f, -.03f, .01f, .001f, -.001f}; m.intrinsic = new float[]{620, 620, 405, 300, 0}; }
            List<ShortBuffer> f = new ArrayList<ShortBuffer>(); Random r = new Random(cfa); for (int i = 0; i < 5; i++) f.add(RawFusionTest.shoot(m, new double[]{r.nextGaussian() * 4, r.nextGaussian() * 4, r.nextGaussian() * .001}, .5, i, 300 + i * 30));
            int[][] px = new int[2][]; char[][] g = new char[2][]; float[] ref = new float[4000]; for (int i = 0; i < ref.length; i++) ref[i] = 255f * i / ref.length; float z0 = m.zoom;
            for (int k = 0; k < 2; k++) { Native.ON = k == 1; m.zoom = z0; RawFusion.Linear l = RawFusion.merge(f, m, none); g[k] = l.g.clone(); Develop.Look look = new Develop.Look(); if (cfa != 3) look.reference = ref; FusionTest.Mem o = new FusionTest.Mem(l.w, l.h); Develop.run(l, m, look, o, none); px[k] = o.p; }
            double s = 0; int worst = 0, far = 0; for (int i = 0; i < px[0].length; i++) for (int c = 0; c < 24; c += 8) { int d = Math.abs(((px[0][i] >> c) & 255) - ((px[1][i] >> c) & 255)); s += d; worst = Math.max(worst, d); if (d > 2) far++; }
            double lin = 0; for (int i = 0; i < g[0].length; i++) lin = Math.max(lin, Math.abs(g[0][i] - g[1][i]) / 65535.0);
            System.out.printf("C e Java, cfa %d zoom %.1f: diferença média %.4f, máxima %d, acima de 2: %d, linear %.5f%n", cfa, zoom, s / px[0].length / 3, worst, far, lin);
            ok(s / px[0].length / 3 < .05 && far < px[0].length / 2000 && lin < .01, "C e Java não concordam");
        }
        // Tamanhos que não batem certo: recusa.
        float[] x = new float[100]; char[] c = new char[100]; byte[] b = new byte[100]; double[] d = new double[49]; int[] q = new int[9], o = new int[100];
        ok(!Native.normal(new short[100], x, 20, 6, 0, new float[4], new float[4], 1) && !Native.normal(new short[100], x, 20, 5, 0, new float[3], new float[4], 1) && !Native.normal(null, x, 20, 5, 0, new float[4], new float[4], 1) && !Native.normal(new short[100], x, 20, -1, 0, new float[4], new float[4], 1), "ler");
        ok(!Native.costs(x, 10, 10, 0, 0, x, 10, 10, 3, 3, 8, 3, d) && !Native.costs(x, 100, 100, 40, 40, x, 100, 100, 40, 40, 32, 3, d) && !Native.costs(x, 10, 10, 0, 0, x, 10, 10, 1, 1, 8, 9, d), "custos");
        ok(!Native.kernels(x, 10, 10, 0, 11, x, x, x, 1, 1) && !Native.kernels(x, 10, 11, 0, 5, x, x, x, 1, 1) && !Native.kernels(x, 10, 10, 0, 10, x, new float[99], x, 1, 1), "núcleos");
        ok(!Native.expect(c, 10, 0, 4, 1, x, x) && !Native.robust(x, 40, 0, 10, x, x, 20, 5, x, new int[4], 1, 1, x, x), "robustez");
        for (int i = 0; i < 9; i++) q[i] = 1000; ok(!Native.gather(q, new int[4], x, x, x, x, x, x, x, x, x, x) && !Native.gather(new int[8], new int[4], x, x, x, x, x, x, x, x, x, x) && !Native.gather(new int[9], new int[4], x, x, x, x, x, x, x, x, x, x), "soma");
        ok(!Native.luma(c, c, 10, 11, 0, 2, 1, b, 5, 1, 1, x, 5, 5) && !Native.luma(c, c, 10, 10, 0, 11, 1, b, 5, 1, 1, x, 5, 5) && !Native.luma(c, c, 10, 10, 5, 4, 1, b, 5, 1, 1, x, 5, 5) && !Native.chroma(x, x, x, x, x, 10, 11, 0, 2, 1, b, 10, 1, 1), "grão");
        ok(!Native.finish(new int[]{100, 100, 50, 50, 0, 64, 12, 12}, new float[23], c, x, x, x, x, x, null, o) && !Native.finish(new int[8], new float[23], c, x, x, x, x, x, null, o) && !Native.finish(null, null, null, null, null, null, null, null, null, null), "revelar");
        System.out.println("nativo OK");
    }
}
