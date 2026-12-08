// Reusable 1x-8x Free Zoom & Pan Lightbox for Social Post Photos & Profile Avatars (1:1 Android & Web)

import { localizedText } from './constants.js';
import { svgIcon } from './icons.js';
import { escHtml, safeImgSrc } from './security.js';
import { fetchFullAvatarForUid } from './social.js';

export const PHOTO_ZOOM_MIN = 1;
export const PHOTO_ZOOM_MAX = 8;
export const PHOTO_ZOOM_DOUBLE_TAP = 2.8;

export function clampZoomScale(scale) {
  const n = Number(scale);
  if (!Number.isFinite(n)) return PHOTO_ZOOM_MIN;
  return Math.max(PHOTO_ZOOM_MIN, Math.min(PHOTO_ZOOM_MAX, n));
}

export function clampZoomOffset(offsetX, offsetY, viewportW, viewportH, scale) {
  const s = clampZoomScale(scale);
  if (s <= PHOTO_ZOOM_MIN || viewportW <= 0 || viewportH <= 0) {
    return { x: 0, y: 0 };
  }
  const maxX = (viewportW * (s - 1)) / 2;
  const maxY = (viewportH * (s - 1)) / 2;
  const x = Number.isFinite(offsetX) ? Math.max(-maxX, Math.min(maxX, offsetX)) : 0;
  const y = Number.isFinite(offsetY) ? Math.max(-maxY, Math.min(maxY, offsetY)) : 0;
  return { x, y };
}

export function openZoomablePhotoLightbox({
  photos = [],
  initialIndex = 0,
  title = '',
  subtitle = '',
  isAvatar = false,
  avatarUid = '',
  fallbackInitial = '',
  lang = 'TR'
} = {}) {
  document.querySelectorAll('.zoom-lightbox-backdrop, .avatar-lightbox-backdrop').forEach((el) => el.remove());

  const cleanPhotos = (Array.isArray(photos) ? photos : [photos])
    .map((u) => safeImgSrc(u || ''))
    .filter(Boolean);
  let activeIdx = cleanPhotos.length ? Math.max(0, Math.min(cleanPhotos.length - 1, Number(initialIndex) || 0)) : 0;
  let scale = PHOTO_ZOOM_MIN;
  let offsetX = 0;
  let offsetY = 0;
  let dismissDragY = 0;

  const displayTitle = String(title || '').trim();
  const displaySubtitle = String(subtitle || '').trim();
  const initialChar = escHtml(
    String(fallbackInitial || (displayTitle || displaySubtitle || 'D').replace(/^@/, '').trim()[0] || 'D').toUpperCase()
  );

  const overlay = document.createElement('div');
  overlay.className = `zoom-lightbox-backdrop${isAvatar ? ' is-avatar-lightbox' : ''}`;
  overlay.setAttribute('role', 'dialog');
  overlay.setAttribute('aria-modal', 'true');
  overlay.setAttribute('data-no-tab-swipe', 'true');

  overlay.innerHTML = `
    <div class="zoom-lightbox-topbar">
      <div class="zoom-lightbox-counter" id="zlCounter" style="${cleanPhotos.length > 1 ? '' : 'visibility:hidden;'}">${activeIdx + 1}/${Math.max(1, cleanPhotos.length)}</div>
      <button type="button" class="zoom-lightbox-close" id="zlCloseBtn" aria-label="${localizedText(lang, 'Kapat', 'Close')}">
        ${svgIcon('close', 20)}
      </button>
    </div>

    <div class="zoom-lightbox-stage" id="zlStage">
      ${cleanPhotos.length > 1 ? `
        <button type="button" class="zoom-lightbox-nav prev" id="zlPrevBtn" aria-label="${localizedText(lang, 'Önceki', 'Previous')}">${svgIcon('chevronLeft', 22)}</button>
        <button type="button" class="zoom-lightbox-nav next" id="zlNextBtn" aria-label="${localizedText(lang, 'Sonraki', 'Next')}">${svgIcon('chevronRight', 22)}</button>
      ` : ''}
      <div class="zoom-lightbox-media-wrap ${isAvatar ? 'avatar-mode' : ''}" id="zlMediaWrap">
        ${cleanPhotos.length ? `
          <img class="zoom-lightbox-img ${isAvatar ? 'is-avatar-img' : ''}" id="zlImg" src="${escHtml(cleanPhotos[activeIdx])}" alt="${escHtml(displayTitle || displaySubtitle)}" draggable="false" />
        ` : `
          <div class="zoom-lightbox-avatar-fallback">${initialChar}</div>
        `}
      </div>
      ${isAvatar && (displayTitle || displaySubtitle) ? `
        <div class="zoom-lightbox-caption" id="zlCaption">
          ${displayTitle ? `<strong>${escHtml(displayTitle)}</strong>` : ''}
          ${displaySubtitle ? `<span>${escHtml(displaySubtitle)}</span>` : ''}
        </div>
      ` : ''}
    </div>

    ${cleanPhotos.length ? `
      <div class="zoom-lightbox-controls" id="zlControls" role="toolbar" aria-label="${localizedText(lang, 'Yakınlaştırma', 'Zoom controls')}">
        <button type="button" class="zoom-lightbox-ctrl-btn" id="zlZoomOutBtn" aria-label="${localizedText(lang, 'Uzaklaştır', 'Zoom out')}">${svgIcon('remove', 18)}</button>
        <button type="button" class="zoom-lightbox-reset-btn" id="zlResetBtn" aria-label="${localizedText(lang, 'Sıfırla', 'Reset zoom')}">1x</button>
        <button type="button" class="zoom-lightbox-ctrl-btn" id="zlZoomInBtn" aria-label="${localizedText(lang, 'Yakınlaştır', 'Zoom in')}">${svgIcon('add', 18)}</button>
      </div>
    ` : ''}
  `;

  const stage = overlay.querySelector('#zlStage');
  const mediaWrap = overlay.querySelector('#zlMediaWrap');
  let imgEl = overlay.querySelector('#zlImg');
  const counterEl = overlay.querySelector('#zlCounter');
  const captionEl = overlay.querySelector('#zlCaption');
  const zoomOutBtn = overlay.querySelector('#zlZoomOutBtn');
  const resetBtn = overlay.querySelector('#zlResetBtn');
  const zoomInBtn = overlay.querySelector('#zlZoomInBtn');
  const prevBtn = overlay.querySelector('#zlPrevBtn');
  const nextBtn = overlay.querySelector('#zlNextBtn');

  const isZoomed = () => scale > 1.02;

  const renderTransform = () => {
    const zoomed = isZoomed();
    overlay.dataset.zoomScale = scale.toFixed(2);
    overlay.classList.toggle('is-zoomed', zoomed);
    if (imgEl) {
      imgEl.style.transform = `translate3d(${offsetX}px, ${offsetY + dismissDragY}px, 0) scale(${scale})`;
      imgEl.style.cursor = zoomed ? 'grab' : 'zoom-in';
    }
    if (mediaWrap && isAvatar) {
      mediaWrap.classList.toggle('avatar-unclipped', zoomed);
    }
    if (captionEl) {
      captionEl.style.opacity = zoomed ? '0' : '1';
      captionEl.style.pointerEvents = zoomed ? 'none' : 'auto';
    }
    if (prevBtn) prevBtn.style.display = (cleanPhotos.length > 1 && !zoomed) ? '' : 'none';
    if (nextBtn) nextBtn.style.display = (cleanPhotos.length > 1 && !zoomed) ? '' : 'none';
    if (resetBtn) resetBtn.textContent = zoomed ? `${scale.toFixed(1)}x` : '1x';
    if (zoomOutBtn) zoomOutBtn.disabled = scale <= PHOTO_ZOOM_MIN + 0.01;
    if (zoomInBtn) zoomInBtn.disabled = scale >= PHOTO_ZOOM_MAX - 0.01;
    if (dismissDragY > 0) {
      const alpha = Math.max(0.45, 0.94 - (dismissDragY / 360));
      overlay.style.background = `rgba(0, 0, 0, ${alpha.toFixed(3)})`;
    } else {
      overlay.style.background = '';
    }
  };

  const applyScaleAt = (targetScale, clientX = null, clientY = null) => {
    const nextScale = clampZoomScale(targetScale);
    if (nextScale <= PHOTO_ZOOM_MIN) {
      scale = PHOTO_ZOOM_MIN;
      offsetX = 0;
      offsetY = 0;
      dismissDragY = 0;
      renderTransform();
      return;
    }
    const rect = stage.getBoundingClientRect();
    const vw = rect.width || window.innerWidth || 390;
    const vh = rect.height || window.innerHeight || 844;
    const ratio = scale > 0 ? nextScale / scale : 1;
    let rawX = offsetX * ratio;
    let rawY = offsetY * ratio;
    if (clientX !== null && clientY !== null) {
      const dx = clientX - (rect.left + vw / 2);
      const dy = clientY - (rect.top + vh / 2);
      rawX = (offsetX - dx) * ratio + dx;
      rawY = (offsetY - dy) * ratio + dy;
    }
    const clamped = clampZoomOffset(rawX, rawY, vw, vh, nextScale);
    scale = nextScale;
    offsetX = clamped.x;
    offsetY = clamped.y;
    dismissDragY = 0;
    renderTransform();
  };

  const showPhotoIndex = (idx) => {
    if (!cleanPhotos.length) return;
    activeIdx = (idx + cleanPhotos.length) % cleanPhotos.length;
    scale = PHOTO_ZOOM_MIN;
    offsetX = 0;
    offsetY = 0;
    dismissDragY = 0;
    if (imgEl) imgEl.src = cleanPhotos[activeIdx];
    if (counterEl) counterEl.textContent = `${activeIdx + 1}/${cleanPhotos.length}`;
    renderTransform();
  };

  let closed = false;
  const closeBox = () => {
    if (closed) return;
    closed = true;
    document.removeEventListener('keydown', onKeyDown);
    overlay.remove();
  };

  const onKeyDown = (e) => {
    if (e.key === 'Escape') {
      e.preventDefault();
      closeBox();
    } else if (e.key === '+' || e.key === '=') {
      e.preventDefault();
      applyScaleAt(scale + 0.75);
    } else if (e.key === '-' || e.key === '_') {
      e.preventDefault();
      applyScaleAt(scale - 0.75);
    } else if (e.key === '0') {
      e.preventDefault();
      applyScaleAt(PHOTO_ZOOM_MIN);
    } else if (e.key === 'ArrowLeft' && cleanPhotos.length > 1 && !isZoomed()) {
      e.preventDefault();
      showPhotoIndex(activeIdx - 1);
    } else if (e.key === 'ArrowRight' && cleanPhotos.length > 1 && !isZoomed()) {
      e.preventDefault();
      showPhotoIndex(activeIdx + 1);
    }
  };
  document.addEventListener('keydown', onKeyDown);

  overlay.querySelector('#zlCloseBtn')?.addEventListener('click', (e) => {
    e.stopPropagation();
    closeBox();
  });
  zoomOutBtn?.addEventListener('click', (e) => {
    e.stopPropagation();
    applyScaleAt(scale - 0.75);
  });
  zoomInBtn?.addEventListener('click', (e) => {
    e.stopPropagation();
    applyScaleAt(scale + 0.75);
  });
  resetBtn?.addEventListener('click', (e) => {
    e.stopPropagation();
    applyScaleAt(PHOTO_ZOOM_MIN);
  });
  prevBtn?.addEventListener('click', (e) => {
    e.stopPropagation();
    if (!isZoomed()) showPhotoIndex(activeIdx - 1);
  });
  nextBtn?.addEventListener('click', (e) => {
    e.stopPropagation();
    if (!isZoomed()) showPhotoIndex(activeIdx + 1);
  });

  // Desktop mouse wheel zoom centered on cursor
  stage?.addEventListener('wheel', (e) => {
    if (!imgEl) return;
    e.preventDefault();
    const factor = e.deltaY < 0 ? 1.22 : (1 / 1.22);
    applyScaleAt(scale * factor, e.clientX, e.clientY);
  }, { passive: false });

  // Mouse drag pan (when zoomed) + double click toggle
  let mouseDragging = false;
  let mouseStartX = 0;
  let mouseStartY = 0;
  let mouseMoved = false;

  stage?.addEventListener('mousedown', (e) => {
    if (e.button !== 0) return;
    if (e.target.closest('button')) return;
    if (isZoomed()) {
      mouseDragging = true;
      mouseStartX = e.clientX;
      mouseStartY = e.clientY;
      mouseMoved = false;
      if (imgEl) imgEl.style.cursor = 'grabbing';
      e.preventDefault();
    }
  });
  window.addEventListener('mousemove', (e) => {
    if (!mouseDragging || closed) return;
    const dx = e.clientX - mouseStartX;
    const dy = e.clientY - mouseStartY;
    mouseStartX = e.clientX;
    mouseStartY = e.clientY;
    if (Math.abs(dx) > 2 || Math.abs(dy) > 2) mouseMoved = true;
    const rect = stage.getBoundingClientRect();
    const clamped = clampZoomOffset(offsetX + dx, offsetY + dy, rect.width, rect.height, scale);
    offsetX = clamped.x;
    offsetY = clamped.y;
    renderTransform();
  });
  window.addEventListener('mouseup', () => {
    if (!mouseDragging) return;
    mouseDragging = false;
    renderTransform();
  });

  stage?.addEventListener('dblclick', (e) => {
    if (!imgEl || e.target.closest('button')) return;
    e.preventDefault();
    e.stopPropagation();
    const next = scale > 1.05 ? PHOTO_ZOOM_MIN : PHOTO_ZOOM_DOUBLE_TAP;
    applyScaleAt(next, e.clientX, e.clientY);
  });

  stage?.addEventListener('click', (e) => {
    if (mouseMoved) {
      mouseMoved = false;
      return;
    }
    if (e.target.closest('button')) return;
    if (!isZoomed() && (e.target === stage || e.target === overlay)) {
      closeBox();
    }
  });

  // Touch: 2-finger pinch-to-zoom + 1-finger pan (zoomed) + pull-down dismiss / multi-photo swipe (at 1x) + double-tap
  let pinchStartDist = 0;
  let pinchStartScale = 1;
  let lastTouchX = 0;
  let lastTouchY = 0;
  let touchStartX = 0;
  let touchStartY = 0;
  let singleTouchMode = null; // null | 'pan' | 'dismiss' | 'swipe'
  let lastTapAt = 0;
  let lastTapX = 0;
  let lastTapY = 0;

  const getTouchDist = (t1, t2) => Math.hypot(t2.clientX - t1.clientX, t2.clientY - t1.clientY);

  stage?.addEventListener('touchstart', (e) => {
    if (e.target.closest('button')) return;
    if (e.touches.length === 2) {
      singleTouchMode = null;
      dismissDragY = 0;
      pinchStartDist = Math.max(1, getTouchDist(e.touches[0], e.touches[1]));
      pinchStartScale = scale;
      lastTouchX = (e.touches[0].clientX + e.touches[1].clientX) / 2;
      lastTouchY = (e.touches[0].clientY + e.touches[1].clientY) / 2;
    } else if (e.touches.length === 1) {
      const t = e.touches[0];
      touchStartX = t.clientX;
      touchStartY = t.clientY;
      lastTouchX = t.clientX;
      lastTouchY = t.clientY;
      singleTouchMode = isZoomed() ? 'pan' : null;
    }
  }, { passive: true });

  stage?.addEventListener('touchmove', (e) => {
    if (e.target.closest('button')) return;
    if (e.touches.length === 2 && imgEl) {
      e.preventDefault();
      const dist = Math.max(1, getTouchDist(e.touches[0], e.touches[1]));
      const cx = (e.touches[0].clientX + e.touches[1].clientX) / 2;
      const cy = (e.touches[0].clientY + e.touches[1].clientY) / 2;
      const targetScale = pinchStartScale * (dist / pinchStartDist);
      applyScaleAt(targetScale, cx, cy);
      const rect = stage.getBoundingClientRect();
      const panDx = cx - lastTouchX;
      const panDy = cy - lastTouchY;
      lastTouchX = cx;
      lastTouchY = cy;
      const clamped = clampZoomOffset(offsetX + panDx, offsetY + panDy, rect.width, rect.height, scale);
      offsetX = clamped.x;
      offsetY = clamped.y;
      renderTransform();
      return;
    }
    if (e.touches.length === 1 && imgEl) {
      const t = e.touches[0];
      const stepX = t.clientX - lastTouchX;
      const stepY = t.clientY - lastTouchY;
      const totalDx = t.clientX - touchStartX;
      const totalDy = t.clientY - touchStartY;
      lastTouchX = t.clientX;
      lastTouchY = t.clientY;

      if (isZoomed() || singleTouchMode === 'pan') {
        e.preventDefault();
        const rect = stage.getBoundingClientRect();
        const clamped = clampZoomOffset(offsetX + stepX, offsetY + stepY, rect.width, rect.height, scale);
        offsetX = clamped.x;
        offsetY = clamped.y;
        renderTransform();
        return;
      }

      if (!singleTouchMode) {
        if (totalDy > 18 && Math.abs(totalDy) > Math.abs(totalDx) * 1.4) {
          singleTouchMode = 'dismiss';
        } else if (cleanPhotos.length > 1 && Math.abs(totalDx) > 22 && Math.abs(totalDx) > Math.abs(totalDy) * 1.6) {
          singleTouchMode = 'swipe';
        }
      }

      if (singleTouchMode === 'dismiss') {
        e.preventDefault();
        dismissDragY = Math.max(0, totalDy);
        renderTransform();
      }
    }
  }, { passive: false });

  stage?.addEventListener('touchend', (e) => {
    if (e.touches.length > 0) return;
    const t = e.changedTouches?.[0];
    if (t) {
      const totalDx = t.clientX - touchStartX;
      const totalDy = t.clientY - touchStartY;
      const moved = Math.hypot(totalDx, totalDy);
      if (singleTouchMode === 'dismiss') {
        if (dismissDragY >= 100 && !isZoomed()) {
          closeBox();
          return;
        }
        dismissDragY = 0;
        renderTransform();
      } else if (singleTouchMode === 'swipe' && cleanPhotos.length > 1 && !isZoomed()) {
        if (Math.abs(totalDx) >= 56 && Math.abs(totalDx) > Math.abs(totalDy) * 1.5) {
          showPhotoIndex(activeIdx + (totalDx < 0 ? 1 : -1));
        }
      } else if (moved < 12 && imgEl && !e.target.closest('button')) {
        const now = Date.now();
        if (now - lastTapAt < 300 && Math.hypot(t.clientX - lastTapX, t.clientY - lastTapY) < 40) {
          lastTapAt = 0;
          const next = scale > 1.05 ? PHOTO_ZOOM_MIN : PHOTO_ZOOM_DOUBLE_TAP;
          applyScaleAt(next, t.clientX, t.clientY);
        } else {
          lastTapAt = now;
          lastTapX = t.clientX;
          lastTapY = t.clientY;
        }
      }
    }
    singleTouchMode = null;
  }, { passive: true });

  renderTransform();
  document.body.appendChild(overlay);

  // If avatar lightbox was opened with a UID, transparently upgrade to the full public_profiles.avatarBase64
  if (isAvatar && avatarUid) {
    fetchFullAvatarForUid(avatarUid).then((fullSrc) => {
      if (closed || !fullSrc) return;
      const safeFull = safeImgSrc(fullSrc);
      if (!safeFull) return;
      if (imgEl) {
        if (imgEl.src !== safeFull) {
          imgEl.src = safeFull;
          cleanPhotos[0] = safeFull;
        }
      } else if (mediaWrap) {
        cleanPhotos[0] = safeFull;
        mediaWrap.innerHTML = `<img class="zoom-lightbox-img is-avatar-img" id="zlImg" src="${escHtml(safeFull)}" alt="${escHtml(displayTitle || displaySubtitle)}" draggable="false" />`;
        imgEl = mediaWrap.querySelector('#zlImg');
        renderTransform();
      }
    }).catch(() => {});
  }

  return closeBox;
}
