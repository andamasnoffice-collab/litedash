package com.irvingguerra.litedash

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.irvingguerra.litedash.core.ui.Label
import com.irvingguerra.litedash.core.ui.Typography

/**
 * YouTube search and official embedded playback.
 * Search results stay on YouTube; selected watch links are opened in the official IFrame player.
 * Video playback is paused and covered whenever the vehicle speed exceeds the parked threshold.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YoutubeTile(modifier: Modifier = Modifier, moving: Boolean) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var currentId by rememberSaveable { mutableStateOf<String?>(null) }
    var videoTitle by rememberSaveable { mutableStateOf("") }
    var channel by rememberSaveable { mutableStateOf("") }
    var playerState by rememberSaveable { mutableStateOf(-1) }
    val movingNow by rememberUpdatedState(moving)
    val preferences = remember(context) {
        context.getSharedPreferences("litedash_youtube_widget", Context.MODE_PRIVATE)
    }
    val favorites = remember(preferences) {
        mutableStateListOf<String>().apply {
            addAll(preferences.getStringSet("favorites", emptySet()).orEmpty())
        }
    }
    val webViewRef = remember { mutableStateOf<WebView?>(null) }

    val bridge = remember {
        YoutubePlayerBridge(
            onVideoInfo = { id, title, author ->
                currentId = id
                videoTitle = title
                channel = author
            },
            onPlayerState = { playerState = it },
        )
    }

    fun openVideo(id: String, view: WebView? = webViewRef.value) {
        if (movingNow || !id.matches(Regex("[A-Za-z0-9_-]{11}"))) return
        currentId = id
        videoTitle = ""
        channel = ""
        playerState = -1
        view?.addJavascriptInterface(bridge, "AndroidBridge")
        view?.loadDataWithBaseURL(
            "https://www.youtube.com",
            youtubePlayerHtml(id),
            "text/html",
            "UTF-8",
            null,
        )
    }

    fun searchVideos() {
        val term = query.trim()
        if (moving || term.isEmpty()) return
        val view = webViewRef.value ?: return
        view.removeJavascriptInterface("AndroidBridge")
        currentId = null
        videoTitle = ""
        channel = ""
        playerState = -1
        view.loadUrl("https://www.youtube.com/results?search_query=" + Uri.encode(term))
    }

    fun toggleFavorite() {
        val id = currentId ?: return
        if (favorites.contains(id)) favorites.remove(id) else favorites.add(id)
        preferences.edit().putStringSet("favorites", favorites.toSet()).apply()
    }

    LaunchedEffect(moving) {
        if (moving) webViewRef.value?.evaluateJavascript(
            "try { if (window.player && player.pauseVideo) player.pauseVideo(); } catch (e) {}",
            null,
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef.value?.apply {
                stopLoading()
                removeJavascriptInterface("AndroidBridge")
                destroy()
            }
            webViewRef.value = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF15191F))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = Typography.body.copy(color = Color.White),
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF303741))
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                decorationBox = { inner ->
                    Box {
                        if (query.isEmpty()) {
                            Label(
                                androidx.compose.ui.res.stringResource(R.string.youtube_search_hint),
                                Typography.body,
                                Color(0xFFADB7C3),
                                maxLines = 1,
                            )
                        }
                        inner()
                    }
                },
            )
            Label(
                androidx.compose.ui.res.stringResource(R.string.youtube_search),
                Typography.body,
                Color.White,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFFB3261E))
                    .clickable(enabled = !moving) { searchVideos() }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            )
            if (currentId != null) {
                Label(
                    if (favorites.contains(currentId)) "★" else "☆",
                    Typography.body,
                    Color(0xFFFFD166),
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF303741))
                        .clickable(enabled = !moving) { toggleFavorite() }
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                )
            }
            if (favorites.isNotEmpty()) {
                Label(
                    "★ ${favorites.size}",
                    Typography.body,
                    Color(0xFFFFD166),
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF303741))
                        .clickable(enabled = !moving) { openVideo(favorites.last()) }
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            if (videoTitle.isNotBlank()) {
                Label(videoTitle, Typography.body, Color.White, maxLines = 1, modifier = Modifier.fillMaxWidth())
                if (channel.isNotBlank()) {
                    Label(channel, Typography.body, Color(0xFFADB7C3), maxLines = 1, modifier = Modifier.fillMaxWidth())
                }
            } else if (currentId == null) {
                Label(
                    androidx.compose.ui.res.stringResource(R.string.youtube_no_video),
                    Typography.body,
                    Color(0xFFADB7C3),
                    maxLines = 1,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Label(
                    if (playerState == 1) "Reproduciendo" else if (playerState == 2) "En pausa" else "Cargando video…",
                    Typography.body,
                    Color(0xFFADB7C3),
                    maxLines = 1,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.Black),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        webViewRef.value = this
                        setBackgroundColor(android.graphics.Color.BLACK)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        settings.setSupportMultipleWindows(false)
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) settings.safeBrowsingEnabled = true
                        isVerticalScrollBarEnabled = false
                        isHorizontalScrollBarEnabled = false
                        webChromeClient = YoutubeFullscreenChromeClient(ctx)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean {
                                val uri = request?.url ?: return false
                                val host = uri.host.orEmpty().lowercase()
                                val youtubeHost = host == "youtu.be" || host.endsWith(".youtube.com") || host == "youtube.com"
                                if (!youtubeHost) return true
                                val id = youtubeVideoId(uri)
                                if (id != null) {
                                    openVideo(id, view)
                                    return true
                                }
                                return false
                            }
                        }
                    }
                },
                update = { webViewRef.value = it },
            )

            if (moving) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xF20B0E12)),
                    contentAlignment = Alignment.Center,
                ) {
                    Label(
                        androidx.compose.ui.res.stringResource(R.string.youtube_parked),
                        Typography.body,
                        Color.White,
                        maxLines = 3,
                        modifier = Modifier.padding(18.dp),
                    )
                }
            }
        }
    }
}

private fun youtubeVideoId(uri: Uri): String? {
    val host = uri.host.orEmpty().lowercase()
    val path = uri.pathSegments
    val id = when {
        host == "youtu.be" -> path.firstOrNull()
        path.firstOrNull() == "watch" -> uri.getQueryParameter("v")
        path.firstOrNull() == "shorts" -> path.getOrNull(1)
        path.firstOrNull() == "live" -> path.getOrNull(1)
        else -> null
    }
    return id?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
}

private fun youtubePlayerHtml(videoId: String): String = """
<!doctype html>
<html>
<head>
<meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no">
<style>
html,body,#player{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden}
</style>
</head>
<body>
<div id="player"></div>
<script>
var player;
function onYouTubeIframeAPIReady() {
  player = new YT.Player('player', {
    width: '100%',
    height: '100%',
    videoId: '$videoId',
    playerVars: { playsinline: 1, rel: 0, controls: 1, autoplay: 0, origin: 'https://www.youtube.com' },
    events: {
      onReady: function() { sendVideoInfo(); },
      onStateChange: function(event) {
        sendVideoInfo();
        if (window.AndroidBridge) AndroidBridge.onState(event.data);
      }
    }
  });
}
function sendVideoInfo() {
  try {
    var data = player && player.getVideoData ? player.getVideoData() : null;
    if (data && window.AndroidBridge) AndroidBridge.onInfo(data.video_id || '$videoId', data.title || '', data.author || '');
  } catch (e) {}
}
</script>
<script src="https://www.youtube.com/iframe_api"></script>
</body>
</html>
""".trimIndent()

private class YoutubePlayerBridge(
    private val onVideoInfo: (String, String, String) -> Unit,
    private val onPlayerState: (Int) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onInfo(videoId: String, title: String, author: String) {
        main.post { onVideoInfo(videoId, title, author) }
    }

    @JavascriptInterface
    fun onState(state: Int) {
        main.post { onPlayerState(state) }
    }
}

private class YoutubeFullscreenChromeClient(context: Context) : WebChromeClient() {
    private val activity = context.findActivity()
    private var customView: View? = null
    private var customCallback: CustomViewCallback? = null

    override fun onShowCustomView(view: View, callback: CustomViewCallback) {
        val decor = activity?.window?.decorView as? ViewGroup
        if (decor == null) {
            callback.onCustomViewHidden()
            return
        }
        customView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        customView = view
        customCallback = callback
        decor.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    override fun onHideCustomView() {
        customView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        customView = null
        customCallback?.onCustomViewHidden()
        customCallback = null
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
