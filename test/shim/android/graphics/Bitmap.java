package android.graphics;
public class Bitmap { public final java.awt.image.BufferedImage i; public Bitmap(java.awt.image.BufferedImage i){this.i=i;}
 public static class Config { public static final Config ARGB_8888 = new Config(); } public static Bitmap createBitmap(int w,int h,Config c){return new Bitmap(new java.awt.image.BufferedImage(w,h,2));}
 public int getWidth(){return i.getWidth();} public int getHeight(){return i.getHeight();} }
