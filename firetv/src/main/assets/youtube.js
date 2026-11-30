(function () {
  'use strict';

  var root = document.getElementById('player-root');
  var currentVideoId = '';
  var embedErrorReported = false;
  var ytPlayer = null;
  var apiRequested = false;
  var BLOCKED_EMBED_CODES = { 100: true, 101: true, 150: true, 152: true, 153: true };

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
      // Ignore bridge error if WebView is already tearing down.
    }
  }

  function ensureYouTubeIframeApi() {
    if (apiRequested || (window.YT && typeof window.YT.Player === 'function')) {
      return;
    }
    apiRequested = true;
    var tag = document.createElement('script');
    tag.src = 'https://www.youtube.com/iframe_api';
    tag.async = true;
    var firstScript = document.getElementsByTagName('script')[0];
    if (firstScript && firstScript.parentNode) {
      firstScript.parentNode.insertBefore(tag, firstScript);
    } else {
      document.head.appendChild(tag);
    }
  }

  function attachYtPlayer(iframeId) {
    if (!(window.YT && typeof window.YT.Player === 'function')) {
      return;
    }
    try {
      if (ytPlayer && typeof ytPlayer.destroy === 'function') {
        ytPlayer.destroy();
      }
    } catch (_err) {
      // Ignore cleanup error
    }
    try {
      ytPlayer = new window.YT.Player(iframeId, {
        events: {
          onError: function (event) {
            if (event && event.data !== undefined) {
              notifyBridgeError(event.data);
            }
          }
        }
      });
    } catch (_err) {
      // Fallback postMessage listener below still handles onError events.
    }
  }

  window.onYouTubeIframeAPIReady = function () {
    var iframe = document.getElementById('yt-embed-frame');
    if (iframe) {
      attachYtPlayer('yt-embed-frame');
    }
  };

  window.addEventListener('message', function (event) {
    if (!event || typeof event.data !== 'string') return;
    if (event.origin && event.origin.indexOf('youtube') === -1) return;
    try {
      var payload = JSON.parse(event.data);
      if (payload && payload.event === 'onError' && payload.info !== undefined) {
        notifyBridgeError(payload.info);
      }
    } catch (_err) {
      // Non-JSON postMessage ignored.
    }
  });

  function mountYouTubeIframe(videoId, forceReload) {
    if (!root || !videoId) return;
    if (!forceReload && currentVideoId === videoId && root.firstChild) return;

    currentVideoId = videoId;
    embedErrorReported = false;
    try {
      if (ytPlayer && typeof ytPlayer.destroy === 'function') {
        ytPlayer.destroy();
      }
    } catch (_err) {}
    ytPlayer = null;
    root.innerHTML = '';

    var originParam = encodeURIComponent(window.location.origin || 'https://androidplatform.net');
    var iframe = document.createElement('iframe');
    iframe.id = 'yt-embed-frame';
    iframe.className = 'yt-frame';
    iframe.src =
      'https://www.youtube.com/embed/' +
      encodeURIComponent(videoId) +
      '?autoplay=1&playsinline=1&rel=0&enablejsapi=1&origin=' +
      originParam;
    iframe.referrerPolicy = 'strict-origin-when-cross-origin';
    iframe.setAttribute('referrerpolicy', 'strict-origin-when-cross-origin');
    iframe.setAttribute(
      'allow',
      'accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share'
    );
    iframe.setAttribute('allowfullscreen', '');
    iframe.allowFullscreen = true;

    iframe.addEventListener('load', function () {
      if (window.YT && typeof window.YT.Player === 'function') {
        attachYtPlayer('yt-embed-frame');
      }
    });

    root.appendChild(iframe);
    ensureYouTubeIframeApi();
  }

  window.loadYouTubeVideo = function (videoId, forceReload) {
    mountYouTubeIframe(videoId, Boolean(forceReload));
  };

  window.cleanupYouTubePlayer = function () {
    try {
      if (ytPlayer && typeof ytPlayer.destroy === 'function') {
        ytPlayer.destroy();
      }
    } catch (_err) {}
    ytPlayer = null;
    currentVideoId = '';
    if (root) {
      root.innerHTML = '';
    }
  };

  var params = new URLSearchParams(window.location.search);
  var initialId = params.get('v');
  if (initialId) {
    mountYouTubeIframe(initialId, true);
  }
})();
