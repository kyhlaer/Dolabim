import { localizedText } from './constants.js';
import { svgIcon } from './icons.js';
import { escHtml, sanitizeErrorMessage } from './security.js';

export const COMMENT_SORT_MODES = [
  { key: 'newest', tr: 'En Yeni', en: 'Newest', icon: 'schedule' },
  { key: 'popular', tr: 'Popüler', en: 'Popular', icon: 'localFireDepartment' }
];

export const PIN_DURATION_OPTIONS = [
  {
    key: '24h',
    durationMs: 86400000,
    tr: '24 Saat',
    en: '24 Hours',
    descTr: '1 gün sabit kalır',
    descEn: 'Pinned for 1 day',
    icon: 'schedule'
  },
  {
    key: '7d',
    durationMs: 604800000,
    tr: '7 Gün',
    en: '7 Days',
    descTr: '1 hafta sabit kalır',
    descEn: 'Pinned for 1 week',
    icon: 'dateRange'
  },
  {
    key: '30d',
    durationMs: 2592000000,
    tr: '30 Gün',
    en: '30 Days',
    descTr: '1 ay sabit kalır',
    descEn: 'Pinned for 1 month',
    icon: 'calendarMonth'
  },
  {
    key: 'permanent',
    durationMs: 0,
    tr: 'Kalıcı',
    en: 'Permanent',
    descTr: 'Kaldırılana kadar sabit',
    descEn: 'Pinned until unpinned',
    icon: 'allInclusive'
  }
];

export const MAX_DM_ACTIVE_PINS = 3;
export const VALID_DM_PIN_MSG_TYPES = new Set(['text', 'photo', 'video', 'audio', 'gif', 'shared_post', 'post_reply']);

export function getPinDurationOption(durationKey) {
  const clean = String(durationKey || '').trim();
  return PIN_DURATION_OPTIONS.find((opt) => opt.key === clean) || null;
}

export function computePinExpiresAtMs(durationKey, nowMs = Date.now()) {
  const opt = getPinDurationOption(durationKey);
  if (!opt || opt.key === 'permanent') return 0;
  return Math.trunc(nowMs) + opt.durationMs;
}

export function isPinActive(pinOrExpiresAtMs, nowMs = Date.now()) {
  if (pinOrExpiresAtMs == null) return false;
  const exp = typeof pinOrExpiresAtMs === 'object'
    ? Number(pinOrExpiresAtMs.expiresAtMs ?? -1)
    : Number(pinOrExpiresAtMs);
  if (!Number.isFinite(exp) || exp < 0) return false;
  return exp === 0 || exp > nowMs;
}

export function formatPinRemainingLabel(expiresAtMs, lang = 'TR', nowMs = Date.now(), { compact = false } = {}) {
  const exp = Number(expiresAtMs);
  if (!Number.isFinite(exp) || exp < 0) return '';
  if (exp === 0) return localizedText(lang, 'Kalıcı', 'Permanent');
  const remMs = exp - nowMs;
  if (remMs <= 0) return '';
  if (remMs < 3600000) {
    return compact
      ? localizedText(lang, '<1s', '<1h')
      : localizedText(lang, '<1s kaldı', '<1h left');
  }
  if (remMs <= 86400000) {
    const hrs = Math.max(1, Math.floor(remMs / 3600000));
    return compact
      ? localizedText(lang, `${hrs}s`, `${hrs}h`)
      : localizedText(lang, `${hrs}s kaldı`, `${hrs}h left`);
  }
  const days = Math.max(1, Math.floor(remMs / 86400000));
  return compact
    ? localizedText(lang, `${days}g`, `${days}d`)
    : localizedText(lang, `${days}g kaldı`, `${days}d left`);
}

export function openPinDurationPickerModal({
  openModal,
  showToast,
  lang = 'TR',
  title,
  previewAuthor = '',
  previewText = '',
  infoNote = '',
  initialDurationKey = 'permanent',
  onConfirm
}) {
  let selectedKey = getPinDurationOption(initialDurationKey)?.key || 'permanent';
  let busy = false;

  openModal({
    title: '',
    hideCloseX: true,
    preventBackdropClose: false,
    panelClass: 'pin-duration-modal',
    bodyHtml: `
      <div class="pin-picker-shell">
        <div class="pin-picker-header">
          <div class="pin-picker-title-wrap">
            <span class="pin-picker-badge" aria-hidden="true">${svgIcon('pushPin', 18)}</span>
            <h3 class="pin-picker-title">${escHtml(title)}</h3>
          </div>
          <button type="button" class="btn-icon-ghost" id="pinPickerCloseBtn" aria-label="${localizedText(lang, 'Kapat', 'Close')}">${svgIcon('close', 18)}</button>
        </div>
        ${(previewAuthor || previewText) ? `
          <div class="pin-picker-preview">
            ${previewAuthor ? `<span class="pin-picker-preview-author">${escHtml(previewAuthor)}</span>` : ''}
            ${previewText ? `<span class="pin-picker-preview-text">${escHtml(previewText)}</span>` : ''}
          </div>
        ` : ''}
        <div class="pin-picker-section-label">${localizedText(lang, 'Sabitleme Süresi', 'Pin Duration')}</div>
        <div class="pin-duration-grid" id="pinDurationGrid">
          ${PIN_DURATION_OPTIONS.map((opt) => {
            const isSel = opt.key === selectedKey;
            return `
              <button type="button" class="pin-duration-card${isSel ? ' selected' : ''}" data-pin-dur="${escHtml(opt.key)}" aria-pressed="${isSel}">
                <div class="pin-duration-card-top">
                  <span class="pin-duration-card-ico">${svgIcon(opt.icon, 18)}</span>
                  <span class="pin-duration-card-chk">${isSel ? svgIcon('checkCircle', 16) : ''}</span>
                </div>
                <span class="pin-duration-card-label">${escHtml(localizedText(lang, opt.tr, opt.en))}</span>
                <span class="pin-duration-card-desc">${escHtml(localizedText(lang, opt.descTr, opt.descEn))}</span>
              </button>
            `;
          }).join('')}
        </div>
        ${infoNote ? `
          <div class="pin-picker-info-note">
            <span class="pin-picker-info-ico" aria-hidden="true">${svgIcon('infoOutline', 15)}</span>
            <span>${escHtml(infoNote)}</span>
          </div>
        ` : ''}
      </div>
    `,
    footerHtml: `
      <button type="button" class="btn-secondary" id="pinPickerCancelBtn" style="flex:1;">${localizedText(lang, 'Vazgeç', 'Cancel')}</button>
      <button type="button" class="btn-primary" id="pinPickerConfirmBtn" style="flex:1; display:inline-flex; align-items:center; justify-content:center; gap:6px;">
        ${svgIcon('pushPinOutline', 16)}
        <span>${localizedText(lang, 'Sabitle', 'Pin')}</span>
      </button>
    `,
    onMount: (close, modalEl) => {
      const closeBtn = modalEl.querySelector('#pinPickerCloseBtn');
      const cancelBtn = modalEl.querySelector('#pinPickerCancelBtn');
      const confirmBtn = modalEl.querySelector('#pinPickerConfirmBtn');
      const cards = modalEl.querySelectorAll('[data-pin-dur]');

      const syncSelection = () => {
        cards.forEach((btn) => {
          const isSel = btn.dataset.pinDur === selectedKey;
          btn.classList.toggle('selected', isSel);
          btn.setAttribute('aria-pressed', String(isSel));
          const chk = btn.querySelector('.pin-duration-card-chk');
          if (chk) chk.innerHTML = isSel ? svgIcon('checkCircle', 16) : '';
        });
      };

      cards.forEach((btn) => {
        btn.addEventListener('click', () => {
          if (busy) return;
          selectedKey = btn.dataset.pinDur || 'permanent';
          syncSelection();
        });
      });

      const safeClose = () => {
        if (!busy) close();
      };
      closeBtn?.addEventListener('click', safeClose);
      cancelBtn?.addEventListener('click', safeClose);

      confirmBtn?.addEventListener('click', async () => {
        if (busy) return;
        busy = true;
        if (closeBtn) closeBtn.disabled = true;
        if (cancelBtn) cancelBtn.disabled = true;
        confirmBtn.disabled = true;
        const origHtml = confirmBtn.innerHTML;
        confirmBtn.innerHTML = `<span class="pin-btn-spinner" aria-hidden="true"></span><span>${localizedText(lang, 'Sabitleniyor...', 'Pinning...')}</span>`;
        try {
          await onConfirm?.(selectedKey);
          close();
        } catch (err) {
          showToast?.(sanitizeErrorMessage(err));
          busy = false;
          if (closeBtn) closeBtn.disabled = false;
          if (cancelBtn) cancelBtn.disabled = false;
          confirmBtn.disabled = false;
          confirmBtn.innerHTML = origHtml;
        }
      });
    }
  });
}
