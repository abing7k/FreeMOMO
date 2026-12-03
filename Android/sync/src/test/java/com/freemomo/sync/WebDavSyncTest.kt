package com.freemomo.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.freemomo.algorithm.adapter.SspMmcMemoryEngine
import com.freemomo.algorithm.model.ReviewRating
import com.freemomo.core.security.CredentialVault
import com.freemomo.data.mapper.EntityMappers
import com.freemomo.data.repository.StudyAndStatisticsRepositoryImpl
import com.freemomo.data.repository.SyncReviewEventPayload
import com.freemomo.data.repository.WordbookRepositoryImpl
import com.freemomo.database.FreeMomoDatabase
import com.freemomo.domain.model.UserLearningSettings
import com.freemomo.domain.model.VocabularyWord
import com.freemomo.domain.model.WebDavConfig
import com.freemomo.domain.repository.SettingsRepository
import com.freemomo.sync.webdav.WebDavClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import okhttp3.Credentials
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.URI
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

private class SyncTestSettingsRepo(
    private val deviceIdValue: String = "dev_phone_B",
    initial: UserLearningSettings = UserLearningSettings()
) : SettingsRepository {
    private val state = MutableStateFlow(initial)
    override val settingsFlow: Flow<UserLearningSettings> = state
    override suspend fun getSettings(): UserLearningSettings = state.value
    override suspend fun updateSettings(transform: (UserLearningSettings) -> UserLearningSettings) {
        state.value = transform(state.value)
    }
    override suspend fun getDeviceId(): String = deviceIdValue
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebDavSyncTest {

    private lateinit var context: Context
    private lateinit var db: FreeMomoDatabase
    private lateinit var settingsRepo: SyncTestSettingsRepo
    private lateinit var credentialVault: CredentialVault
    private lateinit var memoryEngine: SspMmcMemoryEngine
    private lateinit var webDavClient: WebDavClient
    private lateinit var wordbookRepo: WordbookRepositoryImpl
    private lateinit var studyRepo: StudyAndStatisticsRepositoryImpl
    private lateinit var syncRepo: SyncRepositoryImpl

    private lateinit var mockServer: MockWebServer
    private val remoteFiles = ConcurrentHashMap<String, String>()
    private val remoteDirs = ConcurrentHashMap.newKeySet<String>()
    private val simulateServerOutage = AtomicBoolean(false)
    private val expectedAuthHeader = Credentials.basic("freemomo_user", "app_secret_2026", Charsets.UTF_8)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, FreeMomoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsRepo = SyncTestSettingsRepo("dev_phone_B")
        credentialVault = CredentialVault(context)
        memoryEngine = SspMmcMemoryEngine()
        webDavClient = WebDavClient()

        wordbookRepo = WordbookRepositoryImpl(
            context = context,
            database = db,
            wordDao = db.wordDao(),
            wordbookDao = db.wordbookDao(),
            memoryDao = db.memoryDao(),
            collectionDao = db.collectionDao(),
            systemMetaDao = db.systemMetaDao(),
            settingsRepository = settingsRepo
        )
        studyRepo = StudyAndStatisticsRepositoryImpl(
            database = db,
            wordDao = db.wordDao(),
            wordbookDao = db.wordbookDao(),
            memoryDao = db.memoryDao(),
            studyRecordDao = db.studyRecordDao(),
            collectionDao = db.collectionDao(),
            systemMetaDao = db.systemMetaDao(),
            settingsRepository = settingsRepo,
            wordbookRepository = wordbookRepo,
            memoryEngine = memoryEngine
        )
        syncRepo = SyncRepositoryImpl(
            context = context,
            database = db,
            wordDao = db.wordDao(),
            wordbookDao = db.wordbookDao(),
            memoryDao = db.memoryDao(),
            studyRecordDao = db.studyRecordDao(),
            collectionDao = db.collectionDao(),
            systemMetaDao = db.systemMetaDao(),
            settingsRepository = settingsRepo,
            credentialVault = credentialVault,
            memoryEngine = memoryEngine,
            webDavClient = webDavClient
        )

        mockServer = MockWebServer()
        mockServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (simulateServerOutage.get()) {
                    return MockResponse().setResponseCode(503).setBody("Simulated Network/Server Outage")
                }
                val auth = request.getHeader("Authorization")
                if (auth != expectedAuthHeader) {
                    return MockResponse().setResponseCode(401).setBody("Unauthorized")
                }

                val path = request.path?.substringBefore('?') ?: "/"
                return when (request.method) {
                    "MKCOL" -> {
                        remoteDirs.add(path.trimEnd('/'))
                        MockResponse().setResponseCode(201)
                    }
                    "PROPFIND" -> {
                        val cleanPrefix = path.trimEnd('/')
                        val matchingChildren = remoteFiles.keys
                            .filter { it.startsWith("$cleanPrefix/") || cleanPrefix.isEmpty() }
                        val hrefXml = buildString {
                            append("""<?xml version="1.0" encoding="utf-8"?><D:multistatus xmlns:D="DAV:">""")
                            append("<D:response><D:href>$path</D:href></D:response>")
                            matchingChildren.forEach { filePath ->
                                append("<D:response><D:href>$filePath</D:href></D:response>")
                            }
                            append("</D:multistatus>")
                        }
                        MockResponse()
                            .setResponseCode(207)
                            .addHeader("Content-Type", "application/xml; charset=utf-8")
                            .setBody(hrefXml)
                    }
                    "PUT" -> {
                        remoteFiles[path] = request.body.readUtf8()
                        MockResponse().setResponseCode(201)
                    }
                    "MOVE" -> {
                        val destHeader = request.getHeader("Destination")
                            ?: return MockResponse().setResponseCode(400)
                        val destPath = URI(destHeader).path
                        val payload = remoteFiles.remove(path)
                            ?: return MockResponse().setResponseCode(404)
                        remoteFiles[destPath] = payload
                        MockResponse().setResponseCode(201)
                    }
                    "GET" -> {
                        val payload = remoteFiles[path]
                            ?: return MockResponse().setResponseCode(404)
                        MockResponse()
                            .setResponseCode(200)
                            .addHeader("Content-Type", "application/json; charset=utf-8")
                            .setBody(payload)
                    }
                    else -> MockResponse().setResponseCode(405)
                }
            }
        }
        mockServer.start()
    }

    @After
    fun tearDown() {
        mockServer.shutdown()
        db.close()
    }

    @Test
    fun credentialEncryption_authCheck_networkRetry_andMultiDeviceConflictReplay_succeed() = runTest {
        val baseUrl = mockServer.url("/dav").toString().trimEnd('/')
        val validConfig = WebDavConfig(
            enabled = true,
            serverUrl = baseUrl,
            username = "freemomo_user",
            remoteDirectory = "/FreeMOMO_Sync"
        )

        // 1. Wrong password must fail cleanly with HTTP 401 SecurityException
        val badAuth = syncRepo.testConnection(validConfig, "wrong_password")
        assertTrue(badAuth.isFailure)
        assertTrue(badAuth.exceptionOrNull() is SecurityException)

        // 2. Save valid credentials and verify CredentialVault encrypts password at rest (never plaintext)
        syncRepo.saveWebDavConfig(validConfig, "app_secret_2026")
        assertEquals("app_secret_2026", syncRepo.getStoredPassword())
        val rawVaultPrefs = context.getSharedPreferences("freemomo_secure_vault", Context.MODE_PRIVATE)
        val rawStoredCipher = rawVaultPrefs.getString("webdav_password", "").orEmpty()
        assertFalse(rawStoredCipher.contains("app_secret_2026"))
        assertTrue(rawStoredCipher.contains(":"))

        val okAuth = syncRepo.testConnection(validConfig, "")
        assertTrue(okAuth.isSuccess)

        // 3. Seed shared word 'w_converge' on Device B and simulate concurrent offline reviews on Device A + Device B
        val bookId = wordbookRepo.createCustomWordbook("多端同步词书", "测试多设备 SSP-MMC 冲突重放")
        wordbookRepo.saveCustomWord(
            VocabularyWord(
                id = "w_converge",
                word = "converge",
                chineseDefinition = "vi. 汇聚；收敛；趋同",
                difficulty = 6
            ),
            targetWordbookId = bookId
        )
        settingsRepo.updateSettings { it.copy(activeWordbookId = bookId, dailyNewWordsGoal = 20) }

        // Device A (remote tablet) reviewed 'w_converge' as KNOWN at T1 (08:00Z) and pushed its delta batch to WebDAV
        val t1 = Instant.parse("2026-12-02T08:00:00Z")
        val remoteReviewPayload = SyncReviewEventPayload(
            id = "rev_deviceA_1",
            wordId = "w_converge",
            studyDay = "2026-12-02",
            rating = ReviewRating.KNOWN.name,
            isFirstInSession = true,
            previousHalfLifeDays = 1.0,
            newHalfLifeDays = 4.2,
            previousDifficulty = 6,
            newDifficulty = 5,
            predictedRecall = 0.5,
            elapsedDays = 0.0,
            scheduledIntervalDays = 4,
            recallLatencyMs = 820L,
            studyDurationMs = 2000L,
            studyMode = "EN_TO_ZH",
            reviewedAtEpochMs = t1.toEpochMilli(),
            deviceId = "dev_tablet_A",
            isMasteredAfter = false
        )
        val remoteBatch = RemoteDeltaBatch(
            batchId = "dev_tablet_A_1_${t1.toEpochMilli()}",
            deviceId = "dev_tablet_A",
            createdAtEpochMs = t1.toEpochMilli(),
            events = listOf(
                RemoteSyncEvent(
                    eventId = "rev_deviceA_1",
                    logicalClock = 1L,
                    entityType = "REVIEW_EVENT",
                    entityId = "w_converge",
                    operation = "APPEND",
                    payloadJson = EntityMappers.json.encodeToString(remoteReviewPayload),
                    deviceId = "dev_tablet_A",
                    createdAtEpochMs = t1.toEpochMilli()
                )
            )
        )
        webDavClient.ensureDirectoryHierarchy(baseUrl, "freemomo_user", "app_secret_2026", "/FreeMOMO_Sync/events")
        webDavClient.uploadJsonAtomically(
            serverUrl = baseUrl,
            username = "freemomo_user",
            password = "app_secret_2026",
            remoteFilePath = "/FreeMOMO_Sync/events/dev_tablet_A_1_${t1.toEpochMilli()}.json",
            jsonPayload = EntityMappers.json.encodeToString(remoteBatch)
        )

        // Meanwhile Device B (this phone) reviewed the SAME word 'w_converge' offline as VAGUE at T2 (20:00Z)
        val t2 = Instant.parse("2026-12-02T20:00:00Z")
        wordbookRepo.selectNewWords(bookId, setOf("w_converge"))
        val localQueue = studyRepo.buildStudySessionQueue(now = t2)
        val convergeCard = localQueue.first { it.snapshot.word.id == "w_converge" }
        studyRepo.submitCardFeedback(
            card = convergeCard,
            rating = ReviewRating.VAGUE,
            recallLatencyMs = 1900L,
            studyDurationMs = 3500L,
            reviewedAt = t2
        )

        // 4. Simulate mid-sync network outage -> syncNow fails gracefully and retains unsynced local queue
        simulateServerOutage.set(true)
        val outageRes = syncRepo.syncNow()
        assertFalse(outageRes.success)
        assertTrue(db.systemMetaDao().getUnsyncedLogs().isNotEmpty())

        // 5. Restore network -> syncNow pulls Device A's batch, resolves conflict via SSP-MMC replay, and pushes Device B's batch
        simulateServerOutage.set(false)
        val syncRes = syncRepo.syncNow()
        assertTrue(syncRes.message, syncRes.success)
        assertEquals(1, syncRes.downloadedEvents)
        assertTrue(syncRes.uploadedEvents >= 2) // custom wordbook/word + review event
        assertEquals(1, syncRes.resolvedConflicts)
        assertTrue(db.systemMetaDao().getUnsyncedLogs().isEmpty())

        // Verify BOTH Device A and Device B review records are preserved without data loss
        val mergedReviews = studyRepo.getReviewHistoryForWord("w_converge")
        assertEquals(2, mergedReviews.size)

        // Verify MemoryState was deterministically replayed across chronological history (repetitions == 2, lastRating == VAGUE)
        val mergedState = db.memoryDao().getMemoryState("w_converge")
        assertNotNull(mergedState)
        assertEquals(2, mergedState!!.repetitions)
        assertEquals(ReviewRating.VAGUE.name, mergedState.lastRating)

        // Verify Device B's atomic upload committed `.json` (and no `.tmp` leftover) on WebDAV server
        assertTrue(remoteFiles.keys.any { it.contains("dev_phone_B_") && it.endsWith(".json") })
        assertFalse(remoteFiles.keys.any { it.endsWith(".tmp") })
    }
}
