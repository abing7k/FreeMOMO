package com.freemomo.algorithm.adapter

import com.freemomo.algorithm.dhp.DhpModel
import com.freemomo.algorithm.model.MemoryState
import com.freemomo.algorithm.model.PersonalMemoryProfile
import com.freemomo.algorithm.model.ReviewRating
import java.time.Instant
import kotlin.math.pow

/**
 * Adapts a user's personal memory factor online based on observed vs. predicted recall outcomes,
 * and computes empirical personal vs. Ebbinghaus forgetting curves for visualization.
 */
object PersonalMemoryProfiler {
    const val MIN_PERSONAL_FACTOR: Double = 0.55
    const val MAX_PERSONAL_FACTOR: Double = 1.85
    private const val LEARNING_RATE: Double = 0.035
    private const val EMA_ALPHA: Double = 0.10

    fun updateProfile(
        current: PersonalMemoryProfile,
        predictedRecall: Double,
        rating: ReviewRating
    ): PersonalMemoryProfile {
        val observedScore = when (rating) {
            ReviewRating.KNOWN -> 1.0
            ReviewRating.VAGUE -> 0.45
            ReviewRating.FORGOT -> 0.0
        }
        val safePred = predictedRecall.coerceIn(0.01, 0.99)
        val error = observedScore - safePred
        val newEma = (1.0 - EMA_ALPHA) * current.emaRecallError + EMA_ALPHA * error
        val adjustedFactor = (current.personalFactor + LEARNING_RATE * error)
            .coerceIn(MIN_PERSONAL_FACTOR, MAX_PERSONAL_FACTOR)
        return PersonalMemoryProfile(
            personalFactor = adjustedFactor,
            emaRecallError = newEma,
            evaluatedReviews = current.evaluatedReviews + 1
        )
    }

    /**
     * Computes the user's aggregate retention curve across [maxDays] (default 0..10 days ahead)
     * by averaging 2^(-dayOffset / h_i) over active learned words.
     * Returns values in [0.0, 1.0].
     */
    fun computeUserForgettingCurve(
        states: Collection<MemoryState>,
        maxDays: Int = 10,
        personalFactor: Double = 1.0
    ): List<Double> {
        val active = states.filter { !it.isSuspended && it.repetitions + it.lapses > 0 }
        if (active.isEmpty()) {
            // Cold-start curve using medium difficulty initial half-life scaled by personal factor
            val hDefault = DhpModel.initialHalfLifeDays(5, personalFactor) * 2.4
            return (0..maxDays).map { day ->
                if (day == 0) 1.0 else DhpModel.recallProbability(day.toDouble(), hDefault)
            }
        }
        return (0..maxDays).map { day ->
            if (day == 0) {
                1.0
            } else {
                val sum = active.sumOf { s ->
                    val effectiveH = if (s.isMastered) 365.0 else s.halfLifeDays
                    DhpModel.recallProbability(day.toDouble(), effectiveH)
                }
                (sum / active.size.toDouble()).coerceIn(0.0, 1.0)
            }
        }
    }

    /**
     * Classic Ebbinghaus unreviewed baseline retention curve R(t) = 1.84 / ((log10(t_min))^1.25 + 1.84)
     * evaluated at day offsets 0..maxDays (matching the ~33.7% @ 1d, ~27.8% @ 2d, ~25.4% @ 6d curve).
     */
    fun computeEbbinghausBaselineCurve(maxDays: Int = 10): List<Double> {
        return (0..maxDays).map { day ->
            if (day <= 0) {
                1.0
            } else {
                val minutes = day * 24.0 * 60.0
                val log10Min = kotlin.math.log10(minutes)
                val retention = 1.84 / (log10Min.pow(1.25) + 1.84)
                retention.coerceIn(0.0, 1.0)
            }
        }
    }
}
