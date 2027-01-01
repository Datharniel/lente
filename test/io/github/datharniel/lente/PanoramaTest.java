package io.github.datharniel.lente;
import java.awt.*; import java.awt.geom.*; import java.awt.image.BufferedImage; import java.util.*; import java.util.List;

/** Fotografa um mundo esférico conhecido com tremura, erro de giroscópio, luz a variar e gente a andar, e mede a junção. */
public class PanoramaTest {
    static int TW = 7200, TH = 3600; static int[] T;
    static void ok(boolean b, String m) { if (!b) throw new AssertionError(m); }
    static void world() {
        BufferedImage b = new BufferedImage(TW, TH, 1); Graphics2D g = b.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); Random r = new Random(5);
        g.setPaint(new GradientPaint(0, 0, new Color(70, 120, 190), 0, TH / 2, new Color(205, 220, 235))); g.fillRect(0, 0, TW, TH / 2);
        g.setPaint(new GradientPaint(0, TH / 2, new Color(140, 125, 95), 0, TH, new Color(60, 70, 45))); g.fillRect(0, TH / 2, TW, TH / 2);
        for (int i = 0; i < 260; i++) { g.setColor(new Color(255, 255, 255, 14 + r.nextInt(30))); int w = 100 + r.nextInt(500); g.fillOval(r.nextInt(TW), r.nextInt(TH / 2 - 200), w, w / 4); }
        for (int i = 0; i < 90; i++) { int w = 60 + r.nextInt(160), h = 120 + r.nextInt(620), x = r.nextInt(TW), y = TH / 2 + 30 - h; g.setColor(Color.getHSBColor(r.nextFloat(), .25f, .35f + r.nextFloat() * .5f)); g.fillRect(x, y, w, h); g.setColor(new Color(30, 30, 40)); for (int u = x + 10; u < x + w - 14; u += 22) for (int v = y + 12; v < y + h - 20; v += 28) g.fillRect(u, v, 11, 15); }
        for (int i = 0; i < 9000; i++) { g.setColor(new Color(60 + r.nextInt(120), 60 + r.nextInt(100), 30 + r.nextInt(70))); double x = r.nextInt(TW), y = TH / 2 + 30 + r.nextInt(TH / 2 - 40); g.draw(new Line2D.Double(x, y, x + r.nextInt(18) - 9, y - r.nextInt(26))); }
        g.setFont(new Font("SansSerif", Font.BOLD, 90)); for (int i = 0; i < 24; i++) { g.setColor(Color.WHITE); g.drawString(i * 15 + "°", i * TW / 24 - 60, TH / 2 - 160); }
        T = b.getRGB(0, 0, TW, TH, null, 0, TW);
    }
    static double[] look(double az, double el, double roll, double sensor) { // câmara para mundo; azimute a partir de norte, para a direita
        double[] f = {Math.sin(az) * Math.cos(el), Math.cos(az) * Math.cos(el), Math.sin(el)}, right = {Math.cos(az), -Math.sin(az), 0}, down = {Math.sin(az) * Math.sin(el), Math.cos(az) * Math.sin(el), -Math.cos(el)};
        double c = Math.cos(roll + sensor), s = Math.sin(roll + sensor); double[] x = new double[3], y = new double[3]; for (int i = 0; i < 3; i++) { x[i] = c * right[i] + s * down[i]; y[i] = -s * right[i] + c * down[i]; }
        return new double[]{x[0], y[0], f[0], x[1], y[1], f[1], x[2], y[2], f[2]};
    }
    static int sample(double[] d) { double az = Math.atan2(d[0], d[1]), el = Math.atan2(d[2], Math.hypot(d[0], d[1])), u = (az / (2 * Math.PI) + 1) % 1 * TW, v = (0.5 - el / Math.PI) * TH - .5; int ix = (int) u, iy = Math.max(0, Math.min(TH - 2, (int) v)); double a = u - ix, b = v - iy; int o = 0;
        int p = T[iy * TW + ix % TW], q = T[iy * TW + (ix + 1) % TW], r = T[(iy + 1) * TW + ix % TW], s = T[(iy + 1) * TW + (ix + 1) % TW]; for (int k = 0; k < 24; k += 8) o |= (int) ((((p >> k) & 255) * (1 - a) + ((q >> k) & 255) * a) * (1 - b) + (((r >> k) & 255) * (1 - a) + ((s >> k) & 255) * a) * b) << k; return o; }
    static FusionTest.Mem shoot(double[] r, double f, int w, int h, long seed, double walker, double gain) {
        FusionTest.Mem m = new FusionTest.Mem(w, h); Random q = new Random(seed);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { double[] d = Panorama.apply(r, (x + .5 - w / 2.0) / f, (y + .5 - h / 2.0) / f, 1); int c = sample(d);
            double az = Math.atan2(d[0], d[1]), el = Math.atan2(d[2], Math.hypot(d[0], d[1])), da = Math.atan2(Math.sin(az - walker), Math.cos(az - walker)); if (Math.abs(da) < .035 && el < .03 && el > -.3) c = 0xC02020;
            double g = gain * (1 + .12 * (x / (double) w - .5)); int o = 0; for (int k = 0; k < 24; k += 8) o |= Math.max(0, Math.min(255, (int) Math.round(((c >> k) & 255) * g + q.nextGaussian() * 3))) << k; m.p[y * w + x] = 0xFF000000 | o; }
        return m;
    }
    /** Fotografa de start em passos, com o telemóvel ao alto (sensor deitado a 90°) ou deitado. */
    static Panorama.Result go(String name, double start, double step, int n, boolean up, double sensor, int w, int h, double f, double ferr, boolean walker) throws Exception {
        Random r = new Random(11); List<FusionTest.Mem> l = new ArrayList<FusionTest.Mem>(); double[][] gy = new double[n][], truth = new double[n][]; double drift = 0;
        for (int i = 0; i < n; i++) {
            double a = start + i * step + r.nextGaussian() * .015, j = r.nextGaussian() * .012, roll = r.nextGaussian() * .012;
            truth[i] = up ? look(.3 + j, a, roll, sensor) : look(a, .05 + j, roll, sensor); drift += r.nextGaussian() * .002;
            l.add(shoot(truth[i], f, w, h, i, walker ? start + .25 + i * .05 : 99, 1 + r.nextGaussian() * .05));
            gy[i] = Panorama.mul(Panorama.exp(r.nextGaussian() * .005, r.nextGaussian() * .005, r.nextGaussian() * .005 + drift), truth[i]);
        }
        long t0 = System.nanoTime(); Panorama.Result o = Panorama.stitch(new FusionTest.Src(l), f * (1 + ferr), gy, 36000000, new Panorama.Progress() { public void at(float p) {} }); double sec = (System.nanoTime() - t0) / 1e9;
        double worst = 0; for (int i = 1; i < n; i++) { double[] a = Panorama.mul(Panorama.transpose(truth[i - 1]), truth[i]), b = Panorama.mul(Panorama.transpose(o.r[i - 1]), o.r[i]), d = Panorama.mul(Panorama.transpose(a), b); worst = Math.max(worst, Math.acos(Math.min(1, (d[0] + d[4] + d[8] - 1) / 2)) * f); }
        System.out.printf("panoramica %s: %d fotos, %dx%d, %.0f graus, focal %+.2f%%, erro entre vizinhas %.2f px (pares %.2f), %.1f s%n", name, n, o.w, o.h, o.degrees, (o.focal / f - 1) * 100, worst, o.error, sec);
        BufferedImage b = new BufferedImage(o.w, o.h, 1); b.setRGB(0, 0, o.w, o.h, o.px, 0, o.w); new java.io.File("build/ui").mkdirs(); javax.imageio.ImageIO.write(b, "png", new java.io.File("build/ui/pano-" + name + ".png"));
        int empty = 0; for (int i = 0; i < o.w * o.h; i++) if (o.px[i] == 0) empty++; ok(empty < o.w * o.h / 2000, "buracos " + empty); ok(worst < 2.5, "alinhamento " + worst); ok(o.vertical == up, "sentido"); return o;
    }
    /** Gira como uma mão o faria: devagar, a tremer, com o telemóvel de pé (roll 0) ou deitado (roll 90°). */
    static Sweep sweep(double roll, double to) { return sweep(roll, to, false, .05, false, new ArrayList<Long>()); }
    static Sweep sweep(double roll, double to, boolean up, double tilt, boolean front, List<Long> shots) {
        Panorama.Camera c = new Panorama.Camera(); c.w = 4080; c.h = 3072; c.focal = 2870; c.exposure = .005; c.toDevice = Panorama.toDevice(front ? 270 : 90, front); double[] back = Panorama.transpose(c.toDevice);
        Sweep s = new Sweep(c); Random q = new Random(3); double j = 0; int n = (int) (Math.abs(to) / .003) + 30;
        for (int i = 0; i < n; i++) { double a = to * Math.max(0, i - 30) / (n - 30); j = j * .98 + q.nextGaussian() * .0006; double[] r = up ? look(.4 + j, tilt + a, roll + j, Math.toRadians(front ? 270 : 90)) : look(.4 + a, tilt + j, roll + j, Math.toRadians(front ? 270 : 90)); long t = 1000000000L + i * 10000000L; s.add(t, Panorama.mul(r, back)); if (s.due()) { s.shot(); shots.add(t); }
            double[] z = Panorama.mul(Panorama.transpose(s.at(t)), r); ok(z[0] + z[4] + z[8] > 2.999999, "posição"); }
        return s;
    }
    static void sweeps() {
        double q = Math.PI / 2; double[] d = Panorama.transpose(Panorama.toDevice(90, false)), m = Panorama.mul(look(0, 0, 0, q), d); ok(Math.abs(m[0] - 1) < 1e-9 && Math.abs(m[7] - 1) < 1e-9, "eixos do telemóvel: x para a direita, y para cima");
        Object[][] all = {{0., 1.2, false, .05, false, "1,0"}, {0., -1.2, false, .05, false, "1,0"}, {q, 1.2, false, .05, false, "0,-1"}, {-q, 1.2, false, .05, false, "0,1"}, {0., 1.1, true, -.3, false, "0,-1"}, {q, 1.1, true, -.3, false, "-1,0"}, {0., 1.2, false, .05, true, "-1,0"}, {0., 1.2, false, .7, false, "1,0"}};
        for (Object[] o : all) { List<Long> l = new ArrayList<Long>(); double to = (Double) o[1]; Sweep s = sweep((Double) o[0], to, (Boolean) o[2], (Double) o[3], (Boolean) o[4], l); String way = (int) s.way[0] + "," + (int) s.way[1];
            System.out.printf("varrer %s: %.2f de %.2f, %d fotos, passo %.0f graus, para %s%n", o[2].equals(true) ? "cima" : "lado", s.now, to, l.size(), Math.toDegrees(s.step), way);
            ok(s.decided && s.vertical == (Boolean) o[2] && way.equals(o[5]), "sentido " + way + " em vez de " + o[5]); ok(Math.abs(s.now - to) < .03, "ângulo"); ok(Math.abs(s.off) < .03, "desvio"); ok(l.size() == s.shots && l.size() == 1 + (int) (Math.abs(to) / s.step + .1) || l.size() == 1 + (int) (Math.abs(to) / s.step - .1), "fotos " + l.size()); ok(!s.fast() && !s.full(), "ritmo " + s.rate); }
        Panorama.Camera e = new Panorama.Camera(); e.w = 4080; e.h = 3072; e.focal = 2870; e.exposure = .005; e.toDevice = Panorama.toDevice(90, false); Sweep z = new Sweep(e); ok(z.along > .5 && z.across > .5 && !z.due() && !z.tail() && !z.fast() && !z.full() && z.at(5) == null, "antes da primeira leitura");
        Sweep s = sweep(0, 6.1); ok(s.full(), "volta completa"); s = sweep(0, 5.2); ok(!s.full(), "quase");
    }
    public static void main(String[] a) throws Exception {
        sweeps();
        world(); double q = Math.PI / 2;
        Panorama.Result o = go("direita", -.9, .27, 8, false, q, 800, 600, 620, .015, true); ok(o.degrees > 125 && o.h > 620, "corte a mais " + o.degrees + " " + o.h);
        go("esquerda", .9, -.27, 6, false, q, 800, 600, 620, -.01, false);
        go("deitado", -.5, .36, 5, false, 0, 800, 600, 620, 0, false);
        go("ultra", -.5, .4, 5, false, q, 800, 600, 300, .07, false);
        o = go("cima", -.3, .26, 5, true, q + q, 800, 600, 620, .01, false); ok(o.degrees > 80, "vertical " + o.degrees);
        o = go("volta", 0, .27, 24, false, q, 800, 600, 620, .01, false); ok(o.degrees > 355, "360: " + o.degrees);
        System.out.println("panoramica OK");
    }
}
