package io.github.datharniel.lente;

/** Histograma e zebras, a partir da versão pequena do visor. */
final class Analysis {
    private Analysis() {}
    static final int BINS = 48;

    /** Alturas 0..1; a escala ignora picos isolados para o resto não ficar esmagado. */
    static float[] histogram(int[] px) {
        int[] n = new int[BINS];
        for (int c : px) n[((((c >> 16) & 255) * 77 + ((c >> 8) & 255) * 150 + (c & 255) * 29) >> 8) * BINS / 256]++;
        int[] sorted = n.clone();
        java.util.Arrays.sort(sorted);
        float max = Math.max(1, sorted[BINS - 4] * 1.25f);
        float[] h = new float[BINS];
        for (int i = 0; i < BINS; i++) h[i] = Math.min(1, n[i] / max);
        return h;
    }

    /** Riscas onde pelo menos um canal está praticamente no máximo. */
    static void zebra(int[] px, int w, int[] out) {
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            if (Math.max((c >> 16) & 255, Math.max((c >> 8) & 255, c & 255)) < 252) continue;
            out[i] = ((i % w + i / w) % 12) < 6 ? 0xE6101411 : 0xE6FFFFFF;
        }
    }
}
