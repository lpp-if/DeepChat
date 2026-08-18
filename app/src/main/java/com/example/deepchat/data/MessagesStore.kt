package com.example.deepchat.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** DataStore 实例挂在顶层（单例，官方推荐写法） */
private val Context.chatDataStore by preferencesDataStore(name = "chat_history")

/**
 * 聊天记录仓库：把消息列表序列化成 JSON 存进 DataStore。
 * 读取是 Flow（数据变了自动通知），写入是挂起函数。
 * 教学对照：和 SettingsStore 存供应商档案是同一套思路，两种容器——
 * 小配置用 SharedPreferences，会变大的结构化数据用 DataStore。
 */
class MessagesStore(private val context: Context) {

    private val gson = Gson()

    /** 读历史：Flow 版本，理论上可观察热更新，这里只取首帧 */
    val messages: Flow<List<ChatMessage>> = context.chatDataStore.data.map { prefs ->
        val json = prefs[KEY] ?: return@map emptyList()
        runCatching { gson.fromJson<List<ChatMessage>>(json, messageType) }.getOrDefault(emptyList())
    }

    suspend fun save(list: List<ChatMessage>) {
        context.chatDataStore.edit { prefs ->
            prefs[KEY] = gson.toJson(list.takeLast(200))   // 防无限膨胀，只留最近 200 条
        }
    }

    suspend fun clear() {
        context.chatDataStore.edit { it.remove(KEY) }
    }

    private companion object {
        val KEY = stringPreferencesKey("messages_json")
        val messageType = object : TypeToken<List<ChatMessage>>() {}.type
    }
}
