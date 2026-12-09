const SNOW_CANVAS_ID = 'winterSnowCanvas';
const DOCK_SNOW_CANVAS_ID = 'winterDockSnowCanvas';
const DOCK_ORNAMENTS_CANVAS_ID = 'winterDockOrnamentsCanvas';
const DESKTOP_BOTTOM_HOST_ID = 'winterDesktopBottomHost';
const DESKTOP_SNOW_CANVAS_ID = 'winterDesktopSnowCanvas';
const DESKTOP_ORNAMENTS_CANVAS_ID = 'winterDesktopOrnamentsCanvas';
const TOP_GARLAND_ID = 'winterTopGarland';

// 1:1 constants with Android WinterThemeEffects.kt (DockSnowSimulation & SnowFieldState)
const DOCK_BINS = 56;
const DEPOSIT_KERNEL = [0.14, 0.38, 0.72, 1.0, 0.72, 0.38, 0.14];
const SLOPE_THRESHOLD = 1.45;
const DOCK_CORNER_INSET = 18;
const MAX_DOCK_SNOW_PX = 12.5;
const TOP_GARLAND_HEIGHT_PX = 20;
const ORNAMENTS_HEIGHT_PX = 22;
const SNOW_CANVAS_HEIGHT_PX = 20;

let winterEnabled = false;
let rafId = null;
let flakes = [];
let targetDockHeights = new Float32Array(DOCK_BINS);
let displayDockHeights = new Float32Array(DOCK_BINS);
let shedClumps = [];
let snowInitialized = false;
let lastTickMs = 0;
let elapsedSec = 0;
let listenersBound = false;
let shakeTimeoutId = null;
let lastActiveSpan = null; // { left, right, top, width, mode: 'dock' | 'desktop' }
let lastGarlandLeftPx = -1;
let lastGarlandWidthPx = -1;
let lastDesktopLeftPx = -1;
let lastDesktopWidthPx = -1;

function prefersReducedMotion() {
  return typeof window !== 'undefined'
    && typeof window.matchMedia === 'function'
    && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
}

function isDarkActiveTheme() {
  const theme = document.body?.dataset?.theme || 'MODERN';
  return theme === 'MODERN_DARK' || theme === 'STREET';
}

function dockMaxCapAt(u) {
  const clamped = Math.max(0, Math.min(1, u));
  const envelope = Math.pow(Math.max(0, Math.sin(clamped * Math.PI)), 0.42);
  return MAX_DOCK_SNOW_PX * envelope;
}

function initDockHeights(initialScale = 0) {
  targetDockHeights = new Float32Array(DOCK_BINS);
  displayDockHeights = new Float32Array(DOCK_BINS);
  if (initialScale <= 0) {
    snowInitialized = true;
    return;
  }
  for (let i = 0; i < DOCK_BINS; i++) {
    const u = i / (DOCK_BINS - 1);
    const cap = dockMaxCapAt(u);
    const wave = 0.72 + 0.28 * Math.sin(u * Math.PI * 5.2 + 0.6);
    const val = Math.max(0, Math.min(cap, cap * initialScale * wave));
    targetDockHeights[i] = val;
    displayDockHeights[i] = val;
  }
  targetDockHeights[0] = 0;
  targetDockHeights[DOCK_BINS - 1] = 0;
  displayDockHeights[0] = 0;
  displayDockHeights[DOCK_BINS - 1] = 0;
  snowInitialized = true;
}

function sampleDockSnow(u) {
  const clamped = Math.max(0, Math.min(1, u));
  const f = clamped * (DOCK_BINS - 1);
  const i0 = Math.max(0, Math.min(DOCK_BINS - 1, Math.floor(f)));
  const i1 = Math.min(DOCK_BINS - 1, i0 + 1);
  const frac = f - i0;
  return displayDockHeights[i0] * (1 - frac) + displayDockHeights[i1] * frac;
}

function depositOnDock(u, radius) {
  const center = Math.max(0, Math.min(DOCK_BINS - 1, Math.round(u * (DOCK_BINS - 1))));
  const amount = 0.52 + radius * 0.24;
  for (let k = -3; k <= 3; k++) {
    const idx = center + k;
    if (idx <= 0 || idx >= DOCK_BINS - 1) continue;
    const cap = dockMaxCapAt(idx / (DOCK_BINS - 1));
    if (cap <= 0.1) continue;
    const cur = targetDockHeights[idx];
    const headroom = Math.max(0.10, (cap - cur) / cap);
    targetDockHeights[idx] = Math.min(cap, cur + amount * DEPOSIT_KERNEL[k + 3] * headroom);
  }
  relaxDockAvalanche();
}

function relaxDockAvalanche() {
  for (let i = 1; i < DOCK_BINS - 1; i++) {
    const h = targetDockHeights[i];
    const leftDiff = h - targetDockHeights[i - 1];
    if (leftDiff > SLOPE_THRESHOLD && i > 1) {
      const flow = (leftDiff - SLOPE_THRESHOLD) * 0.30;
      targetDockHeights[i] -= flow;
      targetDockHeights[i - 1] += flow;
    }
    const rightDiff = h - targetDockHeights[i + 1];
    if (rightDiff > SLOPE_THRESHOLD && i < DOCK_BINS - 2) {
      const flow = (rightDiff - SLOPE_THRESHOLD) * 0.30;
      targetDockHeights[i] -= flow;
      targetDockHeights[i + 1] += flow;
    }
  }
  for (let i = 2; i < DOCK_BINS - 2; i++) {
    const avg = (targetDockHeights[i - 1] + targetDockHeights[i + 1]) * 0.5;
    const next = targetDockHeights[i] + (avg - targetDockHeights[i]) * 0.12;
    const cap = dockMaxCapAt(i / (DOCK_BINS - 1));
    targetDockHeights[i] = Math.max(0, Math.min(cap, next));
  }
  targetDockHeights[0] = 0;
  targetDockHeights[DOCK_BINS - 1] = 0;
}

function stepDisplayDockHeights(dt) {
  if (dt <= 0) return;
  const factor = 1 - Math.exp(-dt * 2.6);
  for (let i = 1; i < DOCK_BINS - 1; i++) {
    const diff = targetDockHeights[i] - displayDockHeights[i];
    if (Math.abs(diff) < 0.002) {
      displayDockHeights[i] = targetDockHeights[i];
    } else {
      displayDockHeights[i] += diff * factor;
    }
  }
  displayDockHeights[0] = 0;
  displayDockHeights[DOCK_BINS - 1] = 0;
}

function getMainContentBounds() {
  const vw = Math.max(320, Math.round(window.innerWidth || 390));
  const isDesktop = vw >= 1024;
  const target = isDesktop
    ? (document.getElementById('mainContent') || document.querySelector('.app-shell'))
    : (document.querySelector('.app-shell') || document.getElementById('mainContent'));
  if (target) {
    const r = target.getBoundingClientRect();
    if (r.width >= 200) {
      const left = Math.max(0, Math.round(r.left));
      const maxWidth = Math.max(200, vw - left);
      return {
        left,
        width: Math.min(maxWidth, Math.max(240, Math.round(r.width)))
      };
    }
  }
  const width = Math.min(vw, 480);
  return {
    left: Math.max(0, Math.round((vw - width) * 0.5)),
    width
  };
}

function isDockVisible() {
  const dock = document.getElementById('bottomDock');
  if (!dock) return false;
  const r = dock.getBoundingClientRect();
  return r.width > DOCK_CORNER_INSET * 2 + 20 && r.height > 0;
}

function syncDesktopBottomHostBounds() {
  const host = document.getElementById(DESKTOP_BOTTOM_HOST_ID);
  if (!host) return null;
  const dockShown = isDockVisible();
  if (dockShown || (window.innerWidth || 0) < 1024) {
    if (host.style.display !== 'none') host.style.display = 'none';
    return null;
  }
  if (host.style.display !== 'block') host.style.display = 'block';
  const bounds = getMainContentBounds();
  if (lastDesktopLeftPx !== bounds.left || lastDesktopWidthPx !== bounds.width) {
    lastDesktopLeftPx = bounds.left;
    lastDesktopWidthPx = bounds.width;
    host.style.left = `${bounds.left}px`;
    host.style.width = `${bounds.width}px`;
  }
  return bounds;
}

function getActiveSnowSpan(canvasRect = null, canvasHeight = 844) {
  const offX = canvasRect ? canvasRect.left : 0;
  const offY = canvasRect ? canvasRect.top : 0;

  const dock = document.getElementById('bottomDock');
  if (dock) {
    const r = dock.getBoundingClientRect();
    if (r.width > DOCK_CORNER_INSET * 2 + 20 && r.height > 0) {
      const left = (r.left - offX) + DOCK_CORNER_INSET;
      const right = (r.right - offX) - DOCK_CORNER_INSET;
      const top = (r.top - offY) + 1.0; // 1:1 with Android: localTop + 1.0.dp
      lastActiveSpan = { left, right, top, width: right - left, mode: 'dock' };
      return lastActiveSpan;
    }
  }

  // Desktop (>= 1024px, #bottomDock hidden): align cleanly to #mainContent bottom edge
  const bounds = syncDesktopBottomHostBounds();
  if (bounds && bounds.width > DOCK_CORNER_INSET * 2 + 20) {
    const left = (bounds.left - offX) + DOCK_CORNER_INSET;
    const right = (bounds.left + bounds.width - offX) - DOCK_CORNER_INSET;
    const top = Math.max(40, canvasHeight - 2.0);
    lastActiveSpan = { left, right, top, width: right - left, mode: 'desktop' };
    return lastActiveSpan;
  }

  return null;
}

function createFlakePool(width, height) {
  // 1:1 with Android SNOWFLAKE_COUNT = 44 on mobile, scaled proportionally on wider screens
  const count = width <= 520 ? 44 : Math.min(72, Math.max(44, Math.round((width / 390) * 32)));
  const arr = [];
  const l0End = Math.round(count * (16 / 44));
  const l1End = Math.round(count * (33 / 44));
  for (let i = 0; i < count; i++) {
    const layer = i < l0End ? 0 : i < l1End ? 1 : 2;
    const speedPx = layer === 0
      ? 24 + Math.random() * 14
      : layer === 1
        ? 40 + Math.random() * 18
        : 58 + Math.random() * 22;
    const radius = layer === 0
      ? 1.3 + Math.random() * 0.8
      : layer === 1
        ? 2.1 + Math.random() * 1.0
        : 2.9 + Math.random() * 1.2;
    const amp = layer === 0
      ? 6 + Math.random() * 6
      : layer === 1
        ? 10 + Math.random() * 8
        : 14 + Math.random() * 9;
    const alpha = layer === 0
      ? 0.28 + Math.random() * 0.16
      : layer === 1
        ? 0.44 + Math.random() * 0.18
        : 0.58 + Math.random() * 0.18;
    // Stratified vertical distribution guarantees smooth steady flake arrival from t=0 onward
    const y = ((i + Math.random()) / count) * height;
    arr.push({
      baseXNorm: Math.random(),
      y,
      layer,
      speedPx,
      radius,
      amp,
      freq: 0.55 + Math.random() * 0.75,
      phase: Math.random() * Math.PI * 2,
      alpha
    });
  }
  return arr;
}

function sizeCanvasToViewport(canvas) {
  const rect = canvas.getBoundingClientRect();
  const w = Math.max(320, Math.round(rect.width || window.innerWidth || 390));
  const h = Math.max(360, Math.round(rect.height || window.innerHeight || 844));
  const dpr = Math.min(2, window.devicePixelRatio || 1);
  if (canvas.width !== Math.round(w * dpr) || canvas.height !== Math.round(h * dpr)) {
    canvas.width = Math.round(w * dpr);
    canvas.height = Math.round(h * dpr);
  }
  return { w, h, dpr, rect };
}

function traceDockSnowCurve(ctx, span, offsetY, smoothT) {
  const stepX = span.width / (DOCK_BINS - 1);
  const yAt = (idx) => span.top - Math.max(0, displayDockHeights[idx] + offsetY);
  const lipY = span.top + 1.2 * smoothT;
  ctx.beginPath();
  ctx.moveTo(span.left, lipY);
  for (let i = 0; i < DOCK_BINS - 1; i++) {
    const x0 = span.left + i * stepX;
    const y0 = yAt(i);
    const x1 = span.left + (i + 1) * stepX;
    const y1 = yAt(i + 1);
    ctx.quadraticCurveTo(x0, y0, (x0 + x1) * 0.5, (y0 + y1) * 0.5);
  }
  ctx.lineTo(span.right, lipY);
}

function drawDockSnowBlanket(ctx, span, dark) {
  let peakDp = 0;
  for (let i = 0; i < DOCK_BINS; i++) {
    if (displayDockHeights[i] > peakDp) peakDp = displayDockHeights[i];
  }
  if (peakDp < 0.04) return;

  // 1:1 with Android WinterSnowfallOverlay smoothstep lip growth, 100% opaque main snow fill
  const rawT = Math.max(0, Math.min(1, (peakDp - 0.04) / 1.45));
  const smoothT = rawT * rawT * (3 - 2 * rawT);
  const lipY = span.top + 1.2 * smoothT;

  ctx.save();
  ctx.globalAlpha = 1;

  // 1) Shadow rim behind crest (Android: 0xFFAAC8EA@0.30 dark, 0xFF88ACD2@0.36 light)
  traceDockSnowCurve(ctx, span, 0.75 * smoothT, smoothT);
  ctx.quadraticCurveTo(
    span.left + span.width * 0.5,
    span.top + 2.3 * smoothT,
    span.left,
    lipY
  );
  ctx.closePath();
  ctx.fillStyle = dark
    ? `rgba(170, 200, 234, ${(0.30 * smoothT).toFixed(3)})`
    : `rgba(136, 172, 210, ${(0.36 * smoothT).toFixed(3)})`;
  ctx.fill();

  // 2) Main smooth organic snow cushion (100% opaque theme colors matching Android stops 0.0 / 0.60 / 1.0)
  traceDockSnowCurve(ctx, span, 0, smoothT);
  ctx.quadraticCurveTo(
    span.left + span.width * 0.5,
    span.top + 2.3 * smoothT,
    span.left,
    lipY
  );
  ctx.closePath();
  const grad = ctx.createLinearGradient(0, span.top - (peakDp + 1), 0, span.top + 2.5);
  if (dark) {
    grad.addColorStop(0.0, '#FCFEFF');
    grad.addColorStop(0.60, '#E8F2FE');
    grad.addColorStop(1.0, '#C4D8F0');
  } else {
    grad.addColorStop(0.0, '#FFFFFF');
    grad.addColorStop(0.60, '#EEF6FF');
    grad.addColorStop(1.0, '#CADFF4');
  }
  ctx.fillStyle = grad;
  ctx.fill();

  // 3) Upper edge frost highlight contour (Android: 0.95.dp round stroke)
  traceDockSnowCurve(ctx, span, 0, smoothT);
  ctx.strokeStyle = dark
    ? `rgba(255, 255, 255, ${(0.72 * smoothT).toFixed(3)})`
    : `rgba(154, 188, 224, ${(0.65 * smoothT).toFixed(3)})`;
  ctx.lineWidth = 0.95;
  ctx.lineCap = 'round';
  ctx.stroke();

  ctx.restore();
}

function renderSnowCanvasElement(canvasEl, dark, baseOffsetFromBottomPx) {
  if (!canvasEl) return;
  const rect = canvasEl.getBoundingClientRect();
  const cssW = Math.round(rect.width);
  const cssH = Math.round(rect.height || SNOW_CANVAS_HEIGHT_PX);
  if (cssW <= DOCK_CORNER_INSET * 2 + 20 || cssH <= 0) return;
  const dpr = Math.min(2, window.devicePixelRatio || 1);
  const targetW = Math.round(cssW * dpr);
  const targetH = Math.round(cssH * dpr);
  if (canvasEl.width !== targetW || canvasEl.height !== targetH) {
    canvasEl.width = targetW;
    canvasEl.height = targetH;
  }
  const dCtx = canvasEl.getContext('2d');
  if (!dCtx) return;
  dCtx.setTransform(dpr, 0, 0, dpr, 0, 0);
  dCtx.clearRect(0, 0, cssW, cssH);

  const localSpan = {
    left: DOCK_CORNER_INSET,
    right: cssW - DOCK_CORNER_INSET,
    top: cssH - baseOffsetFromBottomPx,
    width: cssW - DOCK_CORNER_INSET * 2
  };
  drawDockSnowBlanket(dCtx, localSpan, dark);
}

function drawRoundedRectPath(ctx, x, y, w, h, r) {
  const rad = Math.min(r, w * 0.5, h * 0.5);
  ctx.beginPath();
  ctx.moveTo(x + rad, y);
  ctx.lineTo(x + w - rad, y);
  ctx.quadraticCurveTo(x + w, y, x + w, y + rad);
  ctx.lineTo(x + w, y + h - rad);
  ctx.quadraticCurveTo(x + w, y + h, x + w - rad, y + h);
  ctx.lineTo(x + rad, y + h);
  ctx.quadraticCurveTo(x, y + h, x, y + h - rad);
  ctx.lineTo(x, y + rad);
  ctx.quadraticCurveTo(x, y, x + rad, y);
  ctx.closePath();
}

// 1:1 port of Android WinterDockMiniOrnamentsOverlay (WinterThemeEffects.kt lines 597-705)
function drawMiniOrnamentsCanvas(canvasEl, dark) {
  if (!canvasEl) return;
  const rect = canvasEl.getBoundingClientRect();
  const w = Math.round(rect.width);
  const h = Math.round(rect.height || ORNAMENTS_HEIGHT_PX);
  if (w <= 40 || h <= 0) return;
  const dpr = Math.min(2, window.devicePixelRatio || 1);
  const targetW = Math.round(w * dpr);
  const targetH = Math.round(h * dpr);
  if (canvasEl.width !== targetW || canvasEl.height !== targetH) {
    canvasEl.width = targetW;
    canvasEl.height = targetH;
  }
  const ctx = canvasEl.getContext('2d');
  if (!ctx) return;

  ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  ctx.clearRect(0, 0, w, h);

  const pineColor = dark ? '#4CA86B' : '#2B6F4B';
  const trunkColor = dark ? '#7B5335' : '#5D3A22';
  const deerColor = dark ? '#D2A97E' : '#835834';
  const giftRed = '#D64545';
  const ribbonGold = '#F3C55E';
  const snowWhite = '#F6FAFF';

  const sy = h / 22;
  const base = h - 1.5 * sy;

  // 1) Left (~11%): Snow-dusted mini pine tree with star & micro lights
  const tx = w * 0.11;
  drawRoundedRectPath(ctx, tx - 1.4 * sy, base - 3 * sy, 2.8 * sy, 3.2 * sy, 1 * sy);
  ctx.fillStyle = trunkColor;
  ctx.fill();

  ctx.beginPath();
  ctx.moveTo(tx, base - 16.5 * sy);
  ctx.lineTo(tx - 4.8 * sy, base - 9.2 * sy);
  ctx.lineTo(tx - 2.6 * sy, base - 9.2 * sy);
  ctx.lineTo(tx - 7.0 * sy, base - 2.6 * sy);
  ctx.lineTo(tx + 7.0 * sy, base - 2.6 * sy);
  ctx.lineTo(tx + 2.6 * sy, base - 9.2 * sy);
  ctx.lineTo(tx + 4.8 * sy, base - 9.2 * sy);
  ctx.closePath();
  ctx.fillStyle = pineColor;
  ctx.fill();

  ctx.beginPath();
  ctx.moveTo(tx, base - 16.2 * sy);
  ctx.lineTo(tx - 2.9 * sy, base - 12.1 * sy);
  ctx.quadraticCurveTo(tx, base - 13.0 * sy, tx + 2.9 * sy, base - 12.1 * sy);
  ctx.closePath();
  ctx.fillStyle = 'rgba(246, 250, 255, 0.92)';
  ctx.fill();

  ctx.fillStyle = ribbonGold;
  ctx.beginPath();
  ctx.arc(tx, base - 17.5 * sy, 1.7 * sy, 0, Math.PI * 2);
  ctx.fill();

  ctx.fillStyle = '#E5484D';
  ctx.beginPath();
  ctx.arc(tx - 1.8 * sy, base - 7.2 * sy, 1.0 * sy, 0, Math.PI * 2);
  ctx.fill();

  ctx.fillStyle = ribbonGold;
  ctx.beginPath();
  ctx.arc(tx + 2.1 * sy, base - 5.4 * sy, 1.0 * sy, 0, Math.PI * 2);
  ctx.fill();

  // 2) Mid-left (~34%): Playful miniature Santa cap + tiny snowball
  const hx = w * 0.34;
  ctx.save();
  ctx.translate(hx, base - 3 * sy);
  ctx.rotate((-12 * Math.PI) / 180);
  ctx.translate(-hx, -(base - 3 * sy));

  ctx.beginPath();
  ctx.moveTo(hx - 5.2 * sy, base - 2.8 * sy);
  ctx.bezierCurveTo(
    hx - 3.6 * sy, base - 8.8 * sy,
    hx + 1.0 * sy, base - 10.8 * sy,
    hx + 6.0 * sy, base - 8.4 * sy
  );
  ctx.bezierCurveTo(
    hx + 4.2 * sy, base - 6.6 * sy,
    hx + 3.4 * sy, base - 4.6 * sy,
    hx + 4.2 * sy, base - 2.8 * sy
  );
  ctx.closePath();
  ctx.fillStyle = '#D9383A';
  ctx.fill();

  drawRoundedRectPath(ctx, hx - 6.0 * sy, base - 3.6 * sy, 11.2 * sy, 3.0 * sy, 1.5 * sy);
  ctx.fillStyle = snowWhite;
  ctx.fill();

  ctx.fillStyle = '#FFFFFF';
  ctx.beginPath();
  ctx.arc(hx + 6.5 * sy, base - 8.0 * sy, 1.65 * sy, 0, Math.PI * 2);
  ctx.fill();
  ctx.restore();

  ctx.fillStyle = snowWhite;
  ctx.beginPath();
  ctx.arc(hx + 9.2 * sy, base - 2.0 * sy, 2.0 * sy, 0, Math.PI * 2);
  ctx.fill();

  // 3) Mid-right (~74%): Cute mini reindeer with delicate antlers & tiny red Rudolph nose
  const dx = w * 0.74;
  ctx.beginPath();
  ctx.moveTo(dx - 5.2 * sy, base);
  ctx.lineTo(dx - 4.6 * sy, base - 5.4 * sy);
  ctx.lineTo(dx + 1.8 * sy, base - 5.8 * sy);
  ctx.lineTo(dx + 3.4 * sy, base - 11.4 * sy);
  ctx.lineTo(dx + 6.8 * sy, base - 11.8 * sy);
  ctx.lineTo(dx + 5.8 * sy, base - 9.6 * sy);
  ctx.lineTo(dx + 3.8 * sy, base - 9.0 * sy);
  ctx.lineTo(dx + 3.6 * sy, base - 4.5 * sy);
  ctx.lineTo(dx + 4.0 * sy, base);
  ctx.lineTo(dx + 2.4 * sy, base);
  ctx.lineTo(dx + 1.8 * sy, base - 3.4 * sy);
  ctx.lineTo(dx - 2.6 * sy, base - 3.4 * sy);
  ctx.lineTo(dx - 3.4 * sy, base);
  ctx.closePath();
  ctx.fillStyle = deerColor;
  ctx.fill();

  ctx.strokeStyle = deerColor;
  ctx.lineCap = 'round';
  ctx.lineWidth = 1.1 * sy;
  ctx.beginPath();
  ctx.moveTo(dx + 3.6 * sy, base - 11.4 * sy);
  ctx.lineTo(dx + 1.4 * sy, base - 15.6 * sy);
  ctx.stroke();

  ctx.lineWidth = 1.0 * sy;
  ctx.beginPath();
  ctx.moveTo(dx + 2.5 * sy, base - 13.5 * sy);
  ctx.lineTo(dx + 4.2 * sy, base - 15.0 * sy);
  ctx.stroke();

  ctx.fillStyle = '#E53935';
  ctx.beginPath();
  ctx.arc(dx + 7.1 * sy, base - 11.1 * sy, 1.15 * sy, 0, Math.PI * 2);
  ctx.fill();

  // 4) Right (~88%): Wrapped mini gift box with ribbon & double-loop bow
  const gx = w * 0.88;
  const gw = 11.2 * sy;
  const gh = 9.6 * sy;
  drawRoundedRectPath(ctx, gx - gw * 0.5, base - gh, gw, gh, 2.0 * sy);
  ctx.fillStyle = giftRed;
  ctx.fill();

  ctx.fillStyle = ribbonGold;
  ctx.fillRect(gx - 0.9 * sy, base - gh, 1.8 * sy, gh);
  ctx.fillRect(gx - gw * 0.5, base - gh * 0.56, gw, 1.7 * sy);

  ctx.strokeStyle = ribbonGold;
  ctx.lineWidth = 1.1 * sy;
  ctx.beginPath();
  ctx.arc(gx - 1.8 * sy, base - gh - 1.2 * sy, 1.6 * sy, 0, Math.PI * 2);
  ctx.stroke();
  ctx.beginPath();
  ctx.arc(gx + 1.8 * sy, base - gh - 1.2 * sy, 1.6 * sy, 0, Math.PI * 2);
  ctx.stroke();
}

function drawActiveBottomSnowAndOrnaments(dark) {
  if (isDockVisible()) {
    const host = document.getElementById(DESKTOP_BOTTOM_HOST_ID);
    if (host && host.style.display !== 'none') host.style.display = 'none';
    drawMiniOrnamentsCanvas(document.getElementById(DOCK_ORNAMENTS_CANVAS_ID), dark);
    renderSnowCanvasElement(document.getElementById(DOCK_SNOW_CANVAS_ID), dark, 3);
  } else {
    const bounds = syncDesktopBottomHostBounds();
    if (bounds) {
      drawMiniOrnamentsCanvas(document.getElementById(DESKTOP_ORNAMENTS_CANVAS_ID), dark);
      renderSnowCanvasElement(document.getElementById(DESKTOP_SNOW_CANVAS_ID), dark, 2.5);
    }
  }
}

function updateAndDrawShedClumps(ctx, dt, h, dark) {
  if (shedClumps.length === 0) return;
  const next = [];
  const baseRgb = dark ? '242,248,255' : '195,218,242';
  for (let i = 0; i < shedClumps.length; i++) {
    const c = shedClumps[i];
    if (dt > 0) {
      c.vy += 360 * dt;
      c.x += c.vx * dt;
      c.y += c.vy * dt;
      c.vx *= 0.985;
      c.life -= dt * 1.05;
    }
    if (c.life <= 0 || c.y > h + 16) continue;
    const a = Math.max(0, Math.min(0.95, c.life * c.alpha));
    ctx.fillStyle = `rgba(${baseRgb},${a.toFixed(3)})`;
    ctx.beginPath();
    ctx.arc(c.x, c.y, c.r, 0, Math.PI * 2);
    ctx.fill();
    ctx.fillStyle = `rgba(255,255,255,${Math.min(0.9, a * 0.7).toFixed(3)})`;
    ctx.beginPath();
    ctx.arc(c.x - c.r * 0.22, c.y - c.r * 0.22, c.r * 0.48, 0, Math.PI * 2);
    ctx.fill();
    next.push(c);
  }
  shedClumps = next;
}

function drawSnowFrame(dt, animate) {
  const canvas = document.getElementById(SNOW_CANVAS_ID);
  if (!canvas || !winterEnabled) return;
  const ctx = canvas.getContext('2d');
  if (!ctx) return;
  const { w, h, dpr, rect } = sizeCanvasToViewport(canvas);
  if (flakes.length === 0) {
    flakes = createFlakePool(w, h);
  }
  if (!snowInitialized) {
    initDockHeights(animate ? 0 : 0.65);
  }
  const span = getActiveSnowSpan(rect, h);

  if (animate && dt > 0) {
    stepDisplayDockHeights(dt);
  }

  ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  ctx.clearRect(0, 0, w, h);

  const dark = isDarkActiveTheme();
  const farRgb = dark ? '214,230,250' : '147,179,214';
  const midRgb = dark ? '237,245,255' : '123,159,201';
  const nearRgb = dark ? '255,255,255' : '105,145,191';
  const coreRgb = dark ? '255,255,255' : '243,248,255';

  for (let i = 0; i < flakes.length; i++) {
    const f = flakes[i];
    const prevY = f.y;
    if (animate && dt > 0) {
      f.y += f.speedPx * dt;
    }
    const sway = Math.sin(elapsedSec * f.freq + f.phase) * f.amp;
    const px = ((f.baseXNorm * w + sway) % w + w) % w;

    // Collide & accumulate on top of active surface (mobile dock or desktop #mainContent bottom)
    if (animate && dt > 0 && span && px >= span.left && px <= span.right) {
      const u = Math.max(0, Math.min(1, (px - span.left) / span.width));
      const surfaceY = span.top - sampleDockSnow(u);
      if (prevY <= span.top + 8 && f.y + f.radius >= surfaceY) {
        depositOnDock(u, f.radius);
        f.y = -f.radius - (4 + Math.random() * 24);
        f.baseXNorm = Math.random();
        continue;
      }
    }

    if (animate && dt > 0 && f.y - f.radius > h + 10) {
      f.y = -f.radius - (4 + Math.random() * 24);
      f.baseXNorm = Math.random();
      continue;
    }

    const py = f.y;
    if (py < -8 || py > h) continue;
    const rgb = f.layer === 0 ? farRgb : f.layer === 1 ? midRgb : nearRgb;

    ctx.fillStyle = `rgba(${rgb},${f.alpha.toFixed(3)})`;
    ctx.beginPath();
    ctx.arc(px, py, f.radius, 0, Math.PI * 2);
    ctx.fill();

    if (f.layer === 2) {
      const coreAlpha = Math.min(0.75, f.alpha * 0.72);
      ctx.fillStyle = `rgba(${coreRgb},${coreAlpha.toFixed(3)})`;
      ctx.beginPath();
      ctx.arc(px, py, f.radius * 0.45, 0, Math.PI * 2);
      ctx.fill();
    }
  }

  drawTopGarlandCanvas(dark, animate);
  drawActiveBottomSnowAndOrnaments(dark);
  updateAndDrawShedClumps(ctx, animate ? dt : 0, h, dark);
}

function syncTopGarlandBounds(canvas) {
  const bounds = getMainContentBounds();
  if (lastGarlandLeftPx !== bounds.left || lastGarlandWidthPx !== bounds.width) {
    lastGarlandLeftPx = bounds.left;
    lastGarlandWidthPx = bounds.width;
    canvas.style.left = `${bounds.left}px`;
    canvas.style.width = `${bounds.width}px`;
    canvas.style.right = 'auto';
  }
  return bounds;
}

// 1:1 port of Android WinterTopGarlandOverlay (WinterThemeEffects.kt lines 711-788)
function drawTopGarlandCanvas(dark, animate = true) {
  const canvas = document.getElementById(TOP_GARLAND_ID);
  if (!canvas || !winterEnabled) return;
  const { width: w } = syncTopGarlandBounds(canvas);
  const h = TOP_GARLAND_HEIGHT_PX;
  const dpr = Math.min(2, window.devicePixelRatio || 1);
  const targetW = Math.round(w * dpr);
  const targetH = Math.round(h * dpr);
  if (canvas.width !== targetW || canvas.height !== targetH) {
    canvas.width = targetW;
    canvas.height = targetH;
  }
  const ctx = canvas.getContext('2d');
  if (!ctx) return;

  ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  ctx.clearRect(0, 0, w, h);

  const bulbCount = Math.max(11, Math.round(w / 38));
  const segs = Math.max(5, Math.round(w / 78));
  const sag = 6.2;
  const topY = 2.5;
  const segW = w / segs;

  // Delicate sagging wire
  ctx.beginPath();
  ctx.moveTo(0, topY);
  for (let s = 0; s < segs; s++) {
    const x0 = s * segW;
    const x1 = (s + 1) * segW;
    ctx.quadraticCurveTo((x0 + x1) * 0.5, topY + sag, x1, topY);
  }
  ctx.strokeStyle = dark ? 'rgba(159, 181, 207, 0.28)' : 'rgba(86, 107, 130, 0.22)';
  ctx.lineWidth = 1;
  ctx.lineCap = 'round';
  ctx.stroke();

  // Exact Android colors: goldBulb #F3C55E, iceBulb (#DDF0FF dark / #83B8E8 light), redBulb #E05252
  const palette = dark
    ? [
      [243, 197, 94],
      [221, 240, 255],
      [224, 82, 82]
    ]
    : [
      [243, 197, 94],
      [131, 184, 232],
      [224, 82, 82]
    ];

  const t = elapsedSec;
  for (let i = 0; i < bulbCount; i++) {
    const u = (i + 0.5) / bulbCount;
    const bx = u * w;
    const segPos = (u * segs) % 1;
    const curveDrop = 4 * segPos * (1 - segPos) * sag * 0.52;
    const by = topY + curveDrop + 2.6;
    const pulse = animate ? (0.55 + 0.45 * Math.sin(t * 2.1 + i * 0.95)) : 0.82;
    const [r, g, b] = palette[i % 3];

    // Outer glow halo (Android: radius 4.8.dp, alpha 0.14 + 0.14 * pulse)
    ctx.fillStyle = `rgba(${r},${g},${b},${(0.14 + 0.14 * pulse).toFixed(3)})`;
    ctx.beginPath();
    ctx.arc(bx, by, 4.8, 0, Math.PI * 2);
    ctx.fill();

    // Inner bulb core (Android: radius 2.0.dp, alpha 0.58 + 0.36 * pulse)
    ctx.fillStyle = `rgba(${r},${g},${b},${(0.58 + 0.36 * pulse).toFixed(3)})`;
    ctx.beginPath();
    ctx.arc(bx, by, 2.0, 0, Math.PI * 2);
    ctx.fill();
  }
}

function ensureOverlayNodes() {
  if (!document.getElementById(TOP_GARLAND_ID)) {
    const garland = document.createElement('canvas');
    garland.id = TOP_GARLAND_ID;
    garland.className = 'winter-top-garland';
    garland.setAttribute('aria-hidden', 'true');
    document.body.appendChild(garland);
    lastGarlandLeftPx = -1;
    lastGarlandWidthPx = -1;
    syncTopGarlandBounds(garland);
  }
  if (!document.getElementById(SNOW_CANVAS_ID)) {
    const canvas = document.createElement('canvas');
    canvas.id = SNOW_CANVAS_ID;
    canvas.className = 'winter-snow-canvas';
    canvas.setAttribute('aria-hidden', 'true');
    document.body.appendChild(canvas);
  }
  const dock = document.getElementById('bottomDock');
  if (dock && !document.getElementById(DOCK_ORNAMENTS_CANVAS_ID)) {
    const ornCanvas = document.createElement('canvas');
    ornCanvas.id = DOCK_ORNAMENTS_CANVAS_ID;
    ornCanvas.className = 'winter-dock-ornaments';
    ornCanvas.setAttribute('aria-hidden', 'true');
    dock.appendChild(ornCanvas);
  }
  if (dock && !document.getElementById(DOCK_SNOW_CANVAS_ID)) {
    const dockSnow = document.createElement('canvas');
    dockSnow.id = DOCK_SNOW_CANVAS_ID;
    dockSnow.className = 'winter-dock-snow-canvas';
    dockSnow.setAttribute('aria-hidden', 'true');
    dock.appendChild(dockSnow);
  }
  if (!document.getElementById(DESKTOP_BOTTOM_HOST_ID)) {
    const host = document.createElement('div');
    host.id = DESKTOP_BOTTOM_HOST_ID;
    host.className = 'winter-desktop-bottom-host';
    host.setAttribute('aria-hidden', 'true');

    const desktopOrn = document.createElement('canvas');
    desktopOrn.id = DESKTOP_ORNAMENTS_CANVAS_ID;
    desktopOrn.className = 'winter-desktop-ornaments';
    desktopOrn.setAttribute('aria-hidden', 'true');

    const desktopSnow = document.createElement('canvas');
    desktopSnow.id = DESKTOP_SNOW_CANVAS_ID;
    desktopSnow.className = 'winter-desktop-snow-canvas';
    desktopSnow.setAttribute('aria-hidden', 'true');

    host.appendChild(desktopOrn);
    host.appendChild(desktopSnow);
    document.body.appendChild(host);
    lastDesktopLeftPx = -1;
    lastDesktopWidthPx = -1;
    syncDesktopBottomHostBounds();
  }
}

function removeOverlayNodes() {
  document.getElementById(SNOW_CANVAS_ID)?.remove();
  document.getElementById(DOCK_SNOW_CANVAS_ID)?.remove();
  document.getElementById(DOCK_ORNAMENTS_CANVAS_ID)?.remove();
  document.getElementById(DESKTOP_BOTTOM_HOST_ID)?.remove();
  document.getElementById(TOP_GARLAND_ID)?.remove();
  document.getElementById('bottomDock')?.classList.remove('dock-winter-shake');
  document.querySelectorAll('.winter-title-hat').forEach((el) => el.remove());
  targetDockHeights.fill(0);
  displayDockHeights.fill(0);
  snowInitialized = false;
  shedClumps = [];
  lastActiveSpan = null;
  lastGarlandLeftPx = -1;
  lastGarlandWidthPx = -1;
  lastDesktopLeftPx = -1;
  lastDesktopWidthPx = -1;
}

function startSnowLoop() {
  stopSnowLoop();
  if (!winterEnabled || document.hidden) return;
  if (prefersReducedMotion()) {
    initDockHeights(0.65);
    drawSnowFrame(0, false);
    return;
  }
  if (!snowInitialized) initDockHeights(0);
  lastTickMs = performance.now();
  const tick = (nowMs) => {
    if (!winterEnabled || document.hidden) {
      rafId = null;
      return;
    }
    const dt = Math.min(0.05, Math.max(0, (nowMs - lastTickMs) / 1000));
    lastTickMs = nowMs;
    elapsedSec += dt;
    drawSnowFrame(dt, true);
    rafId = window.requestAnimationFrame(tick);
  };
  rafId = window.requestAnimationFrame(tick);
}

function stopSnowLoop() {
  if (rafId !== null) {
    window.cancelAnimationFrame(rafId);
    rafId = null;
  }
}

function syncAllLayoutBounds() {
  if (!winterEnabled) return;
  lastGarlandLeftPx = -1;
  lastGarlandWidthPx = -1;
  lastDesktopLeftPx = -1;
  lastDesktopWidthPx = -1;
  const dark = isDarkActiveTheme();
  drawTopGarlandCanvas(dark, !prefersReducedMotion());
  drawActiveBottomSnowAndOrnaments(dark);
}

function bindGlobalLifecycleListeners() {
  if (listenersBound) return;
  listenersBound = true;
  document.addEventListener('visibilitychange', () => {
    if (!winterEnabled) return;
    if (document.hidden) stopSnowLoop();
    else startSnowLoop();
  });
  window.addEventListener('resize', () => {
    if (!winterEnabled) return;
    flakes = createFlakePool(window.innerWidth || 390, window.innerHeight || 844);
    syncAllLayoutBounds();
    drawSnowFrame(0, !prefersReducedMotion());
  });
  window.addEventListener('dolabim:sidebar-toggled', () => {
    if (!winterEnabled) return;
    syncAllLayoutBounds();
    setTimeout(syncAllLayoutBounds, 120);
    setTimeout(syncAllLayoutBounds, 260);
  });
  if (typeof ResizeObserver === 'function') {
    const mc = document.getElementById('mainContent');
    if (mc) {
      const ro = new ResizeObserver(() => {
        if (!winterEnabled) return;
        syncAllLayoutBounds();
      });
      ro.observe(mc);
    }
  }
  if (typeof window.matchMedia === 'function') {
    const mq = window.matchMedia('(prefers-reduced-motion: reduce)');
    const onChange = () => {
      if (!winterEnabled) return;
      startSnowLoop();
    };
    if (typeof mq.addEventListener === 'function') mq.addEventListener('change', onChange);
  }
}

export function triggerDockSnowShake() {
  if (!winterEnabled || prefersReducedMotion()) return;
  const dock = document.getElementById('bottomDock');
  if (dock && isDockVisible()) {
    dock.classList.remove('dock-winter-shake');
    void dock.offsetWidth;
    dock.classList.add('dock-winter-shake');
    if (shakeTimeoutId) clearTimeout(shakeTimeoutId);
    shakeTimeoutId = setTimeout(() => {
      dock.classList.remove('dock-winter-shake');
    }, 210);
  }

  const snowCanvas = document.getElementById(SNOW_CANVAS_ID);
  const snowCanvasRect = snowCanvas?.getBoundingClientRect() || null;
  const snowH = snowCanvasRect ? Math.round(snowCanvasRect.height || window.innerHeight || 844) : (window.innerHeight || 844);
  const span = getActiveSnowSpan(snowCanvasRect, snowH) || lastActiveSpan;
  if (span) {
    const stepX = span.width / (DOCK_BINS - 1);
    for (let i = 1; i < DOCK_BINS - 1; i++) {
      const hVal = Math.max(targetDockHeights[i], displayDockHeights[i]);
      if (hVal < 0.45) continue;
      const pieces = hVal > 5 ? 2 : 1;
      for (let p = 0; p < pieces; p++) {
        if (shedClumps.length >= 64) break;
        shedClumps.push({
          x: span.left + i * stepX + (Math.random() - 0.5) * 6,
          y: span.top - hVal * (0.35 + Math.random() * 0.55),
          vx: (Math.random() - 0.5) * 105,
          vy: -(16 + Math.random() * 34),
          r: Math.max(1.5, Math.min(4.2, 1.3 + hVal * 0.25 + Math.random() * 0.8)),
          life: 0.95 + Math.random() * 0.45,
          alpha: 0.85 + Math.random() * 0.15
        });
      }
    }
  }
  targetDockHeights.fill(0);
  displayDockHeights.fill(0);
  drawActiveBottomSnowAndOrnaments(isDarkActiveTheme());
}

export function getWinterDockSnowDebugState() {
  let maxDisp = 0;
  let maxTarget = 0;
  let sumDisp = 0;
  for (let i = 0; i < DOCK_BINS; i++) {
    if (displayDockHeights[i] > maxDisp) maxDisp = displayDockHeights[i];
    if (targetDockHeights[i] > maxTarget) maxTarget = targetDockHeights[i];
    sumDisp += displayDockHeights[i];
  }
  const desktopHost = document.getElementById(DESKTOP_BOTTOM_HOST_ID);
  const isDesktopMode = !isDockVisible() && Boolean(desktopHost && desktopHost.style.display !== 'none');
  return {
    enabled: winterEnabled,
    mode: isDesktopMode ? 'desktop' : 'dock',
    maxHeightPx: Number(maxDisp.toFixed(2)),
    targetMaxHeightPx: Number(maxTarget.toFixed(2)),
    avgHeightPx: Number((sumDisp / DOCK_BINS).toFixed(2)),
    activeClumps: shedClumps.length,
    spanLeft: lastActiveSpan ? Number(lastActiveSpan.left.toFixed(1)) : 0,
    spanWidth: lastActiveSpan ? Number(lastActiveSpan.width.toFixed(1)) : 0,
    hasOrnaments: Boolean(document.getElementById(isDesktopMode ? DESKTOP_ORNAMENTS_CANVAS_ID : DOCK_ORNAMENTS_CANVAS_ID))
  };
}

export function setWinterThemeEnabled(enabled) {
  const next = Boolean(enabled);
  const wasEnabled = winterEnabled;
  winterEnabled = next;
  document.body?.classList.toggle('winter-theme-on', winterEnabled);
  if (!winterEnabled) {
    stopSnowLoop();
    removeOverlayNodes();
    return;
  }
  bindGlobalLifecycleListeners();
  ensureOverlayNodes();
  if (!wasEnabled) {
    // Always start from 0 on fresh enable so snow accumulates gradually without sudden full-height spawn
    snowInitialized = false;
    initDockHeights(prefersReducedMotion() ? 0.65 : 0);
    shedClumps = [];
    flakes = [];
  }
  const dark = isDarkActiveTheme();
  drawTopGarlandCanvas(dark, !prefersReducedMotion());
  drawActiveBottomSnowAndOrnaments(dark);
  if (!wasEnabled || rafId === null) {
    startSnowLoop();
  }
}

export function isWinterThemeEnabled() {
  return winterEnabled;
}

export function refreshWinterThemeColors() {
  if (!winterEnabled) return;
  ensureOverlayNodes();
  const dark = isDarkActiveTheme();
  drawTopGarlandCanvas(dark, !prefersReducedMotion());
  drawActiveBottomSnowAndOrnaments(dark);
  if (prefersReducedMotion()) drawSnowFrame(0, false);
}

export function santaHatBadgeHtml() {
  if (!winterEnabled) return '';
  return `<span class="winter-title-hat" aria-hidden="true"><svg viewBox="0 0 28 24" width="26" height="22"><g transform="rotate(-14 13 17)"><path d="M5,17 C7.5,7 14.5,3.5 22.5,6.8 C19.5,10 18.2,13.5 19.6,17 Z" fill="#D9383A"/><path d="M13.5,6.2 C16.5,5.3 19.5,5.9 22.2,7.1 C19.8,8.8 18.4,10.8 17.6,13.2 C16.8,9.8 15.6,7.5 13.5,6.2 Z" fill="#B8282B" opacity="0.55"/><path d="M3.2,17.4 C3.2,15.3 5.2,14.4 11.8,14.2 C18.2,14.0 21.2,15.2 21.2,17.4 C21.2,19.4 18.4,20.1 12.2,20.0 C6.2,19.9 3.2,19.4 3.2,17.4 Z" fill="#F8FAFD" stroke="#D5DFEC" stroke-width="0.65"/><circle cx="23.2" cy="7.4" r="2.9" fill="#FFFFFF" stroke="#DCE5F0" stroke-width="0.55"/></g></svg></span>`;
}
