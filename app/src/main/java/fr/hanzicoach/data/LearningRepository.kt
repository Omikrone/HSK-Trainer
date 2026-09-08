package fr.hanzicoach.data

import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.catalog.CharacterRefRow
import fr.hanzicoach.data.catalog.SentenceRefRow
import fr.hanzicoach.data.catalog.WordRefRow
import fr.hanzicoach.data.progress.KnowledgeClaimEntity
import fr.hanzicoach.data.progress.LearningStateEntity
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.data.progress.ExamResultEntity
import fr.hanzicoach.data.progress.ReviewEventEntity
import fr.hanzicoach.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Les rythmes du jour et ce qui les explique.
 *
 * L'explication n'est pas un ornement. Un rythme qui se règle tout seul et ne dit rien de ses
 * raisons est indistinguable d'une panne : on voit trois nouveautés là où on en voyait huit, et
 * rien ne dit si c'est voulu. Les deux mesures qui ont décidé — le retard rapporté à une séance,
 * la réussite des quatorze derniers jours — sont donc montrées telles quelles.
 *
 * [characters] et [sentences] portent la mesure **du moment**. Leur `moved` n'est non nul qu'à la
 * première résolution de la journée, celle qui applique le cran : rouvrir l'application l'après-midi
 * relit le retard, désormais entamé par la séance, sans rien réappliquer.
 */
data class PaceExplanation(
    val charPace: Int,
    val wordsPerDay: Int,
    val sentencePace: Int,
    val characters: PaceDecision,
    /** Nul quand les phrases à trou sont désactivées : il n'y a alors pas de rythme à expliquer. */
    val sentences: PaceDecision?
)

/** Ce que la journée a arrêté : les réglages à jour — niveau et rythmes compris — et le pourquoi. */
data class DayResolution(val settings: UserSettings, val explanation: PaceExplanation) {
    val level: Int get() = settings.targetLevel
}

/**
 * Ce que produit l'ouverture d'une journée : de quoi composer la séance, et les rythmes du jour.
 *
 * Les deux sortent ensemble parce qu'ils se calculent ensemble — le rythme se déduit des états de
 * progression, que la séance lit de toute façon. Les demander séparément relisait toute la table
 * des états une seconde fois pour n'en tirer qu'une phrase d'explication.
 */
/**
 * La journée arrêtée : de quoi composer la séance, les rythmes qui l'ont décidée, et l'objectif.
 *
 * L'objectif voyage avec le reste plutôt que d'être demandé à part, pour qu'il soit lu sur les
 * **mêmes** réglages et le **même** rythme que la séance elle-même. Le calculer de son côté
 * repartait des réglages d'avant la résolution du jour : l'accueil pouvait annoncer « tenu : 4 »
 * juste au-dessus d'une séance composée à 5, le jour où le rythme venait de monter d'un cran.
 */
data class DayPlan(
    val input: PlannerInput,
    val pace: PaceExplanation,
    val goal: GoalOutlook? = null
)

/**
 * Assemble les données des deux bases pour le planificateur, et enregistre les réponses.
 *
 * Les deux bases ne peuvent pas être jointes par SQLite : ce recoupement se fait donc ici, mais
 * sur des volumes délibérément petits — les états de progression, pas le catalogue entier.
 */
/**
 * Un HSK blanc passé, tel que les écrans le relisent.
 *
 * Le détail par partie voyage en JSON dans une seule colonne : il ne se filtre ni ne s'agrège, il
 * se réaffiche. Une clé inconnue — une sauvegarde faite par une version qui découpait le blanc
 * autrement — est ignorée plutôt que de faire échouer la lecture de tout l'historique.
 */
data class ExamRecord(
    val level: Int,
    val score: Int,
    val correct: Int,
    val total: Int,
    val byPart: Map<ExamPart, Int>,
    val passed: Boolean,
    val takenAt: Instant
)

internal fun encodeParts(byPart: Map<ExamPart, Int>): String =
    org.json.JSONObject().apply { byPart.forEach { (part, score) -> put(part.name, score) } }.toString()

internal fun decodeParts(json: String): Map<ExamPart, Int> = runCatching {
    val row = org.json.JSONObject(json)
    ExamPart.entries.mapNotNull { part ->
        if (row.has(part.name)) part to row.getInt(part.name) else null
    }.toMap()
}.getOrDefault(emptyMap())

class LearningRepository(
    private val catalog: CatalogDao,
    private val progress: ProgressDao,
    private val settingsRepository: SettingsRepository,
    private val scheduler: FsrsScheduler = FsrsScheduler()
) {

    /**
     * Avancement du niveau demandé, dans ses deux moitiés : caractères validés sur caractères du
     * niveau, mots validés sur mots à carte du niveau. Les totaux viennent du catalogue, les
     * comptes des états de progression.
     */
    suspend fun levelStatus(level: Int, goalLevel: Int): LevelStatus {
        val horizon = HskDemand.horizon(goalLevel)
        val (toWrite, toRead) = charactersOf(level)
            .partition { HskDemand.of(it.writeLevel, horizon) == Skill.WRITING }
        val (traced, recognised) = wordCardsOf(level, horizon).partition { it.written }
        return LevelStatus(
            level = level,
            written = countValidated(toWrite.map { it.id }, setOf(Skill.WRITING)),
            toWrite = toWrite.size,
            read = countValidated(toRead.map { it.id }, HskDemand.satisfiedBy(Skill.RECOGNITION)),
            toRead = toRead.size,
            validatedWords = countValidated(traced.map { it.id }, setOf(Skill.WORD_PRODUCTION)) +
                countValidated(recognised.map { it.id }, HskDemand.satisfiedBy(Skill.RECOGNITION)),
            totalWords = traced.size + recognised.size
        )
    }

    private suspend fun countValidated(ids: List<String>, skills: Set<Skill>): Int =
        if (ids.isEmpty()) 0
        else progress.countValidatedIn(
            ids, skills.map { it.name }, LearningState.VALIDATED_STABILITY_DAYS
        )

    private suspend fun countStarted(ids: List<String>, skills: Set<Skill>): Int =
        if (ids.isEmpty()) 0 else progress.countStartedIn(ids, skills.map { it.name })

    /**
     * Combien de mots neufs par jour pour que le vocabulaire d'un niveau s'achève en même temps
     * que ses caractères.
     *
     * Le rythme n'est pas réglable, il se déduit : c'est celui des caractères, multiplié par ce
     * que le niveau compte de mots par caractère. Ce rapport n'a rien d'une constante — 0,6 mot
     * par caractère au HSK 1, 3,7 au HSK 6 —, si bien qu'un nombre fixe choisi une fois pour
     * toutes est forcément faux presque partout : cinq mots par jour au HSK 6, c'est huit mois
     * de vocabulaire après le dernier caractère du niveau. Et depuis qu'un niveau ne se franchit
     * qu'une fois ses mots sus, ce retard n'est plus seulement un déséquilibre : c'est le niveau
     * suivant qui n'arrive jamais.
     *
     * Le quota reste un plafond, comme celui des caractères : la part de découverte du budget de
     * séance borne ce qui entre réellement, et un mot ne se propose de toute façon qu'une fois
     * tous ses caractères validés.
     */
    suspend fun wordsPerDay(level: Int, newCharsPerDay: Int, goalLevel: Int): Int {
        if (newCharsPerDay <= 0) return 0
        val characters = charactersOf(level).size
        val words = wordCardsOf(level, HskDemand.horizon(goalLevel)).size
        if (characters <= 0 || words <= 0) return 0
        return ((newCharsPerDay * words + characters - 1) / characters).coerceAtLeast(1)
    }

    /**
     * Ce qu'il reste à faire pour atteindre le niveau visé, tous niveaux inférieurs compris.
     *
     * On somme les niveaux 1 à [goalLevel] plutôt que le seul niveau visé : « viser le HSK 3 »
     * veut dire savoir aussi ce que les HSK 1 et 2 enseignent, et un débutant qui se donne le
     * HSK 3 pour objectif a bien les trois programmes devant lui. Ne compter que le dernier lui
     * annonçait une charge deux fois trop faible, et une durée de séance qui allait avec.
     *
     * Les déclarations de triage en attente entrent dans le compte parce qu'elles coûtent une
     * carte chacune : ce sont elles qui, sur un triage généreux, décident de la durée de séance
     * bien avant la découverte.
     */
    suspend fun goalWorkload(goalLevel: Int): GoalWorkload {
        val horizon = HskDemand.horizon(goalLevel)
        var remainingChars = 0
        var remainingWords = 0
        var toWrite = 0
        var toRead = 0
        var toDiscoverWords = 0
        for (level in LevelProgression.FIRST_LEVEL..goalLevel) {
            val status = levelStatus(level, goalLevel)
            remainingChars += (status.total - status.validated).coerceAtLeast(0)
            remainingWords += (status.totalWords - status.validatedWords).coerceAtLeast(0)
            // Ce qui est déjà commencé ne repassera pas par la découverte, validé ou non. Le reste
            // se compte séparément selon ce que le standard exige : une découverte d'écriture coûte
            // deux à trois fois une découverte de reconnaissance, et les mélanger faisait réclamer
            // une durée de séance calculée comme si tout se traçait.
            val (written, read) = charactersOf(level)
                .partition { HskDemand.of(it.writeLevel, horizon) == Skill.WRITING }
            toWrite += (written.size - countStarted(written.map { it.id }, setOf(Skill.WRITING)))
                .coerceAtLeast(0)
            toRead += (read.size - countStarted(read.map { it.id }, HskDemand.satisfiedBy(Skill.RECOGNITION)))
                .coerceAtLeast(0)
            val (traced, recognised) = wordCardsOf(level, horizon).partition { it.written }
            toDiscoverWords += (traced.size - countStarted(traced.map { it.id }, setOf(Skill.WORD_PRODUCTION)))
                .coerceAtLeast(0)
            toDiscoverWords += (recognised.size - countStarted(recognised.map { it.id }, HskDemand.satisfiedBy(Skill.RECOGNITION)))
                .coerceAtLeast(0)
        }
        return GoalWorkload(
            remainingChars = remainingChars,
            remainingWords = remainingWords,
            toDiscoverWritten = toWrite,
            toDiscoverRead = toRead,
            toDiscoverWords = toDiscoverWords,
            pendingClaims = pendingVerification().size,
            // Un catalogue amputé rendrait `null` : on retombe alors sur des valeurs qui ne
            // produisent ni séance vide ni séance interminable, plutôt que de refuser de calculer.
            averageStrokes = catalog.averageStrokeCount(goalLevel)?.roundToInt() ?: DEFAULT_STROKES,
            averageWordChars = catalog.averageWordLength(goalLevel)?.roundToInt() ?: DEFAULT_WORD_CHARS
        )
    }

    /**
     * L'écart entre ce que l'objectif demande et ce que le rythme mesuré tient, ou `null` si
     * aucun objectif n'a été fixé.
     *
     * S'appuie sur [paceSnapshot] et non sur `resolveDay` : l'accueil et les réglages lisent les
     * réglages en flux, et une écriture déclenchée par cette lecture se rappellerait sans fin.
     * C'est le même soin que prend déjà [paceSnapshot] lui-même.
     */
    suspend fun goalOutlook(settings: UserSettings, now: Instant): GoalOutlook? =
        outlookOf(settings, paceSnapshot(settings, now).charPace, now)

    private suspend fun outlookOf(settings: UserSettings, pace: Int, now: Instant): GoalOutlook? {
        if (settings.goalLevel <= 0 || settings.goalEpochDay <= 0) return null
        return GoalPlanner.outlook(
            workload = goalWorkload(settings.goalLevel),
            goalLevel = settings.goalLevel,
            goalEpochDay = settings.goalEpochDay,
            today = today(now),
            sessionMinutes = settings.sessionMinutes,
            intensity = settings.intensity,
            pace = pace
        )
    }

    /**
     * Compose un HSK blanc pour ce niveau.
     *
     * Le vivier est tiré large — bien plus que les trente questions posées — parce que le
     * composeur écarte beaucoup : une phrase dont aucune autre n'est disjointe ne peut pas
     * fournir de leurre, et une phrase à trou dont le niveau ne compte pas assez de mots de même
     * longueur non plus. Tirer trente phrases pour trente questions rendait des copies de dix.
     */
    suspend fun composeExam(level: Int, random: Random = Random.Default): ExamPaper =
        withContext(Dispatchers.Default) {
            val rows = catalog.examSentences(level, EXAM_SENTENCE_POOL)
            val items = catalog.itemsOf(rows.map { it.id })
                .groupBy({ it.sentenceId }, { it.itemId })
            val sentences = rows.map { row ->
                ExamSentence(
                    id = row.id,
                    hanzi = row.hanzi,
                    french = row.french,
                    blankStart = row.blankStart,
                    blankLength = row.blankLength,
                    blankWord = row.blankWord,
                    items = items[row.id].orEmpty().toSet()
                )
            }
            val words = catalog.examWords(level, EXAM_WORD_POOL).map { ExamWord(it.id, it.hanzi) }
            ExamComposer.compose(level, sentences, words, random)
        }

    /** Enregistre une copie corrigée. Rien d'autre n'est écrit : un examen ne révise pas. */
    suspend fun recordExam(outcome: ExamOutcome, now: Instant) {
        progress.recordExam(
            ExamResultEntity(
                level = outcome.level,
                score = outcome.score,
                correct = outcome.correct,
                total = outcome.total,
                byPart = encodeParts(outcome.byPart),
                passed = outcome.passed,
                takenAt = now.toEpochMilli()
            )
        )
    }

    /** Les HSK blancs déjà passés, du plus récent au plus ancien. */
    suspend fun examHistory(): List<ExamRecord> = progress.examResults().map { row ->
        ExamRecord(
            level = row.level,
            score = row.score,
            correct = row.correct,
            total = row.total,
            byPart = decodeParts(row.byPart),
            passed = row.passed,
            takenAt = Instant.ofEpochMilli(row.takenAt)
        )
    }

    /**
     * Le contenu d'un niveau, retenu une fois pour toutes : le catalogue est en lecture seule, ce
     * qu'un niveau demande ne change donc jamais d'une séance à l'autre, et il est relu à chaque
     * ouverture de l'accueil comme de la séance.
     *
     * Les caractères sont mémoïsés sur le seul niveau : ce que le standard exige de chacun se
     * déduit ensuite en Kotlin, ce qui garde le cache juste le jour où l'objectif change. Les mots
     * ne le peuvent pas — la nature de leur carte dépend de tous leurs caractères, donc de
     * l'objectif —, d'où la clé double.
     */
    private val levelCharacters = java.util.concurrent.ConcurrentHashMap<Int, List<CharacterRefRow>>()
    private val levelWordCards =
        java.util.concurrent.ConcurrentHashMap<Pair<Int, Int>, List<WordRefRow>>()

    private suspend fun charactersOf(level: Int): List<CharacterRefRow> =
        levelCharacters[level] ?: catalog.refsOfLevel(level).also { levelCharacters[level] = it }

    private suspend fun wordCardsOf(level: Int, horizon: Int): List<WordRefRow> =
        levelWordCards[level to horizon]
            ?: catalog.wordCardsOfLevel(level, horizon).also { levelWordCards[level to horizon] = it }

    /**
     * Niveau HSK travaillé aujourd'hui, avancé si le précédent est terminé.
     *
     * La boucle vaut pour le cas — rare mais réel — où un triage exhaustif valide plusieurs
     * niveaux d'un coup : on ne s'arrête pas au premier palier franchi.
     *
     * Cette fonction n'enregistre rien. Elle l'a fait, et c'est devenu intenable dès qu'une
     * seconde grandeur — le rythme — a eu besoin d'être arrêtée dans la même passe : deux
     * écritures parties de la même copie des réglages se seraient effacées l'une l'autre, ce
     * qu'évite déjà `SettingsViewModel.update` en relisant avant d'écrire. L'enregistrement se
     * fait donc une fois, et en un seul endroit : [resolveDay].
     */
    private suspend fun currentLevel(settings: UserSettings): Int {
        var level = settings.targetLevel.coerceIn(LevelProgression.FIRST_LEVEL, LevelProgression.LAST_LEVEL)
        // Le niveau visé plafonne la montée : un objectif atteint ne doit pas ouvrir le niveau
        // suivant de lui-même, sinon le HSK blanc arriverait après coup, sur un programme déjà
        // reparti. Sans objectif, le parcours va jusqu'au HSK 6 comme avant.
        val ceiling = settings.goalLevel.takeIf { it > 0 } ?: LevelProgression.LAST_LEVEL
        while (true) {
            val next = LevelProgression.next(levelStatus(level, settings.goalLevel), ceiling)
            if (next == level) break
            level = next
        }
        return level
    }

    /**
     * Arrête le niveau et les rythmes du jour, et les enregistre s'ils ont changé.
     *
     * Le rythme n'est recalculé qu'une fois par jour. Sans cette ancre il changerait au milieu
     * d'une séance — le retard fond à mesure qu'on révise —, et « un cran par jour » vaudrait un
     * cran par ouverture de l'application.
     */
    private suspend fun resolveDay(
        settings: UserSettings,
        now: Instant,
        stateRows: List<LearningStateEntity>,
        pendingVerification: Set<String>
    ): DayResolution {
        val resolution = computeDay(settings, now, stateRows, pendingVerification)
        if (resolution.settings != settings) settingsRepository.update(resolution.settings)
        return resolution
    }

    /**
     * Les rythmes du jour et leurs raisons, **sans rien enregistrer**.
     *
     * L'écran des réglages ne peut pas appeler [resolveDay] : il lit les réglages en flux, et une
     * écriture déclenchée par cette lecture se rappellerait elle-même sans fin. C'est le même
     * soin que prend déjà `SettingsViewModel` pour le niveau. Ce que cet écran montre est donc un
     * constat ; l'arrêt du jour, lui, se fait à l'ouverture de la séance ou de l'accueil.
     */
    suspend fun paceSnapshot(settings: UserSettings, now: Instant): PaceExplanation =
        computeDay(settings, now, progress.listStates(), pendingVerification()).explanation

    private suspend fun computeDay(
        settings: UserSettings,
        now: Instant,
        stateRows: List<LearningStateEntity>,
        pendingVerification: Set<String>
    ): DayResolution {
        val level = currentLevel(settings)
        val today = now.atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
        val firstResolutionToday = today > settings.paceUpdatedEpochDay

        val outcomes = progress.outcomesSince(now.minus(PACE_WINDOW_DAYS, ChronoUnit.DAYS).toEpochMilli())
            .associateBy { it.itemType }
        // La journée entière, et non l'instant : c'est l'horizon sur lequel la séance se compose
        // (voir [PlannerInput.dayEnd]), et le retard doit se chiffrer sur le même.
        val dayEndMillis = endOfToday(now).toEpochMilli()

        // Le retard est chiffré en secondes, avec la table de prix de la séance elle-même : c'est
        // la seule façon de le rapporter à un budget de séance. Les mêmes filtres que la file de
        // révision du planificateur, sans quoi les deux ne parleraient pas du même retard — en
        // particulier les déclarations de triage en attente, échues dès le premier jour et
        // masquées jusqu'à leur confirmation.
        fun signalsFor(types: Set<ItemType>): PaceSignals {
            val names = types.mapTo(mutableSetOf()) { it.name }
            val dueSeconds = stateRows.asSequence()
                .filter { it.itemType in names }
                .filter { it.dueEpochMillis <= dayEndMillis }
                .filter { it.level <= level }
                .filterNot { it.itemId in pendingVerification }
                .sumOf { CardCost.review(Skill.valueOf(it.skill)) }
            val rows = names.mapNotNull { outcomes[it] }
            return PaceSignals(
                dueSeconds = dueSeconds,
                budgetSeconds = settings.sessionMinutes * 60,
                reviews = rows.sumOf { it.total },
                successes = rows.sumOf { it.successes }
            )
        }

        // Le rythme des caractères se juge sur les caractères **et** les mots réunis : c'est lui
        // qui commande les deux, le vocabulaire s'en déduisant. Un vocabulaire qui déborde est
        // donc une raison de ralentir les caractères — c'est bien eux qui l'ont fait déborder.
        val charDecision = decide(settings.charPace, signalsFor(setOf(ItemType.CHARACTER, ItemType.WORD)), settings, firstResolutionToday)
        val sentenceDecision = if (!settings.sentencesEnabled) null
        else decide(settings.sentencePace, signalsFor(setOf(ItemType.SENTENCE)), settings, firstResolutionToday)

        val resolved = settings.copy(
            targetLevel = level,
            charPace = charDecision.pace,
            sentencePace = sentenceDecision?.pace ?: settings.sentencePace,
            paceUpdatedEpochDay = if (firstResolutionToday) today else settings.paceUpdatedEpochDay
        )

        return DayResolution(
            settings = resolved,
            explanation = PaceExplanation(
                charPace = resolved.charPace,
                wordsPerDay = wordsPerDay(level, resolved.charPace, resolved.goalLevel),
                sentencePace = resolved.effectiveSentencePace,
                characters = charDecision,
                sentences = sentenceDecision
            )
        )
    }

    /**
     * Applique le régulateur, ou se contente de mesurer.
     *
     * Hors de la première résolution du jour, la décision est ramenée à un constat — mêmes
     * mesures, même motif, mais aucun cran, et le seul plafond d'intensité pour bouger le rythme.
     * Voir [PaceController.hold], qui porte le pourquoi.
     */
    private fun decide(
        current: Int,
        signals: PaceSignals,
        settings: UserSettings,
        apply: Boolean
    ): PaceDecision =
        if (apply) PaceController.next(current, signals, settings.intensity, settings.retention)
        else PaceController.hold(current, signals, settings.intensity, settings.retention)

    /**
     * Les caractères déclarés au triage et pas encore confirmés.
     *
     * Leurs états sont amorcés échus, si bien qu'ils compteraient dans le retard alors que la
     * séance ne les propose pas encore en révision : le rythme se serait effondré au lendemain
     * d'un triage un peu généreux, pour un retard qui n'existe pas.
     */
    private suspend fun pendingVerification(): Set<String> {
        val verified = progress.verifiedCharIds().toSet()
        return progress.activeClaimsOnce().asSequence()
            .map { it.charId }
            .filterNot { it in verified }
            .toSet()
    }

    suspend fun openDay(settings: UserSettings, now: Instant): DayPlan = withContext(Dispatchers.Default) {
        val stateRows = progress.listStates()
        val states = stateRows.map { it.toDomain() }
        val claims = progress.activeClaimsOnce()

        // Une déclaration reste à vérifier tant qu'aucune carte de vérification ne l'a testée.
        val alreadyVerified = progress.verifiedCharIds().toSet()
        val dueByChar = stateRows
            .filter { it.skill == Skill.RECOGNITION.name && it.itemType == ItemType.CHARACTER.name }
            .associate { it.itemId to Instant.ofEpochMilli(it.dueEpochMillis) }

        val pending = claims.map { it.charId }.filter { it !in alreadyVerified }
        // Le niveau et les rythmes sont arrêtés ici, sur les états déjà lus : c'est la seule
        // écriture de réglages de la passe.
        val day = resolveDay(settings, now, stateRows, pending.toSet())
        val level = day.level
        // Jusqu'où le standard sera-t-il suivi : c'est l'objectif qui le dit, et c'est ce qui
        // décide, caractère par caractère, si le programme en demande le tracé (voir [HskDemand]).
        val horizon = HskDemand.horizon(day.settings.goalLevel)
        val refById = (if (pending.isEmpty()) emptyList() else catalog.refsFor(pending)).associateBy { it.id }
        val unverified = claims.mapNotNull { claim ->
            val ref = refById[claim.charId] ?: return@mapNotNull null
            ClaimedCharacter(
                ref = ref.toDomain(),
                claim = Claim.valueOf(claim.claim),
                dueAt = dueByChar[claim.charId] ?: now
            )
        }

        // Ce qui interdit de proposer un caractère en découverte, c'est de savoir déjà le tracer
        // — pas de l'avoir déclaré reconnu.
        //
        // Le triage propose deux marques, et un simple appui ne dit rien du tracé : « je le
        // reconnais » veut dire « je sais ce que ça veut dire », et très souvent « je ne saurais
        // pas l'écrire ». Écarter ces caractères de la découverte, comme le faisait un ensemble
        // `seen` qui prenait tout état et toute déclaration, revenait à ne jamais leur enseigner
        // ni tester l'écriture : ils tournaient indéfiniment entre reconnaissance et
        // prononciation. Le silence était double, car le déblocage du vocabulaire exige de savoir
        // écrire chaque caractère d'un mot — un HSK 1 balayé au simple appui verrouillait donc
        // tout son vocabulaire, sans que rien ne l'explique.
        //
        // Les déclarations encore à confirmer en sont exclues elles aussi : on confirme d'abord,
        // on enseigne le tracé ensuite. Sans cela le même caractère recevrait dans la même séance
        // sa carte de vérification et sa carte de découverte, et une déclaration infirmée — qui
        // renvoie justement le caractère en découverte — ferait doublon.
        //
        // Ce qui a déjà été travaillé aujourd'hui en est exclu de la même façon : la découverte
        // est la seule phase à laquelle cette règle ne s'appliquait pas, faute d'en avoir jamais
        // eu besoin — un caractère vérifié le matin ne pouvait pas être un caractère neuf. Il
        // peut l'être maintenant, et reviendrait donc le jour même par une autre porte.
        val playedToday = playedToday(startOfToday(now), horizon)
        val answeredToday = playedToday.mapTo(mutableSetOf()) { it.itemId }
        // Le journal complète les états : un caractère dont l'écriture a déjà été demandée ne
        // redevient jamais neuf, même si son état d'écriture a disparu entre-temps. Les deux
        // sources devraient dire la même chose ; quand elles divergent, c'est toujours au
        // détriment de l'utilisateur, à qui l'on réapprend ce qu'il a déjà appris.
        val writingCovered = stateRows
            .filter { it.itemType == ItemType.CHARACTER.name && it.skill == Skill.WRITING.name }
            .map { it.itemId }
            .toSet() + progress.writtenCharIds() + pending + answeredToday
        // Et son pendant pour la reconnaissance, depuis qu'un caractère peut s'introduire par elle.
        // Les deux portes ne se ferment pas au même moment : reconnaître un caractère n'empêche pas
        // de devoir encore apprendre à le tracer — c'est même le cas ordinaire d'une déclaration de
        // triage —, mais savoir le tracer dispense de le découvrir en reconnaissance.
        val recognitionCovered = writingCovered + stateRows
            .filter { it.itemType == ItemType.CHARACTER.name && it.skill == Skill.RECOGNITION.name }
            .map { it.itemId }
        val seenWords = stateRows.filter { it.itemType == ItemType.WORD.name }.map { it.itemId }.toSet()
        // Les mots déjà travaillés **en production**. Comme pour les caractères, chaque exigence a
        // sa porte : un mot rencontré en reconnaissance reste à découvrir en production le jour où
        // l'objectif monte et fait entrer ses caractères dans la liste 书写. Un seul ensemble
        // « déjà vu » l'aurait laissé pour toujours du mauvais côté de la validation du niveau.
        val producedWords = stateRows
            .filter { it.itemType == ItemType.WORD.name && it.skill == Skill.WORD_PRODUCTION.name }
            .map { it.itemId }
            .toSet()
        val seenSentences = stateRows.filter { it.itemType == ItemType.SENTENCE.name }.map { it.itemId }.toSet()

        // Ce que la journée a enseigné ne débloque rien avant demain : c'est ce qui garde la file
        // de découverte identique d'une reprise à l'autre (voir [Unlocking]).
        val taughtToday = Unlocking.taughtToday(playedToday)
        val validatedWords = Unlocking.words(states, taughtToday)
        val writtenChars = Unlocking.charactersWritten(states, taughtToday)
        val acquiredChars = Unlocking.charactersAcquired(states, taughtToday)

        val pace = day.explanation

        DayPlan(pace = pace, goal = outlookOf(day.settings, pace.charPace, now), input = PlannerInput(
            now = now,
            dayEnd = endOfToday(now),
            budgetSeconds = settings.sessionMinutes * 60,
            newCharsPerDay = pace.charPace,
            newWordsPerDay = pace.wordsPerDay,
            newSentencesPerDay = pace.sentencePace,
            targetLevel = level,
            goalLevel = horizon,
            states = states,
            unverifiedClaims = unverified,
            neverSeen = nextNew(level, horizon, writingCovered, recognitionCovered, pace.charPace),
            neverSeenWords = nextNewWords(
                level, horizon, seenWords, producedWords, pace.wordsPerDay, writtenChars, acquiredChars
            ),
            neverSeenSentences = nextNewSentences(
                level, seenSentences, pace.sentencePace, acquiredChars, validatedWords
            ),
            introducedToday = playedToday.countIntroduced(ItemType.CHARACTER),
            introducedWordsToday = playedToday.countIntroduced(ItemType.WORD),
            introducedSentencesToday = playedToday.countIntroduced(ItemType.SENTENCE),
            playedToday = playedToday,
            practicedToday = practicedToday(startOfToday(now)),
            teachingSizes = teachingSizes(states, endOfToday(now), answeredToday, horizon)
        ))
    }

    /**
     * La taille des quelques objets que la séance pourrait ré-enseigner.
     *
     * Un ré-enseignement se paie au prix d'une découverte, qui dépend du nombre de traits ou de
     * cases — une mesure du catalogue, absente des états de progression. On ne la relève donc que
     * pour les objets qui résistent encore, les plus fragiles d'abord, et un peu au-delà du
     * plafond de la séance : les suivants ne seront de toute façon pas repris aujourd'hui.
     */
    private suspend fun teachingSizes(
        states: List<LearningState>,
        dayEnd: Instant,
        answeredToday: Set<String>,
        horizon: Int
    ): Map<String, Int> {
        // Le même horizon que la séance, et pour la même raison : un objet dont l'échéance tombe
        // ce soir est ré-enseignable dès ce matin, et sans sa taille il retomberait en révision
        // ordinaire selon l'heure d'ouverture (voir [PlannerInput.dayEnd]).
        val candidates = states.asSequence()
            .filter { it.resists && it.skill.teachable }
            .filter { !it.dueAt.isAfter(dayEnd) }
            .filterNot { it.itemId in answeredToday }
            .sortedByDescending { it.fragility(dayEnd) }
            .take(TEACHING_LOOKUP)
            .toList()
        if (candidates.isEmpty()) return emptyMap()
        val charIds = candidates.filter { it.itemType == ItemType.CHARACTER }.map { it.itemId }
        val wordIds = candidates.filter { it.itemType == ItemType.WORD }.map { it.itemId }
        return buildMap {
            if (charIds.isNotEmpty()) catalog.refsFor(charIds).forEach { put(it.id, it.strokeCount) }
            if (wordIds.isNotEmpty()) catalog.wordRefsFor(wordIds, horizon).forEach { put(it.id, it.charCount) }
        }
    }

    /**
     * Ce que la révision libre a rejoué aujourd'hui, et combien de fois.
     *
     * C'est la seule trace qu'elle laisse, faute d'écrire le moindre état FSRS : sans elle, la
     * quitter et y revenir reproposait exactement les mêmes cartes, dans le même ordre.
     */
    private suspend fun practicedToday(dayStart: Long): Map<Pair<String, Skill>, Int> =
        progress.practicedSince(dayStart).associate { (it.itemId to Skill.valueOf(it.skill)) to it.plays }

    private fun List<PlayedCard>.countIntroduced(itemType: ItemType) =
        count { it.phase == Phase.DISCOVERY && it.itemType == itemType }

    /**
     * Les cartes déjà jouées aujourd'hui, tarifables.
     *
     * Le journal ne retient pas ce qu'une carte avait coûté, seulement de quoi le recalculer — et
     * le prix d'une découverte dépend d'une mesure qui vit dans le catalogue : le nombre de traits
     * d'un caractère, le nombre de cases d'un mot. Ces deux relevés-là sont donc les seuls à
     * demander un aller-retour, sur les quelques nouveautés du jour et sur elles seules.
     */
    private suspend fun playedToday(dayStart: Long, horizon: Int): List<PlayedCard> {
        val rows = progress.playedSince(dayStart)
        // Les ré-enseignements y sont aussi : ils se tarifent comme une découverte, donc sur la
        // même mesure. Les oublier ici leur donnait une taille nulle, et la séance du jour se
        // rallongeait un peu à chaque interruption.
        val taught = rows.filter { Phase.valueOf(it.phase).teaches }
        val charIds = taught.filter { it.itemType == ItemType.CHARACTER.name }.map { it.itemId }.distinct()
        val wordIds = taught.filter { it.itemType == ItemType.WORD.name }.map { it.itemId }.distinct()
        val sizes = buildMap {
            if (charIds.isNotEmpty()) catalog.refsFor(charIds).forEach { put(it.id, it.strokeCount) }
            if (wordIds.isNotEmpty()) catalog.wordRefsFor(wordIds, horizon).forEach { put(it.id, it.charCount) }
        }
        return rows.map {
            PlayedCard(
                itemId = it.itemId,
                itemType = ItemType.valueOf(it.itemType),
                skill = Skill.valueOf(it.skill),
                phase = Phase.valueOf(it.phase),
                size = sizes[it.itemId] ?: 0,
                failed = !it.success
            )
        }
    }

    /**
     * Les caractères à introduire, dans l'ordre d'introduction. Parcouru par pages : les
     * caractères déjà connus sont dispersés dans le catalogue, donc un simple OFFSET ne suffit
     * pas — mais quelques pages de cent lignes suffisent à en trouver cinq.
     *
     * L'ordre vient du catalogue, qui place devant ce que le standard demandera à l'écrit d'ici au
     * niveau visé (voir [CatalogDao.refsByIntroOrder]) : on apprend à tracer les caractères que le
     * HSK exige avant de se contenter de lire ceux dont il ne demandera jamais le tracé.
     *
     * @param writingCovered ceux dont l'écriture est déjà prise en charge.
     * @param recognitionCovered ceux dont la reconnaissance l'est — un sur-ensemble du précédent.
     */
    private suspend fun nextNew(
        targetLevel: Int,
        horizon: Int,
        writingCovered: Set<String>,
        recognitionCovered: Set<String>,
        count: Int
    ): List<CharacterRef> {
        if (count <= 0) return emptyList()
        val found = mutableListOf<CharacterRef>()
        var offset = 0
        while (found.size < count) {
            val page = catalog.refsByIntroOrder(targetLevel, horizon, PAGE, offset)
            if (page.isEmpty()) break
            page.asSequence()
                // Chaque exigence a sa propre porte : un caractère déjà reconnu reste à découvrir
                // en écriture si le standard la demande, et un caractère déjà écrit n'a plus rien
                // à apprendre en reconnaissance.
                .filterNot {
                    val covered = if (HskDemand.of(it.writeLevel, horizon) == Skill.WRITING)
                        writingCovered else recognitionCovered
                    it.id in covered
                }
                .take(count - found.size)
                .forEach { found += it.toDomain() }
            offset += PAGE
        }
        return found
    }

    /**
     * Les mots débloqués et jamais vus, dans l'ordre du catalogue.
     *
     * Un mot n'est proposé que si **tous** ses caractères sont acquis dans ce que le programme
     * exige d'eux : validés en écriture si le mot se trace, acquis tout court — écriture ou
     * reconnaissance — s'il ne se fait que reconnaître. Exiger le tracé partout, comme on l'a
     * longtemps fait, laissait 103 des 153 mots à carte du HSK 1 définitivement verrouillés dès
     * lors que l'écriture s'est limitée à la liste officielle, et le niveau ne pouvait plus se
     * terminer. La règle se vérifie ici et non en SQL : les états vivent dans `progress.db`, la
     * jointure caractère-mot dans `catalog.db`, et SQLite ne peut pas joindre deux bases
     * distinctes.
     *
     * Le parcours est paginé pour la même raison que celui des caractères — les mots déjà vus et
     * ceux encore verrouillés sont dispersés dans le catalogue, donc un OFFSET seul ne suffit
     * pas. Une borne de pages est nécessaire ici en revanche : au premier jour, aucun caractère
     * n'est validé, donc aucun mot n'est débloqué, et sans borne on parcourrait les 5 399 mots
     * pour n'en retenir aucun.
     */
    private suspend fun nextNewWords(
        targetLevel: Int,
        horizon: Int,
        seen: Set<String>,
        produced: Set<String>,
        count: Int,
        writtenChars: Set<String>,
        acquiredChars: Set<String>
    ): List<WordRef> {
        if (count <= 0 || acquiredChars.isEmpty()) return emptyList()
        val found = mutableListOf<WordRef>()
        var offset = 0
        var pages = 0
        val budget = MAX_WORD_PAGES + seen.size / PAGE
        while (found.size < count && pages < budget) {
            val page = catalog.wordRefsByLevel(targetLevel, horizon, PAGE, offset)
            if (page.isEmpty()) break
            val candidates = page.filter { if (it.written) it.id !in produced else it.id !in seen }
            val components = if (candidates.isEmpty()) emptyList()
            else catalog.componentsOf(candidates.map { it.id })
            val charsOf = components.groupBy({ it.vocabId }, { it.charId })
            for (candidate in candidates) {
                if (found.size == count) break
                val chars = charsOf[candidate.id] ?: continue
                val required = if (candidate.written) writtenChars else acquiredChars
                if (chars.all { it in required }) found += candidate.toDomain()
            }
            offset += PAGE
            pages++
        }
        return found
    }

    /**
     * Les phrases jouables et jamais vues.
     *
     * Deux conditions, et les deux comptent :
     *
     * - **Tout ce que la phrase emploie est su.** Chaque unité de la phrase — mot ou caractère
     *   rattrapé par la segmentation — doit avoir tous ses caractères acquis, en écriture ou en
     *   reconnaissance. Sans cela la phrase n'est pas lisible, et un exercice sur un texte qu'on
     *   ne peut pas lire ne mesure rien. La reconnaissance suffit ici parce que c'est de lecture
     *   qu'il s'agit : la réponse se tape au clavier chinois, qui compose à partir du pinyin, et
     *   n'a jamais rien demandé au tracé à la main.
     * - **Le mot masqué est produisible.** S'il est glossable, il a eu sa carte de vocabulaire et
     *   celle-ci est validée. S'il ne l'est pas — particule, classificateur —, il n'aura jamais de
     *   carte à lui : c'est justement le rôle des phrases à trou de les enseigner, et savoir en
     *   écrire les caractères suffit.
     *
     * Comme pour les mots, le recoupement se fait ici : les états sont dans `progress.db`, les
     * phrases dans `catalog.db`.
     */
    private suspend fun nextNewSentences(
        targetLevel: Int,
        seen: Set<String>,
        count: Int,
        acquiredChars: Set<String>,
        validatedWords: Set<String>
    ): List<SentenceRef> {
        if (count <= 0 || acquiredChars.isEmpty()) return emptyList()
        val found = mutableListOf<SentenceRef>()
        var offset = 0
        var pages = 0
        val budget = MAX_SENTENCE_PAGES + seen.size / PAGE
        while (found.size < count && pages < budget) {
            val page = catalog.sentenceRefsByLevel(targetLevel, PAGE, offset)
            if (page.isEmpty()) break
            val candidates = page.filter { it.id !in seen }
            if (candidates.isNotEmpty()) {
                val itemsBySentence = catalog.itemsOf(candidates.map { it.id })
                    .groupBy({ it.sentenceId }, { it.itemId })
                val wordIds = itemsBySentence.values.flatten().filter { it.startsWith(VOCAB_PREFIX) }.distinct()
                val charsByWord = catalog.componentsOf(wordIds).groupBy({ it.vocabId }, { it.charId })
                fun known(itemId: String): Boolean =
                    if (itemId.startsWith(VOCAB_PREFIX)) charsByWord[itemId]?.all { it in acquiredChars } == true
                    else itemId in acquiredChars
                for (candidate in candidates) {
                    if (found.size == count) break
                    val items = itemsBySentence[candidate.id] ?: continue
                    if (!items.all(::known)) continue
                    val blank = candidate.blankVocabId
                    // Un mot d'un seul caractère n'a pas de carte de vocabulaire — sa carte
                    // ferait doublon avec celle de son caractère —, donc rien à valider : savoir
                    // écrire son caractère est tout ce qu'on peut exiger avant de le faire
                    // rencontrer dans une phrase.
                    val producible = if (candidate.blankGlossable && candidate.blankLength > 1)
                        blank in validatedWords else known(blank)
                    if (producible) found += SentenceRef(candidate.id, candidate.level)
                }
            }
            offset += PAGE
            pages++
        }
        return found
    }

    /**
     * Applique une note FSRS et journalise la réponse.
     *
     * @return l'état obtenu, dont la séance tire l'échéance qu'elle annonce. Elle la recalculait
     *   jusque-là de son côté, à partir d'un état **vierge** : l'aperçu de fin de carte promettait
     *   donc toujours la première échéance venue — un ou deux jours —, quand la carte repartait en
     *   réalité à trois semaines. Rendre l'état calculé ici est le seul moyen d'annoncer la date
     *   qui sera réellement tenue, sans rejouer le moteur une seconde fois.
     *
     *   `null` quand il n'y a plus d'état à annoncer : une déclaration infirmée efface celui qui
     *   venait d'être écrit, et le caractère repart en découverte au lieu de revenir à la date
     *   qu'on aurait promise. Mieux vaut alors ne rien dire que donner un rendez-vous que
     *   personne ne tiendra.
     */
    suspend fun record(
        card: Card, rating: Rating, attempt: Attempt, level: Int, retention: Double, now: Instant
    ): LearningState? {
        val states = progress.statesFor(card.itemId)
        val existing = states.firstOrNull { it.skill == card.skill.name }
        val current = existing?.toDomain() ?: LearningState(card.itemId, card.skill, card.itemType, level)
        val next = scheduler.review(current, rating, now, retention)
        progress.save(next.toEntity())
        openPinyin(card, next, level, states)
        progress.record(
            ReviewEventEntity(
                itemId = card.itemId,
                itemType = card.itemType.name,
                skill = card.skill.name,
                phase = card.phase.name,
                rating = rating.name,
                success = rating != Rating.AGAIN,
                durationMillis = attempt.elapsedMillis,
                hintsUsed = attempt.hintsUsed,
                wrongStrokes = attempt.wrongStrokes,
                reviewedAt = now.toEpochMilli()
            )
        )
        // Une déclaration infirmée est révoquée : le caractère repart en découverte complète
        // plutôt que de rester une révision ratée de plus.
        if (card.phase == Phase.VERIFICATION && rating == Rating.AGAIN) {
            progress.revokeClaim(card.itemId, now.toEpochMilli())
            progress.deleteState(card.itemId, Skill.RECOGNITION.name)
            progress.deleteState(card.itemId, Skill.TONE.name)
            return null
        }
        return next
    }

    /**
     * Ouvre la prononciation d'un objet dès qu'on le tient dans ce que le programme en demande.
     *
     * L'ordre est délibéré : demander le pinyin d'un caractère qu'on ne sait pas encore retrouver
     * ferait deux apprentissages de front. Une fois cette première compétence acquise, en
     * revanche, la lecture n'a plus de raison d'attendre.
     *
     * La compétence qui ouvre la porte n'est plus l'écriture seule. Depuis que le standard ne fait
     * pas tracer tout ce qu'il fait lire, un caractère en lecture seule n'aura jamais d'état
     * d'écriture : conditionner la prononciation au tracé aurait privé de carte de prononciation
     * les 151 caractères du seul HSK 1 que le HSK ne demande qu'en lecture. C'est donc la carte
     * qui vient d'être validée qui ouvre, quelle qu'elle soit — sauf la prononciation elle-même et
     * les phrases à trou, qui portent sur autre chose.
     *
     * La première échéance est celle de la révision qui vient : la carte de prononciation arrive
     * ainsi le jour où l'objet devait de toute façon revenir, et n'ajoute aucune journée chargée
     * là où il n'y en avait pas. Rien n'est amorcé tant que la compétence n'est pas validée, ni si
     * la prononciation a déjà son état — le triage en crée pour tout ce qui est déclaré connu.
     */
    private suspend fun openPinyin(
        card: Card,
        acquired: LearningState,
        level: Int,
        states: List<LearningStateEntity>
    ) {
        if (card.skill == Skill.TONE || card.skill == Skill.CLOZE) return
        if (acquired.stabilityDays < LearningState.VALIDATED_STABILITY_DAYS) return
        if (states.any { it.skill == Skill.TONE.name }) return
        progress.save(
            LearningState(
                itemId = card.itemId,
                skill = Skill.TONE,
                itemType = card.itemType,
                level = level,
                dueAt = acquired.dueAt
            ).toEntity()
        )
    }

    /**
     * Journalise une carte de révision libre, sans rien changer à la mémorisation.
     *
     * Aucun état FSRS n'est écrit : ni échéance repoussée, ni stabilité augmentée, ni rechute
     * comptée. L'utilisateur peut donc rejouer un caractère autant de fois qu'il veut sans
     * fausser son propre calendrier de révision — c'est précisément ce que la révision libre
     * promet. Seul l'événement est conservé, pour que le journal d'activité reste fidèle.
     */
    suspend fun recordPractice(card: Card, rating: Rating, attempt: Attempt, now: Instant) {
        progress.record(
            ReviewEventEntity(
                itemId = card.itemId,
                itemType = card.itemType.name,
                skill = card.skill.name,
                phase = Phase.PRACTICE.name,
                rating = rating.name,
                success = rating != Rating.AGAIN,
                durationMillis = attempt.elapsedMillis,
                hintsUsed = attempt.hintsUsed,
                wrongStrokes = attempt.wrongStrokes,
                reviewedAt = now.toEpochMilli()
            )
        )
    }

    /** Cartes de la séance du jour déjà répondues : c'est ce qui distingue « terminée » de « rien à faire ». */
    suspend fun answeredToday(now: Instant): Int = progress.answeredSince(startOfToday(now))

    /** Nombre d'objets déjà rencontrés, donc rejouables en révision libre. */
    suspend fun knownItemCount(): Int = progress.knownItemCount()

    /** Enregistre les déclarations du triage sous forme d'états FSRS étalés. */
    suspend fun applyTriage(declarations: List<Declaration>, now: Instant, verificationsPerDay: Int = 30) {
        if (declarations.isEmpty()) return
        progress.claimAll(declarations.map {
            KnowledgeClaimEntity(
                charId = it.ref.id, claim = it.claim.name, level = it.ref.level,
                claimedAt = now.toEpochMilli()
            )
        })
        progress.saveAll(KnowledgeSeeder.seed(declarations, now, verificationsPerDay).map { it.toEntity() })
    }

    private fun startOfToday(now: Instant): Long =
        now.atZone(ZoneId.systemDefault()).toLocalDate().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /**
     * Le dernier instant de la journée en cours, dans le fuseau de l'appareil.
     *
     * C'est l'horizon de la séance du jour (voir [PlannerInput.dayEnd]) : tout ce qui est dû
     * aujourd'hui en fait partie dès la première ouverture, y compris ce qui n'échoit qu'à
     * 21 heures.
     */
    private fun endOfToday(now: Instant): Instant =
        now.atZone(ZoneId.systemDefault()).toLocalDate().plusDays(1)
            .atStartOfDay(ZoneId.systemDefault()).toInstant().minusMillis(1)

    /** Le jour courant en jours depuis l'époque, dans le fuseau de l'appareil. */
    private fun today(now: Instant): Long =
        now.atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

    private companion object {
        const val PAGE = 100

        /**
         * Ce qu'on prend pour un caractère et un mot « moyens » si le catalogue ne répond pas.
         *
         * Le cas ne se produit qu'avec un catalogue amputé, mais il ne doit pas empêcher de
         * calculer une durée de séance : sans repli, un objectif fixé sur un catalogue vide
         * renvoyait une charge nulle, donc cinq minutes par jour pour apprendre le HSK 6.
         */
        const val DEFAULT_STROKES = 8
        const val DEFAULT_WORD_CHARS = 2

        /**
         * Taille des viviers d'un HSK blanc.
         *
         * Très au-dessus des trente questions posées : le composeur écarte toute phrase à
         * laquelle il ne trouve pas de leurre acceptable, et un vivier serré rendait des copies
         * incomplètes — dix questions au lieu de trente, sans que rien ne l'explique.
         */
        const val EXAM_SENTENCE_POOL = 400
        const val EXAM_WORD_POOL = 200

        /**
         * Fenêtre sur laquelle la réussite est mesurée.
         *
         * Deux semaines : assez pour que quelques dizaines de révisions s'y accumulent même à
         * petit rythme, assez court pour qu'un mauvais mois d'il y a six mois ne bride plus rien.
         */
        const val PACE_WINDOW_DAYS = 14L

        /**
         * Combien d'objets en rechute on chiffre à l'avance. Plus large que le plafond de
         * ré-enseignements d'une séance : ceux que le budget écarte laissent leur place aux
         * suivants, qui doivent alors avoir leur prix.
         */
        const val TEACHING_LOOKUP = 12

        /**
         * Combien de pages de mots explorer **au-delà de ce qui est déjà vu** avant d'abandonner.
         * L'ordre du catalogue suit le curriculum des caractères, donc les mots débloqués sont
         * groupés en tête : dépasser quelques pages signifie qu'il n'y en a plus à trouver.
         *
         * La borne est relative et non absolue, parce que le parcours repart de l'offset zéro à
         * chaque séance et que les mots déjà vus en occupent la tête. Une borne fixe de vingt
         * pages devenait un plafond de deux mille mots : au-delà, le parcours n'atteignait plus
         * que du déjà-vu, aucun mot neuf n'était trouvé, et le vocabulaire du HSK 5 s'arrêtait
         * net — un niveau qui, depuis, ne se franchit pas sans lui.
         */
        const val MAX_WORD_PAGES = 20

        /**
         * Même borne pour les phrases, et pour la même raison — mais plus large : les phrases
         * jouables sont bien plus dispersées que les mots, faute d'un ordre d'introduction
         * calculé sur ce que l'utilisateur sait déjà.
         */
        const val MAX_SENTENCE_PAGES = 40

        const val VOCAB_PREFIX = "vocab-"
    }
}

internal fun LearningStateEntity.toDomain() = LearningState(
    itemId = itemId,
    itemType = ItemType.valueOf(itemType),
    skill = Skill.valueOf(skill),
    level = level,
    stabilityDays = stabilityDays,
    difficulty = difficulty,
    dueAt = Instant.ofEpochMilli(dueEpochMillis),
    lapses = lapses,
    lastReviewAt = lastReviewEpochMillis?.let(Instant::ofEpochMilli)
)

internal fun LearningState.toEntity() = LearningStateEntity(
    itemId = itemId,
    itemType = itemType.name,
    skill = skill.name,
    level = level,
    stabilityDays = stabilityDays,
    difficulty = difficulty,
    dueEpochMillis = dueAt.toEpochMilli(),
    lapses = lapses,
    lastReviewEpochMillis = lastReviewAt?.toEpochMilli()
)

/**
 * Une ligne du journal, réduite à ce qu'un bilan en lit.
 *
 * La note, les indices et les traits ratés restent en base : ils servent à comprendre une carte
 * après coup, pas à faire une statistique. Voir [ProgressReport].
 */
internal fun ReviewEventEntity.toDomain() = ReviewLog(
    itemId = itemId,
    skill = Skill.valueOf(skill),
    phase = Phase.valueOf(phase),
    success = success,
    durationMillis = durationMillis,
    reviewedAt = Instant.ofEpochMilli(reviewedAt)
)

internal fun CharacterRefRow.toDomain() = CharacterRef(id, level, writeLevel, introOrder, strokeCount)

internal fun WordRefRow.toDomain() = WordRef(id, level, charCount, written)

internal fun SentenceRefRow.toDomain() = SentenceRef(id, level)
