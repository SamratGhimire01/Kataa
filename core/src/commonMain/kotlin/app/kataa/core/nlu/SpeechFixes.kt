package app.kataa.core.nlu

import kotlinx.datetime.TimeZone

/**
 * Repairs what a speech recognizer heard before Kataa reads it, with rules only:
 * fixed mishearings of Kataa's own phrases, shop and place names from the person's own vocabulary matched by sound, and a
 * smarter choice among the recognizer's alternative guesses (the one Kataa can actually understand wins).
 */
object SpeechFixes {
    private val PHRASES: List<Pair<Regex, String>> = listOf(
        Regex("\\b(?:remain|rimind|ream|remine|remind a|remind may|remind my|reminder me|ra mind|re mind) me\\b", RegexOption.IGNORE_CASE) to "remind me",
        Regex("\\bremind me too\\b", RegexOption.IGNORE_CASE) to "remind me to",
        Regex("\\b(?:wake me of|wake me op|wait me up|make me up) (?=at|in|by)", RegexOption.IGNORE_CASE) to "wake me up ",
        Regex("\\bwhere (?:is|are) (?:my|me|mine) (?:key|keys) (?:is|are)\\b", RegexOption.IGNORE_CASE) to "where are my keys",
        // "8 12 p m", "8:12 P. M.", "eight twelve pee em"
        Regex("\\b(\\d{1,2}(?::\\d{2})?)\\s*([ap])\\.?\\s*m\\b\\.?", RegexOption.IGNORE_CASE) to "$1 $2m",
        Regex("\\b(\\d{1,2}(?::\\d{2})?)\\s*(?:pee|p)\\s*(?:em|m)\\b", RegexOption.IGNORE_CASE) to "$1 pm",
        Regex("\\b(\\d{1,2}(?::\\d{2})?)\\s*(?:a|ay)\\s*(?:em|m)\\b", RegexOption.IGNORE_CASE) to "$1 am",
        // numbers heard as look-alike words right after "at"
        Regex("\\bat (?:for|fore|ford) (?=\\d|a\\.?m|p\\.?m|in the)", RegexOption.IGNORE_CASE) to "at four ",
        Regex("\\bat (?:ate|eat) (?=\\d|am|pm|in the|o'clock)", RegexOption.IGNORE_CASE) to "at eight ",
        Regex("\\bat (?:too|to) (?=pm|am|o'clock|in the)", RegexOption.IGNORE_CASE) to "at two ",
    )

    /** Everyday words that are never rewritten into a place name ("mark it" must not become "Market"). */
    private val COMMON = ("a about after again all also am an and any are as at back bag be because bed been before big bike bill bit book both bring but buy by call can car " +
        "card charge check clean close come could dad day did do does door down drawer drink each early eat end even every fan feed file find fine first fix for from get give go " +
        "going good got had has have he hear her here him his home hot hour house how i if in into is it its job just keep key keys know last late leave left let lock look make " +
        "man many mark may me meet milk mom more most my need never new next no not now of off office on once one only open or other our out over park pay phone pick pizza " +
        "place plan please pm put read really red remind rent rice right room run said same save say see send set she should show shop sleep so some soon start stop study " +
        "sure table take tell than that the their them then there these they thing think this time to today too turn two under up us use very wait wake walk want was " +
        "water way we week well went were what when where which while who why will wish with work would write year yes you your").split(' ').toSet()

    /** The sound skeleton of a word: first letter plus its consonants, repeats collapsed ("bhatbhateni" ~ "bat bhatini"). */
    internal fun skeleton(s: String): String {
        val t = s.lowercase().filter { it.isLetter() }
            .replace("bh", "b").replace("dh", "d").replace("kh", "k").replace("th", "t").replace("ph", "f").replace("ck", "k")
            .replace('c', 'k').replace('q', 'k').replace('w', 'v').replace('z', 's').replace('y', 'i')
        if (t.isEmpty()) return ""
        val sb = StringBuilder().append(t[0])
        for (ch in t.drop(1)) if (ch !in "aeiou" && ch != sb.last()) sb.append(ch)
        return sb.toString()
    }

    /**
     * [vocab] is the person's own words (My places, shop and brand names). Up to three heard words in a row that sound like
     * a vocabulary entry become that entry, but only when they are not already an exact match.
     */
    fun fix(text: String, vocab: Collection<String> = emptyList()): String {
        var s = text.trim()
        for ((re, to) in PHRASES) s = re.replace(s, to)
        if (vocab.isEmpty()) return s
        val entries = vocab.map { it.trim() }.filter { it.length >= 5 }.distinct().associateBy { skeleton(it) }.filterKeys { it.length >= 4 }
        if (entries.isEmpty()) return s
        val words = s.split(' ').filter { it.isNotEmpty() }.toMutableList()
        var i = 0
        while (i < words.size) {
            var replaced = false
            for (n in 3 downTo 1) {
                if (i + n > words.size) continue
                val heard = words.subList(i, i + n).joinToString(" ")
                val key = skeleton(heard)
                val hit = entries[key] ?: continue
                if (heard.equals(hit, ignoreCase = true) || key.length < 4) continue
                // Plain everyday words stay as they are; only a window with an unfamiliar word can be a name.
                if (words.subList(i, i + n).all { it.lowercase().filter(Char::isLetter) in COMMON }) continue
                // A very common short word window is never rewritten: the skeleton must be long enough to be a name.
                for (k in 0 until n) words.removeAt(i)
                words.add(i, hit)
                replaced = true
                break
            }
            i++
            if (replaced) continue
        }
        return words.joinToString(" ")
    }

    /** How well Kataa can use a sentence: higher is better. Used to choose among the recognizer's guesses. */
    fun score(text: String, nowMs: Long, tz: TimeZone, vocab: Collection<String> = emptyList()): Double {
        val fixed = fix(text, vocab)
        val u = runCatching { IntentParser.parse(fixed, nowMs, tz) }.getOrNull() ?: return 0.0
        // "at pm" with no hour: the recognizer dropped the number.
        val lostHour = if (Regex("\\b(?:am|pm)\\b").containsMatchIn(fixed.lowercase()) && !Regex("\\d|\\b(?:one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|noon)\\b").containsMatchIn(fixed.lowercase())) -2.0 else 0.0
        return lostHour + when (u) {
            is Understanding.Remind -> if (u.time != null && !u.time.timeWasDefaulted) 4.0 else if (u.time != null || u.moment != null) 3.0 else 2.0
            is Understanding.Save -> if (u.kind == app.kataa.core.model.MemoryKind.OBJECT_LOCATION) 3.0 else 1.5
            is Understanding.Ask -> if (u.type == QuestionType.WHERE) 3.0 else 2.0
            is Understanding.Unclear -> 0.0
            else -> 2.0
        }
    }

    /** The recognizer's first guess unless a lower one is clearly easier for Kataa to understand (ties keep the first). */
    fun pick(guesses: List<String>, nowMs: Long, tz: TimeZone, vocab: Collection<String> = emptyList()): String {
        if (guesses.isEmpty()) return ""
        val scored = guesses.take(5).map { it to score(it, nowMs, tz, vocab) }
        val top = scored.first()
        val better = scored.drop(1).maxByOrNull { it.second }
        return if (better != null && better.second >= top.second + 1.5) better.first else top.first
    }
}
