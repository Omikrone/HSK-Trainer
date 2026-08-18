package fr.hanzicoach.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "characters") data class CharacterEntity(@PrimaryKey val id: String, val glyph: String, val level: Int, val pinyin: String, val meanings: String, val strokesJson: String, val mediansJson: String)
data class CharacterSummary(val id: String, val glyph: String, val level: Int, val pinyin: String, val meanings: String)
@Entity(tableName = "vocabulary") data class VocabularyEntity(@PrimaryKey val id: String, val hanzi: String, val level: Int, val pinyin: String, val meanings: String, val componentIds: String, val verifiedExamplesJson: String = "[]")
@Entity(tableName = "learning_states", primaryKeys = ["itemId", "skill"]) data class LearningStateEntity(val itemId: String, val skill: String, val stabilityDays: Double, val difficulty: Double, val dueEpochMillis: Long, val lapses: Int, val lastReviewEpochMillis: Long?)
@Entity(tableName = "review_events") data class ReviewEventEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val itemId: String, val skill: String, val exercise: String, val answer: String, val initialSuccess: Boolean, val finalSuccess: Boolean, val durationMillis: Long, val hints: Int, val errorType: String?, val reviewedAt: Long)
@Entity(tableName = "catalog_metadata") data class CatalogMetadataEntity(@PrimaryKey val key: String = "installed", val version: String)

@Dao interface CatalogDao {
    @Query("SELECT id, glyph, level, pinyin, meanings FROM characters WHERE level <= :level ORDER BY level, id") fun characters(level: Int): Flow<List<CharacterSummary>>
    @Query("SELECT * FROM characters WHERE id = :id LIMIT 1") fun character(id: String): Flow<CharacterEntity?>
    @Query("SELECT * FROM vocabulary WHERE level <= :level ORDER BY level, id") fun vocabulary(level: Int): Flow<List<VocabularyEntity>>
    @Query("SELECT COUNT(*) FROM characters") suspend fun characterCount(): Int
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertCharacters(items: List<CharacterEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertVocabulary(items: List<VocabularyEntity>)
    @Query("SELECT id FROM characters UNION SELECT id FROM vocabulary") suspend fun installedIds(): List<String>
    @Query("SELECT version FROM catalog_metadata WHERE `key` = 'installed'") suspend fun installedVersion(): String?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveMetadata(metadata: CatalogMetadataEntity)
    @Query("DELETE FROM characters") suspend fun clearCharacters()
    @Query("DELETE FROM vocabulary") suspend fun clearVocabulary()
}
@Dao interface ProgressDao {
    @Query("SELECT * FROM learning_states") fun states(): Flow<List<LearningStateEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun save(state: LearningStateEntity)
    @Insert suspend fun record(event: ReviewEventEntity)
    @Query("SELECT * FROM review_events ORDER BY reviewedAt DESC LIMIT :limit") fun recent(limit: Int): Flow<List<ReviewEventEntity>>
    @Query("SELECT * FROM review_events ORDER BY reviewedAt DESC") fun events(): Flow<List<ReviewEventEntity>>
    @Query("SELECT COUNT(*) FROM review_events") fun eventCount(): Flow<Int>
    @Query("SELECT COUNT(*) FROM learning_states") fun seenCount(): Flow<Int>
    @Query("SELECT COUNT(*) FROM learning_states WHERE dueEpochMillis <= :now") fun dueCount(now: Long): Flow<Int>
    @Query("SELECT COUNT(*) FROM learning_states WHERE lapses >= 2 OR difficulty >= 7") fun difficultCount(): Flow<Int>
    @Query("DELETE FROM learning_states") suspend fun clearStates()
    @Query("DELETE FROM review_events") suspend fun clearEvents()
    @Query("SELECT * FROM learning_states") suspend fun listStates(): List<LearningStateEntity>
    @Query("SELECT * FROM review_events ORDER BY id") suspend fun listEvents(): List<ReviewEventEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveAll(states: List<LearningStateEntity>)
    @Insert suspend fun recordAll(events: List<ReviewEventEntity>)
    @Query("DELETE FROM learning_states WHERE itemId = :itemId AND skill = :skill") suspend fun deleteState(itemId: String, skill: String)
}

@Database(entities = [CharacterEntity::class, VocabularyEntity::class, LearningStateEntity::class, ReviewEventEntity::class, CatalogMetadataEntity::class], version = 2, exportSchema = true)
abstract class HanziDatabase : RoomDatabase() {
    abstract fun catalog(): CatalogDao
    abstract fun progress(): ProgressDao
}
