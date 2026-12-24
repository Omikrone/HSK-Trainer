package fr.hanzicoach.data.progress

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fr.hanzicoach.di.AppContainer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * La migration de `progress.db`, sur une vraie base.
 *
 * `MIGRATION_2_3` est du SQL recopié à la main depuis le schéma que Room exporte : Room refuse
 * d'ouvrir une base dont l'empreinte diffère de celle compilée dans l'APK, et ce refus ne se voit
 * qu'au démarrage suivant, sur l'appareil, avec la progression de l'utilisateur derrière. La seule
 * garantie que les deux correspondent était jusqu'ici un commentaire.
 *
 * `runMigrationsAndValidate` compare le schéma obtenu à celui exporté dans `app/schemas` — que le
 * build déclare déjà comme répertoire d'assets de ce jeu de tests. Une colonne oubliée, un index
 * mal nommé, et le test tombe ici plutôt que chez l'utilisateur.
 */
@RunWith(AndroidJUnit4::class)
class ProgressMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        ProgressDatabase::class.java
    )

    @Test
    fun adding_the_mock_exams_keeps_the_schema_room_expects() {
        helper.createDatabase(DB, 2).close()
        helper.runMigrationsAndValidate(DB, 3, true, AppContainer.MIGRATION_2_3).close()
    }

    /**
     * Et surtout : la progression traverse la migration.
     *
     * C'est la raison d'être de cette migration. Sans elle, le repli destructif effaçait tout ce
     * que l'utilisateur avait appris, pour la seule raison qu'une table s'ajoutait à côté.
     */
    @Test
    fun the_progression_survives_the_migration() {
        helper.createDatabase(DB, 2).use { db ->
            db.execSQL(
                """INSERT INTO learning_states
                   (itemId, itemType, skill, level, stabilityDays, difficulty,
                    dueEpochMillis, lapses, lastReviewEpochMillis)
                   VALUES ('char-4f60', 'CHARACTER', 'WRITING', 1, 12.5, 5.2, 1800000000000, 2, 1700000000000)"""
            )
            db.execSQL(
                """INSERT INTO review_events
                   (itemId, itemType, skill, phase, rating, success, durationMillis,
                    hintsUsed, wrongStrokes, reviewedAt)
                   VALUES ('char-4f60', 'CHARACTER', 'WRITING', 'REVIEW', 'GOOD', 1, 4200, 0, 1, 1700000000000)"""
            )
            db.execSQL(
                """INSERT INTO knowledge_claims (charId, claim, level, claimedAt, revokedAt)
                   VALUES ('char-597d', 'RECOGNISED', 1, 1699000000000, NULL)"""
            )
        }

        helper.runMigrationsAndValidate(DB, 3, true, AppContainer.MIGRATION_2_3).use { db ->
            db.query("SELECT itemId, stabilityDays, lapses FROM learning_states").use {
                assertTrue("l'état doit avoir survécu", it.moveToFirst())
                assertEquals("char-4f60", it.getString(0))
                assertEquals(12.5, it.getDouble(1), 1e-9)
                assertEquals(2, it.getInt(2))
            }
            db.query("SELECT COUNT(*) FROM review_events").use {
                it.moveToFirst()
                assertEquals(1, it.getInt(0))
            }
            db.query("SELECT charId FROM knowledge_claims WHERE revokedAt IS NULL").use {
                assertTrue(it.moveToFirst())
                assertEquals("char-597d", it.getString(0))
            }
            // Et la table qui justifiait la migration est bien là, vide.
            db.query("SELECT COUNT(*) FROM exam_results").use {
                it.moveToFirst()
                assertEquals(0, it.getInt(0))
            }
        }
    }

    /**
     * Un mot fondu dans un autre lui rend son travail : le journal en entier, et l'état quand le mot
     * conservé n'en avait pas déjà un pour la même compétence.
     */
    @Test
    fun a_merged_word_hands_its_progression_to_the_kept_one() {
        helper.createDatabase(DB, 3).use { db ->
            fun state(id: String, skill: String, stability: Double) = db.execSQL(
                """INSERT INTO learning_states
                   (itemId, itemType, skill, level, stabilityDays, difficulty,
                    dueEpochMillis, lapses, lastReviewEpochMillis)
                   VALUES ('$id', 'WORD', '$skill', 1, $stability, 5.0, 1800000000000, 0, 1700000000000)"""
            )
            // 本 du HSK 5, fondu dans celui du HSK 1 : seul en reconnaissance, en double en écriture.
            state("vocab-hsk-2040", "RECOGNITION", 4.0)
            state("vocab-hsk-2040", "WORD_PRODUCTION", 2.0)
            state("vocab-hsk-10", "WORD_PRODUCTION", 9.0)
            db.execSQL(
                """INSERT INTO review_events
                   (itemId, itemType, skill, phase, rating, success, durationMillis,
                    hintsUsed, wrongStrokes, reviewedAt)
                   VALUES ('vocab-hsk-2040', 'WORD', 'RECOGNITION', 'REVIEW', 'GOOD', 1, 4200, 0, 0, 1700000000000)"""
            )
        }

        helper.runMigrationsAndValidate(DB, 4, true, AppContainer.MIGRATION_3_4).use { db ->
            db.query("SELECT COUNT(*) FROM learning_states WHERE itemId = 'vocab-hsk-2040'").use {
                it.moveToFirst()
                assertEquals(0, it.getInt(0))
            }
            db.query("SELECT skill, stabilityDays FROM learning_states WHERE itemId = 'vocab-hsk-10' ORDER BY skill").use {
                assertTrue(it.moveToFirst())
                assertEquals("RECOGNITION", it.getString(0))
                assertEquals(4.0, it.getDouble(1), 1e-9)
                assertTrue(it.moveToNext())
                assertEquals("WORD_PRODUCTION", it.getString(0))
                assertEquals(9.0, it.getDouble(1), 1e-9)
            }
            db.query("SELECT itemId FROM review_events").use {
                assertTrue(it.moveToFirst())
                assertEquals("vocab-hsk-10", it.getString(0))
            }
        }
    }

    /**
     * La toute première base, d'avant les mots et les phrases, arrive jusqu'au schéma actuel avec
     * sa progression : jusqu'ici, le repli destructif l'effaçait.
     */
    @Test
    fun the_first_schema_reaches_the_current_one_with_its_progression() {
        helper.createDatabase(DB, 1).use { db ->
            db.execSQL(
                """
                INSERT INTO learning_states (charId, skill, level, stabilityDays, difficulty,
                    dueEpochMillis, lapses, lastReviewEpochMillis)
                VALUES ('char-4f60', 'WRITING', 1, 12.5, 5.2, 1800000000000, 2, 1700000000000)
                """
            )
            db.execSQL(
                """
                INSERT INTO review_events (id, charId, skill, phase, rating, success,
                    durationMillis, hintsUsed, wrongStrokes, reviewedAt)
                VALUES (7, 'char-4f60', 'WRITING', 'REVIEW', 'GOOD', 1, 4200, 0, 1, 1700000000000)
                """
            )
            db.execSQL(
                """
                INSERT INTO knowledge_claims (charId, claim, level, claimedAt, revokedAt)
                VALUES ('char-597d', 'RECOGNISED', 1, 1699000000000, NULL)
                """
            )
        }

        helper.runMigrationsAndValidate(
            DB, 4, true,
            AppContainer.MIGRATION_1_2, AppContainer.MIGRATION_2_3, AppContainer.MIGRATION_3_4
        ).use { db ->
            db.query("SELECT itemId, itemType, stabilityDays, lapses FROM learning_states").use {
                assertTrue("l'état d'apprentissage a disparu", it.moveToFirst())
                assertEquals("char-4f60", it.getString(0))
                assertEquals("CHARACTER", it.getString(1))
                assertEquals(12.5, it.getDouble(2), 1e-9)
                assertEquals(2, it.getInt(3))
            }
            db.query("SELECT id, itemId, itemType FROM review_events").use {
                assertTrue("le journal a disparu", it.moveToFirst())
                assertEquals(7L, it.getLong(0))
                assertEquals("char-4f60", it.getString(1))
                assertEquals("CHARACTER", it.getString(2))
            }
            db.query("SELECT charId FROM knowledge_claims WHERE revokedAt IS NULL").use {
                assertTrue("la déclaration de connaissance a disparu", it.moveToFirst())
                assertEquals("char-597d", it.getString(0))
            }
        }
    }

    private companion object {
        const val DB = "migration-progress.db"
    }
}
