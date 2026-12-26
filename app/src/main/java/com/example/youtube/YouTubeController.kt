package com.example.youtube

import android.annotation.SuppressLint
import android.os.SystemClock
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * YouTube IFrame Player API controller with:
 * - Smoothed monotonic virtual clock bridged against elapsedRealtimeNanos()
 * - Exact full-song duration discovery (player.getDuration())
 * - Real video title/author fetching via YouTube's public oEmbed endpoint (no API key)
 * - Optional muted BGA mode for pairing with local spectral auto-charted audio
 * - Clear error code reporting (e.g. embedding disabled 101/150)
 */
class YouTubeController {

    enum class PlayerState {
        IDLE,
        READY,
        PLAYING,
        PAUSED,
        BUFFERING,
        ENDED,
        ERROR,
    }

    data class VideoMetadata(
        val videoId: String,
        val title: String,
        val author: String,
        val thumbnailUrl: String,
    )

    @Volatile var state: PlayerState = PlayerState.IDLE
        private set

    @Volatile var lastErrorCode: Int = 0
        private set

    @Volatile var durationMs: Long = 0L
        private set

    @Volatile private var anchorPlayerSec: Double = 0.0
    @Volatile private var anchorNanoTime: Long = SystemClock.elapsedRealtimeNanos()
    @Volatile private var playbackRate: Float = 1.0f
    @Volatile private var webViewRef: WebView? = null
    @Volatile var onStateChanged: ((PlayerState) -> Unit)? = null
    @Volatile var onDurationLoaded: ((Long) -> Unit)? = null
    @Volatile var onError: ((String) -> Unit)? = null

    fun getCurrentTimeMs(userOffsetMs: Int): Double {
        val rawSec = if (state == PlayerState.PLAYING) {
            val dtSec = (SystemClock.elapsedRealtimeNanos() - anchorNanoTime) / 1_000_000_000.0
            anchorPlayerSec + dtSec * playbackRate
        } else {
            anchorPlayerSec
        }
        return rawSec * 1000.0 - userOffsetMs
    }

    fun attachWebView(
        webView: WebView,
        videoId: String,
        rate: Float,
        muted: Boolean = false,
        startAtSec: Double = 0.0,
    ) {
        this.webViewRef = webView
        this.playbackRate = rate.coerceIn(0.5f, 2.0f)
        this.anchorPlayerSec = startAtSec.coerceAtLeast(0.0)
        this.anchorNanoTime = SystemClock.elapsedRealtimeNanos()
        configureWebView(webView, videoId, playbackRate, muted, startAtSec)
    }

    fun play() {
        webViewRef?.post { webViewRef?.evaluateJavascript("window.cadencePlay && window.cadencePlay();", null) }
    }

    fun pause() {
        if (state == PlayerState.PLAYING) {
            val dtSec = (SystemClock.elapsedRealtimeNanos() - anchorNanoTime) / 1_000_000_000.0
            anchorPlayerSec += dtSec * playbackRate
            state = PlayerState.PAUSED
        }
        webViewRef?.post { webViewRef?.evaluateJavascript("window.cadencePause && window.cadencePause();", null) }
    }

    fun seekToMs(ms: Double) {
        val sec = (ms / 1000.0).coerceAtLeast(0.0)
        anchorPlayerSec = sec
        anchorNanoTime = SystemClock.elapsedRealtimeNanos()
        webViewRef?.post { webViewRef?.evaluateJavascript("window.cadenceSeek && window.cadenceSeek($sec);", null) }
    }

    fun setRate(rate: Float) {
        playbackRate = rate.coerceIn(0.5f, 2.0f)
        webViewRef?.post { webViewRef?.evaluateJavascript("window.cadenceRate && window.cadenceRate($playbackRate);", null) }
    }

    fun setMuted(muted: Boolean) {
        webViewRef?.post { webViewRef?.evaluateJavascript("window.cadenceMute && window.cadenceMute($muted);", null) }
    }

    fun release() {
        webViewRef?.post {
            runCatching {
                webViewRef?.evaluateJavascript("window.cadenceCleanup && window.cadenceCleanup();", null)
                webViewRef?.loadUrl("about:blank")
                webViewRef?.destroy()
            }
        }
        webViewRef = null
        state = PlayerState.IDLE
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView(
        webView: WebView,
        videoId: String,
        rate: Float,
        muted: Boolean,
        startAtSec: Double,
    ) {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = webView.settings.userAgentString + " CadencePlayer/1.0"
        }
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = WebViewClient()
        webView.addJavascriptInterface(Bridge(), "CadenceYT")
        val safeId = videoId.replace(Regex("[^A-Za-z0-9_-]"), "")
        val html = buildEmbedHtml(safeId, rate, muted, startAtSec)
        webView.loadDataWithBaseURL("https://www.youtube.com", html, "text/html", "UTF-8", null)
    }

    private inner class Bridge {
        @JavascriptInterface
        fun onReady(durSec: Double) {
            if (durSec > 1.0) {
                val ms = (durSec * 1000.0).toLong()
                durationMs = ms
                onDurationLoaded?.invoke(ms)
            }
            state = PlayerState.READY
            onStateChanged?.invoke(state)
        }

        @JavascriptInterface
        fun onDuration(durSec: Double) {
            if (durSec > 1.0) {
                val ms = (durSec * 1000.0).toLong()
                if (kotlin.math.abs(ms - durationMs) > 1500L) {
                    durationMs = ms
                    onDurationLoaded?.invoke(ms)
                }
            }
        }

        @JavascriptInterface
        fun onState(code: Int, currentSec: Double, durSec: Double) {
            val now = SystemClock.elapsedRealtimeNanos()
            if (currentSec >= 0.0) {
                anchorPlayerSec = currentSec
                anchorNanoTime = now
            }
            if (durSec > 1.0) {
                val ms = (durSec * 1000.0).toLong()
                if (kotlin.math.abs(ms - durationMs) > 1500L) {
                    durationMs = ms
                    onDurationLoaded?.invoke(ms)
                }
            }
            state = when (code) {
                1 -> PlayerState.PLAYING
                2 -> PlayerState.PAUSED
                3 -> PlayerState.BUFFERING
                0 -> PlayerState.ENDED
                else -> state
            }
            onStateChanged?.invoke(state)
        }

        @JavascriptInterface
        fun onTimeSync(playerSec: Double) {
            if (state != PlayerState.PLAYING) return
            val now = SystemClock.elapsedRealtimeNanos()
            val predictedSec = anchorPlayerSec + ((now - anchorNanoTime) / 1_000_000_000.0) * playbackRate
            val drift = playerSec - predictedSec
            // Smoothly converge minor drift; hard-snap only on seek/jump > 180ms
            if (kotlin.math.abs(drift) > 0.18) {
                anchorPlayerSec = playerSec
                anchorNanoTime = now
            } else {
                anchorPlayerSec = predictedSec + drift * 0.28
                anchorNanoTime = now
            }
        }

        @JavascriptInterface
        fun onErrorCode(code: Int) {
            lastErrorCode = code
            state = PlayerState.ERROR
            val message = when (code) {
                2 -> "Invalid YouTube video ID."
                5 -> "This video cannot play in Android WebView."
                100 -> "Video not found or removed."
                101, 150 -> "The video owner disabled playback inside embedded players. Try another upload or pair a local MP3/WAV file."
                else -> "YouTube player error ($code). Check your connection or try another video."
            }
            onError?.invoke(message)
            onStateChanged?.invoke(state)
        }
    }

    private fun buildEmbedHtml(videoId: String, rate: Float, muted: Boolean, startAtSec: Double): String {
        val startInt = startAtSec.toInt().coerceAtLeast(0)
        return """
        <!DOCTYPE html>
        <html>
        <head>
        <meta name="viewport" content="width=device-width,initial-scale=1.0,user-scalable=no"/>
        <style>
          html, body { margin:0; padding:0; background:#0B0D12; width:100%; height:100%; overflow:hidden; }
          #player { position:absolute; inset:0; width:100%; height:100%; border:none; }
        </style>
        </head>
        <body>
        <div id="player"></div>
        <script src="https://www.youtube.com/iframe_api"></script>
        <script>
          var player = null;
          var syncTimer = null;
          function reportDur() {
            try {
              if (player && player.getDuration) {
                var d = player.getDuration();
                if (d && d > 1) CadenceYT.onDuration(d);
              }
            } catch (_) {}
          }
          function onYouTubeIframeAPIReady() {
            player = new YT.Player('player', {
              videoId: '$videoId',
              playerVars: {
                autoplay: 1,
                controls: 0,
                disablekb: 1,
                fs: 0,
                modestbranding: 1,
                playsinline: 1,
                rel: 0,
                start: $startInt,
                origin: 'https://www.youtube.com'
              },
              events: {
                onReady: function(e) {
                  try { if ($muted) e.target.mute(); else e.target.unMute(); } catch (_) {}
                  try { e.target.setPlaybackRate($rate); } catch (_) {}
                  try { e.target.playVideo(); } catch (_) {}
                  var d = 0;
                  try { d = e.target.getDuration() || 0; } catch (_) {}
                  CadenceYT.onReady(d);
                  syncTimer = setInterval(function() {
                    if (player && player.getCurrentTime) {
                      CadenceYT.onTimeSync(player.getCurrentTime());
                      reportDur();
                    }
                  }, 100);
                },
                onStateChange: function(e) {
                  var t = 0, d = 0;
                  try { t = player.getCurrentTime() || 0; } catch (_) {}
                  try { d = player.getDuration() || 0; } catch (_) {}
                  CadenceYT.onState(e.data, t, d);
                },
                onError: function(e) {
                  CadenceYT.onErrorCode(e && e.data ? e.data : -1);
                }
              }
            });
          }
          window.cadencePlay = function() { if (player && player.playVideo) player.playVideo(); };
          window.cadencePause = function() { if (player && player.pauseVideo) player.pauseVideo(); };
          window.cadenceSeek = function(s) { if (player && player.seekTo) player.seekTo(s, true); };
          window.cadenceRate = function(r) { if (player && player.setPlaybackRate) player.setPlaybackRate(r); };
          window.cadenceMute = function(m) {
            if (!player) return;
            try { if (m) player.mute(); else player.unMute(); } catch (_) {}
          };
          window.cadenceCleanup = function() {
            if (syncTimer) { clearInterval(syncTimer); syncTimer = null; }
          };
        </script>
        </body>
        </html>
        """.trimIndent()
    }

    companion object {
        fun thumbnailUrl(videoId: String): String =
            "https://img.youtube.com/vi/${videoId.replace(Regex("[^A-Za-z0-9_-]"), "")}/hqdefault.jpg"

        /** Extracts 11-character YouTube video ID from watch, youtu.be, embed, live, or shorts URLs. */
        fun extractVideoId(input: String): String? {
            val trimmed = input.trim()
            if (trimmed.matches(Regex("^[A-Za-z0-9_-]{11}$"))) return trimmed
            val patterns = listOf(
                Regex("""(?:youtube\.com/watch\?.*v=)([A-Za-z0-9_-]{11})"""),
                Regex("""(?:youtu\.be/)([A-Za-z0-9_-]{11})"""),
                Regex("""(?:youtube\.com/embed/)([A-Za-z0-9_-]{11})"""),
                Regex("""(?:youtube\.com/shorts/)([A-Za-z0-9_-]{11})"""),
                Regex("""(?:youtube\.com/live/)([A-Za-z0-9_-]{11})"""),
            )
            for (p in patterns) {
                val m = p.find(trimmed)
                if (m != null) return m.groupValues[1]
            }
            return null
        }

        /** Fetch real video title & author name using YouTube's public oEmbed endpoint (no API key required). */
        suspend fun fetchMetadata(videoId: String): VideoMetadata? = withContext(Dispatchers.IO) {
            val safeId = videoId.replace(Regex("[^A-Za-z0-9_-]"), "")
            val urlStr = "https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=$safeId&format=json"
            val conn = runCatching { URL(urlStr).openConnection() as HttpURLConnection }.getOrNull() ?: return@withContext null
            try {
                conn.connectTimeout = 5000
                conn.readTimeout = 5000
                conn.requestMethod = "GET"
                if (conn.responseCode != 200) return@withContext null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                VideoMetadata(
                    videoId = safeId,
                    title = json.optString("title").ifBlank { "YouTube Track" },
                    author = json.optString("author_name").ifBlank { "YouTube" },
                    thumbnailUrl = json.optString("thumbnail_url").ifBlank { thumbnailUrl(safeId) },
                )
            } catch (_: Exception) {
                null
            } finally {
                runCatching { conn.disconnect() }
            }
        }
    }
}
