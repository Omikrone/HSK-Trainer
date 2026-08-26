package fr.hanzicoach.data.progress

import androidx.room.*
import kotlinx.coroutines.flow.Flow

/**
 * Compétences travaillées. Un même exercice ne porte pas sur la même nature d'objet selon la
 * compétence : les trois premières sont des compétences de caractère, les suivantes portent sur
 * un mot ou une phrase (voir [ItemType]).
 */
enum class Skill { RECOGNITION, WRITING, TONE, WORD_PRODUCTION, CLOZE }

/**
 * Nature de l'objet révisé. Les états FSRS et le journal de révision sont communs aux trois :
 * c'est le même moteur d'oubli qui les planifie. En revanche, tout agrégat qui parle de
 * « caractères » — quota de nouveautés, grille, moitié « caractères » d'un niveau — doit filtrer
 * sur `CHARACTER`, sinon les mots et les phrases s'y compteraient en douce.
 */
enum class ItemType { CHARACTER, WORD, SENTENCE }

/** Phase de la séance d'où provient une réponse (voir DailySessionPlanner). */
enum class Phase { VERIFICATION, DISCOVERY, REVIEW, RECOVERY, PRACTICE, RELEARNING }

/** Ce que l'utilisateur a déclaré connaître au triage initial. */
enum class Claim { RECOGNISED, WRITTEN }

/**
 * `level` est volontairement dupliqué depuis le catalogue : les deux bases sont séparées, donc
 * SQLite ne peut pas les joindre. Sans cette copie, tout agrégat « maîtrise par niveau HSK »
 * devrait remonter en mémoire pour être recoupé côté Kotlin.
 *
 * `itemId` est unique tous types confondus — le catalogue préfixe les identifiants (`char-4f60`,
 * `vocab-hsk-…`) —, donc `itemType` n'a pas besoin d'entrer dans la clé primaire.
 */
@Entity(
    tableName = "learning_states",
    primaryKeys = ["itemId", "skill"],
    indices = [Index("dueEpochMillis"), Index("level"), Index("itemType")]
)
data class LearningStateEntity(
    val itemId: String,
    val itemType: String,
    val skill: String,
    val level: Int,
    val stabilityDays: Double,
    val difficulty: Double,
    val dueEpochMillis: Long,
    val lapses: Int,
    val lastReviewEpochMillis: Long?
)

@Entity(tableName = "review_events", indices = [Index("reviewedAt"), Index("itemId"), Index("itemType")])
data class ReviewEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: String,
    val itemType: String,
    val skill: String,
    val phase: String,
    val rating: String,
    val success: Boolean,
    val durationMillis: Long,
    val hintsUsed: Int,
    val wrongStrokes: Int,
    val reviewedAt: Long
)

/**
 * Une déclaration de triage. `revokedAt` non nul = la vérification a infirmé la déclaration ;
 * le caractère repart alors en découverte complète plutôt que de rester une révision ratée.
 *
 * Reste explicitement portée par un caractère : le triage initial ne présente que des
 * caractères, jamais des mots ni des phrases.
 */
@Entity(tableName = "knowledge_claims")
data class KnowledgeClaimEntity(
    @PrimaryKey val charId: String,
    val claim: String,
    val level: Int,
    val claimedAt: Long,
    val revokedAt: Long? = null
)

/**
 * Un HSK blanc passé, avec son score et son détail par partie.
 *
 * Sa propre table, et non une `Phase` de plus dans le journal de révision. Un examen ne décale
 * aucune échéance, ne fait avancer aucun état FSRS, et ne doit peser sur aucune des mesures qui
 * décident du rythme : y entrer par `review_events` aurait obligé à l'exclure explicitement de
 * `answeredSince`, `playedSince`, `outcomesSince` et des deux comptes de validation — cinq
 * requêtes à ne pas oublier, dont l'oubli se serait vu des semaines plus tard, sous la forme d'un
 * rythme qui ralentit sans raison après un examen raté.
 *
 * `byPart` est un JSON compact plutôt que trois colonnes : ce détail ne se filtre ni ne s'agrège,
 * il ne fait que se réafficher tel quel, et les parties du blanc changeront avant le schéma.
 */
@Entity(tableName = "exam_results", indices = [Index("takenAt"), Index("level")])
data class ExamResultEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val level: Int,
    val score: Int,
    val correct: Int,
    val total: Int,
    val byPart: String,
    val passed: Boolean,
    val takenAt: Long
)

data class MasteryRow(val itemId: String, val skill: String, val stabilityDays: Double, val lapses: Int, val dueEpochMillis: Long)

/** Une réponse du jour, réduite à ce que le planificateur en fait (voir [ProgressDao.playedSince]). */
data class PlayedCardRow(val itemId: String, val itemType: String, val skill: String, val phase: String)

/** Combien de fois un couple (objet, compétence) a été rejoué en révision libre aujourd'hui. */
data class PracticeCountRow(val itemId: String, val skill: String, val plays: Int)

/** Réussite observée sur une période, pour une nature d'objets (voir [ProgressDao.outcomesSince]). */
data class OutcomeRow(val itemType: String, val total: Int, val successes: Int)
data class LevelProgress(val level: Int, val mastered: Int, val learning: Int)
data class DailyCount(val day: String, val total: Int)

@Dao
interface ProgressDao {
    /**
     * États d'un niveau pour une nature donnée, de quoi colorer une grille de maîtrise.
     *
     * La nature est un paramètre parce que les grilles sont deux — caractères et mots — et
     * qu'elles ne doivent surtout pas mélanger leurs états : les identifiants sont distincts,
     * mais un mot d'un seul caractère et son caractère porteraient sinon la même case.
     */
    @Query(
        """SELECT itemId, skill, stabilityDays, lapses, dueEpochMillis FROM learning_states
           WHERE level = :level AND itemType = :itemType"""
    )
    fun masteryForLevel(level: Int, itemType: String): Flow<List<MasteryRow>>

    @Query("SELECT * FROM learning_states WHERE dueEpochMillis <= :now ORDER BY dueEpochMillis LIMIT :limit")
    suspend fun due(now: Long, limit: Int): List<LearningStateEntity>

    @Query("SELECT COUNT(*) FROM learning_states WHERE dueEpochMillis <= :now AND itemType = 'CHARACTER'")
    fun dueCount(now: Long): Flow<Int>

    @Query("SELECT * FROM learning_states WHERE itemId = :itemId")
    suspend fun statesFor(itemId: String): List<LearningStateEntity>

    @Query(
        """SELECT level,
                  SUM(CASE WHEN stabilityDays >= 21 THEN 1 ELSE 0 END) AS mastered,
                  SUM(CASE WHEN stabilityDays <  21 THEN 1 ELSE 0 END) AS learning
           FROM learning_states WHERE skill = :skill AND itemType = 'CHARACTER' GROUP BY level"""
    )
    fun progressByLevel(skill: String): Flow<List<LevelProgress>>

    @Query(
        """SELECT date(reviewedAt / 1000, 'unixepoch', 'localtime') AS day, COUNT(*) AS total
           FROM review_events WHERE reviewedAt >= :since GROUP BY day ORDER BY day"""
    )
    fun dailyCounts(since: Long): Flow<List<DailyCount>>

    /**
     * Cartes de la séance du jour déjà répondues. La révision libre en est exclue : c'est elle
     * qui permet d'enchaîner les séances, elle ne peut donc pas servir à décider que la séance
     * du jour est faite.
     */
    @Query("SELECT COUNT(*) FROM review_events WHERE reviewedAt >= :dayStart AND phase <> 'PRACTICE'")
    suspend fun answeredSince(dayStart: Long): Int

    /**
     * Les cartes de la séance du jour déjà jouées aujourd'hui, dans l'ordre où elles l'ont été.
     *
     * Une seule lecture répond à tout ce que le planificateur doit savoir de la journée écoulée :
     * ce qui ne doit pas revenir, combien de nouveautés ont été introduites par nature, et ce que
     * tout cela a coûté au budget du jour. Les répétitions comptent — une carte ratée puis
     * rejouée en rattrapage a bien été travaillée deux fois.
     *
     * La révision libre en est exclue, comme partout ailleurs : elle ne doit rien retirer de la
     * séance du jour, sans quoi s'entraîner le matin ferait disparaître le programme du soir.
     */
    @Query(
        """SELECT itemId, itemType, skill, phase FROM review_events
           WHERE reviewedAt >= :dayStart AND phase <> 'PRACTICE' ORDER BY id"""
    )
    suspend fun playedSince(dayStart: Long): List<PlayedCardRow>

    /**
     * Ce que la révision libre a déjà rejoué aujourd'hui, et combien de fois.
     *
     * C'est sa seule mémoire : elle n'écrit aucun état FSRS — c'est sa raison d'être —, si bien que
     * rien d'autre ne distingue une carte qu'on vient de faire d'une carte qu'on n'a jamais
     * touchée. Sans ce compte, quitter la révision et y revenir reposait exactement les mêmes
     * exercices, l'ordre de fragilité étant lui aussi inchangé.
     *
     * Le compte, et pas seulement la présence : c'est lui qui donne des **tours**. Une fois tout
     * rejoué une fois, tout redevient éligible ensemble, et la révision libre reste ce qu'elle
     * promet — une porte qui ne se ferme pas.
     */
    @Query(
        """SELECT itemId, skill, COUNT(*) AS plays FROM review_events
           WHERE reviewedAt >= :dayStart AND phase = 'PRACTICE' GROUP BY itemId, skill"""
    )
    suspend fun practicedSince(dayStart: Long): List<PracticeCountRow>

    /**
     * Réussite observée sur une période, par nature d'objets.
     *
     * C'est l'un des deux signaux qui règlent le rythme quotidien (voir `PaceController`) : il
     * répond à « est-ce que ce que j'ai déjà appris tient ? ». Trois phases sur six en sont
     * écartées, et chacune pour une raison qui lui est propre :
     *
     * - `DISCOVERY` : la note d'une première rencontre mesure la difficulté du caractère, pas la
     *   rétention. Un utilisateur qui découvre bien et oublie tout aurait l'air de très bien s'en
     *   sortir.
     * - `RECOVERY` : c'est la seconde chance d'une carte déjà comptée en échec. La compter deux
     *   fois pénalise ou récompense deux fois le même évènement.
     * - `VERIFICATION` : elle juge une déclaration de triage — donc la mémoire d'avant
     *   l'application — et pas le rythme auquel on introduit du neuf.
     *
     * `PRACTICE` en est exclue comme partout ailleurs : la révision libre ne mesure rien qui
     * doive compter. `RELEARNING` y entre en revanche : c'est une révision, avec son
     * enseignement en préambule.
     */
    @Query(
        """SELECT itemType, COUNT(*) AS total, SUM(success) AS successes FROM review_events
           WHERE reviewedAt >= :since AND phase IN ('REVIEW', 'RELEARNING') GROUP BY itemType"""
    )
    suspend fun outcomesSince(since: Long): List<OutcomeRow>

    /**
     * Objets déjà rencontrés, seuls candidats possibles à la révision libre.
     *
     * Toutes natures confondues : celle-ci rejoue désormais les mots et les phrases comme les
     * caractères, et un compte limité aux caractères aurait déclaré la révision libre vide pour
     * qui n'aurait travaillé que du vocabulaire.
     */
    @Query("SELECT COUNT(DISTINCT itemId) FROM learning_states")
    suspend fun knownItemCount(): Int

    /**
     * Caractères d'un niveau validés : **écrits de mémoire** au moins une fois dans
     * l'application, et dont l'état d'écriture n'est pas retombé sous le seuil.
     *
     * La compétence est exigée, et pas seulement la réussite. Sans le filtre sur `WRITING`,
     * n'importe quelle compétence faisait l'affaire : confirmer une déclaration de triage par une
     * carte de reconnaissance — quatre gloses, une à désigner — validait le caractère, et un HSK 1
     * entièrement déclaré s'achevait sans qu'un seul trait ait été tracé. Le filtre porte aussi
     * sur l'évènement : l'état d'écriture d'une déclaration « je sais l'écrire » est amorcé sans
     * qu'aucun tracé n'ait été demandé, et la réussite d'une autre compétence en aurait tenu lieu.
     *
     * La réussite passée est exigée en plus de la stabilité courante, sinon cette déclaration
     * amorcée suffirait à elle seule à faire passer au niveau suivant.
     *
     * Les réussites en révision libre ne comptent pas : cette séance-là ne fait pas progresser
     * l'acquisition, elle entretient ce qui est déjà acquis.
     *
     * Le filtre `itemType` est ce qui garde la progression de niveau pilotée par les caractères
     * seuls : sans lui, les mots et les phrases du niveau feraient franchir le palier bien avant
     * que les caractères soient sus.
     */
    @Query(
        """SELECT COUNT(DISTINCT s.itemId) FROM learning_states s
           WHERE s.level = :level AND s.itemType = 'CHARACTER' AND s.skill = 'WRITING'
             AND s.stabilityDays >= :minStability
             AND EXISTS (SELECT 1 FROM review_events e
                         WHERE e.itemId = s.itemId AND e.skill = 'WRITING'
                           AND e.success = 1 AND e.phase <> 'PRACTICE')"""
    )
    suspend fun countValidatedForLevel(level: Int, minStability: Double): Int

    /**
     * Mots d'un niveau validés : **écrits de mémoire** depuis leur sens français au moins une
     * fois, et dont l'état de production n'est pas retombé sous le seuil.
     *
     * Exactement les mêmes exigences que pour un caractère, à la compétence près : un niveau HSK
     * ne se franchit plus sur ses seuls caractères, il demande aussi son vocabulaire. Savoir
     * tracer 电 et 脑 ne dit pas qu'« ordinateur » s'écrit 电脑, et c'est pourtant la moitié de ce
     * qu'un niveau enseigne.
     */
    @Query(
        """SELECT COUNT(DISTINCT s.itemId) FROM learning_states s
           WHERE s.level = :level AND s.itemType = 'WORD' AND s.skill = 'WORD_PRODUCTION'
             AND s.stabilityDays >= :minStability
             AND EXISTS (SELECT 1 FROM review_events e
                         WHERE e.itemId = s.itemId AND e.skill = 'WORD_PRODUCTION'
                           AND e.success = 1 AND e.phase <> 'PRACTICE')"""
    )
    suspend fun countValidatedWordsForLevel(level: Int, minStability: Double): Int


    /**
     * Objets d'un niveau dont l'apprentissage est **commencé** : un état de la compétence qui
     * enseigne existe déjà, quelle que soit sa solidité.
     *
     * À ne pas confondre avec [countValidatedForLevel], qui exige en plus un tracé réussi. Les
     * deux comptes servent à deux questions différentes : « le niveau est-il acquis ? » se juge
     * sur la validation, mais « combien reste-t-il à **introduire** ? » se juge ici. Un caractère
     * déclaré « je sais l'écrire » au triage n'est pas validé — aucune preuve n'a été faite — et
     * ne sera pourtant jamais proposé en découverte : le compter comme neuf faisait facturer une
     * découverte complète à chacun des deux cents caractères d'un triage généreux, et
     * l'application réclamait trente-cinq minutes par jour là où le quart suffisait.
     */
    @Query(
        """SELECT COUNT(DISTINCT itemId) FROM learning_states
           WHERE level = :level AND itemType = 'CHARACTER' AND skill = 'WRITING'"""
    )
    suspend fun countStartedForLevel(level: Int): Int

    @Query(
        """SELECT COUNT(DISTINCT itemId) FROM learning_states
           WHERE level = :level AND itemType = 'WORD' AND skill = 'WORD_PRODUCTION'"""
    )
    suspend fun countStartedWordsForLevel(level: Int): Int

    @Upsert suspend fun save(state: LearningStateEntity)
    @Upsert suspend fun saveAll(states: List<LearningStateEntity>)
    @Insert suspend fun record(event: ReviewEventEntity)
    @Query("DELETE FROM learning_states WHERE itemId = :itemId AND skill = :skill")
    suspend fun deleteState(itemId: String, skill: String)

    @Upsert suspend fun claim(claim: KnowledgeClaimEntity)
    @Upsert suspend fun claimAll(claims: List<KnowledgeClaimEntity>)
    @Query("SELECT * FROM knowledge_claims WHERE revokedAt IS NULL")
    fun activeClaims(): Flow<List<KnowledgeClaimEntity>>

    @Query("SELECT * FROM knowledge_claims WHERE revokedAt IS NULL")
    suspend fun activeClaimsOnce(): List<KnowledgeClaimEntity>

    /**
     * Caractères dont l'écriture a déjà été travaillée, quel qu'en soit le résultat.
     *
     * C'est le journal, et non les états FSRS, qui fait foi ici : un état peut manquer — une
     * restauration de sauvegarde incomplète, une base recréée par migration destructive — alors
     * que le journal, lui, garde la trace de ce qui a été enseigné. Sans ce recours, un caractère
     * déjà tracé de mémoire repassait en découverte comme s'il était neuf.
     */
    @Query("SELECT DISTINCT itemId FROM review_events WHERE skill = 'WRITING' AND itemType = 'CHARACTER'")
    suspend fun writtenCharIds(): List<String>

    /** Caractères déjà passés par une carte de vérification, quel qu'en soit le résultat. */
    @Query("SELECT DISTINCT itemId FROM review_events WHERE phase = 'VERIFICATION' AND itemType = 'CHARACTER'")
    suspend fun verifiedCharIds(): List<String>
    @Query("UPDATE knowledge_claims SET revokedAt = :now WHERE charId = :charId")
    suspend fun revokeClaim(charId: String, now: Long)
    @Query("DELETE FROM knowledge_claims") suspend fun clearClaims()

    @Query("SELECT * FROM learning_states") suspend fun listStates(): List<LearningStateEntity>
    @Query("SELECT * FROM review_events ORDER BY id") suspend fun listEvents(): List<ReviewEventEntity>
    @Query("DELETE FROM learning_states") suspend fun clearStates()
    @Query("DELETE FROM review_events") suspend fun clearEvents()

    @Insert suspend fun recordExam(result: ExamResultEntity)
    @Insert suspend fun recordExams(results: List<ExamResultEntity>)

    /** Les examens passés, du plus récent au plus ancien. */
    @Query("SELECT * FROM exam_results ORDER BY takenAt DESC")
    suspend fun examResults(): List<ExamResultEntity>

    /** Le meilleur score obtenu à ce niveau, ou `null` si aucun examen n'y a été passé. */
    @Query("SELECT MAX(score) FROM exam_results WHERE level = :level")
    suspend fun bestExamScore(level: Int): Int?

    @Query("DELETE FROM exam_results") suspend fun clearExams()
    @Insert suspend fun recordAll(events: List<ReviewEventEntity>)
}

@Database(
    entities = [
        LearningStateEntity::class,
        ReviewEventEntity::class,
        KnowledgeClaimEntity::class,
        ExamResultEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class ProgressDatabase : RoomDatabase() {
    abstract fun progress(): ProgressDao
}
