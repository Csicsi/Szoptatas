package hu.csicsi.szoptatas

import android.app.Activity
import android.app.AlertDialog
import android.content.Context

/**
 * "Újdonságok" popup after an update. Add a new entry at the end with the next
 * id; ids are our own counter (CI build numbers aren't known when writing them).
 */
object Changelog {
    private const val KEY_SEEN = "changelog_seen"

    private class Item(val id: Int, val hu: String, val de: String, val en: String)

    private val ITEMS = listOf(
        Item(
            1,
            "• Hangparancs (teszt): mikrofon gomb fent. Pl. „bal”, „jobb”, „stop”, „csere”, „pisis pelus”, „kakis”, „tápszer 60”. A menüben kikapcsolható.\n" +
                "• Ikon hosszú nyomása → Hangparancs\n" +
                "• Ez az ablak: frissítés után megmutatja, mi új",
            "• Sprachbefehl (Test): Mikrofon-Knopf oben. Ungarisch, z. B. „bal”, „jobb”, „stop”, „pisis pelus”. Im Menü abschaltbar.\n" +
                "• Langes Drücken aufs Icon → Sprachbefehl\n" +
                "• Dieses Fenster: zeigt nach Updates, was neu ist",
            "• Voice command (test): mic button at the top. Hungarian, e.g. „bal”, „jobb”, „stop”, „pisis pelus”. Can be turned off in the menu.\n" +
                "• Long-press the app icon → voice command\n" +
                "• This window: shows what's new after updates",
        ),
        Item(
            2,
            "• Fembion és Mambiotic gomb (Anya), naponta egyszer, emlékeztetővel. Időpont a menüben.",
            "• Fembion- und Mambiotic-Knopf (Mama), einmal täglich, mit Erinnerung. Uhrzeit im Menü.",
            "• Fembion and Mambiotic buttons (Mother), once a day, with reminder. Time in the menu.",
        ),
        Item(
            3,
            "• Noel kora a főképernyőn, a név alatt\n" +
                "• Áttekintés → „Összes”: minden adat születéstől máig, vonalas grafikonokkal\n" +
                "• A grafikonokon dátum helyett Noel kora látszik; a napi idővonalon bal oldalt a dátum, jobb oldalt a kora",
            "• Noels Alter auf dem Hauptbildschirm, unter dem Namen\n" +
                "• Übersicht → „Alles”: alle Daten seit der Geburt als Liniendiagramme\n" +
                "• Diagramme zeigen Noels Alter statt des Datums; im Tagesverlauf links das Datum, rechts das Alter",
            "• Noel's age on the main screen, under the name\n" +
                "• Overview → “All”: everything since birth, as line charts\n" +
                "• Charts show Noel's age instead of the date; the daily timeline has the date on the left and his age on the right",
        ),
        Item(
            4,
            "• Alvás gomb a Szoptatás alatt: koppints, amikor elalszik, és újra, amikor felébred. Bármelyik telefonról leállítható.\n" +
                "• A szopi indítása befejezi az alvást, az alvás indítása pedig a szopit\n" +
                "• Fent látszik, mennyit aludt ma",
            "• Schlaf-Knopf unter Stillen: tippen, wenn er einschläft, und nochmal, wenn er aufwacht. Lässt sich von beiden Handys stoppen.\n" +
                "• Stillen starten beendet den Schlaf, Schlaf starten beendet das Stillen\n" +
                "• Oben steht, wie viel er heute geschlafen hat",
            "• Sleep button under Breastfeeding: tap when he falls asleep and again when he wakes up. Either phone can stop it.\n" +
                "• Starting a feed ends the sleep, starting a sleep ends the feed\n" +
                "• Today's total sleep is shown at the top",
        ),
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("feeding", Context.MODE_PRIVATE)

    /** Shows unseen entries once. Fresh installs start with everything marked as seen. */
    fun showIfNew(activity: Activity) {
        val p = prefs(activity)
        val latest = ITEMS.last().id
        val seen = if (p.contains(KEY_SEEN)) p.getInt(KEY_SEEN, 0) else if (isFreshInstall(activity)) latest else 0
        val fresh = ITEMS.filter { it.id > seen }
        p.edit().putInt(KEY_SEEN, latest).apply()
        if (fresh.isEmpty()) return
        AlertDialog.Builder(activity)
            .setTitle(L.t("Újdonságok", "Neu in dieser Version", "What's new") + " · ${Updates.versionName(activity)}")
            .setMessage(fresh.joinToString("\n\n") { L.t(it.hu, it.de, it.en) })
            .setPositiveButton("OK", null)
            .show()
    }

    private fun isFreshInstall(ctx: Context): Boolean = try {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        info.firstInstallTime == info.lastUpdateTime
    } catch (e: Exception) {
        true
    }
}
