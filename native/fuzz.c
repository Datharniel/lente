/*
 * Procura acessos fora dos vetores: um JNI de faz de conta entrega à biblioteca vetores com o tamanho exato, tamanhos ao
 * acaso (certos, errados e absurdos) e valores ao acaso, incluindo NaN e infinitos. Corre com ASan e UBSan (fuzz.sh).
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "lente.c"

typedef struct { int n, size; void *p; } Arr;
static int held;
static jsize len(JNIEnv *e, jarray a) { if (held) abort(); return ((Arr *) a)->n; }
static void *crit(JNIEnv *e, jarray a, jboolean *c) { held++; return ((Arr *) a)->p; }
static void rel(JNIEnv *e, jarray a, void *p, jint m) { if (--held < 0) abort(); }
static void ints(JNIEnv *e, jintArray a, jsize s, jsize n, jint *o) { if (held || s + n > ((Arr *) a)->n) abort(); memcpy(o, (jint *) ((Arr *) a)->p + s, n * 4L); }
static void floats(JNIEnv *e, jfloatArray a, jsize s, jsize n, jfloat *o) { if (held || s + n > ((Arr *) a)->n) abort(); memcpy(o, (jfloat *) ((Arr *) a)->p + s, n * 4L); }

static uint64_t z = 88172645463325252ull;
static uint32_t rnd(void) { z ^= z << 13; z ^= z >> 7; z ^= z << 17; return (uint32_t) (z >> 16); }
static int in(int a, int b) { return a + (int) (rnd() % (uint32_t) (b - a + 1)); }
static Arr pool[64]; static int used;
static int wild;   /* quantos por cento dos valores são estranhos */
static void *mk(long n, int size, float lo, float hi) {
    if (n < 0) n = 0;
    if (wild && in(0, 99) < 3) n = in(0, (int) n + 2);
    Arr *a = &pool[used++];
    a->n = (int) n; a->size = size; a->p = malloc(n * size ? n * size : 1);
    for (long i = 0; i < n; i++) {
        float v = lo + (hi - lo) * (rnd() & 0xFFFFF) / 1048576.0f;
        if (size == 4) { if (wild && in(0, 999) < wild) { uint32_t odd[] = {0x7fc00000, 0x7f800000, 0xff800000, 0x7f7fffff, 0xff7fffff, rnd()}; memcpy((char *) a->p + 4 * i, &odd[in(0, 5)], 4); } else ((float *) a->p)[i] = v; }
        else if (size == 2) ((uint16_t *) a->p)[i] = (uint16_t) v; else if (size == 1) ((uint8_t *) a->p)[i] = (uint8_t) v; else ((double *) a->p)[i] = v;
    }
    return a;
}
static void *mi(int n, const int *v) { Arr *a = &pool[used++]; a->n = n; a->size = 4; a->p = malloc(4L * n); memcpy(a->p, v, 4L * n); return a; }
static uint64_t hash(void *q) { Arr *a = q; uint64_t h = 1469598103934665603ull; for (long i = 0; i < (long) a->n * a->size; i++) h = (h ^ ((uint8_t *) a->p)[i]) * 1099511628211ull; return h; }
static double mean(void *q) { Arr *a = q; double s = 0; for (int i = 0; i < a->n; i++) s += ((float *) a->p)[i]; return s / (a->n ? a->n : 1); }
static int odd(int v) { return wild && in(0, 99) < 4 ? (int[]){0, -1, v + 1, v - 1, 2147483647, -2147483647 - 1, 1 << 20}[in(0, 6)] : v; }

int main(int argc, char **argv) {
    struct JNINativeInterface_ t; memset(&t, 0, sizeof t);
    t.GetArrayLength = len; t.GetPrimitiveArrayCritical = crit; t.ReleasePrimitiveArrayCritical = rel; t.GetIntArrayRegion = ints; t.GetFloatArrayRegion = floats;
    const struct JNINativeInterface_ *f = &t; JNIEnv *e = (JNIEnv *) &f;
    if (argc > 2) z ^= (uint64_t) atoi(argv[2]) * 0x9E3779B97F4A7C15ull;
    int rounds = argc > 1 ? atoi(argv[1]) : 2000, yes = 0, all_ = 0;
    for (int r = 0; r < rounds; r++) {
        wild = r < 40 ? 0 : 5;
        int w = in(8, 90), h = in(8, 70), cf[][4] = {{0, 1, 1, 2}, {1, 0, 2, 1}, {1, 2, 0, 1}, {2, 1, 1, 0}}, hw = (w + 1) / 2, hh = (h + 1) / 2; long n = (long) w * h; int ok[12] = {0}; double s[12] = {0};
        int *c = cf[in(0, 3)]; if (wild && in(0, 50) == 0) c = (int[]){9, -3, 77, 1 << 30};
        void *o = mk(n, 4, 0, 1); int y0 = in(0, h - 1), y1 = in(y0 + 1, h);
        ok[0] = NAME(normal)(e, 0, mk(n, 2, 0, 1023), o, odd(w), odd(h), in(0, 9), mk(4, 4, 64, 64), mk(4, 4, .001f, .001f), .05f); s[0] = mean(o);
        o = mk(49, 8, 0, 0); ok[1] = NAME(costs)(e, 0, mk(n, 4, 0, 255), odd(w), odd(h), odd(in(0, w - 8)), odd(in(0, h - 8)), mk(n, 4, 0, 255), w, h, odd(in(0, w)), odd(in(0, h)), odd(8), 3, o); if (ok[1]) for (int i = 0; i < 49; i++) s[1] += ((double *) ((Arr *) o)->p)[i];
        o = mk((long) w * (y1 - y0), 4, 0, 0); ok[2] = NAME(kernels)(e, 0, mk(n, 4, 0, 255), odd(w), odd(h), odd(y0), odd(y1), o, mk((long) w * (y1 - y0), 4, 0, 0), mk((long) w * (y1 - y0), 4, 0, 0), 2, .42f); s[2] = mean(o);
        o = mk(4L * w * (y1 - y0), 4, 0, 0); ok[3] = NAME(expect)(e, 0, mk(3 * n, 2, 0, 60000), odd(w), odd(y0), odd(y1), .05f, mk(4L * w * (y1 - y0), 4, 0, 0), o); s[3] = mean(o);
        { int mw = 2 * w, rows = in(4, 60), ry = in(0, 30), k = y1 - y0, have = (ry + rows) / 2 - (ry + 1) / 2, nodes = w / 16 + 2; Arr *nd = mk(2L * nodes * k, 4, -3, (float) (w > ry + rows ? w : ry + rows) / 2); o = mk((long) w * k, 4, 0, 0);
          ok[4] = NAME(robust)(e, 0, mk((long) mw * rows, 4, 0, 1), odd(mw), odd(ry), odd(rows), mk(4L * w * k, 4, 0, 1), mk(4L * w * k, 4, 0, .1f), odd(w), odd(k), nd, mi(4, c), 1e-3f, 1e-2f, mk(4L * w * (have > 0 ? have : 0) + 10L * w * k, 4, 0, 0), o); s[4] = mean(o); }
        { int mw = in(16, 120), have = in(4, 60), ry = in(0, 40), nx = w / 16 + 2, rows = in(1, 40), hx = in(4, 60), h0 = in(0, 9), h1 = h0 + in(1, 40); long nn = (long) nx * (rows / 16 + 2), hn = (long) hx * (h1 - h0); int d[9] = {odd(w), odd(rows), odd(nx), odd(mw), odd(ry), odd(have), odd(hx), odd(h0), odd(h1)}; o = mk(8L * w * rows, 4, 0, 0);
          ok[5] = NAME(gather)(e, 0, mi(9, d), mi(4, c), mk(nn, 4, -5, mw + 5), mk(nn, 4, ry - 5, ry + have + 5), mk(nn, 4, -5, 2 * hx + 5), mk(nn, 4, 2 * h0 - 5, 2 * h1 + 5), mk(hn, 4, 0, 1), mk(hn, 4, .7f, 3), mk(hn, 4, -.2f, .2f), mk(hn, 4, .7f, 3), mk((long) mw * have, 4, 0, 1), o); s[5] = mean(o); }
        { int st = 1 << in(0, 4); Arr *q = mk((long) w * (y1 - y0), 2, 0, 0); ok[6] = NAME(luma)(e, 0, mk(n, 2, 0, 65535), (jcharArray) q, odd(w), odd(h), odd(y0), odd(y1), odd(st), mk((long) hw * hh, 1, 0, 255), odd(hw), 300, in(0, 1) ? .7f : 0, mk((long) (w / 2) * (h / 2), 4, 0, 1), odd(w / 2), odd(h / 2)); for (int i = 0; i < q->n; i++) s[6] += ((uint16_t *) q->p)[i]; s[6] /= n;
          o = mk((long) w * (y1 - y0), 4, 0, 0); ok[7] = NAME(chroma)(e, 0, mk(n, 4, 0, 1), mk(n, 4, -.2f, .2f), mk(n, 4, -.2f, .2f), o, mk((long) w * (y1 - y0), 4, 0, 0), odd(w), odd(h), odd(y0), odd(y1), odd(st), mk(n, 1, 0, 255), odd(w), .01f, .01f); s[7] = mean(o); }
        { int tw = in(2, 12), th = in(2, 12), d[8] = {odd(w), odd(h), odd(hw), odd(hh), odd(y0), odd(y1), odd(tw), odd(th)}; Arr *fl = mk(23, 4, .2f, .9f), *tb = mk(4098, 4, 0, 1), *px = mk((long) w * (y1 - y0), 4, 0, 0); if (fl->n > 14) ((float *) fl->p)[14] = 22598;
          ok[8] = NAME(finish)(e, 0, mi(8, d), (jfloatArray) fl, mk(n, 2, 0, 60000), mk((long) hw * hh, 4, -.1f, .1f), mk((long) hw * hh, 4, -.1f, .1f), mk((long) tw * th, 4, 0, 1), mk((long) tw * th, 4, -2, 1), (jfloatArray) tb, in(0, 1) ? mk(257, 4, 0, 1) : 0, (jintArray) px); if (ok[8]) for (int i = 0; i < px->n; i++) s[8] += (((uint8_t *) px->p)[4L * i] + ((uint8_t *) px->p)[4L * i + 1]) / (double) px->n; }
        for (int i = 0; i < 9; i++) { all_++; yes += ok[i]; }
        if (r < 40) { for (int i = 0; i < 9; i++) printf("%d:%.3g ", ok[i], s[i]); printf("\n"); }
        while (used) free(pool[--used].p);
    }
    fprintf(stderr, "%d chamadas, %d aceites, nenhuma fora dos vetores\n", all_, yes);
    (void) hash;
    return 0;
}
