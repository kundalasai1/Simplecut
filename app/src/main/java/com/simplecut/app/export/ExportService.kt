@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.simplecut.app.export

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaCodecList
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import android.provider.MediaStore
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.simplecut.app.media.heldFrame
import com.simplecut.core.Transition
import com.simplecut.core.Project
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface ExportStatus {
    data object Idle : ExportStatus
    data class Running(val percent: Int) : ExportStatus
    data class Done(val message: String) : ExportStatus
    data class Failed(val message: String) : ExportStatus
}

fun encoderSupports(mime: String, width: Int, height: Int): Boolean =
    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
        info.isEncoder && info.supportedTypes.any { it.equals(mime, true) } &&
            info.getCapabilitiesForType(mime).videoCapabilities.let {
                it.isSizeSupported(width, height) || it.isSizeSupported(height, width)
            }
    }

/** Foreground service, so rendering continues when the app is in the background. */
class ExportService : Service() {
    private val scope: CoroutineScope = MainScope()
    private var transformer: Transformer? = null
    private var progressJob: Job? = null
    private var saveJob: Job? = null
    private var temp: File? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            finish(ExportStatus.Idle)
            return START_NOT_STICKY
        }
        val request = pending
        pending = null
        if (request == null || transformer != null) {
            if (transformer == null) stopSelf()
            return START_NOT_STICKY
        }
        try {
            goForeground()
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "simplecut:export")
                .apply { acquire(60 * 60 * 1000L) }
            start(request.first, request.second)
        } catch (e: Exception) {
            finish(ExportStatus.Failed(e.message ?: "Export could not start"))
        }
        return START_NOT_STICKY
    }

    private fun start(project: Project, settings: ExportSettings) {
        val out = File(cacheDir, "export.${if (settings.audioOnly) "m4a" else "mp4"}")
        out.delete()
        temp = out
        val encoder = DefaultEncoderFactory.Builder(this)
            .setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder().setBitrate(settings.bitrateMbps * 1_000_000).build()
            ).build()
        val t = Transformer.Builder(this)
            .setVideoMimeType(if (settings.hevc) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(encoder)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    progressJob?.cancel()
                    saveJob = scope.launch {
                        val result = try {
                            val folder = withContext(Dispatchers.IO) { publish(out, project.name, settings.audioOnly) }
                            ExportStatus.Done("Saved to $folder")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            ExportStatus.Failed("Could not save: ${e.message}")
                        }
                        finish(result)
                    }
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    finish(ExportStatus.Failed("Export failed: ${exportException.errorCodeName}"))
                }
            })
            .build()
        transformer = t
        status.value = ExportStatus.Running(0)
        progressJob = scope.launch {
            try {
                // Reading frames and writing silent files stays off the main thread; Transformer needs it.
                val composition = withContext(Dispatchers.IO) {
                    buildComposition(project, settings, dissolveFrames(project, settings), cacheDir)
                }
                t.start(composition, out.absolutePath)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                finish(ExportStatus.Failed(e.message ?: "Export could not start"))
                return@launch
            }
            val holder = ProgressHolder()
            while (isActive) {
                if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    status.value = ExportStatus.Running(holder.progress)
                }
                delay(300)
            }
        }
    }

    private fun dissolveFrames(p: Project, s: ExportSettings) = buildMap {
        if (s.audioOnly) return@buildMap
        val (w, h) = p.aspect.size(s.shortSide)
        for (i in 1 until p.clips.size) {
            if (p.clips[i].transition == Transition.DISSOLVE) {
                heldFrame(this@ExportService, p.clips[i - 1], w, h)?.let { put(p.clips[i].id, it) }
            }
        }
    }

    /** Copies the finished file into the public media library. */
    private suspend fun publish(file: File, name: String, audio: Boolean): String = withContext(Dispatchers.IO) {
        val folder = "${if (audio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES}/SimpleCut"
        val safe = name.replace(Regex("[^\\p{L}\\p{N} _-]"), "").ifBlank { "video" }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$safe ${System.currentTimeMillis()}.${file.extension}")
            put(MediaStore.MediaColumns.MIME_TYPE, if (audio) "audio/mp4" else "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = if (audio) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val uri = contentResolver.insert(collection, values) ?: error("Media library refused the file")
        try {
            contentResolver.openOutputStream(uri)!!.use { out ->
                file.inputStream().use { input ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                    }
                }
            }
            contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            contentResolver.delete(uri, null, null)
            throw e
        }
        folder
    }

    private fun goForeground() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("export", "Export", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = Notification.Builder(this, "export")
            .setContentTitle("Exporting video")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        startForeground(1, notification, type)
    }

    private fun finish(result: ExportStatus) {
        progressJob?.cancel()
        saveJob?.cancel()
        if (result !is ExportStatus.Done) transformer?.cancel()
        transformer = null
        temp?.delete()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        status.value = result
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        finish(ExportStatus.Failed("Android stopped the export because it ran too long"))
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_CANCEL = "cancel"
        private var pending: Pair<Project, ExportSettings>? = null
        val status = MutableStateFlow<ExportStatus>(ExportStatus.Idle)

        fun start(context: Context, project: Project, settings: ExportSettings) {
            pending = project to settings
            status.value = ExportStatus.Running(0)
            context.startForegroundService(Intent(context, ExportService::class.java))
        }

        fun cancel(context: Context) {
            context.startService(Intent(context, ExportService::class.java).setAction(ACTION_CANCEL))
        }
    }
}
