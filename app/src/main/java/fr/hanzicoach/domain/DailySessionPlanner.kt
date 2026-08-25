package fr.hanzicoach.domain

import java.time.Instant
import java.util.IdentityHashMap

/** Un caractère candidat, réduit à ce dont le planificateur a besoin. */
data class CharacterRef(val id: String, val level: Int, val introOrder: Int, val strokeCount: Int)

/**
 * Un mot candidat. `charCount` est le nombre de cases à tracer, donc ce qui fait le coût de la
 * carte : le tracé d'un mot de trois caractères prend trois fois celui d'un mot d'un caractère.
 */
data class WordRef(val id: String, val level: Int, val charCount: Int)

/** Une phrase à trou candidate. */
data class SentenceRef(val id: String, val level: Int)

/** Une carte à présenter pendant la séance. */
data class Card(
    val itemId: String,
    val itemType: ItemType,
    val skill: Skill,
    val phase: Phase,
    val estimatedSeconds: Int
)

data class SessionPlan(val cards: List<Card>) {
    val estimatedSeconds: Int get() = cards.sumOf { it.estimatedSeconds }
    fun countIn(phase: Phase) = cards.count { it.phase == phase }
}

/**
 * Une carte déjà jouée aujourd'hui, réduite à ce qui permet d'en retrouver le prix.
 *
 * Le journal de révision ne garde pas le coût estimé d'une carte, seulement de quoi le
 * recalculer : c'est ce que cette vue porte. `size` est la mesure dont dépend le prix d'une
 * découverte — le nombre de traits pour un caractère, le nombre de cases pour un mot ; les autres
 * cartes se tarifent sur la seule compétence et l'ignorent.
 */
data class PlayedCard(
    val itemId: String,
    val itemType: ItemType,
    val skill: Skill,
    val phase: Phase,
    val size: Int = 0
)

/** Ce que le planificateur doit connaître de l'état actuel. */
data class PlannerInput(
    val now: Instant,
    val budgetSeconds: Int,
    /**
     * Quotas quotidiens, un par nature (voir [ItemType]).
     *
     * Aucun n'a de valeur par défaut, volontairement : une valeur par défaut de zéro a déjà
     * laissé passer un quota oublié à l'appel, et le symptôme — une nature qui n'apparaît jamais
     * dans la séance — ne ressemble en rien à sa cause.
     */
    val newCharsPerDay: Int,
    val newWordsPerDay: Int,
    val newSentencesPerDay: Int,
    val targetLevel: Int,
    /** États FSRS existants, toutes natures et compétences confondues. */
    val states: List<LearningState>,
    /** Caractères déclarés connus au triage et pas encore vérifiés. */
    val unverifiedClaims: List<ClaimedCharacter>,
    /** Caractères jamais vus, triés par introOrder croissant. */
    val neverSeen: List<CharacterRef>,
    /**
     * Mots jamais vus **et déjà débloqués** : tous leurs caractères sont validés en écriture.
     * Le filtre est fait en amont, là où les états et la table de jointure se recoupent.
     */
    val neverSeenWords: List<WordRef> = emptyList(),
    /**
     * Phrases jamais vues **et déjà jouables** : tout ce qu'elles emploient est su, et leur mot
     * masqué est produisible. Le filtre est fait en amont, comme pour les mots.
     */
    val neverSeenSentences: List<SentenceRef> = emptyList(),
    /** Nouveaux caractères déjà introduits aujourd'hui. */
    val introducedToday: Int = 0,
    /** Nouveaux mots déjà introduits aujourd'hui. */
    val introducedWordsToday: Int = 0,
    /** Nouvelles phrases déjà introduites aujourd'hui. */
    val introducedSentencesToday: Int = 0,
    /**
     * Ce qui a déjà été joué aujourd'hui dans une séance du jour, dans l'ordre.
     *
     * Cette liste sert deux fois. Elle dit d'abord ce qu'il ne faut pas reproposer : rien de ce
     * qui a été travaillé ne doit revenir avant demain, quelle que soit la compétence par laquelle
     * on y reviendrait. C'est ce qui manquait pour qu'une séance en appelle aussitôt une autre :
     * un caractère déclaré au triage y porte trois états échus le même jour, dont un seul — la
     * reconnaissance — passe en vérification. La vérification faite, les deux autres cessaient
     * d'être masqués et redevenaient éligibles sur-le-champ, si bien que la séance suivante
     * rejouait exactement les caractères qu'on venait de terminer.
     *
     * Elle dit ensuite ce que la journée a **déjà coûté**, ce qui est tout aussi nécessaire : le
     * budget est un budget de journée, pas de lancement. Sans cette déduction, les cartes faites
     * disparaissaient bien de la séance suivante, mais le budget libéré était aussitôt rempli par
     * d'autres révisions dues — quitter après cinq cartes et revenir en reproposait autant qu'au
     * départ, et la séance du jour ne se terminait jamais.
     */
    val playedToday: List<PlayedCard> = emptyList(),
    /**
     * Ce que la révision libre a rejoué aujourd'hui, par couple (objet, compétence) et avec son
     * nombre de passages. Elle seule s'en sert : la séance du jour ignore la révision libre de
     * bout en bout, sans quoi s'entraîner le matin ferait disparaître le programme du soir.
     */
    val practicedToday: Map<Pair<String, Skill>, Int> = emptyMap()
) {
    /** Les objets déjà travaillés aujourd'hui, toutes compétences confondues. */
    val answeredToday: Set<String> = playedToday.mapTo(mutableSetOf()) { it.itemId }
}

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

    /**
     * Combien de vérifications une séance de ce budget peut réellement absorber.
     *
     * C'est ce que le triage a besoin de savoir pour étaler ses déclarations. En semer plus par
     * jour que la séance n'en joue creuse une dette qui ne se résorbe jamais : la file de
     * vérification s'allonge d'un jour sur l'autre, et l'utilisateur voit son retard grandir
     * alors qu'il fait chaque jour ce qui lui est demandé. En semer moins laisse au contraire la
     * part de vérification inemployée. Ce nombre est le seul qui n'ait ni l'un ni l'autre défaut,
     * et il ne se devine pas : il dépend du budget choisi et du prix d'une carte.
     */
    fun verificationsPerSession(budgetSeconds: Int): Int =
        ((budgetSeconds * verificationShare).toInt() / COST_RECOGNITION).coerceAtLeast(1)

    fun plan(input: PlannerInput): SessionPlan {
        val cards = mutableListOf<Card>()
        val statesByKey = input.states.associateBy { it.itemId to it.skill }

        // Les cartes déjà faites aujourd'hui, reconstruites telles que la séance les avait
        // posées. Elles ne seront pas rendues — elles sont faites — mais elles sont replacées
        // dans le plan avant d'en être retirées, et c'est ce qui donne à la journée **une seule
        // séance** au lieu d'une nouvelle à chaque reprise. Recomposer à partir du seul reste
        // suffisait à en changer l'ordre : les files de découverte et de vérification repartent
        // de leur premier tour, si bien qu'un caractère et un mot échangeaient leurs places, et
        // qu'une carte annoncée pour tout de suite se retrouvait dix cartes plus loin.
        val played = input.playedToday.map {
            Card(it.itemId, it.itemType, it.skill, it.phase, costOf(it))
        }
        val playedByPhase = played.groupBy { it.phase }

        // 1. Vérification — les déclarations du triage, échues, à confirmer.
        val verificationBudget = (input.budgetSeconds * verificationShare).toInt()
        val verified = playedByPhase[Phase.VERIFICATION].orEmpty()
        cards += verified
        var spent = verified.sumOf { it.estimatedSeconds }
        for (claimed in input.unverifiedClaims.sortedBy { it.dueAt }) {
            if (claimed.dueAt.isAfter(input.now)) continue
            if (claimed.ref.id in input.answeredToday) continue
            val card = Card(claimed.ref.id, ItemType.CHARACTER, Skill.RECOGNITION, Phase.VERIFICATION, COST_RECOGNITION)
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
            .filterNot { it.itemId in pendingVerification }
            .filterNot { it.itemId in input.answeredToday }
            .sortedBy { it.dueAt }

        // 3. Découverte — les nouveaux du jour, sauf si le retard est déjà trop lourd.
        //
        // Le retard se compte **par nature**. Avec un seuil unique sur `due.size`, les mots dus
        // suffiraient à franchir la barre et l'introduction de caractères neufs s'arrêterait sans
        // que rien ne l'explique — alors que le retard en caractères, lui, serait nul.
        val backlog = due.groupingBy { it.itemType }.eachCount()
        val charQuota = (input.newCharsPerDay - input.introducedToday).coerceAtLeast(0)
        val wordQuota = (input.newWordsPerDay - input.introducedWordsToday).coerceAtLeast(0)

        val newCharacters = if ((backlog[ItemType.CHARACTER] ?: 0) >= backlogSuspendingNewCards) emptyList()
        else input.neverSeen.filter { it.level <= input.targetLevel }.take(charQuota)
        val newWords = if ((backlog[ItemType.WORD] ?: 0) >= backlogSuspendingNewCards) emptyList()
        else input.neverSeenWords.filter { it.level <= input.targetLevel }.take(wordQuota)
        val sentenceQuota = (input.newSentencesPerDay - input.introducedSentencesToday).coerceAtLeast(0)
        val newSentences = if ((backlog[ItemType.SENTENCE] ?: 0) >= backlogSuspendingNewCards) emptyList()
        else input.neverSeenSentences.filter { it.level <= input.targetLevel }.take(sentenceQuota)

        // Chaque file de découverte reprend derrière ce que la journée y a déjà pris : les
        // nouveautés faites en ouvrent la tête, les autres la suivent. L'entrelacement rejoue
        // ainsi exactement la même alternance, et le budget de découverte se consomme une seule
        // fois pour la journée — d'où la part entière, et non ce qu'il en restait.
        val discovered = playedByPhase[Phase.DISCOVERY].orEmpty()
        cards += discoveryCards(
            listOf(
                discovered.filter { it.itemType == ItemType.CHARACTER } + newCharacters.map {
                    Card(it.id, ItemType.CHARACTER, Skill.WRITING, Phase.DISCOVERY, discoveryCost(it.strokeCount))
                },
                discovered.filter { it.itemType == ItemType.WORD } + newWords.map {
                    Card(it.id, ItemType.WORD, Skill.WORD_PRODUCTION, Phase.DISCOVERY, wordDiscoveryCost(it.charCount))
                },
                discovered.filter { it.itemType == ItemType.SENTENCE } +
                    newSentences.map { Card(it.id, ItemType.SENTENCE, Skill.CLOZE, Phase.DISCOVERY, COST_CLOZE) }
            ),
            (input.budgetSeconds * discoveryShare).toInt()
        )

        // Les révisions déjà faites et les rattrapages du jour rejoignent le plan avant que le
        // reste du budget ne soit distribué : ils l'ont dépensé, ils doivent le retenir.
        cards += playedByPhase[Phase.REVIEW].orEmpty()
        cards += playedByPhase[Phase.RECOVERY].orEmpty()

        // Le reste du budget va aux révisions, y compris ce que les phases précédentes n'ont pas
        // consommé : un budget non dépensé serait du temps d'étude perdu.
        var remaining = input.budgetSeconds - cards.sumOf { it.estimatedSeconds }
        for (state in due) {
            val cost = reviewCost(state.skill)
            if (cost > remaining) continue
            cards += Card(state.itemId, state.itemType, state.skill, Phase.REVIEW, cost)
            remaining -= cost
            if (remaining <= 0) break
        }

        // La journée est ordonnée en entier, puis débarrassée de ce qui est fait : ce qui reste
        // garde donc exactement les places que la séance lui avait données ce matin.
        val done = IdentityHashMap<Card, Boolean>().apply { played.forEach { put(it, true) } }
        return SessionPlan(orderForLearning(cards, statesByKey, played).filterNot { done.containsKey(it) })
    }

    /**
     * Ce que la journée a déjà coûté, en secondes.
     *
     * L'écran d'accueil en fait la part faite de la séance du jour : rapportée à ce total plus ce
     * qu'il reste à faire, elle donne un avancement qui ne recule pas quand une carte ratée
     * revient — la carte de rattrapage s'ajoute aux deux côtés de la fraction.
     */
    fun secondsSpentToday(played: List<PlayedCard>): Int = played.sumOf(::costOf)

    /**
     * Entrelace les deux files de découverte dans un budget commun.
     *
     * Les deux natures avancent de front, chacune au rythme de son quota : à chaque tour, c'est
     * celle qui est la plus en retard sur le sien qui est servie, les caractères d'abord à
     * égalité. Deux découpages plus simples ont été écartés :
     *
     * - **Servir les caractères puis les mots** sur un budget commun : cinq caractères neufs
     *   suffisent à vider la part de découverte d'une séance de quinze minutes, et aucun mot ne
     *   serait jamais introduit.
     * - **Réserver à chaque nature une part au prorata de son quota** : c'est l'inverse qui
     *   arrive dès que les quotas sont déséquilibrés — un quota d'un caractère contre quinze
     *   mots ne laisse aux caractères que 6 % du budget, soit moins que le coût d'une seule
     *   carte, et plus aucun caractère neuf n'est introduit alors que l'utilisateur en a
     *   explicitement demandé un par jour.
     *
     * L'entrelacement décide de ce qui *entre* dans la séance ; l'ordre de présentation, lui, est
     * refait par [orderForLearning], qui renvoie les phrases à trou en fin de parcours.
     *
     * Une carte trop chère pour ce qui reste ferme sa file sans fermer l'autre : le budget
     * restant profite alors à la nature dont les cartes tiennent encore.
     */
    private fun discoveryCards(streams: List<List<Card>>, budgetSeconds: Int): List<Card> {
        val cards = mutableListOf<Card>()
        var remaining = budgetSeconds
        val taken = IntArray(streams.size)
        val open = BooleanArray(streams.size) { streams[it].isNotEmpty() }

        while (open.any { it }) {
            // La file la moins avancée sur son quota passe la première. On compare les fractions
            // `taken[i] / streams[i].size` sans division ; à égalité, l'ordre des files tranche,
            // et il place les caractères devant les mots, puis les phrases.
            var chosen = -1
            for (index in streams.indices) {
                if (!open[index]) continue
                if (chosen < 0 ||
                    taken[index] * streams[chosen].size < taken[chosen] * streams[index].size
                ) chosen = index
            }
            val card = streams[chosen][taken[chosen]]
            if (card.estimatedSeconds > remaining) {
                open[chosen] = false
                continue
            }
            cards += card
            remaining -= card.estimatedSeconds
            taken[chosen]++
            if (taken[chosen] == streams[chosen].size) open[chosen] = false
        }
        return cards
    }

    /**
     * Compose une séance de révision libre : uniquement ce qui a déjà été rencontré, les plus
     * fragiles d'abord.
     *
     * Elle existe pour qu'une journée ne se termine pas sur une porte fermée. La séance du jour
     * est bornée par ce que l'oubli réclame, et c'est très bien ainsi ; mais quelqu'un qui veut
     * travailler une heure de plus ne doit pas avoir à attendre demain. D'où quatre règles :
     *
     * - **Rien de neuf.** Aucune carte de découverte, aucune vérification de triage. On ne
     *   rejoue que ce qui a déjà un état, donc ce qui a déjà été vu au moins une fois.
     * - **Toutes les compétences.** Une carte par état, et non une par objet : la prononciation
     *   et les phrases à trou sont des exercices à part entière, et les réserver à la séance du
     *   jour privait la révision libre des deux seules compétences qui ne se tracent pas. Un
     *   caractère dont on sait le tracé mais pas le ton n'avait aucun moyen d'être travaillé là
     *   où il flanche, puisque son unique carte redemandait le tracé.
     * - **Les difficultés d'abord.** L'ordre suit un score de fragilité — rechutes, difficulté
     *   FSRS, probabilité de rappel actuelle — plutôt que l'échéance, qui ne veut plus rien dire
     *   hors du calendrier de révision.
     * - **Le budget du jour ne la concerne pas.** Elle dispose du budget entier quoi qu'on ait
     *   déjà fait, là où la séance du jour déduit ce qu'elle a coûté : elle est justement ce qu'on
     *   vient chercher une fois la séance du jour épuisée.
     * - **Elle reprend où on l'a laissée.** Ce qui a déjà été rejoué aujourd'hui passe son tour :
     *   quitter la révision après dix cartes et y revenir donne les dix suivantes, pas les dix
     *   mêmes. Rien d'autre ne pouvait le dire — la révision libre n'écrit aucun état FSRS, donc
     *   ni l'échéance ni la fragilité ne bougent, et la séance recomposée était à l'identique.
     *
     * Ce tri par tours est ce qui concilie la reprise et la répétition. Rien de ce qu'on vient de
     * faire ne repasse tant qu'il reste du jamais-rejoué ; mais dès que tout a été vu une fois, un
     * nouveau tour s'ouvre de lui-même, et la révision libre reste la porte qui ne se ferme pas —
     * celle qui permet de travailler une heure de plus sans attendre demain. Le compte repart à
     * chaque journée, comme tout le reste de l'application.
     *
     * Les phrases à trou finissent la séance comme dans la séance du jour, et pour la même
     * raison : elles se répondent au clavier chinois, qu'Android ne sait pas basculer par
     * programme. Le choix des cartes, lui, reste fait sur la seule fragilité — le regroupement
     * n'est qu'un ordre de présentation.
     */
    fun freeReview(input: PlannerInput): SessionPlan {
        val cards = mutableListOf<Card>()
        var remaining = input.budgetSeconds
        // Le nombre de passages du jour passe avant la fragilité : ce qui n'a pas encore été rejoué
        // aujourd'hui vient d'abord, le plus fragile en tête. C'est un tri et non un filtre — les
        // tours suivants complètent la séance dès que le premier est épuisé, de sorte qu'un objet
        // que le catalogue ne sait pas afficher, et qui n'est donc jamais enregistré, ne fige pas
        // la révision libre sur un tour qui ne s'achèverait jamais.
        val order = compareBy<LearningState> { input.practicedToday[it.itemId to it.skill] ?: 0 }
            .thenByDescending { fragility(it, input.now) }
        for (state in input.states.sortedWith(order)) {
            val cost = reviewCost(state.skill)
            if (remaining < cost) continue
            cards += Card(state.itemId, state.itemType, state.skill, Phase.PRACTICE, cost)
            remaining -= cost
        }
        val (cloze, rest) = cards.partition { it.skill == Skill.CLOZE }
        return SessionPlan(rest + cloze)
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
        states: Map<Pair<String, Skill>, LearningState>,
        played: List<Card> = emptyList()
    ): List<Card> {
        // Les cartes déjà jouées gardent le rang où la journée les a vues passer, devant celles
        // qui restent : elles ont été faites dans cet ordre, et les trier de nouveau sur leur
        // stabilité — qui vient justement de changer parce qu'on les a révisées — décalerait
        // tout ce qui les suit.
        val rank = IdentityHashMap<Card, Int>().apply { played.forEachIndexed { index, card -> put(card, index) } }
        // Les phrases à trou sortent du tri général : elles se répondent au clavier chinois quand
        // tout le reste se trace au doigt, et Android ne permet pas de changer d'IME par
        // programme. Les grouper en fin de séance impose un seul changement de clavier, à un
        // moment prévisible, au lieu d'un toutes les trois cartes.
        val (cloze, handwritten) = cards.partition { it.skill == Skill.CLOZE }
        val discovery = handwritten.filter { it.phase == Phase.DISCOVERY }
        val verification = handwritten.filter { it.phase == Phase.VERIFICATION }
        // Les cartes les plus fragiles d'abord : c'est là que la révision rapporte le plus.
        val review = handwritten.filter { it.phase == Phase.REVIEW }
            .sortedWith(
                compareBy<Card> { rank[it] ?: Int.MAX_VALUE }
                    .thenBy { states[it.itemId to it.skill]?.stabilityDays ?: 0.0 }
            )
        // Le rattrapage reste en toute fin : une carte ratée revient après le bloc au clavier,
        // quitte à redemander un changement d'IME, plutôt que d'être perdue pour la journée.
        val recovery = handwritten.filter { it.phase == Phase.RECOVERY }
        return discovery + interleave(verification, review) + cloze + recovery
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

    /**
     * Ce qu'une carte déjà jouée aujourd'hui a retiré au budget du jour.
     *
     * Le prix est reconstruit et non relu : le journal de révision garde la compétence, la nature
     * et la phase d'une réponse, pas le coût que le planificateur lui avait donné. C'est donc ici
     * — et seulement ici — que les deux doivent rester d'accord, sans quoi la séance du jour se
     * rallongerait ou se raccourcirait à chaque interruption.
     */
    private fun costOf(played: PlayedCard): Int = when {
        played.phase != Phase.DISCOVERY -> reviewCost(played.skill)
        played.itemType == ItemType.CHARACTER -> discoveryCost(played.size)
        played.itemType == ItemType.WORD -> wordDiscoveryCost(played.size)
        else -> COST_CLOZE
    }

    /** Découvrir un caractère coûte d'autant plus cher qu'il a de traits à apprendre. */
    private fun discoveryCost(strokeCount: Int) =
        (COST_DISCOVERY_BASE + strokeCount * COST_PER_STROKE).coerceAtMost(COST_DISCOVERY_MAX)

    /**
     * Découvrir un mot coûte moins cher que ses caractères pris un à un : ils sont déjà tous
     * validés en écriture, sans quoi le mot ne serait pas proposé. Ce qui reste à apprendre,
     * c'est l'association du sens à la suite.
     *
     * La carte se joue néanmoins en deux temps, comme celle d'un caractère : on découvre le mot
     * en repassant sur chacune de ses cases, puis on l'écrit de mémoire. Le premier temps est
     * bien plus court que pour un caractère neuf — le tracé est déjà su, on ne fait que le
     * reconnaître dans un mot — mais il n'est pas gratuit, et l'ignorer faisait déborder la
     * séance de la durée de tous les mots du jour.
     */
    private fun wordDiscoveryCost(charCount: Int) =
        COST_WORD_DISCOVERY_BASE + charCount * (COST_WORD_TRACE + COST_WORD_PRODUCTION)

    private fun reviewCost(skill: Skill) = when (skill) {
        Skill.RECOGNITION -> COST_RECOGNITION
        Skill.TONE -> COST_TONE
        Skill.WRITING -> COST_WRITING
        Skill.WORD_PRODUCTION -> COST_WORD_PRODUCTION
        Skill.CLOZE -> COST_CLOZE
    }

    private companion object {
        /**
         * Reconnaître un sens parmi quatre : lire le caractère, parcourir les propositions,
         * en désigner une.
         *
         * Le prix a longtemps été de six secondes, hérité d'une carte qui n'a jamais existé :
         * faute d'écran propre, la reconnaissance était posée comme l'écriture, et coûtait donc
         * le prix de celle-ci. Une séance de quinze minutes prévoyait trente vérifications à
         * trois minutes et en demandait quinze, ce qui suffisait à la faire déborder du double.
         */
        const val COST_RECOGNITION = 12

        /** Retrouver le ton : à peine plus long. */
        const val COST_TONE = 8

        /** Tracer de mémoire : l'exercice le plus coûteux. */
        const val COST_WRITING = 25

        /**
         * Tracer une case d'un mot connu. Moins cher qu'un caractère isolé : le mot en donne le
         * contexte, et l'utilisateur enchaine les cases sans changer d'écran.
         */
        const val COST_WORD_PRODUCTION = 18

        /**
         * Lire la phrase, comprendre le trou, taper la réponse. Plus court qu'un tracé — le
         * clavier va plus vite que la main — mais la lecture prend son temps.
         */
        const val COST_CLOZE = 20

        /** Une rechute vaut, dans le tri de la révision libre, plus qu'un rappel incertain. */
        const val LAPSE_WEIGHT = 2.0

        const val COST_DISCOVERY_BASE = 20
        const val COST_PER_STROKE = 3
        const val COST_DISCOVERY_MAX = 75

        /** Le temps de lire la glose française et de se représenter le mot, avant de tracer. */
        const val COST_WORD_DISCOVERY_BASE = 10

        /**
         * Repasser sur une case pendant la découverte d'un mot. Moins cher que la découverte
         * d'un caractère : le tracé est déjà acquis, on ne fait que le retrouver dans le mot.
         */
        const val COST_WORD_TRACE = 12
    }
}
