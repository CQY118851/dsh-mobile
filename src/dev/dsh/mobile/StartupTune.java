package dev.dsh.mobile;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Small, idempotent profile cleanups that remove duplicated plugin registrations.
 * The auto-review plugin is already delivered by the web profile bundle list, and
 * the old manual insert loaded it twice. Removing the duplicate keeps auto-review
 * working while shortening engine startup.
 */
public final class StartupTune {
    private StartupTune() {}

    private static final String FLUSHER_NAME = "cache-flusher.cjs";
    private static final String FLUSHER_JS = "(function(){\n"
            + "try {\n"
            + "  var mod = require('node:module');\n"
            + "  if (typeof mod.flushCompileCache !== 'function') return;\n"
            + "  var argv = (process.argv || []).slice(1).join(' ');\n"
            + "  if (argv.indexOf('node_modules/@deepseek-ai/dsh/lib/bin.js') < 0) return;\n"
            + "  var busy = false;\n"
            + "  function flush(){ if (busy) return; busy = true; try { mod.flushCompileCache(); } catch (e) {} busy = false; }\n"
            + "  var first = setTimeout(function(){ flush(); var timer = setInterval(flush, 30000); if (timer && timer.unref) timer.unref(); }, 20000);\n"
            + "  if (first && first.unref) first.unref();\n"
            + "  process.on('exit', flush);\n"
            + "} catch (e) {}\n"
            + "})();\n";

    private static final String AUTO_REVIEW_BLOCK =
            "    - id: auto-review\n      name: '@deepseek-ai/dsh-experimental-auto-review'\n";
    private static final String AUTO_REVIEW_BUNDLE = "@deepseek-ai/dsh-experimental-auto-review";

    public static synchronized void optimizeProfile(File filesDir) {
        try {
            File web = new File(filesDir, "dsh-home/profiles/web");
            File patch = new File(web, "cordis.patch.yml");
            File pkg = new File(web, "package.json");
            if (!patch.isFile() || !pkg.isFile()) return;
            String pkgText = new String(Files.readAllBytes(pkg.toPath()), StandardCharsets.UTF_8);
            if (!pkgText.contains("\"" + AUTO_REVIEW_BUNDLE + "\"")) return;
            String patchText = new String(Files.readAllBytes(patch.toPath()), StandardCharsets.UTF_8);
            if (!patchText.contains(AUTO_REVIEW_BLOCK)) return;
            File backup = new File(web, "cordis.patch.yml.bak-before-dedup");
            if (!backup.exists()) {
                Files.copy(patch.toPath(), backup.toPath());
            }
            String cleaned = patchText.replace(AUTO_REVIEW_BLOCK, "");
            try (FileOutputStream out = new FileOutputStream(patch)) {
                out.write(cleaned.getBytes(StandardCharsets.UTF_8));
            }
            try { android.util.Log.i("DSHMobile", "removed duplicate auto-review insert"); } catch (Throwable ignored) {}
        } catch (Throwable t) {
            try { android.util.Log.w("DSHMobile", "profile dedupe failed: " + t); } catch (Throwable ignored) {}
        }
    }

    /**
     * Node only flushes its compile cache on a graceful exit; the app is often force-stopped or
     * the engine is killed during updates. A tiny preload flushes the cache periodically so the
     * next cold start can reuse more bytecode.
     */
    public static synchronized File ensureCompileCacheFlusher(File filesDir) {
        try {
            File f = new File(filesDir, FLUSHER_NAME);
            String old = f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : null;
            if (!FLUSHER_JS.equals(old)) {
                try (FileOutputStream out = new FileOutputStream(f)) {
                    out.write(FLUSHER_JS.getBytes(StandardCharsets.UTF_8));
                }
            }
            return f;
        } catch (Throwable t) {
            try { android.util.Log.w("DSHMobile", "cache flusher: " + t); } catch (Throwable ignored) {}
            return null;
        }
    }
}
