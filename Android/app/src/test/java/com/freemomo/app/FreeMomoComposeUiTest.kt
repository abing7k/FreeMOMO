package com.freemomo.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.freemomo.app.ui.ResetDataDialog
import com.freemomo.algorithm.model.ReviewRating
import com.freemomo.algorithm.model.ReviewSchedule
import com.freemomo.domain.model.StudyMode
import com.freemomo.domain.model.StudySessionCard
import com.freemomo.domain.model.TodayDashboardOverview
import com.freemomo.domain.model.VocabularyWord
import com.freemomo.domain.model.WordExample
import com.freemomo.domain.model.WordMemorySnapshot
import com.freemomo.domain.model.WordbookCategory
import com.freemomo.domain.model.WordbookSummary
import com.freemomo.learning.ActiveStudySessionUiState
import com.freemomo.learning.ui.HomeDashboardScreen
import com.freemomo.learning.ui.StudySessionCardScreen
import com.freemomo.ui.components.ChoiceRow
import com.freemomo.ui.theme.FreeMomoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FreeMomoComposeUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun resettingRequiresThreeConfirmationsAndFiveSeconds() {
        var confirmed = false
        val startedAt = 1_000L
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            FreeMomoTheme {
                ResetDataDialog({}, { confirmed = true }, { startedAt + composeRule.mainClock.currentTime })
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("继续").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("进入最终确认").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("btn_confirm_reset").assertIsNotEnabled()
        composeRule.mainClock.advanceTimeBy(4_000)
        composeRule.onNodeWithTag("btn_confirm_reset").assertIsNotEnabled()
        assertTrue(!confirmed)
        composeRule.mainClock.advanceTimeBy(1_200)
        composeRule.onNodeWithTag("btn_confirm_reset").assertIsEnabled().performClick()
        assertTrue(confirmed)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun rolloverChoices_fitOnOneLineAndRemainSelectableOnANarrowScreen() {
        var selectedHour by mutableStateOf(0)

        composeRule.setContent {
            FreeMomoTheme {
                // 320 dp screen minus the settings list and card padding.
                Box(Modifier.width(256.dp)) {
                    ChoiceRow(listOf(0, 2, 4), selectedHour, { "0$it:00" }, { selectedHour = it })
                }
            }
        }

        listOf("00:00", "02:00", "04:00").forEach { label ->
            val layouts = mutableListOf<TextLayoutResult>()
            composeRule.onNodeWithText(label, useUnmergedTree = true)
                .assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertEquals("$label should stay on one line", 1, layout.lineCount)
            assertTrue("$label should be fully visible", !layout.didOverflowHeight && !layout.isLineEllipsized(0))
        }

        composeRule.onNodeWithText("04:00").performClick().assertIsSelected()
        assertEquals(4, selectedHour)
    }

    @Test
    fun homeDashboardScreen_displaysUnlimitedQuotaAndTriggersStartCallback() {
        var startClicked = false
        val sampleBook = WordbookSummary(
            id = "wb_cet4_core",
            name = "大学英语四级核心词书 (CET-4)",
            category = WordbookCategory.CET4,
            totalWords = 200,
            learnedWords = 60,
            masteredWords = 15,
            dueReviewWords = 18
        )
        val overview = TodayDashboardOverview(
            studyDay = "2026-12-02",
            activeWordbook = sampleBook,
            dueReviewsCount = 18,
            remainingNewWordsToday = 140,
            studiedNewToday = 20,
            reviewedToday = 35,
            knownToday = 42,
            vagueToday = 9,
            forgotToday = 4,
            masteredToday = 2,
            studyDurationTodayMs = 780_000L,
            currentStreakDays = 12,
            maxStreakDays = 25,
            totalCheckInDays = 40,
            totalPlannedWords = 60,
            totalCumulativeStudyMs = 18_000_000L,
            avgDailyNewWords = 20.0,
            avgDailyReviews = 35.0,
            favoritesCount = 8,
            mistakeWordsCount = 3
        )

        composeRule.setContent {
            FreeMomoTheme {
                HomeDashboardScreen(
                    overview = overview,
                    dailyGoal = 160,
                    studyMode = StudyMode.EN_TO_ZH,
                    sessionCompleted = false,
                    onStartMixedSession = { startClicked = true },
                    onStartReviewOnly = {},
                    onStartNewOnly = {},
                    onStartMistakeDrill = {},
                    onOpenWordbooks = {}
                )
            }
        }

        composeRule.onNodeWithText("大学英语四级核心词书 (CET-4)").assertIsDisplayed()
        composeRule.onNodeWithText("复习队列 (18)").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_start_study").performClick()
        assertTrue(startClicked)
    }

    @Test
    fun studySessionCardScreen_revealsAnswerAndDispatchesThreeTierFeedback() {
        var submittedRating: ReviewRating? = null
        val now = Instant.parse("2026-12-02T12:00:00Z")

        val fastWord = VocabularyWord(
            id = "w_fast",
            word = "fast",
            phoneticUk = "fɑːst",
            phoneticUs = "fæst",
            partOfSpeech = "adj./adv.",
            chineseDefinition = "adj. 快速的；adv. 迅速地；vi. 禁食",
            englishDefinition = "moving at high speed",
            examples = listOf(
                WordExample(
                    english = "Time flies so fast when you are focused.",
                    chinese = "当你专注时，时间过得飞快。",
                    highlightWord = "fast"
                )
            ),
            rootsAndAffixes = "古英语 fæst（牢固的 -> 紧跟的 -> 迅速的）"
        )
        val card = StudySessionCard(
            snapshot = WordMemorySnapshot(
                word = fastWord,
                halfLifeDays = 4.0,
                effectiveDifficulty = 3,
                repetitions = 1,
                lapses = 0,
                masteryLevel = 45,
                isMastered = false,
                isSuspended = false,
                isFavorite = false,
                isInMistakeBook = false,
                recallProbability = 0.86,
                firstLearnedAtEpochMs = now.toEpochMilli(),
                lastReviewedAtEpochMs = now.toEpochMilli(),
                nextReviewAtEpochMs = now.toEpochMilli(),
                lastRating = ReviewRating.KNOWN
            ),
            isNewWord = false,
            ratingPreviews = mapOf(
                ReviewRating.KNOWN to ReviewSchedule(
                    wordId = "w_fast",
                    intervalDays = 9,
                    nextReviewAt = now,
                    requeueInSameSession = false,
                    intraSessionDelayCards = 0,
                    expectedRecallAtDue = 0.86,
                    expectedRemainingCost = 2.1,
                    displayLabel = "9 天后"
                ),
                ReviewRating.VAGUE to ReviewSchedule(
                    wordId = "w_fast",
                    intervalDays = 2,
                    nextReviewAt = now,
                    requeueInSameSession = true,
                    intraSessionDelayCards = 5,
                    expectedRecallAtDue = 0.86,
                    expectedRemainingCost = 3.4,
                    displayLabel = "今日 / 2 天后"
                ),
                ReviewRating.FORGOT to ReviewSchedule(
                    wordId = "w_fast",
                    intervalDays = 1,
                    nextReviewAt = now,
                    requeueInSameSession = true,
                    intraSessionDelayCards = 3,
                    expectedRecallAtDue = 0.86,
                    expectedRemainingCost = 4.8,
                    displayLabel = "今日 / 1 天后"
                )
            )
        )
        var currentSessionState by mutableStateOf(
            ActiveStudySessionUiState(
                isInSession = true,
                queue = listOf(card),
                isWordbookRelearning = true,
                isDefinitionRevealed = false,
                showExampleChinese = true
            )
        )

        composeRule.setContent {
            FreeMomoTheme {
                StudySessionCardScreen(
                    sessionState = currentSessionState,
                    studyMode = StudyMode.EN_TO_ZH,
                    onBack = {},
                    onReveal = {
                        currentSessionState = currentSessionState.copy(isDefinitionRevealed = true)
                    },
                    onToggleExampleZh = {},
                    onSpeakUk = {},
                    onSpeakUs = {},
                    onToggleFavorite = {},
                    onMarkMastered = {},
                    onOpenDetail = {},
                    reviewButtonOrder = listOf(ReviewRating.FORGOT, ReviewRating.KNOWN, ReviewRating.VAGUE),
                    onSubmitRating = { submittedRating = it }
                )
            }
        }

        composeRule.onNodeWithText("fast").assertIsDisplayed()
        composeRule.onNodeWithText("请回忆单词发音和释义").assertIsDisplayed()
        composeRule.onAllNodesWithTag("btn_rating_known").assertCountEquals(0)

        composeRule.onNodeWithTag("tap_to_reveal_area").performClick()

        composeRule.onNodeWithText("认识").assertIsDisplayed()
        composeRule.onNodeWithText("9 天后").assertIsDisplayed()
        composeRule.onNodeWithText("模糊").assertIsDisplayed()
        composeRule.onNodeWithText("忘记").assertIsDisplayed()
        composeRule.onNodeWithText("今日 / 2 天后").assertIsDisplayed()
        composeRule.onNodeWithText("今日 / 1 天后").assertIsDisplayed()

        val forgotX = composeRule.onNodeWithTag("btn_rating_forgot").fetchSemanticsNode().boundsInRoot.left
        val knownX = composeRule.onNodeWithTag("btn_rating_known").fetchSemanticsNode().boundsInRoot.left
        val vagueX = composeRule.onNodeWithTag("btn_rating_vague").fetchSemanticsNode().boundsInRoot.left
        assertTrue(forgotX < knownX && knownX < vagueX)
        composeRule.onNodeWithTag("btn_rating_known").performClick()
        assertEquals(ReviewRating.KNOWN, submittedRating)
    }
}
