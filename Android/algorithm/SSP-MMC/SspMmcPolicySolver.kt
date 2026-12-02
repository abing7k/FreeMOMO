package com.freemomo.algorithm.sspmmc

import com.freemomo.algorithm.dhp.DhpModel
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Optimal spaced-repetition policy solver implementing Stochastic-Shortest-Path
 * Minimize-Memorization-Cost (SSP-MMC) from maimemo/SSP-MMC/algo/main.cpp (MIT License).
 *
 * Solves the Bellman optimality equation backward across difficulty d = 18..1 and geometric
 * half-life grid h_k = 1.05^(k + MIN_INDEX) to minimize total expected review cost to reach
 * long-term mastery (h >= ~360 days).
 */
class SspMmcPolicySolver(
    val recallCost: Double = 3.0,
    val forgetCost: Double = 9.0,
    private val maxIterationsPerDifficulty: Int = 600,
    private val convergenceEpsilon: Double = 1e-3
) {
    companion object {
        const val MIN_INDEX: Int = -30
        const val MAX_INDEX: Int = 122
        const val GRID_SIZE: Int = MAX_INDEX - MIN_INDEX // 152 states: ~0.23d .. ~366.8d
        const val BASE: Double = 1.05
        private val LN_BASE: Double = ln(BASE)
        private val MAX_SEARCH_RATIO: Double = ln(0.30) / ln(0.50) // ~1.737 * halflife

        val DEFAULT: SspMmcPolicySolver by lazy { SspMmcPolicySolver() }
    }

    data class PolicyPoint(
        val optimalIntervalDays: Int,
        val targetRecallProbability: Double,
        val expectedRemainingCost: Double
    )

    private val halfLifeGrid = DoubleArray(GRID_SIZE) { i ->
        BASE.pow((i + MIN_INDEX).toDouble())
    }

    // Indexed by [difficulty - 1][hIndex]
    private val optimalIntervals = Array(DhpModel.MAX_DIFFICULTY) { IntArray(GRID_SIZE) { 1 } }
    private val optimalRecalls = Array(DhpModel.MAX_DIFFICULTY) { DoubleArray(GRID_SIZE) { 0.85 } }
    private val expectedCosts = Array(DhpModel.MAX_DIFFICULTY) { DoubleArray(GRID_SIZE) { 2000.0 } }

    init {
        solveBellmanPolicy()
    }

    fun halfLifeToIndex(halfLifeDays: Double): Int {
        val h = DhpModel.clampHalfLife(halfLifeDays)
        val rawIdx = (ln(h) / LN_BASE).roundToInt() - MIN_INDEX
        return rawIdx.coerceIn(0, GRID_SIZE - 1)
    }

    fun indexToHalfLife(index: Int): Double =
        halfLifeGrid[index.coerceIn(0, GRID_SIZE - 1)]

    fun lookup(difficulty: Int, halfLifeDays: Double): PolicyPoint {
        val dIdx = DhpModel.clampDifficulty(difficulty) - 1
        val hIdx = halfLifeToIndex(halfLifeDays)
        if (hIdx >= GRID_SIZE - 1) {
            val masteredInterval = max(180, halfLifeDays.roundToInt().coerceAtMost(365))
            return PolicyPoint(
                optimalIntervalDays = masteredInterval,
                targetRecallProbability = DhpModel.recallProbability(masteredInterval.toDouble(), halfLifeDays),
                expectedRemainingCost = 0.0
            )
        }
        return PolicyPoint(
            optimalIntervalDays = optimalIntervals[dIdx][hIdx].coerceAtLeast(1),
            targetRecallProbability = optimalRecalls[dIdx][hIdx],
            expectedRemainingCost = expectedCosts[dIdx][hIdx]
        )
    }

    private fun solveBellmanPolicy() {
        for (d in 1..DhpModel.MAX_DIFFICULTY) {
            for (i in 0 until GRID_SIZE - 1) {
                expectedCosts[d - 1][i] = 2000.0
            }
            expectedCosts[d - 1][GRID_SIZE - 1] = 0.0
            optimalIntervals[d - 1][GRID_SIZE - 1] = 360
            optimalRecalls[d - 1][GRID_SIZE - 1] = 0.5
        }

        // Backward induction over difficulty: forgetting transitions d -> min(d + 2, 18),
        // so higher difficulties are closed-form independent of lower difficulties.
        for (d in DhpModel.MAX_DIFFICULTY downTo 1) {
            val forgetDiffIdx = min(d - 1 + DhpModel.FORGET_DIFFICULTY_OFFSET, DhpModel.MAX_DIFFICULTY - 1)
            for (iter in 0 until maxIterationsPerDifficulty) {
                var maxDelta = 0.0
                for (hIdx in GRID_SIZE - 2 downTo 0) {
                    val h = halfLifeGrid[hIdx]
                    val maxInterval = max(1, (h * MAX_SEARCH_RATIO).roundToInt())

                    var bestCost = expectedCosts[d - 1][hIdx]
                    var bestInterval = optimalIntervals[d - 1][hIdx]
                    var bestRecall = optimalRecalls[d - 1][hIdx]

                    for (ivl in maxInterval downTo 1) {
                        val pRecall = 2.0.pow(-ivl.toDouble() / h)
                        val recallH = DhpModel.nextRecallHalfLifeDays(h, pRecall, d, 1.0)
                        val forgetH = DhpModel.nextForgetHalfLifeDays(h, pRecall, d)
                        val recallIdx = min(halfLifeToIndex(recallH), GRID_SIZE - 1)
                        val forgetIdx = max(halfLifeToIndex(forgetH), 0)

                        val candidateCost = pRecall * (expectedCosts[d - 1][recallIdx] + recallCost) +
                            (1.0 - pRecall) * (expectedCosts[forgetDiffIdx][forgetIdx] + forgetCost)

                        if (candidateCost < bestCost) {
                            bestCost = candidateCost
                            bestInterval = ivl
                            bestRecall = pRecall
                        }
                    }

                    val delta = kotlin.math.abs(expectedCosts[d - 1][hIdx] - bestCost)
                    if (delta > maxDelta) maxDelta = delta
                    expectedCosts[d - 1][hIdx] = bestCost
                    optimalIntervals[d - 1][hIdx] = bestInterval
                    optimalRecalls[d - 1][hIdx] = bestRecall
                }
                if (maxDelta < convergenceEpsilon && iter > 5) {
                    break
                }
            }
        }
    }
}
