package android.location;
public class Location { public double lat, lon; public long at = android.os.SystemClock.elapsedRealtimeNanos(); public Location(String p) {} public long getElapsedRealtimeNanos() { return at; } }
