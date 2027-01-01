package io.github.datharniel.lente;

/** Uma imagem só em memória, para passar de um passo ao seguinte. */
final class Pixels implements Fusion.Img {
    final int w, h;
    final int[] p;
    Pixels(int w, int h) { this.w = w; this.h = h; p = new int[w * h]; }
    @Override public int w() { return w; }
    @Override public int h() { return h; }
    @Override public void get(int[] o, int y, int rows) { System.arraycopy(p, y * w, o, 0, rows * w); }
    @Override public void set(int[] o, int y, int rows) { System.arraycopy(o, 0, p, y * w, rows * w); }
}
