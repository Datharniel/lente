package io.github.datharniel.lente;
import android.content.Context; import android.graphics.*; import android.view.MotionEvent;
import java.awt.image.BufferedImage; import java.io.File;

/** O ecrã de edição verdadeiro, com toques: régua, separadores, formatos, rodar, guardar. */
public class EditorTest {
    static int checks; static void ok(boolean b, String m) { checks++; if (!b) throw new AssertionError(m); }
    static class H implements Editor.Host { String last = ""; int w, h, ticks; public void onPreview(int w, int h) { this.w = w; this.h = h; } public void onSaveEdit() { last = "save"; } public void onCancelEdit() { last = "cancel"; } public void onTick() { ticks++; } }
    static void tap(Editor e, float x, float y) { e.onTouchEvent(new MotionEvent(0, x, y)); e.onTouchEvent(new MotionEvent(1, x, y)); }
    static void drag(Editor e, float x, float y, float dx, float dy) { e.onTouchEvent(new MotionEvent(0, x, y)); for (int i = 1; i <= 20; i++) e.onTouchEvent(new MotionEvent(2, x + dx * i / 20, y + dy * i / 20)); e.onTouchEvent(new MotionEvent(1, x + dx, y + dy)); }
    static void shot(Editor e, H h, FusionTest.Mem base, String name) throws Exception {
        FusionTest.Mem o = new FusionTest.Mem(h.w, h.h); e.edit.render(base, 0, o); BufferedImage p = new BufferedImage(h.w, h.h, 1); p.setRGB(0, 0, h.w, h.h, o.p, 0, h.w); e.shown = new Bitmap(p);
        BufferedImage i = new BufferedImage(e.getWidth(), e.getHeight(), 1); e.draw(new Canvas(i)); new File("build/ui").mkdirs(); javax.imageio.ImageIO.write(i, "png", new File("build/ui/" + name + ".png"));
    }
    public static void main(String[] a) throws Exception {
        int w = 1080, h = 2400; float d = 2.625f; Context c = new Context(); c.r.m.density = d; H host = new H(); Editor e = new Editor(c, host); e.size(w, h); e.setInsets(118, 63, 0);
        FusionTest.Mem base = FusionTest.of(UiTest.scene(1200, 1600, true)); e.open(null, 3072, 4080); ok(host.w > 700 && Math.abs(host.w / (float) host.h - 3072 / 4080f) < .01, "tamanho " + host.w + "x" + host.h);
        float tabs = h - 63 - 34 * d, ruler = tabs - 62 * d, ratio = ruler - 52 * d, top = 118 + 28 * d; RectF r = new RectF(); e.place(r); ok(r.top > top + 20 * d && r.bottom < ratio - 20 * d && r.left >= 0 && r.right <= w, "a foto tapa os botões");
        tap(e, w * .8f, top); ok(host.last.equals(""), "sem ajustes não guarda"); shot(e, host, base, "editar-0");
        for (int i = 0; i < 7; i++) { tap(e, w * (i + .5f) / 7, tabs); ok(e.tab == i, "separador " + i); }
        tap(e, w * 1.5f / 7, tabs); drag(e, w / 2f, ruler, -200, 0); ok(e.edit.v[Edit.LIGHT] > .15 && e.edit.v[Edit.LIGHT] < .25, "régua " + e.edit.v[Edit.LIGHT]); ok(host.ticks > 10, "vibração");
        drag(e, w / 2f, ruler, 201, 3); ok(Math.abs(e.edit.v[Edit.LIGHT]) < .02, "volta a zero " + e.edit.v[Edit.LIGHT]); drag(e, w / 2f, ruler, -9000, 0); ok(e.edit.v[Edit.LIGHT] == 1, "fim da régua"); tap(e, w / 2f, ratio); ok(e.edit.v[Edit.LIGHT] == 0 && e.edit.plain(), "tocar no valor repõe");
        tap(e, w * 3.5f / 7, tabs); drag(e, w / 2f, ruler, -400, 0); tap(e, w * 5.5f / 7, tabs); drag(e, w / 2f, ruler, -300, 0); shot(e, host, base, "editar-1");
        tap(e, w * .5f / 7, tabs); tap(e, w * 1.5f / 8, ratio); ok(e.edit.ratio == 1 && Math.abs(host.w - host.h) < 2, "quadrado"); drag(e, w / 2f, ruler, -150, 0); ok(e.edit.v[0] > .1, "endireitar"); shot(e, host, base, "editar-2");
        e.place(r); e.onTouchEvent(new MotionEvent(0, 400, r.centerY())); e.onTouchEvent(new MotionEvent(5, 400, r.centerY(), 500, r.centerY())); e.onTouchEvent(new MotionEvent(2, 300, r.centerY(), 600, r.centerY())); e.onTouchEvent(new MotionEvent(1, 300, r.centerY())); ok(Math.abs(e.edit.zoom - 3) < .05, "pinça " + e.edit.zoom);
        float x = e.edit.x; drag(e, 500, r.centerY(), 200, 0); ok(e.edit.x < x - .05, "arrastar o corte"); drag(e, 500, r.centerY(), 5000, 5000); ok(e.edit.x >= -1 && e.edit.y >= -1, "limites"); tap(e, w * 7.5f / 8, ratio); ok(e.edit.turn == 90 && e.edit.zoom == 1, "rodar"); tap(e, w * .5f / 8, ratio); ok(host.w > host.h, "deitada"); shot(e, host, base, "editar-3");
        tap(e, w * .8f, top); ok(host.last.equals("save") && e.saving, "guardar"); host.last = ""; tap(e, w * .8f, top); drag(e, w / 2f, ruler, -400, 0); ok(host.last.equals("") && e.saving, "só guarda uma vez"); e.saving = false; tap(e, 60 * d, top); ok(host.last.equals("cancel"), "cancelar");
        // recorte de gravação: centrado, na forma certa, e a um quarto bate certo
        for (int[] s : new int[][]{{4080, 3072}, {3072, 4080}, {4068, 3060}, {4032, 3024}}) for (float k : new float[]{1, 1.5f, 2, 3.7f}) for (float q : new float[]{0, 1, 16 / 9f}) { int[] z = Edit.centre(s[0], s[1], k, q); int cw = z[2] - z[0], ch = z[3] - z[1]; ok(z[0] >= 0 && z[1] >= 0 && z[2] <= s[0] && z[3] <= s[1] && Math.abs(z[0] + z[2] - s[0]) <= 16 && Math.abs(z[1] + z[3] - s[1]) <= 16, "centro"); float l = Math.max(cw, ch) / (float) Math.min(cw, ch); ok(Math.abs(l - (q == 0 ? s[0] > s[1] ? s[0] / (float) s[1] : s[1] / (float) s[0] : q)) < .02, "forma " + l); if (k > 1 || q > 0) ok(z[0] % 8 == 0 && z[1] % 8 == 0, "alinhado"); else ok(cw == s[0] && ch == s[1], "inteira"); }
        System.out.println("ecrã de edição: " + checks + " verificações OK");
    }
}
