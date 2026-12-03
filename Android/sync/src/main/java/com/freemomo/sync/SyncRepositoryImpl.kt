package com.freemomo.sync

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.hilt.work.HiltWorker
import androidx.room.withTransaction
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.freemomo.algorithm.adapter.SspMmcMemoryEngine
import com.freemomo.algorithm.model.ReviewRating
import com.freemomo.core.security.CredentialVault
import com.freemomo.data.codec.SeedWordbookEnvelope
import com.freemomo.data.mapper.EntityMappers
import com.freemomo.data.mapper.EntityMappers.toAlgorithmWord
import com.freemomo.data.mapper.EntityMappers.toDomain
import com.freemomo.data.mapper.EntityMappers.toEntity
import com.freemomo.data.mapper.EntityMappers.toReviewPreferences
import com.freemomo.data.repository.SyncReviewEventPayload
import com.freemomo.database.FreeMomoDatabase
import com.freemomo.database.dao.CollectionDao
import com.freemomo.database.dao.MemoryDao
import com.freemomo.database.dao.StudyRecordDao
import com.freemomo.database.dao.SystemMetaDao
import com.freemomo.database.dao.WordDao
import com.freemomo.database.dao.WordbookDao
import com.freemomo.database.entity.DailyStatisticsEntity
import com.freemomo.database.entity.FavoriteWordEntity
import com.freemomo.database.entity.MistakeWordEntity
import com.freemomo.database.entity.ReviewRecordEntity
import com.freemomo.database.entity.WordbookEntity
import com.freemomo.database.entity.WordbookWordCrossRef
import com.freemomo.domain.model.SyncExecutionResult
import com.freemomo.domain.model.UserLearningSettings
import com.freemomo.domain.model.VocabularyWord
import com.freemomo.domain.model.WebDavConfig
import com.freemomo.domain.repository.SettingsRepository
import com.freemomo.domain.repository.SyncRepository
import com.freemomo.sync.webdav.WebDavClient
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private val Context.syncConfigDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "freemomo_webdav_sync"
)

@Serializable
data class RemoteDeltaBatch(
    val batchId: String,
    val deviceId: String,
    val createdAtEpochMs: Long,
    val events: List<RemoteSyncEvent>
)

@Serializable
data class RemoteSyncEvent(
    val eventId: String,
    val logicalClock: Long,
    val entityType: String,
    val entityId: String,
    val operation: String,
    val payloadJson: String,
    val deviceId: String,
    val createdAtEpochMs: Long
)

@Singleton
class SyncRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: FreeMomoDatabase,
    private val wordDao: WordDao,
    private val wordbookDao: WordbookDao,
    private val memoryDao: MemoryDao,
    private val studyRecordDao: StudyRecordDao,
    private val collectionDao: CollectionDao,
    private val systemMetaDao: SystemMetaDao,
    private val settingsRepository: SettingsRepository,
    private val credentialVault: CredentialVault,
    private val memoryEngine: SspMmcMemoryEngine,
    private val webDavClient: WebDavClient
) : SyncRepository {

    companion object {
        private val KEY_WEBDAV_CONFIG = stringPreferencesKey("webdav_config_json")
        private val KEY_APPLIED_BATCHES = stringPreferencesKey("applied_remote_batches_json")
        private const val VAULT_SLOT_WEBDAV_PWD = "webdav_password"
        private const val PERIODIC_WORK_NAME = "freemomo_webdav_periodic_sync"
    }

    override val webDavConfigFlow: Flow<WebDavConfig> =
        context.syncConfigDataStore.data.map { prefs ->
            prefs[KEY_WEBDAV_CONFIG]?.let {
                runCatching { EntityMappers.json.decodeFromString<WebDavConfig>(it) }.getOrNull()
            } ?: WebDavConfig()
        }

    override suspend fun getWebDavConfig(): WebDavConfig = webDavConfigFlow.first()

    override suspend fun saveWebDavConfig(config: WebDavConfig, passwordPlaintext: String?) {
        if (passwordPlaintext != null) {
            credentialVault.saveSecret(VAULT_SLOT_WEBDAV_PWD, passwordPlaintext)
        }
        context.syncConfigDataStore.edit { prefs ->
            prefs[KEY_WEBDAV_CONFIG] = EntityMappers.json.encodeToString(config)
        }
        scheduleOrCancelPeriodicWork(config)
    }

    override suspend fun getStoredPassword(): String =
        credentialVault.loadSecret(VAULT_SLOT_WEBDAV_PWD)

    override suspend fun testConnection(
        config: WebDavConfig,
        passwordPlaintext: String
    ): Result<String> {
        val pwd = passwordPlaintext.ifEmpty { getStoredPassword() }
        return webDavClient.testConnection(
            serverUrl = config.serverUrl,
            username = config.username,
            password = pwd,
            remoteDir = config.remoteDirectory
        )
    }

    override suspend fun syncNow(): SyncExecutionResult {
        val now = System.currentTimeMillis()
        val config = getWebDavConfig()
        if (!config.enabled || config.serverUrl.isBlank()) {
            return SyncExecutionResult(
                success = false,
                uploadedEvents = 0,
                downloadedEvents = 0,
                resolvedConflicts = 0,
                message = "WebDAV 同步未开启或未配置服务器地址",
                syncedAtEpochMs = now
            )
        }

        val password = getStoredPassword()
        val localDeviceId = settingsRepository.getDeviceId()
        val eventsDir = "/" + config.remoteDirectory.trim('/') + "/events"

        return runCatching {
            // 1. Ensure remote directories exist
            webDavClient.ensureDirectoryHierarchy(config.serverUrl, config.username, password, eventsDir)

            // 2. Pull & merge unseen remote event batches first (conflict-safe!)
            val appliedSet = loadAppliedBatches().toMutableSet()
            val remoteFiles = webDavClient.listRemoteFiles(config.serverUrl, config.username, password, eventsDir)
            var downloadedEventsCount = 0
            var conflictsResolved = 0

            for (fileName in remoteFiles) {
                if (fileName in appliedSet) continue
                // Skip batches authored by this exact device that were already committed locally
                if (fileName.startsWith("${localDeviceId}_")) {
                    appliedSet.add(fileName)
                    continue
                }
                val rawBatch = webDavClient.downloadJsonFile(
                    serverUrl = config.serverUrl,
                    username = config.username,
                    password = password,
                    remoteFilePath = "$eventsDir/$fileName"
                )
                val batch = EntityMappers.json.decodeFromString<RemoteDeltaBatch>(rawBatch)
                val mergeStats = applyRemoteBatchTransactionally(batch)
                downloadedEventsCount += mergeStats.first
                conflictsResolved += mergeStats.second
                appliedSet.add(fileName)
                saveAppliedBatches(appliedSet)
            }

            // 3. Push unsynced local events in a crash-safe resumable batch
            val unsynced = systemMetaDao.getUnsyncedLogs()
            var uploadedCount = 0
            var maxClock = config.lastSyncedLogicalClock

            if (unsynced.isNotEmpty()) {
                val topClock = unsynced.maxOf { it.logicalClock }
                val batchFileName = "${localDeviceId}_${topClock}_$now.json"
                val batch = RemoteDeltaBatch(
                    batchId = batchFileName.removeSuffix(".json"),
                    deviceId = localDeviceId,
                    createdAtEpochMs = now,
                    events = unsynced.map {
                        RemoteSyncEvent(
                            eventId = it.eventId,
                            logicalClock = it.logicalClock,
                            entityType = it.entityType,
                            entityId = it.entityId,
                            operation = it.operation,
                            payloadJson = it.payloadJson,
                            deviceId = it.deviceId,
                            createdAtEpochMs = it.createdAtEpochMs
                        )
                    }
                )
                val batchJson = EntityMappers.json.encodeToString(batch)
                webDavClient.uploadJsonAtomically(
                    serverUrl = config.serverUrl,
                    username = config.username,
                    password = password,
                    remoteFilePath = "$eventsDir/$batchFileName",
                    jsonPayload = batchJson
                )
                systemMetaDao.markLogsSynced(unsynced.map { it.eventId })
                appliedSet.add(batchFileName)
                saveAppliedBatches(appliedSet)
                uploadedCount = unsynced.size
                maxClock = maxOf(maxClock, topClock)
            }

            val summaryMsg = "同步成功：上传 $uploadedCount 条，拉取 $downloadedEventsCount 条，合并冲突 $conflictsResolved 处"
            saveWebDavConfig(
                config.copy(
                    lastSyncedAtEpochMs = now,
                    lastSyncedLogicalClock = maxClock,
                    lastSyncStatus = summaryMsg
                ),
                passwordPlaintext = null
            )

            SyncExecutionResult(
                success = true,
                uploadedEvents = uploadedCount,
                downloadedEvents = downloadedEventsCount,
                resolvedConflicts = conflictsResolved,
                message = summaryMsg,
                syncedAtEpochMs = now
            )
        }.getOrElse { err ->
            val failMsg = "同步失败：${err.message ?: err.javaClass.simpleName}"
            saveWebDavConfig(config.copy(lastSyncStatus = failMsg), passwordPlaintext = null)
            SyncExecutionResult(
                success = false,
                uploadedEvents = 0,
                downloadedEvents = 0,
                resolvedConflicts = 0,
                message = failMsg,
                syncedAtEpochMs = now
            )
        }
    }

    /**
     * Deterministic CRDT / Event-Replay merge of remote device events:
     * - Review records are append-only by UUID (zero duplicates, zero lost reviews).
     * - Concurrent reviews on the same word across devices trigger chronological SSP-MMC replay!
     * - Daily statistics are recomputed idempotently for affected study days.
     */
    private suspend fun applyRemoteBatchTransactionally(batch: RemoteDeltaBatch): Pair<Int, Int> {
        var applied = 0
        var conflicts = 0
        val affectedWordIdsForReplay = LinkedHashSet<String>()
        val affectedStudyDays = LinkedHashSet<String>()

        database.withTransaction {
            val settings = settingsRepository.getSettings()
            val prefs = settings.toReviewPreferences()

            for (ev in batch.events.sortedBy { it.createdAtEpochMs }) {
                when (ev.entityType) {
                    "WORD" -> {
                        val incoming = EntityMappers.json.decodeFromString<VocabularyWord>(ev.payloadJson)
                        val existing = wordDao.getWordById(incoming.id)
                        if (existing == null || incoming.updatedAtEpochMs >= existing.updatedAtEpochMs) {
                            if (existing != null) conflicts++
                            wordDao.upsertWord(incoming.toEntity(ev.createdAtEpochMs, isCustom = true))
                            applied++
                        }
                    }

                    "WORDBOOK_BUNDLE" -> {
                        val env = EntityMappers.json.decodeFromString<SeedWordbookEnvelope>(ev.payloadJson)
                        env.words.forEach { w ->
                            if (wordDao.getWordById(w.id) == null) {
                                wordDao.upsertWord(w.toEntity(ev.createdAtEpochMs, isCustom = true))
                            }
                        }
                        wordbookDao.upsertWordbook(
                            WordbookEntity(
                                id = env.id,
                                name = env.name,
                                category = env.category,
                                description = env.description,
                                author = env.author,
                                license = env.license,
                                isBuiltIn = false,
                                wordCount = env.words.size,
                                sortOrder = env.sortOrder,
                                createdAtEpochMs = ev.createdAtEpochMs,
                                updatedAtEpochMs = ev.createdAtEpochMs
                            )
                        )
                        wordbookDao.upsertCrossRefs(
                            env.words.mapIndexed { idx, w ->
                                WordbookWordCrossRef(
                                    env.id, w.id,
                                    chapterName = env.chaptersBySpelling[w.word.lowercase()] ?: "默认章节",
                                    sortOrder = idx.toDouble(),
                                    addedAtEpochMs = ev.createdAtEpochMs
                                )
                            }
                        )
                        applied++
                    }

                    "REVIEW_EVENT" -> {
                        val p = EntityMappers.json.decodeFromString<SyncReviewEventPayload>(ev.payloadJson)
                        val existingReviews = studyRecordDao.getReviewsForWord(p.wordId)
                        if (existingReviews.none { it.id == p.id }) {
                            if (existingReviews.isNotEmpty()) {
                                // Multi-device review detected on the same word -> schedule full chronological replay!
                                conflicts++
                            }
                            studyRecordDao.insertReviewRecord(
                                ReviewRecordEntity(
                                    id = p.id,
                                    wordId = p.wordId,
                                    studyDay = p.studyDay,
                                    rating = p.rating,
                                    isFirstInSession = p.isFirstInSession,
                                    previousHalfLifeDays = p.previousHalfLifeDays,
                                    newHalfLifeDays = p.newHalfLifeDays,
                                    previousDifficulty = p.previousDifficulty,
                                    newDifficulty = p.newDifficulty,
                                    predictedRecall = p.predictedRecall,
                                    elapsedDays = p.elapsedDays,
                                    scheduledIntervalDays = p.scheduledIntervalDays,
                                    recallLatencyMs = p.recallLatencyMs,
                                    studyDurationMs = p.studyDurationMs,
                                    studyMode = p.studyMode,
                                    reviewedAtEpochMs = p.reviewedAtEpochMs,
                                    deviceId = p.deviceId
                                )
                            )
                            affectedWordIdsForReplay.add(p.wordId)
                            affectedStudyDays.add(p.studyDay)
                            applied++
                        }
                    }

                    "FAVORITE" -> {
                        if (ev.operation == "DELETE") {
                            collectionDao.deleteFavorite(ev.entityId)
                        } else {
                            val obj = EntityMappers.json.parseToJsonElement(ev.payloadJson).jsonObject
                            val note = obj["note"]?.jsonPrimitive?.content.orEmpty()
                            collectionDao.upsertFavorite(FavoriteWordEntity(ev.entityId, note = note, createdAtEpochMs = ev.createdAtEpochMs))
                        }
                        applied++
                    }

                    "MISTAKE" -> {
                        val existing = collectionDao.getMistake(ev.entityId)
                        if (existing != null && ev.createdAtEpochMs >= existing.updatedAtEpochMs) {
                            collectionDao.upsertMistake(existing.copy(isResolved = true, updatedAtEpochMs = ev.createdAtEpochMs))
                            applied++
                        }
                    }

                    "MASTERED_STATE" -> {
                        val obj = EntityMappers.json.parseToJsonElement(ev.payloadJson).jsonObject
                        val isMastered = obj["isMastered"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: true
                        val existing = memoryDao.getMemoryState(ev.entityId)
                        if (existing == null || ev.createdAtEpochMs >= existing.updatedAtEpochMs) {
                            val word = wordDao.getWordById(ev.entityId)
                            if (word != null) {
                                val st = memoryEngine.markMastered(
                                    memoryEngine.initialize(word.toDomain().toAlgorithmWord()),
                                    Instant.ofEpochMilli(ev.createdAtEpochMs)
                                ).copy(isMastered = isMastered)
                                val sched = memoryEngine.schedule(st, prefs)
                                memoryDao.upsertMemoryState(
                                    st.toEntity(
                                        nextReviewAtEpochMs = sched.nextReviewAt.toEpochMilli(),
                                        version = (existing?.version ?: 0L) + 1L,
                                        updatedAtEpochMs = ev.createdAtEpochMs
                                    )
                                )
                                applied++
                            }
                        }
                    }

                    "USER_SETTINGS" -> {
                        val incoming = EntityMappers.json.decodeFromString<UserLearningSettings>(ev.payloadJson)
                        val local = systemMetaDao.getUserSettings()
                        if (local == null || incoming.updatedAtEpochMs > local.updatedAtEpochMs) {
                            if (local != null) conflicts++
                            systemMetaDao.upsertUserSettings(incoming.toEntity(incoming.updatedAtEpochMs))
                            applied++
                        }
                    }
                }
            }

            // Deterministically replay SSP-MMC MemoryState for every word that received remote ReviewRecords
            for (wordId in affectedWordIdsForReplay) {
                val word = wordDao.getWordById(wordId) ?: continue
                val allReviewsAsc = studyRecordDao.getReviewsForWord(wordId)
                    .filter { it.isFirstInSession }
                    .sortedWith(compareBy<ReviewRecordEntity> { it.reviewedAtEpochMs }.thenBy { it.id })
                if (allReviewsAsc.isEmpty()) continue

                val events = allReviewsAsc.map {
                    val r = runCatching { ReviewRating.valueOf(it.rating) }.getOrDefault(ReviewRating.KNOWN)
                    r to Instant.ofEpochMilli(it.reviewedAtEpochMs)
                }
                val replayed = memoryEngine.reconstructFromHistory(
                    word = word.toDomain().toAlgorithmWord(),
                    events = events,
                    personalFactor = settings.personalMemoryFactor
                )
                val sched = memoryEngine.schedule(replayed, prefs)
                val existing = memoryDao.getMemoryState(wordId)
                val latestTs = allReviewsAsc.last().reviewedAtEpochMs

                memoryDao.upsertMemoryState(
                    replayed.toEntity(
                        nextReviewAtEpochMs = sched.nextReviewAt.toEpochMilli(),
                        version = (existing?.version ?: 0L) + 1L,
                        updatedAtEpochMs = latestTs
                    )
                )

                // Sync MistakeWord status if latest review was FORGOT
                if (replayed.lastRating == ReviewRating.FORGOT) {
                    val mk = collectionDao.getMistake(wordId)
                    collectionDao.upsertMistake(
                        MistakeWordEntity(
                            wordId = wordId,
                            totalForgotCount = maxOf(replayed.lapses, (mk?.totalForgotCount ?: 0)),
                            consecutiveKnownCount = 0,
                            isResolved = false,
                            lastForgotAtEpochMs = latestTs,
                            updatedAtEpochMs = latestTs
                        )
                    )
                }
            }

            // Recompute DailyStatistics idempotently from merged review_records for affected study days
            if (affectedStudyDays.isNotEmpty()) {
                val allReviews = studyRecordDao.getAllReviewRecords().groupBy { it.studyDay }
                val allLearnings = studyRecordDao.getAllLearningRecords().groupBy { it.studyDay }
                for (day in affectedStudyDays) {
                    val dayRevs = allReviews[day].orEmpty()
                    val dayLearnsIds = allLearnings[day].orEmpty().mapTo(HashSet()) { it.wordId }
                    val existingDay = studyRecordDao.getDailyStatistics(day)
                    studyRecordDao.upsertDailyStatistics(
                        DailyStatisticsEntity(
                            studyDay = day,
                            newWordsCount = maxOf(existingDay?.newWordsCount ?: 0, dayLearnsIds.size),
                            reviewWordsCount = dayRevs.count { it.wordId !in dayLearnsIds },
                            knownCount = dayRevs.count { it.rating == ReviewRating.KNOWN.name },
                            vagueCount = dayRevs.count { it.rating == ReviewRating.VAGUE.name },
                            forgotCount = dayRevs.count { it.rating == ReviewRating.FORGOT.name },
                            masteredCount = existingDay?.masteredCount ?: 0,
                            totalStudyDurationMs = dayRevs.sumOf { it.studyDurationMs },
                            checkedIn = dayRevs.isNotEmpty(),
                            updatedAtEpochMs = System.currentTimeMillis()
                        )
                    )
                }
            }
        }

        return applied to conflicts
    }

    private suspend fun loadAppliedBatches(): Set<String> {
        val prefs = context.syncConfigDataStore.data.first()
        val raw = prefs[KEY_APPLIED_BATCHES] ?: return emptySet()
        return runCatching { EntityMappers.json.decodeFromString<Set<String>>(raw) }.getOrDefault(emptySet())
    }

    private suspend fun saveAppliedBatches(batches: Set<String>) {
        context.syncConfigDataStore.edit { prefs ->
            prefs[KEY_APPLIED_BATCHES] = EntityMappers.json.encodeToString(batches)
        }
    }

    private fun scheduleOrCancelPeriodicWork(config: WebDavConfig) {
        runCatching {
            val wm = WorkManager.getInstance(context)
            if (config.enabled && config.autoSyncEnabled && config.serverUrl.isNotBlank()) {
                val intervalMin = config.syncIntervalMinutes.coerceAtLeast(15).toLong()
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val req = PeriodicWorkRequestBuilder<WebDavSyncWorker>(intervalMin, TimeUnit.MINUTES)
                    .setConstraints(constraints)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build()
                wm.enqueueUniquePeriodicWork(
                    PERIODIC_WORK_NAME,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    req
                )
            } else {
                wm.cancelUniqueWork(PERIODIC_WORK_NAME)
            }
        }
    }
}

@HiltWorker
class WebDavSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val syncRepository: SyncRepository
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        val res = syncRepository.syncNow()
        return if (res.success) Result.success() else Result.retry()
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SyncModule {
    @Binds
    @Singleton
    abstract fun bindSyncRepository(impl: SyncRepositoryImpl): SyncRepository

    companion object {
        @Provides
        @Singleton
        fun provideWebDavClient(): WebDavClient = WebDavClient()
    }
}
