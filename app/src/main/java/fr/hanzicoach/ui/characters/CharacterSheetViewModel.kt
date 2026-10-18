package fr.hanzicoach.ui.characters

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.ReviewRecorder
import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.catalog.CharacterDetail
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.data.toDomain
import fr.hanzicoach.domain.*
import fr.hanzicoach.domain.Meanings
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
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
    private val recorder: ReviewRecorder
) : ViewModel() {

    private val _state = MutableStateFlow(SheetUiState())
    val state: StateFlow<SheetUiState> = _state.asStateFlow()

    private var loading: Job? = null

    /**
     * Le modèle survit à la fiche : sans remise à zéro, ouvrir 大 après 人 montrait 人 tout entier
     * le temps du chargement — et « Je sais l'écrire » touché à ce moment-là déclarait 人. Deux
     * chargements croisés ne laissent gagner que le dernier.
     */
    fun load(charId: String) {
        loading?.cancel()
        if (_state.value.detail?.id != charId) _state.value = SheetUiState()
        loading = viewModelScope.launch {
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
                words = words.map { it.hanzi to Meanings.first(it.meanings) },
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
            recorder.applyTriage(listOf(Declaration(ref, claim)), Instant.now())
            load(detail.id)
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                CharacterSheetViewModel(container.catalog, container.progress, container.recorder)
            }
        }
    }
}
