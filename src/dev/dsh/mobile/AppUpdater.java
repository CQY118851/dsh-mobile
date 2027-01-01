package dev.dsh.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.json.JSONArray;

/**
 * GitHub Releases based self-updater. The release is expected to expose two assets:
 * update.json (versionCode/versionName/asset/sha256/notes) and DSH-Mobile.apk.
 */
public class AppUpdater {
    private static final String TAG = "DSHMobile";
    private static final String API_LATEST = "https://api.github.com/repos/CQY118851/dsh-mobile/releases/latest";
    private static final String RELEASE_BASE = "https://github.com/CQY118851/dsh-mobile/releases/latest/download/";
    private static final String MANIFEST_URL = RELEASE_BASE + "update.json";
    private static final String PREF_LAST_CHECK = "app_update_last_check";
    private static final long AUTO_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L;
    private static final long MAX_MANIFEST_BYTES = 256L * 1024L;
    private static final long MAX_APK_BYTES = 600L * 1024L * 1024L;
    private static final String CHANNEL_PROGRESS = "dsh_update_progress";
    private static final String CHANNEL_DONE = "dsh_update_done";
    private static final int NOTIFY_PROGRESS = 4101;
    private static final int NOTIFY_DONE = 4102;
    private static final long MIN_SPEED_CHECK_MS = 15000L;
    private static final long MIN_SPEED_BYTES = 300L * 1024L;
    private static final String[] BUILTIN_MIRROR_PREFIXES = new String[]{
            "https://gh-proxy.com/",
            "https://gh-proxy.org/"
    };
    private static final Pattern APK_NAME = Pattern.compile("[A-Za-z0-9._-]+\\.apk");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-fA-F]{64}");
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static volatile boolean checking = false;
    private static volatile boolean downloading = false;
    private static volatile UpdateInfo pendingUpdate = null;
    private static volatile boolean waitingPermission = false;

    private static final class UpdateInfo {
        int versionCode;
        String versionName;
        String asset;
        String assetUrl;
        String sha256;
        String notes;
        final List<String> mirrors = new ArrayList<String>();
    }

    private AppUpdater() {}

    private static int currentVersionCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) return (int) pi.getLongVersionCode();
            return pi.versionCode;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static String currentVersionName(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionName == null ? "" : pi.versionName;
        } catch (Throwable t) {
            return "";
        }
    }

    private static String versionText(Context ctx) {
        return currentVersionName(ctx) + " (" + currentVersionCode(ctx) + ")";
    }

    private static boolean canInstallPackages(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return true;
        try {
            return ctx.getPackageManager().canRequestPackageInstalls();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Called once after the Web UI loads; only checks once per 24 hours. */
    public static void autoCheck(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        try {
            SharedPreferences sp = activity.getSharedPreferences("dsh_mobile", Context.MODE_PRIVATE);
            long last = sp.getLong(PREF_LAST_CHECK, 0L);
            long now = System.currentTimeMillis();
            if (last > 0L && now - last < AUTO_CHECK_INTERVAL_MS) return;
            sp.edit().putLong(PREF_LAST_CHECK, now).apply();
            checkInternal(activity, false);
        } catch (Throwable t) {
            Log.w(TAG, "auto update check: " + t);
        }
    }

    /** Manual check from App settings. */
    public static void check(Activity activity, boolean manual) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (manual) Toast.makeText(activity, "正在检查更新…", Toast.LENGTH_SHORT).show();
        try {
            activity.getSharedPreferences("dsh_mobile", Context.MODE_PRIVATE)
                    .edit().putLong(PREF_LAST_CHECK, System.currentTimeMillis()).apply();
        } catch (Throwable ignored) {}
        checkInternal(activity, manual);
    }

    private static void checkInternal(final Activity activity, final boolean manual) {
        if (checking || downloading) {
            if (manual) Toast.makeText(activity, "正在处理更新，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        checking = true;
        final Context app = activity.getApplicationContext();
        if (!downloading) cancelProgressNotification(app);
        new Thread(new Runnable() {
            @Override public void run() {
                UpdateInfo info = null;
                String error = null;
                try {
                    info = fetchManifest(app);
                } catch (Throwable t) {
                    error = friendlyError(t);
                }
                final UpdateInfo result = info;
                final String err = error;
                final int code = currentVersionCode(app);
                MAIN.post(new Runnable() {
                    @Override public void run() {
                        checking = false;
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        if (err != null) {
                            if (manual) showInfo(activity, "检查更新失败", err);
                            return;
                        }
                        if (result == null || result.versionCode <= code) {
                            if (manual) showInfo(activity, "已是最新版本", "当前版本 " + versionText(activity));
                            return;
                        }
                        showUpdateDialog(activity, result);
                    }
                });
            }
        }, "dsh-update-check").start();
    }

    private static UpdateInfo fetchManifest(Context ctx) throws Exception {
        try {
            return fetchManifestViaApi();
        } catch (Throwable t) {
            // fall back to the web download route below
        }
        try {
            UpdateInfo u = parseManifest(fetchText(MANIFEST_URL, "application/octet-stream"));
            u.assetUrl = RELEASE_BASE + u.asset;
            return u;
        } catch (Exception directError) {
            for (String prefix : BUILTIN_MIRROR_PREFIXES) {
                try {
                    UpdateInfo u = parseManifest(fetchText(prefix + MANIFEST_URL, "application/octet-stream"));
                    u.assetUrl = RELEASE_BASE + u.asset;
                    return u;
                } catch (Exception mirrorError) {
                    directError = mirrorError;
                }
            }
            throw directError;
        }
    }

    /** GitHub web/objects hosts are sometimes unreachable on mobile networks; the API asset route is more reliable. */
    private static UpdateInfo fetchManifestViaApi() throws Exception {
        JSONObject release = new JSONObject(fetchText(API_LATEST, "application/vnd.github+json"));
        JSONArray assets = release.optJSONArray("assets");
        if (assets == null) throw new IOException("Release 缺少资源列表");
        String manifestUrl = null;
        Map<String, String> assetUrls = new HashMap<>();
        for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.optJSONObject(i);
            if (a == null) continue;
            String name = a.optString("name", "");
            String url = a.optString("url", "");
            if (name.equals("update.json")) manifestUrl = url;
            assetUrls.put(name, url);
        }
        if (manifestUrl == null || manifestUrl.isEmpty()) throw new IOException("Release 缺少 update.json");
        UpdateInfo u = parseManifest(fetchText(manifestUrl, "application/octet-stream"));
        String apkUrl = assetUrls.get(u.asset);
        if (apkUrl == null || apkUrl.isEmpty()) throw new IOException("Release 缺少安装包 " + u.asset);
        u.assetUrl = apkUrl;
        return u;
    }

    private static String fetchText(String url, String accept) throws Exception {
        HttpURLConnection c = openFollowing(url, accept);
        try {
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_MANIFEST_BYTES) throw new IOException("更新清单过大");
                out.write(buf, 0, n);
            }
            in.close();
            return new String(out.toByteArray(), StandardCharsets.UTF_8).trim();
        } finally {
            c.disconnect();
        }
    }

    private static UpdateInfo parseManifest(String text) throws Exception {
        JSONObject jo = new JSONObject(text);
        UpdateInfo u = new UpdateInfo();
        u.versionCode = jo.getInt("versionCode");
        u.versionName = jo.optString("versionName", "").trim();
        u.asset = jo.optString("asset", "DSH-Mobile.apk").trim();
        u.sha256 = jo.optString("sha256", "").trim().toLowerCase(Locale.US);
        u.notes = jo.optString("notes", "").trim();
        if (u.versionCode <= 0) throw new IOException("更新清单版本无效");
        if (u.versionName.length() == 0) u.versionName = String.valueOf(u.versionCode);
        if (!APK_NAME.matcher(u.asset).matches()) throw new IOException("更新包名称无效");
        if (!SHA256.matcher(u.sha256).matches()) throw new IOException("更新包校验值无效");
        if (u.notes.length() > 800) u.notes = u.notes.substring(0, 800) + "…";
        JSONArray mirrors = jo.optJSONArray("mirrors");
        if (mirrors != null) {
            for (int i = 0; i < mirrors.length() && u.mirrors.size() < 6; i++) {
                String m = mirrors.optString(i, "").trim();
                if (m.startsWith("https://") && m.length() <= 600 && !u.mirrors.contains(m)) {
                    u.mirrors.add(m);
                }
            }
        }
        return u;
    }

    private static void showUpdateDialog(final Activity activity, final UpdateInfo info) {
        pendingUpdate = info;
        StringBuilder msg = new StringBuilder();
        msg.append("当前版本：").append(versionText(activity)).append("\n");
        msg.append("新版本：").append(info.versionName).append(" (").append(info.versionCode).append(")\n");
        if (info.notes.length() > 0) msg.append("\n").append(info.notes).append("\n");
        msg.append("\n点“立即更新”后会立即转入后台下载，进度显示在安卓通知栏，可继续使用本应用；下载完成后点通知安装，不会清除现有数据。");
        try {
            new AlertDialog.Builder(activity)
                    .setTitle("发现新版本 " + info.versionName)
                    .setMessage(msg.toString())
                    .setPositiveButton("立即更新", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            startUpdateOrPermission(activity);
                        }
                    })
                    .setNegativeButton("稍后", null)
                    .show();
        } catch (Throwable t) {
            Log.w(TAG, "update dialog: " + t);
        }
    }

    private static void showInfo(final Activity activity, String title, String msg) {
        try {
            new AlertDialog.Builder(activity)
                    .setTitle(title)
                    .setMessage(msg)
                    .setPositiveButton("知道了", null)
                    .show();
        } catch (Throwable t) {
            Toast.makeText(activity, title + "：" + msg, Toast.LENGTH_LONG).show();
        }
    }

    private static void showPermissionDialog(final Activity activity) {
        new AlertDialog.Builder(activity)
                .setTitle("需要安装权限")
                .setMessage("为了安装下载的更新包，请允许“DSH Mobile”安装未知应用。打开权限后返回本应用即可继续后台下载。")
                .setPositiveButton("去开启", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            waitingPermission = true;
                            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + activity.getPackageName()));
                            activity.startActivity(i);
                        } catch (Throwable t) {
                            waitingPermission = false;
                            Toast.makeText(activity, "无法打开安装权限设置：" + t, Toast.LENGTH_LONG).show();
                        }
                    }
                })
                .setNegativeButton("取消", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { waitingPermission = false; }
                })
                .show();
    }

    private static void startUpdateOrPermission(final Activity activity) {
        if (!canInstallPackages(activity)) {
            showPermissionDialog(activity);
            return;
        }
        startDownload(activity);
    }

    /** Called from MainActivity.onResume to resume an update after the user granted install permission. */
    public static void onResume(final Activity activity) {
        if (activity == null) return;
        Context app = activity.getApplicationContext();
        if (!downloading) cancelProgressNotification(app);
        if (!waitingPermission) return;
        waitingPermission = false;
        if (canInstallPackages(activity)) {
            File dst = new File(new File(activity.getCacheDir(), "update"), ApkFileProvider.UPDATE_NAME);
            if (dst.exists() && dst.length() > 0) {
                launchInstaller(activity, dst);
            } else if (pendingUpdate != null) {
                startDownload(activity);
            }
        } else {
            Toast.makeText(activity, "尚未授予“安装未知应用”权限；已保留下载进度，授权后会自动继续", Toast.LENGTH_LONG).show();
        }
    }

    private static void startDownload(final Activity activity) {
        final UpdateInfo info = pendingUpdate;
        if (info == null) {
            Toast.makeText(activity, "更新信息已失效，请重新检查更新", Toast.LENGTH_LONG).show();
            return;
        }
        if (downloading) {
            Toast.makeText(activity, "正在后台下载更新，可在通知栏查看进度", Toast.LENGTH_SHORT).show();
            return;
        }
        downloading = true;
        waitingPermission = false;
        final Context app = activity.getApplicationContext();
        final File dir = new File(app.getCacheDir(), "update");
        try { dir.mkdirs(); } catch (Throwable ignored) {}
        final File tmp = new File(dir, "update.apk.tmp");
        final File dst = new File(dir, ApkFileProvider.UPDATE_NAME);
        try { if (tmp.exists()) tmp.delete(); } catch (Throwable ignored) {}
        cancelDoneNotification(app);
        showProgressNotification(app, info, 0, 0, -1);
        Toast.makeText(activity, "已转入后台下载，进度显示在通知栏", Toast.LENGTH_SHORT).show();
        final List<String> sources = buildSources(info);
        if (sources.isEmpty()) {
            downloading = false;
            cancelProgressNotification(app);
            showFailedNotification(app, info, "没有可用的下载地址");
            return;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                String error = null;
                boolean ok = false;
                Exception lastErr = null;
                try {
                    for (int si = 0; si < sources.size() && !ok; si++) {
                        if (Thread.currentThread().isInterrupted()) throw new IOException("下载已取消");
                        HttpURLConnection c = null;
                        try {
                            if (si > 0) showProgressNotification(app, info, 0, 0, -1);
                            c = openFollowing(sources.get(si), "application/octet-stream");
                            long contentLength = -1;
                            try { contentLength = Long.parseLong(c.getHeaderField("Content-Length")); } catch (Throwable ignored) {}
                            if (contentLength > MAX_APK_BYTES) throw new IOException("更新包过大");
                            try { if (tmp.exists()) tmp.delete(); } catch (Throwable ignored) {}
                            MessageDigest md = MessageDigest.getInstance("SHA-256");
                            long total = 0;
                            long started = SystemClock.elapsedRealtime();
                            long lastNotify = 0;
                            int lastPct = -1;
                            try (InputStream in = c.getInputStream(); FileOutputStream fos = new FileOutputStream(tmp)) {
                                byte[] buf = new byte[16384];
                                int n;
                                while ((n = in.read(buf)) > 0) {
                                    total += n;
                                    if (total > MAX_APK_BYTES) throw new IOException("更新包过大");
                                    fos.write(buf, 0, n);
                                    md.update(buf, 0, n);
                                    long now = SystemClock.elapsedRealtime();
                                    if (now - started > MIN_SPEED_CHECK_MS && total < MIN_SPEED_BYTES) {
                                        throw new IOException("下载速度过慢");
                                    }
                                    int p = contentLength > 0 ? (int) Math.min(100, total * 100 / contentLength) : -1;
                                    if ((p != lastPct && p >= 0) || now - lastNotify >= 1000) {
                                        lastPct = p;
                                        lastNotify = now;
                                        showProgressNotification(app, info, p, total, contentLength);
                                    }
                                }
                            }
                            byte[] digest = md.digest();
                            StringBuilder sb = new StringBuilder();
                            for (byte b : digest) sb.append(String.format(Locale.US, "%02x", b));
                            String got = sb.toString();
                            if (!got.equalsIgnoreCase(info.sha256)) throw new IOException("更新包校验失败");
                            if (dst.exists()) dst.delete();
                            if (!tmp.renameTo(dst)) throw new IOException("保存更新包失败");
                            ok = true;
                        } catch (Exception e) {
                            lastErr = e;
                            try { if (tmp.exists()) tmp.delete(); } catch (Throwable ignored) {}
                            Log.w(TAG, "update source " + si + " failed: " + e);
                        } finally {
                            if (c != null) c.disconnect();
                        }
                    }
                    if (!ok) throw (lastErr != null ? lastErr : new IOException("下载失败"));
                    downloading = false;
                    cancelProgressNotification(app);
                    showDoneNotification(app, info);
                } catch (Throwable t) {
                    downloading = false;
                    try { tmp.delete(); } catch (Throwable ignored) {}
                    error = friendlyError(t);
                    cancelProgressNotification(app);
                    showFailedNotification(app, info, error);
                }
            }
        }, "dsh-update-download").start();
    }

    private static List<String> buildSources(UpdateInfo info) {
        List<String> out = new ArrayList<String>();
        for (String m : info.mirrors) {
            if (!out.contains(m)) out.add(m);
        }
        String direct = "https://github.com/CQY118851/dsh-mobile/releases/download/v" + info.versionName + "/" + info.asset;
        for (String prefix : BUILTIN_MIRROR_PREFIXES) {
            String m = prefix + direct;
            if (!out.contains(m)) out.add(m);
        }
        if (info.assetUrl != null && !info.assetUrl.isEmpty() && !out.contains(info.assetUrl)) out.add(info.assetUrl);
        if (!out.contains(direct)) out.add(direct);
        return out;
    }

    /** Called when the user taps the "update downloaded" notification. */
    public static void installFromNotification(final Activity activity) {
        if (activity == null) return;
        final File dst = new File(new File(activity.getCacheDir(), "update"), ApkFileProvider.UPDATE_NAME);
        if (!dst.exists() || dst.length() == 0) {
            showInfo(activity, "更新包不存在", "请重新检查更新并下载更新包。");
            return;
        }
        if (!canInstallPackages(activity)) {
            waitingPermission = true;
            showPermissionDialog(activity);
            return;
        }
        cancelDoneNotification(activity.getApplicationContext());
        launchInstaller(activity, dst);
    }

    private static void ensureUpdateChannels(Context ctx) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (nm.getNotificationChannel(CHANNEL_PROGRESS) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_PROGRESS, "应用更新下载", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("后台下载应用更新包的进度");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        if (nm.getNotificationChannel(CHANNEL_DONE) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_DONE, "应用更新完成", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("更新包下载完成或失败时的提醒");
            nm.createNotificationChannel(ch);
        }
    }

    private static PendingIntent appIntent(Context ctx, int requestCode, boolean install) {
        Intent i = new Intent(ctx, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (install) i.putExtra("dshm_install_update", true);
        return PendingIntent.getActivity(ctx, requestCode, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void showProgressNotification(Context ctx, UpdateInfo info, int pct, long total, long length) {
        try {
            ensureUpdateChannels(ctx);
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            String text;
            if (length > 0 && pct >= 0) {
                text = "已下载 " + pct + "%（" + fmtMB(total) + " / " + fmtMB(length) + "）";
            } else if (total > 0) {
                text = "已下载 " + fmtMB(total) + "，正在切换下载线路";
            } else {
                text = "正在连接下载线路…";
            }
            Notification.Builder b = new Notification.Builder(ctx, CHANNEL_PROGRESS)
                    .setSmallIcon(android.R.drawable.stat_sys_download)
                    .setColor(0xFF4D6BFE)
                    .setContentTitle("正在后台下载更新 " + info.versionName)
                    .setContentText(text)
                    .setProgress(100, pct >= 0 ? pct : 0, pct < 0)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setCategory(Notification.CATEGORY_PROGRESS)
                    .setContentIntent(appIntent(ctx, 11, false));
            nm.notify(NOTIFY_PROGRESS, b.build());
        } catch (Throwable t) {
            Log.w(TAG, "progress notify: " + t);
        }
    }

    private static String fmtMB(long bytes) {
        if (bytes <= 0) return "0 MB";
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private static void showDoneNotification(Context ctx, UpdateInfo info) {
        try {
            ensureUpdateChannels(ctx);
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            Notification.Builder b = new Notification.Builder(ctx, CHANNEL_DONE)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setColor(0xFF4D6BFE)
                    .setContentTitle("更新 " + info.versionName + " 已下载完成")
                    .setContentText("点击安装新版本；安装不会清除现有数据")
                    .setAutoCancel(true)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setCategory(Notification.CATEGORY_STATUS)
                    .setContentIntent(appIntent(ctx, 12, true));
            nm.notify(NOTIFY_DONE, b.build());
        } catch (Throwable t) {
            Log.w(TAG, "done notify: " + t);
        }
    }

    private static void showFailedNotification(Context ctx, UpdateInfo info, String error) {
        try {
            ensureUpdateChannels(ctx);
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            Notification.Builder b = new Notification.Builder(ctx, CHANNEL_DONE)
                    .setSmallIcon(android.R.drawable.stat_notify_error)
                    .setColor(0xFF4D6BFE)
                    .setContentTitle("更新 " + info.versionName + " 下载失败")
                    .setContentText(error + "，点击重新检查更新")
                    .setAutoCancel(true)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setContentIntent(appIntent(ctx, 13, false));
            nm.notify(NOTIFY_DONE, b.build());
        } catch (Throwable t) {
            Log.w(TAG, "fail notify: " + t);
        }
    }

    private static void cancelProgressNotification(Context ctx) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIFY_PROGRESS);
        } catch (Throwable ignored) {}
    }

    private static void cancelDoneNotification(Context ctx) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIFY_DONE);
        } catch (Throwable ignored) {}
    }

    private static void launchInstaller(final Activity activity, File apk) {
        try {
            Uri uri = new Uri.Builder()
                    .scheme("content")
                    .authority(ApkFileProvider.AUTHORITY)
                    .appendPath(ApkFileProvider.UPDATE_NAME)
                    .build();
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, ApkFileProvider.MIME_APK);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            i.setClipData(ClipData.newRawUri("apk", uri));
            activity.startActivity(i);
        } catch (Throwable t) {
            Log.w(TAG, "launch installer: " + t);
            showInfo(activity, "无法启动安装器", "安装包已下载，请稍后重试检查更新。\n" + t);
        }
    }

    private static HttpURLConnection openFollowing(String url, String accept) throws Exception {
        URL current = new URL(url);
        for (int i = 0; i <= 5; i++) {
            HttpURLConnection c = (HttpURLConnection) current.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", "DSH-Mobile-Updater");
            c.setRequestProperty("Cache-Control", "no-cache");
            c.setRequestProperty("Accept", accept == null ? "*/*" : accept);
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null || loc.trim().isEmpty()) throw new IOException("下载地址重定向无效");
                current = new URL(current, loc);
                continue;
            }
            if (code != 200) {
                c.disconnect();
                throw new IOException("HTTP " + code);
            }
            return c;
        }
        throw new IOException("重定向次数过多");
    }

    private static String friendlyError(Throwable t) {
        String s = t == null ? "" : String.valueOf(t.getMessage());
        if (s == null || s.trim().isEmpty()) s = t == null ? "未知错误" : t.getClass().getSimpleName();
        if (s.contains("Unable to resolve host") || s.contains("UnknownHostException")) return "网络不可用或 GitHub 无法连接";
        if (s.contains("timeout") || s.contains("Timeout")) return "连接超时，请检查网络后重试";
        if (s.contains("HTTP 404")) return "GitHub 上还没有发布更新包";
        if (s.contains("HTTP 403")) return "GitHub 访问受限，请稍后重试";
        return s;
    }
}
