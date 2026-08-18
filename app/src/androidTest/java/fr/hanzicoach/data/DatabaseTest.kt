package fr.hanzicoach.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabaseTest {
    private lateinit var database: HanziDatabase
    @Before fun create() { database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), HanziDatabase::class.java).allowMainThreadQueries().build() }
    @After fun close() = database.close()

    @Test fun progressSurvivesDaoRoundTrip() = runBlocking {
        database.catalog().insertCharacters(listOf(CharacterEntity("char-test", "测", 1, "cè", "tester", "[]", "[]")))
        database.progress().save(LearningStateEntity("char-test", "CHARACTER_RECOGNITION", 3.0, 4.0, 1234, 1, 1000))
        database.progress().record(ReviewEventEntity(itemId = "char-test", skill = "CHARACTER_RECOGNITION", exercise = "TEST", answer = "tester", initialSuccess = true, finalSuccess = true, durationMillis = 500, hints = 0, errorType = null, reviewedAt = 1000))
        assertEquals(1, database.progress().states().first().size)
        assertEquals(1, database.progress().recent(10).first().size)
        assertEquals(listOf("char-test"), database.catalog().installedIds())
    }

    @Test fun backupRestoresProgressAndRejectsInvalidInputWithoutDataLoss() = runBlocking {
        val settings = FakeSettings(); val repository = BackupRepository(database, database.catalog(), database.progress(), settings)
        database.catalog().insertCharacters(listOf(CharacterEntity("char-test", "测", 1, "cè", "tester", "[]", "[]")))
        database.progress().save(LearningStateEntity("char-test", "CHARACTER_RECOGNITION", 3.0, 4.0, 1234, 1, 1000))
        val backup = repository.export()
        database.progress().clearStates(); assertEquals(0, database.progress().states().first().size)
        val report = repository.import(backup); assertEquals(1, report.restoredStates); assertEquals(1, database.progress().states().first().size)
        runCatching { repository.import("not json".toByteArray()) }
        assertEquals(1, database.progress().states().first().size)
    }

    private class FakeSettings : SettingsRepository {
        override val settings = MutableStateFlow(UserSettings())
        override suspend fun update(value: UserSettings) { settings.value = value }
    }
}
