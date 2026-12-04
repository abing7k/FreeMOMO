package com.freemomo.learning

import com.freemomo.domain.model.StudySessionCard
import com.freemomo.domain.model.VocabularyWord
import com.freemomo.domain.model.WordMemorySnapshot
import org.junit.Assert.assertEquals
import org.junit.Test

class AppendNewCardsTest {
    @Test
    fun addsNewSelectionsAfterExistingCardsAndKeepsCurrentProgress() {
        val current = card("about")
        val requeued = card("an").copy(isNewWord = false, intraSessionAttempts = 1)
        val added = card("above")
        val session = ActiveStudySessionUiState(
            isInSession = true,
            queue = listOf(current, requeued),
            completedCount = 2,
            totalInitialCount = 4,
            isDefinitionRevealed = true,
            cardShownTimestampMs = 10,
            cardRevealedTimestampMs = 20
        )

        assertEquals(
            session.copy(queue = listOf(current, requeued, added), totalInitialCount = 5),
            session.updatePendingCards(
                listOf(current.snapshot.word.id, added.snapshot.word.id),
                listOf(current, added, added)
            )
        )
    }

    @Test
    fun reordersOnlyUpcomingNewWordsAroundReinforcementCards() {
        val current = card("about")
        val first = card("above")
        val requeued = card("an").copy(isNewWord = false, intraSessionAttempts = 1)
        val last = card("across")
        val session = ActiveStudySessionUiState(
            isInSession = true,
            queue = listOf(current, first, requeued, last),
            completedCount = 2,
            totalInitialCount = 6
        )

        assertEquals(
            session.copy(queue = listOf(current, last, requeued, first)),
            session.updatePendingCards(listOf("across", "above", "about"), emptyList())
        )
    }

    private fun card(id: String) = StudySessionCard(
        snapshot = WordMemorySnapshot(
            word = VocabularyWord(id, id, chineseDefinition = ""),
            halfLifeDays = 0.5,
            effectiveDifficulty = 5,
            repetitions = 0,
            lapses = 0,
            masteryLevel = 0,
            isMastered = false,
            isSuspended = false,
            isFavorite = false,
            isInMistakeBook = false,
            recallProbability = 0.0,
            firstLearnedAtEpochMs = null,
            lastReviewedAtEpochMs = null,
            nextReviewAtEpochMs = null,
            lastRating = null
        ),
        isNewWord = true,
        ratingPreviews = emptyMap()
    )
}
