package cu.mtw.raat.ui.components

import android.annotation.SuppressLint
import android.content.Context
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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.ImageLoader
import cu.mtw.raat.R
import cu.mtw.raat.ui.theme.CrimsonBorder
import cu.mtw.raat.ui.theme.CrimsonBorderBright
import cu.mtw.raat.ui.theme.CrimsonMuted
import cu.mtw.raat.ui.theme.CrimsonPrimary
import cu.mtw.raat.ui.theme.CrimsonSurface
import cu.mtw.raat.ui.theme.FocusRingWhite
import cu.mtw.raat.ui.theme.ObsidianBgDeep
import cu.mtw.raat.ui.theme.RoseText
import cu.mtw.raat.ui.theme.RoseTextSecondary
import kotlinx.coroutines.delay

private const val FIRETV_EMBED_USER_AGENT =
  "Mozilla/5.0 (Linux; Android 9; AFTMM) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

private fun resolveFireTvEmbedUserAgent(context: Context): String {
  val raw = runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull().orEmpty()
  if (raw.isBlank()) return FIRETV_EMBED_USER_AGENT
  val chromeMajor = Regex("Chrome/(\\d+)").find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
  if (chromeMajor < 100) return FIRETV_EMBED_USER_AGENT
  return raw
    .replace("; wv)", ")")
    .replace("; wv ", " ")
    .replace(Regex("Version/\\d+\\.\\d+\\s*"), "")
    .trim()
}

private class TvEmbedLoadTracker {
  var lastUrl: String = ""
  var lastReloadNonce: Int = -1
  var lastLocalRetryNonce: Int = -1
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebEmbedPlayer(
  embedUrl: String,
  channelName: String = "",
  channelLogoUrl: String = "",
  channelFallbackLogoUrl: String = "",
  imageLoader: ImageLoader? = null,
  reloadNonce: Int = 0,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val loadTracker = remember { TvEmbedLoadTracker() }
  var hasLoadError by remember(embedUrl) { mutableStateOf(false) }
  var isEmbedBuffering by remember(embedUrl, reloadNonce) { mutableStateOf(true) }
  var localRetryNonce by remember(embedUrl) { mutableIntStateOf(0) }
  val retryFocusRequester = remember { FocusRequester() }

  LaunchedEffect(embedUrl, reloadNonce, localRetryNonce, isEmbedBuffering) {
    if (isEmbedBuffering) {
      delay(3_400L)
      isEmbedBuffering = false
    }
  }

  LaunchedEffect(hasLoadError) {
    if (hasLoadError) {
      runCatching { retryFocusRequester.requestFocus() }
    }
  }

  val resolvedUserAgent = remember(context) { resolveFireTvEmbedUserAgent(context) }

  val webView = remember(context) {
    WebView(context).apply {
      layoutParams = ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT,
      )
      setLayerType(View.LAYER_TYPE_NONE, null)
      setBackgroundColor(AndroidColor.TRANSPARENT)
      keepScreenOn = true
      isFocusable = false
      isFocusableInTouchMode = false
      descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS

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
        userAgentString = resolvedUserAgent
      }

      webChromeClient = object : WebChromeClient() {
        override fun getDefaultVideoPoster(): Bitmap =
          Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

        override fun onProgressChanged(view: WebView?, newProgress: Int) {
          if (newProgress >= 90) {
            isEmbedBuffering = false
          }
        }
      }

      webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(
          view: WebView?,
          request: WebResourceRequest?,
        ): Boolean {
          val scheme = request?.url?.scheme?.lowercase().orEmpty()
          return scheme != "http" && scheme != "https"
        }

        override fun onPageFinished(view: WebView?, url: String?) {
          isEmbedBuffering = false
          view?.evaluateJavascript(
            """
            (function() {
              try {
                if (document.documentElement) {
                  document.documentElement.style.backgroundColor = '#000000';
                  document.documentElement.style.overflow = 'hidden';
                  document.documentElement.style.width = '100%';
                  document.documentElement.style.height = '100%';
                }
                if (document.body) {
                  document.body.style.backgroundColor = '#000000';
                  document.body.style.overflow = 'hidden';
                  document.body.style.margin = '0';
                  document.body.style.width = '100%';
                  document.body.style.height = '100%';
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
            isEmbedBuffering = false
            hasLoadError = true
          }
        }
      }
    }
  }

  DisposableEffect(webView) {
    webView.onResume()
    webView.resumeTimers()
    onDispose {
      webView.stopLoading()
      webView.onPause()
      webView.loadUrl("about:blank")
      webView.clearHistory()
      webView.removeAllViews()
      webView.destroy()
    }
  }

  Box(modifier = modifier.background(Color.Black)) {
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
        isEmbedBuffering = true
        hasLoadError = false
        view.loadUrl(embedUrl)
      },
      modifier = Modifier.fillMaxSize(),
    )

    AnimatedVisibility(
      visible = isEmbedBuffering && !hasLoadError,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.fillMaxSize(),
    ) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(ObsidianBgDeep.copy(alpha = 0.94f)),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(14.dp),
          modifier = Modifier
            .clip(RoundedCornerShape(22.dp))
            .background(CrimsonSurface.copy(alpha = 0.88f))
            .border(1.dp, CrimsonBorder, RoundedCornerShape(22.dp))
            .padding(horizontal = 32.dp, vertical = 24.dp),
        ) {
          if (imageLoader != null && channelLogoUrl.isNotBlank()) {
            Box(
              modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = 0.95f))
                .padding(8.dp),
              contentAlignment = Alignment.Center,
            ) {
              TvChannelLogo(
                logoUrl = channelLogoUrl,
                fallbackLogoUrl = channelFallbackLogoUrl,
                name = channelName,
                imageLoader = imageLoader,
                modifier = Modifier.fillMaxSize(),
                fallbackIconSize = 30.dp,
              )
            }
          } else {
            MiTvBrandIcon(size = 42.dp, tint = CrimsonPrimary)
          }

          if (channelName.isNotBlank()) {
            Text(
              text = channelName,
              style = MaterialTheme.typography.titleMedium,
              color = RoseText,
              fontWeight = FontWeight.Bold,
            )
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            CircularProgressIndicator(
              color = CrimsonPrimary,
              strokeWidth = 3.dp,
              modifier = Modifier.size(22.dp),
            )
            Text(
              text = stringResource(R.string.connecting),
              style = MaterialTheme.typography.bodyMedium,
              color = RoseTextSecondary,
            )
          }
        }
      }
    }

    if (hasLoadError) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(ObsidianBgDeep.copy(alpha = 0.78f)),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          modifier = Modifier
            .widthIn(max = 500.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(CrimsonSurface.copy(alpha = 0.96f))
            .border(1.5.dp, CrimsonBorderBright, RoundedCornerShape(22.dp))
            .padding(horizontal = 28.dp, vertical = 22.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          MiTvBrandIcon(size = 40.dp, tint = CrimsonPrimary)
          Text(
            text = stringResource(R.string.channel_unavailable),
            style = MaterialTheme.typography.titleSmall,
            color = RoseText,
            textAlign = TextAlign.Center,
          )
          TvEmbedRetryPill(
            label = stringResource(R.string.retry),
            focusRequester = retryFocusRequester,
            onClick = {
              hasLoadError = false
              isEmbedBuffering = true
              localRetryNonce++
            },
          )
        }
      }
    }
  }
}

@Composable
private fun TvEmbedRetryPill(
  label: String,
  focusRequester: FocusRequester,
  onClick: () -> Unit,
) {
  var focused by remember { mutableStateOf(false) }

  Row(
    modifier = Modifier
      .height(48.dp)
      .clip(RoundedCornerShape(999.dp))
      .background(Brush.linearGradient(colors = listOf(CrimsonPrimary, CrimsonMuted)))
      .border(
        width = if (focused) 2.5.dp else 1.dp,
        color = if (focused) FocusRingWhite else CrimsonBorderBright,
        shape = RoundedCornerShape(999.dp),
      )
      .focusRequester(focusRequester)
      .onFocusChanged { focused = it.isFocused }
      .focusable()
      .clickable(onClick = onClick)
      .padding(horizontal = 24.dp)
      .testTag("firetv_web_embed_retry_button"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Icon(
      imageVector = Icons.Rounded.Refresh,
      contentDescription = null,
      tint = Color.White,
      modifier = Modifier.size(18.dp),
    )
    Text(
      text = label,
      style = MaterialTheme.typography.labelLarge,
      color = Color.White,
      fontWeight = FontWeight.Bold,
    )
  }
}
