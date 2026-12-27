package dev.dsh.mobile;

import android.service.voice.VoiceInteractionService;

/**
 * Minimal default-assistant service. Selected via Settings -> Default apps -> Digital assistant
 * (RoleManager ROLE_ASSISTANT). Pressing the assist gesture starts a VoiceInteractionSession, which
 * opens MainActivity (the full DSH Mobile WebView UI).
 */
public class DshVoiceInteractionService extends VoiceInteractionService {
    @Override
    public void onReady() {
        super.onReady();
    }
}
