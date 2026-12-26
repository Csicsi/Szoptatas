package hu.csicsi.szoptatas

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.ceil
import kotlin.math.max
import java.util.TimeZone

private fun Context.dpf(v: Float) = v * resources.displayMetrics.density

/** Stacked bar chart, one bar per day; total printed above each bar up to 14 days. Empty labels are skipped. */
class BarChartView(ctx: Context) : View(ctx) {
    var labels: List<String> = emptyList()
    var series: List<Pair<Int, List<Float>>> = emptyList()
    var unit: String = ""
    /** Text colour per series; when set, each segment shows its own number. */
    var segmentText: List<Int>? = null

    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = ctx.dpf(11f)
        color = ctx.getColor(R.color.muted)
    }
    private val value = Paint(text).apply { color = ctx.getColor(R.color.text) }
    private val inside = Paint(text).apply {
        textSize = ctx.dpf(11f)
        isFakeBoldText = true
    }
    private val rect = RectF()

    fun set(
        labels: List<String>,
        series: List<Pair<Int, List<Float>>>,
        unit: String = "",
        segmentText: List<Int>? = null,
    ) {
        this.labels = labels
        this.series = series
        this.unit = unit
        this.segmentText = segmentText
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), context.dpf(160f).toInt())
    }

    override fun onDraw(c: Canvas) {
        val n = labels.size
        if (n == 0) return
        val totals = (0 until n).map { i -> series.sumOf { it.second.getOrElse(i) { 0f }.toDouble() }.toFloat() }
        val maxV = max(1f, totals.maxOrNull() ?: 1f)
        val top = context.dpf(18f)
        val bottom = height - context.dpf(18f)
        val slot = width.toFloat() / n
        val bw = slot * 0.62f
        val r = context.dpf(5f)
        fun total(v: Float) = if (v >= 100) v.toInt().toString() else trim(v)
        val showTotals = n <= 14
        for (i in 0 until n) {
            val cx = slot * i + slot / 2
            var y = bottom
            val showSegments = segmentText != null && n <= 14
            series.forEachIndexed { si, (color, values) ->
                val v = values.getOrElse(i) { 0f }
                if (v <= 0f) return@forEachIndexed
                val h = (bottom - top) * v / maxV
                bar.color = color
                rect.set(cx - bw / 2, y - h, cx + bw / 2, y)
                c.drawRoundRect(rect, r, r, bar)
                if (showSegments && h >= context.dpf(13f)) {
                    inside.color = segmentText!![si]
                    c.drawText(trim(v), cx, y - h / 2 + inside.textSize / 3, inside)
                }
                y -= h
            }
            if (totals[i] > 0 && showTotals) c.drawText(total(totals[i]), cx, y - context.dpf(4f), value)
            if (labels[i].isNotEmpty()) {
                val half = text.measureText(labels[i]) / 2
                c.drawText(labels[i], cx.coerceIn(half, width - half), height - context.dpf(4f), text)
            }
        }
    }

    private fun trim(v: Float) = if (v == v.toInt().toFloat()) v.toInt().toString() else "%.1f".format(v)
}

/**
 * One line per series, one point per day, x = age in days. For long ranges: shows the course
 * with a value axis but no numbers on the points; the marks along the bottom are his age.
 */
class LineChartView(ctx: Context) : View(ctx) {
    class Line(val color: Int, val values: List<Float>)

    private var lines: List<Line> = emptyList()
    private var firstDay = 0
    private var lastDay = 1
    private var ticks: List<Pair<Int, String>> = emptyList()

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ctx.dpf(1.8f)
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val grid = Paint().apply {
        color = ctx.getColor(R.color.muted)
        alpha = 50
        strokeWidth = ctx.dpf(1f)
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = ctx.dpf(10f)
        color = ctx.getColor(R.color.muted)
    }

    private val yLabel = Paint(label).apply { textAlign = Paint.Align.RIGHT }

    /** 1, 2, 5, 10, 20, 50 … so that the axis gets about 3 to 6 whole-number steps. */
    private fun niceStep(peak: Float): Float {
        var unit = 1f
        while (true) {
            for (m in listOf(1f, 2f, 5f)) if (peak / (unit * m) <= 6f) return unit * m
            unit *= 10f
        }
    }

    /** [firstDay]: age on the day of the first value. */
    fun set(firstDay: Int, lines: List<Line>, ticks: List<Pair<Int, String>>) {
        this.firstDay = firstDay
        this.lines = lines
        this.ticks = ticks
        lastDay = max(firstDay + (lines.maxOfOrNull { it.values.size } ?: 0) - 1, 1)
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), context.dpf(190f).toInt())
    }

    override fun onDraw(c: Canvas) {
        val peak = max(1f, lines.maxOfOrNull { it.values.maxOrNull() ?: 0f } ?: 1f)
        val step = niceStep(peak)
        val maxV = ceil(peak / step) * step
        // room for the widest number on the axis
        val left = yLabel.measureText(maxV.toInt().toString()) + context.dpf(8f)
        val right = width - context.dpf(6f)
        val top = context.dpf(6f)
        val bottom = height - context.dpf(20f)
        fun x(day: Int) = left + (right - left) * day / lastDay
        fun y(v: Float) = bottom - (bottom - top) * v / maxV

        for (i in 0..(maxV / step).toInt()) {
            val v = i * step
            c.drawLine(left, y(v), right, y(v), grid)
            c.drawText(v.toInt().toString(), left - context.dpf(5f), y(v) + context.dpf(3.5f), yLabel)
        }
        ticks.filter { it.first <= lastDay }.forEach { (day, name) ->
            c.drawLine(x(day), top, x(day), bottom, grid)
            val half = label.measureText(name) / 2
            c.drawText(name, x(day).coerceIn(half, width - half), height - context.dpf(5f), label)
        }
        // months of daily values: a thinner line keeps the zigzag readable
        stroke.strokeWidth = context.dpf(if (lastDay > 90) 1.1f else 1.8f)
        lines.filter { l -> l.values.any { it > 0f } }.forEach { line ->
            stroke.color = line.color
            if (line.values.size == 1) c.drawPoint(x(firstDay), y(line.values[0]), stroke)
            val path = Path()
            line.values.forEachIndexed { i, v ->
                if (i == 0) path.moveTo(x(firstDay), y(v)) else path.lineTo(x(firstDay + i), y(v))
            }
            c.drawPath(path, stroke)
        }
    }
}

/** Weight against WHO percentile curves; x = age in days. */
class WeightChartView(ctx: Context) : View(ctx) {
    private var points: List<Pair<Double, Double>> = emptyList() // ageDays, kg
    private var maxDay = 28.0

    private val curve = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ctx.dpf(1.2f)
        color = ctx.getColor(R.color.muted)
        alpha = 110
    }
    private val median = Paint(curve).apply {
        strokeWidth = ctx.dpf(1.6f)
        pathEffect = DashPathEffect(floatArrayOf(ctx.dpf(6f), ctx.dpf(4f)), 0f)
        alpha = 170
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ctx.dpf(2.5f)
        color = Color.parseColor("#D6336C")
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#D6336C") }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = ctx.dpf(10f)
        color = ctx.getColor(R.color.muted)
    }

    fun set(points: List<Pair<Double, Double>>) {
        this.points = points
        val last = points.maxOfOrNull { it.first } ?: 0.0
        maxDay = max(28.0, ceil((last + 7) / 7) * 7).coerceAtMost(Growth.maxAgeDays)
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), context.dpf(220f).toInt())
    }

    override fun onDraw(c: Canvas) {
        val left = context.dpf(30f)
        val right = width - context.dpf(30f)
        val top = context.dpf(8f)
        val bottom = height - context.dpf(18f)
        val minKg = (Growth.weightAt(0.0, -2.2) - 0.2).coerceAtLeast(0.0)
        val maxKg = Growth.weightAt(maxDay, 2.2) + 0.2
        fun x(d: Double) = (left + (right - left) * d / maxDay).toFloat()
        fun y(kg: Double) = (bottom - (bottom - top) * (kg - minKg) / (maxKg - minKg)).toFloat()

        // kg grid labels
        var kg = ceil(minKg * 2) / 2
        while (kg <= maxKg) {
            c.drawText("%.1f".format(kg), context.dpf(2f), y(kg) + context.dpf(3f), label)
            kg += if (maxKg - minKg > 4) 1.0 else 0.5
        }
        // week labels
        var d = 0.0
        val step = if (maxDay > 120) 28.0 else if (maxDay > 63) 14.0 else 7.0
        while (d <= maxDay) {
            val w = (d / 7).toInt()
            c.drawText(L.t("${w}. hét", "${w}. Wo", "wk $w"), x(d) - context.dpf(10f), height - context.dpf(4f), label)
            d += step
        }
        // WHO curves
        Growth.CURVES.forEach { (p, z) ->
            val path = Path()
            var day = 0.0
            while (day <= maxDay) {
                val px = x(day)
                val py = y(Growth.weightAt(day, z))
                if (day == 0.0) path.moveTo(px, py) else path.lineTo(px, py)
                day += 0.5
            }
            c.drawPath(path, if (p == 50) median else curve)
            c.drawText("P$p", right + context.dpf(3f), y(Growth.weightAt(maxDay, z)) + context.dpf(3f), label)
        }
        // measurements
        if (points.isNotEmpty()) {
            val path = Path()
            points.sortedBy { it.first }.forEachIndexed { i, (day2, w) ->
                if (i == 0) path.moveTo(x(day2), y(w)) else path.lineTo(x(day2), y(w))
            }
            c.drawPath(path, line)
            points.forEach { (day2, w) -> c.drawCircle(x(day2), y(w), context.dpf(4f), dot) }
        }
    }
}

/**
 * One row per day (newest on top), 0–24 h across. Breastfeeds are bars coloured by side,
 * bottles are dots, pumping small dots under the row, so clusters and gaps are visible at a glance.
 * Date on the left, age on the right. [dense]: all days squeezed into a fixed height, only
 * breastfeeds and long breaks, labels only at the age marks.
 */
class TimelineView(ctx: Context) : View(ctx) {
    private var days: List<TimelineDay> = emptyList()
    private var ages: List<Int> = emptyList()
    private var marks: Map<Int, String> = emptyMap()
    private var dense = false
    var selected: Long = -1
    var onDayClick: ((Long) -> Unit)? = null

    private val rowH get() = if (dense) context.dpf(DENSE_H) / max(1, days.size) else context.dpf(24f)
    private val labelW = ctx.dpf(38f)
    private val ageW = ctx.dpf(42f)
    private val top = ctx.dpf(16f)

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.getColor(R.color.chip) }
    private val grid = Paint().apply {
        color = ctx.getColor(R.color.muted)
        alpha = 60
        strokeWidth = ctx.dpf(1f)
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = ctx.dpf(10f)
        color = ctx.getColor(R.color.muted)
    }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ctx.dpf(1.5f)
        color = ctx.getColor(R.color.card)
    }
    private val highlight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D6336C")
        alpha = 40
    }
    private val longGap = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = ctx.dpf(4f)
        strokeCap = Paint.Cap.ROUND
    }
    private val joint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B07A93")
        strokeWidth = ctx.dpf(2f)
    }
    private val rect = RectF()
    private val fmt = java.text.SimpleDateFormat(L.t("d. EEE", "EE d.", "EEE d"), L.locale)
    private val denseFmt = java.text.SimpleDateFormat(L.t("MMM d.", "d. MMM", "d MMM"), L.locale)

    /** [ages]: age in days per row. [marks]: age in days to label; giving them turns on the dense view. */
    fun set(days: List<TimelineDay>, ages: List<Int>, marks: Map<Int, String>? = null) {
        this.days = days
        this.ages = ages
        this.marks = marks.orEmpty()
        dense = marks != null
        requestLayout()
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), (top + days.size * rowH + context.dpf(4f)).toInt())
    }

    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        if (dense) return false
        if (e.action == android.view.MotionEvent.ACTION_UP) {
            val i = ((e.y - top) / rowH).toInt()
            days.getOrNull(i)?.let { onDayClick?.invoke(it.dayStart) }
            performClick()
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onDraw(c: Canvas) {
        val left = labelW
        val right = width - ageW
        val dayMs = 24f * 60 * 60 * 1000
        val zone = TimeZone.getDefault()
        // by the clock on the wall, so days with a clock change line up with the hour grid too
        fun x(dayStart: Long, t: Long): Float {
            val ms = (t + zone.getOffset(t)) - (dayStart + zone.getOffset(dayStart))
            return left + (right - left) * (ms.coerceIn(0, dayMs.toLong()) / dayMs)
        }

        // hour grid
        for (h in 0..24 step 3) {
            val gx = left + (right - left) * h / 24f
            c.drawLine(gx, top - context.dpf(2f), gx, top + days.size * rowH, grid)
            if (h % 6 == 0) c.drawText("$h", gx - context.dpf(3f), top - context.dpf(5f), label)
        }

        if (dense) {
            drawDense(c, left, right, ::x)
            return
        }

        days.forEachIndexed { i, d ->
            val cy = top + i * rowH + rowH / 2
            if (d.dayStart == selected) {
                rect.set(0f, cy - rowH / 2, width.toFloat(), cy + rowH / 2)
                c.drawRoundRect(rect, context.dpf(6f), context.dpf(6f), highlight)
            }
            c.drawText(fmt.format(java.util.Date(d.dayStart)), 0f, cy + context.dpf(3.5f), label)
            c.drawText(Baby.dayLabel(ages[i]), right + context.dpf(6f), cy + context.dpf(3.5f), label)
            rect.set(left, cy - context.dpf(3f), right, cy + context.dpf(3f))
            c.drawRoundRect(rect, context.dpf(3f), context.dpf(3f), track)

            // one feeding (side switch, burping): thin line between its parts
            d.joints.forEach { (a, b) -> c.drawLine(x(d.dayStart, a), cy, x(d.dayStart, b), cy, joint) }
            // long breaks (2 h+) as an orange line, stronger the longer they are; clipped at midnight
            d.longBreaks.forEach { (a, b) ->
                longGap.color = gapColor(b - a)
                c.drawLine(x(d.dayStart, a), cy, x(d.dayStart, b), cy, longGap)
            }
            d.items.filter { it.isBreast }.forEach { f ->
                bar.color = sideColor(f.side)
                if (f.running) bar.alpha = 170
                val x0 = x(d.dayStart, f.start)
                val x1 = maxOf(x(d.dayStart, f.end), x0 + context.dpf(3f))
                rect.set(x0, cy - context.dpf(7f), x1, cy + context.dpf(7f))
                c.drawRoundRect(rect, context.dpf(4f), context.dpf(4f), bar)
                bar.alpha = 255
            }
            d.items.filter { it.bottle != null }.forEach { b ->
                bar.color = if (b.bottle!!.startsWith("táp")) FORMULA else MILK
                val bx = x(d.dayStart, b.start)
                c.drawCircle(bx, cy, context.dpf(5f), bar)
                c.drawCircle(bx, cy, context.dpf(5f), ring)
            }
            // pumping is not a feed: small mark under the row
            d.items.filter { it.isPump }.forEach { p ->
                bar.color = PUMP
                val px = x(d.dayStart, p.start)
                c.drawCircle(px, cy + context.dpf(8f), context.dpf(3f), bar)
            }
        }
    }

    private fun sideColor(side: Side?) = when (side) {
        Side.LEFT -> LEFT
        Side.RIGHT -> RIGHT
        null -> UNKNOWN
    }

    private fun drawDense(c: Canvas, left: Float, right: Float, x: (Long, Long) -> Float) {
        val h = rowH
        val space = if (h > context.dpf(3f)) context.dpf(0.8f) else 0f
        days.forEachIndexed { i, d ->
            val y0 = top + i * h
            val y1 = y0 + h - space
            d.longBreaks.forEach { (a, b) ->
                bar.color = gapColor(b - a)
                c.drawRect(x(d.dayStart, a), y0, x(d.dayStart, b), y1, bar)
            }
            d.items.filter { it.isBreast }.forEach { f ->
                bar.color = sideColor(f.side)
                val x0 = x(d.dayStart, f.start)
                c.drawRect(x0, y0, maxOf(x(d.dayStart, f.end), x0 + context.dpf(1.5f)), y1, bar)
            }
            marks[ages[i]]?.let { name ->
                val cy = y0 + h / 2
                c.drawLine(left - context.dpf(4f), cy, left, cy, grid)
                c.drawLine(right, cy, right + context.dpf(4f), cy, grid)
                c.drawText(denseFmt.format(java.util.Date(d.dayStart)), 0f, cy + context.dpf(3.5f), label)
                c.drawText(name, right + context.dpf(6f), cy + context.dpf(3.5f), label)
            }
        }
    }

    companion object {
        private const val DENSE_H = 260f
        // breaks of 2–3 h, 3–4 h and 4 h+: one orange, three strengths (works on light and dark)
        val GAP_2H = Color.parseColor("#40E0892E")
        val GAP_3H = Color.parseColor("#90E0892E")
        val GAP_4H = Color.parseColor("#E0892E")

        /** By the whole length of the break, also when it crosses midnight. */
        private fun gapColor(ms: Long) = when {
            ms >= 4 * 60 * 60_000L -> GAP_4H
            ms >= 3 * 60 * 60_000L -> GAP_3H
            else -> GAP_2H
        }

        val LEFT = Color.parseColor("#D6336C")
        val RIGHT = Color.parseColor("#8E4FB8")
        val UNKNOWN = Color.parseColor("#B07A93")
        val FORMULA = Color.parseColor("#3D7EA6")
        val MILK = Color.parseColor("#E8A0BC")
        val PUMP = Color.parseColor("#6E8B3D")
    }
}
