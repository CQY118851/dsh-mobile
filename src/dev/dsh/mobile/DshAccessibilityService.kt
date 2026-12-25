package dev.dsh.mobile

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Optional screen helper: lets the AI read the UI tree and tap/type/swipe via Accessibility. */
class DshAccessibilityService : AccessibilityService() {
    @Volatile
    var lastPackage: String = ""

    @Volatile
    var lastClass: String = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        try {
            if (event != null && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                event.packageName?.let { lastPackage = it.toString() }
                event.className?.let { lastClass = it.toString() }
            }
        } catch (t: Throwable) {
        }
    }

    override fun onInterrupt() {}

    fun root(): AccessibilityNodeInfo? = try {
        rootInActiveWindow
    } catch (t: Throwable) {
        null
    }

    fun walk(n: AccessibilityNodeInfo?, depth: Int, sb: StringBuilder, count: IntArray) {
        if (n == null || depth > 40 || count[0] > 400) return
        try {
            val t = n.text
            val d = n.contentDescription
            val h = n.hintText
            val cl = n.isClickable
            val ed = n.isEditable
            if ((t != null && t.isNotEmpty()) || (d != null && d.isNotEmpty()) || cl || ed) {
                val rc = Rect()
                n.getBoundsInScreen(rc)
                var cls = n.className?.toString() ?: ""
                val dot = cls.lastIndexOf('.')
                if (dot >= 0) cls = cls.substring(dot + 1)
                sb.append(cls)
                if (t != null && t.isNotEmpty()) sb.append(" text=").append(quote(t.toString()))
                if (d != null && d.isNotEmpty()) sb.append(" desc=").append(quote(d.toString()))
                if (h != null && h.isNotEmpty()) sb.append(" hint=").append(quote(h.toString()))
                if (cl) sb.append(" clickable")
                if (ed) sb.append(" editable")
                sb.append(" bounds=[").append(rc.left).append(",").append(rc.top).append("][").append(rc.right).append(",").append(rc.bottom).append("]")
                var vid: String? = null
                try { vid = n.viewIdResourceName } catch (t2: Throwable) {}
                if (!vid.isNullOrEmpty()) sb.append(" id=").append(vid)
                sb.append("\n")
                count[0]++
            }
        } catch (t3: Throwable) {
        }
        val cc = try { n.childCount } catch (t4: Throwable) { 0 }
        for (i in 0 until cc) {
            try {
                val c = n.getChild(i)
                if (c != null) walk(c, depth + 1, sb, count)
            } catch (t5: Throwable) {
            }
        }
    }

    fun tapXY(x: Int, y: Int): Boolean {
        if (x < 0 || y < 0) return false
        try {
            val p = Path()
            p.moveTo(x.toFloat(), y.toFloat())
            val st = GestureDescription.StrokeDescription(p, 0, 80)
            val gd = GestureDescription.Builder().addStroke(st).build()
            return dispatchGesture(gd, null, null)
        } catch (t: Throwable) {
            return false
        }
    }

    fun swipeXY(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long): Boolean {
        try {
            val p = Path()
            p.moveTo(x1.toFloat(), y1.toFloat())
            p.lineTo(x2.toFloat(), y2.toFloat())
            val st = GestureDescription.StrokeDescription(p, 0, maxOf(50L, ms))
            val gd = GestureDescription.Builder().addStroke(st).build()
            return dispatchGesture(gd, null, null)
        } catch (t: Throwable) {
            return false
        }
    }

    companion object {
        @JvmField
        @Volatile
        var instance: DshAccessibilityService? = null

        @JvmStatic
        fun esc(x: String?): String {
            if (x == null) return ""
            return x.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
        }

        @JvmStatic
        fun quote(s: String?): String = "\"" + esc(s) + "\""

        @JvmStatic
        fun statusJson(): String {
            val s = instance ?: return "{\"enabled\":false}"
            return "{\"enabled\":true,\"lastPackage\":" + quote(s.lastPackage) + ",\"lastClass\":" + quote(s.lastClass) + "}"
        }

        @JvmStatic
        fun isRunning(): Boolean = instance != null

        @JvmStatic
        fun findCenter(vararg kws: String): IntArray? {
            try {
                val x = instance ?: return null
                val r = x.root() ?: return null
                return findCenter0(r, 0, kws)
            } catch (t: Throwable) {
                return null
            }
        }

        fun findCenter0(n: AccessibilityNodeInfo?, depth: Int, kws: Array<out String>): IntArray? {
            if (n == null || depth > 40) return null
            try {
                val t = n.text
                val d = n.contentDescription
                val txt = (t?.toString() ?: "") + " " + (d?.toString() ?: "")
                if (!txt.contains("DSH工具")) {
                    for (kw in kws) {
                        if (kw.isNotEmpty() && txt.contains(kw)) {
                            val rc = Rect()
                            n.getBoundsInScreen(rc)
                            if (rc.right > rc.left && rc.bottom > rc.top) return intArrayOf((rc.left + rc.right) / 2, (rc.top + rc.bottom) / 2)
                        }
                    }
                }
            } catch (t2: Throwable) {
            }
            val cc = try { n.childCount } catch (t3: Throwable) { 0 }
            for (i in 0 until cc) {
                try {
                    val c = n.getChild(i)
                    val r = findCenter0(c, depth + 1, kws)
                    if (r != null) return r
                } catch (t4: Throwable) {
                }
            }
            return null
        }

        @JvmStatic
        fun hasText(kw: String?): Boolean {
            try {
                val s = instance ?: return false
                if (kw == null) return false
                val r = s.root() ?: return false
                val l = r.findAccessibilityNodeInfosByText(kw)
                return l != null && l.isNotEmpty()
            } catch (t: Throwable) {
                return false
            }
        }

        @JvmStatic
        fun dumpUi(): String {
            val s = instance ?: return "(无障碍服务未开启：请在 设置→手机权限→无障碍屏幕助手 或系统无障碍设置里开启「DSH Mobile 屏幕助手」)"
            val r = s.root() ?: return "(没有窗口内容：请解锁屏幕或稍后重试)"
            val sb = StringBuilder()
            val count = intArrayOf(0)
            s.walk(r, 0, sb, count)
            return if (sb.isEmpty()) "(无控件)" else sb.toString()
        }

        @JvmStatic
        fun clickableAncestor(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            var cur = n
            var i = 0
            while (i < 8 && cur != null) {
                try {
                    if (cur.isClickable) return cur
                    cur = cur.parent
                } catch (t: Throwable) {
                    return null
                }
                i++
            }
            return null
        }

        @JvmStatic
        fun tapText(text: String?): String {
            val s = instance ?: return "{\"error\":\"accessibility_not_enabled\"}"
            if (text.isNullOrEmpty()) return "{\"error\":\"missing text\"}"
            val r = s.root() ?: return "{\"error\":\"no_window\"}"
            var list: List<AccessibilityNodeInfo>? = null
            try { list = r.findAccessibilityNodeInfosByText(text) } catch (t: Throwable) {}
            if (list == null || list.isEmpty()) return "{\"error\":\"not_found\",\"text\":" + quote(text) + "}"
            for (n in list) {
                val target = clickableAncestor(n)
                if (target != null) {
                    var ok = false
                    try { ok = target.performAction(AccessibilityNodeInfo.ACTION_CLICK) } catch (t: Throwable) {}
                    if (ok) return "{\"ok\":true,\"method\":\"click_action\",\"text\":" + quote(text) + "}"
                }
            }
            val n = list[0]
            val rc = Rect()
            try { n.getBoundsInScreen(rc) } catch (t: Throwable) {}
            val cx = (rc.left + rc.right) / 2
            val cy = (rc.top + rc.bottom) / 2
            if (rc.right > rc.left && rc.bottom > rc.top && s.tapXY(cx, cy)) {
                return "{\"ok\":true,\"method\":\"gesture\",\"x\":" + cx + ",\"y\":" + cy + "}"
            }
            return "{\"error\":\"tap_failed\"}"
        }

        @JvmStatic
        fun tapXYResult(x: Int, y: Int): String {
            val s = instance ?: return "{\"error\":\"accessibility_not_enabled\"}"
            val ok = s.tapXY(x, y)
            return "{\"ok\":" + ok + ",\"x\":" + x + ",\"y\":" + y + "}"
        }

        @JvmStatic
        fun swipeResult(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long): String {
            val s = instance ?: return "{\"error\":\"accessibility_not_enabled\"}"
            val ok = s.swipeXY(x1, y1, x2, y2, ms)
            return "{\"ok\":" + ok + "}"
        }

        @JvmStatic
        fun findEditable(n: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
            if (n == null || depth > 30) return null
            try { if (n.isEditable) return n } catch (t: Throwable) {}
            val cc = try { n.childCount } catch (t: Throwable) { 0 }
            for (i in 0 until cc) {
                try {
                    val c = n.getChild(i)
                    val r = findEditable(c, depth + 1)
                    if (r != null) return r
                } catch (t: Throwable) {
                }
            }
            return null
        }

        @JvmStatic
        fun typeText(text: String?): String {
            val s = instance ?: return "{\"error\":\"accessibility_not_enabled\"}"
            val r = s.root() ?: return "{\"error\":\"no_window\"}"
            var focus: AccessibilityNodeInfo? = null
            try { focus = r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } catch (t: Throwable) {}
            val target = if (focus != null && focus.isEditable) focus else findEditable(r, 0)
            if (target == null) return "{\"error\":\"no_editable_field\"}"
            try {
                val b = Bundle()
                b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text ?: "")
                val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
                return "{\"ok\":" + ok + "}"
            } catch (t: Throwable) {
                return "{\"error\":\"type_failed\"}"
            }
        }

        @JvmStatic
        fun globalAction(which: Int): String {
            val s = instance ?: return "{\"error\":\"accessibility_not_enabled\"}"
            var ok = false
            try {
                val action = if (which == 1) AccessibilityService.GLOBAL_ACTION_BACK
                else if (which == 2) AccessibilityService.GLOBAL_ACTION_HOME
                else AccessibilityService.GLOBAL_ACTION_RECENTS
                ok = s.performGlobalAction(action)
            } catch (t: Throwable) {
            }
            return "{\"ok\":" + ok + "}"
        }
    }
}
