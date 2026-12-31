package io.github.datharniel.lente;

import java.util.ArrayList;
import java.util.List;

/** Estado da app: o que está escolhido. O Hud desenha-o, a Cam aplica-o. */
final class Settings {
    static final int FOCUS = 0, ZOOM = 1, TIME = 2, ISO = 3, EV = 4, WB = 5;
    static final String[] TABS = {"Foco", "Zoom", "Tempo", "ISO", "EV", "Cor"};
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

    boolean torch, grid, peaking, loupe, raw;
    int timer;
    /** O zoom está a ser feito pelo sistema, e não por recorte na app. */
    boolean systemZoom = true;

    /** Valores que a câmara está a usar no automático. */
    float liveFocusPos;
    long liveTimeNs = 10000000L;
    int liveIso = 100;

    void build(List<Lens> lenses) {
        chips.clear();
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
        if (chip < 0 || chip >= chips.size()) {
            for (int i = 0; i < chips.size(); i++) {
                Chip c = chips.get(i);
                if (!c.macro && c.lens.isMain()) { select(i); break; }
            }
        } else select(chip);
    }

    void select(int i) {
        Chip c = chips.get(i);
        boolean wasMacro = chip >= 0 && chip < chips.size() && chips.get(chip).macro;
        chip = i;
        lens = c.lens;
        zoom = c.zoom;
        if (c.macro) {
            focusAuto = false; focusPos = 1; tab = FOCUS;
        } else if (wasMacro || lens.minFocus <= 0) {
            focusAuto = true;
        }
        ev = Math.max(lens.evMin, Math.min(lens.evMax, ev));
        timeNs = Math.max(lens.timeMin, Math.min(lens.timeMax, timeNs));
        iso = Math.max(lens.isoMin, Math.min(lens.isoMax, iso));
    }

    boolean isMacro() { return chip >= 0 && chip < chips.size() && chips.get(chip).macro; }

    int steps(int p) {
        if (lens == null) return 1;
        switch (p) {
            case FOCUS: return 100;
            case ZOOM: return 60;
            case TIME: return Optics.thirds(lens.timeMin, lens.timeMax);
            case ISO: return Optics.thirds(lens.isoMin, lens.isoMax);
            case EV: return Math.max(1, lens.evMax - lens.evMin);
            default: return WB_NAMES.length - 1;
        }
    }

    boolean enabled(int p) {
        if (lens == null) return false;
        if (p == FOCUS) return lens.minFocus > 0;
        if (p == TIME || p == ISO) return lens.manualExposure;
        if (p == EV) return expAuto && lens.evMax > lens.evMin;
        return true;
    }

    float pos(int p) {
        if (lens == null) return 0;
        switch (p) {
            case FOCUS: return focusAuto ? liveFocusPos : focusPos;
            case ZOOM: return Optics.logPos(zoom, lens.zoomMin, lens.zoomMax);
            case TIME: return Optics.logPos(expAuto ? liveTimeNs : timeNs, lens.timeMin, lens.timeMax);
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
            case TIME: goManualExposure(); timeNs = (long) Optics.logValue(Optics.snap(pos, steps(TIME)), lens.timeMin, lens.timeMax); break;
            case ISO: goManualExposure(); iso = (int) Math.round(Optics.logValue(Optics.snap(pos, steps(ISO)), lens.isoMin, lens.isoMax)); break;
            case EV: ev = lens.evMin + Math.round(pos * (lens.evMax - lens.evMin)); break;
            default: wb = Math.round(pos * (WB_NAMES.length - 1));
        }
    }

    /** Ao pegar num dos dois, parte-se da exposição que o automático tinha. */
    private void goManualExposure() {
        if (!expAuto) return;
        expAuto = false;
        timeNs = Math.max(lens.timeMin, Math.min(lens.timeMax, liveTimeNs));
        iso = Math.max(lens.isoMin, Math.min(lens.isoMax, liveIso));
    }

    boolean auto(int p) {
        switch (p) {
            case FOCUS: return focusAuto;
            case TIME: case ISO: return expAuto;
            case EV: return ev == 0;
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
            case WB: wb = 0; break;
            default: if (chip >= 0) zoom = chips.get(chip).zoom;
        }
    }

    String value(int p) {
        if (lens == null) return "";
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
        switch (p) {
            case FOCUS: return Optics.focusLabel(pos, lens.minFocus, lens.focusCalibrated);
            case ZOOM: return Optics.zoomLabel((float) Optics.logValue(pos, lens.zoomMin, lens.zoomMax));
            case TIME: return Optics.timeLabel((long) Optics.logValue(pos, lens.timeMin, lens.timeMax));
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
