package fr.hanzicoach.domain

import java.time.Instant

enum class Skill { CHARACTER_WRITING, CHARACTER_RECOGNITION, VOCAB_MEANING, VOCAB_PINYIN, VOCAB_CONTEXT }
enum class Rating { AGAIN, HARD, GOOD }
enum class SelectionOrigin { DUE, DIFFICULT, NEW }

data class LearningItem(
    val id: String,
    val level: Int,
    val kind: Kind,
    val components: List<String> = emptyList(),
    val hasVerifiedContext: Boolean = false
) { enum class Kind { CHARACTER, VOCABULARY } }

data class LearningState(
    val itemId: String,
    val skill: Skill,
    val stabilityDays: Double = 0.0,
    val difficulty: Double = 5.0,
    val dueAt: Instant = Instant.EPOCH,
    val lapses: Int = 0,
    val lastReviewAt: Instant? = null
) {
    fun recallProbability(now: Instant): Double {
        if (lastReviewAt == null || stabilityDays <= 0.0) return 0.0
        val elapsed = (now.epochSecond - lastReviewAt.epochSecond).coerceAtLeast(0) / 86_400.0
        val decay = -FsrsScheduler.DEFAULT_PARAMETERS[20]
        val factor = Math.pow(0.9, 1.0 / decay) - 1.0
        return Math.pow(1.0 + factor * elapsed / stabilityDays, decay)
    }
}

data class SessionQuestion(val item: LearningItem, val skill: Skill, val origin: SelectionOrigin, val estimatedSeconds: Int = 45)
data class SessionPlan(val targetMinutes: Int, val questions: List<SessionQuestion>)
