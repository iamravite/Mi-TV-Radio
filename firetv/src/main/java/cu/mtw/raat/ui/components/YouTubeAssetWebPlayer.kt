package cu.mtw.raat.ui.components

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader

private const val ASSET_DOMAIN = "androidplatform.net"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeAssetWebPlayer(
  videoId: String,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val assetLoader = remember(context) {
    WebViewAssetLoader.Builder()
      .setDomain(ASSET_DOMAIN)
      .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
      .build()
  }

  val webView = remember(context, assetLoader) {
    WebView(context).apply {
      layoutParams = ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT,
      )
      setBackgroundColor(AndroidColor.BLACK)
      keepScreenOn = true
      isFocusable = false
      isFocusableInTouchMode = false
      descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS

      settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        mediaPlaybackRequiresUserGesture = false
        allowFileAccess = false
        allowContentAccess = false
        loadWithOverviewMode = true
        useWideViewPort = true
        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        userAgentString =
          "Mozilla/5.0 (Linux; Android 9; AFTMM) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
      }

      webChromeClient = WebChromeClient()
      webViewClient = object : WebViewClient() {
        override fun shouldInterceptRequest(
          view: WebView,
          request: WebResourceRequest,
        ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)
      }
    }
  }

  DisposableEffect(webView) {
    onDispose {
      webView.stopLoading()
      webView.loadUrl("about:blank")
      webView.destroy()
    }
  }

  AndroidView(
    factory = { webView },
    update = { view ->
      val targetUrl = "https://$ASSET_DOMAIN/assets/youtube.html?v=${android.net.Uri.encode(videoId)}"
      val current = view.url.orEmpty()
      if (current.startsWith("https://$ASSET_DOMAIN/assets/youtube.html")) {
        val sanitized = videoId.replace("'", "")
        view.evaluateJavascript("window.loadYouTubeVideo && window.loadYouTubeVideo('$sanitized');", null)
      } else {
        view.loadUrl(targetUrl)
      }
    },
    modifier = modifier,
  )
}
