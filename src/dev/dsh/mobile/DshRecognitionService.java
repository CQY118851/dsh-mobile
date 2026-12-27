package dev.dsh.mobile;

import android.content.Intent;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

/**
 * Placeholder speech recognition service. The framework requires VoiceInteractionService metadata
 * to name a recognitionService, but DSH Mobile accepts text in the WebView and does not use the
 * platform speech recognizer. Requests fail fast with an error instead of hanging.
 */
public class DshRecognitionService extends RecognitionService {
    @Override
    protected void onStartListening(Intent recognizerIntent, Callback listener) {
        try { listener.error(SpeechRecognizer.ERROR_AUDIO); } catch (Throwable t) {}
    }

    @Override
    protected void onCancel(Callback listener) {
    }

    @Override
    protected void onStopListening(Callback listener) {
    }
}
