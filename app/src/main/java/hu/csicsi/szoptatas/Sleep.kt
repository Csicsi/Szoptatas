package hu.csicsi.szoptatas

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.CalendarContract.Events
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Noel's sleep, kept in the calendar like feeds: "13:05- alvás 💤" while running,
 * "13:05-14:20 alvás" when finished. It has its own mark, because every ⏳ entry is read as a feed.
 * Feeding and sleeping end each other (see [Feeding.start] and [start]).
 */
object Sleep {
    const val TITLE = "alvás"
    private const val RUNNING_MARK = " 💤"
    private const val STALE_MARK = " (vége?)"
    private const val MIN_DURATION_MS = 20_000L // shorter taps are treated as mistakes
    private const val STALE_AFTER_MS = 8L * 60 * 60 * 1000
    private const val DAY = 24L * 60 * 60 * 1000
    private const val LOOKBACK_MS = 3 * DAY

    private data class Open(val eventId: Long, val start: Long)

    private fun hhmm(t: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))
    private fun runningTitle(start: Long) = "${hhmm(start)}- $TITLE$RUNNING_MARK"

    /** All running sleeps, newest first. Forgotten ones are marked "(vége?)" on the way. */
    private fun open(ctx: Context): List<Open> {
        val calendar = Feeding.calendarId(ctx)
        if (calendar < 0) return emptyList()
        val now = System.currentTimeMillis()
        val result = mutableListOf<Open>()
        try {
            ctx.contentResolver.query(
                Events.CONTENT_URI,
                arrayOf(Events._ID, Events.DTSTART),
                "${Events.CALENDAR_ID}=? AND ${Events.DELETED}=0 AND ${Events.TITLE} LIKE ? AND ${Events.DTSTART}>=?",
                arrayOf(calendar.toString(), "%$TITLE$RUNNING_MARK", (now - LOOKBACK_MS).toString()),
                "${Events.DTSTART} DESC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val s = Open(c.getLong(0), c.getLong(1))
                    if (now - s.start > STALE_AFTER_MS) {
                        update(ctx, s.eventId) { put(Events.TITLE, "${hhmm(s.start)}- $TITLE$STALE_MARK") }
                    } else {
                        result += s
                    }
                }
            }
        } catch (e: SecurityException) {
            // no permission yet
        }
        return result
    }

    private fun update(ctx: Context, id: Long, values: ContentValues.() -> Unit): Uri? {
        val uri = ContentUris.withAppendedId(Events.CONTENT_URI, id)
        return try {
            val rows = ctx.contentResolver.update(uri, ContentValues().apply(values), null, null)
            if (rows > 0) uri else null
        } catch (e: SecurityException) {
            null
        }
    }

    /** Start of the running sleep, null if awake. */
    fun runningSince(ctx: Context): Long? = open(ctx).firstOrNull()?.start

    /** Ends a running feed and starts a sleep; false if it could not be saved. */
    fun start(ctx: Context): Boolean {
        if (open(ctx).isNotEmpty()) return true
        val now = System.currentTimeMillis()
        Feeding.logEvent(ctx, runningTitle(now), now, now + 60_000) ?: return false
        Feeding.stop(ctx) // also asks for a sync
        return true
    }

    /** Ends every running sleep; returns the URI of the newest one if it was kept. */
    fun stop(ctx: Context): Uri? {
        val open = open(ctx)
        if (open.isEmpty()) return null
        val end = System.currentTimeMillis()
        val closed = open.mapNotNull { s ->
            if (end - s.start < MIN_DURATION_MS) {
                Feeding.delete(ctx, ContentUris.withAppendedId(Events.CONTENT_URI, s.eventId))
                null
            } else {
                update(ctx, s.eventId) {
                    put(Events.TITLE, "${hhmm(s.start)}-${hhmm(end)} $TITLE")
                    put(Events.DTEND, end)
                }
            }
        }.firstOrNull()
        Feeding.requestSync(ctx)
        return closed
    }

    /** Moves the start of the running sleep (and the time in its title); returns the new start. */
    fun shiftStart(ctx: Context, deltaMs: Long): Long? {
        val s = open(ctx).firstOrNull() ?: return null
        val start = s.start + deltaMs
        update(ctx, s.eventId) {
            put(Events.DTSTART, start)
            put(Events.DTEND, maxOf(System.currentTimeMillis(), start + 60_000))
            put(Events.TITLE, runningTitle(start))
        } ?: return null
        Feeding.requestSync(ctx)
        return start
    }

    /** Minutes slept since midnight; a sleep that began yesterday counts only from midnight. */
    fun minutesToday(ctx: Context): Long {
        val now = System.currentTimeMillis()
        val midnight = Stats.startOfDay(now)
        return minutes(Feeding.entriesSince(ctx, midnight - DAY), midnight, now)
    }

    /** Sleep between [from] and [to]; overlapping entries (both phones) are counted once. */
    fun minutes(entries: List<Entry>, from: Long, to: Long): Long {
        var total = 0L
        var covered = from
        entries.mapNotNull { range(it, to) }.sortedBy { it.first }.forEach { (a, b) ->
            val start = maxOf(a, covered)
            val end = minOf(b, to)
            if (end > start) {
                total += end - start
                covered = end
            }
        }
        return total / 60_000
    }

    /** Null for anything without a known end, so a "(vége?)" entry is left out until it is fixed. */
    private fun range(e: Entry, now: Long): Pair<Long, Long>? = when {
        Feeding.isFeed(e.title) || !e.title.contains(TITLE, ignoreCase = true) -> null
        e.title.endsWith(RUNNING_MARK) -> if (now - e.start > STALE_AFTER_MS) null else e.start to now
        else -> Feeding.parsedRange(e)
    }
}
