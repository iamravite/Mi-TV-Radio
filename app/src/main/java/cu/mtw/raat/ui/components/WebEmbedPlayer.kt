package cu.mtw.raat.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cu.mtw.raat.R
import cu.mtw.raat.ui.theme.CrimsonDeep
import cu.mtw.raat.ui.theme.CrimsonPrimary
import cu.mtw.raat.ui.theme.ObsidianBgDeep
import cu.mtw.raat.ui.theme.RoseText
import kotlinx.coroutines.delay

private const val MOBILE_EMBED_USER_AGENT =
  "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

private class EmbedLoadTracker {
  var lastUrl: String = ""
  var lastReloadNonce: Int = -1
  var lastLocalRetryNonce: Int = -1
}

private class BackgroundPlayWebView(context: android.content.Context) : WebView(context) {
  override fun onWindowVisibilityChanged(visibility: Int) {
    if (visibility != View.GONE) {
      super.onWindowVisibilityChanged(visibility)
    }
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebEmbedPlayer(
  embedUrl: String,
  reloadNonce: Int = 0,
  shouldPlay: Boolean = true,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val loadTracker = remember { EmbedLoadTracker() }

  var isBuffering by remember(embedUrl, reloadNonce) { mutableStateOf(true) }
  var hasLoadError by remember(embedUrl, reloadNonce) { mutableStateOf(false) }
  var localRetryNonce by remember(embedUrl) { mutableIntStateOf(0) }
  var customFullscreenView by remember { mutableStateOf<View?>(null) }
  var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

  LaunchedEffect(embedUrl, reloadNonce, localRetryNonce, isBuffering) {
    if (isBuffering) {
      delay(3_600L)
      isBuffering = false
    }
  }

  val chromeClient = remember {
    object : WebChromeClient() {
      override fun getDefaultVideoPoster(): Bitmap =
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

      override fun onProgressChanged(view: WebView?, newProgress: Int) {
        if (newProgress >= 90) {
          isBuffering = false
        }
      }

      override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
        if (view == null || customFullscreenView != null) {
          callback?.onCustomViewHidden()
          return
        }
        customFullscreenView = view
        customViewCallback = callback
      }

      override fun onHideCustomView() {
        val cb = customViewCallback
        customFullscreenView = null
        customViewCallback = null
        runCatching { cb?.onCustomViewHidden() }
      }
    }
  }

  val webView = remember(context) {
    BackgroundPlayWebView(context).apply {
      layoutParams = ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT,
      )
      setLayerType(View.LAYER_TYPE_NONE, null)
      setBackgroundColor(AndroidColor.TRANSPARENT)
      keepScreenOn = true
      isVerticalScrollBarEnabled = false
      isHorizontalScrollBarEnabled = false

      val webViewInstance = this
      runCatching {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webViewInstance, true)
      }

      settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        databaseEnabled = true
        mediaPlaybackRequiresUserGesture = false
        allowFileAccess = false
        allowContentAccess = false
        loadWithOverviewMode = true
        useWideViewPort = true
        cacheMode = WebSettings.LOAD_DEFAULT
        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        userAgentString = MOBILE_EMBED_USER_AGENT
      }

      webChromeClient = chromeClient
      webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(
          view: WebView?,
          request: WebResourceRequest?,
        ): Boolean {
          val scheme = request?.url?.scheme?.lowercase().orEmpty()
          return scheme != "http" && scheme != "https"
        }

        override fun onPageFinished(view: WebView?, url: String?) {
          isBuffering = false
          view?.evaluateJavascript(
            """
            (function() {
              try {
                if (document.documentElement) {
                  document.documentElement.style.backgroundColor = '#000000';
                  document.documentElement.style.overflow = 'hidden';
                }
                if (document.body) {
                  document.body.style.backgroundColor = '#000000';
                  document.body.style.overflow = 'hidden';
                  document.body.style.margin = '0';
                }
                var v = document.querySelector('video');
                if (v && v.paused) {
                  v.play().catch(function() {});
                }
              } catch (_) {}
            })();
            """.trimIndent(),
            null,
          )
        }

        override fun onReceivedError(
          view: WebView,
          request: WebResourceRequest,
          error: WebResourceError,
        ) {
          if (request.isForMainFrame) {
            isBuffering = false
            hasLoadError = true
          }
        }
      }
    }
  }

  BackHandler(enabled = customFullscreenView != null) {
    chromeClient.onHideCustomView()
  }

  LaunchedEffect(shouldPlay, webView) {
    val js = if (shouldPlay) {
      "(function(){try{document.querySelectorAll('video,audio').forEach(function(m){if(m.paused)m.play().catch(function(){});});}catch(_){}})();"
    } else {
      "(function(){try{document.querySelectorAll('video,audio').forEach(function(m){if(!m.paused)m.pause();});}catch(_){}})();"
    }
    runCatching { webView.evaluateJavascript(js, null) }
  }

  DisposableEffect(webView) {
    webView.onResume()
    webView.resumeTimers()
    onDispose {
      runCatching { chromeClient.onHideCustomView() }
      webView.stopLoading()
      webView.onPause()
      webView.loadUrl("about:blank")
      webView.clearHistory()
      webView.removeAllViews()
      webView.destroy()
    }
  }

  Box(modifier = modifier.background(androidx.compose.ui.graphics.Color.Black)) {
    AndroidView(
      factory = { webView },
      update = { view ->
        if (embedUrl.isBlank()) return@AndroidView
        val urlChanged = loadTracker.lastUrl != embedUrl
        val explicitReload =
          (loadTracker.lastReloadNonce != -1 && loadTracker.lastReloadNonce != reloadNonce) ||
            (loadTracker.lastLocalRetryNonce != -1 && loadTracker.lastLocalRetryNonce != localRetryNonce)

        if (!urlChanged && !explicitReload) return@AndroidView

        loadTracker.lastUrl = embedUrl
        loadTracker.lastReloadNonce = reloadNonce
        loadTracker.lastLocalRetryNonce = localRetryNonce
        isBuffering = true
        hasLoadError = false
        view.loadUrl(embedUrl)
      },
      modifier = Modifier.fillMaxSize(),
    )

    customFullscreenView?.let { fsView ->
      AndroidView(
        factory = { ctx ->
          FrameLayout(ctx).apply {
            setBackgroundColor(AndroidColor.BLACK)
            (fsView.parent as? ViewGroup)?.removeView(fsView)
            addView(
              fsView,
              FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
              ),
            )
          }
        },
        modifier = Modifier.fillMaxSize(),
      )
    }

    AnimatedVisibility(
      visible = isBuffering && !hasLoadError,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.fillMaxSize(),
    ) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(ObsidianBgDeep.copy(alpha = 0.80f)),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          CircularProgressIndicator(
            modifier = Modifier.size(40.dp),
            color = CrimsonPrimary,
            strokeWidth = 3.dp,
          )
          Text(
            text = stringResource(R.string.connecting),
            style = MaterialTheme.typography.bodyMedium,
            color = RoseText,
          )
        }
      }
    }

    if (hasLoadError) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(ObsidianBgDeep.copy(alpha = 0.90f))
          .padding(20.dp),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = stringResource(R.string.channel_unavailable),
            style = MaterialTheme.typography.bodyMedium,
            color = CrimsonPrimary,
            textAlign = TextAlign.Center,
          )
          Button(
            onClick = {
              hasLoadError = false
              isBuffering = true
              localRetryNonce++
            },
            colors = ButtonDefaults.buttonColors(containerColor = CrimsonDeep),
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.testTag("web_embed_retry_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Refresh,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = stringResource(R.string.retry))
          }
        }
      }
    }
  }
}
