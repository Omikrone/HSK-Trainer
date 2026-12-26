package fr.hanzicoach.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.data.ThemeMode
import fr.hanzicoach.domain.GoalOutlook
import fr.hanzicoach.domain.LevelProgression
import fr.hanzicoach.ui.GhostButton
import fr.hanzicoach.ui.Panel
import fr.hanzicoach.ui.PanelTitle
import fr.hanzicoach.ui.formatDays
import fr.hanzicoach.ui.formatGoalDate
import fr.hanzicoach.ui.progress.BackupSection

/*
 * Peu de réglages, en mots simples (maquette) : l'objectif, la durée, les phrases, le rappel, le
 * thème, les données. L'examen blanc et le triage y sont rangés.
 *
 * L'intensité, les rythmes, la rétention et le découpage en blocs ne se montrent plus : ils
 * existent toujours et continuent de se régler seuls (LearningRepository), mais un écran de
 * réglages n'est pas le tableau de bord du moteur.
 */

/** Les durées proposées, en minutes ; une valeur réglée autrefois au curseur s'y ajoute. */
private val SESSION_MINUTES = listOf(10, 15, 20, 30)

/** Les heures de rappel possibles. */
private val REMINDER_HOURS = 6..23

@Composable
fun SettingsScreen(
    onRestartTriage: () -> Unit,
    onStartExam: (Int) -> Unit,
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory)
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val goal by viewModel.goal.collectAsStateWithLifecycle()
    val current = settings

    if (current == null) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Réglages", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        GoalPanel(
            goalLevel = current.goalLevel,
            goalEpochDay = current.goalEpochDay,
            outlook = goal,
            onLevel = { value -> viewModel.update { it.copy(goalLevel = value) } },
            onDate = { value -> viewModel.update { it.copy(goalEpochDay = value) } }
        )

        Panel {
            PanelTitle("Séance")
            DurationChips(
                minutes = current.sessionMinutes,
                onMinutes = { value -> viewModel.update { it.copy(sessionMinutes = value) } }
            )
            SwitchRow(
                label = "Son",
                checked = current.soundEnabled,
                onChange = { value -> viewModel.update { it.copy(soundEnabled = value) } }
            )
            SwitchRow(
                label = "Phrases",
                checked = current.sentencesEnabled,
                onChange = { value -> viewModel.update { it.copy(sentencesEnabled = value) } }
            )
        }

        ReminderPanel(
            enabled = current.reminderEnabled,
            hour = current.reminderHour,
            onEnabled = { value -> viewModel.update { it.copy(reminderEnabled = value) } },
            onHour = { value -> viewModel.update { it.copy(reminderHour = value) } }
        )

        ThemePanel(
            theme = current.theme,
            onTheme = { value -> viewModel.update { it.copy(theme = value) } }
        )

        BackupSection(onImported = {})

        val examLevel = if (current.goalLevel > 0) current.goalLevel else current.targetLevel
        GhostButton("Examen blanc HSK $examLevel", onClick = { onStartExam(examLevel) })
        GhostButton("Reprendre le triage", onClick = onRestartTriage)
    }
}

/**
 * Le niveau visé, la date, et une ligne sur ce que cela demande. L'exigence se montre, elle ne
 * se règle pas : ce qui se règle, ce sont le niveau et la date.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GoalPanel(
    goalLevel: Int,
    goalEpochDay: Long,
    outlook: GoalOutlook?,
    onLevel: (Int) -> Unit,
    onDate: (Long) -> Unit
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val today = remember { java.time.LocalDate.now().toEpochDay() }

    Panel {
        PanelTitle("Objectif")
        val levels = LevelProgression.FIRST_LEVEL..LevelProgression.LAST_LEVEL
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            levels.forEachIndexed { index, level ->
                SegmentedButton(
                    selected = level == goalLevel,
                    onClick = { onLevel(level) },
                    shape = SegmentedButtonDefaults.itemShape(index, levels.count()),
                    icon = {},
                    modifier = Modifier.semantics { contentDescription = "HSK $level" }
                ) { Text("$level") }
            }
        }
        OutlinedButton(
            onClick = { picking = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) { Text(if (goalEpochDay > 0) formatGoalDate(goalEpochDay) else "Choisir une date") }

        if (goalLevel > 0) outlook?.let {
            Text(
                goalLine(it),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (picking) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = goalEpochDay.coerceAtLeast(today + 1) * MILLIS_PER_DAY,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) =
                    utcTimeMillis / MILLIS_PER_DAY > today
            }
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { onDate(it / MILLIS_PER_DAY) }
                    picking = false
                }) { Text("Valider") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Annuler") } }
        ) { DatePicker(pickerState) }
    }
}

/** « Dans les temps · 15 min par jour », « 12 jours de retard · 25 min par jour ». */
private fun goalLine(outlook: GoalOutlook): String {
    val perDay = "${outlook.recommendedMinutes} min par jour"
    return when {
        outlook.done -> "Niveau acquis"
        !outlook.reachable -> "Date très serrée · $perDay"
        outlook.onTrack -> "Dans les temps · $perDay"
        else -> "${formatDays(outlook.lateDays)} de retard · $perDay"
    }
}

/** La durée d'une journée de travail, en quelques valeurs rondes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DurationChips(minutes: Int, onMinutes: (Int) -> Unit) {
    val choices = (SESSION_MINUTES + minutes).distinct().sorted()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { value ->
            FilterChip(
                selected = value == minutes,
                onClick = { onMinutes(value) },
                label = { Text("$value min") }
            )
        }
    }
}

/** Le rappel quotidien, et son heure quand il est actif. */
@Composable
private fun ReminderPanel(
    enabled: Boolean,
    hour: Int,
    onEnabled: (Boolean) -> Unit,
    onHour: (Int) -> Unit
) {
    val context = LocalContext.current
    var refused by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refused = !granted
        onEnabled(granted)
    }

    Panel {
        SwitchRow(
            label = "Rappel",
            checked = enabled,
            heading = true,
            onChange = { value ->
                val needsPermission = value && Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                if (needsPermission) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else onEnabled(value)
            }
        )
        if (enabled) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                OutlinedIconButton(
                    onClick = { onHour((hour - 1).coerceIn(REMINDER_HOURS)) },
                    enabled = hour > REMINDER_HOURS.first
                ) { Icon(Icons.Filled.Remove, contentDescription = "Plus tôt") }
                Text("$hour h", style = MaterialTheme.typography.titleMedium)
                OutlinedIconButton(
                    onClick = { onHour((hour + 1).coerceIn(REMINDER_HOURS)) },
                    enabled = hour < REMINDER_HOURS.last
                ) { Icon(Icons.Filled.Add, contentDescription = "Plus tard") }
            }
        } else if (refused) {
            Text(
                "Notifications refusées dans Android.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Auto suit le téléphone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemePanel(theme: ThemeMode, onTheme: (ThemeMode) -> Unit) = Panel {
    PanelTitle("Thème")
    val themes = listOf(ThemeMode.SYSTEM to "Auto", ThemeMode.LIGHT to "Clair", ThemeMode.DARK to "Sombre")
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        themes.forEachIndexed { index, (mode, label) ->
            SegmentedButton(
                selected = mode == theme,
                onClick = { onTheme(mode) },
                shape = SegmentedButtonDefaults.itemShape(index, themes.size),
                icon = {}
            ) { Text(label) }
        }
    }
}

/** Une ligne entière qui bascule, pas seulement l'interrupteur. */
@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    heading: Boolean = false
) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
    verticalAlignment = Alignment.CenterVertically
) {
    if (heading) PanelTitle(label, Modifier.weight(1f))
    else Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    Switch(checked = checked, onCheckedChange = null)
}

private const val MILLIS_PER_DAY = 86_400_000L
