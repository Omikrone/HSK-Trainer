package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.temporal.ChronoUnit

class DailySessionPlannerTest {

    private val now: Instant = Instant.parse("2027-03-01T08:00:00Z")

    /** La fin de la journée dont [now] est le matin : l'horizon sur lequel la séance se compose. */
    private val endOfDay: Instant = Instant.parse("2027-03-01T23:59:59Z")
    private val budget = 15 * 60
    private val planner = DailySessionPlanner()

    /**
     * Un caractère candidat. `writeLevel` vaut son niveau par défaut : le standard en demande donc
     * le tracé, ce qui est le cas ordinaire à partir du HSK 3 — et ce qu'était tout caractère
     * avant que l'application ne distingue les deux listes officielles.
     */
    private fun ref(index: Int, level: Int = 1, strokes: Int = 6, writeLevel: Int? = level) =
        CharacterRef(
            id = "char-$index", level = level, writeLevel = writeLevel, introOrder = index,
            strokeCount = strokes
        )

    private fun word(index: Int, level: Int = 1, chars: Int = 2, written: Boolean = true) =
        WordRef(id = "vocab-$index", level = level, charCount = chars, written = written)

    private fun sentence(index: Int, level: Int = 1) =
        SentenceRef(id = "sent-$index", level = level)

    private fun input(
        states: List<LearningState> = emptyList(),
        claims: List<ClaimedCharacter> = emptyList(),
        neverSeen: List<CharacterRef> = emptyList(),
        neverSeenWords: List<WordRef> = emptyList(),
        neverSeenSentences: List<SentenceRef> = emptyList(),
        introducedToday: Int = 0,
        introducedWordsToday: Int = 0,
        introducedSentencesToday: Int = 0,
        newCharsPerDay: Int = 5,
        newWordsPerDay: Int = 0,
        newSentencesPerDay: Int = 0,
        targetLevel: Int = 3,
        goalLevel: Int = LevelProgression.LAST_LEVEL,
        budgetSeconds: Int = budget,
        playedToday: List<PlayedCard> = emptyList(),
        practicedToday: Map<Pair<String, Skill>, Int> = emptyMap(),
        teachingSizes: Map<String, Int> = emptyMap(),
        dayEnd: Instant = endOfDay
    ) = PlannerInput(
        now = now, dayEnd = dayEnd, budgetSeconds = budgetSeconds, newCharsPerDay = newCharsPerDay,
        newWordsPerDay = newWordsPerDay, newSentencesPerDay = newSentencesPerDay,
        targetLevel = targetLevel, goalLevel = goalLevel,
        states = states, unverifiedClaims = claims, neverSeen = neverSeen,
        neverSeenWords = neverSeenWords, neverSeenSentences = neverSeenSentences,
        introducedToday = introducedToday, introducedWordsToday = introducedWordsToday,
        introducedSentencesToday = introducedSentencesToday,
        playedToday = playedToday,
        practicedToday = practicedToday,
        teachingSizes = teachingSizes
    )

    /** Une carte déjà jouée aujourd'hui : par défaut la révision d'un caractère. */
    private fun played(
        id: String,
        skill: Skill = Skill.WRITING,
        phase: Phase = Phase.REVIEW,
        itemType: ItemType = ItemType.CHARACTER,
        size: Int = 6
    ) = PlayedCard(itemId = id, itemType = itemType, skill = skill, phase = phase, size = size)

    private fun dueSentenceState(index: Int, stability: Double = 2.0, level: Int = 1) =
        LearningState(
            itemId = "sent-$index", skill = Skill.CLOZE, itemType = ItemType.SENTENCE,
            level = level, stabilityDays = stability,
            dueAt = now.minus(1, ChronoUnit.HOURS), lastReviewAt = now.minus(3, ChronoUnit.DAYS)
        )

    private fun dueWordState(index: Int, stability: Double = 2.0, level: Int = 1) =
        LearningState(
            itemId = "vocab-$index", skill = Skill.WORD_PRODUCTION, itemType = ItemType.WORD,
            level = level, stabilityDays = stability,
            dueAt = now.minus(1, ChronoUnit.HOURS), lastReviewAt = now.minus(3, ChronoUnit.DAYS)
        )

    /**
     * Un état qui rechute encore : plusieurs oublis, et une stabilité retombée sous le seuil de
     * validation. C'est la conjonction des deux qui compte — voir [LearningState.resists].
     */
    private fun resistingState(
        index: Int,
        skill: Skill = Skill.WRITING,
        lapses: Int = LearningState.LAPSES_BEFORE_RETEACHING,
        stability: Double = .4,
        itemType: ItemType = ItemType.CHARACTER
    ) = LearningState(
        itemId = if (itemType == ItemType.WORD) "vocab-$index" else "char-$index",
        skill = skill, itemType = itemType, level = 1, stabilityDays = stability, difficulty = 8.0,
        dueAt = now.minus(1, ChronoUnit.HOURS), lastReviewAt = now.minus(3, ChronoUnit.DAYS),
        lapses = lapses
    )

    private fun dueState(index: Int, skill: Skill = Skill.WRITING, stability: Double = 2.0, level: Int = 1) =
        LearningState(
            itemId = "char-$index", skill = skill, level = level, stabilityDays = stability,
            dueAt = now.minus(1, ChronoUnit.HOURS), lastReviewAt = now.minus(3, ChronoUnit.DAYS)
        )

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
        assertEquals(CardCost.RECOGNITION_DISCOVERY, reading.estimatedSeconds)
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
    fun `discovery comes first while attention is intact`() {
        val plan = planner.plan(
            input(states = (1..10).map { dueState(it) }, neverSeen = (100..110).map { ref(it) })
        )
        val firstReview = plan.cards.indexOfFirst { it.phase == Phase.REVIEW }
        val lastDiscovery = plan.cards.indexOfLast { it.phase == Phase.DISCOVERY }
        assertTrue(lastDiscovery < firstReview)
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
    fun `writing costs more budget than recognition`() {
        val writing = planner.plan(input(states = (1..100).map { dueState(it, Skill.WRITING) }))
        val recognition = planner.plan(input(states = (1..100).map { dueState(it, Skill.RECOGNITION) }))
        assertTrue(
            "une carte d'écriture doit peser plus lourd qu'une reconnaissance",
            recognition.countIn(Phase.REVIEW) > writing.countIn(Phase.REVIEW)
        )
    }

    @Test
    fun `a failed card comes back at the end of the session`() {
        val plan = planner.plan(input(states = (1..5).map { dueState(it) }))
        val failed = plan.cards.first()
        val requeued = planner.requeueFailed(plan, failed)
        assertEquals(Phase.RECOVERY, requeued.cards.last().phase)
        assertEquals(failed.itemId, requeued.cards.last().itemId)
    }

    @Test
    fun `unused budget from one phase is spent on reviews rather than wasted`() {
        // Rien à découvrir ni à vérifier : tout le temps doit aller aux révisions.
        val plan = planner.plan(input(states = (1..100).map { dueState(it) }))
        assertTrue(plan.estimatedSeconds > budget * 0.8)
    }

    @Test
    fun `free review only replays characters already met`() {
        // Le catalogue déborde de nouveautés : la révision libre n'en prend aucune.
        val plan = planner.freeReview(
            input(states = (1..5).map { dueState(it) }, neverSeen = (100..150).map { ref(it) })
        )
        assertTrue(plan.cards.all { it.phase == Phase.PRACTICE })
        assertEquals((1..5).map { "char-$it" }.toSet(), plan.cards.map { it.itemId }.toSet())
    }

    @Test
    fun `free review works every skill, not just handwriting`() {
        // La prononciation et la reconnaissance sont des exercices à part entière : les réserver
        // à la séance du jour laissait la révision libre incapable de travailler ce qui ne se
        // trace pas.
        val states = listOf(Skill.WRITING, Skill.RECOGNITION, Skill.TONE).map { dueState(1, skill = it) }
        val plan = planner.freeReview(input(states = states))
        assertEquals(3, plan.cards.size)
        assertEquals(states.map { it.skill }.toSet(), plan.cards.map { it.skill }.toSet())
    }

    @Test
    fun `free review ends on the cloze cards like the daily session does`() {
        // Un seul basculement de clavier, ici comme dans la séance du jour.
        val plan = planner.freeReview(
            input(states = listOf(dueSentenceState(1), dueState(2), dueWordState(3), dueSentenceState(4)))
        )
        val cloze = plan.cards.map { it.skill == Skill.CLOZE }
        assertEquals(listOf(false, false, true, true), cloze)
    }

    @Test
    fun `free review starts with the characters that resist`() {
        val easy = dueState(1).copy(difficulty = 2.0, stabilityDays = 40.0)
        val hard = dueState(2).copy(difficulty = 9.0, lapses = 4)
        val plan = planner.freeReview(input(states = listOf(easy, hard)))
        assertEquals("char-2", plan.cards.first().itemId)
    }

    @Test
    fun `free review stays inside the session budget`() {
        val plan = planner.freeReview(input(states = (1..500).map { dueState(it) }))
        assertTrue(plan.estimatedSeconds <= budget)
        assertTrue(plan.cards.isNotEmpty())
    }

    /**
     * Quitter la révision libre et y revenir donne la suite, pas le même début. Rien d'autre ne
     * pouvait le dire : elle n'écrit aucun état FSRS, donc ni l'échéance ni la fragilité ne
     * changent, et la séance recomposée était mot pour mot la précédente.
     */
    @Test
    fun `free review resumes where it was left`() {
        val states = (1..5).map { dueState(it) }
        val done = states.take(2).associate { (it.itemId to it.skill) to 1 }
        val plan = planner.freeReview(input(states = states, practicedToday = done))
        // Ce qui n'a pas encore été rejoué aujourd'hui passe devant, quoi qu'en dise la fragilité.
        assertEquals(listOf("char-3", "char-4", "char-5"), plan.cards.take(3).map { it.itemId })
    }

    /**
     * Une carte rejouée ne l'est qu'une fois par tour, mais un tour épuisé en ouvre un autre : la
     * révision libre est ce qui permet de travailler une heure de plus, elle ne peut pas se fermer.
     */
    @Test
    fun `free review opens a new round once everything has been replayed`() {
        val states = (1..5).map { dueState(it) }
        val done = states.associate { (it.itemId to it.skill) to 1 }
        val plan = planner.freeReview(input(states = states, practicedToday = done))
        assertEquals(5, plan.cards.size)
        assertEquals("char-1", plan.cards.first().itemId)
    }

    /**
     * Le tour en cours ne fait pas barrage : ce qu'il ne remplit pas revient au tour suivant. Sans
     * cela, un objet que le catalogue ne sait pas afficher — donc jamais enregistré, donc éternel
     * premier du tour — laisserait une séance d'une seule carte, sautée, et une révision libre
     * définitivement vide.
     */
    @Test
    fun `an unplayable card does not empty the free review`() {
        val states = (1..5).map { dueState(it) }
        val done = states.drop(1).associate { (it.itemId to it.skill) to 1 }
        val plan = planner.freeReview(input(states = states, practicedToday = done))
        assertEquals("char-1", plan.cards.first().itemId)
        assertEquals(5, plan.cards.size)
    }

    /** La séance du jour ne regarde pas ce que la révision libre a rejoué : ce sont deux mondes. */
    @Test
    fun `practice does not remove anything from the daily session`() {
        val states = (1..5).map { dueState(it) }
        val done = states.associate { (it.itemId to it.skill) to 3 }
        val plan = planner.plan(input(states = states, practicedToday = done))
        assertEquals(5, plan.countIn(Phase.REVIEW))
    }

    @Test
    fun `free review ignores due dates, it is not the daily session`() {
        // Rien n'est dû : la séance du jour serait vide, la révision libre non.
        val fresh = (1..5).map {
            dueState(it).copy(dueAt = now.plus(30, ChronoUnit.DAYS), stabilityDays = 60.0)
        }
        assertEquals(0, planner.plan(input(states = fresh)).countIn(Phase.REVIEW))
        assertEquals(5, planner.freeReview(input(states = fresh)).cards.size)
    }

    // --- Vocabulaire -------------------------------------------------------------------

    @Test
    fun `words and characters draw on separate daily quotas`() {
        val plan = planner.plan(
            input(
                neverSeen = (1..50).map { ref(it) },
                neverSeenWords = (1..50).map { word(it) },
                newCharsPerDay = 5,
                newWordsPerDay = 3,
                budgetSeconds = 30 * 60
            )
        )
        val discovery = plan.cards.filter { it.phase == Phase.DISCOVERY }
        assertEquals(5, discovery.count { it.itemType == ItemType.CHARACTER })
        assertEquals(3, discovery.count { it.itemType == ItemType.WORD })
    }

    @Test
    fun `a short session serves both natures instead of starving one`() {
        // Quinze minutes ne suffisent pas à cinq caractères **et** trois mots : les deux files
        // avancent alors de front, au lieu que les caractères, servis les premiers, vident la
        // part de découverte à eux seuls.
        val plan = planner.plan(
            input(
                neverSeen = (1..50).map { ref(it) },
                neverSeenWords = (1..50).map { word(it) },
                newCharsPerDay = 5,
                newWordsPerDay = 3
            )
        )
        val discovery = plan.cards.filter { it.phase == Phase.DISCOVERY }
        assertTrue("des mots doivent passer malgré le budget serré",
            discovery.any { it.itemType == ItemType.WORD })
        assertTrue("des caractères doivent passer malgré le budget serré",
            discovery.any { it.itemType == ItemType.CHARACTER })
        assertTrue(discovery.count { it.itemType == ItemType.CHARACTER } <= 5)
        assertTrue(discovery.count { it.itemType == ItemType.WORD } <= 3)
    }

    @Test
    fun `a large word quota still leaves room for the first new character`() {
        // Le piège du partage au prorata : un caractère contre quinze mots ne laissait aux
        // caractères que 6 % du budget, moins que le coût d'une seule carte.
        val plan = planner.plan(
            input(
                neverSeen = (1..50).map { ref(it) },
                neverSeenWords = (1..50).map { word(it) },
                newCharsPerDay = 1,
                newWordsPerDay = 15
            )
        )
        assertEquals(1, plan.cards.count { it.phase == Phase.DISCOVERY && it.itemType == ItemType.CHARACTER })
    }

    @Test
    fun `the character comes before the word when both are due to be introduced`() {
        val plan = planner.plan(
            input(
                neverSeen = (1..50).map { ref(it) },
                neverSeenWords = (1..50).map { word(it) },
                newCharsPerDay = 2, newWordsPerDay = 2, budgetSeconds = 30 * 60
            )
        )
        val discovery = plan.cards.filter { it.phase == Phase.DISCOVERY }
        assertEquals(ItemType.CHARACTER, discovery.first().itemType)
        assertEquals(
            listOf(ItemType.CHARACTER, ItemType.WORD, ItemType.CHARACTER, ItemType.WORD),
            discovery.map { it.itemType }
        )
    }

    @Test
    fun `a word quota of zero leaves the character quota untouched`() {
        // Le partage du budget de découverte ne doit pas amputer les caractères quand
        // l'utilisateur ne veut pas de vocabulaire.
        val plan = planner.plan(
            input(neverSeen = (1..50).map { ref(it) }, neverSeenWords = (1..50).map { word(it) })
        )
        assertEquals(5, plan.countIn(Phase.DISCOVERY))
        assertTrue(plan.cards.none { it.itemType == ItemType.WORD })
    }

    @Test
    fun `words introduced today do not count twice`() {
        val plan = planner.plan(
            input(
                neverSeenWords = (1..50).map { word(it) },
                newCharsPerDay = 0, newWordsPerDay = 5, introducedWordsToday = 4
            )
        )
        assertEquals(1, plan.countIn(Phase.DISCOVERY))
    }

    @Test
    fun `a backlog of words does not suspend new characters`() {
        // Le piège que le seuil unique tendait : soixante mots dus arrêtaient net les
        // caractères neufs, alors que la dette en caractères était nulle.
        val plan = planner.plan(
            input(
                states = (1..70).map { dueWordState(it) },
                neverSeen = (1..50).map { ref(it) },
                newCharsPerDay = 5
            )
        )
        assertEquals(5, plan.cards.count { it.phase == Phase.DISCOVERY && it.itemType == ItemType.CHARACTER })
    }

    @Test
    fun `a backlog of characters does not suspend new words`() {
        val plan = planner.plan(
            input(
                states = (1..70).map { dueState(it) },
                neverSeenWords = (1..50).map { word(it) },
                newCharsPerDay = 0, newWordsPerDay = 3
            )
        )
        assertEquals(3, plan.cards.count { it.phase == Phase.DISCOVERY && it.itemType == ItemType.WORD })
    }

    @Test
    fun `words above the target level are never introduced`() {
        val plan = planner.plan(
            input(neverSeenWords = (1..50).map { word(it, level = 6) }, newWordsPerDay = 5, targetLevel = 2)
        )
        assertEquals(0, plan.countIn(Phase.DISCOVERY))
    }

    @Test
    fun `a longer word costs more of the discovery budget`() {
        val short = planner.plan(input(neverSeenWords = (1..50).map { word(it, chars = 1) },
            newCharsPerDay = 0, newWordsPerDay = 30))
        val long = planner.plan(input(neverSeenWords = (1..50).map { word(it, chars = 4) },
            newCharsPerDay = 0, newWordsPerDay = 30))
        assertTrue(
            "un mot de quatre caractères doit peser plus lourd qu'un mot d'un seul",
            short.countIn(Phase.DISCOVERY) > long.countIn(Phase.DISCOVERY)
        )
    }

    @Test
    fun `discovering a word is budgeted for more than reviewing it`() {
        // La découverte d'un mot se joue en deux temps — on repasse sur chaque case, puis on
        // écrit le mot de mémoire —, sa révision en un seul. Facturée au prix de la révision,
        // elle faisait déborder la séance de la durée du repassage de tous les mots du jour.
        val discovery = planner.plan(
            input(neverSeenWords = listOf(word(1)), newCharsPerDay = 0, newWordsPerDay = 1)
        ).cards.single { it.phase == Phase.DISCOVERY }
        val review = planner.plan(input(states = listOf(dueWordState(1))))
            .cards.single { it.phase == Phase.REVIEW }
        assertTrue(
            "découverte ${discovery.estimatedSeconds}s, révision ${review.estimatedSeconds}s",
            discovery.estimatedSeconds > review.estimatedSeconds
        )
    }

    @Test
    fun `a due word is reviewed as a word production card`() {
        val plan = planner.plan(input(states = listOf(dueWordState(1))))
        val review = plan.cards.single { it.phase == Phase.REVIEW }
        assertEquals(ItemType.WORD, review.itemType)
        assertEquals(Skill.WORD_PRODUCTION, review.skill)
    }

    @Test
    fun `free review replays a word with its own skill`() {
        val plan = planner.freeReview(input(states = listOf(dueWordState(1), dueState(2))))
        assertEquals(Skill.WORD_PRODUCTION, plan.cards.single { it.itemType == ItemType.WORD }.skill)
        assertEquals(Skill.WRITING, plan.cards.single { it.itemType == ItemType.CHARACTER }.skill)
    }

    // --- Phrases à trou ---------------------------------------------------------------

    @Test
    fun `sentences draw on a third quota of their own`() {
        val plan = planner.plan(
            input(
                neverSeen = (1..50).map { ref(it) },
                neverSeenWords = (1..50).map { word(it) },
                neverSeenSentences = (1..50).map { sentence(it) },
                newCharsPerDay = 2, newWordsPerDay = 2, newSentencesPerDay = 2,
                budgetSeconds = 45 * 60
            )
        )
        val discovery = plan.cards.filter { it.phase == Phase.DISCOVERY }
        assertEquals(2, discovery.count { it.itemType == ItemType.CHARACTER })
        assertEquals(2, discovery.count { it.itemType == ItemType.WORD })
        assertEquals(2, discovery.count { it.itemType == ItemType.SENTENCE })
    }

    @Test
    fun `every cloze card lands after everything that is handwritten`() {
        // Android ne permet pas de changer d'IME par programme : un seul basculement de clavier
        // par séance, à un moment prévisible.
        val plan = planner.plan(
            input(
                states = (1..5).map { dueState(it) } + (1..5).map { dueSentenceState(it) },
                neverSeen = (1..10).map { ref(it) },
                neverSeenSentences = (1..10).map { sentence(it) },
                claims = listOf(ClaimedCharacter(ref(1), Claim.RECOGNISED, now.minus(1, ChronoUnit.HOURS))),
                newCharsPerDay = 2, newSentencesPerDay = 2, budgetSeconds = 45 * 60
            )
        )
        val kinds = plan.cards.map { it.skill == Skill.CLOZE }
        assertTrue("il y a des cartes des deux sortes", kinds.contains(true) && kinds.contains(false))
        assertEquals(
            "les cartes au clavier doivent former un seul bloc, à la fin",
            kinds.sortedBy { it }, kinds
        )
    }

    @Test
    fun `a backlog of sentences does not suspend new characters`() {
        val plan = planner.plan(
            input(
                states = (1..70).map { dueSentenceState(it) },
                neverSeen = (1..50).map { ref(it) },
                newCharsPerDay = 5
            )
        )
        assertEquals(5, plan.cards.count { it.phase == Phase.DISCOVERY && it.itemType == ItemType.CHARACTER })
    }

    @Test
    fun `sentences introduced today do not count twice`() {
        val plan = planner.plan(
            input(
                neverSeenSentences = (1..50).map { sentence(it) },
                newCharsPerDay = 0, newSentencesPerDay = 4, introducedSentencesToday = 3
            )
        )
        assertEquals(1, plan.countIn(Phase.DISCOVERY))
    }

    @Test
    fun `sentences above the target level are never introduced`() {
        val plan = planner.plan(
            input(
                neverSeenSentences = (1..50).map { sentence(it, level = 6) },
                newCharsPerDay = 0, newSentencesPerDay = 5, targetLevel = 2
            )
        )
        assertEquals(0, plan.countIn(Phase.DISCOVERY))
    }

    @Test
    fun `free review replays a sentence as a cloze`() {
        val plan = planner.freeReview(input(states = listOf(dueSentenceState(1))))
        assertEquals(Skill.CLOZE, plan.cards.single().skill)
    }

    @Test
    fun `the session still fits its budget when words are mixed in`() {
        val plan = planner.plan(
            input(
                states = (1..40).map { dueState(it) } + (1..40).map { dueWordState(it) },
                neverSeen = (1..50).map { ref(it) },
                neverSeenWords = (1..50).map { word(it) },
                newCharsPerDay = 5, newWordsPerDay = 5
            )
        )
        assertTrue("${plan.estimatedSeconds}s pour un budget de ${budget}s", plan.estimatedSeconds <= budget)
    }

    /**
     * Le prix d'une découverte d'un caractère de six traits. Écrit en clair plutôt que lu dans la
     * table des coûts : c'est justement l'accord entre les deux que ces tests vérifient.
     */
    private val teachingCost = 38

    @Test
    fun `what keeps lapsing is taught again instead of retested`() {
        val plan = planner.plan(
            input(states = listOf(resistingState(1)), teachingSizes = mapOf("char-1" to 6))
        )
        val card = plan.cards.single { it.itemId == "char-1" }
        assertEquals(Phase.RELEARNING, card.phase)
        assertEquals(teachingCost, card.estimatedSeconds)
    }

    /** Ré-enseigné une fois, plus révisé : la même carte deux fois serait le même exercice. */
    @Test
    fun `a re-taught item is not also queued as a review`() {
        val plan = planner.plan(
            input(states = listOf(resistingState(1)), teachingSizes = mapOf("char-1" to 6))
        )
        assertEquals(1, plan.cards.count { it.itemId == "char-1" })
        assertEquals(0, plan.countIn(Phase.REVIEW))
    }

    /**
     * Les rechutes seules ne suffisent pas : un caractère qui a beaucoup souffert mais qui tient
     * de nouveau n'a rien à réapprendre, et le lui remontrer serait une punition rétroactive.
     */
    @Test
    fun `an item that lapsed a lot but holds again stays an ordinary review`() {
        val plan = planner.plan(
            input(
                states = listOf(resistingState(1, lapses = 9, stability = 6.0)),
                teachingSizes = mapOf("char-1" to 6)
            )
        )
        assertEquals(Phase.REVIEW, plan.cards.single { it.itemId == "char-1" }.phase)
    }

    /**
     * Reconnaître un sens parmi quatre n'a pas de temps d'enseignement à rejouer : son
     * « ré-enseignement » serait mot pour mot la révision qu'on cherche à ne pas reposer.
     */
    @Test
    fun `skills with nothing to show are never re-taught`() {
        for (skill in listOf(Skill.RECOGNITION, Skill.TONE)) {
            val plan = planner.plan(
                input(
                    states = listOf(resistingState(1, skill = skill, lapses = 9)),
                    teachingSizes = mapOf("char-1" to 6)
                )
            )
            assertEquals(skill.name, Phase.REVIEW, plan.cards.single { it.itemId == "char-1" }.phase)
        }
    }

    /** Les mots se ré-enseignent aussi : leur carte a le même premier temps. */
    @Test
    fun `words that keep lapsing are taught again too`() {
        val plan = planner.plan(
            input(
                states = listOf(resistingState(1, skill = Skill.WORD_PRODUCTION, itemType = ItemType.WORD)),
                teachingSizes = mapOf("vocab-1" to 2)
            )
        )
        assertEquals(Phase.RELEARNING, plan.cards.single { it.itemId == "vocab-1" }.phase)
    }

    /**
     * Quarante objets en rechute rempliraient la séance entière de reprises, au prix d'une
     * découverte chacune, sans qu'on révise une seule fois ce qui tient encore.
     */
    @Test
    fun `re-teaching is capped so that reviews still happen`() {
        val plan = planner.plan(
            input(
                states = (1..40).map { resistingState(it) },
                teachingSizes = (1..40).associate { "char-$it" to 6 }
            )
        )
        assertEquals(3, plan.countIn(Phase.RELEARNING))
        assertTrue(plan.countIn(Phase.REVIEW) > 0)
    }

    /** Ce qui a déjà été repris aujourd'hui compte dans le plafond du jour. */
    @Test
    fun `re-teachings already done today count against the cap`() {
        val plan = planner.plan(
            input(
                states = (1..40).map { resistingState(it) },
                teachingSizes = (1..40).associate { "char-$it" to 6 },
                playedToday = listOf(
                    played("char-1", phase = Phase.RELEARNING),
                    played("char-2", phase = Phase.RELEARNING)
                )
            )
        )
        assertEquals(1, plan.countIn(Phase.RELEARNING))
    }

    /**
     * Un objet dont on ne connaît pas la taille reste une révision ordinaire. Le tarifer au
     * hasard ferait déborder la séance, et un ré-enseignement de plus ne vaut pas une journée
     * fausse.
     */
    @Test
    fun `an item with no known size falls back to a plain review`() {
        val plan = planner.plan(input(states = listOf(resistingState(1))))
        assertEquals(Phase.REVIEW, plan.cards.single { it.itemId == "char-1" }.phase)
    }

    /** Un ré-enseignement n'est pas une nouveauté : il ne consomme pas le quota du jour. */
    @Test
    fun `re-teaching does not eat the daily quota of new characters`() {
        val plan = planner.plan(
            input(
                states = (1..3).map { resistingState(it) },
                teachingSizes = (1..3).associate { "char-$it" to 6 },
                neverSeen = (10..50).map { ref(it) }
            )
        )
        assertEquals(5, plan.countIn(Phase.DISCOVERY))
        assertEquals(3, plan.countIn(Phase.RELEARNING))
    }

    /**
     * Le journal ne garde pas le prix d'une carte, seulement de quoi le recalculer. Un
     * ré-enseignement tarifé comme une révision rallongeait la séance à chaque interruption.
     */
    @Test
    fun `a re-teaching already played is priced as a discovery`() {
        assertEquals(
            teachingCost,
            planner.secondsSpentToday(listOf(played("char-1", phase = Phase.RELEARNING, size = 6)))
        )
    }

    /** Reprendre depuis le début est la carte la plus exigeante : elle suit la découverte. */
    @Test
    fun `re-teaching comes early, right after the new characters`() {
        val plan = planner.plan(
            input(
                states = (1..3).map { resistingState(it) } + (10..20).map { dueState(it) },
                teachingSizes = (1..3).associate { "char-$it" to 6 },
                neverSeen = (30..50).map { ref(it) }
            )
        )
        val phases = plan.cards.map { it.phase }
        assertEquals(
            List(plan.countIn(Phase.DISCOVERY)) { Phase.DISCOVERY } + List(3) { Phase.RELEARNING },
            phases.take(plan.countIn(Phase.DISCOVERY) + 3)
        )
    }

    // --- La journée composée d'un seul geste --------------------------------------------------

    /**
     * L'accueil et la séance lisaient la même chose de deux calculs recopiés. Leur désaccord
     * aurait été de la pire espèce : le bouton promet un bloc, la séance en ouvre un autre, et
     * aucun des deux écrans n'a l'air en tort.
     */
    @Test
    fun `the composed day agrees with the plan and the split it is made of`() {
        val states = (1..60).map { dueState(it, Skill.WRITING) }
        val input = input(states = states, neverSeen = (1..5).map { ref(it + 100) })

        val composed = planner.composeDay(input, blocks = 3)

        assertEquals(planner.plan(input).cards, composed.plan.cards)
        assertEquals(planner.secondsSpentToday(input.playedToday), composed.spentSeconds)
        assertEquals(
            SessionSplit(3, input.budgetSeconds).blockOf(composed.plan, composed.spentSeconds),
            composed.block
        )
    }

    @Test
    fun `the block served is the head of the day, never something else`() {
        val input = input(states = (1..60).map { dueState(it, Skill.WRITING) })
        val composed = planner.composeDay(input, blocks = 3)

        assertEquals(
            composed.plan.cards.take(composed.block.plan.cards.size),
            composed.block.plan.cards
        )
        assertTrue(composed.block.plan.cards.size < composed.plan.cards.size)
    }

    @Test
    fun `an undivided day hands the whole plan over as its only block`() {
        val input = input(states = (1..20).map { dueState(it, Skill.WRITING) })
        val composed = planner.composeDay(input, blocks = 1)

        assertEquals(composed.plan.cards, composed.block.plan.cards)
        assertEquals(1, composed.block.count)
    }
}

/** Le scénario qui casserait l'application : un triage massif à l'installation. */
class TriageLoadTest {

    /** Même convention que dans [DailySessionPlannerTest] : par défaut, le tracé est demandé. */
    private fun ref(index: Int, level: Int = 1, strokes: Int = 6, writeLevel: Int? = level) =
        CharacterRef(
            id = "char-$index", level = level, writeLevel = writeLevel, introOrder = index,
            strokeCount = strokes
        )


    private val start: Instant = Instant.parse("2027-03-01T08:00:00Z")
    private val budget = 15 * 60
    private val planner = DailySessionPlanner()

    /**
     * Le débit de semis est celui que la séance absorbe, et non un nombre écrit à la main : c'est
     * la seule façon d'être sûr que la file de vérification se vide. Semer trente déclarations
     * par jour dans une séance qui n'en joue que quinze laisserait un retard grandir chaque jour
     * sans que l'utilisateur puisse rien y faire.
     */
    @Test
    fun `six hundred declared characters never blow the daily budget and all get verified`() {
        val refs = (1..600).map { ref(it, level = if (it <= 246) 1 else 2, strokes = 8) }
        val declarations = refs.map { Declaration(it, Claim.RECOGNISED) }
        val rate = planner.verificationsPerSession(budget)
        val seeded = KnowledgeSeeder.seed(declarations, start, verificationsPerDay = rate)

        // Chaque déclaration amorce reconnaissance + ton, jamais l'écriture.
        assertEquals(1_200, seeded.size)
        assertFalse(seeded.any { it.skill == Skill.WRITING })

        val dueByChar = seeded.filter { it.skill == Skill.RECOGNITION }.associate { it.itemId to it.dueAt }
        val verified = mutableSetOf<String>()
        val horizon = (refs.size + rate - 1) / rate

        for (day in 0 until horizon) {
            val now = start.plus(day.toLong(), ChronoUnit.DAYS)
            val claims = refs
                .filter { it.id !in verified }
                .map { ClaimedCharacter(it, Claim.RECOGNISED, dueByChar.getValue(it.id)) }
            val plan = planner.plan(
                PlannerInput(
                    now = now, dayEnd = now.plus(1, ChronoUnit.DAYS),
                    budgetSeconds = budget, newCharsPerDay = 5, newWordsPerDay = 0,
                    newSentencesPerDay = 0, targetLevel = 2,
                    states = emptyList(), unverifiedClaims = claims,
                    neverSeen = (2000..2050).map { ref(it, level = 1) }
                )
            )
            assertTrue(
                "jour $day : ${plan.estimatedSeconds}s pour un budget de ${budget}s",
                plan.estimatedSeconds <= budget
            )
            plan.cards.filter { it.phase == Phase.VERIFICATION }.forEach { verified += it.itemId }
        }

        assertEquals("les 600 déclarations doivent toutes être balayées", 600, verified.size)
    }

    /**
     * Ce que le triage sème en un jour, la séance doit le jouer en un jour.
     *
     * Les deux nombres viennent d'endroits différents — l'un du semis, l'autre de la part de
     * budget réservée à la vérification — et rien ne les tenait accordés : c'est ainsi qu'une
     * carte facturée six secondes et jouée comme une carte d'écriture a pu faire déborder la
     * première séance du double de sa durée. Ce test les compare directement.
     */
    @Test
    fun `the seeding rate is exactly what one session verifies`() {
        for (minutes in listOf(5, 10, 15, 20, 30, 45)) {
            val budget = minutes * 60
            val rate = planner.verificationsPerSession(budget)
            val refs = (1..rate * 3).map { ref(it, strokes = 8) }
            val claims = refs.map { ClaimedCharacter(it, Claim.RECOGNISED, start) }
            val plan = planner.plan(
                PlannerInput(
                    now = start, dayEnd = start.plus(1, ChronoUnit.DAYS),
                    budgetSeconds = budget, newCharsPerDay = 0, newWordsPerDay = 0,
                    newSentencesPerDay = 0, targetLevel = 1,
                    states = emptyList(), unverifiedClaims = claims, neverSeen = emptyList()
                )
            )
            assertEquals("$minutes min", rate, plan.countIn(Phase.VERIFICATION))
        }
    }
}
