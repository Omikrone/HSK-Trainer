package fr.hanzicoach.data

import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.progress.ExamResultEntity
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.domain.*
import java.time.Instant
import kotlin.random.Random
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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

/**
 * Les HSK blancs : les composer, les corriger, les relire.
 *
 * À part du reste, et pour la raison qui vaut déjà à ces résultats leur propre table : un examen
 * ne révise pas. Il ne décale aucune échéance, ne fait avancer aucun état, et ne doit peser sur
 * aucune des mesures qui règlent le rythme.
 */
class ExamRepository(
    private val catalog: CatalogDao,
    private val progress: ProgressDao,
    /** Voir [LearningRepository] : injecté pour que la composition soit observable en test. */
    private val computation: CoroutineDispatcher = Dispatchers.Default
) {

    /**
     * Compose un HSK blanc pour ce niveau.
     *
     * Le vivier est tiré large — bien plus que les trente questions posées — parce que le
     * composeur écarte beaucoup : une phrase dont aucune autre n'est disjointe ne peut pas
     * fournir de leurre, et une phrase à trou dont le niveau ne compte pas assez de mots de même
     * longueur non plus. Tirer trente phrases pour trente questions rendait des copies de dix.
     */
    suspend fun composeExam(level: Int, random: Random = Random.Default): ExamPaper =
        withContext(computation) {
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

    private companion object {
        /**
         * Taille des viviers d'un HSK blanc.
         *
         * Très au-dessus des trente questions posées : le composeur écarte toute phrase à
         * laquelle il ne trouve pas de leurre acceptable, et un vivier serré rendait des copies
         * incomplètes — dix questions au lieu de trente, sans que rien ne l'explique.
         */
        const val EXAM_SENTENCE_POOL = 400
        const val EXAM_WORD_POOL = 200
    }
}
