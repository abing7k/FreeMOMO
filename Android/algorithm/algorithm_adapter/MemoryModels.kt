package com.freemomo.algorithm.model

import kotlinx.serialization.Contextual
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId

/**
 * Minimal algorithm-facing word descriptor so 02_algorithm stays 100% independent of Android & Room.
 */
data class Word(
    val id: String,
    val spelling: String,
    val baseDifficulty: Int = 5,
    val frequency: Double = 0.5
)

/**
 * Three-tier learner recall feedback matching FreeMOMO / Maimemo learning UX.
 */
@Serializable
enum class ReviewRating {
    /** Crisp active recall ("认识") */
    KNOWN,

    /** Effortful or hesitant partial recall ("模糊") */
    VAGUE,

    /** Failed recall / lapse ("忘记") */
    FORGOT
}

/**
 * Single immutable entry in a word's review trace, enabling full auditability and state replay.
 */
data class ReviewHistoryEntry(
    val rating: ReviewRating,
    val reviewedAtEpochMs: Long,
    val elapsedDays: Double,
    val predictedRecall: Double,
    val halfLifeAfterDays: Double,
    val difficultyAfter: Int
)

/**
 * Per-word memory state tracked by [com.freemomo.algorithm.MemoryEngine].
 */
data class MemoryState(
    val wordId: String,
    val halfLifeDays: Double,
    val difficulty: Int,
    val repetitions: Int = 0,
    val lapses: Int = 0,
    val consecutiveKnown: Int = 0,
    val masteryLevel: Int = 0,
    val isMastered: Boolean = false,
    val isSuspended: Boolean = false,
    val firstLearnedAt: Instant? = null,
    val lastReviewedAt: Instant? = null,
    val lastRating: ReviewRating? = null,
    val personalFactor: Double = 1.0,
    val history: List<ReviewHistoryEntry> = emptyList()
)

/**
 * Instantaneous recall probability prediction derived from exponential half-life decay R(t) = 2^(-t/h).
 */
data class RecallPrediction(
    val wordId: String,
    val recallProbability: Double,
    val elapsedDays: Double,
    val halfLifeDays: Double,
    val urgencyScore: Double
)

@Serializable
enum class ReviewPriority {
    LOWEST_RECALL_FIRST,
    OVERDUE_FIRST,
    DIFFICULTY_FIRST
}

/**
 * User-configurable scheduling preferences with ZERO artificial word cap.
 */
data class ReviewPreferences(
    val dailyNewWordsGoal: Int = 30,
    val maxDailyReviews: Int = Int.MAX_VALUE,
    val newToReviewRatio: Double = 0.33,
    val priority: ReviewPriority = ReviewPriority.LOWEST_RECALL_FIRST,
    val targetRetention: Double = 0.86,
    val personalMemoryFactor: Double = 1.0,
    val maxIntervalDays: Int = 365,
    val dayRolloverHour: Int = 4,
    val zoneId: ZoneId = ZoneId.systemDefault()
)

/**
 * Output schedule computed for a [MemoryState].
 */
data class ReviewSchedule(
    val wordId: String,
    val intervalDays: Int,
    val nextReviewAt: Instant,
    val requeueInSameSession: Boolean,
    val intraSessionDelayCards: Int,
    val expectedRecallAtDue: Double,
    val expectedRemainingCost: Double,
    val displayLabel: String
)

/**
 * Per-user adaptive memory profile updated online as reviews accumulate.
 */
@Serializable
data class PersonalMemoryProfile(
    val personalFactor: Double = 1.0,
    val emaRecallError: Double = 0.0,
    val evaluatedReviews: Int = 0
)
