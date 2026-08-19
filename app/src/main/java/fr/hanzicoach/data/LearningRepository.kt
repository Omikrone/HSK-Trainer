package fr.hanzicoach.data

import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.catalog.CharacterRefRow
import fr.hanzicoach.data.progress.KnowledgeClaimEntity
import fr.hanzicoach.data.progress.LearningStateEntity
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.data.progress.ReviewEventEntity
import fr.hanzicoach.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

/**
 * Assemble les données des deux bases pour le planificateur, et enregistre les réponses.
 *
 * Les deux bases ne peuvent pas être jointes par SQLite : ce recoupement se fait donc ici, mais
 * sur des volumes délibérément petits — les états de progression, pas le catalogue entier.
 */
class LearningRepository(
    private val catalog: CatalogDao,
    private val progress: ProgressDao,
    private val settingsRepository: SettingsRepository,
    private val scheduler: FsrsScheduler = FsrsScheduler()
) {

    /**
     * Avancement du niveau demandé : combien de ses caractères sont validés, sur combien.
     * Le total vient du catalogue, le compte des états de progression.
     */
    suspend fun levelStatus(level: Int): LevelStatus = LevelStatus(
        level = level,
        validated = progress.countValidatedForLevel(level, LearningState.VALIDATED_STABILITY_DAYS),
        total = catalog.countForLevel(level)
    )

    /**
     * Niveau HSK travaillé aujourd'hui, avancé et enregistré si le précédent est terminé.
     *
     * La boucle vaut pour le cas — rare mais réel — où un triage exhaustif valide plusieurs
     * niveaux d'un coup : on ne s'arrête pas au premier palier franchi.
     */
    suspend fun currentLevel(settings: UserSettings): Int {
        var level = settings.targetLevel.coerceIn(LevelProgression.FIRST_LEVEL, LevelProgression.LAST_LEVEL)
        while (true) {
            val next = LevelProgression.next(levelStatus(level))
            if (next == level) break
            level = next
        }
        if (level != settings.targetLevel) settingsRepository.update(settings.copy(targetLevel = level))
        return level
    }

    suspend fun plannerInput(settings: UserSettings, now: Instant): PlannerInput = withContext(Dispatchers.Default) {
        val level = currentLevel(settings)
        val stateRows = progress.listStates()
        val states = stateRows.map { it.toDomain() }
        val claims = progress.activeClaimsOnce()

        // Une déclaration reste à vérifier tant qu'aucune carte de vérification ne l'a testée.
        val alreadyVerified = progress.verifiedCharIds().toSet()
        val dueByChar = stateRows
            .filter { it.skill == Skill.RECOGNITION.name }
            .associate { it.charId to Instant.ofEpochMilli(it.dueEpochMillis) }

        val pending = claims.map { it.charId }.filter { it !in alreadyVerified }
        val refById = (if (pending.isEmpty()) emptyList() else catalog.refsFor(pending)).associateBy { it.id }
        val unverified = claims.mapNotNull { claim ->
            val ref = refById[claim.charId] ?: return@mapNotNull null
            ClaimedCharacter(
                ref = ref.toDomain(),
                claim = Claim.valueOf(claim.claim),
                dueAt = dueByChar[claim.charId] ?: now
            )
        }

        val seen = stateRows.map { it.charId }.toSet() + claims.map { it.charId }.toSet()
        PlannerInput(
            now = now,
            budgetSeconds = settings.sessionMinutes * 60,
            newPerDay = settings.newPerDay,
            targetLevel = level,
            states = states,
            unverifiedClaims = unverified,
            neverSeen = nextNew(level, seen, settings.newPerDay),
            introducedToday = progress.introducedSince(startOfToday(now))
        )
    }

    /**
     * Les caractères jamais vus, dans l'ordre d'introduction. Parcouru par pages : les
     * caractères déjà connus sont dispersés dans le catalogue, donc un simple OFFSET ne suffit
     * pas — mais quelques pages de cent lignes suffisent à en trouver cinq.
     */
    private suspend fun nextNew(targetLevel: Int, seen: Set<String>, count: Int): List<CharacterRef> {
        if (count <= 0) return emptyList()
        val found = mutableListOf<CharacterRef>()
        var offset = 0
        while (found.size < count) {
            val page = catalog.refsByIntroOrder(targetLevel, PAGE, offset)
            if (page.isEmpty()) break
            page.asSequence()
                .filter { it.id !in seen }
                .take(count - found.size)
                .forEach { found += it.toDomain() }
            offset += PAGE
        }
        return found
    }

    /** Applique une note FSRS et journalise la réponse. */
    suspend fun record(card: Card, rating: Rating, attempt: Attempt, level: Int, retention: Double, now: Instant) {
        val existing = progress.statesFor(card.charId).firstOrNull { it.skill == card.skill.name }
        val current = existing?.toDomain() ?: LearningState(card.charId, card.skill, level)
        val next = scheduler.review(current, rating, now, retention)
        progress.save(next.toEntity())
        progress.record(
            ReviewEventEntity(
                charId = card.charId,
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
            progress.revokeClaim(card.charId, now.toEpochMilli())
            progress.deleteState(card.charId, Skill.RECOGNITION.name)
            progress.deleteState(card.charId, Skill.TONE.name)
        }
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
                charId = card.charId,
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

    /** Nombre de caractères déjà rencontrés, donc rejouables en révision libre. */
    suspend fun knownCharacterCount(): Int = progress.knownCharacterCount()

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

    private companion object { const val PAGE = 100 }
}

internal fun LearningStateEntity.toDomain() = LearningState(
    charId = charId,
    skill = Skill.valueOf(skill),
    level = level,
    stabilityDays = stabilityDays,
    difficulty = difficulty,
    dueAt = Instant.ofEpochMilli(dueEpochMillis),
    lapses = lapses,
    lastReviewAt = lastReviewEpochMillis?.let(Instant::ofEpochMilli)
)

internal fun LearningState.toEntity() = LearningStateEntity(
    charId = charId,
    skill = skill.name,
    level = level,
    stabilityDays = stabilityDays,
    difficulty = difficulty,
    dueEpochMillis = dueAt.toEpochMilli(),
    lapses = lapses,
    lastReviewEpochMillis = lastReviewAt?.toEpochMilli()
)

internal fun CharacterRefRow.toDomain() = CharacterRef(id, level, introOrder, strokeCount)
