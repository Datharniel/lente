package io.github.datharniel.lente;
import java.util.*;

/** Cortes e rotações têm de ir buscar os píxeis certos, e os ajustes não podem inverter tons nem sair dos limites. */
public class EditTest {
    static void ok(boolean b, String m) { if (!b) throw new AssertionError(m); }
    public static void main(String[] a) throws Exception {
        int w = 60, h = 40; FusionTest.Mem in = new FusionTest.Mem(w, h); for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) in.p[y * w + x] = 0xFF000000 | x * 4 << 16 | y * 6 << 8 | 40;
        for (int base = 0; base < 360; base += 90) for (int turn = 0; turn < 360; turn += 90) { Edit e = new Edit(); e.turn = turn; int[] z = e.size(w, h, base); int full = (base + turn) % 360; ok(z[0] == (full % 180 == 0 ? w : h) && z[1] == (full % 180 == 0 ? h : w), "tamanho"); FusionTest.Mem o = new FusionTest.Mem(z[0], z[1]); e.render(in, base, o);
            int tl = o.p[0], want = full == 0 ? in.p[0] : full == 90 ? in.p[(h - 1) * w] : full == 180 ? in.p[h * w - 1] : in.p[w - 1]; ok(tl == want, "canto " + full + " " + Integer.toHexString(tl) + " " + Integer.toHexString(want)); }
        Random r = new Random(3);
        for (int i = 0; i < 3000; i++) { Edit e = new Edit(); e.v[0] = r.nextFloat() * 2 - 1; e.ratio = Editor.RATIOS[r.nextInt(7)]; e.turn = r.nextInt(4) * 90; e.zoom = 1 + r.nextFloat() * 4; e.x = r.nextFloat() * 2 - 1; e.y = r.nextFloat() * 2 - 1; float[] f = e.frame(4080, 3072); float fw = e.turn % 180 == 0 ? 4080 : 3072, fh = e.turn % 180 == 0 ? 3072 : 4080; double q = Math.toRadians(e.v[0] * 15), c = Math.cos(q), s = Math.sin(q);
            for (int k = 0; k < 4; k++) { double u = (k % 2 - .5) * f[0], v = (k / 2 - .5) * f[1], x = f[2] + u * c + v * s, y = f[3] - u * s + v * c; ok(Math.abs(x) <= fw / 2 + .6 && Math.abs(y) <= fh / 2 + .6, "canto fora da foto " + x + " " + y); } if (e.ratio > 0) ok(Math.abs(f[0] / f[1] / e.ratio - 1) < .001, "forma"); }
        for (int i = 0; i < 2000; i++) { Edit e = new Edit(); for (int k = 1; k < 7; k++) e.v[k] = r.nextInt(3) == 0 ? 0 : r.nextFloat() * 2 - 1; for (int ch = 0; ch < 3; ch++) { int[] c = e.curve(ch); for (int k = 0; k < 256; k++) ok(c[k] >= 0 && c[k] <= 255 && (k == 0 || c[k] >= c[k - 1] - 1), "tons invertidos em " + k + " " + Arrays.toString(e.v)); } }
        Edit e = new Edit(); ok(e.plain() && e.curve(0)[77] == 77 && e.curve(2)[200] == 200, "sem ajustes não muda nada"); e.v[Edit.LIGHT] = .5f; ok(e.curve(1)[100] > 120 && e.curve(1)[255] == 255, "luz"); e = new Edit(); e.v[Edit.SHADOWS] = 1; ok(e.curve(1)[50] > 65 && e.curve(1)[240] < 244, "sombras"); e = new Edit(); e.v[Edit.WARMTH] = 1; ok(e.curve(0)[128] > e.curve(2)[128] + 20, "calor");
        java.awt.image.BufferedImage sc = UiTest.scene(800, 600, true); FusionTest.Mem m = FusionTest.of(sc), o = new FusionTest.Mem(400, 400); e = new Edit(); e.ratio = 1; e.v[0] = .6f; e.v[Edit.COLOR] = .4f; e.v[Edit.CONTRAST] = .4f; e.render(m, 0, o); FusionTest.save(o, "editar"); for (int p : o.p) ok(p >>> 24 == 255, "buraco");
        System.out.println("editar OK");
    }
}
