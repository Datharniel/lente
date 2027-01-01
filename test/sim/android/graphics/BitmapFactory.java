package android.graphics;
public class BitmapFactory {
    public static class Options { public boolean inJustDecodeBounds; public int inSampleSize = 1, outWidth, outHeight; }
    public static Bitmap decodeByteArray(byte[] d, int o, int n) { return decodeByteArray(d, o, n, null); }
    public static Bitmap decodeByteArray(byte[] d, int o, int n, Options p) { return decodeStream(new java.io.ByteArrayInputStream(d, o, n), null, p); }
    public static Bitmap decodeFile(String f) { return decodeFile(f, null); }
    public static Bitmap decodeFile(String f, Options p) { try (java.io.InputStream i = new java.io.FileInputStream(f)) { return decodeStream(i, null, p); } catch (java.io.IOException e) { return null; } }
    public static Bitmap decodeStream(java.io.InputStream i, Rect r, Options p) { try { java.awt.image.BufferedImage b = javax.imageio.ImageIO.read(i); if (b == null) return null; if (p != null) { p.outWidth = b.getWidth(); p.outHeight = b.getHeight(); if (p.inJustDecodeBounds) return null; } int k = p == null ? 1 : Math.max(1, p.inSampleSize); Bitmap o = Bitmap.createBitmap(Math.max(1, b.getWidth() / k), Math.max(1, b.getHeight() / k), null); for (int y = 0; y < o.getHeight(); y++) for (int x = 0; x < o.getWidth(); x++) o.i.setRGB(x, y, b.getRGB(x * k, y * k) | 0xFF000000); return o; } catch (java.io.IOException e) { return null; } }
}
