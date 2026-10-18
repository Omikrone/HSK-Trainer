package fr.hanzicoach.ui

import java.time.LocalDate
import java.util.Locale
import java.time.format.DateTimeFormatter

/**
 * Comment une date d'objectif et un délai se disent en français.
 *
 * Rassemblés ici parce que quatre écrans les affichent — l'objectif, la durée, l'accueil et les
 * réglages — et qu'une date écrite « 26/10 » à un endroit et « 26 octobre » à un autre se lit
 * comme deux dates différentes.
 */
private val LONG_DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRENCH)
private val SHORT_DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.FRENCH)

internal fun formatGoalDate(epochDay: Long): String =
    LocalDate.ofEpochDay(epochDay).format(LONG_DATE)

internal fun formatShortDate(epochDay: Long): String =
    LocalDate.ofEpochDay(epochDay).format(SHORT_DATE)

/**
 * Un délai en jours, dit dans l'unité qui lui va.
 *
 * Au-delà de six semaines, « 87 jours » ne se compare à rien : personne ne sait de tête si c'est
 * beaucoup pour un HSK 2. Les mois, si.
 */
internal fun formatDelay(days: Int): String = when {
    days <= 0 -> "aujourd'hui"
    days == 1 -> "demain"
    days < 45 -> "$days jours"
    else -> "${(days / 30.4375).toInt()} mois"
}

/** « Dans 12 jours », « Demain », « Aujourd'hui » : « dans demain » ne se dit pas. */
internal fun formatWhen(days: Int): String = when {
    days <= 0 -> "Aujourd'hui"
    days == 1 -> "Demain"
    else -> "Dans ${formatDelay(days)}"
}

/** « 1 jour », « 12 jours ». */
internal fun formatDays(days: Int): String = "$days jour${if (days > 1) "s" else ""}"

/** « 246 caractères et 153 mots », ou l'une des deux moitiés quand l'autre est vide. */
internal fun formatWorkload(characters: Int, words: Int): String {
    val left = "$characters caractère${if (characters > 1) "s" else ""}"
    val right = "$words mot${if (words > 1) "s" else ""}"
    return when {
        characters > 0 && words > 0 -> "$left et $right"
        characters > 0 -> left
        words > 0 -> right
        else -> "rien"
    }
}
