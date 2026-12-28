package dev.dsh.mobile;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Older Android releases only extract lib*.so from the APK's native library directory.
 * Node's runtime also needs versioned SONAMEs such as libz.so.1 and libicudata.so.79.
 * Copy those missing entries from our own APK into app storage and put that directory
 * on LD_LIBRARY_PATH when launching Node.
 */
public final class NativeLibs {
    private NativeLibs() {}
    private static volatile File cachedOut;

    public static synchronized File ensureExtraLibs(Context ctx) {
        File out = new File(ctx.getFilesDir(), "native-extra");
        if (cachedOut != null && cachedOut.exists() && cachedOut.equals(out)) return cachedOut;
        try {
            out.mkdirs();
            String abi = ctx.getApplicationInfo().nativeLibraryDir;
            File nativeDir = abi == null ? null : new File(abi);
            ZipFile zf = new ZipFile(ctx.getPackageCodePath());
            try {
                Enumeration<? extends ZipEntry> en = zf.entries();
                byte[] buf = new byte[65536];
                while (en.hasMoreElements()) {
                    ZipEntry e = en.nextElement();
                    String name = e.getName();
                    if (!name.startsWith("lib/arm64-v8a/") || name.endsWith("/")) continue;
                    String lib = name.substring("lib/arm64-v8a/".length());
                    if (lib.length() == 0 || lib.indexOf('/') >= 0) continue;
                    if (nativeDir != null && new File(nativeDir, lib).exists()) continue;
                    File target = new File(out, lib);
                    if (target.exists()) {
                        long sz = e.getSize();
                        if (sz < 0 || target.length() == sz) continue;
                    }
                    try (InputStream in = zf.getInputStream(e);
                         FileOutputStream fo = new FileOutputStream(target)) {
                        int n;
                        while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
                    }
                    target.setReadable(true, false);
                    target.setExecutable(true, false);
                }
            } finally {
                try { zf.close(); } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            try { android.util.Log.w("DSHMobile", "extra native libs: " + t); } catch (Throwable ignored) {}
        }
        cachedOut = out;
        return out;
    }
}
