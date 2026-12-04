package com.freemomo.learning

import com.freemomo.core.audio.PronunciationUtterance
import com.freemomo.domain.model.UserLearningSettings
import com.freemomo.domain.model.VocabularyWord
import com.freemomo.domain.model.WordExample
import org.junit.Assert.assertEquals
import org.junit.Test

class AnswerPronunciationTest {
    private val word = VocabularyWord(
        id = "w_read",
        word = "read",
        chineseDefinition = "阅读",
        examples = listOf(WordExample("", ""), WordExample("I read every morning.", "我每天早晨阅读。"))
    )
    private val wordAudio = PronunciationUtterance("read", 2)
    private val sentenceAudio = PronunciationUtterance("I read every morning.")

    @Test
    fun wordAndExampleSwitchesControlIndependentPlayback() {
        val settings = UserLearningSettings(audioAfterCount = 2, sentenceAudio = false)

        assertEquals(listOf(wordAudio), answerPronunciation(word, settings))
        assertEquals(listOf(wordAudio, sentenceAudio), answerPronunciation(word, settings.copy(autoPlayExampleAudio = true)))
        assertEquals(
            listOf(sentenceAudio),
            answerPronunciation(word, settings.copy(wordAutoPlayOverride = false, autoPlayExampleAudio = true))
        )
        assertEquals(emptyList<PronunciationUtterance>(), answerPronunciation(word, settings.copy(wordAutoPlayOverride = false)))
    }

    @Test
    fun oldSettingsKeepTheirWordTimingAndExplicitOffOverridesIt() {
        val settings = UserLearningSettings(autoPlayAudio = false, audioBeforeCount = 0, audioAfterCount = 2)
        assertEquals(0, settings.automaticWordBeforeRepeats)
        assertEquals(2, settings.automaticWordAfterRepeats)
        assertEquals(0, settings.copy(wordAutoPlayOverride = false).automaticWordAfterRepeats)
        assertEquals(1, UserLearningSettings(autoPlayAudio = false, wordAutoPlayOverride = true).automaticWordBeforeRepeats)
    }
}
