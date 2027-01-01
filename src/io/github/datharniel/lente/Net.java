package io.github.datharniel.lente;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Uma rede neuronal pequena, só com as operações de que o recorte de pessoas precisa. O modelo é o selfie_segmentation do
 * MediaPipe (Google, licença Apache 2.0), convertido por tools/model.py. Corre no telemóvel: a foto não sai daqui.
 */
final class Net {
    private static final int CONV = 0, DEPTH = 1, RELU = 2, SWISH = 3, ADD = 4, MUL = 5, SIGMOID = 6, POOL = 7, RESIZE = 8, UPCONV = 9, FIELDS = 15;
    final int w, h, channels;
    private final int[][] ops;
    private final float[] weights;
    private final int tensors, last;
    private final int[] uses;

    private static final class Tensor { int h, w, c; float[] v; Tensor(int h, int w, int c) { this.h = h; this.w = w; this.c = c; v = new float[h * w * c]; } }

    Net(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        for (int n; (n = in.read(b)) > 0; ) { o.write(b, 0, n); if (o.size() > 4000000) throw new IOException("modelo grande demais"); }
        ByteBuffer f = ByteBuffer.wrap(o.toByteArray()).order(ByteOrder.LITTLE_ENDIAN);
        if (f.remaining() < 36 || f.get() != 'L' || f.get() != 'N' || f.get() != 'E' || f.get() != 'T' || f.getInt() != 1) throw new IOException("não é um modelo");
        tensors = f.getInt();
        int count = f.getInt(), size = f.getInt();
        h = f.getInt(); w = f.getInt(); channels = f.getInt(); last = f.getInt();
        if (tensors < 1 || tensors > 1000 || count < 1 || count > 1000 || size < 1 || size > 2000000 || last < 0 || last >= tensors || f.remaining() != count * FIELDS * 4 + size * 2) throw new IOException("modelo estragado");
        ops = new int[count][FIELDS];
        for (int[] q : ops) {
            for (int i = 0; i < FIELDS; i++) q[i] = f.getInt();
            if (q[1] < 1 || q[1] >= tensors || q[2] < 0 || q[2] >= tensors || q[3] < -1 || q[3] >= tensors) throw new IOException("modelo estragado");
            long n = 1;
            for (int i = 4; i < 7; i++) { if (q[i] < 1 || q[i] > 2048) throw new IOException("modelo estragado"); n *= q[i]; }
            if (n > 4000000) throw new IOException("modelo estragado");
        }
        weights = new float[size];
        for (int i = 0; i < size; i++) weights[i] = half(f.getShort());
        uses = new int[tensors];
        for (int i = 0; i < count; i++) for (int k = 2; k < 4; k++) if (ops[i][k] >= 0) uses[ops[i][k]] = i;
        uses[last] = count;
    }

    static float half(short s) {
        int e = (s >> 10) & 31, m = s & 1023;
        float v = e == 0 ? m / 1024f / 16384 : e == 31 ? 0 : (1 + m / 1024f) * (e > 15 ? (1 << (e - 15)) : 1f / (1 << (15 - e)));
        return s < 0 ? -v : v;
    }

    /** image: h × w × canais. Devolve a saída da rede. */
    float[] run(float[] image) throws Exception {
        if (image.length != h * w * channels) throw new IllegalArgumentException("tamanho da imagem");
        Tensor[] t = new Tensor[tensors];
        t[0] = new Tensor(h, w, channels);
        System.arraycopy(image, 0, t[0].v, 0, image.length);
        for (int i = 0; i < ops.length; i++) {
            int[] q = ops[i];
            Tensor a = t[q[2]], b = q[3] >= 0 ? t[q[3]] : null, o = new Tensor(q[4], q[5], q[6]);
            switch (q[0]) {
                case CONV: conv(a, o, q[7], q[8], q[9], q[10], q[11]); break;
                case DEPTH: depth(a, o, q[7], q[8], q[9], q[10], q[11]); break;
                case UPCONV: upconv(a, o, q[7], q[8], q[9], q[10], q[11]); break;
                case RELU: for (int k = 0; k < o.v.length; k++) o.v[k] = Math.max(0, a.v[k]); break;
                case SWISH: for (int k = 0; k < o.v.length; k++) { float x = a.v[k]; o.v[k] = x <= -3 ? 0 : x >= 3 ? x : x * (x + 3) / 6; } break;
                case SIGMOID: for (int k = 0; k < o.v.length; k++) o.v[k] = (float) (1 / (1 + Math.exp(-a.v[k]))); break;
                case ADD: case MUL: both(a, b, o, q[0] == MUL); break;
                case POOL: {
                    double[] s = new double[a.c];
                    for (int k = 0; k < a.v.length; k++) s[k % a.c] += a.v[k];
                    for (int c = 0; c < a.c; c++) o.v[c] = (float) (s[c] / (a.h * a.w));
                    break;
                }
                case RESIZE: resize(a, o, q[7] != 0, q[8] != 0); break;
                default: throw new IOException("operação " + q[0]);
            }
            t[q[1]] = o;
            for (int k = 2; k < 4; k++) if (q[k] >= 0 && uses[q[k]] <= i) t[q[k]] = null;   // já não faz falta
        }
        return t[last].v;
    }

    private static void both(Tensor a, Tensor b, Tensor o, boolean times) {
        if (b.v.length > a.v.length) { Tensor x = a; a = b; b = x; }
        boolean one = b.h * b.w == 1;
        for (int k = 0; k < o.v.length; k++) { float y = b.v[one ? k % b.c : k]; o.v[k] = times ? a.v[k] * y : a.v[k] + y; }
    }

    /** Linhas ou colunas que se acrescentam antes, para a saída ter o tamanho certo. */
    private static int before(int in, int out, int k, int stride) { return Math.max(0, (out - 1) * stride + k - in) / 2; }

    private void conv(final Tensor a, final Tensor o, final int kh, final int kw, final int stride, final int at, final int bias) throws Exception {
        final int ph = before(a.h, o.h, kh, stride), pw = before(a.w, o.w, kw, stride);
        Fusion.strips(o.h, new Fusion.Strip() { @Override public void run(int y0, int y1) {
            float[] s = new float[o.c];
            for (int y = y0; y < y1; y++) for (int x = 0; x < o.w; x++) {
                System.arraycopy(weights, bias, s, 0, o.c);
                for (int j = 0; j < kh; j++) {
                    int iy = y * stride - ph + j;
                    if (iy < 0 || iy >= a.h) continue;
                    for (int i = 0; i < kw; i++) {
                        int ix = x * stride - pw + i;
                        if (ix < 0 || ix >= a.w) continue;
                        int p = (iy * a.w + ix) * a.c, k = at + (j * kw + i) * a.c, step = kh * kw * a.c;
                        for (int c = 0; c < o.c; c++, k += step) { float q = 0; for (int z = 0; z < a.c; z++) q += a.v[p + z] * weights[k + z]; s[c] += q; }
                    }
                }
                System.arraycopy(s, 0, o.v, (y * o.w + x) * o.c, o.c);
            }
        } });
    }

    private void depth(final Tensor a, final Tensor o, final int kh, final int kw, final int stride, final int at, final int bias) throws Exception {
        final int ph = before(a.h, o.h, kh, stride), pw = before(a.w, o.w, kw, stride);
        Fusion.strips(o.h, new Fusion.Strip() { @Override public void run(int y0, int y1) {
            for (int y = y0; y < y1; y++) for (int x = 0; x < o.w; x++) {
                int d = (y * o.w + x) * o.c;
                System.arraycopy(weights, bias, o.v, d, o.c);
                for (int j = 0; j < kh; j++) {
                    int iy = y * stride - ph + j;
                    if (iy < 0 || iy >= a.h) continue;
                    for (int i = 0; i < kw; i++) {
                        int ix = x * stride - pw + i;
                        if (ix < 0 || ix >= a.w) continue;
                        int p = (iy * a.w + ix) * a.c, k = at + (j * kw + i) * a.c;
                        for (int c = 0; c < o.c; c++) o.v[d + c] += a.v[p + c] * weights[k + c];
                    }
                }
            }
        } });
    }

    private void upconv(Tensor a, Tensor o, int kh, int kw, int stride, int at, int bias) {
        int ph = before(o.h, a.h, kh, stride), pw = before(o.w, a.w, kw, stride);
        for (int i = 0; i < o.v.length; i++) o.v[i] = weights[bias + i % o.c];
        for (int y = 0; y < a.h; y++) for (int x = 0; x < a.w; x++) for (int j = 0; j < kh; j++) for (int i = 0; i < kw; i++) {
            int oy = y * stride - ph + j, ox = x * stride - pw + i;
            if (oy < 0 || ox < 0 || oy >= o.h || ox >= o.w) continue;
            int p = (y * a.w + x) * a.c, d = (oy * o.w + ox) * o.c;
            for (int c = 0; c < o.c; c++) { int k = at + ((c * kh + j) * kw + i) * a.c; float s = 0; for (int z = 0; z < a.c; z++) s += a.v[p + z] * weights[k + z]; o.v[d + c] += s; }
        }
    }

    private static void resize(Tensor a, Tensor o, boolean corners, boolean centres) {
        float ky = corners && o.h > 1 ? (a.h - 1f) / (o.h - 1) : a.h / (float) o.h, kx = corners && o.w > 1 ? (a.w - 1f) / (o.w - 1) : a.w / (float) o.w;
        for (int y = 0; y < o.h; y++) {
            float fy = centres ? Math.max(0, (y + 0.5f) * ky - 0.5f) : y * ky;
            int y0 = Math.min(a.h - 1, (int) fy), y1 = Math.min(a.h - 1, y0 + 1);
            float v = fy - y0;
            for (int x = 0; x < o.w; x++) {
                float fx = centres ? Math.max(0, (x + 0.5f) * kx - 0.5f) : x * kx;
                int x0 = Math.min(a.w - 1, (int) fx), x1 = Math.min(a.w - 1, x0 + 1);
                float u = fx - x0;
                int p = (y0 * a.w + x0) * a.c, q = (y0 * a.w + x1) * a.c, r = (y1 * a.w + x0) * a.c, s = (y1 * a.w + x1) * a.c, d = (y * o.w + x) * o.c;
                for (int c = 0; c < o.c; c++) o.v[d + c] = (a.v[p + c] * (1 - u) + a.v[q + c] * u) * (1 - v) + (a.v[r + c] * (1 - u) + a.v[s + c] * u) * v;
            }
        }
    }
}
