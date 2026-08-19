package fr.hanzicoach.domain

/** Ce qui s'est passé pendant une carte, résumé pour en déduire une note. */
data class Attempt(
    val strokeCount: Int,
    val wrongStrokes: Int,
    val hintsUsed: Int,
    val elapsedMillis: Long,
    /** L'utilisateur a renoncé et demandé la réponse. */
    val revealed: Boolean = false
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

    /** En deçà, le rappel a été immédiat. */
    private const val FAST_MILLIS_PER_STROKE = 900L

    fun estimate(attempt: Attempt): Rating {
        if (attempt.revealed) return Rating.AGAIN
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
            perStroke >= SLOW_MILLIS_PER_STROKE -> Rating.HARD
            else -> Rating.GOOD
        }
    }
}
