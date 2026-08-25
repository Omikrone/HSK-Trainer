package fr.hanzicoach.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class UserSettings(
    /**
     * Niveau HSK travaillé. Il n'est pas choisi par l'utilisateur : le parcours commence au
     * HSK 1 et le niveau suivant s'ouvre quand le précédent est acquis en entier — ses caractères
     * comme son vocabulaire (voir `LevelProgression`).
     */
    val targetLevel: Int = 1,
    val sessionMinutes: Int = 15,
    /** Nouveaux caractères introduits par jour (§4 du plan). */
    val newCharsPerDay: Int = 5,
    /**
     * Nouvelles phrases à trou par jour.
     *
     * Compté à part des caractères, et pour une raison de plus que le vocabulaire : ces cartes se
     * répondent au clavier chinois, que tout le monde n'a pas installé. Le réglage à zéro doit
     * rester une option praticable, sans quoi la séance devient injouable.
     *
     * Il n'y a en revanche pas de quota de mots ici : celui-là se déduit du rythme des caractères
     * et de la composition du niveau, pour que les deux moitiés d'un niveau HSK s'achèvent
     * ensemble (voir `LearningRepository.wordsPerDay`).
     */
    val newSentencesPerDay: Int = 6,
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
        // La clé est renommée là où celle des caractères garde son ancien nom, et pour la raison
        // inverse : on veut justement que le rythme de phrases déjà enregistré — trois par jour,
        // trop peu pour ce que les phrases enseignent — cède la place au nouveau défaut. Une fois
        // le curseur touché, c'est de nouveau le choix de l'utilisateur qui prime.
        val newSentencesPerDay = intPreferencesKey("new_sentences_per_day_v2")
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
            newSentencesPerDay = it[Keys.newSentencesPerDay] ?: 6,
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
