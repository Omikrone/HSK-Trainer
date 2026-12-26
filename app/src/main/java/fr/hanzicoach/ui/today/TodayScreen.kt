package fr.hanzicoach.ui.today

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.ui.LocalHanziColors
import fr.hanzicoach.ui.session.SessionMode
import fr.hanzicoach.ui.tonedPinyin

/**
 * L'accueil : une carte, un bouton. Avant la séance, ce qu'elle contient et « Commencer » ; une
 * fois faite, « Séance faite », ce qui attend demain et « Encore 5 min ». Dessous, les jours de
 * pratique de la semaine et, s'il y en a, les quelques éléments qui résistent.
 */
@Composable
fun TodayScreen(
    onStartSession: (SessionMode) -> Unit,
    onOpenCharacter: (String) -> Unit,
    viewModel: TodayViewModel = viewModel(factory = TodayViewModel.Factory)
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Recalculé à chaque retour sur l'onglet ou au premier plan : la séance du jour a pu changer
    // entre-temps (import de sauvegarde, changement de jour).
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose {}
    }

    if (state.loading) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Header(state.goalLevel)
        SessionCard(state, onStartSession)
        WeekCard(state)
        if (state.retakes.isNotEmpty()) RetakeCard(state.retakes, onOpenCharacter)
    }
}

@Composable
private fun Header(goalLevel: Int) = Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp)
) {
    Box(
        Modifier.size(34.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(9.dp))
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center
    ) {
        Text("汉", color = MaterialTheme.colorScheme.onPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
    Column {
        Text(
            "Hanzi Coach",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        if (goalLevel > 0) Text(
            "Objectif HSK $goalLevel",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Le cadre commun des cartes de l'accueil : un filet, pas d'ombre. */
@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) = Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth()
) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
private fun CardTitle(text: String, modifier: Modifier = Modifier) = Text(
    text,
    style = MaterialTheme.typography.titleMedium,
    fontWeight = FontWeight.Bold,
    modifier = modifier.semantics { heading() }
)

private val BigButtonShape = RoundedCornerShape(26.dp)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionCard(state: TodayUiState, onStartSession: (SessionMode) -> Unit) = Panel {
    val colors = LocalHanziColors.current
    if (state.hasWork) {
        // Un jour coupé en blocs : la durée est celle du bloc que le bouton ouvre.
        val block = state.block?.takeIf { state.splitDay }
        val minutes = block?.estimatedMinutes ?: state.estimatedMinutes
        Row(verticalAlignment = Alignment.CenterVertically) {
            CardTitle("Séance du jour", Modifier.weight(1f))
            Text(
                "≈ ${minutes.coerceAtLeast(1)} min",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (state.newCount > 0) Count(plural(state.newCount, "nouveau", "nouveaux"), colors.discover)
            if (state.reviewCount > 0) Count(plural(state.reviewCount, "révision", "révisions"), colors.meaning)
            if (state.retakeCount > 0) Count("${state.retakeCount} à reprendre", colors.red)
        }
        Button(
            onClick = { onStartSession(SessionMode.DAILY) },
            shape = BigButtonShape,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
        ) {
            Text(
                when {
                    block != null -> "Commencer le bloc ${block.number}"
                    state.answeredToday > 0 -> "Reprendre"
                    else -> "Commencer"
                },
                style = MaterialTheme.typography.titleSmall
            )
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = colors.jade)
            CardTitle(if (state.doneForToday) "Séance faite" else "À jour")
        }
        if (state.tomorrowCount > 0) Text(
            "Demain · ${plural(state.tomorrowCount, "carte", "cartes")}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedButton(
            onClick = { onStartSession(SessionMode.MORE) },
            shape = BigButtonShape,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
        ) {
            Text("Encore 5 min", style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun Count(text: String, color: Color) = Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp)
) {
    Box(Modifier.size(8.dp).background(color, CircleShape))
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

private val WeekLetters = listOf("L", "M", "M", "J", "V", "S", "D")

/** Lundi → dimanche : un rond plein par jour où une réponse a été donnée. Pas de série. */
@Composable
private fun WeekCard(state: TodayUiState) = Panel {
    val colors = LocalHanziColors.current
    val days = state.practisedDays
    CardTitle("Cette semaine")
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = when (days) {
                0 -> "Aucun jour de pratique cette semaine"
                1 -> "1 jour de pratique cette semaine"
                else -> "$days jours de pratique cette semaine"
            }
        },
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        state.week.forEachIndexed { index, practised ->
            val today = index == state.todayIndex
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    WeekLetters[index],
                    style = MaterialTheme.typography.labelSmall,
                    color = if (today) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (today) FontWeight.Bold else FontWeight.Normal
                )
                Box(
                    Modifier.size(28.dp)
                        .background(if (practised) colors.jade else Color.Transparent, CircleShape)
                        .border(
                            width = if (today) 2.dp else 1.dp,
                            color = when {
                                practised -> colors.jade
                                today -> MaterialTheme.colorScheme.onSurface
                                else -> colors.line
                            },
                            shape = CircleShape
                        )
                )
            }
        }
    }
}

/** Les éléments ratés plusieurs fois, dont la dernière réponse était fausse. */
@Composable
private fun RetakeCard(rows: List<RetakeRow>, onOpenCharacter: (String) -> Unit) = Panel {
    CardTitle("À reprendre")
    Column {
        rows.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            // Les mots n'ont pas encore de fiche : leur ligne ne s'ouvre pas.
            RetakeLine(row, onClick = if (row.isWord) null else ({ onOpenCharacter(row.itemId) }))
        }
    }
}

@Composable
private fun RetakeLine(row: RetakeRow, onClick: (() -> Unit)?) {
    val pinyin = tonedPinyin(row.pinyin)
    val tap = if (onClick != null) Modifier.clickable(onClickLabel = "Ouvrir la fiche", onClick = onClick) else Modifier
    Row(
        Modifier.fillMaxWidth().heightIn(min = 58.dp).then(tap).padding(vertical = 6.dp),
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
                "raté ${row.lapses}×",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (onClick != null) Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun plural(count: Int, one: String, many: String) = "$count ${if (count > 1) many else one}"
