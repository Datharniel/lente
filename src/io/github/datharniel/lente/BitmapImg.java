package io.github.datharniel.lente;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.util.List;

/** Liga a Fusion às fotos JPEG tiradas de seguida. */
final class BitmapImg implements Fusion.Img {
    final Bitmap b;
    private final int w, h;
    BitmapImg(Bitmap b) { this.b = b; w = b.getWidth(); h = b.getHeight(); }
    @Override public int w() { return w; }
    @Override public int h() { return h; }
    @Override public void get(int[] o, int y, int rows) { b.getPixels(o, 0, w, 0, y, w, rows); }
    @Override public void set(int[] o, int y, int rows) { b.setPixels(o, 0, w, 0, y, w, rows); }

    interface Progress { void at(float p); }

    static Fusion.Source source(final List<byte[]> jpegs, final Progress progress) {
        return new Fusion.Source() {
            @Override public int count() { return jpegs.size(); }
            @Override public Fusion.Img open(int i) throws Exception {
                byte[] j = jpegs.get(i);
                Bitmap b = BitmapFactory.decodeByteArray(j, 0, j.length);
                if (b == null) throw new Exception("foto " + i + " ilegível");
                return new BitmapImg(b);
            }
            @Override public void close(Fusion.Img i) { ((BitmapImg) i).b.recycle(); }
            @Override public Fusion.Img create(int w, int h) { return new BitmapImg(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)); }
            @Override public void progress(float p) { progress.at(p); }
        };
    }

    /** O mesmo, com as fotos em ficheiros. */
    static Fusion.Source files(final List<java.io.File> files, final Progress progress) {
        return new Fusion.Source() {
            @Override public int count() { return files.size(); }
            @Override public Fusion.Img open(int i) throws Exception {
                Bitmap b = BitmapFactory.decodeFile(files.get(i).getPath());
                if (b == null) throw new Exception("foto " + i + " ilegível");
                return new BitmapImg(b);
            }
            @Override public void close(Fusion.Img i) { ((BitmapImg) i).b.recycle(); }
            @Override public Fusion.Img create(int w, int h) { return new BitmapImg(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)); }
            @Override public void progress(float p) { progress.at(p); }
        };
    }

    /** Nitidez de uma foto, a partir de uma versão reduzida. */
    static double sharpness(byte[] jpeg) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 2;
        Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
        if (b == null) return 0;
        try { return Fusion.sharpness(Fusion.quarter(new BitmapImg(b))); } catch (Exception e) { return 0; } finally { b.recycle(); }
    }
}
