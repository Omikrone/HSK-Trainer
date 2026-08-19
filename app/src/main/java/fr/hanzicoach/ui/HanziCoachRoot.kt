package fr.hanzicoach.ui

import android.Manifest
import android.os.Build
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.*
import fr.hanzicoach.data.UserSettings
import fr.hanzicoach.domain.*
import kotlinx.coroutines.launch
import org.json.JSONArray

private data class Destination(val route: String, val title: String, val icon: ImageVector)
private val destinations = listOf(Destination("home", "Accueil", Icons.Outlined.Home), Destination("writing", "Écriture", Icons.Outlined.Draw), Destination("vocabulary", "Vocabulaire", Icons.Outlined.Translate), Destination("stats", "Statistiques", Icons.Outlined.BarChart))
private enum class DiagnosticKind { RECOGNITION, VOCABULARY, PINYIN, WRITING }
private data class DiagnosticTask(val id: String, val prompt: String, val expected: List<String>, val kind: DiagnosticKind, val level: Int)

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun HanziCoachRoot(vm: AppViewModel = viewModel(factory = AppViewModel.Factory)) {
    val ui by vm.state.collectAsStateWithLifecycle(); val nav = rememberNavController()
    HanziCoachTheme(ui.settings.darkTheme) {
        if (ui.loading) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else if (!ui.settings.onboardingComplete) Onboarding(ui, vm)
        else BoxWithConstraints { val expanded = maxWidth >= 700.dp; val route = nav.currentBackStackEntryAsState().value?.destination?.route; val primaryDestination = destinations.any { it.route == route }
            Scaffold(
            topBar = { CenterAlignedTopAppBar(title = { Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("Hanzi Coach", fontWeight = FontWeight.SemiBold); Text("汉字教练", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) } }, actions = { IconButton(onClick = { nav.navigate("settings") }) { Icon(Icons.Outlined.Settings, "Réglages") } }) },
            bottomBar = { if (!expanded && primaryDestination) NavigationBar { destinations.forEach { d -> NavigationBarItem(route == d.route, { if (route != d.route) nav.navigate(d.route) { popUpTo("home"); launchSingleTop = true } }, { Icon(d.icon, null) }, label = { Text(d.title, maxLines = 1) }) } } }
        ) { padding -> Row(Modifier.fillMaxSize().padding(padding)) {
            if (expanded && primaryDestination) NavigationRail { Spacer(Modifier.height(12.dp)); destinations.forEach { d -> NavigationRailItem(route == d.route, { if (route != d.route) nav.navigate(d.route) { popUpTo("home"); launchSingleTop = true } }, { Icon(d.icon, null) }, label = { Text(d.title) }) } }
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) { NavHost(nav, "home", Modifier.fillMaxHeight().widthIn(max = 900.dp), enterTransition = { EnterTransition.None }, exitTransition = { ExitTransition.None }, popEnterTransition = { EnterTransition.None }, popExitTransition = { ExitTransition.None }) {
            composable("home") { HomeScreen(ui, vm, nav) }; composable("writing") { CharacterCatalog(ui, vm, nav) }; composable("vocabulary") { VocabularyCatalog(ui, vm, nav) }; composable("stats") { StatsScreen(ui, vm, nav) }
            composable("settings") { SettingsScreen(ui, vm) }; composable("session") { SessionScreen(vm, nav) }
            composable("character/{id}") { entry -> CharacterDetailRoute(entry.arguments?.getString("id").orEmpty(), vm) }
            composable("vocabulary/{id}") { entry -> ui.vocabulary.firstOrNull { it.id == entry.arguments?.getString("id") }?.let { VocabularyDetail(it, ui, vm) } }
        } } } }
    }
}
}

@Composable private fun CharacterDetailRoute(id: String, vm: AppViewModel) {
    val character by remember(id) { vm.character(id) }.collectAsStateWithLifecycle(null)
    character?.let { WritingScreen(it, vm) } ?: Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable private fun Onboarding(ui: AppUiState, vm: AppViewModel) {
    val settings = ui.settings
    var level by remember { mutableIntStateOf(settings.targetLevel) }
    var diagnostic by remember { mutableStateOf(false) }
    var index by remember { mutableIntStateOf(0) }
    var answer by remember { mutableStateOf("") }
    val probeLevels = remember(level) { mutableStateMapOf<DiagnosticKind, Int>().apply { DiagnosticKind.entries.forEach { put(it, ((level + 1) / 2).coerceAtLeast(1)) } } }
    val kinds = remember { listOf(DiagnosticKind.RECOGNITION, DiagnosticKind.VOCABULARY, DiagnosticKind.PINYIN, DiagnosticKind.WRITING).let { it + it } }
    val kind = kinds.getOrNull(index)
    val probeLevel = kind?.let { probeLevels[it] } ?: 1
    val task = remember(index, probeLevel, ui.characters, ui.vocabulary) {
        val round = index / 4
        when (kind) {
            DiagnosticKind.RECOGNITION -> ui.characters.filter { it.level == probeLevel }.getOrNull(round)?.let { DiagnosticTask(it.id, it.glyph, it.meanings.split(';'), kind, it.level) }
            DiagnosticKind.WRITING -> ui.characters.filter { it.level == probeLevel }.drop(2).getOrNull(round)?.let { DiagnosticTask(it.id, it.glyph, emptyList(), kind, it.level) }
            DiagnosticKind.VOCABULARY -> ui.vocabulary.filter { it.level == probeLevel }.getOrNull(round)?.let { DiagnosticTask(it.id, it.hanzi, it.meanings.split(';'), kind, it.level) }
            DiagnosticKind.PINYIN -> ui.vocabulary.filter { it.level == probeLevel }.drop(2).getOrNull(round)?.let { DiagnosticTask(it.id, it.hanzi, listOf(it.pinyin), kind, it.level) }
            null -> null
        }
    }
    fun record(task: DiagnosticTask, known: Boolean) {
        val skill = when (task.kind) { DiagnosticKind.RECOGNITION -> Skill.CHARACTER_RECOGNITION; DiagnosticKind.VOCABULARY -> Skill.VOCAB_MEANING; DiagnosticKind.PINYIN -> Skill.VOCAB_PINYIN; DiagnosticKind.WRITING -> Skill.CHARACTER_WRITING }
        probeLevels[task.kind] = (task.level + if (known) 1 else -1).coerceIn(1, level)
        vm.mark(task.id, skill, if (known) ManualStatus.KNOWN else ManualStatus.REVIEW); answer = ""; index++
    }
    if (diagnostic && index < kinds.size && task != null) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentPadding = PaddingValues(vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            item { LinearProgressIndicator({ (index + 1f) / kinds.size }, Modifier.fillMaxWidth().widthIn(max = 560.dp)); Text("Question ${index + 1} sur ${kinds.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
            item { Text(when (task.kind) { DiagnosticKind.RECOGNITION -> "Reconnaissance"; DiagnosticKind.VOCABULARY -> "Vocabulaire"; DiagnosticKind.PINYIN -> "Pinyin"; DiagnosticKind.WRITING -> "Écriture" }, style = MaterialTheme.typography.headlineSmall); SuggestionChip({}, { Text("HSK ${task.level}") }) }
            item { Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.sizeIn(minWidth = 180.dp, minHeight = 160.dp)) { Box(Modifier.padding(28.dp), contentAlignment = Alignment.Center) { Text(task.prompt, fontSize = 64.sp, textAlign = TextAlign.Center) } } }
            if (task.kind == DiagnosticKind.WRITING) { item { Text("Pouvez-vous écrire ce caractère sans modèle ?", textAlign = TextAlign.Center); AdaptiveButtonPair("Pas encore", { record(task, false) }, "Oui, sans aide", { record(task, true) }) } }
            else { item { OutlinedTextField(answer, { answer = it }, label = { Text(if (task.kind == DiagnosticKind.PINYIN) "Pinyin avec les tons" else "Sens en français") }, singleLine = true, modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp)); Button({ val known = if (task.kind == DiagnosticKind.PINYIN) ExerciseEvaluator.pinyin(answer, task.expected.first()) else ExerciseEvaluator.french(answer, task.expected); record(task, known) }, enabled = answer.isNotBlank(), modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp).padding(top = 12.dp)) { Text("Valider") } } }
        }
        return
    }
    if (diagnostic && (index >= kinds.size || task == null)) { LaunchedEffect(Unit) { vm.saveSettings(settings.copy(targetLevel = level, onboardingComplete = true)) }; Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentPadding = PaddingValues(vertical = 40.dp), verticalArrangement = Arrangement.spacedBy(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        item { Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(116.dp)) { Box(contentAlignment = Alignment.Center) { Text("汉", fontSize = 62.sp, color = MaterialTheme.colorScheme.primary) } } }
        item { Text("Bienvenue dans Hanzi Coach", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center); Text("Votre compagnon d’écriture et de vocabulaire chinois", textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp)) }
        item { ElevatedCard(Modifier.fillMaxWidth().widthIn(max = 600.dp)) { Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { Text("Votre objectif", style = MaterialTheme.typography.titleLarge); Text("Choisissez un niveau cible. Tous les niveaux resteront accessibles.", color = MaterialTheme.colorScheme.onSurfaceVariant); Text("HSK $level", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary); Slider(level.toFloat(), { level = it.toInt() }, valueRange = 1f..6f, steps = 4); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Débutant", style = MaterialTheme.typography.labelSmall); Text("Avancé", style = MaterialTheme.typography.labelSmall) } } } }
        item { Button(onClick = { diagnostic = true }, Modifier.fillMaxWidth().widthIn(max = 600.dp).heightIn(min = 52.dp)) { Icon(Icons.Outlined.Psychology, null); Spacer(Modifier.width(8.dp)); Text("Faire le diagnostic") }; TextButton(onClick = { vm.saveSettings(settings.copy(targetLevel = level, onboardingComplete = true)) }, Modifier.fillMaxWidth().widthIn(max = 600.dp)) { Text("Passer pour le moment", textAlign = TextAlign.Center) } }
    }
}

@Composable private fun AdaptiveButtonPair(firstLabel: String, first: () -> Unit, secondLabel: String, second: () -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth().widthIn(max = 560.dp)) {
    if (maxWidth < 380.dp) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedButton(first, Modifier.fillMaxWidth()) { Text(firstLabel, textAlign = TextAlign.Center) }; Button(second, Modifier.fillMaxWidth()) { Text(secondLabel, textAlign = TextAlign.Center) } }
    else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { OutlinedButton(first, Modifier.weight(1f)) { Text(firstLabel, textAlign = TextAlign.Center) }; Button(second, Modifier.weight(1f)) { Text(secondLabel, textAlign = TextAlign.Center) } }
}

@Composable private fun HomeScreen(ui: AppUiState, vm: AppViewModel, nav: NavHostController) = LazyColumn(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    item { Text("你好 !", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary); Text("Prêt pour aujourd’hui ?", style = MaterialTheme.typography.headlineMedium) }
    item { ElevatedCard(colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) { Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) { Icon(Icons.Outlined.LocalFireDepartment, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp)); Text("Séance quotidienne", style = MaterialTheme.typography.titleLarge); Text("${ui.settings.sessionMinutes} min · révisions, difficultés et nouveautés", color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = .75f)); Button(onClick = { vm.prepareDailySession(); nav.navigate("session") }, enabled = ui.characters.isNotEmpty(), modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) { Icon(Icons.Outlined.PlayArrow, null); Spacer(Modifier.width(8.dp)); Text("Commencer") } } } }
    item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) { Metric(ui.due.toString(), "À revoir", Modifier.weight(1f)); Metric(ui.difficult.toString(), "Difficiles", Modifier.weight(1f)) } }
    item { val targetIds = (ui.characters.filter { it.level <= ui.settings.targetLevel }.map { it.id } + ui.vocabulary.filter { it.level <= ui.settings.targetLevel }.map { it.id }).toSet(); val seen = ui.states.map { it.itemId }.distinct().count { it in targetIds }; val total = targetIds.size; Text("Objectif HSK ${ui.settings.targetLevel}", style = MaterialTheme.typography.titleMedium); LinearProgressIndicator(progress = { if (total == 0) 0f else seen.toFloat() / total }, Modifier.fillMaxWidth()); Text("$seen éléments vus sur $total", style = MaterialTheme.typography.bodySmall) }
    if (ui.recent.isNotEmpty()) item { Text("Activité récente", style = MaterialTheme.typography.titleMedium); ui.recent.take(3).forEach { event -> val label = ui.characters.firstOrNull { it.id == event.itemId }?.glyph ?: ui.vocabulary.firstOrNull { it.id == event.itemId }?.hanzi ?: event.itemId; ListItem(headlineContent = { Text(label) }, supportingContent = { Text(event.skill.replace('_', ' ').lowercase()) }, trailingContent = { Icon(if (event.finalSuccess) Icons.Outlined.CheckCircle else Icons.Outlined.Cancel, null, tint = if (event.finalSuccess) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error) }) } }
}

@Composable private fun Metric(value: String, label: String, modifier: Modifier) = OutlinedCard(modifier) { Column(Modifier.padding(16.dp)) { Text(value, fontSize = 26.sp, fontWeight = FontWeight.Bold); Text(label) } }

@Composable private fun CharacterCatalog(ui: AppUiState, vm: AppViewModel, nav: NavHostController) { var selected by remember { mutableIntStateOf(ui.settings.targetLevel) }; val shown = remember(ui.characters, selected) { ui.characters.filter { it.level == selected } }; LazyColumn(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    item { Text("Apprendre à écrire", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold); Text("${shown.size} caractères HSK $selected · tous les niveaux restent consultables", color = MaterialTheme.colorScheme.onSurfaceVariant); LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 8.dp)) { items((1..6).toList()) { level -> FilterChip(selected == level, { selected = level }, { Text("HSK $level") }) } } }
    items(shown, key = { it.id }) { c -> OutlinedCard(Modifier.fillMaxWidth().clickable { nav.navigate("character/${c.id}") }) { ListItem(headlineContent = { Text(c.glyph, fontSize = 34.sp) }, supportingContent = { Text("${PinyinFormatter.display(c.pinyin)} · ${c.meanings.replace(';', ',')}") }, trailingContent = { StatusMenu { vm.mark(c.id, Skill.CHARACTER_RECOGNITION, it) } }) } }
} }

@Composable private fun VocabularyCatalog(ui: AppUiState, vm: AppViewModel, nav: NavHostController) { var selected by remember { mutableIntStateOf(ui.settings.targetLevel) }; var query by remember { mutableStateOf("") }; val shown = remember(ui.vocabulary, selected, query) { val normalized = AnswerNormalizer.french(query); ui.vocabulary.filter { it.level == selected && (query.isBlank() || query in it.hanzi || normalized in AnswerNormalizer.french(it.pinyin) || normalized in AnswerNormalizer.french(it.meanings)) } }; LazyColumn(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    item { Text("Vocabulaire HSK", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold); Text("${shown.size} mots · sens et pinyin hors ligne", color = MaterialTheme.colorScheme.onSurfaceVariant); LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 8.dp)) { items((1..6).toList()) { level -> FilterChip(selected == level, { selected = level }, { Text("HSK $level") }) } }; OutlinedTextField(query, { query = it }, label = { Text("Rechercher") }, placeholder = { Text("Mot, pinyin ou sens") }, leadingIcon = { Icon(Icons.Outlined.Search, null) }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
    items(shown, key = { it.id }) { v -> OutlinedCard(Modifier.fillMaxWidth().clickable { nav.navigate("vocabulary/${v.id}") }) { ListItem(headlineContent = { Text(v.hanzi, fontSize = 26.sp) }, supportingContent = { Text("${PinyinFormatter.display(v.pinyin)} · ${v.meanings.replace(';', ',')}") }, trailingContent = { StatusMenu { vm.mark(v.id, Skill.VOCAB_MEANING, it) } }) } }
} }

@Composable private fun VocabularyDetail(vocabulary: fr.hanzicoach.data.VocabularyEntity, ui: AppUiState, vm: AppViewModel) {
    val glyphs = remember(vocabulary.componentIds, ui.characters) { val byId = ui.characters.associateBy { it.id }; vocabulary.componentIds.split(',').mapNotNull { byId[it]?.glyph }.joinToString(" · ") }
    val examples = remember(vocabulary.verifiedExamplesJson) { JSONArray(vocabulary.verifiedExamplesJson).let { array -> (0 until array.length()).mapNotNull { array.optJSONObject(it)?.optString("text") } } }
    LazyColumn(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        item { Text(vocabulary.hanzi, fontSize = 72.sp, fontWeight = FontWeight.Bold); Text(PinyinFormatter.display(vocabulary.pinyin), style = MaterialTheme.typography.headlineSmall); AssistChip({}, { Text("HSK ${vocabulary.level}") }) }
        item { OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text("Sens", style = MaterialTheme.typography.titleMedium); vocabulary.meanings.split(';').filter(String::isNotBlank).forEach { Text("• $it") }; if (glyphs.isNotBlank()) { HorizontalDivider(); Text("Caractères composants : $glyphs") } } } }
        if (examples.isNotEmpty()) item { OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text("Exemples vérifiés", style = MaterialTheme.typography.titleMedium); examples.forEach { Text(it) } } } }
        item { Text("État d’apprentissage", style = MaterialTheme.typography.titleMedium); listOf(Skill.VOCAB_MEANING to "Sens", Skill.VOCAB_PINYIN to "Pinyin", Skill.VOCAB_CONTEXT to "Contexte").forEach { (skill, label) -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(label, Modifier.weight(1f)); StatusMenu { vm.mark(vocabulary.id, skill, it) } } } }
    }
}

@Composable private fun StatusMenu(select: (ManualStatus) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box { IconButton({ expanded = true }) { Icon(Icons.Outlined.MoreVert, "Modifier l’état") }; DropdownMenu(expanded, { expanded = false }) {
        listOf(ManualStatus.KNOWN to "Connu", ManualStatus.REVIEW to "À revoir", ManualStatus.NOT_STUDIED to "Non étudié").forEach { (status, label) -> DropdownMenuItem({ Text(label) }, { expanded = false; select(status) }) }
    } }
}

@Composable private fun SettingsScreen(ui: AppUiState, vm: AppViewModel) {
    val settings = ui.settings; val context = LocalContext.current; val scope = rememberCoroutineScope()
    var draft by remember(settings) { mutableStateOf(settings) }
    var pendingImport by remember { mutableStateOf<ByteArray?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (!granted) draft = draft.copy(reminderEnabled = false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let { scope.launch { runCatching { context.contentResolver.openOutputStream(it)?.use { output -> output.write(vm.exportBackup()) } } } } }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { runCatching { context.contentResolver.openInputStream(it)?.use { input -> input.readBytes() } }.getOrNull()?.let { bytes -> pendingImport = bytes } } }
    pendingImport?.let { bytes -> AlertDialog(onDismissRequest = { pendingImport = null }, title = { Text("Restaurer la sauvegarde ?") }, text = { Text("La progression, l’historique et les réglages actuels seront remplacés.") }, confirmButton = { Button({ pendingImport = null; vm.importBackup(bytes) }) { Text("Restaurer") } }, dismissButton = { TextButton({ pendingImport = null }) { Text("Annuler") } }) }
    LazyColumn(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item { Text("Réglages", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
        item { Text("Niveau cible : HSK ${draft.targetLevel}"); Slider(draft.targetLevel.toFloat(), { draft = draft.copy(targetLevel = it.toInt()) }, valueRange = 1f..6f, steps = 4) }
        item { Text("Durée : ${draft.sessionMinutes} min"); Slider(draft.sessionMinutes.toFloat(), { draft = draft.copy(sessionMinutes = it.toInt()) }, valueRange = 5f..30f, steps = 4) }
        item { Text("Rétention visée : ${(draft.retention * 100).toInt()} %"); Slider(draft.retention.toFloat(), { draft = draft.copy(retention = it.toDouble()) }, valueRange = .8f..0.97f) }
        item { Row(verticalAlignment = Alignment.CenterVertically) { Text("Thème sombre", Modifier.weight(1f)); Switch(draft.darkTheme, { draft = draft.copy(darkTheme = it) }) }; Row(verticalAlignment = Alignment.CenterVertically) { Text("Rappel quotidien", Modifier.weight(1f)); Switch(draft.reminderEnabled, { enabled -> draft = draft.copy(reminderEnabled = enabled); if (enabled && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS) }) }; if (draft.reminderEnabled) { Text("Heure du rappel : ${draft.reminderHour} h"); Slider(draft.reminderHour.toFloat(), { draft = draft.copy(reminderHour = it.toInt()) }, valueRange = 6f..23f, steps = 16) } }
        item { Button({ vm.saveSettings(draft) }, Modifier.fillMaxWidth()) { Text("Enregistrer") } }
        item { HorizontalDivider(); ListItem(headlineContent = { Text("Exporter une sauvegarde") }, leadingContent = { Icon(Icons.Outlined.Upload, null) }, modifier = Modifier.fillMaxWidth()); OutlinedButton({ export.launch("hanzi-coach-backup.json") }, Modifier.fillMaxWidth()) { Text("Choisir la destination") }; ListItem(headlineContent = { Text("Importer une sauvegarde") }, leadingContent = { Icon(Icons.Outlined.Download, null) }); OutlinedButton({ import.launch(arrayOf("application/json", "text/plain")) }, Modifier.fillMaxWidth()) { Text("Choisir un fichier") } }
        ui.backupMessage?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.primary) } }
        item { Text("Données linguistiques", style = MaterialTheme.typography.titleMedium); Text("Listes HSK 3.0 : Chinese Testing International. Définitions françaises : CFDICT / chine.in (CC BY-SA 3.0). Graphiques de traits : Make Me a Hanzi (Arphic Public License).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
