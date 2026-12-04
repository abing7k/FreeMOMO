package com.freemomo.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.freemomo.algorithm.adapter.SspMmcMemoryEngine
import com.freemomo.algorithm.model.ReviewRating
import com.freemomo.data.repository.StudyAndStatisticsRepositoryImpl
import com.freemomo.data.repository.WordbookRepositoryImpl
import com.freemomo.database.FreeMomoDatabase
import com.freemomo.domain.model.UserLearningSettings
import com.freemomo.domain.model.VocabularyWord
import com.freemomo.domain.model.WordbookCategory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.temporal.ChronoUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StudyAndStatisticsIntegrationTest {

    private lateinit var context: Context
    private lateinit var db: FreeMomoDatabase
    private lateinit var settingsRepo: FakeSettingsRepository
    private lateinit var wordbookRepo: WordbookRepositoryImpl
    private lateinit var studyAndStatsRepo: StudyAndStatisticsRepositoryImpl
    private lateinit var memoryEngine: SspMmcMemoryEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, FreeMomoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsRepo = FakeSettingsRepository()
        memoryEngine = SspMmcMemoryEngine()
        wordbookRepo = WordbookRepositoryImpl(
            context = context,
            database = db,
            wordDao = db.wordDao(),
            wordbookDao = db.wordbookDao(),
            memoryDao = db.memoryDao(),
            collectionDao = db.collectionDao(),
            systemMetaDao = db.systemMetaDao(),
            settingsRepository = settingsRepo
        )
        studyAndStatsRepo = StudyAndStatisticsRepositoryImpl(
            database = db,
            wordDao = db.wordDao(),
            wordbookDao = db.wordbookDao(),
            memoryDao = db.memoryDao(),
            studyRecordDao = db.studyRecordDao(),
            collectionDao = db.collectionDao(),
            systemMetaDao = db.systemMetaDao(),
            settingsRepository = settingsRepo,
            wordbookRepository = wordbookRepo,
            memoryEngine = memoryEngine
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun bookSelection_scopesStudyToActiveBookAndPreservesOtherSelections() = runTest {
        val first = wordbookRepo.createCustomWordbook("第一本", "")
        val second = wordbookRepo.createCustomWordbook("第二本", "")
        val time = Instant.parse("2026-12-03T14:10:00Z")
        fun word(name: String) = VocabularyWord(id = name, word = name, chineseDefinition = "释义")
        for (name in listOf("apple", "bear", "chair")) wordbookRepo.saveCustomWord(word(name), first)
        for (name in listOf("apple", "desk", "eagle")) wordbookRepo.saveCustomWord(word(name), second)
        settingsRepo.updateSettings { it.copy(activeWordbookId = first, dailyNewWordsGoal = 3) }

        // Browsing a book never switches the active book.
        assertEquals(3, wordbookRepo.observeWordChoices(second).first().size)
        assertEquals(first, settingsRepo.getSettings().activeWordbookId)
        assertTrue(runCatching { wordbookRepo.selectNewWords(second, setOf("desk")) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { wordbookRepo.autoSelectNewWords(second, time) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(studyAndStatsRepo.buildStudySessionQueue(now = time).isEmpty())
        assertEquals(first, settingsRepo.getSettings().activeWordbookId)
        assertEquals(2, wordbookRepo.selectNewWords(first, linkedSetOf("chair", "apple")))
        assertTrue(wordbookRepo.observeWordChoices(second).first().single { it.wordId == "apple" }.isSelected)

        settingsRepo.updateSettings { it.copy(activeWordbookId = second) }
        assertTrue(runCatching { wordbookRepo.selectNewWords(first, setOf("bear")) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(2, wordbookRepo.autoSelectNewWords(second, time))
        assertEquals(
            listOf("apple", "desk", "eagle"),
            studyAndStatsRepo.buildStudySessionQueue(now = time, wordbookId = second).map { it.snapshot.word.id }
        )
        assertEquals(
            listOf("chair", "apple"),
            studyAndStatsRepo.buildStudySessionQueue(now = time, wordbookId = first).map { it.snapshot.word.id }
        )

        settingsRepo.updateSettings { it.copy(dailyNewWordsGoal = 1, combinedDailyGoal = true) }
        assertEquals(0, wordbookRepo.autoSelectNewWords(second, time))
        assertEquals(3, studyAndStatsRepo.buildStudySessionQueue(now = time, wordbookId = second).size)
        assertEquals(0, wordbookRepo.selectNewWords(second, setOf("eagle", "bear")))

        val learned = studyAndStatsRepo.buildStudySessionQueue(now = time, wordbookId = second)
            .first { it.snapshot.word.id == "desk" }
        studyAndStatsRepo.submitCardFeedback(learned, ReviewRating.KNOWN, 100, 500, time)
        val records = studyAndStatsRepo.getReviewHistoryForWord("desk")
        val relearning = studyAndStatsRepo.buildWordbookRelearningQueue(second, random = false)
        assertEquals(listOf("apple", "desk", "eagle"), relearning.map { it.snapshot.word.id })
        assertEquals(records, studyAndStatsRepo.getReviewHistoryForWord("desk"))
        val desk = relearning.single { it.snapshot.word.id == "desk" }
        assertFalse(desk.isNewWord)
        assertTrue(desk.ratingPreviews.getValue(ReviewRating.KNOWN).displayLabel.endsWith(" 天后"))
        for (rating in listOf(ReviewRating.VAGUE, ReviewRating.FORGOT)) {
            assertTrue(desk.ratingPreviews.getValue(rating).displayLabel.startsWith("今日 / "))
        }

        val repeated = requireNotNull(studyAndStatsRepo.submitCardFeedback(
            desk, ReviewRating.FORGOT, 400, 800, time.plusSeconds(10)
        ))
        assertEquals(ReviewRating.FORGOT, repeated.firstSessionRating)
        assertEquals(1, repeated.intraSessionAttempts)
        assertTrue(repeated.snapshot.isInMistakeBook)
        val repeatedAgain = requireNotNull(studyAndStatsRepo.submitCardFeedback(
            repeated, ReviewRating.FORGOT, 400, 800, time.plusSeconds(20)
        ))
        assertEquals(2, repeatedAgain.intraSessionAttempts)
        assertNull(studyAndStatsRepo.submitCardFeedback(
            repeatedAgain, ReviewRating.KNOWN, 400, 800, time.plusSeconds(30)
        ))
        assertEquals(
            listOf(ReviewRating.FORGOT, ReviewRating.KNOWN),
            studyAndStatsRepo.getReviewHistoryForWord("desk").map { it.rating }
        )
    }

    @Test
    fun studiedWordsCarryProgressAcrossSessionsWithoutCountingOtherBooksOrDays() = runTest {
        val bookId = wordbookRepo.createCustomWordbook("进度测试", "")
        val otherBookId = wordbookRepo.createCustomWordbook("另一本", "")
        val now = Instant.parse("2026-12-03T14:10:00Z")
        for (index in 1..100) {
            val id = "chapter_$index"
            wordbookRepo.saveCustomWord(VocabularyWord(id, id, chineseDefinition = "释义"), bookId)
        }
        settingsRepo.updateSettings { it.copy(activeWordbookId = bookId, dailyNewWordsGoal = 3000) }
        assertEquals(100, wordbookRepo.autoSelectNewWords(bookId, now))
        val initial = studyAndStatsRepo.buildStudySessionQueue(now = now, wordbookId = bookId)
        studyAndStatsRepo.submitCardFeedback(initial.first(), ReviewRating.KNOWN, 100, 500, now)

        val remaining = studyAndStatsRepo.buildStudySessionQueue(
            includeDueReviews = false, now = now, wordbookId = bookId
        )
        val studied = studyAndStatsRepo.getStudiedWordIds(bookId, true, false, now)
        assertEquals(setOf(initial.first().snapshot.word.id), studied)
        assertEquals(listOf(2, 100), listOf(studied.size + 1, studied.size + remaining.size))
        assertTrue(studyAndStatsRepo.getStudiedWordIds(otherBookId, true, true, now).isEmpty())
        assertTrue(studyAndStatsRepo.getStudiedWordIds(bookId, true, true, now.plusSeconds(86_400)).isEmpty())
        assertTrue(studyAndStatsRepo.getStudiedWordIds(bookId, false, true, now).isEmpty())
    }

    @Test
    fun vagueCompletion_requiresReappearanceAndPreservesFirstFeedback() = runTest {
        val bookId = wordbookRepo.createCustomWordbook("复习测试", "")
        wordbookRepo.saveCustomWord(VocabularyWord("w_word", "word", chineseDefinition = "单词"), bookId)
        settingsRepo.updateSettings { it.copy(activeWordbookId = bookId, allowVagueCompletion = true) }
        wordbookRepo.selectNewWords(bookId, setOf("w_word"))
        val time = Instant.parse("2026-12-03T14:10:00Z")
        val first = studyAndStatsRepo.buildStudySessionQueue(now = time).single()
        val repeated = requireNotNull(studyAndStatsRepo.submitCardFeedback(first, ReviewRating.VAGUE, 400, 800, time))
        assertEquals(1, repeated.intraSessionAttempts)
        assertNull(studyAndStatsRepo.submitCardFeedback(repeated, ReviewRating.VAGUE, 400, 800, time.plusSeconds(10)))
        assertEquals(ReviewRating.VAGUE, studyAndStatsRepo.getReviewHistoryForWord("w_word").single().rating)
    }

    @Test
    fun forgottenWord_reinforcementSurvivesSessionRebuildAndKeepsFirstSchedule() = runTest {
        val bookId = wordbookRepo.createCustomWordbook("日内补强恢复", "")
        wordbookRepo.saveCustomWord(VocabularyWord("w_restore", "restore", chineseDefinition = "恢复"), bookId)
        settingsRepo.updateSettings { it.copy(activeWordbookId = bookId, dailyNewWordsGoal = 1) }
        wordbookRepo.selectNewWords(bookId, setOf("w_restore"))
        val time = Instant.parse("2026-12-03T14:10:00Z")

        val first = studyAndStatsRepo.buildStudySessionQueue(now = time, wordbookId = bookId).single()
        val requeued = requireNotNull(
            studyAndStatsRepo.submitCardFeedback(first, ReviewRating.FORGOT, 500, 900, time)
        )
        val initialSchedule = db.memoryDao().getMemoryState("w_restore")?.nextReviewAtEpochMs
        assertEquals(1, requeued.intraSessionAttempts)
        assertTrue(studyAndStatsRepo.getStudiedWordIds(bookId, true, false, time).isEmpty())

        val restoredQueue = studyAndStatsRepo.buildStudySessionQueue(
            includeDueReviews = false,
            now = time.plusSeconds(120),
            wordbookId = bookId
        )
        val restored = restoredQueue.single()
        assertEquals("w_restore", restored.snapshot.word.id)
        assertEquals(1, restored.intraSessionAttempts)
        assertEquals(ReviewRating.FORGOT, restored.firstSessionRating)

        val repeatedAgain = requireNotNull(
            studyAndStatsRepo.submitCardFeedback(
                restored, ReviewRating.FORGOT, 300, 700, time.plusSeconds(180)
            )
        )
        assertEquals(2, repeatedAgain.intraSessionAttempts)
        val finalReinforcement = requireNotNull(
            studyAndStatsRepo.buildStudySessionQueue(
                includeDueReviews = false,
                now = time.plusSeconds(240),
                wordbookId = bookId
            ).singleOrNull()
        )
        assertEquals(2, finalReinforcement.intraSessionAttempts)
        assertNull(studyAndStatsRepo.submitCardFeedback(
            finalReinforcement, ReviewRating.KNOWN, 250, 600, time.plusSeconds(300)
        ))

        assertEquals(1, studyAndStatsRepo.getReviewHistoryForWord("w_restore").size)
        assertEquals(initialSchedule, db.memoryDao().getMemoryState("w_restore")?.nextReviewAtEpochMs)
        assertTrue(studyAndStatsRepo.getStudiedWordIds(bookId, true, false, time).contains("w_restore"))
    }

    @Test
    fun unlimitedDailyNewWordsQuota_buildsFullUnrestrictedQueueOffline() = runTest {
        val bookId = wordbookRepo.createCustomWordbook("海量冲刺词书", "验证无上限词量规划", WordbookCategory.CUSTOM)
        for (i in 1..120) {
            wordbookRepo.saveCustomWord(
                VocabularyWord(
                    id = "w_sprint_$i",
                    word = "sprintword$i",
                    chineseDefinition = "n. 测试冲刺词 #$i",
                    difficulty = (i % 10).coerceAtLeast(1)
                ),
                targetWordbookId = bookId
            )
        }

        val now = Instant.parse("2026-12-02T10:00:00Z")
        settingsRepo.updateSettings {
            UserLearningSettings(activeWordbookId = bookId, dailyNewWordsGoal = 30)
        }

        val before = wordbookRepo.observeWordbooks().first().first { it.id == bookId }
        assertEquals(120, before.unselectedWords)
        assertEquals(0, before.selectedWords)
        assertTrue(studyAndStatsRepo.buildStudySessionQueue(now = now).isEmpty())
        assertEquals(30, wordbookRepo.autoSelectNewWords(bookId, now))
        val initialIds = studyAndStatsRepo.buildStudySessionQueue(now = now)
            .mapTo(HashSet()) { it.snapshot.word.id }
        assertEquals(30, initialIds.size)

        settingsRepo.updateSettings { it.copy(dailyNewWordsGoal = 3000) }
        assertEquals(90, wordbookRepo.autoSelectNewWords(bookId, now))
        val pendingIds = studyAndStatsRepo.observePendingNewWordIds().first()
        val addedCards = studyAndStatsRepo.buildPendingNewWordCards(pendingIds.toSet() - initialIds)
        assertEquals(pendingIds.filterNot { it in initialIds }, addedCards.map { it.snapshot.word.id })
        assertEquals(90, addedCards.size)
        val chosen = wordbookRepo.observeWordbooks().first().first { it.id == bookId }
        assertEquals(120, chosen.pendingSelectedWords)
        assertEquals(0, chosen.unselectedWords)
        assertEquals(1, chosen.estimatedDaysToFinish(3000))

        val queue = studyAndStatsRepo.buildStudySessionQueue(
            includeNewWords = true,
            includeDueReviews = true,
            now = now
        )

        assertEquals(120, queue.size)
        assertTrue(queue.all { it.isNewWord })
        assertTrue(queue.all { it.ratingPreviews.size == 3 })

        val learned = queue.first()
        studyAndStatsRepo.submitCardFeedback(learned, ReviewRating.KNOWN, 400, 800, now)
        val expected = pendingIds - learned.snapshot.word.id
        assertEquals(0, wordbookRepo.autoSelectNewWords(bookId, now, random = true))
        val shuffled = studyAndStatsRepo.observePendingNewWordIds().first()
        assertEquals(expected.toSet(), shuffled.toSet())
        assertFalse(expected == shuffled)
        assertEquals(shuffled, studyAndStatsRepo.buildStudySessionQueue(includeDueReviews = false, now = now)
            .map { it.snapshot.word.id })
        assertEquals(0, wordbookRepo.autoSelectNewWords(bookId, now, random = false))
        assertEquals(expected, studyAndStatsRepo.observePendingNewWordIds().first())
        assertTrue(db.wordbookDao().getSelections().any { it.wordId == learned.snapshot.word.id })
    }

    @Test
    fun threeTierFeedback_intraSessionRequeue_mistakeAutoResolution_andMastery_workEndToEnd() = runTest {
        val bookId = wordbookRepo.createCustomWordbook("核心测试词单", "端到端学习流验证")
        wordbookRepo.saveCustomWord(
            VocabularyWord(id = "w_alpha", word = "alpha", chineseDefinition = "n. 阿尔法；开端", difficulty = 4),
            targetWordbookId = bookId
        )
        wordbookRepo.saveCustomWord(
            VocabularyWord(id = "w_beta", word = "beta", chineseDefinition = "n. 贝塔；测试版", difficulty = 6),
            targetWordbookId = bookId
        )
        wordbookRepo.saveCustomWord(
            VocabularyWord(id = "w_gamma", word = "gamma", chineseDefinition = "n. 伽马", difficulty = 5),
            targetWordbookId = bookId
        )

        settingsRepo.updateSettings { it.copy(activeWordbookId = bookId, dailyNewWordsGoal = 30) }
        val day1 = Instant.parse("2026-12-02T09:00:00Z")
        wordbookRepo.selectNewWords(bookId, setOf("w_alpha", "w_beta", "w_gamma"))
        wordbookRepo.deselectNewWord("w_gamma")
        assertEquals(listOf("w_gamma"), wordbookRepo.observeWordChoices(bookId).first().filterNot { it.isSelected }.map { it.wordId })
        wordbookRepo.selectNewWords(bookId, setOf("w_gamma"))
        val queue = studyAndStatsRepo.buildStudySessionQueue(now = day1)
        assertEquals(3, queue.size)

        // 1. Card 'alpha': KNOWN on first attempt -> completes immediately (returns null)
        val alphaCard = queue.first { it.snapshot.word.id == "w_alpha" }
        val alphaRequeue = studyAndStatsRepo.submitCardFeedback(
            card = alphaCard,
            rating = ReviewRating.KNOWN,
            recallLatencyMs = 850L,
            studyDurationMs = 2400L,
            reviewedAt = day1
        )
        assertNull(alphaRequeue)
        assertEquals(1, db.memoryDao().getMemoryState("w_alpha")?.repetitions)

        // 2. Card 'beta': FORGOT on first attempt -> enters MistakeBook & returns requeue card
        val betaCard = queue.first { it.snapshot.word.id == "w_beta" }
        val betaRequeue1 = studyAndStatsRepo.submitCardFeedback(
            card = betaCard,
            rating = ReviewRating.FORGOT,
            recallLatencyMs = 3100L,
            studyDurationMs = 4500L,
            reviewedAt = day1.plusSeconds(10)
        )
        assertNotNull(betaRequeue1)
        assertEquals(1, betaRequeue1!!.intraSessionAttempts)
        assertEquals(1, db.collectionDao().countActiveMistakes())
        wordbookRepo.deselectNewWord("w_beta")
        val progress = wordbookRepo.observeWordbooks().first().first { it.id == bookId }
        assertEquals(3, progress.selectedWords)
        assertEquals(1, progress.pendingSelectedWords)
        assertTrue(progress.unfamiliarWords >= 1)

        // Intra-session reinforcement: user now recalls 'beta' (KNOWN) -> completes session without duplicating cross-day ReviewRecord
        val betaRequeue2 = studyAndStatsRepo.submitCardFeedback(
            card = betaRequeue1,
            rating = ReviewRating.KNOWN,
            recallLatencyMs = 900L,
            studyDurationMs = 1800L,
            reviewedAt = day1.plusSeconds(45)
        )
        assertNull(betaRequeue2)
        assertEquals(1, studyAndStatsRepo.getReviewHistoryForWord("w_beta").size)

        // 3 consecutive cross-day KNOWN reviews automatically resolve 'beta' out of MistakeBook
        var reviewDay = day1
        repeat(3) { step ->
            reviewDay = reviewDay.plus((step + 1) * 2L, ChronoUnit.DAYS)
            val freshSnap = wordbookRepo.getWordDetail("w_beta")!!
            val crossDayCard = betaCard.copy(snapshot = freshSnap, isNewWord = false, intraSessionAttempts = 0)
            studyAndStatsRepo.submitCardFeedback(
                card = crossDayCard,
                rating = ReviewRating.KNOWN,
                recallLatencyMs = 700L,
                studyDurationMs = 1600L,
                reviewedAt = reviewDay
            )
        }
        assertEquals(0, db.collectionDao().countActiveMistakes())
        assertTrue(db.collectionDao().getMistake("w_beta")?.isResolved == true)

        // 4. Card 'gamma': One-tap markWordMastered -> excluded from due reviews, halfLife >= 360d (SSP-MMC target_halflife)
        studyAndStatsRepo.markWordMastered("w_gamma", isMastered = true, studyDurationMs = 900L, now = day1)
        val gammaState = db.memoryDao().getMemoryState("w_gamma")
        assertNotNull(gammaState)
        assertTrue(gammaState!!.isMastered)
        assertTrue(gammaState.halfLifeDays >= 360.0)

        // 5. Verify StatisticsBundle curves, 12-day bar timeline, and persistence buckets
        val stats = studyAndStatsRepo.computeStatistics(now = reviewDay)
        assertEquals(11, stats.userForgettingCurve.size)
        assertEquals(11, stats.ebbinghausCurve.size)
        assertEquals(12, stats.dailyTimeline.size)
        assertEquals("4天前", stats.dailyTimeline.first().label)
        assertEquals("今天", stats.dailyTimeline[4].label)
        assertEquals("7天后", stats.dailyTimeline.last().label)
        assertTrue(stats.persistenceDistribution.masteredCount >= 1)
        assertEquals(5, stats.totalReviewsLogged)

        val dashboard = studyAndStatsRepo.observeTodayDashboard().first()
        assertEquals(3, dashboard.totalPlannedWords)
        assertFalse(dashboard.studyDay.isBlank())
    }
}
