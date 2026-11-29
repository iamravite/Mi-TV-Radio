(function () {
  'use strict';

  var root = document.getElementById('player-root');
  var currentVideoId = '';

  function mountYouTubeIframe(videoId) {
    if (!root || !videoId) return;
    if (currentVideoId === videoId && root.firstChild) return;
    currentVideoId = videoId;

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
    iframe.setAttribute('allowfullscreen', '');
    iframe.allowFullscreen = true;

    root.appendChild(iframe);
  }

  window.loadYouTubeVideo = function (videoId) {
    mountYouTubeIframe(videoId);
  };

  var params = new URLSearchParams(window.location.search);
  var initialId = params.get('v');
  if (initialId) {
    mountYouTubeIframe(initialId);
  }
})();
