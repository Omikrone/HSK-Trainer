package fr.hanzicoach.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.hanzicoach.speech.Speech

/**
 * La voix, quand l'option « Son » est active ; `null` sinon, et aucun haut-parleur ne paraît.
 * Fournie par [HanziCoachRoot].
 */
val LocalSpeech = staticCompositionLocalOf<Speech?> { null }

/**
 * Le haut-parleur qui lit [text] en chinois. Il n'est placé que là où la réponse est déjà sous
 * les yeux (fiche, découverte, résultat) : l'entendre ne la donne jamais.
 */
@Composable
fun SpeakButton(text: String, modifier: Modifier = Modifier) {
    val speech = LocalSpeech.current ?: return
    if (text.isBlank()) return
    // Le moteur démarre dès qu'un haut-parleur paraît : le premier appui n'attend pas.
    LaunchedEffect(speech) { speech.prepare() }
    IconButton(onClick = { speech.speak(text) }, modifier = modifier.size(44.dp)) {
        Icon(
            Icons.AutoMirrored.Outlined.VolumeUp,
            contentDescription = "Écouter",
            tint = MaterialTheme.colorScheme.primary
        )
    }
}
