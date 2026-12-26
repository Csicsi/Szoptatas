package hu.csicsi.szoptatas

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Random
import java.util.TimeZone

class FakeCal : ContentProvider() {
    companion object { var rows = listOf<Triple<String, Long, Long>>() }
    override fun onCreate() = true
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor {
        val since = a!!.last().toLong()
        return MatrixCursor(arrayOf("title", "dtstart", "dtend")).apply {
            rows.filter { it.second >= since }.forEach { addRow(arrayOf<Any>(it.first, it.second, it.third)) }
        }
    }
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w384dp-h800dp-xxhdpi")
class PreviewTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val min = 60_000L

    private fun setup(age: Int) {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Vienna"))
        val today = Stats.startOfDay(System.currentTimeMillis())
        val birth = Stats.addDays(today, -age)
        ctx.getSharedPreferences("feeding", 0).edit().putLong("birth", birth).putLong("calendar_id", 1L).commit()
        Baby.setBirth(ctx, birth)
        val r = Random(4)
        val f = SimpleDateFormat("HH:mm")
        val out = mutableListOf<Triple<String, Long, Long>>()
        for (d in 7..age) {
            val day = Stats.addDays(birth, d)
            var t = day + r.nextInt(60) * min
            var left = r.nextBoolean()
            while (t < Stats.addDays(day, 1) && t < System.currentTimeMillis()) {
                val len = (10 + r.nextInt(30)) * min
                if (r.nextInt(6) == 0) out += Triple("Tápszer ${40 + r.nextInt(8) * 10} ml", t, t + 5 * min)
                else out += Triple("${f.format(Date(t))}-${f.format(Date(t + len))} szopi ${if (left) "bal" else "jobb"}", t, t + len)
                left = !left
                if (r.nextInt(3) > 0) out += Triple(if (r.nextInt(3) == 0) "Kakis pisis pelus" else "Pisis pelus", t + len, t + len + 5 * min)
                if (r.nextInt(7) == 0) out += Triple("Pumpa ${50 + r.nextInt(80)} ml", t + len, t + len + 5 * min)
                val night = (t - day) / min < 360
                t += len + (if (night) 100 + d * 2 + r.nextInt(60) else 80 + r.nextInt(170)) * min
            }
            if (d % 7 == 0) out += Triple("Súly ${3700 + d * 28} g", day + 600 * min, day + 605 * min)
        }
        FakeCal.rows = out.sortedBy { it.second }
        ShadowContentResolver.registerProviderInternal("com.android.calendar", Robolectric.setupContentProvider(FakeCal::class.java))
    }

    private fun find(v: View, text: String): View? {
        if (v is TextView && v.text.toString() == text) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), text)?.let { return it }
        return null
    }

    private fun shot(a: Activity, name: String) {
        val scroll = (a.findViewById<ViewGroup>(android.R.id.content)).getChildAt(0) as ViewGroup
        val v = if (scroll is ScrollView) scroll.getChildAt(0) else scroll
        val w = 1152
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, w, v.measuredHeight)
        val b = Bitmap.createBitmap(w, v.measuredHeight, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(a.getColor(R.color.bg)); v.draw(this) }
        val f = File("build/preview/$name.png").apply { parentFile!!.mkdirs() }
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun dash(age: Int, button: String, name: String) {
        setup(age)
        val a = Robolectric.buildActivity(DashboardActivity::class.java).setup().get()
        find(a.window.decorView, button)!!.performClick()
        shot(a, name)
    }

    @Test fun d7() = dash(43, "7 nap", "d7")
    @Test @Config(qualifiers = "+night") fun d7dark() = dash(43, "7 nap", "d7dark")
    @Test fun d14() = dash(43, "14 nap", "d14")
    @Test fun d30() = dash(43, "30 nap", "d30")
    @Test fun all43() = dash(43, "Összes", "all43")
    @Test @Config(qualifiers = "+night") fun all43dark() = dash(43, "Összes", "all43dark")
    @Test fun all200() = dash(200, "Összes", "all200")
    @Test fun all0() = dash(0, "Összes", "all0")
    @Test fun main() {
        setup(43)
        shot(Robolectric.buildActivity(MainActivity::class.java).create().get(), "main")
    }

    @Test fun ages() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Vienna"))
        fun at(y: Int, m: Int, d: Int) = Calendar.getInstance().apply { clear(); set(y, m - 1, d, 0, 0, 0) }.timeInMillis
        Baby.setBirth(ctx, at(2026, 11, 13))
        fun age(y: Int, m: Int, d: Int) = Baby.ageText(ctx, at(y, m, d))
        assertEquals("6 hetes 1 napos", age(2026, 12, 26))
        assertEquals("6 hetes", age(2026, 12, 25))
        assertEquals("0 napos", age(2026, 11, 13))
        assertEquals("", age(2026, 11, 12))
        assertEquals("13 hetes", age(2027, 2, 12))
        assertEquals("3 hónapos", age(2027, 2, 13))
        assertEquals("2 éves 1 hónapos", age(2028, 12, 20))
        // clock change on 28 Mar 2027
        assertEquals(136, Baby.dayNumber(ctx, at(2027, 3, 29)))
        assertEquals(at(2027, 3, 29), Stats.addDays(at(2027, 3, 28), 1))
        assertEquals(at(2027, 3, 1), Stats.addDays(at(2027, 4, 1), -31))
    }
}
