package app.kataa.core.foundation

import app.kataa.core.FakeClock
import app.kataa.core.assistant.AssistantContext
import app.kataa.core.assistant.Reply
import app.kataa.core.newCore
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertTrue

/** "Say it once, ask later": every line saves an object place, then asks for it in a fresh database and checks the answer. */
class ObjectCorpusTest {
    private val tz = TimeZone.of("Asia/Kathmandu")

    @Test fun objectsAreFoundAgain() {
        val lines = checkNotNull(javaClass.getResourceAsStream("/corpus/objects.tsv")).bufferedReader().readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        val misses = mutableListOf<String>()
        for (l in lines) {
            val (save, ask, expect) = l.split('\t')
            val clock = FakeClock(LocalDateTime(2027, 1, 15, 10, 30).toInstant(tz).toEpochMilliseconds())
            val core = newCore(clock)
            val ctx = AssistantContext(clock.now, tz, null)
            val saved = core.assistant.handle(save, ctx)
            core.processPending()
            val answer = core.assistant.handle(ask, ctx)
            val text = (answer as? Reply.Answer)?.shortAnswer ?: answer.toString()
            if (saved !is Reply.Saved || !text.contains(expect, ignoreCase = true)) misses += "'$save' / '$ask' -> saved=${saved::class.simpleName} answer=$text"
            core.close()
        }
        println("OBJCORPUS ${lines.size} pairs, misses=${misses.size}")
        misses.forEach { println("  OBJCORPUS MISS $it") }
        assertTrue(misses.size <= lines.size / 10, "too many misses: $misses")
    }
}
