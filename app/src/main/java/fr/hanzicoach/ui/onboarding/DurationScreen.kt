package fr.hanzicoach.ui.onboarding

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.domain.GoalPlanner
import fr.hanzicoach.ui.formatGoalDate
import fr.hanzicoach.ui.formatWorkload
import kotlin.math.roundToInt

/**
 * Dernière question de l'installation : combien de temps par jour.
 *
 * Elle vient après le triage, parce que la durée utile dépend de ce qu'il reste à apprendre. Le
 * chiffre proposé n'est qu'une recommandation : le curseur reste libre, et le rythme qu'il
 * implique s'affiche dessous. Une seule séance par jour, que « Encore 5 min » prolonge depuis
 * Aujourd'hui : la question du découpage a disparu. « Commencer » lance directement la première
 * séance.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DurationScreen(
    onContinue: () -> Unit,
    viewModel: DurationViewModel = viewModel(factory = DurationViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()
    // Sans effet à la première ouverture : voir [DurationViewModel.reopen].
    LaunchedEffect(viewModel) { viewModel.reopen() }

    if (state.loading) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        return
    }

    OnboardingScaffold(
        title = "Ta séance",
        subtitle = "HSK ${state.goalLevel} · ${formatGoalDate(state.goalEpochDay)}"
    ) {
        Setting("Durée par jour", "${state.chosen} min") {
            Slider(
                state.chosen.toFloat(),
                { viewModel.choose(it.roundToInt()) },
                valueRange = GoalPlanner.MIN_MINUTES.toFloat()..GoalPlanner.MAX_MINUTES.toFloat(),
                steps = 7
            )
            Text(
                if (state.charsPerDay == 0 && state.wordsPerDay == 0) "Révisions seulement."
                else "Nouveautés : ≈ ${formatWorkload(state.charsPerDay, state.wordsPerDay)} par jour.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (state.chosen != state.recommended) {
                Text(
                    "Recommandé : ${state.recommended} min.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        // On ne laisse pas partir sur une date qu'aucune durée de séance ne peut tenir : le
        // constat serait le même le lendemain, mais après une première séance passée à croire
        // que le compte y était.
        if (!state.reachable) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Date hors d'atteinte", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Même à ${GoalPlanner.MAX_MINUTES} min par jour, il faut aller jusqu'au " +
                            "${formatGoalDate(state.earliestEpochDay)}.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(
                        onClick = viewModel::postpone,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Repousser au ${formatGoalDate(state.earliestEpochDay)}") }
                }
            }
        }

        Button(
            onClick = { viewModel.save(onContinue) },
            enabled = !state.saving,
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
        ) { Text("Commencer") }
    }
}
