package com.kikek8.videodownloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import kotlin.concurrent.thread

class DownloadService : Service() {

    data class State(val running: Boolean, val percent: Int, val message: String)

    companion object {
        const val ACTION_CANCEL = "cancel"
        private const val PROCESS_ID = "download"
        private const val CHANNEL = "downloads"

        @Volatile var state = State(false, 0, "")
            private set
        @Volatile var listener: ((State) -> Unit)? = null
    }

    @Volatile private var cancelled = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            cancelled = true
            YoutubeDL.getInstance().destroyProcessById(PROCESS_ID)
            if (!state.running) stopSelf()
            return START_NOT_STICKY
        }
        val url = intent?.getStringExtra("url")
        val format = intent?.getStringExtra("format")
        if (url == null || format == null || state.running) return START_NOT_STICKY
        val convert = intent.getStringExtra("convert")

        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Descargas", NotificationManager.IMPORTANCE_LOW)
        )
        startForeground(1, notification(0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        cancelled = false
        publish(State(true, 0, "Preparando…"))
        thread { download(url, format, convert) }
        return START_NOT_STICKY
    }

    private fun download(url: String, format: String, convert: String?) {
        val dir = File(cacheDir, "download")
        val result = try {
            dir.deleteRecursively()
            dir.mkdirs()
            Engine.init(this)
            val request = YoutubeDLRequest(url)
            request.addOption("--no-playlist")
            request.addOption("--no-mtime")
            request.addOption("-f", format)
            request.addOption("-o", "${dir.absolutePath}/%(title).80B [%(id)s].%(ext)s")
            if (convert != null) {
                request.addOption("-x")
                request.addOption("--audio-format", convert)
                request.addOption("--audio-quality", "0")
            } else {
                request.addOption("--merge-output-format", "mp4/mkv")
            }
            if (cancelled) throw InterruptedException()
            var last = -1
            YoutubeDL.getInstance().execute(request, PROCESS_ID) { progress, _, _ ->
                val percent = progress.toInt().coerceIn(0, 100)
                if (percent != last) {
                    last = percent
                    publish(State(true, percent, "Descargando… $percent %"))
                    getSystemService(NotificationManager::class.java).notify(1, notification(percent))
                }
            }
            if (cancelled) throw InterruptedException()
            val files = dir.listFiles()?.filter { it.isFile && it.extension != "part" }.orEmpty()
            check(files.isNotEmpty()) { "No se generó ningún archivo" }
            files.forEach(::saveToDownloads)
            State(false, 100, "Guardado en Descargas/VideoDownloader")
        } catch (e: Exception) {
            val message = if (cancelled) "Descarga cancelada" else "Error: ${e.message?.takeLast(600)}"
            State(false, 0, message)
        }
        dir.deleteRecursively()
        publish(result)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun saveToDownloads(file: File) {
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
            ?: "application/octet-stream"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, file.name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/VideoDownloader")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("No se pudo crear el archivo")
        try {
            contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            contentResolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            throw e
        }
    }

    private fun publish(newState: State) {
        state = newState
        listener?.invoke(newState)
    }

    private fun notification(percent: Int): Notification =
        Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle("Descargando")
            .setProgress(100, percent, percent == 0)
            .setOnlyAlertOnce(true)
            .build()
}
