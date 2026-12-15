package com.prompt3d.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

private val Context.dataStore by preferencesDataStore(name = "settings")

data class ApiSettings(
    val bridgeUrl: String = "http://127.0.0.1:8787",
    val apiKey: String = "",
    val model: String = "amazon-ergo-1.0-value"
) {
    val isConfigured: Boolean
        get() = bridgeUrl.isNotBlank() && apiKey.isNotBlank()
}

class SettingsStore(private val context: Context) {
    private val bridgeKey = stringPreferencesKey("bridge_url")
    private val apiKey = stringPreferencesKey("api_key")
    private val modelKey = stringPreferencesKey("model")

    suspend fun get(): ApiSettings {
        val p = context.dataStore.data.first()
        return ApiSettings(
            bridgeUrl = p[bridgeKey] ?: "http://127.0.0.1:8787",
            apiKey = p[apiKey] ?: "",
            model = p[modelKey] ?: "amazon-ergo-1.0-value"
        )
    }

    suspend fun save(s: ApiSettings) {
        context.dataStore.edit {
            it[bridgeKey] = s.bridgeUrl.trim().ifBlank { "http://127.0.0.1:8787" }
            it[apiKey] = s.apiKey.trim()
            it[modelKey] = s.model.trim().ifBlank { "amazon-ergo-1.0-value" }
        }
    }
}