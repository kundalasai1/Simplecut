package com.simplecut.app.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import com.simplecut.core.ProjectStore
import java.io.File

fun projectStore(context: Context) = ProjectStore(File(context.filesDir, "projects"))

data class MediaInfo(val uri: String, val name: String, val durationMs: Long)

object Media {
    private val thumbs = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** Returns null if the file cannot be read or has no duration. Blocking: call off the main thread. */
    fun read(context: Context, uri: Uri, needVideo: Boolean): MediaInfo? = runCatching {
        // Keeps access after a restart. Some providers do not offer it.
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            if (needVideo && r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == null) return null
            val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return null
            if (ms < 100) return null
            MediaInfo(uri.toString(), displayName(context, uri), ms)
        } finally {
            r.release()
        }
    }.getOrNull()

    private fun displayName(context: Context, uri: Uri): String =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: uri.lastPathSegment ?: "Media"

    fun canOpen(context: Context, uri: String): Boolean = runCatching {
        context.contentResolver.openFileDescriptor(Uri.parse(uri), "r")!!.close()
    }.isSuccess

    fun thumbnail(context: Context, uri: String, atMs: Long): Bitmap? {
        val key = "$uri@$atMs"
        thumbs.get(key)?.let { return it }
        return runCatching {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(context, Uri.parse(uri))
                r.getScaledFrameAtTime(atMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 240, 240)
            } finally {
                r.release()
            }
        }.getOrNull()?.also { thumbs.put(key, it) }
    }
}
