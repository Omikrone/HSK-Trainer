package fr.hanzicoach.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fr.hanzicoach.di.AppContainer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), HanziDatabase::class.java, emptyList(), FrameworkSQLiteOpenHelperFactory())

    @Test fun migrationOneToTwoKeepsPersonalProgress() {
        helper.createDatabase("migration-test", 1).apply {
            execSQL("INSERT INTO learning_states(itemId, skill, stabilityDays, difficulty, dueEpochMillis, lapses, lastReviewEpochMillis) VALUES('item', 'VOCAB_MEANING', 3.0, 4.0, 1000, 0, 900)")
            close()
        }
        val migrated = helper.runMigrationsAndValidate("migration-test", 2, true, AppContainer.MIGRATION_1_2)
        migrated.query("SELECT COUNT(*) FROM learning_states").use { cursor -> cursor.moveToFirst(); assertEquals(1, cursor.getInt(0)) }
        migrated.query("SELECT COUNT(*) FROM catalog_metadata").use { cursor -> cursor.moveToFirst(); assertEquals(0, cursor.getInt(0)) }
    }
}
