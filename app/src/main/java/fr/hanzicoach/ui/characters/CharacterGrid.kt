package fr.hanzicoach.ui.characters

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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.ui.GlyphCell
import fr.hanzicoach.ui.glyphStyle

/**
 * État de maîtrise d'un caractère, tel qu'il colore sa case.
 *
 * L'échelle suit la stabilité FSRS plutôt qu'un simple « vu / pas vu » : c'est la seule mesure
 * qui distingue un caractère revu hier d'un caractère réellement ancré.
 */
enum class Mastery(val label: String) {
    UNSEEN("Non vu"),
    STRUGGLING("En difficulté"),
    LEARNING("En cours"),
    SOLID("Solide"),
    MASTERED("Maîtrisé")
}

/**
 * Couleurs fixes, hors composition : appelées une fois par case visible, elles n'ont aucune
 * raison d'ouvrir un groupe de recomposition ni de lire le thème.
 */
fun masteryColor(mastery: Mastery): Color = when (mastery) {
    // Gris neutre explicite : surfaceVariant est teinté de rouge par la palette de
    // l'application, ce qui faisait ressembler « non vu » à un état d'erreur.
    Mastery.UNSEEN -> Color(0xFFE4E1DE)
    Mastery.STRUGGLING -> Color(0xFFE57373)
    Mastery.LEARNING -> Color(0xFFFFB74D)
    Mastery.SOLID -> Color(0xFF81C784)
    Mastery.MASTERED -> Color(0xFF2E7D32)
}

/** Les deux fonds les plus sombres appellent un glyphe clair. */
private fun masteryGlyphStyle(mastery: Mastery) =
    glyphStyle(onDarkBackground = mastery == Mastery.MASTERED || mastery == Mastery.STRUGGLING)

@Composable
fun CharacterGridScreen(
    onOpenCharacter: (String) -> Unit,
    viewModel: CharacterGridViewModel = viewModel(factory = CharacterGridViewModel.Factory)
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        PrimaryScrollableTabRow(selectedTabIndex = state.level - 1) {
            (1..6).forEach { level ->
                Tab(
                    selected = state.level == level,
                    onClick = { viewModel.selectLevel(level) },
                    text = { Text("HSK $level") }
                )
            }
        }

        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text(
                "${state.validated} validés · ${state.masteredCount} maîtrisés sur ${state.cells.size}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            // Ce que le standard demande de ce niveau, dit une fois pour toute la grille : le HSK
            // ne fait tracer qu'une partie de ce qu'il fait lire — aucun caractère au HSK 1, 150
            // par niveau à partir du HSK 3 — et c'est ici qu'on vient le vérifier.
            Text(
                if (state.toWriteCount > 0)
                    "Le HSK en demande ${state.toWriteCount} à l'écrit ; les autres se lisent " +
                        "seulement, et portent un point."
                else "Le HSK ne demande aucun de ces caractères à l'écrit : ils se lisent seulement.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            val total = state.cells.size.coerceAtLeast(1).toFloat()
            LevelBar(validated = state.validated / total, mastered = state.masteredCount / total)
            Spacer(Modifier.height(4.dp))
            Text(
                "Validé : retrouvé au moins une fois — c'est ce que compte l'accueil. " +
                    "Maîtrisé : tient depuis trois semaines.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(state.cells, key = { it.id }) { cell ->
                val mastery = state.masteryOf(cell.id)
                // Le point marque ce qui ne se trace pas. C'est le petit signe qui manque le plus
                // ici : deux cases vertes côte à côte ne veulent pas dire la même chose selon que
                // le standard exige le tracé ou la seule lecture.
                Box(contentAlignment = Alignment.TopEnd) {
                    GlyphCell(cell.glyph, masteryColor(mastery), masteryGlyphStyle(mastery)) {
                        onOpenCharacter(cell.id)
                    }
                    if (!state.demandsWriting(cell)) Box(
                        Modifier.padding(5.dp).size(6.dp)
                            .background(
                                masteryGlyphStyle(mastery).color.copy(alpha = .45f),
                                androidx.compose.foundation.shape.CircleShape
                            )
                    )
                }
            }
        }
    }
}

/**
 * L'avancement du niveau en deux tons : ce qui est validé, et, plus sombre, ce qui est maîtrisé.
 *
 * Deux barres superposées plutôt qu'une : la validée porte la piste, la maîtrisée se pose dessus
 * sans en avoir. La maîtrisée est bornée par la validée — on ne maîtrise que ce qu'on a validé,
 * et une case qui dirait le contraire ne ferait que dépasser d'un trait incompréhensible.
 */
@Composable
private fun LevelBar(validated: Float, mastered: Float) = Box(Modifier.fillMaxWidth()) {
    LinearProgressIndicator(
        progress = { validated.coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth(),
        color = masteryColor(Mastery.MASTERED).copy(alpha = .35f),
        // La piste par défaut est verte dans ce thème : une barre à zéro semblait pleine.
        trackColor = masteryColor(Mastery.UNSEEN),
        gapSize = 0.dp,
        drawStopIndicator = {}
    )
    LinearProgressIndicator(
        progress = { mastered.coerceIn(0f, validated.coerceIn(0f, 1f)) },
        modifier = Modifier.fillMaxWidth(),
        color = masteryColor(Mastery.MASTERED),
        trackColor = Color.Transparent,
        gapSize = 0.dp,
        drawStopIndicator = {}
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend() = FlowRow(
    Modifier.fillMaxWidth().padding(horizontal = 20.dp),
    horizontalArrangement = Arrangement.spacedBy(10.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp)
) {
    Mastery.entries.forEach { mastery ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.size(11.dp).clip(RoundedCornerShape(3.dp)).background(masteryColor(mastery)))
            Text(mastery.label, style = MaterialTheme.typography.labelSmall)
        }
    }
}
