package dev.dsh.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.json.JSONArray;
import org.json.JSONObject;

/** Full pages for every settings entry (native, styled like the official left sidebar). */
public class SettingPageActivity extends Activity {
    float den;
    LinearLayout body;
    TextView statusText;
    TextView titleView;
    String pageKey = "";
    String modeEditId = null;

    static final String CN_THINK_SENTENCE = "你的内部推理（reasoning / 思维链）必须始终用简体中文书写，即使工具输出、代码、报错是英文；专有名词与技术标识保留原文。对用户的最终回复也用简体中文。";
    static final String CN_THINK_OFF = "对用户的最终回复也用简体中文。";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        den = getResources().getDisplayMetrics().density;
        final String page = getIntent() == null || getIntent().getStringExtra("page") == null ? "" : getIntent().getStringExtra("page");
        pageKey = page;
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFFFFFFFF);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets in) {
                android.graphics.Insets i = in.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return in;
            }
        });
        try {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsetsController c = getWindow().getInsetsController();
                if (c != null) c.setSystemBarsAppearance(
                        android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                        android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        } catch (Throwable t) {}
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(14), dp(10), dp(14), dp(8));
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(30);
        back.setTextColor(0xFF111111);
        back.setPadding(dp(4), 0, dp(12), dp(2));
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { handlePageBack(); } });
        bar.addView(back);
        TextView title = new TextView(this);
        titleView = title;
        title.setText(titleOf(page));
        title.setTextSize(22);
        title.setTextColor(0xFF111111);
        title.getPaint().setFakeBoldText(true);
        bar.addView(title);
        col.addView(bar);
        ScrollView sv = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(18), dp(4), dp(18), dp(28));
        sv.addView(body);
        col.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        try {
            if ("account".equals(page)) accountPage();
            else if ("official".equals(page)) officialPage();
            else if ("model".equals(page)) modelPage();
            else if ("ability".equals(page)) abilityPage();
            else if ("extension".equals(page)) extensionPage();
            else if ("mode".equals(page)) modePage();
            else if ("prompt".equals(page)) promptPage();
            else if ("think".equals(page)) thinkPage();
            else if ("config".equals(page)) configPage();
            else if ("usage".equals(page)) usagePage();
            else if ("permission".equals(page)) permissionPage();
            else if ("about".equals(page)) aboutPage();
        } catch (Throwable t) { text("加载失败：" + t); }
    }

    static String titleOf(String p) {
        if ("account".equals(p)) return "账号与余额";
        if ("official".equals(p)) return "官方设置";
        if ("model".equals(p)) return "模型服务";
        if ("ability".equals(p)) return "能力";
        if ("extension".equals(p)) return "扩展";
        if ("mode".equals(p)) return "会话模式";
        if ("prompt".equals(p)) return "系统提示词";
        if ("think".equals(p)) return "思考显示";
        if ("config".equals(p)) return "配置文件";
        if ("usage".equals(p)) return "用量";
        if ("permission".equals(p)) return "手机权限";
        if ("about".equals(p)) return "关于";
        return "设置";
    }

    int dp(int v) { return (int) (v * den); }

    boolean loggedIn() {
        try { File c = new File(getFilesDir(), "dsh-home/.credentials.yaml"); return c.exists() && c.length() > 900; } catch (Throwable t) { return false; }
    }

    void text(String s) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(14);
        tv.setTextColor(0xFF6B7178);
        tv.setLineSpacing(dp(3), 1f);
        tv.setPadding(dp(4), dp(8), dp(4), dp(10));
        body.addView(tv);
    }

    void section(String s) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(12);
        tv.setTextColor(0xFF9AA0A8);
        tv.setPadding(dp(4), dp(16), dp(4), dp(6));
        body.addView(tv);
    }

    TextView row(String title, String sub, final Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(14), dp(4), dp(14));
        row.setBackgroundColor(0x00FFFFFF);
        if (onClick != null) {
            row.setClickable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { try { onClick.run(); } catch (Throwable t) { Toast.makeText(SettingPageActivity.this, "出错了：" + t, Toast.LENGTH_SHORT).show(); } }
            });
        }
        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextSize(16);
        tv.setTextColor(0xFF1F2328);
        txt.addView(tv);
        TextView st = new TextView(this);
        st.setText(sub == null ? "" : sub);
        st.setTextSize(12);
        st.setTextColor(0xFF8A8F98);
        st.setPadding(0, dp(3), 0, 0);
        txt.addView(st);
        row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (onClick != null) {
            TextView ar = new TextView(this);
            ar.setText("›");
            ar.setTextSize(20);
            ar.setTextColor(0xFFC0C4CA);
            row.addView(ar);
        }
        body.addView(row);
        View line = new View(this);
        line.setBackgroundColor(0xFFF1F2F4);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        lp.setMargins(dp(4), 0, dp(4), 0);
        body.addView(line, lp);
        return st;
    }

    void button(String label, final Runnable onClick) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(16);
        b.setTextColor(0xFF111111);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(16), dp(13), dp(16), dp(13));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFFF4F5F7);
        g.setCornerRadius(dp(24));
        b.setBackground(g);
        b.setClickable(true);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { try { onClick.run(); } catch (Throwable t) { Toast.makeText(SettingPageActivity.this, "出错了：" + t, Toast.LENGTH_SHORT).show(); } }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        body.addView(b, lp);
    }

    void openOfficialAndFinish(String kw) {
        if (MainActivity.current != null) MainActivity.current.openOfficial(kw);
        finish();
        try { if (SettingsActivity.current != null) SettingsActivity.current.finish(); } catch (Throwable t) {}
    }

    void accountPage() {
        section("账号");
        row("登录状态", loggedIn() ? "已登录" : "未登录（可在官方界面登录）", null);
        row("打开官方账号菜单", "账号菜单：设置 / 意见反馈 / 退出登录", new Runnable() { public void run() { openOfficialAndFinish("Ther"); } });
        row("打开官方设置", "账号 / 模型 / 插件", new Runnable() { public void run() { openOfficialAndFinish("设置"); } });
        text("账号、余额与用量由 DeepSeek 账号系统提供，进入官方界面后即可查看与操作。");
    }

    void officialPage() {
        section("官方 Web 设置（账号 / 模型 / 用量 / 插件）");
        row("打开官方设置页", "账号与余额、充值、用量、模型与 API Key、通用设置等", new Runnable() { public void run() { openOfficialAndFinish("设置"); } });
        row("打开官方账号菜单", "账号菜单：设置 / 意见反馈 / 退出登录", new Runnable() { public void run() { openOfficialAndFinish("Ther"); } });
        row("打开官方插件页", "安装 / 管理网上插件", new Runnable() { public void run() { openOfficialAndFinish("插件"); } });
        text("账号与余额、模型服务、用量这些都在同一个官方设置面板里，已合并到这一页。");
    }

    void modelPage() {
        section("模型服务");
        row("账号", loggedIn() ? "已登录（DeepSeek 账号）" : "未登录", null);
        row("模型列表", "DeepSeek-V4.1-Flash / DeepSeek-V4-Pro（以官方列表为准）", null);
        row("打开官方模型设置", "在官方设置里配置模型 / API Key", new Runnable() { public void run() { openOfficialAndFinish("设置"); } });
        text("在对话输入框底部也可点击当前模型名切换模型（选择模型）。");
    }

    void abilityPage() {
        section("能力与连接状态");
        DeviceBridge db = MainActivity.current == null ? null : MainActivity.current.deviceBridge;
        row("Shizuku", db != null ? db.shizukuStatusJson() : "不可用", null);
        row("无障碍屏幕助手", DshAccessibilityService.statusJson(), new Runnable() { public void run() {
            if (!DshAccessibilityService.isRunning() && MainActivity.current != null && MainActivity.current.deviceBridge != null) {
                Toast.makeText(SettingPageActivity.this, "正在自动开启无障碍…", Toast.LENGTH_SHORT).show();
                final MainActivity mm = MainActivity.current;
                new Thread(new Runnable() { @Override public void run() {
                    final String r = mm.deviceBridge.autoEnableAccessibility();
                    runOnUiThread(new Runnable() { @Override public void run() { Toast.makeText(SettingPageActivity.this, r.startsWith("{\"ok\":true") ? "无障碍屏幕助手已开启" : "自动开启失败：" + r, Toast.LENGTH_LONG).show(); } });
                } }).start();
            } else Toast.makeText(SettingPageActivity.this, "无障碍屏幕助手已开启", Toast.LENGTH_SHORT).show();
        } });
        row("设备桥", "http://127.0.0.1:38472 运行中（本地，令牌保护）", null);
        row("内嵌 ADB 通道", "点击测试（需要保持「无线调试」开启）", new Runnable() { public void run() {
            Toast.makeText(SettingPageActivity.this, "正在测试内嵌 ADB…", Toast.LENGTH_SHORT).show();
            final MainActivity mm = MainActivity.current;
            if (mm == null || mm.deviceBridge == null) return;
            new Thread(new Runnable() { @Override public void run() {
                final String r = mm.deviceBridge.runEmbeddedAdb("id", 12000);
                runOnUiThread(new Runnable() { @Override public void run() {
                    String msg = r != null && r.contains("\"code\":0") ? "内嵌 ADB 可用（uid=2000）" : ("内嵌 ADB 不可用：" + r);
                    Toast.makeText(SettingPageActivity.this, msg, Toast.LENGTH_LONG).show();
                } });
            } }).start();
        } });
        row("虚拟屏", "AI 工具 vscreen_start / vscreen_launch / vscreen_shot 等可用", null);
        row("Termux", "经内嵌 ADB / Shizuku 的 run-as com.termux 调用", null);
        text("提示：优先使用内嵌无线 ADB 通道（不依赖 Shizuku）；Shizuku 仅作为回退。保持无线调试开启。");
    }

    void extensionPage() {
        section("扩展 / 插件");
        row("打开官方插件页", "安装 / 管理网上插件", new Runnable() { public void run() { openOfficialAndFinish("插件"); } });
        row("打开 DSH 插件商店（浏览器）", "dshplugin.store", new Runnable() { public void run() {
            try { Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.dshplugin.store/")); i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); }
            catch (Throwable t) { Toast.makeText(SettingPageActivity.this, "打不开浏览器：" + t, Toast.LENGTH_SHORT).show(); }
        } });
        row("AI 自扩展（新增按钮 / 功能）", "在对话里直接说：给我加一个按钮 / 写个插件实现某功能", new Runnable() { public void run() {
            Toast.makeText(SettingPageActivity.this, "可以在对话里说：用 ui_add_button 给我加一个「xxx」按钮；或者写个 Cordis 插件实现某功能", Toast.LENGTH_LONG).show();
        } });
        row("清空 AI 添加的按钮", "删除 files/ui-buttons.json 里的快捷按钮", new Runnable() { public void run() {
            try {
                MainActivity.writeText(new File(getFilesDir(), "ui-buttons.json"), "[]");
                if (MainActivity.current != null) MainActivity.current.applyAiButtons();
                Toast.makeText(SettingPageActivity.this, "已清空 AI 添加的按钮", Toast.LENGTH_SHORT).show();
            } catch (Throwable t) { Toast.makeText(SettingPageActivity.this, "清空失败：" + t, Toast.LENGTH_SHORT).show(); }
        } });
        text("简单按钮由 AI 用 ui_add_button 工具添加到界面；复杂功能可写官方 Cordis 插件（client.js 可注册按钮/设置项/侧栏页）放进 profile 插件目录并重启引擎。");
    }

    void handlePageBack() {
        if ("mode".equals(pageKey) && modeEditId != null) { modeEditId = null; buildModeList(); return; }
        finish();
    }

    @Override
    public void onBackPressed() {
        handlePageBack();
    }

    // ---- 会话模式 ----
    static final String[] BUILTIN_IDS = new String[]{"default", "phone", "code", "chat"};
    static String builtinName(String id) {
        if ("phone".equals(id)) return "手机操作";
        if ("code".equals(id)) return "编程";
        if ("chat".equals(id)) return "只聊天";
        return "默认";
    }
    static String builtinSummary(String id) {
        if ("phone".equals(id)) return "设备与屏幕工具，手机操作优先；操作前询问";
        if ("code".equals(id)) return "编程：shell / 文件 / 技能 / 网页";
        if ("chat".equals(id)) return "只聊天：仅网页搜索/获取，只读";
        return "全部工具 · 默认权限 · 无额外提示词";
    }
    static String builtinPrompt(String id) {
        if ("phone".equals(id)) return "Focus on getting things done on this phone with the device tools: settings, apps, notifications, messages, files, media and operating other apps on screen. Prefer doing the task over explaining how to do it, and keep the user informed in one line per step.";
        if ("code".equals(id)) return "You are a programming assistant. Work in your private home folder with the shell and file tools: write, run and debug code and scripts, and explain briefly. The shell is Android's /system/bin/sh with toybox; there is no root and often no compilers or interpreters, so check what exists (e.g. command -v python3) before relying on it. Show code in fenced blocks.";
        if ("chat".equals(id)) return "This is a chat conversation: answer from your own knowledge, and use web search or web fetch when current or external information would help. You cannot act on the phone, read its data or run commands here.";
        return "";
    }
    File modesFile() { return new File(getFilesDir(), "session-modes.json"); }
    String modeCurrentId() { try { return getSharedPreferences("dsh_mobile", MODE_PRIVATE).getString("mode_current", "default"); } catch (Throwable t) { return "default"; } }
    void setModeCurrentId(String id) { try { getSharedPreferences("dsh_mobile", MODE_PRIVATE).edit().putString("mode_current", id == null ? "default" : id).commit(); } catch (Throwable t) {} }
    JSONObject modeJson(String id, String name, String prompt) {
        JSONObject o = new JSONObject();
        try { o.put("id", id); o.put("name", name); o.put("prompt", prompt); o.put("icon", "default"); o.put("skills", true); } catch (Throwable t) {}
        return o;
    }
    void saveModes(JSONArray a) {
        try { Files.write(modesFile().toPath(), a.toString(2).getBytes(StandardCharsets.UTF_8)); } catch (Throwable t) {}
    }
    JSONArray loadModes() {
        try {
            File f = modesFile();
            if (!f.exists()) {
                JSONArray seed = new JSONArray();
                seed.put(modeJson("u_56eed60b", "考公答题", "本会话是考公备考模式。用户发题时先加载 gongkao-answering 技能，严格执行铁律：先联网查证讲解内容、计算题写完整过程、政策题依现行政策原文、作答后强制复核、每个答案的细节都讲解、并写入 $DSH_HOME/memory/gongkao 记录、逐题讲解无论正确与否。回答先给答案和要点，结果写进记录。"));
                seed.put(modeJson("u_d2c05b0e", "命理分析", "本会话是命理分析模式。涉及八字、六爻、姓名时先加载 zhouyi-bazi-name 技能，先读 $DSH_HOME/memory/mingli-profile.md，再用本机脚本排盘，按「先算准、再解读、不吓人」的顺序输出，只作传统文化参考。"));
                seed.put(modeJson("u_h1f1c9d2", "HiFi 选耳机", "本会话是 HiFi 器材顾问模式。用户问耳机/耳塞/前端/线材/耳套搭配时，先加载 hifi-advice 技能，按其铁律执行：最多问两个问题（已有设备与换线情况、预算），先联网核实参数与价格，先给结论再给频段依据，不编造测量数据，区分「单元参数强」与「适合你的音乐」。输出用技能里的六段模板（结论/频段依据表/互补或重叠/搭配建议/验证曲目/来源链接），末尾附来源链接。设备档案见 $DSH_HOME/memory/hifi-profile.md。"));
                saveModes(seed);
                return seed;
            }
            return new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (Throwable t) { return new JSONArray(); }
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
    void applyMode(String id, String name, String prompt) {
        String t = readSystemPromptText();
        t = removeModeBlock(t);
        if (prompt != null && prompt.trim().length() > 0) {
            t = t + "\n\n<!--DSH_MODE-->\n【会话模式：" + name + "】\n" + prompt.trim() + "\n<!--/DSH_MODE-->";
        }
        writeSystemPromptText(t);
        setModeCurrentId(id);
        if (MainActivity.current != null) MainActivity.current.restartEngine();
    }

    void buildModeList() {
        modeEditId = null;
        if (titleView != null) titleView.setText("会话模式");
        body.removeAllViews();
        section("当前模式");
        String cur = modeCurrentId();
        String curName = builtinName(cur);
        String curPrompt = builtinPrompt(cur);
        JSONArray arr = loadModes();
        for (int i = 0; i < arr.length(); i++) {
            try { JSONObject o = arr.getJSONObject(i); if (cur.equals(o.optString("id"))) { curName = o.optString("name"); curPrompt = o.optString("prompt"); } } catch (Throwable t) {}
        }
        text("当前：" + curName + (curPrompt == null || curPrompt.isEmpty() ? "（未附加模式提示词）" : "（模式提示词已写入系统提示词，引擎重启后生效）"));
        section("内置模式（点击选择）");
        for (final String bid : BUILTIN_IDS) {
            row(builtinName(bid) + (cur.equals(bid) ? "  ▶ 当前" : ""), builtinSummary(bid), new Runnable() { public void run() {
                applyMode(bid, builtinName(bid), builtinPrompt(bid));
                Toast.makeText(SettingPageActivity.this, "已选择「" + builtinName(bid) + "」并重启引擎…", Toast.LENGTH_LONG).show();
                buildModeList();
            } });
        }
        section("自定义模式（点击编辑）");
        if (arr.length() == 0) text("还没有自定义模式，点下方「新建模式」。");
        for (int i = 0; i < arr.length(); i++) {
            try {
                JSONObject o = arr.getJSONObject(i);
                final String oid = o.optString("id");
                final String oname = o.optString("name", "");
                row((oname.isEmpty() ? "（未命名）" : oname) + (cur.equals(oid) ? "  ▶ 当前" : ""), "提示词 " + o.optString("prompt", "").length() + " 字 · 点击编辑", new Runnable() { public void run() { modeEditId = oid; buildModeEditor(oid); } });
            } catch (Throwable t) {}
        }
        row("＋ 新建模式", "添加一个新的会话模式", new Runnable() { public void run() {
            String id = "u_" + Long.toHexString(System.currentTimeMillis());
            JSONArray a2 = loadModes();
            a2.put(modeJson(id, "", ""));
            saveModes(a2);
            modeEditId = id;
            buildModeEditor(id);
        } });
        text("旧 DSH-Android 的「考公答题 / 命理分析 / HiFi 选耳机」已自动迁入（首次打开本页时写入 files/session-modes.json）。选择模式会把它的提示词以块形式追加进系统提示词 personaPrefix 并重启引擎，可在「系统提示词」页查看。");
    }

    void buildModeEditor(final String id) {
        body.removeAllViews();
        JSONObject obj = null;
        JSONArray arr = loadModes();
        for (int i = 0; i < arr.length(); i++) {
            try { if (id.equals(arr.getJSONObject(i).optString("id"))) { obj = arr.getJSONObject(i); break; } } catch (Throwable t) {}
        }
        if (obj == null) { modeEditId = null; buildModeList(); return; }
        final String name0 = obj.optString("name");
        final String prompt0 = obj.optString("prompt");
        if (titleView != null) titleView.setText("编辑模式 · " + (name0.isEmpty() ? "（未命名）" : name0));
        section("名称");
        final EditText nameEt = new EditText(this);
        nameEt.setText(name0);
        nameEt.setTextSize(16);
        nameEt.setTextColor(0xFF1F2328);
        nameEt.setSingleLine(true);
        nameEt.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable g1 = new GradientDrawable();
        g1.setColor(0xFFF7F8FA);
        g1.setCornerRadius(dp(12));
        g1.setStroke(dp(1), 0xFFE8EAED);
        nameEt.setBackground(g1);
        body.addView(nameEt, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        section("额外系统提示词（model-facing）");
        final EditText promptEt = new EditText(this);
        promptEt.setText(prompt0);
        promptEt.setTextSize(14);
        promptEt.setTextColor(0xFF1F2328);
        promptEt.setGravity(Gravity.TOP | Gravity.START);
        promptEt.setMinLines(9);
        promptEt.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable g2 = new GradientDrawable();
        g2.setColor(0xFFF7F8FA);
        g2.setCornerRadius(dp(14));
        g2.setStroke(dp(1), 0xFFE8EAED);
        promptEt.setBackground(g2);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(240));
        plp.topMargin = dp(8);
        body.addView(promptEt, plp);
        button("保存", new Runnable() { public void run() {
            String nm = nameEt.getText().toString().trim();
            String pm = promptEt.getText().toString().trim();
            JSONArray a3 = loadModes();
            boolean curMode = id.equals(modeCurrentId());
            for (int i = 0; i < a3.length(); i++) {
                try { JSONObject o = a3.getJSONObject(i); if (id.equals(o.optString("id"))) { o.put("name", nm); o.put("prompt", pm); break; } } catch (Throwable t) {}
            }
            saveModes(a3);
            if (curMode) applyMode(id, nm, pm);
            Toast.makeText(SettingPageActivity.this, "已保存" + (curMode ? "（当前模式已同步并重启引擎…）" : ""), Toast.LENGTH_LONG).show();
            modeEditId = null;
            buildModeList();
        } });
        button("设为当前模式并重启引擎", new Runnable() { public void run() {
            String nm = nameEt.getText().toString().trim();
            String pm = promptEt.getText().toString().trim();
            JSONArray a3 = loadModes();
            for (int i = 0; i < a3.length(); i++) {
                try { JSONObject o = a3.getJSONObject(i); if (id.equals(o.optString("id"))) { o.put("name", nm); o.put("prompt", pm); break; } } catch (Throwable t) {}
            }
            saveModes(a3);
            applyMode(id, nm, pm);
            Toast.makeText(SettingPageActivity.this, "已设为当前模式：" + nm + "（已重启引擎…）", Toast.LENGTH_LONG).show();
            modeEditId = null;
            buildModeList();
        } });
        button("复制为副本", new Runnable() { public void run() {
            String nm = nameEt.getText().toString().trim();
            String pm = promptEt.getText().toString().trim();
            String nid = "u_" + Long.toHexString(System.currentTimeMillis());
            JSONArray a3 = loadModes();
            a3.put(modeJson(nid, (nm.isEmpty() ? "未命名" : nm) + " 副本", pm));
            saveModes(a3);
            Toast.makeText(SettingPageActivity.this, "已复制", Toast.LENGTH_SHORT).show();
            modeEditId = null;
            buildModeList();
        } });
        button("删除此模式", new Runnable() { public void run() {
            new AlertDialog.Builder(SettingPageActivity.this).setTitle("删除模式").setMessage("删除 " + (name0.isEmpty() ? "未命名" : name0) + "？")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) {
                    JSONArray a3 = loadModes();
                    JSONArray b3 = new JSONArray();
                    for (int i = 0; i < a3.length(); i++) { try { JSONObject o = a3.getJSONObject(i); if (!id.equals(o.optString("id"))) b3.put(o); } catch (Throwable t) {} }
                    saveModes(b3);
                    if (id.equals(modeCurrentId())) applyMode("default", "默认", "");
                    Toast.makeText(SettingPageActivity.this, "已删除", Toast.LENGTH_SHORT).show();
                    modeEditId = null;
                    buildModeList();
                } }).show();
        } });
        button("返回列表", new Runnable() { public void run() { modeEditId = null; buildModeList(); } });
        text("提示：选择模式后引擎会重启，对话的系统提示词里会带上该模式的提示词块（<!--DSH_MODE--> ... <!--/DSH_MODE-->）。");
    }

    void modePage() { buildModeList(); }

    void promptPage() {
        section("系统提示词（personaPrefix）");
        final EditText et = new EditText(this);
        et.setText(readSystemPromptText());
        et.setTextSize(14);
        et.setTextColor(0xFF1F2328);
        et.setGravity(Gravity.TOP | Gravity.START);
        et.setMinLines(14);
        et.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFFF7F8FA);
        g.setCornerRadius(dp(14));
        g.setStroke(dp(1), 0xFFE8EAED);
        et.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(420));
        lp.topMargin = dp(8);
        body.addView(et, lp);
        button("保存并重启引擎", new Runnable() { public void run() {
            String t = et.getText().toString().trim();
            if (t.isEmpty()) { Toast.makeText(SettingPageActivity.this, "提示词不能为空", Toast.LENGTH_SHORT).show(); return; }
            String err = writeSystemPromptText(t);
            if (err != null) { Toast.makeText(SettingPageActivity.this, "保存失败：" + err, Toast.LENGTH_LONG).show(); return; }
            if (MainActivity.current != null) MainActivity.current.restartEngine();
            Toast.makeText(SettingPageActivity.this, "已保存并重启引擎…", Toast.LENGTH_LONG).show();
            finish();
        } });
        text("修改后保存会自动备份原文件（cordis.patch.yml.bak.<时间>）并重启引擎生效；无需破甲。");
    }

    void thinkPage() {
        SharedPreferences sp = getSharedPreferences("dsh_mobile", MODE_PRIVATE);
        final boolean curExp = sp.getBoolean("expand_think", false);
        final boolean curCn = sp.getBoolean("cn_think", true);
        section("思考显示");
        final Switch s1 = new Switch(this);
        s1.setText("持续展示具体思考内容（自动展开思考块）");
        s1.setTextSize(15);
        s1.setTextColor(0xFF1F2328);
        s1.setChecked(curExp);
        s1.setPadding(0, dp(10), 0, dp(10));
        body.addView(s1);
        final Switch s2 = new Switch(this);
        s2.setText("中文思考（内部推理用简体中文）");
        s2.setTextSize(15);
        s2.setTextColor(0xFF1F2328);
        s2.setChecked(curCn);
        s2.setPadding(0, dp(10), 0, dp(10));
        body.addView(s2);
        button("保存并应用", new Runnable() { public void run() {
            boolean exp = s1.isChecked(), cn = s2.isChecked();
            sp.edit().putBoolean("expand_think", exp).putBoolean("cn_think", cn).apply();
            boolean cnChanged = cn != curCn, exChanged = exp != curExp;
            if (cnChanged) {
                String err = applyCnThink(cn);
                if (err != null) { Toast.makeText(SettingPageActivity.this, "保存失败：" + err, Toast.LENGTH_LONG).show(); return; }
                if (MainActivity.current != null) MainActivity.current.restartEngine();
                Toast.makeText(SettingPageActivity.this, "已保存中文思考设置，正在重启引擎…", Toast.LENGTH_LONG).show();
            } else if (exChanged) {
                if (MainActivity.current != null) MainActivity.current.reloadWeb();
                Toast.makeText(SettingPageActivity.this, exp ? "已开启：持续展示思考内容" : "已关闭：思考内容默认折叠", Toast.LENGTH_LONG).show();
            } else Toast.makeText(SettingPageActivity.this, "已保存", Toast.LENGTH_SHORT).show();
            finish();
        } });
        text("「持续展示思考内容」保存后立即重载页面生效；「中文思考」会改系统提示词并重启引擎生效。");
    }

    void configPage() {
        section("配置文件 cordis.patch.yml");
        text("路径：/data/user/0/dev.dsh.mobile/files/dsh-home/profiles/web/cordis.patch.yml\n（App 私有目录，文件管理器打不开；请导出到 Download 后用文件管理器编辑，再导入回来）");
        button("导出到 Download（可在文件管理器编辑）", new Runnable() { public void run() {
            if (MainActivity.current != null) MainActivity.current.exportConfigFile();
        } });
        button("从文件管理器导入并重启引擎", new Runnable() { public void run() {
            try {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                startActivityForResult(i, 1007);
            } catch (Throwable t) { Toast.makeText(SettingPageActivity.this, "打不开文件选择器：" + t, Toast.LENGTH_SHORT).show(); }
        } });
    }

    void usagePage() {
        section("用量");
        text("用量与余额由 DeepSeek 账号系统提供，可在官方账号菜单 / 官方设置中查看。");
        row("打开官方账号菜单", "查看用量 / 余额 / 退出登录", new Runnable() { public void run() { openOfficialAndFinish("Ther"); } });
        row("打开官方设置", "模型 / 账号相关设置", new Runnable() { public void run() { openOfficialAndFinish("设置"); } });
    }

    void permissionPage() {
        section("手机权限与通道");
        final boolean notif = ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).areNotificationsEnabled();
        row("通知权限", notif ? "已允许" : "未允许（引擎常驻通知需要）", new Runnable() { public void run() {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 1004);
                Toast.makeText(SettingPageActivity.this, "请在系统弹窗中允许通知", Toast.LENGTH_SHORT).show();
            } else Toast.makeText(SettingPageActivity.this, "当前系统无需申请通知权限", Toast.LENGTH_SHORT).show();
        } });
        final boolean ignoring = ((PowerManager) getSystemService(POWER_SERVICE)).isIgnoringBatteryOptimizations(getPackageName());
        row("电池优化", ignoring ? "已忽略（后台保活，启动更快）" : "未忽略（建议关闭电池优化）", new Runnable() { public void run() {
            try {
                Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                i.setData(Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } catch (Throwable t) { Toast.makeText(SettingPageActivity.this, "打不开电池优化设置：" + t, Toast.LENGTH_SHORT).show(); }
        } });
        DeviceBridge db = MainActivity.current == null ? null : MainActivity.current.deviceBridge;
        row("Shizuku 授权（可选）", db != null ? db.shizukuStatusJson() : "不可用", new Runnable() { public void run() {
            try {
                String r = MainActivity.current != null && MainActivity.current.deviceBridge != null ? MainActivity.current.deviceBridge.requestShizuku() : "{\"error\":\"no_bridge\"}";
                Toast.makeText(SettingPageActivity.this, "Shizuku：" + r, Toast.LENGTH_LONG).show();
            } catch (Throwable t) { Toast.makeText(SettingPageActivity.this, "请求失败：" + t, Toast.LENGTH_SHORT).show(); }
        } });
        row("无障碍屏幕助手", DshAccessibilityService.isRunning() ? "已开启" : "未开启（点击自动开启：内嵌 ADB / Shizuku）", new Runnable() { public void run() {
            if (DshAccessibilityService.isRunning()) { Toast.makeText(SettingPageActivity.this, "无障碍屏幕助手已开启", Toast.LENGTH_SHORT).show(); return; }
            if (MainActivity.current != null && MainActivity.current.deviceBridge != null) {
                final MainActivity mm = MainActivity.current;
                Toast.makeText(SettingPageActivity.this, "正在自动开启无障碍…", Toast.LENGTH_SHORT).show();
                new Thread(new Runnable() { @Override public void run() {
                    final String r = mm.deviceBridge.autoEnableAccessibility();
                    runOnUiThread(new Runnable() { @Override public void run() {
                        Toast.makeText(SettingPageActivity.this, r.startsWith("{\"ok\":true") ? "无障碍屏幕助手已开启" : "自动开启失败，请到系统无障碍设置手动开启", Toast.LENGTH_LONG).show();
                    } });
                } }).start();
            }
        } });
        row("内嵌 ADB 通道", "保持无线调试开启；点击测试", new Runnable() { public void run() {
            final MainActivity mm = MainActivity.current;
            if (mm == null || mm.deviceBridge == null) return;
            Toast.makeText(SettingPageActivity.this, "正在测试内嵌 ADB…", Toast.LENGTH_SHORT).show();
            new Thread(new Runnable() { @Override public void run() {
                final String r = mm.deviceBridge.runEmbeddedAdb("id", 12000);
                runOnUiThread(new Runnable() { @Override public void run() {
                    Toast.makeText(SettingPageActivity.this, r != null && r.contains("\"code\":0") ? "内嵌 ADB 可用（uid=2000）" : ("内嵌 ADB 不可用：" + r), Toast.LENGTH_LONG).show();
                } });
            } }).start();
        } });
        final boolean lan = new File(getFilesDir(), ".lan-access").exists();
        row("局域网访问（电脑浏览器访问手机 DSH）", lan ? "已开启（同一 WiFi 有效，含令牌）" : "未开启", new Runnable() { public void run() {
            boolean cur = new File(getFilesDir(), ".lan-access").exists();
            try {
                if (cur) new File(getFilesDir(), ".lan-access").delete();
                else new File(getFilesDir(), ".lan-access").createNewFile();
            } catch (Throwable t) {}
            if (MainActivity.current != null) MainActivity.current.restartEngine();
            Toast.makeText(SettingPageActivity.this, cur ? "已关闭局域网访问，正在重启引擎…" : "已开启局域网访问，正在重启引擎…", Toast.LENGTH_LONG).show();
            finish();
        } });
        text("提示：内嵌无线 ADB（保持无线调试开启）优先，无需 Shizuku；Shizuku 仅在 ADB 通道不可用时回退。");
    }

    void aboutPage() {
        section("版本信息");
        String ver = "";
        try { ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Throwable t) {}
        String eng = "";
        try { File vf = new File(getFilesDir(), "engine/engine-version.txt"); if (vf.exists()) eng = new String(Files.readAllBytes(vf.toPath()), StandardCharsets.UTF_8).trim(); } catch (Throwable t) {}
        text("DSH Mobile " + (ver == null ? "" : ver) + "（dev.dsh.mobile）\n引擎：" + (eng.isEmpty() ? "?" : eng) + "\nNode 运行时：libnodejs.so（Termux Node 24.24）");
        section("引擎工具");
        final TextView out = new TextView(this);
        out.setTextSize(12);
        out.setTextColor(0xFF555A60);
        out.setPadding(dp(4), dp(8), dp(4), dp(8));
        out.setTextIsSelectable(true);
        boolean needOut = "1".equals(getIntent() == null ? null : getIntent().getStringExtra("show"));
        if (needOut) body.addView(out);
        button("引擎自检", new Runnable() { public void run() {
            if (!showOut(out)) body.addView(out);
            out.setText(MainActivity.current != null ? MainActivity.current.engineCheckReport() : "主界面未就绪");
        } });
        button("检查官方更新", new Runnable() { public void run() {
            if (!showOut(out)) body.addView(out);
            out.setText("正在检查官方更新…");
            final SettingPageActivity self = SettingPageActivity.this;
            new Thread(new Runnable() { @Override public void run() {
                String msg;
                try {
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL("https://registry.npmjs.org/-/package/@deepseek-ai~dsh/dist-tags").openConnection();
                    c.setConnectTimeout(10000); c.setReadTimeout(10000);
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    java.io.InputStream in = c.getInputStream();
                    byte[] buf = new byte[4096]; int n; while ((n = in.read(buf)) > 0) bo.write(buf, 0, n); in.close();
                    String s = bo.toString("UTF-8");
                    String cur = "";
                    try { File vf = new File(self.getFilesDir(), "engine/engine-version.txt"); if (vf.exists()) cur = new String(Files.readAllBytes(vf.toPath()), StandardCharsets.UTF_8).trim(); } catch (Throwable t) {}
                    msg = "当前内置引擎：" + cur + "\n\nnpm @deepseek-ai/dsh dist-tags：\n" + s;
                } catch (Throwable t) { msg = "检查更新失败：" + t; }
                final String fm = msg;
                self.runOnUiThread(new Runnable() { @Override public void run() { out.setText(fm); } });
            } }).start();
        } });
        button("查看引擎日志", new Runnable() { public void run() {
            if (!showOut(out)) body.addView(out);
            File lf = MainActivity.current != null ? MainActivity.logFile(MainActivity.current) : null;
            out.setText(lf != null ? MainActivity.tail(lf, 30) : "(主界面未就绪)");
        } });
        button("重启引擎", new Runnable() { public void run() {
            if (MainActivity.current != null) MainActivity.current.restartEngine();
            Toast.makeText(SettingPageActivity.this, "正在重启引擎…", Toast.LENGTH_SHORT).show();
        } });
        button("导出数据备份（zip）", new Runnable() { public void run() {
            if (MainActivity.current != null) MainActivity.current.backupDataZip();
        } });
        button("导入数据备份（zip）", new Runnable() { public void run() {
            try {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                startActivityForResult(i, 1008);
            } catch (Throwable t) { Toast.makeText(SettingPageActivity.this, "打不开文件选择器：" + t, Toast.LENGTH_SHORT).show(); }
        } });
        button("重新解压引擎（修复）", new Runnable() { public void run() {
            if (MainActivity.current != null) MainActivity.current.repairEngineFromApk();
            Toast.makeText(SettingPageActivity.this, "开始重新解压引擎，完成后自动重启…", Toast.LENGTH_LONG).show();
        } });
    }

    boolean showOut(View v) { return v != null && v.getParent() == null; }

    // ---- prompt file helpers (same logic as SettingsActivity) ----
    String readSystemPromptText() {
        try {
            File p = new File(new File(new File(getFilesDir(), "dsh-home"), "profiles/web"), "cordis.patch.yml");
            String s = new String(Files.readAllBytes(p.toPath()), StandardCharsets.UTF_8);
            int i = s.indexOf("personaPrefix:");
            if (i < 0) return "";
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
            return sb.toString().trim();
        } catch (Throwable t) { return ""; }
    }

    String writeSystemPromptText(String text) {
        try {
            File p = new File(new File(new File(getFilesDir(), "dsh-home"), "profiles/web"), "cordis.patch.yml");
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

    String applyCnThink(boolean on) {
        String t = readSystemPromptText();
        if (on) {
            if (t.contains(CN_THINK_SENTENCE)) return null;
            if (t.contains(CN_THINK_OFF)) t = t.replace(CN_THINK_OFF, CN_THINK_SENTENCE);
            else t = t + "\n" + CN_THINK_SENTENCE;
        } else {
            if (!t.contains(CN_THINK_SENTENCE)) return null;
            t = t.replace(CN_THINK_SENTENCE, CN_THINK_OFF);
        }
        return writeSystemPromptText(t);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode == 1007) {
            if (MainActivity.current != null) MainActivity.current.importConfigFile(data.getData());
            Toast.makeText(this, "已导入配置文件，正在重启引擎…", Toast.LENGTH_LONG).show();
            finish();
        } else if (requestCode == 1008) {
            if (MainActivity.current != null) MainActivity.current.importBackupZip(data.getData());
            Toast.makeText(this, "开始导入数据备份…", Toast.LENGTH_LONG).show();
        }
    }
}
