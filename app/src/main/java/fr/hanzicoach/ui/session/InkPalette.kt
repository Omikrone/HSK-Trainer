package fr.hanzicoach.ui.session

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import fr.hanzicoach.ui.LocalDarkTheme

/**
 * Les quatre couleurs du carré d'écriture.
 *
 * Elles étaient écrites en dur — une encre presque noire, un modèle gris, une grille noire
 * translucide —, c'est-à-dire qu'elles supposaient une feuille blanche. En thème sombre le carré
 * paraissait ne rien enregistrer : le doigt écrivait du noir sur du noir, et la grille comme le
 * modèle disparaissaient avec lui.
 *
 * Le thème sombre ne s'obtient pas en inversant les mêmes opacités. L'encre s'y prend au thème
 * comme le reste du texte, mais le modèle doit rester nettement plus discret qu'il ne l'est sur
 * papier : un gris moyen posé sur du noir se lit bien plus fort qu'un gris moyen posé sur du
 * blanc, et un filigrane trop présent se confond avec le tracé qu'on pose dessus. D'où deux jeux
 * de valeurs, et non un seul.
 */
@Immutable
data class InkPalette(
    /** Le quadrillage du carré : présent, jamais lu. */
    val grid: Color,
    /** Le modèle en filigrane, celui qu'on recouvre. */
    val model: Color,
    /** Le tracé de l'utilisateur, et les traits du modèle déjà validés. */
    val ink: Color,
    /** Le point de départ du trait attendu, montré après plusieurs échecs. */
    val hint: Color
)

@Composable
@ReadOnlyComposable
internal fun inkPalette(): InkPalette {
    val onSurface = MaterialTheme.colorScheme.onSurface
    return if (LocalDarkTheme.current) InkPalette(
        grid = onSurface.copy(alpha = .16f),
        model = onSurface.copy(alpha = .26f),
        ink = onSurface,
        // L'orange foncé du thème clair s'éteint sur fond sombre, là où il doit au contraire
        // attirer l'œil : c'est le seul repère qui dise où poser le doigt.
        hint = Color(0xFFFFB74D)
    ) else InkPalette(
        grid = onSurface.copy(alpha = .13f),
        model = onSurface.copy(alpha = .22f),
        ink = onSurface,
        hint = Color(0xFFEF6C00)
    )
}
