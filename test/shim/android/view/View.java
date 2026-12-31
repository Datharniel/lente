package android.view;
import android.content.Context; import android.graphics.Canvas;
public class View { int w,h; public View(Context c){} public int getWidth(){return w;} public int getHeight(){return h;}
 public void size(int a,int b){w=a;h=b;onSizeChanged(a,b,0,0);} protected void onSizeChanged(int a,int b,int c,int d){}
 protected void onDraw(Canvas c){} public void draw(Canvas c){onDraw(c);} public void invalidate(){} public void postInvalidateOnAnimation(){}
 public boolean postDelayed(Runnable r,long t){return true;} public boolean removeCallbacks(Runnable r){return true;} public boolean onTouchEvent(MotionEvent e){return false;} }
