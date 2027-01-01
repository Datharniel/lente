package io.github.datharniel.lente;

import java.util.ArrayList;
import java.util.List;

/** Estado da app: o que está escolhido. O Hud desenha-o, a Cam aplica-o. */
final class Settings {
    static final int FOCUS = 0, ZOOM = 1, TIME = 2, ISO = 3, EV = 4, WB = 5, FX = 6;
    static final String[] TABS = {"Foco", "Zoom", "Tempo", "ISO", "EV", "Cor", "Efeito"};
    static final String[] WB_NAMES = {"Auto", "Tungsténio", "Fluorescente", "Sol", "Nublado", "Sombra"};
    /** Valores CONTROL_AWB_MODE correspondentes. */
    static final int[] WB_MODES = {1, 2, 3, 5, 6, 8};

    static final class Chip {
        final String label; final Lens lens; final float zoom; final boolean macro;
        Chip(String label, Lens lens, float zoom, boolean macro) {
            this.label = label; this.lens = lens; this.zoom = zoom; this.macro = macro;
        }
    }

    final List<Chip> chips = new ArrayList<Chip>();
    static final float LOUPE = 2.5f;

    int chip = -1;
    Lens lens;
    int tab = FOCUS;

    boolean focusAuto = true;
    float focusPos;
    float zoom = 1;
    boolean expAuto = true;
    long timeNs = 10000000L;
    int iso = 100;
    int ev;
    int wb;

    boolean grid, peaking, loupe, raw, level, histogram, zebra;

    static final int LIGHT_OFF = 0, LIGHT_FLASH = 1, LIGHT_TORCH = 2;
    int light = LIGHT_OFF;

    /** Câmara da frente em uso. */
    boolean front;
    private final List<Lens> all = new ArrayList<Lens>();
    private int backChip = -1;

    /** Modo de vídeo. */
    boolean video, stabilize = true, sound = true;
    int videoHeight = 2160, fps = 30;
    static final int NORMAL = 0, SLOW = 1, LAPSE = 2;
    static final int[] SPEEDS = {5, 15, 30, 60, 120};
    /** Tipo de vídeo, e quantas vezes mais depressa passa o time-lapse. */
    int clip, speed = 30, fastHeight = 1080, fastFps = 120;
    boolean tenBit;

    /** Formato das fotos: 0 = 4:3, 1 = 16:9, 2 = quadrado. */
    int aspect;
    boolean location;
    /** Efeito escolhido (índice em Effects.ALL), e se a foto sem ele também se guarda. */
    int fx;
    boolean keepPlain = true;
    Effects.Fx effect() { return video || fx <= 0 || fx >= Effects.ALL.length ? null : Effects.ALL[fx]; }
    static final String[] ASPECTS = {"4:3", "16:9", "1:1"};
    /** Lado comprido a dividir pelo curto; 0 = a foto inteira. */
    float ratio() { return aspect == 1 ? 16 / 9f : aspect == 2 ? 1 : 0; }

    boolean canSlow() { return lens != null && !lens.fastModes.isEmpty(); }
    /** Este vídeo leva som? */
    boolean withSound() { return sound && clip == NORMAL; }

    void setVideo(boolean on) {
        if (video == on) return;
        video = on;
        refill(front || clip == SLOW);
    }

    /** Vídeo normal, lento ou acelerado. */
    void setClip(int to) {
        if (to == SLOW && !canSlow()) return;
        boolean slow = clip == SLOW;
        clip = to;
        if (video && slow != (clip == SLOW)) refill(true);
        timeNs = Math.max(lens.timeMin, Math.min(timeMax(), timeNs));
    }

    /** Outra lista de lentes. Quando as posições mudam, mantém-se a mesma ampliação e não a mesma posição. */
    private void refill(boolean moved) {
        String label = chip >= 0 && chip < chips.size() ? chips.get(chip).label : "";
        if (moved) chip = -1;
        fill();
        if (moved) for (int i = 0; i < chips.size(); i++) if (chips.get(i).label.equals(label)) select(i);
    }

    /** O modo de vídeo escolhido, ou o mais parecido que a câmara tenha. */
    int[] videoMode() {
        if (clip == SLOW && canSlow()) {
            int[] pick = lens.fastModes.get(0);
            for (int[] m : lens.fastModes) if (m[1] == fastHeight && m[2] == fastFps) pick = m;
            return pick;
        }
        int[] best = null;
        int score = Integer.MAX_VALUE;
        if (lens != null) for (int[] m : lens.videoModes) {
            int k = (m[1] == videoHeight ? 0 : 1000) + Math.abs(m[2] - (clip == LAPSE ? 30 : fps));
            if (k < score) { score = k; best = m; }
        }
        return best;
    }

    void setVideoMode(int[] m) {
        if (clip == SLOW) { fastHeight = m[1]; fastFps = m[2]; } else { videoHeight = m[1]; if (clip == NORMAL) fps = m[2]; }
        timeNs = Math.max(lens.timeMin, Math.min(timeMax(), timeNs));
    }

    /** O botão da qualidade, em duas linhas. */
    String[] videoButton() {
        int[] m = videoMode();
        if (m == null) return null;
        String size = m[1] >= 2160 ? "4K" : String.valueOf(m[1]);
        return clip == SLOW ? new String[]{"Lenta", m[2] + " fps"} : clip == LAPSE ? new String[]{speed + "×", size} : new String[]{size, m[2] + " fps"};
    }

    static String videoLabel(int[] m) { return m == null ? "" : (m[1] >= 2160 ? "4K" : m[1] + "p") + " " + m[2]; }

    /** Em vídeo, a exposição não pode durar mais do que uma imagem. */
    long timeMax() {
        int[] m = video ? videoMode() : null;
        return m == null ? lens.timeMax : Math.max(lens.timeMin + 1, Math.min(lens.timeMax, 1000000000L / m[2]));
    }

    static final int PHOTO = 0, CLEAN = 1, STACK = 2, PANO = 3, TRAIL = 4, STARS = 5, PORTRAIT = 6, DOUBLE = 7;
    static final String[] MODES = {"Foto", "Limpa", "Pilha", "Pano", "Arrasto", "Estrelas", "Retrato", "Dupla"};
    /** Ordem em que aparecem no painel. */
    static final int[] ORDER = {PHOTO, PORTRAIT, CLEAN, PANO, STACK, TRAIL, STARS, DOUBLE};
    /** Modos que juntam fotos do sensor, quando a lente as dá. */
    boolean wantsRaw() { return mode == CLEAN || mode == STACK || mode == STARS || mode == PORTRAIT; }
    int mode = PHOTO;

    /** Porque é que este modo não dá nesta lente, ou null se der. */
    String modeProblem(int m) {
        if (lens == null) return null;
        if (m == STACK && lens.minFocus <= 0) return "Esta lente tem foco fixo: a pilha não funciona";
        if (m == STARS && !(lens.raw && lens.manualExposure)) return "Esta lente não dá RAW, e as estrelas precisam dele";
        if (m == STARS && lens.timeMax < 400000000L) return "Esta lente não faz exposições longas";
        return null;
    }
    /** Limites marcados para a pilha, -1 = por marcar. */
    float stackA = -1, stackB = -1;
    static final int MAX_STACK = 15, MAX_MEMORIES = 9;

    /** Conjuntos guardados: {nome, dados}. */
    final List<String[]> memories = new ArrayList<String[]>();
    int timer;
    /** O zoom está a ser feito pelo sistema, e não por recorte na app. */
    boolean systemZoom = true;

    /** Valores que a câmara está a usar no automático. */
    float liveFocusPos;
    long liveTimeNs = 10000000L;
    int liveIso = 100;

    void build(List<Lens> lenses) {
        all.clear();
        all.addAll(lenses);
        fill();
    }

    boolean hasFront() { for (Lens l : all) if (l.front) return true; return false; }

    /** Troca entre trás e frente; de volta a trás, volta à lente que lá estava. */
    boolean flip() {
        if (!front && !hasFront()) return false;
        if (!front) backChip = chip;
        front = !front;
        chip = front ? -1 : backChip;
        fill();
        return true;
    }

    private void fill() {
        List<Lens> lenses = new ArrayList<Lens>();
        for (Lens l : all) if (l.front == front) lenses.add(l);
        chips.clear();
        if (video) { fillVideo(lenses); return; }
        if (front) { fillFront(lenses); return; }
        Lens macro = Lens.bestMacro(lenses);
        if (macro != null) chips.add(new Chip("macro", macro, macro.isMain() ? Math.min(2, macro.zoomMax) : macro.ratio, true));
        boolean tele = false;
        for (Lens l : lenses) if (l.ratio > 2.6f) tele = true;
        for (Lens l : lenses) {
            chips.add(new Chip(Optics.zoomLabel(l.ratio), l, l.ratio, false));
            if (l.isMain()) {
                if (l.zoomMax >= 2) chips.add(new Chip("2", l, 2, false));
                if (!tele && l.zoomMax >= 4) chips.add(new Chip("4", l, 4, false));
            }
        }
        choose();
    }

    /** As câmaras da frente não têm ,5: o mais aberto delas vem primeiro, com o valor verdadeiro. */
    private void fillFront(List<Lens> lenses) {
        for (Lens l : lenses) {
            chips.add(new Chip(Optics.zoomLabel(l.zoomMin), l, l.zoomMin, false));
            if (l.zoomMin < 0.95f && l.zoomMax >= 1) chips.add(new Chip("1", l, 1, false));
            if (l.zoomMax >= 2) chips.add(new Chip("2", l, 2, false));
        }
        choose();
    }

    boolean frontLens() { return lens != null && lens.front; }

    /** Tudo na mesma câmara lógica, exceto a macro quando é outra lente: essa fica presa e sem zoom. */
    private void fillVideo(List<Lens> lenses) {
        Lens v = null;
        for (Lens l : lenses) if (l.isMain()) v = l.video;
        if (v == null) return;
        Lens macro = Lens.bestMacro(lenses);
        if (clip == SLOW && v.fastModes.isEmpty()) clip = NORMAL;
        if (clip == SLOW) {   // só a câmara principal filma tão depressa, e sem passar para as outras
            v = v.slow();
            if (macro != null && macro.isMain()) chips.add(new Chip("macro", v, Math.min(2, v.zoomMax), true));
            chips.add(new Chip(front ? Optics.zoomLabel(v.unit) : "1", v, v.unit, false));
            if (v.zoomMax >= 2) chips.add(new Chip("2", v, 2, false));
            choose();
            return;
        }
        if (macro != null) chips.add(macro.isMain() ? new Chip("macro", v, Math.min(2, v.zoomMax), true) : new Chip("macro", macro.video, macro.ratio, true));
        boolean tele = false;
        for (Lens l : lenses) if (l.ratio > 2.6f) tele = true;
        for (Lens l : lenses) {
            float z = Optics.clamp(l.ratio, v.zoomMin, v.zoomMax);
            if (front) z = v.zoomMin;
            if (l.isMain() || Math.abs(z / l.ratio - 1) < 0.35f) chips.add(new Chip(Optics.zoomLabel(front ? z : l.ratio), v, z, false));
            if (front && z < 0.95f && v.zoomMax >= 1) chips.add(new Chip("1", v, 1, false));
            if (l.isMain()) {
                if (v.zoomMax >= 2) chips.add(new Chip("2", v, 2, false));
                if (!tele && !front && v.zoomMax >= 4) chips.add(new Chip("4", v, 4, false));
            }
        }
        choose();
    }

    private void choose() {
        if (chip < 0 || chip >= chips.size()) {
            for (int i = 0; i < chips.size(); i++) {
                Chip c = chips.get(i);
                if (front ? c.lens.front : !c.macro && c.lens.isMain() && c.label.equals("1")) { select(i); return; }
            }
        } else select(chip);
    }

    void select(int i) {
        Chip c = chips.get(i);
        boolean wasMacro = chip >= 0 && chip < chips.size() && chips.get(chip).macro;
        chip = i;
        if (c.lens != lens) stackA = stackB = -1;
        lens = c.lens;
        zoom = c.zoom;
        if (c.macro) {
            focusAuto = false; focusPos = 1; tab = FOCUS;
        } else if (wasMacro || lens.minFocus <= 0) {
            focusAuto = true;
        }
        ev = Math.max(lens.evMin, Math.min(lens.evMax, ev));
        timeNs = Math.max(lens.timeMin, Math.min(timeMax(), timeNs));
        iso = Math.max(lens.isoMin, Math.min(lens.isoMax, iso));
    }

    /** Focos da pilha, do mais próximo para o mais distante; null se a lente tem foco fixo. */
    float[] stackPositions() {
        if (lens == null || lens.minFocus <= 0) return null;
        float step = Math.max(0.002f, lens.depth * 0.7f / lens.minFocus), a = pos(FOCUS), b;
        if (stackA >= 0) a = stackA;
        b = stackB >= 0 ? stackB : Math.max(0, a - 9 * step);
        float near = Math.max(a, b), far = Math.min(a, b);
        int n = Math.max(3, Math.min(MAX_STACK, (int) Math.ceil((near - far) / step) + 1));
        float[] p = new float[n];
        for (int i = 0; i < n; i++) p[i] = near + (far - near) * i / (n - 1);
        return p;
    }

    /** Desvio de foco da foto i de uma rajada: 0, +1, -1, +2, -2 passos, em ciclo. */
    float burstFocus(int i) {
        if (focusAuto || lens == null || lens.minFocus <= 0) return -1;
        int[] k = {0, 1, -1, 2, -2};
        return Optics.clamp(focusPos + k[i % 5] * lens.depth * 0.5f / lens.minFocus, 0, 1);
    }

    /** Marcar início, marcar fim, limpar. */
    void markStack() {
        if (stackA < 0) stackA = pos(FOCUS);
        else if (stackB < 0) stackB = pos(FOCUS);
        else stackA = stackB = -1;
    }

    String save() {
        Chip c = chips.get(chip);
        return c.label + ";" + focusAuto + ";" + focusPos + ";" + zoom + ";" + expAuto + ";" + timeNs + ";" + iso + ";" + ev + ";" + wb + ";" + mode + ";" + front + ";" + video + ";" + clip + ";" + fx;
    }

    boolean restore(String data) {
        try {
            String[] v = data.split(";");
            int to = -1;
            boolean f = v.length > 10 && Boolean.parseBoolean(v[10]);
            boolean was = front, wasVideo = video;
            int c = v.length > 12 ? Math.max(0, Math.min(2, Integer.parseInt(v[12]))) : NORMAL;
            boolean vid = v.length > 11 && Boolean.parseBoolean(v[11]);
            if (vid && video) setClip(c); else if (vid) clip = c;
            setVideo(vid);
            if (f != front && !flip()) { setVideo(wasVideo); return false; }
            for (int i = 0; i < chips.size(); i++) if (chips.get(i).label.equals(v[0])) to = i;
            if (to < 0 && front && v[0].equals(",5")) to = 0;   // memória de uma selfie a ,5, da 1.6.0
            if (to < 0) { undo(was); setVideo(wasVideo); return false; }
            boolean fa = Boolean.parseBoolean(v[1]), ea = Boolean.parseBoolean(v[4]);
            float fp = Float.parseFloat(v[2]), z = Float.parseFloat(v[3]);
            long t = Long.parseLong(v[5]);
            int is = Integer.parseInt(v[6]), e = Integer.parseInt(v[7]), w = Integer.parseInt(v[8]), m = Integer.parseInt(v[9]);
            select(to);
            focusAuto = fa || lens.minFocus <= 0; focusPos = Optics.clamp(fp, 0, 1);
            zoom = Optics.clamp(z, lens.zoomMin, lens.zoomMax);
            expAuto = ea || !lens.manualExposure;
            timeNs = Math.max(lens.timeMin, Math.min(timeMax(), t));
            iso = Math.max(lens.isoMin, Math.min(lens.isoMax, is));
            ev = Math.max(lens.evMin, Math.min(lens.evMax, e));
            wb = Math.max(0, Math.min(WB_NAMES.length - 1, w));
            mode = Math.max(0, Math.min(MODES.length - 1, m));
            fx = v.length > 13 ? Math.max(0, Math.min(Effects.ALL.length - 1, Integer.parseInt(v[13]))) : 0;
            return true;
        } catch (RuntimeException e) { return false; }
    }

    private void undo(boolean was) { if (front != was) flip(); }

    /** Resumo curto de um conjunto guardado. */
    static String summary(String data) {
        String[] v = data.split(";");
        if (v.length < 10) return "";
        if (v.length > 11 && Boolean.parseBoolean(v[11])) return "Vídeo · " + (v[0].equals("macro") ? "macro" : v[0] + "×");
        if (v.length > 10 && Boolean.parseBoolean(v[10])) return "Selfie · " + v[0] + "×";
        String z = v[0].equals("macro") ? "Macro" : v[0] + "×";
        return Boolean.parseBoolean(v[4]) ? z + (Boolean.parseBoolean(v[1]) ? " · auto" : " · foco manual")
                : z + " · " + Optics.timeLabel(Long.parseLong(v[5])) + " · " + v[6];
    }

    boolean isMacro() { return chip >= 0 && chip < chips.size() && chips.get(chip).macro; }

    int steps(int p) {
        if (lens == null) return 1;
        if (p == FX) return Effects.ALL.length - 1;
        switch (p) {
            case FOCUS: return 100;
            case ZOOM: return 60;
            case TIME: return Optics.thirds(lens.timeMin, timeMax());
            case ISO: return Optics.thirds(lens.isoMin, lens.isoMax);
            case EV: return Math.max(1, lens.evMax - lens.evMin);
            default: return WB_NAMES.length - 1;
        }
    }

    boolean enabled(int p) {
        if (lens == null) return false;
        if (p == FX) return !video;
        if (video && clip == SLOW && (p == FOCUS || p == TIME || p == ISO)) return false;   // a 120 fps manda o automático
        if (p == FOCUS) return lens.minFocus > 0;
        if (p == ZOOM) return lens.zoomMax > lens.zoomMin * 1.01f;
        if (p == TIME || p == ISO) return lens.manualExposure;
        if (p == EV) return expAuto && lens.evMax > lens.evMin;
        return true;
    }

    float pos(int p) {
        if (lens == null) return 0;
        if (p == FX) return fx / (float) (Effects.ALL.length - 1);
        switch (p) {
            case FOCUS: return focusAuto ? liveFocusPos : focusPos;
            case ZOOM: return Optics.logPos(zoom, lens.zoomMin, lens.zoomMax);
            case TIME: return Optics.logPos(expAuto ? liveTimeNs : timeNs, lens.timeMin, timeMax());
            case ISO: return Optics.logPos(expAuto ? liveIso : iso, lens.isoMin, lens.isoMax);
            case EV: return lens.evMax > lens.evMin ? (ev - lens.evMin) / (float) (lens.evMax - lens.evMin) : 0.5f;
            default: return wb / (float) (WB_NAMES.length - 1);
        }
    }

    void setPos(int p, float pos) {
        if (!enabled(p)) return;
        pos = Optics.clamp(pos, 0, 1);
        switch (p) {
            case FOCUS: focusAuto = false; focusPos = pos; break;
            case ZOOM: zoom = (float) Optics.logValue(pos, lens.zoomMin, lens.zoomMax); break;
            case TIME: goManualExposure(); timeNs = (long) Optics.logValue(Optics.snap(pos, steps(TIME)), lens.timeMin, timeMax()); break;
            case ISO: goManualExposure(); iso = (int) Math.round(Optics.logValue(Optics.snap(pos, steps(ISO)), lens.isoMin, lens.isoMax)); break;
            case FX: fx = Math.round(pos * (Effects.ALL.length - 1)); break;
            case EV: ev = lens.evMin + Math.round(pos * (lens.evMax - lens.evMin)); break;
            default: wb = Math.round(pos * (WB_NAMES.length - 1));
        }
    }

    /** Ao pegar num dos dois, parte-se da exposição que o automático tinha. */
    private void goManualExposure() {
        if (!expAuto) return;
        expAuto = false;
        timeNs = Math.max(lens.timeMin, Math.min(timeMax(), liveTimeNs));
        iso = Math.max(lens.isoMin, Math.min(lens.isoMax, liveIso));
    }

    boolean auto(int p) {
        switch (p) {
            case FOCUS: return focusAuto;
            case TIME: case ISO: return expAuto;
            case EV: return ev == 0;
            case FX: return video || fx == 0;
            case WB: return wb == 0;
            default: return chip >= 0 && Math.abs(zoom - chips.get(chip).zoom) < 0.01f;
        }
    }

    /** O botão A: volta ao automático, ou passa a manual com o valor atual. */
    void toggleAuto(int p) {
        if (!enabled(p)) return;
        switch (p) {
            case FOCUS:
                if (focusAuto) { focusPos = liveFocusPos; focusAuto = false; } else focusAuto = true;
                break;
            case TIME: case ISO:
                if (expAuto) goManualExposure(); else expAuto = true;
                break;
            case EV: ev = 0; break;
            case FX: fx = 0; break;
            case WB: wb = 0; break;
            default: if (chip >= 0) zoom = chips.get(chip).zoom;
        }
    }

    String value(int p) {
        if (lens == null) return "";
        if (p == FX) return video ? "Só em fotografia" : Effects.ALL[fx].name;
        switch (p) {
            case FOCUS: return Optics.focusLabel(pos(FOCUS), lens.minFocus, lens.focusCalibrated);
            case ZOOM: return Optics.zoomLabel(zoom) + "×";
            case TIME: return Optics.timeLabel(expAuto ? liveTimeNs : timeNs);
            case ISO: return String.valueOf(expAuto ? liveIso : iso);
            case EV: {
                if (!expAuto) return "Só em automático";
                float v = ev * lens.evStep;
                return Math.abs(v) < 0.01f ? "0" : (v > 0 ? "+" : "−") + Optics.comma(Math.abs(v), 1);
            }
            default: return WB_NAMES[wb];
        }
    }

    /** Etiqueta da régua numa posição. */
    String labelAt(int p, float pos) {
        if (p == FX) return Effects.ALL[Math.round(pos * (Effects.ALL.length - 1))].name;
        switch (p) {
            case FOCUS: return Optics.focusLabel(pos, lens.minFocus, lens.focusCalibrated);
            case ZOOM: return Optics.zoomLabel((float) Optics.logValue(pos, lens.zoomMin, lens.zoomMax));
            case TIME: return Optics.timeLabel((long) Optics.logValue(pos, lens.timeMin, timeMax()));
            case ISO: return String.valueOf(Math.round(Optics.logValue(pos, lens.isoMin, lens.isoMax)));
            case EV: {
                float v = (lens.evMin + Math.round(pos * (lens.evMax - lens.evMin))) * lens.evStep;
                return Math.abs(v) < 0.01f ? "0" : (v > 0 ? "+" : "−") + Optics.comma(Math.abs(v), 1);
            }
            default: return WB_NAMES[Math.round(pos * (WB_NAMES.length - 1))];
        }
    }

    /** Recorte extra feito pela app (nas lentes físicas não se usa o zoom do sistema). */
    float appCrop() { return lens == null || systemZoom ? 1 : Math.max(1, zoom / lens.ratio); }
}
