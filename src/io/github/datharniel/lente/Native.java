package io.github.datharniel.lente;

/**
 * As contas mais pesadas em C (native/lente.c), várias vezes mais rápidas do que em Java. Cada uma devolve false se não
 * puder trabalhar com o que recebeu, e quem chama faz então o mesmo em Java: a app não depende disto para funcionar.
 */
final class Native {
    private Native() {}

    /** Só os testes lhe mexem, para compararem as duas versões. */
    static boolean ON;
    static {
        boolean ok = false;
        try { System.loadLibrary("lente"); ok = version() == 3; } catch (Throwable e) { /* fica o Java */ }
        ON = ok;
    }

    private static native int version();
    static native boolean normal(short[] raw, float[] v, int w, int rows, int y, float[] black, float[] scale, float hot);
    static native boolean costs(float[] ref, int rw, int rh, int x, int y, float[] cur, int cw, int ch, int bx, int by, int n, int r, double[] cost);
    static native boolean kernels(float[] gray, int w, int h, int h0, int h1, float[] a, float[] b, float[] c, float sigma, float sharp);
    static native boolean expect(char[] color, int w, int h0, int h1, float four, float[] ref, float[] tol);
    static native boolean finish(int[] size, float[] f, char[] l, float[] u, float[] v, float[] a, float[] b, float[] table, float[] curve, int[] out);
    static native boolean robust(float[] v, int mw, int y0, int rows, float[] ref, float[] tol, int w, int h, float[] nodes, int[] cfa, float s, float bias, float[] work, float[] out);
    static native boolean gather(int[] size, int[] cfa, float[] fx, float[] fy, float[] gx, float[] gy, float[] robust, float[] a, float[] b, float[] c, float[] v, float[] acc);
    /** Nestas duas, out, ou e ov são só as linhas y0 a y1. */
    static native boolean luma(char[] l, char[] out, int w, int h, int y0, int y1, int step, byte[] grain, int gw, float unit, float strength, float[] weak, int hw, int hh);
    static native boolean chroma(float[] l, float[] u, float[] v, float[] ou, float[] ov, int w, int h, int y0, int y1, int step, byte[] grain, int gw, float sigmaL, float sigmaC);
}
