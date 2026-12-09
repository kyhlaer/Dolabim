// Interactive Manual Background Brush Mask Editor (1:1 Android & Web)
import { localizedText } from './constants.js';
import { svgIcon } from './icons.js';
import { extractGarmentAlphaMask, loadHtmlImage } from './studio-processor.js';

export const BG_EDITOR_MAX_HISTORY = 20;
export const BG_EDITOR_MIN_ZOOM = 1;
export const BG_EDITOR_MAX_ZOOM = 5;

export function resolveBgActionMode({ useOriginal = false, useCatalog = false, hasCatalog = false } = {}) {
  const isCatalogActive = !useOriginal && useCatalog && hasCatalog;
  const isCutoutActive = !useOriginal && !isCatalogActive;
  return isCutoutActive ? 'edit' : 'remove';
}

export class MaskBrushEngine {
  constructor(width, height, initialMask, autoMask) {
    this.width = Math.max(1, Math.round(width));
    this.height = Math.max(1, Math.round(height));
    const len = this.width * this.height;
    this.autoMask = autoMask && autoMask.length === len ? new Uint8Array(autoMask) : new Uint8Array(len).fill(255);
    this.mask = initialMask && initialMask.length === len ? new Uint8Array(initialMask) : new Uint8Array(this.autoMask);
    this.undoStack = [];
    this.redoStack = [];
    this._dirtyInStroke = false;
    this._preStrokeSnapshot = null;
  }

  beginStroke() {
    this._preStrokeSnapshot = new Uint8Array(this.mask);
    this._dirtyInStroke = false;
  }

  paintSegment(x0, y0, x1, y1, radiusPx, mode) {
    if (mode !== 'erase' && mode !== 'restore') return false;
    const r = Math.max(1.5, Number(radiusPx) || 12);
    const dist = Math.hypot(x1 - x0, y1 - y0);
    const step = Math.max(1, r * 0.28);
    const steps = Math.max(1, Math.ceil(dist / step));
    let changed = false;
    for (let s = 0; s <= steps; s++) {
      const t = steps === 0 ? 1 : s / steps;
      const cx = x0 + (x1 - x0) * t;
      const cy = y0 + (y1 - y0) * t;
      if (this._stampCircle(cx, cy, r, mode)) changed = true;
    }
    if (changed) this._dirtyInStroke = true;
    return changed;
  }

  _stampCircle(cx, cy, radius, mode) {
    const w = this.width;
    const h = this.height;
    const minX = Math.max(0, Math.floor(cx - radius));
    const maxX = Math.min(w - 1, Math.ceil(cx + radius));
    const minY = Math.max(0, Math.floor(cy - radius));
    const maxY = Math.min(h - 1, Math.ceil(cy + radius));
    if (maxX < minX || maxY < minY) return false;
    const rSq = radius * radius;
    const innerR = radius * 0.84;
    const featherSpan = Math.max(0.5, radius - innerR);
    const target = mode === 'erase' ? 0 : 255;
    let changed = false;

    for (let y = minY; y <= maxY; y++) {
      const dy = y - cy;
      const dySq = dy * dy;
      const row = y * w;
      for (let x = minX; x <= maxX; x++) {
        const dx = x - cx;
        const dSq = dx * dx + dySq;
        if (dSq > rSq) continue;
        const idx = row + x;
        const prev = this.mask[idx];
        let next = target;
        const d = Math.sqrt(dSq);
        if (d > innerR) {
          const edgeAlpha = Math.max(0, Math.min(1, 1 - (d - innerR) / featherSpan));
          if (mode === 'erase') {
            next = Math.min(prev, Math.round(prev * (1 - edgeAlpha)));
          } else {
            next = Math.max(prev, Math.round(prev + (255 - prev) * edgeAlpha));
          }
        }
        if (next !== prev) {
          this.mask[idx] = next;
          changed = true;
        }
      }
    }
    return changed;
  }

  endStroke() {
    if (this._dirtyInStroke && this._preStrokeSnapshot) {
      this._pushUndo(this._preStrokeSnapshot);
      this.redoStack.length = 0;
    }
    this._preStrokeSnapshot = null;
    this._dirtyInStroke = false;
  }

  _pushUndo(snapshot) {
    this.undoStack.push(snapshot);
    if (this.undoStack.length > BG_EDITOR_MAX_HISTORY) {
      this.undoStack.shift();
    }
  }

  canUndo() { return this.undoStack.length > 0; }
  canRedo() { return this.redoStack.length > 0; }

  undo() {
    if (!this.undoStack.length) return false;
    this.redoStack.push(new Uint8Array(this.mask));
    if (this.redoStack.length > BG_EDITOR_MAX_HISTORY) this.redoStack.shift();
    this.mask = this.undoStack.pop();
    return true;
  }

  redo() {
    if (!this.redoStack.length) return false;
    this._pushUndo(new Uint8Array(this.mask));
    this.mask = this.redoStack.pop();
    return true;
  }

  resetToAuto() {
    let differs = false;
    for (let i = 0; i < this.mask.length; i++) {
      if (this.mask[i] !== this.autoMask[i]) { differs = true; break; }
    }
    if (!differs) return false;
    this._pushUndo(new Uint8Array(this.mask));
    this.redoStack.length = 0;
    this.mask = new Uint8Array(this.autoMask);
    return true;
  }
}

async function tryExtractExistingTransparentAlpha(cutoutUrl, workW, workH) {
  if (!cutoutUrl || !String(cutoutUrl).startsWith('data:image/png')) return null;
  try {
    const cutImg = await loadHtmlImage(cutoutUrl);
    const cw = cutImg.naturalWidth || cutImg.width || 0;
    const ch = cutImg.naturalHeight || cutImg.height || 0;
    if (cw <= 0 || ch <= 0) return null;
    const origRatio = workW / workH;
    const cutRatio = cw / ch;
    if (Math.abs(origRatio - cutRatio) > 0.08) return null;
    const c = document.createElement('canvas');
    c.width = workW;
    c.height = workH;
    const ctx = c.getContext('2d');
    ctx.drawImage(cutImg, 0, 0, workW, workH);
    const data = ctx.getImageData(0, 0, workW, workH).data;
    const alpha = new Uint8Array(workW * workH);
    let hasTransparency = false;
    for (let i = 0; i < workW * workH; i++) {
      const a = data[i * 4 + 3];
      alpha[i] = a;
      if (a < 250) hasTransparency = true;
    }
    return hasTransparency ? alpha : null;
  } catch {
    return null;
  }
}

export async function openBackgroundMaskEditorModal({
  originalDataUrl,
  currentCutoutDataUrl = '',
  lang = 'TR',
  modalRoot,
  showToast,
  registerModalBack,
  onApply
}) {
  if (!originalDataUrl || !modalRoot) return;

  const title = localizedText(lang, 'Arka Planı Düzenle', 'Edit Background');
  const eraseLbl = localizedText(lang, 'Sil', 'Erase');
  const restoreLbl = localizedText(lang, 'Geri Getir', 'Restore');
  const panLbl = localizedText(lang, 'Yakınlaştır', 'Zoom/Pan');
  const brushLbl = localizedText(lang, 'Fırça', 'Brush');
  const undoLbl = localizedText(lang, 'Geri Al', 'Undo');
  const redoLbl = localizedText(lang, 'İleri Al', 'Redo');
  const resetLbl = localizedText(lang, 'Sıfırla', 'Reset');
  const cancelLbl = localizedText(lang, 'İptal', 'Cancel');
  const applyLbl = localizedText(lang, 'Uygula', 'Apply');

  const wrap = document.createElement('div');
  wrap.className = 'modal-backdrop bgmask-backdrop';
  wrap.setAttribute('data-no-tab-swipe', 'true');
  wrap.innerHTML = `
    <section class="bgmask-panel" role="dialog" aria-modal="true" aria-labelledby="bgMaskTitle">
      <header class="bgmask-header">
        <button type="button" class="bgmask-icon-btn" id="bgMaskCloseX" aria-label="${cancelLbl}" title="${cancelLbl}">${svgIcon('close', 20)}</button>
        <h3 class="bgmask-header-title" id="bgMaskTitle">${title}</h3>
        <div class="bgmask-header-tools">
          <button type="button" class="bgmask-icon-btn" id="bgMaskUndoBtn" aria-label="${undoLbl}" title="${undoLbl}" disabled>${svgIcon('undo', 19)}</button>
          <button type="button" class="bgmask-icon-btn" id="bgMaskRedoBtn" aria-label="${redoLbl}" title="${redoLbl}" disabled>${svgIcon('redo', 19)}</button>
          <button type="button" class="bgmask-icon-btn" id="bgMaskResetBtn" aria-label="${resetLbl}" title="${resetLbl}">${svgIcon('restartAlt', 19)}</button>
        </div>
      </header>

      <div class="bgmask-stage" id="bgMaskStage">
        <canvas id="bgMaskCanvas"></canvas>
        <div class="bgmask-zoom-pill hidden" id="bgMaskZoomPill">1.0x</div>
        <div class="bgmask-loading" id="bgMaskLoading">
          <span class="spinner"></span>
          <span>${localizedText(lang, 'Maske hazırlanıyor...', 'Preparing mask...')}</span>
        </div>
      </div>

      <footer class="bgmask-controls">
        <div class="bgmask-modes" role="group" aria-label="${localizedText(lang, 'Fırça Modu', 'Brush Mode')}">
          <button type="button" class="bgmask-mode-btn active" data-mode="erase" id="bgMaskModeErase" aria-pressed="true">
            ${svgIcon('eraser', 16)} <span>${eraseLbl}</span>
          </button>
          <button type="button" class="bgmask-mode-btn" data-mode="restore" id="bgMaskModeRestore" aria-pressed="false">
            ${svgIcon('brush', 16)} <span>${restoreLbl}</span>
          </button>
          <button type="button" class="bgmask-mode-btn" data-mode="pan" id="bgMaskModePan" aria-pressed="false">
            ${svgIcon('panTool', 16)} <span>${panLbl}</span>
          </button>
        </div>

        <div class="bgmask-slider-row">
          <span class="bgmask-slider-label">${brushLbl}</span>
          <input type="range" id="bgMaskSizeSlider" min="8" max="72" value="28" aria-label="${brushLbl}" />
          <div class="bgmask-brush-preview-box" aria-hidden="true">
            <div class="bgmask-brush-dot" id="bgMaskBrushDot" style="width:16px; height:16px;"></div>
          </div>
        </div>

        <div class="bgmask-actions">
          <button type="button" class="bgmask-btn-cancel" id="bgMaskCancelBtn">${cancelLbl}</button>
          <button type="button" class="bgmask-btn-apply" id="bgMaskApplyBtn" disabled>${svgIcon('check', 17)} ${applyLbl}</button>
        </div>
      </footer>
    </section>
  `;
  modalRoot.appendChild(wrap);

  let closed = false;
  let closedByBack = false;
  let observer = null;

  const cleanup = () => {
    if (closed) return;
    closed = true;
    observer?.disconnect();
    document.removeEventListener('keydown', onKeyDown);
    wrap.remove();
    if (!closedByBack) closeBackEntry?.();
  };

  const closeBackEntry = typeof registerModalBack === 'function'
    ? registerModalBack(() => {
      closedByBack = true;
      cleanup();
    })
    : null;

  const stage = wrap.querySelector('#bgMaskStage');
  const canvas = wrap.querySelector('#bgMaskCanvas');
  const ctx = canvas.getContext('2d');
  const loadingEl = wrap.querySelector('#bgMaskLoading');
  const zoomPillEl = wrap.querySelector('#bgMaskZoomPill');
  const undoBtn = wrap.querySelector('#bgMaskUndoBtn');
  const redoBtn = wrap.querySelector('#bgMaskRedoBtn');
  const resetBtn = wrap.querySelector('#bgMaskResetBtn');
  const applyBtn = wrap.querySelector('#bgMaskApplyBtn');
  const sizeSlider = wrap.querySelector('#bgMaskSizeSlider');
  const brushDot = wrap.querySelector('#bgMaskBrushDot');
  const modeBtns = [...wrap.querySelectorAll('[data-mode]')];

  let origImg;
  try {
    origImg = await loadHtmlImage(originalDataUrl);
  } catch {
    cleanup();
    showToast?.(localizedText(lang, 'Bu dosya görsel olarak açılamadı', 'Could not open this image'));
    return;
  }
  if (closed) return;

  const srcW = origImg.naturalWidth || origImg.width || 512;
  const srcH = origImg.naturalHeight || origImg.height || 512;
  const workScale = Math.min(1, 768 / Math.max(srcW, srcH));
  const workW = Math.max(32, Math.round(srcW * workScale));
  const workH = Math.max(32, Math.round(srcH * workScale));

  const origCanvas = document.createElement('canvas');
  origCanvas.width = workW;
  origCanvas.height = workH;
  const origCtx = origCanvas.getContext('2d');
  origCtx.drawImage(origImg, 0, 0, workW, workH);
  const origRgba = origCtx.getImageData(0, 0, workW, workH).data;

  const autoMask = extractGarmentAlphaMask(origImg, workW, workH);
  const existingAlpha = await tryExtractExistingTransparentAlpha(currentCutoutDataUrl, workW, workH);
  if (closed) return;

  const engine = new MaskBrushEngine(workW, workH, existingAlpha || autoMask, autoMask);

  // Offscreen masked garment canvas updated from engine.mask + origRgba
  const compCanvas = document.createElement('canvas');
  compCanvas.width = workW;
  compCanvas.height = workH;
  const compCtx = compCanvas.getContext('2d');
  const compImgData = compCtx.createImageData(workW, workH);

  // Pre-rendered checkerboard pattern
  const checkerTile = document.createElement('canvas');
  checkerTile.width = 24;
  checkerTile.height = 24;
  const cCtx = checkerTile.getContext('2d');
  cCtx.fillStyle = '#FFFFFF';
  cCtx.fillRect(0, 0, 24, 24);
  cCtx.fillStyle = '#E6E6E4';
  cCtx.fillRect(0, 0, 12, 12);
  cCtx.fillRect(12, 12, 12, 12);
  const checkerPattern = ctx.createPattern(checkerTile, 'repeat');

  let mode = 'erase'; // 'erase' | 'restore' | 'pan'
  let brushSizeScreenPx = Number(sizeSlider.value) || 28;
  let zoom = 1;
  let panX = 0;
  let panY = 0;
  let baseBox = { x: 0, y: 0, w: 0, h: 0, cw: 0, ch: 0 };
  let cursorPos = null; // { x, y } in canvas CSS px

  const syncComposite = () => {
    const out = compImgData.data;
    const mask = engine.mask;
    for (let i = 0; i < mask.length; i++) {
      const p4 = i * 4;
      out[p4] = origRgba[p4];
      out[p4 + 1] = origRgba[p4 + 1];
      out[p4 + 2] = origRgba[p4 + 2];
      out[p4 + 3] = mask[i];
    }
    compCtx.putImageData(compImgData, 0, 0);
  };

  const syncButtons = () => {
    undoBtn.disabled = !engine.canUndo();
    redoBtn.disabled = !engine.canRedo();
    const dotSize = Math.max(6, Math.min(28, Math.round(brushSizeScreenPx * 0.42)));
    brushDot.style.width = `${dotSize}px`;
    brushDot.style.height = `${dotSize}px`;
    brushDot.style.background = mode === 'erase' ? '#ef4444' : mode === 'restore' ? '#22c55e' : '#ffffff';
    if (zoom > 1.03) {
      zoomPillEl.textContent = `${zoom.toFixed(1)}x`;
      zoomPillEl.classList.remove('hidden');
    } else {
      zoomPillEl.classList.add('hidden');
    }
  };

  const clampPan = () => {
    if (zoom <= 1.001) {
      panX = 0;
      panY = 0;
      return;
    }
    const maxPanX = Math.max(0, (baseBox.w * zoom - baseBox.cw * 0.35) / 2);
    const maxPanY = Math.max(0, (baseBox.h * zoom - baseBox.ch * 0.35) / 2);
    panX = Math.max(-maxPanX, Math.min(maxPanX, panX));
    panY = Math.max(-maxPanY, Math.min(maxPanY, panY));
  };

  const getDrawRect = () => {
    const dw = baseBox.w * zoom;
    const dh = baseBox.h * zoom;
    const dx = baseBox.cw / 2 - dw / 2 + panX;
    const dy = baseBox.ch / 2 - dh / 2 + panY;
    return { x: dx, y: dy, w: dw, h: dh };
  };

  const screenToWork = (sx, sy) => {
    const r = getDrawRect();
    return {
      x: ((sx - r.x) / Math.max(1, r.w)) * workW,
      y: ((sy - r.y) / Math.max(1, r.h)) * workH
    };
  };

  const draw = () => {
    const rect = stage.getBoundingClientRect();
    const cw = rect.width;
    const ch = rect.height;
    if (cw <= 24 || ch <= 24) return;
    const dpr = Math.min(2, window.devicePixelRatio || 1);
    const pw = Math.round(cw * dpr);
    const ph = Math.round(ch * dpr);
    if (canvas.width !== pw || canvas.height !== ph) {
      canvas.width = pw;
      canvas.height = ph;
    }
    const fitScale = Math.min((cw - 24) / workW, (ch - 24) / workH);
    baseBox = {
      x: (cw - workW * fitScale) / 2,
      y: (ch - workH * fitScale) / 2,
      w: workW * fitScale,
      h: workH * fitScale,
      cw,
      ch
    };
    clampPan();
    const dr = getDrawRect();

    ctx.setTransform(pw / cw, 0, 0, ph / ch, 0, 0);
    ctx.clearRect(0, 0, cw, ch);

    // Checkerboard inside garment canvas rect
    ctx.save();
    ctx.beginPath();
    ctx.rect(dr.x, dr.y, dr.w, dr.h);
    ctx.clip();
    if (checkerPattern) {
      ctx.fillStyle = checkerPattern;
      ctx.fillRect(dr.x, dr.y, dr.w, dr.h);
    } else {
      ctx.fillStyle = '#EAEAEA';
      ctx.fillRect(dr.x, dr.y, dr.w, dr.h);
    }
    ctx.imageSmoothingEnabled = true;
    ctx.imageSmoothingQuality = 'high';
    ctx.drawImage(compCanvas, dr.x, dr.y, dr.w, dr.h);
    ctx.restore();

    // Subtle crisp frame around working canvas
    ctx.strokeStyle = 'rgba(255, 255, 255, 0.25)';
    ctx.lineWidth = 1;
    ctx.strokeRect(dr.x + 0.5, dr.y + 0.5, dr.w - 1, dr.h - 1);

    // Live brush cursor reticle while hovering/painting
    if (cursorPos && (mode === 'erase' || mode === 'restore')) {
      const r = brushSizeScreenPx / 2;
      ctx.save();
      ctx.beginPath();
      ctx.arc(cursorPos.x, cursorPos.y, r, 0, Math.PI * 2);
      ctx.fillStyle = mode === 'erase' ? 'rgba(239, 68, 68, 0.16)' : 'rgba(34, 197, 94, 0.16)';
      ctx.fill();
      ctx.strokeStyle = mode === 'erase' ? '#ef4444' : '#22c55e';
      ctx.lineWidth = 2;
      ctx.stroke();
      ctx.beginPath();
      ctx.arc(cursorPos.x, cursorPos.y, Math.max(1, r - 2), 0, Math.PI * 2);
      ctx.strokeStyle = 'rgba(255,255,255,0.75)';
      ctx.lineWidth = 1;
      ctx.stroke();
      ctx.restore();
    }
  };

  // Multi-pointer tracking for 1-finger paint / pan + 2-finger pinch-zoom
  const activePointers = new Map();
  let paintingPointerId = null;
  let lastPaintWork = null;
  let panPointerId = null;
  let lastPanClient = null;
  let pinchStart = null;
  let lastTapAt = 0;

  const setZoomAt = (nextZoom, sx, sy) => {
    const clamped = Math.max(BG_EDITOR_MIN_ZOOM, Math.min(BG_EDITOR_MAX_ZOOM, nextZoom));
    const ratio = clamped / zoom;
    const dx = sx - baseBox.cw / 2;
    const dy = sy - baseBox.ch / 2;
    panX = (panX - dx) * ratio + dx;
    panY = (panY - dy) * ratio + dy;
    zoom = clamped;
    clampPan();
    syncButtons();
    draw();
  };

  canvas.addEventListener('pointerdown', (e) => {
    if (e.pointerType === 'mouse' && e.button !== 0) return;
    try { canvas.setPointerCapture(e.pointerId); } catch {}
    const r = canvas.getBoundingClientRect();
    const sx = e.clientX - r.left;
    const sy = e.clientY - r.top;
    activePointers.set(e.pointerId, { x: sx, y: sy });

    if (activePointers.size === 2) {
      // Cancel any in-progress stroke and enter 2-finger pinch-zoom
      if (paintingPointerId !== null) {
        engine.endStroke();
        paintingPointerId = null;
        lastPaintWork = null;
      }
      panPointerId = null;
      cursorPos = null;
      const pts = [...activePointers.values()];
      pinchStart = {
        dist: Math.max(1, Math.hypot(pts[1].x - pts[0].x, pts[1].y - pts[0].y)),
        zoom,
        midX: (pts[0].x + pts[1].x) / 2,
        midY: (pts[0].y + pts[1].y) / 2
      };
      draw();
      return;
    }

    if (activePointers.size === 1) {
      if (mode === 'pan') {
        const now = Date.now();
        if (now - lastTapAt < 280) {
          lastTapAt = 0;
          setZoomAt(zoom > 1.1 ? 1 : 2.5, sx, sy);
          return;
        }
        lastTapAt = now;
        panPointerId = e.pointerId;
        lastPanClient = { x: sx, y: sy };
      } else {
        paintingPointerId = e.pointerId;
        cursorPos = { x: sx, y: sy };
        const wp = screenToWork(sx, sy);
        const dr = getDrawRect();
        const workRadius = ((brushSizeScreenPx / 2) / Math.max(1, dr.w)) * workW;
        engine.beginStroke();
        engine.paintSegment(wp.x, wp.y, wp.x, wp.y, workRadius, mode);
        lastPaintWork = wp;
        syncComposite();
        draw();
      }
    }
  });

  canvas.addEventListener('pointermove', (e) => {
    const r = canvas.getBoundingClientRect();
    const sx = e.clientX - r.left;
    const sy = e.clientY - r.top;

    if (!activePointers.has(e.pointerId)) {
      if (e.pointerType === 'mouse' && (mode === 'erase' || mode === 'restore')) {
        cursorPos = { x: sx, y: sy };
        draw();
      }
      return;
    }
    activePointers.set(e.pointerId, { x: sx, y: sy });

    if (activePointers.size === 2 && pinchStart) {
      const pts = [...activePointers.values()];
      const dist = Math.max(1, Math.hypot(pts[1].x - pts[0].x, pts[1].y - pts[0].y));
      const midX = (pts[0].x + pts[1].x) / 2;
      const midY = (pts[0].y + pts[1].y) / 2;
      const nextZoom = pinchStart.zoom * (dist / pinchStart.dist);
      panX += (midX - pinchStart.midX);
      panY += (midY - pinchStart.midY);
      pinchStart.midX = midX;
      pinchStart.midY = midY;
      setZoomAt(nextZoom, midX, midY);
      return;
    }

    if (panPointerId === e.pointerId && lastPanClient) {
      panX += sx - lastPanClient.x;
      panY += sy - lastPanClient.y;
      lastPanClient = { x: sx, y: sy };
      clampPan();
      draw();
      return;
    }

    if (paintingPointerId === e.pointerId && lastPaintWork) {
      cursorPos = { x: sx, y: sy };
      const wp = screenToWork(sx, sy);
      const dr = getDrawRect();
      const workRadius = ((brushSizeScreenPx / 2) / Math.max(1, dr.w)) * workW;
      if (engine.paintSegment(lastPaintWork.x, lastPaintWork.y, wp.x, wp.y, workRadius, mode)) {
        syncComposite();
      }
      lastPaintWork = wp;
      draw();
    }
  });

  const endPointer = (e) => {
    activePointers.delete(e.pointerId);
    if (paintingPointerId === e.pointerId) {
      engine.endStroke();
      paintingPointerId = null;
      lastPaintWork = null;
      if (e.pointerType !== 'mouse') cursorPos = null;
      syncButtons();
      draw();
    }
    if (panPointerId === e.pointerId) {
      panPointerId = null;
      lastPanClient = null;
    }
    if (activePointers.size < 2) {
      pinchStart = null;
    }
  };
  canvas.addEventListener('pointerup', endPointer);
  canvas.addEventListener('pointercancel', endPointer);
  canvas.addEventListener('pointerleave', () => {
    if (paintingPointerId === null) {
      cursorPos = null;
      draw();
    }
  });

  canvas.addEventListener('wheel', (e) => {
    e.preventDefault();
    const r = canvas.getBoundingClientRect();
    const factor = e.deltaY < 0 ? 1.18 : 1 / 1.18;
    setZoomAt(zoom * factor, e.clientX - r.left, e.clientY - r.top);
  }, { passive: false });

  modeBtns.forEach((btn) => {
    btn.addEventListener('click', () => {
      mode = btn.dataset.mode || 'erase';
      modeBtns.forEach((b) => {
        const active = b === btn;
        b.classList.toggle('active', active);
        b.setAttribute('aria-pressed', String(active));
      });
      canvas.style.cursor = mode === 'pan' ? 'grab' : 'crosshair';
      syncButtons();
      draw();
    });
  });

  sizeSlider.addEventListener('input', () => {
    brushSizeScreenPx = Number(sizeSlider.value) || 28;
    syncButtons();
    draw();
  });

  undoBtn.addEventListener('click', () => {
    if (engine.undo()) {
      syncComposite();
      syncButtons();
      draw();
    }
  });
  redoBtn.addEventListener('click', () => {
    if (engine.redo()) {
      syncComposite();
      syncButtons();
      draw();
    }
  });
  resetBtn.addEventListener('click', () => {
    if (engine.resetToAuto()) {
      syncComposite();
      syncButtons();
      draw();
    }
  });

  wrap.querySelector('#bgMaskCloseX').addEventListener('click', cleanup);
  wrap.querySelector('#bgMaskCancelBtn').addEventListener('click', cleanup);

  applyBtn.addEventListener('click', () => {
    applyBtn.disabled = true;
    try {
      // Export clean transparent PNG (bounded up to 1080px, aligned with original photo)
      const outScale = Math.min(1, 1080 / Math.max(srcW, srcH));
      const outW = Math.max(32, Math.round(srcW * outScale));
      const outH = Math.max(32, Math.round(srcH * outScale));

      const maskCanvas = document.createElement('canvas');
      maskCanvas.width = workW;
      maskCanvas.height = workH;
      const mCtx = maskCanvas.getContext('2d');
      const mData = mCtx.createImageData(workW, workH);
      for (let i = 0; i < engine.mask.length; i++) {
        const p4 = i * 4;
        mData.data[p4] = 255;
        mData.data[p4 + 1] = 255;
        mData.data[p4 + 2] = 255;
        mData.data[p4 + 3] = engine.mask[i];
      }
      mCtx.putImageData(mData, 0, 0);

      const outCanvas = document.createElement('canvas');
      outCanvas.width = outW;
      outCanvas.height = outH;
      const oCtx = outCanvas.getContext('2d');
      oCtx.imageSmoothingEnabled = true;
      oCtx.imageSmoothingQuality = 'high';
      oCtx.drawImage(origImg, 0, 0, outW, outH);
      oCtx.globalCompositeOperation = 'destination-in';
      oCtx.drawImage(maskCanvas, 0, 0, outW, outH);
      oCtx.globalCompositeOperation = 'source-over';

      const pngUrl = outCanvas.toDataURL('image/png');
      cleanup();
      onApply?.(pngUrl);
    } catch {
      applyBtn.disabled = false;
      showToast?.(localizedText(lang, 'Görsel kaydedilemedi', 'Could not save image'));
    }
  });

  const onKeyDown = (e) => {
    if (e.key === 'Escape') {
      e.preventDefault();
      cleanup();
    } else if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'z' && !e.shiftKey) {
      e.preventDefault();
      undoBtn.click();
    } else if ((e.ctrlKey || e.metaKey) && (e.key.toLowerCase() === 'y' || (e.shiftKey && e.key.toLowerCase() === 'z'))) {
      e.preventDefault();
      redoBtn.click();
    }
  };
  document.addEventListener('keydown', onKeyDown);

  syncComposite();
  loadingEl.classList.add('hidden');
  applyBtn.disabled = false;
  canvas.style.cursor = 'crosshair';
  syncButtons();

  observer = new ResizeObserver(draw);
  observer.observe(stage);
  draw();
}
