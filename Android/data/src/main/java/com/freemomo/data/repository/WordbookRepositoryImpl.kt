package com.freemomo.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.freemomo.core.time.StudyDayCalculator
import com.freemomo.data.codec.SeedWordbookEnvelope
import com.freemomo.data.codec.WordbookFormatCodec
import com.freemomo.data.mapper.EntityMappers
import com.freemomo.data.mapper.EntityMappers.toDomain
import com.freemomo.data.mapper.EntityMappers.toEntity
import com.freemomo.database.FreeMomoDatabase
import com.freemomo.database.dao.CollectionDao
import com.freemomo.database.dao.MemoryDao
import com.freemomo.database.dao.SystemMetaDao
import com.freemomo.database.dao.WordDao
import com.freemomo.database.dao.WordbookDao
import com.freemomo.database.entity.FavoriteWordEntity
import com.freemomo.database.entity.SelectedWordEntity
import com.freemomo.database.entity.SyncChangeLogEntity
import com.freemomo.database.entity.WordbookEntity
import com.freemomo.database.entity.WordbookWordCrossRef
import com.freemomo.domain.model.DuplicateStrategy
import com.freemomo.domain.model.ExportScope
import com.freemomo.domain.model.FieldMappingConfig
import com.freemomo.domain.model.VocabularyWord
import com.freemomo.domain.model.WordMemorySnapshot
import com.freemomo.domain.model.WordChoice
import com.freemomo.domain.model.WordbookCategory
import com.freemomo.domain.model.WordbookImportFormat
import com.freemomo.domain.model.WordbookImportPreview
import com.freemomo.domain.model.WordbookSummary
import com.freemomo.domain.repository.SettingsRepository
import com.freemomo.domain.repository.WordbookRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class SeedIndex(
    val files: List<String> = emptyList(),
    val wordbookIds: Map<String, String> = emptyMap()
)

private const val OXFORD_WORDBOOK_ID = "wb_oxford3000"

@Singleton
class WordbookRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: FreeMomoDatabase,
    private val wordDao: WordDao,
    private val wordbookDao: WordbookDao,
    private val memoryDao: MemoryDao,
    private val collectionDao: CollectionDao,
    private val systemMetaDao: SystemMetaDao,
    private val settingsRepository: SettingsRepository
) : WordbookRepository {

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeWordbooks(): Flow<List<WordbookSummary>> =
        settingsRepository.settingsFlow.map { it.dayRolloverHour }.distinctUntilChanged()
            .flatMapLatest { hour ->
                flow {
                    while (true) {
                        val now = Instant.now()
                        val end = StudyDayCalculator.endOfStudyDay(StudyDayCalculator.logicalDate(now, hour), hour)
                        emit(end.toEpochMilli())
                        delay((end.toEpochMilli() - now.toEpochMilli() + 1).coerceAtLeast(1))
                    }
                }.flowOn(Dispatchers.Default).flatMapLatest(wordbookDao::observeProgress)
            }.map { rows ->
                rows.map { (book, total, learned, pending, mastered, unfamiliar, suspended, due) ->
                    WordbookSummary(
                        id = book.id,
                        name = book.name,
                        category = runCatching { WordbookCategory.valueOf(book.category) }.getOrDefault(WordbookCategory.CUSTOM),
                        description = book.description,
                        author = book.author,
                        license = book.license,
                        isBuiltIn = book.isBuiltIn,
                        totalWords = total,
                        learnedWords = learned,
                        masteredWords = mastered,
                        unfamiliarWords = unfamiliar,
                        dueReviewWords = due,
                        createdAtEpochMs = book.createdAtEpochMs,
                        updatedAtEpochMs = book.updatedAtEpochMs,
                        pendingSelectedWords = pending,
                        suspendedWords = suspended
                    )
                }
            }

    override fun observeWordChoices(bookId: String?): Flow<List<WordChoice>> =
        wordbookDao.observeWordChoices(bookId).map { rows ->
            rows.map { row ->
                WordChoice(
                    row.wordId, row.word, row.chineseDefinition, row.chapter, row.isSelected, row.isLearned,
                    row.isMastered, row.isSuspended, row.isMistake, row.dueAt
                )
            }
        }

    override suspend fun selectNewWords(bookId: String, wordIds: Set<String>): Int =
        database.withTransaction {
            requireActiveBook(bookId, settingsRepository.getSettings().activeWordbookId)
            val eligible = wordbookDao.getUnselectedWordIds(bookId).toHashSet()
            addSelections(wordIds.filter { it in eligible })
        }

    override suspend fun autoSelectNewWords(bookId: String, now: Instant, random: Boolean?): Int =
        database.withTransaction {
            val settings = settingsRepository.getSettings()
            requireActiveBook(bookId, settings.activeWordbookId)
            val day = StudyDayCalculator.logicalDate(now, settings.dayRolloverHour)
            val stats = database.studyRecordDao().getDailyStatistics(day.toString())
            val due = memoryDao.getDueMemoryStates(StudyDayCalculator.endOfStudyDay(day, settings.dayRolloverHour).toEpochMilli()).size
            val scheduledReviews = if (settings.unlimitedDailyReviews) due else
                due.coerceAtMost((settings.maxDailyReviews - (stats?.reviewWordsCount ?: 0)).coerceAtLeast(0))
            val slots = settings.unfilledNewWordSlots(
                stats?.newWordsCount ?: 0, stats?.reviewWordsCount ?: 0, scheduledReviews, wordbookDao.countPendingWords(bookId)
            )
            val useRandom = random ?: settings.randomAutoSelection
            val eligible = wordbookDao.getUnselectedWordIds(bookId)
            val added = addSelections((if (useRandom) eligible.shuffled() else eligible).take(slots))
            if (random != null) {
                val pending = wordbookDao.getPendingWordIdsInBookOrder(bookId)
                if (pending.size > 1) {
                    wordbookDao.clearPendingSelections(bookId)
                    addSelections(if (useRandom) pending.shuffled() else pending)
                }
                if (settings.randomAutoSelection != useRandom) {
                    settingsRepository.updateSettings { it.copy(randomAutoSelection = useRandom) }
                }
            }
            added
        }

    private suspend fun requireActiveBook(bookId: String, activeBookId: String) {
        require(bookId == activeBookId && wordbookDao.getWordbookById(bookId) != null) {
            "请先在词书菜单选择「学此词书」"
        }
    }

    private suspend fun addSelections(wordIds: List<String>): Int {
        wordbookDao.addSelections(wordIds.map(::SelectedWordEntity))
        return wordIds.size
    }

    override suspend fun deselectNewWord(wordId: String) {
        database.withTransaction {
            if (memoryDao.getMemoryState(wordId) == null) wordbookDao.removeSelection(wordId)
        }
    }

    override fun observeFavorites(): Flow<List<WordMemorySnapshot>> =
        combine(
            collectionDao.observeFavorites(),
            memoryDao.observeAllMemoryStates(),
            collectionDao.observeActiveMistakes()
        ) { favs, states, mistakes ->
            val stateMap = states.associateBy { it.wordId }
            val mistakeIds = mistakes.mapTo(HashSet()) { it.wordId }
            favs.mapNotNull { fav ->
                val word = wordDao.getWordById(fav.wordId) ?: return@mapNotNull null
                EntityMappers.buildSnapshot(
                    wordEntity = word,
                    stateEntity = stateMap[fav.wordId],
                    isFavorite = true,
                    isMistake = fav.wordId in mistakeIds
                )
            }
        }

    override fun observeMistakeWords(): Flow<List<WordMemorySnapshot>> =
        combine(
            collectionDao.observeActiveMistakes(),
            memoryDao.observeAllMemoryStates(),
            collectionDao.observeFavorites()
        ) { mistakes, states, favs ->
            val stateMap = states.associateBy { it.wordId }
            val favIds = favs.mapTo(HashSet()) { it.wordId }
            mistakes.mapNotNull { mk ->
                val word = wordDao.getWordById(mk.wordId) ?: return@mapNotNull null
                EntityMappers.buildSnapshot(
                    wordEntity = word,
                    stateEntity = stateMap[mk.wordId],
                    isFavorite = mk.wordId in favIds,
                    isMistake = true
                )
            }
        }

    override fun observeMasteredWords(): Flow<List<WordMemorySnapshot>> =
        combine(
            memoryDao.observeMasteredStates(),
            collectionDao.observeFavorites(),
            collectionDao.observeActiveMistakes()
        ) { masteredStates, favs, mistakes ->
            val favIds = favs.mapTo(HashSet()) { it.wordId }
            val mistakeIds = mistakes.mapTo(HashSet()) { it.wordId }
            masteredStates.mapNotNull { st ->
                val word = wordDao.getWordById(st.wordId) ?: return@mapNotNull null
                EntityMappers.buildSnapshot(
                    wordEntity = word,
                    stateEntity = st,
                    isFavorite = st.wordId in favIds,
                    isMistake = st.wordId in mistakeIds
                )
            }
        }

    override suspend fun ensureBuiltInWordbooksSeeded() {
        val indexJson = runCatching {
            context.assets.open("seed_wordbooks/index.json").bufferedReader().use { it.readText() }
        }.getOrNull() ?: return

        val seedIndex = EntityMappers.json.decodeFromString<SeedIndex>(indexJson)
        val now = System.currentTimeMillis()

        database.withTransaction {
            seedIndex.files.forEachIndexed { bookIdx, fileName ->
                val knownBookId = seedIndex.wordbookIds[fileName]
                if (knownBookId != null && wordbookDao.getWordbookById(knownBookId) != null) {
                    return@forEachIndexed
                }
                val raw = context.assets.open("seed_wordbooks/$fileName").bufferedReader().use { it.readText() }
                val envelope = EntityMappers.json.decodeFromString<SeedWordbookEnvelope>(raw)
                val bookId = seedIndex.wordbookIds[fileName] ?: envelope.id.ifBlank { "wb_seed_$bookIdx" }
                if (wordbookDao.getWordbookById(bookId) != null) return@forEachIndexed

                val wordEntities = envelope.words.map { word ->
                    val existing = wordDao.getWordBySpelling(word.word)
                    when {
                        existing == null -> word.copy(id = newWordId(word.id))
                            .toEntity(nowMs = now, isCustom = false)
                            .also { wordDao.upsertWord(it) }
                        bookId == OXFORD_WORDBOOK_ID -> {
                            val prior = existing.toDomain()
                            val enriched = word.copy(
                                id = existing.id,
                                phoneticUk = word.phoneticUk.ifBlank { prior.phoneticUk },
                                phoneticUs = word.phoneticUs.ifBlank { prior.phoneticUs },
                                englishDefinition = word.englishDefinition.ifBlank { prior.englishDefinition },
                                examples = word.examples.ifEmpty { prior.examples },
                                phrases = word.phrases.ifEmpty { prior.phrases },
                                rootsAndAffixes = word.rootsAndAffixes.ifBlank { prior.rootsAndAffixes },
                                inflections = word.inflections.ifBlank { prior.inflections },
                                tags = (prior.tags + word.tags).distinct(),
                                audioUriUk = prior.audioUriUk,
                                audioUriUs = prior.audioUriUs,
                                customNote = prior.customNote,
                                createdAtEpochMs = existing.createdAtEpochMs
                            )
                            enriched.toEntity(nowMs = now, isCustom = existing.isCustom)
                                .also { wordDao.upsertWord(it) }
                        }
                        else -> existing
                    }
                }.distinctBy { it.id }

                wordbookDao.upsertWordbook(
                    WordbookEntity(
                        id = bookId,
                        name = envelope.name,
                        category = envelope.category,
                        description = envelope.description,
                        author = envelope.author,
                        license = envelope.license,
                        isBuiltIn = true,
                        wordCount = wordEntities.size,
                        sortOrder = envelope.sortOrder,
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now
                    )
                )

                val refs = wordEntities.mapIndexed { idx, w ->
                    WordbookWordCrossRef(
                        wordbookId = bookId,
                        wordId = w.id,
                        chapterName = envelope.chaptersBySpelling[w.word.lowercase()] ?: "默认章节",
                        sortOrder = idx.toDouble(),
                        addedAtEpochMs = now
                    )
                }
                wordbookDao.upsertCrossRefs(refs)
            }
        }
    }

    override suspend fun searchWords(query: String, limit: Int): List<WordMemorySnapshot> {
        val clean = query.trim()
        if (clean.isEmpty()) return emptyList()
        val matched = wordDao.searchWords(clean, limit)
        if (matched.isEmpty()) return emptyList()
        val ids = matched.map { it.id }
        val states = memoryDao.getMemoryStatesForWords(ids).associateBy { it.wordId }
        val favIds = collectionDao.getAllFavorites().mapTo(HashSet()) { it.wordId }
        val mistakeIds = collectionDao.getActiveMistakes().mapTo(HashSet()) { it.wordId }

        return matched.map { w ->
            EntityMappers.buildSnapshot(
                wordEntity = w,
                stateEntity = states[w.id],
                isFavorite = w.id in favIds,
                isMistake = w.id in mistakeIds
            )
        }
    }

    override suspend fun getWordsInBook(wordbookId: String): List<WordMemorySnapshot> {
        val words = wordbookDao.getWordsForBook(wordbookId)
        if (words.isEmpty()) return emptyList()
        val states = memoryDao.getMemoryStatesForWords(words.map { it.id }).associateBy { it.wordId }
        val favIds = collectionDao.getAllFavorites().mapTo(HashSet()) { it.wordId }
        val mistakeIds = collectionDao.getActiveMistakes().mapTo(HashSet()) { it.wordId }

        return words.map { w ->
            EntityMappers.buildSnapshot(
                wordEntity = w,
                stateEntity = states[w.id],
                isFavorite = w.id in favIds,
                isMistake = w.id in mistakeIds
            )
        }
    }

    override suspend fun getWordDetail(wordId: String): WordMemorySnapshot? {
        val word = wordDao.getWordById(wordId) ?: return null
        val state = memoryDao.getMemoryState(wordId)
        val isFav = collectionDao.getFavorite(wordId) != null
        val isMistake = collectionDao.getMistake(wordId)?.isResolved == false
        return EntityMappers.buildSnapshot(word, state, isFav, isMistake)
    }

    override suspend fun saveCustomWord(word: VocabularyWord, targetWordbookId: String?) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val spelling = word.word.trim()
            val existing = wordDao.getWordBySpelling(spelling)
            val finalId = existing?.id ?: newWordId(word.id)
            val entity = word.copy(
                id = finalId,
                word = spelling,
                customNote = word.customNote.ifBlank { existing?.customNote.orEmpty() },
                createdAtEpochMs = existing?.createdAtEpochMs ?: word.createdAtEpochMs
            ).toEntity(nowMs = now, isCustom = true)
            wordDao.upsertWord(entity)
            if (!targetWordbookId.isNullOrBlank()) {
                val count = wordbookDao.countWordsInBook(targetWordbookId)
                wordbookDao.upsertCrossRefs(
                    listOf(
                        WordbookWordCrossRef(
                            wordbookId = targetWordbookId,
                            wordId = finalId,
                            sortOrder = count.toDouble(),
                            addedAtEpochMs = now
                        )
                    )
                )
                val updatedTotal = wordbookDao.countWordsInBook(targetWordbookId)
                wordbookDao.updateWordCount(targetWordbookId, updatedTotal, now)
            }
            recordSyncEvent("WORD", finalId, "UPSERT", EntityMappers.json.encodeToString(entity.toDomain()), now)
        }
    }

    private suspend fun newWordId(preferred: String): String =
        if (preferred.isNotBlank() && wordDao.getWordById(preferred) == null) preferred
        else "w_${UUID.randomUUID()}"

    override suspend fun updateWordCustomNote(wordId: String, customNote: String) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            wordDao.updateCustomNote(wordId, customNote, now)
            val updated = wordDao.getWordById(wordId) ?: return@withTransaction
            recordSyncEvent("WORD", wordId, "UPSERT", EntityMappers.json.encodeToString(updated.toDomain()), now)
        }
    }

    override suspend fun createCustomWordbook(
        name: String,
        description: String,
        category: WordbookCategory
    ): String {
        val now = System.currentTimeMillis()
        val bookId = "wb_custom_${UUID.randomUUID().toString().take(8)}"
        val book = WordbookEntity(
            id = bookId,
            name = name.trim(),
            category = category.name,
            description = description.trim(),
            author = "本地自建",
            license = "User-Owned",
            isBuiltIn = false,
            wordCount = 0,
            sortOrder = 100 + wordbookDao.countWordbooks(),
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        wordbookDao.upsertWordbook(book)
        return bookId
    }

    override suspend fun deleteWordbookPreservingHistory(wordbookId: String) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            wordbookDao.deleteWordbookPreservingHistory(wordbookId)
            val settings = settingsRepository.getSettings()
            if (settings.activeWordbookId == wordbookId) {
                val fallback = wordbookDao.getAllWordbooks().firstOrNull()?.id.orEmpty()
                settingsRepository.updateSettings { it.copy(activeWordbookId = fallback) }
            }
            recordSyncEvent("WORDBOOK", wordbookId, "DELETE", """{"id":"$wordbookId"}""", now)
        }
    }

    override suspend fun toggleFavorite(wordId: String, note: String): Boolean {
        val now = System.currentTimeMillis()
        val existing = collectionDao.getFavorite(wordId)
        return if (existing != null) {
            collectionDao.deleteFavorite(wordId)
            recordSyncEvent("FAVORITE", wordId, "DELETE", """{"wordId":"$wordId"}""", now)
            false
        } else {
            collectionDao.upsertFavorite(FavoriteWordEntity(wordId = wordId, note = note, createdAtEpochMs = now))
            recordSyncEvent("FAVORITE", wordId, "UPSERT", """{"wordId":"$wordId","note":"$note"}""", now)
            true
        }
    }

    override suspend fun removeFromMistakeBook(wordId: String) {
        val now = System.currentTimeMillis()
        val existing = collectionDao.getMistake(wordId) ?: return
        collectionDao.upsertMistake(existing.copy(isResolved = true, updatedAtEpochMs = now))
        recordSyncEvent("MISTAKE", wordId, "RESOLVE", """{"wordId":"$wordId","isResolved":true}""", now)
    }

    override suspend fun previewImport(
        fileName: String,
        rawBytes: ByteArray,
        mapping: FieldMappingConfig
    ): WordbookImportPreview {
        val existingSpellings = wordDao.getAllWords().mapTo(HashSet()) { it.word.lowercase() }
        return WordbookFormatCodec.parsePreview(fileName, rawBytes, existingSpellings, mapping)
    }

    override suspend fun commitImport(
        bookName: String,
        category: WordbookCategory,
        preview: WordbookImportPreview,
        duplicateStrategy: DuplicateStrategy
    ): WordbookSummary {
        val now = System.currentTimeMillis()
        val bookId = "wb_import_${UUID.randomUUID().toString().take(8)}"
        val finalName = bookName.trim().ifBlank { preview.suggestedBookName }

        database.withTransaction {
            val resolvedWordIds = mutableListOf<String>()

            preview.validWords.forEach { incoming ->
                val existing = wordDao.getWordBySpelling(incoming.word)
                if (existing == null) {
                    val entity = incoming.copy(id = newWordId(incoming.id)).toEntity(nowMs = now, isCustom = true)
                    wordDao.upsertWord(entity)
                    resolvedWordIds.add(entity.id)
                } else {
                    resolvedWordIds.add(existing.id)
                    when (duplicateStrategy) {
                        DuplicateStrategy.SKIP_EXISTING -> Unit
                        DuplicateStrategy.MERGE_MISSING_FIELDS -> {
                            val existingDomain = existing.toDomain()
                            val merged = existingDomain.copy(
                                phoneticUk = existingDomain.phoneticUk.ifBlank { incoming.phoneticUk },
                                phoneticUs = existingDomain.phoneticUs.ifBlank { incoming.phoneticUs },
                                partOfSpeech = existingDomain.partOfSpeech.ifBlank { incoming.partOfSpeech },
                                englishDefinition = existingDomain.englishDefinition.ifBlank { incoming.englishDefinition },
                                examples = existingDomain.examples.ifEmpty { incoming.examples },
                                phrases = existingDomain.phrases.ifEmpty { incoming.phrases },
                                rootsAndAffixes = existingDomain.rootsAndAffixes.ifBlank { incoming.rootsAndAffixes },
                                inflections = existingDomain.inflections.ifBlank { incoming.inflections },
                                tags = (existingDomain.tags + incoming.tags).distinct()
                            )
                            wordDao.upsertWord(merged.toEntity(nowMs = now, isCustom = existing.isCustom))
                        }
                        DuplicateStrategy.UPDATE_DEFINITIONS -> {
                            val updated = incoming.copy(
                                id = existing.id,
                                customNote = existing.customNote.ifBlank { incoming.customNote },
                                createdAtEpochMs = existing.createdAtEpochMs
                            )
                            wordDao.upsertWord(updated.toEntity(nowMs = now, isCustom = true))
                        }
                    }
                }
            }

            val distinctIds = resolvedWordIds.distinct()
            val bookEntity = WordbookEntity(
                id = bookId,
                name = finalName,
                category = category.name,
                description = "自 ${preview.detectedFormat.name} (${preview.detectedCharset}) 导入，共 ${distinctIds.size} 词",
                author = "用户导入",
                license = "User-Supplied",
                isBuiltIn = false,
                wordCount = distinctIds.size,
                sortOrder = 50 + wordbookDao.countWordbooks(),
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
            wordbookDao.upsertWordbook(bookEntity)

            val words = distinctIds.mapNotNull { wordDao.getWordById(it)?.toDomain() }
            val refs = words.mapIndexed { index, word ->
                WordbookWordCrossRef(
                    wordbookId = bookId,
                    wordId = word.id,
                    chapterName = preview.chaptersBySpelling[word.word.lowercase()] ?: "默认章节",
                    sortOrder = index.toDouble(),
                    addedAtEpochMs = now
                )
            }
            wordbookDao.upsertCrossRefs(refs)

            val envelope = SeedWordbookEnvelope(
                id = bookId,
                name = finalName,
                category = category.name,
                description = bookEntity.description,
                words = words,
                chaptersBySpelling = preview.chaptersBySpelling
            )
            recordSyncEvent("WORDBOOK_BUNDLE", bookId, "UPSERT", EntityMappers.json.encodeToString(envelope), now)
        }

        return WordbookSummary(
            id = bookId,
            name = finalName,
            category = category,
            totalWords = wordbookDao.countWordsInBook(bookId),
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
    }

    override suspend fun exportWords(
        scope: ExportScope,
        format: WordbookImportFormat,
        wordbookId: String?
    ): ByteArray {
        var chapters = emptyMap<String, String>()
        val (title, words) = when (scope) {
            ExportScope.ALL_WORDBOOKS -> "FreeMOMO_All_Words" to wordDao.getAllWords().map { it.toDomain() }
            ExportScope.SINGLE_WORDBOOK -> {
                val targetId = wordbookId ?: settingsRepository.getSettings().activeWordbookId
                val book = wordbookDao.getWordbookById(targetId)
                val entries = wordbookDao.getWordsForBook(targetId)
                val chapterById = wordbookDao.getCrossRefsForBook(targetId).associate { it.wordId to it.chapterName }
                chapters = entries.associate { it.word.lowercase() to (chapterById[it.id] ?: "默认章节") }
                (book?.name ?: "FreeMOMO_Wordbook") to entries.map { it.toDomain() }
            }
            ExportScope.CUSTOM_WORDS -> "FreeMOMO_Custom_Words" to wordDao.getCustomWords().map { it.toDomain() }
            ExportScope.MISTAKE_BOOK -> {
                val items = collectionDao.getActiveMistakes().mapNotNull { wordDao.getWordById(it.wordId)?.toDomain() }
                "FreeMOMO_Mistake_Book" to items
            }
            ExportScope.FAVORITES -> {
                val items = collectionDao.getAllFavorites().mapNotNull { wordDao.getWordById(it.wordId)?.toDomain() }
                "FreeMOMO_Favorites" to items
            }
            ExportScope.MASTERED_WORDS -> {
                val items = memoryDao.getMasteredStates().mapNotNull { wordDao.getWordById(it.wordId)?.toDomain() }
                "FreeMOMO_Mastered_Words" to items
            }
        }
        return WordbookFormatCodec.exportWords(title, words, format, chapters)
    }

    private suspend fun recordSyncEvent(
        entityType: String,
        entityId: String,
        operation: String,
        payloadJson: String,
        nowMs: Long
    ) {
        val clock = systemMetaDao.getMaxLogicalClock() + 1L
        systemMetaDao.insertSyncChangeLog(
            SyncChangeLogEntity(
                eventId = UUID.randomUUID().toString(),
                logicalClock = clock,
                entityType = entityType,
                entityId = entityId,
                operation = operation,
                payloadJson = payloadJson,
                deviceId = settingsRepository.getDeviceId(),
                synced = false,
                createdAtEpochMs = nowMs
            )
        )
    }
}
