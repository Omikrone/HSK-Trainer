package fr.hanzicoach.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * La journée d'étude, qui commence à 4 heures du matin et non à minuit.
 *
 * Comme dans Anki : une séance finie à une heure du matin compte pour la soirée qu'elle
 * prolonge. Coupée à minuit, elle comptait pour le lendemain — la carte revue à 0 h 30 et de
 * nouveau à 8 h passait pour revue deux jours de suite, la série d'activité gagnait un jour
 * fictif, et la séance du matin se retrouvait déjà entamée.
 *
 * L'heure est celle de l'horloge locale, et non quatre heures retranchées à l'instant : un jour
 * de changement d'heure n'a que vingt-trois ou vingt-cinq heures, et la journée d'étude doit
 * quand même commencer à 4 h affichées.
 */
object StudyDay {
    /** L'heure locale à laquelle commence la journée d'étude. */
    const val START_HOUR = 4

    /** La journée d'étude à laquelle appartient [instant] : avant 4 h, c'est encore la veille. */
    fun of(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): LocalDate {
        val local = instant.atZone(zone)
        val date = local.toLocalDate()
        return if (local.hour < START_HOUR) date.minusDays(1) else date
    }

    /** Le premier instant de la journée d'étude [day]. */
    fun start(day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Instant =
        day.atTime(START_HOUR, 0).atZone(zone).toInstant()

    /** Le premier instant de la journée d'étude en cours à [instant]. */
    fun startOf(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): Instant =
        start(of(instant, zone), zone)

    /** Le premier instant de la journée d'étude suivante : la fin, exclue, de celle en cours. */
    fun endOf(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): Instant =
        start(of(instant, zone).plusDays(1), zone)
}
