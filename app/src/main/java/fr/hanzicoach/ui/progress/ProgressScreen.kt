package fr.hanzicoach.ui.progress

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.data.ExamRecord
import fr.hanzicoach.domain.DayLoad
import fr.hanzicoach.domain.ProgressReport
import fr.hanzicoach.domain.StudyMark
import fr.hanzicoach.ui.LocalHanziColors
import fr.hanzicoach.ui.Panel
import fr.hanzicoach.ui.PanelTitle
import fr.hanzicoach.ui.plural
import fr.hanzicoach.ui.tonedPinyin
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * L'onglet Progrès : où l'on en est (solides, en cours, fragiles, puis par niveau), les quatre
 * dernières semaines, les sept prochains jours et ce qui résiste. Pas de série : un jour manqué ne
 * remet rien à zéro.
 */
@Composable
fun ProgressScreen(
    onOpenItem: (String) -> Unit,
    viewModel: ProgressViewModel = viewModel(factory = ProgressViewModel.Factory)
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    if (state.loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }

    Column(
        Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Progrès", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile(state.solid, if (state.solid > 1) "solides" else "solide", Modifier.weight(1f))
            Tile(state.learning, "en cours", Modifier.weight(1f))
            Tile(state.fragile, if (state.fragile > 1) "fragiles" else "fragile", Modifier.weight(1f))
        }
        LevelsCard(state.levels)
        WeeksCard(state.weeks)
        ForecastCard(state.forecast)
        ForecastBanner(state.forecast)
        if (state.difficult.isNotEmpty()) DifficultCard(state.difficult, onOpenItem)
        if (state.exams.isNotEmpty()) ExamsCard(state.exams)
    }
}

@Composable
private fun Tile(count: Int, label: String, modifier: Modifier) {
    Panel(modifier.clearAndSetSemantics { contentDescription = "$count $label" }) {
        Column {
            Text("$count", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

/** Une barre par niveau : jade plein pour le solide, jade clair pour ce qui est entamé. */
@Composable
private fun LevelsCard(levels: List<LevelBar>) {
    val colors = LocalHanziColors.current
    Panel {
        PanelTitle("Par niveau")
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            levels.forEach { LevelLine(it) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LegendKey(colors.jade, "Solide")
            LegendKey(colors.jade.copy(alpha = STARTED_ALPHA), "En cours")
        }
    }
}

@Composable
private fun LevelLine(bar: LevelBar) {
    val colors = LocalHanziColors.current
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = "HSK ${bar.level} : ${bar.percent} % solide, ${bar.started} en cours"
        },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("HSK ${bar.level}", Modifier.width(52.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        // Des poids plutôt que des fractions : dans une Row, une fraction se prendrait sur la
        // place restante, pas sur toute la barre.
        val rest = bar.total - bar.solid - bar.started
        Row(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(colors.line)) {
            if (bar.solid > 0) {
                Box(Modifier.weight(bar.solid.toFloat()).fillMaxHeight().background(colors.jade))
            }
            if (bar.started > 0) {
                Box(
                    Modifier.weight(bar.started.toFloat()).fillMaxHeight()
                        .background(colors.jade.copy(alpha = STARTED_ALPHA))
                )
            }
            if (rest > 0) Spacer(Modifier.weight(rest.toFloat()))
        }
        Text(
            "${bar.percent}\u00A0%",
            Modifier.widthIn(min = 40.dp).padding(start = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            maxLines = 1
        )
    }
}

@Composable
private fun LegendKey(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color))
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Quatre semaines du lundi au dimanche, plus foncé à mesure qu'on approche de la durée choisie. */
@Composable
private fun WeeksCard(marks: List<StudyMark>) {
    val worked = marks.count { it.tint > 0 }
    Panel {
        PanelTitle("4 semaines")
        Column(
            Modifier.fillMaxWidth().clearAndSetSemantics {
                contentDescription = "${plural(worked, "jour travaillé", "jours travaillés")} en 4 semaines"
            },
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            marks.chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    week.forEach { mark -> DaySquare(mark, Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun DaySquare(mark: StudyMark, modifier: Modifier) {
    val colors = LocalHanziColors.current
    val shape = RoundedCornerShape(5.dp)
    val square = modifier.aspectRatio(1f).clip(shape)
    if (mark.future) {
        Box(square.border(1.dp, colors.line, shape))
    } else {
        val fill = when {
            mark.tint <= 0 -> colors.line
            mark.tint >= ProgressReport.FULL_TINT -> colors.jade
            mark.tint == 1 -> colors.jade.copy(alpha = 0.3f)
            else -> colors.jade.copy(alpha = 0.6f)
        }
        Box(square.background(fill))
    }
}

/** Les cartes qui reviennent chaque jour de la semaine à venir ; les nombres restent à TalkBack. */
@Composable
private fun ForecastCard(days: List<DayLoad>) {
    val colors = LocalHanziColors.current
    val most = (days.maxOfOrNull { it.count } ?: 0).coerceAtLeast(1)
    Panel {
        PanelTitle("7 prochains jours")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            days.forEachIndexed { index, day ->
                Column(
                    Modifier.weight(1f).clearAndSetSemantics {
                        contentDescription =
                            "${if (index == 0) "Aujourd'hui" else fullDay(day.date)} : ${plural(day.count, "carte", "cartes")}"
                    },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(Modifier.fillMaxWidth().height(84.dp), contentAlignment = Alignment.BottomCenter) {
                        val height = if (day.count == 0) 2.dp else (84.dp * (day.count.toFloat() / most)).coerceAtLeast(4.dp)
                        Box(
                            Modifier.fillMaxWidth(0.7f).height(height)
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                .background(if (day.count == 0) colors.line else colors.jade)
                        )
                    }
                    Text(
                        if (index == 0) "Auj." else shortDay(day.date),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/** Le même compte qu'Aujourd'hui : rien d'ici ce soir, puis ce qui attend demain. */
@Composable
private fun ForecastBanner(days: List<DayLoad>) {
    val colors = LocalHanziColors.current
    val today = days.firstOrNull()?.count ?: 0
    val tomorrow = days.getOrNull(1)?.count ?: 0
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (today == 0) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = colors.jade)
                Text(
                    if (tomorrow == 0) "À jour" else "À jour · demain : ${plural(tomorrow, "carte", "cartes")}",
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                Text("Aujourd'hui : ${plural(today, "carte", "cartes")}", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun DifficultCard(rows: List<DifficultRow>, onOpenItem: (String) -> Unit) {
    Panel {
        PanelTitle("Difficiles")
        Column {
            rows.forEachIndexed { index, row ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                DifficultLine(row) { onOpenItem(row.itemId) }
            }
        }
    }
}

@Composable
private fun DifficultLine(row: DifficultRow, onClick: () -> Unit) {
    val pinyin = tonedPinyin(row.pinyin)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 58.dp)
            .clickable(onClickLabel = "Ouvrir la fiche", onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(row.hanzi, fontSize = 22.sp, fontWeight = FontWeight.Medium)
        Column(Modifier.weight(1f)) {
            Text(
                buildAnnotatedString {
                    append(pinyin)
                    if (row.meaning.isNotBlank()) append("  (${row.meaning})")
                },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                row.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Les derniers examens blancs, lancés depuis les Réglages. */
@Composable
private fun ExamsCard(records: List<ExamRecord>) {
    val colors = LocalHanziColors.current
    val zone = remember { ZoneId.systemDefault() }
    val formatter = remember { DateTimeFormatter.ofPattern("d MMM yyyy", Locale.FRENCH) }
    Panel {
        PanelTitle("Examens blancs")
        records.forEach { record ->
            val date = record.takenAt.atZone(zone).toLocalDate().format(formatter)
            Row(
                Modifier.fillMaxWidth().clearAndSetSemantics {
                    contentDescription = "HSK ${record.level}, $date : ${record.score} sur 100" +
                        if (record.passed) ", réussi" else ""
                },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("HSK ${record.level}", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        date,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    "${record.score} / 100",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (record.passed) colors.jade else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

private const val STARTED_ALPHA = 0.4f

private val SHORT_DAYS = listOf("Lun", "Mar", "Mer", "Jeu", "Ven", "Sam", "Dim")
private val FULL_DAYS = listOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")

private fun shortDay(date: LocalDate) = SHORT_DAYS[date.dayOfWeek.value - 1]
private fun fullDay(date: LocalDate) = FULL_DAYS[date.dayOfWeek.value - 1]
