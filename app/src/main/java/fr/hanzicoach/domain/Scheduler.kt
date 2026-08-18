package fr.hanzicoach.domain

import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.max

/** Compact FSRS-inspired v6 state transition. State is isolated per item and skill. */
class FsrsScheduler {
    fun review(state: LearningState, rating: Rating, now: Instant, retention: Double = .9): LearningState {
        require(retention in .7..0.99)
        val retrievability = state.recallProbability(now)
        val difficulty = when (rating) {
            Rating.AGAIN -> (state.difficulty + .8).coerceAtMost(10.0)
            Rating.HARD -> (state.difficulty + .15).coerceAtMost(10.0)
            Rating.GOOD -> (state.difficulty - .2).coerceAtLeast(1.0)
        }
        val stability = when (rating) {
            Rating.AGAIN -> max(.2, state.stabilityDays * .25)
            Rating.HARD -> max(1.0, state.stabilityDays * (1.15 + .1 * retrievability))
            Rating.GOOD -> if (state.stabilityDays == 0.0) 2.5 else state.stabilityDays * (1.8 + .35 * (1 - retrievability))
        }
        val interval = max(1L, (stability * kotlin.math.ln(retention) / kotlin.math.ln(.9)).toLong())
        return state.copy(stabilityDays = stability, difficulty = difficulty,
            dueAt = now.plus(interval, ChronoUnit.DAYS),
            lapses = state.lapses + if (rating == Rating.AGAIN) 1 else 0, lastReviewAt = now)
    }
}

class SessionComposer {
    fun compose(items: List<LearningItem>, states: List<LearningState>, targetMinutes: Int, now: Instant): SessionPlan {
        val byId = states.associateBy { it.itemId to it.skill }
        val maxQuestions = (targetMinutes * 60 / 45).coerceAtLeast(1)
        fun question(item: LearningItem, origin: SelectionOrigin) = SessionQuestion(
            item, if (item.kind == LearningItem.Kind.CHARACTER) Skill.CHARACTER_RECOGNITION else Skill.VOCAB_MEANING, origin)
        val eligible = items.filter { item -> item.level in 1..6 && (item.kind == LearningItem.Kind.CHARACTER || item.components.all { component ->
            byId[component to Skill.CHARACTER_RECOGNITION]?.recallProbability(now)?.let { it >= .8 } ?: false
        }) }
        val due = eligible.filter { item -> byId[question(item, SelectionOrigin.DUE).let { it.item.id to it.skill }]?.dueAt?.let { !it.isAfter(now) } == true }
        val difficult = eligible.filter { item -> byId[question(item, SelectionOrigin.DIFFICULT).let { it.item.id to it.skill }]?.let { state -> state.lapses >= 2 || state.recallProbability(now) < .75 } == true && item !in due }
        val fresh = eligible.filter { item -> byId[question(item, SelectionOrigin.NEW).let { it.item.id to it.skill }] == null }.sortedWith(compareBy({ it.level }, { it.kind.ordinal }, { it.id }))
        val picked = mutableListOf<SessionQuestion>()
        fun take(source: List<LearningItem>, ratio: Double, origin: SelectionOrigin) {
            source.take((maxQuestions * ratio).toInt().coerceAtLeast(if (source.isEmpty()) 0 else 1)).mapTo(picked) { question(it, origin) }
        }
        take(due, .60, SelectionOrigin.DUE); take(difficult, .25, SelectionOrigin.DIFFICULT); take(fresh, .15, SelectionOrigin.NEW)
        (due + difficult + fresh).distinctBy { it.id }.filter { candidate -> picked.none { it.item.id == candidate.id } }
            .take(maxQuestions - picked.size).mapTo(picked) { question(it, if (it in due) SelectionOrigin.DUE else if (it in difficult) SelectionOrigin.DIFFICULT else SelectionOrigin.NEW) }
        return SessionPlan(targetMinutes, picked.take(maxQuestions))
    }
}
