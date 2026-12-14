package app.qujing.data

import android.content.Context

/** 存在手机本机的设置。API 密钥只放在这里，不写进代码，也不会被提交到 GitHub。 */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("qujing", Context.MODE_PRIVATE)

    var apiKey: String
        get() = prefs.getString(KEY_API, "") ?: ""
        set(value) = prefs.edit().putString(KEY_API, value.trim()).apply()

    var model: String
        get() = (prefs.getString(KEY_MODEL, DEFAULT_MODEL) ?: DEFAULT_MODEL).ifBlank { DEFAULT_MODEL }
        set(value) = prefs.edit().putString(KEY_MODEL, value.trim()).apply()

    var lastUpdateCheck: Long
        get() = prefs.getLong(KEY_UPDATE, 0L)
        set(value) = prefs.edit().putLong(KEY_UPDATE, value).apply()

    companion object {
        const val DEFAULT_MODEL = "claude-sonnet-5-5"
        private const val KEY_API = "api_key"
        private const val KEY_MODEL = "model"
        private const val KEY_UPDATE = "last_update_check"
    }
}
