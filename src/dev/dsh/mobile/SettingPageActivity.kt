package dev.dsh.mobile

import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files

/** Every settings sub-page (Kotlin rewrite on the shared Ui design system). */
class SettingPageActivity : Activity() {
    private var body: LinearLayout? = null
    private var titleView: TextView? = null
    private var pageKey = ""
    private var modeEditId: String? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val page = intent?.getStringExtra("page") ?: ""
        pageKey = page
        val root = FrameLayout(this)
        root.setBackgroundColor(Ui.BG)
        Ui.systemBars(this, root)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        val hdr = Ui.header(this, titleOf(page)) { handlePageBack() }
        titleView = hdr.getChildAt(1) as? TextView
        col.addView(hdr)
        val sv = android.widget.ScrollView(this)
        val bd = LinearLayout(this)
        bd.orientation = LinearLayout.VERTICAL
        bd.setPadding(Ui.dp(this, 18), Ui.dp(this, 4), Ui.dp(this, 18), Ui.dp(this, 28))
        sv.addView(bd)
        col.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(col, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(root)
        body = bd
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT
            ) { handlePageBack() }
        }
        try {
            when (page) {
                "account" -> accountPage()
                "official" -> officialPage()
                "model" -> modelPage()
                "ability" -> abilityPage()
                "extension" -> extensionPage()
                "mode" -> modePage()
                "prompt" -> promptPage()
                "think" -> thinkPage()
                "config" -> configPage()
                "usage" -> usagePage()
                "permission" -> permissionPage()
                "about" -> aboutPage()
            }
        } catch (t: Throwable) {
            text("加载失败：$t")
        }
    }

    // ---- Ui helpers (same design system as every page) ----
    private fun text(s: String) = Ui.text(this, body!!, s)
    private fun section(s: String) = Ui.section(this, body!!, s)
    private fun row(title: String, sub: String?, onClick: (() -> Unit)? = null): TextView =
        Ui.row(this, body!!, 0, title, sub, onClick)
    private fun button(label: String, primary: Boolean = false, onClick: () -> Unit) =
        Ui.button(this, body!!, label, primary, onClick)

    private fun loggedIn(): Boolean = try {
        val c = File(filesDir, "dsh-home/.credentials.yaml")
        c.exists() && c.length() > 900
    } catch (t: Throwable) {
        false
    }

    private fun handlePageBack() {
        if ("mode" == pageKey && modeEditId != null) {
            modeEditId = null
            buildModeList()
            return
        }
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        handlePageBack()
    }

    private fun openOfficialAndFinish(kw: String) {
        MainActivity.current?.openOfficial(kw)
        finish()
        try { SettingsActivity.current?.finish() } catch (t: Throwable) {}
    }

    // ---- pages ----
    private fun accountPage() {
        section("账号")
        row("登录状态", if (loggedIn()) "已登录" else "未登录（可在官方界面登录）")
        row("打开官方账号菜单", "账号菜单：设置 / 意见反馈 / 退出登录") { openOfficialAndFinish("Ther") }
        row("打开官方设置", "账号 / 模型 / 插件") { openOfficialAndFinish("设置") }
        text("账号、余额与用量由 DeepSeek 账号系统提供，进入官方界面后即可查看与操作。")
    }

    private fun officialPage() {
        section("官方 Web 设置（账号 / 模型 / 用量 / 插件）")
        row("打开官方设置页", "账号与余额、充值、用量、模型与 API Key、通用设置等") { openOfficialAndFinish("设置") }
        row("打开官方账号菜单", "账号菜单：设置 / 意见反馈 / 退出登录") { openOfficialAndFinish("Ther") }
        row("打开官方插件页", "安装 / 管理网上插件") { openOfficialAndFinish("插件") }
        text("账号与余额、模型服务、用量这些都在同一个官方设置面板里，已合并到这一页。")
    }

    private fun modelPage() {
        section("模型服务")
        row("账号", if (loggedIn()) "已登录（DeepSeek 账号）" else "未登录")
        row("模型列表", "DeepSeek-V4.1-Flash / DeepSeek-V4-Pro（以官方列表为准）")
        row("打开官方模型设置", "在官方设置里配置模型 / API Key") { openOfficialAndFinish("设置") }
        text("在对话输入框底部也可点击当前模型名切换模型（选择模型）。")
    }

    private fun abilityPage() {
        section("能力与连接状态")
        val mm = MainActivity.current
        val db = mm?.deviceBridge
        row("Shizuku", db?.shizukuStatusJson() ?: "不可用")
        row("无障碍屏幕助手", DshAccessibilityService.statusJson()) {
            if (!DshAccessibilityService.isRunning() && mm != null && mm.deviceBridge != null) {
                Toast.makeText(this, "正在自动开启无障碍…", Toast.LENGTH_SHORT).show()
                Thread {
                    val r = mm.deviceBridge.autoEnableAccessibility()
                    runOnUiThread {
                        Toast.makeText(this, if (r.startsWith("{\"ok\":true")) "无障碍屏幕助手已开启" else "自动开启失败：$r", Toast.LENGTH_LONG).show()
                    }
                }.start()
            } else Toast.makeText(this, "无障碍屏幕助手已开启", Toast.LENGTH_SHORT).show()
        }
        row("设备桥", "http://127.0.0.1:38472 运行中（本地，令牌保护）")
        row("内嵌 ADB 通道", "点击测试（需要保持「无线调试」开启）") {
            Toast.makeText(this, "正在测试内嵌 ADB…", Toast.LENGTH_SHORT).show()
            if (mm == null || mm.deviceBridge == null) return@row
            Thread {
                val r = mm.deviceBridge.runEmbeddedAdb("id", 12000)
                runOnUiThread {
                    val msg = if (r != null && r.contains("\"code\":0")) "内嵌 ADB 可用（uid=2000）" else "内嵌 ADB 不可用：$r"
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            }.start()
        }
        row("虚拟屏", "AI 工具 vscreen_start / vscreen_launch / vscreen_shot 等可用")
        row("Termux", "经内嵌 ADB / Shizuku 的 run-as com.termux 调用")
        text("提示：优先使用内嵌无线 ADB 通道（不依赖 Shizuku）；Shizuku 仅作为回退。保持无线调试开启。")
    }

    private fun extensionPage() {
        section("扩展 / 插件")
        row("打开官方插件页", "安装 / 管理网上插件") { openOfficialAndFinish("插件") }
        row("打开 DSH 插件商店（内置网页）", "dshplugin.store") {
            try {
                MainActivity.current?.showWebPage("https://www.dshplugin.store/")
                finish()
                try { SettingsActivity.current?.finish() } catch (t: Throwable) {}
            } catch (t: Throwable) {
                Toast.makeText(this, "打开失败：$t", Toast.LENGTH_SHORT).show()
            }
        }
        row("AI 自扩展（新增按钮 / 功能）", "在对话里直接说：给我加一个按钮 / 写个插件实现某功能") {
            Toast.makeText(this, "可以在对话里说：用 ui_add_button 给我加一个「xxx」按钮；或者写个 Cordis 插件实现某功能", Toast.LENGTH_LONG).show()
        }
        row("清空 AI 添加的按钮", "删除 files/ui-buttons.json 里的快捷按钮") {
            try {
                MainActivity.writeText(File(filesDir, "ui-buttons.json"), "[]")
                MainActivity.current?.applyAiButtons()
                Toast.makeText(this, "已清空 AI 添加的按钮", Toast.LENGTH_SHORT).show()
            } catch (t: Throwable) {
                Toast.makeText(this, "清空失败：$t", Toast.LENGTH_SHORT).show()
            }
        }
        text("简单按钮由 AI 用 ui_add_button 工具添加到界面；复杂功能可写官方 Cordis 插件（client.js 可注册按钮/设置项/侧栏页）放进 profile 插件目录并重启引擎。")
    }

    // ---- 会话模式 ----
    private fun modesFile() = File(filesDir, "session-modes.json")
    private fun modeCurrentId(): String = try {
        getSharedPreferences("dsh_mobile", MODE_PRIVATE).getString("mode_current", "default") ?: "default"
    } catch (t: Throwable) { "default" }
    private fun setModeCurrentId(id: String?) {
        try { getSharedPreferences("dsh_mobile", MODE_PRIVATE).edit().putString("mode_current", id ?: "default").commit() } catch (t: Throwable) {}
    }
    private fun modeJson(id: String, name: String, prompt: String): JSONObject {
        val o = JSONObject()
        try { o.put("id", id); o.put("name", name); o.put("prompt", prompt); o.put("icon", "default"); o.put("skills", true) } catch (t: Throwable) {}
        return o
    }
    private fun saveModes(a: JSONArray) {
        try { Files.write(modesFile().toPath(), a.toString(2).toByteArray(StandardCharsets.UTF_8)) } catch (t: Throwable) {}
    }
    private fun loadModes(): JSONArray {
        try {
            val f = modesFile()
            if (!f.exists()) {
                val seed = JSONArray()
                seed.put(modeJson("u_56eed60b", "考公答题", "本会话是考公备考模式。用户发题时先加载 gongkao-answering 技能，严格执行铁律：先联网查证讲解内容、计算题写完整过程、政策题依现行政策原文、作答后强制复核、每个答案的细节都讲解、并写入 \$DSH_HOME/memory/gongkao 记录、逐题讲解无论正确与否。回答先给答案和要点，结果写进记录。"))
                seed.put(modeJson("u_d2c05b0e", "命理分析", "本会话是命理分析模式。涉及八字、六爻、姓名时先加载 zhouyi-bazi-name 技能，先读 \$DSH_HOME/memory/mingli-profile.md，再用本机脚本排盘，按「先算准、再解读、不吓人」的顺序输出，只作传统文化参考。"))
                seed.put(modeJson("u_h1f1c9d2", "HiFi 选耳机", "本会话是 HiFi 器材顾问模式。用户问耳机/耳塞/前端/线材/耳套搭配时，先加载 hifi-advice 技能，按其铁律执行：最多问两个问题（已有设备与换线情况、预算），先联网核实参数与价格，先给结论再给频段依据，不编造测量数据，区分「单元参数强」与「适合你的音乐」。输出用技能里的六段模板（结论/频段依据表/互补或重叠/搭配建议/验证曲目/来源链接），末尾附来源链接。设备档案见 \$DSH_HOME/memory/hifi-profile.md。"))
                saveModes(seed)
                return seed
            }
            return JSONArray(String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8))
        } catch (t: Throwable) { return JSONArray() }
    }
    private fun removeModeBlock(t0: String): String {
        var t = t0
        try {
            val s = t.indexOf("<!--DSH_MODE-->")
            val e = t.indexOf("<!--/DSH_MODE-->")
            if (s >= 0 && e > s) {
                t = (t.substring(0, s) + t.substring(e + "<!--/DSH_MODE-->".length)).trim()
            }
        } catch (th: Throwable) {}
        return t
    }
    /** Writes the mode prompt into the system prompt (personaPrefix) and restarts the engine.
     *  Returns false (no restart) when the mode is already active, to avoid needless restarts. */
    private fun applyMode(id: String, name: String, prompt: String): Boolean {
        val same = id == modeCurrentId() && (prompt.trim().isEmpty() || readSystemPromptText().contains("【会话模式：$name】"))
        if (same) { setModeCurrentId(id); return false }
        var t = readSystemPromptText()
        t = removeModeBlock(t)
        if (prompt.trim().isNotEmpty()) {
            t = t + "\n\n<!--DSH_MODE-->\n【会话模式：$name】\n${prompt.trim()}\n<!--/DSH_MODE-->"
        }
        writeSystemPromptText(t)
        setModeCurrentId(id)
        MainActivity.current?.restartEngine()
        return true
    }

    private fun buildModeList() {
        modeEditId = null
        titleView?.text = "会话模式"
        body!!.removeAllViews()
        section("当前模式")
        val cur = modeCurrentId()
        var curName = builtinName(cur)
        var curPrompt = builtinPrompt(cur)
        val arr = loadModes()
        for (i in 0 until arr.length()) {
            try {
                val o = arr.getJSONObject(i)
                if (cur == o.optString("id")) { curName = o.optString("name"); curPrompt = o.optString("prompt") }
            } catch (t: Throwable) {}
        }
        text("当前：$curName" + if (curPrompt.isEmpty()) "（未附加模式提示词）" else "（模式提示词已写入系统提示词，引擎重启后生效）")
        section("内置模式（点击选择）")
        for (bid in BUILTIN_IDS) {
            row(builtinName(bid) + if (cur == bid) "  ▶ 当前" else "", builtinSummary(bid)) {
                val restarted = applyMode(bid, builtinName(bid), builtinPrompt(bid))
                Toast.makeText(this, if (restarted) "已选择「${builtinName(bid)}」并重启引擎…" else "已是当前模式：${builtinName(bid)}", Toast.LENGTH_LONG).show()
                buildModeList()
            }
        }
        section("自定义模式（点击编辑）")
        if (arr.length() == 0) text("还没有自定义模式，点下方「新建模式」。")
        for (i in 0 until arr.length()) {
            try {
                val o = arr.getJSONObject(i)
                val oid = o.optString("id")
                val oname = o.optString("name", "")
                row((if (oname.isEmpty()) "（未命名）" else oname) + if (cur == oid) "  ▶ 当前" else "", "提示词 ${o.optString("prompt", "").length} 字 · 点击编辑") {
                    modeEditId = oid
                    buildModeEditor(oid)
                }
            } catch (t: Throwable) {}
        }
        row("＋ 新建模式", "添加一个新的会话模式") {
            val id = "u_" + java.lang.Long.toHexString(System.currentTimeMillis())
            val a2 = loadModes()
            a2.put(modeJson(id, "", ""))
            saveModes(a2)
            modeEditId = id
            buildModeEditor(id)
        }
        text("旧 DSH-Android 的「考公答题 / 命理分析 / HiFi 选耳机」已自动迁入（首次打开本页时写入 files/session-modes.json）。选择模式会把它的提示词以块形式追加进系统提示词 personaPrefix 并重启引擎，可在「系统提示词」页查看。")
    }

    private fun buildModeEditor(id: String) {
        body!!.removeAllViews()
        var obj: JSONObject? = null
        val arr = loadModes()
        for (i in 0 until arr.length()) {
            try { if (id == arr.getJSONObject(i).optString("id")) { obj = arr.getJSONObject(i); break } } catch (t: Throwable) {}
        }
        if (obj == null) { modeEditId = null; buildModeList(); return }
        val name0 = obj.optString("name")
        val prompt0 = obj.optString("prompt")
        titleView?.text = "编辑模式 · " + if (name0.isEmpty()) "（未命名）" else name0
        section("名称")
        val nameEt = EditText(this)
        nameEt.setText(name0)
        nameEt.setTextSize(16f)
        nameEt.setTextColor(Ui.ROW_TITLE)
        nameEt.isSingleLine = true
        nameEt.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10))
        nameEt.background = Ui.round(Ui.FIELD_BG, Ui.dp(this, 12).toFloat(), Ui.dp(this, 1).toFloat(), Ui.FIELD_STROKE)
        body!!.addView(nameEt, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        section("额外系统提示词（model-facing）")
        val promptEt = EditText(this)
        promptEt.setText(prompt0)
        promptEt.setTextSize(14f)
        promptEt.setTextColor(Ui.ROW_TITLE)
        promptEt.gravity = Gravity.TOP or Gravity.START
        promptEt.minLines = 9
        promptEt.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12))
        promptEt.background = Ui.round(Ui.FIELD_BG, Ui.dp(this, 14).toFloat(), Ui.dp(this, 1).toFloat(), Ui.FIELD_STROKE)
        val plp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 240))
        plp.topMargin = Ui.dp(this, 8)
        body!!.addView(promptEt, plp)
        button("保存") {
            val nm = nameEt.text.toString().trim()
            val pm = promptEt.text.toString().trim()
            val a3 = loadModes()
            val curMode = id == modeCurrentId()
            for (i in 0 until a3.length()) {
                try { val o = a3.getJSONObject(i); if (id == o.optString("id")) { o.put("name", nm); o.put("prompt", pm); break } } catch (t: Throwable) {}
            }
            saveModes(a3)
            val restarted = if (curMode) applyMode(id, nm, pm) else false
            Toast.makeText(this, "已保存" + if (restarted) "（当前模式已同步并重启引擎…）" else if (curMode) "（已是当前模式）" else "", Toast.LENGTH_LONG).show()
            modeEditId = null
            buildModeList()
        }
        button("设为当前模式并重启引擎") {
            val nm = nameEt.text.toString().trim()
            val pm = promptEt.text.toString().trim()
            val a3 = loadModes()
            for (i in 0 until a3.length()) {
                try { val o = a3.getJSONObject(i); if (id == o.optString("id")) { o.put("name", nm); o.put("prompt", pm); break } } catch (t: Throwable) {}
            }
            saveModes(a3)
            val restarted = applyMode(id, nm, pm)
            Toast.makeText(this, "已设为当前模式：$nm" + if (restarted) "（已重启引擎…）" else "（无需重启）", Toast.LENGTH_LONG).show()
            modeEditId = null
            buildModeList()
        }
        button("复制为副本") {
            val nm = nameEt.text.toString().trim()
            val pm = promptEt.text.toString().trim()
            val nid = "u_" + java.lang.Long.toHexString(System.currentTimeMillis())
            val a3 = loadModes()
            a3.put(modeJson(nid, (if (nm.isEmpty()) "未命名" else nm) + " 副本", pm))
            saveModes(a3)
            Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show()
            modeEditId = null
            buildModeList()
        }
        button("删除此模式") {
            AlertDialog.Builder(this).setTitle("删除模式").setMessage("删除 " + (if (name0.isEmpty()) "未命名" else name0) + "？")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除") { _, _ ->
                    val a3 = loadModes()
                    val b3 = JSONArray()
                    for (i in 0 until a3.length()) {
                        try { val o = a3.getJSONObject(i); if (id != o.optString("id")) b3.put(o) } catch (t: Throwable) {}
                    }
                    saveModes(b3)
                    if (id == modeCurrentId()) applyMode("default", "默认", "")
                    Toast.makeText(this, "已删除", Toast.LENGTH_SHORT).show()
                    modeEditId = null
                    buildModeList()
                }.show()
        }
        button("返回列表") { modeEditId = null; buildModeList() }
        text("提示：选择模式后引擎会重启，对话的系统提示词里会带上该模式的提示词块（<!--DSH_MODE--> ... <!--/DSH_MODE-->）。")
    }

    private fun modePage() { buildModeList() }

    private fun promptPage() {
        section("系统提示词（personaPrefix）")
        val et = EditText(this)
        et.setText(readSystemPromptText())
        et.setTextSize(14f)
        et.setTextColor(Ui.ROW_TITLE)
        et.gravity = Gravity.TOP or Gravity.START
        et.minLines = 14
        et.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12))
        et.background = Ui.round(Ui.FIELD_BG, Ui.dp(this, 14).toFloat(), Ui.dp(this, 1).toFloat(), Ui.FIELD_STROKE)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 420))
        lp.topMargin = Ui.dp(this, 8)
        body!!.addView(et, lp)
        button("保存并重启引擎") {
            val t = et.text.toString().trim()
            if (t.isEmpty()) { Toast.makeText(this, "提示词不能为空", Toast.LENGTH_SHORT).show(); return@button }
            val err = writeSystemPromptText(t)
            if (err != null) { Toast.makeText(this, "保存失败：$err", Toast.LENGTH_LONG).show(); return@button }
            MainActivity.current?.restartEngine()
            Toast.makeText(this, "已保存并重启引擎…", Toast.LENGTH_LONG).show()
            finish()
        }
        text("修改后保存会自动备份原文件（cordis.patch.yml.bak.<时间>）并重启引擎生效；无需破甲。")
    }

    private fun thinkPage() {
        val sp = getSharedPreferences("dsh_mobile", MODE_PRIVATE)
        val curExp = sp.getBoolean("expand_think", false)
        val curCn = sp.getBoolean("cn_think", true)
        section("思考显示")
        val s1 = Switch(this)
        s1.text = "持续展示具体思考内容（自动展开思考块）"
        s1.textSize = 15f
        s1.setTextColor(Ui.ROW_TITLE)
        s1.isChecked = curExp
        s1.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10))
        body!!.addView(s1)
        val s2 = Switch(this)
        s2.text = "中文思考（内部推理用简体中文）"
        s2.textSize = 15f
        s2.setTextColor(Ui.ROW_TITLE)
        s2.isChecked = curCn
        s2.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10))
        body!!.addView(s2)
        button("保存并应用") {
            val exp = s1.isChecked
            val cn = s2.isChecked
            sp.edit().putBoolean("expand_think", exp).putBoolean("cn_think", cn).apply()
            val cnChanged = cn != curCn
            val exChanged = exp != curExp
            if (cnChanged) {
                val err = applyCnThink(cn)
                if (err != null) { Toast.makeText(this, "保存失败：$err", Toast.LENGTH_LONG).show(); return@button }
                MainActivity.current?.restartEngine()
                Toast.makeText(this, "已保存中文思考设置，正在重启引擎…", Toast.LENGTH_LONG).show()
            } else if (exChanged) {
                MainActivity.current?.reloadWeb()
                Toast.makeText(this, if (exp) "已开启：持续展示思考内容" else "已关闭：思考内容默认折叠", Toast.LENGTH_LONG).show()
            } else Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show()
            finish()
        }
        text("「持续展示思考内容」保存后立即重载页面生效；「中文思考」会改系统提示词并重启引擎生效。")
    }

    private fun configPage() {
        section("配置文件 cordis.patch.yml")
        text("路径：/data/user/0/dev.dsh.mobile/files/dsh-home/profiles/web/cordis.patch.yml\n（App 私有目录，文件管理器打不开；请导出到 Download 后用文件管理器编辑，再导入回来）")
        button("导出到 Download（可在文件管理器编辑）") { MainActivity.current?.exportConfigFile() }
        button("从文件管理器导入并重启引擎") {
            try {
                val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
                i.addCategory(Intent.CATEGORY_OPENABLE)
                i.type = "*/*"
                startActivityForResult(i, 1007)
            } catch (t: Throwable) {
                Toast.makeText(this, "打不开文件选择器：$t", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun usagePage() {
        section("用量")
        text("用量与余额由 DeepSeek 账号系统提供，可在官方账号菜单 / 官方设置中查看。")
        row("打开官方账号菜单", "查看用量 / 余额 / 退出登录") { openOfficialAndFinish("Ther") }
        row("打开官方设置", "模型 / 账号相关设置") { openOfficialAndFinish("设置") }
    }

    private fun permissionPage() {
        section("手机权限与通道")
        val notif = (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).areNotificationsEnabled()
        row("通知权限", if (notif) "已允许" else "未允许（引擎常驻通知需要）") {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1004)
                Toast.makeText(this, "请在系统弹窗中允许通知", Toast.LENGTH_SHORT).show()
            } else Toast.makeText(this, "当前系统无需申请通知权限", Toast.LENGTH_SHORT).show()
        }
        val ignoring = (getSystemService(POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)
        row("电池优化", if (ignoring) "已忽略（后台保活，启动更快）" else "未忽略（建议关闭电池优化）") {
            try {
                val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                i.data = Uri.parse("package:$packageName")
                startActivity(i)
            } catch (t: Throwable) {
                Toast.makeText(this, "打不开电池优化设置：$t", Toast.LENGTH_SHORT).show()
            }
        }
        val mm = MainActivity.current
        val db = mm?.deviceBridge
        row("Shizuku 授权（可选）", db?.shizukuStatusJson() ?: "不可用") {
            try {
                val r = if (mm != null && mm.deviceBridge != null) mm.deviceBridge.requestShizuku() else "{\"error\":\"no_bridge\"}"
                Toast.makeText(this, "Shizuku：$r", Toast.LENGTH_LONG).show()
            } catch (t: Throwable) {
                Toast.makeText(this, "请求失败：$t", Toast.LENGTH_SHORT).show()
            }
        }
        row("无障碍屏幕助手", if (DshAccessibilityService.isRunning()) "已开启" else "未开启（点击自动开启：内嵌 ADB / Shizuku）") {
            if (DshAccessibilityService.isRunning()) { Toast.makeText(this, "无障碍屏幕助手已开启", Toast.LENGTH_SHORT).show(); return@row }
            if (mm != null && mm.deviceBridge != null) {
                Toast.makeText(this, "正在自动开启无障碍…", Toast.LENGTH_SHORT).show()
                Thread {
                    val r = mm.deviceBridge.autoEnableAccessibility()
                    runOnUiThread {
                        Toast.makeText(this, if (r.startsWith("{\"ok\":true")) "无障碍屏幕助手已开启" else "自动开启失败，请到系统无障碍设置手动开启", Toast.LENGTH_LONG).show()
                    }
                }.start()
            }
        }
        row("内嵌 ADB 通道", "保持无线调试开启；点击测试") {
            if (mm == null || mm.deviceBridge == null) return@row
            Toast.makeText(this, "正在测试内嵌 ADB…", Toast.LENGTH_SHORT).show()
            Thread {
                val r = mm.deviceBridge.runEmbeddedAdb("id", 12000)
                runOnUiThread {
                    Toast.makeText(this, if (r != null && r.contains("\"code\":0")) "内嵌 ADB 可用（uid=2000）" else "内嵌 ADB 不可用：$r", Toast.LENGTH_LONG).show()
                }
            }.start()
        }
        val lan = File(filesDir, ".lan-access").exists()
        row("局域网访问（手机/平板/电脑浏览器访问本机 DSH）", if (lan) "已开启（同一 WiFi 有效，含令牌）" else "未开启") {
            val cur = File(filesDir, ".lan-access").exists()
            try {
                if (cur) File(filesDir, ".lan-access").delete() else File(filesDir, ".lan-access").createNewFile()
            } catch (t: Throwable) {}
            MainActivity.current?.restartEngine()
            Toast.makeText(this, if (cur) "已关闭局域网访问，正在重启引擎…" else "已开启局域网访问，正在重启引擎…", Toast.LENGTH_LONG).show()
            finish()
        }
        if (lan) {
            var eu = ""
            try { eu = String(java.nio.file.Files.readAllBytes(File(filesDir, "engine-url.txt").toPath()), StandardCharsets.UTF_8).trim() } catch (t: Throwable) {}
            if (eu.startsWith("http")) {
                var lanUrl = eu
                try {
                    val host = MainActivity.lanIp()
                    if (host != null) lanUrl = lanUrl.replace("127.0.0.1", host).replace("localhost", host)
                } catch (t: Throwable) {}
                var acctCode = MainActivity.current?.getAccountCode() ?: ""
                if (acctCode.isEmpty()) MainActivity.current?.refreshAccountCodeAsync()
                if (acctCode.isNotEmpty()) {
                    lanUrl = lanUrl + (if (lanUrl.contains("?")) "&" else "?") + "dshAccount=" + acctCode
                }
                text("本机 DSH 地址（同一 WiFi 下可用；地址自带本机账号标识）：\n" + lanUrl
                        + (if (acctCode.isEmpty()) "\n（账号标识还没读取好，请稍等再重新进入本页；没有账号标识的地址不能互联）" else "\n（对方必须是同一个 DeepSeek 账号，否则会被拒绝）"))
                button("复制本机 DSH 地址") {
                    try {
                        val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("DSH Mobile", lanUrl))
                        Toast.makeText(this, "已复制本机 DSH 地址", Toast.LENGTH_SHORT).show()
                    } catch (t: Throwable) { Toast.makeText(this, "复制失败：$t", Toast.LENGTH_SHORT).show() }
                }
                button("通过蓝牙 / 微信发送本机地址（交接给对方设备）") {
                    try {
                        val i = Intent(Intent.ACTION_SEND)
                        i.type = "text/plain"
                        i.putExtra(Intent.EXTRA_TEXT, lanUrl + "\n（在对方设备的 DSH Mobile：设置 → 手机权限 → 打开其他设备的 DSH，粘贴此地址即可互相操作）")
                        startActivity(Intent.createChooser(i, "通过蓝牙/其他应用发送 DSH 地址"))
                    } catch (t: Throwable) { Toast.makeText(this, "分享失败：$t", Toast.LENGTH_SHORT).show() }
                }
            }
        }
        row("打开其他设备的 DSH（仅同账号，局域网互联）", "粘贴对方完整的本机 DSH 地址（含 dshAccount 账号标识）；不同账号会被拒绝") {
            val et = EditText(this)
            et.hint = "http://192.168.1.5:38471/?token=…"
            et.setSingleLine(true)
            AlertDialog.Builder(this).setTitle("打开其他设备的 DSH").setView(et)
                .setNegativeButton("取消", null)
                .setPositiveButton("打开") { _, _ ->
                    val raw = et.text.toString().trim()
                    val u = Regex("https?://\\S+").find(raw)?.value ?: raw
                    if (!u.startsWith("http")) {
                        Toast.makeText(this, "地址需以 http:// 开头", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    val remoteCode = android.net.Uri.parse(u).getQueryParameter("dshAccount") ?: ""
                    if (remoteCode.isEmpty()) {
                        Toast.makeText(this, "这个地址没有同账号标识；请在对方设备使用本页的「复制本机 DSH 地址」或分享按钮", Toast.LENGTH_LONG).show()
                        return@setPositiveButton
                    }
                    Toast.makeText(this, "正在校验 DeepSeek 账号…", Toast.LENGTH_SHORT).show()
                    Thread {
                        val localCode = MainActivity.current?.ensureAccountCodeBlocking() ?: ""
                        runOnUiThread {
                            when {
                                localCode.isEmpty() -> Toast.makeText(this, "本机未登录 DeepSeek 账号，无法互联", Toast.LENGTH_LONG).show()
                                localCode != remoteCode -> Toast.makeText(this, "两台设备不是同一个 DeepSeek 账号，不能互联", Toast.LENGTH_LONG).show()
                                else -> {
                                    try {
                                        MainActivity.current?.showWebPage(u)
                                        finish()
                                        try { SettingsActivity.current?.finish() } catch (t: Throwable) {}
                                    } catch (t: Throwable) { Toast.makeText(this, "打开失败：$t", Toast.LENGTH_SHORT).show() }
                                }
                            }
                        }
                    }.start()
                }.show()
        }
        text("提示：两台设备都开启「局域网访问」（同一 WiFi）后，复制/分享本机地址给对方。互联前会校验 DeepSeek 账号，只有同一账号的设备能打开；不同账号会被拒绝。内嵌无线 ADB 优先，无需 Shizuku。")
    }

    private fun aboutPage() {
        section("版本信息")
        var ver = ""
        try { ver = packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (t: Throwable) {}
        var eng = ""
        try {
            val vf = File(filesDir, "engine/engine-version.txt")
            if (vf.exists()) eng = String(Files.readAllBytes(vf.toPath()), StandardCharsets.UTF_8).trim()
        } catch (t: Throwable) {}
        text("DSH Mobile $ver（dev.dsh.mobile）\n引擎：${eng.ifEmpty { "?" }}\nNode 运行时：libnodejs.so（Termux Node 24.24）")
        section("引擎工具")
        val out = TextView(this)
        out.setTextSize(12f)
        out.setTextColor(0xFF555A60.toInt())
        out.setPadding(Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8))
        out.setTextIsSelectable(true)
        if ("1" == intent?.getStringExtra("show")) body!!.addView(out)
        button("引擎自检") {
            if (showOut(out)) body!!.addView(out)
            out.text = MainActivity.current?.engineCheckReport() ?: "主界面未就绪"
        }
        button("检查官方更新") {
            if (showOut(out)) body!!.addView(out)
            out.text = "正在检查官方更新…"
            Thread {
                var msg: String
                try {
                    val c = java.net.URL("https://registry.npmjs.org/-/package/@deepseek-ai~dsh/dist-tags").openConnection() as java.net.HttpURLConnection
                    c.connectTimeout = 10000
                    c.readTimeout = 10000
                    val bo = java.io.ByteArrayOutputStream()
                    val inp = c.inputStream
                    val buf = ByteArray(4096)
                    var n: Int
                    while (true) { n = inp.read(buf); if (n <= 0) break; bo.write(buf, 0, n) }
                    inp.close()
                    val s = bo.toString("UTF-8")
                    var cur = ""
                    try {
                        val vf = File(filesDir, "engine/engine-version.txt")
                        if (vf.exists()) cur = String(Files.readAllBytes(vf.toPath()), StandardCharsets.UTF_8).trim()
                    } catch (t: Throwable) {}
                    msg = "当前内置引擎：$cur\n\nnpm @deepseek-ai/dsh dist-tags：\n$s"
                } catch (t: Throwable) {
                    msg = "检查更新失败：$t"
                }
                runOnUiThread { out.text = msg }
            }.start()
        }
        button("查看引擎日志") {
            if (showOut(out)) body!!.addView(out)
            val lf = MainActivity.current?.let { MainActivity.logFile(it) }
            out.text = if (lf != null) MainActivity.tail(lf, 30) else "(主界面未就绪)"
        }
        button("重启引擎") {
            MainActivity.current?.restartEngine()
            Toast.makeText(this, "正在重启引擎…", Toast.LENGTH_SHORT).show()
        }
        button("导出数据备份（zip）") { MainActivity.current?.backupDataZip() }
        button("导入数据备份（zip）") {
            try {
                val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
                i.addCategory(Intent.CATEGORY_OPENABLE)
                i.type = "*/*"
                startActivityForResult(i, 1008)
            } catch (t: Throwable) {
                Toast.makeText(this, "打不开文件选择器：$t", Toast.LENGTH_SHORT).show()
            }
        }
        button("重新解压引擎（修复）") {
            MainActivity.current?.repairEngineFromApk()
            Toast.makeText(this, "开始重新解压引擎，完成后自动重启…", Toast.LENGTH_LONG).show()
        }
    }

    private fun showOut(v: View?): Boolean = v != null && v.parent == null

    // ---- prompt file helpers ----
    private fun promptFile() = File(File(File(filesDir, "dsh-home"), "profiles/web"), "cordis.patch.yml")

    fun readSystemPromptText(): String {
        try {
            val p = promptFile()
            val s = String(Files.readAllBytes(p.toPath()), StandardCharsets.UTF_8)
            val i = s.indexOf("personaPrefix:")
            if (i < 0) return ""
            val lineEnd = s.indexOf('\n', i)
            val j = s.indexOf('|', i)
            val start = if (j >= 0 && j < lineEnd + 2) s.indexOf('\n', j) + 1 else lineEnd + 1
            val lines = s.substring(start).split("\n")
            val sb = StringBuilder()
            for (ln in lines) {
                if (ln.trim().isEmpty()) { sb.append("\n"); continue }
                if (!ln.startsWith("      ")) break
                sb.append(ln.substring(6)).append("\n")
            }
            return sb.toString().trim()
        } catch (t: Throwable) { return "" }
    }

    fun writeSystemPromptText(text: String): String? {
        try {
            val p = promptFile()
            val s = String(Files.readAllBytes(p.toPath()), StandardCharsets.UTF_8)
            Files.write(java.nio.file.Paths.get(p.path + ".bak." + System.currentTimeMillis()), s.toByteArray(StandardCharsets.UTF_8))
            val lines = s.split("\n").toMutableList()
            var idx = -1
            for (i in lines.indices) { if (lines[i].trim().startsWith("personaPrefix:")) { idx = i; break } }
            if (idx < 0) return "未找到 personaPrefix 行"
            var base = 0
            while (base < lines[idx].length && lines[idx][base] == ' ') base++
            var end = idx + 1
            while (end < lines.size) {
                val ln = lines[end]
                if (ln.trim().isEmpty()) { end++; continue }
                var ind = 0
                while (ind < ln.length && ln[ind] == ' ') ind++
                if (ind <= base) break
                end++
            }
            val sb = StringBuilder()
            for (i in 0 until idx) sb.append(lines[i]).append("\n")
            sb.append("    personaPrefix: |-\n")
            for (tl in text.split("\n")) sb.append(if (tl.isEmpty()) "" else "      $tl").append("\n")
            for (i in end until lines.size) { sb.append(lines[i]); if (i < lines.size - 1) sb.append("\n") }
            Files.write(p.toPath(), sb.toString().toByteArray(StandardCharsets.UTF_8))
            return null
        } catch (t: Throwable) { return t.toString() }
    }

    fun applyCnThink(on: Boolean): String? {
        var t = readSystemPromptText()
        if (on) {
            if (t.contains(CN_THINK_SENTENCE)) return null
            t = if (t.contains(CN_THINK_OFF)) t.replace(CN_THINK_OFF, CN_THINK_SENTENCE) else "$t\n$CN_THINK_SENTENCE"
        } else {
            if (!t.contains(CN_THINK_SENTENCE)) return null
            t = t.replace(CN_THINK_SENTENCE, CN_THINK_OFF)
        }
        return writeSystemPromptText(t)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null || data.data == null) return
        when (requestCode) {
            1007 -> {
                MainActivity.current?.importConfigFile(data.data!!)
                Toast.makeText(this, "已导入配置文件，正在重启引擎…", Toast.LENGTH_LONG).show()
                finish()
            }
            1008 -> {
                MainActivity.current?.importBackupZip(data.data!!)
                Toast.makeText(this, "开始导入数据备份…", Toast.LENGTH_LONG).show()
            }
        }
    }

    companion object {
        const val CN_THINK_SENTENCE = "你的内部推理（reasoning / 思维链）必须始终用简体中文书写，即使工具输出、代码、报错是英文；专有名词与技术标识保留原文。对用户的最终回复也用简体中文。"
        const val CN_THINK_OFF = "对用户的最终回复也用简体中文。"
        val BUILTIN_IDS = arrayOf("default", "phone", "code", "chat")
        fun titleOf(p: String): String = when (p) {
            "account" -> "账号与余额"
            "official" -> "官方设置"
            "model" -> "模型服务"
            "ability" -> "能力"
            "extension" -> "扩展"
            "mode" -> "会话模式"
            "prompt" -> "系统提示词"
            "think" -> "思考显示"
            "config" -> "配置文件"
            "usage" -> "用量"
            "permission" -> "手机权限"
            "about" -> "关于"
            else -> "设置"
        }
        fun builtinName(id: String): String = when (id) {
            "phone" -> "手机操作"
            "code" -> "编程"
            "chat" -> "只聊天"
            else -> "默认"
        }
        fun builtinSummary(id: String): String = when (id) {
            "phone" -> "设备与屏幕工具，手机操作优先；操作前询问"
            "code" -> "编程：shell / 文件 / 技能 / 网页"
            "chat" -> "只聊天：仅网页搜索/获取，只读"
            else -> "全部工具 · 默认权限 · 无额外提示词"
        }
        fun builtinPrompt(id: String): String = when (id) {
            "phone" -> "Focus on getting things done on this phone with the device tools: settings, apps, notifications, messages, files, media and operating other apps on screen. Prefer doing the task over explaining how to do it, and keep the user informed in one line per step."
            "code" -> "You are a programming assistant. Work in your private home folder with the shell and file tools: write, run and debug code and scripts, and explain briefly. The shell is Android's /system/bin/sh with toybox; there is no root and often no compilers or interpreters, so check what exists (e.g. command -v python3) before relying on it. Show code in fenced blocks."
            "chat" -> "This is a chat conversation: answer from your own knowledge, and use web search or web fetch when current or external information would help. You cannot act on the phone, read its data or run commands here."
            else -> ""
        }
    }
}
