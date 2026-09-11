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
    val failedChecks: Int = 0,
    /**
     * Essais où la lecture était bonne et où seul le ton manquait.
     *
     * Ils sont comptés à part parce qu'ils ne valent pas un essai perdu. Retrouver `bu ke qi`
     * devant 不客气 et se tromper de ton, ce n'est pas ne pas savoir : c'est savoir la moitié de
     * ce que la carte demande, et la moitié qui manque est justement celle qu'on vient
     * d'apprendre en lisant la correction. Les mettre sur le même pied qu'une lecture fausse
     * envoyait au rattrapage quelqu'un qui n'avait jamais cessé de reconnaître le mot.
     */
    val toneSlips: Int = 0,
    /**
     * Les syllabes ont été retrouvées, au ton près au moins.
     *
     * La carte de prononciation demande deux choses à la fois, la lecture et son ton, et elle n'a
     * pas de moyen terme : on la quitte juste ou fausse. Celui qui écrit `xiansheng` sans jamais
     * retrouver le premier ton, et qui finit par demander la réponse ou par épuiser ses essais, ne
     * se souvenait pourtant pas de rien — il savait la moitié de ce qui était demandé, et c'est
     * exactement la moitié que `toneSlips` facture à demi-prix tant que la carte se termine bien.
     * La noter « à revoir » parce qu'elle s'est mal terminée efface cette moitié-là.
     */
    val readingFound: Boolean = false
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

    /**
     * Ce que pèse un essai manqué, et ce que pèse un ton manqué : deux contre un.
     *
     * Le compte se fait en demi-essais pour n'avoir pas à manier de fractions. Un ton manqué
     * suffit donc encore à faire descendre la carte de « juste du premier coup » à « retrouvé,
     * mais avec de l'aide » — l'erreur est réelle et l'échéance doit s'en ressentir —, mais il en
     * faut six pour la renvoyer au rattrapage, là où trois lectures fausses y suffisent.
     */
    private const val MISS_WEIGHT = 2
    private const val TONE_SLIP_WEIGHT = 1

    /** Part d'erreurs au-delà de laquelle un tracé n'est plus une hésitation mais un oubli. */
    private const val ERROR_RATE_FOR_AGAIN = .34f

    fun estimate(attempt: Attempt): Rating {
        val rating = judge(attempt)
        // Une lecture retrouvée ne retombe pas à rien parce que le ton a manqué jusqu'au bout :
        // voir [Attempt.readingFound]. Le plancher ne remonte que la note la plus basse — il ne
        // transforme pas une carte hésitante en carte sue.
        return if (rating == Rating.AGAIN && attempt.readingFound) Rating.HARD else rating
    }

    private fun judge(attempt: Attempt): Rating {
        if (attempt.revealed) return Rating.AGAIN

        // Une vérification ratée porte sur le caractère entier, pas sur un trait : elle ne se
        // rapporte donc pas à un nombre de traits, et se juge en valeur absolue. Trois essais
        // manqués disent la même chose qu'un caractère non retrouvé, qu'il fasse deux traits
        // ou vingt. Un ton manqué compte pour la moitié d'un essai : voir [Attempt.toneSlips].
        val missed = attempt.failedChecks * MISS_WEIGHT + attempt.toneSlips * TONE_SLIP_WEIGHT
        if (missed >= FAILED_CHECKS_FOR_AGAIN * MISS_WEIGHT) return Rating.AGAIN
        if (missed > 0) return Rating.HARD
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
