package com.freemomo.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "words",
    indices = [
        Index(value = ["word"], unique = true),
        Index(value = ["difficulty"])
    ]
)
data class WordEntity(
    @PrimaryKey val id: String,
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

@Entity(
    tableName = "wordbooks",
    indices = [Index(value = ["category"]), Index(value = ["sortOrder"])]
)
data class WordbookEntity(
    @PrimaryKey val id: String,
    val name: String,
    val category: String,
    val description: String = "",
    val author: String = "FreeMOMO Open Lexicon",
    val license: String = "MIT",
    val isBuiltIn: Boolean = false,
    val wordCount: Int = 0,
    val sortOrder: Int = 0,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "wordbook_words",
    primaryKeys = ["wordbookId", "wordId"],
    indices = [
        Index(value = ["wordbookId", "sortOrder"]),
        Index(value = ["wordId"])
    ]
)
data class WordbookWordCrossRef(
    val wordbookId: String,
    val wordId: String,
    val chapterName: String = "默认章节",
    val sortOrder: Double = 0.0,
    val addedAtEpochMs: Long
)

@Entity(
    tableName = "memory_states",
    indices = [
        Index(value = ["nextReviewAtEpochMs"]),
        Index(value = ["isMastered", "isSuspended"])
    ]
)
data class MemoryStateEntity(
    @PrimaryKey val wordId: String,
    val halfLifeDays: Double,
    val effectiveDifficulty: Int,
    val repetitions: Int = 0,
    val lapses: Int = 0,
    val consecutiveKnown: Int = 0,
    val masteryLevel: Int = 0,
    val isMastered: Boolean = false,
    val isSuspended: Boolean = false,
    val firstLearnedAtEpochMs: Long? = null,
    val lastReviewedAtEpochMs: Long? = null,
    val nextReviewAtEpochMs: Long? = null,
    val lastRating: String? = null,
    val personalFactor: Double = 1.0,
    val version: Long = 1L,
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "learning_records",
    indices = [
        Index(value = ["wordId"]),
        Index(value = ["studyDay"])
    ]
)
data class LearningRecordEntity(
    @PrimaryKey val id: String,
    val wordId: String,
    val wordbookId: String,
    val studyDay: String,
    val studyMode: String,
    val initialRating: String,
    val studyDurationMs: Long,
    val learnedAtEpochMs: Long
)

@Entity(
    tableName = "review_records",
    indices = [
        Index(value = ["wordId", "reviewedAtEpochMs"]),
        Index(value = ["studyDay"])
    ]
)
data class ReviewRecordEntity(
    @PrimaryKey val id: String,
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

@Entity(tableName = "favorite_words")
data class FavoriteWordEntity(
    @PrimaryKey val wordId: String,
    val folderName: String = "默认收藏夹",
    val note: String = "",
    val createdAtEpochMs: Long
)

@Entity(
    tableName = "mistake_words",
    indices = [Index(value = ["isResolved", "lastForgotAtEpochMs"])]
)
data class MistakeWordEntity(
    @PrimaryKey val wordId: String,
    val totalForgotCount: Int = 1,
    val consecutiveKnownCount: Int = 0,
    val isResolved: Boolean = false,
    val lastForgotAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

@Entity(tableName = "daily_statistics")
data class DailyStatisticsEntity(
    @PrimaryKey val studyDay: String,
    val newWordsCount: Int = 0,
    val reviewWordsCount: Int = 0,
    val knownCount: Int = 0,
    val vagueCount: Int = 0,
    val forgotCount: Int = 0,
    val masteredCount: Int = 0,
    val totalStudyDurationMs: Long = 0L,
    val retentionBucketShort: Int = 0,
    val retentionBucketMedium: Int = 0,
    val retentionBucketLong: Int = 0,
    val retentionBucketMastered: Int = 0,
    val checkedIn: Boolean = false,
    val updatedAtEpochMs: Long
)

@Entity(tableName = "user_settings")
data class UserSettingsEntity(
    @PrimaryKey val singletonId: Int = 1,
    val activeWordbookId: String = "wb_cet4_core",
    val dailyNewWordsGoal: Int = 30,
    val maxDailyReviews: Int = 500,
    val unlimitedDailyReviews: Boolean = true,
    val newToReviewRatio: Double = 0.35,
    val reviewPriority: String = "LOWEST_RECALL_FIRST",
    val studyMode: String = "EN_TO_ZH",
    val preferUsPronunciation: Boolean = true,
    val autoPlayAudio: Boolean = true,
    val showBilingualExamples: Boolean = true,
    val dayRolloverHour: Int = 4,
    val themeMode: String = "SYSTEM",
    val personalMemoryFactor: Double = 1.0,
    val targetRetention: Double = 0.86,
    @androidx.room.ColumnInfo(defaultValue = "0") val combinedDailyGoal: Boolean = false,
    @androidx.room.ColumnInfo(defaultValue = "1") val showReviewIntervals: Boolean = true,
    @androidx.room.ColumnInfo(defaultValue = "0") val allowVagueCompletion: Boolean = false,
    @androidx.room.ColumnInfo(defaultValue = "1.0") val speechRate: Float = 1f,
    @androidx.room.ColumnInfo(defaultValue = "-1") val audioBeforeCount: Int = -1,
    @androidx.room.ColumnInfo(defaultValue = "0") val audioAfterCount: Int = 0,
    @androidx.room.ColumnInfo(defaultValue = "1") val sentenceAudio: Boolean = true,
    val wordAutoPlayOverride: Boolean? = null,
    @androidx.room.ColumnInfo(defaultValue = "0") val autoPlayExampleAudio: Boolean = false,
    @androidx.room.ColumnInfo(defaultValue = "0") val malePronunciation: Boolean = false,
    @androidx.room.ColumnInfo(defaultValue = "0") val googleOnlinePronunciation: Boolean = false,
    @androidx.room.ColumnInfo(defaultValue = "'KNOWN,VAGUE,FORGOT'") val reviewButtonOrder: String = "KNOWN,VAGUE,FORGOT",
    @androidx.room.ColumnInfo(defaultValue = "0") val randomAutoSelection: Boolean = false,
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "backup_metadata",
    indices = [Index(value = ["createdAtEpochMs"])]
)
data class BackupMetadataEntity(
    @PrimaryKey val id: String,
    val schemaVersion: Int,
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long,
    val sha256Checksum: String,
    val wordCount: Int,
    val wordbookCount: Int,
    val reviewRecordCount: Int,
    val createdAtEpochMs: Long,
    val note: String = ""
)

@Entity(
    tableName = "sync_change_logs",
    indices = [Index(value = ["synced", "logicalClock"])]
)
data class SyncChangeLogEntity(
    @PrimaryKey val eventId: String,
    val logicalClock: Long,
    val entityType: String,
    val entityId: String,
    val operation: String,
    val payloadJson: String,
    val deviceId: String,
    val synced: Boolean = false,
    val createdAtEpochMs: Long
)

@Entity(tableName = "selected_words")
data class SelectedWordEntity(@PrimaryKey val wordId: String)


@Entity(
    tableName = "daily_reinforcements",
    primaryKeys = ["wordId", "studyDay"],
    indices = [Index(value = ["studyDay", "isComplete", "updatedAtEpochMs"])]
)
data class DailyReinforcementEntity(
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
    val isComplete: Boolean = false,
    val updatedAtEpochMs: Long
)
