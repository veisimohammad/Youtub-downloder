package com.example.ytdl

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMuxer
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.VideoStream
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
private val http = OkHttpClient.Builder()
    .connectTimeout(25, TimeUnit.SECONDS)
    .readTimeout(120, TimeUnit.SECONDS)
    .callTimeout(0, TimeUnit.SECONDS)
    .build()

private class AppDownloader : Downloader() {
    override fun execute(request: Request): Response {
        val method = request.httpMethod()
        val body = request.dataToSend()?.toRequestBody()
            ?: if (method == "POST") ByteArray(0).toRequestBody() else null
        val builder = okhttp3.Request.Builder()
            .url(request.url())
            .method(method, body)
            .header("User-Agent", USER_AGENT)
        request.headers().forEach { (key, values) ->
            builder.removeHeader(key)
            values.forEach { value -> builder.addHeader(key, value) }
        }
        http.newCall(builder.build()).execute().use { response ->
            return Response(
                response.code,
                response.message,
                response.headers.toMultimap(),
                response.body?.string(),
                response.request.url.toString()
            )
        }
    }
}

private data class DownloadOption(
    val label: String,
    val video: VideoStream?,
    val audio: AudioStream?,
    val audioOnly: Boolean = false
)

class MainActivity : Activity() {
    private lateinit var urlInput: EditText
    private lateinit var qualitySpinner: Spinner
    private lateinit var fetchButton: Button
    private lateinit var downloadButton: Button
    private lateinit var progress: ProgressBar
    private lateinit var progressStageText: TextView
    private lateinit var progressPercentText: TextView
    private lateinit var progressStatsText: TextView
    private lateinit var progressSpeedText: TextView
    private lateinit var status: TextView
    private lateinit var details: TextView
    private var options: List<DownloadOption> = emptyList()
    private var videoTitle = "video"

    private val blue = Color.rgb(35, 91, 220)
    private val dark = Color.rgb(25, 38, 61)
    private val muted = Color.rgb(103, 116, 139)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NewPipe.init(AppDownloader())
        buildScreen()
        intent?.getStringExtra(Intent.EXTRA_TEXT)?.let { shared ->
            val candidate = shared.trim().lineSequence().firstOrNull { it.startsWith("http") }
            if (!candidate.isNullOrBlank()) urlInput.setText(candidate)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int = 16, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun buildScreen() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(28))
            setBackgroundColor(Color.rgb(245, 247, 252))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(22), dp(22), dp(22))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(31, 83, 205), Color.rgb(89, 113, 238))
            ).apply { cornerRadius = dp(24).toFloat() }
        }
        header.addView(text("YT Downloader", 25f, Color.WHITE, true))
        header.addView(text("دریافت و ذخیره ویدیو با انتخاب کیفیت", 14f, Color.WHITE).apply {
            alpha = 0.9f
            setPadding(0, dp(7), 0, 0)
        })
        page.addView(header, matchWrap())

        page.addView(text("لینک ویدیو", 15f, dark, true).apply {
            setPadding(dp(2), dp(24), 0, dp(8))
        })
        urlInput = EditText(this).apply {
            hint = "لینک را اینجا وارد کنید"
            textSize = 14f
            setSingleLine(true)
            setTextColor(dark)
            setHintTextColor(muted)
            setPadding(dp(15), dp(13), dp(15), dp(13))
            background = rounded(Color.WHITE, 14, Color.rgb(224, 230, 240))
        }
        page.addView(urlInput, matchWrap())

        fetchButton = Button(this).apply {
            text = "بررسی لینک و دریافت کیفیت‌ها"
            isAllCaps = false
            textSize = 14f
            setTextColor(Color.WHITE)
            background = rounded(blue, 14)
            setOnClickListener { fetchFormats() }
        }
        val fetchParams = matchWrap().apply { topMargin = dp(12) }
        page.addView(fetchButton, fetchParams)

        page.addView(text("کیفیت دانلود", 15f, dark, true).apply {
            setPadding(dp(2), dp(22), 0, dp(8))
        })
        qualitySpinner = Spinner(this).apply {
            background = rounded(Color.WHITE, 14, Color.rgb(224, 230, 240))
            isEnabled = false
        }
        page.addView(qualitySpinner, matchWrap())

        details = text("پس از بررسی لینک، کیفیت‌های موجود نمایش داده می‌شوند.", 13f, muted).apply {
            setPadding(dp(3), dp(12), dp(3), dp(8))
        }
        page.addView(details, matchWrap())

        downloadButton = Button(this).apply {
            text = "دانلود فایل انتخاب‌شده"
            isAllCaps = false
            textSize = 15f
            setTextColor(Color.WHITE)
            background = rounded(Color.rgb(21, 156, 112), 14)
            isEnabled = false
            alpha = 0.5f
            setOnClickListener { startDownload() }
        }
        val downloadParams = matchWrap().apply { topMargin = dp(10) }
        page.addView(downloadButton, downloadParams)

        val progressCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(15))
            background = rounded(Color.WHITE, 16, Color.rgb(224, 230, 240))
        }
        progressStageText = text("وضعیت دانلود: آماده", 13f, dark, true)
        progressCard.addView(progressStageText, matchWrap())
        val progressHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(8))
        }
        progressPercentText = text("۰٪", 19f, blue, true)
        progressStatsText = text("۰ بایت از —", 12f, muted).apply { gravity = Gravity.END }
        progressHeader.addView(progressPercentText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        progressHeader.addView(progressStatsText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f))
        progressCard.addView(progressHeader, matchWrap())
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            isIndeterminate = false
            progressTintList = android.content.res.ColorStateList.valueOf(blue)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(222, 228, 239))
        }
        progressCard.addView(progress, matchWrap())
        progressSpeedText = text("سرعت: —", 12f, muted).apply {
            setPadding(0, dp(9), 0, 0)
        }
        progressCard.addView(progressSpeedText, matchWrap())
        page.addView(progressCard, matchWrap().apply { topMargin = dp(20) })

        status = text("آماده", 13f, muted).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(4))
        }
        page.addView(status, matchWrap())
        page.addView(text("فایل‌ها در پوشه عمومی Movies/YTDL یا Music/YTDL ذخیره می‌شوند.", 11f, muted).apply {
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(12), dp(4), 0)
        }, matchWrap())

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Color.rgb(245, 247, 252))
            addView(page)
        }
        setContentView(scroll)
    }

    private fun matchWrap(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private fun setBusy(busy: Boolean, message: String) {
        fetchButton.isEnabled = !busy
        downloadButton.isEnabled = !busy && options.isNotEmpty()
        downloadButton.alpha = if (downloadButton.isEnabled) 1f else 0.5f
        status.text = message
    }

    private fun fetchFormats() {
        val link = urlInput.text.toString().trim()
        if (link.isBlank()) {
            urlInput.error = "ابتدا لینک را وارد کنید"
            return
        }
        val parsed = Uri.parse(link)
        if (parsed.scheme !in listOf("http", "https") || parsed.host.isNullOrBlank()) {
            status.text = "لینک واردشده معتبر نیست."
            return
        }

        options = emptyList()
        qualitySpinner.isEnabled = false
        downloadButton.isEnabled = false
        downloadButton.alpha = 0.5f
        progress.progress = 0
        setBusy(true, "در حال بررسی لینک و دریافت اطلاعات ویدیو...")
        Thread {
            try {
                val info = StreamInfo.getInfo(link)
                val safeTitle = info.name
                    .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(100)
                    .ifBlank { "video" }

                val bestAudio = info.audioStreams
                    .filter { it.format == MediaFormat.M4A }
                    .maxByOrNull { it.averageBitrate }

                val found = mutableListOf<DownloadOption>()
                info.videoStreams
                    .filter { it.format == MediaFormat.MPEG_4 }
                    .distinctBy { it.resolution }
                    .forEach { stream ->
                        found += DownloadOption("${stream.resolution} • MP4", stream, null)
                    }

                if (bestAudio != null) {
                    info.videoOnlyStreams
                        .filter {
                            it.format == MediaFormat.MPEG_4 &&
                                (it.codec ?: "").startsWith("avc1")
                        }
                        .distinctBy { it.resolution }
                        .forEach { stream ->
                            found += DownloadOption(
                                "${stream.resolution} • MP4 (کیفیت بالاتر)",
                                stream,
                                bestAudio
                            )
                        }
                    found += DownloadOption("فقط صدا • M4A", null, bestAudio, true)
                }

                val sorted = found.distinctBy { it.label }.sortedWith(
                    compareByDescending<DownloadOption> { it.video?.height ?: 0 }
                        .thenBy { if (it.audioOnly) 1 else 0 }
                )
                ui {
                    videoTitle = safeTitle
                    options = sorted
                    qualitySpinner.adapter = ArrayAdapter(
                        this,
                        android.R.layout.simple_spinner_dropdown_item,
                        sorted.map { it.label }
                    )
                    qualitySpinner.isEnabled = sorted.isNotEmpty()
                    downloadButton.isEnabled = sorted.isNotEmpty()
                    downloadButton.alpha = if (sorted.isNotEmpty()) 1f else 0.5f
                    fetchButton.isEnabled = true
                    details.text = "عنوان: ${info.name}\nکیفیت‌های قابل دریافت: ${sorted.size}"
                    fetchButton.isEnabled = true
                    status.text = if (sorted.isEmpty())
                        "برای این لینک کیفیت قابل دریافت پیدا نشد."
                    else
                        "کیفیت‌ها دریافت شدند؛ یکی را انتخاب کنید."
                }
            } catch (e: Exception) {
                val message = explainFetchError(e)
                ui {
                    options = emptyList()
                    videoTitle = "video"
                    qualitySpinner.adapter = ArrayAdapter(
                        this,
                        android.R.layout.simple_spinner_dropdown_item,
                        emptyList<String>()
                    )
                    qualitySpinner.isEnabled = false
                    downloadButton.isEnabled = false
                    downloadButton.alpha = 0.5f
                    details.text = "عنوان و کیفیت‌ها دریافت نشدند."
                    fetchButton.isEnabled = true
                    status.text = message
                }
            }
        }.start()
    }

    private fun explainFetchError(error: Throwable): String {
        val chain = generateSequence(error) { it.cause }
            .mapNotNull { it.message }
            .joinToString(" ")
            .lowercase()

        return when {
            listOf(
                "not a bot",
                "confirm that you're not",
                "sign in to confirm",
                "bot verification"
            ).any { it in chain } ->
                "یوتیوب برای این درخواست تأیید هویت می‌خواهد. این برنامه نمی‌تواند این مرحله را انجام دهد. ویدئو را در برنامه رسمی YouTube بررسی کنید."
            "403" in chain || "forbidden" in chain ->
                "یوتیوب درخواست را نپذیرفت (HTTP 403). عنوان و کیفیت‌ها دریافت نشدند."
            "429" in chain || "too many requests" in chain ->
                "سرویس درخواست‌ها را محدود کرده است (HTTP 429). بعداً دوباره تلاش کنید."
            "timeout" in chain || "timed out" in chain ->
                "اتصال به سرویس بیش از حد طول کشید؛ اینترنت را بررسی کنید."
            "private" in chain || "members-only" in chain || "members only" in chain ->
                "این ویدئو خصوصی یا دارای دسترسی محدود است."
            "age-restricted" in chain || "age restricted" in chain ->
                "این ویدئو دارای محدودیت سنی است و برنامه نمی‌تواند اطلاعات آن را دریافت کند."
            "unsupported" in chain ->
                "این نوع لینک پشتیبانی نمی‌شود."
            "404" in chain || "not found" in chain || "unavailable" in chain ->
                "ویدئو پیدا نشد یا در دسترس نیست؛ لینک را بررسی کنید."
            else ->
                "دریافت اطلاعات ویدئو ناموفق بود. اتصال اینترنت و درستی لینک را بررسی کنید. جزئیات: ${error.message ?: error.javaClass.simpleName}"
        }
    }

    private fun friendlyError(error: Exception): String {
        val raw = error.message.orEmpty()
        return when {
            raw.contains("HTTP 403") || raw.contains("HTTP 404") ||
                raw.contains("HTTP 429") || raw.contains("HTTP 5") ->
                raw.take(480)
            raw.contains("timeout", true) || raw.contains("timed out", true) ->
                "اتصال هنگام دریافت فایل بیش از حد طول کشید."
            raw.contains("Unsupported", true) ->
                "این نوع جریان رسانه‌ای پشتیبانی نمی‌شود: ${raw.take(180)}"
            else -> raw.take(300).ifBlank {
                "خطای نامشخص؛ نوع اتصال و دسترسی شبکه را بررسی کنید."
            }
        }
    }

    private fun ui(action: () -> Unit) = runOnUiThread(action)

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(java.util.Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(java.util.Locale.US, "%.2f MB", mb)
        return String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0)
    }

    private fun showStage(message: String, indeterminate: Boolean = true) {
        ui {
            progress.isIndeterminate = indeterminate
            progressStageText.text = message
            status.text = message
            if (indeterminate) {
                progressPercentText.text = "—"
                progressStatsText.text = "در حال پردازش"
                progressSpeedText.text = "سرعت: —"
            }
        }
    }

    private fun downloadStream(
        link: String,
        output: File,
        label: String,
        phaseStart: Int,
        phaseSpan: Int
    ): File {
        val request = okhttp3.Request.Builder()
            .url(link)
            .header("User-Agent", USER_AGENT)
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                // Report safe diagnostics only: never expose the signed stream URL or query tokens.
                val host = runCatching { Uri.parse(link).host }.getOrNull() ?: "نامشخص"
                val contentType = response.header("Content-Type")?.take(80) ?: "نامشخص"
                val server = response.header("Server")?.take(80) ?: "نامشخص"
                val responseText = response.body?.string().orEmpty()
                    .replace(Regex("<[^>]*>"), " ")
                    .replace(Regex("https?://\\S+"), "[link]")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(220)
                val diagnostic = buildString {
                    append("HTTP ${response.code} هنگام دریافت $label")
                    append(" | میزبان: $host")
                    append(" | نوع پاسخ: $contentType")
                    append(" | سرور: $server")
                    if (responseText.isNotBlank()) append(" | پیام سرور: $responseText")
                }
                throw Exception(diagnostic)
            }
            val body = response.body ?: throw Exception("پاسخ خالی هنگام دریافت $label")
            val total = body.contentLength()
            var received = 0L
            var lastSampleBytes = 0L
            var lastSampleTime = System.nanoTime()
            var lastUiTime = 0L
            output.outputStream().buffered().use { out ->
                body.byteStream().buffered().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        out.write(buffer, 0, count)
                        received += count
                        val now = System.nanoTime()
                        val elapsedMs = (now - lastSampleTime) / 1_000_000L
                        if (elapsedMs >= 600 || (total > 0 && received >= total)) {
                            val speed = if (elapsedMs > 0) {
                                ((received - lastSampleBytes) * 1000.0 / elapsedMs).toLong()
                            } else 0L
                            lastSampleBytes = received
                            lastSampleTime = now
                            if (now - lastUiTime >= 450_000_000L || (total > 0 && received >= total)) {
                                lastUiTime = now
                                val localPercent = if (total > 0) {
                                    (received * 100 / total).toInt().coerceIn(0, 100)
                                } else null
                                val overallPercent = localPercent?.let {
                                    (phaseStart + (it * phaseSpan / 100)).coerceIn(0, 100)
                                }
                                ui {
                                    progress.isIndeterminate = total <= 0
                                    if (overallPercent != null) {
                                        progress.progress = overallPercent
                                        progressPercentText.text = "$overallPercent٪"
                                    } else {
                                        progressPercentText.text = "—"
                                    }
                                    progressStageText.text = "در حال دریافت $label"
                                    progressStatsText.text = if (total > 0) {
                                        "${formatBytes(received)} از ${formatBytes(total)}"
                                    } else {
                                        "${formatBytes(received)} دریافت‌شده"
                                    }
                                    progressSpeedText.text = "سرعت: ${formatBytes(speed)}/s"
                                    status.text = "در حال دریافت $label"
                                }
                            }
                        }
                    }
                }
            }
        }
        if (!output.exists() || output.length() == 0L) throw Exception("فایل $label دریافتی خالی است")
        return output
    }

    private fun copyTrack(extractor: MediaExtractor, muxer: MediaMuxer, outputTrack: Int) {
        val buffer = ByteBuffer.allocate(4 * 1024 * 1024)
        val info = MediaCodec.BufferInfo()
        while (true) {
            buffer.clear()
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            info.set(0, size, extractor.sampleTime, extractor.sampleFlags)
            muxer.writeSampleData(outputTrack, buffer, info)
            extractor.advance()
        }
    }

    private fun mux(video: File, audio: File, output: File) {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var started = false
        try {
            videoExtractor.setDataSource(video.absolutePath)
            audioExtractor.setDataSource(audio.absolutePath)
            if (videoExtractor.trackCount == 0 || audioExtractor.trackCount == 0) {
                throw Exception("ترکیب صدا و تصویر امکان‌پذیر نیست")
            }
            videoExtractor.selectTrack(0)
            audioExtractor.selectTrack(0)
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val videoTrack = muxer.addTrack(videoExtractor.getTrackFormat(0))
            val audioTrack = muxer.addTrack(audioExtractor.getTrackFormat(0))
            muxer.start()
            started = true
            copyTrack(videoExtractor, muxer, videoTrack)
            copyTrack(audioExtractor, muxer, audioTrack)
        } finally {
            if (started) try { muxer?.stop() } catch (_: Exception) { }
            muxer?.release()
            videoExtractor.release()
            audioExtractor.release()
        }
    }

    private fun saveToMediaStore(file: File, displayName: String, audioOnly: Boolean) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, if (audioOnly) "audio/mp4" else "video/mp4")
            put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                (if (audioOnly) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES) + "/YTDL"
            )
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = if (audioOnly) {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }
        val uri = contentResolver.insert(collection, values) ?: throw Exception("ساخت فایل مقصد ناموفق بود")
        try {
            contentResolver.openOutputStream(uri, "w")?.use { output ->
                file.inputStream().buffered().use { input -> input.copyTo(output) }
            } ?: throw Exception("امکان نوشتن فایل وجود ندارد")
            val completed = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            contentResolver.update(uri, completed, null, null)
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            throw e
        }
    }

    private fun startDownload() {
        if (options.isEmpty() || qualitySpinner.selectedItemPosition !in options.indices) {
            status.text = "ابتدا لینک را بررسی و کیفیت را انتخاب کنید."
            return
        }
        val selected = options[qualitySpinner.selectedItemPosition]
        setBusy(true, "دانلود در حال آماده‌سازی...")
        progress.isIndeterminate = false
        progress.progress = 0
        progressStageText.text = "آماده‌سازی دانلود"
        progressPercentText.text = "۰٪"
        progressStatsText.text = "۰ بایت از —"
        progressSpeedText.text = "سرعت: —"
        Thread {
            val videoFile = File(cacheDir, "download_video.mp4")
            val audioFile = File(cacheDir, "download_audio.m4a")
            val finalFile = File(cacheDir, "download_final.mp4")
            try {
                videoFile.delete()
                audioFile.delete()
                finalFile.delete()

                val separateTracks = selected.video != null && selected.audio != null
                val downloadedVideo = selected.video?.let {
                    showStage("در حال دریافت ویدیو", true)
                    downloadStream(
                        it.content, videoFile, "ویدیو",
                        0, if (separateTracks) 50 else 100
                    )
                }
                val downloadedAudio = selected.audio?.let {
                    showStage("در حال دریافت صدا", true)
                    downloadStream(
                        it.content, audioFile, "صدا",
                        if (separateTracks) 50 else 0,
                        if (separateTracks) 50 else 100
                    )
                }

                val output = when {
                    selected.audioOnly -> downloadedAudio
                        ?: throw Exception("جریان صوتی در دسترس نیست")
                    downloadedAudio != null -> {
                        showStage("در حال ترکیب صدا و تصویر...", true)
                        mux(
                            downloadedVideo ?: throw Exception("جریان ویدیو موجود نیست"),
                            downloadedAudio,
                            finalFile
                        )
                        finalFile
                    }
                    else -> downloadedVideo ?: throw Exception("جریان ویدیو موجود نیست")
                }

                val extension = if (selected.audioOnly) "m4a" else "mp4"
                val safeName = "${videoTitle}_${selected.video?.resolution ?: "audio"}.$extension"
                showStage("در حال ذخیره فایل در حافظه دستگاه...", true)
                saveToMediaStore(output, safeName, selected.audioOnly)

                ui {
                    progress.isIndeterminate = false
                    progress.progress = 100
                    progressStageText.text = "دانلود کامل شد"
                    progressPercentText.text = "۱۰۰٪"
                    progressStatsText.text = "فایل ذخیره شد"
                    progressSpeedText.text = "سرعت: —"
                    fetchButton.isEnabled = true
                    downloadButton.isEnabled = true
                    downloadButton.alpha = 1f
                    status.text = "دانلود با موفقیت ذخیره شد."
                }
            } catch (e: Exception) {
                ui {
                    progress.isIndeterminate = false
                    progressStageText.text = "دانلود ناموفق بود"
                    progressPercentText.text = "—"
                    progressSpeedText.text = "سرعت: —"
                    fetchButton.isEnabled = true
                    downloadButton.isEnabled = options.isNotEmpty()
                    downloadButton.alpha = if (options.isNotEmpty()) 1f else 0.5f
                    status.text = "دانلود ناموفق بود: ${friendlyError(e)}"
                }
            } finally {
                videoFile.delete()
                audioFile.delete()
                finalFile.delete()
            }
        }.start()
    }
}
