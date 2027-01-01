package android.graphics;
import java.awt.image.BufferedImage;
/** Com memória a sério: usar um bitmap depois de reciclado rebenta, como no telemóvel. */
public class Bitmap {
    public enum Config { ARGB_8888 } public enum CompressFormat { JPEG, PNG }
    private BufferedImage im; public final BufferedImage i;
    public static int alive;
    public Bitmap(BufferedImage b) { i = im = b; synchronized (Bitmap.class) { alive++; } }
    private BufferedImage in() { if (im == null) throw new IllegalStateException("bitmap reciclado"); return im; }
    public int getWidth() { return i.getWidth(); } public int getHeight() { return i.getHeight(); }
    public void recycle() { if (im != null) synchronized (Bitmap.class) { alive--; } im = null; } public boolean isRecycled() { return im == null; }
    public static Bitmap createBitmap(int w, int h, Config c) { return new Bitmap(new BufferedImage(w, h, 2)); }
    public static Bitmap createBitmap(int[] p, int w, int h, Config c) { Bitmap b = createBitmap(w, h, c); b.im.setRGB(0, 0, w, h, p, 0, w); return b; }
    public static Bitmap createBitmap(Bitmap s, int x, int y, int w, int h) { Bitmap b = createBitmap(w, h, null); b.im.setRGB(0, 0, w, h, s.in().getRGB(x, y, w, h, null, 0, w), 0, w); return b; }
    public static Bitmap createBitmap(Bitmap s, int x, int y, int w, int h, Matrix m, boolean f) { int t = ((int) m.deg % 360 + 360) % 360; boolean q = t % 180 != 0; Bitmap b = createBitmap(q ? h : w, q ? w : h, null); for (int j = 0; j < h; j++) for (int k = 0; k < w; k++) { int c = s.in().getRGB(x + k, y + j); if (t == 90) b.im.setRGB(h - 1 - j, k, c); else if (t == 180) b.im.setRGB(w - 1 - k, h - 1 - j, c); else if (t == 270) b.im.setRGB(j, w - 1 - k, c); else b.im.setRGB(k, j, c); } return b; }
    public static Bitmap createScaledBitmap(Bitmap s, int w, int h, boolean f) { Bitmap b = createBitmap(w, h, null); java.awt.Graphics2D g = b.im.createGraphics(); g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR); g.drawImage(s.in(), 0, 0, w, h, null); return b; }
    public void getPixels(int[] o, int off, int stride, int x, int y, int w, int h) { in().getRGB(x, y, w, h, o, off, stride); }
    public void setPixels(int[] o, int off, int stride, int x, int y, int w, int h) { in().setRGB(x, y, w, h, o, off, stride); }
    public void eraseColor(int c) { for (int y = 0; y < getHeight(); y++) for (int x = 0; x < getWidth(); x++) in().setRGB(x, y, c); }
    public boolean compress(CompressFormat f, int q, java.io.OutputStream o) { try { BufferedImage r = new BufferedImage(getWidth(), getHeight(), 1); r.createGraphics().drawImage(in(), 0, 0, null); javax.imageio.ImageWriter w = javax.imageio.ImageIO.getImageWritersByFormatName("jpg").next(); javax.imageio.ImageWriteParam p = w.getDefaultWriteParam(); p.setCompressionMode(2); p.setCompressionQuality(q / 100f); java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream(); w.setOutput(javax.imageio.ImageIO.createImageOutputStream(b)); w.write(null, new javax.imageio.IIOImage(r, null, null), p); w.dispose(); o.write(b.toByteArray()); return true; } catch (java.io.IOException e) { throw new RuntimeException(e); } }
}
