package app.kataa.core.foundation

import app.kataa.core.nlu.SpeechFixes
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals

class SpeechFixesTest {
    private val tz = TimeZone.of("Asia/Kathmandu")
    private val now = LocalDateTime(2027, 1, 15, 10, 30).toInstant(tz).toEpochMilliseconds()
    private val vocab = listOf("Bhatbhateni", "Kathmandu Model College", "Big Mart", "Didi's house")

    @Test fun fixesPhrasesAndNames() {
        assertEquals("remind me to call mom at 8:12 pm", SpeechFixes.fix("remain me to call mom at 8:12 P.M."))
        assertEquals("remind me at 8 pm to do homework", SpeechFixes.fix("rimind me at 8 p m to do homework"))
        assertEquals("buy milk when i reach Bhatbhateni", SpeechFixes.fix("buy milk when i reach bat bhatini", vocab))
        assertEquals("remind me when i reach Kathmandu Model College", SpeechFixes.fix("remind me when i reach katmandu model college", vocab))
        assertEquals("buy milk at Big Mart", SpeechFixes.fix("buy milk at bigmart", vocab))
    }

    @Test fun leavesNormalSentencesAlone() {
        for (s in listOf("remind me to call mom at 6 pm", "my keys are in the blue drawer", "where is my passport", "i am at home"))
            assertEquals(s, SpeechFixes.fix(s, vocab))
    }

    @Test fun picksTheGuessKatataCanUse() {
        val guesses = listOf("remind me to call the bank at pm", "remind me to call the bank at 4 pm", "ream me too call the bank")
        assertEquals("remind me to call the bank at 4 pm", SpeechFixes.pick(guesses, now, tz))
        assertEquals("where is my key", SpeechFixes.pick(listOf("where is my key", "wear is my key"), now, tz))
    }

    @Test fun doesNotDamageValuesOrCommonWords() {
        assertEquals("wifi password is abc12pm", SpeechFixes.fix("wifi password is abc12pm"))
        assertEquals("remind me to mark it tomorrow at 5 pm", SpeechFixes.fix("remind me to mark it tomorrow at 5 pm", listOf("Market", "Pizza Hut")))
        assertEquals("where is my pizza hot", SpeechFixes.fix("where is my pizza hot", listOf("Pizza Hut")))
    }
}
