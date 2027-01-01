package io.github.datharniel.lente;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.DngCreator;
import android.media.ExifInterface;
import android.media.Image;
import android.net.Uri;
import android.provider.MediaStore;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Grava em DCIM/Lente. Corre sempre fora da thread principal. */
final class Saver {
    private Saver() {}

    static String name() { return "LENTE_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT).format(new Date()); }

    /** ratio = lado comprido a dividir pelo curto, ou 0 para a foto inteira. */
    static Uri jpeg(Context c, byte[] data, float crop, float ratio, String name) throws IOException {
        if (crop > 1.01f || ratio > 0) {
            try { data = crop(c, data, crop, ratio); } catch (Throwable t) { /* fica a foto inteira, não se perde nada */ }
        }
        return write(c, name + ".jpg", "image/jpeg", data, null, null, null, 0);
    }

    static Uri dng(Context c, Image raw, CameraCharacteristics ch, CaptureResult result, int exifOrientation, String name) throws IOException {
        return write(c, name + ".dng", "image/x-adobe-dng", null, raw, ch, result, exifOrientation);
    }

    private static Uri write(Context c, String file, String mime, byte[] data, Image raw,
                             CameraCharacteristics ch, CaptureResult result, int orientation) throws IOException {
        ContentResolver r = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, file);
        v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        v.put("relative_path", "DCIM/Lente");
        v.put("is_pending", 1);
        v.put(MediaStore.Images.ImageColumns.DATE_TAKEN, System.currentTimeMillis());
        Uri uri = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IOException("sem acesso à galeria");
        OutputStream o = null;
        try {
            o = r.openOutputStream(uri);
            if (o == null) throw new IOException("ficheiro não abriu");
            if (data != null) o.write(data);
            else {
                DngCreator dng = new DngCreator(ch, result);
                android.location.Location place = result.get(CaptureResult.JPEG_GPS_LOCATION);
                if (place != null) dng.setLocation(place);
                try { dng.setOrientation(orientation); dng.writeImage(o, raw); } finally { dng.close(); }
            }
            o.close();
            o = null;
        } catch (Throwable t) {
            if (o != null) try { o.close(); } catch (IOException e) { /* já falhou */ }
            r.delete(uri, null, null);
            throw t instanceof IOException ? (IOException) t : new IOException(t);
        }
        v.clear();
        v.put("is_pending", 0);
        r.update(uri, v, null, null);
        return uri;
    }

    /** DNG de 16 bits do resultado junto. */
    static Uri linearDng(Context c, RawFusion.Linear l, RawFusion.Meta m, int exif, String name) throws IOException {
        ContentResolver r = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name + ".dng");
        v.put(MediaStore.MediaColumns.MIME_TYPE, "image/x-adobe-dng");
        v.put("relative_path", "DCIM/Lente");
        v.put("is_pending", 1);
        Uri uri = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IOException("sem acesso à galeria");
        boolean ok = false;
        OutputStream o = r.openOutputStream(uri);
        try {
            if (o == null) throw new IOException("ficheiro não abriu");
            Dng.write(l, m, exif, android.os.Build.MODEL, RawJob.date(), o);
            ok = true;
        } finally {
            if (o != null) o.close();
            if (!ok) r.delete(uri, null, null);
        }
        v.clear();
        v.put("is_pending", 0);
        r.update(uri, v, null, null);
        return uri;
    }

    private static final String[] TAGS = {"Orientation", "DateTime", "DateTimeOriginal", "Make", "Model", "FNumber", "ExposureTime",
            "ISOSpeedRatings", "FocalLength", "WhiteBalance", "Flash", "SubSecTime",
            "SubSecTimeOriginal", "SubSecTimeDigitized", "DateTimeDigitized",
            // Só existem se a pessoa ligou a localização.
            "GPSLatitude", "GPSLatitudeRef", "GPSLongitude", "GPSLongitudeRef", "GPSAltitude", "GPSAltitudeRef", "GPSTimeStamp", "GPSDateStamp", "GPSProcessingMethod"};

    /** Recorte central sem ampliar: os píxeis que ficam são os que o sensor viu. */
    private static byte[] crop(Context c, byte[] data, float k, float ratio) throws IOException {
        BitmapRegionDecoder dec = BitmapRegionDecoder.newInstance(data, 0, data.length, false);
        int w = dec.getWidth(), h = dec.getHeight();
        Bitmap b = dec.decodeRegion(centre(w, h, k, ratio), null);
        dec.recycle();
        return encode(c, b, data, 0);
    }

    private static Rect centre(int w, int h, float k, float ratio) { int[] r = Edit.centre(w, h, k, ratio); return new Rect(r[0], r[1], r[2], r[3]); }

    /** Um efeito a juntar na gravação. Com keep, a foto sem ele também fica. */
    static final class Extra {
        final Effects.Fx fx; final boolean keep;
        Bitmap thumb;
        String error;
        Extra(Effects.Fx fx, boolean keep) { this.fx = fx; this.keep = keep; }
    }

    /** Aplica o efeito a uma foto normal já tirada. A original não é com este método. */
    static Uri effect(Context c, byte[] data, float crop, float ratio, String name, Extra x) throws IOException {
        Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length);
        if (b == null) throw new IOException("foto ilegível");
        Uri u = merged(c, b, data, crop, ratio, name, 0, null, x);
        if (x.error != null) throw new IOException(x.error);
        return u;
    }

    /** Resultado de várias fotos, com os dados EXIF de uma delas. */
    static Uri merged(Context c, Bitmap b, byte[] original, float crop, float ratio, String name, Extra x) throws IOException { return merged(c, b, original, crop, ratio, name, 0, null, x); }

    /** orientation: rotação EXIF a escrever, ou 0 para manter a do original. glow: mapa para Ultra HDR, ou null. */
    static Uri merged(Context c, Bitmap b, byte[] original, float crop, float ratio, String name, int orientation, Develop.Glow glow, Extra x) throws IOException {
        int w = b.getWidth(), h = b.getHeight();
        Rect r = centre(w, h, crop, ratio);
        if (r.width() < w || r.height() < h) {
            Bitmap k = Bitmap.createBitmap(b, r.left, r.top, r.width(), r.height());
            b.recycle();
            b = k;
        }
        Bitmap art = null;
        if (x != null && x.fx != null) try {
            int turn = orientation > 0 ? orientation == 6 ? 90 : orientation == 3 ? 180 : orientation == 8 ? 270 : 0 : degrees(original);
            art = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
            Effects.apply(new BitmapImg(b), new BitmapImg(art), x.fx, 1, turn, new Effects.Progress() { @Override public void at(float p) {} });
            boolean wide = art.getWidth() >= art.getHeight();
            x.thumb = turn(Bitmap.createScaledBitmap(art, wide ? 256 : 192, wide ? 192 : 256, true), turn);
        } catch (Throwable t) { x.error = "efeito: " + t; art = null; }
        if (art != null && !x.keep) {
            b.recycle();
            return write(c, name + "_EFEITO.jpg", "image/jpeg", encode(c, art, original, orientation), null, null, null, 0);
        }
        byte[] photo = encode(c, b, original, orientation);
        if (glow != null && glow.map != null) try {
            photo = GainMap.attach(photo, map(glow, r, w / (float) glow.w), glow.max);
        } catch (Exception e) { /* fica a fotografia normal */ }
        Uri plain = write(c, name + ".jpg", "image/jpeg", photo, null, null, null, 0);
        if (art == null) return plain;
        photo = null;
        try { return write(c, name + "_EFEITO.jpg", "image/jpeg", encode(c, art, original, orientation), null, null, null, 0); }
        catch (IOException e) { x.error = "efeito: " + e; x.thumb = null; return plain; }
    }

    /** A parte do mapa que corresponde ao recorte da fotografia, em JPEG. */
    private static byte[] map(Develop.Glow g, Rect r, float k) {
        int x0 = Math.round(r.left / k), y0 = Math.round(r.top / k), w = Math.min(g.w - x0, Math.max(1, Math.round(r.width() / k))), h = Math.min(g.h - y0, Math.max(1, Math.round(r.height() / k)));
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) px[y * w + x] = 0xFF000000 | (g.map[(y0 + y) * g.w + x0 + x] & 255) * 0x010101;
        Bitmap b = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, 92, o);
        b.recycle();
        return o.toByteArray();
    }

    static byte[] read(File f) throws IOException {
        byte[] o = new byte[(int) f.length()];
        FileInputStream i = new FileInputStream(f);
        try { for (int n = 0, k; n < o.length; n += k) if ((k = i.read(o, n, o.length - n)) < 0) throw new IOException("ficheiro curto"); } finally { i.close(); }
        return o;
    }

    static void keep(File f, byte[] data) throws IOException { FileOutputStream o = new FileOutputStream(f); try { o.write(data); } finally { o.close(); } }

    /** Restos de quando a app foi fechada a meio; as fotos por acabar (pend_) ficam para se recuperarem. */
    static void clean(Context c) {
        File[] all = c.getCacheDir().listFiles();
        if (all != null) for (File f : all) { String n = f.getName(); for (String s : new String[]{"raw", "pano", "foto_", "arrasto", "pilha", "video", "meio_"}) if (n.startsWith(s)) { f.delete(); break; } }
    }

    /** A foto de pé e recortada; com w e h, à medida deles, a tapar tudo e com o meio no meio. */
    static Bitmap upright(byte[] data, float crop, int w, int h) throws IOException {
        Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length);
        if (b == null) throw new IOException("foto ilegível");
        Rect r = centre(b.getWidth(), b.getHeight(), crop, 0);
        if (r.width() < b.getWidth()) b = Bitmap.createBitmap(b, r.left, r.top, r.width(), r.height());
        b = turn(b, degrees(data));
        if (w <= 0 || b.getWidth() == w && b.getHeight() == h) return b;
        float k = Math.max(w / (float) b.getWidth(), h / (float) b.getHeight());
        b = Bitmap.createScaledBitmap(b, Math.max(w, Math.round(b.getWidth() * k)), Math.max(h, Math.round(b.getHeight() * k)), true);
        return Bitmap.createBitmap(b, (b.getWidth() - w) / 2, (b.getHeight() - h) / 2, w, h);
    }

    /** Graus a rodar para a direita para uma foto destas ficar de pé. */
    static int degrees(byte[] jpeg) {
        try {
            int v = ExifInterface.class.getConstructor(InputStream.class).newInstance(new java.io.ByteArrayInputStream(jpeg)).getAttributeInt("Orientation", 1);
            return v == 6 ? 90 : v == 3 ? 180 : v == 8 ? 270 : 0;
        } catch (Throwable t) { return 0; }
    }

    /** JPEG novo a partir dos píxeis, com os EXIF do original. Recicla o bitmap. */
    private static byte[] encode(Context c, Bitmap b, byte[] data, int orientation) throws IOException {
        File in = File.createTempFile("foto_a", ".jpg", c.getCacheDir()), out = File.createTempFile("foto_b", ".jpg", c.getCacheDir());
        try {
            FileOutputStream o = new FileOutputStream(in);
            o.write(data); o.close();
            o = new FileOutputStream(out);
            b.compress(Bitmap.CompressFormat.JPEG, 97, o); o.close();
            b.recycle();
            ExifInterface a = new ExifInterface(in.getPath()), e = new ExifInterface(out.getPath());
            for (String tag : TAGS) { String v = a.getAttribute(tag); if (v != null) e.setAttribute(tag, v); }
            if (orientation > 0) e.setAttribute("Orientation", String.valueOf(orientation));
            e.saveAttributes();
            return read(out);
        } finally { in.delete(); out.delete(); }
    }

    static Bitmap thumb(byte[] jpeg) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 16;
        Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
        if (b == null) return null;
        return turn(b, degrees(jpeg));
    }

    static Bitmap turn(Bitmap b, int deg) {
        if (deg % 360 == 0) return b;
        Matrix m = new Matrix();
        m.postRotate(deg);
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }
}
