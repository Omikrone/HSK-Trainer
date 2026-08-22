package fr.hanzicoach.ui.session

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Un caractère qu'on peut repasser : de quoi le dessiner, et de quoi juger chaque trait. */
data class PracticeGlyph(val glyph: String, val strokesJson: String, val mediansJson: String)

/**
 * Le cahier d'écriture : on repasse sur le modèle autant de fois qu'on veut.
 *
 * Un caractère manqué était corrigé d'un seul mot — le modèle apparaissait en filigrane, on
 * passait à la suite —, et la seule façon de le retravailler était d'attendre qu'il revienne en
 * fin de séance. C'est l'inverse de ce qu'on fait sur le papier : une erreur s'y répare en
 * réécrivant le caractère, ligne après ligne, jusqu'à ce que la main le sache.
 *
 * D'où ce carré qui **se vide tout seul** dès que le caractère est complet et se rouvre aussitôt,
 * sans rien demander, avec le compte des repassages faits. Rien de ce qui s'y passe n'est mesuré :
 * la note de la carte est déjà arrêtée quand ce carré apparaît, et s'entraîner ne doit ni
 * l'améliorer — ce serait se noter soi-même — ni l'aggraver par le temps qu'on y passe.
 *
 * Plusieurs caractères sont possibles : une carte de vocabulaire peut en manquer plus d'un, et
 * chacun mérite son cahier. Ils se choisissent alors par une puce, et le compteur repart à zéro
 * d'un caractère à l'autre.
 */
@Composable
fun ModelPractice(glyphs: List<PracticeGlyph>, modifier: Modifier = Modifier) {
    if (glyphs.isEmpty()) return
    var selected by remember(glyphs) { mutableIntStateOf(0) }
    val index = selected.coerceIn(glyphs.indices)
    val current = glyphs[index]

    // Un repassage par tour. `progress` est remis à zéro **avant** que le tour ne change : sinon
    // l'effet relancé par la nouvelle clé lirait encore un caractère complet et sauterait un tour.
    // Un total nul est la marque de cette remise à zéro, et ne déclenche rien.
    var round by remember(glyphs, index) { mutableIntStateOf(0) }
    var progress by remember(glyphs, index) { mutableStateOf(StrokeProgress(0, 0)) }
    val attemptKey = "$index#$round"

    LaunchedEffect(attemptKey, progress) {
        if (progress.total == 0 || !progress.isComplete) return@LaunchedEffect
        delay(TRACE_HANDOVER_MILLIS)
        progress = StrokeProgress(0, 0)
        round++
    }

    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HorizontalDivider()
        Text("S'entraîner sur le modèle", style = MaterialTheme.typography.labelLarge)
        if (glyphs.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            glyphs.forEachIndexed { position, glyph ->
                FilterChip(
                    selected = position == index,
                    onClick = { selected = position },
                    label = { Text(glyph.glyph, fontWeight = FontWeight.Bold) }
                )
            }
        }
        StrokeCanvas(
            strokesJson = current.strokesJson,
            mediansJson = current.mediansJson,
            mode = GuideMode.TRACE,
            showHint = true,
            onProgress = { progress = it },
            attemptKey = attemptKey,
            modifier = Modifier.widthIn(max = 300.dp)
        )
        Text(
            when {
                progress.total > 0 && progress.isComplete -> "Caractère complet — le carré se vide"
                progress.total > 0 -> "Trait ${progress.strokeIndex + 1} sur ${progress.total}"
                else -> "Le point orange indique où commencer"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Text(
            if (round == 0) "Repassez-le autant de fois que vous voulez : rien ici n'est noté."
            else "Repassé $round fois — rien de tout cela n'est noté.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
