package com.freemomo.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.Update
import com.freemomo.database.entity.BackupMetadataEntity
import com.freemomo.database.entity.DailyStatisticsEntity
import com.freemomo.database.entity.DailyReinforcementEntity
import com.freemomo.database.entity.FavoriteWordEntity
import com.freemomo.database.entity.LearningRecordEntity
import com.freemomo.database.entity.MemoryStateEntity
import com.freemomo.database.entity.MistakeWordEntity
import com.freemomo.database.entity.ReviewRecordEntity
import com.freemomo.database.entity.SelectedWordEntity
import com.freemomo.database.entity.SyncChangeLogEntity
import com.freemomo.database.entity.UserSettingsEntity
import com.freemomo.database.entity.WordEntity
import com.freemomo.database.entity.WordbookEntity
import com.freemomo.database.entity.WordbookWordCrossRef
import kotlinx.coroutines.flow.Flow

@Dao
interface WordDao {
    @Upsert
    suspend fun upsertWords(words: List<WordEntity>)

    @Upsert
    suspend fun upsertWord(word: WordEntity)

    @Query("SELECT * FROM words WHERE id = :wordId LIMIT 1")
    suspend fun getWordById(wordId: String): WordEntity?

    @Query("SELECT * FROM words WHERE id IN (:ids)")
    suspend fun getWordsByIds(ids: List<String>): List<WordEntity>

    @Query("SELECT * FROM words WHERE LOWER(word) = LOWER(:spelling) LIMIT 1")
    suspend fun getWordBySpelling(spelling: String): WordEntity?

    @Query("SELECT * FROM words WHERE LOWER(word) IN (:spellings)")
    suspend fun getWordsBySpellings(spellings: List<String>): List<WordEntity>

    @Query("SELECT * FROM words")
    suspend fun getAllWords(): List<WordEntity>

    @Query("SELECT * FROM words WHERE isCustom = 1 ORDER BY updatedAtEpochMs DESC")
    suspend fun getCustomWords(): List<WordEntity>

    @Query("SELECT COUNT(*) FROM words")
    suspend fun countWords(): Int

    @Query(
        """
        SELECT * FROM words
        WHERE word LIKE '%' || :query || '%'
           OR chineseDefinition LIKE '%' || :query || '%'
           OR englishDefinition LIKE '%' || :query || '%'
        ORDER BY
            CASE WHEN LOWER(word) = LOWER(:query) THEN 0
                 WHEN LOWER(word) LIKE LOWER(:query) || '%' THEN 1
                 ELSE 2 END,
            difficulty ASC,
            word ASC
        LIMIT :limit
        """
    )
    suspend fun searchWords(query: String, limit: Int = 80): List<WordEntity>

    @Query("UPDATE words SET customNote = :note, updatedAtEpochMs = :updatedAt WHERE id = :wordId")
    suspend fun updateCustomNote(wordId: String, note: String, updatedAt: Long)
}

data class WordbookProgressRow(
    @androidx.room.Embedded val book: WordbookEntity,
    val total: Int,
    val learned: Int,
    val pending: Int,
    val mastered: Int,
    val unfamiliar: Int,
    val suspended: Int,
    val due: Int
)

data class WordChoiceRow(
    val wordId: String,
    val word: String,
    val chineseDefinition: String,
    val chapter: String,
    val isSelected: Boolean,
    val isLearned: Boolean,
    val isMastered: Boolean,
    val isSuspended: Boolean,
    val isMistake: Boolean,
    val dueAt: Long?
)

private const val PENDING_WORDS = """
    FROM selected_words s JOIN words w ON s.wordId = w.id
    LEFT JOIN memory_states m ON w.id = m.wordId
    WHERE m.wordId IS NULL
      AND (:bookId IS NULL OR EXISTS (
          SELECT 1 FROM wordbook_words bw WHERE bw.wordbookId = :bookId AND bw.wordId = w.id
      ))
"""

@Dao
interface WordbookDao {
    @Query("SELECT * FROM wordbooks ORDER BY sortOrder ASC, createdAtEpochMs ASC")
    fun observeAllWordbooks(): Flow<List<WordbookEntity>>

    @Query("SELECT * FROM wordbooks ORDER BY sortOrder ASC, createdAtEpochMs ASC")
    suspend fun getAllWordbooks(): List<WordbookEntity>

    @Query("SELECT * FROM wordbooks WHERE id = :id LIMIT 1")
    suspend fun getWordbookById(id: String): WordbookEntity?

    @Query("""
        SELECT b.*, COUNT(w.id) AS total,
            COUNT(m.wordId) AS learned,
            COUNT(CASE WHEN m.wordId IS NULL THEN s.wordId END) AS pending,
            COUNT(CASE WHEN m.isMastered = 1 THEN 1 END) AS mastered,
            COUNT(CASE WHEN m.isMastered = 0 AND m.isSuspended = 0
                        AND (m.halfLifeDays < 5.0 OR m.lastRating IN ('VAGUE', 'FORGOT')) THEN 1 END) AS unfamiliar,
            COUNT(CASE WHEN m.isMastered = 0 AND m.isSuspended = 1 THEN 1 END) AS suspended,
            COUNT(CASE WHEN m.isMastered = 0 AND m.isSuspended = 0
                        AND m.nextReviewAtEpochMs <= :dueBefore THEN 1 END) AS due
        FROM wordbooks b
        LEFT JOIN wordbook_words bw ON bw.wordbookId = b.id
        LEFT JOIN words w ON w.id = bw.wordId
        LEFT JOIN memory_states m ON m.wordId = w.id
        LEFT JOIN selected_words s ON s.wordId = w.id
        GROUP BY b.id ORDER BY b.sortOrder, b.createdAtEpochMs
    """)
    fun observeProgress(dueBefore: Long): Flow<List<WordbookProgressRow>>

    @Query("""
        SELECT w.id AS wordId, w.word, w.chineseDefinition, COALESCE(bw.chapterName, '默认章节') AS chapter,
            (m.wordId IS NOT NULL OR s.wordId IS NOT NULL) AS isSelected,
            (m.wordId IS NOT NULL) AS isLearned,
            COALESCE(m.isMastered, 0) AS isMastered,
            COALESCE(m.isSuspended, 0) AS isSuspended,
            (mistake.wordId IS NOT NULL) AS isMistake, m.nextReviewAtEpochMs AS dueAt
        FROM words w
        LEFT JOIN wordbook_words bw ON w.id = bw.wordId
        LEFT JOIN memory_states m ON m.wordId = w.id
        LEFT JOIN selected_words s ON s.wordId = w.id
        LEFT JOIN mistake_words mistake ON mistake.wordId = w.id AND mistake.isResolved = 0
        WHERE (:bookId IS NULL OR bw.wordbookId = :bookId)
        GROUP BY w.id ORDER BY MIN(bw.sortOrder), w.word
    """)
    fun observeWordChoices(bookId: String?): Flow<List<WordChoiceRow>>

    @Query("SELECT * FROM selected_words ORDER BY rowid")
    suspend fun getSelections(): List<SelectedWordEntity>

    @Query("""
        SELECT w.id FROM wordbook_words bw JOIN words w ON w.id = bw.wordId
        LEFT JOIN selected_words s ON s.wordId = w.id
        LEFT JOIN memory_states m ON m.wordId = w.id
        WHERE bw.wordbookId = :bookId AND s.wordId IS NULL AND m.wordId IS NULL
        ORDER BY bw.sortOrder, w.word
    """)
    suspend fun getUnselectedWordIds(bookId: String): List<String>

    @Query("SELECT COUNT(*) " + PENDING_WORDS)
    suspend fun countPendingWords(bookId: String? = null): Int

    @Query("""
        SELECT COALESCE(
            MAX(CASE WHEN wordbookId = :preferredBookId THEN wordbookId END),
            MIN(wordbookId), ''
        ) FROM wordbook_words WHERE wordId = :wordId
    """)
    suspend fun getBookIdForWord(wordId: String, preferredBookId: String): String

    @Query("SELECT COUNT(*) FROM (SELECT wordId FROM selected_words UNION SELECT wordId FROM memory_states)")
    fun observePlannedWordCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addSelections(words: List<SelectedWordEntity>)

    @Query("DELETE FROM selected_words WHERE wordId = :wordId")
    suspend fun removeSelection(wordId: String)

    @Query("SELECT * FROM wordbook_words")
    suspend fun getAllCrossRefs(): List<WordbookWordCrossRef>

    @Query("SELECT * FROM wordbook_words WHERE wordbookId = :bookId")
    suspend fun getCrossRefsForBook(bookId: String): List<WordbookWordCrossRef>

    @Query("SELECT COUNT(*) FROM wordbooks")
    suspend fun countWordbooks(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWordbook(wordbook: WordbookEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWordbooks(wordbooks: List<WordbookEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCrossRefs(refs: List<WordbookWordCrossRef>)

    @Query("SELECT COUNT(*) FROM wordbook_words WHERE wordbookId = :wordbookId")
    suspend fun countWordsInBook(wordbookId: String): Int

    @Query("UPDATE wordbooks SET wordCount = :count, updatedAtEpochMs = :updatedAt WHERE id = :wordbookId")
    suspend fun updateWordCount(wordbookId: String, count: Int, updatedAt: Long)

    @Query(
        """
        SELECT w.* FROM words w
        INNER JOIN wordbook_words bw ON w.id = bw.wordId
        WHERE bw.wordbookId = :wordbookId
        ORDER BY bw.sortOrder ASC, w.word ASC
        """
    )
    suspend fun getWordsForBook(wordbookId: String): List<WordEntity>

    @Query("SELECT w.* " + PENDING_WORDS + " ORDER BY s.rowid")
    suspend fun getPendingWords(bookId: String? = null): List<WordEntity>

    @Query("SELECT w.id " + PENDING_WORDS + " ORDER BY s.rowid")
    fun observePendingWordIds(bookId: String?): Flow<List<String>>

    @Query("""
        SELECT w.id FROM wordbook_words bw JOIN words w ON w.id = bw.wordId
        JOIN selected_words s ON w.id = s.wordId
        LEFT JOIN memory_states m ON w.id = m.wordId
        WHERE bw.wordbookId = :bookId AND m.wordId IS NULL
        ORDER BY bw.sortOrder, w.word, w.id
    """)
    suspend fun getPendingWordIdsInBookOrder(bookId: String): List<String>

    @Query("DELETE FROM selected_words WHERE wordId IN (SELECT w.id " + PENDING_WORDS + ")")
    suspend fun clearPendingSelections(bookId: String)

    @Query("DELETE FROM wordbook_words WHERE wordbookId = :wordbookId")
    suspend fun deleteCrossRefsForBook(wordbookId: String)

    @Query("DELETE FROM wordbooks WHERE id = :wordbookId")
    suspend fun deleteWordbookRow(wordbookId: String)

    /**
     * Deletes ONLY the wordbook metadata and its word mapping rows;
     * NEVER deletes words, memory states, or review records (preserving full user study history).
     */
    @Transaction
    suspend fun deleteWordbookPreservingHistory(wordbookId: String) {
        deleteCrossRefsForBook(wordbookId)
        deleteWordbookRow(wordbookId)
    }
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memory_states")
    fun observeAllMemoryStates(): Flow<List<MemoryStateEntity>>

    @Query("SELECT * FROM memory_states")
    suspend fun getAllMemoryStates(): List<MemoryStateEntity>

    @Query("SELECT * FROM memory_states WHERE wordId IN (:wordIds)")
    suspend fun getMemoryStatesByIds(wordIds: List<String>): List<MemoryStateEntity>

    @Query("SELECT * FROM memory_states WHERE wordId = :wordId LIMIT 1")
    suspend fun getMemoryState(wordId: String): MemoryStateEntity?

    @Query("SELECT * FROM memory_states WHERE wordId IN (:wordIds)")
    suspend fun getMemoryStatesForWords(wordIds: List<String>): List<MemoryStateEntity>

    @Query(
        """
        SELECT * FROM memory_states
        WHERE isMastered = 0
          AND isSuspended = 0
          AND nextReviewAtEpochMs IS NOT NULL
          AND nextReviewAtEpochMs <= :dueBeforeEpochMs
        """
    )
    suspend fun getDueMemoryStates(dueBeforeEpochMs: Long): List<MemoryStateEntity>

    @Query("SELECT * FROM memory_states WHERE isMastered = 1 ORDER BY updatedAtEpochMs DESC")
    fun observeMasteredStates(): Flow<List<MemoryStateEntity>>

    @Query("SELECT * FROM memory_states WHERE isMastered = 1 ORDER BY updatedAtEpochMs DESC")
    suspend fun getMasteredStates(): List<MemoryStateEntity>

    @Query("SELECT COUNT(*) FROM memory_states")
    suspend fun countMemoryStates(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemoryState(state: MemoryStateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemoryStates(states: List<MemoryStateEntity>)
}

@Dao
interface StudyRecordDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLearningRecord(record: LearningRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLearningRecords(records: List<LearningRecordEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReviewRecord(record: ReviewRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReviewRecords(records: List<ReviewRecordEntity>)

    @Query("SELECT * FROM review_records WHERE wordId = :wordId ORDER BY reviewedAtEpochMs DESC")
    suspend fun getReviewsForWord(wordId: String): List<ReviewRecordEntity>

    @Query("SELECT * FROM review_records ORDER BY reviewedAtEpochMs ASC")
    suspend fun getAllReviewRecords(): List<ReviewRecordEntity>

    @Query("SELECT * FROM learning_records ORDER BY learnedAtEpochMs ASC")
    suspend fun getAllLearningRecords(): List<LearningRecordEntity>

    @Query("""
        WITH learned_today AS (
            SELECT wordId FROM learning_records WHERE studyDay = :studyDay
            UNION
            SELECT wordId FROM memory_states
            WHERE firstLearnedAtEpochMs >= :dayStartMs AND firstLearnedAtEpochMs <= :dayEndMs
        ), reviewed_today AS (
            SELECT wordId FROM review_records WHERE studyDay = :studyDay
            UNION
            SELECT wordId FROM memory_states WHERE isMastered = 1
                AND lastReviewedAtEpochMs >= :dayStartMs AND lastReviewedAtEpochMs <= :dayEndMs
        ), completed AS (
            SELECT wordId FROM learned_today WHERE :includeNewWords
            UNION
            SELECT wordId FROM reviewed_today WHERE :includeReviews
                AND wordId NOT IN (SELECT wordId FROM learned_today)
        )
        SELECT wordId FROM completed WHERE :bookId IS NULL OR EXISTS (
            SELECT 1 FROM wordbook_words bw WHERE bw.wordbookId = :bookId AND bw.wordId = completed.wordId
        )
    """)
    suspend fun getStudiedWordIds(
        studyDay: String,
        dayStartMs: Long,
        dayEndMs: Long,
        bookId: String?,
        includeNewWords: Boolean,
        includeReviews: Boolean
    ): List<String>

    @Query("SELECT COUNT(*) FROM review_records")
    suspend fun countReviewRecords(): Int

    @Query("SELECT COUNT(*) FROM review_records")
    fun observeReviewCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM learning_records")
    suspend fun countLearningRecords(): Int

    @Query("SELECT * FROM daily_statistics ORDER BY studyDay ASC")
    fun observeAllDailyStatistics(): Flow<List<DailyStatisticsEntity>>

    @Query("SELECT * FROM daily_statistics ORDER BY studyDay ASC")
    suspend fun getAllDailyStatistics(): List<DailyStatisticsEntity>

    @Query("SELECT * FROM daily_statistics WHERE studyDay = :studyDay LIMIT 1")
    suspend fun getDailyStatistics(studyDay: String): DailyStatisticsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyStatistics(stats: DailyStatisticsEntity)
}

@Dao
interface CollectionDao {
    @Query("SELECT * FROM favorite_words ORDER BY createdAtEpochMs DESC")
    fun observeFavorites(): Flow<List<FavoriteWordEntity>>

    @Query("SELECT * FROM favorite_words ORDER BY createdAtEpochMs DESC")
    suspend fun getAllFavorites(): List<FavoriteWordEntity>

    @Query("SELECT * FROM favorite_words WHERE wordId = :wordId LIMIT 1")
    suspend fun getFavorite(wordId: String): FavoriteWordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFavorite(entity: FavoriteWordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFavorites(entities: List<FavoriteWordEntity>)

    @Query("DELETE FROM favorite_words WHERE wordId = :wordId")
    suspend fun deleteFavorite(wordId: String)

    @Query("SELECT COUNT(*) FROM favorite_words")
    suspend fun countFavorites(): Int

    @Query("SELECT * FROM mistake_words WHERE isResolved = 0 ORDER BY lastForgotAtEpochMs DESC")
    fun observeActiveMistakes(): Flow<List<MistakeWordEntity>>

    @Query("SELECT * FROM mistake_words WHERE isResolved = 0 ORDER BY lastForgotAtEpochMs DESC")
    suspend fun getActiveMistakes(): List<MistakeWordEntity>

    @Query("SELECT * FROM mistake_words")
    suspend fun getAllMistakes(): List<MistakeWordEntity>

    @Query("SELECT * FROM mistake_words WHERE wordId = :wordId LIMIT 1")
    suspend fun getMistake(wordId: String): MistakeWordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMistake(entity: MistakeWordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMistakes(entities: List<MistakeWordEntity>)

    @Query("DELETE FROM mistake_words WHERE wordId = :wordId")
    suspend fun deleteMistake(wordId: String)

    @Query("SELECT COUNT(*) FROM mistake_words WHERE isResolved = 0")
    suspend fun countActiveMistakes(): Int
}

@Dao
interface SystemMetaDao {
    @Query("SELECT * FROM user_settings WHERE singletonId = 1 LIMIT 1")
    fun observeUserSettings(): Flow<UserSettingsEntity?>

    @Query("SELECT * FROM user_settings WHERE singletonId = 1 LIMIT 1")
    suspend fun getUserSettings(): UserSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUserSettings(settings: UserSettingsEntity)

    @Query("SELECT * FROM backup_metadata ORDER BY createdAtEpochMs DESC")
    fun observeBackupHistory(): Flow<List<BackupMetadataEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBackupMetadata(meta: BackupMetadataEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSyncChangeLog(log: SyncChangeLogEntity)

    @Query("SELECT COALESCE(MAX(logicalClock), 0) FROM sync_change_logs")
    suspend fun getMaxLogicalClock(): Long

    @Query("SELECT * FROM sync_change_logs WHERE synced = 0 ORDER BY logicalClock ASC")
    suspend fun getUnsyncedLogs(): List<SyncChangeLogEntity>

    @Query("UPDATE sync_change_logs SET synced = 1 WHERE eventId IN (:eventIds)")
    suspend fun markLogsSynced(eventIds: List<String>)
}


@Dao
interface DailyReinforcementDao {
    @Query("SELECT * FROM daily_reinforcements WHERE wordId = :wordId AND studyDay = :studyDay LIMIT 1")
    suspend fun get(wordId: String, studyDay: String): DailyReinforcementEntity?

    @Query("""
        SELECT * FROM daily_reinforcements
        WHERE studyDay = :studyDay AND isComplete = 0
          AND (:bookId IS NULL OR wordbookId = :bookId)
        ORDER BY firstResponseAtEpochMs, wordId
    """)
    suspend fun getPending(studyDay: String, bookId: String?): List<DailyReinforcementEntity>

    @Query("""
        SELECT wordId FROM daily_reinforcements
        WHERE studyDay = :studyDay AND isComplete = 0
          AND (:bookId IS NULL OR wordbookId = :bookId)
    """)
    suspend fun getPendingWordIds(studyDay: String, bookId: String?): List<String>

    @Query("SELECT * FROM daily_reinforcements")
    suspend fun getAll(): List<DailyReinforcementEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DailyReinforcementEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<DailyReinforcementEntity>)

    @Query("DELETE FROM daily_reinforcements")
    suspend fun clear()
}
