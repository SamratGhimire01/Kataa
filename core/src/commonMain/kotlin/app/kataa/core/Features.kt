package app.kataa.core

/**
 * Scope freeze (Samrat, 2 Dec 2026): journal, idea mode, to-do lists, categories screens, the timeline and the
 * car Bluetooth are built but hidden until each one is deliberately reopened. With [extras] off, a sentence
 * that would have opened one of them is kept as a plain note (or answered as a search) so nothing is lost.
 * Tests of those features switch it on in their setup.
 */
object Features {
    @kotlin.concurrent.Volatile var extras: Boolean = false
}
