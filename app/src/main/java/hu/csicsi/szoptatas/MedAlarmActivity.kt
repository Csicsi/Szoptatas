package hu.csicsi.szoptatas

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Full-screen reminder over the lock screen for due vitamins / pills.
 * In silent mode it does not turn the screen on; it is just there when you wake the phone.
 * The sound (if any) belongs to the notification, so every button here ends it:
 * "Bevettem" logs the dose, "10 perc" snoozes, "Némít" keeps a silent notification.
 */
class MedAlarmActivity : Activity() {

    /** Logged from this screen; the calendar may not show them yet. */
    private val takenHere = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        L.load(this)
        // silent mode: wait on the lock screen without lighting it up, so it is
        // the first thing you see when you pick up the phone; alarm mode wakes the screen
        val ring = intent.getBooleanExtra("ring", false)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(ring)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
            @Suppress("DEPRECATION")
            if (ring) window.addFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        if (ring) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        build()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takenHere.clear()
        build()
    }

    /** Everything due now; falls back to the pill from the notification if the calendar lags. */
    private val test get() = intent.getBooleanExtra("test", false)

    private fun due(): List<Med> {
        if (test) return emptyList()
        val list = Meds.dueNow(this).toMutableList()
        Meds.of(intent.getStringExtra("med"))?.let { if (it !in list) list.add(it) }
        return list.filter { it.code !in takenHere }
    }

    private fun build() {
        val meds = due()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#1D1B20"))
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        root.addView(TextView(this).apply {
            text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            textSize = 64f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        })
        root.addView(TextView(this).apply {
            text = if (test) L.t("Próba emlékeztető", "Test-Erinnerung", "Test reminder") else meds.joinToString("\n") { it.label() }
            textSize = 30f
            setTextColor(Color.parseColor("#F7D3E0"))
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(32))
        })
        meds.forEach { m ->
            root.addView(button(L.t("Bevettem", "Genommen", "Taken") + ": " + m.label(), Color.parseColor("#2E7D32")) {
                Meds.logTaken(this, m)
                takenHere.add(m.code)
                if (due().isEmpty()) finish() else build()
            })
        }
        if (test) {
            root.addView(button(L.t("Bezár", "Schließen", "Close"), Color.parseColor("#49454F")) {
                Meds.cancelTest(this)
                finish()
            })
            setContentView(root.apply { padForSystemBars() })
            return
        }
        root.addView(button(L.t("10 perc múlva", "In 10 Min", "In 10 min"), Color.parseColor("#5E35B1")) {
            meds.forEach { Meds.snooze(this, it) }
            finish()
        })
        root.addView(button(L.t("Némít", "Stumm", "Mute"), Color.parseColor("#49454F")) {
            meds.forEach { Meds.mute(this, it) }
            finish()
        })
        setContentView(root.apply { padForSystemBars() })
    }

    private fun button(label: String, color: Int, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 20f
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(20).toFloat()
        }
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(72)).apply {
            topMargin = dp(12)
        }
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
}
