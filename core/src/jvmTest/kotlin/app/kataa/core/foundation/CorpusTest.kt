package app.kataa.core.foundation

import app.kataa.core.nlu.IntentParser
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The regression corpus: real sentences a person plausibly says, each with the kind of request it must be read as and
 * how often it is said (weight). Every fix to the language layer adds its sentence to resources/corpus/sentences.tsv
 * instead of a one-off test. Prints a weighted score and fails below [MIN_SCORE].
 */
class CorpusTest {
    private val tz = TimeZone.of("Asia/Kathmandu")
    private val now = LocalDateTime(2027, 1, 15, 10, 30).toInstant(tz).toEpochMilliseconds()

    @Test fun corpusIsUnderstood() {
        val lines = checkNotNull(javaClass.getResourceAsStream("/corpus/sentences.tsv")).bufferedReader().readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
        var got = 0.0; var total = 0.0
        val misses = mutableListOf<String>()
        for (l in lines) {
            val (sentence, expected, w) = l.split('\t')
            val kind = IntentParser.parse(sentence, now, tz).let { it::class.simpleName }
            total += w.toDouble()
            if (kind == expected) got += w.toDouble() else misses += "'$sentence' expected $expected got $kind"
        }
        val score = got / total
        println("CORPUS weighted ${"%.1f".format(score * 100)}% of ${lines.size} sentences")
        misses.forEach { println("  CORPUS MISS $it") }
        assertTrue(score >= MIN_SCORE, "corpus score $score below $MIN_SCORE: $misses")
    }

    private companion object { const val MIN_SCORE = 0.9 }
}
