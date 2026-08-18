package fr.hanzicoach.data

import fr.hanzicoach.domain.LearningItem
import fr.hanzicoach.domain.LearningState
import fr.hanzicoach.domain.SessionComposer
import fr.hanzicoach.domain.SessionPlan
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

interface CatalogRepository {
    fun characters(maxLevel: Int): Flow<List<CharacterSummary>>
    fun character(id: String): Flow<CharacterEntity?>
    fun vocabulary(maxLevel: Int): Flow<List<VocabularyEntity>>
}

@Singleton
class RoomCatalogRepository @Inject constructor(private val dao: CatalogDao) : CatalogRepository {
    override fun characters(maxLevel: Int) = dao.characters(maxLevel)
    override fun character(id: String) = dao.character(id)
    override fun vocabulary(maxLevel: Int) = dao.vocabulary(maxLevel)
}

interface ProgressRepository {
    fun states(): Flow<List<LearningStateEntity>>
    fun events(): Flow<List<ReviewEventEntity>>
    suspend fun save(state: LearningStateEntity)
    suspend fun record(event: ReviewEventEntity)
    suspend fun deleteState(itemId: String, skill: String)
}

@Singleton
class RoomProgressRepository @Inject constructor(private val dao: ProgressDao) : ProgressRepository {
    override fun states() = dao.states()
    override fun events() = dao.events()
    override suspend fun save(state: LearningStateEntity) = dao.save(state)
    override suspend fun record(event: ReviewEventEntity) = dao.record(event)
    override suspend fun deleteState(itemId: String, skill: String) = dao.deleteState(itemId, skill)
}

interface StatisticsRepository {
    fun dueCount(atEpochMillis: Long): Flow<Int>
    fun difficultCount(): Flow<Int>
}

@Singleton
class RoomStatisticsRepository @Inject constructor(private val dao: ProgressDao) : StatisticsRepository {
    override fun dueCount(atEpochMillis: Long) = dao.dueCount(atEpochMillis)
    override fun difficultCount() = dao.difficultCount()
}

interface SessionRepository {
    fun compose(items: List<LearningItem>, states: List<LearningState>, targetMinutes: Int, now: Instant, recentFailures: Map<Pair<String, fr.hanzicoach.domain.Skill>, Int>): SessionPlan
}

@Singleton
class AdaptiveSessionRepository @Inject constructor() : SessionRepository {
    override fun compose(items: List<LearningItem>, states: List<LearningState>, targetMinutes: Int, now: Instant, recentFailures: Map<Pair<String, fr.hanzicoach.domain.Skill>, Int>) =
        SessionComposer().compose(items, states, targetMinutes, now, recentFailures)
}
