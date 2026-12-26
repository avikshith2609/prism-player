package com.brouken.player.tracker

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.annotation.RequiresApi
import com.brouken.player.LiquidGlassDrawable
import com.brouken.player.R

/** How thick a piece of glass is: how much it blurs, its body's color over what's under it, how much it dims that. */
enum class Glass(val blurDp: Float, private val nightTint: Long, private val dayTint: Long, private val nightDim: Float) {
    /** The bars: text and icons over anything. */
    BAR(9f, 0x73404044, 0x94FFFFFF, 0.24f),
    /** Buttons: clearer. */
    CONTROL(5f, 0x6138383C, 0x80FFFFFF, 0.18f),
    /** Menus: a list of text. */
    MENU(20f, 0xA6303034, 0xC7FCFCFC, 0.12f);

    fun tint(ui: Ui): Int {
        val base = (if (ui.night) nightTint else dayTint).toInt()
        // (Sand's glass is a little warm)
        if (ui.look != Look.SAND) return base
        val r = Color.red(base)
        return if (ui.night) Color.argb(Color.alpha(base), r + 4, r - 1, r - 9) else Color.argb(Color.alpha(base), r, r - 4, r - 12)
    }

    fun dim(ui: Ui) = if (ui.night) nightDim else 0f
}

/**
 * Liquid glass over the page: what scrolls under it, blurred a little and bent at the edges as by a thick lens
 * (the player's own shader; Android 13 and later), with a rim of light. On Android 12 it's blurred, not bent;
 * before that, a plain tint. It draws [source] (a view under it, not one it's in) into its own picture each
 * frame, so it follows the scrolling. A radius below 0: a capsule.
 */
open class GlassPanel(protected val ui: Ui, private val source: View, private val radiusDp: Float, private val glass: Glass) :
    FrameLayout(ui.context) {

    private val node: RenderNode? = if (Build.VERSION.SDK_INT >= 31) RenderNode("glass") else null
    private var lens: Any? = null
    private val path = Path()
    private val rect = RectF()
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = maxOf(1f, ui.density * 0.8f)
    }
    private val mine = IntArray(2)
    private val theirs = IntArray(2)
    private val blur = glass.blurDp * ui.density
    private val margin = Math.ceil(blur * 2.0).toInt() + 2
    private var effectWidth = 0
    private var effectHeight = 0

    private val recorder = ViewTreeObserver.OnPreDrawListener {
        record()
        true
    }

    init {
        setWillNotDraw(false)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius())
        }
        elevation = if (ui.night || glass == Glass.CONTROL) 0f else ui.dp(4).toFloat()
    }

    private fun radius(): Float {
        val most = minOf(width, height) / 2f
        return if (radiusDp < 0) most else minOf(radiusDp * ui.density, most)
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
        val half = rim.strokeWidth / 2
        rect.set(half, half, w - half, h - half)
        path.reset()
        path.addRoundRect(rect, radius(), radius(), Path.Direction.CW)
        val top = if (ui.night) 0x66FFFFFF else 0xE6FFFFFF.toInt()
        val middle = if (ui.night) 0x14FFFFFF else 0x59FFFFFF
        val bottom = if (ui.night) 0x3DFFFFFF else 0x1F000000
        rim.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), intArrayOf(top, middle, middle, bottom),
            floatArrayOf(0f, 0.3f, 0.7f, 1f), Shader.TileMode.CLAMP)
        invalidateOutline()
    }

    private fun bends() = Build.VERSION.SDK_INT >= 33 && !broken

    @RequiresApi(31)
    private fun updateEffect(node: RenderNode) {
        if (effectWidth == width && effectHeight == height) return
        effectWidth = width
        effectHeight = height
        val blurred = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
        var effect = blurred
        if (Build.VERSION.SDK_INT >= 33 && !broken) {
            try {
                effect = RenderEffect.createChainEffect(lensEffect(), blurred)
            } catch (_: Throwable) {
                // (a driver that can't run the shader: blurred only)
                broken = true
            }
        }
        node.setRenderEffect(effect)
    }

    @RequiresApi(33)
    private fun lensEffect(): RenderEffect {
        val shader = lens as RuntimeShader? ?: RuntimeShader(LiquidGlassDrawable.LENS_AGSL).also { lens = it }
        val density = ui.density
        val least = minOf(width, height).toFloat()
        val color = glass.tint(ui)
        shader.setFloatUniform("margin", margin.toFloat())
        shader.setFloatUniform("viewSize", width.toFloat(), height.toFloat())
        shader.setFloatUniform("radius", radius())
        shader.setFloatUniform("bevel", (least * 0.3f).coerceIn(2f, 16f * density))
        shader.setFloatUniform("refractPx", minOf(44f * density, 0.65f * least * minOf(1f, least / (110f * density))))
        shader.setFloatUniform("falloff", 2f)
        shader.setFloatUniform("sampleHi", width + 2 * margin - 0.5f, height + 2 * margin - 0.5f)
        shader.setFloatUniform("dispersion", 0.12f)
        shader.setFloatUniform("lightDir", 0.866f, 0.5f)
        shader.setFloatUniform("specStrength", if (ui.night) 1.1f else 0.9f)
        shader.setFloatUniform("rimBandMax", (least * 0.05f).coerceIn(2f, maxOf(2f, 2.5f * density)))
        shader.setFloatUniform("tintColor", Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f, Color.alpha(color) / 255f)
        shader.setFloatUniform("dimAmount", glass.dim(ui))
        shader.setFloatUniform("satFactor", 1.4f)
        shader.setFloatUniform("press", 0f)
        return RenderEffect.createRuntimeShaderEffect(shader, "content")
    }

    private fun record() {
        if (Build.VERSION.SDK_INT < 31) return
        val node = node ?: return
        if (width == 0 || height == 0 || source.width == 0 || alpha <= 0f || !isShown) return
        updateEffect(node)
        node.setPosition(0, 0, width + 2 * margin, height + 2 * margin)
        getLocationInWindow(mine)
        source.getLocationInWindow(theirs)
        val canvas = node.beginRecording(width + 2 * margin, height + 2 * margin)
        try {
            canvas.drawColor(ui.page)
            canvas.translate((theirs[0] - mine[0] + margin).toFloat(), (theirs[1] - mine[1] + margin).toFloat())
            // (a view's own scrolling is applied by whoever draws it: here, that's this)
            canvas.translate(-source.scrollX.toFloat(), -source.scrollY.toFloat())
            source.draw(canvas)
        } finally {
            node.endRecording()
        }
    }

    override fun draw(canvas: Canvas) {
        val node = node
        val live = Build.VERSION.SDK_INT >= 31 && node != null && canvas.isHardwareAccelerated
        if (live && !node!!.hasDisplayList()) record()
        if (live && node!!.hasDisplayList()) {
            canvas.save()
            if (!bends()) canvas.clipPath(path)
            canvas.translate(-margin.toFloat(), -margin.toFloat())
            canvas.drawRenderNode(node)
            canvas.restore()
            if (!bends()) {
                tint.color = glass.tint(ui)
                canvas.drawPath(path, tint)
            }
        } else {
            tint.color = if (ui.night) 0xF2242426.toInt() else 0xF7F7F7F7.toInt()
            canvas.drawPath(path, tint)
        }
        canvas.drawPath(path, rim)
        super.draw(canvas)
    }

    companion object {
        @Volatile
        private var broken = false
    }
}

/**
 * Frosted glass over the lower part of a picture (a tile's caption): the picture there, blurred once when it
 * comes in rather than on every frame, as a page has dozens of these.
 */
class Frost(private val ui: Ui, private val radiusDp: Float) : android.graphics.drawable.Drawable() {
    private var small: Bitmap? = null
    private var frameWidth = 1
    private var frameHeight = 1
    private val from = Rect()
    private val rect = RectF()
    private val path = Path()
    private val picture = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = maxOf(1f, ui.density * 0.8f)
    }

    /** The tile's picture (null: none yet), shown filling a [width] × [height] tile whose bottom this is over. */
    fun picture(bitmap: Bitmap?, width: Int, height: Int) {
        frameWidth = maxOf(1, width)
        frameHeight = maxOf(1, height)
        small = bitmap?.let { shrink(it, frameWidth.toFloat() / frameHeight) }
        place()
        invalidateSelf()
    }

    private var left = 0
    private var top = 0

    /** Where this is in the tile. */
    fun at(left: Int, top: Int) {
        this.left = left
        this.top = top
        place()
    }

    private fun place() {
        val s = small ?: return
        val x = s.width / frameWidth.toFloat()
        val y = s.height / frameHeight.toFloat()
        from.set((left * x).toInt(), (top * y).toInt(), ((left + bounds.width()) * x).toInt().coerceAtMost(s.width),
            ((top + bounds.height()) * y).toInt().coerceAtMost(s.height))
        if (from.isEmpty) from.set(0, 0, s.width, s.height)
    }

    override fun onBoundsChange(bounds: Rect) {
        val half = rim.strokeWidth / 2
        rect.set(bounds.left + half, bounds.top + half, bounds.right - half, bounds.bottom - half)
        path.reset()
        val r = radiusDp * ui.density
        path.addRoundRect(rect, r, r, Path.Direction.CW)
        rim.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(0x80FFFFFF.toInt(), 0x1FFFFFFF, 0x14FFFFFF, 0x4DFFFFFF), floatArrayOf(0f, 0.3f, 0.7f, 1f), Shader.TileMode.CLAMP)
        place()
    }

    override fun draw(canvas: Canvas) {
        val s = small
        if (s != null) {
            canvas.save()
            canvas.clipPath(path)
            canvas.drawBitmap(s, from, rect, picture)
            canvas.restore()
            // (white text over it, by day too)
            body.color = 0x80141416.toInt()
        } else {
            body.color = 0xE62A2A2C.toInt()
        }
        canvas.drawPath(path, body)
        canvas.drawPath(path, rim)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(filter: android.graphics.ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT

    companion object {
        private const val WIDTH = 48

        /** The picture as the tile crops it, tiny and blurred. */
        fun shrink(bitmap: Bitmap, ratio: Float): Bitmap {
            val height = maxOf(2, Math.round(WIDTH / ratio))
            val crop = Rect(0, 0, bitmap.width, bitmap.height)
            if (bitmap.width > bitmap.height * ratio) {
                val w = (bitmap.height * ratio).toInt()
                crop.left = (bitmap.width - w) / 2
                crop.right = crop.left + w
            } else {
                val h = (bitmap.width / ratio).toInt()
                crop.top = (bitmap.height - h) / 2
                crop.bottom = crop.top + h
            }
            // (in two steps, so every part of the picture counts)
            val middle = Bitmap.createBitmap(WIDTH * 4, height * 4, Bitmap.Config.ARGB_8888)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            Canvas(middle).drawBitmap(bitmap, crop, Rect(0, 0, middle.width, middle.height), paint)
            val small = Bitmap.createScaledBitmap(middle, WIDTH, height, true)
            middle.recycle()
            val pixels = IntArray(WIDTH * height)
            small.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, height)
            repeat(2) { box(pixels, WIDTH, height, 2) }
            return Bitmap.createBitmap(pixels, WIDTH, height, Bitmap.Config.ARGB_8888)
        }

        private fun box(p: IntArray, w: Int, h: Int, radius: Int) {
            val out = IntArray(p.size)
            fun pass(length: Int, count: Int, index: (Int, Int) -> Int, from: IntArray, to: IntArray) {
                for (line in 0 until count) for (i in 0 until length) {
                    var r = 0
                    var g = 0
                    var b = 0
                    for (k in -radius..radius) {
                        val c = from[index(line, (i + k).coerceIn(0, length - 1))]
                        r += c shr 16 and 255
                        g += c shr 8 and 255
                        b += c and 255
                    }
                    val n = 2 * radius + 1
                    to[index(line, i)] = (255 shl 24) or (r / n shl 16) or (g / n shl 8) or (b / n)
                }
            }
            pass(w, h, { line, i -> line * w + i }, p, out)
            pass(h, w, { line, i -> i * w + line }, out, p)
        }
    }
}

/** The bar at the bottom, the same on every page of the app. */
class NavBar(ui: Ui, source: View, private val onTab: OnTab) : GlassPanel(ui, source, 33f, Glass.BAR) {

    fun interface OnTab {
        fun open(index: Int)
    }

    private val items = ArrayList<LinearLayout>()

    init {
        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6))
        val tabs = listOf(
            R.drawable.tracker_tv to R.string.tracker_tab_shows,
            R.drawable.tracker_movie to R.string.tracker_tab_movies,
            R.drawable.tracker_calendar to R.string.tracker_tab_calendar,
            R.drawable.tracker_search to R.string.tracker_tab_search,
            R.drawable.tracker_folder to R.string.tracker_tab_files,
        )
        tabs.forEachIndexed { index, (icon, label) ->
            val item = LinearLayout(context)
            item.orientation = LinearLayout.VERTICAL
            item.gravity = Gravity.CENTER
            item.addView(ui.icon(icon, ui.onGlass, 24), LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)))
            val text = ui.text(11.5f, ui.onGlass, ui.medium)
            text.text = context.getString(label)
            text.gravity = Gravity.CENTER
            item.addView(text, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(3) })
            item.contentDescription = context.getString(label)
            item.setOnClickListener { onTab.open(index) }
            items += item
            row.addView(item, LinearLayout.LayoutParams(0, -1, 1f))
        }
        addView(row, LayoutParams(-1, -1))
    }

    fun select(chosen: Int) {
        items.forEachIndexed { index, item ->
            val on = index == chosen
            val color = if (on) ui.accent else ui.onGlass
            (item.getChildAt(0) as ImageView).imageTintList = android.content.res.ColorStateList.valueOf(color)
            (item.getChildAt(1) as android.widget.TextView).apply {
                setTextColor(color)
                typeface = if (on) ui.bold else ui.medium
            }
            item.isSelected = on
            ui.pressable(item, if (on) ui.drop(27f) else null, 27f)
        }
    }

    /** At the bottom of a page [pageWidth] wide, clear of the system's bars. */
    fun place(pageWidth: Int, left: Int, right: Int, bottom: Int) {
        val params = (layoutParams as? LayoutParams) ?: LayoutParams(-2, ui.dp(HEIGHT))
        params.width = minOf(pageWidth - ui.dp(32) - left - right, ui.dp(520))
        params.height = ui.dp(HEIGHT)
        params.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        params.bottomMargin = bottom + ui.dp(BELOW)
        layoutParams = params
    }

    companion object {
        const val HEIGHT = 66
        const val BELOW = 14

        /** How much of the page's bottom it takes. */
        @JvmStatic
        fun room(ui: Ui, bottom: Int) = bottom + ui.dp(HEIGHT + BELOW + 24)
    }
}

/** Back, for what opens over a page (a menu, a trailer), and for a page's own steps: the last opened closes first. */
class Backs(private val activity: Activity) {
    private val open = ArrayList<() -> Unit>()
    private var callback: Any? = null

    /** What Back does with nothing open (null: leaves the page). */
    var base: (() -> Unit)? = null
        set(value) {
            field = value
            update()
        }

    fun push(close: () -> Unit) {
        open += close
        update()
    }

    fun pop(close: () -> Unit) {
        open -= close
        update()
    }

    /** Whether there was something to do. */
    fun handle(): Boolean {
        val next = open.lastOrNull() ?: base ?: return false
        next()
        return true
    }

    @SuppressLint("NewApi")
    private fun update() {
        if (Build.VERSION.SDK_INT < 33) return
        val want = open.isNotEmpty() || base != null
        val current = callback as android.window.OnBackInvokedCallback?
        if (want && current == null) {
            val added = android.window.OnBackInvokedCallback { handle() }
            activity.onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, added)
            callback = added
        } else if (!want && current != null) {
            activity.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(current)
            callback = null
        }
    }
}

/** A menu of glass, opened from [anchor] over the page. */
class GlassMenu(private val ui: Ui, private val root: FrameLayout, private val source: View, private val backs: Backs) {

    class Item(val label: String, val icon: Int = 0, val swatch: Int = 0, val checked: Boolean = false, val action: () -> Unit)

    private val items = ArrayList<Item>()

    fun add(label: String, icon: Int = 0, swatch: Int = 0, checked: Boolean = false, action: () -> Unit) {
        items += Item(label, icon, swatch, checked, action)
    }

    fun show(anchor: View) {
        val shade = FrameLayout(ui.context)
        shade.isClickable = true
        shade.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        val panel = GlassPanel(ui, source, 26f, Glass.MENU)
        val column = LinearLayout(ui.context)
        column.orientation = LinearLayout.VERTICAL
        column.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6))
        panel.addView(column, FrameLayout.LayoutParams(-1, -2))
        var gone = false
        lateinit var close: () -> Unit
        close = {
            if (!gone) {
                gone = true
                backs.pop(close)
                panel.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).setDuration(130).withEndAction { root.removeView(shade) }.start()
            }
        }
        for (item in items) {
            val row = LinearLayout(ui.context)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.minimumHeight = ui.dp(48)
            row.setPadding(ui.dp(14), ui.dp(6), ui.dp(14), ui.dp(6))
            if (item.icon != 0) {
                row.addView(ui.icon(item.icon, ui.text, 22), LinearLayout.LayoutParams(ui.dp(22), ui.dp(22)).apply { marginEnd = ui.dp(14) })
            } else if (item.swatch != 0) {
                val dot = View(ui.context)
                dot.background = ui.surface(11f, item.swatch)
                row.addView(dot, LinearLayout.LayoutParams(ui.dp(22), ui.dp(22)).apply { marginEnd = ui.dp(14) })
            }
            val label = ui.text(15.5f, ui.text, if (item.checked) ui.semibold else ui.regular, 2)
            label.text = item.label
            row.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            if (item.checked) row.addView(ui.icon(R.drawable.tracker_check, ui.accent, 20), LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)))
            row.contentDescription = item.label
            ui.pressable(row, null, 20f)
            row.setOnClickListener {
                close()
                item.action()
            }
            column.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        val width = ui.dp(256)
        column.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        val height = column.measuredHeight
        val at = IntArray(2)
        val from = IntArray(2)
        anchor.getLocationInWindow(at)
        root.getLocationInWindow(from)
        val edge = ui.dp(12)
        val anchorLeft = at[0] - from[0]
        val anchorTop = at[1] - from[1]
        val alignRight = anchorLeft + anchor.width / 2 > root.width / 2
        val x = (if (alignRight) anchorLeft + anchor.width - width else anchorLeft).coerceIn(edge, maxOf(edge, root.width - width - edge))
        val below = anchorTop + anchor.height + ui.dp(6)
        // (a tall anchor, a poster: over it, rather than off the page)
        val y = (if (below + height > root.height - ui.dp(40)) anchorTop + anchor.height - height - ui.dp(6) else below)
            .coerceIn(ui.dp(24), maxOf(ui.dp(24), root.height - height - ui.dp(24)))
        shade.setOnClickListener { close() }
        root.addView(shade, FrameLayout.LayoutParams(-1, -1))
        shade.addView(panel, FrameLayout.LayoutParams(width, height).apply {
            leftMargin = x
            topMargin = y
        })
        backs.push(close)
        panel.pivotX = if (alignRight) width.toFloat() else 0f
        panel.pivotY = 0f
        panel.alpha = 0f
        panel.scaleX = 0.88f
        panel.scaleY = 0.88f
        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(Ui.EASE).start()
    }
}
