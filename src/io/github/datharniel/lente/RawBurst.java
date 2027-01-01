package io.github.datharniel.lente;

import android.content.Context;
import android.graphics.Rect;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.params.BlackLevelPattern;
import android.hardware.camera2.params.ColorSpaceTransform;
import android.hardware.camera2.params.LensShadingMap;
import android.hardware.camera2.params.RggbChannelVector;
import android.media.Image;
import android.util.Pair;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.List;

/** Fotos RAW de uma sequência. Vão para um ficheiro temporário mapeado, porque na memória da app não cabiam. */
final class RawBurst {
    final int w, h;
    private final RandomAccessFile file;
    private final FileChannel channel;
    private int count;
    private final File path;
    /** Último problema ao receber fotos, para o diagnóstico. */
    String error;
    private boolean closed;
    private List<ShortBuffer> frames;
    /** Metadados da primeira foto e da câmara que a tirou. */
    CaptureResult result;
    /** Os da câmara lógica, para o que a física não disser. */
    CaptureResult logical;
    CameraCharacteristics chars;
    byte[] jpeg;
    float zoom = 1, crop = 1;
    int orientation;
    String name;
    RawFusion.Meta meta;
    /** Cam.RAW_MERGE, RAW_STACK ou RAW_STARS. */
    int kind = Cam.RAW_MERGE;
    /** Posição de foco das fotos que estão a chegar, e a de cada uma que já chegou. */
    volatile int step;
    final List<Integer> steps = new ArrayList<Integer>();
    /** Estrelas: fotos somadas em cada uma, duração de cada foto (s), focal em píxeis e o meio de cada exposição (s). */
    volatile int group = 1;
    volatile double exposure;
    float focal;
    final List<Double> times = new ArrayList<Double>();
    private short[] sum;
    private int summed;
    private long first;

    RawBurst(Context c, int w, int h) throws IOException {
        this.w = w; this.h = h;
        File f = File.createTempFile("raw", ".bin", c.getCacheDir());
        path = f;
        file = new RandomAccessFile(f, "rw");
        channel = file.getChannel();
    }

    static boolean room(Context c, int w, int h, int frames) { return c.getCacheDir().getUsableSpace() > 2L * w * h * frames + 400000000L; }

    /** A próxima foto a chegar serve só para medir a luz. */
    volatile boolean probing;

    /** Mede a luz de uma foto sem a guardar: {zona mais clara, fração rebentada}, ou null. */
    float[] meter(Image i) {
        try {
            Integer white = chars.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL);
            BlackLevelPattern p = chars.get(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN);
            Image.Plane a = i.getPlanes()[0];
            return RawFusion.meter(a.getBuffer().order(ByteOrder.nativeOrder()).asShortBuffer(), a.getRowStride() / 2, i.getWidth(), i.getHeight(), p == null ? 0 : p.getOffsetForIndex(0, 0), white, Math.max(1, zoom));
        } catch (RuntimeException e) { error = "medir: " + e; return null; }
    }

    /** Corre na thread da câmara; tem de ser rápido para não faltarem buffers. */
    synchronized boolean add(Image i) {
        if (closed) return false;
        if (i.getWidth() != w || i.getHeight() != h) { error = "tamanho " + i.getWidth() + "x" + i.getHeight(); return false; }
        try {
            Image.Plane p = i.getPlanes()[0];
            ByteBuffer b = p.getBuffer();
            int stride = p.getRowStride();
            long at = 2L * w * h * count;
            if (group > 1) {
                if (sum == null) sum = new short[w * h];
                if (summed == 0) first = i.getTimestamp();
                RawFusion.sum(b.order(ByteOrder.nativeOrder()).asShortBuffer(), stride / 2, w, h, sum, summed == 0);
                if (++summed < group) return true;
                summed = 0;
                ByteBuffer o = ByteBuffer.allocate(1 << 20).order(ByteOrder.nativeOrder());
                for (int n = 0; n < sum.length; ) {
                    int m = Math.min(1 << 19, sum.length - n);
                    o.clear();
                    o.asShortBuffer().put(sum, n, m);
                    o.limit(2 * m);
                    while (o.hasRemaining()) at += channel.write(o, at);
                    n += m;
                }
                times.add((first + i.getTimestamp()) / 2e9 + exposure / 2);
                steps.add(step);
                count++;
                return true;
            }
            if (stride == 2 * w) {
                b.limit(b.position() + 2 * w * h);
                while (b.hasRemaining()) at += channel.write(b, at);
            } else for (int y = 0; y < h; y++) {
                b.limit(Math.min(b.capacity(), y * stride + 2 * w)); b.position(y * stride);
                while (b.hasRemaining()) at += channel.write(b, at);
            }
            times.add(i.getTimestamp() / 1e9 + exposure / 2);
            steps.add(step);
            count++;
            return true;
        } catch (Exception e) { error = "receber: " + e; return false; }
    }

    synchronized int count() { return count; }

    synchronized List<ShortBuffer> frames() throws IOException {
        if (frames == null) {
            long size = 2L * w * h;
            List<ShortBuffer> all = new ArrayList<ShortBuffer>();
            try {
                for (int i = 0; i < count; i++) all.add(channel.map(FileChannel.MapMode.READ_ONLY, i * size, size).order(ByteOrder.nativeOrder()).asShortBuffer());
            } catch (Throwable e) {
                // Sem mapa, lêem-se menos fotos para a memória.
                error = "mapa: " + e;
                all.clear();
                for (int i = 0; i < Math.min(5, count); i++) all.add(read(i * size));
            }
            frames = all;
            close();
        }
        return frames;
    }

    private ShortBuffer read(long at) throws IOException {
        short[] o = new short[w * h];
        ByteBuffer b = ByteBuffer.allocate(1 << 20).order(ByteOrder.nativeOrder());
        for (int n = 0; n < o.length; ) {
            b.clear();
            b.limit(Math.min(b.capacity(), 2 * (o.length - n)));
            while (b.hasRemaining()) { int k = channel.read(b, at + 2L * n + b.position()); if (k < 0) throw new IOException("ficheiro curto"); }
            b.flip();
            int m = b.remaining() / 2;
            b.asShortBuffer().get(o, n, m);
            n += m;
        }
        return ShortBuffer.wrap(o);
    }

    synchronized void close() { closed = true; path.delete(); try { file.close(); } catch (IOException e) { /* nada a fazer */ } }

    /** Traduz os metadados da Camera2 para o motor. */
    RawFusion.Meta describe(StringBuilder log) throws IOException {
        RawFusion.Meta m = new RawFusion.Meta();
        m.w = w; m.h = h;
        Integer cfa = chars.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT);
        if (cfa == null || cfa > 3) throw new IOException("mosaico desconhecido: " + cfa);
        m.cfa = cfa;
        Integer white = Api.get(result, Api.DYNAMIC_WHITE);
        if (white == null) white = chars.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL);
        if (white == null) throw new IOException("sem nível de branco");
        m.white = white;
        float[] black = Api.get(result, Api.DYNAMIC_BLACK);
        BlackLevelPattern pattern = chars.get(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN);
        for (int i = 0; i < 4; i++) m.black[i] = black != null && black.length == 4 ? black[i] : pattern != null ? pattern.getOffsetForIndex(i & 1, i >> 1) : 0;
        Pair<Double, Double>[] noise = result.get(CaptureResult.SENSOR_NOISE_PROFILE);
        if (noise != null && noise.length > 0) {
            double s = 0, o = 0;
            for (Pair<Double, Double> p : noise) { s += p.first / noise.length; o += p.second / noise.length; }
            if (s > 0) { m.s = (float) Math.max(1e-6, s); m.o = (float) Math.max(1e-8, o); }
        } else log.append("raw: sem perfil de ruído\n");
        RggbChannelVector g = result.get(CaptureResult.COLOR_CORRECTION_GAINS);
        ColorSpaceTransform t = result.get(CaptureResult.COLOR_CORRECTION_TRANSFORM);
        if (g == null && logical != null) g = logical.get(CaptureResult.COLOR_CORRECTION_GAINS);
        if (t == null && logical != null) t = logical.get(CaptureResult.COLOR_CORRECTION_TRANSFORM);
        if (g == null || t == null) throw new IOException("sem cor");
        float green = (g.getGreenEven() + g.getGreenOdd()) / 2;
        m.wb = new float[]{g.getRed() / green, 1, g.getBlue() / green};
        for (int r = 0; r < 3; r++) for (int c = 0; c < 3; c++) m.ccm[3 * r + c] = t.getElement(c, r).floatValue();
        for (int r = 0; r < 3; r++) {
            float sum = m.ccm[3 * r] + m.ccm[3 * r + 1] + m.ccm[3 * r + 2];
            if (!(sum > 0.5f && sum < 1.5f)) throw new IOException("matriz de cor estranha");
        }
        Boolean applied = chars.get(CameraCharacteristics.SENSOR_INFO_LENS_SHADING_APPLIED);
        LensShadingMap map = result.get(CaptureResult.STATISTICS_LENS_SHADING_CORRECTION_MAP);
        if (map != null && !Boolean.TRUE.equals(applied) && map.getColumnCount() > 1 && map.getRowCount() > 1) {
            m.shadingW = map.getColumnCount(); m.shadingH = map.getRowCount();
            m.shading = new float[map.getGainFactorCount()];
            map.copyGainFactors(m.shading, 0);
        }
        // A distorção só se aplica se as coordenadas da calibração forem as deste RAW.
        float[] k = Api.get(result, Api.DISTORTION), in = result.get(CaptureResult.LENS_INTRINSIC_CALIBRATION);
        if (k == null) k = Api.get(chars, Api.DISTORTION_FIXED);
        if (in == null) in = chars.get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION);
        Rect pre = chars.get(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE);
        if (k != null && k.length >= 5 && in != null && in.length >= 4 && in[0] > w / 4f && in[1] > w / 4f && pre != null && Math.abs(pre.width() - w) < 32
                && Math.abs(k[0]) + Math.abs(k[1]) + Math.abs(k[2]) > 1e-5 && Math.abs(k[0]) < 1) { m.distortion = k; m.intrinsic = in; }
        m.zoom = Math.max(1, zoom);
        Rect full = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE), used = Api.get(result, Api.RAW_CROP);
        m.focal = focal;
        if (used != null && full != null && used.width() > 0 && used.width() < full.width() * 0.97f) { m.zoom = Math.max(1, m.zoom * used.width() / full.width()); m.focal *= full.width() / (float) used.width(); }
        m.summed(group);
        log.append("raw: ").append(w).append('x').append(h).append(" n=").append(count).append(" cfa=").append(m.cfa).append(" branco=").append(m.white).append(" preto=").append(m.black[0])
                .append(" s=").append(m.s).append(" o=").append(m.o).append(" wb=").append(m.wb[0]).append('/').append(m.wb[2]).append(" zoom=").append(m.zoom)
                .append(" vinheta=").append(m.shading != null).append(" distorção=").append(m.distortion != null)
                .append(" iso=").append(result.get(CaptureResult.SENSOR_SENSITIVITY)).append(" t=").append(result.get(CaptureResult.SENSOR_EXPOSURE_TIME)).append('\n');
        return meta = m;
    }
}
