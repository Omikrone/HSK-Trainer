package fr.hanzicoach.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.LearningRepository
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.data.UserSettings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class SettingsViewModel(
    private val repository: SettingsRepository,
    private val learning: LearningRepository
) : ViewModel() {

    val settings: StateFlow<UserSettings?> =
        repository.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Le rythme de vocabulaire qui découle du réglage des caractères, ou `null` tant qu'il n'est
     * pas connu.
     *
     * Il n'est pas réglable, mais il est montré : sans cela, le nombre de mots proposés chaque
     * jour changerait de niveau en niveau sans que rien ne l'annonce, et rien ne dirait qu'il
     * suit le curseur juste au-dessus.
     */
    val wordsPerDay: StateFlow<Int?> = repository.settings
        // Le niveau est lu tel qu'il est enregistré, sans passer par `currentLevel` : celui-ci
        // peut écrire le niveau franchi, et une écriture déclenchée par la lecture du même flux
        // se rappellerait elle-même.
        .map { learning.wordsPerDay(it.targetLevel.coerceIn(1, 6), it.newCharsPerDay) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Relit avant d'écrire plutôt que de repartir de l'état affiché : deux réglages changés coup
     * sur coup partiraient sinon de la même copie, et le second effacerait le premier.
     */
    fun update(change: (UserSettings) -> UserSettings) {
        viewModelScope.launch { repository.update(change(repository.settings.first())) }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                SettingsViewModel(container.settings, container.learning)
            }
        }
    }
}

/**
 * Tous les réglages, une fois l'application installée.
 *
 * L'installation ne demande plus que la durée d'une séance : c'est le seul choix qu'on puisse
 * faire avant d'avoir travaillé une seule carte. Le rythme quotidien, lui, ne se règle bien
 * qu'après quelques jours — quand on sait ce que cinq caractères par jour coûtent vraiment — et
 * c'est ici qu'on vient le corriger.
 *
 * Chaque réglage s'enregistre seul, sans bouton « Valider » : les curseurs n'écrivent qu'au
 * relâchement du doigt, faute de quoi un seul glissement produirait des dizaines d'écritures
 * dans DataStore.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onRestartTriage: () -> Unit,
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory)
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val wordsPerDay by viewModel.wordsPerDay.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Paramètres") },
                navigationIcon = {
                    IconButton(onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") }
                },
                windowInsets = WindowInsets(0)
            )
        }
    ) { padding ->
        val current = settings
        if (current == null) {
            Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }

        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Group("Rythme quotidien")
            SliderSetting(
                title = "Nouveaux caractères par jour",
                value = current.newCharsPerDay,
                range = 1..15,
                help = "Cinq par jour font environ mille cinq cents caractères en un an, révisions comprises.",
                onCommit = { value -> viewModel.update { it.copy(newCharsPerDay = value) } }
            )
            WordPaceNote(wordsPerDay)
            SliderSetting(
                title = "Nouvelles phrases par jour",
                value = current.newSentencesPerDay,
                range = 0..15,
                help = "Les phrases à trou se tapent au clavier chinois, à la fin de la séance. " +
                    "Ce sont elles qui enseignent les particules — 的, 了, 吗 — qu'aucune glose ne " +
                    "peut décrire. Mettez zéro si vous n'avez pas de clavier chinois.",
                onCommit = { value -> viewModel.update { it.copy(newSentencesPerDay = value) } }
            )

            Group("Séance")
            SliderSetting(
                title = "Durée d'une séance",
                value = current.sessionMinutes,
                range = 5..45,
                step = 5,
                format = { "$it min" },
                help = "La durée sert à estimer la charge du jour ; une séance commencée va toujours " +
                    "jusqu'au bout de ses cartes.",
                onCommit = { value -> viewModel.update { it.copy(sessionMinutes = value) } }
            )
            SliderSetting(
                title = "Exigence de mémorisation",
                // La rétention est une probabilité, montrée en pourcentage : c'est la part de ce
                // qu'on veut encore savoir au moment où la révision revient.
                value = (current.retention * 100).roundToInt(),
                range = 80..95,
                step = 5,
                format = { "$it %" },
                help = "Plus l'exigence est haute, plus les révisions reviennent tôt — et plus elles " +
                    "sont nombreuses. Quatre-vingt-dix pour cent est le réglage usuel.",
                onCommit = { value -> viewModel.update { it.copy(retention = value / 100.0) } }
            )

            Group("Affichage")
            SwitchSetting(
                title = "Thème sombre",
                help = "Pour travailler le soir sans s'éblouir.",
                checked = current.darkTheme,
                onChange = { value -> viewModel.update { it.copy(darkTheme = value) } }
            )

            Group("Caractères déjà connus")
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Reprendre le triage permet de déclarer d'autres caractères comme déjà reconnus " +
                            "ou déjà écrits. Ce qui a été travaillé n'est pas effacé.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onRestartTriage, Modifier.fillMaxWidth().heightIn(min = 46.dp)) {
                        Text("Reprendre le triage")
                    }
                }
            }
        }
    }
}

/**
 * Le rythme du vocabulaire, montré et non réglé.
 *
 * Il se déduit de deux choses : le nombre de caractères par jour choisi juste au-dessus, et ce
 * que le niveau en cours compte de mots par caractère. Un curseur de plus n'aurait pas de bonne
 * position — le HSK 1 demande 0,6 mot par caractère, le HSK 6 en demande 3,7 —, et un niveau ne
 * se franchit plus tant que son vocabulaire n'est pas su.
 */
@Composable
private fun WordPaceNote(wordsPerDay: Int?) = OutlinedCard(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Nouveaux mots par jour", style = MaterialTheme.typography.titleMedium)
            Text(
                wordsPerDay?.toString() ?: "…",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Text(
            "Calé automatiquement sur le rythme des caractères, pour que le vocabulaire du niveau " +
                "s'achève en même temps que ses caractères — les niveaux élevés en comptent " +
                "jusqu'à quatre par caractère. Un mot n'arrive qu'une fois tous ses caractères " +
                "sus, et la durée de séance borne ce qui entre réellement chaque jour.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun Group(title: String) =
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)

/** Silence à observer après le dernier mouvement du curseur avant d'enregistrer. */
private const val COMMIT_DELAY_MILLIS = 350L

/**
 * Un réglage chiffré.
 *
 * La valeur affichée suit le doigt ; elle ne s'enregistre qu'une fois le curseur immobile. Le
 * curseur émet une valeur par pixel parcouru, et les écrire toutes ferait autant d'allers-retours
 * au disque.
 *
 * L'enregistrement est déclenché par la valeur affichée, et non par `onValueChangeFinished` :
 * une tape directe sur la piste déplace le curseur sans jamais appeler ce rappel, si bien que la
 * valeur montrée et la valeur enregistrée divergeaient — et que quitter l'écran défaisait le
 * réglage qu'on venait de faire.
 */
@Composable
private fun SliderSetting(
    title: String,
    value: Int,
    range: IntRange,
    help: String,
    step: Int = 1,
    format: (Int) -> String = { it.toString() },
    onCommit: (Int) -> Unit
) {
    // Réamorcé dès que la valeur enregistrée change : c'est ce qui remet le curseur en place
    // après un import de sauvegarde, sans quoi il garderait la position d'avant.
    var position by remember(value) { mutableFloatStateOf(value.toFloat()) }
    val shown = (position / step).roundToInt() * step

    LaunchedEffect(shown) {
        if (shown != value) {
            delay(COMMIT_DELAY_MILLIS)
            onCommit(shown)
        }
    }

    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(format(shown), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            Slider(
                value = position,
                onValueChange = { position = it },
                valueRange = range.first.toFloat()..range.last.toFloat(),
                // Un cran par valeur atteignable, moins les deux bornes.
                steps = ((range.last - range.first) / step - 1).coerceAtLeast(0)
            )
            Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SwitchSetting(title: String, help: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    OutlinedCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked, onChange)
        }
    }
