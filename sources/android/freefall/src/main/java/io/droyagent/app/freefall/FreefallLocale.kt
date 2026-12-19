package io.droyagent.app.freefall

import android.content.Context
import android.content.res.Resources

object FreefallLocale {
    private var applicationContext: Context? = null
    private var languageOverride: String? = null

    fun initialize(context: Context, language: String? = null) {
        applicationContext = context.applicationContext
        if (language == "zh" || language == "en") languageOverride = language
    }

    fun active(): String {
        languageOverride?.let { return it }
        val saved = applicationContext
            ?.getSharedPreferences("product", Context.MODE_PRIVATE)
            ?.getString("languagePreference", null)
        if (saved == "zh" || saved == "en") return saved
        val locales = try {
            Resources.getSystem().configuration.locales
        } catch (_: RuntimeException) {
            null
        }
        return if (locales != null && locales.size() > 0 && locales.get(0).language == "zh") "zh" else "en"
    }

    fun text(chinese: String, english: String): String = if (active() == "zh") chinese else english

    fun instantCommand(command: String): String = when (command) {
        "scroll down" -> text("向下滚动", command)
        "next tab" -> text("下一个标签页", command)
        "previous tab" -> text("上一个标签页", command)
        "zoom in" -> text("放大", command)
        "zoom out" -> text("缩小", command)
        "open Chrome" -> text("打开 Chrome", command)
        "search for Jev" -> text("搜索 Jev", command)
        "send email" -> text("发送邮件", command)
        "again" -> text("再滚动一次", command)
        "a little more" -> text("再多滚动一点", command)
        else -> command
    }
}
