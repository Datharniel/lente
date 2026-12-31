package android.service.quicksettings;
/** Só para compilar: a classe verdadeira (API 24) está no telemóvel. Não vai no APK. */
public abstract class TileService extends android.app.Service {
    @Override public android.os.IBinder onBind(android.content.Intent i) { throw new RuntimeException("stub"); }
    public void onClick() {}
    public final void startActivityAndCollapse(android.content.Intent i) {}
    public final void startActivityAndCollapse(android.app.PendingIntent i) {}
}
