package fr.hanzicoach.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.PathParser
import fr.hanzicoach.data.CharacterEntity
import fr.hanzicoach.domain.Point
import fr.hanzicoach.domain.PinyinFormatter
import fr.hanzicoach.domain.StrokeMatcher
import kotlinx.coroutines.delay
import org.json.JSONArray

private enum class WritingMode { ANIMATION, GUIDED, FREE }

@Composable
fun CharacterRecallCard(character: CharacterEntity, onComplete: (initialSuccess: Boolean, corrected: Boolean) -> Unit) {
    val expected = remember(character.mediansJson) { parseMedians(character.mediansJson) }
    val drawn = remember(character.id) { mutableStateListOf<List<Point>>() }
    val current = remember(character.id) { mutableStateListOf<Point>() }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var revealed by remember(character.id) { mutableStateOf(false) }
    var initialSuccess by remember(character.id) { mutableStateOf(false) }
    var corrected by remember(character.id) { mutableStateOf(false) }
    var feedback by remember(character.id) { mutableStateOf<String?>(null) }
    val meanings = remember(character.meanings) { character.meanings.split(';').map(String::trim).filter(String::isNotBlank).joinToString(" ; ") }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(if (revealed) "Flash-card" else "Quel caractère correspond à…", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        ElevatedCard(Modifier.fillMaxWidth().widthIn(max = 620.dp), colors = CardDefaults.elevatedCardColors(containerColor = if (revealed) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (revealed) {
                    Text(character.glyph, fontSize = 78.sp, fontWeight = FontWeight.Bold)
                    Text(PinyinFormatter.display(character.pinyin), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                    HorizontalDivider()
                    Text(meanings, style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                } else Text(meanings, style = MaterialTheme.typography.headlineSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        if (!revealed) {
            Text("Tracez le caractère de mémoire", color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton({ initialSuccess = false; revealed = true }) { Text("Passer et révéler la carte") }
            Card(Modifier.fillMaxWidth().widthIn(max = 620.dp).heightIn(max = 300.dp).aspectRatio(1f, matchHeightConstraintsFirst = true)) {
                val ink = MaterialTheme.colorScheme.primary
                Canvas(Modifier.fillMaxSize().onSizeChanged { canvasSize = it }.pointerInput(character.id, canvasSize) {
                    detectDragGestures(onDragStart = { current.clear(); current += it.normalized(canvasSize) }, onDrag = { change, _ -> change.consume(); current += change.position.normalized(canvasSize) }, onDragEnd = { if (current.size >= 2) drawn += current.toList(); current.clear() }, onDragCancel = { current.clear() })
                }) {
                    drawLine(Color.LightGray, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 2f); drawLine(Color.LightGray, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2f)
                    drawLine(Color.LightGray, Offset.Zero, Offset(size.width, size.height), 1f); drawLine(Color.LightGray, Offset(size.width, 0f), Offset(0f, size.height), 1f)
                    (drawn + listOf(current.toList())).forEach { stroke -> stroke.zipWithNext().forEach { (a, b) -> drawLine(ink, Offset(a.x * size.width, a.y * size.height), Offset(b.x * size.width, b.y * size.height), 12f, cap = StrokeCap.Round) } }
                }
            }
            feedback?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
            BoxWithConstraints(Modifier.fillMaxWidth().widthIn(max = 620.dp)) {
                if (maxWidth < 390.dp) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RecallActions(drawn.isNotEmpty(), { drawn.clear(); feedback = null }, { val result = StrokeMatcher().validate(expected, drawn.toList()); if (result.accepted) { initialSuccess = true; revealed = true } else feedback = errorText(result.error?.name) })
                } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ drawn.clear(); feedback = null }, Modifier.weight(1f), enabled = drawn.isNotEmpty()) { Text("Effacer") }
                    Button({ val result = StrokeMatcher().validate(expected, drawn.toList()); if (result.accepted) { initialSuccess = true; revealed = true } else feedback = errorText(result.error?.name) }, Modifier.weight(1f), enabled = drawn.isNotEmpty()) { Text("Vérifier") }
                }
            }
        } else {
            Text(if (initialSuccess || corrected) "Bien joué, le tracé est reconnu." else "Prenez un instant pour mémoriser la réponse.", textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = if (initialSuccess || corrected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant)
            if (!initialSuccess && !corrected) TextButton({ corrected = true }) { Text("J’avais bon") }
            Button({ onComplete(initialSuccess, corrected) }, Modifier.fillMaxWidth().widthIn(max = 620.dp).heightIn(min = 52.dp)) { Text("Continuer") }
        }
    }
}

@Composable private fun RecallActions(canCheck: Boolean, clear: () -> Unit, check: () -> Unit) {
    OutlinedButton(clear, Modifier.fillMaxWidth(), enabled = canCheck) { Text("Effacer le tracé") }
    Button(check, Modifier.fillMaxWidth(), enabled = canCheck) { Text("Vérifier") }
}

@Composable
fun WritingScreen(character: CharacterEntity, vm: AppViewModel, onSessionSuccess: ((hints: Int) -> Unit)? = null) {
    var mode by remember { mutableStateOf(WritingMode.ANIMATION) }
    var animatedStroke by remember(character.id) { mutableIntStateOf(0) }
    var failures by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<String?>(null) }
    val started = remember { System.currentTimeMillis() }
    val paths = remember(character.strokesJson) { JSONArray(character.strokesJson).let { a -> (0 until a.length()).map { PathParser.createPathFromPathData(a.getString(it)) } } }
    val expected = remember(character.mediansJson) { parseMedians(character.mediansJson) }
    val drawn = remember { mutableStateListOf<List<Point>>() }
    val current = remember { mutableStateListOf<Point>() }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(mode, character.id) {
        if (mode == WritingMode.ANIMATION) {
            animatedStroke = 0
            while (animatedStroke < paths.size) { delay(450); animatedStroke++ }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(character.glyph, fontSize = 48.sp, fontWeight = FontWeight.Bold)
        Text("${PinyinFormatter.display(character.pinyin)} · ${character.meanings.replace(';', ',')}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        SingleChoiceSegmentedButtonRow {
            listOf(WritingMode.ANIMATION to "Ordre", WritingMode.GUIDED to "Guidé", WritingMode.FREE to "Libre").forEachIndexed { index, (value, label) ->
                SegmentedButton(mode == value, { mode = value; drawn.clear(); current.clear(); result = null }, SegmentedButtonDefaults.itemShape(index, 3)) { Text(label) }
            }
        }
        Spacer(Modifier.height(12.dp))
        val guideVisible = mode == WritingMode.GUIDED || failures >= 2
        Card(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val primary = MaterialTheme.colorScheme.primary
            Canvas(Modifier.fillMaxSize().onSizeChanged { canvasSize = it }.pointerInput(mode, canvasSize) {
                if (mode != WritingMode.ANIMATION) detectDragGestures(
                    onDragStart = { offset -> current.clear(); current += offset.normalized(canvasSize) },
                    onDrag = { change, _ -> change.consume(); current += change.position.normalized(canvasSize) },
                    onDragEnd = { if (current.size >= 2) drawn += current.toList(); current.clear() },
                    onDragCancel = { current.clear() })
            }) {
                val w = size.width; val h = size.height
                drawLine(Color.LightGray, Offset(w / 2, 0f), Offset(w / 2, h), 2f); drawLine(Color.LightGray, Offset(0f, h / 2), Offset(w, h / 2), 2f)
                drawLine(Color.LightGray, Offset(0f, 0f), Offset(w, h), 1f); drawLine(Color.LightGray, Offset(w, 0f), Offset(0f, h), 1f)
                if (mode == WritingMode.ANIMATION || guideVisible) drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas; val scale = size.minDimension / 1024f; native.save(); native.translate(0f, 900f * scale); native.scale(scale, -scale)
                    paths.forEachIndexed { index, path ->
                        val visible = mode != WritingMode.ANIMATION || index <= animatedStroke
                        if (visible) native.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = (if (mode == WritingMode.ANIMATION && index == animatedStroke) primary else Color(0x55333333)).toArgb() })
                    }; native.restore()
                }
                if (guideVisible) expected.getOrNull(drawn.size)?.firstOrNull()?.let { drawCircle(primary, 9f, Offset(it.x * w, it.y * h)) }
                (drawn + listOf(current.toList())).forEach { stroke -> stroke.zipWithNext().forEach { (a, b) -> drawLine(primary, Offset(a.x * w, a.y * h), Offset(b.x * w, b.y * h), 12f, cap = StrokeCap.Round) } }
            }
        }
        result?.let { Text(it, color = if (it.startsWith("Bravo")) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp)) }
        if (mode != WritingMode.ANIMATION) BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 520.dp
            val verify: () -> Unit = {
                val match = StrokeMatcher().validate(expected, drawn.toList())
                if (match.accepted) { result = "Bravo, tracé accepté"; val hints = if (guideVisible) 1 else 0; if (onSessionSuccess == null) vm.recordWriting(character.id, true, System.currentTimeMillis() - started, hints, null) else onSessionSuccess(hints) }
                else { failures++; result = errorText(match.error?.name); vm.recordWriting(character.id, false, System.currentTimeMillis() - started, if (guideVisible) 1 else 0, match.error?.name) }
            }
            if (compact) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedButton({ if (drawn.isNotEmpty()) drawn.removeAt(drawn.lastIndex); result = null }, Modifier.weight(1f), enabled = drawn.isNotEmpty()) { Icon(Icons.AutoMirrored.Outlined.Undo, "Annuler le dernier trait"); Text("Annuler") }; OutlinedButton({ drawn.clear(); result = null }, Modifier.weight(1f)) { Icon(Icons.Outlined.Refresh, "Recommencer"); Text("Effacer") } }
                Button(verify, Modifier.fillMaxWidth(), enabled = drawn.isNotEmpty()) { Text("Vérifier mon tracé") }
            } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ if (drawn.isNotEmpty()) drawn.removeAt(drawn.lastIndex); result = null }, Modifier.weight(1f), enabled = drawn.isNotEmpty()) { Icon(Icons.AutoMirrored.Outlined.Undo, null); Text("Annuler") }
                OutlinedButton({ drawn.clear(); result = null }, Modifier.weight(1f)) { Icon(Icons.Outlined.Refresh, null); Text("Effacer") }
                Button(verify, Modifier.weight(1f), enabled = drawn.isNotEmpty()) { Text("Vérifier") }
            }
        }
        if (failures >= 2) Text("Le modèle guidé est affiché après deux essais. Suivez le point de départ et l’ordre des traits.", style = MaterialTheme.typography.bodySmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

private fun Offset.normalized(size: IntSize) = Point((x / size.width).coerceIn(0f, 1f), (y / size.height).coerceIn(0f, 1f))
private fun parseMedians(json: String): List<List<Point>> = JSONArray(json).let { strokes -> (0 until strokes.length()).map { i -> strokes.getJSONArray(i).let { points -> (0 until points.length()).map { j -> points.getJSONArray(j).let { Point(it.getDouble(0).toFloat() / 1024f, (900f - it.getDouble(1).toFloat()) / 1024f) } } } } }
private fun errorText(error: String?) = when (error) { "COUNT" -> "Le nombre de traits ne correspond pas"; "ORDER" -> "L’ordre des traits est incorrect"; "DIRECTION" -> "Un trait est tracé dans le mauvais sens"; else -> "Le tracé est trop éloigné du modèle" }
