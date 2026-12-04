package com.freemomo.data.mapper

import com.freemomo.algorithm.dhp.DhpModel
import com.freemomo.algorithm.model.MemoryState
import com.freemomo.algorithm.model.ReviewPreferences
import com.freemomo.algorithm.model.ReviewPriority
import com.freemomo.algorithm.model.ReviewRating
import com.freemomo.algorithm.model.Word
import com.freemomo.database.entity.MemoryStateEntity
import com.freemomo.database.entity.UserSettingsEntity
import com.freemomo.database.entity.WordEntity
import com.freemomo.domain.model.AppThemeMode
import com.freemomo.domain.model.StudyMode
import com.freemomo.domain.model.UserLearningSettings
import com.freemomo.domain.model.VocabularyWord
import com.freemomo.domain.model.WordExample
import com.freemomo.domain.model.WordMemorySnapshot
import com.freemomo.domain.model.WordPhrase
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId

object EntityMappers {

    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    val prettyJson: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun WordEntity.toDomain(): VocabularyWord = VocabularyWord(
        id = id,
        word = word,
        phoneticUk = phoneticUk,
        phoneticUs = phoneticUs,
        partOfSpeech = partOfSpeech,
        chineseDefinition = chineseDefinition,
        englishDefinition = englishDefinition,
        examples = runCatching { json.decodeFromString<List<WordExample>>(examplesJson) }.getOrDefault(emptyList()),
        phrases = runCatching { json.decodeFromString<List<WordPhrase>>(phrasesJson) }.getOrDefault(emptyList()),
        rootsAndAffixes = rootsAndAffixes,
        inflections = inflections,
        difficulty = difficulty,
        tags = runCatching { json.decodeFromString<List<String>>(tagsJson) }.getOrDefault(emptyList()),
        audioUriUk = audioUriUk,
        audioUriUs = audioUriUs,
        customNote = customNote,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs
    )

    fun VocabularyWord.toEntity(nowMs: Long, isCustom: Boolean = false): WordEntity = WordEntity(
        id = id.ifBlank { "w_${word.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_")}" },
        word = word.trim(),
        phoneticUk = phoneticUk.trim(),
        phoneticUs = phoneticUs.trim(),
        partOfSpeech = partOfSpeech.trim(),
        chineseDefinition = chineseDefinition.trim(),
        englishDefinition = englishDefinition.trim(),
        examplesJson = json.encodeToString(examples),
        phrasesJson = json.encodeToString(phrases),
        rootsAndAffixes = rootsAndAffixes.trim(),
        inflections = inflections.trim(),
        difficulty = difficulty.coerceIn(1, 10),
        tagsJson = json.encodeToString(tags),
        audioUriUk = audioUriUk,
        audioUriUs = audioUriUs,
        customNote = customNote,
        isCustom = isCustom,
        createdAtEpochMs = if (createdAtEpochMs > 0L) createdAtEpochMs else nowMs,
        updatedAtEpochMs = nowMs
    )

    fun VocabularyWord.toAlgorithmWord(): Word = Word(
        id = id,
        spelling = word,
        baseDifficulty = difficulty.coerceIn(1, 10)
    )

    fun MemoryStateEntity.toAlgorithmState(): MemoryState = MemoryState(
        wordId = wordId,
        halfLifeDays = halfLifeDays,
        difficulty = effectiveDifficulty,
        repetitions = repetitions,
        lapses = lapses,
        consecutiveKnown = consecutiveKnown,
        masteryLevel = masteryLevel,
        isMastered = isMastered,
        isSuspended = isSuspended,
        firstLearnedAt = firstLearnedAtEpochMs?.let(Instant::ofEpochMilli),
        lastReviewedAt = lastReviewedAtEpochMs?.let(Instant::ofEpochMilli),
        lastRating = lastRating?.let { r -> runCatching { ReviewRating.valueOf(r) }.getOrNull() },
        personalFactor = personalFactor
    )

    fun MemoryState.toEntity(
        nextReviewAtEpochMs: Long?,
        version: Long,
        updatedAtEpochMs: Long
    ): MemoryStateEntity = MemoryStateEntity(
        wordId = wordId,
        halfLifeDays = halfLifeDays,
        effectiveDifficulty = difficulty,
        repetitions = repetitions,
        lapses = lapses,
        consecutiveKnown = consecutiveKnown,
        masteryLevel = masteryLevel,
        isMastered = isMastered,
        isSuspended = isSuspended,
        firstLearnedAtEpochMs = firstLearnedAt?.toEpochMilli(),
        lastReviewedAtEpochMs = lastReviewedAt?.toEpochMilli(),
        nextReviewAtEpochMs = nextReviewAtEpochMs,
        lastRating = lastRating?.name,
        personalFactor = personalFactor,
        version = version,
        updatedAtEpochMs = updatedAtEpochMs
    )

    fun buildSnapshot(
        wordEntity: WordEntity,
        stateEntity: MemoryStateEntity?,
        isFavorite: Boolean,
        isMistake: Boolean,
        now: Instant = Instant.now()
    ): WordMemorySnapshot {
        val domainWord = wordEntity.toDomain()
        if (stateEntity == null) {
            return WordMemorySnapshot(
                word = domainWord,
                halfLifeDays = DhpModel.initialHalfLifeDays(domainWord.difficulty),
                effectiveDifficulty = domainWord.difficulty,
                repetitions = 0,
                lapses = 0,
                masteryLevel = 0,
                isMastered = false,
                isSuspended = false,
                isFavorite = isFavorite,
                isInMistakeBook = isMistake,
                recallProbability = 0.0,
                firstLearnedAtEpochMs = null,
                lastReviewedAtEpochMs = null,
                nextReviewAtEpochMs = null,
                lastRating = null
            )
        }
        val elapsedDays = stateEntity.lastReviewedAtEpochMs?.let { lastMs ->
            ((now.toEpochMilli() - lastMs).coerceAtLeast(0L)) / 86_400_000.0
        } ?: 0.0
        val recall = if (stateEntity.isMastered) {
            1.0
        } else {
            DhpModel.recallProbability(elapsedDays, stateEntity.halfLifeDays)
        }
        return WordMemorySnapshot(
            word = domainWord,
            halfLifeDays = stateEntity.halfLifeDays,
            effectiveDifficulty = stateEntity.effectiveDifficulty,
            repetitions = stateEntity.repetitions,
            lapses = stateEntity.lapses,
            masteryLevel = stateEntity.masteryLevel,
            isMastered = stateEntity.isMastered,
            isSuspended = stateEntity.isSuspended,
            isFavorite = isFavorite,
            isInMistakeBook = isMistake,
            recallProbability = recall,
            firstLearnedAtEpochMs = stateEntity.firstLearnedAtEpochMs,
            lastReviewedAtEpochMs = stateEntity.lastReviewedAtEpochMs,
            nextReviewAtEpochMs = stateEntity.nextReviewAtEpochMs,
            lastRating = stateEntity.lastRating?.let { runCatching { ReviewRating.valueOf(it) }.getOrNull() }
        )
    }

    fun UserLearningSettings.toReviewPreferences(zoneId: ZoneId = ZoneId.systemDefault()): ReviewPreferences =
        ReviewPreferences(
            dailyNewWordsGoal = dailyNewWordsGoal.coerceAtLeast(0),
            maxDailyReviews = if (unlimitedDailyReviews) Int.MAX_VALUE else maxDailyReviews.coerceAtLeast(1),
            newToReviewRatio = newToReviewRatio.coerceIn(0.05, 1.0),
            priority = reviewPriority,
            targetRetention = targetRetention.coerceIn(0.70, 0.96),
            personalMemoryFactor = personalMemoryFactor.coerceIn(0.55, 1.85),
            maxIntervalDays = 365,
            dayRolloverHour = dayRolloverHour.coerceIn(0, 12),
            zoneId = zoneId
        )

    fun UserLearningSettings.toEntity(nowMs: Long): UserSettingsEntity = UserSettingsEntity(
        singletonId = 1,
        activeWordbookId = activeWordbookId,
        dailyNewWordsGoal = dailyNewWordsGoal,
        maxDailyReviews = maxDailyReviews,
        unlimitedDailyReviews = unlimitedDailyReviews,
        newToReviewRatio = newToReviewRatio,
        reviewPriority = reviewPriority.name,
        studyMode = studyMode.name,
        preferUsPronunciation = preferUsPronunciation,
        autoPlayAudio = autoPlayAudio,
        combinedDailyGoal = combinedDailyGoal,
        showReviewIntervals = showReviewIntervals,
        allowVagueCompletion = allowVagueCompletion,
        speechRate = speechRate,
        audioBeforeCount = audioBeforeCount,
        audioAfterCount = audioAfterCount,
        sentenceAudio = sentenceAudio,
        wordAutoPlayOverride = wordAutoPlayOverride,
        autoPlayExampleAudio = autoPlayExampleAudio,
        malePronunciation = malePronunciation,
        googleOnlinePronunciation = googleOnlinePronunciation,
        reviewButtonOrder = orderedReviewButtons.joinToString(",") { it.name },
        randomAutoSelection = randomAutoSelection,
        showBilingualExamples = showBilingualExamples,
        dayRolloverHour = dayRolloverHour,
        themeMode = themeMode.name,
        personalMemoryFactor = personalMemoryFactor,
        targetRetention = targetRetention,
        updatedAtEpochMs = nowMs
    )

    fun UserSettingsEntity.toDomain(): UserLearningSettings = UserLearningSettings(
        activeWordbookId = activeWordbookId,
        dailyNewWordsGoal = dailyNewWordsGoal,
        maxDailyReviews = maxDailyReviews,
        unlimitedDailyReviews = unlimitedDailyReviews,
        newToReviewRatio = newToReviewRatio,
        reviewPriority = runCatching { ReviewPriority.valueOf(reviewPriority) }.getOrDefault(ReviewPriority.LOWEST_RECALL_FIRST),
        studyMode = runCatching { StudyMode.valueOf(studyMode) }.getOrDefault(StudyMode.EN_TO_ZH),
        preferUsPronunciation = preferUsPronunciation,
        autoPlayAudio = autoPlayAudio,
        combinedDailyGoal = combinedDailyGoal,
        showReviewIntervals = showReviewIntervals,
        allowVagueCompletion = allowVagueCompletion,
        speechRate = speechRate,
        audioBeforeCount = audioBeforeCount,
        audioAfterCount = audioAfterCount,
        sentenceAudio = sentenceAudio,
        wordAutoPlayOverride = wordAutoPlayOverride,
        autoPlayExampleAudio = autoPlayExampleAudio,
        malePronunciation = malePronunciation,
        googleOnlinePronunciation = googleOnlinePronunciation,
        reviewButtonOrder = reviewButtonOrder.split(',').mapNotNull { name ->
            ReviewRating.entries.find { it.name == name }
        },
        randomAutoSelection = randomAutoSelection,
        showBilingualExamples = showBilingualExamples,
        dayRolloverHour = dayRolloverHour,
        themeMode = runCatching { AppThemeMode.valueOf(themeMode) }.getOrDefault(AppThemeMode.SYSTEM),
        personalMemoryFactor = personalMemoryFactor,
        targetRetention = targetRetention,
        updatedAtEpochMs = updatedAtEpochMs
    )
}
