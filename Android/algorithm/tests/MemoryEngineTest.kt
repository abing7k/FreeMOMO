package com.freemomo.algorithm

import com.freemomo.algorithm.adapter.PersonalMemoryProfiler
import com.freemomo.algorithm.adapter.SspMmcMemoryEngine
import com.freemomo.algorithm.dhp.DhpModel
import com.freemomo.algorithm.model.PersonalMemoryProfile
import com.freemomo.algorithm.model.ReviewPreferences
import com.freemomo.algorithm.model.ReviewRating
import com.freemomo.algorithm.model.Word
import com.freemomo.algorithm.sspmmc.SspMmcPolicySolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class MemoryEngineTest {

    private val engine = SspMmcMemoryEngine()
    private val baseTime = Instant.parse("2026-12-01T10:00:00Z")

    @Test
    fun `initialize maps difficulty impact on starting half-life`() {
        val easyWord = Word(id = "w_easy", spelling = "apple", baseDifficulty = 1)
        val hardWord = Word(id = "w_hard", spelling = "sesquipedalian", baseDifficulty = 10)

        val easyState = engine.initialize(easyWord)
        val hardState = engine.initialize(hardWord)

        assertTrue("Easy word must have longer initial half-life than hard word", easyState.halfLifeDays > hardState.halfLifeDays)
        assertEquals(0, easyState.repetitions)
        assertFalse(easyState.isMastered)
    }

    @Test
    fun `DHP transition coefficients match the public SSP-MMC equations`() {
        assertEquals(1.763542174637443, DhpModel.initialHalfLifeDays(5), 1e-12)
        assertEquals(17.458896765898189, DhpModel.nextRecallHalfLifeDays(4.0, 0.8, 5), 1e-10)
        assertEquals(2.183629555072016, DhpModel.nextForgetHalfLifeDays(4.0, 0.8, 5), 1e-10)
    }

    @Test
    fun `first review initializes DHP state without an extra transition`() {
        val word = Word(id = "w_first", spelling = "first", baseDifficulty = 5)
        val expectedHalfLife = DhpModel.initialHalfLifeDays(5)

        ReviewRating.entries.forEach { rating ->
            val state = engine.review(engine.initialize(word), rating, baseTime)

            assertEquals(expectedHalfLife, state.halfLifeDays, 1e-12)
            assertEquals(5, state.difficulty)
        }
    }

    @Test
    fun `recall probability follows exponential half-life decay`() {
        val word = Word(id = "w1", spelling = "fast", baseDifficulty = 4)
        val initialized = engine.initialize(word)
        val reviewed = engine.review(initialized, ReviewRating.KNOWN, baseTime)
        val h = reviewed.halfLifeDays

        // At t = 0 -> R = 1.0
        val atZero = engine.estimateRecall(reviewed, baseTime)
        assertEquals(1.0, atZero.recallProbability, 1e-6)

        // At t = halfLife -> R = 0.5
        val atHalfLife = engine.estimateRecall(
            reviewed,
            baseTime.plusMillis((h * 86_400_000.0).toLong())
        )
        assertEquals(0.5, atHalfLife.recallProbability, 1e-2)

        // At t = 2 * halfLife -> R = 0.25
        val atDoubleHalfLife = engine.estimateRecall(
            reviewed,
            baseTime.plusMillis((2.0 * h * 86_400_000.0).toLong())
        )
        assertEquals(0.25, atDoubleHalfLife.recallProbability, 1e-2)
    }

    @Test
    fun `three-tier feedback records distinct outcomes and ordered preview intervals`() {
        val word = Word(id = "w2", spelling = "resilient", baseDifficulty = 5)
        var state = engine.initialize(word)
        state = engine.review(state, ReviewRating.KNOWN, baseTime)
        val reviewTime = baseTime.plus(Duration.ofDays(3))

        val forgotState = engine.review(state, ReviewRating.FORGOT, reviewTime)
        val vagueState = engine.review(state, ReviewRating.VAGUE, reviewTime)
        val knownState = engine.review(state, ReviewRating.KNOWN, reviewTime)

        assertTrue(forgotState.halfLifeDays.isFinite())
        assertTrue(vagueState.halfLifeDays.isFinite())
        assertTrue(knownState.halfLifeDays.isFinite())
        assertTrue("FORGOT must increment lapses and difficulty", forgotState.lapses == 1 && forgotState.difficulty > state.difficulty)

        val prefs = ReviewPreferences(zoneId = ZoneId.of("Asia/Shanghai"))
        val previews = engine.previewAllRatings(state, reviewTime, prefs)
        val forgotIvl = previews.getValue(ReviewRating.FORGOT).intervalDays
        val vagueIvl = previews.getValue(ReviewRating.VAGUE).intervalDays
        val knownIvl = previews.getValue(ReviewRating.KNOWN).intervalDays

        assertTrue("Scheduled intervals must satisfy FORGOT <= VAGUE < KNOWN", forgotIvl <= vagueIvl && vagueIvl < knownIvl)
        assertTrue(previews.getValue(ReviewRating.FORGOT).requeueInSameSession)
        assertTrue(previews.getValue(ReviewRating.VAGUE).requeueInSameSession)
        assertFalse(previews.getValue(ReviewRating.KNOWN).requeueInSameSession)
    }

    @Test
    fun `ssp-mmc Bellman policy solver produces positive monotonic intervals across half-lives`() {
        val solver = SspMmcPolicySolver.DEFAULT
        val pShort = solver.lookup(difficulty = 5, halfLifeDays = 1.5)
        val pMedium = solver.lookup(difficulty = 5, halfLifeDays = 15.0)
        val pLong = solver.lookup(difficulty = 5, halfLifeDays = 90.0)

        assertTrue(pShort.optimalIntervalDays >= 1)
        assertTrue(pMedium.optimalIntervalDays > pShort.optimalIntervalDays)
        assertTrue(pLong.optimalIntervalDays > pMedium.optimalIntervalDays)
        assertTrue("Remaining cost decreases as half-life approaches target", pLong.expectedRemainingCost < pShort.expectedRemainingCost)

        val word = Word(id = "w_policy", spelling = "policy", baseDifficulty = 5)
        val firstKnown = engine.review(engine.initialize(word), ReviewRating.KNOWN, baseTime)
        val defaultSchedule = engine.schedule(firstKnown, ReviewPreferences())
        assertEquals(
            solver.lookup(firstKnown.difficulty, firstKnown.halfLifeDays).optimalIntervalDays,
            defaultSchedule.intervalDays
        )
    }

    @Test
    fun `historical replay deterministically reconstructs identical memory state`() {
        val word = Word(id = "w_hist", spelling = "chronicle", baseDifficulty = 6)
        val t1 = Instant.parse("2026-11-01T08:00:00Z")
        val t2 = Instant.parse("2026-11-03T09:00:00Z")
        val t3 = Instant.parse("2026-11-08T09:30:00Z")
        val t4 = Instant.parse("2026-11-20T10:00:00Z")

        var direct = engine.initialize(word)
        direct = engine.review(direct, ReviewRating.KNOWN, t1)
        direct = engine.review(direct, ReviewRating.FORGOT, t2)
        direct = engine.review(direct, ReviewRating.VAGUE, t3)
        direct = engine.review(direct, ReviewRating.KNOWN, t4)

        // Feed shuffled history to verify deterministic timestamp sorting + replay
        val replayed = engine.reconstructFromHistory(
            word = word,
            events = listOf(
                ReviewRating.KNOWN to t4,
                ReviewRating.KNOWN to t1,
                ReviewRating.VAGUE to t3,
                ReviewRating.FORGOT to t2
            )
        )

        assertEquals(direct.halfLifeDays, replayed.halfLifeDays, 1e-9)
        assertEquals(direct.difficulty, replayed.difficulty)
        assertEquals(direct.repetitions, replayed.repetitions)
        assertEquals(direct.lapses, replayed.lapses)
        assertEquals(4, replayed.history.size)
    }

    @Test
    fun `day rollover at 04_00 AM and cross-timezone scheduling work accurately`() {
        val word = Word(id = "w_tz", spelling = "midnight", baseDifficulty = 4)
        val shanghaiZone = ZoneId.of("Asia/Shanghai")
        // 2026-12-02 02:30 AM Shanghai is still logical day 2026-12-01 (before 04:00 rollover)
        val lateNightShanghai = ZonedDateTime.of(2026, 12, 2, 2, 30, 0, 0, shanghaiZone).toInstant()

        val reviewed = engine.review(engine.initialize(word), ReviewRating.FORGOT, lateNightShanghai)
        val schedule = engine.schedule(
            reviewed,
            ReviewPreferences(dayRolloverHour = 4, zoneId = shanghaiZone)
        )

        assertEquals(1, schedule.intervalDays)
        val dueZoned = ZonedDateTime.ofInstant(schedule.nextReviewAt, shanghaiZone)
        // 1 logical day after 2026-12-01 is 2026-12-02 at 04:00 AM!
        assertEquals(2026, dueZoned.year)
        assertEquals(12, dueZoned.monthValue)
        assertEquals(2, dueZoned.dayOfMonth)
        assertEquals(4, dueZoned.hour)
    }

    @Test
    fun `extreme inputs and clock skew never produce NaN or crash`() {
        val extremeWord = Word(id = "w_ext", spelling = "extreme", baseDifficulty = 9999)
        var state = engine.initialize(extremeWord).copy(
            halfLifeDays = Double.NaN,
            difficulty = -999,
            personalFactor = Double.POSITIVE_INFINITY
        )

        // Clock skew: reviewedAt earlier than lastReviewedAt
        state = state.copy(lastReviewedAt = baseTime.plusSeconds(86400))
        val updated = engine.review(state, ReviewRating.KNOWN, baseTime)
        assertTrue(updated.halfLifeDays.isFinite() && updated.halfLifeDays > 0.0)
        assertTrue(updated.difficulty in DhpModel.MIN_DIFFICULTY..DhpModel.MAX_DIFFICULTY)

        // 60 consecutive KNOWN reviews over long intervals -> bounded and mastered
        var cur = engine.initialize(Word("w_long", "endure", 3))
        var ts = baseTime
        repeat(60) {
            cur = engine.review(cur, ReviewRating.KNOWN, ts)
            val sched = engine.schedule(cur, ReviewPreferences())
            assertTrue(sched.intervalDays in 1..365)
            ts = sched.nextReviewAt
        }
        assertTrue(cur.isMastered)
        assertEquals(100, cur.masteryLevel)

        // Personal profile bounds
        var profile = PersonalMemoryProfile()
        repeat(200) {
            profile = PersonalMemoryProfiler.updateProfile(profile, 0.2, ReviewRating.KNOWN)
        }
        assertTrue(profile.personalFactor in PersonalMemoryProfiler.MIN_PERSONAL_FACTOR..PersonalMemoryProfiler.MAX_PERSONAL_FACTOR)
    }
}
