package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le vocabulaire dans la séance : son quota, son prix, sa place.
 *
 * Les mots avancent de front avec les caractères plutôt qu'après eux : cinq caractères neufs
 * suffisent à vider la part de découverte d'une séance de quinze minutes, et aucun mot ne serait
 * jamais introduit.
 */
class SessionVocabularyTest : PlannerFixture() {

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
}
