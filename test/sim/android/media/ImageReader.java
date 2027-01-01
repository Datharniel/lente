package android.media;
import java.util.*;
/** Com o limite verdadeiro: quem não fechar as imagens fica sem receber mais. */
public class ImageReader {
    public interface OnImageAvailableListener { void onImageAvailable(ImageReader r); }
    public final int w, h, format, max; private final android.view.Surface s = new android.view.Surface(); private OnImageAvailableListener l; private android.os.Handler on; private final Deque<Image> ready = new ArrayDeque<Image>(); public int out, lost; public boolean closed;
    private ImageReader(int w, int h, int f, int m) { this.w = w; this.h = h; format = f; max = m; s.to = this; }
    public static ImageReader newInstance(int w, int h, int f, int m) { return new ImageReader(w, h, f, m); }
    public int getWidth() { return w; } public int getHeight() { return h; } public android.view.Surface getSurface() { return s; } public void setOnImageAvailableListener(OnImageAvailableListener a, android.os.Handler h) { l = a; on = h; } public void close() { closed = true; }
    public Image acquireNextImage() { if (closed) return null; if (out >= max) throw new IllegalStateException("maxImages"); Image i = ready.poll(); if (i != null) out++; return i; }
    public void give(Image i) { if (closed) return; if (ready.size() + out >= max + 2) { lost++; return; } ready.add(i); on.post(new Runnable() { public void run() { l.onImageAvailable(ImageReader.this); } }); }
}
