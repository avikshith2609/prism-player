package com.brouken.player.tracker

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.ImageView
import com.brouken.player.info.TitleLookup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * Posters, backdrops and stills for the tracker's lists: downloaded once (kept on the device a month, with the
 * player's artwork), decoded at the size they're shown, and kept in memory while the app runs.
 */
object Posters {

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 6).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = Dispatchers.IO.limitedParallelism(6)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * Shows the picture at [path] (a TMDB path or an address) in [view], [widthPx] wide; [placeholder] until
     * then (and if there's none). A view reused for another picture stops waiting for the last one. [onPicture]
     * gets the picture as it's shown (null while there's none).
     */
    fun load(view: ImageView, path: String?, size: String, widthPx: Int, placeholder: Int, onPicture: ((Bitmap?) -> Unit)? = null) {
        (view.getTag(TAG) as? Job)?.cancel()
        val url = TrackerOnline.image(path, size)
        view.setTag(TAG_URL, url)
        if (url == null) {
            view.setImageDrawable(null)
            view.setBackgroundColor(placeholder)
            onPicture?.invoke(null)
            return
        }
        val key = "$widthPx|$url"
        cache.get(key)?.let {
            view.setImageBitmap(it)
            onPicture?.invoke(it)
            return
        }
        onPicture?.invoke(null)
        view.setImageDrawable(null)
        view.setBackgroundColor(placeholder)
        view.setTag(TAG, scope.launch {
            val bitmap = try {
                withContext(io) { download(url, widthPx) }
            } catch (_: Exception) {
                null
            }
            if (bitmap != null) {
                cache.put(key, bitmap)
                if (view.getTag(TAG_URL) == url) {
                    view.setImageBitmap(bitmap)
                    onPicture?.invoke(bitmap)
                    view.alpha = 0f
                    view.animate().alpha(1f).setDuration(180).start()
                }
            }
        })
    }

    /** The picture alone, for a view that draws it itself. Not called when there's none. */
    fun fetch(path: String?, size: String, widthPx: Int, onPicture: (Bitmap) -> Unit) {
        val url = TrackerOnline.image(path, size) ?: return
        val key = "$widthPx|$url"
        cache.get(key)?.let {
            onPicture(it)
            return
        }
        scope.launch {
            val bitmap = try {
                withContext(io) { download(url, widthPx) }
            } catch (_: Exception) {
                null
            } ?: return@launch
            cache.put(key, bitmap)
            onPicture(bitmap)
        }
    }

    private fun download(url: String, widthPx: Int): Bitmap? {
        val bytes = TitleLookup.client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) return null
            response.body.bytes()
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= widthPx) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private val TAG = com.brouken.player.R.id.tracker_image_job
    private val TAG_URL = com.brouken.player.R.id.tracker_image_url
}
