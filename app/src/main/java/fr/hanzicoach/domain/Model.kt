package fr.hanzicoach.domain

import java.time.Instant

/**
 * Ce qu'une carte demande de faire.
 *
 * Les trois premières portent sur un caractère. [WORD_PRODUCTION] porte sur un mot : le sens
 * français est affiché et le mot chinois se trace, case par case. C'est bien de la production
 * et non de la reconnaissance — on part du sens pour retrouver la forme —, et cela évite d'avoir
 * à taper du français, dont les gloses issues de CFDict sont trop approximatives pour être
 * exigées au caractère près.
 *
 * [CLOZE] porte sur une phrase dont un mot est masqué, à retrouver au clavier. C'est la seule
 * compétence qui ne se trace pas, et la seule qui enseigne les particules : 的, 了, 吗 n'ont
 * aucun sens autonome à gloser, mais une phrase à trou les place exactement là où leur emploi se
 * décide. Comme Android ne permet pas de basculer le clavier par programme, ces cartes sont
 * regroupées en fin de séance, pour n'imposer qu'un seul changement de clavier.
 */
enum class Skill { RECOGNITION, WRITING, TONE, WORD_PRODUCTION, CLOZE }

/**
 * Nature de l'objet révisé : un caractère isolé, un mot du vocabulaire, une phrase à trou.
 *
 * Les trois partagent le même moteur FSRS et la même séance. Ce qu'ils ne partagent pas, ce sont
 * les agrégats : le quota de nouveautés du jour et le seuil de retard qui suspend la découverte se
 * comptent **par nature**, faute de quoi une nature avalerait silencieusement la place de l'autre.
 * La progression de niveau HSK, elle, compte les caractères et les mots séparément, et exige les
 * deux (voir [LevelStatus]) ; les phrases n'y entrent pas, leur stock étant sans fin.
 */
enum class ItemType { CHARACTER, WORD, SENTENCE }

/**
 * Phase de la séance dont provient une carte.
 *
 * `PRACTICE` est à part : c'est la révision libre, qui rejoue ce qui est déjà connu une fois
 * la séance du jour terminée. Elle est journalisée comme le reste — l'activité du jour reste
 * juste — mais elle ne touche ni les états FSRS ni la validation d'un niveau : s'entraîner autant
 * qu'on veut ne doit pas faire avancer l'acquisition plus vite que l'oubli ne l'exige.
 */
enum class Phase { VERIFICATION, DISCOVERY, REVIEW, RECOVERY, PRACTICE }

/** Ce que l'utilisateur a déclaré au triage initial. */
enum class Claim { RECOGNISED, WRITTEN }

/**
 * Note FSRS d'une réponse.
 *
 * [EASY] n'est plus jamais déduit : il ne se méritait que par la vitesse, et la vitesse a cessé
 * d'être notée (voir [GradeEstimator]). Il reste ici parce que le moteur FSRS-6 est défini sur
 * quatre grades — une sauvegarde antérieure peut en porter, et le planificateur doit savoir les
 * relire.
 */
enum class Rating { AGAIN, HARD, GOOD, EASY }

/** État de mémorisation FSRS d'un couple (objet révisé, compétence). */
data class LearningState(
    val itemId: String,
    val skill: Skill,
    /**
     * Par défaut un caractère : c'est la seule nature que le triage et le moteur FSRS aient à
     * fabriquer eux-mêmes. Les mots et les phrases arrivent toujours par une [Card], qui, elle,
     * exige le type — on ne peut donc pas en oublier un par distraction.
     */
    val itemType: ItemType = ItemType.CHARACTER,
    val level: Int = 1,
    val stabilityDays: Double = 0.0,
    val difficulty: Double = 5.0,
    val dueAt: Instant = Instant.EPOCH,
    val lapses: Int = 0,
    val lastReviewAt: Instant? = null
) {
    /** Probabilité de se souvenir maintenant, selon la courbe d'oubli FSRS-6. */
    fun recallProbability(now: Instant): Double {
        if (lastReviewAt == null || stabilityDays <= 0.0) return 0.0
        val elapsed = (now.epochSecond - lastReviewAt.epochSecond).coerceAtLeast(0) / 86_400.0
        val decay = -FsrsScheduler.DEFAULT_PARAMETERS[20]
        val factor = Math.pow(0.9, 1.0 / decay) - 1.0
        return Math.pow(1.0 + factor * elapsed / stabilityDays, decay)
    }

    /** Seuil de « maîtrisé » retenu dans toute l'application : trois semaines de stabilité. */
    val isMastered: Boolean get() = stabilityDays >= MASTERED_STABILITY_DAYS

    companion object {
        const val MASTERED_STABILITY_DAYS = 21.0

        /**
         * Seuil de « validé », celui qui ouvre le niveau HSK suivant : le caractère a été
         * retrouvé au moins une fois sans échec. Un premier passage raté laisse une stabilité
         * de quelques heures, un premier passage réussi plus d'une journée — c'est exactement
         * ce que cette borne sépare.
         */
        const val VALIDATED_STABILITY_DAYS = 1.0
    }
}
