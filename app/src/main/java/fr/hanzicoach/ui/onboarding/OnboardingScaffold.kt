package fr.hanzicoach.ui.onboarding

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * La charpente commune aux deux écrans d'installation.
 *
 * L'installation pose désormais deux questions au lieu d'une, et le triage les sépare : d'abord
 * l'objectif, ensuite — une fois le niveau du moment connu — la durée d'une séance. C'est cet
 * ordre qui donne son intérêt au second écran : demander la durée avant le triage revenait à la
 * faire choisir sans savoir ce qui restait à apprendre, et le chiffre proposé était alors celui
 * d'un débutant complet pour tout le monde.
 */
@Composable
internal fun OnboardingScaffold(
    title: String,
    subtitle: String,
    content: @Composable ColumnScope.() -> Unit
) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(18.dp)
) {
    Spacer(Modifier.height(16.dp))
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.size(104.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text("汉", fontSize = 56.sp, color = MaterialTheme.colorScheme.primary)
        }
    }
    Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
    Text(
        subtitle,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    content()
}

@Composable
internal fun Setting(title: String, value: String, content: @Composable ColumnScope.() -> Unit) =
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            content()
        }
    }

@Composable
internal fun Footnote(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodySmall,
    textAlign = TextAlign.Center,
    color = MaterialTheme.colorScheme.onSurfaceVariant
)
