package com.nhacsong.karaoke

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.ui.StyledPlayerView
import com.nhacsong.karaoke.data.LocalMediaScanner
import com.nhacsong.karaoke.model.QueueItem
import com.nhacsong.karaoke.model.RemoteSnapshot
import com.nhacsong.karaoke.model.Song
import com.nhacsong.karaoke.model.SourceType
import com.nhacsong.karaoke.server.RemoteWebServer
import com.nhacsong.karaoke.util.QrGenerator
import kotlinx.coroutines.launch
import kotlin.random.Random

class MainActivity : AppCompatActivity() {

    private lateinit var tvRoomPill: TextView
    private lateinit var tvHostStatusPill: TextView
    private lateinit var btnChangeHost: Button
    private lateinit var btnFullscreen: Button

    private lateinit var qrLockScreen: LinearLayout
    private lateinit var tvQrSubtitle: TextView
    private lateinit var ivHostQr: ImageView
    private lateinit var tvHostUrl: TextView
    private lateinit var btnEnableAutoplay: Button

    private lateinit var playerStage: FrameLayout
    private lateinit var playerView: StyledPlayerView
    private lateinit var youtubeWebView: WebView
    private lateinit var kitkatYoutubeCard: LinearLayout
    private lateinit var tvYtFallbackTitle: TextView
    private lateinit var btnOpenYoutubeApp: Button
    private lateinit var tvNowPlayingTitle: TextView
    private lateinit var tvNowPlayingSub: TextView
    private lateinit var ivGuestQrCorner: ImageView
    private lateinit var tvCornerQueue: TextView

    private lateinit var exoPlayer: ExoPlayer
    private val scanner by lazy { LocalMediaScanner(this) }
    private var webServer: RemoteWebServer? = null

    private var roomCode = randomRoomCode()
    private var hostId: String? = null
    private var hostConnected = false
    private var autoplayUnlocked = false
    private var isFullscreen = false

    @Volatile
    private var isPlayingState = false
    private var localSongs: List<Song> = emptyList()
    private val queue = mutableListOf<QueueItem>()
    private var currentItem: QueueItem? = null
    private var baseUrl = "http://127.0.0.1:8080"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)

        bindViews()
        setupPlayer()
        setupWebView()
        setupButtons()
        startWebRemote()
        requestPermissionsIfNeeded()
        scanLocalSongs()
        refreshQrUi()
    }

    private fun bindViews() {
        tvRoomPill = findViewById(R.id.tvRoomPill)
        tvHostStatusPill = findViewById(R.id.tvHostStatusPill)
        btnChangeHost = findViewById(R.id.btnChangeHost)
        btnFullscreen = findViewById(R.id.btnFullscreen)

        qrLockScreen = findViewById(R.id.qrLockScreen)
        tvQrSubtitle = findViewById(R.id.tvQrSubtitle)
        ivHostQr = findViewById(R.id.ivHostQr)
        tvHostUrl = findViewById(R.id.tvHostUrl)
        btnEnableAutoplay = findViewById(R.id.btnEnableAutoplay)

        playerStage = findViewById(R.id.playerStage)
        playerView = findViewById(R.id.playerView)
        youtubeWebView = findViewById(R.id.youtubeWebView)
        kitkatYoutubeCard = findViewById(R.id.kitkatYoutubeCard)
        tvYtFallbackTitle = findViewById(R.id.tvYtFallbackTitle)
        btnOpenYoutubeApp = findViewById(R.id.btnOpenYoutubeApp)
        tvNowPlayingTitle = findViewById(R.id.tvNowPlayingTitle)
        tvNowPlayingSub = findViewById(R.id.tvNowPlayingSub)
        ivGuestQrCorner = findViewById(R.id.ivGuestQrCorner)
        tvCornerQueue = findViewById(R.id.tvCornerQueue)
    }

    private fun setupPlayer() {
        exoPlayer = ExoPlayer.Builder(this).build()
        playerView.player = exoPlayer
        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                isPlayingState = isPlaying
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    playNext()
                }
            }
        })
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        youtubeWebView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            }
        }
        youtubeWebView.webViewClient = WebViewClient()
        youtubeWebView.webChromeClient = WebChromeClient()
        youtubeWebView.addJavascriptInterface(object {
            @JavascriptInterface
            fun onVideoEnded() {
                runOnUiThread { playNext() }
            }
        }, "AndroidBridge")
    }

    private fun setupButtons() {
        btnChangeHost.setOnClickListener {
            hostId = null
            hostConnected = false
            roomCode = randomRoomCode()
            refreshQrUi()
            Toast.makeText(this, "Đã tạo mã phòng mới: $roomCode", Toast.LENGTH_SHORT).show()
        }

        btnFullscreen.setOnClickListener {
            toggleFullscreen()
        }

        btnEnableAutoplay.setOnClickListener {
            autoplayUnlocked = true
            btnEnableAutoplay.text = "✅ Đã bật tự động phát"
            btnEnableAutoplay.alpha = 0.85f
        }

        btnOpenYoutubeApp.setOnClickListener {
            currentItem?.let { openYoutubeExternally(it.song.uri) }
        }
    }

    private fun startWebRemote() {
        val ip = RemoteWebServer.getLocalIpAddress()
        baseUrl = "http://$ip:8080"

        runCatching {
            webServer = RemoteWebServer(
                context = applicationContext,
                port = 8080,
                snapshotProvider = {
                    synchronized(this) {
                        RemoteSnapshot(
                            roomCode = roomCode,
                            hostConnected = hostConnected,
                            autoplayUnlocked = autoplayUnlocked,
                            isPlaying = isPlayingState,
                            currentItem = currentItem,
                            queue = queue.toList(),
                            localSongs = localSongs.toList(),
                            hostUrl = hostUrl(),
                            guestUrl = guestUrl()
                        )
                    }
                },
                onJoinRoom = { room, requestedRole, clientId ->
                    synchronized(this) {
                        if (room != roomCode) {
                            Pair(false, "guest")
                        } else {
                            var assigned = "guest"
                            if (requestedRole == "host" && (!hostConnected || hostId == clientId)) {
                                hostId = clientId
                                hostConnected = true
                                assigned = "host"
                                runOnUiThread { refreshQrUi() }
                            }
                            Pair(true, assigned)
                        }
                    }
                },
                onAddSong = { song, addedBy, prioritize ->
                    runOnUiThread { addSongToQueue(song, addedBy, prioritize) }
                },
                onPrioritizeQueue = { qId ->
                    runOnUiThread {
                        synchronized(this) {
                            val idx = queue.indexOfFirst { it.queueId == qId }
                            if (idx > 0) {
                                val item = queue.removeAt(idx)
                                queue.add(0, item)
                            }
                        }
                        updateCornerQueue()
                    }
                },
                onRemoveQueue = { qId ->
                    runOnUiThread {
                        synchronized(this) {
                            queue.removeAll { it.queueId == qId }
                        }
                        updateCornerQueue()
                    }
                },
                onControl = { action ->
                    runOnUiThread { handleControl(action) }
                }
            ).also { it.start() }
        }
    }

    private fun hostUrl(): String = "$baseUrl/remote.html?room=$roomCode&role=host"
    private fun guestUrl(): String = "$baseUrl/remote.html?room=$roomCode&role=guest"

    private fun refreshQrUi() {
        tvRoomPill.text = "Phòng: $roomCode"
        if (hostConnected) {
            tvHostStatusPill.text = "👑 Chủ phòng đã kết nối"
            tvHostStatusPill.setBackgroundResource(R.drawable.pill_status_connected)
            tvHostStatusPill.setTextColor(0xFF4ADE80.toInt())
            tvQrSubtitle.text = "Chủ phòng đã kết nối! Khách có thể quét mã này để chọn bài:"
        } else {
            tvHostStatusPill.text = "👑 Chờ Chủ phòng quét QR"
            tvHostStatusPill.setBackgroundResource(R.drawable.pill_status_waiting)
            tvHostStatusPill.setTextColor(0xFF93C5FD.toInt())
            tvQrSubtitle.text = "Điện thoại đầu tiên quét mã sẽ giữ quyền điều khiển & mời khách"
        }

        val displayUrl = if (hostConnected) guestUrl() else hostUrl()
        tvHostUrl.text = displayUrl
        QrGenerator.createBitmap(displayUrl, 280)?.let { ivHostQr.setImageBitmap(it) }
        QrGenerator.createBitmap(guestUrl(), 180)?.let { ivGuestQrCorner.setImageBitmap(it) }
    }

    private fun addSongToQueue(song: Song, addedBy: String, prioritize: Boolean) {
        val item = QueueItem(song = song, addedBy = addedBy)
        val shouldStart = currentItem == null
        synchronized(this) {
            if (prioritize) queue.add(0, item) else queue.add(item)
        }
        updateCornerQueue()
        if (shouldStart) {
            playNext()
        }
    }

    private fun playNext() {
        val next = synchronized(this) {
            if (queue.isNotEmpty()) queue.removeAt(0) else null
        }
        currentItem = next
        updateCornerQueue()

        if (next == null) {
            exoPlayer.stop()
            youtubeWebView.loadUrl("about:blank")
            isPlayingState = false
            playerStage.visibility = View.GONE
            qrLockScreen.visibility = View.VISIBLE
            return
        }

        qrLockScreen.visibility = View.GONE
        playerStage.visibility = View.VISIBLE
        tvNowPlayingTitle.text = next.song.title
        val nextTitle = synchronized(this) { queue.firstOrNull()?.song?.title } ?: "Chưa có"
        tvNowPlayingSub.text = "Thêm bởi: ${next.addedBy} • Tiếp theo: $nextTitle"

        if (next.song.sourceType == SourceType.LOCAL_VIDEO) {
            youtubeWebView.visibility = View.GONE
            kitkatYoutubeCard.visibility = View.GONE
            playerView.visibility = View.VISIBLE
            youtubeWebView.loadUrl("about:blank")

            exoPlayer.setMediaItem(MediaItem.fromUri(Uri.parse(next.song.uri)))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        } else {
            exoPlayer.stop()
            playerView.visibility = View.GONE

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                kitkatYoutubeCard.visibility = View.GONE
                youtubeWebView.visibility = View.VISIBLE
                isPlayingState = true
                youtubeWebView.loadDataWithBaseURL(
                    "https://www.youtube.com",
                    buildYoutubeIframeHtml(next.song.uri),
                    "text/html",
                    "utf-8",
                    null
                )
            } else {
                youtubeWebView.visibility = View.GONE
                kitkatYoutubeCard.visibility = View.VISIBLE
                tvYtFallbackTitle.text = next.song.title
                openYoutubeExternally(next.song.uri)
            }
        }
    }

    private fun buildYoutubeIframeHtml(videoId: String): String = """
        <!DOCTYPE html>
        <html>
        <body style="margin:0;background:#000;overflow:hidden;">
          <div id="player" style="width:100vw;height:100vh;"></div>
          <script src="https://www.youtube.com/iframe_api"></script>
          <script>
            var player;
            function onYouTubeIframeAPIReady() {
              player = new YT.Player('player', {
                width: '100%',
                height: '100%',
                videoId: '$videoId',
                playerVars: { autoplay: 1, rel: 0, controls: 1, playsinline: 1 },
                events: {
                  onStateChange: function(e) {
                    if (e.data === YT.PlayerState.ENDED) {
                      AndroidBridge.onVideoEnded();
                    }
                  }
                }
              });
            }
          </script>
        </body>
        </html>
    """.trimIndent()

    private fun handleControl(action: String) {
        val current = currentItem ?: return
        when (action) {
            "next" -> playNext()
            "playPause" -> {
                if (current.song.sourceType == SourceType.LOCAL_VIDEO) {
                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    val cmd = if (isPlayingState) "pauseVideo()" else "playVideo()"
                    isPlayingState = !isPlayingState
                    youtubeWebView.evaluateJavascript("player && player.$cmd;", null)
                }
            }
            "replay" -> {
                if (current.song.sourceType == SourceType.LOCAL_VIDEO) {
                    exoPlayer.seekTo(0)
                    exoPlayer.play()
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    youtubeWebView.evaluateJavascript("player && player.seekTo(0, true); player && player.playVideo();", null)
                }
            }
        }
    }

    private fun openYoutubeExternally(videoId: String) {
        val url = "https://www.youtube.com/watch?v=$videoId"
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            Toast.makeText(this, "Không tìm thấy ứng dụng YouTube hoặc trình duyệt", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateCornerQueue() {
        val count = synchronized(this) { queue.size }
        tvCornerQueue.text = "Hàng chờ: $count"
    }

    private fun scanLocalSongs() {
        lifecycleScope.launch {
            localSongs = scanner.scanAll()
        }
    }

    private fun toggleFullscreen() {
        isFullscreen = !isFullscreen
        if (isFullscreen) {
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                )
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
        }
    }

    private fun requestPermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val perms = if (Build.VERSION.SDK_INT >= 33) {
            arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        ActivityCompat.requestPermissions(this, perms, 1001)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        scanLocalSongs()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                handleControl("playPause")
                true
            }
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                playNext()
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        webServer?.stop()
        exoPlayer.release()
    }

    private fun randomRoomCode(): String = Random.nextInt(1000, 10000).toString()
}
