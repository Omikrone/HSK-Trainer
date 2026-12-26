package fr.hanzicoach.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/*
 * Les pièces communes des onglets (maquette) : la carte à filet, son titre, le gros bouton rouge
 * et sa variante à filet. Les écrans de séance gardent les leurs (session/CardChrome.kt).
 */

/** Le cadre commun des cartes des onglets : un filet, pas d'ombre. */
@Composable
internal fun Panel(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) = Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = modifier.fillMaxWidth()
) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

/** Le titre d'une carte, annoncé comme titre par TalkBack. */
@Composable
internal fun PanelTitle(text: String, modifier: Modifier = Modifier) = Text(
    text,
    style = MaterialTheme.typography.titleMedium,
    fontWeight = FontWeight.Bold,
    modifier = modifier.semantics { heading() }
)

internal val BigButtonShape = RoundedCornerShape(26.dp)

/** Le bouton principal : pleine largeur, plein, arrondi. */
@Composable
internal fun BigButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) = Button(
    onClick = onClick,
    enabled = enabled,
    shape = BigButtonShape,
    modifier = modifier.fillMaxWidth().heightIn(min = 52.dp)
) {
    Text(text, style = MaterialTheme.typography.titleSmall)
}

/** Le bouton secondaire : même forme, un simple filet. */
@Composable
internal fun GhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) = OutlinedButton(
    onClick = onClick,
    enabled = enabled,
    shape = BigButtonShape,
    border = BorderStroke(1.dp, LocalHanziColors.current.line),
    modifier = modifier.fillMaxWidth().heightIn(min = 52.dp)
) {
    Text(text, style = MaterialTheme.typography.titleSmall)
}

/** « 1 carte », « 3 cartes ». */
internal fun plural(count: Int, one: String, many: String) = "$count ${if (count > 1) many else one}"
