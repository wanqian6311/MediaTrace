(function () {
  if (globalThis.__mediatraceMobileInstalled) return;
  try { Object.defineProperty(globalThis, "__mediatraceMobileInstalled", { value: true }); } catch (e) { globalThis.__mediatraceMobileInstalled = true; }

  // 由 MediaTrace 移植：合并上游 content.js（DOM/性能条目/导航观察）与 traffic-main.js（fetch/XHR/History 钩子），
  // 通过原生注入对象把发现的地址回传给 App。Android 端对象名为 MediaTrace，鸿蒙端为 MediaTraceBridge，均提供 post(String)。
  function post(payload) {
    try {
      var target = globalThis.MediaTrace || globalThis.MediaTraceBridge;
      if (target && typeof target.post === "function") target.post(JSON.stringify(payload));
    } catch (e) { /* 原生桥不可用时静默忽略 */ }
  }

  var seen = {};
  var MEDIA_EXT = /\.(?:m3u8|mp4|flv|ts|m4s|cmfv|cmfa)(?:$|[?#])/i;

  function report(rawUrl, source, contentType) {
    if (!rawUrl) return;
    var url;
    try { url = new URL(String(rawUrl), location.href).href; } catch (e) { return; }
    if (url.indexOf("blob:") === 0 || url.indexOf("data:") === 0) return;
    var youtubeMedia = false, declaredByUrl = false, douyinPlay = false;
    try {
      var parsed = new URL(url);
      youtubeMedia = /(?:^|\.)googlevideo\.com$/i.test(parsed.hostname) && parsed.pathname.slice(-13) === "/videoplayback";
      var mime = String(parsed.searchParams.get("mime_type") || parsed.searchParams.get("mime") || "").toLowerCase();
      declaredByUrl = mime === "video_mp4" || mime.indexOf("video/mp4") === 0 || mime.indexOf("mpegurl") >= 0;
      douyinPlay = /\/aweme\/v1\/play\/?$/i.test(parsed.pathname) && /(?:^|\.)(?:douyin|iesdouyin|amemv|snssdk)\.com$/i.test(parsed.hostname);
    } catch (e) { /* 非法地址 */ }
    var declaredMedia = /mpegurl|video\/mp4|video\/x-flv/i.test(contentType || "");
    if (seen[url]) return;
    if (!(youtubeMedia || declaredMedia || declaredByUrl || douyinPlay || MEDIA_EXT.test(url))) return;
    seen[url] = true;
    post({ type: "DISCOVERED_URL", url: url, source: source || "dom", contentType: contentType || "", pageUrl: location.href });
  }

  // ---- 页面脚本流量钩子（对应 traffic-main.js） ----
  try {
    var originalFetch = globalThis.fetch;
    if (typeof originalFetch === "function") {
      globalThis.fetch = function (input, init) {
        var requestUrl = (typeof input === "string" || input instanceof URL) ? String(input) : (input && input.url);
        try { report(requestUrl, "page-fetch-request", ""); } catch (e) {}
        var pending = originalFetch.call(this, input, init);
        try {
          if (pending && typeof pending.then === "function") {
            pending.then(function (response) {
              var ct = "";
              try { ct = response.headers.get("content-type") || ""; } catch (e) {}
              report(response.url || requestUrl, "page-fetch-response", ct);
            }, function () {});
          }
        } catch (e) {}
        return pending;
      };
    }
  } catch (e) {}

  try {
    var originalOpen = XMLHttpRequest.prototype.open;
    XMLHttpRequest.prototype.open = function (method, url) {
      this.__mediaTraceRequestUrl = typeof url === "string" ? url : String(url);
      try { report(this.__mediaTraceRequestUrl, "page-xhr-request", ""); } catch (e) {}
      return originalOpen.apply(this, arguments);
    };
    var originalSend = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.send = function () {
      var xhr = this;
      try {
        xhr.addEventListener("loadend", function () {
          var ct = "";
          try { ct = xhr.getResponseHeader("content-type") || ""; } catch (e) {}
          report(xhr.responseURL || xhr.__mediaTraceRequestUrl, "page-xhr-response", ct);
        }, { once: true });
      } catch (e) {}
      return originalSend.apply(this, arguments);
    };
  } catch (e) {}

  // ---- 资源计时（覆盖注入前已经发出的请求） ----
  try {
    if (typeof PerformanceObserver === "function") {
      var observer = new PerformanceObserver(function (list) {
        try { list.getEntries().forEach(function (entry) { report(entry.name, "performance", ""); }); } catch (e) {}
      });
      try { observer.observe({ type: "resource", buffered: true }); }
      catch (e) { observer.observe({ entryTypes: ["resource"] }); }
    }
    if (performance && typeof performance.getEntriesByType === "function") {
      performance.getEntriesByType("resource").forEach(function (entry) { report(entry.name, "performance", ""); });
    }
  } catch (e) {}

  // ---- DOM 扫描 ----
  function scan(root) {
    try {
      var scope = root && root.querySelectorAll ? root : document;
      scope.querySelectorAll("video").forEach(function (video) {
        report(video.currentSrc, "video-current-src", "");
        report(video.src, "video-src", "");
      });
      scope.querySelectorAll("video source[src], a[href]").forEach(function (node) {
        report(node.src || node.href, "dom", "");
      });
    } catch (e) {}
  }

  function reportPlayingVideo(event) {
    var video = event.target;
    if (!video || video.tagName !== "VIDEO") return;
    report(video.currentSrc, "video-current-src", "");
    report(video.src, "video-src", "");
    try {
      performance.getEntriesByType("resource").forEach(function (entry) { report(entry.name, "performance-playing", ""); });
    } catch (e) {}
  }

  // ---- 页面标题与播放事件（用于“观看记录”的视频名称） ----
  var lastReportedTitle = "";
  function reportTitle() {
    try {
      var title = document.title || "";
      if (!title || title === lastReportedTitle) return;
      lastReportedTitle = title;
      post({ type: "PAGE_TITLE", title: title, pageUrl: location.href });
    } catch (e) {}
  }

  function reportPlayback(event) {
    var video = event.target;
    if (!video || video.tagName !== "VIDEO") return;
    var title = "";
    try { title = document.title || ""; } catch (e) {}
    var duration = 0;
    try { if (isFinite(video.duration) && video.duration > 0) duration = video.duration; } catch (e) {}
    post({
      type: "VIDEO_PLAYING",
      pageUrl: location.href,
      title: title,
      url: video.currentSrc || video.src || "",
      duration: duration
    });
  }

  try {
    new MutationObserver(function (mutations) {
      mutations.forEach(function (mutation) {
        if (mutation.type === "attributes") {
          report(mutation.target.src || mutation.target.href, "dom", "");
          return;
        }
        mutation.addedNodes.forEach(function (node) {
          if (node.nodeType !== 1) return;
          report(node.src || node.href, "dom", "");
          scan(node);
        });
      });
    }).observe(document, { subtree: true, childList: true, attributes: true, attributeFilter: ["src", "href"] });
  } catch (e) {}

  ["loadedmetadata", "play", "playing"].forEach(function (name) {
    try {
      document.addEventListener(name, function (event) {
        reportPlayingVideo(event);
        if (name === "playing") reportPlayback(event);
      }, true);
    } catch (e) {}
  });
  try {
    if (document.readyState === "loading") {
      document.addEventListener("DOMContentLoaded", function () { reportTitle(); scan(document); }, { once: true });
    } else {
      reportTitle();
      scan(document);
    }
    addEventListener("load", reportTitle);
    if (typeof document.querySelector === "function") {
      var titleNode = document.querySelector("title");
      if (titleNode && typeof MutationObserver === "function") {
        new MutationObserver(reportTitle).observe(titleNode, { childList: true, characterData: true, subtree: true });
      }
    }
    setInterval(reportTitle, 1500);
  } catch (e) {}

  // ---- 单页应用路由变化（对应 traffic-main.js 的 History 钩子） ----
  var currentPageUrl = location.href;
  var observedPageUrl = currentPageUrl;
  var navigationTimer = null;
  function schedulePageNavigation() {
    if (location.href === observedPageUrl) return;
    observedPageUrl = location.href;
    clearTimeout(navigationTimer);
    var changedAt = Date.now();
    post({ type: "PAGE_NAVIGATION_STARTED", url: observedPageUrl, changedAt: changedAt });
    navigationTimer = setTimeout(function () {
      if (location.href === currentPageUrl) return;
      currentPageUrl = location.href;
      observedPageUrl = currentPageUrl;
      seen = {};
      lastBilibiliDashSignature = "";
      post({ type: "PAGE_NAVIGATED", url: currentPageUrl, changedAt: changedAt });
      lastReportedTitle = "";
      reportTitle();
      scan(document);
    }, 1500);
  }
  try {
    ["pushState", "replaceState"].forEach(function (method) {
      var original = history[method];
      history[method] = function () {
        var result = original.apply(this, arguments);
        try { schedulePageNavigation(); } catch (e) {}
        return result;
      };
    });
    addEventListener("popstate", schedulePageNavigation);
    addEventListener("hashchange", schedulePageNavigation);
    setInterval(schedulePageNavigation, 2000);
  } catch (e) {}

  // ---- B 站 DASH 元数据（对应 content.js 的 scanBilibiliDashMetadata） ----
  var lastBilibiliDashSignature = "";

  function m4sFileKey(rawUrl) {
    try {
      var pathname = new URL(rawUrl, location.href).pathname;
      return decodeURIComponent(pathname.split("/").pop() || "").toLowerCase();
    } catch (e) { return ""; }
  }

  function collectDashMetadata(value, results, visited, trackHint) {
    if (!value || typeof value !== "object" || visited.has(value)) return;
    visited.add(value);
    if (value.dash && typeof value.dash === "object") {
      if (Array.isArray(value.dash.video)) value.dash.video.forEach(function (track) { collectDashMetadata(track, results, visited, "video"); });
      if (Array.isArray(value.dash.audio)) value.dash.audio.forEach(function (track) { collectDashMetadata(track, results, visited, "audio"); });
    }
    var mediaUrl = value.baseUrl !== undefined ? value.baseUrl : value.base_url;
    var width = Number(value.width), height = Number(value.height);
    var fileKey = typeof mediaUrl === "string" ? m4sFileKey(mediaUrl) : "";
    if (fileKey && /\.m4s$/i.test(fileKey)) {
      var mimeType = String(value.mimeType || value.mime_type || "").toLowerCase();
      var codecs = String(value.codecs || "").toLowerCase();
      var mediaTrack = trackHint || (mimeType.indexOf("audio/") === 0 || /^mp4a|^ec-3|^ac-3/.test(codecs) || /302\d{2}\.m4s$/i.test(fileKey) ? "audio" : "video");
      var resolvedUrl = new URL(mediaUrl, location.href).href;
      var key = [mediaTrack, Number(value.id) || 0, codecs || "unknown",
        isFinite(width) ? width : 0, isFinite(height) ? height : 0, resolvedUrl].join("|").toLowerCase();
      results[key] = {
        key: key, fileKey: fileKey, url: resolvedUrl, mediaTrack: mediaTrack, width: width, height: height,
        qualityId: Number(value.id) || 0, bandwidth: Number(value.bandwidth) || 0,
        size: Number(value.size) || 0,
        backupUrls: Array.isArray(value.backupUrl) ? value.backupUrl.filter(function (u) { return typeof u === "string"; })
          : Array.isArray(value.backup_url) ? value.backup_url.filter(function (u) { return typeof u === "string"; }) : [],
        frameRate: value.frameRate !== undefined ? value.frameRate : value.frame_rate,
        codecs: value.codecs || "", mimeType: value.mimeType || value.mime_type || ""
      };
    }
    Object.keys(value).forEach(function (child) { collectDashMetadata(value[child], results, visited, trackHint); });
  }

  function collectQualityLabels(value, labels, visited) {
    if (!value || typeof value !== "object" || visited.has(value)) return;
    visited.add(value);
    var qualities = value.accept_quality, descriptions = value.accept_description;
    if (Array.isArray(qualities) && Array.isArray(descriptions)) {
      qualities.forEach(function (quality, index) {
        var id = Number(quality), label = descriptions[index];
        if (isFinite(id) && typeof label === "string" && label.trim() && !labels[id]) labels[id] = label.trim();
      });
    }
    if (Array.isArray(value.support_formats)) {
      value.support_formats.forEach(function (format) {
        if (!format) return;
        var id = Number(format.quality);
        var label = format.new_description || format.description || format.display_desc;
        if (isFinite(id) && typeof label === "string" && label.trim() && !labels[id]) labels[id] = label.trim();
      });
    }
    Object.keys(value).forEach(function (child) { collectQualityLabels(value[child], labels, visited); });
  }

  function findDashDuration(value, visited) {
    if (!value || typeof value !== "object" || visited.has(value)) return null;
    visited.add(value);
    if (value.dash && Array.isArray(value.dash.video) && Array.isArray(value.dash.audio)) {
      var duration = Number(value.dash.duration);
      if (isFinite(duration) && duration > 0) return duration;
    }
    var keys = Object.keys(value);
    for (var i = 0; i < keys.length; i += 1) {
      var found = findDashDuration(value[keys[i]], visited);
      if (found) return found;
    }
    return null;
  }

  function assignedJson(scriptText, variableName) {
    var marker = scriptText.indexOf(variableName);
    if (marker < 0) return null;
    var start = scriptText.indexOf("{", marker);
    if (start < 0) return null;
    var depth = 0, quoted = false, escaped = false;
    for (var index = start; index < scriptText.length; index += 1) {
      var character = scriptText.charAt(index);
      if (quoted) {
        if (escaped) escaped = false;
        else if (character === "\\") escaped = true;
        else if (character === '"') quoted = false;
      } else if (character === '"') quoted = true;
      else if (character === "{") depth += 1;
      else if (character === "}" && --depth === 0) {
        try { return JSON.parse(scriptText.slice(start, index + 1)); } catch (e) { return null; }
      }
    }
    return null;
  }

  function publishDashData(data, source) {
    if (!data || typeof data !== "object") return;
    try {
      var results = {};
      var labels = {};
      collectQualityLabels(data, labels, new Set());
      collectDashMetadata(data, results, new Set(), null);
      var entries = Object.keys(results).map(function (key) { return results[key]; });
      if (!entries.length) return;
      entries.forEach(function (entry) { if (labels[Number(entry.qualityId)]) entry.qualityLabel = labels[Number(entry.qualityId)]; });
      var signature = source + "|" + Object.keys(results).sort().join("|");
      if (signature === lastBilibiliDashSignature) return;
      lastBilibiliDashSignature = signature;
      post({
        type: "BILIBILI_DASH_METADATA", source: source, pageUrl: location.href,
        duration: findDashDuration(data, new Set()) || 0, entries: entries
      });
    } catch (e) { /* 页面数据结构不符时忽略 */ }
  }

  function scanBilibiliDashMetadata() {
    try {
      if (!/(?:^|\.)bilibili\.com$/i.test(location.hostname)) return;
      var candidates = [
        ["playurlSSRData", globalThis.playurlSSRData],
        ["window.__playinfo__", globalThis.__playinfo__],
        ["window.playinfo", globalThis.playinfo]
      ];
      for (var i = 0; i < candidates.length; i += 1) {
        var data = candidates[i][1];
        if (!data || typeof data !== "object") continue;
        var results = {};
        collectDashMetadata(data, results, new Set(), null);
        if (Object.keys(results).length) { publishDashData(data, candidates[i][0]); return; }
      }
      var scripts = document.scripts || [];
      for (var s = 0; s < scripts.length; s += 1) {
        var text = scripts[s].textContent || "";
        if (text.indexOf("playurlSSRData") < 0) continue;
        var ssr = assignedJson(text, "playurlSSRData");
        if (ssr) { publishDashData(ssr, "playurlSSRData"); return; }
      }
      for (var t = 0; t < scripts.length; t += 1) {
        var body = scripts[t].textContent || "";
        if (body.indexOf("baseUrl") < 0 && body.indexOf("base_url") < 0) continue;
        var parsed = null;
        try { parsed = scripts[t].type === "application/json" ? JSON.parse(body) : assignedJson(body, "baseUrl"); } catch (e) { parsed = null; }
        if (parsed) { publishDashData(parsed, "dom-script-json"); return; }
      }
    } catch (e) { /* 忽略单次扫描异常 */ }
  }

  try {
    scanBilibiliDashMetadata();
    setInterval(scanBilibiliDashMetadata, 800);
  } catch (e) {}

  post({ type: "INJECT_READY", pageUrl: location.href });
})();
