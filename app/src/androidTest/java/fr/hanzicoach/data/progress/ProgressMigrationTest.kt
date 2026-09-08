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

    private companion object {
        const val DB = "migration-progress.db"
    }
}
