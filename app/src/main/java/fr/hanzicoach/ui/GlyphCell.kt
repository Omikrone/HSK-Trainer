package fr.hanzicoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * La case d'une grille de caractères, partagée par le catalogue et le triage.
 *
 * Quelques centaines de cases défilent : tout ce qui coûte par case se voit à l'écran. D'où le
 * fond dessiné directement à la bonne forme plutôt qu'un `clip`, qui imposait un calque
 * graphique à chacune, et `BasicText` plutôt que `Text`, qui fusionne à chaque appel le style du
 * thème et la couleur ambiante alors que les deux sont déjà connus ici.
 *
 * Tous les paramètres sont stables : une case déjà composée n'est pas recomposée quand la grille
 * l'est.
 */
@Composable
internal fun GlyphCell(glyph: String, background: Color, style: TextStyle, onClick: () -> Unit) = Box(
    Modifier
        .aspectRatio(1f)
        .background(background, CellShape)
        .clickable(onClick = onClick),
    contentAlignment = Alignment.Center
) {
    BasicText(glyph, style = style)
}

/**
 * Les cases ont des fonds de couleur fixes, donc leur texte aussi : le prendre dans le thème
 * rendait les cases les plus claires illisibles en mode sombre — texte clair sur fond clair.
 */
internal fun glyphStyle(onDarkBackground: Boolean): TextStyle = if (onDarkBackground) LightGlyph else DarkGlyph

private val DarkGlyph = TextStyle(fontSize = 24.sp, color = Color(0xFF1B1B1B))
private val LightGlyph = TextStyle(fontSize = 24.sp, color = Color.White)
internal val CellShape = RoundedCornerShape(10.dp)
