package fr.hanzicoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.hanzicoach.data.progress.MasteryRow
import fr.hanzicoach.domain.HskDemand
import fr.hanzicoach.domain.LearningState
import fr.hanzicoach.domain.Skill

/**
 * Où en est un caractère ou un mot, en quatre mots (docs/REFONTE.md) : jamais vu, fragile (moins
 * de trois jours de mémoire), en cours (jusqu'à trois semaines), solide (au-delà).
 *
 * Le lexique, la fiche et les progrès disent la même chose avec les mêmes mots : c'est ici qu'on
 * en décide, une seule fois.
 */
enum class ItemStage(val label: String) {
    NEW("Nouveau"),
    FRAGILE("Fragile"),
    LEARNING("En cours"),
    SOLID("Solide")
}

/**
 * Cet objet est « à reprendre » : oublié deux fois au moins, et raté à sa dernière réponse — la
 * règle de [LearningState.struggling], sur la vue allégée que lisent le lexique et les progrès.
 * C'est aussi celle de la liste « À reprendre » d'Aujourd'hui.
 */
internal fun List<MasteryRow>.struggles(): Boolean =
    any { it.lapses >= LearningState.LAPSES_BEFORE_STRUGGLING && it.lastMissed }

/**
 * Le stade d'un objet d'après ses états par compétence.
 *
 * - aucun état : nouveau ;
 * - à reprendre (voir [struggles]) : fragile, quelle que soit sa stabilité ;
 * - sinon, **la compétence que le programme demande tranche**, l'écriture valant lecture (voir
 *   [HskDemand.satisfiedBy]). Un objet connu seulement autrement — reconnu, mais jamais tracé
 *   quand le tracé est demandé — est en cours : on ne le dit pas solide sur une compétence que
 *   le programme n'attend pas.
 *
 * @param demanded ce que le programme attend de cet objet.
 */
internal fun stageOf(rows: List<MasteryRow>, demanded: Skill): ItemStage {
    if (rows.isEmpty()) return ItemStage.NEW
    if (rows.struggles()) return ItemStage.FRAGILE
    val accepted = HskDemand.satisfiedBy(demanded).map { it.name }
    val reference = rows.filter { it.skill in accepted }.maxByOrNull { it.stabilityDays }
        ?: return ItemStage.LEARNING
    return when {
        reference.stabilityDays >= LearningState.MASTERED_STABILITY_DAYS -> ItemStage.SOLID
        reference.stabilityDays >= LearningState.FRAGILE_STABILITY_DAYS -> ItemStage.LEARNING
        else -> ItemStage.FRAGILE
    }
}

/**
 * La marque d'un stade, la même partout : point ambre pour « fragile », anneau jade pour « en
 * cours », point jade pour « solide ». Un objet nouveau n'en porte pas.
 */
@Composable
internal fun StageMark(stage: ItemStage, modifier: Modifier = Modifier, size: Dp = 10.dp) {
    val colors = LocalHanziColors.current
    val base = modifier.size(size)
    when (stage) {
        ItemStage.NEW -> Box(base)
        ItemStage.FRAGILE -> Box(base.background(colors.amber, CircleShape))
        ItemStage.LEARNING -> Box(base.border(2.dp, colors.jade, CircleShape))
        ItemStage.SOLID -> Box(base.background(colors.jade, CircleShape))
    }
}
