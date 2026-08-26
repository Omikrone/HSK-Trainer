package fr.hanzicoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Grid4x4
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.data.UserSettings
import fr.hanzicoach.ui.characters.CharacterGridScreen
import fr.hanzicoach.ui.characters.CharacterSheet
import fr.hanzicoach.ui.onboarding.OnboardingScreen
import fr.hanzicoach.ui.progress.ProgressScreen
import fr.hanzicoach.ui.session.SessionMode
import fr.hanzicoach.ui.session.SessionScreen
import fr.hanzicoach.ui.settings.SettingsScreen
import fr.hanzicoach.ui.today.TodayScreen
import fr.hanzicoach.ui.today.TodayViewModel
import fr.hanzicoach.ui.triage.TriageScreen
import fr.hanzicoach.ui.words.WordGridScreen
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import androidx.lifecycle.viewModelScope

/** Les quatre espaces de l'application. L'ordre est celui de la barre du bas. */
enum class Tab(val label: String, val icon: ImageVector) {
    TODAY("Aujourd'hui", Icons.Outlined.Today),
    CHARACTERS("Caractères", Icons.Outlined.Grid4x4),
    WORDS("Mots", Icons.Outlined.Translate),
    PROGRESS("Progrès", Icons.AutoMirrored.Outlined.ShowChart)
}

/** Ce que l'application doit afficher en premier, selon l'avancement de l'installation. */
private enum class Stage { LOADING, ONBOARDING, TRIAGE, MAIN }

class RootViewModel(settingsRepository: SettingsRepository) : ViewModel() {
    val settings: StateFlow<UserSettings?> = settingsRepository.settings
        .map { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                RootViewModel(container.settings)
            }
        }
    }
}

@Composable
fun HanziCoachRoot(rootViewModel: RootViewModel = viewModel(factory = RootViewModel.Factory)) {
    val settings by rootViewModel.settings.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.TODAY) }
    // La séance occupe tout l'écran, barre de navigation comprise : rien ne doit distraire
    // pendant les quinze minutes d'étude. Non nul = une séance est en cours, et laquelle.
    var session by rememberSaveable { mutableStateOf<SessionMode?>(null) }
    // Compte les lancements : chacun doit donner une séance neuve, jamais la reprise de la
    // précédente. C'est ce qui permet d'en enchaîner plusieurs dans la même journée.
    var sessionRun by rememberSaveable { mutableIntStateOf(0) }
    var openedCharacter by rememberSaveable { mutableStateOf<String?>(null) }
    // Permet de relancer le triage depuis l'application, sans repasser par l'installation.
    var retriage by rememberSaveable { mutableStateOf(false) }
    // Les paramètres couvrent tout l'écran plutôt qu'un onglet de plus : on n'y vient que pour
    // régler quelque chose, et la barre du bas garde ses quatre espaces d'étude.
    var settingsOpen by rememberSaveable { mutableStateOf(false) }

    val stage = when {
        settings == null -> Stage.LOADING
        !settings!!.onboardingComplete -> Stage.ONBOARDING
        retriage || !settings!!.triageComplete -> Stage.TRIAGE
        else -> Stage.MAIN
    }

    HanziCoachTheme(darkTheme = settings?.darkTheme ?: false) {
        // Une seule application des encarts système, ici, pour toute l'application.
        //
        // `windowInsetsPadding` les consomme au passage : les Scaffold et la barre de navigation
        // imbriqués n'ajoutent donc pas un second décalage. Les bandes laissées aux barres du
        // téléphone prennent la couleur de fond du thème, ce qui évite qu'un liseré blanc
        // apparaisse en mode sombre.
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            when {
                stage == Stage.LOADING ->
                    Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }

                stage == Stage.ONBOARDING -> OnboardingScreen(onContinue = {})

                stage == Stage.TRIAGE -> TriageScreen(onDone = { retriage = false })

                session != null -> {
                    val todayViewModel: TodayViewModel = viewModel(factory = TodayViewModel.Factory)
                    SessionScreen(
                        onFinished = {
                            session = null
                            todayViewModel.refresh()
                        },
                        mode = session!!,
                        runId = sessionRun
                    )
                }

                settingsOpen -> SettingsScreen(
                    onBack = { settingsOpen = false },
                    // Le triage remplit tout l'écran à son tour : le laisser s'ouvrir par-dessus
                    // les paramètres ferait revenir ceux-ci une fois le triage terminé.
                    onRestartTriage = { settingsOpen = false; retriage = true }
                )

                else -> MainScaffold(
                    tab = tab,
                    onTabChange = { tab = it },
                    onOpenSettings = { settingsOpen = true },
                    onStartSession = { sessionRun++; session = it },
                    onOpenCharacter = { openedCharacter = it },
                    openedCharacter = openedCharacter,
                    onDismissSheet = { openedCharacter = null }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(
    tab: Tab,
    onTabChange: (Tab) -> Unit,
    onOpenSettings: () -> Unit,
    onStartSession: (SessionMode) -> Unit,
    onOpenCharacter: (String) -> Unit,
    openedCharacter: String?,
    onDismissSheet: () -> Unit
) = Scaffold(
    // Barre sans titre : chaque espace porte déjà le sien, et il ne s'agit que de poser
    // l'accès aux paramètres là où on le cherche — en haut à droite.
    topBar = {
        TopAppBar(
            title = {},
            actions = {
                IconButton(onOpenSettings) { Icon(Icons.Outlined.Settings, "Paramètres") }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            windowInsets = WindowInsets(0)
        )
    },
    bottomBar = {
        NavigationBar {
            Tab.entries.forEach { entry ->
                NavigationBarItem(
                    selected = tab == entry,
                    onClick = { onTabChange(entry) },
                    icon = { Icon(entry.icon, contentDescription = null) },
                    label = { Text(entry.label, maxLines = 1) }
                )
            }
        }
    }
) { padding ->
    Box(Modifier.fillMaxSize().padding(padding)) {
        when (tab) {
            Tab.TODAY -> TodayScreen(onStartSession = onStartSession)
            Tab.CHARACTERS -> CharacterGridScreen(onOpenCharacter = onOpenCharacter)
            Tab.WORDS -> WordGridScreen()
            Tab.PROGRESS -> ProgressScreen(onOpenCharacter = onOpenCharacter)
        }
        openedCharacter?.let { charId ->
            CharacterSheet(charId = charId, onDismiss = onDismissSheet)
        }
    }
}
