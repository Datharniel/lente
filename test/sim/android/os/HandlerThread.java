package android.os;
public class HandlerThread extends Thread { private final Looper l = new Looper(); public HandlerThread(String n) { super(n); } @Override public synchronized void start() {} public Looper getLooper() { return l; } public boolean quitSafely() { l.dead = true; return true; } }
