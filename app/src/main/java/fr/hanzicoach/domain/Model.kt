package fr.hanzicoach.domain

import java.time.Instant

/** Les trois compétences travaillées sur un caractère. */
enum class Skill { RECOGNITION, WRITING, TONE }

/** Phase de la séance quotidienne dont provient une carte. */
enum class Phase { VERIFICATION, DISCOVERY, REVIEW, RECOVERY }

/** Ce que l'utilisateur a déclaré au triage initial. */
enum class Claim { RECOGNISED, WRITTEN }

enum class Rating { AGAIN, HARD, GOOD, EASY }

/** État de mémorisation FSRS d'un couple (caractère, compétence). */
data class LearningState(
    val charId: String,
    val skill: Skill,
    val level: Int = 1,
    val stabilityDays: Double = 0.0,
    val difficulty: Double = 5.0,
    val dueAt: Instant = Instant.EPOCH,
    val lapses: Int = 0,
    val lastReviewAt: Instant? = null
) {
    /** Probabilité de se souvenir maintenant, selon la courbe d'oubli FSRS-6. */
    fun recallProbability(now: Instant): Double {
        if (lastReviewAt == null || stabilityDays <= 0.0) return 0.0
        val elapsed = (now.epochSecond - lastReviewAt.epochSecond).coerceAtLeast(0) / 86_400.0
        val decay = -FsrsScheduler.DEFAULT_PARAMETERS[20]
        val factor = Math.pow(0.9, 1.0 / decay) - 1.0
        return Math.pow(1.0 + factor * elapsed / stabilityDays, decay)
    }

    /** Seuil de « maîtrisé » retenu dans toute l'application : trois semaines de stabilité. */
    val isMastered: Boolean get() = stabilityDays >= MASTERED_STABILITY_DAYS

    companion object {
        const val MASTERED_STABILITY_DAYS = 21.0

        /**
         * Seuil de « validé », celui qui ouvre le niveau HSK suivant : le caractère a été
         * retrouvé au moins une fois sans échec. Un premier passage raté laisse une stabilité
         * de quelques heures, un premier passage réussi plus d'une journée — c'est exactement
         * ce que cette borne sépare.
         */
        const val VALIDATED_STABILITY_DAYS = 1.0
    }
}
