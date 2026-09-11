package fr.hanzicoach.domain

import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * L'échafaudage commun aux tests du planificateur.
 *
 * Une classe de base plutôt qu'un fichier recopié : ces fabriques décrivent le vocabulaire dans
 * lequel toutes ces suites sont écrites — un caractère candidat, un état échu, une carte déjà
 * jouée — et les laisser diverger d'un fichier à l'autre ferait dire deux choses différentes au
 * même mot.
 */
abstract class PlannerFixture {

    protected val now: Instant = Instant.parse("2027-03-01T08:00:00Z")

    /** La fin de la journée dont [now] est le matin : l'horizon sur lequel la séance se compose. */
    protected val endOfDay: Instant = Instant.parse("2027-03-01T23:59:59Z")
    protected val budget = 15 * 60
    protected val planner = DailySessionPlanner()

    /**
     * Un caractère candidat. `writeLevel` vaut son niveau par défaut : le standard en demande donc
     * le tracé, ce qui est le cas ordinaire à partir du HSK 3 — et ce qu'était tout caractère
     * avant que l'application ne distingue les deux listes officielles.
     */
    protected fun ref(index: Int, level: Int = 1, strokes: Int = 6, writeLevel: Int? = level) =
        CharacterRef(
            id = "char-$index", level = level, writeLevel = writeLevel, introOrder = index,
            strokeCount = strokes
        )

    protected fun word(index: Int, level: Int = 1, chars: Int = 2, written: Boolean = true) =
        WordRef(id = "vocab-$index", level = level, charCount = chars, written = written)

    protected fun sentence(index: Int, level: Int = 1) =
        SentenceRef(id = "sent-$index", level = level)

    protected fun input(
        states: List<LearningState> = emptyList(),
        claims: List<ClaimedCharacter> = emptyList(),
        neverSeen: List<CharacterRef> = emptyList(),
        neverSeenWords: List<WordRef> = emptyList(),
        neverSeenSentences: List<SentenceRef> = emptyList(),
        introducedToday: Int = 0,
        introducedWordsToday: Int = 0,
        introducedSentencesToday: Int = 0,
        newCharsPerDay: Int = 5,
        newWordsPerDay: Int = 0,
        newSentencesPerDay: Int = 0,
        targetLevel: Int = 3,
        goalLevel: Int = LevelProgression.LAST_LEVEL,
        budgetSeconds: Int = budget,
        playedToday: List<PlayedCard> = emptyList(),
        practicedToday: Map<Pair<String, Skill>, Int> = emptyMap(),
        teachingSizes: Map<String, Int> = emptyMap(),
        /**
         * Nul — le cas courant — signifie « tout ce qui rechute vient d'être raté », qui est la
         * façon ordinaire d'en arriver là : c'est un échec qui fait franchir le seuil de rechutes.
         * Les tests qui s'intéressent à la reprise réussie le disent explicitement.
         */
        lastMissed: Set<Pair<String, Skill>>? = null,
        dayEnd: Instant = endOfDay
    ) = PlannerInput(
        now = now, dayEnd = dayEnd, budgetSeconds = budgetSeconds, newCharsPerDay = newCharsPerDay,
        newWordsPerDay = newWordsPerDay, newSentencesPerDay = newSentencesPerDay,
        targetLevel = targetLevel, goalLevel = goalLevel,
        states = states, unverifiedClaims = claims, neverSeen = neverSeen,
        neverSeenWords = neverSeenWords, neverSeenSentences = neverSeenSentences,
        introducedToday = introducedToday, introducedWordsToday = introducedWordsToday,
        introducedSentencesToday = introducedSentencesToday,
        playedToday = playedToday,
        practicedToday = practicedToday,
        teachingSizes = teachingSizes,
        lastMissed = lastMissed
            ?: states.filter { it.resists }.mapTo(mutableSetOf()) { it.itemId to it.skill }
    )

    /** Une carte déjà jouée aujourd'hui : par défaut la révision d'un caractère. */
    protected fun played(
        id: String,
        skill: Skill = Skill.WRITING,
        phase: Phase = Phase.REVIEW,
        itemType: ItemType = ItemType.CHARACTER,
        size: Int = 6
    ) = PlayedCard(itemId = id, itemType = itemType, skill = skill, phase = phase, size = size)

    protected fun dueSentenceState(index: Int, stability: Double = 2.0, level: Int = 1) =
        LearningState(
            itemId = "sent-$index", skill = Skill.CLOZE, itemType = ItemType.SENTENCE,
            level = level, stabilityDays = stability,
            dueAt = now.minus(1, ChronoUnit.HOURS), lastReviewAt = now.minus(3, ChronoUnit.DAYS)
        )

    protected fun dueWordState(index: Int, stability: Double = 2.0, level: Int = 1) =
        LearningState(
            itemId = "vocab-$index", skill = Skill.WORD_PRODUCTION, itemType = ItemType.WORD,
            level = level, stabilityDays = stability,
            dueAt = now.minus(1, ChronoUnit.HOURS), lastReviewAt = now.minus(3, ChronoUnit.DAYS)
        )

    /**
     * Un état qui rechute encore : plusieurs oublis, et une stabilité retombée sous le seuil de
     * validation. C'est la conjonction des deux qui compte — voir [LearningState.resists].
     */
    protected fun resistingState(
        index: Int,
        skill: Skill = Skill.WRITING,
        lapses: Int = LearningState.LAPSES_BEFORE_RETEACHING,
        stability: Double = .4,
        itemType: ItemType = ItemType.CHARACTER
    ) = LearningState(
        itemId = if (itemType == ItemType.WORD) "vocab-$index" else "char-$index",
        skill = skill, itemType = itemType, level = 1, stabilityDays = stability, difficulty = 8.0,
        dueAt = now.minus(1, ChronoUnit.HOURS), lastReviewAt = now.minus(3, ChronoUnit.DAYS),
        lapses = lapses
    )

    protected fun dueState(index: Int, skill: Skill = Skill.WRITING, stability: Double = 2.0, level: Int = 1) =
        LearningState(
            itemId = "char-$index", skill = skill, level = level, stabilityDays = stability,
            dueAt = now.minus(1, ChronoUnit.HOURS), lastReviewAt = now.minus(3, ChronoUnit.DAYS)
        )
}
