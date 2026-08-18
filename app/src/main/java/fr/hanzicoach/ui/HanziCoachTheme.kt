package fr.hanzicoach.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val LightColors = lightColorScheme(
    primary = Color(0xFF9E2A2B), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDAD5), onPrimaryContainer = Color(0xFF410005),
    secondary = Color(0xFF356859), onSecondary = Color.White,
    secondaryContainer = Color(0xFFB8F0DB), onSecondaryContainer = Color(0xFF002118),
    tertiary = Color(0xFF765B00), tertiaryContainer = Color(0xFFFFE16D),
    background = Color(0xFFFFF9F3), onBackground = Color(0xFF211A18),
    surface = Color(0xFFFFF9F3), surfaceVariant = Color(0xFFF5DED9),
    outline = Color(0xFF8C716C)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB3AC), onPrimary = Color(0xFF60000B),
    primaryContainer = Color(0xFF7F151B), onPrimaryContainer = Color(0xFFFFDAD5),
    secondary = Color(0xFF9CD4C0), onSecondary = Color(0xFF00382B),
    secondaryContainer = Color(0xFF185142), onSecondaryContainer = Color(0xFFB8F0DB),
    background = Color(0xFF191210), onBackground = Color(0xFFF1DFDA),
    surface = Color(0xFF191210), surfaceVariant = Color(0xFF534340),
    outline = Color(0xFFD8C2BC)
)

private val HanziTypography = Typography(
    headlineLarge = Typography().headlineLarge.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold),
    headlineMedium = Typography().headlineMedium.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold),
    headlineSmall = Typography().headlineSmall.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold),
    titleLarge = Typography().titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = Typography().titleMedium.copy(fontWeight = FontWeight.SemiBold)
)

@Composable
fun HanziCoachTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = HanziTypography,
        shapes = Shapes(small = androidx.compose.foundation.shape.RoundedCornerShape(12.dp), medium = androidx.compose.foundation.shape.RoundedCornerShape(20.dp), large = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)),
        content = content
    )
}
