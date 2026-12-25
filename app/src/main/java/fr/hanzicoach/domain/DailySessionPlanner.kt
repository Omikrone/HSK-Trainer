package fr.hanzicoach.domain

import java.time.Instant
import java.util.IdentityHashMap

/**
 * Un caractère candidat, réduit à ce dont le planificateur a besoin.
 *
 * `level` est le niveau de **lecture**, celui qui fait entrer le caractère dans le programme ;
 * `writeLevel` celui à partir duquel le standard en exige le tracé, ou `null` s'il ne l'exige
 * jamais. C'est [HskDemand] qui tranche entre les deux ce que la carte de découverte demandera.
 */
data class CharacterRef(
    val id: String,
    val level: Int,
    val writeLevel: Int?,
    val introOrder: Int,
    val strokeCount: Int
)

/**
 * Un mot candidat. `charCount` est le nombre de cases à tracer, donc ce qui fait le coût de la
 * carte : le tracé d'un mot de trois caractères prend trois fois celui d'un mot d'un caractère.
 */
data class WordRef(
    val id: String,
    val level: Int,
    val charCount: Int,
    /** Le mot se trace, parce que tous ses caractères sont demandés à l'écrit (voir [HskDemand]). */
    val written: Boolean = true
)

/** Une phrase à trou candidate. */
data class SentenceRef(val id: String, val level: Int)

/** Une carte à présenter pendant la séance. */
data class Card(
    val itemId: String,
    val itemType: ItemType,
    val skill: Skill,
    val phase: Phase,
    val estimatedSeconds: Int,
    /**
     * Le rang du rattrapage : 1 pour la première reprise d'une carte ratée, 2 pour la seconde, et 0
     * pour toute carte qui n'en est pas une. C'est ce qui borne les reprises à
     * [DailySessionPlanner.MAX_RECOVERIES] par jour : passé ce nombre, la carte attend demain.
     */
    val retry: Int = 0,
    /**
     * Cette reprise rejoue un « Retrouver » raté : elle garde ce format (toucher le bon caractère),
     * à deux choix. Faux pour toute autre carte.
     */
    val recall: Boolean = false,
    /**
     * La réponse se touche parmi quatre au lieu de se taper : le ton d'un objet encore fragile,
     * le mot d'une phrase qu'on découvre ou qu'on ne maîtrise pas encore (voir
     * [DailySessionPlanner.asksChoice]). Faux pour toute autre carte, et pour les reprises et
     * les « Retrouver », qui ont chacun leur forme.
     */
    val choices: Boolean = false,
    /**
     * Le sens d'un objet solide se révise en paires : relier l'objet et trois voisins à leurs
     * sens (voir [DailySessionPlanner.asksPairs]). Seul l'objet dû est noté ; ses voisins sont
     * choisis au chargement de la carte. Faux pour toute autre carte, et pour les reprises.
     */
    val pairs: Boolean = false
) {
    /** La carte demande de retrouver l'objet d'après son sens, au premier passage ou en reprise. */
    val asksRecall: Boolean get() = phase == Phase.RECALL || recall
}

data class SessionPlan(val cards: List<Card>) {
    val estimatedSeconds: Int get() = cards.sumOf { it.estimatedSeconds }
    fun countIn(phase: Phase) = cards.count { it.phase == phase }

    /**
     * Les nouveautés que la journée aborde encore. Une nouveauté se découvre puis se retrouve, et ne
     * compte qu'une fois ; celle dont il ne reste que le « Retrouver » compte encore, sans quoi une
     * journée où il ne restait qu'eux se dirait terminée, sans bouton pour les faire.
     */
    val newItemCount: Int
        get() = cards.filter { it.phase == Phase.DISCOVERY || it.phase == Phase.RECALL }
            .distinctBy { it.itemId to it.skill }
            .size
}

/**
 * Une carte déjà jouée aujourd'hui, réduite à ce qui permet d'en retrouver le prix.
 *
 * Le journal de révision ne garde pas le coût estimé d'une carte, seulement de quoi le
 * recalculer : c'est ce que cette vue porte. `size` est la mesure dont dépend le prix d'une carte
 * qui enseigne — découverte ou ré-enseignement : le nombre de traits pour un caractère, le nombre
 * de cases pour un mot ; les autres cartes se tarifent sur la seule compétence et l'ignorent.
 */
data class PlayedCard(
    val itemId: String,
    val itemType: ItemType,
    val skill: Skill,
    val phase: Phase,
    val size: Int = 0,
    /**
     * La réponse était fausse. C'est ce qui fait revenir la carte quelques cartes plus loin, et
     * c'est la seule chose que le plan ne savait pas relire : le rattrapage n'existait qu'en mémoire.
     */
    val failed: Boolean = false
)

/** Ce que le planificateur doit connaître de l'état actuel. */
data class PlannerInput(
    val now: Instant,
    /**
     * Fin de la journée en cours, dans le fuseau de l'appareil.
     *
     * C'est elle, et non l'heure qu'il est, qui décide ce que la séance du jour contient. La
     * différence n'est pas une subtilité : le moteur FSRS reporte une carte de `n` jours **à
     * l'heure près**, si bien qu'une carte révisée hier à 21 h redevient due aujourd'hui à 21 h.
     * Composée sur l'instant, la séance du matin ne la voyait pas et celle du soir la découvrait
     * en cours de route — elle venait alors se glisser au milieu de ce qu'il restait à faire,
     * puisque les révisions sont rangées par stabilité et non par ordre d'arrivée. Ce qui devait
     * être une file stable se réordonnait donc à chaque reprise, et la carte qu'on s'attendait à
     * retrouver était repoussée dix cartes plus loin.
     *
     * Prendre la journée entière pour horizon supprime la cause : ce qui est dû aujourd'hui l'est
     * dès la première ouverture, quelle que soit l'heure. C'est aussi la seule lecture qui
     * s'accorde au reste de l'application, où tout se compte par journée — le budget, les quotas
     * de nouveautés, ce qui a déjà été joué. Rien ne peut boucler : une carte jouée repart à un
     * jour au moins, donc au-delà de cette borne.
     */
    val dayEnd: Instant,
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
    /**
     * Niveau jusqu'auquel la demande d'écriture du standard se lit, déjà replié par
     * [HskDemand.horizon]. C'est lui qui décide si un caractère neuf s'apprend en le traçant ou
     * en le reconnaissant.
     */
    val goalLevel: Int = LevelProgression.LAST_LEVEL,
    /** États FSRS existants, toutes natures et compétences confondues. */
    val states: List<LearningState>,
    /** Caractères déclarés connus au triage et pas encore vérifiés. */
    val unverifiedClaims: List<ClaimedCharacter>,
    /**
     * Couples (objet, compétence) dont la **dernière** réponse était fausse.
     *
     * Seul le ré-enseignement s'en sert, et il ne peut pas s'en passer : un état FSRS dit à quelle
     * échéance un objet revient, jamais si le dernier essai est tombé juste. Voir
     * [LearningState.needsReteaching], qui porte le pourquoi.
     */
    val lastMissed: Set<Pair<String, Skill>> = emptySet(),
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
    val practicedToday: Map<Pair<String, Skill>, Int> = emptyMap(),
    /**
     * Taille des objets susceptibles d'être ré-enseignés : nombre de traits pour un caractère,
     * nombre de cases pour un mot.
     *
     * Un état FSRS ne porte pas cette mesure — elle vit dans le catalogue —, et le prix d'une
     * carte qui enseigne en dépend entièrement. Ce relevé est donc fait en amont, sur les seuls
     * objets qui résistent (voir [LearningState.resists]), et sur eux seuls : les chiffrer tous
     * demanderait de relire le catalogue entier à chaque ouverture de la séance.
     *
     * Un objet absent de cette table reste une révision ordinaire. C'est délibéré : le tarifer au
     * hasard ferait déborder la séance, et un ré-enseignement de plus ne vaut pas une journée
     * fausse.
     */
    val teachingSizes: Map<String, Int> = emptyMap()
) {
    /** Les objets déjà travaillés aujourd'hui, toutes compétences confondues. */
    val answeredToday: Set<String> = playedToday.mapTo(mutableSetOf()) { it.itemId }
}

data class ClaimedCharacter(val ref: CharacterRef, val claim: Claim, val dueAt: Instant)

/**
 * La séance du jour, telle que les écrans la lisent.
 *
 * @property plan la journée **entière** qu'il reste à faire, dans l'ordre où elle sera servie.
 * @property spentSeconds ce que la journée a déjà coûté, en secondes estimées. Avec
 *   `plan.estimatedSeconds`, il donne l'avancement du jour.
 * @property block le morceau de [plan] que le prochain lancement ouvrira. Il vaut la journée
 *   entière quand elle ne se coupe pas.
 */
data class ComposedDay(
    val input: PlannerInput,
    val plan: SessionPlan,
    val spentSeconds: Int,
    val block: SessionBlock
)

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
    private val verificationShare: Float = VERIFICATION_SHARE,
    private val discoveryShare: Float = DISCOVERY_SHARE,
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
        ((budgetSeconds * verificationShare).toInt() / CardCost.RECOGNITION).coerceAtLeast(1)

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
        val played = input.playedToday.zip(pricesOf(input.playedToday)) { it, price ->
            Card(it.itemId, it.itemType, it.skill, it.phase, price)
        }
        val playedByPhase = played.groupBy { it.phase }

        // 1. Vérification — les déclarations du triage, échues, à confirmer.
        val verificationBudget = (input.budgetSeconds * verificationShare).toInt()
        val verified = playedByPhase[Phase.VERIFICATION].orEmpty()
        cards += verified
        var spent = verified.sumOf { it.estimatedSeconds }
        for (claimed in input.unverifiedClaims.sortedBy { it.dueAt }) {
            if (claimed.dueAt.isAfter(input.dayEnd)) continue
            if (claimed.ref.id in input.answeredToday) continue
            val card = Card(claimed.ref.id, ItemType.CHARACTER, Skill.RECOGNITION, Phase.VERIFICATION, CardCost.RECOGNITION)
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
            .filter { !it.dueAt.isAfter(input.dayEnd) }
            .filter { it.level <= input.targetLevel }
            .filterNot { it.itemId in pendingVerification }
            .filterNot { it.itemId in input.answeredToday }
            // À échéance égale, ce que l'objet exige passe avant sa prononciation. C'est le cas
            // ordinaire : le triage sème les deux à la même date, et la prononciation s'ouvre à
            // l'échéance de la compétence qui l'a débloquée. Une seule des deux entre dans la
            // journée (voir plus bas), et ce départage ne doit rien devoir à l'ordre de la table.
            .sortedWith(compareBy<LearningState> { it.dueAt }.thenBy { it.skill == Skill.TONE })

        // 3. Découverte — les nouveaux du jour, sauf si le retard est déjà trop lourd.
        //
        // Le retard se compte **par nature**. Avec un seuil unique sur `due.size`, les mots dus
        // suffiraient à franchir la barre et l'introduction de caractères neufs s'arrêterait sans
        // que rien ne l'explique — alors que le retard en caractères, lui, serait nul.
        //
        // Il se compte aussi sur la journée **entière**, et non sur ce qu'il en reste. Mesuré sur
        // `due`, il fondait à mesure qu'on révise : la séance du matin, au-dessus du seuil, n'avait
        // aucune nouveauté, et une reprise passée sous la barre en faisait surgir en tête — devant
        // la carte qu'on avait quittée, et tout le reste décalé d'autant. Ce qui était dû ce matin
        // se reconstitue sans rien stocker : les compétences échues qu'on n'a pas encore jouées,
        // plus les objets déjà révisés aujourd'hui. Les déclarations vérifiées dans la journée en
        // restent exclues, comme elles l'étaient ce matin tant qu'elles attendaient.
        //
        // Il compte des objets et non des états : un objet ne fait plus qu'une carte par jour
        // (voir plus bas), et trois compétences échues du même caractère ne font pas trois cartes
        // de retard.
        val verifiedToday = input.playedToday
            .filter { it.phase == Phase.VERIFICATION }.mapTo(mutableSetOf()) { it.itemId }
        val playedSkills = input.playedToday.mapTo(mutableSetOf()) { it.itemId to it.skill }
        val owedThisMorning = input.states.asSequence()
            .filter { !it.dueAt.isAfter(input.dayEnd) && it.level <= input.targetLevel }
            .filterNot { it.itemId in pendingVerification || it.itemId in verifiedToday }
            .filterNot { (it.itemId to it.skill) in playedSkills }
            .map { it.itemType to it.itemId } +
            input.playedToday.asSequence()
                .filter { it.phase == Phase.REVIEW || it.phase == Phase.RELEARNING }
                .map { it.itemType to it.itemId }
        val backlog = owedThisMorning.distinct().groupingBy { it.first }.eachCount()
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
        val sentenceBudget = (input.budgetSeconds * SENTENCE_SHARE).toInt()
        cards += discoveryCards(
            listOf(
                // La compétence d'une découverte n'est plus donnée d'avance : elle est celle que
                // le standard exige de cet objet-là (voir [HskDemand]). Un caractère que le HSK ne
                // fait que lire s'apprend en le reconnaissant, et un mot dont les caractères ne
                // sont pas tous demandés à l'écrit ne peut pas se tracer case par case.
                discovered.filter { it.itemType == ItemType.CHARACTER } + newCharacters.map {
                    val skill = HskDemand.of(it.writeLevel, input.goalLevel)
                    Card(
                        it.id, ItemType.CHARACTER, skill, Phase.DISCOVERY,
                        CardCost.teaching(ItemType.CHARACTER, skill, it.strokeCount)
                    )
                },
                discovered.filter { it.itemType == ItemType.WORD } + newWords.map {
                    val skill = if (it.written) Skill.WORD_PRODUCTION else Skill.RECOGNITION
                    Card(
                        it.id, ItemType.WORD, skill, Phase.DISCOVERY,
                        CardCost.teaching(ItemType.WORD, skill, it.charCount)
                    )
                },
                // Les phrases ne prennent de la découverte que leur part de séance : avec un quota
                // de dix phrases contre un caractère, l'entrelacement leur abandonnait tout le
                // reste de la part de découverte.
                withinShare(
                    discovered.filter { it.itemType == ItemType.SENTENCE } +
                        newSentences.map {
                            // Une phrase nouvelle se complète en touchant le mot parmi quatre :
                            // personne ne le tape avant de l'avoir jamais vu à cette place.
                            Card(it.id, ItemType.SENTENCE, Skill.CLOZE, Phase.DISCOVERY, CardCost.CLOZE, choices = true)
                        },
                    sentenceBudget
                )
            ),
            (input.budgetSeconds * discoveryShare).toInt()
        )

        // Les révisions déjà faites, les rattrapages et les ré-enseignements du jour rejoignent le
        // plan avant que le reste du budget ne soit distribué : ils l'ont dépensé, ils doivent le
        // retenir.
        cards += playedByPhase[Phase.REVIEW].orEmpty()
        val retaughtToday = playedByPhase[Phase.RELEARNING].orEmpty()
        cards += retaughtToday

        // Les rattrapages joués, eux, n'entrent qu'après : avant le rattrapage, la journée n'en
        // comptait aucun dans son budget, et le sien joué retirait au suivant une révision
        // prévue. Une carte ratée revient en plus de ce qui était prévu (voir l'étape 6).
        //
        // Les « Retrouver », eux, font partie du travail prévu : chaque nouveauté de la journée,
        // jouée ou non, retient ici le prix du sien. Le compte ne bouge pas d'une reprise à
        // l'autre, si bien que la part des révisions reste celle du matin.
        val recallReserve = cards.count { it.phase == Phase.DISCOVERY && it.itemType != ItemType.SENTENCE } *
            CardCost.RECOGNITION
        var remaining = input.budgetSeconds - cards.sumOf { it.estimatedSeconds } - recallReserve
        cards += playedByPhase[Phase.RECOVERY].orEmpty()

        // Un objet n'entre dans la journée que par une seule compétence.
        //
        // Un caractère en a souvent plusieurs d'échues le même jour, et les laisser toutes entrer
        // montrait deux ou trois fois le même caractère dans la même séance — 课 en reconnaissance,
        // puis en prononciation. C'était aussi ce qui faisait perdre une carte à la reprise : la
        // première jouée, l'objet est « travaillé aujourd'hui », si bien que la séance recomposée
        // retirait les autres et redonnait leur budget à une révision rangée ailleurs. La carte
        // qu'on attendait disparaissait, et tout ce qui la suivait se décalait.
        //
        // Les compétences écartées ne sont pas perdues : toujours échues, elles reviennent demain,
        // une par jour, ce qui est la règle du jour appliquée à la séance elle-même.
        val scheduled = cards.mapTo(mutableSetOf()) { it.itemId }

        // 4. Ré-enseignement — ce qui rechute encore reprend depuis le début.
        //
        // Un caractère oublié pour la quatrième fois n'apprend plus rien d'un test de plus : la
        // carte constate l'oubli, la note tombe, l'échéance se rapproche, et la fois suivante est
        // identique. Ce qui manquait, c'est le temps d'enseignement — le modèle montré et repassé
        // avant d'être demandé de mémoire — que seule la découverte offrait, et qu'un objet déjà
        // rencontré ne pouvait plus recevoir.
        //
        // Le plafond est ce qui rend la chose tenable : ces cartes coûtent le prix d'une
        // découverte, et quarante objets en rechute rempliraient la séance entière de
        // ré-enseignement sans qu'on révise plus rien. Les plus fragiles passent d'abord.
        //
        // Ce qui vient d'être repris avec succès n'y revient pas : la reprise a eu lieu, et
        // l'objet retourne aux révisions ordinaires même si sa stabilité met encore des jours à
        // repasser la barre (voir [LearningState.needsReteaching]).
        val retaught = mutableListOf<Card>()
        val room = (RELEARNING_PER_SESSION - retaughtToday.size).coerceAtLeast(0)
        if (room > 0) {
            for (state in due.filter {
                it.needsReteaching((it.itemId to it.skill) in input.lastMissed) && it.skill.teachable
            }.sortedByDescending { it.fragility(input.dayEnd) }) {
                if (retaught.size == room) break
                if (state.itemId in scheduled) continue
                val size = input.teachingSizes[state.itemId] ?: continue
                val cost = CardCost.teaching(state.itemType, state.skill, size)
                if (cost > remaining) continue
                retaught += Card(state.itemId, state.itemType, state.skill, Phase.RELEARNING, cost)
                scheduled += state.itemId
                remaining -= cost
            }
        }
        cards += retaught

        // 5. Le reste du budget va aux révisions, y compris ce que les phases précédentes n'ont
        // pas consommé : un budget non dépensé serait du temps d'étude perdu.
        //
        // Les phrases n'y prennent que ce que leur part laisse, découverte comprise : elles sont
        // la carte la plus longue à répondre après le tracé, et un retard de phrases emplissait
        // sinon la séance jusqu'à son dernier quart. Celles qui n'entrent pas restent dues, et
        // c'est ce retard-là qui fait ralentir leur rythme (voir [SENTENCE_SHARE]).
        var sentenceSpent = cards.filter { it.itemType == ItemType.SENTENCE }.sumOf { it.estimatedSeconds }
        for (state in due) {
            if (state.itemId in scheduled) continue
            val cost = CardCost.review(state.skill)
            if (cost > remaining) continue
            if (state.itemType == ItemType.SENTENCE) {
                if (sentenceSpent + cost > sentenceBudget) continue
                sentenceSpent += cost
            }
            cards += Card(
                state.itemId, state.itemType, state.skill, Phase.REVIEW, cost,
                choices = asksChoice(state), pairs = asksPairs(state)
            )
            scheduled += state.itemId
            remaining -= cost
            if (remaining <= 0) break
        }

        // La journée est ordonnée en entier, ce qui est fait compris, et seul le reste est rendu :
        // il garde donc exactement les places que la séance lui avait données ce matin. Chaque
        // nouveauté y reçoit ensuite son « Retrouver », quelques cartes après sa découverte.
        val ordered = withRecalls(
            orderForLearning(cards, statesByKey, played),
            owedRecalls(input.playedToday)
        )

        // 6. Rattrapage — ce que la journée a manqué et n'a pas encore repris.
        //
        // Il vient après le partage du budget, et non dedans : une carte ratée revient en plus de
        // ce qui était prévu, jamais à la place de quelque chose. Il se glisse dans le reste de la
        // journée à la place que la séance lui avait donnée (voir [requeueFailed]), dans l'ordre
        // des échecs : chacun tombe après ceux qui le précèdent, si bien qu'aucun n'en décale un
        // autre — c'est ce qui garde la file recomposée identique à celle qu'on avait quittée. Le
        // plancher ne sert que si la journée a changé entre-temps (budget, nombre de blocs) : la
        // place tombée avant le début du reste ne doit pas faire passer un échec devant un autre.
        var floor = 0
        for ((card, place) in owedRecovery(input.playedToday)) {
            val at = place.coerceIn(floor, ordered.size)
            ordered.add(at, card)
            floor = at + 1
        }
        return SessionPlan(ordered)
    }

    /**
     * Ce que la journée a déjà coûté, en secondes.
     *
     * L'écran d'accueil en fait la part faite de la séance du jour : rapportée à ce total plus ce
     * qu'il reste à faire, elle donne un avancement qui ne recule pas quand une carte ratée
     * revient — la carte de rattrapage s'ajoute aux deux côtés de la fraction.
     */
    fun secondsSpentToday(played: List<PlayedCard>): Int = pricesOf(played).sum()

    /**
     * La journée composée d'un seul geste : le plan entier, ce qu'il a déjà coûté, et le bloc à
     * servir maintenant.
     *
     * Ces trois grandeurs se calculaient séparément dans `TodayViewModel` et dans
     * `SessionViewModel`, à partir des quatre mêmes lignes recopiées. Rien ne les tenait
     * d'accord, et leur désaccord aurait été de la pire espèce : l'accueil annonce un bloc que
     * la séance ne sert pas, sans qu'aucun des deux écrans n'ait l'air en tort.
     *
     * Les deux appelants n'en lisent pas la même chose, et c'est pourquoi les deux plans sont
     * rendus. L'accueil décrit la **journée** — ses comptes par phase, sa durée, son avancement —
     * et ne prend du bloc que ce que le bouton promet ; la séance, elle, ne sert que
     * [ComposedDay.block].
     *
     * @param blocks le découpage réellement applicable, déjà borné par `UserSettings.sessionBlocks`.
     */
    fun composeDay(input: PlannerInput, blocks: Int): ComposedDay {
        val plan = plan(input)
        val spent = secondsSpentToday(input.playedToday)
        // Le découpage se trace sur le travail prévu, sans les rattrapages (voir
        // [SessionSplit.blockOf]) ; l'avancement, lui, compte tout ce qui a été fait.
        val plannedCards = input.playedToday.filterNot { it.phase == Phase.RECOVERY }
        val planned = plannedCards.sumOf(::costOf)
        val split = SessionSplit(blocks, input.budgetSeconds)
        // La carte prévue jouée en dernier a-t-elle fermé un bloc ? Si oui, ce qui est dû en
        // rattrapage appartient à ce bloc-là, pas au suivant.
        val closed = plannedCards.lastOrNull()?.let { split.closedBy(planned - costOf(it), costOf(it)) }
        return ComposedDay(
            input = input,
            plan = plan,
            spentSeconds = spent,
            block = split.blockOf(plan, planned, closed)
        )
    }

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

    /** Le plus long début de [cards] dont le prix tient dans [budgetSeconds]. */
    private fun withinShare(cards: List<Card>, budgetSeconds: Int): List<Card> {
        var spent = 0
        return cards.takeWhile { spent += it.estimatedSeconds; spent <= budgetSeconds }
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
     * raison : maîtrisées, elles se répondent au clavier chinois, qu'Android ne sait pas basculer par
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
            .thenByDescending { it.fragility(input.dayEnd) }
        for (state in input.states.sortedWith(order)) {
            val cost = CardCost.review(state.skill)
            if (remaining < cost) continue
            cards += Card(
                state.itemId, state.itemType, state.skill, Phase.PRACTICE, cost,
                choices = asksChoice(state), pairs = asksPairs(state)
            )
            remaining -= cost
        }
        val (cloze, rest) = cards.partition { it.skill == Skill.CLOZE }
        return SessionPlan(rest + cloze)
    }

    /**
     * Reconstruit la file d'attente après une réponse ratée : la carte revient [RECOVERY_GAP]
     * places plus loin — trois cartes entre les deux, ou en dernier s'il en reste moins — plutôt
     * que d'être perdue pour la journée. C'est le principe des « learning steps ».
     *
     * `at` est la place de la carte ratée dans [plan]. Une carte déjà reprise
     * [MAX_RECOVERIES] fois ne revient plus : le plan est rendu tel quel, et elle attend demain.
     *
     * Un « Retrouver » raté revient sous la même forme : la carte garde [Card.recall], si bien
     * que la nouveauté se cherche encore parmi ses voisines au lieu de passer à un exercice
     * qu'elle n'a pas encore abordé.
     *
     * Une carte à quatre choix ([Card.choices]) revient, elle, sous la forme de toute reprise :
     * deux choix seulement. Des paires ratées ([Card.pairs]) aussi : c'est le sens de l'objet dû
     * qui revient, désigné parmi deux. C'est aussi la carte que [owedRecovery] redonne quand la
     * séance se recompose, et une reprise doit rester la même carte d'une recomposition à l'autre.
     */
    fun requeueFailed(plan: SessionPlan, failed: Card, at: Int): SessionPlan {
        if (failed.retry >= MAX_RECOVERIES) return plan
        val place = (at + RECOVERY_GAP).coerceIn(0, plan.cards.size)
        val cards = plan.cards.toMutableList()
        cards.add(
            place,
            failed.copy(
                phase = Phase.RECOVERY, retry = failed.retry + 1, recall = failed.asksRecall,
                choices = false, pairs = false
            )
        )
        return SessionPlan(cards)
    }

    /**
     * Les rattrapages que la journée doit encore, chacun avec sa place : un par couple (objet,
     * compétence) dont la dernière réponse du jour était fausse, tant qu'il n'a pas déjà été repris
     * [MAX_RECOVERIES] fois.
     *
     * [requeueFailed] replace la carte ratée quelques cartes plus loin, mais **en mémoire
     * seulement**. Quitter la séance avant de l'avoir reprise l'effaçait donc purement et
     * simplement : l'objet manqué était déjà répondu pour la journée — il est dans `playedToday`,
     * donc masqué de la file de révision — et son échéance FSRS le renvoyait au lendemain. On
     * revenait sur une séance à qui il manquait une carte, et la carte qu'on avait sous les yeux en
     * la quittant n'était plus là.
     *
     * La **dernière** réponse, et elle seule, décide : reprendre avec succès ce qu'on avait manqué
     * ne laisse rien derrière, et le manquer deux fois n'en doit pas devoir deux — la séance en
     * mémoire n'en remet jamais qu'un à la fois. Le rang du rattrapage est le nombre de reprises
     * déjà jouées, plus un ; passé [MAX_RECOVERIES], rien n'est dû. L'ordre est celui des échecs.
     *
     * La place se compte depuis la première carte qui reste à jouer : celle que [requeueFailed] a
     * donnée en mémoire, [RECOVERY_GAP] places après la réponse ratée, moins les réponses données
     * depuis. Elle peut dépasser la fin du reste, comme en mémoire : la carte revient alors en
     * dernier — en fin de bloc, que [SessionSplit.blockOf] lui garde.
     *
     * Le prix est celui de la carte d'origine et non celui d'une révision : un rattrapage est la
     * copie de la carte qu'il rejoue, découverte comprise. C'est ce que fait [requeueFailed], qui
     * copie la carte sans toucher à son coût.
     *
     * La carte d'origine est la dernière réponse qui n'était pas un rattrapage, et les reprises se
     * comptent depuis elle : une nouveauté se découvre puis se retrouve, et seul le « Retrouver »
     * peut se rater. Son rattrapage en garde la forme ([Card.recall]) et le prix.
     */
    private fun owedRecovery(playedToday: List<PlayedCard>): List<Pair<Card, Int>> =
        playedToday.withIndex()
            .groupBy { it.value.itemId to it.value.skill }
            .values
            .filter { it.last().value.failed }
            .mapNotNull { answers ->
                val start = answers.indexOfLast { it.value.phase != Phase.RECOVERY }
                if (start < 0) return@mapNotNull null
                val retries = answers.size - 1 - start
                if (retries >= MAX_RECOVERIES) return@mapNotNull null
                val origin = answers[start].value
                val card = Card(
                    origin.itemId, origin.itemType, origin.skill, Phase.RECOVERY, costOf(origin),
                    retry = retries + 1, recall = origin.phase == Phase.RECALL
                )
                answers.last().index to card
            }
            .sortedBy { (last, _) -> last }
            .map { (last, card) -> card to last + RECOVERY_GAP - playedToday.size }

    /**
     * Glisse dans le reste de la journée le « Retrouver » de chaque nouveauté, [RECALL_GAP] places
     * après sa découverte. Une phrase n'en a pas : sa découverte la demande déjà.
     *
     * Ceux que des découvertes déjà jouées attendent encore ([owed], voir [owedRecalls]) passent
     * d'abord, à la place qui leur restait. Les places se comptent avant les rattrapages, qui se
     * glissent ensuite par-dessus comme ils l'ont fait pendant la séance : c'est ce qui garde la
     * file recomposée identique à celle qu'on avait quittée.
     *
     * Aucun n'entre dans le bloc des phrases à trou, qui doit rester d'un seul tenant pour un seul
     * changement de clavier : ceux qui y tomberaient passent juste avant, quitte à venir plus tôt.
     * La règle ne dépend que de la suite des cartes, si bien qu'une reprise la retrouve telle quelle.
     */
    private fun withRecalls(ordered: List<Card>, owed: List<Pair<Card, Int>>): MutableList<Card> {
        val out = ArrayList<Card>(ordered.size + owed.size)
        val waiting = ArrayDeque(owed)
        for (card in ordered) {
            val keyboard = card.skill == Skill.CLOZE
            while (waiting.isNotEmpty() && (keyboard || waiting.first().second <= out.size)) {
                out += waiting.removeFirst().first
            }
            out += card
            if (card.phase == Phase.DISCOVERY && card.itemType != ItemType.SENTENCE) {
                waiting.addLast(recallOf(card.itemId, card.itemType, card.skill) to out.size - 1 + RECALL_GAP)
            }
        }
        waiting.forEach { out += it.first }
        return out
    }

    /**
     * Les « Retrouver » que des découvertes déjà jouées attendent encore, chacun avec sa place dans
     * le reste de la journée.
     *
     * Une découverte qu'aucune réponse sur le même objet n'a suivie n'a pas encore eu le sien. Il
     * tombait [RECALL_GAP] places après elle, et chaque carte jouée depuis l'a rapproché d'une
     * place ; les rattrapages ne comptent pas, puisqu'ils se sont glissés après coup. Une place
     * déjà dépassée — la journée a changé entre-temps — le ramène en tête du reste.
     *
     * Un rattrapage de la découverte elle-même — une découverte ratée, d'avant la refonte — ne
     * remplace pas non plus le « Retrouver » : il reste dû tant qu'il n'a pas été joué.
     */
    private fun owedRecalls(playedToday: List<PlayedCard>): List<Pair<Card, Int>> =
        playedToday.withIndex()
            .filter { (index, played) ->
                played.phase == Phase.DISCOVERY && played.itemType != ItemType.SENTENCE &&
                    playedToday.drop(index + 1).none {
                        it.itemId == played.itemId && it.skill == played.skill && it.phase != Phase.RECOVERY
                    }
            }
            .map { (index, played) ->
                val since = playedToday.drop(index + 1).count { it.phase != Phase.RECOVERY }
                recallOf(played.itemId, played.itemType, played.skill) to
                    (RECALL_GAP - 1 - since).coerceAtLeast(0)
            }

    /**
     * Le « Retrouver » d'une nouveauté : il porte la compétence qu'elle a découverte, puisque c'est
     * la première réponse notée de cette compétence, mais se répond d'un geste.
     */
    private fun recallOf(itemId: String, itemType: ItemType, skill: Skill) =
        Card(itemId, itemType, skill, Phase.RECALL, CardCost.RECOGNITION)

    /**
     * La révision se répond en touchant parmi quatre plutôt qu'en tapant : ce sont les étapes de
     * la refonte (docs/REFONTE.md). Le ton se choisit tant que l'objet est fragile — moins de
     * [LearningState.FRAGILE_STABILITY_DAYS] de stabilité —, puis se tape. Le mot d'une phrase se
     * choisit tant qu'elle n'est pas maîtrisée ([LearningState.isMastered]), puis se tape au
     * clavier chinois. Les autres compétences se tracent ou se reconnaissent déjà d'un geste.
     *
     * L'étape se lit sur l'état d'avant la réponse, qui ne bouge pas tant que la carte n'est pas
     * jouée : la séance recomposée redonne la même carte, sous la même forme.
     */
    private fun asksChoice(state: LearningState): Boolean = when (state.skill) {
        Skill.TONE -> state.stabilityDays < LearningState.FRAGILE_STABILITY_DAYS
        Skill.CLOZE -> !state.isMastered
        else -> false
    }

    /**
     * Le sens d'un objet maîtrisé ([LearningState.isMastered]) se révise en paires plutôt que
     * parmi quatre gloses : désigner un sens qu'on connaît depuis des semaines ne mesure plus
     * grand-chose, le distinguer de ceux de trois voisins, si. C'est la dernière étape de la
     * reconnaissance dans docs/REFONTE.md. Comme pour [asksChoice], l'étape se lit sur l'état
     * d'avant la réponse.
     */
    private fun asksPairs(state: LearningState): Boolean =
        state.skill == Skill.RECOGNITION && state.isMastered

    /**
     * Ordonne la journée pour l'apprentissage et rend ce qu'il en reste : les cartes tracées ou
     * reconnues en vagues, nouveautés et révisions mêlées (voir [SessionWaves]), puis les phrases à
     * trou et une carte facile pour finir. Les rattrapages n'y sont pas : ils se glissent ensuite à
     * leur place, quelques cartes après celle qu'on a ratée (voir l'étape 6 de [plan]).
     */
    private fun orderForLearning(
        cards: List<Card>,
        states: Map<Pair<String, Skill>, LearningState>,
        played: List<Card> = emptyList()
    ): List<Card> {
        // Les cartes déjà jouées ne sont pas rangées de nouveau : elles ont occupé les premières
        // places de la journée, dans l'ordre où elles ont été faites, et les trier encore sur leur
        // stabilité — qui vient justement de changer parce qu'on les a révisées — décalerait tout
        // ce qui les suit. Elles comptent pourtant dans les vagues, qui leur gardent leurs places.
        val isPlayed = IdentityHashMap<Card, Unit>().apply { played.forEach { put(it, Unit) } }
        val pending = cards.filterNot { isPlayed.containsKey(it) }
        // Les phrases à trou sortent des vagues : maîtrisées, elles se répondent au clavier chinois
        // quand tout le reste se trace au doigt, et Android ne permet pas de changer d'IME par programme. Les
        // grouper en fin de séance impose un seul changement de clavier, à un moment prévisible,
        // au lieu d'un toutes les trois cartes.
        val (cloze, waved) = pending.partition { it.skill == Skill.CLOZE }
        // Les rattrapages joués ne comptent pas dans les vagues : ils se sont glissés après coup
        // entre des cartes dont l'ordre était déjà fixé, et les compter le changerait. Les
        // « Retrouver » non plus, pour la même raison : ils sont placés après l'ordonnancement.
        val history = played.filter {
            it.phase != Phase.RECOVERY && it.phase != Phase.RECALL && it.skill != Skill.CLOZE
        }
        return SessionWaves.order(history, waved, beforeEnd = cloze) {
            states[it.itemId to it.skill]?.stabilityDays ?: 0.0
        }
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
        // Un « Retrouver » se répond d'un geste, quelle que soit la compétence qu'il prépare.
        played.phase == Phase.RECALL -> CardCost.RECOGNITION
        played.phase.teaches -> CardCost.teaching(played.itemType, played.skill, played.size)
        else -> CardCost.review(played.skill)
    }

    /**
     * Le prix de chaque carte jouée, dans l'ordre. Un rattrapage joué coûte ce que coûtait la
     * carte qu'il rejoue, comme celui qui reste dû (voir [owedRecovery]) : tarifé en révision une
     * fois joué, celui d'une découverte faisait rétrécir la journée affichée. La carte qu'il rejoue
     * est la dernière réponse qui n'était pas un rattrapage : après une découverte, c'est le
     * « Retrouver » qui se rate, et c'est lui qui revient.
     */
    private fun pricesOf(played: List<PlayedCard>): List<Int> {
        val origin = HashMap<Pair<String, Skill>, PlayedCard>()
        return played.map { card ->
            val key = card.itemId to card.skill
            if (card.phase != Phase.RECOVERY) origin[key] = card
            costOf(if (card.phase == Phase.RECOVERY) origin[key] ?: card else card)
        }
    }

    companion object {
        /**
         * Part du budget réservée à la vérification des déclarations du triage.
         */
        const val VERIFICATION_SHARE = .20f

        /**
         * Part du budget réservée aux nouveautés.
         *
         * Ces deux parts sont publiques parce qu'elles ne servent plus seulement à composer une
         * séance : elles disent combien de révision une séance de découverte engendre, et c'est
         * exactement ce dont `GoalPlanner` a besoin pour traduire une date d'examen en durée de
         * séance quotidienne. Les recopier là-bas aurait fait deux vérités pour un seul chiffre,
         * et la première retouche de l'une aurait fait mentir l'autre en silence.
         */
        const val DISCOVERY_SHARE = .35f

        /**
         * Part de la séance que les phrases à trou peuvent occuper, découvertes et révisions
         * réunies.
         *
         * Elles n'avaient pas de part à elles : leur rythme se jugeait sur la séance entière, et ne
         * cessait de monter qu'une fois leurs révisions à la moitié du budget. Les phrases
         * consolident ce que les caractères et les mots enseignent ; elles ne doivent pas leur
         * prendre la place. Le régulateur de rythme rapporte leur retard à cette même part.
         */
        const val SENTENCE_SHARE = .20f

        /**
         * Combien de ré-enseignements une séance accepte au plus.
         *
         * Ces cartes se paient au prix d'une découverte. Sans plafond, quelqu'un qui a laissé
         * filer quarante caractères ouvrirait une séance entièrement faite de reprises, sans
         * réviser une seule fois ce qui tient encore — et le retard qui a causé ces rechutes
         * grandirait pendant ce temps-là.
         */
        const val RELEARNING_PER_SESSION = 3

        /**
         * Où revient une carte ratée : à cette distance de la place où on l'a manquée, soit trois
         * autres cartes entre les deux. Assez loin pour que la réponse ne soit plus sous les yeux,
         * assez près pour qu'elle se reprenne dans la même minute. S'il reste moins de cartes que
         * cela, elle revient en dernier.
         */
        const val RECOVERY_GAP = 4

        /**
         * Combien de fois au plus une carte ratée revient dans la journée. Manquée encore à la
         * seconde reprise, elle attend demain : la reprendre sans fin la ferait apprendre par cœur
         * dans la séance au lieu de la laisser au calendrier.
         */
        const val MAX_RECOVERIES = 2

        /**
         * Où revient une nouveauté pour être retrouvée : à cette distance de sa découverte, soit
         * deux autres cartes entre les deux. C'est la troisième fois qu'on la voit (découvrir,
         * repasser, retrouver), et la seule où on la cherche sans modèle sous les yeux. Les
         * rattrapages glissés entre-temps ne comptent pas dans la distance.
         */
        const val RECALL_GAP = 3
    }
}
