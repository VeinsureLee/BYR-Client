(function () {
  function clamp(value, min, max) {
    return Math.min(max, Math.max(min, value));
  }

  function trackPointer(element, start, move, finish) {
    let drag;

    element.addEventListener("pointerdown", (event) => {
      if (drag || !event.isPrimary || event.button !== 0) return;
      drag = start();
      drag.id = event.pointerId;
      drag.x = event.clientX;
      drag.y = event.clientY;
      element.setPointerCapture(drag.id);
    });

    element.addEventListener("pointermove", (event) => {
      if (drag?.id !== event.pointerId) return;
      move(drag, event.clientX - drag.x, event.clientY - drag.y);
    });

    function end(event, canceled) {
      if (drag?.id !== event.pointerId) return;
      const ended = drag;
      drag = null;
      finish(ended, canceled);
    }

    element.addEventListener("pointerup", (event) => end(event, false));
    element.addEventListener("pointercancel", (event) => end(event, true));
    element.addEventListener("lostpointercapture", (event) => end(event, true));
  }

  function dragAlong(drag, distance, crossDistance) {
    if (drag.aligned === undefined && Math.hypot(distance, crossDistance) > 8) {
      drag.aligned = Math.abs(distance) > Math.abs(crossDistance) * 1.2;
    }
    return drag.aligned;
  }

  function initSwipe(panel) {
    const row = panel.querySelector("[data-swipe-row]");
    const floor = panel.querySelector("[data-swipe-floor]");
    const ask = panel.querySelector("[data-ask-ai]");
    const shortcut = panel.querySelector("[data-reveal-ask]");
    const thread = panel.querySelector("[data-thread-screen]");
    const quote = panel.querySelector("[data-quote-screen]");
    const status = panel.querySelector("[data-practice-status]");
    let revealed = false;

    function reveal(open) {
      revealed = open;
      row.classList.toggle("is-revealed", open);
      ask.disabled = !open;
    }

    shortcut.addEventListener("click", () => {
      if (thread.hidden) {
        thread.hidden = false;
        quote.hidden = true;
        shortcut.textContent = "显示「问 AI」";
        status.textContent = "";
        return;
      }
      reveal(true);
      ask.focus();
    });

    ask.addEventListener("click", () => {
      thread.hidden = true;
      quote.hidden = false;
      reveal(false);
      shortcut.textContent = "返回帖子";
      status.textContent = "已带入 #1 楼的引用。";
      shortcut.focus({ preventScroll: true });
    });

    trackPointer(floor, () => ({ width: ask.offsetWidth }), (drag, dx, dy) => {
      if (!dragAlong(drag, dx, dy)) return;
      drag.offset = clamp((revealed ? -drag.width : 0) + dx, -drag.width, 0);
      row.classList.add("is-tracking");
      floor.style.setProperty("--swipe-offset", `${drag.offset}px`);
    }, (drag, canceled) => {
      if (drag.aligned && !canceled) {
        reveal(drag.offset <= -drag.width * (revealed ? 0.65 : 0.32));
      } else if (!canceled && drag.aligned === undefined) {
        reveal(false);
      }
      row.classList.remove("is-tracking");
      floor.style.removeProperty("--swipe-offset");
    });
  }

  function initHistory(panel) {
    const stage = panel.querySelector("[data-history-stage]");
    const chat = panel.querySelector("[data-history-chat]");
    const curtain = panel.querySelector("[data-history-curtain]");
    const [shortcut, toolbarButton] = panel.querySelectorAll("[data-history-toggle]");
    const status = panel.querySelector("[data-practice-status]");
    let open = false;

    function showHistory(next) {
      open = next;
      stage.classList.toggle("is-open", open);
      curtain.inert = !open;
      chat.inert = open;
      shortcut.setAttribute("aria-expanded", String(open));
      toolbarButton.setAttribute("aria-expanded", String(open));
      shortcut.textContent = open ? "返回对话" : "打开历史";
      toolbarButton.textContent = open ? "收起历史" : "历史";
      status.textContent = open ? "已打开历史与记忆。" : "已返回原对话。";
    }

    shortcut.addEventListener("click", () => showHistory(!open));
    toolbarButton.addEventListener("click", () => showHistory(!open));

    trackPointer(stage, () => ({ height: stage.clientHeight }), (drag, dx, dy) => {
      if (!dragAlong(drag, dy, dx)) return;
      drag.travel = open ? -dy : dy;
      const offset = clamp((open ? 0 : -drag.height) + dy, -drag.height, 0);
      stage.classList.add("is-tracking");
      curtain.style.setProperty("--curtain-offset", `${offset}px`);
    }, (drag, canceled) => {
      if (!canceled && drag.travel >= 54) showHistory(!open);
      stage.classList.remove("is-tracking");
      curtain.style.removeProperty("--curtain-offset");
    });
  }

  function initNavigation(panel) {
    const nav = panel.querySelector("[data-practice-nav]");
    const fixed = nav.querySelector("[data-nav-fixed]");
    const home = panel.querySelector("[data-nav-home]");
    const hint = panel.querySelector("[data-nav-hint]");
    const status = panel.querySelector("[data-practice-status]");
    const moves = Array.from(panel.querySelectorAll("[data-nav-move]"));
    const slots = [0, 1, 3, 4];
    let order = Array.from(nav.querySelectorAll("[data-nav-item]"));
    let selected = order[0];

    function label(item) {
      return item.querySelector(".practice-nav-label").textContent;
    }

    function select(item) {
      selected = item;
      order.forEach((button) => button.setAttribute("aria-pressed", String(button === item)));
      moves[0].disabled = item === order[0];
      moves[1].disabled = item === order[order.length - 1];
    }

    function moved(from, to) {
      const next = order.slice();
      const [item] = next.splice(from, 1);
      next.splice(to, 0, item);
      return next;
    }

    function placeItems(items) {
      items.forEach((item, index) => { item.style.gridColumn = slots[index] + 1; });
    }

    function commit(next, item) {
      const focused = document.activeElement;
      order = next;
      // Keep the DOM order aligned with the physical order for keyboard navigation.
      nav.append(order[0], order[1], fixed, order[2], order[3]);
      placeItems(order);
      select(item);
      if (order.includes(focused)) focused.focus({ preventScroll: true });
      home.textContent = label(order[0]);
      status.textContent = `已移动「${label(item)}」。默认首页是「${home.textContent}」。`;
    }

    moves.forEach((button) => {
      button.addEventListener("click", () => {
        const from = order.indexOf(selected);
        commit(moved(from, from + Number(button.dataset.navMove)), selected);
        if (button.disabled) moves.find((move) => !move.disabled).focus({ preventScroll: true });
      });
    });

    placeItems(order);
    nav.addEventListener("contextmenu", (event) => event.preventDefault());
    order.forEach((item) => {
      item.addEventListener("click", () => select(item));

      trackPointer(item, () => {
        const from = order.indexOf(item);
        const width = nav.clientWidth / 5;
        const drag = { from, to: from, width, preview: order };
        drag.timer = setTimeout(() => {
          if (panel.hidden) return;
          drag.ready = true;
          item.classList.add("is-dragging");
          hint.textContent = "拖到新位置后松手";
        }, 450);
        return drag;
      }, (drag, dx, dy) => {
        if (!drag.ready) {
          if (Math.hypot(dx, dy) > 9) clearTimeout(drag.timer);
          return;
        }

        const position = clamp(slots[drag.from] + dx / drag.width, 0, 4);
        const target = slots.reduce((nearest, slot, index) =>
          Math.abs(slot - position) < Math.abs(slots[nearest] - position) ? index : nearest, drag.to);
        if (target !== drag.to) {
          drag.to = target;
          drag.preview = moved(drag.from, target);
          placeItems(drag.preview);
        }
        item.style.setProperty("--nav-offset", `${(position - slots[target]) * drag.width}px`);
      }, (drag, canceled) => {
        clearTimeout(drag.timer);
        item.classList.remove("is-dragging");
        item.style.removeProperty("--nav-offset");
        hint.textContent = "长按后左右拖动";
        if (canceled || drag.from === drag.to) {
          placeItems(order);
          return;
        }
        commit(drag.preview, item);
      });
    });
  }

  initSwipe(document.getElementById("practice-swipe"));
  initHistory(document.getElementById("practice-history"));
  initNavigation(document.getElementById("practice-nav"));
})();
