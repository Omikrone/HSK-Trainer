package fr.hanzicoach.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import fr.hanzicoach.domain.PinyinFormatter

/**
 * Palette de tons, reprise de la convention la plus répandue dans les manuels et logiciels
 * (Pleco, Hanping) : la mémoire visuelle du ton s'ancre mieux si la couleur est la même partout.
 */
private val TONE_COLORS = listOf(
    Color(0xFFD32F2F), // 1er ton — plat haut
    Color(0xFFF57C00), // 2e ton — montant
    Color(0xFF388E3C), // 3e ton — descendant-montant
    Color(0xFF1976D2), // 4e ton — descendant
    Color(0xFF757575)  // ton neutre
)

private val SYLLABLE = Regex("([A-Za-züÜvV:]+)([1-5])")

/** Le ton porté par une syllabe en pinyin numéroté, ou null si non numéroté. */
fun toneOf(numberedSyllable: String): Int? =
    SYLLABLE.find(numberedSyllable)?.groupValues?.get(2)?.toIntOrNull()

fun toneColor(tone: Int?): Color = TONE_COLORS.getOrElse((tone ?: 5) - 1) { TONE_COLORS.last() }

/**
 * Affiche un pinyin numéroté avec ses diacritiques, chaque syllabe teintée par son ton.
 *
 * Le pinyin stocké est numéroté (`ni3 hao3`) car c'est la forme comparable ; l'affichage
 * doit être diacrité (`nǐ hǎo`) car c'est la forme qu'on lit dans un livre.
 */
@Composable
fun tonedPinyin(numbered: String, fallback: Color = MaterialTheme.colorScheme.onSurface): AnnotatedString =
    remember(numbered, fallback) {
        buildAnnotatedString {
            numbered.trim().split(' ').filter { it.isNotBlank() }.forEachIndexed { index, syllable ->
                if (index > 0) append(' ')
                val tone = toneOf(syllable)
                val style = SpanStyle(color = if (tone == null) fallback else toneColor(tone))
                withStyle(style) { append(PinyinFormatter.display(syllable)) }
            }
        }
    }
