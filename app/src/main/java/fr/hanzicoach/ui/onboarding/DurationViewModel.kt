package fr.hanzicoach.ui.onboarding

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import fr.hanzicoach.domain.GoalPlanner
import fr.hanzicoach.domain.GoalWorkload
import fr.hanzicoach.domain.SessionSplit

data class DurationUiState(
    val loading: Boolean = true,
    val goalLevel: Int = 1,
    val goalEpochDay: Long = 0,
    val daysLeft: Int = 0,
    val workload: GoalWorkload? = null,
    val recommended: Int = GoalPlanner.MIN_MINUTES,
    val chosen: Int = GoalPlanner.MIN_MINUTES,
    /**
     * En combien de fois la séance retenue se fera.
     *
     * Proposé ici plutôt que laissé aux réglages parce que c'est ici que la question se pose : la
     * date d'examen peut réclamer quarante-cinq minutes par jour, et découvrir après coup qu'on
     * s'est engagé à trois quarts d'heure d'affilée est le meilleur moyen de ne jamais commencer.
     */
    val blocks: Int = 1,
    /** Faux quand même une séance au maximum ne tient pas la date. */
    val reachable: Boolean = true,
    /** La première date tenable si l'on accepte une séance au maximum. */
    val earliestEpochDay: Long = 0,
    val saving: Boolean = false
) {
    /**
     * Le rythme de découverte qu'implique la durée retenue.
     *
     * Compté sur ce qui reste à **introduire**, et non sur ce qui reste à valider : ce sont des
     * nouveautés par jour, et ce qui est déjà commencé n'en consomme aucune.
     */
    val charsPerDay: Int
        get() = workload?.let {
            val days = GoalPlanner.daysNeeded(it, chosen * 60).coerceAtLeast(1)
            (it.toDiscoverChars + days - 1) / days
        } ?: 0

    val wordsPerDay: Int
        get() = workload?.let {
            val days = GoalPlanner.daysNeeded(it, chosen * 60).coerceAtLeast(1)
            (it.toDiscoverWords + days - 1) / days
        } ?: 0

    /** La durée retenue mérite d'être coupée : la question du découpage se pose. */
    val splittable: Boolean get() = SessionSplit.splittable(chosen)
}
