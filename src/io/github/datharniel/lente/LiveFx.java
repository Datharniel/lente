package io.github.datharniel.lente;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.view.TextureView;
import android.view.View;
import java.util.Arrays;

/**
 * Mostra o efeito no visor sem tocar nas imagens da câmara: no Android 13 e seguintes com um shader, igual ao resultado;
 * nos outros, só com as cores mais aproximadas.
 */
final class LiveFx {
    private Effects.Fx now;
    private float[] key = {};
    private Object shader;
    private boolean plain = Build.VERSION.SDK_INT < 33;
    /** O que correu mal, para o diagnóstico. */
    String error;

    /** f = null: sem efeito. area, turn e front como em Shade. */
    void set(TextureView v, Effects.Fx f, float[] area, int turn, boolean front, float seed) {
        float[] k = {area[0], area[1], area[2], area[3], turn, front ? 1 : 0, f != null && f.alive() ? seed : 0};
        if (f == now && Arrays.equals(k, key)) return;
        boolean other = f != now;
        now = f;
        key = k;
        if (!plain) try {
            if (f == null) { shader = null; New.show(v, null); } else shader = New.update(v, other ? null : shader, f, k);
            return;
        } catch (Throwable e) {
            error = "efeito no visor: " + e;
            plain = true;
            try { New.show(v, null); } catch (Throwable x) { /* nunca chegou a haver */ }
        }
        if (!other && shader == null) return;
        shader = null;
        v.setLayerPaint(f == null ? null : paint(f));
    }

    private static Paint paint(Effects.Fx f) {
        float[] m = Effects.matrix(Effects.table(f, 1));
        if (f.ink == 2) for (int i = 0; i < 12; i++) m[i] = i % 4 == 3 ? 0.18f : m[i];
        Paint p = new Paint();
        p.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(new float[]{m[0], m[1], m[2], 0, m[3] * 255, m[4], m[5], m[6], 0, m[7] * 255, m[8], m[9], m[10], 0, m[11] * 255, 0, 0, 0, 1, 0})));
        return p;
    }

    /** À parte, para os Android mais antigos nunca carregarem classes que não têm. */
    private static final class New {
        static Object update(View v, Object old, Effects.Fx f, float[] k) throws Exception {
            RuntimeShader s = (RuntimeShader) old;
            if (s == null) {
                s = new RuntimeShader(Shade.CODE);
                int n = Effects.N;
                BitmapShader lut = new BitmapShader(Bitmap.createBitmap(Effects.strip(Effects.table(f, 1)), n * n, n, Bitmap.Config.ARGB_8888), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                BitmapShader.class.getMethod("setFilterMode", int.class).invoke(lut, 2);   // suave
                s.setInputShader("lut", lut);
                s.setFloatUniform("first", Shade.first(f));
                s.setFloatUniform("second", Shade.second(f));
                s.setFloatUniform("glow", f.glow);
            }
            s.setFloatUniform("area", new float[]{k[0], k[1], Math.max(1, k[2]), Math.max(1, k[3])});
            s.setFloatUniform("turn", k[4]);
            s.setFloatUniform("front", k[5]);
            s.setFloatUniform("seed", k[6]);
            show(v, RenderEffect.createRuntimeShaderEffect(s, "content"));
            return s;
        }

        static void show(View v, RenderEffect e) throws Exception { View.class.getMethod("setRenderEffect", RenderEffect.class).invoke(v, e); }
    }
}
