package fr.hanzicoach.domain

/**
 * À quel point on accepte d'être bousculé.
 *
 * C'est tout ce qui reste à régler du rythme quotidien, et c'est volontairement ce qui ne se
 * chiffre pas : personne ne sait dire « cinq caractères par jour » avant d'avoir essayé, mais tout
 * le monde sait dire s'il préfère avancer prudemment ou être poussé. Les nombres, eux, se
 * mesurent.
 *
 * Chaque position déplace quatre seuils :
 *
 * - [marginDown] : de combien la réussite peut passer sous la rétention demandée avant que le
 *   rythme ne redescende.
 * - [marginUp] : à quelle distance de la rétention demandée la réussite autorise une montée.
 * - [loadCeiling] et [loadFloor] : la part d'une séance que le retard peut occuper avant de faire
 *   redescendre le rythme, et celle sous laquelle il reste de la place pour davantage.
 * - [maxPace] : le plafond, atteint ou non.
 */
enum class Intensity(
    val marginDown: Double,
    val marginUp: Double,
    val loadCeiling: Float,
    val loadFloor: Float,
    val maxPace: Int
) {
    PRUDENT(.05, .00, .60f, .35f, 8),
    NORMAL(.10, .03, .80f, .50f, 12),
    SOUTENU(.18, .08, 1.10f, .70f, 20)
}

/**
 * Ce que la période écoulée permet de dire du rythme, pour une nature d'objets.
 *
 * Deux signaux, et deux seulement — c'est un choix, pas un manque :
 *
 * - **La charge** ([dueSeconds] rapporté à [budgetSeconds]) répond à « ai-je la place ? ». Elle
 *   dit aussi l'assiduité sans qu'on ait à la mesurer : trois jours sans séance gonflent le retard
 *   d'eux-mêmes.
 * - **La réussite** ([successes] sur [reviews]) répond à « est-ce que ce que j'ai appris tient ? ».
 *
 * Le retard est chiffré en secondes et non en cartes, parce que c'est le temps qui borne la séance
 * (voir [CardCost]) : cinquante reconnaissances et cinquante tracés de mémoire, ce sont dix
 * minutes d'écart.
 */
data class PaceSignals(
    val dueSeconds: Int,
    val budgetSeconds: Int,
    val reviews: Int,
    val successes: Int
) {
    /** Part d'une séance que le seul retard occuperait. Peut dépasser 1 : c'est le cas grave. */
    val load: Float get() = if (budgetSeconds <= 0) 0f else dueSeconds.toFloat() / budgetSeconds

    /** Taux de réussite observé, ou `null` si rien n'a encore été révisé sur la période. */
    val accuracy: Float? get() = if (reviews <= 0) null else successes.toFloat() / reviews

    companion object {
        /**
         * Ce que les révisions échues coûteront réellement à la séance du jour, en secondes.
         *
         * Un objet n'y entre que par **une** compétence (voir `DailySessionPlanner.plan`), celle
         * que la file de révision prend la première : la plus anciennement échue, la
         * prononciation en dernier à égalité. Le retard se chiffre donc par objet, au prix de
         * cette carte-là. Le sommer sur tous les états échus comptait deux ou trois fois chaque
         * caractère, alors que la séance n'en jouerait qu'une : dès que quelques centaines de
         * caractères étaient acquis, la charge annoncée dépassait d'elle-même le plafond, et le
         * rythme redescendait d'un cran par jour jusqu'au plancher — un caractère et un mot par
         * jour — sans plus jamais remonter, quoi qu'on fasse de la séance.
         */
        fun dueSecondsOf(states: Sequence<LearningState>): Int =
            states.groupBy { it.itemType to it.itemId }.values.sumOf { owed ->
                val first = owed.minWith(compareBy<LearningState> { it.dueAt }.thenBy { it.skill == Skill.TONE })
                CardCost.review(first.skill)
            }
    }
}

/** Pourquoi le rythme a bougé, ou n'a pas bougé. L'interface en fait une phrase. */
enum class PaceReason {
    /** Le retard occupe trop d'une séance : la dette prime sur la nouveauté. */
    BACKLOG,

    /** Trop d'oublis : ce qui est déjà appris ne tient pas, en ajouter n'arrangerait rien. */
    ERRORS,

    /** De la place et de la réussite : on peut en demander un peu plus. */
    ROOM,

    /** Tout est dans les clous. */
    HELD,

    /** Pas encore assez de révisions pour juger. Le rythme attend plutôt que de deviner. */
    WARMING_UP
}

data class PaceDecision(
    val pace: Int,
    val previous: Int,
    val load: Float,
    val accuracy: Float?,
    val reviews: Int,
    val reason: PaceReason
) {
    val moved: Int get() = pace - previous
}

/**
 * Règle le nombre de nouveautés quotidiennes sur ce que l'utilisateur encaisse réellement.
 *
 * L'application demandait ce nombre à l'installation, alors qu'elle mesure depuis toujours de quoi
 * le calculer : le journal de révision porte la note de chaque carte, les états FSRS portent les
 * échéances. Le seul mécanisme correctif existant était un couperet — au-delà de soixante objets
 * en retard, plus aucune nouveauté —, c'est-à-dire tout ou rien, et rien entre les deux.
 *
 * Trois principes tiennent cette régulation :
 *
 * - **Un cran par jour, dans les deux sens.** Un rythme qui plonge de cinq d'un coup est aussi
 *   déroutant qu'un rythme qui n'a jamais bougé, et il ne remonte jamais assez vite pour qu'on
 *   lui refasse confiance. La symétrie est ce qui empêche la régulation de devenir un cliquet.
 * - **Un plancher à un, jamais zéro.** Un programme qui cesse d'introduire ne redémarre pas : le
 *   retard se résorbe, mais plus rien ne le remplace, et l'application n'a plus rien à proposer.
 *   Un caractère par jour est lent ; zéro est un arrêt.
 * - **Les seuils sont relatifs à la rétention demandée**, pas absolus. La note de cette
 *   application sort de [GradeEstimator], qui déclare `AGAIN` dès qu'un tracé dépasse un tiers
 *   d'erreurs : sa « réussite » n'est pas sur la même échelle que le rappel qu'estime FSRS. Un
 *   seuil absolu serait un nombre inventé, et faux dès que l'utilisateur touche son exigence de
 *   mémorisation ; un écart à la rétention choisie suit ce curseur tout seul.
 */
object PaceController {

    /**
     * Nombre de révisions en dessous duquel la réussite ne veut rien dire.
     *
     * Il ne borne que la **montée**. Une charge rouge doit pouvoir faire redescendre le rythme de
     * quelqu'un qui revient après trois semaines d'absence, et celui-là n'a précisément aucune
     * révision récente : exiger un échantillon des deux côtés l'aurait laissé monter dans le mur.
     */
    const val MIN_REVIEWS = 20

    /** Plancher absolu : voir le troisième principe ci-dessus. */
    const val MIN_PACE = 1

    fun next(
        current: Int,
        signals: PaceSignals,
        intensity: Intensity,
        retention: Double
    ): PaceDecision {
        val load = signals.load
        val accuracy = signals.accuracy
        val enough = signals.reviews >= MIN_REVIEWS

        val overloaded = load > intensity.loadCeiling
        val forgetting = enough && accuracy != null && accuracy < retention - intensity.marginDown
        val room = enough && accuracy != null &&
            load < intensity.loadFloor && accuracy >= retention - intensity.marginUp

        val (target, reason) = when {
            overloaded -> current - 1 to PaceReason.BACKLOG
            forgetting -> current - 1 to PaceReason.ERRORS
            room -> current + 1 to PaceReason.ROOM
            enough -> current to PaceReason.HELD
            else -> current to PaceReason.WARMING_UP
        }

        // Le plafond d'intensité s'applique par-dessus le cran, et peut donc faire descendre de
        // plus d'un d'un seul coup : c'est le cas où l'utilisateur vient de passer de « soutenu »
        // à « prudent », et cette baisse-là n'a rien de surprenant, il vient de la demander.
        return PaceDecision(
            pace = target.coerceIn(MIN_PACE, intensity.maxPace),
            previous = current,
            load = load,
            accuracy = accuracy,
            reviews = signals.reviews,
            reason = reason
        )
    }

    /**
     * Ce que les mesures disent, **sans bouger d'un cran** : le rythme du jour est déjà arrêté.
     *
     * C'est ce que lisent les écrans quand ils rouvrent une journée déjà résolue. Le motif et les
     * deux mesures restent ceux du moment — c'est bien à cela qu'ils servent —, mais le rythme,
     * lui, ne change pas : « un cran par jour » vaudrait sinon un cran par ouverture de
     * l'application, et une séance terminée le matin se rouvrirait l'après-midi sur des cartes
     * neuves parce qu'on est passé voir les réglages.
     *
     * Le plafond d'[Intensity], et lui seul, traverse cette borne. Il le faut : ce n'est pas une
     * mesure mais une consigne, et quelqu'un qui vient de demander « prudent » doit voir son
     * rythme redescendre tout de suite. C'est ce qui distingue *ralentir* de *rejuger la journée*,
     * et l'interface n'offrait longtemps que le second — changer d'intensité remettait l'ancre du
     * jour à zéro, si bien que le régulateur pouvait **monter** d'un cran, séance déjà faite.
     * Remettre l'intensité d'origine ne défaisait rien : l'ancre repartait à zéro une seconde
     * fois, et le rythme montait d'un cran de plus.
     */
    fun hold(
        current: Int,
        signals: PaceSignals,
        intensity: Intensity,
        retention: Double
    ): PaceDecision = next(current, signals, intensity, retention)
        .copy(pace = current.coerceIn(MIN_PACE, intensity.maxPace), previous = current)
}
