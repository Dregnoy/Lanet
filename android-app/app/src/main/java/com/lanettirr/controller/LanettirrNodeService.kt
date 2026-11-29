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
        private const val ASSET_VERSION = "2.1.9-1"
    }

    @Volatile
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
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
                    val appDir = prepareAssets()
                    val bootstrap = File(appDir, "android-bootstrap.mjs")
                    NodeBridge.startNodeWithArguments(
                        arrayOf("node", bootstrap.absolutePath, port.toString())
                    )
                } catch (_: Throwable) {
                } finally {
                    stopSelf()
                }
            }.start()
        }

        return START_STICKY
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

    private fun prepareAssets(): File {
        val targetRoot = File(filesDir, "lanettirr")
        val marker = File(targetRoot, ".asset-version")
        if (marker.exists() && marker.readText().trim() == ASSET_VERSION) {
            return targetRoot
        }
        targetRoot.mkdirs()
        copyAssetFolder("lanettirr", targetRoot)
        marker.writeText(ASSET_VERSION)
        return targetRoot
    }

    private fun copyAssetFolder(assetPath: String, destDir: File) {
        val list = assets.list(assetPath) ?: return
        if (list.isEmpty()) {
            // Single file
            val preserve = (destDir.name == "saved-config.json" || destDir.name == "blacklist.json") && destDir.exists()
            if (preserve) return
            destDir.parentFile?.mkdirs()
            assets.open(assetPath).use { input ->
                FileOutputStream(destDir).use { out ->
                    input.copyTo(out)
                }
            }
            return
        }
        destDir.mkdirs()
        for (item in list) {
            copyAssetFolder("$assetPath/$item", File(destDir, item))
        }
    }
}
