package dev.dsh.mobile

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Native settings home (Kotlin, built on the shared Ui design system). */
class SettingsActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        val root = FrameLayout(this)
        Ui.systemBars(this, root)
        val (col, body) = Ui.page(this, "设置") { finish() }
        root.addView(col, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(root)
        addRow(body, R.drawable.ic_gear, "官方设置", "official")
        addRow(body, R.drawable.ic_capability, "能力", "ability")
        addRow(body, R.drawable.ic_extension, "扩展", "extension")
        addRow(body, R.drawable.ic_mode, "会话模式", "mode")
        addRow(body, R.drawable.ic_prompt, "系统提示词", "prompt")
        addRow(body, R.drawable.ic_think, "思考显示", "think")
        addRow(body, R.drawable.ic_config, "配置文件", "config")
        addRow(body, R.drawable.ic_permission, "手机权限", "permission")
        addRow(body, R.drawable.ic_about, "关于", "about")
    }

    private fun addRow(body: LinearLayout, iconRes: Int, label: String, key: String) {
        Ui.row(this, body, iconRes, label, null) { page(key) }
    }

    private fun page(key: String) {
        startActivity(Intent(this, SettingPageActivity::class.java).putExtra("page", key))
    }

    override fun onDestroy() {
        if (current === this) current = null
        super.onDestroy()
    }

    companion object {
        @JvmField
        var current: SettingsActivity? = null
    }
}
