package dev.dsh.mobile;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps the app process alive with a low-importance foreground notification, and can start the local
 * engine in the background (keep-alive / boot / system restart) so the app opens straight into chat.
 */
public class EngineService extends Service {
    static final int NOTIF_ID = 1001;
    static final String CHANNEL_ID = "dsh_mobile_engine";
    static final int PORT = 38471;
    static volatile boolean starting = false;

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        createChannel();
        try {
            Notification.Builder b = new Notification.Builder(this, CHANNEL_ID)
                    .setContentTitle("DSH Mobile")
                    .setContentText("DeepSeek Harness 引擎运行中")
                    .setSmallIcon(android.R.drawable.stat_notify_sync)
                    .setOngoing(true);
            startForeground(NOTIF_ID, b.build());
        } catch (Throwable t) {
            // fall through: service still keeps the process alive while activity is not foreground
        }
        boolean auto = intent != null && intent.getBooleanExtra("autoStart", false);
        if (auto) {
            new Thread(new Runnable() { @Override public void run() { try { ensureEngine(); } catch (Throwable t) {} } }, "dsh-service-engine").start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
    }

    void ensureEngine() {
        try {
            if (starting || portOpen(PORT)) return;
            File filesDir = getFilesDir();
            File ext = getExternalFilesDir(null);
            File log = new File(ext == null ? filesDir : ext, "engine.log");
            File urlF = new File(filesDir, "engine-url.txt");
            String saved = readText(urlF);
            if (saved != null && saved.trim().startsWith("http://") && saved.contains(":" + PORT + "/") && portOpen(PORT)) return;
            if (log.exists() && System.currentTimeMillis() - log.lastModified() < 12000) return; // the activity is probably starting it
            File engineDir = new File(filesDir, "engine");
            if (!new File(engineDir, "node_modules/@deepseek-ai/dsh/lib/bin.js").exists()) return;
            starting = true;
            try {
                File realHome = new File(filesDir, "home");
                File homeDir = new File(filesDir, "dsh-home");
                File tmpDir = new File(filesDir, "tmp");
                File binDir = new File(filesDir, "bin");
                realHome.mkdirs(); homeDir.mkdirs(); tmpDir.mkdirs(); binDir.mkdirs();
                String nativeDir = getApplicationInfo().nativeLibraryDir;
                File tmNode = new File(nativeDir, "libnodejs.so");
                String nodeExe = (tmNode.exists() ? tmNode : new File(nativeDir, "libdshnode.so")).getAbsolutePath();
                File workDir = new File(filesDir, "work"); workDir.mkdirs();
                File cacheTmp = new File(filesDir, "cache/tmp"); cacheTmp.mkdirs();
                File cc = new File(filesDir, "cache/node-compile-cache"); cc.mkdirs();
                List<String> cmd = new ArrayList<String>();
                cmd.add(nodeExe);
                cmd.add("--expose-internals");
                cmd.add("--max-old-space-size=768");
                cmd.add("--network-family-autoselection-attempt-timeout=1500");
                cmd.add(new File(engineDir, "node_modules/@deepseek-ai/dsh/lib/bin.js").getAbsolutePath());
                cmd.add("--profile"); cmd.add("web"); cmd.add("--no-open"); cmd.add("--port"); cmd.add(String.valueOf(PORT));
                if (new File(filesDir, ".lan-access").exists()) {
                    String lan = lanIp();
                    if (lan != null) {
                        cmd.add("--host"); cmd.add(lan);
                        cmd.add("--trusted-host"); cmd.add(lan + ":" + PORT);
                    }
                }
                ProcessBuilder pb = new ProcessBuilder(cmd);
                pb.directory(workDir);
                pb.redirectErrorStream(true);
                Map<String, String> env = pb.environment();
                env.put("HOME", realHome.getAbsolutePath());
                env.put("DSH_HOME", homeDir.getAbsolutePath());
                env.put("TMPDIR", cacheTmp.getAbsolutePath());
                env.put("SHELL", "/system/bin/sh");
                env.put("TZ", "Asia/Shanghai");
                env.put("DSH_ANDROID_TZ", "Asia/Shanghai");
                env.put("DSH_NODE_BIN", nodeExe);
                env.put("DSH_NATIVE_DIR", nativeDir);
                env.put("LD_LIBRARY_PATH", nativeDir);
                env.put("PATH", binDir.getAbsolutePath() + ":/system/bin:/system/xbin");
                env.put("DSH_ANDROID_PACKAGE", getPackageName());
                env.put("DSH_ANDROID_LOCALE", java.util.Locale.getDefault().toLanguageTag());
                env.put("DSH_TELEMETRY_DISABLED", "1");
                env.put("NODE_EXTRA_CA_CERTS", new File(filesDir, "certs/android-ca.pem").getAbsolutePath());
                env.put("NODE_COMPILE_CACHE", cc.getAbsolutePath());
                Process p = pb.start();
                appendLine(log, "=== service engine started ===");
                BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
                Pattern pat = Pattern.compile("dsh web: (http://\\S+)");
                String line;
                while ((line = r.readLine()) != null) {
                    appendLine(log, line);
                    Matcher m = pat.matcher(line);
                    if (m.find()) writeText(urlF, m.group(1));
                }
                try { p.waitFor(); } catch (Throwable t) {}
                appendLine(log, "=== service engine exited ===");
            } finally {
                starting = false;
            }
        } catch (Throwable t) {
            starting = false;
        }
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    void createChannel() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "DSH Mobile 引擎", NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
        } catch (Throwable t) {}
    }

    static boolean portOpen(int port) {
        Socket s = new Socket();
        try { s.connect(new InetSocketAddress("127.0.0.1", port), 500); return true; }
        catch (Throwable t) { return false; }
        finally { try { s.close(); } catch (Throwable t) {} }
    }

    static String lanIp() {
        try {
            Enumeration<java.net.NetworkInterface> ifs = java.net.NetworkInterface.getNetworkInterfaces();
            while (ifs != null && ifs.hasMoreElements()) {
                java.net.NetworkInterface ni = ifs.nextElement();
                if (ni == null || !ni.isUp() || ni.isLoopback()) continue;
                Enumeration<java.net.InetAddress> as = ni.getInetAddresses();
                while (as.hasMoreElements()) {
                    java.net.InetAddress a = as.nextElement();
                    if (a instanceof java.net.Inet4Address && a.isSiteLocalAddress() && !a.isLoopbackAddress()) return a.getHostAddress();
                }
            }
        } catch (Throwable t) {}
        return null;
    }

    static String readText(File f) {
        try {
            if (f == null || !f.exists()) return null;
            byte[] b = new byte[(int) f.length()];
            FileInputStream in = new FileInputStream(f);
            int off = 0, n;
            while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
            in.close();
            return new String(b, 0, off, StandardCharsets.UTF_8);
        } catch (Throwable t) { return null; }
    }

    static void writeText(File f, String s) {
        try {
            File parent = f.getParentFile();
            if (parent != null) parent.mkdirs();
            FileOutputStream fos = new FileOutputStream(f);
            fos.write(s.getBytes(StandardCharsets.UTF_8));
            fos.close();
        } catch (Throwable t) {}
    }

    static void appendLine(File f, String line) {
        try {
            File parent = f.getParentFile();
            if (parent != null) parent.mkdirs();
            FileOutputStream fos = new FileOutputStream(f, true);
            fos.write((line + "\n").getBytes(StandardCharsets.UTF_8));
            fos.close();
        } catch (Throwable t) {}
    }
}
