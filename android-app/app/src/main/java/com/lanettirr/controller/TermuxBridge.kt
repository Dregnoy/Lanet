package com.lanettirr.controller

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

object TermuxBridge {
    private const val TERMUX_PACKAGE = "com.termux"
    private const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
    private const val SERVICE_CLASS = "com.termux.app.RunCommandService"

    private const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
    private const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
    private const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
    private const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"

    private const val TERMUX_HOME = "/data/data/com.termux/files/home"

    enum class Action(val scriptPath: String, val label: String) {
        START("$TERMUX_HOME/.shortcuts/Lanettirr-Start", "Başlat"),
        STOP("$TERMUX_HOME/.shortcuts/Lanettirr-Stop", "Durdur"),
        UPDATE("$TERMUX_HOME/.shortcuts/Lanettirr-Update", "Güncelle")
    }

    fun isTermuxInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    fun openTermux(context: Context): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(TERMUX_PACKAGE) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return true
    }

    fun runAction(context: Context, action: Action): Result<Unit> {
        if (!isTermuxInstalled(context)) {
            return Result.failure(IllegalStateException("Termux yüklü değil"))
        }
        return runCatching {
            val intent = Intent(ACTION_RUN_COMMAND).apply {
                setClassName(TERMUX_PACKAGE, SERVICE_CLASS)
                putExtra(EXTRA_COMMAND_PATH, action.scriptPath)
                putExtra(EXTRA_ARGUMENTS, emptyArray<String>())
                putExtra(EXTRA_WORKDIR, "$TERMUX_HOME/lanettirr")
                putExtra(EXTRA_BACKGROUND, true)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
