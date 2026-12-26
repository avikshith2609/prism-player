package com.brouken.player.tracker

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import com.brouken.player.R

/**
 * A trailer, played over the page in YouTube's own player. Nothing is laid over the player (YouTube asks for
 * that): its name, the way to YouTube's app and the close button are above it.
 */
@SuppressLint("SetJavaScriptEnabled")
class TrailerPanel(private val activity: Activity, ui: Ui, private val root: FrameLayout, source: View, private val backs: Backs,
                   video: TrackerOnline.Video, private val onClosed: () -> Unit) {

    private val shade = FrameLayout(activity)
    private var web: WebView? = null
    private var full: View? = null
    private var fullDone: WebChromeClient.CustomViewCallback? = null
    private var closed = false
    private val back: () -> Unit = { if (full != null) leaveFull() else close() }

    init {
        shade.setBackgroundColor(0xB3000000.toInt())
        shade.isClickable = true
        shade.setOnClickListener { close() }
        val panel = GlassPanel(ui, source, 26f, Glass.MENU)
        panel.isClickable = true
        val column = LinearLayout(activity)
        column.orientation = LinearLayout.VERTICAL
        column.setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(10))
        val top = LinearLayout(activity)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        val name = ui.text(15.5f, ui.text, ui.semibold)
        name.text = video.name
        top.addView(name, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(10); marginEnd = ui.dp(8) })
        val address = "https://www.youtube.com/watch?v=${video.key}"
        top.addView(ui.iconButton(R.drawable.tracker_open, activity.getString(R.string.tracker_open_youtube)) {
            openOutside(activity, address)
            close()
        })
        top.addView(ui.iconButton(R.drawable.tracker_close, activity.getString(R.string.tracker_close)) { close() })
        column.addView(top, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(6) })

        val width = minOf(root.width - ui.dp(24), ui.dp(960), ((root.height - ui.dp(160)) * 16 / 9).coerceAtLeast(ui.dp(280)))
        val inner = width - ui.dp(20)
        try {
            val view = WebView(activity)
            web = view
            view.setBackgroundColor(Color.BLACK)
            view.settings.javaScriptEnabled = true
            view.settings.domStorageEnabled = true
            view.settings.mediaPlaybackRequiresUserGesture = false
            view.webViewClient = object : WebViewClient() {
                /** A link in the player (its title, the logo): YouTube's app, not this little window. */
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame) return false
                    openOutside(activity, request.url.toString())
                    return true
                }
            }
            view.webChromeClient = object : WebChromeClient() {
                override fun onShowCustomView(view: View, callback: CustomViewCallback) = enterFull(view, callback)
                override fun onHideCustomView() = leaveFull()
            }
            // YouTube wants to know which app it's in: the page's address is the app's id (its rule for apps)
            val app = "https://${activity.packageName}"
            val html = """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
                <meta name="referrer" content="strict-origin-when-cross-origin">
                <style>html,body{margin:0;height:100%;background:#000;overflow:hidden}iframe{display:block;border:0;width:100%;height:100%}</style></head>
                <body><iframe src="https://www.youtube.com/embed/${video.key}?autoplay=1&playsinline=1&rel=0&origin=${Uri.encode(app)}"
                allow="autoplay; encrypted-media; fullscreen; picture-in-picture" allowfullscreen
                referrerpolicy="strict-origin-when-cross-origin"></iframe></body></html>"""
            view.loadDataWithBaseURL(app, html, "text/html", "utf-8", null)
            column.addView(view, LinearLayout.LayoutParams(inner, inner * 9 / 16))
        } catch (_: Exception) {
            // (no web view on this device: YouTube itself)
            openOutside(activity, address)
        }
        panel.addView(column, FrameLayout.LayoutParams(-1, -2))
        shade.addView(panel, FrameLayout.LayoutParams(width, -2, Gravity.CENTER))
        root.addView(shade, FrameLayout.LayoutParams(-1, -1))
        shade.alpha = 0f
        shade.animate().alpha(1f).setDuration(200).start()
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        backs.push(back)
        if (web == null) close()
    }

    private fun enterFull(view: View, callback: WebChromeClient.CustomViewCallback) {
        full = view
        fullDone = callback
        view.setBackgroundColor(Color.BLACK)
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
    }

    private fun leaveFull() {
        val view = full ?: return
        full = null
        root.removeView(view)
        fullDone?.onCustomViewHidden()
        fullDone = null
    }

    fun pause() {
        web?.onPause()
    }

    fun resume() {
        web?.onResume()
    }

    fun close() {
        if (closed) return
        closed = true
        leaveFull()
        backs.pop(back)
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root.removeView(shade)
        web?.let {
            (it.parent as? ViewGroup)?.removeView(it)
            it.stopLoading()
            it.destroy()
        }
        web = null
        onClosed()
    }

    companion object {
        fun openOutside(activity: Activity, address: String) {
            try {
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)))
            } catch (_: Exception) {
                Toast.makeText(activity, R.string.tracker_no_browser, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
