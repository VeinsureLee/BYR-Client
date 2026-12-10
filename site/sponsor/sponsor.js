(function () {
  const dialog = document.getElementById("sponsor-dialog");
  const title = document.getElementById("sponsor-dialog-title");
  const frame = dialog.querySelector(".sponsor-code");
  const status = document.getElementById("sponsor-code-status");
  const instructions = document.getElementById("sponsor-instructions");

  function showCode(method, source) {
    frame.querySelector("img")?.remove();
    title.textContent = `${method}赞助`;
    status.hidden = false;
    status.textContent = "正在加载二维码…";
    instructions.hidden = true;
    instructions.textContent = `打开${method}扫一扫。也可以先保存图片，再从相册识别。`;

    const code = new Image(256, 256);
    code.alt = `BYR Client 的${method}赞助二维码`;
    code.hidden = true;
    code.addEventListener("load", () => {
      if (!code.isConnected) return;
      code.hidden = false;
      status.hidden = true;
      instructions.hidden = false;
    });
    code.addEventListener("error", () => {
      if (!code.isConnected) return;
      status.textContent = `${method}二维码暂不可用`;
    });
    frame.prepend(code);
    dialog.showModal();
    code.src = source;
  }

  document.querySelectorAll("[data-sponsor-qr]").forEach((button) => {
    button.addEventListener("click", () => showCode(button.dataset.sponsorMethod, button.dataset.sponsorQr));
  });

  dialog.addEventListener("click", (event) => {
    if (event.target === dialog) dialog.close();
  });
})();
