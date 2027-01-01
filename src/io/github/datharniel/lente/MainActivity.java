package io.github.datharniel.lente;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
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
import android.widget.EditText;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity implements Hud.Host, Cam.Listener,
        TextureView.SurfaceTextureListener, SensorEventListener {

    private final Settings s = new Settings();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService saver = Executors.newSingleThreadExecutor();
    private final ExecutorService peaker = Executors.newSingleThreadExecutor();
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private Cam cam;
    private Hud hud;
    private TextureView texture;
    private OrientationEventListener orientation;
    private List<Lens> lenses = new ArrayList<Lens>();
    private Uri last;
    private int savedFlash;
    private boolean micAsked;
    private boolean rawSaving, resumed, asked, peakBusy, peakingBeforeMacro;
    private int countdown;
    private SensorManager sensors;
    private Sensor gravity;
    private boolean joining;
    private double bestSharpness;
    private int bestFrame;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        cam = new Cam(this, s, this);
        RawBurst.clean(this);
        PanoShoot.clean(this);
        SharedPreferences p = getPreferences(MODE_PRIVATE);
        s.grid = p.getBoolean("grid", false);
        s.peaking = p.getBoolean("peaking", false);
        s.raw = p.getBoolean("raw", false);
        s.level = p.getBoolean("level", false);
        s.light = p.getBoolean("flash", false) ? Settings.LIGHT_FLASH : Settings.LIGHT_OFF;
        s.histogram = p.getBoolean("histogram", false);
        s.zebra = p.getBoolean("zebra", false);
        s.stabilize = p.getBoolean("stabilize", true);
        s.sound = p.getBoolean("sound", true);
        s.videoHeight = p.getInt("videoHeight", 2160);
        s.fps = p.getInt("fps", 30);
        savedFlash = s.light;
        for (int i = 0; i < Settings.MAX_MEMORIES && p.contains("mem" + i); i++)
            s.memories.add(new String[]{p.getString("memName" + i, "?"), p.getString("mem" + i, "")});
        sensors = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        gravity = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY);
        if (gravity == null) gravity = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        gyro = sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE);

        FrameLayout root = new FrameLayout(this);
        texture = new TextureView(this);
        texture.setSurfaceTextureListener(this);
        root.addView(texture, new FrameLayout.LayoutParams(1, 1));
        hud = new Hud(this, s, this) ;
        hud.accent = Api.accent(getResources());
        root.addView(hud, new FrameLayout.LayoutParams(-1, -1));
        viewer = new Viewer(this, album);
        viewer.setVisibility(View.GONE);
        root.addView(viewer, new FrameLayout.LayoutParams(-1, -1));
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets i) {
                insetTop = i.getSystemWindowInsetTop(); insetBottom = i.getSystemWindowInsetBottom();
                hud.setInsets(insetTop, insetBottom);
                turnViewer();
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
                if (r != cam.deviceRotation) { cam.deviceRotation = r; hud.setDeviceRotation(r); turnViewer(); }
            }
        };
    }

    private void placeTexture() {
        if (hud.view.width() <= 0) return;
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) texture.getLayoutParams();
        int w = Math.round(hud.view.width()), h = Math.round(hud.view.height()), t = Math.round(hud.view.top), l = Math.round(hud.view.left);
        if (p.width != w || p.height != h || p.topMargin != t || p.leftMargin != l) {
            p.width = w; p.height = h; p.topMargin = t; p.leftMargin = l;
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
        listenLevel();
        checkUpdate();
        if (viewing) openAlbum(); else latest();
    }

    @Override protected void onPause() {
        resumed = false;
        orientation.disable();
        main.removeCallbacks(peakLoop);
        sensors.unregisterListener(this);
        endPano();   // junta o que já houver
        if (tone != null) { tone.release(); tone = null; }
        hud.burst = 0;
        hud.shotProgress = -1;
        stopCountdown();
        hud.busy = false;
        if (s.light == Settings.LIGHT_TORCH) s.light = Settings.LIGHT_OFF;
        main.removeCallbacks(lit);
        screenFlash(false);
        cam.stop();
        SharedPreferences.Editor e = getPreferences(MODE_PRIVATE).edit();
        e.putBoolean("flash", (s.video ? savedFlash : s.light) == Settings.LIGHT_FLASH)
                .putBoolean("stabilize", s.stabilize).putBoolean("sound", s.sound).putInt("videoHeight", s.videoHeight).putInt("fps", s.fps)
                .putBoolean("grid", s.grid).putBoolean("raw", s.raw).putBoolean("level", s.level)
                .putBoolean("histogram", s.histogram).putBoolean("zebra", s.zebra)
                .putBoolean("peaking", s.isMacro() ? peakingBeforeMacro : s.peaking).apply();
        super.onPause();
    }

    @Override protected void onDestroy() { saver.shutdown(); peaker.shutdown(); loader.shutdown(); super.onDestroy(); }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (code != 1) return;   // microfone: sem ele grava-se sem som
        if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) { hud.message = null; if (resumed) begin(); }
        else needPermission();
    }

    private void needPermission() { hud.message = "Toca para dar acesso à câmara"; hud.invalidate(); }

    private void begin() {
        if (viewing) return;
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
        if (resumed && !viewing && !lenses.isEmpty()) cam.start(t);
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
            if (viewing || !(s.peaking || s.zebra || s.histogram) || peakBusy || !texture.isAvailable() || texture.getWidth() < 10) return;
            final int sw = s.video ? 270 : 360;
            if (small == null || small.getWidth() != sw) small = Bitmap.createBitmap(sw, 480, Bitmap.Config.ARGB_8888);
            texture.getBitmap(small);
            peakBusy = true;
            final int[] px = new int[sw * 480];
            small.getPixels(px, 0, sw, 0, 0, sw, 480);
            final boolean peaking = s.peaking, zebra = s.zebra, histogram = s.histogram;
            peaker.execute(new Runnable() { @Override public void run() {
                int[] o = new int[px.length];
                if (peaking) Peaking.run(px, sw, 480, 0xFFFF5C39, o);
                if (zebra) Analysis.zebra(px, sw, o);
                final float[] h = histogram ? Analysis.histogram(px) : null;
                final Bitmap b = peaking || zebra ? Bitmap.createBitmap(o, sw, 480, Bitmap.Config.ARGB_8888) : null;
                main.post(new Runnable() { @Override public void run() { peakBusy = false; hud.peakBitmap = b; hud.histogram = h; hud.invalidate(); } });
            } });
        }
    };

    // ---- interface ----

    @Override public void onChip(int i) {
        if (hud.busy || lenses.isEmpty()) return;
        if (cam.isRecording() && s.chips.get(i).lens != s.lens) { hud.showToast("A macro não se troca a meio da gravação"); return; }
        onTick();
        Lens before = s.lens;
        boolean was = s.isMacro();
        stopCountdown();
        s.select(i);
        changed(before, was);
    }

    private void changed(Lens before, boolean was) {
        if (s.isMacro() && !was) { peakingBeforeMacro = s.peaking; s.peaking = true; hud.showToast("Macro: aproxima até os contornos acenderem"); }
        else if (!s.isMacro() && was) s.peaking = peakingBeforeMacro;
        if (s.frontLens() && s.light == Settings.LIGHT_TORCH) s.light = Settings.LIGHT_OFF;
        if (s.blindSelfie() && s.lens != before) explainBlind();
        cam.cancelFocus();
        if (s.lens != before) { hud.switching(true); cam.configure(); } else onSettings();
        hud.invalidate();
    }

    @Override public void onSettings() { cam.cancelFocus(); cam.update(); scaleView(); hud.invalidate(); }

    @Override public void onToggle(int which) {
        if (hud.busy) return;
        if (cam.isRecording() && (which == Hud.T_FLIP || which == Hud.T_VIDEO || which == Hud.T_QUALITY || which == Hud.T_STABILIZE
                || which == Hud.T_SOUND || which == Hud.T_RAW || which == Hud.T_UPDATE || which == Hud.T_NOW || which == Hud.T_TIMER)) {
            hud.showToast("Só depois de parares de gravar");
            return;
        }
        onTick();
        switch (which) {
            case Hud.T_VIDEO: {
                Lens before = s.lens;
                boolean was = s.isMacro();
                if (!s.video && (s.lens == null || s.lens.videoModes.isEmpty())) { hud.showToast("Esta câmara não dá vídeo"); break; }
                stopCountdown();
                s.setVideo(!s.video);
                modeChanged(before, was);
                break;
            }
            case Hud.T_QUALITY:
                s.nextVideoMode();
                hud.showToast(Settings.videoLabel(s.videoMode()) + " fps");
                hud.switching(true);
                cam.configure();
                break;
            case Hud.T_STABILIZE: s.stabilize = !s.stabilize; cam.update(); hud.showToast(s.stabilize ? "Vídeo estabilizado" : "Sem estabilização"); break;
            case Hud.T_SOUND:
                s.sound = !s.sound;
                if (s.sound && !micAllowed()) askMic();
                hud.showToast(s.sound ? "Vídeo com som" : "Vídeo sem som");
                break;
            case Hud.T_PAUSE: pauseVideo(); break;
            case Hud.T_SAMPLE: hud.sheet = Hud.NONE; onSample(); break;
            case Hud.T_TORCH:
                if (s.video) {
                    if (s.frontLens()) { hud.showToast("A câmara da frente não tem luz"); break; }
                    s.light = s.light == Settings.LIGHT_TORCH ? Settings.LIGHT_OFF : Settings.LIGHT_TORCH;
                    cam.update();
                    hud.showToast(s.light == Settings.LIGHT_TORCH ? "Luz contínua" : "Luz desligada");
                    break;
                }
                s.light = s.frontLens() ? (s.light == Settings.LIGHT_OFF ? Settings.LIGHT_FLASH : Settings.LIGHT_OFF) : (s.light + 1) % 3;
                cam.update();
                hud.showToast(s.light == Settings.LIGHT_OFF ? "Flash desligado" : s.light == Settings.LIGHT_TORCH ? "Luz contínua"
                        : s.frontLens() ? "Flash com o ecrã" : s.mode == Settings.PHOTO ? "Flash ligado" : "O flash só dispara em Foto. Aqui usa a luz contínua");
                break;
            case Hud.T_FLIP: {
                Lens before = s.lens;
                boolean was = s.isMacro();
                stopCountdown();
                if (!s.flip()) break;
                hud.peakBitmap = null;
                changed(before, was);
                break;
            }
            case Hud.T_GRID: s.grid = !s.grid; hud.showToast(s.grid ? "Grelha ligada" : "Grelha desligada"); break;
            case Hud.T_PEAK: s.peaking = !s.peaking; peakingBeforeMacro = s.peaking; hud.showToast(s.peaking ? "Contornos de foco ligados" : "Contornos de foco desligados"); break;
            case Hud.T_LOUPE: s.loupe = !s.loupe; scaleView(); hud.showToast(s.loupe ? "Lupa ligada (só no visor)" : "Lupa desligada"); break;
            case Hud.T_LEVEL: s.level = !s.level; listenLevel(); break;
            case Hud.T_HISTOGRAM: s.histogram = !s.histogram; break;
            case Hud.T_ZEBRA: s.zebra = !s.zebra; if (s.zebra) hud.showToast("As riscas marcam zonas queimadas"); break;
            case Hud.T_NOW: hud.sheet = Hud.NONE; onUpdateNow(); break;
            case Hud.T_UPDATE:
                onUpdateTile();
                break;
            case Hud.T_MARK:
                hud.showToast(s.stackA < 0 ? "Marcas limpas" : s.stackB < 0 ? "Agora foca o ponto mais distante" : s.stackPositions().length + " fotos entre as marcas");
                break;
            case Hud.T_MODE:
                stopCountdown();
                s.mode = (s.mode + 1) % Settings.MODES.length;
                if (cam.modeChanged()) hud.switching(true);
                listenLevel();
                if (s.mode == Settings.STACK) {
                    if (s.lens != null && s.lens.minFocus <= 0) hud.showToast("Esta lente tem foco fixo: a pilha não funciona");
                    else { s.tab = Settings.FOCUS; hud.showToast("Foca o ponto mais próximo e marca o início"); }
                } else hud.showToast(s.mode == Settings.PANO ? "Carrega, roda devagar e carrega para acabar" : s.mode == Settings.CLEAN ? "Junta várias RAW. Num tripé, faz exposições longas" : "Foto normal. Prende o botão para rajada");
                break;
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

    // ---- vídeo ----

    /** Depois de trocar entre foto e vídeo: visor de outro formato e outra sessão. */
    private void modeChanged(Lens before, boolean wasMacro) {
        if (s.video) { savedFlash = s.light == Settings.LIGHT_TORCH ? Settings.LIGHT_OFF : s.light; s.light = Settings.LIGHT_OFF; }
        else s.light = savedFlash;
        hud.sheet = Hud.NONE;
        hud.peakBitmap = null;
        hud.histogram = null;
        hud.relayout(hud.getWidth(), hud.getHeight());
        placeTexture();
        listenLevel();
        changed(before, wasMacro);
        if (s.video && s.sound && !micAllowed() && !micAsked) askMic();
    }

    private boolean micAllowed() { return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED; }
    private void askMic() { micAsked = true; requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 2); }

    private long recordStart, recordBefore;

    private void toggleVideo() {
        if (cam.isRecording()) { cam.stopVideo(); return; }
        boolean audio = s.sound && micAllowed();
        if (!cam.startVideo(audio)) { hud.showToast("Não consegui começar a gravar"); return; }
        if (s.sound && !audio) hud.showToast("Sem acesso ao microfone: grava sem som");
        hud.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        hud.recording = true;
        hud.paused = false;
        hud.sheet = Hud.NONE;
        hud.audio = audio ? 0 : -1;
        recordBefore = 0;
        recordStart = android.os.SystemClock.elapsedRealtime();
        main.removeCallbacks(recordTick);
        main.post(recordTick);
    }

    private void pauseVideo() {
        if (!cam.isRecording() || !cam.pauseVideo(!hud.paused)) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (!hud.paused) recordBefore += now - recordStart; else recordStart = now;
        hud.paused = !hud.paused;
    }

    private final Runnable recordTick = new Runnable() {
        @Override public void run() {
            if (!hud.recording) return;
            hud.recordedMs = recordBefore + (hud.paused ? 0 : android.os.SystemClock.elapsedRealtime() - recordStart);
            if (hud.audio >= 0) hud.audio = Math.max(hud.paused ? 0 : cam.audioLevel(), hud.audio * 0.75f);
            hud.invalidate();
            main.postDelayed(this, 100);
        }
    };

    @Override public void onVideoEnd(final Uri video) {
        hud.recording = false;
        hud.paused = false;
        main.removeCallbacks(recordTick);
        hud.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if (video == null) { hud.showToast("O vídeo ficou vazio, tenta outra vez"); return; }
        final Context app = getApplicationContext();
        saver.execute(new Runnable() { @Override public void run() {
            final Bitmap t = Video.thumb(app, video);
            main.post(new Runnable() { @Override public void run() { last = video; hud.thumb = t; hud.showToast("Vídeo guardado"); } });
        } });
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
        if (pano != null) { finishPano(); return; }
        if (countdown > 0) { stopCountdown(); return; }
        if (hud.busy) {
            if (hud.shotProgress >= 0 && cam.finishRaw()) hud.showToast("Acabo com as que já tenho");
            return;
        }
        if (cam.isRecording()) { toggleVideo(); return; }
        // No tripé, dois segundos para o toque no ecrã deixar de abanar o telemóvel.
        int wait = s.timer > 0 ? s.timer : s.blindSelfie() ? 3 : tripodNow() && cam.canMergeRaw() ? 2 : 0;
        if (wait > 0) { countdown = wait; main.post(count); } else shoot();
    }

    private final Runnable count = new Runnable() {
        @Override public void run() {
            hud.countdown = countdown;
            hud.invalidate();
            if (s.blindSelfie()) beep(countdown == 0 ? android.media.ToneGenerator.TONE_PROP_ACK : android.media.ToneGenerator.TONE_PROP_BEEP);
            if (countdown == 0) { shoot(); return; }
            onTick();
            countdown--;
            main.postDelayed(this, 1000);
        }
    };

    private void stopCountdown() { main.removeCallbacks(count); countdown = 0; hud.countdown = 0; hud.invalidate(); }

    private void screenFlash(boolean on) {
        if (hud.screenFlash == on) return;
        hud.screenFlash = on;
        WindowManager.LayoutParams p = getWindow().getAttributes();
        p.screenBrightness = on ? 1 : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(p);
        hud.invalidate();
    }

    private final Runnable lit = new Runnable() {
        @Override public void run() { hud.busy = false; take(); if (!hud.busy) screenFlash(false); }
    };

    private void shoot() {
        if (s.video) { toggleVideo(); return; }
        if (s.frontLens() && s.light == Settings.LIGHT_FLASH && !joining && s.mode != Settings.PANO) {
            // O ecrã acende e a exposição tem tempo de se adaptar.
            hud.busy = true;
            screenFlash(true);
            main.postDelayed(lit, 750);
        } else take();
    }

    private void take() {
        if (s.mode == Settings.PANO) { startPano(); return; }
        if (s.mode != Settings.PHOTO) {
            if (joining) { hud.showToast("Ainda estou a juntar a anterior"); return; }
            boolean stack = s.mode == Settings.STACK;
            if (stack && s.stackPositions() == null) { hud.showToast("Esta lente tem foco fixo: a pilha não funciona"); return; }
            boolean started = !stack && cam.canMergeRaw() && cam.rawSequence(brightSpots() ? 0.25 : 0.5, tripodNow());
            if (started) lastRaw = null;
            if (started || cam.sequence(stack ? Cam.FOCUS_STACK : Cam.MERGE)) { hud.busy = true; hud.shotProgress = 0; hud.showToast("Segura firme"); hud.invalidate(); }
            return;
        }
        if (cam.capture()) {
            hud.busy = true;
            hud.shot();
            hud.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        }
    }

    @Override public void onBurst(boolean start) {
        if (!start) { cam.stopBurst(); return; }
        if (hud.busy || hud.burst > 0 || s.timer > 0 || !cam.sequence(Cam.BURST)) return;
        hud.busy = true;
        bestSharpness = -1;
        bestFrame = 0;
        hud.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    @Override public void onFrame(int type, final int i, int total, final byte[] data, final float crop, final String name) {
        onTick();
        if (type != Cam.BURST) { hud.shotProgress = (i + 1f) / total; hud.invalidate(); return; }
        hud.burst = i + 1;
        hud.invalidate();
        saver.execute(new Runnable() { @Override public void run() {
            try {
                final Uri u = Saver.jpeg(getApplicationContext(), data, crop, name + (i < 9 ? "_0" : "_") + (i + 1));
                final double sharp = BitmapImg.sharpness(data);
                final Bitmap t = Saver.thumb(data);
                main.post(new Runnable() { @Override public void run() {
                    if (sharp > bestSharpness) { bestSharpness = sharp; bestFrame = i + 1; last = u; hud.thumb = t; hud.invalidate(); }
                } });
            } catch (Throwable e) { failed(e); }
        } });
    }

    @Override public void onPlanned(long[] plan, boolean steady) {
        if (steady) hud.showToast("Tripé: " + plan[2] + " fotos de " + Optics.timeLabel(plan[0]) + ". Toca para acabar antes");
    }

    @Override public void onSequence(final int type, final List<byte[]> frames, final float crop, final String name) {
        hud.shotProgress = -1;
        if (type == Cam.PANO) { endPano(); return; }
        if (type == Cam.BURST) {
            // Depois de tudo gravado, a miniatura abre a mais nítida.
            saver.execute(new Runnable() { @Override public void run() { main.post(new Runnable() { @Override public void run() {
                hud.burst = 0;
                hud.showToast(bestFrame == 0 ? "A rajada falhou" : "A mais nítida é a " + bestFrame + ", está na miniatura");
            } }); } });
            return;
        }
        if (frames.isEmpty()) { hud.showToast("Não consegui tirar as fotos"); return; }
        joining = true;
        hud.joinProgress = 0;
        final Context app = getApplicationContext();
        saver.execute(new Runnable() { @Override public void run() {
            Uri u = null;
            Bitmap t = null;
            boolean whole = false;
            try {
                if (frames.size() > 1) {
                    Fusion.Source src = BitmapImg.source(frames, new BitmapImg.Progress() { @Override public void at(final float p) {
                        main.post(new Runnable() { @Override public void run() { if (joining) { hud.joinProgress = p; hud.invalidate(); } } });
                    } });
                    BitmapImg out = (BitmapImg) (type == Cam.MERGE ? Fusion.average(src) : Fusion.stack(src));
                    u = Saver.merged(app, out.b, frames.get(0), crop, name + (type == Cam.MERGE ? "_LIMPA" : "_PILHA"));
                    whole = true;
                }
            } catch (final Throwable e) { logLater("juntar: " + e); }
            try {
                // Se a junção falhar, não se perde o momento: grava-se a primeira.
                if (u == null) u = Saver.jpeg(app, frames.get(0), crop, name);
                t = Saver.thumb(frames.get(0));
            } catch (Throwable e) { failed(e); }
            final Uri uri = u; final Bitmap thumb = t; final boolean ok = whole; final int n = frames.size();
            main.post(new Runnable() { @Override public void run() {
                joining = false;
                hud.joinProgress = -1;
                if (uri != null) { last = uri; hud.thumb = thumb; hud.showToast(ok ? n + " fotos juntas numa" : "Não consegui juntar, gravei a primeira"); }
                hud.invalidate();
            } });
        } });
    }

    /** O conjunto da última Limpa, para se poder partilhar uma amostra. */
    private RawBurst lastRaw;

    /** Há luzes a rebentar no visor? Então vale a pena guardar mais folga. */
    private boolean brightSpots() {
        if (!texture.isAvailable()) return false;
        Bitmap b = Bitmap.createBitmap(90, 120, Bitmap.Config.ARGB_8888);
        texture.getBitmap(b);
        int[] px = new int[90 * 120];
        b.getPixels(px, 0, 90, 0, 0, 90, 120);
        int n = 0;
        for (int c : px) if (Math.max((c >> 16) & 255, Math.max((c >> 8) & 255, c & 255)) >= 248) n++;
        return n > px.length / 250;
    }

    @Override public void onRawBurst(final RawBurst b) {
        hud.shotProgress = -1;
        joining = true;
        hud.joinProgress = 0;
        final boolean dng = s.raw;
        final Context app = getApplicationContext();
        saver.execute(new Runnable() { @Override public void run() {
            final StringBuilder log = new StringBuilder();
            RawJob.Done d = null;
            Uri plain = null;
            Bitmap t = null;
            try {
                d = RawJob.run(app, b, dng, new BitmapImg.Progress() { @Override public void at(final float p) {
                    main.post(new Runnable() { @Override public void run() { if (joining) { hud.joinProgress = p; hud.invalidate(); } } });
                } }, log);
            } catch (Throwable e) {
                log.append("raw: ").append(RawJob.explain(e));
                b.close();
                // Se o motor falhar, fica a foto normal: não se perde o momento.
                if (b.jpeg != null) try { plain = Saver.jpeg(app, b.jpeg, b.crop, b.name); t = Saver.thumb(b.jpeg); } catch (Throwable x) { failed(x); }
            }
            final RawJob.Done done = d;
            final Uri uri = d != null ? d.uri : plain;
            final Bitmap thumb = d != null ? d.thumb : t;
            main.post(new Runnable() { @Override public void run() {
                cam.log.append(log);
                joining = false;
                hud.joinProgress = -1;
                if (b.meta != null) lastRaw = b;
                if (uri != null) { last = uri; hud.thumb = thumb; hud.showToast(done != null ? done.frames + " fotos RAW juntas" : "O RAW falhou, gravei a foto normal"); }
                else hud.showToast("Não consegui tirar as fotos");
                if (done == null) report("O motor RAW falhou");
                hud.invalidate();
            } });
        } });
    }

    /** Mostra o problema e deixa copiá-lo para uma mensagem. */
    private void report(String title) {
        if (!resumed) return;
        final String text = cam.diagnostics(lenses);
        int n = cam.log.length();
        new AlertDialog.Builder(this).setTitle(title).setMessage(cam.log.substring(Math.max(0, n - 900)))
                .setNegativeButton("Fechar", null)
                .setPositiveButton("Copiar tudo", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Lente", text));
                        hud.showToast("Copiado: cola na conversa");
                    }
                }).show();
    }

    @Override public void onSample() {
        final RawBurst b = lastRaw;
        if (b == null || joining) { 
            new AlertDialog.Builder(this).setTitle("Amostra RAW").setMessage(joining ? "A foto ainda está a ser junta. Espera que o anel à volta da miniatura acabe e tenta outra vez."
                    : "Primeiro tira uma foto no modo Limpa e espera que acabe. Depois volta aqui, sem fechar a app.").setPositiveButton("Está bem", null).show();
            return;
        }
        hud.showToast("A preparar a amostra…");
        final String diag = cam.diagnostics(lenses);
        final Context app = getApplicationContext();
        saver.execute(new Runnable() { @Override public void run() {
            try {
                final Uri u = RawJob.sample(app, b, diag);
                android.os.ParcelFileDescriptor f = app.getContentResolver().openFileDescriptor(u, "r");
                if (f == null || f.getStatSize() <= 0) throw new java.io.IOException("o ficheiro ficou vazio");
                final String size = Optics.comma(f.getStatSize() / 1048576f, 1) + " MB";
                f.close();
                main.post(new Runnable() { @Override public void run() {
                    if (!resumed) return;
                    new AlertDialog.Builder(MainActivity.this).setTitle("Amostra pronta")
                            .setMessage("Está em Transferências (Download), na pasta Lente:\n\n" + b.name + "_amostra.zip\n" + size)
                            .setPositiveButton("Partilhar", new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int w) {
                                Intent i = new Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                i.setClipData(ClipData.newRawUri("Amostra RAW", u));
                                open(Intent.createChooser(i, "Enviar amostra RAW"));
                            } })
                            .setNeutralButton("Abrir Transferências", new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int w) {
                                open(new Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS));
                            } })
                            .setNegativeButton("Fechar", null).show();
                } });
            } catch (final Throwable e) { main.post(new Runnable() { @Override public void run() { cam.log.append("amostra: ").append(RawJob.explain(e)); report("A amostra falhou"); } }); }
        } });
    }

    private void open(Intent i) { try { startActivity(i); } catch (Exception e) { hud.showToast("Não encontrei uma app para isto"); } }

    private void logLater(final String t) { main.post(new Runnable() { @Override public void run() { cam.log.append(t).append('\n'); } }); }

    // ---- memórias ----

    @Override public void onMemory(int i) {
        if (hud.busy || lenses.isEmpty()) return;
        if (cam.isRecording()) { hud.showToast("Só depois de parares de gravar"); return; }
        Lens before = s.lens;
        boolean was = s.isMacro(), video = s.video;
        if (!s.restore(s.memories.get(i)[1])) { hud.showToast("Esta memória é de outra lente"); return; }
        onTick();
        listenLevel();
        if (s.video != video) modeChanged(before, was); else { changed(before, was); if (s.lens == before && cam.modeChanged()) hud.switching(true); }
        hud.showToast(s.memories.get(i)[0]);
    }

    @Override public void onSaveMemory() { if (s.lens != null) nameMemory(-1, s.save()); }

    @Override public void onEditMemory(final int i) {
        new AlertDialog.Builder(this).setTitle(s.memories.get(i)[0])
                .setItems(new String[]{"Mudar o nome", "Substituir pelo atual", "Apagar"}, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which == 0) nameMemory(i, s.memories.get(i)[1]);
                        else {
                            if (which == 1) s.memories.get(i)[1] = s.save(); else s.memories.remove(i);
                            storeMemories();
                        }
                    }
                }).show();
    }

    private void nameMemory(final int i, final String data) {
        final EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setHint("Flores, lua, concerto…");
        if (i >= 0) { e.setText(s.memories.get(i)[0]); e.selectAll(); }
        FrameLayout box = new FrameLayout(this);
        int m = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(m, m / 2, m, 0);
        box.addView(e);
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Nome da memória").setView(box).setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface di, int w) {
                        String n = e.getText().toString().trim();
                        if (n.isEmpty()) n = "Memória " + (s.memories.size() + (i < 0 ? 1 : 0));
                        if (i >= 0) s.memories.get(i)[0] = n; else s.memories.add(new String[]{n, data});
                        storeMemories();
                        hud.showToast("Guardada: " + n);
                    }
                }).create();
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
        e.requestFocus();
    }

    private void storeMemories() {
        SharedPreferences.Editor e = getPreferences(MODE_PRIVATE).edit();
        for (int i = 0; i < Settings.MAX_MEMORIES; i++) {
            if (i < s.memories.size()) e.putString("memName" + i, s.memories.get(i)[0]).putString("mem" + i, s.memories.get(i)[1]);
            else e.remove("memName" + i).remove("mem" + i);
        }
        e.apply();
        hud.invalidate();
    }

    // ---- nível ----

    private void listenLevel() {
        sensors.unregisterListener(this);
        shake = 1;
        steadyAt = 0;
        hud.tripod = false;
        if (gyro != null && resumed && s.mode == Settings.CLEAN && !s.video) sensors.registerListener(this, gyro, SensorManager.SENSOR_DELAY_GAME);
        if (s.level && gravity != null && resumed) sensors.registerListener(this, gravity, SensorManager.SENSOR_DELAY_UI);
    }

    private final float[] g = new float[3];
    @Override public void onAccuracyChanged(Sensor sensor, int a) {}
    private Sensor gyro;
    /** Rotação recente (rad/s, com memória curta) e último instante em que o telemóvel esteve parado. */
    private float shake = 1;
    private long steadyAt;

    /** Parado há pouco (o toque no botão abana sempre um bocadinho) e com falta de luz. */
    private boolean tripodNow() {
        return s.mode == Settings.CLEAN && !s.video && s.expAuto && s.light != Settings.LIGHT_TORCH && steadyAt > 0
                && android.os.SystemClock.uptimeMillis() - steadyAt < 1200 && Optics.dim(s.liveTimeNs, s.liveIso);
    }

    @Override public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() == Sensor.TYPE_GYROSCOPE) {
            float w = (float) Math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]);
            // Sobe logo com um abanão e desce devagar: só um segundo e tal de sossego conta como parado.
            shake = w > shake ? w : shake * 0.965f + w * 0.035f;
            if (shake < 0.012f) steadyAt = android.os.SystemClock.uptimeMillis();
            boolean t = tripodNow();
            if (t != hud.tripod) { hud.tripod = t; hud.invalidate(); }
            return;
        }
        for (int i = 0; i < 3; i++) g[i] += (e.values[i] - g[i]) * 0.35f;
        hud.flat = Math.abs(g[2]) > (hud.flat ? 8.2f : 8.8f);
        hud.flatX = g[0] / 9.81f;
        hud.flatY = g[1] / 9.81f;
        hud.roll = (float) Math.toDegrees(Math.atan2(g[0], g[1]));
        hud.invalidate();
    }

    // ---- versão nova ----

    /** A atividade visível, ou null. */
    static MainActivity current;
    private java.io.File ready;
    private boolean updating, wantsUpdate;

    private void checkUpdate() {
        final SharedPreferences p = getPreferences(MODE_PRIVATE);
        hud.autoUpdate = p.getBoolean("autoUpdate", true) && Updates.allowed(this);
        showUpdate(p.getString("latest", null));
        if (UpdateReceiver.pending != null) {
            final Intent ask = UpdateReceiver.pending;
            UpdateReceiver.pending = null;
            new AlertDialog.Builder(this).setTitle("Atualização pronta").setMessage("O Android precisa que confirmes a instalação da versão nova.")
                    .setNegativeButton("Depois", null)
                    .setPositiveButton("Instalar", new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int w) { open(ask); } }).show();
            return;
        }
        if (wantsUpdate) {   // volta das definições, onde se autoriza a instalação
            wantsUpdate = false;
            if (Updates.allowed(this)) onUpdateNow(); else hud.showToast("Sem essa autorização não consigo atualizar");
            return;
        }
        if (Math.abs(System.currentTimeMillis() - p.getLong("latestAt", 0)) < 20 * 60000L) { prepareUpdate(false); return; }
        new Thread("versao") { @Override public void run() {
            try {
                final String v = Updates.latest();
                p.edit().putLong("latestAt", System.currentTimeMillis()).putString("latest", v).apply();
                main.post(new Runnable() { @Override public void run() {
                    boolean had = hud.update != null;
                    showUpdate(v);
                    if (hud.update != null && !had) hud.showToast("Há uma versão nova: a " + v);
                    prepareUpdate(false);
                } });
            } catch (Throwable e) { /* sem rede: tenta-se da próxima */ }
        } }.start();
    }

    /** Procura agora mesmo e instala logo, sem esperar que se saia da app. */
    private void onUpdateNow() {
        if (updating) { hud.showToast("Já estou a atualizar"); return; }
        if (joining || hud.busy) { hud.showToast("Espera que a foto acabe"); return; }
        if (!Updates.allowed(this)) { askInstallPermission(); return; }
        updating = true;
        hud.showToast("A procurar uma versão nova…");
        final SharedPreferences p = getPreferences(MODE_PRIVATE);
        new Thread("versao") { @Override public void run() {
            String v = null;
            try {
                v = Updates.latest();
                p.edit().putLong("latestAt", System.currentTimeMillis()).putString("latest", v).apply();
            } catch (final Throwable e) { main.post(new Runnable() { @Override public void run() { cam.log.append("atualizar: ").append(e).append('\n'); } }); }
            final String found = v;
            main.post(new Runnable() { @Override public void run() {
                updating = false;
                if (found == null) { hud.showToast("Não consegui ver: há ligação à internet?"); return; }
                showUpdate(found);
                if (hud.update == null) hud.showToast("Já tens a última versão, a " + Updates.version(MainActivity.this));
                else updateNow();
            } });
        } }.start();
    }

    private void askInstallPermission() {
        new AlertDialog.Builder(this).setTitle("Autorizar atualizações")
                .setMessage("Para a Lente se poder atualizar, o Android pede uma autorização. No ecrã seguinte, liga \"Permitir desta origem\" e volta atrás.")
                .setNegativeButton("Agora não", null)
                .setPositiveButton("Continuar", new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int w) {
                    wantsUpdate = true;
                    getPreferences(MODE_PRIVATE).edit().putBoolean("autoUpdate", true).apply();
                    try { startActivity(new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES", Uri.fromParts("package", getPackageName(), null))); }
                    catch (Exception e) { wantsUpdate = false; hud.showToast("Não consegui abrir as definições"); }
                } }).show();
    }

    private void showUpdate(String v) {
        hud.update = v != null && Optics.newer(v, Updates.version(this)) ? v : null;
        hud.invalidate();
    }

    /** No automático só descarrega; instala-se quando a pessoa sair da app (onStop). */
    private void prepareUpdate(final boolean now) {
        if (hud.update == null || updating || !(now || hud.autoUpdate)) return;
        updating = true;
        final Context app = getApplicationContext();
        final String version = hud.update;
        new Thread("atualizar") { @Override public void run() {
            java.io.File f = null;
            String error = null;
            try { f = Updates.download(app, version); } catch (Throwable e) { error = String.valueOf(e.getMessage()); }
            final java.io.File file = f;
            final String why = error;
            main.post(new Runnable() { @Override public void run() {
                updating = false;
                ready = file;
                if (!now) return;
                if (file == null) updateFailed(why); else installReady();
            } });
        } }.start();
    }

    private void installReady() {
        if (ready == null) return;
        final java.io.File f = ready;
        ready = null;
        final Context app = getApplicationContext();
        // Na fila das fotos: instalar fecha a app, e antes disso tem de estar tudo gravado.
        saver.execute(new Runnable() { @Override public void run() {
            try { Updates.install(app, f); } catch (final Throwable e) {
                main.post(new Runnable() { @Override public void run() { updateFailed(String.valueOf(e.getMessage())); } });
            }
        } });
    }

    private void updateNow() {
        android.widget.Toast.makeText(this, "A Lente vai fechar para passar à " + hud.update + ". Volta a abri-la daqui a uns segundos.", android.widget.Toast.LENGTH_LONG).show();
        if (ready != null) installReady(); else prepareUpdate(true);
    }

    void updateCancelled() { hud.showToast("Atualização cancelada"); }

    void updateFailed(String why) {
        cam.log.append("atualizar: ").append(why).append('\n');
        report("A atualização falhou");
    }

    private void onUpdateTile() {
        if (!Updates.allowed(this)) { askInstallPermission(); return; }
        hud.autoUpdate = !hud.autoUpdate;
        getPreferences(MODE_PRIVATE).edit().putBoolean("autoUpdate", hud.autoUpdate).apply();
        hud.showToast(hud.autoUpdate ? "Instala as versões novas quando saíres da app" : "Atualizações automáticas desligadas");
        if (hud.autoUpdate) prepareUpdate(false);
    }

    @Override protected void onStart() { super.onStart(); current = this; }

    @Override protected void onStop() {
        if (current == this) current = null;
        if (hud.autoUpdate && !joining && !wantsUpdate) installReady();
        super.onStop();
    }

    @Override public void onBackPressed() {
        if (viewing) { closeAlbum(); return; }
        if (hud.sheet != Hud.NONE) { hud.sheet = Hud.NONE; hud.invalidate(); } else super.onBackPressed();
    }

    // ---- panorâmicas ----

    private PanoShoot pano;

    private void startPano() {
        if (joining) { hud.showToast("Ainda estou a juntar a anterior"); return; }
        if (PanoShoot.sensor(sensors) == null) { hud.showToast("Este telemóvel não tem giroscópio"); return; }
        if (s.appCrop() > 1.01f) { s.zoom = s.lens.ratio; onSettings(); }   // a panorâmica usa a lente inteira
        Panorama.Camera c = cam.startPano();
        if (c == null) return;
        hud.busy = true;
        hud.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        pano = new PanoShoot(cam, hud, texture, sensors, c, new Runnable() { @Override public void run() { finishPano(); } });
    }

    @Override public void onPano(byte[] data, long time) { if (pano != null) pano.add(getApplicationContext(), data, time, saver); }

    private void finishPano() {
        if (pano == null) return;
        hud.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        pano.stop();
        cam.stopPano();
    }

    private void endPano() {
        final PanoShoot p = pano;
        if (p == null) return;
        pano = null;
        p.release();
        hud.invalidate();
        if (p.count() < 2) {
            saver.execute(new Runnable() { @Override public void run() { p.drop(); } });
            hud.showToast("Roda um bocado antes de acabares");
            return;
        }
        joining = true;
        hud.joinProgress = 0;
        final Context app = getApplicationContext();
        saver.execute(new Runnable() { @Override public void run() {
            final StringBuilder log = new StringBuilder();
            PanoShoot.Done d = null;
            try {
                d = p.join(app, new BitmapImg.Progress() { @Override public void at(final float v) {
                    main.post(new Runnable() { @Override public void run() { if (joining) { hud.joinProgress = v; hud.invalidate(); } } });
                } }, log);
            } catch (Throwable e) { log.append("panorâmica: ").append(RawJob.explain(e)); }
            final PanoShoot.Done done = d;
            main.post(new Runnable() { @Override public void run() {
                cam.log.append(log);
                joining = false;
                hud.joinProgress = -1;
                boolean ok = done != null && done.uri != null;
                if (ok) { last = done.uri; hud.thumb = done.thumb; }
                hud.showToast(!ok ? "A panorâmica falhou" : done.whole ? "Panorâmica de " + done.degrees + "°, " + done.frames + " fotos" : "Não consegui juntar, gravei as " + done.frames + " fotos");
                if (!ok || !done.whole) report("A panorâmica falhou");
                hud.invalidate();
            } });
        } });
    }

    // ---- selfie com a câmara de trás ----

    private android.media.ToneGenerator tone;

    private void beep(int type) {
        try {
            if (tone == null) tone = new android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 90);
            tone.startTone(type, 150);
        } catch (RuntimeException e) { /* sem som */ }
    }

    @Override public void onFaces(int n) {
        if (resumed && s.blindSelfie() && n > 0 && countdown == 0 && !hud.busy) beep(n == 1 ? android.media.ToneGenerator.TONE_PROP_BEEP : android.media.ToneGenerator.TONE_PROP_BEEP2);
    }

    private void explainBlind() {
        SharedPreferences p = getPreferences(MODE_PRIVATE);
        if (p.getBoolean("blindHelp", false)) { hud.showToast("Vira o telemóvel e carrega no volume"); return; }
        p.edit().putBoolean("blindHelp", true).apply();
        new AlertDialog.Builder(this).setTitle("Selfie ,5").setMessage("A câmara da frente não tem ,5, por isso esta selfie usa a ultra grande angular de trás.\n\nVira o telemóvel ao contrário. Apita quando vê a tua cara. Carrega numa tecla de volume: conta três apitos e dispara.")
                .setPositiveButton("Está bem", null).show();
    }

    // ---- fotos anteriores ----

    private Viewer viewer;
    private boolean viewing;
    private int insetTop, insetBottom;
    private List<Gallery.Item> items = new ArrayList<Gallery.Item>();
    private int albumRun;

    /** A miniatura mostra sempre a última foto da app, mesmo depois de a fechar. */
    private void latest() {
        final Uri before = last;
        final Context app = getApplicationContext();
        loader.execute(new Runnable() { @Override public void run() {
            List<Gallery.Item> one = Gallery.list(app, 1);
            final Gallery.Item i = one.isEmpty() ? null : one.get(0);
            Bitmap b = null;
            if (i != null) try { b = Gallery.load(app, i, 256, 190).base; } catch (Throwable e) { /* fica sem miniatura */ }
            final Bitmap t = b;
            main.post(new Runnable() { @Override public void run() {
                if (joining || hud.busy || last != before) return;   // já há uma mais nova
                last = i == null ? null : i.uri;
                hud.thumb = t;
                hud.invalidate();
            } });
        } });
    }

    @Override public void onThumb() {
        if (hud.busy || countdown > 0) return;
        openAlbum();
    }

    private void openAlbum() {
        final Context app = getApplicationContext();
        final Uri keep = viewing && viewer.index < items.size() ? items.get(viewer.index).uri : last;
        final int run = ++albumRun;
        loader.execute(new Runnable() { @Override public void run() {
            final List<Gallery.Item> found = Gallery.list(app, 0);
            final List<Viewer.Entry> entries = new ArrayList<Viewer.Entry>();
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("d MMM yyyy, HH:mm", new java.util.Locale("pt", "PT"));
            int at = 0;
            for (Gallery.Item i : found) {
                if (i.uri.equals(keep)) at = entries.size();
                entries.add(new Viewer.Entry(f.format(new java.util.Date(i.date)), i.video));
            }
            final int index = at;
            main.post(new Runnable() { @Override public void run() {
                if (run != albumRun || !resumed || hud.busy) return;
                if (found.isEmpty()) {
                    if (viewing) closeAlbum();
                    else if (joining) hud.showToast("A foto ainda está a ser junta");
                    else openGalleryApp();
                    return;
                }
                items = found;
                if (!viewing) {
                    viewing = true;
                    cam.stop();
                    turnViewer();
                    viewer.setVisibility(View.VISIBLE);
                }
                viewer.show(entries, index);
            } });
        } });
    }

    private void closeAlbum() {
        if (!viewing) return;
        viewing = false;
        albumRun++;
        viewer.setVisibility(View.GONE);
        viewer.show(new ArrayList<Viewer.Entry>(), 0);
        items = new ArrayList<Gallery.Item>();
        if (!resumed) return;
        latest();
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) begin();
    }

    private void openGalleryApp() {
        try { startActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { hud.showToast("Ainda não há fotos da Lente"); }
    }

    /** Com o telemóvel deitado, as fotos aproveitam o ecrã ao comprido. */
    private void turnViewer() {
        int r = cam.deviceRotation, w = hud.getWidth(), h = hud.getHeight();
        if (viewer == null || w == 0 || h == 0) return;
        boolean wide = r % 180 != 0;
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) viewer.getLayoutParams();
        p.width = wide ? h : w; p.height = wide ? w : h;
        p.gravity = android.view.Gravity.CENTER;
        viewer.setLayoutParams(p);
        viewer.setRotation(wide ? -r : 0);
        int edge = Math.round(8 * getResources().getDisplayMetrics().density);
        if (wide) viewer.setInsets(edge, edge, Math.max(insetTop, insetBottom)); else viewer.setInsets(insetTop, insetBottom, 0);
    }

    private final Viewer.Host album = new Viewer.Host() {
        @Override public void onLoad(final int i) {
            final Gallery.Item it = items.get(i);
            final Viewer.Entry e = viewer.all.get(i);
            final Context app = getApplicationContext();
            final int side = Math.max(hud.getWidth(), hud.getHeight());
            loader.execute(new Runnable() { @Override public void run() {
                Viewer.Page p = null;
                try { p = Gallery.load(app, it, side, 700); } catch (Throwable x) { /* mostra que falhou */ }
                final Viewer.Page page = p;
                main.post(new Runnable() { @Override public void run() {
                    if (!e.asked) return;   // já ficou para trás
                    e.page = page;
                    e.failed = page == null;
                    viewer.invalidate();
                } });
            } });
        }

        @Override public void onDetail(final int i, final int l, final int t, final int r, final int b, final int sample) {
            final Gallery.Item it = items.get(i);
            final Viewer.Page page = viewer.all.get(i).page;
            final Context app = getApplicationContext();
            loader.execute(new Runnable() { @Override public void run() {
                try {
                    final Bitmap d = Gallery.region(app, it, page, new android.graphics.Rect(l, t, r, b), sample);
                    main.post(new Runnable() { @Override public void run() { page.detail = d; page.area.set(l, t, r, b); viewer.invalidate(); } });
                } catch (Throwable e) { /* fica a versão reduzida */ }
            } });
        }

        @Override public void onShare(int i) {
            Gallery.Item it = items.get(i);
            Intent x = new Intent(Intent.ACTION_SEND).setType(it.type).putExtra(Intent.EXTRA_STREAM, it.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            x.setClipData(ClipData.newRawUri(it.name, it.uri));
            open(Intent.createChooser(x, null));
        }

        @Override public void onRemove(final int i) {
            final Gallery.Item it = items.get(i);
            final Uri raw = Gallery.raw(MainActivity.this, it);
            new AlertDialog.Builder(MainActivity.this).setTitle(it.video ? "Apagar este vídeo?" : "Apagar esta foto?")
                    .setMessage((Gallery.hasTrash() ? "Vai para o lixo do telemóvel, de onde ainda se recupera durante 30 dias." : "Não dá para recuperar.") + (raw != null ? " O RAW desta foto vai junto." : ""))
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Apagar", new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int w) {
                        int at = items.indexOf(it);
                        if (at < 0) return;
                        if (!Gallery.remove(MainActivity.this, it.uri)) { android.widget.Toast.makeText(MainActivity.this, "Não consegui apagar. Tenta pela galeria.", android.widget.Toast.LENGTH_LONG).show(); return; }
                        if (raw != null) Gallery.remove(MainActivity.this, raw);
                        items.remove(at);
                        viewer.removed(at);
                        if (items.isEmpty()) closeAlbum();
                    } }).show();
        }

        @Override public void onOpen(int i) {
            Gallery.Item it = items.get(i);
            open(new Intent(Intent.ACTION_VIEW).setDataAndType(it.uri, it.type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        }

        @Override public void onClose() { closeAlbum(); }
    };

    @Override public void onDiagnostics() {
        ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE))
                .setPrimaryClip(ClipData.newPlainText("Lente", cam.diagnostics(lenses)));
        hud.showToast("Diagnóstico copiado");
    }

    @Override public void onTick() { hud.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (!viewing && (code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_UP)) {
            if (e.getRepeatCount() == 0) onShutter();
            return true;
        }
        return super.onKeyDown(code, e);
    }

    // ---- câmara ----

    @Override public void onReady() { hud.message = null; hud.busy = false; scaleView(); hud.switching(false); }
    @Override public void onLive() { hud.invalidate(); }
    @Override public void onFocusDone(boolean ok) { hud.reticle(ok ? 1 : 2); if (ok) onTick(); }
    @Override public void onCaptureEnd() { screenFlash(false); hud.busy = rawSaving; hud.invalidate(); }
    @Override public void onError(String m) { endPano(); screenFlash(false); hud.busy = false; hud.switching(false); hud.message = null; hud.showToast(m); }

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
