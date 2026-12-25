package dev.dsh.mobile;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts the foreground engine service at boot / after an app update so the local engine is warm when the app opens. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            Intent s = new Intent(context, EngineService.class);
            s.putExtra("autoStart", true);
            if (android.os.Build.VERSION.SDK_INT >= 26) context.startForegroundService(s);
            else context.startService(s);
        } catch (Throwable t) {}
    }
}
