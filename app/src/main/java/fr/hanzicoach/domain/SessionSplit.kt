package fr.hanzicoach.domain

/**
 * Le bloc qu'on ouvre maintenant, et sa place dans la journée.
 *
 * Un bloc n'est pas une séance à part : c'est un morceau de la séance du jour, prélevé au début
 * de ce qu'il en reste. Tout ce que la journée garantit par ailleurs — un ordre stable, un budget
 * qui se déduit à mesure, une reprise là où on s'était arrêté — vaut donc à l'identique, et le
 * découpage n'a rien eu à en renégocier.
 */
data class SessionBlock(
    /** Rang du bloc dans la journée, à partir de zéro. */
    val index: Int,
    /**
     * Nombre de blocs que la journée compte **réellement**.
     *
     * Ce n'est pas le réglage : une journée dont le travail tient en dix minutes ne se coupe pas
     * en trois parce que le réglage le dit. Annoncer « bloc 1 sur 3 » devant la totalité du
     * travail du jour aurait fait attendre deux blocs qui ne seraient jamais venus.
     */
    val count: Int,
    /** Les cartes du bloc, dans l'ordre où la journée les avait posées. */
    val plan: SessionPlan,
    /** Ce que la journée garde pour les blocs suivants, en secondes estimées. */
    val laterSeconds: Int
) {
    val number: Int get() = index + 1

    /** La journée est effectivement coupée : il y a plus d'un bloc à faire. */
    val split: Boolean get() = count > 1

    /** Quelque chose attend encore aujourd'hui, une fois ce bloc fini. */
    val hasLater: Boolean get() = laterSeconds > 0

    val estimatedMinutes: Int get() = (plan.estimatedSeconds + 59) / 60
    val laterMinutes: Int get() = (laterSeconds + 59) / 60
}

/**
 * Coupe la séance du jour en plusieurs séances courtes.
 *
 * **Pourquoi.** La durée quotidienne est calculée à partir de la date d'examen (voir
 * [GoalPlanner]), et elle peut demander trente ou quarante-cinq minutes d'affilée — une échéance
 * proche et deux cents caractères à introduire n'en demandent pas moins. Or ce n'est pas la même
 * chose de trouver quarante-cinq minutes dans une journée ou trois fois quinze : le travail est
 * identique, la place à lui faire ne l'est pas. En dessous de vingt minutes la question ne se
 * pose pas, d'où le seuil.
 *
 * **Ce que le découpage ne fait pas.** Il ne recompose rien : le bloc est un **préfixe** de ce
 * qu'il reste de la journée, pris dans l'ordre décidé par `DailySessionPlanner.orderForLearning`.
 * Cet ordre mêle déjà nouveautés et révisions en vagues sur toute la journée (voir
 * [SessionWaves]) : chaque bloc reçoit donc sa part de découverte sans qu'il faille rien
 * rééquilibrer. Seule la fin facile appartient à la journée et non à chaque bloc : c'est le
 * dernier bloc qui la porte, les autres s'arrêtent où le budget les coupe.
 *
 * **Le budget n'est pas touché.** Les blocs se partagent le budget du jour, ils ne s'ajoutent pas
 * les uns aux autres : trois blocs d'une séance de trente minutes font trente minutes, pas
 * quatre-vingt-dix. C'est la seule lecture qui garde l'accord avec le régulateur de rythme, qui
 * rapporte le retard à un budget quotidien (voir [PaceController]).
 */
data class SessionSplit(
    /** Nombre de blocs voulus, déjà borné par [blocks]. */
    val blocks: Int,
    /** Budget de la journée entière, en secondes. */
    val budgetSeconds: Int
) {
    /** Part de temps qui revient à un bloc. */
    val blockSeconds: Int = (budgetSeconds / blocks.coerceAtLeast(1)).coerceAtLeast(60)

    /**
     * Le bloc en cours, sachant ce qu'il reste de la journée et ce qu'elle a déjà coûté.
     *
     * Les bornes sont **absolues** — des multiples de [blockSeconds] comptés depuis le début de
     * la journée — et non « un bloc de plus à partir d'ici ». C'est ce qui permet de dire « bloc 2
     * sur 3 » sans mentir : quitter au milieu d'un bloc et y revenir reprend le même bloc là où on
     * l'avait laissé, au lieu d'en ouvrir un entier de plus et d'allonger la journée d'autant.
     *
     * **Une carte ratée revient quelques cartes plus loin, sans quitter le bloc où on l'a ratée** :
     * c'est ce que la séance fait en mémoire (voir `DailySessionPlanner.requeueFailed`), qui la
     * remet en dernier quand le bloc s'achève avant. La journée recomposée glisse ses rattrapages
     * aux mêmes places, mais sans connaître les blocs : celui qui tombait au-delà de la fin du bloc
     * se retrouve dans le suivant. Sans ce qui suit, quitter un bloc avant de les avoir atteints
     * les renvoyait plus loin, et le bloc qu'on reprenait semblait avoir oublié ses cartes ratées.
     * D'où quatre règles :
     *
     * - les bornes se tracent sur le **travail prévu**, rattrapages exclus : ils viennent en plus,
     *   et leur prix déplaçait la borne d'une reprise à l'autre ;
     * - un rattrapage rencontré avant la borne garde sa place ;
     * - ceux d'après la borne reviennent en fin de bloc, dans leur ordre : c'est là que la séance
     *   les avait mis ;
     * - un bloc dont le travail prévu vient de s'achever n'est pas fini tant qu'il doit des
     *   rattrapages : c'est eux qu'on retrouve en revenant, pas le bloc suivant.
     *
     * @param spentSeconds ce que la journée a déjà coûté, **rattrapages exclus**.
     * @param closedBlock le bloc que la dernière carte prévue jouée vient de fermer, s'il y en a un
     *   (voir [closedBy]).
     */
    fun blockOf(remaining: SessionPlan, spentSeconds: Int, closedBlock: Int? = null): SessionBlock {
        val (planned, recovery) = remaining.cards.partition { it.phase != Phase.RECOVERY }
        val total = spentSeconds + planned.sumOf { it.estimatedSeconds }
        val count = divideUp(total, blockSeconds).coerceIn(1, blocks.coerceAtLeast(1))

        // Le bloc que la dernière carte prévue vient de fermer doit encore ses rattrapages : on
        // les y retrouve. Aucune carte du bloc suivant n'a été jouée — c'est cette carte-là qui a
        // fermé le sien —, donc aucun de ces rattrapages ne peut être à lui.
        if (recovery.isNotEmpty() && closedBlock != null && closedBlock < count - 1) {
            val plan = SessionPlan(recovery)
            return SessionBlock(closedBlock, count, plan, remaining.estimatedSeconds - plan.estimatedSeconds)
        }

        // Le reliquat ne se fond dans le bloc suivant que si rien n'est dû à celui-ci : ses
        // rattrapages l'attendent, et le fondre les aurait repoussés derrière tout le bloc suivant.
        val sliver = if (recovery.isEmpty()) SLIVER_SECONDS else 0
        val index = ((spentSeconds + sliver) / blockSeconds).coerceIn(0, count - 1)

        // Le dernier bloc porte tout ce qui reste, et pas seulement sa part : la journée peut
        // déborder un peu son budget, et une borne stricte aurait renvoyé le reliquat à un bloc de
        // plus dont personne n'a jamais parlé.
        if (index == count - 1) return SessionBlock(index, count, remaining, 0)

        val boundary = (index + 1) * blockSeconds
        var spent = spentSeconds
        var cut = remaining.cards.size
        val cards = mutableListOf<Card>()
        for ((i, card) in remaining.cards.withIndex()) {
            if (card.phase != Phase.RECOVERY) {
                // Le bloc s'arrête **après** la carte qui franchit la borne, jamais avant : une
                // carte ne se coupe pas en deux, et un bloc qui s'arrêterait avant elle pourrait
                // être vide.
                if (spent >= boundary) {
                    cut = i
                    break
                }
                spent += card.estimatedSeconds
            }
            cards += card
        }
        val late = remaining.cards.subList(cut, remaining.cards.size).filter { it.phase == Phase.RECOVERY }
        val plan = SessionPlan(cards + late)
        return SessionBlock(index, count, plan, remaining.estimatedSeconds - plan.estimatedSeconds)
    }

    /**
     * Le bloc qu'une carte de ce prix, jouée après tant de travail prévu, a fermé — ou `null` si
     * elle n'en a fermé aucun.
     *
     * C'est la carte qui franchit la borne qui ferme un bloc, et elle en fait partie : le bloc
     * fermé est donc celui où elle a **commencé**. Le lire sur ce qui a été dépensé après elle
     * désignait le bloc suivant dès qu'elle débordait la borne — le cas ordinaire.
     */
    fun closedBy(spentBefore: Int, cost: Int): Int? =
        (spentBefore / blockSeconds).takeIf { (spentBefore + cost) / blockSeconds > it }

    companion object {
        /** Au-delà de cette durée, une séance quotidienne gagne à être coupée. */
        const val LONG_SESSION_MINUTES = 20

        /**
         * En dessous de cette durée, un bloc ne vaut pas le geste d'ouvrir l'application.
         *
         * C'est ce qui borne le nombre de blocs par le haut, avec [MAX_BLOCKS] : couper
         * quarante-cinq minutes en neuf donnerait neuf rendez-vous de cinq minutes, soit un
         * emploi du temps plus lourd à tenir que la séance qu'il remplace.
         */
        const val MIN_BLOCK_MINUTES = 8

        /** Plafond de blocs, quelle que soit la durée : au-delà, c'est la journée qui se hache. */
        const val MAX_BLOCKS = 4

        /**
         * Un reliquat de moins d'une minute n'ouvre pas un bloc à lui seul.
         *
         * Sans cela, quitter à vingt secondes de la borne rouvrait le bloc pour une carte, avec
         * son écran de fin de bloc — une cérémonie complète pour vingt secondes de travail.
         */
        private const val SLIVER_SECONDS = 60

        /** Combien de blocs cette durée de séance accepte au plus. */
        fun maxBlocks(sessionMinutes: Int): Int =
            if (sessionMinutes <= LONG_SESSION_MINUTES) 1
            else (sessionMinutes / MIN_BLOCK_MINUTES).coerceIn(1, MAX_BLOCKS)

        /** Une séance de cette durée mérite d'être coupée. */
        fun splittable(sessionMinutes: Int): Boolean = maxBlocks(sessionMinutes) > 1

        /**
         * Le découpage conseillé : le moins de blocs possible qui ramène chacun sous le seuil.
         *
         * On ne coupe pas plus fin que nécessaire. Trois rendez-vous de dix minutes ne valent pas
         * mieux que deux de quinze si quinze minutes tiennent déjà dans une journée ; ils font
         * seulement une occasion de plus d'en manquer un.
         */
        fun recommendedBlocks(sessionMinutes: Int): Int =
            divideUp(sessionMinutes, LONG_SESSION_MINUTES).coerceIn(1, maxBlocks(sessionMinutes))

        /**
         * Le nombre de blocs réellement applicable à cette durée.
         *
         * Le choix de l'utilisateur est conservé tel quel dans les réglages et borné ici, à la
         * lecture : ramener trois à un le jour où la séance repasse à quinze minutes aurait
         * effacé un réglage que personne n'a demandé à changer, et il aurait fallu le refaire en
         * rallongeant de nouveau la séance.
         */
        fun blocks(sessionMinutes: Int, chosen: Int): Int =
            chosen.coerceIn(1, maxBlocks(sessionMinutes))

        private fun divideUp(value: Int, by: Int): Int =
            if (value <= 0) 0 else (value + by - 1) / by
    }
}
