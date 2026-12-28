package hu.csicsi.szoptatas

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.database.ContentObserver
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.CalendarContract
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.HapticFeedbackConstants
import android.widget.Button
import android.widget.FrameLayout
import android.widget.Chronometer
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Logger screen: every button writes one event into the chosen calendar. */
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var timer: Chronometer
    private lateinit var chips: LinearLayout
    private lateinit var btnLeft: Button
    private lateinit var btnRight: Button
    private lateinit var banner: LinearLayout
    private lateinit var bannerText: TextView
    private val hideBanner = Runnable { banner.animate().alpha(0f).withEndAction { banner.visibility = View.GONE } }
    private lateinit var btnVitamin: Button
    private lateinit var btnIbuprofen: Button
    private lateinit var btnCalcium: Button
    private lateinit var btnMagnesium: Button
    private lateinit var btnB6: Button
    private lateinit var btnFembion: Button
    private lateinit var btnMambiotic: Button
    private lateinit var btnSleep: Button
    private var sleepChip: TextView? = null
    private var sleepSince: Long? = null
    private lateinit var feedCard: LinearLayout
    private lateinit var alarmButton: TextView
    private lateinit var alarmButton6: TextView
    private lateinit var badge: TextView
    private lateinit var badgeDot: View
    private val pulse by lazy {
        android.animation.ObjectAnimator.ofFloat(badgeDot, "alpha", 1f, 0.25f).apply {
            duration = 800
            repeatMode = android.animation.ValueAnimator.REVERSE
            repeatCount = android.animation.ValueAnimator.INFINITE
        }
    }

    private lateinit var ageText: TextView
    private var lastUri: Uri? = null
    private var setupShown = false
    private var lastIbuprofen: Long? = null

    private val handler = Handler(Looper.getMainLooper())
    private val reload = Runnable { refresh() }
    private val tick = object : Runnable {
        override fun run() {
            updateIbuprofen()
            updateMeds()
            updateSleep()
            updateAge()
            handler.postDelayed(this, 30_000)
        }
    }
    private val calendarObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            // debounce: a sync often fires many changes in a row
            handler.removeCallbacks(reload)
            handler.postDelayed(reload, 500)
        }
    }
    private var observing = false
    private var pendingVoice = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        L.load(this)
        setContentView(buildUi().apply { padForSystemBars() })
        pendingVoice = intent?.action == Voice.ACTION
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Voice.ACTION) pendingVoice = true
    }

    override fun onResume() {
        super.onResume()
        updateAge()
        val granted = checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED
        if (!granted || Feeding.calendarId(this) < 0) {
            status.text = L.t("Koppints a menüre: naptár kiválasztása", "Menü: Kalender wählen", "Menu: choose calendar")
            if (!setupShown) {
                setupShown = true // open once; avoid a loop if the user backs out
                startActivity(Intent(this, SettingsActivity::class.java))
            }
            return
        }
        contentResolver.registerContentObserver(CalendarContract.Events.CONTENT_URI, true, calendarObserver)
        observing = true
        Feeding.requestSync(this) // pull what the other phone logged
        refresh()
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 30_000)
        Updates.check(this, manual = false) { showBanner(it, canUndo = false) }
        Changelog.showIfNew(this)
        if (pendingVoice) {
            pendingVoice = false
            listen()
        }
    }

    override fun onPause() {
        super.onPause()
        if (observing) contentResolver.unregisterContentObserver(calendarObserver)
        observing = false
        handler.removeCallbacks(reload)
        handler.removeCallbacks(tick)
    }

    // ---- UI ----

    /** Noel's age under the title: "6 hetes 1 napos". */
    private fun updateAge() {
        ageText.text = Baby.ageText(this)
        ageText.visibility = if (ageText.text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(96)) // room to scroll past the banner
        }

        // top bar: title, charts button, menu
        val menuButton = iconButton(R.drawable.ic_menu, "Menü") { showMenu(it) }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            ageText = TextView(this@MainActivity).apply {
                textSize = 15f
                setTextColor(c(R.color.muted))
                setPadding(dp(4), 0, 0, 0)
            }
            updateAge()
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@MainActivity).apply {
                    text = getString(R.string.app_name)
                    textSize = 30f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(c(R.color.text))
                    setPadding(dp(4), 0, 0, 0)
                })
                addView(ageText)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (Voice.enabled(this@MainActivity)) {
                addView(iconButton(R.drawable.ic_mic, L.t("Hangparancs", "Sprachbefehl", "Voice command")) { listen() })
            }
            addView(iconButton(R.drawable.ic_refresh, "Frissítés") { forceSync(it) })
            addView(iconButton(R.drawable.ic_chart, "Áttekintés") {
                startActivity(Intent(this@MainActivity, DashboardActivity::class.java))
            })
            addView(menuButton)
        })

        chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            // today's numbers open the dashboard
            setOnClickListener { startActivity(Intent(this@MainActivity, DashboardActivity::class.java)) }
        }
        root.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(12)
        })

        // feeding card: state badge (running / pause), status line, timer
        badgeDot = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
        }
        badge = TextView(this).apply {
            textSize = 13f
            letterSpacing = 0.1f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val badgeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(14), dp(6))
            addView(badgeDot, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(8) })
            addView(badge)
        }
        status = TextView(this).apply {
            textSize = 15f
            setTextColor(c(R.color.muted))
        }
        timer = Chronometer(this).apply {
            textSize = 56f
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setTextColor(c(R.color.text))
        }
        btnLeft = bigButton(L.side(Side.LEFT), c(R.color.neutral), R.drawable.ic_left, c(R.color.on_neutral)) {
            afterFeedChange(Feeding.start(this, Side.LEFT))
        }
        btnRight = bigButton(L.side(Side.RIGHT), c(R.color.neutral), R.drawable.ic_right, c(R.color.on_neutral)) {
            afterFeedChange(Feeding.start(this, Side.RIGHT))
        }
        val btnStop = bigButton("Stop", STOP, R.drawable.ic_stop) { afterFeedChange(Feeding.stop(this)) }
        alarmButton = alarmChip { setNextFeedAlarm(NEXT_FEED_MS) }
        alarmButton6 = alarmChip { askLongBreak() }
        feedCard = card(
            L.t("Szoptatás", "Stillen", "Breastfeeding"),
            wrap(badgeRow), status, timer, row(btnLeft, btnRight, btnStop), wrapTop(alarmButton, alarmButton6),
        )
        root.addView(feedCard)

        btnSleep = bigButton(L.t("Elaludt", "Eingeschlafen", "Fell asleep"), c(R.color.neutral), R.drawable.ic_moon, c(R.color.on_neutral)) { toggleSleep() }.apply { maxLines = 2 }
        root.addView(card(L.t("Alvás", "Schlaf", "Sleep"), row(btnSleep)))

        // nappies
        root.addView(card(
            L.t("Pelus", "Windeln", "Nappies"),
            row(
                bigButton(L.t("Pisis", "Nass", "Wet"), PEE, R.drawable.ic_drop, PEE_TEXT) { guarded("Pisis pelus", 5 * MIN) { log("Pisis pelus") } },
                bigButton(L.t("Kakis", "Stuhl", "Dirty"), POO, R.drawable.ic_poop) { guarded("Kakis pelus", 5 * MIN) { log("Kakis pelus") } },
                bigButton(L.t("Mindkettő", "Beides", "Both"), POO, R.drawable.ic_both) {
                    guarded("Kakis pisis pelus", 5 * MIN) { log("Kakis pisis pelus") }
                }.apply {
                    background = gradient(PEE_DARK, POO)
                },
            ),
        ))

        root.addView(card(
            L.t("Etetés", "Fläschchen", "Bottle"),
            row(
                bigButton(L.t("Tápszer", "Säuglingsmilch", "Formula"), FORMULA, R.drawable.ic_bottle) { guarded("Tápszer", 15 * MIN) { askMl("Tápszer") } },
                bigButton(L.t("Anyatej", "Muttermilch", "Breast milk"), MILK, R.drawable.ic_milk) { guarded("Anyatej", 15 * MIN) { askMl("Anyatej") } },
                bigButton(L.t("Pumpa", "Abpumpen", "Pumped"), PUMP, R.drawable.ic_drop) { guarded("Pumpa", 15 * MIN) { askMl("Pumpa", leftover = false) } },
            ),
        ))

        btnIbuprofen = bigButton("Ibuprofen", PILL, R.drawable.ic_pill) {
            guarded("Ibuprofen", 60 * MIN) {
                log("Ibuprofen")
                Reminder.schedule(this)
            }
        }.apply { maxLines = 2 }
        btnCalcium = bigButton(Meds.CALCIUM.label(), CALCIUM, R.drawable.ic_pill) { takeMed(Meds.CALCIUM) }.apply { maxLines = 2 }
        btnMagnesium = bigButton(Meds.MAGNESIUM.label(), MAGNESIUM, R.drawable.ic_pill) { takeMed(Meds.MAGNESIUM) }.apply { maxLines = 2 }
        btnB6 = bigButton(Meds.B6.label(), B6, R.drawable.ic_pill) { takeMed(Meds.B6) }.apply { maxLines = 2 }
        btnFembion = bigButton(Meds.FEMBION.label(), FEMBION, R.drawable.ic_pill) { takeMed(Meds.FEMBION) }.apply { maxLines = 2 }
        btnMambiotic = bigButton(Meds.MAMBIOTIC.label(), MAMBIOTIC, R.drawable.ic_pill) { takeMed(Meds.MAMBIOTIC) }.apply { maxLines = 2 }
        // calcium and B6 side by side: they can be taken together
        root.addView(card(
            L.t("Anya", "Mama", "Mother"),
            row(btnCalcium, btnB6), row(btnMagnesium, btnIbuprofen), row(btnFembion, btnMambiotic),
        ))

        btnVitamin = bigButton(L.t("D-vitamin", "Vitamin D", "Vitamin D"), VITAMIN, R.drawable.ic_sun) {
            guarded("vitamin", sinceMidnight = true, contains = true) {
                log(Meds.VITAMIN_D.title)
                Meds.taken(this, Meds.VITAMIN_D)
            }
        }
        root.addView(card(
            L.t("Egyéb", "Sonstiges", "Other"),
            row(
                btnVitamin,
                bigButton(L.t("Súly", "Gewicht", "Weight"), GREY, R.drawable.ic_scale) { guarded("Súly", 15 * MIN) { askWeight() } },
                bigButton(L.t("Jegyzet", "Notiz", "Note"), GREY, R.drawable.ic_note) { askNote() },
            ),
        ))



        // confirmation banner floating at the bottom, with undo
        bannerText = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val shift = TextView(this).apply {
            text = L.t("−5 PERC", "−5 MIN", "−5 MIN")
            textSize = 14f
            letterSpacing = 0.08f
            setTextColor(Color.parseColor("#F48FB1"))
            setPadding(dp(12), dp(8), dp(4), dp(8))
            setOnClickListener { shiftLast() }
        }
        val undo = TextView(this).apply {
            text = L.t("VISSZAVONÁS", "RÜCKGÄNGIG", "UNDO")
            textSize = 14f
            letterSpacing = 0.08f
            setTextColor(Color.parseColor("#F48FB1"))
            setPadding(dp(12), dp(8), dp(4), dp(8))
            setOnClickListener { undoLast() }
        }
        banner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(14), dp(14), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2B2830"))
                cornerRadius = dp(18).toFloat()
            }
            elevation = dp(8).toFloat()
            visibility = View.GONE
            addView(bannerText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(undo)
            addView(shift)
        }

        return FrameLayout(this).apply {
            addView(ScrollView(this@MainActivity).apply {
                isVerticalScrollBarEnabled = false
                addView(root)
            })
            addView(banner, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM,
            ).apply { setMargins(dp(16), 0, dp(16), dp(24)) })
        }
    }

    /** What "−5 perc" moves: the last point entry, or the start of the running feed. */
    private var shiftTarget: Uri? = null
    private var shiftRunning = false
    private var shiftSleep = false
    private var shiftTitle = ""

    private fun showBanner(text: String, canUndo: Boolean, canShift: Boolean = false) {
        bannerText.text = text
        (banner.getChildAt(1)).visibility = if (canUndo) View.VISIBLE else View.GONE
        (banner.getChildAt(2)).visibility = if (canShift) View.VISIBLE else View.GONE
        // callers set the new target afterwards, so an earlier one never stays behind
        shiftTarget = null
        shiftRunning = false
        shiftSleep = false
        handler.removeCallbacks(hideBanner)
        banner.animate().cancel()
        banner.alpha = 0f
        banner.visibility = View.VISIBLE
        banner.animate().alpha(1f).setDuration(150)
        handler.postDelayed(hideBanner, 4_000)
    }

    private fun haptic(ok: Boolean) {
        val type = when {
            Build.VERSION.SDK_INT < 30 -> HapticFeedbackConstants.VIRTUAL_KEY
            ok -> HapticFeedbackConstants.CONFIRM
            else -> HapticFeedbackConstants.REJECT
        }
        window.decorView.performHapticFeedback(type)
    }

    private fun shiftLast() {
        val delta = -5 * MIN
        val newStart = when {
            shiftRunning -> Feeding.shiftRunningStart(this, delta)
            shiftSleep -> Sleep.shiftStart(this, delta)
            shiftTarget != null -> Feeding.shiftEntry(this, shiftTarget!!, delta)
            else -> null
        }
        if (newStart == null) {
            haptic(false)
            return
        }
        haptic(true)
        val text = if (shiftRunning || shiftSleep) "$shiftTitle ${L.t("elindítva", "gestartet", "started")} · ${hhmm(newStart)}" else "${L.entry(shiftTitle)} · ${hhmm(newStart)}"
        val keepRunning = shiftRunning
        val keepSleep = shiftSleep
        val keepTarget = shiftTarget
        showBanner(text, canUndo = !keepRunning && !keepSleep, canShift = true)
        shiftRunning = keepRunning
        shiftSleep = keepSleep
        shiftTarget = keepTarget
        FeedWidget.refreshAll(this)
        refresh()
    }

    private fun undoLast() {
        lastUri?.let { Feeding.delete(this, it) }
        lastUri = null
        showBanner(L.t("Visszavonva", "Rückgängig gemacht", "Undone"), canUndo = false)
        FeedWidget.refreshAll(this)
        refresh()
    }

    /**
     * Asks before logging the same thing again within [windowMs] (or again today),
     * to catch double taps and both parents logging the same nappy.
     */
    private fun guarded(
        kind: String,
        windowMs: Long = 0,
        sinceMidnight: Boolean = false,
        contains: Boolean = false,
        action: () -> Unit,
    ) {
        val now = System.currentTimeMillis()
        val since = if (sinceMidnight) {
            java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis
        } else now - windowMs
        val previous = Feeding.entriesSince(this, since).lastOrNull {
            if (contains) it.title.contains(kind, ignoreCase = true) else it.title.startsWith(kind, ignoreCase = true)
        }
        if (previous == null) {
            action()
            return
        }
        val label = previous.title.substringBefore(" (")
        AlertDialog.Builder(this)
            .setTitle(L.t("Már rögzítve", "Schon eingetragen", "Already logged"))
            .setMessage(L.t("$label ${hhmm(previous.start)}-kor már be lett írva. Mégis hozzáadod?", "${L.entry(label)} wurde um ${hhmm(previous.start)} schon eingetragen. Trotzdem hinzufügen?", "${L.entry(label)} was already logged at ${hhmm(previous.start)}. Add anyway?"))
            .setPositiveButton(L.t("Igen, újat", "Ja, neu", "Yes, add")) { _, _ -> action() }
            .setNegativeButton(L.t("Mégse", "Abbrechen", "Cancel"), null)
            .show()
    }

    private fun refresh() {
        val running = Feeding.running(this)
        var left = c(R.color.neutral)
        var right = c(R.color.neutral)
        var leftText = c(R.color.on_neutral)
        var rightText = c(R.color.on_neutral)
        setRunningLook(running?.side)
        if (running != null) {
            status.text = "${L.t("kezdés", "Beginn", "started")} ${hhmm(running.start)}"
            showSince(running.start)
            if (running.side == Side.LEFT) { left = ACTIVE; leftText = Color.WHITE } else { right = ACTIVE; rightText = Color.WHITE }
        } else {
            val last = Feeding.lastFeed(this)
            val bottle = Feeding.lastBottle(this)
            val bottleNewer = bottle != null && (last == null || bottle.time > last.end)
            val next = last?.side?.other()
            if (last == null && bottle == null) {
                status.text = L.t("Még nincs bejegyzés", "Noch keine Einträge", "No entries yet")
                timer.stop()
                timer.visibility = View.GONE
            } else if (bottleNewer) {
                // a bottle also resets the timer, but is shown as a bottle, not as breastfeeding
                status.text = L.t("utolsó etetés", "letzte Mahlzeit", "last feed") + ": ${L.entry(bottle!!.label)} " +
                    L.t("(üveg)", "(Flasche)", "(bottle)") + ", ${hhmm(bottle.time)}" +
                    (if (next != null) " · ${L.t("következő szopi", "nächstes Stillen", "next breast")}: ${L.side(next)}" else "") +
                    " · " + L.t("azóta eltelt", "seitdem", "since then")
                showSince(bottle.time)
                badge.text = L.t("SZÜNET · ÜVEGBŐL ETETVE", "PAUSE · FLASCHE GEGEBEN", "PAUSE · BOTTLE FED")
                timer.setTextColor(FORMULA)
            } else {
                status.text = if (next == null) {
                    L.t("utolsó szopi vége", "letztes Stillen bis", "last breastfeed ended") + " ${hhmm(last!!.end)} · " + L.t("azóta eltelt", "seitdem", "since then")
                } else {
                    "${L.t("utolsó", "zuletzt", "last")}: ${L.side(next.other())}, ${L.t("vége", "bis", "ended")} ${hhmm(last!!.end)} · " +
                        "${L.t("következő", "nächste", "next")}: ${L.side(next)} · " + L.t("azóta eltelt", "seitdem", "since then")
                }
                showSince(last.end)
            }
            if (next == Side.LEFT) left = c(R.color.suggest) else if (next == Side.RIGHT) right = c(R.color.suggest)
        }
        alarmButton.text = "3 ${L.t("ó", "Std", "h")} · ${hhmm(alarmTime(NEXT_FEED_MS))}"
        alarmButton6.text = "6 ${L.t("ó", "Std", "h")} · ${hhmm(alarmTime(LONG_BREAK_MS))}"
        styleButton(btnLeft, left, leftText)
        styleButton(btnRight, right, rightText)

        val sum = Summary.load(this)
        chips.removeAllViews()
        chip("${sum.feeds} ${L.t("szopi", "× Stillen", "feeds")} · ${sum.feedMinutes} ${L.t("perc", "Min", "min")}")
        chip("${L.t("pisis", "nass", "wet")} ${sum.wet}")
        chip("${L.t("kakis", "Stuhl", "dirty")} ${sum.dirty}")
        if (sum.formulaMl > 0) chip("${L.t("táp", "Säuglingsmilch", "formula")} ${sum.formulaMl} ml")
        if (sum.breastMilkMl > 0) chip("${L.t("anyatej", "Muttermilch", "breast milk")} ${sum.breastMilkMl} ml")
        if (sum.pumpedMl > 0) chip("${L.t("pumpa", "abgepumpt", "pumped")} ${sum.pumpedMl} ml")
        sleepSince = Sleep.runningSince(this)
        sleepChip = chip("")
        updateSleep()
        sum.lastWeight?.let { chip("$it g") }

        btnVitamin.text = if (sum.vitaminToday) L.t("D-vitamin ma kész", "Vitamin D heute erledigt", "Vitamin D done today") else L.t("D-vitamin", "Vitamin D", "Vitamin D")
        btnVitamin.background = rounded(if (sum.vitaminToday) DONE else VITAMIN)

        lastIbuprofen = sum.lastIbuprofen
        updateIbuprofen()

        calciumToday = sum.calciumToday
        magnesiumToday = sum.magnesiumToday
        b6Today = sum.b6Today
        fembionToday = sum.fembionToday
        mambioticToday = sum.mambioticToday
        updateMeds()


        WearSync.publish(this)
        FeedAlert.schedule(this)
        Reminder.schedule(this)
        Meds.schedule(this)
    }

    /** Running: rose badge with pulsing dot, rose timer, outlined card. Pause: grey badge, muted timer. */
    private fun setRunningLook(side: Side?) {
        val running = side != null
        badge.text = if (running) "${L.t("SZOPI FUT", "STILLEN LÄUFT", "FEEDING")} · ${L.side(side!!).uppercase(L.locale)}" else L.t("SZÜNET", "PAUSE", "PAUSE")
        badge.setTextColor(if (running) Color.WHITE else c(R.color.muted))
        (badge.parent as View).background = GradientDrawable().apply {
            setColor(if (running) ACTIVE else c(R.color.chip))
            cornerRadius = dp(14).toFloat()
        }
        (badgeDot.background as GradientDrawable).setColor(if (running) Color.WHITE else c(R.color.muted))
        if (running) { if (!pulse.isStarted) pulse.start() } else { pulse.cancel(); badgeDot.alpha = 1f }
        timer.setTextColor(if (running) ACTIVE else c(R.color.muted))
        feedCard.background = GradientDrawable().apply {
            setColor(c(R.color.card))
            cornerRadius = dp(24).toFloat()
            if (running) setStroke(dp(2), ACTIVE)
        }
    }

    private fun showMenu(anchor: View) {
        val menu = android.widget.PopupMenu(this, anchor)
        menu.menu.add(0, 1, 0, L.t("Áttekintés, grafikonok", "Übersicht, Diagramme", "Overview, charts"))
        menu.menu.add(0, 2, 1, L.t("Ibuprofen időköz", "Ibuprofen-Abstand", "Ibuprofen interval") + ": ${Reminder.hours(this)} " + L.t("óra", "Std", "h"))
        menu.menu.add(0, 3, 2, L.t("Ibuprofen értesítés", "Ibuprofen-Erinnerung", "Ibuprofen reminder")).apply {
            isCheckable = true
            isChecked = Reminder.notifyOn(this@MainActivity)
        }
        val fa = FeedAlert.hours(this)
        menu.menu.add(0, 6, 3, L.t("Etetés emlékeztető", "Fütter-Erinnerung", "Feeding reminder") + ": " + (if (fa == 0) L.t("ki", "aus", "off") else "$fa " + L.t("óra után", "Std", "h")))
        menu.menu.add(0, 8, 3, L.t("Vitamin emlékeztető", "Vitamin-Erinnerung", "Vitamin reminder") + ": " + Meds.modeLabel(Meds.mode(this)))
        menu.menu.add(0, 9, 3, "${Meds.CALCIUM.label()}: ${Meds.CALCIUM.timesText(this)}")
        menu.menu.add(0, 10, 3, "${Meds.MAGNESIUM.label()}: ${Meds.MAGNESIUM.timesText(this)}")
        menu.menu.add(0, 14, 3, "${Meds.B6.label()}: ${Meds.B6.timesText(this)}")
        menu.menu.add(0, 16, 3, "${Meds.FEMBION.label()}: ${Meds.FEMBION.timesText(this)}")
        menu.menu.add(0, 17, 3, "${Meds.MAMBIOTIC.label()}: ${Meds.MAMBIOTIC.timesText(this)}")
        menu.menu.add(0, 12, 3, "${Meds.VITAMIN_D.label()}: ${Meds.VITAMIN_D.timesText(this)}")
        menu.menu.add(0, 13, 3, L.t("Emlékeztető kipróbálása (10 mp)", "Erinnerung testen (10 s)", "Test reminder (10 s)"))
        menu.menu.add(0, 4, 3, L.t("Naptár beállítása", "Kalender wählen", "Choose calendar"))
        menu.menu.add(0, 5, 4, L.t("Naptár frissítése most", "Kalender jetzt synchronisieren", "Sync calendar now"))
        menu.menu.add(0, 7, 5, "Nyelv / Sprache / Language: ${L.lang.title}")
        menu.menu.add(0, 15, 6, L.t("Hangparancs (teszt)", "Sprachbefehl (Test)", "Voice command (test)")).apply {
            isCheckable = true
            isChecked = Voice.enabled(this@MainActivity)
        }
        menu.menu.add(0, 11, 6, L.t("Frissítés keresése", "Nach Updates suchen", "Check for updates") + " (${Updates.versionName(this)})")
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> startActivity(Intent(this, DashboardActivity::class.java))
                2 -> pickReminder()
                3 -> {
                    val on = !Reminder.notifyOn(this)
                    Reminder.setNotify(this, on)
                    if (on && Build.VERSION.SDK_INT >= 33 &&
                        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) {
                        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
                    }
                    showBanner(if (on) L.t("Ibuprofen értesítés bekapcsolva", "Ibuprofen-Erinnerung an", "Ibuprofen reminder on") else L.t("Ibuprofen értesítés kikapcsolva", "Ibuprofen-Erinnerung aus", "Ibuprofen reminder off"), canUndo = false)
                }
                4 -> startActivity(Intent(this, SettingsActivity::class.java))
                5 -> forceSync(null)
                6 -> pickFeedAlert()
                7 -> pickLanguage()
                8 -> pickMedsMode()
                9 -> editMedTimes(Meds.CALCIUM)
                10 -> editMedTimes(Meds.MAGNESIUM)
                14 -> editMedTimes(Meds.B6)
                12 -> editMedTimes(Meds.VITAMIN_D)
                16 -> editMedTimes(Meds.FEMBION)
                17 -> editMedTimes(Meds.MAMBIOTIC)
                13 -> {
                    askNotificationPermission()
                    Meds.scheduleTest(this)
                    showBanner(L.t("10 mp múlva jön – zárd le a telefont", "Kommt in 10 s – Handy sperren", "Coming in 10 s – lock the phone"), canUndo = false)
                }
                11 -> Updates.check(this, manual = true) { showBanner(it, canUndo = false) }
                15 -> {
                    Voice.setEnabled(this, !Voice.enabled(this))
                    recreate()
                }
            }
            true
        }
        menu.show()
    }

    /** Sync with Google now and report when it is done (or give up after 30 s). */
    private fun forceSync(button: View?) {
        val account = Feeding.requestSync(this)
        if (account == null) {
            showBanner(L.t("Ez a naptár nem szinkronizál (helyi naptár?)", "Dieser Kalender synchronisiert nicht (lokal?)", "This calendar doesn't sync (local?)"), canUndo = false)
            return
        }
        showBanner(L.t("Frissítés…", "Synchronisiere…", "Syncing…"), canUndo = false)
        val spin = button?.animate()?.rotationBy(360f * 30)?.setDuration(30_000)?.setInterpolator(null)
        val started = SystemClock.elapsedRealtime()
        var sawActive = false
        val poll = object : Runnable {
            override fun run() {
                val active = Feeding.isSyncing(account)
                if (active) sawActive = true
                val elapsed = SystemClock.elapsedRealtime() - started
                val done = (sawActive && !active) || (!active && elapsed > 3_000)
                if (done || elapsed > 30_000) {
                    spin?.cancel()
                    button?.rotation = 0f
                    refresh()
                    haptic(done)
                    showBanner(
                        if (done) L.t("Naptár frissítve", "Kalender aktualisiert", "Calendar synced") + " · ${hhmm(System.currentTimeMillis())}"
                        else L.t("A frissítés még tart – nincs net, vagy az Android késlelteti", "Sync dauert noch – kein Netz oder Android verzögert", "Still syncing – no network, or Android is delaying it"),
                        canUndo = false,
                    )
                } else {
                    handler.postDelayed(this, 500)
                }
            }
        }
        handler.postDelayed(poll, 500)
    }

    private fun iconButton(icon: Int, description: String, onClick: (View) -> Unit) =
        android.widget.ImageButton(this).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(c(R.color.text))
            contentDescription = description
            background = GradientDrawable().apply {
                setColor(c(R.color.chip))
                shape = GradientDrawable.OVAL
            }
            setOnClickListener { onClick(it) }
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(8) }
        }

    /** Keeps a view at its natural width inside a vertical card. */
    private fun wrap(v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, 0, 0, dp(6))
        addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    /**
     * Alarm time = end of the last feeding (breast or bottle) + [gap]. While a feed runs,
     * or when that time has already passed, it counts from now.
     */
    private fun alarmTime(gap: Long): Long {
        val now = System.currentTimeMillis()
        val at = (Feeding.lastMealEnd(this) ?: now) + gap
        return if (at <= now + 60_000) now + gap else at
    }

    private fun alarmChip(onClick: () -> Unit) = TextView(this).apply {
        textSize = 15f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(c(R.color.text))
        setPadding(dp(14), dp(8), dp(14), dp(8))
        background = GradientDrawable().apply { setColor(c(R.color.chip)); cornerRadius = dp(16).toFloat() }
        setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_alarm, 0, 0, 0)
        compoundDrawablePadding = dp(6)
        compoundDrawableTintList = ColorStateList.valueOf(c(R.color.text))
        setOnClickListener { onClick() }
    }

    /** The 6 h break is fine once a day (Stillberaterin): ask if one was already set in the last 20 h. */
    private fun askLongBreak() {
        val setAt = FeedAlert.longBreakSetAt(this)
        if (System.currentTimeMillis() - setAt > 20 * 60 * MIN) {
            setNextFeedAlarm(LONG_BREAK_MS)
            return
        }
        AlertDialog.Builder(this)
            .setTitle(L.t("6 órás szünet", "6-Stunden-Pause", "6-hour break"))
            .setMessage(L.t(
                "Naponta egyszer rendben. Ezen a telefonon már beállítva ${hhmm(setAt)}-kor. Mégis?",
                "Einmal am Tag ist ok. Auf diesem Handy schon um ${hhmm(setAt)} gestellt. Trotzdem?",
                "Fine once a day. Already set on this phone at ${hhmm(setAt)}. Set anyway?",
            ))
            .setPositiveButton(L.t("Igen", "Ja", "Yes")) { _, _ -> setNextFeedAlarm(LONG_BREAK_MS) }
            .setNegativeButton(L.t("Mégse", "Abbrechen", "Cancel"), null)
            .show()
    }

    /** Sets a one-off alarm in the phone's own Clock app. */
    private fun setNextFeedAlarm(gap: Long) {
        val at = alarmTime(gap)
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = at }
        val intent = Intent(android.provider.AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(android.provider.AlarmClock.EXTRA_HOUR, cal.get(java.util.Calendar.HOUR_OF_DAY))
            putExtra(android.provider.AlarmClock.EXTRA_MINUTES, cal.get(java.util.Calendar.MINUTE))
            putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, L.t("Noel: etetés", "Noel: Füttern", "Noel: feed"))
            putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true)
        }
        try {
            startActivity(intent)
            if (gap == LONG_BREAK_MS) FeedAlert.setLongBreak(this, at)
            haptic(true)
            showBanner(L.t("Ébresztő beállítva", "Wecker gestellt", "Alarm set") + ": ${hhmm(at)}", canUndo = false)
        } catch (e: Exception) {
            haptic(false)
            showBanner(L.t("Nem található óra alkalmazás", "Keine Uhr-App gefunden", "No clock app found"), canUndo = false)
        }
    }

    /** Keeps views at their natural width side by side, with a little space above. */
    private fun wrapTop(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, dp(8), 0, 0)
        views.forEach {
            addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(8)
            })
        }
    }

    private var calciumToday = 0
    private var magnesiumToday = 0
    private var b6Today = 0
    private var fembionToday = 0
    private var mambioticToday = 0

    /** "Kalcium 1/3 · 14:00", red when a slot passed without a dose, green when done for today. */
    private fun updateMeds() {
        listOf(
            Triple(btnCalcium, Meds.CALCIUM, calciumToday),
            Triple(btnMagnesium, Meds.MAGNESIUM, magnesiumToday),
            Triple(btnB6, Meds.B6, b6Today),
            Triple(btnFembion, Meds.FEMBION, fembionToday),
            Triple(btnMambiotic, Meds.MAMBIOTIC, mambioticToday),
        ).forEach { (b, m, taken) ->
            val s = m.status(this, taken)
            val second = when {
                s.taken >= s.perDay -> L.t("ma kész", "heute erledigt", "done today")
                s.overdue -> L.t("esedékes", "fällig", "due") + " ${hhmm(s.next!!)}"
                s.next != null -> hhmm(s.next)
                else -> ""
            }
            b.text = "${m.label()} ${s.taken}/${s.perDay}\n$second"
            b.background = rounded(when {
                s.taken >= s.perDay -> DONE
                s.overdue -> DUE
                m === Meds.CALCIUM -> CALCIUM
                m === Meds.B6 -> B6
                m === Meds.FEMBION -> FEMBION
                m === Meds.MAMBIOTIC -> MAMBIOTIC
                else -> MAGNESIUM
            })
        }
    }

    /** Logs a dose; asks first if it is a likely duplicate or too close to the other pill. */
    private fun takeMed(m: Med) {
        // once-a-day pills: any dose today counts as a duplicate
        guarded(m.title.substringBefore(" "), 60 * MIN, sinceMidnight = m.perDay(this) == 1) {
            val close = Meds.tooClose(this, m)
            if (close == null) {
                log(m.title)
                Meds.taken(this, m)
                return@guarded
            }
            val (o, t) = close
            AlertDialog.Builder(this)
                .setTitle(L.t("Ne együtt", "Nicht zusammen", "Not together"))
                .setMessage(L.t(
                    "${o.label()} ${hhmm(t)}-kor volt. Ha lehet, legyen köztük legalább 2 óra. Mégis most?",
                    "${o.label()} um ${hhmm(t)}. Wenn möglich mindestens 2 Std Abstand. Trotzdem jetzt?",
                    "${o.label()} at ${hhmm(t)}. If possible keep at least 2 h apart. Log anyway?",
                ))
                .setPositiveButton(L.t("Igen, most", "Ja, jetzt", "Yes, now")) { _, _ ->
                    log(m.title)
                    Meds.taken(this, m)
                }
                .setNegativeButton(L.t("Mégse", "Abbrechen", "Cancel"), null)
                .show()
        }
    }

    private fun editMedTimes(m: Med) {
        val field = EditText(this).apply {
            setText(m.timesText(this@MainActivity))
            hint = "08:00, 14:00, 20:00"
            inputType = InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_NORMAL
        }
        AlertDialog.Builder(this)
            .setTitle(m.label() + " – " + L.t("időpontok", "Uhrzeiten", "times"))
            .setMessage(L.t("Vesszővel elválasztva. Ennyi adag van naponta.", "Mit Komma getrennt. So viele Dosen pro Tag.", "Comma separated. One dose per time."))
            .setView(padded(field))
            .setPositiveButton(L.t("Mentés", "Speichern", "Save")) { _, _ ->
                val times = Meds.parseTimes(field.text.toString())
                if (times == null) {
                    haptic(false)
                    showBanner(L.t("Érvénytelen időpont", "Ungültige Uhrzeit", "Invalid time"), canUndo = false)
                } else {
                    m.setTimes(this, times)
                    showBanner("${m.label()}: ${m.timesText(this)}", canUndo = false)
                    refresh()
                }
            }
            .setNegativeButton(L.t("Mégse", "Abbrechen", "Cancel"), null)
            .show()
    }

    /** Off / notification / silent / full screen (silent or ringing), per phone. */
    private fun pickMedsMode() {
        val modes = Meds.Mode.entries
        val current = modes.indexOf(Meds.mode(this))
        AlertDialog.Builder(this)
            .setTitle(L.t("Kalcium, magnézium, B6, D-vitamin, Fembion, Mambiotic", "Calcium, Magnesium, B6, Vitamin D, Fembion, Mambiotic", "Calcium, magnesium, B6, vitamin D, Fembion, Mambiotic"))
            .setSingleChoiceItems(modes.map { Meds.modeLabel(it) }.toTypedArray(), current) { d, which ->
                d.dismiss()
                val m = modes[which]
                Meds.setMode(this, m)
                showBanner(L.t("Vitamin emlékeztető", "Vitamin-Erinnerung", "Vitamin reminder") + ": " + Meds.modeLabel(m), canUndo = false)
                if (m == Meds.Mode.OFF) return@setSingleChoiceItems
                askNotificationPermission()
                if (m == Meds.Mode.FULLSCREEN || m == Meds.Mode.FULLSCREEN_SILENT) askAlarmPermissions()
            }
            .setNegativeButton(L.t("Mégse", "Abbrechen", "Cancel"), null)
            .show()
    }

    /** Android 14+ asks the user for full-screen reminders, Android 12+ for exact alarms. */
    private fun askAlarmPermissions() {
        val nm = getSystemService(android.app.NotificationManager::class.java)
        val am = getSystemService(android.app.AlarmManager::class.java)
        val pkg = Uri.parse("package:$packageName")
        val intent = when {
            Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent() ->
                Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg)
            Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms() ->
                Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg)
            else -> return
        }
        AlertDialog.Builder(this)
            .setTitle(L.t("Engedély kell", "Berechtigung nötig", "Permission needed"))
            .setMessage(L.t(
                "Kapcsold be a következő képernyőn, hogy az emlékeztető teljes képernyőn és pontosan jelenjen meg. Utána válaszd újra ezt a módot, ha még egy engedély hiányzik.",
                "Bitte auf dem nächsten Bildschirm erlauben, damit die Erinnerung im Vollbild und pünktlich kommt. Danach den Modus nochmal wählen, falls noch eine Berechtigung fehlt.",
                "Allow it on the next screen so the reminder shows full screen and on time. Then pick this mode again if another permission is still missing.",
            ))
            .setPositiveButton("OK") { _, _ ->
                try { startActivity(intent) } catch (e: Exception) { /* settings screen missing on this phone */ }
            }
            .setNegativeButton(L.t("Mégse", "Abbrechen", "Cancel"), null)
            .show()
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 4)
        }
    }

    /** Countdown to the next dose, based on the interval you set. */
    private fun updateIbuprofen() {
        val last = lastIbuprofen
        if (last == null) {
            btnIbuprofen.text = "Ibuprofen"
            btnIbuprofen.background = rounded(PILL)
            return
        }
        val next = last + Reminder.hours(this) * 3_600_000L
        val left = next - System.currentTimeMillis()
        if (left > 0) {
            val mins = (left + 59_999) / 60_000 // round up, so it never shows 0 p early
            btnIbuprofen.text = "Ibuprofen · ${hhmm(next)}\n${L.t("még", "noch", "in")} ${L.hm(mins)}"
            btnIbuprofen.background = rounded(PILL)
        } else {
            val late = -left / 60_000
            btnIbuprofen.text = "Ibuprofen · ${hhmm(next)}\n${L.t("esedékes", "fällig", "due")} (${L.hm(late)})"
            btnIbuprofen.background = rounded(DUE)
        }
    }

    private fun showSince(wallClockStart: Long) {
        timer.base = SystemClock.elapsedRealtime() - (System.currentTimeMillis() - wallClockStart)
        timer.visibility = View.VISIBLE
        timer.start()
    }

    // ---- actions ----

    private fun afterFeedChange(logged: Uri?) {
        haptic(true)
        val running = Feeding.running(this)
        when {
            logged != null -> {
                lastUri = logged
                showBanner(if (running != null) L.t("Szopi mentve", "Stillen gespeichert", "Feed saved") + ", ${L.side(running.side)} " + L.t("indul", "startet", "starting") else L.t("Szopi mentve", "Stillen gespeichert", "Feed saved"), canUndo = true)
            }
            running != null -> {
                showBanner("${L.side(running.side)} ${L.t("elindítva", "gestartet", "started")} · ${hhmm(running.start)}", canUndo = false, canShift = true)
                shiftRunning = true
                shiftTitle = L.side(running.side)
            }
            else -> showBanner(L.t("Leállítva", "Gestoppt", "Stopped"), canUndo = false)
        }
        FeedWidget.refreshAll(this)
        refresh()
    }

    // ---- sleep ----

    private fun toggleSleep() {
        if (Sleep.runningSince(this) != null) {
            val saved = Sleep.stop(this)
            haptic(true)
            if (saved != null) lastUri = saved
            showBanner(
                if (saved != null) L.t("Alvás mentve", "Schlaf gespeichert", "Sleep saved") else L.t("Leállítva", "Gestoppt", "Stopped"),
                canUndo = saved != null,
            )
        } else if (Sleep.start(this)) {
            haptic(true)
            shiftTitle = L.t("Alvás", "Schlaf", "Sleep")
            showBanner("$shiftTitle ${L.t("elindítva", "gestartet", "started")} · ${hhmm(Sleep.runningSince(this) ?: System.currentTimeMillis())}", canUndo = false, canShift = true)
            shiftSleep = true
        } else {
            haptic(false)
            showBanner(L.t("Nem sikerült menteni – naptár beállítva?", "Speichern fehlgeschlagen – Kalender gewählt?", "Couldn't save – calendar chosen?"), canUndo = false)
        }
        FeedWidget.refreshAll(this) // a running feed may have ended
        refresh()
    }

    /** Button: running time while asleep. Chip: total since midnight, hidden until there is some. */
    private fun updateSleep() {
        val since = sleepSince
        if (since == null) {
            btnSleep.text = L.t("Elaludt", "Eingeschlafen", "Fell asleep")
            styleButton(btnSleep, c(R.color.neutral), c(R.color.on_neutral))
        } else {
            val mins = maxOf(0L, (System.currentTimeMillis() - since) / 60_000)
            btnSleep.text = "${L.t("Alszik", "Schläft", "Asleep")} · ${mins / 60}:${"%02d".format(mins % 60)}\n" +
                L.t("koppints, ha felébredt", "tippen, wenn er aufwacht", "tap when he wakes up")
            styleButton(btnSleep, SLEEP, Color.WHITE)
        }
        val today = Sleep.minutesToday(this)
        sleepChip?.text = "${L.t("alvás", "Schlaf", "sleep")} ${L.hm(today)}"
        sleepChip?.visibility = if (today > 0) View.VISIBLE else View.GONE
    }

    // ---- voice (test feature) ----

    private fun listen() {
        val prompt = L.t("Pl. bal / jobb / stop / csere / pisis pelus / tápszer 60",
            "Ungarisch: bal / jobb / stop / pisis pelus", "Hungarian: bal / jobb / stop / pisis pelus")
        try {
            startActivityForResult(Voice.listenIntent(prompt), REQ_VOICE)
        } catch (e: android.content.ActivityNotFoundException) {
            showBanner(L.t("Nincs beszédfelismerő a telefonon", "Keine Spracherkennung auf dem Handy", "No speech recognition on this phone"), canUndo = false)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_VOICE || resultCode != RESULT_OK) return
        val heard = data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS).orEmpty()
        when (val cmd = Voice.parse(heard)) {
            null -> {
                haptic(false)
                val said = heard.firstOrNull()?.let { " „$it”" } ?: ""
                showBanner(L.t("Nem értettem", "Nicht verstanden", "Didn't get that") + said, canUndo = false)
            }
            is Voice.Command.Start -> afterFeedChange(Feeding.start(this, cmd.side))
            Voice.Command.Switch -> {
                val side = Feeding.running(this)?.side?.other() ?: Feeding.lastFeed(this)?.side?.other() ?: Side.LEFT
                afterFeedChange(Feeding.start(this, side))
            }
            Voice.Command.Stop -> if (Feeding.running(this) == null) {
                showBanner(L.t("Nincs futó szopi", "Kein laufendes Stillen", "No feed running"), canUndo = false)
            } else {
                afterFeedChange(Feeding.stop(this))
            }
            is Voice.Command.Log -> {
                val kind = cmd.title.substringBefore(" ")
                if (cmd.title.endsWith("pelus")) guarded(cmd.title, 5 * MIN) { log(cmd.title) }
                else guarded(kind, 15 * MIN) { log(cmd.title) }
            }
            is Voice.Command.AskMl -> guarded(cmd.kind, 15 * MIN) { askMl(cmd.kind) }
        }
    }

    private fun log(title: String) {
        remember(Feeding.logNow(this, title), title)
    }

    private fun remember(uri: Uri?, title: String, extra: String = "") {
        if (uri == null) {
            haptic(false)
            showBanner(L.t("Nem sikerült menteni – naptár beállítva?", "Speichern fehlgeschlagen – Kalender gewählt?", "Couldn't save – calendar chosen?"), canUndo = false)
            return
        }
        haptic(true)
        lastUri = uri
        showBanner("${L.entry(title)} ${L.t("hozzáadva", "gespeichert", "added")} · ${hhmm(System.currentTimeMillis())}$extra", canUndo = true, canShift = true)
        shiftTarget = uri
        shiftTitle = title
        refresh()
    }

    private fun pickReminder() {
        val h = L.t("óra", "Std", "h")
        val options = arrayOf("4 $h", "6 $h", "8 $h")
        val hours = intArrayOf(4, 6, 8)
        AlertDialog.Builder(this)
            .setTitle(L.t("Ibuprofen időköz", "Ibuprofen-Abstand", "Ibuprofen interval"))
            .setItems(options) { _, which ->
                Reminder.setHours(this, hours[which])
                showBanner(L.t("Ibuprofen időköz", "Ibuprofen-Abstand", "Ibuprofen interval") + ": ${hours[which]} " + L.t("óra", "Std", "h"), canUndo = false)
                refresh()
            }
            .show()
    }

    private fun pickLanguage() {
        val langs = L.Lang.entries
        AlertDialog.Builder(this)
            .setTitle("Nyelv / Sprache / Language")
            .setItems(langs.map { it.title }.toTypedArray()) { _, which ->
                L.set(this, langs[which])
                recreate()
            }
            .show()
    }

    private fun pickFeedAlert() {
        val h = L.t("óra", "Std", "h")
        val options = arrayOf(L.t("Ki", "Aus", "Off"), "2 $h", "3 $h", "4 $h")
        val hours = intArrayOf(0, 2, 3, 4)
        AlertDialog.Builder(this)
            .setTitle(L.t("Értesítés, ha ennyi ideje nem evett", "Erinnern, wenn so lange nichts gegessen", "Remind if not fed for"))
            .setItems(options) { _, which ->
                FeedAlert.setHours(this, hours[which])
                if (hours[which] > 0 && Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3)
                }
                showBanner(
                    if (hours[which] == 0) L.t("Etetés emlékeztető kikapcsolva", "Fütter-Erinnerung aus", "Feeding reminder off") else L.t("Értesítés", "Erinnerung nach", "Reminder after") + " ${hours[which]} " + L.t("óra szünet után", "Std Pause", "h break"),
                    canUndo = false,
                )
            }
            .show()
    }

    private fun askMl(kind: String, leftover: Boolean = true) {
        val amount = numberField("ml")
        val rest = numberField(L.t("maradt az alján (ml, opcionális)", "Rest in der Flasche (ml, optional)", "left in bottle (ml, optional)"))
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(amount)
            if (leftover) addView(rest)
        }
        AlertDialog.Builder(this)
            .setTitle(L.entry(kind))
            .setView(box)
            .setPositiveButton(L.t("Mentés", "Speichern", "Save")) { _, _ ->
                val ml = amount.text.toString().trim()
                if (ml.isEmpty()) return@setPositiveButton
                val left = rest.text.toString().trim()
                val title = if (left.isEmpty()) "$kind $ml ml" else "$kind $ml ml (maradt $left ml)"
                log(title)
            }
            .setNegativeButton(L.t("Mégse", "Abbrechen", "Cancel"), null)
            .show()
        amount.requestFocus()
    }

    private fun askWeight() {
        val grams = numberField(L.t("gramm", "Gramm", "grams"))
        AlertDialog.Builder(this)
            .setTitle(L.t("Súly", "Gewicht", "Weight"))
            .setView(padded(grams))
            .setPositiveButton(L.t("Mentés", "Speichern", "Save")) { _, _ ->
                val g = grams.text.toString().trim()
                val grams = g.toIntOrNull()
                if (grams != null) {
                    remember(Feeding.logNow(this, "Súly $grams g"), "Súly $grams g",
                        " · ${Baby.percentileText(this, grams)} " + L.t("percentilis", "Perzentile", "percentile"))
                }
            }
            .setNegativeButton(L.t("Mégse", "Abbrechen", "Cancel"), null)
            .show()
    }

    private fun askNote() {
        val note = EditText(this).apply {
            hint = L.t("jegyzet", "Notiz", "note")
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        AlertDialog.Builder(this)
            .setTitle(L.t("Jegyzet", "Notiz", "Note"))
            .setView(padded(note))
            .setPositiveButton(L.t("Mentés", "Speichern", "Save")) { _, _ ->
                val t = note.text.toString().trim()
                if (t.isNotEmpty()) log(t)
            }
            .setNegativeButton(L.t("Mégse", "Abbrechen", "Cancel"), null)
            .show()
    }

    // ---- small view helpers ----

    private fun c(id: Int) = getColor(id)

    private fun card(title: String, vararg content: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            setColor(c(R.color.card))
            cornerRadius = dp(24).toFloat()
        }
        setPadding(dp(14), dp(12), dp(14), dp(12))
        addView(TextView(this@MainActivity).apply {
            text = title.uppercase()
            textSize = 12f
            letterSpacing = 0.12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(c(R.color.muted))
            setPadding(dp(4), 0, 0, dp(6))
        })
        content.forEach { addView(it) }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(12) }
    }

    private fun chip(text: String): TextView {
        val view = TextView(this).apply {
            this.text = text
            textSize = 13f
            setTextColor(c(R.color.text))
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                setColor(c(R.color.chip))
                cornerRadius = dp(16).toFloat()
            }
        }
        chips.addView(view, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { marginEnd = dp(6) })
        return view
    }

    private fun link(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(c(R.color.muted))
        setPadding(dp(8), dp(10), dp(8), dp(10))
        setOnClickListener { onClick() }
    }

    private fun numberField(hintText: String) = EditText(this).apply {
        hint = hintText
        inputType = InputType.TYPE_CLASS_NUMBER
    }

    private fun padded(v: View) = LinearLayout(this).apply {
        setPadding(dp(20), dp(8), dp(20), 0)
        addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    private fun row(vararg buttons: Button) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        isBaselineAligned = false // otherwise a wrapped label shifts its button down
        buttons.forEach {
            addView(it, LinearLayout.LayoutParams(0, dp(88), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        }
    }

    private fun bigButton(
        label: String,
        color: Int,
        icon: Int,
        textColor: Int = Color.WHITE,
        onClick: () -> Unit,
    ) = Button(this).apply {
        text = label
        isAllCaps = false
        stateListAnimator = null // flat, no elevation shadow
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        // shrink long labels (e.g. "Mindkettő") instead of wrapping them
        setAutoSizeTextTypeUniformWithConfiguration(11, 17, 1, TypedValue.COMPLEX_UNIT_SP)
        maxLines = 1
        gravity = Gravity.CENTER
        setPadding(dp(6), dp(10), dp(6), dp(8))
        setCompoundDrawablesRelativeWithIntrinsicBounds(0, icon, 0, 0)
        compoundDrawablePadding = dp(2)
        styleButton(this, color, textColor)
        setOnClickListener { onClick() }
    }

    private fun styleButton(b: Button, color: Int, textColor: Int) {
        b.background = rounded(color)
        b.setTextColor(textColor)
        b.compoundDrawableTintList = ColorStateList.valueOf(textColor)
    }

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(20).toFloat()
    }

    private fun gradient(from: Int, to: Int) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR, intArrayOf(from, to),
    ).apply { cornerRadius = dp(20).toFloat() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun hhmm(t: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))

    private companion object {
        val ACTIVE = Color.parseColor("#D6336C")
        val SLEEP = Color.parseColor("#4A5AA8")
        val STOP = Color.parseColor("#4A4650")
        val PEE = Color.parseColor("#F2C14E")
        val PEE_TEXT = Color.parseColor("#3A2E05")
        val PEE_DARK = Color.parseColor("#C9972E")
        val POO = Color.parseColor("#8B5E3C")
        val FORMULA = Color.parseColor("#3D7EA6")
        val MILK = Color.parseColor("#C2577D")
        val PUMP = Color.parseColor("#6E8B3D")
        val PILL = Color.parseColor("#6B5CA5")
        val CALCIUM = Color.parseColor("#3E8C82")
        val MAGNESIUM = Color.parseColor("#4F6FA8")
        val B6 = Color.parseColor("#8A4F7D")
        val VITAMIN = Color.parseColor("#E0892E")
        val FEMBION = Color.parseColor("#B0546A")
        val MAMBIOTIC = Color.parseColor("#5B8C3E")
        val GREY = Color.parseColor("#66707D")
        val DONE = Color.parseColor("#2E7D32")
        val DUE = Color.parseColor("#C62828")
        const val MIN = 60_000L
        const val REQ_VOICE = 78
        const val NEXT_FEED_MS = 3 * 60 * 60_000L
        const val LONG_BREAK_MS = 6 * 60 * 60_000L
    }
}
