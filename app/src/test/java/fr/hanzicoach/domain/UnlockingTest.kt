package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * La règle qui décide ce qu'une journée peut débloquer.
 *
 * Ce qu'on vérifie ici tient en une phrase : ce qui a été enseigné aujourd'hui ne compte pas
 * aujourd'hui. La conséquence, elle, ne se voit pas dans ce fichier — c'est la file de découverte
 * de la séance qui reste identique d'une reprise à l'autre, et
 * `DailySessionPlannerTest.resuming the day hands back the rest of the session in the same order`
 * la garde à condition qu'on lui présente les mêmes candidats. C'est justement ce que cette
 * règle-ci garantit.
 */
class UnlockingTest {

    private fun writing(index: Int, stability: Double) = LearningState(
        itemId = "char-$index", skill = Skill.WRITING, itemType = ItemType.CHARACTER,
        stabilityDays = stability
    )

    private fun wordState(index: Int, stability: Double) = LearningState(
        itemId = "vocab-$index", skill = Skill.WORD_PRODUCTION, itemType = ItemType.WORD,
        stabilityDays = stability
    )

    private fun played(id: String, phase: Phase, itemType: ItemType = ItemType.CHARACTER) =
        PlayedCard(itemId = id, itemType = itemType, skill = Skill.WRITING, phase = phase)

    @Test
    fun `a character retrieved once without failing counts as written`() {
        val states = listOf(writing(1, stability = 2.3))
        assertEquals(setOf("char-1"), Unlocking.charactersWritten(states, emptySet()))
    }

    /** Un premier passage raté ne laisse que quelques heures de stabilité : rien n'est acquis. */
    @Test
    fun `a character that failed its first attempt unlocks nothing`() {
        val states = listOf(writing(1, stability = .4))
        assertEquals(emptySet<String>(), Unlocking.charactersWritten(states, emptySet()))
    }

    /**
     * Le cas qui a motivé la règle. Un premier tracé réussi vaut plus de deux jours de stabilité,
     * donc bien au-dessus du seuil de validation : sans ce filtre, le caractère découvert à la
     * troisième carte débloquait les mots qui l'emploient à la quatrième, la file de découverte
     * s'allongeait en cours de séance, et tout ce qui restait à faire se décalait.
     */
    @Test
    fun `a character discovered this morning does not unlock anything before tomorrow`() {
        val states = listOf(writing(1, stability = 2.3))
        val taught = Unlocking.taughtToday(listOf(played("char-1", Phase.DISCOVERY)))
        assertEquals(emptySet<String>(), Unlocking.charactersWritten(states, taught))
    }

    /** Un ré-enseignement est une découverte refaite : il attend la nuit comme elle. */
    @Test
    fun `a character taught again today waits just as long`() {
        val states = listOf(writing(1, stability = 2.3))
        val taught = Unlocking.taughtToday(listOf(played("char-1", Phase.RELEARNING)))
        assertEquals(emptySet<String>(), Unlocking.charactersWritten(states, taught))
    }

    /**
     * Une révision, en revanche, ne retire rien. Elle ne pouvait pas : le caractère était déjà
     * acquis ce matin, et l'écarter aurait refermé le vocabulaire qu'il tenait ouvert — le même
     * décalage, dans l'autre sens.
     */
    @Test
    fun `reviewing a character today leaves what it unlocks alone`() {
        val states = listOf(writing(1, stability = 12.0))
        val taught = Unlocking.taughtToday(
            listOf(played("char-1", Phase.REVIEW), played("char-1", Phase.RECOVERY))
        )
        assertEquals(setOf("char-1"), Unlocking.charactersWritten(states, taught))
    }

    /** Un mot découvert aujourd'hui ne rend pas jouable aujourd'hui les phrases qui l'emploient. */
    @Test
    fun `a word discovered today does not open its sentences yet`() {
        val states = listOf(wordState(7, stability = 2.3))
        val taught = Unlocking.taughtToday(
            listOf(played("vocab-7", Phase.DISCOVERY, ItemType.WORD))
        )
        assertEquals(setOf("vocab-7"), Unlocking.words(states, emptySet()))
        assertEquals(emptySet<String>(), Unlocking.words(states, taught))
    }

    /**
     * Un caractère que le standard ne fait que lire est acquis par sa carte de reconnaissance —
     * mais il ne compte pas pour autant parmi ceux qu'on sait tracer.
     *
     * C'est la distinction qui ouvre le vocabulaire sans mentir : le mot qui l'emploie recevra une
     * carte de reconnaissance, jamais une carte de production qui ferait tracer un caractère que
     * l'application n'a jamais enseigné à l'écrit.
     */
    @Test
    fun `a character known only by sight unlocks reading but not tracing`() {
        val states = listOf(
            LearningState(
                itemId = "char-1", skill = Skill.RECOGNITION, itemType = ItemType.CHARACTER,
                stabilityDays = 4.0
            )
        )
        assertEquals(setOf("char-1"), Unlocking.charactersAcquired(states, emptySet()))
        assertEquals(emptySet<String>(), Unlocking.charactersWritten(states, emptySet()))
    }

    /** Et savoir tracer vaut savoir reconnaître : les deux portes s'ouvrent d'un coup. */
    @Test
    fun `a character that can be traced counts as acquired too`() {
        val states = listOf(writing(1, stability = 3.0))
        assertEquals(setOf("char-1"), Unlocking.charactersAcquired(states, emptySet()))
        assertEquals(setOf("char-1"), Unlocking.charactersWritten(states, emptySet()))
    }

    /** La règle du jour vaut pour les deux portes, sans quoi l'une décalerait la file de l'autre. */
    @Test
    fun `a character discovered today unlocks neither of the two`() {
        val states = listOf(
            LearningState(
                itemId = "char-1", skill = Skill.RECOGNITION, itemType = ItemType.CHARACTER,
                stabilityDays = 4.0
            )
        )
        val taught = Unlocking.taughtToday(
            listOf(
                PlayedCard(
                    itemId = "char-1", itemType = ItemType.CHARACTER, skill = Skill.RECOGNITION,
                    phase = Phase.DISCOVERY
                )
            )
        )
        assertEquals(emptySet<String>(), Unlocking.charactersAcquired(states, taught))
        assertEquals(emptySet<String>(), Unlocking.charactersWritten(states, taught))
    }

    /** Les deux natures ne se mélangent pas : un mot acquis n'est pas un caractère su tracer. */
    @Test
    fun `the two sets do not leak into one another`() {
        val states = listOf(writing(1, stability = 5.0), wordState(7, stability = 5.0))
        assertEquals(setOf("char-1"), Unlocking.charactersWritten(states, emptySet()))
        assertEquals(setOf("vocab-7"), Unlocking.words(states, emptySet()))
    }

    /**
     * La reconnaissance ne débloque rien : c'est toute la différence que le triage a introduite —
     * « je sais ce que ça veut dire » ne dit rien du tracé, et un mot dont on ne sait pas écrire
     * les caractères ferait découvrir deux caractères sous couvert de vocabulaire.
     */
    @Test
    fun `recognising a character is not knowing how to write it`() {
        val states = listOf(
            LearningState(
                itemId = "char-1", skill = Skill.RECOGNITION, itemType = ItemType.CHARACTER,
                stabilityDays = 30.0
            )
        )
        assertEquals(emptySet<String>(), Unlocking.charactersWritten(states, emptySet()))
    }
}
