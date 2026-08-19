package fr.hanzicoach.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Grid4x4
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.ui.characters.CharacterGridScreen
import fr.hanzicoach.ui.characters.CharacterSheet
import fr.hanzicoach.ui.session.SessionScreen
import fr.hanzicoach.ui.today.TodayScreen
import fr.hanzicoach.ui.today.TodayViewModel

/** Les trois espaces de l'application. L'ordre est celui de la barre du bas. */
enum class Tab(val label: String, val icon: ImageVector) {
    TODAY("Aujourd'hui", Icons.Outlined.Today),
    CHARACTERS("Caractères", Icons.Outlined.Grid4x4),
    PROGRESS("Progrès", Icons.AutoMirrored.Outlined.ShowChart)
}

@Composable
fun HanziCoachRoot() {
    var tab by rememberSaveable { mutableStateOf(Tab.TODAY) }
    // La séance occupe tout l'écran, barre de navigation comprise : rien ne doit distraire
    // pendant les quinze minutes d'étude.
    var inSession by rememberSaveable { mutableStateOf(false) }
    var openedCharacter by rememberSaveable { mutableStateOf<String?>(null) }

    HanziCoachTheme {
        if (inSession) {
            val todayViewModel: TodayViewModel = viewModel(factory = TodayViewModel.Factory)
            SessionScreen(onFinished = {
                inSession = false
                todayViewModel.refresh()
            })
            return@HanziCoachTheme
        }

        Scaffold(
            bottomBar = {
                NavigationBar {
                    Tab.entries.forEach { entry ->
                        NavigationBarItem(
                            selected = tab == entry,
                            onClick = { tab = entry },
                            icon = { Icon(entry.icon, contentDescription = null) },
                            label = { Text(entry.label, maxLines = 1) }
                        )
                    }
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when (tab) {
                    Tab.TODAY -> TodayScreen(onStartSession = { inSession = true })
                    Tab.CHARACTERS -> CharacterGridScreen(onOpenCharacter = { openedCharacter = it })
                    Tab.PROGRESS -> Placeholder("Progression")
                }
                openedCharacter?.let { charId ->
                    CharacterSheet(charId = charId, onDismiss = { openedCharacter = null })
                }
            }
        }
    }
}

@Composable
private fun Placeholder(title: String) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    Text(title, style = MaterialTheme.typography.headlineSmall)
}
