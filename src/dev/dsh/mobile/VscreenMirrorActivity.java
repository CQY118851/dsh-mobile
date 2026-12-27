package dev.dsh.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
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
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full-screen takeover view for the agent's background virtual display. It shows the same live JPEG
 * the runner streams for the chat mini-window and turns taps/swipes/keys/text into `input -d <id>`
 * commands through the DeviceBridge. Only opened when the user explicitly taps the mini-window.
 */
public class VscreenMirrorActivity extends Activity {
    ImageView image;
    TextView info;
    Handler handler;
    boolean polling = false;
    int displayId = -1;
    int dw = 720, dh = 1600;
    long lastFrameMtime = -1;
    float downX, downY;
    long downTime;
    final ExecutorService exec = Executors.newSingleThreadExecutor();

    float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    View makeBtn(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(11);
        b.setTextColor(0xFFFFFFFF);
        b.setAllCaps(false);
        b.setPadding((int) dp(6), 0, (int) dp(6), 0);
        b.setMinimumWidth(0);
        b.setMinimumHeight(0);
        b.setOnClickListener(l);
        return b;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF000000);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return in;
            }
        });
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsetsController c = getWindow().getInsetsController();
                if (c != null) c.setSystemBarsAppearance(0, android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        } catch (Throwable t) {}
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xFF111111);
        bar.setPadding((int) dp(6), (int) dp(4), (int) dp(6), (int) dp(4));
        TextView title = new TextView(this);
        title.setText("后台屏接管");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(14);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(makeBtn("文字", new View.OnClickListener() { @Override public void onClick(View v) { showTextDialog(); } }));
        bar.addView(makeBtn("返回键", new View.OnClickListener() { @Override public void onClick(View v) { sendKey("KEYCODE_BACK"); } }));
        bar.addView(makeBtn("主页", new View.OnClickListener() { @Override public void onClick(View v) { sendKey("KEYCODE_HOME"); } }));
        bar.addView(makeBtn("返回对话", new View.OnClickListener() { @Override public void onClick(View v) { finish(); } }));
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setBackgroundColor(0xFF000000);
        root.addView(image, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        info = new TextView(this);
        info.setTextColor(0xFFAAAAAA);
        info.setTextSize(11);
        info.setText("等待后台屏画面…");
        info.setPadding((int) dp(8), (int) dp(4), (int) dp(8), (int) dp(4));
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
                    if (displayId < 0) { Toast.makeText(VscreenMirrorActivity.this, "后台屏未运行", Toast.LENGTH_SHORT).show(); return true; }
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

    void readMeta() {
        try {
            File f = new File(getExternalFilesDir(null), "vscreen-meta.txt");
            if (!f.exists() || System.currentTimeMillis() - f.lastModified() > 12000) return;
            String s = new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8").trim();
            String[] p = s.split("\\s+");
            if (p.length >= 3) {
                int id = Integer.parseInt(p[0]);
                int w = Integer.parseInt(p[1]);
                int h = Integer.parseInt(p[2]);
                if (id >= 0 && w > 0 && h > 0) { displayId = id; dw = w; dh = h; }
            }
        } catch (Throwable t) {}
    }

    void sendKey(String key) {
        if (displayId < 0) { Toast.makeText(this, "后台屏未运行", Toast.LENGTH_SHORT).show(); return; }
        sendCmd("input -d " + displayId + " keyevent " + key);
    }

    void sendText(final String text) {
        if (displayId < 0) { Toast.makeText(this, "后台屏未运行", Toast.LENGTH_SHORT).show(); return; }
        if (text == null || text.isEmpty()) return;
        String escaped = text.replace(" ", "%s");
        String quoted = "'" + escaped.replace("'", "'\\''") + "'";
        sendCmd("input -d " + displayId + " text " + quoted);
    }

    void sendCmd(final String cmd) {
        try {
            exec.execute(new Runnable() {
                @Override public void run() {
                    try {
                        MainActivity m = MainActivity.current;
                        if (m == null || m.deviceBridge == null) return;
                        boolean sh = false;
                        try { sh = m.deviceBridge.shizukuGranted(); } catch (Throwable t) {}
                        if (sh) m.deviceBridge.execViaShizuku(new String[]{"/system/bin/sh", "-c", cmd}, 8000);
                        else m.deviceBridge.runEmbeddedAdb(cmd, 8000);
                    } catch (Throwable t) {}
                }
            });
        } catch (Throwable t) {}
    }

    void showTextDialog() {
        final EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setHint("英文/数字（可含空格）");
        new AlertDialog.Builder(this)
                .setTitle("向后台屏输入文字")
                .setView(et)
                .setPositiveButton("发送", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { sendText(et.getText().toString()); }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!polling) return;
            try {
                readMeta();
                File f = new File(getExternalFilesDir(null), "vscreen-live.jpg");
                long now = System.currentTimeMillis();
                boolean fresh = f.exists() && now - f.lastModified() < 6000;
                if (fresh) {
                    long lm = f.lastModified();
                    if (lm != lastFrameMtime) {
                        Bitmap bmp = BitmapFactory.decodeFile(f.getAbsolutePath());
                        if (bmp != null) {
                            image.setImageBitmap(bmp);
                            lastFrameMtime = lm;
                        }
                    }
                }
                if (displayId >= 0 && fresh) info.setText("显示 #" + displayId + " · 点击=触摸 · 滑动=拖动 · 点上方按钮可输入/导航 · 返回对话不停止后台屏");
                else info.setText("后台屏未运行或已停止");
            } catch (Throwable t) {}
            try { handler.postDelayed(this, 300); } catch (Throwable t) {}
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
        super.onDestroy();
    }
}
