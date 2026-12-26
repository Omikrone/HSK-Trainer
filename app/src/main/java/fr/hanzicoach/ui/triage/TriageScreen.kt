package fr.hanzicoach.ui.triage

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.ui.GlyphCell
import fr.hanzicoach.ui.glyphStyle
import fr.hanzicoach.ui.plural
import fr.hanzicoach.ui.progress.ImportControl

/** Couleurs fixes, hors composition : une case de grille ne doit rien coûter de plus. */
private fun markColor(mark: TriageMark): Color = when (mark) {
    TriageMark.UNKNOWN -> Color(0xFFE4E1DE)
    TriageMark.RECOGNISED -> Color(0xFF81C784)
    TriageMark.WRITTEN -> Color(0xFF2E7D32)
}

/**
 * Ce que l'utilisateur connaît déjà, caractère par caractère.
 *
 * [firstRun] distingue l'installation, où l'écran ouvre sur la suite (« Je débute » tant que rien
 * n'est coché, puis « Continuer »), d'un triage relancé depuis les réglages, qui se clôt par
 * « Terminer ».
 */
@Composable
fun TriageScreen(
    onDone: () -> Unit,
    firstRun: Boolean = false,
    viewModel: TriageViewModel = viewModel(factory = TriageViewModel.Factory)
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.recognisedCount > 0) {
                        Text(
                            plural(state.recognisedCount, "connu", "connus") +
                                (if (state.writtenCount > 0) ", dont ${state.writtenCount} à l'écrit" else ""),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Button(
                        onClick = { viewModel.finish(onDone) },
                        enabled = !state.saving,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Text(
                            when {
                                state.saving -> "Enregistrement…"
                                !firstRun -> "Terminer"
                                state.recognisedCount == 0 -> "Je débute"
                                else -> "Continuer"
                            }
                        )
                    }
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Ce que tu connais déjà", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "Touche les caractères connus, deux fois si tu sais les écrire. " +
                        "Ils reviendront vite pour être confirmés.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // La seconde façon de déclarer son niveau, et la plus exacte quand elle est
                // possible : une sauvegarde sait ce que le triage ne fait que supposer. Elle
                // n'était offerte que tout au fond de l'onglet Progrès, là où quelqu'un qui
                // vient d'installer l'application ne va pas — de sorte qu'une réinstallation
                // commençait par cocher à la main ce que le fichier disait déjà.
                ImportControl(
                    onImported = onDone,
                    keepGoal = true,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            PrimaryScrollableTabRow(selectedTabIndex = state.level - 1) {
                (1..6).forEach { level ->
                    Tab(state.level == level, onClick = { viewModel.selectLevel(level) }, text = { Text("HSK $level") })
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton({ viewModel.markAll(TriageMark.RECOGNISED) }, Modifier.weight(1f)) {
                    Text("Tout reconnaître", textAlign = TextAlign.Center)
                }
                OutlinedButton({ viewModel.markAll(TriageMark.UNKNOWN) }, Modifier.weight(1f)) {
                    Text("Tout décocher", textAlign = TextAlign.Center)
                }
            }

            Legend()

            if (state.loading) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                return@Column
            }

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 56.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(state.cells, key = { it.id }) { cell ->
                    val mark = state.marks[cell.id] ?: TriageMark.UNKNOWN
                    GlyphCell(
                        glyph = cell.glyph,
                        background = markColor(mark),
                        style = glyphStyle(onDarkBackground = mark == TriageMark.WRITTEN)
                    ) {
                        viewModel.cycle(cell.id)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend() = FlowRow(
    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp)
) {
    listOf(
        TriageMark.UNKNOWN to "Inconnu",
        TriageMark.RECOGNISED to "Je le reconnais",
        TriageMark.WRITTEN to "Je sais l'écrire"
    ).forEach { (mark, label) ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.size(11.dp).clip(RoundedCornerShape(3.dp)).background(markColor(mark)))
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
    }
}
