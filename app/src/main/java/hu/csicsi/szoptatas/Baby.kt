package hu.csicsi.szoptatas

import android.content.Context
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Calendar

/** Birth date (defaults to 13 Nov 2026) and helpers that depend on it. */
object Baby {
    private const val KEY_BIRTH = "birth"
    const val DAY = 24L * 60 * 60 * 1000

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("feeding", Context.MODE_PRIVATE)

    fun birth(ctx: Context): Long = prefs(ctx).getLong(KEY_BIRTH, Calendar.getInstance().apply {
        set(2026, Calendar.NOVEMBER, 13, 0, 0, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis)

    fun setBirth(ctx: Context, t: Long) = prefs(ctx).edit().putLong(KEY_BIRTH, t).apply()

    fun ageDays(ctx: Context, at: Long = System.currentTimeMillis()) = (at - birth(ctx)).toDouble() / DAY

    private fun date(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).toLocalDate()

    /** Age in whole calendar days: 0 on the day of birth. */
    fun dayNumber(ctx: Context, at: Long = System.currentTimeMillis()): Int =
        ChronoUnit.DAYS.between(date(birth(ctx)), date(at)).toInt()

    /** "43. nap" / "Tag 43" / "day 43" */
    fun dayLabel(day: Int) = L.t("$day. nap", "Tag $day", "day $day")

    fun weekLabel(week: Int) = L.t("$week. hét", "$week. Wo", "wk $week")

    /** "6 hetes 1 napos"; weeks up to 3 months, then months, from 2 years on years. Empty before birth. */
    fun ageText(ctx: Context, at: Long = System.currentTimeMillis()): String {
        val days = dayNumber(ctx, at)
        if (days < 0) return ""
        val p = Period.between(date(birth(ctx)), date(at))
        val months = p.toTotalMonths().toInt()
        val parts = when {
            months >= 24 -> listOf(p.years to 3, p.months to 2)
            months >= 3 -> listOf(months to 2, p.days to 0)
            days >= 7 -> listOf(days / 7 to 1, days % 7 to 0)
            else -> listOf(days to 0)
        }
        // leave out a trailing zero ("6 hetes"), but keep "0 napos" on the day of birth
        return parts.filterIndexed { i, (n, _) -> i == 0 || n > 0 }
            .joinToString(L.t(" ", ", ", ", ")) { (n, unit) -> "$n ${unitName(n, unit)}" }
    }

    private fun unitName(n: Int, unit: Int) = when (unit) {
        0 -> L.t("napos", if (n == 1) "Tag" else "Tage", if (n == 1) "day" else "days")
        1 -> L.t("hetes", if (n == 1) "Woche" else "Wochen", if (n == 1) "week" else "weeks")
        2 -> L.t("hónapos", if (n == 1) "Monat" else "Monate", if (n == 1) "month" else "months")
        else -> L.t("éves", if (n == 1) "Jahr" else "Jahre", if (n == 1) "year" else "years")
    }

    /** Age marks for the since-birth charts, age in days to label: weeks at first, then months. */
    fun ageTicks(ctx: Context, lastDay: Int): List<Pair<Int, String>> {
        if (lastDay <= 98) {
            val step = if (lastDay <= 56) 1 else 2
            return (0..lastDay / 7 step step).map { it * 7 to weekLabel(it) }
        }
        val born = date(birth(ctx))
        val months = ChronoUnit.MONTHS.between(born, born.plusDays(lastDay.toLong())).toInt()
        return (0..months step (months / 8 + 1)).map {
            ChronoUnit.DAYS.between(born, born.plusMonths(it.toLong())).toInt() to L.t("$it hó", "$it Mon", "$it mo")
        }
    }

    /** e.g. "63." — WHO weight-for-age percentile for boys. */
    fun percentileText(ctx: Context, grams: Int, at: Long = System.currentTimeMillis()): String {
        val p = Growth.percentile(ageDays(ctx, at), grams / 1000.0)
        return when {
            p < 1 -> "<1."
            p > 99 -> ">99."
            else -> "${Math.round(p)}."
        }
    }
}
