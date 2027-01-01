package android.graphics;
import java.awt.*; import java.awt.geom.*; import java.util.*;
public class Canvas { Graphics2D g; Deque<Graphics2D> st=new ArrayDeque<>();
 public Canvas(java.awt.image.BufferedImage i){g=i.createGraphics();hints(g);}
 public Canvas(Bitmap b){this(b.i);} public void scale(float x,float y){g.scale(x,y);}
 static void hints(Graphics2D g){g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,RenderingHints.VALUE_STROKE_PURE);g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);}
 public int save(){st.push(g);g=(Graphics2D)g.create();return 0;} public void restore(){g.dispose();g=st.pop();}
 public void rotate(float a,float x,float y){g.rotate(Math.toRadians(a),x,y);}
 public boolean clipRect(RectF r){g.clip(new Rectangle2D.Float(r.left,r.top,r.width(),r.height()));return true;} public boolean clipPath(Path p){g.clip(p.p);return true;}
 void sh(Shape s,Paint p){g.setColor(new java.awt.Color(p.color,true)); if(p.style==Paint.Style.FILL)g.fill(s); else{g.setStroke(new BasicStroke(p.w,BasicStroke.CAP_ROUND,BasicStroke.JOIN_MITER));g.draw(s);}}
 public void drawRect(float l,float t,float r,float b,Paint p){sh(new Rectangle2D.Float(l,t,r-l,b-t),p);}
 public void drawRoundRect(RectF r,float a,float b,Paint p){sh(new RoundRectangle2D.Float(r.left,r.top,r.width(),r.height(),2*a,2*b),p);}
 public void drawCircle(float x,float y,float r,Paint p){sh(new Ellipse2D.Float(x-r,y-r,2*r,2*r),p);}
 public void drawLine(float a,float b,float c,float d,Paint p){g.setColor(new java.awt.Color(p.color,true));g.setStroke(new BasicStroke(p.w,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.draw(new Line2D.Float(a,b,c,d));}
 public void drawArc(RectF r,float a,float w,boolean c,Paint p){sh(new Arc2D.Float(r.left,r.top,r.width(),r.height(),-a,-w,Arc2D.OPEN),p);}
 public void drawPath(Path q,Paint p){sh(q.p,p);}
 public void drawText(String t,float x,float y,Paint p){g.setColor(new java.awt.Color(p.color,true));g.setFont(p.font());float w=p.measureText(t);g.drawString(t,p.al==Paint.Align.CENTER?x-w/2:x,y);}
 public void drawBitmap(Bitmap b,Rect s,RectF r,Paint p){Graphics2D g=(Graphics2D)this.g.create();int al=p.color>>>24;if(al>0&&al<255)g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER,al/255f));g.drawImage(b.i,(int)r.left,(int)r.top,(int)r.right,(int)r.bottom,s.left,s.top,s.right,s.bottom,null);} }
