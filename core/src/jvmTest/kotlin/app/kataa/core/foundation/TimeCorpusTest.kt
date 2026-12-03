package app.kataa.core.foundation

import app.kataa.core.nlu.IntentParser
import app.kataa.core.nlu.Understanding
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Time reminders: "zero silently wrong times". Each line of resources/corpus/times.tsv says exactly which local time a sentence
 * must become, or that Kataa must ask (AM or PM). A wrong exact time fails the test; an unnecessary or missing question is counted.
 */
class TimeCorpusTest {
    private val tz = TimeZone.of("Asia/Kathmandu")
    private val now = LocalDateTime(2027, 1, 15, 10, 30).toInstant(tz).toEpochMilliseconds()

    private fun fmt(t: LocalDateTime) = "%04d-%02d-%02d %02d:%02d".format(t.year, t.monthNumber, t.dayOfMonth, t.hour, t.minute)

    @Test fun timesAreRightOrAsked() {
        val lines = checkNotNull(javaClass.getResourceAsStream("/corpus/times.tsv")).bufferedReader().readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
        val wrong = mutableListOf<String>(); val questions = mutableListOf<String>()
        for (l in lines) {
            val (sentence, expected) = l.split('\t')
            val u = IntentParser.parse(sentence, now, tz)
            val remind = u as? Understanding.Remind
            val t = remind?.time
            val got = when {
                t == null -> if (remind != null && remind.time == null) "NONE" else "NOT-A-REMINDER(${u::class.simpleName})"
                t.alternative != null -> "ASK"
                else -> fmt(t.fireAt.toLocalDateTime(tz))
            }
            if (got == expected) continue
            val line = "'$sentence' expected $expected got $got" + (t?.let { " (primary ${fmt(it.fireAt.toLocalDateTime(tz))})" } ?: "")
            // A wrong exact time is the worst failure. Asking when it was clear, or not asking when it was not, is lesser.
            if (got != "ASK" && expected != "ASK") wrong += line else questions += line
        }
        println("TIMECORPUS ${lines.size} sentences, wrong=${wrong.size}, question-mismatch=${questions.size}")
        wrong.forEach { println("  TIMECORPUS WRONG $it") }
        questions.forEach { println("  TIMECORPUS ASKDIFF $it") }
        assertTrue(wrong.isEmpty(), "wrong times: $wrong")
    }
}
