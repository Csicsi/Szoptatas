package hu.csicsi.szoptatas

import android.content.Context
import java.util.Calendar

/** Numbers for today, parsed from calendar titles (app-made and hand-written ones). */
data class Summary(
    val feeds: Int,
    val feedMinutes: Long,
    val wet: Int,
    val dirty: Int,
    val formulaMl: Int,
    val breastMilkMl: Int,
    val pumpedMl: Int,
    val vitaminToday: Boolean,
    val lastIbuprofen: Long?,
    val lastWeight: Int?,
    val calciumToday: Int,
    val magnesiumToday: Int,
    val b6Today: Int,
    val fembionToday: Int,
    val mambioticToday: Int,
) {
    companion object {
        private val FORMULA = Regex("""(?i)(tápszer|táp)\D{0,3}(\d+)\s*ml""")
        private val MILK = Regex("""(?i)(anyatej|tej)\D{0,3}(\d+)\s*ml""")
        private val WEIGHT = Regex("""(?i)^(súly\s*)?(\d{4,5})\s*(g|gr)\b""")

        fun load(ctx: Context): Summary {
            val now = System.currentTimeMillis()
            val midnight = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val month = Feeding.entriesSince(ctx, now - 30L * 24 * 60 * 60 * 1000)
            val today = month.filter { it.start >= midnight }

            // side switches and short breaks count as one feed; only "HH:mm-HH:mm" titles have a duration
            val day = Stats.day(month, midnight)
            return Summary(
                feeds = day.feeds,
                feedMinutes = day.feedMinutes,
                wet = today.count { it.title.contains("pisis", ignoreCase = true) },
                dirty = today.count { it.title.contains("kakis", ignoreCase = true) },
                formulaMl = today.sumOf { FORMULA.find(it.title)?.groupValues?.get(2)?.toIntOrNull() ?: 0 },
                breastMilkMl = today.sumOf { MILK.find(it.title)?.groupValues?.get(2)?.toIntOrNull() ?: 0 },
                pumpedMl = day.pumpedMl,
                vitaminToday = today.any { it.title.contains("vitamin", ignoreCase = true) },
                lastIbuprofen = month.lastOrNull { it.title.contains("ibuprofen", ignoreCase = true) }?.start,
                calciumToday = today.count { Meds.CALCIUM.matches(it.title) },
                magnesiumToday = today.count { Meds.MAGNESIUM.matches(it.title) },
                b6Today = today.count { Meds.B6.matches(it.title) },
                fembionToday = today.count { Meds.FEMBION.matches(it.title) },
                mambioticToday = today.count { Meds.MAMBIOTIC.matches(it.title) },
                lastWeight = month.lastOrNull { WEIGHT.containsMatchIn(it.title.trim()) }
                    ?.let { WEIGHT.find(it.title.trim())?.groupValues?.get(2)?.toIntOrNull() },
            )
        }
    }
}
