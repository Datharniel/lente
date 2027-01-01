package io.github.datharniel.lente;

/**
 * Segue a rotação do telemóvel durante uma panorâmica: para que lado vai, quanto já andou, quando é preciso outra foto e
 * para onde apontava a câmara no instante de cada uma. Ângulos em radianos.
 */
final class Sweep {
    private static final int SIZE = 1024;
    private final double[] camera;
    private final double fovX, fovY, focal, exposure;
    private final long[] times = new long[SIZE];
    private final double[][] poses = new double[SIZE][];
    private int n;
    private double[] prev, side, home;
    private double turn, lift, tilt, height, slow = 1;
    private long last;

    /** Já se percebeu o sentido; vertical = de baixo para cima ou ao contrário. */
    boolean decided, vertical;
    /** Ângulo percorrido (direita ou cima positivos), desvio da linha e velocidade. */
    double now, off, rate;
    /** Extremos já fotografados, campo de visão ao longo e através do movimento, e passo entre fotos. */
    double from, to, along, across, step;
    int shots;
    /** O lado positivo do movimento, e o de cima/direita através dele, no visor: x para a direita, y para baixo. */
    double[] way = {1, 0}, cross = {0, -1};

    Sweep(Panorama.Camera c) {
        camera = c.toDevice;
        fovX = 2 * Math.atan(c.w / 2.0 / c.focal);
        fovY = 2 * Math.atan(c.h / 2.0 / c.focal);
        focal = c.focal; exposure = c.exposure;
        along = across = fovY;   // até à primeira leitura
        step = 0.3 * along;
    }

    /** Uma leitura do sensor: rotação do telemóvel para o mundo (z para cima). */
    void add(long time, double[] device) {
        double[] r = Panorama.mul(device, camera), f = {r[2], r[5], r[8]};
        times[n % SIZE] = time; poses[n % SIZE] = r; n++;
        double el = Math.asin(Math.max(-1, Math.min(1, f[2])));
        if (prev == null) {
            double h = Math.sqrt(f[0] * f[0] + f[1] * f[1]);
            // A apontar para o chão ou para o teto não há direita no horizonte: usa-se a do ecrã.
            side = h > 0.3 ? new double[]{f[1] / h, -f[0] / h, 0} : new double[]{device[0], device[3], device[6]};
            home = device;
            tilt = el;
            slow = Math.max(0.3, Math.cos(el));
            aim(false);
            prev = r; last = time;
            return;
        }
        double[] d = Panorama.mul(r, Panorama.transpose(prev));
        double wx = (d[7] - d[5]) / 2, wy = (d[2] - d[6]) / 2, wz = (d[3] - d[1]) / 2;
        turn -= wz;
        lift += wx * side[0] + wy * side[1] + wz * side[2];
        height = el;
        double dt = (time - last) / 1e9;
        if (dt > 0) rate += (Math.sqrt(wx * wx + wy * wy + wz * wz) / dt - rate) * Math.min(1, dt / 0.12);
        prev = r; last = time;
        if (!decided && Math.max(Math.abs(turn) * slow, Math.abs(lift)) > 0.07) { decided = true; aim(Math.abs(lift) > Math.abs(turn) * slow); }
        now = vertical ? lift : turn;
        off = vertical ? turn * slow : height - tilt;
    }

    /** Fixa o sentido e, com ele, os campos de visão e as direções no visor. */
    private void aim(boolean up) {
        vertical = up;
        double[] t = Panorama.transpose(home), right = Panorama.apply(t, side[0], side[1], side[2]), k = Panorama.apply(Panorama.transpose(camera), right[0], right[1], right[2]);
        double[] f = Panorama.apply(camera, 0, 0, 1), top = {right[1] * f[2] - right[2] * f[1], right[2] * f[0] - right[0] * f[2], right[0] * f[1] - right[1] * f[0]};
        boolean x = Math.abs(k[0]) > Math.abs(k[1]);   // a direita da cena fica ao longo do lado comprido do sensor
        along = x != up ? fovX : fovY;
        across = x != up ? fovY : fovX;
        step = 0.3 * along / (up ? 1 : slow);
        way = main(up ? top : right);
        cross = main(up ? right : top);
    }

    private static double[] main(double[] v) { return Math.abs(v[0]) > Math.abs(v[1]) ? new double[]{Math.signum(v[0]), 0} : new double[]{0, -Math.signum(v[1])}; }

    boolean due() { return n > 0 && (shots == 0 || now > to + step || now < from - step); }

    /** Uma foto foi pedida agora. */
    void shot() {
        if (shots++ == 0) from = to = now;
        from = Math.min(from, now); to = Math.max(to, now);
    }

    /** Vale a pena mais uma foto para não perder a ponta? */
    boolean tail() { return shots > 0 && (now > to + 0.3 * step || now < from - 0.3 * step); }

    boolean full() { return !vertical ? to - from > 2 * Math.PI - 0.45 * along / slow : to - from > Math.PI * 0.9; }

    /** Mais depressa do que isto borra, ou as fotos deixam de chegar a tempo. */
    boolean fast() { return rate > Math.min(0.55, Math.min(step / 0.4, 10 / (focal * exposure))); }

    /** Câmara para mundo num instante; null se ainda não houver leituras. */
    double[] at(long time) {
        if (n == 0) return null;
        int b = n - 1, oldest = Math.max(0, n - SIZE);
        if (time >= times[b % SIZE]) return poses[b % SIZE];
        while (b > oldest && times[(b - 1) % SIZE] > time) b--;
        if (b == oldest) return poses[b % SIZE];
        double[] p = poses[(b - 1) % SIZE], q = poses[b % SIZE], d = Panorama.mul(q, Panorama.transpose(p));
        double k = (time - times[(b - 1) % SIZE]) / (double) Math.max(1, times[b % SIZE] - times[(b - 1) % SIZE]);
        return Panorama.mul(Panorama.exp((d[7] - d[5]) / 2 * k, (d[2] - d[6]) / 2 * k, (d[3] - d[1]) / 2 * k), p);
    }
}
