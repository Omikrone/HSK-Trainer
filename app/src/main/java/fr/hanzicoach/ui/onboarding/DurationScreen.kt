package fr.hanzicoach.ui.onboarding

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.domain.GoalPlanner
import fr.hanzicoach.domain.SessionSplit
import fr.hanzicoach.ui.formatDays
import fr.hanzicoach.ui.formatGoalDate
import fr.hanzicoach.ui.formatWorkload

/**
 * Seconde question de l'installation : combien de temps par jour.
 *
 * Elle vient après le triage, et pas avant, parce que c'est la seule position d'où l'on puisse y
 * répondre : la durée nécessaire dépend de ce qui reste à apprendre, et ce qui reste à apprendre
 * n'est connu qu'une fois le niveau du moment déclaré. Posée avant, la question ne pouvait
 * recevoir qu'un chiffre par défaut — quinze minutes pour tout le monde —, ce qui revenait à ne
 * pas la calculer.
 *
 * Le chiffre proposé n'est pas imposé : le curseur reste libre, et la carte dit d'où sort la
 * recommandation pour qu'on puisse en juger. Ce qui compte n'est pas qu'elle soit suivie mais
 * qu'elle soit motivée — un nombre sans justification se règle au hasard.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DurationScreen(
    onContinue: () -> Unit,
    viewModel: DurationViewModel = viewModel(factory = DurationViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()

    if (state.loading) {
        Box(Modifier.fillMaxSize(), androidx.compose.ui.Alignment.Center) { CircularProgressIndicator() }
        return
    }

    OnboardingScaffold(
        title = "Votre séance",
        subtitle = "HSK ${state.goalLevel} le ${formatGoalDate(state.goalEpochDay)} — " +
            "${formatDays(state.daysLeft)}."
    ) {
        Setting("Durée d'une séance", "${state.chosen} min") {
            Slider(
                state.chosen.toFloat(),
                { viewModel.choose(it.toInt()) },
                valueRange = GoalPlanner.MIN_MINUTES.toFloat()..GoalPlanner.MAX_MINUTES.toFloat(),
                steps = 7
            )
            Text(
                "Il vous reste " +
                    formatWorkload(state.workload?.remainingChars ?: 0, state.workload?.remainingWords ?: 0) +
                    ". À ${state.chosen} minutes par jour, cela fait environ " +
                    "${state.charsPerDay} caractère${if (state.charsPerDay > 1) "s" else ""} et " +
                    "${state.wordsPerDay} mot${if (state.wordsPerDay > 1) "s" else ""} neufs par jour, " +
                    "révisions comprises.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (state.chosen != state.recommended) {
                Text(
                    "Recommandé pour tenir la date : ${state.recommended} min.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        // Le découpage ne s'affiche qu'au-dessus du seuil : couper un quart d'heure en deux ne
        // résout rien, et poser la question à qui ne l'a pas ferait un choix de plus à porter le
        // jour même où l'on demande déjà une date et une durée.
        if (state.splittable) {
            Setting(
                "En combien de fois",
                if (state.blocks == 1) "d'une traite" else "${state.blocks} fois"
            ) {
                val choices = 1..SessionSplit.maxBlocks(state.chosen)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    choices.forEachIndexed { index, blocks ->
                        SegmentedButton(
                            selected = blocks == state.blocks,
                            onClick = { viewModel.chooseBlocks(blocks) },
                            shape = SegmentedButtonDefaults.itemShape(index, choices.count())
                        ) {
                            Text(
                                if (blocks == 1) "D'une traite"
                                else "$blocks × ${state.chosen / blocks} min"
                            )
                        }
                    }
                }
                Text(
                    "${state.chosen} minutes d'affilée ne se trouvent pas tous les jours. La " +
                        "séance peut se faire en plusieurs fois dans la journée : c'est le même " +
                        "travail et la même durée, repris là où vous l'aviez laissé.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                    Text("Cette date est hors d'atteinte", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Même à ${GoalPlanner.MAX_MINUTES} minutes par jour, il faudrait aller " +
                            "jusqu'au ${formatGoalDate(state.earliestEpochDay)}.",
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

        Footnote(
            "Le nombre de nouveaux caractères, mots et phrases par jour ne se règle pas : il " +
                "s'ajuste tout seul sur votre retard et vos oublis. La durée, elle, se change à " +
                "tout moment dans les paramètres."
        )
    }
}
