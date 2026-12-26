package fr.hanzicoach.ui.lexicon

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.progress.MasteryRow
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.domain.HskDemand
import fr.hanzicoach.domain.ItemType
import fr.hanzicoach.domain.LevelProgression
import fr.hanzicoach.domain.Meanings
import fr.hanzicoach.domain.Skill
import fr.hanzicoach.ui.ItemStage
import fr.hanzicoach.ui.stageOf
import fr.hanzicoach.ui.struggles
import java.text.Normalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Les trois vues du lexique. */
enum class LexiconSegment(val label: String) {
    CHARACTERS("Caractères"),
    WORDS("Mots"),
    RETAKE("À reprendre"),
}

/** Une case de la grille : un caractère ou un mot. */
data class LexiconItem(
    val id: String,
    val isWord: Boolean,
    val hanzi: String,
    /** Pinyin numéroté pour un caractère (« tian1 »), accentué pour un mot. */
    val pinyin: String,
    /** Premier sens français, vide s'il n'y en a pas. */
    val meaning: String,
    val level: Int,
    val stage: ItemStage,
)

data class LexiconUiState(
    val loading: Boolean = true,
    val segment: LexiconSegment = LexiconSegment.CHARACTERS,
    val level: Int = 1,
    val query: String = "",
    val items: List<LexiconItem> = emptyList(),
) {
    /** Les pastilles HSK ne servent qu'hors recherche et hors « À reprendre ». */
    val showsLevels: Boolean get() = query.isBlank() && segment != LexiconSegment.RETAKE
}

/**
 * Lexique : caractères et mots de tous les niveaux, une recherche (hanzi, pinyin sans
 * tons ou français sans accents), et « À reprendre » (même règle que l'accueil).
 *
 * Le catalogue est lu une fois par horizon d'objectif ; la maîtrise est relue à chaque
 * retour sur l'onglet.
 */
class LexiconViewModel(
    private val catalog: CatalogDao,
    private val progress: ProgressDao,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    /** Texte du champ de recherche, lu directement par le champ (pas de saut du curseur). */
    var query by mutableStateOf("")
        private set

    private val queryFlow = MutableStateFlow("")
    private val segment = MutableStateFlow(LexiconSegment.CHARACTERS)

    /** 0 tant que le niveau de départ (celui du jour) n'est pas connu. */
    private val level = MutableStateFlow(0)
    private val source = MutableStateFlow<Source?>(null)

    private var cache: CatalogCache? = null
    private var refreshJob: Job? = null

    val state: StateFlow<LexiconUiState> =
        combine(source, segment, level, queryFlow) { source, segment, level, query ->
            build(source, segment, level, query)
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LexiconUiState())

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val settings = settingsRepository.settings.first()
            if (level.value == 0) {
                level.value = settings.targetLevel.coerceIn(1, LevelProgression.LAST_LEVEL)
            }
            val horizon = HskDemand.horizon(settings.goalLevel)
            val base = cache?.takeIf { it.horizon == horizon } ?: loadCatalog(horizon).also { cache = it }
            val characterRows = progress.masteryAll(ItemType.CHARACTER.name).groupBy { it.itemId }
            val wordRows = progress.masteryAll(ItemType.WORD.name).groupBy { it.itemId }
            source.value = withContext(Dispatchers.Default) {
                Source(
                    characters = base.characters.map { it.toEntry(characterRows[it.id].orEmpty()) },
                    words = base.words.map { it.toEntry(wordRows[it.id].orEmpty()) },
                )
            }
        }
    }

    fun search(value: String) {
        query = value
        queryFlow.value = value
    }

    fun selectSegment(value: LexiconSegment) {
        segment.value = value
    }

    fun selectLevel(value: Int) {
        level.value = value.coerceIn(1, LevelProgression.LAST_LEVEL)
    }

    private suspend fun loadCatalog(horizon: Int): CatalogCache {
        val characters = catalog.lexiconCharacters()
        val words = catalog.lexiconWords(horizon)
        return withContext(Dispatchers.Default) {
            CatalogCache(
                horizon = horizon,
                characters = characters.mapIndexed { index, row ->
                    Base(
                        id = row.id,
                        isWord = false,
                        hanzi = row.glyph,
                        pinyin = row.pinyin,
                        meanings = row.meanings,
                        level = row.level,
                        order = index,
                        demand = HskDemand.of(row.writeLevel, horizon),
                    )
                },
                words = words.mapIndexed { index, row ->
                    Base(
                        id = row.id,
                        isWord = true,
                        hanzi = row.hanzi,
                        pinyin = row.pinyin,
                        meanings = row.meanings,
                        level = row.level,
                        // Après tous les caractères : à niveau égal, les caractères passent avant.
                        order = characters.size + index,
                        demand = if (row.written) Skill.WORD_PRODUCTION else Skill.RECOGNITION,
                    )
                },
            )
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                LexiconViewModel(container.catalog, container.progress, container.settings)
            }
        }
    }
}

/** Ce que le catalogue dit d'une entrée, avec ses clés de recherche déjà calculées. */
private class Base(
    val id: String,
    val isWord: Boolean,
    val hanzi: String,
    val pinyin: String,
    meanings: String,
    val level: Int,
    val order: Int,
    val demand: Skill,
) {
    val meaning: String = Meanings.first(meanings)
    val pinyinKeys: List<String> = pinyinVariants(pinyin)
    val meaningKeys: List<String> = Meanings.parts(meanings).map { fold(it).trim() }.filter { it.isNotEmpty() }
    val meaningWords: List<String> =
        meaningKeys.flatMap { it.split(WORD_SPLIT) }.filter { it.isNotEmpty() }.distinct()

    fun toEntry(rows: List<MasteryRow>): Entry = Entry(
        base = this,
        item = LexiconItem(
            id = id,
            isWord = isWord,
            hanzi = hanzi,
            pinyin = pinyin,
            meaning = meaning,
            level = level,
            stage = stageOf(rows, demand),
        ),
        struggling = rows.struggles(),
    )
}

private class CatalogCache(val horizon: Int, val characters: List<Base>, val words: List<Base>)

private class Entry(val base: Base, val item: LexiconItem, val struggling: Boolean)

private class Source(val characters: List<Entry>, val words: List<Entry>)

private fun build(source: Source?, segment: LexiconSegment, level: Int, query: String): LexiconUiState {
    val shownLevel = level.coerceIn(1, LevelProgression.LAST_LEVEL)
    if (source == null) {
        return LexiconUiState(loading = true, segment = segment, level = shownLevel, query = query)
    }
    val pool = when (segment) {
        LexiconSegment.CHARACTERS -> source.characters
        LexiconSegment.WORDS -> source.words
        LexiconSegment.RETAKE -> (source.characters + source.words).filter { it.struggling }
    }
    val search = Search.of(query)
    val entries = when {
        search != null -> pool
            .mapNotNull { entry -> search.rank(entry.base)?.let { rank -> rank to entry } }
            .sortedWith(compareBy({ it.first }, { it.second.base.level }, { it.second.base.order }))
            .map { it.second }
        segment == LexiconSegment.RETAKE ->
            pool.sortedWith(compareBy({ it.base.level }, { it.base.order }))
        else -> pool.filter { it.base.level == shownLevel }
    }
    return LexiconUiState(
        loading = false,
        segment = segment,
        level = shownLevel,
        query = query,
        items = entries.map { it.item },
    )
}

/**
 * Recherche : des hanzi cherchent dans les hanzi ; sinon, la saisie est comparée au pinyin
 * (sans tons ni espaces, v ou ü = u) et aux sens français (sans accents).
 * Rang 0 = égal, 1 = début (d'un mot pour le français), 2 = contenu ; null = absent.
 */
private class Search(private val han: String, private val pinyin: String, private val french: String) {

    fun rank(base: Base): Int? =
        if (han.isNotEmpty()) hanziRank(base) else minOfNotNull(pinyinRank(base), meaningRank(base))

    private fun hanziRank(base: Base): Int? = when {
        base.hanzi == han -> 0
        base.isWord && base.hanzi.startsWith(han) -> 1
        base.isWord && base.hanzi.contains(han) -> 2
        han.contains(base.hanzi) -> if (base.isWord) 2 else 1
        else -> null
    }

    private fun pinyinRank(base: Base): Int? {
        if (pinyin.isEmpty()) return null
        return best(base.pinyinKeys) { key ->
            when {
                key == pinyin -> 0
                key.startsWith(pinyin) -> 1
                key.contains(pinyin) -> 2
                else -> null
            }
        }
    }

    private fun meaningRank(base: Base): Int? {
        if (french.isEmpty()) return null
        val parts = best(base.meaningKeys) { part ->
            when {
                part == french -> 0
                part.startsWith(french) -> 1
                part.contains(french) -> 2
                else -> null
            }
        }
        if (parts != null && parts <= 1) return parts
        return if (base.meaningWords.any { it.startsWith(french) }) 1 else parts
    }

    companion object {
        fun of(query: String): Search? {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return null
            val han = trimmed.filter { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
            return if (han.isNotEmpty()) {
                Search(han = han, pinyin = "", french = "")
            } else {
                Search(han = "", pinyin = pinyinKey(trimmed), french = fold(trimmed).trim())
            }
        }
    }
}

private val MARKS = Regex("\\p{M}+")
private val WORD_SPLIT = Regex("[^\\p{L}\\p{N}]+")

/** Minuscules sans accents : « Cœur » → « coeur », « nǚ » → « nu ». */
private fun fold(value: String): String =
    MARKS.replace(Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD), "")
        .replace("œ", "oe")
        .replace("æ", "ae")

/** Pinyin réduit à ses lettres : « nǚ’ér » → « nuer », « yi1 » → « yi », « lüe » → « lue ». */
private fun pinyinKey(value: String): String =
    fold(value).replace('v', 'u').filter { it in 'a'..'z' }

/** La forme entière, puis chaque variante (« shéi/shuí » → sheishui, shei, shui). */
private fun pinyinVariants(pinyin: String): List<String> =
    (listOf(pinyinKey(pinyin)) + pinyin.split('/', ',', ';').map(::pinyinKey))
        .filter { it.isNotEmpty() }
        .distinct()

private inline fun best(keys: List<String>, score: (String) -> Int?): Int? {
    var best: Int? = null
    for (key in keys) {
        val value = score(key) ?: continue
        if (best == null || value < best) best = value
        if (best == 0) break
    }
    return best
}

private fun minOfNotNull(a: Int?, b: Int?): Int? = when {
    a == null -> b
    b == null -> a
    else -> minOf(a, b)
}
