package android.hardware.camera2.params;
public class OutputConfiguration { public final android.view.Surface s; public String id; public long range = 1; public OutputConfiguration(android.view.Surface s) { this.s = s; } public void setPhysicalCameraId(String i) { id = i; } public void setDynamicRangeProfile(long p) { range = p; } }
