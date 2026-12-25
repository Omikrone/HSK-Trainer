package fr.hanzicoach.domain

import java.time.Instant
import java.time.ZoneId
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.random.Random

/** FSRS-6 using the official 21 default parameters. State is isolated per item and skill. */
class FsrsScheduler(private val parameters: DoubleArray = DEFAULT_PARAMETERS) {
    /**
     * @param zone le fuseau qui découpe les jours. Une révision est « du jour même » quand elle
     *   tombe dans la même journée d'étude que la précédente (de 4 h à 4 h, voir [StudyDay]),
     *   comme dans Anki, et non quand moins de vingt-quatre heures se sont écoulées : la séance
     *   sert dès le matin ce qui est dû avant le soir, si bien qu'une carte réussie la veille à
     *   20 h et revue à 8 h passait pour revue deux fois le même jour. Une carte à un jour revue
     *   un peu plus tôt chaque matin ne dépassait alors jamais un jour de stabilité, et ne se
     *   validait jamais. À l'inverse, une carte revue à 23 h puis à 0 h 30 l'est bien le même
     *   soir.
     */
    fun review(
        state: LearningState,
        rating: Rating,
        now: Instant,
        retention: Double = .9,
        zone: ZoneId = ZoneId.systemDefault()
    ): LearningState {
        require(retention in .7..0.99)
        val grade = when (rating) { Rating.AGAIN -> 1; Rating.HARD -> 2; Rating.GOOD -> 3; Rating.EASY -> 4 }
        val firstReview = state.lastReviewAt == null || state.stabilityDays <= 0.0
        val elapsedDays = state.lastReviewAt?.let { max(0.0, (now.epochSecond - it.epochSecond) / 86_400.0) } ?: 0.0
        val retrievability = if (firstReview) 0.0 else forgettingCurve(elapsedDays, state.stabilityDays)
        val sameDay = state.lastReviewAt?.let { StudyDay.of(it, zone) } == StudyDay.of(now, zone)
        val difficulty = if (firstReview) initialDifficulty(grade) else nextDifficulty(state.difficulty, grade)
        // La nouvelle stabilité se calcule sur la difficulté d'avant la réponse, comme dans FSRS-6 :
        // celle d'après, déjà relevée par un HARD ou un AGAIN, raccourcissait l'intervalle deux fois.
        val stability = when {
            firstReview -> parameters[grade - 1]
            sameDay -> shortTermStability(state.stabilityDays, grade)
            rating == Rating.AGAIN -> forgetStability(state.difficulty, state.stabilityDays, retrievability)
            else -> recallStability(state.difficulty, state.stabilityDays, retrievability, grade)
        }
        val interval = nextInterval(stability.coerceAtLeast(0.01), retention)
        return state.copy(stabilityDays = stability, difficulty = difficulty,
            dueAt = now.plusSeconds(spreadSeconds(interval, state, now)),
            lapses = state.lapses + if (rating == Rating.AGAIN) 1 else 0, lastReviewAt = now)
    }

    /**
     * L'intervalle en secondes, déplacé d'au plus [SPREAD] dans un sens ou dans l'autre : sans cet
     * aléa, les cartes apprises ensemble reviennent ensemble, et les séances gonflent par vagues.
     * Il porte sur l'heure de l'échéance et non sur un nombre entier de jours, que ±5 % ne
     * changeait pas sous dix jours : c'est la journée d'étude où tombe l'échéance qui décide de la
     * séance, si bien qu'une partie des cartes glisse d'un jour. Sous [SPREAD_FROM_DAYS], rien ne
     * bouge : l'écart n'y serait que de quelques heures, et une carte fragile revient au jour dit.
     * Le tirage tient à la carte et à l'instant de la réponse, pas à un hasard global : la même
     * réponse donne la même échéance, et deux cartes revues ensemble s'écartent.
     */
    private fun spreadSeconds(intervalDays: Long, state: LearningState, now: Instant): Long {
        val seconds = intervalDays * SECONDS_PER_DAY
        if (intervalDays < SPREAD_FROM_DAYS) return seconds
        val seed = (state.itemId.hashCode() * 31L + state.skill.name.hashCode()) * 31L + now.toEpochMilli()
        val shift = Random(seed).nextDouble(-SPREAD, SPREAD)
        return (seconds * (1 + shift)).roundToLong().coerceAtMost(MAX_INTERVAL_DAYS * SECONDS_PER_DAY)
    }

    private val decay get() = -parameters[20]
    private val factor get() = 0.9.pow(1.0 / decay) - 1.0
    private fun forgettingCurve(elapsed: Double, stability: Double) = (1.0 + factor * elapsed / stability).pow(decay)
    private fun initialDifficulty(grade: Int) = (parameters[4] - exp(parameters[5] * (grade - 1)) + 1).coerceIn(1.0, 10.0)
    private fun nextDifficulty(old: Double, grade: Int): Double {
        val delta = -parameters[6] * (grade - 3); val damped = (10.0 - old) * delta / 9.0
        return (parameters[7] * initialDifficulty(4) + (1 - parameters[7]) * (old + damped)).coerceIn(1.0, 10.0)
    }
    private fun shortTermStability(stability: Double, grade: Int): Double {
        var increase = exp(parameters[17] * (grade - 3 + parameters[18])) * stability.pow(-parameters[19])
        // Le plancher ne vaut que pour une réussite franche : un HARD le jour même peut, et doit,
        // faire baisser la stabilité.
        if (grade >= 3) increase = max(increase, 1.0)
        return max(0.01, stability * increase)
    }
    private fun forgetStability(difficulty: Double, stability: Double, retrievability: Double): Double {
        val longTerm = parameters[11] * difficulty.pow(-parameters[12]) * ((stability + 1).pow(parameters[13]) - 1) * exp((1 - retrievability) * parameters[14])
        val shortTerm = stability / exp(parameters[17] * parameters[18])
        return max(0.01, min(longTerm, shortTerm))
    }
    private fun recallStability(difficulty: Double, stability: Double, retrievability: Double, grade: Int): Double {
        val hardPenalty = if (grade == 2) parameters[15] else 1.0
        val easyBonus = if (grade == 4) parameters[16] else 1.0
        return max(0.01, stability * (1 + exp(parameters[8]) * (11 - difficulty) * stability.pow(-parameters[9]) * (exp((1 - retrievability) * parameters[10]) - 1) * hardPenalty * easyBonus))
    }
    private fun nextInterval(stability: Double, retention: Double) = ((stability / factor) * (retention.pow(1.0 / decay) - 1)).roundToLong().coerceIn(1, MAX_INTERVAL_DAYS)

    companion object {
        val DEFAULT_PARAMETERS = doubleArrayOf(0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666, 0.796, 1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542)
        /** L'étalement des échéances, en part de l'intervalle (voir `spreadSeconds`). */
        const val SPREAD = .05
        /** L'intervalle, en jours, à partir duquel l'échéance s'étale. */
        const val SPREAD_FROM_DAYS = 3L
        private const val MAX_INTERVAL_DAYS = 36_500L
        private const val SECONDS_PER_DAY = 86_400L
    }
}
