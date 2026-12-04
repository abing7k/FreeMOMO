package com.freemomo.learning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.freemomo.algorithm.model.ReviewRating
import com.freemomo.core.audio.PronunciationAccent
import com.freemomo.core.audio.PronunciationPlayer
import com.freemomo.core.audio.PronunciationUtterance
import com.freemomo.core.audio.PronunciationVoice
import com.freemomo.domain.model.StudySessionCard
import com.freemomo.domain.model.TodayDashboardOverview
import com.freemomo.domain.model.UserLearningSettings
import com.freemomo.domain.model.VocabularyWord
import com.freemomo.domain.repository.SettingsRepository
import com.freemomo.domain.repository.StudyRepository
import com.freemomo.domain.repository.WordbookRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ActiveStudySessionUiState(
    val isInSession: Boolean = false,
    val isLoading: Boolean = false,
    val queue: List<StudySessionCard> = emptyList(),
    val completedCount: Int = 0,
    val totalInitialCount: Int = 0,
    val isDefinitionRevealed: Boolean = false,
    val showExampleChinese: Boolean = true,
    val sessionCompletedBanner: Boolean = false,
    val cardShownTimestampMs: Long = System.currentTimeMillis(),
    val cardRevealedTimestampMs: Long? = null,
    val isSaving: Boolean = false,
    val error: String? = null
) {
    val currentCard: StudySessionCard?
        get() = queue.firstOrNull()
}

@HiltViewModel
class LearningViewModel @Inject constructor(
    private val studyRepository: StudyRepository,
    private val wordbookRepository: WordbookRepository,
    private val settingsRepository: SettingsRepository,
    private val pronunciationPlayer: PronunciationPlayer
) : ViewModel() {

    val dashboardState: StateFlow<TodayDashboardOverview?> =
        studyRepository.observeTodayDashboard()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val settingsState: StateFlow<UserLearningSettings> =
        settingsRepository.settingsFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserLearningSettings())

    private val _sessionState = MutableStateFlow(ActiveStudySessionUiState())
    val audioError = pronunciationPlayer.error
    fun clearAudioError() = pronunciationPlayer.clearError()

    val sessionState: StateFlow<ActiveStudySessionUiState> = _sessionState.asStateFlow()

    init {
        viewModelScope.launch {
            wordbookRepository.ensureBuiltInWordbooksSeeded()
        }
    }

    fun startSession(
        includeNewWords: Boolean = true,
        includeDueReviews: Boolean = true,
        mistakeBookOnly: Boolean = false
    ) {
        if (_sessionState.value.isLoading || _sessionState.value.isSaving) return
        _sessionState.update { it.copy(isLoading = true, sessionCompletedBanner = false, error = null) }
        viewModelScope.launch {
            val (settings, builtQueue) = try {
                settingsRepository.getSettings() to studyRepository.buildStudySessionQueue(
                    includeNewWords = includeNewWords,
                    includeDueReviews = includeDueReviews,
                    mistakeBookOnly = mistakeBookOnly
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _sessionState.update { it.copy(isLoading = false, error = "读取学习队列失败，请重试。") }
                return@launch
            }
            val nowMs = System.currentTimeMillis()
            _sessionState.value = ActiveStudySessionUiState(
                isInSession = builtQueue.isNotEmpty(),
                isLoading = false,
                queue = builtQueue,
                completedCount = 0,
                totalInitialCount = builtQueue.size,
                isDefinitionRevealed = false,
                showExampleChinese = settings.showBilingualExamples,
                sessionCompletedBanner = builtQueue.isEmpty(),
                cardShownTimestampMs = nowMs,
                cardRevealedTimestampMs = null
            )
            builtQueue.firstOrNull()?.let { firstCard ->
                playBeforeAnswer(firstCard, settings)
            }
            prewarmUpcoming(builtQueue.drop(1), settings)
        }
    }

    fun clearError() {
        _sessionState.update { it.copy(error = null) }
    }

    fun exitSession() {
        if (_sessionState.value.isSaving) return
        pronunciationPlayer.stop()
        _sessionState.update { it.copy(isInSession = false, sessionCompletedBanner = false) }
    }

    fun revealCard() {
        val state = _sessionState.value
        if (!state.isInSession || state.isDefinitionRevealed) return
        val nowMs = System.currentTimeMillis()
        val current = state.currentCard
        _sessionState.update {
            it.copy(
                isDefinitionRevealed = true,
                cardRevealedTimestampMs = it.cardRevealedTimestampMs ?: nowMs
            )
        }
        val settings = settingsState.value
        if (current != null) {
            pronunciationPlayer.speakSequence(
                answerPronunciation(current.snapshot.word, settings),
                settings.voice(),
                settings.speechRate
            )
        }
    }

    fun toggleExampleChinese() {
        _sessionState.update { it.copy(showExampleChinese = !it.showExampleChinese) }
    }

    fun speakWord(text: String, useUsAccent: Boolean = settingsState.value.preferUsPronunciation) {
        val settings = settingsState.value
        pronunciationPlayer.speak(text, settings.voice(useUsAccent), settings.speechRate)
    }

    private fun playBeforeAnswer(card: StudySessionCard, settings: UserLearningSettings) {
        pronunciationPlayer.speak(
            card.snapshot.word.word,
            settings.voice(),
            settings.speechRate,
            settings.automaticWordBeforeRepeats
        )
    }

    private fun prewarmUpcoming(cards: List<StudySessionCard>, settings: UserLearningSettings) {
        val audioTexts = cards.take(3).flatMap { card ->
            buildList {
                add(card.snapshot.word.word)
                if (settings.autoPlayExampleAudio || settings.sentenceAudio) {
                    card.snapshot.word.firstSpokenExample()?.let(::add)
                }
            }
        }
        pronunciationPlayer.prewarm(audioTexts, settings.voice())
    }

    private fun UserLearningSettings.voice(useUs: Boolean = preferUsPronunciation) =
        PronunciationVoice(if (useUs) PronunciationAccent.US else PronunciationAccent.UK, malePronunciation)

    fun toggleCurrentWordFavorite() {
        val current = _sessionState.value.currentCard ?: return
        viewModelScope.launch {
            val isFavNow = wordbookRepository.toggleFavorite(current.snapshot.word.id)
            _sessionState.update { state ->
                val updatedQueue = state.queue.map { c ->
                    if (c.snapshot.word.id == current.snapshot.word.id) {
                        c.copy(snapshot = c.snapshot.copy(isFavorite = isFavNow))
                    } else {
                        c
                    }
                }
                state.copy(queue = updatedQueue)
            }
        }
    }

    fun markCurrentWordMastered() {
        val state = _sessionState.value
        val current = state.currentCard ?: return
        val nowMs = System.currentTimeMillis()
        val duration = (nowMs - state.cardShownTimestampMs).coerceIn(200L, 120_000L)
        saveFeedback {
            studyRepository.markWordMastered(
                wordId = current.snapshot.word.id,
                isMastered = true,
                studyDurationMs = duration
            )
            advanceQueue(requeuedCard = null, delayCards = 0)
        }
    }

    fun submitRating(rating: ReviewRating) {
        val state = _sessionState.value
        val current = state.currentCard ?: return
        val nowMs = System.currentTimeMillis()
        val recallLatency = ((state.cardRevealedTimestampMs ?: nowMs) - state.cardShownTimestampMs).coerceIn(100L, 60_000L)
        val totalDuration = (nowMs - state.cardShownTimestampMs).coerceIn(200L, 180_000L)

        saveFeedback {
            val requeued = studyRepository.submitCardFeedback(
                card = current,
                rating = rating,
                recallLatencyMs = recallLatency,
                studyDurationMs = totalDuration
            )
            val delay = when (rating) {
                ReviewRating.FORGOT -> 3
                ReviewRating.VAGUE -> 5
                ReviewRating.KNOWN -> 0
            }
            advanceQueue(requeuedCard = requeued, delayCards = delay)
        }
    }

    private fun saveFeedback(save: suspend () -> Unit) {
        val state = _sessionState.value
        if (!state.isInSession || state.isSaving) return
        _sessionState.update { it.copy(isSaving = true, error = null) }
        viewModelScope.launch {
            try {
                save()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _sessionState.update { it.copy(error = "学习反馈未能保存，请重试。") }
            } finally {
                _sessionState.update { it.copy(isSaving = false) }
            }
        }
    }

    private fun advanceQueue(requeuedCard: StudySessionCard?, delayCards: Int) {
        val settings = settingsState.value
        val oldQueue = _sessionState.value.queue
        if (oldQueue.isEmpty()) return

        val remaining = oldQueue.drop(1).toMutableList()
        val nextCompleted = if (requeuedCard == null) {
            _sessionState.value.completedCount + 1
        } else {
            remaining.add(reinforcementInsertIndex(remaining.size, delayCards), requeuedCard)
            _sessionState.value.completedCount
        }

        val nowMs = System.currentTimeMillis()
        _sessionState.value = _sessionState.value.copy(
            isInSession = remaining.isNotEmpty(),
            queue = remaining,
            completedCount = nextCompleted,
            isDefinitionRevealed = false,
            sessionCompletedBanner = remaining.isEmpty(),
            cardShownTimestampMs = nowMs,
            cardRevealedTimestampMs = null
        )

        pronunciationPlayer.stop()
        remaining.firstOrNull()?.let { playBeforeAnswer(it, settings) }
        prewarmUpcoming(remaining.drop(1), settings)
    }
}


private fun VocabularyWord.firstSpokenExample(): String? =
    examples.firstOrNull { it.english.isNotBlank() }?.english

internal fun answerPronunciation(word: VocabularyWord, settings: UserLearningSettings): List<PronunciationUtterance> =
    buildList {
        if (settings.automaticWordAfterRepeats > 0) {
            add(PronunciationUtterance(word.word, settings.automaticWordAfterRepeats))
        }
        if (settings.autoPlayExampleAudio) {
            word.firstSpokenExample()?.let { add(PronunciationUtterance(it)) }
        }
    }

internal fun reinforcementInsertIndex(remainingCards: Int, delayCards: Int): Int =
    delayCards.coerceIn(0, remainingCards)
