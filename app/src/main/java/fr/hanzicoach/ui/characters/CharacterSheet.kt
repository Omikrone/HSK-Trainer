package fr.hanzicoach.ui.characters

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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.LearningRepository
import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.catalog.CharacterDetail
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.data.toDomain
import fr.hanzicoach.domain.*
import fr.hanzicoach.ui.session.GuideMode
import fr.hanzicoach.ui.session.StrokeCanvas
import fr.hanzicoach.ui.tonedPinyin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

data class SheetUiState(
    val loading: Boolean = true,
    val detail: CharacterDetail? = null,
    val strokesJson: String = "[]",
    val mediansJson: String = "[]",
    val words: List<Pair<String, String>> = emptyList(),
    val states: List<LearningState> = emptyList(),
    val claimed: Boolean = false
)

class CharacterSheetViewModel(
    private val catalog: CatalogDao,
    private val progress: ProgressDao,
    private val learning: LearningRepository
) : ViewModel() {

    private val _state = MutableStateFlow(SheetUiState())
    val state: StateFlow<SheetUiState> = _state.asStateFlow()

    fun load(charId: String) {
        viewModelScope.launch {
            val detail = catalog.detail(charId)
            val graphics = catalog.graphics(charId)
            val words = catalog.wordsContaining(charId, limit = 8)
            val states = progress.statesFor(charId).map { it.toDomain() }
            val claims = progress.activeClaimsOnce().any { it.charId == charId }
            _state.value = SheetUiState(
                loading = false,
                detail = detail,
                strokesJson = graphics?.strokesJson ?: "[]",
                mediansJson = graphics?.mediansJson ?: "[]",
                words = words.map { it.hanzi to it.meanings.split(';').first() },
                states = states,
                claimed = claims
            )
        }
    }

    /** « Je le connais déjà » depuis la fiche : même amorçage que le triage, pour un seul caractère. */
    fun declareKnown(claim: Claim) {
        val detail = _state.value.detail ?: return
        viewModelScope.launch {
            val ref = CharacterRef(detail.id, detail.level, detail.writeLevel, 0, detail.strokeCount)
            learning.applyTriage(listOf(Declaration(ref, claim)), Instant.now())
            load(detail.id)
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                CharacterSheetViewModel(container.catalog, container.progress, container.learning)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharacterSheet(
    charId: String,
    onDismiss: () -> Unit,
    viewModel: CharacterSheetViewModel = viewModel(factory = CharacterSheetViewModel.Factory)
) {
    LaunchedEffect(charId) { viewModel.load(charId) }
    val state by viewModel.state.collectAsStateWithLifecycle()

    ModalBottomSheet(onDismissRequest = onDismiss) {
        val detail = state.detail
        if (state.loading || detail == null) {
            Box(Modifier.fillMaxWidth().height(200.dp), Alignment.Center) { CircularProgressIndicator() }
            return@ModalBottomSheet
        }

        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(detail.glyph, fontSize = 68.sp, fontWeight = FontWeight.Bold)
            Text(tonedPinyin(detail.pinyin), style = MaterialTheme.typography.headlineSmall)
            Text(
                detail.meanings.split(';').filter { it.isNotBlank() }.joinToString(" · "),
                textAlign = TextAlign.Center
            )
            AssistChip({}, { Text("HSK ${detail.level} · ${detail.strokeCount} traits") })

            StrokeCanvas(
                strokesJson = state.strokesJson,
                mediansJson = state.mediansJson,
                mode = GuideMode.ANIMATE,
                showHint = false,
                onProgress = {},
                modifier = Modifier.widthIn(max = 260.dp)
            )

            if (detail.decomposition != null || detail.radical != null) {
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        detail.radical?.let { Text("Radical : $it") }
                        detail.decomposition?.let { Text("Décomposition : $it") }
                    }
                }
            }

            if (state.words.isNotEmpty()) {
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Mots contenant ce caractère", style = MaterialTheme.typography.labelLarge)
                        state.words.forEach { (hanzi, meaning) -> Text("$hanzi — $meaning") }
                    }
                }
            }

            // Ce que le standard exige de ce caractère-ci. C'est la question qu'on se pose en
            // ouvrant cette fiche depuis la grille — « celui-là, faut-il savoir l'écrire ? » — et
            // la seule réponse qui ne se devine pas : elle vient des deux listes officielles, pas
            // du niveau.
            state.detail?.let { detail ->
                Text(
                    detail.writeLevel?.let { "Demandé à l'écrit au HSK $it" }
                        ?: "Lecture seule : le HSK ne demande jamais de savoir l'écrire",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            SrsStatus(state.states)

            if (state.states.isEmpty() && !state.claimed) {
                Text(
                    "Vous connaissez déjà ce caractère ? Il entrera en révision pour être confirmé, pas ignoré.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ viewModel.declareKnown(Claim.RECOGNISED) }, Modifier.weight(1f)) {
                        Text("Je le reconnais")
                    }
                    Button({ viewModel.declareKnown(Claim.WRITTEN) }, Modifier.weight(1f)) {
                        Text("Je sais l'écrire")
                    }
                }
            }
        }
    }
}

@Composable
private fun SrsStatus(states: List<LearningState>) {
    if (states.isEmpty()) {
        Text("Jamais étudié", color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val now = Instant.now()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("État d'apprentissage", style = MaterialTheme.typography.labelLarge)
        states.sortedBy { it.skill.ordinal }.forEach { state ->
            val days = Duration.between(now, state.dueAt).toDays()
            val due = when {
                days <= 0L -> "à revoir maintenant"
                days == 1L -> "demain"
                days < 30L -> "dans $days jours"
                else -> "dans ${days / 30} mois"
            }
            val label = when (state.skill) {
                Skill.RECOGNITION -> "Reconnaissance"
                Skill.WRITING -> "Écriture"
                Skill.TONE -> "Prononciation"
                // Cette fiche ne montre que des états de caractère ; ni la production de mot ni
                // la phrase à trou n'y apparaissent, mais le `when` doit rester exhaustif.
                Skill.WORD_PRODUCTION -> "Vocabulaire"
                Skill.CLOZE -> "Phrase"
            }
            Text("$label · $due", style = MaterialTheme.typography.bodyMedium)
        }
    }
}
