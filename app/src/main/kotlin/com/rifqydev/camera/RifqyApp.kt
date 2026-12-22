package com.rifqydev.camera

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.system.exitProcess

class RifqyApp : Application() {

    override fun onCreate() {
        super.onCreate()
        installGlobalCrashHandler()
    }

    private fun installGlobalCrashHandler() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val sw = StringWriter()
                val pw = PrintWriter(sw)
                throwable.printStackTrace(pw)
                val stackTrace = sw.toString()

                val report = buildString {
                    append("Thread: ").append(thread.name).append("\n")
                    append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n")
                    append("Android: ").append(Build.VERSION.RELEASE)
                        .append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n")
                    append("----------------------------------------\n")
                    append(stackTrace)
                }.take(6000)

                getSharedPreferences(CRASH_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_LAST_CRASH, report)
                    .commit()

                val intent = Intent(applicationContext, CrashActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    putExtra(EXTRA_CRASH_REPORT, report)
                }
                startActivity(intent)

                Process.killProcess(Process.myPid())
                exitProcess(10)
            } catch (_: Throwable) {
                defaultHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    companion object {
        const val CRASH_PREFS = "RifqyCrashLog"
        const val KEY_LAST_CRASH = "last_crash"
        const val EXTRA_CRASH_REPORT = "extra_crash_report"
    }
}
