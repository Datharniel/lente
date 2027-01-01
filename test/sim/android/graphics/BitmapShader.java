package android.graphics;
public class BitmapShader extends Shader { public final Bitmap b; public int mode; public BitmapShader(Bitmap b, TileMode x, TileMode y) { this.b = b; } public void setFilterMode(int m) { mode = m; } }
