package hu.csicsi.szoptatas

import android.app.Activity
import android.app.DatePickerDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** History: daily charts, feeding gaps and weight against the WHO curves. */
class DashboardActivity : Activity() {

    private lateinit var content: LinearLayout
    private val rangeButtons = mutableListOf<TextView>()
    private var days = 7
    private var selectedDay = Stats.startOfDay(System.currentTimeMillis())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        L.load(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(32))
        }
        root.addView(TextView(this).apply {
            text = L.t("Áttekintés", "Übersicht", "Overview")
            textSize = 30f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(getColor(R.color.text))
            setPadding(dp(4), 0, 0, dp(8))
        })
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(12))
            RANGES.forEach { n ->
                val b = TextView(this@DashboardActivity).apply {
                    text = if (n == ALL) L.t("Összes", "Alles", "All") else "$n ${L.t("nap", "Tage", "days")}"
                    textSize = 14f
                    setPadding(dp(14), dp(8), dp(14), dp(8))
                    setOnClickListener { days = n; render() }
                }
                rangeButtons += b
                addView(b, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = dp(6) })
            }
        })
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(content)
        setContentView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(root)
        }.also { it.padForSystemBars() })
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        rangeButtons.forEachIndexed { i, b ->
            val on = RANGES[i] == days
            b.setTextColor(if (on) Color.WHITE else getColor(R.color.text))
            b.background = GradientDrawable().apply {
                setColor(if (on) ACCENT else getColor(R.color.chip))
                cornerRadius = dp(16).toFloat()
            }
        }
        content.removeAllViews()
        if (days == ALL) {
            renderAll()
            return
        }

        val stats = Stats.lastDays(this, days)
        // his age under each bar: every day, or only full weeks when the bars get thin
        val labels = stats.map {
            val age = Baby.dayNumber(this, it.dayStart)
            when {
                age < 0 -> ""
                days <= 14 -> "$age"
                age % 7 == 0 -> Baby.weekLabel(age / 7)
                else -> ""
            }
        }
        val ageNote = if (days <= 14) L.t("Alul: Noel kora napokban.", "Unten: Noels Alter in Tagen.", "Bottom: Noel's age in days.")
        else L.t("Alul: Noel kora hetekben.", "Unten: Noels Alter in Wochen.", "Bottom: Noel's age in weeks.")

        weightCard()

        // daily timeline: when feeds happened, how long, how close together
        val timelineDays = minOf(days, 14)
        content.addView(card(
            L.t("Etetések napi idővonala", "Mahlzeiten im Tagesverlauf", "Feeds through the day"),
            TimelineView(this).apply {
                selected = selectedDay
                val rows = Stats.timeline(this@DashboardActivity, timelineDays)
                set(rows, rows.map { Baby.dayNumber(this@DashboardActivity, it.dayStart) })
                onDayClick = { selectedDay = it; render() }
            },
            note(L.t("Koppints egy napra a részletekhez.", "Tippe auf einen Tag für Details.", "Tap a day for details.")),
            legend(
                TimelineView.LEFT to L.t("szopi bal", "Stillen links", "breast left"),
                TimelineView.RIGHT to L.t("szopi jobb", "Stillen rechts", "breast right"),
                TimelineView.UNKNOWN to L.t("szopi (oldal nélkül)", "Stillen (ohne Seite)", "breast (side unknown)"),
            ),
            legend(TimelineView.FORMULA to L.t("tápszer (üveg)", "Säuglingsmilch (Flasche)", "formula (bottle)"), TimelineView.MILK to L.t("anyatej (üveg)", "Muttermilch (Flasche)", "breast milk (bottle)")),
            legend(PUMP to L.t("pumpa", "abgepumpt", "pumped")),
            gapLegend(),
        ))

        dayDetailCard()

        val recent = Stats.last24h(this)
        val gaps = Stats.breaks(recent)
        val gapText = if (gaps.isEmpty()) L.t("Az elmúlt 24 órában nincs elég adat.", "Zu wenig Daten in den letzten 24 Std.", "Not enough data in the last 24 h.") else {
            L.t("Elmúlt 24 óra", "Letzte 24 Std", "Last 24 h") + ": ${recent.size} " + L.t("etetés (szopi + üveg)", "Mahlzeiten (Brust + Flasche)", "feeds (breast + bottle)") + " · " + L.t("átlagos szünet", "Pause im Schnitt", "average break") + " ${hm(gaps.average().roundToInt().toLong())} · " + L.t("leghosszabb", "längste", "longest") + " ${hm(gaps.max())}"
        }
        val joinText = L.t(
            "Oldalváltás, böfi és ${Stats.SESSION_JOIN_MIN} percnél rövidebb szünet egy etetésnek számít; a szünet az etetés végétől a következő kezdetéig tart.",
            "Seitenwechsel, Bäuerchen und Pausen unter ${Stats.SESSION_JOIN_MIN} Min zählen als eine Mahlzeit; Pause = Ende einer Mahlzeit bis Beginn der nächsten.",
            "Side switches, burping and breaks under ${Stats.SESSION_JOIN_MIN} min count as one feed; a break runs from the end of one feed to the start of the next.",
        )
        content.addView(card(
            L.t("Etetések naponta", "Mahlzeiten pro Tag", "Feeds per day"),
            BarChartView(this).apply {
                set(
                    labels,
                    listOf(
                        ACCENT to stats.map { (it.feeds - it.topUps).toFloat() },
                        MIXED to stats.map { it.topUps.toFloat() },
                        FORMULA to stats.map { it.formulaFeeds.toFloat() },
                        TimelineView.MILK to stats.map { it.milkFeeds.toFloat() },
                    ),
                    segmentText = listOf(Color.WHITE, Color.WHITE, Color.WHITE, Color.parseColor("#4A1F31")),
                )
            },
            legend(
                ACCENT to L.t("csak szopi", "nur Stillen", "breast only"),
                MIXED to L.t("szopi + üveg", "Stillen + Flasche", "breast + bottle"),
            ),
            legend(
                FORMULA to L.t("csak tápszer", "nur Säuglingsmilch", "formula only"),
                TimelineView.MILK to L.t("csak anyatej üvegből", "nur Muttermilch (Flasche)", "breast milk bottle only"),
            ),
            note(ageNote),
            note((if (days <= 14) L.t("Felül az összes etetés. ", "Oben: alle Mahlzeiten. ", "Top: all feeds. ") else "") + L.t(
                "Szopi és üveg ${Stats.SESSION_JOIN_MIN} percen belül egy vegyes etetés.",
                "Stillen und Flasche innerhalb von ${Stats.SESSION_JOIN_MIN} Min = eine gemischte Mahlzeit.",
                "Breast and bottle within ${Stats.SESSION_JOIN_MIN} min = one mixed feed.",
            )),
            note(stats.filter { it.feedMinutes > 0 }.let { d ->
                if (d.isEmpty()) L.t("Időtartam: nincs -tól-ig adat.", "Dauer: keine Von-bis-Daten.", "Duration: no from–to data.")
                else L.t("Átlagosan", "Im Schnitt", "On average") + " ${d.map { it.feedMinutes }.average().roundToInt()} " + L.t("perc szopi naponta", "Min Stillen pro Tag", "min breastfeeding per day")
            }),
            note(gapText),
            note(joinText),
        ))

        content.addView(card(
            L.t("Pelus naponta", "Windeln pro Tag", "Nappies per day"),
            BarChartView(this).apply {
                set(
                    labels,
                    listOf(
                        PEE to stats.map { it.wet.toFloat() },
                        POO to stats.map { it.dirty.toFloat() },
                    ),
                    segmentText = listOf(Color.parseColor("#3A2E05"), Color.WHITE),
                )
            },
            legend(PEE to L.t("pisis", "nass", "wet"), POO to L.t("kakis", "Stuhl", "dirty")),
            note(L.t("Ma", "Heute", "Today") + ": ${stats.last().wet} " + L.t("pisis", "nass", "wet") + " · ${stats.last().dirty} " + L.t("kakis", "Stuhl", "dirty")),
        ))

        if (stats.any { it.formulaMl + it.breastMilkMl > 0 }) {
            content.addView(card(
                L.t("Táp és anyatej (ml)", "Säuglingsmilch und Muttermilch (ml)", "Formula and breast milk (ml)"),
                BarChartView(this).apply {
                    set(labels, listOf(
                        FORMULA to stats.map { it.formulaMl.toFloat() },
                        MILK to stats.map { it.breastMilkMl.toFloat() },
                    ))
                },
                legend(FORMULA to L.t("tápszer", "Säuglingsmilch", "formula"), MILK to L.t("anyatej", "Muttermilch", "breast milk")),
            ))
        }

        if (stats.any { it.pumpedMl > 0 }) {
            content.addView(card(
                L.t("Pumpa (ml)", "Abgepumpt (ml)", "Pumped (ml)"),
                BarChartView(this).apply {
                    set(labels, listOf(PUMP to stats.map { it.pumpedMl.toFloat() }))
                },
                note(L.t("Ma", "Heute", "Today") + ": ${stats.last().pumpedMl} ml"),
            ))
        }
    }

    /** Everything since birth: the course only, no numbers. Today is left out, half a day would look like a drop. */
    private fun renderAll() {
        weightCard()

        val age = Baby.dayNumber(this).coerceIn(1, MAX_DAYS)
        val stats = Stats.lastDays(this, age + 1).dropLast(1)
            .dropWhile { it.feeds + it.formulaFeeds + it.milkFeeds + it.wet + it.dirty + it.pumpedMl == 0 }
        if (stats.isEmpty()) {
            content.addView(note(L.t("Még nincs elég adat.", "Noch zu wenig Daten.", "Not enough data yet.")))
            return
        }
        val firstDay = Baby.dayNumber(this, stats.first().dayStart)
        val ticks = Baby.ageTicks(this, Baby.dayNumber(this))
        fun chart(vararg lines: Pair<Int, (DayStats) -> Int>) = LineChartView(this).apply {
            set(firstDay, lines.map { (color, value) -> LineChartView.Line(color, stats.map { value(it).toFloat() }) }, ticks)
        }

        val rows = Stats.timeline(this, age + 1).drop(1).dropLastWhile { it.items.isEmpty() }
        content.addView(card(
            L.t("Etetések napi idővonala", "Mahlzeiten im Tagesverlauf", "Feeds through the day"),
            TimelineView(this).apply {
                set(rows, rows.map { Baby.dayNumber(this@DashboardActivity, it.dayStart) }, ticks.toMap())
            },
            legend(
                TimelineView.LEFT to L.t("szopi bal", "Stillen links", "breast left"),
                TimelineView.RIGHT to L.t("szopi jobb", "Stillen rechts", "breast right"),
            ),
            legend(TimelineView.UNKNOWN to L.t("szopi (oldal nélkül)", "Stillen (ohne Seite)", "breast (side unknown)")),
            gapLegend(),
        ))

        val total = getColor(R.color.text)
        content.addView(card(
            L.t("Etetések naponta", "Mahlzeiten pro Tag", "Feeds per day"),
            chart(
                TimelineView.MILK to { it.milkFeeds },
                FORMULA to { it.formulaFeeds },
                MIXED to { it.topUps },
                ACCENT to { it.feeds - it.topUps },
                total to { it.feeds + it.formulaFeeds + it.milkFeeds },
            ),
            legend(
                total to L.t("összes", "alle", "all"),
                ACCENT to L.t("csak szopi", "nur Stillen", "breast only"),
                MIXED to L.t("szopi + üveg", "Stillen + Flasche", "breast + bottle"),
            ),
            legend(
                FORMULA to L.t("csak tápszer", "nur Säuglingsmilch", "formula only"),
                TimelineView.MILK to L.t("csak anyatej üvegből", "nur Muttermilch (Flasche)", "breast milk bottle only"),
            ),
        ))

        content.addView(card(
            L.t("Pelus naponta", "Windeln pro Tag", "Nappies per day"),
            chart(PEE to { it.wet }, POO to { it.dirty }),
            legend(PEE to L.t("pisis", "nass", "wet"), POO to L.t("kakis", "Stuhl", "dirty")),
        ))

        if (stats.any { it.formulaMl + it.breastMilkMl > 0 }) {
            content.addView(card(
                L.t("Táp és anyatej (ml)", "Säuglingsmilch und Muttermilch (ml)", "Formula and breast milk (ml)"),
                chart(FORMULA to { it.formulaMl }, MILK to { it.breastMilkMl }),
                legend(FORMULA to L.t("tápszer", "Säuglingsmilch", "formula"), MILK to L.t("anyatej", "Muttermilch", "breast milk")),
            ))
        }

        if (stats.any { it.pumpedMl > 0 }) {
            content.addView(card(L.t("Pumpa (ml)", "Abgepumpt (ml)", "Pumped (ml)"), chart(PUMP to { it.pumpedMl })))
        }
    }

    /** One day as a list: each feed with its minutes, and the break before the next one. */
    private fun dayDetailCard() {
        val today = Stats.startOfDay(System.currentTimeMillis())
        val (before, sessions, pumps) = Stats.dayDetail(this, selectedDay)
        val dayName = SimpleDateFormat(L.t("MMM d. EEEE", "EEEE, d. MMM", "EEEE, MMM d"), L.locale).format(Date(selectedDay)) +
            (if (selectedDay == today) " (" + L.t("ma", "heute", "today") + ")" else "") +
            Baby.dayNumber(this, selectedDay).let { if (it >= 0) "\n" + Baby.dayLabel(it) else "" }

        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(navButton("‹") { selectedDay = Stats.addDays(selectedDay, -1); render() })
            addView(TextView(this@DashboardActivity).apply {
                text = dayName
                textSize = 16f
                gravity = android.view.Gravity.CENTER
                setTextColor(getColor(R.color.text))
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(navButton("›") { if (selectedDay < today) { selectedDay = Stats.addDays(selectedDay, 1); render() } }.apply {
                alpha = if (selectedDay < today) 1f else 0.3f
            })
        }

        val breastfeeds = sessions.filter { it.isBreastfeed }
        val known = breastfeeds.filter { it.hasKnownLength }
        val totalMin = known.sumOf { it.breastMinutes }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, 0) }
        val gapsMin = mutableListOf<Long>()
        // sessions and pumping in time order; pumping does not break or end a pause
        val rows = (sessions.map { it.start to it } + pumps.map { it.start to it }).sortedBy { it.first }.map { it.second }
        var prev = before
        rows.forEach { row ->
            when (row) {
                is TimelineItem -> list.addView(itemRow(row))
                is FeedSession -> {
                    prev?.let { p ->
                        val gap = (row.start - p.end) / 60_000
                        if (gap > 0) {
                            gapsMin += gap
                            list.addView(gapRow(gap))
                        }
                    }
                    if (row.items.size > 1 && row.isBreastfeed) list.addView(sessionHeader(row))
                    row.items.forEachIndexed { i, item ->
                        if (i > 0) {
                            val pause = (item.start - row.items.take(i).maxOf { it.end }) / 60_000
                            if (pause > 0) list.addView(innerPauseRow(pause))
                        }
                        list.addView(itemRow(item, indent = row.items.size > 1 && row.isBreastfeed))
                    }
                    prev = row
                }
            }
        }
        if (rows.isEmpty()) list.addView(note(L.t("Erre a napra nincs etetés rögzítve.", "Für diesen Tag ist nichts eingetragen.", "Nothing logged for this day.")))

        val head = buildList {
            add("${breastfeeds.size} " + L.t("szopi", "× Stillen", "breastfeeds") + if (known.isNotEmpty()) " · ${hm(totalMin)} " + L.t("összesen", "gesamt", "total") + " · " + L.t("átlag", "Schnitt", "avg") + " ${hm(totalMin / known.size)}" else "")
            val bottles = sessions.sumOf { s -> s.items.count { it.bottle != null } }
            if (bottles > 0) add("$bottles " + L.t("üveg", "Flaschen", "bottles"))
            if (pumps.isNotEmpty()) add(L.t("pumpa", "abgepumpt", "pumped") + " ${pumps.size}× · ${pumps.sumOf { it.pumpMl ?: 0 }} ml")
            val longGaps = gapsMin.count { it >= LONG_GAP_MIN }
            if (longGaps > 0) add("$longGaps " + L.t("hosszú szünet (2 ó+)", "lange Pausen (2 Std+)", "long breaks (2 h+)") + " · " + L.t("összesen", "gesamt", "total") + " ${hm(gapsMin.filter { it >= LONG_GAP_MIN }.sum())}")
            if (gapsMin.isNotEmpty()) add(L.t("átlag szünet", "Pause im Schnitt", "average break") + " ${hm(gapsMin.average().roundToInt().toLong())} · " + L.t("leghosszabb", "längste", "longest") + " ${hm(gapsMin.max())}")
        }.joinToString("\n")

        content.addView(card(L.t("Nap részletei", "Tagesdetails", "Day details"), nav, note(head), list))
    }

    private fun itemRow(item: TimelineItem, indent: Boolean = false): View {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val mins = (item.end - item.start) / 60_000
        val color = when {
            item.isPump -> PUMP
            item.bottle != null -> if (item.bottle.startsWith("táp")) TimelineView.FORMULA else TimelineView.MILK
            item.side == Side.LEFT -> TimelineView.LEFT
            item.side == Side.RIGHT -> TimelineView.RIGHT
            else -> TimelineView.UNKNOWN
        }
        val time = when {
            item.bottle != null || item.isPump || !item.hasLength -> fmt.format(Date(item.start))
            item.running -> "${fmt.format(Date(item.start))}–" + L.t("most", "jetzt", "now")
            else -> "${fmt.format(Date(item.start))}–${fmt.format(Date(item.end))}"
        }
        val what = when {
            item.isPump -> L.entry("Pumpa ${item.pumpMl} ml")
            item.bottle != null -> L.entry("${item.bottle} (üveg)")
            !item.hasLength -> "${item.side?.let { L.side(it) } ?: L.t("szopi", "Stillen", "breastfeed")} · ? " + L.t("p", "Min", "min")
            else -> "${item.side?.let { L.side(it) } ?: L.t("szopi", "Stillen", "breastfeed")} · ${hm(mins)}" + if (item.running) " (" + L.t("fut", "läuft", "running") + ")" else ""
        }
        // bar length: 60 min = full width, so long feeds stand out
        val frac = if (!item.isBreast || !item.hasLength) 0f else (mins / 60f).coerceIn(0.04f, 1f)
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(if (indent) dp(8) else 0, dp(4), 0, dp(4))
            addView(TextView(this@DashboardActivity).apply {
                text = time
                textSize = 14f
                setTextColor(getColor(R.color.text))
            }, LinearLayout.LayoutParams(dp(if (indent) 88 else 96), LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(LinearLayout(this@DashboardActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@DashboardActivity).apply {
                    text = what
                    textSize = 14f
                    setTextColor(getColor(R.color.text))
                })
                if (frac > 0f) {
                    addView(LinearLayout(this@DashboardActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        weightSum = 1f
                        addView(View(this@DashboardActivity).apply {
                            background = GradientDrawable().apply { setColor(color); cornerRadius = dp(4).toFloat() }
                        }, LinearLayout.LayoutParams(0, dp(8), frac))
                    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(8)).apply { topMargin = dp(3) })
                } else {
                    addView(View(this@DashboardActivity).apply {
                        background = GradientDrawable().apply { setColor(color); shape = GradientDrawable.OVAL }
                    }, LinearLayout.LayoutParams(dp(10), dp(10)).apply { topMargin = dp(3) })
                }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    /** Title line of a feed made of several parts: "1 etetés · 30 p szopi". */
    private fun sessionHeader(session: FeedSession): View = TextView(this).apply {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val until = if (session.running) L.t("most", "jetzt", "now") else fmt.format(Date(session.end))
        text = "${fmt.format(Date(session.start))}–$until · " + L.t("egy etetés", "eine Mahlzeit", "one feed") +
            if (session.hasKnownLength) " · ${hm(session.breastMinutes)} " + L.t("szopi", "Stillen", "at the breast") else ""
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(getColor(R.color.text))
        setPadding(0, dp(6), 0, dp(2))
    }

    /** Short pause inside one feed (side switch, burping); not counted as a break. */
    private fun innerPauseRow(minutes: Long): View = TextView(this).apply {
        text = L.t("csere / böfi", "Wechsel / Bäuerchen", "switch / burp") + " ${hm(minutes)}"
        textSize = 12f
        setTextColor(getColor(R.color.muted))
        setPadding(dp(96), 0, 0, 0)
    }

    /** Breaks of 2 h+ are marked orange: a rough way to spot the longer naps. */
    private fun gapRow(minutes: Long): View {
        val long = minutes >= LONG_GAP_MIN
        val label = TextView(this).apply {
            text = (if (long) L.t("hosszú szünet", "lange Pause", "long break") else L.t("szünet", "Pause", "break")) + " ${hm(minutes)}"
            textSize = if (long) 13f else 12f
            if (long) {
                setTextColor(Color.WHITE)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setPadding(dp(10), dp(3), dp(10), dp(3))
                background = GradientDrawable().apply { setColor(LONG_GAP); cornerRadius = dp(10).toFloat() }
            } else {
                setTextColor(getColor(R.color.muted))
            }
        }
        return LinearLayout(this).apply {
            setPadding(dp(96), dp(2), 0, dp(2))
            addView(label, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
        }
    }

    private fun navButton(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 24f
        gravity = android.view.Gravity.CENTER
        setTextColor(getColor(R.color.text))
        background = GradientDrawable().apply { setColor(getColor(R.color.chip)); shape = GradientDrawable.OVAL }
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
    }

    private fun weightCard() {
        val birth = birthDate()
        val points = Stats.weights(this, birth - 2 * DAY)
            .map { (it.time - birth).toDouble() / DAY to it.grams / 1000.0 }
            .filter { it.first >= 0 }
        val chart = WeightChartView(this).apply { set(points) }
        val last = points.maxByOrNull { it.first }
        val summary = if (last == null) L.t("Még nincs súly rögzítve.", "Noch kein Gewicht eingetragen.", "No weight logged yet.") else {
            val p = Growth.percentile(last.first, last.second)
            val pText = when {
                p < 1 -> "<1."
                p > 99 -> ">99."
                else -> "${p.roundToInt()}."
            }
            L.t("Utolsó", "Zuletzt", "Last") + ": ${(last.second * 1000).roundToInt()} g · " + L.t("${last.first.toInt()}. nap", "Tag ${last.first.toInt()}", "day ${last.first.toInt()}") + " · $pText " + L.t("percentilis", "Perzentile", "percentile")
        }
        val birthText = TextView(this).apply {
            text = L.t("Születés", "Geburt", "Born") + ": ${SimpleDateFormat(L.t("yyyy.MM.dd.", "dd.MM.yyyy", "yyyy-MM-dd"), L.locale).format(Date(birth))} (" + L.t("módosítás", "ändern", "change") + ")"
            textSize = 13f
            setTextColor(getColor(R.color.muted))
            setPadding(dp(4), dp(6), 0, 0)
            setOnClickListener { pickBirthDate() }
        }
        content.addView(card(
            L.t("Súly", "Gewicht", "Weight"),
            chart,
            TextView(this).apply {
                text = summary
                textSize = 15f
                setTextColor(getColor(R.color.text))
                setPadding(dp(4), dp(8), 0, 0)
            },
            note(L.t("WHO 2006 növekedési görbe, fiúk (P3, P15, P50, P85, P97). ", "WHO-Wachstumskurve 2006, Buben (P3, P15, P50, P85, P97). ", "WHO 2006 growth chart, boys (P3, P15, P50, P85, P97). ") +
                L.t("Az első napokban a súlycsökkenés normális; kérdés esetén a gyerekorvos dönt.", "Gewichtsabnahme in den ersten Tagen ist normal; bei Fragen entscheidet der Kinderarzt.", "Weight loss in the first days is normal; ask your paediatrician if in doubt.")),
            birthText,
        ))
    }

    // ---- birth date ----

    private fun birthDate(): Long = Baby.birth(this)

    private fun pickBirthDate() {
        val cal = Calendar.getInstance().apply { timeInMillis = birthDate() }
        DatePickerDialog(this, { _, y, m, d ->
            Baby.setBirth(this, Calendar.getInstance().apply { set(y, m, d, 0, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis)
            render()
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
    }

    // ---- view helpers ----

    private fun card(title: String, vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            setColor(getColor(R.color.card))
            cornerRadius = dp(24).toFloat()
        }
        setPadding(dp(14), dp(12), dp(14), dp(14))
        addView(TextView(this@DashboardActivity).apply {
            text = title.uppercase()
            textSize = 12f
            letterSpacing = 0.12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(getColor(R.color.muted))
            setPadding(dp(4), 0, 0, dp(8))
        })
        views.forEach { addView(it) }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(12) }
    }

    private fun note(text: String) = TextView(this).apply {
        this.text = text
        textSize = 13f
        setTextColor(getColor(R.color.muted))
        setPadding(dp(4), dp(6), 0, 0)
    }

    private fun legend(vararg items: Pair<Int, String>) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(4), dp(8), 0, 0)
        items.forEach { (color, name) ->
            addView(View(this@DashboardActivity).apply {
                background = GradientDrawable().apply { setColor(color); cornerRadius = dp(3).toFloat() }
            }, LinearLayout.LayoutParams(dp(12), dp(12)).apply { marginEnd = dp(6); topMargin = dp(3) })
            addView(TextView(this@DashboardActivity).apply {
                text = name
                textSize = 13f
                setTextColor(getColor(R.color.muted))
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(16) })
        }
    }

    private fun gapLegend() = legend(
        TimelineView.GAP_2H to L.t("szünet 2–3 ó", "Pause 2–3 Std", "break 2–3 h"),
        TimelineView.GAP_3H to L.t("3–4 ó", "3–4 Std", "3–4 h"),
        TimelineView.GAP_4H to L.t("4 ó felett", "über 4 Std", "over 4 h"),
    )

    private fun hm(minutes: Long) = L.hm(minutes)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        /** Range button for everything since birth. */
        private const val ALL = 0
        private val RANGES = listOf(7, 14, 30, ALL)
        private const val MAX_DAYS = 1100
        const val DAY = 24L * 60 * 60 * 1000
        val ACCENT = Color.parseColor("#D6336C")
        val LONG_GAP = Color.parseColor("#E0892E")
        const val LONG_GAP_MIN = Stats.LONG_BREAK_MIN
        val PEE = Color.parseColor("#F2C14E")
        val POO = Color.parseColor("#8B5E3C")
        val FORMULA = Color.parseColor("#3D7EA6")
        val MILK = Color.parseColor("#C2577D")
        val PUMP = Color.parseColor("#6E8B3D")
        val MIXED = Color.parseColor("#7B5BA6")
    }
}
