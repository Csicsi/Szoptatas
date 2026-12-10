package hu.csicsi.szoptatas

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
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
        "d" -> L.t("D-vitamin", "Vitamin D", "Vitamin D")
        "b6" -> L.t("B6-vitamin", "Vitamin B6", "Vitamin B6")
        "fb" -> "Fembion"
        "mb" -> "Mambiotic"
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
 * Calcium (2 pills, 3× a day) and magnesium (2× a day), not at the same time,
 * vitamin B6 (2 pills, 3× a day, fine together with calcium),
 * plus Noel's daily vitamin D and mother's daily Fembion and Mambiotic (only reminded, no gap rule).
 * The default times keep 3 hours between the two; logging one within [MIN_GAP_MS]
 * of the other asks first. Doses are read from the shared calendar, so a dose
 * logged on either phone (or the watch) counts.
 */
object Meds {
    const val HOUR = 60L * 60 * 1000
    const val MIN_GAP_MS = 2 * HOUR
    private const val KEY_NOTIFY = "meds_notify"
    private const val KEY_MODE = "meds_mode"
    private const val CHANNEL = "meds"
    private const val CHANNEL_SILENT = "meds_silent"
    private const val CHANNEL_ALARM = "meds_alarm"
    const val SNOOZE_MS = 10 * 60_000L
    /** A slot older than this is not notified any more (e.g. phone was off). */
    private const val NOTIFY_WINDOW_MS = 3 * HOUR

    val CALCIUM = Med("ca", "Kalcium 2 db", "kalcium", "08:00,14:00,20:00", 3)
    val MAGNESIUM = Med("mg", "Magnézium", "magnézium", "11:00,17:00", 4)
    val VITAMIN_D = Med("d", "D-vitamin (Noel)", "d-vitamin", "10:00", 5)
    // title without "vitamin": the D-vitamin check looks for that word
    val B6 = Med("b6", "B6 2 db", "b6", "08:00,14:00,20:00", 6)
    // once a day; titles without "vitamin" for the same reason
    val FEMBION = Med("fb", "Fembion", "fembion", "09:00", 7)
    val MAMBIOTIC = Med("mb", "Mambiotic", "mambiotic", "09:00", 8)
    val ALL = listOf(CALCIUM, MAGNESIUM, B6, VITAMIN_D, FEMBION, MAMBIOTIC)

    fun of(code: String?) = ALL.firstOrNull { it.code == code }

    /** The pill that must not be taken together with [m]; null for vitamin D and B6. */
    fun other(m: Med) = when (m) {
        CALCIUM -> MAGNESIUM
        MAGNESIUM -> CALCIUM
        else -> null
    }

    fun prefs(ctx: Context) = ctx.getSharedPreferences("feeding", Context.MODE_PRIVATE)

    /** How a due dose is announced. Per phone, so each of you can choose. */
    enum class Mode { OFF, NOTIFY, SILENT, FULLSCREEN_SILENT, FULLSCREEN }

    fun mode(ctx: Context): Mode {
        val p = prefs(ctx)
        val saved = p.getString(KEY_MODE, null)
        if (saved != null) return Mode.entries.firstOrNull { it.name == saved } ?: Mode.OFF
        // before the modes there was only an on/off switch
        return if (p.getBoolean(KEY_NOTIFY, false)) Mode.NOTIFY else Mode.OFF
    }

    fun setMode(ctx: Context, m: Mode) {
        prefs(ctx).edit().putString(KEY_MODE, m.name).apply()
        schedule(ctx)
    }

    fun notifyOn(ctx: Context) = mode(ctx) != Mode.OFF

    fun modeLabel(m: Mode) = when (m) {
        Mode.OFF -> L.t("Ki", "Aus", "Off")
        Mode.NOTIFY -> L.t("Értesítés hanggal", "Benachrichtigung mit Ton", "Notification with sound")
        Mode.SILENT -> L.t("Néma értesítés", "Stille Benachrichtigung", "Silent notification")
        Mode.FULLSCREEN_SILENT -> L.t("Teljes képernyő, néma (feloldáskor látszik)", "Vollbild, lautlos (beim Entsperren)", "Full screen, silent (shows when you unlock)")
        Mode.FULLSCREEN -> L.t("Teljes képernyős ébresztő", "Vollbild-Wecker", "Full-screen alarm")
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
        val o = other(m) ?: return null
        val last = o.lastDose(ctx) ?: return null
        return if (System.currentTimeMillis() - last < MIN_GAP_MS) o to last else null
    }

    /** After a dose: drop its notification and snooze, plan the next alarm. */
    fun taken(ctx: Context, m: Med) {
        ctx.getSystemService(NotificationManager::class.java).cancel(m.notificationId)
        ctx.getSystemService(AlarmManager::class.java).cancel(snoozePending(ctx, m))
        schedule(ctx)
    }

    /** Log a dose from outside the app screen (notification button, alarm screen). */
    fun logTaken(ctx: Context, m: Med) {
        val r = QuickLog.log(ctx, m.title)
        taken(ctx, m)
        QuickLog.toast(ctx, m.title, r)
        FeedWidget.refreshAll(ctx)
        WearSync.publish(ctx, QuickLog.message(m.title, r))
    }

    /** Ask again in [SNOOZE_MS]; the notification goes away until then. */
    fun snooze(ctx: Context, m: Med) {
        ctx.getSystemService(NotificationManager::class.java).cancel(m.notificationId)
        setAlarm(ctx, System.currentTimeMillis() + SNOOZE_MS, snoozePending(ctx, m))
    }

    /** Stop the alarm sound but keep the reminder (re-posted without sound). */
    fun mute(ctx: Context, m: Med) {
        val s = m.status(ctx)
        if (s.taken >= s.perDay) return
        // cancel first: an update alone may keep the insistent sound going
        ctx.getSystemService(NotificationManager::class.java).cancel(m.notificationId)
        notify(ctx, m, s.taken + 1, s.perDay, Mode.SILENT)
    }

    const val TEST_ID = 9
    const val ACTION_TEST = "hu.csicsi.szoptatas.MED_TEST"

    /** Try the chosen mode: a test reminder in 10 s (lock the phone meanwhile). Logs nothing. */
    fun scheduleTest(ctx: Context) {
        val pi = PendingIntent.getBroadcast(
            ctx, 99, Intent(ctx, MedsReceiver::class.java).setAction(ACTION_TEST),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        setAlarm(ctx, System.currentTimeMillis() + 10_000, pi)
    }

    fun cancelTest(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).cancel(TEST_ID)

    /** Doses that are due now and not logged yet (for the alarm screen). */
    fun dueNow(ctx: Context): List<Med> = ALL.filter { it.status(ctx).overdue }

    /** Exact when Android allows it (alarm must ring on time), else the usual inexact one. */
    private fun setAlarm(ctx: Context, at: Long, pi: PendingIntent) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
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
            .filter { it > now + 1_000 }
            .minOrNull() ?: return
        setAlarm(ctx, next, pending(ctx))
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
            // keyed by the slot's time, not its index: moving a time (e.g. 20:00 -> 20:56)
            // must ring again even if the old slot was already notified today
            val tag = "$day/${slots[due]}"
            if (prefs(ctx).getString(key, "") == tag) continue
            prefs(ctx).edit().putString(key, tag).apply()
            notify(ctx, m, due + 1, slots.size, mode(ctx))
        }
        schedule(ctx)
    }

    /** Snooze ran out: ask again if the dose is still not logged. */
    fun snoozeDue(ctx: Context, m: Med) {
        if (!notifyOn(ctx)) return
        val s = m.status(ctx)
        if (s.taken >= s.perDay) return
        notify(ctx, m, s.taken + 1, s.perDay, mode(ctx))
    }

    private fun channels(nm: NotificationManager) {
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Kalcium, magnézium, B6, D-vitamin, Fembion, Mambiotic", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_SILENT, "Vitaminok – néma", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)
            enableVibration(false)
        })
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ALARM, "Vitaminok – ébresztő", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            )
            enableVibration(true)
        })
    }

    fun notifyTest(ctx: Context) = notify(ctx, VITAMIN_D, 1, 1, mode(ctx).let { if (it == Mode.OFF) Mode.NOTIFY else it }, test = true)

    private fun notify(ctx: Context, m: Med, n: Int, perDay: Int, mode: Mode, test: Boolean = false) {
        if (mode == Mode.OFF) return
        val id = if (test) TEST_ID else m.notificationId
        val nm = ctx.getSystemService(NotificationManager::class.java)
        channels(nm)
        val channel = when (mode) {
            Mode.FULLSCREEN -> CHANNEL_ALARM
            Mode.SILENT, Mode.FULLSCREEN_SILENT -> CHANNEL_SILENT
            else -> CHANNEL
        }
        val fullScreen = mode == Mode.FULLSCREEN || mode == Mode.FULLSCREEN_SILENT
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
        val text = (if (perDay == 1) L.t("Ma még nem volt", "Heute noch nicht", "Not given today yet")
            else L.t("$n./$perDay. adag ideje", "Dosis $n/$perDay fällig", "Dose $n/$perDay due")) + warn
        val later = PendingIntent.getBroadcast(
            ctx, 70 + m.notificationId,
            Intent(ctx, MedsReceiver::class.java).setAction(ACTION_SNOOZE).putExtra("med", m.code),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val shown = if (test) L.t("Próba – nem kell bevenni semmit", "Test – nichts einzunehmen", "Test – nothing to take") else text
        val b = Notification.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(if (test) L.t("Próba emlékeztető", "Test-Erinnerung", "Test reminder") else L.entry(m.title))
            .setContentText(shown)
            .setStyle(Notification.BigTextStyle().bigText(shown))
            .setContentIntent(open)
            .setAutoCancel(true)
        if (!test) {
            b.addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, L.t("Bevettem", "Genommen", "Taken"), done).build())
            b.addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, L.t("10 perc múlva", "In 10 Min", "In 10 min"), later).build())
        }
        if (mode == Mode.FULLSCREEN) {
            val mute = PendingIntent.getBroadcast(
                ctx, 90 + id,
                Intent(ctx, MedsReceiver::class.java).setAction(ACTION_MUTE).putExtra("med", m.code).putExtra("test", test),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            b.addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, L.t("Némít", "Stumm", "Mute"), mute).build())
        }
        if (fullScreen) {
            val screen = PendingIntent.getActivity(
                ctx, 80 + id,
                Intent(ctx, MedAlarmActivity::class.java)
                    .putExtra("med", m.code)
                    .putExtra("test", test)
                    .putExtra("ring", mode == Mode.FULLSCREEN)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            b.setCategory(Notification.CATEGORY_ALARM)
                .setFullScreenIntent(screen, true)
                .setContentIntent(screen)
        }
        val n2 = b.build()
        // ring until someone reacts (Bevettem / 10 perc / Némít)
        if (mode == Mode.FULLSCREEN) n2.flags = n2.flags or Notification.FLAG_INSISTENT
        try {
            nm.notify(id, n2)
        } catch (e: SecurityException) {
            // notification permission denied
        }
    }

    private fun minutesAgo(t: Long) = (System.currentTimeMillis() - t) / 60_000

    const val ACTION_TAKEN = "hu.csicsi.szoptatas.MED_TAKEN"
    const val ACTION_SNOOZE = "hu.csicsi.szoptatas.MED_SNOOZE"
    const val ACTION_MUTE = "hu.csicsi.szoptatas.MED_MUTE"
    const val ACTION_SNOOZE_DUE = "hu.csicsi.szoptatas.MED_SNOOZE_DUE"

    private fun snoozePending(ctx: Context, m: Med) = PendingIntent.getBroadcast(
        ctx, 60 + m.notificationId,
        Intent(ctx, MedsReceiver::class.java).setAction(ACTION_SNOOZE_DUE).putExtra("med", m.code),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun pending(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 40, Intent(ctx, MedsReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

/** Alarm for the next pill slot, and the "Bevettem" button in the notification. */
class MedsReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        L.load(ctx)
        when (intent.action) {
            Meds.ACTION_TAKEN -> {
                Meds.of(intent.getStringExtra("med"))?.let { Meds.logTaken(ctx, it) }
                return
            }
            Meds.ACTION_SNOOZE -> {
                Meds.of(intent.getStringExtra("med"))?.let { Meds.snooze(ctx, it) }
                return
            }
            Meds.ACTION_TEST -> {
                Meds.notifyTest(ctx)
                return
            }
            Meds.ACTION_MUTE -> {
                if (intent.getBooleanExtra("test", false)) {
                    Meds.cancelTest(ctx)
                    return
                }
                Meds.of(intent.getStringExtra("med"))?.let { Meds.mute(ctx, it) }
                return
            }
            Meds.ACTION_SNOOZE_DUE -> {
                val m = Meds.of(intent.getStringExtra("med")) ?: return
                Feeding.requestSync(ctx)
                val pending = goAsync()
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    Meds.snoozeDue(ctx, m)
                    pending.finish()
                }, 8_000)
                return
            }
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
