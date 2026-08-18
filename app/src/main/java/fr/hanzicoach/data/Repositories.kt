package fr.hanzicoach.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

data class UserSettings(val targetLevel: Int = 1, val sessionMinutes: Int = 15, val retention: Double = .9, val reminderEnabled: Boolean = false, val reminderHour: Int = 19, val darkTheme: Boolean = false, val onboardingComplete: Boolean = false)
interface SettingsRepository { val settings: Flow<UserSettings>; suspend fun update(value: UserSettings) }
private val Context.userDataStore by preferencesDataStore("user_settings")

@Singleton class DataStoreSettingsRepository @Inject constructor(@ApplicationContext private val context: Context) : SettingsRepository {
    private object Keys { val level = intPreferencesKey("target_level"); val minutes = intPreferencesKey("session_minutes"); val retention = doublePreferencesKey("retention"); val reminder = booleanPreferencesKey("reminder"); val hour = intPreferencesKey("reminder_hour"); val dark = booleanPreferencesKey("dark_theme"); val onboarding = booleanPreferencesKey("onboarding_complete") }
    override val settings = context.userDataStore.data.map { UserSettings(it[Keys.level] ?: 1, it[Keys.minutes] ?: 15, it[Keys.retention] ?: .9, it[Keys.reminder] ?: false, it[Keys.hour] ?: 19, it[Keys.dark] ?: false, it[Keys.onboarding] ?: false) }
    override suspend fun update(value: UserSettings) { context.userDataStore.edit { it[Keys.level] = value.targetLevel; it[Keys.minutes] = value.sessionMinutes; it[Keys.retention] = value.retention; it[Keys.reminder] = value.reminderEnabled; it[Keys.hour] = value.reminderHour; it[Keys.dark] = value.darkTheme; it[Keys.onboarding] = value.onboardingComplete } }
}
