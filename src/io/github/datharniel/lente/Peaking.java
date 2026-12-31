package io.github.datharniel.lente;

/** Realça os contornos nítidos numa versão pequena do visor. */
final class Peaking {
    private Peaking() {}

    static void run(int[] px, int w, int h, int color, int[] out) {
        int[] g = new int[w * h];
        for (int i = 0; i < g.length; i++) {
            int c = px[i];
            g[i] = (((c >> 16) & 255) * 77 + ((c >> 8) & 255) * 150 + (c & 255) * 29) >> 8;
        }
        // Segunda derivada: responde a detalhe fino e quase nada a contornos desfocados.
        long sum = 0;
        int[] e = new int[w * h];
        for (int y = 1; y < h - 1; y++) for (int x = 1; x < w - 1; x++) {
            int i = y * w + x;
            int v = Math.abs(4 * g[i] - g[i - 1] - g[i + 1] - g[i - w] - g[i + w]);
            e[i] = v; sum += v;
        }
        int threshold = Math.max(38, (int) (sum / Math.max(1, w * h) * 4));
        int rgb = color & 0xFFFFFF;
        for (int i = 0; i < out.length; i++) out[i] = e[i] > threshold ? 0xE6000000 | rgb : 0;
    }
}
