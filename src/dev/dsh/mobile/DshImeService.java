package dev.dsh.mobile;

import android.inputmethodservice.InputMethodService;
import android.view.View;

/**
 * Tiny headless input method used while the agent drives apps on the background virtual display.
 * Selecting it as the current IME suppresses the visible keyboard (which would otherwise pop up on
 * the user's main display when a virtual-display field is focused). Text is injected with
 * `input -d <display> text`; no IME UI is needed. The automation must switch back to the user's
 * normal keyboard after background-screen input.
 */
public class DshImeService extends InputMethodService {
    @Override
    public boolean onEvaluateInputViewShown() {
        return false;
    }

    @Override
    public boolean onEvaluateFullscreenMode() {
        return false;
    }

    @Override
    public View onCreateInputView() {
        return null;
    }

    @Override
    public View onCreateCandidatesView() {
        return null;
    }
}
