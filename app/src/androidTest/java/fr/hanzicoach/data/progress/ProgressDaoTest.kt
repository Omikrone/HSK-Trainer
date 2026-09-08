package fr.hanzicoach.data.progress

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fr.hanzicoach.domain.ItemType
import fr.hanzicoach.domain.LearningState
import fr.hanzicoach.domain.Phase
import fr.hanzicoach.domain.Skill
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Les requêtes de `ProgressDao`, exécutées pour de vrai.
 *
 * Elles portent une logique que le reste de l'application ne rejoue nulle part : la jointure qui
 * dit si la dernière réponse d'une carte était fausse, la corrélation entre l'état et le journal
 * qui distingue « commencé » de « validé », les trois phases écartées du calcul de réussite. Les
 * faux DAO des tests unitaires en reproduisent la **sémantique**, ce qui est justement ce qu'il
 * faut vérifier ici : si le SQL et le faux divergent, c'est le SQL qui tourne sur l'appareil.
 *
 * Une erreur de jointure ne planterait pas — elle rendrait une mauvaise couleur dans la grille,
 * ou un rythme qui ralentit sans raison, des semaines plus tard.
 */
@RunWith(AndroidJUnit4::class)
class ProgressDaoTest {

    private lateinit var database: ProgressDatabase
    private lateinit var dao: ProgressDao

    @Before
    fun open() {
        database = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            ProgressDatabase::class.java
        ).build()
        dao = database.progress()
    }

    @After
    fun close() = database.close()

    private fun state(
        id: String,
        skill: Skill = Skill.WRITING,
        itemType: ItemType = ItemType.CHARACTER,
        level: Int = 1,
        stability: Double = 5.0,
        lapses: Int = 0,
        due: Long = 1_000L
    ) = LearningStateEntity(
        itemId = id, itemType = itemType.name, skill = skill.name, level = level,
        stabilityDays = stability, difficulty = 5.0, dueEpochMillis = due,
        lapses = lapses, lastReviewEpochMillis = null
    )

    private fun event(
        id: String,
        skill: Skill = Skill.WRITING,
        phase: Phase = Phase.REVIEW,
        itemType: ItemType = ItemType.CHARACTER,
        success: Boolean = true,
        at: Long = 1_000L,
        millis: Long = 1_000L
    ) = ReviewEventEntity(
        itemId = id, itemType = itemType.name, skill = skill.name, phase = phase.name,
        rating = if (success) "GOOD" else "AGAIN", success = success, durationMillis = millis,
        hintsUsed = 0, wrongStrokes = 0, reviewedAt = at
    )

    // --- masteryForLevel : la jointure qui décide du rouge -------------------------------------

    @Test
    fun a_state_never_answered_is_not_counted_as_missed() = runTest {
        // Le `COALESCE(…, 1)` : un état semé par le triage n'a rien raté.
        dao.save(state("char-1"))
        val row = dao.masteryForLevel(1, ItemType.CHARACTER.name).first().single()
        assertFalse(row.lastMissed)
    }

    @Test
    fun only_the_last_answer_decides_whether_a_card_was_missed() = runTest {
        dao.save(state("char-1"))
        dao.record(event("char-1", success = false, at = 10))
        dao.record(event("char-1", success = true, at = 20))
        assertFalse(dao.masteryForLevel(1, ItemType.CHARACTER.name).first().single().lastMissed)

        dao.record(event("char-1", success = false, at = 30))
        assertTrue(dao.masteryForLevel(1, ItemType.CHARACTER.name).first().single().lastMissed)
    }

    @Test
    fun free_review_never_decides_the_colour_of_a_cell() = runTest {
        dao.save(state("char-1"))
        dao.record(event("char-1", success = true, at = 10))
        dao.record(event("char-1", phase = Phase.PRACTICE, success = false, at = 20))
        assertFalse(dao.masteryForLevel(1, ItemType.CHARACTER.name).first().single().lastMissed)
    }

    @Test
    fun each_skill_carries_its_own_last_answer() = runTest {
        dao.save(state("char-1", Skill.WRITING))
        dao.save(state("char-1", Skill.TONE))
        dao.record(event("char-1", Skill.WRITING, success = true, at = 10))
        dao.record(event("char-1", Skill.TONE, success = false, at = 20))

        val rows = dao.masteryForLevel(1, ItemType.CHARACTER.name).first().associateBy { it.skill }
        assertFalse(rows.getValue(Skill.WRITING.name).lastMissed)
        assertTrue(rows.getValue(Skill.TONE.name).lastMissed)
    }

    @Test
    fun the_two_grids_never_mix_their_states() = runTest {
        // Les identifiants sont distincts, mais un mot d'un seul caractère et son caractère
        // porteraient sinon la même case.
        dao.save(state("char-1", itemType = ItemType.CHARACTER))
        dao.save(state("vocab-1", Skill.WORD_PRODUCTION, itemType = ItemType.WORD))

        assertEquals(listOf("char-1"), dao.masteryForLevel(1, ItemType.CHARACTER.name).first().map { it.itemId })
        assertEquals(listOf("vocab-1"), dao.masteryForLevel(1, ItemType.WORD.name).first().map { it.itemId })
    }

    // --- countValidatedIn / countStartedIn : commencé n'est pas validé --------------------------

    @Test
    fun a_state_seeded_without_a_single_answer_is_started_but_not_validated() = runTest {
        dao.save(state("char-1", stability = 30.0))
        val ids = listOf("char-1")
        val skills = listOf(Skill.WRITING.name)

        assertEquals(1, dao.countStartedIn(ids, skills))
        assertEquals(0, dao.countValidatedIn(ids, skills, LearningState.VALIDATED_STABILITY_DAYS))
    }

    @Test
    fun the_success_must_have_been_earned_in_the_very_skill_demanded() = runTest {
        // Sans ce filtre, confirmer une déclaration par une carte de reconnaissance validait le
        // tracé, et un HSK 1 entièrement déclaré s'achevait sans qu'un trait ait été tracé.
        dao.save(state("char-1", Skill.WRITING, stability = 30.0))
        dao.record(event("char-1", Skill.RECOGNITION, success = true))

        assertEquals(
            0,
            dao.countValidatedIn(listOf("char-1"), listOf(Skill.WRITING.name), LearningState.VALIDATED_STABILITY_DAYS)
        )

        dao.record(event("char-1", Skill.WRITING, success = true))
        assertEquals(
            1,
            dao.countValidatedIn(listOf("char-1"), listOf(Skill.WRITING.name), LearningState.VALIDATED_STABILITY_DAYS)
        )
    }

    @Test
    fun a_success_in_free_review_does_not_validate_anything() = runTest {
        dao.save(state("char-1", stability = 30.0))
        dao.record(event("char-1", phase = Phase.PRACTICE, success = true))
        assertEquals(
            0,
            dao.countValidatedIn(listOf("char-1"), listOf(Skill.WRITING.name), LearningState.VALIDATED_STABILITY_DAYS)
        )
    }

    @Test
    fun a_state_fallen_back_below_the_threshold_is_no_longer_validated() = runTest {
        dao.save(state("char-1", stability = 0.3))
        dao.record(event("char-1", success = true))
        assertEquals(
            0,
            dao.countValidatedIn(listOf("char-1"), listOf(Skill.WRITING.name), LearningState.VALIDATED_STABILITY_DAYS)
        )
    }

    @Test
    fun writing_satisfies_a_demand_for_reading_when_both_skills_are_offered() = runTest {
        dao.save(state("char-1", Skill.WRITING, stability = 30.0))
        dao.record(event("char-1", Skill.WRITING, success = true))
        val accepted = listOf(Skill.RECOGNITION.name, Skill.WRITING.name, Skill.WORD_PRODUCTION.name)
        assertEquals(1, dao.countValidatedIn(listOf("char-1"), accepted, LearningState.VALIDATED_STABILITY_DAYS))
    }

    @Test
    fun an_item_validated_in_two_skills_is_only_counted_once() = runTest {
        dao.save(state("char-1", Skill.WRITING, stability = 30.0))
        dao.save(state("char-1", Skill.RECOGNITION, stability = 30.0))
        dao.record(event("char-1", Skill.WRITING, success = true))
        dao.record(event("char-1", Skill.RECOGNITION, success = true))
        val accepted = listOf(Skill.RECOGNITION.name, Skill.WRITING.name)
        assertEquals(1, dao.countValidatedIn(listOf("char-1"), accepted, LearningState.VALIDATED_STABILITY_DAYS))
    }

    // --- outcomesSince : ce qui mesure la rétention --------------------------------------------

    @Test
    fun only_reviews_and_re_teachings_measure_retention() = runTest {
        // La découverte mesure la difficulté du caractère, le rattrapage compte deux fois le même
        // oubli, la vérification juge la mémoire d'avant l'application.
        for (phase in Phase.entries) dao.record(event("char-1", phase = phase, success = true, at = 100))

        val row = dao.outcomesSince(0).single()
        assertEquals(2, row.total)
        assertEquals(2, row.successes)
    }

    @Test
    fun retention_is_measured_by_nature_of_item() = runTest {
        dao.record(event("char-1", itemType = ItemType.CHARACTER, success = true))
        dao.record(event("vocab-1", Skill.WORD_PRODUCTION, itemType = ItemType.WORD, success = false))

        val rows = dao.outcomesSince(0).associateBy { it.itemType }
        assertEquals(1, rows.getValue(ItemType.CHARACTER.name).successes)
        assertEquals(0, rows.getValue(ItemType.WORD.name).successes)
    }

    @Test
    fun what_falls_outside_the_window_is_not_measured() = runTest {
        dao.record(event("char-1", at = 50))
        assertTrue(dao.outcomesSince(100).isEmpty())
    }

    // --- playedSince / practicedSince / answeredSince -------------------------------------------

    @Test
    fun the_cards_of_the_day_come_back_in_the_order_they_were_played() = runTest {
        dao.record(event("char-1", at = 10))
        dao.record(event("char-2", at = 20))
        dao.record(event("char-1", at = 30, success = false))

        assertEquals(listOf("char-1", "char-2", "char-1"), dao.playedSince(0).map { it.itemId })
        assertFalse(dao.playedSince(0).last().success)
    }

    @Test
    fun free_review_takes_nothing_away_from_the_day() = runTest {
        dao.record(event("char-1", phase = Phase.PRACTICE, at = 10))
        assertTrue(dao.playedSince(0).isEmpty())
        assertEquals(0, dao.answeredSince(0))
    }

    @Test
    fun free_review_counts_its_own_replays_by_item_and_skill() = runTest {
        dao.record(event("char-1", Skill.WRITING, Phase.PRACTICE, at = 10))
        dao.record(event("char-1", Skill.WRITING, Phase.PRACTICE, at = 20))
        dao.record(event("char-1", Skill.TONE, Phase.PRACTICE, at = 30))

        val rows = dao.practicedSince(0).associateBy { it.skill }
        assertEquals(2, rows.getValue(Skill.WRITING.name).plays)
        assertEquals(1, rows.getValue(Skill.TONE.name).plays)
    }

    @Test
    fun yesterday_does_not_count_as_today() = runTest {
        dao.record(event("char-1", at = 50))
        dao.record(event("char-2", at = 150))
        assertEquals(listOf("char-2"), dao.playedSince(100).map { it.itemId })
    }

    // --- Les recours au journal ------------------------------------------------------------------

    @Test
    fun the_journal_remembers_a_stroke_order_taught_even_with_no_state_left() = runTest {
        dao.record(event("char-1", Skill.WRITING, success = false))
        dao.record(event("char-2", Skill.RECOGNITION))
        assertEquals(listOf("char-1"), dao.writtenCharIds())
    }

    @Test
    fun a_claim_is_verified_by_any_verification_card_whatever_its_result() = runTest {
        dao.record(event("char-1", Skill.RECOGNITION, Phase.VERIFICATION, success = false))
        assertEquals(listOf("char-1"), dao.verifiedCharIds())
    }

    @Test
    fun revoking_a_claim_takes_it_out_of_the_active_ones() = runTest {
        dao.claimAll(listOf(KnowledgeClaimEntity("char-1", "RECOGNISED", 1, 100)))
        assertEquals(1, dao.activeClaimsOnce().size)

        dao.revokeClaim("char-1", 200)
        assertTrue(dao.activeClaimsOnce().isEmpty())
    }

    @Test
    fun everything_ever_met_can_be_replayed_whatever_its_nature() = runTest {
        dao.save(state("char-1", Skill.WRITING))
        dao.save(state("char-1", Skill.TONE))
        dao.save(state("vocab-1", Skill.WORD_PRODUCTION, itemType = ItemType.WORD))
        assertEquals(2, dao.knownItemCount())
    }

    @Test
    fun a_state_is_keyed_by_item_and_skill_together() = runTest {
        dao.save(state("char-1", Skill.WRITING, stability = 1.0))
        dao.save(state("char-1", Skill.WRITING, stability = 9.0))
        dao.save(state("char-1", Skill.TONE, stability = 3.0))

        val states = dao.statesFor("char-1").associateBy { it.skill }
        assertEquals(2, states.size)
        assertEquals(9.0, states.getValue(Skill.WRITING.name).stabilityDays, 1e-9)

        dao.deleteState("char-1", Skill.TONE.name)
        assertEquals(listOf(Skill.WRITING.name), dao.statesFor("char-1").map { it.skill })
    }
}
