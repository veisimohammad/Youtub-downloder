package com.example.ytdl

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMuxer
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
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

const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"
val http: OkHttpClient = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build()

class DL : Downloader() {
    override fun execute(request: Request): Response {
        val m = request.httpMethod()
        val body = request.dataToSend()?.toRequestBody()
            ?: if (m == "POST") ByteArray(0).toRequestBody() else null
        val b = okhttp3.Request.Builder().url(request.url()).method(m, body).header("User-Agent", UA)
        request.headers().forEach { (k, v) -> b.removeHeader(k); v.forEach { b.addHeader(k, it) } }
        http.newCall(b.build()).execute().use { r ->
            return Response(r.code, r.message, r.headers.toMultimap(), r.body?.string(), r.request.url.toString())
        }
    }
}

data class Opt(val label: String, val v: VideoStream?, val a: AudioStream?, val audioOnly: Boolean = false)

class MainActivity : Activity() {
    private lateinit var url: EditText
    private lateinit var spin: Spinner
    private lateinit var btnDl: Button
    private lateinit var bar: ProgressBar
    private lateinit var status: TextView
    private var opts = listOf<Opt>()
    private var title = "video"

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        NewPipe.init(DL())
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 96, 48, 48) }
        url = EditText(this).apply { hint = "لینک یوتیوب را وارد کنید"; setSingleLine() }
        val btnGet = Button(this).apply { text = "دریافت کیفیت‌ها"; setOnClickListener { fetch() } }
        spin = Spinner(this)
        btnDl = Button(this).apply { text = "دانلود"; isEnabled = false; setOnClickListener { download() } }
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        status = TextView(this).apply { gravity = Gravity.CENTER; setTextColor(Color.DKGRAY) }
        listOf<View>(url, btnGet, spin, btnDl, bar, status).forEach { root.addView(it) }
        setContentView(ScrollView(this).apply { addView(root) })
        intent?.getStringExtra(Intent.EXTRA_TEXT)?.let { url.setText(it) }
    }

    private fun ui(f: () -> Unit) = runOnUiThread(f)

    private fun fetch() {
        status.text = "در حال دریافت اطلاعات..."
        btnDl.isEnabled = false
        Thread {
            try {
                val info = StreamInfo.getInfo(url.text.toString().trim())
                title = info.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                val audio = info.audioStreams.filter { it.format == MediaFormat.M4A }.maxByOrNull { it.averageBitrate }
                val list = mutableListOf<Opt>()
                info.videoStreams.filter { it.format == MediaFormat.MPEG_4 }
                    .forEach { list += Opt("${it.resolution} (ویدیو+صدا)", it, null) }
                if (audio != null) {
                    info.videoOnlyStreams.filter { it.format == MediaFormat.MPEG_4 && (it.codec ?: "").startsWith("avc1") }
                        .distinctBy { it.resolution }
                        .forEach { list += Opt("${it.resolution} (ادغام ویدیو و صدا)", it, audio) }
                    list += Opt("فقط صدا (m4a)", null, audio, true)
                }
                opts = list.sortedByDescending { it.v?.height ?: 0 }
                ui {
                    spin.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, opts.map { it.label })
                    btnDl.isEnabled = opts.isNotEmpty()
                    status.text = info.name
                }
            } catch (e: Exception) { ui { status.text = "خطا: ${e.javaClass.simpleName}: ${e.message}" } }
        }.start()
    }

    private fun get(link: String, out: File, label: String): File {
        val chunk = 10L * 1024 * 1024
        var start = 0L
        var total = -1L
        out.outputStream().use { o ->
            while (total < 0 || start < total) {
                val req = okhttp3.Request.Builder().url(link).header("User-Agent", UA)
                    .header("Range", "bytes=$start-${start + chunk - 1}").build()
                http.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) throw Exception("HTTP ${r.code} ($label)")
                    val body = r.body ?: throw Exception("empty")
                    if (total < 0) total = r.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
                        ?: body.contentLength()
                    val buf = ByteArray(64 * 1024)
                    body.byteStream().use { i ->
                        while (true) {
                            val n = i.read(buf); if (n < 0) break
                            o.write(buf, 0, n); start += n
                            if (total > 0) ui { bar.progress = (start * 100 / total).toInt(); status.text = "دانلود $label: ${bar.progress}%" }
                        }
                    }
                }
            }
        }
        return out
    }

    private fun copyTrack(e: MediaExtractor, m: MediaMuxer, idx: Int) {
        val buf = ByteBuffer.allocate(1 shl 20); val bi = MediaCodec.BufferInfo()
        while (true) {
            val n = e.readSampleData(buf, 0); if (n < 0) break
            bi.set(0, n, e.sampleTime, e.sampleFlags)
            m.writeSampleData(idx, buf, bi); e.advance()
        }
    }

    private fun mux(v: File, a: File, out: File) {
        val m = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val ve = MediaExtractor().apply { setDataSource(v.path); selectTrack(0) }
        val ae = MediaExtractor().apply { setDataSource(a.path); selectTrack(0) }
        val vi = m.addTrack(ve.getTrackFormat(0)); val ai = m.addTrack(ae.getTrackFormat(0))
        m.start(); copyTrack(ve, m, vi); copyTrack(ae, m, ai); m.stop(); m.release()
        ve.release(); ae.release()
    }

    private fun save(f: File, name: String, audio: Boolean) {
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, if (audio) "audio/mp4" else "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH,
                (if (audio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES) + "/YTDL")
        }
        val col = if (audio) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val uri = contentResolver.insert(col, cv) ?: throw Exception("save failed")
        contentResolver.openOutputStream(uri)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
    }

    private fun download() {
        val o = opts[spin.selectedItemPosition]
        btnDl.isEnabled = false
        Thread {
            try {
                val tv = o.v?.let { get(it.content, File(cacheDir, "v.mp4"), "ویدیو") }
                val ta = o.a?.let { get(it.content, File(cacheDir, "a.m4a"), "صدا") }
                val name = "$title ${o.v?.resolution ?: "audio"}.${if (o.audioOnly) "m4a" else "mp4"}"
                val final = when {
                    o.audioOnly -> ta!!
                    ta != null -> { ui { status.text = "در حال ادغام..." }; File(cacheDir, "out.mp4").also { mux(tv!!, ta, it) } }
                    else -> tv!!
                }
                save(final, name, o.audioOnly)
                cacheDir.listFiles()?.forEach { it.delete() }
                ui { status.text = "ذخیره شد: ${if (o.audioOnly) "Music" else "Movies"}/YTDL"; btnDl.isEnabled = true }
            } catch (e: Exception) { ui { status.text = "خطا: ${e.javaClass.simpleName}: ${e.message}"; btnDl.isEnabled = true } }
        }.start()
    }
}
