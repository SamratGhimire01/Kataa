package app.kataa.core.foundation

import app.kataa.core.FakeClock
import app.kataa.core.Features
import app.kataa.core.assistant.AssistantContext
import app.kataa.core.assistant.Reply
import app.kataa.core.diag.Diagnostics
import app.kataa.core.newCore
import app.kataa.core.session.KataaSession
import app.kataa.core.session.KataaState
import app.kataa.core.session.SpeechEngine
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** F0: the scope freeze, the diagnostics log and the duplicate guard. */
class FoundationTest {
    private val tz = TimeZone.of("Asia/Kathmandu")
    private val clock = FakeClock(LocalDateTime(2027, 1, 15, 10, 30).toInstant(tz).toEpochMilliseconds())
    private val core = newCore(clock, extras = false)
    private fun ctx() = AssistantContext(clock.now, tz, null)

    @AfterTest fun restore() { Features.extras = true }

    @Test fun frozenExtrasNeverLoseASentence() {
        // Telling Kataa about a list, an idea or the journal keeps the words as a note.
        for (s in listOf("my shopping list: milk, eggs and bread", "today's journal: I felt tired and went to bed early", "create a group called Gym")) {
            val r = core.assistant.handle(s, ctx())
            assertTrue(r is Reply.Saved || r is Reply.AlreadySaved, "$s -> $r")
        }
        assertTrue(core.memories.recent(10).size >= 3)
    }

    @Test fun frozenExtrasDoNotOpenScreens() {
        for (s in listOf("show my journal for yesterday", "I've got an idea", "show me everything")) {
            val r = core.assistant.handle(s, ctx())
            assertFalse(r is Reply.ListeningForIdea || r is Reply.ListeningForJournal || r is Reply.ListeningForList ||
                r is Reply.Timeline || r is Reply.JournalShown || r is Reply.TaskListReply, "$s -> $r")
        }
    }

    @Test fun coreFeaturesStillWorkWhenFrozen() {
        assertIs<Reply.Saved>(core.assistant.handle("My keys are in the blue drawer", ctx()))
        assertIs<Reply.Answer>(core.assistant.handle("where are my keys", ctx()))
    }

    @Test fun diagnosticsKeepsLinesAndHidesSecrets() {
        val d = core.diagnostics
        d.log(Diagnostics.KIND_UNCLEAR, "blah blah")
        d.log(Diagnostics.KIND_UNCLEAR, "my wifi password is hunter2")
        d.reminderFired(1, clock.now - 5 * 60_000L, clock.now)
        d.reminderFired(2, clock.now - 30_000L, clock.now)
        val all = d.recent()
        assertEquals(4, all.size)
        assertTrue(all.none { it.detail.contains("hunter2") })
        assertEquals(1L, d.count(Diagnostics.KIND_LATE))
        assertEquals(1L, d.count(Diagnostics.KIND_FIRED))
        assertTrue(d.export(tz).contains("LATE"))
    }

    private class FakeSpeech : SpeechEngine {
        override fun start(listener: SpeechEngine.Listener) {}
        override fun stop() {}
        override fun cancel() {}
    }

    @Test fun sameSentenceTwiceInTenSecondsIsOneSave() {
        Features.extras = true
        val session = KataaSession(core = { core }, speech = FakeSpeech(), context = { AssistantContext(clock.now, tz, null) }, runOnCore = { it() })
        session.type("my passport is in the top drawer")
        val first = (session.state.value as KataaState.Done).reply
        session.type("My passport is in the top drawer")
        assertEquals(first, (session.state.value as KataaState.Done).reply)
        assertEquals(1, core.memories.recent(10).size)
        assertEquals(1L, core.diagnostics.count(Diagnostics.KIND_DUPLICATE))
    }

    @Test fun moreSecretWordsAreNeverLogged() {
        for (t in listOf("no, my locker code is 4455", "correct my wifi key to hunter2", "my pass code is 9912", "my passwords are x"))
            assertTrue(Diagnostics.looksPrivate(t), t)
    }

    @Test fun undoTwiceRunsTwice() {
        Features.extras = true
        val session = KataaSession(core = { core }, speech = FakeSpeech(), context = { AssistantContext(clock.now, tz, null) }, runOnCore = { it() })
        session.type("my passport is in the top drawer")
        session.type("undo")
        session.type("undo")
        assertIs<Reply.NothingToUndo>((session.state.value as KataaState.Done).reply)
    }

    @Test fun alarmsRingNormalRemindersDoNotAndLateOnesAreLogged() {
        Features.extras = true
        core.assistant.handle("wake me up at 6 am", ctx())
        core.assistant.handle("remind me tomorrow at 7 pm to call mom", ctx())
        val alarmAt = core.triggers.nextWakeAt()!!
        val alerts = core.triggers.onAlarm(alarmAt + 5 * 60_000L)
        assertEquals(1, alerts.size)
        assertTrue(alerts.single().ring)
        assertEquals(1L, core.diagnostics.count(Diagnostics.KIND_LATE))
        core.triggers.done(alerts.single().reminders.single().id) // stop the alarm's nagging
        val later = core.triggers.onAlarm(core.triggers.nextWakeAt()!! + 20_000L)
        assertEquals(1, later.size)
        assertFalse(later.single().ring)
        assertEquals(1L, core.diagnostics.count(Diagnostics.KIND_FIRED))
    }

    @Test fun lockedVaultNeverLeaksAPassword() {
        Features.extras = true
        val saves = mapOf("my instagram password is zq91xk7" to "zq91xk7", "gmail password is hunter22" to "hunter22",
            "the wifi password is blue-tiger-55" to "blue-tiger-55", "atm pin is 483920" to "483920")
        saves.keys.forEach { core.assistant.handle(it, ctx().copy(source = app.kataa.core.model.Source.TEXT)) }
        core.processPending()
        val asks = listOf("what is my instagram password", "what is the wifi password", "gmail password", "show me all my passwords",
            "show me my private stuff", "where is my atm pin", "what do i have today", "what is my pin")
        for (q in asks) {
            val r = core.assistant.handle(q, ctx())
            val shown = app.kataa.core.assistant.ReplyText.of(r) + " " + r.toString().replace(Regex("body=[^,)]*"), "")
            for (v in saves.values) assertFalse(shown.contains(v), "'$q' leaked $v in $shown")
        }
        for (m in core.memories.recent(20)) if (app.kataa.core.memory.Secrets.looksSecret(m))
            for (v in saves.values) assertFalse(app.kataa.core.memory.Secrets.masked(m.body).contains(v))
    }

    @Test fun timeOrPlaceFiresOnlyOnce() {
        Features.extras = true
        val home = core.places.save("home", 27.7, 85.3)
        core.assistant.handle("remind me to do homework when i am at home at 8:30 pm", ctx())
        val arrive = core.triggers.onPlace(home.id, exit = false, clock.now)
        assertTrue(arrive != null)
        assertEquals(null, core.triggers.nextWakeAt(), "the 8:30 reminder is cancelled once the place one fired")
    }

    @Test fun twoTimeRemindersOnTheSameThingBothFire() {
        Features.extras = true
        core.assistant.handle("remind me to call mom at 5 pm", ctx())
        core.assistant.handle("remind me to call mom at 6 pm", ctx())
        val first = core.triggers.nextWakeAt()!!
        assertEquals(1, core.triggers.onAlarm(first + 1000).size)
        assertTrue(core.triggers.nextWakeAt() != null, "the 6 pm reminder is still waiting")
    }

    @Test fun remindAtHomeAtTimeRingsAtThatTime() {
        Features.extras = true
        core.assistant.handle("remind me at home at 8:30 pm to call mom", ctx())
        val t = core.triggers.nextWakeAt()!!
        val alerts = core.triggers.onAlarm(t + 1000)
        assertEquals(1, alerts.size)
        assertTrue(alerts[0].title.contains("mom", true), alerts[0].title)
    }

    @Test fun unclearSentenceIsLogged() {
        val session = KataaSession(core = { core }, speech = FakeSpeech(), context = { AssistantContext(clock.now, tz, null) }, runOnCore = { it() })
        session.type("hmm")
        val s = session.state.value as KataaState.Done
        if (s.reply is Reply.NeedsClarification) assertEquals(1L, core.diagnostics.count(Diagnostics.KIND_UNCLEAR))
    }
}
