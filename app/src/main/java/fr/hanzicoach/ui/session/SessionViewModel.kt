package fr.hanzicoach.ui.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.LearningRepository
import fr.hanzicoach.data.ReviewRecorder
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.catalog.CharacterDetail
import fr.hanzicoach.data.catalog.CharacterEntity
import fr.hanzicoach.data.catalog.VocabularyEntity
import fr.hanzicoach.domain.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Tout ce qu'il faut pour afficher une carte, chargé à la demande.
 *
 * Scellée parce que les natures de carte n'ont pas la même matière : un caractère a un glyphe,
 * un radical et une décomposition, un mot a une glose française et autant de cases à tracer
 * qu'il compte de caractères. Ce que les deux ont en commun — de quoi amorcer un état FSRS et
 * estimer une note — remonte ici, si bien qu'aucun appelant n'a besoin de savoir laquelle il
 * tient tant qu'il ne dessine pas l'écran.
 */
sealed interface LoadedCard {
    val card: Card

    /** Niveau HSK de l'objet révisé : c'est lui qu'un nouvel état FSRS porte. */
    val level: Int

    /** Traits à produire en tout, sur lesquels la note se mesure. */
    val strokeCount: Int
}

/** Une carte de caractère : un glyphe, un modèle de tracé. */
data class CharacterCard(
    override val card: Card,
    val detail: CharacterDetail,
    val strokesJson: String,
    val mediansJson: String,
    /** Mots courants contenant ce caractère, pour donner du contexte. */
    val examples: List<String> = emptyList()
) : LoadedCard {
    override val level: Int get() = detail.level
    override val strokeCount: Int get() = detail.strokeCount
}

/**
 * Une carte de reconnaissance : le glyphe est montré, son sens est à retrouver parmi quatre.
 *
 * C'est la compétence que le triage déclare d'un simple appui, et la seule qui ne demande pas
 * d'écrire. Elle est posée en choix multiple faute de mieux : taper le français est exclu — les
 * gloses ne sont pas assez normalisées pour être exigées au mot près — et se déclarer soi-même
 * « je le savais » ne mesure rien. Quatre propositions, en revanche, se comptent : chaque
 * mauvaise réponse est une hésitation constatée, et la troisième ne laisse plus rien à deviner.
 *
 * `strokeCount` vaut 1, comme pour les cartes qui se répondent sans tracer : [GradeEstimator]
 * rapporte les erreurs à ce nombre, et il n'y a pas de trait à compter ici.
 */
data class RecognitionCard(
    override val card: Card,
    val glyph: String,
    /**
     * Lecture de l'objet, montrée avec la correction et jamais avant — sauf en découverte, où
     * c'est justement ce qu'on enseigne : la question porte sur le sens, mais on ne quitte pas un
     * caractère sans savoir comment il se dit.
     */
    val pinyin: String,
    /** Les propositions dans l'ordre d'affichage, la bonne comprise. */
    val options: List<String>,
    val answer: String,
    override val level: Int,
    /**
     * Tous les sens, et des mots qui emploient le caractère : la matière du temps d'enseignement.
     *
     * Une carte de reconnaissance n'en avait pas besoin tant qu'elle ne servait qu'à interroger.
     * Elle enseigne désormais aussi — c'est par elle qu'on découvre les caractères dont le
     * standard ne demande jamais le tracé —, et une découverte qui poserait la question sans avoir
     * rien montré ne serait qu'une devinette.
     */
    val meanings: String = "",
    val examples: List<String> = emptyList()
) : LoadedCard {
    override val strokeCount: Int get() = 1
}

/**
 * « Retrouver » : le sens est montré, on choisit le caractère — ou le mot — parmi des voisins.
 *
 * C'est le sens inverse de [RecognitionCard], et c'est lui qui donne sa première note à une
 * nouveauté : la découverte montre et fait tracer, mais seul ce rappel, quelques cartes plus loin,
 * dit si quelque chose est resté. Un essai, pas davantage : un deuxième choix parmi quatre ne
 * mesurerait plus que l'élimination.
 *
 * Le pinyin n'est montré qu'avec la correction : des voisins qui ne se lisent pas pareil se
 * départageraient à l'oreille, et ce n'est pas ce qu'on demande.
 */
data class RecallCard(
    override val card: Card,
    /** Le caractère ou le mot à retrouver. */
    val answer: String,
    val pinyin: String,
    /** La question : les sens de l'objet, bruts, tels que le catalogue les donne. */
    val meanings: String,
    /** Les propositions dans l'ordre d'affichage, la bonne comprise. */
    val options: List<String>,
    override val level: Int,
    /** Pour chaque leurre, son propre sens : ce qu'on montre quand on l'a choisi. */
    val explanations: Map<String, String> = emptyMap()
) : LoadedCard {
    override val strokeCount: Int get() = 1
}

/**
 * « Paires » : l'objet révisé et trois voisins à gauche, leurs sens mêlés à droite, à relier.
 *
 * C'est la révision du sens d'un objet déjà solide ([Card.pairs]) : choisir un sens parmi quatre
 * ne lui apprend plus grand-chose, relier quatre objets à leurs sens le fait revoir parmi d'autres
 * et coûte à peine plus. Seul l'objet dû est noté : ses voisins sont tirés au chargement, sans
 * échéance à eux, et une erreur entre deux voisins ne dit rien de lui. Le pinyin n'est montré
 * qu'avec la correction, comme pour « Sens » : la colonne de gauche ne montre que les caractères.
 *
 * [strokeCount] vaut 1 comme pour les autres cartes de choix ; [links] donne à
 * [fr.hanzicoach.domain.GradeEstimator.fastMillis] le nombre de liens à faire, qui fixe le seuil
 * de « facile ».
 */
data class PairsCard(
    override val card: Card,
    /** L'objet révisé, le seul qui soit noté. */
    val glyph: String,
    val pinyin: String,
    /** Sa glose, telle qu'elle s'affiche dans la colonne des sens. */
    val answer: String,
    override val level: Int,
    /** La colonne de gauche, dans l'ordre d'affichage : l'objet et ses voisins. */
    val items: List<String>,
    /** La colonne de droite, dans l'ordre d'affichage : les gloses des mêmes, mêlées. */
    val senses: List<String>,
    /** Pour chaque objet de la colonne de gauche, sa glose. */
    val pairs: Map<String, String>
) : LoadedCard {
    override val strokeCount: Int get() = 1

    /** Liens à faire : un par objet. */
    val links: Int get() = items.size
}

/** Une case de la carte mot : un caractère du mot et son modèle. */
data class WordBox(val detail: CharacterDetail, val strokesJson: String, val mediansJson: String)

/**
 * Une carte de vocabulaire : le sens français est donné, le mot chinois se trace case par case.
 *
 * Ce qui s'apprend ici est l'association du sens à la suite de caractères, pas leur tracé : tous
 * sont déjà validés en écriture, sans quoi le mot ne serait pas proposé. Sa découverte n'en passe
 * pas moins par le modèle, comme celle d'un caractère — savoir écrire 一, 点 et 儿 ne dit pas que
 * « un peu » s'écrit 一点儿, et sans ce temps-là la carte demandait d'écrire un mot que rien
 * n'avait montré.
 */
data class WordCard(
    override val card: Card,
    val hanzi: String,
    val pinyin: String,
    val meanings: String,
    override val level: Int,
    val boxes: List<WordBox>
) : LoadedCard {
    override val strokeCount: Int get() = boxes.sumOf { it.detail.strokeCount }
}

/**
 * Une carte de prononciation : l'objet est montré, sa lecture est à taper.
 *
 * Elle vaut pour un caractère comme pour un mot — c'est la même compétence, et le même clavier
 * latin, sans le changement d'IME qu'imposent les phrases à trou.
 *
 * `readings` en porte plusieurs pour les caractères polyphoniques : hors contexte, 行 se lit
 * aussi bien `xíng` que `háng`, et n'en accepter qu'une reviendrait à sanctionner une réponse
 * juste. `strokeCount` vaut le nombre de caractères montrés : la note déduite y rapporte les
 * erreurs, une réponse tapée n'ayant pas de traits à compter.
 *
 * `choices` porte les lectures à toucher au lieu de taper, la bonne et la même au ton près (voir
 * [PinyinDistractor]) : quatre tant que l'objet est fragile (« Son », [Card.choices]), deux en
 * reprise. Vide, la lecture se tape comme d'habitude.
 */
data class PinyinCard(
    override val card: Card,
    val hanzi: String,
    val readings: List<String>,
    val meanings: String,
    override val level: Int,
    val choices: List<String> = emptyList()
) : LoadedCard {
    override val strokeCount: Int get() = hanzi.length
}

/**
 * Une phrase authentique dont un mot est masqué, à toucher parmi d'autres ou à saisir au clavier.
 *
 * `strokeCount` vaut le nombre de caractères attendus et non un nombre de traits : c'est à lui
 * que [GradeEstimator] rapporte les erreurs, une réponse au clavier n'ayant pas de traits à
 * compter.
 */
data class ClozeCard(
    override val card: Card,
    val hanzi: String,
    val french: String,
    override val level: Int,
    val blankStart: Int,
    val blankLength: Int,
    /** Pinyin et sens du mot masqué : montrés après la réponse seulement, ils la donneraient. */
    val answerPinyin: String = "",
    val answerMeaning: String = "",
    /**
     * Le bon mot et des leurres de même longueur, à toucher au lieu de taper : quatre étiquettes
     * tant que la phrase n'est pas maîtrisée ([Card.choices]), deux en reprise. Vide pour une
     * phrase maîtrisée, qui se tape, ou quand le catalogue n'a pas de leurre à proposer.
     */
    val choices: List<String> = emptyList()
) : LoadedCard {
    override val strokeCount: Int get() = blankLength

    val answer: String get() = hanzi.substring(blankStart, blankStart + blankLength)
    val before: String get() = hanzi.take(blankStart)
    val after: String get() = hanzi.substring(blankStart + blankLength)
}

/** La réponse d'une carte telle que la correction la montre : caractères, pinyin, français. */
data class ShownAnswer(val hanzi: String, val pinyin: String, val french: String)

/**
 * Réponse à montrer pour cette carte. Une seule définition pour la correction et pour la liste
 * « À revoir » de l'écran de fin : les deux disent la même chose du même objet.
 */
fun LoadedCard.shownAnswer(): ShownAnswer = when (this) {
    is CharacterCard -> ShownAnswer(detail.glyph, detail.pinyin, Meanings.first(detail.meanings))
    is RecognitionCard -> ShownAnswer(glyph, pinyin, answer)
    is RecallCard -> ShownAnswer(answer, pinyin, Meanings.first(meanings))
    is PairsCard -> ShownAnswer(glyph, pinyin, answer)
    is WordCard -> ShownAnswer(hanzi, pinyin, Meanings.first(meanings))
    is PinyinCard -> ShownAnswer(hanzi, readings.joinToString(" / "), Meanings.first(meanings))
    is ClozeCard -> ShownAnswer(answer, answerPinyin, answerMeaning)
}

/**
 * Ce qu'on est venu faire. La séance du jour construit l'acquisition et l'enregistre ; la
 * révision libre ne fait que rejouer, sans écrire un seul état FSRS.
 */
enum class SessionMode {
    /** La séance composée par le planificateur : découverte, vérification, révision. */
    DAILY,

    /**
     * « Encore 5 min » lancé depuis l'accueil : la même chose que le bouton de l'écran de fin
     * (voir [SessionViewModel.more]). Ce n'est pas un entraînement — la suite de la journée,
     * quand il en reste, s'enregistre comme la séance du jour.
     */
    MORE,

    /** Reprise libre de ce qui est déjà connu, toutes compétences, les plus fragiles d'abord. */
    PRACTICE;

    val isPractice: Boolean get() = this == PRACTICE
}

data class SessionUiState(
    val mode: SessionMode = SessionMode.DAILY,
    val loading: Boolean = true,
    val plan: SessionPlan = SessionPlan(emptyList()),
    val index: Int = 0,
    val loaded: LoadedCard? = null,
    val finished: Boolean = false,
    /**
     * La carte affichée est jugée, donc déjà enregistrée : il ne reste qu'à lire sa correction.
     *
     * Le compte de cartes restantes s'en sert pour ne plus la compter. Il suivait le seul rang
     * dans la file, si bien qu'il annonçait encore la carte en cours pendant qu'on lisait sa
     * conclusion — quitter là faisait « disparaître » une carte, alors qu'elle était faite.
     */
    val judged: Boolean = false,
    val answered: Int = 0,
    val correct: Int = 0,
    val secondsSpent: Int = 0,
    /**
     * Le bloc du jour dont ce plan est la part, ou `null` en révision libre.
     *
     * C'est lui qui distingue « la séance du jour est finie » de « ce bloc est fini, le suivant
     * attend » : sans cette distinction, l'écran de fin annonçait une journée terminée alors
     * qu'il en restait les deux tiers.
     */
    val block: SessionBlock? = null,
    /**
     * Échéance réellement inscrite pour la carte qu'on vient de juger, ou `null` tant qu'elle ne
     * l'est pas — en révision libre, elle le reste : rien n'y est replanifié.
     *
     * Elle vient de l'écriture elle-même. La séance la recalculait de son côté sur un état neuf,
     * et annonçait donc « dans 2 j » à un caractère qui repartait à trois semaines : le seul
     * chiffre juste est celui que le planificateur vient d'écrire.
     */
    val nextDueAt: Instant? = null,
    /** Cartes vues pour la première fois dans la séance (les reprises d'une erreur à part). */
    val firstAnswers: Int = 0,
    /** Parmi elles, celles qui étaient justes : c'est le « % justes » de l'écran de fin. */
    val firstRight: Int = 0,
    /** Cartes ratées reprises plus loin dans la séance, une fois rejouées. */
    val retries: Int = 0,
    /** Objets découverts pendant la séance. */
    val discovered: Set<String> = emptySet(),
    /** Réponses des cartes ratées, sans doublon : la liste « À revoir » de l'écran de fin. */
    val missed: List<ShownAnswer> = emptyList(),
    /** La séance a été arrêtée avant la fin de son plan (voir [SessionViewModel.stop]). */
    val stopped: Boolean = false
) {
    private val done: Int get() = index + if (judged) 1 else 0
    val remaining: Int get() = (plan.cards.size - done).coerceAtLeast(0)
    val progress: Float get() = if (plan.cards.isEmpty()) 0f else done.toFloat() / plan.cards.size

    /** Minutes qu'il reste à jouer, d'après le coût estimé des cartes, une au moins. */
    val remainingMinutes: Int
        get() = ((plan.cards.drop(done).sumOf { it.estimatedSeconds } + 59) / 60).coerceAtLeast(1)

    /** Part des premières réponses justes, en pour cent arrondi. */
    val rightPercent: Int
        get() = if (firstAnswers == 0) 0 else (firstRight * 100 + firstAnswers / 2) / firstAnswers
}

class SessionViewModel(
    private val catalog: CatalogDao,
    private val learning: LearningRepository,
    private val recorder: ReviewRecorder,
    private val settingsRepository: SettingsRepository,
    private val mode: SessionMode = SessionMode.DAILY,
    private val planner: DailySessionPlanner = DailySessionPlanner()
) : ViewModel() {

    private val _state = MutableStateFlow(SessionUiState(mode = mode))
    val state: StateFlow<SessionUiState> = _state.asStateFlow()

    private var cardStartedAt: Long = System.currentTimeMillis()

    /**
     * Instant où la carte a été jugée, ou `null` tant qu'elle ne l'est pas.
     *
     * La conclusion reste à l'écran le temps qu'on la lise, et ce temps-là n'est pas du rappel :
     * sans cette borne, le journal enregistrerait la durée d'une carte comme celle de sa
     * résolution **plus** celle de sa relecture.
     */
    private var judgedAt: Long? = null

    /**
     * Lancement dont la séance en cours est issue, ou `null` avant le premier.
     *
     * C'est ce qui distingue les deux façons de revenir sur cet écran. Une recréation de
     * l'activité — une rotation — redemande le même lancement : la séance doit reprendre où elle
     * en était, plan et compteurs compris. Un nouveau départ depuis « Aujourd'hui » en demande
     * un autre : il faut alors tout recomposer, sans quoi on rouvrirait la séance précédente,
     * son plan épuisé et son résumé déjà affiché.
     */
    private var startedRun: Int? = null
    private var loading: Job? = null

    /**
     * Écriture de la dernière carte jugée, ou `null` avant la première.
     *
     * Retenue pour une seule raison : recomposer la journée entre deux blocs la relit en base, et
     * doit donc attendre que ce qui vient d'être fait y soit inscrit (voir [compose]).
     */
    private var recording: Job? = null

    /**
     * Rang de la carte déjà enregistrée, ou `null` tant que celle qui est à l'écran ne l'est pas.
     *
     * Une carte s'enregistre dès qu'elle est jugée, pas quand on passe à la suivante : quitter la
     * séance sur une correction affichée effaçait sinon le travail qu'on venait de faire, et
     * l'application reproposait la carte le lendemain comme si de rien n'était. Le rang suffit à
     * garantir qu'elle ne compte qu'une fois — la conclusion se recompose, et une carte rejouée en
     * rattrapage revient plus loin dans la file, donc à un autre rang.
     */
    private var judgedIndex: Int? = null

    /** Compose la séance du lancement demandé, si ce n'est pas déjà celle qui est en cours. */
    fun start(runId: Int) {
        if (startedRun == runId) return
        startedRun = runId
        compose(extra = mode == SessionMode.MORE)
    }

    /**
     * Enchaîne le bloc suivant sans repasser par l'accueil.
     *
     * Le découpage n'est pas une obligation : il pose des points d'arrêt commodes, il ne ferme
     * pas la porte à qui a le temps de continuer tout de suite. Le bloc suivant se recompose
     * comme s'il était ouvert demain matin — même journée, même ordre, budget entamé d'autant.
     */
    fun continueToNextBlock() = compose()

    /**
     * « Encore 5 min » : la suite de la journée là où on l'a laissée, bornée à cinq minutes ; et
     * si la journée est faite, cinq minutes de révision libre, qui ne touchent pas au calendrier.
     */
    fun more() = compose(extra = true)

    /**
     * Arrête la séance là où elle en est et montre son bilan. Rien n'est perdu : chaque carte
     * jugée est déjà enregistrée (voir [judge]), et celles qui n'ont pas été jouées restent dues.
     */
    fun stop() {
        loading?.cancel()
        _state.update { it.copy(loading = false, loaded = null, finished = true, stopped = true) }
    }

    private fun compose(extra: Boolean = false) {
        judgedIndex = null
        loading?.cancel()
        // Remise à zéro immédiate : la composition suivante ne doit pas voir un instant le
        // résumé de la séance précédente pendant que la nouvelle se prépare.
        _state.value = SessionUiState(mode = mode)
        loading = viewModelScope.launch {
            // L'écriture de la dernière carte doit être finie avant de relire la journée : c'est
            // elle qui fait franchir la borne du bloc, et la lire trop tôt rouvrait le bloc qu'on
            // venait de terminer, pour la seule carte qui lui manquait.
            recording?.join()
            val settings = settingsRepository.settings.first()
            val input = learning.openDay(settings, Instant.now()).input
            // La même composition que celle qu'annonce l'accueil : c'est ce qui garantit que le
            // bloc ouvert ici est bien celui que le bouton promettait (voir
            // [DailySessionPlanner.composeDay]).
            val block = if (mode.isPractice) null else planner.composeDay(input, settings.sessionBlocks).block
            _state.value = if (block != null && (block.plan.cards.isNotEmpty() || !extra)) {
                val plan = if (extra) block.plan.capped(MORE_SECONDS) else block.plan
                SessionUiState(
                    mode = mode,
                    loading = false,
                    plan = plan,
                    finished = plan.cards.isEmpty(),
                    block = block
                )
            } else {
                // Révision libre : demandée comme telle, ou parce que la journée n'a plus rien à
                // proposer. Son mode est celui de la séance, quel que soit l'écran qui l'a lancée.
                val plan = planner.freeReview(if (extra) input.copy(budgetSeconds = MORE_SECONDS) else input)
                SessionUiState(
                    mode = SessionMode.PRACTICE,
                    loading = false,
                    plan = plan,
                    finished = plan.cards.isEmpty()
                )
            }
            loadCurrent()
        }
    }

    /**
     * Repart de zéro pour chronométrer la carte courante.
     *
     * Le journal d'activité garde la durée, et en révision elle décide d'un « facile » : elle doit
     * donc rester juste. La découverte d'un caractère se joue en deux temps, on repasse d'abord
     * sur le modèle, puis on l'écrit de mémoire, et seul le second est du rappel.
     */
    fun restartClock() {
        cardStartedAt = System.currentTimeMillis()
        judgedAt = null
    }

    /**
     * Charge la carte du rang courant, en sautant celles que le catalogue ne sait pas montrer.
     *
     * Chaque écriture repart de l'état le plus récent plutôt que d'un instantané pris avant les
     * appels au catalogue : l'enregistrement de la carte précédente peut se terminer pendant
     * ceux-ci, et repartir de l'instantané effacerait ce qu'il vient d'y inscrire — le compteur de
     * réponses de la séance et le rattrapage d'une carte ratée.
     */
    private suspend fun loadCurrent() {
        while (true) {
            val current = _state.value
            val card = current.plan.cards.getOrNull(current.index)
            if (card == null) {
                _state.update { it.copy(loaded = null, judged = false, finished = true) }
                return
            }
            // La compétence passe avant la nature : la prononciation se demande de la même façon
            // pour un caractère et pour un mot, quand tout le reste diffère de l'une à l'autre.
            // Le rappel passe avant les deux : quelle que soit la compétence enseignée, on vérifie
            // d'abord que l'objet se retrouve à partir de son sens. Les paires ne sont qu'une autre
            // façon de réviser le sens : faute d'assez de voisins à relier, la carte retombe sur le
            // choix parmi quatre plutôt que d'être sautée.
            val loaded = when {
                card.asksRecall -> loadRecall(card)
                card.pairs && card.skill == Skill.RECOGNITION -> loadPairs(card) ?: loadRecognition(card)
                card.skill == Skill.TONE -> loadPinyin(card)
                card.skill == Skill.RECOGNITION -> loadRecognition(card)
                card.itemType == ItemType.WORD -> loadWord(card)
                card.itemType == ItemType.SENTENCE -> loadSentence(card)
                else -> loadCharacter(card)
            }
            if (loaded == null) {
                // Catalogue incohérent : on saute la carte plutôt que de bloquer la séance.
                _state.update { it.copy(index = it.index + 1) }
                continue
            }
            restartClock()
            _state.update { it.copy(loaded = loaded, judged = false) }
            return
        }
    }

    private suspend fun loadCharacter(card: Card): CharacterCard? {
        val detail = catalog.detail(card.itemId) ?: return null
        val graphics = catalog.graphics(card.itemId) ?: return null
        val examples = catalog.wordsContaining(card.itemId, limit = 3)
            .map { "${it.hanzi} (${Meanings.first(it.meanings)})" }
        return CharacterCard(card, detail, graphics.strokesJson, graphics.mediansJson, examples)
    }

    /**
     * Le sens du caractère, à retrouver parmi les gloses de ses voisins les plus proches — même
     * clé, parties communes, même son ([CloseRivals]) : ce sont eux qu'on confond.
     *
     * Un voisin qui partagerait un sens avec la réponse en ferait une seconde : il est écarté. Faute
     * de leurres — un niveau qui n'aurait qu'un caractère, ou dont tous partageraient la même
     * glose — la carte est sautée plutôt que posée avec une seule réponse possible.
     */
    private suspend fun loadRecognition(card: Card): RecognitionCard? =
        if (card.itemType == ItemType.WORD) loadWordRecognition(card) else loadCharacterRecognition(card)

    private suspend fun loadCharacterRecognition(card: Card): RecognitionCard? {
        val detail = catalog.detail(card.itemId) ?: return null
        val answer = Meanings.option(detail.meanings)
        if (answer.isBlank()) return null
        val answerSenses = senses(detail.meanings)
        val candidates = catalog.rivalCharacters(detail.level, detail.id, CLOSE_POOL)
            .filter { rival ->
                val option = Meanings.option(rival.meanings)
                option.isNotBlank() && option != answer && rival.glyph != detail.glyph &&
                    senses(rival.meanings).none(answerSenses::contains)
            }
            .distinctBy { Meanings.option(it.meanings) }
        val rivals = CloseRivals.characters(detail.shape(), candidates, rivalsFor(card)) { it.shape() }
            .map { Meanings.option(it.meanings) }
        if (rivals.isEmpty()) return null
        // Les exemples ne sont relevés que lorsqu'ils servent, c'est-à-dire quand la carte
        // enseigne : une révision les afficherait sans que personne ne les lise, et le catalogue
        // n'a pas à être interrogé pour rien à chaque carte.
        val examples = if (card.phase.teaches) catalog.wordsContaining(card.itemId, limit = 3)
            .map { "${it.hanzi} (${Meanings.first(it.meanings)})" } else emptyList()
        return RecognitionCard(
            card, detail.glyph, detail.pinyin, (rivals + answer).shuffled(), answer, detail.level,
            meanings = detail.meanings, examples = examples
        )
    }

    /**
     * Un mot dont le sens est à retrouver parmi quatre (deux pour une reprise).
     *
     * C'est la carte des mots que le programme ne fait pas tracer, faute d'en demander tous les
     * caractères à l'écrit : leur carte de production ferait écrire des caractères que
     * l'application n'a jamais enseignés. Le mot est montré, son sens se désigne — exactement ce
     * que teste le HSK aux niveaux où il n'a pas d'épreuve d'écriture.
     */
    private suspend fun loadWordRecognition(card: Card): RecognitionCard? {
        val word = catalog.wordDetail(card.itemId) ?: return null
        val answer = Meanings.option(word.meanings)
        if (answer.isBlank()) return null
        val answerSenses = senses(word.meanings)
        val candidates = wordNeighbours(word)
            .filter { rival ->
                val option = Meanings.option(rival.meanings)
                option.isNotBlank() && option != answer && senses(rival.meanings).none(answerSenses::contains)
            }
            .distinctBy { Meanings.option(it.meanings) }
        val rivals = CloseRivals.words(word.closeWord(), candidates, rivalsFor(card)) { it.closeWord() }
            .map { Meanings.option(it.meanings) }
        if (rivals.isEmpty()) return null
        return RecognitionCard(
            card, word.hanzi, word.pinyin, (rivals + answer).shuffled(), answer, word.level,
            meanings = word.meanings
        )
    }

    /**
     * « Retrouver » : le sens est donné, l'objet se désigne parmi ses voisins les plus proches
     * ([CloseRivals]).
     *
     * Un voisin qui partagerait un sens avec la réponse serait une seconde bonne réponse : il est
     * écarté. Faute de leurres, la carte est sautée, comme celles de reconnaissance.
     */
    private suspend fun loadRecall(card: Card): RecallCard? =
        if (card.itemType == ItemType.WORD) loadWordRecall(card) else loadCharacterRecall(card)

    private suspend fun loadCharacterRecall(card: Card): RecallCard? {
        val detail = catalog.detail(card.itemId) ?: return null
        if (Meanings.first(detail.meanings).isBlank()) return null
        val answerSenses = senses(detail.meanings)
        val candidates = catalog.rivalCharacters(detail.level, detail.id, CLOSE_POOL)
            .filter { it.glyph != detail.glyph && senses(it.meanings).none(answerSenses::contains) }
            .distinctBy { it.glyph }
        val rivals = CloseRivals.characters(detail.shape(), candidates, rivalsFor(card)) { it.shape() }
        if (rivals.isEmpty()) return null
        return RecallCard(
            card, detail.glyph, detail.pinyin, detail.meanings,
            (rivals.map { it.glyph } + detail.glyph).shuffled(), detail.level,
            rivals.associate { it.glyph to Meanings.first(it.meanings) }
        )
    }

    /** Les leurres d'un mot se choisissent parmi ses voisins ([wordNeighbours]). */
    private suspend fun loadWordRecall(card: Card): RecallCard? {
        val word = catalog.wordDetail(card.itemId) ?: return null
        if (Meanings.first(word.meanings).isBlank()) return null
        val answerSenses = senses(word.meanings)
        val candidates = wordNeighbours(word)
            .filter { it.hanzi != word.hanzi && senses(it.meanings).none(answerSenses::contains) }
            .distinctBy { it.hanzi }
        val rivals = CloseRivals.words(word.closeWord(), candidates, rivalsFor(card)) { it.closeWord() }
        if (rivals.isEmpty()) return null
        return RecallCard(
            card, word.hanzi, word.pinyin, word.meanings,
            (rivals.map { it.hanzi } + word.hanzi).shuffled(), word.level,
            rivals.associate { it.hanzi to Meanings.first(it.meanings) }
        )
    }

    /**
     * Les mots à opposer à [word] : de sa longueur, pour que la taille ne trahisse rien, et d'un
     * niveau déjà abordé. Ceux qui partagent un de ses caractères viennent d'abord — ce sont les plus
     * proches ([CloseRivals]), et un tirage au hasard les manquerait presque toujours ; un tirage
     * complète. Un mot sans voisin de même longueur à son niveau ou en deçà en cherche au-delà :
     * mieux vaut un leurre encore inconnu qu'une carte sautée.
     */
    private suspend fun wordNeighbours(word: VocabularyEntity): List<VocabularyEntity> {
        val length = word.hanzi.length
        val sharing = catalog.componentsOf(listOf(word.id)).map { it.charId }.distinct()
            .flatMap { catalog.wordsContaining(it, NEIGHBOURS_PER_CHARACTER) }
            .filter {
                it.glossable && it.level <= word.level && it.hanzi.length == length && it.hanzi != word.hanzi
            }
        val drawn = catalog.rivalWords(word.level, length, word.hanzi, CLOSE_POOL)
            .ifEmpty { catalog.rivalWords(LevelProgression.LAST_LEVEL, length, word.hanzi, CLOSE_POOL) }
        return (sharing + drawn).distinctBy { it.hanzi }
    }

    /** Les sens d'un objet, comparables d'un objet à l'autre. */
    private fun senses(meanings: String): Set<String> =
        Meanings.parts(meanings).map { it.lowercase() }.toSet()

    /**
     * « Paires » : l'objet dû et trois voisins de son niveau, à relier à leurs sens.
     *
     * Les voisins se choisissent comme les leurres de « Retrouver » : un voisin qui partagerait un
     * sens avec un objet déjà retenu donnerait deux liens justes pour une même glose, et la carte
     * compterait faux un lien que la langue tient pour bon. Faute de trois voisins nets, la carte
     * n'est pas posée en paires (null) : l'appelant la retombe sur le choix parmi quatre.
     */
    private suspend fun loadPairs(card: Card): PairsCard? =
        if (card.itemType == ItemType.WORD) loadWordPairs(card) else loadCharacterPairs(card)

    private suspend fun loadCharacterPairs(card: Card): PairsCard? {
        val detail = catalog.detail(card.itemId) ?: return null
        val neighbours = catalog.rivalCharacters(detail.level, detail.id, PAIRS_ITEMS * 4)
            .map { it.glyph to it.meanings }
        return pairsOf(card, detail.glyph, detail.pinyin, detail.meanings, detail.level, neighbours)
    }

    /**
     * Les voisins d'un mot ont sa longueur, comme ses leurres de « Retrouver » : un mot de deux
     * caractères au milieu de mots d'un seul se relierait à sa glose la plus longue sans être lu.
     */
    private suspend fun loadWordPairs(card: Card): PairsCard? {
        val word = catalog.wordDetail(card.itemId) ?: return null
        val length = word.hanzi.length
        val neighbours = catalog.rivalWords(word.level, length, word.hanzi, PAIRS_ITEMS * 4)
            .ifEmpty { catalog.rivalWords(LevelProgression.LAST_LEVEL, length, word.hanzi, PAIRS_ITEMS * 4) }
            .map { it.hanzi to it.meanings }
        return pairsOf(card, word.hanzi, word.pinyin, word.meanings, word.level, neighbours)
    }

    /**
     * Les quatre paires, mêlées : la colonne de gauche dans un ordre tiré au sort, celle de droite
     * dans un autre, sans qu'une glose reste en face de son objet — une première ligne déjà
     * alignée se relierait sans être lue.
     *
     * Les gloses sont plus courtes que celles de « Sens » ([PAIR_WIDTH]) : elles tiennent dans une
     * demi-largeur d'écran.
     */
    private fun pairsOf(
        card: Card,
        item: String,
        pinyin: String,
        meanings: String,
        level: Int,
        neighbours: List<Pair<String, String>>
    ): PairsCard? {
        val answer = Meanings.option(meanings, PAIR_WIDTH)
        if (answer.isBlank()) return null
        val taken = senses(meanings).toMutableSet()
        val pairs = linkedMapOf(item to answer)
        for ((other, otherMeanings) in neighbours) {
            if (pairs.size == PAIRS_ITEMS) break
            val gloss = Meanings.option(otherMeanings, PAIR_WIDTH)
            val otherSenses = senses(otherMeanings)
            if (other in pairs || gloss.isBlank() || gloss in pairs.values || otherSenses.any(taken::contains)) continue
            pairs[other] = gloss
            taken += otherSenses
        }
        if (pairs.size < PAIRS_ITEMS) return null
        val items = pairs.keys.shuffled()
        return PairsCard(
            card, item, pinyin, answer, level,
            items = items,
            senses = deranged(items.map(pairs::getValue)),
            pairs = pairs.toMap()
        )
    }

    /**
     * Les gloses dans un ordre où aucune ne fait face à son objet. Une vingtaine de tirages
     * suffisent largement — un sur trois environ convient, pour quatre lignes — et le dernier
     * recours, un tirage quelconque, ne fait que laisser une ligne alignée.
     */
    private fun deranged(glosses: List<String>): List<String> =
        generateSequence { glosses.shuffled() }
            .take(20)
            .firstOrNull { shuffled -> shuffled.indices.none { shuffled[it] == glosses[it] } }
            ?: glosses.shuffled()

    /**
     * Une case de tracé par caractère du mot, dans l'ordre d'écriture.
     *
     * Un caractère sans graphisme fait renoncer à la carte entière : mieux vaut la sauter que
     * présenter un mot dont une case serait impossible à corriger.
     */
    private suspend fun loadWord(card: Card): WordCard? {
        val word = catalog.wordDetail(card.itemId) ?: return null
        // Les cases se comptent sur l'écriture du mot, pas sur la table de jointure : celle-ci a
        // pour clé (caractère, mot) et ne peut donc pas dire qu'un caractère y paraît deux fois.
        // 妈妈 n'y tient qu'une ligne, et sa carte ne demandait qu'une case.
        val glyphs = word.hanzi.map { it.toString() }
        val byGlyph = catalog.detailsForGlyphs(glyphs.distinct()).associateBy { it.glyph }
        val boxes = glyphs.map { glyph ->
            val detail = byGlyph[glyph] ?: return null
            val graphics = catalog.graphics(detail.id) ?: return null
            WordBox(detail, graphics.strokesJson, graphics.mediansJson)
        }
        if (boxes.isEmpty()) return null
        return WordCard(card, word.hanzi, word.pinyin, word.meanings, word.level, boxes)
    }

    /**
     * Les lectures attendues viennent de la liste officielle du vocabulaire, jamais du pinyin
     * porté par le caractère : celui-ci sort du dictionnaire et donne la première lecture venue,
     * qui pour 的, 了 ou 行 n'est pas celle qu'on emploie. Un caractère sans entrée de vocabulaire
     * à lui seul — 乐, 觉 — retombe sur la sienne, faute de mieux.
     *
     * Tant que l'objet est fragile, la lecture se choisit parmi quatre au lieu de se taper (« Son »,
     * [Card.choices]) ; en reprise, parmi deux : la forme est plus simple qu'au premier passage,
     * comme pour le sens. Sans leurre possible, la carte garde le clavier.
     */
    private suspend fun loadPinyin(card: Card): PinyinCard? {
        val loaded = when (card.itemType) {
            ItemType.WORD -> catalog.wordDetail(card.itemId)?.let { word ->
                PinyinCard(card, word.hanzi, listOf(word.pinyin), word.meanings, word.level)
            }
            ItemType.CHARACTER -> catalog.detail(card.itemId)?.let { detail ->
                // Deux lectures ne sont deux réponses que si elles se prononcent différemment. Le
                // même son écrit de deux façons — `dian3` et `diǎn` — n'en fait qu'une, et la
                // correction annonçait « diǎn ou diǎn » là où il n'y avait rien à opposer. La forme
                // accentuée sert de témoin : c'est celle vers laquelle les deux notations se ramènent.
                val readings = catalog.readingsOf(detail.glyph)
                    .distinctBy(PinyinFormatter::display)
                    .ifEmpty { listOf(detail.pinyin) }
                PinyinCard(card, detail.glyph, readings, detail.meanings, detail.level)
            }
            // Une phrase n'a pas de lecture à demander : le cas ne se présente pas, la compétence
            // n'étant amorcée que par l'écriture d'un caractère ou d'un mot.
            ItemType.SENTENCE -> null
        } ?: return null
        val count = when {
            card.phase == Phase.RECOVERY -> RECOVERY_OPTIONS
            card.choices -> SOUND_OPTIONS
            else -> return loaded
        }
        return loaded.copy(choices = PinyinDistractor.choices(loaded.readings, loaded.hanzi, count))
    }

    private suspend fun loadSentence(card: Card): ClozeCard? {
        val sentence = catalog.sentenceDetail(card.itemId) ?: return null
        val end = sentence.blankStart + sentence.blankLength
        // Une phrase dont le trou déborde ne se corrigerait pas : on la saute plutôt que de
        // planter au premier `substring`.
        if (sentence.blankStart < 0 || end > sentence.hanzi.length) return null
        val word = catalog.wordDetail(sentence.blankVocabId)
        val loaded = ClozeCard(
            card, sentence.hanzi, sentence.french, sentence.level,
            sentence.blankStart, sentence.blankLength,
            answerPinyin = word?.pinyin.orEmpty(),
            answerMeaning = word?.let { Meanings.first(it.meanings) }.orEmpty()
        )
        // Étiquettes à toucher plutôt qu'un mot à taper : quatre tant que la phrase n'est pas
        // maîtrisée, deux en reprise. Sans leurre, la carte garde le clavier plutôt que de
        // disparaître.
        val count = when {
            card.phase == Phase.RECOVERY -> RECOVERY_OPTIONS
            card.choices -> BLANK_OPTIONS
            else -> return loaded
        }
        val answer = AnswerNormalizer.chinese(loaded.answer)
        val rivals = catalog.rivalBlankWords(sentence.level, loaded.answer.length, loaded.answer, BLANK_RIVALS)
            .filter { AnswerNormalizer.chinese(it) != answer }
            .distinctBy(AnswerNormalizer::chinese)
            .take(count - 1)
        if (rivals.isEmpty()) return loaded
        return loaded.copy(choices = (listOf(loaded.answer) + rivals).shuffled())
    }

    /**
     * Enregistre la carte courante sur-le-champ, sans attendre qu'on demande la suivante.
     *
     * Appelé dès que la carte est jugée, c'est-à-dire au moment où sa correction s'affiche. La
     * séance ne montre plus rien à faire à cet instant : ce qui suit — lire la conclusion, appuyer
     * sur « Continuer » — ne change plus ni la note ni la mesure, et attendre ce geste pour écrire
     * revenait à perdre la carte de qui quitte la séance une fois sa réponse corrigée.
     */
    fun judge(
        rating: Rating,
        failedChecks: Int,
        hintsUsed: Int,
        toneSlips: Int = 0,
        /** La réponse a été montrée : la carte est « à revoir » même si elle garde la moitié du point. */
        revealed: Boolean = false
    ) {
        val current = _state.value
        val loaded = current.loaded ?: return
        if (judgedIndex == current.index) return
        judgedIndex = current.index
        val elapsed = (judgedAt ?: System.currentTimeMillis()) - cardStartedAt
        // Une reprise rejoue une carte déjà ratée dans la séance : elle ne compte ni dans le
        // « % justes » ni deux fois dans « À revoir ».
        val retry = loaded.card.phase == Phase.RECOVERY
        // Une découverte (hors phrase) ne pose pas de question : elle montre et fait repasser.
        // Elle n'a donc ni note — c'est le « Retrouver » qui suit qui donne la première (voir
        // [ReviewRecorder]) —, ni place dans le « % justes » ou dans « À revoir », ni reprise.
        val taught = loaded.card.phase == Phase.DISCOVERY && loaded.card.itemType != ItemType.SENTENCE
        val verdict = if (taught) Rating.GOOD else rating
        // Le même critère que le bandeau de la carte (voir [Conclusion]) : ce que l'écran de fin
        // liste « à revoir » est exactement ce qui a été montré comme tel.
        val missedNow = !taught && (verdict == Rating.AGAIN || revealed)
        // Ce que la séance sait d'elle-même change tout de suite, sans attendre l'écriture en
        // base : la carte est faite dès maintenant, et le compte des cartes restantes doit le
        // dire pendant qu'on lit la correction, pas seulement une fois « Continuer » pressé.
        _state.value = current.copy(
            firstAnswers = current.firstAnswers + if (retry || taught) 0 else 1,
            firstRight = current.firstRight + if (!retry && !taught && !missedNow) 1 else 0,
            retries = current.retries + if (retry) 1 else 0,
            discovered = if (loaded.card.phase == Phase.DISCOVERY) {
                current.discovered + loaded.card.itemId
            } else {
                current.discovered
            },
            missed = if (missedNow) {
                (current.missed + loaded.shownAnswer()).distinctBy { it.hanzi }
            } else {
                current.missed
            },
            // Une carte oubliée revient quelques cartes plus loin, sans quitter le bloc, plutôt que
            // d'être perdue pour la journée — deux fois au plus — et c'est là que la journée
            // recomposée la replace si l'on quitte avant de l'avoir reprise (voir
            // [SessionSplit.blockOf]).
            plan = if (verdict == Rating.AGAIN) {
                planner.requeueFailed(current.plan, loaded.card, current.index)
            } else {
                current.plan
            },
            judged = true,
            // L'échéance de la carte précédente n'a rien à faire sous celle-ci le temps que
            // l'écriture rende la sienne.
            nextDueAt = null,
            answered = current.answered + 1,
            correct = current.correct + if (verdict != Rating.AGAIN) 1 else 0,
            secondsSpent = current.secondsSpent + (elapsed / 1000).toInt()
        )
        val recordedIndex = current.index
        recording = viewModelScope.launch {
            val settings = settingsRepository.settings.first()
            val attempt = Attempt(
                strokeCount = loaded.strokeCount,
                // Le journal compte les erreurs de la carte : en écriture de mémoire, ce
                // sont les vérifications ratées.
                wrongStrokes = failedChecks,
                hintsUsed = hintsUsed,
                elapsedMillis = elapsed,
                failedChecks = failedChecks,
                toneSlips = toneSlips
            )
            // Le mode de la séance en cours, pas celui de l'écran : « Encore 5 min » peut lancer
            // une révision libre depuis la séance du jour, et elle ne doit toucher à aucun état.
            if (current.mode.isPractice) {
                recorder.recordPractice(loaded.card, verdict, attempt, Instant.now())
            } else {
                val next = recorder.record(
                    card = loaded.card,
                    rating = verdict,
                    attempt = attempt,
                    level = loaded.level,
                    retention = settings.retention,
                    now = Instant.now()
                )
                // La conclusion est déjà à l'écran : l'échéance vient s'y poser dès qu'elle est
                // écrite, et seulement si la carte affichée est toujours celle qu'on vient de
                // juger — passer à la suivante pendant l'écriture ne doit pas lui coller la date
                // de la précédente. Le rang comparé est celui retenu au départ, pas `judgedIndex`
                // qui a pu avancer entre-temps : deux écritures peuvent se chevaucher, et celle
                // qui finit en dernier ne doit pas parler pour la carte de l'autre.
                _state.update {
                    if (it.judged && it.index == recordedIndex) it.copy(nextDueAt = next?.dueAt) else it
                }
            }
        }
    }

    /** Passe à la carte suivante. Celle qu'on quitte est déjà enregistrée (voir [judge]). */
    fun next() {
        // Deux appuis sur « Continuer » dans la même image avançaient deux fois : la carte d'après
        // était sautée, ni montrée ni enregistrée. On n'avance que depuis une carte jugée.
        if (!_state.value.judged) return
        // `judged` retombe en même temps que le rang avance, et non plus une fois la carte
        // suivante chargée : entre les deux, la carte quittée était comptée deux fois — une
        // fois par son rang, une fois par son jugement —, et le compte des cartes restantes
        // perdait une unité le temps d'un aller-retour en base avant de la retrouver. Les deux
        // changent ici, avant le chargement : c'est ce qui rend le garde ci-dessus effectif.
        _state.update { it.copy(index = it.index + 1, judged = false, nextDueAt = null) }
        viewModelScope.launch { loadCurrent() }
    }

    /**
     * Note déduite de ce qui vient d'être constaté. L'utilisateur ne s'auto-évalue plus : la
     * séance a compté les essais ratés et les indices, ce qui répond à la question mieux qu'un
     * jugement porté après coup sur son propre souvenir. Le temps ne fait jamais baisser la note ;
     * en révision, il hisse une réponse juste, sans aide et rapide au rang de « facile » (voir
     * [GradeEstimator.fastMillis]).
     */
    fun deducedRating(
        failedChecks: Int,
        hintsUsed: Int,
        revealed: Boolean,
        toneSlips: Int = 0,
        readingFound: Boolean = false
    ): Rating {
        val loaded = _state.value.loaded ?: return Rating.GOOD
        // La carte est jugée maintenant : l'heure est retenue ici, où la conclusion s'affiche,
        // pour que la durée soit celle de la résolution et non celle passée ensuite à lire la
        // correction. Le journal la garde, et elle décide d'un « facile » en révision.
        if (judgedAt == null) judgedAt = System.currentTimeMillis()
        // « Facile » ne se mérite qu'en révision : une première note (vérification, découverte),
        // une reprise ou un entraînement libre ne mesurent pas un souvenir installé.
        val fast = if (loaded.card.phase == Phase.REVIEW && !_state.value.mode.isPractice) {
            GradeEstimator.fastMillis(
                skill = loaded.card.skill,
                // Des paires se comptent en liens : quatre objets à relier prennent plus qu'un toucher.
                size = (loaded as? PairsCard)?.links ?: loaded.strokeCount,
                parts = (loaded as? WordCard)?.boxes?.size ?: 1,
                // Ce qui est montré compte, et non ce que le planificateur demandait : faute de
                // propositions, la carte retombe au clavier et le seuil avec elle — et faute de
                // voisins à relier, des paires retombent sur le choix parmi quatre.
                choices = (loaded as? PinyinCard)?.choices?.isNotEmpty() == true ||
                    (loaded as? ClozeCard)?.choices?.isNotEmpty() == true,
                pairs = loaded is PairsCard
            )
        } else null
        return GradeEstimator.estimate(
            Attempt(
                strokeCount = loaded.strokeCount,
                wrongStrokes = failedChecks,
                hintsUsed = hintsUsed,
                elapsedMillis = (judgedAt ?: 0L) - cardStartedAt,
                revealed = revealed,
                failedChecks = failedChecks,
                toneSlips = toneSlips,
                readingFound = readingFound,
                fastMillis = fast
            )
        )
    }

    companion object {
        /**
         * Propositions d'une carte de reconnaissance, la bonne comprise.
         *
         * Quatre : assez pour qu'un doigt posé au hasard ne tombe juste qu'une fois sur quatre,
         * assez peu pour se lire d'un coup d'œil. C'est aussi le nombre qui accorde la carte au
         * seuil de [GradeEstimator] — trois erreurs ne laissent plus qu'une proposition, et la
         * note « à revoir » qu'il en déduit décrit alors exactement ce qui s'est passé.
         */
        private const val RECOGNITION_OPTIONS = 4

        /**
         * Propositions d'une reprise : la bonne et un seul leurre.
         *
         * La reprise repose plus simplement ce qui vient d'être manqué : il s'agit de voir si le
         * sens est revenu après la correction, pas de rejouer la même épreuve. Une erreur ne
         * laisse alors que la bonne réponse, et la carte s'arrête là (voir
         * [RecognitionCardContent]) : un second appui ne mesurerait plus rien.
         */
        private const val RECOVERY_OPTIONS = 2

        /** Les leurres à poser à côté de la bonne réponse : un pour une reprise, trois sinon. */
        private fun rivalsFor(card: Card): Int =
            (if (card.phase == Phase.RECOVERY) RECOVERY_OPTIONS else RECOGNITION_OPTIONS) - 1

        /**
         * Lectures d'une carte « Son », la bonne comprise : quatre, comme pour le sens. Un mot
         * court peut en avoir moins — `hǎo` n'a que trois autres tons (voir [PinyinDistractor]).
         */
        private const val SOUND_OPTIONS = 4

        /** Étiquettes d'une phrase à trou pas encore maîtrisée, le bon mot compris. */
        private const val BLANK_OPTIONS = 4

        /**
         * Mots tirés pour les leurres d'une phrase à trou. Trois servent au plus ; les autres
         * couvrent le cas où un tirage ne se distinguerait pas du bon mot ou d'un autre leurre.
         */
        private const val BLANK_RIVALS = 6

        /**
         * Lignes d'une carte « Paires » : l'objet révisé et trois voisins. Autant que de
         * propositions pour « Sens », et quatre lignes tiennent sans faire défiler l'écran.
         */
        private const val PAIRS_ITEMS = 4

        /**
         * Longueur des gloses d'une carte « Paires », en caractères : la moitié de celle de
         * « Sens », puisque la colonne des sens n'a que la moitié de l'écran — deux lignes au plus.
         */
        private const val PAIR_WIDTH = 28

        /**
         * Candidats lus en base pour choisir les leurres les plus proches ([CloseRivals]) : assez
         * pour couvrir un niveau entier de caractères — 441 au plus, au HSK 4 — et donc n'en
         * manquer aucun. Quelques centaines de lignes courtes se lisent sans délai perceptible ;
         * en lire moins, ce serait classer un échantillon et manquer souvent les vrais voisins.
         */
        private const val CLOSE_POOL = 500

        /**
         * Mots relevés pour chacun des caractères d'un mot : ceux qui le partagent sont ses voisins
         * les plus proches. Cinquante couvrent les caractères les plus féconds des premiers niveaux.
         */
        private const val NEIGHBOURS_PER_CHARACTER = 50

        /** Budget d'« Encore 5 min », en secondes. */
        private const val MORE_SECONDS = 300

        fun factory(mode: SessionMode): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                SessionViewModel(container.catalog, container.learning, container.recorder, container.settings, mode)
            }
        }
    }
}

/** Les premières cartes du plan qui tiennent dans [seconds] secondes, une au moins. */
private fun SessionPlan.capped(seconds: Int): SessionPlan {
    var total = 0
    val kept = cards.takeWhile { card ->
        total += card.estimatedSeconds
        total <= seconds
    }
    return SessionPlan(kept.ifEmpty { cards.take(1) })
}

/** Le caractère tel que [CloseRivals] le compare. */
private fun CharacterDetail.shape() = CloseRivals.Shape(glyph, pinyin, radical, decomposition, strokeCount)

/** Le caractère tel que [CloseRivals] le compare. */
private fun CharacterEntity.shape() = CloseRivals.Shape(glyph, pinyin, radical, decomposition, strokeCount)

/** Le mot tel que [CloseRivals] le compare. */
private fun VocabularyEntity.closeWord() = CloseRivals.Word(hanzi, pinyin)
