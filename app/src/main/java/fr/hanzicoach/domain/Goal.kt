package fr.hanzicoach.domain

import kotlin.math.ceil
import kotlin.math.max

/**
 * Ce qu'il reste à faire pour atteindre l'objectif, mesuré en une fois.
 *
 * Les deux moyennes ne sont pas des raffinements : le prix d'une découverte dépend du nombre de
 * traits (`CardCost.discovery`) et celui d'un mot du nombre de cases (`CardCost.wordDiscovery`).
 * Prendre un caractère « moyen » à sept traits pour tout le monde aurait sous-estimé d'un tiers
 * la charge de quelqu'un dont il ne reste que les niveaux hauts, où les caractères sont plus
 * longs à tracer.
 */
data class GoalWorkload(
    /**
     * Ce qui n'est pas encore **validé** : c'est ce que le niveau exige, et donc ce qu'il reste
     * à faire au sens de l'objectif.
     */
    val remainingChars: Int,
    val remainingWords: Int,
    /**
     * Ce qui reste à **introduire**, c'est-à-dire ce qui n'a encore aucun état de la compétence
     * que le programme exige, séparé selon cette exigence.
     *
     * Toujours inférieur ou égal au précédent, et c'est la distinction qui donne son prix au
     * calcul : un caractère déclaré « je sais l'écrire » au triage n'est pas validé — rien ne l'a
     * prouvé — mais il ne sera jamais proposé en découverte pour autant, son état existe déjà.
     * Lui facturer une découverte complète réclamait trente-cinq minutes par jour à qui venait de
     * déclarer connaître tout le niveau.
     *
     * Les deux moitiés se comptent à part parce qu'elles ne se paient pas au même prix : une
     * découverte d'écriture coûte deux à trois fois une découverte de reconnaissance (voir
     * [CardCost]). Les confondre, comme on l'a fait tant que tout se traçait, réclamait une durée
     * de séance calculée sur le tarif le plus cher pour les trois quarts du programme, qui ne
     * l'atteindront jamais.
     */
    val toDiscoverWritten: Int,
    val toDiscoverRead: Int,
    val toDiscoverWords: Int,
    /** Déclarations de triage qui attendent encore d'être confirmées par une carte. */
    val pendingClaims: Int,
    val averageStrokes: Int,
    val averageWordChars: Int
) {
    /** Tout ce qui reste à introduire en caractères, les deux exigences réunies. */
    val toDiscoverChars: Int get() = toDiscoverWritten + toDiscoverRead

    val nothingLeft: Boolean
        get() = toDiscoverChars <= 0 && toDiscoverWords <= 0 && pendingClaims <= 0
}

/**
 * L'écart entre ce que la date exige et ce que le rythme mesuré tient.
 *
 * Les deux nombres sont donnés côte à côte et **aucun ne commande l'autre**. L'objectif ne touche
 * jamais à `charPace` : c'est `PaceController` qui en décide, sur le retard et la réussite
 * observés. Laisser une date forcer le rythme rouvrirait exactement le mur que cette régulation a
 * été écrite pour éviter — un retard qui gonfle sans plafond pendant que l'application continue
 * d'introduire, et une échéance qui tombe quand même. Ce que l'objectif peut faire, en revanche,
 * c'est le dire, et proposer les trois seuls leviers qui changent quelque chose : la date, la
 * durée de séance, l'intensité.
 */
data class GoalOutlook(
    val goalLevel: Int,
    val goalEpochDay: Long,
    val daysLeft: Int,
    val requiredCharPace: Int,
    val actualCharPace: Int,
    val remainingChars: Int,
    val remainingWords: Int,
    /** Jour où l'on arriverait au rythme actuel, ou [goalEpochDay] s'il n'y a plus rien à faire. */
    val projectedEpochDay: Long,
    /** Durée de séance que la date exige, bornée au curseur (voir [GoalPlanner.MAX_MINUTES]). */
    val recommendedMinutes: Int,
    /** L'intensité à adopter quand c'est son plafond qui bride, et non la durée de séance. */
    val suggestedIntensity: Intensity?,
    /** Faux quand même une séance au maximum ne suffit pas à tenir la date. */
    val reachable: Boolean
) {
    val lateDays: Int get() = (projectedEpochDay - goalEpochDay).coerceAtLeast(0).toInt()
    val onTrack: Boolean get() = lateDays <= 0
    /** Le niveau est acquis : c'est la **validation** qui en juge, pas ce qui a été introduit. */
    val done: Boolean get() = remainingChars <= 0 && remainingWords <= 0
}

/**
 * Traduit une date d'examen en durée de séance quotidienne, et réciproquement.
 *
 * **D'où sort le calcul.** `DailySessionPlanner` découpe déjà le budget d'une séance en parts
 * fixes : `DISCOVERY_SHARE` aux nouveautés, `VERIFICATION_SHARE` aux déclarations à confirmer, le
 * reste aux révisions. Ce découpage est précisément l'affirmation du projet sur *combien de
 * révision une séance de découverte engendre*. Une durée de séance se déduit donc du coût des
 * nouveautés d'une journée divisé par la part qui leur revient — le reste du budget est, par
 * construction, ce qu'il faut pour les revoir.
 *
 * L'alternative aurait été de simuler FSRS sur des mois pour compter les révisions à venir. Elle
 * dit la même chose en moins sûr : la simulation part de paramètres moyens sur un utilisateur
 * qu'on ne connaît pas encore — c'est exactement le moment où l'on en sait le moins — et deux
 * modèles de charge cohabiteraient alors dans le code, celui du planificateur et le sien, libres
 * de diverger sans que rien ne le signale.
 *
 * **Le second terme n'est pas décoratif.** Deux cents caractères déclarés au triage et à
 * confirmer en trois semaines imposent leur propre durée de séance, découverte ou pas : c'est
 * déjà le raisonnement de `DailySessionPlanner.verificationsPerSession`, que le triage utilise
 * pour étaler ses déclarations. Ne regarder que la découverte proposait quinze minutes à
 * quelqu'un dont la seule file de vérification en demandait vingt-cinq.
 */
object GoalPlanner {

    /** Bornes du curseur de durée, les mêmes qu'à l'écran et qu'à l'import de sauvegarde. */
    const val MIN_MINUTES = 5
    const val MAX_MINUTES = 45

    /** Le curseur avance de cinq en cinq : une recommandation doit tomber sur un cran. */
    private const val STEP_MINUTES = 5

    /**
     * Ce qu'une journée de découverte coûte, en secondes, à ce rythme de caractères.
     *
     * Le vocabulaire est compté directement plutôt que par `LearningRepository.wordsPerDay` : ce
     * dernier déduit le rythme des mots de la composition d'**un** niveau, alors qu'un objectif
     * peut en couvrir plusieurs, dont le rapport mots/caractères va de 0,6 au HSK 1 à 3,7 au
     * HSK 6. Sur un objectif « HSK 3 » pris depuis zéro, le ratio du seul niveau 3 surestimait le
     * vocabulaire des deux premiers de moitié.
     */
    private fun discoverySeconds(
        workload: GoalWorkload,
        writtenPace: Int,
        readPace: Int,
        wordPace: Int
    ): Int =
        writtenPace * CardCost.discovery(workload.averageStrokes) +
            readPace * CardCost.RECOGNITION_DISCOVERY +
            // Le vocabulaire garde le tarif de la production, qui est le plus cher des deux : les
            // mots qui ne se font que reconnaître ne se distinguent pas ici, et surestimer un peu
            // vaut mieux que promettre une date sur une séance trop courte.
            wordPace * CardCost.wordDiscovery(workload.averageWordChars)

    /** Le budget de séance, en secondes, qu'exige d'introduire tout cela en [daysLeft] jours. */
    private fun requiredSeconds(workload: GoalWorkload, daysLeft: Int): Int {
        val days = daysLeft.coerceAtLeast(1)
        val writtenPace = divideUp(workload.toDiscoverWritten, days)
        val readPace = divideUp(workload.toDiscoverRead, days)
        val wordPace = divideUp(workload.toDiscoverWords, days)
        val claimsPerDay = divideUp(workload.pendingClaims, days)

        val fromDiscovery = discoverySeconds(workload, writtenPace, readPace, wordPace) /
            DailySessionPlanner.DISCOVERY_SHARE
        val fromVerification = claimsPerDay * CardCost.RECOGNITION /
            DailySessionPlanner.VERIFICATION_SHARE

        return ceil(max(fromDiscovery, fromVerification)).toInt()
    }

    /**
     * La durée de séance quotidienne que cette date exige, en minutes.
     *
     * Un objectif déjà atteint rend le minimum du curseur, jamais zéro : il reste des révisions à
     * faire, et une séance de zéro minute ne se règle pas.
     */
    fun recommendedMinutes(workload: GoalWorkload, daysLeft: Int): Int {
        if (workload.nothingLeft) return MIN_MINUTES
        val minutes = divideUp(requiredSeconds(workload, daysLeft), 60)
        val rounded = divideUp(minutes, STEP_MINUTES) * STEP_MINUTES
        return rounded.coerceIn(MIN_MINUTES, MAX_MINUTES)
    }

    /**
     * Combien de jours il faudrait, au plus, pour venir à bout de ce travail avec ce budget.
     *
     * C'est l'inversion de [requiredSeconds], à rapport mots/caractères constant : on cherche le
     * plus petit nombre de jours dont la durée exigée tient encore dans le budget. La recherche
     * est une dichotomie plutôt qu'une formule fermée, parce que les arrondis au supérieur de
     * [divideUp] rendent la fonction en escalier — une inversion algébrique donnait un jour de
     * trop ou de moins selon les restes, et le bouton « Repousser au… » affichait une date que
     * l'écran suivant démentait aussitôt.
     */
    fun daysNeeded(workload: GoalWorkload, budgetSeconds: Int): Int {
        if (workload.nothingLeft) return 1
        if (budgetSeconds <= 0) return MAX_HORIZON_DAYS
        if (requiredSeconds(workload, MAX_HORIZON_DAYS) > budgetSeconds) return MAX_HORIZON_DAYS

        var low = 1
        var high = MAX_HORIZON_DAYS
        while (low < high) {
            val middle = (low + high) / 2
            if (requiredSeconds(workload, middle) <= budgetSeconds) high = middle else low = middle + 1
        }
        return low
    }

    /** Le premier jour où cet objectif devient tenable avec ce budget de séance. */
    fun earliestEpochDay(workload: GoalWorkload, budgetSeconds: Int, today: Long): Long =
        today + daysNeeded(workload, budgetSeconds)

    /**
     * L'état de l'objectif aujourd'hui : ce qu'il demande, ce qui est tenu, et ce qui manque.
     *
     * [pace] est le rythme de caractères **mesuré**, tel que `PaceController` l'a arrêté. On ne
     * le corrige pas ; on s'en sert pour projeter une date d'arrivée. La projection se fait sur
     * les seuls caractères, et c'est légitime : le rythme du vocabulaire se déduit du leur de
     * façon que les deux moitiés d'un niveau s'achèvent ensemble (voir
     * `LearningRepository.wordsPerDay`), si bien que ce sont eux qui commandent la date.
     */
    fun outlook(
        workload: GoalWorkload,
        goalLevel: Int,
        goalEpochDay: Long,
        today: Long,
        sessionMinutes: Int,
        intensity: Intensity,
        pace: Int
    ): GoalOutlook {
        val daysLeft = (goalEpochDay - today).coerceAtLeast(0).toInt()
        // Le rythme demandé se compare à `charPace`, qui est un rythme de **découverte** : c'est
        // donc ce qui reste à introduire qu'il faut diviser, et non ce qui reste à valider. Ce
        // qui est commencé mais pas encore validé arrivera par les révisions, sans consommer une
        // seule nouveauté.
        val required = divideUp(workload.toDiscoverChars, daysLeft.coerceAtLeast(1))
        val heldPace = pace.coerceAtLeast(1)

        val projected =
            if (workload.toDiscoverChars <= 0) today
            else today + divideUp(workload.toDiscoverChars, heldPace)

        val recommended = recommendedMinutes(workload, daysLeft)

        // L'intensité n'est proposée que lorsqu'elle est bien le frein. Une intensité prudente
        // plafonne à huit nouveautés par jour : un objectif qui en demande quinze reste hors
        // d'atteinte quelle que soit la durée de la séance, et n'offrir alors qu'un allongement
        // du temps de travail serait un remède qui ne soigne rien.
        val suggested = Intensity.entries.firstOrNull { it.maxPace >= required }
        val intensityHelps = required > intensity.maxPace && suggested != null

        return GoalOutlook(
            goalLevel = goalLevel,
            goalEpochDay = goalEpochDay,
            daysLeft = daysLeft,
            requiredCharPace = required,
            actualCharPace = pace,
            remainingChars = workload.remainingChars,
            remainingWords = workload.remainingWords,
            projectedEpochDay = projected,
            recommendedMinutes = recommended,
            suggestedIntensity = if (intensityHelps) suggested else null,
            reachable = requiredSeconds(workload, daysLeft) <= MAX_MINUTES * 60 &&
                required <= Intensity.entries.maxOf { it.maxPace }
        )
    }

    /**
     * Horizon au-delà duquel on cesse de repousser une date.
     *
     * Dix ans : c'est assez pour que le HSK 6 pris depuis zéro à cinq minutes par jour y tienne,
     * et assez court pour que la dichotomie de [daysNeeded] reste bornée si le budget est
     * dérisoire.
     */
    private const val MAX_HORIZON_DAYS = 3_650

    /** Division entière arrondie au supérieur, sur des entiers positifs. */
    private fun divideUp(value: Int, by: Int): Int =
        if (value <= 0) 0 else (value + by - 1) / by
}
