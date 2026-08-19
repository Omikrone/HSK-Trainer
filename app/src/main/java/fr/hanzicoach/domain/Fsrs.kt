package fr.hanzicoach.domain

import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

/** FSRS-6 using the official 21 default parameters. State is isolated per item and skill. */
class FsrsScheduler(private val parameters: DoubleArray = DEFAULT_PARAMETERS) {
    fun review(state: LearningState, rating: Rating, now: Instant, retention: Double = .9): LearningState {
        require(retention in .7..0.99)
        val grade = when (rating) { Rating.AGAIN -> 1; Rating.HARD -> 2; Rating.GOOD -> 3; Rating.EASY -> 4 }
        val firstReview = state.lastReviewAt == null || state.stabilityDays <= 0.0
        val elapsedDays = state.lastReviewAt?.let { max(0.0, (now.epochSecond - it.epochSecond) / 86_400.0) } ?: 0.0
        val retrievability = if (firstReview) 0.0 else forgettingCurve(elapsedDays, state.stabilityDays)
        val difficulty = if (firstReview) initialDifficulty(grade) else nextDifficulty(state.difficulty, grade)
        val stability = when {
            firstReview -> parameters[grade - 1]
            elapsedDays < 1.0 -> shortTermStability(state.stabilityDays, grade)
            rating == Rating.AGAIN -> forgetStability(difficulty, state.stabilityDays, retrievability)
            else -> recallStability(difficulty, state.stabilityDays, retrievability, grade)
        }
        val interval = nextInterval(stability.coerceAtLeast(0.01), retention)
        return state.copy(stabilityDays = stability, difficulty = difficulty,
            dueAt = now.plus(interval, ChronoUnit.DAYS),
            lapses = state.lapses + if (rating == Rating.AGAIN) 1 else 0, lastReviewAt = now)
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
        if (grade >= 2) increase = max(increase, 1.0)
        return max(0.01, stability * increase)
    }
    private fun forgetStability(difficulty: Double, stability: Double, retrievability: Double): Double {
        val longTerm = parameters[11] * difficulty.pow(-parameters[12]) * ((stability + 1).pow(parameters[13]) - 1) * exp((1 - retrievability) * parameters[14])
        val shortTerm = stability / exp(parameters[17] * parameters[18])
        return max(0.01, min(longTerm, shortTerm))
    }
    private fun recallStability(difficulty: Double, stability: Double, retrievability: Double, grade: Int): Double {
        val hardPenalty = if (grade == 2) parameters[15] else 1.0
        return max(0.01, stability * (1 + exp(parameters[8]) * (11 - difficulty) * stability.pow(-parameters[9]) * (exp((1 - retrievability) * parameters[10]) - 1) * hardPenalty))
    }
    private fun nextInterval(stability: Double, retention: Double) = ((stability / factor) * (retention.pow(1.0 / decay) - 1)).roundToLong().coerceIn(1, 36_500)

    companion object {
        val DEFAULT_PARAMETERS = doubleArrayOf(0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666, 0.796, 1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542)
    }
}
