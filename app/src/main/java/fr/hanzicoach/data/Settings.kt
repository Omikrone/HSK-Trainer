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
    val newCharsPerDay: Int = 5,
    /**
     * Nouveaux mots introduits par jour, compté séparément des caractères.
     *
     * Un quota unique ne marcherait pas : les mots ne se débloquent qu'une fois tous leurs
     * caractères validés, si bien qu'ils arrivent par vagues. Une vague viderait le quota commun
     * et l'introduction de caractères neufs s'interromprait pour plusieurs jours.
     */
    val newWordsPerDay: Int = 5,
    /**
     * Nouvelles phrases à trou par jour.
     *
     * Compté à part comme les deux autres, et pour une raison de plus : ces cartes se répondent
     * au clavier chinois, que tout le monde n'a pas installé. Le réglage à zéro doit rester une
     * option praticable, sans quoi la séance devient injouable.
     */
    val newSentencesPerDay: Int = 3,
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
        // La clé garde son ancien nom : la renommer remettrait à cinq le rythme déjà choisi.
        val newCharsPerDay = intPreferencesKey("new_per_day")
        val newWordsPerDay = intPreferencesKey("new_words_per_day")
        val newSentencesPerDay = intPreferencesKey("new_sentences_per_day")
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
            newCharsPerDay = it[Keys.newCharsPerDay] ?: 5,
            newWordsPerDay = it[Keys.newWordsPerDay] ?: 5,
            newSentencesPerDay = it[Keys.newSentencesPerDay] ?: 3,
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
            it[Keys.newCharsPerDay] = value.newCharsPerDay
            it[Keys.newWordsPerDay] = value.newWordsPerDay
            it[Keys.newSentencesPerDay] = value.newSentencesPerDay
            it[Keys.retention] = value.retention
            it[Keys.reminder] = value.reminderEnabled
            it[Keys.hour] = value.reminderHour
            it[Keys.dark] = value.darkTheme
            it[Keys.onboarding] = value.onboardingComplete
            it[Keys.triage] = value.triageComplete
        }
    }
}
