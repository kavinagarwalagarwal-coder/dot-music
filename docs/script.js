// Data
const CONTACTS = [
  { name: "Maya Chen", number: "555-0142", color: "blue", starred: true },
  { name: "Liam Park", number: "555-0287", color: "amber", starred: true },
  { name: "Sara Okafor", number: "555-0391", color: "red", starred: false },
  { name: "Jun Reyes", number: "555-0418", color: "blue", starred: true },
  { name: "Priya Nair", number: "555-0523", color: "amber", starred: false },
  { name: "Tomás Vega", number: "555-0634", color: "blue", starred: false },
  { name: "Aisha Bello", number: "555-0745", color: "red", starred: true },
  { name: "Kenji Ito", number: "555-0856", color: "amber", starred: false },
];
const RECENTS = [
  { name: "Maya Chen", type: "incoming", time: "2m ago", dur: "4:12" },
  { name: "Liam Park", type: "outgoing", time: "1h ago", dur: "1:08" },
  { name: "Unknown", type: "missed", time: "3h ago", dur: "" },
  { name: "Sara Okafor", type: "incoming", time: "5h ago", dur: "12:44" },
  { name: "Jun Reyes", type: "outgoing", time: "yesterday", dur: "0:32" },
  { name: "Priya Nair", type: "missed", time: "yesterday", dur: "" },
];

let number = "";
let activeTab = "keypad";
let callActive = false;
let callName = "MAYA";
let callTimer = 0;
let callInterval = null;
let muted = false, held = false, onKeypad = false;
let routeIndex = 0;
const routes = ["Speaker", "Earpiece", "Bluetooth", "Headset"];

// Elements
const $ = (s) => document.querySelector(s);
const $$ = (s) => document.querySelectorAll(s);

// Tab switching
function switchTab(tab) {
  activeTab = tab;
  $$(".tab").forEach((t) => t.classList.toggle("active", t.dataset.tab === tab));
  $$(".view").forEach((v) => v.classList.toggle("active", v.id === "view-" + tab));
  const titles = { keypad: "Keypad", recents: "Recents", people: "People", stars: "Stars" };
  $("#app-title").textContent = titles[tab];
  if (tab === "recents") renderRecents();
  if (tab === "people") renderPeople();
  if (tab === "stars") renderStars();
}
$$(".tab").forEach((t) => t.addEventListener("click", () => switchTab(t.dataset.tab)));

// Keypad
function updateNumber() {
  $("#number-text").textContent = number;
  $("#number-clear").style.visibility = number ? "visible" : "hidden";
}
$$(".key").forEach((k) => {
  k.addEventListener("click", () => {
    number += k.dataset.k;
    updateNumber();
    tap(k);
  });
});
$("#number-clear").addEventListener("click", () => { number = number.slice(0, -1); updateNumber(); });
updateNumber();

// Call
$("#call-btn").addEventListener("click", () => {
  if (!number) { showToast("Enter a number"); return; }
  // look up contact name
  const c = CONTACTS.find((x) => x.number.replace(/-/g, "") === number.replace(/-/g, ""));
  callName = c ? c.name.toUpperCase() : number;
  startCall(callName);
});

function startCall(name) {
  callActive = true;
  callName = name;
  callTimer = 0;
  muted = false; held = false; onKeypad = false; routeIndex = 0;
  $("#call-name").textContent = name;
  $("#call-state").textContent = "Calling…";
  $("#call-timer").textContent = "00:00";
  $("#call-minute-dots").innerHTML = "";
  $("#call-screen").hidden = false;
  updateCtrls();
  $("#route-label").textContent = routes[routeIndex];
  // after 1.5s "connected"
  setTimeout(() => {
    if (callActive) {
      $("#call-state").textContent = "Connected";
      startTimer();
      playGreeting();
    }
  }, 1500);
  startPortrait();
}

function startTimer() {
  if (callInterval) clearInterval(callInterval);
  callInterval = setInterval(() => {
    if (!callActive) return;
    callTimer++;
    const m = Math.floor(callTimer / 60);
    const s = callTimer % 60;
    $("#call-timer").textContent = `${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
    // minute dots
    const dots = Math.min(m + (callTimer >= 60 ? 0 : 0), 8);
    const total = Math.min(Math.ceil(callTimer / 60), 8);
    let html = "";
    for (let i = 0; i < 8; i++) html += `<span class="${i < total ? "on" : ""}"></span>`;
    $("#call-minute-dots").innerHTML = html;
  }, 1000);
}

function endCall() {
  callActive = false;
  if (callInterval) { clearInterval(callInterval); callInterval = null; }
  stopPortrait();
  $("#call-screen").hidden = true;
  $("#incall-keypad").hidden = true;
  showToast("Call ended");
}

$("#end-call").addEventListener("click", endCall);

// Controls
function updateCtrls() {
  $("#ctrl-mute").classList.toggle("on", muted);
  $("#ctrl-hold").classList.toggle("on", held);
  $("#ctrl-keypad").classList.toggle("on", onKeypad);
  $("#ctrl-mute .ctrl-icon").textContent = muted ? "🔇" : "🎤";
  $("#ctrl-hold .ctrl-icon").textContent = held ? "▶" : "⏸";
}
$("#ctrl-mute").addEventListener("click", () => { muted = !muted; updateCtrls(); tap($("#ctrl-mute")); });
$("#ctrl-hold").addEventListener("click", () => { held = !held; updateCtrls(); tap($("#ctrl-hold")); });
$("#ctrl-route").addEventListener("click", () => {
  routeIndex = (routeIndex + 1) % routes.length;
  $("#route-label").textContent = routes[routeIndex];
  tap($("#ctrl-route"));
});
$("#ctrl-keypad").addEventListener("click", () => {
  onKeypad = !onKeypad;
  $("#incall-keypad").hidden = !onKeypad;
  updateCtrls();
  tap($("#ctrl-keypad"));
});
$$(".ik").forEach((k) => k.addEventListener("click", () => { tap(k); showToast("DTMF " + k.dataset.k); }));

// Greeting (TTS)
function playGreeting() {
  if ("speechSynthesis" in window) {
    const u = new SpeechSynthesisUtterance("Hi, this is a practice call from Dot Phone.");
    u.rate = 1.0; u.pitch = 1.0;
    speechSynthesis.speak(u);
  }
}

// Recents
function renderRecents() {
  const list = $("#recents-list");
  list.innerHTML = RECENTS.map((r) => {
    const typeIcon = r.type === "incoming" ? "↙" : r.type === "outgoing" ? "↗" : "✕";
    const typeClass = r.type === "missed" ? "missed" : "";
    return `<div class="list-item" onclick="startCall('${r.name.toUpperCase()}')">
      <div class="avatar ${r.type === "missed" ? "red" : "blue"}">${r.name[0]}</div>
      <div class="item-main">
        <div class="item-name ${typeClass}">${r.name}</div>
        <div class="item-sub">${typeIcon} ${r.type} · ${r.dur || "—"}</div>
      </div>
      <div class="item-right"><div class="item-time">${r.time}</div></div>
    </div>`;
  }).join("");
}

// People
function renderPeople(q = "") {
  const list = $("#people-list");
  const filtered = CONTACTS.filter((c) => c.name.toLowerCase().includes(q.toLowerCase()) || c.number.includes(q));
  list.innerHTML = filtered.map((c) => `
    <div class="list-item" onclick="startCall('${c.name.toUpperCase()}')">
      <div class="avatar ${c.color}">${c.name[0]}</div>
      <div class="item-main">
        <div class="item-name">${c.name}</div>
        <div class="item-sub">${c.number}</div>
      </div>
      <div class="item-right"><div class="item-time">${c.starred ? "★" : ""}</div></div>
    </div>`).join("");
}
$("#people-search").addEventListener("input", (e) => renderPeople(e.target.value));

// Stars
function renderStars() {
  const grid = $("#stars-grid");
  const starred = CONTACTS.filter((c) => c.starred);
  grid.innerHTML = starred.map((c) => `
    <div class="star-card" onclick="startCall('${c.name.toUpperCase()}')">
      <div class="star-avatar ${c.color}">${c.name[0]}</div>
      <div class="star-name">${c.name.split(" ")[0]}</div>
      <div class="star-icon">★</div>
    </div>`).join("");
}

// Portrait canvas (spinning halftone dot portrait)
let portraitRAF = null;
let portraitT = 0;
let portraitRunning = false;
function startPortrait() {
  portraitRunning = true;
  const canvas = $("#call-portrait");
  const ctx = canvas.getContext("2d");
  function resize() {
    canvas.width = window.innerWidth * devicePixelRatio;
    canvas.height = window.innerHeight * devicePixelRatio;
    canvas.style.width = window.innerWidth + "px";
    canvas.style.height = window.innerHeight + "px";
  }
  resize();
  let last = 0;
  function frame(ts) {
    if (!portraitRunning) return;
    const dt = last ? (ts - last) / 1000 : 0;
    last = ts;
    portraitT += dt;
    drawPortrait(ctx, canvas, portraitT);
    portraitRAF = requestAnimationFrame(frame);
  }
  portraitRAF = requestAnimationFrame(frame);
  window.addEventListener("resize", resize);
}
function stopPortrait() {
  portraitRunning = false;
  if (portraitRAF) cancelAnimationFrame(portraitRAF);
}
function drawPortrait(ctx, canvas, t) {
  const w = canvas.width, h = canvas.height;
  ctx.fillStyle = "#050506";
  ctx.fillRect(0, 0, w, h);
  // faint dot grid
  ctx.fillStyle = "rgba(255,255,255,0.08)";
  const g = 14 * devicePixelRatio;
  for (let x = 0; x < w; x += g) for (let y = 0; y < h; y += g) ctx.fillRect(x, y, 1, 1);
  // spinning record
  const cx = w / 2, cy = h * 0.42;
  const R = Math.min(w, h) * 0.32;
  ctx.save();
  ctx.translate(cx, cy);
  ctx.rotate(t * 0.6);
  // rings of dots forming a face-like pattern
  const rings = 18;
  for (let i = 0; i < rings; i++) {
    const r = (i / rings) * R;
    const n = Math.max(6, Math.round(i * 4));
    for (let j = 0; j < n; j++) {
      const a = (j / n) * Math.PI * 2;
      const x = Math.cos(a) * r;
      const y = Math.sin(a) * r;
      // brightness pattern: face-like (brighter center, darker edges) with noise
      const dist = r / R;
      const face = Math.exp(-dist * dist * 2.2);
      const noise = 0.5 + 0.5 * Math.sin(a * 3 + i * 0.7 + t * 0.5);
      const bright = face * 0.7 + noise * 0.3 * (1 - dist);
      const sz = (1.2 + bright * 2.6) * devicePixelRatio;
      // color: red-ish core, blue edge
      const rr = Math.round(255 * (0.9 - dist * 0.4));
      const gg = Math.round(59 + dist * 40);
      const bb = Math.round(48 + dist * 120);
      ctx.beginPath();
      ctx.arc(x, y, sz, 0, Math.PI * 2);
      ctx.fillStyle = `rgba(${rr},${gg},${bb},${0.5 + bright * 0.5})`;
      ctx.fill();
    }
  }
  // core
  const grad = ctx.createRadialGradient(0, 0, 0, 0, 0, R * 0.15);
  grad.addColorStop(0, "rgba(255,59,48,0.9)");
  grad.addColorStop(1, "rgba(255,59,48,0)");
  ctx.fillStyle = grad;
  ctx.beginPath();
  ctx.arc(0, 0, R * 0.15, 0, Math.PI * 2);
  ctx.fill();
  ctx.restore();
  // ripple rings
  for (let i = 0; i < 3; i++) {
    const rr2 = R * (1.05 + 0.15 * ((t * 0.6 + i / 3) % 1));
    const alpha = (1 - (rr2 / R - 1.05) / 0.45) * 0.3;
    ctx.beginPath();
    ctx.arc(cx, cy, rr2, 0, Math.PI * 2);
    ctx.strokeStyle = `rgba(255,59,48,${Math.max(0, alpha)})`;
    ctx.lineWidth = 1 * devicePixelRatio;
    ctx.stroke();
  }
}

// Toast
function showToast(msg) {
  const t = $("#toast");
  t.textContent = msg;
  t.classList.add("show");
  clearTimeout(t._t);
  t._t = setTimeout(() => t.classList.remove("show"), 1800);
}

function tap(el) {
  el.style.transform = "scale(0.94)";
  setTimeout(() => (el.style.transform = ""), 120);
}

// Status bar time
function updateTime() {
  const d = new Date();
  $("#sb-time").textContent = `${String(d.getHours()).padStart(2, "0")}:${String(d.getMinutes()).padStart(2, "0")}`;
}
updateTime();
setInterval(updateTime, 30000);

// Init
renderRecents();
renderPeople();
renderStars();
switchTab("keypad");

// Expose for inline onclick
window.startCall = startCall;
window.switchTab = switchTab;
