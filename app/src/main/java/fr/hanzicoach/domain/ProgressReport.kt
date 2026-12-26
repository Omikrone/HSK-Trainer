package fr.hanzicoach.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Le nombre de réponses données un jour donné, ou d'échéances qui y tombent. */
data class DayLoad(val date: LocalDate, val count: Int)

/**
 * Une réponse du journal de révision, réduite à ce dont les statistiques ont besoin.
 *
 * Le journal complet porte aussi la note, les indices et les traits ratés : rien de tout cela
 * n'entre ici. Ce qui compte pour un bilan, c'est quand la réponse a été donnée, si elle était
 * juste, combien de temps elle a pris, et à quel couple (objet, compétence) elle se rapporte.
 */
data class ReviewLog(
    val itemId: String,
    val skill: Skill,
    val phase: Phase,
    val success: Boolean,
    val durationMillis: Long,
    val reviewedAt: Instant
)

/** L'heure d'une réponse et le temps passé dessus : tout ce qu'il faut pour teinter un jour. */
data class AnswerTime(val reviewedAt: Instant, val durationMillis: Long)

/**
 * Un jour de la grille « 4 semaines ».
 *
 * @param tint de 0 (rien fait) à [ProgressReport.FULL_TINT] (objectif du jour atteint).
 * @param future jour pas encore arrivé, laissé vide plutôt que compté comme manqué.
 */
data class StudyMark(val date: LocalDate, val tint: Int, val future: Boolean = false)

/**
 * Les calculs de l'onglet Progrès, à part de l'écran qui les affiche.
 *
 * Pas de série : un jour manqué ne remet rien à zéro. La grille montre seulement les jours où
 * l'on a travaillé, et à quel point par rapport à l'objectif du jour.
 */
object ProgressReport {
    /** Semaines de la grille, la semaine en cours comprise. */
    const val WEEKS = 4

    /** Jours de la prévision, aujourd'hui compris. */
    const val FORECAST_DAYS = 7

    /** Une carte laissée ouverte pendant le déjeuner ne doit pas valoir une séance. */
    const val MAX_ANSWER_MILLIS = 120_000L

    /** La teinte d'un jour où l'objectif est atteint. */
    const val FULL_TINT = 3

    /** Le lundi de la première semaine de la grille. */
    fun gridStart(now: Instant, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        StudyDay.of(now, zone)
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .minusWeeks(WEEKS - 1L)

    /**
     * Les [WEEKS] × 7 jours de la grille, du lundi de la première semaine au dimanche de la
     * semaine en cours.
     *
     * Un jour se teinte selon le temps passé, chaque réponse comptée au plus [MAX_ANSWER_MILLIS] :
     * 1 dès qu'on a répondu, 2 à la moitié de [goalMinutes], [FULL_TINT] à l'objectif.
     */
    fun weeks(
        answers: List<AnswerTime>,
        goalMinutes: Int,
        now: Instant,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<StudyMark> {
        val today = StudyDay.of(now, zone)
        val start = gridStart(now, zone)
        val spent = HashMap<LocalDate, Long>()
        for (answer in answers) {
            val day = StudyDay.of(answer.reviewedAt, zone)
            if (day.isBefore(start) || day.isAfter(today)) continue
            spent[day] = (spent[day] ?: 0L) + answer.durationMillis.coerceIn(0L, MAX_ANSWER_MILLIS)
        }
        val goal = goalMinutes.coerceAtLeast(1) * 60_000L
        return List(WEEKS * 7) { index ->
            val day = start.plusDays(index.toLong())
            if (day.isAfter(today)) {
                StudyMark(day, tint = 0, future = true)
            } else {
                val millis = spent[day]
                val tint = when {
                    millis == null -> 0
                    millis >= goal -> FULL_TINT
                    millis * 2 >= goal -> 2
                    else -> 1
                }
                StudyMark(day, tint)
            }
        }
    }

    /**
     * Les cartes à revoir chacun des [days] prochains jours, aujourd'hui en tête.
     *
     * Les retards comptent pour aujourd'hui : c'est aujourd'hui qu'on les verra.
     */
    fun forecast(
        dueTimes: List<Instant>,
        now: Instant,
        zone: ZoneId = ZoneId.systemDefault(),
        days: Int = FORECAST_DAYS
    ): List<DayLoad> {
        val today = StudyDay.of(now, zone)
        val counts = HashMap<LocalDate, Int>()
        for (due in dueTimes) {
            val day = StudyDay.of(due, zone).let { if (it.isBefore(today)) today else it }
            counts[day] = (counts[day] ?: 0) + 1
        }
        return List(days) { index ->
            val day = today.plusDays(index.toLong())
            DayLoad(day, counts[day] ?: 0)
        }
    }
}
