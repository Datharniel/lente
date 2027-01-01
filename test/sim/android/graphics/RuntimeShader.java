package android.graphics;
/** Guarda o que recebe, e recusa nomes que o código não declara. */
public class RuntimeShader extends Shader { public static RuntimeShader last; public static boolean broken; public final java.util.Map<String, Object> v = new java.util.HashMap<String, Object>(); private final String code; public RuntimeShader(String c) { if (broken) throw new IllegalArgumentException("shader"); code = c; last = this; }
 private void put(String t, String n, Object o) { if (!java.util.regex.Pattern.compile("uniform " + t + " " + n + ";").matcher(code).find()) throw new IllegalArgumentException(n); v.put(n, o); }
 public void setFloatUniform(String n, float a) { put("float", n, a); } public void setFloatUniform(String n, float[] a) { put("float" + a.length, n, a.clone()); } public void setInputShader(String n, Shader s) { put("shader", n, s); } }
