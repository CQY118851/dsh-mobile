package dev.dsh.mobile;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.List;

/** Optional screen helper: lets the AI read the UI tree and tap/type/swipe via Accessibility. */
public class DshAccessibilityService extends AccessibilityService {
    static volatile DshAccessibilityService instance;
    volatile String lastPackage = "";
    volatile String lastClass = "";

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        try {
            if (event != null && event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                if (event.getPackageName() != null) lastPackage = event.getPackageName().toString();
                if (event.getClassName() != null) lastClass = event.getClassName().toString();
            }
        } catch (Throwable t) {}
    }

    @Override
    public void onInterrupt() {}

    static String esc(String x) {
        if (x == null) return "";
        return x.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }

    static String quote(String s) {
        return "\"" + esc(s) + "\"";
    }

    AccessibilityNodeInfo root() {
        try { return getRootInActiveWindow(); } catch (Throwable t) { return null; }
    }

    static String statusJson() {
        DshAccessibilityService s = instance;
        if (s == null) return "{\"enabled\":false}";
        return "{\"enabled\":true,\"lastPackage\":" + quote(s.lastPackage) + ",\"lastClass\":" + quote(s.lastClass) + "}";
    }

    static boolean isRunning() { return instance != null; }

    static int[] findCenter(String... kws) {
        try {
            DshAccessibilityService x = instance;
            if (x == null) return null;
            AccessibilityNodeInfo r = x.root();
            if (r == null) return null;
            return findCenter(r, 0, kws);
        } catch (Throwable t) { return null; }
    }

    static int[] findCenter(AccessibilityNodeInfo n, int depth, String[] kws) {
        if (n == null || depth > 40) return null;
        try {
            CharSequence t = n.getText();
            CharSequence d = n.getContentDescription();
            String txt = (t == null ? "" : t.toString()) + " " + (d == null ? "" : d.toString());
            if (!txt.contains("DSH工具")) {
                for (int i = 0; i < kws.length; i++) {
                    String kw = kws[i];
                    if (kw != null && kw.length() > 0 && txt.contains(kw)) {
                        Rect rc = new Rect();
                        n.getBoundsInScreen(rc);
                        if (rc.right > rc.left && rc.bottom > rc.top) return new int[]{(rc.left + rc.right) / 2, (rc.top + rc.bottom) / 2};
                    }
                }
            }
        } catch (Throwable t2) {}
        int cc = 0;
        try { cc = n.getChildCount(); } catch (Throwable t3) {}
        for (int i = 0; i < cc; i++) {
            try {
                AccessibilityNodeInfo c = n.getChild(i);
                int[] r = findCenter(c, depth + 1, kws);
                if (r != null) return r;
            } catch (Throwable t4) {}
        }
        return null;
    }

    static boolean hasText(String kw) {
        try {
            DshAccessibilityService s = instance;
            if (s == null || kw == null) return false;
            AccessibilityNodeInfo r = s.root();
            if (r == null) return false;
            java.util.List<AccessibilityNodeInfo> l = r.findAccessibilityNodeInfosByText(kw);
            return l != null && !l.isEmpty();
        } catch (Throwable t) { return false; }
    }

    static String dumpUi() {
        DshAccessibilityService s = instance;
        if (s == null) return "(无障碍服务未开启：请在 设置→手机权限→无障碍屏幕助手 或系统无障碍设置里开启「DSH Mobile 屏幕助手」)";
        AccessibilityNodeInfo r = s.root();
        if (r == null) return "(没有窗口内容：请解锁屏幕或稍后重试)";
        StringBuilder sb = new StringBuilder();
        int[] count = new int[]{0};
        s.walk(r, 0, sb, count);
        return sb.length() == 0 ? "(无控件)" : sb.toString();
    }

    void walk(AccessibilityNodeInfo n, int depth, StringBuilder sb, int[] count) {
        if (n == null || depth > 40 || count[0] > 400) return;
        try {
            CharSequence t = n.getText();
            CharSequence d = n.getContentDescription();
            CharSequence h = n.getHintText();
            boolean cl = n.isClickable();
            boolean ed = n.isEditable();
            if ((t != null && t.length() > 0) || (d != null && d.length() > 0) || cl || ed) {
                Rect rc = new Rect();
                n.getBoundsInScreen(rc);
                String cls = n.getClassName() == null ? "" : n.getClassName().toString();
                int dot = cls.lastIndexOf('.');
                if (dot >= 0) cls = cls.substring(dot + 1);
                sb.append(cls);
                if (t != null && t.length() > 0) sb.append(" text=").append(quote(t.toString()));
                if (d != null && d.length() > 0) sb.append(" desc=").append(quote(d.toString()));
                if (h != null && h.length() > 0) sb.append(" hint=").append(quote(h.toString()));
                if (cl) sb.append(" clickable");
                if (ed) sb.append(" editable");
                sb.append(" bounds=[").append(rc.left).append(",").append(rc.top).append("][").append(rc.right).append(",").append(rc.bottom).append("]");
                String vid = null;
                try { vid = n.getViewIdResourceName(); } catch (Throwable t2) {}
                if (vid != null && !vid.isEmpty()) sb.append(" id=").append(vid);
                sb.append("\n");
                count[0]++;
            }
        } catch (Throwable t3) {}
        int cc = 0;
        try { cc = n.getChildCount(); } catch (Throwable t4) {}
        for (int i = 0; i < cc; i++) {
            try {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) walk(c, depth + 1, sb, count);
            } catch (Throwable t5) {}
        }
    }

    static AccessibilityNodeInfo clickableAncestor(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i < 8 && cur != null; i++) {
            try {
                if (cur.isClickable()) return cur;
                cur = cur.getParent();
            } catch (Throwable t) { return null; }
        }
        return null;
    }

    boolean tapXY(int x, int y) {
        if (x < 0 || y < 0) return false;
        try {
            Path p = new Path();
            p.moveTo(x, y);
            GestureDescription.StrokeDescription st = new GestureDescription.StrokeDescription(p, 0, 80);
            GestureDescription gd = new GestureDescription.Builder().addStroke(st).build();
            return dispatchGesture(gd, null, null);
        } catch (Throwable t) { return false; }
    }

    boolean swipeXY(int x1, int y1, int x2, int y2, long ms) {
        try {
            Path p = new Path();
            p.moveTo(x1, y1);
            p.lineTo(x2, y2);
            GestureDescription.StrokeDescription st = new GestureDescription.StrokeDescription(p, 0, Math.max(50, ms));
            GestureDescription gd = new GestureDescription.Builder().addStroke(st).build();
            return dispatchGesture(gd, null, null);
        } catch (Throwable t) { return false; }
    }

    static String tapText(String text) {
        DshAccessibilityService s = instance;
        if (s == null) return "{\"error\":\"accessibility_not_enabled\"}";
        if (text == null || text.isEmpty()) return "{\"error\":\"missing text\"}";
        AccessibilityNodeInfo r = s.root();
        if (r == null) return "{\"error\":\"no_window\"}";
        List<AccessibilityNodeInfo> list = null;
        try { list = r.findAccessibilityNodeInfosByText(text); } catch (Throwable t) {}
        if (list == null || list.isEmpty()) return "{\"error\":\"not_found\",\"text\":" + quote(text) + "}";
        for (int i = 0; i < list.size(); i++) {
            AccessibilityNodeInfo n = list.get(i);
            AccessibilityNodeInfo target = clickableAncestor(n);
            if (target != null) {
                boolean ok = false;
                try { ok = target.performAction(AccessibilityNodeInfo.ACTION_CLICK); } catch (Throwable t) {}
                if (ok) return "{\"ok\":true,\"method\":\"click_action\",\"text\":" + quote(text) + "}";
            }
        }
        AccessibilityNodeInfo n = list.get(0);
        Rect rc = new Rect();
        try { n.getBoundsInScreen(rc); } catch (Throwable t) {}
        int cx = (rc.left + rc.right) / 2, cy = (rc.top + rc.bottom) / 2;
        if (rc.right > rc.left && rc.bottom > rc.top && s.tapXY(cx, cy)) {
            return "{\"ok\":true,\"method\":\"gesture\",\"x\":" + cx + ",\"y\":" + cy + "}";
        }
        return "{\"error\":\"tap_failed\"}";
    }

    static String tapXYResult(int x, int y) {
        DshAccessibilityService s = instance;
        if (s == null) return "{\"error\":\"accessibility_not_enabled\"}";
        boolean ok = s.tapXY(x, y);
        return "{\"ok\":" + ok + ",\"x\":" + x + ",\"y\":" + y + "}";
    }

    static String swipeResult(int x1, int y1, int x2, int y2, long ms) {
        DshAccessibilityService s = instance;
        if (s == null) return "{\"error\":\"accessibility_not_enabled\"}";
        boolean ok = s.swipeXY(x1, y1, x2, y2, ms);
        return "{\"ok\":" + ok + "}";
    }

    static AccessibilityNodeInfo findEditable(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 30) return null;
        try { if (n.isEditable()) return n; } catch (Throwable t) {}
        int cc = 0;
        try { cc = n.getChildCount(); } catch (Throwable t) {}
        for (int i = 0; i < cc; i++) {
            try {
                AccessibilityNodeInfo c = n.getChild(i);
                AccessibilityNodeInfo r = findEditable(c, depth + 1);
                if (r != null) return r;
            } catch (Throwable t) {}
        }
        return null;
    }

    static String typeText(String text) {
        DshAccessibilityService s = instance;
        if (s == null) return "{\"error\":\"accessibility_not_enabled\"}";
        AccessibilityNodeInfo r = s.root();
        if (r == null) return "{\"error\":\"no_window\"}";
        AccessibilityNodeInfo focus = null;
        try { focus = r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT); } catch (Throwable t) {}
        AccessibilityNodeInfo target = (focus != null && focus.isEditable()) ? focus : findEditable(r, 0);
        if (target == null) return "{\"error\":\"no_editable_field\"}";
        try {
            Bundle b = new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text == null ? "" : text);
            boolean ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
            return "{\"ok\":" + ok + "}";
        } catch (Throwable t) { return "{\"error\":\"type_failed\"}"; }
    }

    static String globalAction(int which) {
        DshAccessibilityService s = instance;
        if (s == null) return "{\"error\":\"accessibility_not_enabled\"}";
        boolean ok = false;
        try {
            int action = which == 1 ? AccessibilityService.GLOBAL_ACTION_BACK
                    : (which == 2 ? AccessibilityService.GLOBAL_ACTION_HOME : AccessibilityService.GLOBAL_ACTION_RECENTS);
            ok = s.performGlobalAction(action);
        } catch (Throwable t) {}
        return "{\"ok\":" + ok + "}";
    }
}
