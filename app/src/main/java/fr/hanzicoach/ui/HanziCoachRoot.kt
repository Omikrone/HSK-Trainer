package fr.hanzicoach.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.ThemeMode
import fr.hanzicoach.ui.characters.CharacterSheet
import fr.hanzicoach.ui.exam.ExamScreen
import fr.hanzicoach.ui.lexicon.LexiconScreen
import fr.hanzicoach.ui.onboarding.DurationScreen
import fr.hanzicoach.ui.onboarding.GoalScreen
import fr.hanzicoach.ui.progress.ProgressScreen
import fr.hanzicoach.ui.session.SessionMode
import fr.hanzicoach.ui.session.SessionScreen
import fr.hanzicoach.ui.settings.SettingsScreen
import fr.hanzicoach.ui.today.TodayScreen
import fr.hanzicoach.ui.today.TodayViewModel
import fr.hanzicoach.ui.triage.TriageScreen

/**
 * Les quatre espaces de l'application. L'ordre est celui de la barre du bas.
 *
 * Les réglages y ont leur onglet, comme le veut la maquette : ils n'ont plus de barre du haut
 * ni d'écran à part, et les caractères et les mots partagent l'onglet « Lexique ».
 */
enum class Tab(val label: String, val icon: ImageVector) {
    TODAY("Aujourd'hui", Icons.Outlined.Home),
    LEXICON("Lexique", Icons.AutoMirrored.Outlined.MenuBook),
    PROGRESS("Progrès", Icons.Outlined.BarChart),
    SETTINGS("Réglages", Icons.Outlined.Tune)
}

/** Ce que l'application doit afficher en premier, selon l'avancement de l'installation. */
private enum class Stage { LOADING, GOAL, TRIAGE, DURATION, MAIN }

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
    // L'élément (caractère ou mot) dont la fiche est ouverte, par-dessus l'onglet.
    var openedItem by rememberSaveable { mutableStateOf<String?>(null) }
    // Permet de relancer le triage depuis l'application, sans repasser par l'installation.
    var retriage by rememberSaveable { mutableStateOf(false) }
    // Le HSK blanc occupe tout l'écran pour la même raison qu'une séance, et une de plus : il est
    // chronométré. Non nul = un examen est en cours, et pour quel niveau.
    var exam by rememberSaveable { mutableStateOf<Int?>(null) }
    // Même compteur que pour les séances, et pour la même raison : chaque lancement doit donner
    // une copie neuve, jamais la reprise de la précédente.
    var examRun by rememberSaveable { mutableIntStateOf(0) }

    // L'installation se lit dans les trois drapeaux déjà là, sans en ajouter un quatrième :
    // l'objectif d'abord, le niveau du moment ensuite, la durée en dernier — c'est le seul ordre
    // où chaque question puisse recevoir une réponse fondée, la durée dépendant de ce que les
    // deux premières ont appris.
    val stage = when {
        settings == null -> Stage.LOADING
        settings!!.goalLevel == 0 -> Stage.GOAL
        retriage || !settings!!.triageComplete -> Stage.TRIAGE
        !settings!!.onboardingComplete -> Stage.DURATION
        else -> Stage.MAIN
    }

    // « Auto » suit le téléphone, y compris quand il bascule pendant que l'application est ouverte.
    val darkTheme = when (settings?.theme) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        else -> isSystemInDarkTheme()
    }
    // La voix vit avec l'application. L'option « Son » coupée, aucun haut-parleur ne paraît.
    val context = LocalContext.current
    val speech = remember(context) { (context.applicationContext as HanziCoachApp).container.speech }
    HanziCoachTheme(darkTheme = darkTheme) {
        CompositionLocalProvider(LocalSpeech provides speech.takeIf { settings?.soundEnabled == true }) {
            // Une seule application des encarts système, ici, pour toute l'application.
            //
            // `windowInsetsPadding` les consomme au passage : les Scaffold et la barre de
            // navigation imbriqués n'ajoutent donc pas un second décalage. Les bandes laissées aux
            // barres du téléphone prennent la couleur de fond du thème, ce qui évite qu'un liseré
            // blanc apparaisse en mode sombre.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                when {
                    stage == Stage.LOADING ->
                        Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }

                    stage == Stage.GOAL -> GoalScreen(onContinue = {})

                    stage == Stage.TRIAGE -> {
                        // Relancé depuis les réglages, le triage se quitte sans rien enregistrer ;
                        // pendant l'installation, il n'y a rien derrière où revenir.
                        BackHandler(enabled = retriage && settings!!.triageComplete) { retriage = false }
                        TriageScreen(firstRun = !settings!!.triageComplete, onDone = { retriage = false })
                    }

                    // « Commencer » lance la première séance sans repasser par Aujourd'hui. La
                    // séance demandée ne paraît qu'une fois l'installation close, avec la durée
                    // qui vient d'être enregistrée.
                    stage == Stage.DURATION -> DurationScreen(
                        onContinue = { sessionRun++; session = SessionMode.DAILY }
                    )

                    exam != null -> {
                        val todayViewModel: TodayViewModel = viewModel(factory = TodayViewModel.Factory)
                        ExamScreen(
                            level = exam!!,
                            runId = examRun,
                            onClose = {
                                exam = null
                                todayViewModel.refresh()
                            }
                        )
                    }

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

                    else -> MainScaffold(
                        tab = tab,
                        onTabChange = { tab = it },
                        // Le triage remplit tout l'écran à son tour ; une fois fini, on retrouve
                        // l'onglet « Réglages », d'où il a été lancé.
                        onRestartTriage = { retriage = true },
                        onStartSession = { sessionRun++; session = it },
                        onStartExam = { examRun++; exam = it },
                        onOpenItem = { openedItem = it },
                        openedItem = openedItem,
                        onDismissSheet = { openedItem = null }
                    )
                }
            }
        }
    }
}

@Composable
private fun MainScaffold(
    tab: Tab,
    onTabChange: (Tab) -> Unit,
    onRestartTriage: () -> Unit,
    onStartSession: (SessionMode) -> Unit,
    onStartExam: (Int) -> Unit,
    onOpenItem: (String) -> Unit,
    openedItem: String?,
    onDismissSheet: () -> Unit
) {
    // « Retour » ramène d'abord à « Aujourd'hui », la porte d'entrée, avant de quitter.
    BackHandler(enabled = tab != Tab.TODAY) { onTabChange(Tab.TODAY) }

    Scaffold(
        bottomBar = {
            // Barre sobre : un filet au-dessus, la pastille rouge pâle et le libellé en gras
            // pour l'onglet ouvert, rien d'autre.
            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                    Tab.entries.forEach { entry ->
                        val selected = tab == entry
                        NavigationBarItem(
                            selected = selected,
                            onClick = { onTabChange(entry) },
                            icon = { Icon(entry.icon, contentDescription = null) },
                            label = {
                                Text(
                                    entry.label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                Tab.TODAY -> TodayScreen(onStartSession = onStartSession, onOpenItem = onOpenItem)
                Tab.LEXICON -> LexiconScreen(onOpenItem = onOpenItem)
                Tab.PROGRESS -> ProgressScreen(onOpenItem = onOpenItem)
                Tab.SETTINGS -> SettingsScreen(onRestartTriage = onRestartTriage, onStartExam = onStartExam)
            }
            // Une pastille de la fiche ouvre une autre fiche à la place, sans refermer la feuille.
            openedItem?.let { id ->
                CharacterSheet(itemId = id, onOpen = onOpenItem, onDismiss = onDismissSheet)
            }
        }
    }
}
