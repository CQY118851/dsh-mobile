package dev.dsh.mobile;

import android.content.Context;
import android.provider.Settings;
import android.text.Html;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Repairs the Scene (com.omarea.vtools) ADB mode.
 *
 * The old DSH had two ways to run this repair: an automatic task and a manual
 * localhost page.  This class recreates both for the tablet: a page at the old
 * address (127.0.0.1:45998/repair?t=<token>) and a watcher that runs when
 * wireless debugging is enabled or when the service starts with it already on.
 * The repair command itself is Scene's own up.sh, executed through our local
 * ADB bridge with shell (uid 2000) privileges.
 */
public final class SceneRepair {
    private SceneRepair() {}

    static final int PORT = 45998;
    private static final String SCENE_PKG = "com.omarea.vtools";
    private static final String SCRIPT = "/storage/emulated/0/Android/data/com.omarea.vtools/up.sh";
    private static final String TOKEN_FILE = "scene-repair.token";
    private static final String LOG_FILE = "scene-repair.log";
    private static final String TOKEN_PREFIX = "dsh-repair-";
    private static final String CMD_MANUAL = "if pgrep scene-daemon >/dev/null 2>&1; then echo SCENE_DAEMON_ALREADY_RUNNING; else sh " + SCRIPT + "; fi";
    private static final String CMD_AUTO = "if pgrep scene-daemon >/dev/null 2>&1; then echo SCENE_DAEMON_ALREADY_RUNNING; else sed '/ActivityStartSplash/d' " + SCRIPT + " > /data/local/tmp/dsh-scene-silent.sh && sh /data/local/tmp/dsh-scene-silent.sh; fi";
    private static final AtomicBoolean serverStarted = new AtomicBoolean(false);
    private static final AtomicBoolean running = new AtomicBoolean(false);
    private static volatile ServerSocket serverSocket;

    public static boolean isSceneInstalled(Context ctx) {
        try {
            ctx.getPackageManager().getPackageInfo(SCENE_PKG, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean isWirelessAdbEnabled(Context ctx) {
        try {
            return Settings.Global.getInt(ctx.getContentResolver(), "adb_wifi_enabled", 0) == 1;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void log(Context ctx, String message) {
        try {
            File dir = ctx.getExternalFilesDir(null);
            if (dir == null) dir = ctx.getFilesDir();
            dir.mkdirs();
            File f = new File(dir, LOG_FILE);
            try (FileOutputStream out = new FileOutputStream(f, true)) {
                out.write(("[" + new java.util.Date() + "] " + message + "\n").getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable t) {
            try { Log.w("DSHMobile", "scene repair log: " + t); } catch (Throwable ignored) {}
        }
    }

    private static String readToken(Context ctx) {
        try {
            File f = new File(ctx.getFilesDir(), TOKEN_FILE);
            if (f.isFile()) {
                String t = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim();
                if (!t.isEmpty()) return t;
            }
            byte[] rnd = new byte[12];
            new SecureRandom().nextBytes(rnd);
            StringBuilder sb = new StringBuilder(TOKEN_PREFIX);
            for (byte b : rnd) sb.append(String.format("%02x", b & 0xff));
            String t = sb.toString();
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(t.getBytes(StandardCharsets.UTF_8));
            }
            return t;
        } catch (Throwable t) {
            log(ctx, "token error: " + t);
            return "";
        }
    }

    public static void startIfNeeded(Context ctx) {
        if (!isSceneInstalled(ctx) || serverStarted.get()) return;
        synchronized (SceneRepair.class) {
            if (serverStarted.get()) return;
            try {
                readToken(ctx);
                ServerSocket ss = new ServerSocket();
                ss.setReuseAddress(true);
                ss.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT), 16);
                serverSocket = ss;
                serverStarted.set(true);
                Thread t = new Thread(new Runnable() {
                    @Override public void run() {
                        while (true) {
                            try {
                                final Socket s = ss.accept();
                                Thread h = new Thread(new Runnable() {
                                    @Override public void run() { handle(ctx, s); }
                                }, "dsh-scene-repair-req");
                                h.setDaemon(true);
                                h.start();
                            } catch (Throwable e) {
                                if (ss.isClosed()) break;
                                try { Thread.sleep(100); } catch (Throwable ignored) { break; }
                            }
                        }
                    }
                }, "dsh-scene-repair-server");
                t.setDaemon(true);
                t.start();
                log(ctx, "repair server listening on 127.0.0.1:" + PORT);
            } catch (Throwable t) {
                serverSocket = null;
                log(ctx, "repair server bind failed: " + t);
            }
        }
    }

    public static void maybeAutoRepair(Context ctx, String reason) {
        if (!isSceneInstalled(ctx) || !isWirelessAdbEnabled(ctx)) return;
        final Context app = ctx.getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    // Give the engine startup / new adbd a moment to settle.
                    Thread.sleep(15000);
                    if (!isWirelessAdbEnabled(app)) return;
                    // Do not reserve the repair lock while waiting: a user who opens
                    // the manual repair page during this delay should not be told
                    // "already running" for 15 seconds.
                    if (!running.compareAndSet(false, true)) return;
                    try {
                        String r = DeviceBridge.runEmbeddedAdb(app, CMD_AUTO, 30000);
                        log(app, "auto(" + reason + "): " + brief(r));
                    } finally {
                        running.set(false);
                    }
                } catch (Throwable t) {
                    log(app, "auto error: " + t);
                }
            }
        }, "dsh-scene-auto");
        t.setDaemon(true);
        t.start();
    }

    private static String queryParam(String query, String name) {
        try {
            if (query == null) return null;
            for (String p : query.split("&")) {
                int i = p.indexOf('=');
                String k = i >= 0 ? p.substring(0, i) : p;
                String v = i >= 0 ? p.substring(i + 1) : "";
                if (k.equals(name)) return URLDecoder.decode(v, "UTF-8");
            }
        } catch (Throwable t) {}
        return null;
    }

    private static void handle(Context ctx, Socket s) {
        try {
            s.setSoTimeout(5000);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            String request = in.readLine();
            if (request == null) return;
            String target = request;
            String[] parts = request.split(" ");
            if (parts.length >= 2) target = parts[1];
            String line;
            while ((line = in.readLine()) != null && !line.isEmpty()) { }
            URI uri = URI.create(target);
            String path = uri.getPath();
            if (!"/repair".equals(path) && !"/repair/".equals(path)) {
                respond(s, 404, "text/plain; charset=utf-8", "not found");
                return;
            }
            String token = queryParam(uri.getRawQuery(), "t");
            if (token == null || !token.equals(readToken(ctx))) {
                respond(s, 403, "text/plain; charset=utf-8", "forbidden");
                return;
            }
            if (!running.compareAndSet(false, true)) {
                respond(s, 200, "text/html; charset=utf-8", page(ctx, "Scene 修复任务正在运行，请稍后刷新。", ""));
                return;
            }
            String raw;
            try {
                raw = DeviceBridge.runEmbeddedAdb(ctx, CMD_MANUAL, 30000);
                log(ctx, "manual: " + brief(raw));
            } finally {
                running.set(false);
            }
            respond(s, 200, "text/html; charset=utf-8", page(ctx, resultTitle(raw), raw));
        } catch (Throwable t) {
            try { respond(s, 500, "text/plain; charset=utf-8", "error: " + t); } catch (Throwable ignored) {}
        } finally {
            try { s.close(); } catch (Throwable ignored) {}
        }
    }

    private static String resultTitle(String raw) {
        if (raw != null && raw.contains("SCENE_DAEMON_ALREADY_RUNNING")) return "Scene ADB 模式已经在运行。";
        if (raw != null && (raw.contains("Scene-Daemon OK") || raw.contains("\\\"code\\\":0"))) return "Scene ADB 模式修复已完成。";
        return "Scene ADB 修复执行结果";
    }

    private static String brief(String raw) {
        if (raw == null) return "";
        try {
            JSONObject j = new JSONObject(raw);
            if (j.has("error")) return "error=" + j.optString("error");
            String out = j.optString("stdout", "") + j.optString("stderr", "");
            if (out.length() > 800) out = out.substring(0, 800);
            return "code=" + j.optInt("code", -1) + " " + out.trim();
        } catch (Throwable t) {
            return raw.length() > 800 ? raw.substring(0, 800) : raw;
        }
    }

    private static String page(Context ctx, String title, String raw) {
        String detail = raw == null ? "" : raw;
        try {
            JSONObject j = new JSONObject(raw == null ? "{}" : raw);
            if (j.has("error")) {
                detail = j.optString("error") + " " + j.optString("message", "");
            } else {
                detail = j.optString("stdout", "") + j.optString("stderr", "");
                if (j.has("timedOut") && j.optBoolean("timedOut")) detail += "\n(执行超时)";
            }
        } catch (Throwable t) {}
        String safe = Html.escapeHtml(detail == null ? "" : detail);
        String safeTitle = Html.escapeHtml(title == null ? "" : title);
        return "<!doctype html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<title>Scene ADB 修复</title><style>body{font-family:sans-serif;background:#f6f7f9;color:#1f2328;margin:0;padding:28px}"
                + ".card{max-width:760px;margin:8vh auto;background:#fff;border:1px solid #e8eaed;border-radius:22px;padding:26px}"
                + "h1{font-size:20px;margin:0 0 14px}p{line-height:1.6;color:#555}pre{white-space:pre-wrap;word-break:break-word;background:#f4f6f9;border-radius:14px;padding:16px;font-size:13px}"
                + "a{display:inline-block;margin-top:18px;color:#4d6bfe;text-decoration:none}</style></head><body>"
                + "<div class='card'><h1>" + safeTitle + "</h1>"
                + "<p>此页面通过 DSH Mobile 的内嵌 ADB 执行 Scene 的 ADB 激活脚本。需要平板已打开无线调试。</p>"
                + "<pre>" + safe + "</pre>"
                + "<a href=''>刷新 / 再次修复</a></div></body></html>";
    }

    private static void respond(Socket s, int code, String type, String body) throws Exception {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        String reason = code == 200 ? "OK" : code == 403 ? "Forbidden" : code == 404 ? "Not Found" : "Error";
        String head = "HTTP/1.1 " + code + " " + reason + "\r\n"
                + "Content-Type: " + type + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n"
                + "Content-Length: " + b.length + "\r\n\r\n";
        OutputStream out = s.getOutputStream();
        out.write(head.getBytes(StandardCharsets.UTF_8));
        out.write(b);
        out.flush();
    }
}
