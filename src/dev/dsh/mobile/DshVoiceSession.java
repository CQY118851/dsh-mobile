package dev.dsh.mobile;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.service.voice.VoiceInteractionSession;
import android.util.Log;
import android.view.View;
import android.widget.FrameLayout;

/** Assistant session: immediately opens the DSH Mobile chat UI. */
public class DshVoiceSession extends VoiceInteractionSession {
    static final String TAG = "DSHMobile";
    final Context ctx;

    DshVoiceSession(Context context) {
        super(context);
        this.ctx = context;
    }

    @Override
    public void onCreate() {
        super.onCreate();
    }

    @Override
    public View onCreateContentView() {
        return new FrameLayout(ctx);
    }

    @Override
    public void onShow(Bundle args, int showFlags) {
        super.onShow(args, showFlags);
        Intent i = new Intent(ctx, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        i.putExtra("dsh_assist", true);
        try {
            startVoiceActivity(i);
        } catch (Throwable t) {
            Log.w(TAG, "startVoiceActivity failed: " + t);
            try { ctx.startActivity(i); } catch (Throwable t2) { Log.w(TAG, "assist startActivity failed: " + t2); }
        }
    }
}
