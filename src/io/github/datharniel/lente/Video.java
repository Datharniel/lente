package io.github.datharniel.lente;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.view.Surface;
import java.io.File;
import java.io.IOException;

/** Uma gravação: prepara o codificador, grava em DCIM/Lente e fecha o ficheiro. */
final class Video {
    interface Ended { void onError(String why); }

    private static final int HEVC = 5;
    private final Context c;
    private final MediaRecorder r = new MediaRecorder();
    private Uri uri;
    private ParcelFileDescriptor file;
    private boolean started;
    final boolean audio;

    private Video(Context c, boolean audio) { this.c = c; this.audio = audio; }

    static int bitrate(int height, int fps) {
        int base = height >= 2160 ? 45000000 : 20000000;
        return fps > 30 ? base * 3 / 2 : base;
    }

    private void setup(Surface input, int[] mode, int orientation) {
        // 4K em H.265, para não ocupar o dobro; 1080p em H.264, que abre em todo o lado.
        if (audio) r.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
        r.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        r.setVideoEncodingBitRate(bitrate(mode[1], mode[2]));
        r.setVideoFrameRate(mode[2]);
        r.setVideoSize(mode[0], mode[1]);
        r.setVideoEncoder(mode[1] >= 2160 ? HEVC : MediaRecorder.VideoEncoder.H264);
        if (audio) {
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            r.setAudioEncodingBitRate(192000);
            r.setAudioSamplingRate(48000);
            r.setAudioChannels(2);
        }
        r.setInputSurface(input);
        r.setOrientationHint(orientation);
    }

    /** Uma preparação em falso dá à superfície o tamanho certo antes de a câmara a usar. */
    static void prime(Context c, Surface input, int[] mode) throws IOException {
        File f = File.createTempFile("video", ".mp4", c.getCacheDir());
        Video v = new Video(c, false);
        try {
            v.setup(input, mode, 0);
            v.r.setOutputFile(f.getPath());
            v.r.prepare();
        } finally { v.r.release(); f.delete(); }
    }

    static Video prepare(Context c, Surface input, int[] mode, int orientation, boolean audio, final Ended ended) throws IOException {
        Video v = new Video(c, audio);
        try {
            v.setup(input, mode, orientation);
            ContentValues x = new ContentValues();
            x.put(MediaStore.MediaColumns.DISPLAY_NAME, Saver.name() + ".mp4");
            x.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
            x.put("relative_path", "DCIM/Lente");
            x.put("is_pending", 1);
            x.put(MediaStore.Video.VideoColumns.DATE_TAKEN, System.currentTimeMillis());
            v.uri = c.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, x);
            if (v.uri == null) throw new IOException("sem acesso à galeria");
            v.file = c.getContentResolver().openFileDescriptor(v.uri, "rw");
            if (v.file == null) throw new IOException("ficheiro não abriu");
            v.r.setOutputFile(v.file.getFileDescriptor());
            v.r.setOnErrorListener(new MediaRecorder.OnErrorListener() {
                @Override public void onError(MediaRecorder m, int what, int extra) { ended.onError("gravador " + what + "/" + extra); }
            });
            v.r.prepare();
            return v;
        } catch (Throwable t) {
            v.discard();
            throw t instanceof IOException ? (IOException) t : new IOException(t);
        }
    }

    void start() { r.start(); started = true; }

    boolean pause(boolean on) {
        try { MediaRecorder.class.getMethod(on ? "pause" : "resume").invoke(r); return true; } catch (Throwable t) { return false; }
    }

    /** 0..1 desde a última leitura. */
    float level() {
        if (!audio || !started) return 0;
        try { return (float) Math.sqrt(r.getMaxAmplitude() / 32767.0); } catch (RuntimeException e) { return 0; }
    }

    /** Devolve o vídeo, ou null se não chegou a haver imagem. */
    Uri stop() {
        try { r.stop(); } catch (RuntimeException e) { discard(); return null; }
        r.release();
        close();
        ContentValues v = new ContentValues();
        v.put("is_pending", 0);
        c.getContentResolver().update(uri, v, null, null);
        return uri;
    }

    void discard() {
        r.release();
        close();
        if (uri != null) { ContentResolver cr = c.getContentResolver(); cr.delete(uri, null, null); uri = null; }
    }

    private void close() { if (file != null) { try { file.close(); } catch (IOException e) { /* já fechado */ } file = null; } }

    static Bitmap thumb(Context c, Uri u) { return thumb(c, u, 320); }

    static Bitmap thumb(Context c, Uri u, int side) {
        MediaMetadataRetriever m = new MediaMetadataRetriever();
        try {
            m.setDataSource(c, u);
            Bitmap b = m.getFrameAtTime();
            if (b == null) return null;
            float k = side / (float) Math.min(b.getWidth(), b.getHeight());
            return Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * k), Math.round(b.getHeight() * k), true);
        } catch (RuntimeException e) { return null; } finally { try { m.release(); } catch (Exception e) { /* nada a fazer */ } }
    }
}
