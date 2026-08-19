package fr.hanzicoach.ui.characters

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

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

@Composable
fun masteryColor(mastery: Mastery): Color = when (mastery) {
    // Gris neutre explicite : surfaceVariant est teinté de rouge par la palette de
    // l'application, ce qui faisait ressembler « non vu » à un état d'erreur.
    Mastery.UNSEEN -> Color(0xFFE4E1DE)
    Mastery.STRUGGLING -> Color(0xFFE57373)
    Mastery.LEARNING -> Color(0xFFFFB74D)
    Mastery.SOLID -> Color(0xFF81C784)
    Mastery.MASTERED -> Color(0xFF2E7D32)
}

@Composable
private fun masteryTextColor(mastery: Mastery): Color = when (mastery) {
    Mastery.UNSEEN -> MaterialTheme.colorScheme.onSurfaceVariant
    Mastery.MASTERED, Mastery.STRUGGLING -> Color.White
    else -> Color(0xFF1B1B1B)
}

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
                "${state.masteredCount} maîtrisés sur ${state.cells.size}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { if (state.cells.isEmpty()) 0f else state.masteredCount.toFloat() / state.cells.size },
                modifier = Modifier.fillMaxWidth(),
                color = masteryColor(Mastery.MASTERED),
                // La piste par défaut est verte dans ce thème : une barre à zéro semblait pleine.
                trackColor = Color(0xFFE4E1DE),
                drawStopIndicator = {}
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
                Box(
                    Modifier
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(masteryColor(mastery))
                        .clickable { onOpenCharacter(cell.id) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(cell.glyph, fontSize = 24.sp, color = masteryTextColor(mastery))
                }
            }
        }
    }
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
