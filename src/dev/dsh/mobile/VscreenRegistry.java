package dev.dsh.mobile;

import android.content.Context;

import org.json.JSONArray;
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

    /**
     * Normalize a session record. Older versions stored one screen object directly under
     * sessions[sessionId]; newer versions store {activeId, screens:[...]}. Legacy entries are
     * exposed with a synthetic id/label without rewriting the file on a read.
     */
    static JSONObject sessionState(Context ctx, String sessionId) {
        if (sessionId == null || sessionId.isEmpty()) return null;
        try {
            JSONObject root = read(ctx);
            if (root == null) return null;
            JSONObject sessions = root.optJSONObject("sessions");
            if (sessions == null) return null;
            JSONObject raw = sessions.optJSONObject(sessionId);
            if (raw == null) return null;
            JSONArray existing = raw.optJSONArray("screens");
            if (existing != null) {
                if (raw.optString("sessionId").isEmpty()) raw.put("sessionId", sessionId);
                if (raw.optString("activeId").isEmpty()) {
                    JSONObject first = existing.optJSONObject(0);
                    if (first != null) raw.put("activeId", first.optString("id"));
                }
                return raw;
            }
            if (!raw.has("displayId")) return null;
            JSONObject screen = new JSONObject(raw.toString());
            if (screen.optString("id").isEmpty()) screen.put("id", "legacy");
            if (screen.optString("label").isEmpty()) screen.put("label", "主屏");
            JSONArray screens = new JSONArray();
            screens.put(screen);
            JSONObject state = new JSONObject();
            state.put("sessionId", sessionId);
            state.put("activeId", screen.optString("id"));
            state.put("screens", screens);
            return state;
        } catch (Throwable t) {
            return null;
        }
    }

    static JSONArray screens(Context ctx, String sessionId) {
        JSONObject state = sessionState(ctx, sessionId);
        return state == null ? null : state.optJSONArray("screens");
    }

    static JSONObject entry(Context ctx, String sessionId) {
        JSONObject state = sessionState(ctx, sessionId);
        if (state == null) return null;
        try {
            JSONArray screens = state.optJSONArray("screens");
            if (screens == null || screens.length() == 0) return null;
            String active = state.optString("activeId");
            for (int i = 0; i < screens.length(); i++) {
                JSONObject e = screens.optJSONObject(i);
                if (e != null && e.optString("id").equals(active)) return e;
            }
            return screens.optJSONObject(0);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Choose the active screen for a session. Selector may be a screen id or a label. */
    static synchronized boolean select(Context ctx, String sessionId, String selector) {
        if (sessionId == null || sessionId.isEmpty() || selector == null || selector.isEmpty()) return false;
        try {
            File f = new File(ctx.getFilesDir(), "vscreen-sessions.json");
            JSONObject root = new JSONObject(MainActivity.readText(f));
            JSONObject sessions = root.optJSONObject("sessions");
            if (sessions == null) return false;
            JSONObject raw = sessions.optJSONObject(sessionId);
            if (raw == null) return false;
            JSONObject state;
            if (raw.optJSONArray("screens") != null) state = raw;
            else {
                state = sessionState(ctx, sessionId);
                if (state == null) return false;
            }
            JSONArray screens = state.optJSONArray("screens");
            if (screens == null) return false;
            String wanted = null;
            for (int i = 0; i < screens.length(); i++) {
                JSONObject e = screens.optJSONObject(i);
                if (e != null && (selector.equals(e.optString("id")) || selector.equals(e.optString("label")))) {
                    wanted = e.optString("id");
                    break;
                }
            }
            if (wanted == null || wanted.isEmpty()) return false;
            state.put("activeId", wanted);
            sessions.put(sessionId, state);
            File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
            MainActivity.writeText(tmp, root.toString(2));
            if (!tmp.renameTo(f)) {
                MainActivity.writeText(f, root.toString(2));
                try { tmp.delete(); } catch (Throwable ignored) {}
            }
            cachedRoot = null;
            cachedMtime = Long.MIN_VALUE;
            cachedLength = -1;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
