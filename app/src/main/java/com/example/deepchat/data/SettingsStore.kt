package com.example.deepchat.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/**
 * 设置存储：把"供应商列表 + 当前选中谁"存进 SharedPreferences（App 的私有小抽屉）。
 * 存储格式是 JSON 文本，用 Gson 转——和解析 API 响应同一套手艺。
 */
class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("deepchat_settings", Context.MODE_PRIVATE)
    private val gson = Gson()

    /** 读出来；第一次启动（没存过）时写入预置清单，并把 DeepSeek 的 Key 用打包时的默认值预填 */
    fun load(defaultKey: String): MutableList<ProviderConfig> {
        val json = prefs.getString(KEY_PROVIDERS, null) ?: run {
            val init = Presets.all(defaultKey)
            save(init)
            return init.toMutableList()
        }
        val type = object : TypeToken<MutableList<ProviderConfig>>() {}.type
        return runCatching { gson.fromJson<MutableList<ProviderConfig>>(json, type) }
            .getOrDefault(Presets.all(defaultKey).toMutableList())
    }

    fun save(list: List<ProviderConfig>) {
        prefs.edit().putString(KEY_PROVIDERS, gson.toJson(list)).apply()
    }

    var selectedIndex: Int
        get() = prefs.getInt(KEY_SELECTED, 0)
        set(value) = prefs.edit().putInt(KEY_SELECTED, value).apply()

    private companion object {
        const val KEY_PROVIDERS = "providers_json"
        const val KEY_SELECTED = "selected_index"
    }
}
