package fr.hanzicoach.domain

import java.time.Instant
import java.time.temporal.ChronoUnit

/** Une déclaration faite pendant le triage initial. */
data class Declaration(val ref: CharacterRef, val claim: Claim)

/**
 * Traduit les déclarations du triage en états FSRS.
 *
 * Le principe : **une déclaration n'est pas une preuve**. Ces caractères ne sont donc pas
 * marqués comme maîtrisés — ils entrent en file de révision rapidement pour être vérifiés.
 * La V1 faisait l'inverse en écrivant une stabilité de 180 jours et une échéance à trois mois,
 * si bien qu'un caractère déclaré connu disparaissait pour un trimestre sans jamais être testé.
 *
 * Deux détails font tout fonctionner :
 *
 * - **Les échéances sont étalées.** Six cents caractères tous dus demain rendraient
 *   l'application inutilisable ; ils sont répartis sur les jours suivants selon le débit de
 *   vérification tenable dans une séance.
 * - **Reconnaître n'est pas écrire.** Un appui simple n'amorce que la reconnaissance et le ton :
 *   après plusieurs années d'étude puis une longue pause, on reconnaît un caractère bien plus
 *   souvent qu'on ne sait le tracer.
 */
object KnowledgeSeeder {

    /** Stabilité initiale d'une reconnaissance déclarée : modeste, à confirmer sous trois jours. */
    const val RECOGNITION_STABILITY_DAYS = 3.0

    /** L'écriture déclarée est encore plus prudente : c'est la compétence qui se perd d'abord. */
    const val WRITING_STABILITY_DAYS = 2.0

    /** Difficulté neutre : on ne présume rien tant que la vérification n'a pas eu lieu. */
    const val NEUTRAL_DIFFICULTY = 5.0

    /**
     * @param verificationsPerDay nombre de vérifications qu'une séance peut absorber ; c'est lui
     *   qui fixe l'étalement, et donc le temps total de balayage des déclarations.
     */
    fun seed(
        declarations: List<Declaration>,
        now: Instant,
        verificationsPerDay: Int = 30
    ): List<LearningState> {
        require(verificationsPerDay > 0) { "le débit de vérification doit être positif" }
        val ordered = declarations.sortedBy { it.ref.introOrder }
        return ordered.flatMapIndexed { index, declaration ->
            val dayOffset = (index / verificationsPerDay).toLong()
            val dueAt = now.plus(dayOffset, ChronoUnit.DAYS)
            val ref = declaration.ref
            buildList {
                add(state(ref, Skill.RECOGNITION, RECOGNITION_STABILITY_DAYS, dueAt, now))
                add(state(ref, Skill.TONE, RECOGNITION_STABILITY_DAYS, dueAt, now))
                if (declaration.claim == Claim.WRITTEN) {
                    add(state(ref, Skill.WRITING, WRITING_STABILITY_DAYS, dueAt, now))
                }
            }
        }
    }

    private fun state(ref: CharacterRef, skill: Skill, stability: Double, dueAt: Instant, now: Instant) =
        LearningState(
            itemId = ref.id,
            skill = skill,
            itemType = ItemType.CHARACTER,
            level = ref.level,
            stabilityDays = stability,
            difficulty = NEUTRAL_DIFFICULTY,
            dueAt = dueAt,
            lapses = 0,
            lastReviewAt = now
        )
}
