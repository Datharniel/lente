package android.content;
public class Context {
    public static final int MODE_PRIVATE = 0; public static final String SENSOR_SERVICE = "sensor", CAMERA_SERVICE = "camera", LOCATION_SERVICE = "location", CLIPBOARD_SERVICE = "clip";
    public static final ContentResolver gallery = new ContentResolver(); public static final java.util.Map<String, Object> services = new java.util.HashMap<String, Object>(); public static java.io.File cache; public static final java.util.Set<String> granted = new java.util.HashSet<String>(); private static final android.content.res.Resources res = new android.content.res.Resources();
    public android.content.res.Resources getResources() { return res; } public Context getApplicationContext() { return this; } public ContentResolver getContentResolver() { return gallery; } public java.io.File getCacheDir() { return cache; } public String getPackageName() { return "io.github.datharniel.lente"; } public android.content.pm.PackageManager getPackageManager() { return new android.content.pm.PackageManager(); }
    public Object getSystemService(String n) { return services.get(n); } @SuppressWarnings("unchecked") public <T> T getSystemService(Class<T> c) { return (T) services.get(c.getName()); } public int checkSelfPermission(String p) { return granted.contains(p) ? 0 : -1; } public void startActivity(Intent i) {}
}
