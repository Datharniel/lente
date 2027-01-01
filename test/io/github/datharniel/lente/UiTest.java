package io.github.datharniel.lente;
import android.content.Context; import android.graphics.*; import android.view.MotionEvent;
import java.awt.*; import java.awt.image.BufferedImage; import java.io.File; import java.util.*;

/** Corre o Hud verdadeiro em perfis aproximados dos três Pixel, com toques, e grava imagens. */
public class UiTest {
    static int checks;
    static void ok(boolean b, String m) { checks++; if (!b) throw new AssertionError(m); }
    static Lens lens(String id, float ratio, float focal, float sensorW, float minFocus) {
        Lens l = new Lens(); l.physicalId = id; l.ratio = ratio; l.focalMm = focal; l.sensorWidthMm = sensorW; l.minFocus = minFocus;
        l.focusCalibrated = true; l.evMin = -24; l.evMax = 24; l.evStep = 1 / 6f; l.isoMin = 50; l.isoMax = 6400; l.timeMin = 20000; l.timeMax = 8000000000L; l.raw = true;
        l.zoomMin = ratio; l.zoomMax = id == null ? 8 : ratio * 4;
        for (int h : new int[]{2160, 1080}) for (int fps : new int[]{30, 60, 24}) l.videoModes.add(new int[]{h * 16 / 9, h, fps});
        if (id == null) for (int fps : new int[]{120, 240}) l.fastModes.add(new int[]{1920, 1080, fps}); l.tenBit = true;
        if (id == null) l.forVideo(.5f, 20); else l.forVideo(ratio, ratio); return l;
    }
    static class H implements Hud.Host {
        String last = ""; Settings s;
        public void onChip(int i) { s.select(i); s.systemZoom = s.lens.isMain(); last = "chip" + i; } public void onSettings() { last = "set"; }
        public void onMode(int m) { last = "mode" + m; if (s.modeProblem(m) == null) s.mode = m; } public void onClip(int t) { last = "clip" + t; s.setClip(t); } public void onVideoMode(int[] m) { last = "video" + Settings.videoLabel(m); s.setVideoMode(m); } public void onSpeed(int t) { last = "speed" + t; s.speed = t; } public void onTenBit() { last = "ten"; s.tenBit = !s.tenBit; }
        public void onToggle(int w) { last = "toggle" + w; } public void onTapFocus(float u, float v) { last = String.format(Locale.ROOT, "focus %.2f %.2f", u, v); }
        public void onShutter() { last = "shutter"; } public void onThumb() { last = "thumb"; } public void onDiagnostics() { last = "diag"; } public void onSample() { last = "sample"; } public void onBurst(boolean on) { last = "burst" + on; } public void onMemory(int i) { last = "mem" + i; } public void onSaveMemory() { last = "save"; } public void onEditMemory(int i) { last = "edit" + i; } public void onTick() {}
    }
    static void tap(Hud h, float x, float y) { h.onTouchEvent(new MotionEvent(0, x, y)); h.onTouchEvent(new MotionEvent(1, x, y)); }
    static float f(Hud h, String n) { try { java.lang.reflect.Field q = Hud.class.getDeclaredField(n); q.setAccessible(true); return q.getFloat(h); } catch (Exception e) { throw new RuntimeException(e); } }

    static BufferedImage scene(int w, int h, boolean macro) {
        BufferedImage i = new BufferedImage(w, h, 1); Graphics2D g = i.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        if (macro) {
            g.setPaint(new GradientPaint(0, 0, new java.awt.Color(0x3E5B3A), w, h, new java.awt.Color(0x172A1B))); g.fillRect(0, 0, w, h);
            Random r = new Random(4);
            for (int k = 0; k < 24; k++) { g.setColor(new java.awt.Color(150, 190, 120, 26)); int z = 80 + r.nextInt(220); g.fillOval(r.nextInt(w), r.nextInt(h), z, z); }
            for (int ring = 0; ring < 2; ring++) for (int k = 0; k < 14; k++) { Graphics2D q = (Graphics2D) g.create(); q.translate(w / 2, h / 2 - 40); q.rotate(Math.PI * 2 * (k + ring * .5) / 14);
                q.setPaint(new GradientPaint(0, 0, new java.awt.Color(ring == 0 ? 0xD9A6C6 : 0xF0CFE2), 0, -w * .42f, new java.awt.Color(0xFBEFF6))); q.fillOval(-w / 22, -(int) (w * .42), w / 11, (int) (w * .34)); q.dispose(); }
            for (int k = 0; k < 900; k++) { double a = k * 2.39996, d = Math.sqrt(k) * w / 270.0; g.setColor(new java.awt.Color(k % 3 == 0 ? 0xB9791A : 0xF2C14B)); g.fillOval((int) (w / 2 + Math.cos(a) * d), (int) (h / 2 - 40 + Math.sin(a) * d), 9, 9); }
        } else {
            g.setPaint(new GradientPaint(0, 0, new java.awt.Color(0x7FA6C9), 0, h * .6f, new java.awt.Color(0xF0D9BE))); g.fillRect(0, 0, w, h);
            int[] cs = {0x9DAFC0, 0x6F8699, 0x465D6C, 0x23363F};
            for (int m = 0; m < 4; m++) { java.awt.Polygon p = new java.awt.Polygon(); p.addPoint(0, h); for (int x = 0; x <= w; x += 8) p.addPoint(x, (int) (h * (.42 + m * .13) + Math.sin(x * .004 * (m + 1) + m * 2) * h * .05 + Math.sin(x * .017 + m) * h * .012)); p.addPoint(w, h); g.setColor(new java.awt.Color(cs[m])); g.fill(p); }
        }
        return i;
    }
    static String labels(Settings s) { StringBuilder b = new StringBuilder(); for (Settings.Chip c : s.chips) b.append(c.label).append(' '); return b.toString().trim(); }
    static void shot(Hud h, boolean macro, String file) throws Exception {
        BufferedImage i = new BufferedImage(h.getWidth(), h.getHeight(), BufferedImage.TYPE_INT_ARGB);
        int w = (int) h.view.width(), vh = (int) h.view.height();
        BufferedImage sc = scene(w, vh, macro); i.createGraphics().drawImage(sc, (int) h.view.left, (int) h.view.top, null);
        if (h.s.peaking) {
            BufferedImage sm = new BufferedImage(360, 480, 2); Graphics2D g = sm.createGraphics(); g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); g.drawImage(sc, 0, 0, 360, 480, null);
            int[] px = sm.getRGB(0, 0, 360, 480, null, 0, 360), o = new int[px.length]; Peaking.run(px, 360, 480, 0xFF5C39, o);
            BufferedImage pk = new BufferedImage(360, 480, 2); pk.setRGB(0, 0, 360, 480, o, 0, 360); h.peakBitmap = new Bitmap(pk);
        }
        h.thumb = new Bitmap(scene(160, 200, !macro));
        for (int k = 0; k < 30; k++) h.draw(new android.graphics.Canvas(new BufferedImage(h.getWidth(), h.getHeight(), 2)));
        h.draw(new android.graphics.Canvas(i)); new File("build/ui").mkdirs(); javax.imageio.ImageIO.write(i, "png", new File("build/ui/" + file + ".png"));
    }

    static void tile(Hud h, int i, float d, float tw) { tap(h, 20 * d + (i % 3) * (tw + 8 * d) + tw / 2, h.view.top + 18 * d + (i / 3) * 70 * d + 31 * d); }
    /** Painel do vídeo: normal, lento, acelerado, 10 bits; e as lentes que cada um permite. */
    static void clips(Hud hud, H host, Settings s, int w, float d, float tw, String name, String chips, boolean macroMain) throws Exception {
        float sh = f(hud, "shutterY"); s.select(2); tap(hud, w * .29f, sh); ok(hud.sheet == Hud.SHEET_CLIP, "painel do vídeo"); shot(hud, false, name + "-clip0");
        tile(hud, 9, d, tw); ok(host.last.equals("ten") && s.tenBit, "10 bits " + host.last); tile(hud, 4, d, tw); ok(host.last.equals("video4K 60") && s.fps == 60, host.last);
        tile(hud, 1, d, tw); ok(s.clip == Settings.SLOW && Settings.videoLabel(s.videoMode()).equals("1080p 120") && !s.withSound(), "lenta"); ok(labels(s).equals(macroMain ? "macro 1 2" : "1 2"), "lentes em câmara lenta " + labels(s)); ok(!s.enabled(Settings.FOCUS) && !s.enabled(Settings.TIME) && !s.enabled(Settings.ISO) && s.enabled(Settings.ZOOM) && s.enabled(Settings.EV), "lenta no automático"); tile(hud, 4, d, tw); ok(Settings.videoLabel(s.videoMode()).equals("1080p 240") && s.fps == 60, "240"); shot(hud, false, name + "-clip1"); String slow = s.save();
        ok(s.flip() && s.clip == Settings.SLOW && s.frontLens() && labels(s).equals(",8 2"), "lenta à frente " + labels(s)); s.flip();
        tile(hud, 2, d, tw); ok(s.clip == Settings.LAPSE && labels(s).equals(chips) && s.videoMode()[2] == 30 && !s.withSound(), "time-lapse " + labels(s)); tile(hud, 6, d, tw); ok(s.speed == 60, "velocidade " + host.last); tile(hud, 9, d, tw); ok(s.videoHeight == 1080 && s.fps == 60, "tamanho do time-lapse " + host.last); shot(hud, false, name + "-clip2");
        hud.sheet = 0; hud.recording = true; hud.recordedMs = 754000; hud.audio = -1; shot(hud, false, name + "-lapse"); hud.recording = false; String lapse = s.save();
        ok(s.restore(slow) && s.clip == Settings.SLOW && s.restore(lapse) && s.clip == Settings.LAPSE && s.restore(slow), "memórias de vídeo"); String old = slow.substring(0, slow.lastIndexOf(';')); old = old.substring(0, old.lastIndexOf(';')); ok(s.restore(old.replaceFirst("^[^;]*", "1")) && s.clip == Settings.NORMAL, "memória de vídeo antiga"); ok(labels(s).equals(chips), "lentes de volta"); s.tenBit = false; s.setVideoMode(s.lens.videoModes.get(0)); s.select(2);
    }

    static void phone(String name, int w, int h, float density, int insetTop, java.util.List<Lens> ls, String chips, boolean macroMain) throws Exception {
        ls = new ArrayList<>(ls); Lens fr = lens(null, .8f, 2.7f, 3.7f, name.contains("pro") ? 5 : 0); fr.front = true; fr.unit = .8f; fr.zoomMax = 4; fr.forVideo(.8f, 4); ls.add(fr);
        Settings s = new Settings(); s.build(ls);
        StringBuilder b = new StringBuilder(); for (Settings.Chip c : s.chips) b.append(c.label).append(' ');
        ok(b.toString().trim().equals(chips), name + " chips: " + b);
        ok(s.lens.isMain() && s.zoom == 1 && s.focusAuto, name + " arranque");
        Context c = new Context(); c.r.m.density = density; H host = new H(); host.s = s; Hud hud = new Hud(c, s, host);
        hud.size(w, h); hud.setInsets(insetTop, (int) (24 * density));
        float d = density, chipsY = f(hud, "chipsY"), tabs = f(hud, "tabsY"), ruler = f(hud, "rulerY"), val = f(hud, "valueY"), sh = f(hud, "shutterY"), bar = f(hud, "barY");
        ok(hud.view.top >= bar + 20 * d, name + " barra tapa o visor"); ok(val - 14 * d >= hud.view.bottom, name + " valor tapa o visor");
        ok(sh + 38 * d <= h - 24 * d, name + " obturador fora do ecrã " + (h - 24 * d - sh) / d); ok(tabs + 20 * d < sh - 38 * d, name + " separadores tocam no obturador");
        tap(hud, w / 2f, sh); ok(host.last.equals("shutter"), "obturador"); tap(hud, w * .29f, sh); ok(hud.sheet == Hud.SHEET_MODE, "modo"); tap(hud, w * .29f, sh); ok(hud.sheet == Hud.NONE, "fechar modos"); tap(hud, w * .71f, sh); ok(host.last.equals("toggle15"), "vídeo"); tap(hud, w * .88f, sh); ok(host.last.equals("toggle14"), "virar"); tap(hud, w * .12f, sh); ok(host.last.equals("thumb"), "miniatura");
        for (int i = 0; i < 3; i++) { tap(hud, w * (i + .5f) / 5, bar); ok(host.last.equals("toggle" + i), "barra " + i); }
        tap(hud, w / 4f, hud.view.top + hud.view.height() / 4); ok(host.last.equals("focus 0.25 0.25"), "toque " + host.last);
        for (int i = 0; i < 7; i++) { tap(hud, 12 * d + (w - 24 * d) * (i + .5f) / 7, tabs); ok(s.tab == i, "tab " + i); }
        // prender o obturador = rajada, e largar não tira outra foto
        hud.onTouchEvent(new MotionEvent(0, w / 2f, sh)); hud.later.run(); ok(host.last.equals("bursttrue"), "rajada"); hud.onTouchEvent(new MotionEvent(1, w / 2f, sh)); ok(host.last.equals("burstfalse"), "fim da rajada " + host.last);
        // menu
        tap(hud, w * .9f, bar); ok(hud.sheet == Hud.SHEET_MENU, "menu"); float tw = (w - 56 * d) / 3;
        int[] item = {5, 6, 7, 8, 9, 10, 22, 23, 24, 18, 19, 20, 11, 21}; for (int i = 0; i < 14; i++) { tap(hud, 20 * d + (i % 3) * (tw + 8 * d) + tw / 2, hud.view.top + 18 * d + (i / 3) * 82 * d + 37 * d); ok(host.last.equals("toggle" + item[i]), "menu " + i + host.last); }
        s.grid = s.level = s.histogram = s.zebra = true; hud.update = "1.3.0"; hud.roll = 4; hud.histogram = Analysis.histogram(new int[]{0}); shot(hud, false, name + "-menu"); s.grid = s.level = s.histogram = s.zebra = false; hud.update = null;
        tap(hud, w / 2f, hud.view.bottom - 30 * d); ok(hud.sheet == Hud.NONE, "fechar menu");
        // painel dos modos, e a parte do visor que fica na foto
        for (int i = 0; i < Settings.ORDER.length; i++) { tap(hud, w * .29f, sh); if (i == 1) shot(hud, false, name + "-modos"); tap(hud, 20 * d + (i % 3) * (tw + 8 * d) + tw / 2, hud.view.top + 18 * d + (i / 3) * 82 * d + 37 * d); ok(host.last.equals("mode" + Settings.ORDER[i]) && hud.sheet == Hud.NONE && s.mode == Settings.ORDER[i], "modo " + i + host.last); }
        s.mode = 0; RectF fr2 = new RectF(); for (int a = 0; a < 3; a++) { s.aspect = a; hud.frame(fr2); float k = fr2.height() / fr2.width(), want = a == 0 ? 4 / 3f : a == 1 ? 16 / 9f : 1; ok(Math.abs(k - want) < .01 && fr2.left >= hud.view.left && fr2.right <= hud.view.right && fr2.top >= hud.view.top && fr2.bottom <= hud.view.bottom, "formato " + a + " " + k); s.grid = true; if (a > 0) shot(hud, false, name + "-formato" + a); } host.last = ""; s.aspect = 2; tap(hud, w / 2f, hud.view.top + 20 * d); ok(host.last.equals(""), "toque fora da foto"); s.aspect = 0; s.grid = false;
        // captura longa: só o obturador responde
        s.mode = Settings.STARS; hud.running = true; hud.status = "0:24 de 2:00 · toca para acabar"; hud.shotProgress = .2f; hud.busy = true; hud.jobs = 3; hud.joinProgress = .4f; shot(hud, false, name + "-estrelas"); host.last = ""; tap(hud, w * .29f, sh); tap(hud, w * .1f, bar); tap(hud, w / 2f, hud.view.centerY()); ok(host.last.equals("") && hud.sheet == 0, "toques nas estrelas"); tap(hud, w / 2f, sh); ok(host.last.equals("shutter"), "acabar estrelas"); hud.running = hud.busy = false; hud.status = null; hud.shotProgress = -1; s.mode = Settings.PORTRAIT; shot(hud, false, name + "-fila"); hud.joinProgress = -1; hud.jobs = 0; s.mode = 0;
        for (int i : new int[]{Hud.T_FLIP, Hud.T_MEMORY, Hud.T_VIDEO, -1 - Settings.PORTRAIT}) { Bitmap ic = hud.shortcut(i); ok(ic.getWidth() == 192, "atalho"); javax.imageio.ImageIO.write(ic.i, "png", new File("build/ui/atalho" + i + ".png")); }
        // nenhum aviso da app pode sair do ecrã
        for (String src : new String[]{"MainActivity", "Settings", "RawJob", "Cam"}) { java.util.regex.Matcher x = java.util.regex.Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("src/io/github/datharniel/lente/" + src + ".java")), "UTF-8")); android.graphics.Paint pp = new android.graphics.Paint(1); pp.setTypeface(Typeface.create("medium", 0)); pp.setTextSize(14 * d); while (x.find()) { String t = x.group(1); java.util.List<String> l = hud.lines(t, 14); ok(String.join(" ", l).equals(t) || t.contains("  ") || t.trim().length() != t.length() || t.isEmpty(), "aviso mudado: " + t + l); for (String q : l) if (q.indexOf(' ') > 0) ok(pp.measureText(q) + 32 * d <= w - 8 * d, "aviso fora do ecrã: " + q); } }
        s.mode = Settings.PORTRAIT; hud.showToast("Desfoca o fundo atrás de pessoas"); shot(hud, false, name + "-aviso1"); hud.showToast("Esta lente não dá RAW, e as estrelas precisam dele"); shot(hud, false, name + "-aviso2"); hud.showToast("10 bits: mais cor e luzes em HDR, num ecrã que o mostre"); hud.sheet = Hud.SHEET_MODE; shot(hud, false, name + "-aviso3"); hud.sheet = 0; s.mode = 0; hud.showToast("");
        // efeitos: a régua escolhe-os, a memória guarda-os, e em vídeo ficam de fora
        s.tab = Settings.FX; s.setPos(Settings.FX, 7f / (Effects.ALL.length - 1)); ok(s.effect() == Effects.ALL[7] && s.value(Settings.FX).equals("Noir") && !s.auto(Settings.FX), "efeito " + s.value(Settings.FX)); shot(hud, false, name + "-efeito"); String fxs = s.save(); tap(hud, 40 * d, val); ok(s.effect() == null, "repor"); ok(s.restore(fxs) && s.fx == 7, "memória do efeito"); s.setVideo(true); ok(s.effect() == null && !s.enabled(Settings.FX) && s.value(Settings.FX).equals("Só em fotografia"), "vídeo sem efeito"); s.setVideo(false); ok(s.restore(fxs.substring(0, fxs.lastIndexOf(';'))) && s.fx == 0, "memória antiga"); hud.onTouchEvent(new MotionEvent(0, w / 2f, ruler + 8 * d)); for (int k = 1; k <= 30; k++) hud.onTouchEvent(new MotionEvent(2, w / 2f - k * 10 * d, ruler + 8 * d)); hud.onTouchEvent(new MotionEvent(1, w / 2f - 300 * d, ruler + 8 * d)); ok(s.fx == 3, "arrastar efeitos " + s.fx); s.fx = 0; s.tab = 0;
        s.mode = Settings.DOUBLE; hud.ghost = new Bitmap(scene(300, 400, true)); shot(hud, false, name + "-dupla"); hud.ghost = null; s.mode = 0;
        // memórias
        s.memories.clear(); s.memories.add(new String[]{"Flores", s.save()}); s.setPos(Settings.TIME, .3f); s.memories.add(new String[]{"Lua por cima do rio", s.save()});
        int iso = s.iso; long tn = s.timeNs; s.select(2); s.expAuto = true; ok(s.restore(s.memories.get(1)[1]) && !s.expAuto && s.iso == iso && s.timeNs == tn, "restaurar"); ok(s.restore(s.memories.get(0)[1]) && s.expAuto, "restaurar auto"); ok(!s.restore("x;1") && !s.restore(""), "memória estragada");
        tap(hud, w * .7f, bar); shot(hud, false, name + "-memorias"); tap(hud, 20 * d + tw / 2, hud.view.top + 40 * d); ok(host.last.equals("mem0") && hud.sheet == Hud.NONE, "memória");
        tap(hud, w * .7f, bar); tap(hud, 20 * d + 2 * (tw + 8 * d) + 9, hud.view.top + 40 * d); ok(host.last.equals("save"), "guardar");
        tap(hud, w * .7f, bar); hud.onTouchEvent(new MotionEvent(0, 20 * d + tw / 2, hud.view.top + 40 * d)); hud.later.run(); hud.onTouchEvent(new MotionEvent(1, 20 * d + tw / 2, hud.view.top + 40 * d)); ok(host.last.equals("edit0"), "editar"); hud.sheet = 0;
        for (Settings.Chip k : s.chips) { s.select(s.chips.indexOf(k)); String sv = s.save(); s.select(2); ok(s.restore(sv) && s.chips.get(s.chip) == k, "memória de " + k.label); }
        // frente: sem macro, memória guarda a câmara, e volta à lente anterior
        s.select(3); Lens bk = s.lens; String backSave = s.save(); ok(s.flip() && s.front && s.lens.front && labels(s).equals(",8 1 2") && s.zoom == .8f && !s.isMacro(), "frente " + labels(s));
        for (Settings.Chip c0 : s.chips) ok(c0.lens.front, "só a câmara da frente nas selfies"); s.select(1); s.setVideo(true); ok(labels(s).equals(",8 1 2") && s.frontLens() && s.zoom == 1, "mesma ampliação em vídeo"); s.setVideo(false); ok(s.chips.get(s.chip).label.equals("1"), "e de volta à foto");
        String old = ",5" + s.save().substring(s.save().indexOf(';')); ok(s.restore(old) && s.frontLens(), "memória antiga a ,5"); s.select(1);
        s.light = 1; s.tab = 1; shot(hud, false, name + "-frente"); String fs = s.save(); ok(Settings.summary(fs).startsWith("Selfie"), "resumo"); s.flip(); ok(!s.front && s.lens == bk && s.chip == 3, "voltar"); ok(s.restore(fs) && s.lens.front, "memória da frente"); ok(s.restore(backSave) && s.lens == bk && !s.front, "memória de trás");
        ok(s.restore("1;true;0.0;1.0;true;10000000;100;0;0;0") && !s.front, "memória da 1.1.0"); s.light = 2; shot(hud, false, name + "-luz"); s.light = 0;
        ok(!s.restore("zzz;true;0.0;1.0;true;10000000;100;0;0;0;true") && !s.front && s.lens == bk || !s.front, "memória inválida não troca de câmara");
        // vídeo
        s.select(2); String photo = s.save(); s.setVideo(true); hud.relayout(w, h); StringBuilder vb = new StringBuilder(); for (Settings.Chip k : s.chips) vb.append(k.label).append(' ');
        ok(vb.toString().trim().equals(chips), name + " chips de vídeo " + vb); ok(Math.abs(hud.view.width() / hud.view.height() - 9 / 16f) < .001 && hud.view.left > 0, "visor 16:9");
        Lens vl = s.lens; for (Settings.Chip k : s.chips) if (!k.macro) ok(k.lens == vl, "mudar de lente a gravar não troca de sessão"); ok(s.chips.get(0).lens == vl == macroMain, "macro em vídeo");
        ok(s.timeMax() <= 1e9 / 30 + 1 && Settings.videoLabel(s.videoMode()).equals("4K 30"), "modo"); String seen = ""; for (int[] m : s.lens.videoModes) { s.setVideoMode(m); seen += Settings.videoLabel(s.videoMode()) + ","; } ok(seen.equals("4K 30,4K 60,4K 24,1080p 30,1080p 60,1080p 24,"), seen); s.setVideoMode(s.lens.videoModes.get(0));
        clips(hud, host, s, w, d, tw, name, chips, macroMain);
        s.setPos(Settings.TIME, 1); ok(s.timeNs <= 1e9 / 30 + 1, "tempo em vídeo"); s.expAuto = true;
        for (int i = 0; i < s.chips.size(); i++) { tap(hud, w / 2f + (i - (s.chips.size() - 1) / 2f) * 48 * d, f(hud, "chipsY")); ok(s.chip == i, "chip de vídeo " + i); ok(s.zoom >= s.lens.zoomMin && s.zoom <= s.lens.zoomMax, "zoom"); s.pos(Settings.ZOOM); s.setPos(Settings.ZOOM, .5f); }
        s.select(2); s.tab = Settings.ZOOM; shot(hud, false, name + "-video"); String vs = s.save(); ok(Settings.summary(vs).startsWith("Vídeo"), "resumo de vídeo");
        hud.recording = true; hud.recordedMs = 83000; hud.audio = .6f; tap(hud, w * .29f, f(hud, "shutterY")); ok(host.last.equals("toggle16"), "pausa"); host.last = ""; tap(hud, w * .88f, f(hud, "shutterY")); tap(hud, w * .71f, f(hud, "shutterY")); ok(host.last.equals(""), "botões escondidos a gravar"); tap(hud, w / 2f, f(hud, "shutterY")); ok(host.last.equals("shutter"), "parar"); s.setPos(Settings.ZOOM, .3f); shot(hud, false, name + "-gravar"); hud.recording = false;
        ok(s.flip() && s.lens.front && s.flip() && s.video, "frente em vídeo"); ok(s.restore(photo) && !s.video, "memória de foto"); ok(s.restore(vs) && s.video, "memória de vídeo"); s.setVideo(false); hud.relayout(w, h); ok(hud.view.left == 0 && s.lens != vl, "voltar às fotos");
        // prender o botão Limpa prepara a amostra; prender uma lente dá o diagnóstico
        s.mode = Settings.CLEAN; float shy = f(hud, "shutterY"); hud.onTouchEvent(new MotionEvent(0, w * .29f, shy)); hud.later.run(); hud.onTouchEvent(new MotionEvent(1, w * .29f, shy)); ok(host.last.equals("sample"), "amostra " + host.last); s.mode = 0;
        // panorâmica: tira na horizontal e na vertical, e só o obturador responde
        s.mode = Settings.PANO; ok(s.restore(s.save()) && s.mode == Settings.PANO, "memória da panorâmica"); s.select(2); shot(hud, false, name + "-pano");
        for (int k = 0; k < 2; k++) { Sweep sw = PanoramaTest.sweep(k == 1 ? Math.PI / 2 : 0, .9); hud.sweep = sw; boolean along = sw.way[0] != 0; ok(along == (k == 0), "sentido da tira"); hud.stripK = (float) (96 / sw.across); int len = (int) ((4 * Math.PI + sw.along) * hud.stripK); BufferedImage st = new BufferedImage(along ? len : 96, along ? 96 : len, 2); Graphics2D sg = st.createGraphics(); BufferedImage land = scene(700, 400, false); if (along) sg.drawImage(land, len / 2 - 60, 0, 260, 96, null); else { sg.translate(0, len); sg.rotate(-Math.PI / 2); sg.drawImage(land, len / 2 - 60, 0, 260, 96, null); } hud.strip = new Bitmap(st); hud.setDeviceRotation(k * 90); shot(hud, false, name + "-pano" + k);
            host.last = ""; tap(hud, w * .29f, sh); tap(hud, w / 2f, hud.view.centerY()); tap(hud, w * .1f, bar); ok(host.last.equals(""), "toques na panorâmica " + host.last); tap(hud, w / 2f, sh); ok(host.last.equals("shutter"), "acabar"); }
        hud.sweep = null; hud.strip = null; hud.setDeviceRotation(0); s.mode = 0;
        if (name.equals("pixel-8a")) ViewerTest.run(c, w, h);
        // pilha
        s.select(0); s.mode = Settings.STACK; s.tab = 0; float[] sp = s.stackPositions(); ok(sp.length >= 3 && sp.length <= 15 && sp[0] == 1 && sp[sp.length - 1] < 1, "pilha " + sp.length);
        tap(hud, w - 50 * d, val); ok(s.stackA == 1 && host.last.equals("toggle13"), "início"); s.setPos(0, .7f); tap(hud, w - 50 * d, val); sp = s.stackPositions(); ok(Math.abs(sp[sp.length - 1] - .7f) < 1e-3, "fim"); System.out.println(name + ": pilha de " + sp.length + " fotos");
        s.setPos(0, .85f); s.level = true; s.histogram = true; hud.roll = 0.3f; hud.shotProgress = .6f; hud.joinProgress = .4f; hud.histogram = Analysis.histogram(scene(360, 480, true).getRGB(0, 0, 360, 480, null, 0, 360)); shot(hud, true, name + "-pilha"); s.level = s.histogram = false; hud.shotProgress = hud.joinProgress = -1;
        tap(hud, w - 50 * d, val); ok(s.stackA == -1, "limpar"); s.mode = 0; s.select(2);
        for (int i = 0; i < 10; i++) { s.focusAuto = false; s.focusPos = 1; ok(s.burstFocus(i) <= 1 && s.burstFocus(i) > .5, "rajada foco"); }
        s.focusAuto = true;
        s.tab = 0; s.grid = false; shot(hud, false, name + "-normal");
        for (int i = 0; i < s.chips.size(); i++) { tap(hud, w / 2f + (i - (s.chips.size() - 1) / 2f) * 48 * d, chipsY); ok(host.last.equals("chip" + i) && s.chip == i, "chip " + i); }
        tap(hud, w / 2f + (0 - (s.chips.size() - 1) / 2f) * 48 * d, chipsY);
        ok(s.isMacro() && !s.focusAuto && s.focusPos == 1 && s.lens.isMain() == macroMain, name + " macro");
        // arrastar a régua muda o foco e fica manual
        hud.onTouchEvent(new MotionEvent(0, w / 2f, ruler + 8 * d)); for (int k = 1; k <= 20; k++) hud.onTouchEvent(new MotionEvent(2, w / 2f + k * 9 * d, ruler + 8 * d)); hud.onTouchEvent(new MotionEvent(1, w / 2f + 180 * d, ruler + 8 * d));
        ok(Math.abs(s.focusPos - .8f) < .02, "régua " + s.focusPos);
        s.peaking = true; shot(hud, true, name + "-macro"); s.peaking = false;
        // tempo manual parte da exposição automática; o A devolve
        s.liveIso = 200; s.liveTimeNs = 8000000L; s.tab = Settings.TIME; s.setPos(Settings.TIME, s.pos(Settings.TIME)); ok(!s.expAuto && s.iso == 200 && Math.abs(s.timeNs / 8e6 - 1) < .15, "exposição");
        ok(!s.enabled(Settings.EV), "EV só em automático"); hud.setDeviceRotation(90); shot(hud, false, name + "-tempo"); hud.setDeviceRotation(0);
        tap(hud, 40 * d, val); ok(s.expAuto, "botão A");
        // pinça
        s.select(1); s.tab = Settings.ZOOM; float z = s.zoom, cy = hud.view.centerY();
        hud.onTouchEvent(new MotionEvent(0, 400, cy)); hud.onTouchEvent(new MotionEvent(5, 400, cy, 500, cy)); hud.onTouchEvent(new MotionEvent(2, 400, cy, 600, cy)); hud.onTouchEvent(new MotionEvent(1, 400, cy));
        ok(Math.abs(s.zoom / z - 2) < .01, "pinça " + s.zoom);
        // regressar da macro a uma lente normal volta ao automático
        s.select(0); s.select(2); ok(s.focusAuto, "auto depois da macro");
        for (Settings.Chip k : s.chips) if (k.lens.minFocus == 0) { s.select(s.chips.indexOf(k)); ok(!s.enabled(0) && s.value(0).equals("Foco fixo"), "foco fixo"); }
        for (int p = 0; p < 7; p++) for (int i = 0; i <= 50; i++) { float q = i / 50f; s.select(2); s.expAuto = true; s.setPos(p, q); ok(Math.abs(s.pos(p) - q) < 1.01f / s.steps(p), "ida e volta " + p + " " + q + " " + s.pos(p)); ok(s.value(p).length() > 0, "etiqueta"); }
    }

    public static void main(String[] a) throws Exception {
        phone("pixel-8a", 1080, 2400, 2.625f, 118, Arrays.asList(lens("3", .5f, 1.9f, 5f, 0), lens(null, 1, 5.4f, 8.2f, 8)), "macro ,5 1 2 4", true);
        phone("pixel-9a", 1080, 2424, 2.625f, 118, Arrays.asList(lens("3", .5f, 1.9f, 5f, 0), lens(null, 1, 4.6f, 6.4f, 12)), "macro ,5 1 2 4", true);
        phone("pixel-8-pro", 1344, 2992, 3f, 140, Arrays.asList(lens("4", .5f, 2f, 6.4f, 40), lens(null, 1, 6.9f, 9.8f, 5), lens("5", 5, 18f, 6.4f, 2)), "macro ,5 1 2 5", false);
        phone("pixel-8-pro-fhd", 1008, 2244, 2.25f, 105, Arrays.asList(lens("4", .5f, 2f, 6.4f, 40), lens(null, 1, 6.9f, 9.8f, 5), lens("5", 5, 18f, 6.4f, 2)), "macro ,5 1 2 5", false);
        ok(Optics.timeLabel(8000000).equals("1/125") && Optics.timeLabel(2000000000L).equals("2 s"), "tempos");
        ok(Optics.zoomLabel(1.7f).equals("1,7") && Optics.focusLabel(0, 10, true).equals("∞") && Optics.focusLabel(1, 40, true).equals("2,5 cm"), "etiquetas " + Optics.focusLabel(1, 40, true));
        ok(Optics.jpegOrientation(90, 0, false) == 90 && Optics.jpegOrientation(90, 90, false) == 180 && Optics.jpegOrientation(270, 0, true) == 270 && Optics.jpegOrientation(270, 90, true) == 180, "orientação");
        float[] mq = Optics.viewToSensor(0.25f, 0.1f, 270, true); ok(mq[0] == .9f && mq[1] == .75f, "sensor da frente");
        float[] q = Optics.viewToSensor(0.25f, 0.1f, 90); ok(q[0] == .1f && q[1] == .75f, "sensor");
        ok(Optics.newer("1.2.0", "1.1.9") && Optics.newer("1.10.0", "1.9.0") && !Optics.newer("1.1.0", "1.1.0") && !Optics.newer("1.0", "1.0.1"), "versões");
        int[] zb = new int[240]; Analysis.zebra(new int[]{0xFFFFFFFF, 0xFF808080}, 2, zb); ok(zb[0] != 0 && zb[1] == 0, "zebras");
        // exposição das sequências RAW, com os limites reais do Pixel 8a
        long[] pl = Optics.plan(29987432L, 416, 50, 9846, 59896, 8000000000L, .25, false); ok(Math.abs(pl[0] - 29987432L) < 10 && pl[1] == 104 && pl[2] == 12, "à mão"); pl = Optics.plan(1000000L, 50, 50, 9846, 59896, 8000000000L, .25, false); ok(pl[1] == 50 && Math.abs(pl[0] - 250000L) < 10, "sol: menos tempo");
        pl = Optics.plan(500000L, 50, 50, 9846, 59896, 8000000000L, 2.5, false); ok(pl[1] == 50 && Math.abs(pl[0] - 1250000L) < 10, "sol: mais tempo, e não mais ISO " + pl[0] + " " + pl[1]); pl = Optics.plan(2000000L, 400, 50, 9846, 59896, 8000000000L, 1.5, false); ok(pl[0] <= 4000000L && Math.abs(pl[0] * pl[1] / 1.2e9 - 1) < .02, "até ao dobro do tempo"); pl = Optics.plan(20000000L, 400, 50, 9846, 59896, 8000000000L, 2, false); ok(Math.abs(pl[0] - 20000000L) < 10 && pl[1] == 800, "à mão não se alonga"); 
        for (int i = 0; i < 4000; i++) { Random z = new Random(i); long t = (long) Math.exp(Math.log(20000) + z.nextDouble() * 8); int is = 50 + z.nextInt(6000); double gn = .25 + z.nextDouble() * 3.7; pl = Optics.plan(t, is, 50, 9846, 20000, 8000000000L, gn, false); ok(pl[0] <= Math.max(t + 1, 8000000L) && pl[0] >= 20000 && pl[1] >= 50 && pl[1] <= 9846 && pl[0] * (double) pl[1] <= t * (double) is * gn * 1.03 + 20000 * 51.0, "plano " + i); }
        ok(Optics.gain(.56f, 0, false) > 1.4 && Optics.gain(.56f, 0, false) < 1.45 && Optics.gain(1, .05f, false) == .25 && Optics.gain(.1f, 0, false) == 4 && Optics.gain(.97f, .001f, false) == .4, "ganho");
        long[] sw = Optics.sweep(20000000L, 200, 6400); ok(sw[0] == 5000000L && sw[1] == 800, "varrer"); sw = Optics.sweep(40000000L, 3000, 6400); ok(sw[1] == 3200 && sw[0] < 40000000L && sw[0] > 37000000L, "varrer de noite"); sw = Optics.sweep(1000000L, 60, 6400); ok(sw[0] == 1000000L && sw[1] == 60, "varrer ao sol");
        pl = Optics.plan(66000000L, 3200, 50, 9846, 59896, 8000000000L, .5, true); System.out.printf("tripe: %.2f s ISO %d x%d%n", pl[0] / 1e9, pl[1], pl[2]); ok(pl[0] > 2e9 && pl[0] <= 4e9 && pl[1] == 50 && Math.abs(pl[0] / 1e9 * pl[1] * 2 / (3200 * .066) - 1) < .02 && pl[2] >= 6 && pl[2] * pl[0] < 40e9, "tripé");
        pl = Optics.plan(66000000L, 9846, 50, 9846, 59896, 8000000000L, .5, true); ok(pl[0] == 4000000000L && pl[1] > 400 && pl[1] < 600, "noite cerrada " + pl[1]); pl = Optics.plan(66000000L, 9846, 50, 9846, 59896, 1000007525L, .5, true); ok(pl[0] <= 1000007525L, "limite da lente"); ok(Optics.dim(30000000L, 416) && !Optics.dim(1000000L, 100), "pouca luz");
        System.out.println(checks + " verificações OK");
    }
}
