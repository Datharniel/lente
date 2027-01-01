/*
 * As contas mais pesadas do motor RAW, iguais às de RawFusion.java e Develop.java mas com instruções vetoriais.
 * Só contas sobre vetores que o Java entrega: não abre ficheiros, não pede memória e não guarda nada entre chamadas.
 * Se a biblioteca faltar ou os tamanhos não baterem certo, a app faz o mesmo em Java.
 */
#include <jni.h>
#include <stdint.h>

#define EXPORT JNIEXPORT __attribute__((visibility("default")))
#define NAME(x) Java_io_github_datharniel_lente_Native_##x

typedef float f4 __attribute__((vector_size(16), aligned(4)));
typedef int32_t i4 __attribute__((vector_size(16)));

static inline f4 load(const float *p) { return *(const f4 *) p; }
static inline void store(float *p, f4 v) { *(f4 *) p = v; }
static inline f4 all(float x) { return (f4){x, x, x, x}; }
static inline float sum(f4 v) { return v[0] + v[1] + v[2] + v[3]; }
static inline f4 pick(i4 m, f4 a, f4 b) { return (f4) (((i4) a & m) | ((i4) b & ~m)); }
static inline f4 vmin(f4 a, f4 b) { return pick(a < b, a, b); }
static inline f4 vmax(f4 a, f4 b) { return pick(a > b, a, b); }
/* Entre dois limites. Um NaN vai para o limite de cima: nunca chega a ser um índice. */
static inline f4 within(f4 v, float lo, float hi) { return vmax(vmin(v, all(hi)), all(lo)); }
static inline float fmin1(float a, float b) { return a < b ? a : b; }
static inline float fmax1(float a, float b) { return a > b ? a : b; }
static inline float root(float a) { return __builtin_sqrtf(a); }
static inline int imin(int a, int b) { return a < b ? a : b; }
static inline int imax(int a, int b) { return a > b ? a : b; }

/* e^-q, para q >= 0. Erro relativo até 1e-4, que chega para pesos. */
static inline f4 expn(f4 q) {
    f4 x = within(q, 0, 20) * all(-1.442695f);
    i4 n = __builtin_convertvector(x, i4) - 1;
    f4 f = x - __builtin_convertvector(n, f4);
    f4 p = all(0.99992522f) + f * (all(0.69583354f) + f * (all(0.22606716f) + f * all(0.078024523f)));
    return (f4) ((i4) p + (n << 23));
}

/* 2^x com x entre -60 e 60, erro relativo abaixo de 1e-6. */
static inline f4 pow2(f4 x) {
    x = within(x, -60, 60);
    i4 n = __builtin_convertvector(x + all(64), i4) - 64;
    f4 f = x - __builtin_convertvector(n, f4);
    f4 p = all(1) + f * (all(0.69314718f) + f * (all(0.24022651f) + f * (all(0.05550411f) + f * (all(0.00961813f) + f * (all(0.00133336f) + f * all(0.00015469f))))));
    return (f4) ((i4) p + (n << 23));
}

/* log2 de números positivos, erro abaixo de 1e-5. */
static inline f4 log2v(f4 x) {
    i4 b = (i4) x, n = ((b - 0x3f3504f3) >> 23);
    f4 m = (f4) (b - (n << 23)), t = (m - all(1)) / (m + all(1)), q = t * t;
    return __builtin_convertvector(n, f4) + t * (all(2.8853901f) + q * (all(0.9617967f) + q * (all(0.5770780f) + q * all(0.4121986f))));
}

/* Nenhuma medida que aqui chega passa disto; acima, as contas de tamanhos podiam dar a volta. */
#define OK(x) ((x) >= 0 && (x) <= 40000)

/*
 * Um vetor do Java. Primeiro confirmam-se os tamanhos todos (check) e só depois se agarram (hold), porque entre agarrar
 * e largar não se pode chamar mais nada do JNI. O JNI pode entregar cópias e devolvê-las inteiras no fim: por isso cada
 * thread escreve em vetores só dela, nunca numa parte de um vetor partilhado.
 */
typedef struct { JNIEnv *e; jarray a; void *p; int mode; } Pin;
static int check(JNIEnv *e, Pin *k, jarray a, int64_t need, int mode) {
    k->e = e; k->a = a; k->mode = mode; k->p = 0;
    return a && need >= 0 && (*e)->GetArrayLength(e, a) >= need;
}
static int hold(Pin *k, int n) {
    for (int i = 0; i < n; i++) if (k[i].a && !(k[i].p = (*k[i].e)->GetPrimitiveArrayCritical(k[i].e, k[i].a, 0))) return 0;
    return 1;
}
static void unpin(Pin *k, int n) { while (n-- > 0) if (k[n].p) (*k[n].e)->ReleasePrimitiveArrayCritical(k[n].e, k[n].a, k[n].p, k[n].mode); }

EXPORT jint JNICALL NAME(version)(JNIEnv *e, jclass c) { return 3; }

/* ---- leitura do sensor ---- */

static void normal(const uint16_t *raw, float *v, int w, int rows, int y, const float *black, const float *scale, float hot) {
    for (int r = 0; r < rows; r++) {
        int q = ((y + r) & 1) * 2;
        const uint16_t *s = raw + (int64_t) r * w;
        float *d = v + (int64_t) r * w, b0 = black[q], b1 = black[q + 1], k0 = scale[q], k1 = scale[q + 1];
        int x = 0;
        for (; x + 1 < w; x += 2) { d[x] = (s[x] - b0) * k0; d[x + 1] = (s[x + 1] - b1) * k1; }
        if (x < w) d[x] = (s[x] - b0) * k0;
    }
    for (int r = 2; r < rows - 2; r++) {
        float *d = v + (int64_t) r * w;
        for (int x = 2; x < w - 2; x++) {
            float c = d[x];
            if (c < hot || c < 2.5f * d[x - 2] + hot) continue;
            float a = fmax1(fmax1(d[x - 2], d[x + 2]), fmax1(d[x - 2 * w], d[x + 2 * w]));
            if (c > 2.5f * a + hot) d[x] = a;
        }
    }
}

EXPORT jboolean JNICALL NAME(normal)(JNIEnv *e, jclass cls, jshortArray raw, jfloatArray v, jint w, jint rows, jint y, jfloatArray black, jfloatArray scale, jfloat hot) {
    Pin k[4] = {{0}};
    int64_t n = (int64_t) w * rows;
    if (!OK(w) || !OK(rows) || !OK(y) || w < 4) return 0;
    int ok = check(e, k, raw, n, JNI_ABORT) && check(e, k + 1, v, n, 0) && check(e, k + 2, black, 4, JNI_ABORT) && check(e, k + 3, scale, 4, JNI_ABORT);
    ok = ok && hold(k, 4);
    if (ok) normal(k[0].p, k[1].p, w, rows, y, k[2].p, k[3].p, hot);
    unpin(k, 4);
    return ok;
}

/* ---- movimento local: custo de cada deslocamento de um bloco ---- */

EXPORT jboolean JNICALL NAME(costs)(JNIEnv *e, jclass cls, jfloatArray ref, jint rw, jint rh, jint x, jint y, jfloatArray cur, jint cw, jint ch, jint bx, jint by, jint n, jint r, jdoubleArray cost) {
    if (!OK(rw) || !OK(rh) || !OK(cw) || !OK(ch) || !OK(x) || !OK(y) || !OK(bx) || !OK(by) || !OK(n) || !OK(r)) return 0;
    int side = 2 * r + 1;
    if (n < 4 || n > 64 || (n & 3) || r < 1 || r > 8 || x < 0 || y < 0 || x + n > rw || y + n > rh || bx < r || by < r || bx + n + r > cw || by + n + r > ch) return 0;
    Pin k[3] = {{0}};
    int ok = check(e, k, ref, (int64_t) rw * rh, JNI_ABORT) && check(e, k + 1, cur, (int64_t) cw * ch, JNI_ABORT) && check(e, k + 2, cost, side * side, 0);
    ok = ok && hold(k, 3);
    if (ok) {
        const float *a = (float *) k[0].p + (int64_t) y * rw + x, *b0 = k[1].p;
        double *o = k[2].p;
        for (int s = 0; s < side * side; s++) {
            const float *b = b0 + (int64_t) (by + s / side - r) * cw + bx + s % side - r;
            double ss = 0, sm = 0;
            for (int q = 0; q < n; q++) {
                const float *u = a + (int64_t) q * rw, *v = b + (int64_t) q * cw;
                f4 t = all(0), m = all(0);
                for (int c = 0; c < n; c += 4) { f4 d = load(u + c) - load(v + c); t += d * d; m += d; }
                ss += sum(t); sm += sum(m);
            }
            o[s] = ss - sm * sm / (n * n);
        }
    }
    unpin(k, 3);
    return ok;
}

/* ---- forma do núcleo em cada ponto ---- */

EXPORT jboolean JNICALL NAME(kernels)(JNIEnv *e, jclass cls, jfloatArray gray, jint w, jint h, jint h0, jint h1, jfloatArray ja, jfloatArray jb, jfloatArray jc, jfloat sigma, jfloat sharp) {
    if (!OK(w) || !OK(h) || !OK(h0) || !OK(h1) || w < 8 || h < 8 || h1 > h || h1 <= h0) return 0;
    Pin k[4] = {{0}};
    int64_t n = (int64_t) w * (h1 - h0);
    int ok = check(e, k, gray, (int64_t) w * h, JNI_ABORT) && check(e, k + 1, ja, n, 0) && check(e, k + 2, jb, n, 0) && check(e, k + 3, jc, n, 0);
    ok = ok && hold(k, 4);
    if (ok) {
        const float *g = k[0].p;
        float *ka = k[1].p, *kb = k[2].p, *kc = k[3].p, floor = sigma * sigma / 2, flat = 0.85f, inv = 1 / floor;
        for (int y = h0; y < h1; y++) {
            int cy = imax(2, imin(h - 3, y));
            for (int x = 0; x < w; x++) {
                int cx = imax(2, imin(w - 3, x));
                const float *p = g + (int64_t) (cy - 2) * w + cx - 1;
                float xx = 0, xy = 0, yy = 0;
                for (int j = 0; j < 3; j++) {
                    const float *u = p + (int64_t) j * w, *m = u + w, *d = m + w;
                    f4 dx = (load(m + 1) - load(m - 1)) * all(0.5f), dy = (load(d) - load(u)) * all(0.5f), one = {1, 1, 1, 0};
                    xx += sum(dx * dx * one); xy += sum(dx * dy * one); yy += sum(dy * dy * one);
                }
                xx /= 9; xy /= 9; yy /= 9;
                float tr = xx + yy, df = xx - yy, dif = root(df * df + 4 * xy * xy);
                float l1 = fmax1(0, (tr + dif) / 2 - floor), l2 = fmax1(0, (tr - dif) / 2 - floor);
                float detail = fmax1(0, fmin1(1, root(l1 * inv) * 0.45f - 0.25f));
                float coh = l1 + l2 > 0 ? (l1 - l2) / (l1 + l2 + floor) : 0;
                float across = flat + (sharp - flat) * detail, along = fmin1(flat, across * (1 + 1.1f * coh * coh * detail));
                float co = dif > 0 ? df / dif : 1, si = dif > 0 ? 2 * xy / dif : 0;   /* do dobro do ângulo */
                float pp = 0.5f / (across * across), qq = 0.5f / (along * along), half = (pp + qq) / 2, off = (pp - qq) / 2;
                int64_t o = (int64_t) (y - h0) * w + x;
                ka[o] = half + off * co; kc[o] = half - off * co; kb[o] = off * si;
            }
        }
    }
    unpin(k, 4);
    return ok;
}

/* ---- peso de cada zona de uma foto ---- */

/* Cores da referência (3 por ponto, em raiz) para 4 casas, e a tolerância que os contornos pedem. */
EXPORT jboolean JNICALL NAME(expect)(JNIEnv *e, jclass cls, jcharArray jc, jint w, jint h0, jint h1, jfloat four, jfloatArray jref, jfloatArray jtol) {
    if (!OK(w) || !OK(h0) || !OK(h1)) return 0;
    int rows = h1 - h0;
    int64_t n = (int64_t) w * rows;
    if (w < 4 || rows < 1) return 0;
    Pin k[3] = {{0}};
    int ok = check(e, k, jc, 3 * (int64_t) w * h1, JNI_ABORT) && check(e, k + 1, jref, 4 * n, 0) && check(e, k + 2, jtol, 4 * n, 0);
    ok = ok && hold(k, 3);
    if (ok) {
        const uint16_t *s = (uint16_t *) k[0].p + 3 * (int64_t) w * h0;
        float *ref = k[1].p, *tol = k[2].p;
        for (int64_t i = 0; i < n; i++) store(ref + 4 * i, (f4){s[3 * i], s[3 * i + 1], s[3 * i + 2], 0} * all(1 / 60000.0f));
        for (int y = 0; y < rows; y++) {
            const float *m = ref + 4 * (int64_t) y * w, *u = y ? m - 4 * (int64_t) w : m, *d = y < rows - 1 ? m + 4 * (int64_t) w : m;
            float *o = tol + 4 * (int64_t) y * w;
            for (int x = 0; x < w; x++) {
                int a = 4 * (x ? x - 1 : x), b = 4 * x, c = 4 * (x < w - 1 ? x + 1 : x);
                f4 lo = vmin(vmin(vmin(load(u + a), load(u + b)), vmin(load(u + c), load(m + a))), vmin(vmin(load(m + b), load(m + c)), vmin(load(d + a), vmin(load(d + b), load(d + c)))));
                f4 hi = vmax(vmax(vmax(load(u + a), load(u + b)), vmax(load(u + c), load(m + a))), vmax(vmax(load(m + b), load(m + c)), vmax(load(d + a), vmax(load(d + b), load(d + c)))));
                store(o + 4 * x, vmax(all(0), hi - lo - all(four)) * all(0.10f));
            }
        }
    }
    unpin(k, 3);
    return ok;
}

/*
 * v: linhas y0..y0+rows do sensor; ref e tol: a faixa da referência com 4 casas por ponto; nx, ny: posição nesta foto de
 * cada 16 pontos, por linha; work: área de trabalho.
 */
EXPORT jboolean JNICALL NAME(robust)(JNIEnv *e, jclass cls, jfloatArray jv, jint mw, jint y0, jint rows, jfloatArray jref, jfloatArray jtol, jint w, jint h, jfloatArray jn, jintArray jcfa, jfloat s, jfloat bias,
                                     jfloatArray jwork, jfloatArray jout) {
    if (!OK(mw) || !OK(y0) || !OK(rows) || !OK(w) || !OK(h)) return 0;
    int a0 = (y0 + 1) / 2, a1 = (y0 + rows) / 2, have = a1 - a0, nodes = w / 16 + 2;
    int64_t n = (int64_t) w * h;
    if (w < 8 || h < 1 || 2 * w > mw || y0 < 0 || rows < 4 || have < 2) return 0;
    Pin k[7] = {{0}};
    int64_t size = 4 * (int64_t) w * have + 8 * n + 2 * n;
    int ok = check(e, k, jv, (int64_t) mw * rows, JNI_ABORT) && check(e, k + 1, jref, 4 * n, JNI_ABORT) && check(e, k + 2, jtol, 4 * n, JNI_ABORT) && check(e, k + 3, jn, 2 * (int64_t) nodes * h, JNI_ABORT)
            && check(e, k + 4, jcfa, 4, JNI_ABORT) && check(e, k + 5, jwork, size, JNI_ABORT) && check(e, k + 6, jout, n, 0);
    ok = ok && hold(k, 7);
    if (ok) {
        const float *v = k[0].p, *ref = k[1].p, *tol = k[2].p, *nd = k[3].p;
        const int *cf = k[4].p;
        float *cur = k[5].p, *diff = cur + 4 * (int64_t) w * have, *tmp = diff + 4 * n, *z = tmp + 4 * n, *mn = z + n, *out = k[6].p;
        int c[4] = {cf[0] & 3, cf[1] & 3, cf[2] & 3, cf[3] & 3};
        for (int y = 0; y < have; y++) {
            const float *r0 = v + (int64_t) (2 * (a0 + y) - y0) * mw;
            float *o = cur + 4 * (int64_t) y * w;
            const float *r1 = r0 + mw;
            for (int x = 0; x < w; x++) {
                float q[4] = {0, 0, 0, 0};
                q[c[0]] += r0[2 * x]; q[c[1]] += r0[2 * x + 1]; q[c[2]] += r1[2 * x]; q[c[3]] += r1[2 * x + 1];
                o[4 * x] = q[0]; o[4 * x + 1] = q[1] * 0.5f; o[4 * x + 2] = q[2]; o[4 * x + 3] = 0;
            }
            for (int x = 0; x < 4 * w; x++) o[x] = fmin1(1.09f, root(fmax1(0, o[x] + bias)));
        }
        for (int y = 0; y < h; y++) {
            const float *nx = nd + 2 * (int64_t) nodes * y, *ny = nx + nodes;
            for (int q = 0, x = 0; x < w; q++) {
                float hx = nx[q], hy = ny[q] - a0, dx = (nx[q + 1] - nx[q]) / 16, dy = (ny[q + 1] - ny[q]) / 16;
                for (int end = imin(w, x + 16); x < end; x++, hx += dx, hy += dy) {
                    int64_t o = 4 * ((int64_t) y * w + x);
                    if (!(hx >= 0 && hy >= 0 && hx < w - 1 && hy < have - 1)) { store(diff + o, (f4){1000, 1000, 1000, 0}); continue; }
                    int ix = (int) hx, iy = (int) hy;
                    const float *p = cur + 4 * ((int64_t) iy * w + ix), *t = p + 4 * (int64_t) w;
                    f4 u = all(hx - ix), g = all(hy - iy), a = load(p) + (load(p + 4) - load(p)) * u, b = load(t) + (load(t + 4) - load(t)) * u;
                    store(diff + o, load(ref + o) - (a + (b - a) * g));
                }
            }
        }
        for (int y = 0; y < h; y++) {
            float *d = diff + 4 * (int64_t) y * w, *t = tmp + 4 * (int64_t) y * w;
            for (int x = 0; x < w; x++) store(t + 4 * x, load(d + 4 * (x ? x - 1 : x)) + load(d + 4 * x) + load(d + 4 * (x < w - 1 ? x + 1 : x)));
        }
        float var = s / 4, kr = 1 / (root(var * 1.6f / 9) + 0.0012f), kg = 1 / (root(var * 0.8f / 9) + 0.0012f);
        f4 kk = {kr, kg, kr, 0}, ninth = all(1 / 9.0f);
        for (int y = 0; y < h; y++) {
            const float *m = tmp + 4 * (int64_t) y * w, *u = y ? m - 4 * (int64_t) w : m, *b = y < h - 1 ? m + 4 * (int64_t) w : m, *tl = tol + 4 * (int64_t) y * w;
            float *zz = z + (int64_t) y * w;
            for (int x = 0; x < w; x++) {
                f4 a = load(u + 4 * x) + load(m + 4 * x) + load(b + 4 * x);
                a = (vmax(a, -a) * ninth - load(tl + 4 * x)) * kk;
                float q = (6.5f - fmax1(a[0], fmax1(a[1], a[2]))) / 3.5f;
                zz[x] = fmax1(0, fmin1(1, q));
            }
        }
        for (int y = 0; y < h; y++) {
            const float *a = z + (int64_t) y * w;
            float *o = mn + (int64_t) y * w;
            o[0] = fmin1(a[0], a[1]); o[w - 1] = fmin1(a[w - 1], a[w - 2]);
            for (int x = 1; x < w - 1; x++) o[x] = fmin1(a[x], fmin1(a[x - 1], a[x + 1]));
        }
        for (int y = 0; y < h; y++) {
            const float *a = mn + (int64_t) y * w, *u = y ? a - w : a, *b = y < h - 1 ? a + w : a;
            float *o = out + (int64_t) y * w;
            for (int x = 0; x < w; x++) o[x] = fmin1(a[x], fmin1(u[x], b[x]));
        }
    }
    unpin(k, 7);
    return ok;
}

/* ---- soma das amostras de uma foto ---- */

/* size: {largura, linhas, pontos da grelha por linha, largura do sensor, 1.ª linha lida, linhas lidas, largura a meia, h0, h1} */
EXPORT jboolean JNICALL NAME(gather)(JNIEnv *e, jclass cls, jintArray jsize, jintArray jcfa, jfloatArray jfx, jfloatArray jfy, jfloatArray jgx, jfloatArray jgy, jfloatArray jrob, jfloatArray ja, jfloatArray jb, jfloatArray jc,
                                     jfloatArray jv, jfloatArray jacc) {
    jint sz[9];
    if (!jsize || (*e)->GetArrayLength(e, jsize) < 9) return 0;
    (*e)->GetIntArrayRegion(e, jsize, 0, 9, sz);
    int w = sz[0], rows = sz[1], nx = sz[2], mw = sz[3], y0 = sz[4], have = sz[5], hw = sz[6], h0 = sz[7], h1 = sz[8];
    for (int i = 0; i < 9; i++) if (!OK(sz[i])) return 0;
    if (w < 1 || rows < 1 || nx < w / 16 + 2 || mw < 8 || have < 4 || hw < 1 || h1 <= h0) return 0;
    int64_t nodes = (int64_t) nx * (rows / 16 + 2), hn = (int64_t) hw * (h1 - h0), n = (int64_t) w * rows;
    Pin k[11] = {{0}};
    int ok = check(e, k, jcfa, 4, JNI_ABORT) && check(e, k + 1, jfx, nodes, JNI_ABORT) && check(e, k + 2, jfy, nodes, JNI_ABORT) && check(e, k + 3, jgx, nodes, JNI_ABORT) && check(e, k + 4, jgy, nodes, JNI_ABORT)
            && check(e, k + 5, jrob, hn, JNI_ABORT) && check(e, k + 6, ja, hn, JNI_ABORT) && check(e, k + 7, jb, hn, JNI_ABORT) && check(e, k + 8, jc, hn, JNI_ABORT) && check(e, k + 9, jv, (int64_t) mw * have, JNI_ABORT)
            && check(e, k + 10, jacc, 8 * n, 0);
    ok = ok && hold(k, 11);
    if (ok) {
        const int *cf = k[0].p;
        const float *fx = k[1].p, *fy = k[2].p, *gx = k[3].p, *gy = k[4].p, *rob = k[5].p, *ka = k[6].p, *kb = k[7].p, *kc = k[8].p, *v = k[9].p;
        float *acc = k[10].p;
        f4 mask[3][2][2];   /* cor, paridade da linha, paridade da primeira coluna */
        for (int c = 0; c < 3; c++) for (int r = 0; r < 2; r++) for (int q = 0; q < 2; q++) for (int i = 0; i < 4; i++) mask[c][r][q][i] = i < 3 && cf[2 * r + ((q + i) & 1)] == c ? 1 : 0;
        int ymin = y0 + 1, ymax = y0 + have - 2;
        for (int y = 0; y < rows; y++) {
            int jn = y / 16;
            float fj = (y % 16) / 16.0f;
            for (int in = 0; in * 16 < w; in++) {
                const int q = jn * nx + in;
                float sx = fx[q] + (fx[q + nx] - fx[q]) * fj, ex = fx[q + 1] + (fx[q + nx + 1] - fx[q + 1]) * fj;
                float sy = fy[q] + (fy[q + nx] - fy[q]) * fj, ey = fy[q + 1] + (fy[q + nx + 1] - fy[q + 1]) * fj;
                float rx = gx[q] + (gx[q + nx] - gx[q]) * fj, rex = gx[q + 1] + (gx[q + nx + 1] - gx[q + 1]) * fj;
                float ry = gy[q] + (gy[q + nx] - gy[q]) * fj, rey = gy[q + 1] + (gy[q + nx + 1] - gy[q + 1]) * fj;
                float dsx = (ex - sx) / 16, dsy = (ey - sy) / 16, drx = (rex - rx) / 16, dry = (rey - ry) / 16;
                for (int x = in * 16, end = imin(w, x + 16); x < end; x++, sx += dsx, sy += dsy, rx += drx, ry += dry) {
                    if (!(sx > -4 && sy > -4 && sx < mw + 4 && sy < 1e6f && rx > -1e6f && rx < 1e6f && ry > -1e6f && ry < 1e6f)) continue;
                    int ix = (int) (sx + 0.5f), iy = (int) (sy + 0.5f);
                    if (ix < 1 || iy < ymin || ix > mw - 2 || iy > ymax || (ix == mw - 2 && iy == ymax)) continue;   /* a última amostra lida existe */
                    int hx = imin(hw - 1, imax(0, (int) (rx + 0.5f) >> 1)), hy = imin(h1 - 1, imax(h0, (int) (ry + 0.5f) >> 1));
                    int64_t hk = (int64_t) (hy - h0) * hw + hx;
                    float ro = rob[hk];
                    if (ro <= 0.004f) continue;
                    f4 a = all(ka[hk]), dx = (f4){-1, 0, 1, 2} + all(ix - sx), tiny = all(1e-7f), ax = a * dx * dx, bx = all(2 * kb[hk]) * dx;
                    float c = kc[hk];
                    f4 ng = all(0), dg = ng, d2 = ng, nr = ng, dr = ng, nb = ng, db = ng;
                    const float *p = v + (int64_t) (iy - 1 - y0) * mw + ix - 1;
                    for (int j = -1; j <= 1; j++, p += mw) {
                        float dy = iy + j - sy;
                        int pr = (iy + j) & 1, pc = (ix - 1) & 1;
                        f4 val = load(p), d = ax + bx * all(dy) + all(c * dy * dy);
                        f4 eg = (expn(d) + tiny) * mask[1][pr][pc], ec = expn(d * all(0.45f)) + tiny, er = ec * mask[0][pr][pc], eb = ec * mask[2][pr][pc];
                        ng += eg * val; dg += eg; d2 += eg * eg;
                        nr += er * val; dr += er; nb += eb * val; db += eb;
                    }
                    float *o = acc + 8 * ((int64_t) y * w + x);
                    f4 t0 = {sum(nr), sum(dr), sum(ng), sum(dg)}, t1 = {sum(nb), sum(db), sum(d2) * ro, 0};
                    store(o, load(o) + t0 * all(ro)); store(o + 4, load(o + 4) + t1 * all(ro));
                }
            }
        }
    }
    unpin(k, 11);
    return ok;
}

/* ---- grão ---- */

static inline float sq(float x) { return x * x; }

/* Luminância: uma passagem do filtro com um dado passo, nas linhas y0..y1. */
EXPORT jboolean JNICALL NAME(luma)(JNIEnv *e, jclass cls, jcharArray jl, jcharArray jo, jint w, jint h, jint y0, jint y1, jint step, jbyteArray jg, jint gw, jfloat unit, jfloat strength, jfloatArray jweak, jint hw, jint hh) {
    if (!OK(w) || !OK(h) || !OK(y0) || !OK(y1) || !OK(step) || !OK(gw) || !OK(hw) || !OK(hh) || w < 8 || h < 2 || y1 > h || y0 >= y1 || step < 1 || gw < (w + 1) / 2 || hw < 1 || hh < 1) return 0;
    Pin k[4] = {{0}};
    int64_t n = (int64_t) w * h;
    int ok = check(e, k, jl, n, JNI_ABORT) && check(e, k + 1, jo, (int64_t) w * (y1 - y0), 0) && check(e, k + 2, jg, (int64_t) gw * ((h + 1) / 2), JNI_ABORT) && check(e, k + 3, jweak, (int64_t) hw * hh, JNI_ABORT);
    ok = ok && hold(k, 4);
    if (ok) {
        const uint16_t *l = k[0].p;
        uint16_t *out = k[1].p;
        const uint8_t *grain = k[2].p;
        const float *weak = k[3].p;
        float fall = step == 1 ? 1 : step == 2 ? 1.6f : step == 4 ? 2.6f : 4;
        for (int y = y0; y < y1; y++) {
            const uint16_t *mid = l + (int64_t) y * w, *up = y >= step ? mid - (int64_t) step * w : 0, *dn = y + step < h ? mid + (int64_t) step * w : 0;
            const uint8_t *gr = grain + (int64_t) (y >> 1) * gw;
            const float *wk = weak + (int64_t) imin(hh - 1, y >> 1) * hw;
            uint16_t *o = out + (int64_t) (y - y0) * w;
            for (int x = 0; x < w; x++) {
                float g = gr[x >> 1] * 0.01f + 0.01f, d0 = wk[imin(hw - 1, x >> 1)];
                float amount = strength <= 0 && d0 <= 0 ? 0 : strength + (1 - strength) * fmax1(d0, strength > 0 ? fmin1(0.8f, fmax1(0, (g - 0.45f) * 3)) : 0);
                if (amount <= 0.01f) { o[x] = mid[x]; continue; }
                float c = mid[x], k2 = 1 / sq((2.4f + 0.5f * d0) * unit * g / (fall + (1.3f - fall) * d0) + 1);
                int a = x >= step ? x - step : -1, b = x + step < w ? x + step : -1;
                /* vizinhos que faltam nas bordas: o próprio ponto, com peso zero */
                f4 v0 = {up && a >= 0 ? up[a] : c, up ? up[x] : c, up && b >= 0 ? up[b] : c, a >= 0 ? mid[a] : c}, w0 = {up && a >= 0 ? 1 : 0, up ? 2 : 0, up && b >= 0 ? 1 : 0, a >= 0 ? 2 : 0};
                f4 v1 = {b >= 0 ? mid[b] : c, dn && a >= 0 ? dn[a] : c, dn ? dn[x] : c, dn && b >= 0 ? dn[b] : c}, w1 = {b >= 0 ? 2 : 0, dn && a >= 0 ? 1 : 0, dn ? 2 : 0, dn && b >= 0 ? 1 : 0};
                f4 e0 = v0 - all(c), e1 = v1 - all(c), q0 = e0 * e0 * all(k2), q1 = e1 * e1 * all(k2);
                f4 f0 = pick(q0 > all(9), all(0), w0 * expn(q0)), f1 = pick(q1 > all(9), all(0), w1 * expn(q1));
                float s = sum(f0 * e0 + f1 * e1) / (4 + sum(f0 + f1));
                o[x] = (uint16_t) fmax1(fmin1(c + s * amount + 0.5f, 65535), 0);
            }
        }
    }
    unpin(k, 4);
    return ok;
}

/* Cor a meia resolução: uma passagem. */
EXPORT jboolean JNICALL NAME(chroma)(JNIEnv *e, jclass cls, jfloatArray jl, jfloatArray ju, jfloatArray jv, jfloatArray jou, jfloatArray jov, jint w, jint h, jint y0, jint y1, jint step, jbyteArray jg, jint gw, jfloat sigmaL, jfloat sigmaC) {
    if (!OK(w) || !OK(h) || !OK(y0) || !OK(y1) || !OK(step) || !OK(gw) || w < 4 || h < 2 || y1 > h || y0 >= y1 || step < 1 || gw < w) return 0;
    Pin k[6] = {{0}};
    int64_t n = (int64_t) w * h;
    int ok = check(e, k, jl, n, JNI_ABORT) && check(e, k + 1, ju, n, JNI_ABORT) && check(e, k + 2, jv, n, JNI_ABORT) && check(e, k + 3, jou, (int64_t) w * (y1 - y0), 0) && check(e, k + 4, jov, (int64_t) w * (y1 - y0), 0) && check(e, k + 5, jg, (int64_t) gw * h, JNI_ABORT);
    ok = ok && hold(k, 6);
    if (ok) {
        const float *l = k[0].p, *u = k[1].p, *v = k[2].p;
        float *ou = k[3].p, *ov = k[4].p;
        const uint8_t *grain = k[5].p;
        for (int y = y0; y < y1; y++) for (int x = 0; x < w; x++) {
            int64_t i = (int64_t) y * w + x;
            float g = grain[(int64_t) y * gw + x] * 0.01f + 0.02f, kl = 1 / (sq(3.2f * sigmaL * g) + 1e-7f), kc = 1 / (sq(3.0f * sigmaC * g) + 1e-7f);
            int up = y >= step, dn = y + step < h, a = x >= step, b = x + step < w;
            int64_t s = (int64_t) step * w;
            int64_t at[8] = {up && a ? i - s - step : i, up ? i - s : i, up && b ? i - s + step : i, a ? i - step : i, b ? i + step : i, dn && a ? i + s - step : i, dn ? i + s : i, dn && b ? i + s + step : i};
            f4 wt[2] = {{up && a, 2 * up, up && b, 2 * a}, {2 * b, dn && a, 2 * dn, dn && b}};
            float sw = 4, su = 4 * u[i], sv = 4 * v[i];
            for (int q = 0; q < 2; q++) {
                int64_t *t = at + 4 * q;
                f4 ll = {l[t[0]], l[t[1]], l[t[2]], l[t[3]]}, uu = {u[t[0]], u[t[1]], u[t[2]], u[t[3]]}, vv = {v[t[0]], v[t[1]], v[t[2]], v[t[3]]};
                f4 dl = ll - all(l[i]), du = uu - all(u[i]), dv = vv - all(v[i]), d = dl * dl * all(kl) + (du * du + dv * dv) * all(kc);
                f4 f = pick(d > all(9), all(0), wt[q] * expn(d));
                sw += sum(f); su += sum(f * uu); sv += sum(f * vv);
            }
            ou[i - (int64_t) y0 * w] = su / sw; ov[i - (int64_t) y0 * w] = sv / sw;
        }
    }
    unpin(k, 6);
    return ok;
}

/* ---- revelação: nitidez, tons e cor, das linhas y0 a y1 ---- */

static inline f4 knee(f4 v) { return pick(v < all(0.75f), v, all(0.75f) + all(0.25f) * (all(1) - expn(vmax(all(0), v - all(0.75f)) * all(4)))); }

/* Linear para sRGB, pela mesma tabela em raiz que o Java usa. */
static inline f4 srgb(f4 v, const float *table) {
    v = within(v, 0, 1);
    f4 p = (f4){root(v[0]), root(v[1]), root(v[2]), root(v[3])} * all(4096);
    i4 i = __builtin_convertvector(p, i4);
    f4 t = p - __builtin_convertvector(i, f4), a = {table[i[0]], table[i[1]], table[i[2]], table[i[3]]}, b = {table[i[0] + 1], table[i[1] + 1], table[i[2] + 1], table[i[3] + 1]};
    return a + (b - a) * t;
}

/*
 * size: {w, h, hw, hh, y0, y1, tw, th}; f: {matriz 3x3, br, bg, bb, nitidez, sigma, escala, exposição, sombras, saturação,
 * clareza, chão, preto, esticar}; curve pode faltar.
 */
EXPORT jboolean JNICALL NAME(finish)(JNIEnv *e, jclass cls, jintArray jsize, jfloatArray jf, jcharArray jl, jfloatArray ju, jfloatArray jv, jfloatArray ja, jfloatArray jb, jfloatArray jtable, jfloatArray jcurve, jintArray jout) {
    jint sz[8];
    jfloat f[23];
    if (!jsize || !jf || (*e)->GetArrayLength(e, jsize) < 8 || (*e)->GetArrayLength(e, jf) < 23) return 0;
    (*e)->GetIntArrayRegion(e, jsize, 0, 8, sz);
    (*e)->GetFloatArrayRegion(e, jf, 0, 23, f);
    int w = sz[0], h = sz[1], hw = sz[2], hh = sz[3], y0 = sz[4], y1 = sz[5], tw = sz[6], th = sz[7];
    for (int i = 0; i < 8; i++) if (!OK(sz[i])) return 0;
    if (w < 8 || h < 8 || hw < 2 || hh < 2 || hw < w / 2 || hh < h / 2 || y0 < 0 || y1 > h || y0 >= y1 || tw < 2 || th < 2) return 0;
    Pin k[8] = {{0}};
    int ok = check(e, k, jl, (int64_t) w * h, JNI_ABORT) && check(e, k + 1, ju, (int64_t) hw * hh, JNI_ABORT) && check(e, k + 2, jv, (int64_t) hw * hh, JNI_ABORT) && check(e, k + 3, ja, (int64_t) tw * th, JNI_ABORT)
            && check(e, k + 4, jb, (int64_t) tw * th, JNI_ABORT) && check(e, k + 5, jtable, 4098, JNI_ABORT) && check(e, k + 6, jout, (int64_t) w * (y1 - y0), 0) && (!jcurve || check(e, k + 7, jcurve, 257, JNI_ABORT));
    ok = ok && hold(k, 8);
    if (ok) {
        const uint16_t *l = k[0].p;
        const float *u = k[1].p, *v = k[2].p, *ta = k[3].p, *tb = k[4].p, *table = k[5].p, *curve = k[7].p, *c = f;
        int *out = k[6].p;
        float br = f[9], bg = f[10], bb = f[11], amount = f[12], unit = f[14], edge = f[13] * unit * 0.35f, exposure = f[15], shadows = f[16], sat0 = f[17], clarity = f[18], floor = f[19], black = f[20], stretch = f[21];
        for (int y = y0; y < y1; y++) {
            const uint16_t *m = l + (int64_t) y * w;
            float cy = (y - 0.5f) / 2, gy = fmax1(0, fmin1(th - 1.001f, (y + 0.5f) / 8 - 0.5f));
            int jy = imax(0, imin(hh - 2, (int) (cy + 1) - 1)), iy = (int) gy;
            float fy = fmax1(0, fmin1(1, cy - jy)), ty = gy - iy;
            const float *u0 = u + (int64_t) jy * hw, *v0 = v + (int64_t) jy * hw, *a0 = ta + (int64_t) iy * tw, *b0 = tb + (int64_t) iy * tw;
            uint32_t seed = (uint32_t) (y * 7919 + 17);
            int inner = y >= 2 && y < h - 2 && amount > 0;
            for (int x0 = 0; x0 < w; x0 += 4) {
                f4 L, cu, cv, ka, kb, di;
                int n = imin(4, w - x0);
                for (int i = 0; i < 4; i++) {
                    int x = imin(w - 1, x0 + i);
                    float q = m[x];
                    if (inner && x >= 2 && x < w - 2) {
                        const uint16_t *p = m + x;
                        float no = p[-w], so = p[w], ea = p[1], we = p[-1], co = p[-w + 1] + p[-w - 1] + p[w + 1] + p[w - 1], cr = no + so + ea + we;
                        float near = (4 * q + 2 * cr + co) / 16, far = (cr + co + p[-2] + p[2] + p[-2 * w] + p[2 * w]) / 12;
                        float d = (q - near) * 1.5f + (q - far) * 0.6f;
                        d = d > edge ? d - edge : d < -edge ? d + edge : 0;
                        float hi = fmax1(q, fmax1(fmax1(no, so), fmax1(ea, we))), lo = fmin1(q, fmin1(fmin1(no, so), fmin1(ea, we))), room = (hi - lo) * 0.18f;
                        q = fmax1(0, fmax1(lo - room, fmin1(hi + room, q + d * amount)));
                    }
                    L[i] = q / unit;
                    float cx = (x - 0.5f) / 2, gx = fmax1(0, fmin1(tw - 1.001f, (x + 0.5f) / 8 - 0.5f));
                    int jx = imax(0, imin(hw - 2, (int) (cx + 1) - 1)), ix = (int) gx;
                    float fx = fmax1(0, fmin1(1, cx - jx)), tx = gx - ix;
                    float w0 = (1 - fx) * (1 - fy), w1 = fx * (1 - fy), w2 = (1 - fx) * fy, w3 = fx * fy;
                    cu[i] = u0[jx] * w0 + u0[jx + 1] * w1 + u0[jx + hw] * w2 + u0[jx + hw + 1] * w3;
                    cv[i] = v0[jx] * w0 + v0[jx + 1] * w1 + v0[jx + hw] * w2 + v0[jx + hw + 1] * w3;
                    w0 = (1 - tx) * (1 - ty); w1 = tx * (1 - ty); w2 = (1 - tx) * ty; w3 = tx * ty;
                    ka[i] = a0[ix] * w0 + a0[ix + 1] * w1 + a0[ix + tw] * w2 + a0[ix + tw + 1] * w3;
                    kb[i] = b0[ix] * w0 + b0[ix + 1] * w1 + b0[ix + tw] * w2 + b0[ix + tw + 1] * w3;
                    seed = seed * 1103515245u + 12345u;
                    di[i] = ((seed >> 16) & 255) / 255.0f - 0.5f;
                }
                f4 zero = all(0), one = all(1), g = L - (cu + cv) * all(0.25f), r = vmax(zero, g + cu), b = vmax(zero, g + cv);
                g = vmax(zero, g);
                r = r * r - all(br); g = g * g - all(bg); b = b * b - all(bb);
                f4 R = all(c[0]) * r + all(c[1]) * g + all(c[2]) * b, G = all(c[3]) * r + all(c[4]) * g + all(c[5]) * b, B = all(c[6]) * r + all(c[7]) * g + all(c[8]) * b;
                f4 lr = all(0.2126f), lg = all(0.7152f), lb = all(0.0722f);
                f4 lum = vmax(zero, lr * R + lg * G + lb * B), ll = log2v(vmax(all(2e-5f), lum + all(floor))), real = lum / (lum + all(floor));
                f4 base = ka * ll + kb, detail = vmax(all(-1.2f), vmin(all(1.2f), ll - base)) * all(clarity) * real;
                f4 ev = base + all(exposure + 2.474f);
                f4 up = all(2.45f) * (one - expn(vmax(zero, ev) * all(1 / 2.45f))), down = all(-8.5f / shadows) * (one - pow2(vmin(zero, ev) * all(shadows / 8.5f * 1.442695f)));
                f4 t = pick(ev > zero, up, down) + all(0.2f) * ev * expn(ev * ev * all(0.2f)) - base - all(2.474f);
                f4 q = pow2(t + detail);
                R *= q; G *= q; B *= q; lum *= q;
                f4 sat = all(sat0) * vmin(one, all(0.55f) + lum * all(22)) * real;
                R = lum + (R - lum) * sat; G = lum + (G - lum) * sat; B = lum + (B - lum) * sat;
                f4 top = vmax(R, vmax(G, B));
                i4 high = top > all(0.75f);
                f4 kn = knee(top), z = pick(high, kn / vmax(top, all(1e-6f)), one), wash = pick(high, vmin(one, vmax(zero, top - one) * all(0.35f)), zero);
                R *= z; G *= z; B *= z;
                R += (kn - R) * wash; G += (kn - G) * wash; B += (kn - B) * wash;
                R = (srgb(R, table) - all(black)) * all(stretch); G = (srgb(G, table) - all(black)) * all(stretch); B = (srgb(B, table) - all(black)) * all(stretch);
                if (curve) {
                    f4 a = vmax(all(0.002f), lr * R + lg * G + lb * B), p = within(a, 0, 0.99999f) * all(256), o;
                    for (int i = 0; i < 4; i++) { int j = (int) p[i]; o[i] = curve[j] + (curve[j + 1] - curve[j]) * (p[i] - j); }
                    f4 s = o / a;
                    s = pick(s > one, one + (s - one) * all(0.55f), s + (one - s) * all(0.35f));
                    R = o + (R - a) * s; G = o + (G - a) * s; B = o + (B - a) * s;
                }
                f4 full = all(255), half = di + all(0.5f);
                i4 ir = __builtin_convertvector(within(R * full + half, 0, 255), i4), ig = __builtin_convertvector(within(G * full + half, 0, 255), i4), ib = __builtin_convertvector(within(B * full + half, 0, 255), i4);
                i4 px = (i4){-16777216, -16777216, -16777216, -16777216} | (ir << 16) | (ig << 8) | ib;
                for (int i = 0; i < n; i++) out[(int64_t) (y - y0) * w + x0 + i] = px[i];
            }
        }
    }
    unpin(k, 8);
    return ok;
}
