package dev.dsh.mobile

import android.app.Activity
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Shared design system for every native screen (same look as the official left sidebar):
 * white surface, hairline dividers, line icons, 16sp row titles, 12sp captions, 24dp pill buttons.
 * Every native page should build its views through Ui so the style stays consistent.
 */
object Ui {
    var dark: Boolean = false
        private set
    var BG = 0xFFFFFFFF.toInt()
        private set
    var TEXT = 0xFF111111.toInt()
        private set
    var ROW_TITLE = 0xFF1F2328.toInt()
        private set
    var TEXT2 = 0xFF6B7178.toInt()
        private set
    var CAPTION = 0xFF8A8F98.toInt()
        private set
    var SECTION = 0xFF9AA0A8.toInt()
        private set
    var CHEVRON = 0xFFC0C4CA.toInt()
        private set
    var DIVIDER = 0xFFF1F2F4.toInt()
        private set
    var BTN_BG = 0xFFF4F5F7.toInt()
        private set
    var FIELD_BG = 0xFFF7F8FA.toInt()
        private set
    var FIELD_STROKE = 0xFFE8EAED.toInt()
        private set
    var ACCENT = 0xFF4D6BFE.toInt()
        private set
    var ACCENT_BG = 0xFFE9EDFF.toInt()
        private set
    var CHEVRON_ROW = 0xFFB4B4B4.toInt()
        private set
    var CARD = 0xFFFFFFFF.toInt()
        private set
    var CARD_STROKE = 0xFFE8EAED.toInt()
        private set

    /** Load the palette for the current system light/dark configuration. Call before building any view. */
    fun applyTheme(a: Activity) {
        val night = (a.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        dark = night
        if (night) {
            BG = 0xFF151517.toInt()
            TEXT = 0xFFF2F3F5.toInt()
            ROW_TITLE = 0xFFE8EAED.toInt()
            TEXT2 = 0xFFB0B5BD.toInt()
            CAPTION = 0xFF8A8F98.toInt()
            SECTION = 0xFF8A8F98.toInt()
            CHEVRON = 0xFF5A6068.toInt()
            DIVIDER = 0xFF2A2D33.toInt()
            BTN_BG = 0xFF24272D.toInt()
            FIELD_BG = 0xFF1C1F24.toInt()
            FIELD_STROKE = 0xFF343840.toInt()
            ACCENT = 0xFF7E93FF.toInt()
            ACCENT_BG = 0xFF232B4A.toInt()
            CHEVRON_ROW = 0xFF6B7178.toInt()
            CARD = 0xFF1F2228.toInt()
            CARD_STROKE = 0xFF2E3238.toInt()
        } else {
            BG = 0xFFFFFFFF.toInt()
            TEXT = 0xFF111111.toInt()
            ROW_TITLE = 0xFF1F2328.toInt()
            TEXT2 = 0xFF6B7178.toInt()
            CAPTION = 0xFF8A8F98.toInt()
            SECTION = 0xFF9AA0A8.toInt()
            CHEVRON = 0xFFC0C4CA.toInt()
            DIVIDER = 0xFFF1F2F4.toInt()
            BTN_BG = 0xFFF4F5F7.toInt()
            FIELD_BG = 0xFFF7F8FA.toInt()
            FIELD_STROKE = 0xFFE8EAED.toInt()
            ACCENT = 0xFF4D6BFE.toInt()
            ACCENT_BG = 0xFFE9EDFF.toInt()
            CHEVRON_ROW = 0xFFB4B4B4.toInt()
            CARD = 0xFFFFFFFF.toInt()
            CARD_STROKE = 0xFFE8EAED.toInt()
        }
    }

    fun dp(a: Activity, v: Int): Int = (v * a.resources.displayMetrics.density).toInt()

    fun round(color: Int, radiusPx: Float, strokePx: Float = 0f, strokeColor: Int = 0): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = radiusPx
        if (strokePx > 0f) g.setStroke(strokePx.toInt(), strokeColor)
        return g
    }

    /** Edge-to-edge system bar insets + dark icons on light background (apply on the root view). */
    fun systemBars(a: Activity, root: View) {
        applyTheme(a)
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 35) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(i.left, i.top, i.right, i.bottom)
            }
            insets
        }
        try {
            if (Build.VERSION.SDK_INT < 35) {
                a.window.statusBarColor = BG
                a.window.navigationBarColor = BG
            }
            if (Build.VERSION.SDK_INT >= 30) {
                val c = a.window.insetsController
                val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                c?.setSystemBarsAppearance(
                    if (dark) 0 else light,
                    light
                )
            }
        } catch (t: Throwable) {
        }
    }

    /** ‹ + bold title bar used by every settings page. */
    fun header(a: Activity, title: String, onBack: () -> Unit): LinearLayout {
        val bar = LinearLayout(a)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 8))
        val back = TextView(a)
        back.text = "‹"
        back.textSize = 30f
        back.setTextColor(TEXT)
        back.setPadding(dp(a, 4), 0, dp(a, 12), dp(a, 2))
        back.setOnClickListener(onClick@ { onBack() })
        bar.addView(back)
        val tv = TextView(a)
        tv.text = title
        tv.textSize = 22f
        tv.setTextColor(TEXT)
        tv.paint.isFakeBoldText = true
        bar.addView(tv)
        return bar
    }

    /** Full page: header + scrollable body with consistent paddings. Landscape/tablet: content is max 720dp wide and centered. Returns (root column, body). */
    fun page(a: Activity, title: String, onBack: () -> Unit): Pair<LinearLayout, LinearLayout> {
        val col = LinearLayout(a)
        col.orientation = LinearLayout.VERTICAL
        col.setBackgroundColor(BG)
        col.gravity = Gravity.CENTER_HORIZONTAL
        val inner = LinearLayout(a)
        inner.orientation = LinearLayout.VERTICAL
        val dm = a.resources.displayMetrics
        val maxW = dp(a, 720)
        val w = if (dm.widthPixels > maxW) maxW else ViewGroup.LayoutParams.MATCH_PARENT
        col.addView(inner, LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.MATCH_PARENT))
        inner.addView(header(a, title, onBack))
        val sv = ScrollView(a)
        val body = LinearLayout(a)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(dp(a, 18), dp(a, 4), dp(a, 18), dp(a, 28))
        sv.addView(body)
        inner.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return col to body
    }

    fun section(a: Activity, body: LinearLayout, s: String) {
        val tv = TextView(a)
        tv.text = s
        tv.textSize = 12f
        tv.setTextColor(SECTION)
        tv.setPadding(dp(a, 4), dp(a, 16), dp(a, 4), dp(a, 6))
        body.addView(tv)
    }

    fun text(a: Activity, body: LinearLayout, s: String) {
        val tv = TextView(a)
        tv.text = s
        tv.textSize = 14f
        tv.setTextColor(TEXT2)
        tv.setLineSpacing(dp(a, 3).toFloat(), 1f)
        tv.setPadding(dp(a, 4), dp(a, 8), dp(a, 4), dp(a, 10))
        body.addView(tv)
    }

    /** Settings row on a page body: optional 22dp icon, 16sp title, 12sp caption, › when clickable, hairline divider. */
    fun row(a: Activity, body: LinearLayout, iconRes: Int, title: String, sub: String? = null, onClick: (() -> Unit)? = null): TextView {
        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        if (iconRes != 0) row.setPadding(dp(a, 18), dp(a, 14), dp(a, 14), dp(a, 14))
        else row.setPadding(dp(a, 4), dp(a, 14), dp(a, 4), dp(a, 14))
        if (onClick != null) {
            row.isClickable = true
            row.setOnClickListener {
                try { onClick() } catch (t: Throwable) { toast(a, "出错了：$t") }
            }
        }
        if (iconRes != 0) {
            val ic = android.widget.ImageView(a)
            ic.setImageResource(iconRes)
            val isz = dp(a, 22)
            val ilp = LinearLayout.LayoutParams(isz, isz)
            ilp.setMargins(dp(a, 2), 0, 0, 0)
            row.addView(ic, ilp)
            val gap = View(a)
            row.addView(gap, LinearLayout.LayoutParams(dp(a, 14), 1))
        }
        val txt = LinearLayout(a)
        txt.orientation = LinearLayout.VERTICAL
        val tv = TextView(a)
        tv.text = title
        tv.textSize = 16f
        tv.setTextColor(if (iconRes != 0) TEXT else ROW_TITLE)
        txt.addView(tv)
        val st = TextView(a)
        st.text = sub ?: ""
        st.textSize = 12f
        st.setTextColor(CAPTION)
        st.setPadding(0, dp(a, 3), 0, 0)
        if (!sub.isNullOrEmpty()) txt.addView(st)
        row.addView(txt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (onClick != null) {
            val ar = TextView(a)
            ar.text = "›"
            ar.textSize = if (iconRes != 0) 22f else 20f
            ar.setTextColor(if (iconRes != 0) CHEVRON_ROW else CHEVRON)
            row.addView(ar)
        }
        body.addView(row)
        divider(a, body, if (iconRes != 0) 54 else 4)
        return st
    }

    fun divider(a: Activity, body: LinearLayout, leftMarginDp: Int = 4) {
        val line = View(a)
        line.setBackgroundColor(DIVIDER)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 1))
        lp.setMargins(dp(a, leftMarginDp), 0, 0, 0)
        body.addView(line, lp)
    }

    /** Full width rounded pill button (same style everywhere). */
    fun button(a: Activity, body: LinearLayout, label: String, primary: Boolean = false, onClick: () -> Unit): TextView {
        val b = TextView(a)
        b.text = label
        b.textSize = 16f
        b.setTextColor(if (primary) 0xFFFFFFFF.toInt() else TEXT)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(a, 16), dp(a, 13), dp(a, 16), dp(a, 13))
        b.background = round(if (primary) ACCENT else BTN_BG, dp(a, 24).toFloat())
        b.isClickable = true
        b.setOnClickListener {
            try { onClick() } catch (t: Throwable) { toast(a, "出错了：$t") }
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(a, 10)
        body.addView(b, lp)
        return b
    }

    fun toast(a: Activity, s: String) {
        try { Toast.makeText(a, s, Toast.LENGTH_SHORT).show() } catch (t: Throwable) {}
    }
}
