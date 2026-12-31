package io.github.datharniel.lente;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureResult;
import android.media.Image;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.OrientationEventListener;
import android.view.TextureView;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity implements Hud.Host, Cam.Listener, TextureView.SurfaceTextureListener {

    private final Settings s = new Settings();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService saver = Executors.newSingleThreadExecutor();
    private final ExecutorService peaker = Executors.newSingleThreadExecutor();
    private Cam cam;
    private Hud hud;
    private TextureView texture;
    private OrientationEventListener orientation;
    private List<Lens> lenses = new ArrayList<Lens>();
    private Uri last;
    private boolean rawSaving, resumed, asked, peakBusy, peakingBeforeMacro;
    private int countdown;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        cam = new Cam(this, s, this);
        SharedPreferences p = getPreferences(MODE_PRIVATE);
        s.grid = p.getBoolean("grid", false);
        s.peaking = p.getBoolean("peaking", false);
        s.raw = p.getBoolean("raw", false);

        FrameLayout root = new FrameLayout(this);
        texture = new TextureView(this);
        texture.setSurfaceTextureListener(this);
        root.addView(texture, new FrameLayout.LayoutParams(1, 1));
        hud = new Hud(this, s, this) ;
        hud.accent = Api.accent(getResources());
        root.addView(hud, new FrameLayout.LayoutParams(-1, -1));
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets i) {
                hud.setInsets(i.getSystemWindowInsetTop(), i.getSystemWindowInsetBottom());
                placeTexture();
                return i;
            }
        });
        hud.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int bo, int a, int c, int d, int e) {
                if (r - l != c - a || bo - t != e - d || texture.getWidth() <= 1)
                    main.post(new Runnable() { @Override public void run() { placeTexture(); } });
            }
        });
        setContentView(root);

        orientation = new OrientationEventListener(this) {
            @Override public void onOrientationChanged(int o) {
                if (o == ORIENTATION_UNKNOWN) return;
                int diff = Math.abs(o - cam.deviceRotation);
                diff = Math.min(diff, 360 - diff);
                if (diff < 60) return;   // histerese, para não saltar a meio
                int r = Math.round(o / 90f) * 90 % 360;
                if (r != cam.deviceRotation) { cam.deviceRotation = r; hud.setDeviceRotation(r); }
            }
        };
    }

    private void placeTexture() {
        if (hud.view.width() <= 0) return;
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) texture.getLayoutParams();
        int w = Math.round(hud.view.width()), h = Math.round(hud.view.height()), t = Math.round(hud.view.top);
        if (p.width != w || p.height != h || p.topMargin != t) {
            p.width = w; p.height = h; p.topMargin = t;
            texture.setLayoutParams(p);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (orientation.canDetectOrientation()) orientation.enable();
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) begin();
        else if (!asked) { asked = true; requestPermissions(new String[]{Manifest.permission.CAMERA}, 1); }
        else needPermission();
        main.post(peakLoop);
    }

    @Override protected void onPause() {
        resumed = false;
        orientation.disable();
        main.removeCallbacks(peakLoop);
        stopCountdown();
        hud.busy = false;
        s.torch = false;
        cam.stop();
        SharedPreferences.Editor e = getPreferences(MODE_PRIVATE).edit();
        e.putBoolean("grid", s.grid).putBoolean("raw", s.raw)
                .putBoolean("peaking", s.isMacro() ? peakingBeforeMacro : s.peaking).apply();
        super.onPause();
    }

    @Override protected void onDestroy() { saver.shutdown(); peaker.shutdown(); super.onDestroy(); }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) { hud.message = null; if (resumed) begin(); }
        else needPermission();
    }

    private void needPermission() { hud.message = "Toca para dar acesso à câmara"; hud.invalidate(); }

    private void begin() {
        hud.message = null;
        try {
            if (lenses.isEmpty()) { lenses = cam.discover(); if (!lenses.isEmpty()) s.build(lenses); }
        } catch (Exception e) { onError("Não consegui ler as câmaras"); return; }
        if (lenses.isEmpty()) { onError("Não encontrei uma câmara traseira"); return; }
        hud.switching(true);
        if (texture.isAvailable()) cam.start(texture.getSurfaceTexture());
        hud.invalidate();
    }

    // ---- visor ----

    @Override public void onSurfaceTextureAvailable(SurfaceTexture t, int w, int h) {
        if (resumed && !lenses.isEmpty()) cam.start(t);
    }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture t, int w, int h) {}
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture t) { cam.stop(); return true; }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture t) {}

    private void scaleView() {
        float k = s.appCrop() * (s.loupe ? Settings.LOUPE : 1);
        texture.setScaleX(k);
        texture.setScaleY(k);
    }

    private Bitmap small;
    private final Runnable peakLoop = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            main.postDelayed(this, 90);
            if (!s.peaking || peakBusy || !texture.isAvailable() || texture.getWidth() < 10) return;
            if (small == null) small = Bitmap.createBitmap(360, 480, Bitmap.Config.ARGB_8888);
            texture.getBitmap(small);
            peakBusy = true;
            final int[] px = new int[360 * 480];
            small.getPixels(px, 0, 360, 0, 0, 360, 480);
            peaker.execute(new Runnable() { @Override public void run() {
                int[] o = new int[px.length];
                Peaking.run(px, 360, 480, 0xFFFF5C39, o);
                final Bitmap b = Bitmap.createBitmap(o, 360, 480, Bitmap.Config.ARGB_8888);
                main.post(new Runnable() { @Override public void run() { peakBusy = false; hud.peakBitmap = b; hud.invalidate(); } });
            } });
        }
    };

    // ---- interface ----

    @Override public void onChip(int i) {
        if (hud.busy || lenses.isEmpty()) return;
        onTick();
        Lens before = s.lens;
        boolean was = s.isMacro();
        s.select(i);
        if (s.isMacro() && !was) { peakingBeforeMacro = s.peaking; s.peaking = true; hud.showToast("Macro: aproxima até os contornos acenderem"); }
        else if (!s.isMacro() && was) s.peaking = peakingBeforeMacro;
        cam.cancelFocus();
        if (s.lens != before) { hud.switching(true); cam.configure(); } else onSettings();
        hud.invalidate();
    }

    @Override public void onSettings() { cam.cancelFocus(); cam.update(); scaleView(); hud.invalidate(); }

    @Override public void onToggle(int which) {
        if (hud.busy) return;
        onTick();
        switch (which) {
            case Hud.T_TORCH: s.torch = !s.torch; cam.update(); hud.showToast(s.torch ? "Luz ligada" : "Luz desligada"); break;
            case Hud.T_GRID: s.grid = !s.grid; hud.showToast(s.grid ? "Grelha ligada" : "Grelha desligada"); break;
            case Hud.T_PEAK: s.peaking = !s.peaking; peakingBeforeMacro = s.peaking; hud.showToast(s.peaking ? "Contornos de foco ligados" : "Contornos de foco desligados"); break;
            case Hud.T_LOUPE: s.loupe = !s.loupe; scaleView(); hud.showToast(s.loupe ? "Lupa ligada (só no visor)" : "Lupa desligada"); break;
            case Hud.T_RAW:
                if (s.lens != null && !s.lens.raw && !s.raw) { hud.showToast("Esta lente não dá RAW"); break; }
                s.raw = !s.raw; hud.switching(true); cam.configure();
                hud.showToast(s.raw ? "RAW + JPEG" : "Só JPEG"); break;
            default:
                stopCountdown();
                s.timer = s.timer == 0 ? 3 : s.timer == 3 ? 10 : 0;
                hud.showToast(s.timer == 0 ? "Sem temporizador" : "Temporizador de " + s.timer + " s");
        }
        hud.invalidate();
    }

    @Override public void onTapFocus(float u, float v) {
        if (hud.message != null) {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA))
                    requestPermissions(new String[]{Manifest.permission.CAMERA}, 1);
                else startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null)));
            } else begin();
            return;
        }
        cam.focusAt(u, v);
    }

    @Override public void onShutter() {
        if (countdown > 0) { stopCountdown(); return; }
        if (hud.busy) return;
        if (s.timer > 0) { countdown = s.timer; main.post(count); } else shoot();
    }

    private final Runnable count = new Runnable() {
        @Override public void run() {
            hud.countdown = countdown;
            hud.invalidate();
            if (countdown == 0) { shoot(); return; }
            onTick();
            countdown--;
            main.postDelayed(this, 1000);
        }
    };

    private void stopCountdown() { main.removeCallbacks(count); countdown = 0; hud.countdown = 0; hud.invalidate(); }

    private void shoot() {
        if (cam.capture()) {
            hud.busy = true;
            hud.shot();
            hud.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        }
    }

    @Override public void onThumb() {
        try {
            if (last != null) startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(last, "image/jpeg")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (Exception e) { hud.showToast("Não encontrei uma app de galeria"); }
    }

    @Override public void onDiagnostics() {
        ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE))
                .setPrimaryClip(ClipData.newPlainText("Lente", cam.diagnostics(lenses)));
        hud.showToast("Diagnóstico copiado");
    }

    @Override public void onTick() { hud.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_UP) {
            if (e.getRepeatCount() == 0) onShutter();
            return true;
        }
        return super.onKeyDown(code, e);
    }

    // ---- câmara ----

    @Override public void onReady() { hud.message = null; hud.busy = false; scaleView(); hud.switching(false); }
    @Override public void onLive() { hud.invalidate(); }
    @Override public void onFocusDone(boolean ok) { hud.reticle(ok ? 1 : 2); if (ok) onTick(); }
    @Override public void onCaptureEnd() { hud.busy = rawSaving; hud.invalidate(); }
    @Override public void onError(String m) { hud.busy = false; hud.switching(false); hud.message = null; hud.showToast(m); }

    @Override public void onJpeg(final byte[] data, final float crop, final String name) {
        saver.execute(new Runnable() { @Override public void run() {
            try {
                final Uri u = Saver.jpeg(getApplicationContext(), data, crop, name);
                final Bitmap t = Saver.thumb(data);
                main.post(new Runnable() { @Override public void run() { last = u; hud.thumb = t; hud.invalidate(); } });
            } catch (final Throwable e) { failed(e); }
        } });
    }

    @Override public void onRaw(final Image raw, final CameraCharacteristics c, final CaptureResult r, final int o, final String name) {
        rawSaving = true;   // trocar de lente fecharia o leitor a meio
        saver.execute(new Runnable() { @Override public void run() {
            try { Saver.dng(getApplicationContext(), raw, c, r, o, name); } catch (Throwable e) { failed(e); }
            finally {
                try { raw.close(); } catch (Throwable t) { /* leitor já fechado */ }
                main.post(new Runnable() { @Override public void run() { rawSaving = false; hud.busy = false; hud.invalidate(); } });
            }
        } });
    }

    private void failed(final Throwable e) {
        main.post(new Runnable() { @Override public void run() { cam.log.append("gravar: ").append(e).append('\n'); hud.showToast("Não consegui gravar a foto"); } });
    }
}
