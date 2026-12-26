package fr.hanzicoach.ui.progress

import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import fr.hanzicoach.data.BackupRepository
import fr.hanzicoach.ui.GhostButton
import fr.hanzicoach.ui.Panel
import fr.hanzicoach.ui.PanelTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

data class BackupUiState(
    val busy: Boolean = false,
    val message: String? = null,
    val failed: Boolean = false
)

/**
 * Sauvegarde et restauration du fichier de progression.
 *
 * Le fichier est choisi par le sélecteur de documents du système : l'application n'a ainsi
 * aucune permission de stockage à demander, et l'utilisateur reste libre de déposer sa
 * sauvegarde là où elle survivra à une réinstallation — un Drive, une carte SD, un partage.
 */
class BackupViewModel(
    private val backup: BackupRepository,
    private val resolver: ContentResolver
) : ViewModel() {

    private val _state = MutableStateFlow(BackupUiState())
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    fun export(target: Uri) = perform("Sauvegarde impossible") {
        val bytes = backup.export()
        // Mode « wt » : le sélecteur peut rendre un fichier existant, qu'il faut tronquer.
        // Sans cela, réécrire par-dessus une sauvegarde plus longue laisserait sa fin en place
        // et produirait un JSON invalide.
        val written = resolver.openOutputStream(target, "wt")
            ?: error("fichier inaccessible en écriture")
        written.use { it.write(bytes) }
        "Sauvegarde enregistrée."
    }

    fun import(source: Uri, keepGoal: Boolean = false, onImported: () -> Unit) =
        perform("Restauration impossible", onImported) {
        val bytes = resolver.openInputStream(source)?.use { it.readBytes() }
            ?: error("fichier illisible")
        backup.import(bytes, keepGoal)
        "Progression restaurée."
    }

    private fun perform(failure: String, onSuccess: () -> Unit = {}, block: suspend () -> String) {
        if (_state.value.busy) return
        _state.value = BackupUiState(busy = true)
        viewModelScope.launch {
            _state.value = try {
                val message = withContext(Dispatchers.IO) { block() }
                onSuccess()
                BackupUiState(message = message)
            } catch (t: Throwable) {
                BackupUiState(message = "$failure : ${t.message ?: "erreur inconnue"}", failed = true)
            }
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp
                BackupViewModel(app.container.backup, app.contentResolver)
            }
        }
    }
}

/**
 * « Mes données », dans les réglages : sauvegarder la progression dans un fichier, ou la
 * restaurer depuis un fichier — au même format qu'avant la refonte.
 */
@Composable
fun BackupSection(
    onImported: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BackupViewModel = viewModel(factory = BackupViewModel.Factory)
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirming by rememberSaveable { mutableStateOf(false) }

    val exportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let(viewModel::export) }

    // Aucun filtre de type : selon le fournisseur, un même `.json` est annoncé
    // `application/json`, `text/plain` ou `application/octet-stream`. Filtrer griserait la
    // sauvegarde chez ceux qui choisissent mal, sans recours possible pour l'utilisateur.
    val importPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { viewModel.import(it, onImported = onImported) } }

    Panel(modifier) {
        PanelTitle("Mes données")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton(
                "Sauvegarder",
                onClick = { exportPicker.launch(defaultFileName()) },
                modifier = Modifier.weight(1f),
                enabled = !state.busy
            )
            GhostButton(
                "Restaurer",
                onClick = { confirming = true },
                modifier = Modifier.weight(1f),
                enabled = !state.busy
            )
        }
        BackupStatus(state)
    }

    if (confirming) AlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text("Remplacer la progression ?") },
        text = { Text("La progression actuelle sera remplacée par celle du fichier.") },
        confirmButton = {
            TextButton(onClick = {
                confirming = false
                importPicker.launch(arrayOf("*/*"))
            }) { Text("Choisir le fichier") }
        },
        dismissButton = {
            TextButton(onClick = { confirming = false }) { Text("Annuler") }
        }
    )
}

/** La barre pendant le travail, puis une ligne : fait, ou pourquoi c'est impossible. */
@Composable
private fun BackupStatus(state: BackupUiState) {
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    state.message?.let { message ->
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = if (state.failed) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Nom proposé au sélecteur : daté, pour que plusieurs sauvegardes cohabitent sans se noyer. */
private fun defaultFileName() = "hanzi-coach-${LocalDate.now()}.json"

/**
 * Le bouton d'import seul, avec sa confirmation, pour les écrans qui n'ont pas d'export à offrir.
 *
 * C'est le triage qui s'en sert : déclarer ce qu'on sait en cochant des centaines de cases n'a
 * aucun intérêt quand on a déjà un fichier qui le dit.
 */
@Composable
fun ImportControl(
    onImported: () -> Unit,
    keepGoal: Boolean,
    modifier: Modifier = Modifier,
    viewModel: BackupViewModel = viewModel(factory = BackupViewModel.Factory)
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirming by rememberSaveable { mutableStateOf(false) }

    val importPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { viewModel.import(it, keepGoal, onImported) } }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GhostButton("Importer une sauvegarde", onClick = { confirming = true }, enabled = !state.busy)
        BackupStatus(state)
    }

    if (confirming) AlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text("Importer une sauvegarde ?") },
        text = {
            Text(
                if (keepGoal) "La progression du fichier remplacera l'actuelle. Votre objectif est gardé."
                else "La progression du fichier remplacera l'actuelle."
            )
        },
        confirmButton = {
            TextButton(onClick = {
                confirming = false
                importPicker.launch(arrayOf("*/*"))
            }) { Text("Choisir le fichier") }
        },
        dismissButton = { TextButton(onClick = { confirming = false }) { Text("Annuler") } }
    )
}
