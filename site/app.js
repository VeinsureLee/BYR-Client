(function () {
  var SCHEME_NAMES = {
    "byr-blue": "北邮蓝",
    "pine": "松针绿",
    "plum": "暮紫",
    "nailong-yellow": "奶龙黄"
  };

  var root = document.documentElement;
  var swatches = Array.prototype.slice.call(document.querySelectorAll("[data-scheme-btn]"));
  var modeToggle = document.getElementById("mode-toggle");
  var themeStatus = document.getElementById("theme-status");

  function syncThemeUI() {
    var scheme = root.getAttribute("data-scheme") || "byr-blue";
    var mode = root.getAttribute("data-theme") || "light";
    swatches.forEach(function (btn) {
      var active = btn.getAttribute("data-scheme-btn") === scheme;
      btn.classList.toggle("is-active", active);
      btn.setAttribute("aria-pressed", active ? "true" : "false");
    });
    if (themeStatus) {
      themeStatus.textContent = "当前配色：" + (SCHEME_NAMES[scheme] || "北邮蓝") + " · " + (mode === "dark" ? "深色" : "浅色");
    }
  }

  swatches.forEach(function (btn) {
    btn.addEventListener("click", function () {
      var scheme = btn.getAttribute("data-scheme-btn");
      root.setAttribute("data-scheme", scheme);
      try { localStorage.setItem("byr_site_scheme", scheme); } catch (_) {}
      syncThemeUI();
    });
  });

  if (modeToggle) {
    modeToggle.addEventListener("click", function () {
      var next = root.getAttribute("data-theme") === "dark" ? "light" : "dark";
      root.setAttribute("data-theme", next);
      try { localStorage.setItem("byr_site_mode", next); } catch (_) {}
      syncThemeUI();
    });
  }

  syncThemeUI();

  // Smooth sliding tab switcher
  var tabsBar = document.querySelector(".tabs-bar");
  var indicator = document.querySelector(".tabs-indicator");
  var tabBtns = Array.prototype.slice.call(document.querySelectorAll(".tab-btn"));
  var panels = Array.prototype.slice.call(document.querySelectorAll(".tab-panel"));

  function moveIndicator(activeBtn) {
    if (!indicator || !activeBtn || !tabsBar) return;
    var barRect = tabsBar.getBoundingClientRect();
    var btnRect = activeBtn.getBoundingClientRect();
    indicator.style.width = btnRect.width + "px";
    indicator.style.transform = "translateX(" + (btnRect.left - barRect.left - 4) + "px)";
  }

  function activateTab(tabId) {
    var activeBtn = null;
    tabBtns.forEach(function (btn) {
      var match = btn.getAttribute("data-tab") === tabId;
      btn.classList.toggle("is-active", match);
      btn.setAttribute("aria-selected", match ? "true" : "false");
      if (match) activeBtn = btn;
    });
    panels.forEach(function (panel) {
      var match = panel.id === "panel-" + tabId;
      panel.hidden = !match;
      panel.classList.toggle("is-active", match);
    });
    if (activeBtn) moveIndicator(activeBtn);
  }

  tabBtns.forEach(function (btn, idx) {
    btn.addEventListener("click", function () {
      activateTab(btn.getAttribute("data-tab"));
    });
    btn.addEventListener("keydown", function (e) {
      if (e.key === "ArrowRight" || e.key === "ArrowLeft") {
        e.preventDefault();
        var next = (idx + (e.key === "ArrowRight" ? 1 : -1) + tabBtns.length) % tabBtns.length;
        tabBtns[next].focus();
        activateTab(tabBtns[next].getAttribute("data-tab"));
      }
    });
  });

  window.addEventListener("resize", function () {
    var current = document.querySelector(".tab-btn.is-active");
    if (current) moveIndicator(current);
  });

  if (tabBtns.length) {
    requestAnimationFrame(function () {
      moveIndicator(document.querySelector(".tab-btn.is-active") || tabBtns[0]);
    });
  }

  // Highlight visitor's OS download card
  function detectOS() {
    var ua = (navigator.userAgent || "").toLowerCase();
    if (ua.indexOf("android") !== -1) return "android";
    if (ua.indexOf("win") !== -1) return "windows";
    if (ua.indexOf("mac") !== -1) return "macos";
    if (ua.indexOf("linux") !== -1) return "linux";
    return null;
  }

  var detectedOS = detectOS();
  var OS_LABELS = {
    windows: "Windows",
    macos: "macOS",
    linux: "Linux",
    android: "Android"
  };
  if (detectedOS) {
    var card = document.querySelector('.dl-card[data-os="' + detectedOS + '"]');
    if (card) card.classList.add("is-recommended");
    var ctaLabel = document.getElementById("primary-download-label");
    if (ctaLabel) {
      ctaLabel.textContent = "下载 " + OS_LABELS[detectedOS] + " 版";
    }
  }

  // Copy commands button
  var copyBtn = document.getElementById("copy-cmd-btn");
  var cmdBlock = document.getElementById("dev-commands");
  if (copyBtn && cmdBlock) {
    copyBtn.addEventListener("click", function () {
      var text = cmdBlock.textContent || "";
      if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(text).then(function () {
          copyBtn.textContent = "已复制";
          setTimeout(function () { copyBtn.textContent = "复制命令"; }, 1800);
        }).catch(function () {});
      }
    });
  }

  // Subtle scroll reveal
  var reveals = Array.prototype.slice.call(document.querySelectorAll(".reveal"));
  if ("IntersectionObserver" in window) {
    var observer = new IntersectionObserver(function (entries) {
      entries.forEach(function (entry) {
        if (entry.isIntersecting) {
          entry.target.classList.add("is-visible");
          observer.unobserve(entry.target);
        }
      });
    }, { threshold: 0.08 });
    reveals.forEach(function (el) { observer.observe(el); });
  } else {
    reveals.forEach(function (el) { el.classList.add("is-visible"); });
  }

  // Gracefully sync latest GitHub release tag & asset URLs when reachable
  fetch("https://api.github.com/repos/VeinsureLee/BYR-Client/releases/latest", {
    headers: { "Accept": "application/vnd.github+json" }
  })
    .then(function (res) { return res.ok ? res.json() : null; })
    .then(function (data) {
      if (!data || !data.tag_name) return;
      var tag = data.tag_name;
      ["nav-version", "hero-version", "dl-version"].forEach(function (id) {
        var el = document.getElementById(id);
        if (el) el.textContent = tag;
      });
      var releaseLink = document.getElementById("release-page-link");
      if (releaseLink && data.html_url) releaseLink.href = data.html_url;
      if (Array.isArray(data.assets)) {
        data.assets.forEach(function (asset) {
          var name = asset.name || "";
          var url = asset.browser_download_url;
          if (!url) return;
          if (name.indexOf("windows") !== -1 && name.endsWith(".exe")) {
            var win = document.getElementById("dl-windows");
            if (win) win.href = url;
          } else if (name.indexOf("darwin") !== -1 && name.endsWith(".zip")) {
            var mac = document.getElementById("dl-macos");
            if (mac) mac.href = url;
          } else if (name.indexOf("linux") !== -1 && name.endsWith(".zip")) {
            var lin = document.getElementById("dl-linux");
            if (lin) lin.href = url;
          } else if (name.endsWith(".apk")) {
            var apk = document.getElementById("dl-android");
            if (apk) apk.href = url;
          }
        });
      }
    })
    .catch(function () {});
})();
