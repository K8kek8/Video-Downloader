package com.kikek8.videodownloader

import android.Manifest
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.mapper.VideoFormat
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private data class Choice(val label: String, val format: String, val convert: String? = null) {
        override fun toString() = label
    }

    private lateinit var urlInput: EditText
    private lateinit var mode: RadioGroup
    private lateinit var formats: Spinner
    private lateinit var search: Button
    private lateinit var download: Button
    private lateinit var cancel: Button
    private lateinit var update: Button
    private lateinit var progress: ProgressBar
    private lateinit var status: TextView

    private var available: List<VideoFormat> = emptyList()
    private var analyzedUrl: String? = null
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        urlInput = findViewById(R.id.url)
        mode = findViewById(R.id.mode)
        formats = findViewById(R.id.formats)
        search = findViewById(R.id.search)
        download = findViewById(R.id.download)
        cancel = findViewById(R.id.cancel)
        update = findViewById(R.id.update)
        progress = findViewById(R.id.progress)
        status = findViewById(R.id.status)

        findViewById<Button>(R.id.paste).setOnClickListener {
            val clip = getSystemService(ClipboardManager::class.java).primaryClip
            clip?.getItemAt(0)?.coerceToText(this)?.let { urlInput.setText(extractUrl(it.toString())) }
        }
        urlInput.doAfterTextChanged {
            if (it.toString().trim() != analyzedUrl) {
                analyzedUrl = null
                refresh()
            }
        }
        search.setOnClickListener { analyze() }
        mode.setOnCheckedChangeListener { _, _ -> showChoices() }
        download.setOnClickListener { startDownload() }
        cancel.setOnClickListener {
            startService(Intent(this, DownloadService::class.java).setAction(DownloadService.ACTION_CANCEL))
        }
        update.setOnClickListener { updateEngine() }

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        if (savedInstanceState == null) receive(intent)
        refresh()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    override fun onStart() {
        super.onStart()
        DownloadService.listener = { runOnUiThread { render(it) } }
        render(DownloadService.state)
    }

    override fun onStop() {
        DownloadService.listener = null
        super.onStop()
    }

    private fun receive(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        intent.getStringExtra(Intent.EXTRA_TEXT)?.let { urlInput.setText(extractUrl(it)) }
    }

    private fun extractUrl(text: String) =
        Regex("https?://\\S+").find(text)?.value ?: text.trim()

    private fun analyze() {
        val url = urlInput.text.toString().trim()
        if (!url.startsWith("http")) {
            status.text = "Pega un enlace válido"
            return
        }
        busy = true
        status.text = "Buscando formatos… (la primera vez tarda más)"
        refresh()
        thread {
            val result = runCatching {
                Engine.init(this)
                val request = YoutubeDLRequest(url)
                request.addOption("--no-playlist")
                YoutubeDL.getInstance().getInfo(request)
            }
            runOnUiThread {
                busy = false
                result.onSuccess { info ->
                    available = info.formats.orEmpty()
                    analyzedUrl = url
                    status.text = info.title ?: "Listo"
                    showChoices()
                }.onFailure { status.text = "Error: ${it.message?.takeLast(600)}" }
                refresh()
            }
        }
    }

    private fun showChoices() {
        val choices = if (mode.checkedRadioButtonId == R.id.audio) audioChoices() else videoChoices()
        formats.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, choices)
    }

    private fun videoChoices(): List<Choice> {
        val list = available
            .filter { it.formatId != null && it.vcodec != "none" && it.ext != "mhtml" }
            .sortedWith(compareByDescending<VideoFormat> { it.height }.thenByDescending { it.tbr })
            .map {
                val format = if (it.acodec == "none") "${it.formatId}+ba/${it.formatId}" else it.formatId!!
                val quality = if (it.height > 0) "${it.height}p" else it.formatNote ?: it.formatId!!
                Choice(describe(quality, it, it.vcodec), format)
            }
        return listOf(Choice("Mejor calidad disponible", "bv*+ba/b")) + list
    }

    private fun audioChoices(): List<Choice> {
        val converted = listOf("mp3", "m4a", "opus", "flac", "wav")
            .map { Choice("Convertir a ${it.uppercase()}", "ba/b", it) }
        val original = available
            .filter { it.formatId != null && it.vcodec == "none" && it.acodec != "none" }
            .sortedByDescending { if (it.abr > 0) it.abr else it.tbr }
            .map {
                val rate = if (it.abr > 0) it.abr else it.tbr
                val quality = if (rate > 0) "$rate kbps" else it.formatNote ?: it.formatId!!
                Choice(describe("Original $quality", it, it.acodec), it.formatId!!)
            }
        return listOf(Choice("Mejor audio original", "ba/b")) + converted + original
    }

    private fun describe(quality: String, f: VideoFormat, codec: String?): String {
        val bytes = if (f.fileSize > 0) f.fileSize else f.fileSizeApproximate
        val size = if (bytes > 0) "%.1f MB".format(bytes / 1048576.0) else null
        return listOfNotNull(quality, f.ext, codec?.substringBefore('.'), size).joinToString(" · ")
    }

    private fun startDownload() {
        val url = analyzedUrl ?: return
        val choice = formats.selectedItem as? Choice ?: return
        val intent = Intent(this, DownloadService::class.java)
            .putExtra("url", url)
            .putExtra("format", choice.format)
            .putExtra("convert", choice.convert)
        startForegroundService(intent)
    }

    private fun updateEngine() {
        busy = true
        status.text = "Actualizando yt-dlp…"
        refresh()
        thread {
            val result = runCatching {
                Engine.init(this)
                YoutubeDL.getInstance().updateYoutubeDL(applicationContext, YoutubeDL.UpdateChannel.STABLE)
            }
            runOnUiThread {
                busy = false
                status.text = result.fold(
                    { if (it == YoutubeDL.UpdateStatus.DONE) "yt-dlp actualizado" else "Ya estaba al día" },
                    { "Error al actualizar: ${it.message}" }
                )
                refresh()
            }
        }
    }

    private fun render(state: DownloadService.State) {
        progress.progress = state.percent
        if (state.message.isNotEmpty() && !busy) status.text = state.message
        refresh()
    }

    private fun refresh() {
        val downloading = DownloadService.state.running
        search.isEnabled = !busy && !downloading
        update.isEnabled = !busy && !downloading
        download.isEnabled = !busy && !downloading && analyzedUrl != null
        cancel.isEnabled = downloading
    }
}
