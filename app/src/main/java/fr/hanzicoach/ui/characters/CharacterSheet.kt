package fr.hanzicoach.ui.characters

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.domain.Meanings
import fr.hanzicoach.ui.ItemStage
import fr.hanzicoach.ui.LocalHanziColors
import fr.hanzicoach.ui.SpeakButton
import fr.hanzicoach.ui.StageMark
import fr.hanzicoach.ui.session.GuideMode
import fr.hanzicoach.ui.session.StrokeCanvas
import fr.hanzicoach.ui.tonedPinyin
import kotlinx.coroutines.launch

/**
 * La fiche d'un caractère ou d'un mot, en feuille du bas : ce qu'il est, où il en est, de quoi il
 * est fait et où on le retrouve. Une pastille « Mots » ou « Caractères » ouvre la fiche voisine à
 * la place de celle-ci ([onOpen]). Se ferme par le X, le voile ou le retour.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharacterSheet(
    itemId: String,
    onOpen: (String) -> Unit,
    onDismiss: () -> Unit,
    viewModel: CharacterSheetViewModel = viewModel(factory = CharacterSheetViewModel.Factory)
) {
    LaunchedEffect(itemId) { viewModel.load(itemId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // Le X referme comme le voile : la feuille descend, puis disparaît.
    val close: () -> Unit = {
        scope.launch { sheetState.hide() }.invokeOnCompletion { if (!sheetState.isVisible) onDismiss() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        scrimColor = Color.Black.copy(alpha = 0.4f),
        dragHandle = { BottomSheetDefaults.DragHandle(width = 40.dp, height = 4.dp) }
    ) {
        when {
            // La fiche précédente reste en mémoire le temps d'une image : ne pas la montrer.
            state.loading || state.itemId != itemId ->
                Box(Modifier.fillMaxWidth().height(200.dp), Alignment.Center) { CircularProgressIndicator() }
            state.hanzi.isEmpty() -> NotFound(close)
            else -> SheetContent(state, onOpen, close)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SheetContent(state: SheetUiState, onOpen: (String) -> Unit, onClose: () -> Unit) {
    val hasStrokes = !state.isWord && state.strokesJson != "[]"
    var showStrokes by rememberSaveable(state.itemId) { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Header(state, hasStrokes, onToggleStrokes = { showStrokes = !showStrokes }, onClose = onClose)

        // Le tracé s'ouvre en touchant le caractère : pas de bouton ni de texte de plus.
        if (hasStrokes && showStrokes) {
            StrokeCanvas(
                strokesJson = state.strokesJson,
                mediansJson = state.mediansJson,
                mode = GuideMode.ANIMATE,
                showHint = false,
                onProgress = {},
                modifier = Modifier.align(Alignment.CenterHorizontally).widthIn(max = 220.dp)
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StagePill(state.stage)
            Text(
                state.due,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (state.parts.isNotEmpty()) {
            Section("Composé de") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.parts.forEachIndexed { index, part ->
                        if (index > 0) {
                            Text(
                                "+",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                        }
                        PartTile(part)
                    }
                }
            }
        }

        if (state.links.isNotEmpty()) {
            Section(if (state.isWord) "Caractères" else "Mots") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.links.forEach { link -> LinkPill(link, onClick = { onOpen(link.id) }) }
                }
            }
        }

        state.skills?.let { skills ->
            Section("Acquis") {
                SkillRow("Sens") { StagePill(skills.meaning) }
                SkillRow("Ton") { StagePill(skills.tone) }
                SkillRow("Écriture") {
                    // Rien d'appris et rien de demandé : l'étape « Nouveau » ferait croire à un retard.
                    if (!skills.writingDemanded && skills.writing == ItemStage.NEW) {
                        Text(
                            "hors HSK ${skills.horizon}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        StagePill(skills.writing)
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(state: SheetUiState, hasStrokes: Boolean, onToggleStrokes: () -> Unit, onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        val long = state.hanzi.codePointCount(0, state.hanzi.length) > 3
        Text(
            state.hanzi,
            fontSize = if (long) 40.sp else 56.sp,
            fontWeight = FontWeight.Bold,
            modifier = if (hasStrokes) Modifier.clickable(onClickLabel = "Voir le tracé", onClick = onToggleStrokes) else Modifier
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tonedPinyin(state.pinyin),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f, fill = false)
                )
                SpeakButton(state.hanzi)
            }
            if (state.meanings.isNotBlank()) {
                Text(
                    "(${Meanings.summary(state.meanings)})",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = "Fermer") }
    }
}

@Composable
private fun NotFound(onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Fiche introuvable", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = "Fermer") }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { heading() }
        )
        content()
    }
}

/** L'étape, comme dans le Lexique : la marque (aucune pour « Nouveau »), puis son nom. */
@Composable
private fun StagePill(stage: ItemStage) {
    Surface(
        shape = RoundedCornerShape(50),
        color = Color.Transparent,
        border = BorderStroke(1.dp, LocalHanziColors.current.line)
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (stage != ItemStage.NEW) StageMark(stage)
            Text(stage.label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun PartTile(part: SheetPart) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(part.glyph, fontSize = 26.sp)
            if (part.meaning.isNotEmpty()) {
                Text(
                    "(${part.meaning})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun LinkPill(link: SheetLink, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = Color.Transparent,
        border = BorderStroke(1.5.dp, LocalHanziColors.current.line),
        modifier = Modifier.heightIn(min = 48.dp)
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(link.hanzi, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (link.meaning.isNotEmpty()) {
                Text(
                    "(${link.meaning})",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SkillRow(label: String, trailing: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        trailing()
    }
}
