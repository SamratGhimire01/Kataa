package app.kataa.core.nlu

/** Rude words are left out of what is saved. Whole words only ("Dickson" stays), and never in passwords or PINs. */
object Rude {
    private val WORDS = Regex(
        "\\b(?:fuck|fucks|fucked|fucking|fucker|fuckers|motherfucker|shit|shits|shitty|bullshit|bitch|bitches|asshole|assholes|" +
            "cunt|bastard|bastards|dickhead|wtf|stfu|piss off)\\b", RegexOption.IGNORE_CASE)
    private val SECRET = Regex("\\b(?:password|passcode|pin|passphrase)\\b", RegexOption.IGNORE_CASE)

    fun has(text: String) = !SECRET.containsMatchIn(text) && WORDS.containsMatchIn(text)

    /** The sentence without its rude words, spaces and stray commas tidied. */
    fun clean(text: String): String = WORDS.replace(text, " ")
        .replace(Regex("\\s+([,.!?])"), "$1").replace(Regex("(?:\\s*,){2,}"), ",").replace(Regex("^[\\s,]+|[\\s,]+$"), "")
        .replace(Regex("\\s{2,}"), " ")
}
