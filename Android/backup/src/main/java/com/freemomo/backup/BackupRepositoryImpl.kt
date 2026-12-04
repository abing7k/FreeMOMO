package com.freemomo.backup

import android.content.Context
import androidx.room.withTransaction
import com.freemomo.core.io.HashAndEncodingUtils
import com.freemomo.data.mapper.EntityMappers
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
import com.freemomo.database.entity.DailyReinforcementEntity
import com.freemomo.database.entity.FavoriteWordEntity
import com.freemomo.database.entity.LearningRecordEntity
import com.freemomo.database.entity.MemoryStateEntity
import com.freemomo.database.entity.MistakeWordEntity
import com.freemomo.database.entity.ReviewRecordEntity
import com.freemomo.database.entity.SelectedWordEntity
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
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
    val dailyStatistics: List<DailyStatDto>,
    val selectedWordIds: List<String> = emptyList(),
    val dailyReinforcements: List<DailyReinforcementDto> = emptyList()
)

@Serializable
internal data class DailyReinforcementDto(
    val wordId: String,
    val studyDay: String,
    val wordbookId: String,
    val firstRating: String,
    val isNewWord: Boolean,
    val repeatCount: Int,
    val delayCards: Int,
    val knownPreview: String,
    val vaguePreview: String,
    val forgotPreview: String,
    val firstResponseAtEpochMs: Long,
    val isComplete: Boolean,
    val updatedAtEpochMs: Long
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

    private val backupLock = Mutex()

    override suspend fun createFullBackupZip(destinationFile: File, note: String): BackupManifest =
        withContext(Dispatchers.IO) { backupLock.withLock { writeBackupZip(destinationFile, note) } }

    private suspend fun writeBackupZip(destinationFile: File, note: String): BackupManifest {
        destinationFile.parentFile?.mkdirs()
        val now = System.currentTimeMillis()
        val deviceId = settingsRepository.getDeviceId()
        val (snapshot, settings) = database.withTransaction {
            FullDatabaseSnapshot(
                words = wordDao.getAllWords().map { it.toDto() },
                wordbooks = wordbookDao.getAllWordbooks().map { it.toDto() },
                crossRefs = wordbookDao.getAllCrossRefs().map {
                    CrossRefDto(it.wordbookId, it.wordId, it.chapterName, it.sortOrder, it.addedAtEpochMs)
                },
                memoryStates = memoryDao.getAllMemoryStates().map { it.toDto() },
                learningRecords = studyRecordDao.getAllLearningRecords().map { it.toDto() },
                reviewRecords = studyRecordDao.getAllReviewRecords().map { it.toDto() },
                favorites = collectionDao.getAllFavorites().map { it.toDto() },
                mistakes = collectionDao.getAllMistakes().map { it.toDto() },
                dailyStatistics = studyRecordDao.getAllDailyStatistics().map { it.toDto() },
                selectedWordIds = wordbookDao.getSelections().map { it.wordId },
                dailyReinforcements = database.dailyReinforcementDao().getAll().map { it.toDto() }
            ) to settingsRepository.getSettings()
        }

        val manifest = BackupManifest(
            backupFormatVersion = 2,
            appName = "FreeMOMO",
            appVersion = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty(),
            databaseSchemaVersion = 8,
            createdAtEpochMs = now,
            deviceId = deviceId,
            wordCount = snapshot.words.size,
            wordbookCount = snapshot.wordbooks.size,
            memoryStateCount = snapshot.memoryStates.size,
            learningRecordCount = snapshot.learningRecords.size,
            reviewRecordCount = snapshot.reviewRecords.size,
            favoriteCount = snapshot.favorites.size,
            mistakeCount = snapshot.mistakes.count { !it.isResolved },
            note = note
        )

        val manifestBytes = EntityMappers.prettyJson.encodeToString(manifest).toByteArray(Charsets.UTF_8)
        val snapshotBytes = EntityMappers.json.encodeToString(snapshot).toByteArray(Charsets.UTF_8)
        val customBooksBytes = EntityMappers.prettyJson.encodeToString(
            snapshot.wordbooks.filter { !it.isBuiltIn }
        ).toByteArray(Charsets.UTF_8)
        val settingsBytes = EntityMappers.prettyJson.encodeToString(settings).toByteArray(Charsets.UTF_8)
        val mediaReadmeBytes = "FreeMOMO local media container\n".toByteArray(Charsets.UTF_8)

        val payloadMap = linkedMapOf(
            ENTRY_MANIFEST to manifestBytes,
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

        val tmpZip = Files.createTempFile(destinationFile.absoluteFile.parentFile!!.toPath(), ".freemomo-", ".tmp")
        try {
            FileOutputStream(tmpZip.toFile()).use { stream ->
                ZipOutputStream(stream).use { zip ->
                    (payloadMap + (ENTRY_CHECKSUM to checksumBytes)).forEach { (name, bytes) ->
                        zip.putNextEntry(ZipEntry(name))
                        zip.write(bytes)
                        zip.closeEntry()
                    }
                    zip.finish()
                    stream.fd.sync()
                }
            }
            Files.move(tmpZip, destinationFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(tmpZip)
        }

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

    override suspend fun inspectBackupZip(backupZipFile: File): RestorePreviewInfo =
        withContext(Dispatchers.IO) { readVerifiedBackup(backupZipFile).first }

    private fun readVerifiedBackup(backupZipFile: File): Pair<RestorePreviewInfo, Pair<FullDatabaseSnapshot, UserLearningSettings>> {
        require(backupZipFile.exists() && backupZipFile.isFile) { "备份文件不存在: ${backupZipFile.name}" }
        ZipFile(backupZipFile).use { zf ->
            fun readEntry(name: String, limit: Long): ByteArray {
                val entry = zf.getEntry(name) ?: throw IllegalArgumentException("备份包缺少 $name")
                return zf.getInputStream(entry).use { HashAndEncodingUtils.readAllBytesBounded(it, limit) }
            }

            val checksumText = readEntry(ENTRY_CHECKSUM, 64 * 1024L).decodeToString()
            val checksum = EntityMappers.json.decodeFromString<BackupChecksumManifest>(checksumText)
            require(checksum.algorithm == "SHA-256") { "无法识别备份校验算法" }
            val required = setOf(ENTRY_MANIFEST, ENTRY_SNAPSHOT_JSON, ENTRY_SETTINGS)
            require(checksum.files.keys.containsAll(required)) { "校验清单缺少必需数据" }
            val payload = mutableMapOf<String, ByteArray>()
            var totalSize = 0L
            checksum.files.forEach { (entryPath, expected) ->
                val limit = if (entryPath == ENTRY_SNAPSHOT_JSON || entryPath == ENTRY_SQLITE) 192L * 1024 * 1024 else 32L * 1024 * 1024
                require(expected.sizeBytes in 0..limit) { "备份条目大小超限" }
                totalSize += expected.sizeBytes
                require(totalSize <= 256L * 1024 * 1024) { "备份解压后大小超限" }
                val bytes = readEntry(entryPath, expected.sizeBytes + 1)
                if (bytes.size.toLong() != expected.sizeBytes ||
                    !HashAndEncodingUtils.sha256Hex(bytes).equals(expected.sha256, ignoreCase = true)) {
                    throw SecurityException("备份校验失败：$entryPath 摘要不匹配")
                }
                if (entryPath in required) payload[entryPath] = bytes
            }
            val manifest = EntityMappers.json.decodeFromString<BackupManifest>(payload.getValue(ENTRY_MANIFEST).decodeToString())
            require(manifest.backupFormatVersion in 1..2 && manifest.databaseSchemaVersion in 1..8) {
                "备份版本不受支持，请使用兼容的客户端"
            }
            val snapshot = EntityMappers.json.decodeFromString<FullDatabaseSnapshot>(payload.getValue(ENTRY_SNAPSHOT_JSON).decodeToString())
            val settings = EntityMappers.json.decodeFromString<UserLearningSettings>(payload.getValue(ENTRY_SETTINGS).decodeToString())
            require(
                snapshot.words.size == manifest.wordCount && snapshot.wordbooks.size == manifest.wordbookCount &&
                    snapshot.memoryStates.size == manifest.memoryStateCount && snapshot.learningRecords.size == manifest.learningRecordCount &&
                    snapshot.reviewRecords.size == manifest.reviewRecordCount && snapshot.favorites.size == manifest.favoriteCount
            ) { "备份数据数量与清单不一致" }
            val warnings = buildList {
                if (manifest.wordCount == 0) add("该备份包中不包含任何单词记录")
                if (manifest.backupFormatVersion == 1) add("旧版备份没有独立的待新学选词记录")
            }

            return RestorePreviewInfo(
                manifest = manifest,
                checksumVerified = true,
                archiveSizeBytes = backupZipFile.length(),
                warnings = warnings
            ) to (snapshot to settings)
        }
    }

    override suspend fun restoreFromBackupZip(backupZipFile: File): BackupManifest =
        withContext(Dispatchers.IO) {
            backupLock.withLock {
                val (preview, incoming) = readVerifiedBackup(backupZipFile)
                val (snapshot, settings) = incoming
                val recovery = File(context.filesDir, "backups/FreeMOMO_PreRestore_${UUID.randomUUID()}.zip")
                database.withTransaction {
                    writeBackupZip(recovery, "恢复前自动备份")
                    val sql = database.openHelper.writableDatabase
                    listOf(
                        "wordbook_words", "wordbooks", "selected_words", "memory_states", "learning_records",
                        "review_records", "favorite_words", "mistake_words", "daily_statistics",
                        "daily_reinforcements", "words"
                    ).forEach { sql.execSQL("DELETE FROM `$it`") }
                    wordDao.upsertWords(snapshot.words.map { it.toEntity() })
                    check(wordDao.countWords() == snapshot.words.size) { "备份包含重复词条" }
                    wordbookDao.upsertWordbooks(snapshot.wordbooks.map { it.toEntity() })
                    wordbookDao.upsertCrossRefs(snapshot.crossRefs.map { it.toEntity() })
                    wordbookDao.addSelections(snapshot.selectedWordIds.map(::SelectedWordEntity))
                    memoryDao.upsertMemoryStates(snapshot.memoryStates.map { it.toEntity() })
                    studyRecordDao.insertLearningRecords(snapshot.learningRecords.map { it.toEntity() })
                    studyRecordDao.insertReviewRecords(snapshot.reviewRecords.map { it.toEntity() })
                    collectionDao.upsertFavorites(snapshot.favorites.map { it.toEntity() })
                    collectionDao.upsertMistakes(snapshot.mistakes.map { it.toEntity() })
                    snapshot.dailyStatistics.forEach { studyRecordDao.upsertDailyStatistics(it.toEntity()) }
                    database.dailyReinforcementDao().upsertAll(snapshot.dailyReinforcements.map { it.toEntity() })
                    systemMetaDao.upsertUserSettings(settings.toEntity(System.currentTimeMillis()))
                    check(database.verifyIntegrity()) { "数据库完整性检查未通过，恢复已回滚" }
                }
                preview.manifest
            }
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

    private fun DailyReinforcementEntity.toDto() = DailyReinforcementDto(
        wordId, studyDay, wordbookId, firstRating, isNewWord, repeatCount, delayCards,
        knownPreview, vaguePreview, forgotPreview, firstResponseAtEpochMs, isComplete, updatedAtEpochMs
    )

    private fun DailyReinforcementDto.toEntity() = DailyReinforcementEntity(
        wordId, studyDay, wordbookId, firstRating, isNewWord, repeatCount, delayCards,
        knownPreview, vaguePreview, forgotPreview, firstResponseAtEpochMs, isComplete, updatedAtEpochMs
    )
}

@Module
@InstallIn(SingletonComponent::class)
abstract class BackupModule {
    @Binds
    @Singleton
    abstract fun bindBackupRepository(impl: BackupRepositoryImpl): BackupRepository
}
