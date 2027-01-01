package io.github.datharniel.lente;

import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.*;
import android.hardware.camera2.params.MeteringRectangle;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Range;
import android.util.Rational;
import android.util.Size;
import android.util.SizeF;
import android.view.Surface;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Camera2. A principal usa a câmara lógica com o zoom do sistema; as outras lentes são
 * pedidas pelo ID físico, para o telemóvel não trocar de lente sozinho.
 * Todos os métodos públicos correm na thread principal.
 */
final class Cam {
    interface Listener {
        void onReady();
        void onLive();
        void onFocusDone(boolean ok);
        void onJpeg(byte[] data, float crop, String name);
        void onVideoEnd(android.net.Uri video);
        void onRaw(Image raw, CameraCharacteristics ch, CaptureResult result, int exifOrientation, String name);
        void onCaptureEnd();
        /** Foto i de uma sequência acabada de chegar. */
        void onFrame(int type, int i, int total, byte[] data, float crop, String name);
        /** Exposição escolhida para uma sequência RAW: {tempo, ISO, fotos}. */
        void onPlanned(long[] plan, boolean steady);
        void onRawBurst(RawBurst burst);
        /** Uma foto da panorâmica e o meio da exposição, no relógio dos sensores. */
        void onPano(byte[] data, long time);
        /** Número de caras à vista, nas selfies às cegas. */
        void onFaces(int n);
        void onSequence(int type, List<byte[]> frames, float crop, String name);
        void onError(String message);
    }

    private final Context context;
    private final Settings s;
    private final Listener out;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CameraManager manager;
    private HandlerThread thread;
    private Handler bg;

    private String logicalId;
    private CameraCharacteristics logical;
    private CameraDevice device;
    private boolean opening;
    private CameraCaptureSession session;
    private CaptureRequest.Builder preview;
    private ImageReader jpegReader, rawReader;
    private Surface surface;
    private SurfaceTexture texture;
    private Lens lens;
    private boolean usingPhysical, usingRaw;
    private int generation, openGeneration;
    int deviceRotation;

    private boolean focusing;
    private MeteringRectangle[] regions;
    private int frame;

    private boolean capturing;
    /** Há uma foto normal a caminho; grava-se mesmo que a app vá para segundo plano. */
    private boolean single;
    private String shotName;
    private float shotCrop;
    private int shotOrientation;
    private boolean jpegDone, resultDone;
    private Image rawImage;
    private boolean shotRaw;
    /** Para onde vão as fotos RAW enquanto dura uma sequência; lido na thread da câmara. */
    private volatile RawBurst rawSink;
    private CaptureResult rawResult;

    final StringBuilder log = new StringBuilder();

    Cam(Context c, Settings s, Listener l) {
        context = c; this.s = s; out = l;
        manager = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
    }

    // ---- descobrir lentes ----

    List<Lens> discover() throws CameraAccessException {
        List<Lens> all = new ArrayList<Lens>();
        String back = null, front = null;
        for (String id : manager.getCameraIdList()) {
            Integer facing = manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
            if (facing == null) continue;
            if (back == null && facing == CameraCharacteristics.LENS_FACING_BACK) back = id;
            if (front == null && facing == CameraCharacteristics.LENS_FACING_FRONT) front = id;
        }
        if (back != null) all.addAll(discoverBack(back));
        if (front != null) try {
            CameraCharacteristics c = manager.getCameraCharacteristics(front);
            Lens l = read(c, null);
            l.cameraId = front; l.front = true; l.flash = false;
            Range<Float> z = Api.ZOOM_RANGE == null ? null : c.get(Api.ZOOM_RANGE);
            // O valor mostrado compara-se com a principal de trás, como nas outras lentes: quase sempre dá ,8.
            for (Lens o : all) if (o.isMain()) {
                float k = (o.sensorWidthMm / o.focalMm) / (l.sensorWidthMm / l.focalMm);
                if (k > 0.5f && k < 0.95f) l.unit = Math.round(k * 10) / 10f;
            }
            l.ratio = l.unit;
            l.zoomMin = l.unit * (z == null ? 1 : Math.min(1, z.getLower()));
            l.zoomMax = l.unit * (z == null ? 1 : Math.min(5, z.getUpper()));
            note("frente: f=" + l.focalMm + " sensor=" + l.sensorWidthMm + " unidade=" + l.unit + " zoom=" + z + " físicas=" + Api.physicalIds(c));
            videoModes(c, l);
            l.forVideo(l.zoomMin, l.zoomMax);
            all.add(l);
        } catch (Exception e) { note("frente: " + e); }
        return all;
    }

    private List<Lens> discoverBack(String cameraId) throws CameraAccessException {
        List<Lens> all = new ArrayList<Lens>();
        CameraCharacteristics logical = manager.getCameraCharacteristics(cameraId);
        boolean flash = Boolean.TRUE.equals(logical.get(CameraCharacteristics.FLASH_INFO_AVAILABLE));
        Lens m = read(logical, null);
        m.ratio = 1; m.zoomMin = 1;
        Range<Float> z = Api.ZOOM_RANGE == null ? null : logical.get(Api.ZOOM_RANGE);
        m.zoomMax = z == null ? 1 : Math.min(8, z.getUpper());
        all.add(m);
        float base = m.sensorWidthMm / m.focalMm;
        for (String id : Api.physicalIds(logical)) {
            try {
                CameraCharacteristics c = manager.getCameraCharacteristics(id);
                Lens l = read(c, id);
                l.ratio = base / (l.sensorWidthMm / l.focalMm);
                note("física " + id + " razão " + l.ratio + " foco mín " + l.minFocus + " dpt");
                // Perto de 1× e 2× são recortes do sensor principal, que o zoom do sistema já cobre.
                if (l.ratio > 0.8f && l.ratio <= 2.6f) continue;
                float real = l.ratio;
                l.ratio = l.ratio < 1 ? Math.round(l.ratio * 10) / 10f : Math.round(l.ratio);
                // Recorte 2× do sensor da teleobjetiva (8 Pro): 10, e não 9.
                for (Lens o : all) if (o != m && Math.abs(o.focalMm / l.focalMm - 1) < 0.02f && Math.abs(real / (base / (o.sensorWidthMm / o.focalMm)) - 2) < 0.1f) l.ratio = 2 * o.ratio;
                boolean dup = false;
                for (Lens o : all) if (Math.abs(o.ratio / l.ratio - 1) < 0.15f) dup = true;
                if (dup) continue;
                l.zoomMin = l.ratio;
                l.zoomMax = l.ratio * 4;
                if (l.ratio > 1) m.zoomMax = Math.min(m.zoomMax, l.ratio * 0.95f);
                all.add(l);
            } catch (Exception e) { note("física " + id + ": " + e); }
        }
        videoModes(logical, m);
        for (Lens l : all) {
            l.cameraId = cameraId; l.flash = flash;
            if (l != m) l.videoModes.addAll(m.videoModes);
            if (l == m) l.forVideo(z == null ? 1 : z.getLower(), z == null ? 1 : Math.min(20, z.getUpper())); else l.forVideo(l.ratio, l.ratio);
        }
        java.util.Collections.sort(all, new java.util.Comparator<Lens>() {
            @Override public int compare(Lens a, Lens b) { return Float.compare(a.ratio, b.ratio); }
        });
        return all;
    }

    private Lens read(CameraCharacteristics c, String id) {
        Lens l = new Lens();
        l.physicalId = id;
        float[] f = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        SizeF size = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        l.focalMm = f != null && f.length > 0 ? f[0] : 1;
        l.sensorWidthMm = size != null ? size.getWidth() : 1;
        Float mf = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
        l.minFocus = mf == null ? 0 : mf;
        Integer cal = c.get(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION);
        l.focusCalibrated = cal != null && cal != CameraMetadata.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_UNCALIBRATED;
        Range<Integer> iso = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
        Range<Long> t = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
        l.manualExposure = iso != null && t != null;
        if (l.manualExposure) {
            l.isoMin = iso.getLower(); l.isoMax = iso.getUpper();
            l.timeMin = Math.max(10000L, t.getLower()); l.timeMax = Math.min(8000000000L, t.getUpper());
        }
        Range<Integer> ev = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
        Rational step = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP);
        if (ev != null && step != null) { l.evMin = ev.getLower(); l.evMax = ev.getUpper(); l.evStep = step.floatValue(); }
        float[] ap = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES);
        float fn = ap != null && ap.length > 0 ? ap[0] : 2, blur = l.sensorWidthMm / 4032 * 1.5f;
        if (size != null) l.depth = 2 * fn * blur * 1000 / (l.focalMm * l.focalMm);
        l.raw = has(c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES),
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW);
        return l;
    }

    /** 4K e 1080p, nos fps que a câmara garante. */
    private void videoModes(CameraCharacteristics c, Lens l) {
        StreamConfigurationMap map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Size[] sizes = map == null ? null : map.getOutputSizes(android.media.MediaRecorder.class);
        if (sizes == null) return;
        for (int[] want : new int[][]{{3840, 2160}, {1920, 1080}}) for (Size z : sizes) {
            if (z.getWidth() != want[0] || z.getHeight() != want[1]) continue;
            long min = map.getOutputMinFrameDuration(android.media.MediaRecorder.class, z);
            for (int fps : new int[]{30, 60, 24})
                if (min <= 1.02e9 / fps && fpsRange(c, fps) != null) l.videoModes.add(new int[]{want[0], want[1], fps});
            break;
        }
        note("vídeo: " + l.videoModes.size() + " modos");
    }

    /** Intervalo fixo; a 30 aceita-se um variável, que qualquer câmara tem. */
    private static Range<Integer> fpsRange(CameraCharacteristics c, int fps) {
        Range<Integer>[] all = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
        Range<Integer> best = null;
        if (all != null) for (Range<Integer> r : all) {
            if (r.getUpper() != fps) continue;
            if (r.getLower() == fps) return r;
            if (fps == 30 && (best == null || r.getLower() > best.getLower())) best = r;
        }
        return best;
    }

    private static boolean has(int[] a, int v) {
        if (a != null) for (int x : a) if (x == v) return true;
        return false;
    }

    // ---- abrir e fechar ----

    void start(SurfaceTexture t) {
        texture = t;
        if (device != null || opening || s.lens == null) return;
        logicalId = s.lens.cameraId;
        try { logical = manager.getCameraCharacteristics(logicalId); }
        catch (Exception e) { note("abrir: " + e); out.onError("A câmara não abriu"); return; }
        opening = true;
        final int gen = ++openGeneration;
        thread = new HandlerThread("camera");
        thread.start();
        bg = new Handler(thread.getLooper());
        try {
            manager.openCamera(logicalId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) {
                    if (gen != openGeneration) { d.close(); return; }
                    opening = false; device = d; configure();
                }
                @Override public void onDisconnected(CameraDevice d) {
                    d.close();
                    if (gen == openGeneration) { stop(); out.onError("Outra app está a usar a câmara"); }
                }
                @Override public void onError(CameraDevice d, int code) {
                    d.close();
                    if (gen == openGeneration) { note("abrir: erro " + code); stop(); out.onError("A câmara não abriu (erro " + code + ")"); }
                }
            }, main);
        } catch (SecurityException e) { opening = false; out.onError("Falta a permissão da câmara");
        } catch (Exception e) { opening = false; note("abrir: " + e); out.onError("A câmara não abriu"); }
    }

    void stop() {
        stopVideo();
        openGeneration++; generation++;
        opening = false; focusing = false; capturing = false; metering = false; metered = false; dropSequence();
        if (session != null) { try { session.close(); } catch (Exception e) { note("fechar: " + e); } session = null; }
        if (device != null) { device.close(); device = null; }
        closeReaders();
        if (surface != null) { surface.release(); surface = null; }
        if (thread != null) { thread.quitSafely(); thread = null; bg = null; }
    }

    private void closeReaders() {
        if (rawImage != null) { rawImage.close(); rawImage = null; }
        if (jpegReader != null) { jpegReader.close(); jpegReader = null; }
        if (rawReader != null) { rawReader.close(); rawReader = null; }
        if (recordSurface != null) { recordSurface.release(); recordSurface = null; }
    }

    /** Nova sessão para a lente escolhida (ou quando se liga/desliga o RAW). */
    void configure() {
        if (device == null || texture == null || s.lens == null) return;
        if (!s.lens.cameraId.equals(logicalId)) { SurfaceTexture t = texture; stop(); start(t); return; }
        stopVideo();
        lens = s.lens;
        regions = null; focusing = false; capturing = false; metering = false; metered = false; dropSequence();
        faces = 0;
        if (s.video) attemptVideo(0); else attempt(0);
    }

    // ---- vídeo ----

    private Surface recordSurface;
    private Video recording;
    private int[] recordMode;

    private void attemptVideo(final int level) {
        // Lente física, se for a macro; depois a lógica; por fim 1080p a 30.
        final boolean phys = !lens.isMain();
        int[] want = s.videoMode();
        int step = phys ? level : level + 1;
        if (want == null || step > 2) { out.onError("O vídeo não arrancou nesta lente"); return; }
        usingPhysical = step == 0;
        usingRaw = false;
        s.systemZoom = !usingPhysical;
        recordMode = step == 2 ? new int[]{1920, 1080, 30} : want;
        final int gen = ++generation;
        try {
            if (session != null) { session.close(); session = null; }
            closeReaders();
            if (surface != null) surface.release();
            String pid = usingPhysical ? lens.physicalId : null;
            texture.setDefaultBufferSize(1920, 1080);
            surface = new Surface(texture);
            recordSurface = android.media.MediaCodec.createPersistentInputSurface();
            Video.prime(context, recordSurface, recordMode);
            List<Object> outs = new ArrayList<Object>();
            outs.add(Api.output(surface, pid));
            outs.add(Api.output(recordSurface, pid));
            note("sessão de vídeo " + Settings.videoLabel(recordMode) + " física=" + usingPhysical);
            Api.createSession(device, outs, new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession cs) {
                    if (gen != generation || device == null) { cs.close(); return; }
                    session = cs;
                    try {
                        preview = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                        preview.addTarget(surface);
                        repeat();
                        if (s.videoHeight != recordMode[1] || s.fps != recordMode[2]) note("gravo em " + Settings.videoLabel(recordMode));
                        out.onReady();
                    } catch (Exception e) { note("visor de vídeo: " + e); attemptVideo(level + 1); }
                }
                @Override public void onConfigureFailed(CameraCaptureSession cs) {
                    if (gen != generation) return;
                    note("combinação de vídeo recusada");
                    attemptVideo(level + 1);
                }
            }, main);
        } catch (Exception e) { note("sessão de vídeo: " + e); attemptVideo(level + 1); }
    }

    boolean isRecording() { return recording != null; }
    String recordingMode() { return Settings.videoLabel(recordMode); }

    boolean startVideo(boolean audio) {
        if (recording != null || session == null || recordSurface == null || preview == null) return false;
        Video v = null;
        try {
            final int gen = generation;
            v = Video.prepare(context, recordSurface, recordMode, orientation(deviceRotation), audio, new Video.Ended() {
                @Override public void onError(final String why) {
                    main.post(new Runnable() { @Override public void run() { if (gen == generation) { note(why); stopVideo(); } } });
                }
            });
            preview.addTarget(recordSurface);
            repeat();
            v.start();
            recording = v;
            return true;
        } catch (Throwable e) {
            note("gravar: " + e);
            if (preview != null && recordSurface != null) preview.removeTarget(recordSurface);
            update();
            if (v != null) v.discard();
            return false;
        }
    }

    boolean pauseVideo(boolean on) { return recording != null && recording.pause(on); }
    float audioLevel() { return recording == null ? 0 : recording.level(); }

    void stopVideo() {
        if (recording == null) return;
        Video v = recording;
        recording = null;
        // Primeiro a câmara deixa de alimentar o gravador, depois fecha-se o ficheiro.
        try { preview.removeTarget(recordSurface); repeat(); } catch (Exception e) { note("parar: " + e); }
        out.onVideoEnd(v.stop());
    }

    /** A Limpa junta fotos do sensor, por isso a sessão tem de as poder dar. */
    private boolean needsRaw() { return s.lens != null && s.lens.raw && !s.video && (s.raw || s.mode == Settings.CLEAN); }
    private boolean askedRaw, askedClean;

    /** Depois de mudar de modo; devolve se foi preciso refazer a sessão. */
    boolean modeChanged() {
        if (device == null || s.video || askedRaw == needsRaw() && (!askedRaw || askedClean == (s.mode == Settings.CLEAN))) return false;
        configure();
        return true;
    }

    private void attempt(final int level) {
        askedRaw = needsRaw();
        askedClean = s.mode == Settings.CLEAN;
        // Da combinação ideal para a mais compatível.
        final boolean wantRaw = needsRaw();
        final boolean phys = !lens.isMain();
        final List<boolean[]> options = new ArrayList<boolean[]>();
        if (wantRaw) options.add(new boolean[]{phys, true});
        options.add(new boolean[]{phys, false});
        if (phys) options.add(new boolean[]{false, false});
        if (level >= options.size()) { out.onError("Esta lente não respondeu"); return; }
        usingPhysical = options.get(level)[0];
        usingRaw = options.get(level)[1];
        s.systemZoom = !usingPhysical;
        final int gen = ++generation;
        try {
            if (session != null) { session.close(); session = null; }
            closeReaders();
            if (surface != null) surface.release();
            String pid = usingPhysical ? lens.physicalId : null;
            StreamConfigurationMap map = chars().get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size js = largest(map.getOutputSizes(ImageFormat.JPEG), Integer.MAX_VALUE);
            Size ps = largest(map.getOutputSizes(SurfaceTexture.class), 1920);
            texture.setDefaultBufferSize(ps.getWidth(), ps.getHeight());
            surface = new Surface(texture);
            jpegReader = ImageReader.newInstance(js.getWidth(), js.getHeight(), ImageFormat.JPEG, 4);
            jpegReader.setOnImageAvailableListener(jpegListener(gen), bg);
            List<Object> outs = new ArrayList<Object>();
            outs.add(Api.output(surface, pid));
            outs.add(Api.output(jpegReader.getSurface(), pid));
            if (usingRaw) {
                Size rs = largest(map.getOutputSizes(ImageFormat.RAW_SENSOR), Integer.MAX_VALUE);
                rawReader = ImageReader.newInstance(rs.getWidth(), rs.getHeight(), ImageFormat.RAW_SENSOR, s.mode == Settings.CLEAN ? 6 : 2);
                rawReader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                    @Override public void onImageAvailable(ImageReader r) {
                        final Image i = r.acquireNextImage();
                        if (i == null) return;
                        final RawBurst sink = rawSink;
                        if (sink != null && sink.probing) {
                            sink.probing = false;
                            final float[] light = sink.meter(i);
                            i.close();
                            main.post(new Runnable() { @Override public void run() { if (seq != null && seq.raw == sink) measured(seq, light); } });
                            return;
                        }
                        if (sink != null) {
                            final boolean ok = sink.add(i);
                            i.close();
                            main.post(new Runnable() { @Override public void run() {
                                if (seq == null || seq.raw != sink) return;
                                if (ok) seq.got++; else seq.failed++;
                                out.onFrame(RAW_MERGE, seq.got + seq.failed - 1, seq.total, null, 1, seq.name);
                                advance();
                            } });
                            return;
                        }
                        main.post(new Runnable() { @Override public void run() {
                            if (gen != generation || !capturing || rawImage != null) { i.close(); return; }
                            rawImage = i; finishShot();
                        } });
                    }
                }, bg);
                outs.add(Api.output(rawReader.getSurface(), pid));
            }
            note("sessão " + lens.ratio + "x física=" + usingPhysical + " raw=" + usingRaw + " jpeg=" + js + " visor=" + ps);
            Api.createSession(device, outs, new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession cs) {
                    if (gen != generation || device == null) { cs.close(); return; }
                    session = cs;
                    try {
                        preview = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        preview.addTarget(surface);
                        repeat();
                        out.onReady();
                    } catch (Exception e) { note("visor: " + e); attempt(level + 1); }
                }
                @Override public void onConfigureFailed(CameraCaptureSession cs) {
                    if (gen != generation) return;
                    note("combinação recusada");
                    attempt(level + 1);
                }
            }, main);
        } catch (Exception e) {
            note("sessão: " + e);
            attempt(level + 1);
        }
    }

    private CameraCharacteristics chars() {
        if (usingPhysical) try { return manager.getCameraCharacteristics(lens.physicalId); } catch (Exception e) { note("" + e); }
        return logical;
    }

    /** Maior tamanho 4:3 com lado comprido até ao limite. */
    private static Size largest(Size[] sizes, int maxWidth) {
        Size best = null, any = null;
        for (Size z : sizes) {
            if (z.getWidth() > maxWidth) continue;
            long area = (long) z.getWidth() * z.getHeight();
            if (any == null || area > (long) any.getWidth() * any.getHeight()) any = z;
            if (Math.abs(z.getWidth() / (float) z.getHeight() - 4 / 3f) > 0.02f) continue;
            if (best == null || area > (long) best.getWidth() * best.getHeight()) best = z;
        }
        return best != null ? best : any != null ? any : sizes[0];
    }

    // ---- pedidos ----

    private void apply(CaptureRequest.Builder b, boolean still) {
        b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
        if (Api.ZOOM_RATIO != null) b.set(Api.ZOOM_RATIO, usingPhysical ? 1f : s.zoom / lens.unit);
        if (lens.minFocus <= 0) {
            b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF);
        } else if (seq != null && seq.focus >= 0) {
            b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF);
            b.set(CaptureRequest.LENS_FOCUS_DISTANCE, seq.focus * lens.minFocus);
        } else if (focusing) {
            b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO);
        } else if (s.focusAuto) {
            b.set(CaptureRequest.CONTROL_AF_MODE, s.video ? CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO : CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        } else {
            b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF);
            b.set(CaptureRequest.LENS_FOCUS_DISTANCE, s.focusPos * lens.minFocus);
        }
        b.set(CaptureRequest.CONTROL_AF_REGIONS, regions);
        b.set(CaptureRequest.CONTROL_AE_REGIONS, regions);
        boolean flash = s.light == Settings.LIGHT_FLASH && lens.flash && seq == null && !s.video;
        if (s.expAuto || !lens.manualExposure) {
            b.set(CaptureRequest.CONTROL_AE_MODE, flash ? CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH : CameraMetadata.CONTROL_AE_MODE_ON);
            b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, s.ev);
        } else {
            double[] e = still || s.video ? new double[]{s.timeNs, s.iso}
                    : Optics.previewExposure(s.timeNs, s.iso, 66000000.0, lens.isoMax);
            b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF);
            b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, (long) e[0]);
            b.set(CaptureRequest.SENSOR_SENSITIVITY, (int) Math.round(e[1]));
            b.set(CaptureRequest.SENSOR_FRAME_DURATION, Math.max(s.video ? 1000000000L / recordMode[2] : 33333333L, (long) e[0]));
        }
        if (s.video) {
            Range<Integer> fr = fpsRange(logical, recordMode[2]);
            if (fr != null) b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fr);
            // 2 = a estabilização também aparece no visor (Android 13+)
            int[] modes = chars().get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES);
            b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, !s.stabilize ? 0 : has(modes, 2) ? 2 : has(modes, 1) ? 1 : 0);
        }
        // Numa sequência a luz e a cor não podem mudar entre fotos.
        b.set(CaptureRequest.CONTROL_AE_LOCK, seq != null && s.expAuto);
        b.set(CaptureRequest.CONTROL_AWB_LOCK, seq != null);
        b.set(CaptureRequest.CONTROL_AWB_MODE, Settings.WB_MODES[s.wb]);
        if (s.blindSelfie() && !still && has(chars().get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES), CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE))
            b.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE);
        b.set(CaptureRequest.FLASH_MODE, s.light == Settings.LIGHT_TORCH && lens.flash ? CameraMetadata.FLASH_MODE_TORCH
                // Com exposição manual o flash é pedido à mão, só na foto.
                : flash && still && !s.expAuto ? CameraMetadata.FLASH_MODE_SINGLE : CameraMetadata.FLASH_MODE_OFF);
        if (has(chars().get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION),
                CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON))
            b.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON);
    }

    /** Aplica as definições atuais ao visor. */
    void update() {
        if (session == null || preview == null) return;
        try { repeat(); } catch (Exception e) { note("ajuste: " + e); }
    }

    private void repeat() throws CameraAccessException {
        apply(preview, false);
        session.setRepeatingRequest(preview.build(), callback(generation), main);
    }

    /** Foca uma vez no ponto tocado; no fim o valor passa para o marcador. */
    void focusAt(float u, float v) {
        if (session == null || preview == null) return;
        Integer so = logical.get(CameraCharacteristics.SENSOR_ORIENTATION);
        float[] p = Optics.viewToSensor(u, v, so == null ? 90 : so, lens.front);
        Rect a = chars().get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        int w = a.width() / 8, h = a.height() / 8;
        int x = (int) Optics.clamp(p[0] * a.width() - w / 2f, 0, a.width() - w - 1);
        int y = (int) Optics.clamp(p[1] * a.height() - h / 2f, 0, a.height() - h - 1);
        regions = new MeteringRectangle[]{new MeteringRectangle(x, y, w, h, MeteringRectangle.METERING_WEIGHT_MAX)};
        try {
            if (lens.minFocus <= 0) { repeat(); out.onFocusDone(true); return; }
            focusing = true;
            repeat();
            preview.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START);
            final int gen = generation;
            final CaptureRequest start = preview.build();
            preview.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_IDLE);
            session.capture(start, callback(gen), main);
            focusStarted = android.os.SystemClock.uptimeMillis();
        } catch (Exception e) { focusing = false; note("focar: " + e); out.onFocusDone(false); }
    }

    private long focusStarted;

    void cancelFocus() { focusing = false; }

    private CameraCaptureSession.CaptureCallback callback(final int gen) {
        return new CameraCaptureSession.CaptureCallback() {
            @Override public void onCaptureCompleted(CameraCaptureSession cs, CaptureRequest q, TotalCaptureResult total) {
                if (gen != generation) return;
                CaptureResult r = usingPhysical ? Api.physical(total, lens.physicalId) : total;
                Float fd = r.get(CaptureResult.LENS_FOCUS_DISTANCE);
                if (fd != null && lens.minFocus > 0) s.liveFocusPos = Optics.clamp(fd / lens.minFocus, 0, 1);
                Long t = r.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                Integer iso = r.get(CaptureResult.SENSOR_SENSITIVITY);
                if (t != null) s.liveTimeNs = t;
                if (iso != null) s.liveIso = iso;
                if (s.blindSelfie()) countFaces(total, r);
                if (focusing) {
                    Integer af = r.get(CaptureResult.CONTROL_AF_STATE);
                    if (af == null) af = total.get(CaptureResult.CONTROL_AF_STATE);
                    long dt = android.os.SystemClock.uptimeMillis() - focusStarted;
                    boolean ok = af != null && af == CameraMetadata.CONTROL_AF_STATE_FOCUSED_LOCKED;
                    boolean bad = af != null && af == CameraMetadata.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED;
                    if (dt > 150 && (ok || bad) || dt > 2500) {
                        focusing = false;
                        s.focusAuto = false;
                        s.focusPos = s.liveFocusPos;
                        update();
                        out.onFocusDone(ok);
                    }
                }
                if (metering) {
                    Integer ae = total.get(CaptureResult.CONTROL_AE_STATE);
                    boolean pre = ae != null && ae == CameraMetadata.CONTROL_AE_STATE_PRECAPTURE;
                    long dt = android.os.SystemClock.uptimeMillis() - meterSince;
                    if (pre) preSeen = true;
                    if (!pre && (preSeen || dt > 600) || dt > 3000) {
                        metering = false;
                        if (!fire()) { capturing = false; out.onCaptureEnd(); out.onError("A foto falhou, tenta outra vez"); }
                    }
                }
                if (seq != null && seq.waiting) {
                    Integer ls = r.get(CaptureResult.LENS_STATE);
                    boolean still = ls == null || ls == CameraMetadata.LENS_STATE_STATIONARY;
                    boolean there = seq.focus < 0 || fd == null || Math.abs(fd - seq.focus * lens.minFocus) < Math.max(0.03f, lens.depth * 0.25f);
                    long dt = android.os.SystemClock.uptimeMillis() - seq.since;
                    if (++seq.seen >= 3 && still && there || dt > (seq.type == BURST ? 180 : 700)) { seq.waiting = false; shootNext(); }
                }
                if (frame++ % 4 == 0) out.onLive();
            }
        };
    }

    private int faces, facesSeen, facesFor;

    private void countFaces(CaptureResult logical, CaptureResult physical) {
        android.hardware.camera2.params.Face[] f = logical.get(CaptureResult.STATISTICS_FACES);
        if (f == null || f.length == 0) f = physical.get(CaptureResult.STATISTICS_FACES);
        int n = f == null ? 0 : f.length;
        facesFor = n == facesSeen ? facesFor + 1 : 0;
        facesSeen = n;
        if (facesFor == 6 && n != faces) { faces = n; out.onFaces(n); }
    }

    // ---- fotografia ----

    private boolean metering, metered, preSeen;
    private long meterSince;

    boolean capture() {
        if (session == null || jpegReader == null || capturing || focusing) return false;
        if (s.light != Settings.LIGHT_FLASH || !lens.flash || !(s.expAuto || !lens.manualExposure)) return fire();
        // Pré-flash: a câmara mede a cena iluminada antes da foto.
        try {
            repeat();
            preview.set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CameraMetadata.CONTROL_AE_PRECAPTURE_TRIGGER_START);
            CaptureRequest q = preview.build();
            preview.set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CameraMetadata.CONTROL_AE_PRECAPTURE_TRIGGER_IDLE);
            session.capture(q, callback(generation), main);
            capturing = true; metering = true; metered = true; preSeen = false;
            meterSince = android.os.SystemClock.uptimeMillis();
            return true;
        } catch (Exception e) { note("flash: " + e); return fire(); }
    }

    /** Devolve a exposição ao normal depois do pré-flash. */
    private void endMetering() {
        if (!metered || session == null) return;
        metered = false;
        try {
            preview.set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CameraMetadata.CONTROL_AE_PRECAPTURE_TRIGGER_CANCEL);
            CaptureRequest q = preview.build();
            preview.set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CameraMetadata.CONTROL_AE_PRECAPTURE_TRIGGER_IDLE);
            session.capture(q, callback(generation), main);
            repeat();
        } catch (Exception e) { note("flash: " + e); }
    }

    private boolean fire() {
        try {
            CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            b.addTarget(jpegReader.getSurface());
            shotRaw = usingRaw && s.raw;
            if (shotRaw) b.addTarget(rawReader.getSurface());
            apply(b, true);
            shotOrientation = orientation(deviceRotation);
            b.set(CaptureRequest.JPEG_ORIENTATION, shotOrientation);
            b.set(CaptureRequest.JPEG_QUALITY, (byte) 97);
            shotName = Saver.name();
            shotCrop = s.appCrop();
            capturing = true; single = true; jpegDone = false; resultDone = false; rawResult = null;
            final int gen = generation;
            session.capture(b.build(), new CameraCaptureSession.CaptureCallback() {
                @Override public void onCaptureCompleted(CameraCaptureSession cs, CaptureRequest q, TotalCaptureResult r) {
                    if (gen != generation) return;
                    rawResult = usingPhysical ? Api.physical(r, lens.physicalId) : r;
                    resultDone = true;
                    finishShot();
                }
                @Override public void onCaptureFailed(CameraCaptureSession cs, CaptureRequest q, CaptureFailure f) {
                    if (gen != generation) return;
                    note("foto falhou: " + f.getReason());
                    capturing = false; single = false;
                    endMetering();
                    out.onCaptureEnd();
                    out.onError("A foto falhou, tenta outra vez");
                }
            }, main);
            return true;
        } catch (Exception e) { capturing = false; single = false; note("foto: " + e); return false; }
    }

    private ImageReader.OnImageAvailableListener jpegListener(final int gen) {
        return new ImageReader.OnImageAvailableListener() {
            @Override public void onImageAvailable(ImageReader r) {
                Image i = r.acquireNextImage();
                if (i == null) return;
                ByteBuffer b = i.getPlanes()[0].getBuffer();
                final byte[] data = new byte[b.remaining()];
                b.get(data);
                final long time = i.getTimestamp();
                i.close();
                main.post(new Runnable() { @Override public void run() {
                    if (jpegIsSequence(gen, data, time)) return;
                    out.onJpeg(data, shotCrop, shotName);
                    if (gen != generation) return;
                    jpegDone = true;
                    finishShot();
                } });
            }
        };
    }

    // ---- sequências: rajada, várias fotos numa e pilha de foco ----

    static final int BURST = 0, MERGE = 1, FOCUS_STACK = 2, RAW_MERGE = 3, PANO = 4, MAX_BURST = 30;

    private static final class Seq {
        int type, total, got, failed;
        float[] positions;
        float focus = -1, crop;
        String name;
        boolean waiting, stopping;
        int seen;
        long since;
        final List<byte[]> frames = new ArrayList<byte[]>();
        RawBurst raw;
        /** A sequência RAW já arrancou; antes disso mede-se a luz. */
        boolean launched, steady;
        double guess;
        long probeTime;
        int probeIso;
        /** Panorâmica: fotos pedidas que ainda não chegaram, quando foi a última, e a exposição {tempo, ISO}. */
        int flying;
        long asked, shift;
        long[] exposure;
        /** Quanto esperar pela foto seguinte antes de desistir, em ms. */
        long patience = 5000;
    }

    private Seq seq;

    /** Acaba já uma sequência RAW longa, com as fotos que houver; false se ainda forem poucas. */
    boolean finishRaw() {
        final Seq q = seq;
        if (q == null || q.type != RAW_MERGE || q.raw.count() < 3 || q.frames.isEmpty()) return false;
        try { session.abortCaptures(); } catch (Exception e) { note("acabar: " + e); }
        main.postDelayed(new Runnable() { @Override public void run() { if (seq == q) endSequence(); } }, 400);
        return true;
    }

    private void dropSequence() {
        if (seq != null && seq.raw != null) seq.raw.close();
        rawSink = null;
        seq = null;
    }

    boolean sequence(int type) {
        if (session == null || jpegReader == null || capturing || focusing) return false;
        Seq q = new Seq();
        q.type = type;
        q.name = Saver.name();
        q.crop = s.appCrop();
        if (type == FOCUS_STACK) {
            q.positions = s.stackPositions();
            if (q.positions == null) return false;
            q.total = q.positions.length;
        } else if (type == MERGE) {
            long t = s.expAuto ? s.liveTimeNs : s.timeNs;
            q.total = t > 500000000L ? 4 : t > 120000000L ? 8 : 12;
        } else q.total = MAX_BURST;
        seq = q;
        capturing = true;
        try {
            if (type == MERGE) {
                repeat();
                List<CaptureRequest> all = new ArrayList<CaptureRequest>();
                for (int i = 0; i < q.total; i++) all.add(still());
                session.captureBurst(all, sequenceCallback(q), main);
            } else step();
            watch(q, 0);
            return true;
        } catch (Exception e) { note("sequência: " + e); seq = null; capturing = false; update(); return false; }
    }

    /** Pode juntar em RAW com a sessão atual? */
    boolean canMergeRaw() { return usingRaw && lens != null && lens.manualExposure && session != null && RawBurst.room(context, rawReader.getWidth(), rawReader.getHeight(), 12); }

    /**
     * Uma foto normal, uma RAW para medir a luz e a seguir a sequência RAW. A exposição enche o sensor sem rebentar as
     * luzes, em vez de seguir o automático, que foi pensado para o JPEG. guess = luz a dar se a medição falhar.
     */
    boolean rawSequence(double guess, boolean steady) {
        if (session == null || jpegReader == null || capturing || focusing || !canMergeRaw()) return false;
        final Seq q = new Seq();
        q.type = RAW_MERGE;
        q.patience = 6000;
        q.name = Saver.name();
        q.total = 13;
        q.guess = guess;
        q.steady = steady;
        try {
            q.raw = new RawBurst(context, rawReader.getWidth(), rawReader.getHeight());
            seq = q;
            capturing = true;
            seqRotation = deviceRotation;
            q.raw.name = q.name;
            q.raw.chars = chars();
            q.raw.orientation = orientation(seqRotation);
            q.raw.zoom = usingPhysical ? s.appCrop() : s.zoom / lens.unit;
            q.raw.probing = s.expAuto;
            rawSink = q.raw;
            repeat();
            session.capture(still(), sequenceCallback(q), main);
            if (s.expAuto) {
                CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                b.addTarget(rawReader.getSurface());
                apply(b, true);
                if (Api.ENABLE_ZSL != null) b.set(Api.ENABLE_ZSL, false);
                session.capture(b.build(), new CameraCaptureSession.CaptureCallback() {
                    @Override public void onCaptureCompleted(CameraCaptureSession cs, CaptureRequest r, TotalCaptureResult total) {
                        CaptureResult p = usingPhysical ? Api.physical(total, lens.physicalId) : total;
                        Long t = p.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                        Integer iso = p.get(CaptureResult.SENSOR_SENSITIVITY);
                        if (t != null && iso != null) { q.probeTime = t; q.probeIso = iso; }
                    }
                    @Override public void onCaptureFailed(CameraCaptureSession cs, CaptureRequest r, CaptureFailure f) { measured(q, null); }
                }, main);
                main.postDelayed(new Runnable() { @Override public void run() { measured(q, null); } }, 1500 + 3 * s.liveTimeNs / 1000000L);
            } else launch(q, new long[]{s.timeNs, s.iso, Optics.shots(s.timeNs)});   // em manual respeita-se à letra
            watch(q, 0);
            return true;
        } catch (Exception e) {
            note("raw: " + e);
            rawSink = null;
            if (q.raw != null) q.raw.close();
            seq = null; capturing = false;
            update();
            return false;
        }
    }

    private void measured(Seq q, float[] light) {
        if (seq != q || q.launched) return;
        double gain = light == null ? q.guess : Optics.gain(light[0], light[1], q.steady);
        long t = q.probeTime > 0 ? q.probeTime : s.liveTimeNs;
        int iso = q.probeIso > 0 ? q.probeIso : s.liveIso;
        note("raw: medida t=" + t + " iso=" + iso + (light == null ? " sem medição" : " claro=" + light[0] + " rebentado=" + light[1]) + " ganho=" + gain + " parado=" + q.steady);
        try { launch(q, Optics.plan(t, iso, lens.isoMin, lens.isoMax, lens.timeMin, lens.timeMax, gain, q.steady)); }
        catch (Exception e) { note("raw: " + e); endSequence(); }
    }

    private void launch(final Seq q, long[] plan) throws CameraAccessException {
        q.launched = true;
        final long t = plan[0];
        final int iso = (int) plan[1], n = (int) plan[2];
        q.total = n + 1;
        q.patience = 6000 + 4 * t / 1000000L;
        List<CaptureRequest> all = new ArrayList<CaptureRequest>();
        for (int i = 0; i < n; i++) {
            CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            b.addTarget(rawReader.getSurface());
            apply(b, true);
            b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF);
            b.set(CaptureRequest.CONTROL_AE_LOCK, false);
            b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, t);
            b.set(CaptureRequest.SENSOR_SENSITIVITY, iso);
            b.set(CaptureRequest.SENSOR_FRAME_DURATION, Math.max(33333333L, t));
            b.set(CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE, CameraMetadata.STATISTICS_LENS_SHADING_MAP_MODE_ON);
            if (Api.ENABLE_ZSL != null) b.set(Api.ENABLE_ZSL, false);
            all.add(b.build());
        }
        final RawBurst raw = q.raw;
        session.captureBurst(all, new CameraCaptureSession.CaptureCallback() {
            @Override public void onCaptureCompleted(CameraCaptureSession cs, CaptureRequest r, TotalCaptureResult total) {
                if (raw.result == null) raw.logical = total;
                if (raw.result == null) raw.result = usingPhysical ? Api.physical(total, lens.physicalId) : total;
            }
            @Override public void onCaptureFailed(CameraCaptureSession cs, CaptureRequest r, CaptureFailure f) {
                if (seq != q) return;
                note("raw, foto falhou: " + f.getReason());
                q.failed++;
                advance();
            }
        }, main);
        note("raw: " + n + " fotos, t=" + t + " iso=" + iso);
        out.onPlanned(plan, q.steady);
    }

    // ---- panorâmica ----

    /** Prende luz, cor e foco até ao fim. As fotos pedem-se uma a uma com panoShot; null se não der agora. */
    Panorama.Camera startPano() {
        if (session == null || jpegReader == null || capturing || focusing) return null;
        try {
            Seq q = new Seq();
            q.type = PANO;
            q.name = Saver.name();
            q.total = Integer.MAX_VALUE;
            if (lens.minFocus > 0) q.focus = s.focusAuto ? s.liveFocusPos : s.focusPos;
            long t = s.expAuto ? s.liveTimeNs : s.timeNs;
            if (lens.manualExposure) q.exposure = s.expAuto ? Optics.sweep(t, s.liveIso, lens.isoMax) : new long[]{s.timeNs, s.iso};
            if (q.exposure != null) t = q.exposure[0];
            Integer clock = logical.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
            boolean same = clock != null && clock == CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME;
            q.shift = t / 2 + (same ? 0 : android.os.SystemClock.elapsedRealtimeNanos() - System.nanoTime());
            Panorama.Camera c = new Panorama.Camera();
            c.w = jpegReader.getWidth(); c.h = jpegReader.getHeight();
            CameraCharacteristics k = chars();
            Rect active = k.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            Size all = k.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE);
            double f = lens.focalMm / lens.sensorWidthMm * (all != null && active != null && active.width() > 0 ? all.getWidth() / (double) active.width() : 1);
            float[] in = k.get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION);
            Rect pre = k.get(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE);
            if (in != null && in.length > 0 && pre != null && Math.abs(in[0] / pre.width() / f - 1) < 0.15) f = in[0] / pre.width();
            c.focal = f * c.w * (usingPhysical ? 1 : s.zoom / lens.unit);
            Integer so = logical.get(CameraCharacteristics.SENSOR_ORIENTATION);
            c.toDevice = Panorama.toDevice(so == null ? 90 : so, lens.front);
            c.exposure = t / 1e9;
            c.name = q.name;
            int turn = orientation(deviceRotation);
            c.exif = turn == 90 ? 6 : turn == 180 ? 3 : turn == 270 ? 8 : 1;
            seq = q;
            capturing = true;
            repeat();
            note("panorâmica: " + c.w + "x" + c.h + " focal=" + c.focal + " t=" + t + " iso=" + (q.exposure == null ? 0 : q.exposure[1]) + " relógio=" + clock);
            return c;
        } catch (Exception e) { note("panorâmica: " + e); seq = null; capturing = false; update(); return null; }
    }

    /** Pede uma foto já; false se ainda houver duas a caminho. */
    boolean panoShot() {
        final Seq q = seq;
        if (q == null || q.type != PANO || session == null) return false;
        long now = android.os.SystemClock.uptimeMillis();
        if (q.flying > 0 && now - q.asked > 3000) q.flying = 0;
        if (q.flying >= 2) return false;
        try {
            CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            b.addTarget(jpegReader.getSurface());
            apply(b, true);
            if (q.exposure != null) {
                b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF);
                b.set(CaptureRequest.CONTROL_AE_LOCK, false);
                b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, q.exposure[0]);
                b.set(CaptureRequest.SENSOR_SENSITIVITY, (int) q.exposure[1]);
                b.set(CaptureRequest.SENSOR_FRAME_DURATION, Math.max(33333333L, q.exposure[0]));
            }
            if (Api.ENABLE_ZSL != null) b.set(Api.ENABLE_ZSL, false);
            b.set(CaptureRequest.JPEG_ORIENTATION, 0);
            b.set(CaptureRequest.JPEG_QUALITY, (byte) 95);
            session.capture(b.build(), new CameraCaptureSession.CaptureCallback() {
                @Override public void onCaptureFailed(CameraCaptureSession cs, CaptureRequest r, CaptureFailure f) {
                    if (seq != q) return;
                    note("panorâmica, foto falhou: " + f.getReason());
                    q.flying--;
                    if (q.stopping && q.flying <= 0) endSequence();
                }
            }, main);
            q.flying++;
            q.asked = now;
            return true;
        } catch (Exception e) { note("panorâmica: " + e); return false; }
    }

    /** Acaba depois de chegarem as fotos pedidas. */
    void stopPano() {
        final Seq q = seq;
        if (q == null || q.type != PANO) return;
        q.stopping = true;
        if (q.flying <= 0) endSequence();
        else main.postDelayed(new Runnable() { @Override public void run() { if (seq == q) endSequence(); } }, 2500);
    }

    void stopBurst() { if (seq != null && seq.type == BURST) seq.stopping = true; }

    private CaptureRequest still() throws CameraAccessException {
        CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
        b.addTarget(jpegReader.getSurface());
        apply(b, true);
        // Com ZSL o sistema podia devolver uma imagem anterior à mudança de foco.
        if (Api.ENABLE_ZSL != null) b.set(Api.ENABLE_ZSL, false);
        if (seq.type == MERGE) b.set(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_FAST);
        if (seq.got == 0) seqRotation = deviceRotation;
        b.set(CaptureRequest.JPEG_ORIENTATION, orientation(seqRotation));
        b.set(CaptureRequest.JPEG_QUALITY, (byte) 97);
        return b.build();
    }

    private int seqRotation;

    private int orientation(int device) {
        Integer so = logical.get(CameraCharacteristics.SENSOR_ORIENTATION);
        return Optics.jpegOrientation(so == null ? 90 : so, device, lens.front);
    }

    /** Põe o foco no sítio e espera que a lente pare. */
    private void step() throws CameraAccessException {
        int i = seq.got + seq.failed;
        float f = seq.type == FOCUS_STACK ? seq.positions[i] : s.burstFocus(i);
        boolean move = f != seq.focus;
        seq.focus = f;
        seq.seen = 0;
        seq.since = android.os.SystemClock.uptimeMillis();
        repeat();
        if (move) seq.waiting = true; else shootNext();
    }

    private void shootNext() {
        try { session.capture(still(), sequenceCallback(seq), main); }
        catch (Exception e) { note("sequência: " + e); endSequence(); }
    }

    private CameraCaptureSession.CaptureCallback sequenceCallback(final Seq q) {
        return new CameraCaptureSession.CaptureCallback() {
            @Override public void onCaptureFailed(CameraCaptureSession cs, CaptureRequest r, CaptureFailure f) {
                if (seq != q) return;
                note("sequência, foto falhou: " + f.getReason());
                q.failed++;
                advance();
            }
        };
    }

    private boolean jpegIsSequence(int gen, byte[] data, long time) {
        if (single) { single = false; return false; }
        if (seq == null) return true;   // resto de uma sequência que já acabou
        if (gen != generation) return true;
        if (seq.type != PANO) { sequenceFrame(data); return true; }
        seq.flying--;
        seq.got++;
        out.onPano(data, time + seq.shift);
        if (seq != null && seq.stopping && seq.flying <= 0) endSequence();
        return true;
    }

    private void sequenceFrame(byte[] data) {
        Seq q = seq;
        int i = q.got++;
        if (q.type != BURST) q.frames.add(data);
        out.onFrame(q.type, i, q.total, data, q.crop, q.name);
        advance();
    }

    private void advance() {
        Seq q = seq;
        if (q == null) return;
        if (q.got + q.failed >= q.total || q.stopping) { if (q.type != MERGE && q.type != RAW_MERGE || q.got + q.failed >= q.total) { endSequence(); return; } }
        if (q.type != MERGE && q.type != RAW_MERGE) try { step(); } catch (Exception e) { note("sequência: " + e); endSequence(); }
    }

    private void endSequence() {
        Seq q = seq;
        if (q == null) return;
        seq = null;
        capturing = false;
        rawSink = null;
        update();
        if (q.type == RAW_MERGE) {
            q.raw.jpeg = q.frames.isEmpty() ? null : q.frames.get(0);
            q.raw.crop = s.appCrop();
            out.onRawBurst(q.raw);
        } else out.onSequence(q.type, q.frames, q.crop, q.name);
        out.onCaptureEnd();
    }

    /** Se a câmara deixar de responder a meio, aproveita-se o que já chegou. */
    private void watch(final Seq q, final int before) {
        long t = q.type == RAW_MERGE || s.expAuto ? 200 : s.timeNs / 1000000L;
        main.postDelayed(new Runnable() { @Override public void run() {
            if (seq != q) return;
            int now = q.got + q.failed;
            if (now == before) { note("sequência parou em " + now); endSequence(); } else watch(q, now);
        } }, q.patience + 3 * t);
    }

    private void finishShot() {
        if (!capturing || !jpegDone || !resultDone || (shotRaw && rawImage == null)) return;
        if (shotRaw) {
            int exif = shotOrientation == 90 ? 6 : shotOrientation == 180 ? 3 : shotOrientation == 270 ? 8 : 1;
            Image i = rawImage;
            rawImage = null;
            out.onRaw(i, chars(), rawResult, exif, shotName);
        }
        capturing = false;
        endMetering();
        out.onCaptureEnd();
    }

    // ---- diagnóstico ----

    private void note(String t) {
        if (log.length() > 6000) log.delete(0, 3000);
        log.append(t).append('\n');
    }

    String diagnostics(List<Lens> lenses) {
        StringBuilder b = new StringBuilder("Lente · " + Build.MODEL + " · Android " + Build.VERSION.RELEASE + "\n");
        for (Lens l : lenses)
            b.append(l.front ? "frente " : "").append(l.zoomMin).append(l.ratio == l.zoomMin ? "" : "/" + l.ratio).append("x id=").append(l.cameraId).append('/').append(l.physicalId).append(" foco=").append(l.minFocus)
                    .append(" calibrado=").append(l.focusCalibrated).append(" iso=").append(l.isoMin).append('-').append(l.isoMax)
                    .append(" tempo=").append(l.timeMin).append('-').append(l.timeMax).append(" zoom=").append(l.zoomMax)
                    .append(" raw=").append(l.raw).append(" flash=").append(l.flash).append('\n');
        return b.append("pedido foco=").append(s.focusPos).append(" real=").append(s.liveFocusPos).append('\n').append(log).toString();
    }
}
