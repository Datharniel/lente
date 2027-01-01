package io.github.datharniel.lente;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.SystemClock;
import android.view.TextureView;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Uma panorâmica: segue a rotação, pede cada foto no momento certo, desenha a tira e, no fim, junta tudo. */
final class PanoShoot implements SensorEventListener {
    private final Cam cam;
    private final Hud hud;
    private final TextureView texture;
    private final SensorManager sensors;
    private final Runnable finish;
    private final Panorama.Camera info;
    private final Sweep sweep;

    private static final class Shot { File file; double[] pose; }
    private final List<Shot> shots = new ArrayList<Shot>();

    private final float[] matrix = new float[9];
    private final double[] pose = new double[9];
    private Bitmap small, strip;
    private float stripK;
    private long drawn;
    private boolean stopped;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);

    static Sensor sensor(SensorManager m) {
        Sensor s = m.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        return s != null ? s : m.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
    }

    /** finish corre quando a volta está completa. */
    PanoShoot(Cam cam, Hud hud, TextureView texture, SensorManager sensors, Panorama.Camera info, Runnable finish) {
        this.cam = cam; this.hud = hud; this.texture = texture; this.sensors = sensors; this.info = info; this.finish = finish;
        sweep = new Sweep(info);
        hud.sweep = sweep;
        sensors.registerListener(this, sensor(sensors), 10000);
    }

    /** Restos de quando a app foi fechada a meio. */
    static void clean(Context c) {
        File[] all = c.getCacheDir().listFiles();
        if (all != null) for (File f : all) if (f.getName().startsWith("pano") && f.getName().endsWith(".jpg")) f.delete();
    }

    @Override public void onAccuracyChanged(Sensor sensor, int a) {}

    @Override public void onSensorChanged(SensorEvent e) {
        SensorManager.getRotationMatrixFromVector(matrix, e.values);
        for (int i = 0; i < 9; i++) pose[i] = matrix[i];
        boolean before = sweep.decided;
        sweep.add(e.timestamp, pose.clone());
        if (stopped) return;
        if (sweep.decided && !before) strip = null;   // sentido novo, tira nova
        if (sweep.due() && cam.panoShot()) { sweep.shot(); hud.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); }
        if (sweep.full()) { finish.run(); return; }
        long now = SystemClock.uptimeMillis();
        if (now - drawn < 50) return;
        drawn = now;
        draw();
        hud.invalidate();
    }

    /** Cola o que está no visor na posição atual da tira. */
    private void draw() {
        if (!texture.isAvailable()) return;
        boolean x = sweep.way[0] != 0;
        if (strip == null) {
            stripK = (float) (96 / sweep.across);
            int length = (int) Math.min(4096, (4 * Math.PI + sweep.along) * stripK);
            strip = Bitmap.createBitmap(x ? length : 96, x ? 96 : length, Bitmap.Config.ARGB_8888);
            strip.eraseColor(Color.TRANSPARENT);
            hud.strip = strip;
            hud.stripK = stripK;
        }
        if (small == null) small = Bitmap.createBitmap(90, 120, Bitmap.Config.ARGB_8888);
        texture.getBitmap(small);
        float at = (float) (sweep.now * (x ? sweep.way[0] : sweep.way[1])) * stripK, half = (float) sweep.along * stripK / 2;
        float off = (float) (sweep.off * (x ? sweep.cross[1] : sweep.cross[0])) * stripK;
        RectF to = x ? new RectF(strip.getWidth() / 2f + at - half, off, strip.getWidth() / 2f + at + half, 96 + off)
                : new RectF(off, strip.getHeight() / 2f + at - half, 96 + off, strip.getHeight() / 2f + at + half);
        new Canvas(strip).drawBitmap(small, new Rect(0, 0, 90, 120), to, paint);
    }

    /** Uma foto acabada de chegar. Corre na thread principal; o ficheiro grava-se em writer. */
    void add(Context c, final byte[] data, long time, java.util.concurrent.Executor writer) {
        final Shot s = new Shot();
        s.pose = sweep.at(time);
        if (s.pose == null) return;
        try { s.file = File.createTempFile("pano", ".jpg", c.getCacheDir()); } catch (IOException e) { return; }
        shots.add(s);
        writer.execute(new Runnable() { @Override public void run() {
            try { FileOutputStream o = new FileOutputStream(s.file); try { o.write(data); } finally { o.close(); } }
            catch (IOException e) { s.file.delete(); }
        } });
    }

    /** Pede a última foto, se a ponta ainda não tiver sido apanhada. */
    void stop() {
        if (stopped) return;
        stopped = true;
        if (sweep.tail() && cam.panoShot()) sweep.shot();
    }

    void release() { stopped = true; sensors.unregisterListener(this); hud.sweep = null; hud.strip = null; }

    int count() { return shots.size(); }

    static final class Done { Uri uri; Bitmap thumb; int frames, degrees; boolean whole; }

    /** Junta e grava. Fora da thread principal. */
    Done join(Context app, final BitmapImg.Progress progress, StringBuilder log) throws Exception {
        for (int i = shots.size() - 1; i >= 0; i--) if (shots.get(i).file.length() == 0) shots.remove(i).file.delete();
        Done d = new Done();
        d.frames = shots.size();
        try {
            if (d.frames < 2) throw new IOException("só chegaram " + d.frames + " fotos");
            long t0 = System.nanoTime();
            double heap = Runtime.getRuntime().maxMemory(), f = info.focal;
            int limit = (int) Math.max(8e6, Math.min(40e6, (heap - 110e6) / 6.5));
            // Em tamanho inteiro se couber na memória; numa volta grande, a metade já enche uma foto enorme.
            double whole = (sweep.to - sweep.from + sweep.along) * f * 2 * Math.tan(sweep.across / 2) * f;
            int sample = info.w > 2400 && whole * 0.8 > limit ? 2 : 1;
            double[][] r = new double[d.frames][];
            for (int i = 0; i < d.frames; i++) r[i] = shots.get(i).pose;
            Panorama.Result o;
            try { o = Panorama.stitch(source(sample), f / sample, r, limit, scaled(progress)); }
            catch (OutOfMemoryError e) {
                log.append("panorâmica: sem memória a 1/").append(sample).append('\n');
                sample *= 2; limit /= 2;
                o = Panorama.stitch(source(sample), f / sample, r, limit, scaled(progress));
            }
            log.append(String.format(Locale.ROOT, "panorâmica: %d fotos 1/%d, %dx%d, %.0f graus, focal %.0f de %.0f, erro %.2f px, %.1f s, memória %d MB%n",
                    d.frames, sample, o.w, o.h, o.degrees, o.focal * sample, f, o.error, (System.nanoTime() - t0) / 1e9, (int) (heap / 1e6)));
            Bitmap b = Bitmap.createBitmap(o.w, o.h, Bitmap.Config.ARGB_8888);
            b.setPixels(o.px, 0, o.w, 0, 0, o.w, o.h);
            o.px = null;
            d.degrees = (int) Math.round(o.degrees);
            d.thumb = Saver.turn(Bitmap.createScaledBitmap(b, Math.max(1, o.w * 192 / o.h), 192, true), o.vertical ? 90 : 0);
            d.uri = Saver.merged(app, b, read(shots.get(0).file), 1, info.name + "_PANO", o.vertical ? 6 : 1);
            d.whole = true;
            return d;
        } catch (Throwable e) {
            log.append("panorâmica: ").append(RawJob.explain(e));
            // Se a junção falhar, ficam as fotos soltas.
            for (int i = 0; i < shots.size(); i++) {
                File one = shots.get(i).file;
                ExifInterface x = new ExifInterface(one.getPath());
                x.setAttribute("Orientation", String.valueOf(info.exif));
                x.saveAttributes();
                byte[] data = read(one);
                d.uri = Saver.jpeg(app, data, 1, info.name + (i < 9 ? "_0" : "_") + (i + 1));
                d.thumb = Saver.thumb(data);
            }
            return d;
        } finally { drop(); }
    }

    private static Panorama.Progress scaled(final BitmapImg.Progress p) { return new Panorama.Progress() { @Override public void at(float v) { p.at(v * 0.95f); } }; }

    private Fusion.Source source(final int sample) {
        return new Fusion.Source() {
            @Override public int count() { return shots.size(); }
            @Override public Fusion.Img open(int i) throws Exception {
                BitmapFactory.Options p = new BitmapFactory.Options();
                p.inSampleSize = sample;
                Bitmap b = BitmapFactory.decodeFile(shots.get(i).file.getPath(), p);
                if (b == null) throw new IOException("foto " + i + " ilegível");
                return new BitmapImg(b);
            }
            @Override public void close(Fusion.Img i) { ((BitmapImg) i).b.recycle(); }
            @Override public Fusion.Img create(int w, int h) { throw new UnsupportedOperationException(); }
            @Override public void progress(float p) {}
        };
    }

    void drop() { for (Shot s : shots) s.file.delete(); }

    private static byte[] read(File f) throws IOException {
        byte[] o = new byte[(int) f.length()];
        FileInputStream i = new FileInputStream(f);
        try { for (int n = 0, k; n < o.length && (k = i.read(o, n, o.length - n)) > 0; ) n += k; } finally { i.close(); }
        return o;
    }
}
