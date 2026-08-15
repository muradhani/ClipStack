package com.example.clipstack.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "clipstack_settings")

/**
 * Persists user settings (theme, toggles, export preferences).
 */
class SettingsRepository(private val context: Context) {

    private val DARK_THEME_KEY = booleanPreferencesKey("dark_theme")
    private val HW_ACCEL_KEY = booleanPreferencesKey("hw_acceleration")
    private val NOTIFICATIONS_KEY = booleanPreferencesKey("notifications")
    private val EXPORT_LOCATION_KEY = stringPreferencesKey("export_location")
    private val DEFAULT_FORMAT_KEY = stringPreferencesKey("default_format")
    private val IS_PRO_USER_KEY = booleanPreferencesKey("is_pro_user")

    // Pro User Status
    val isProUser: Flow<Boolean> = context.settingsStore.data.map { prefs ->
        BuildConfig.DEBUG || (prefs[IS_PRO_USER_KEY] ?: false)
    }

    suspend fun setProUser(isPro: Boolean) {
        context.settingsStore.edit { it[IS_PRO_USER_KEY] = isPro }
    }

    // Theme
    val isDarkTheme: Flow<Boolean?> = context.settingsStore.data.map { prefs ->
        prefs[DARK_THEME_KEY]
    }

    suspend fun setDarkTheme(dark: Boolean) {
        context.settingsStore.edit { it[DARK_THEME_KEY] = dark }
    }

    // Hardware Acceleration
    val isHardwareAcceleration: Flow<Boolean> = context.settingsStore.data.map { prefs ->
        prefs[HW_ACCEL_KEY] ?: true
    }

    suspend fun setHardwareAcceleration(enabled: Boolean) {
        context.settingsStore.edit { it[HW_ACCEL_KEY] = enabled }
    }

    // Notifications
    val isNotificationsEnabled: Flow<Boolean> = context.settingsStore.data.map { prefs ->
        prefs[NOTIFICATIONS_KEY] ?: true
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.settingsStore.edit { it[NOTIFICATIONS_KEY] = enabled }
    }

    // Export location
    val exportLocation: Flow<String> = context.settingsStore.data.map { prefs ->
        prefs[EXPORT_LOCATION_KEY] ?: "Movies/ClipStack"
    }

    suspend fun setExportLocation(path: String) {
        context.settingsStore.edit { it[EXPORT_LOCATION_KEY] = path }
    }

    // Default format
    val defaultFormat: Flow<String> = context.settingsStore.data.map { prefs ->
        prefs[DEFAULT_FORMAT_KEY] ?: "MP4 (H.264 / AAC)"
    }

    suspend fun setDefaultFormat(format: String) {
        context.settingsStore.edit { it[DEFAULT_FORMAT_KEY] = format }
    }
}
