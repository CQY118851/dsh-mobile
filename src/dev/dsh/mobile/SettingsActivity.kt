package dev.dsh.mobile

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Native settings home: one rounded card with line icons (matches the old DSH-Android settings look). */
class SettingsActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.applyTheme(this)
        current = this
        val root = FrameLayout(this)
        Ui.systemBars(this, root)
        val (col, body) = Ui.page(this, "设置") { finish() }
        root.addView(col, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(root)
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.background = Ui.round(Ui.CARD, Ui.dp(this, 22).toFloat(), Ui.dp(this, 1).toFloat(), Ui.CARD_STROKE)
        val clp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        clp.topMargin = Ui.dp(this, 8)
        body.addView(card, clp)
        addRow(card, R.drawable.ic_gear, "官方设置", "official")
        addRow(card, R.drawable.ic_capability, "能力", "ability")
        addRow(card, R.drawable.ic_extension, "扩展", "extension")
        addRow(card, R.drawable.ic_mode, "会话模式", "mode")
        addRow(card, R.drawable.ic_prompt, "系统提示词", "prompt")
        addRow(card, R.drawable.ic_config, "配置文件", "config")
        addRow(card, R.drawable.ic_permission, "手机权限", "permission")
        addRow(card, R.drawable.ic_about, "关于", "about")
    }

    private fun addRow(card: LinearLayout, iconRes: Int, label: String, key: String) {
        if (card.childCount > 0) {
            val div = View(this)
            div.setBackgroundColor(Ui.DIVIDER)
            val dlp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 1))
            dlp.leftMargin = Ui.dp(this, 52)
            card.addView(div, dlp)
        }
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(Ui.dp(this, 16), Ui.dp(this, 15), Ui.dp(this, 14), Ui.dp(this, 15))
        row.isClickable = true
        row.setOnClickListener { page(key) }
        val ic = ImageView(this)
        ic.setImageResource(iconRes)
        val isz = Ui.dp(this, 22)
        row.addView(ic, LinearLayout.LayoutParams(isz, isz))
        val tv = TextView(this)
        tv.text = label
        tv.textSize = 16f
        tv.setTextColor(Ui.TEXT)
        val tlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        tlp.leftMargin = Ui.dp(this, 15)
        row.addView(tv, tlp)
        val ar = TextView(this)
        ar.text = "›"
        ar.textSize = 22f
        ar.setTextColor(Ui.CHEVRON_ROW)
        row.addView(ar)
        card.addView(row)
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
