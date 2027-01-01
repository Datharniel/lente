package android.media;
import java.io.*; import java.util.*;
/** Os dados vão num segmento APP1 em texto: chega para confirmar o que passa de uma foto para a outra. */
public class ExifInterface {
    private final Map<String, String> m = new TreeMap<String, String>(); private final String path; private byte[] d;
    public ExifInterface(String p) throws IOException { path = p; try (InputStream i = new FileInputStream(p)) { read(i); } } public ExifInterface(InputStream i) throws IOException { path = null; read(i); }
    private void read(InputStream i) throws IOException { d = i.readAllBytes(); int k = find(d); if (k > 0) for (String l : new String(d, k + 10, len(d, k) - 8, "UTF-8").split("\n")) { int e = l.indexOf('='); if (e > 0) m.put(l.substring(0, e), l.substring(e + 1)); } }
    private static int len(byte[] d, int k) { return (d[k + 2] & 255) << 8 | d[k + 3] & 255; }
    private static int find(byte[] d) { int i = 2; while (i + 10 < d.length && (d[i] & 255) == 0xFF && (d[i + 1] & 255) >= 0xE0 && (d[i + 1] & 255) <= 0xEF) { if ((d[i + 1] & 255) == 0xE1 && d[i + 4] == 'E' && d[i + 5] == 'x') return i; i += 2 + len(d, i); } return -1; }
    public String getAttribute(String t) { return m.get(t); } public int getAttributeInt(String t, int o) { String v = m.get(t); return v == null ? o : Integer.parseInt(v); } public void setAttribute(String t, String v) { m.put(t, v); }
    public void saveAttributes() throws IOException { byte[] o = put(d, m); try (OutputStream w = new FileOutputStream(path)) { w.write(o); } d = o; }
    public static byte[] put(byte[] d, Map<String, String> m) throws IOException { int k = find(d); ByteArrayOutputStream o = new ByteArrayOutputStream(); o.write(d, 0, 2); StringBuilder s = new StringBuilder("Exif\0\0"); for (Map.Entry<String, String> e : m.entrySet()) s.append(e.getKey()).append('=').append(e.getValue()).append('\n'); byte[] b = s.toString().getBytes("UTF-8"); o.write(0xFF); o.write(0xE1); o.write((b.length + 2) >> 8); o.write(b.length + 2); o.write(b); int from = k > 0 ? k + 2 + len(d, k) : 2; if (k > 2) o.write(d, 2, k - 2); o.write(d, from, d.length - from); return o.toByteArray(); }
}
