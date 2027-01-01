package android.os;
/** Relógio e fila de acontecimentos do telemóvel de faz de conta: tudo o que é Handler corre aqui, por ordem de tempo. */
public class Time {
    private static long now = 1000000000L, n;
    private static class Ev implements Comparable<Ev> { long t, k; Runnable r; Object who; public int compareTo(Ev e) { return t != e.t ? Long.compare(t, e.t) : Long.compare(k, e.k); } }
    private static final java.util.PriorityQueue<Ev> q = new java.util.PriorityQueue<Ev>();
    public static synchronized long now() { return now; }
    public static synchronized void at(long t, Runnable r, Object who) { Ev e = new Ev(); e.t = Math.max(now, t); e.k = n++; e.r = r; e.who = who; q.add(e); }
    public static synchronized void remove(Runnable r, Object who) { for (java.util.Iterator<Ev> i = q.iterator(); i.hasNext(); ) { Ev e = i.next(); if (e.who == who && (r == null || e.r == r)) i.remove(); } }
    public static void run(double ms) { long end = now() + (long) (ms * 1e6); while (true) { Ev e; synchronized (Time.class) { e = q.peek(); if (e == null || e.t > end) { now = end; return; } q.poll(); now = Math.max(now, e.t); } e.r.run(); } }
}
