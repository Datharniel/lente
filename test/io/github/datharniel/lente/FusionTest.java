package io.github.datharniel.lente;
import java.awt.*; import java.awt.geom.*; import java.awt.image.*; import java.io.File; import java.util.*; import java.util.List;

/** Junta fotos sintéticas com tremura, grão, movimento e desfoque conhecidos, e mede contra a verdade. */
public class FusionTest {
    static class Mem implements Fusion.Img {
        final int w, h; final int[] p;
        Mem(int w, int h) { this.w = w; this.h = h; p = new int[w * h]; }
        public int w() { return w; } public int h() { return h; }
        public void get(int[] o, int y, int r) { if (y < 0 || y + r > h) throw new IllegalArgumentException(y + " " + r); System.arraycopy(p, y * w, o, 0, r * w); }
        public void set(int[] o, int y, int r) { System.arraycopy(o, 0, p, y * w, r * w); }
    }
    static class Src implements Fusion.Source {
        final List<Mem> l; Src(List<Mem> l) { this.l = l; }
        public int count() { return l.size(); } public Fusion.Img open(int i) { return l.get(i); } public void close(Fusion.Img i) {}
        public Fusion.Img create(int w, int h) { return new Mem(w, h); } public void progress(float p) {}
    }
    static Mem of(BufferedImage b) { Mem m = new Mem(b.getWidth(), b.getHeight()); b.getRGB(0, 0, m.w, m.h, m.p, 0, m.w); return m; }
    static void save(Mem m, String n) throws Exception { BufferedImage b = new BufferedImage(m.w, m.h, 1); b.setRGB(0, 0, m.w, m.h, m.p, 0, m.w); new File("build/ui").mkdirs(); javax.imageio.ImageIO.write(b, "png", new File("build/ui/" + n + ".png")); }
    static void ok(boolean b, String m) { if (!b) throw new AssertionError(m); }

    static BufferedImage scene(int w, int h) {
        BufferedImage b = new BufferedImage(w, h, 1); Graphics2D g = b.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0, 0, new Color(60, 70, 95), w, h, new Color(120, 100, 80))); g.fillRect(0, 0, w, h);
        Random r = new Random(7);
        for (int i = 0; i < w * h / 700; i++) { g.setColor(new Color(40 + r.nextInt(170), 40 + r.nextInt(170), 40 + r.nextInt(170))); g.setStroke(new BasicStroke(1 + r.nextFloat() * 3)); double x = r.nextInt(w), y = r.nextInt(h), a = r.nextDouble() * 6; g.draw(new Line2D.Double(x, y, x + Math.cos(a) * 26, y + Math.sin(a) * 26)); }
        return b;
    }
    /** t: coordenadas da foto para a cena. */
    static BufferedImage view(BufferedImage s, int w, int h, AffineTransform t) {
        BufferedImage o = new BufferedImage(w, h, 1); int sw = s.getWidth(), sh = s.getHeight(); double[] q = new double[2];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { q[0] = x; q[1] = y; t.transform(q, 0, q, 0, 1); int ix = (int) Math.floor(q[0]), iy = (int) Math.floor(q[1]); double fx = q[0] - ix, fy = q[1] - iy; int c = 0;
            if (ix < 1 || iy < 1 || ix > sw - 3 || iy > sh - 3) continue;
            for (int k = 0; k < 24; k += 8) { double v = 0; for (int j = -1; j < 3; j++) for (int i = -1; i < 3; i++) v += ((s.getRGB(ix + i, iy + j) >> k) & 255) * cub(fx - i) * cub(fy - j); c |= Math.max(0, Math.min(255, (int) Math.round(v))) << k; }
            o.setRGB(x, y, c); }
        return o;
    }
    static double cub(double x) { x = Math.abs(x); return x < 1 ? 1.5 * x * x * x - 2.5 * x * x + 1 : x < 2 ? -.5 * x * x * x + 2.5 * x * x - 4 * x + 2 : 0; }
    static Mem noisy(BufferedImage b, double s, long seed) { Mem m = of(b); Random r = new Random(seed); for (int i = 0; i < m.p.length; i++) { int c = 0; for (int k = 0; k < 24; k += 8) c |= Math.max(0, Math.min(255, (int) Math.round(((m.p[i] >> k) & 255) + r.nextGaussian() * s))) << k; m.p[i] = 0xFF000000 | c; } return m; }
    static double rms(int[] a, int[] b, int w, int h, int x0, int y0, int x1, int y1) { double s = 0; int n = 0; for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) for (int k = 0; k < 24; k += 8) { int d = ((a[y * w + x] >> k) & 255) - ((b[y * w + x] >> k) & 255); s += d * d; n++; } return Math.sqrt(s / n); }
    static AffineTransform shake(Random r, int w, int h, double px, double deg, double scale) {
        AffineTransform t = new AffineTransform(); t.translate(150 + w / 2.0 + (r.nextDouble() * 2 - 1) * px, 150 + h / 2.0 + (r.nextDouble() * 2 - 1) * px); t.rotate(Math.toRadians((r.nextDouble() * 2 - 1) * deg)); t.scale(scale, scale); t.translate(-w / 2.0, -h / 2.0); return t; }
    static BufferedImage gauss(BufferedImage b, double s) {
        if (s < .3) return b; int r = (int) Math.ceil(s * 2.5); float[] k = new float[2 * r + 1]; float t = 0; for (int i = -r; i <= r; i++) t += k[i + r] = (float) Math.exp(-i * i / (2 * s * s)); for (int i = 0; i < k.length; i++) k[i] /= t;
        return new ConvolveOp(new Kernel(1, k.length, k), ConvolveOp.EDGE_NO_OP, null).filter(new ConvolveOp(new Kernel(k.length, 1, k), ConvolveOp.EDGE_NO_OP, null).filter(b, null), null); }

    public static void main(String[] a) throws Exception {
        int w = 1200, h = 900; Random r = new Random(3);
        BufferedImage big = scene(w + 300, h + 300);

        // alinhamento: erro nos cantos, em píxeis
        double worst = 0;
        for (int i = 0; i < 6; i++) {
            AffineTransform t0 = shake(r, w, h, 0, 0, 1), t1 = shake(r, w, h, 60, 1, 1 + (i - 3) * .006);
            Mem m0 = noisy(view(big, w, h, t0), 6, i), m1 = noisy(view(big, w, h, t1), 6, 50 + i);
            double[] e = Fusion.align(m0, Fusion.pyramid(Fusion.quarter(m0)), m1, Fusion.pyramid(Fusion.quarter(m1)));
            AffineTransform truth = t1.createInverse(); truth.concatenate(t0);
            for (double[] c : new double[][]{{100, 100}, {w - 100, 100}, {100, h - 100}, {w - 100, h - 100}}) { double[] q = new double[2]; truth.transform(c, 0, q, 0, 1); worst = Math.max(worst, Math.hypot(e[0] * c[0] + e[1] * c[1] + e[2] - q[0], e[3] * c[0] + e[4] * c[1] + e[5] - q[1])); }
        }
        System.out.printf("alinhamento: erro maximo %.2f px%n", worst); ok(worst < .5, "alinhamento " + worst);

        // média: grão, com um objeto a andar
        List<Mem> l = new ArrayList<>(); BufferedImage[] clean = new BufferedImage[10];
        for (int i = 0; i < 10; i++) { BufferedImage v = view(big, w, h, shake(r, w, h, 25, .4, 1)); Graphics2D g = v.createGraphics(); g.setColor(new Color(230, 60, 40)); g.fillOval(200 + i * 45, 380, 120, 120); clean[i] = v; l.add(noisy(v, 14, 100 + i)); }
        Mem out = (Mem) Fusion.average(new Src(l));
        // descobrir qual foi a referência: a verdade mais parecida
        int ref = 0; double best = 1e9; for (int i = 0; i < 10; i++) { double e = rms(out.p, of(clean[i]).p, w, h, 60, 60, w - 60, 330); if (e < best) { best = e; ref = i; } }
        int[] tr = of(clean[ref]).p; double before = rms(l.get(ref).p, tr, w, h, 60, 60, w - 60, 330), after = rms(out.p, tr, w, h, 60, 60, w - 60, 330), moving = rms(out.p, tr, w, h, 180, 370, 800, 510);
        System.out.printf("media: erro %.1f -> %.1f, zona com movimento %.1f%n", before, after, moving);
        save(l.get(ref), "media-antes"); save(out, "media-depois");
        ok(after < before * .5, "média"); ok(moving < before * 1.05, "fantasmas " + moving);

        // pilha: profundidade em rampa, foco varia, com tremura e respiração da lente
        int n = 8; List<Mem> s = new ArrayList<>(); AffineTransform first = null;
        for (int i = 0; i < n; i++) {
            AffineTransform t = shake(r, w, h, i == 0 ? 0 : 6, i == 0 ? 0 : .15, 1 + i * .004); if (i == 0) first = t;
            BufferedImage[] bl = new BufferedImage[17]; BufferedImage bv = view(big, w, h, t); for (int k = 0; k < 17; k++) bl[k] = gauss(bv, k * .5);
            BufferedImage o = new BufferedImage(w, h, 1); for (int x = 0; x < w; x++) { double depth = x * (n - 1.0) / w; int k = (int) Math.min(16, Math.round(Math.abs(depth - i) * 2.4)); for (int y = 0; y < h; y++) o.setRGB(x, y, bl[k].getRGB(x, y)); }
            s.add(noisy(o, 3, 500 + i));
        }
        int[] truth = of(view(big, w, h, first)).p; Mem st = (Mem) Fusion.stack(new Src(s));
        double one = 1e9; for (Mem m : s.subList(0, 1)) one = Math.min(one, rms(m.p, truth, w, h, 60, 60, w - 60, h - 60));
        double res = rms(st.p, truth, w, h, 60, 60, w - 60, h - 60), left = rms(st.p, truth, w, h, 60, 60, 300, h - 60), right = rms(st.p, truth, w, h, w - 300, 60, w - 60, h - 60);
        double sb = 0; for (Mem m : s) sb = Math.max(sb, Fusion.sharpness(Fusion.quarter(m)));
        System.out.printf("pilha: erro %.1f -> %.1f (esq %.1f, dir %.1f)%n", one, res, left, right);
        save(s.get(3), "pilha-antes"); save(st, "pilha-depois");
        ok(res < one * .5, "pilha"); ok(Math.max(left, right) < one * .6, "bordos");

        // imagens lisas ou iguais não podem rebentar
        Mem flat = new Mem(640, 480); Arrays.fill(flat.p, 0xFF808080); Mem f2 = (Mem) Fusion.average(new Src(Arrays.asList(flat, flat, flat, flat))); ok((f2.p[5000] & 255) == 128, "lisa"); Fusion.stack(new Src(Arrays.asList(flat, flat)));

        // tamanho real
        if (a.length > 0) { BufferedImage hg = scene(4032 + 300, 3024 + 300); List<Mem> z = new ArrayList<>(); for (int i = 0; i < 4; i++) z.add(noisy(view(hg, 4032, 3024, shake(r, 4032, 3024, 80, .5, 1)), 8, i)); long t0 = System.nanoTime(); Fusion.average(new Src(z)); System.out.printf("12 MP, 4 fotos, media: %.1f s%n", (System.nanoTime() - t0) / 1e9); t0 = System.nanoTime(); Fusion.stack(new Src(z)); System.out.printf("12 MP, 4 fotos, pilha: %.1f s%n", (System.nanoTime() - t0) / 1e9); }
        System.out.println("juncao OK");
    }
}
