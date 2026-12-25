package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * La composition de la séance du jour : ce qui y entre, dans quel ordre, et à quel prix.
 *
 * Le principe directeur est un budget de temps, pas un nombre de questions — et la moitié de ces
 * tests existe parce qu'une reprise en cours de journée doit rendre exactement la séance qu'on a
 * quittée, à la carte près et dans le même ordre.
 */
class DailySessionPlannerTest : PlannerFixture() {

    @Test
    fun `an empty slate introduces exactly the daily quota`() {
        val plan = planner.plan(input(neverSeen = (1..50).map { ref(it) }))
        assertEquals(5, plan.countIn(Phase.DISCOVERY))
    }

    @Test
    fun `characters already introduced today do not count twice`() {
        val plan = planner.plan(input(neverSeen = (1..50).map { ref(it) }, introducedToday = 3))
        assertEquals(2, plan.countIn(Phase.DISCOVERY))
    }

    @Test
    fun `characters above the target level are never introduced`() {
        val plan = planner.plan(input(neverSeen = (1..50).map { ref(it, level = 6) }, targetLevel = 2))
        assertEquals(0, plan.countIn(Phase.DISCOVERY))
    }

    @Test
    fun `a heavy backlog suspends new characters for the day`() {
        // Continuer à empiler du nouveau sur une dette de soixante cartes est le meilleur moyen
        // de faire abandonner : la dette prime.
        val plan = planner.plan(
            input(states = (1..80).map { dueState(it) }, neverSeen = (100..150).map { ref(it) })
        )
        assertEquals(0, plan.countIn(Phase.DISCOVERY))
        assertTrue(plan.countIn(Phase.REVIEW) > 0)
    }

    /**
     * Le retard se mesure sur la journée, pas sur ce qu'il en reste.
     *
     * Mesuré sur les seules cartes restantes, il passait sous la barre après deux révisions, et la
     * reprise ouvrait la découverte que le matin avait suspendue : des nouveautés surgissaient en
     * tête de séance, devant la carte qu'on avait quittée.
     */
    @Test
    fun `a backlog worked through during the day does not reopen discovery on resume`() {
        val states = (1..61).map { dueState(it) }
        val neverSeen = (100..110).map { ref(it) }
        val morning = planner.plan(input(states = states, neverSeen = neverSeen))
        assertEquals(0, morning.countIn(Phase.DISCOVERY))

        // Deux révisions faites : il n'en reste que 59 d'échues, sous la barre des soixante.
        val done = morning.cards.take(2)
        val reviewed = states.map { state ->
            if (done.none { it.itemId == state.itemId }) state
            else state.copy(dueAt = now.plus(3, ChronoUnit.DAYS), lastReviewAt = now)
        }
        val resumed = planner.plan(
            input(states = reviewed, neverSeen = neverSeen, playedToday = done.map { played(it.itemId) })
        )

        assertEquals(morning.cards.drop(2), resumed.cards)
    }

    /**
     * Le doublon signalé : 课 en reconnaissance, puis en prononciation, dans la même séance.
     *
     * Le triage sème les deux à la même échéance, et la prononciation s'ouvre à celle de la
     * compétence qui l'a débloquée : les voir échues ensemble est le cas ordinaire.
     */
    @Test
    fun `a character due by several skills comes once, before its reading`() {
        val plan = planner.plan(
            input(
                states = listOf(
                    dueState(1, skill = Skill.TONE),
                    dueState(1, skill = Skill.RECOGNITION),
                    dueState(2)
                )
            )
        )
        assertEquals(listOf("char-1", "char-2"), plan.cards.map { it.itemId }.sorted())
        assertEquals(Skill.RECOGNITION, plan.cards.single { it.itemId == "char-1" }.skill)
    }

    /**
     * Et c'était ce doublon qui faisait disparaître une carte à la reprise : le tracé joué, le
     * caractère est travaillé pour la journée, et la séance recomposée retirait sa prononciation
     * — en redonnant sa place à une autre révision, rangée ailleurs.
     *
     * Le caractère s'y révise par son tracé, pour qu'il ouvre la séance : une reconnaissance,
     * seule carte facile, serait gardée pour la finir (voir [SessionWaves]).
     */
    @Test
    fun `the rest of the session survives a character played by one of its skills`() {
        val states = listOf(
            dueState(1, skill = Skill.WRITING, stability = .5),
            dueState(1, skill = Skill.TONE, stability = 9.0),
            dueState(2, stability = 3.0),
            dueState(3, stability = 4.0)
        )
        val morning = planner.plan(input(states = states, budgetSeconds = 60))
        val first = morning.cards.first()
        assertEquals("char-1", first.itemId)

        val resumed = planner.plan(
            input(
                states = states.map {
                    if (it.itemId == first.itemId && it.skill == first.skill)
                        it.copy(dueAt = now.plus(2, ChronoUnit.DAYS), lastReviewAt = now)
                    else it
                },
                budgetSeconds = 60,
                playedToday = listOf(played(first.itemId, skill = first.skill))
            )
        )

        assertEquals(morning.cards.drop(1), resumed.cards)
    }

    @Test
    fun `the session never exceeds its time budget`() {
        val plan = planner.plan(
            input(states = (1..200).map { dueState(it) }, neverSeen = (300..350).map { ref(it) })
        )
        assertTrue("budget dépassé : ${plan.estimatedSeconds}s", plan.estimatedSeconds <= budget)
    }

    @Test
    fun `verification cannot crowd out the new characters of the day`() {
        // Le scénario du triage massif : sans budget par phase, les déclarations noieraient
        // la découverte pendant des semaines.
        val claims = (1..600).map {
            ClaimedCharacter(ref(it), Claim.RECOGNISED, now.minus(1, ChronoUnit.DAYS))
        }
        val plan = planner.plan(input(claims = claims, neverSeen = (1000..1050).map { ref(it) }))
        assertEquals(5, plan.countIn(Phase.DISCOVERY))
        assertTrue(plan.countIn(Phase.VERIFICATION) > 0)
        assertTrue(plan.estimatedSeconds <= budget)
    }

    @Test
    fun `a character awaiting confirmation is not also reviewed the same session`() {
        // Les états amorcés par le triage sont échus dès le premier jour : sans exclusion,
        // le même caractère serait présenté en vérification puis en révision.
        val claims = listOf(ClaimedCharacter(ref(1), Claim.RECOGNISED, now.minus(1, ChronoUnit.HOURS)))
        val states = listOf(
            dueState(1, Skill.RECOGNITION),
            dueState(1, Skill.TONE),
            dueState(1, Skill.WRITING)
        )
        val plan = planner.plan(input(states = states, claims = claims))
        assertEquals(1, plan.countIn(Phase.VERIFICATION))
        assertEquals(0, plan.countIn(Phase.REVIEW))
    }

    @Test
    fun `what has already been worked today does not come back the same day`() {
        // Le scénario qui faisait enchaîner deux séances identiques : le caractère est confirmé
        // dans la première, et ses deux autres compétences — échues le même jour puisque le
        // triage les a amorcées ensemble — cessaient alors d'être masquées.
        val states = listOf(dueState(1, Skill.TONE), dueState(1, Skill.WRITING))
        val plan = planner.plan(input(states = states, playedToday = listOf(played("char-1"))))
        assertEquals(0, plan.countIn(Phase.REVIEW))
    }

    @Test
    fun `a claim already verified today is not asked again the same day`() {
        val claims = listOf(ClaimedCharacter(ref(1), Claim.RECOGNISED, now.minus(1, ChronoUnit.HOURS)))
        val played = played("char-1", skill = Skill.RECOGNITION, phase = Phase.VERIFICATION)
        val plan = planner.plan(input(claims = claims, playedToday = listOf(played)))
        assertEquals(0, plan.countIn(Phase.VERIFICATION))
    }

    @Test
    fun `what was worked today does not block the rest of the queue`() {
        val states = (1..4).map { dueState(it) }
        val plan = planner.plan(input(states = states, playedToday = listOf(played("char-1"), played("char-2"))))
        assertEquals(2, plan.countIn(Phase.REVIEW))
    }

    /**
     * Le bug de la séance sans fin : quitter après quelques cartes et revenir en reproposait
     * autant qu'au départ. Les cartes faites disparaissaient bien de la file, mais le budget
     * qu'elles avaient consommé était aussitôt rendu à d'autres révisions dues.
     */
    @Test
    fun `resuming the day does not refill the session with fresh cards`() {
        val states = (1..200).map { dueState(it) }
        val full = planner.plan(input(states = states))
        val donePart = full.cards.take(5)

        val resumed = planner.plan(
            input(states = states, playedToday = donePart.map { played(it.itemId) })
        )

        assertEquals(full.cards.size - donePart.size, resumed.cards.size)
        assertEquals(full.cards.drop(5).map { it.itemId }.toSet(), resumed.cards.map { it.itemId }.toSet())
    }

    /**
     * Ce que la journée a déjà coûté se déduit phase par phase, et non du seul total : les parts
     * de vérification et de découverte se recalculent sinon sur un budget regonflé, et la journée
     * en joue plus que ce que ses parts prévoyaient.
     */
    @Test
    fun `a phase resumed mid-day keeps its share of the day, not of what is left`() {
        val claims = (1..600).map { ClaimedCharacter(ref(it), Claim.RECOGNISED, now.minus(1, ChronoUnit.DAYS)) }
        val full = planner.plan(input(claims = claims))
        val doneVerifications = full.cards.filter { it.phase == Phase.VERIFICATION }.take(4)

        val resumed = planner.plan(
            input(
                claims = claims.filterNot { claim -> doneVerifications.any { it.itemId == claim.ref.id } },
                playedToday = doneVerifications.map {
                    played(it.itemId, skill = Skill.RECOGNITION, phase = Phase.VERIFICATION)
                }
            )
        )

        assertEquals(
            full.countIn(Phase.VERIFICATION) - doneVerifications.size,
            resumed.countIn(Phase.VERIFICATION)
        )
    }

    /**
     * La journée n'a qu'une séance : la quitter et y revenir doit rendre exactement ce qu'il en
     * restait, dans le même ordre.
     *
     * Le symptôme : les cartes de caractère « se déplaçaient » d'une reprise à l'autre. Chaque
     * relance recomposait la séance à partir du seul reste, or l'entrelacement des découvertes
     * comme celui des vérifications et des révisions repart de son premier tour — la file la
     * moins avancée d'abord. Un caractère et un mot échangeaient donc leurs places, et une carte
     * annoncée pour tout de suite se retrouvait plus loin dans la file.
     */
    @Test
    fun `resuming the day hands back the rest of the session in the same order`() {
        val states = (1..40).map { dueState(it, stability = it * .3) } +
            (1..10).map { dueWordState(it + 50) } +
            (1..10).map { dueState(it + 60, skill = Skill.TONE, stability = 3.0) }
        val claims = (1..8).map { ClaimedCharacter(ref(it + 80), Claim.RECOGNISED, now.minus(1, ChronoUnit.HOURS)) }
        val newChars = (1..5).map { ref(it + 100, strokes = 9) }
        val newWords = (1..5).map { word(it + 200) }

        fun sessionAfter(done: List<Card>) = planner.plan(
            input(
                states = states,
                claims = claims.filterNot { claim -> done.any { it.itemId == claim.ref.id } },
                neverSeen = newChars.filterNot { candidate -> done.any { it.itemId == candidate.id } },
                neverSeenWords = newWords.filterNot { candidate -> done.any { it.itemId == candidate.id } },
                newWordsPerDay = 5,
                introducedToday = done.count { it.phase == Phase.DISCOVERY && it.itemType == ItemType.CHARACTER },
                introducedWordsToday = done.count { it.phase == Phase.DISCOVERY && it.itemType == ItemType.WORD },
                playedToday = done.map {
                    played(
                        it.itemId, skill = it.skill, phase = it.phase, itemType = it.itemType,
                        size = if (it.itemType == ItemType.WORD) 2 else 9
                    )
                }
            )
        )

        val full = sessionAfter(emptyList())
        assertTrue("séance trop courte pour le test : ${full.cards.size}", full.cards.size > 12)
        for (stop in listOf(1, 3, 6, 10)) {
            assertEquals(
                "reprise après $stop carte(s)",
                full.cards.drop(stop),
                sessionAfter(full.cards.take(stop)).cards
            )
        }
    }

    /**
     * L'heure d'ouverture ne change ni le contenu ni l'ordre de la séance du jour.
     *
     * Le symptôme, constaté à l'usage : quitter la séance et y revenir un peu plus tard décalait
     * la carte qu'on s'attendait à retrouver. La cause n'était pas dans la reprise mais dans
     * l'échéance. FSRS reporte une carte de `n` jours à l'heure près : une carte révisée hier à
     * 21 h redevient due aujourd'hui à 21 h, et la séance, composée sur l'instant, ne la voyait
     * pas le matin. Elle apparaissait en cours de journée et venait se ranger **au milieu** de ce
     * qu'il restait — les révisions sont ordonnées par stabilité, pas par ordre d'arrivée.
     *
     * La journée entière sert donc d'horizon : ce qui est dû aujourd'hui est dans la séance dès
     * la première ouverture, à quelque heure qu'on l'ouvre.
     */
    @Test
    fun `a card falling due tonight is already in this morning's session`() {
        val tonight = dueState(1, stability = 1.0).copy(dueAt = now.plus(13, ChronoUnit.HOURS))
        val states = listOf(tonight) + (2..20).map { dueState(it, stability = it * .5) }

        fun sessionAfter(done: List<Card>, at: Instant) = planner.plan(
            input(
                states = states,
                playedToday = done.map { played(it.itemId, skill = it.skill, phase = it.phase) },
                dayEnd = endOfDay
            ).copy(now = at)
        )

        val morning = sessionAfter(emptyList(), now)
        assertTrue(
            "la carte due ce soir doit déjà être dans la séance du matin",
            morning.cards.any { it.itemId == tonight.itemId }
        )
        assertEquals(
            "reprise le soir : le reste de la séance, dans le même ordre",
            morning.cards.drop(4),
            sessionAfter(morning.cards.take(4), now.plus(14, ChronoUnit.HOURS)).cards
        )
    }

    /**
     * Un caractère que le standard ne fait que lire s'apprend sans tracé.
     *
     * C'est le cœur du changement : jusqu'ici toute découverte de caractère était une carte
     * d'écriture, y compris pour les 151 caractères du HSK 1 dont le standard ne demande jamais
     * le tracé.
     */
    @Test
    fun `a character the standard only reads is discovered by recognition`() {
        val plan = planner.plan(
            input(
                neverSeen = listOf(ref(1, writeLevel = null), ref(2, writeLevel = 2)),
                goalLevel = 2,
                newCharsPerDay = 2
            )
        )
        val discovery = plan.cards.filter { it.phase == Phase.DISCOVERY }
            .associate { it.itemId to it.skill }
        assertEquals(Skill.RECOGNITION, discovery["char-1"])
        assertEquals(Skill.WRITING, discovery["char-2"])
    }

    /** Et l'exigence se lit jusqu'à l'objectif : viser le HSK 1 ne fait rien tracer du tout. */
    @Test
    fun `a lower goal turns a future writing demand back into plain reading`() {
        val plan = planner.plan(
            input(neverSeen = listOf(ref(2, writeLevel = 2)), goalLevel = 1, newCharsPerDay = 1)
        )
        assertEquals(
            listOf(Skill.RECOGNITION),
            plan.cards.filter { it.phase == Phase.DISCOVERY }.map { it.skill }
        )
    }

    /**
     * Une découverte sans tracé coûte moins cher, et la séance doit le savoir : la facturer au
     * prix d'un tracé aurait rendu une séance deux fois plus courte que le budget demandé.
     */
    @Test
    fun `discovering without tracing costs less than discovering a stroke order`() {
        val reading = planner.plan(
            input(neverSeen = listOf(ref(1, strokes = 12, writeLevel = null)), newCharsPerDay = 1)
        )
        val tracing = planner.plan(
            input(neverSeen = listOf(ref(1, strokes = 12, writeLevel = 1)), newCharsPerDay = 1)
        )
        assertEquals(
            CardCost.RECOGNITION_DISCOVERY,
            reading.cards.single { it.phase == Phase.DISCOVERY }.estimatedSeconds
        )
        // Chacune garde son « Retrouver », au même prix : seule la découverte diffère.
        assertEquals(CardCost.RECOGNITION_DISCOVERY + CardCost.RECOGNITION, reading.estimatedSeconds)
        assertTrue(tracing.estimatedSeconds > reading.estimatedSeconds)
    }

    /** Un mot dont les caractères ne se tracent pas tous se reconnaît, il ne se produit pas. */
    @Test
    fun `a word whose characters are not all handwritten is discovered by recognition`() {
        val plan = planner.plan(
            input(
                neverSeenWords = listOf(word(1), word(2, written = false)),
                newCharsPerDay = 0,
                newWordsPerDay = 2
            )
        )
        val discovery = plan.cards.filter { it.phase == Phase.DISCOVERY }
            .associate { it.itemId to it.skill }
        assertEquals(Skill.WORD_PRODUCTION, discovery["vocab-1"])
        assertEquals(Skill.RECOGNITION, discovery["vocab-2"])
    }

    /**
     * Et la reprise du jour reste exacte sur un vivier mêlé : le prix d'une carte déjà jouée se
     * reconstruit sur sa compétence autant que sur sa nature, sans quoi la séance se rallongerait
     * à chaque interruption dès qu'elle contient une découverte sans tracé.
     */
    @Test
    fun `resuming a day of mixed discoveries hands back the same order`() {
        val newChars = listOf(
            ref(101, strokes = 9, writeLevel = 1), ref(102, strokes = 7, writeLevel = null),
            ref(103, strokes = 11, writeLevel = 1), ref(104, strokes = 5, writeLevel = null)
        )
        fun sessionAfter(done: List<Card>) = planner.plan(
            input(
                states = (1..20).map { dueState(it, stability = it * .3) },
                neverSeen = newChars.filterNot { c -> done.any { it.itemId == c.id } },
                newCharsPerDay = 4,
                introducedToday = done.count { it.phase == Phase.DISCOVERY },
                playedToday = done.map {
                    played(
                        it.itemId, skill = it.skill, phase = it.phase, itemType = it.itemType,
                        size = newChars.firstOrNull { c -> c.id == it.itemId }?.strokeCount ?: 6
                    )
                }
            )
        )
        val full = sessionAfter(emptyList())
        assertTrue("séance trop courte : ${full.cards.size}", full.cards.size > 8)
        for (stop in listOf(1, 2, 4)) {
            assertEquals(
                "reprise après $stop carte(s)",
                full.cards.drop(stop),
                sessionAfter(full.cards.take(stop)).cards
            )
        }
    }

    /** Ce qui a été fait ne revient pas, mais reste compté dans le temps déjà passé. */
    @Test
    fun `the seconds already spent today are those of the cards played`() {
        val done = listOf(
            played("char-1", skill = Skill.WRITING, phase = Phase.REVIEW),
            played("char-2", skill = Skill.WRITING, phase = Phase.DISCOVERY, size = 10)
        )
        assertEquals(25 + (20 + 10 * 3), planner.secondsSpentToday(done))
    }

    /** Le budget du jour épuisé, la séance n'a plus rien à proposer — même s'il reste des dus. */
    @Test
    fun `a day worked to its budget proposes nothing more`() {
        val states = (1..200).map { dueState(it) }
        val full = planner.plan(input(states = states))

        val resumed = planner.plan(input(states = states, playedToday = full.cards.map { played(it.itemId) }))

        assertTrue(resumed.cards.isEmpty())
    }

    @Test
    fun `a new character discovered today is charged at its own price`() {
        // Le prix d'une découverte suit le nombre de traits : le budget rendu doit être celui-là,
        // sans quoi la part de découverte du jour se rouvrirait pour un caractère déjà appris.
        val plan = planner.plan(
            input(
                neverSeen = (2..50).map { ref(it, strokes = 20) },
                newCharsPerDay = 5,
                introducedToday = 1,
                playedToday = listOf(
                    played("char-1", phase = Phase.DISCOVERY, size = 20)
                )
            )
        )
        // 15 min → 315 s de découverte, moins les 75 s d'un caractère de vingt traits : il en
        // reste de quoi en introduire trois, pas les quatre que le quota autoriserait encore.
        assertEquals(3, plan.countIn(Phase.DISCOVERY))
    }

    @Test
    fun `a character already confirmed is reviewed normally`() {
        val plan = planner.plan(input(states = listOf(dueState(1, Skill.WRITING)), claims = emptyList()))
        assertEquals(1, plan.countIn(Phase.REVIEW))
    }

    @Test
    fun `claims not yet due are left alone`() {
        val claims = (1..20).map {
            ClaimedCharacter(ref(it), Claim.RECOGNISED, now.plus(5, ChronoUnit.DAYS))
        }
        assertEquals(0, planner.plan(input(claims = claims)).countIn(Phase.VERIFICATION))
    }

    @Test
    fun `the session opens on a new character, then mixes discovery and reviews`() {
        val plan = planner.plan(
            input(states = (1..10).map { dueState(it) }, neverSeen = (100..110).map { ref(it) })
        )
        assertEquals(Phase.DISCOVERY, plan.cards.first().phase)
        val firstReview = plan.cards.indexOfFirst { it.phase == Phase.REVIEW }
        val lastDiscovery = plan.cards.indexOfLast { it.phase == Phase.DISCOVERY }
        assertTrue("la découverte doit se mêler aux révisions", firstReview < lastDiscovery)
        assertTrue(
            "deux nouveautés ne doivent pas se suivre",
            plan.cards.zipWithNext().none { (a, b) -> a.phase == Phase.DISCOVERY && b.phase == Phase.DISCOVERY }
        )
    }

    @Test
    fun `the most fragile characters are reviewed first`() {
        val states = listOf(
            dueState(1, stability = 30.0),
            dueState(2, stability = 1.0),
            dueState(3, stability = 10.0)
        )
        val reviews = planner.plan(input(states = states)).cards.filter { it.phase == Phase.REVIEW }
        assertEquals(listOf("char-2", "char-3", "char-1"), reviews.map { it.itemId })
    }

    @Test
    fun `only a solid meaning is reviewed in pairs`() {
        val states = listOf(
            dueState(1, Skill.RECOGNITION, stability = 30.0),
            dueState(2, Skill.RECOGNITION, stability = 10.0),
            dueState(3, Skill.WRITING, stability = 30.0),
            dueState(4, Skill.TONE, stability = 30.0)
        )
        val daily = planner.plan(input(states = states)).cards.filter { it.phase == Phase.REVIEW }
        val free = planner.freeReview(input(states = states)).cards
        for (cards in listOf(daily, free)) {
            assertEquals(4, cards.size)
            assertEquals(listOf("char-1" to Skill.RECOGNITION), cards.filter { it.pairs }.map { it.itemId to it.skill })
        }
    }

    @Test
    fun `failed pairs come back as a plain meaning`() {
        val pairs = Card("char-1", ItemType.CHARACTER, Skill.RECOGNITION, Phase.REVIEW, 8, pairs = true)
        val plan = SessionPlan(listOf(pairs) + tenReviews().cards)
        val back = planner.requeueFailed(plan, pairs, at = 0).cards.single { it.phase == Phase.RECOVERY }
        assertEquals("char-1", back.itemId)
        assertEquals(Skill.RECOGNITION, back.skill)
        assertFalse(back.pairs)
        assertFalse(back.choices)
        assertFalse(back.asksRecall)
    }

    @Test
    fun `writing costs more budget than recognition`() {
        val writing = planner.plan(input(states = (1..100).map { dueState(it, Skill.WRITING) }))
        val recognition = planner.plan(input(states = (1..100).map { dueState(it, Skill.RECOGNITION) }))
        assertTrue(
            "une carte d'écriture doit peser plus lourd qu'une reconnaissance",
            recognition.countIn(Phase.REVIEW) > writing.countIn(Phase.REVIEW)
        )
    }

    /** Dix révisions d'écriture posées à la main, pour suivre une carte ratée à la trace. */
    private fun tenReviews() = SessionPlan(
        (1..10).map { Card("char-$it", ItemType.CHARACTER, Skill.WRITING, Phase.REVIEW, 25) }
    )

    @Test
    fun `a failed card comes back a few cards later`() {
        val plan = tenReviews()
        val requeued = planner.requeueFailed(plan, plan.cards[2], at = 2)

        val back = requeued.cards[2 + DailySessionPlanner.RECOVERY_GAP]
        assertEquals("char-3", back.itemId)
        assertEquals(Phase.RECOVERY, back.phase)
        assertEquals(1, back.retry)
        // La reprise s'intercale : le reste de la séance ne bouge pas.
        assertEquals(plan.cards, requeued.cards.filterNot { it.phase == Phase.RECOVERY })
    }

    @Test
    fun `a card failed near the end comes back last`() {
        val plan = tenReviews()
        val requeued = planner.requeueFailed(plan, plan.cards[8], at = 8)
        assertEquals(Phase.RECOVERY, requeued.cards.last().phase)
        assertEquals("char-9", requeued.cards.last().itemId)
    }

    @Test
    fun `a failed card comes back twice at most`() {
        var plan = tenReviews()
        var at = 0
        repeat(DailySessionPlanner.MAX_RECOVERIES) {
            plan = planner.requeueFailed(plan, plan.cards[at], at)
            at = plan.cards.indexOfLast { it.itemId == "char-1" }
        }
        val last = plan.cards[at]
        assertEquals(DailySessionPlanner.MAX_RECOVERIES, last.retry)
        assertEquals(DailySessionPlanner.MAX_RECOVERIES, plan.countIn(Phase.RECOVERY))
        // Ratée une fois de plus, elle attend demain.
        assertEquals(plan.cards, planner.requeueFailed(plan, last, at).cards)
    }

    /** Quitter avant la reprise : la journée recomposée la remet là où la séance l'attendait. */
    @Test
    fun `a recovery owed when leaving waits at the same place`() {
        val states = (1..10).map { dueState(it) }
        val plan = planner.plan(input(states = states, newCharsPerDay = 0))
        val first = plan.cards.first()
        val requeued = planner.requeueFailed(plan, first, at = 0)

        val missed = PlayedCard(first.itemId, first.itemType, first.skill, first.phase, failed = true)
        val reopened = planner.plan(input(states = states, newCharsPerDay = 0, playedToday = listOf(missed)))

        assertEquals(requeued.cards.drop(1), reopened.cards)
    }

    @Test
    fun `a missed recovery is owed once more`() {
        val states = (1..10).map { dueState(it) }
        val missed = listOf(Phase.REVIEW, Phase.RECOVERY).map {
            PlayedCard("char-1", ItemType.CHARACTER, Skill.WRITING, it, failed = true)
        }
        val reopened = planner.plan(input(states = states, newCharsPerDay = 0, playedToday = missed))

        val back = reopened.cards.single { it.itemId == "char-1" }
        assertEquals(Phase.RECOVERY, back.phase)
        assertEquals(2, back.retry)
        // Ratée au rang 1 de la journée, elle revient au rang 1 + 4, compté depuis le début de la
        // journée : deux réponses sont déjà données.
        assertEquals(1 + DailySessionPlanner.RECOVERY_GAP - missed.size, reopened.cards.indexOf(back))
    }

    @Test
    fun `a card missed three times waits for tomorrow`() {
        val states = (1..10).map { dueState(it) }
        val missed = listOf(Phase.REVIEW, Phase.RECOVERY, Phase.RECOVERY).map {
            PlayedCard("char-1", ItemType.CHARACTER, Skill.WRITING, it, failed = true)
        }
        val reopened = planner.plan(input(states = states, newCharsPerDay = 0, playedToday = missed))
        assertTrue(reopened.cards.none { it.itemId == "char-1" })
    }

    @Test
    fun `unused budget from one phase is spent on reviews rather than wasted`() {
        // Rien à découvrir ni à vérifier : tout le temps doit aller aux révisions.
        val plan = planner.plan(input(states = (1..100).map { dueState(it) }))
        assertTrue(plan.estimatedSeconds > budget * 0.8)
    }

    /**
     * Une carte ratée revient en plus de ce qui était prévu : jouer son rattrapage ne doit pas
     * retirer à la journée une révision qu'elle comptait faire.
     */
    @Test
    fun `a played recovery does not evict a planned review`() {
        val states = (1..40).map { dueState(it) }
        val failed = PlayedCard("char-1", ItemType.CHARACTER, Skill.WRITING, Phase.REVIEW, failed = true)
        val recovered = PlayedCard("char-1", ItemType.CHARACTER, Skill.WRITING, Phase.RECOVERY, failed = false)

        val before = planner.plan(input(states = states, newCharsPerDay = 0, playedToday = listOf(failed)))
        val after = planner.plan(input(states = states, newCharsPerDay = 0, playedToday = listOf(failed, recovered)))

        assertEquals(
            before.cards.filter { it.phase == Phase.REVIEW }.map { it.itemId },
            after.cards.filter { it.phase == Phase.REVIEW }.map { it.itemId }
        )
    }

    /** Le rattrapage d'une découverte coûte une découverte, qu'il reste à faire ou qu'il soit fait. */
    @Test
    fun `the day keeps its length once a discovery recovery is played`() {
        val discovered = PlayedCard("char-1", ItemType.CHARACTER, Skill.WRITING, Phase.DISCOVERY, size = 6, failed = true)
        val recovered = PlayedCard("char-1", ItemType.CHARACTER, Skill.WRITING, Phase.RECOVERY, size = 0)

        val owed = planner.composeDay(input(newCharsPerDay = 1, introducedToday = 1, playedToday = listOf(discovered)), 1)
        val done = planner.composeDay(
            input(newCharsPerDay = 1, introducedToday = 1, playedToday = listOf(discovered, recovered)), 1
        )

        assertEquals(owed.spentSeconds + owed.plan.estimatedSeconds, done.spentSeconds + done.plan.estimatedSeconds)
    }

    /** Une nouveauté se retrouve trois cartes après sa découverte, dans la compétence découverte. */
    @Test
    fun `a new character is retrieved three cards after its discovery`() {
        val plan = planner.plan(input(states = (1..8).map { dueState(it) }, neverSeen = listOf(ref(100)), newCharsPerDay = 1))

        val discovery = plan.cards.indexOfFirst { it.phase == Phase.DISCOVERY }
        val recall = plan.cards.indexOfFirst { it.phase == Phase.RECALL }
        assertTrue(discovery >= 0 && recall >= 0)
        assertEquals(minOf(discovery + DailySessionPlanner.RECALL_GAP, plan.cards.lastIndex), recall)
        assertEquals("char-100", plan.cards[recall].itemId)
        assertEquals(plan.cards[discovery].skill, plan.cards[recall].skill)
        assertEquals(CardCost.RECOGNITION, plan.cards[recall].estimatedSeconds)
        assertEquals(1, plan.countIn(Phase.RECALL))
    }

    /** Caractères et mots se retrouvent ; une phrase non, elle a déjà ses propres exercices. */
    @Test
    fun `sentences are not retrieved, characters and words are`() {
        val plan = planner.plan(
            input(
                neverSeen = (1..50).map { ref(it) },
                neverSeenWords = (1..50).map { word(it) },
                neverSeenSentences = (1..50).map { sentence(it) },
                newCharsPerDay = 2, newWordsPerDay = 2, newSentencesPerDay = 2,
                budgetSeconds = 45 * 60
            )
        )
        val discovered = plan.cards.filter { it.phase == Phase.DISCOVERY }
        val recalls = plan.cards.filter { it.phase == Phase.RECALL }

        assertTrue(discovered.any { it.itemType == ItemType.SENTENCE })
        assertTrue(recalls.none { it.itemType == ItemType.SENTENCE })
        assertEquals(4, recalls.size)
        assertEquals(
            discovered.filter { it.itemType != ItemType.SENTENCE }.map { it.itemId to it.skill }.toSet(),
            recalls.map { it.itemId to it.skill }.toSet()
        )
    }

    /** Reprendre après la découverte retrouve le « Retrouver » à la place qu'il avait le matin. */
    @Test
    fun `resuming after a discovery keeps its recall in place`() {
        fun sessionAfter(done: List<Card>) = planner.plan(
            input(
                states = (1..8).map { dueState(it) },
                neverSeen = listOf(ref(100)).filterNot { candidate -> done.any { it.itemId == candidate.id } },
                newCharsPerDay = 1,
                introducedToday = done.count { it.phase == Phase.DISCOVERY },
                playedToday = done.map { played(it.itemId, skill = it.skill, phase = it.phase, itemType = it.itemType) }
            )
        )
        val full = sessionAfter(emptyList())
        val discovery = full.cards.indexOfFirst { it.phase == Phase.DISCOVERY }
        assertTrue(discovery >= 0)
        assertEquals(1, full.countIn(Phase.RECALL))

        for (stop in discovery + 1..full.cards.lastIndex) {
            assertEquals("reprise après $stop carte(s)", full.cards.drop(stop), sessionAfter(full.cards.take(stop)).cards)
        }
    }

    /** Un « Retrouver » joué ne revient pas. */
    @Test
    fun `a recall already played is not asked again`() {
        val plan = planner.plan(
            input(
                states = (1..8).map { dueState(it) },
                newCharsPerDay = 1,
                introducedToday = 1,
                playedToday = listOf(played("char-100", phase = Phase.DISCOVERY), played("char-100", phase = Phase.RECALL))
            )
        )

        assertEquals(0, plan.countIn(Phase.RECALL))
    }

    /** L'état provisoire laissé par une découverte n'en fait pas une révision le jour même. */
    @Test
    fun `a discovered item is not reviewed the same day`() {
        val plan = planner.plan(
            input(
                states = (1..8).map { dueState(it) } + LearningState("char-100", Skill.WRITING, dueAt = now),
                newCharsPerDay = 1,
                introducedToday = 1,
                playedToday = listOf(played("char-100", phase = Phase.DISCOVERY))
            )
        )

        assertEquals(listOf(Phase.RECALL), plan.cards.filter { it.itemId == "char-100" }.map { it.phase })
    }

    /** Le rattrapage d'une découverte ratée, d'avant la refonte, ne tient pas lieu de « Retrouver ». */
    @Test
    fun `a recall stays owed after a recovery of its discovery`() {
        val plan = planner.plan(
            input(
                states = (1..8).map { dueState(it) },
                newCharsPerDay = 1,
                introducedToday = 1,
                playedToday = listOf(
                    PlayedCard("char-100", ItemType.CHARACTER, Skill.WRITING, Phase.DISCOVERY, size = 6, failed = true),
                    played("char-100", phase = Phase.RECOVERY, size = 0)
                )
            )
        )

        assertEquals(listOf("char-100"), plan.cards.filter { it.phase == Phase.RECALL }.map { it.itemId })
        assertEquals(0, plan.countIn(Phase.RECOVERY))
    }

    /** Un « Retrouver » raté revient sous la même forme et au même prix, en séance comme à la reprise. */
    @Test
    fun `a failed recall comes back as a recall`() {
        val recall = Card("char-100", ItemType.CHARACTER, Skill.WRITING, Phase.RECALL, CardCost.RECOGNITION)
        val requeued = planner.requeueFailed(SessionPlan(listOf(recall) + tenReviews().cards), recall, at = 0)
            .cards.single { it.phase == Phase.RECOVERY }
        assertTrue(requeued.asksRecall)
        assertEquals(CardCost.RECOGNITION, requeued.estimatedSeconds)
        assertEquals(1, requeued.retry)

        val resumed = planner.plan(
            input(
                states = (1..8).map { dueState(it) },
                newCharsPerDay = 1,
                introducedToday = 1,
                playedToday = listOf(
                    played("char-100", phase = Phase.DISCOVERY),
                    PlayedCard("char-100", ItemType.CHARACTER, Skill.WRITING, Phase.RECALL, size = 6, failed = true)
                )
            )
        )
        val recovery = resumed.cards.single { it.phase == Phase.RECOVERY }
        assertTrue(recovery.asksRecall)
        assertEquals(CardCost.RECOGNITION, recovery.estimatedSeconds)
        assertEquals(0, resumed.countIn(Phase.RECALL))
    }

    /** Les « Retrouver » sont du temps prévu : ils se prennent sur les révisions, pas en plus. */
    @Test
    fun `the recalls of the day fit in its budget`() {
        val plan = planner.plan(input(states = (1..30).map { dueState(it) }, neverSeen = (100..120).map { ref(it) }))

        val discovered = plan.cards.count { it.phase == Phase.DISCOVERY && it.itemType != ItemType.SENTENCE }
        assertTrue(discovered > 0)
        assertEquals(discovered, plan.countIn(Phase.RECALL))
        assertTrue("${plan.estimatedSeconds} s pour $budget s", plan.estimatedSeconds <= budget)
    }

    /** Une nouveauté compte une fois, découverte ou non, tant qu'elle n'est pas retrouvée. */
    @Test
    fun `a new item counts once until it is retrieved`() {
        val discovery = Card("char-100", ItemType.CHARACTER, Skill.WRITING, Phase.DISCOVERY, 38)
        val recall = Card("char-100", ItemType.CHARACTER, Skill.WRITING, Phase.RECALL, CardCost.RECOGNITION)

        assertEquals(1, SessionPlan(listOf(discovery, recall)).newItemCount)
        assertEquals(1, SessionPlan(listOf(recall)).newItemCount)
        assertEquals(0, tenReviews().newItemCount)
    }

    /** Un « Retrouver » ne rejoint jamais le bloc au clavier : il passe avant, quitte à venir plus tôt. */
    @Test
    fun `a recall comes before the keyboard block`() {
        val plan = planner.plan(
            input(
                states = (1..5).map { dueState(it) } + (1..5).map { dueSentenceState(it) },
                neverSeen = (1..10).map { ref(it) },
                neverSeenSentences = (1..10).map { sentence(it) },
                claims = listOf(ClaimedCharacter(ref(1), Claim.RECOGNISED, now.minus(1, ChronoUnit.HOURS))),
                newCharsPerDay = 2, newSentencesPerDay = 2,
                budgetSeconds = 45 * 60
            )
        )
        val firstCloze = plan.cards.indexOfFirst { it.skill == Skill.CLOZE }
        val discovered = plan.cards.count { it.phase == Phase.DISCOVERY && it.itemType != ItemType.SENTENCE }

        assertTrue(firstCloze >= 0 && discovered > 0)
        assertEquals(discovered, plan.countIn(Phase.RECALL))
        assertTrue(plan.cards.indexOfLast { it.phase == Phase.RECALL } < firstCloze)
    }
}
