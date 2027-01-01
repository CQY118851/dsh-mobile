package dev.dsh.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;
import org.json.JSONArray;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full-screen takeover view for the agent's background virtual display, styled like the DSH /
 * DeepSeek Harness light UI. It shows the same live JPEG the runner streams for the chat mini-window
 * and turns taps/swipes/keys/text into `input -d <id>` commands through the DeviceBridge.
 */
public class VscreenMirrorActivity extends Activity {
    int C_BG = 0xFFFFFFFF;
    int C_SURFACE = 0xFFF7F8FA;
    int C_BORDER = 0xFFE8EAED;
    int C_TEXT = 0xFF1F2328;
    int C_MUTED = 0xFF8A8F98;
    int C_BLUE = 0xFF4D6BFE;
    int C_PILL = 0xFFF2F3F5;
    boolean night;

    ImageView image;
    TextView info;
    Handler handler;
    boolean polling = false;
    int displayId = -1;
    String sessionId = "";
    int dw = 720, dh = 1600;
    long lastFrameMtime = -1;
    volatile boolean decodeBusy = false;
    float downX, downY;
    long downTime;
    final ExecutorService exec = Executors.newSingleThreadExecutor();
    final ExecutorService decodeExec = Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory() {
        @Override public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "dsh-mirror-decode");
            t.setDaemon(true);
            return t;
        }
    });

    float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    TextView pill(String label, boolean primary, View.OnClickListener l) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(12);
        b.setTextColor(primary ? 0xFFFFFFFF : C_TEXT);
        b.setTypeface(null, primary ? Typeface.BOLD : Typeface.NORMAL);
        b.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(primary ? C_BLUE : C_PILL);
        bg.setCornerRadius(dp(18));
        b.setBackground(bg);
        b.setPadding((int) dp(13), (int) dp(8), (int) dp(13), (int) dp(8));
        b.setOnClickListener(l);
        return b;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        night = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        if (night) {
            C_BG = 0xFF151517;
            C_SURFACE = 0xFF111316;
            C_BORDER = 0xFF343840;
            C_TEXT = 0xFFE6E8EC;
            C_MUTED = 0xFFA8AEB8;
            C_BLUE = 0xFF8B9CFF;
            C_PILL = 0xFF2A2D34;
        }
        try {
            sessionId = getIntent() == null ? "" : getIntent().getStringExtra("sessionId");
            if (sessionId == null) sessionId = "";
            sessionId = sessionId.trim();
            if (sessionId.isEmpty()) {
                String s = MainActivity.readText(new File(getFilesDir(), "active-session.txt"));
                if (s != null) sessionId = s.trim();
            }
        } catch (Throwable t) { sessionId = ""; }
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                if (Build.VERSION.SDK_INT >= 35) {
                    android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    v.setPadding(i.left, i.top, i.right, i.bottom);
                }
                return in;
            }
        });
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                getWindow().setStatusBarColor(C_BG);
                getWindow().setNavigationBarColor(C_BG);
                android.view.WindowInsetsController c = getWindow().getInsetsController();
                int lightBars = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                if (c != null) c.setSystemBarsAppearance(night ? 0 : lightBars, lightBars);
            }
        } catch (Throwable t) {}

        // Header row: title + primary "返回对话" pill.
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(C_BG);
        top.setPadding((int) dp(16), (int) dp(10), (int) dp(16), (int) dp(6));
        TextView dot = new TextView(this);
        dot.setText("●");
        dot.setTextColor(C_BLUE);
        dot.setTextSize(12);
        top.addView(dot);
        TextView title = new TextView(this);
        title.setText("后台屏");
        title.setTextColor(C_TEXT);
        title.setTextSize(17);
        title.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = (int) dp(6);
        top.addView(title, tlp);
        TextView sub = new TextView(this);
        sub.setText("DSH Mobile · 实时接管");
        sub.setTextColor(C_MUTED);
        sub.setTextSize(11);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        slp.leftMargin = (int) dp(8);
        top.addView(sub, slp);
        top.addView(pill("返回对话", true, new View.OnClickListener() { @Override public void onClick(View v) { finish(); } }));
        root.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Action pills row.
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setBackgroundColor(C_BG);
        actions.setPadding((int) dp(16), (int) dp(2), (int) dp(16), (int) dp(8));
        actions.addView(pill("粘贴文字", false, new View.OnClickListener() { @Override public void onClick(View v) { showTextDialog(); } }));
        TextView gap1 = new TextView(this); gap1.setLayoutParams(new LinearLayout.LayoutParams((int) dp(8), 1)); actions.addView(gap1);
        actions.addView(pill("返回键", false, new View.OnClickListener() { @Override public void onClick(View v) { sendKey("KEYCODE_BACK"); } }));
        TextView gap2 = new TextView(this); gap2.setLayoutParams(new LinearLayout.LayoutParams((int) dp(8), 1)); actions.addView(gap2);
        actions.addView(pill("主页", false, new View.OnClickListener() { @Override public void onClick(View v) { sendKey("KEYCODE_HOME"); } }));
        TextView gap3 = new TextView(this); gap3.setLayoutParams(new LinearLayout.LayoutParams((int) dp(8), 1)); actions.addView(gap3);
        actions.addView(pill("切换屏幕", false, new View.OnClickListener() { @Override public void onClick(View v) { showScreenChooser(); } }));
        root.addView(actions, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Preview card on the DSH light-gray canvas.
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setBackgroundColor(C_SURFACE);
        body.setPadding((int) dp(16), (int) dp(12), (int) dp(16), (int) dp(12));
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(C_BG);
        cardBg.setCornerRadius(dp(18));
        cardBg.setStroke(Math.max(1, (int) dp(1)), C_BORDER);
        card.setBackground(cardBg);
        card.setElevation(dp(1));
        card.setPadding((int) dp(6), (int) dp(6), (int) dp(6), (int) dp(6));
        image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        GradientDrawable imgBg = new GradientDrawable();
        imgBg.setColor(C_SURFACE);
        imgBg.setCornerRadius(dp(13));
        image.setBackground(imgBg);
        image.setClipToOutline(true);
        card.addView(image, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        body.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        info = new TextView(this);
        info.setTextColor(C_MUTED);
        info.setTextSize(11);
        info.setText("等待后台屏画面…");
        info.setBackgroundColor(C_BG);
        info.setPadding((int) dp(16), (int) dp(8), (int) dp(16), (int) dp(10));
        root.addView(info, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(root);
        image.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                int action = e.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    downX = e.getX();
                    downY = e.getY();
                    downTime = System.currentTimeMillis();
                    return true;
                }
                if (action == MotionEvent.ACTION_UP) {
                    if (displayId <= 0) { Toast.makeText(VscreenMirrorActivity.this, "后台屏未运行", Toast.LENGTH_SHORT).show(); return true; }
                    float x = e.getX(), y = e.getY();
                    float[] p1 = mapTouch(downX, downY);
                    float[] p2 = mapTouch(x, y);
                    if (p1 == null || p2 == null) return true;
                    float dist = (float) Math.hypot(x - downX, y - downY);
                    if (dist < dp(14)) {
                        sendCmd("input -d " + displayId + " tap " + Math.round(p2[0]) + " " + Math.round(p2[1]));
                    } else {
                        long dur = Math.min(1500L, Math.max(150L, System.currentTimeMillis() - downTime));
                        sendCmd("input -d " + displayId + " swipe " + Math.round(p1[0]) + " " + Math.round(p1[1]) + " " + Math.round(p2[0]) + " " + Math.round(p2[1]) + " " + dur);
                    }
                    return true;
                }
                return true;
            }
        });
        handler = new Handler(Looper.getMainLooper());
    }

    float[] mapTouch(float x, float y) {
        if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0 || dw <= 0 || dh <= 0) return null;
        float vw = image.getWidth(), vh = image.getHeight();
        float scale = Math.min(vw / dw, vh / dh);
        float ox = (vw - dw * scale) / 2f;
        float oy = (vh - dh * scale) / 2f;
        float dx = (x - ox) / scale;
        float dy = (y - oy) / scale;
        if (dx < 0) dx = 0; if (dx > dw) dx = dw;
        if (dy < 0) dy = 0; if (dy > dh) dy = dh;
        return new float[]{dx, dy};
    }

    JSONObject readMeta() {
        try {
            JSONObject entry = VscreenRegistry.entry(this, sessionId);
            if (entry == null) { displayId = -1; lastFrameMtime = -1; return null; }
            displayId = entry.optInt("displayId", -1);
            int w = entry.optInt("width", 720);
            int h = entry.optInt("height", 1600);
            if (w > 0) dw = w;
            if (h > 0) dh = h;
            return entry;
        } catch (Throwable t) { return null; }
    }

    void sendKey(String key) {
        if (displayId <= 0) { Toast.makeText(this, "后台屏未运行", Toast.LENGTH_SHORT).show(); return; }
        sendCmd("input -d " + displayId + " keyevent " + key);
    }

    void sendText(final String text) {
        if (displayId <= 0) { Toast.makeText(this, "后台屏未运行", Toast.LENGTH_SHORT).show(); return; }
        if (text == null || text.isEmpty()) return;
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(android.content.Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("DSH Mobile", text));
        } catch (Throwable t) {
            Toast.makeText(this, "设置剪贴板失败", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            handler.postDelayed(new Runnable() {
                @Override public void run() { sendCmd("input -d " + displayId + " keyevent KEYCODE_PASTE"); }
            }, 200);
        } catch (Throwable t) {}
    }

    void sendCmd(final String cmd) {
        try {
            exec.execute(new Runnable() {
                @Override public void run() {
                    try {
                        MainActivity m = MainActivity.current;
                        if (m == null || m.deviceBridge == null) return;
                        m.shellPreferAdb(cmd, 8000);
                    } catch (Throwable t) {}
                }
            });
        } catch (Throwable t) {}
    }

    void showTextDialog() {
        final EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setHint("任意文字（通过剪贴板粘贴）");
        new AlertDialog.Builder(this)
                .setTitle("把文字粘贴到后台屏")
                .setView(et)
                .setPositiveButton("粘贴", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { sendText(et.getText().toString()); }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void showScreenChooser() {
        try {
            JSONArray screens = VscreenRegistry.screens(this, sessionId);
            if (screens == null || screens.length() == 0) {
                Toast.makeText(this, "当前对话没有后台屏", Toast.LENGTH_SHORT).show();
                return;
            }
            JSONObject state = VscreenRegistry.sessionState(this, sessionId);
            String activeId = state == null ? "" : state.optString("activeId", "");
            CharSequence[] labels = new CharSequence[screens.length()];
            final String[] ids = new String[screens.length()];
            int activeIndex = 0;
            for (int i = 0; i < screens.length(); i++) {
                JSONObject e = screens.optJSONObject(i);
                if (e == null) { labels[i] = "?"; ids[i] = ""; continue; }
                ids[i] = e.optString("id", "");
                String label = e.optString("label", ids[i]);
                int did = e.optInt("displayId", -1);
                labels[i] = (ids[i].equals(activeId) ? "● " : "○ ") + label + " · #" + did + " (" + ids[i] + ")";
                if (ids[i].equals(activeId)) activeIndex = i;
            }
            final int preselect = activeIndex;
            new AlertDialog.Builder(this)
                    .setTitle("切换后台屏")
                    .setSingleChoiceItems(labels, preselect, new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int which) {
                            String id = ids[which];
                            if (id != null && !id.isEmpty() && VscreenRegistry.select(VscreenMirrorActivity.this, sessionId, id)) {
                                displayId = -1;
                                lastFrameMtime = -1;
                                Toast.makeText(VscreenMirrorActivity.this, "已切换到 " + id, Toast.LENGTH_SHORT).show();
                            }
                            d.dismiss();
                        }
                    })
                    .setNegativeButton("取消", null)
                    .show();
        } catch (Throwable t) {
            Toast.makeText(this, "读取后台屏列表失败", Toast.LENGTH_SHORT).show();
        }
    }

    final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!polling) return;
            try {
                JSONObject entry = readMeta();
                String live = entry == null ? "" : entry.optString("live", "");
                File f = live.isEmpty() ? null : new File(live);
                long now = System.currentTimeMillis();
                boolean fresh = f != null && f.exists() && now - f.lastModified() < 6000;
                if (fresh) {
                    final long lm = f.lastModified();
                    if (lm != lastFrameMtime && !decodeBusy && image != null) {
                        decodeBusy = true;
                        final long wantMtime = lm;
                        final String path = f.getAbsolutePath();
                        try {
                            decodeExec.execute(new Runnable() {
                                @Override public void run() {
                                    Bitmap bmp = null;
                                    try { bmp = BitmapFactory.decodeFile(path); } catch (Throwable t) {}
                                    final Bitmap done = bmp;
                                    if (handler != null) {
                                        handler.post(new Runnable() {
                                            @Override public void run() {
                                                decodeBusy = false;
                                                if (!polling) {
                                                    if (done != null) done.recycle();
                                                    return;
                                                }
                                                if (done != null && image != null) {
                                                    image.setImageBitmap(done);
                                                    lastFrameMtime = wantMtime;
                                                } else {
                                                    lastFrameMtime = -1L;
                                                }
                                            }
                                        });
                                    }
                                }
                            });
                        } catch (Throwable t) {
                            decodeBusy = false;
                        }
                    }
                } else {
                    displayId = -1;
                    lastFrameMtime = -1;
                }
                String label = entry == null ? "" : entry.optString("label", "");
                if (displayId > 0 && fresh) info.setText((label.isEmpty() ? "" : label + " · ") + "显示 #" + displayId + " · 点按=触摸 · 滑动=拖动");
                else info.setText("后台屏未运行或已停止");
            } catch (Throwable t) {}
            try { handler.postDelayed(this, 500); } catch (Throwable t) {}
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        polling = true;
        if (handler != null) {
            handler.removeCallbacks(poll);
            handler.post(poll);
        }
    }

    @Override
    protected void onPause() {
        polling = false;
        if (handler != null) handler.removeCallbacks(poll);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        polling = false;
        try { handler.removeCallbacks(poll); } catch (Throwable t) {}
        try { exec.shutdownNow(); } catch (Throwable t) {}
        try { decodeExec.shutdownNow(); } catch (Throwable t) {}
        super.onDestroy();
    }
}
