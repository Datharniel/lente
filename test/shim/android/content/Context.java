package android.content;
public class Context {
    public static class Metrics { public float density = 2.625f; }
    public static class Res { public Metrics m = new Metrics(); public Metrics getDisplayMetrics() { return m; } }
    public Res r = new Res();
    public Res getResources() { return r; }
}
