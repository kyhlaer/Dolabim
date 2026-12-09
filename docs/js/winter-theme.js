const SNOW_CANVAS_ID = 'winterSnowCanvas';
const DOCK_SNOW_CANVAS_ID = 'winterDockSnowCanvas';
const DOCK_ORNAMENTS_CANVAS_ID = 'winterDockOrnamentsCanvas';
const DESKTOP_BOTTOM_HOST_ID = 'winterDesktopBottomHost';
const DESKTOP_SNOW_CANVAS_ID = 'winterDesktopSnowCanvas';
const DESKTOP_ORNAMENTS_CANVAS_ID = 'winterDesktopOrnamentsCanvas';
const DESKTOP_CTA_SNOW_CANVAS_ID = 'winterDesktopCtaSnowCanvas';
const DESKTOP_CTA_ORNAMENTS_CANVAS_ID = 'winterDesktopCtaOrnamentsCanvas';
const TOP_GARLAND_ID = 'winterTopGarland';

// 1:1 constants with Android WinterThemeEffects.kt (DockSnowSimulation & SnowFieldState)
const DOCK_BINS = 56;
const DEPOSIT_KERNEL = [0.14, 0.38, 0.72, 1.0, 0.72, 0.38, 0.14];
const SLOPE_THRESHOLD = 0.85;
const DOCK_CORNER_INSET = 18;
const MAX_DOCK_SNOW_PX = 7.4;
const TOP_GARLAND_HEIGHT_PX = 20;
const ORNAMENTS_HEIGHT_PX = 22;
const SNOW_CANVAS_HEIGHT_PX = 20;

let winterEnabled = false;
let rafId = null;
let flakes = [];
let targetDockHeights = new Float32Array(DOCK_BINS);
let displayDockHeights = new Float32Array(DOCK_BINS);
let targetCtaHeights = new Float32Array(DOCK_BINS);
let displayCtaHeights = new Float32Array(DOCK_BINS);
let ctaHitCarry = 0;
let ctaHitCursor = 0.27;
let shedClumps = [];
let snowInitialized = false;
let ctaSnowInitialized = false;
let lastTickMs = 0;
let elapsedSec = 0;
let listenersBound = false;
let shakeTimeoutId = null;
let ctaShakeTimeoutId = null;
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
  const envelope = Math.pow(Math.max(0, Math.sin(clamped * Math.PI)), 0.58);
  return MAX_DOCK_SNOW_PX * envelope;
}

function initHeightField(targetArr, displayArr, initialScale = 0) {
  targetArr.fill(0);
  displayArr.fill(0);
  if (initialScale <= 0) return;
  for (let i = 0; i < DOCK_BINS; i++) {
    const u = i / (DOCK_BINS - 1);
    const cap = dockMaxCapAt(u);
    const wave = 0.72 + 0.28 * Math.sin(u * Math.PI * 5.2 + 0.6);
    const val = Math.max(0, Math.min(cap, cap * initialScale * wave));
    targetArr[i] = val;
    displayArr[i] = val;
  }
  targetArr[0] = 0;
  targetArr[DOCK_BINS - 1] = 0;
  displayArr[0] = 0;
  displayArr[DOCK_BINS - 1] = 0;
}

function initDockHeights(initialScale = 0) {
  targetDockHeights = new Float32Array(DOCK_BINS);
  displayDockHeights = new Float32Array(DOCK_BINS);
  initHeightField(targetDockHeights, displayDockHeights, initialScale);
  snowInitialized = true;
}

function initCtaHeights(initialScale = 0) {
  targetCtaHeights = new Float32Array(DOCK_BINS);
  displayCtaHeights = new Float32Array(DOCK_BINS);
  initHeightField(targetCtaHeights, displayCtaHeights, initialScale);
  ctaHitCarry = 0;
  ctaSnowInitialized = true;
}

function sampleFieldSnow(displayArr, u) {
  const clamped = Math.max(0, Math.min(1, u));
  const f = clamped * (DOCK_BINS - 1);
  const i0 = Math.max(0, Math.min(DOCK_BINS - 1, Math.floor(f)));
  const i1 = Math.min(DOCK_BINS - 1, i0 + 1);
  const frac = f - i0;
  return displayArr[i0] * (1 - frac) + displayArr[i1] * frac;
}

function sampleDockSnow(u) {
  return sampleFieldSnow(displayDockHeights, u);
}

function depositOnField(targetArr, u, radius) {
  const center = Math.max(0, Math.min(DOCK_BINS - 1, Math.round(u * (DOCK_BINS - 1))));
  const amount = 0.52 + radius * 0.24;
  for (let k = -3; k <= 3; k++) {
    const idx = center + k;
    if (idx <= 0 || idx >= DOCK_BINS - 1) continue;
    const cap = dockMaxCapAt(idx / (DOCK_BINS - 1));
    if (cap <= 0.1) continue;
    const cur = targetArr[idx];
    const headroom = Math.max(0.10, (cap - cur) / cap);
    targetArr[idx] = Math.min(cap, cur + amount * DEPOSIT_KERNEL[k + 3] * headroom);
  }
  relaxFieldAvalanche(targetArr);
}

function depositOnDock(u, radius) {
  depositOnField(targetDockHeights, u, radius);
}

function relaxFieldAvalanche(targetArr) {
  for (let i = 1; i < DOCK_BINS - 1; i++) {
    const h = targetArr[i];
    const leftDiff = h - targetArr[i - 1];
    if (leftDiff > SLOPE_THRESHOLD && i > 1) {
      const flow = (leftDiff - SLOPE_THRESHOLD) * 0.30;
      targetArr[i] -= flow;
      targetArr[i - 1] += flow;
    }
    const rightDiff = h - targetArr[i + 1];
    if (rightDiff > SLOPE_THRESHOLD && i < DOCK_BINS - 2) {
      const flow = (rightDiff - SLOPE_THRESHOLD) * 0.30;
      targetArr[i] -= flow;
      targetArr[i + 1] += flow;
    }
  }
  for (let i = 2; i < DOCK_BINS - 2; i++) {
    const avg = (targetArr[i - 1] + targetArr[i + 1]) * 0.5;
    const next = targetArr[i] + (avg - targetArr[i]) * 0.22;
    const cap = dockMaxCapAt(i / (DOCK_BINS - 1));
    targetArr[i] = Math.max(0, Math.min(cap, next));
  }
  targetArr[0] = 0;
  targetArr[DOCK_BINS - 1] = 0;
}

function stepDisplayFieldHeights(targetArr, displayArr, dt) {
  if (dt <= 0) return;
  const factor = 1 - Math.exp(-dt * 2.6);
  for (let i = 1; i < DOCK_BINS - 1; i++) {
    const diff = targetArr[i] - displayArr[i];
    if (Math.abs(diff) < 0.002) {
      displayArr[i] = targetArr[i];
    } else {
      displayArr[i] += diff * factor;
    }
  }
  displayArr[0] = 0;
  displayArr[DOCK_BINS - 1] = 0;
}

function stepDisplayDockHeights(dt) {
  stepDisplayFieldHeights(targetDockHeights, displayDockHeights, dt);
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

function isDesktopCtaVisible() {
  const cta = document.getElementById('desktopPrimaryCta');
  if (!cta) return false;
  const r = cta.getBoundingClientRect();
  return r.width >= 32 && r.height >= 28;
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

function traceDockSnowCurve(ctx, span, offsetY, smoothT, heightsArr = displayDockHeights, heightScale = 1.0) {
  const stepX = span.width / (DOCK_BINS - 1);
  const yAt = (idx) => span.top - Math.max(0, heightsArr[idx] * heightScale + offsetY);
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

function drawDockSnowBlanket(ctx, span, dark, heightsArr = displayDockHeights, heightScale = 1.0) {
  let peakDp = 0;
  for (let i = 0; i < DOCK_BINS; i++) {
    const v = heightsArr[i] * heightScale;
    if (v > peakDp) peakDp = v;
  }
  if (peakDp < 0.04) return;

  // 1:1 with Android WinterSnowfallOverlay smoothstep lip growth, 100% opaque main snow fill
  const rawT = Math.max(0, Math.min(1, (peakDp - 0.04) / 1.45));
  const smoothT = rawT * rawT * (3 - 2 * rawT);
  const lipY = span.top + 1.2 * smoothT;

  ctx.save();
  ctx.globalAlpha = 1;

  // 1) Shadow rim behind crest (Android: 0xFFAAC8EA@0.30 dark, 0xFF88ACD2@0.36 light)
  traceDockSnowCurve(ctx, span, 0.75 * smoothT, smoothT, heightsArr, heightScale);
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
  traceDockSnowCurve(ctx, span, 0, smoothT, heightsArr, heightScale);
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
  traceDockSnowCurve(ctx, span, 0, smoothT, heightsArr, heightScale);
  ctx.strokeStyle = dark
    ? `rgba(255, 255, 255, ${(0.72 * smoothT).toFixed(3)})`
    : `rgba(154, 188, 224, ${(0.65 * smoothT).toFixed(3)})`;
  ctx.lineWidth = 0.95;
  ctx.lineCap = 'round';
  ctx.stroke();

  ctx.restore();
}

function pillTopYAt(x, pillLeft, pillWidth, pillTop, cornerRadius) {
  if (cornerRadius <= 0.5) return pillTop;
  const r = Math.min(cornerRadius, pillWidth * 0.5);
  const leftCenter = pillLeft + r;
  const rightCenter = pillLeft + pillWidth - r;
  let dx = 0;
  if (x < leftCenter) dx = leftCenter - x;
  else if (x > rightCenter) dx = x - rightCenter;
  if (dx <= 0) return pillTop;
  const clampedDx = Math.min(r, dx);
  return pillTop + (r - Math.sqrt(Math.max(0, r * r - clampedDx * clampedDx)));
}

function drawCurvedSnowBlanket(ctx, geom, dark, heightsArr, heightScale = 1.0) {
  let peakDp = 0;
  for (let i = 0; i < DOCK_BINS; i++) {
    const v = heightsArr[i] * heightScale;
    if (v > peakDp) peakDp = v;
  }
  if (peakDp < 0.04) return;

  const rawT = Math.max(0, Math.min(1, (peakDp - 0.04) / 1.45));
  const smoothT = rawT * rawT * (3 - 2 * rawT);
  const spanLeft = geom.barLeft + geom.inset;
  const spanRight = geom.barLeft + geom.barWidth - geom.inset;
  const spanWidth = Math.max(6, spanRight - spanLeft);
  const stepX = spanWidth / (DOCK_BINS - 1);

  const xs = new Float32Array(DOCK_BINS);
  const surfYs = new Float32Array(DOCK_BINS);
  let minY = Infinity;
  let maxY = -Infinity;

  for (let i = 0; i < DOCK_BINS; i++) {
    const x = spanLeft + i * stepX;
    const sy = pillTopYAt(x, geom.barLeft, geom.barWidth, geom.barTop, geom.cornerRadius);
    xs[i] = x;
    surfYs[i] = sy;
    const topY = sy - heightsArr[i] * heightScale;
    if (topY < minY) minY = topY;
    if (sy + 2.2 > maxY) maxY = sy + 2.2;
  }

  const traceTop = (offsetY) => {
    const lipStart = surfYs[0] + 1.35 * smoothT;
    const lipEnd = surfYs[DOCK_BINS - 1] + 1.35 * smoothT;
    ctx.beginPath();
    ctx.moveTo(xs[0], lipStart);
    for (let i = 0; i < DOCK_BINS - 1; i++) {
      const x0 = xs[i];
      const y0 = surfYs[i] - Math.max(0, heightsArr[i] * heightScale + offsetY);
      const x1 = xs[i + 1];
      const y1 = surfYs[i + 1] - Math.max(0, heightsArr[i + 1] * heightScale + offsetY);
      ctx.quadraticCurveTo(x0, y0, (x0 + x1) * 0.5, (y0 + y1) * 0.5);
    }
    ctx.lineTo(xs[DOCK_BINS - 1], lipEnd);
  };

  const traceBottomBack = (extraDepth = 0) => {
    for (let i = DOCK_BINS - 1; i > 0; i--) {
      const u0 = i / (DOCK_BINS - 1);
      const u1 = (i - 1) / (DOCK_BINS - 1);
      const d0 = (1.35 + 0.55 * Math.sin(u0 * Math.PI) + extraDepth) * smoothT;
      const d1 = (1.35 + 0.55 * Math.sin(u1 * Math.PI) + extraDepth) * smoothT;
      const x0 = xs[i];
      const y0 = surfYs[i] + d0;
      const x1 = xs[i - 1];
      const y1 = surfYs[i - 1] + d1;
      ctx.quadraticCurveTo(x0, y0, (x0 + x1) * 0.5, (y0 + y1) * 0.5);
    }
    ctx.lineTo(xs[0], surfYs[0] + 1.35 * smoothT);
    ctx.closePath();
  };

  ctx.save();
  ctx.globalAlpha = 1;

  // 1) Soft shadow rim behind crest (exact 1:1 with drawDockSnowBlanket)
  traceTop(0.75 * smoothT);
  traceBottomBack(0.15);
  ctx.fillStyle = dark
    ? `rgba(170, 200, 234, ${(0.30 * smoothT).toFixed(3)})`
    : `rgba(136, 172, 210, ${(0.36 * smoothT).toFixed(3)})`;
  ctx.fill();

  // 2) Main smooth organic snow cushion (exact 1:1 100% opaque theme colors)
  traceTop(0);
  traceBottomBack(0);
  const grad = ctx.createLinearGradient(0, minY - 1, 0, maxY + 1);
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

  // 3) Upper edge frost highlight contour (exact 1:1 0.95px round stroke)
  traceTop(0);
  ctx.strokeStyle = dark
    ? `rgba(255, 255, 255, ${(0.72 * smoothT).toFixed(3)})`
    : `rgba(154, 188, 224, ${(0.65 * smoothT).toFixed(3)})`;
  ctx.lineWidth = 0.95;
  ctx.lineCap = 'round';
  ctx.stroke();

  ctx.restore();
}

function renderDesktopCtaSnowCanvas(canvasEl, ctaBtn, dark, heightScale) {
  if (!canvasEl || !ctaBtn) return;
  const btnRect = ctaBtn.getBoundingClientRect();
  const canvasRect = canvasEl.getBoundingClientRect();
  const cssW = Math.round(canvasRect.width);
  const cssH = Math.round(canvasRect.height || 26);
  if (btnRect.width < 32 || btnRect.height < 28 || cssW < 32 || cssH <= 0) return;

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

  const isCompact = btnRect.width <= btnRect.height + 14;
  const computed = window.getComputedStyle(ctaBtn);
  const rawRadius = parseFloat(computed.borderTopLeftRadius) || 12;
  const cornerRadius = isCompact || computed.borderTopLeftRadius?.includes('%')
    ? Math.min(btnRect.width, btnRect.height) * 0.5
    : Math.min(rawRadius, btnRect.height * 0.5);
  const inset = isCompact
    ? Math.max(9.5, btnRect.width * 0.21)
    : Math.max(10.5, cornerRadius - 1.0);

  drawCurvedSnowBlanket(
    dCtx,
    {
      barLeft: btnRect.left - canvasRect.left,
      barWidth: btnRect.width,
      barTop: btnRect.top - canvasRect.top,
      cornerRadius,
      inset
    },
    dark,
    displayCtaHeights,
    heightScale
  );
}

function renderSnowCanvasElement(
  canvasEl,
  dark,
  baseOffsetFromBottomPx,
  heightsArr = displayDockHeights,
  cornerInsetPx = DOCK_CORNER_INSET,
  heightScale = 1.0
) {
  if (!canvasEl) return;
  const rect = canvasEl.getBoundingClientRect();
  const cssW = Math.round(rect.width);
  const cssH = Math.round(rect.height || SNOW_CANVAS_HEIGHT_PX);
  if (cssW <= cornerInsetPx * 2 + 8 || cssH <= 0) return;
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
    left: cornerInsetPx,
    right: cssW - cornerInsetPx,
    top: cssH - baseOffsetFromBottomPx,
    width: cssW - cornerInsetPx * 2
  };
  drawDockSnowBlanket(dCtx, localSpan, dark, heightsArr, heightScale);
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
function drawMiniOrnamentsCanvas(canvasEl, dark, compactSingle = false, ctaLayout = false) {
  if (!canvasEl) return;
  const rect = canvasEl.getBoundingClientRect();
  const w = Math.round(rect.width);
  const h = Math.round(rect.height || ORNAMENTS_HEIGHT_PX);
  if (w <= 28 || h <= 0) return;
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

  // 1) Left (~11%, or 13% on desktop CTA inside rounded corners, or 50% on compact 72px circle): Snow-dusted mini pine tree
  const tx = compactSingle ? (w * 0.50) : (w * (ctaLayout ? 0.13 : 0.11));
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

  if (compactSingle) return;

  // 2) Mid-left (~34%): Playful miniature Santa cap + tiny snowball
  const hx = w * (ctaLayout ? 0.35 : 0.34);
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
  const dx = w * (ctaLayout ? 0.72 : 0.74);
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
  const gx = w * (ctaLayout ? 0.86 : 0.88);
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

function drawDesktopCtaSnowAndOrnaments(dark) {
  if (!isDesktopCtaVisible()) return;
  const ctaBtn = document.getElementById('desktopPrimaryCta');
  const rect = ctaBtn ? ctaBtn.getBoundingClientRect() : null;
  if (!rect || rect.width < 32) return;
  const isCompact = rect.width <= rect.height + 14;
  const heightScale = isCompact ? 0.68 : 0.94;
  drawMiniOrnamentsCanvas(document.getElementById(DESKTOP_CTA_ORNAMENTS_CANVAS_ID), dark, isCompact, true);
  renderDesktopCtaSnowCanvas(document.getElementById(DESKTOP_CTA_SNOW_CANVAS_ID), ctaBtn, dark, heightScale);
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
    drawDesktopCtaSnowAndOrnaments(dark);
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
  if (!ctaSnowInitialized) {
    initCtaHeights(animate ? 0 : 0.65);
  }
  const span = getActiveSnowSpan(rect, h);
  const ctaBtn = (!isDockVisible() && isDesktopCtaVisible())
    ? document.getElementById('desktopPrimaryCta')
    : null;
  const ctaRect = ctaBtn ? ctaBtn.getBoundingClientRect() : null;
  const ctaIsCompact = Boolean(ctaRect && ctaRect.width <= ctaRect.height + 14);
  const ctaInset = ctaRect ? (ctaIsCompact ? Math.max(10, Math.round(ctaRect.width * 0.24)) : 10) : 10;
  const ctaSpan = ctaRect && ctaRect.width > ctaInset * 2 + 8
    ? {
      left: (ctaRect.left - rect.left) + ctaInset,
      right: (ctaRect.right - rect.left) - ctaInset,
      top: (ctaRect.top - rect.top) + 1.0,
      width: Math.max(8, ctaRect.width - ctaInset * 2)
    }
    : null;

  if (animate && dt > 0) {
    stepDisplayDockHeights(dt);
    // Keep desktop CTA gradual buildup pace 1:1 with mobile dock (~1.65 flake hits/sec starting from 0)
    if (ctaSpan) {
      ctaHitCarry += dt * 1.65;
      while (ctaHitCarry >= 1.0) {
        ctaHitCarry -= 1.0;
        ctaHitCursor = (ctaHitCursor + 0.61803398875) % 1.0;
        const u = 0.06 + ctaHitCursor * 0.88;
        const radius = 1.7 + ((Math.sin(elapsedSec * 2.7 + ctaHitCursor * 11) + 1) * 0.5) * 1.4;
        depositOnField(targetCtaHeights, u, radius);
      }
      stepDisplayFieldHeights(targetCtaHeights, displayCtaHeights, dt);
    }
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

    // Collide & accumulate on desktop primary CTA top edge using the exact same deposit physics
    if (animate && dt > 0 && ctaSpan && px >= ctaSpan.left && px <= ctaSpan.right) {
      const uCta = Math.max(0, Math.min(1, (px - ctaSpan.left) / ctaSpan.width));
      const ctaSurfaceY = ctaSpan.top - sampleFieldSnow(displayCtaHeights, uCta);
      if (prevY <= ctaSpan.top + 8 && f.y + f.radius >= ctaSurfaceY && prevY >= ctaSpan.top - 28) {
        depositOnField(targetCtaHeights, uCta, f.radius);
        f.y = -f.radius - (4 + Math.random() * 24);
        f.baseXNorm = Math.random();
        continue;
      }
    }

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
  const ctaBtn = document.getElementById('desktopPrimaryCta');
  if (ctaBtn) {
    if (!document.getElementById(DESKTOP_CTA_ORNAMENTS_CANVAS_ID)) {
      const ctaOrn = document.createElement('canvas');
      ctaOrn.id = DESKTOP_CTA_ORNAMENTS_CANVAS_ID;
      ctaOrn.className = 'winter-desktop-cta-ornaments';
      ctaOrn.setAttribute('aria-hidden', 'true');
      ctaBtn.appendChild(ctaOrn);
    }
    if (!document.getElementById(DESKTOP_CTA_SNOW_CANVAS_ID)) {
      const ctaSnow = document.createElement('canvas');
      ctaSnow.id = DESKTOP_CTA_SNOW_CANVAS_ID;
      ctaSnow.className = 'winter-desktop-cta-snow-canvas';
      ctaSnow.setAttribute('aria-hidden', 'true');
      ctaBtn.appendChild(ctaSnow);
    }
  }
}

function removeOverlayNodes() {
  document.getElementById(SNOW_CANVAS_ID)?.remove();
  document.getElementById(DOCK_SNOW_CANVAS_ID)?.remove();
  document.getElementById(DOCK_ORNAMENTS_CANVAS_ID)?.remove();
  document.getElementById(DESKTOP_BOTTOM_HOST_ID)?.remove();
  document.getElementById(DESKTOP_CTA_SNOW_CANVAS_ID)?.remove();
  document.getElementById(DESKTOP_CTA_ORNAMENTS_CANVAS_ID)?.remove();
  document.getElementById(TOP_GARLAND_ID)?.remove();
  document.getElementById('bottomDock')?.classList.remove('dock-winter-shake');
  document.getElementById('desktopPrimaryCta')?.classList.remove('cta-winter-shake');
  document.querySelectorAll('.winter-title-hat').forEach((el) => el.remove());
  targetDockHeights.fill(0);
  displayDockHeights.fill(0);
  targetCtaHeights.fill(0);
  displayCtaHeights.fill(0);
  ctaHitCarry = 0;
  snowInitialized = false;
  ctaSnowInitialized = false;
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
    initCtaHeights(0.65);
    drawSnowFrame(0, false);
    return;
  }
  if (!snowInitialized) initDockHeights(0);
  if (!ctaSnowInitialized) initCtaHeights(0);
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
    const ctaBtn = document.getElementById('desktopPrimaryCta');
    if (ctaBtn) {
      const ctaRo = new ResizeObserver(() => {
        if (!winterEnabled) return;
        drawDesktopCtaSnowAndOrnaments(isDarkActiveTheme());
      });
      ctaRo.observe(ctaBtn);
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

function spawnClumpsFromField(span, targetArr, displayArr) {
  if (!span) return;
  const stepX = span.width / (DOCK_BINS - 1);
  for (let i = 1; i < DOCK_BINS - 1; i++) {
    const hVal = Math.max(targetArr[i], displayArr[i]);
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

export function triggerDockSnowShake() {
  if (!winterEnabled || prefersReducedMotion()) return;
  const dock = document.getElementById('bottomDock');
  const dockShown = Boolean(dock && isDockVisible());
  if (dockShown) {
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
  const offX = snowCanvasRect ? snowCanvasRect.left : 0;
  const offY = snowCanvasRect ? snowCanvasRect.top : 0;
  const snowH = snowCanvasRect ? Math.round(snowCanvasRect.height || window.innerHeight || 844) : (window.innerHeight || 844);
  const span = getActiveSnowSpan(snowCanvasRect, snowH) || lastActiveSpan;

  // 1) Shed desktop primary CTA snow completely to 0 with exact same falling clumps & micro-shake
  if (!dockShown && isDesktopCtaVisible()) {
    const ctaBtn = document.getElementById('desktopPrimaryCta');
    if (ctaBtn) {
      ctaBtn.classList.remove('cta-winter-shake');
      void ctaBtn.offsetWidth;
      ctaBtn.classList.add('cta-winter-shake');
      if (ctaShakeTimeoutId) clearTimeout(ctaShakeTimeoutId);
      ctaShakeTimeoutId = setTimeout(() => {
        ctaBtn.classList.remove('cta-winter-shake');
      }, 210);
      const r = ctaBtn.getBoundingClientRect();
      const isCompact = r.width <= r.height + 14;
      const ctaInset = isCompact ? Math.max(10, Math.round(r.width * 0.24)) : 10;
      if (r.width > ctaInset * 2 + 8) {
        const ctaSpan = {
          left: (r.left - offX) + ctaInset,
          right: (r.right - offX) - ctaInset,
          top: (r.top - offY) + 1.0,
          width: Math.max(8, r.width - ctaInset * 2)
        };
        spawnClumpsFromField(ctaSpan, targetCtaHeights, displayCtaHeights);
      }
    }
    targetCtaHeights.fill(0);
    displayCtaHeights.fill(0);
    ctaHitCarry = 0;
  }

  // 2) Shed active bottom snow (mobile dock or desktop bottom host) completely to 0
  spawnClumpsFromField(span, targetDockHeights, displayDockHeights);
  targetDockHeights.fill(0);
  displayDockHeights.fill(0);
  drawActiveBottomSnowAndOrnaments(isDarkActiveTheme());
}

export function getWinterDockSnowDebugState() {
  let maxDisp = 0;
  let maxTarget = 0;
  let sumDisp = 0;
  let ctaMaxDisp = 0;
  let ctaMaxTarget = 0;
  let ctaSumDisp = 0;
  for (let i = 0; i < DOCK_BINS; i++) {
    if (displayDockHeights[i] > maxDisp) maxDisp = displayDockHeights[i];
    if (targetDockHeights[i] > maxTarget) maxTarget = targetDockHeights[i];
    sumDisp += displayDockHeights[i];
    if (displayCtaHeights[i] > ctaMaxDisp) ctaMaxDisp = displayCtaHeights[i];
    if (targetCtaHeights[i] > ctaMaxTarget) ctaMaxTarget = targetCtaHeights[i];
    ctaSumDisp += displayCtaHeights[i];
  }
  const desktopHost = document.getElementById(DESKTOP_BOTTOM_HOST_ID);
  const isDesktopMode = !isDockVisible() && Boolean(desktopHost && desktopHost.style.display !== 'none');
  const ctaBtn = document.getElementById('desktopPrimaryCta');
  const ctaRect = ctaBtn ? ctaBtn.getBoundingClientRect() : null;
  const ctaCompact = Boolean(ctaRect && ctaRect.width <= ctaRect.height + 14);
  return {
    enabled: winterEnabled,
    mode: isDesktopMode ? 'desktop' : 'dock',
    maxHeightPx: Number(maxDisp.toFixed(2)),
    targetMaxHeightPx: Number(maxTarget.toFixed(2)),
    avgHeightPx: Number((sumDisp / DOCK_BINS).toFixed(2)),
    activeClumps: shedClumps.length,
    spanLeft: lastActiveSpan ? Number(lastActiveSpan.left.toFixed(1)) : 0,
    spanWidth: lastActiveSpan ? Number(lastActiveSpan.width.toFixed(1)) : 0,
    hasOrnaments: Boolean(document.getElementById(isDesktopMode ? DESKTOP_ORNAMENTS_CANVAS_ID : DOCK_ORNAMENTS_CANVAS_ID)),
    ctaSnow: {
      visible: isDesktopCtaVisible(),
      hasCanvas: Boolean(document.getElementById(DESKTOP_CTA_SNOW_CANVAS_ID)),
      hasOrnaments: Boolean(document.getElementById(DESKTOP_CTA_ORNAMENTS_CANVAS_ID)),
      ornamentCount: isDesktopCtaVisible() ? (ctaCompact ? 1 : 4) : 0,
      collapsed: Boolean(document.body?.classList.contains('sidebar-collapsed')),
      btnWidthPx: ctaRect ? Number(ctaRect.width.toFixed(1)) : 0,
      maxHeightPx: Number(ctaMaxDisp.toFixed(2)),
      targetMaxHeightPx: Number(ctaMaxTarget.toFixed(2)),
      avgHeightPx: Number((ctaSumDisp / DOCK_BINS).toFixed(2))
    }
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
    ctaSnowInitialized = false;
    initDockHeights(prefersReducedMotion() ? 0.65 : 0);
    initCtaHeights(prefersReducedMotion() ? 0.65 : 0);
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
