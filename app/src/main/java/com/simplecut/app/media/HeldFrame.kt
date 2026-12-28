package com.simplecut.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.simplecut.core.Clip
import com.simplecut.core.Render
import kotlin.math.max
import kotlin.math.min

/**
 * The last picture of [clip] as it appears on a canvas of the given size, for a dissolve into the
 * next clip. Blocking: call off the main thread. Null if the frame cannot be read.
 */
fun heldFrame(context: Context, clip: Clip, width: Int, height: Int): Bitmap? = runCatching {
    val retriever = MediaMetadataRetriever()
    val frame = try {
        retriever.setDataSource(context, Uri.parse(clip.uri))
        retriever.getFrameAtTime(max(0, clip.trimEndMs - 50) * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
    } finally {
        retriever.release()
    } ?: return null

    val turned = clip.rotation % 180 != 0
    val w = (if (turned) frame.height else frame.width).toFloat()
    val h = (if (turned) frame.width else frame.height).toFloat()
    // The zoom crop keeps the middle 1/zoom of the picture, which then fits or fills the canvas.
    val cropW = w / clip.zoom
    val cropH = h / clip.zoom
    val scale = if (clip.fill) max(width / cropW, height / cropH) else min(width / cropW, height / cropH)
    val place = Matrix().apply {
        postTranslate(-frame.width / 2f, -frame.height / 2f)
        postRotate(clip.rotation.toFloat())
        if (clip.flip) postScale(-1f, 1f)
        postScale(scale, scale)
        postTranslate(width / 2f, height / 2f)
    }
    val m = Render.colorMatrix(clip.adjust, clip.filter) // column-major 4x4
    val filter = ColorMatrix(
        floatArrayOf(
            m[0], m[4], m[8], 0f, m[12] * 255,
            m[1], m[5], m[9], 0f, m[13] * 255,
            m[2], m[6], m[10], 0f, m[14] * 255,
            0f, 0f, 0f, 1f, 0f,
        )
    )
    val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(filter) }
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(Color.BLACK)
    canvas.clipRect(
        (width - cropW * scale) / 2, (height - cropH * scale) / 2,
        (width + cropW * scale) / 2, (height + cropH * scale) / 2,
    )
    canvas.drawBitmap(frame, place, paint)
    out
}.getOrNull()
