package io.github.datharniel.lente;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.TreeMap;

/**
 * DNG do resultado junto: mosaico RGGB de 16 bits, já sem grão nem vinhetagem, para abrir num editor.
 * O DngCreator do Android só escreve com os níveis do sensor (10 bits), e perdia-se o que a junção ganhou.
 */
final class Dng {
    private Dng() {}

    private static final int BLACK = 1024, HEADROOM = 2;

    static void write(RawFusion.Linear l, RawFusion.Meta m, int orientation, String model, String date, OutputStream out) throws IOException {
        TreeMap<Integer, Object[]> t = new TreeMap<Integer, Object[]>();
        int bytes = l.w * l.h * 2;
        put(t, 254, 4, 0); put(t, 256, 4, l.w); put(t, 257, 4, l.h); put(t, 258, 3, 16); put(t, 259, 3, 1); put(t, 262, 3, 32803);
        t.put(271, new Object[]{2, ascii("Lente")}); t.put(272, new Object[]{2, ascii(model)});
        put(t, 273, 4, 0); put(t, 274, 3, orientation); put(t, 277, 3, 1); put(t, 278, 4, l.h); put(t, 279, 4, bytes); put(t, 284, 3, 1);
        t.put(305, new Object[]{2, ascii("Lente")}); t.put(306, new Object[]{2, ascii(date)});
        put(t, 33421, 3, 2, 2);
        t.put(33422, new Object[]{1, new byte[]{0, 1, 1, 2}});
        t.put(50706, new Object[]{1, new byte[]{1, 4, 0, 0}}); t.put(50707, new Object[]{1, new byte[]{1, 1, 0, 0}});
        t.put(50708, new Object[]{2, ascii(model + " Lente")});
        put(t, 50714, 4, BLACK); put(t, 50717, 4, 65535);
        t.put(50721, new Object[]{10, rationals(colorMatrix(m))});
        float top = Math.max(m.wb[0], Math.max(m.wb[1], m.wb[2])), low = Math.min(m.wb[0], Math.min(m.wb[1], m.wb[2]));
        t.put(50728, new Object[]{5, rationals(new double[]{low / m.wb[0], low / m.wb[1], low / m.wb[2]})});
        t.put(50730, new Object[]{10, rationals(new double[]{Math.log(HEADROOM) / Math.log(2)})});
        put(t, 50778, 3, 21);

        int n = t.size(), head = 8 + 2 + 12 * n + 4, extra = 0;
        for (Object[] e : t.values()) { int s = ((byte[]) raw(e)).length; if (s > 4) extra += (s + 1) & ~1; }
        int data = (head + extra + 15) & ~15;
        put(t, 273, 4, data);
        ByteBuffer b = ByteBuffer.allocate(data).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(8).putShort((short) n);
        int at = head;
        for (Integer tag : t.keySet()) {
            Object[] e = t.get(tag);
            byte[] v = raw(e);
            int type = (Integer) e[0], unit = type == 3 ? 2 : type == 4 ? 4 : type == 5 || type == 10 ? 8 : 1;
            b.putShort((short) (int) tag).putShort((short) type).putInt(v.length / unit);
            if (v.length <= 4) { b.put(v); for (int i = v.length; i < 4; i++) b.put((byte) 0); }
            else {
                b.putInt(at);
                int back = b.position();
                b.position(at); b.put(v); b.position(back);
                at += (v.length + 1) & ~1;
            }
        }
        b.putInt(0);
        out.write(b.array());

        float[] dec = new float[65536];
        for (int i = 0; i < dec.length; i++) { float v = i / 65535f; dec[i] = v * v * RawFusion.RANGE - RawFusion.LIFT; }
        float[] k = new float[3];
        for (int c = 0; c < 3; c++) k[c] = (65535 - BLACK) / (m.wb[c] * HEADROOM);
        byte[] row = new byte[l.w * 2 * 64];
        for (int y = 0, o = 0; y < l.h; y++) {
            for (int x = 0, i = y * l.w; x < l.w; x++, i++) {
                int c = (y & 1) + (x & 1);
                int v = Math.round(dec[(c == 0 ? l.r : c == 1 ? l.g : l.b)[i]] * k[c] + BLACK);
                v = v < 0 ? 0 : Math.min(65535, v);
                row[o++] = (byte) v; row[o++] = (byte) (v >> 8);
            }
            if (o == row.length || y == l.h - 1) { out.write(row, 0, o); o = 0; }
        }
    }

    /** XYZ para as cores do sensor, a partir da matriz que a câmara deu para esta luz. */
    static double[] colorMatrix(RawFusion.Meta m) {
        double[] xyz = {3.2404542, -1.5371385, -0.4985314, -0.9692660, 1.8760108, 0.0415560, 0.0556434, -0.2040259, 1.0572252};
        double[] inv = invert(m.ccm), o = new double[9];
        for (int r = 0; r < 3; r++) for (int c = 0; c < 3; c++) {
            double s = 0;
            for (int k = 0; k < 3; k++) s += inv[3 * r + k] * xyz[3 * k + c];
            o[3 * r + c] = s / m.wb[r];
        }
        return o;
    }

    static double[] invert(float[] m) {
        double a = m[0], b = m[1], c = m[2], d = m[3], e = m[4], f = m[5], g = m[6], h = m[7], i = m[8];
        double q = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g);
        return new double[]{(e * i - f * h) / q, (c * h - b * i) / q, (b * f - c * e) / q, (f * g - d * i) / q, (a * i - c * g) / q,
                (c * d - a * f) / q, (d * h - e * g) / q, (b * g - a * h) / q, (a * e - b * d) / q};
    }

    private static byte[] raw(Object[] e) { return (byte[]) e[1]; }

    private static void put(TreeMap<Integer, Object[]> t, int tag, int type, int... v) {
        ByteBuffer b = ByteBuffer.allocate(v.length * (type == 3 ? 2 : 4)).order(ByteOrder.LITTLE_ENDIAN);
        for (int x : v) if (type == 3) b.putShort((short) x); else b.putInt(x);
        t.put(tag, new Object[]{type, b.array()});
    }

    private static byte[] ascii(String s) {
        byte[] o = new byte[s.length() + 1];
        for (int i = 0; i < s.length(); i++) o[i] = (byte) (s.charAt(i) < 127 ? s.charAt(i) : '?');
        return o;
    }

    private static byte[] rationals(double[] v) {
        ByteBuffer b = ByteBuffer.allocate(8 * v.length).order(ByteOrder.LITTLE_ENDIAN);
        for (double x : v) b.putInt((int) Math.round(x * 1000000)).putInt(1000000);
        return b.array();
    }
}
