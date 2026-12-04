package com.freemomo.wordbook

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.freemomo.core.audio.PronunciationAccent
import com.freemomo.core.audio.PronunciationVoice
import com.freemomo.core.audio.PronunciationPlayer
import com.freemomo.core.io.HashAndEncodingUtils
import com.freemomo.domain.model.DuplicateStrategy
import com.freemomo.domain.model.ExportScope
import com.freemomo.domain.model.StudyMode
import com.freemomo.domain.model.UserLearningSettings
import com.freemomo.domain.model.VocabularyWord
import com.freemomo.domain.model.WordExample
import com.freemomo.domain.model.WordMemorySnapshot
import com.freemomo.domain.model.WordbookCategory
import com.freemomo.domain.model.WordbookImportFormat
import com.freemomo.domain.model.WordbookImportPreview
import com.freemomo.domain.model.WordbookSummary
import com.freemomo.domain.repository.SettingsRepository
import com.freemomo.domain.repository.StudyRepository
import com.freemomo.domain.repository.WordReviewLogItem
import com.freemomo.domain.repository.WordbookRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltViewModel
class WordbookViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val wordbookRepository: WordbookRepository,
    private val studyRepository: StudyRepository,
    private val settingsRepository: SettingsRepository,
    private val pronunciationPlayer: PronunciationPlayer
) : ViewModel() {

    val wordbooks: StateFlow<List<WordbookSummary>> =
        wordbookRepository.observeWordbooks()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val favorites: StateFlow<List<WordMemorySnapshot>> =
        wordbookRepository.observeFavorites()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val mistakes: StateFlow<List<WordMemorySnapshot>> =
        wordbookRepository.observeMistakeWords()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val mastered: StateFlow<List<WordMemorySnapshot>> =
        wordbookRepository.observeMasteredWords()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val settings: StateFlow<UserLearningSettings> =
        settingsRepository.settingsFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserLearningSettings())

    private val _searchResults = MutableStateFlow<List<WordMemorySnapshot>>(emptyList())
    val searchResults: StateFlow<List<WordMemorySnapshot>> = _searchResults.asStateFlow()

    private val _selectedBookWords = MutableStateFlow<List<WordMemorySnapshot>>(emptyList())
    val selectedBookWords: StateFlow<List<WordMemorySnapshot>> = _selectedBookWords.asStateFlow()

    private val _wordDetail = MutableStateFlow<WordMemorySnapshot?>(null)
    val wordDetail: StateFlow<WordMemorySnapshot?> = _wordDetail.asStateFlow()

    private val _wordHistory = MutableStateFlow<List<WordReviewLogItem>>(emptyList())
    val wordHistory: StateFlow<List<WordReviewLogItem>> = _wordHistory.asStateFlow()

    private val _importPreview = MutableStateFlow<WordbookImportPreview?>(null)
    val importPreview: StateFlow<WordbookImportPreview?> = _importPreview.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    fun observeWordChoices(bookId: String?) = wordbookRepository.observeWordChoices(bookId)
    fun observePendingWordIds(bookId: String) = studyRepository.observePendingNewWordIds(bookId)

    fun selectWords(bookId: String, wordIds: Set<String>, onSaved: () -> Unit = {}) {
        saveSelection(onSaved) { wordbookRepository.selectNewWords(bookId, wordIds) }
    }

    fun automaticallySelectWords(bookId: String, random: Boolean, onSaved: () -> Unit) {
        saveSelection(onSaved, successMessage = { count ->
            val order = if (random) "随机" else "按词书顺序"
            if (count > 0) "已选入 $count 词，待新学已${order}排列" else "待新学已${order}排列"
        }) { wordbookRepository.autoSelectNewWords(bookId, random = random) }
    }

    private val _selectionSaving = MutableStateFlow(false)
    val selectionSaving = _selectionSaving.asStateFlow()

    private fun saveSelection(
        onSaved: () -> Unit,
        successMessage: (Int) -> String = { if (it == 0) "没有需要补充的待选词" else "已选入 $it 词" },
        select: suspend () -> Int
    ) {
        if (_selectionSaving.value) return
        _selectionSaving.value = true
        viewModelScope.launch {
            try {
                _statusMessage.value = successMessage(select())
                onSaved()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _statusMessage.value = "保存选词失败：${error.message}"
            } finally {
                _selectionSaving.value = false
            }
        }
    }

    fun deselectWord(wordId: String) {
        viewModelScope.launch {
            runCatching { wordbookRepository.deselectNewWord(wordId) }
                .onFailure { _statusMessage.value = "取消选词失败：${it.message}" }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun selectActiveWordbook(bookId: String) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(activeWordbookId = bookId) }
            _statusMessage.value = "已切换当前学习词书"
        }
    }

    fun updateDailyQuota(newWordsGoal: Int, unlimitedReviews: Boolean, maxReviews: Int) {
        viewModelScope.launch {
            settingsRepository.updateSettings {
                it.copy(
                    dailyNewWordsGoal = newWordsGoal.coerceAtLeast(1),
                    unlimitedDailyReviews = unlimitedReviews,
                    maxDailyReviews = maxReviews.coerceAtLeast(10)
                )
            }
            _statusMessage.value = "每日学习量已更新（无上限约束）"
        }
    }

    fun cycleStudyMode() {
        viewModelScope.launch {
            settingsRepository.updateSettings { cur ->
                val modes = StudyMode.entries
                val next = modes[(modes.indexOf(cur.studyMode) + 1) % modes.size]
                cur.copy(studyMode = next)
            }
        }
    }

    private var searchJob: kotlinx.coroutines.Job? = null

    fun search(query: String) {
        searchJob?.cancel()
        if (query.isBlank()) {
            _searchResults.value = emptyList()
            return
        }
        searchJob = viewModelScope.launch {
            kotlinx.coroutines.delay(120)
            _searchResults.value = wordbookRepository.searchWords(query)
        }
    }

    fun loadBookWords(wordbookId: String) {
        viewModelScope.launch {
            _selectedBookWords.value = wordbookRepository.getWordsInBook(wordbookId)
        }
    }

    fun loadWordDetail(wordId: String) {
        viewModelScope.launch {
            _wordDetail.value = wordbookRepository.getWordDetail(wordId)
            _wordHistory.value = studyRepository.getReviewHistoryForWord(wordId)
        }
    }

    val audioError = pronunciationPlayer.error
    fun clearAudioError() = pronunciationPlayer.clearError()

    fun speak(text: String, uk: Boolean = !settings.value.preferUsPronunciation) {
        pronunciationPlayer.speak(
            text = text,
            voice = PronunciationVoice(
                if (uk) PronunciationAccent.UK else PronunciationAccent.US,
                settings.value.malePronunciation,
                settings.value.googleOnlinePronunciation
            ),
            rate = settings.value.speechRate
        )
    }

    fun toggleFavorite(wordId: String) {
        viewModelScope.launch {
            wordbookRepository.toggleFavorite(wordId)
            loadWordDetail(wordId)
        }
    }

    fun toggleMastered(wordId: String, masteredNow: Boolean) {
        viewModelScope.launch {
            studyRepository.markWordMastered(wordId = wordId, isMastered = masteredNow)
            loadWordDetail(wordId)
        }
    }

    fun resolveMistakeWord(wordId: String) {
        viewModelScope.launch {
            wordbookRepository.removeFromMistakeBook(wordId)
        }
    }

    fun saveCustomNote(wordId: String, note: String) {
        viewModelScope.launch {
            wordbookRepository.updateWordCustomNote(wordId, note)
            loadWordDetail(wordId)
            _statusMessage.value = "个人助记笔记已保存"
        }
    }

    fun addCustomWord(
        spelling: String,
        phoneticUs: String,
        chineseDef: String,
        exampleEn: String,
        exampleZh: String
    ) {
        if (spelling.isBlank() || chineseDef.isBlank()) return
        viewModelScope.launch {
            val activeBookId = settings.value.activeWordbookId
            val word = VocabularyWord(
                id = "",
                word = spelling.trim(),
                phoneticUs = phoneticUs.trim(),
                chineseDefinition = chineseDef.trim(),
                examples = if (exampleEn.isNotBlank()) {
                    listOf(WordExample(english = exampleEn.trim(), chinese = exampleZh.trim(), highlightWord = spelling.trim()))
                } else emptyList(),
                difficulty = 5,
                tags = listOf("自定义")
            )
            wordbookRepository.saveCustomWord(word, activeBookId)
            _statusMessage.value = "已添加自定义单词：${spelling.trim()}"
        }
    }

    fun deleteWordbook(bookId: String) {
        viewModelScope.launch {
            wordbookRepository.deleteWordbookPreservingHistory(bookId)
            _statusMessage.value = "词书已移除（已保留全部单词记忆状态与复习历史）"
        }
    }

    fun previewImportFromUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "imported_wordbook.csv"
                val bytes = appContext.contentResolver.openInputStream(uri)?.use {
                    HashAndEncodingUtils.readAllBytesBounded(it)
                } ?: throw IllegalArgumentException("无法读取所选文件")
                _importPreview.value = wordbookRepository.previewImport(fileName, bytes)
            }.onFailure { e ->
                _statusMessage.value = "导入预览失败：${e.message}"
            }
        }
    }

    fun previewImportFromPastedText(bookName: String, formatExt: String, rawText: String) {
        viewModelScope.launch {
            runCatching {
                _importPreview.value = wordbookRepository.previewImport(
                    fileName = "${bookName.ifBlank { "粘贴导入词书" }}.$formatExt",
                    rawBytes = rawText.toByteArray(Charsets.UTF_8)
                )
            }.onFailure { e ->
                _statusMessage.value = "文本解析失败：${e.message}"
            }
        }
    }

    fun dismissImportPreview() {
        _importPreview.value = null
    }

    fun commitImportPreview(
        customName: String,
        category: WordbookCategory,
        strategy: DuplicateStrategy
    ) {
        val preview = _importPreview.value ?: return
        viewModelScope.launch {
            runCatching {
                val summary = wordbookRepository.commitImport(
                    bookName = customName,
                    category = category,
                    preview = preview,
                    duplicateStrategy = strategy
                )
                _importPreview.value = null
                settingsRepository.updateSettings { it.copy(activeWordbookId = summary.id) }
                _statusMessage.value = "成功导入词书《${summary.name}》（共 ${summary.totalWords} 词）"
            }.onFailure { e ->
                _statusMessage.value = "导入提交失败：${e.message}"
            }
        }
    }

    fun exportWordbookToAppFile(
        scope: ExportScope,
        format: WordbookImportFormat,
        wordbookId: String? = null,
        targetUri: Uri? = null
    ) {
        viewModelScope.launch {
            runCatching {
                val bytes = wordbookRepository.exportWords(scope, format, wordbookId)
                if (targetUri != null) {
                    appContext.contentResolver.openOutputStream(targetUri)?.use { it.write(bytes) }
                    _statusMessage.value = "已成功导出 ${scope.label} (${bytes.size} 字节)"
                } else {
                    val ext = when (format) {
                        WordbookImportFormat.CSV -> "csv"
                        WordbookImportFormat.TXT -> "txt"
                        WordbookImportFormat.ZIP -> "zip"
                        else -> "json"
                    }
                    val dir = File(appContext.filesDir, "exported_wordbooks").apply { mkdirs() }
                    val out = File(dir, "FreeMOMO_${scope.name.lowercase()}_${System.currentTimeMillis()}.$ext")
                    out.writeBytes(bytes)
                    _statusMessage.value = "已导出至应用归档：${out.name} (${bytes.size} 字节)"
                }
            }.onFailure { e ->
                _statusMessage.value = "导出失败：${e.message}"
            }
        }
    }
}
