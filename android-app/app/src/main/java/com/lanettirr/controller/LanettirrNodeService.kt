package com.lanettirr.controller

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Process
import androidx.core.app.NotificationCompat
import java.io.File
import java.io.FileOutputStream

class LanettirrNodeService : Service() {

    companion object {
        const val ACTION_START = "com.lanettirr.controller.START"
        const val ACTION_STOP = "com.lanettirr.controller.STOP"
        const val EXTRA_PORT = "port"
        private const val CHANNEL_ID = "lanettirr_node_channel"
        private const val NOTIF_ID = 17410
        private const val ASSET_VERSION = "2.1.9-3"
    }

    @Volatile
    private var started = false
    @Volatile
    private var csHostProcess: java.lang.Process? = null

    override fun onBind(intent: Intent?): IBinder? = null

    private fun writeState(state: String) {
        try {
            File(filesDir, "service-state.txt").writeText(state)
        } catch (_: Throwable) {}
    }

    private fun appendLog(msg: String) {
        try {
            val f = File(filesDir, "service.log")
            if (f.exists() && f.length() > 128_000) {
                f.writeText("")
            }
            f.appendText("${System.currentTimeMillis()}: $msg\n")
        } catch (_: Throwable) {}
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            writeState("STOPPED")
            appendLog("Durdurma komutu alındı.")
            try { csHostProcess?.destroyForcibly() } catch (_: Throwable) {}
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            Process.killProcess(Process.myPid())
            return START_NOT_STICKY
        }

        val port = intent?.getIntExtra(EXTRA_PORT, 17410) ?: 17410
        startForegroundNotification(port)

        if (!started) {
            started = true
            Thread {
                try {
                    writeState("EXTRACTING")
                    appendLog("Dosyalar hazırlanıyor (ilk açılış biraz sürebilir)...")
                    val appDir = prepareAssets("lanettirr", preserveUserConfig = true)
                    val jreDir = prepareAssets("jre17", preserveUserConfig = false)

                    writeState("STARTING_CSHOST")
                    appendLog("cs-host başlatılıyor...")
                    startCsHostIfAvailable(appDir, jreDir)

                    val nativeDir = applicationInfo.nativeLibraryDir
                    val ffmpegPath = File(nativeDir, "libffmpeg.so").takeIf { it.exists() }?.absolutePath ?: ""
                    val ffprobePath = File(nativeDir, "libffprobe.so").takeIf { it.exists() }?.absolutePath ?: ""
                    val bootstrap = File(appDir, "android-bootstrap.mjs")

                    writeState("STARTING_NODE")
                    appendLog("Node.js başlatılıyor (port=$port, ffprobe=${ffprobePath.isNotEmpty()})...")
                    val code = NodeBridge.startNodeWithArguments(
                        arrayOf("node", bootstrap.absolutePath, port.toString(), ffmpegPath, ffprobePath)
                    )
                    appendLog("Node.js çıkış kodu: $code")
                    writeState("ERROR:Node.js çıkış kodu $code")
                } catch (t: Throwable) {
                    val err = "${t.javaClass.simpleName}: ${t.message ?: "bilinmeyen hata"}"
                    appendLog("HATA: $err")
                    writeState("ERROR:$err")
                } finally {
                    try { csHostProcess?.destroyForcibly() } catch (_: Throwable) {}
                    stopSelf()
                }
            }.start()
        }

        return START_STICKY
    }

    private fun startCsHostIfAvailable(appDir: File, jreDir: File) {
        val nativeDir = applicationInfo.nativeLibraryDir
        val javaBin = File(nativeDir, "libcsjava.so")
        val csDir = File(appDir, "cs-host")
        if (!javaBin.exists() || !jreDir.exists() || !File(csDir, "lib/cs-app.jar").exists()) {
            appendLog("cs-host atlandı (javaBin=${javaBin.exists()}, jre=${jreDir.exists()})")
            return
        }
        try {
            val cp = listOf(
                "out",
                "lib/builtins",
                "lib/okhttp-jvm.jar",
                "lib/kotlin-reflect.jar",
                "lib/cryptography-provider-jdk-jvm.jar",
                "lib/cryptography-provider-optimal-jvm.jar",
                "lib/cryptography-core-jvm.jar",
                "lib/cryptography-provider-base-jvm.jar",
                "lib/cryptography-random-jvm.jar",
                "lib/cryptography-serialization-asn1-jvm.jar",
                "lib/cryptography-serialization-asn1-modules-jvm.jar",
                "lib/cryptography-serialization-pem-jvm.jar",
                "lib/cryptography-bigint-jvm.jar",
                "lib/cs-app.jar",
                "lib/android.jar"
            ).joinToString(":") { File(csDir, it).absolutePath }

            val libDirs = listOf(
                File(jreDir, "lib").absolutePath,
                File(jreDir, "lib/jli").absolutePath,
                File(jreDir, "lib/server").absolutePath,
                nativeDir
            ).joinToString(":")

            val pb = ProcessBuilder(
                javaBin.absolutePath,
                "-Djava.home=${jreDir.absolutePath}",
                "-Xms32m",
                "-Xmx192m",
                "-XX:+UseSerialGC",
                "-XX:MaxHeapFreeRatio=20",
                "-XX:MinHeapFreeRatio=10",
                "-XX:MaxMetaspaceSize=224m",
                "-XX:MaxMetaspaceFreeRatio=30",
                "-XX:MinMetaspaceFreeRatio=10",
                "-XX:ReservedCodeCacheSize=48m",
                "-XX:CompressedClassSpaceSize=48m",
                "-cp", cp,
                "Host"
            )
            pb.directory(csDir)
            val env = pb.environment()
            env["JAVA_HOME"] = jreDir.absolutePath
            env["LD_LIBRARY_PATH"] = libDirs
            env["BB_PORT"] = "7200"
            env["BB_DEX2JAR"] = File(csDir, "tools/dex-tools-v2.4").absolutePath
            env["IS_TERMUX"] = "1"
            env["IS_LOW_MEM"] = "1"
            env["MALLOC_ARENA_MAX"] = "2"
            val logFile = File(csDir, "host.log")
            pb.redirectErrorStream(true)
            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile))
            csHostProcess = pb.start()
            appendLog("cs-host başlatıldı.")
        } catch (t: Throwable) {
            appendLog("cs-host başlatma hatası: ${t.message}")
        }
    }

    private fun startForegroundNotification(port: Int) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(ch)
        }

        val openIntent = Intent(this, MainActivity::class.java)
        val pendingOpen = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, LanettirrNodeService::class.java).apply { action = ACTION_STOP }
        val pendingStop = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notif_running, port))
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentIntent(pendingOpen)
            .addAction(0, getString(R.string.btn_stop), pendingStop)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun prepareAssets(assetFolder: String, preserveUserConfig: Boolean): File {
        val targetRoot = File(filesDir, assetFolder)
        val marker = File(targetRoot, ".asset-version")
        if (marker.exists() && marker.readText().trim() == ASSET_VERSION) {
            return targetRoot
        }
        targetRoot.mkdirs()
        copyAssetFolder(assetFolder, targetRoot, preserveUserConfig, ByteArray(32768))
        marker.writeText(ASSET_VERSION)
        return targetRoot
    }

    private fun copyAssetFolder(assetPath: String, destDir: File, preserveUserConfig: Boolean, buf: ByteArray) {
        val list = assets.list(assetPath) ?: return
        if (list.isEmpty()) {
            val preserve = preserveUserConfig &&
                (destDir.name == "saved-config.json" || destDir.name == "blacklist.json") &&
                destDir.exists()
            if (preserve) return
            destDir.parentFile?.mkdirs()
            assets.open(assetPath).use { input ->
                FileOutputStream(destDir).use { out ->
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        out.write(buf, 0, read)
                    }
                }
            }
            return
        }
        destDir.mkdirs()
        for (item in list) {
            copyAssetFolder("$assetPath/$item", File(destDir, item), preserveUserConfig, buf)
        }
    }
}
