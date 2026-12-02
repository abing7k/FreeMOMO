package com.freemomo.algorithm.dhp

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

/**
 * Difficulty-Halflife-Probability (DHP) memory dynamics model from:
 * Ye, Su, and Cao (2022), "A Stochastic Shortest Path Algorithm for Optimizing Spaced Repetition Scheduling",
 * ACM SIGKDD 2022 (MIT License, https://github.com/maimemo/SSP-MMC).
 */
object DhpModel {
    const val MIN_DIFFICULTY: Int = 1
    const val MAX_DIFFICULTY: Int = 18
    const val FORGET_DIFFICULTY_OFFSET: Int = 2

    /** Minimum half-life (~15 minutes in days) to guard against numerical underflow. */
    const val MIN_HALFLIFE_DAYS: Double = 15.0 / (24.0 * 60.0)

    /** Target mastered half-life from SSP-MMC simulation (360 days) and hard upper safety cap. */
    const val TARGET_MASTERED_HALFLIFE_DAYS: Double = 360.0
    const val MAX_HALFLIFE_DAYS: Double = 3650.0

    private val LN2: Double = ln(2.0)

    // Published DHP regression coefficients from maimemo/SSP-MMC (algo/main.cpp & model/utils.py)
    private val RECALL_INTERCEPT_EXP: Double = exp(3.81)
    private const val RECALL_DIFF_EXP: Double = -0.534
    private const val RECALL_HL_EXP: Double = -0.127
    private const val RECALL_FI_EXP: Double = 0.97

    private val FORGET_INTERCEPT_EXP: Double = exp(-0.041)
    private const val FORGET_DIFF_EXP: Double = -0.041
    private const val FORGET_HL_EXP: Double = 0.377
    private const val FORGET_FI_EXP: Double = -0.227

    fun clampDifficulty(difficulty: Int): Int =
        difficulty.coerceIn(MIN_DIFFICULTY, MAX_DIFFICULTY)

    fun clampHalfLife(halfLifeDays: Double): Double {
        if (halfLifeDays.isNaN() || halfLifeDays <= 0.0) return MIN_HALFLIFE_DAYS
        if (halfLifeDays.isInfinite()) return MAX_HALFLIFE_DAYS
        return halfLifeDays.coerceIn(MIN_HALFLIFE_DAYS, MAX_HALFLIFE_DAYS)
    }

    fun clampProbability(p: Double): Double {
        if (p.isNaN()) return 0.5
        return p.coerceIn(0.0001, 0.9999)
    }

    /**
     * Initial memory half-life h0(d) = -1 / log2(max(0.925 - 0.05 * d, 0.025)).
     */
    fun initialHalfLifeDays(difficulty: Int, personalFactor: Double = 1.0): Double {
        val d = clampDifficulty(difficulty)
        val safeFactor = if (personalFactor.isFinite()) personalFactor.coerceIn(0.5, 2.0) else 1.0
        val p0 = max(0.925 - 0.05 * d, 0.025)
        val raw = (-1.0 / (ln(p0) / LN2)) * safeFactor
        return clampHalfLife(raw)
    }

    /**
     * Instantaneous recall probability R(deltaT, h) = 2^(-deltaT / h).
     */
    fun recallProbability(elapsedDays: Double, halfLifeDays: Double): Double {
        val safeElapsed = if (elapsedDays.isFinite()) max(0.0, elapsedDays) else 0.0
        val h = clampHalfLife(halfLifeDays)
        if (safeElapsed == 0.0) return 1.0
        val p = 2.0.pow(-safeElapsed / h)
        return p.coerceIn(0.0, 1.0)
    }

    /** DHP half-life transition after successful recall (r = 1). */
    fun nextRecallHalfLifeDays(
        halfLifeDays: Double,
        recallProbability: Double,
        difficulty: Int,
        personalFactor: Double = 1.0
    ): Double {
        val h = clampHalfLife(halfLifeDays)
        val p = clampProbability(recallProbability)
        val d = clampDifficulty(difficulty).toDouble()
        // personalFactor is a FreeMOMO extension. At 1.0 this is the published DHP equation.
        val factor = if (personalFactor.isFinite()) personalFactor.coerceIn(0.5, 2.0) else 1.0
        val gain = factor * RECALL_INTERCEPT_EXP *
            d.pow(RECALL_DIFF_EXP) *
            h.pow(RECALL_HL_EXP) *
            (1.0 - p).pow(RECALL_FI_EXP)
        return clampHalfLife(h * (1.0 + gain))
    }

    /** DHP half-life transition after forgetting (r = 0). */
    fun nextForgetHalfLifeDays(
        halfLifeDays: Double,
        recallProbability: Double,
        difficulty: Int
    ): Double {
        val h = clampHalfLife(halfLifeDays)
        val p = clampProbability(recallProbability)
        val d = clampDifficulty(difficulty).toDouble()
        val raw = FORGET_INTERCEPT_EXP *
            d.pow(FORGET_DIFF_EXP) *
            h.pow(FORGET_HL_EXP) *
            (1.0 - p).pow(FORGET_FI_EXP)
        return clampHalfLife(raw)
    }

    /** FreeMOMO's intermediate transition for its additional "模糊" (VAGUE) feedback tier. */
    fun nextVagueHalfLifeDays(
        halfLifeDays: Double,
        recallProbability: Double,
        difficulty: Int,
        personalFactor: Double = 1.0
    ): Double {
        val hForget = nextForgetHalfLifeDays(halfLifeDays, recallProbability, difficulty)
        val hRecall = nextRecallHalfLifeDays(halfLifeDays, recallProbability, difficulty, personalFactor)
        val h = clampHalfLife(halfLifeDays)
        val blended = 0.50 * h + 0.32 * hForget + 0.18 * hRecall
        val lower = hForget * 1.15 + 1e-4
        val upper = max(lower + 1e-4, hRecall * 0.72)
        return clampHalfLife(blended.coerceIn(lower, upper))
    }
}
