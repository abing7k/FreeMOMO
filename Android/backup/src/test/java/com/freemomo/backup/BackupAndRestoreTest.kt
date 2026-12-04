package com.freemomo.backup

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.freemomo.algorithm.model.ReviewRating
import com.freemomo.database.FreeMomoDatabase
import com.freemomo.database.entity.DailyStatisticsEntity
import com.freemomo.database.entity.FavoriteWordEntity
import com.freemomo.database.entity.LearningRecordEntity
import com.freemomo.database.entity.MemoryStateEntity
import com.freemomo.database.entity.MistakeWordEntity
import com.freemomo.database.entity.ReviewRecordEntity
import com.freemomo.database.entity.SelectedWordEntity
import com.freemomo.database.entity.WordEntity
import com.freemomo.database.entity.WordbookEntity
import com.freemomo.database.entity.WordbookWordCrossRef
import com.freemomo.domain.model.UserLearningSettings
import com.freemomo.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

private class InMemorySettingsRepo(
    initial: UserLearningSettings = UserLearningSettings()
) : SettingsRepository {
    private val flow = MutableStateFlow(initial)
    override val settingsFlow: Flow<UserLearningSettings> = flow
    override suspend fun getSettings(): UserLearningSettings = flow.value
    override suspend fun updateSettings(transform: (UserLearningSettings) -> UserLearningSettings) {
        flow.value = transform(flow.value)
    }
    override suspend fun getDeviceId(): String = "dev_backup_test"
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupAndRestoreTest {

    private lateinit var context: Context
    private lateinit var db: FreeMomoDatabase
    private lateinit var settingsRepo: InMemorySettingsRepo
    private lateinit var backupRepo: BackupRepositoryImpl

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, FreeMomoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsRepo = InMemorySettingsRepo(
            UserLearningSettings(
                activeWordbookId = "wb_custom_1",
                dailyNewWordsGoal = 180,
                personalMemoryFactor = 1.12,
                audioBeforeCount = 2,
                audioAfterCount = 3,
                wordAutoPlayOverride = false,
                autoPlayExampleAudio = true,
                malePronunciation = true,
                googleOnlinePronunciation = true,
                reviewButtonOrder = listOf(ReviewRating.FORGOT, ReviewRating.KNOWN, ReviewRating.VAGUE),
                combinedDailyGoal = true,
                randomAutoSelection = true
            )
        )
        backupRepo = BackupRepositoryImpl(
            context = context,
            database = db,
            wordDao = db.wordDao(),
            wordbookDao = db.wordbookDao(),
            memoryDao = db.memoryDao(),
            studyRecordDao = db.studyRecordDao(),
            collectionDao = db.collectionDao(),
            systemMetaDao = db.systemMetaDao(),
            settingsRepository = settingsRepo
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun fullBackupZip_checksumTamperRejection_andAtomicRestore_preserveCompleteState() = runTest {
        val now = 1_733_000_000_000L
        seedSampleStudyState(now)
        db.wordbookDao().addSelections(listOf(SelectedWordEntity("w_snapshot")))

        val validZip = File(context.cacheDir, "FreeMOMO_Test_Backup.zip")
        if (validZip.exists()) validZip.delete()

        // 1. Create full backup archive and verify PART 9 directory specification
        val manifest = backupRepo.createFullBackupZip(validZip, note = "单元测试全量快照")
        assertTrue(validZip.exists() && validZip.length() > 0L)
        assertEquals(2, manifest.wordCount)
        assertEquals(1, manifest.wordbookCount)
        assertEquals(1, manifest.memoryStateCount)
        assertEquals(1, manifest.reviewRecordCount)
        assertEquals(1, manifest.favoriteCount)
        assertEquals(1, manifest.mistakeCount)

        ZipFile(validZip).use { zf ->
            assertNotNull(zf.getEntry("FreeMOMO_Backup/manifest.json"))
            assertEquals(2, manifest.backupFormatVersion)
            assertNotNull(zf.getEntry("FreeMOMO_Backup/wordbooks/database_snapshot.json"))
            assertNotNull(zf.getEntry("FreeMOMO_Backup/wordbooks/custom_wordbooks.json"))
            assertNotNull(zf.getEntry("FreeMOMO_Backup/media/README.txt"))
            assertNotNull(zf.getEntry("FreeMOMO_Backup/settings.json"))
            assertNotNull(zf.getEntry("FreeMOMO_Backup/checksum.json"))
        }

        val preview = backupRepo.inspectBackupZip(validZip)
        assertTrue(preview.checksumVerified)
        assertEquals("单元测试全量快照", preview.manifest.note)

        // 2. Create tampered ZIP (corrupt 1 byte inside snapshot JSON) and verify strict rejection
        val tamperedZip = File(context.cacheDir, "FreeMOMO_Tampered_Backup.zip")
        ZipFile(validZip).use { src ->
            ZipOutputStream(FileOutputStream(tamperedZip)).use { dst ->
                val entries = src.entries()
                while (entries.hasMoreElements()) {
                    val e = entries.nextElement()
                    val raw = src.getInputStream(e).readBytes()
                    if (e.name == "FreeMOMO_Backup/wordbooks/database_snapshot.json" && raw.isNotEmpty()) {
                        raw[raw.size / 2] = (raw[raw.size / 2].toInt() xor 0x01).toByte()
                    }
                    dst.putNextEntry(ZipEntry(e.name))
                    dst.write(raw)
                    dst.closeEntry()
                }
            }
        }

        try {
            backupRepo.restoreFromBackupZip(tamperedZip)
            fail("Expected SecurityException on tampered SHA-256 backup archive")
        } catch (expected: SecurityException) {
            assertTrue(expected.message.orEmpty().contains("校验失败"))
        }

        // Live database MUST still contain all 2 original words untouched after rejected restore
        assertEquals(2, db.wordDao().countWords())
        assertEquals(180, settingsRepo.getSettings().dailyNewWordsGoal)

        // 3. Mutate/wipe live database, then restore from validZip and verify 100% state recovery
        db.openHelper.writableDatabase.execSQL("DELETE FROM words")
        db.openHelper.writableDatabase.execSQL("DELETE FROM memory_states")
        db.openHelper.writableDatabase.execSQL("DELETE FROM review_records")
        db.wordbookDao().removeSelection("w_snapshot")
        settingsRepo.updateSettings { it.copy(dailyNewWordsGoal = 10) }
        assertEquals(0, db.wordDao().countWords())

        val restoredManifest = backupRepo.restoreFromBackupZip(validZip)
        assertEquals(2, restoredManifest.wordCount)
        assertEquals(2, db.wordDao().countWords())
        assertEquals(1, db.memoryDao().countMemoryStates())
        assertEquals(1, db.studyRecordDao().countReviewRecords())
        assertEquals(1, db.collectionDao().countFavorites())
        assertEquals(1, db.collectionDao().countActiveMistakes())
        assertEquals(180, db.systemMetaDao().getUserSettings()?.dailyNewWordsGoal)
        assertEquals(1.12, requireNotNull(db.systemMetaDao().getUserSettings()).personalMemoryFactor, 1e-6)
        assertEquals(2, db.systemMetaDao().getUserSettings()?.audioBeforeCount)
        assertEquals(3, db.systemMetaDao().getUserSettings()?.audioAfterCount)
        assertEquals(false, db.systemMetaDao().getUserSettings()?.wordAutoPlayOverride)
        assertTrue(db.systemMetaDao().getUserSettings()?.autoPlayExampleAudio == true)
        assertTrue(db.systemMetaDao().getUserSettings()?.malePronunciation == true)
        assertTrue(db.systemMetaDao().getUserSettings()?.googleOnlinePronunciation == true)
        assertEquals("FORGOT,KNOWN,VAGUE", db.systemMetaDao().getUserSettings()?.reviewButtonOrder)
        assertTrue(db.systemMetaDao().getUserSettings()?.combinedDailyGoal == true)
        assertTrue(db.systemMetaDao().getUserSettings()?.randomAutoSelection == true)
        assertEquals(listOf(SelectedWordEntity("w_snapshot")), db.wordbookDao().getSelections())
        val recovery = File(context.filesDir, "backups").listFiles().orEmpty()
            .single { it.name.startsWith("FreeMOMO_PreRestore_") }
        assertEquals("恢复前自动备份", backupRepo.inspectBackupZip(recovery).manifest.note)
        recovery.delete()

        validZip.delete()
        tamperedZip.delete()
    }

    private suspend fun seedSampleStudyState(now: Long) {
        db.wordDao().upsertWords(
            listOf(
                WordEntity(
                    id = "w_integrity",
                    word = "integrity",
                    chineseDefinition = "n. 完整性；正直",
                    isCustom = true,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now
                ),
                WordEntity(
                    id = "w_snapshot",
                    word = "snapshot",
                    chineseDefinition = "n. 快照",
                    isCustom = true,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now
                )
            )
        )
        db.wordbookDao().upsertWordbook(
            WordbookEntity(
                id = "wb_custom_1",
                name = "备份测试词书",
                category = "CUSTOM",
                isBuiltIn = false,
                wordCount = 2,
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
        )
        db.wordbookDao().upsertCrossRefs(
            listOf(
                WordbookWordCrossRef("wb_custom_1", "w_integrity", sortOrder = 0.0, addedAtEpochMs = now),
                WordbookWordCrossRef("wb_custom_1", "w_snapshot", sortOrder = 1.0, addedAtEpochMs = now)
            )
        )
        db.memoryDao().upsertMemoryState(
            MemoryStateEntity(
                wordId = "w_integrity",
                halfLifeDays = 19.5,
                effectiveDifficulty = 4,
                repetitions = 3,
                masteryLevel = 78,
                nextReviewAtEpochMs = now + 86_400_000L * 18,
                updatedAtEpochMs = now
            )
        )
        db.studyRecordDao().insertLearningRecord(
            LearningRecordEntity(
                id = "lr_b1",
                wordId = "w_integrity",
                wordbookId = "wb_custom_1",
                studyDay = "2026-12-02",
                studyMode = "EN_TO_ZH",
                initialRating = "KNOWN",
                studyDurationMs = 2100L,
                learnedAtEpochMs = now
            )
        )
        db.studyRecordDao().insertReviewRecord(
            ReviewRecordEntity(
                id = "rr_b1",
                wordId = "w_integrity",
                studyDay = "2026-12-02",
                rating = "KNOWN",
                isFirstInSession = true,
                previousHalfLifeDays = 5.0,
                newHalfLifeDays = 19.5,
                previousDifficulty = 5,
                newDifficulty = 4,
                predictedRecall = 0.87,
                elapsedDays = 5.0,
                scheduledIntervalDays = 18,
                recallLatencyMs = 780L,
                studyDurationMs = 2100L,
                studyMode = "EN_TO_ZH",
                reviewedAtEpochMs = now,
                deviceId = "dev_backup_test"
            )
        )
        db.collectionDao().upsertFavorite(FavoriteWordEntity("w_integrity", note = "核心架构词", createdAtEpochMs = now))
        db.collectionDao().upsertMistake(
            MistakeWordEntity(
                wordId = "w_snapshot",
                totalForgotCount = 1,
                consecutiveKnownCount = 0,
                isResolved = false,
                lastForgotAtEpochMs = now,
                updatedAtEpochMs = now
            )
        )
        db.studyRecordDao().upsertDailyStatistics(
            DailyStatisticsEntity(
                studyDay = "2026-12-02",
                newWordsCount = 2,
                reviewWordsCount = 1,
                knownCount = 2,
                forgotCount = 1,
                checkedIn = true,
                updatedAtEpochMs = now
            )
        )
    }
}
