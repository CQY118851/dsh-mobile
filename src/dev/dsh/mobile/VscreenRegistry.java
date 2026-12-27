package dev.dsh.mobile;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;

/** Session-to-background-display registry written by the ADB MCP server. */
public class VscreenRegistry {
    private static File cachedFile;
    private static long cachedMtime = Long.MIN_VALUE;
    private static long cachedLength = -1;
    private static JSONObject cachedRoot;

    static synchronized JSONObject read(Context ctx) {
        try {
            File f = new File(ctx.getFilesDir(), "vscreen-sessions.json");
            if (!f.exists()) {
                cachedFile = f;
                cachedMtime = -1;
                cachedLength = -1;
                cachedRoot = null;
                return null;
            }
            long mtime = f.lastModified();
            long length = f.length();
            if (cachedRoot != null && f.equals(cachedFile) && mtime == cachedMtime && length == cachedLength) {
                return cachedRoot;
            }
            String s = MainActivity.readText(f);
            if (s == null || s.isEmpty()) return null;
            JSONObject parsed = new JSONObject(s);
            cachedFile = f;
            cachedMtime = mtime;
            cachedLength = length;
            cachedRoot = parsed;
            return parsed;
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
