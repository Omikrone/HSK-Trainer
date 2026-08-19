package fr.hanzicoach.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class UserSettings(
    /**
     * Niveau HSK travaillé. Il n'est pas choisi par l'utilisateur : le parcours commence au
     * HSK 1 et le niveau suivant s'ouvre quand tous les caractères du précédent sont validés
     * (voir `LevelProgression`).
     */
    val targetLevel: Int = 1,
    val sessionMinutes: Int = 15,
    /** Nouveaux caractères introduits par jour (§4 du plan). */
    val newPerDay: Int = 5,
    val retention: Double = .9,
    val reminderEnabled: Boolean = false,
    val reminderHour: Int = 19,
    val darkTheme: Boolean = false,
    val onboardingComplete: Boolean = false,
    /** Le triage initial a été parcouru au moins une fois ; il reste relançable. */
    val triageComplete: Boolean = false
)

interface SettingsRepository {
    val settings: Flow<UserSettings>
    suspend fun update(value: UserSettings)
}

private val Context.userDataStore by preferencesDataStore("user_settings")

class DataStoreSettingsRepository(private val context: Context) : SettingsRepository {
    private object Keys {
        val level = intPreferencesKey("target_level")
        val minutes = intPreferencesKey("session_minutes")
        val newPerDay = intPreferencesKey("new_per_day")
        val retention = doublePreferencesKey("retention")
        val reminder = booleanPreferencesKey("reminder")
        val hour = intPreferencesKey("reminder_hour")
        val dark = booleanPreferencesKey("dark_theme")
        val onboarding = booleanPreferencesKey("onboarding_complete")
        val triage = booleanPreferencesKey("triage_complete")
    }

    override val settings = context.userDataStore.data.map {
        UserSettings(
            targetLevel = it[Keys.level] ?: 1,
            sessionMinutes = it[Keys.minutes] ?: 15,
            newPerDay = it[Keys.newPerDay] ?: 5,
            retention = it[Keys.retention] ?: .9,
            reminderEnabled = it[Keys.reminder] ?: false,
            reminderHour = it[Keys.hour] ?: 19,
            darkTheme = it[Keys.dark] ?: false,
            onboardingComplete = it[Keys.onboarding] ?: false,
            triageComplete = it[Keys.triage] ?: false
        )
    }

    override suspend fun update(value: UserSettings) {
        context.userDataStore.edit {
            it[Keys.level] = value.targetLevel
            it[Keys.minutes] = value.sessionMinutes
            it[Keys.newPerDay] = value.newPerDay
            it[Keys.retention] = value.retention
            it[Keys.reminder] = value.reminderEnabled
            it[Keys.hour] = value.reminderHour
            it[Keys.dark] = value.darkTheme
            it[Keys.onboarding] = value.onboardingComplete
            it[Keys.triage] = value.triageComplete
        }
    }
}
