package android.hardware.camera2;
/** O teste diz que câmaras há e o que elas fazem. */
public class CameraManager { public interface Phone { String[] ids(); CameraCharacteristics chars(String id); void open(String id, CameraDevice.StateCallback c, android.os.Handler h); } public Phone phone; public String[] getCameraIdList() { return phone.ids(); } public CameraCharacteristics getCameraCharacteristics(String id) { return phone.chars(id); } public void openCamera(String id, CameraDevice.StateCallback c, android.os.Handler h) { phone.open(id, c, h); } }
