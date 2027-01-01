package android.os;
public class SystemClock { public static long uptimeMillis() { return Time.now() / 1000000; } public static long elapsedRealtime() { return uptimeMillis(); } public static long elapsedRealtimeNanos() { return Time.now(); } }
