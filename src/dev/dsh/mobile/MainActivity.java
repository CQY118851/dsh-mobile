package dev.dsh.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.ContentValues;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.MimeTypeMap;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.HttpURLConnection;
import java.net.Socket;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

public class MainActivity extends Activity {
    static final String TAG = "DSHMobile";
    static final int PORT = 38471;
    static final int REQ_FILE = 1001;
    static final int REQ_CAMERA = 1002;
    static final int REQ_AUDIO_CAPTURE = 1007;
    static MainActivity current = null;
    static final String REPLY_CHANNEL_ID = "dsh_reply_v3";
    static final int REPLY_NOTIFICATION_ID = 7302;
    static final String ACTION_CHANNEL_ID = "dsh_action_v3";
    static final int ACTION_NOTIFICATION_ID = 7303;
    static final int NOTIFY_ID_BASE_REPLY = 200000;
    static final int NOTIFY_ID_BASE_ACTION = 300000;
    static final int REQ_RUNTIME_PERMS = 1005;
    static final ExecutorService mirrorExecutor = Executors.newSingleThreadExecutor();
    static final long MIRROR_MAX_BYTES = 200L * 1024 * 1024;
    static final int MIRROR_MAX_FILES = 1500;
    static final String DESKTOP_USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    volatile boolean resumed = false;
    volatile String pendingActionKey = "";
    volatile String pendingActionTitle = "";
    volatile String pendingActionText = "";
    volatile String pendingActionSession = "";
    volatile String pendingActionAnchorType = "";
    volatile String pendingActionAnchorKey = "";
    volatile String actionNotifiedKey = "";
    volatile String pendingNotifySession = "";
    volatile String pendingNotifyType = "";
    volatile String pendingNotifyKey = "";
    volatile boolean notifyDispatchScheduled = false;
    volatile int notifyDispatchAttempts = 0;
    volatile String accountCodeCache = null;
    volatile long accountCodeFetchedAt = 0;
    volatile boolean accountCodeFetching = false;

    WebView web;
    TextView status;
    View startShell;
    File filesDir;
    File nativeDir;
    Process engine;
    static final String SPLASH_HTML = "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>"
        + "<style>html,body{height:100%;margin:0;background:#f6f7f9;font-family:sans-serif;display:flex;align-items:center;justify-content:center}"
        + ".box{text-align:center}.logo{width:64px;height:64px;border-radius:16px;background:#4d6bfe;color:#fff;font:700 30px sans-serif;display:flex;align-items:center;justify-content:center;margin:0 auto 18px}"
        + ".t{font-size:19px;color:#1f2328;font-weight:600}.s{margin-top:10px;color:#8a8f98;font-size:13px}"
        + ".spin{width:22px;height:22px;border:3px solid #dfe3ea;border-top-color:#4d6bfe;border-radius:50%;margin:22px auto 0;animation:r .9s linear infinite}@keyframes r{to{transform:rotate(360deg)}}</style></head>"
        + "<body><div class='box'><div class='logo'>D</div><div class='t'>DSH Mobile</div><div class='s'>正在启动本地引擎…</div><div class='spin'></div>"
        + "<div class='s' style='margin-top:26px'>首次冷启动约需几秒；关闭电池优化后再次打开可秒开</div></div></body></html>";
    ValueCallback<Uri[]> fileCallback;
    WebChromeClient.FileChooserParams fileChooserParams;
    volatile String pendingPickKind = null;
    static android.content.Context appCtx = null;
    ArrayList<Uri> cameraUris = new ArrayList<Uri>();
    Uri currentCameraUri;
    DeviceBridge deviceBridge;
    static DeviceBridge sharedBridge;
    android.net.ConnectivityManager.NetworkCallback netCb;
    Dialog loginDialog;
    Dialog webDialog;
    WebView webDialogView;
    WebView loginWeb;
    String loginPageUrl;
    String loginQrUrl;
    volatile boolean engineStopping = false;
    /** Bumped on every deliberate engine restart; older engine reader threads must not auto-restart. */
    volatile int engineGeneration = 0;
    volatile boolean balanceFetching = false;
    volatile boolean pendingHomeCheck = false;
    volatile boolean uiReady = false;
    volatile String pendingEngineUrl = null;
    volatile int myDisplayId = 0;
    LinearLayout toolsBar;
    static volatile boolean engineAlive = false;
    int autoRestarts = 0;
    long lastBackPress = 0;
    long lastAuthReload = 0;
    volatile boolean authRetryScheduled = false;
    volatile int authRetryCount = 0;
    View bgPreviewPanel;
    ImageView bgPreviewImage;
    Handler bgPreviewHandler;
    ExecutorService bgPreviewDecode;
    boolean bgPreviewPolling = false;
    volatile boolean bgPreviewDecodeBusy = false;
    volatile long bgPreviewLastMtime = -1L;
    volatile String activeSessionId = "";
    volatile String bgPreviewLoadedSession = "";
    volatile String bgPreviewLoadedLive = "";
    volatile boolean bgPreviewBlocked = false;
    PermissionRequest pendingWebPermission;

    void dlog(String s) {
        try { appendLine(new File(getExternalFilesDir(null), "webview-debug.log"), s); } catch (Throwable t) {}
    }

    boolean isNightMode() {
        try {
            int mode = getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
            return mode == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable t) { return false; }
    }

    int themeColor(int light, int dark) {
        return isNightMode() ? dark : light;
    }

    /** Small draggable DSH-style preview of the agent's background virtual display; tap to take over. */
    void setupBgPreview(FrameLayout root, float dens) {
        try {
            final int panelW = (int) (92 * dens);
            final int panelH = (int) (170 * dens);
            final int imageH = (int) (132 * dens);
            final LinearLayout panel = new LinearLayout(this);
            panel.setOrientation(LinearLayout.VERTICAL);
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setColor(themeColor(0xFFFFFFFF, 0xFF1F2228));
            bg.setCornerRadius(14 * dens);
            bg.setStroke(Math.max(1, (int) dens), themeColor(0xFFE8EAED, 0xFF343840));
            panel.setBackground(bg);
            panel.setElevation(4 * dens);
            panel.setPadding((int) (5 * dens), (int) (5 * dens), (int) (5 * dens), (int) (5 * dens));
            panel.setContentDescription("DSH 后台屏预览，可拖动；点击接管");

            LinearLayout header = new LinearLayout(this);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(android.view.Gravity.CENTER_VERTICAL);
            TextView logo = new TextView(this);
            logo.setText("D");
            logo.setTextColor(0xFFFFFFFF);
            logo.setTextSize(8);
            logo.setGravity(android.view.Gravity.CENTER);
            android.graphics.drawable.GradientDrawable logoBg = new android.graphics.drawable.GradientDrawable();
            logoBg.setColor(0xFF4D6BFE);
            logoBg.setCornerRadius(3 * dens);
            logo.setBackground(logoBg);
            header.addView(logo, new LinearLayout.LayoutParams((int) (14 * dens), (int) (14 * dens)));
            TextView label = new TextView(this);
            label.setText("后台屏");
            label.setTextColor(themeColor(0xFF1F2328, 0xFFE6E8EC));
            label.setTextSize(9);
            label.setTypeface(null, android.graphics.Typeface.BOLD);
            LinearLayout.LayoutParams lllp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lllp.leftMargin = (int) (3 * dens);
            header.addView(label, lllp);
            TextView take = new TextView(this);
            take.setText("接管");
            take.setTextColor(0xFF4D6BFE);
            take.setTextSize(9);
            take.setTypeface(null, android.graphics.Typeface.BOLD);
            header.addView(take);
            panel.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            android.graphics.drawable.GradientDrawable imgBg = new android.graphics.drawable.GradientDrawable();
            imgBg.setColor(themeColor(0xFFF7F8FA, 0xFF111316));
            imgBg.setCornerRadius(9 * dens);
            iv.setBackground(imgBg);
            iv.setClipToOutline(true);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, imageH);
            ilp.topMargin = (int) (3 * dens);
            panel.addView(iv, ilp);
            panel.setVisibility(View.GONE);

            final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(panelW, panelH);
            lp.gravity = android.view.Gravity.TOP | android.view.Gravity.END;
            lp.topMargin = (int) (120 * dens);
            lp.rightMargin = (int) (6 * dens);
            try {
                android.content.SharedPreferences sp = getSharedPreferences("dsh_mobile", MODE_PRIVATE);
                int sr = sp.getInt("bg_right", -1), st = sp.getInt("bg_top", -1);
                if (sr >= 0) lp.rightMargin = sr;
                if (st >= 0) lp.topMargin = st;
            } catch (Throwable t) {}

            final float[] down = new float[2];
            final int[] startMargins = new int[2];
            final boolean[] moved = new boolean[1];
            panel.setOnTouchListener(new View.OnTouchListener() {
                @Override public boolean onTouch(View v, android.view.MotionEvent e) {
                    FrameLayout.LayoutParams plp = (FrameLayout.LayoutParams) v.getLayoutParams();
                    if (plp == null) return false;
                    switch (e.getActionMasked()) {
                        case android.view.MotionEvent.ACTION_DOWN:
                            down[0] = e.getRawX();
                            down[1] = e.getRawY();
                            startMargins[0] = plp.rightMargin;
                            startMargins[1] = plp.topMargin;
                            moved[0] = false;
                            return true;
                        case android.view.MotionEvent.ACTION_MOVE: {
                            float dx = e.getRawX() - down[0], dy = e.getRawY() - down[1];
                            float slop = android.view.ViewConfiguration.get(MainActivity.this).getScaledTouchSlop();
                            if (!moved[0] && (Math.abs(dx) > slop || Math.abs(dy) > slop)) moved[0] = true;
                            if (moved[0]) {
                                int cw = Math.max(0, root.getWidth() - root.getPaddingLeft() - root.getPaddingRight());
                                int ch = Math.max(0, root.getHeight() - root.getPaddingTop() - root.getPaddingBottom());
                                int maxR = Math.max(0, cw - Math.max(v.getWidth(), panelW));
                                int maxT = Math.max(0, ch - Math.max(v.getHeight(), panelH));
                                int nr = startMargins[0] - Math.round(dx);
                                int nt = startMargins[1] + Math.round(dy);
                                plp.rightMargin = Math.max(0, Math.min(maxR, nr));
                                plp.topMargin = Math.max(0, Math.min(maxT, nt));
                                v.setLayoutParams(plp);
                            }
                            return true;
                        }
                        case android.view.MotionEvent.ACTION_UP:
                            if (moved[0]) {
                                try {
                                    getSharedPreferences("dsh_mobile", MODE_PRIVATE).edit()
                                            .putInt("bg_right", plp.rightMargin)
                                            .putInt("bg_top", plp.topMargin).apply();
                                } catch (Throwable t) {}
                            } else {
                                try { startActivity(new Intent(MainActivity.this, VscreenMirrorActivity.class).putExtra("sessionId", activeSessionId)); } catch (Throwable t) { dlog("open mirror: " + t); }
                            }
                            return true;
                        case android.view.MotionEvent.ACTION_CANCEL:
                            return true;
                    }
                    return false;
                }
            });
            root.addView(panel, lp);
            bgPreviewPanel = panel;
            bgPreviewImage = iv;
            bgPreviewHandler = new Handler(Looper.getMainLooper());
            if (bgPreviewDecode == null) {
                bgPreviewDecode = Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory() {
                    @Override public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "dsh-bg-preview-decode");
                        t.setDaemon(true);
                        return t;
                    }
                });
            }
            root.post(new Runnable() {
                @Override public void run() {
                    try {
                        FrameLayout.LayoutParams plp = (FrameLayout.LayoutParams) panel.getLayoutParams();
                        int cw = Math.max(0, root.getWidth() - root.getPaddingLeft() - root.getPaddingRight());
                        int ch = Math.max(0, root.getHeight() - root.getPaddingTop() - root.getPaddingBottom());
                        int maxR = Math.max(0, cw - panelW), maxT = Math.max(0, ch - panelH);
                        plp.rightMargin = Math.max(0, Math.min(maxR, plp.rightMargin));
                        plp.topMargin = Math.max(0, Math.min(maxT, plp.topMargin));
                        panel.setLayoutParams(plp);
                    } catch (Throwable t) {}
                }
            });
        } catch (Throwable t) { dlog("bg preview setup: " + t); }
    }

    void startBgPreviewPolling() {
        try {
            if (bgPreviewHandler == null || bgPreviewPolling) return;
            bgPreviewPolling = true;
            bgPreviewHandler.removeCallbacks(bgPreviewPoll);
            bgPreviewHandler.post(bgPreviewPoll);
        } catch (Throwable t) {}
    }

    void handleWebPermissionRequest(final PermissionRequest request) {
        if (request == null) return;
        try {
            String[] resources = request.getResources();
            final java.util.ArrayList<String> audio = new java.util.ArrayList<>();
            if (resources != null) {
                for (String r : resources) {
                    if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) audio.add(r);
                }
            }
            if (audio.isEmpty()) {
                runOnUiThread(new Runnable() { @Override public void run() { try { request.deny(); } catch (Throwable t) {} } });
                return;
            }
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        try { request.grant(audio.toArray(new String[0])); } catch (Throwable t) {}
                    }
                });
            } else {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        try {
                            if (pendingWebPermission != null) {
                                try { pendingWebPermission.deny(); } catch (Throwable ignored) {}
                            }
                            pendingWebPermission = request;
                            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, REQ_AUDIO_CAPTURE);
                        } catch (Throwable t) {
                            try { request.deny(); } catch (Throwable ignored) {}
                        }
                    }
                });
            }
        } catch (Throwable t) {
            try { request.deny(); } catch (Throwable ignored) {}
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_AUDIO_CAPTURE && pendingWebPermission != null) {
            boolean granted = grantResults != null && grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            final PermissionRequest req = pendingWebPermission;
            pendingWebPermission = null;
            try {
                if (granted) req.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
                else req.deny();
            } catch (Throwable t) {}
        }
    }

    void setBgPreviewBlocked(final boolean blocked) {
        bgPreviewBlocked = blocked;
        if (blocked) {
            bgPreviewLastMtime = -1L;
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    try { if (bgPreviewPanel != null) bgPreviewPanel.setVisibility(View.GONE); } catch (Throwable t) {}
                }
            });
        }
    }

    void stopBgPreviewPolling() {
        bgPreviewPolling = false;
        try { if (bgPreviewHandler != null) bgPreviewHandler.removeCallbacks(bgPreviewPoll); } catch (Throwable t) {}
    }

    final Runnable bgPreviewPoll = new Runnable() {
        @Override public void run() {
            if (!bgPreviewPolling) return;
            try {
                JSONObject entry = VscreenRegistry.entry(MainActivity.this, activeSessionId);
                String live = entry == null ? "" : entry.optString("live", "");
                String sid = activeSessionId == null ? "" : activeSessionId;
                if (!sid.equals(bgPreviewLoadedSession) || !live.equals(bgPreviewLoadedLive)) {
                    bgPreviewLoadedSession = sid;
                    bgPreviewLoadedLive = live;
                    bgPreviewLastMtime = -1L;
                    if (bgPreviewImage != null) bgPreviewImage.setImageDrawable(null);
                    if (bgPreviewPanel != null) bgPreviewPanel.setVisibility(View.GONE);
                }
                File f = live.isEmpty() ? null : new File(live);
                long now = System.currentTimeMillis();
                boolean fresh = f != null && f.exists() && now - f.lastModified() < 6000;
                if (fresh && !bgPreviewBlocked) {
                    final long lm = f.lastModified();
                    if (lm != bgPreviewLastMtime && !bgPreviewDecodeBusy
                            && bgPreviewDecode != null && bgPreviewImage != null) {
                        bgPreviewDecodeBusy = true;
                        final String wantSid = sid;
                        final String wantLive = live;
                        final long wantMtime = lm;
                        final String path = f.getAbsolutePath();
                        try {
                            bgPreviewDecode.execute(new Runnable() {
                                @Override public void run() {
                                    android.graphics.Bitmap bmp = null;
                                    try {
                                        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                                        o.inSampleSize = 2;
                                        bmp = android.graphics.BitmapFactory.decodeFile(path, o);
                                    } catch (Throwable t) {}
                                    final android.graphics.Bitmap done = bmp;
                                    if (bgPreviewHandler != null) {
                                        bgPreviewHandler.post(new Runnable() {
                                            @Override public void run() {
                                                bgPreviewDecodeBusy = false;
                                                boolean stale = !bgPreviewPolling
                                                        || !wantSid.equals(activeSessionId)
                                                        || !wantLive.equals(bgPreviewLoadedLive)
                                                        || bgPreviewBlocked;
                                                if (stale) {
                                                    if (done != null) done.recycle();
                                                    return;
                                                }
                                                if (done != null && bgPreviewImage != null) {
                                                    bgPreviewImage.setImageBitmap(done);
                                                    bgPreviewLastMtime = wantMtime;
                                                    if (bgPreviewPanel != null) bgPreviewPanel.setVisibility(View.VISIBLE);
                                                } else {
                                                    bgPreviewLastMtime = -1L;
                                                }
                                            }
                                        });
                                    }
                                }
                            });
                        } catch (Throwable t) {
                            bgPreviewDecodeBusy = false;
                        }
                    }
                } else {
                    bgPreviewLastMtime = -1L;
                    if (bgPreviewPanel != null && bgPreviewPanel.getVisibility() == View.VISIBLE) bgPreviewPanel.setVisibility(View.GONE);
                }
            } catch (Throwable t) {}
            try { bgPreviewHandler.postDelayed(this, 700); } catch (Throwable t) {}
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        try { AppUpdater.onResume(this); } catch (Throwable t) {}
        cancelReplyNotification();
        cancelActionNotification();
        cancelAllTargetNotifications();
        actionNotifiedKey = pendingActionKey == null ? "" : pendingActionKey;
        dispatchPendingNotificationTarget();
        try { if (getDisplay() != null) myDisplayId = getDisplay().getDisplayId(); } catch (Throwable t) {}
        scheduleLanCheck();
        startBgPreviewPolling();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        try { setIntent(intent); } catch (Throwable t) {}
        handleUpdaterIntent(intent);
        handleNotificationIntent(intent);
    }

    void handleUpdaterIntent(Intent intent) {
        if (intent == null) return;
        try {
            if (!intent.getBooleanExtra("dshm_install_update", false)) return;
            intent.removeExtra("dshm_install_update");
            try { setIntent(new Intent(this, MainActivity.class)); } catch (Throwable ignored) {}
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override public void run() {
                    try { AppUpdater.installFromNotification(MainActivity.this); } catch (Throwable t) { dlog("updater intent: " + t); }
                }
            }, 350);
        } catch (Throwable t) {}
    }

    void handleNotificationIntent(Intent intent) {
        if (intent == null) return;
        try {
            if (!intent.getBooleanExtra("dshm_notify_target", false)) return;
            String sid = intent.getStringExtra("dshm_session_id");
            String type = intent.getStringExtra("dshm_anchor_type");
            String key = intent.getStringExtra("dshm_anchor_key");
            pendingNotifySession = sid == null ? "" : sid;
            pendingNotifyType = type == null ? "" : type;
            pendingNotifyKey = key == null ? "" : key;
            notifyDispatchAttempts = 0;
            try {
                intent.removeExtra("dshm_notify_target");
                intent.removeExtra("dshm_session_id");
                intent.removeExtra("dshm_anchor_type");
                intent.removeExtra("dshm_anchor_key");
            } catch (Throwable ignored) {}
            dlog("notification target " + pendingNotifySession + " " + pendingNotifyType + " " + pendingNotifyKey);
            dispatchPendingNotificationTarget();
        } catch (Throwable t) { dlog("handleNotificationIntent failed: " + t); }
    }

    void dispatchPendingNotificationTarget() {
        try {
            if ((pendingNotifySession == null || pendingNotifySession.isEmpty())
                    && (pendingNotifyKey == null || pendingNotifyKey.isEmpty())) return;
            if (notifyDispatchScheduled) return;
            notifyDispatchScheduled = true;
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override public void run() {
                    notifyDispatchScheduled = false;
                    if ((pendingNotifySession == null || pendingNotifySession.isEmpty())
                            && (pendingNotifyKey == null || pendingNotifyKey.isEmpty())) return;
                    if (web == null) {
                        if (resumed) dispatchPendingNotificationTargetAfter(350);
                        return;
                    }
                    if (notifyDispatchAttempts > 60) return;
                    final String sid = pendingNotifySession == null ? "" : pendingNotifySession;
                    final String type = pendingNotifyType == null ? "" : pendingNotifyType;
                    final String key = pendingNotifyKey == null ? "" : pendingNotifyKey;
                    notifyDispatchAttempts++;
                    try {
                        String js = "(function(){try{if(!window.__dshmJumpToTarget)return '0';window.__dshmJumpToTarget("
                                + JSONObject.quote(sid) + "," + JSONObject.quote(type) + "," + JSONObject.quote(key)
                                + ");return '1';}catch(e){return '0';}})()";
                        web.evaluateJavascript(js, new ValueCallback<String>() {
                            @Override public void onReceiveValue(String v) {
                                if (v != null && v.contains("1")) {
                                    if (sid.equals(pendingNotifySession == null ? "" : pendingNotifySession)
                                            && key.equals(pendingNotifyKey == null ? "" : pendingNotifyKey)) {
                                        pendingNotifySession = "";
                                        pendingNotifyType = "";
                                        pendingNotifyKey = "";
                                        notifyDispatchAttempts = 0;
                                    }
                                } else {
                                    dispatchPendingNotificationTargetAfter(400);
                                }
                            }
                        });
                    } catch (Throwable t) { dispatchPendingNotificationTargetAfter(400); }
                }
            }, 450);
        } catch (Throwable t) {}
    }

    void dispatchPendingNotificationTargetAfter(final long delay) {
        try {
            notifyDispatchScheduled = true;
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override public void run() {
                    notifyDispatchScheduled = false;
                    if (pendingNotifySession != null && !pendingNotifySession.isEmpty()
                            || pendingNotifyKey != null && !pendingNotifyKey.isEmpty()) {
                        if (notifyDispatchAttempts <= 60) dispatchPendingNotificationTarget();
                    }
                }
            }, Math.max(50, delay));
        } catch (Throwable t) { notifyDispatchScheduled = false; }
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        actionNotifiedKey = "";
        notifyPendingActionIfNeeded();
        stopBgPreviewPolling();
        try { if (bgPreviewPanel != null) bgPreviewPanel.setVisibility(View.GONE); } catch (Throwable t) {}
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try { if (getDisplay() != null) myDisplayId = getDisplay().getDisplayId(); } catch (Throwable t) {}
        current = this;
        createReplyNotificationChannel();
        try { appCtx = getApplicationContext(); } catch (Throwable t) {}
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        filesDir = getFilesDir();
        nativeDir = new File(getApplicationInfo().nativeLibraryDir);
        try {
            String sid = readText(new File(filesDir, "active-session.txt"));
            if (sid != null) activeSessionId = sid.trim();
        } catch (Throwable t) {}
        // Start the service and engine before creating the WebView. This overlaps Node/plugin
        // startup with WebView construction and cuts the cold-start critical path.
        try { startForegroundService(new Intent(this, EngineService.class)); } catch (Throwable t) { Log.w(TAG, "start service: " + t); }
        startEngineThread();
        // Keep the local engine's host cookie between launches. Clearing every cookie here minted
        // a new engine device credential and rewrote the credentials file on every app open.
        // The platform login page clears only its own cookies in showLoginPage().

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(themeColor(0xFFFFFFFF, 0xFF151517));
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        if (getResources().getConfiguration().smallestScreenWidthDp >= 600) {
            s.setUserAgentString(DESKTOP_USER_AGENT);
        } else {
            s.setUserAgentString(s.getUserAgentString() + " DSHMobile/1.0");
        }
        web.setBackgroundColor(themeColor(0xFFFFFFFF, 0xFF151517));
        try {
            WebView.setWebContentsDebuggingEnabled((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0);
        } catch (Throwable t) {}
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                injectWindowOpen(view);
                applyAiButtons();
                injectSettingsIntercept(view);
                injectModeLabel(view);
                injectPickImageMenu(view);
                injectRightTools(view);
                injectAutoSidebar(view);
                injectBalanceBadge(view);
                injectSessionReporter(view);
                injectNotifyBridge(view);
                injectQuoteSpacing(view);
                injectMobileUi(view);
                releaseDeferredPlugins(filesDir);
                String h = url == null ? "" : url;
                String lip = lanIp();
                boolean enginePage = h.contains("127.0.0.1:" + PORT) || h.contains("localhost:" + PORT) || (lip != null && h.contains(lip + ":" + PORT));
                if (enginePage) { refreshAccountCodeAsync(); checkAuthErrorAndReload(view); waitWebReadyAndHideShell(view, 0); if (pendingHomeCheck) { pendingHomeCheck = false; ensureHomePage(view); } }
                dispatchPendingNotificationTarget();
            }
            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request, android.webkit.WebResourceResponse errorResponse) {
                try {
                    if (errorResponse == null || errorResponse.getStatusCode() != 401 || request == null) return;
                    Uri u = request.getUrl();
                    String h = u == null ? null : u.getHost();
                    String lip = lanIp();
                    if (h != null && ("127.0.0.1".equals(h) || "localhost".equals(h) || (lip != null && lip.equals(h)))) {
                        handleAuthErrorPage(view);
                    }
                } catch (Throwable t) {}
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                String scheme = u.getScheme();
                String host = u.getHost();
                if ("http".equals(scheme) || "https".equals(scheme)) {
                    if ("127.0.0.1".equals(host) || "localhost".equals(host)) return false;
                    String lip = lanIp();
                    if (lip != null && lip.equals(host)) return false;
                    showWebPage(u.toString());
                    return true;
                }
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); return true; } catch (Throwable t) { return false; }
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                handleWebPermissionRequest(request);
            }
            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                if (pendingWebPermission == request) pendingWebPermission = null;
            }
            @Override
            public boolean onConsoleMessage(android.webkit.ConsoleMessage cm) {
                dlog("console: " + cm.message() + " @" + cm.lineNumber());
                return true;
            }
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                try {
                    WebView inner = new WebView(MainActivity.this);
                    inner.getSettings().setJavaScriptEnabled(true);
                    inner.setWebViewClient(new WebViewClient() {
                        @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                            Uri u = req.getUrl();
                            String sc = u.getScheme();
                            if ("http".equals(sc) || "https".equals(sc)) {
                                showWebPage(u.toString());
                                return true;
                            }
                            try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Throwable t) {}
                            return true;
                        }
                    });
                    if (resultMsg != null && resultMsg.obj instanceof WebView.WebViewTransport) {
                        WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                        transport.setWebView(inner);
                        resultMsg.sendToTarget();
                        return true;
                    }
                } catch (Throwable t) { dlog("onCreateWindow failed: " + t); }
                return false;
            }
            @Override
            public void onCloseWindow(WebView window) {
                if (window == loginWeb) dismissLoginDialog();
            }
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, WebChromeClient.FileChooserParams params) {
                if (fileCallback != null) { try { fileCallback.onReceiveValue(null); } catch (Throwable t) {} }
                fileCallback = callback;
                fileChooserParams = params;
                cameraUris.clear();
                currentCameraUri = null;
                String kind = pendingPickKind;
                pendingPickKind = null;
                boolean image = kind != null && kind.contains("image");
                if (!image && params != null) {
                    try {
                        String[] acc = params.getAcceptTypes();
                        if (acc != null) for (String ac : acc) if (ac != null && ac.contains("image")) image = true;
                    } catch (Throwable t) {}
                }
                if (image) startImagePicker(); else startDocumentPicker();
                return true;
            }
        });

        float dens = getResources().getDisplayMetrics().density;
        int scrW = getResources().getDisplayMetrics().widthPixels;
        status = new TextView(this);
        status.setTextColor(0xFFFFFFFF);
        android.graphics.drawable.GradientDrawable sBg = new android.graphics.drawable.GradientDrawable();
        sBg.setColor(0xCC1F2328);
        sBg.setCornerRadius(18 * dens);
        status.setBackground(sBg);
        status.setTextSize(13);
        status.setPadding((int) (16 * dens), (int) (10 * dens), (int) (16 * dens), (int) (10 * dens));
        status.setMaxWidth((int) (scrW * 0.9f));
        status.setText("正在启动 DeepSeek Harness…");
        status.setVisibility(View.VISIBLE);

        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        startShell = buildStartShell();
        if (startShell != null) root.addView(startShell, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.gravity = android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL;
        slp.topMargin = (int) (24 * dens);
        root.addView(status, slp);
        TextView gearBtn = new TextView(this);
        gearBtn.setText("⚙");
        gearBtn.setTextSize(18);
        gearBtn.setTextColor(0xFFFFFFFF);
        gearBtn.setGravity(android.view.Gravity.CENTER);
        android.graphics.drawable.GradientDrawable gBg = new android.graphics.drawable.GradientDrawable();
        gBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        gBg.setColor(0xAA111111);
        gearBtn.setBackground(gBg);
        int gsz = (int) (42 * dens);
        FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(gsz, gsz);
        glp.gravity = android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL;
        glp.rightMargin = (int) (2 * dens);
        gearBtn.setAlpha(0.75f);
        gearBtn.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { startActivity(new Intent(MainActivity.this, SettingsActivity.class)); } });
        // Settings entry lives in the web sidebar now (injectSidebarSettings); no floating gear.
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets in) {
                if (android.os.Build.VERSION.SDK_INT >= 35) {
                    android.graphics.Insets i = in.getInsets(android.view.WindowInsets.Type.systemBars()
                            | android.view.WindowInsets.Type.displayCutout()
                            | android.view.WindowInsets.Type.ime());
                    v.setPadding(i.left, i.top, i.right, i.bottom);
                }
                return in;
            }
        });
        try {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsetsController c = getWindow().getInsetsController();
                if (c != null) {
                    int light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    c.setSystemBarsAppearance(isNightMode() ? 0 : light, light);
                }
            }
            if (android.os.Build.VERSION.SDK_INT < 35) {
                getWindow().setStatusBarColor(themeColor(0xFFFFFFFF, 0xFF151517));
                getWindow().setNavigationBarColor(themeColor(0xFFFFFFFF, 0xFF151517));
            }
        } catch (Throwable t) {}
        setupBgPreview(root, dens);
        setContentView(root);
        try { web.setBackgroundColor(themeColor(0xFFFFFFFF, 0xFF151517)); } catch (Throwable t) {}

        try { web.addJavascriptInterface(new LoginBridge(), "DSHMobile"); } catch (Throwable t) { dlog("addJavascriptInterface failed: " + t); }

        if (sharedBridge == null) {
            sharedBridge = new DeviceBridge(this);
            sharedBridge.initShizuku();
        } else {
            sharedBridge.app = this;
        }
        deviceBridge = sharedBridge;
        deviceBridge.start();
        try {
            android.net.ConnectivityManager cm2 = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm2 != null) {
                netCb = new android.net.ConnectivityManager.NetworkCallback() {
                    @Override public void onAvailable(android.net.Network network) { scheduleLanCheck(); }
                    @Override public void onLinkPropertiesChanged(android.net.Network network, android.net.LinkProperties lp) { scheduleLanCheck(); }
                };
                cm2.registerDefaultNetworkCallback(netCb);
            }
        } catch (Throwable t) { dlog("net callback failed " + t); }
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                        android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                        new android.window.OnBackInvokedCallback() {
                            @Override public void onBackInvoked() { handleBack(); }
                        });
            }
        } catch (Throwable t) {}
        try {
            final File ob = new File(filesDir, ".onboarded");
            if (!ob.exists()) {
                new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                    @Override public void run() { showOnboarding(); }
                }, 1500);
            }
        } catch (Throwable t) {}
        try {
            new Thread(new Runnable() { @Override public void run() {
                try {
                    // Let Node/plugin startup have the CPU; accessibility setup is not needed for first paint.
                    try { Thread.sleep(2500); } catch (InterruptedException ie) { return; }
                    if (!DshAccessibilityService.isRunning() && deviceBridge != null) {
                        String r = deviceBridge.autoEnableAccessibility();
                        dlog("auto a11y: " + r);
                    }
                } catch (Throwable t) {}
            } }, "dsh-a11y-auto").start();
        } catch (Throwable t) {}
        maybeRequestRuntimePermissions();
        try {
            String ac = getSharedPreferences("dsh_mobile", MODE_PRIVATE).getString("account_code", null);
            if (ac != null && !ac.isEmpty()) accountCodeCache = ac;
        } catch (Throwable t) {}
        synchronized (this) {
            uiReady = true;
            String pu = pendingEngineUrl;
            pendingEngineUrl = null;
            if (pu != null) loadEngineUrl(pu);
        }
        refreshAccountCodeAsync();
        handleUpdaterIntent(getIntent());
        handleNotificationIntent(getIntent());
    }

    /** Local ADB is the primary shell channel; Shizuku is only an optional fallback (other devices may lack it). */
    String shellPreferAdb(String cmd, int timeoutMs) {
        String adb = null;
        try { if (deviceBridge != null) adb = deviceBridge.runEmbeddedAdb(cmd, timeoutMs); } catch (Throwable t) {}
        if (adb != null && !adb.contains("\"error\"") && adb.contains("\"code\":0")) return adb;
        try {
            if (deviceBridge != null && deviceBridge.shizukuGranted()) {
                String s = deviceBridge.execViaShizuku(new String[]{"/system/bin/sh", "-c", cmd}, timeoutMs);
                if (s != null && s.length() > 0) return s;
            }
        } catch (Throwable t) {}
        return adb;
    }

    /** Start shell that mirrors the official welcome page (brand + home/模式 + input box); the "starting" hint sits right under the input box. */
    View buildStartShell() {
        try {
            float d = getResources().getDisplayMetrics().density;
            FrameLayout rootV = new FrameLayout(this);
            rootV.setBackgroundColor(themeColor(0xFFFFFFFF, 0xFF151517));
            rootV.setClickable(true);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            // top bar: ≡ left; ▤ >_ ⋯ ◫ right (same as the official top bar)
            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(android.view.Gravity.CENTER_VERTICAL);
            top.setPadding((int) (16 * d), (int) (14 * d), (int) (12 * d), (int) (6 * d));
            TextView ham = new TextView(this);
            ham.setText("≡");
            ham.setTextColor(themeColor(0xFF2B2F36, 0xFFE6E8EC));
            ham.setTextSize(22);
            ham.setPadding((int) (4 * d), 0, (int) (4 * d), 0);
            top.addView(ham);
            top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            String[] glyphs = new String[]{"▤", ">_", "⋯", "◫"};
            for (int gi = 0; gi < glyphs.length; gi++) {
                TextView g = new TextView(this);
                g.setText(glyphs[gi]);
                g.setTextColor(themeColor(0xFF5B6270, 0xFFA8AEB8));
                g.setTextSize(gi == 1 ? 12 : 16);
                g.setGravity(android.view.Gravity.CENTER);
                int gsz = (int) (34 * d);
                top.addView(g, new LinearLayout.LayoutParams(gsz, gsz));
            }
            col.addView(top);
            col.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
            LinearLayout mid = new LinearLayout(this);
            mid.setOrientation(LinearLayout.VERTICAL);
            mid.setPadding((int) (16 * d), 0, (int) (16 * d), 0);
            // brand row (centered)
            LinearLayout brand = new LinearLayout(this);
            brand.setOrientation(LinearLayout.HORIZONTAL);
            brand.setGravity(android.view.Gravity.CENTER);
            TextView title = new TextView(this);
            title.setText("探索未至之境");
            title.setTextColor(themeColor(0xFF101216, 0xFFF2F3F5));
            title.setTextSize(30);
            title.getPaint().setFakeBoldText(true);
            brand.addView(title);
            TextView badge = new TextView(this);
            badge.setText("预览版");
            badge.setTextColor(themeColor(0xFF4D6BFE, 0xFF8FA3FF));
            badge.setTextSize(11);
            badge.setPadding((int) (7 * d), (int) (2 * d), (int) (7 * d), (int) (2 * d));
            android.graphics.drawable.GradientDrawable bbg = new android.graphics.drawable.GradientDrawable();
            bbg.setCornerRadius(6 * d);
            bbg.setColor(themeColor(0xFFE9EDFF, 0xFF232B4A));
            badge.setBackground(bbg);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.leftMargin = (int) (8 * d);
            brand.addView(badge, blp);
            mid.addView(brand);
            // picker row (left aligned, like the official welcome page)
            LinearLayout pick = new LinearLayout(this);
            pick.setOrientation(LinearLayout.HORIZONTAL);
            pick.setGravity(android.view.Gravity.CENTER_VERTICAL);
            pick.setPadding((int) (2 * d), (int) (12 * d), 0, (int) (8 * d));
            TextView p1 = new TextView(this);
            p1.setText("home  ⌄");
            p1.setTextColor(themeColor(0xFF3A3F46, 0xFFC9CDD4));
            p1.setTextSize(14);
            pick.addView(p1);
            TextView p2 = new TextView(this);
            String startModeLabel = currentModeLabel();
            p2.setText((startModeLabel.isEmpty() ? "标准模式" : startModeLabel) + "  ⌄");
            p2.setTextColor(themeColor(0xFF3A3F46, 0xFFC9CDD4));
            p2.setTextSize(14);
            p2.setPadding((int) (10 * d), (int) (4 * d), (int) (10 * d), (int) (4 * d));
            android.graphics.drawable.GradientDrawable p2bg = new android.graphics.drawable.GradientDrawable();
            p2bg.setCornerRadius(10 * d);
            p2bg.setColor(themeColor(0xFFF4F5F8, 0xFF23262C));
            p2.setBackground(p2bg);
            LinearLayout.LayoutParams p2lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            p2lp.leftMargin = (int) (10 * d);
            pick.addView(p2, p2lp);
            mid.addView(pick);
            // input card
            LinearLayout inBar = new LinearLayout(this);
            inBar.setOrientation(LinearLayout.VERTICAL);
            android.graphics.drawable.GradientDrawable ibg = new android.graphics.drawable.GradientDrawable();
            ibg.setColor(themeColor(0xFFFFFFFF, 0xFF1F2228));
            ibg.setCornerRadius(22 * d);
            ibg.setStroke((int) (1 * d), themeColor(0xFFE5E8EC, 0xFF343840));
            inBar.setBackground(ibg);
            inBar.setPadding((int) (16 * d), (int) (14 * d), (int) (14 * d), (int) (12 * d));
            TextView hint = new TextView(this);
            hint.setText("描述你想要构建的内容，/ 调用指令，@ 文件或对话");
            hint.setTextColor(themeColor(0xFFB0B5BD, 0xFF7D838D));
            hint.setTextSize(15);
            inBar.addView(hint);
            LinearLayout btnRow = new LinearLayout(this);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            btnRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            brlp.topMargin = (int) (18 * d);
            inBar.addView(btnRow, brlp);
            TextView plus = new TextView(this);
            plus.setText("+");
            plus.setTextColor(themeColor(0xFF1F2328, 0xFFE6E8EC));
            plus.setTextSize(18);
            plus.setGravity(android.view.Gravity.CENTER);
            android.graphics.drawable.GradientDrawable pbg = new android.graphics.drawable.GradientDrawable();
            pbg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            pbg.setColor(themeColor(0xFFF0F1F4, 0xFF2A2D34));
            plus.setBackground(pbg);
            int psz = (int) (30 * d);
            btnRow.addView(plus, new LinearLayout.LayoutParams(psz, psz));
            btnRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            TextView send = new TextView(this);
            send.setText("↑");
            send.setTextColor(0xFFFFFFFF);
            send.setTextSize(17);
            send.setGravity(android.view.Gravity.CENTER);
            android.graphics.drawable.GradientDrawable sbg = new android.graphics.drawable.GradientDrawable();
            sbg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            sbg.setColor(0xFFC9D2F7);
            send.setBackground(sbg);
            int ssz = (int) (34 * d);
            btnRow.addView(send, new LinearLayout.LayoutParams(ssz, ssz));
            mid.addView(inBar);
            // starting hint directly under the input box (centered)
            LinearLayout loadRow = new LinearLayout(this);
            loadRow.setOrientation(LinearLayout.HORIZONTAL);
            loadRow.setGravity(android.view.Gravity.CENTER);
            try {
                android.widget.ProgressBar pb = new android.widget.ProgressBar(this);
                pb.setIndeterminate(true);
                pb.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(0xFF8A8F98));
                int pbs = (int) (15 * d);
                loadRow.addView(pb, new LinearLayout.LayoutParams(pbs, pbs));
            } catch (Throwable t) {}
            TextView tip = new TextView(this);
            tip.setText("正在启动本地引擎…");
            tip.setTextColor(0xFF8A8F98);
            tip.setTextSize(12);
            LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tipLp.leftMargin = (int) (6 * d);
            loadRow.addView(tip, tipLp);
            LinearLayout.LayoutParams lrlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lrlp.topMargin = (int) (10 * d);
            mid.addView(loadRow, lrlp);
            col.addView(mid);
            col.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1.35f));
            int sw0 = getResources().getDisplayMetrics().widthPixels;
            int mw0 = (int) (720 * d);
            FrameLayout.LayoutParams clp0 = new FrameLayout.LayoutParams(sw0 > mw0 ? mw0 : ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            clp0.gravity = android.view.Gravity.CENTER_HORIZONTAL;
            rootV.addView(col, clp0);
            return rootV;
        } catch (Throwable t) { return null; }
    }

    /** If the WebView landed on dsh web's "authentication required" page (stale token URL), reload the current engine URL. */
    void checkAuthErrorAndReload(final WebView v) {
        if (v == null) return;
        try {
            v.evaluateJavascript("(function(){try{var t=(document.body&&document.body.innerText)||'';return t.indexOf('dsh web authentication required')>=0?'1':'0';}catch(e){return '0';}})()", new ValueCallback<String>() {
                @Override public void onReceiveValue(String val) {
                    if (val != null && val.contains("1")) {
                        handleAuthErrorPage(v);
                    } else {
                        authRetryCount = 0;
                    }
                }
            });
        } catch (Throwable t) {}
    }

    void handleAuthErrorPage(final WebView v) {
        if (v == null || v != web) return;
        long now = System.currentTimeMillis();
        if (now - lastAuthReload > 2000) {
            lastAuthReload = now;
            String eu = latestEngineUrl();
            if (eu != null) {
                rememberEngineTokenHash(eu.trim());
                dlog("auth error page -> reloading engine token URL");
                try { v.loadUrl(eu.trim()); } catch (Throwable t) {}
            }
        }
        if (!authRetryScheduled && authRetryCount < 30) {
            authRetryScheduled = true;
            authRetryCount++;
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override public void run() {
                    authRetryScheduled = false;
                    if (v == web) checkAuthErrorAndReload(v);
                }
            }, 2000);
        }
    }

    /** Current engine URL: prefer engine.log when it is newer than the saved engine-url.txt. */
    String latestEngineUrl() {
        try {
            File uf = new File(filesDir, "engine-url.txt");
            String fromFile = readText(uf);
            if (fromFile != null) fromFile = fromFile.trim();
            String fromLog = null;
            File lf = logFile(this);
            String lt = tail(lf, 400);
            if (lt != null) {
                Matcher m = Pattern.compile("dsh web: (http://\\S+)").matcher(lt);
                while (m.find()) fromLog = m.group(1);
                if (fromLog != null) fromLog = fromLog.trim();
            }
            boolean logFresh = fromLog != null && (!uf.exists() || lf.lastModified() >= uf.lastModified());
            if (logFresh) return fromLog;
            if (fromFile != null && fromFile.startsWith("http://") && fromFile.contains(":" + PORT + "/")) return fromFile;
            if (fromLog != null && fromLog.startsWith("http://") && fromLog.contains(":" + PORT + "/")) return fromLog;
        } catch (Throwable t) {}
        return null;
    }

    /** Keep the start shell until the official UI is actually rendered (not its "Loading plugins..." page). */
    void waitWebReadyAndHideShell(final WebView v, final int tries) {
        if (v == null || tries > 24) { hideStartShell(); return; }
        try {
            v.evaluateJavascript("(function(){try{var ok=false;if(document.querySelector('textarea,[contenteditable=\"true\"]'))ok=true;var t=(document.body.innerText||'');if(t.indexOf('探索未至之境')>=0||t.indexOf('新建会话')>=0)ok=true;if(t.indexOf('Loading plugins')>=0)ok=false;return ok?'1':'0';}catch(e){return '0';}})()", new ValueCallback<String>() {
                @Override public void onReceiveValue(String val) {
                    if (val != null && val.contains("1")) { hideStartShell(); }
                    else {
                        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() { @Override public void run() { waitWebReadyAndHideShell(v, tries + 1); } }, 500);
                    }
                }
            });
        } catch (Throwable t) { hideStartShell(); }
    }

    /** On app start, if the restored view is not the chat/welcome page, go back to a new-session page. */
    void ensureHomePage(WebView v) {
        if (v == null) return;
        evalHomePage(new Runnable() { @Override public void run() { } },
                new Runnable() { @Override public void run() { try { if (web != null) web.reload(); } catch (Throwable t) {} } });
    }
    void hideStartShell() {
        runOnUiThread(new Runnable() { @Override public void run() {
            if (startShell == null || startShell.getVisibility() != View.VISIBLE) return;
            startShell.animate().alpha(0f).setDuration(250).withEndAction(new Runnable() { @Override public void run() {
                if (startShell != null) startShell.setVisibility(View.GONE);
            } }).start();
        } });
    }

    /** Add a "DSH Mobile 设置" entry inside the official web sidebar (opens the native settings screen). */
    void injectSidebarSettings(WebView v) {
        if (v == null) return;
        String js = "(function(){try{"
            + "function inj(){try{"
            + "var els=document.querySelectorAll('button,[role=button],a,[role=menuitem]');var anchor=null;"
            + "for(var i=0;i<els.length;i++){var t=(els[i].innerText||els[i].textContent||'').trim();if(t==='更多'||t==='自动化任务'||t==='插件'){anchor=els[i];if(t==='更多')break;}}"
            + "if(!anchor)return;var box=anchor.parentElement;"
            + "for(var k=0;k<4&&box&&box.parentElement;k++){var cnt=box.querySelectorAll('button,[role=button],a').length;if(cnt>=2)break;box=box.parentElement;}"
            + "if(!box)return;if(document.getElementById('dsh-mobile-settings-btn'))return;"
            + "var b=document.createElement('button');b.id='dsh-mobile-settings-btn';b.type='button';"
            + "b.innerHTML='<span style=\"font-size:15px;margin-right:8px\">⚙</span>DSH Mobile 设置';"
            + "b.style.cssText='display:flex;align-items:center;width:calc(100% - 24px);margin:8px 12px 0;padding:10px 12px;border-radius:12px;background:#f2f4f7;color:#1f2328;font-size:14px;font-weight:500;text-align:left;border:none;box-sizing:border-box;cursor:pointer;font-family:inherit';"
            + "b.onclick=function(ev){ev.preventDefault();ev.stopPropagation();try{if(window.DSHMobile&&window.DSHMobile.openSettings)window.DSHMobile.openSettings();}catch(e){}};"
            + "try{box.appendChild(b);}catch(e){}"
            + "}catch(e){}}"
            + "if(!window.__dshMobileSidebarHooked){window.__dshMobileSidebarHooked=true;window.__dshMobileSidebarInject=inj;inj();"
            + "try{var mo=new MutationObserver(function(){if(!document.getElementById('dsh-mobile-settings-btn'))inj();});mo.observe(document.body,{childList:true,subtree:true});}catch(e){}}"
            + "else{window.__dshMobileSidebarInject&&window.__dshMobileSidebarInject();}"
            + "}catch(e){}})()";
        v.evaluateJavascript(js, null);
    }

    void injectSettingsIntercept(WebView v) {
        if (v == null) return;
        String js = "(function(){try{"
            + "if(window.__dshSettingsIntercept)return;window.__dshSettingsIntercept=true;"
            + "document.addEventListener('click',function(e){try{"
            + "var t=e.target;if(!t)return;"
            + "var el=t.closest?t.closest('button,[role=button],[role=menuitem],a,li'):null;"
            + "if(!el)return;"
            + "var s=(el.innerText||el.textContent||'').trim();"
            + "var mb=t.closest?t.closest('button[data-dshm-mode-btn]'):null;"
            + "if((mb||/^(标准模式|聊天模式|PTC 模式|极简模式|创造模式)$/.test(s))&&e.isTrusted){e.preventDefault();try{e.stopPropagation();e.stopImmediatePropagation();}catch(_){};try{if(window.DSHMobile&&window.DSHMobile.openModePicker)window.DSHMobile.openModePicker();}catch(_){}}"
            + "}catch(_){}},true);"
            + "}catch(e){}})()";
        v.evaluateJavascript(js, null);
    }

    /** Reflect the current App session mode in the official mode label without breaking the mode picker. */
    void injectModeLabel(WebView v) {
        if (v == null) return;
        String js = "(function(){try{"
                + "if(window.__dshmApplyModeLabel){window.__dshmApplyModeLabel();return;}"
                + "function txt(el){return String((el.innerText||el.textContent||'')).trim();}"
                + "function rep(root,from,to){if(!from)return false;var w=document.createTreeWalker(root,NodeFilter.SHOW_TEXT,null,false);var n;while((n=w.nextNode())){var val=n.nodeValue||'';if(val.trim()===from){n.nodeValue=val.replace(from,to);return true;}}return false;}"
                + "function inMenu(el){try{return !!(el.closest&&el.closest('[role=menu],[role=listbox],[role=dialog],[aria-modal=true]'));}catch(e){return false;}}"
                + "var OFFICIAL=/^(标准模式|聊天模式|PTC 模式|极简模式|创造模式)$/;"
                + "function getLabel(){try{return String(window.DSHMobile&&window.DSHMobile.getModeLabel?window.DSHMobile.getModeLabel():'').trim();}catch(e){return '';}}"
                + "function markBtn(el){try{if(String(el.className||'').indexOf('seatLabel')<0)return;var b=el.closest&&el.closest('button[aria-haspopup=menu]');if(b)b.setAttribute('data-dshm-mode-btn','1');}catch(e){}}"
                + "function removeDisplay(el){try{el.removeAttribute('data-dshm-mode-display');el.removeAttribute('data-dshm-mode-cur');el.removeAttribute('data-dshm-mode-orig');}catch(e){}}"
                + "function apply(){"
                + "var lbl=getLabel();"
                + "var marked=document.querySelectorAll('[data-dshm-mode-display]');"
                + "for(var i=0;i<marked.length;i++){var el=marked[i];if(!el.parentNode)continue;var cur=txt(el);var last=el.getAttribute('data-dshm-mode-cur')||'';"
                + "if(!lbl){if(last&&cur===last){rep(el,last,'标准模式');}removeDisplay(el);continue;}"
                + "if(cur===lbl){el.setAttribute('data-dshm-mode-cur',lbl);markBtn(el);continue;}"
                + "if(cur==='标准模式'||(last&&cur===last)){rep(el,cur,lbl);el.setAttribute('data-dshm-mode-cur',lbl);markBtn(el);continue;}"
                + "if(OFFICIAL.test(cur)){removeDisplay(el);}}"
                + "if(!lbl)return;"
                + "var labels=document.querySelectorAll('button[aria-haspopup=menu] span[class*=_seatLabel],span[class*=_label][title]');"
                + "for(var j=0;j<labels.length;j++){var l=labels[j];if(!l.parentNode||inMenu(l))continue;if(txt(l)!=='标准模式')continue;if(rep(l,'标准模式',lbl)){l.setAttribute('data-dshm-mode-display','1');l.setAttribute('data-dshm-mode-orig','标准模式');l.setAttribute('data-dshm-mode-cur',lbl);markBtn(l);if(window.__dshmModeLast!==lbl){window.__dshmModeLast=lbl;try{console.log('dshm mode label -> '+lbl);}catch(_){}}}}"
                + "}"
                + "window.__dshmApplyModeLabel=apply;"
                + "apply();"
                + "if(!window.__dshmModeLabelTimer)window.__dshmModeLabelTimer=setInterval(apply,1200);"
                + "}catch(e){}})()";
        try { v.evaluateJavascript(js, null); } catch (Throwable t) {}
    }

    /** Add an "图片 image" item right after the official "文件 file" menu item; opens the system image picker. */
    void injectPickImageMenu(WebView v) {
        if (v == null) return;
        String js = "(function(){try{"
            + "if(window.__dshmImgMenu)return;"
            + "window.__dshmImgMenu=setInterval(function(){try{"
            + "if(!document.body)return;"
            + "var items=document.querySelectorAll('[role=menuitem],button,[role=button]');"
            + "var fileItem=null;"
            + "for(var i=0;i<items.length;i++){var e=items[i];var r=e.getBoundingClientRect();if(r.width<=0||r.height<=0)continue;var t=((e.innerText||e.textContent||'')+'').trim();if(t==='文件 file'||(/^文件/.test(t)&&/file/i.test(t))){fileItem=e;break;}}"
            + "if(!fileItem)return;"
            + "var parent=fileItem.parentElement;if(!parent)return;"
            + "if(parent.querySelector('[data-dshm-img]'))return;"
            + "var img=fileItem.cloneNode(true);"
            + "img.setAttribute('data-dshm-img','1');try{img.removeAttribute('data-highlighted');}catch(_){}"
            + "var w=document.createTreeWalker(img,NodeFilter.SHOW_TEXT,null,false),n;"
            + "while((n=w.nextNode())){if(!n.nodeValue)continue;var v=n.nodeValue;if(v.indexOf('文件')>=0)v=v.replace('文件','图片');if(/file/i.test(v))v=v.replace(/file/gi,'image');n.nodeValue=v;}"
            + "try{var al=img.getAttribute('aria-label');if(al&&al.indexOf('文件')>=0)img.setAttribute('aria-label',al.replace('文件','图片'));}catch(_){}"
            + "img.addEventListener('click',function(ev){try{ev.preventDefault();ev.stopImmediatePropagation();ev.stopPropagation();}catch(_){};try{if(window.DSHMobile&&window.DSHMobile.pickImage)window.DSHMobile.pickImage();}catch(_){};setTimeout(function(){try{var inp=document.querySelector('input[type=file]');if(inp)inp.click();}catch(_){}},30);},true);"
            + "parent.insertBefore(img,fileItem.nextSibling);"
            + "}catch(_){}},700);"
            + "}catch(e){}})()";
        v.evaluateJavascript(js, null);
    }

    void scheduleLanCheck() {
        try {
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() { @Override public void run() { checkLanIpAndRestart(); } }, 1500);
        } catch (Throwable t) {}
    }

    /** LAN access binds a concrete WiFi IP: when the IP changes, restart the engine so the URL follows the new IP. */
    void checkLanIpAndRestart() {
        try {
            if (!new File(filesDir, ".lan-access").exists()) return;
            String cur = readText(new File(filesDir, "engine-url.txt"));
            String ip = lanIp();
            if (cur == null || ip == null || ip.isEmpty() || !cur.trim().startsWith("http")) return;
            if (cur.contains("://" + ip + ":")) return;
            dlog("lan ip changed -> restart engine, new ip " + ip);
            restartEngine();
        } catch (Throwable t) {}
    }

    /** On wide screens (landscape / tablet) open the official left sidebar automatically, like the desktop UI. */
    void injectAutoSidebar(WebView v) {
        if (v == null) return;
        String js = "(function(){try{"
            + "if(window.__dshAutoSb)return;window.__dshAutoSb=true;"
            + "function sim(el){try{var o={bubbles:true,cancelable:true,view:window,button:0,buttons:1};try{el.dispatchEvent(new PointerEvent('pointerdown',o));}catch(_){}try{el.dispatchEvent(new MouseEvent('mousedown',o));}catch(_){}try{el.dispatchEvent(new PointerEvent('pointerup',o));}catch(_){}try{el.dispatchEvent(new MouseEvent('mouseup',o));}catch(_){}try{el.dispatchEvent(new MouseEvent('click',o));}catch(_){}return true;}catch(_){return false;}}"
            + "function vis(e){try{return e&&e.getClientRects().length>0;}catch(_){return false;}}"
            + "function run(){try{"
            + "if(window.innerWidth<768)return;"
            + "var cb=document.querySelector('button[aria-label=\"收起侧边栏\"]');if(vis(cb))return;"
            + "var ob=document.querySelector('button[aria-label=\"打开侧边栏\"]');if(vis(ob)){sim(ob);console.log('dsh5:auto sidebar');}"
            + "}catch(_){}}"
            + "var tries=0;var t=setInterval(function(){tries++;run();if(tries>=16)clearInterval(t);},500);"
            + "window.addEventListener('resize',function(){if(window.innerWidth>=768){var k=0;var iv=setInterval(function(){k++;run();if(k>=8)clearInterval(iv);},500);}});"
            + "}catch(e){}})()";
        v.evaluateJavascript(js, null);
    }

    /** Inject 3 compact buttons (files / terminal / more tools) into the official top bar, visible only on welcome/chat pages. */
    void injectRightTools(WebView v) {
        if (v == null) return;
        String js = "(function(){try{"
            + "function mk(kind,label,svg){var b=document.createElement('button');b.type='button';b.setAttribute('data-dsh-rt',kind);b.setAttribute('aria-label',label);b.title=label;b.innerHTML=svg;"
            + "b.style.cssText='width:30px;height:30px;padding:0;margin:0;display:inline-flex;align-items:center;justify-content:center;border:none;background:transparent;border-radius:8px;cursor:pointer;flex:0 0 auto';return b;}"
            + "var SVG_F='<svg width=\"17\" height=\"17\" viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"#4a4f57\" stroke-width=\"1.8\" stroke-linecap=\"round\" stroke-linejoin=\"round\"><path d=\"M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z\"/></svg>';"
            + "var SVG_T='<svg width=\"17\" height=\"17\" viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"#4a4f57\" stroke-width=\"1.8\" stroke-linecap=\"round\" stroke-linejoin=\"round\"><rect x=\"3\" y=\"4\" width=\"18\" height=\"16\" rx=\"2\"/><path d=\"M7 9l3 3-3 3M13 15h5\"/></svg>';"
            + "var SVG_M='<svg width=\"17\" height=\"17\" viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"#4a4f57\" stroke-width=\"1.8\" stroke-linecap=\"round\" stroke-linejoin=\"round\"><rect x=\"4\" y=\"4\" width=\"6\" height=\"6\" rx=\"1\"/><rect x=\"14\" y=\"4\" width=\"6\" height=\"6\" rx=\"1\"/><rect x=\"4\" y=\"14\" width=\"6\" height=\"6\" rx=\"1\"/><path d=\"M17 14v6M14 17h6\"/></svg>';"
            + "function inject(){try{"
            + "var ob=document.querySelector('button[aria-label=\"打开右侧边栏\"]');if(!ob)return;"
            + "if(ob.getClientRects().length===0)return;"
            + "var box=ob.parentElement;if(!box)return;"
            + "if(box.querySelector('[data-dsh-rtwrap]'))return;"
            + "var wrap=document.createElement('span');wrap.setAttribute('data-dsh-rtwrap','1');"
            + "wrap.style.cssText='display:inline-flex;align-items:center;gap:2px;margin-left:2px;flex:0 0 auto';"
            + "wrap.appendChild(mk('files','工作区文件',SVG_F));"
            + "wrap.appendChild(mk('term','新建终端',SVG_T));"
            + "wrap.appendChild(mk('more','更多工具',SVG_M));"
            + "box.insertBefore(wrap,ob);"
            + "console.log('dsh4:tools injected');"
            + "}catch(e){}}"
            + "if(!window.__dshRtClick){window.__dshRtClick=true;document.addEventListener('click',function(e){try{var t=e.target;var b=t&&t.closest?t.closest('button[data-dsh-rt]'):null;if(b){e.preventDefault();try{e.stopPropagation();e.stopImmediatePropagation();}catch(_){}try{if(window.DSHMobile&&window.DSHMobile.tapRightTool)window.DSHMobile.tapRightTool(b.getAttribute('data-dsh-rt'));}catch(_){}}}catch(_){}},true);}"
            + "inject();"
            + "if(!window.__dshRtMO){window.__dshRtMO=true;try{var mo=new MutationObserver(function(){inject();});mo.observe(document.body,{childList:true,subtree:true});}catch(e){}}"
            + "}catch(e){}})()";
        v.evaluateJavascript(js, null);
    }
    /** Run an input command on the virtual display: local ADB first, Shizuku only as fallback. */
    void runInput(String cmd) {
        try {
            if (deviceBridge == null) return;
            shellPreferAdb(cmd, 8000);
            dlog("runInput(adb-first) " + cmd);
        } catch (Throwable t) { dlog("runInput err " + t); }
    }

    /** Open a right-panel tool: JS only navigates to the start list, then a real input tap hits the official entry. */
    void tapTool(final String kind) {
        String key = "files".equals(kind) ? "浏览会话工作区的文件" : ("term".equals(kind) ? "在会话工作区运行命令" : "更多工具");
        tapToolStep(kind, key, 0);
    }

    void tapToolStep(final String kind, final String key, final int tries) {
        if (tries > 12 || web == null) return;
        String js = "(function(){try{var key=\"" + key + "\";"
            + "function vis(e){try{return e.getClientRects().length>0;}catch(_){return false;}}"
            + "function find(t){var els=document.querySelectorAll('button,[role=button],a,[tabindex]');for(var i=0;i<els.length;i++){var e=els[i];if(!vis(e))continue;if(e.getAttribute&&e.getAttribute('data-dsh-rt'))continue;var s=((e.innerText||e.textContent||'')+' '+(e.getAttribute('aria-label')||'')).trim();if(s.indexOf(t)>=0)return e;}return null;}"
            + "function sim(el){try{var o={bubbles:true,cancelable:true,view:window,button:0,buttons:1};try{el.dispatchEvent(new PointerEvent('pointerdown',o));}catch(_){}try{el.dispatchEvent(new MouseEvent('mousedown',o));}catch(_){}try{el.dispatchEvent(new PointerEvent('pointerup',o));}catch(_){}try{el.dispatchEvent(new MouseEvent('mouseup',o));}catch(_){}try{el.dispatchEvent(new MouseEvent('click',o));}catch(_){}return true;}catch(_){return false;}}"
            + "var el=find(key);if(el){try{var r=el.getBoundingClientRect();var dpr=window.devicePixelRatio||1;if(window.innerWidth>=768&&r.width>8&&r.height>8)return 'list:'+Math.round((r.left+r.width/2)*dpr)+','+Math.round((r.top+r.height/2)*dpr);}catch(_){}return 'list';}"
            + "var ct=find('关闭');if(ct){sim(ct);return 'tab';}"
            + "var ob=document.querySelector('button[aria-label=\"打开右侧边栏\"]');if(ob&&vis(ob)){sim(ob);return 'open';}"
            + "return 'wait';}catch(e){return 'err';}})()";
        web.evaluateJavascript(js, new ValueCallback<String>() {
            @Override public void onReceiveValue(final String v) {
                final String st = v == null ? "" : v;
                new Thread(new Runnable() { @Override public void run() {
                    try {
                        if (st.indexOf("list") >= 0) {
                            int disp = myDisplayId;
                            int W = getResources().getDisplayMetrics().widthPixels;
                            int H = getResources().getDisplayMetrics().heightPixels;
                            int tx = W / 2;
                            int ty = "files".equals(kind) ? (int) (H * 0.429) : ("term".equals(kind) ? (int) (H * 0.526) : (int) (H * 0.617));
                            try {
                                int li = st.indexOf("list:");
                                if (li >= 0) {
                                    String xy = st.substring(li + 5);
                                    int comma = xy.indexOf(',');
                                    if (comma > 0) {
                                        int px = Integer.parseInt(xy.substring(0, comma).replaceAll("[^0-9]", ""));
                                        int py = Integer.parseInt(xy.substring(comma + 1).replaceAll("[^0-9].*$", "").replaceAll("[^0-9]", ""));
                                        if (px > 0 && py > 0) { tx = px; ty = py; }
                                    }
                                }
                            } catch (Throwable t3) {}
                            try { Thread.sleep(800); } catch (InterruptedException ie) {}
                            runInput("input -d " + disp + " tap " + tx + " " + ty);
                            dlog("tapTool " + kind + " tapped " + tx + "," + ty);
                            return;
                        }
                        Thread.sleep(st.indexOf("tab") >= 0 ? 800 : (st.indexOf("open") >= 0 ? 900 : 450));
                        runOnUiThread(new Runnable() { @Override public void run() { tapToolStep(kind, key, tries + 1); } });
                    } catch (Throwable t) { dlog("tapTool err " + t); }
                } }).start();
            }
        });
    }

    void reloadWeb() {
        runOnUiThread(new Runnable() { @Override public void run() { try { if (web != null) web.reload(); } catch (Throwable t) {} } });
    }

    void showOnboarding() {
        try {
            new AlertDialog.Builder(this)
                .setTitle("欢迎使用 DSH Mobile")
                .setMessage("建议完成这几项，体验更完整：\n① 允许通知（引擎常驻通知）\n② 关闭电池优化（后台保活、启动更快）\n③ 保持「无线调试」开启（优先使用本地 ADB 操控通道）\n④ 可选：给 Shizuku 授权（仅作本地 ADB 不可用时的兜底）\n⑤ 可选：开启「无障碍屏幕助手」（AI 读屏/点按，设置→手机权限）\n\n以后可打开侧栏，点底部「设置」进入原生设置。")
                .setPositiveButton("去设置", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { startActivity(new Intent(MainActivity.this, SettingsActivity.class)); }
                })
                .setNeutralButton("通知权限", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 1004);
                        } catch (Throwable t) {}
                    }
                })
                .setNegativeButton("跳过", null)
                .setOnDismissListener(new DialogInterface.OnDismissListener() {
                    @Override public void onDismiss(DialogInterface d) { try { writeText(new File(filesDir, ".onboarded"), "1"); } catch (Throwable t) {} }
                })
                .show();
        } catch (Throwable t) {}
    }

    @Override
    protected void onDestroy() {
        if (current == this) current = null;
        try { stopBgPreviewPolling(); } catch (Throwable t) {}
        try { if (bgPreviewDecode != null) bgPreviewDecode.shutdownNow(); } catch (Throwable t) {}
        try {
            if (netCb != null) {
                android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
                if (cm != null) cm.unregisterNetworkCallback(netCb);
                netCb = null;
            }
        } catch (Throwable t) {}
        try { if (loginDialog != null && loginDialog.isShowing()) loginDialog.dismiss(); } catch (Throwable t) {}
        super.onDestroy();
    }

    @Override
    public void onBackPressed() { handleBack(); }

    /** Step-by-step back: native dialog -> web overlays (sidebar/right panel/file panel/official settings dialog) -> web history -> double-back. */
    void handleBack() {
        try {
            if (loginDialog != null && loginDialog.isShowing()) { loginDialog.dismiss(); return; }
        } catch (Throwable t) {}
        try {
            if (webDialog != null && webDialog.isShowing()) {
                if (webDialogView != null && webDialogView.canGoBack()) { webDialogView.goBack(); return; }
                webDialog.dismiss();
                return;
            }
        } catch (Throwable t) {}
        try {
            if (web != null) {
                String js = "(function(){try{"
                        + "function vis(e){try{var r=e.getBoundingClientRect();return e.getClientRects().length>0&&r.width>0&&r.height>0&&r.right>0&&r.left<window.innerWidth&&r.bottom>0&&r.top<window.innerHeight;}catch(_){return false;}}"
                        + "function tapEl(el){try{var o={bubbles:true,cancelable:true,view:window,button:0,buttons:1};"
                        + "try{el.dispatchEvent(new PointerEvent('pointerdown',o));}catch(_){}try{el.dispatchEvent(new MouseEvent('mousedown',o));}catch(_){}"
                        + "try{el.dispatchEvent(new PointerEvent('pointerup',o));}catch(_){}try{el.dispatchEvent(new MouseEvent('mouseup',o));}catch(_){}"
                        + "try{el.dispatchEvent(new MouseEvent('click',o));}catch(_){}return true;}catch(_){return false;}}"
                        + "if(window.__dshmSettingsBack&&window.__dshmSettingsBack())return '1';"
                        + "var cs0=document.querySelectorAll('button,[role=button],a,[tabindex]');for(var i0=0;i0<cs0.length;i0++){var ce0=cs0[i0];if(!vis(ce0))continue;var ct0=((ce0.innerText||ce0.textContent||'')+' '+(ce0.getAttribute('aria-label')||'')).trim();if(ct0==='关闭'){var r0=ce0.getBoundingClientRect();return 'tap:'+Math.round((r0.left+r0.width/2)*window.devicePixelRatio)+','+Math.round((r0.top+r0.height/2)*window.devicePixelRatio);}}"
                        + "var b=document.querySelector('button[aria-label=\"收起侧边栏\"],button[aria-label=\"关闭侧边栏\"]');if(b&&vis(b)){b.click();return '1';}"
                        + "var rb=document.querySelector('button[aria-label=\"收起右侧边栏\"]');if(rb&&vis(rb)){rb.click();return '1';}"
                        + "var cs=document.querySelectorAll('button,[role=button],a,[tabindex]');"
                        + "var exactClose=null;var looseClose=null;"
                        + "for(var i=0;i<cs.length;i++){var ce=cs[i];if(!vis(ce))continue;var ct=((ce.innerText||ce.textContent||'')+' '+(ce.getAttribute('aria-label')||'')).trim();"
                        + "if(ct==='关闭'&&!exactClose)exactClose=ce;else if(ct.length<=12&&ct.indexOf('关闭')>=0&&!looseClose)looseClose=ce;}"
                        + "if(exactClose){var r=exactClose.getBoundingClientRect();return 'tap:'+Math.round((r.left+r.width/2)*window.devicePixelRatio)+','+Math.round((r.top+r.height/2)*window.devicePixelRatio);}"
                        + "var dl=document.querySelector('[role=dialog],[role=menu]');"
                        + "if(dl&&vis(dl)){try{document.dispatchEvent(new KeyboardEvent('keydown',{key:'Escape',bubbles:true}));}catch(_){}return '0';}"
                        + "if(looseClose){var r2=looseClose.getBoundingClientRect();return 'tap:'+Math.round((r2.left+r2.width/2)*window.devicePixelRatio)+','+Math.round((r2.top+r2.height/2)*window.devicePixelRatio);}"
                        + "return '0';}catch(e){return '0';}})()";
                web.evaluateJavascript(js, new ValueCallback<String>() {
                    @Override public void onReceiveValue(String v) {
                        String s = v == null ? "" : v;
                        int ti = s.indexOf("tap:");
                        if (ti >= 0) {
                            try {
                                String rest = s.substring(ti + 4).replace("\"", "").replace("\\", "");
                                int comma = rest.indexOf(',');
                                if (comma > 0) {
                                    final int x = Integer.parseInt(rest.substring(0, comma).trim());
                                    String yPart = rest.substring(comma + 1).trim();
                                    int end = yPart.indexOf(',');
                                    if (end > 0) yPart = yPart.substring(0, end);
                                    final int y = Integer.parseInt(yPart);
                                    int[] wloc = new int[2];
                                    try { if (web != null) web.getLocationOnScreen(wloc); } catch (Throwable t) {}
                                    final int tx = x + wloc[0];
                                    final int ty = y + wloc[1];
                                    new Thread(new Runnable() { @Override public void run() {
                                        try {
                                            int disp = 0;
                                            disp = myDisplayId;
                                            Thread.sleep(320);
                                            String cmdTap = "input -d " + disp + " tap " + tx + " " + ty;
                                            shellPreferAdb(cmdTap, 8000);
                                            dlog("handleBack tap(adb-first) " + tx + "," + ty + " disp=" + disp + " myDisp=" + myDisplayId);
                                            Thread.sleep(1200);
                                            runOnUiThread(new Runnable() { @Override public void run() {
                                                evalHomePage(new Runnable() { @Override public void run() { } }, new Runnable() { @Override public void run() {
                                                    try { if (web != null) { web.reload(); dlog("handleBack reload fallback"); } } catch (Throwable t) {}
                                                } });
                                            } });
                                        } catch (Throwable t) {}
                                    } }).start();
                                    return;
                                }
                            } catch (Throwable t) {}
                        }
                        boolean closed = s.indexOf("1") >= 0;
                        if (!closed) {
                            boolean did = false;
                            try {
                                if (DshAccessibilityService.isRunning()) {
                                    String r = DshAccessibilityService.tapText("关闭");
                                    did = r != null && r.contains("\"ok\":true");
                                    dlog("handleBack a11y close " + r);
                                }
                            } catch (Throwable t) {}
                            if (did) return;
                            proceedBack();
                        }
                    }
                });
                return;
            }
        } catch (Throwable t) {}
        proceedBack();
    }
    void evalHomePage(final Runnable ifHome, final Runnable ifNotHome) {
        try {
            if (web == null) { ifHome.run(); return; }
            String js = "(function(){try{var vis=function(e){try{var r=e.getBoundingClientRect();return e.getClientRects().length>0&&r.width>0&&r.height>0&&r.right>0&&r.left<window.innerWidth&&r.bottom>0&&r.top<window.innerHeight;}catch(_){return false;}};var cs=document.querySelectorAll('button,[role=button],a,[tabindex]');for(var i=0;i<cs.length;i++){var e=cs[i];if(!vis(e))continue;var t=((e.innerText||e.textContent||'')+' '+(e.getAttribute('aria-label')||'')).trim();if(t==='关闭')return 'other';}var dd=document.querySelectorAll('[data-state=\"open\"],[role=\"dialog\"],[role=\"menu\"]');var anyOpen=false;for(var k=0;k<dd.length;k++){if(vis(dd[k])){anyOpen=true;break;}}if(anyOpen)return 'other';var hc=!!document.querySelector('[contenteditable=\"true\"],textarea');return hc?'home':'other';}catch(e){return 'home';}})()";
            web.evaluateJavascript(js, new ValueCallback<String>() {
                @Override public void onReceiveValue(String v) {
                    boolean home = v != null && v.indexOf("home") >= 0;
                    if (home) ifHome.run(); else ifNotHome.run();
                }
            });
        } catch (Throwable t) { ifHome.run(); }
    }
    /** Navigate back to the welcome/new-session page with real input taps (open sidebar -> new session -> collapse sidebar). */
    /** Go back to a new-session home page: DOM clicks first (works in any orientation), legacy proportional taps as fallback. */
    void tapHome() {
        try {
            if (web == null) return;
            String js = "(function(){try{"
                + "function vis(e){try{return e.getClientRects().length>0;}catch(_){return false;}}"
                + "function sim(el){try{var o={bubbles:true,cancelable:true,view:window,button:0,buttons:1};try{el.dispatchEvent(new PointerEvent('pointerdown',o));}catch(_){}try{el.dispatchEvent(new MouseEvent('mousedown',o));}catch(_){}try{el.dispatchEvent(new PointerEvent('pointerup',o));}catch(_){}try{el.dispatchEvent(new MouseEvent('mouseup',o));}catch(_){}try{el.dispatchEvent(new MouseEvent('click',o));}catch(_){}return true;}catch(_){return false;}}"
                + "function find(labels){var els=document.querySelectorAll('button,[role=button],a,[tabindex]');for(var i=0;i<els.length;i++){var e=els[i];if(!vis(e))continue;var s=((e.innerText||e.textContent||'')+' '+(e.getAttribute('aria-label')||'')).trim();for(var k=0;k<labels.length;k++){if(s.indexOf(labels[k])>=0)return e;}}return null;}"
                + "var sb=find(['收起侧边栏','关闭侧边栏']);if(!sb){var ob=find(['打开侧边栏']);if(ob)sim(ob);}"
                + "setTimeout(function(){var nb=find(['新建会话']);if(nb)sim(nb);},900);"
                + "setTimeout(function(){var cb=find(['收起侧边栏','关闭侧边栏']);if(cb)sim(cb);},2000);"
                + "return '1';}catch(e){return '0';}})()";
            runOnUiThread(new Runnable() { @Override public void run() { try { web.evaluateJavascript(js, null); dlog("tapHome js"); } catch (Throwable t) {} } });
        } catch (Throwable t) { dlog("tapHome js err " + t); }
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() {
                try { evalHomePage(new Runnable() { @Override public void run() { } }, new Runnable() { @Override public void run() { tapHomeLegacy(); } }); } catch (Throwable t) {}
            }
        }, 2800);
    }

    void tapHomeLegacy() {
        new Thread(new Runnable() { @Override public void run() {
            try {
                if (deviceBridge == null) return;
                int disp = myDisplayId;
                int W = getResources().getDisplayMetrics().widthPixels;
                int H = getResources().getDisplayMetrics().heightPixels;
                String tap = "input -d " + disp + " tap ";
                boolean sidebarOpen = false;
                try { sidebarOpen = DshAccessibilityService.hasText("收起侧边栏"); } catch (Throwable t) {}
                if (!sidebarOpen) {
                    runInput(tap + (int) (W * 0.068) + " " + (int) (H * 0.030));
                    Thread.sleep(700);
                }
                runInput(tap + (int) (W * 0.372) + " " + (int) (H * 0.102));
                Thread.sleep(900);
                try { if (DshAccessibilityService.hasText("收起侧边栏")) runInput(tap + (int) (W * 0.685) + " " + (int) (H * 0.043)); } catch (Throwable t) {}
                dlog("tapHomeLegacy done");
            } catch (Throwable t) { dlog("tapHomeLegacy err " + t); }
        } }).start();
    }

    void proceedBack() {
        evalHomePage(new Runnable() { @Override public void run() { doExitBack(); } },
                new Runnable() { @Override public void run() { try { if (web != null) web.reload(); } catch (Throwable t) {} } });
    }
    void doExitBack() {
        // Home page: always use the double-back exit (SPA history makes canGoBack() true on the welcome page).
        long now = System.currentTimeMillis();
        if (now - lastBackPress < 2000) {
            lastBackPress = 0;
            try { moveTaskToBack(true); } catch (Throwable t) {}
        } else {
            lastBackPress = now;
            Toast.makeText(this, "再按一次返回键退出（引擎保持后台运行）", Toast.LENGTH_SHORT).show();
        }
    }
    /** Open an official page via synthesized clicks (e.isTrusted=false so the native-settings intercept is bypassed): account menu path for 设置/账号/用量/Ther, plugins page for 插件. */
    void openOfficial(final String keyword) {
        if (keyword == null || web == null) return;
        final boolean pluginMode = "插件".equals(keyword);
        final boolean openSettings = "设置".equals(keyword);
        final boolean openMenuOnly = "Ther".equals(keyword) || "账号".equals(keyword) || "用量".equals(keyword);
        if (!pluginMode && !openSettings && !openMenuOnly) return;
        String js = "(function(){try{var mode=\"" + (pluginMode ? "plugin" : (openSettings ? "settings" : "menu")) + "\";var tries=0;"
            + "function vis(e){try{var r=e.getBoundingClientRect();return e.getClientRects().length>0&&r.width>0&&r.height>0&&r.right>0&&r.left<window.innerWidth&&r.bottom>0&&r.top<window.innerHeight;}catch(_){return false;}}"
            + "function sim(el){try{var o={bubbles:true,cancelable:true,view:window,button:0,buttons:1};try{el.dispatchEvent(new PointerEvent('pointerdown',o));}catch(_){}try{el.dispatchEvent(new MouseEvent('mousedown',o));}catch(_){}try{el.dispatchEvent(new PointerEvent('pointerup',o));}catch(_){}try{el.dispatchEvent(new MouseEvent('mouseup',o));}catch(_){}try{el.dispatchEvent(new MouseEvent('click',o));}catch(_){}return true;}catch(_){return false;}}"
            + "function byText(t,exact){var els=document.querySelectorAll('button,[role=button],[role=menuitem],a,[tabindex]');for(var i=0;i<els.length;i++){var e=els[i];if(!vis(e))continue;var s=((e.innerText||e.textContent||'')+' '+(e.getAttribute('aria-label')||'')).trim();if(exact?(s===t||(e.getAttribute('aria-label')||'')===t):(s.indexOf(t)>=0))return e;}return null;}"
            + "function step(){tries++;if(tries>45){console.log('dsh3:timeout '+mode);return;}"
            + "var mi=null;var ms=document.querySelectorAll('[role=menuitem]');for(var i=0;i<ms.length;i++){var t=(ms[i].innerText||'').trim();if(vis(ms[i])&&t==='设置')mi=ms[i];}"
            + "if(mode==='settings'){if(mi){sim(mi);console.log('dsh3:settings menu clicked');return;}}"
            + "if(mode==='menu'){if(mi){console.log('dsh3:account menu open');return;}}"
            + "if(mode==='plugin'){var pb=byText('插件',true);if(pb){sim(pb);console.log('dsh3:plugin clicked');return;}}"
            + "var acc=null;var all=document.querySelectorAll('button,[role=button]');for(var i=0;i<all.length;i++){var t=(all[i].innerText||all[i].textContent||'').trim();if(vis(all[i])&&(t==='Ther'||t.indexOf('Ther')===0))acc=all[i];}"
            + "if(acc){sim(acc);console.log('dsh3:acc clicked');setTimeout(step,650);return;}"
            + "var sb=document.querySelector('button[aria-label=\"打开侧边栏\"]');if(sb&&vis(sb)){sim(sb);console.log('dsh3:sidebar opened');setTimeout(step,750);return;}"
            + "setTimeout(step,450);}"
            + "step();}catch(e){console.log('dsh3:err '+e);}})()";
        runOnUiThread(new Runnable() { @Override public void run() { web.evaluateJavascript(js, null); } });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_CAMERA) {
            if (resultCode == RESULT_OK && currentCameraUri != null) {
                cameraUris.add(currentCameraUri);
                currentCameraUri = null;
                promptMoreCamera();
            } else {
                try { if (currentCameraUri != null) getContentResolver().delete(currentCameraUri, null, null); } catch (Throwable t) {}
                currentCameraUri = null;
                if (cameraUris.isEmpty()) finishFileChoice(null); else promptMoreCamera();
            }
            return;
        }
        if (requestCode == REQ_FILE) {
            if (resultCode != RESULT_OK || data == null) { finishFileChoice(null); return; }
            Uri[] result = null;
            ClipData clip = data.getClipData();
            if (clip != null && clip.getItemCount() > 0) {
                result = new Uri[clip.getItemCount()];
                for (int i = 0; i < result.length; i++) result[i] = clip.getItemAt(i).getUri();
            } else if (data.getData() != null) {
                result = new Uri[]{ data.getData() };
            }
            finishFileChoice(result);
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    void finishFileChoice(Uri[] uris) {
        ValueCallback<Uri[]> cb = fileCallback;
        fileCallback = null;
        if (cb != null) cb.onReceiveValue(uris);
    }

    /** Full-screen (dialog) WebView shown for the login page the Web UI opens with window.open(). */
    WebView createLoginWebView() {
        dismissLoginDialog();
        final WebView popup = new WebView(this);
        WebSettings ps = popup.getSettings();
        ps.setJavaScriptEnabled(true);
        ps.setDomStorageEnabled(true);
        ps.setDatabaseEnabled(true);
        ps.setAllowFileAccess(true);
        ps.setAllowContentAccess(true);
        ps.setJavaScriptCanOpenWindowsAutomatically(true);
        ps.setSupportMultipleWindows(false);
        ps.setUserAgentString(DESKTOP_USER_AGENT);
        ps.setUseWideViewPort(true);
        ps.setLoadWithOverviewMode(true);
        popup.setBackgroundColor(themeColor(0xFFFFFFFF, 0xFF151517));
        popup.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                Uri u = req.getUrl();
                String scheme = u.getScheme();
                if ("http".equals(scheme) || "https".equals(scheme)) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Throwable t) {}
                return true;
            }
            @Override
            public void onPageStarted(WebView v, String url, Bitmap favicon) {
                if (url != null && !url.startsWith("about:")) loginPageUrl = url;
            }
            @Override
            public void onPageFinished(WebView v, String url) {
                if (url != null && !url.startsWith("about:")) loginPageUrl = url;
                refreshLoginInfo();
            }
        });
        popup.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                try {
                    if (resultMsg != null && resultMsg.obj instanceof WebView.WebViewTransport) {
                        WebView inner = new WebView(MainActivity.this);
                        inner.getSettings().setJavaScriptEnabled(true);
                        inner.setWebViewClient(new WebViewClient() {
                            @Override
                            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                                Uri u = req.getUrl();
                                String scheme = u.getScheme();
                                if ("http".equals(scheme) || "https".equals(scheme)) {
                                    if (loginWeb != null) loginWeb.loadUrl(u.toString());
                                    return true;
                                }
                                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Throwable t) {}
                                return true;
                            }
                        });
                        WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                        transport.setWebView(inner);
                        resultMsg.sendToTarget();
                    }
                    return true;
                } catch (Throwable t) { return false; }
            }
        });
        loginWeb = popup;
        loginPageUrl = null;
        loginQrUrl = null;

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        TextView hint = new TextView(this);
        hint.setText("DeepSeek 登录（电脑版登录页，自带微信二维码）：「微信扫码」＝截屏存相册并打开微信扫一扫（右上角相册选图扫码）；「拉起微信登录」＝尝试在微信中直接打开授权页；也可直接在页面里登录或扫码");
        hint.setTextColor(Color.LTGRAY);
        hint.setBackgroundColor(0xFF101418);
        hint.setTextSize(11);
        hint.setPadding(20, 16, 20, 8);
        layout.addView(hint);
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        Button saveBtn = new Button(this);
        saveBtn.setText("微信扫码");
        saveBtn.setTextSize(12);
        Button wxBtn = new Button(this);
        wxBtn.setText("拉起微信登录");
        wxBtn.setTextSize(12);
        Button closeBtn = new Button(this);
        closeBtn.setText("关闭");
        closeBtn.setTextSize(12);
        bar.addView(saveBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        bar.addView(wxBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        bar.addView(closeBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.7f));
        layout.addView(bar);
        layout.addView(popup, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        saveBtn.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { saveLoginQrAndOpenWeChat(); } });
        wxBtn.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { openLoginInWeChat(); } });
        closeBtn.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { dismissLoginDialog(); } });

        try {
            loginDialog = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
            loginDialog.setContentView(layout);
            if (loginDialog.getWindow() != null) loginDialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            loginDialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
                @Override public void onDismiss(DialogInterface d) { loginWeb = null; loginDialog = null; }
            });
            loginDialog.show();
            dlog("login dialog shown");
        } catch (Throwable t) { dlog("login dialog failed: " + t); Log.e(TAG, "login dialog failed", t); }
        return popup;
    }

    void dismissLoginDialog() {
        try { if (loginDialog != null) loginDialog.dismiss(); } catch (Throwable t) {}
        loginDialog = null;
        loginWeb = null;
    }

    void createReplyNotificationChannel() {
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(android.content.Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            for (String oldId : new String[]{"dsh_reply", "dsh_reply_v2", "dsh_action", "dsh_action_v2"}) {
                try { nm.deleteNotificationChannel(oldId); } catch (Throwable ignored) {}
            }
            if (nm.getNotificationChannel(REPLY_CHANNEL_ID) == null) {
                android.app.NotificationChannel ch = new android.app.NotificationChannel(
                        REPLY_CHANNEL_ID, "对话回复提醒", android.app.NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription("助手回复完成时的高优先级弹窗提醒");
                ch.enableVibration(true);
                ch.setLockscreenVisibility(android.app.Notification.VISIBILITY_PUBLIC);
                nm.createNotificationChannel(ch);
            }
            if (nm.getNotificationChannel(ACTION_CHANNEL_ID) == null) {
                android.app.NotificationChannel ch = new android.app.NotificationChannel(
                        ACTION_CHANNEL_ID, "需要操作提醒", android.app.NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription("助手等待你回答或处理问题时的高优先级提醒");
                ch.enableVibration(true);
                ch.setLockscreenVisibility(android.app.Notification.VISIBILITY_PUBLIC);
                nm.createNotificationChannel(ch);
            }
            try {
                android.app.NotificationChannel r = nm.getNotificationChannel(REPLY_CHANNEL_ID);
                android.app.NotificationChannel a = nm.getNotificationChannel(ACTION_CHANNEL_ID);
                dlog("notify channels reply=" + (r == null ? -1 : r.getImportance()) + " action=" + (a == null ? -1 : a.getImportance()));
            } catch (Throwable t) {}
        } catch (Throwable t) { dlog("create reply channel failed: " + t); }
    }

    int notificationId(boolean action, String sessionId) {
        String s = sessionId == null ? "" : sessionId;
        int h = (s.hashCode() & 0x7fffffff) % 90000;
        return (action ? NOTIFY_ID_BASE_ACTION : NOTIFY_ID_BASE_REPLY) + h;
    }

    void cancelNotificationId(int id) {
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(android.content.Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(id);
        } catch (Throwable t) {}
    }

    void cancelAllTargetNotifications() {
        cancelReplyNotification();
        cancelActionNotification();
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(android.content.Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            for (android.service.notification.StatusBarNotification sbn : nm.getActiveNotifications()) {
                int id = sbn.getId();
                if ((id >= NOTIFY_ID_BASE_REPLY && id < NOTIFY_ID_BASE_REPLY + 100000)
                        || (id >= NOTIFY_ID_BASE_ACTION && id < NOTIFY_ID_BASE_ACTION + 100000)) {
                    nm.cancel(id);
                }
            }
        } catch (Throwable t) {}
    }

    void cancelSessionNotifications(String sessionId) {
        if (sessionId == null || sessionId.isEmpty()) return;
        cancelNotificationId(notificationId(false, sessionId));
        cancelNotificationId(notificationId(true, sessionId));
    }

    void cancelReplyNotification() {
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(android.content.Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(REPLY_NOTIFICATION_ID);
        } catch (Throwable t) {}
    }

    void cancelActionNotification() {
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(android.content.Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(ACTION_NOTIFICATION_ID);
        } catch (Throwable t) {}
    }

    Intent notificationIntent(String sessionId, String anchorType, String anchorKey) {
        Intent intent = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        String s = sessionId == null ? "" : sessionId;
        String t = anchorType == null ? "" : anchorType;
        String k = anchorKey == null ? "" : anchorKey;
        if (!s.isEmpty() || !k.isEmpty()) {
            intent.putExtra("dshm_notify_target", true);
            intent.putExtra("dshm_session_id", s);
            intent.putExtra("dshm_anchor_type", t);
            intent.putExtra("dshm_anchor_key", k);
        }
        return intent;
    }

    String displayConvoTitle(String title) {
        String t = title == null ? "" : title.trim();
        if (t.length() > 42) t = t.substring(0, 42) + "…";
        return t.isEmpty() ? "DSH Mobile" : t;
    }

    void showActionNotification(String sessionId, String title, String text, String anchorType, String anchorKey) {
        try {
            String sid = sessionId == null ? "" : sessionId;
            String t = "「" + displayConvoTitle(title) + "」需要你操作";
            String body = text == null ? "" : text.trim();
            if (body.isEmpty()) body = "请回到 DSH 查看需要你处理的问题";
            if (body.length() > 1500) body = body.substring(0, 1500) + "…";
            int id = notificationId(true, sid);
            Intent intent = notificationIntent(sid, anchorType, anchorKey);
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(this, id, intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
            android.app.Notification.Builder b = new android.app.Notification.Builder(this, ACTION_CHANNEL_ID);
            b.setSmallIcon(android.R.drawable.stat_notify_chat)
                    .setColor(themeColor(0xFF4D6BFE, 0xFF8B9CFF))
                    .setContentTitle(t)
                    .setContentText(body)
                    .setStyle(new android.app.Notification.BigTextStyle().bigText(body))
                    .setSubText("需要你操作 · 点击回到原对话")
                    .setAutoCancel(true)
                    .setCategory(android.app.Notification.CATEGORY_REMINDER)
                    .setPriority(android.app.Notification.PRIORITY_MAX)
                    .setVisibility(android.app.Notification.VISIBILITY_PUBLIC)
                    .setWhen(System.currentTimeMillis())
                    .setShowWhen(true)
                    .setOnlyAlertOnce(false)
                    .setContentIntent(pi);
            try {
                b.setSound(android.provider.Settings.System.DEFAULT_NOTIFICATION_URI);
                b.setVibrate(new long[]{0, 250, 150, 250});
            } catch (Throwable ignored) {}
            android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(android.content.Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(id, b.build());
            dlog("action notify id=" + id + " sid=" + sid);
        } catch (Throwable t) { dlog("action notification failed: " + t); }
    }

    void notifyPendingActionIfNeeded() {
        try {
            String k = pendingActionKey == null ? "" : pendingActionKey;
            if (k.isEmpty() || k.equals(actionNotifiedKey)) return;
            if (isSessionForeground(pendingActionSession)) return;
            showActionNotification(pendingActionSession, pendingActionTitle, pendingActionText,
                    pendingActionAnchorType, pendingActionAnchorKey);
            actionNotifiedKey = k;
        } catch (Throwable t) {}
    }

    boolean isSessionForeground(String sessionId) {
        String s = sessionId == null ? "" : sessionId;
        if (!resumed) return false;
        if (activeSessionId == null || activeSessionId.isEmpty()) return s.isEmpty();
        return activeSessionId.equals(s);
    }

    void updatePendingAction(final String sessionId, final String key, final String title, final String text,
                             final String anchorType, final String anchorKey) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                try {
                    String s = sessionId == null ? "" : sessionId.trim();
                    String k = key == null ? "" : key.trim();
                    if (k.isEmpty()) {
                        String oldSid = pendingActionSession == null ? "" : pendingActionSession;
                        if (!s.isEmpty() && !s.equals(oldSid)) return;
                        pendingActionKey = "";
                        pendingActionTitle = "";
                        pendingActionText = "";
                        pendingActionSession = "";
                        pendingActionAnchorType = "";
                        pendingActionAnchorKey = "";
                        actionNotifiedKey = "";
                        if (!oldSid.isEmpty()) cancelNotificationId(notificationId(true, oldSid));
                        cancelActionNotification();
                        return;
                    }
                    if (!s.equals(pendingActionSession) || !k.equals(pendingActionKey)) {
                        if (pendingActionSession != null && !pendingActionSession.isEmpty() && !s.equals(pendingActionSession)) {
                            cancelNotificationId(notificationId(true, pendingActionSession));
                        }
                        actionNotifiedKey = "";
                    }
                    pendingActionSession = s;
                    pendingActionKey = k;
                    pendingActionTitle = title == null ? "" : title;
                    pendingActionText = text == null ? "" : text;
                    pendingActionAnchorType = anchorType == null ? "" : anchorType;
                    pendingActionAnchorKey = anchorKey == null ? "" : anchorKey;
                    notifyPendingActionIfNeeded();
                } catch (Throwable t) {}
            }
        });
    }

    void showReplyNotification(String sessionId, String title, String text, String anchorKey) {
        try {
            String sid = sessionId == null ? "" : sessionId;
            String t = "「" + displayConvoTitle(title) + "」有新回复";
            String body = text == null ? "" : text.trim();
            if (body.isEmpty()) body = "助手有新回复";
            if (body.length() > 1500) body = body.substring(0, 1500) + "…";
            int id = notificationId(false, sid);
            Intent intent = notificationIntent(sid, "flow", anchorKey);
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(this, id, intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
            android.app.Notification.Builder b = new android.app.Notification.Builder(this, REPLY_CHANNEL_ID);
            b.setSmallIcon(android.R.drawable.stat_notify_chat)
                    .setColor(themeColor(0xFF4D6BFE, 0xFF8B9CFF))
                    .setContentTitle(t)
                    .setContentText(body)
                    .setStyle(new android.app.Notification.BigTextStyle().bigText(body))
                    .setSubText("新回复 · 点击查看原消息")
                    .setAutoCancel(true)
                    .setCategory(android.app.Notification.CATEGORY_MESSAGE)
                    .setPriority(android.app.Notification.PRIORITY_MAX)
                    .setVisibility(android.app.Notification.VISIBILITY_PUBLIC)
                    .setWhen(System.currentTimeMillis())
                    .setShowWhen(true)
                    .setOnlyAlertOnce(false)
                    .setContentIntent(pi);
            try {
                b.setSound(android.provider.Settings.System.DEFAULT_NOTIFICATION_URI);
                b.setVibrate(new long[]{0, 220, 120, 220});
            } catch (Throwable ignored) {}
            android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(android.content.Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(id, b.build());
            dlog("reply notify id=" + id + " sid=" + sid);
        } catch (Throwable t) { dlog("reply notification failed: " + t); }
    }

    void maybeRequestRuntimePermissions() {
        requestRuntimePermissions(false);
    }

    void requestRuntimePermissions(boolean force) {
        try {
            java.util.ArrayList<String> need = new java.util.ArrayList<>();
            if (android.os.Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                need.add("android.permission.POST_NOTIFICATIONS");
            }
            if (android.os.Build.VERSION.SDK_INT >= 37
                    && checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                need.add("android.permission.ACCESS_LOCAL_NETWORK");
            }
            if (need.isEmpty()) {
                if (force) Toast.makeText(this, "通知和本地网络权限已授予", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!force) {
                android.content.SharedPreferences sp = getSharedPreferences("dsh_mobile", MODE_PRIVATE);
                if (sp.getBoolean("perm_ask_v1", false)) return;
                sp.edit().putBoolean("perm_ask_v1", true).apply();
            }
            requestPermissions(need.toArray(new String[need.size()]), REQ_RUNTIME_PERMS);
        } catch (Throwable t) { dlog("request permissions failed: " + t); }
    }

    /** JS bridge used by the injected window.open override. */
    class LoginBridge {
        @JavascriptInterface
        public void openLogin(String url) {
            if (url == null || url.length() == 0) return;
            try {
                if (url.startsWith("http") && (url.contains("platform.deepseek.com") || url.contains("harness.deepseek.com"))) {
                    showLoginPage(url);
                } else if (url.startsWith("http")) {
                    showWebPage(url);
                } else if (url.startsWith("weixin://") || url.startsWith("wechat://")) {
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                }
            } catch (Throwable t) { dlog("openLogin failed: " + t); }
        }
        @JavascriptInterface
        public void closeLogin() {
            runOnUiThread(new Runnable() { @Override public void run() { dismissLoginDialog(); } });
        }
        @JavascriptInterface
        public void pickImage() {
            pendingPickKind = "image";
        }
        @JavascriptInterface
        public void openSettings() {
            runOnUiThread(new Runnable() { @Override public void run() {
                try {
                    if (web != null) {
                        web.evaluateJavascript("(function(){try{return window.__dshmOpenSettings&&window.__dshmOpenSettings()?'1':'0';}catch(e){return '0';}})()", new ValueCallback<String>() {
                            @Override public void onReceiveValue(String v) {
                                boolean ok = v != null && v.contains("1");
                                if (!ok) {
                                    try { startActivity(new Intent(MainActivity.this, SettingsActivity.class)); } catch (Throwable t) {}
                                }
                            }
                        });
                        return;
                    }
                } catch (Throwable t) {}
                try { startActivity(new Intent(MainActivity.this, SettingsActivity.class)); } catch (Throwable t) {}
            } });
        }
        @JavascriptInterface
        public void checkForUpdate() {
            runOnUiThread(new Runnable() { @Override public void run() {
                try { AppUpdater.check(MainActivity.this, true); } catch (Throwable t) {}
            } });
        }
        @JavascriptInterface
        public void autoCheckUpdate() {
            runOnUiThread(new Runnable() { @Override public void run() {
                try { AppUpdater.autoCheck(MainActivity.this); } catch (Throwable t) {}
            } });
        }
        @JavascriptInterface
        public void openAdbSettings() {
            runOnUiThread(new Runnable() { @Override public void run() {
                try { startActivity(new Intent(MainActivity.this, AdbTermuxActivity.class).putExtra("page", "adb")); } catch (Throwable t) {}
            } });
        }
        @JavascriptInterface
        public void openTermuxSettings() {
            runOnUiThread(new Runnable() { @Override public void run() {
                try { startActivity(new Intent(MainActivity.this, AdbTermuxActivity.class).putExtra("page", "termux")); } catch (Throwable t) {}
            } });
        }
        @JavascriptInterface
        public void openSystemPromptSettings() {
            runOnUiThread(new Runnable() { @Override public void run() {
                try { startActivity(new Intent(MainActivity.this, SettingPageActivity.class).putExtra("page", "prompt")); } catch (Throwable t) {}
            } });
        }
        @JavascriptInterface
        public void tapRightTool(final String kind) {
            runOnUiThread(new Runnable() { @Override public void run() { try { MainActivity.this.tapTool(kind); } catch (Throwable t) {} } });
        }
        @JavascriptInterface
        public void openModePicker() {
            runOnUiThread(new Runnable() { @Override public void run() { try { showModePicker(); } catch (Throwable t) {} } });
        }
        @JavascriptInterface
        public String getModeLabel() {
            return currentModeLabel();
        }
        @JavascriptInterface
        public void refreshBalance() {
            fetchBalanceForSidebar();
        }
        @JavascriptInterface
        public void setActiveSession(final String id) {
            updateActiveSession(id);
        }
        @JavascriptInterface
        public void setBgPreviewBlocked(final boolean blocked) {
            MainActivity.this.setBgPreviewBlocked(blocked);
        }
        @JavascriptInterface
        public void notifyReply(final String sessionId, final String title, final String text, final String anchorKey) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    if (!isSessionForeground(sessionId)) showReplyNotification(sessionId, title, text, anchorKey);
                }
            });
        }
        @JavascriptInterface
        public void setPendingAction(final String sessionId, final String key, final String title, final String text,
                                     final String anchorType, final String anchorKey) {
            updatePendingAction(sessionId, key, title, text, anchorType, anchorKey);
        }
        @JavascriptInterface
        public void markSessionViewed(final String sessionId) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    try { cancelSessionNotifications(sessionId); } catch (Throwable t) {}
                }
            });
        }
    }

    String readPlatformToken() {
        try {
            String s = readText(new File(filesDir, "dsh-home/.credentials.yaml"));
            if (s == null) return null;
            String[] lines = s.split("\r?\n", -1);
            boolean in = false;
            for (String line : lines) {
                if (!in) {
                    if (line.trim().equals("deepseek-account-platform/default:")) in = true;
                    continue;
                }
                if (line.length() > 0 && line.charAt(0) != ' ' && line.charAt(0) != '\t') break;
                if (line.startsWith("  ") && !line.startsWith("    ") && !line.trim().isEmpty()) break;
                String t = line.trim();
                if (t.startsWith("token:")) {
                    String v = t.substring(6).trim();
                    if (v.length() >= 2) {
                        char a = v.charAt(0);
                        char b = v.charAt(v.length() - 1);
                        if ((a == '\'' && b == '\'') || (a == '"' && b == '"')) v = v.substring(1, v.length() - 1);
                    }
                    return v.isEmpty() ? null : v;
                }
            }
        } catch (Throwable t) {}
        return null;
    }

    public String getAccountCode() {
        String c = accountCodeCache;
        return c == null ? "" : c;
    }

    public void refreshAccountCodeAsync() {
        try {
            if (accountCodeFetching) return;
            long now = System.currentTimeMillis();
            if (accountCodeCache != null && now - accountCodeFetchedAt < 60000) return;
            accountCodeFetching = true;
            new Thread(new Runnable() { @Override public void run() {
                try {
                    String c = fetchAccountCodeBlocking();
                    try { dlog("account identity " + (c != null ? "ready" : "unavailable")); } catch (Throwable t) {}
                    if (c != null && !c.isEmpty()) {
                        accountCodeCache = c;
                        accountCodeFetchedAt = System.currentTimeMillis();
                        try { getSharedPreferences("dsh_mobile", MODE_PRIVATE).edit().putString("account_code", c).apply(); } catch (Throwable t) {}
                    }
                } finally {
                    accountCodeFetching = false;
                }
            } }, "dsh-account-code").start();
        } catch (Throwable t) {}
    }

    /** Return a stable code for the logged-in account, fetching the account profile when needed. */
    public String ensureAccountCodeBlocking() {
        String c = accountCodeCache;
        if (c != null && !c.isEmpty()) return c;
        try {
            c = fetchAccountCodeBlocking();
            if (c != null && !c.isEmpty()) {
                accountCodeCache = c;
                accountCodeFetchedAt = System.currentTimeMillis();
                try { getSharedPreferences("dsh_mobile", MODE_PRIVATE).edit().putString("account_code", c).apply(); } catch (Throwable t) {}
            }
        } catch (Throwable t) {}
        return c == null ? "" : c;
    }

    String fetchAccountCodeBlocking() {
        String token = readPlatformToken();
        if (token == null || token.isEmpty()) return null;
        java.net.HttpURLConnection c = null;
        try {
            c = (java.net.HttpURLConnection) new URL("https://platform.deepseek.com/auth-api/v0/users/current").openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(10000);
            c.setInstanceFollowRedirects(false);
            c.setRequestMethod("GET");
            c.setRequestProperty("x-dsh-auth-token", token);
            c.setRequestProperty("x-client-bundle-id", "");
            c.setRequestProperty("x-client-platform", "web");
            c.setRequestProperty("x-client-version", "0.3.0-rc.5");
            c.setRequestProperty("x-client-locale", "zh_CN");
            c.setRequestProperty("x-client-timezone-offset", String.valueOf(java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000));
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("Accept-Encoding", "identity");
            int status = c.getResponseCode();
            if (status != 200) return null;
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            java.io.InputStream is = c.getInputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            is.close();
            JSONObject obj = new JSONObject(bo.toString("UTF-8"));
            if (obj.optInt("code", -1) != 0) return null;
            JSONObject data = obj.optJSONObject("data");
            if (data == null || data.optInt("biz_code", -1) != 0) return null;
            JSONObject biz = data.optJSONObject("biz_data");
            if (biz == null) return null;
            String uid = biz.optString("id", "");
            if (uid.isEmpty()) return null;
            String hex = sha256Hex("dsh-mobile-interconnect-v1:" + uid);
            if (hex == null || hex.length() < 32) return null;
            return hex.substring(0, 32);
        } catch (Throwable t) {
            return null;
        } finally {
            if (c != null) try { c.disconnect(); } catch (Throwable t) {}
        }
    }

    static String sha256Hex(String s) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] b = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(b.length * 2);
            for (byte x : b) sb.append(String.format("%02x", x & 0xff));
            return sb.toString();
        } catch (Throwable t) { return null; }
    }

    void rememberEngineTokenHash(String engineUrl) {
        try {
            String token = Uri.parse(engineUrl).getQueryParameter("token");
            if (token == null || token.isEmpty()) return;
            String h = sha256Hex(token);
            if (h != null) getSharedPreferences("dsh_mobile", MODE_PRIVATE).edit().putString("engine_token_hash", h).apply();
        } catch (Throwable t) {}
    }

    /** Clear platform login cookies before showing the sign-in page so the QR code is shown again. */
    void clearPlatformLoginCookies() {
        try {
            android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
            String[] pages = new String[]{"https://platform.deepseek.com/", "https://platform.deepseek.com/sign_in", "https://harness.deepseek.com/", "https://deepseek.com/"};
            java.util.HashSet<String> names = new java.util.HashSet<String>();
            for (String page : pages) {
                String ck = cm.getCookie(page);
                if (ck == null || ck.isEmpty()) continue;
                for (String part : ck.split(";")) {
                    String kv = part.trim();
                    int eq = kv.indexOf('=');
                    if (eq <= 0) continue;
                    String name = kv.substring(0, eq).trim();
                    if (!name.isEmpty()) names.add(name);
                }
            }
            for (String name : names) {
                for (String page : pages) {
                    cm.setCookie(page, name + "=; Max-Age=0; path=/");
                    cm.setCookie(page, name + "=; Max-Age=0; path=/; domain=platform.deepseek.com");
                    cm.setCookie(page, name + "=; Max-Age=0; path=/; domain=.deepseek.com");
                }
            }
            cm.flush();
            dlog("cleared platform login cookies: " + names.size());
        } catch (Throwable t) { dlog("clear platform login cookies: " + t); }
    }

    void fetchBalanceForSidebar() {
        if (balanceFetching) return;
        balanceFetching = true;
        refreshAccountCodeAsync();
        new Thread(new Runnable() { @Override public void run() {
            try {
                String token = readPlatformToken();
                if (token == null) { postBalanceToWeb("{\"ok\":false,\"signedOut\":true}"); return; }
                java.net.HttpURLConnection c = null;
                try {
                    c = (java.net.HttpURLConnection) new java.net.URL("https://platform.deepseek.com/api/v0/users/get_user_summary").openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(10000);
                    c.setInstanceFollowRedirects(false);
                    c.setRequestMethod("GET");
                    c.setRequestProperty("x-dsh-auth-token", token);
                    c.setRequestProperty("x-client-bundle-id", "");
                    c.setRequestProperty("x-client-platform", "web");
                    c.setRequestProperty("x-client-version", "0.3.0-rc.5");
                    c.setRequestProperty("x-client-locale", "zh_CN");
                    c.setRequestProperty("x-client-timezone-offset", String.valueOf(java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000));
                    c.setRequestProperty("Accept", "application/json");
                    c.setRequestProperty("Accept-Encoding", "identity");
                    int code = c.getResponseCode();
                    if (code == 401) { postBalanceToWeb("{\"ok\":false,\"signedOut\":true}"); return; }
                    if (code != 200) { postBalanceToWeb("{\"ok\":false}"); return; }
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    java.io.InputStream is = c.getInputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
                    is.close();
                    JSONObject obj = new JSONObject(bo.toString("UTF-8"));
                    JSONObject data = obj.optJSONObject("data");
                    if (obj.optInt("code", -1) != 0 || data == null || data.optInt("biz_code", -1) != 0) { postBalanceToWeb("{\"ok\":false}"); return; }
                    JSONObject biz = data.optJSONObject("biz_data");
                    if (biz == null) { postBalanceToWeb("{\"ok\":false}"); return; }
                    JSONArray normal = biz.optJSONArray("normal_wallets");
                    JSONArray bonus = biz.optJSONArray("bonus_wallets");
                    java.math.BigDecimal nCny = java.math.BigDecimal.ZERO;
                    java.math.BigDecimal bCny = java.math.BigDecimal.ZERO;
                    java.math.BigDecimal nUsd = java.math.BigDecimal.ZERO;
                    java.math.BigDecimal bUsd = java.math.BigDecimal.ZERO;
                    boolean hasCny = false;
                    boolean hasUsd = false;
                    for (int pass = 0; pass < 2; pass++) {
                        JSONArray arr = pass == 0 ? normal : bonus;
                        if (arr == null) continue;
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject w = arr.optJSONObject(i);
                            if (w == null) continue;
                            String cur = w.optString("currency");
                            java.math.BigDecimal bal;
                            try { bal = new java.math.BigDecimal(w.optString("balance", "0")); } catch (Throwable t) { continue; }
                            if ("CNY".equals(cur)) {
                                hasCny = true;
                                if (pass == 0) nCny = nCny.add(bal); else bCny = bCny.add(bal);
                            } else if ("USD".equals(cur)) {
                                hasUsd = true;
                                if (pass == 0) nUsd = nUsd.add(bal); else bUsd = bUsd.add(bal);
                            }
                        }
                    }
                    String symbol;
                    java.math.BigDecimal normalTotal;
                    java.math.BigDecimal bonusTotal;
                    if (hasCny) { symbol = "¥"; normalTotal = nCny; bonusTotal = bCny; }
                    else if (hasUsd) { symbol = "$"; normalTotal = nUsd; bonusTotal = bUsd; }
                    else { postBalanceToWeb("{\"ok\":false}"); return; }
                    java.math.BigDecimal total = normalTotal.add(bonusTotal);
                    String amount = total.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
                    String title = "账号余额：充值 " + symbol + normalTotal.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()
                            + " + 赠金 " + symbol + bonusTotal.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
                    JSONObject out = new JSONObject();
                    out.put("ok", true);
                    out.put("text", symbol + amount);
                    out.put("title", title);
                    postBalanceToWeb(out.toString());
                } finally {
                    if (c != null) try { c.disconnect(); } catch (Throwable t) {}
                }
            } catch (Throwable t) {
                postBalanceToWeb("{\"ok\":false}");
            } finally {
                balanceFetching = false;
            }
        } }, "dsh-balance").start();
    }

    void postBalanceToWeb(final String json) {
        try {
            runOnUiThread(new Runnable() { @Override public void run() {
                try {
                    if (web != null) web.evaluateJavascript("window.__dshMobileSetBalance && window.__dshMobileSetBalance(" + json + ")", null);
                } catch (Throwable t) {}
            }});
        } catch (Throwable t) {}
    }

    /** Add a small balance chip opposite the sidebar account avatar; refreshed by native thread. */
    void injectBalanceBadge(WebView v) {
        if (v == null) return;
        String js = "(function(){"
                + "if(window.__dshMobileBalanceTimer){clearInterval(window.__dshMobileBalanceTimer);window.__dshMobileBalanceTimer=null;}"
                + "if(window.__dshMobileBalanceVis){document.removeEventListener('visibilitychange',window.__dshMobileBalanceVis);window.__dshMobileBalanceVis=null;}"
                + "function findAccountButton(){"
                + "var btns=document.querySelectorAll('button[aria-haspopup=menu]');"
                + "for(var i=0;i<btns.length;i++){var b=btns[i];if(b.getAttribute('data-signed-out')!=='false')continue;if(b.getAttribute('data-collapsed')==='true')continue;var r=b.getBoundingClientRect();if(r.width<90||r.height<20||r.right<=0||r.left>=window.innerWidth||r.bottom<=0||r.top>=window.innerHeight)continue;var s=getComputedStyle(b);if(s.visibility==='hidden'||s.display==='none')continue;return b;}return null;}"
                + "function ensure(){"
                + "var btn=findAccountButton();var el=document.getElementById('dsh-mobile-balance');"
                + "if(!btn){if(el)el.style.display='none';return null;}"
                + "var host=btn.parentElement;if(!host)return null;"
                + "if(getComputedStyle(host).position==='static')host.style.position='relative';"
                + "if(!el){el=document.createElement('span');el.id='dsh-mobile-balance';el.setAttribute('aria-label','账号余额');el.style.cssText='position:absolute;right:8px;top:50%;transform:translateY(-50%);font-size:12px;font-weight:600;line-height:18px;padding:2px 8px;border-radius:999px;white-space:nowrap;pointer-events:none;z-index:3;font-variant-numeric:tabular-nums;color:var(--dsw-alias-brand-primary,#4D6BFE);background:var(--dsw-alias-interactive-bg-hover,#F0F5FF);border:1px solid var(--dsw-alias-border-l2-darkmode-thin,#DDE7FF);max-width:120px;overflow:hidden;text-overflow:ellipsis;';}"
                + "if(el.parentElement!==host)host.appendChild(el);"
                + "var d=window.__dshMobileBalanceData;"
                + "if(d&&d.ok){el.textContent=d.text||'';el.title=d.title||'';el.style.display='inline-flex';}else{el.style.display='none';}"
                + "return btn;}"
                + "function tick(){"
                + "var btn=ensure();var vis=!!btn;"
                + "if(vis&&!window.__dshMobileBalanceVisible){window.__dshMobileBalanceLast=0;}"
                + "window.__dshMobileBalanceVisible=vis;"
                + "if(vis&&document.visibilityState==='visible'){"
                + "var now=Date.now();if(now-(window.__dshMobileBalanceLast||0)>30000){window.__dshMobileBalanceLast=now;try{if(window.DSHMobile&&window.DSHMobile.refreshBalance)window.DSHMobile.refreshBalance();}catch(e){}}"
                + "}"
                + "}"
                + "window.__dshMobileSetBalance=function(data){window.__dshMobileBalanceData=data;ensure();};"
                + "var onVis=function(){if(document.visibilityState==='visible'){window.__dshMobileBalanceLast=0;tick();}};"
                + "window.__dshMobileBalanceVis=onVis;document.addEventListener('visibilitychange',onVis);"
                + "tick();window.__dshMobileBalanceTimer=setInterval(tick,2000);"
                + "})();";
        try { v.evaluateJavascript(js, null); } catch (Throwable t) {}
    }

    /** Report the active DSH conversation so the app and the background-screen MCP can bind screens per conversation. */
    void injectSessionReporter(WebView v) {
        if (v == null) return;
        String js = "(function(){"
                + "if(window.__dshSessionReporterTimer){clearInterval(window.__dshSessionReporterTimer);window.__dshSessionReporterTimer=null;}"
                + "var last=null,misses=0,lastBlocked=null;"
                + "function shown(el){try{var r=el.getBoundingClientRect();var s=getComputedStyle(el);return s.display!=='none'&&s.visibility!=='hidden'&&r.width>0&&r.height>0;}catch(e){return false;}}"
                + "function anyShown(sel){try{var es=document.querySelectorAll(sel);for(var i=0;i<es.length;i++){if(shown(es[i]))return true;}}catch(e){}return false;}"
                + "function blocked(){try{if(anyShown('[data-shortcut-modal]'))return true;if(anyShown('[role=\"dialog\"][aria-modal=\"true\"]'))return true;var cs=document.querySelectorAll('[data-conversation-session]');if(cs.length===0)return true;for(var i=0;i<cs.length;i++){if(shown(cs[i]))return false;}return true;}catch(e){return false;}}"
                + "function findId(){"
                + "var cs=document.querySelectorAll('[data-conversation-session]');var fallback='';"
                + "for(var c=0;c<cs.length;c++){try{var sid=cs[c].getAttribute('data-conversation-session');if(!sid)continue;if(!fallback)fallback=sid;var cr=cs[c].getBoundingClientRect();if(cr.width>0&&cr.height>0&&cr.right>0&&cr.left<window.innerWidth&&cr.bottom>0&&cr.top<window.innerHeight)return sid;}catch(e){}}"
                + "var els=document.querySelectorAll('[id^=\"dsh-session-panel-toggle-\"]');"
                + "for(var i=0;i<els.length;i++){try{var id=els[i].id.substring('dsh-session-panel-toggle-'.length);if(!id)continue;if(!fallback)fallback=id;var r=els[i].getBoundingClientRect();if(r.width>0&&r.height>0&&r.right>0&&r.left<window.innerWidth&&r.bottom>0&&r.top<window.innerHeight)return id;}catch(e){}}"
                + "return fallback;}"
                + "function tick(){var id=findId();if(id){misses=0;if(id!==last){last=id;try{window.DSHMobile.setActiveSession(id);}catch(e){}}}"
                + "else if(++misses>=3&&last!==''){last='';try{window.DSHMobile.setActiveSession('');}catch(e){}}"
                + "try{var b=blocked();if(b!==lastBlocked){lastBlocked=b;window.DSHMobile.setBgPreviewBlocked(b);}}catch(e){}"
                + "}"
                + "tick();window.__dshSessionReporterTimer=setInterval(tick,800);"
                + "})();";
        try { v.evaluateJavascript(js, null); } catch (Throwable t) {}
    }

    /** Move the web "引用" pill away from Android's native selection/copy action bar. */
    void injectQuoteSpacing(WebView v) {
        if (v == null) return;
        try {
            java.io.InputStream in = getResources().openRawResource(R.raw.quote_spacing);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            in.close();
            String js = new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
            v.evaluateJavascript(js, null);
        } catch (Throwable t) { dlog("quote spacing inject: " + t); }
    }

    /** Mobile UI tweaks: official settings in list/detail two-level form, composer dock wrapping. */
    void injectMobileUi(WebView v) {
        if (v == null) return;
        try {
            java.io.InputStream in = getResources().openRawResource(R.raw.mobile_ui);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            in.close();
            String js = new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
            v.evaluateJavascript(js, null);
        } catch (Throwable t) { dlog("mobile ui inject: " + t); }
    }

    /** Called by DeviceBridge on its worker thread; runs the Intent on the UI thread. */
    String openPathFromBridge(final String rawPath, final boolean wantFolder) {
        final String[] result = new String[1];
        final CountDownLatch latch = new CountDownLatch(1);
        runOnUiThread(new Runnable() {
            @Override public void run() {
                try { result[0] = openPathOnUi(rawPath, wantFolder); }
                catch (Throwable t) { result[0] = bridgeError(String.valueOf(t)); }
                finally { latch.countDown(); }
            }
        });
        try { latch.await(8000, TimeUnit.MILLISECONDS); } catch (Throwable t) {}
        return result[0] != null ? result[0] : bridgeError("timeout");
    }

    static String bridgeError(String msg) {
        try { return "{\"ok\":false,\"error\":" + JSONObject.quote(String.valueOf(msg)) + "}"; } catch (Throwable t) { return "{\"ok\":false}"; }
    }

    static String bridgeOk(String via) {
        try { return "{\"ok\":true,\"via\":" + JSONObject.quote(String.valueOf(via)) + "}"; } catch (Throwable t) { return "{\"ok\":true}"; }
    }

    static boolean pathUnder(File child, File parent) {
        try {
            String c = child.getCanonicalPath();
            String p = parent.getCanonicalPath();
            return c.equals(p) || c.startsWith(p + File.separator);
        } catch (Throwable t) { return false; }
    }

    String mimeOfFile(File f) {
        try {
            String name = f.getName();
            int dot = name.lastIndexOf('.');
            if (dot >= 0 && dot < name.length() - 1) {
                String ext = name.substring(dot + 1).toLowerCase();
                String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                if (m != null && !m.isEmpty()) return m;
            }
        } catch (Throwable t) {}
        return "application/octet-stream";
    }

    String workspaceDocId(File folder, File home) {
        try {
            if (folder.getCanonicalPath().equals(home.getCanonicalPath())) return "home";
            String rel = folder.getCanonicalPath().substring(home.getCanonicalPath().length() + 1);
            return "home/" + rel.replace(File.separatorChar, '/');
        } catch (Throwable t) { return null; }
    }

    String workspaceRelativePath(File item, File home) {
        try {
            String h = home.getCanonicalPath();
            String p = item.getCanonicalPath();
            if (p.equals(h)) return "";
            if (!p.startsWith(h + File.separator)) return null;
            return p.substring(h.length() + 1).replace(File.separatorChar, '/');
        } catch (Throwable t) { return null; }
    }

    File workspaceMirrorRoot() {
        File ext = null;
        try { ext = getExternalFilesDir(null); } catch (Throwable t) {}
        if (ext == null) ext = new File("/storage/emulated/0/Android/data/dev.dsh.mobile/files");
        return new File(ext, "workspace-mirror");
    }

    boolean launchHonorFolder(File folder) {
        try {
            String p = folder.getCanonicalPath();
            if (p.startsWith("/storage/emulated/0")) p = "/sdcard" + p.substring("/storage/emulated/0".length());
            Intent hi = new Intent(Intent.ACTION_VIEW);
            hi.setComponent(new ComponentName("com.hihonor.filemanager", "com.hihonor.honorcloud.view.activity.category.StorageActivity"));
            hi.setType("filemanager.dir/*");
            hi.putExtra("curr_dir", p);
            hi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(hi);
            dlog("openFolder honor " + p);
            return true;
        } catch (Throwable t) {
            dlog("openFolder honor failed: " + t);
            return false;
        }
    }

    String openExternalFolderDocumentsUi(File folder) {
        try {
            String p = folder.getCanonicalPath();
            String rel = p.startsWith("/storage/emulated/0") ? p.substring("/storage/emulated/0".length()) : p;
            if (rel.startsWith("/")) rel = rel.substring(1);
            String docId = "primary:" + rel;
            Uri uri = Uri.parse("content://com.android.externalstorage.documents/document/" + Uri.encode(docId));
            Intent di = new Intent(Intent.ACTION_VIEW);
            di.setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR);
            di.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            di.setPackage("com.android.documentsui");
            startActivity(di);
            dlog("openFolder documentsui " + uri);
            return bridgeOk("documentsui");
        } catch (Throwable t) {
            dlog("openFolder documentsui failed: " + t);
            return bridgeError("no file manager: " + t);
        }
    }

    String openWorkspaceFolderDocumentsUi(File folder, File home) {
        try {
            String docId = workspaceDocId(folder, home);
            if (docId == null) return bridgeError("not in workspace");
            Uri uri = DocumentsContract.buildDocumentUri("dev.dsh.mobile.documents", docId);
            Intent di = new Intent(Intent.ACTION_VIEW);
            di.setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR);
            di.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            di.setPackage("com.android.documentsui");
            startActivity(di);
            dlog("openFolder workspace " + uri);
            return bridgeOk("documentsui-workspace");
        } catch (Throwable t) {
            dlog("openFolder workspace failed: " + t);
            return bridgeError("cannot open workspace folder: " + t);
        }
    }

    void deleteMirrorTree(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteMirrorTree(k);
        }
        try { f.delete(); } catch (Throwable t) {}
    }

    void copyFileToMirror(File src, File dst) throws Exception {
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) throw new Exception("mkdirs failed: " + parent);
        if (dst.exists() && dst.length() == src.length() && dst.lastModified() >= src.lastModified()) return;
        if (dst.exists()) dst.delete();
        InputStream in = new FileInputStream(src);
        OutputStream out = new FileOutputStream(dst);
        try {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } finally {
            try { in.close(); } catch (Throwable t) {}
            try { out.close(); } catch (Throwable t) {}
        }
        dst.setLastModified(src.lastModified());
    }

    void syncMirrorTree(File src, File dst, int depth, long[] counters, boolean[] truncated) throws Exception {
        if (truncated[0]) return;
        if (depth > 12) { truncated[0] = true; return; }
        if (!dst.exists() && !dst.mkdirs()) throw new Exception("mkdirs failed: " + dst);
        File[] children = src.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (truncated[0]) return;
            String name = child.getName();
            if (".git".equals(name) || "node_modules".equals(name) || ".pnpm-store".equals(name) || ".cache".equals(name)) continue;
            try { if (Files.isSymbolicLink(child.toPath())) continue; } catch (Throwable t) {}
            File dest = new File(dst, name);
            if (child.isDirectory()) {
                syncMirrorTree(child, dest, depth + 1, counters, truncated);
            } else if (child.isFile()) {
                long len = child.length();
                if (counters[0] >= MIRROR_MAX_FILES || counters[1] + len > MIRROR_MAX_BYTES) {
                    truncated[0] = true;
                    return;
                }
                copyFileToMirror(child, dest);
                counters[0] += 1;
                counters[1] += len;
            }
        }
    }

    void mirrorAndOpenWorkspaceFolder(final File sourceFolder, final File mirrorFolder, final File home) {
        Toast.makeText(this, "正在同步工作区到文件管理…", Toast.LENGTH_SHORT).show();
        mirrorExecutor.execute(new Runnable() {
            @Override public void run() {
                final boolean[] ok = new boolean[1];
                final boolean[] truncated = new boolean[1];
                try {
                    deleteMirrorTree(mirrorFolder);
                    long[] counters = new long[2];
                    syncMirrorTree(sourceFolder, mirrorFolder, 0, counters, truncated);
                    ok[0] = true;
                } catch (Throwable t) {
                    dlog("mirror folder failed: " + t);
                }
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (ok[0] && launchHonorFolder(mirrorFolder)) {
                            if (truncated[0]) Toast.makeText(MainActivity.this, "已用文件管理打开（工作区文件较多，仅同步了部分）", Toast.LENGTH_LONG).show();
                        } else {
                            String fallback = openWorkspaceFolderDocumentsUi(sourceFolder, home);
                            dlog("mirror fallback: " + fallback);
                            Toast.makeText(MainActivity.this, "无法用文件管理打开，已改用系统文件选择器", Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        });
    }

    String revealWorkspaceFile(final File file, final File home) {
        try {
            String rel = workspaceRelativePath(file, home);
            if (rel == null || rel.isEmpty()) return bridgeError("not in workspace");
            final File mirrorFile = new File(workspaceMirrorRoot(), rel);
            final File mirrorParent = mirrorFile.getParentFile();
            Toast.makeText(this, "正在同步文件到文件管理…", Toast.LENGTH_SHORT).show();
            mirrorExecutor.execute(new Runnable() {
                @Override public void run() {
                    final boolean[] ok = new boolean[1];
                    try { copyFileToMirror(file, mirrorFile); ok[0] = true; }
                    catch (Throwable t) { dlog("mirror file failed: " + t); }
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (ok[0] && launchHonorFolder(mirrorParent)) return;
                            String fallback = openWorkspaceFolderDocumentsUi(file.getParentFile(), home);
                            dlog("mirror file fallback: " + fallback);
                            Toast.makeText(MainActivity.this, "无法用文件管理打开，已改用系统文件选择器", Toast.LENGTH_LONG).show();
                        }
                    });
                }
            });
            return bridgeOk("honor-filemanager-mirror");
        } catch (Throwable t) {
            dlog("revealWorkspaceFile failed: " + t);
            return bridgeError(String.valueOf(t));
        }
    }

    /** Open a workspace/shared-storage folder in the phone's foreground file manager. */
    String openFolderUi(File folder, boolean inHome, File home) {
        if (!inHome) {
            if (launchHonorFolder(folder)) return bridgeOk("honor-filemanager");
            return openExternalFolderDocumentsUi(folder);
        }
        try {
            String rel = workspaceRelativePath(folder, home);
            if (rel == null) return bridgeError("not in workspace");
            File mirror = rel.isEmpty() ? workspaceMirrorRoot() : new File(workspaceMirrorRoot(), rel);
            mirrorAndOpenWorkspaceFolder(folder, mirror, home);
            return bridgeOk("honor-filemanager-mirror");
        } catch (Throwable t) {
            dlog("openFolder workspace failed: " + t);
            return bridgeError("cannot open workspace folder: " + t);
        }
    }

    String openFileUi(File file, boolean inHome, File home, boolean inStorage, File storage) {
        try {
            String mime = mimeOfFile(file);
            Uri uri;
            if (inHome) {
                String docId = workspaceDocId(file, home);
                if (docId == null) return bridgeError("not in workspace");
                uri = DocumentsContract.buildDocumentUri("dev.dsh.mobile.documents", docId);
            } else if (inStorage) {
                String p = file.getCanonicalPath();
                String rel = p.substring(storage.getCanonicalPath().length());
                if (rel.startsWith(File.separator)) rel = rel.substring(1);
                uri = Uri.parse("content://com.android.externalstorage.documents/document/" + Uri.encode("primary:" + rel));
            } else {
                return bridgeError("path not allowed");
            }
            Intent vi = new Intent(Intent.ACTION_VIEW);
            vi.setDataAndType(uri, mime);
            vi.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                Intent chooser = Intent.createChooser(vi, "打开方式");
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(chooser);
                return bridgeOk("chooser");
            } catch (Throwable t1) {
                startActivity(vi);
                return bridgeOk("view");
            }
        } catch (Throwable t) {
            dlog("openFile failed: " + t);
            return bridgeError("cannot open file: " + t);
        }
    }

    String openPathOnUi(String rawPath, boolean wantFolder) {
        try {
            if (rawPath == null || rawPath.trim().isEmpty()) return bridgeError("empty path");
            File in = new File(rawPath.trim());
            if (!in.isAbsolute()) return bridgeError("path must be absolute");
            File file = in.getCanonicalFile();
            File home = new File(getFilesDir(), "home").getCanonicalFile();
            File storage = new File("/storage/emulated/0").getCanonicalFile();
            boolean inHome = pathUnder(file, home);
            boolean inStorage = pathUnder(file, storage);
            if (!inHome && !inStorage) return bridgeError("path outside workspace and shared storage");
            if (!file.exists()) return bridgeError("not found");
            if (wantFolder || file.isDirectory()) {
                if (wantFolder && !file.isDirectory() && inHome) return revealWorkspaceFile(file, home);
                File folder = file.isDirectory() ? file : file.getParentFile();
                if (folder == null || !folder.exists()) return bridgeError("folder not found");
                return openFolderUi(folder, inHome, home);
            }
            return openFileUi(file, inHome, home, inStorage, storage);
        } catch (Throwable t) {
            dlog("openPathOnUi failed: " + t);
            return bridgeError(String.valueOf(t));
        }
    }

    void injectNotifyBridge(WebView v) {
        if (v == null) return;
        try {
            java.io.InputStream in = getResources().openRawResource(R.raw.notify_bridge);
            try {
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                String js = new String(bos.toByteArray(), "UTF-8");
                v.evaluateJavascript(js, null);
            } finally {
                try { in.close(); } catch (Throwable t) {}
            }
        } catch (Throwable t) { dlog("injectNotifyBridge failed: " + t); }
    }

    /** Android notification when the assistant finishes a reply while the app is in the background. */
    void injectReplyNotifier(WebView v) {
        if (v == null) return;
        String js = "(function(){"
                + "if(window.__dshReplyObserver)return;window.__dshReplyObserver=true;"
                + "function shown(el){var p=el;while(p&&p.nodeType===1){"
                + "if(p.hidden)return false;"
                + "if(p.getAttribute&&p.getAttribute('aria-hidden')==='true')return false;"
                + "var cs=null;try{cs=getComputedStyle(p);}catch(e){}"
                + "if(cs&&(cs.display==='none'||cs.visibility==='hidden'))return false;"
                + "p=p.parentElement;}return true;}"
                + "function latestAssistant(){var ns=document.querySelectorAll('[data-chat-flow-kind=assistant]');"
                + "for(var i=ns.length-1;i>=0;i--){var el=ns[i];if(!shown(el))continue;"
                + "var t=(el.innerText||'').trim();if(!t)continue;"
                + "var k=el.getAttribute('data-chat-flow-key')||el.getAttribute('data-chat-node-key')||'';"
                + "return {key:k,text:t};}return null;}"
                + "function latestUser(){var ns=document.querySelectorAll('[data-chat-flow-kind=user]');"
                + "for(var i=ns.length-1;i>=0;i--){var el=ns[i];if(!shown(el))continue;"
                + "var k=el.getAttribute('data-chat-flow-key')||el.getAttribute('data-chat-node-key')||'';"
                + "if(k)return k;var t=(el.innerText||'').trim();if(t)return t.slice(0,80);}return '';}"
                + "function isRunning(){var ns=document.querySelectorAll('[data-chat-running=true]');"
                + "for(var i=0;i<ns.length;i++){var el=ns[i];if(!shown(el))continue;"
                + "try{if(el.getClientRects().length===0)continue;}catch(e){}return true;}return false;}"
                + "function sig(a){return a?(a.key+'|'+a.text):'';}"
                + "var last=sig(latestAssistant()),lastUser=latestUser(),seen=isRunning(),fallback=false;"
                + "function limit(s,n){s=s||'';if(s.length>n)s=s.slice(0,n)+'...';return s;}"
                + "function notifyNow(a){if(!a)return;try{window.DSHMobile.notifyReply(document.title||'DSH Mobile',limit(a.text,1600));}catch(e){}}"
                + "function check(){"
                + "var run=isRunning();if(run){seen=true;return;}"
                + "var a=latestAssistant(),s=sig(a);"
                + "if(seen){seen=false;if(a&&s!==last){last=s;notifyNow(a);}return;}"
                + "var u=latestUser();"
                + "if(a&&s!==last&&u&&u!==lastUser){lastUser=u;if(!fallback){fallback=true;setTimeout(function(){fallback=false;if(isRunning())return;var b=latestAssistant(),sb=sig(b);if(b&&sb!==last){last=sb;notifyNow(b);}},400);}}"
                + "else if(u&&u!==lastUser){lastUser=u;}"
                + "}"
                + "function schedule(){if(window.__dshReplyScheduled)return;window.__dshReplyScheduled=true;Promise.resolve().then(function(){window.__dshReplyScheduled=false;check();});}"
                + "try{var mo=new MutationObserver(schedule);mo.observe(document.body,{subtree:true,childList:true,attributes:true,attributeFilter:['data-chat-running','aria-hidden','data-chat-flow-kind','data-chat-flow-key','data-chat-node-key','hidden']});window.__dshReplyMO=mo;setInterval(schedule,1500);}catch(e){}"
                + "check();"
                + "})();";
        try { v.evaluateJavascript(js, null); } catch (Throwable t) {}
    }

    void injectActionNotifier(WebView v) {
        if (v == null) return;
        String js = "(function(){"
                + "if(window.__dshActionObserver)return;window.__dshActionObserver=true;"
                + "function shown(el){var p=el;while(p&&p.nodeType===1){"
                + "if(p.hidden)return false;"
                + "if(p.getAttribute&&p.getAttribute('aria-hidden')==='true')return false;"
                + "var cs=null;try{cs=getComputedStyle(p);}catch(e){}"
                + "if(cs&&(cs.display==='none'||cs.visibility==='hidden'))return false;"
                + "p=p.parentElement;}return true;}"
                + "function limit(s,n){s=s||'';if(s.length>n)s=s.slice(0,n)+'...';return s;}"
                + "var lastKey='';"
                + "function check(){"
                + "var cards=document.querySelectorAll('[data-question-key],[data-plan-review-key]');var found=null;"
                + "for(var i=cards.length-1;i>=0;i--){var el=cards[i];if(!shown(el))continue;"
                + "var plan=el.hasAttribute('data-plan-review-key');var k=(plan?'plan:':'question:')+(el.getAttribute(plan?'data-plan-review-key':'data-question-key')||'');"
                + "if(k.length<8)continue;"
                + "found={key:k,title:plan?'需要你审批':'需要你操作',text:limit((el.innerText||'').trim(),1200)};break;}"
                + "if(!found){if(lastKey){lastKey='';try{window.DSHMobile.setPendingAction('','','');}catch(e){}}return;}"
                + "lastKey=found.key;"
                + "try{window.DSHMobile.setPendingAction(found.key,found.title,found.text||'请回到 DSH 查看需要你处理的问题');}catch(e){}"
                + "}"
                + "function schedule(){if(window.__dshActionScheduled)return;window.__dshActionScheduled=true;Promise.resolve().then(function(){window.__dshActionScheduled=false;check();});}"
                + "try{var mo=new MutationObserver(schedule);mo.observe(document.body,{subtree:true,childList:true,attributes:true,attributeFilter:['data-question-key','data-plan-review-key','aria-hidden','hidden']});window.__dshActionMO=mo;setInterval(schedule,1500);}catch(e){}"
                + "check();"
                + "})();";
        try { v.evaluateJavascript(js, null); } catch (Throwable t) {}
    }

    void updateActiveSession(String id) {
        String v = id == null ? "" : id.trim();
        if (v.length() > 160 || (!v.isEmpty() && !v.matches("[A-Za-z0-9._:-]+"))) v = "";
        boolean changed = !v.equals(activeSessionId);
        activeSessionId = v;
        try {
            File dst = new File(filesDir, "active-session.txt");
            File tmp = new File(filesDir, "active-session.txt.tmp");
            writeText(tmp, v + "\n");
            if (!tmp.renameTo(dst)) writeText(dst, v + "\n");
        } catch (Throwable t) {}
        if (changed) {
            dlog("active-session=" + v);
            bgPreviewLoadedSession = "";
            bgPreviewLoadedLive = "";
            bgPreviewLastMtime = -1L;
            if (resumed) {
                cancelSessionNotifications(v);
                actionNotifiedKey = "";
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        try { notifyPendingActionIfNeeded(); } catch (Throwable t) {}
                    }
                });
            }
        }
    }

    /** Native settings panel (phone permissions, Shizuku, battery, status, prompt, log, restart, update, about). */
    void openNativeSettings() {
        final String[] items = new String[]{
                "手机权限与授权（打开系统应用设置）",
                "请求 Shizuku 授权（手机 shell / Termux）",
                "后台保活：关闭电池优化",
                "能力与连接状态",
                "系统提示词（查看；可在对话里修改）",
                "查看引擎日志",
                "重启引擎",
                "检查官方更新",
                "关于 DSH Mobile",
                "申请权限：本地网络 / 通知"
        };
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("DSH Mobile 设置");
        b.setItems(items, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) {
                switch (which) {
                    case 0: openAppDetails(); break;
                    case 1: requestShizukuFromPanel(); break;
                    case 2: requestIgnoreBatteryOptimizations(); break;
                    case 3: showCapabilityStatus(); break;
                    case 4: showSystemPromptInfo(); break;
                    case 5: showEngineLog(); break;
                    case 6: restartEngine(); Toast.makeText(MainActivity.this, "正在重启引擎…", Toast.LENGTH_SHORT).show(); break;
                    case 7: checkOfficialUpdates(); break;
                    case 8: showAbout(); break;
                    case 9: requestRuntimePermissions(true); break;
                }
            }
        });
        b.show();
    }

    void openAppDetails() {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) { Toast.makeText(this, "无法打开系统设置：" + t, Toast.LENGTH_SHORT).show(); }
    }

    void requestShizukuFromPanel() {
        try {
            if (deviceBridge != null) {
                String r = deviceBridge.requestShizuku();
                Toast.makeText(this, "已请求 Shizuku 授权，请在弹窗中允许：" + r, Toast.LENGTH_LONG).show();
            }
        } catch (Throwable t) { Toast.makeText(this, "请求失败：" + t, Toast.LENGTH_SHORT).show(); }
    }

    void requestIgnoreBatteryOptimizations() {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            try { openAppDetails(); } catch (Throwable t2) {}
        }
    }

    void showCapabilityStatus() {
        StringBuilder sb = new StringBuilder();
        String sh = "{}";
        try { if (deviceBridge != null) sh = deviceBridge.shizukuStatusJson(); } catch (Throwable t) {}
        sb.append("Shizuku: ").append(sh).append("\n");
        sb.append("设备桥 HTTP: http://127.0.0.1:38472/（令牌 files/device-bridge.token）\n");
        sb.append("引擎端口: ").append(PORT).append("；引擎 PID: ").append(engine != null ? pidOf(engine) : -1).append("\n");
        sb.append("ADB 无线通道: mcp-adb 工具（adb_shell / adb_input 等，保持无线调试开启）\n");
        sb.append("Termux: 通过本地 ADB 通道 run-as com.termux 调用（Shizuku 仅兜底）\n");
        sb.append("相机/相册: 对话输入框附件按钮→拍照（可连续多张）/多选文件\n");
        sb.append("系统提示词: 对话中说“把系统提示词改成…”即可（工具 set_system_prompt）");
        new AlertDialog.Builder(this).setTitle("能力与连接状态").setMessage(sb.toString()).setPositiveButton("确定", null).show();
    }

    void showSystemPromptInfo() {
        String text = "（读取失败）";
        try {
            File p = new File(new File(new File(filesDir, "dsh-home"), "profiles/web"), "cordis.patch.yml");
            String s = new String(Files.readAllBytes(p.toPath()), StandardCharsets.UTF_8);
            int i = s.indexOf("personaPrefix:");
            if (i >= 0) {
                int lineEnd = s.indexOf('\n', i);
                int j = s.indexOf('|', i);
                int start = (j >= 0 && j < lineEnd + 2) ? s.indexOf('\n', j) + 1 : lineEnd + 1;
                String[] lines = s.substring(start).split("\n");
                StringBuilder sb = new StringBuilder();
                for (int k = 0; k < lines.length; k++) {
                    String ln = lines[k];
                    if (ln.trim().isEmpty()) { sb.append("\n"); continue; }
                    if (!ln.startsWith("      ")) break;
                    sb.append(ln.substring(6)).append("\n");
                }
                text = sb.toString().trim();
            }
        } catch (Throwable t) { text = "读取失败: " + t; }
        if (text.length() > 4000) text = text.substring(0, 4000) + "…";
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("当前系统提示词（personaPrefix）");
        b.setMessage(text);
        b.setPositiveButton("确定", null);
        b.setNeutralButton("在对话里修改", new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                Toast.makeText(MainActivity.this, "在聊天里说：把系统提示词改成……（智能体会调用 set_system_prompt 修改）", Toast.LENGTH_LONG).show();
            }
        });
        b.show();
    }

    void showEngineLog() {
        String log = tail(logFile(this), 120);
        new AlertDialog.Builder(this).setTitle("引擎日志（最近 120 行）").setMessage(log).setPositiveButton("确定", null).show();
    }

    void checkOfficialUpdates() {
        Toast.makeText(this, "正在检查官方更新…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() { @Override public void run() {
            String msg;
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new URL("https://registry.npmjs.org/-/package/@deepseek-ai~dsh/dist-tags").openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                InputStream in = c.getInputStream();
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                in.close();
                msg = "npm @deepseek-ai/dsh dist-tags:\n" + bo.toString("UTF-8");
            } catch (Throwable t) { msg = "检查失败：" + t; }
            final String fm = msg;
            new Handler(Looper.getMainLooper()).post(new Runnable() { @Override public void run() {
                new AlertDialog.Builder(MainActivity.this).setTitle("官方更新").setMessage(fm).setPositiveButton("确定", null).show();
            } });
        } }).start();
    }

    void showAbout() {
        String about = "DSH Mobile 1.0.0\n"
                + "包名: " + getPackageName() + "\n"
                + "内置官方引擎: @deepseek-ai/dsh 0.3.0-rc.5（完整官方插件集）\n"
                + "界面: DeepSeek Harness 官方 Web UI（手机竖屏自适应；平板/横屏自动桌面布局）\n"
                + "引擎: 本地 127.0.0.1:38471 + 内置 WebView\n"
                + "设备桥: 本地 127.0.0.1:38472（令牌保护）\n"
                + "工具: MCP adb（本地 ADB，优先）+ MCP device（ADB/Termux/提示词/重启/日志；Shizuku 仅兜底）+ memory + thinking\n"
                + "数据: files/dsh-home（AGENTS / skills / memory / sessions 已从旧 DSH 迁移）";
        new AlertDialog.Builder(this).setTitle("关于 DSH Mobile").setMessage(about).setPositiveButton("确定", null).show();
    }

    /** The web client opens its login popup with window.open(about:blank) then popup.location.replace(url);
     *  Chromium blocks that cross-origin navigation once the client clears popup.opener. So the page's
     *  window.open is replaced with a bridge-backed proxy that hands the URL to the native login dialog. */
    void injectWindowOpen(WebView v) {
        if (v == null) return;
        String js = "(function(){if(window.__dshOpenWrapped)return;window.__dshOpenWrapped=true;"
                + "window.open=function(u,n,f){var s=String(u||'');"
                + "if(s.indexOf('http')===0){try{window.DSHMobile.openLogin(s)}catch(e){}}"
                + "var loc={replace:function(x){try{window.DSHMobile.openLogin(String(x))}catch(e){}},assign:function(x){try{window.DSHMobile.openLogin(String(x))}catch(e){}}};"
                + "return {opener:null,closed:false,location:loc,close:function(){try{window.DSHMobile.closeLogin()}catch(e){}}};};"
                + "})()";
        v.evaluateJavascript(js, null);
    }

    /** Export dsh-home (AGENTS/skills/memory/sessions/profiles...) as a zip into shared Download. */
    void backupDataZip() {
        Toast.makeText(this, "正在备份数据（zip）…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override public void run() {
                String msg;
                try {
                    String ts = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(new java.util.Date());
                    String name = "DSH-Mobile-backup-" + ts + ".zip";
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                    v.put(MediaStore.Downloads.MIME_TYPE, "application/zip");
                    v.put(MediaStore.Downloads.RELATIVE_PATH, "Download");
                    Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (uri == null) throw new Exception("MediaStore insert failed");
                    OutputStream os = getContentResolver().openOutputStream(uri);
                    ZipOutputStream zos = new ZipOutputStream(os);
                    int[] count = new int[]{0};
                    zipDir(zos, new File(filesDir, "dsh-home"), "", count);
                    zos.close();
                    msg = "已导出备份到 Download/" + name + "（" + count[0] + " 个文件；不含账号凭据与 node_modules）";
                } catch (Throwable t) { msg = "备份失败：" + t; }
                final String fm = msg;
                runOnUiThread(new Runnable() { @Override public void run() { Toast.makeText(MainActivity.this, fm, Toast.LENGTH_LONG).show(); } });
            }
        }, "dsh-backup").start();
    }

    /** Import a DSH Mobile backup zip (exported by backupDataZip) back into dsh-home. */
    void importBackupZip(final Uri uri) {
        if (uri == null) return;
        Toast.makeText(this, "正在导入备份…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    File dsh = new File(filesDir, "dsh-home");
                    String root = dsh.getCanonicalPath() + File.separator;
                    ZipInputStream zis = new ZipInputStream(getContentResolver().openInputStream(uri));
                    byte[] buf = new byte[32768];
                    ZipEntry e;
                    int count = 0;
                    while ((e = zis.getNextEntry()) != null) {
                        String name = e.getName();
                        if (name == null || name.isEmpty() || name.startsWith("/") || name.contains("..")) continue;
                        if (name.equals("node_modules") || name.contains("/node_modules/") || name.startsWith("node_modules/")) continue;
                        if (name.startsWith(".credentials") || name.startsWith("llm-deepseek")) continue;
                        File out = new File(dsh, name);
                        if (!out.getCanonicalPath().startsWith(root)) continue;
                        if (e.isDirectory()) { out.mkdirs(); continue; }
                        File parent = out.getParentFile();
                        if (parent != null) parent.mkdirs();
                        FileOutputStream fos = new FileOutputStream(out);
                        int n;
                        while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                        fos.close();
                        count++;
                    }
                    zis.close();
                    final String fmsg = "已导入 " + count + " 个文件，正在重启引擎…";
                    runOnUiThread(new Runnable() { @Override public void run() {
                        Toast.makeText(MainActivity.this, fmsg, Toast.LENGTH_LONG).show();
                        restartEngine();
                    } });
                } catch (Throwable t) {
                    final String fm = "导入失败：" + t;
                    runOnUiThread(new Runnable() { @Override public void run() { Toast.makeText(MainActivity.this, fm, Toast.LENGTH_LONG).show(); } });
                }
            }
        }, "dsh-import").start();
    }

    static void zipDir(ZipOutputStream zos, File dir, String prefix, int[] count) throws Exception {
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            String name = f.getName();
            if (name.startsWith(".credentials") || name.startsWith(".anonymous") || name.equals("node_modules") || name.equals("cache") || name.equals("logs") || name.equals("llm-deepseek") || name.startsWith("cordis.patch.yml.bak")) continue;
            if (f.isDirectory()) {
                zipDir(zos, f, prefix + name + "/", count);
            } else {
                if (f.length() > 30L * 1024 * 1024) continue;
                zos.putNextEntry(new ZipEntry(prefix + name));
                FileInputStream in = new FileInputStream(f);
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
                in.close();
                zos.closeEntry();
                count[0]++;
            }
        }
    }

    void exportConfigFile() {
        new Thread(new Runnable() { @Override public void run() {
            String msg;
            try {
                File f = new File(new File(new File(filesDir, "dsh-home"), "profiles/web"), "cordis.patch.yml");
                byte[] data = Files.readAllBytes(f.toPath());
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, "cordis.patch.yml");
                v.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
                v.put(MediaStore.Downloads.RELATIVE_PATH, "Download/DSH-Mobile-config");
                Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) throw new Exception("MediaStore insert failed");
                OutputStream os = getContentResolver().openOutputStream(uri);
                os.write(data);
                os.close();
                msg = "已导出到 Download/DSH-Mobile-config/cordis.patch.yml（可在文件管理器打开编辑，改完用「配置文件→导入」）";
            } catch (Throwable t) { msg = "导出失败：" + t; }
            final String fm = msg;
            runOnUiThread(new Runnable() { @Override public void run() { Toast.makeText(MainActivity.this, fm, Toast.LENGTH_LONG).show(); } });
        } }, "dsh-export-cfg").start();
    }

    void importConfigFile(final Uri uri) {
        new Thread(new Runnable() { @Override public void run() {
            String msg;
            try {
                InputStream in = getContentResolver().openInputStream(uri);
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                in.close();
                byte[] data = bo.toByteArray();
                if (data.length == 0) throw new Exception("文件为空");
                File f = new File(new File(new File(filesDir, "dsh-home"), "profiles/web"), "cordis.patch.yml");
                try { Files.write(java.nio.file.Paths.get(f.getPath() + ".bak." + System.currentTimeMillis()), Files.readAllBytes(f.toPath())); } catch (Throwable t) {}
                OutputStream os = new FileOutputStream(f);
                os.write(data);
                os.close();
                msg = "已导入配置并重启引擎…";
                final String fm = msg;
                runOnUiThread(new Runnable() { @Override public void run() {
                    Toast.makeText(MainActivity.this, fm, Toast.LENGTH_LONG).show();
                    restartEngine();
                } });
            } catch (Throwable t) {
                final String fm = "导入失败：" + t;
                runOnUiThread(new Runnable() { @Override public void run() { Toast.makeText(MainActivity.this, fm, Toast.LENGTH_LONG).show(); } });
            }
        } }, "dsh-import-cfg").start();
    }

    String engineCheckReport() {
        StringBuilder sb = new StringBuilder();
        File engineDir = new File(filesDir, "engine");
        File dshPkg = new File(engineDir, "node_modules/@deepseek-ai/dsh/package.json");
        File binJs = new File(engineDir, "node_modules/@deepseek-ai/dsh/lib/bin.js");
        File nm = new File(engineDir, "node_modules");
        String[] top = nm.list();
        sb.append("引擎目录: ").append(engineDir.exists() ? "存在" : "缺失").append("\n");
        sb.append("核心包 @deepseek-ai/dsh: ").append(dshPkg.exists() ? "正常" : "缺失").append("\n");
        sb.append("入口 bin.js: ").append(binJs.exists() ? "正常" : "缺失").append("\n");
        sb.append("node_modules 顶层条目: ").append(top != null ? top.length : 0).append("\n");
        sb.append("引擎版本: ");
        try {
            File vf = new File(engineDir, "engine-version.txt");
            sb.append(vf.exists() ? new String(Files.readAllBytes(vf.toPath()), StandardCharsets.UTF_8).trim() : "(无)");
        } catch (Throwable t) { sb.append("?"); }
        sb.append("\nNode 运行时: ").append(new File(nativeDir, "libnodejs.so").exists() ? "libnodejs.so（Termux Node 24.24）" : "libdshnode.so");
        sb.append("\n引擎进程: ").append(engineAlive ? (engine != null ? ("运行中 PID " + pidOf(engine)) : "运行中（复用已有引擎）") : "未运行");
        sb.append("\n\n若异常可用「重新解压引擎」从 APK 内置官方引擎修复（保留 dsh-home 数据）。");
        return sb.toString();
    }

    void repairEngineFromApk() {
        setStatus("正在重新解压官方引擎（约 30-60 秒）…");
        final int gen = nextEngineGeneration();
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                EngineService.restarting = true;
                try {
                    engineStopping = true;
                    killEngineProcesses();
                    waitPortClosed(6000);
                    if (gen != engineGeneration) return;
                    File engineDir = new File(filesDir, "engine");
                    deleteTree(engineDir);
                    unzip(getAssets().open("engine.zip"), engineDir);
                    writeText(new File(engineDir, ".extracted"), "1");
                    try { logFile(MainActivity.this).delete(); } catch (Throwable x) {}
                    engineStopping = false;
                    autoRestarts = 0;
                    clearRestartFlagWhenReady();
                    runEngine(gen);
                    runOnUiThread(new Runnable() { @Override public void run() {
                        Toast.makeText(MainActivity.this, "引擎已重新解压并重启", Toast.LENGTH_SHORT).show();
                    } });
                } catch (Throwable ex) {
                    if (gen == engineGeneration) {
                        engineStopping = false;
                        EngineService.restarting = false;
                        setStatus("引擎修复失败：" + ex);
                    }
                }
            }
        }, "dsh-repair");
        t.setDaemon(true);
        t.start();
    }

    /** Inject AI-added quick buttons (files/ui-buttons.json) into the official web page. */
    void applyAiButtons() {
        if (web == null) return;
        String json = "[]";
        try {
            File f = new File(filesDir, "ui-buttons.json");
            if (f.exists()) {
                String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim();
                if (s.startsWith("[")) json = s;
            }
        } catch (Throwable t) {}
        final String js = "(function(){try{var btns=" + json + ";var old=document.getElementById('dshm-ai-buttons');"
                + "if(old&&old.parentNode)old.parentNode.removeChild(old);if(!btns||!btns.length)return;"
                + "var wrap=document.createElement('div');wrap.id='dshm-ai-buttons';"
                + "wrap.style.cssText='position:fixed;left:6px;top:140px;z-index:99999;display:flex;flex-direction:column;gap:6px;max-width:46vw;';"
                + "btns.forEach(function(b){var el=document.createElement('button');el.textContent=b.label;"
                + "el.style.cssText='background:rgba(31,111,235,0.92);color:#fff;border:0;border-radius:14px;padding:6px 10px;font-size:12px;box-shadow:0 2px 6px rgba(0,0,0,.25);text-align:left;';"
                + "el.onclick=function(){try{if(b.type==='url'){window.open(b.action,'_blank');}else if(b.type==='settings'){window.DSHMobile.openSettings();}else{eval(b.action);}}catch(e){}};"
                + "wrap.appendChild(el);});document.body.appendChild(wrap);}catch(e){}})()";
        final String j = js;
        runOnUiThread(new Runnable() { @Override public void run() { web.evaluateJavascript(j, null); } });
    }

    /** Mode picker: scrollable list of built-in + custom session modes. */
    void showModePicker() {
        try {
            final List<String> labels = new ArrayList<String>();
            final List<String> ids = new ArrayList<String>();
            final List<String> names = new ArrayList<String>();
            final List<String> prompts = new ArrayList<String>();
            String cur = "default";
            try { cur = getSharedPreferences("dsh_mobile", MODE_PRIVATE).getString("mode_current", "default"); } catch (Throwable t) {}
            String[][] bi = new String[][]{
                    {"default", "默认", ""},
                    {"phone", "手机操作", "Focus on getting things done on this phone with the device tools: settings, apps, notifications, messages, files, media and operating other apps on screen. Prefer doing the task over explaining how to do it, and keep the user informed in one line per step."},
                    {"code", "编程", "You are a programming assistant. Work in your private home folder with the shell and file tools: write, run and debug code and scripts, and explain briefly. The shell is Android's /system/bin/sh with toybox; there is no root and often no compilers or interpreters, so check what exists (e.g. command -v python3) before relying on it. Show code in fenced blocks."},
                    {"chat", "只聊天", "This is a chat conversation: answer from your own knowledge, and use web search or web fetch when current or external information would help. You cannot act on the phone, read its data or run commands here."}};
            for (String[] m : bi) {
                ids.add(m[0]); names.add(m[1]); prompts.add(m[2]);
                labels.add(m[1] + (m[0].equals(cur) ? "   ▶ 当前" : ""));
            }
            try {
                File f = new File(filesDir, "session-modes.json");
                if (f.exists()) {
                    JSONArray arr = new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.getJSONObject(i);
                        String id = o.optString("id"); String nm = o.optString("name", ""); String pm = o.optString("prompt", "");
                        ids.add(id); names.add(nm); prompts.add(pm);
                        labels.add((nm.isEmpty() ? "（未命名）" : nm) + "（自定义）" + (id.equals(cur) ? "   ▶ 当前" : ""));
                    }
                }
            } catch (Throwable t) {}
            labels.add("管理会话模式…（新建 / 编辑 / 删除）");
            labels.add("官方模式（标准 / 聊天 / PTC / 极简 / 创造）…");
            final ListView lv = new ListView(this);
            lv.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels));
            final AlertDialog dlg = new AlertDialog.Builder(this).setTitle("选择会话模式").setView(lv).setNegativeButton("关闭", null).create();
            lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                @Override public void onItemClick(AdapterView<?> parent, View view, int pos, long id) {
                    try {
                        if (pos < ids.size()) {
                            applyModeLive(ids.get(pos), names.get(pos), prompts.get(pos));
                        } else if (pos == ids.size()) {
                            startActivity(new Intent(MainActivity.this, SettingPageActivity.class).putExtra("page", "mode"));
                        } else {
                            openOfficialModeMenu();
                        }
                        dlg.dismiss();
                    } catch (Throwable t) {}
                }
            });
            dlg.show();
        } catch (Throwable t) { dlog("showModePicker err " + t); }
    }

    void openOfficialModeMenu() {
        if (web == null) return;
        String js = "(function(){try{var mbs=document.querySelectorAll('button[data-dshm-mode-btn]');for(var k=0;k<mbs.length;k++){if(mbs[k].getClientRects().length){mbs[k].click();return;}}if(mbs.length){mbs[0].click();return;}var els=document.querySelectorAll('button,[role=button]');for(var i=0;i<els.length;i++){var s=(els[i].innerText||els[i].textContent||'').trim();if(/^(标准模式|聊天模式|PTC 模式|极简模式|创造模式)$/.test(s)){els[i].click();return;}}for(var j=0;j<els.length;j++){var s2=(els[j].innerText||els[j].textContent||'').trim();if(s2.indexOf('模式')>=0&&s2.length<=12){els[j].click();return;}}}catch(e){}})()";
        runOnUiThread(new Runnable() { @Override public void run() { try { web.evaluateJavascript(js, null); } catch (Throwable t) {} } });
    }

    String removeModeBlock(String t) {
        try {
            int s = t.indexOf("<!--DSH_MODE-->");
            int e = t.indexOf("<!--/DSH_MODE-->");
            if (s >= 0 && e > s) {
                int ee = e + "<!--/DSH_MODE-->".length();
                t = (t.substring(0, s) + t.substring(ee)).trim();
            }
        } catch (Throwable th) {}
        return t;
    }
    String readPrefixText() {
        try {
            File p = new File(new File(new File(filesDir, "dsh-home"), "profiles/web"), "cordis.patch.yml");
            String s = new String(Files.readAllBytes(p.toPath()), StandardCharsets.UTF_8);
            String[] lines = s.split("\n", -1);
            int idx = -1;
            for (int i = 0; i < lines.length; i++) {
                if (lines[i].trim().startsWith("personaPrefix:")) { idx = i; break; }
            }
            if (idx < 0) return "";
            boolean folded = lines[idx].trim().indexOf('>') >= 0;
            int base = 0;
            while (base < lines[idx].length() && lines[idx].charAt(base) == ' ') base++;
            int end = idx + 1;
            while (end < lines.length) {
                String ln = lines[end];
                if (ln.trim().isEmpty()) { end++; continue; }
                int ind = 0;
                while (ind < ln.length() && ln.charAt(ind) == ' ') ind++;
                if (ind <= base) break;
                end++;
            }
            int indent = -1;
            for (int i = idx + 1; i < end; i++) {
                String ln = lines[i];
                if (ln.trim().isEmpty()) continue;
                int ind = 0;
                while (ind < ln.length() && ln.charAt(ind) == ' ') ind++;
                indent = ind;
                break;
            }
            if (indent < 0) return "";
            StringBuilder raw = new StringBuilder();
            if (folded) {
                boolean any = false;
                int pendingBlank = 0;
                for (int i = idx + 1; i < end; i++) {
                    String ln = lines[i];
                    String content = ln.trim().isEmpty() ? "" : (ln.length() >= indent ? ln.substring(indent) : ln.trim());
                    if (content.isEmpty()) { pendingBlank++; continue; }
                    if (any) {
                        if (pendingBlank > 0) {
                            for (int b = 0; b < pendingBlank; b++) raw.append('\n');
                        } else raw.append(' ');
                    }
                    raw.append(content);
                    any = true;
                    pendingBlank = 0;
                }
            } else {
                for (int i = idx + 1; i < end; i++) {
                    String ln = lines[i];
                    String content = ln.trim().isEmpty() ? "" : (ln.length() >= indent ? ln.substring(indent) : ln.trim());
                    if (raw.length() > 0) raw.append("\n");
                    raw.append(content);
                }
            }
            return raw.toString().trim();
        } catch (Throwable t) { return ""; }
    }
    String writePrefixText(String text) {
        try {
            File p = new File(new File(new File(filesDir, "dsh-home"), "profiles/web"), "cordis.patch.yml");
            String s = new String(Files.readAllBytes(p.toPath()), StandardCharsets.UTF_8);
            Files.write(java.nio.file.Paths.get(p.getPath() + ".bak." + System.currentTimeMillis()), s.getBytes(StandardCharsets.UTF_8));
            String[] lines = s.split("\n", -1);
            int idx = -1;
            for (int i = 0; i < lines.length; i++) { if (lines[i].trim().startsWith("personaPrefix:")) { idx = i; break; } }
            if (idx < 0) return "未找到 personaPrefix 行";
            int base = 0;
            while (base < lines[idx].length() && lines[idx].charAt(base) == ' ') base++;
            int end = idx + 1;
            while (end < lines.length) {
                String ln = lines[end];
                if (ln.trim().isEmpty()) { end++; continue; }
                int ind = 0;
                while (ind < ln.length() && ln.charAt(ind) == ' ') ind++;
                if (ind <= base) break;
                end++;
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < idx; i++) sb.append(lines[i]).append("\n");
            sb.append("    personaPrefix: |-\n");
            String[] tls = text.split("\n", -1);
            for (int i = 0; i < tls.length; i++) sb.append(tls[i].isEmpty() ? "" : "      " + tls[i]).append("\n");
            for (int i = end; i < lines.length; i++) { sb.append(lines[i]); if (i < lines.length - 1) sb.append("\n"); }
            Files.write(p.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
            return null;
        } catch (Throwable t) { return String.valueOf(t); }
    }
    /** Call one engine gateway RPC (same envelope as the official web client). Runs on a worker thread. */
    JSONObject engineRpc(String method, JSONObject args) throws Exception {
        String url = readText(new File(filesDir, "engine-url.txt"));
        if (url == null) url = "";
        url = url.trim();
        if (!url.startsWith("http://") && !url.startsWith("https://")) throw new Exception("引擎未就绪");
        URL u = new URL(url);
        String origin = u.getProtocol() + "://" + u.getHost() + ":" + u.getPort();
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(4000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", "DSH Mobile");
        c.getResponseCode();
        String cookie = null;
        Map<String, List<String>> headers = c.getHeaderFields();
        if (headers != null) {
            for (Map.Entry<String, List<String>> e : headers.entrySet()) {
                if (e.getKey() == null || !e.getKey().equalsIgnoreCase("Set-Cookie") || e.getValue() == null) continue;
                for (String v : e.getValue()) {
                    if (v == null) continue;
                    int semi = v.indexOf(';');
                    String pair = semi > 0 ? v.substring(0, semi) : v;
                    if (pair.isEmpty()) continue;
                    cookie = cookie == null ? pair : cookie + "; " + pair;
                }
            }
        }
        c.disconnect();
        HttpURLConnection p = (HttpURLConnection) new URL(origin + "/api/" + method).openConnection();
        p.setConnectTimeout(5000);
        p.setReadTimeout(20000);
        p.setRequestMethod("POST");
        p.setDoOutput(true);
        p.setRequestProperty("Content-Type", "application/json");
        p.setRequestProperty("User-Agent", "DSH Mobile");
        if (cookie != null) p.setRequestProperty("Cookie", cookie);
        JSONObject env = new JSONObject();
        env.put("type", "client-request");
        env.put("rpcId", UUID.randomUUID().toString());
        env.put("method", method);
        env.put("payload", new JSONObject().put("args", args == null ? new JSONObject() : args));
        byte[] body = env.toString().getBytes(StandardCharsets.UTF_8);
        p.setFixedLengthStreamingMode(body.length);
        OutputStream os = p.getOutputStream();
        os.write(body);
        os.close();
        int code = p.getResponseCode();
        InputStream in = code >= 400 ? p.getErrorStream() : p.getInputStream();
        StringBuilder sb = new StringBuilder();
        if (in != null) {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
        }
        p.disconnect();
        if (code >= 400) throw new Exception("HTTP " + code);
        JSONObject resp = new JSONObject(sb.toString());
        JSONObject result = resp.optJSONObject("result");
        if (result == null || !result.optBoolean("ok", false)) {
            String msg = "引擎拒绝";
            if (result != null) {
                JSONObject e = result.optJSONObject("error");
                if (e != null) msg = e.optString("message", msg);
            }
            throw new Exception(msg);
        }
        Object value = result.opt("value");
        return value instanceof JSONObject ? (JSONObject) value : new JSONObject();
    }

    JSONObject systemPromptNamespace() throws Exception {
        JSONObject v = engineRpc("settings/describe", new JSONObject());
        JSONArray arr = v.optJSONArray("namespaces");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject n = arr.optJSONObject(i);
                if (n != null && "system-prompt".equals(n.optString("ns"))) return n;
            }
        }
        throw new Exception("未找到 system-prompt 配置");
    }

    /** Apply the mode prompt to the running engine through settings/mutate; only restart if that really fails. */
    void applyModeLive(final String id, final String name, final String prompt) {
        final String modeId = (id == null || id.isEmpty()) ? "default" : id;
        try { getSharedPreferences("dsh_mobile", MODE_PRIVATE).edit().putString("mode_current", modeId).commit(); } catch (Throwable t) {}
        Thread t = new Thread(new Runnable() { @Override public void run() {
            boolean live = false;
            for (int attempt = 0; attempt < 2 && !live; attempt++) {
                try {
                    JSONObject ns = systemPromptNamespace();
                    JSONObject val = ns.optJSONObject("value");
                    String cur = val == null ? "" : val.optString("personaPrefix", "");
                    String target = removeModeBlock(cur);
                    if (prompt != null && prompt.trim().length() > 0) {
                        target = target + "\n\n<!--DSH_MODE-->\n【会话模式：" + name + "】\n" + prompt.trim() + "\n<!--/DSH_MODE-->";
                    }
                    if (!target.equals(cur)) {
                        JSONArray ops = new JSONArray();
                        JSONObject op = new JSONObject();
                        op.put("op", "set");
                        op.put("path", new JSONArray().put("personaPrefix"));
                        op.put("value", target);
                        ops.put(op);
                        JSONObject args = new JSONObject();
                        args.put("ns", "system-prompt");
                        args.put("ops", ops);
                        args.put("expectedRevision", ns.optLong("revision", 0));
                        engineRpc("settings/mutate", args);
                    }
                    live = true;
                } catch (Throwable x) {
                    if (attempt == 1) dlog("mode hot apply failed: " + x);
                }
            }
            if (!live) {
                try { applyModeFallback(modeId, name, prompt); } catch (Throwable y) { dlog("mode fallback failed: " + y); }
                runOnUiThread(new Runnable() { @Override public void run() {
                    try { Toast.makeText(MainActivity.this, "模式即时生效失败，正在重启引擎…", Toast.LENGTH_LONG).show(); } catch (Throwable z) {}
                } });
            } else {
                runOnUiThread(new Runnable() { @Override public void run() {
                    try { Toast.makeText(MainActivity.this, "已切换模式：" + name + "（即时生效）", Toast.LENGTH_SHORT).show(); } catch (Throwable z) {}
                } });
            }
        } }, "dsh-mode-live");
        t.setDaemon(true);
        t.start();
    }

    /** Old path: write the profile and restart the engine. Only used when the live settings RPC is unavailable. */
    void applyModeFallback(String id, String name, String prompt) {
        String t = readPrefixText();
        t = removeModeBlock(t);
        if (prompt != null && prompt.trim().length() > 0) {
            t = t + "\n\n<!--DSH_MODE-->\n【会话模式：" + name + "】\n" + prompt.trim() + "\n<!--/DSH_MODE-->";
        }
        writePrefixText(t);
        try { getSharedPreferences("dsh_mobile", MODE_PRIVATE).edit().putString("mode_current", id == null ? "default" : id).commit(); } catch (Throwable t2) {}
        restartEngine();
    }

    /** Friendly name of the App-level session mode; empty when the default mode is active. */
    String currentModeLabel() {
        try {
            String id = getSharedPreferences("dsh_mobile", MODE_PRIVATE).getString("mode_current", "default");
            if (id == null || id.isEmpty() || "default".equals(id)) return "";
            if ("phone".equals(id)) return "手机操作";
            if ("code".equals(id)) return "编程";
            if ("chat".equals(id)) return "只聊天";
            File f = new File(filesDir, "session-modes.json");
            if (f.exists()) {
                JSONArray arr = new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    if (id.equals(o.optString("id"))) {
                        String nm = o.optString("name", "").trim();
                        return nm.isEmpty() ? "自定义模式" : nm;
                    }
                }
            }
        } catch (Throwable t) {}
        return "";
    }

    /** Show an http(s) web page inside the app (instead of leaving for the browser). */
    void showWebPage(final String url) {
        if (url == null || !url.startsWith("http")) return;
        runOnUiThread(new Runnable() {
            @Override public void run() {
                try {
                    if (webDialog == null || webDialogView == null) {
                        final WebView wv = new WebView(MainActivity.this);
                        WebSettings wsx = wv.getSettings();
                        wsx.setJavaScriptEnabled(true);
                        wsx.setDomStorageEnabled(true);
                        wsx.setDatabaseEnabled(true);
                        wsx.setSupportMultipleWindows(false);
                        wsx.setJavaScriptCanOpenWindowsAutomatically(true);
                        wv.setBackgroundColor(themeColor(0xFFFFFFFF, 0xFF151517));
                        wv.setWebViewClient(new WebViewClient() {
                            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                                Uri u = req.getUrl();
                                String sc = u.getScheme();
                                if ("http".equals(sc) || "https".equals(sc)) return false;
                                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Throwable t) {}
                                return true;
                            }
                            @Override public boolean shouldOverrideUrlLoading(WebView v, String u0) {
                                if (u0 != null && (u0.startsWith("http://") || u0.startsWith("https://"))) return false;
                                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u0))); } catch (Throwable t) {}
                                return true;
                            }
                        });
                                                LinearLayout lay = new LinearLayout(MainActivity.this);
                        lay.setOrientation(LinearLayout.VERTICAL);
                        lay.setBackgroundColor(themeColor(0xFFFFFFFF, 0xFF151517));
                        LinearLayout bar = new LinearLayout(MainActivity.this);
                        bar.setOrientation(LinearLayout.HORIZONTAL);
                        bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
                        bar.setBackgroundColor(themeColor(0xFFF7F8FA, 0xFF1F2228));
                        bar.setPadding(24, 18, 24, 18);
                        TextView backTv = new TextView(MainActivity.this);
                        backTv.setText("‹ 返回");
                        backTv.setTextSize(15);
                        backTv.setTextColor(themeColor(0xFF1F2328, 0xFFE6E8EC));
                        backTv.setPadding(0, 8, 28, 8);
                        backTv.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                            try { if (webDialogView != null && webDialogView.canGoBack()) webDialogView.goBack(); else if (webDialog != null) webDialog.dismiss(); } catch (Throwable t) {}
                        } });
                        bar.addView(backTv);
                        TextView titleTv = new TextView(MainActivity.this);
                        titleTv.setText("网页");
                        titleTv.setTextSize(15);
                        titleTv.setTextColor(themeColor(0xFF1F2328, 0xFFE6E8EC));
                        titleTv.setSingleLine(true);
                        titleTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                        bar.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                        TextView closeTv = new TextView(MainActivity.this);
                        closeTv.setText("✕");
                        closeTv.setTextSize(17);
                        closeTv.setTextColor(themeColor(0xFF1F2328, 0xFFE6E8EC));
                        closeTv.setPadding(28, 8, 0, 8);
                        closeTv.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { try { if (webDialog != null) webDialog.dismiss(); } catch (Throwable t) {} } });
                        bar.addView(closeTv);
                        lay.addView(bar);
                        lay.addView(wv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
                        webDialog = new Dialog(MainActivity.this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
                        webDialog.setContentView(lay);
                        final TextView ftv = titleTv;
                        wv.setWebChromeClient(new WebChromeClient() {
                            @Override public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                                try {
                                    if (resultMsg != null && resultMsg.obj instanceof WebView.WebViewTransport) {
                                        WebView inner = new WebView(MainActivity.this);
                                        inner.getSettings().setJavaScriptEnabled(true);
                                        inner.setWebViewClient(new WebViewClient() {
                                            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                                                Uri u = req.getUrl();
                                                String sc = u.getScheme();
                                                if ("http".equals(sc) || "https".equals(sc)) { if (webDialogView != null) webDialogView.loadUrl(u.toString()); return true; }
                                                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Throwable t) {}
                                                return true;
                                            }
                                        });
                                        WebView.WebViewTransport tr = (WebView.WebViewTransport) resultMsg.obj;
                                        tr.setWebView(inner);
                                        resultMsg.sendToTarget();
                                        return true;
                                    }
                                } catch (Throwable t) {}
                                return false;
                            }
                            @Override public void onReceivedTitle(WebView view, String title) {
                                try { if (title != null && title.length() > 0) ftv.setText(title); } catch (Throwable t) {}
                            }
                        });
                        webDialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
                            @Override public void onDismiss(DialogInterface d) { webDialog = null; webDialogView = null; }
                        });
                        webDialogView = wv;
                    }
                    webDialogView.loadUrl(url);
                    webDialog.show();
                } catch (Throwable t) { dlog("showWebPage failed: " + t); }
            }
        });
    }

    /** The web client opens platform.deepseek.com/dsh/authorize?... (client authorize page); the web login page
     *  (sign_in?variant=harness&authorize_id=...) shows the WeChat QR code right away, so prefer it. */
    String normalizeLoginUrl(String url) {
        try {
            if (url != null && url.contains("platform.deepseek.com/dsh/authorize")) {
                Uri qu = Uri.parse(url);
                String aid = qu.getQueryParameter("authorize_id");
                String theme = qu.getQueryParameter("theme");
                if (theme == null || theme.isEmpty()) theme = "light";
                if (aid != null && !aid.isEmpty()) {
                    return "https://platform.deepseek.com/sign_in?variant=harness&theme=" + theme + "&authorize_id=" + Uri.encode(aid);
                }
            }
        } catch (Throwable t) {}
        return url;
    }

    void showLoginPage(final String url) {
        final String u = normalizeLoginUrl(url);
        runOnUiThread(new Runnable() {
            @Override public void run() {
                try {
                    clearPlatformLoginCookies();
                    if (loginWeb == null) {
                        WebView popup = createLoginWebView();
                        if (popup != null) popup.loadUrl(u);
                    } else {
                        loginWeb.loadUrl(u);
                    }
                    dlog("showLoginPage " + u);
                } catch (Throwable t) { dlog("showLoginPage failed: " + t); }
            }
        });
    }

    /** Read the current login URL and the WeChat qrconnect URL from the login page DOM. */
    void refreshLoginInfo() {
        final WebView w = loginWeb;
        if (w == null) return;
        String js = "(function(){var res={url:location.href,qr:''};try{var a=[];"
                + "document.querySelectorAll('iframe').forEach(function(f){if(f.src)a.push(f.src)});"
                + "document.querySelectorAll('img').forEach(function(i){if(i.src)a.push(i.src)});"
                + "document.querySelectorAll('a').forEach(function(x){if(x.href)a.push(x.href)});"
                + "var h=document.documentElement.innerHTML||'';"
                + "h=h.split('&amp;').join('&').split(String.fromCharCode(92)+'u0026').join('&').split(String.fromCharCode(92)+'/').join('/');"
                + "var re=/https?://open[.]weixin[.]qq[.]com/connect/qrconnect[?][^\"'<> ]+/g;var mm;var guard=0;while((mm=re.exec(h))&&guard<6){a.unshift(mm[0]);guard++;}"
                + "for(var k=0;k<a.length;k++){var u=String(a[k]);if(u.indexOf('open.weixin.qq.com')>=0&&u.indexOf('qrconnect')>=0){res.qr=u;break}}"
                + "}catch(e){}return JSON.stringify(res)})()";
        w.evaluateJavascript(js, new ValueCallback<String>() {
            @Override public void onReceiveValue(String value) {
                try {
                    Object v = new JSONTokener(value).nextValue();
                    if (v instanceof String) {
                        JSONObject j = new JSONObject((String) v);
                        String u = j.optString("url", "");
                        if (u != null && u.startsWith("http")) loginPageUrl = u;
                        String q = j.optString("qr", "");
                        if (q != null && q.startsWith("http")) loginQrUrl = q;
                    }
                } catch (Throwable t) { Log.w(TAG, "login info parse: " + t); }
            }
        });
    }

    /** Switch the authorize page to the account login page and then to its WeChat QR panel; screenshot it to the gallery. */
    void saveLoginQrAndOpenWeChat() {
        final WebView w = loginWeb;
        if (w == null) { Toast.makeText(this, "登录窗口已关闭", Toast.LENGTH_SHORT).show(); return; }
        String js = "(function(){try{"
                + "var bodyT=(document.body.innerText||'');if(bodyT.indexOf('授权已完成')>=0||bodyT.indexOf('登录成功')>=0)return 'done';"
                + "var all=function(){return Array.prototype.slice.call(document.querySelectorAll('button,a,[role=button],div,span'))};"
                + "var clickBy=function(w2,maxLen){var els=all();for(var i=0;i<els.length;i++){var e=els[i];var t=(e.innerText||e.textContent||'').trim();if(t.length>0&&t.length<=maxLen){for(var k=0;k<w2.length;k++){if(t.indexOf(w2[k])>=0){try{e.click();return t}catch(_){}}}}}return ''};"
                + "var a=clickBy(['切换其他账号登录','切换其他账号','其他账号登录','切换'],20);"
                + "if(a){setTimeout(function(){clickBy(['切换账号登录','切换账号'],16)},1400);setTimeout(function(){clickBy(['微信','WeChat'],16)},3000);setTimeout(function(){clickBy(['微信','WeChat'],16)},4600);return 'switched:'+a;}"
                + "var b=clickBy(['微信','WeChat'],16);return b?('clicked:'+b):'none';"
                + "}catch(e){return 'err:'+e}})()";
        w.evaluateJavascript(js, new ValueCallback<String>() {
            @Override public void onReceiveValue(String v) {
                String vv = v == null ? "" : v;
                dlog("login-switch " + vv);
                if (vv.contains("done")) {
                    runOnUiThread(new Runnable() { @Override public void run() { dismissLoginDialog(); Toast.makeText(MainActivity.this, "已登录成功", Toast.LENGTH_SHORT).show(); } });
                    return;
                }
                new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                    @Override public void run() { captureLoginQrAndOpenWeChat(); }
                }, 6800);
            }
        });
    }

    /** Screenshot the login page (contains the WeChat QR code) into the gallery and open WeChat. */
    void captureLoginQrAndOpenWeChat() {
        final WebView w = loginWeb;
        if (w == null) return;
        try {
            int wd = w.getWidth(), hd = w.getHeight();
            if (wd <= 0 || hd <= 0) { Toast.makeText(this, "登录页还没加载完", Toast.LENGTH_SHORT).show(); return; }
            Bitmap bmp = Bitmap.createBitmap(wd, hd, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            w.draw(c);
            ContentValues v = new ContentValues();
            v.put(MediaStore.Images.Media.DISPLAY_NAME, "DSH-login-qr-" + System.currentTimeMillis() + ".png");
            v.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
            v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/DSH Mobile");
            Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new Exception("insert failed");
            OutputStream os = getContentResolver().openOutputStream(uri);
            bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
            os.flush();
            os.close();
            dlog("qr saved " + uri);
            Toast.makeText(this, "登录二维码截图已存到相册（Pictures/DSH Mobile）。请打开微信 → 扫一扫 → 右上角相册 → 选这张图完成登录", Toast.LENGTH_LONG).show();
            openWeChatScan();
        } catch (Throwable t) {
            dlog("qr save failed: " + t);
            Toast.makeText(this, "保存失败：" + t, Toast.LENGTH_LONG).show();
        }
    }

    void openWeChatScan() {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("weixin://scanqrcode"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            dlog("wechat scanqrcode ok");
            return;
        } catch (Throwable t) { dlog("scanqrcode failed: " + t); }
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage("com.tencent.mm");
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                dlog("wechat launched");
                Toast.makeText(this, "已打开微信：请点扫一扫 → 右上角相册 → 选刚保存的图片", Toast.LENGTH_LONG).show();
                return;
            }
        } catch (Throwable t) { dlog("wechat launch failed: " + t); }
        Toast.makeText(this, "没找到微信", Toast.LENGTH_SHORT).show();
    }

    /** Open the WeChat authorization link inside WeChat (businessWebview), then fall back to the QR screenshot flow. */
    void openLoginInWeChat() {
        final WebView w = loginWeb;
        if (w == null) { Toast.makeText(this, "登录窗口已关闭", Toast.LENGTH_SHORT).show(); return; }
        refreshLoginInfo();
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() { openLoginInWeChatNow(); }
        }, 900);
    }

    void openLoginInWeChatNow() {
        String qr = (loginQrUrl != null && loginQrUrl.startsWith("http")) ? loginQrUrl : null;
        if (qr == null) {
            Toast.makeText(this, "没找到微信授权链接，改用相册扫码方式…", Toast.LENGTH_SHORT).show();
            saveLoginQrAndOpenWeChat();
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("weixin://dl/businessWebview/link/?url=" + Uri.encode(qr)));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            dlog("wechat businessWebview ok");
            Toast.makeText(this, "已拉起微信授权页，请在微信里点「允许」；授权完成后回 App 会自动登录", Toast.LENGTH_LONG).show();
            return;
        } catch (Throwable t) { dlog("wechat businessWebview failed: " + t); }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(qr));
            i.setPackage("com.tencent.mm");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            dlog("wechat pkg qr ok");
            Toast.makeText(this, "已用微信打开授权链接，请在微信中确认授权", Toast.LENGTH_LONG).show();
            return;
        } catch (Throwable t) { dlog("wechat pkg qr failed: " + t); }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(qr));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            dlog("browser qr ok");
            Toast.makeText(this, "已打开微信授权链接（若跳到微信请直接确认）", Toast.LENGTH_LONG).show();
            return;
        } catch (Throwable t) { dlog("browser qr failed: " + t); }
        Toast.makeText(this, "改用相册扫码方式登录…", Toast.LENGTH_SHORT).show();
        saveLoginQrAndOpenWeChat();
    }

    void startCameraShot() {
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Images.Media.DISPLAY_NAME, "DSH_" + System.currentTimeMillis() + ".jpg");
            v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/DSH Mobile");
            Uri out = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
            if (out == null) { finishFileChoice(cameraUris.isEmpty() ? null : cameraUris.toArray(new Uri[0])); return; }
            currentCameraUri = out;
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, out);
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(i, REQ_CAMERA);
        } catch (Throwable t) {
            finishFileChoice(cameraUris.isEmpty() ? null : cameraUris.toArray(new Uri[0]));
        }
    }

    void promptMoreCamera() {
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("已拍摄 " + cameraUris.size() + " 张照片");
        b.setPositiveButton("继续拍下一张", new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int w) { startCameraShot(); } });
        b.setNeutralButton("完成并添加", new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int w) { finishFileChoice(cameraUris.toArray(new Uri[cameraUris.size()])); } });
        b.setNegativeButton("取消", new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int w) { finishFileChoice(null); } });
        b.setOnCancelListener(new DialogInterface.OnCancelListener() { @Override public void onCancel(DialogInterface d) { finishFileChoice(cameraUris.toArray(new Uri[cameraUris.size()])); } });
        b.show();
    }

    void startDocumentPicker() {
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            i.setType("*/*");
            startActivityForResult(Intent.createChooser(i, "选择文件"), REQ_FILE);
        } catch (Throwable t) { finishFileChoice(null); }
    }

    /** Multi-select system image picker (photo picker on Android 13+, GET_CONTENT fallback). */
    void startImagePicker() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                try {
                    Intent p = new Intent(MediaStore.ACTION_PICK_IMAGES);
                    p.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                    try { p.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, MediaStore.getPickImagesMaxLimit()); } catch (Throwable t2) {}
                    startActivityForResult(p, REQ_FILE);
                    return;
                } catch (Throwable t) {}
            }
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            startActivityForResult(Intent.createChooser(i, "选择图片"), REQ_FILE);
        } catch (Throwable t) { finishFileChoice(null); }
    }

    void setStatus(final String text) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (status == null) return;
                if (text == null || text.isEmpty()) { status.setVisibility(View.GONE); return; }
                boolean starting = text.startsWith("正在");
                if (starting && startShell != null && startShell.getVisibility() == View.VISIBLE) { status.setVisibility(View.GONE); return; }
                status.setVisibility(View.VISIBLE);
                status.setText(text);
            }
        });
    }

    /** Load the engine page once both the WebView and the rest of the startup UI are ready. */
    void loadEngineUrl(final String url) {
        if (url == null) return;
        final String u = url.trim();
        if (u.isEmpty()) return;
        synchronized (this) {
            if (!uiReady || web == null) {
                pendingEngineUrl = u;
                return;
            }
        }
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (web == null) {
                    synchronized (MainActivity.this) { pendingEngineUrl = u; }
                    return;
                }
                setStatus(null);
                try {
                    if (new File(filesDir, ".skip-webview-load").exists()) {
                        setStatus("引擎就绪（WebView 加载已禁用）:\n" + u);
                        return;
                    }
                    String target = u;
                    try {
                        Uri eu = Uri.parse(u);
                        String token = eu.getQueryParameter("token");
                        String clean = eu.buildUpon().clearQuery().fragment(null).build().toString();
                        if (clean.endsWith("?")) clean = clean.substring(0, clean.length() - 1);
                        if (token != null && !token.isEmpty()) {
                            String h = sha256Hex(token);
                            boolean same = h != null && h.equals(getSharedPreferences("dsh_mobile", MODE_PRIVATE).getString("engine_token_hash", ""));
                            String cookie = android.webkit.CookieManager.getInstance().getCookie(clean);
                            boolean hasCookie = cookie != null && cookie.length() > 0;
                            if (same && hasCookie) {
                                target = clean;
                            } else {
                                rememberEngineTokenHash(u);
                            }
                            dlog("engine auth load: " + (same && hasCookie ? "cookie-reuse" : "token") + " cookie=" + (hasCookie ? "yes" : "no") + " same=" + same);
                        }
                    } catch (Throwable t) {}
                    web.loadUrl(target);
                } catch (Throwable t) {}
            }
        });
    }

    void startEngineThread() {
        Thread t = new Thread(new Runnable() { @Override public void run() { runEngine(); } }, "dsh-engine");
        t.setDaemon(true);
        t.start();
    }

    /** Engine log lives in the app's external files dir when available so adb can read it for debugging. */
    static File logFile(MainActivity a) {
        File d = a.getExternalFilesDir(null);
        if (d == null) d = a.getFilesDir();
        d.mkdirs();
        return new File(d, "engine.log");
    }

    synchronized int nextEngineGeneration() {
        return ++engineGeneration;
    }

    /** Restart the engine process (called from the device bridge when the agent reloads config/plugins). */
    void restartEngine() {
        final int gen = nextEngineGeneration();
        setStatus("正在重启引擎…");
        engineStopping = true;
        Thread t = new Thread(new Runnable() { @Override public void run() {
            EngineService.restarting = true;
            try {
                killEngineProcesses();
                waitPortClosed(6000);
                if (gen != engineGeneration) return;
                try { engine = null; } catch (Throwable x) {}
                try { logFile(MainActivity.this).delete(); } catch (Throwable x) {}
                autoRestarts = 0;
                engineStopping = false;
                clearRestartFlagWhenReady();
                runEngine(gen);
            } catch (Throwable x) {
                if (gen == engineGeneration) {
                    engineStopping = false;
                    EngineService.restarting = false;
                    setStatus("重启引擎失败：" + x);
                }
            }
        } }, "dsh-restart");
        t.setDaemon(true);
        t.start();
    }

    /** Kill the local engine whether this Activity started it or EngineService did. */
    void killEngineProcesses() {
        try { if (engine != null) engine.destroy(); } catch (Throwable t) {}
        try {
            File[] ds = new File("/proc").listFiles();
            if (ds != null) for (File d : ds) {
                String n = d.getName();
                if (!n.matches("[0-9]+")) continue;
                int pid = Integer.parseInt(n);
                if (pid == android.os.Process.myPid()) continue;
                try {
                    String cmd = readText(new File(d, "cmdline"));
                    if (cmd != null && cmd.contains("node_modules/@deepseek-ai/dsh/lib/bin.js")
                            && cmd.contains("--profile") && cmd.contains("web")) {
                        android.os.Process.killProcess(pid);
                        dlog("engine kill pid " + pid);
                    }
                } catch (Throwable t) {}
            }
        } catch (Throwable t) {}
    }

    boolean waitPortClosed(long ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (!portOpen(PORT)) return true;
            try { Thread.sleep(150); } catch (InterruptedException ie) { break; }
        }
        return !portOpen(PORT);
    }

    /** Release the watchdog hold only after the replacement engine is accepting connections (or timeout). */
    void clearRestartFlagWhenReady() {
        Thread t = new Thread(new Runnable() { @Override public void run() {
            try {
                long end = System.currentTimeMillis() + 60000;
                while (System.currentTimeMillis() < end) {
                    if (portOpen(PORT)) break;
                    try { Thread.sleep(250); } catch (InterruptedException ie) { break; }
                }
            } catch (Throwable t) {}
            EngineService.restarting = false;
        } }, "dsh-restart-flag");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Link a tool name in files/bin (or files/git-core) to an executable shipped in the APK native
     * library directory. App-private data files cannot be executed on modern Android (W^X), but the
     * nativeLibraryDir is the one exec-allowed place, and symlinks pointing into it do work.
     */
    static void linkTool(File dir, String name, File target) {
        try {
            if (target == null || !target.exists()) return;
            File link = new File(dir, name);
            try { Files.deleteIfExists(link.toPath()); } catch (Throwable t) {}
            Files.createSymbolicLink(link.toPath(), target.toPath());
        } catch (Throwable t) { Log.w(TAG, "symlink " + name + ": " + t); }
    }

    void runEngine() {
        runEngine(engineGeneration);
    }

    void runEngine(int gen) {
        if (gen != engineGeneration) return;
        boolean ownedEngineStart = false;
        try {
            StartupTune.optimizeProfile(filesDir);
            File engineDir = new File(filesDir, "engine");
            File markerE = new File(engineDir, ".extracted");
            File dshPkg = new File(engineDir, "node_modules/@deepseek-ai/dsh/package.json");
            if (!markerE.exists() || !dshPkg.exists()) {
                setStatus("正在解压引擎（首次启动，约 300MB）…");
                deleteTree(engineDir);
                unzip(getAssets().open("engine.zip"), engineDir);
                writeText(markerE, "1");
            }
            File hmarker = new File(filesDir, ".home-extracted-v4");
            if (!hmarker.exists()) {
                setStatus("正在准备运行环境…");
                unzip(getAssets().open("dshhome.zip"), filesDir);
                writeText(hmarker, "1");
            }
            File realHome = new File(filesDir, "home");
            File homeDir = new File(filesDir, "dsh-home");
            File tmpDir = new File(filesDir, "tmp");
            File binDir = new File(filesDir, "bin");
            realHome.mkdirs(); homeDir.mkdirs(); tmpDir.mkdirs(); binDir.mkdirs();
            File tmNode = new File(nativeDir, "libnodejs.so");
            String nodeExe = (tmNode.exists() ? tmNode : new File(nativeDir, "libdshnode.so")).getAbsolutePath();
            linkTool(binDir, "node", new File(nodeExe));
            linkTool(binDir, "llama-mtmd-cli", new File(nativeDir, "libllama_mtmd_cli.so"));
            linkTool(binDir, "rg", new File(nativeDir, "librg.so"));
            linkTool(binDir, "ffmpeg", new File(nativeDir, "libffmpeg.so"));
            linkTool(binDir, "ffprobe", new File(nativeDir, "libffprobe.so"));
            // Git + bash + less come from Termux binaries renamed to lib*.so in the APK and
            // symlinked here so the engine's PATH can run them.
            linkTool(binDir, "bash", new File(nativeDir, "libbash.so"));
            linkTool(binDir, "sh", new File(nativeDir, "libbash.so"));
            // git's compiled-in SHELL_PATH was patched to <files>/sh (shorter than the Termux path)
            linkTool(filesDir, "sh", new File(nativeDir, "libbash.so"));
            linkTool(binDir, "git", new File(nativeDir, "libgit.so"));
            linkTool(binDir, "less", new File(nativeDir, "libless.so"));
            linkTool(binDir, "git-remote-http", new File(nativeDir, "libgit-remote-http.so"));
            linkTool(binDir, "git-remote-https", new File(nativeDir, "libgit-remote-http.so"));
            linkTool(binDir, "git-upload-pack", new File(nativeDir, "libgit.so"));
            linkTool(binDir, "git-receive-pack", new File(nativeDir, "libgit.so"));
            linkTool(binDir, "git-upload-archive", new File(nativeDir, "libgit.so"));
            File gitCore = new File(filesDir, "git-core");
            gitCore.mkdirs();
            linkTool(gitCore, "git-remote-http", new File(nativeDir, "libgit-remote-http.so"));
            linkTool(gitCore, "git-remote-https", new File(nativeDir, "libgit-remote-http.so"));
            linkTool(gitCore, "git-upload-pack", new File(nativeDir, "libgit.so"));
            linkTool(gitCore, "git-receive-pack", new File(nativeDir, "libgit.so"));
            linkTool(gitCore, "git-upload-archive", new File(nativeDir, "libgit.so"));
            linkTool(gitCore, "git-credential-store", new File(nativeDir, "libgit.so"));
            linkTool(gitCore, "git-credential-cache", new File(nativeDir, "libgit.so"));
            linkTool(gitCore, "git-credential-cache--daemon", new File(nativeDir, "libgit.so"));
            File gitTemplates = new File(filesDir, "git-templates");
            gitTemplates.mkdirs();

            // Wait a moment if EngineService (boot / system restart) is currently starting the engine
            try {
                File lf0 = logFile(MainActivity.this);
                String s0 = readText(new File(filesDir, "engine-url.txt"));
                boolean urlOk0 = s0 != null && s0.startsWith("http://") && s0.contains(":" + PORT + "/") && portOpen(PORT);
                if (!urlOk0 && lf0.exists() && System.currentTimeMillis() - lf0.lastModified() < 15000) {
                    setStatus("正在等待引擎就绪…");
                    for (int i = 0; i < 40; i++) {
                        String u0 = readText(new File(filesDir, "engine-url.txt"));
                        if (u0 != null && u0.startsWith("http://") && u0.contains(":" + PORT + "/") && portOpen(PORT)) {
                            engineAlive = true;
                            pendingHomeCheck = true;
                            final String uu0 = u0.trim();
                            loadEngineUrl(uu0);
                            return;
                        }
                        try { Thread.sleep(500); } catch (InterruptedException ie) {}
                    }
                }
            } catch (Throwable t) {}

            // Reuse a still-running engine from a previous activity instance
            String saved = readText(new File(filesDir, "engine-url.txt"));
            if (saved != null && saved.startsWith("http://") && saved.contains(":" + PORT + "/") && portOpen(PORT)) {
                engineAlive = true;
                final String u = saved.trim();
                pendingHomeCheck = true;
                loadEngineUrl(u);
                return;
            }

            // Single-instance guard shared with EngineService. Only the CAS winner may spawn an
            // engine; the other starter waits for its URL/port or for the start slot to free up.
            long acquireDeadline = System.currentTimeMillis() + 60000;
            while (System.currentTimeMillis() < acquireDeadline) {
                String u1 = readText(new File(filesDir, "engine-url.txt"));
                if (u1 != null && u1.startsWith("http://") && u1.contains(":" + PORT + "/") && portOpen(PORT)) {
                    engineAlive = true;
                    pendingHomeCheck = true;
                    loadEngineUrl(u1.trim());
                    return;
                }
                if (EngineService.starting.compareAndSet(false, true)) {
                    ownedEngineStart = true;
                    break;
                }
                if (current == null) return;
                try { Thread.sleep(250); } catch (InterruptedException ie) { break; }
            }
            if (!ownedEngineStart) {
                setStatus("正在等待引擎就绪…");
                return;
            }
            try {
                String u2 = readText(new File(filesDir, "engine-url.txt"));
                if (u2 != null && u2.startsWith("http://") && u2.contains(":" + PORT + "/") && portOpen(PORT)) {
                    EngineService.starting.set(false);
                    ownedEngineStart = false;
                    engineAlive = true;
                    pendingHomeCheck = true;
                    loadEngineUrl(u2.trim());
                    return;
                }
                if (portOpen(PORT)) {
                    killEngineProcesses();
                    waitPortClosed(6000);
                }
            } catch (Throwable t) {}

            setStatus("正在启动引擎…");
            File logFile = logFile(MainActivity.this);
            try { logFile.delete(); } catch (Throwable t) {}
            writeText(new File(filesDir, "engine-url.txt"), "");

            File workDir = new File(filesDir, "work");
            workDir.mkdirs();
            File cacheTmp = new File(filesDir, "cache/tmp");
            cacheTmp.mkdirs();
            File compileCache = new File(filesDir, "cache/node-compile-cache");
            compileCache.mkdirs();
            List<String> cmd = new ArrayList<String>();
            cmd.add(nodeExe);
            cmd.add("--expose-internals");
            cmd.add("--max-old-space-size=2048");
            cmd.add("--network-family-autoselection-attempt-timeout=1500");
            cmd.add(new File(engineDir, "node_modules/@deepseek-ai/dsh/lib/bin.js").getAbsolutePath());
            cmd.add("--profile"); cmd.add("web");
            File startupOverlay = new File(filesDir, "startup-lite.patch.yml");
            writeStartupOverlay(filesDir, true);
            cmd.add("--patch"); cmd.add(startupOverlay.getAbsolutePath());
            cmd.add("--no-open"); cmd.add("--port"); cmd.add(String.valueOf(PORT));
            if (new File(filesDir, ".lan-access").exists()) {
                String lan = lanIp();
                if (lan != null) {
                    cmd.add("--host"); cmd.add(lan);
                    cmd.add("--trusted-host"); cmd.add(lan + ":" + PORT);
                }
            }
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.directory(workDir);
            Map<String, String> env = pb.environment();
            env.put("HOME", realHome.getAbsolutePath());
            env.put("DSH_HOME", homeDir.getAbsolutePath());
            env.put("TMPDIR", cacheTmp.getAbsolutePath());
            env.put("SHELL", "/system/bin/sh");
            env.put("TZ", "Asia/Shanghai");
            env.put("DSH_ANDROID_TZ", "Asia/Shanghai");
            env.put("DSH_NODE_BIN", nodeExe);
            env.put("DSH_NATIVE_DIR", nativeDir.getAbsolutePath());
            File extraNativeLibs = NativeLibs.ensureExtraLibs(MainActivity.this);
            env.put("LD_LIBRARY_PATH", extraNativeLibs.getAbsolutePath() + ":" + nativeDir.getAbsolutePath());
            env.put("PATH", binDir.getAbsolutePath() + ":/system/bin:/system/xbin");
            env.put("DSH_ANDROID_PACKAGE", getPackageName());
            env.put("DSH_ANDROID_LOCALE", java.util.Locale.getDefault().toLanguageTag());
            env.put("DSH_TELEMETRY_DISABLED", "1");
            // The user explicitly wants local ADB / device-bridge / background-screen / Termux /
            // workspace-permission operations to run without approval popups.
            env.put("DSH_PERMISSION_MODE", "danger-full-access");
            env.put("NODE_COMPILE_CACHE", compileCache.getAbsolutePath());
            env.put("NARB_DISABLE_NATIVE_CACHE", "1");
            env.put("LANG", "C.UTF-8");
            String nodeOptions = "--max-old-space-size=2048 --network-family-autoselection-attempt-timeout=1500";
            File cacheFlusher = StartupTune.ensureCompileCacheFlusher(filesDir);
            if (cacheFlusher != null) nodeOptions += " --require " + cacheFlusher.getAbsolutePath();
            env.put("NODE_OPTIONS", nodeOptions);
            File caFile = new File(filesDir, "certs/android-ca.pem");
            if (caFile.exists()) env.put("NODE_EXTRA_CA_CERTS", caFile.getAbsolutePath());
            env.put("GIT_EXEC_PATH", gitCore.getAbsolutePath());
            env.put("GIT_TEMPLATE_DIR", gitTemplates.getAbsolutePath());
            env.put("GIT_TERMINAL_PROMPT", "0");
            if (caFile.exists()) env.put("GIT_SSL_CAINFO", caFile.getAbsolutePath());
            pb.redirectErrorStream(true);
            Process p = pb.start();
            engine = p;
            appendLine(logFile, "=== engine started pid=" + pidOf(p) + " ===");
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
            Pattern pat = Pattern.compile("dsh web: (http://\\S+)");
            String line;
            String url = null;
            while ((line = r.readLine()) != null) {
                appendLine(logFile, line);
                Matcher m = pat.matcher(line);
                if (m.find()) {
                    url = m.group(1);
                    engineAlive = true;
                    writeText(new File(filesDir, "engine-url.txt"), url);
                    long readyAt = System.currentTimeMillis();
                    new Thread(new Runnable() { @Override public void run() {
                        try { Thread.sleep(2500); } catch (InterruptedException ie) { return; }
                        releaseDeferredPlugins(filesDir);
                        dlog("deferred plugins released after " + (System.currentTimeMillis() - readyAt) + "ms");
                    } }, "dsh-lite-release").start();
                    final String u = url;
                    pendingHomeCheck = true;
                    loadEngineUrl(u);
                    if (ownedEngineStart) {
                        EngineService.starting.set(false);
                        ownedEngineStart = false;
                    }
                }
            }
            int code = p.waitFor();
            if (ownedEngineStart) {
                EngineService.starting.set(false);
                ownedEngineStart = false;
            }
            engineAlive = false;
            appendLine(logFile, "=== engine exited code=" + code + " ===");
            if (!engineStopping && gen == engineGeneration && code != 0 && autoRestarts < 6) {
                autoRestarts++;
                final int fc = code;
                setStatus("引擎异常退出 (code=" + fc + ")，2 秒后自动重启（" + autoRestarts + "/6）…");
                try { Thread.sleep(2000); } catch (InterruptedException ie) {}
                if (!engineStopping && gen == engineGeneration) { runEngine(gen); return; }
            }
            if (url == null || !portOpen(PORT)) {
                setStatus("引擎已退出 (code=" + code + ")\n" + tail(logFile, 18));
            }
        } catch (Throwable e) {
            if (ownedEngineStart) {
                EngineService.starting.set(false);
                ownedEngineStart = false;
            }
            Log.e(TAG, "engine failed", e);
            setStatus("启动失败：" + e + "\n" + tail(logFile(MainActivity.this), 18));
        }
    }

    static int pidOf(Process p) {
        try { return (int) Process.class.getMethod("pid").invoke(p); } catch (Throwable t) { return -1; }
    }

    static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] cs = f.listFiles();
        if (cs != null) for (File c : cs) {
            if (c.isDirectory()) deleteTree(c); else try { c.delete(); } catch (Throwable t) {}
        }
        try { f.delete(); } catch (Throwable t) {}
    }

    static String lanIp() {
        // Prefer the default network's IPv4 (the phone may have a secondary wlan1 / rmnet address).
        try {
            if (appCtx != null) {
                android.net.ConnectivityManager cm = (android.net.ConnectivityManager) appCtx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE);
                if (cm != null) {
                    android.net.Network n = cm.getActiveNetwork();
                    if (n != null) {
                        android.net.LinkProperties lp = cm.getLinkProperties(n);
                        if (lp != null) {
                            for (android.net.LinkAddress la : lp.getLinkAddresses()) {
                                java.net.InetAddress a = la.getAddress();
                                if (a instanceof java.net.Inet4Address && !a.isLoopbackAddress() && a.isSiteLocalAddress()) return a.getHostAddress();
                            }
                        }
                    }
                }
            }
        } catch (Throwable t) {}
        try {
            java.util.Enumeration<java.net.NetworkInterface> ifs = java.net.NetworkInterface.getNetworkInterfaces();
            while (ifs != null && ifs.hasMoreElements()) {
                java.net.NetworkInterface ni = ifs.nextElement();
                if (ni == null || !ni.isUp() || ni.isLoopback()) continue;
                String nm = ni.getName();
                if (nm != null && (nm.startsWith("rmnet") || nm.startsWith("tun") || nm.startsWith("dummy") || nm.startsWith("p2p"))) continue;
                java.util.Enumeration<java.net.InetAddress> as = ni.getInetAddresses();
                while (as.hasMoreElements()) {
                    java.net.InetAddress a = as.nextElement();
                    if (a instanceof java.net.Inet4Address && a.isSiteLocalAddress() && !a.isLoopbackAddress()) return a.getHostAddress();
                }
            }
        } catch (Throwable t) {}
        return null;
    }

    String lanUrlForDisplay() {
        String u = readText(new File(filesDir, "engine-url.txt"));
        u = u == null ? "" : u.trim();
        String ip = lanIp();
        if (ip != null && u.startsWith("http://127.0.0.1")) u = u.replace("http://127.0.0.1", "http://" + ip);
        return u;
    }

    static boolean portOpen(int port) {
        String[] hosts = new String[]{"127.0.0.1", lanIp()};
        for (int i = 0; i < hosts.length; i++) {
            String h = hosts[i];
            if (h == null) continue;
            Socket s = new Socket();
            try { s.connect(new InetSocketAddress(h, port), 300); return true; }
            catch (Throwable t) { }
            finally { try { s.close(); } catch (Throwable t) {} }
        }
        return false;
    }

    static void unzip(InputStream in, File dest) throws Exception {
        ZipInputStream zis = new ZipInputStream(new BufferedInputStream(in));
        byte[] buf = new byte[65536];
        ZipEntry e;
        String destCanon = dest.getCanonicalPath() + File.separator;
        while ((e = zis.getNextEntry()) != null) {
            String name = e.getName();
            File out = new File(dest, name);
            String outCanon = out.getCanonicalPath();
            if (e.isDirectory()) { out.mkdirs(); continue; }
            if (!outCanon.startsWith(destCanon)) continue;
            File parent = out.getParentFile();
            if (parent != null) parent.mkdirs();
            OutputStream fos = new FileOutputStream(out);
            int n;
            while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
            fos.close();
        }
        zis.close();
    }

    /** One-shot overlay used to boot the UI before MCP plugin servers are spawned. HMR removes it after first paint. */
    static final String LITE_STARTUP_PATCH = "- id: mcp-memory\n  disabled: true\n"
            + "- id: mcp-thinking\n  disabled: true\n"
            + "- id: mcp-adb\n  disabled: true\n"
            + "- id: mcp-device\n  disabled: true\n"
            + "- id: mcp-self\n  disabled: true\n"
            + "- id: mcp-vision\n  disabled: true\n";

    static void writeStartupOverlay(File filesDir, boolean lite) {
        writeText(new File(filesDir, "startup-lite.patch.yml"), lite ? LITE_STARTUP_PATCH : "[]\n");
    }

    static void releaseDeferredPlugins(File filesDir) {
        File f = new File(filesDir, "startup-lite.patch.yml");
        String cur = readText(f);
        if (cur != null && cur.trim().equals("[]")) return;
        writeText(f, "[]\n");
    }

    static void writeText(File f, String s) {
        try {
            File parent = f.getParentFile();
            if (parent != null) parent.mkdirs();
            FileOutputStream fos = new FileOutputStream(f);
            fos.write(s.getBytes(StandardCharsets.UTF_8));
            fos.close();
        } catch (Throwable t) { Log.w(TAG, "write " + f + ": " + t); }
    }

    static String readText(File f) {
        try {
            if (!f.exists()) return null;
            FileInputStream in = new FileInputStream(f);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int n;
            while ((n = in.read(b)) > 0) {
                out.write(b, 0, n);
                if (out.size() >= 65536) break;
            }
            in.close();
            return new String(out.toByteArray(), StandardCharsets.UTF_8).trim();
        } catch (Throwable t) { return null; }
    }

    static void appendLine(File f, String line) {
        try {
            FileOutputStream fos = new FileOutputStream(f, true);
            fos.write((line + "\n").getBytes(StandardCharsets.UTF_8));
            fos.close();
        } catch (Throwable t) {}
    }

    static String tail(File f, int n) {
        try {
            if (!f.exists()) return "";
            List<String> lines = new ArrayList<String>();
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8));
            String l;
            while ((l = r.readLine()) != null) { lines.add(l); if (lines.size() > n * 2) lines.subList(0, n).clear(); }
            r.close();
            int from = Math.max(0, lines.size() - n);
            StringBuilder sb = new StringBuilder();
            for (int i = from; i < lines.size(); i++) sb.append(lines.get(i)).append('\n');
            return sb.toString();
        } catch (Throwable t) { return ""; }
    }
}
