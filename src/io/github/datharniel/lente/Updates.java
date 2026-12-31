package io.github.datharniel.lente;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.os.Build;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Versões novas publicadas no GitHub. É o único uso que a app faz da internet.
 * O Android só aceita a atualização se vier assinada com a mesma chave desta app.
 */
final class Updates {
    private Updates() {}
    private static final String BASE = "https://raw.githubusercontent.com/Datharniel/lente/main/dist/";

    private static byte[] get(String file, String fresh, int max) throws IOException {
        // O GitHub guarda cópias durante minutos; o número a mais no endereço pede a versão do momento.
        HttpURLConnection c = (HttpURLConnection) new URL(BASE + file + "?v=" + fresh).openConnection();
        c.setUseCaches(false);
        c.setConnectTimeout(10000); c.setReadTimeout(15000);
        try {
            if (c.getResponseCode() != 200) throw new IOException("resposta " + c.getResponseCode());
            InputStream i = c.getInputStream();
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            int n;
            while ((n = i.read(b)) > 0) { o.write(b, 0, n); if (o.size() > max) throw new IOException("ficheiro grande demais"); }
            return o.toByteArray();
        } finally { c.disconnect(); }
    }

    static String latest() throws IOException {
        String v = new String(get("latest.txt", String.valueOf(System.currentTimeMillis() / 1000), 100), "UTF-8").trim();
        if (!v.matches("\\d{1,3}(\\.\\d{1,3}){1,2}")) throw new IOException("versão ilegível");
        return v;
    }

    /** Descarrega e confirma que é mesmo esta app, numa versão acima da instalada. */
    static File download(Context c, String version) throws IOException {
        File f = new File(c.getCacheDir(), "update.apk");
        FileOutputStream o = new FileOutputStream(f);
        try { o.write(get("Lente.apk", version, 60000000)); } finally { o.close(); }
        PackageInfo p = c.getPackageManager().getPackageArchiveInfo(f.getPath(), 0);
        if (p == null || !c.getPackageName().equals(p.packageName) || !Optics.newer(p.versionName, version(c))) {
            f.delete();
            throw new IOException("o ficheiro ainda não é o da versão nova");
        }
        return f;
    }

    static String version(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return "0"; }
    }

    /** O dono do telemóvel já autorizou esta app a instalar? */
    static boolean allowed(Context c) {
        try { return (Boolean) c.getPackageManager().getClass().getMethod("canRequestPackageInstalls").invoke(c.getPackageManager()); }
        catch (Throwable t) { return false; }
    }

    static void install(Context c, File apk) throws IOException {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        for (PackageInstaller.SessionInfo old : pi.getMySessions()) try { pi.abandonSession(old.getSessionId()); } catch (RuntimeException e) { /* já terminou */ }
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        // Android 12+: sem perguntar, quando o sistema o permite. Senão aparece a janela normal de instalação.
        if (Build.VERSION.SDK_INT >= 31) try {
            PackageInstaller.SessionParams.class.getMethod("setRequireUserAction", int.class).invoke(p, 2);
        } catch (Throwable t) { /* aparece a janela */ }
        int id = pi.createSession(p);
        PackageInstaller.Session s = pi.openSession(id);
        try {
            OutputStream o = s.openWrite("Lente.apk", 0, apk.length());
            FileInputStream i = new FileInputStream(apk);
            byte[] b = new byte[16384];
            int n;
            while ((n = i.read(b)) > 0) o.write(b, 0, n);
            i.close();
            s.fsync(o);
            o.close();
            int mutable = Build.VERSION.SDK_INT >= 31 ? 1 << 25 : 0;   // FLAG_MUTABLE: o sistema junta o resultado
            s.commit(PendingIntent.getBroadcast(c, id, new Intent(c, UpdateReceiver.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | mutable).getIntentSender());
        } finally { s.close(); }
    }
}
