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

/** Ce que pèse le niveau visé, tel qu'il reste à faire aujourd'hui. */

/**
 * Première question de l'installation : quel HSK, et pour quand.
 *
 * On demande un niveau **et** une date, jamais l'un sans l'autre. Un niveau seul ne se traduit en
 * rien — « viser le HSK 4 » ne dit ni quel effort quotidien ni pour combien de temps —, et c'est
 * l'objection qui a longtemps fait qu'aucun objectif n'était demandé du tout. La date est ce qui
 * la lève : de ces deux nombres, l'application déduit tout le reste, à commencer par la durée de
 * séance qu'elle proposera à l'écran suivant.
 *
 * Aucune durée n'est demandée ici, et c'est délibéré : à ce stade l'application ne sait pas
 * encore ce que l'utilisateur connaît, et ne pourrait donc en proposer aucune qui vaille.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoalScreen(
    onContinue: () -> Unit,
    viewModel: GoalViewModel = viewModel(factory = GoalViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()
    var picking by remember { mutableStateOf(false) }
    val today = remember { LocalDate.now().toEpochDay() }
    val days = (state.epochDay - today).toInt()

    OnboardingScaffold(
        title = "Hanzi Coach",
        subtitle = "Apprendre les caractères chinois, un peu chaque jour."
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
                if (state.measuring) "…"
                else "Il vous reste " +
                    formatWorkload(state.remainingChars, state.remainingWords) +
                    " à acquérir pour atteindre ce niveau.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Setting("Date de l'examen", formatGoalDate(state.epochDay)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1L to "1 mois", 3L to "3 mois", 6L to "6 mois").forEach { (months, label) ->
                    val target = LocalDate.now().plusMonths(months).toEpochDay()
                    FilterChip(
                        selected = state.epochDay == target,
                        onClick = { viewModel.selectDate(target) },
                        label = { Text(label) }
                    )
                }
            }
            TextButton(onClick = { picking = true }) { Text("Choisir une date précise") }
            Text(
                "Dans ${formatDays(days)}. Cette date n'engage à rien : elle sert à calculer le travail " +
                    "quotidien qu'elle demande, et elle se repousse à tout moment.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Button(
            onClick = { viewModel.save(onContinue) },
            enabled = !state.saving && days > 0,
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
        ) { Text("Continuer") }

        Footnote(
            "Vous indiquerez ensuite ce que vous savez déjà — en cochant les caractères que vous " +
                "reconnaissez, ou en important une sauvegarde. La durée d'une séance sera calculée " +
                "à partir de là."
        )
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
