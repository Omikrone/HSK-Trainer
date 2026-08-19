package fr.hanzicoach.domain

import java.time.Instant

/** Un caractère candidat, réduit à ce dont le planificateur a besoin. */
data class CharacterRef(val id: String, val level: Int, val introOrder: Int, val strokeCount: Int)

/** Une carte à présenter pendant la séance. */
data class Card(val charId: String, val skill: Skill, val phase: Phase, val estimatedSeconds: Int)

data class SessionPlan(val cards: List<Card>) {
    val estimatedSeconds: Int get() = cards.sumOf { it.estimatedSeconds }
    fun countIn(phase: Phase) = cards.count { it.phase == phase }
}

/** Ce que le planificateur doit connaître de l'état actuel. */
data class PlannerInput(
    val now: Instant,
    val budgetSeconds: Int,
    val newPerDay: Int,
    val targetLevel: Int,
    /** États FSRS existants, tous caractères et compétences confondus. */
    val states: List<LearningState>,
    /** Caractères déclarés connus au triage et pas encore vérifiés. */
    val unverifiedClaims: List<ClaimedCharacter>,
    /** Caractères jamais vus, triés par introOrder croissant. */
    val neverSeen: List<CharacterRef>,
    /** Nouveaux caractères déjà introduits aujourd'hui. */
    val introducedToday: Int = 0
)

data class ClaimedCharacter(val ref: CharacterRef, val claim: Claim, val dueAt: Instant)

/**
 * Compose la séance quotidienne.
 *
 * Le principe directeur est un **budget de temps**, pas un nombre de questions. La V1 calculait
 * `minutes * 60 / 45`, en supposant 45 secondes par question quelle que soit sa nature : une
 * reconnaissance de sens et le tracé de mémoire d'un caractère de dix-huit traits n'ont pourtant
 * rien de comparable. Ici chaque type de carte porte son coût estimé, et la séance s'arrête quand
 * le budget est épuisé.
 *
 * Chaque phase reçoit sa propre part du budget, ce qui empêche l'une d'écraser les autres :
 * sans cela, six cents caractères déclarés connus au triage noieraient les cinq nouveaux du jour
 * pendant des semaines.
 */
class DailySessionPlanner(
    private val verificationShare: Float = .20f,
    private val discoveryShare: Float = .35f,
    /** Au-delà de ce retard, on cesse d'introduire du nouveau : la dette prime. */
    private val backlogSuspendingNewCards: Int = 60
) {

    fun plan(input: PlannerInput): SessionPlan {
        val cards = mutableListOf<Card>()
        val statesByKey = input.states.associateBy { it.charId to it.skill }

        // 1. Vérification — les déclarations du triage, échues, à confirmer.
        val verificationBudget = (input.budgetSeconds * verificationShare).toInt()
        var spent = 0
        for (claimed in input.unverifiedClaims.sortedBy { it.dueAt }) {
            if (claimed.dueAt.isAfter(input.now)) continue
            val card = Card(claimed.ref.id, Skill.RECOGNITION, Phase.VERIFICATION, COST_RECOGNITION)
            if (spent + card.estimatedSeconds > verificationBudget) break
            cards += card
            spent += card.estimatedSeconds
        }

        // 2. Révision — ce qui est dû, le plus en retard d'abord.
        //
        // Les caractères encore en attente de confirmation en sont exclus : leurs états amorcés
        // par le triage sont échus dès le premier jour, si bien qu'ils apparaîtraient à la fois
        // en vérification et en révision. On testerait deux fois le même caractère dans la même
        // séance, et on travaillerait son écriture avant même d'avoir confirmé sa reconnaissance.
        val pendingVerification = input.unverifiedClaims.map { it.ref.id }.toSet()
        val due = input.states
            .filter { !it.dueAt.isAfter(input.now) }
            .filter { it.level <= input.targetLevel }
            .filterNot { it.charId in pendingVerification }
            .sortedBy { it.dueAt }

        // 3. Découverte — les nouveaux du jour, sauf si le retard est déjà trop lourd.
        val quotaLeft = (input.newPerDay - input.introducedToday).coerceAtLeast(0)
        val suspended = due.size >= backlogSuspendingNewCards
        val discoveryBudget = (input.budgetSeconds * discoveryShare).toInt()
        var discoverySpent = 0
        if (!suspended) {
            for (candidate in input.neverSeen.filter { it.level <= input.targetLevel }.take(quotaLeft)) {
                val cost = discoveryCost(candidate)
                if (discoverySpent + cost > discoveryBudget) break
                cards += Card(candidate.id, Skill.WRITING, Phase.DISCOVERY, cost)
                discoverySpent += cost
            }
        }

        // Le reste du budget va aux révisions, y compris ce que les phases précédentes n'ont pas
        // consommé : un budget non dépensé serait du temps d'étude perdu.
        var remaining = input.budgetSeconds - cards.sumOf { it.estimatedSeconds }
        for (state in due) {
            val cost = reviewCost(state.skill)
            if (cost > remaining) continue
            cards += Card(state.charId, state.skill, Phase.REVIEW, cost)
            remaining -= cost
            if (remaining <= 0) break
        }

        return SessionPlan(orderForLearning(cards, statesByKey))
    }

    /**
     * Compose une séance de révision libre : uniquement des caractères déjà rencontrés, les plus
     * fragiles d'abord.
     *
     * Elle existe pour qu'une journée ne se termine pas sur une porte fermée. La séance du jour
     * est bornée par ce que l'oubli réclame, et c'est très bien ainsi ; mais quelqu'un qui veut
     * travailler une heure de plus ne doit pas avoir à attendre demain. D'où deux règles :
     *
     * - **Rien de neuf.** Aucune carte de découverte, aucune vérification de triage. On ne
     *   rejoue que ce qui a déjà un état, donc ce qui a déjà été vu au moins une fois.
     * - **Les difficultés d'abord.** L'ordre suit un score de fragilité — rechutes, difficulté
     *   FSRS, probabilité de rappel actuelle — plutôt que l'échéance, qui ne veut plus rien dire
     *   hors du calendrier de révision.
     *
     * Une seule carte par caractère : les trois compétences partagent ici le même exercice
     * d'écriture, et se les voir enchaîner sur le même caractère n'apprendrait rien de plus.
     */
    fun freeReview(input: PlannerInput): SessionPlan {
        val byCharacter = input.states
            .groupBy { it.charId }
            .mapValues { (_, states) -> states.maxOf { fragility(it, input.now) } }
        val cards = mutableListOf<Card>()
        var remaining = input.budgetSeconds
        for ((charId, _) in byCharacter.entries.sortedByDescending { it.value }) {
            if (remaining < COST_WRITING) break
            cards += Card(charId, Skill.WRITING, Phase.PRACTICE, COST_WRITING)
            remaining -= COST_WRITING
        }
        return SessionPlan(cards)
    }

    /**
     * À quel point ce couple (caractère, compétence) est mal en point : plus le score est haut,
     * plus la révision libre a intérêt à le proposer tôt.
     *
     * Les rechutes pèsent le plus lourd — ce sont des oublis constatés, pas des estimations —,
     * puis vient l'écart de rappel actuel, et enfin la difficulté FSRS, qui départage les
     * caractères sur lesquels rien n'a encore mal tourné.
     */
    private fun fragility(state: LearningState, now: Instant): Double =
        state.lapses * LAPSE_WEIGHT +
            (1.0 - state.recallProbability(now)) +
            (state.difficulty / 10.0)

    /**
     * Reconstruit la file d'attente après une réponse ratée : la carte revient en fin de séance
     * plutôt que d'être perdue pour la journée. C'est le principe des « learning steps ».
     */
    fun requeueFailed(plan: SessionPlan, failed: Card): SessionPlan =
        SessionPlan(plan.cards + failed.copy(phase = Phase.RECOVERY))

    /**
     * Ordonne les cartes pour l'apprentissage : découverte d'abord, tant que l'attention est
     * intacte, puis vérification et révision entremêlées, rattrapage à la fin.
     */
    private fun orderForLearning(
        cards: List<Card>,
        states: Map<Pair<String, Skill>, LearningState>
    ): List<Card> {
        val discovery = cards.filter { it.phase == Phase.DISCOVERY }
        val verification = cards.filter { it.phase == Phase.VERIFICATION }
        // Les cartes les plus fragiles d'abord : c'est là que la révision rapporte le plus.
        val review = cards.filter { it.phase == Phase.REVIEW }
            .sortedBy { states[it.charId to it.skill]?.stabilityDays ?: 0.0 }
        val recovery = cards.filter { it.phase == Phase.RECOVERY }
        return discovery + interleave(verification, review) + recovery
    }

    /** Alterne deux files pour éviter de longues séries d'un même type de carte. */
    private fun interleave(first: List<Card>, second: List<Card>): List<Card> {
        val result = mutableListOf<Card>()
        var i = 0
        var j = 0
        while (i < first.size || j < second.size) {
            if (i < first.size) result += first[i++]
            if (j < second.size) result += second[j++]
            if (j < second.size) result += second[j++]
        }
        return result
    }

    /** Découvrir un caractère coûte d'autant plus cher qu'il a de traits à apprendre. */
    private fun discoveryCost(ref: CharacterRef) =
        (COST_DISCOVERY_BASE + ref.strokeCount * COST_PER_STROKE).coerceAtMost(COST_DISCOVERY_MAX)

    private fun reviewCost(skill: Skill) = when (skill) {
        Skill.RECOGNITION -> COST_RECOGNITION
        Skill.TONE -> COST_TONE
        Skill.WRITING -> COST_WRITING
    }

    private companion object {
        /** Reconnaître un sens : une carte rapide, lue et jugée. */
        const val COST_RECOGNITION = 6

        /** Retrouver le ton : à peine plus long. */
        const val COST_TONE = 8

        /** Tracer de mémoire : l'exercice le plus coûteux. */
        const val COST_WRITING = 25

        /** Une rechute vaut, dans le tri de la révision libre, plus qu'un rappel incertain. */
        const val LAPSE_WEIGHT = 2.0

        const val COST_DISCOVERY_BASE = 20
        const val COST_PER_STROKE = 3
        const val COST_DISCOVERY_MAX = 75
    }
}
