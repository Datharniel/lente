package android.graphics;
public class RenderEffect { public final RuntimeShader s; private RenderEffect(RuntimeShader s) { this.s = s; } public static RenderEffect createRuntimeShaderEffect(RuntimeShader s, String c) { if (!s.v.containsKey("lut") || !s.v.containsKey("area") || !s.v.containsKey("glow")) throw new IllegalStateException(); return new RenderEffect(s); } }
