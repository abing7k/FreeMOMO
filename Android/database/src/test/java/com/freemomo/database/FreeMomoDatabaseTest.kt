package com.freemomo.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.freemomo.database.entity.DailyStatisticsEntity
import com.freemomo.database.entity.FavoriteWordEntity
import com.freemomo.database.entity.LearningRecordEntity
import com.freemomo.database.entity.MemoryStateEntity
import com.freemomo.database.entity.MistakeWordEntity
import com.freemomo.database.entity.ReviewRecordEntity
import com.freemomo.database.entity.SyncChangeLogEntity
import com.freemomo.database.entity.WordEntity
import com.freemomo.database.entity.WordbookEntity
import com.freemomo.database.entity.WordbookWordCrossRef
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FreeMomoDatabaseTest {

    private lateinit var context: Context
    private lateinit var db: FreeMomoDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, FreeMomoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun crudAcrossCoreTables_andSearchOrdering_worksCorrectly() = runTest {
        val now = 1_730_000_000_000L
        val wordFast = WordEntity(
            id = "w_fast",
            word = "fast",
            phoneticUk = "fɑːst",
            phoneticUs = "fæst",
            partOfSpeech = "adj./adv.",
            chineseDefinition = "adj. 快速的；adv. 迅速地",
            englishDefinition = "moving or capable of moving at high speed",
            difficulty = 3,
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        val wordSteadfast = WordEntity(
            id = "w_steadfast",
            word = "steadfast",
            chineseDefinition = "adj. 坚定的，毫不动摇的",
            difficulty = 7,
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )

        db.wordDao().upsertWords(listOf(wordSteadfast, wordFast))
        assertEquals(2, db.wordDao().countWords())

        // Exact spelling match 'fast' must rank ahead of substring match 'steadfast'
        val results = db.wordDao().searchWords("fast", limit = 10)
        assertEquals(2, results.size)
        assertEquals("fast", results[0].word)
        assertEquals("steadfast", results[1].word)

        // Collections & daily stats CRUD
        db.collectionDao().upsertFavorite(FavoriteWordEntity(wordId = "w_fast", note = "高频核心词", createdAtEpochMs = now))
        db.collectionDao().upsertMistake(
            MistakeWordEntity(
                wordId = "w_steadfast",
                totalForgotCount = 2,
                consecutiveKnownCount = 0,
                isResolved = false,
                lastForgotAtEpochMs = now,
                updatedAtEpochMs = now
            )
        )
        db.studyRecordDao().upsertDailyStatistics(
            DailyStatisticsEntity(
                studyDay = "2026-12-02",
                newWordsCount = 20,
                reviewWordsCount = 45,
                knownCount = 50,
                vagueCount = 10,
                forgotCount = 5,
                checkedIn = true,
                updatedAtEpochMs = now
            )
        )

        assertEquals(1, db.collectionDao().countFavorites())
        assertEquals(1, db.collectionDao().countActiveMistakes())
        assertEquals(45, db.studyRecordDao().getDailyStatistics("2026-12-02")?.reviewWordsCount)
        assertTrue(db.verifyIntegrity())
    }

    @Test
    fun deleteWordbookPreservingHistory_removesBookMappingWithoutDeletingMemoryOrReviews() = runTest {
        val now = 1_730_000_000_000L
        db.wordDao().upsertWord(
            WordEntity(
                id = "w_resilient",
                word = "resilient",
                chineseDefinition = "adj. 有韧性的，能迅速恢复的",
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
        )
        db.wordbookDao().upsertWordbook(
            WordbookEntity(
                id = "wb_temp",
                name = "临时测试词书",
                category = "CUSTOM",
                wordCount = 1,
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
        )
        db.wordbookDao().upsertCrossRefs(
            listOf(WordbookWordCrossRef(wordbookId = "wb_temp", wordId = "w_resilient", addedAtEpochMs = now))
        )
        db.memoryDao().upsertMemoryState(
            MemoryStateEntity(
                wordId = "w_resilient",
                halfLifeDays = 14.5,
                effectiveDifficulty = 5,
                repetitions = 4,
                lapses = 0,
                consecutiveKnown = 4,
                masteryLevel = 72,
                nextReviewAtEpochMs = now + 86_400_000L * 14,
                updatedAtEpochMs = now
            )
        )
        db.studyRecordDao().insertLearningRecord(
            LearningRecordEntity(
                id = "lr_1",
                wordId = "w_resilient",
                wordbookId = "wb_temp",
                studyDay = "2026-12-02",
                studyMode = "EN_TO_ZH",
                initialRating = "KNOWN",
                studyDurationMs = 3200L,
                learnedAtEpochMs = now
            )
        )
        db.studyRecordDao().insertReviewRecord(
            ReviewRecordEntity(
                id = "rr_1",
                wordId = "w_resilient",
                studyDay = "2026-12-02",
                rating = "KNOWN",
                isFirstInSession = true,
                previousHalfLifeDays = 4.0,
                newHalfLifeDays = 14.5,
                previousDifficulty = 5,
                newDifficulty = 4,
                predictedRecall = 0.86,
                elapsedDays = 4.0,
                scheduledIntervalDays = 14,
                recallLatencyMs = 950L,
                studyDurationMs = 2500L,
                studyMode = "EN_TO_ZH",
                reviewedAtEpochMs = now,
                deviceId = "dev_test"
            )
        )

        // Delete wordbook and verify history preservation contract
        db.wordbookDao().deleteWordbookPreservingHistory("wb_temp")

        assertNull(db.wordbookDao().getWordbookById("wb_temp"))
        assertEquals(0, db.wordbookDao().countWordsInBook("wb_temp"))

        // Word, MemoryState, LearningRecord, and ReviewRecord MUST remain intact!
        assertNotNull(db.wordDao().getWordById("w_resilient"))
        val preservedState = db.memoryDao().getMemoryState("w_resilient")
        assertNotNull(preservedState)
        assertEquals(14.5, preservedState!!.halfLifeDays, 1e-6)
        assertEquals(1, db.studyRecordDao().countLearningRecords())
        assertEquals(1, db.studyRecordDao().countReviewRecords())
    }

    @Test
    fun migration1To4_preservesLegacyDataAndAddsSelections() = runTest {
        val dbFile = File(context.cacheDir, "migration_v1_to_v2_test.db")
        if (dbFile.exists()) dbFile.delete()

        // Create authentic V1 SQLite database prior to MIGRATION_1_2
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { rawV1 ->
            rawV1.execSQL(
                """
                CREATE TABLE `words` (
                    `id` TEXT NOT NULL PRIMARY KEY,
                    `word` TEXT NOT NULL,
                    `phoneticUk` TEXT NOT NULL,
                    `phoneticUs` TEXT NOT NULL,
                    `partOfSpeech` TEXT NOT NULL,
                    `chineseDefinition` TEXT NOT NULL,
                    `englishDefinition` TEXT NOT NULL,
                    `examplesJson` TEXT NOT NULL,
                    `phrasesJson` TEXT NOT NULL,
                    `rootsAndAffixes` TEXT NOT NULL,
                    `inflections` TEXT NOT NULL,
                    `difficulty` INTEGER NOT NULL,
                    `tagsJson` TEXT NOT NULL,
                    `audioUriUk` TEXT NOT NULL,
                    `audioUriUs` TEXT NOT NULL,
                    `customNote` TEXT NOT NULL,
                    `isCustom` INTEGER NOT NULL,
                    `createdAtEpochMs` INTEGER NOT NULL,
                    `updatedAtEpochMs` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            rawV1.execSQL("CREATE UNIQUE INDEX `index_words_word` ON `words` (`word`)")
            rawV1.execSQL("CREATE INDEX `index_words_difficulty` ON `words` (`difficulty`)")

            rawV1.execSQL(
                """
                CREATE TABLE `wordbooks` (
                    `id` TEXT NOT NULL PRIMARY KEY,
                    `name` TEXT NOT NULL,
                    `category` TEXT NOT NULL,
                    `description` TEXT NOT NULL,
                    `author` TEXT NOT NULL,
                    `license` TEXT NOT NULL,
                    `isBuiltIn` INTEGER NOT NULL,
                    `wordCount` INTEGER NOT NULL,
                    `sortOrder` INTEGER NOT NULL,
                    `createdAtEpochMs` INTEGER NOT NULL,
                    `updatedAtEpochMs` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            rawV1.execSQL("CREATE INDEX `index_wordbooks_category` ON `wordbooks` (`category`)")
            rawV1.execSQL("CREATE INDEX `index_wordbooks_sortOrder` ON `wordbooks` (`sortOrder`)")

            rawV1.execSQL(
                """
                CREATE TABLE `wordbook_words` (
                    `wordbookId` TEXT NOT NULL,
                    `wordId` TEXT NOT NULL,
                    `chapterName` TEXT NOT NULL,
                    `sortOrder` REAL NOT NULL,
                    `addedAtEpochMs` INTEGER NOT NULL,
                    PRIMARY KEY(`wordbookId`, `wordId`)
                )
                """.trimIndent()
            )
            rawV1.execSQL("CREATE INDEX `index_wordbook_words_wordbookId_sortOrder` ON `wordbook_words` (`wordbookId`, `sortOrder`)")
            rawV1.execSQL("CREATE INDEX `index_wordbook_words_wordId` ON `wordbook_words` (`wordId`)")

            rawV1.execSQL(
                """
                CREATE TABLE `memory_states` (
                    `wordId` TEXT NOT NULL PRIMARY KEY,
                    `halfLifeDays` REAL NOT NULL,
                    `effectiveDifficulty` INTEGER NOT NULL,
                    `repetitions` INTEGER NOT NULL,
                    `lapses` INTEGER NOT NULL,
                    `consecutiveKnown` INTEGER NOT NULL,
                    `masteryLevel` INTEGER NOT NULL,
                    `isMastered` INTEGER NOT NULL,
                    `isSuspended` INTEGER NOT NULL,
                    `firstLearnedAtEpochMs` INTEGER,
                    `lastReviewedAtEpochMs` INTEGER,
                    `nextReviewAtEpochMs` INTEGER,
                    `lastRating` TEXT,
                    `personalFactor` REAL NOT NULL,
                    `version` INTEGER NOT NULL,
                    `updatedAtEpochMs` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            rawV1.execSQL("CREATE INDEX `index_memory_states_nextReviewAtEpochMs` ON `memory_states` (`nextReviewAtEpochMs`)")
            rawV1.execSQL("CREATE INDEX `index_memory_states_isMastered_isSuspended` ON `memory_states` (`isMastered`, `isSuspended`)")

            rawV1.execSQL(
                """
                CREATE TABLE `learning_records` (
                    `id` TEXT NOT NULL PRIMARY KEY,
                    `wordId` TEXT NOT NULL,
                    `wordbookId` TEXT NOT NULL,
                    `studyDay` TEXT NOT NULL,
                    `studyMode` TEXT NOT NULL,
                    `initialRating` TEXT NOT NULL,
                    `studyDurationMs` INTEGER NOT NULL,
                    `learnedAtEpochMs` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            rawV1.execSQL("CREATE INDEX `index_learning_records_wordId` ON `learning_records` (`wordId`)")
            rawV1.execSQL("CREATE INDEX `index_learning_records_studyDay` ON `learning_records` (`studyDay`)")

            // V1 review_records WITHOUT studyDurationMs
            rawV1.execSQL(
                """
                CREATE TABLE `review_records` (
                    `id` TEXT NOT NULL PRIMARY KEY,
                    `wordId` TEXT NOT NULL,
                    `studyDay` TEXT NOT NULL,
                    `rating` TEXT NOT NULL,
                    `isFirstInSession` INTEGER NOT NULL,
                    `previousHalfLifeDays` REAL NOT NULL,
                    `newHalfLifeDays` REAL NOT NULL,
                    `previousDifficulty` INTEGER NOT NULL,
                    `newDifficulty` INTEGER NOT NULL,
                    `predictedRecall` REAL NOT NULL,
                    `elapsedDays` REAL NOT NULL,
                    `scheduledIntervalDays` INTEGER NOT NULL,
                    `recallLatencyMs` INTEGER NOT NULL,
                    `studyMode` TEXT NOT NULL,
                    `reviewedAtEpochMs` INTEGER NOT NULL,
                    `deviceId` TEXT NOT NULL
                )
                """.trimIndent()
            )
            rawV1.execSQL("CREATE INDEX `index_review_records_wordId_reviewedAtEpochMs` ON `review_records` (`wordId`, `reviewedAtEpochMs`)")
            rawV1.execSQL("CREATE INDEX `index_review_records_studyDay` ON `review_records` (`studyDay`)")

            rawV1.execSQL(
                """
                CREATE TABLE `favorite_words` (
                    `wordId` TEXT NOT NULL PRIMARY KEY,
                    `folderName` TEXT NOT NULL,
                    `note` TEXT NOT NULL,
                    `createdAtEpochMs` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            rawV1.execSQL(
                """
                CREATE TABLE `mistake_words` (
                    `wordId` TEXT NOT NULL PRIMARY KEY,
                    `totalForgotCount` INTEGER NOT NULL,
                    `consecutiveKnownCount` INTEGER NOT NULL,
                    `isResolved` INTEGER NOT NULL,
                    `lastForgotAtEpochMs` INTEGER NOT NULL,
                    `updatedAtEpochMs` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            rawV1.execSQL("CREATE INDEX `index_mistake_words_isResolved_lastForgotAtEpochMs` ON `mistake_words` (`isResolved`, `lastForgotAtEpochMs`)")

            rawV1.execSQL(
                """
                CREATE TABLE `daily_statistics` (
                    `studyDay` TEXT NOT NULL PRIMARY KEY,
                    `newWordsCount` INTEGER NOT NULL,
                    `reviewWordsCount` INTEGER NOT NULL,
                    `knownCount` INTEGER NOT NULL,
                    `vagueCount` INTEGER NOT NULL,
                    `forgotCount` INTEGER NOT NULL,
                    `masteredCount` INTEGER NOT NULL,
                    `totalStudyDurationMs` INTEGER NOT NULL,
                    `retentionBucketShort` INTEGER NOT NULL,
                    `retentionBucketMedium` INTEGER NOT NULL,
                    `retentionBucketLong` INTEGER NOT NULL,
                    `retentionBucketMastered` INTEGER NOT NULL,
                    `checkedIn` INTEGER NOT NULL,
                    `updatedAtEpochMs` INTEGER NOT NULL
                )
                """.trimIndent()
            )

            rawV1.execSQL(
                """
                CREATE TABLE `user_settings` (
                    `singletonId` INTEGER NOT NULL PRIMARY KEY,
                    `activeWordbookId` TEXT NOT NULL,
                    `dailyNewWordsGoal` INTEGER NOT NULL,
                    `maxDailyReviews` INTEGER NOT NULL,
                    `unlimitedDailyReviews` INTEGER NOT NULL,
                    `newToReviewRatio` REAL NOT NULL,
                    `reviewPriority` TEXT NOT NULL,
                    `studyMode` TEXT NOT NULL,
                    `preferUsPronunciation` INTEGER NOT NULL,
                    `autoPlayAudio` INTEGER NOT NULL,
                    `showBilingualExamples` INTEGER NOT NULL,
                    `dayRolloverHour` INTEGER NOT NULL,
                    `themeMode` TEXT NOT NULL,
                    `personalMemoryFactor` REAL NOT NULL,
                    `targetRetention` REAL NOT NULL,
                    `updatedAtEpochMs` INTEGER NOT NULL
                )
                """.trimIndent()
            )

            rawV1.execSQL(
                """
                CREATE TABLE `backup_metadata` (
                    `id` TEXT NOT NULL PRIMARY KEY,
                    `schemaVersion` INTEGER NOT NULL,
                    `fileName` TEXT NOT NULL,
                    `filePath` TEXT NOT NULL,
                    `sizeBytes` INTEGER NOT NULL,
                    `sha256Checksum` TEXT NOT NULL,
                    `wordCount` INTEGER NOT NULL,
                    `wordbookCount` INTEGER NOT NULL,
                    `reviewRecordCount` INTEGER NOT NULL,
                    `createdAtEpochMs` INTEGER NOT NULL,
                    `note` TEXT NOT NULL
                )
                """.trimIndent()
            )
            rawV1.execSQL("CREATE INDEX `index_backup_metadata_createdAtEpochMs` ON `backup_metadata` (`createdAtEpochMs`)")

            // Seed V1 user data
            rawV1.execSQL(
                """
                INSERT INTO words VALUES (
                    'w_legacy', 'legacy', '', 'ˈleɡəsi', 'n.', 'n. 遗产；历史遗留', '', '[]', '[]', '', '', 5, '[]', '', '', '', 0, 1700000000000, 1700000000000
                )
                """.trimIndent()
            )
            rawV1.execSQL(
                """
                INSERT INTO review_records VALUES (
                    'rev_v1', 'w_legacy', '2026-11-30', 'KNOWN', 1, 2.0, 6.5, 5, 4, 0.85, 2.0, 6, 800, 'EN_TO_ZH', 1700000005000, 'dev_v1'
                )
                """.trimIndent()
            )
            rawV1.version = 1
        }

        val migratedDb = Room.databaseBuilder(context, FreeMomoDatabase::class.java, dbFile.absolutePath)
            .addMigrations(FreeMomoDatabase.MIGRATION_1_2, FreeMomoDatabase.MIGRATION_2_3, FreeMomoDatabase.MIGRATION_3_4, FreeMomoDatabase.MIGRATION_4_5, FreeMomoDatabase.MIGRATION_5_6, FreeMomoDatabase.MIGRATION_6_7, FreeMomoDatabase.MIGRATION_7_8)
            .allowMainThreadQueries()
            .build()

        try {
            assertTrue(migratedDb.verifyIntegrity())
            assertTrue(migratedDb.wordbookDao().getSelections().isEmpty())
            val word = migratedDb.wordDao().getWordById("w_legacy")
            assertNotNull(word)
            assertEquals("legacy", word!!.word)

            val reviews = migratedDb.studyRecordDao().getReviewsForWord("w_legacy")
            assertEquals(1, reviews.size)
            assertEquals(0L, reviews[0].studyDurationMs)
            assertEquals(6.5, reviews[0].newHalfLifeDays, 1e-6)

            // Verify new V2 sync_change_logs table works
            migratedDb.systemMetaDao().insertSyncChangeLog(
                SyncChangeLogEntity(
                    eventId = "ev_after_mig",
                    logicalClock = 1L,
                    entityType = "WORD",
                    entityId = "w_legacy",
                    operation = "UPSERT",
                    payloadJson = "{}",
                    deviceId = "dev_v2",
                    synced = false,
                    createdAtEpochMs = 1700000010000L
                )
            )
            assertEquals(1, migratedDb.systemMetaDao().getUnsyncedLogs().size)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }
}
