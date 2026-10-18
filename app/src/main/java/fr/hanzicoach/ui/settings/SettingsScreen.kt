package fr.hanzicoach.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.data.LearningRepository
import fr.hanzicoach.data.PaceExplanation
import fr.hanzicoach.domain.GoalOutlook
import fr.hanzicoach.domain.Intensity
import fr.hanzicoach.domain.LevelProgression
import fr.hanzicoach.ui.formatGoalDate
import fr.hanzicoach.domain.PaceDecision
import fr.hanzicoach.domain.PaceReason
import fr.hanzicoach.domain.SessionSplit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Tous les réglages, une fois l'application installée.
 *
 * L'installation ne demande plus que la durée d'une séance : c'est le seul choix qu'on puisse
 * faire avant d'avoir travaillé une seule carte. Le rythme quotidien, lui, ne se règle bien
 * qu'après quelques jours — quand on sait ce que cinq caractères par jour coûtent vraiment — et
 * c'est ici qu'on vient le corriger.
 *
 * Chaque réglage s'enregistre seul, sans bouton « Valider » : les curseurs n'écrivent qu'au
 * relâchement du doigt, faute de quoi un seul glissement produirait des dizaines d'écritures
 * dans DataStore.
 *
 * Et chacun garde son explication repliée derrière une bulle « i » : voir [SettingCard].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onRestartTriage: () -> Unit,
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory)
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val pace by viewModel.pace.collectAsStateWithLifecycle()
    val goal by viewModel.goal.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Paramètres") },
                navigationIcon = {
                    IconButton(onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") }
                },
                windowInsets = WindowInsets(0)
            )
        }
    ) { padding ->
        val current = settings
        if (current == null) {
            Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }

        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Group("Objectif")
            GoalSetting(
                goalLevel = current.goalLevel,
                goalEpochDay = current.goalEpochDay,
                outlook = goal,
                onLevel = { value -> viewModel.update { it.copy(goalLevel = value) } },
                onDate = { value -> viewModel.update { it.copy(goalEpochDay = value) } }
            )

            Group("Rythme quotidien")
            // On change l'intensité, et rien d'autre. Le nouveau plafond s'applique aussitôt —
            // c'est `LearningRepository.decide` qui s'en charge, à chaque lecture —, mais la
            // journée en cours n'est pas rejugée pour autant : elle a son rythme, et une séance
            // déjà faite ne doit pas se rouvrir sur des cartes neuves parce qu'on est passé voir
            // les réglages.
            IntensitySetting(current.intensity) { value ->
                viewModel.update { it.copy(intensity = value) }
            }
            PaceNote(pace, current.sentencesEnabled)
            SwitchSetting(
                title = "Phrases à trou",
                help = "Elles se tapent au clavier chinois, à la fin de la séance, et ce sont " +
                    "elles qui enseignent les particules — 的, 了, 吗 — qu'aucune glose ne peut " +
                    "décrire. Désactivez-les si vous n'avez pas de clavier chinois : leur rythme " +
                    "vous sera rendu tel quel si vous les réactivez.",
                checked = current.sentencesEnabled,
                onChange = { value -> viewModel.update { it.copy(sentencesEnabled = value) } }
            )

            Group("Séance")
            SliderSetting(
                title = "Durée d'une séance",
                value = current.sessionMinutes,
                range = 5..45,
                step = 5,
                format = { "$it min" },
                help = "La durée sert à estimer la charge du jour ; une séance commencée va toujours " +
                    "jusqu'au bout de ses cartes.",
                onCommit = { value -> viewModel.update { it.copy(sessionMinutes = value) } }
            )
            BlocksSetting(current.sessionMinutes, current.sessionBlocks) { value ->
                viewModel.update { it.copy(dailyBlocks = value) }
            }
            SliderSetting(
                title = "Exigence de mémorisation",
                // La rétention est une probabilité, montrée en pourcentage : c'est la part de ce
                // qu'on veut encore savoir au moment où la révision revient.
                value = (current.retention * 100).roundToInt(),
                range = 80..95,
                step = 5,
                format = { "$it %" },
                help = "Plus l'exigence est haute, plus les révisions reviennent tôt — et plus elles " +
                    "sont nombreuses. Quatre-vingt-dix pour cent est le réglage usuel.",
                onCommit = { value -> viewModel.update { it.copy(retention = value / 100.0) } }
            )

            Group("Affichage")
            SwitchSetting(
                title = "Thème sombre",
                help = "Pour travailler le soir sans s'éblouir.",
                checked = current.darkTheme,
                onChange = { value -> viewModel.update { it.copy(darkTheme = value) } }
            )

            Group("Rappel")
            ReminderSetting(
                enabled = current.reminderEnabled,
                hour = current.reminderHour,
                onEnabled = { value -> viewModel.update { it.copy(reminderEnabled = value) } },
                onHour = { value -> viewModel.update { it.copy(reminderHour = value) } }
            )

            Group("Caractères déjà connus")
            SettingCard(
                title = "Triage",
                help = "Reprendre le triage permet de déclarer d'autres caractères comme déjà " +
                    "reconnus ou déjà écrits. Ce qui a été travaillé n'est pas effacé."
            ) {
                OutlinedButton(onRestartTriage, Modifier.fillMaxWidth().heightIn(min = 46.dp)) {
                    Text("Reprendre le triage")
                }
            }
        }
    }
}

/**
 * Le rappel quotidien, et l'heure à laquelle il sonne.
 *
 * À partir d'Android 13, une notification demande une permission : sans elle le rappel serait
 * perdu sans un mot. Elle se demande au moment où l'on active le rappel, et un refus le coupe,
 * pour que l'interrupteur ne promette pas ce qui n'arrivera pas.
 */
@Composable
private fun ReminderSetting(
    enabled: Boolean,
    hour: Int,
    onEnabled: (Boolean) -> Unit,
    onHour: (Int) -> Unit
) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        onEnabled(granted)
    }
    SwitchSetting(
        title = "Rappel quotidien",
        help = "Une notification par jour, pour ne pas laisser passer la séance. L'heure est " +
            "approximative : Android regroupe les rappels pour économiser la batterie.",
        checked = enabled,
        onChange = { value ->
            val needsPermission = value && Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            if (needsPermission) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else onEnabled(value)
        }
    )
    AnimatedVisibility(enabled) {
        SliderSetting(
            title = "Heure du rappel",
            value = hour.coerceIn(REMINDER_HOURS),
            range = REMINDER_HOURS,
            format = { "$it h" },
            help = "Choisissez un moment où vous avez le quart d'heure devant vous.",
            onCommit = onHour
        )
    }
}

private val REMINDER_HOURS = 6..23

/**
 * À quel point on accepte d'être bousculé — le seul réglage qui reste sur le rythme.
 *
 * Les trois positions ne nomment aucun nombre, et c'est le fond de l'affaire : personne ne sait
 * dire « cinq caractères par jour » avant d'avoir travaillé plusieurs semaines, alors que tout le
 * monde sait dire s'il préfère avancer prudemment ou être poussé. Ce qu'elles déplacent, ce sont
 * les seuils d'erreur et de retard à partir desquels le rythme bouge.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IntensitySetting(current: Intensity, onChange: (Intensity) -> Unit) = SettingCard(
    title = "Intensité",
    // L'explication est celle de la position choisie, et suit donc les puces : bulle ouverte,
    // passer de l'une à l'autre les compare, ce qui est la seule façon de choisir entre trois
    // mots qui ne nomment aucun nombre.
    help = when (current) {
        Intensity.PRUDENT -> "Le rythme ralentit dès la première difficulté et ne remonte que " +
            "si tout est parfaitement à jour. Pour reprendre après une coupure, ou pour ne " +
            "jamais se sentir en retard."
        Intensity.NORMAL -> "Le rythme suit ce que vous encaissez : il ralentit quand les " +
            "oublis s'accumulent ou que le retard occupe la séance, il remonte dès qu'il y a " +
            "de la place."
        Intensity.SOUTENU -> "Le rythme continue de monter tant que ce n'est pas franchement " +
            "trop, quitte à laisser du retard s'installer. Pour avancer vite, en acceptant des " +
            "séances longues."
    }
) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        Intensity.entries.forEachIndexed { index, intensity ->
            SegmentedButton(
                selected = intensity == current,
                onClick = { onChange(intensity) },
                shape = SegmentedButtonDefaults.itemShape(index, Intensity.entries.size)
            ) { Text(intensityLabel(intensity)) }
        }
    }
}

/**
 * En combien de fois la séance du jour se fait.
 *
 * Le réglage ne s'affiche qu'au-dessus du seuil, et c'est délibéré : couper un quart d'heure en
 * deux ne résout aucun problème et ferait un choix de plus à porter. Une séance longue, elle, ne
 * se trouve pas toujours d'un bloc dans une journée — le même travail posé en deux ou trois fois
 * se tient, alors qu'une demi-heure d'affilée se saute.
 *
 * Le budget ne bouge pas : trois blocs d'une séance de trente minutes font trente minutes. Le
 * dire est nécessaire, la lecture naturelle étant qu'on ajoute des séances.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BlocksSetting(sessionMinutes: Int, current: Int, onChange: (Int) -> Unit) {
    if (!SessionSplit.splittable(sessionMinutes)) return
    val choices = 1..SessionSplit.maxBlocks(sessionMinutes)
    SettingCard(
        title = "Séance en plusieurs fois",
        help = "Vos ${sessionMinutes} min restent ${sessionMinutes} min : elles se répartissent " +
            "entre les blocs, elles ne s'y ajoutent pas. Chaque bloc reprend la séance du jour " +
            "là où le précédent l'a laissée, et le premier porte les nouveautés — c'est là que " +
            "l'attention est la plus fraîche."
    ) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            choices.forEachIndexed { index, blocks ->
                SegmentedButton(
                    selected = blocks == current,
                    onClick = { onChange(blocks) },
                    shape = SegmentedButtonDefaults.itemShape(index, choices.count())
                ) {
                    Text(
                        if (blocks == 1) "D'une traite"
                        else "$blocks × ${sessionMinutes / blocks} min"
                    )
                }
            }
        }
    }
}

private fun intensityLabel(intensity: Intensity) = when (intensity) {
    Intensity.PRUDENT -> "Prudent"
    Intensity.NORMAL -> "Normal"
    Intensity.SOUTENU -> "Soutenu"
}

/**
 * Les trois rythmes du jour, montrés et non réglés, avec les deux mesures qui les ont décidés.
 *
 * Le vocabulaire s'était déjà passé de curseur : un nombre fixe n'aurait pas de bonne valeur, le
 * HSK 1 demandant 0,6 mot par caractère et le HSK 6 en demandant 3,7. Les caractères et les
 * phrases l'ont rejoint, pour une raison voisine — leur bonne valeur ne se devine pas davantage,
 * mais elle se mesure : elle est écrite dans le journal de révision depuis la première carte.
 *
 * Les deux mesures sont montrées telles quelles, et pas seulement leur conclusion. C'est ce qui
 * rend le réglage vérifiable : on peut être d'accord ou non avec la décision, mais on voit sur
 * quoi elle porte.
 */
@Composable
private fun PaceNote(pace: PaceExplanation?, sentencesEnabled: Boolean) = SettingCard(
    title = "Rythme actuel",
    help = "Le rythme des caractères se règle seul, d'un cran par jour au plus, sur votre " +
        "retard et vos oublis. Celui des mots s'en déduit, pour que le vocabulaire du niveau " +
        "s'achève en même temps que ses caractères. Un mot n'arrive qu'une fois tous ses " +
        "caractères sus, et la durée de séance borne ce qui entre réellement."
) {
    PaceLine("Nouveaux caractères par jour", pace?.charPace)
    PaceLine("Nouveaux mots par jour", pace?.wordsPerDay)
    if (sentencesEnabled) PaceLine("Nouvelles phrases par jour", pace?.sentencePace)
    // Les deux mesures restent visibles, elles : ce ne sont pas des explications mais l'état du
    // jour, et c'est d'elles que la carte tire tout son intérêt. La replier reviendrait à ne
    // plus montrer que trois nombres tombés du ciel.
    Text(
        pace?.let { measurementOf(it.characters) } ?: "…",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun PaceLine(title: String, value: Int?) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            value?.toString() ?: "…",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )
    }

/** Les deux mesures qui décident du rythme, dites en français. */
internal fun measurementOf(decision: PaceDecision): String {
    val load = "Votre retard occupe ${(decision.load * 100).roundToInt()} % d'une séance"
    val accuracy = decision.accuracy?.let {
        "${(it * 100).roundToInt()} % de réussite sur quatorze jours " +
            "(${decision.reviews} révision${if (decision.reviews > 1) "s" else ""})"
    } ?: "pas encore de révision à mesurer"
    val verdict = when (decision.reason) {
        PaceReason.BACKLOG -> "Le retard prime : le rythme redescend jusqu'à ce qu'il se résorbe."
        PaceReason.ERRORS -> "Trop d'oublis : en ajouter n'arrangerait rien, le rythme redescend."
        PaceReason.ROOM -> "Il reste de la place : le rythme monte d'un cran."
        PaceReason.HELD -> "Tout est dans les clous : le rythme ne bouge pas."
        PaceReason.WARMING_UP -> "Trop peu de révisions pour juger : le rythme attend plutôt que " +
            "de deviner."
    }
    return "$load, $accuracy. $verdict"
}

@Composable
private fun Group(title: String) =
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)

/** Silence à observer après le dernier mouvement du curseur avant d'enregistrer. */
private const val COMMIT_DELAY_MILLIS = 350L

/**
 * Un réglage chiffré.
 *
 * La valeur affichée suit le doigt ; elle ne s'enregistre qu'une fois le curseur immobile. Le
 * curseur émet une valeur par pixel parcouru, et les écrire toutes ferait autant d'allers-retours
 * au disque.
 *
 * L'enregistrement est déclenché par la valeur affichée, et non par `onValueChangeFinished` :
 * une tape directe sur la piste déplace le curseur sans jamais appeler ce rappel, si bien que la
 * valeur montrée et la valeur enregistrée divergeaient — et que quitter l'écran défaisait le
 * réglage qu'on venait de faire.
 */
@Composable
private fun SliderSetting(
    title: String,
    value: Int,
    range: IntRange,
    help: String,
    step: Int = 1,
    format: (Int) -> String = { it.toString() },
    onCommit: (Int) -> Unit
) {
    // Réamorcé dès que la valeur enregistrée change : c'est ce qui remet le curseur en place
    // après un import de sauvegarde, sans quoi il garderait la position d'avant.
    var position by remember(value) { mutableFloatStateOf(value.toFloat()) }
    val shown = (position / step).roundToInt() * step

    LaunchedEffect(shown) {
        if (shown != value) {
            delay(COMMIT_DELAY_MILLIS)
            onCommit(shown)
        }
    }
    // Quitter l'écran dans ce délai annulait l'écriture avec l'effet : le réglage revenait à sa
    // valeur d'avant sans que rien ne le dise. Ce qui reste à écrire l'est en partant.
    val pending by rememberUpdatedState(shown.takeIf { it != value })
    val commit by rememberUpdatedState(onCommit)
    DisposableEffect(Unit) { onDispose { pending?.let { commit(it) } } }

    SettingCard(
        title = title,
        help = help,
        trailing = {
            Text(
                format(shown),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    ) {
        Slider(
            value = position,
            onValueChange = { position = it },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            // Un cran par valeur atteignable, moins les deux bornes.
            steps = ((range.last - range.first) / step - 1).coerceAtLeast(0)
        )
    }
}

@Composable
private fun SwitchSetting(title: String, help: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    SettingCard(title = title, help = help, trailing = { Switch(checked, onChange) })

/**
 * Un réglage : son titre, sa commande, et son explication repliée derrière une bulle « i ».
 *
 * Tous ces commentaires s'affichaient auparavant en permanence. L'écran des paramètres faisait
 * trois écrans de haut et chaque réglage se cherchait au milieu de sa notice, alors qu'on ne
 * revient ici que pour déplacer un curseur dont on a déjà compris l'effet. Aucun texte n'est
 * supprimé pour autant — un réglage qu'on ne comprend pas ne se règle pas —, mais aucun ne
 * s'affiche avant qu'on le demande.
 *
 * L'explication s'ouvre **sous** la commande et jamais entre le titre et elle : au-dessus, elle
 * pousserait le curseur ou l'interrupteur vers le bas au moment précis où le doigt s'y tend.
 */
@Composable
private fun SettingCard(
    title: String,
    help: String,
    /** Ce qui se lit au bout de la ligne de titre : une valeur, un interrupteur. */
    trailing: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit = {}
) {
    // La clé est le titre : deux appels au même composable depuis le même écran partageraient
    // sinon la même entrée de sauvegarde, et rouvrir les paramètres déplierait la mauvaise bulle.
    var helpShown by rememberSaveable(key = title) { mutableStateOf(false) }

    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 18.dp).padding(top = 6.dp, bottom = 18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                IconButton({ helpShown = !helpShown }) {
                    Icon(
                        Icons.Outlined.Info,
                        contentDescription =
                            if (helpShown) "Masquer l'explication" else "Afficher l'explication",
                        // Teintée une fois ouverte : sinon rien ne relie le texte apparu à la
                        // bulle sur laquelle on vient d'appuyer.
                        tint = if (helpShown) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outline
                    )
                }
                Spacer(Modifier.weight(1f))
                trailing()
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
            // L'espacement est porté par le texte lui-même : dans l'arrangement de la colonne, il
            // resterait en place une fois l'explication repliée et creuserait chaque carte.
            AnimatedVisibility(helpShown) {
                Text(
                    help,
                    Modifier.padding(top = 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * L'objectif, changeable après coup, et ce qu'il exige aujourd'hui.
 *
 * Il vit ici pour la même raison que le triage : c'est une déclaration faite à l'installation, et
 * une déclaration se révise. Une date choisie deux mois plus tôt sur une idée vague de ce que
 * représentait le HSK 3 ne doit pas rester gravée pour autant.
 *
 * Comme les rythmes juste au-dessus, l'exigence est **montrée** et non réglée : ce que la date
 * demande est un calcul, pas une préférence. Ce qui se règle, ce sont ses deux données — le
 * niveau et la date.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GoalSetting(
    goalLevel: Int,
    goalEpochDay: Long,
    outlook: GoalOutlook?,
    onLevel: (Int) -> Unit,
    onDate: (Long) -> Unit
) {
    var picking by remember { mutableStateOf(false) }
    val today = remember { java.time.LocalDate.now().toEpochDay() }

    SettingCard(
        title = "Objectif",
        help = "Le niveau visé et la date de l'examen. Ensemble, ils donnent le travail " +
            "quotidien à fournir — et le niveau visé borne la découverte : rien au-delà ne sera " +
            "introduit avant que le HSK blanc ait été passé."
    ) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val levels = LevelProgression.FIRST_LEVEL..LevelProgression.LAST_LEVEL
            levels.forEachIndexed { index, level ->
                SegmentedButton(
                    selected = level == goalLevel,
                    onClick = { onLevel(level) },
                    shape = SegmentedButtonDefaults.itemShape(index, levels.count())
                ) { Text("$level") }
            }
        }
        OutlinedButton(
            onClick = { picking = true },
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (goalEpochDay > 0) formatGoalDate(goalEpochDay) else "Choisir une date") }

        outlook?.let {
            Text(
                if (it.done) "Niveau acquis : il ne reste que des révisions, et le HSK blanc."
                else "Demandé ${it.requiredCharPace} caractère${if (it.requiredCharPace > 1) "s" else ""} " +
                    "par jour, tenu ${it.actualCharPace}. Séance recommandée : " +
                    "${it.recommendedMinutes} min.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (picking) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = goalEpochDay.coerceAtLeast(today) * MILLIS_PER_DAY,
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

private const val MILLIS_PER_DAY = 86_400_000L
