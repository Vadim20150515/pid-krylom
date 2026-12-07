/* Фон, що рухається, світіння за курсором, очі Бубо стежать за мишкою, поява при прокрутці */
(function () {
  "use strict";
  var reduce = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  var bg = document.createElement("div");
  bg.className = "fx-bg";
  bg.setAttribute("aria-hidden", "true");
  bg.innerHTML = '<div class="fx-blob b1"></div><div class="fx-blob b2"></div><div class="fx-blob b3"></div>';
  document.body.prepend(bg);
  if (reduce) return;

  var glow = document.createElement("div");
  glow.className = "fx-glow";
  glow.setAttribute("aria-hidden", "true");
  var dot = document.createElement("div");
  dot.className = "fx-dot";
  dot.setAttribute("aria-hidden", "true");
  document.body.appendChild(glow);
  document.body.appendChild(dot);

  var mx = innerWidth / 2, my = innerHeight / 3, gx = mx, gy = my, dx = mx, dy = my;
  addEventListener("mousemove", function (e) { mx = e.clientX; my = e.clientY; }, { passive: true });
  document.addEventListener("mouseover", function (e) {
    var t = e.target.closest && e.target.closest("a,button,select,input,label");
    dot.classList.toggle("hover", !!t);
  });
  document.addEventListener("mouseleave", function () { glow.style.opacity = "0"; dot.style.opacity = "0"; });
  document.addEventListener("mouseenter", function () { glow.style.opacity = "1"; dot.style.opacity = "1"; });

  // Очі Бубо: <g class="pupil" data-cx data-cy>
  function eyes() {
    var pupils = document.querySelectorAll(".pupil");
    for (var i = 0; i < pupils.length; i++) {
      var p = pupils[i], svg = p.ownerSVGElement;
      if (!svg) continue;
      var r = svg.getBoundingClientRect();
      var cx = r.left + r.width * (+p.getAttribute("data-cx") / 200);
      var cy = r.top + r.height * (+p.getAttribute("data-cy") / 200);
      var ang = Math.atan2(my - cy, mx - cx);
      var dist = Math.min(1, Math.hypot(mx - cx, my - cy) / 300) * 9;
      p.setAttribute("transform", "translate(" + (Math.cos(ang) * dist).toFixed(2) + " " + (Math.sin(ang) * dist).toFixed(2) + ")");
    }
  }

  (function loop() {
    gx += (mx - gx) * 0.08; gy += (my - gy) * 0.08;
    dx += (mx - dx) * 0.35; dy += (my - dy) * 0.35;
    glow.style.transform = "translate3d(" + gx + "px," + gy + "px,0)";
    dot.style.transform = "translate3d(" + dx + "px," + dy + "px,0)";
    eyes();
    requestAnimationFrame(loop);
  })();

  // Поява блоків при прокрутці
  if ("IntersectionObserver" in window) {
    var io = new IntersectionObserver(function (entries) {
      entries.forEach(function (en) { if (en.isIntersecting) { en.target.classList.add("shown"); io.unobserve(en.target); } });
    }, { threshold: 0.12 });
    document.querySelectorAll(".reveal").forEach(function (el) { io.observe(el); });
  } else {
    document.querySelectorAll(".reveal").forEach(function (el) { el.classList.add("shown"); });
  }
})();
