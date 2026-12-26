package com.brouken.player.tracker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import java.util.Calendar

/**
 * A month. With room (a tablet), each day has the posters of what's on; without, a dot for each (episodes in
 * the accent color, movies in another).
 */
class MonthView(context: Context, private val ui: Ui) : View(context) {

    /** Something on that day. */
    class Mark(val title: Title, val movie: Boolean)

    private var month: Calendar = Calendar.getInstance()
    private var marks: Map<Int, List<Mark>> = emptyMap()
    private var selected = 0
    private var onPick: (Int) -> Unit = {}
    private val pictures = HashMap<String, Bitmap>()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG)
    private val picture = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val matrix = Matrix()
    private val firstDay = Calendar.getInstance().firstDayOfWeek
    private val weekdays: List<String>

    init {
        val short = java.text.DateFormatSymbols.getInstance().shortWeekdays
        weekdays = (0 until 7).map { short[(firstDay - 1 + it) % 7 + 1].take(3) }
    }

    fun set(month: Calendar, marks: Map<Int, List<Mark>>, selected: Int, onPick: (Int) -> Unit) {
        this.month = month
        this.marks = marks
        this.selected = selected
        this.onPick = onPick
        for (mark in marks.values.flatten().distinctBy { it.title.id }) {
            if (mark.title.id in pictures) continue
            Posters.fetch(TrackerOnline.poster(mark.title), "w154", ui.dp(POSTER_WIDTH)) {
                pictures[mark.title.id] = it
                invalidate()
            }
        }
        contentDescription = Dates.month(month)
        requestLayout()
        invalidate()
    }

    private fun lead() = (month.get(Calendar.DAY_OF_WEEK) - firstDay + 7) % 7
    private fun days() = month.getActualMaximum(Calendar.DAY_OF_MONTH)
    private fun weeks() = (lead() + days() + 6) / 7
    private fun roomy(width: Int) = width >= ui.dp(700)
    private fun cell(width: Int): Float = if (roomy(width)) ui.dp(86).toFloat() else minOf(width / 7f * 0.86f, ui.dp(56).toFloat())
    private fun top() = ui.dp(26)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(width, (top() + cell(width) * weeks()).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val roomy = roomy(width)
        val w = width / 7f
        val cell = cell(width)
        text.textAlign = Paint.Align.CENTER
        text.textSize = ui.dp(12).toFloat()
        text.typeface = ui.medium
        text.color = ui.secondary
        for (i in 0 until 7) canvas.drawText(weekdays[i], w * i + w / 2, ui.dp(14).toFloat(), text)
        val now = Calendar.getInstance()
        val thisMonth = now.get(Calendar.YEAR) == month.get(Calendar.YEAR) && now.get(Calendar.MONTH) == month.get(Calendar.MONTH)
        val today = if (thisMonth) now.get(Calendar.DAY_OF_MONTH) else -1
        for (d in 1..days()) {
            val index = lead() + d - 1
            val x = w * (index % 7)
            val y = top() + cell * (index / 7)
            val sunday = (firstDay - 1 + index % 7) % 7 + 1 == Calendar.SUNDAY
            if (roomy) drawRoomy(canvas, d, x, y, w, cell, d == today, sunday) else drawTight(canvas, d, x, y, w, cell, d == today, sunday)
        }
    }

    private fun number(canvas: Canvas, d: Int, cx: Float, cy: Float, r: Float, today: Boolean, sunday: Boolean) {
        if (today || d == selected) {
            ring.style = if (today) Paint.Style.FILL else Paint.Style.STROKE
            ring.strokeWidth = ui.dp(1.5f).toFloat()
            ring.color = ui.accent
            canvas.drawCircle(cx, cy, r, ring)
        }
        text.typeface = if (today) ui.bold else ui.medium
        text.color = if (today) ui.onAccent else if (sunday) 0xFFE0644F.toInt() else ui.text
        canvas.drawText(d.toString(), cx, cy - (text.ascent() + text.descent()) / 2, text)
    }

    private fun drawRoomy(canvas: Canvas, d: Int, x: Float, y: Float, w: Float, h: Float, today: Boolean, sunday: Boolean) {
        val pad = ui.dp(3).toFloat()
        val on = marks[d].orEmpty()
        rect.set(x + pad, y + pad, x + w - pad, y + h - pad)
        if (on.isNotEmpty() || d == selected) {
            dot.color = if (d == selected) ui.accentSoft else ui.raised
            dot.alpha = if (d == selected) 255 else 150
            canvas.drawRoundRect(rect, ui.dp(12).toFloat(), ui.dp(12).toFloat(), dot)
            dot.alpha = 255
        }
        text.textSize = ui.dp(13).toFloat()
        number(canvas, d, x + ui.dp(18), y + ui.dp(18), ui.dp(11).toFloat(), today, sunday)
        // The posters, as many as fit, from the right of the number
        val pw = ui.dp(POSTER_WIDTH).toFloat()
        val ph = pw * 1.5f
        val gap = ui.dp(4).toFloat()
        val from = x + ui.dp(34)
        val room = x + w - ui.dp(9) - from
        val fit = maxOf(1, ((room + gap) / (pw + gap)).toInt())
        val shown = distinct(on)
        val count = if (shown.size > fit) fit else shown.size
        val top = y + (h - ph) / 2
        for (i in 0 until count) {
            val left = from + i * (pw + gap)
            rect.set(left, top, left + pw, top + ph)
            val bitmap = pictures[shown[i].title.id]
            val radius = ui.dp(6).toFloat()
            if (bitmap != null) {
                val scale = maxOf(pw / bitmap.width, ph / bitmap.height)
                matrix.setScale(scale, scale)
                matrix.postTranslate(left + (pw - bitmap.width * scale) / 2, top + (ph - bitmap.height * scale) / 2)
                picture.shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(matrix) }
                canvas.drawRoundRect(rect, radius, radius, picture)
            } else {
                dot.color = ui.divider
                canvas.drawRoundRect(rect, radius, radius, dot)
            }
        }
        val more = shown.size - count
        if (more > 0) {
            text.textSize = ui.dp(11).toFloat()
            text.typeface = ui.semibold
            text.color = ui.secondary
            canvas.drawText("+$more", x + ui.dp(18), y + h - ui.dp(14), text)
        }
    }

    /** One poster for a show, however many episodes are out that day. */
    private fun distinct(on: List<Mark>) = on.distinctBy { it.title.id }

    private fun drawTight(canvas: Canvas, d: Int, x: Float, y: Float, w: Float, h: Float, today: Boolean, sunday: Boolean) {
        val cx = x + w / 2
        val cy = y + h * 0.42f
        val r = minOf(w, h) * 0.33f
        text.textSize = ui.dp(15).toFloat()
        number(canvas, d, cx, cy, r, today, sunday)
        val dots = distinct(marks[d].orEmpty()).take(4)
        val spacing = ui.dp(7).toFloat()
        var at = cx - spacing * (dots.size - 1) / 2
        for (mark in dots) {
            dot.color = if (mark.movie) ui.warn else ui.accent
            canvas.drawCircle(at, cy + r + ui.dp(6), ui.dp(2.4f).toFloat(), dot)
            at += spacing
        }
    }

    /** The day at that point, or 0. */
    private fun dayAt(x: Float, y: Float): Int {
        val row = ((y - top()) / cell(width)).toInt()
        val column = (x / (width / 7f)).toInt().coerceIn(0, 6)
        val day = row * 7 + column - lead() + 1
        return if (y >= top() && day in 1..days()) day else 0
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> return dayAt(event.x, event.y) > 0
            MotionEvent.ACTION_UP -> {
                val day = dayAt(event.x, event.y)
                if (day > 0) {
                    playSoundEffect(android.view.SoundEffectConstants.CLICK)
                    onPick(day)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private companion object {
        const val POSTER_WIDTH = 40
    }
}
