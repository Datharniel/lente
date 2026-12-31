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

    static Uri jpeg(Context c, byte[] data, float crop, String name) throws IOException {
        if (crop > 1.01f) {
            try { data = crop(c, data, crop); } catch (Throwable t) { /* fica a foto inteira, não se perde nada */ }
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
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name + "_LIMPA.dng");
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
            "SubSecTimeOriginal", "SubSecTimeDigitized", "DateTimeDigitized"};

    /** Recorte central sem ampliar: os píxeis que ficam são os que o sensor viu. */
    private static byte[] crop(Context c, byte[] data, float k) throws IOException {
        BitmapRegionDecoder dec = BitmapRegionDecoder.newInstance(data, 0, data.length, false);
        int w = dec.getWidth(), h = dec.getHeight();
        Bitmap b = dec.decodeRegion(centre(w, h, k), null);
        dec.recycle();
        return encode(c, b, data, 0);
    }

    private static Rect centre(int w, int h, float k) {
        int cw = Math.round(w / k), ch = Math.round(h / k);
        return new Rect((w - cw) / 2, (h - ch) / 2, (w - cw) / 2 + cw, (h - ch) / 2 + ch);
    }

    /** Resultado de várias fotos, com os dados EXIF de uma delas. */
    static Uri merged(Context c, Bitmap b, byte[] original, float crop, String name) throws IOException { return merged(c, b, original, crop, name, 0); }

    /** orientation: rotação EXIF a escrever, ou 0 para manter a do original. */
    static Uri merged(Context c, Bitmap b, byte[] original, float crop, String name, int orientation) throws IOException {
        if (crop > 1.01f) {
            Rect r = centre(b.getWidth(), b.getHeight(), crop);
            Bitmap k = Bitmap.createBitmap(b, r.left, r.top, r.width(), r.height());
            b.recycle();
            b = k;
        }
        return write(c, name + ".jpg", "image/jpeg", encode(c, b, original, orientation), null, null, null, 0);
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
            byte[] res = new byte[(int) out.length()];
            FileInputStream i = new FileInputStream(out);
            int n = 0;
            while (n < res.length) { int x = i.read(res, n, res.length - n); if (x < 0) break; n += x; }
            i.close();
            return res;
        } finally { in.delete(); out.delete(); }
    }

    static Bitmap thumb(byte[] jpeg) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 16;
        Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
        if (b == null) return null;
        int deg = 0;
        try {
            // Só interessa a rotação; a miniatura é circular.
            InputStream in = new java.io.ByteArrayInputStream(jpeg);
            ExifInterface e = ExifInterface.class.getConstructor(InputStream.class).newInstance(in);
            int v = e.getAttributeInt("Orientation", 1);
            deg = v == 6 ? 90 : v == 3 ? 180 : v == 8 ? 270 : 0;
        } catch (Throwable t) { /* sem rotação */ }
        return turn(b, deg);
    }

    static Bitmap turn(Bitmap b, int deg) {
        if (deg % 360 == 0) return b;
        Matrix m = new Matrix();
        m.postRotate(deg);
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }
}
