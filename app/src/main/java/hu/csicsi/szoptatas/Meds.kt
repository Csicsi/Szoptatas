package hu.csicsi.szoptatas

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.Calendar

/** One of mother's daily pills, taken at fixed times of day (editable in the menu). */
class Med(
    val code: String,
    /** Calendar title written on every dose; always Hungarian, like all entries. */
    val title: String,
    private val prefix: String,
    private val defaultTimes: String,
    val notificationId: Int,
) {
    private val key get() = "med_times_$code"

    fun matches(title: String) = title.trim().startsWith(prefix, ignoreCase = true)

    fun label() = when (code) {
        "ca" -> L.t("Kalcium", "Calcium", "Calcium")
        else -> L.t("Magnézium", "Magnesium", "Magnesium")
    }

    /** Minutes after midnight, sorted. */
    fun times(ctx: Context): List<Int> = Meds.parseTimes(Meds.prefs(ctx).getString(key, defaultTimes) ?: defaultTimes)
        ?: Meds.parseTimes(defaultTimes)!!

    fun timesText(ctx: Context) = times(ctx).joinToString(", ") { Meds.fmt(it) }

    fun setTimes(ctx: Context, times: List<Int>) {
        Meds.prefs(ctx).edit().putString(key, times.joinToString(",") { Meds.fmt(it) }).apply()
        Meds.schedule(ctx)
    }

    fun perDay(ctx: Context) = times(ctx).size

    /** Doses logged today. */
    fun countToday(ctx: Context): Int {
        val midnight = Meds.midnight(System.currentTimeMillis())
        return Feeding.entriesSince(ctx, midnight).count { matches(it.title) }
    }

    fun lastDose(ctx: Context): Long? = Feeding.entriesSince(ctx, System.currentTimeMillis() - 24 * Meds.HOUR)
        .lastOrNull { matches(it.title) }?.start

    data class Status(val taken: Int, val perDay: Int, val next: Long?, val overdue: Boolean)

    /** Next planned dose is the slot after the doses already taken today. */
    fun status(ctx: Context, taken: Int = countToday(ctx)): Status {
        val now = System.currentTimeMillis()
        val slots = times(ctx).map { Meds.todayAt(now, it) }
        val passed = slots.count { it <= now }
        return Status(taken, slots.size, slots.getOrNull(taken), taken < passed)
    }
}

/**
 * Calcium (2 pills, 3× a day) and magnesium (2× a day), not at the same time.
 * The default times keep 3 hours between the two; logging one within [MIN_GAP_MS]
 * of the other asks first. Doses are read from the shared calendar, so a dose
 * logged on either phone (or the watch) counts.
 */
object Meds {
    const val HOUR = 60L * 60 * 1000
    const val MIN_GAP_MS = 2 * HOUR
    private const val KEY_NOTIFY = "meds_notify"
    private const val CHANNEL = "meds"
    /** A slot older than this is not notified any more (e.g. phone was off). */
    private const val NOTIFY_WINDOW_MS = 3 * HOUR

    val CALCIUM = Med("ca", "Kalcium 2 db", "kalcium", "08:00,14:00,20:00", 3)
    val MAGNESIUM = Med("mg", "Magnézium", "magnézium", "11:00,17:00", 4)
    val ALL = listOf(CALCIUM, MAGNESIUM)

    fun of(code: String?) = ALL.firstOrNull { it.code == code }

    fun other(m: Med) = if (m === CALCIUM) MAGNESIUM else CALCIUM

    fun prefs(ctx: Context) = ctx.getSharedPreferences("feeding", Context.MODE_PRIVATE)

    fun notifyOn(ctx: Context) = prefs(ctx).getBoolean(KEY_NOTIFY, false)

    fun setNotify(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_NOTIFY, on).apply()
        schedule(ctx)
    }

    /** "8:00, 14:00 20.00" -> sorted minutes; null if anything is not a time. */
    fun parseTimes(text: String): List<Int>? {
        val parts = text.split(Regex("""[,;\s]+""")).filter { it.isNotBlank() }
        if (parts.isEmpty()) return null
        val result = parts.map { p ->
            val m = Regex("""^(\d{1,2})(?:[:.](\d{2}))?$""").find(p) ?: return null
            val h = m.groupValues[1].toInt()
            val min = m.groupValues[2].ifEmpty { "0" }.toInt()
            if (h > 23 || min > 59) return null
            h * 60 + min
        }
        return result.distinct().sorted()
    }

    fun fmt(minutes: Int) = "%02d:%02d".format(minutes / 60, minutes % 60)

    fun midnight(t: Long): Long = Calendar.getInstance().apply {
        timeInMillis = t
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun todayAt(now: Long, minutes: Int): Long = Calendar.getInstance().apply {
        timeInMillis = midnight(now)
        set(Calendar.HOUR_OF_DAY, minutes / 60); set(Calendar.MINUTE, minutes % 60)
    }.timeInMillis

    /** The other pill, if it was taken less than [MIN_GAP_MS] ago: (pill, time). */
    fun tooClose(ctx: Context, m: Med): Pair<Med, Long>? {
        val o = other(m)
        val last = o.lastDose(ctx) ?: return null
        return if (System.currentTimeMillis() - last < MIN_GAP_MS) o to last else null
    }

    /** After a dose: drop its notification, plan the next alarm. */
    fun taken(ctx: Context, m: Med) {
        ctx.getSystemService(NotificationManager::class.java).cancel(m.notificationId)
        schedule(ctx)
    }

    /** (Re)plan the alarm for the next slot of either pill. Cheap; call after any change. */
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        if (!notifyOn(ctx)) {
            am.cancel(pending(ctx))
            return
        }
        val now = System.currentTimeMillis()
        val next = ALL.flatMap { m -> m.times(ctx).flatMap { listOf(todayAt(now, it), todayAt(now + 24 * HOUR, it)) } }
            .filter { it > now + 30_000 }
            .minOrNull() ?: return
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending(ctx))
    }

    /** Notify for each pill whose latest due slot is not taken yet (once per slot). */
    fun check(ctx: Context) {
        if (!notifyOn(ctx)) return
        val now = System.currentTimeMillis()
        val day = midnight(now)
        for (m in ALL) {
            val slots = m.times(ctx)
            val due = slots.indices.lastOrNull { todayAt(now, slots[it]) <= now } ?: continue
            val dueAt = todayAt(now, slots[due])
            if (now - dueAt > NOTIFY_WINDOW_MS) continue
            if (m.countToday(ctx) > due) continue
            val key = "med_notified_${m.code}"
            val tag = "$day/$due"
            if (prefs(ctx).getString(key, "") == tag) continue
            prefs(ctx).edit().putString(key, tag).apply()
            notify(ctx, m, due + 1, slots.size)
        }
        schedule(ctx)
    }

    private fun notify(ctx: Context, m: Med, n: Int, perDay: Int) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Anya: kalcium, magnézium", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(ctx, 41, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val done = PendingIntent.getBroadcast(
            ctx, 50 + m.notificationId,
            Intent(ctx, MedsReceiver::class.java).setAction(ACTION_TAKEN).putExtra("med", m.code),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val warn = tooClose(ctx, m)?.let { (o, t) ->
            "\n" + L.t("${o.label()} csak ${minutesAgo(t)} perce volt – várj vele, ha lehet.",
                "${o.label()} erst vor ${minutesAgo(t)} Min – wenn möglich noch warten.",
                "${o.label()} only ${minutesAgo(t)} min ago – wait a bit if you can.")
        } ?: ""
        val text = L.t("$n./$perDay. adag ideje", "Dosis $n/$perDay fällig", "Dose $n/$perDay due") + warn
        val n2 = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(L.entry(m.title))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, L.t("Bevettem", "Genommen", "Taken"), done).build())
            .setAutoCancel(true)
            .build()
        try {
            nm.notify(m.notificationId, n2)
        } catch (e: SecurityException) {
            // notification permission denied
        }
    }

    private fun minutesAgo(t: Long) = (System.currentTimeMillis() - t) / 60_000

    const val ACTION_TAKEN = "hu.csicsi.szoptatas.MED_TAKEN"

    private fun pending(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 40, Intent(ctx, MedsReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

/** Alarm for the next pill slot, and the "Bevettem" button in the notification. */
class MedsReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        L.load(ctx)
        if (intent.action == Meds.ACTION_TAKEN) {
            val m = Meds.of(intent.getStringExtra("med")) ?: return
            val r = QuickLog.log(ctx, m.title)
            Meds.taken(ctx, m)
            QuickLog.toast(ctx, m.title, r)
            FeedWidget.refreshAll(ctx)
            WearSync.publish(ctx, QuickLog.message(m.title, r))
            return
        }
        // a dose logged on the other phone may not have synced yet: pull first, then check
        Feeding.requestSync(ctx)
        val pending = goAsync()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            Meds.check(ctx)
            pending.finish()
        }, 8_000)
    }
}

/** Alarms are lost on reboot (and sometimes on update): plan them again. */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        FeedAlert.schedule(ctx)
        Reminder.schedule(ctx)
        Meds.schedule(ctx)
    }
}
