package com.freemomo.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.freemomo.data.codec.WordbookFormatCodec
import com.freemomo.data.repository.WordbookRepositoryImpl
import com.freemomo.database.FreeMomoDatabase
import com.freemomo.database.entity.MemoryStateEntity
import com.freemomo.database.entity.MistakeWordEntity
import com.freemomo.domain.model.DuplicateStrategy
import com.freemomo.domain.model.ExportScope
import com.freemomo.domain.model.UserLearningSettings
import com.freemomo.domain.model.VocabularyWord
import com.freemomo.domain.model.WordbookCategory
import com.freemomo.domain.model.WordbookImportFormat
import com.freemomo.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal class FakeSettingsRepository(
    initial: UserLearningSettings = UserLearningSettings()
) : SettingsRepository {
    private val state = MutableStateFlow(initial)
    override val settingsFlow: Flow<UserLearningSettings> = state
    override suspend fun getSettings(): UserLearningSettings = state.value
    override suspend fun updateSettings(transform: (UserLearningSettings) -> UserLearningSettings) {
        state.value = transform(state.value)
    }
    override suspend fun getDeviceId(): String = "dev_unit_test"
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WordbookImportExportTest {

    private lateinit var context: Context
    private lateinit var db: FreeMomoDatabase
    private lateinit var settingsRepo: FakeSettingsRepository
    private lateinit var wordbookRepo: WordbookRepositoryImpl

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, FreeMomoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsRepo = FakeSettingsRepository()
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
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun chapters_surviveBookImportAndJsonExport() = runTest {
        val raw = "word,translation,chapter\nchair,椅子,Unit 1\ndoor,门,Unit 2"
        val preview = wordbookRepo.previewImport("chapters.csv", raw.toByteArray())
        val book = wordbookRepo.commitImport("章节测试", WordbookCategory.CUSTOM, preview, DuplicateStrategy.SKIP_EXISTING)
        assertEquals(listOf("Unit 1", "Unit 2"), wordbookRepo.observeWordChoices(book.id).first().map { it.chapter })

        val bytes = wordbookRepo.exportWords(ExportScope.SINGLE_WORDBOOK, WordbookImportFormat.JSON, book.id)
        val exported = wordbookRepo.previewImport("chapters.json", bytes)
        assertEquals(mapOf("chair" to "Unit 1", "door" to "Unit 2"), exported.chaptersBySpelling)
    }

    @Test
    fun builtInSeedWordbooks_loadsEightCategoriesIncludingOxford3000() = runTest {
        wordbookRepo.ensureBuiltInWordbooksSeeded()

        val books = wordbookRepo.observeWordbooks().first()
        assertEquals(8, books.size)
        val categories = books.map { it.category }.toSet()
        assertTrue(WordbookCategory.CET4 in categories)
        assertTrue(WordbookCategory.CET6 in categories)
        assertTrue(WordbookCategory.KAOYAN in categories)
        assertTrue(WordbookCategory.IELTS in categories)
        assertTrue(WordbookCategory.TOEFL in categories)
        assertTrue(WordbookCategory.GRE in categories)
        assertTrue(WordbookCategory.GMAT in categories)
        assertTrue(WordbookCategory.OXFORD in categories)

        val fastMatches = wordbookRepo.searchWords("fast")
        assertTrue(fastMatches.any { it.word.word == "fast" && it.word.examples.isNotEmpty() })
        val oxford = db.wordbookDao().getWordbookById("wb_oxford3000")
        assertNotNull(oxford)
        assertEquals(2634, db.wordbookDao().countWordsInBook("wb_oxford3000"))
        val zone = db.wordDao().getWordBySpelling("zone")
        assertNotNull(zone)
        assertTrue(zone!!.examplesJson.contains("zone a land"))
    }

    @Test
    fun seedingNewBuiltInBookWorksWithExistingDataAndPreservesMemory() = runTest {
        val existingBookId = wordbookRepo.createCustomWordbook("已有词书", "保留现有词书和学习记录")
        wordbookRepo.saveCustomWord(
            VocabularyWord(
                id = "w_existing_abandon",
                word = "abandon",
                chineseDefinition = "已有释义",
                customNote = "我的笔记"
            ),
            targetWordbookId = existingBookId
        )
        db.memoryDao().upsertMemoryState(
            MemoryStateEntity(
                wordId = "w_existing_abandon",
                halfLifeDays = 18.0,
                effectiveDifficulty = 4,
                repetitions = 3,
                updatedAtEpochMs = 1_730_000_000_000L
            )
        )

        wordbookRepo.ensureBuiltInWordbooksSeeded()

        assertNotNull(db.wordbookDao().getWordbookById(existingBookId))
        assertNotNull(db.wordbookDao().getWordbookById("wb_oxford3000"))
        val enriched = db.wordDao().getWordById("w_existing_abandon")!!
        assertTrue(enriched.chineseDefinition.contains("放弃"))
        assertEquals("我的笔记", enriched.customNote)
        assertEquals(18.0, db.memoryDao().getMemoryState("w_existing_abandon")!!.halfLifeDays, 1e-6)
    }

    @Test
    fun importCsvUtf8AndGb18030_txt_json_zip_andErrorReport_workCleanly() = runTest {
        // 1. GB18030 encoded CSV with valid rows + invalid row
        val gbCsv = """
            word,translation,phonetic,collins,example_en,example_zh
            ephemeral,adj. 短暂的；朝生暮死的,ɪˈfemərəl,2,"Fame is ephemeral.","名声是短暂的。"
            broken_row_only_word,,,,,
            ubiquitous,"adj. 无所不在的, 普遍存在的",juːˈbɪkwɪtəs,4,"Smartphones are ubiquitous.","智能手机无处不在。"
        """.trimIndent()
        val gbBytes = gbCsv.toByteArray(Charset.forName("GB18030"))

        val csvPreview = wordbookRepo.previewImport("gb_test.csv", gbBytes)
        assertEquals(WordbookImportFormat.CSV, csvPreview.detectedFormat)
        assertEquals("GB18030", csvPreview.detectedCharset)
        assertEquals(2, csvPreview.validWords.size)
        assertEquals(1, csvPreview.invalidRows.size)

        val importedSummary = wordbookRepo.commitImport(
            bookName = "GB18030 词汇表",
            category = WordbookCategory.GRE,
            preview = csvPreview,
            duplicateStrategy = DuplicateStrategy.MERGE_MISSING_FIELDS
        )
        assertEquals(2, importedSummary.totalWords)

        // Attach a MemoryState to 'ephemeral' and re-import updated definition to verify progress is NEVER lost
        val ephemeralEntity = db.wordDao().getWordBySpelling("ephemeral")!!
        db.memoryDao().upsertMemoryState(
            MemoryStateEntity(
                wordId = ephemeralEntity.id,
                halfLifeDays = 28.0,
                effectiveDifficulty = 6,
                repetitions = 5,
                masteryLevel = 80,
                updatedAtEpochMs = 1_730_000_000_000L
            )
        )

        val txtRaw = """
            # TXT 格式导入测试
            ephemeral	adj. 转瞬即逝的（更新释义）	[ɪˈfemərəl]
            pragmatic	adj. 务实的；实用主义的	[præɡˈmætɪk]
            invalid_single_column_line
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val txtPreview = wordbookRepo.previewImport("notes.txt", txtRaw)
        assertEquals(WordbookImportFormat.TXT, txtPreview.detectedFormat)
        assertEquals(2, txtPreview.validWords.size)
        assertEquals(1, txtPreview.duplicateWordsCount)
        assertEquals(1, txtPreview.invalidRows.size)

        wordbookRepo.commitImport(
            bookName = "TXT 增补本",
            category = WordbookCategory.CUSTOM,
            preview = txtPreview,
            duplicateStrategy = DuplicateStrategy.UPDATE_DEFINITIONS
        )

        val updatedEphemeral = wordbookRepo.getWordDetail(ephemeralEntity.id)
        assertNotNull(updatedEphemeral)
        assertTrue(updatedEphemeral!!.word.chineseDefinition.contains("更新释义"))
        assertEquals(28.0, updatedEphemeral.halfLifeDays, 1e-6)
        assertEquals(5, updatedEphemeral.repetitions)

        // 3. ZIP bundle containing JSON wordbook
        val zipBaos = ByteArrayOutputStream()
        ZipOutputStream(zipBaos).use { zos ->
            zos.putNextEntry(ZipEntry("nested/academic.json"))
            zos.write(
                """
                {
                  "name": "ZIP 内嵌学术词单",
                  "words": [
                    {"word": "corroborate", "chineseDefinition": "vt. 证实，确证", "difficulty": 8},
                    {"word": "alleviate", "chineseDefinition": "vt. 缓解，减轻", "difficulty": 6}
                  ]
                }
                """.trimIndent().toByteArray(Charsets.UTF_8)
            )
            zos.closeEntry()
        }
        val zipPreview = wordbookRepo.previewImport("bundle.zip", zipBaos.toByteArray())
        assertEquals(WordbookImportFormat.ZIP, zipPreview.detectedFormat)
        assertEquals(2, zipPreview.validWords.size)
    }

    @Test
    fun exportAcrossAllSixScopes_andRoundTripReimport_preservesFidelity() = runTest {
        val now = 1_730_000_000_000L
        val customBookId = wordbookRepo.createCustomWordbook("自建核心本", "测试六种导出范围")

        wordbookRepo.saveCustomWord(
            VocabularyWord(
                id = "w_lucid",
                word = "lucid",
                phoneticUs = "ˈluːsɪd",
                chineseDefinition = "adj. 清晰易懂的；头脑清醒的",
                rootsAndAffixes = "luc (光) + id -> 透亮的、清晰的"
            ),
            targetWordbookId = customBookId
        )
        wordbookRepo.saveCustomWord(
            VocabularyWord(
                id = "w_obscure",
                word = "obscure",
                phoneticUs = "əbˈskjʊr",
                chineseDefinition = "adj. 晦涩的；鲜为人知的"
            ),
            targetWordbookId = customBookId
        )

        // Mark 'lucid' as Favorite + Mastered; mark 'obscure' as Mistake
        wordbookRepo.toggleFavorite("w_lucid", "写作高分形容词")
        db.memoryDao().upsertMemoryState(
            MemoryStateEntity(
                wordId = "w_lucid",
                halfLifeDays = 365.0,
                effectiveDifficulty = 2,
                isMastered = true,
                masteryLevel = 100,
                updatedAtEpochMs = now
            )
        )
        db.collectionDao().upsertMistake(
            MistakeWordEntity(
                wordId = "w_obscure",
                totalForgotCount = 2,
                consecutiveKnownCount = 0,
                isResolved = false,
                lastForgotAtEpochMs = now,
                updatedAtEpochMs = now
            )
        )

        val allCsv = wordbookRepo.exportWords(ExportScope.ALL_WORDBOOKS, WordbookImportFormat.CSV)
        val singleJson = wordbookRepo.exportWords(ExportScope.SINGLE_WORDBOOK, WordbookImportFormat.JSON, customBookId)
        val customTxt = wordbookRepo.exportWords(ExportScope.CUSTOM_WORDS, WordbookImportFormat.TXT)
        val favJson = wordbookRepo.exportWords(ExportScope.FAVORITES, WordbookImportFormat.JSON)
        val mistakeJson = wordbookRepo.exportWords(ExportScope.MISTAKE_BOOK, WordbookImportFormat.JSON)
        val masteredZip = wordbookRepo.exportWords(ExportScope.MASTERED_WORDS, WordbookImportFormat.ZIP)

        assertEquals(2, WordbookFormatCodec.parsePreview("all.csv", allCsv, emptySet()).validWords.size)
        assertEquals(2, WordbookFormatCodec.parsePreview("single.json", singleJson, emptySet()).validWords.size)
        assertEquals(2, WordbookFormatCodec.parsePreview("custom.txt", customTxt, emptySet()).validWords.size)

        val favParsed = WordbookFormatCodec.parsePreview("fav.json", favJson, emptySet()).validWords
        assertEquals(1, favParsed.size)
        assertEquals("lucid", favParsed[0].word)

        val mistakeParsed = WordbookFormatCodec.parsePreview("mistake.json", mistakeJson, emptySet()).validWords
        assertEquals(1, mistakeParsed.size)
        assertEquals("obscure", mistakeParsed[0].word)

        val masteredParsed = WordbookFormatCodec.parsePreview("mastered.zip", masteredZip, emptySet()).validWords
        assertEquals(1, masteredParsed.size)
        assertEquals("lucid", masteredParsed[0].word)
    }
}
