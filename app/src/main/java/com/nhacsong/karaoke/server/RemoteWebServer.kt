package com.nhacsong.karaoke.server

import android.content.Context
import com.nhacsong.karaoke.data.YoutubeSearcher
import com.nhacsong.karaoke.model.RemoteSnapshot
import com.nhacsong.karaoke.model.Song
import com.nhacsong.karaoke.model.SourceType
import com.nhacsong.karaoke.util.QrGenerator
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

class RemoteWebServer(
    private val context: Context,
    port: Int = 8080,
    private val snapshotProvider: () -> RemoteSnapshot,
    private val onJoinRoom: (room: String, requestedRole: String, clientId: String) -> Pair<Boolean, String>,
    private val onAddSong: (song: Song, addedBy: String, prioritize: Boolean) -> Unit,
    private val onPrioritizeQueue: (queueId: String) -> Unit,
    private val onRemoveQueue: (queueId: String) -> Unit,
    private val onControl: (action: String) -> Unit
) : NanoHTTPD(port) {

    override fun serve(session: IHTTPSession): Response {
        val uri = session.uri ?: "/"
        val method = session.method

        return when {
            method == Method.GET && (uri == "/" || uri == "/remote.html") -> {
                val html = context.assets.open("remote/index.html")
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
                newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html)
            }

            method == Method.GET && uri == "/api/qr" -> {
                val text = session.parms["text"].orEmpty()
                val png = QrGenerator.createPngBytes(text, 280)
                if (png != null) {
                    newFixedLengthResponse(
                        Response.Status.OK,
                        "image/png",
                        ByteArrayInputStream(png),
                        png.size.toLong()
                    )
                } else {
                    newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "text/plain", "QR error")
                }
            }

            method == Method.GET && uri == "/api/state" -> {
                val st = snapshotProvider()
                val json = JSONObject().apply {
                    put("roomCode", st.roomCode)
                    put("hostConnected", st.hostConnected)
                    put("autoplayUnlocked", st.autoplayUnlocked)
                    put("isPlaying", st.isPlaying)
                    put("hostUrl", st.hostUrl)
                    put("guestUrl", st.guestUrl)

                    put("currentItem", st.currentItem?.let { item ->
                        JSONObject().apply {
                            put("queueId", item.queueId)
                            put("addedBy", item.addedBy)
                            put("song", songToJson(item.song))
                        }
                    } ?: JSONObject.NULL)

                    put("queue", JSONArray().apply {
                        st.queue.forEach { q ->
                            put(JSONObject().apply {
                                put("queueId", q.queueId)
                                put("addedBy", q.addedBy)
                                put("song", songToJson(q.song))
                            })
                        }
                    })

                    put("localSongs", JSONArray().apply {
                        st.localSongs.forEach { s -> put(songToJson(s)) }
                    })
                }
                jsonResponse(json.toString())
            }

            method == Method.POST && uri == "/api/join" -> {
                val body = readBody(session)
                val room = body.optString("room")
                val role = body.optString("role", "guest")
                val clientId = body.optString("clientId")
                val (ok, assignedRole) = onJoinRoom(room, role, clientId)
                if (ok) {
                    jsonResponse(
                        JSONObject()
                            .put("ok", true)
                            .put("role", assignedRole)
                            .toString()
                    )
                } else {
                    jsonResponse(
                        JSONObject()
                            .put("ok", false)
                            .put("error", "Sai mã phòng!")
                            .toString(),
                        Response.Status.BAD_REQUEST
                    )
                }
            }

            method == Method.GET && uri == "/api/search" -> {
                val q = session.parms["q"].orEmpty().trim()
                val results = YoutubeSearcher.search(q)
                val arr = JSONArray().apply {
                    results.forEach { s -> put(songToJson(s)) }
                }
                jsonResponse(JSONObject().put("results", arr).toString())
            }

            method == Method.POST && uri == "/api/queue/add" -> {
                val body = readBody(session)
                val songObj = body.optJSONObject("song")
                val addedBy = body.optString("addedBy", "Khách")
                val prioritize = body.optBoolean("prioritize", false)

                if (songObj != null) {
                    val type = runCatching {
                        SourceType.valueOf(songObj.optString("sourceType", "YOUTUBE"))
                    }.getOrDefault(SourceType.YOUTUBE)
                    val song = Song(
                        id = songObj.optString("id", "s_${System.currentTimeMillis()}"),
                        title = songObj.optString("title", "Karaoke"),
                        artist = songObj.optString("artist", ""),
                        sourceType = type,
                        uri = songObj.optString("uri"),
                        thumbnail = songObj.optString("thumbnail"),
                        duration = songObj.optString("duration"),
                        sourceLabel = songObj.optString("sourceLabel", "YouTube")
                    )
                    onAddSong(song, addedBy, prioritize)
                    jsonResponse(JSONObject().put("ok", true).toString())
                } else {
                    jsonResponse(JSONObject().put("ok", false).toString(), Response.Status.BAD_REQUEST)
                }
            }

            method == Method.POST && uri == "/api/queue/prioritize" -> {
                val body = readBody(session)
                onPrioritizeQueue(body.optString("queueId"))
                jsonResponse(JSONObject().put("ok", true).toString())
            }

            method == Method.POST && uri == "/api/queue/remove" -> {
                val body = readBody(session)
                onRemoveQueue(body.optString("queueId"))
                jsonResponse(JSONObject().put("ok", true).toString())
            }

            method == Method.POST && uri == "/api/control" -> {
                val body = readBody(session)
                onControl(body.optString("action"))
                jsonResponse(JSONObject().put("ok", true).toString())
            }

            else -> newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not Found")
        }
    }

    private fun songToJson(s: Song): JSONObject = JSONObject().apply {
        put("id", s.id)
        put("title", s.title)
        put("artist", s.artist)
        put("sourceType", s.sourceType.name)
        put("uri", s.uri)
        put("thumbnail", s.thumbnail)
        put("duration", s.duration)
        put("sourceLabel", s.sourceLabel)
    }

    private fun readBody(session: IHTTPSession): JSONObject {
        val files = HashMap<String, String>()
        return runCatching {
            session.parseBody(files)
            JSONObject(files["postData"] ?: "{}")
        }.getOrDefault(JSONObject())
    }

    private fun jsonResponse(
        json: String,
        status: Response.Status = Response.Status.OK
    ): Response = newFixedLengthResponse(status, "application/json; charset=utf-8", json)

    companion object {
        fun getLocalIpAddress(): String {
            return runCatching {
                Collections.list(NetworkInterface.getNetworkInterfaces())
                    .filter { it.isUp && !it.isLoopback }
                    .flatMap { Collections.list(it.inetAddresses) }
                    .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                    ?.hostAddress ?: "127.0.0.1"
            }.getOrDefault("127.0.0.1")
        }
    }
}
