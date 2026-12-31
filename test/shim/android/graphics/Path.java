package android.graphics;
import java.awt.geom.*;
public class Path { public Path2D.Float p=new Path2D.Float();
 public enum Direction{CW,CCW} public enum FillType{EVEN_ODD,WINDING}
 public void reset(){p=new Path2D.Float();} public void setFillType(FillType t){p.setWindingRule(Path2D.WIND_EVEN_ODD);}
 public void addRect(RectF r,Direction d){p.append(new Rectangle2D.Float(r.left,r.top,r.width(),r.height()),false);}
 public void addRoundRect(RectF r,float a,float b,Direction d){p.append(new RoundRectangle2D.Float(r.left,r.top,r.width(),r.height(),2*a,2*b),false);}
 public void addCircle(float x,float y,float r,Direction d){p.append(new Ellipse2D.Float(x-r,y-r,2*r,2*r),false);}
 public void moveTo(float x,float y){p.moveTo(x,y);} public void lineTo(float x,float y){p.lineTo(x,y);} public void close(){p.closePath();} }
