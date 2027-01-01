package dev.dsh.mobile

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.text.method.LinkMovementMethod
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject

/** ADB 桥与 Termux 的原生设置页，从官方设置列表的新增入口进入。 */
class AdbTermuxActivity : Activity() {
    private var pageKey = "adb"
    private var wifiStatus: TextView? = null
    private var termuxStatus: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.applyTheme(this)
        pageKey = intent?.getStringExtra("page") ?: "adb"
        val root = FrameLayout(this)
        root.setBackgroundColor(Ui.BG)
        Ui.systemBars(this, root)
        val (page, body) = Ui.page(this, if (pageKey == "termux") "Termux" else "ADB 桥") { finish() }
        root.addView(page, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT
            ) { finish() }
        }
        try {
            if (pageKey == "termux") termuxPage(body) else adbPage(body)
        } catch (t: Throwable) {
            Ui.text(this, body, "加载失败：$t")
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun refreshStatus() {
        val wifi = try {
            Settings.Global.getInt(contentResolver, "adb_wifi_enabled", 0) == 1
        } catch (t: Throwable) {
            false
        }
        wifiStatus?.text = if (wifi) "已开启（内嵌 ADB 可用前提）" else "未开启（请到 开发者选项 → 无线调试 打开）"

        val installed = try {
            packageManager.getPackageInfo("com.termux", 0)
            true
        } catch (t: Throwable) {
            false
        }
        termuxStatus?.text = if (installed) "已安装" else "未检测到 Termux（请先安装）"
    }

    private fun adbPage(body: LinearLayout) {
        Ui.section(this, body, "连接状态")
        wifiStatus = Ui.row(this, body, 0, "无线调试", "检查中…", null)
        val db = MainActivity.current?.deviceBridge
        Ui.row(this, body, 0, "内嵌 ADB 通道", if (db != null) "可用（uid=2000，无需 Shizuku）" else "设备桥不可用", null)
        val shizuku = try {
            db?.shizukuStatusJson() ?: ""
        } catch (t: Throwable) {
            ""
        }
        Ui.row(
            this, body, 0, "Shizuku（可选兜底）",
            when {
                shizuku.contains("\"granted\":true") -> "已授权（仅在内嵌 ADB 不可用时回退）"
                shizuku.isEmpty() -> "不可用"
                else -> "未授权或未运行（仅作为可选兜底）"
            },
            null
        )
        Ui.row(this, body, 0, "设备桥", "http://127.0.0.1:38472（仅本机，令牌保护）", null)

        Ui.section(this, body, "操作")
        lateinit var out: TextView
        Ui.button(this, body, "测试内嵌 ADB", true) { runAdbTest(out) }
        Ui.button(this, body, "打开开发者选项（无线调试）") { openDeveloperOptions() }
        Ui.button(this, body, "刷新状态") {
            refreshStatus()
            out.text = "状态已刷新"
        }
        out = resultBox(body, "测试结果：点击「测试内嵌 ADB」")

        Ui.section(this, body, "说明")
        Ui.text(
            this, body,
            "ADB 桥优先使用内嵌无线 ADB（uid=2000），不需要 Shizuku；只有内嵌 ADB 不可用时才回退 Shizuku。\n" +
                "请保持系统「无线调试」开启，端口变化会自动发现/扫描；测试命令会通过本机 adb-cli.mjs 执行。\n" +
                "MCP 工具：mcp__adb__*（adb_shell / adb_input / vscreen_* / tablet_* 等）。"
        )
    }

    private fun runAdbTest(out: TextView) {
        val db = MainActivity.current?.deviceBridge
        if (db == null) {
            out.text = "设备桥不可用，请重新打开 App 后再试。"
            return
        }
        out.text = "正在测试内嵌 ADB…"
        Thread {
            val raw = try {
                db.runEmbeddedAdb("id; echo ---; settings get global adb_wifi_enabled; getprop ro.product.model", 15000)
            } catch (t: Throwable) {
                "{\"error\":\"exception\",\"message\":\"$t\"}"
            }
            val text = formatRuntimeResult(raw)
            runOnUiThread {
                out.text = text
                Ui.toast(this, if (raw.contains("\"code\":0")) "内嵌 ADB 可用（uid=2000）" else "内嵌 ADB 不可用")
            }
        }.start()
    }

    private fun openDeveloperOptions() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        } catch (t: Throwable) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (t2: Throwable) {
                Ui.toast(this, "打不开系统设置：$t2")
            }
        }
    }

    private fun termuxPage(body: LinearLayout) {
        Ui.section(this, body, "连接状态")
        termuxStatus = Ui.row(this, body, 0, "Termux 应用", "检查中…", null)
        Ui.row(this, body, 0, "执行方式", "本地 ADB → run-as com.termux（Shizuku 仅兜底）", null)
        Ui.row(this, body, 0, "工作目录", "/data/data/com.termux/files/home", null)

        Ui.section(this, body, "运行命令")
        val et = EditText(this)
        et.setText("echo hello; id; pwd")
        et.setTextSize(14f)
        et.setTextColor(Ui.ROW_TITLE)
        et.typeface = Typeface.MONOSPACE
        et.gravity = Gravity.TOP or Gravity.START
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        et.minLines = 2
        et.maxLines = 4
        et.setHorizontallyScrolling(false)
        et.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10))
        et.background = Ui.round(Ui.FIELD_BG, Ui.dp(this, 14).toFloat(), Ui.dp(this, 1).toFloat(), Ui.FIELD_STROKE)
        val inputLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        inputLp.topMargin = Ui.dp(this, 8)
        body.addView(et, inputLp)

        lateinit var out: TextView
        Ui.button(this, body, "运行命令", true) { runTermux(et.text.toString().trim(), out) }
        Ui.button(this, body, "打开 Termux") { openTermux() }
        out = resultBox(body, "命令输出：点击「运行命令」")

        Ui.section(this, body, "说明")
        Ui.text(
            this, body,
            "Termux 通过本地 ADB 的 run-as com.termux 执行命令，不占用主屏、不依赖 Shizuku。\n" +
                "请保持「无线调试」开启；未安装 Termux 时先安装再使用。\n" +
                "模型侧使用同一通道：MCP mcp__device__termux_run / mcp__adb__termux_run。"
        )
    }

    private fun runTermux(cmd: String, out: TextView) {
        if (cmd.isEmpty()) {
            Ui.toast(this, "请输入要运行的命令")
            return
        }
        val db = MainActivity.current?.deviceBridge
        if (db == null) {
            out.text = "设备桥不可用，请重新打开 App 后再试。"
            return
        }
        out.text = "正在执行…"
        Thread {
            val raw = try {
                db.termuxJson(cmd, 30000, null)
            } catch (t: Throwable) {
                "{\"error\":\"exception\",\"message\":\"$t\"}"
            }
            val text = formatRuntimeResult(raw)
            runOnUiThread { out.text = text }
        }.start()
    }

    private fun openTermux() {
        try {
            val launch = packageManager.getLaunchIntentForPackage("com.termux")
            if (launch == null) {
                Ui.toast(this, "未检测到 Termux，请先安装")
                return
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launch)
        } catch (t: Throwable) {
            Ui.toast(this, "打不开 Termux：$t")
        }
    }

    private fun resultBox(body: LinearLayout, initial: String): TextView {
        val tv = TextView(this)
        tv.text = initial
        tv.textSize = 12f
        tv.setTextColor(Ui.ROW_TITLE)
        tv.typeface = Typeface.MONOSPACE
        tv.setTextIsSelectable(true)
        tv.setLineSpacing(Ui.dp(this, 2).toFloat(), 1f)
        tv.setHorizontallyScrolling(false)
        tv.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10))
        tv.background = Ui.round(Ui.FIELD_BG, Ui.dp(this, 12).toFloat(), Ui.dp(this, 1).toFloat(), Ui.FIELD_STROKE)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = Ui.dp(this, 10)
        body.addView(tv, lp)
        return tv
    }

    private fun formatRuntimeResult(raw: String): String {
        try {
            val j = JSONObject(raw)
            if (j.has("error")) {
                val code = j.optString("error")
                val msg = j.optString("message")
                val friendly = when (code) {
                    "embedded_adb_unavailable" -> "内嵌 ADB 组件不可用（adb-cli.mjs 或 node 缺失）"
                    "no_shell_channel" -> "内嵌 ADB 不可用，且 Shizuku 未授权"
                    "missing cmd" -> "缺少命令"
                    "timeout" -> "执行超时"
                    else -> code
                }
                return cap("不可用：$friendly" + if (msg.isNotBlank() && msg != code) "\n$msg" else "")
            }
            val code = j.optInt("code", -1)
            val stdout = j.optString("stdout")
            val stderr = j.optString("stderr").lineSequence()
                .filterNot { it.trim().matches(Regex("""^\[adb port \d+\]$""")) }
                .joinToString("\n").trim()
            val timedOut = j.optBoolean("timedOut", false)
            val via = j.optString("via")
            val sb = StringBuilder()
            sb.append(if (code == 0) "执行成功" else "执行结束")
            sb.append("，退出码 ").append(code)
            if (timedOut) sb.append("（超时）")
            if (via.isNotBlank()) sb.append(" · ").append(via)
            if (stdout.isNotBlank()) sb.append("\n\n").append(stdout.trimEnd())
            if (stderr.isNotBlank()) sb.append("\n\n[stderr]\n").append(stderr.trimEnd())
            if (stdout.isBlank() && stderr.isBlank()) sb.append("\n（无输出）")
            return cap(sb.toString())
        } catch (t: Throwable) {
            return cap(raw.ifBlank { "无返回" })
        }
    }

    private fun cap(s: String, max: Int = 12000): String {
        return if (s.length > max) s.substring(0, max) + "\n…（输出过长，已截断）" else s
    }
}
