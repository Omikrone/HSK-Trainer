package fr.hanzicoach.ui.lexicon

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.domain.LevelProgression
import fr.hanzicoach.ui.ItemStage
import fr.hanzicoach.ui.LocalHanziColors
import fr.hanzicoach.ui.StageMark
import fr.hanzicoach.ui.plural
import fr.hanzicoach.ui.tonedPinyin

/**
 * Le lexique : caractères et mots dans un seul onglet, une seule recherche (« 天, tian ou ciel »),
 * trois segments et la légende des stades (docs/REFONTE.md).
 *
 * Sans recherche, on parcourt un niveau à la fois ; une recherche porte sur tous les niveaux du
 * segment. « À reprendre » réunit caractères et mots de tous niveaux.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LexiconScreen(
    onOpenItem: (String) -> Unit,
    viewModel: LexiconViewModel = viewModel(factory = LexiconViewModel.Factory)
) {
    // Les onglets gardent leur ViewModel : relire les états à chaque retour, après une séance.
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text(
            "Lexique",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 16.dp, bottom = 12.dp)
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val segments = LexiconSegment.entries
            segments.forEachIndexed { index, segment ->
                SegmentedButton(
                    selected = segment == state.segment,
                    onClick = { viewModel.selectSegment(segment) },
                    shape = SegmentedButtonDefaults.itemShape(index, segments.size),
                    icon = {}
                ) { Text(segment.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        OutlinedTextField(
            value = viewModel.query,
            onValueChange = viewModel::search,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            placeholder = { Text("天, tian ou ciel") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                if (viewModel.query.isNotEmpty()) {
                    IconButton(onClick = { viewModel.search("") }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Effacer")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() })
        )
        if (state.showsLevels) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (level in 1..LevelProgression.LAST_LEVEL) {
                    FilterChip(
                        selected = level == state.level,
                        onClick = { viewModel.selectLevel(level) },
                        label = { Text("HSK $level") }
                    )
                }
            }
        }
        Legend(
            count = if (state.loading) null else state.items.size,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.items.isEmpty() -> Text(
                    if (state.segment == LexiconSegment.RETAKE && state.query.isBlank()) "Rien à reprendre"
                    else "Rien trouvé",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center)
                )
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(if (state.segment == LexiconSegment.CHARACTERS) 66.dp else 96.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(state.items, key = { (if (it.isWord) "w:" else "c:") + it.id }) { item ->
                        LexiconCell(item = item, onClick = { onOpenItem(item.id) })
                    }
                }
            }
        }
    }
}

/** Une case : hanzi, pinyin, et le premier sens entre parenthèses ; le stade dans le coin. */
@Composable
private fun LexiconCell(item: LexiconItem, onClick: () -> Unit) {
    val colors = LocalHanziColors.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, colors.line),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box {
            StageMark(item.stage, Modifier.align(Alignment.TopEnd).padding(5.dp), size = 8.dp)
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    item.hanzi,
                    fontSize = if (item.isWord) 21.sp else 28.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (item.isWord) AnnotatedString(item.pinyin) else tonedPinyin(item.pinyin),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                // Toujours une ligne, même vide : les cases d'une rangée gardent la même hauteur.
                Text(
                    if (item.meaning.isBlank()) "" else "(${item.meaning})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/** La légende des stades, et à droite le nombre d'éléments affichés (rien pendant le chargement). */
@Composable
private fun Legend(count: Int?, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        for (stage in listOf(ItemStage.FRAGILE, ItemStage.LEARNING, ItemStage.SOLID)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StageMark(stage)
                Text(
                    stage.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.weight(1f))
        if (count != null) Text(
            plural(count, "élément", "éléments"),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
