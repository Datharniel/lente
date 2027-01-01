package io.github.datharniel.lente;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Rect;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** As fotos e vídeos que a Lente tirou. O Android mostra a cada app os seus ficheiros sem pedir autorização. */
final class Gallery {
    private Gallery() {}

    static final class Item { Uri uri; String name, type; boolean video; long date; int orientation; }

    /** Da mais recente para a mais antiga. max = 0: todas. */
    static List<Item> list(Context c, int max) {
        List<Item> all = new ArrayList<Item>();
        for (int k = 0; k < 2; k++) {
            Uri base = k == 0 ? MediaStore.Images.Media.EXTERNAL_CONTENT_URI : MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
            String[] want = k == 0 ? new String[]{"_id", "_display_name", "mime_type", "date_added", "datetaken", "orientation"} : new String[]{"_id", "_display_name", "mime_type", "date_added", "datetaken"};
            Cursor q = null;
            try {
                q = c.getContentResolver().query(base, want, "relative_path LIKE ? AND is_pending = 0", new String[]{"DCIM/Lente%"}, "date_added DESC, _id DESC");
                while (q != null && q.moveToNext() && (max == 0 || all.size() < max * (k + 1) + 8)) {
                    Item i = new Item();
                    i.uri = ContentUris.withAppendedId(base, q.getLong(0));
                    i.name = q.getString(1); i.type = q.getString(2); i.video = k == 1;
                    if (i.name == null || "image/x-adobe-dng".equals(i.type) || i.name.endsWith(".dng")) continue;
                    i.date = q.getLong(4) > 0 ? q.getLong(4) : q.getLong(3) * 1000;
                    if (k == 0) i.orientation = q.getInt(5);
                    all.add(i);
                }
            } catch (RuntimeException e) { /* sem galeria: lista vazia */ } finally { if (q != null) q.close(); }
        }
        java.util.Collections.sort(all, new java.util.Comparator<Item>() { @Override public int compare(Item a, Item b) { return a.date == b.date ? b.name.compareTo(a.name) : a.date < b.date ? 1 : -1; } });
        return max > 0 && all.size() > max ? new ArrayList<Item>(all.subList(0, max)) : all;
    }

    private static int turn(Context c, Item i) {
        InputStream in = null;
        try {
            in = c.getContentResolver().openInputStream(i.uri);
            int v = ExifInterface.class.getConstructor(InputStream.class).newInstance(in).getAttributeInt("Orientation", 1);
            return v == 6 ? 90 : v == 3 ? 180 : v == 8 ? 270 : 0;
        } catch (Throwable e) { return i.orientation; } finally { close(in); }
    }

    private static void close(InputStream in) { if (in != null) try { in.close(); } catch (IOException e) { /* já está */ } }

    /** A foto já direita, com o lado maior até side píxeis (mais numa panorâmica, para não ficar uma tira esborratada). */
    static Viewer.Page load(Context c, Item i, int side, int least) throws IOException {
        Viewer.Page p = new Viewer.Page();
        if (i.video) {
            p.base = Video.thumb(c, i.uri, Math.min(1080, side));
            if (p.base == null) throw new IOException("sem imagem");
            p.w = p.base.getWidth(); p.h = p.base.getHeight();
            return p;
        }
        ContentResolver r = c.getContentResolver();
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        InputStream in = r.openInputStream(i.uri);
        try { BitmapFactory.decodeStream(in, null, o); } finally { close(in); }
        if (o.outWidth <= 0) throw new IOException("ilegível");
        int fullW = o.outWidth, fullH = o.outHeight, big = Math.max(fullW, fullH), less = Math.min(fullW, fullH), k = 1;
        while (big / (k * 2) >= side * 0.8 && (less / (k * 2) >= least || big / k > 4096) || big / k > 8000) k *= 2;
        o.inJustDecodeBounds = false;
        o.inSampleSize = k;
        in = r.openInputStream(i.uri);
        Bitmap b;
        try { b = BitmapFactory.decodeStream(in, null, o); } finally { close(in); }
        if (b == null) throw new IOException("ilegível");
        p.turn = turn(c, i);
        p.base = Saver.turn(b, p.turn);
        boolean flip = p.turn % 180 != 0;
        p.w = flip ? fullH : fullW; p.h = flip ? fullW : fullH;
        return p;
    }

    /** Um bocado da foto com o detalhe todo. area em píxeis da foto direita. */
    static Bitmap region(Context c, Item i, Viewer.Page p, Rect area, int sample) throws IOException {
        InputStream in = c.getContentResolver().openInputStream(i.uri);
        BitmapRegionDecoder d = null;
        try {
            d = BitmapRegionDecoder.newInstance(in, false);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            int[] s = Viewer.source(area.left, area.top, area.right, area.bottom, d.getWidth(), d.getHeight(), p.turn);
            Bitmap b = d.decodeRegion(new Rect(s[0], s[1], s[2], s[3]), o);
            return b == null ? null : Saver.turn(b, p.turn);
        } finally { if (d != null) d.recycle(); close(in); }
    }

    /** Miniatura de uma foto acabada de gravar. */
    static Bitmap small(Context c, Uri u) throws IOException {
        InputStream in = c.getContentResolver().openInputStream(u);
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(1 << 22);
        try { byte[] b = new byte[1 << 16]; int n; while ((n = in.read(b)) > 0) o.write(b, 0, n); } finally { close(in); }
        return Saver.thumb(o.toByteArray());
    }

    /** Uma cópia com os ajustes, ao lado da original. */
    static Uri edited(Context c, Item i, Edit e) throws Exception {
        ContentResolver r = c.getContentResolver();
        InputStream in = r.openInputStream(i.uri);
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(1 << 23);
        try { byte[] b = new byte[1 << 16]; int n; while ((n = in.read(b)) > 0) { o.write(b, 0, n); if (o.size() > 120000000) throw new IOException("ficheiro grande demais"); } } finally { close(in); }
        byte[] data = o.toByteArray();
        o = null;
        BitmapFactory.Options p = new BitmapFactory.Options();
        p.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, p);
        if (p.outWidth <= 0) throw new IOException("ilegível");
        p.inJustDecodeBounds = false;
        p.inSampleSize = (long) p.outWidth * p.outHeight > 60000000L ? 2 : 1;   // mais do que isto não cabe na memória
        Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, p);
        if (b == null) throw new IOException("ilegível");
        int turn = turn(c, i);
        int[] z = e.size(b.getWidth(), b.getHeight(), turn);
        Bitmap out = Bitmap.createBitmap(z[0], z[1], Bitmap.Config.ARGB_8888);
        e.render(new BitmapImg(b), turn, new BitmapImg(out));
        b.recycle();
        String name = i.name.replaceFirst("\\.[^.]*$", "").replaceFirst("_EDITADA$", "");
        return Saver.merged(c, out, data, 1, 0, name + "_EDITADA", 1, null, null);
    }

    /** O RAW guardado ao lado desta foto, ou null. */
    static Uri raw(Context c, Item i) {
        int dot = i.name.lastIndexOf('.');
        if (i.video || dot < 0) return null;
        Cursor q = null;
        try {
            q = c.getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, new String[]{"_id"}, "_display_name = ? AND relative_path LIKE ?",
                    new String[]{i.name.substring(0, dot) + ".dng", "DCIM/Lente%"}, null);
            return q != null && q.moveToFirst() ? ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, q.getLong(0)) : null;
        } catch (RuntimeException e) { return null; } finally { if (q != null) q.close(); }
    }

    /** No Android 11 ou mais recente vai para o lixo do telemóvel, de onde ainda se recupera. */
    static boolean hasTrash() { return Build.VERSION.SDK_INT >= 30; }

    static boolean remove(Context c, Uri u) {
        try {
            if (!hasTrash()) return c.getContentResolver().delete(u, null, null) > 0;
            ContentValues v = new ContentValues();
            v.put("is_trashed", 1);
            return c.getContentResolver().update(u, v, null, null) > 0;
        } catch (RuntimeException e) { return false; }
    }
}
