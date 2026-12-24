package com.sabrothers.fittrack

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Owns one WebView running YouTube's official IFrame player. The same view is reused everywhere it is shown,
 * so playback doesn't restart when the player moves between its small and full-screen layouts.
 */
class YouTubeController(private val context: Context, private val onEvent: (Event) -> Unit) {
    sealed interface Event {
        /** 0 ended, 1 playing, 2 paused, 3 buffering. */
        data class State(val code: Int) : Event
        data class Time(val elapsed: Double, val duration: Double) : Event
        /** 101 and 150 mean embedding isn't allowed. */
        data class Error(val code: Int) : Event
        data object Offline : Event
    }

    private val main = Handler(Looper.getMainLooper())
    // YouTube asks embedded players to identify the app through the page's origin.
    private val origin = "https://" + context.packageName
    /** Compose state, so the screen picks up a replacement view. */
    private var web by mutableStateOf<WebView?>(null)
    private var loaded = false
    private var ready = false
    private var pending: String? = null

    @Suppress("unused") // called from the page
    private inner class Bridge {
        @JavascriptInterface fun ready() = post {
            ready = true
            pending?.let { js("loadVideo('$it')") }
            pending = null
        }
        @JavascriptInterface fun state(code: Int) = post { onEvent(Event.State(code)) }
        @JavascriptInterface fun time(t: Double, d: Double) = post { onEvent(Event.Time(t, d)) }
        @JavascriptInterface fun error(code: Int) = post { onEvent(Event.Error(code)) }
        @JavascriptInterface fun offline() = post {
            drop() // load the page afresh next time
            onEvent(Event.Offline)
        }
        private fun post(block: () -> Unit) { main.post(block) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun view(): WebView = web ?: WebView(context).apply {
        web = this
        setBackgroundColor(Color.BLACK)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        addJavascriptInterface(Bridge(), "app")
        webViewClient = object : WebViewClient() {
            // "Watch on YouTube" and channel links open outside the player.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.isForMainFrame) app.openUrl(request.url.toString())
                return request.isForMainFrame
            }
        }
    }

    /** Puts the video in [container]. */
    fun attach(container: FrameLayout) {
        val v = view()
        if (v.parent === container) return
        (v.parent as? ViewGroup)?.removeView(v)
        container.addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    fun load(videoId: String) {
        if (ready) return js("loadVideo('$videoId')")
        pending = videoId
        val v = view()
        if (loaded) return
        loaded = true
        v.loadDataWithBaseURL(origin, page(), "text/html", "utf-8", null)
    }

    fun play() = js("playVideo()")
    fun pause() = js("pauseVideo()")
    fun stop() {
        pending = null
        js("stopVideo()")
    }
    fun seek(seconds: Double) = js("seekTo($seconds)")

    private fun js(code: String) { if (ready) web?.evaluateJavascript(code, null) }

    private fun drop() {
        web?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        web = null
        ready = false
        loaded = false
        pending = null
    }

    private fun page() = """
        <!DOCTYPE html><html><head>
        <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no">
        <meta name="referrer" content="strict-origin-when-cross-origin">
        <style>
          html, body { margin: 0; background: #000; height: 100%; overflow: hidden; }
          #player { position: absolute; inset: 0; width: 100%; height: 100%; }
        </style></head><body><div id="player"></div>
        <script>
          var player, tag = document.createElement('script');
          tag.src = 'https://www.youtube.com/iframe_api';
          tag.onerror = function () { app.offline(); };
          document.head.appendChild(tag);
          function onYouTubeIframeAPIReady() {
            player = new YT.Player('player', {
              width: '100%', height: '100%',
              playerVars: { playsinline: 1, autoplay: 1, controls: 1, rel: 0, fs: 0, origin: '$origin' },
              events: {
                onReady: function () { app.ready(); },
                onStateChange: function (e) { app.state(e.data); },
                onError: function (e) { app.error(e.data); }
              }
            });
            setInterval(function () {
              if (player && player.getCurrentTime) app.time(player.getCurrentTime() || 0, player.getDuration() || 0);
            }, 500);
          }
          function loadVideo(id) { player.loadVideoById(id); }
          function playVideo() { player.playVideo(); }
          function pauseVideo() { player.pauseVideo(); }
          function stopVideo() { player.stopVideo(); }
          function seekTo(s) { player.seekTo(s, true); }
        </script></body></html>
    """.trimIndent()
}
