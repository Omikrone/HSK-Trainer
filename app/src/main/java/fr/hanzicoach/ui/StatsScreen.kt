package fr.hanzicoach.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import fr.hanzicoach.data.ReviewEventEntity
import fr.hanzicoach.domain.LearningState
import fr.hanzicoach.domain.Skill
import java.time.*

private enum class Period(val days: Long?) { WEEK(7), MONTH(30), ALL(null) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun StatsScreen(ui: AppUiState, vm: AppViewModel, nav: NavHostController) {
    var period by remember { mutableStateOf(Period.WEEK) }; var level by remember { mutableIntStateOf(ui.settings.targetLevel) }; var skill by remember { mutableStateOf<Skill?>(null) }
    var selectedProblem by remember { mutableStateOf<String?>(null) }
    val cutoff = period.days?.let { System.currentTimeMillis() - it * 86_400_000 }; val events = ui.recent.filter { cutoff == null || it.reviewedAt >= cutoff }
    val success = if (events.isEmpty()) 0 else events.count { it.finalSuccess } * 100 / events.size; val minutes = events.sumOf { it.durationMillis } / 60_000
    val seenCount = ui.states.map { it.itemId }.distinct().size; val masteredCount = ui.states.filter { it.stabilityDays >= 21 }.map { it.itemId }.distinct().size
    val itemLabels = remember(ui.characters, ui.vocabulary) { (ui.characters.associate { it.id to it.glyph } + ui.vocabulary.associate { it.id to it.hanzi }) }
    val problems = remember(ui.recent) { ui.recent.filterNot { it.finalSuccess }.groupingBy { it.itemId }.eachCount().entries.sortedByDescending { it.value }.take(20) }
    val today = LocalDate.now(); val activeDays = ui.recent.map { Instant.ofEpochMilli(it.reviewedAt).atZone(ZoneId.systemDefault()).toLocalDate() }.toSet(); var streak = 0; while (today.minusDays(streak.toLong()) in activeDays) streak++
    selectedProblem?.let { itemId ->
        val errors = ui.recent.filter { it.itemId == itemId && !it.finalSuccess }.take(5)
        AlertDialog(onDismissRequest = { selectedProblem = null }, title = { Text(itemLabels[itemId] ?: itemId) }, text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Text("Erreurs récentes"); errors.forEach { Text("${it.skill.replace('_', ' ').lowercase()} · ${it.answer.ifBlank { "sans réponse" }}") } } }, confirmButton = { Button({ selectedProblem = null; vm.prepareItemsSession(setOf(itemId)); nav.navigate("session") }) { Text("Réviser cet élément") } }, dismissButton = { TextButton({ selectedProblem = null }) { Text("Fermer") } })
    }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Votre progression", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
        item {
            SingleChoiceSegmentedButtonRow {
                Period.entries.forEachIndexed { index, value ->
                    SegmentedButton(period == value, { period = value }, SegmentedButtonDefaults.itemShape(index, Period.entries.size)) {
                        Text(when (value) { Period.WEEK -> "7 jours"; Period.MONTH -> "30 jours"; Period.ALL -> "Tout" })
                    }
                }
            }
        }
        item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { StatCard("$success %", "Réussite", Modifier.weight(1f)); StatCard("$minutes min", "Étude", Modifier.weight(1f)); StatCard("$streak j", "Série", Modifier.weight(1f)) } }
        item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { StatCard(seenCount.toString(), "Vus", Modifier.weight(1f)); StatCard(masteredCount.toString(), "Maîtrisés", Modifier.weight(1f)); StatCard(ui.due.toString(), "Dus", Modifier.weight(1f)); StatCard(ui.difficult.toString(), "Difficiles", Modifier.weight(1f)) } }
        item { ActivityChart(ui.recent); Text("Activité des 7 derniers jours", style = MaterialTheme.typography.labelMedium) }
        item { Text("Maîtrise par niveau", style = MaterialTheme.typography.titleMedium) }
        items((1..6).toList()) { hsk -> val ids = (ui.characters.filter { it.level == hsk }.map { it.id } + ui.vocabulary.filter { it.level == hsk }.map { it.id }).toSet(); val learned = ui.states.filter { it.itemId in ids && it.stabilityDays >= 21 }.map { it.itemId }.distinct().size; val total = ids.size.coerceAtLeast(1); Column { Text("HSK $hsk · $learned/${ids.size}"); LinearProgressIndicator({ (learned.toFloat() / total).coerceIn(0f, 1f) }, Modifier.fillMaxWidth()) } }
        item { Text("Maîtrise par compétence", style = MaterialTheme.typography.titleMedium) }
        items(Skill.entries) { value -> val states = ui.states.filter { it.skill == value.name }; val mastered = states.count { it.stabilityDays >= 21 }; ListItem(headlineContent = { Text(value.name.replace('_', ' ').lowercase()) }, supportingContent = { Text("$mastered maîtrisé(s) · ${states.size} vu(s)") }) }
        item { Text("Séance ciblée", style = MaterialTheme.typography.titleMedium); Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { (1..6).forEach { hsk -> FilterChip(level == hsk, { level = hsk }, { Text("$hsk") }) } }; var expanded by remember { mutableStateOf(false) }; Box { OutlinedButton({ expanded = true }) { Text(skill?.name?.replace('_', ' ')?.lowercase() ?: "Toutes les compétences") }; DropdownMenu(expanded, { expanded = false }) { DropdownMenuItem({ Text("Toutes") }, { skill = null; expanded = false }); Skill.entries.forEach { value -> DropdownMenuItem({ Text(value.name.replace('_', ' ').lowercase()) }, { skill = value; expanded = false }) } } }; Button({ vm.prepareTargetedSession(level, skill); nav.navigate("session") }, Modifier.fillMaxWidth()) { Text("Lancer la séance ciblée") }; OutlinedButton({ vm.prepareTargetedSession(difficultOnly = true); nav.navigate("session") }, Modifier.fillMaxWidth(), enabled = problems.isNotEmpty()) { Text("Revoir mes difficultés") } }
        item { Text("Éléments problématiques", style = MaterialTheme.typography.titleMedium) }
        if (problems.isEmpty()) item { Text("Aucune difficulté enregistrée.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(problems, key = { it.key }) { problem -> ListItem(headlineContent = { Text(itemLabels[problem.key] ?: problem.key) }, supportingContent = { Text("${problem.value} échec(s) · toucher pour le détail") }, trailingContent = { Icon(Icons.Outlined.ChevronRight, null) }, modifier = Modifier.clickable { selectedProblem = problem.key }) }
        item { Text("Historique récent", style = MaterialTheme.typography.titleMedium) }
        items(ui.recent.take(20), key = { it.id }) { event -> EventRow(event, itemLabels[event.itemId] ?: event.itemId) }
    }
}

@Composable private fun StatCard(value: String, label: String, modifier: Modifier) = OutlinedCard(modifier) { Column(Modifier.padding(10.dp)) { Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text(label, style = MaterialTheme.typography.bodySmall) } }
@Composable private fun EventRow(event: ReviewEventEntity, label: String) = ListItem(headlineContent = { Text(label) }, supportingContent = { Text("${event.skill.replace('_', ' ').lowercase()}${event.errorType?.let { " · $it" } ?: ""}") }, trailingContent = { Icon(if (event.finalSuccess) Icons.Outlined.CheckCircle else Icons.Outlined.Cancel, null, tint = if (event.finalSuccess) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error) })
@Composable private fun ActivityChart(events: List<ReviewEventEntity>) {
    val zone = ZoneId.systemDefault(); val today = LocalDate.now(); val counts = (6 downTo 0).map { offset -> val day = today.minusDays(offset.toLong()); events.count { Instant.ofEpochMilli(it.reviewedAt).atZone(zone).toLocalDate() == day } }; val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(100.dp)) { val max = counts.maxOrNull()?.coerceAtLeast(1) ?: 1; val slot = size.width / 7; counts.forEachIndexed { index, count -> val height = size.height * count / max; drawRect(color, topLeft = androidx.compose.ui.geometry.Offset(index * slot + slot * .15f, size.height - height), size = androidx.compose.ui.geometry.Size(slot * .7f, height)) } }
}
