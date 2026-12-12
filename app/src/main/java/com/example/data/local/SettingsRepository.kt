package com.example.data.local

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.wiShareDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "wishare_settings"
)

data class WiShareSettings(
    val isDarkTheme: Boolean = true,
    val customDeviceName: String = defaultDeviceLabel(),
    val languageCode: String = "en",
    val notificationsEnabled: Boolean = true,
    val liveTextUpdatesEnabled: Boolean = false,
    val autoReconnectEnabled: Boolean = true,
    val autoSaveReceived: Boolean = true,
    val advancedEditorMode: Boolean = false,
    val monospaceEditor: Boolean = false,
    val biometricLockEnabled: Boolean = false,
    val deviceId: String = ""
)

private fun defaultDeviceLabel(): String {
    val model = Build.MODEL?.trim().orEmpty().ifBlank { "Android" }
    val suffix = (100..999).random()
    return "${model.take(16)}-$suffix"
}

class SettingsRepository(private val context: Context) {

    private object Keys {
        val IS_DARK_THEME = booleanPreferencesKey("is_dark_theme")
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val LANGUAGE_CODE = stringPreferencesKey("language_code")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val LIVE_TEXT_UPDATES = booleanPreferencesKey("live_text_updates")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        val AUTO_SAVE_RECEIVED = booleanPreferencesKey("auto_save_received")
        val ADVANCED_EDITOR = booleanPreferencesKey("advanced_editor")
        val MONOSPACE_EDITOR = booleanPreferencesKey("monospace_editor")
        val BIOMETRIC_LOCK_ENABLED = booleanPreferencesKey("biometric_lock_enabled")
        val DEVICE_ID = stringPreferencesKey("device_id")
    }

    private val defaultName: String by lazy { defaultDeviceLabel() }

    val settingsFlow: Flow<WiShareSettings> = context.applicationContext.wiShareDataStore.data
        .map { prefs ->
            WiShareSettings(
                isDarkTheme = prefs[Keys.IS_DARK_THEME] ?: true,
                customDeviceName = prefs[Keys.DEVICE_NAME]?.takeIf { it.isNotBlank() } ?: defaultName,
                languageCode = prefs[Keys.LANGUAGE_CODE] ?: "en",
                notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
                liveTextUpdatesEnabled = prefs[Keys.LIVE_TEXT_UPDATES] ?: false,
                autoReconnectEnabled = prefs[Keys.AUTO_RECONNECT] ?: true,
                autoSaveReceived = prefs[Keys.AUTO_SAVE_RECEIVED] ?: true,
                advancedEditorMode = prefs[Keys.ADVANCED_EDITOR] ?: false,
                monospaceEditor = prefs[Keys.MONOSPACE_EDITOR] ?: false,
                biometricLockEnabled = prefs[Keys.BIOMETRIC_LOCK_ENABLED] ?: false,
                deviceId = prefs[Keys.DEVICE_ID].orEmpty()
            )
        }

    suspend fun ensureDeviceIdentity(): String {
        val current = context.applicationContext.wiShareDataStore.data.first()
        val existingId = current[Keys.DEVICE_ID]
        if (!existingId.isNullOrBlank()) return existingId
        val newId = UUID.randomUUID().toString().replace("-", "").take(16)
        context.applicationContext.wiShareDataStore.edit { prefs ->
            prefs[Keys.DEVICE_ID] = newId
            if (prefs[Keys.DEVICE_NAME].isNullOrBlank()) {
                prefs[Keys.DEVICE_NAME] = defaultName
            }
        }
        return newId
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.applicationContext.wiShareDataStore.edit { it[Keys.IS_DARK_THEME] = enabled }
    }

    suspend fun setDeviceName(name: String) {
        val trimmed = name.trim().take(48)
        if (trimmed.isNotEmpty()) {
            context.applicationContext.wiShareDataStore.edit { it[Keys.DEVICE_NAME] = trimmed }
        }
    }

    suspend fun setLanguageCode(code: String) {
        val normalized = if (code == "ur") "ur" else "en"
        context.applicationContext.wiShareDataStore.edit { it[Keys.LANGUAGE_CODE] = normalized }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.applicationContext.wiShareDataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun setLiveTextUpdates(enabled: Boolean) {
        context.applicationContext.wiShareDataStore.edit { it[Keys.LIVE_TEXT_UPDATES] = enabled }
    }

    suspend fun setAutoReconnect(enabled: Boolean) {
        context.applicationContext.wiShareDataStore.edit { it[Keys.AUTO_RECONNECT] = enabled }
    }

    suspend fun setAutoSaveReceived(enabled: Boolean) {
        context.applicationContext.wiShareDataStore.edit { it[Keys.AUTO_SAVE_RECEIVED] = enabled }
    }

    suspend fun setAdvancedEditorMode(enabled: Boolean) {
        context.applicationContext.wiShareDataStore.edit { it[Keys.ADVANCED_EDITOR] = enabled }
    }

    suspend fun setMonospaceEditor(enabled: Boolean) {
        context.applicationContext.wiShareDataStore.edit { it[Keys.MONOSPACE_EDITOR] = enabled }
    }

    suspend fun setBiometricLockEnabled(enabled: Boolean) {
        context.applicationContext.wiShareDataStore.edit { it[Keys.BIOMETRIC_LOCK_ENABLED] = enabled }
    }
}
