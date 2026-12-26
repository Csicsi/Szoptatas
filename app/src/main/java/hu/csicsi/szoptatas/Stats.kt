package hu.csicsi.szoptatas

import android.content.Context
import java.util.Calendar

data class DayStats(
    val dayStart: Long,
    val feeds: Int,
    val feedMinutes: Long,
    val wet: Int,
    val dirty: Int,
    val formulaMl: Int,
    val breastMilkMl: Int,
    val pumpedMl: Int,
    /** Breastfeeds that got a bottle top-up in the same session (already in [feeds]). */
    val topUps: Int = 0,
    /** Bottle-only feeds, by what was in the first bottle. */
    val formulaFeeds: Int = 0,
    val milkFeeds: Int = 0,
)

data class WeightPoint(val time: Long, val grams: Int)

/** One entry on the timeline: breastfeed segment (side may be null), a bottle mark or a pumping mark. */
data class TimelineItem(
    val start: Long, val end: Long, val side: Side?, val bottle: String?, val running: Boolean,
    val hasLength: Boolean = true, // false: hand-written feed with a single time
    val pumpMl: Int? = null,
) {
    val isPump get() = pumpMl != null
    val isBreast get() = bottle == null && pumpMl == null
    val minutes get() = (end - start) / 60_000
}

/**
 * One feeding as the baby experiences it: breastfeed segments and bottles that follow each
 * other with at most [Stats.SESSION_JOIN_MIN] minutes in between (side switch, burping,
 * top-up bottle). Pumping is never part of a session.
 */
data class FeedSession(val items: List<TimelineItem>) {
    val start get() = items.first().start
    val end get() = items.maxOf { it.end }
    val running get() = items.any { it.running }
    private val breast get() = items.filter { it.isBreast }
    /** Counts as a breastfeed once at least one segment is finished. */
    val isBreastfeed get() = breast.any { !it.running }
    /** Minutes actually at the breast; pauses inside the session are not counted. */
    val breastMinutes get() = breast.filter { !it.running && it.hasLength }.sumOf { it.minutes }
    val hasKnownLength get() = breast.any { !it.running && it.hasLength }
    val bottles get() = items.filter { it.bottle != null }
    /** Only bottles, no breast: kind of the first bottle ("tápszer" / "anyatej"). */
    val bottleOnlyKind get() = if (breast.isEmpty()) bottles.firstOrNull()?.bottle?.substringBefore(" ") else null
}

/** [joints]: multi-part feeds, [longBreaks]: 2 h+ breaks; both as start–end, may cross midnight. */
data class TimelineDay(
    val dayStart: Long,
    val items: List<TimelineItem>,
    val joints: List<Pair<Long, Long>> = emptyList(),
    val longBreaks: List<Pair<Long, Long>> = emptyList(),
)

/** Parses calendar titles (app-made and hand-written) into numbers for the dashboard. */
object Stats {
    val FORMULA = Regex("""(?i)(tápszer|táp)\D{0,3}(\d+)\s*ml""")
    val MILK = Regex("""(?i)(anyatej|tej)\D{0,3}(\d+)\s*ml""")
    val WEIGHT = Regex("""(?i)^(súly\s*)?(\d{4,5})\s*(g|gr)\b""")
    // "Pumpa" since Dec 2026, "Fejés" before; both are read
    val PUMPED = Regex("""(?i)(pumpa|pumpál\w*|fejés)\D{0,3}(\d+)\s*ml""")

    fun pumpedMl(title: String): Int? = PUMPED.find(title)?.groupValues?.get(2)?.toIntOrNull()

    /** Breaks up to this long (side switch, burping) keep segments in one feeding. */
    const val SESSION_JOIN_MIN = 15L

    /** Breaks this long are marked orange (longer naps). */
    const val LONG_BREAK_MIN = 120L

    private const val DAY = 24L * 60 * 60 * 1000

    fun startOfDay(t: Long): Long = Calendar.getInstance().apply {
        timeInMillis = t
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** Midnight [n] days later; not n × 24 h, because clock-change days are 23 or 25 h long. */
    fun addDays(dayStart: Long, n: Int): Long = Calendar.getInstance().apply {
        timeInMillis = dayStart
        add(Calendar.DAY_OF_MONTH, n)
    }.timeInMillis

    fun isFinishedFeed(e: Entry) = Feeding.isFeed(e.title) && !e.title.endsWith(Feeding.RUNNING_MARK)

    /**
     * [sessions] should be built from more than this day's entries, so a feed that started
     * before midnight is not counted again on the next day.
     */
    fun day(entries: List<Entry>, dayStart: Long, sessions: List<FeedSession> = sessionsOf(entries)): DayStats {
        val dayEnd = addDays(dayStart, 1)
        val d = entries.filter { it.start >= dayStart && it.start < dayEnd }
        val inDay = sessions.filter { it.start >= dayStart && it.start < dayEnd }
        val feeds = inDay.filter { it.isBreastfeed }
        return DayStats(
            dayStart = dayStart,
            feeds = feeds.size,
            feedMinutes = feeds.sumOf { it.breastMinutes },
            wet = d.count { it.title.contains("pisis", ignoreCase = true) },
            dirty = d.count { it.title.contains("kakis", ignoreCase = true) },
            formulaMl = d.sumOf { FORMULA.find(it.title)?.groupValues?.get(2)?.toIntOrNull() ?: 0 },
            breastMilkMl = d.sumOf { MILK.find(it.title)?.groupValues?.get(2)?.toIntOrNull() ?: 0 },
            pumpedMl = d.sumOf { pumpedMl(it.title) ?: 0 },
            topUps = feeds.count { it.bottles.isNotEmpty() },
            formulaFeeds = inDay.count { it.bottleOnlyKind == "tápszer" },
            milkFeeds = inDay.count { it.bottleOnlyKind == "anyatej" },
        )
    }

    /** Feeds and bottles grouped into sessions, oldest first. Pumping is left out. */
    fun sessions(items: List<TimelineItem>): List<FeedSession> {
        val out = mutableListOf<MutableList<TimelineItem>>()
        var end = 0L // end of the session being built
        items.filter { !it.isPump }.sortedBy { it.start }.forEach { item ->
            if (out.isNotEmpty() && item.start - end <= SESSION_JOIN_MIN * 60_000) {
                out.last() += item
                end = maxOf(end, item.end)
            } else {
                out += mutableListOf(item)
                end = item.end
            }
        }
        return out.map { FeedSession(it) }
    }

    fun sessionsOf(entries: List<Entry>): List<FeedSession> {
        val now = System.currentTimeMillis()
        return sessions(entries.mapNotNull { toItem(it, now) })
    }

    /** Breaks between sessions (end of one to start of the next), in minutes. */
    fun breaks(sessions: List<FeedSession>): List<Long> =
        sessions.zipWithNext { a, b -> (b.start - a.end) / 60_000 }.filter { it > 0 }

    /** Last [days] days including today, oldest first. */
    fun lastDays(ctx: Context, days: Int): List<DayStats> {
        val today = startOfDay(System.currentTimeMillis())
        val from = addDays(today, -(days - 1))
        val entries = Feeding.entriesSince(ctx, from - DAY)
        val sessions = sessionsOf(entries)
        return (0 until days).map { day(entries, addDays(from, it), sessions) }
    }

    fun weights(ctx: Context, since: Long): List<WeightPoint> =
        Feeding.entriesSince(ctx, since).mapNotNull { e ->
            WEIGHT.find(e.title.trim())?.groupValues?.get(2)?.toIntOrNull()?.let { WeightPoint(e.start, it) }
        }

    /** Feeding sessions (breast and bottle) that started in the last 24 h, oldest first. */
    fun last24h(ctx: Context): List<FeedSession> {
        val now = System.currentTimeMillis()
        return sessionsOf(Feeding.entriesSince(ctx, now - 2 * DAY)).filter { it.start >= now - DAY }
    }

    private fun toItem(e: Entry, now: Long): TimelineItem? {
        val pump = pumpedMl(e.title)
        return when {
            e.title.endsWith(Feeding.RUNNING_MARK) ->
                TimelineItem(e.start, now, Side.fromTitle(e.title), null, running = true)
            isFinishedFeed(e) -> {
                val r = Feeding.parsedRange(e)
                // hand-written entry without a range: show a short tick at its time
                val start = r?.first ?: Feeding.feedEnd(e)
                TimelineItem(start, r?.second ?: (start + 5 * 60_000), Side.fromTitle(e.title), null, false, hasLength = r != null)
            }
            pump != null -> {
                val t = Feeding.feedEnd(e)
                TimelineItem(t, t, null, null, false, pumpMl = pump)
            }
            Feeding.isBottle(e.title) -> {
                val t = Feeding.feedEnd(e)
                TimelineItem(t, t, null, Feeding.bottleLabel(e.title), false)
            }
            else -> null
        }
    }

    /** Feeds, bottles and pumping per day for the timeline chart, newest day first. */
    fun timeline(ctx: Context, days: Int): List<TimelineDay> {
        val now = System.currentTimeMillis()
        val today = startOfDay(now)
        val from = addDays(today, -(days - 1))
        val items = Feeding.entriesSince(ctx, from - DAY).mapNotNull { toItem(it, now) }
        // sessions over all days, so feeds and breaks that cross midnight are not cut in two
        val sessions = sessions(items)
        val joints = sessions.filter { it.items.size > 1 }.map { it.start to it.end }
        val longBreaks = sessions.zipWithNext { a, b -> a.end to b.start }
            .filter { (a, b) -> b - a >= LONG_BREAK_MIN * 60_000 }
        return (0 until days).map { i ->
            val d = addDays(today, -i)
            val end = addDays(d, 1)
            fun overlaps(r: Pair<Long, Long>) = r.second > d && r.first < end
            TimelineDay(
                d,
                items.filter { it.end >= d && it.start < end },
                joints.filter { overlaps(it) },
                longBreaks.filter { overlaps(it) },
            )
        }
    }

    /** One day: sessions starting that day, the session before it (for the first break), and pumping. */
    data class DayDetail(val before: FeedSession?, val sessions: List<FeedSession>, val pumps: List<TimelineItem>)

    fun dayDetail(ctx: Context, dayStart: Long): DayDetail {
        val now = System.currentTimeMillis()
        val all = Feeding.entriesSince(ctx, dayStart - DAY).mapNotNull { toItem(it, now) }
        val sessions = sessions(all)
        val dayEnd = addDays(dayStart, 1)
        fun inDay(t: Long) = t >= dayStart && t < dayEnd
        return DayDetail(
            before = sessions.lastOrNull { it.start < dayStart },
            sessions = sessions.filter { inDay(it.start) },
            pumps = all.filter { it.isPump && inDay(it.start) }.sortedBy { it.start },
        )
    }
}
