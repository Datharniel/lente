package io.github.datharniel.lente;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/** Resultado da instalação: se o Android quiser confirmação, mostra-a (só com a app à frente). */
public final class UpdateReceiver extends BroadcastReceiver {
    /** Confirmação que o Android pediu com a app fechada; mostra-se quando ela voltar a abrir. */
    static Intent pending;

    @Override public void onReceive(Context c, Intent i) {
        int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        MainActivity a = MainActivity.current;
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (a != null && ask != null) a.startActivity(ask); else pending = ask;
        } else if (st != PackageInstaller.STATUS_SUCCESS && a != null) {
            if (st == PackageInstaller.STATUS_FAILURE_ABORTED) a.updateCancelled();
            else a.updateFailed(i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
        }
    }
}
