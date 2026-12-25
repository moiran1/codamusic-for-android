package com.coda.android.core.storage

import android.content.Context
import android.os.Build
import android.util.Log
import com.coda.android.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 全局未捕获崩溃捕获器：专为鸿蒙 NEXT 卓易通等隔离 logcat 的环境设计，
 * 闪退瞬间落盘完整异常堆栈，下次打开 App 可在「设置 → 存储、备份与日志」一键复制。
 */
object CrashReporter {
    private const val FILE_NAME = "last_crash.txt"
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.CHINA).format(Date())
                val report = buildString {
                    appendLine("=== Coda Android Crash Report ===")
                    appendLine("Time: $ts")
                    appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
                    appendLine("Thread: ${thread.name}")
                    appendLine("---------------------------------")
                    appendLine(Log.getStackTraceString(throwable))
                }
                File(appContext.filesDir, FILE_NAME).writeText(report, Charsets.UTF_8)
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun readLastCrash(context: Context): String? {
        return runCatching {
            val f = File(context.applicationContext.filesDir, FILE_NAME)
            if (f.exists() && f.length() > 0L) f.readText(Charsets.UTF_8) else null
        }.getOrNull()
    }

    fun clearLastCrash(context: Context) {
        runCatching {
            val f = File(context.applicationContext.filesDir, FILE_NAME)
            if (f.exists()) f.delete()
        }
    }
}
