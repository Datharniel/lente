package android.graphics;

/** Só para compilar: a classe verdadeira existe no Android 13 e seguintes. */
public class RuntimeShader extends Shader {
    public RuntimeShader(String code) { throw new RuntimeException(); }
    public void setFloatUniform(String name, float a) { throw new RuntimeException(); }
    public void setFloatUniform(String name, float[] v) { throw new RuntimeException(); }
    public void setInputShader(String name, Shader s) { throw new RuntimeException(); }
}
