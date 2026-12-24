package fr.hanzicoach.data

import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.catalog.CharacterRefRow
import fr.hanzicoach.data.catalog.SentenceRefRow
import fr.hanzicoach.data.catalog.WordRefRow
import fr.hanzicoach.data.progress.LearningStateEntity
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.data.progress.ReviewEventEntity
import fr.hanzicoach.domain.*
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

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
 * Ce que la journée propose, et pourquoi.
 *
 * Deux choses s'y décident ensemble parce qu'elles se calculent ensemble : le **rythme** du jour,
 * qui se déduit du retard et de la réussite, et le **plan** que la séance jouera, qui se compose à
 * partir de ce rythme. Les demander séparément relisait toute la table des états une seconde fois
 * pour n'en tirer qu'une phrase d'explication.
 *
 * C'est aussi la seule pièce qui **écrive les réglages** à la lecture — le niveau franchi, le
 * rythme arrêté, les nouveautés du jour —, et elle ne le fait qu'une fois par journée : voir
 * [openDay].
 *
 * Ce qu'elle ne fait pas : mesurer l'avancement (voir [ProgressionRepository]), enregistrer une
 * réponse (voir [ReviewRecorder]), composer un HSK blanc (voir [ExamRepository]).
 */
class LearningRepository(
    private val catalog: CatalogDao,
    private val progress: ProgressDao,
    private val settingsRepository: SettingsRepository,
    private val progression: ProgressionRepository,
    /**
     * Où se fait le recoupement des deux bases.
     *
     * Injecté plutôt que nommé sur place, pour une raison qui n'est pas de goût : `Dispatchers
     * .Default` échappe à l'ordonnanceur des tests de coroutines, si bien qu'une composition de
     * journée n'y était jamais finie au moment où l'on regardait son résultat. Aucun test de la
     * séance ne pouvait exister tant que ce fil-là n'était pas tenu.
     */
    private val computation: CoroutineDispatcher = Dispatchers.Default
) {

    /**
     * L'écart entre ce que l'objectif demande et ce que le rythme mesuré tient, ou `null` si
     * aucun objectif n'a été fixé.
     *
     * S'appuie sur [paceSnapshot] et non sur [openDay] : l'accueil et les réglages lisent les
     * réglages en flux, et une écriture déclenchée par cette lecture se rappellerait sans fin.
     * C'est le même soin que prend déjà [paceSnapshot] lui-même.
     */
    suspend fun goalOutlook(settings: UserSettings, now: Instant): GoalOutlook? =
        outlookOf(settings, paceSnapshot(settings, now).charPace, now)

    private suspend fun outlookOf(settings: UserSettings, pace: Int, now: Instant): GoalOutlook? {
        if (settings.goalLevel <= 0 || settings.goalEpochDay <= 0) return null
        return GoalPlanner.outlook(
            workload = progression.goalWorkload(settings.goalLevel),
            goalLevel = settings.goalLevel,
            goalEpochDay = settings.goalEpochDay,
            today = today(now),
            sessionMinutes = settings.sessionMinutes,
            intensity = settings.intensity,
            pace = pace
        )
    }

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
     * fait donc une fois, et en un seul endroit : [openDay].
     */
    private suspend fun currentLevel(settings: UserSettings): Int {
        var level = settings.targetLevel.coerceIn(LevelProgression.FIRST_LEVEL, LevelProgression.LAST_LEVEL)
        // Le niveau visé plafonne la montée : un objectif atteint ne doit pas ouvrir le niveau
        // suivant de lui-même, sinon le HSK blanc arriverait après coup, sur un programme déjà
        // reparti. Sans objectif, le parcours va jusqu'au HSK 6 comme avant.
        val ceiling = settings.goalLevel.takeIf { it > 0 } ?: LevelProgression.LAST_LEVEL
        while (true) {
            val next = LevelProgression.next(progression.levelStatus(level, settings.goalLevel), ceiling)
            if (next == level) break
            level = next
        }
        return level
    }

    /**
     * Les rythmes du jour et leurs raisons, **sans rien enregistrer**.
     *
     * L'écran des réglages ne peut pas passer par [openDay] : il lit les réglages en flux, et une
     * écriture déclenchée par cette lecture se rappellerait elle-même sans fin. C'est le même
     * soin que prend déjà `SettingsViewModel` pour le niveau. Ce que cet écran montre est donc un
     * constat ; l'arrêt du jour, lui, se fait à l'ouverture de la séance ou de l'accueil.
     */
    suspend fun paceSnapshot(settings: UserSettings, now: Instant): PaceExplanation =
        computeDay(settings, now, progress.listStates(), progression.pendingVerification()).explanation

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
        //
        // Chaque nature est rapportée à la part de séance qui lui revient : les phrases n'ont que
        // la leur (voir [DailySessionPlanner.SENTENCE_SHARE]). Rapportées à la séance entière,
        // elles pouvaient en occuper la moitié avant que leur rythme ne cesse de monter.
        fun signalsFor(types: Set<ItemType>, share: Float = 1f): PaceSignals {
            val names = types.mapTo(mutableSetOf()) { it.name }
            val dueSeconds = PaceSignals.dueSecondsOf(
                stateRows.asSequence()
                    .filter { it.itemType in names }
                    .filter { it.dueEpochMillis <= dayEndMillis }
                    .filter { it.level <= level }
                    .filterNot { it.itemId in pendingVerification }
                    .map { it.toDomain() }
            )
            val rows = names.mapNotNull { outcomes[it] }
            return PaceSignals(
                dueSeconds = dueSeconds,
                budgetSeconds = (settings.sessionMinutes * 60 * share).toInt(),
                reviews = rows.sumOf { it.total },
                successes = rows.sumOf { it.successes }
            )
        }

        // Le rythme des caractères se juge sur les caractères **et** les mots réunis : c'est lui
        // qui commande les deux, le vocabulaire s'en déduisant. Un vocabulaire qui déborde est
        // donc une raison de ralentir les caractères — c'est bien eux qui l'ont fait déborder.
        val charDecision = decide(settings.charPace, signalsFor(setOf(ItemType.CHARACTER, ItemType.WORD)), settings, firstResolutionToday)
        val sentenceDecision = if (!settings.sentencesEnabled) null
        else decide(settings.sentencePace, signalsFor(setOf(ItemType.SENTENCE), DailySessionPlanner.SENTENCE_SHARE), settings, firstResolutionToday)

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
                wordsPerDay = progression.wordsPerDay(level, resolved.charPace, resolved.goalLevel),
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

    suspend fun openDay(settings: UserSettings, now: Instant): DayPlan = withContext(computation) {
        val stateRows = progress.listStates()
        val states = stillInCatalogue(stateRows.map { it.toDomain() })
        val claims = progress.activeClaimsOnce()

        // Une déclaration reste à vérifier tant qu'aucune carte de vérification ne l'a testée.
        val alreadyVerified = progress.verifiedCharIds().toSet()
        val dueByChar = stateRows
            .filter { it.skill == Skill.RECOGNITION.name && it.itemType == ItemType.CHARACTER.name }
            .associate { it.itemId to Instant.ofEpochMilli(it.dueEpochMillis) }

        val pending = claims.map { it.charId }.filter { it !in alreadyVerified }
        // Le niveau et les rythmes sont arrêtés ici, sur les états déjà lus ; ils ne sont
        // enregistrés qu'en fin de passe, avec les nouveautés du jour.
        val day = computeDay(settings, now, stateRows, pending.toSet())
        val level = day.level
        // Jusqu'où le standard sera-t-il suivi : c'est l'objectif qui le dit, et c'est ce qui
        // décide, caractère par caractère, si le programme en demande le tracé (voir [HskDemand]).
        val horizon = HskDemand.horizon(day.settings.goalLevel)
        // Un triage relancé niveau après niveau peut laisser plus de mille déclarations en
        // attente : au-delà de 999 variables, SQLite refuse la requête jusqu'à Android 11.
        val refById = pending.chunked(BOUND_VARIABLES).flatMap { catalog.refsFor(it) }.associateBy { it.id }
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
        val reteachable = reteachable(states, endOfToday(now), answeredToday, horizon)

        // Les mots et les phrases à introduire sont arrêtés pour la journée, à sa première
        // ouverture : ce qui s'acquiert en révisant ne doit pas faire surgir un mot neuf en tête
        // de la séance qu'on reprend (voir [DayDiscovery]). Ce qui en a été joué en sort.
        val today = today(now)
        val discoveryKey = "$level/$horizon/${pace.wordsPerDay}/${pace.sentencePace}"
        val stored = settings.dayDiscovery
        val frozen = stored.epochDay == today && stored.key == discoveryKey
        val newWords = if (frozen) wordsStillToDiscover(stored.words, answeredToday, horizon)
        else nextNewWords(level, horizon, seenWords, producedWords, pace.wordsPerDay, writtenChars, acquiredChars)
        val newSentences = if (frozen) sentencesStillToDiscover(stored.sentences, answeredToday)
        else nextNewSentences(level, seenSentences, pace.sentencePace, acquiredChars, validatedWords)

        // La seule écriture de réglages de la passe : le niveau, le rythme et les nouveautés du
        // jour, une fois par journée. Le rythme n'est recalculé qu'une fois par jour — sans cette
        // ancre il changerait au milieu d'une séance, le retard fondant à mesure qu'on révise, et
        // « un cran par jour » vaudrait un cran par ouverture de l'application. Les nouveautés se
        // retiennent au même moment, ou dans la journée si un réglage vient de les périmer.
        val firstToday = today > settings.paceUpdatedEpochDay
        val settled = if (!frozen && (firstToday || stored.epochDay == today)) day.settings.copy(
            dayDiscovery = DayDiscovery(today, discoveryKey, newWords.map { it.id }, newSentences.map { it.id })
        ) else day.settings
        // Seuls ces champs-là s'écrivent, sur la valeur du moment : réécrire la copie lue en début
        // de passe annulait tout réglage changé pendant le calcul de la journée.
        if (settled != settings) settingsRepository.edit {
            it.copy(
                targetLevel = settled.targetLevel,
                charPace = settled.charPace,
                sentencePace = settled.sentencePace,
                paceUpdatedEpochDay = settled.paceUpdatedEpochDay,
                dayDiscovery = settled.dayDiscovery
            )
        }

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
            neverSeenWords = newWords,
            neverSeenSentences = newSentences,
            introducedToday = playedToday.countIntroduced(ItemType.CHARACTER),
            introducedWordsToday = playedToday.countIntroduced(ItemType.WORD),
            introducedSentencesToday = playedToday.countIntroduced(ItemType.SENTENCE),
            playedToday = playedToday,
            practicedToday = practicedToday(startOfToday(now)),
            teachingSizes = reteachable.sizes,
            lastMissed = reteachable.missed
        ))
    }

    /**
     * Ce que la séance doit savoir des quelques objets qu'elle pourrait reprendre depuis le début.
     *
     * @property sizes le nombre de traits ou de cases, dont dépend le prix de la carte.
     * @property missed ceux dont la dernière réponse était fausse, seuls à reprendre réellement.
     */
    private data class Reteachable(
        val sizes: Map<String, Int>,
        val missed: Set<Pair<String, Skill>>
    )

    /**
     * Les quelques objets que la séance pourrait ré-enseigner, chiffrés et datés de leur dernière
     * réponse.
     *
     * Un ré-enseignement se paie au prix d'une découverte, qui dépend du nombre de traits ou de
     * cases — une mesure du catalogue, absente des états de progression. On ne relève donc que les
     * objets qui résistent encore, les plus fragiles d'abord, et un peu au-delà du plafond de la
     * séance : les suivants ne seront de toute façon pas repris aujourd'hui.
     *
     * La dernière réponse de ces mêmes objets est lue dans la foulée, et sur eux seuls : c'est
     * elle qui distingue « il rechute encore » de « il vient d'être repris avec succès », que la
     * stabilité seule ne sait pas dire (voir [LearningState.needsReteaching]).
     */
    private suspend fun reteachable(
        states: List<LearningState>,
        dayEnd: Instant,
        answeredToday: Set<String>,
        horizon: Int
    ): Reteachable {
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
        if (candidates.isEmpty()) return Reteachable(emptyMap(), emptySet())
        val charIds = candidates.filter { it.itemType == ItemType.CHARACTER }.map { it.itemId }
        val wordIds = candidates.filter { it.itemType == ItemType.WORD }.map { it.itemId }
        val sizes = buildMap {
            if (charIds.isNotEmpty()) catalog.refsFor(charIds).forEach { put(it.id, it.strokeCount) }
            if (wordIds.isNotEmpty()) catalog.wordRefsFor(wordIds, horizon).forEach { put(it.id, it.charCount) }
        }
        val missed = progress.lastMissedIn(candidates.map { it.itemId })
            .mapTo(mutableSetOf()) { it.itemId to Skill.valueOf(it.skill) }
        return Reteachable(sizes, missed)
    }

    /**
     * Les états dont l'objet existe encore, les phrases disparues du catalogue en moins.
     *
     * Le corpus de phrases est refait depuis Tatoeba et peut en perdre : le jour où l'on a retiré
     * celles qui y figuraient deux fois à la ponctuation près, quatre-vingts ont quitté la base.
     * Un état resté derrière ne se contente pas d'être inutile — il est dû, donc la séance le
     * planifie chaque jour, la carte ne peut pas s'afficher faute de phrase, elle est sautée sans
     * être enregistrée, et son prix reste pourtant déduit du budget du jour. Une poignée d'états
     * fantômes suffirait à raccourcir la séance tous les matins sans que rien ne l'explique.
     *
     * Seules les phrases sont vérifiées : caractères et mots viennent des listes officielles, qui
     * ne perdent pas d'entrées. Rien n'est effacé non plus — un corpus qui la retrouve rend la
     * carte avec son historique.
     */
    private suspend fun stillInCatalogue(states: List<LearningState>): List<LearningState> {
        val ids = states.filter { it.itemType == ItemType.SENTENCE }.map { it.itemId }.distinct()
        if (ids.isEmpty()) return states
        // Par paquets : SQLite borne le nombre de variables liées d'une requête, et le corpus
        // travaillé peut compter des milliers de phrases.
        val known = ids.chunked(BOUND_VARIABLES).flatMapTo(mutableSetOf()) { catalog.sentenceIdsIn(it) }
        if (known.size == ids.size) return states
        return states.filterNot { it.itemType == ItemType.SENTENCE && it.itemId !in known }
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
        // Par paquets, comme partout où une liste part au catalogue : une journée de rattrapage
        // peut ré-enseigner beaucoup, et Android 11 et avant refusent plus de 999 paramètres.
        val sizes = buildMap<String, Int> {
            charIds.chunked(BOUND_VARIABLES).forEach { chunk ->
                catalog.refsFor(chunk).forEach { put(it.id, it.strokeCount) }
            }
            wordIds.chunked(BOUND_VARIABLES).forEach { chunk ->
                catalog.wordRefsFor(chunk, horizon).forEach { put(it.id, it.charCount) }
            }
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
     * Les mots que la journée s'est donnés ce matin et qu'elle n'a pas encore joués, dans l'ordre
     * retenu. Le catalogue n'est relu que pour leur taille et leur nature, qui dépendent de
     * l'horizon — lequel fait partie de la clé, donc n'a pas bougé depuis.
     */
    private suspend fun wordsStillToDiscover(
        ids: List<String>,
        answeredToday: Set<String>,
        horizon: Int
    ): List<WordRef> {
        val open = ids.filterNot { it in answeredToday }
        if (open.isEmpty()) return emptyList()
        val byId = catalog.wordRefsFor(open, horizon).associateBy { it.id }
        return open.mapNotNull { byId[it]?.toDomain() }
    }

    /** Le pendant de [wordsStillToDiscover] pour les phrases : quelques-unes, relues une à une. */
    private suspend fun sentencesStillToDiscover(
        ids: List<String>,
        answeredToday: Set<String>
    ): List<SentenceRef> = ids.filterNot { it in answeredToday }
        .mapNotNull { id -> catalog.sentenceDetail(id)?.let { SentenceRef(it.id, it.level) } }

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
                // Cent phrases longues de HSK 6 mobilisent déjà près de sept cents mots distincts :
                // par paquets, pour ne jamais approcher les 999 paramètres d'Android 11 et avant.
                val charsByWord = wordIds.chunked(BOUND_VARIABLES)
                    .flatMap { catalog.componentsOf(it) }
                    .groupBy({ it.vocabId }, { it.charId })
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

/**
 * Ce qu'une requête `IN (…)` accepte de variables sans risque, minSdk 26 compris : SQLite en
 * refuse plus de 999 avant sa version 3.32, celle d'Android 11 et des précédents.
 */
internal const val BOUND_VARIABLES = 500
