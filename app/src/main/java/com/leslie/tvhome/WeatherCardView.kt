package com.leslie.tvhome

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import kotlin.math.roundToInt

/**
 * The home-screen weather card, drawn by hand so it matches the launcher's glass style.
 * Left: current conditions with a painted icon and the key readings (feels-like, humidity,
 * wind with a live direction arrow, pressure). Right: a forecast row whose day count the
 * user picks in Settings (1–7); with "Instant" selected the card switches to a full-width
 * current-conditions layout instead. Per-day icons, high/low temperatures and precipitation
 * chance rendered as droplet (rain) or flake (snow). Never focusable; the home grid keeps
 * full D-pad control.
 */
class WeatherCardView(context: Context) : View(context) {

    private var state = STATE_PENDING
    private var reading: Weather.Reading? = null
    private var fahrenheit = false
    /** 0 = instant conditions only (full-width focus layout); 1..7 = forecast day columns. */
    private var dayCount = 5
    /** Wind and pressure units chosen in Settings; data itself stays km/h and hPa. */
    private var windUnit = Weather.WIND_KMH
    private var pressureUnit = Weather.PRESSURE_HPA

    private val radius = dpf(18)
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dpf(1)
        color = Color.argb(62, 255, 255, 255)
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
    }
    private val bigTemp = textPaint(40f, Color.WHITE, Typeface.create("sans-serif-thin", Typeface.NORMAL))
    private val bigTempLarge = textPaint(48f, Color.WHITE, Typeface.create("sans-serif-thin", Typeface.NORMAL))
    private val label = textPaint(12.5f, Color.argb(235, 255, 255, 255), Typeface.create("sans-serif-medium", Typeface.NORMAL))
    private val city = textPaint(11f, Color.argb(160, 255, 255, 255), Typeface.DEFAULT)
    private val metric = textPaint(11f, Color.argb(205, 255, 255, 255), Typeface.DEFAULT)
    private val separator = textPaint(11f, Color.argb(80, 255, 255, 255), Typeface.DEFAULT)
    private val dayName = textPaint(11f, Color.argb(160, 255, 255, 255), Typeface.DEFAULT)
    private val dayToday = textPaint(11f, Color.WHITE, Typeface.create("sans-serif-medium", Typeface.NORMAL))
    private val dayHigh = textPaint(14f, Color.WHITE, Typeface.create("sans-serif-medium", Typeface.NORMAL))
    private val dayLow = textPaint(12f, Color.argb(140, 255, 255, 255), Typeface.DEFAULT)
    private val precip = textPaint(10f, Color.argb(255, 159, 216, 255), Typeface.DEFAULT)
    private val precipSnow = textPaint(10f, Color.argb(255, 234, 246, 255), Typeface.DEFAULT)
    private val centered = textPaint(13f, Color.argb(200, 255, 255, 255), Typeface.DEFAULT)

    init {
        isFocusable = false
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun showPending() { state = STATE_PENDING; reading = null; contentDescription = ""; invalidate() }
    fun showUnavailable() { state = STATE_UNAVAILABLE; reading = null; contentDescription = ""; invalidate() }
    fun show(r: Weather.Reading, f: Boolean, days: Int = 5,
             wind: String = Weather.WIND_KMH, pressure: String = Weather.PRESSURE_HPA) {
        state = STATE_DATA; reading = r; fahrenheit = f; dayCount = days
        windUnit = wind; pressureUnit = pressure
        contentDescription = Weather.format(r, f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        bg.shader = LinearGradient(0f, 0f, 0f, h,
            Color.argb(58, 255, 255, 255), Color.argb(26, 255, 255, 255), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(RectF(0f, 0f, w, h), radius, radius, bg)
        canvas.drawRoundRect(RectF(dp(0.5f), dp(0.5f), w - dp(0.5f), h - dp(0.5f)), radius, radius, edge)
        when (state) {
            STATE_PENDING -> drawCentered(canvas, w, h, I18n.text(R.string.weather_weather_pending))
            STATE_UNAVAILABLE -> drawCentered(canvas, w, h, I18n.text(R.string.weather_weather_unavailable))
            else -> reading?.let { drawData(canvas, w, h, it) }
        }
    }

    private fun drawCentered(canvas: Canvas, w: Float, h: Float, text: String) {
        centered.textAlign = Paint.Align.CENTER
        canvas.drawText(text, w / 2f, h / 2f - (centered.fontMetrics.ascent + centered.fontMetrics.descent) / 2f, centered)
    }

    private fun drawData(canvas: Canvas, w: Float, h: Float, r: Weather.Reading) {
        val pad = dpf(20)
        val instant = dayCount == 0
        val splitX = if (instant) w else w * 0.42f
        // --- current conditions (left) ---
        val feels = I18n.text(R.string.weather_feels, Weather.temp(r.feelsLike, fahrenheit))
        val humidity = if (r.humidity in 0..100) "${r.humidity}%" else "—"
        val wind = Weather.windText(r.windKmh, windUnit)
        val pressure = Weather.pressureText(r.pressureHpa, pressureUnit)
        if (instant) {
            // Full-width focus layout: larger icon and temperature, every metric on one row.
            drawIcon(canvas, pad, dpf(18), dpf(52), r.code)
            bigTempLarge.textAlign = Paint.Align.LEFT
            canvas.drawText("${Weather.temp(r.temperature, fahrenheit)}°",
                pad + dpf(64), dpf(64), bigTempLarge)
            canvas.drawText(Weather.label(r.code), pad, dpf(94), label)
            canvas.drawText(r.city, pad, dpf(112), city)
            drawWindAndPressure(canvas, pad, dpf(136), w - pad * 2,
                wind, r.windDir, pressure,
                listOf(feels, I18n.text(R.string.weather_humidity, humidity)))
            return
        }
        drawIcon(canvas, pad, dpf(16), dpf(44), r.code)
        bigTemp.textAlign = Paint.Align.LEFT
        canvas.drawText("${Weather.temp(r.temperature, fahrenheit)}°",
            pad + dpf(52), dpf(52), bigTemp)
        canvas.drawText(Weather.label(r.code), pad, dpf(82), label)
        canvas.drawText(r.city, pad, dpf(100), city)
        drawMetricRow(canvas, pad, dpf(118), splitX - pad - dpf(10),
            listOf(feels, I18n.text(R.string.weather_humidity, humidity)))
        drawWindAndPressure(canvas, pad, dpf(136), splitX - pad - dpf(10),
            wind, r.windDir, pressure)
        // --- divider ---
        fill.color = Color.argb(38, 255, 255, 255)
        canvas.drawRoundRect(RectF(splitX, dpf(16), splitX + dp(1), h - dpf(16)), dp(0.5f), dp(0.5f), fill)
        // --- forecast row (right), as many columns as the user selected ---
        val days = r.days.take(dayCount)
        if (days.isEmpty()) return
        val left = splitX + dpf(12)
        val colW = (w - left - pad) / days.size
        days.forEachIndexed { i, d ->
            val cx = left + colW * i + colW / 2f
            dayName.textAlign = Paint.Align.CENTER; dayToday.textAlign = Paint.Align.CENTER
            dayHigh.textAlign = Paint.Align.CENTER; dayLow.textAlign = Paint.Align.CENTER
            precip.textAlign = Paint.Align.CENTER; precipSnow.textAlign = Paint.Align.CENTER
            canvas.drawText(if (i == 0) I18n.text(R.string.weather_today) else Weather.weekday(d.date),
                cx, dpf(30), if (i == 0) dayToday else dayName)
            drawIcon(canvas, cx - dpf(11), dpf(36), dpf(22), d.code)
            canvas.drawText("${Weather.temp(d.high, fahrenheit)}°", cx, dpf(78), dayHigh)
            canvas.drawText("${Weather.temp(d.low, fahrenheit)}°", cx, dpf(97), dayLow)
            if (d.precipProb >= 5 || d.precipMm >= 0.2) {
                val snowy = d.snowCm >= 0.2
                val text = "${d.precipProb}%"
                val paint = if (snowy) precipSnow else precip
                val tw = paint.measureText(text)
                val iconW = dpf(9)
                val total = iconW + dpf(3) + tw
                val startX = cx - total / 2f
                if (snowy) drawFlake(canvas, startX, dpf(112), dpf(9))
                else drawDrop(canvas, startX, dpf(111), dpf(9))
                canvas.drawText(text, startX + iconW + dpf(3), dpf(120), paint)
            }
        }
    }

    /** One metric row of "text · text" pairs, clipped to the available width. */
    private fun drawMetricRow(canvas: Canvas, x: Float, y: Float, maxW: Float, parts: List<String>) {
        metric.textAlign = Paint.Align.LEFT
        var cx = x
        parts.forEachIndexed { i, part ->
            if (i > 0) {
                canvas.drawText("·", cx, y, separator)
                cx += separator.measureText("·") + dpf(5)
            }
            canvas.drawText(part, cx, y, metric)
            cx += metric.measureText(part) + dpf(5)
            if (cx - x > maxW) return
        }
    }

    /** Wind (directional arrow + speed) and pressure on one row, with optional leading metrics. */
    private fun drawWindAndPressure(canvas: Canvas, x: Float, y: Float, maxW: Float,
                                    wind: String, windDir: Int, pressure: String,
                                    leading: List<String> = emptyList()) {
        metric.textAlign = Paint.Align.LEFT
        var cx = x
        leading.forEachIndexed { i, part ->
            if (i > 0) {
                canvas.drawText("·", cx, y, separator)
                cx += separator.measureText("·") + dpf(5)
            }
            canvas.drawText(part, cx, y, metric)
            cx += metric.measureText(part) + dpf(5)
            if (cx - x > maxW) return
        }
        if (leading.isNotEmpty()) {
            canvas.drawText("·", cx, y, separator)
            cx += separator.measureText("·") + dpf(5)
        }
        if (wind != "—") {
            drawWindArrow(canvas, cx + dpf(5), y - dpf(4), dpf(10), windDir)
            cx += dpf(14)
            canvas.drawText(wind, cx, y, metric)
            cx += metric.measureText(wind) + dpf(6)
        }
        canvas.drawText("·", cx, y, separator)
        cx += separator.measureText("·") + dpf(5)
        canvas.drawText(pressure, cx, y, metric)
    }

    private fun drawWindArrow(canvas: Canvas, cx: Float, cy: Float, size: Float, dirDegrees: Int) {
        canvas.save()
        canvas.rotate((dirDegrees + 180).toFloat(), cx, cy)
        stroke.color = Color.argb(220, 255, 255, 255)
        stroke.strokeWidth = dp(1.4f)
        canvas.drawLine(cx - size / 2, cy, cx + size / 2 - dpf(2), cy, stroke)
        val tip = cx + size / 2
        fill.color = Color.argb(220, 255, 255, 255)
        val head = Path().apply {
            moveTo(tip, cy)
            lineTo(tip - dp(4.5f), cy - dp(2.6f))
            lineTo(tip - dp(4.5f), cy + dp(2.6f))
            close()
        }
        canvas.drawPath(head, fill)
        canvas.restore()
    }

    private fun drawDrop(canvas: Canvas, x: Float, y: Float, size: Float) {
        fill.color = Color.argb(255, 159, 216, 255)
        val s = size / 9f
        val drop = Path().apply {
            moveTo(x + 4.5f * s, y)
            lineTo(x + 7.6f * s, y + 4.6f * s)
            quadTo(x + 8.6f * s, y + 7.6f * s, x + 4.5f * s, y + 8.2f * s)
            quadTo(x + 0.4f * s, y + 7.6f * s, x + 1.4f * s, y + 4.6f * s)
            close()
        }
        canvas.drawPath(drop, fill)
    }

    private fun drawFlake(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        stroke.color = Color.argb(255, 234, 246, 255)
        stroke.strokeWidth = dp(1.1f)
        val r = size / 2f
        for (a in intArrayOf(0, 60, 120)) {
            val rad = Math.toRadians(a.toDouble())
            val dx = (r * Math.cos(rad)).toFloat(); val dy = (r * Math.sin(rad)).toFloat()
            canvas.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, stroke)
        }
    }

    /** Hand-painted condition icons for WMO weather codes, all coordinates relative to size. */
    private fun drawIcon(canvas: Canvas, x: Float, y: Float, size: Float, code: Int) {
        when {
            code == 0 -> sun(canvas, x, y, size, 255)
            code == 1 || code == 2 -> {
                sun(canvas, x + size * 0.34f, y - size * 0.06f, size * 0.72f, 255)
                cloud(canvas, x - size * 0.06f, y + size * 0.22f, size * 0.82f, cloudPaint())
            }
            code in 45..48 -> {
                cloud(canvas, x, y, size, cloudPaint().apply { alpha = 110 })
                stroke.color = Color.argb(185, 255, 255, 255)
                stroke.strokeWidth = size * 0.045f
                canvas.drawLine(x + size * 0.16f, y + size * 0.88f, x + size * 0.84f, y + size * 0.88f, stroke)
                canvas.drawLine(x + size * 0.26f, y + size * 0.97f, x + size * 0.74f, y + size * 0.97f, stroke)
            }
            code in 51..57 -> { cloud(canvas, x, y - size * 0.08f, size, rainCloudPaint()); drops(canvas, x, y, size, 2, 0.9f) }
            code == 61 || code == 63 || code == 80 -> { cloud(canvas, x, y - size * 0.08f, size, rainCloudPaint()); drops(canvas, x, y, size, 3, 1f) }
            code == 65 || code == 67 || code == 81 || code == 82 -> { cloud(canvas, x, y - size * 0.08f, size, rainCloudPaint(true)); drops(canvas, x, y, size, 4, 1f) }
            code in 71..77 || code == 85 || code == 86 -> { cloud(canvas, x, y - size * 0.08f, size, rainCloudPaint()); flakes(canvas, x, y, size) }
            code >= 95 -> { cloud(canvas, x, y - size * 0.10f, size, stormCloudPaint()); bolt(canvas, x, y, size) }
            else -> cloud(canvas, x, y, size, cloudPaint())
        }
    }

    private fun sun(canvas: Canvas, x: Float, y: Float, size: Float, alpha: Int) {
        val cx = x + size * 0.5f; val cy = y + size * 0.5f; val r = size * 0.26f
        fill.shader = RadialGradient(cx, cy, r, Color.argb(alpha, 255, 224, 130),
            Color.argb(alpha, 255, 179, 0), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, fill)
        fill.shader = null
        stroke.color = Color.argb(alpha, 255, 201, 51)
        stroke.strokeWidth = size * 0.05f
        for (i in 0 until 8) {
            val a = Math.PI / 4 * i
            val inner = r + size * 0.09f; val outer = r + size * 0.20f
            canvas.drawLine(cx + (inner * Math.cos(a)).toFloat(), cy + (inner * Math.sin(a)).toFloat(),
                cx + (outer * Math.cos(a)).toFloat(), cy + (outer * Math.sin(a)).toFloat(), stroke)
        }
    }

    private fun cloud(canvas: Canvas, x: Float, y: Float, size: Float, paint: Paint) {
        val p = Path().apply {
            addCircle(x + size * 0.32f, y + size * 0.56f, size * 0.20f, Path.Direction.CW)
            addCircle(x + size * 0.52f, y + size * 0.46f, size * 0.26f, Path.Direction.CW)
            addCircle(x + size * 0.72f, y + size * 0.58f, size * 0.18f, Path.Direction.CW)
            addRoundRect(RectF(x + size * 0.14f, y + size * 0.56f, x + size * 0.88f, y + size * 0.80f),
                size * 0.12f, size * 0.12f, Path.Direction.CW)
        }
        canvas.drawPath(p, paint)
    }

    private fun drops(canvas: Canvas, x: Float, y: Float, size: Float, count: Int, scale: Float) {
        stroke.color = Color.argb(255, 110, 198, 255)
        stroke.strokeWidth = size * 0.055f * scale
        for (i in 0 until count) {
            val dx = x + size * (0.30f + i * 0.155f)
            canvas.drawLine(dx, y + size * 0.80f, dx - size * 0.05f, y + size * 0.96f, stroke)
        }
    }

    private fun flakes(canvas: Canvas, x: Float, y: Float, size: Float) {
        for (i in 0 until 3) drawFlake(canvas, x + size * (0.30f + i * 0.20f), y + size * 0.90f, size * 0.14f)
    }

    private fun bolt(canvas: Canvas, x: Float, y: Float, size: Float) {
        fill.color = Color.argb(255, 255, 213, 74)
        val p = Path().apply {
            moveTo(x + size * 0.52f, y + size * 0.62f)
            lineTo(x + size * 0.68f, y + size * 0.62f)
            lineTo(x + size * 0.55f, y + size * 0.80f)
            lineTo(x + size * 0.64f, y + size * 0.80f)
            lineTo(x + size * 0.40f, y + size * 1.04f)
            lineTo(x + size * 0.48f, y + size * 0.84f)
            lineTo(x + size * 0.40f, y + size * 0.84f)
            close()
        }
        canvas.drawPath(p, fill)
    }

    private fun cloudPaint(): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 0f, 0f, 1f, Color.rgb(251, 253, 255), Color.rgb(194, 206, 218), Shader.TileMode.CLAMP)
    }

    private fun rainCloudPaint(heavy: Boolean = false): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        val top = if (heavy) Color.rgb(214, 224, 233) else Color.rgb(238, 243, 248)
        val bottom = if (heavy) Color.rgb(150, 162, 176) else Color.rgb(174, 185, 198)
        shader = LinearGradient(0f, 0f, 0f, 1f, top, bottom, Shader.TileMode.CLAMP)
    }

    private fun stormCloudPaint(): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 0f, 0f, 1f, Color.rgb(154, 166, 178), Color.rgb(110, 122, 135), Shader.TileMode.CLAMP)
    }

    private fun textPaint(sp: Float, color: Int, typeface: Typeface) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        this.typeface = typeface
        textSize = sp(sp)
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun dpf(v: Int) = dp(v.toFloat())
    private fun dp(v: Int) = dp(v.toFloat())
    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity

    companion object {
        private const val STATE_PENDING = 0
        private const val STATE_UNAVAILABLE = 1
        private const val STATE_DATA = 2
    }
}
