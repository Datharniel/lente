package io.github.datharniel.lente;
import android.graphics.*; import android.hardware.camera2.*; import android.hardware.camera2.params.*; import android.media.*; import android.os.*; import android.util.*; import android.view.Surface;
import java.nio.*; import java.util.*;

/**
 * Uma câmara de faz de conta com feitio de Pixel: demora o tempo que as exposições pedem, a lente leva tempo a focar, as
 * imagens chegam depois dos resultados, e pode falhar, perder fotos ou deixar de responder. As fotos RAW são de uma
 * cena verdadeira, com grão e tremor.
 */
final class Sim implements CameraManager.Phone {
    static final int W = 640, H = 480;
    /** Luz da cena: o que o automático escolhe. */
    long autoTime = 10000000L; int autoIso = 100;
    long timeMax = 16000000000L;
    double failRate, dropRate; boolean dead; int refuse, loseJpeg;   // sessões a recusar, fotos normais a perder
    Random r = new Random(1);
    final List<String> log = new ArrayList<String>();
    /** Pedidos servidos: {tipo, tempo, iso, foco}. */
    final List<Object[]> shots = new ArrayList<Object[]>();
    Session session; int opened, closed, overruns; List<ImageReader> readers = new ArrayList<ImageReader>(); boolean ten, fastOk = true;
    float lens = .1f, target = .1f; long movedAt;
    final Map<String, Chars> chars = new LinkedHashMap<String, Chars>();
    RawFusion.Meta meta; byte[] jpeg; static boolean keys;

    static final class Chars extends CameraCharacteristics {
        final Map<Object, Object> m = new IdentityHashMap<Object, Object>(); Set<String> ids = new LinkedHashSet<String>();
        @SuppressWarnings("unchecked") @Override public <T> T get(Key<T> k) { if (k == null) throw new NullPointerException("chave"); return (T) m.get(k); }
        @Override public Set<String> getPhysicalCameraIds() { return ids; }
    }
    static final class Result extends TotalCaptureResult {
        final Map<Object, Object> m = new IdentityHashMap<Object, Object>();
        @SuppressWarnings("unchecked") @Override public <T> T get(Key<T> k) { if (k == null) throw new NullPointerException("chave"); return (T) m.get(k); }
        @Override public Map<String, CaptureResult> getPhysicalCameraResults() { Map<String, CaptureResult> o = new HashMap<String, CaptureResult>(); o.put("3", this); return o; }
    }
    static final class Request extends CaptureRequest {
        final Map<Object, Object> m = new IdentityHashMap<Object, Object>(); final Set<Surface> to = new LinkedHashSet<Surface>();
        @SuppressWarnings("unchecked") @Override public <T> T get(Key<T> k) { return (T) m.get(k); }
        int i(Key<Integer> k, int d) { Integer v = get(k); return v == null ? d : v; }
    }
    static final class Builder extends CaptureRequest.Builder {
        final Map<Object, Object> m = new IdentityHashMap<Object, Object>(); final Set<Surface> to = new LinkedHashSet<Surface>();
        @Override public void addTarget(Surface s) { to.add(s); } @Override public void removeTarget(Surface s) { to.remove(s); }
        @Override public <T> void set(CaptureRequest.Key<T> k, T v) { if (k == null) throw new NullPointerException("chave"); m.put(k, v); }
        @SuppressWarnings("unchecked") @Override public <T> T get(CaptureRequest.Key<T> k) { return (T) m.get(k); }
        @Override public CaptureRequest build() { Request q = new Request(); q.m.putAll(m); q.to.addAll(to); if (q.to.isEmpty()) throw new IllegalArgumentException("pedido sem destino"); return q; }
    }

    /** As chaves do android.jar vêm vazias. */
    static void keys() throws Exception {
        if (keys) return;
        keys = true;
        for (Class<?> c : new Class<?>[]{CameraCharacteristics.class, CaptureRequest.class, CaptureResult.class}) for (java.lang.reflect.Field f : c.getFields()) if (f.getType().getSimpleName().equals("Key") && f.getDeclaringClass() == c) { final String n = f.getName(); f.set(null, c == CameraCharacteristics.class ? new CameraCharacteristics.Key<Object>() { @Override public String toString() { return n; } } : c == CaptureRequest.class ? new CaptureRequest.Key<Object>() { @Override public String toString() { return n; } } : new CaptureResult.Key<Object>() { @Override public String toString() { return n; } }); }
    }

    @SuppressWarnings("unchecked") private static <T> CameraCharacteristics.Key<T> extra(String n) throws Exception { return (CameraCharacteristics.Key<T>) CameraCharacteristics.class.getField(n).get(null); }

    Sim() throws Exception {
        keys();
        if (RawFusionTest.S == null) RawFusionTest.world();
        meta = RawFusionTest.meta(W, H, 0, 200);
        for (String id : new String[]{"0", "1", "2", "3"}) {
            Chars c = new Chars(); chars.put(id, c); boolean front = id.equals("1"), wide = id.equals("3"); Map<Object, Object> m = c.m;
            m.put(CameraCharacteristics.LENS_FACING, front ? 0 : 1); m.put(CameraCharacteristics.SENSOR_ORIENTATION, front ? 270 : 90); m.put(CameraCharacteristics.FLASH_INFO_AVAILABLE, !front);
            m.put(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS, new float[]{front ? 2.74f : wide ? 2.23f : 6.81f}); m.put(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE, front ? new SizeF(3.7f, 2.8f) : wide ? new SizeF(6.5f, 4.9f) : new SizeF(8.2f, 6.1f));
            m.put(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE, front ? 0f : wide ? 25f : 5f); m.put(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION, 2); m.put(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES, new float[]{1.9f});
            m.put(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE, new Range<Integer>(50, 6400)); m.put(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE, new Range<Long>(20000L, timeMax));
            m.put(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE, new Range<Integer>(-24, 24)); m.put(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP, new Rational(1, 6)); m.put(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES, new int[]{0, 1, 3, 9, 18});
            m.put(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES, new Range[]{new Range<Integer>(15, 30), new Range<Integer>(30, 30), new Range<Integer>(24, 24), new Range<Integer>(60, 60)});
            m.put(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE, new Rect(0, 0, W, H)); m.put(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE, new Rect(0, 0, W, H)); m.put(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE, new Size(W, H));
            m.put(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT, 0); m.put(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL, 1023); m.put(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE, 1);
            m.put(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN, new BlackLevelPattern() { @Override public int getOffsetForIndex(int a, int b) { return 64; } });
            m.put(extra("CONTROL_ZOOM_RATIO_RANGE"), new Range<Float>(front ? 1f : .5f, 20f)); m.put(extra("REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES"), new Profiles());
            m.put(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP, new StreamConfigurationMap() {
                @Override public Size[] getOutputSizes(int f) { return new Size[]{new Size(W, 360), new Size(W, H), new Size(320, 240)}; }
                @Override public <T> Size[] getOutputSizes(Class<T> k) { return new Size[]{new Size(3840, 2160), new Size(1920, 1440), new Size(1920, 1080)}; }
                @Override public <T> long getOutputMinFrameDuration(Class<T> k, Size s) { return 16666666L; }
                @Override public Size[] getHighSpeedVideoSizes() { return new Size[]{new Size(1280, 720), new Size(1920, 1080)}; }
                @SuppressWarnings("unchecked") @Override public Range<Integer>[] getHighSpeedVideoFpsRangesFor(Size s) { return new Range[]{new Range<Integer>(30, 120), new Range<Integer>(120, 120), new Range<Integer>(240, 240)}; }
            });
            if (id.equals("0")) c.ids.addAll(Arrays.asList("2", "3"));
        }
    }
    public static final class Profiles { public Set<Long> getProfileCaptureRequestConstraints(long p) { return new HashSet<Long>(Arrays.asList(1L, 2L)); } }

    void limit(long t) { timeMax = t; for (Chars c : chars.values()) c.m.put(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE, new Range<Long>(20000L, t)); }

    // ---- o telemóvel ----
    @Override public String[] ids() { return new String[]{"0", "1"}; }
    @Override public CameraCharacteristics chars(String id) { return chars.get(id); }
    @Override public void open(final String id, final CameraDevice.StateCallback c, final Handler h) { final Device d = new Device(id); h.postDelayed(new Runnable() { public void run() { opened++; c.onOpened(d); } }, 120); }

    final class Device extends CameraDevice {
        final String id; boolean shut; Device(String id) { this.id = id; }
        @Override public String getId() { return id; } @Override public void close() { if (!shut) { shut = true; Sim.this.closed++; } if (session != null) session.end(); }
        @Override public CaptureRequest.Builder createCaptureRequest(int t) { if (shut) throw new IllegalStateException("câmara fechada"); return new Builder(); }
        @Override public void createCaptureSessionByOutputConfigurations(List l, CameraCaptureSession.StateCallback c, Handler h) { boolean hdr = false; List<Surface> s = new ArrayList<Surface>(); for (Object o : l) { OutputConfiguration k = (OutputConfiguration) o; s.add(k.s); hdr |= k.range == 2; if (k.id != null && !chars.containsKey(k.id)) throw new IllegalArgumentException(); } make(s, c, h, false, hdr); }
        @Override public void createConstrainedHighSpeedCaptureSession(List<Surface> l, CameraCaptureSession.StateCallback c, Handler h) { for (Surface s : l) if (s.to instanceof SurfaceTexture && (((SurfaceTexture) s.to).w != 1920 || ((SurfaceTexture) s.to).h != 1080)) throw new IllegalArgumentException("o visor tem de ter o tamanho da gravação"); if (!fastOk) { fail(c, h, l); return; } make(l, c, h, true, false); }
        private void fail(final CameraCaptureSession.StateCallback c, Handler h, List<Surface> l) { final Session s = new Session(this, l, h, false); h.postDelayed(new Runnable() { public void run() { c.onConfigureFailed(s); } }, 60); }
        private void make(List<Surface> l, final CameraCaptureSession.StateCallback c, Handler h, boolean fast, boolean hdr) { if (session != null) session.end(); for (Surface s : l) if (s.gone) throw new IllegalArgumentException("superfície largada"); if (refuse > 0) { refuse--; fail(c, h, l); return; } ten = hdr; final Session s = new Session(this, l, h, fast); session = s; for (Surface x : l) if (x.to instanceof ImageReader) readers.add((ImageReader) x.to); h.postDelayed(new Runnable() { public void run() { c.onConfigured(s); } }, 80); }
    }

    final class Session extends CameraConstrainedHighSpeedCaptureSession {
        final Device d; final List<Surface> outs; final Handler h; final boolean fast; boolean over, running;
        final Deque<Object[]> todo = new ArrayDeque<Object[]>(); Request repeat; CaptureCallback on; int epoch;
        Session(Device d, List<Surface> o, Handler h, boolean fast) { this.d = d; outs = o; this.h = h; this.fast = fast; }
        void end() { over = true; }
        private void check(CaptureRequest q) { if (over) throw new IllegalStateException("sessão fechada"); for (Surface s : ((Request) q).to) if (!outs.contains(s)) throw new IllegalArgumentException("destino fora da sessão"); }
        @Override public CameraDevice getDevice() { return d; } @Override public void close() { end(); }
        @Override public List<CaptureRequest> createHighSpeedRequestList(CaptureRequest q) { if (!fast) throw new IllegalStateException(); @SuppressWarnings("unchecked") Range<Integer> f = (Range<Integer>) ((Request) q).m.get(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE); if (f == null || f.getUpper() < 120 || ((Request) q).to.size() > 1 && !f.getLower().equals(f.getUpper())) throw new IllegalArgumentException("fps " + f); return new ArrayList<CaptureRequest>(Collections.nCopies(f.getUpper() / 30, q)); }
        @Override public int setRepeatingBurst(List<CaptureRequest> l, CaptureCallback c, Handler h) { if (!fast) throw new IllegalStateException(); return again(l.get(0), c); }
        @Override public int setRepeatingRequest(CaptureRequest q, CaptureCallback c, Handler h) { if (fast) throw new UnsupportedOperationException("sessão rápida"); return again(q, c); }
        private int again(CaptureRequest q, CaptureCallback c) { check(q); repeat = (Request) q; on = c; kick(); return 0; }
        @Override public int capture(CaptureRequest q, CaptureCallback c, Handler h) { if (fast) throw new UnsupportedOperationException("sessão rápida"); check(q); todo.add(new Object[]{q, c}); kick(); return 0; }
        @Override public int captureBurst(List<CaptureRequest> l, CaptureCallback c, Handler h) { for (CaptureRequest q : l) capture(q, c, h); return 0; }
        @Override public void stopRepeating() { repeat = null; }
        @Override public void abortCaptures() { repeat = null; epoch++; for (final Object[] o : todo) h.post(new Runnable() { public void run() { failed(o); } }); todo.clear(); running = false; }
        private void failed(Object[] o) { if (o[1] != null) ((CaptureCallback) o[1]).onCaptureFailed(this, (Request) o[0], new CaptureFailure()); }
        void kick() { if (running || over || dead) return; final Object[] o = !todo.isEmpty() ? todo.poll() : repeat != null ? new Object[]{repeat, on} : null; if (o == null) return; running = true; final Request q = (Request) o[0]; final int e = epoch; final boolean still = o[0] != repeat;
            boolean manual = q.i(CaptureRequest.CONTROL_AE_MODE, 1) == 0; final long t = manual ? (Long) q.m.get(CaptureRequest.SENSOR_EXPOSURE_TIME) : autoTime; final int iso = manual ? (Integer) q.m.get(CaptureRequest.SENSOR_SENSITIVITY) : autoIso;
            if (t > timeMax || t < 20000 || iso < 50 || iso > 6400) throw new IllegalArgumentException("exposição " + t + " " + iso);
            if (q.i(CaptureRequest.CONTROL_AF_MODE, 1) == 0 && q.m.get(CaptureRequest.LENS_FOCUS_DISTANCE) != null) { float f = (Float) q.m.get(CaptureRequest.LENS_FOCUS_DISTANCE); if (Math.abs(f - target) > 1e-4) { target = f; movedAt = Time.now(); } }
            final long start = Time.now(); Time.at(start + Math.max(t, fast ? 8333333L : 33333333L), new Runnable() { public void run() { if (e != epoch) { h.post(new Runnable() { public void run() { if (still) failed(o); } }); return; } running = false; if (over) return; done(q, (CaptureCallback) o[1], start, t, iso, still, o); kick(); } }, this); }
        private void done(final Request q, final CaptureCallback c, final long start, final long t, final int iso, boolean still, final Object[] o) {
            boolean moving = Time.now() - movedAt < 90000000L; if (!moving) lens = target;
            if (still && r.nextDouble() < failRate) { failed(o); return; }
            final Result z = new Result(); Map<Object, Object> m = z.m; m.put(CaptureResult.LENS_FOCUS_DISTANCE, moving ? (lens + target) / 2 : lens); m.put(CaptureResult.LENS_STATE, moving ? 1 : 0); m.put(CaptureResult.SENSOR_EXPOSURE_TIME, t); m.put(CaptureResult.SENSOR_SENSITIVITY, iso); m.put(CaptureResult.CONTROL_AE_STATE, 2); m.put(CaptureResult.CONTROL_AF_STATE, 4);
            m.put(CaptureResult.SENSOR_NOISE_PROFILE, new Pair[]{new Pair<Double, Double>((double) meta.s * iso / 200, (double) meta.o * iso / 200)}); m.put(CaptureResult.COLOR_CORRECTION_GAINS, new RggbChannelVector(0, 0, 0, 0) { @Override public float getRed() { return meta.wb[0]; } @Override public float getBlue() { return meta.wb[2]; } @Override public float getGreenEven() { return 1; } @Override public float getGreenOdd() { return 1; } });
            m.put(CaptureResult.COLOR_CORRECTION_TRANSFORM, new ColorSpaceTransform(new int[18]) { @Override public Rational getElement(int col, int row) { return new Rational(Math.round(meta.ccm[3 * row + col] * 10000), 10000); } });
            m.put(CaptureResult.STATISTICS_LENS_SHADING_CORRECTION_MAP, new LensShadingMap() { @Override public int getColumnCount() { return 17; } @Override public int getRowCount() { return 13; } @Override public int getGainFactorCount() { return 17 * 13 * 4; } @Override public void copyGainFactors(float[] a, int b) { System.arraycopy(meta.shading, 0, a, b, a.length); } });
            if (q.m.get(CaptureRequest.JPEG_GPS_LOCATION) != null) m.put(CaptureResult.JPEG_GPS_LOCATION, q.m.get(CaptureRequest.JPEG_GPS_LOCATION));
            if (c != null) c.onCaptureCompleted(this, q, z);
            for (final Surface s : q.to) if (s.to instanceof ImageReader) { final ImageReader w = (ImageReader) s.to; if (r.nextDouble() < dropRate || w.format == ImageFormat.JPEG && loseJpeg > 0 && loseJpeg-- > 0) { log.add("imagem perdida"); continue; }
                shots.add(new Object[]{w.format, t, iso, lens, start}); final double light = t * (double) iso / (autoTime * (double) autoIso); final long seed = r.nextLong(); final double[] mv = {r.nextGaussian() * 2, r.nextGaussian() * 2, r.nextGaussian() * .001};
                Time.at(Time.now() + (w.format == ImageFormat.JPEG ? 110000000L : 25000000L), new Runnable() { public void run() { try { w.give(w.format == ImageFormat.JPEG ? picture(w, photo(q), start) : raw(w, light, mv, seed, start, iso)); } catch (Exception e) { throw new RuntimeException(e); } } }, w); }
        }
    }

    // ---- imagens ----
    private final Map<String, byte[]> made = new HashMap<String, byte[]>();
    /** A foto normal: a mesma cena sem grão, com os dados da câmara. */
    private byte[] photo(Request q) throws Exception {
        Integer o = (Integer) q.m.get(CaptureRequest.JPEG_ORIENTATION); int deg = o == null ? 0 : o; boolean place = q.m.get(CaptureRequest.JPEG_GPS_LOCATION) != null;
        if (jpeg == null) { RawFusion.Meta m = RawFusionTest.meta(W, H, 0, 50); RawFusion.Progress n = new RawFusion.Progress() { public void at(float p) {} }; RawFusion.Linear l = RawFusion.merge(Arrays.asList(RawFusionTest.shoot(m, new double[3], .5, 1, -999)), m, n); Bitmap b = Bitmap.createBitmap(l.w, l.h, null); Develop.Look k = new Develop.Look(); Develop.run(l, m, k, new BitmapImg(b), n); Bitmap f = Bitmap.createScaledBitmap(b, W, H, true); java.io.ByteArrayOutputStream z = new java.io.ByteArrayOutputStream(); f.compress(Bitmap.CompressFormat.JPEG, 95, z); b.recycle(); f.recycle(); jpeg = z.toByteArray(); }
        String key = deg + "/" + place; if (!made.containsKey(key)) { Map<String, String> x = new TreeMap<String, String>(); x.put("Orientation", String.valueOf(deg == 90 ? 6 : deg == 180 ? 3 : deg == 270 ? 8 : 1)); x.put("Model", "Pixel"); x.put("Make", "Google"); x.put("DateTime", "2027:01:01 12:00:00"); x.put("MakerNote", "segredo"); if (place) x.put("GPSLatitude", "41/1,11/1,0/1"); made.put(key, ExifInterface.put(jpeg, x)); }
        return made.get(key);
    }
    private static ByteBuffer direct(byte[] d) { ByteBuffer b = ByteBuffer.allocateDirect(d.length); b.put(d); b.flip(); return b; }
    private android.media.Image picture(ImageReader w, byte[] d, long t) { return new Img(w, direct(d), 0, t); }
    private android.media.Image raw(ImageReader w, double light, double[] mv, long seed, long t, int iso) { RawFusion.Meta m = RawFusionTest.meta(W, H, 0, iso); ShortBuffer s = RawFusionTest.shoot(m, mv, .5 * light, seed, -999); int stride = 2 * W + (seed % 2 == 0 ? 0 : 64); ByteBuffer b = ByteBuffer.allocateDirect(stride * H).order(ByteOrder.nativeOrder()); short[] row = new short[W]; for (int y = 0; y < H; y++) { s.position(y * W); s.get(row); b.position(y * stride); b.asShortBuffer().put(row); } b.clear(); return new Img(w, b, stride, t); }

    static final class Img extends android.media.Image { final ImageReader r; final ByteBuffer b; final int stride; final long t; boolean shut; Img(ImageReader r, ByteBuffer b, int s, long t) { this.r = r; this.b = b; stride = s; this.t = t; }
        private void live() { if (shut) throw new IllegalStateException("imagem fechada"); }
        @Override public int getWidth() { return r.w; } @Override public int getHeight() { return r.h; } @Override public long getTimestamp() { live(); return t; } @Override public void close() { if (!shut) { shut = true; r.out--; } }
        @Override public Plane[] getPlanes() { live(); if (r.closed) throw new IllegalStateException("leitor fechado"); return new Plane[]{new Plane() { @Override public int getRowStride() { return stride; } @Override public ByteBuffer getBuffer() { live(); return b.duplicate().order(ByteOrder.BIG_ENDIAN); } }}; } }
}
