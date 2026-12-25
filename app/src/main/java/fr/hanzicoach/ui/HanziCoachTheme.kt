package fr.hanzicoach.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Window
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// La palette de la maquette validée (docs/REFONTE.md) : fond gris très clair, cartes blanches
// filetées, encre presque noire, rouge pour l'action, vert réservé à la réussite et aux progrès.
// Les rôles « secondary » restent neutres : Material s'en sert pour l'état choisi des segments,
// des filtres et de la barre d'onglets, que la maquette dessine en encre et non en couleur.

private val LightColors = lightColorScheme(
    primary = Color(0xFFCF3A22), onPrimary = Color.White,
    primaryContainer = Color(0xFFFDEBE7), onPrimaryContainer = Color(0xFFCF3A22),
    inversePrimary = Color(0xFFFF6D52),
    secondary = Color(0xFF15171C), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE4E7EC), onSecondaryContainer = Color(0xFF15171C),
    tertiary = Color(0xFFB45309), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF4E5DA), onTertiaryContainer = Color(0xFFB45309),
    error = Color(0xFFCF3A22), onError = Color.White,
    errorContainer = Color(0xFFFDEBE7), onErrorContainer = Color(0xFFCF3A22),
    background = Color(0xFFF7F8FA), onBackground = Color(0xFF15171C),
    surface = Color.White, onSurface = Color(0xFF15171C),
    surfaceVariant = Color(0xFFF1F3F6), onSurfaceVariant = Color(0xFF5A606C),
    surfaceTint = Color.White,
    inverseSurface = Color(0xFF15171C), inverseOnSurface = Color(0xFFECEEF2),
    outline = Color(0xFF8E949E), outlineVariant = Color(0xFFDFE2E7),
    surfaceBright = Color.White, surfaceDim = Color(0xFFE9EBEF),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color.White, surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color.White
)

// En sombre, le texte des boutons rouges est foncé : le blanc de la maquette n'y atteint pas un
// contraste lisible sur ce rouge plus clair.
private val DarkColors = darkColorScheme(
    primary = Color(0xFFFF6D52), onPrimary = Color(0xFF15171C),
    primaryContainer = Color(0xFF3B201B), onPrimaryContainer = Color(0xFFFF6D52),
    inversePrimary = Color(0xFFCF3A22),
    secondary = Color(0xFFECEEF2), onSecondary = Color(0xFF15171C),
    secondaryContainer = Color(0xFF2E333B), onSecondaryContainer = Color(0xFFECEEF2),
    tertiary = Color(0xFFF5A14A), onTertiary = Color(0xFF15171C),
    tertiaryContainer = Color(0xFF392F26), onTertiaryContainer = Color(0xFFF5A14A),
    error = Color(0xFFFF6D52), onError = Color(0xFF15171C),
    errorContainer = Color(0xFF3B201B), onErrorContainer = Color(0xFFFF6D52),
    background = Color(0xFF121418), onBackground = Color(0xFFECEEF2),
    surface = Color(0xFF181B20), onSurface = Color(0xFFECEEF2),
    surfaceVariant = Color(0xFF22262D), onSurfaceVariant = Color(0xFFA5ABB6),
    surfaceTint = Color(0xFF181B20),
    inverseSurface = Color(0xFFECEEF2), inverseOnSurface = Color(0xFF15171C),
    outline = Color(0xFF6B717C), outlineVariant = Color(0xFF30353E),
    surfaceBright = Color(0xFF22262D), surfaceDim = Color(0xFF0F1115),
    surfaceContainerLowest = Color(0xFF15181C), surfaceContainerLow = Color(0xFF181B20),
    surfaceContainer = Color(0xFF181B20), surfaceContainerHigh = Color(0xFF1E2127),
    surfaceContainerHighest = Color(0xFF181B20)
)

/**
 * Les couleurs de la maquette qui n'ont pas de rôle Material : le vert de la réussite, les fonds
 * pâles des retours, et une teinte par exercice pour l'étiquette en haut de la carte.
 */
@Immutable
data class HanziColors(
    val jade: Color,
    val jadeSoft: Color,
    val red: Color,
    val redSoft: Color,
    val amber: Color,
    val line: Color,
    val paper: Color,
    val discover: Color,
    val meaning: Color,
    val find: Color,
    val sound: Color,
    val write: Color,
    val sentence: Color,
    val pairs: Color,
) {
    /** Le fond d'une étiquette : la teinte, très diluée dans le papier (15 % comme la maquette). */
    fun tint(color: Color): Color = lerp(paper, color, 0.15f)
}

private val LightHanziColors = HanziColors(
    jade = Color(0xFF1F8259), jadeSoft = Color(0xFFE2F3EB),
    red = Color(0xFFCF3A22), redSoft = Color(0xFFFDEBE7),
    amber = Color(0xFFB45309), line = Color(0xFFDFE2E7), paper = Color.White,
    discover = Color(0xFF9A6700), meaning = Color(0xFF1D4ED8), find = Color(0xFF0E7490),
    sound = Color(0xFFC2410C), write = Color(0xFF374151), sentence = Color(0xFF7C3AED),
    pairs = Color(0xFFBE185D)
)

private val DarkHanziColors = HanziColors(
    jade = Color(0xFF53C99C), jadeSoft = Color(0xFF16332A),
    red = Color(0xFFFF6D52), redSoft = Color(0xFF3B201B),
    amber = Color(0xFFF5A14A), line = Color(0xFF30353E), paper = Color(0xFF181B20),
    discover = Color(0xFFF2C94C), meaning = Color(0xFF8FB3FF), find = Color(0xFF67D4EA),
    sound = Color(0xFFFFAB70), write = Color(0xFFD1D5DB), sentence = Color(0xFFC4A5FF),
    pairs = Color(0xFFFF9CC6)
)

/** Les couleurs propres à l'application, selon le thème en cours. */
val LocalHanziColors = staticCompositionLocalOf { LightHanziColors }

private val HanziTypography = Typography(
    headlineLarge = Typography().headlineLarge.copy(fontWeight = FontWeight.Bold),
    headlineMedium = Typography().headlineMedium.copy(fontWeight = FontWeight.Bold),
    headlineSmall = Typography().headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = Typography().titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = Typography().titleMedium.copy(fontWeight = FontWeight.SemiBold)
)

/**
 * Le thème en cours est-il le sombre ?
 *
 * `isSystemInDarkTheme()` ne répond pas à cette question : le thème se règle dans l'application
 * et non dans le téléphone. Ce qui n'a d'importance que pour les rares dessins qui ne peuvent pas
 * se contenter d'une couleur du `ColorScheme` — le carré d'écriture, dont l'encre et le filigrane
 * ne suivent pas les mêmes opacités sur fond clair et sur fond sombre.
 */
val LocalDarkTheme = staticCompositionLocalOf { false }

@Composable
fun HanziCoachTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    // Les bandes réservées aux barres système prennent la couleur de fond de l'application : les
    // icônes du téléphone doivent donc suivre le thème choisi ici, et non celui du système.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.activityWindow() ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(
        LocalDarkTheme provides darkTheme,
        LocalHanziColors provides if (darkTheme) DarkHanziColors else LightHanziColors
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = HanziTypography,
            shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(22.dp)),
            content = content
        )
    }
}

/** La fenêtre de l'Activity hôte, atteinte à travers les éventuels ContextWrapper de Compose. */
private tailrec fun Context.activityWindow(): Window? = when (this) {
    is Activity -> window
    is ContextWrapper -> baseContext.activityWindow()
    else -> null
}
