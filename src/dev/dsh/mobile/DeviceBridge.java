package dev.dsh.mobile;

import android.content.Intent;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuRemoteProcess;

/**
 * Local 127.0.0.1 HTTP device bridge for the engine (Shizuku shell + Termux commands + engine control).
 * Authenticated with a random token stored in files/device-bridge.token.
 */
public class DeviceBridge {
    static final String TAG = "DSHMobile";
    public static final int PORT = 38472;
    static final int REQ_SHIZUKU = 4211;

    volatile MainActivity app;
    volatile boolean running = false;
    ServerSocket server;
    final AtomicReference<String> lastPermissionResult = new AtomicReference<String>("none");
    static volatile boolean shizukuListenerAdded = false;

    DeviceBridge(MainActivity app) { this.app = app; }

    String token() {
        try {
            File f = new File(app.getFilesDir(), "device-bridge.token");
            if (f.exists()) {
                String t = MainActivity.readText(f);
                if (t != null && !t.isEmpty()) return t;
            }
            byte[] rnd = new byte[24];
            new SecureRandom().nextBytes(rnd);
            StringBuilder sb = new StringBuilder();
            for (byte b : rnd) sb.append(String.format("%02x", b));
            String t = sb.toString();
            MainActivity.writeText(f, t);
            return t;
        } catch (Throwable t) { return ""; }
    }

    void initShizuku() {
        try {
            if (!shizukuListenerAdded) {
                Shizuku.addRequestPermissionResultListener(new Shizuku.OnRequestPermissionResultListener() {
                    @Override public void onRequestPermissionResult(int requestCode, int grantResult) {
                        if (requestCode == REQ_SHIZUKU) {
                            lastPermissionResult.set(grantResult == PackageManager.PERMISSION_GRANTED ? "granted" : "denied");
                        }
                    }
                });
                shizukuListenerAdded = true;
            }
        } catch (Throwable t) { Log.w(TAG, "shizuku listener: " + t); }
    }

    void start() {
        if (running) return;
        running = true;
        token();
        Thread t = new Thread(new Runnable() { @Override public void run() { serve(); } }, "dsh-device-bridge");
        t.setDaemon(true);
        t.start();
    }

    void serve() {
        try {
            server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress("127.0.0.1", PORT));
            while (running) {
                final Socket s = server.accept();
                Thread h = new Thread(new Runnable() { @Override public void run() { handle(s); } });
                h.setDaemon(true);
                h.start();
            }
        } catch (Throwable t) {
            Log.e(TAG, "device bridge server error", t);
            try { MainActivity.writeText(new File(app.getFilesDir(), "device-bridge-error.txt"), String.valueOf(t) + "\n"); } catch (Throwable t2) {}
        }
    }

    void handle(Socket s) {
        try {
            s.setSoTimeout(20000);
            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            String line = r.readLine();
            if (line == null) return;
            String[] parts = line.split(" ");
            String target = parts.length > 1 ? parts[1] : "/";
            Map<String, String> headers = new HashMap<String, String>();
            String hl;
            while ((hl = r.readLine()) != null && !hl.isEmpty()) {
                int i = hl.indexOf(':');
                if (i > 0) headers.put(hl.substring(0, i).trim().toLowerCase(), hl.substring(i + 1).trim());
            }
            URI uri = new URI("http://127.0.0.1" + target);
            String path = uri.getPath();
            Map<String, String> q = parseQuery(uri.getRawQuery());
            if (!"/health".equals(path)) {
                String tk = q.get("token");
                if (tk == null) tk = headers.get("x-dsh-token");
                if (tk == null || !tk.equals(token())) { respond(s, 403, "{\"error\":\"forbidden\"}"); return; }
            }
            String out;
            if ("/health".equals(path)) {
                out = "{\"ok\":true,\"app\":\"DSH Mobile\",\"pid\":" + android.os.Process.myPid() + "}";
            } else if ("/shizuku".equals(path)) {
                out = shizukuStatusJson();
            } else if ("/shizuku/request".equals(path)) {
                out = requestShizuku();
            } else if ("/shell".equals(path)) {
                out = shellJson(q.get("cmd"), parseInt(q.get("timeout"), 30000));
            } else if ("/termux".equals(path)) {
                out = termuxJson(q.get("cmd"), parseInt(q.get("timeout"), 30000), q.get("cwd"));
            } else if ("/engine/restart".equals(path)) {
                app.restartEngine();
                out = "{\"ok\":true,\"restarting\":true}";
            } else if ("/ui/button".equals(path)) {
                out = uiButtonJson(q);
            } else if ("/a11y/status".equals(path)) {
                out = DshAccessibilityService.statusJson();
            } else if ("/a11y/dump".equals(path)) {
                out = "{\"ui\":" + jsonStr(DshAccessibilityService.dumpUi()) + "}";
            } else if ("/a11y/tap".equals(path)) {
                out = DshAccessibilityService.tapText(q.get("text") == null ? "" : q.get("text"));
            } else if ("/a11y/tapxy".equals(path)) {
                out = DshAccessibilityService.tapXYResult(parseInt(q.get("x"), -1), parseInt(q.get("y"), -1));
            } else if ("/a11y/swipe".equals(path)) {
                out = DshAccessibilityService.swipeResult(parseInt(q.get("x1"), -1), parseInt(q.get("y1"), -1), parseInt(q.get("x2"), -1), parseInt(q.get("y2"), -1), parseInt(q.get("ms"), 300));
            } else if ("/a11y/type".equals(path)) {
                out = DshAccessibilityService.typeText(q.get("text") == null ? "" : q.get("text"));
            } else if ("/a11y/back".equals(path)) {
                out = DshAccessibilityService.globalAction(1);
            } else if ("/a11y/home".equals(path)) {
                out = DshAccessibilityService.globalAction(2);
            } else if ("/a11y/settings".equals(path)) {
                try {
                    Intent i = new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    app.startActivity(i);
                    out = "{\"ok\":true}";
                } catch (Throwable t) { out = "{\"error\":" + jsonStr(String.valueOf(t)) + "}"; }
            } else if ("/a11y/enable".equals(path)) {
                out = autoEnableAccessibility();
            } else if ("/open-folder".equals(path)) {
                out = app.openPathFromBridge(q.get("path"), true);
            } else if ("/open-file".equals(path)) {
                out = app.openPathFromBridge(q.get("path"), false);
            } else if ("/clipboard".equals(path)) {
                out = clipboardJson(q.get("text"));
            } else if ("/log".equals(path)) {
                out = logJson(parseInt(q.get("n"), 60));
            } else {
                out = "{\"error\":\"not_found\"}";
            }
            respond(s, 200, out);
        } catch (Throwable t) {
            try { respond(s, 500, "{\"error\":" + jsonStr(String.valueOf(t)) + "}"); } catch (Throwable t2) {}
        } finally {
            try { s.close(); } catch (Throwable t) {}
        }
    }

    static void respond(Socket s, int code, String body) {
        try {
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            String head = "HTTP/1.1 " + code + (code == 200 ? " OK" : " Error") + "\r\n"
                    + "Content-Type: application/json; charset=utf-8\r\n"
                    + "Content-Length: " + b.length + "\r\n"
                    + "Connection: close\r\n\r\n";
            OutputStream o = s.getOutputStream();
            o.write(head.getBytes(StandardCharsets.UTF_8));
            o.write(b);
            o.flush();
        } catch (Throwable t) {}
    }

    static Map<String, String> parseQuery(String raw) {
        Map<String, String> m = new HashMap<String, String>();
        if (raw == null || raw.isEmpty()) return m;
        for (String kv : raw.split("&")) {
            int i = kv.indexOf('=');
            try {
                if (i < 0) m.put(URLDecoder.decode(kv, "UTF-8"), "");
                else m.put(URLDecoder.decode(kv.substring(0, i), "UTF-8"), URLDecoder.decode(kv.substring(i + 1), "UTF-8"));
            } catch (Throwable t) {}
        }
        return m;
    }

    static int parseInt(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Throwable t) { return def; }
    }

    String clipboardJson(String text) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) app.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
            if (cm == null) return "{\"error\":\"no_clipboard\"}";
            cm.setPrimaryClip(android.content.ClipData.newPlainText("DSH Mobile", text == null ? "" : text));
            return "{\"ok\":true}";
        } catch (Throwable t) {
            return "{\"error\":" + jsonStr(String.valueOf(t)) + "}";
        }
    }

    static String jsonStr(String s) {
        if (s == null) return "null";
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20 || c > 0x7e) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    boolean shizukuPing() {
        try { return Shizuku.pingBinder(); } catch (Throwable t) { return false; }
    }

    boolean shizukuGranted() {
        try { return Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED; }
        catch (Throwable t) { return false; }
    }

    String shizukuStatusJson() {
        boolean ping = shizukuPing();
        boolean granted = false;
        String err = null;
        if (ping) {
            try { granted = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED; }
            catch (Throwable t) { err = String.valueOf(t); }
        }
        return "{\"ping\":" + ping + ",\"granted\":" + granted + ",\"permissionResult\":" + jsonStr(lastPermissionResult.get())
                + (err != null ? ",\"error\":" + jsonStr(err) : "") + "}";
    }

    String a11yStatusJson() {
        return DshAccessibilityService.statusJson();
    }

    String autoEnableAccessibility() {
        try {
            if (DshAccessibilityService.isRunning()) return "{\"ok\":true,\"already\":true}";
            String comp = "dev.dsh.mobile/dev.dsh.mobile.DshAccessibilityService";
            String cmd = "cur=$(settings get secure enabled_accessibility_services); comp=" + comp + "; case \":$cur:\" in *\":$comp:\"*) ;; *) if [ \"$cur\" = \"null\" ] || [ -z \"$cur\" ]; then cur=\"$comp\"; else cur=\"$cur:$comp\"; fi; settings put secure enabled_accessibility_services \"$cur\";; esac; settings put secure accessibility_enabled 1; echo a11y-enabled";
            String adb = runEmbeddedAdb(cmd, 15000);
            if (adb != null && !adb.contains("\"error\"") && adb.contains("\"code\":0")) return "{\"ok\":true,\"via\":\"embedded-adb\"}";
            if (!shizukuGranted()) return "{\"ok\":false,\"error\":\"no_shell_channel\",\"raw\":" + jsonStr(adb) + "}";
            String r = execViaShizuku(new String[]{"/system/bin/sh", "-c", cmd}, 15000);
            return "{\"ok\":true,\"via\":\"shizuku\",\"raw\":" + jsonStr(r) + "}";
        } catch (Throwable t) { return "{\"ok\":false,\"error\":" + jsonStr(String.valueOf(t)) + "}"; }
    }

    /** Run a shell command through the embedded wireless-ADB channel (adb-cli.mjs + node), no Shizuku needed. */
    String runEmbeddedAdb(String cmd, int timeoutMs) {
        return runEmbeddedAdb(app, cmd, timeoutMs);
    }

    static String runEmbeddedAdb(Context ctx, String cmd, int timeoutMs) {
        try {
            File filesDir = ctx.getFilesDir();
            File nodeExe = new File(ctx.getApplicationInfo().nativeLibraryDir, "libnodejs.so");
            File cli = new File(filesDir, "home/adb-lib/adb-cli.mjs");
            if (!nodeExe.exists() || !cli.exists()) return "{\"error\":\"embedded_adb_unavailable\"}";
            String[] c = new String[]{nodeExe.getAbsolutePath(), cli.getAbsolutePath(), cmd};
            ProcessBuilder pb = new ProcessBuilder(c);
            File home = new File(filesDir, "home");
            pb.directory(home);
            Map<String, String> env = pb.environment();
            File extraNativeLibs = NativeLibs.ensureExtraLibs(ctx);
            env.put("LD_LIBRARY_PATH", extraNativeLibs.getAbsolutePath() + ":" + nodeExe.getParent());
            env.put("HOME", home.getAbsolutePath());
            env.put("ADB_TIMEOUT", String.valueOf(Math.max(1500, timeoutMs - 2500)));
            env.put("TMPDIR", new File(filesDir, "cache/tmp").getAbsolutePath());
            Process p = pb.start();
            ByteArrayOutputStream outB = new ByteArrayOutputStream(), errB = new ByteArrayOutputStream();
            Thread tOut = pump(p.getInputStream(), outB);
            Thread tErr = pump(p.getErrorStream(), errB);
            final AtomicReference<Integer> code = new AtomicReference<Integer>();
            Thread waiter = new Thread(new Runnable() { @Override public void run() {
                try { code.set(p.waitFor()); } catch (Throwable t) { code.set(-1); }
            } });
            waiter.start();
            waiter.join(Math.max(1500, timeoutMs));
            boolean timedOut = waiter.isAlive();
            if (timedOut) { try { p.destroy(); } catch (Throwable t) {} }
            try { tOut.join(600); } catch (InterruptedException ie) {}
            try { tErr.join(600); } catch (InterruptedException ie) {}
            int exit = code.get() == null ? (timedOut ? 124 : -1) : code.get();
            String so, se;
            synchronized (outB) { so = outB.toString("UTF-8"); }
            synchronized (errB) { se = errB.toString("UTF-8"); }
            return "{\"code\":" + exit + ",\"timedOut\":" + timedOut + ",\"stdout\":" + jsonStr(so) + ",\"stderr\":" + jsonStr(se) + ",\"via\":\"embedded-adb\"}";
        } catch (Throwable t) {
            return "{\"error\":\"embedded_adb_exception\",\"message\":" + jsonStr(String.valueOf(t)) + "}";
        }
    }

    String requestShizuku() {
        try {
            if (!shizukuPing()) return "{\"error\":\"shizuku_not_running\"}";
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override public void run() {
                    try { Shizuku.requestPermission(REQ_SHIZUKU); }
                    catch (Throwable t) { lastPermissionResult.set("request_failed:" + t); }
                }
            });
            return "{\"requested\":true}";
        } catch (Throwable t) { return "{\"error\":" + jsonStr(String.valueOf(t)) + "}"; }
    }

    String shellJson(String cmd, int timeoutMs) {
        if (cmd == null) return "{\"error\":\"missing cmd\"}";
        String adb = runEmbeddedAdb(cmd, timeoutMs);
        boolean adbTried = adb != null && !adb.contains("embedded_adb_unavailable");
        if (adb != null && !adb.contains("\"error\"") && adb.contains("\"code\":0")) return adb;
        if (!shizukuGranted()) {
            if (adbTried) return adb;
            return "{\"error\":\"no_shell_channel\",\"message\":\"内嵌 ADB 通道不可用（请保持「无线调试」开启），Shizuku 也未授权；可在设置页手动授权 Shizuku\",\"status\":" + shizukuStatusJson() + "}";
        }
        String r = execViaShizuku(new String[]{"/system/bin/sh", "-c", cmd}, timeoutMs);
        return r;
    }

    String execViaShizuku(String[] cmd, int timeoutMs) {
        try {
            Method m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
            m.setAccessible(true);
            final ShizukuRemoteProcess p = (ShizukuRemoteProcess) m.invoke(null, cmd, null, null);
            final ByteArrayOutputStream outB = new ByteArrayOutputStream();
            final ByteArrayOutputStream errB = new ByteArrayOutputStream();
            Thread tOut = pump(p.getInputStream(), outB);
            Thread tErr = pump(p.getErrorStream(), errB);
            final AtomicReference<Integer> code = new AtomicReference<Integer>();
            Thread waiter = new Thread(new Runnable() { @Override public void run() {
                try { code.set(p.waitFor()); } catch (Throwable t) { code.set(-1); }
            } });
            waiter.start();
            waiter.join(Math.max(1000, timeoutMs));
            boolean timedOut = waiter.isAlive();
            if (timedOut) { try { p.destroy(); } catch (Throwable t) {} }
            try { tOut.join(800); } catch (InterruptedException ie) {}
            try { tErr.join(800); } catch (InterruptedException ie) {}
            int exit = code.get() == null ? (timedOut ? 124 : -1) : code.get();
            String so, se;
            synchronized (outB) { so = outB.toString("UTF-8"); }
            synchronized (errB) { se = errB.toString("UTF-8"); }
            return "{\"code\":" + exit + ",\"timedOut\":" + timedOut + ",\"stdout\":" + jsonStr(so) + ",\"stderr\":" + jsonStr(se) + "}";
        } catch (Throwable t) {
            return "{\"error\":" + jsonStr(String.valueOf(t)) + ",\"stdout\":\"\",\"stderr\":\"\"}";
        }
    }

    static Thread pump(final InputStream in, final ByteArrayOutputStream buf) {
        Thread t = new Thread(new Runnable() { @Override public void run() {
            byte[] b = new byte[8192];
            int n;
            try {
                while ((n = in.read(b)) > 0) { synchronized (buf) { buf.write(b, 0, n); } }
            } catch (Throwable x) {} finally { try { in.close(); } catch (Throwable x) {} }
        } });
        t.setDaemon(true);
        t.start();
        return t;
    }

    static String shq(String s) { return "'" + s.replace("'", "'\"'\"'") + "'"; }

    String termuxJson(String cmd, int timeoutMs, String cwd) {
        if (cmd == null) return "{\"error\":\"missing cmd\"}";
        String dir = (cwd == null || cwd.isEmpty()) ? "/data/data/com.termux/files/home" : cwd;
        String inner = "cd " + shq(dir) + " && " + cmd;
        String full = "run-as com.termux /data/data/com.termux/files/usr/bin/bash -lc " + shq(inner);
        return shellJson(full, timeoutMs);
    }

    String logJson(int n) {
        String log = MainActivity.tail(MainActivity.logFile(app), Math.max(1, Math.min(n, 500)));
        return "{\"log\":" + jsonStr(log) + "}";
    }

    /** AI-added quick buttons shown in the web UI (files/ui-buttons.json). op=add|list|clear. */
    String uiButtonJson(Map<String, String> q) {
        try {
            File f = new File(app.getFilesDir(), "ui-buttons.json");
            String op = q.get("op");
            if (op == null || op.isEmpty()) op = "list";
            org.json.JSONArray arr = new org.json.JSONArray();
            String cur = MainActivity.readText(f);
            if (cur != null && cur.trim().startsWith("[")) {
                try { arr = new org.json.JSONArray(cur); } catch (Throwable t) {}
            }
            if ("add".equals(op)) {
                String label = q.get("label");
                String action = q.get("action");
                String type = q.get("type");
                if (type == null || type.isEmpty()) type = "js";
                if (label == null || label.trim().isEmpty()) return "{\"error\":\"missing label\"}";
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("label", label.trim());
                o.put("type", type);
                o.put("action", action == null ? "" : action);
                org.json.JSONArray out = new org.json.JSONArray();
                for (int i = 0; i < arr.length(); i++) {
                    org.json.JSONObject e = arr.optJSONObject(i);
                    if (e != null && label.trim().equals(e.optString("label"))) continue;
                    out.put(e);
                }
                out.put(o);
                arr = out;
                MainActivity.writeText(f, arr.toString());
                app.applyAiButtons();
                return "{\"ok\":true,\"count\":" + arr.length() + "}";
            } else if ("clear".equals(op)) {
                MainActivity.writeText(f, "[]");
                app.applyAiButtons();
                return "{\"ok\":true,\"count\":0}";
            }
            return "{\"buttons\":" + arr.toString() + "}";
        } catch (Throwable t) {
            return "{\"error\":" + jsonStr(String.valueOf(t)) + "}";
        }
    }
}
