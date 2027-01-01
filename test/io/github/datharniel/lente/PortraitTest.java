package io.github.datharniel.lente;
import java.io.*; import java.util.*;

/** Sem ninguém na foto não se desfoca nada; o disco tem o tamanho pedido e guarda a luz toda. */
public class PortraitTest {
    static void ok(boolean b, String m) { if (!b) throw new AssertionError(m); }
    public static void main(String[] a) throws Exception {
        Net n = new Net(new FileInputStream("res/raw/person.bin")); FusionTest.Mem m = FusionTest.of(FusionTest.scene(900, 700)), o = new FusionTest.Mem(900, 700); Portrait.Progress none = new Portrait.Progress() { public void at(float p) {} };
        for (int t = 0; t < 360; t += 90) ok(!Portrait.run(m, o, t, n, 1, none), "viu alguém onde não há"); ok(o.p[1000] == 0, "escreveu na mesma");
        int w = 120, h = 90; float[][] c = new float[3][w * h]; float[] one = new float[w * h]; Arrays.fill(one, 1); c[1][45 * w + 60] = 100; float[][] d = Portrait.disc(c, one, w, h, 9); double s = 0; int in = 0; for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { s += d[1][y * w + x]; double r = Math.hypot(x - 60, y - 45); if (d[1][y * w + x] > .1) in++; if (r < 8) ok(d[1][y * w + x] > .3, "buraco no disco"); if (r > 10.5) ok(d[1][y * w + x] < 1e-3, "fora do disco"); } ok(Math.abs(s - 100) < 1 && Math.abs(in - 254) < 16, "disco " + s + " " + in);
        // uma pessoa a fingir: o contorno acerta-se pela cor, e de cima a baixo
        float[][] p = new float[3][w * h]; float[] mask = new float[w * h]; for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { boolean in2 = x > 50; p[0][y * w + x] = in2 ? .8f : .2f; p[1][y * w + x] = in2 ? .6f : .3f; p[2][y * w + x] = .4f; mask[y * w + x] = Optics.clamp((x - 44) / 10f, 0, 1); } float[][] f = Portrait.refine(p, mask, w, h, 6); int y = 45; for (int x = 20; x < 100; x++) { int i = y * w + x; float v = f[0][i] * p[0][i] + f[1][i] * p[1][i] + f[2][i] * p[2][i] + f[3][i]; if (x < 46 || x > 55) ok(x > 50 ? v > .75 : v < .25, "contorno " + x + " " + v); }
        // pontinhos soltos desaparecem, as pessoas (mesmo a mais pequena) e o contorno delas ficam
        float[] al = new float[w * h]; for (int q = 0; q < h; q++) for (int x = 0; x < w; x++) { double r = Math.hypot(x - 35, q - 45), r2 = Math.hypot(x - 90, q - 60); al[q * w + x] = (float) Math.max(Math.max(0, Math.min(1, (26 - r) / 4)), Math.max(0, Math.min(1, (9 - r2) / 4))); } float[] was = al.clone(); al[5 * w + 70] = .9f; al[5 * w + 71] = .5f; al[8 * w + 100] = .05f; Portrait.islands(al, w, h); for (int i = 0; i < al.length; i++) ok(Math.abs(al[i] - was[i]) < 1e-6, "ilhas em " + i % w + "," + i / w + " " + was[i] + " " + al[i]);
        System.out.println("retrato OK");
    }
}
