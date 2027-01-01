package io.github.datharniel.lente;
import java.io.*; import java.nio.*; import java.nio.file.*;

/** A rede tem de recusar um modelo estragado e dar sempre o mesmo resultado. Com dois ficheiros, compara com o TFLite. */
public class NetTest {
    static void ok(boolean b, String m) { if (!b) throw new AssertionError(m); }
    static float[] floats(String f) throws Exception { FloatBuffer b = ByteBuffer.wrap(Files.readAllBytes(Paths.get(f))).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer(); float[] o = new float[b.remaining()]; b.get(o); return o; }
    public static void main(String[] a) throws Exception {
        byte[] model = Files.readAllBytes(Paths.get("res/raw/person.bin")); Net n = new Net(new ByteArrayInputStream(model));
        if (a.length == 2) { float[] in = floats(a[0]), want = floats(a[1]); long t0 = System.nanoTime(); float[] got = n.run(in); double worst = 0; for (int i = 0; i < got.length; i++) worst = Math.max(worst, Math.abs(got[i] - want[i])); System.out.printf("rede: diferença máxima %.5f para o TFLite, %.0f ms%n", worst, (System.nanoTime() - t0) / 1e6); ok(worst < .002, "não bate certo"); return; }
        float[] in = new float[n.w * n.h * 3]; for (int i = 0; i < in.length; i++) in[i] = (i * 7919 % 1000) / 1000f; float[] o = n.run(in), p = n.run(in); ok(o.length == n.w * n.h && java.util.Arrays.equals(o, p), "saída"); for (float v : o) ok(v >= 0 && v <= 1, "fora de 0..1: " + v);
        int refused = 0; java.util.Random r = new java.util.Random(1);
        for (int i = 0; i < 300; i++) { byte[] b = model.clone(); int k = i < 100 ? r.nextInt(36) : 36 + r.nextInt(99 * 60); b[k] ^= 1 << r.nextInt(8); if (i % 10 == 0) b = java.util.Arrays.copyOf(b, r.nextInt(b.length)); try { new Net(new ByteArrayInputStream(b)).run(in); } catch (IOException e) { refused++; } catch (RuntimeException e) { refused++; } catch (java.util.concurrent.ExecutionException e) { ok(e.getCause() instanceof RuntimeException, "" + e); refused++; } }
        System.out.println("rede: " + refused + " de 300 modelos estragados recusados, os outros correram sem sair dos vetores"); ok(refused > 90, "recusas");
        for (int i = 0; i < 65536; i += 7) { int e = (i >> 10) & 31; if (e == 31) continue; double v = Math.pow(2, e == 0 ? -14 : e - 15) * ((e == 0 ? 0 : 1) + (i & 1023) / 1024.0) * (i > 32767 ? -1 : 1); ok(Math.abs(Net.half((short) i) - v) <= Math.abs(v) * 1e-6, "meia precisão " + i); }
        System.out.println("rede OK");
    }
}
