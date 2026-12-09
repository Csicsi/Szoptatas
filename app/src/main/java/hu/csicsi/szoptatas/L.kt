package hu.csicsi.szoptatas

import android.content.Context
import java.util.Locale

/**
 * Screen language (Magyar / Deutsch / English), chosen in the app menu.
 * Calendar entries always stay Hungarian: the app parses them and they are shared
 * between both phones; only what is shown on screen is translated.
 */
object L {
    enum class Lang(val code: String, val title: String) {
        HU("hu", "Magyar"), DE("de", "Deutsch"), EN("en", "English")
    }

    private const val KEY = "ui_language"
    var lang = Lang.HU
        private set

    fun load(ctx: Context) {
        val code = ctx.getSharedPreferences("feeding", Context.MODE_PRIVATE).getString(KEY, null)
        lang = Lang.entries.firstOrNull { it.code == code } ?: Lang.HU
    }

    fun set(ctx: Context, l: Lang) {
        ctx.getSharedPreferences("feeding", Context.MODE_PRIVATE).edit().putString(KEY, l.code).apply()
        lang = l
    }

    val locale: Locale get() = Locale(lang.code)

    /** Pick the text for the current language. */
    fun t(hu: String, de: String, en: String) = when (lang) {
        Lang.HU -> hu
        Lang.DE -> de
        Lang.EN -> en
    }

    fun side(s: Side) = when (s) {
        Side.LEFT -> t("Bal", "Links", "Left")
        Side.RIGHT -> t("Jobb", "Rechts", "Right")
    }

    /** "1 ó 20 p" / "1 Std 20 Min" / "1 h 20 min" */
    fun hm(minutes: Long): String = if (minutes >= 60) {
        "${minutes / 60} ${t("ó", "Std", "h")} ${minutes % 60} ${t("p", "Min", "min")}"
    } else {
        "$minutes ${t("p", "Min", "min")}"
    }

    // calendar title fragment (Hungarian) -> translations
    private val ENTRY = listOf(
        "Kakis pisis pelus" to ("Nasse Windel + Stuhl" to "Wet + dirty nappy"),
        "Pisis pelus" to ("Nasse Windel" to "Wet nappy"),
        "Kakis pelus" to ("Stuhlwindel" to "Dirty nappy"),
        "D-vitamin (Noel)" to ("Vitamin D" to "Vitamin D"),
        "Kalcium" to ("Calcium" to "Calcium"),
        "Magnézium" to ("Magnesium" to "Magnesium"),
        "B6 2 db" to ("Vitamin B6 2 Stk." to "Vitamin B6 2 pcs"),
        " db" to (" Stk." to " pcs"),
        "Tápszer" to ("Säuglingsmilch" to "Formula"),
        "tápszer" to ("Säuglingsmilch" to "formula"),
        "Anyatej" to ("Muttermilch" to "Breast milk"),
        "anyatej" to ("Muttermilch" to "breast milk"),
        "Pumpa" to ("Abgepumpt" to "Pumped"),
        "Fejés" to ("Abgepumpt" to "Pumped"),
        "Súly" to ("Gewicht" to "Weight"),
        "maradt" to ("Rest" to "left over"),
        "Szopi" to ("Stillen" to "Breastfeeding"),
        "(üveg)" to ("(Flasche)" to "(bottle)"),
    )

    /** Translates a Hungarian calendar title or bottle label for display. */
    fun entry(title: String): String {
        if (lang == Lang.HU) return title
        var s = title
        ENTRY.forEach { (hu, tr) -> s = s.replace(hu, if (lang == Lang.DE) tr.first else tr.second) }
        return s
    }
}
