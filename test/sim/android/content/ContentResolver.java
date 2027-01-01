package android.content;
import android.net.Uri; import java.io.*; import java.util.*;
/** A galeria do telemóvel, em memória. */
public class ContentResolver {
    public static class Row { public long id; public Uri uri; public Map<String, Object> v = new HashMap<String, Object>(); public byte[] data = new byte[0]; public String name() { return (String) v.get("_display_name"); } }
    public final Map<Uri, Row> rows = new LinkedHashMap<Uri, Row>(); private long n = 100; public boolean full;
    public synchronized Uri insert(Uri b, ContentValues v) { if (full) return null; Row r = new Row(); r.id = n++; r.uri = Uri.withAppendedId(b, r.id); r.v.putAll(v.m); r.v.put("date_added", r.id); rows.put(r.uri, r); return r.uri; }
    public synchronized int update(Uri u, ContentValues v, String w, String[] a) { Row r = rows.get(u); if (r == null) return 0; r.v.putAll(v.m); return 1; }
    public synchronized int delete(Uri u, String w, String[] a) { return rows.remove(u) == null ? 0 : 1; }
    public OutputStream openOutputStream(final Uri u) { return new ByteArrayOutputStream() { @Override public void close() { synchronized (ContentResolver.this) { rows.get(u).data = toByteArray(); } } }; }
    public synchronized InputStream openInputStream(Uri u) throws FileNotFoundException { Row r = rows.get(u); if (r == null) throw new FileNotFoundException(); return new ByteArrayInputStream(r.data); }
    public synchronized android.os.ParcelFileDescriptor openFileDescriptor(Uri u, String m) { android.os.ParcelFileDescriptor f = new android.os.ParcelFileDescriptor(); f.size = rows.get(u).data.length; return f; }
    public synchronized android.database.Cursor query(Uri b, final String[] want, String w, String[] a, String o) {
        final List<Row> l = new ArrayList<Row>(); for (Row r : rows.values()) if (r.uri.toString().startsWith(b.toString()) && Integer.valueOf(0).equals(r.v.get("is_pending")) && r.v.get("is_trashed") == null && (!w.startsWith("_display_name") || a[0].equals(r.name()))) l.add(0, r); final int[] at = {-1};
        return (android.database.Cursor) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{android.database.Cursor.class}, new java.lang.reflect.InvocationHandler() { public Object invoke(Object p, java.lang.reflect.Method m, Object[] x) { String k = m.getName(); if (k.equals("moveToNext")) return ++at[0] < l.size(); if (k.equals("moveToFirst")) { at[0] = 0; return !l.isEmpty(); } if (k.equals("close")) return null; String c = want[(Integer) x[0]]; Row r = l.get(at[0]); Object v = c.equals("_id") ? (Object) r.id : r.v.get(c); if (k.equals("getLong")) return v == null ? 0L : ((Number) v).longValue(); if (k.equals("getInt")) return v == null ? 0 : ((Number) v).intValue(); return v; } });
    }
}
