package dev.dsh.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import java.util.regex.Pattern

/**
 * Foreground service that keeps the app process alive and can warm the local engine in the
 * background (boot / app update / system restart) so the app opens straight into chat.
 */
class EngineService : Service() {

    @Volatile
    private var offlineAgent: Process? = null
    private var sceneObserver: ContentObserver? = null
    private var sceneReceiver: BroadcastReceiver? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        val auto = intent == null || intent.getBooleanExtra("autoStart", false)
        try {
            startForeground(NOTIF_ID, buildEngineNotification(auto && !portOpen(PORT)))
        } catch (t: Throwable) {
        }
        try {
            if (SceneRepair.isSceneInstalled(applicationContext)) {
                SceneRepair.startIfNeeded(applicationContext)
                if (sceneObserver == null) {
                    val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
                        override fun onChange(selfChange: Boolean) {
                            try { SceneRepair.maybeAutoRepair(applicationContext, "adb-wifi-setting") } catch (t: Throwable) {}
                        }
                    }
                    contentResolver.registerContentObserver(Settings.Global.getUriFor("adb_wifi_enabled"), false, obs)
                    sceneObserver = obs
                }
                if (sceneReceiver == null) {
                    val receiver = object : BroadcastReceiver() {
                        override fun onReceive(context: Context?, intent: Intent?) {
                            try { SceneRepair.maybeAutoRepair(applicationContext, "user-present") } catch (t: Throwable) {}
                        }
                    }
                    val filter = IntentFilter(Intent.ACTION_USER_PRESENT)
                    if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                    else registerReceiver(receiver, filter)
                    sceneReceiver = receiver
                }
                SceneRepair.maybeAutoRepair(applicationContext, "service-start")
            }
        } catch (t: Throwable) {}
        // intent == null means Android re-created the sticky service after the process was killed: warm the engine again
        if (auto) {
            Thread({ try { ensureEngine() } catch (t: Throwable) {} }, "dsh-service-engine").start()
        }
        // Defer the offline snapshot agent: starting a second Node process during engine
        // startup competes for CPU and the watchdog reaches it within 20 seconds.
        startWatchdog()
        return START_STICKY
    }

    /** If the Activity is gone (backgrounded/swiped away) or the engine exits unexpectedly,
     *  keep the local engine alive without needing a visible UI. */
    private fun startWatchdog() {
        if (watchdogStarted) return
        watchdogStarted = true
        Thread({
            while (true) {
                try { Thread.sleep(10000) } catch (t: Throwable) { return@Thread }
                try {
                    ensureOfflineAgent()
                    val up = portOpen(PORT)
                    updateForegroundNotification()
                    if (!up && !starting.get() && !restarting) {
                        val log = File(getExternalFilesDir(null) ?: filesDir, "engine.log")
                        val fresh = log.exists() && System.currentTimeMillis() - log.lastModified() < 15000
                        if (MainActivity.current == null || !fresh) ensureEngine()
                    }
                } catch (t: Throwable) {}
            }
        }, "dsh-engine-watchdog").apply { isDaemon = true }.start()
    }

    /** 轻量断网保护智能体：只做本地快照，不加载 1B 模型、不做推理。 */
    @Synchronized
    private fun ensureOfflineAgent() {
        try {
            val existing = offlineAgent
            if (existing != null) {
                try { if (existing.isAlive) return } catch (t: Throwable) {}
            }
            val nativeDir = applicationInfo.nativeLibraryDir
            val extraNativeLibs = NativeLibs.ensureExtraLibs(applicationContext)
            val node = File(nativeDir, "libnodejs.so")
            val homeDir = File(filesDir, "home")
            val dshHome = File(filesDir, "dsh-home")
            val script = File(dshHome, "offline-agent/index.mjs")
            if (!node.exists() || !script.exists()) return
            val binDir = File(filesDir, "bin")
            val cacheTmp = File(filesDir, "cache/tmp")
            cacheTmp.mkdirs()
            val log = File(getExternalFilesDir(null) ?: filesDir, "offline-agent-process.log")
            val pb = ProcessBuilder(node.absolutePath, script.absolutePath)
            pb.directory(homeDir)
            pb.redirectErrorStream(true)
            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(log))
            val env = pb.environment()
            env["HOME"] = homeDir.absolutePath
            env["DSH_HOME"] = dshHome.absolutePath
            env["LD_LIBRARY_PATH"] = extraNativeLibs.absolutePath + ":" + nativeDir
            env["PATH"] = binDir.absolutePath + ":/system/bin:/system/xbin"
            env["TMPDIR"] = cacheTmp.absolutePath
            env["TZ"] = "Asia/Shanghai"
            env["GIT_EXEC_PATH"] = File(filesDir, "git-core").absolutePath
            env["GIT_TERMINAL_PROMPT"] = "0"
            val ca = File(filesDir, "certs/android-ca.pem")
            if (ca.exists()) env["NODE_EXTRA_CA_CERTS"] = ca.absolutePath
            offlineAgent = pb.start()
        } catch (t: Throwable) {
        }
    }

    override fun onDestroy() {
        try { offlineAgent?.destroy() } catch (t: Throwable) {}
        offlineAgent = null
        try { sceneObserver?.let { contentResolver.unregisterContentObserver(it) } } catch (t: Throwable) {}
        try { sceneReceiver?.let { unregisterReceiver(it) } } catch (t: Throwable) {}
        sceneObserver = null
        sceneReceiver = null
        super.onDestroy()
    }

    fun ensureEngine() {
        if (portOpen(PORT)) return
        if (!starting.compareAndSet(false, true)) return
        updateForegroundNotification()
        try {
            if (restarting || portOpen(PORT)) return
            val filesDir = filesDir
            StartupTune.optimizeProfile(filesDir)
            val ext = getExternalFilesDir(null)
            val log = File(ext ?: filesDir, "engine.log")
            val urlF = File(filesDir, "engine-url.txt")
            val saved = readText(urlF)
            if (saved != null && saved.trim().startsWith("http://") && saved.contains(":$PORT/") && portOpen(PORT)) return
            if (log.exists() && System.currentTimeMillis() - log.lastModified() < 4000) return // the activity is probably starting it
            val engineDir = File(filesDir, "engine")
            if (!File(engineDir, "node_modules/@deepseek-ai/dsh/lib/bin.js").exists()) return
                // Invalidate the previous engine generation before spawning. Otherwise a reader that
                // sees the new listener open before the new URL is written can load the old token,
                // causing an auth-error round trip and a bogus engine auth cookie check.
                writeText(urlF, "")
                writeText(log, "=== service engine starting ===\n")
                val realHome = File(filesDir, "home")
                val homeDir = File(filesDir, "dsh-home")
                val tmpDir = File(filesDir, "tmp")
                val binDir = File(filesDir, "bin")
                realHome.mkdirs(); homeDir.mkdirs(); tmpDir.mkdirs(); binDir.mkdirs()
                val nativeDir = applicationInfo.nativeLibraryDir
                val extraNativeLibs = NativeLibs.ensureExtraLibs(applicationContext)
                val tmNode = File(nativeDir, "libnodejs.so")
                val nodeExe = (if (tmNode.exists()) tmNode else File(nativeDir, "libdshnode.so")).absolutePath
                linkTool(binDir, "node", File(nodeExe))
                linkTool(binDir, "llama-mtmd-cli", File(nativeDir, "libllama_mtmd_cli.so"))
                linkTool(binDir, "rg", File(nativeDir, "librg.so"))
                linkTool(binDir, "bash", File(nativeDir, "libbash.so"))
                linkTool(binDir, "sh", File(nativeDir, "libbash.so"))
                linkTool(filesDir, "sh", File(nativeDir, "libbash.so"))
                linkTool(binDir, "git", File(nativeDir, "libgit.so"))
                linkTool(binDir, "less", File(nativeDir, "libless.so"))
                linkTool(binDir, "git-remote-http", File(nativeDir, "libgit-remote-http.so"))
                linkTool(binDir, "git-remote-https", File(nativeDir, "libgit-remote-http.so"))
                linkTool(binDir, "git-upload-pack", File(nativeDir, "libgit.so"))
                linkTool(binDir, "git-receive-pack", File(nativeDir, "libgit.so"))
                linkTool(binDir, "git-upload-archive", File(nativeDir, "libgit.so"))
                val gitCore = File(filesDir, "git-core"); gitCore.mkdirs()
                linkTool(gitCore, "git-remote-http", File(nativeDir, "libgit-remote-http.so"))
                linkTool(gitCore, "git-remote-https", File(nativeDir, "libgit-remote-http.so"))
                linkTool(gitCore, "git-upload-pack", File(nativeDir, "libgit.so"))
                linkTool(gitCore, "git-receive-pack", File(nativeDir, "libgit.so"))
                linkTool(gitCore, "git-upload-archive", File(nativeDir, "libgit.so"))
                linkTool(gitCore, "git-credential-store", File(nativeDir, "libgit.so"))
                linkTool(gitCore, "git-credential-cache", File(nativeDir, "libgit.so"))
                linkTool(gitCore, "git-credential-cache--daemon", File(nativeDir, "libgit.so"))
                val gitTemplates = File(filesDir, "git-templates"); gitTemplates.mkdirs()
                val workDir = File(filesDir, "work"); workDir.mkdirs()
                val cacheTmp = File(filesDir, "cache/tmp"); cacheTmp.mkdirs()
                val cc = File(filesDir, "cache/node-compile-cache"); cc.mkdirs()
                val cmd = ArrayList<String>()
                cmd.add(nodeExe)
                cmd.add("--expose-internals")
                cmd.add("--max-old-space-size=2048")
                cmd.add("--network-family-autoselection-attempt-timeout=1500")
                cmd.add(File(engineDir, "node_modules/@deepseek-ai/dsh/lib/bin.js").absolutePath)
                cmd.add("--profile"); cmd.add("web")
                val startupOverlay = File(filesDir, "startup-lite.patch.yml")
                MainActivity.writeStartupOverlay(filesDir, true)
                cmd.add("--patch"); cmd.add(startupOverlay.absolutePath)
                cmd.add("--no-open"); cmd.add("--port"); cmd.add(PORT.toString())
                if (File(filesDir, ".lan-access").exists()) {
                    val lan = lanIp()
                    if (lan != null) {
                        cmd.add("--host"); cmd.add(lan)
                        cmd.add("--trusted-host"); cmd.add("$lan:$PORT")
                    }
                }
                val pb = ProcessBuilder(cmd)
                pb.directory(workDir)
                pb.redirectErrorStream(true)
                val env = pb.environment()
                env["HOME"] = realHome.absolutePath
                env["DSH_HOME"] = homeDir.absolutePath
                env["TMPDIR"] = cacheTmp.absolutePath
                env["SHELL"] = "/system/bin/sh"
                env["TZ"] = "Asia/Shanghai"
                env["DSH_ANDROID_TZ"] = "Asia/Shanghai"
                env["DSH_NODE_BIN"] = nodeExe
                env["DSH_NATIVE_DIR"] = nativeDir
                env["LD_LIBRARY_PATH"] = extraNativeLibs.absolutePath + ":" + nativeDir
                env["PATH"] = binDir.absolutePath + ":/system/bin:/system/xbin"
                env["DSH_ANDROID_PACKAGE"] = packageName
                env["DSH_ANDROID_LOCALE"] = java.util.Locale.getDefault().toLanguageTag()
                env["DSH_TELEMETRY_DISABLED"] = "1"
                env["DSH_PERMISSION_MODE"] = "danger-full-access"
                var nodeOptions = "--max-old-space-size=2048 --network-family-autoselection-attempt-timeout=1500"
                val cacheFlusher = StartupTune.ensureCompileCacheFlusher(filesDir)
                if (cacheFlusher != null) nodeOptions += " --require " + cacheFlusher.absolutePath
                env["NODE_OPTIONS"] = nodeOptions
                env["NARB_DISABLE_NATIVE_CACHE"] = "1"
                env["LANG"] = "C.UTF-8"
                env["NODE_EXTRA_CA_CERTS"] = File(filesDir, "certs/android-ca.pem").absolutePath
                env["GIT_EXEC_PATH"] = gitCore.absolutePath
                env["GIT_TEMPLATE_DIR"] = gitTemplates.absolutePath
                env["GIT_TERMINAL_PROMPT"] = "0"
                env["GIT_SSL_CAINFO"] = File(filesDir, "certs/android-ca.pem").absolutePath
                env["NODE_COMPILE_CACHE"] = cc.absolutePath
                val startMs = System.currentTimeMillis()
                val p = pb.start()
                appendLine(log, "=== service engine started ===")
                val r = BufferedReader(InputStreamReader(p.inputStream, StandardCharsets.UTF_8))
                val pat = Pattern.compile("dsh web: (http://\\S+)")
                Thread({
                    try {
                        while (true) {
                            val line = r.readLine() ?: break
                            appendLine(log, line)
                            val m = pat.matcher(line)
                            if (m.find()) {
                                writeText(urlF, m.group(1))
                                updateForegroundNotification()
                            }
                        }
                    } catch (t: Throwable) {
                    }
                    try { p.waitFor() } catch (t: Throwable) {}
                    appendLine(log, "=== service engine exited ===")
                    updateForegroundNotification()
                }, "dsh-service-engine-log").apply { isDaemon = true }.start()
                // Do not hold `starting` for the whole engine lifetime: if the process stays alive
                // but never opens its port, release the flag after 30s so the watchdog can recover.
                var up = false
                for (i in 0 until 60) {
                    if (portOpen(PORT)) { up = true; break }
                    if (!p.isAlive) break
                    try { Thread.sleep(500) } catch (t: Throwable) { break }
                }
                if (up) {
                    appendLine(log, "=== service engine ready in " + (System.currentTimeMillis() - startMs) + "ms ===")
                    // Plugins such as MCP tool servers are loaded through an overlay. Once the UI
                    // listener is up, switch the overlay to an empty list so HMR can hot-load them.
                    Thread({
                        try { Thread.sleep(2500) } catch (t: Throwable) { return@Thread }
                        MainActivity.writeStartupOverlay(filesDir, false)
                        appendLine(log, "=== deferred plugins released ===")
                    }, "dsh-lite-release").apply { isDaemon = true }.start()
                }
                if (!up && p.isAlive) {
                    try { p.destroy() } catch (t: Throwable) {}
                    appendLine(log, "=== service engine start timed out, killed ===")
                }
        } catch (t: Throwable) {
        } finally {
            starting.set(false)
            updateForegroundNotification()
        }
    }

    private fun buildEngineNotification(startingNow: Boolean): Notification {
        val up = portOpen(PORT)
        val text = when {
            up -> "DeepSeek Harness 已就绪"
            startingNow || starting.get() -> "正在启动本地引擎…"
            else -> "本地引擎未运行，点按打开并启动"
        }
        val pi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("DSH Mobile")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentIntent(pi)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
        return b.build()
    }

    private fun updateForegroundNotification() {
        try {
            val nm = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.notify(NOTIF_ID, buildEngineNotification(false))
        } catch (t: Throwable) {
        }
    }

    private fun linkTool(dir: File, name: String, target: File) {
        try {
            if (!target.exists()) return
            val link = File(dir, name)
            try { Files.deleteIfExists(link.toPath()) } catch (t: Throwable) {}
            Files.createSymbolicLink(link.toPath(), target.toPath())
        } catch (t: Throwable) {
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    fun createChannel() {
        try {
            val nm = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(CHANNEL_ID, "DSH Mobile 引擎", NotificationManager.IMPORTANCE_LOW)
                ch.setShowBadge(false)
                nm.createNotificationChannel(ch)
            }
        } catch (t: Throwable) {
        }
    }

    companion object {
        const val NOTIF_ID = 1001
        const val CHANNEL_ID = "dsh_mobile_engine"
        const val PORT = 38471
        @JvmField
        val starting = AtomicBoolean(false)
        /** Set while the Activity is deliberately killing/replacing the engine, so the watchdog stays out of the way. */
        @Volatile
        @JvmField
        var restarting = false
        @Volatile
        private var watchdogStarted = false

        @JvmStatic
        fun portOpen(port: Int): Boolean {
            val s = Socket()
            return try {
                s.connect(InetSocketAddress("127.0.0.1", port), 500)
                true
            } catch (t: Throwable) {
                false
            } finally {
                try { s.close() } catch (t: Throwable) {}
            }
        }

        @JvmStatic
        fun lanIp(): String? {
            try {
                val ifs = java.net.NetworkInterface.getNetworkInterfaces()
                while (ifs != null && ifs.hasMoreElements()) {
                    val ni = ifs.nextElement() ?: continue
                    if (!ni.isUp || ni.isLoopback) continue
                    val asx = ni.inetAddresses
                    while (asx.hasMoreElements()) {
                        val a = asx.nextElement()
                        if (a is java.net.Inet4Address && a.isSiteLocalAddress && !a.isLoopbackAddress) return a.hostAddress
                    }
                }
            } catch (t: Throwable) {
            }
            return null
        }

        @JvmStatic
        fun readText(f: File?): String? {
            try {
                if (f == null || !f.exists()) return null
                val b = ByteArray(f.length().toInt())
                val inp = FileInputStream(f)
                var off = 0
                var n: Int
                while (off < b.size) {
                    n = inp.read(b, off, b.size - off)
                    if (n <= 0) break
                    off += n
                }
                inp.close()
                return String(b, 0, off, StandardCharsets.UTF_8)
            } catch (t: Throwable) {
                return null
            }
        }

        @JvmStatic
        fun writeText(f: File, s: String) {
            try {
                f.parentFile?.mkdirs()
                val fos = FileOutputStream(f)
                fos.write(s.toByteArray(StandardCharsets.UTF_8))
                fos.close()
            } catch (t: Throwable) {
            }
        }

        @JvmStatic
        fun appendLine(f: File, line: String) {
            try {
                f.parentFile?.mkdirs()
                val fos = FileOutputStream(f, true)
                fos.write((line + "\n").toByteArray(StandardCharsets.UTF_8))
                fos.close()
            } catch (t: Throwable) {
            }
        }
    }
}
