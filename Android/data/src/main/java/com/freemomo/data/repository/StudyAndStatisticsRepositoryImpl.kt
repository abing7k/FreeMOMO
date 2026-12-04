package com.freemomo.data.repository

import androidx.room.withTransaction
import com.freemomo.algorithm.adapter.PersonalMemoryProfiler
import com.freemomo.algorithm.adapter.SspMmcMemoryEngine
import com.freemomo.algorithm.model.PersonalMemoryProfile
import com.freemomo.algorithm.model.ReviewPreferences
import com.freemomo.algorithm.model.ReviewPriority
import com.freemomo.algorithm.model.ReviewRating
import com.freemomo.core.time.StudyDayCalculator
import com.freemomo.data.mapper.EntityMappers
import com.freemomo.data.mapper.EntityMappers.toAlgorithmState
import com.freemomo.data.mapper.EntityMappers.toAlgorithmWord
import com.freemomo.data.mapper.EntityMappers.toDomain
import com.freemomo.data.mapper.EntityMappers.toEntity
import com.freemomo.data.mapper.EntityMappers.toReviewPreferences
import com.freemomo.database.FreeMomoDatabase
import com.freemomo.database.dao.CollectionDao
import com.freemomo.database.dao.MemoryDao
import com.freemomo.database.dao.StudyRecordDao
import com.freemomo.database.dao.SystemMetaDao
import com.freemomo.database.dao.WordDao
import com.freemomo.database.dao.WordbookDao
import com.freemomo.database.entity.DailyStatisticsEntity
import com.freemomo.database.entity.DailyReinforcementEntity
import com.freemomo.database.entity.LearningRecordEntity
import com.freemomo.database.entity.MemoryStateEntity
import com.freemomo.database.entity.MistakeWordEntity
import com.freemomo.database.entity.ReviewRecordEntity
import com.freemomo.database.entity.SyncChangeLogEntity
import com.freemomo.database.entity.WordEntity
import com.freemomo.domain.model.DailyStatPoint
import com.freemomo.domain.model.PersistenceDistribution
import com.freemomo.domain.model.StatisticsBundle
import com.freemomo.domain.model.StudySessionCard
import com.freemomo.domain.model.TodayDashboardOverview
import com.freemomo.domain.repository.SettingsRepository
import com.freemomo.domain.repository.StatisticsRepository
import com.freemomo.domain.repository.StudyRepository
import com.freemomo.domain.repository.WordReviewLogItem
import com.freemomo.domain.repository.WordbookRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

@Serializable
data class SyncReviewEventPayload(
    val id: String,
    val wordId: String,
    val studyDay: String,
    val rating: String,
    val isFirstInSession: Boolean,
    val previousHalfLifeDays: Double,
    val newHalfLifeDays: Double,
    val previousDifficulty: Int,
    val newDifficulty: Int,
    val predictedRecall: Double,
    val elapsedDays: Double,
    val scheduledIntervalDays: Int,
    val recallLatencyMs: Long,
    val studyDurationMs: Long,
    val studyMode: String,
    val reviewedAtEpochMs: Long,
    val deviceId: String,
    val isMasteredAfter: Boolean = false
)

@Singleton
class StudyAndStatisticsRepositoryImpl @Inject constructor(
    private val database: FreeMomoDatabase,
    private val wordDao: WordDao,
    private val wordbookDao: WordbookDao,
    private val memoryDao: MemoryDao,
    private val studyRecordDao: StudyRecordDao,
    private val collectionDao: CollectionDao,
    private val systemMetaDao: SystemMetaDao,
    private val settingsRepository: SettingsRepository,
    private val wordbookRepository: WordbookRepository,
    private val memoryEngine: SspMmcMemoryEngine
) : StudyRepository, StatisticsRepository {

    override fun observeTodayDashboard(): Flow<TodayDashboardOverview> =
        combine(
            settingsRepository.settingsFlow,
            wordbookRepository.observeWordbooks(),
            memoryDao.observeAllMemoryStates(),
            studyRecordDao.observeAllDailyStatistics(),
            combine(
                collectionDao.observeFavorites(), collectionDao.observeActiveMistakes(), wordbookDao.observePlannedWordCount()
            ) { favorites, mistakes, planned -> Triple(favorites.size, mistakes.size, planned) }
        ) { settings, books, states, allDaily, (favCount, mistakeCount, plannedCount) ->
            val now = Instant.now()
            val todayDate = StudyDayCalculator.logicalDate(now, settings.dayRolloverHour)
            val todayKey = todayDate.toString()
            val endOfTodayMs = StudyDayCalculator.endOfStudyDay(todayDate, settings.dayRolloverHour).toEpochMilli()

            val activeBook = books.firstOrNull { it.id == settings.activeWordbookId } ?: books.firstOrNull()
            val dueCount = states.count { st ->
                !st.isMastered && !st.isSuspended &&
                    (st.nextReviewAtEpochMs ?: Long.MAX_VALUE) <= endOfTodayMs
            }

            val todayStats = allDaily.firstOrNull { it.studyDay == todayKey }
            val studiedNewToday = todayStats?.newWordsCount ?: 0
            val reviewedToday = todayStats?.reviewWordsCount ?: 0
            val allowedReviews = if (settings.unlimitedDailyReviews) dueCount else
                dueCount.coerceAtMost((settings.maxDailyReviews - reviewedToday).coerceAtLeast(0))
            val pending = activeBook?.pendingSelectedWords ?: 0
            val newSlots = settings.unfilledNewWordSlots(studiedNewToday, reviewedToday, allowedReviews, pending)
                .coerceAtMost(activeBook?.takeIf { it.id == settings.activeWordbookId }?.unselectedWords ?: 0)

            val (currentStreak, maxStreak, totalCheckIn) = computeStreaks(allDaily, todayDate)
            val totalStudyMs = allDaily.sumOf { it.totalStudyDurationMs }
            val activeDaysCount = allDaily.count { it.newWordsCount + it.reviewWordsCount > 0 }.coerceAtLeast(1)
            val avgNew = allDaily.sumOf { it.newWordsCount }.toDouble() / activeDaysCount
            val avgRev = allDaily.sumOf { it.reviewWordsCount }.toDouble() / activeDaysCount

            TodayDashboardOverview(
                studyDay = todayKey,
                activeWordbook = activeBook,
                dueReviewsCount = allowedReviews,
                remainingNewWordsToday = pending,
                newWordsToSelect = newSlots,
                studiedNewToday = studiedNewToday,
                reviewedToday = todayStats?.reviewWordsCount ?: 0,
                knownToday = todayStats?.knownCount ?: 0,
                vagueToday = todayStats?.vagueCount ?: 0,
                forgotToday = todayStats?.forgotCount ?: 0,
                masteredToday = todayStats?.masteredCount ?: 0,
                studyDurationTodayMs = todayStats?.totalStudyDurationMs ?: 0L,
                currentStreakDays = currentStreak,
                maxStreakDays = maxStreak,
                totalCheckInDays = totalCheckIn,
                totalPlannedWords = plannedCount,
                totalCumulativeStudyMs = totalStudyMs,
                avgDailyNewWords = (avgNew * 10.0).roundToInt() / 10.0,
                avgDailyReviews = (avgRev * 10.0).roundToInt() / 10.0,
                favoritesCount = favCount,
                mistakeWordsCount = mistakeCount
            )
        }

    override fun observePendingNewWordIds(wordbookId: String?): Flow<List<String>> =
        wordbookDao.observePendingWordIds(wordbookId).distinctUntilChanged()

    override suspend fun buildPendingNewWordCards(wordIds: Set<String>, wordbookId: String?): List<StudySessionCard> {
        if (wordIds.isEmpty()) return emptyList()
        val now = Instant.now()
        return newWordCards(
            wordbookDao.getPendingWords(wordbookId).filter { it.id in wordIds },
            collectionDao.getAllFavorites().mapTo(HashSet()) { it.wordId },
            collectionDao.getActiveMistakes().mapTo(HashSet()) { it.wordId },
            now,
            settingsRepository.getSettings().toReviewPreferences()
        )
    }

    override suspend fun buildWordbookRelearningQueue(wordbookId: String, random: Boolean): List<StudySessionCard> {
        val words = wordbookDao.getWordsForBook(wordbookId)
        val states = words.map { it.id }.chunked(900)
            .flatMap { memoryDao.getMemoryStatesByIds(it) }.associateBy { it.wordId }
        val favorites = collectionDao.getAllFavorites().mapTo(HashSet()) { it.wordId }
        val mistakes = collectionDao.getActiveMistakes().mapTo(HashSet()) { it.wordId }
        val now = Instant.now()
        val prefs = settingsRepository.getSettings().toReviewPreferences()
        val orderedWords = if (random) words.shuffled() else words
        return withContext(Dispatchers.Default) {
            orderedWords.map { word ->
                currentCoroutineContext().ensureActive()
                buildStudyCard(word, states[word.id], favorites, mistakes, now, prefs)
            }
        }
    }

    override suspend fun getStudiedWordIds(
        wordbookId: String?,
        includeNewWords: Boolean,
        includeReviews: Boolean,
        now: Instant
    ): Set<String> {
        val rolloverHour = settingsRepository.getSettings().dayRolloverHour
        val day = StudyDayCalculator.logicalDate(now, rolloverHour)
        val todayStart = StudyDayCalculator.startOfStudyDay(day, rolloverHour)
        val todayEnd = StudyDayCalculator.endOfStudyDay(day, rolloverHour)
        val completed = studyRecordDao.getStudiedWordIds(
            day.toString(), todayStart.toEpochMilli(), todayEnd.toEpochMilli(), wordbookId,
            includeNewWords, includeReviews
        ).toMutableSet()
        completed.removeAll(database.dailyReinforcementDao().getPendingWordIds(day.toString(), wordbookId))
        return completed
    }

    override suspend fun buildStudySessionQueue(
        includeNewWords: Boolean,
        includeDueReviews: Boolean,
        mistakeBookOnly: Boolean,
        now: Instant,
        wordbookId: String?
    ): List<StudySessionCard> {
        wordbookRepository.ensureBuiltInWordbooksSeeded()
        val settings = settingsRepository.getSettings()
        val prefs = settings.toReviewPreferences()
        val todayDate = StudyDayCalculator.logicalDate(now, settings.dayRolloverHour)
        val todayKey = todayDate.toString()
        val todayStats = studyRecordDao.getDailyStatistics(todayKey)
        val endOfTodayMs = StudyDayCalculator.endOfStudyDay(todayDate, settings.dayRolloverHour).toEpochMilli()

        val favIds = collectionDao.getAllFavorites().mapTo(HashSet()) { it.wordId }
        val activeMistakes = collectionDao.getActiveMistakes()
        val mistakeIds = activeMistakes.mapTo(HashSet()) { it.wordId }

        if (mistakeBookOnly) {
            return activeMistakes.mapNotNull { mk ->
                val wordEntity = wordDao.getWordById(mk.wordId) ?: return@mapNotNull null
                val stateEntity = memoryDao.getMemoryState(mk.wordId)
                val algoState = stateEntity?.toAlgorithmState()
                    ?: memoryEngine.initialize(wordEntity.toDomain().toAlgorithmWord())
                val snapshot = EntityMappers.buildSnapshot(wordEntity, stateEntity, mk.wordId in favIds, true, now)
                StudySessionCard(
                    snapshot = snapshot,
                    isNewWord = stateEntity == null,
                    ratingPreviews = memoryEngine.previewAllRatings(algoState, now, prefs)
                )
            }
        }

        // 1. Due review cards ordered by user's selected ReviewPriority
        val dueReviewCards = if (includeDueReviews) {
            val rawDue = memoryDao.getDueMemoryStates(endOfTodayMs).let { due ->
                if (wordbookId == null) due else {
                    val bookWords = wordbookDao.getCrossRefsForBook(wordbookId).mapTo(HashSet()) { it.wordId }
                    due.filter { it.wordId in bookWords }
                }
            }
            val orderedDue = when (settings.reviewPriority) {
                ReviewPriority.LOWEST_RECALL_FIRST -> rawDue.sortedBy {
                    memoryEngine.estimateRecall(it.toAlgorithmState(), now).recallProbability
                }
                ReviewPriority.OVERDUE_FIRST -> rawDue.sortedBy { it.nextReviewAtEpochMs ?: Long.MAX_VALUE }
                ReviewPriority.DIFFICULTY_FIRST -> rawDue.sortedByDescending { it.effectiveDifficulty }
            }
            val capped = if (settings.unlimitedDailyReviews) {
                orderedDue
            } else {
                orderedDue.take((settings.maxDailyReviews - (todayStats?.reviewWordsCount ?: 0)).coerceAtLeast(0))
            }
            val wordsById = capped.map { it.wordId }.chunked(900)
                .flatMap { wordDao.getWordsByIds(it) }.associateBy { it.id }
            capped.mapNotNull { st ->
                val wordEntity = wordsById[st.wordId] ?: return@mapNotNull null
                val algoState = st.toAlgorithmState()
                val snap = EntityMappers.buildSnapshot(wordEntity, st, st.wordId in favIds, st.wordId in mistakeIds, now)
                StudySessionCard(
                    snapshot = snap,
                    isNewWord = false,
                    ratingPreviews = memoryEngine.previewAllRatings(algoState, now, prefs)
                )
            }
        } else {
            emptyList()
        }

        val newWordCards = if (includeNewWords) {
            newWordCards(wordbookDao.getPendingWords(wordbookId), favIds, mistakeIds, now, prefs)
        } else {
            emptyList()
        }

        val baseQueue = dueReviewCards + newWordCards
        val queuedIds = baseQueue.mapTo(HashSet()) { it.snapshot.word.id }
        val reinforcementCards = database.dailyReinforcementDao()
            .getPending(todayKey, wordbookId)
            .filterNot { it.wordId in queuedIds }
            .mapNotNull { pending ->
                val word = wordDao.getWordById(pending.wordId) ?: return@mapNotNull null
                val state = memoryDao.getMemoryState(pending.wordId)
                val algorithmState = state?.toAlgorithmState()
                    ?: memoryEngine.initialize(word.toDomain().toAlgorithmWord())
                StudySessionCard(
                    snapshot = EntityMappers.buildSnapshot(
                        wordEntity = word,
                        stateEntity = state,
                        isFavorite = pending.wordId in favIds,
                        isMistake = pending.wordId in mistakeIds,
                        now = now
                    ),
                    isNewWord = pending.isNewWord,
                    intraSessionAttempts = pending.repeatCount,
                    firstSessionRating = ReviewRating.valueOf(pending.firstRating),
                    ratingPreviews = memoryEngine.previewAllRatings(algorithmState, now, prefs)
                ) to pending.delayCards
            }
        val queueWithReinforcements = baseQueue.toMutableList()
        reinforcementCards.forEach { (card, delayCards) ->
            val insertionIndex = (delayCards - 1).coerceIn(0, queueWithReinforcements.size)
            queueWithReinforcements.add(insertionIndex, card)
        }
        return queueWithReinforcements
    }

    private suspend fun newWordCards(
        words: List<WordEntity>,
        favoriteIds: Set<String>,
        mistakeIds: Set<String>,
        now: Instant,
        preferences: ReviewPreferences
    ): List<StudySessionCard> = withContext(Dispatchers.Default) {
        words.map { word ->
            currentCoroutineContext().ensureActive()
            buildStudyCard(word, null, favoriteIds, mistakeIds, now, preferences)
        }
    }

    private fun buildStudyCard(
        word: WordEntity,
        memoryState: MemoryStateEntity?,
        favoriteIds: Set<String>,
        mistakeIds: Set<String>,
        now: Instant,
        preferences: ReviewPreferences
    ): StudySessionCard {
        val state = memoryState?.toAlgorithmState() ?: memoryEngine.initialize(word.toDomain().toAlgorithmWord())
        return StudySessionCard(
            snapshot = EntityMappers.buildSnapshot(word, memoryState, word.id in favoriteIds, word.id in mistakeIds, now),
            isNewWord = memoryState == null,
            ratingPreviews = memoryEngine.previewAllRatings(state, now, preferences)
        )
    }

    override suspend fun submitCardFeedback(
        card: StudySessionCard,
        rating: ReviewRating,
        recallLatencyMs: Long,
        studyDurationMs: Long,
        reviewedAt: Instant
    ): StudySessionCard? {
        val settings = settingsRepository.getSettings()
        val prefs = settings.toReviewPreferences()
        val nowMs = reviewedAt.toEpochMilli()
        val studyDay = StudyDayCalculator.studyDayKey(reviewedAt, settings.dayRolloverHour)
        val isFirstAttemptInSession = (card.intraSessionAttempts == 0)
        val wordId = card.snapshot.word.id
        val deviceId = settingsRepository.getDeviceId()

        var requeueCard: StudySessionCard? = null

        database.withTransaction {
            val wordEntity = wordDao.getWordById(wordId) ?: return@withTransaction
            val existingStateEntity = memoryDao.getMemoryState(wordId)
            val baseAlgoState = (existingStateEntity?.toAlgorithmState()
                ?: memoryEngine.initialize(wordEntity.toDomain().toAlgorithmWord()))
                .copy(personalFactor = settings.personalMemoryFactor)

            if (isFirstAttemptInSession) {
                // Cross-day SSP-MMC + DHP memory update applies on the FIRST genuine recall attempt of the session
                val predictionBefore = memoryEngine.estimateRecall(baseAlgoState, reviewedAt)
                val updatedAlgoState = memoryEngine.review(baseAlgoState, rating, reviewedAt)
                val schedule = memoryEngine.schedule(updatedAlgoState, prefs)
                val nextVersion = (existingStateEntity?.version ?: 0L) + 1L

                val savedStateEntity = updatedAlgoState.toEntity(
                    nextReviewAtEpochMs = schedule.nextReviewAt.toEpochMilli(),
                    version = nextVersion,
                    updatedAtEpochMs = nowMs
                )
                memoryDao.upsertMemoryState(savedStateEntity)

                if (card.isNewWord && existingStateEntity == null) {
                    studyRecordDao.insertLearningRecord(
                        LearningRecordEntity(
                            id = UUID.randomUUID().toString(),
                            wordId = wordId,
                            wordbookId = wordbookDao.getBookIdForWord(wordId, settings.activeWordbookId),
                            studyDay = studyDay,
                            studyMode = settings.studyMode.name,
                            initialRating = rating.name,
                            studyDurationMs = studyDurationMs,
                            learnedAtEpochMs = nowMs
                        )
                    )
                }

                val reviewId = UUID.randomUUID().toString()
                val reviewEntity = ReviewRecordEntity(
                    id = reviewId,
                    wordId = wordId,
                    studyDay = studyDay,
                    rating = rating.name,
                    isFirstInSession = true,
                    previousHalfLifeDays = baseAlgoState.halfLifeDays,
                    newHalfLifeDays = updatedAlgoState.halfLifeDays,
                    previousDifficulty = baseAlgoState.difficulty,
                    newDifficulty = updatedAlgoState.difficulty,
                    predictedRecall = predictionBefore.recallProbability,
                    elapsedDays = predictionBefore.elapsedDays,
                    scheduledIntervalDays = schedule.intervalDays,
                    recallLatencyMs = recallLatencyMs.coerceAtLeast(0L),
                    studyDurationMs = studyDurationMs.coerceAtLeast(0L),
                    studyMode = settings.studyMode.name,
                    reviewedAtEpochMs = nowMs,
                    deviceId = deviceId
                )
                studyRecordDao.insertReviewRecord(reviewEntity)

                // MistakeBook automatic linkage
                val existingMistake = collectionDao.getMistake(wordId)
                when (rating) {
                    ReviewRating.FORGOT -> {
                        collectionDao.upsertMistake(
                            MistakeWordEntity(
                                wordId = wordId,
                                totalForgotCount = (existingMistake?.totalForgotCount ?: 0) + 1,
                                consecutiveKnownCount = 0,
                                isResolved = false,
                                lastForgotAtEpochMs = nowMs,
                                updatedAtEpochMs = nowMs
                            )
                        )
                    }
                    ReviewRating.KNOWN -> {
                        if (existingMistake != null && !existingMistake.isResolved) {
                            val streak = existingMistake.consecutiveKnownCount + 1
                            collectionDao.upsertMistake(
                                existingMistake.copy(
                                    consecutiveKnownCount = streak,
                                    isResolved = streak >= 3,
                                    updatedAtEpochMs = nowMs
                                )
                            )
                        }
                    }
                    ReviewRating.VAGUE -> {
                        if (existingMistake != null && !existingMistake.isResolved) {
                            collectionDao.upsertMistake(
                                existingMistake.copy(consecutiveKnownCount = 0, updatedAtEpochMs = nowMs)
                            )
                        }
                    }
                }

                // Update DailyStatistics
                updateDailyStatsAtomic(
                    studyDay = studyDay,
                    isNew = (card.isNewWord && existingStateEntity == null),
                    rating = rating,
                    markedMastered = false,
                    studyDurationMs = studyDurationMs,
                    nowMs = nowMs
                )

                // Adapt user's personal memory factor online for cross-day reviews
                if (!card.isNewWord && existingStateEntity != null) {
                    val updatedProfile = PersonalMemoryProfiler.updateProfile(
                        current = PersonalMemoryProfile(personalFactor = settings.personalMemoryFactor),
                        predictedRecall = predictionBefore.recallProbability,
                        rating = rating
                    )
                    settingsRepository.updateSettings {
                        it.copy(personalMemoryFactor = updatedProfile.personalFactor)
                    }
                }

                // Append delta sync event
                val syncPayload = SyncReviewEventPayload(
                    id = reviewId,
                    wordId = wordId,
                    studyDay = studyDay,
                    rating = rating.name,
                    isFirstInSession = true,
                    previousHalfLifeDays = reviewEntity.previousHalfLifeDays,
                    newHalfLifeDays = reviewEntity.newHalfLifeDays,
                    previousDifficulty = reviewEntity.previousDifficulty,
                    newDifficulty = reviewEntity.newDifficulty,
                    predictedRecall = reviewEntity.predictedRecall,
                    elapsedDays = reviewEntity.elapsedDays,
                    scheduledIntervalDays = reviewEntity.scheduledIntervalDays,
                    recallLatencyMs = reviewEntity.recallLatencyMs,
                    studyDurationMs = reviewEntity.studyDurationMs,
                    studyMode = reviewEntity.studyMode,
                    reviewedAtEpochMs = nowMs,
                    deviceId = deviceId,
                    isMasteredAfter = savedStateEntity.isMastered
                )
                val clock = systemMetaDao.getMaxLogicalClock() + 1L
                systemMetaDao.insertSyncChangeLog(
                    SyncChangeLogEntity(
                        eventId = reviewId,
                        logicalClock = clock,
                        entityType = "REVIEW_EVENT",
                        entityId = wordId,
                        operation = "APPEND",
                        payloadJson = EntityMappers.json.encodeToString(syncPayload),
                        deviceId = deviceId,
                        synced = false,
                        createdAtEpochMs = nowMs
                    )
                )

                if (needsReinforcement(rating, card.intraSessionAttempts, settings.allowVagueCompletion)) {
                    val isFav = collectionDao.getFavorite(wordId) != null
                    val isMistakeNow = collectionDao.getMistake(wordId)?.isResolved == false
                    val refreshedSnap = EntityMappers.buildSnapshot(
                        wordEntity = wordEntity,
                        stateEntity = savedStateEntity,
                        isFavorite = isFav,
                        isMistake = isMistakeNow,
                        now = reviewedAt
                    )
                    requeueCard = StudySessionCard(
                        snapshot = refreshedSnap,
                        isNewWord = false,
                        intraSessionAttempts = card.intraSessionAttempts + 1,
                        firstSessionRating = rating,
                        ratingPreviews = memoryEngine.previewAllRatings(updatedAlgoState, reviewedAt, prefs)
                    )
                    database.dailyReinforcementDao().upsert(
                        DailyReinforcementEntity(
                            wordId = wordId,
                            studyDay = studyDay,
                            wordbookId = wordbookDao.getBookIdForWord(wordId, settings.activeWordbookId),
                            firstRating = rating.name,
                            isNewWord = card.isNewWord,
                            repeatCount = 1,
                            delayCards = if (rating == ReviewRating.FORGOT) 3 else 5,
                            knownPreview = card.ratingPreviews[ReviewRating.KNOWN]?.displayLabel.orEmpty(),
                            vaguePreview = card.ratingPreviews[ReviewRating.VAGUE]?.displayLabel.orEmpty(),
                            forgotPreview = card.ratingPreviews[ReviewRating.FORGOT]?.displayLabel.orEmpty(),
                            firstResponseAtEpochMs = nowMs,
                            updatedAtEpochMs = nowMs
                        )
                    )
                }
            } else {
                // Intra-session reinforcement attempt: log study duration, keep re-queuing until user hits KNOWN
                val existingStats = studyRecordDao.getDailyStatistics(studyDay)
                if (existingStats != null) {
                    studyRecordDao.upsertDailyStatistics(
                        existingStats.copy(
                            totalStudyDurationMs = existingStats.totalStudyDurationMs + studyDurationMs.coerceAtLeast(0L),
                            updatedAtEpochMs = nowMs
                        )
                    )
                }
                if (needsReinforcement(rating, card.intraSessionAttempts, settings.allowVagueCompletion)) {
                    requeueCard = card.copy(intraSessionAttempts = card.intraSessionAttempts + 1)
                    database.dailyReinforcementDao().get(wordId, studyDay)?.let { pending ->
                        database.dailyReinforcementDao().upsert(
                            pending.copy(
                                repeatCount = card.intraSessionAttempts + 1,
                                delayCards = if (rating == ReviewRating.FORGOT) 3 else 5,
                                updatedAtEpochMs = nowMs
                            )
                        )
                    }
                } else {
                    database.dailyReinforcementDao().get(wordId, studyDay)?.let { pending ->
                        database.dailyReinforcementDao().upsert(
                            pending.copy(isComplete = true, updatedAtEpochMs = nowMs)
                        )
                    }
                }
            }
        }

        return requeueCard
    }

    private fun needsReinforcement(rating: ReviewRating, earlierAttempts: Int, allowVagueCompletion: Boolean): Boolean =
        rating == ReviewRating.FORGOT ||
            (rating == ReviewRating.VAGUE && (!allowVagueCompletion || earlierAttempts == 0))

    override suspend fun markWordMastered(
        wordId: String,
        isMastered: Boolean,
        studyDurationMs: Long,
        now: Instant
    ) {
        val settings = settingsRepository.getSettings()
        val prefs = settings.toReviewPreferences()
        val nowMs = now.toEpochMilli()
        val studyDay = StudyDayCalculator.studyDayKey(now, settings.dayRolloverHour)

        database.withTransaction {
            val word = wordDao.getWordById(wordId) ?: return@withTransaction
            val existing = memoryDao.getMemoryState(wordId)
            val baseAlgo = existing?.toAlgorithmState()
                ?: memoryEngine.initialize(word.toDomain().toAlgorithmWord())

            val updatedAlgo = if (isMastered) {
                memoryEngine.markMastered(baseAlgo, now)
            } else {
                baseAlgo.copy(
                    isMastered = false,
                    halfLifeDays = 7.0,
                    masteryLevel = 55,
                    lastReviewedAt = now
                )
            }
            val schedule = memoryEngine.schedule(updatedAlgo, prefs)
            val entity = updatedAlgo.toEntity(
                nextReviewAtEpochMs = schedule.nextReviewAt.toEpochMilli(),
                version = (existing?.version ?: 0L) + 1L,
                updatedAtEpochMs = nowMs
            )
            memoryDao.upsertMemoryState(entity)

            if (isMastered) {
                updateDailyStatsAtomic(
                    studyDay = studyDay,
                    isNew = (existing == null),
                    rating = ReviewRating.KNOWN,
                    markedMastered = true,
                    studyDurationMs = studyDurationMs,
                    nowMs = nowMs
                )
            }

            val clock = systemMetaDao.getMaxLogicalClock() + 1L
            systemMetaDao.insertSyncChangeLog(
                SyncChangeLogEntity(
                    eventId = UUID.randomUUID().toString(),
                    logicalClock = clock,
                    entityType = "MASTERED_STATE",
                    entityId = wordId,
                    operation = "UPSERT",
                    payloadJson = """{"wordId":"$wordId","isMastered":$isMastered,"updatedAtEpochMs":$nowMs}""",
                    deviceId = settingsRepository.getDeviceId(),
                    synced = false,
                    createdAtEpochMs = nowMs
                )
            )
        }
    }

    override fun observeReviewCount(): Flow<Int> = studyRecordDao.observeReviewCount()

    override suspend fun getReviewHistoryForWord(wordId: String): List<WordReviewLogItem> =
        studyRecordDao.getReviewsForWord(wordId).map { rec ->
            WordReviewLogItem(
                id = rec.id,
                rating = runCatching { ReviewRating.valueOf(rec.rating) }.getOrDefault(ReviewRating.KNOWN),
                reviewedAtEpochMs = rec.reviewedAtEpochMs,
                scheduledIntervalDays = rec.scheduledIntervalDays,
                halfLifeAfterDays = rec.newHalfLifeDays,
                predictedRecall = rec.predictedRecall,
                isFirstInSession = rec.isFirstInSession
            )
        }

    override fun observeStatistics(): Flow<StatisticsBundle> =
        combine(
            settingsRepository.settingsFlow,
            memoryDao.observeAllMemoryStates(),
            studyRecordDao.observeAllDailyStatistics()
        ) { _, _, _ ->
            computeStatistics(Instant.now())
        }

    override suspend fun computeStatistics(now: Instant): StatisticsBundle {
        val settings = settingsRepository.getSettings()
        val allStates = memoryDao.getAllMemoryStates()
        val algoStates = allStates.map { it.toAlgorithmState() }
        val dailyMap = studyRecordDao.getAllDailyStatistics().associateBy { it.studyDay }
        val totalWords = wordDao.countWords()
        val totalReviews = studyRecordDao.countReviewRecords()

        val userCurve = PersonalMemoryProfiler.computeUserForgettingCurve(
            states = algoStates,
            maxDays = 10,
            personalFactor = settings.personalMemoryFactor
        )
        val ebbinghaus = PersonalMemoryProfiler.computeEbbinghausBaselineCurve(maxDays = 10)

        val todayDate = StudyDayCalculator.logicalDate(now, settings.dayRolloverHour)
        // Build 12-bar timeline matching Screenshot S04: 4 days ago .. Today .. 7 days ahead!
        val activeDueStates = allStates.filter { !it.isMastered && !it.isSuspended && it.nextReviewAtEpochMs != null }
        val timeline = (-4..7).map { offset ->
            val date = todayDate.plusDays(offset.toLong())
            val key = date.toString()
            val label = when (offset) {
                -4 -> "4天前"
                -3 -> "3天前"
                -2 -> "前天"
                -1 -> "昨天"
                0 -> "今天"
                1 -> "明天"
                2 -> "后天"
                else -> "${offset}天后"
            }
            val startMs = StudyDayCalculator.startOfStudyDay(date, settings.dayRolloverHour).toEpochMilli()
            val endMs = StudyDayCalculator.endOfStudyDay(date, settings.dayRolloverHour).toEpochMilli()

            val scheduledDue = if (offset == 0) {
                activeDueStates.count { (it.nextReviewAtEpochMs ?: Long.MAX_VALUE) <= endMs }
            } else if (offset > 0) {
                activeDueStates.count { (it.nextReviewAtEpochMs ?: -1L) in startMs..endMs }
            } else {
                0
            }

            val stat = dailyMap[key]
            DailyStatPoint(
                studyDay = key,
                label = label,
                isToday = offset == 0,
                isFuture = offset > 0,
                newWordsCount = stat?.newWordsCount ?: 0,
                reviewWordsCount = stat?.reviewWordsCount ?: 0,
                knownCount = stat?.knownCount ?: 0,
                vagueCount = stat?.vagueCount ?: 0,
                forgotCount = stat?.forgotCount ?: 0,
                masteredCount = stat?.masteredCount ?: 0,
                scheduledFutureDueCount = scheduledDue,
                studyDurationMs = stat?.totalStudyDurationMs ?: 0L
            )
        }

        var shortTerm = 0
        var mediumTerm = 0
        var longTerm = 0
        var mastered = 0
        allStates.forEach { st ->
            when {
                st.isMastered || st.halfLifeDays >= 180.0 -> mastered++
                st.halfLifeDays >= 21.0 -> longTerm++
                st.halfLifeDays >= 3.0 -> mediumTerm++
                else -> shortTerm++
            }
        }
        val unlearned = (totalWords - allStates.size).coerceAtLeast(0)

        return StatisticsBundle(
            userForgettingCurve = userCurve,
            ebbinghausCurve = ebbinghaus,
            dailyTimeline = timeline,
            persistenceDistribution = PersistenceDistribution(
                unlearnedCount = unlearned,
                shortTermCount = shortTerm,
                mediumTermCount = mediumTerm,
                longTermCount = longTerm,
                masteredCount = mastered
            ),
            personalMemoryFactor = settings.personalMemoryFactor,
            totalReviewsLogged = totalReviews
        )
    }

    private suspend fun updateDailyStatsAtomic(
        studyDay: String,
        isNew: Boolean,
        rating: ReviewRating,
        markedMastered: Boolean,
        studyDurationMs: Long,
        nowMs: Long
    ) {
        val current = studyRecordDao.getDailyStatistics(studyDay) ?: DailyStatisticsEntity(
            studyDay = studyDay,
            updatedAtEpochMs = nowMs
        )
        val states = memoryDao.getAllMemoryStates()
        val updated = current.copy(
            newWordsCount = current.newWordsCount + if (isNew) 1 else 0,
            reviewWordsCount = current.reviewWordsCount + if (!isNew) 1 else 0,
            knownCount = current.knownCount + if (!markedMastered && rating == ReviewRating.KNOWN) 1 else 0,
            vagueCount = current.vagueCount + if (!markedMastered && rating == ReviewRating.VAGUE) 1 else 0,
            forgotCount = current.forgotCount + if (!markedMastered && rating == ReviewRating.FORGOT) 1 else 0,
            masteredCount = current.masteredCount + if (markedMastered) 1 else 0,
            totalStudyDurationMs = current.totalStudyDurationMs + studyDurationMs.coerceAtLeast(0L),
            retentionBucketShort = states.count { !it.isMastered && it.halfLifeDays < 3.0 },
            retentionBucketMedium = states.count { !it.isMastered && it.halfLifeDays in 3.0..20.9999 },
            retentionBucketLong = states.count { !it.isMastered && it.halfLifeDays in 21.0..179.9999 },
            retentionBucketMastered = states.count { it.isMastered || it.halfLifeDays >= 180.0 },
            checkedIn = true,
            updatedAtEpochMs = nowMs
        )
        studyRecordDao.upsertDailyStatistics(updated)
    }

    private fun computeStreaks(
        allDaily: List<DailyStatisticsEntity>,
        todayDate: LocalDate
    ): Triple<Int, Int, Int> {
        val activeDates = allDaily
            .filter { it.checkedIn || (it.newWordsCount + it.reviewWordsCount) > 0 }
            .mapNotNull { runCatching { StudyDayCalculator.parseStudyDay(it.studyDay) }.getOrNull() }
            .sorted()
            .distinct()

        if (activeDates.isEmpty()) return Triple(0, 0, 0)

        var maxStreak = 1
        var run = 1
        for (i in 1 until activeDates.size) {
            if (activeDates[i - 1].plusDays(1) == activeDates[i]) {
                run++
                if (run > maxStreak) maxStreak = run
            } else {
                run = 1
            }
        }

        val dateSet = activeDates.toHashSet()
        var currentStreak = 0
        var cursor = if (todayDate in dateSet) todayDate else todayDate.minusDays(1)
        while (cursor in dateSet) {
            currentStreak++
            cursor = cursor.minusDays(1)
        }
        return Triple(currentStreak, maxStreak, activeDates.size)
    }
}
