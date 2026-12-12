package com.example.data.local

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.cloud.PasswordHasher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.localAdminDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "wishare_local_admin"
)

data class LocalAdminCredentials(
    val username: String,
    val saltBase64: String,
    val hashBase64: String,
    val iterations: Int,
    val createdAt: Long
)

data class LocalAdminLogEntry(
    val id: String,
    val eventType: String,
    val severity: String,
    val details: String,
    val actor: String,
    val deviceModel: String,
    val timestamp: Long
)

class LocalAdminRepository(context: Context) {

    private val appContext = context.applicationContext

    private object Keys {
        val ADMIN_CONFIG_JSON = stringPreferencesKey("admin_config_json")
        val ADMIN_LOGS_JSON = stringPreferencesKey("admin_logs_json")
        val OWNER_ENABLED_USER_ID = stringPreferencesKey("owner_enabled_user_id")
    }

    val logsFlow: Flow<List<LocalAdminLogEntry>> = appContext.localAdminDataStore.data
        .map { prefs -> parseLogs(prefs[Keys.ADMIN_LOGS_JSON]) }

    val ownerEnabledUserIdFlow: Flow<String?> = appContext.localAdminDataStore.data
        .map { prefs -> prefs[Keys.OWNER_ENABLED_USER_ID]?.takeIf { it.isNotBlank() } }

    suspend fun setOwnerEnabledUserId(userId: String?) {
        appContext.localAdminDataStore.edit { prefs ->
            if (userId.isNullOrBlank()) {
                prefs.remove(Keys.OWNER_ENABLED_USER_ID)
            } else {
                prefs[Keys.OWNER_ENABLED_USER_ID] = userId
            }
        }
    }

    suspend fun getAdminCredentials(): LocalAdminCredentials? {
        val raw = appContext.localAdminDataStore.data.first()[Keys.ADMIN_CONFIG_JSON] ?: return null
        return try {
            val obj = JSONObject(raw)
            val username = obj.optString("username")
            val salt = obj.optString("saltBase64")
            val hash = obj.optString("hashBase64")
            val iterations = obj.optInt("iterations", PasswordHasher.DEFAULT_ITERATIONS)
            val createdAt = obj.optLong("createdAt", 0L)
            if (username.isNotBlank() && salt.isNotBlank() && hash.isNotBlank()) {
                LocalAdminCredentials(username, salt, hash, iterations, createdAt)
            } else null
        } catch (_: Exception) {
            null
        }
    }

    suspend fun saveAdminCredentials(
        username: String,
        hashed: PasswordHasher.HashedSecret
    ): LocalAdminCredentials {
        val now = System.currentTimeMillis()
        val creds = LocalAdminCredentials(
            username = username.trim(),
            saltBase64 = hashed.saltBase64,
            hashBase64 = hashed.hashBase64,
            iterations = hashed.iterations,
            createdAt = now
        )
        val json = JSONObject().apply {
            put("username", creds.username)
            put("saltBase64", creds.saltBase64)
            put("hashBase64", creds.hashBase64)
            put("iterations", creds.iterations)
            put("createdAt", creds.createdAt)
        }.toString()

        appContext.localAdminDataStore.edit { prefs ->
            prefs[Keys.ADMIN_CONFIG_JSON] = json
        }
        appendLog(
            eventType = "ADMIN_PASSCODE_CONFIGURED",
            severity = "LOW",
            details = "Configured local owner admin credentials for ${creds.username}",
            actor = creds.username
        )
        return creds
    }

    suspend fun appendLog(
        eventType: String,
        severity: String,
        details: String,
        actor: String
    ) {
        val entry = LocalAdminLogEntry(
            id = UUID.randomUUID().toString().take(12),
            eventType = eventType,
            severity = severity,
            details = details.trim().take(240),
            actor = actor.trim().take(60),
            deviceModel = (Build.MODEL ?: "Android").take(60),
            timestamp = System.currentTimeMillis()
        )
        appContext.localAdminDataStore.edit { prefs ->
            val current = parseLogs(prefs[Keys.ADMIN_LOGS_JSON]).toMutableList()
            current.add(0, entry)
            val capped = current.take(100)
            prefs[Keys.ADMIN_LOGS_JSON] = serializeLogs(capped)
        }
    }

    private fun parseLogs(raw: String?): List<LocalAdminLogEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        LocalAdminLogEntry(
                            id = obj.optString("id", UUID.randomUUID().toString().take(12)),
                            eventType = obj.optString("eventType", "EVENT"),
                            severity = obj.optString("severity", "LOW"),
                            details = obj.optString("details", ""),
                            actor = obj.optString("actor", "owner"),
                            deviceModel = obj.optString("deviceModel", "Android"),
                            timestamp = obj.optLong("timestamp", 0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun serializeLogs(logs: List<LocalAdminLogEntry>): String {
        val array = JSONArray()
        for (log in logs) {
            array.put(
                JSONObject().apply {
                    put("id", log.id)
                    put("eventType", log.eventType)
                    put("severity", log.severity)
                    put("details", log.details)
                    put("actor", log.actor)
                    put("deviceModel", log.deviceModel)
                    put("timestamp", log.timestamp)
                }
            )
        }
        return array.toString()
    }
}
