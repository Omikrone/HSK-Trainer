package fr.hanzicoach.ui

import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.compose.*

private data class Destination(val route: String, val title: String, val icon: ImageVector)
private val destinations = listOf(
    Destination("home", "Accueil", Icons.Outlined.Home), Destination("writing", "Écriture", Icons.Outlined.Draw),
    Destination("vocabulary", "Vocabulaire", Icons.Outlined.Translate), Destination("stats", "Statistiques", Icons.Outlined.BarChart)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun HanziCoachRoot() {
    val nav = rememberNavController()
    MaterialTheme(colorScheme = lightColorScheme(primary = androidx.compose.ui.graphics.Color(0xFF9B2C2C), secondary = androidx.compose.ui.graphics.Color(0xFF365D47))) {
        Scaffold(
            topBar = { CenterAlignedTopAppBar(title = { Text("Hanzi Coach", fontWeight = FontWeight.SemiBold) }, actions = { IconButton(onClick = { nav.navigate("settings") }) { Icon(Icons.Outlined.Settings, "Réglages") } }) },
            bottomBar = { NavigationBar { val route = nav.currentBackStackEntryAsState().value?.destination?.route; destinations.forEach { destination -> NavigationBarItem(selected = route == destination.route, onClick = { nav.navigate(destination.route) { popUpTo("home"); launchSingleTop = true } }, icon = { Icon(destination.icon, null) }, label = { Text(destination.title) }) } } }
        ) { padding -> NavHost(nav, "home", Modifier.padding(padding)) {
            composable("home") { HomeScreen() }; composable("writing") { CatalogScreen(true) }; composable("vocabulary") { CatalogScreen(false) }; composable("stats") { StatsScreen() }; composable("settings") { SettingsScreen() }
        } }
    }
}

@Composable private fun HomeScreen() = LazyColumn(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    item { Text("你好，prêt pour aujourd’hui ?", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
    item { Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { Text("Séance quotidienne", style = MaterialTheme.typography.titleLarge); Text("15 min · révisions, difficultés et nouveautés"); Button(onClick = {}) { Icon(Icons.Outlined.PlayArrow, null); Spacer(Modifier.width(8.dp)); Text("Commencer") } } } }
    item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) { Metric("12", "À revoir", Modifier.weight(1f)); Metric("4 j", "Série", Modifier.weight(1f)) } }
    item { Text("Objectif HSK 1", style = MaterialTheme.typography.titleMedium); LinearProgressIndicator(progress = { .32f }, Modifier.fillMaxWidth()); Text("32 % maîtrisé", style = MaterialTheme.typography.bodySmall) }
    item { Text("L’application fonctionne entièrement hors ligne. Le catalogue installé alimente les séances adaptatives.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable private fun Metric(value: String, label: String, modifier: Modifier) = OutlinedCard(modifier) { Column(Modifier.padding(16.dp)) { Text(value, fontSize = 26.sp, fontWeight = FontWeight.Bold); Text(label) } }

@Composable private fun CatalogScreen(characters: Boolean) = Column(Modifier.fillMaxSize().padding(20.dp)) {
    Text(if (characters) "Apprendre à écrire" else "Vocabulaire HSK", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp)); Text(if (characters) "Animation des traits, entraînement guidé puis tracé libre." else "Sens, pinyin, QCM et phrases vérifiées.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(20.dp)); FilterChip(selected = true, onClick = {}, label = { Text("HSK 1") })
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Icon(if (characters) Icons.Outlined.Draw else Icons.Outlined.Translate, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.height(12.dp)); Text("Importez le catalogue HSK validé", style = MaterialTheme.typography.titleMedium); Text("Le pipeline refuse les entrées incomplètes.", color = MaterialTheme.colorScheme.onSurfaceVariant) } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun StatsScreen() = LazyColumn(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
    item { Text("Votre progression", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
    item { SingleChoiceSegmentedButtonRow { listOf("7 jours", "30 jours", "Tout").forEachIndexed { i, text -> SegmentedButton(selected = i == 0, onClick = {}, shape = SegmentedButtonDefaults.itemShape(i, 3)) { Text(text) } } } }
    item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Metric("0", "Vus", Modifier.weight(1f)); Metric("0", "Maîtrisés", Modifier.weight(1f)); Metric("0", "Difficiles", Modifier.weight(1f)) } }
    item { Text("L’activité et les erreurs apparaîtront après votre première séance.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable private fun SettingsScreen() {
    var level by remember { mutableIntStateOf(1) }; var minutes by remember { mutableFloatStateOf(15f) }; var reminder by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item { Text("Réglages", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
        item { Text("Niveau cible : HSK $level", fontWeight = FontWeight.Medium); Slider(level.toFloat(), { level = it.toInt() }, valueRange = 1f..6f, steps = 4) }
        item { Text("Durée de séance : ${minutes.toInt()} min", fontWeight = FontWeight.Medium); Slider(minutes, { minutes = it }, valueRange = 5f..30f, steps = 4) }
        item { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Rappel quotidien", fontWeight = FontWeight.Medium); Text("À 19:00", style = MaterialTheme.typography.bodySmall) }; Switch(reminder, { reminder = it }) } }
        item { HorizontalDivider(); ListItem(headlineContent = { Text("Exporter une sauvegarde") }, leadingContent = { Icon(Icons.Outlined.Upload, null) }); ListItem(headlineContent = { Text("Importer une sauvegarde") }, leadingContent = { Icon(Icons.Outlined.Download, null) }) }
    }
}
