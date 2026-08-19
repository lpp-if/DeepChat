package com.example.deepchat.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.first

/** DataStore 实例挂在顶层（单例，官方推荐写法）。沿用旧库名，数据不搬家 */
private val Context.chatDataStore by preferencesDataStore(name = "chat_history")

/**
 * 多会话仓库：把"会话列表"整体序列化成 JSON 存进 DataStore。
 * 兼容旧版：以前只存一份消息列表（messages_json），首次启动检测到旧格式
 * 就自动包成一个"历史会话"——老用户的聊天记录不会因为升级而消失。
 */
class SessionsStore(private val context: Context) {

    private val gson = Gson()

    /** 启动读档：优先多会话新格式；没有则迁移旧的单会话记录 */
    suspend fun loadOrMigrate(): List<ChatSession> {
        val prefs = context.chatDataStore.data.first()

        prefs[KEY_SESSIONS]?.let { json ->
            return runCatching {
                gson.fromJson<MutableList<ChatSession>>(json, sessionListType)
            }.getOrDefault(mutableListOf())
        }

        // ---- 旧格式迁移：单条消息列表 → 一个会话 ----
        val legacyJson = prefs[KEY_MESSAGES] ?: return emptyList()
        val legacy = runCatching {
            gson.fromJson<MutableList<ChatMessage>>(legacyJson, messageListType)
        }.getOrDefault(mutableListOf())
        if (legacy.isEmpty()) return emptyList()

        val title = legacy.firstOrNull { it.role == Role.USER }
            ?.text?.replace('\n', ' ')?.take(20) ?: "历史会话"
        val migrated = listOf(
            ChatSession(id = 1L, title = title, messages = legacy, updatedAt = 0L)
        )
        save(migrated)
        return migrated
    }

    suspend fun save(list: List<ChatSession>) {
        context.chatDataStore.edit { prefs ->
            prefs[KEY_SESSIONS] = gson.toJson(list)
        }
    }

    private companion object {
        val KEY_SESSIONS = stringPreferencesKey("sessions_json")
        val KEY_MESSAGES = stringPreferencesKey("messages_json")   // 旧版单会话键，仅迁移用
        val sessionListType = object : TypeToken<MutableList<ChatSession>>() {}.type
        val messageListType = object : TypeToken<MutableList<ChatMessage>>() {}.type
    }
}
