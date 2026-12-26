package fr.hanzicoach.ui.lexicon

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.hanzicoach.ui.characters.CharacterGridScreen
import fr.hanzicoach.ui.words.WordGridScreen

/**
 * L'onglet « Lexique » : les caractères et les mots sous un même toit (choix 5 de la maquette).
 *
 * Provisoire : il bascule entre les deux grilles d'avant, qui gardent leurs onglets HSK, en
 * attendant l'étape « Lexique » (recherche, puces HSK, « À reprendre », quatre états).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LexiconScreen(onOpenCharacter: (String) -> Unit) {
    var words by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Text(
            "Lexique",
            Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(16.dp)) {
            listOf("Caractères", "Mots").forEachIndexed { index, label ->
                SegmentedButton(
                    selected = words == (index == 1),
                    onClick = { words = index == 1 },
                    shape = SegmentedButtonDefaults.itemShape(index, 2)
                ) { Text(label) }
            }
        }
        if (words) WordGridScreen() else CharacterGridScreen(onOpenCharacter = onOpenCharacter)
    }
}
