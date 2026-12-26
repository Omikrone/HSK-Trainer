package fr.hanzicoach.ui.characters

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.catalog.CharacterDetail
import fr.hanzicoach.data.catalog.VocabularyEntity
import fr.hanzicoach.data.progress.MasteryRow
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.domain.HskDemand
import fr.hanzicoach.domain.LearningState
import fr.hanzicoach.domain.Meanings
import fr.hanzicoach.domain.Skill
import fr.hanzicoach.domain.StudyDay
import fr.hanzicoach.ui.ItemStage
import fr.hanzicoach.ui.stageOf
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Une pastille de la fiche qui en ouvre une autre : un mot du caractère, ou un caractère du mot. */
data class SheetLink(val id: String, val hanzi: String, val meaning: String)

/** Une tuile de « Composé de » : un composant, et son sens s'il est au catalogue (sinon vide). */
data class SheetPart(val glyph: String, val meaning: String)

/**
 * « Acquis », pour un caractère seulement : le sens, le ton et l'écriture, chacun à son étape.
 * [writingDemanded] est faux quand le HSK visé ([horizon]) ne demande pas de l'écrire.
 */
data class SheetSkills(
    val meaning: ItemStage,
    val tone: ItemStage,
    val writing: ItemStage,
    val writingDemanded: Boolean,
    val horizon: Int
)

/**
 * La fiche d'un caractère ou d'un mot. Une fiche chargée dont [hanzi] est vide est introuvable :
 * l'identifiant n'est ni un caractère ni un mot du catalogue.
 */
data class SheetUiState(
    val loading: Boolean = true,
    val itemId: String? = null,
    val isWord: Boolean = false,
    val hanzi: String = "",
    val pinyin: String = "",
    val meanings: String = "",
    val stage: ItemStage = ItemStage.NEW,
    val due: String = "",
    val parts: List<SheetPart> = emptyList(),
    val links: List<SheetLink> = emptyList(),
    val skills: SheetSkills? = null,
    val strokesJson: String = "[]",
    val mediansJson: String = "[]"
)

/** Sert les fiches des caractères et celles des mots : le nom vient du temps des seuls caractères. */
class CharacterSheetViewModel(
    private val catalog: CatalogDao,
    private val progress: ProgressDao,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _state = MutableStateFlow(SheetUiState())
    val state: StateFlow<SheetUiState> = _state.asStateFlow()

    private var loading: Job? = null

    /**
     * Le modèle survit à la fiche : sans remise à zéro, ouvrir 大 après 人 montrait 人 tout entier
     * le temps du chargement. Deux chargements croisés ne laissent gagner que le dernier.
     */
    fun load(itemId: String) {
        loading?.cancel()
        if (_state.value.itemId != itemId) _state.value = SheetUiState()
        loading = viewModelScope.launch {
            val horizon = HskDemand.horizon(settingsRepository.settings.first().goalLevel)
            val rows = progress.masteryFor(itemId)
            val character = catalog.detail(itemId)
            val word = if (character == null) catalog.wordDetail(itemId) else null
            _state.value = when {
                character != null -> characterSheet(character, rows, horizon)
                word != null -> wordSheet(word, rows, horizon)
                else -> SheetUiState(loading = false, itemId = itemId)
            }
        }
    }

    /** Même demande que le Lexique : l'écriture si le HSK visé la demande, sinon la lecture. */
    private suspend fun characterSheet(detail: CharacterDetail, rows: List<MasteryRow>, horizon: Int): SheetUiState {
        val demand = HskDemand.of(detail.writeLevel, horizon)
        val graphics = catalog.graphics(detail.id)
        // Un seul composant connu ne dit pas de quoi le caractère est fait : pas de « Composé de ».
        val glyphs = decompositionParts(detail.glyph, detail.decomposition).takeIf { it.size >= 2 }.orEmpty()
        val known: Map<String, CharacterDetail> =
            if (glyphs.isEmpty()) emptyMap() else catalog.detailsForGlyphs(glyphs).associateBy { it.glyph }
        // Le caractère seul, les particules et les classificateurs n'apprennent rien ici.
        val words = catalog.wordsContaining(detail.id, limit = 20)
            .filter { it.glossable && it.hanzi.codePointCount(0, it.hanzi.length) > 1 }
            .take(MAX_WORDS)
        val meaningSkills = HskDemand.satisfiedBy(Skill.RECOGNITION).map { it.name }
        return SheetUiState(
            loading = false,
            itemId = detail.id,
            hanzi = detail.glyph,
            pinyin = detail.pinyin,
            meanings = detail.meanings,
            stage = stageOf(rows, demand),
            due = dueText(rows, demand, Instant.now()),
            parts = glyphs.map { glyph -> SheetPart(glyph, known[glyph]?.let { Meanings.first(it.meanings) }.orEmpty()) },
            links = words.map { SheetLink(it.id, it.hanzi, Meanings.first(it.meanings)) },
            skills = SheetSkills(
                meaning = stageOf(rows.filter { it.skill in meaningSkills }, Skill.RECOGNITION),
                tone = stageOf(rows.filter { it.skill == Skill.TONE.name }, Skill.TONE),
                writing = stageOf(rows.filter { it.skill == Skill.WRITING.name }, Skill.WRITING),
                writingDemanded = demand == Skill.WRITING,
                horizon = horizon
            ),
            strokesJson = graphics?.strokesJson ?: "[]",
            mediansJson = graphics?.mediansJson ?: "[]"
        )
    }

    /** Un mot est demandé à l'écrit quand tous ses caractères le sont, comme dans le Lexique. */
    private suspend fun wordSheet(word: VocabularyEntity, rows: List<MasteryRow>, horizon: Int): SheetUiState {
        val characters = catalog.charactersOfWord(word.id)
        val written = characters.isNotEmpty() && characters.all { c -> c.writeLevel?.let { it <= horizon } == true }
        val demand = if (written) Skill.WORD_PRODUCTION else Skill.RECOGNITION
        return SheetUiState(
            loading = false,
            itemId = word.id,
            isWord = true,
            hanzi = word.hanzi,
            pinyin = word.pinyin,
            meanings = word.meanings,
            stage = stageOf(rows, demand),
            due = dueText(rows, demand, Instant.now()),
            links = characters.map { SheetLink(it.id, it.glyph, Meanings.first(it.meanings)) }
        )
    }

    companion object {
        private const val MAX_WORDS = 6

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                CharacterSheetViewModel(container.catalog, container.progress, container.settings)
            }
        }
    }
}

/**
 * Les composants d'un caractère, lus dans sa décomposition (« ⿰亻也 » donne 亻 et 也) : sans les
 * signes de disposition, ni les « ？ » des parties inconnues, ni le caractère lui-même, chacun une
 * fois. Lu par point de code, comme [fr.hanzicoach.domain.CloseRivals] : des composants sortent du
 * plan de base.
 */
internal fun decompositionParts(glyph: String, decomposition: String?): List<String> {
    if (decomposition.isNullOrBlank()) return emptyList()
    val parts = LinkedHashSet<String>()
    var index = 0
    while (index < decomposition.length) {
        val point = decomposition.codePointAt(index)
        index += Character.charCount(point)
        if (point in 0x2FF0..0x2FFF || point == '？'.code || point == '?'.code || Character.isWhitespace(point)) continue
        val part = String(Character.toChars(point))
        if (part != glyph) parts += part
    }
    return parts.toList()
}

/**
 * La ligne qui donne le « ↻ » de la fiche : s'il en a une, celle qui rend l'élément fragile (la plus
 * proche), sinon celle qui fixe son étape, comme [stageOf].
 */
internal fun referenceRow(rows: List<MasteryRow>, demanded: Skill): MasteryRow? {
    if (rows.isEmpty()) return null
    val struggling = rows.filter { it.lapses >= LearningState.LAPSES_BEFORE_STRUGGLING && it.lastMissed }
    if (struggling.isNotEmpty()) return struggling.minBy { it.dueEpochMillis }
    val satisfying = HskDemand.satisfiedBy(demanded).map { it.name }
    return rows.filter { it.skill in satisfying }.maxByOrNull { it.stabilityDays }
        ?: rows.minBy { it.dueEpochMillis }
}

/**
 * Le petit texte à côté de l'étape : « à apprendre », ou la prochaine révision (« ↻ demain »,
 * « ↻ 5 jours »), suivie des ratés s'il y en a. En journées d'étude, de 4 h à 4 h (voir
 * [StudyDay]), celles de la séance : une échéance à vingt heures d'ici, mais demain, n'est pas
 * « aujourd'hui ».
 */
internal fun dueText(
    rows: List<MasteryRow>,
    demanded: Skill,
    now: Instant,
    zone: ZoneId = ZoneId.systemDefault()
): String {
    val due = nextReview(rows, demanded, now, zone) ?: return "à apprendre"
    val lapses = rows.maxOf { it.lapses }
    return if (lapses > 0) "$due · raté $lapses×" else due
}

/**
 * La prochaine révision seule (« ↻ demain »), sans les ratés, ou null pour un objet jamais vu.
 * Voir [dueText].
 */
internal fun nextReview(
    rows: List<MasteryRow>,
    demanded: Skill,
    now: Instant,
    zone: ZoneId = ZoneId.systemDefault()
): String? {
    val row = referenceRow(rows, demanded) ?: return null
    val days = ChronoUnit.DAYS.between(
        StudyDay.of(now, zone),
        StudyDay.of(Instant.ofEpochMilli(row.dueEpochMillis), zone)
    )
    return when {
        days <= 0L -> "↻ aujourd'hui"
        days == 1L -> "↻ demain"
        days < 14L -> "↻ $days jours"
        days < 60L -> "↻ ${days / 7} semaines"
        else -> "↻ ${days / 30} mois"
    }
}
