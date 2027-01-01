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

    static final class Done { Uri uri; Bitmap thumb; int frames; String say; }

    /** O que se quer de um conjunto de fotos. */
    static final class Want { boolean dng, portrait; float ratio; Saver.Extra extra; }

    /** A rede que reconhece pessoas; lê-se uma vez. Só se usa na fila de trabalhos. */
    private static Net net;
    static synchronized Net net(Context c) throws IOException {
        if (net == null) {
            InputStream in = c.getResources().openRawResource(c.getResources().getIdentifier("person", "raw", c.getPackageName()));
            try { net = new Net(in); } finally { in.close(); }
        }
        return net;
    }

    /** Desfoca o fundo e grava ao lado da foto normal; null se não houver ninguém. Não mexe em b. */
    static Uri portrait(Context c, Bitmap b, int turn, byte[] original, float crop, float ratio, String name, int exif, final BitmapImg.Progress p, Done d, Saver.Extra x) throws Exception {
        BitmapImg out = new BitmapImg(Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888));
        boolean found = false;
        try {
            found = Portrait.run(new BitmapImg(b), out, turn, net(c), 1, new Portrait.Progress() { @Override public void at(float v) { p.at(v); } });
            if (!found) return null;
            d.thumb = Saver.turn(Bitmap.createScaledBitmap(out.b, b.getWidth() >= b.getHeight() ? 256 : 192, b.getWidth() >= b.getHeight() ? 192 : 256, true), turn);
            Uri u = Saver.merged(c, out.b, original, crop, ratio, name + "_RETRATO", exif, null, x);
            if (x != null && x.thumb != null) d.thumb = x.thumb;
            return u;
        } finally { if (!found) out.b.recycle(); }
    }

    private static BitmapImg.Progress part(final BitmapImg.Progress p, final float a, final float b) { return new BitmapImg.Progress() { @Override public void at(float v) { p.at(a + (b - a) * Math.min(1, v)); } }; }
    private static RawFusion.Progress raw(final BitmapImg.Progress p) { return new RawFusion.Progress() { @Override public void at(float v) { p.at(v); } }; }

    static Done run(Context c, RawBurst b, Want want, BitmapImg.Progress progress, final StringBuilder log) throws Exception {
        if (b.kind == Cam.RAW_STACK) return stack(c, b, want, progress, log);
        if (b.kind == Cam.RAW_STARS) return stars(c, b, want, progress, log);
        long t0 = System.nanoTime();
        if (b.result == null || b.count() < 3) throw new IOException("só chegaram " + b.count() + " fotos RAW, metadados " + (b.result != null) + (b.error != null ? ", " + b.error : ""));
        if (b.jpeg == null) throw new IOException("sem foto de comparação");
        RawFusion.Meta m = b.describe(log);
        List<ShortBuffer> frames = b.frames();
        if (b.error != null) log.append("raw: ").append(b.error).append('\n');

        Develop.Look look = reference(b, m, frames.get(0), log);
        final BitmapImg.Progress p = want.portrait ? part(progress, 0, 0.7f) : progress;
        RawFusion.Linear l = RawFusion.merge(frames, m, raw(p));
        int exif = exif(b);
        if (want.dng) Saver.linearDng(c, l, m, exif, b.name + "_LIMPA");
        long t1 = System.nanoTime();
        look.glow = new Develop.Glow();
        BitmapImg out = new BitmapImg(Bitmap.createBitmap(l.w, l.h, Bitmap.Config.ARGB_8888));
        Develop.run(l, m, look, out, raw(p));
        Done d = new Done();
        d.frames = l.frames;
        d.say = l.frames + " fotos RAW juntas" + (look.glow.map != null ? ", em Ultra HDR" : "");
        l = null;
        d.thumb = Saver.turn(Bitmap.createScaledBitmap(out.b, 256, 192, true), b.orientation);
        Uri second = null;
        if (want.portrait) try {
            second = portrait(c, out.b, b.orientation, b.jpeg, 1, want.ratio, b.name, exif, part(progress, 0.7f, 1), d, want.extra);
            d.say = second == null ? "Não encontrei ninguém: fica a foto sem desfoque" : "Retrato guardado, com e sem desfoque";
        } catch (Throwable e) { log.append("retrato: ").append(explain(e)); d.say = "O desfoque falhou: fica a foto normal"; }
        d.uri = Saver.merged(c, out.b, b.jpeg, 1, want.ratio, b.name + "_LIMPA", exif, look.glow, second == null ? want.extra : null);   // com desfoque, o efeito vai no retrato
        if (second != null) d.uri = second; else art(d, want, log);
        log.append(String.format(Locale.ROOT, "raw: %d de %d fotos, juntar %.1f s, resto %.1f s, motor em C %b, HDR %b%n", d.frames, frames.size(), (t1 - t0) / 1e9, (System.nanoTime() - t1) / 1e9, Native.ON, look.glow.map != null));
        return d;
    }

    private static void art(Done d, Want w, StringBuilder log) {
        if (w.extra == null) return;
        if (w.extra.thumb != null) d.thumb = w.extra.thumb;
        if (w.extra.error != null) log.append(w.extra.error).append('\n');
    }

    private static int exif(RawBurst b) { return b.orientation == 90 ? 6 : b.orientation == 180 ? 3 : b.orientation == 270 ? 8 : 1; }

    /** A foto normal serve de régua: confirma o enquadramento e dá o brilho. */
    private static Develop.Look reference(RawBurst b, RawFusion.Meta m, ShortBuffer first, StringBuilder log) throws Exception {
        int turn = pixelTurn(b.jpeg, b.orientation);
        float[] thumb = new float[RawFusion.TW * RawFusion.TH];
        Develop.Look look = new Develop.Look();
        look.target = small(b.jpeg, turn, b.crop, thumb, look);
        Fusion.Gray g = RawFusion.gray(first, m);
        float best = RawFusion.match(g, m, m.zoom, thumb), asked = m.zoom;
        if (asked > 1.05f) { float full = RawFusion.match(g, m, 1, thumb); if (full > best + 0.05f) { best = full; m.zoom = 1; } }
        log.append(String.format(Locale.ROOT, "raw: semelhança %.2f zoom %.2f brilho %.2f%n", best, m.zoom, look.target));
        // Sem zoom o enquadramento não engana; com zoom, uma diferença grande quer dizer que o RAW veio de outro recorte.
        if (asked > 1.05f && best < 0.35f) throw new IOException("o RAW não corresponde à foto (" + best + ")");
        return look;
    }

    /** Pilha de foco em RAW: junta e revela as fotos de cada posição, todas com os mesmos tons, e depois empilha. */
    private static Done stack(Context c, RawBurst b, Want want, BitmapImg.Progress progress, StringBuilder log) throws Exception {
        long t0 = System.nanoTime();
        if (b.result == null || b.jpeg == null || b.count() < 2) throw new IOException("só chegaram " + b.count() + " fotos RAW" + (b.error != null ? ", " + b.error : ""));
        RawFusion.Meta m = b.describe(log);
        List<ShortBuffer> frames = b.frames();
        Develop.Look look = reference(b, m, frames.get(0), log);
        look.fixed = new Develop.Fixed();
        List<java.io.File> steps = new java.util.ArrayList<java.io.File>();
        try {
            int groups = 0;
            for (int i = 0; i < frames.size(); i++) if (i == 0 || !b.steps.get(i).equals(b.steps.get(i - 1))) groups++;
            BitmapImg out = null;
            for (int i = 0; i < frames.size(); ) {
                int z = i;
                while (z < frames.size() && b.steps.get(z).equals(b.steps.get(i))) z++;
                BitmapImg.Progress p = part(progress, 0.75f * steps.size() / groups, 0.75f * (steps.size() + 1) / groups);
                RawFusion.Linear l = RawFusion.merge(frames.subList(i, z), m, raw(p));
                if (out == null) out = new BitmapImg(Bitmap.createBitmap(l.w, l.h, Bitmap.Config.ARGB_8888));
                Develop.run(l, m, look, out, raw(p));
                java.io.File f = java.io.File.createTempFile("pilha", ".jpg", c.getCacheDir());
                steps.add(f);
                OutputStream o = new java.io.FileOutputStream(f);
                try { if (!out.b.compress(Bitmap.CompressFormat.JPEG, 98, o)) throw new IOException("sem espaço"); } finally { o.close(); }
                i = z;
            }
            if (out != null) out.b.recycle();
            if (steps.size() < 2) throw new IOException("só chegou uma posição de foco");
            BitmapImg all = (BitmapImg) Fusion.stack(BitmapImg.files(steps, part(progress, 0.75f, 1)));
            Done d = new Done();
            d.frames = frames.size();
            d.say = steps.size() + " focos juntos numa, de " + d.frames + " fotos RAW";
            d.thumb = Saver.turn(Bitmap.createScaledBitmap(all.b, 256, 192, true), b.orientation);
            d.uri = Saver.merged(c, all.b, b.jpeg, 1, want.ratio, b.name + "_PILHA", exif(b), null, want.extra);
            art(d, want, log);
            log.append(String.format(Locale.ROOT, "pilha raw: %d focos, %d fotos, %.1f s%n", steps.size(), d.frames, (System.nanoTime() - t0) / 1e9));
            return d;
        } finally { for (java.io.File f : steps) f.delete(); }
    }

    /** Céu noturno: alinha as estrelas pela rotação da Terra e deixa o chão parado. */
    private static Done stars(Context c, RawBurst b, Want want, BitmapImg.Progress progress, StringBuilder log) throws Exception {
        long t0 = System.nanoTime();
        if (b.result == null || b.jpeg == null || b.count() < 3) throw new IOException("só chegaram " + b.count() + " fotos RAW" + (b.error != null ? ", " + b.error : ""));
        RawFusion.Meta m = b.describe(log);
        List<ShortBuffer> frames = b.frames();
        double[] times = new double[frames.size()];
        for (int i = 0; i < times.length; i++) times[i] = b.times.get(i) - b.times.get(0);
        Stars.Sky sky = new Stars.Sky();
        RawFusion.Linear l = Stars.merge(frames, times, m, sky, raw(progress));
        if (want.dng) Saver.linearDng(c, l, m, exif(b), b.name + "_ESTRELAS");
        Develop.Look look = new Develop.Look();
        look.target = 0.23f;
        look.stars = true;
        BitmapImg out = new BitmapImg(Bitmap.createBitmap(l.w, l.h, Bitmap.Config.ARGB_8888));
        Develop.run(l, m, look, out, raw(progress));
        Done d = new Done();
        d.frames = frames.size();
        int seconds = (int) Math.round(frames.size() * b.group * b.exposure);
        d.say = sky.omega != null ? sky.stars + " estrelas seguidas, " + seconds + " s de luz" : "Não vi estrelas que chegassem: juntei " + seconds + " s com tudo parado";
        d.thumb = Saver.turn(Bitmap.createScaledBitmap(out.b, 256, 192, true), b.orientation);
        d.uri = Saver.merged(c, out.b, b.jpeg, 1, want.ratio, b.name + "_ESTRELAS", exif(b), null, want.extra);
        art(d, want, log);
        log.append(String.format(Locale.ROOT, "estrelas: %d fotos de %d x %.1f s, %d estrelas, rotação %s da Terra, erro %.2f px, %.1f s%n", frames.size(), b.group, b.exposure, sky.stars,
                sky.omega == null ? "-" : String.format(Locale.ROOT, "%.2f", Math.sqrt(sky.omega[0] * sky.omega[0] + sky.omega[1] * sky.omega[1] + sky.omega[2] * sky.omega[2]) / Stars.TURN), sky.error, (System.nanoTime() - t0) / 1e9));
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
            if (b.jpeg != null) { z.putNextEntry(new ZipEntry("foto.jpg")); z.write(GainMap.bare(b.jpeg)); }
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
                .append("\norientacao=").append(b.orientation).append("\nexif=").append(b.jpeg == null ? 0 : Saver.degrees(b.jpeg)).append("\ngrupo=").append(b.group).append('\n');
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
