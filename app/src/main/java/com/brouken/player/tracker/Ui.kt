package com.brouken.player.tracker

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.brouken.player.GlassDrawable
import com.brouken.player.R

/**
 * The app's look outside the player: Samsung's One UI (its page and card colors, large titles, rounded cards,
 * the device's own font) in liquid glass: cards catch the light along their edge, and what floats over the
 * page is glass that bends and blurs what's under it. In Samsung's blue, or in Sand (see [Look]).
 */
class Ui @JvmOverloads constructor(val context: Context, forceNight: Boolean = false) {

    val night = forceNight ||
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val look = Look.current(context)
    val density = context.resources.displayMetrics.density

    private fun pick(night: Long, day: Long, sandNight: Long, sandDay: Long): Int =
        (if (look == Look.SAND) (if (this.night) sandNight else sandDay) else if (this.night) night else day).toInt()

    // (Sand: the colors One UI's own screens have with that palette)
    val page = pick(0xFF000000, 0xFFF2F2F2, 0xFF000000, 0xFFF6F1E9)
    val card = pick(0xFF171717, 0xFFFCFCFC, 0xFF1F1C17, 0xFFFFFDF8)
    val raised = pick(0xFF242424, 0xFFE9E9EB, 0xFF29241E, 0xFFEBE3D6)
    val text = pick(0xFFFAFAFA, 0xFF000000, 0xFFEFE3CD, 0xFF1F1B14)
    val secondary = pick(0xFF9B9B9B, 0xFF6B6B6B, 0xFFAB9F8B, 0xFF72695A)
    val tertiary = pick(0xFF757575, 0xFF949494, 0xFF82786A, 0xFF978B79)
    val divider = pick(0xFF2A2A2A, 0xFFE3E3E3, 0xFF322D25, 0xFFE8E0D2)
    val accent = pick(0xFF5A9CFF, 0xFF2F72F0, 0xFFCDA476, 0xFF8A6536)
    val onAccent = pick(0xFF04162F, 0xFFFFFFFF, 0xFF241706, 0xFFFFFFFF)
    val accentSoft = pick(0xFF1B2B45, 0xFFDCE8FD, 0xFF3A2F20, 0xFFF4E3C8)
    val ripple = if (night) 0x33FFFFFF else 0x1F000000
    val warn = pick(0xFFFFB74D, 0xFFE08A00, 0xFF8FB3C9, 0xFF3E7390)
    /** The accent over a picture (always dark there, by day too). */
    val accentOnPicture = pick(0xFF5A9CFF, 0xFF5A9CFF, 0xFFCDA476, 0xFFCDA476)
    /** Labels on glass, whatever is under it: lighter (by day, darker) than [secondary]. */
    val onGlass = pick(0xFFD0D0D2, 0xFF3C3C40, 0xFFDDD1BC, 0xFF453D30)

    val regular: Typeface = Typeface.DEFAULT
    val medium: Typeface = weight(500)
    val semibold: Typeface = weight(600)
    val bold: Typeface = weight(700)

    private fun weight(w: Int): Typeface =
        if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, w, false)
        else if (w >= 600) Typeface.DEFAULT_BOLD else Typeface.DEFAULT

    fun dp(value: Float) = (value * density + 0.5f).toInt()
    fun dp(value: Int) = dp(value.toFloat())

    // ---- Text

    @JvmOverloads
    fun text(size: Float, color: Int = text, face: Typeface = regular, lines: Int = 1): TextView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
        typeface = face
        includeFontPadding = false
        if (lines > 0) {
            maxLines = lines
            ellipsize = TextUtils.TruncateAt.END
        }
    }

    // ---- Surfaces

    fun rounded(color: Int, radiusDp: Float): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusDp * density
    }

    /** A card: One UI's card color, its edge lit as glass is. */
    @JvmOverloads
    fun surface(radiusDp: Float = 22f, color: Int = card): Drawable = Surface(this, color, radiusDp * density)

    /** The chosen one of several on glass (a tab): a lighter drop of it. */
    fun drop(radiusDp: Float): Drawable = Surface(this, if (night) 0x33FFFFFF else 0xD9FFFFFF.toInt(), radiusDp * density, 1.4f)

    @JvmOverloads
    fun pressable(view: View, background: Drawable?, radiusDp: Float = 22f) {
        val mask = rounded(Color.WHITE, radiusDp)
        view.background = RippleDrawable(ColorStateList.valueOf(ripple), background, mask)
        view.isClickable = true
        view.isFocusable = true
    }

    /** Clips the view (an image) to a rounded rectangle. */
    fun clip(view: View, radiusDp: Float) {
        val r = radiusDp * density
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, r)
        }
        view.clipToOutline = true
    }

    // ---- Controls

    fun icon(res: Int, color: Int = text, sizeDp: Int = 24): ImageView = ImageView(context).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        layoutParams = ViewGroup.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    /** A round button with an icon, flat (in a bar that's glass already). */
    fun iconButton(res: Int, description: String, color: Int = text, onClick: (View) -> Unit): ImageView = ImageView(context).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = description
        background = RippleDrawable(ColorStateList.valueOf(ripple), null, GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
        })
        isClickable = true
        isFocusable = true
        setOnClickListener(onClick)
        if (Build.VERSION.SDK_INT >= 26) tooltipText = description
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
    }

    /** A round button of glass, over [source]. */
    @JvmOverloads
    fun glassButton(source: View, res: Int, description: String, onClick: View.OnClickListener, sizeDp: Int = 44): GlassPanel =
        GlassPanel(this, source, -1f, Glass.CONTROL).apply {
            addView(icon(res, this@Ui.text, 24), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            contentDescription = description
            if (Build.VERSION.SDK_INT >= 26) tooltipText = description
            isClickable = true
            isFocusable = true
            GlassDrawable.makePressable(this)
            setOnClickListener(onClick)
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        }

    /** A button's label, its icon right beside it (both centred), to go on a fill or on glass. */
    private fun label(text: String, color: Int, iconRes: Int): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        minimumHeight = dp(44)
        setPadding(dp(20), dp(10), dp(22), dp(10))
        if (iconRes != 0) addView(icon(iconRes, color, 20), LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(8) })
        addView(text(15f, color, semibold).apply { this.text = text })
        contentDescription = text
    }

    /** One UI's buttons: a pill, filled for the main action. */
    fun button(text: String, filled: Boolean, iconRes: Int = 0, onClick: (View) -> Unit): View =
        label(text, if (filled) onAccent else accent, iconRes).apply {
            pressable(this, if (filled) rounded(accent, 22f) else surface(22f, accentSoft), 22f)
            setOnClickListener(onClick)
        }

    /** The same on glass over [source], for the actions beside the main one. */
    fun glassPill(source: View, text: String, iconRes: Int = 0, onClick: (View) -> Unit): View =
        GlassPanel(this, source, -1f, Glass.CONTROL).apply {
            addView(label(text, this@Ui.text, iconRes), FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
            contentDescription = text
            isClickable = true
            isFocusable = true
            GlassDrawable.makePressable(this)
            setOnClickListener(onClick)
        }

    /** A plain text button (accent text, no fill), as One UI's dialogs and cards have. */
    fun link(label: String, onClick: (View) -> Unit): TextView = text(14f, accent, semibold).apply {
        text = label
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(8), dp(12), dp(8))
        pressable(this, null, 16f)
        setOnClickListener(onClick)
    }

    /** A check in a circle: outlined when not done, filled with the accent when done. */
    fun checkCircle(done: Boolean, sizeDp: Int = 40): ImageView = ImageView(context).apply {
        setImageResource(R.drawable.tracker_check)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = dp(sizeDp / 5)
        setPadding(pad, pad, pad, pad)
        setDone(this, done)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        isClickable = true
        isFocusable = true
    }

    fun setDone(view: ImageView, done: Boolean) {
        view.imageTintList = ColorStateList.valueOf(if (done) onAccent else secondary)
        val circle = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (done) setColor(accent) else {
                setColor(Color.TRANSPARENT)
                setStroke(dp(2), tertiary)
            }
        }
        view.background = RippleDrawable(ColorStateList.valueOf(ripple), circle, null)
    }

    /** A thin progress bar (watched episodes). */
    @JvmOverloads
    fun progress(fraction: Float, onPicture: Boolean = false): ProgressLine = ProgressLine(this, onPicture).apply { value = fraction }

    /** A small rounded label ("On hold", "Anime", "In library"). */
    fun badge(label: String, color: Int = accent, fill: Int = accentSoft): TextView = text(11f, color, semibold).apply {
        text = label
        setPadding(dp(8), dp(4), dp(8), dp(4))
        background = rounded(fill, 11f)
    }

    companion object {
        /** One UI's easing. */
        @JvmField
        val EASE = PathInterpolator(0.22f, 0.25f, 0f, 1f)
    }
}

/** A rounded card whose edge catches the light: along the top left, and again at the bottom right. */
class Surface(ui: Ui, private val color: Int, private val radius: Float, light: Float = 1f) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@Surface.color }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = maxOf(1f, ui.density * 0.9f)
    }
    private val rect = RectF()
    private val colors = if (ui.night) {
        intArrayOf(white(0x59 * light), white(0x14 * light), white(0x0A * light), white(0x38 * light))
    } else {
        intArrayOf(Color.WHITE, white(153f), 0x0F000000, 0x1F000000)
    }

    private fun white(alpha: Float) = (alpha.toInt().coerceIn(0, 255) shl 24) or 0xFFFFFF

    override fun onBoundsChange(bounds: Rect) {
        val half = rim.strokeWidth / 2
        rect.set(bounds.left + half, bounds.top + half, bounds.right - half, bounds.bottom - half)
        // (the light falls from the top left, at a steady angle whatever the shape)
        val reach = minOf(bounds.width(), bounds.height()).toFloat()
        rim.shader = LinearGradient(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.top + maxOf(reach, bounds.height().toFloat()),
            colors, floatArrayOf(0f, 0.3f, 0.7f, 1f), Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        val r = minOf(radius, rect.width() / 2, rect.height() / 2)
        canvas.drawRoundRect(rect, r, r, fill)
        canvas.drawRoundRect(rect, r, r, rim)
    }

    override fun getOutline(outline: Outline) = outline.setRoundRect(bounds, minOf(radius, bounds.width() / 2f, bounds.height() / 2f))

    override fun setAlpha(alpha: Int) {
        fill.alpha = Color.alpha(color) * alpha / 255
        rim.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(filter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** A thin rounded progress bar. */
class ProgressLine(ui: Ui, onPicture: Boolean) : View(ui.context) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (ui.night || onPicture) 0x40FFFFFF else 0x26000000 }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (onPicture) ui.accentOnPicture else ui.accent }
    var value = 0f
        set(v) {
            field = v
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        canvas.drawRoundRect(0f, 0f, width.toFloat(), h, h / 2, h / 2, track)
        val w = width * value.coerceIn(0f, 1f)
        if (w > 0) canvas.drawRoundRect(0f, 0f, maxOf(w, h), h, h / 2, h / 2, bar)
    }
}

/** Tabs in a row, to go in a capsule of glass: the chosen one on a lighter drop, which slides to it. */
class Segments(private val ui: Ui, labels: List<String>, selected: Int, private val onSelect: (Int) -> Unit) : FrameLayout(ui.context) {

    private val row = LinearLayout(context)
    private val pill = View(context)
    private val items = ArrayList<TextView>()
    // (five tabs on a phone: smaller, so none is cut off)
    private val tight = labels.size > 4 && context.resources.configuration.screenWidthDp < 520
    var selected = selected
        private set

    init {
        setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
        pill.background = ui.drop(19f)
        addView(pill, LayoutParams(0, LayoutParams.MATCH_PARENT))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        labels.forEachIndexed { i, label ->
            val item = ui.text(if (tight) 12f else 14f, ui.onGlass, ui.semibold).apply {
                text = label
                gravity = Gravity.CENTER
                val side = ui.dp(if (tight) 2 else 10)
                setPadding(side, 0, side, 0)
                isClickable = true
                isFocusable = true
                setOnClickListener { select(i, true) }
            }
            items += item
            row.addView(item, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }
        style()
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placePill(false) }
    }

    fun select(index: Int, user: Boolean) {
        if (index == selected) return
        selected = index
        style()
        placePill(true)
        if (user) onSelect(index)
    }

    private fun style() {
        items.forEachIndexed { i, item -> item.setTextColor(if (i == selected) (if (ui.look == Look.SAND) ui.accent else ui.text) else ui.onGlass) }
    }

    private fun placePill(animate: Boolean) {
        val item = items.getOrNull(selected) ?: return
        if (item.width == 0) return
        val params = pill.layoutParams
        if (params.width != item.width) {
            params.width = item.width
            pill.layoutParams = params
        }
        val x = item.left.toFloat()
        if (animate) pill.animate().translationX(x).setDuration(260).setInterpolator(Ui.EASE).start() else pill.translationX = x
    }
}

/** A frame as wide as it's given, and as tall as its [ratio] (width / height) makes it, or as [fixedHeight] says. */
class AspectFrame(context: Context, private val ratio: Float) : FrameLayout(context) {
    /** (columns a pixel apart in width still line up) */
    var fixedHeight = 0
        set(value) {
            if (value != field) {
                field = value
                requestLayout()
            }
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = if (fixedHeight > 0) fixedHeight else (width / ratio).toInt()
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }
}

/** Animates a number (a fade) on the view's frames. */
fun animateValue(from: Float, to: Float, duration: Long, update: (Float) -> Unit): ValueAnimator =
    ValueAnimator.ofFloat(from, to).apply {
        this.duration = duration
        interpolator = Ui.EASE
        addUpdateListener { update(it.animatedValue as Float) }
        start()
    }
