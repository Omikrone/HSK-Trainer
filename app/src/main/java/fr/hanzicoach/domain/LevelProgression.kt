package fr.hanzicoach.domain

/** Où en est le niveau HSK travaillé, en nombre de caractères. */
data class LevelStatus(val level: Int, val validated: Int, val total: Int) {
    val isComplete: Boolean get() = total > 0 && validated >= total
    val ratio: Float get() = if (total <= 0) 0f else (validated.toFloat() / total).coerceIn(0f, 1f)
}

/**
 * Fait avancer le niveau HSK travaillé.
 *
 * L'utilisateur ne fixe aucun objectif : on commence au HSK 1, et le niveau suivant s'ouvre de
 * lui-même quand tous les caractères du niveau courant sont validés. Un objectif demandé au
 * premier démarrage ne pouvait de toute façon pas être choisi en connaissance de cause — on ne
 * sait pas, avant d'avoir commencé, ce que « viser le HSK 4 » représente comme travail.
 *
 * Un caractère est **validé** quand il a été retrouvé au moins une fois dans l'application et
 * que son état n'est pas retombé en réapprentissage (voir [LearningState.VALIDATED_STABILITY_DAYS]).
 * Une simple déclaration au triage ne suffit donc pas : elle doit avoir été confirmée.
 */
object LevelProgression {
    const val FIRST_LEVEL = 1
    const val LAST_LEVEL = 6

    /** Le niveau qui succède à celui de [status] compte tenu de son avancement, ou lui-même. */
    fun next(status: LevelStatus): Int =
        if (status.isComplete && status.level < LAST_LEVEL) status.level + 1 else status.level
}
