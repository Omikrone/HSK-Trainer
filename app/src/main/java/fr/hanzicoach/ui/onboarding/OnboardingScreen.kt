package fr.hanzicoach.ui.onboarding

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.domain.LevelProgression
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class OnboardingViewModel(private val settingsRepository: SettingsRepository) : ViewModel() {
    fun save(sessionMinutes: Int, onSaved: () -> Unit) {
        viewModelScope.launch {
            val settings = settingsRepository.settings.first()
            settingsRepository.update(
                settings.copy(
                    targetLevel = LevelProgression.FIRST_LEVEL,
                    sessionMinutes = sessionMinutes,
                    onboardingComplete = true
                )
            )
            onSaved()
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                OnboardingViewModel(container.settings)
            }
        }
    }
}

/**
 * Une seule question, puis le triage.
 *
 * La V1 enchaînait huit questions de diagnostic sur quatre compétences, et pouvait se terminer
 * en silence quand elle manquait d'items. Le triage manuel donne un signal bien plus riche —
 * quelques centaines de caractères plutôt que huit — pour un effort comparable.
 *
 * Aucun niveau visé n'est demandé : le parcours commence au HSK 1 et s'ouvre tout seul sur le
 * niveau suivant (voir [LevelProgression]). Ne reste ici que le temps qu'on est prêt à y passer
 * chaque jour : c'est le seul réglage sur lequel on ait un avis avant d'avoir travaillé une
 * seule carte. Le rythme quotidien — combien de caractères, de mots et de phrases neufs — ne se
 * règle plus du tout : il se recalcule chaque jour sur le retard et la réussite observés, et les
 * paramètres n'en gardent qu'une intensité à trois positions
 * (voir [fr.hanzicoach.domain.PaceController] et [fr.hanzicoach.ui.settings.SettingsScreen]).
 */
@Composable
fun OnboardingScreen(
    onContinue: () -> Unit,
    viewModel: OnboardingViewModel = viewModel(factory = OnboardingViewModel.Factory)
) {
    var minutes by remember { mutableIntStateOf(15) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Spacer(Modifier.height(16.dp))
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(104.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Text("汉", fontSize = 56.sp, color = MaterialTheme.colorScheme.primary)
            }
        }
        Text("Hanzi Coach", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "Apprendre les caractères chinois, un peu chaque jour.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Setting("Durée d'une séance", "$minutes min") {
            Slider(minutes.toFloat(), { minutes = it.toInt() }, valueRange = 5f..45f, steps = 7)
            Text(
                "Combien de temps par jour vous voulez y passer. C'est la seule chose à décider : " +
                    "le nombre de nouveaux caractères, mots et phrases par jour ne se règle pas, " +
                    "il s'ajuste tout seul sur votre retard et vos oublis.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Button(
            onClick = { viewModel.save(minutes, onContinue) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
        ) {
            Text("Continuer")
        }
        Text(
            "Vous commencerez par le HSK 1 ; le niveau suivant s'ouvrira une fois tous ses caractères validés. " +
                "Vous pourrez ensuite indiquer les caractères que vous connaissez déjà, pour ne pas repartir de zéro.",
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun Setting(title: String, value: String, content: @Composable ColumnScope.() -> Unit) =
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            content()
        }
    }
