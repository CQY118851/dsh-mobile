package dev.dsh.mobile;

import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.IBinder;
import android.os.Looper;
import android.view.Display;
import android.view.Surface;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.file.Files;

/**
 * Hosts a virtual display (agent screen) when started by the shell via app_process:
 *   CLASSPATH=<base.apk> app_process /system/bin dev.dsh.mobile.VirtualScreenRunner <w> <h> <dpi> <dir>
 * It writes "<displayId> <w> <h> <flags>" to <dir>/display.txt and polls <dir>/cmd.txt
 * ("shot <png path>" or "stop") while answering in <dir>/result.txt. Input and app launches are
 * done by the shell itself (am start --display / input -d).
 */
public class VirtualScreenRunner {
    static final String LIVE_DIR = "/sdcard/Android/data/dev.dsh.mobile/files";
    static String liveImgPath = LIVE_DIR + "/vscreen-live.jpg";
    static String liveMetaPath = LIVE_DIR + "/vscreen-meta.txt";
    static Bitmap previewFrame = null;

    public static void main(String[] args) {
        int w = 720, h = 1600, dpi = 320;
        String dirPath = "/data/local/tmp/dsh_vscreen";
        String previewDirPath = null;
        String label = "dsh-agent";
        try {
            if (args.length >= 1) w = Integer.parseInt(args[0]);
            if (args.length >= 2) h = Integer.parseInt(args[1]);
            if (args.length >= 3) dpi = Integer.parseInt(args[2]);
            if (args.length >= 4) dirPath = args[3];
            if (args.length >= 5 && args[4] != null && !args[4].isEmpty()) previewDirPath = args[4];
            if (args.length >= 6 && args[5] != null && !args[5].isEmpty()) label = args[5];
        } catch (Throwable t) {}
        final File dir = new File(dirPath);
        dir.mkdirs();
        if (previewDirPath != null) {
            File pdir = new File(previewDirPath);
            pdir.mkdirs();
            liveImgPath = new File(pdir, "live.jpg").getAbsolutePath();
            liveMetaPath = new File(pdir, "meta.txt").getAbsolutePath();
        }
        try {
            if (Looper.myLooper() == null) Looper.prepareMainLooper();
            Context ctx = systemContext();
            if (ctx == null) { write(new File(dir, "display.txt"), "ERR no-context\n"); return; }
            ImageReader reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
            Context shellCtx = new ShellCtx(ctx);
            DisplayManager dm = null;
            try {
                java.lang.reflect.Constructor<DisplayManager> ctor = DisplayManager.class.getDeclaredConstructor(Context.class);
                ctor.setAccessible(true);
                dm = ctor.newInstance(shellCtx);
            } catch (Throwable t) {}
            if (dm == null) dm = (DisplayManager) shellCtx.getSystemService(Context.DISPLAY_SERVICE);
            if (dm == null) { write(new File(dir, "display.txt"), "ERR no-display-manager\n"); return; }
            // Focus isolation (API 34+): a trusted display that owns its focus group but must not
            // steal the top focus from the main display. Without STEAL_TOP_FOCUS_DISABLED, tapping
            // an EditText on the background screen can pull the system IME onto the main screen.
            // OWN_DISPLAY_GROUP keeps background tasks in their own display group.
            int[] tiers;
            if (Build.VERSION.SDK_INT >= 34) {
                int trusted = 1 << 10;
                int ownGroup = 1 << 11;
                int ownFocus = 1 << 14;
                int noSteal = 1 << 16;
                tiers = new int[]{
                        457 | trusted | ownGroup | ownFocus | noSteal,
                        457 | trusted | ownFocus | noSteal,
                        457 | trusted | ownGroup,
                        457 | trusted,
                        457, 9, 1, 0
                };
            } else {
                tiers = new int[]{457, 9, 1, 0};
            }
            VirtualDisplay vd = null;
            int usedFlags = 0;
            StringBuilder errs = new StringBuilder();
            Method cd = null;
            try {
                cd = DisplayManager.class.getMethod("createVirtualDisplay", String.class, int.class, int.class, int.class, Surface.class, int.class);
            } catch (Throwable t) { errs.append("noMethod:").append(t).append(";"); }
            for (int i = 0; cd != null && i < tiers.length && vd == null; i++) {
                int flags = tiers[i];
                try {
                    Object o = cd.invoke(dm, label, w, h, dpi, reader.getSurface(), flags);
                    if (o instanceof VirtualDisplay) { vd = (VirtualDisplay) o; usedFlags = flags; }
                } catch (Throwable t) {
                    Throwable c = t;
                    if (t instanceof java.lang.reflect.InvocationTargetException && ((java.lang.reflect.InvocationTargetException) t).getCause() != null) c = ((java.lang.reflect.InvocationTargetException) t).getCause();
                    errs.append(flags).append(":").append(c.getClass().getSimpleName()).append(":").append(c.getMessage()).append(";");
                }
            }
            if (vd == null) {
                System.out.println("ERR create " + errs);
                write(new File(dir, "display.txt"), "ERR create " + errs + "\n");
                return;
            }
            Display disp = vd.getDisplay();
            int id = disp == null ? -1 : disp.getDisplayId();
            int imePolicy = -1;
            if (id > 0 && Build.VERSION.SDK_INT >= 31) imePolicy = hideDisplayIme(id);
            write(new File(dir, "display.txt"), id + " " + w + " " + h + " " + usedFlags + "\n");
            writeReadable(new File(liveMetaPath), id + " " + w + " " + h + "\n");
            writeReadable(new File(dir, "ime-policy.txt"), imePolicy + "\n");
            System.out.println("display " + id + " flags " + usedFlags + " imePolicy " + imePolicy);
            File cmdFile = new File(dir, "cmd.txt");
            File resFile = new File(dir, "result.txt");
            long nextFramePoll = 0;
            long nextLive = 0;
            while (true) {
                try { Thread.sleep(150); } catch (Throwable t) {}
                long now = System.currentTimeMillis();
                // Live preview for the in-app mini window / takeover screen.
                if (now >= nextFramePoll) {
                    updateLatestFrame(reader);
                    nextFramePoll = now + 700;
                }
                if (now >= nextLive && lastFrame != null) {
                    previewFrame = makePreview(lastFrame);
                    writeLiveJpeg();
                    nextLive = now + 1200;
                }
                if (!cmdFile.exists()) continue;
                String cmd = read(cmdFile);
                try { cmdFile.delete(); } catch (Throwable t) {}
                if (cmd == null) continue;
                cmd = cmd.trim();
                if (cmd.isEmpty()) continue;
                if (cmd.startsWith("shot")) {
                    String[] p = cmd.split(" ", 2);
                    String out = p.length > 1 ? p[1].trim() : "/data/local/tmp/dsh_vscreen/shot.png";
                    boolean ok = saveShot(reader, out);
                    write(resFile, ok ? ("ok " + out + "\n") : "ERR shot\n");
                } else if (cmd.equals("stop")) {
                    try { vd.release(); } catch (Throwable t) {}
                    try { reader.close(); } catch (Throwable t) {}
                    try { new File(liveImgPath).delete(); } catch (Throwable t) {}
                    try { new File(liveMetaPath).delete(); } catch (Throwable t) {}
                    write(resFile, "ok stop\n");
                    return;
                } else {
                    write(resFile, "ERR unknown\n");
                }
            }
        } catch (Throwable t) {
            write(new File(dir, "display.txt"), "ERR " + t + "\n");
        }
    }

    static Context systemContext() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Method sm = at.getMethod("systemMain");
            Object th = sm.invoke(null);
            Object sc = at.getMethod("getSystemContext").invoke(th);
            if (sc instanceof Context) return (Context) sc;
        } catch (Throwable t) {}
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object th = at.getMethod("systemMain").invoke(null);
            Object app = at.getMethod("getSystemApplication").invoke(th);
            if (app instanceof Context) return (Context) app;
        } catch (Throwable t) {}
        return null;
    }

    /** Context claiming the shell package (uid 2000) so DisplayManagerService accepts virtual displays. */
    static class ShellCtx extends ContextWrapper {
        ShellCtx(Context base) { super(base); }
        @Override public String getPackageName() { return "com.android.shell"; }
        @Override public String getOpPackageName() { return "com.android.shell"; }
        @Override public String getAttributionTag() { return null; }
        @Override public Context getApplicationContext() { return this; }
    }

    static Bitmap lastFrame = null;

    static boolean saveShot(ImageReader reader, String outPath) {
        Image img = null;
        long end = System.currentTimeMillis() + 1500;
        while (System.currentTimeMillis() < end) {
            try { img = reader.acquireLatestImage(); } catch (Throwable t) {}
            if (img != null) break;
            try { Thread.sleep(80); } catch (Throwable t) {}
        }
        if (img != null) {
            try {
                Bitmap frame = frameBitmap(img);
                if (frame != null) lastFrame = frame;
                try { img.close(); } catch (Throwable t2) {}
            } catch (Throwable t) {
                try { img.close(); } catch (Throwable t2) {}
            }
        }
        if (lastFrame == null) return false;
        try {
            File f = new File(outPath);
            File parent = f.getParentFile();
            if (parent != null) parent.mkdirs();
            FileOutputStream fos = new FileOutputStream(f);
            lastFrame.compress(Bitmap.CompressFormat.PNG, 100, fos);
            fos.close();
            return true;
        } catch (Throwable t) { return false; }
    }

    static void updateLatestFrame(ImageReader reader) {
        Image img = null;
        try { img = reader.acquireLatestImage(); } catch (Throwable t) {}
        if (img == null) return;
        try {
            Bitmap frame = frameBitmap(img);
            if (frame != null) lastFrame = frame;
        } catch (Throwable t) {
        } finally {
            try { img.close(); } catch (Throwable t2) {}
        }
    }

    /** Convert an RGBA Image into a tightly packed Bitmap, avoiding a second copy when there is no row padding. */
    static Bitmap frameBitmap(Image img) {
        Image.Plane[] planes = img.getPlanes();
        ByteBuffer buf = planes[0].getBuffer();
        int pixelStride = planes[0].getPixelStride();
        int rowStride = planes[0].getRowStride();
        int iw = img.getWidth(), ih = img.getHeight();
        int rowPadding = rowStride - pixelStride * iw;
        Bitmap raw = Bitmap.createBitmap(iw + rowPadding / pixelStride, ih, Bitmap.Config.ARGB_8888);
        raw.copyPixelsFromBuffer(buf);
        if (rowPadding <= 0) return raw;
        try {
            return Bitmap.createBitmap(raw, 0, 0, iw, ih);
        } finally {
            raw.recycle();
        }
    }

    static Bitmap makePreview(Bitmap full) {
        try {
            if (full == null) return null;
            int fw = full.getWidth(), fh = full.getHeight();
            int tw = 480;
            if (fw <= tw) return full;
            int th = Math.max(1, Math.round(fh * (tw / (float) fw)));
            return Bitmap.createScaledBitmap(full, tw, th, true);
        } catch (Throwable t) { return full; }
    }

    static void writeLiveJpeg() {
        Bitmap p = previewFrame;
        if (p == null) return;
        try {
            File out = new File(liveImgPath);
            File dir = out.getParentFile();
            if (dir == null) return;
            dir.mkdirs();
            File tmp = new File(dir, ".vscreen-live.tmp");
            FileOutputStream fos = new FileOutputStream(tmp);
            p.compress(Bitmap.CompressFormat.JPEG, 55, fos);
            fos.close();
            tmp.setReadable(true, false);
            try { out.delete(); } catch (Throwable t) {}
            tmp.renameTo(out);
            out.setReadable(true, false);
        } catch (Throwable t) {}
    }

    static void writeReadable(File f, String s) {
        try {
            File parent = f.getParentFile();
            if (parent != null) parent.mkdirs();
            FileOutputStream fos = new FileOutputStream(f);
            fos.write(s.getBytes("UTF-8"));
            fos.close();
            f.setReadable(true, false);
        } catch (Throwable t) {}
    }

    /**
     * Set the virtual display's IME policy to HIDE (2). Virtual displays default to
     * FALLBACK_DISPLAY: an EditText there opens the system keyboard on the main display and
     * steals its IME client. Hiding it keeps the main screen's keyboard/focus untouched; our
     * text path uses clipboard paste, so background apps still receive text without an IME.
     * Returns the read-back policy (2 on success), or a negative diagnostic code.
     */
    static int hideDisplayIme(int displayId) {
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            IBinder binder = (IBinder) sm.getMethod("getService", String.class).invoke(null, "window");
            if (binder == null) return -1;
            Class<?> stub = Class.forName("android.view.IWindowManager$Stub");
            Object wm = stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
            Class<?> iwm = Class.forName("android.view.IWindowManager");
            try {
                iwm.getMethod("setDisplayImePolicy", int.class, int.class).invoke(wm, displayId, 2);
                try {
                    Object p = iwm.getMethod("getDisplayImePolicy", int.class).invoke(wm, displayId);
                    if (p instanceof Number) return ((Number) p).intValue();
                } catch (Throwable ignored) {}
                return 2;
            } catch (Throwable t) {
                try {
                    iwm.getMethod("setShouldShowIme", int.class, boolean.class).invoke(wm, displayId, false);
                    return 2;
                } catch (Throwable t2) {
                    return -2;
                }
            }
        } catch (Throwable t) {
            return -3;
        }
    }

    static String read(File f) {
        try { return new String(Files.readAllBytes(f.toPath()), "UTF-8"); } catch (Throwable t) { return null; }
    }

    static void write(File f, String s) {
        try {
            FileOutputStream fos = new FileOutputStream(f);
            fos.write(s.getBytes("UTF-8"));
            fos.close();
        } catch (Throwable t) {}
    }
}
