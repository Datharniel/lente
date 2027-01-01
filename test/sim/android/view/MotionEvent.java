package android.view;
public class MotionEvent { public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3,ACTION_POINTER_DOWN=5,ACTION_POINTER_UP=6;
 int a; float[] c; public MotionEvent(int a,float... c){this.a=a;this.c=c;} public int getActionMasked(){return a;} public int getPointerCount(){return c.length/2;}
 public float getX(){return c[0];} public float getY(){return c[1];} public float getX(int i){return c[2*i];} public float getY(int i){return c[2*i+1];} }

