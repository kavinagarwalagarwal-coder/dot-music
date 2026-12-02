// Animated dot field background
(function () {
  const c = document.getElementById('dotfield');
  if (!c) return;
  const ctx = c.getContext('2d');
  let w, h, dots;
  const DPR = Math.min(window.devicePixelRatio || 1, 2);
  function resize() {
    w = c.width = window.innerWidth * DPR;
    h = c.height = window.innerHeight * DPR;
    c.style.width = window.innerWidth + 'px';
    c.style.height = window.innerHeight + 'px';
    const count = Math.floor((window.innerWidth * window.innerHeight) / 9000);
    dots = [];
    for (let i = 0; i < count; i++) {
      dots.push({
        x: Math.random() * w,
        y: Math.random() * h,
        r: (Math.random() * 1.0 + 0.3) * DPR,
        vx: (Math.random() - 0.5) * 0.15 * DPR,
        vy: (Math.random() - 0.5) * 0.15 * DPR,
        a: Math.random() * 0.5 + 0.2,
      });
    }
  }
  let mx = -1000, my = -1000;
  window.addEventListener('mousemove', (e) => { mx = e.clientX * DPR; my = e.clientY * DPR; });
  function tick() {
    ctx.clearRect(0, 0, w, h);
    for (const d of dots) {
      d.x += d.vx; d.y += d.vy;
      if (d.x < 0) d.x = w; if (d.x > w) d.x = 0;
      if (d.y < 0) d.y = h; if (d.y > h) d.y = 0;
      const dx = d.x - mx, dy = d.y - my;
      const dist = Math.hypot(dx, dy);
      if (dist < 120 * DPR) {
        const f = (120 * DPR - dist) / (120 * DPR);
        d.x += dx * f * 0.02;
        d.y += dy * f * 0.02;
      }
      ctx.beginPath();
      ctx.arc(d.x, d.y, d.r, 0, Math.PI * 2);
      ctx.fillStyle = `rgba(255, 255, 255, ${d.a})`;
      ctx.fill();
    }
    requestAnimationFrame(tick);
  }
  resize();
  window.addEventListener('resize', resize);
  tick();
})();

// Reveal on scroll
(function () {
  const io = new IntersectionObserver((entries) => {
    entries.forEach((e) => {
      if (e.isIntersecting) {
        e.target.classList.add('in');
        io.unobserve(e.target);
      }
    });
  }, { threshold: 0.12 });
  document.querySelectorAll('.reveal, .reveal-stagger, .bento, .screens-row, .privacy-grid, .steps').forEach((el) => {
    el.classList.add('reveal-stagger');
    io.observe(el);
  });
  // single reveals
  document.querySelectorAll('section > .section-head, .hero-copy, .hero-visual, .download-card, .marquee').forEach((el) => {
    el.classList.add('reveal');
    io.observe(el);
  });
})();

// Counter animation
(function () {
  const nums = document.querySelectorAll('[data-count]');
  const io = new IntersectionObserver((entries) => {
    entries.forEach((e) => {
      if (!e.isIntersecting) return;
      const el = e.target;
      const target = parseInt(el.dataset.count, 10);
      const suffix = el.dataset.suffix || '';
      const duration = 1200;
      const start = performance.now();
      function step(t) {
        const p = Math.min((t - start) / duration, 1);
        const eased = 1 - Math.pow(1 - p, 3);
        el.textContent = Math.round(target * eased) + (p === 1 ? suffix : '');
        if (p < 1) requestAnimationFrame(step);
      }
      requestAnimationFrame(step);
      io.unobserve(el);
    });
  }, { threshold: 0.4 });
  nums.forEach((n) => io.observe(n));
})();

// Card mouse parallax glow
(function () {
  document.querySelectorAll('.card').forEach((card) => {
    card.addEventListener('mousemove', (e) => {
      const r = card.getBoundingClientRect();
      const x = ((e.clientX - r.left) / r.width) * 100;
      const y = ((e.clientY - r.top) / r.height) * 100;
      card.style.setProperty('--mx', x + '%');
      card.style.setProperty('--my', y + '%');
    });
  });
})();

// Smooth in-page scrolling
document.querySelectorAll('a[href^="#"]').forEach((a) => {
  a.addEventListener('click', (e) => {
    const id = a.getAttribute('href');
    if (id && id.length > 1) {
      const el = document.querySelector(id);
      if (el) { e.preventDefault(); el.scrollIntoView({ behavior: 'smooth', block: 'start' }); }
    }
  });
});
