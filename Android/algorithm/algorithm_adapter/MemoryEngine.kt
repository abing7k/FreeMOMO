package com.freemomo.algorithm

import com.freemomo.algorithm.model.MemoryState
import com.freemomo.algorithm.model.RecallPrediction
import com.freemomo.algorithm.model.ReviewPreferences
import com.freemomo.algorithm.model.ReviewRating
import com.freemomo.algorithm.model.ReviewSchedule
import com.freemomo.algorithm.model.Word
import java.time.Instant

/**
 * Core spaced-repetition memory engine contract for FreeMOMO.
 * Designed as a clean, standalone Kotlin/JVM interface independent of Android UI and database layers.
 */
interface MemoryEngine {
    fun initialize(word: Word): MemoryState

    fun estimateRecall(
        state: MemoryState,
        now: Instant
    ): RecallPrediction

    fun review(
        state: MemoryState,
        rating: ReviewRating,
        reviewedAt: Instant
    ): MemoryState

    fun schedule(
        state: MemoryState,
        preferences: ReviewPreferences
    ): ReviewSchedule
}
