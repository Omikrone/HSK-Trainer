package fr.hanzicoach.ui.onboarding

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.domain.LevelProgression
import fr.hanzicoach.ui.formatDays
import fr.hanzicoach.ui.formatGoalDate
import fr.hanzicoach.ui.formatWorkload
import java.time.LocalDate

/**
 * Première question de l'installation : quel HSK, et pour quand.
 *
 * Un niveau **et** une date, jamais l'un sans l'autre : de ces deux nombres, l'application déduit
 * tout le reste, à commencer par la durée de séance qu'elle proposera plus loin. Aucune durée
 * n'est demandée ici : tant que l'on ne sait pas ce que l'utilisateur connaît déjà, on ne
 * pourrait en proposer aucune qui vaille.
 *
 * Peu de texte : les explications de l'ancien écran ont disparu, la date se change à tout moment
 * depuis les réglages.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GoalScreen(
    onContinue: () -> Unit,
    viewModel: GoalViewModel = viewModel(factory = GoalViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()
    var picking by remember { mutableStateOf(false) }
    val today = remember { LocalDate.now().toEpochDay() }
    val days = (state.epochDay - today).toInt()
    val presets = remember(today) {
        listOf(1L to "1 mois", 3L to "3 mois", 6L to "6 mois").map { (months, label) ->
            LocalDate.ofEpochDay(today).plusMonths(months).toEpochDay() to label
        }
    }

    OnboardingScaffold(
        title = "Hanzi Coach",
        subtitle = "Les caractères chinois, un peu chaque jour."
    ) {
        Setting("Niveau visé", "HSK ${state.level}") {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val levels = LevelProgression.FIRST_LEVEL..LevelProgression.LAST_LEVEL
                levels.forEachIndexed { index, level ->
                    SegmentedButton(
                        selected = level == state.level,
                        onClick = { viewModel.selectLevel(level) },
                        shape = SegmentedButtonDefaults.itemShape(index, levels.count())
                    ) { Text("$level") }
                }
            }
            Text(
                when {
                    state.measuring -> "…"
                    state.remainingChars == 0 && state.remainingWords == 0 -> "Niveau déjà atteint."
                    else -> formatWorkload(state.remainingChars, state.remainingWords) + " à acquérir."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Setting("Date de l'examen", formatGoalDate(state.epochDay)) {
            // Quatre puces ne tiennent pas sur une ligne d'un téléphone étroit : elles passent
            // à la ligne plutôt que de se tasser.
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { (target, label) ->
                    FilterChip(
                        selected = state.epochDay == target,
                        onClick = { viewModel.selectDate(target) },
                        label = { Text(label) }
                    )
                }
                FilterChip(
                    selected = presets.none { it.first == state.epochDay },
                    onClick = { picking = true },
                    label = { Text("Autre date") }
                )
            }
            Text(
                "Dans ${formatDays(days)}. Modifiable à tout moment.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Button(
            onClick = { viewModel.save(onContinue) },
            enabled = !state.saving && days > 0,
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
        ) { Text("Continuer") }
    }

    if (picking) {
        // La borne basse est demain : une date passée ou aujourd'hui ne laisse aucun jour de
        // travail, et toute la suite du calcul divise par ce nombre de jours.
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = state.epochDay * MILLIS_PER_DAY,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) =
                    utcTimeMillis / MILLIS_PER_DAY > today
            }
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { viewModel.selectDate(it / MILLIS_PER_DAY) }
                    picking = false
                }) { Text("Valider") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Annuler") } }
        ) { DatePicker(pickerState) }
    }
}

private const val MILLIS_PER_DAY = 86_400_000L
