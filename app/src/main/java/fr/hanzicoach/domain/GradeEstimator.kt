package fr.hanzicoach.domain

/** Ce qui s'est passé pendant une carte, résumé pour en déduire une note. */
data class Attempt(
    val strokeCount: Int,
    val wrongStrokes: Int,
    val hintsUsed: Int,
    /**
     * Durée de la carte. Elle est journalisée — l'écran des progrès en fait le temps passé —
     * mais elle n'entre pas dans la note : voir [GradeEstimator].
     */
    val elapsedMillis: Long,
    /** L'utilisateur a renoncé et demandé la réponse. */
    val revealed: Boolean = false,
    /** Vérifications ratées du caractère entier, quand il a été écrit de mémoire. */
    val failedChecks: Int = 0
)

/**
 * Déduit la note FSRS d'une carte de ce qui s'y est passé.
 *
 * Le principe : ce qu'on mesure — traits ratés, essais manqués, indices demandés — est un bon
 * indice du souvenir. Un tracé réussi après trois indices n'est pas un souvenir facile ; une
 * réponse trouvée du premier coup, sans aide, en est un.
 *
 * Le temps de réponse, lui, ne compte pas. Il l'a longtemps fait : en deçà d'un seuil la carte
 * était « sans la moindre hésitation », au-delà elle était « retrouvée, mais lentement ». Ce
 * signal-là mesurait trop de choses qui n'ont rien à voir avec la mémoire — le téléphone posé
 * pour répondre à quelqu'un, un caractère relu par curiosité, la main qui trace lentement par
 * application plutôt que par hésitation — et il s'invitait dans le calendrier de révision comme
 * s'il s'agissait d'un oubli. Ce qui reste noté est ce que la carte a réellement constaté :
 * des erreurs, ou aucune.
 */
object GradeEstimator {

    /** Au-delà, le caractère n'a pas été retrouvé : il a fini par être recopié. */
    private const val FAILED_CHECKS_FOR_AGAIN = 3

    /** Part d'erreurs au-delà de laquelle un tracé n'est plus une hésitation mais un oubli. */
    private const val ERROR_RATE_FOR_AGAIN = .34f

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
            return if (errorRate > ERROR_RATE_FOR_AGAIN) Rating.AGAIN else Rating.HARD
        }
        return Rating.GOOD
    }
}
