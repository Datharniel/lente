package io.github.datharniel.lente;
import android.content.Context; import android.graphics.Bitmap; import android.graphics.Rect; import android.view.MotionEvent;
import java.awt.image.BufferedImage; import java.io.File; import java.util.*;

/** Passa, amplia e fecha fotos com toques simulados. */
class ViewerTest {
    static void ok(boolean b, String m) { UiTest.ok(b, m); }
    static class H implements Viewer.Host {
        String last = ""; Viewer v; int[][] size = {{3072, 4080}, {12000, 3000}, {1080, 1920}, {4080, 3072}, {3072, 4080}}; int loads;
        public void onLoad(int i) { loads++; Viewer.Page p = new Viewer.Page(); int[] z = size[i]; p.w = z[0]; p.h = z[1]; int k = 4; p.base = new Bitmap(UiTest.scene(z[0] / k, z[1] / k, i % 2 == 0)); v.all.get(i).page = p; }
        public void onDetail(int i, int l, int t, int r, int b, int s) { last = "detail"; Viewer.Page p = v.all.get(i).page; ok(l >= 0 && t >= 0 && r <= p.w && b <= p.h && r > l && b > t && s >= 1, "zona"); p.area.set(l, t, r, b); BufferedImage all = UiTest.scene(p.w / 4, p.h / 4, i % 2 == 0), d = new BufferedImage((r - l) / s, (b - t) / s, 1); java.awt.Graphics2D g = d.createGraphics(); g.scale(4. / s, 4. / s); g.translate(-l / 4., -t / 4.); g.drawImage(all, 0, 0, null); p.detail = new Bitmap(d); }
        public void onShare(int i) { last = "share" + i; } public void onRemove(int i) { last = "remove" + i; } public void onOpen(int i) { last = "open" + i; } public void onClose() { last = "close"; } public void onEdit(int i) { last = "edit" + i; }
    }
    static void drag(Viewer v, float x, float y, float dx, float dy) { v.onTouchEvent(new MotionEvent(0, x, y)); for (int k = 1; k <= 12; k++) v.onTouchEvent(new MotionEvent(2, x + dx * k / 12, y + dy * k / 12)); v.onTouchEvent(new MotionEvent(1, x + dx, y + dy)); settle(v); }
    static void settle(Viewer v) { for (int k = 0; k < 60; k++) v.draw(new android.graphics.Canvas(new BufferedImage(8, 8, 2))); }
    static void tap(Viewer v, float x, float y) { v.onTouchEvent(new MotionEvent(0, x, y)); v.onTouchEvent(new MotionEvent(1, x, y)); }
    static void shot(Viewer v, String n) throws Exception { BufferedImage i = new BufferedImage(v.getWidth(), v.getHeight(), 2); v.draw(new android.graphics.Canvas(i)); javax.imageio.ImageIO.write(i, "png", new File("build/ui/" + n + ".png")); }

    static void run(Context c, int w, int h) throws Exception {
        H host = new H(); Viewer v = new Viewer(c, host); host.v = v; v.size(w, h); v.setInsets(118, 63, 0); float d = c.r.m.density;
        List<Viewer.Entry> l = new ArrayList<Viewer.Entry>(); for (int i = 0; i < 5; i++) l.add(new Viewer.Entry((i + 1) + " jan 2027, 16:19", i == 2)); v.show(l, 0); ok(host.loads == 2, "pede só as vizinhas"); shot(v, "fotos-1");
        drag(v, 800, 1200, 500, 10); ok(v.index == 0, "não há anterior"); drag(v, 800, 1200, -120, 10); settle(v); ok(v.index <= 1, "puxão curto"); v.show(l, 0);
        drag(v, 800, 1200, -600, 30); ok(v.index == 1, "seguinte " + v.index); shot(v, "fotos-pano");
        tap(v, 300, 1200); tap(v, 300, 1200); ok(v.scale > 6 && host.last.equals("detail"), "duplo toque enche o ecrã " + v.scale); shot(v, "fotos-zoom"); drag(v, 800, 1200, -500, 0); ok(v.index == 1 && v.ox != 0, "ampliada, move-se"); float was = v.ox; drag(v, 200, 1200, 700, 0); ok(v.ox > was, "volta"); for (int i = 0; i < 20; i++) drag(v, 900, 1200, -800, 0); ok(v.index >= 2, "na borda passa à seguinte " + v.index);
        v.show(l, 2); tap(v, w / 2f, h / 2f); ok(host.last.equals("open2"), "vídeo"); shot(v, "fotos-video");
        for (int i = 0; i < 4; i++) { if (i == 1) host.last = ""; tap(v, w / 2f + (i - 1.5f) * Math.min(100 * d, w / 4.2f), h - 63 - 44 * d); ok(host.last.equals(new String[]{"share2", "", "remove2", "open2"}[i]), "botão " + i + host.last); } v.show(l, 1); tap(v, w / 2f - .5f * Math.min(100 * d, w / 4.2f), h - 63 - 44 * d); ok(host.last.equals("edit1"), "editar " + host.last); shot(v, "fotos-foto"); v.show(l, 2); tap(v, 30 * d, 118 + 30 * d); ok(host.last.equals("close"), "voltar"); host.last = "";
        v.show(l, 4); drag(v, 500, 900, 20, 700); ok(host.last.equals("close"), "puxar para baixo"); host.last = ""; drag(v, 500, 900, 10, 90); ok(host.last.equals(""), "puxão curto para baixo");
        v.onTouchEvent(new MotionEvent(0, 400, 1000)); v.onTouchEvent(new MotionEvent(5, 400, 1000, 600, 1000)); v.onTouchEvent(new MotionEvent(2, 300, 1000, 700, 1000)); v.onTouchEvent(new MotionEvent(6, 300, 1000, 700, 1000)); v.onTouchEvent(new MotionEvent(2, 700, 1000)); v.onTouchEvent(new MotionEvent(1, 700, 1000)); ok(Math.abs(v.scale - 2) < .01 && Math.abs(v.ox - 40) < 1, "pinça " + v.scale + " " + v.ox);
        v.removed(4); ok(v.index == 3 && v.all.size() == 4 && v.scale == 1, "apagar a última"); v.show(l.subList(0, 3), 1); v.removed(1); ok(v.index == 1 && v.all.size() == 2, "apagar a do meio"); v.removed(1); v.removed(0); ok(v.all.isEmpty(), "vazio"); settle(v);
        // zonas de uma foto deitada: cada canto vai parar ao sítio certo
        int W = 40, H = 30; for (int turn = 0; turn < 360; turn += 90) { int uw = turn % 180 == 0 ? W : H, uh = turn % 180 == 0 ? H : W; for (int y = 0; y < uh; y++) for (int x = 0; x < uw; x++) { int[] s = Viewer.source(x, y, x + 1, y + 1, W, H, turn); int ex = turn == 0 ? s[0] : turn == 90 ? H - 1 - s[1] : turn == 180 ? W - 1 - s[0] : s[1], ey = turn == 0 ? s[1] : turn == 90 ? s[0] : turn == 180 ? H - 1 - s[1] : W - 1 - s[0]; ok(s[2] - s[0] == 1 && s[3] - s[1] == 1 && s[0] >= 0 && s[1] >= 0 && s[2] <= W && s[3] <= H && ex == x && ey == y, "rodar " + turn); } }
    }
}
