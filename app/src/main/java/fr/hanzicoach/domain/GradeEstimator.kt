package fr.hanzicoach.domain

/** Ce qui s'est passé pendant une carte, résumé pour en déduire une note. */
data class Attempt(
    val strokeCount: Int,
    val wrongStrokes: Int,
    val hintsUsed: Int,
    val elapsedMillis: Long,
    /** L'utilisateur a renoncé et demandé la réponse. */
    val revealed: Boolean = false,
    /** Vérifications ratées du caractère entier, quand il a été écrit de mémoire. */
    val failedChecks: Int = 0
)

/**
 * Propose la note FSRS par défaut d'une carte, que l'utilisateur peut corriger d'un geste.
 *
 * Le principe : ce qu'on mesure (traits ratés, indices, temps) est un bon indice du souvenir,
 * pas une mesure de celui-ci. Un tracé réussi après trois indices n'est pas un souvenir facile ;
 * un tracé parfait mais laborieux n'est pas non plus un souvenir solide. La note proposée est
 * donc une estimation présentée avec les quatre boutons, jamais un verdict imposé.
 */
object GradeEstimator {

    /** Au-delà, on considère que le caractère a été reconstruit plutôt que rappelé. */
    private const val SLOW_MILLIS_PER_STROKE = 2_500L

    /**
     * En deçà de ce total, aucune carte n'est jugée laborieuse, quel que soit son nombre de traits.
     *
     * Une carte porte un coût fixe que le nombre de traits ne dit pas : lire le sens, se
     * représenter le caractère, poser le doigt, appuyer sur « Vérifier ». Sur un caractère de deux
     * traits, ce coût-là suffit à dépasser le seuil par trait — 八 retrouvé en six secondes serait
     * annoncé « avec de l'aide » alors qu'il a été écrit sans la moindre hésitation.
     */
    private const val MIN_MILLIS_FOR_SLOW = 10_000L

    /** En deçà, le rappel a été immédiat. */
    private const val FAST_MILLIS_PER_STROKE = 900L

    /** Au-delà, le caractère n'a pas été retrouvé : il a fini par être recopié. */
    private const val FAILED_CHECKS_FOR_AGAIN = 3

    fun estimate(attempt: Attempt): Rating {
        if (attempt.revealed) return Rating.AGAIN

        // Une vérification ratée porte sur le caractère entier, pas sur un trait : elle ne se
        // rapporte donc pas à un nombre de traits, et se juge en valeur absolue. Trois essais
        // manqués disent la même chose qu'un caractère non retrouvé, qu'il fasse deux traits
        // ou vingt.
        if (attempt.failedChecks >= FAILED_CHECKS_FOR_AGAIN) return Rating.AGAIN
        if (attempt.failedChecks > 0) return Rating.HARD
        if (attempt.hintsUsed > 0 || attempt.wrongStrokes > 0) {
            // Un caractère de vingt traits tolère plus d'hésitations qu'un caractère de deux :
            // on raisonne en proportion, pas en valeur absolue.
            val errorRate = (attempt.wrongStrokes + attempt.hintsUsed).toFloat() /
                attempt.strokeCount.coerceAtLeast(1)
            return if (errorRate > .34f) Rating.AGAIN else Rating.HARD
        }
        val perStroke = attempt.elapsedMillis / attempt.strokeCount.coerceAtLeast(1)
        return when {
            perStroke <= FAST_MILLIS_PER_STROKE -> Rating.EASY
            perStroke >= SLOW_MILLIS_PER_STROKE &&
                attempt.elapsedMillis >= MIN_MILLIS_FOR_SLOW -> Rating.HARD
            else -> Rating.GOOD
        }
    }
}
