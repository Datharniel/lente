package android.graphics;
import java.awt.*; import java.awt.font.*;
public class Paint { public static final int ANTI_ALIAS_FLAG=1, FILTER_BITMAP_FLAG=2; public enum Style{FILL,STROKE} public enum Cap{ROUND} public enum Align{LEFT,CENTER,RIGHT}
 public int color; public Style style=Style.FILL; public float w=1,size=12; public Typeface tf; public Align al=Align.LEFT;
 public static final FontRenderContext FRC=new FontRenderContext(null,true,true);
 public Paint(){} public ColorFilter filter; public ColorFilter setColorFilter(ColorFilter f){filter=f;return f;} public Paint(int f){} public void setColor(int c){color=c;} public int getColor(){return color;} public void setStyle(Style s){style=s;}
 public void setStrokeWidth(float x){w=x;} public void setStrokeCap(Cap c){} public void setTextSize(float s){size=s;} public Typeface setTypeface(Typeface t){tf=t;return t;}
 public void setTextAlign(Align a){al=a;} public Font font(){return tf.f.deriveFont(size);}
 public float measureText(String t){return (float)font().getStringBounds(t,FRC).getWidth();}
 public float ascent(){return -font().getLineMetrics("A",FRC).getAscent();} public float descent(){return font().getLineMetrics("A",FRC).getDescent();} }
