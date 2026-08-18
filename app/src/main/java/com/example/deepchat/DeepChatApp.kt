package com.example.deepchat

import android.app.Application
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * App 全局入口：唯一职责是装"崩溃捕获器"。
 * 原理：接管系统默认的未捕获异常处理器——App 崩溃前，
 * 把完整堆栈写进私有目录的 last_crash.txt，然后把异常交回系统走正常崩溃流程。
 * 下次启动时 MainActivity 会读这个文件并弹"上次崩溃报告"。
 * 这就是最小版的"可观测性"：问题的事实自己留下，不用人肉去捞。
 */
class DeepChatApp : Application() {

    override fun onCreate() {
        super.onCreate()

        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                File(filesDir, "last_crash.txt").writeText(
                    buildString {
                        appendLine("时间: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())}")
                        appendLine("线程: ${thread.name}")
                        appendLine(Log.getStackTraceString(throwable))
                    }
                )
            }
            // 交回默认处理器，让系统照常崩溃——我们只负责留证据，不吞异常
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }

    companion object {
        /** 读走上次崩溃报告（读完即删，弹窗只弹一次） */
        fun takeLastCrash(context: android.content.Context): String? {
            val f = File(context.filesDir, "last_crash.txt")
            if (!f.exists()) return null
            val text = runCatching { f.readText() }.getOrNull()
            f.delete()
            return text?.takeIf { it.isNotBlank() }
        }
    }
}
