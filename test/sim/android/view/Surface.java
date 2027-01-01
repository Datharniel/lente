package android.view;
public class Surface { public Object to; public boolean gone; public Surface() {} public Surface(android.graphics.SurfaceTexture t) { to = t; } public void release() { gone = true; } }
