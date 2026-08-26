package fr.hanzicoach.domain

/**
 * Où en est le niveau HSK travaillé, dans ses deux moitiés.
 *
 * Un niveau, ce sont des caractères **et** un vocabulaire : le HSK 1 enseigne 246 caractères et
 * 153 mots qui portent une carte. N'en compter que la première moitié ouvrait le niveau suivant
 * alors que la moitié du programme restait à faire — et le vocabulaire, lui, ne rattrape jamais
 * son retard, puisqu'un mot ne se débloque qu'une fois tous ses caractères sus.
 *
 * `validatedWords` et `totalWords` ne comptent que les mots qui reçoivent une carte : ni les
 * particules et classificateurs, dont aucune glose ne désigne une réponse exigible, ni les mots
 * d'un seul caractère, qui se valident avec leur caractère (voir `CatalogDao`).
 */
data class LevelStatus(
    val level: Int,
    val validated: Int,
    val total: Int,
    val validatedWords: Int = 0,
    val totalWords: Int = 0
) {
    /** Les caractères du niveau sont tous validés. */
    val charactersComplete: Boolean get() = total > 0 && validated >= total

    /**
     * Les mots du niveau sont tous validés. Un niveau sans mot à carte — cas qui n'existe pas
     * dans le catalogue livré, mais qu'un catalogue partiel produirait — est réputé acquis de ce
     * côté-là plutôt que bloqué à jamais.
     */
    val wordsComplete: Boolean get() = totalWords <= 0 || validatedWords >= totalWords

    val isComplete: Boolean get() = charactersComplete && wordsComplete

    /**
     * Avancement du niveau entier, caractères et mots confondus : c'est ce qu'il faut terminer
     * pour passer au suivant, donc c'est ce que la barre de l'accueil doit montrer.
     */
    val ratio: Float
        get() = (total + totalWords).let {
            if (it <= 0) 0f else ((validated + validatedWords).toFloat() / it).coerceIn(0f, 1f)
        }
}

/**
 * Fait avancer le niveau HSK travaillé, sans jamais dépasser le niveau visé.
 *
 * Le niveau suivant s'ouvre de lui-même quand tout le niveau courant est validé. Il a longtemps
 * été impossible de s'arrêter quelque part : l'utilisateur ne fixait aucun objectif, au motif
 * qu'un objectif demandé au premier démarrage ne pouvait pas être choisi en connaissance de
 * cause — on ne sait pas, avant d'avoir commencé, ce que « viser le HSK 4 » représente comme
 * travail. L'objection était juste, et c'est elle qui a dicté la forme qu'a prise l'objectif : on
 * ne demande pas un niveau nu mais un niveau **et une date**, et c'est l'application qui répond à
 * la question, en chiffrant la durée de séance que cette date exige (voir `GoalPlanner`). Le
 * choix se fait donc en connaissance de cause parce que le calcul est fait à la place de celui
 * qui choisit, pas parce qu'il aurait appris entre-temps.
 *
 * Le plafond, lui, n'est pas qu'un confort : sans lui, un HSK 1 terminé ouvrirait le HSK 2 dans
 * la seconde, et le HSK blanc qui doit constater l'arrivée n'aurait plus rien à constater — on
 * l'aurait dépassé avant de l'avoir passé.
 *
 * Un caractère est **validé** quand il a été écrit de mémoire au moins une fois dans
 * l'application et que son état d'écriture n'est pas retombé en réapprentissage (voir
 * [LearningState.VALIDATED_STABILITY_DAYS]) ; un mot l'est aux mêmes conditions, son sens
 * français donné et son écriture retrouvée. C'est bien le tracé qui est exigé de part et
 * d'autre, et non la reconnaissance : celle-ci se demande en désignant une glose parmi quatre,
 * ce qui ne dit rien de ce que l'application enseigne. Une simple déclaration au triage ne suffit
 * pas davantage : elle doit avoir été confirmée par un tracé.
 */
object LevelProgression {
    const val FIRST_LEVEL = 1
    const val LAST_LEVEL = 6

    /**
     * Le niveau qui succède à celui de [status] compte tenu de son avancement, ou lui-même.
     *
     * [ceiling] est le niveau visé : la progression s'y arrête. Sa valeur par défaut laisse le
     * parcours aller jusqu'au bout, ce qui est le comportement de qui n'a pas d'objectif.
     */
    fun next(status: LevelStatus, ceiling: Int = LAST_LEVEL): Int =
        if (status.isComplete && status.level < minOf(ceiling, LAST_LEVEL)) status.level + 1
        else status.level
}
