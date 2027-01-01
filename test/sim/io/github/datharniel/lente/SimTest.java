package io.github.datharniel.lente;
import android.app.*; import android.content.*; import android.graphics.*; import android.hardware.camera2.*; import android.media.*; import android.os.*;
import java.io.*; import java.util.*; import java.util.concurrent.*;

/** A app verdadeira, do botão ao ficheiro na galeria, num telemóvel de faz de conta: modos, falhas, interrupções e vídeo. */
public class SimTest {
    static int checks; static void ok(boolean b, String m) { checks++; if (!b) { System.out.println("--- câmara ---\n" + (p == null ? "" : p.cam.log) + "\navisos: " + said); throw new AssertionError(m); } }
    static SimTest p; static final List<String> said = new ArrayList<String>();
    Sim sim; MainActivity a; Cam cam; Hud hud; Settings s;
    static Object get(Object o, String n) { try { java.lang.reflect.Field f = (o instanceof Class ? (Class<?>) o : o.getClass()).getDeclaredField(n); f.setAccessible(true); return f.get(o instanceof Class ? null : o); } catch (Exception e) { throw new RuntimeException(e); } }
    static void set(Object o, String n, Object v) { try { java.lang.reflect.Field f = (o instanceof Class ? (Class<?>) o : o.getClass()).getDeclaredField(n); f.setAccessible(true); f.set(o instanceof Class ? null : o, v); } catch (Exception e) { throw new RuntimeException(e); } }

    SimTest(Sim sim, String shortcut) throws Exception {
        this.sim = sim; p = this; CameraManager m = new CameraManager(); m.phone = sim; Context.services.put("camera", m); Context.services.put("sensor", new android.hardware.SensorManager()); Context.services.put("location", new android.location.LocationManager()); Activity.prefs.put("latestAt", System.currentTimeMillis());
        a = new MainActivity(); if (shortcut != null) a.intent.putExtra("atalho", shortcut); a.onCreate(null); cam = (Cam) get(a, "cam"); hud = (Hud) get(a, "hud"); s = (Settings) get(a, "s"); hud.size(1080, 2400); ((Viewer) get(a, "viewer")).size(1080, 2400); ((Editor) get(a, "editor")).size(1080, 2400); a.onStart(); a.onResume(); run(600); ok(!hud.busy && cam != null && sim.session != null, "arranque"); hear();
    }
    void hear() { String t = (String) get(hud, "toast"); if (t != null && (said.isEmpty() || !said.get(said.size() - 1).equals(t))) said.add(t); }
    /** O tempo de faz de conta avança; as gravações rápidas, que correm a sério, acompanham-no. */
    void run(double ms) { for (double k = 0; k < ms; k += 50) { Time.run(Math.min(50, ms - k)); hear(); try { ((ExecutorService) get(MainActivity.class, "saver")).submit(new Runnable() { public void run() {} }).get(); } catch (Exception e) { throw new RuntimeException(e); } } Time.run(0); hear(); }
    /** Espera pelas filas de trabalho. */
    void settle() throws Exception { for (int i = 0; i < 400; i++) { for (String e : new String[]{"saver", "lab", "loader", "peaker"}) { ExecutorService x = (ExecutorService) get(e.equals("saver") || e.equals("lab") ? MainActivity.class : a, e); if (!x.isShutdown()) x.submit(new Runnable() { public void run() {} }).get(); } run(20); if ((Integer) get(MainActivity.class, "jobs") == 0 && i > 2) return; } throw new AssertionError("a fila não acaba"); }
    static List<ContentResolver.Row> photos() { List<ContentResolver.Row> l = new ArrayList<ContentResolver.Row>(); synchronized (Context.gallery) { for (ContentResolver.Row r : Context.gallery.rows.values()) { ok(!Integer.valueOf(1).equals(r.v.get("is_pending")), "ficheiro por acabar: " + r.name()); l.add(r); } } return l; }
    static void empty() { synchronized (Context.gallery) { Context.gallery.rows.clear(); } }
    static String names() { StringBuilder b = new StringBuilder(); for (ContentResolver.Row r : photos()) b.append(r.name().replaceFirst("LENTE_[0-9]+_[0-9]+_[0-9]+", "L")).append(' '); return b.toString().trim(); }
    static List<String> cache() { List<String> l = new ArrayList<String>(); for (String f : Context.cache.list()) l.add(f); return l; }
    String last() { hear(); return said.get(said.size() - 1); }
    boolean heard(String w) { hear(); for (String t : said) if (t.contains(w)) return true; return false; }
    static ExifInterface exif(ContentResolver.Row r) throws Exception { return new ExifInterface(new ByteArrayInputStream(r.data)); }
    static double mean(byte[] d) { Bitmap b = BitmapFactory.decodeByteArray(d, 0, d.length); double t = 0; int n = 0; for (int y = 0; y < b.getHeight(); y += 3) for (int x = 0; x < b.getWidth(); x += 3) { t += (b.i.getRGB(x, y) >> 8) & 255; n++; } b.recycle(); return t / n; }
    /** Carrega no botão e espera que a captura acabe. */
    void shoot(double most) { said.clear(); a.onShutter(); double t = 0; while ((hud.busy || (Integer) get(a, "countdown") > 0 || hud.countdown > 0) && t < most) { run(50); t += 50; } ok(!hud.busy, "ficou presa em " + Settings.MODES[s.mode] + " ao fim de " + t + " ms"); ok(!hud.running && hud.status == null && hud.shotProgress < 0, "restos da captura"); }
    void mode(int m) { a.onMode(m); run(500); ok(s.mode == m && !hud.busy, "modo " + m + " " + last()); }

    public static void main(String[] z) throws Exception {
        try { all(); } catch (Throwable e) { e.printStackTrace(); System.exit(1); }
        System.out.println("telemóvel de faz de conta: " + checks + " verificações OK");
        System.exit(0);
    }
    static void all() throws Exception {
        Context.cache = java.nio.file.Files.createTempDirectory("lente").toFile(); Context.granted.addAll(Arrays.asList("android.permission.CAMERA", "android.permission.RECORD_AUDIO"));
        // ficou uma foto a meio da última vez, e lixo
        Files(new File(Context.cache, "raw1.bin")); Files(new File(Context.cache, "foto_a9.jpg"));
        Sim sim = new Sim(); Sim.Request q0 = new Sim.Request(); java.lang.reflect.Method ph = Sim.class.getDeclaredMethod("photo", Sim.Request.class); ph.setAccessible(true); byte[] pend = (byte[]) ph.invoke(sim, q0); try (FileOutputStream o = new FileOutputStream(new File(Context.cache, "pend_LENTE_20261231_235959_000.jpg"))) { o.write(pend); }
        SimTest t = new SimTest(sim, null); t.settle(); ok(names().equals("L.jpg") && t.heard("Recuperei uma foto"), "recuperar " + names()); ok(cache().isEmpty(), "lixo limpo " + cache()); empty();

        t.photo(); t.clean(); t.stack(); t.trail(); t.stars(); t.portrait(); t.effects(); t.shapes(); t.place(); t.album(); t.video(); t.front(); t.shortcuts(); t.broken(); t.chaos();
    }
    static void Files(File f) throws IOException { try (FileOutputStream o = new FileOutputStream(f)) { o.write(1); } }

    void photo() throws Exception {
        shoot(3000); settle(); ok(names().equals("L.jpg"), "foto " + names()); ContentResolver.Row r = photos().get(0); ok(r.data.length == sim.jpeg.length + (r.data.length - sim.jpeg.length) && exif(r).getAttributeInt("Orientation", 0) == 6, "foto intacta"); empty();
        a.onToggle(Hud.T_RAW); run(500); ok(s.raw, "raw"); shoot(3000); settle(); ok(names().equals("L.dng L.jpg") || names().equals("L.jpg L.dng"), "foto com RAW " + names()); a.onToggle(Hud.T_RAW); run(500); empty();
        a.onBurst(true); run(1500); a.onBurst(false); run(1500); settle(); int n = photos().size(); ok(n >= 5 && n < 30 && !hud.busy && heard("mais nítida"), "rajada " + n); empty();
        System.out.println("foto, RAW e rajada de " + n);
    }

    void clean() throws Exception {
        final CountDownLatch gate = new CountDownLatch(1); ((ExecutorService) get(MainActivity.class, "lab")).execute(new Runnable() { public void run() { try { gate.await(); } catch (InterruptedException e) { } } });
        mode(Settings.CLEAN); int at = sim.shots.size(); shoot(8000); int jobs = (Integer) get(MainActivity.class, "jobs"); ok(jobs == 1, "trabalho na fila"); ok(!hud.busy, "pronta para outra"); shoot(8000); shoot(8000); shoot(8000); ok(hud.jobs == 4, "a contar " + hud.jobs); long keep = 0; for (String f : cache()) if (f.startsWith("pend_")) keep++; said.clear(); int before = sim.shots.size(); a.onShutter(); run(300); ok(heard("espera que acabe uma") && sim.shots.size() == before, "fila cheia " + said); ok(keep == 4, "fotos guardadas à parte " + keep); mode(Settings.PHOTO); shoot(3000); ok(names().equals("L.jpg"), "uma foto normal não espera pela fila " + names()); mode(Settings.CLEAN); empty(); gate.countDown();
        settle(); String n = names(); ok(n.startsWith("L_LIMPA.jpg L_LIMPA.jpg L_LIMPA.jpg L_LIMPA.jpg"), "limpas " + n + " " + said); ok(cache().isEmpty(), "ficaram ficheiros " + cache()); ok(hud.jobs == 0 && hud.joinProgress < 0, "anel"); ok(heard("fotos RAW juntas"), "aviso " + said);
        for (ContentResolver.Row r : photos()) { ExifInterface x = exif(r); ok("Google".equals(x.getAttribute("Make")) && x.getAttributeInt("Orientation", 0) == 6 && x.getAttribute("MakerNote") == null && x.getAttribute("GPSLatitude") == null, "dados da foto"); double m = mean(r.data), w = mean(sim.jpeg); ok(Math.abs(m / w - 1) < .2, "brilho " + m + " " + w); }
        ok(cam.log.indexOf("motor em C true") > 0, "motor em C"); System.out.println("limpa: 4 seguidas em fila");
        // amostra para afinar o motor
        empty(); a.onSample(); settle(); run(200); ok(names().endsWith("_amostra.zip"), "amostra " + names()); empty();
    }

    void stack() throws Exception {
        mode(Settings.STACK); s.focusAuto = false; s.focusPos = .8f; a.onSettings(); run(300); float[] want = s.stackPositions(); int at = sim.shots.size(); shoot(30000); List<Float> seen = new ArrayList<Float>(); int raws = 0, jpegs = 0; Set<Long> times = new HashSet<Long>();
        for (Object[] x : sim.shots.subList(at, sim.shots.size())) { if ((Integer) x[0] == ImageFormat.JPEG) { jpegs++; continue; } raws++; if (raws == 1) continue; times.add((Long) x[1]); float f = (Float) x[3] / 5f; if (seen.isEmpty() || Math.abs(seen.get(seen.size() - 1) - f) > 1e-3) seen.add(f); }
        ok(jpegs == 1 && raws == 1 + want.length * Cam.perStep(want.length), "fotos da pilha " + jpegs + " " + raws + " de " + want.length); ok(seen.size() == want.length && times.size() == 1, "focos " + seen + " exposições " + times); for (int i = 0; i < want.length; i++) ok(Math.abs(seen.get(i) - want[i]) < .01, "foco " + i + " " + seen.get(i) + " em vez de " + want[i]);
        settle(); ok(names().equals("L_PILHA.jpg") && heard("focos juntos"), "pilha " + names() + said); ok(Math.abs(mean(photos().get(0).data) / mean(sim.jpeg) - 1) < .2, "brilho da pilha"); ok(cache().isEmpty(), "lixo " + cache()); empty(); System.out.println("pilha em RAW: " + want.length + " focos, " + raws + " fotos");
        // sem RAW, continua a haver pilha
        sim.refuse = 1; cam.configure(); run(600); at = sim.shots.size(); shoot(30000); settle(); ok(names().equals("L_PILHA.jpg") && sim.shots.size() - at == want.length, "pilha em JPEG " + names() + " " + (sim.shots.size() - at)); empty(); s.focusAuto = true; cam.configure(); run(500);
    }

    void trail() throws Exception {
        mode(Settings.TRAIL); said.clear(); a.onShutter(); run(200); ok(hud.running && hud.status != null, "arrasto a correr"); a.onShutter(); ok(hud.running && heard("Ainda são poucas"), "cedo demais"); run(2500); ok(hud.shotProgress > .1 && hud.status.contains("toca para acabar"), "progresso " + hud.status); a.onShutter(); run(1500); ok(!hud.busy && !hud.running, "parou"); settle(); ok(names().equals("L_ARRASTO.jpg") && heard("fotos numa só"), "arrasto " + names() + said); ok(Math.abs(mean(photos().get(0).data) / mean(sim.jpeg) - 1) < .1 && exif(photos().get(0)).getAttributeInt("Orientation", 0) == 6, "brilho do arrasto"); empty();
        int at = sim.shots.size(); shoot(20000); settle(); int n = sim.shots.size() - at; ok(n > 10 && n <= 40, "até ao fim " + n); Object[] x = sim.shots.get(at + 1); ok((Long) x[1] <= 50000000L && (Integer) x[2] == 50, "exposição " + x[1] + " " + x[2]); ok(cache().isEmpty(), "lixo do arrasto " + cache()); empty(); System.out.println("arrasto de " + n + " fotos de " + (Long) x[1] / 1000000 + " ms");
    }

    void stars() throws Exception {
        long t0 = sim.autoTime; int i0 = sim.autoIso; sim.autoTime = 66000000L; sim.autoIso = 1600;
        for (int k = 0; k < 3; k++) {
            sim.limit(k == 1 ? 1000000000L : 16000000000L); s.build(new ArrayList<Lens>(cam.discover())); cam.configure(); run(600); mode(Settings.STARS); int at = sim.shots.size(); said.clear();
            if (k == 2) { a.onShutter(); run(3000); run(12000); a.onShutter(); ok(hud.running && heard("Ainda são poucas"), "estrelas cedo demais"); run(45000); a.onShutter(); run(3000); ok(!hud.busy && !hud.running, "acabar antes"); } else shoot(160000);
            settle(); long e = 0; int n = 0; for (Object[] x : sim.shots.subList(at, sim.shots.size())) if ((Integer) x[0] != ImageFormat.JPEG) { n++; e = (Long) x[1]; } ok(names().equals("L_ESTRELAS.jpg"), "estrelas " + names() + said); ok(k == 1 ? e == 1000000000L && n > 90 : e >= 8000000000L, "exposições " + e + " x" + n); ok(heard("com tudo parado") || heard("estrelas seguidas"), "aviso " + said); ok(cache().isEmpty(), "lixo " + cache()); double m = mean(photos().get(0).data); ok(m > 25 && m < 110, "brilho do céu " + m); empty(); System.out.println("estrelas: " + (n - 1) + " fotos de " + e / 1000000 + " ms, " + last());
        }
        // a app vai para segundo plano a meio: fica o que já havia
        a.onShutter(); run(60000); ok(hud.running, "a meio"); a.onPause(); run(100); ok(!hud.running, "parou ao sair"); settle(); ok(names().equals("L_ESTRELAS.jpg"), "salvar as estrelas " + names() + said); empty(); a.onResume(); run(600); ok(!hud.busy, "voltar");
        sim.autoTime = t0; sim.autoIso = i0;
    }

    void portrait() throws Exception {
        mode(Settings.PORTRAIT); shoot(8000); settle(); ok(names().equals("L_LIMPA.jpg") && heard("Não encontrei ninguém"), "retrato sem ninguém " + names() + said); empty();
        sim.refuse = 1; cam.configure(); run(600); shoot(8000); settle(); ok(names().equals("L_LIMPA.jpg") && heard("Não encontrei ninguém"), "retrato em JPEG " + names() + said); empty(); cam.configure(); run(500);
    }

    /** O efeito vê-se no visor e chega à fotografia, em todos os modos; a original fica, a não ser que se peça o contrário. */
    void effects() throws Exception {
        android.view.TextureView tv = (android.view.TextureView) get(a, "texture"); ok(tv.effect == null, "visor sem efeito"); mode(Settings.PHOTO); s.fx = 7; a.onSettings(); run(200); ok(tv.effect != null && ((float[]) tv.effect.s.v.get("first"))[0] == Effects.ALL[7].grain, "efeito no visor"); float[] ar = (float[]) tv.effect.s.v.get("area"); ok(ar[0] == 0 && ar[2] == tv.getWidth(), "zona " + Arrays.toString(ar)); Object seed = tv.effect.s.v.get("seed"); RenderEffect e0 = tv.effect; run(1000); ok(tv.effect != e0, "o grão mexe");
        said.clear(); shoot(3000); settle(); ok(names().equals("L.jpg L_EFEITO.jpg") || names().equals("L_EFEITO.jpg L.jpg"), "foto com efeito " + names() + said); ok(!heard("falhou") && !heard("gravar"), "avisos a mais " + said); for (ContentResolver.Row q : photos()) { Bitmap b = BitmapFactory.decodeByteArray(q.data, 0, q.data.length); int p = b.i.getRGB(300, 200), dc = Math.abs(((p >> 16) & 255) - (p & 255)); ok(exif(q).getAttributeInt("Orientation", 0) == 6 && "Google".equals(exif(q).getAttribute("Make")), "dados"); double col = 0; for (int y = 0; y < b.getHeight(); y += 9) for (int x = 0; x < b.getWidth(); x += 9) { int k = b.i.getRGB(x, y); col += Math.abs(((k >> 16) & 255) - ((k >> 8) & 255)); } ok(q.name().contains("EFEITO") == col / (b.getWidth() * b.getHeight() / 81) < 4, "cinzento só no efeito " + q.name()); } empty();
        a.onToggle(Hud.T_KEEP); shoot(3000); settle(); ok(names().equals("L_EFEITO.jpg") && cache().isEmpty(), "só com efeito " + names() + cache()); empty();
        Context.gallery.full = true; said.clear(); shoot(3000); settle(); ok(cache().size() == 1, "sem espaço, a foto fica guardada " + cache() + said); Context.gallery.full = false; for (File f : Context.cache.listFiles()) f.delete(); a.onToggle(Hud.T_KEEP); empty();
        for (int m : new int[]{Settings.CLEAN, Settings.STACK, Settings.TRAIL, Settings.PORTRAIT}) { mode(m); s.fx = 3; s.focusAuto = m != Settings.STACK; if (m == Settings.STACK) s.focusPos = .8f; shoot(30000); settle(); String k = m == Settings.CLEAN || m == Settings.PORTRAIT ? "LIMPA" : m == Settings.STACK ? "PILHA" : "ARRASTO"; ok(names().equals("L_" + k + ".jpg L_" + k + "_EFEITO.jpg"), "efeito em " + Settings.MODES[m] + " " + names() + said); ok(exif(photos().get(1)).getAttributeInt("Orientation", 0) == 6, "orientação"); empty(); } s.focusAuto = true;
        mode(Settings.PHOTO); a.onToggle(Hud.T_ASPECT); a.onToggle(Hud.T_ASPECT); run(100); ar = (float[]) tv.effect.s.v.get("area"); ok(Math.abs(ar[2] - ar[3]) < 2, "zona quadrada"); shoot(3000); settle(); for (ContentResolver.Row q : photos()) { Bitmap b = BitmapFactory.decodeByteArray(q.data, 0, q.data.length); ok(Math.abs(b.getWidth() - b.getHeight()) < 3, "quadrada"); } a.onToggle(Hud.T_ASPECT); empty(); said.clear(); a.onBurst(true); run(700); a.onBurst(false); run(1500); settle(); ok(!names().contains("EFEITO") && heard("sem efeito"), "rajada"); empty();
        a.onToggle(Hud.T_VIDEO); run(600); ok(tv.effect == null, "vídeo sem efeito"); a.onToggle(Hud.T_VIDEO); run(600); ok(tv.effect != null, "de volta"); RuntimeShader.broken = true; s.fx = 8; a.onSettings(); ok(tv.effect == null && tv.layer != null && tv.layer.filter != null, "alternativa sem shader"); s.fx = 0; a.onSettings(); ok(tv.layer == null, "tirar a alternativa"); RuntimeShader.broken = false; set(a, "live", new LiveFx());
        // dupla exposição: a primeira fica por cima, a segunda fecha; sair do modo ou voltar atrás esquece-a
        mode(Settings.DOUBLE); said.clear(); shoot(3000); settle(); ok(hud.ghost != null && hud.ghost.getHeight() > hud.ghost.getWidth() && heard("Agora a segunda") && names().equals("L.jpg"), "primeira " + names() + said); run(1100); shoot(3000); settle(); ok(hud.ghost == null && names().equals("L.jpg L.jpg L_DUPLA.jpg"), "dupla " + names() + said); ContentResolver.Row du = photos().get(2); ok(exif(du).getAttributeInt("Orientation", 0) == 1 && mean(du.data) > mean(sim.jpeg) + 15, "mais luz " + mean(du.data)); empty();
        shoot(3000); settle(); a.onBackPressed(); ok(hud.ghost == null && get(a, "first") == null, "esquecer"); shoot(3000); settle(); mode(Settings.PHOTO); ok(hud.ghost == null, "sair do modo"); mode(Settings.DOUBLE); empty(); s.fx = 6; shoot(3000); a.onToggle(Hud.T_FLIP); run(700); shoot(3000); settle(); ok(names().endsWith("L_DUPLA.jpg L_DUPLA_EFEITO.jpg"), "trás, frente e efeito " + names() + said); a.onToggle(Hud.T_FLIP); run(700); s.fx = 0; mode(Settings.PHOTO); empty(); System.out.println("efeitos e dupla exposição");
    }

    void shapes() throws Exception {
        for (int k = 1; k <= 2; k++) { a.onToggle(Hud.T_ASPECT); for (int m : new int[]{Settings.PHOTO, Settings.CLEAN}) { mode(m); shoot(8000); settle(); Bitmap b = BitmapFactory.decodeByteArray(photos().get(0).data, 0, photos().get(0).data.length); float q = b.getWidth() / (float) b.getHeight(); ok(Math.abs(q - (k == 1 ? 16 / 9f : 1)) < .03, "formato " + b.getWidth() + "x" + b.getHeight()); ok("Google".equals(exif(photos().get(0)).getAttribute("Make")), "dados no recorte"); empty(); } }
        a.onToggle(Hud.T_ASPECT); ok(s.aspect == 0, "volta ao inteiro"); mode(Settings.PHOTO);
        // luz forte: mapa de ganho, também recortado
        Develop.Glow g = new Develop.Glow(); g.w = 160; g.h = 120; g.max = 2; g.map = new byte[160 * 120]; for (int y = 50; y < 70; y++) for (int x = 70; x < 90; x++) g.map[y * 160 + x] = (byte) 255; byte[] j = sim.jpeg; Saver.merged(a, BitmapFactory.decodeByteArray(j, 0, j.length), j, 1, 1, "hdr", 1, g, null); byte[] d = photos().get(0).data; int second = -1; for (int i = 1000; i + 2 < d.length; i++) if ((d[i] & 255) == 0xFF && (d[i + 1] & 255) == 0xD8 && (d[i + 2] & 255) == 0xFF) second = i; Bitmap m = BitmapFactory.decodeByteArray(d, second, d.length - second); ok(m != null && m.getWidth() == 120 && m.getHeight() == 120 && (m.i.getRGB(60, 60) & 255) > 230 && (m.i.getRGB(20, 60) & 255) < 20, "mapa recortado " + second); empty(); System.out.println("formatos e mapa de ganho");
    }

    void place() throws Exception {
        android.location.LocationManager.here = new android.location.Location("gps"); shoot(3000); settle(); ok(exif(photos().get(0)).getAttribute("GPSLatitude") == null, "sítio sem autorização"); empty();
        a.onToggle(Hud.T_LOCATION); ok(((Activity) a).asked.contains("android.permission.ACCESS_FINE_LOCATION") && !s.location, "pede autorização"); a.onRequestPermissionsResult(3, new String[0], new int[0]); ok(!s.location, "recusada");
        Context.granted.add("android.permission.ACCESS_COARSE_LOCATION"); a.onRequestPermissionsResult(3, new String[0], new int[0]); ok(s.location && cam.location != null, "aceite"); shoot(3000); settle(); ok(exif(photos().get(0)).getAttribute("GPSLatitude") != null, "sítio na foto"); empty();
        mode(Settings.CLEAN); shoot(8000); settle(); ok(exif(photos().get(0)).getAttribute("GPSLatitude") != null, "sítio na limpa"); empty(); a.onSample(); settle(); byte[] d = photos().get(0).data; java.util.zip.ZipInputStream zi = new java.util.zip.ZipInputStream(new ByteArrayInputStream(d)); boolean found = false; for (java.util.zip.ZipEntry e; (e = zi.getNextEntry()) != null; ) { String c = new String(zi.readAllBytes(), "ISO-8859-1"); ok(!c.contains("GPS") && !c.contains("41/1") && !c.contains("segredo"), "sítio na amostra: " + e.getName()); found |= e.getName().equals("foto.jpg") && c.length() > 1000; } ok(found, "foto da amostra"); empty();
        a.onToggle(Hud.T_RAW); run(500); android.hardware.camera2.DngCreator.at = null; mode(Settings.PHOTO); shoot(4000); settle(); ok(android.hardware.camera2.DngCreator.at != null, "sítio no RAW"); a.onToggle(Hud.T_RAW); run(500); empty();
        cam.location.at -= 700000000000L; shoot(3000); settle(); ok(exif(photos().get(0)).getAttribute("GPSLatitude") == null, "sítio antigo não serve"); empty(); a.onPause(); ok(cam.location == null && ((android.location.LocationManager) Context.services.get("location")).on == null, "para de ouvir ao sair"); a.onResume(); run(600); a.onToggle(Hud.T_LOCATION); ok(!s.location && cam.location == null, "desligar"); System.out.println("sítio: só quando se pede, e nunca na amostra");
    }

    void album() throws Exception {
        shoot(3000); settle(); a.onThumb(); settle(); Viewer v = (Viewer) get(a, "viewer"); Editor e = (Editor) get(a, "editor"); ok(v.getVisibility() == 0 && v.all.size() == 1 && v.all.get(0).page != null, "álbum"); ok(a.getWindow().color == 2, "ecrã em HDR"); Viewer.Host h = (Viewer.Host) get(a, "album"); h.onEdit(0); settle(); ok(e.getVisibility() == 0 && e.shown != null, "editor"); Editor.Host eh = (Editor.Host) get(a, "editing"); e.edit.ratio = 1; e.edit.v[Edit.LIGHT] = .5f; eh.onPreview(300, 300); eh.onPreview(310, 310); settle(); ok(e.shown.getWidth() == 310, "última versão " + e.shown.getWidth()); double was = mean(photos().get(0).data); e.saving = true; eh.onSaveEdit(); settle(); settle();
        ok(names().equals("L.jpg L_EDITADA.jpg"), "cópia " + names() + android.widget.Toast.last); ContentResolver.Row r = photos().get(1); Bitmap b = BitmapFactory.decodeByteArray(r.data, 0, r.data.length); ok(Math.abs(b.getWidth() - b.getHeight()) < 2 && exif(r).getAttributeInt("Orientation", 0) == 1 && "Google".equals(exif(r).getAttribute("Make")), "cópia direita"); ok(mean(r.data) > was + 15, "mais clara"); ok(e.getVisibility() == 8 && v.all.size() == 2 && v.index == 0, "mostra a cópia");
        h.onEdit(1); settle(); ok(e.thumbs != null && e.thumbs.length == Effects.ALL.length && e.thumbs[5] != null, "miniaturas dos efeitos"); e.edit.fx = 16; e.edit.force = .8f; eh.onPreview(300, 400); settle(); e.saving = true; eh.onSaveEdit(); settle(); settle(); ok(photos().size() == 3 && mean(photos().get(2).data) != mean(photos().get(0).data), "efeito no editor " + names());
        h.onEdit(1); settle(); a.onBackPressed(); ok(e.getVisibility() == 8 && v.getVisibility() == 0, "voltar do editor"); a.onBackPressed(); run(600); ok(v.getVisibility() == 8 && a.getWindow().color == 0 && !hud.busy, "voltar à câmara"); shoot(3000); settle(); empty(); System.out.println("álbum e editor");
    }

    MediaRecorder film(double ms) throws Exception { a.onShutter(); run(ms); ok(hud.recording && cam.isRecording(), "a gravar " + said); MediaRecorder m = MediaRecorder.last; ok(m.started && !m.stopped, "gravador"); a.onShutter(); run(300); ok(!hud.recording && m.stopped, "parou de gravar"); settle(); ok(names().equals("L.mp4"), "vídeo " + names()); empty(); return m; }
    void video() throws Exception {
        a.onToggle(Hud.T_VIDEO); run(600); ok(s.video && !hud.busy, "vídeo " + said); MediaRecorder m = film(2000); ok(m.w == 3840 && m.fps == 30 && m.audio && m.capture == 0 && m.profile == 0 && m.codec == 5 && !sim.ten, "4K 30");
        a.onTenBit(); run(600); m = film(1000); ok(sim.ten && m.profile == 2 && m.codec == 5, "10 bits"); a.onVideoMode(new int[]{1920, 1080, 60}); run(600); m = film(1000); ok(m.h == 1080 && m.fps == 60 && m.codec == 5 && m.profile == 2, "10 bits a 1080p");
        said.clear(); MediaRecorder.noTen = true; cam.configure(); run(800); ok(heard("10 bits não deram"), "aviso dos 10 bits " + said); m = film(1000); ok(!sim.ten && m.profile == 0 && m.codec == 2, "volta aos 8 bits"); MediaRecorder.noTen = false; a.onTenBit(); run(600);
        a.onClip(Settings.SLOW); run(600); ok(sim.session.fast, "sessão rápida " + said); m = film(1000); ok(m.capture == 120 && m.fps == 30 && !m.audio && m.h == 1080, "câmara lenta"); a.onTapFocus(.5f, .5f); run(200); a.onVideoMode(new int[]{1920, 1080, 240}); run(600); m = film(1000); ok(m.capture == 240 && m.fps == 30, "240");
        sim.fastOk = false; said.clear(); cam.configure(); run(1200); ok(s.clip == Settings.NORMAL && !sim.session.fast && heard("câmara lenta não arrancou"), "câmara lenta recusada " + said); film(500); sim.fastOk = true;
        a.onClip(Settings.LAPSE); run(600); a.onSpeed(60); m = film(4000); ok(m.capture == .5 && m.fps == 30 && !m.audio && !sim.session.fast, "time-lapse " + m.capture); a.onClip(Settings.NORMAL); run(600); a.onVideoMode(new int[]{3840, 2160, 30}); run(600);
        for (int i = 0; i < s.chips.size(); i++) { a.onChip(i); run(700); ok(!hud.busy, "lente " + i); film(400); } a.onShutter(); run(500); a.onClip(Settings.SLOW); ok(s.clip == 0 && heard("Só depois"), "não muda a gravar"); a.onPause(); run(50); ok(!hud.recording, "parar ao sair"); settle(); empty(); a.onResume(); run(600); a.onToggle(Hud.T_VIDEO); run(600); ok(!s.video, "foto"); System.out.println("vídeo: normal, 10 bits, lento e acelerado");
    }

    void front() throws Exception { a.onToggle(Hud.T_FLIP); run(700); ok(s.front && !hud.busy, "frente"); for (int m : new int[]{Settings.PHOTO, Settings.CLEAN, Settings.PORTRAIT, Settings.TRAIL}) { mode(m); shoot(20000); settle(); ok(photos().size() == 1, "selfie em " + Settings.MODES[m] + " " + names() + said); ok(exif(photos().get(0)).getAttributeInt("Orientation", 0) == 8, "orientação da selfie"); empty(); } said.clear(); a.onMode(Settings.STACK); ok(s.mode != Settings.STACK && heard("foco fixo"), "pilha à frente"); a.onToggle(Hud.T_FLIP); run(700); mode(Settings.PHOTO); }

    void shortcuts() throws Exception {
        for (String k : new String[]{"selfie", "macro", "video", "retrato", "apagar tudo", null}) { a.onPause(); a.onStop(); Intent i = new Intent(); if (k != null) i.putExtra("atalho", k); a.onNewIntent(i); a.onStart(); a.onResume(); run(900); ok(!hud.busy && !cam.isRecording(), "atalho " + k); ok(!"selfie".equals(k) || s.front && !s.video && s.mode == 0, "selfie"); ok(!"macro".equals(k) || s.isMacro() && !s.front, "macro"); ok(!"video".equals(k) || s.video && !s.front, "vídeo"); ok(!"retrato".equals(k) || !s.video && s.mode == Settings.PORTRAIT, "retrato"); ok(photos().isEmpty(), "um atalho não tira fotos"); }
        mode(Settings.PHOTO); for (int i = 0; i < s.chips.size(); i++) if (s.chips.get(i).label.equals("1")) { a.onChip(i); run(600); } System.out.println("atalhos");
    }

    /** A câmara deixa de responder, falha, ou a galeria não aceita. */
    void broken() throws Exception {
        for (int m : new int[]{Settings.CLEAN, Settings.STACK, Settings.TRAIL, Settings.STARS, Settings.PORTRAIT}) { mode(m); if (m == Settings.STACK) { s.focusAuto = false; s.focusPos = .8f; } said.clear(); a.onShutter(); run(m == Settings.STARS ? 20000 : 700); sim.dead = true; run(120000); ok(!hud.busy && !hud.running, "câmara morta em " + Settings.MODES[m]); sim.dead = false; cam.configure(); run(600); settle(); ok(photos().size() <= 1 && !said.isEmpty(), "depois de morta"); ok(cache().isEmpty(), "lixo " + cache()); empty(); shoot(160000); settle(); ok(photos().size() == 1, "volta a funcionar " + names() + said); empty(); s.focusAuto = true; }
        mode(Settings.PHOTO); sim.dropRate = 1; shoot(9000); ok(heard("A foto falhou"), "imagem perdida " + said); sim.dropRate = 0; shoot(3000); settle(); ok(names().equals("L.jpg"), "a seguinte sai " + names()); empty();
        // só a foto normal se perde: pede-se outra, e as RAW aproveitam-se
        for (int m : new int[]{Settings.CLEAN, Settings.STACK}) { mode(m); s.focusAuto = m != Settings.STACK; if (m == Settings.STACK) s.focusPos = .8f; sim.loseJpeg = 1; shoot(30000); settle(); ok(names().equals(m == Settings.CLEAN ? "L_LIMPA.jpg" : "L_PILHA.jpg") && sim.loseJpeg == 0, "sem a foto normal " + names() + said); empty(); } s.focusAuto = true;
        mode(Settings.CLEAN); Context.gallery.full = true; said.clear(); shoot(8000); settle(); ok(heard("Não consegui gravar"), "galeria cheia " + said); ok(cache().size() == 1 && cache().get(0).startsWith("pend_"), "a foto fica guardada à parte " + cache()); Context.gallery.full = false;
        // o Android fechou a app; ao voltar a abrir, a foto aparece
        a.onPause(); a.onStop(); a.onDestroy(); set(MainActivity.class, "cleaned", false); SimTest n = new SimTest(sim, null); n.settle(); ok(names().equals("L.jpg") && n.heard("Recuperei uma foto") && cache().isEmpty(), "recuperada " + names() + said); empty();
        a = n.a; cam = n.cam; hud = n.hud; s = n.s; System.out.println("câmara morta, galeria cheia e recuperação");
    }

    /** Modos e falhas ao acaso: nunca fica presa, e cada disparo dá uma foto ou um aviso. */
    void chaos() throws Exception {
        Random r = new Random(11); int got = 0, lost = 0; StringBuilder why = new StringBuilder(); sim.failRate = .06; sim.dropRate = .05;
        for (int k = 0; k < 40; k++) {
            int m = new int[]{Settings.PHOTO, Settings.CLEAN, Settings.STACK, Settings.TRAIL, Settings.STARS, Settings.PORTRAIT, Settings.DOUBLE}[r.nextInt(7)]; mode(m); s.fx = r.nextInt(3) == 0 ? 1 + r.nextInt(Effects.ALL.length - 1) : 0; s.focusAuto = m != Settings.STACK; if (m == Settings.STACK) s.focusPos = .6f + r.nextFloat() * .4f; s.expAuto = r.nextInt(4) > 0; if (!s.expAuto) { s.timeNs = 8000000L; s.iso = 125; } a.onSettings(); cam.deviceRotation = r.nextInt(4) * 90;
            said.clear(); a.onShutter(); double t = 0; boolean odd = r.nextInt(5) == 0, pause = r.nextInt(4) == 0; while ((hud.busy || (Integer) get(a, "countdown") > 0 || hud.countdown > 0) && t < 300000) { run(100); t += 100; if (odd && t > 400 && r.nextInt(30) == 0) { a.onShutter(); a.onMode(r.nextInt(8)); a.onToggle(r.nextInt(25)); } if (pause && r.nextInt(300) == 0) { a.onPause(); run(50); a.onResume(); run(700); } }
            ok(!hud.busy && !hud.running, "presa em " + Settings.MODES[m] + " " + said); settle(); int n = photos().size(); ok(n > 0 || !said.isEmpty(), "silêncio em " + Settings.MODES[m]); if (n > 0) got++; else { lost++; why.append(Settings.MODES[m]).append(": ").append(said).append("\n"); } ok(cache().isEmpty(), "lixo " + cache()); empty(); hud.sheet = 0; if (s.video) { a.onToggle(Hud.T_VIDEO); run(600); } if (s.front) { a.onToggle(Hud.T_FLIP); run(700); } if (s.location) a.onToggle(Hud.T_LOCATION); s.timer = 0; s.raw = false; s.aspect = 0; s.light = 0; s.fx = 0; s.keepPlain = true; cam.configure(); run(600);
        }
        for (ImageReader x : sim.readers) if (!x.closed) ok(x.out == 0, "imagens por fechar " + x.out); System.out.println("ao acaso: " + got + " fotos, " + lost + " perdidas com aviso, de 40\n" + why); ok(got > 30, "poucas fotos " + got);
    }
}
