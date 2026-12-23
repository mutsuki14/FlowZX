package com.flowzx.android.i18n

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** 界面语言；tag 为空表示跟随系统。名称用各语言自己的写法，不翻译。 */
enum class AppLanguage(val tag: String, val nativeName: String) {
    SYSTEM("", ""),
    ZH_HANS("zh-Hans", "简体中文"),
    ZH_HANT("zh-Hant", "繁體中文"),
    EN("en", "English"),
    RU("ru", "Русский"),
    FA("fa", "فارسی")
}

/**
 * 应用内文案。界面、后台服务与校验器共用 [str]；资源存放在 Compose 状态里，切换语言后界面自动重组。
 * 语言单独存放在 SharedPreferences：首帧就要用到，等不及异步的 DataStore。
 */
object I18n {
    private const val PREFS = "flowzx_ui"
    private const val KEY = "language"

    var resources: Resources? by mutableStateOf(null)
        private set
    var language: AppLanguage by mutableStateOf(AppLanguage.SYSTEM)
        private set

    fun init(context: Context) {
        val tag = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "")
        language = AppLanguage.entries.find { it.tag == tag } ?: AppLanguage.SYSTEM
        refresh(context)
    }

    fun select(context: Context, value: AppLanguage) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, value.tag).apply()
        language = value
        refresh(context)
    }

    /** 系统语言变化时也要调用。 */
    fun refresh(context: Context) {
        val app = context.applicationContext ?: context
        val config = Configuration(app.resources.configuration)
        if (language != AppLanguage.SYSTEM) config.setLocale(Locale.forLanguageTag(language.tag))
        resources = app.createConfigurationContext(config).resources
    }
}

/** 单元测试没有 Android 资源，返回空串。 */
fun str(@StringRes id: Int, vararg args: Any?): String {
    val res = I18n.resources ?: return ""
    return if (args.isEmpty()) res.getString(id) else res.getString(id, *args)
}
