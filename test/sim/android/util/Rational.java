package android.util;
public class Rational extends Number { final int a, b; public Rational(int a, int b) { this.a = a; this.b = b; } public float floatValue() { return a / (float) b; } public double doubleValue() { return a / (double) b; } public int intValue() { return a / b; } public long longValue() { return a / b; } }
