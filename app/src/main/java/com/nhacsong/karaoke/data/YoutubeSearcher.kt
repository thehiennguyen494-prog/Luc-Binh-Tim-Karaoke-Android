package com.nhacsong.karaoke.data

import android.os.Build
import com.nhacsong.karaoke.model.Song
import com.nhacsong.karaoke.model.SourceType
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

object YoutubeSearcher {

    fun search(query: String): List<Song> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val directId = extractYoutubeId(trimmed)
        if (directId != null) {
            return listOf(
                Song(
                    id = "yt_$directId",
                    title = "YouTube Karaoke ($directId)",
                    artist = "Link trực tiếp",
                    sourceType = SourceType.YOUTUBE,
                    uri = directId,
                    thumbnail = "https://i.ytimg.com/vi/$directId/hqdefault.jpg",
                    sourceLabel = "YouTube"
                )
            )
        }

        return runCatching {
            val encoded = URLEncoder.encode("$trimmed karaoke", "UTF-8")
            val url = URL("https://www.youtube.com/results?search_query=$encoded")
            val conn = (url.openConnection() as HttpsURLConnection).apply {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
                    sslSocketFactory = createTls12SocketFactory()
                }
                connectTimeout = 7000
                readTimeout = 7000
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
                )
                setRequestProperty("Accept-Language", "vi-VN,vi;q=0.9,en;q=0.8")
            }
            val html = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseInitialData(html)
        }.getOrElse { emptyList() }
    }

    private fun parseInitialData(html: String): List<Song> {
        val marker = "var ytInitialData = "
        val idx = html.indexOf(marker)
        if (idx == -1) return emptyList()
        val start = idx + marker.length
        val end = html.indexOf(";</script>", start)
        if (end == -1) return emptyList()

        val root = JSONObject(html.substring(start, end))
        val results = mutableListOf<Song>()
        val seen = HashSet<String>()
        walkJson(root, results, seen)
        return results
    }

    private fun walkJson(node: Any?, out: MutableList<Song>, seen: MutableSet<String>) {
        if (node == null || out.size >= 20) return
        when (node) {
            is JSONObject -> {
                if (node.has("videoRenderer")) {
                    val v = node.optJSONObject("videoRenderer")
                    val videoId = v?.optString("videoId").orEmpty()
                    if (videoId.isNotEmpty() && !seen.contains(videoId)) {
                        seen.add(videoId)
                        val title = extractRunsText(v?.optJSONObject("title")) ?: "YouTube Karaoke"
                        val channel = extractRunsText(v?.optJSONObject("ownerText")) ?: "YouTube"
                        val duration = v?.optJSONObject("lengthText")?.optString("simpleText").orEmpty()
                        val thumb = v?.optJSONObject("thumbnail")
                            ?.optJSONArray("thumbnails")
                            ?.optJSONObject(0)
                            ?.optString("url")
                            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

                        out.add(
                            Song(
                                id = "yt_$videoId",
                                title = title,
                                artist = channel,
                                sourceType = SourceType.YOUTUBE,
                                uri = videoId,
                                thumbnail = thumb,
                                duration = duration,
                                sourceLabel = "YouTube"
                            )
                        )
                    }
                    return
                }
                val keys = node.keys()
                while (keys.hasNext() && out.size < 20) {
                    walkJson(node.opt(keys.next()), out, seen)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    if (out.size >= 20) break
                    walkJson(node.opt(i), out, seen)
                }
            }
        }
    }

    private fun extractRunsText(obj: JSONObject?): String? {
        val runs = obj?.optJSONArray("runs") ?: return null
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
        }
        return sb.toString().takeIf { it.isNotBlank() }
    }

    fun extractYoutubeId(input: String): String? {
        val trimmed = input.trim()
        if (Regex("^[a-zA-Z0-9_-]{11}$").matches(trimmed)) return trimmed
        val regex = Regex("""(?:v=|youtu\.be/|embed/|shorts/)([a-zA-Z0-9_-]{11})""")
        return regex.find(trimmed)?.groupValues?.getOrNull(1)
    }

    private fun createTls12SocketFactory(): SSLSocketFactory {
        val ctx = SSLContext.getInstance("TLSv1.2")
        ctx.init(null, null, null)
        val base = ctx.socketFactory
        return object : SSLSocketFactory() {
            private fun patch(s: Socket): Socket {
                if (s is SSLSocket) {
                    s.enabledProtocols = arrayOf("TLSv1.2", "TLSv1.1", "TLSv1")
                }
                return s
            }
            override fun getDefaultCipherSuites(): Array<String> = base.defaultCipherSuites
            override fun getSupportedCipherSuites(): Array<String> = base.supportedCipherSuites
            override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean) = patch(base.createSocket(s, host, port, autoClose))
            override fun createSocket(host: String, port: Int) = patch(base.createSocket(host, port))
            override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int) = patch(base.createSocket(host, port, localHost, localPort))
            override fun createSocket(host: InetAddress, port: Int) = patch(base.createSocket(host, port))
            override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int) = patch(base.createSocket(address, port, localAddress, localPort))
        }
    }
}
