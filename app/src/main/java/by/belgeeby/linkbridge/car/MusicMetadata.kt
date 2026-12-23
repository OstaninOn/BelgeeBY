package by.belgeeby.linkbridge.car

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import by.belgeeby.linkbridge.BrowserPanel
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URL
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

internal data class MusicReading(val title: String, val artist: String, val album: String,
                                 val state: String, val cover: Bitmap? = null,
                                 val elapsedSec: Long = 0, val totalSec: Long = 0,
                                 val source: String = "Яндекс Музыка")

/** Read the web player's current track and public Media Session metadata. Never expose a JS bridge. */
internal class MusicMetadata(private val publish: (MusicReading?) -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private var panel: BrowserPanel? = null
    private var generation = 0
    private var request = 0
    private var reading: MusicReading? = null
    private var coverUrl = ""
    private var missing = 0
    private var retryAt = 0L
    private var inFlight = false
    private val tick: Runnable = object : Runnable {
        override fun run() {
            val source = panel ?: return
            val session = generation
            val seq = ++request
            handler.postDelayed(this, 6000L)
            source.readMusicMetadata { raw ->
                if (panel === source && session == generation && seq == request) {
                    handler.removeCallbacks(tick)
                    accept(raw)
                    if (panel === source) handler.postDelayed(tick, 800L)
                }
            }
        }
    }

    fun start(source: BrowserPanel) {
        stop()
        panel = source
        handler.post(tick)
    }

    fun stop() {
        generation++
        panel = null
        handler.removeCallbacks(tick)
        reading = null
        coverUrl = ""
        missing = 0; retryAt = 0L; inFlight = false
        publish(null)
    }

    private fun accept(raw: String?) {
        val json = runCatching { JSONObject(raw ?: "") }.getOrNull()
        val title = json?.optString("title", "")?.take(200).orEmpty()
        if (json == null || title.isBlank()) {
            if (++missing == 5) {
                reading = null; coverUrl = ""; retryAt = 0L; publish(null)
            }
            return
        }
        missing = 0
        val artist = json.optString("artist", "").take(200)
        val same = reading?.title == title && (artist.isBlank() || reading?.artist.isNullOrBlank() || reading?.artist == artist)
        val url = json.optString("artwork", "").takeIf { it.length <= 100000 && it.isNotBlank() }
            ?: if (same) coverUrl else ""
        if (url != coverUrl || !same) { coverUrl = url; retryAt = 0L }
        val next = MusicReading(title, artist.ifBlank { if (same) reading?.artist.orEmpty() else "" },
            json.optString("album", "").take(200), json.optString("state", ""),
            if (same && url == loadedUrl) reading?.cover else null)
        if (next != reading) { reading = next; publish(next) }
        if (next.cover != null || url.isBlank() || inFlight || android.os.SystemClock.elapsedRealtime() < retryAt) return
        inFlight = true
        val session = generation
        Thread({
            val bitmap = runCatching { loadCover(url) }.getOrNull()
            handler.post {
                if (generation == session && panel != null) {
                    inFlight = false
                    if (coverUrl == url) {
                        if (bitmap != null) {
                            loadedUrl = url
                            reading = reading?.copy(cover = bitmap)
                            publish(reading)
                        } else retryAt = android.os.SystemClock.elapsedRealtime() + 15000L
                    }
                }
            }
        }, "FreeTugaMusicArtwork").start()
    }

    private var loadedUrl = ""
    private fun loadCover(value: String, redirects: Int = 0): Bitmap? {
        if (value.startsWith("data:image/") && value.contains(";base64,")) {
            return decode(android.util.Base64.decode(value.substringAfter(","), android.util.Base64.DEFAULT))
        }
        val url = URL(value)
        val host = url.host.lowercase(Locale.ROOT)
        val allowed = host == "avatars.yandex.net" || host == "avatars.mds.yandex.net" ||
            host.endsWith(".music.yandex.net") || host == "music.yandex.net" ||
            host == "music.yandex.ru" || host == "music.yandex.by" || host == "music.yandex.com" ||
            host == "music.yandex.kz" || host == "music.yandex.uz" || host == "avatars.dzeninfra.ru"
        if (!allowed || url.protocol != "https" || url.userInfo != null || (url.port != -1 && url.port != 443)) return null
        val conn = url.openConnection() as HttpsURLConnection
        try {
            conn.connectTimeout = 5000; conn.readTimeout = 5000; conn.instanceFollowRedirects = false
            if (conn.responseCode in listOf(301,302,303,307,308) && redirects < 3) {
                val location = conn.getHeaderField("Location") ?: return null
                return loadCover(URL(url, location).toString(), redirects + 1)
            }
            if (conn.responseCode != 200 || conn.contentType?.startsWith("image/") != true) return null
            val limit = 2 * 1024 * 1024
            if (conn.contentLength > limit) return null
            val data = conn.inputStream.use { input ->
                val output = ByteArrayOutputStream(); val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > limit) return null
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            return decode(data)
        } finally { conn.disconnect() }
    }

    private fun decode(data: ByteArray): Bitmap? {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, options)
            if (options.outWidth !in 1..8192 || options.outHeight !in 1..8192) return null
            var sample = 1
            while (maxOf(options.outWidth, options.outHeight) / sample > 512) sample *= 2
            return BitmapFactory.decodeByteArray(data, 0, data.size,
                BitmapFactory.Options().apply { inSampleSize = sample })

    }
}
