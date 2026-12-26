package fr.hanzicoach.data

import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.catalog.CharacterCell
import fr.hanzicoach.data.catalog.CharacterDetail
import fr.hanzicoach.data.catalog.CharacterEntity
import fr.hanzicoach.data.catalog.CharacterGraphicsEntity
import fr.hanzicoach.data.catalog.CharacterRefRow
import fr.hanzicoach.data.catalog.CharacterWordEntity
import fr.hanzicoach.data.catalog.ExamSentenceRow
import fr.hanzicoach.data.catalog.ExamWordRow
import fr.hanzicoach.data.catalog.LexiconCharacterRow
import fr.hanzicoach.data.catalog.SentenceEntity
import fr.hanzicoach.data.catalog.SentenceItemEntity
import fr.hanzicoach.data.catalog.VocabularyEntity
import fr.hanzicoach.data.catalog.WordCell
import fr.hanzicoach.data.catalog.WordRefRow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * `catalog.db` en mémoire, monté à partir des mêmes tables que la vraie base.
 *
 * Les projections y sont recalculées comme le SQL les calcule — l'ordre d'introduction qui place
 * devant ce que le standard fera tracer, le `written` d'un mot déduit du plus faible de ses
 * caractères, le `charCount` lu sur l'écriture du mot et non sur ses lignes de jointure. C'est ce
 * qui permet aux tests de `LearningRepository` de porter sur les règles de déblocage plutôt que
 * sur des listes posées à la main : on décrit un catalogue, et le faux en tire ce que le vrai en
 * tirerait.
 */
class FakeCatalogDao(
    private val characters: List<CharacterEntity> = emptyList(),
    private val vocabulary: List<VocabularyEntity> = emptyList(),
    private val links: List<CharacterWordEntity> = emptyList(),
    private val sentences: List<SentenceEntity> = emptyList(),
    private val sentenceItems: List<SentenceItemEntity> = emptyList(),
    private val graphics: List<CharacterGraphicsEntity> = emptyList()
) : CatalogDao {

    /** Combien de fois chaque page a été demandée : de quoi voir un parcours qui s'emballe. */
    val pageReads = mutableListOf<Pair<Int, Int>>()

    private fun CharacterEntity.ref() = CharacterRefRow(id, level, writeLevel, introOrder, strokeCount)

    private fun CharacterEntity.detail() =
        CharacterDetail(id, glyph, level, writeLevel, pinyin, meanings, strokeCount, radical, decomposition)

    private fun CharacterEntity.cell() = CharacterCell(id, glyph, level, writeLevel, introOrder)

    private val charById = characters.associateBy { it.id }

    /**
     * Les caractères d'un mot, dans l'ordre d'écriture, tels que la table de jointure les donne.
     *
     * Indexé une fois : les tests de pagination montent à plusieurs milliers de mots, et un
     * balayage des liens par mot y transformait un tri en quelques minutes de calcul.
     */
    private val componentsByWord: Map<String, List<CharacterEntity>> by lazy {
        links.groupBy { it.vocabId }.mapValues { (_, rows) ->
            rows.sortedBy { it.position }.mapNotNull { charById[it.charId] }
        }
    }

    private fun componentsOfWord(vocabId: String): List<CharacterEntity> =
        componentsByWord[vocabId].orEmpty()

    private fun writtenAt(vocabId: String, goalLevel: Int): Boolean {
        val parts = componentsOfWord(vocabId)
        // `MIN(CASE WHEN … THEN 1 ELSE 0 END)` : il suffit d'un caractère que le standard ne fait
        // pas tracer pour que le mot entier se contente d'être reconnu.
        return parts.isNotEmpty() && parts.all { it.writeLevel != null && it.writeLevel!! <= goalLevel }
    }

    /** Les mots à carte : glossables, de plus d'un caractère, et rattachés à au moins un caractère. */
    private fun cardWords() = vocabulary.filter {
        it.glossable && it.hanzi.length > 1 && componentsOfWord(it.id).isNotEmpty()
    }

    private fun VocabularyEntity.refAt(goalLevel: Int) =
        WordRefRow(id, level, hanzi.length, writtenAt(id, goalLevel))

    // --- Caractères ---------------------------------------------------------------------------

    override fun cellsForLevel(level: Int): Flow<List<CharacterCell>> =
        flowOf(characters.filter { it.level == level }.sortedBy { it.introOrder }.map { it.cell() })

    override suspend fun cellsForLevelOnce(level: Int): List<CharacterCell> =
        characters.filter { it.level == level }.sortedBy { it.introOrder }.map { it.cell() }

    override suspend fun detail(id: String): CharacterDetail? = charById[id]?.detail()

    override suspend fun graphics(id: String): CharacterGraphicsEntity? =
        graphics.firstOrNull { it.charId == id }

    override suspend fun refsOfLevel(level: Int): List<CharacterRefRow> =
        characters.filter { it.level == level }.sortedBy { it.introOrder }.map { it.ref() }

    override suspend fun refsFor(ids: List<String>): List<CharacterRefRow> =
        characters.filter { it.id in ids }.map { it.ref() }

    /**
     * L'ordre du curriculum : ce que le standard fera tracer d'ici au niveau visé passe devant,
     * puis l'ordre d'introduction.
     */
    override suspend fun refsByIntroOrder(
        maxLevel: Int, goalLevel: Int, limit: Int, offset: Int
    ): List<CharacterRefRow> {
        pageReads += limit to offset
        return characters.filter { it.level <= maxLevel }
            .sortedWith(
                compareBy<CharacterEntity> {
                    if (it.writeLevel != null && it.writeLevel!! <= goalLevel) 0 else 1
                }.thenBy { it.introOrder }
            )
            .drop(offset).take(limit).map { it.ref() }
    }

    override suspend fun writeDemandedIds(goalLevel: Int): List<String> =
        characters.filter { it.writeLevel != null && it.writeLevel!! <= goalLevel }.map { it.id }

    override suspend fun averageStrokeCount(maxLevel: Int): Double? =
        characters.filter { it.level <= maxLevel }.map { it.strokeCount }
            .takeIf { it.isNotEmpty() }?.average()

    override suspend fun averageWordLength(maxLevel: Int): Double? =
        vocabulary.filter { it.level <= maxLevel }.map { it.hanzi.length }
            .takeIf { it.isNotEmpty() }?.average()

    override suspend fun detailsForGlyphs(glyphs: List<String>): List<CharacterDetail> =
        characters.filter { it.glyph in glyphs }.map { it.detail() }

    override suspend fun rivalCharacters(level: Int, exclude: String, limit: Int): List<CharacterEntity> =
        characters.filter { it.level == level && it.id != exclude }.take(limit)

    // --- Vocabulaire --------------------------------------------------------------------------

    override suspend fun wordDetail(id: String): VocabularyEntity? = vocabulary.firstOrNull { it.id == id }

    override suspend fun charactersOfWord(vocabId: String): List<CharacterEntity> =
        componentsOfWord(vocabId)

    override suspend fun wordCardsOfLevel(level: Int, goalLevel: Int): List<WordRefRow> =
        cardWords().filter { it.level == level }
            // `HAVING MAX(c.level) <= :level` : un mot dont un caractère appartient au niveau
            // suivant n'est pas une carte de ce niveau-ci.
            .filter { word -> componentsOfWord(word.id).all { it.level <= level } }
            .map { it.refAt(goalLevel) }

    override suspend fun wordRefsByLevel(
        maxLevel: Int, goalLevel: Int, limit: Int, offset: Int
    ): List<WordRefRow> {
        pageReads += limit to offset
        return cardWords().filter { it.level <= maxLevel }
            .sortedWith(
                compareBy<VocabularyEntity> { it.level }
                    .thenBy { word -> componentsOfWord(word.id).maxOf { it.introOrder } }
                    .thenBy { it.id }
            )
            .drop(offset).take(limit).map { it.refAt(goalLevel) }
    }

    override suspend fun wordRefsFor(ids: List<String>, goalLevel: Int): List<WordRefRow> =
        vocabulary.filter { it.id in ids && componentsOfWord(it.id).isNotEmpty() }
            .map { it.refAt(goalLevel) }

    override fun wordCellsForLevel(level: Int, goalLevel: Int): Flow<List<WordCell>> =
        flowOf(cardWords().filter { it.level == level }.map {
            WordCell(it.id, it.hanzi, it.pinyin, it.meanings, it.level, writtenAt(it.id, goalLevel))
        })

    override suspend fun lexiconCharacters(): List<LexiconCharacterRow> =
        characters.sortedWith(compareBy({ it.level }, { it.introOrder })).map {
            LexiconCharacterRow(it.id, it.glyph, it.level, it.writeLevel, it.pinyin, it.meanings, it.introOrder)
        }

    override suspend fun lexiconWords(goalLevel: Int): List<WordCell> =
        cardWords().sortedBy { it.level }.map {
            WordCell(it.id, it.hanzi, it.pinyin, it.meanings, it.level, writtenAt(it.id, goalLevel))
        }

    override suspend fun rivalBlankWords(maxLevel: Int, length: Int, exclude: String, limit: Int): List<String> =
        vocabulary.filter { it.level <= maxLevel && it.hanzi.length == length && it.hanzi != exclude && it.glossable }
            .map { it.hanzi }.take(limit)

    override suspend fun rivalWords(maxLevel: Int, length: Int, exclude: String, limit: Int): List<VocabularyEntity> =
        vocabulary.filter { it.level <= maxLevel && it.hanzi.length == length && it.hanzi != exclude && it.glossable }
            .take(limit)

    override suspend fun wordsContaining(charId: String, limit: Int): List<VocabularyEntity> {
        val ids = links.filter { it.charId == charId }.map { it.vocabId }
        return vocabulary.filter { it.id in ids }.take(limit)
    }

    override suspend fun readingsOf(hanzi: String): List<String> =
        vocabulary.filter { it.hanzi == hanzi }.map { it.pinyin }.distinct()

    override suspend fun componentsOf(ids: List<String>): List<CharacterWordEntity> =
        links.filter { it.vocabId in ids }

    // --- Phrases ------------------------------------------------------------------------------

    override suspend fun sentenceRefsByLevel(
        maxLevel: Int, limit: Int, offset: Int
    ): List<fr.hanzicoach.data.catalog.SentenceRefRow> {
        pageReads += limit to offset
        return sentences.filter { it.level <= maxLevel }
            .mapNotNull { sentence ->
                val blank = vocabulary.firstOrNull { it.id == sentence.blankVocabId } ?: return@mapNotNull null
                sentence to blank
            }
            .sortedWith(
                compareBy<Pair<SentenceEntity, VocabularyEntity>> { it.first.level }
                    .thenBy { it.first.hanzi.length }
                    .thenBy { it.first.id }
            )
            .drop(offset).take(limit)
            .map { (sentence, blank) ->
                fr.hanzicoach.data.catalog.SentenceRefRow(
                    sentence.id, sentence.level, sentence.blankVocabId,
                    blank.glossable, sentence.blankLength
                )
            }
    }

    override suspend fun sentenceDetail(id: String): SentenceEntity? = sentences.firstOrNull { it.id == id }

    override suspend fun sentenceIdsIn(ids: List<String>): List<String> =
        sentences.filter { it.id in ids }.map { it.id }

    override suspend fun itemsOf(ids: List<String>): List<SentenceItemEntity> =
        sentenceItems.filter { it.sentenceId in ids }

    override suspend fun examSentences(maxLevel: Int, limit: Int): List<ExamSentenceRow> =
        sentences.filter { it.level <= maxLevel }.take(limit).mapNotNull { sentence ->
            val blank = vocabulary.firstOrNull { it.id == sentence.blankVocabId } ?: return@mapNotNull null
            ExamSentenceRow(
                sentence.id, sentence.hanzi, sentence.french,
                sentence.blankStart, sentence.blankLength, blank.hanzi
            )
        }

    override suspend fun examWords(maxLevel: Int, limit: Int): List<ExamWordRow> =
        vocabulary.filter { it.level <= maxLevel }.take(limit).map { ExamWordRow(it.id, it.hanzi) }
}
