package fr.hanzicoach.data.catalog

import androidx.room.*
import kotlinx.coroutines.flow.Flow

/**
 * Catalogue HSK : données de référence, en lecture seule, livrées précompilées en asset.
 *
 * Séparée de la base de progression pour qu'une mise à jour du catalogue (nouvelle définition,
 * décompositions ajoutées) puisse remplacer purement et simplement le fichier sans risquer
 * la progression de l'utilisateur.
 */
@Entity(tableName = "characters", indices = [Index("level", "introOrder"), Index("introOrder")])
data class CharacterEntity(
    @PrimaryKey val id: String,
    val glyph: String,
    val level: Int,
    val pinyin: String,
    val meanings: String,
    val strokeCount: Int,
    val radical: String?,
    val decomposition: String?,
    /** Ordre pédagogique pré-calculé : niveau, puis composants avant composés, puis traits. */
    val introOrder: Int
)

/** Tracés SVG et médianes, dans une table à part : ~3 Ko par caractère qu'on ne veut jamais
 *  charger pour afficher une grille. */
@Entity(tableName = "character_graphics")
data class CharacterGraphicsEntity(
    @PrimaryKey val charId: String,
    val strokesJson: String,
    val mediansJson: String
)

@Entity(tableName = "vocabulary", indices = [Index("level")])
data class VocabularyEntity(
    @PrimaryKey val id: String,
    val hanzi: String,
    val level: Int,
    val pinyin: String,
    val meanings: String
)

/** Lien caractère → mot, pour « mots courants contenant ce caractère ». */
@Entity(
    tableName = "character_words",
    primaryKeys = ["charId", "vocabId"],
    indices = [Index("charId"), Index("vocabId")]
)
data class CharacterWordEntity(
    val charId: String,
    val vocabId: String,
    val position: Int
)

/** Projection légère pour la grille : ni tracés, ni médianes. */
data class CharacterCell(val id: String, val glyph: String, val level: Int, val introOrder: Int)

/** Projection minimale utilisée par le planificateur. */
data class CharacterRefRow(val id: String, val level: Int, val introOrder: Int, val strokeCount: Int)

data class CharacterDetail(
    val id: String, val glyph: String, val level: Int, val pinyin: String,
    val meanings: String, val strokeCount: Int, val radical: String?, val decomposition: String?
)

@Dao
interface CatalogDao {
    @Query("SELECT id, glyph, level, introOrder FROM characters WHERE level = :level ORDER BY introOrder")
    fun cellsForLevel(level: Int): Flow<List<CharacterCell>>

    @Query("SELECT id, glyph, level, pinyin, meanings, strokeCount, radical, decomposition FROM characters WHERE id = :id")
    suspend fun detail(id: String): CharacterDetail?

    @Query("SELECT * FROM character_graphics WHERE charId = :id")
    suspend fun graphics(id: String): CharacterGraphicsEntity?

    @Query("SELECT id, level, introOrder, strokeCount FROM characters WHERE level <= :maxLevel ORDER BY introOrder LIMIT :limit OFFSET :offset")
    suspend fun refsByIntroOrder(maxLevel: Int, limit: Int, offset: Int): List<CharacterRefRow>

    @Query("SELECT id, level, introOrder, strokeCount FROM characters WHERE id IN (:ids)")
    suspend fun refsFor(ids: List<String>): List<CharacterRefRow>

    @Query("SELECT id, glyph, level, introOrder FROM characters WHERE level = :level ORDER BY introOrder")
    suspend fun cellsForLevelOnce(level: Int): List<CharacterCell>

    @Query("SELECT COUNT(*) FROM characters WHERE level = :level")
    suspend fun countForLevel(level: Int): Int

    @Query(
        """SELECT v.* FROM vocabulary v
           INNER JOIN character_words w ON w.vocabId = v.id
           WHERE w.charId = :charId ORDER BY v.level, w.position LIMIT :limit"""
    )
    suspend fun wordsContaining(charId: String, limit: Int): List<VocabularyEntity>

    @Query("SELECT COUNT(*) FROM characters")
    suspend fun characterCount(): Int
}

@Database(
    entities = [CharacterEntity::class, CharacterGraphicsEntity::class, VocabularyEntity::class, CharacterWordEntity::class],
    version = 1,
    exportSchema = true
)
abstract class CatalogDatabase : RoomDatabase() {
    abstract fun catalog(): CatalogDao
}
