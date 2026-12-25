package fr.hanzicoach.ui.progress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.hanzicoach.domain.DayLoad
import fr.hanzicoach.domain.StudyDay
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Un histogramme de jours, avec ses axes.
 *
 * Les barres nues ne disaient rien. Sans graduation, on ne sait pas si la plus haute vaut cinq
 * cartes ou cinquante — et comme elle occupe toujours toute la hauteur, une journée creuse et une
 * grosse semaine donnent exactement le même dessin. Sans dates, on ne sait pas non plus de quel
 * bout du graphique on part, ni laquelle des barres est aujourd'hui.
 *
 * D'où trois repères, et pas un de plus : une échelle chiffrée à gauche, quelques dates sous
 * l'axe, et la moyenne en pointillés. Cette dernière est le vrai sujet des deux graphiques : on
 * ne les regarde pas pour lire une journée précise, mais pour savoir si le rythme tient — et
 * c'est l'écart des barres à ce trait qui le dit.
 */
@Composable
internal fun DayChart(
    days: List<DayLoad>,
    color: Color,
    /** Ce qui s'écrit sous la barre d'indice donné, ou `null` : toutes les dates ne tiennent pas. */
    labelFor: (Int, LocalDate) -> String?,
    modifier: Modifier = Modifier
) {
    if (days.isEmpty()) return
    val measurer = rememberTextMeasurer()
    // La journée d'étude, comme les barres (voir [fr.hanzicoach.domain.ProgressReport]) : à 1 h,
    // la barre du jour est encore celle de la veille.
    val today = remember { StudyDay.of(Instant.now()) }
    val axis = remember(days) { Axis.covering(days.maxOf { it.count }) }
    val mean = days.sumOf { it.count }.toFloat() / days.size

    val faded = MaterialTheme.colorScheme.onSurfaceVariant
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = faded)
    val gridColor = faded.copy(alpha = .20f)
    val baselineColor = faded.copy(alpha = .55f)
    val meanColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .45f)

    Canvas(modifier.fillMaxWidth().height(PLOT_HEIGHT + LABEL_STRIP)) {
        val ticks = axis.ticks.map { it to measurer.measure(it.toString(), labelStyle) }
        // La gouttière se mesure au plus large des nombres de l'échelle : la réserver en dur
        // laisserait un blanc devant « 5 » et rognerait « 250 ».
        val gutter = ticks.maxOf { it.second.size.width } + TICK_GAP.toPx()
        val bottom = PLOT_HEIGHT.toPx()
        // Le sommet de l'échelle n'est pas le bord du dessin : son étiquette est centrée dessus,
        // et déborderait par le haut sans cette réserve.
        val ceiling = ticks.maxOf { it.second.size.height } / 2f
        val span = bottom - ceiling
        val slot = (size.width - gutter) / days.size
        fun yOf(value: Float) = bottom - span * value / axis.top

        ticks.forEach { (value, layout) ->
            val y = yOf(value.toFloat())
            drawLine(
                color = if (value == 0) baselineColor else gridColor,
                start = Offset(gutter, y),
                end = Offset(size.width, y),
                strokeWidth = if (value == 0) 1.5.dp.toPx() else 1.dp.toPx()
            )
            drawText(
                layout,
                topLeft = Offset(
                    gutter - TICK_GAP.toPx() - layout.size.width,
                    y - layout.size.height / 2f
                )
            )
        }

        days.forEachIndexed { index, day ->
            if (day.count > 0) {
                val height = span * day.count / axis.top
                val width = slot * BAR_SHARE
                // Aujourd'hui à pleine couleur, le reste en retrait : c'est le repère qu'on
                // cherche en premier, et le seul que la position ne donne pas — la barre du jour
                // est au bout à droite dans un graphique et au bout à gauche dans l'autre.
                drawRoundRect(
                    color = if (day.date == today) color else color.copy(alpha = .58f),
                    topLeft = Offset(gutter + slot * index + (slot - width) / 2f, bottom - height),
                    size = Size(width, height),
                    // Le sommet s'arrondit, la base reste franche. Borner le rayon au tiers de
                    // la hauteur évite qu'une petite journée ne devienne une pastille, où l'on
                    // ne lit plus rien de sa valeur.
                    cornerRadius = CornerRadius(minOf(width / 2f, height / 3f))
                )
            }
            labelFor(index, day.date)?.let { text ->
                val layout = measurer.measure(text, labelStyle)
                val centred = gutter + slot * (index + .5f) - layout.size.width / 2f
                drawText(
                    layout,
                    topLeft = Offset(
                        // Les étiquettes des deux extrémités déborderaient du dessin : elles se
                        // décalent vers l'intérieur plutôt que d'être tronquées.
                        centred.coerceIn(gutter, (size.width - layout.size.width).coerceAtLeast(gutter)),
                        bottom + LABEL_GAP.toPx()
                    )
                )
            }
        }

        if (mean > 0f) drawLine(
            color = meanColor,
            start = Offset(gutter, yOf(mean)),
            end = Offset(size.width, yOf(mean)),
            strokeWidth = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
        )
    }
}

/** Hauteur du dessin proprement dit, hors bandeau des dates. */
private val PLOT_HEIGHT: Dp = 110.dp

/** Bandeau réservé aux dates sous l'axe. */
private val LABEL_STRIP: Dp = 18.dp

/** Écart entre un nombre de l'échelle et le début du dessin. */
private val TICK_GAP: Dp = 6.dp

/** Écart entre l'axe et les dates. */
private val LABEL_GAP: Dp = 4.dp

/** Part de sa colonne occupée par une barre : le reste est l'air qui les sépare. */
private const val BAR_SHARE = .68f

/** L'échelle verticale : un plafond rond, et le pas de ses graduations. */
private data class Axis(val top: Int, val unit: Int) {
    val ticks: List<Int> get() = (0..top step unit).toList()

    companion object {
        /**
         * Cinq pas au plus : au-delà on lit un quadrillage, plus un graphique. En deçà, le
         * plafond s'arrondit trop loin du maximum observé — un pic à 41 imposait une échelle
         * jusqu'à 60, et le tiers supérieur du dessin restait vide.
         */
        private const val STEPS = 5

        /** 1, 2, 5, 10, 20, 50, 100… — les pas qu'on lit sans avoir à les calculer. */
        private val UNITS = generateSequence(1) { it * 10 }.flatMap { sequenceOf(it, it * 2, it * 5) }

        fun covering(max: Int): Axis {
            val unit = UNITS.first { ceilDiv(max, it) <= STEPS }
            return Axis(top = (ceilDiv(max, unit) * unit).coerceAtLeast(unit), unit = unit)
        }

        private fun ceilDiv(value: Int, divisor: Int) = (value + divisor - 1) / divisor
    }
}

/** L'initiale du jour de la semaine : L M M J V S D. */
internal fun dayInitial(date: LocalDate): String =
    date.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, Locale.FRANCE).uppercase()

private val DAY_AND_MONTH = DateTimeFormatter.ofPattern("d MMM", Locale.FRANCE)

/** Une date en toutes lettres courtes — « 3 sept. » — pour les légendes sous les graphiques. */
internal fun shortDate(date: LocalDate): String = DAY_AND_MONTH.format(date)

/** Une moyenne par jour, à la décimale près, avec la virgule française. */
internal fun perDay(days: List<DayLoad>): String =
    String.format(Locale.FRANCE, "%.1f", days.sumOf { it.count }.toFloat() / days.size)
