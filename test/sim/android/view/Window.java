package android.view;
public class Window { public int color; public void addFlags(int f) {} private final WindowManager.LayoutParams p = new WindowManager.LayoutParams(); public WindowManager.LayoutParams getAttributes() { return p; } public void setAttributes(WindowManager.LayoutParams p) {} public void setSoftInputMode(int m) {} public void setColorMode(int c) { color = c; } }
