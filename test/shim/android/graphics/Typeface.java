package android.graphics;
import java.awt.Font;
public class Typeface { public static final int NORMAL=0; public Font f;
 public static Typeface create(String n,int s){ Typeface t=new Typeface(); try{ t.f=Font.createFont(Font.TRUETYPE_FONT,new java.io.File("/usr/share/fonts/truetype/roboto/unhinted/RobotoTTF/Roboto-"+(n.contains("medium")?"Medium":"Regular")+".ttf")); }catch(Exception e){ throw new RuntimeException(e);} return t; } }
