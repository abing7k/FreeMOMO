package com.freemomo.domain.model

import com.freemomo.algorithm.model.ReviewPriority
import com.freemomo.algorithm.model.ReviewRating
import com.freemomo.algorithm.model.ReviewSchedule
import kotlinx.serialization.Serializable

@Serializable
data class WordExample(
    val english: String,
    val chinese: String,
    val highlightWord: String = ""
)

@Serializable
data class WordPhrase(
    val phrase: String,
    val meaning: String
)

@Serializable
data class VocabularyWord(
    val id: String,
    val word: String,
    val phoneticUk: String = "",
    val phoneticUs: String = "",
    val partOfSpeech: String = "",
    val chineseDefinition: String,
    val englishDefinition: String = "",
    val examples: List<WordExample> = emptyList(),
    val phrases: List<WordPhrase> = emptyList(),
    val rootsAndAffixes: String = "",
    val inflections: String = "",
    val difficulty: Int = 5,
    val tags: List<String> = emptyList(),
    val audioUriUk: String = "",
    val audioUriUs: String = "",
    val customNote: String = "",
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

@Serializable
enum class WordbookCategory(val displayName: String, val badgeLetter: String) {
    CET4("大学四级 CET-4", "C4"),
    CET6("大学六级 CET-6", "C6"),
    KAOYAN("考研英语", "KY"),
    IELTS("雅思 IELTS", "IE"),
    TOEFL("托福 TOEFL", "TF"),
    GRE("GRE 核心学术", "GR"),
    GMAT("GMAT 商科词汇", "GM"),
    OXFORD("Oxford 3000", "OX"),
    CUSTOM("自定义词书", "MY")
}

@Serializable
data class WordbookSummary(
    val id: String,
    val name: String,
    val category: WordbookCategory,
    val description: String = "",
    val author: String = "FreeMOMO Open Lexicon",
    val license: String = "MIT / CC-BY-SA",
    val isBuiltIn: Boolean = false,
    val totalWords: Int = 0,
    val learnedWords: Int = 0,
    val masteredWords: Int = 0,
    val unfamiliarWords: Int = 0,
    val dueReviewWords: Int = 0,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
    val pendingSelectedWords: Int = 0,
    val suspendedWords: Int = 0
) {
    val unlearnedWords: Int
        get() = (totalWords - learnedWords).coerceAtLeast(0)

    val selectedWords: Int get() = learnedWords + pendingSelectedWords
    val unselectedWords: Int get() = (totalWords - selectedWords).coerceAtLeast(0)
    val generalWords: Int get() = (learnedWords - masteredWords - unfamiliarWords - suspendedWords).coerceAtLeast(0)

    fun estimatedDaysToFinish(dailyNewWordsGoal: Int): Int {
        if (unlearnedWords == 0) return 0
        return 1 + (unlearnedWords - 1) / dailyNewWordsGoal.coerceAtLeast(1)
    }
}

data class WordChoice(
    val wordId: String,
    val word: String,
    val definition: String,
    val chapter: String,
    val isSelected: Boolean,
    val isLearned: Boolean,
    val isMastered: Boolean,
    val isSuspended: Boolean,
    val isMistake: Boolean,
    val dueAt: Long?
)

@Serializable
enum class StudyMode(val label: String) {
    EN_TO_ZH("英中"),
    ZH_TO_EN("中英"),
    LISTENING("听音")
}

@Serializable
enum class AppThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("日间"),
    DARK("夜间")
}

val ReviewRating.studyButtonLabel: String
    get() = when (this) {
        ReviewRating.KNOWN -> "认识"
        ReviewRating.VAGUE -> "模糊"
        ReviewRating.FORGOT -> "忘记"
    }

@Serializable
data class UserLearningSettings(
    val activeWordbookId: String = "wb_cet4_core",
    val dailyNewWordsGoal: Int = 30,
    val maxDailyReviews: Int = 500,
    val unlimitedDailyReviews: Boolean = true,
    val newToReviewRatio: Double = 0.35,
    val reviewPriority: ReviewPriority = ReviewPriority.LOWEST_RECALL_FIRST,
    val studyMode: StudyMode = StudyMode.EN_TO_ZH,
    val preferUsPronunciation: Boolean = true,
    val autoPlayAudio: Boolean = true,
    val showBilingualExamples: Boolean = true,
    val dayRolloverHour: Int = 4,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val personalMemoryFactor: Double = 1.0,
    val targetRetention: Double = 0.86,
    val combinedDailyGoal: Boolean = false,
    val showReviewIntervals: Boolean = true,
    val allowVagueCompletion: Boolean = false,
    val speechRate: Float = 1f,
    val audioBeforeCount: Int = -1,
    val audioAfterCount: Int = 0,
    val sentenceAudio: Boolean = true,
    val wordAutoPlayOverride: Boolean? = null,
    val autoPlayExampleAudio: Boolean = false,
    val malePronunciation: Boolean = false,
    val googleOnlinePronunciation: Boolean = false,
    val reviewButtonOrder: List<ReviewRating> = ReviewRating.entries,
    val randomAutoSelection: Boolean = false,
    val updatedAtEpochMs: Long = 0L
) {
    val orderedReviewButtons: List<ReviewRating>
        get() = (reviewButtonOrder + ReviewRating.entries).distinct()

    val beforeAnswerRepeats: Int
        get() = if (audioBeforeCount < 0) if (autoPlayAudio) 1 else 0 else audioBeforeCount.coerceIn(0, 3)

    val wordAutoPlayEnabled: Boolean
        get() = wordAutoPlayOverride ?: (beforeAnswerRepeats > 0 || audioAfterCount > 0)

    val automaticWordBeforeRepeats: Int
        get() = when {
            !wordAutoPlayEnabled -> 0
            audioAfterCount <= 0 -> beforeAnswerRepeats.coerceAtLeast(1)
            else -> beforeAnswerRepeats
        }

    val automaticWordAfterRepeats: Int
        get() = if (wordAutoPlayEnabled) audioAfterCount.coerceIn(0, 3) else 0

    fun estimatedNewWordsPerDay(averageNewWords: Double, due: Int): Int =
        if (combinedDailyGoal && averageNewWords >= 1.0) {
            minOf(dailyNewWordsGoal.coerceAtLeast(0), averageNewWords.toInt())
        } else {
            unfilledNewWordSlots(studiedNew = 0, reviewed = 0, due = due, pending = 0)
        }

    fun unfilledNewWordSlots(studiedNew: Int, reviewed: Int, due: Int, pending: Int): Int {
        val reviewLoad = if (combinedDailyGoal) reviewed.toLong() + due else 0L
        return (dailyNewWordsGoal.toLong() - studiedNew - pending - reviewLoad).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
    }
}

data class WordMemorySnapshot(
    val word: VocabularyWord,
    val halfLifeDays: Double,
    val effectiveDifficulty: Int,
    val repetitions: Int,
    val lapses: Int,
    val masteryLevel: Int,
    val isMastered: Boolean,
    val isSuspended: Boolean,
    val isFavorite: Boolean,
    val isInMistakeBook: Boolean,
    val recallProbability: Double,
    val firstLearnedAtEpochMs: Long?,
    val lastReviewedAtEpochMs: Long?,
    val nextReviewAtEpochMs: Long?,
    val lastRating: ReviewRating?
)

data class StudySessionCard(
    val snapshot: WordMemorySnapshot,
    val isNewWord: Boolean,
    val intraSessionAttempts: Int = 0,
    val firstSessionRating: ReviewRating? = null,
    val ratingPreviews: Map<ReviewRating, ReviewSchedule>
)

data class TodayDashboardOverview(
    val studyDay: String,
    val activeWordbook: WordbookSummary?,
    val dueReviewsCount: Int,
    val remainingNewWordsToday: Int,
    val studiedNewToday: Int,
    val reviewedToday: Int,
    val knownToday: Int,
    val vagueToday: Int,
    val forgotToday: Int,
    val masteredToday: Int,
    val studyDurationTodayMs: Long,
    val currentStreakDays: Int,
    val maxStreakDays: Int,
    val totalCheckInDays: Int,
    val totalPlannedWords: Int,
    val totalCumulativeStudyMs: Long,
    val avgDailyNewWords: Double,
    val avgDailyReviews: Double,
    val favoritesCount: Int,
    val mistakeWordsCount: Int,
    val newWordsToSelect: Int = 0
)

@Serializable
data class DailyStatPoint(
    val studyDay: String,
    val label: String,
    val isToday: Boolean,
    val isFuture: Boolean,
    val newWordsCount: Int,
    val reviewWordsCount: Int,
    val knownCount: Int,
    val vagueCount: Int,
    val forgotCount: Int,
    val masteredCount: Int,
    val scheduledFutureDueCount: Int,
    val studyDurationMs: Long
)

data class PersistenceDistribution(
    val unlearnedCount: Int,
    val shortTermCount: Int,   // h < 3 days
    val mediumTermCount: Int,  // 3 <= h < 21 days
    val longTermCount: Int,    // 21 <= h < 180 days
    val masteredCount: Int     // isMastered or h >= 180 days
)

data class StatisticsBundle(
    val userForgettingCurve: List<Double>,
    val ebbinghausCurve: List<Double>,
    val dailyTimeline: List<DailyStatPoint>,
    val persistenceDistribution: PersistenceDistribution,
    val personalMemoryFactor: Double,
    val totalReviewsLogged: Int
)

@Serializable
enum class WordbookImportFormat {
    CSV,
    JSON,
    TXT,
    ZIP,
    CUSTOM_FREEMOMO
}

@Serializable
enum class DuplicateStrategy(val label: String) {
    MERGE_MISSING_FIELDS("合并补全缺失字段（保留学习进度）"),
    UPDATE_DEFINITIONS("更新释义例句（保留学习进度）"),
    SKIP_EXISTING("跳过已存在单词")
}

@Serializable
data class FieldMappingConfig(
    val wordColumn: String = "word",
    val chineseColumn: String = "translation",
    val englishDefColumn: String = "definition",
    val phoneticUkColumn: String = "phonetic_uk",
    val phoneticUsColumn: String = "phonetic",
    val posColumn: String = "pos",
    val exampleEnColumn: String = "example_en",
    val exampleZhColumn: String = "example_zh",
    val rootsColumn: String = "roots",
    val difficultyColumn: String = "difficulty",
    val tagsColumn: String = "tags"
)

data class WordbookImportPreview(
    val detectedFormat: WordbookImportFormat,
    val detectedCharset: String,
    val suggestedBookName: String,
    val headers: List<String>,
    val validWords: List<VocabularyWord>,
    val duplicateWordsCount: Int,
    val invalidRows: List<String>,
    val chaptersBySpelling: Map<String, String> = emptyMap()
)

@Serializable
enum class ExportScope(val label: String) {
    ALL_WORDBOOKS("全部词书"),
    SINGLE_WORDBOOK("单独词书"),
    CUSTOM_WORDS("自定义单词"),
    MISTAKE_BOOK("生词本"),
    FAVORITES("收藏夹"),
    MASTERED_WORDS("已掌握单词")
}

@Serializable
data class BackupManifest(
    val backupFormatVersion: Int = 1,
    val appName: String = "FreeMOMO",
    val appVersion: String = "1.0.0",
    val databaseSchemaVersion: Int = 2,
    val createdAtEpochMs: Long,
    val deviceId: String,
    val wordCount: Int,
    val wordbookCount: Int,
    val memoryStateCount: Int,
    val learningRecordCount: Int,
    val reviewRecordCount: Int,
    val favoriteCount: Int,
    val mistakeCount: Int,
    val note: String = ""
)

@Serializable
data class BackupChecksumManifest(
    val algorithm: String = "SHA-256",
    val files: Map<String, FileDigestRecord>
)

@Serializable
data class FileDigestRecord(
    val sizeBytes: Long,
    val sha256: String
)

data class RestorePreviewInfo(
    val manifest: BackupManifest,
    val checksumVerified: Boolean,
    val archiveSizeBytes: Long,
    val warnings: List<String> = emptyList()
)

@Serializable
data class WebDavConfig(
    val enabled: Boolean = false,
    val serverUrl: String = "",
    val username: String = "",
    val remoteDirectory: String = "/FreeMOMO_Sync",
    val autoSyncEnabled: Boolean = false,
    val syncIntervalMinutes: Int = 60,
    val lastSyncedAtEpochMs: Long = 0L,
    val lastSyncedLogicalClock: Long = 0L,
    val lastSyncStatus: String = "尚未同步"
)

data class SyncExecutionResult(
    val success: Boolean,
    val uploadedEvents: Int,
    val downloadedEvents: Int,
    val resolvedConflicts: Int,
    val message: String,
    val syncedAtEpochMs: Long
)
