package cu.mtw.raat.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.Keep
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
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
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.webkit.WebViewAssetLoader
import coil.ImageLoader
import cu.mtw.raat.R
import cu.mtw.raat.ui.theme.CrimsonBorder
import cu.mtw.raat.ui.theme.CrimsonBorderBright
import cu.mtw.raat.ui.theme.CrimsonMuted
import cu.mtw.raat.ui.theme.CrimsonPrimary
import cu.mtw.raat.ui.theme.CrimsonSurface
import cu.mtw.raat.ui.theme.CrimsonSurfaceHigh
import cu.mtw.raat.ui.theme.FocusRingWhite
import cu.mtw.raat.ui.theme.ObsidianBgDeep
import cu.mtw.raat.ui.theme.RoseText
import cu.mtw.raat.ui.theme.RoseTextSecondary
import kotlinx.coroutines.delay

private const val ASSET_DOMAIN = "androidplatform.net"
private const val JS_BRIDGE_NAME = "MiTvYouTubeBridge"
private val BLOCKED_EMBED_ERROR_CODES = setOf(100, 101, 150, 152, 153)

private const val FIRETV_USER_AGENT =
  "Mozilla/5.0 (Linux; Android 9; AFTMM) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

private const val MOBILE_USER_AGENT =
  "Mozilla/5.0 (Linux; Android 11; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

private fun resolveFireTvWebUserAgent(context: Context): String {
  val raw = runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull().orEmpty()
  if (raw.isBlank()) return FIRETV_USER_AGENT
  val chromeMajor = Regex("Chrome/(\\d+)").find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
  if (chromeMajor < 100) return FIRETV_USER_AGENT
  return raw
    .replace("; wv)", ")")
    .replace("; wv ", " ")
    .replace(Regex("Version/\\d+\\.\\d+\\s*"), "")
    .trim()
}

@Keep
private class YouTubeBridge(
  private val onEmbedReadyCallback: (String) -> Unit,
  private val onEmbedBlocked: (String, Int) -> Unit,
) {
  @Keep
  @JavascriptInterface
  fun onEmbedReady(videoId: String) {
    onEmbedReadyCallback(videoId)
  }

  @Keep
  @JavascriptInterface
  fun onEmbedError(videoId: String, errorCode: Int) {
    if (errorCode in BLOCKED_EMBED_ERROR_CODES) {
      onEmbedBlocked(videoId, errorCode)
    }
  }
}

private class WebViewLoadTracker {
  var lastVideoId: String = ""
  var lastReloadNonce: Int = -1
  var lastLocalRetryNonce: Int = -1
  var usingMobileFallback: Boolean = false
  var isAssetPageLoaded: Boolean = false
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeAssetWebPlayer(
  videoId: String,
  channelName: String = "",
  channelLogoUrl: String = "",
  channelFallbackLogoUrl: String = "",
  imageLoader: ImageLoader? = null,
  reloadNonce: Int = 0,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val currentVideoId by rememberUpdatedState(videoId)
  val assetLoader = remember(context) {
    WebViewAssetLoader.Builder()
      .setDomain(ASSET_DOMAIN)
      .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
      .build()
  }

  val loadTracker = remember { WebViewLoadTracker() }
  var hasLoadError by remember(videoId) { mutableStateOf(false) }
  var isEmbedBuffering by remember(videoId, reloadNonce) { mutableStateOf(true) }
  var localRetryNonce by remember(videoId) { mutableIntStateOf(0) }
  var customFullscreenView by remember { mutableStateOf<View?>(null) }
  var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

  val retryFocusRequester = remember { FocusRequester() }

  // Ensure buffering overlay clears cleanly once player loads or after safety timeout
  LaunchedEffect(videoId, reloadNonce, localRetryNonce, isEmbedBuffering) {
    if (isEmbedBuffering) {
      delay(3_200L)
      isEmbedBuffering = false
    }
  }

  val resolvedUserAgent = remember(context) { resolveFireTvWebUserAgent(context) }

  val chromeClient = remember {
    object : WebChromeClient() {
      override fun getDefaultVideoPoster(): Bitmap =
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

      override fun onProgressChanged(view: WebView?, newProgress: Int) {
        if (loadTracker.usingMobileFallback && newProgress >= 90) {
          isEmbedBuffering = false
        }
      }

      override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
        if (view == null) {
          callback?.onCustomViewHidden()
          return
        }
        if (customFullscreenView != null) {
          callback?.onCustomViewHidden()
          return
        }
        customFullscreenView = view
        customViewCallback = callback
      }

      override fun onHideCustomView() {
        val callback = customViewCallback
        customFullscreenView = null
        customViewCallback = null
        runCatching { callback?.onCustomViewHidden() }
      }
    }
  }

  val webView = remember(context, assetLoader) {
    WebView(context).apply {
      layoutParams = ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT,
      )
      // Use LAYER_TYPE_NONE (standard hardware-accelerated window compositing) instead of
      // LAYER_TYPE_HARDWARE, which creates an offscreen FBO that breaks WebView <video> frames on FireTV.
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

      addJavascriptInterface(
        YouTubeBridge(
          onEmbedReadyCallback = { readyId ->
            post {
              if (readyId == currentVideoId || readyId.isBlank()) {
                isEmbedBuffering = false
              }
            }
          },
          onEmbedBlocked = { blockedVideoId, _ ->
            post {
              val targetId = blockedVideoId.ifBlank { currentVideoId }
              if (targetId.isNotBlank() && !loadTracker.usingMobileFallback) {
                loadTracker.usingMobileFallback = true
                loadTracker.isAssetPageLoaded = false
                hasLoadError = false
                isEmbedBuffering = true
                settings.userAgentString = MOBILE_USER_AGENT
                loadUrl("https://m.youtube.com/watch?v=${Uri.encode(targetId)}")
              }
            }
          },
        ),
        JS_BRIDGE_NAME,
      )

      webChromeClient = chromeClient
      webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(
          view: WebView?,
          request: WebResourceRequest?,
        ): Boolean {
          val url = request?.url ?: return false
          val scheme = url.scheme?.lowercase().orEmpty()
          if (scheme != "http" && scheme != "https") return true

          val host = url.host?.lowercase().orEmpty()
          val path = url.path.orEmpty()
          val isBackupExternalWatch =
            !loadTracker.usingMobileFallback &&
              (host.endsWith("youtube.com") || host == "youtu.be") &&
              !path.startsWith("/embed/")
          if (isBackupExternalWatch && request.isForMainFrame) {
            runCatching {
              context.startActivity(
                Intent(Intent.ACTION_VIEW, url).apply {
                  addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
              )
            }
            return true
          }
          return false
        }

        override fun shouldInterceptRequest(
          view: WebView,
          request: WebResourceRequest,
        ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)

        override fun onPageFinished(view: WebView?, url: String?) {
          if (url?.startsWith("https://$ASSET_DOMAIN/assets/youtube.html") == true) {
            loadTracker.isAssetPageLoaded = true
          }
          if (loadTracker.usingMobileFallback) {
            isEmbedBuffering = false
          }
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

  BackHandler(enabled = customFullscreenView != null) {
    chromeClient.onHideCustomView()
  }

  LaunchedEffect(hasLoadError) {
    if (hasLoadError) {
      runCatching { retryFocusRequester.requestFocus() }
    }
  }

  DisposableEffect(webView) {
    webView.onResume()
    webView.resumeTimers()
    onDispose {
      runCatching { chromeClient.onHideCustomView() }
      runCatching { webView.evaluateJavascript("window.cleanupYouTubePlayer && window.cleanupYouTubePlayer();", null) }
      runCatching { webView.removeJavascriptInterface(JS_BRIDGE_NAME) }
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
        if (videoId.isBlank()) return@AndroidView
        val videoChanged = loadTracker.lastVideoId != videoId
        val explicitReload =
          (loadTracker.lastReloadNonce != -1 && loadTracker.lastReloadNonce != reloadNonce) ||
            (loadTracker.lastLocalRetryNonce != -1 && loadTracker.lastLocalRetryNonce != localRetryNonce)

        if (!videoChanged && !explicitReload) {
          return@AndroidView
        }

        loadTracker.lastVideoId = videoId
        loadTracker.lastReloadNonce = reloadNonce
        loadTracker.lastLocalRetryNonce = localRetryNonce
        loadTracker.usingMobileFallback = false
        isEmbedBuffering = true
        hasLoadError = false
        view.settings.userAgentString = resolvedUserAgent

        val targetUrl = "https://$ASSET_DOMAIN/assets/youtube.html?v=${Uri.encode(videoId)}"
        val current = view.url.orEmpty()
        if (
          loadTracker.isAssetPageLoaded &&
          current.startsWith("https://$ASSET_DOMAIN/assets/youtube.html") &&
          !explicitReload
        ) {
          val sanitized = videoId.replace("'", "")
          view.evaluateJavascript("window.loadYouTubeVideo && window.loadYouTubeVideo('$sanitized', false);", null)
        } else {
          loadTracker.isAssetPageLoaded = false
          view.loadUrl(targetUrl)
        }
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

    // Visual loading scrim prevents staring at a black screen while YouTube iframe warms up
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
            text = stringResource(R.string.youtube_load_error),
            style = MaterialTheme.typography.titleSmall,
            color = RoseText,
            textAlign = TextAlign.Center,
          )
          Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            YouTubeActionPill(
              label = stringResource(R.string.retry),
              icon = {
                Icon(
                  imageVector = Icons.Rounded.Refresh,
                  contentDescription = null,
                  tint = Color.White,
                  modifier = Modifier.size(18.dp),
                )
              },
              isPrimary = true,
              focusRequester = retryFocusRequester,
              testTag = "youtube_retry_button",
              onClick = {
                hasLoadError = false
                isEmbedBuffering = true
                loadTracker.usingMobileFallback = false
                localRetryNonce++
              },
            )
            YouTubeActionPill(
              label = stringResource(R.string.youtube_open_external),
              icon = {
                Icon(
                  imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                  contentDescription = null,
                  tint = Color.White,
                  modifier = Modifier.size(18.dp),
                )
              },
              isPrimary = false,
              testTag = "youtube_external_button",
              onClick = {
                runCatching {
                  val intent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.youtube.com/watch?v=${Uri.encode(videoId)}"),
                  ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                  }
                  context.startActivity(intent)
                }
              },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun YouTubeActionPill(
  label: String,
  icon: @Composable () -> Unit,
  isPrimary: Boolean,
  focusRequester: FocusRequester? = null,
  testTag: String,
  onClick: () -> Unit,
) {
  var focused by remember { mutableStateOf(false) }

  Row(
    modifier = Modifier
      .height(48.dp)
      .clip(RoundedCornerShape(999.dp))
      .background(
        when {
          isPrimary -> Brush.linearGradient(colors = listOf(CrimsonPrimary, CrimsonMuted))
          focused -> Brush.linearGradient(colors = listOf(CrimsonSurfaceHigh, CrimsonSurface))
          else -> Brush.linearGradient(colors = listOf(Color(0xFF2B0E14), Color(0xFF1F090D)))
        },
      )
      .border(
        width = if (focused) 2.5.dp else 1.dp,
        color = if (focused) FocusRingWhite else CrimsonBorderBright,
        shape = RoundedCornerShape(999.dp),
      )
      .let { base ->
        if (focusRequester != null) base.focusRequester(focusRequester) else base
      }
      .onFocusChanged { focused = it.isFocused }
      .focusable()
      .clickable(onClick = onClick)
      .padding(horizontal = 20.dp)
      .testTag(testTag),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    icon()
    Text(
      text = label,
      style = MaterialTheme.typography.labelLarge,
      color = Color.White,
      fontWeight = FontWeight.Bold,
    )
  }
}
