package io.github.datharniel.lente;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ShortBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Do conjunto de fotos RAW à fotografia guardada. Corre fora da thread principal. */
final class RawJob {
    private RawJob() {}

    static final class Done { Uri uri; Bitmap thumb; int frames; }

    static Done run(Context c, RawBurst b, boolean dng, BitmapImg.Progress progress, final StringBuilder log) throws Exception {
        long t0 = System.nanoTime();
        if (b.result == null || b.count() < 3) throw new IOException("só chegaram " + b.count() + " fotos RAW, metadados " + (b.result != null) + (b.error != null ? ", " + b.error : ""));
        if (b.jpeg == null) throw new IOException("sem foto de comparação");
        RawFusion.Meta m = b.describe(log);
        List<ShortBuffer> frames = b.frames();
        if (b.error != null) log.append("raw: ").append(b.error).append('\n');

        // A foto normal serve de régua: confirma o enquadramento e dá o brilho.
        int turn = pixelTurn(b.jpeg, b.orientation);
        float[] thumb = new float[RawFusion.TW * RawFusion.TH];
        Develop.Look look = new Develop.Look();
        float target = small(b.jpeg, turn, b.crop, thumb, look);
        Fusion.Gray g = RawFusion.gray(frames.get(0), m);
        float best = RawFusion.match(g, m, m.zoom, thumb), asked = m.zoom;
        if (asked > 1.05f) { float full = RawFusion.match(g, m, 1, thumb); if (full > best + 0.05f) { best = full; m.zoom = 1; } }
        log.append(String.format(Locale.ROOT, "raw: semelhança %.2f zoom %.2f brilho %.2f%n", best, m.zoom, target));
        // Sem zoom o enquadramento não engana; com zoom, uma diferença grande quer dizer que o RAW veio de outro recorte.
        if (asked > 1.05f && best < 0.35f) throw new IOException("o RAW não corresponde à foto (" + best + ")");

        final BitmapImg.Progress p = progress;
        RawFusion.Linear l = RawFusion.merge(frames, m, new RawFusion.Progress() { @Override public void at(float v) { p.at(v); } });
        int exif = b.orientation == 90 ? 6 : b.orientation == 180 ? 3 : b.orientation == 270 ? 8 : 1;
        if (dng) Saver.linearDng(c, l, m, exif, b.name);
        long t1 = System.nanoTime();
        look.target = target;
        BitmapImg out = new BitmapImg(Bitmap.createBitmap(l.w, l.h, Bitmap.Config.ARGB_8888));
        Develop.run(l, m, look, out, new RawFusion.Progress() { @Override public void at(float v) { p.at(v); } });
        Done d = new Done();
        d.frames = l.frames;
        d.thumb = Saver.turn(Bitmap.createScaledBitmap(out.b, 256, 192, true), b.orientation);
        d.uri = Saver.merged(c, out.b, b.jpeg, 1, b.name + "_LIMPA", exif);
        log.append(String.format(Locale.ROOT, "raw: %d de %d fotos, juntar %.1f s, resto %.1f s%n", l.frames, frames.size(), (t1 - t0) / 1e9, (System.nanoTime() - t1) / 1e9));
        return d;
    }

    /** Alguns telemóveis rodam os píxeis do JPEG, outros só anotam a rotação. */
    private static int pixelTurn(byte[] jpeg, int orientation) {
        try {
            ExifInterface e = ExifInterface.class.getConstructor(InputStream.class).newInstance(new ByteArrayInputStream(jpeg));
            int v = e.getAttributeInt("Orientation", 1);
            return v == 0 || v == 1 ? orientation : 0;
        } catch (Throwable t) { return 0; }
    }

    /** Miniatura em cinzento, na orientação do sensor, e os tons da foto; devolve o brilho médio. */
    private static float small(byte[] jpeg, int turn, float crop, float[] out, Develop.Look look) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 8;
        Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
        if (b == null) throw new IOException("foto ilegível");
        if (turn != 0) b = Saver.turn(b, 360 - turn);
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        int x0 = (int) ((w - w / crop) / 2), y0 = (int) ((h - h / crop) / 2), n = 0;
        float[] tones = new float[w * h / 9 + w + h];
        for (int y = y0; y < h - y0; y += 3) for (int x = x0; x < w - x0; x += 3) {
            int c = px[y * w + x];
            tones[n++] = 0.2126f * ((c >> 16) & 255) + 0.7152f * ((c >> 8) & 255) + 0.0722f * (c & 255);
        }
        tones = java.util.Arrays.copyOf(tones, n);
        java.util.Arrays.sort(tones);
        look.reference = tones;
        return RawFusion.shrink(px, w, h, crop, out);
    }

    /** Recorte das fotos RAW e metadados, para afinar o motor com este sensor. Não leva localização. */
    static Uri sample(Context c, RawBurst b, String diagnostics) throws IOException {
        List<ShortBuffer> frames = b.frames();
        RawFusion.Meta m = b.meta;
        ContentResolver r = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, b.name + "_amostra.zip");
        v.put(MediaStore.MediaColumns.MIME_TYPE, "application/zip");
        v.put("relative_path", "Download/Lente");
        Uri uri = r.insert(Uri.parse("content://media/external/downloads"), v);
        if (uri == null) throw new IOException("sem acesso às transferências");
        OutputStream out = r.openOutputStream(uri);
        if (out == null) throw new IOException("ficheiro não abriu");
        ZipOutputStream z = new ZipOutputStream(out);
        try {
            int side = Math.min(1280, Math.min(b.w, b.h) & ~1), n = Math.min(6, frames.size());
            int x0 = (b.w - side) / 2 & ~1, y0 = (b.h - side) / 2 & ~1;
            z.putNextEntry(new ZipEntry("meta.txt"));
            z.write(text(b, m, side, x0, y0, n, diagnostics).getBytes("UTF-8"));
            if (b.jpeg != null) { z.putNextEntry(new ZipEntry("foto.jpg")); z.write(b.jpeg); }
            for (int f = 0; f < n; f++) {
                z.putNextEntry(new ZipEntry("recorte" + f + ".raw"));
                ShortBuffer s = frames.get(f).duplicate();
                short[] row = new short[side];
                byte[] o = new byte[2 * side];
                for (int y = 0; y < side; y++) { s.position((y0 + y) * b.w + x0); s.get(row); bytes(row, o); z.write(o); }
            }
            // A foto inteira a um quarto, para ver a luz e as cores todas.
            z.putNextEntry(new ZipEntry("inteira.raw"));
            ShortBuffer s = frames.get(0).duplicate();
            short[] row = new short[b.w], less = new short[(b.w / 8) * 2];
            byte[] o = new byte[2 * less.length];
            for (int y = 0; y < b.h / 8 * 2; y++) {
                s.position(((y >> 1) * 8 + (y & 1)) * b.w); s.get(row);
                for (int x = 0; x < less.length; x++) less[x] = row[(x >> 1) * 8 + (x & 1)];
                bytes(less, o); z.write(o);
            }
            z.finish();
        } finally { z.close(); }
        return uri;
    }

    private static void bytes(short[] s, byte[] o) { for (int i = 0; i < s.length; i++) { o[2 * i] = (byte) s[i]; o[2 * i + 1] = (byte) (s[i] >> 8); } }

    private static String text(RawBurst b, RawFusion.Meta m, int side, int x0, int y0, int n, String diagnostics) {
        StringBuilder t = new StringBuilder();
        t.append("modelo=").append(Build.MODEL).append("\nw=").append(b.w).append("\nh=").append(b.h).append("\nrecorte=").append(side).append(',').append(x0).append(',').append(y0).append(',').append(n)
                .append("\norientacao=").append(b.orientation).append('\n');
        if (m != null) t.append("cfa=").append(m.cfa).append("\npreto=").append(list(m.black)).append("\nbranco=").append(m.white).append("\ns=").append(m.s).append("\no=").append(m.o)
                .append("\nwb=").append(list(m.wb)).append("\nccm=").append(list(m.ccm)).append("\nzoom=").append(m.zoom).append("\nvinheta=").append(m.shadingW).append('x').append(m.shadingH).append(':').append(list(m.shading))
                .append("\ndistorcao=").append(list(m.distortion)).append("\nintrinseca=").append(list(m.intrinsic)).append('\n');
        return t.append("\n").append(diagnostics).toString();
    }

    private static String list(float[] f) {
        if (f == null) return "";
        StringBuilder s = new StringBuilder();
        for (float x : f) s.append(s.length() > 0 ? "," : "").append(x);
        return s.toString();
    }

    /** Erro por extenso, com o sítio do nosso código onde aconteceu. */
    static String explain(Throwable e) {
        StringBuilder s = new StringBuilder();
        for (int depth = 0; e != null && depth < 4; e = e.getCause(), depth++) {
            s.append(depth > 0 ? "por causa de " : "").append(e).append('\n');
            int n = 0;
            for (StackTraceElement x : e.getStackTrace()) if (n < 3 || x.getClassName().contains("lente") && n < 7) { s.append("   ").append(x).append('\n'); n++; }
        }
        return s.toString();
    }

    static String date() { return new SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ROOT).format(new Date()); }
}
