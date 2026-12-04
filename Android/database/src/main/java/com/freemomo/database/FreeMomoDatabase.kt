package com.freemomo.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
import com.freemomo.database.entity.SelectedWordEntity
import com.freemomo.database.entity.SyncChangeLogEntity
import com.freemomo.database.entity.UserSettingsEntity
import com.freemomo.database.entity.WordEntity
import com.freemomo.database.entity.WordbookEntity
import com.freemomo.database.entity.WordbookWordCrossRef

@Database(
    entities = [
        WordEntity::class,
        WordbookEntity::class,
        WordbookWordCrossRef::class,
        MemoryStateEntity::class,
        LearningRecordEntity::class,
        ReviewRecordEntity::class,
        FavoriteWordEntity::class,
        MistakeWordEntity::class,
        DailyStatisticsEntity::class,
        UserSettingsEntity::class,
        BackupMetadataEntity::class,
        SyncChangeLogEntity::class,
        SelectedWordEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class FreeMomoDatabase : RoomDatabase() {
    abstract fun wordDao(): WordDao
    abstract fun wordbookDao(): WordbookDao
    abstract fun memoryDao(): MemoryDao
    abstract fun studyRecordDao(): StudyRecordDao
    abstract fun collectionDao(): CollectionDao
    abstract fun systemMetaDao(): SystemMetaDao

    fun checkpointWal() {
        val db = openHelper.writableDatabase
        db.query("PRAGMA wal_checkpoint(FULL)").use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getInt(0)
            }
        }
    }

    fun verifyIntegrity(): Boolean {
        val db = openHelper.readableDatabase
        db.query("PRAGMA integrity_check").use { cursor ->
            return cursor.moveToFirst() && cursor.getString(0).equals("ok", ignoreCase = true)
        }
    }

    companion object {
        const val DATABASE_NAME = "freemomo.db"

        /**
         * Explicit V1 -> V2 schema migration adding studyDurationMs to review_records and
         * sync_change_logs table, ensuring future upgrades preserve 100% of user progress.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE review_records ADD COLUMN studyDurationMs INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_change_logs` (
                        `eventId` TEXT NOT NULL,
                        `logicalClock` INTEGER NOT NULL,
                        `entityType` TEXT NOT NULL,
                        `entityId` TEXT NOT NULL,
                        `operation` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `deviceId` TEXT NOT NULL,
                        `synced` INTEGER NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`eventId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_sync_change_logs_synced_logicalClock` ON `sync_change_logs` (`synced`, `logicalClock`)"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS selected_words (wordId TEXT NOT NULL PRIMARY KEY)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE user_settings ADD COLUMN combinedDailyGoal INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE user_settings ADD COLUMN showReviewIntervals INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE user_settings ADD COLUMN allowVagueCompletion INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE user_settings ADD COLUMN speechRate REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE user_settings ADD COLUMN audioBeforeCount INTEGER NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE user_settings ADD COLUMN audioAfterCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE user_settings ADD COLUMN sentenceAudio INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE user_settings ADD COLUMN randomAutoSelection INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE user_settings ADD COLUMN wordAutoPlayOverride INTEGER")
                db.execSQL("ALTER TABLE user_settings ADD COLUMN autoPlayExampleAudio INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE user_settings ADD COLUMN malePronunciation INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun build(context: Context): FreeMomoDatabase =
            Room.databaseBuilder(context, FreeMomoDatabase::class.java, DATABASE_NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
