package app.kataa.core.assistant

import app.kataa.core.FakeClock
import app.kataa.core.newCore
import app.kataa.core.nlu.Rude
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Rude words, "which key?" and "did you mean?" (3 Dec 2026 asks). Rules only. */
class ClarifyTest {
    private val tz = TimeZone.of("Asia/Kathmandu")
    private val clock = FakeClock(LocalDateTime(2026, 12, 3, 20, 0).toInstant(tz).toEpochMilliseconds())
    private val core = newCore(clock)
    private fun ctx(vararg f: Pair<String, Boolean>) = AssistantContext(clock.now, tz, privateUnlocked = true,
        filterRude = f.toMap()["rude"] ?: true, askWhich = f.toMap()["which"] ?: true, askUnsure = f.toMap()["unsure"] ?: true)
    private fun say(s: String, vararg f: Pair<String, Boolean>) = core.assistant.handle(s, ctx(*f)).also { core.processPending() }

    @Test fun rudeWordsAreLeftOut() {
        assertEquals("my bike key is in the shed", Rude.clean("my fucking bike key is in the shed"))
        assertTrue(Rude.has("what the fuck"))
        assertFalse(Rude.has("Mr Dickson lives here"))
        assertFalse(Rude.has("my password is fuck123 shit"), "passwords are never filtered")
        assertEquals(Reply.RudeSkipped, say("what the fuck"))
        val saved = say("my fucking bike key is in the shed")
        assertTrue(ReplyText.of(saved).isNotEmpty())
        assertFalse(core.memories.recent(10).any { it.body.contains("fuck", ignoreCase = true) }, "the rude word is never stored")
    }

    @Test fun rudeFilterCanBeSwitchedOff() {
        assertTrue(say("my fucking bike key is in the shed", "rude" to false) !is Reply.RudeSkipped)
    }

    @Test fun severalKeysAskWhichOne() {
        say("my home key is on the hook by the door")
        say("my bike key is in the blue bag")
        say("my locker key is in the office drawer")
        val r = assertIs<Reply.WhichOne>(say("where is my key"), "asks which key")
        assertTrue(r.options.size >= 2)
        // A named one is answered at once.
        assertIs<Reply.Answer>(say("where is my bike key"))
        // Switched off: no question.
        assertTrue(say("where is my key", "which" to false) !is Reply.WhichOne)
    }

    @Test fun oneKeyIsJustAnswered() {
        say("my house key is on the hook")
        assertIs<Reply.Answer>(say("where is my key"))
    }

    @Test fun veryShortSpokenNoteIsConfirmed() {
        val r = assertIs<Reply.ConfirmHeard>(say("I like tea"))
        assertEquals("I like tea", r.text)
        // After yes (the app asks again without the question) it is saved.
        val saved = core.assistant.handle("I like tea", ctx("unsure" to false))
        assertTrue(saved is Reply.Saved, "$saved")
    }

    @Test fun rudeWordsDoNotEatCommandsOrLeaveEmptyReminders() {
        say("my bike key is in the shed")
        assertTrue(say("fuck undo") !is Reply.RudeSkipped)
        assertEquals(Reply.RudeSkipped, say("remind me to piss off tomorrow"))
        assertFalse(core.memories.recent(10).any { it.body.contains("Remind me to tomorrow") })
    }
}
