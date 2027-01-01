package io.github.datharniel.lente;

/** O shader que mostra um efeito no visor: as mesmas contas de Effects.apply, com menos amostras nos desfoques. */
final class Shade {
    private Shade() {}

    /** Valores que não dependem do momento: {grão, vinheta, halo, faixa}, {desvio, linhas, espelho, traço}. */
    static float[] first(Effects.Fx f) { return new float[]{f.grain, f.vignette, f.halo, f.band}; }
    static float[] second(Effects.Fx f) { return new float[]{f.shift, f.lines, f.mirror ? 1 : 0, f.spots ? 3 : f.ink}; }

    static final String CODE = (
        "uniform shader content;\n"
        + "uniform shader lut;\n"
        // A parte do visor que fica na fotografia: esquerda, topo, largura, altura.
        + "uniform float4 area;\n"
        // Quartos de volta do telemóvel, câmara da frente, e um número que muda para o grão mexer.
        + "uniform float turn;\n"
        + "uniform float front;\n"
        + "uniform float seed;\n"
        + "uniform float4 first;\n"
        + "uniform float4 second;\n"
        + "uniform float3 glow;\n"
        + "float luma(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }\n"
        + "float hash(float2 p) { float3 q = fract(float3(p.xyx) * 0.1031); q += dot(q, q.yzx + 33.33); return fract((q.x + q.y) * q.z); }\n"
        // Do ecrã para a fotografia de pé, e de volta.
        + "float2 up(float2 q) { return turn < 0.5 ? q : turn < 1.5 ? float2(1.0 - q.y, q.x) : turn < 2.5 ? 1.0 - q : float2(q.y, 1.0 - q.x); }\n"
        + "float2 down(float2 u) { return turn < 0.5 ? u : turn < 1.5 ? float2(u.y, 1.0 - u.x) : turn < 2.5 ? 1.0 - u : float2(1.0 - u.y, u.x); }\n"
        + "float3 at(float2 u) { return float3(content.eval(area.xy + down(clamp(u, 0.0, 1.0)) * area.zw).rgb); }\n"
        + "float3 look(float3 c) { float b = clamp(c.b, 0.0, 1.0) * 31.0; float s = min(floor(b), 30.0); float2 g = clamp(c.rg, 0.0, 1.0) * 31.0 + 0.5; return mix(float3(lut.eval(float2(g.x + s * 32.0, g.y)).rgb), float3(lut.eval(float2(g.x + s * 32.0 + 32.0, g.y)).rgb), b - s); }\n"
        + "float jitter(float v) { float a = fract(sin(floor(v * 240.0) * 12.9898) * 43758.547) - 0.5; return a * 0.0016 + sin(v * 21.0) * 0.0007; }\n"
        + "float pairOf(float2 s, float2 d) { return luma(at(s + d)) + luma(at(s - d)); }\n"
        + "half4 main(float2 p) {\n"
        + "  float2 u = up((p - area.xy) / area.zw);\n"
        + "  float2 size = turn < 0.5 || (turn > 1.5 && turn < 2.5) ? area.zw : area.wz;\n"
        + "  float big = max(size.x, size.y);\n"
        + "  float2 s = u;\n"
        + "  if (second.z > 0.5) { if (front > 0.5) { s.x = max(s.x, 1.0 - s.x); } else { s.x = min(s.x, 1.0 - s.x); } }\n"
        + "  float3 raw = at(s);\n"
        + "  float2 one = 1.0 / size;\n"
        + "  if (second.x > 0.0) { float j = jitter(u.y); float cut = max(1.0, big * @SPLIT) * second.x / size.x; raw = float3(at(s + float2(j + cut, 0.0)).r, at(s + float2(j, 0.0)).g, at(s + float2(j - cut, 0.0)).b); }\n"
        + "  if (first.w > 0.0) {\n"
        + "    float r = smoothstep(0.10, 0.42, abs(u.y - 0.52)) * big * @BLUR;\n"
        + "    if (r > 0.4) { float3 t = raw; for (int i = 1; i < 30; i++) { float a = float(i) * 2.399963; t += at(s + float2(cos(a), sin(a)) * sqrt(float(i) / 30.0) * r * one); } raw = t / 30.0; }\n"
        + "  }\n"
        + "  float3 c = look(raw);\n"
        + "  if (second.w > 2.5) {\n"
        + "    float2 e = max(1.0, big * 0.0016) * one; float m = (luma(raw) * 2.0 + pairOf(s, float2(e.x, 0.0)) + pairOf(s, float2(0.0, e.y))) / 6.0; float a = 0.0;\n"
        + "    float2 w = big * @SMALL * one; float2 z = big * @LARGE * one; float n = 9.0; float f = 9.0; float side = 0.0;\n"
        + "    for (int i = 0; i < 8; i++) { float2 g = float2(cos(float(i) * 0.3926991), sin(float(i) * 0.3926991)); float two = pairOf(s, g * w) * 0.5; n = min(n, two); side = max(side, two); f = min(f, pairOf(s, g * z) * 0.5); }\n"
        + "    a = n < 0.16 ? 0.0 : smoothstep(0.22, 0.42, (n - m) / (n + 0.05)); float l = f < 0.16 ? 0.0 : smoothstep(0.22, 0.42, (f - m) / (f + 0.05)) * (1.0 - smoothstep(0.3, 0.5, (side - m) / (side + 0.05))); a = max(a, l);\n"
        + "    c = mix(c, float3(1.0, 0.16, 0.30), a);\n"
        + "  } else if (second.w > 0.5) {\n"
        + "    float2 e = max(1.0, big * @EDGE) * one;\n"
        + "    float a = luma(at(s - e)); float b = luma(at(s + float2(0.0, -e.y))); float d = luma(at(s + float2(e.x, -e.y))); float g = luma(at(s + float2(-e.x, 0.0)));\n"
        + "    float i = luma(at(s + float2(e.x, 0.0))); float j = luma(at(s + float2(-e.x, e.y))); float k = luma(at(s + float2(0.0, e.y))); float l = luma(at(s + e)); float m = luma(raw);\n"
        + "    float2 n = float2(d + 2.0 * i + l - a - 2.0 * g - j, j + 2.0 * k + l - a - 2.0 * b - d);\n"
        + "    float edge = length(n) / (0.25 + m);\n"
        + "    float2 w = u * size / big;\n"
        + "    if (second.w < 1.5) {\n"
        + "      float top = max(0.02, luma(c)); float z = top * 4.5; float whole = floor(z); float flat1 = (whole + smoothstep(0.35, 0.65, z - whole) + 0.25) / 4.6;\n"
        + "      float2 x = fract(float2(w.x + w.y, w.x - w.y) * 0.70711 / @DOT) - 0.5;\n"
        + "      float q = 0.46 * sqrt(clamp((0.52 - m) / 0.42, 0.0, 1.0));\n"
        + "      float dot1 = q > 0.05 ? 1.0 - 0.34 * (1.0 - smoothstep(q - 0.07, q + 0.07, length(x))) : 1.0;\n"
        + "      c = clamp(c * (flat1 / top) * dot1 * (1.0 - 0.94 * smoothstep(0.42, 0.95, edge)), 0.0, 1.0);\n"
        + "    } else {\n"
        + "      float line = smoothstep(0.10, 0.85, edge); float h1 = 0.5 + 0.5 * cos((w.x + w.y * 1.25) * 210.0 * 6.283185); float h2 = 0.5 + 0.5 * cos((w.x * 1.2 - w.y) * 190.0 * 6.283185);\n"
        + "      float dark = 0.42 * clamp((0.58 - m) / 0.5, 0.0, 1.0) * (0.35 + 0.65 * h1) + 0.38 * clamp((0.30 - m) / 0.3, 0.0, 1.0) * (0.3 + 0.7 * h2);\n"
        + "      float t = clamp((0.965 - 0.06 * clamp(1.0 - m * 1.25, 0.0, 1.0)) * (1.0 - 0.86 * line) * (1.0 - dark), 0.0, 1.0);\n"
        + "      c = float3(t, t * 0.99, t * 0.965);\n"
        + "    }\n"
        + "  }\n"
        + "  if (first.z > 0.0) {\n"
        + "    float t = 0.0; float n = 0.0;\n"
        + "    for (int i = 0; i < 26; i++) { float a = float(i) * 2.399963; float r = sqrt((float(i) + 0.5) / 26.0) * 2.4; float k = exp(-r * r * 0.5); float l = smoothstep(0.62, 1.0, luma(at(u + float2(cos(a), sin(a)) * r * big * @HALO * 0.41 * one))); t += k * l * l; n += k; }\n"
        + "    c = 1.0 - (1.0 - c) * (1.0 - min(float3(1.0), first.z * t / n * glow));\n"
        + "  }\n"
        + "  float gain = 1.0;\n"
        + "  if (second.y > 0.0) { gain *= 1.0 - 0.13 * second.y * (0.5 + 0.5 * cos(u.y * 6.283185 * 240.0)); }\n"
        + "  if (first.y > 0.0) { gain *= 1.0 - first.y * smoothstep(0.45, 1.05, length((u - 0.5) * 2.0) * 0.70711); }\n"
        + "  float n = 0.0;\n"
        + "  if (first.x > 0.0) { float l = luma(c); float2 x = floor(p); n = (hash(x + seed * 17.0) + hash(x + 91.0 + seed * 31.0) + hash(x * 1.7 + 13.0 + seed) - 1.5) * 2.0 * first.x * 0.085 * (0.35 + 2.6 * l * (1.0 - l)); }\n"
        + "  return half4(half3(clamp(c * gain + n, 0.0, 1.0)), 1.0);\n"
        + "}\n")
        .replace("@SMALL", number(Effects.SPOT[0])).replace("@LARGE", number(Effects.SPOT[1])).replace("@SPLIT", number(Effects.SPLIT)).replace("@BLUR", number(Effects.BLUR)).replace("@EDGE", number(Effects.EDGE)).replace("@DOT", number(Effects.DOT)).replace("@HALO", number(Effects.HALO));

    private static String number(float v) { return String.format(java.util.Locale.ROOT, "%.6f", v); }

    /** A zona da fotografia em píxeis do visor, para um recorte feito pela app (zoom) de crop vezes. */
    static float[] area(float w, float h, float left, float top, float right, float bottom, float crop) {
        float cx = w / 2, cy = h / 2;
        return new float[]{cx + (left - cx) / crop, cy + (top - cy) / crop, (right - left) / crop, (bottom - top) / crop};
    }
}
