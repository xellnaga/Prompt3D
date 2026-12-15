package com.prompt3d.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class ChatMessage(
    val id: Long,
    val role: String, // "user" | "assistant"
    val text: String,
    val modelPath: String? = null,
    val thumbnailPath: String? = null,
    val ts: Long = System.currentTimeMillis()
)

@Serializable
data class Session(
    val messages: List<ChatMessage> = emptyList(),
    val currentModelPath: String? = null,
    val version: Int = 0,
    val bridgeSessionId: String = java.util.UUID.randomUUID().toString()
)

class SessionRepository(context: Context) {
    private val file = File(context.filesDir, "session.json")
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): Session = try {
        if (file.exists()) json.decodeFromString(Session.serializer(), file.readText()) else Session()
    } catch (e: Exception) {
        Session()
    }

    fun save(s: Session) {
        try {
            file.writeText(json.encodeToString(Session.serializer(), s))
        } catch (_: Exception) {
        }
    }
}