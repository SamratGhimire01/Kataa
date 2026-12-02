package app.kataa.core.diag

import app.kataa.core.db.SqlDriver
import app.kataa.core.util.TimeSource
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** One line of the on-phone diagnostics log. */
data class DiagEvent(val id: Long, val at: Long, val kind: String, val detail: String)

/**
 * A small log kept only on this phone so the owner can see (and export) what Kataa did: sentences it did not
 * understand, corrections, undos, duplicate saves, and how late reminders fired. It never leaves the phone by
 * itself, keeps at most [MAX_ROWS] lines, and refuses to store anything that looks like a secret.
 */
class Diagnostics(private val db: SqlDriver, private val clock: TimeSource) {

    /** Writes one line. Failures are swallowed: logging must never break a save. */
    fun log(kind: String, detail: String = "") {
        runCatching {
            val clean = if (looksPrivate(detail)) "(private, not logged)" else detail.take(MAX_DETAIL)
            db.execute("INSERT INTO diag_events(at, kind, detail) VALUES (?, ?, ?)", clock.nowMs(), kind, clean)
            val n = db.queryLongCount()
            if (n > MAX_ROWS + 100) {
                db.execute("DELETE FROM diag_events WHERE id IN (SELECT id FROM diag_events ORDER BY id LIMIT ?)", n - MAX_ROWS)
            }
        }
    }

    /** A reminder that fired: logs the minutes it was late; anything over [LATE_MINUTES] is flagged LATE. */
    fun reminderFired(reminderId: Long, scheduledAt: Long, firedAt: Long) {
        val lateMin = ((firedAt - scheduledAt) / 60_000L).coerceAtLeast(0)
        log(if (lateMin > LATE_MINUTES) KIND_LATE else KIND_FIRED, "reminder $reminderId, $lateMin min late")
    }

    fun recent(limit: Int = 200, kind: String? = null): List<DiagEvent> =
        if (kind == null) db.query("SELECT id, at, kind, detail FROM diag_events ORDER BY id DESC LIMIT ?", limit, map = { row(it) })
        else db.query("SELECT id, at, kind, detail FROM diag_events WHERE kind = ? ORDER BY id DESC LIMIT ?", kind, limit, map = { row(it) })

    fun count(kind: String): Long =
        db.query("SELECT count(*) FROM diag_events WHERE kind = ?", kind) { it.long(0) }.firstOrNull() ?: 0L

    /** Plain text the owner can share: newest first, one line each. */
    fun export(zone: TimeZone = TimeZone.currentSystemDefault()): String {
        val lines = recent(MAX_ROWS).joinToString("\n") { e ->
            val t = Instant.fromEpochMilliseconds(e.at).toLocalDateTime(zone)
            "${t.date} ${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')} ${e.kind} ${e.detail}".trimEnd()
        }
        return "Kataa diagnostics (stays on this phone until you share it)\n$lines"
    }

    fun clear() { runCatching { db.execute("DELETE FROM diag_events") } }

    private fun SqlDriver.queryLongCount(): Long = query("SELECT count(*) FROM diag_events") { it.long(0) }.firstOrNull() ?: 0L

    private fun row(r: app.kataa.core.db.Row) = DiagEvent(r.long(0), r.long(1), r.string(2), r.string(3))

    companion object {
        const val MAX_ROWS = 2000
        const val MAX_DETAIL = 200
        const val LATE_MINUTES = 2L
        const val KIND_UNCLEAR = "UNCLEAR"
        const val KIND_CORRECTION = "CORRECTION"
        const val KIND_UNDO = "UNDO"
        const val KIND_DUPLICATE = "DUPLICATE"
        const val KIND_FIRED = "FIRED"
        const val KIND_LATE = "LATE"
        const val KIND_SCHEDULED = "SCHEDULED"
        const val KIND_BLOCKED = "BLOCKED"

        private val PRIVATE_WORDS = Regex("\\b(?:passwords?|pass ?codes?|passwd|pins?|pin (?:code|number)|otp|cvv|secrets?|logins?|credentials?|card number|account number|pattern lock|lock code|locker code|locker|combination|wifi key|wi-fi key|key is|code is|code to)\\b", RegexOption.IGNORE_CASE)
        fun looksPrivate(text: String): Boolean = PRIVATE_WORDS.containsMatchIn(text)
    }
}
