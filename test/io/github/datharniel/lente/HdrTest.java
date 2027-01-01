package io.github.datharniel.lente;
import java.awt.image.BufferedImage; import java.io.*; import java.nio.ShortBuffer; import java.util.*; import javax.imageio.*;

/** Uma cena com um candeeiro muito mais claro do que o resto: o mapa de ganho tem de o acender, e só a ele. */
public class HdrTest {
    static void ok(boolean b, String m) { if (!b) throw new AssertionError(m); }
    static byte[] jpeg(BufferedImage b) throws Exception { ByteArrayOutputStream o = new ByteArrayOutputStream(); ImageIO.write(b, "jpg", o); return o.toByteArray(); }
    static int four(byte[] b, int i) { return (b[i] & 255) << 24 | (b[i + 1] & 255) << 16 | (b[i + 2] & 255) << 8 | b[i + 3] & 255; }
    static BufferedImage grey(Develop.Glow g) { BufferedImage b = new BufferedImage(g.w, g.h, BufferedImage.TYPE_BYTE_GRAY); b.getRaster().setDataElements(0, 0, g.w, g.h, g.map); return b; }

    public static void main(String[] a) throws Exception {
        RawFusionTest.world(); RawFusion.Progress none = new RawFusion.Progress() { public void at(float p) {} };
        RawFusion.Meta m = RawFusionTest.meta(800, 608, 0, 400); m.shading = null;
        for (int dark = 0; dark < 2; dark++) {
            // dark 0: candeeiro; 1: a mesma cena sem luzes fortes
            if (dark == 1) RawFusionTest.world();
            else for (int y = 0; y < RawFusionTest.SH; y++) for (int x = 0; x < RawFusionTest.SW; x++) { double r = Math.hypot(x - RawFusionTest.SW * .5, y - RawFusionTest.SH * .3); if (r < 90) for (int c = 0; c < 3; c++) RawFusionTest.S[c][y * RawFusionTest.SW + x] = 7f; else for (int c = 0; c < 3; c++) RawFusionTest.S[c][y * RawFusionTest.SW + x] *= .5f; }
            List<ShortBuffer> f = new ArrayList<ShortBuffer>(); for (int i = 0; i < 4; i++) f.add(RawFusionTest.shoot(m, new double[]{i, -i, 0}, dark == 0 ? .1 : .4, i, -999));
            RawFusion.Linear l = RawFusion.merge(f, m, none); Develop.Look k = new Develop.Look(); k.target = .4f; k.glow = new Develop.Glow(); k.fixed = new Develop.Fixed(); FusionTest.Mem o = new FusionTest.Mem(l.w, l.h); Develop.run(l, m, k, o, none);
            if (dark == 1) { System.out.println("sem luzes fortes: " + (k.glow.map == null ? "sem mapa" : "mapa de " + k.glow.max)); ok(k.glow.map == null || k.glow.max < 1, "brilho a mais numa cena normal"); continue; }
            ok(k.glow.map != null && k.glow.w == l.w / 4, "sem mapa"); int lamp = k.glow.map[(int) (k.glow.h * .3) * k.glow.w + k.glow.w / 2] & 255; long rest = 0; int n = 0; for (int y = k.glow.h * 6 / 10; y < k.glow.h; y++) for (int x = 0; x < k.glow.w; x++, n++) rest += k.glow.map[y * k.glow.w + x] & 255;
            System.out.printf("candeeiro: +%.1f stops, resto %.2f%n", lamp / 255f * k.glow.max, rest / 255f / n * k.glow.max); ok(lamp > 200 && k.glow.max > 1 && rest / n < 25, "mapa");
            // a mesma série com os tons fixos sai igual
            Develop.Look k2 = new Develop.Look(); k2.target = .2f; k2.fixed = k.fixed; l = RawFusion.merge(f, m, none); FusionTest.Mem o2 = new FusionTest.Mem(l.w, l.h); Develop.run(l, m, k2, o2, none); int far = 0; for (int i = 0; i < o.p.length; i++) if (Math.abs((o.p[i] >> 8 & 255) - (o2.p[i] >> 8 & 255)) > 1) far++; ok(far == 0, "tons fixos " + far);
            BufferedImage b = new BufferedImage(l.w, l.h, 1); b.setRGB(0, 0, l.w, l.h, o.p, 0, l.w); byte[] photo = jpeg(b), map = jpeg(grey(k.glow)), all = GainMap.attach(photo, map, k.glow.max);
            FileOutputStream w = new FileOutputStream("build/ui/ultra.jpg"); w.write(all); w.close();
            // o índice aponta mesmo para o mapa, e a fotografia abre como sempre
            String s = new String(all, "ISO-8859-1"); int h = s.indexOf("MPF\0") + 4, size = four(all, h + 8 + 2 + 36 + 4 + 4), off = four(all, h + 50 + 24), len = four(all, h + 50 + 20);
            ok(size + len == all.length && h + off == size && (all[size] & 255) == 0xFF && (all[size + 1] & 255) == 0xD8 && s.contains("Item:Length=\"" + len + "\""), "índice " + size + " " + off + " " + len + " de " + all.length);
            ok(ImageIO.read(new ByteArrayInputStream(all)).getWidth() == l.w && ImageIO.read(new ByteArrayInputStream(Arrays.copyOfRange(all, size, all.length))).getWidth() == k.glow.w, "abre");
        }
        System.out.println("ultra hdr OK");
    }
}
