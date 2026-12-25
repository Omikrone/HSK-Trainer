package fr.hanzicoach.domain

/**
 * Range les cartes de la journée en vagues : nouveautés et révisions mêlées, plutôt qu'un bloc de
 * découvertes suivi d'un bloc de révisions.
 *
 * **Les règles.** Jamais deux fois le même exercice d'affilée ; au plus deux cartes difficiles
 * d'affilée ; une carte sur trois déjà sûre ; la séance s'ouvre sur une nouveauté et finit sur une
 * carte facile. Ce sont des tendances, pas des garanties : une journée faite de quinze tracés et
 * d'une seule reconnaissance ne peut pas les tenir, et la file fait alors au mieux.
 *
 * **Comment.** Chaque place de la file reçoit d'abord une famille d'exercice ([Kind]), calculée sur
 * les seuls effectifs de chaque famille ; la carte qui l'occupe est ensuite prise dans la file de
 * sa famille, la plus fragile d'abord, une déjà sûre une fois sur trois. Les cartes faciles sont
 * réparties le plus tard possible — c'est ce qui coupe le mieux les séries de cartes difficiles —
 * les leçons le plus tôt possible, tant que l'attention est intacte.
 *
 * **La reprise.** Les cartes déjà jouées ([order], `history`) occupent les premières places : elles
 * ne sont pas rangées de nouveau, mais elles comptent dans les effectifs. Les places des cartes qui
 * restent ne dépendent donc que de ces effectifs et de leur propre stabilité, qui n'a pas bougé :
 * une séance reprise à midi rend exactement la suite de celle du matin.
 */
internal object SessionWaves {

    /**
     * Les familles d'exercice que la file fait alterner. Une carte légère se répond d'un geste —
     * reconnaître un sens, entendre un ton ; les autres demandent une leçon ou un tracé, et c'est
     * leur enchaînement qui fatigue.
     */
    enum class Kind(val light: Boolean) {
        TEACH(false), WRITE(false), MEANING(true), SOUND(true);

        companion object {
            fun of(card: Card): Kind = when {
                card.phase.teaches -> TEACH
                // « Retrouver » se joue en touchant un choix, comme « Sens », quelle que soit la
                // compétence qu'il note.
                card.asksRecall -> MEANING
                card.skill == Skill.RECOGNITION -> MEANING
                card.skill == Skill.TONE -> SOUND
                else -> WRITE
            }
        }
    }

    /**
     * Ordonne [pending] après les cartes de [history], déjà jouées dans cet ordre, puis place
     * [beforeEnd] tel quel et finit sur la carte légère la plus sûre de [pending].
     *
     * @param stability la stabilité de la carte, en jours : la plus faible passe d'abord.
     */
    fun order(
        history: List<Card>,
        pending: List<Card>,
        beforeEnd: List<Card>,
        stability: (Card) -> Double
    ): List<Card> {
        // La fin facile : la carte légère la plus sûre, la dernière en cas d'égalité. Elle ne
        // change pas tant qu'elle n'est pas jouée — et elle est jouée la dernière.
        val ending = pending.withIndex()
            .filter { Kind.of(it.value).light }
            .maxWithOrNull(compareBy<IndexedValue<Card>> { stability(it.value) }.thenBy { it.index })
            ?.value
        val waved = pending.filter { it !== ending }

        val counted = (history + waved).map { Kind.of(it) }
        val total = counted.size
        val lights = counted.count { it.light }
        val hards = total - lights
        val teaching = counted.count { it == Kind.TEACH }
        val sounds = counted.count { it == Kind.SOUND }

        val lanes = Kind.entries.associateWith { kind -> laneOf(waved.filter { Kind.of(it) == kind }, kind, stability) }
        val turns = IntArray(Kind.entries.size)
        var lightSlots = 0
        var hardSlots = 0
        val placed = mutableListOf<Card>()
        for (position in 0 until total) {
            // La fin facile compte comme une place de plus, la dernière : les cartes légères
            // se répartissent sur la séance entière, elle comprise.
            val light = if (ending != null) takesTurn(position, lights + 1, total + 1, Spread.LATE)
            else takesTurn(position, lights, total, Spread.LATE)
            val kind = when {
                light && takesTurn(lightSlots++, sounds, lights, Spread.CENTERED) -> Kind.SOUND
                light -> Kind.MEANING
                takesTurn(hardSlots++, teaching, hards, Spread.EARLY) -> Kind.TEACH
                else -> Kind.WRITE
            }
            val turn = turns[kind.ordinal]++
            // Place déjà jouée : les compteurs avancent, rien n'est pris.
            if (position < history.size) continue
            val card = lanes.getValue(kind).take(secureFirst = turn % 3 == 2)
                ?: lanes.values.firstNotNullOfOrNull { it.take(secureFirst = false) }
            if (card != null) placed += card
        }
        // Filet de sécurité : les effectifs donnent à chaque famille autant de places que de
        // cartes, rien ne devrait rester ici — mais une carte oubliée serait perdue pour la journée.
        lanes.values.forEach { placed += it.drain() }
        return placed + beforeEnd + listOfNotNull(ending)
    }

    /**
     * Les leçons gardent l'ordre de la journée — caractère, mot, puis ré-enseignement ; les
     * autres familles passent de la plus fragile à la plus sûre, les déjà sûres à part.
     */
    private fun laneOf(cards: List<Card>, kind: Kind, stability: (Card) -> Double): Lane {
        if (kind == Kind.TEACH) return Lane(cards, emptyList())
        val (secure, fragile) = cards.sortedBy { stability(it) }
            .partition { stability(it) >= LearningState.SOLID_STABILITY_DAYS }
        return Lane(fragile, secure)
    }

    private class Lane(fragileCards: List<Card>, secureCards: List<Card>) {
        private val fragile = ArrayDeque(fragileCards)
        private val secure = ArrayDeque(secureCards)

        fun take(secureFirst: Boolean): Card? =
            if (secureFirst) secure.removeFirstOrNull() ?: fragile.removeFirstOrNull()
            else fragile.removeFirstOrNull() ?: secure.removeFirstOrNull()

        fun drain(): List<Card> = (fragile + secure).also {
            fragile.clear()
            secure.clear()
        }
    }

    /** Où tombent les tours : le plus tôt possible, au milieu de chaque intervalle, ou le plus tard. */
    private enum class Spread { EARLY, CENTERED, LATE }

    /**
     * Dit si la place [index], sur [slots] places, revient à l'une des [count] cartes qu'on y
     * répartit régulièrement. Sur les [slots] places, exactement [count] tours tombent.
     */
    private fun takesTurn(index: Int, count: Int, slots: Int, spread: Spread): Boolean {
        if (count <= 0 || slots <= 0) return false
        fun share(i: Int): Int = when (spread) {
            Spread.EARLY -> (i * count + slots - 1) / slots
            Spread.CENTERED -> (2 * i * count + slots) / (2 * slots)
            Spread.LATE -> i * count / slots
        }
        return share(index + 1) > share(index)
    }
}
