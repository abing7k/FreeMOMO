package com.freemomo.algorithm.adapter

import com.freemomo.algorithm.MemoryEngine
import com.freemomo.algorithm.dhp.DhpModel
import com.freemomo.algorithm.model.MemoryState
import com.freemomo.algorithm.model.RecallPrediction
import com.freemomo.algorithm.model.ReviewHistoryEntry
import com.freemomo.algorithm.model.ReviewPreferences
import com.freemomo.algorithm.model.ReviewRating
import com.freemomo.algorithm.model.ReviewSchedule
import com.freemomo.algorithm.model.Word
import com.freemomo.algorithm.sspmmc.SspMmcPolicySolver
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * FreeMOMO adapter for the published DHP transitions and SSP-MMC interval policy.
 * Three-tier feedback, same-day practice, and personal-factor adjustments are product extensions.
 */
class SspMmcMemoryEngine(
    private val policySolver: SspMmcPolicySolver = SspMmcPolicySolver.DEFAULT
) : MemoryEngine {

    companion object {
        private const val SECONDS_PER_DAY: Double = 86_400.0
        private val LN2: Double = ln(2.0)
    }

    override fun initialize(word: Word): MemoryState {
        // The wordbook difficulty enters the published DHP difficulty range directly.
        val clampedWordDiff = DhpModel.clampDifficulty(word.baseDifficulty)
        val initialHalfLife = DhpModel.initialHalfLifeDays(clampedWordDiff, 1.0)
        return MemoryState(
            wordId = word.id,
            halfLifeDays = initialHalfLife,
            difficulty = clampedWordDiff,
            repetitions = 0,
            lapses = 0,
            consecutiveKnown = 0,
            masteryLevel = computeMasteryLevel(initialHalfLife, isMastered = false),
            isMastered = false,
            isSuspended = false,
            firstLearnedAt = null,
            lastReviewedAt = null,
            lastRating = null,
            personalFactor = 1.0,
            history = emptyList()
        )
    }

    override fun estimateRecall(
        state: MemoryState,
        now: Instant
    ): RecallPrediction {
        if (state.isMastered) {
            val elapsed = elapsedDaysBetween(state.lastReviewedAt, now)
            return RecallPrediction(
                wordId = state.wordId,
                recallProbability = DhpModel.recallProbability(elapsed, 365.0),
                elapsedDays = elapsed,
                halfLifeDays = max(state.halfLifeDays, 365.0),
                urgencyScore = 0.0
            )
        }
        val last = state.lastReviewedAt
        if (last == null) {
            return RecallPrediction(
                wordId = state.wordId,
                recallProbability = 1.0,
                elapsedDays = 0.0,
                halfLifeDays = DhpModel.clampHalfLife(state.halfLifeDays),
                urgencyScore = 0.0
            )
        }
        val elapsedDays = elapsedDaysBetween(last, now)
        val h = DhpModel.clampHalfLife(state.halfLifeDays)
        val p = DhpModel.recallProbability(elapsedDays, h)
        // Urgency combines forgetting risk (1 - p) with word difficulty tie-breaking
        val urgency = (1.0 - p) + (state.difficulty.coerceIn(1, 18) * 0.005)
        return RecallPrediction(
            wordId = state.wordId,
            recallProbability = p,
            elapsedDays = elapsedDays,
            halfLifeDays = h,
            urgencyScore = urgency
        )
    }

    override fun review(
        state: MemoryState,
        rating: ReviewRating,
        reviewedAt: Instant
    ): MemoryState {
        val currentH = DhpModel.clampHalfLife(state.halfLifeDays)
        val currentD = DhpModel.clampDifficulty(state.difficulty)
        val factor = if (state.personalFactor.isFinite()) state.personalFactor.coerceIn(0.5, 2.0) else 1.0
        val isFirstStudy = state.lastReviewedAt == null || (state.repetitions == 0 && state.lapses == 0)

        val elapsedDays = if (state.lastReviewedAt == null) {
            0.0
        } else {
            elapsedDaysBetween(state.lastReviewedAt, reviewedAt)
        }

        val predictedRecall = if (isFirstStudy) {
            1.0
        } else {
            DhpModel.recallProbability(elapsedDays, currentH)
        }

        val nextH: Double
        val nextD: Int
        val nextReps: Int
        val nextLapses: Int
        val nextConsecutiveKnown: Int

        when (rating) {
            ReviewRating.KNOWN -> {
                nextH = if (isFirstStudy) {
                    DhpModel.initialHalfLifeDays(currentD, factor)
                } else {
                    DhpModel.nextRecallHalfLifeDays(currentH, predictedRecall, currentD, factor)
                }
                nextConsecutiveKnown = state.consecutiveKnown + 1
                nextD = if (!isFirstStudy && nextConsecutiveKnown >= 3 && nextConsecutiveKnown % 2 == 1) {
                    max(DhpModel.MIN_DIFFICULTY, currentD - 1)
                } else {
                    currentD
                }
                nextReps = state.repetitions + 1
                nextLapses = state.lapses
            }

            ReviewRating.VAGUE -> {
                nextH = if (isFirstStudy) {
                    DhpModel.initialHalfLifeDays(currentD, factor)
                } else {
                    DhpModel.nextVagueHalfLifeDays(currentH, predictedRecall, currentD, factor)
                }
                nextConsecutiveKnown = 0
                nextD = if (isFirstStudy) currentD else min(DhpModel.MAX_DIFFICULTY, currentD + 1)
                nextReps = state.repetitions + 1
                nextLapses = state.lapses
            }

            ReviewRating.FORGOT -> {
                nextH = if (isFirstStudy) {
                    DhpModel.initialHalfLifeDays(currentD, factor)
                } else {
                    DhpModel.nextForgetHalfLifeDays(currentH, predictedRecall, currentD)
                }
                nextConsecutiveKnown = 0
                nextD = if (isFirstStudy) currentD else {
                    min(DhpModel.MAX_DIFFICULTY, currentD + DhpModel.FORGET_DIFFICULTY_OFFSET)
                }
                nextReps = 0
                nextLapses = state.lapses + 1
            }
        }

        val reachedMastery = state.isMastered && rating == ReviewRating.KNOWN ||
            (rating == ReviewRating.KNOWN && nextH >= DhpModel.TARGET_MASTERED_HALFLIFE_DAYS)
        val masteryScore = computeMasteryLevel(nextH, reachedMastery)

        val traceEntry = ReviewHistoryEntry(
            rating = rating,
            reviewedAtEpochMs = reviewedAt.toEpochMilli(),
            elapsedDays = elapsedDays,
            predictedRecall = if (isFirstStudy) 1.0 else DhpModel.recallProbability(elapsedDays, currentH),
            halfLifeAfterDays = nextH,
            difficultyAfter = nextD
        )

        return state.copy(
            halfLifeDays = nextH,
            difficulty = nextD,
            repetitions = nextReps,
            lapses = nextLapses,
            consecutiveKnown = nextConsecutiveKnown,
            masteryLevel = masteryScore,
            isMastered = reachedMastery,
            firstLearnedAt = state.firstLearnedAt ?: reviewedAt,
            lastReviewedAt = reviewedAt,
            lastRating = rating,
            history = state.history + traceEntry
        )
    }

    override fun schedule(
        state: MemoryState,
        preferences: ReviewPreferences
    ): ReviewSchedule {
        val anchor = state.lastReviewedAt ?: Instant.now()
        val maxCap = preferences.maxIntervalDays.coerceIn(1, 3650)

        if (state.isMastered) {
            val masteredDays = min(365, maxCap)
            val due = computeNextStudyDayStart(anchor, masteredDays, preferences)
            return ReviewSchedule(
                wordId = state.wordId,
                intervalDays = masteredDays,
                nextReviewAt = due,
                requeueInSameSession = false,
                intraSessionDelayCards = 0,
                expectedRecallAtDue = DhpModel.recallProbability(masteredDays.toDouble(), 365.0),
                expectedRemainingCost = 0.0,
                displayLabel = "已熟知"
            )
        }

        val policyPoint = policySolver.lookup(state.difficulty, state.halfLifeDays)
        // Default preferences use the upstream SSP-MMC policy interval without adjustment.
        val safeTargetR = preferences.targetRetention.coerceIn(0.70, 0.96)
        val retentionThresholdInterval = (-state.halfLifeDays * (ln(safeTargetR) / LN2)).roundToInt().coerceAtLeast(1)
        val factorScale = preferences.personalMemoryFactor.coerceIn(0.55, 1.85)
        val usesDefaultPolicy = safeTargetR == 0.86 && factorScale == 1.0

        val rawInterval = when (state.lastRating) {
            ReviewRating.FORGOT -> 1
            ReviewRating.VAGUE -> {
                val blended = (0.65 * policyPoint.optimalIntervalDays + 0.35 * retentionThresholdInterval) * 0.75
                blended.roundToInt().coerceIn(1, max(2, (state.halfLifeDays * 0.9).roundToInt()))
            }
            ReviewRating.KNOWN, null -> {
                if (usesDefaultPolicy) {
                    policyPoint.optimalIntervalDays
                } else {
                    val blended = (0.70 * policyPoint.optimalIntervalDays + 0.30 * retentionThresholdInterval) * factorScale
                    max(1, blended.roundToInt())
                }
            }
        }.coerceIn(1, maxCap)

        val requeueToday = state.lastRating == ReviewRating.FORGOT || state.lastRating == ReviewRating.VAGUE
        val delayCards = when (state.lastRating) {
            ReviewRating.FORGOT -> 3
            ReviewRating.VAGUE -> 5
            else -> 0
        }
        val dueInstant = computeNextStudyDayStart(anchor, rawInterval, preferences)
        val expectedRecall = DhpModel.recallProbability(rawInterval.toDouble(), state.halfLifeDays)
        val label = if (requeueToday) {
            "今日 / ${rawInterval} 天后"
        } else {
            "${rawInterval} 天后"
        }

        return ReviewSchedule(
            wordId = state.wordId,
            intervalDays = rawInterval,
            nextReviewAt = dueInstant,
            requeueInSameSession = requeueToday,
            intraSessionDelayCards = delayCards,
            expectedRecallAtDue = expectedRecall,
            expectedRemainingCost = policyPoint.expectedRemainingCost,
            displayLabel = label
        )
    }

    /**
     * Previews schedules for all 3 feedback ratings without mutating persistence,
     * guaranteeing monotonic interval ordering FORGOT <= VAGUE <= KNOWN on the UI buttons.
     */
    fun previewAllRatings(
        state: MemoryState,
        now: Instant,
        preferences: ReviewPreferences
    ): Map<ReviewRating, ReviewSchedule> {
        val stateWithFactor = state.copy(personalFactor = preferences.personalMemoryFactor)
        val forgotSchedule = schedule(review(stateWithFactor, ReviewRating.FORGOT, now), preferences)
        val vagueRaw = schedule(review(stateWithFactor, ReviewRating.VAGUE, now), preferences)
        val knownRaw = schedule(review(stateWithFactor, ReviewRating.KNOWN, now), preferences)

        val maxCap = preferences.maxIntervalDays.coerceIn(1, 3650)
        val vagueDays = max(forgotSchedule.intervalDays, vagueRaw.intervalDays).coerceAtMost(maxCap)
        val knownDays = max(vagueDays + 1, knownRaw.intervalDays).coerceAtMost(maxCap)

        val adjustedVague = vagueRaw.copy(
            intervalDays = vagueDays,
            nextReviewAt = computeNextStudyDayStart(now, vagueDays, preferences),
            displayLabel = "今日 / $vagueDays 天后"
        )
        val adjustedKnown = knownRaw.copy(
            intervalDays = knownDays,
            nextReviewAt = computeNextStudyDayStart(now, knownDays, preferences),
            displayLabel = "$knownDays 天后"
        )
        return mapOf(
            ReviewRating.KNOWN to adjustedKnown,
            ReviewRating.VAGUE to adjustedVague,
            ReviewRating.FORGOT to forgotSchedule
        )
    }

    /**
     * Marks a word directly as long-term mastered ("熟知").
     */
    fun markMastered(state: MemoryState, now: Instant): MemoryState =
        state.copy(
            halfLifeDays = DhpModel.TARGET_MASTERED_HALFLIFE_DAYS,
            masteryLevel = 100,
            isMastered = true,
            firstLearnedAt = state.firstLearnedAt ?: now,
            lastReviewedAt = now,
            lastRating = ReviewRating.KNOWN
        )

    /**
     * Reconstructs [MemoryState] deterministically from a word and ordered review events
     * (used for WebDAV multi-device conflict replay and historical data recovery).
     */
    fun reconstructFromHistory(
        word: Word,
        events: List<Pair<ReviewRating, Instant>>,
        personalFactor: Double = 1.0
    ): MemoryState {
        var current = initialize(word).copy(personalFactor = personalFactor)
        events.sortedBy { it.second }.forEach { (rating, ts) ->
            current = review(current, rating, ts)
        }
        return current
    }

    private fun elapsedDaysBetween(earlier: Instant?, later: Instant): Double {
        if (earlier == null) return 0.0
        val seconds = Duration.between(earlier, later).toMillis() / 1000.0
        return max(0.0, seconds / SECONDS_PER_DAY)
    }

    private fun computeNextStudyDayStart(
        anchor: Instant,
        intervalDays: Int,
        preferences: ReviewPreferences
    ): Instant {
        val rollover = preferences.dayRolloverHour.coerceIn(0, 12)
        val zoned = ZonedDateTime.ofInstant(anchor, preferences.zoneId)
        val logicalDate = if (zoned.hour < rollover) {
            zoned.toLocalDate().minusDays(1)
        } else {
            zoned.toLocalDate()
        }
        val targetDate = logicalDate.plusDays(intervalDays.toLong())
        return targetDate.atTime(rollover, 0).atZone(preferences.zoneId).toInstant()
    }

    private fun computeMasteryLevel(halfLifeDays: Double, isMastered: Boolean): Int {
        if (isMastered || halfLifeDays >= DhpModel.TARGET_MASTERED_HALFLIFE_DAYS) return 100
        // Logarithmic mapping from [0.25d .. 360d] -> [5 .. 95]
        val normalized = (ln(max(0.25, halfLifeDays)) - ln(0.25)) / (ln(360.0) - ln(0.25))
        return (5 + normalized * 90.0).roundToInt().coerceIn(1, 99)
    }
}
