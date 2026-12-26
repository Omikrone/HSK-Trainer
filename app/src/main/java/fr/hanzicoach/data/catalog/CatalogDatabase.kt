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
    /**
     * Niveau HSK où le caractère est demandé **en lecture** (认读) : celui qui le fait entrer dans
     * le programme.
     */
    val level: Int,
    /**
     * Niveau HSK à partir duquel le tracé est exigé (书写), ou `null` s'il ne l'est jamais.
     *
     * Le standard publie deux listes par niveau, et l'écriture est un sous-ensemble strict de la
     * lecture : 700 caractères sur les 1940 du catalogue sont un jour demandés à l'écrit. Les
     * fusionner en un seul niveau — ce que faisait `sync_catalog.py` — revenait à faire tracer de
     * mémoire les 246 caractères du HSK 1, alors que le standard n'en demande **aucun** avant le
     * HSK 2, et 95 seulement.
     *
     * Toujours supérieur ou égal à [level] : on ne demande pas d'écrire ce qu'on n'a pas fait lire.
     */
    val writeLevel: Int?,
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
    val meanings: String,
    /**
     * Vrai si le mot peut porter une carte « sens français → tracer le mot ».
     *
     * Faux pour les particules, classificateurs, démonstratifs nus et modaux : leur traduction
     * est une description grammaticale, ou un mot que plusieurs entrées se partagent, si bien
     * qu'aucune réponse ne serait exigible. Ces mots restent enseignés par les textes à trou.
     * La curation vit dans `data/corrections/glossable.json`.
     */
    val glossable: Boolean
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

/**
 * Une phrase authentique et son trou.
 *
 * `blankStart` et `blankLength` sont des indices de caractères dans [hanzi] : le mot masqué est
 * repéré par sa position et non par sa forme, parce qu'il peut apparaitre plusieurs fois dans la
 * phrase et que c'est une occurrence précise qui est masquée.
 */
@Entity(tableName = "sentences", indices = [Index("level"), Index("blankVocabId")])
data class SentenceEntity(
    @PrimaryKey val id: String,
    val hanzi: String,
    val french: String,
    val level: Int,
    val blankVocabId: String,
    val blankStart: Int,
    val blankLength: Int
)

/**
 * Ce que la phrase demande de connaitre, mots et caractères mêlés.
 *
 * `itemId` et non `vocabId` : la segmentation rattrape les caractères que le programme enseigne
 * sans en faire des mots autonomes (没, 孩…), et une phrase n'est lisible que si ceux-là sont sus
 * aussi. Les identifiants du catalogue sont préfixés, donc les deux natures cohabitent sans
 * ambigüité dans la même colonne.
 */
// Aucun index déclaré : la clé primaire (sentenceId, itemId) en crée déjà un, et son préfixe
// sert les seules lectures faites — toutes partent d'une phrase. Les deux index « évidents »
// qu'on serait tenté d'ajouter coûtaient 4,6 Mo dans la base livrée, sans requête pour les
// utiliser.
@Entity(tableName = "sentence_items", primaryKeys = ["sentenceId", "itemId"])
data class SentenceItemEntity(
    val sentenceId: String,
    val itemId: String,
    val position: Int
)

/** Projection légère pour la grille : ni tracés, ni médianes. */
data class CharacterCell(
    val id: String, val glyph: String, val level: Int, val writeLevel: Int?, val introOrder: Int
)

/** Projection pour la grille des mots : de quoi lire le mot sans ouvrir quoi que ce soit. */
data class WordCell(
    val id: String, val hanzi: String, val pinyin: String, val meanings: String, val level: Int,
    /** Le mot se trace, parce que tous ses caractères sont demandés à l'écrit. */
    val written: Boolean
)

/** Projection pour le lexique : de quoi afficher et chercher un caractère, sans ses tracés. */
data class LexiconCharacterRow(
    val id: String, val glyph: String, val level: Int, val writeLevel: Int?,
    val pinyin: String, val meanings: String, val introOrder: Int
)

/** Projection minimale utilisée par le planificateur. */
data class CharacterRefRow(
    val id: String, val level: Int, val writeLevel: Int?, val introOrder: Int, val strokeCount: Int
)

data class CharacterDetail(
    val id: String, val glyph: String, val level: Int,
    /** Niveau à partir duquel le standard exige le tracé, ou `null` s'il ne l'exige jamais. */
    val writeLevel: Int?, val pinyin: String,
    val meanings: String, val strokeCount: Int, val radical: String?, val decomposition: String?
)

/** Pendant de [CharacterRefRow] pour les mots. `charCount` est le nombre de cases à tracer,
 *  donc le coût de la carte. */
data class WordRefRow(
    val id: String,
    val level: Int,
    val charCount: Int,
    /**
     * Le mot se **trace**, parce que le standard demande à l'écrit chacun de ses caractères.
     *
     * Faux, il se reconnaît : sa carte montre le mot et fait retrouver son sens, puis sa lecture.
     * Une carte de production ne peut pas porter un caractère que l'application n'enseigne jamais
     * à écrire — au HSK 1, où 151 caractères sur 246 sont en lecture seule, exiger le tracé
     * laissait 103 des 153 mots à carte définitivement injouables, et le niveau impossible à
     * terminer.
     */
    val written: Boolean
)

/**
 * Pendant de [CharacterRefRow] pour les phrases. `blankGlossable` vient du mot masqué : c'est lui
 * qui décide de ce qu'on exige avant de proposer la phrase — un mot glossable a eu sa carte et
 * doit être validé, une particule n'en aura jamais.
 */
data class SentenceRefRow(
    val id: String, val level: Int, val blankVocabId: String, val blankGlossable: Boolean,
    /** Longueur du mot masqué. Un mot d'un seul caractère n'a pas de carte de vocabulaire à
     *  valider : c'est son caractère qui répond de lui. */
    val blankLength: Int
)

/** Une phrase telle qu'un HSK blanc l'utilise (voir [CatalogDao.examSentences]). */
data class ExamSentenceRow(
    val id: String,
    val hanzi: String,
    val french: String,
    val blankStart: Int,
    val blankLength: Int,
    val blankWord: String
)

/** Un mot candidat au rôle de leurre (voir [CatalogDao.examWords]). */
data class ExamWordRow(val id: String, val hanzi: String)

@Dao
interface CatalogDao {
    @Query("SELECT id, glyph, level, writeLevel, introOrder FROM characters WHERE level = :level ORDER BY introOrder")
    fun cellsForLevel(level: Int): Flow<List<CharacterCell>>

    @Query("SELECT id, glyph, level, writeLevel, pinyin, meanings, strokeCount, radical, decomposition FROM characters WHERE id = :id")
    suspend fun detail(id: String): CharacterDetail?

    @Query("SELECT * FROM character_graphics WHERE charId = :id")
    suspend fun graphics(id: String): CharacterGraphicsEntity?

    /**
     * La file de découverte des caractères, **les caractères à écrire d'abord**.
     *
     * L'ordre d'introduction ([CharacterEntity.introOrder]) reste ce qu'il a toujours été : niveau,
     * puis composants avant composés, puis nombre de traits. On ne le réordonne pas en base — sa
     * contrainte topologique est une contrainte d'écriture qu'on veut garder intacte. Ce qui passe
     * devant, c'est la **demande du standard** : ce que le HSK exigera de tracer d'ici au niveau
     * visé s'apprend avant ce qu'il ne fera jamais que lire. Les deux groupes gardent l'ordre
     * d'introduction en interne.
     *
     * `goalLevel` est le niveau visé et non le niveau courant : au HSK 1, où le standard ne demande
     * aucun tracé, c'est ce qui fait travailler d'abord les 95 caractères que le HSK 2 exigera.
     */
    @Query(
        """SELECT id, level, writeLevel, introOrder, strokeCount FROM characters
           WHERE level <= :maxLevel
           ORDER BY CASE WHEN writeLevel IS NOT NULL AND writeLevel <= :goalLevel THEN 0 ELSE 1 END,
                    introOrder
           LIMIT :limit OFFSET :offset"""
    )
    suspend fun refsByIntroOrder(maxLevel: Int, goalLevel: Int, limit: Int, offset: Int): List<CharacterRefRow>

    /**
     * Les caractères dont le standard exige le tracé d'ici à ce niveau, tous niveaux confondus.
     *
     * Pour les écrans qui partent des états de progression — lesquels ne portent aucune notion
     * d'exigence, les deux bases étant séparées — et ont besoin de savoir, caractère par
     * caractère, sur quelle compétence le juger.
     */
    @Query("SELECT id FROM characters WHERE writeLevel IS NOT NULL AND writeLevel <= :goalLevel")
    suspend fun writeDemandedIds(goalLevel: Int): List<String>

    /** Tous les caractères d'un niveau, pour savoir ce que ce niveau exige de chacun. */
    @Query("SELECT id, level, writeLevel, introOrder, strokeCount FROM characters WHERE level = :level ORDER BY introOrder")
    suspend fun refsOfLevel(level: Int): List<CharacterRefRow>

    @Query("SELECT id, level, writeLevel, introOrder, strokeCount FROM characters WHERE id IN (:ids)")
    suspend fun refsFor(ids: List<String>): List<CharacterRefRow>

    @Query("SELECT id, glyph, level, writeLevel, introOrder FROM characters WHERE level = :level ORDER BY introOrder")
    suspend fun cellsForLevelOnce(level: Int): List<CharacterCell>

    /**
     * Nombre de traits moyen des caractères jusqu'à ce niveau.
     *
     * Sert à chiffrer ce que coûtera une journée de découverte quand on ne sait pas encore quels
     * caractères elle contiendra (voir `GoalPlanner`). Un caractère moyen fixé une fois pour
     * toutes aurait fait l'affaire au HSK 1 et sous-estimé d'un tiers la charge des niveaux
     * hauts, dont les caractères sont sensiblement plus longs à tracer.
     */
    @Query("SELECT AVG(strokeCount) FROM characters WHERE level <= :maxLevel")
    suspend fun averageStrokeCount(maxLevel: Int): Double?

    /**
     * Longueur moyenne, en caractères, des mots qui portent une carte jusqu'à ce niveau.
     *
     * Mêmes filtres que [wordCardsOfLevel], à l'exception du niveau des caractères : la
     * moyenne d'une longueur supporte les quatre mots dont un caractère déborde du niveau, là où
     * un total exigé ne le pouvait pas.
     */
    @Query(
        """SELECT AVG(LENGTH(hanzi)) FROM vocabulary
           WHERE level <= :maxLevel AND glossable = 1 AND LENGTH(hanzi) > 1"""
    )
    suspend fun averageWordLength(maxLevel: Int): Double?

    /**
     * Les mots d'un niveau qui portent une carte, donc ceux dont on peut exiger la production
     * pour déclarer le niveau acquis.
     *
     * Trois filtres, et les trois sont nécessaires :
     *
     * - **glossable**, sinon particules et classificateurs entreraient dans un total qu'aucune
     *   carte ne peut faire avancer ;
     * - **plus d'un caractère**, pour la même raison : un mot d'un seul caractère n'a pas de
     *   carte à lui, c'est celle de son caractère qui répond de lui ;
     * - **aucun caractère d'un niveau supérieur**. Quatre mots du HSK 1 s'écrivent avec un
     *   caractère du HSK 2 ou 3 — 饭店, 商店, 书店, 饺子 —, et un mot ne se débloque qu'une fois
     *   tous ses caractères validés. Les compter au HSK 1 rendait le niveau impossible à
     *   terminer : il aurait fallu, pour le franchir, savoir écrire des caractères que seul le
     *   niveau suivant enseigne. Ils restent enseignés le moment venu, ils ne barrent
     *   simplement plus la route.
     */
    @Query(
        """SELECT v.id, v.level, LENGTH(v.hanzi) AS charCount, MIN(CASE WHEN c.writeLevel IS NOT NULL AND c.writeLevel <= :goalLevel THEN 1 ELSE 0 END) AS written
           FROM vocabulary v
           INNER JOIN character_words w ON w.vocabId = v.id
           INNER JOIN characters c ON c.id = w.charId
           WHERE v.level = :level AND v.glossable = 1 AND LENGTH(v.hanzi) > 1
           GROUP BY v.id, v.level, v.hanzi HAVING MAX(c.level) <= :level"""
    )
    suspend fun wordCardsOfLevel(level: Int, goalLevel: Int): List<WordRefRow>

    /**
     * Le leurre d'une phrase à trou reprise après une erreur : un mot de même longueur que le bon,
     * pour que la taille du trou ne trahisse rien, et d'un niveau déjà abordé, pour qu'il se lise.
     *
     * Les mots non glossables en sont écartés : une particule à la place d'une autre irait souvent
     * dans la phrase, et le leurre deviendrait une seconde bonne réponse.
     */
    @Query(
        """SELECT hanzi FROM vocabulary
           WHERE level <= :maxLevel AND LENGTH(hanzi) = :length AND hanzi != :exclude
             AND glossable = 1
           ORDER BY RANDOM() LIMIT :limit"""
    )
    suspend fun rivalBlankWords(maxLevel: Int, length: Int, exclude: String, limit: Int): List<String>

    /**
     * Les caractères dont « Sens », « Retrouver » et « Paires » tirent leurs leurres : d'autres
     * du même niveau, parmi lesquels l'appelant retient les plus proches
     * ([fr.hanzicoach.domain.CloseRivals]).
     *
     * Le même niveau, et non tout le catalogue : des leurres pris parmi 1 940 caractères se
     * seraient écartés d'un coup d'œil — l'un d'eux parlerait de fiscalité quand le caractère
     * cherché est un chiffre. La ligne entière revient, sens compris : un leurre au même sens que
     * le bon ferait une seconde bonne réponse, et l'appelant l'écarte. L'ordre est tiré au hasard
     * à chaque passage : à proximité égale, les leurres changent d'une révision à l'autre, et ne
     * se retiennent pas avec le caractère.
     */
    @Query(
        """SELECT * FROM characters
           WHERE level = :level AND id != :exclude ORDER BY RANDOM() LIMIT :limit"""
    )
    suspend fun rivalCharacters(level: Int, exclude: String, limit: Int): List<CharacterEntity>

    /**
     * Le pendant de [rivalCharacters] pour un mot : des mots de même longueur, pour que la taille
     * ne trahisse rien, d'un niveau déjà abordé.
     *
     * Les mots non glossables en sont écartés : la glose d'une particule ne se distingue pas
     * assez de celle d'une autre pour faire un leurre honnête — et ces mots-là n'ont de toute
     * façon jamais de carte.
     */
    @Query(
        """SELECT * FROM vocabulary
           WHERE level <= :maxLevel AND LENGTH(hanzi) = :length AND hanzi != :exclude
             AND glossable = 1
           ORDER BY RANDOM() LIMIT :limit"""
    )
    suspend fun rivalWords(maxLevel: Int, length: Int, exclude: String, limit: Int): List<VocabularyEntity>

    @Query(
        """SELECT v.* FROM vocabulary v
           INNER JOIN character_words w ON w.vocabId = v.id
           WHERE w.charId = :charId ORDER BY v.level, w.position LIMIT :limit"""
    )
    suspend fun wordsContaining(charId: String, limit: Int): List<VocabularyEntity>

    /**
     * Candidats à la découverte de vocabulaire, dans l'ordre où on souhaite les introduire.
     *
     * Les mots non glossables sont écartés ici plutôt qu'en aval : ils n'ont pas de carte, donc
     * les faire entrer dans la file consommerait le quota de nouveautés pour rien.
     *
     * Les mots d'un seul caractère le sont aussi, pour une raison voisine : leur carte poserait
     * la même question que celle de leur caractère — la glose française, puis le tracé — et
     * ferait réviser deux fois la même chose à deux rythmes différents. Un tel mot est réputé su
     * dès que son caractère est validé en écriture, règle qu'appliquent aussi bien le déblocage
     * des phrases à trou que la grille de vocabulaire.
     *
     * `charCount` se lit sur la longueur du mot et non sur le nombre de lignes de jointure :
     * `character_words` a pour clé (caractère, mot), si bien que 妈妈 n'y tient qu'une ligne.
     *
     * L'ordre suit le curriculum des caractères : un mot vient au rang du dernier de ses
     * caractères à être introduit. C'est exactement le moment où il devient jouable, puisqu'un
     * mot ne se débloque qu'une fois tous ses caractères validés en écriture. Trier sur `id`
     * seul ne marcherait pas — c'est une chaine, donc `vocab-hsk-100` y précède `vocab-hsk-2`.
     */
    @Query(
        """SELECT v.id, v.level, LENGTH(v.hanzi) AS charCount, MIN(CASE WHEN c.writeLevel IS NOT NULL AND c.writeLevel <= :goalLevel THEN 1 ELSE 0 END) AS written
           FROM vocabulary v
           INNER JOIN character_words w ON w.vocabId = v.id
           INNER JOIN characters c ON c.id = w.charId
           WHERE v.level <= :maxLevel AND v.glossable = 1 AND LENGTH(v.hanzi) > 1
           GROUP BY v.id, v.level, v.hanzi
           ORDER BY v.level, MAX(c.introOrder), v.id LIMIT :limit OFFSET :offset"""
    )
    suspend fun wordRefsByLevel(maxLevel: Int, goalLevel: Int, limit: Int, offset: Int): List<WordRefRow>

    /**
     * Pendant de [refsFor] pour le vocabulaire : de quoi retrouver la taille d'un mot désigné par
     * son seul identifiant. `charCount` se lit sur l'écriture, comme dans [wordRefsByLevel], et
     * non sur les lignes de jointure : 妈妈 n'en tient qu'une pour deux cases.
     */
    @Query(
        """SELECT v.id, v.level, LENGTH(v.hanzi) AS charCount, MIN(CASE WHEN c.writeLevel IS NOT NULL AND c.writeLevel <= :goalLevel THEN 1 ELSE 0 END) AS written
           FROM vocabulary v
           INNER JOIN character_words w ON w.vocabId = v.id
           INNER JOIN characters c ON c.id = w.charId
           WHERE v.id IN (:ids) GROUP BY v.id, v.level, v.hanzi"""
    )
    suspend fun wordRefsFor(ids: List<String>, goalLevel: Int): List<WordRefRow>

    @Query("SELECT * FROM vocabulary WHERE id = :id")
    suspend fun wordDetail(id: String): VocabularyEntity?

    /**
     * Les caractères d'un mot, dans l'ordre de l'écriture, pour sa fiche. Un caractère répété
     * n'y figure qu'une fois : `character_words` a pour clé (caractère, mot).
     */
    @Query(
        """SELECT c.* FROM characters c
           INNER JOIN character_words w ON w.charId = c.id
           WHERE w.vocabId = :vocabId ORDER BY w.position"""
    )
    suspend fun charactersOfWord(vocabId: String): List<CharacterEntity>

    /**
     * Les mots d'un niveau pour la grille de maîtrise, dans l'ordre où le programme les
     * introduira — celui de [wordRefsByLevel], au rang du dernier de leurs caractères.
     *
     * N'y figure que ce qui reçoit une carte de vocabulaire, donc ce dont l'état peut être autre
     * chose que « non vu » : ni les mots non glossables — particules, classificateurs —, ni les
     * mots d'un seul caractère, qui se suivent dans la grille des caractères. Les uns comme les
     * autres n'y seraient que des cases grises impossibles à faire changer de couleur.
     */
    @Query(
        """SELECT v.id, v.hanzi, v.pinyin, v.meanings, v.level,
                  MIN(CASE WHEN c.writeLevel IS NOT NULL AND c.writeLevel <= :goalLevel THEN 1 ELSE 0 END) AS written
           FROM vocabulary v
           INNER JOIN character_words w ON w.vocabId = v.id
           INNER JOIN characters c ON c.id = w.charId
           WHERE v.level = :level AND v.glossable = 1 AND LENGTH(v.hanzi) > 1
           GROUP BY v.id, v.hanzi, v.pinyin, v.meanings, v.level
           ORDER BY MAX(c.introOrder), v.id"""
    )
    fun wordCellsForLevel(level: Int, goalLevel: Int): Flow<List<WordCell>>

    /** Tous les caractères pour le lexique, niveau par niveau dans l'ordre du programme. */
    @Query(
        """SELECT id, glyph, level, writeLevel, pinyin, meanings, introOrder
           FROM characters ORDER BY level, introOrder"""
    )
    suspend fun lexiconCharacters(): List<LexiconCharacterRow>

    /**
     * Tous les mots à carte pour le lexique : ceux de [wordCellsForLevel], tous niveaux
     * confondus, niveau par niveau.
     */
    @Query(
        """SELECT v.id, v.hanzi, v.pinyin, v.meanings, v.level,
                  MIN(CASE WHEN c.writeLevel IS NOT NULL AND c.writeLevel <= :goalLevel THEN 1 ELSE 0 END) AS written
           FROM vocabulary v
           INNER JOIN character_words w ON w.vocabId = v.id
           INNER JOIN characters c ON c.id = w.charId
           WHERE v.glossable = 1 AND LENGTH(v.hanzi) > 1
           GROUP BY v.id, v.hanzi, v.pinyin, v.meanings, v.level
           ORDER BY v.level, MAX(c.introOrder), v.id"""
    )
    suspend fun lexiconWords(goalLevel: Int): List<WordCell>

    /**
     * Les caractères désignés par leurs glyphes.
     *
     * C'est ce qui permet de composer les cases d'un mot à partir de son écriture plutôt que de
     * la table de jointure : celle-ci a pour clé (caractère, mot) et ne peut donc pas dire qu'un
     * caractère y paraît deux fois. 妈妈 n'y tient qu'une ligne, et sa carte ne demandait qu'une
     * case — le mot était validé sans avoir été écrit en entier.
     */
    @Query(
        """SELECT id, glyph, level, writeLevel, pinyin, meanings, strokeCount, radical, decomposition
           FROM characters WHERE glyph IN (:glyphs)"""
    )
    suspend fun detailsForGlyphs(glyphs: List<String>): List<CharacterDetail>

    /**
     * Les lectures attestées d'un caractère isolé, prises dans la liste officielle du vocabulaire.
     *
     * Le pinyin porté par un caractère vient du dictionnaire et n'en donne qu'une lecture, la
     * première venue : 的 y est `di2`, 了 `liao3`, 行 `hang2` — jamais celle qu'on emploie. Les
     * entrées de vocabulaire d'un seul caractère, elles, viennent de la liste HSK et donnent la
     * ou les lectures réellement enseignées, 行 sous ses deux formes `xíng` et `háng`. C'est donc
     * elles qui font foi pour interroger la prononciation, et toutes sont acceptées : hors
     * contexte, un caractère polyphonique n'a pas de lecture unique.
     *
     * Les doublons sont écartés en SQL : un même caractère porte une entrée par niveau où il
     * est enseigné — 点 en a une au HSK 1 et une au HSK 2, toutes deux `diǎn` —, et la correction
     * affichait alors « diǎn ou diǎn », comme si deux lectures s'opposaient.
     */
    @Query("SELECT DISTINCT pinyin FROM vocabulary WHERE hanzi = :hanzi")
    suspend fun readingsOf(hanzi: String): List<String>

    /**
     * Les liens caractère → mot pour un lot de mots. Le déblocage d'un mot demande de connaître
     * l'état FSRS de chacun de ses caractères ; interroger mot par mot ferait une requête par
     * candidat à chaque séance.
     */
    @Query("SELECT * FROM character_words WHERE vocabId IN (:ids)")
    suspend fun componentsOf(ids: List<String>): List<CharacterWordEntity>

    /**
     * Candidats à la découverte de phrases, du plus simple au plus avancé.
     *
     * Aucun ordre pédagogique n'est pré-calculé côté phrases : à niveau égal, la plus courte
     * d'abord, ce qui met les phrases les plus lisibles en tête. L'identifiant Tatoeba départage,
     * pour que deux séances identiques donnent la même liste.
     */
    @Query(
        """SELECT s.id, s.level, s.blankVocabId, v.glossable AS blankGlossable, s.blankLength
           FROM sentences s INNER JOIN vocabulary v ON v.id = s.blankVocabId
           WHERE s.level <= :maxLevel
           ORDER BY s.level, LENGTH(s.hanzi), s.id LIMIT :limit OFFSET :offset"""
    )
    suspend fun sentenceRefsByLevel(maxLevel: Int, limit: Int, offset: Int): List<SentenceRefRow>

    @Query("SELECT * FROM sentences WHERE id = :id")
    suspend fun sentenceDetail(id: String): SentenceEntity?

    /**
     * Celles de ces phrases que le catalogue connaît encore.
     *
     * Le corpus est vivant : il est refait depuis Tatoeba, et une phrase peut en disparaître — le
     * jour où l'on a retiré celles qui figuraient deux fois à la ponctuation près, quatre-vingts
     * ont quitté la base d'un coup. La progression, elle, reste : voir
     * `LearningRepository.stillInCatalogue`, qui dit ce que coûte un état devenu orphelin.
     */
    @Query("SELECT id FROM sentences WHERE id IN (:ids)")
    suspend fun sentenceIdsIn(ids: List<String>): List<String>

    /** Ce qu'un lot de phrases demande de connaitre, pour trancher leur sélection en une requête. */
    @Query("SELECT * FROM sentence_items WHERE sentenceId IN (:ids)")
    suspend fun itemsOf(ids: List<String>): List<SentenceItemEntity>


    /**
     * De quoi fabriquer les questions d'un HSK blanc : la phrase, sa traduction, son trou, et la
     * forme chinoise du mot masqué.
     *
     * Le tirage est aléatoire et borné : deux passages du même examen blanc ne doivent pas poser
     * les mêmes questions, sans quoi le second ne mesurerait que le souvenir du premier. Le corpus
     * le permet largement — 1 185 phrases au seul niveau 1 pour trente questions.
     */
    @Query(
        """SELECT s.id, s.hanzi, s.french, s.blankStart, s.blankLength, v.hanzi AS blankWord
           FROM sentences s INNER JOIN vocabulary v ON v.id = s.blankVocabId
           WHERE s.level <= :maxLevel
           ORDER BY RANDOM() LIMIT :limit"""
    )
    suspend fun examSentences(maxLevel: Int, limit: Int): List<ExamSentenceRow>

    /**
     * Mots candidats aux leurres d'une banque : ceux qui portent une carte, donc ceux dont on
     * peut attendre qu'ils soient reconnus à l'écrit.
     */
    @Query(
        """SELECT id, hanzi FROM vocabulary
           WHERE level <= :maxLevel AND glossable = 1 AND LENGTH(hanzi) > 1
           ORDER BY RANDOM() LIMIT :limit"""
    )
    suspend fun examWords(maxLevel: Int, limit: Int): List<ExamWordRow>
}

@Database(
    entities = [
        CharacterEntity::class, CharacterGraphicsEntity::class, VocabularyEntity::class,
        CharacterWordEntity::class, SentenceEntity::class, SentenceItemEntity::class
    ],
    version = 7,
    exportSchema = true
)
abstract class CatalogDatabase : RoomDatabase() {
    abstract fun catalog(): CatalogDao
}
