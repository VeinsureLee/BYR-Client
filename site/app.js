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
    if (modeToggle) modeToggle.setAttribute("aria-pressed", String(mode === "dark"));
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

  document.querySelectorAll("[data-tabs]").forEach(function (group) {
    var bar = group.querySelector('[role="tablist"]');
    var buttons = Array.from(bar.querySelectorAll('[role="tab"]'));
    var panels = buttons.map(function (button) {
      return document.getElementById(button.getAttribute("aria-controls"));
    });
    var indicator = bar.querySelector(".tabs-indicator");
    var selected = Math.max(0, buttons.findIndex(function (button) {
      return button.getAttribute("aria-selected") === "true";
    }));

    function moveIndicator() {
      if (!indicator) return;
      var button = buttons[selected];
      indicator.style.width = button.offsetWidth + "px";
      indicator.style.transform = "translateX(" + (button.offsetLeft - 4) + "px)";
    }

    function activate(index) {
      selected = index;
      buttons.forEach(function (button, position) {
        var active = position === index;
        button.classList.toggle("is-active", active);
        button.setAttribute("aria-selected", String(active));
        button.tabIndex = active ? 0 : -1;
        panels[position].hidden = !active;
      });
      moveIndicator();
    }

    buttons.forEach(function (button, index) {
      button.addEventListener("click", function () { activate(index); });
      button.addEventListener("keydown", function (event) {
        var next;
        switch (event.key) {
          case "ArrowLeft": next = (index + buttons.length - 1) % buttons.length; break;
          case "ArrowRight": next = (index + 1) % buttons.length; break;
          case "Home": next = 0; break;
          case "End": next = buttons.length - 1; break;
          default: return;
        }
        event.preventDefault();
        activate(next);
        buttons[next].focus();
      });
    });

    if (indicator) {
      requestAnimationFrame(moveIndicator);
      window.addEventListener("resize", moveIndicator);
    }
  });

  // Highlight visitor's OS download card
  function detectOS() {
    var ua = (navigator.userAgent || "").toLowerCase();
    if (/iphone|ipad|ipod/.test(ua) || (ua.indexOf("macintosh") !== -1 && navigator.maxTouchPoints > 1)) return null;
    if (ua.indexOf("android") !== -1) return "android";
    if (ua.indexOf("win") !== -1) return "windows";
    if (ua.indexOf("mac") !== -1) return "macos";
    if (ua.indexOf("linux") !== -1) return "linux";
    return null;
  }

  var detectedOS = detectOS();
  if (detectedOS) {
    var card = document.querySelector('.dl-card[data-os="' + detectedOS + '"]');
    if (card) card.classList.add("is-recommended");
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
      ["nav-version", "dl-version"].forEach(function (id) {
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
