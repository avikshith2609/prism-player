package com.brouken.player.tracker

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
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
import android.view.ViewTreeObserver
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.brouken.player.R

/**
 * The tracker's look, after Samsung's One UI: a light grey page (black at night) with white (near-black)
 * rounded cards, large titles, Samsung's blue, the device's own font (One UI Sans on a Galaxy) — and, kept
 * from the player, glass where things float over the page (the bars).
 */
class Ui(val context: Context) {

    val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val density = context.resources.displayMetrics.density

    val page = if (night) 0xFF000000.toInt() else 0xFFF2F2F2.toInt()
    val card = if (night) 0xFF171717.toInt() else 0xFFFCFCFC.toInt()
    val raised = if (night) 0xFF242424.toInt() else 0xFFE9E9EB.toInt()
    val text = if (night) 0xFFFAFAFA.toInt() else 0xFF000000.toInt()
    val secondary = if (night) 0xFF9B9B9B.toInt() else 0xFF737373.toInt()
    val tertiary = if (night) 0xFF616161.toInt() else 0xFFA8A8A8.toInt()
    val divider = if (night) 0xFF2A2A2A.toInt() else 0xFFE3E3E3.toInt()
    val accent = if (night) 0xFF5A9CFF.toInt() else 0xFF2F72F0.toInt()
    val onAccent = 0xFFFFFFFF.toInt()
    val accentSoft = if (night) 0xFF1B2B45.toInt() else 0xFFDCE8FD.toInt()
    val ripple = if (night) 0x33FFFFFF else 0x1F000000
    val good = if (night) 0xFF4CC38A.toInt() else 0xFF1E9E5E.toInt()
    val warn = if (night) 0xFFFFB74D.toInt() else 0xFFE08A00.toInt()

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

    /** A card's background as a row of a group: rounded at the top for the first, at the bottom for the last. */
    fun groupRow(first: Boolean, last: Boolean, radiusDp: Float = 22f): GradientDrawable = GradientDrawable().apply {
        setColor(card)
        val r = radiusDp * density
        val top = if (first) r else 0f
        val bottom = if (last) r else 0f
        cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
    }

    fun pressable(view: View, background: Drawable?, radiusDp: Float = 22f) {
        val mask = rounded(Color.WHITE, radiusDp)
        view.background = RippleDrawable(ColorStateList.valueOf(ripple), background, if (background == null) mask else null)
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

    /** A round button with an icon (the toolbar's). */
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
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
    }

    /** One UI's buttons: a pill, filled for the main action, tinted for the others. */
    fun button(label: String, filled: Boolean, iconRes: Int = 0, onClick: (View) -> Unit): TextView = text(15f,
        if (filled) onAccent else accent, semibold).apply {
        text = label
        gravity = Gravity.CENTER
        minHeight = dp(44)
        setPadding(dp(20), dp(10), dp(20), dp(10))
        pressable(this, rounded(if (filled) accent else accentSoft, 22f))
        if (iconRes != 0) {
            val d = context.getDrawable(iconRes)!!.mutate()
            d.setTint(if (filled) onAccent else accent)
            d.setBounds(0, 0, dp(20), dp(20))
            setCompoundDrawablesRelative(d, null, null, null)
            compoundDrawablePadding = dp(8)
        }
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

    /** One UI's tabs: a row of labels in a rounded track, the chosen one on a lighter pill. */
    fun segments(labels: List<String>, selected: Int, onSelect: (Int) -> Unit): Segments = Segments(this, labels, selected, onSelect)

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
    fun progress(fraction: Float): ProgressLine = ProgressLine(this).apply { value = fraction }

    /** A small rounded label ("On hold", "Anime", "In library"). */
    fun badge(label: String, color: Int = accent, fill: Int = accentSoft): TextView = text(11f, color, semibold).apply {
        text = label
        setPadding(dp(8), dp(3), dp(8), dp(3))
        background = rounded(fill, 10f)
    }

    companion object {
        /** One UI's easing. */
        val EASE = PathInterpolator(0.22f, 0.25f, 0f, 1f)
    }
}

/** A thin rounded progress bar. */
class ProgressLine(private val ui: Ui) : View(ui.context) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ui.divider }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ui.accent }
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

/** One UI's sub-tabs. */
class Segments(private val ui: Ui, labels: List<String>, selected: Int, private val onSelect: (Int) -> Unit) : FrameLayout(ui.context) {

    private val row = LinearLayout(context)
    private val pill = View(context)
    private val items = ArrayList<TextView>()
    // (five tabs on a phone: smaller, so none is cut off)
    private val tight = labels.size > 4 && context.resources.configuration.screenWidthDp < 520
    var selected = selected
        private set

    init {
        background = ui.rounded(ui.raised, 20f)
        setPadding(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3))
        pill.background = ui.rounded(if (ui.night) 0xFF3A3A3A.toInt() else 0xFFFFFFFF.toInt(), 17f)
        addView(pill, LayoutParams(0, LayoutParams.MATCH_PARENT))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        labels.forEachIndexed { i, label ->
            val item = ui.text(if (tight) 12f else 14f, ui.secondary, ui.semibold).apply {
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
        items.forEachIndexed { i, item -> item.setTextColor(if (i == selected) ui.text else ui.secondary) }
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

/**
 * Glass over the page: what scrolls under it, blurred (Android 12 and later), under a tint and a rim of light.
 * It draws [source] (a sibling under it) into its own picture each frame, so it follows the scrolling.
 */
class GlassPanel(
    private val ui: Ui,
    private val source: View,
    private val radiusDp: Float,
    /** Rounded at the top corners too (a floating bar), or only at the bottom (the top bar). */
    private val floating: Boolean,
) : FrameLayout(ui.context) {

    private val node: RenderNode? = if (Build.VERSION.SDK_INT >= 31) RenderNode("glass") else null
    private val path = Path()
    private val rect = RectF()
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val line = Paint().apply { color = ui.divider }
    private val mine = IntArray(2)
    private val theirs = IntArray(2)
    private var blurSet = false

    /** How much of the glass shows (the top bar's fades in as the page scrolls under it). */
    var glass = 1f
        set(value) {
            val v = value.coerceIn(0f, 1f)
            if (v != field) {
                field = v
                invalidate()
            }
        }

    /** How far down the glass reaches (the top bar's grows to take in the tabs as they stick). */
    var glassBottom = -1
        set(value) {
            if (value != field) {
                field = value
                updatePath()
                invalidate()
            }
        }

    private val recorder = ViewTreeObserver.OnPreDrawListener {
        record()
        true
    }

    init {
        setWillNotDraw(false)
        rim.strokeWidth = maxOf(1f, ui.density * 0.8f)
        if (floating) {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, radiusDp * ui.density)
            }
            elevation = if (ui.night) 0f else ui.dp(6).toFloat()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(recorder)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(recorder)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updatePath()
        val top = if (ui.night) 0x2EFFFFFF else 0xB3FFFFFF.toInt()
        val bottom = if (ui.night) 0x0DFFFFFF else 0x40FFFFFF
        rim.shader = LinearGradient(0f, 0f, w * 0.3f, h.toFloat(), top, bottom, Shader.TileMode.CLAMP)
    }

    private fun bottom() = if (glassBottom in 0..height) glassBottom else height

    private fun updatePath() {
        val r = radiusDp * ui.density
        val half = rim.strokeWidth / 2
        rect.set(half, half, width - half, bottom() - half)
        path.reset()
        if (floating) {
            path.addRoundRect(rect, r, r, Path.Direction.CW)
        } else {
            path.addRect(0f, 0f, width.toFloat(), bottom().toFloat(), Path.Direction.CW)
        }
    }

    private fun record() {
        val node = node ?: return
        if (width == 0 || height == 0 || source.width == 0 || glass <= 0f || !isShown) return
        if (!blurSet) {
            val radius = ui.dp(28).toFloat()
            node.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
            blurSet = true
        }
        node.setPosition(0, 0, width, height)
        getLocationInWindow(mine)
        source.getLocationInWindow(theirs)
        val canvas = node.beginRecording(width, height)
        try {
            canvas.drawColor(ui.page)
            canvas.translate((theirs[0] - mine[0]).toFloat(), (theirs[1] - mine[1]).toFloat())
            // (a view's own scrolling is applied by whoever draws it: here, that's this)
            canvas.translate(-source.scrollX.toFloat(), -source.scrollY.toFloat())
            source.draw(canvas)
        } finally {
            node.endRecording()
        }
    }

    override fun draw(canvas: Canvas) {
        if (glass > 0f) {
            val bottom = bottom()
            canvas.save()
            canvas.clipPath(path)
            val node = node
            val blurred = node != null && canvas.isHardwareAccelerated
            if (blurred) {
                if (!node!!.hasDisplayList()) record()
                if (node.hasDisplayList()) {
                    node.alpha = glass
                    canvas.drawRenderNode(node)
                }
            }
            tint.color = if (blurred) {
                if (ui.night) 0x8C101010.toInt() else 0xA6F7F7F7.toInt()
            } else {
                if (ui.night) 0xF0141414.toInt() else 0xF2F7F7F7.toInt()
            }
            tint.alpha = (Color.alpha(tint.color) * glass).toInt()
            canvas.drawRect(0f, 0f, width.toFloat(), bottom.toFloat(), tint)
            canvas.restore()
            if (floating) {
                rim.alpha = (255 * glass).toInt()
                canvas.drawPath(path, rim)
            } else {
                line.alpha = (255 * glass).toInt()
                canvas.drawRect(0f, bottom - rim.strokeWidth, width.toFloat(), bottom.toFloat(), line)
            }
        }
        super.draw(canvas)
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
