package android.media;
public abstract class Image { public static abstract class Plane { public abstract int getRowStride(); public abstract java.nio.ByteBuffer getBuffer(); } public abstract int getWidth(); public abstract int getHeight(); public abstract long getTimestamp(); public abstract Plane[] getPlanes(); public abstract void close(); }
