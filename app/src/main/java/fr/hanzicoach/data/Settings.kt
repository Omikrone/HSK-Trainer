package fr.hanzicoach.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import fr.hanzicoach.domain.Intensity
import fr.hanzicoach.domain.SessionSplit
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
    /**
     * En combien de fois la séance du jour se fait.
     *
     * Un pour « d'une traite », qui reste le cas ordinaire. Au-delà, la séance se coupe en blocs
     * qui se répartissent le budget du jour sans l'augmenter (voir `SessionSplit`) : c'est le
     * même travail, posé en plusieurs rendez-vous. Le réglage n'a de sens que pour les séances
     * longues, et sa valeur est bornée à la lecture par [sessionBlocks] plutôt qu'à l'écriture —
     * une séance raccourcie puis rallongée retrouve ainsi le découpage qu'on lui avait choisi.
     */
    val dailyBlocks: Int = 1,
    /**
     * Nouveaux caractères introduits par jour.
     *
     * Ce n'est plus un réglage mais un **état** : il se recalcule une fois par jour à partir du
     * retard réel et de la réussite réelle (voir `PaceController`). L'utilisateur ne le fixe plus,
     * il choisit une [intensity], qui déplace les seuils sans nommer de nombre — on ne peut pas
     * savoir ce que « cinq caractères par jour » représente avant d'avoir travaillé plusieurs
     * semaines, alors que l'application, elle, le mesure depuis la première carte.
     *
     * Le rythme du vocabulaire s'en déduit toujours (voir `LearningRepository.wordsPerDay`), pour
     * que les deux moitiés d'un niveau s'achèvent ensemble.
     */
    val charPace: Int = 5,
    /**
     * Nouvelles phrases à trou par jour, quand elles sont activées.
     *
     * Compté à part des caractères, et pour une raison de plus que le vocabulaire : ces cartes se
     * répondent au clavier chinois, que tout le monde n'a pas installé. D'où [sentencesEnabled],
     * qui est le seul choix qui reste ici — un fait sur l'appareil, pas une préférence d'étude.
     * Au-dessus de cet interrupteur, le rythme se régule comme celui des caractères.
     */
    val sentencePace: Int = 6,
    /**
     * Les phrases à trou sont proposées.
     *
     * Faux vaut « je n'ai pas de clavier chinois », pas « je n'en veux pas aujourd'hui » : c'est
     * la seule chose que la mesure ne peut pas découvrir toute seule, une phrase impossible à
     * saisir se lisant exactement comme une phrase échouée.
     */
    val sentencesEnabled: Boolean = true,
    /** À quel point on accepte d'être bousculé : le seul réglage qui reste sur le rythme. */
    val intensity: Intensity = Intensity.NORMAL,
    /**
     * Jour du dernier calcul de rythme, en jours depuis l'époque.
     *
     * C'est l'ancre du « un cran par jour ». Sans elle, le rythme se recalculerait à chaque
     * ouverture de l'accueil : il changerait au milieu d'une séance, et une journée passée à
     * consulter l'application dix fois vaudrait dix ajustements.
     */
    val paceUpdatedEpochDay: Long = 0,
    val retention: Double = .9,
    val reminderEnabled: Boolean = false,
    val reminderHour: Int = 19,
    /** Clair, sombre, ou comme le téléphone — le défaut d'une installation neuve. */
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** La voix chinoise du téléphone lit les caractères ; coupée, aucun haut-parleur n'apparaît. */
    val soundEnabled: Boolean = true,
    val onboardingComplete: Boolean = false,
    /** Le triage initial a été parcouru au moins une fois ; il reste relançable. */
    val triageComplete: Boolean = false,
    /**
     * Niveau HSK que l'on s'est donné pour objectif, ou zéro tant qu'aucun n'a été choisi.
     *
     * À distinguer de [targetLevel], qui est le niveau travaillé **aujourd'hui** et que
     * l'application fait avancer toute seule. Celui-ci est une déclaration de l'utilisateur, et il
     * ne bouge que s'il la change. Il sert à deux choses : plafonner la progression, pour qu'un
     * niveau terminé n'ouvre pas le suivant avant que le HSK blanc ait été passé, et donner au
     * calcul de charge le terme qu'il lui manquait — « ce qui reste à faire » n'a pas de sens sans
     * un point d'arrivée.
     */
    val goalLevel: Int = 0,
    /**
     * Date visée pour l'examen, en jours depuis l'époque, ou zéro si aucune.
     *
     * C'est elle qui transforme l'objectif en quantité de travail par jour. Un objectif sans date
     * ne se calcule pas : « viser le HSK 4 » ne dit rien tant qu'on ne sait pas quand.
     */
    val goalEpochDay: Long = 0,
    /** Les nouveautés de vocabulaire et de phrases que la journée s'est données (voir [DayDiscovery]). */
    val dayDiscovery: DayDiscovery = DayDiscovery()
) {
    /** Le rythme de phrases réellement appliqué : nul tant que le clavier chinois manque. */
    val effectiveSentencePace: Int get() = if (sentencesEnabled) sentencePace else 0

    /** Le découpage réellement applicable : une séance courte se fait d'une traite. */
    val sessionBlocks: Int get() = SessionSplit.blocks(sessionMinutes, dailyBlocks)
}

/** Le thème choisi dans les réglages : « Auto » suit le téléphone. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/**
 * Les mots et les phrases que la journée introduira, arrêtés à sa première ouverture.
 *
 * Ce n'est pas un réglage mais un état du jour, comme le rythme — et pour une raison voisine. Ce
 * qui se débloque dépend de ce qui est acquis, et ce qui est acquis bouge **pendant** la journée :
 * un caractère raté la veille repasse le seuil dès qu'on le révise avec succès, et les mots qui
 * n'attendaient que lui s'ouvraient aussitôt. Recomposée à la reprise, la séance trouvait alors un
 * mot neuf à introduire, et comme la découverte ouvre la séance, il surgissait en tête, devant la
 * carte qu'on avait quittée. Aucune table ne garde l'acquisition de la veille pour le démêler ;
 * c'est donc la liste elle-même qui est retenue. Ce qui en a été joué en sort à mesure.
 *
 * [key] dit sur quoi la liste a été calculée — niveau, horizon d'écriture, rythmes. Changer
 * d'objectif ou activer les phrases dans la journée la périme, et elle se recalcule.
 *
 * La sauvegarde ne la porte pas : restaurée un autre jour, elle serait périmée de toute façon.
 */
data class DayDiscovery(
    val epochDay: Long = 0,
    val key: String = "",
    val words: List<String> = emptyList(),
    val sentences: List<String> = emptyList()
)

interface SettingsRepository {
    val settings: Flow<UserSettings>

    /** Remplace tous les réglages : à réserver à qui les fournit en entier, la restauration. */
    suspend fun update(value: UserSettings) = edit { value }

    /**
     * Modifie les réglages d'après leur valeur **au moment de l'écriture**.
     *
     * Lire, puis réécrire la copie entière, effaçait ce qu'une autre écriture avait posé entre
     * les deux : un réglage changé pendant que la journée se calculait était annulé sans un mot
     * quand elle enregistrait son rythme, et deux réglages changés coup sur coup pouvaient
     * repartir de la même copie. Ici la lecture et l'écriture ne font qu'une.
     */
    suspend fun edit(transform: (UserSettings) -> UserSettings)
}

private val Context.userDataStore by preferencesDataStore("user_settings")

class DataStoreSettingsRepository(private val context: Context) : SettingsRepository {
    private object Keys {
        val level = intPreferencesKey("target_level")
        val minutes = intPreferencesKey("session_minutes")
        val dailyBlocks = intPreferencesKey("daily_blocks")
        // La clé garde son ancien nom, et c'est ce qui donne la continuité : le nombre que
        // l'utilisateur s'était choisi devient la valeur de départ de la régulation, qui prend la
        // suite à partir de là. Repartir du défaut aurait ramené à cinq quelqu'un qui avait
        // délibérément réglé douze, et la remontée d'un cran par jour aurait pris une semaine.
        val charPace = intPreferencesKey("new_per_day")
        // Même chose pour les phrases, à ceci près que l'ancien zéro y voulait dire « pas de
        // clavier chinois » : il devient l'interrupteur, pas un rythme nul.
        val sentencePace = intPreferencesKey("new_sentences_per_day_v2")
        val sentencesEnabled = booleanPreferencesKey("sentences_enabled")
        val intensity = stringPreferencesKey("intensity")
        val paceUpdated = longPreferencesKey("pace_updated_epoch_day")
        val retention = doublePreferencesKey("retention")
        val reminder = booleanPreferencesKey("reminder")
        val hour = intPreferencesKey("reminder_hour")
        /** L'ancien interrupteur clair/sombre : seulement relu, tant que [theme] n'a pas été écrit. */
        val dark = booleanPreferencesKey("dark_theme")
        val theme = stringPreferencesKey("theme")
        val sound = booleanPreferencesKey("sound")
        val onboarding = booleanPreferencesKey("onboarding_complete")
        val triage = booleanPreferencesKey("triage_complete")
        val goalLevel = intPreferencesKey("goal_level")
        val goalEpochDay = longPreferencesKey("goal_epoch_day")
        val discoveryDay = longPreferencesKey("discovery_epoch_day")
        val discoveryKey = stringPreferencesKey("discovery_key")
        val discoveryWords = stringPreferencesKey("discovery_words")
        val discoverySentences = stringPreferencesKey("discovery_sentences")
    }

    /** Les identifiants ne portent jamais de virgule : elle suffit à les séparer. */
    private fun ids(joined: String?): List<String> = joined?.split(',')?.filter { it.isNotEmpty() }.orEmpty()

    override val settings = context.userDataStore.data.map(::read)

    private fun read(it: Preferences): UserSettings {
        val storedSentencePace = it[Keys.sentencePace] ?: 6
        return UserSettings(
            targetLevel = it[Keys.level] ?: 1,
            sessionMinutes = it[Keys.minutes] ?: 15,
            dailyBlocks = it[Keys.dailyBlocks] ?: 1,
            charPace = it[Keys.charPace] ?: 5,
            // Le rythme stocké est relevé à un : un zéro hérité de l'ancien curseur ne doit pas
            // devenir un rythme nul le jour où l'on active les phrases, sans quoi l'interrupteur
            // n'aurait aucun effet visible et il n'y aurait rien pour le corriger.
            sentencePace = storedSentencePace.coerceAtLeast(1),
            // L'ancien zéro fait foi tant que l'interrupteur n'a jamais été touché.
            sentencesEnabled = it[Keys.sentencesEnabled] ?: (storedSentencePace > 0),
            intensity = it[Keys.intensity]?.let(::intensityOf) ?: Intensity.NORMAL,
            paceUpdatedEpochDay = it[Keys.paceUpdated] ?: 0,
            retention = it[Keys.retention] ?: .9,
            reminderEnabled = it[Keys.reminder] ?: false,
            reminderHour = it[Keys.hour] ?: 19,
            // Qui avait touché l'ancien interrupteur garde son thème ; une installation neuve, comme
            // un profil qui ne l'avait jamais enregistré, suit le téléphone.
            theme = it[Keys.theme]?.let(::themeOf) ?: when (it[Keys.dark]) {
                true -> ThemeMode.DARK
                false -> ThemeMode.LIGHT
                null -> ThemeMode.SYSTEM
            },
            soundEnabled = it[Keys.sound] ?: true,
            onboardingComplete = it[Keys.onboarding] ?: false,
            triageComplete = it[Keys.triage] ?: false,
            goalLevel = it[Keys.goalLevel] ?: 0,
            goalEpochDay = it[Keys.goalEpochDay] ?: 0,
            dayDiscovery = DayDiscovery(
                epochDay = it[Keys.discoveryDay] ?: 0,
                key = it[Keys.discoveryKey] ?: "",
                words = ids(it[Keys.discoveryWords]),
                sentences = ids(it[Keys.discoverySentences])
            )
        )
    }

    override suspend fun edit(transform: (UserSettings) -> UserSettings) {
        context.userDataStore.edit { preferences -> write(preferences, transform(read(preferences))) }
    }

    private fun write(it: MutablePreferences, value: UserSettings) {
        it[Keys.level] = value.targetLevel
        it[Keys.minutes] = value.sessionMinutes
        it[Keys.dailyBlocks] = value.dailyBlocks
        it[Keys.charPace] = value.charPace
        it[Keys.sentencePace] = value.sentencePace
        it[Keys.sentencesEnabled] = value.sentencesEnabled
        it[Keys.intensity] = value.intensity.name
        it[Keys.paceUpdated] = value.paceUpdatedEpochDay
        it[Keys.retention] = value.retention
        it[Keys.reminder] = value.reminderEnabled
        it[Keys.hour] = value.reminderHour
        it[Keys.theme] = value.theme.name
        it[Keys.sound] = value.soundEnabled
        it[Keys.onboarding] = value.onboardingComplete
        it[Keys.triage] = value.triageComplete
        it[Keys.goalLevel] = value.goalLevel
        it[Keys.goalEpochDay] = value.goalEpochDay
        it[Keys.discoveryDay] = value.dayDiscovery.epochDay
        it[Keys.discoveryKey] = value.dayDiscovery.key
        it[Keys.discoveryWords] = value.dayDiscovery.words.joinToString(",")
        it[Keys.discoverySentences] = value.dayDiscovery.sentences.joinToString(",")
    }
}

/**
 * Relit une intensité enregistrée. Une valeur inconnue — sauvegarde d'une version ultérieure,
 * fichier retouché à la main — retombe sur la position médiane plutôt que de faire planter le
 * démarrage sur un `valueOf` : ce réglage n'est pas assez important pour ça.
 */
internal fun intensityOf(name: String): Intensity =
    Intensity.entries.firstOrNull { it.name == name } ?: Intensity.NORMAL

/** Relit un thème enregistré ; inconnu, il ne vaut rien et l'appelant retombe sur son défaut. */
internal fun themeOf(name: String): ThemeMode? = ThemeMode.entries.firstOrNull { it.name == name }
