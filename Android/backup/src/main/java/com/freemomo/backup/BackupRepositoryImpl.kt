package com.freemomo.backup

import android.content.Context
import androidx.room.withTransaction
import com.freemomo.core.io.HashAndEncodingUtils
import com.freemomo.data.mapper.EntityMappers
import com.freemomo.data.mapper.EntityMappers.toDomain
import com.freemomo.data.mapper.EntityMappers.toEntity
import com.freemomo.database.FreeMomoDatabase
import com.freemomo.database.dao.CollectionDao
import com.freemomo.database.dao.MemoryDao
import com.freemomo.database.dao.StudyRecordDao
import com.freemomo.database.dao.SystemMetaDao
import com.freemomo.database.dao.WordDao
import com.freemomo.database.dao.WordbookDao
import com.freemomo.database.entity.BackupMetadataEntity
import com.freemomo.database.entity.DailyStatisticsEntity
import com.freemomo.database.entity.FavoriteWordEntity
import com.freemomo.database.entity.LearningRecordEntity
import com.freemomo.database.entity.MemoryStateEntity
import com.freemomo.database.entity.MistakeWordEntity
import com.freemomo.database.entity.ReviewRecordEntity
import com.freemomo.database.entity.WordEntity
import com.freemomo.database.entity.WordbookEntity
import com.freemomo.database.entity.WordbookWordCrossRef
import com.freemomo.domain.model.BackupChecksumManifest
import com.freemomo.domain.model.BackupManifest
import com.freemomo.domain.model.FileDigestRecord
import com.freemomo.domain.model.RestorePreviewInfo
import com.freemomo.domain.model.UserLearningSettings
import com.freemomo.domain.repository.BackupManifestRecord
import com.freemomo.domain.repository.BackupRepository
import com.freemomo.domain.repository.SettingsRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
internal data class FullDatabaseSnapshot(
    val words: List<WordDto>,
    val wordbooks: List<WordbookDto>,
    val crossRefs: List<CrossRefDto>,
    val memoryStates: List<MemoryStateDto>,
    val learningRecords: List<LearningRecordDto>,
    val reviewRecords: List<ReviewRecordDto>,
    val favorites: List<FavoriteDto>,
    val mistakes: List<MistakeDto>,
    val dailyStatistics: List<DailyStatDto>
)

@Serializable
internal data class WordDto(
    val id: String,
    val word: String,
    val phoneticUk: String = "",
    val phoneticUs: String = "",
    val partOfSpeech: String = "",
    val chineseDefinition: String,
    val englishDefinition: String = "",
    val examplesJson: String = "[]",
    val phrasesJson: String = "[]",
    val rootsAndAffixes: String = "",
    val inflections: String = "",
    val difficulty: Int = 5,
    val tagsJson: String = "[]",
    val audioUriUk: String = "",
    val audioUriUs: String = "",
    val customNote: String = "",
    val isCustom: Boolean = false,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

@Serializable
internal data class WordbookDto(
    val id: String,
    val name: String,
    val category: String,
    val description: String,
    val author: String,
    val license: String,
    val isBuiltIn: Boolean,
    val wordCount: Int,
    val sortOrder: Int,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

@Serializable
internal data class CrossRefDto(
    val wordbookId: String,
    val wordId: String,
    val chapterName: String,
    val sortOrder: Double,
    val addedAtEpochMs: Long
)

@Serializable
internal data class MemoryStateDto(
    val wordId: String,
    val halfLifeDays: Double,
    val effectiveDifficulty: Int,
    val repetitions: Int,
    val lapses: Int,
    val consecutiveKnown: Int,
    val masteryLevel: Int,
    val isMastered: Boolean,
    val isSuspended: Boolean,
    val firstLearnedAtEpochMs: Long?,
    val lastReviewedAtEpochMs: Long?,
    val nextReviewAtEpochMs: Long?,
    val lastRating: String?,
    val personalFactor: Double,
    val version: Long,
    val updatedAtEpochMs: Long
)

@Serializable
internal data class LearningRecordDto(
    val id: String,
    val wordId: String,
    val wordbookId: String,
    val studyDay: String,
    val studyMode: String,
    val initialRating: String,
    val studyDurationMs: Long,
    val learnedAtEpochMs: Long
)

@Serializable
internal data class ReviewRecordDto(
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
    val studyDurationMs: Long = 0L,
    val studyMode: String,
    val reviewedAtEpochMs: Long,
    val deviceId: String
)

@Serializable
internal data class FavoriteDto(
    val wordId: String,
    val folderName: String,
    val note: String,
    val createdAtEpochMs: Long
)

@Serializable
internal data class MistakeDto(
    val wordId: String,
    val totalForgotCount: Int,
    val consecutiveKnownCount: Int,
    val isResolved: Boolean,
    val lastForgotAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

@Serializable
internal data class DailyStatDto(
    val studyDay: String,
    val newWordsCount: Int,
    val reviewWordsCount: Int,
    val knownCount: Int,
    val vagueCount: Int,
    val forgotCount: Int,
    val masteredCount: Int,
    val totalStudyDurationMs: Long,
    val retentionBucketShort: Int,
    val retentionBucketMedium: Int,
    val retentionBucketLong: Int,
    val retentionBucketMastered: Int,
    val checkedIn: Boolean,
    val updatedAtEpochMs: Long
)

@Singleton
class BackupRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: FreeMomoDatabase,
    private val wordDao: WordDao,
    private val wordbookDao: WordbookDao,
    private val memoryDao: MemoryDao,
    private val studyRecordDao: StudyRecordDao,
    private val collectionDao: CollectionDao,
    private val systemMetaDao: SystemMetaDao,
    private val settingsRepository: SettingsRepository
) : BackupRepository {

    companion object {
        private const val ROOT_PREFIX = "FreeMOMO_Backup/"
        private const val ENTRY_MANIFEST = "${ROOT_PREFIX}manifest.json"
        private const val ENTRY_SQLITE = "${ROOT_PREFIX}database.sqlite"
        private const val ENTRY_SNAPSHOT_JSON = "${ROOT_PREFIX}wordbooks/database_snapshot.json"
        private const val ENTRY_CUSTOM_BOOKS = "${ROOT_PREFIX}wordbooks/custom_wordbooks.json"
        private const val ENTRY_MEDIA_README = "${ROOT_PREFIX}media/README.txt"
        private const val ENTRY_SETTINGS = "${ROOT_PREFIX}settings.json"
        private const val ENTRY_CHECKSUM = "${ROOT_PREFIX}checksum.json"
    }

    override fun observeBackupHistory(): Flow<List<BackupManifestRecord>> =
        systemMetaDao.observeBackupHistory().map { list ->
            list.map {
                BackupManifestRecord(
                    id = it.id,
                    fileName = it.fileName,
                    filePath = it.filePath,
                    sizeBytes = it.sizeBytes,
                    sha256Checksum = it.sha256Checksum,
                    wordCount = it.wordCount,
                    wordbookCount = it.wordbookCount,
                    reviewRecordCount = it.reviewRecordCount,
                    createdAtEpochMs = it.createdAtEpochMs,
                    note = it.note
                )
            }
        }

    override suspend fun createFullBackupZip(destinationFile: File, note: String): BackupManifest {
        destinationFile.parentFile?.mkdirs()
        val now = System.currentTimeMillis()
        val settings = settingsRepository.getSettings()
        val deviceId = settingsRepository.getDeviceId()

        // Flush WAL to ensure on-disk SQLite file is 100% up-to-date
        runCatching { database.checkpointWal() }

        val words = wordDao.getAllWords()
        val wordbooks = wordbookDao.getAllWordbooks()
        val allRefs = mutableListOf<CrossRefDto>()
        wordbooks.forEach { wb ->
            val wInBook = wordbookDao.getWordsForBook(wb.id)
            wInBook.forEachIndexed { idx, w ->
                allRefs.add(CrossRefDto(wb.id, w.id, "默认章节", idx.toDouble(), wb.updatedAtEpochMs))
            }
        }
        val states = memoryDao.getAllMemoryStates()
        val learningRecords = studyRecordDao.getAllLearningRecords()
        val reviewRecords = studyRecordDao.getAllReviewRecords()
        val favorites = collectionDao.getAllFavorites()
        val mistakes = collectionDao.getAllMistakes()
        val dailyStats = studyRecordDao.getAllDailyStatistics()

        val snapshot = FullDatabaseSnapshot(
            words = words.map { it.toDto() },
            wordbooks = wordbooks.map { it.toDto() },
            crossRefs = allRefs,
            memoryStates = states.map { it.toDto() },
            learningRecords = learningRecords.map { it.toDto() },
            reviewRecords = reviewRecords.map { it.toDto() },
            favorites = favorites.map { it.toDto() },
            mistakes = mistakes.map { it.toDto() },
            dailyStatistics = dailyStats.map { it.toDto() }
        )

        val manifest = BackupManifest(
            backupFormatVersion = 1,
            appName = "FreeMOMO",
            appVersion = "1.0.0",
            databaseSchemaVersion = 2,
            createdAtEpochMs = now,
            deviceId = deviceId,
            wordCount = words.size,
            wordbookCount = wordbooks.size,
            memoryStateCount = states.size,
            learningRecordCount = learningRecords.size,
            reviewRecordCount = reviewRecords.size,
            favoriteCount = favorites.size,
            mistakeCount = mistakes.count { !it.isResolved },
            note = note
        )

        val manifestBytes = EntityMappers.prettyJson.encodeToString(manifest).toByteArray(Charsets.UTF_8)
        val snapshotBytes = EntityMappers.json.encodeToString(snapshot).toByteArray(Charsets.UTF_8)
        val customBooksBytes = EntityMappers.prettyJson.encodeToString(
            wordbooks.filter { !it.isBuiltIn }.map { it.toDto() }
        ).toByteArray(Charsets.UTF_8)
        val settingsBytes = EntityMappers.prettyJson.encodeToString(settings).toByteArray(Charsets.UTF_8)
        val mediaReadmeBytes = "FreeMOMO local media container\n".toByteArray(Charsets.UTF_8)

        val dbFile = context.getDatabasePath(FreeMomoDatabase.DATABASE_NAME)
        val sqliteBytes = if (dbFile.exists() && dbFile.length() > 0L) {
            dbFile.readBytes()
        } else {
            // In-memory test DB fallback header marker + snapshot digest
            "SQLite_InMemory_Snapshot:${HashAndEncodingUtils.sha256Hex(snapshotBytes)}".toByteArray(Charsets.UTF_8)
        }

        val payloadMap = linkedMapOf(
            ENTRY_MANIFEST to manifestBytes,
            ENTRY_SQLITE to sqliteBytes,
            ENTRY_SNAPSHOT_JSON to snapshotBytes,
            ENTRY_CUSTOM_BOOKS to customBooksBytes,
            ENTRY_MEDIA_README to mediaReadmeBytes,
            ENTRY_SETTINGS to settingsBytes
        )

        val digests = payloadMap.mapValues { (_, bytes) ->
            FileDigestRecord(sizeBytes = bytes.size.toLong(), sha256 = HashAndEncodingUtils.sha256Hex(bytes))
        }
        val checksumBytes = EntityMappers.prettyJson.encodeToString(
            BackupChecksumManifest(algorithm = "SHA-256", files = digests)
        ).toByteArray(Charsets.UTF_8)

        val tmpZip = File(destinationFile.parentFile, "${destinationFile.name}.tmp")
        ZipOutputStream(FileOutputStream(tmpZip).buffered()).use { zos ->
            payloadMap.forEach { (entryName, bytes) ->
                zos.putNextEntry(ZipEntry(entryName))
                zos.write(bytes)
                zos.closeEntry()
            }
            zos.putNextEntry(ZipEntry(ENTRY_CHECKSUM))
            zos.write(checksumBytes)
            zos.closeEntry()
        }
        if (destinationFile.exists()) destinationFile.delete()
        check(tmpZip.renameTo(destinationFile)) { "无法写入最终备份文件: ${destinationFile.absolutePath}" }

        val zipSha = HashAndEncodingUtils.sha256Hex(destinationFile)
        systemMetaDao.insertBackupMetadata(
            BackupMetadataEntity(
                id = UUID.randomUUID().toString(),
                schemaVersion = manifest.databaseSchemaVersion,
                fileName = destinationFile.name,
                filePath = destinationFile.absolutePath,
                sizeBytes = destinationFile.length(),
                sha256Checksum = zipSha,
                wordCount = manifest.wordCount,
                wordbookCount = manifest.wordbookCount,
                reviewRecordCount = manifest.reviewRecordCount,
                createdAtEpochMs = now,
                note = note
            )
        )

        return manifest
    }

    override suspend fun inspectBackupZip(backupZipFile: File): RestorePreviewInfo {
        require(backupZipFile.exists() && backupZipFile.isFile) { "备份文件不存在: ${backupZipFile.name}" }
        ZipFile(backupZipFile).use { zf ->
            val manifestEntry = zf.getEntry(ENTRY_MANIFEST)
                ?: throw IllegalArgumentException("备份包缺少 $ENTRY_MANIFEST")
            val checksumEntry = zf.getEntry(ENTRY_CHECKSUM)
                ?: throw IllegalArgumentException("备份包缺少 $ENTRY_CHECKSUM")

            val manifestText = zf.getInputStream(manifestEntry).bufferedReader().use { it.readText() }
            val manifest = EntityMappers.json.decodeFromString<BackupManifest>(manifestText)
            require(manifest.backupFormatVersion <= 1) {
                "备份版本过新 (v${manifest.backupFormatVersion})，请升级客户端"
            }

            val checksumText = zf.getInputStream(checksumEntry).bufferedReader().use { it.readText() }
            val checksum = EntityMappers.json.decodeFromString<BackupChecksumManifest>(checksumText)

            checksum.files.forEach { (entryPath, expected) ->
                val ze = zf.getEntry(entryPath)
                    ?: throw SecurityException("备份校验失败：缺失文件 $entryPath")
                val actualBytes = zf.getInputStream(ze).use { HashAndEncodingUtils.readAllBytesBounded(it, 256L * 1024 * 1024) }
                if (actualBytes.size.toLong() != expected.sizeBytes) {
                    throw SecurityException("备份校验失败：$entryPath 字节长度不匹配")
                }
                val actualSha = HashAndEncodingUtils.sha256Hex(actualBytes)
                if (!actualSha.equals(expected.sha256, ignoreCase = true)) {
                    throw SecurityException("备份校验失败：$entryPath SHA-256 摘要不匹配，文件已损坏或被篡改")
                }
            }

            val warnings = mutableListOf<String>()
            if (manifest.wordCount == 0) warnings.add("该备份包中不包含任何单词记录")

            return RestorePreviewInfo(
                manifest = manifest,
                checksumVerified = true,
                archiveSizeBytes = backupZipFile.length(),
                warnings = warnings
            )
        }
    }

    override suspend fun restoreFromBackupZip(backupZipFile: File): BackupManifest {
        // Step 1: Strictly verify integrity & SHA-256 checksums BEFORE touching live data
        val preview = inspectBackupZip(backupZipFile)

        val (incomingSnapshot, incomingSettings) = ZipFile(backupZipFile).use { zf ->
            val snapEntry = zf.getEntry(ENTRY_SNAPSHOT_JSON)
                ?: throw IllegalArgumentException("备份包缺少结构化数据快照")
            val setEntry = zf.getEntry(ENTRY_SETTINGS)
                ?: throw IllegalArgumentException("备份包缺少设置快照")

            val snapJson = zf.getInputStream(snapEntry).bufferedReader().use { it.readText() }
            val setJson = zf.getInputStream(setEntry).bufferedReader().use { it.readText() }
            EntityMappers.json.decodeFromString<FullDatabaseSnapshot>(snapJson) to
                EntityMappers.json.decodeFromString<UserLearningSettings>(setJson)
        }

        // Step 2: Capture pre-restore rollback state in case post-restore validation fails
        val previousSettings = settingsRepository.getSettings()

        try {
            // Step 3: Atomic transactional replacement across all tables
            database.withTransaction {
                val sqlDb = database.openHelper.writableDatabase
                listOf(
                    "wordbook_words",
                    "wordbooks",
                    "memory_states",
                    "learning_records",
                    "review_records",
                    "favorite_words",
                    "mistake_words",
                    "daily_statistics",
                    "words"
                ).forEach { table ->
                    sqlDb.execSQL("DELETE FROM `$table`")
                }

                wordDao.upsertWords(incomingSnapshot.words.map { it.toEntity() })
                wordbookDao.upsertWordbooks(incomingSnapshot.wordbooks.map { it.toEntity() })
                wordbookDao.upsertCrossRefs(incomingSnapshot.crossRefs.map { it.toEntity() })
                memoryDao.upsertMemoryStates(incomingSnapshot.memoryStates.map { it.toEntity() })
                studyRecordDao.insertLearningRecords(incomingSnapshot.learningRecords.map { it.toEntity() })
                studyRecordDao.insertReviewRecords(incomingSnapshot.reviewRecords.map { it.toEntity() })
                collectionDao.upsertFavorites(incomingSnapshot.favorites.map { it.toEntity() })
                collectionDao.upsertMistakes(incomingSnapshot.mistakes.map { it.toEntity() })
                incomingSnapshot.dailyStatistics.forEach { studyRecordDao.upsertDailyStatistics(it.toEntity()) }
                systemMetaDao.upsertUserSettings(incomingSettings.toEntity(System.currentTimeMillis()))

                check(database.verifyIntegrity()) { "恢复后数据库完整性检查未通过，已触发自动回滚" }
            }

            settingsRepository.updateSettings { incomingSettings }
        } catch (t: Throwable) {
            // Restore settings if transaction aborted
            runCatching { settingsRepository.updateSettings { previousSettings } }
            throw t
        }

        return preview.manifest
    }

    private fun WordEntity.toDto() = WordDto(
        id, word, phoneticUk, phoneticUs, partOfSpeech, chineseDefinition, englishDefinition,
        examplesJson, phrasesJson, rootsAndAffixes, inflections, difficulty, tagsJson,
        audioUriUk, audioUriUs, customNote, isCustom, createdAtEpochMs, updatedAtEpochMs
    )
    private fun WordDto.toEntity() = WordEntity(
        id, word, phoneticUk, phoneticUs, partOfSpeech, chineseDefinition, englishDefinition,
        examplesJson, phrasesJson, rootsAndAffixes, inflections, difficulty, tagsJson,
        audioUriUk, audioUriUs, customNote, isCustom, createdAtEpochMs, updatedAtEpochMs
    )

    private fun WordbookEntity.toDto() = WordbookDto(
        id, name, category, description, author, license, isBuiltIn, wordCount, sortOrder, createdAtEpochMs, updatedAtEpochMs
    )
    private fun WordbookDto.toEntity() = WordbookEntity(
        id, name, category, description, author, license, isBuiltIn, wordCount, sortOrder, createdAtEpochMs, updatedAtEpochMs
    )

    private fun CrossRefDto.toEntity() = WordbookWordCrossRef(wordbookId, wordId, chapterName, sortOrder, addedAtEpochMs)

    private fun MemoryStateEntity.toDto() = MemoryStateDto(
        wordId, halfLifeDays, effectiveDifficulty, repetitions, lapses, consecutiveKnown,
        masteryLevel, isMastered, isSuspended, firstLearnedAtEpochMs, lastReviewedAtEpochMs,
        nextReviewAtEpochMs, lastRating, personalFactor, version, updatedAtEpochMs
    )
    private fun MemoryStateDto.toEntity() = MemoryStateEntity(
        wordId, halfLifeDays, effectiveDifficulty, repetitions, lapses, consecutiveKnown,
        masteryLevel, isMastered, isSuspended, firstLearnedAtEpochMs, lastReviewedAtEpochMs,
        nextReviewAtEpochMs, lastRating, personalFactor, version, updatedAtEpochMs
    )

    private fun LearningRecordEntity.toDto() = LearningRecordDto(
        id, wordId, wordbookId, studyDay, studyMode, initialRating, studyDurationMs, learnedAtEpochMs
    )
    private fun LearningRecordDto.toEntity() = LearningRecordEntity(
        id, wordId, wordbookId, studyDay, studyMode, initialRating, studyDurationMs, learnedAtEpochMs
    )

    private fun ReviewRecordEntity.toDto() = ReviewRecordDto(
        id, wordId, studyDay, rating, isFirstInSession, previousHalfLifeDays, newHalfLifeDays,
        previousDifficulty, newDifficulty, predictedRecall, elapsedDays, scheduledIntervalDays,
        recallLatencyMs, studyDurationMs, studyMode, reviewedAtEpochMs, deviceId
    )
    private fun ReviewRecordDto.toEntity() = ReviewRecordEntity(
        id, wordId, studyDay, rating, isFirstInSession, previousHalfLifeDays, newHalfLifeDays,
        previousDifficulty, newDifficulty, predictedRecall, elapsedDays, scheduledIntervalDays,
        recallLatencyMs, studyDurationMs, studyMode, reviewedAtEpochMs, deviceId
    )

    private fun FavoriteWordEntity.toDto() = FavoriteDto(wordId, folderName, note, createdAtEpochMs)
    private fun FavoriteDto.toEntity() = FavoriteWordEntity(wordId, folderName, note, createdAtEpochMs)

    private fun MistakeWordEntity.toDto() = MistakeDto(wordId, totalForgotCount, consecutiveKnownCount, isResolved, lastForgotAtEpochMs, updatedAtEpochMs)
    private fun MistakeDto.toEntity() = MistakeWordEntity(wordId, totalForgotCount, consecutiveKnownCount, isResolved, lastForgotAtEpochMs, updatedAtEpochMs)

    private fun DailyStatisticsEntity.toDto() = DailyStatDto(
        studyDay, newWordsCount, reviewWordsCount, knownCount, vagueCount, forgotCount,
        masteredCount, totalStudyDurationMs, retentionBucketShort, retentionBucketMedium,
        retentionBucketLong, retentionBucketMastered, checkedIn, updatedAtEpochMs
    )
    private fun DailyStatDto.toEntity() = DailyStatisticsEntity(
        studyDay, newWordsCount, reviewWordsCount, knownCount, vagueCount, forgotCount,
        masteredCount, totalStudyDurationMs, retentionBucketShort, retentionBucketMedium,
        retentionBucketLong, retentionBucketMastered, checkedIn, updatedAtEpochMs
    )
}

@Module
@InstallIn(SingletonComponent::class)
abstract class BackupModule {
    @Binds
    @Singleton
    abstract fun bindBackupRepository(impl: BackupRepositoryImpl): BackupRepository
}
