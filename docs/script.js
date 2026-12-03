(function () {
  'use strict';
  var doc = document;
  var root = doc.documentElement;
  root.classList.add('js-ready');

  // Smooth in-page scrolling
  Array.prototype.forEach.call(doc.querySelectorAll('a[href^="#"]'), function (a) {
    a.addEventListener('click', function (e) {
      var href = a.getAttribute('href');
      if (!href || href.length < 2) return;
      var el = doc.querySelector(href);
      if (!el) return;
      e.preventDefault();
      if (el.scrollIntoView) el.scrollIntoView({ behavior: 'smooth', block: 'start' });
    });
  });

  // Staggered entrance animations with graceful fallbacks
  var reveals = doc.querySelectorAll('.reveal');
  function revealAll() {
    Array.prototype.forEach.call(reveals, function (el) { el.classList.add('in'); });
  }
  try {
    if ('IntersectionObserver' in window) {
      var io = new IntersectionObserver(function (entries) {
        entries.forEach(function (entry) {
          if (entry.isIntersecting) {
            entry.target.classList.add('in');
            io.unobserve(entry.target);
          }
        });
      }, { threshold: 0.12, rootMargin: '0px 0px -40px 0px' });
      Array.prototype.forEach.call(reveals, function (el) {
        var parent = el.parentElement;
        var idx = 0;
        if (parent) {
          var sibs = Array.prototype.filter.call(parent.children, function (c) {
            return c.classList && c.classList.contains('reveal');
          });
          idx = sibs.indexOf(el);
        }
        if (idx > 0) el.style.transitionDelay = Math.min(idx, 6) * 80 + 'ms';
        io.observe(el);
      });
    } else {
      revealAll();
    }
  } catch (e) {
    revealAll();
  }

  // Custom dot cursor. Only hidden native cursor is enabled by cursor-ready.
  var reduce = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  var coarse = window.matchMedia && window.matchMedia('(pointer: coarse)').matches;
  if (reduce || coarse) return;

  try {
    var dot = doc.createElement('div');
    dot.className = 'cursor-dot';
    var ring = doc.createElement('div');
    ring.className = 'cursor-ring';
    dot.setAttribute('aria-hidden', 'true');
    ring.setAttribute('aria-hidden', 'true');
    doc.body.append(dot, ring);

    var mx = window.innerWidth / 2;
    var my = window.innerHeight / 2;
    var rx = mx;
    var ry = my;

    window.addEventListener('mousemove', function (e) {
      mx = e.clientX;
      my = e.clientY;
    }, { passive: true });
    window.addEventListener('mouseleave', function () {
      dot.style.opacity = '0';
      ring.style.opacity = '0';
    });
    window.addEventListener('mouseenter', function () {
      dot.style.opacity = '1';
      ring.style.opacity = '1';
    });

    var hoverTargets = 'a, button, .shot, .info-item, .btn';
    doc.addEventListener('mouseover', function (e) {
      if (e.target && e.target.closest && e.target.closest(hoverTargets)) {
        doc.body.classList.add('cursor-hover');
      }
    });
    doc.addEventListener('mouseout', function (e) {
      if (e.target && e.target.closest && e.target.closest(hoverTargets)) {
        doc.body.classList.remove('cursor-hover');
      }
    });

    function loop() {
      dot.style.transform = 'translate(' + mx + 'px, ' + my + 'px) translate(-50%, -50%)';
      rx += (mx - rx) * 0.18;
      ry += (my - ry) * 0.18;
      ring.style.transform = 'translate(' + rx + 'px, ' + ry + 'px) translate(-50%, -50%)';
      window.requestAnimationFrame(loop);
    }
    dot.style.transform = 'translate(' + mx + 'px, ' + my + 'px) translate(-50%, -50%)';
    ring.style.transform = 'translate(' + rx + 'px, ' + ry + 'px) translate(-50%, -50%)';
    doc.body.classList.add('cursor-ready');
    window.requestAnimationFrame(loop);
  } catch (e) {
    // Never let cursor polish hide the native pointer
    doc.body.classList.remove('cursor-ready');
    root.classList.add('cursor-fallback');
  }
})();
