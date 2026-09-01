package com.example.deepchat.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.first

/** DataStore 实例挂在顶层（单例，官方推荐写法）。和聊天记录（chat_history）分开两个库 */
private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/**
 * 设置存储：把"供应商列表 + 当前选中谁"存进 DataStore（挂起读写，天然串行）。
 *
 * 为什么从 SharedPreferences 迁过来（反模式表第 21 条）：
 * prefs.edit().apply() 是"塞进内存队列就返回"，高频写有竞态，且序列化可能落在主线程造成卡顿；
 * DataStore 的 edit{} 是挂起函数，事务化写入，官方给结构化数据的标准答案。
 *
 * 兼容：旧版存在 SharedPreferences("deepchat_settings") 里，首次启动检测到就自动搬进
 * DataStore，用户无感。
 */
class SettingsStore(private val context: Context) {

    private val gson = Gson()

    /** 旧版容器，仅用于一次性迁移读取 */
    private val legacyPrefs =
        context.getSharedPreferences("deepchat_settings", Context.MODE_PRIVATE)

    /** 读供应商档案；首次启动初始化预置清单 + 从旧 SharedPreferences 导入（如有） */
    suspend fun load(defaultKey: String): MutableList<ProviderConfig> {
        var json = context.settingsDataStore.data.first()[KEY_PROVIDERS]

        // 一次性迁移：DataStore 还没写过、旧容器里有货 → 整体搬过来
        if (json == null) {
            val legacyJson = legacyPrefs.getString(LEGACY_PROVIDERS, null)
            if (legacyJson != null) {
                json = legacyJson
                context.settingsDataStore.edit { prefs ->
                    prefs[KEY_PROVIDERS] = legacyJson
                    prefs[KEY_SELECTED] = legacyPrefs.getInt(LEGACY_SELECTED, 0)
                }
            }
        }

        if (json == null) {
            val init = Presets.all(defaultKey)
            save(init)
            return init.toMutableList()
        }

        val type = object : TypeToken<MutableList<ProviderConfig>>() {}.type
        val stored = runCatching { gson.fromJson<MutableList<ProviderConfig>>(json, type) }
            .getOrDefault(mutableListOf())
        if (stored.isEmpty()) return Presets.all(defaultKey).toMutableList()

        // 迁移：Gson 反序列化不走 Kotlin 默认值，老存档里没有 contextWindow 字段会被补成 0。
        // 按 id 从预设把窗口大小补回来（只在内存里修，下次设置变更时自然落盘）
        val presets = Presets.all(defaultKey)
        stored.replaceAll { p ->
            if (p.contextWindow <= 0) {
                p.copy(contextWindow = presets.firstOrNull { it.id == p.id }?.contextWindow ?: 128_000)
            } else p
        }

        // 迁移：老版本存档里没有后来新增的预设（如"本地模型"），补到末尾。
        // 只追加、不动老条目和顺序，selectedIndex 存的是下标，乱动会指错人。
        val missing = Presets.all(defaultKey).filter { p -> stored.none { it.id == p.id } }
        if (missing.isNotEmpty()) {
            stored.addAll(missing)
            save(stored)
        }
        return stored
    }

    suspend fun save(list: List<ProviderConfig>) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_PROVIDERS] = gson.toJson(list)
        }
    }

    /** DataStore 没写过时兜底读旧容器，迁移后自然切换 */
    suspend fun selectedIndex(): Int =
        context.settingsDataStore.data.first()[KEY_SELECTED]
            ?: legacyPrefs.getInt(LEGACY_SELECTED, 0)

    suspend fun setSelected(index: Int) {
        context.settingsDataStore.edit { it[KEY_SELECTED] = index }
    }

    private companion object {
        val KEY_PROVIDERS = stringPreferencesKey("providers_json")
        val KEY_SELECTED = intPreferencesKey("selected_index")
        const val LEGACY_PROVIDERS = "providers_json"     // 旧 SharedPreferences 的键名
        const val LEGACY_SELECTED = "selected_index"
    }
}
