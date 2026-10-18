package fr.hanzicoach.data

import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.catalog.CharacterRefRow
import fr.hanzicoach.data.catalog.WordRefRow
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.domain.*
import kotlin.math.roundToInt

/**
 * Où en est l'apprentissage, et ce qu'il reste à faire.
 *
 * Deux questions, et rien d'autre : « ce niveau est-il acquis ? » et « combien de travail
 * l'objectif représente-t-il ? ». Les deux se répondent en croisant le contenu d'un niveau — qui
 * vit dans le catalogue — avec les états de progression, ce que SQLite ne sait pas faire, les
 * deux bases étant séparées. Le recoupement se fait donc ici, mais sur des volumes délibérément
 * petits : les états, jamais le catalogue entier.
 *
 * Ces mesures ne décident de rien. Elles servent au régulateur de rythme, au passage de niveau et
 * à l'écran d'accueil, qui en tirent chacun leurs conclusions.
 */
class ProgressionRepository(
    private val catalog: CatalogDao,
    private val progress: ProgressDao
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

    /**
     * Les comptes se font par lots : les mots à reconnaître d'un niveau dépassent le millier au
     * HSK 5 et 6, et SQLite refuse plus de 999 variables jusqu'à Android 11 — la grille de ces
     * niveaux, ou l'objectif HSK 6 à l'installation, plantaient l'application. Les identifiants
     * étant distincts, la somme des lots est le compte entier.
     */
    private suspend fun countValidated(ids: List<String>, skills: Set<Skill>): Int =
        ids.chunked(BOUND_VARIABLES).sumOf { chunk ->
            progress.countValidatedIn(chunk, skills.map { it.name }, LearningState.VALIDATED_STABILITY_DAYS)
        }

    private suspend fun countStarted(ids: List<String>, skills: Set<Skill>): Int =
        ids.chunked(BOUND_VARIABLES).sumOf { progress.countStartedIn(it, skills.map { skill -> skill.name }) }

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
     * Les caractères déclarés au triage et pas encore confirmés.
     *
     * Leurs états sont amorcés échus, si bien qu'ils compteraient dans le retard alors que la
     * séance ne les propose pas encore en révision : le rythme se serait effondré au lendemain
     * d'un triage un peu généreux, pour un retard qui n'existe pas.
     */
    internal suspend fun pendingVerification(): Set<String> {
        val verified = progress.verifiedCharIds().toSet()
        return progress.activeClaimsOnce().asSequence()
            .map { it.charId }
            .filterNot { it in verified }
            .toSet()
    }

    private companion object {
        /**
         * Ce qu'on prend pour un caractère et un mot « moyens » si le catalogue ne répond pas.
         *
         * Le cas ne se produit qu'avec un catalogue amputé, mais il ne doit pas empêcher de
         * calculer une durée de séance : sans repli, un objectif fixé sur un catalogue vide
         * renvoyait une charge nulle, donc cinq minutes par jour pour apprendre le HSK 6.
         */
        const val DEFAULT_STROKES = 8
        const val DEFAULT_WORD_CHARS = 2
    }
}
