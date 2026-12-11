package com.honeytranslate.app.past

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.Uri
import android.util.Base64
import com.honeytranslate.core.ScreenshotImage
import java.io.ByteArrayOutputStream

/**
 * Turns chat screenshots into small JPEGs for one request, in memory only: nothing is
 * written to storage. A long scrolling screenshot is cut into overlapping pieces so the
 * text stays readable; the server reads overlaps once.
 */
object ScreenshotReader {
    const val MAX_IMAGES = 8
    private const val WIDTH = 1080
    /** A piece is at most this many times as tall as it is wide. */
    private const val TALL = 1.8f
    private const val OVERLAP = 80

    fun read(context: Context, uris: List<Uri>): List<ScreenshotImage> {
        val pieces = mutableListOf<ScreenshotImage>()
        for (uri in uris.take(MAX_IMAGES)) {
            val bitmap = decode(context, uri) ?: continue
            try {
                pieces += cut(bitmap).map { encode(it) }
            } finally {
                bitmap.recycle()
            }
        }
        // The newest messages are at the end: keep those if there are too many pieces.
        return pieces.takeLast(MAX_IMAGES)
    }

    private fun decode(context: Context, uri: Uri): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= WIDTH) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        if (raw.width <= WIDTH) raw
        else Bitmap.createScaledBitmap(raw, WIDTH, (raw.height.toLong() * WIDTH / raw.width).toInt(), true).also { if (it !== raw) raw.recycle() }
    }.getOrNull()

    private fun cut(b: Bitmap): List<Bitmap> {
        val pieceHeight = (b.width * TALL).toInt()
        if (b.height <= pieceHeight) return listOf(b.copy(Bitmap.Config.ARGB_8888, false))
        val out = mutableListOf<Bitmap>()
        var top = 0
        while (top < b.height && out.size < MAX_IMAGES) {
            val bottom = minOf(top + pieceHeight, b.height)
            val r = Rect(0, top, b.width, bottom)
            out += Bitmap.createBitmap(b, r.left, r.top, r.width(), r.height())
            if (bottom == b.height) break
            top = bottom - OVERLAP
        }
        return out
    }

    private fun encode(b: Bitmap): ScreenshotImage {
        val bytes = ByteArrayOutputStream().use { out ->
            b.compress(Bitmap.CompressFormat.JPEG, 82, out)
            out.toByteArray()
        }
        b.recycle()
        return ScreenshotImage("image/jpeg", Base64.encodeToString(bytes, Base64.NO_WRAP))
    }
}
