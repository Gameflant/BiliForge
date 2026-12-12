package com.feringsapp.biliforge

import android.app.Application
import android.util.Log
import com.feringsapp.biliforge.core.shizuku.ShizukuBridge
import com.feringsapp.biliforge.ui.UiSettings
import com.feringsapp.biliforge.work.ForgeCore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BiliForgeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        installCrashLogger()
        ShizukuBridge.init(this)
        ForgeCore.attach(this)
        com.feringsapp.biliforge.work.TaskLedger.attach(this)
        UiSettings.load(this)
    }

    /** 崩溃时把堆栈写到 filesDir/last_crash.txt，便于在「运行日志」页查看 */
    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                File(filesDir, "last_crash.txt").writeText(
                    "time=$time\nthread=${thread.name}\n\n" + Log.getStackTraceString(throwable),
                )
            }
            previous?.uncaughtException(thread, throwable)
        }
    }
}
