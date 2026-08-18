package fr.hanzicoach.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.*
import fr.hanzicoach.data.UserSettings
import fr.hanzicoach.domain.*
import kotlinx.coroutines.launch

private data class Destination(val route: String, val title: String, val icon: ImageVector)
private val destinations = listOf(Destination("home", "Accueil", Icons.Outlined.Home), Destination("writing", "Écriture", Icons.Outlined.Draw), Destination("vocabulary", "Vocabulaire", Icons.Outlined.Translate), Destination("stats", "Statistiques", Icons.Outlined.BarChart))

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun HanziCoachRoot(vm: AppViewModel = hiltViewModel()) {
    val ui by vm.state.collectAsStateWithLifecycle(); val nav = rememberNavController()
    val colors = if (ui.settings.darkTheme) darkColorScheme(primary = androidx.compose.ui.graphics.Color(0xFFFFB3AC)) else lightColorScheme(primary = androidx.compose.ui.graphics.Color(0xFF9B2C2C), secondary = androidx.compose.ui.graphics.Color(0xFF365D47))
    MaterialTheme(colorScheme = colors) {
        if (ui.loading) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else if (!ui.settings.onboardingComplete) Onboarding(ui, vm)
        else Scaffold(
            topBar = { CenterAlignedTopAppBar(title = { Text("Hanzi Coach", fontWeight = FontWeight.SemiBold) }, actions = { IconButton(onClick = { nav.navigate("settings") }) { Icon(Icons.Outlined.Settings, "Réglages") } }) },
            bottomBar = { NavigationBar { val route = nav.currentBackStackEntryAsState().value?.destination?.route; destinations.forEach { d -> NavigationBarItem(route == d.route, { nav.navigate(d.route) { popUpTo("home"); launchSingleTop = true } }, { Icon(d.icon, null) }, label = { Text(d.title) }) } } }
        ) { padding -> NavHost(nav, "home", Modifier.padding(padding)) {
            composable("home") { HomeScreen(ui, nav) }; composable("writing") { CharacterCatalog(ui, vm, nav) }; composable("vocabulary") { VocabularyCatalog(ui, vm) }; composable("stats") { StatsScreen(ui) }
            composable("settings") { SettingsScreen(ui, vm) }; composable("session") { SessionScreen(vm, nav) }
            composable("character/{id}") { entry -> ui.characters.firstOrNull { it.id == entry.arguments?.getString("id") }?.let { WritingScreen(it, vm) } }
        } }
    }
}

@Composable private fun Onboarding(ui: AppUiState, vm: AppViewModel) {
    val settings = ui.settings
    var level by remember { mutableIntStateOf(settings.targetLevel) }
    var diagnostic by remember { mutableStateOf(false) }
    var index by remember { mutableIntStateOf(0) }
    var answer by remember { mutableStateOf("") }
    val questions = ui.characters.filter { it.level <= level }.take(6)
    if (diagnostic && index < questions.size) {
        val item = questions[index]; val accepted = item.meanings.split(';').map(AnswerNormalizer::french)
        Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Diagnostic ${index + 1}/${questions.size}", style = MaterialTheme.typography.titleMedium); Spacer(Modifier.height(20.dp)); Text(item.glyph, fontSize = 76.sp)
            OutlinedTextField(answer, { answer = it }, label = { Text("Sens en français") }, modifier = Modifier.fillMaxWidth()); Spacer(Modifier.height(16.dp))
            Button({ val known = AnswerNormalizer.french(answer) in accepted; vm.mark(item.id, Skill.CHARACTER_RECOGNITION, if (known) ManualStatus.KNOWN else ManualStatus.REVIEW); answer = ""; index++ }, enabled = answer.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Valider") }
        }
        return
    }
    if (diagnostic && index >= questions.size) { LaunchedEffect(Unit) { vm.saveSettings(settings.copy(targetLevel = level, onboardingComplete = true)) }; Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return }
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("欢迎！", fontSize = 56.sp); Text("Bienvenue dans Hanzi Coach", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp)); Text("Choisissez votre niveau cible. Vous pourrez le modifier à tout moment.", textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(28.dp)); Text("HSK $level", style = MaterialTheme.typography.titleLarge); Slider(level.toFloat(), { level = it.toInt() }, valueRange = 1f..6f, steps = 4)
        Button(onClick = { diagnostic = true }, Modifier.fillMaxWidth()) { Text("Faire le diagnostic") }
        TextButton(onClick = { vm.saveSettings(settings.copy(targetLevel = level, onboardingComplete = true)) }) { Text("Passer pour le moment") }
    }
}

@Composable private fun HomeScreen(ui: AppUiState, nav: NavHostController) = LazyColumn(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    item { Text("你好，prêt pour aujourd’hui ?", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
    item { Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { Text("Séance quotidienne", style = MaterialTheme.typography.titleLarge); Text("${ui.settings.sessionMinutes} min · révisions, difficultés et nouveautés"); Button(onClick = { nav.navigate("session") }, enabled = ui.characters.isNotEmpty()) { Icon(Icons.Outlined.PlayArrow, null); Spacer(Modifier.width(8.dp)); Text("Commencer") } } } }
    item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) { Metric(ui.due.toString(), "À revoir", Modifier.weight(1f)); Metric(ui.difficult.toString(), "Difficiles", Modifier.weight(1f)) } }
    item { val seen = ui.states.map { it.itemId }.distinct().size; val total = ui.characters.size + ui.vocabulary.size; Text("Objectif HSK ${ui.settings.targetLevel}", style = MaterialTheme.typography.titleMedium); LinearProgressIndicator(progress = { if (total == 0) 0f else seen.toFloat() / total }, Modifier.fillMaxWidth()); Text("$seen éléments vus sur $total", style = MaterialTheme.typography.bodySmall) }
}

@Composable private fun Metric(value: String, label: String, modifier: Modifier) = OutlinedCard(modifier) { Column(Modifier.padding(16.dp)) { Text(value, fontSize = 26.sp, fontWeight = FontWeight.Bold); Text(label) } }

@Composable private fun CharacterCatalog(ui: AppUiState, vm: AppViewModel, nav: NavHostController) = LazyColumn(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    item { Text("Apprendre à écrire", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold); Text("${ui.characters.size} caractères disponibles jusqu’au HSK ${ui.settings.targetLevel}", color = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.height(8.dp)) }
    items(ui.characters, key = { it.id }) { c -> OutlinedCard(Modifier.fillMaxWidth().clickable { nav.navigate("character/${c.id}") }) { ListItem(headlineContent = { Text(c.glyph, fontSize = 34.sp) }, supportingContent = { Text("${c.pinyin} · ${c.meanings.replace(';', ',')}") }, trailingContent = { StatusMenu { vm.mark(c.id, Skill.CHARACTER_RECOGNITION, it) } }) } }
}

@Composable private fun VocabularyCatalog(ui: AppUiState, vm: AppViewModel) = LazyColumn(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    item { Text("Vocabulaire HSK", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold); Text("Sens et pinyin disponibles hors ligne", color = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.height(8.dp)) }
    items(ui.vocabulary, key = { it.id }) { v -> OutlinedCard(Modifier.fillMaxWidth()) { ListItem(headlineContent = { Text(v.hanzi, fontSize = 26.sp) }, supportingContent = { Text("${v.pinyin} · ${v.meanings.replace(';', ',')}") }, trailingContent = { StatusMenu { vm.mark(v.id, Skill.VOCAB_MEANING, it) } }) } }
}

@Composable private fun StatusMenu(select: (ManualStatus) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box { IconButton({ expanded = true }) { Icon(Icons.Outlined.MoreVert, "Modifier l’état") }; DropdownMenu(expanded, { expanded = false }) {
        listOf(ManualStatus.KNOWN to "Connu", ManualStatus.REVIEW to "À revoir", ManualStatus.NOT_STUDIED to "Non étudié").forEach { (status, label) -> DropdownMenuItem({ Text(label) }, { expanded = false; select(status) }) }
    } }
}

@Composable private fun StatsScreen(ui: AppUiState) = LazyColumn(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
    item { Text("Votre progression", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
    item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Metric(ui.states.size.toString(), "Compétences", Modifier.weight(1f)); Metric(ui.due.toString(), "Dues", Modifier.weight(1f)); Metric(ui.difficult.toString(), "Difficiles", Modifier.weight(1f)) } }
    item { Text("Activité récente", style = MaterialTheme.typography.titleMedium) }
    if (ui.recent.isEmpty()) item { Text("Aucune révision enregistrée.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
    items(ui.recent, key = { it.id }) { event -> ListItem(headlineContent = { Text(event.itemId) }, supportingContent = { Text(event.skill.replace('_', ' ').lowercase()) }, trailingContent = { Icon(if (event.finalSuccess) Icons.Outlined.CheckCircle else Icons.Outlined.Cancel, null, tint = if (event.finalSuccess) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error) }) }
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
        item { Row(verticalAlignment = Alignment.CenterVertically) { Text("Thème sombre", Modifier.weight(1f)); Switch(draft.darkTheme, { draft = draft.copy(darkTheme = it) }) }; Row(verticalAlignment = Alignment.CenterVertically) { Text("Rappel quotidien à ${draft.reminderHour} h", Modifier.weight(1f)); Switch(draft.reminderEnabled, { enabled -> draft = draft.copy(reminderEnabled = enabled); if (enabled && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS) }) } }
        item { Button({ vm.saveSettings(draft) }, Modifier.fillMaxWidth()) { Text("Enregistrer") } }
        item { HorizontalDivider(); ListItem(headlineContent = { Text("Exporter une sauvegarde") }, leadingContent = { Icon(Icons.Outlined.Upload, null) }, modifier = Modifier.fillMaxWidth()); OutlinedButton({ export.launch("hanzi-coach-backup.json") }, Modifier.fillMaxWidth()) { Text("Choisir la destination") }; ListItem(headlineContent = { Text("Importer une sauvegarde") }, leadingContent = { Icon(Icons.Outlined.Download, null) }); OutlinedButton({ import.launch(arrayOf("application/json", "text/plain")) }, Modifier.fillMaxWidth()) { Text("Choisir un fichier") } }
        ui.backupMessage?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.primary) } }
    }
}

@Composable private fun SessionScreen(vm: AppViewModel, nav: NavHostController) {
    val ui by vm.state.collectAsStateWithLifecycle(); val plan = remember { vm.plan() }; var index by remember { mutableIntStateOf(0) }; var answer by remember { mutableStateOf("") }; var checked by remember { mutableStateOf<Boolean?>(null) }; val started = remember { System.currentTimeMillis() }
    if (index >= plan.questions.size) { Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Icon(Icons.Outlined.Celebration, null, Modifier.size(64.dp)); Text("Séance terminée", style = MaterialTheme.typography.headlineMedium); Spacer(Modifier.height(16.dp)); Button({ nav.popBackStack() }) { Text("Retour à l’accueil") } } }; return }
    val question = plan.questions[index]; val character = ui.characters.firstOrNull { it.id == question.item.id }; val vocab = ui.vocabulary.firstOrNull { it.id == question.item.id }; val prompt = character?.glyph ?: vocab?.hanzi.orEmpty(); val accepted = (character?.meanings ?: vocab?.meanings).orEmpty().split(';').map(AnswerNormalizer::french)
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        LinearProgressIndicator(progress = { index.toFloat() / plan.questions.size }, Modifier.fillMaxWidth()); Spacer(Modifier.height(28.dp)); Text("Que signifie… ?", style = MaterialTheme.typography.titleMedium); Text(prompt, fontSize = 72.sp)
        OutlinedTextField(answer, { answer = it; checked = null }, label = { Text("Sens en français") }, enabled = checked == null, modifier = Modifier.fillMaxWidth())
        checked?.let { ok -> Spacer(Modifier.height(12.dp)); Text(if (ok) "Bonne réponse" else "Réponse attendue : ${accepted.joinToString(" ou ")}", color = if (ok) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(20.dp)); if (checked == null) Button({ checked = AnswerNormalizer.french(answer) in accepted }, enabled = answer.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Valider") } else {
            if (checked == false) TextButton({ vm.answer(question, false, answer, System.currentTimeMillis() - started, corrected = true); index++; answer = ""; checked = null }) { Text("J’avais bon") }
            Button({ vm.answer(question, checked == true, answer, System.currentTimeMillis() - started); index++; answer = ""; checked = null }, Modifier.fillMaxWidth()) { Text("Continuer") }
        }
    }
}
