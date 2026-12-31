package io.github.datharniel.lente;

import android.content.res.Resources;
import android.graphics.Color;
import android.hardware.camera2.*;
import android.os.Handler;
import android.util.Range;
import android.view.Surface;
import java.lang.reflect.InvocationTargetException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * API públicas mais recentes do que o android.jar de compilação (API 23, o que o Ubuntu distribui).
 * Tudo aqui é SDK público: API 24, 28 e 30.
 */
@SuppressWarnings("unchecked")
final class Api {
    private Api() {}

    static final CaptureRequest.Key<Float> ZOOM_RATIO =
            (CaptureRequest.Key<Float>) field(CaptureRequest.class, "CONTROL_ZOOM_RATIO");
    static final CameraCharacteristics.Key<Range<Float>> ZOOM_RANGE =
            (CameraCharacteristics.Key<Range<Float>>) field(CameraCharacteristics.class, "CONTROL_ZOOM_RATIO_RANGE");

    static final CaptureRequest.Key<Boolean> ENABLE_ZSL =
            (CaptureRequest.Key<Boolean>) field(CaptureRequest.class, "CONTROL_ENABLE_ZSL");

    // Chaves de metadados do RAW: API 24, 28 e 34.
    static final CaptureResult.Key<Integer> DYNAMIC_WHITE = (CaptureResult.Key<Integer>) field(CaptureResult.class, "SENSOR_DYNAMIC_WHITE_LEVEL");
    static final CaptureResult.Key<float[]> DYNAMIC_BLACK = (CaptureResult.Key<float[]>) field(CaptureResult.class, "SENSOR_DYNAMIC_BLACK_LEVEL");
    static final CaptureResult.Key<float[]> DISTORTION = (CaptureResult.Key<float[]>) field(CaptureResult.class, "LENS_DISTORTION");
    static final CameraCharacteristics.Key<float[]> DISTORTION_FIXED = (CameraCharacteristics.Key<float[]>) field(CameraCharacteristics.class, "LENS_DISTORTION");
    static final CaptureResult.Key<android.graphics.Rect> RAW_CROP = (CaptureResult.Key<android.graphics.Rect>) field(CaptureResult.class, "SCALER_RAW_CROP_REGION");

    static <T> T get(CaptureResult r, CaptureResult.Key<T> k) { try { return k == null ? null : r.get(k); } catch (RuntimeException e) { return null; } }
    static <T> T get(CameraCharacteristics c, CameraCharacteristics.Key<T> k) { try { return k == null ? null : c.get(k); } catch (RuntimeException e) { return null; } }

    private static Object field(Class<?> c, String name) {
        try { return c.getField(name).get(null); } catch (Throwable t) { return null; }
    }

    static Set<String> physicalIds(CameraCharacteristics c) {
        try {
            return (Set<String>) CameraCharacteristics.class.getMethod("getPhysicalCameraIds").invoke(c);
        } catch (Throwable t) { return Collections.emptySet(); }
    }

    static Object output(Surface s, String physicalId) throws Exception {
        Class<?> type = Class.forName("android.hardware.camera2.params.OutputConfiguration");
        Object o = type.getConstructor(Surface.class).newInstance(s);
        if (physicalId != null)
            type.getMethod("setPhysicalCameraId", String.class).invoke(o, physicalId);
        return o;
    }

    static void createSession(CameraDevice d, List<Object> outs,
                              CameraCaptureSession.StateCallback cb, Handler h) throws Exception {
        try {
            CameraDevice.class.getMethod("createCaptureSessionByOutputConfigurations",
                    List.class, CameraCaptureSession.StateCallback.class, Handler.class).invoke(d, outs, cb, h);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof Exception) throw (Exception) e.getCause();
            throw e;
        }
    }

    /** Os metadados da lente física, se vierem; senão os da câmara lógica. */
    static CaptureResult physical(TotalCaptureResult r, String physicalId) {
        if (physicalId == null) return r;
        try {
            Map<String, CaptureResult> m = (Map<String, CaptureResult>)
                    TotalCaptureResult.class.getMethod("getPhysicalCameraResults").invoke(r);
            CaptureResult p = m.get(physicalId);
            return p != null ? p : r;
        } catch (Throwable t) { return r; }
    }

    /** Cor de destaque do Material You (Android 12+). */
    static int accent(Resources res) {
        int id = res.getIdentifier("system_accent1_200", "color", "android");
        try { if (id != 0) return res.getColor(id, null); } catch (Throwable t) { /* cor de reserva */ }
        return Color.rgb(0xBF, 0xE8, 0xC8);
    }
}
