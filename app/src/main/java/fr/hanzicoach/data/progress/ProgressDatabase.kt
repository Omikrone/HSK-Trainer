package fr.hanzicoach.data.progress

import androidx.room.*
import kotlinx.coroutines.flow.Flow

/*
 * Les colonnes `skill`, `itemType`, `phase` et `claim` portent le nom d'une constante de
 * `fr.hanzicoach.domain` — Skill, ItemType, Phase, Claim — et se relisent par leur `valueOf`.
 *
 * Ces énumérations vivaient aussi ici, recopiées à l'identique. Rien ne les tenait d'accord : en
 * ajouter une valeur d'un seul côté compilait sans un mot, et ne se voyait qu'au premier `valueOf`
 * venu, des mois plus tard, sur l'appareil. Le domaine en est désormais la seule source, et les
 * colonnes restent du texte — c'est ce qui permet à une sauvegarde d'être relue par une version
 * qui ne connaît pas encore toutes les valeurs.
 */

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

data class MasteryRow(
    val itemId: String,
    val skill: String,
    val stabilityDays: Double,
    val lapses: Int,
    val dueEpochMillis: Long,
    /**
     * La dernière réponse donnée à ce couple (objet, compétence) était fausse.
     *
     * Faux quand il n'y en a jamais eu : un état amorcé par le triage n'a rien raté (voir
     * [ProgressDao.masteryForLevel]).
     */
    val lastMissed: Boolean = false
)

/** Une réponse du jour, réduite à ce que le planificateur en fait (voir [ProgressDao.playedSince]). */
data class PlayedCardRow(
    val itemId: String,
    val itemType: String,
    val skill: String,
    val phase: String,
    /** La réponse était juste. C'est elle qui dit s'il reste un rattrapage à poser. */
    val success: Boolean
)

/** Un couple (objet, compétence), la clé par laquelle le planificateur désigne une carte. */
data class ItemSkillRow(val itemId: String, val skill: String)

/** Combien de fois un couple (objet, compétence) a été rejoué en révision libre aujourd'hui. */
data class PracticeCountRow(val itemId: String, val skill: String, val plays: Int)

/** Réussite observée sur une période, pour une nature d'objets (voir [ProgressDao.outcomesSince]). */
data class OutcomeRow(val itemType: String, val total: Int, val successes: Int)

/** L'heure d'une réponse et le temps passé dessus (voir [ProgressDao.answersSince]). */
data class AnswerTimeRow(val reviewedAt: Long, val durationMillis: Long)

@Dao
interface ProgressDao {
    /**
     * États d'un niveau pour une nature donnée, de quoi colorer une grille de maîtrise.
     *
     * La nature est un paramètre parce que les grilles sont deux — caractères et mots — et
     * qu'elles ne doivent surtout pas mélanger leurs états : les identifiants sont distincts,
     * mais un mot d'un seul caractère et son caractère porteraient sinon la même case.
     *
     * `lastMissed` va chercher dans le journal la dernière réponse donnée à chaque couple (objet,
     * compétence) : c'est elle qui décide du rouge, et un état FSRS ne la porte pas — sa stabilité
     * dit à quelle échéance l'objet revient, jamais si le dernier essai est tombé juste (voir
     * [fr.hanzicoach.domain.LearningState.struggling]). La révision libre en est exclue, comme
     * partout : s'entraîner n'est pas être interrogé. Sans réponse du tout — un état semé par le
     * triage —, on tient la dernière pour juste : rien n'a été manqué.
     */
    @Query(
        """SELECT s.itemId, s.skill, s.stabilityDays, s.lapses, s.dueEpochMillis,
                  COALESCE((SELECT e.success FROM review_events e
                            WHERE e.itemId = s.itemId AND e.skill = s.skill AND e.phase <> 'PRACTICE'
                            ORDER BY e.id DESC LIMIT 1), 1) = 0 AS lastMissed
           FROM learning_states s
           WHERE s.level = :level AND s.itemType = :itemType"""
    )
    fun masteryForLevel(level: Int, itemType: String): Flow<List<MasteryRow>>

    /** Les états de tous les niveaux pour une nature, comme [masteryForLevel] : lexique et progrès. */
    @Query(
        """SELECT s.itemId, s.skill, s.stabilityDays, s.lapses, s.dueEpochMillis,
                  COALESCE((SELECT e.success FROM review_events e
                            WHERE e.itemId = s.itemId AND e.skill = s.skill AND e.phase <> 'PRACTICE'
                            ORDER BY e.id DESC LIMIT 1), 1) = 0 AS lastMissed
           FROM learning_states s
           WHERE s.itemType = :itemType"""
    )
    suspend fun masteryAll(itemType: String): List<MasteryRow>

    /** Les états d'un seul élément, comme [masteryAll] : l'étape affichée sur sa fiche. */
    @Query(
        """SELECT s.itemId, s.skill, s.stabilityDays, s.lapses, s.dueEpochMillis,
                  COALESCE((SELECT e.success FROM review_events e
                            WHERE e.itemId = s.itemId AND e.skill = s.skill AND e.phase <> 'PRACTICE'
                            ORDER BY e.id DESC LIMIT 1), 1) = 0 AS lastMissed
           FROM learning_states s
           WHERE s.itemId = :itemId"""
    )
    suspend fun masteryFor(itemId: String): List<MasteryRow>

    @Query("SELECT * FROM learning_states WHERE itemId = :itemId")
    suspend fun statesFor(itemId: String): List<LearningStateEntity>

    /**
     * Cartes de la séance du jour déjà répondues. La révision libre en est exclue : c'est elle
     * qui permet d'enchaîner les séances, elle ne peut donc pas servir à décider que la séance
     * du jour est faite.
     */
    @Query("SELECT COUNT(*) FROM review_events WHERE reviewedAt >= :dayStart AND phase <> 'PRACTICE'")
    suspend fun answeredSince(dayStart: Long): Int

    /**
     * Heures des réponses données depuis [since], révision libre comprise : de quoi cocher les
     * jours de pratique (« Cette semaine », « 4 semaines ») sans relire tout le journal.
     */
    @Query("SELECT reviewedAt FROM review_events WHERE reviewedAt >= :since")
    suspend fun answerTimesSince(since: Long): List<Long>

    /**
     * Heures et durées des réponses données depuis [since], révision libre comprise : de quoi
     * teinter les jours de « 4 semaines » selon le temps passé, sans relire tout le journal.
     */
    @Query("SELECT reviewedAt, durationMillis FROM review_events WHERE reviewedAt >= :since")
    suspend fun answersSince(since: Long): List<AnswerTimeRow>

    /**
     * Les cartes de la séance du jour déjà jouées aujourd'hui, dans l'ordre où elles l'ont été.
     *
     * Une seule lecture répond à tout ce que le planificateur doit savoir de la journée écoulée :
     * ce qui ne doit pas revenir, combien de nouveautés ont été introduites par nature, ce que tout
     * cela a coûté au budget du jour, et ce qui reste à rattraper. Les répétitions comptent — une
     * carte ratée puis rejouée en rattrapage a bien été travaillée deux fois, et c'est bien la
     * dernière des deux qui dit s'il reste quelque chose à reprendre.
     *
     * La révision libre en est exclue, comme partout ailleurs : elle ne doit rien retirer de la
     * séance du jour, sans quoi s'entraîner le matin ferait disparaître le programme du soir.
     */
    @Query(
        """SELECT itemId, itemType, skill, phase, success FROM review_events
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
     * Objets validés parmi ceux qu'on désigne : **retrouvés de mémoire** au moins une fois dans
     * l'application, dans l'une des compétences acceptées, et dont cet état-là n'est pas retombé
     * sous le seuil.
     *
     * **Pourquoi une liste d'identifiants** plutôt qu'un niveau. Ce que le standard exige d'un
     * caractère — le tracé ou la seule reconnaissance — vit dans le catalogue, et les deux bases
     * ne peuvent pas être jointes par SQLite. C'est donc l'appelant qui apporte le partage,
     * calculé côté catalogue (voir `LearningRepository.levelStatus`). Un niveau compte au plus
     * 441 caractères, très en deçà de la limite de variables liées.
     *
     * **Pourquoi plusieurs compétences.** Savoir écrire vaut savoir reconnaître (voir
     * [HskDemand.satisfiedBy]) : un caractère demandé en lecture seule se valide aussi bien par
     * sa carte de reconnaissance que par un tracé réussi. L'inverse est faux, et l'appelant ne
     * passe alors que `WRITING`.
     *
     * La compétence est exigée, et pas seulement la réussite. Sans ce filtre, n'importe laquelle
     * faisait l'affaire : confirmer une déclaration de triage par une carte de reconnaissance
     * validait le tracé, et un HSK 1 entièrement déclaré s'achevait sans qu'un seul trait ait été
     * tracé. Le filtre porte aussi sur l'évènement, et corrèle les deux : l'état d'écriture d'une
     * déclaration « je sais l'écrire » est amorcé sans qu'aucun tracé n'ait été demandé, et la
     * réussite d'une autre compétence en aurait tenu lieu.
     *
     * La réussite passée est exigée en plus de la stabilité courante, sinon cette déclaration
     * amorcée suffirait à elle seule à faire passer au niveau suivant. Les réussites en révision
     * libre ne comptent pas : cette séance-là entretient ce qui est acquis, elle ne l'acquiert
     * pas.
     */
    @Query(
        """SELECT COUNT(DISTINCT s.itemId) FROM learning_states s
           WHERE s.itemId IN (:ids) AND s.skill IN (:skills)
             AND s.stabilityDays >= :minStability
             AND EXISTS (SELECT 1 FROM review_events e
                         WHERE e.itemId = s.itemId AND e.skill = s.skill
                           AND e.success = 1 AND e.phase <> 'PRACTICE')"""
    )
    suspend fun countValidatedIn(ids: List<String>, skills: List<String>, minStability: Double): Int

    /**
     * Objets dont l'apprentissage est **commencé** : un état de l'une de ces compétences existe
     * déjà, quelle que soit sa solidité.
     *
     * À ne pas confondre avec [countValidatedIn], qui exige en plus une réussite. Les deux
     * comptes servent à deux questions différentes : « le niveau est-il acquis ? » se juge sur la
     * validation, mais « combien reste-t-il à **introduire** ? » se juge ici. Un caractère
     * déclaré « je sais l'écrire » au triage n'est pas validé — aucune preuve n'a été faite — et
     * ne sera pourtant jamais proposé en découverte : le compter comme neuf faisait facturer une
     * découverte complète à chacun des deux cents caractères d'un triage généreux, et
     * l'application réclamait trente-cinq minutes par jour là où le quart suffisait.
     */
    @Query(
        """SELECT COUNT(DISTINCT itemId) FROM learning_states
           WHERE itemId IN (:ids) AND skill IN (:skills)"""
    )
    suspend fun countStartedIn(ids: List<String>, skills: List<String>): Int

    @Upsert suspend fun save(state: LearningStateEntity)
    @Upsert suspend fun saveAll(states: List<LearningStateEntity>)
    @Insert suspend fun record(event: ReviewEventEntity)
    @Query("DELETE FROM learning_states WHERE itemId = :itemId AND skill = :skill")
    suspend fun deleteState(itemId: String, skill: String)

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

    /**
     * Parmi les objets qu'on désigne, ceux dont la **dernière** réponse était fausse.
     *
     * C'est ce qui décide d'un ré-enseignement (voir [fr.hanzicoach.domain.LearningState
     * .needsReteaching]) : un état FSRS dit quand un objet revient, jamais si le dernier essai est
     * tombé juste. La révision libre en est exclue, comme partout : s'entraîner n'est pas être
     * interrogé, et une reprise ratée le soir ne doit pas défaire la révision réussie du matin.
     *
     * La liste d'identifiants est celle des quelques objets en rechute que la séance pourrait
     * reprendre — une douzaine —, jamais le catalogue entier.
     */
    @Query(
        """SELECT e.itemId, e.skill FROM review_events e
           WHERE e.itemId IN (:ids) AND e.phase <> 'PRACTICE' AND e.success = 0
             AND e.id = (SELECT MAX(x.id) FROM review_events x
                         WHERE x.itemId = e.itemId AND x.skill = e.skill AND x.phase <> 'PRACTICE')"""
    )
    suspend fun lastMissedIn(ids: List<String>): List<ItemSkillRow>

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
    version = 4,
    exportSchema = true
)
abstract class ProgressDatabase : RoomDatabase() {
    abstract fun progress(): ProgressDao
}
