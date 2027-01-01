package io.github.datharniel.lente;

/** Contas puras (sem Android): marcador <-> valor, etiquetas e escolha da lente macro. */
final class Optics {
    private Optics() {}

    static float clamp(float v, float lo, float hi) { return v < lo ? lo : (v > hi ? hi : v); }

    static double log2(double v) { return Math.log(v) / Math.log(2); }

    /** Posição 0..1 para valor, em escala logarítmica. */
    static double logValue(float pos, double lo, double hi) {
        return lo * Math.pow(hi / lo, clamp(pos, 0, 1));
    }

    static float logPos(double v, double lo, double hi) {
        if (hi <= lo) return 0;
        return clamp((float) (Math.log(v / lo) / Math.log(hi / lo)), 0, 1);
    }

    /** Número de passos de 1/3 de stop entre dois limites. */
    static int thirds(double lo, double hi) { return Math.max(1, (int) Math.round(log2(hi / lo) * 3)); }

    static float snap(float pos, int steps) { return Math.round(clamp(pos, 0, 1) * steps) / (float) steps; }

    static String focusLabel(float pos, float maxDiopters, boolean calibrated) {
        if (maxDiopters <= 0) return "Foco fixo";
        float d = pos * maxDiopters;
        if (d < 0.02f) return "∞";
        if (!calibrated) return Math.round(pos * 100) + "%";
        float cm = 100f / d;
        if (cm >= 100) return comma(cm / 100f, 1) + " m";
        return comma(cm, cm < 10 ? 1 : 0) + " cm";
    }

    static String timeLabel(long ns) {
        double s = ns / 1e9;
        if (s >= 0.3) return comma((float) s, 1) + " s";
        double inv = 1 / s;
        double[] nice = {4, 5, 6, 8, 10, 13, 15, 20, 25, 30, 40, 50, 60, 80, 100, 125, 160, 200, 250, 320, 400,
                500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200, 4000, 5000, 6400, 8000, 10000, 12800, 16000,
                20000, 25600, 32000, 40000, 51200, 64000, 80000, 102400};
        double best = nice[0];
        for (double n : nice) if (Math.abs(Math.log(n / inv)) < Math.abs(Math.log(best / inv))) best = n;
        return "1/" + (int) best;
    }

    static String zoomLabel(float z) {
        if (z < 1) return comma(z, 1).replaceFirst("^0", "");
        return Math.abs(z - Math.round(z)) < 0.05f ? String.valueOf(Math.round(z)) : comma(z, 1);
    }

    static String comma(float v, int decimals) {
        String s = String.format(java.util.Locale.ROOT, "%." + decimals + "f", v);
        if (decimals > 0 && s.endsWith("0")) s = s.substring(0, s.length() - 2);
        return s.replace('.', ',');
    }

    /** Só compensa expor longamente se à mão já faltar luz: abaixo de 1/50 s a ISO 100. */
    static boolean dim(long timeNs, int iso) { return iso * (timeNs / 1e9) > 2; }

    /**
     * Exposição de uma sequência RAW: {tempo, ISO, número de fotos}. À mão, quase o mesmo tempo e outro ISO; parado, ISO
     * baixo e tempo longo, até 4 s por foto e cerca de 24 s no total. gain = quanta luz face à do automático.
     */
    static long[] plan(long timeNs, int iso, int isoMin, int isoMax, long timeMin, long timeMax, double gain, boolean steady) {
        double light = iso * (timeNs / 1e9);
        if (steady) {
            boolean dark = iso >= isoMax * 0.7;   // o automático já não chegava: dá-se mais luz do que ele pedia
            double want = light * (dark ? Math.max(3, gain) : gain), limit = Math.min(4, timeMax / 1e9);
            double t = Math.max(timeMin / 1e9, Math.min(limit, want / isoMin));
            long i = Math.max(isoMin, Math.min(isoMax, Math.round(want / t)));
            return new long[]{(long) (t * 1e9), i, Math.max(6, Math.min(12, Math.round(24 / t)))};
        }
        // Mais tempo apanha mesmo mais luz, mais ISO só a amplifica: até 1/125 s estica-se o tempo primeiro.
        double want = light * gain, now = timeNs / 1e9, longest = Math.max(now, Math.min(0.008, now * (iso <= isoMin * 1.2 ? 4 : 2)));
        long i = Math.max(isoMin, Math.min(isoMax, Math.round(want / longest)));
        long t = Math.max(timeMin, (long) (Math.min(longest, want / i) * 1e9));
        return new long[]{t, i, shots(t)};
    }

    /** Panorâmica: tempo curto para a rotação não borrar, subindo o ISO até metade do que a câmara dá. {tempo, ISO} */
    static long[] sweep(long timeNs, int iso, int isoMax) {
        double light = iso * (double) timeNs;
        long i = Math.max(iso, Math.min(isoMax / 2, Math.round(light / Math.min(timeNs, 5000000L))));
        return new long[]{(long) (light / i), i};
    }

    /** Arrasto: ISO o mais baixo possível e cada foto o mais comprida que a mão deixar. {tempo, ISO} */
    static long[] trail(long timeNs, int iso, int isoMin, int isoMax, long timeMin, long timeMax, boolean steady) {
        double light = iso * (timeNs / 1e9), longest = Math.min(timeMax / 1e9, steady ? 0.5 : 0.05);
        long i = (long) Math.ceil(Math.max(isoMin, Math.min(isoMax, light / longest)));
        return new long[]{Math.max(timeMin, Math.min(timeMax, (long) (light / i * 1e9))), i};
    }

    /**
     * Estrelas: tão comprida quanto o céu deixa sem as esticar mais do que um píxel e meio. {tempo, ISO, fotos por grupo}:
     * se a câmara não chegar a esse tempo, somam-se várias seguidas. level = zona mais clara de uma foto de medição feita
     * com timeNs e iso, ou menor que 0; most = quantas se podem somar sem passar dos 16 bits.
     */
    static long[] stars(float level, long timeNs, int iso, int isoMin, int isoMax, long timeMax, double focal, int most) {
        double sky = Math.max(1, Math.min(10, 1.7 / (focal * 7.3e-5))), t = Math.min(sky, timeMax / 1e9);
        double want = level < 0 ? 1600 : 0.5 / Math.max(0.002, level) * iso * (timeNs / 1e9) / t;
        // Um candeeiro pode rebentar: o que interessa é o céu.
        long i = Math.round(Math.max(isoMin, Math.min(isoMax, Math.max(400, Math.min(3200, want)))));
        return new long[]{(long) (t * 1e9), i, Math.max(1, Math.min(most, Math.round(sky / t)))};
    }

    static int shots(long t) { return t <= 50000000L ? 12 : t <= 80000000L ? 10 : t <= 130000000L ? 8 : t <= 500000000L ? 6 : 4; }

    /**
     * Quanta luz dar às fotos RAW, a partir de uma RAW de medição: level = zona mais clara (0..1 do que o sensor aguenta),
     * clipped = fração de pontos rebentados. Encher o sensor sem rebentar é o que dá menos grão nas sombras.
     */
    static double gain(float level, float clipped, boolean steady) {
        if (clipped > 0.01f) return 0.25;
        if (clipped > 0.0005f || level > 0.95f) return 0.4;
        return Math.min(steady ? 8 : 4, 0.8 / Math.max(0.01f, level));
    }

    /** Como viewToSensor, para um visor que pode estar espelhado (câmara da frente). */
    static float[] viewToSensor(float u, float v, int sensorOrientation, boolean mirrored) {
        return viewToSensor(mirrored ? 1 - u : u, v, sensorOrientation);
    }

    static int jpegOrientation(int sensor, int device, boolean front) {
        return ((front ? sensor - device : sensor + device) + 360) % 360;
    }

    static boolean newer(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < 3; i++) {
            int p = i < x.length ? Integer.parseInt(x[i]) : 0, q = i < y.length ? Integer.parseInt(y[i]) : 0;
            if (p != q) return p > q;
        }
        return false;
    }

    /** Largura aproximada (metros) do que cabe na foto à distância mínima. Menor é mais macro. */
    static double closestSubjectWidth(float sensorWidthMm, float focalMm, float minFocusDiopters) {
        if (minFocusDiopters <= 0 || focalMm <= 0) return Double.MAX_VALUE;
        return (sensorWidthMm / focalMm) / minFocusDiopters;
    }

    /** Ponto do visor vertical (0..1) para coordenadas do sensor (0..1). */
    static float[] viewToSensor(float u, float v, int sensorOrientation) {
        switch (sensorOrientation) {
            case 90: return new float[]{v, 1 - u};
            case 180: return new float[]{1 - u, 1 - v};
            case 270: return new float[]{1 - v, u};
            default: return new float[]{u, v};
        }
    }

    /** Tempo/ISO equivalentes para o visor não ficar lento em exposições longas. */
    static double[] previewExposure(double timeNs, double iso, double maxTimeNs, double maxIso) {
        if (timeNs <= maxTimeNs) return new double[]{timeNs, iso};
        return new double[]{maxTimeNs, Math.min(maxIso, iso * timeNs / maxTimeNs)};
    }
}
