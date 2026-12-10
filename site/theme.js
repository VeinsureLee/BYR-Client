(function () {
  var savedScheme, savedMode;
  try {
    savedScheme = localStorage.getItem("byr_site_scheme");
    savedMode = localStorage.getItem("byr_site_mode");
  } catch (_) {}

  var root = document.documentElement;
  var validSchemes = ["byr-blue", "pine", "plum", "nailong-yellow"];
  if (validSchemes.indexOf(savedScheme) !== -1) {
    root.setAttribute("data-scheme", savedScheme);
  }
  var dark = savedMode === "dark" || (!savedMode && window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)").matches);
  root.setAttribute("data-theme", dark ? "dark" : "light");
})();
