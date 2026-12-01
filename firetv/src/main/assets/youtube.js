(function () {
  'use strict';

  var root = document.getElementById('player-root');
  var fallbackLink = document.getElementById('yt-fallback-link');
  var currentVideoId = '';
  var embedErrorReported = false;
  var embedReadyReported = false;
  var BLOCKED_EMBED_CODES = { 100: true, 101: true, 150: true, 152: true, 153: true };

  function updateFallbackHref(videoId) {
    if (!fallbackLink || !videoId) return;
    fallbackLink.href = 'https://www.youtube.com/watch?v=' + encodeURIComponent(videoId);
  }

  function notifyBridgeReady(videoId) {
    if (embedReadyReported || !videoId) return;
    embedReadyReported = true;
    try {
      if (window.MiTvYouTubeBridge && typeof window.MiTvYouTubeBridge.onEmbedReady === 'function') {
        window.MiTvYouTubeBridge.onEmbedReady(videoId);
      }
    } catch (_err) {
      // Ignore bridge errors during teardown.
    }
  }

  function notifyBridgeError(code) {
    var numericCode = Number(code);
    if (!BLOCKED_EMBED_CODES[numericCode] || embedErrorReported || !currentVideoId) {
      return;
    }
    embedErrorReported = true;
    try {
      if (window.MiTvYouTubeBridge && typeof window.MiTvYouTubeBridge.onEmbedError === 'function') {
        window.MiTvYouTubeBridge.onEmbedError(currentVideoId, numericCode);
      }
    } catch (_err) {
      // Ignore bridge errors during teardown.
    }
  }

  window.addEventListener('message', function (event) {
    if (!event || typeof event.data !== 'string') return;
    if (event.origin && event.origin.indexOf('youtube') === -1) return;
    try {
      var payload = JSON.parse(event.data);
      if (payload && payload.event === 'onError' && payload.info !== undefined) {
        notifyBridgeError(payload.info);
      }
    } catch (_err) {
      // Ignore non-JSON messages.
    }
  });

  function mountYouTubeIframe(videoId, forceReload) {
    if (!root || !videoId) return;
    if (!forceReload && currentVideoId === videoId && root.firstChild) return;

    currentVideoId = videoId;
    embedErrorReported = false;
    embedReadyReported = false;
    updateFallbackHref(videoId);
    root.innerHTML = '';

    var iframe = document.createElement('iframe');
    iframe.className = 'yt-frame';
    iframe.src = 'https://www.youtube.com/embed/' + encodeURIComponent(videoId) + '?autoplay=1&playsinline=1&rel=0';
    iframe.referrerPolicy = 'strict-origin-when-cross-origin';
    iframe.setAttribute('referrerpolicy', 'strict-origin-when-cross-origin');
    iframe.setAttribute(
      'allow',
      'accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share'
    );
    iframe.setAttribute('frameborder', '0');
    iframe.setAttribute('allowfullscreen', '');
    iframe.allowFullscreen = true;
    iframe.onload = function () {
      window.setTimeout(function () {
        if (currentVideoId === videoId) {
          notifyBridgeReady(videoId);
        }
      }, 280);
    };

    root.appendChild(iframe);
  }

  window.loadYouTubeVideo = function (videoId, forceReload) {
    mountYouTubeIframe(videoId, Boolean(forceReload));
  };

  window.cleanupYouTubePlayer = function () {
    currentVideoId = '';
    embedErrorReported = false;
    embedReadyReported = false;
    if (root) {
      root.innerHTML = '';
    }
  };

  var params = new URLSearchParams(window.location.search);
  var initialId = params.get('v');
  if (initialId) {
    mountYouTubeIframe(initialId, false);
  }
})();
