package com.freemomo.domain.repository

import com.freemomo.algorithm.model.ReviewRating
import com.freemomo.domain.model.BackupManifest
import com.freemomo.domain.model.DuplicateStrategy
import com.freemomo.domain.model.ExportScope
import com.freemomo.domain.model.FieldMappingConfig
import com.freemomo.domain.model.RestorePreviewInfo
import com.freemomo.domain.model.StatisticsBundle
import com.freemomo.domain.model.StudySessionCard
import com.freemomo.domain.model.SyncExecutionResult
import com.freemomo.domain.model.TodayDashboardOverview
import com.freemomo.domain.model.UserLearningSettings
import com.freemomo.domain.model.VocabularyWord
import com.freemomo.domain.model.WebDavConfig
import com.freemomo.domain.model.WordMemorySnapshot
import com.freemomo.domain.model.WordChoice
import com.freemomo.domain.model.WordbookCategory
import com.freemomo.domain.model.WordbookImportFormat
import com.freemomo.domain.model.WordbookImportPreview
import com.freemomo.domain.model.WordbookSummary
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.time.Instant

interface SettingsRepository {
    val settingsFlow: Flow<UserLearningSettings>
    suspend fun getSettings(): UserLearningSettings
    suspend fun updateSettings(transform: (UserLearningSettings) -> UserLearningSettings)
    suspend fun getDeviceId(): String
}

interface WordbookRepository {
    fun observeWordbooks(): Flow<List<WordbookSummary>>
    fun observeWordChoices(bookId: String?): Flow<List<WordChoice>>
    suspend fun selectNewWords(bookId: String, wordIds: Set<String>): Int
    suspend fun autoSelectNewWords(bookId: String, now: Instant = Instant.now(), random: Boolean? = null): Int
    suspend fun deselectNewWord(wordId: String)
    fun observeFavorites(): Flow<List<WordMemorySnapshot>>
    fun observeMistakeWords(): Flow<List<WordMemorySnapshot>>
    fun observeMasteredWords(): Flow<List<WordMemorySnapshot>>
    suspend fun ensureBuiltInWordbooksSeeded()
    suspend fun searchWords(query: String, limit: Int = 80): List<WordMemorySnapshot>
    suspend fun getWordsInBook(wordbookId: String): List<WordMemorySnapshot>
    suspend fun getWordDetail(wordId: String): WordMemorySnapshot?
    suspend fun saveCustomWord(word: VocabularyWord, targetWordbookId: String?)
    suspend fun updateWordCustomNote(wordId: String, customNote: String)
    suspend fun createCustomWordbook(name: String, description: String, category: WordbookCategory = WordbookCategory.CUSTOM): String
    suspend fun deleteWordbookPreservingHistory(wordbookId: String)
    suspend fun toggleFavorite(wordId: String, note: String = ""): Boolean
    suspend fun removeFromMistakeBook(wordId: String)

    suspend fun previewImport(
        fileName: String,
        rawBytes: ByteArray,
        mapping: FieldMappingConfig = FieldMappingConfig()
    ): WordbookImportPreview

    suspend fun commitImport(
        bookName: String,
        category: WordbookCategory,
        preview: WordbookImportPreview,
        duplicateStrategy: DuplicateStrategy
    ): WordbookSummary

    suspend fun exportWords(
        scope: ExportScope,
        format: WordbookImportFormat,
        wordbookId: String? = null
    ): ByteArray
}

interface StudyRepository {
    fun observeTodayDashboard(): Flow<TodayDashboardOverview>
    fun observePendingNewWordIds(wordbookId: String? = null): Flow<List<String>>
    suspend fun buildPendingNewWordCards(wordIds: Set<String>, wordbookId: String? = null): List<StudySessionCard>
    suspend fun buildWordbookRelearningQueue(wordbookId: String, random: Boolean): List<StudySessionCard>
    suspend fun getStudiedWordIds(
        wordbookId: String?,
        includeNewWords: Boolean,
        includeReviews: Boolean,
        now: Instant
    ): Set<String>

    suspend fun buildStudySessionQueue(
        includeNewWords: Boolean = true,
        includeDueReviews: Boolean = true,
        mistakeBookOnly: Boolean = false,
        now: Instant = Instant.now(),
        wordbookId: String? = null
    ): List<StudySessionCard>

    suspend fun submitCardFeedback(
        card: StudySessionCard,
        rating: ReviewRating,
        recallLatencyMs: Long,
        studyDurationMs: Long,
        reviewedAt: Instant = Instant.now()
    ): StudySessionCard?

    suspend fun markWordMastered(
        wordId: String,
        isMastered: Boolean,
        studyDurationMs: Long = 0L,
        now: Instant = Instant.now()
    )

    fun observeReviewCount(): Flow<Int>

    suspend fun getReviewHistoryForWord(wordId: String): List<WordReviewLogItem>
}

data class WordReviewLogItem(
    val id: String,
    val rating: ReviewRating,
    val reviewedAtEpochMs: Long,
    val scheduledIntervalDays: Int,
    val halfLifeAfterDays: Double,
    val predictedRecall: Double,
    val isFirstInSession: Boolean
)

interface StatisticsRepository {
    fun observeStatistics(): Flow<StatisticsBundle>
    suspend fun computeStatistics(now: Instant = Instant.now()): StatisticsBundle
}

interface BackupRepository {
    fun observeBackupHistory(): Flow<List<BackupManifestRecord>>
    suspend fun createFullBackupZip(destinationFile: File, note: String = ""): BackupManifest
    suspend fun inspectBackupZip(backupZipFile: File): RestorePreviewInfo
    suspend fun restoreFromBackupZip(backupZipFile: File): BackupManifest
}

data class BackupManifestRecord(
    val id: String,
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long,
    val sha256Checksum: String,
    val wordCount: Int,
    val wordbookCount: Int,
    val reviewRecordCount: Int,
    val createdAtEpochMs: Long,
    val note: String
)

interface SyncRepository {
    val webDavConfigFlow: Flow<WebDavConfig>
    suspend fun getWebDavConfig(): WebDavConfig
    suspend fun saveWebDavConfig(config: WebDavConfig, passwordPlaintext: String?)
    suspend fun getStoredPassword(): String
    suspend fun testConnection(config: WebDavConfig, passwordPlaintext: String): Result<String>
    suspend fun syncNow(): SyncExecutionResult
}
