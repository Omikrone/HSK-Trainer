package fr.hanzicoach.data

import fr.hanzicoach.data.progress.AnswerTimeRow
import fr.hanzicoach.data.progress.ExamResultEntity
import fr.hanzicoach.data.progress.ItemSkillRow
import fr.hanzicoach.data.progress.KnowledgeClaimEntity
import fr.hanzicoach.data.progress.LearningStateEntity
import fr.hanzicoach.data.progress.MasteryRow
import fr.hanzicoach.data.progress.OutcomeRow
import fr.hanzicoach.data.progress.PlayedCardRow
import fr.hanzicoach.data.progress.PracticeCountRow
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.data.progress.ReviewEventEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * `progress.db` en mémoire.
 *
 * Il n'existe que pour une raison : `LearningRepository` et `BackupRepository` étaient hors
 * d'atteinte des tests, faute de pouvoir leur donner une base. Ce sont pourtant les deux pièces où
 * se décide ce que la séance propose et ce qu'une sauvegarde rend — la logique la plus dense de
 * l'application, et la seule qui n'était éprouvée nulle part.
 *
 * **Ce qu'il promet.** Chaque méthode reproduit la sémantique de la requête SQL qu'elle remplace,
 * y compris ses filtres : la révision libre écartée là où elle l'est, l'ordre d'insertion du
 * journal, la clé primaire (itemId, skill) des états. Là où le SQL ordonne, il ordonne pareil.
 *
 * **Ce qu'il ne promet pas.** Il ne prouve rien du SQL lui-même : une erreur dans une requête de
 * `ProgressDao` ne se verra pas ici. C'est le rôle d'un test instrumenté sur une vraie base, qui
 * reste à écrire — les deux se complètent, ils ne se remplacent pas.
 */
class FakeProgressDao(
    states: List<LearningStateEntity> = emptyList(),
    events: List<ReviewEventEntity> = emptyList(),
    claims: List<KnowledgeClaimEntity> = emptyList(),
    exams: List<ExamResultEntity> = emptyList()
) : ProgressDao {

    /** Clé primaire des états : (itemId, skill), comme la table. */
    private val states = LinkedHashMap<Pair<String, String>, LearningStateEntity>()

    /** Le journal, dans son ordre d'insertion : c'est l'ordre de `id`, dont le SQL dépend. */
    private val events = mutableListOf<ReviewEventEntity>()
    private val claims = LinkedHashMap<String, KnowledgeClaimEntity>()
    private val exams = mutableListOf<ExamResultEntity>()

    /** Les écritures, dans l'ordre, pour les tests qui vérifient ce qui a été fait et non l'état. */
    val writes = mutableListOf<String>()

    private val revision = MutableStateFlow(0)

    init {
        states.forEach { this.states[it.itemId to it.skill] = it }
        this.events += events
        claims.forEach { this.claims[it.charId] = it }
        this.exams += exams
    }

    private fun changed() { revision.value++ }

    private fun <T> watch(read: () -> T): Flow<T> = revision.map { read() }

    // --- Lectures d'états --------------------------------------------------------------------

    override suspend fun listStates(): List<LearningStateEntity> = states.values.toList()

    override suspend fun statesFor(itemId: String): List<LearningStateEntity> =
        states.values.filter { it.itemId == itemId }

    override suspend fun knownItemCount(): Int = states.values.map { it.itemId }.distinct().size

    override fun masteryForLevel(level: Int, itemType: String): Flow<List<MasteryRow>> = watch {
        states.values.filter { it.level == level && it.itemType == itemType }.map { state ->
            // La dernière réponse hors révision libre, ou aucune : on tient alors la dernière
            // pour juste, comme le `COALESCE(…, 1)` de la requête.
            val last = events.lastOrNull {
                it.itemId == state.itemId && it.skill == state.skill && it.phase != "PRACTICE"
            }
            MasteryRow(
                itemId = state.itemId,
                skill = state.skill,
                stabilityDays = state.stabilityDays,
                lapses = state.lapses,
                dueEpochMillis = state.dueEpochMillis,
                lastMissed = last != null && !last.success
            )
        }
    }

    override suspend fun masteryAll(itemType: String): List<MasteryRow> =
        states.values.filter { it.itemType == itemType }.map { state ->
            val last = events.lastOrNull {
                it.itemId == state.itemId && it.skill == state.skill && it.phase != "PRACTICE"
            }
            MasteryRow(
                itemId = state.itemId,
                skill = state.skill,
                stabilityDays = state.stabilityDays,
                lapses = state.lapses,
                dueEpochMillis = state.dueEpochMillis,
                lastMissed = last != null && !last.success
            )
        }

    override suspend fun masteryFor(itemId: String): List<MasteryRow> =
        states.values.filter { it.itemId == itemId }.map { state ->
            val last = events.lastOrNull {
                it.itemId == state.itemId && it.skill == state.skill && it.phase != "PRACTICE"
            }
            MasteryRow(
                itemId = state.itemId,
                skill = state.skill,
                stabilityDays = state.stabilityDays,
                lapses = state.lapses,
                dueEpochMillis = state.dueEpochMillis,
                lastMissed = last != null && !last.success
            )
        }

    override suspend fun countValidatedIn(
        ids: List<String>, skills: List<String>, minStability: Double
    ): Int = states.values
        .filter { it.itemId in ids && it.skill in skills && it.stabilityDays >= minStability }
        .filter { state ->
            events.any {
                it.itemId == state.itemId && it.skill == state.skill &&
                    it.success && it.phase != "PRACTICE"
            }
        }
        .map { it.itemId }.distinct().size

    override suspend fun countStartedIn(ids: List<String>, skills: List<String>): Int =
        states.values.filter { it.itemId in ids && it.skill in skills }
            .map { it.itemId }.distinct().size

    // --- Lectures du journal -----------------------------------------------------------------

    override suspend fun listEvents(): List<ReviewEventEntity> = events.toList()

    override suspend fun answeredSince(dayStart: Long): Int =
        events.count { it.reviewedAt >= dayStart && it.phase != "PRACTICE" }

    override suspend fun answerTimesSince(since: Long): List<Long> =
        events.filter { it.reviewedAt >= since }.map { it.reviewedAt }

    override suspend fun answersSince(since: Long): List<AnswerTimeRow> =
        events.filter { it.reviewedAt >= since }.map { AnswerTimeRow(it.reviewedAt, it.durationMillis) }

    override suspend fun playedSince(dayStart: Long): List<PlayedCardRow> =
        events.filter { it.reviewedAt >= dayStart && it.phase != "PRACTICE" }
            .map { PlayedCardRow(it.itemId, it.itemType, it.skill, it.phase, it.success) }

    override suspend fun practicedSince(dayStart: Long): List<PracticeCountRow> =
        events.filter { it.reviewedAt >= dayStart && it.phase == "PRACTICE" }
            .groupBy { it.itemId to it.skill }
            .map { (key, rows) -> PracticeCountRow(key.first, key.second, rows.size) }

    override suspend fun outcomesSince(since: Long): List<OutcomeRow> =
        events.filter { it.reviewedAt >= since && it.phase in setOf("REVIEW", "RELEARNING") }
            .groupBy { it.itemType }
            .map { (type, rows) -> OutcomeRow(type, rows.size, rows.count { it.success }) }

    override suspend fun lastMissedIn(ids: List<String>): List<ItemSkillRow> =
        events.filter { it.itemId in ids && it.phase != "PRACTICE" }
            .groupBy { it.itemId to it.skill }
            .filterValues { !it.last().success }
            .map { (key, _) -> ItemSkillRow(key.first, key.second) }

    override suspend fun writtenCharIds(): List<String> =
        events.filter { it.skill == "WRITING" && it.itemType == "CHARACTER" }
            .map { it.itemId }.distinct()

    override suspend fun verifiedCharIds(): List<String> =
        events.filter { it.phase == "VERIFICATION" && it.itemType == "CHARACTER" }
            .map { it.itemId }.distinct()

    // --- Écritures ---------------------------------------------------------------------------

    override suspend fun save(state: LearningStateEntity) {
        writes += "save:${state.itemId}:${state.skill}"
        states[state.itemId to state.skill] = state
        changed()
    }

    override suspend fun saveAll(states: List<LearningStateEntity>) = states.forEach { save(it) }

    override suspend fun record(event: ReviewEventEntity) {
        writes += "record:${event.itemId}:${event.skill}:${event.phase}"
        events += event
        changed()
    }

    override suspend fun recordAll(events: List<ReviewEventEntity>) = events.forEach { record(it) }

    override suspend fun deleteState(itemId: String, skill: String) {
        writes += "deleteState:$itemId:$skill"
        states.remove(itemId to skill)
        changed()
    }

    override suspend fun clearStates() { states.clear(); changed() }
    override suspend fun clearEvents() { events.clear(); changed() }

    // --- Déclarations du triage ---------------------------------------------------------------

    override suspend fun claimAll(claims: List<KnowledgeClaimEntity>) {
        claims.forEach { this.claims[it.charId] = it }
        changed()
    }

    override fun activeClaims(): Flow<List<KnowledgeClaimEntity>> =
        watch { claims.values.filter { it.revokedAt == null } }

    override suspend fun activeClaimsOnce(): List<KnowledgeClaimEntity> =
        claims.values.filter { it.revokedAt == null }

    override suspend fun revokeClaim(charId: String, now: Long) {
        writes += "revokeClaim:$charId"
        claims[charId]?.let { claims[charId] = it.copy(revokedAt = now) }
        changed()
    }

    override suspend fun clearClaims() { claims.clear(); changed() }

    // --- HSK blancs ---------------------------------------------------------------------------

    override suspend fun recordExam(result: ExamResultEntity) { exams += result; changed() }
    override suspend fun recordExams(results: List<ExamResultEntity>) { exams += results; changed() }
    override suspend fun examResults(): List<ExamResultEntity> = exams.sortedByDescending { it.takenAt }
    override suspend fun clearExams() { exams.clear(); changed() }
}
