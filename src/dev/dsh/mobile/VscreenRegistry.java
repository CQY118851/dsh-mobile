package dev.dsh.mobile;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;

/** Session-to-background-display registry written by the ADB MCP server. */
public class VscreenRegistry {
    static JSONObject read(Context ctx) {
        try {
            File f = new File(ctx.getFilesDir(), "vscreen-sessions.json");
            if (!f.exists()) return null;
            String s = MainActivity.readText(f);
            if (s == null || s.isEmpty()) return null;
            return new JSONObject(s);
        } catch (Throwable t) {
            return null;
        }
    }

    static JSONObject entry(Context ctx, String sessionId) {
        if (sessionId == null || sessionId.isEmpty()) return null;
        try {
            JSONObject root = read(ctx);
            if (root == null) return null;
            JSONObject sessions = root.optJSONObject("sessions");
            if (sessions == null) return null;
            return sessions.optJSONObject(sessionId);
        } catch (Throwable t) {
            return null;
        }
    }
}
