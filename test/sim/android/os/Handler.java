package android.os;
public class Handler { final Looper l; public Handler(Looper l) { this.l = l; } public boolean post(Runnable r) { return postDelayed(r, 0); } public boolean postDelayed(Runnable r, long ms) { if (l.dead) return false; Time.at(Time.now() + ms * 1000000L, r, this); return true; } public void removeCallbacks(Runnable r) { Time.remove(r, this); } }
