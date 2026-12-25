package dev.dsh.mobile

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Starts the foreground engine service at boot / after an app update so the local engine is warm when the app opens. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        try {
            if (context == null) return
            val s = Intent(context, EngineService::class.java)
            s.putExtra("autoStart", true)
            if (android.os.Build.VERSION.SDK_INT >= 26) context.startForegroundService(s) else context.startService(s)
        } catch (t: Throwable) {
        }
    }
}
