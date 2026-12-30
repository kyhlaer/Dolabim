// UI Modals for 24h Hourly Forecast, Garment Link Sharing, Profile Hub, Search & Follows

import {
  CATEGORIES,
  WEATHER_CONDITIONS,
  localizedText
} from './constants.js';
import {
  displayCategory,
  displayColor,
  displaySeason,
  displayStyle,
  displaySubCategory,
  getColorHex
} from './recommendation-engine.js';
import {
  BORROW_DURATION_PRESETS,
  BORROW_STATUS,
  cancelBorrowRequest,
  evaluateBorrowEligibility,
  fetchActiveBorrowRequestForItem,
  formatBorrowConfirmPrompt,
  formatBorrowDurationLabel,
  formatBorrowSentToast,
  formatShowcaseSectionBadge,
  getCachedBorrowRequest,
  isMutualFriend,
  sendBorrowRequest
} from './borrow-service.js';
import {
  escHtml as esc,
  isSafePublicHttpsUrl,
  safeImgSrc,
  sanitizeErrorMessage,
  sanitizeHexColor
} from './security.js';
import { svgIcon } from './icons.js';
import { openZoomablePhotoLightbox } from './photo-lightbox.js';
import { preloadFirebaseAuthSdk } from './oauth-auth.js';
import {
  ensureFirebaseAuth,
  getAuthAccountState,
  getStoredUid,
  isValidAuthEmail,
  isValidOtpCode,
  remainingOtpCooldownSec,
  sanitizeOtpCode,
  trackFeature,
  validateAuthPassword
} from './analytics.js';
import {
  DEFAULT_STATS_VISIBILITY,
  STYLE_VIBE_PRESETS,
  acceptFollowRequest,
  blockUser,
  buildShareItemUrl,
  buildShareOutfitUrl,
  buildShareProfileUrl,
  checkUsernameAvailable,
  clearActiveOtpChallenge,
  compressAvatarPair,
  compressGarmentPhotoForCloud,
  computeFilteredWardrobeSummary,
  fetchBlockedAccounts,
  fetchFollowList,
  fetchLikeInfo,
  fetchPendingFollowRequests,
  fetchProfileBundle,
  fetchSharedItem,
  fetchSharedOutfit,
  followUser,
  getActiveOtpChallenge,
  getActiveOtpCodeInput,
  getCachedProfileBundle,
  importRemoteGarmentLocally,
  isValidUsername,
  loadLocalProfile,
  normalizeUsername,
  parseDeepLink,
  requestCrossPlatformPasswordReset,
  resendOtpForChallenge,
  saveAndSyncProfile,
  searchProfiles,
  setActiveOtpChallenge,
  setActiveOtpCodeInput,
  shareGarment,
  shareOutfit,
  shouldShowProfileMessageButton,
  signOutCrossPlatformAccount,
  startAddCredentialsWithOtp,
  startOAuthSignInWithOtp,
  startRegisterWithOtp,
  startSignInWithOtp,
  toggleLike,
  unblockUser,
  unfollowOrCancel,
  updateSharedItemOwner,
  updateSharedOutfitOwner,
  verifyAndCompleteOtpChallenge
} from './social.js';
import {
  isReservedUsername,
  validateUsernameModeration
} from './content-moderation.js';
import {
  fetchMyBanStatus,
  validateSocialImageFile
} from './safety-guard.js';
import {
  ensureCommunityGuidelinesConsent,
  openDeleteAccountModal,
  openReportModal
} from './safety-ui.js';

export function avatarCircleHtml(avatarSrc, label = 'D', size = 36) {
  const safe = safeImgSrc(avatarSrc || '');
  const initial = esc((String(label || 'D').replace(/^@/, '').trim()[0] || 'D').toUpperCase());
  if (safe) {
    return `<span class="user-avatar-circle" style="width:${size}px; height:${size}px;"><img src="${safe}" alt="${esc(label)}" /></span>`;
  }
  return `<span class="user-avatar-circle user-avatar-fallback" style="width:${size}px; height:${size}px; font-size:${Math.max(12, Math.round(size * 0.42))}px;">${initial}</span>`;
}

export function openAvatarZoomModal({ avatarSrc = '', displayName = '', username = '', uid = '', lang = 'TR' }) {
  const title = displayName || (username ? `@${username}` : localizedText(lang, 'Profil Fotoğrafı', 'Profile Photo'));
  const subtitle = (username && displayName) ? `@${username}` : '';
  const initial = (String(title || 'D').replace(/^@/, '').trim()[0] || 'D').toUpperCase();
  return openZoomablePhotoLightbox({
    photos: avatarSrc ? [avatarSrc] : [],
    initialIndex: 0,
    title,
    subtitle,
    isAvatar: true,
    avatarUid: uid || '',
    fallbackInitial: initial,
    lang
  });
}

export function bindLongPressElement(el, onLongPress, onShortTap) {
  if (!el) return;
  let timer = null;
  let fired = false;
  let startX = 0;
  let startY = 0;
  let moved = false;
  let active = false;
  const clear = () => {
    if (timer) {
      clearTimeout(timer);
      timer = null;
    }
  };
  el.addEventListener('pointerdown', (e) => {
    if (e.button !== undefined && e.button !== 0) return;
    active = true;
    fired = false;
    moved = false;
    startX = e.clientX || 0;
    startY = e.clientY || 0;
    clear();
    timer = setTimeout(() => {
      if (!active || moved || !el.isConnected) return;
      fired = true;
      timer = null;
      onLongPress?.(e);
    }, 460);
  });
  el.addEventListener('pointermove', (e) => {
    if (!active) return;
    const dx = Math.abs((e.clientX || 0) - startX);
    const dy = Math.abs((e.clientY || 0) - startY);
    if (dx > 10 || dy > 10) {
      moved = true;
      clear();
    }
  });
  el.addEventListener('pointerup', (e) => {
    clear();
    const wasActive = active;
    active = false;
    if (fired) {
      e.preventDefault();
      e.stopPropagation();
      return;
    }
    if (wasActive && !moved) {
      e.stopPropagation();
      onShortTap?.(e);
    }
  });
  const cancel = () => {
    active = false;
    clear();
  };
  el.addEventListener('pointercancel', cancel);
  el.addEventListener('pointerleave', cancel);
  el.addEventListener('click', (e) => {
    e.stopPropagation();
    if (fired) {
      e.preventDefault();
      fired = false;
    }
  });
  el.addEventListener('contextmenu', (e) => e.preventDefault());
}

function authPasswordFieldHtml(id, placeholder, autocomplete = 'current-password', lang = 'TR') {
  return `
    <div class="auth-pw-wrap">
      <input type="password" class="input-field" id="${esc(id)}" placeholder="${esc(placeholder)}" maxlength="128" autocomplete="${esc(autocomplete)}" spellcheck="false" />
      <button type="button" class="auth-pw-toggle" data-pw-toggle="${esc(id)}" aria-label="${localizedText(lang, 'Şifreyi göster/gizle', 'Show/hide password')}">
        ${svgIcon('visibility', 18)}
      </button>
    </div>
  `;
}

function bindAuthPasswordToggles(root) {
  if (!root) return;
  root.querySelectorAll('[data-pw-toggle]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const target = root.querySelector(`#${btn.dataset.pwToggle}`);
      if (!target) return;
      const reveal = target.type === 'password';
      target.type = reveal ? 'text' : 'password';
      btn.innerHTML = svgIcon(reveal ? 'visibilityOff' : 'visibility', 18);
    });
  });
}

function authOAuthButtonsHtml(idPrefix, lang = 'TR') {
  return `
    <div class="auth-oauth-divider"><span>${localizedText(lang, 'veya', 'or')}</span></div>
    <div class="auth-oauth-stack">
      <button type="button" class="auth-oauth-btn google" id="${esc(idPrefix)}GoogleBtn" data-oauth-provider="google">
        ${svgIcon('googleBrand', 18)}
        <span>${localizedText(lang, 'Google ile Devam Et', 'Continue with Google')}</span>
      </button>
      <button type="button" class="auth-oauth-btn facebook" id="${esc(idPrefix)}FacebookBtn" data-oauth-provider="facebook">
        <span class="oauth-fb-badge">${svgIcon('facebookBrand', 18)}</span>
        <span>${localizedText(lang, 'Facebook ile Devam Et', 'Continue with Facebook')}</span>
      </button>
    </div>
  `;
}

export function openOtpVerificationModal({
  challenge,
  openModal,
  showToast,
  lang = 'TR',
  items = [],
  outfits = [],
  photoMap = new Map(),
  onVerified,
  onCancel
}) {
  let activeChallenge = challenge ? { ...challenge } : getActiveOtpChallenge();
  if (!activeChallenge) return;
  let busyVerify = false;
  let busyResend = false;
  let cooldownTimer = null;
  let visibleListener = null;
  let disposed = false;
  let resolved = false;

  const clearTimer = () => {
    if (cooldownTimer) {
      clearInterval(cooldownTimer);
      cooldownTimer = null;
    }
  };

  const detachVisibleListener = () => {
    if (visibleListener) {
      document.removeEventListener('visibilitychange', visibleListener);
      visibleListener = null;
    }
  };

  const getDisplayEmail = (ch) => String(ch?.maskedEmail || ch?.email || '').trim();
  const initialDisplayEmail = getDisplayEmail(activeChallenge);

  openModal({
    title: localizedText(lang, '6 Haneli Doğrulama Kodu', '6-Digit Verification Code'),
    preventBackdropClose: true,
    onClose: () => {
      disposed = true;
      clearTimer();
      detachVisibleListener();
      if (!resolved) {
        resolved = true;
        clearActiveOtpChallenge();
        onCancel?.();
      }
    },
    bodyHtml: `
      <div class="card" style="display:flex; flex-direction:column; gap:11px;" id="otpBodyCard">
        <div class="auth-verify-email-card">
          <span style="color:var(--accent); display:inline-flex; flex-shrink:0;">${svgIcon('markEmailRead', 22)}</span>
          <div style="min-width:0; flex:1; display:flex; flex-direction:column; gap:2px;">
            <span class="muted-note" style="font-size:11px;">${localizedText(lang, 'Doğrulama Adresi', 'Verification Email')}</span>
            <strong id="otpTargetEmail" style="font-size:13.5px; color:var(--ink); overflow:hidden; text-overflow:ellipsis; white-space:nowrap;">${esc(initialDisplayEmail)}</strong>
          </div>
        </div>
        <p id="otpTargetDesc" style="margin:0; font-size:12.5px; line-height:1.5; color:var(--ink);">
          ${esc(localizedText(
            lang,
            `${initialDisplayEmail} adresine 6 haneli doğrulama kodu gönderildi. Gelen kutunu (ve spam klasörünü) kontrol edip kodu aşağıya gir.`,
            `A 6-digit verification code was sent to ${initialDisplayEmail}. Check your inbox (and spam folder) and enter the code below.`
          ))}
        </p>
        <input
          type="text"
          inputmode="numeric"
          pattern="[0-9]*"
          autocomplete="one-time-code"
          maxlength="6"
          id="otpCodeInput"
          class="auth-otp-input"
          placeholder="000000"
          value="${esc(getActiveOtpCodeInput())}"
          aria-label="${esc(localizedText(lang, '6 haneli doğrulama kodu', '6-digit verification code'))}"
        />
        <div id="otpAttemptsHint" class="auth-otp-attempts hidden"></div>
        <div id="otpInfoBox" class="auth-status-banner success hidden"></div>
        <div id="otpErrBox" class="auth-status-banner error hidden"></div>
      </div>
    `,
    footerHtml: `
      <div style="display:flex; flex-direction:column; gap:8px; width:100%;">
        <button type="button" class="btn-primary btn-sm" id="otpVerifyBtn" style="width:100%; justify-content:center; white-space:nowrap;" disabled>
          ${svgIcon('checkCircle', 15)} <span>${localizedText(lang, 'Kodu Doğrula', 'Verify Code')}</span>
        </button>
        <button type="button" class="btn-accent-outline btn-sm" id="otpResendBtn" style="width:100%; margin:0; justify-content:center; white-space:nowrap;">
          ${svgIcon('refresh', 15)} <span>${localizedText(lang, 'Tekrar Kod Gönder', 'Resend Code')}</span>
        </button>
        <button type="button" class="btn-secondary btn-sm" id="otpCancelBtn" style="width:100%; justify-content:center; white-space:nowrap;">
          ${localizedText(lang, 'Vazgeç', 'Cancel')}
        </button>
      </div>
    `,
    onMount: (close, modalEl) => {
      const codeInput = modalEl.querySelector('#otpCodeInput');
      const targetEmailEl = modalEl.querySelector('#otpTargetEmail');
      const targetDescEl = modalEl.querySelector('#otpTargetDesc');
      const attemptsHint = modalEl.querySelector('#otpAttemptsHint');
      const infoBox = modalEl.querySelector('#otpInfoBox');
      const errBox = modalEl.querySelector('#otpErrBox');
      const verifyBtn = modalEl.querySelector('#otpVerifyBtn');
      const resendBtn = modalEl.querySelector('#otpResendBtn');
      const cancelBtn = modalEl.querySelector('#otpCancelBtn');

      const syncBannerState = () => {
        if (attemptsHint) {
          if (activeChallenge.attemptsLeft !== null && activeChallenge.attemptsLeft !== undefined) {
            attemptsHint.textContent = localizedText(
              lang,
              `Kalan deneme hakkı: ${activeChallenge.attemptsLeft}`,
              `Attempts remaining: ${activeChallenge.attemptsLeft}`
            );
            attemptsHint.classList.remove('hidden');
            attemptsHint.classList.toggle('low', Number(activeChallenge.attemptsLeft) <= 2);
          } else {
            attemptsHint.classList.add('hidden');
          }
        }
        if (infoBox) {
          if (activeChallenge.lastInfo) {
            infoBox.textContent = activeChallenge.lastInfo;
            infoBox.classList.remove('hidden');
          } else {
            infoBox.classList.add('hidden');
          }
        }
        if (errBox) {
          if (activeChallenge.lastError) {
            errBox.textContent = activeChallenge.lastError;
            errBox.classList.remove('hidden');
          } else {
            errBox.classList.add('hidden');
          }
        }
      };

      const syncButtons = () => {
        const clean = sanitizeOtpCode(codeInput?.value || '');
        const rem = remainingOtpCooldownSec(activeChallenge.cooldownUntilMs);
        if (verifyBtn) {
          verifyBtn.disabled = busyVerify || busyResend || clean.length !== 6;
          verifyBtn.innerHTML = busyVerify
            ? `<span class="spinner"></span> <span>${localizedText(lang, 'Doğrulanıyor...', 'Verifying...')}</span>`
            : `${svgIcon('checkCircle', 15)} <span>${localizedText(lang, 'Kodu Doğrula', 'Verify Code')}</span>`;
        }
        if (resendBtn) {
          resendBtn.disabled = busyVerify || busyResend || rem > 0;
          if (busyResend) {
            resendBtn.innerHTML = `<span class="spinner"></span> <span>${localizedText(lang, 'Gönderiliyor...', 'Sending...')}</span>`;
          } else {
            const label = rem > 0
              ? localizedText(lang, `Tekrar Kod Gönder (${rem}sn)`, `Resend Code (${rem}s)`)
              : localizedText(lang, 'Tekrar Kod Gönder', 'Resend Code');
            resendBtn.innerHTML = `${svgIcon('refresh', 15)} <span>${label}</span>`;
          }
        }
        if (cancelBtn) {
          cancelBtn.disabled = busyVerify || busyResend;
        }
      };

      const startCountdownTicker = () => {
        clearTimer();
        syncButtons();
        if (remainingOtpCooldownSec(activeChallenge.cooldownUntilMs) <= 0) return;
        cooldownTimer = setInterval(() => {
          if (disposed || !modalEl.isConnected) {
            clearTimer();
            return;
          }
          syncButtons();
          if (remainingOtpCooldownSec(activeChallenge.cooldownUntilMs) <= 0) {
            clearTimer();
          }
        }, 1000);
      };

      visibleListener = () => {
        if (disposed || document.hidden) return;
        // Returning from Gmail: NEVER reset modal, challenge, or code; just sync live countdown!
        syncButtons();
        startCountdownTicker();
      };
      document.addEventListener('visibilitychange', visibleListener);

      const submitOtp = async () => {
        if (disposed || busyVerify || busyResend) return;
        const clean = sanitizeOtpCode(codeInput?.value || '');
        if (!isValidOtpCode(clean)) {
          activeChallenge.lastError = localizedText(
            lang,
            'Lütfen 6 haneli doğrulama kodunu eksiksiz gir.',
            'Please enter the full 6-digit verification code.'
          );
          activeChallenge.lastInfo = '';
          syncBannerState();
          return;
        }
        busyVerify = true;
        activeChallenge.lastError = '';
        activeChallenge.lastInfo = '';
        syncBannerState();
        syncButtons();
        try {
          const outcome = await verifyAndCompleteOtpChallenge({
            challenge: activeChallenge,
            code: clean,
            items,
            outfits,
            photoMap,
            lang
          });
          if (disposed) return;
          if (outcome.status === 'completed') {
            resolved = true;
            clearTimer();
            detachVisibleListener();
            const welcome = outcome.profile?.username ? `@${outcome.profile.username}` : outcome.email;
            const toastMsg = outcome.purpose === 'login'
              ? localizedText(lang, `Giriş doğrulandı! Hoş geldin ${welcome}`, `Sign-in verified! Welcome ${welcome}`)
              : (outcome.purpose === 'link'
                ? localizedText(lang, 'E-postan doğrulandı ve hesabına bağlandı!', 'Your email is verified and linked to your account!')
                : localizedText(lang, `E-postan doğrulandı! @${outcome.profile?.username || ''} hesabın hazır.`, `Email verified! @${outcome.profile?.username || ''} account is ready.`));
            showToast?.(toastMsg);
            close();
            onVerified?.(outcome.profile, outcome.email);
            return;
          }
          if (outcome.attemptsLeft !== null && outcome.attemptsLeft !== undefined) {
            activeChallenge.attemptsLeft = outcome.attemptsLeft;
          }
          activeChallenge.lastError = outcome.message || localizedText(lang, 'Doğrulama kodu hatalı.', 'Invalid verification code.');
          activeChallenge.lastInfo = '';
          setActiveOtpChallenge(activeChallenge);
        } finally {
          if (!disposed) {
            busyVerify = false;
            syncBannerState();
            syncButtons();
          }
        }
      };

      codeInput?.addEventListener('input', () => {
        const clean = sanitizeOtpCode(codeInput.value);
        if (codeInput.value !== clean) codeInput.value = clean;
        setActiveOtpCodeInput(clean);
        if (activeChallenge.lastError) {
          activeChallenge.lastError = '';
          syncBannerState();
        }
        syncButtons();
      });

      codeInput?.addEventListener('keydown', (e) => {
        if (e.key === 'Enter' && sanitizeOtpCode(codeInput.value).length === 6) {
          e.preventDefault();
          submitOtp();
        }
      });

      verifyBtn?.addEventListener('click', submitOtp);

      resendBtn?.addEventListener('click', async () => {
        if (disposed || busyVerify || busyResend || remainingOtpCooldownSec(activeChallenge.cooldownUntilMs) > 0) return;
        busyResend = true;
        activeChallenge.lastError = '';
        activeChallenge.lastInfo = '';
        syncBannerState();
        syncButtons();
        try {
          const res = await resendOtpForChallenge(activeChallenge, lang);
          if (disposed) return;
          if (res.status === 'sent') {
            activeChallenge = { ...res.challenge };
            if (codeInput) codeInput.value = '';
            const nextDisplayEmail = getDisplayEmail(activeChallenge);
            if (targetEmailEl && nextDisplayEmail) targetEmailEl.textContent = nextDisplayEmail;
            if (targetDescEl && nextDisplayEmail) {
              targetDescEl.textContent = localizedText(
                lang,
                `${nextDisplayEmail} adresine 6 haneli doğrulama kodu gönderildi. Gelen kutunu (ve spam klasörünü) kontrol edip kodu aşağıya gir.`,
                `A 6-digit verification code was sent to ${nextDisplayEmail}. Check your inbox (and spam folder) and enter the code below.`
              );
            }
          } else if (res.status === 'cooldown') {
            activeChallenge = { ...res.challenge, lastError: res.message, lastInfo: '' };
          } else {
            activeChallenge.lastError = res.message;
            activeChallenge.lastInfo = '';
          }
          setActiveOtpChallenge(activeChallenge);
        } finally {
          if (!disposed) {
            busyResend = false;
            syncBannerState();
            startCountdownTicker();
          }
        }
      });

      cancelBtn?.addEventListener('click', () => {
        if (busyVerify || busyResend) return;
        clearActiveOtpChallenge();
        resolved = true;
        clearTimer();
        detachVisibleListener();
        close();
        onCancel?.();
      });

      syncBannerState();
      startCountdownTicker();
      setTimeout(() => {
        if (!disposed && codeInput?.isConnected) codeInput.focus();
      }, 90);
    }
  });
}

export function openAddCredentialsModal({
  openModal,
  showToast,
  lang = 'TR',
  items = [],
  outfits = [],
  photoMap = new Map(),
  onSuccess
}) {
  let busy = false;
  const profile = loadLocalProfile();
  openModal({
    title: localizedText(lang, 'Hesabına E-posta & Şifre Ekle', 'Add Email & Password'),
    subtitle: profile.username ? `@${profile.username}` : '',
    bodyHtml: `
      <div class="card" style="display:flex; flex-direction:column; gap:10px;">
        <p class="muted-note" style="margin:0; font-size:12.5px; line-height:1.45; color:var(--ink);">
          ${localizedText(
            lang,
            'Mevcut profilini, gönderilerini, takipçilerini ve mesajlarını kaybetmeden hesabına e-posta ve şifre ekle. E-postana gönderilecek 6 haneli kodla doğrulayınca kayıt tamamlanır.',
            'Add an email and password without losing your profile, posts, followers, or messages. Enter the 6-digit code sent to your email to finish.'
          )}
        </p>
        <div>
          <label class="auth-field-label" for="acEmailInput">${localizedText(lang, 'E-posta Adresi', 'Email Address')}</label>
          <input type="email" class="input-field" id="acEmailInput" placeholder="ornek@eposta.com" maxlength="160" autocomplete="email" autocapitalize="off" spellcheck="false" />
        </div>
        <div>
          <label class="auth-field-label" for="acPwInput">${localizedText(lang, 'Şifre (en az 6 karakter)', 'Password (min 6 characters)')}</label>
          ${authPasswordFieldHtml('acPwInput', localizedText(lang, 'En az 6 karakter', 'At least 6 characters'), 'new-password', lang)}
        </div>
        <div>
          <label class="auth-field-label" for="acPwConfirmInput">${localizedText(lang, 'Şifre Tekrar', 'Confirm Password')}</label>
          ${authPasswordFieldHtml('acPwConfirmInput', localizedText(lang, 'Şifreni tekrar gir', 'Re-enter password'), 'new-password', lang)}
        </div>
        <div id="acStatusBox" class="auth-status-banner error hidden"></div>
        ${authOAuthButtonsHtml('ac', lang)}
      </div>
    `,
    footerHtml: `
      <div class="auth-btn-row-nowrap">
        <button type="button" class="btn-secondary btn-sm" id="acCancelBtn" style="flex:1 1 0;">${localizedText(lang, 'Vazgeç', 'Cancel')}</button>
        <button type="button" class="btn-primary btn-sm" id="acSaveBtn" style="flex:1.2 1 0;">${svgIcon('key', 15)} <span>${localizedText(lang, 'Kaydet', 'Save')}</span></button>
      </div>
    `,
    onMount: (close, modalEl) => {
      bindAuthPasswordToggles(modalEl);
      const emailEl = modalEl.querySelector('#acEmailInput');
      const pwEl = modalEl.querySelector('#acPwInput');
      const pw2El = modalEl.querySelector('#acPwConfirmInput');
      const statusBox = modalEl.querySelector('#acStatusBox');
      const saveBtn = modalEl.querySelector('#acSaveBtn');
      const oauthBtns = [...modalEl.querySelectorAll('[data-oauth-provider]')];
      modalEl.querySelector('#acCancelBtn')?.addEventListener('click', () => { if (!busy) close(); });
      const showErr = (msg) => {
        if (!statusBox) return;
        statusBox.textContent = msg;
        statusBox.classList.remove('hidden');
      };
      oauthBtns.forEach((btn) => {
        btn.addEventListener('click', async () => {
          if (busy) return;
          const provider = btn.dataset.oauthProvider === 'facebook' ? 'facebook' : 'google';
          statusBox?.classList.add('hidden');
          busy = true;
          if (saveBtn) saveBtn.disabled = true;
          oauthBtns.forEach((b) => { b.disabled = true; });
          const origHtml = btn.innerHTML;
          btn.innerHTML = `<span class="spinner"></span> <span>${localizedText(lang, 'Bağlanıyor...', 'Connecting...')}</span>`;
          try {
            const res = await startOAuthSignInWithOtp({
              provider,
              preferredUsername: profile.username || '',
              profileDraft: profile,
              lang
            });
            if (res.status === 'redirected') return;
            busy = false;
            close();
            openOtpVerificationModal({
              challenge: res.challenge,
              openModal,
              showToast,
              lang,
              items,
              outfits,
              photoMap,
              onVerified: (savedProfile) => onSuccess?.(savedProfile)
            });
          } catch (err) {
            showErr(err?.message || localizedText(lang, 'Sosyal hesapla giriş tamamlanamadı.', 'Social sign-in failed.'));
            busy = false;
            if (saveBtn) saveBtn.disabled = false;
            oauthBtns.forEach((b) => { b.disabled = false; });
            btn.innerHTML = origHtml;
          }
        });
      });
      saveBtn?.addEventListener('click', async () => {
        if (busy) return;
        statusBox?.classList.add('hidden');
        const email = (emailEl?.value || '').trim().toLowerCase();
        const pw = pwEl?.value || '';
        const pw2 = pw2El?.value || '';
        if (!isValidAuthEmail(email)) {
          showErr(localizedText(lang, 'Lütfen geçerli bir e-posta adresi gir.', 'Please enter a valid email address.'));
          return;
        }
        const pwErr = validateAuthPassword(pw, pw2, lang);
        if (pwErr) {
          showErr(pwErr);
          return;
        }
        busy = true;
        saveBtn.disabled = true;
        saveBtn.textContent = localizedText(lang, 'Kod gönderiliyor...', 'Sending code...');
        try {
          const challenge = await startAddCredentialsWithOtp({ email, password: pw, confirmPassword: pw2, lang });
          busy = false;
          close();
          openOtpVerificationModal({
            challenge,
            openModal,
            showToast,
            lang,
            items,
            outfits,
            photoMap,
            onVerified: (savedProfile) => onSuccess?.(savedProfile)
          });
        } catch (err) {
          showErr(err?.message || localizedText(lang, 'Doğrulama kodu gönderilemedi.', 'Could not send verification code.'));
          busy = false;
          saveBtn.disabled = false;
          saveBtn.innerHTML = `${svgIcon('key', 15)} <span>${localizedText(lang, 'Kaydet', 'Save')}</span>`;
        }
      });
    }
  });
}

export function openUsernameRequiredModal({
  openModal,
  showToast,
  lang = 'TR',
  reasonText = '',
  items = [],
  outfits = [],
  photoMap = new Map(),
  initialMode = 'register',
  prefillUsername = '',
  profileDraft = null,
  onSuccess,
  onAccountChanged,
  onCancel
}) {
  const profile = profileDraft ? { ...loadLocalProfile(), ...profileDraft } : loadLocalProfile();
  const authState = getAuthAccountState();
  const alreadyLinked = authState.isEmailLinked;
  let mode = alreadyLinked ? 'register' : (initialMode === 'login' || initialMode === 'reset' ? initialMode : 'register');
  let busy = false;
  let resolved = false;
  let transitioningToOtp = false;
  let draftUsername = normalizeUsername(prefillUsername || profile.username || '');
  let draftEmail = '';
  let draftIdentifier = '';
  let resetSentSuccess = false;

  openModal({
    title: mode === 'login'
      ? localizedText(lang, 'Hesabına Giriş Yap', 'Sign In to Your Account')
      : (mode === 'reset'
        ? localizedText(lang, 'Şifre Sıfırlama', 'Reset Password')
        : (alreadyLinked
          ? localizedText(lang, 'Kullanıcı Adı Belirle', 'Choose Username')
          : localizedText(lang, 'Hesap Oluştur / Giriş Yap', 'Create Account / Sign In'))),
    onClose: () => {
      if (!resolved && !transitioningToOtp) {
        resolved = true;
        onCancel?.();
      }
    },
    bodyHtml: `<div id="urAuthMount" style="display:flex; flex-direction:column; gap:10px;"></div>`,
    footerHtml: `<div id="urAuthFooter" style="width:100%;"></div>`,
    onMount: (close, modalEl) => {
      preloadFirebaseAuthSdk();
      const mountEl = modalEl.querySelector('#urAuthMount');
      const footerEl = modalEl.querySelector('#urAuthFooter');
      const titleEl = modalEl.querySelector('.modal-title');

      const handoffToOtpModal = (challenge) => {
        transitioningToOtp = true;
        close();
        openOtpVerificationModal({
          challenge,
          openModal,
          showToast,
          lang,
          items,
          outfits,
          photoMap,
          onVerified: (savedProfile) => {
            resolved = true;
            onSuccess?.(savedProfile);
            onAccountChanged?.(savedProfile);
          },
          onCancel: () => {
            if (!resolved) {
              resolved = true;
              onCancel?.();
            }
          }
        });
      };

      const syncTitle = () => {
        if (!titleEl) return;
        if (mode === 'login') titleEl.textContent = localizedText(lang, 'Hesabına Giriş Yap', 'Sign In to Your Account');
        else if (mode === 'reset') titleEl.textContent = localizedText(lang, 'Şifre Sıfırlama', 'Reset Password');
        else if (alreadyLinked) titleEl.textContent = localizedText(lang, 'Kullanıcı Adı Belirle', 'Choose Username');
        else titleEl.textContent = localizedText(lang, 'Hesap Oluştur / Giriş Yap', 'Create Account / Sign In');
      };

      const renderMode = () => {
        syncTitle();
        if (!mountEl || !footerEl) return;
        const tabBarHtml = !alreadyLinked ? `
          <div class="seg-toggle" id="urModeTabs">
            <button type="button" class="seg-btn ${mode === 'register' ? 'active' : ''}" data-ur-mode="register">${localizedText(lang, 'Hesap Oluştur', 'Create Account')}</button>
            <button type="button" class="seg-btn ${mode === 'login' || mode === 'reset' ? 'active' : ''}" data-ur-mode="login">${localizedText(lang, 'Giriş Yap', 'Sign In')}</button>
          </div>
        ` : '';

        if (mode === 'register') {
          mountEl.innerHTML = `
            ${tabBarHtml}
            <div class="card" style="display:flex; flex-direction:column; gap:10px;">
              <p class="muted-note" style="margin:0; font-size:12.5px; line-height:1.45; color:var(--ink);">
                ${esc(reasonText || (alreadyLinked
                  ? localizedText(lang, 'Sosyal özellikleri kullanmak için benzersiz bir @kullanici_adi belirle.', 'Choose a unique @username to use social features.')
                  : localizedText(lang, 'Kullanıcı adın, e-postan ve şifrenle hesabını oluştur; e-postana gelecek 6 haneli kodla doğrulayıp tüm cihazlardan giriş yap.', 'Create your account with username, email & password, verify with the 6-digit email code, and sign in across all devices.')))}
              </p>
              <div>
                <label class="auth-field-label" for="urUsernameInput">${localizedText(lang, 'Kullanıcı Adı (@)', 'Username (@)')}</label>
                <div style="display:flex; gap:6px;">
                  <input type="text" class="input-field" id="urUsernameInput" value="${esc(draftUsername)}" placeholder="${localizedText(lang, 'kullanici_adi', 'username')}" maxlength="24" autocapitalize="off" spellcheck="false" style="flex:1;" />
                  <button type="button" class="btn-secondary btn-sm" id="urCheckUserBtn" style="white-space:nowrap;">${localizedText(lang, 'Kontrol Et', 'Check')}</button>
                </div>
                <div class="muted-note" id="urUserHint" style="font-size:11px; margin-top:4px;">${localizedText(lang, '3-24 karakter: küçük harf, rakam, _ veya .', '3-24 characters: lowercase letters, numbers, _ or .')}</div>
              </div>
              ${!alreadyLinked ? `
                <div>
                  <label class="auth-field-label" for="urEmailInput">${localizedText(lang, 'E-posta Adresi', 'Email Address')}</label>
                  <input type="email" class="input-field" id="urEmailInput" value="${esc(draftEmail)}" placeholder="ornek@eposta.com" maxlength="160" autocomplete="email" autocapitalize="off" spellcheck="false" />
                </div>
                <div>
                  <label class="auth-field-label" for="urPwInput">${localizedText(lang, 'Şifre (en az 6 karakter)', 'Password (min 6 characters)')}</label>
                  ${authPasswordFieldHtml('urPwInput', localizedText(lang, 'En az 6 karakter', 'At least 6 characters'), 'new-password', lang)}
                </div>
                <div>
                  <label class="auth-field-label" for="urPwConfirmInput">${localizedText(lang, 'Şifre Tekrar', 'Confirm Password')}</label>
                  ${authPasswordFieldHtml('urPwConfirmInput', localizedText(lang, 'Şifreni tekrar gir', 'Re-enter password'), 'new-password', lang)}
                </div>
              ` : `
                <div class="auth-status-banner">
                  ${svgIcon('mail', 14)} ${localizedText(lang, 'Bağlı e-posta:', 'Linked email:')} <strong>${esc(authState.email)}</strong>
                </div>
              `}
              <div id="urErrorBox" class="auth-status-banner error hidden"></div>
              ${!alreadyLinked ? `
                ${authOAuthButtonsHtml('urReg', lang)}
                <button type="button" class="auth-inline-link" id="urSwitchToLoginLink">
                  ${localizedText(lang, 'Hesabın var mı? Giriş Yap', 'Already have an account? Sign In')}
                </button>
              ` : ''}
            </div>
          `;
          footerEl.innerHTML = `
            <div class="auth-btn-row-nowrap">
              <button type="button" class="btn-secondary btn-sm" id="urCancelBtn" style="flex:0.9 1 0;">${localizedText(lang, 'Vazgeç', 'Cancel')}</button>
              <button type="button" class="btn-primary btn-sm" id="urSaveBtn" style="flex:1.3 1 0;">${alreadyLinked ? localizedText(lang, 'Kaydet', 'Save') : localizedText(lang, 'Hesap Oluştur', 'Create Account')}</button>
            </div>
          `;
          bindAuthPasswordToggles(mountEl);

          const inp = mountEl.querySelector('#urUsernameInput');
          const userHint = mountEl.querySelector('#urUserHint');
          const emailInp = mountEl.querySelector('#urEmailInput');
          const pwInp = mountEl.querySelector('#urPwInput');
          const pw2Inp = mountEl.querySelector('#urPwConfirmInput');
          const errBox = mountEl.querySelector('#urErrorBox');
          const saveBtn = footerEl.querySelector('#urSaveBtn');
          const regOauthBtns = [...mountEl.querySelectorAll('[data-oauth-provider]')];

          const showErr = (msg) => {
            if (!errBox) return;
            errBox.textContent = msg;
            errBox.classList.remove('hidden');
          };

          regOauthBtns.forEach((btn) => {
            btn.addEventListener('click', async () => {
              if (busy) return;
              const provider = btn.dataset.oauthProvider === 'facebook' ? 'facebook' : 'google';
              errBox?.classList.add('hidden');
              busy = true;
              if (saveBtn) saveBtn.disabled = true;
              regOauthBtns.forEach((b) => { b.disabled = true; });
              const origHtml = btn.innerHTML;
              btn.innerHTML = `<span class="spinner"></span> <span>${localizedText(lang, 'Bağlanıyor...', 'Connecting...')}</span>`;
              try {
                const res = await startOAuthSignInWithOtp({
                  provider,
                  preferredUsername: normalizeUsername(inp?.value || draftUsername || ''),
                  profileDraft: profile,
                  lang
                });
                if (res.status === 'redirected') return;
                busy = false;
                handoffToOtpModal(res.challenge);
              } catch (err) {
                showErr(err?.message || localizedText(lang, 'Sosyal hesapla giriş tamamlanamadı.', 'Social sign-in failed.'));
                busy = false;
                if (saveBtn) saveBtn.disabled = false;
                regOauthBtns.forEach((b) => { b.disabled = false; });
                btn.innerHTML = origHtml;
              }
            });
          });

          inp?.addEventListener('input', () => {
            inp.value = normalizeUsername(inp.value);
            draftUsername = inp.value;
            if (userHint) {
              userHint.style.color = '';
              userHint.textContent = localizedText(lang, '3-24 karakter: küçük harf, rakam, _ veya .', '3-24 characters: lowercase letters, numbers, _ or .');
            }
          });
          emailInp?.addEventListener('input', () => { draftEmail = emailInp.value; });

          mountEl.querySelector('#urCheckUserBtn')?.addEventListener('click', async () => {
            const uname = normalizeUsername(inp?.value || '');
            if (!isValidUsername(uname)) {
              if (userHint) {
                userHint.style.color = 'var(--danger-vivid, #DC2626)';
                userHint.textContent = localizedText(lang, 'Geçersiz format (3-24 karakter: a-z, 0-9, _, .)', 'Invalid format (3-24 chars)');
              }
              return;
            }
            const modCheck = validateUsernameModeration(uname, lang);
            if (!modCheck.allowed) {
              if (userHint) {
                userHint.style.color = 'var(--danger-vivid, #DC2626)';
                userHint.textContent = modCheck.message;
              }
              return;
            }
            try {
              const avail = await checkUsernameAvailable(uname);
              if (userHint) {
                userHint.style.color = avail ? 'var(--olive, #4D7C0F)' : 'var(--danger-vivid, #DC2626)';
                userHint.textContent = avail
                  ? localizedText(lang, `@${uname} kullanılabilir!`, `@${uname} is available!`)
                  : localizedText(lang, `@${uname} zaten alınmış.`, `@${uname} is already taken.`);
              }
            } catch (e) {
              if (userHint) {
                userHint.style.color = 'var(--danger-vivid, #DC2626)';
                userHint.textContent = e?.message || 'Hata';
              }
            }
          });

          mountEl.querySelector('#urSwitchToLoginLink')?.addEventListener('click', () => {
            if (busy) return;
            mode = 'login';
            renderMode();
          });

          footerEl.querySelector('#urCancelBtn')?.addEventListener('click', () => {
            if (busy) return;
            close();
            if (!resolved) {
              resolved = true;
              onCancel?.();
            }
          });

          saveBtn?.addEventListener('click', async () => {
            if (busy) return;
            errBox?.classList.add('hidden');
            const uname = normalizeUsername(inp?.value || '');
            if (!isValidUsername(uname)) {
              showErr(localizedText(lang, 'Geçerli bir kullanıcı adı gir (en az 3 karakter: a-z, 0-9, _, .).', 'Enter a valid username (3-24 chars: a-z, 0-9, _, .).'));
              return;
            }
            const modCheck = validateUsernameModeration(uname, lang);
            if (!modCheck.allowed) {
              showErr(modCheck.message);
              return;
            }
            const emailVal = (emailInp?.value || '').trim().toLowerCase();
            const pwVal = pwInp?.value || '';
            const pw2Val = pw2Inp?.value || '';
            if (!alreadyLinked) {
              if (!isValidAuthEmail(emailVal)) {
                showErr(localizedText(lang, 'Lütfen geçerli bir e-posta adresi gir.', 'Please enter a valid email address.'));
                return;
              }
              const pwErr = validateAuthPassword(pwVal, pw2Val, lang);
              if (pwErr) {
                showErr(pwErr);
                return;
              }
            }
            busy = true;
            saveBtn.disabled = true;
            saveBtn.textContent = alreadyLinked
              ? localizedText(lang, 'Kaydediliyor...', 'Saving...')
              : localizedText(lang, 'Kod gönderiliyor...', 'Sending code...');
            try {
              const res = await startRegisterWithOtp({
                profileDraft: profile,
                username: uname,
                email: emailVal,
                password: pwVal,
                confirmPassword: pw2Val,
                items,
                outfits,
                photoMap,
                lang
              });
              busy = false;
              if (res.status === 'completed') {
                resolved = true;
                showToast(localizedText(lang, `@${res.profile.username} hesabın hazır!`, `@${res.profile.username} account ready!`));
                close();
                onSuccess?.(res.profile);
                onAccountChanged?.(res.profile);
              } else {
                handoffToOtpModal(res.challenge);
              }
            } catch (err) {
              showErr(err?.message || localizedText(lang, 'Hesap oluşturulamadı.', 'Could not create account.'));
              busy = false;
              saveBtn.disabled = false;
              saveBtn.textContent = alreadyLinked ? localizedText(lang, 'Kaydet', 'Save') : localizedText(lang, 'Hesap Oluştur', 'Create Account');
            }
          });
        } else if (mode === 'login') {
          mountEl.innerHTML = `
            ${tabBarHtml}
            <div class="card" style="display:flex; flex-direction:column; gap:10px;">
              <p class="muted-note" style="margin:0; font-size:12.5px; line-height:1.45; color:var(--ink);">
                ${localizedText(
                  lang,
                  'Kullanıcı adın (veya e-posta adresin) ve şifrenle giriş yap; ardından e-postana gelen 6 haneli kodla oturumunu onayla. Bu cihazdaki dolap kıyafetlerin silinmez.',
                  'Sign in with your username (or email) and password, then confirm with the 6-digit code sent to your email. Local garments remain untouched.'
                )}
              </p>
              <div>
                <label class="auth-field-label" for="urLoginIdInput">${localizedText(lang, 'Kullanıcı Adı veya E-posta', 'Username or Email')}</label>
                <input type="text" class="input-field" id="urLoginIdInput" value="${esc(draftIdentifier)}" placeholder="${localizedText(lang, '@kullanici_adi veya e-posta', '@username or email')}" maxlength="160" autocomplete="username" autocapitalize="off" spellcheck="false" />
              </div>
              <div>
                <label class="auth-field-label" for="urLoginPwInput">${localizedText(lang, 'Şifre', 'Password')}</label>
                ${authPasswordFieldHtml('urLoginPwInput', localizedText(lang, 'Şifreni gir', 'Enter your password'), 'current-password', lang)}
              </div>
              <div style="display:flex; justify-content:space-between; align-items:center; gap:8px; flex-wrap:wrap;">
                <button type="button" class="auth-inline-link" id="urForgotPwLink">${localizedText(lang, 'Şifremi Unuttum', 'Forgot Password?')}</button>
                <button type="button" class="auth-inline-link" id="urSwitchToRegLink">${localizedText(lang, 'Yeni Hesap Oluştur', 'Create New Account')}</button>
              </div>
              <div id="urLoginErrBox" class="auth-status-banner error hidden"></div>
              ${authOAuthButtonsHtml('urLogin', lang)}
            </div>
          `;
          footerEl.innerHTML = `
            <div class="auth-btn-row-nowrap">
              <button type="button" class="btn-secondary btn-sm" id="urCancelBtn" style="flex:0.95 1 0;">${localizedText(lang, 'Vazgeç', 'Cancel')}</button>
              <button type="button" class="btn-primary btn-sm" id="urLoginSubmitBtn" style="flex:1.25 1 0;">${svgIcon('login', 15)} <span>${localizedText(lang, 'Giriş Yap', 'Sign In')}</span></button>
            </div>
          `;
          bindAuthPasswordToggles(mountEl);

          const idInp = mountEl.querySelector('#urLoginIdInput');
          const pwInp = mountEl.querySelector('#urLoginPwInput');
          const errBox = mountEl.querySelector('#urLoginErrBox');
          const submitBtn = footerEl.querySelector('#urLoginSubmitBtn');
          const loginOauthBtns = [...mountEl.querySelectorAll('[data-oauth-provider]')];

          loginOauthBtns.forEach((btn) => {
            btn.addEventListener('click', async () => {
              if (busy) return;
              const provider = btn.dataset.oauthProvider === 'facebook' ? 'facebook' : 'google';
              errBox?.classList.add('hidden');
              busy = true;
              if (submitBtn) submitBtn.disabled = true;
              loginOauthBtns.forEach((b) => { b.disabled = true; });
              const origHtml = btn.innerHTML;
              btn.innerHTML = `<span class="spinner"></span> <span>${localizedText(lang, 'Bağlanıyor...', 'Connecting...')}</span>`;
              try {
                const res = await startOAuthSignInWithOtp({
                  provider,
                  preferredUsername: '',
                  profileDraft: null,
                  lang
                });
                if (res.status === 'redirected') return;
                busy = false;
                handoffToOtpModal(res.challenge);
              } catch (err) {
                if (errBox) {
                  errBox.textContent = err?.message || localizedText(lang, 'Sosyal hesapla giriş tamamlanamadı.', 'Social sign-in failed.');
                  errBox.classList.remove('hidden');
                }
                busy = false;
                if (submitBtn) submitBtn.disabled = false;
                loginOauthBtns.forEach((b) => { b.disabled = false; });
                btn.innerHTML = origHtml;
              }
            });
          });

          idInp?.addEventListener('input', () => { draftIdentifier = idInp.value; });
          mountEl.querySelector('#urForgotPwLink')?.addEventListener('click', () => {
            if (busy) return;
            resetSentSuccess = false;
            mode = 'reset';
            renderMode();
          });
          mountEl.querySelector('#urSwitchToRegLink')?.addEventListener('click', () => {
            if (busy) return;
            mode = 'register';
            renderMode();
          });
          footerEl.querySelector('#urCancelBtn')?.addEventListener('click', () => {
            if (busy) return;
            close();
            if (!resolved) {
              resolved = true;
              onCancel?.();
            }
          });
          const doLogin = async () => {
            if (busy) return;
            errBox?.classList.add('hidden');
            const idVal = (idInp?.value || '').trim();
            const pwVal = pwInp?.value || '';
            if (!idVal) {
              if (errBox) {
                errBox.textContent = localizedText(lang, 'Lütfen kullanıcı adını veya e-posta adresini gir.', 'Please enter your username or email.');
                errBox.classList.remove('hidden');
              }
              return;
            }
            if (!pwVal) {
              if (errBox) {
                errBox.textContent = localizedText(lang, 'Lütfen şifreni gir.', 'Please enter your password.');
                errBox.classList.remove('hidden');
              }
              return;
            }
            busy = true;
            if (submitBtn) {
              submitBtn.disabled = true;
              submitBtn.textContent = localizedText(lang, 'Doğrulanıyor...', 'Checking...');
            }
            try {
              const challenge = await startSignInWithOtp({ identifier: idVal, password: pwVal, lang });
              busy = false;
              handoffToOtpModal(challenge);
            } catch (err) {
              if (errBox) {
                errBox.textContent = err?.message || localizedText(lang, 'Giriş yapılamadı.', 'Sign in failed.');
                errBox.classList.remove('hidden');
              }
              busy = false;
              if (submitBtn) {
                submitBtn.disabled = false;
                submitBtn.innerHTML = `${svgIcon('login', 15)} <span>${localizedText(lang, 'Giriş Yap', 'Sign In')}</span>`;
              }
            }
          };
          submitBtn?.addEventListener('click', doLogin);
          pwInp?.addEventListener('keydown', (e) => { if (e.key === 'Enter') doLogin(); });
        } else {
          mountEl.innerHTML = `
            <div class="card" style="display:flex; flex-direction:column; gap:10px;">
              <p class="muted-note" style="margin:0; font-size:12.5px; line-height:1.45; color:var(--ink);">
                ${localizedText(
                  lang,
                  'Hesabına kayıtlı e-posta adresini veya kullanıcı adını yaz; şifre sıfırlama bağlantısını hemen e-postana gönderelim.',
                  'Enter your email address or username and we will send a password reset link to your email.'
                )}
              </p>
              <div>
                <label class="auth-field-label" for="urResetIdInput">${localizedText(lang, 'E-posta veya Kullanıcı Adı', 'Email or Username')}</label>
                <input type="text" class="input-field" id="urResetIdInput" value="${esc(draftIdentifier)}" placeholder="${localizedText(lang, 'ornek@eposta.com veya @kullanici_adi', 'email@example.com or @username')}" maxlength="160" autocapitalize="off" spellcheck="false" />
              </div>
              ${resetSentSuccess ? `
                <div class="auth-status-banner success" id="urResetSuccessBox">
                  ${localizedText(
                    lang,
                    'Eğer bu bilgilere bağlı bir hesap varsa şifre sıfırlama bağlantısı kayıtlı e-posta adresine gönderildi. Gelen kutunu ve spam klasörünü kontrol et.',
                    'If an account matches these details, a password reset link has been sent to the registered email address. Please check your inbox and spam folder.'
                  )}
                </div>
              ` : ''}
              <div id="urResetErrBox" class="auth-status-banner error hidden"></div>
            </div>
          `;
          footerEl.innerHTML = `
            <div class="auth-btn-row-nowrap">
              <button type="button" class="btn-secondary btn-sm" id="urBackLoginBtn" style="flex:0.95 1 0;">${localizedText(lang, 'Girişe Dön', 'Back')}</button>
              <button type="button" class="btn-primary btn-sm" id="urSendResetBtn" style="flex:1.35 1 0;">${svgIcon('mail', 15)} <span>${localizedText(lang, 'Bağlantı Gönder', 'Send Link')}</span></button>
            </div>
          `;
          const idInp = mountEl.querySelector('#urResetIdInput');
          const errBox = mountEl.querySelector('#urResetErrBox');
          const sendBtn = footerEl.querySelector('#urSendResetBtn');

          idInp?.addEventListener('input', () => { draftIdentifier = idInp.value; });
          footerEl.querySelector('#urBackLoginBtn')?.addEventListener('click', () => {
            if (busy) return;
            mode = 'login';
            renderMode();
          });
          sendBtn?.addEventListener('click', async () => {
            if (busy) return;
            errBox?.classList.add('hidden');
            const idVal = (idInp?.value || '').trim();
            if (!idVal) {
              if (errBox) {
                errBox.textContent = localizedText(lang, 'Lütfen e-posta adresini veya kullanıcı adını gir.', 'Please enter your email or username.');
                errBox.classList.remove('hidden');
              }
              return;
            }
            busy = true;
            sendBtn.disabled = true;
            sendBtn.textContent = localizedText(lang, 'Gönderiliyor...', 'Sending...');
            try {
              await requestCrossPlatformPasswordReset({ identifier: idVal, lang });
              resetSentSuccess = true;
              busy = false;
              showToast(localizedText(
                lang,
                'İstek alındı. Gelen kutunu ve spam klasörünü kontrol et.',
                'Request received. Check your inbox and spam folder.'
              ));
              renderMode();
            } catch (err) {
              if (errBox) {
                errBox.textContent = err?.message || localizedText(lang, 'Sıfırlama bağlantısı gönderilemedi.', 'Could not send reset link.');
                errBox.classList.remove('hidden');
              }
              busy = false;
              sendBtn.disabled = false;
              sendBtn.innerHTML = `${svgIcon('mail', 15)} <span>${localizedText(lang, 'Bağlantı Gönder', 'Send Link')}</span>`;
            }
          });
        }

        mountEl.querySelectorAll('[data-ur-mode]').forEach((btn) => {
          btn.addEventListener('click', () => {
            if (busy) return;
            const next = btn.dataset.urMode;
            if (next && next !== mode) {
              mode = next;
              renderMode();
            }
          });
        });
      };

      renderMode();
    }
  });
}

export function openAccountSignInModal(opts = {}) {
  openUsernameRequiredModal({ ...opts, initialMode: opts.initialMode || 'login' });
}

export function renderAccountSecurityCardHtml({ profile, authState, lang = 'TR', idPrefix = 'acc' }) {
  const hasUser = Boolean(normalizeUsername(profile?.username || ''));
  const isLinked = Boolean(authState?.isEmailLinked);
  if (isLinked) {
    return `
      <div class="card" style="background:var(--secondary); display:flex; flex-direction:column; gap:8px;" id="${esc(idPrefix)}AccountCard">
        <div style="display:flex; align-items:center; justify-content:space-between; gap:8px;">
          <strong style="font-size:13.5px; display:flex; align-items:center; gap:6px;">
            <span style="color:var(--accent); display:inline-flex;">${svgIcon('verified', 16)}</span>
            ${localizedText(lang, 'Hesap & Oturum', 'Account & Session')}
          </strong>
          <span class="chip-pill compact selected">${localizedText(lang, 'Doğrulandı', 'Verified')}</span>
        </div>
        <div style="display:flex; flex-direction:column; gap:2px;">
          ${hasUser ? `<span style="font-size:13px; font-weight:700; color:var(--accent);">@${esc(profile.username)}</span>` : ''}
          <span class="muted-note" style="font-size:12px;">${esc(authState.email)}</span>
          <span class="muted-note" style="font-size:11px;">${localizedText(lang, 'PC, Web ve Android\'den kullanıcı adı veya e-posta + 6 haneli doğrulama koduyla güvenle giriş yapabilirsin.', 'Sign in securely across PC, Web, and Android with your username or email + 6-digit verification code.')}</span>
        </div>
        <button type="button" class="btn-danger-outline btn-sm" id="${esc(idPrefix)}SignOutBtn" style="width:100%; white-space:nowrap;">
          ${svgIcon('logout', 15)} <span>${localizedText(lang, 'Çıkış Yap / Hesap Değiştir', 'Sign Out / Switch Account')}</span>
        </button>
        <button type="button" class="btn-danger-outline btn-sm" id="${esc(idPrefix)}DeleteAccBtn" style="width:100%; white-space:nowrap; opacity:0.92;">
          ${svgIcon('deleteOutline', 15)} <span>${localizedText(lang, 'Hesabımı Kalıcı Olarak Sil', 'Permanently Delete Account')}</span>
        </button>
      </div>
    `;
  }
  if (hasUser) {
    return `
      <div class="card" style="background:var(--accent-soft); border-color:var(--accent); display:flex; flex-direction:column; gap:8px;" id="${esc(idPrefix)}AccountCard">
        <strong style="font-size:13.5px; display:flex; align-items:center; gap:6px;">
          <span style="color:var(--accent); display:inline-flex;">${svgIcon('key', 16)}</span>
          ${localizedText(lang, 'Hesabına E-posta & Şifre Ekle', 'Add Email & Password to Account')}
        </strong>
        <p class="muted-note" style="margin:0; font-size:12px; line-height:1.45; color:var(--ink);">
          ${localizedText(
            lang,
            `@${esc(profile.username)} profilini, gönderilerini, takipçilerini ve mesajlarını kaybetmeden şifreyle koru; PC, Web ve Android'den aynı hesabına giriş yap.`,
            `Protect @${esc(profile.username)} without losing posts, followers, or DMs and sign in across PC, Web, and Android.`
          )}
        </p>
        <button type="button" class="btn-primary btn-sm" id="${esc(idPrefix)}AddCredsBtn" style="width:100%; white-space:nowrap;">
          ${svgIcon('key', 15)} <span>${localizedText(lang, 'Hesabına E-posta & Şifre Ekle', 'Add Email & Password')}</span>
        </button>
        <button type="button" class="btn-secondary btn-sm" id="${esc(idPrefix)}SignInBtn" style="width:100%; white-space:nowrap;">
          ${svgIcon('login', 15)} <span>${localizedText(lang, 'Başka Hesaba Giriş Yap', 'Sign In to Another Account')}</span>
        </button>
        <button type="button" class="btn-danger-outline btn-sm" id="${esc(idPrefix)}DeleteAccBtn" style="width:100%; white-space:nowrap;">
          ${svgIcon('deleteOutline', 15)} <span>${localizedText(lang, 'Hesabımı Kalıcı Olarak Sil', 'Permanently Delete Account')}</span>
        </button>
      </div>
    `;
  }
  return `
    <div class="card" style="background:var(--secondary); display:flex; flex-direction:column; gap:8px;" id="${esc(idPrefix)}AccountCard">
      <strong style="font-size:13.5px; display:flex; align-items:center; gap:6px;">
        <span style="color:var(--accent); display:inline-flex;">${svgIcon('person', 16)}</span>
        ${localizedText(lang, 'Hesap & Giriş', 'Account & Sign In')}
      </strong>
      <p class="muted-note" style="margin:0; font-size:12px; line-height:1.45;">
        ${localizedText(
          lang,
          'Kullanıcı adı ve şifreyle hesap oluştur veya başka cihazdaki hesabına hemen giriş yap.',
          'Create an account with username & password, or sign in to your account from another device.'
        )}
      </p>
      <div class="auth-btn-row-nowrap">
        <button type="button" class="btn-primary btn-sm" id="${esc(idPrefix)}CreateAccBtn" style="flex:1 1 0;">${svgIcon('personAdd', 15)} <span>${localizedText(lang, 'Hesap Oluştur', 'Create Account')}</span></button>
        <button type="button" class="btn-secondary btn-sm" id="${esc(idPrefix)}SignInBtn" style="flex:1 1 0;">${svgIcon('login', 15)} <span>${localizedText(lang, 'Giriş Yap', 'Sign In')}</span></button>
      </div>
    </div>
  `;
}

export function bindAccountSecurityCardEvents({
  root,
  idPrefix = 'acc',
  openModal,
  showToast,
  lang = 'TR',
  appState = {},
  photoMap = new Map(),
  onRefresh,
  onAccountChanged
}) {
  if (!root) return;

  root.querySelector(`#${idPrefix}AddCredsBtn`)?.addEventListener('click', () => {
    openAddCredentialsModal({
      openModal,
      showToast,
      lang,
      items: appState.items || [],
      outfits: appState.outfits || [],
      photoMap,
      onSuccess: () => {
        onRefresh?.();
        onAccountChanged?.();
      }
    });
  });
  root.querySelector(`#${idPrefix}CreateAccBtn`)?.addEventListener('click', () => {
    openUsernameRequiredModal({
      openModal,
      showToast,
      lang,
      items: appState.items || [],
      outfits: appState.outfits || [],
      photoMap,
      initialMode: 'register',
      onSuccess: () => onRefresh?.(),
      onAccountChanged: () => onAccountChanged?.()
    });
  });
  root.querySelector(`#${idPrefix}SignInBtn`)?.addEventListener('click', () => {
    openAccountSignInModal({
      openModal,
      showToast,
      lang,
      items: appState.items || [],
      outfits: appState.outfits || [],
      photoMap,
      initialMode: 'login',
      onSuccess: () => onRefresh?.(),
      onAccountChanged: () => onAccountChanged?.()
    });
  });
  root.querySelector(`#${idPrefix}SignOutBtn`)?.addEventListener('click', async () => {
    const ok = window.confirm(localizedText(
      lang,
      'Sosyal hesabından çıkış yapılsın mı? Bu cihazdaki yerel dolap kıyafetlerin ve kombinlerin silinmez.',
      'Sign out of your social account? Your local wardrobe clothes and outfits on this device will stay safe.'
    ));
    if (!ok) return;
    await signOutCrossPlatformAccount();
    showToast(localizedText(lang, 'Hesaptan çıkış yapıldı.', 'Signed out of account.'));
    onRefresh?.();
    onAccountChanged?.();
  });
  root.querySelector(`#${idPrefix}DeleteAccBtn`)?.addEventListener('click', () => {
    openDeleteAccountModal({
      openModal,
      showToast,
      lang,
      onDeleted: () => {
        onRefresh?.();
        onAccountChanged?.();
      }
    });
  });
}

export function requireUsernameOrPrompt(ctx = {}, reasonText = '') {
  const cur = loadLocalProfile();
  if (isValidUsername(cur.username)) return Promise.resolve(true);
  const { openModal, showToast, lang = 'TR', appState = {}, items, outfits, photoMap = new Map(), onProfileUpdated, onAccountChanged } = ctx;
  if (!openModal) return Promise.resolve(false);
  return new Promise((resolve) => {
    openUsernameRequiredModal({
      openModal,
      showToast: showToast || (() => {}),
      lang,
      reasonText,
      items: items || appState.items || [],
      outfits: outfits || appState.outfits || [],
      photoMap,
      onSuccess: (saved) => {
        onProfileUpdated?.(saved);
        onAccountChanged?.(saved);
        resolve(true);
      },
      onCancel: () => resolve(false)
    });
  });
}

export function profileIconButtonHtml(id, profile) {
  const safe = safeImgSrc(profile?.avatarThumbBase64 || profile?.avatarBase64 || '');
  const hasUser = Boolean(profile?.username);
  return `
    <button type="button" class="profile-icon-btn" id="${esc(id)}" title="Profil & Sosyal" aria-label="Profil">
      ${safe
        ? `<img src="${safe}" alt="Profil" />`
        : `<span class="profile-icon-inner">${svgIcon('person', 20)}</span>`}
      ${hasUser ? '' : '<span class="profile-dot-badge" aria-hidden="true"></span>'}
    </button>
  `;
}

// ==========================================
// 1) 24-HOUR HOURLY FORECAST MODAL
// ==========================================

export function openHourlyWeatherModal({ openModal, day, locationLabel, lang }) {
  if (!day) return;
  const hours = day.hourly || [];
  trackFeature('hourly_weather', day.condition || 'COOL');
  openModal({
    panelClass: 'hourly-dialog',
    title: localizedText(lang, `24 Saatlik Hava Durumu · ${day.label}`, `24-Hour Forecast · ${day.label}`),
    headerLeftHtml: `<span class="hourly-clock">${svgIcon('schedule', 20)}</span>`,
    subtitle: `${locationLabel} · ${day.dateText} · ${day.minTempC}° / ${day.maxTempC}°C`,
    bodyHtml: `
      <div class="hour-strip">${hours.map((h, i) => {
        const weather = WEATHER_CONDITIONS[h.condition] || WEATHER_CONDITIONS.COOL;
        return `<button type="button" class="hour-tile ${h.isCurrentHour ? 'hourly-now' : ''}" data-hour="${i}">
          <span>${esc(h.timeLabel)}</span><span class="hourly-emoji">${weather.emoji}</span><strong>${h.tempC}°</strong>
        </button>`;
      }).join('')}</div>
      <div class="hourly-list">${hours.map((h, i) => {
        const weather = WEATHER_CONDITIONS[h.condition] || WEATHER_CONDITIONS.COOL;
        const hint = localizedText(lang, weather.trHint, weather.enHint, null, null, null, weather.zhHint);
        return `<div class="hourly-row ${h.isCurrentHour ? 'hourly-now' : ''}" data-hour-row="${i}">
          <strong>${esc(h.timeLabel)}</strong><span class="hourly-emoji">${weather.emoji}</span>
          <div class="hourly-temps"><div><strong>${h.tempC}°C (${localizedText(lang, 'His', 'Feels')}: ${h.feelsLikeC}°)</strong>
            ${h.isCurrentHour ? `<span class="hourly-now-pill">${localizedText(lang, 'Şu an', 'Now')}</span>` : ''}</div>
            <small title="${esc(hint)}">${esc(hint)}</small></div>
          <div class="hourly-metrics"><span>${svgIcon('waterDrop', 12)} ${h.rainProb}%</span>
            <span>${svgIcon('air', 12)} ${h.windKmh} ${lang === 'TR' ? 'km/sa' : 'km/h'}</span></div>
        </div>`;
      }).join('')}</div>`,
    onMount: (_, modal) => {
      modal.querySelector('.hour-strip').addEventListener('click', (event) => {
        const tile = event.target.closest('[data-hour]');
        if (tile) modal.querySelector(`[data-hour-row="${tile.dataset.hour}"]`).scrollIntoView({block: 'nearest'});
      });
    }
  });
}

// ==========================================
// 2) GARMENT SHARE LINK + INLINE USERNAME CALLOUT
// ==========================================

export async function openShareGarmentModal({
  item,
  photoMap,
  openModal,
  showToast,
  lang,
  S,
  items,
  outfits,
  onProfileUpdated
}) {
  if (!item) return;
  let profile = loadLocalProfile();
  let shared = null;
  const st = S();

  openModal({
    title: localizedText(lang, 'Kıyafeti Paylaş', 'Share Garment'),
    subtitle: item.name || displaySubCategory(item.subCategory, lang),
    bodyHtml: `
      <div id="sgLoading" class="card" style="text-align:center; padding:26px 14px;">
        <div class="muted-note">${localizedText(lang, 'Paylaşım linki hazırlanıyor...', 'Creating shareable link...')}</div>
      </div>
      <div id="sgContent" style="display:none; flex-direction:column; gap:12px;"></div>
    `,
    footerHtml: `<button type="button" class="btn-secondary" id="sgCloseBtn" style="width:100%;">${esc(st.close)}</button>`,
    onMount: async (close, modalEl) => {
      modalEl.querySelector('#sgCloseBtn')?.addEventListener('click', close);
      const loadingEl = modalEl.querySelector('#sgLoading');
      const contentEl = modalEl.querySelector('#sgContent');

      const renderSharedBody = () => {
        if (!shared) return;
        const link = buildShareItemUrl(shared.shareId);
        const hasUsername = Boolean(normalizeUsername(profile.username));
        const photoUrl = safeImgSrc(shared.photos?.[0] || '');
        const ownerTag = hasUsername ? `@${shared.ownerUsername}` : (shared.ownerDisplayName || localizedText(lang, 'İsimsiz Kullanıcı', 'Anonymous'));

        contentEl.innerHTML = `
          <div class="card" style="display:flex; gap:12px; align-items:center;">
            ${photoUrl ? `<img src="${photoUrl}" alt="${esc(shared.name)}" style="width:72px; height:72px; border-radius:12px; object-fit:contain; background:#fff; border:1px solid var(--border); flex-shrink:0;" />` : ''}
            <div style="min-width:0; flex:1;">
              <strong style="font-size:15px; display:block; white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${esc(shared.name)}</strong>
              <div style="display:flex; align-items:center; gap:6px; margin-top:6px;">
                ${avatarCircleHtml(profile.avatarThumbBase64 || profile.avatarBase64, ownerTag, 24)}
                <span style="font-size:12px; font-weight:600; color:var(--accent);">${esc(ownerTag)}</span>
              </div>
              <div class="muted-note" style="font-size:11px; margin-top:4px;">${esc(displayCategory(shared.category, lang))} · ${esc(displaySubCategory(shared.subCategory, lang))}</div>
            </div>
          </div>

          <div class="card" style="background:var(--secondary); display:flex; flex-direction:column; gap:8px;">
            <span class="muted-note" style="font-size:11px; font-weight:600;">${localizedText(lang, 'Paylaşım Bağlantısı (Web & Mobil Uygulamada Açılır)', 'Share Link (Opens in Web & Mobile App)')}</span>
            <input type="text" class="input-field" id="sgLinkInput" readonly value="${esc(link)}" style="font-size:12px;" />
            <div class="btn-row">
              <button type="button" class="btn-secondary btn-sm" id="sgCopyBtn">${svgIcon('contentCopy', 15)} ${localizedText(lang, 'Kopyala', 'Copy')}</button>
              <button type="button" class="btn-primary btn-sm" id="sgNativeShareBtn">${svgIcon('share', 15)} ${localizedText(lang, 'Paylaş', 'Share')}</button>
            </div>
          </div>

          ${!hasUsername ? `
            <div class="share-username-callout" id="sgQuickUserBox">
              <div style="display:flex; align-items:center; gap:8px;">
                <span style="color:var(--accent);">${svgIcon('personAdd', 18)}</span>
                <strong style="font-size:13px;">${localizedText(lang, 'Henüz bir kullanıcı adın yok', 'No username yet')}</strong>
              </div>
              <p class="muted-note" style="margin:4px 0 8px; font-size:12px;">
                ${localizedText(lang, 'Arkadaşlarının bu parçayı senden geldiğini görebilmesi için hemen kullanıcı adı oluşturabilirsin.', 'Create a username right now so friends see this garment comes from you.')}
              </p>
              <button type="button" class="btn-accent-outline btn-sm" id="sgRevealQuickUserBtn" style="width:100%;">${svgIcon('personAdd', 15)} ${localizedText(lang, 'Hemen Kullanıcı Adı Oluştur', 'Create Username Now')}</button>
              <div id="sgQuickUserForm" style="display:none; margin-top:10px; flex-direction:column; gap:8px;">
                <input type="text" class="input-field" id="sgQuickUserInput" placeholder="${localizedText(lang, 'örn: kerem_style', 'e.g. alex_style')}" maxlength="24" autocapitalize="off" spellcheck="false" />
                <div class="muted-note" id="sgQuickUserHint" style="font-size:11px;">${localizedText(lang, '3-24 karakter: küçük harf, rakam, _ veya .', '3-24 chars: lowercase letters, numbers, _ or .')}</div>
                <button type="button" class="btn-primary btn-sm" id="sgQuickUserSaveBtn">${svgIcon('check', 15)} ${localizedText(lang, 'Oluştur ve Linke Ekle', 'Create & Attach to Link')}</button>
              </div>
            </div>
          ` : ''}
        `;

        contentEl.querySelector('#sgCopyBtn')?.addEventListener('click', async () => {
          try {
            await navigator.clipboard.writeText(link);
            showToast(localizedText(lang, 'Link panoya kopyalandı', 'Link copied to clipboard'));
          } catch {
            contentEl.querySelector('#sgLinkInput')?.select();
            showToast(link);
          }
        });

        contentEl.querySelector('#sgNativeShareBtn')?.addEventListener('click', async () => {
          if (navigator.share) {
            try {
              await navigator.share({ title: shared.name, text: `${shared.name} - Dolabım`, url: link });
              return;
            } catch {
              // user cancelled or unsupported -> fallback copy
            }
          }
          try {
            await navigator.clipboard.writeText(link);
            showToast(localizedText(lang, 'Link panoya kopyalandı', 'Link copied to clipboard'));
          } catch {
            showToast(link);
          }
        });

        contentEl.querySelector('#sgRevealQuickUserBtn')?.addEventListener('click', () => {
          openUsernameRequiredModal({
            openModal,
            showToast,
            lang,
            reasonText: localizedText(
              lang,
              'Arkadaşlarının bu parçayı senden geldiğini görebilmesi için hesabını oluştur veya mevcut hesabına giriş yap.',
              'Create an account or sign in so friends see this garment comes from you.'
            ),
            items: items || [],
            outfits: outfits || [],
            photoMap,
            onSuccess: async (saved) => {
              profile = saved || loadLocalProfile();
              try {
                shared = await updateSharedItemOwner(shared, profile);
              } catch {
                // keep shared link usable even if user switched to another uid
              }
              onProfileUpdated?.();
              renderSharedBody();
            }
          });
        });

        contentEl.querySelector('#sgQuickUserSaveBtn')?.addEventListener('click', async () => {
          const raw = contentEl.querySelector('#sgQuickUserInput')?.value || '';
          const norm = normalizeUsername(raw);
          const hint = contentEl.querySelector('#sgQuickUserHint');
          if (!isValidUsername(norm)) {
            if (hint) { hint.textContent = localizedText(lang, 'Geçersiz kullanıcı adı (en az 3 karakter: a-z, 0-9, _, .)', 'Invalid username (3-24 chars: a-z, 0-9, _, .)'); hint.style.color = 'var(--danger)'; }
            return;
          }
          const saveBtn = contentEl.querySelector('#sgQuickUserSaveBtn');
          if (saveBtn) saveBtn.disabled = true;
          try {
            const avail = await checkUsernameAvailable(norm);
            if (!avail) {
              if (hint) { hint.textContent = localizedText(lang, `@${norm} başka biri tarafından alınmış`, `@${norm} is already taken`); hint.style.color = 'var(--danger)'; }
              if (saveBtn) saveBtn.disabled = false;
              return;
            }
            profile = await saveAndSyncProfile(
              { ...profile, username: norm, displayName: profile.displayName || norm },
              items || [],
              outfits || [],
              photoMap,
              lang
            );
            shared = await updateSharedItemOwner(shared, profile);
            onProfileUpdated?.();
            renderSharedBody();
            showToast(localizedText(lang, `@${norm} kullanıcı adı linke eklendi`, `@${norm} attached to link`));
          } catch (err) {
            if (hint) { hint.textContent = err?.message || 'Hata'; hint.style.color = 'var(--danger)'; }
            if (saveBtn) saveBtn.disabled = false;
          }
        });
      };

      const attemptShare = async () => {
        loadingEl.style.display = '';
        loadingEl.innerHTML = `<div class="muted-note">${localizedText(lang, 'Paylaşım linki hazırlanıyor...', 'Creating shareable link...')}</div>`;
        contentEl.style.display = 'none';
        try {
          shared = await shareGarment(item, profile, photoMap, lang, {
            onStatus: (msg) => {
              if (loadingEl) loadingEl.innerHTML = `<div class="muted-note">${esc(msg)}</div>`;
            }
          });
          loadingEl.style.display = 'none';
          contentEl.style.display = 'flex';
          renderSharedBody();
        } catch (err) {
          loadingEl.innerHTML = `
            <div style="color:var(--danger); font-size:13px; margin-bottom:10px;">${esc(err?.message || localizedText(lang, 'Paylaşım oluşturulamadı', 'Could not create share link'))}</div>
            <button type="button" class="btn-secondary btn-sm" id="sgRetryBtn">${localizedText(lang, 'Tekrar Dene', 'Retry')}</button>
          `;
          loadingEl.querySelector('#sgRetryBtn')?.addEventListener('click', attemptShare);
        }
      };
      await attemptShare();
    }
  });
}

// ==========================================
// 3) SHARED GARMENT VIEWER MODAL (DEEP LINK)
// ==========================================

export function openSharedItemViewerModal({
  shareId,
  openModal,
  showToast,
  lang,
  S,
  appState,
  photoMap,
  savePhotoDataUrl,
  createId,
  commitState,
  syncPhotosAndPersonalProfile,
  renderCurrentTab,
  onProfileUpdated,
  onOpenPublicProfile
}) {
  const st = S();
  openModal({
    title: localizedText(lang, 'Paylaşılan Kıyafet', 'Shared Garment'),
    fullscreen: true,
    bodyHtml: `<div id="sivBody" style="display:flex; flex-direction:column; gap:12px;"><div class="card muted-note" style="text-align:center; padding:28px;">${localizedText(lang, 'Kıyafet yükleniyor...', 'Loading item...')}</div></div>`,
    footerHtml: `<button type="button" class="btn-secondary" id="sivCloseBtn" style="width:100%;">${esc(st.close)}</button>`,
    onMount: async (close, modalEl) => {
      modalEl.querySelector('#sivCloseBtn')?.addEventListener('click', close);
      const bodyEl = modalEl.querySelector('#sivBody');
      try {
        const [item, likeInfoInit] = await Promise.all([
          fetchSharedItem(shareId),
          fetchLikeInfo(`item_${shareId}`)
        ]);
        if (!item) {
          bodyEl.innerHTML = `<div class="card muted-note" style="text-align:center; padding:28px;">${localizedText(lang, 'Paylaşılan kıyafet bulunamadı veya silinmiş.', 'Shared item not found.')}</div>`;
          return;
        }
        let photoIdx = 0;
        let likeState = likeInfoInit;
        const ownerName = item.ownerUsername ? `@${item.ownerUsername}` : (item.ownerDisplayName || localizedText(lang, 'Dolabım Kullanıcısı', 'Dolabım User'));

        const renderViewer = () => {
          const curPhoto = safeImgSrc(item.photos?.[photoIdx] || '');
          bodyEl.innerHTML = `
            <div class="card" id="sivOwnerCard" style="display:flex; align-items:center; justify-content:space-between; gap:10px; cursor:pointer;">
              <div style="display:flex; align-items:center; gap:10px; min-width:0;">
                ${avatarCircleHtml(item.ownerAvatar, ownerName, 40)}
                <div style="min-width:0;">
                  <strong style="font-size:14px; display:block; white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${esc(item.ownerDisplayName || ownerName)}</strong>
                  <span class="muted-note" style="font-size:12px;">${item.ownerUsername ? `@${esc(item.ownerUsername)}` : localizedText(lang, 'Profili Görüntüle', 'View Profile')}</span>
                </div>
              </div>
              <span class="chip-pill compact accent">${localizedText(lang, 'Profil', 'Profile')}</span>
            </div>

            <div style="position:relative; width:100%; aspect-ratio:1/1; background:#fff; border:1px solid var(--border); border-radius:var(--card-radius); overflow:hidden; display:flex; align-items:center; justify-content:center;">
              ${curPhoto ? `<img src="${curPhoto}" alt="${esc(item.name)}" style="width:100%; height:100%; object-fit:contain; padding:12px;" />` : ''}
              ${item.photos.length > 1 ? `
                <button type="button" class="btn-icon-ghost" id="sivPrevPhoto" style="position:absolute; left:8px; background:rgba(0,0,0,0.55); color:#fff; border-radius:999px;">${svgIcon('chevronLeft', 20)}</button>
                <button type="button" class="btn-icon-ghost" id="sivNextPhoto" style="position:absolute; right:8px; background:rgba(0,0,0,0.55); color:#fff; border-radius:999px;">${svgIcon('chevronRight', 20)}</button>
                <span style="position:absolute; bottom:10px; right:10px; background:rgba(0,0,0,0.65); color:#fff; padding:4px 10px; border-radius:999px; font-size:11px;">${photoIdx + 1} / ${item.photos.length}</span>
              ` : ''}
            </div>

            <div class="card" style="display:flex; flex-direction:column; gap:10px;">
              <div style="display:flex; justify-content:space-between; align-items:center; gap:8px;">
                <h3 style="margin:0; font-size:19px; flex:1; min-width:0;">${esc(item.name)}</h3>
                <button type="button" class="chip-pill ${likeState.liked ? 'selected' : ''}" id="sivLikeBtn">
                  ${svgIcon(likeState.liked ? 'favoriteFilled' : 'favoriteBorder', 15)} ${likeState.count}
                </button>
              </div>
              <div class="wrap-row">
                <span class="detail-tag-chip">${esc(displayCategory(item.category, lang))}</span>
                ${item.subCategory ? `<span class="detail-tag-chip">${esc(displaySubCategory(item.subCategory, lang))}</span>` : ''}
                ${item.priceText ? `<span class="chip-pill compact accent">${esc(item.priceText)}</span>` : ''}
              </div>
              ${item.colors?.length ? `
                <div class="wrap-row">
                  ${item.colors.map((c) => `<span style="display:inline-flex; align-items:center; gap:5px; font-size:12px;"><span class="color-dot" style="background:${sanitizeHexColor(getColorHex(c))};"></span>${esc(displayColor(c, lang))}</span>`).join('')}
                </div>
              ` : ''}
              ${item.notes ? `<p class="muted-note" style="margin:0; font-size:13px; color:var(--ink);">${esc(item.notes)}</p>` : ''}
              ${isSafePublicHttpsUrl(item.productUrl) ? `
                <a href="${esc(item.productUrl)}" target="_blank" rel="noopener noreferrer" class="btn-secondary btn-sm" style="text-decoration:none;">${svgIcon('openInNew', 15)} ${localizedText(lang, 'Ürün Linkini Aç', 'Open Product Link')}</a>
              ` : ''}
            </div>

            <div class="btn-row">
              <button type="button" class="btn-secondary" id="sivAddWishBtn">${svgIcon('bookmarkBorder', 16)} ${localizedText(lang, 'İstek Listeme Ekle', 'Add to Wishlist')}</button>
              <button type="button" class="btn-primary" id="sivAddClosetBtn">${svgIcon('checkroom', 16)} ${localizedText(lang, 'Dolabıma Ekle', 'Add to Closet')}</button>
            </div>
          `;

          bodyEl.querySelector('#sivOwnerCard')?.addEventListener('click', () => {
            if (item.ownerUid) {
              close();
              onOpenPublicProfile?.(item.ownerUid, false);
            } else if (item.ownerUsername) {
              close();
              onOpenPublicProfile?.(item.ownerUsername, true);
            }
          });
          bodyEl.querySelector('#sivPrevPhoto')?.addEventListener('click', () => {
            photoIdx = (photoIdx - 1 + item.photos.length) % item.photos.length;
            renderViewer();
          });
          bodyEl.querySelector('#sivNextPhoto')?.addEventListener('click', () => {
            photoIdx = (photoIdx + 1) % item.photos.length;
            renderViewer();
          });
          bodyEl.querySelector('#sivLikeBtn')?.addEventListener('click', async () => {
            const ok = await requireUsernameOrPrompt(
              { openModal, showToast, lang, appState, photoMap, onProfileUpdated },
              localizedText(lang, 'Beğenmek için önce kullanıcı adı oluşturmalısın.', 'Create a username before liking items.')
            );
            if (!ok) return;
            try {
              likeState = await toggleLike(`item_${shareId}`);
              renderViewer();
            } catch (e) {
              if (e?.code === 'USERNAME_REQUIRED' || String(e?.message || '').startsWith('USERNAME_REQUIRED:')) {
                await requireUsernameOrPrompt({ openModal, showToast, lang, appState, photoMap, onProfileUpdated });
              } else {
                showToast(e?.message || 'Hata');
              }
            }
          });
          const handleImport = async (asWishlist) => {
            try {
              await importRemoteGarmentLocally({
                itemData: item,
                asWishlist,
                appState,
                savePhotoDataUrl,
                createId,
                commitState,
                syncPhotosAndPersonalProfile,
                lang
              });
              renderCurrentTab();
              showToast(asWishlist
                ? localizedText(lang, 'İstek listene eklendi', 'Added to your wishlist')
                : localizedText(lang, 'Dolabına eklendi', 'Added to your closet'));
            } catch (err) {
              showToast(sanitizeErrorMessage(err));
            }
          };
          bodyEl.querySelector('#sivAddWishBtn')?.addEventListener('click', () => handleImport(true));
          bodyEl.querySelector('#sivAddClosetBtn')?.addEventListener('click', () => handleImport(false));
        };
        renderViewer();
      } catch (err) {
        bodyEl.innerHTML = `<div class="card muted-note" style="color:var(--danger);">${esc(err?.message || 'Hata')}</div>`;
      }
    }
  });
}

// ==========================================
// 4) WARDROBE SUMMARY CARD & SHOWCASE HELPERS
// ==========================================

function renderWardrobeSummaryPublicCard(summary, lang, isSelf = false) {
  if (!summary || Object.keys(summary).length === 0) return '';
  const safeCount = (v) => {
    const n = Number(v);
    return Number.isFinite(n) ? Math.max(0, Math.trunc(n)) : 0;
  };
  const chips = [];
  if (summary.totalItems != null) chips.push(`<strong>${esc(safeCount(summary.totalItems))}</strong><span>${localizedText(lang, 'Kıyafet', 'Items')}</span>`);
  if (summary.totalPhotos != null) chips.push(`<strong>${esc(safeCount(summary.totalPhotos))}</strong><span>${localizedText(lang, 'Fotoğraf', 'Photos')}</span>`);
  if (summary.outfitCount != null) chips.push(`<strong>${esc(safeCount(summary.outfitCount))}</strong><span>${localizedText(lang, 'Kombin', 'Outfits')}</span>`);
  if (summary.favoriteCount != null) chips.push(`<strong>${esc(safeCount(summary.favoriteCount))}</strong><span>${localizedText(lang, 'Favori', 'Favorites')}</span>`);
  if (summary.wishlistCount != null) chips.push(`<strong>${esc(safeCount(summary.wishlistCount))}</strong><span>${localizedText(lang, 'İstek', 'Wishlist')}</span>`);

  const paletteParts = String(summary.colorPalette || '').split(',').filter(Boolean).map((p) => {
    const [k, v] = p.split(':');
    return { id: k, count: Math.max(1, Number(v) || 0) };
  });
  const cats = String(summary.categoryCounts || '').split(',').filter(Boolean).map((p) => {
    const [k, v] = p.split(':');
    return `${displayCategory(k, lang)} (${v})`;
  });
  const cols = String(summary.topColors || '').split(',').filter(Boolean).map((p) => {
    const [k, v] = p.split(':');
    return { id: k, count: v };
  });
  const subs = String(summary.topSubCategories || '').split(',').filter(Boolean).map((p) => {
    const [k, v] = p.split(':');
    return `${v} ${displaySubCategory(k, lang)}`;
  });

  const title = isSelf
    ? localizedText(lang, 'Paylaşılan Dolap Özeti (Önizleme)', 'Shared Wardrobe Summary (Preview)')
    : localizedText(lang, 'Dolap Özeti', 'Wardrobe Summary');

  return `
    <div class="card" style="display:flex; flex-direction:column; gap:10px;">
      <strong style="font-size:14px;">${esc(title)}</strong>
      ${chips.length ? `<div class="stat-grid">${chips.map((c) => `<div class="stat-tile">${c}</div>`).join('')}</div>` : ''}
      ${paletteParts.length ? `
        <div style="display:flex; flex-direction:column; gap:6px;">
          <span class="muted-note" style="font-size:11.5px; font-weight:600;">${localizedText(lang, 'Gardırop Renk Paleti', 'Wardrobe Color Palette')}</span>
          <div class="spectrum-bar" aria-label="${localizedText(lang, 'Gardırop Renk Paleti', 'Wardrobe Color Palette')}">
            ${paletteParts.map((c) => `<div title="${esc(displayColor(c.id, lang))} (${c.count})" style="flex:${c.count}; background:${sanitizeHexColor(getColorHex(c.id))};"></div>`).join('')}
          </div>
        </div>
      ` : ''}
      ${cols.length ? `
        <div class="wrap-row">
          ${cols.map((c) => `<span class="chip-pill compact"><span class="color-dot" style="background:${sanitizeHexColor(getColorHex(c.id))};"></span> ${esc(displayColor(c.id, lang))} (${esc(c.count)})</span>`).join('')}
        </div>
      ` : ''}
      ${cats.length ? `<div class="muted-note" style="font-size:12px;">${esc(cats.join(' · '))}</div>` : ''}
      ${subs.length ? `<div class="wrap-row">${subs.map((s) => `<span class="detail-tag-chip">${esc(s)}</span>`).join('')}</div>` : ''}
      ${(summary.estimatedWardrobeValue != null || summary.estimatedWishlistValue != null) ? `
        <div class="accent-note" style="font-size:12px;">
          ${localizedText(lang, 'Tahmini Değer:', 'Estimated Value:')}
          ${esc(safeCount(summary.estimatedWardrobeValue))} ₺ (${localizedText(lang, 'Dolap', 'Closet')}) ·
          ${esc(safeCount(summary.estimatedWishlistValue))} ₺ (${localizedText(lang, 'İstek', 'Wishlist')})
        </div>
      ` : ''}
    </div>
  `;
}

function openBorrowConfirmModal({
  sc,
  ownerHeader,
  openModal,
  showToast,
  lang,
  onSent,
  onUsernameRequired
}) {
  const ownerHandle = ownerHeader?.username || ownerHeader?.displayName || 'arkadasin';
  let selectedDuration = '';
  let submitting = false;
  const safeThumb = safeImgSrc(sc.photoBase64);

  openModal({
    title: localizedText(lang, 'Ödünç İsteği Gönder', 'Send Borrow Request'),
    panelClass: 'borrow-confirm-panel',
    bodyHtml: `
      <div class="borrow-confirm-wrap">
        <div class="borrow-confirm-preview">
          <div class="borrow-confirm-thumb">
            ${safeThumb ? `<img src="${safeThumb}" alt="${esc(sc.name)}" />` : svgIcon('swapHoriz', 22)}
          </div>
          <div class="borrow-confirm-meta">
            <strong>${esc(sc.name)}</strong>
            <span>@${esc(ownerHandle)}</span>
          </div>
        </div>
        <p class="borrow-confirm-prompt">${esc(formatBorrowConfirmPrompt(ownerHandle, sc.name, lang))}</p>
        <div class="borrow-confirm-field">
          <span class="borrow-field-label">${localizedText(lang, 'Süre (isteğe bağlı)', 'Duration (optional)')}</span>
          <div class="borrow-duration-pills" id="bcDurationPills">
            ${BORROW_DURATION_PRESETS.map((p, idx) => `
              <button type="button" class="borrow-dur-pill${idx === 0 ? ' is-selected' : ''}" data-bc-dur="${esc(p.value)}">
                ${esc(localizedText(lang, p.labelTr, p.labelEn))}
              </button>
            `).join('')}
          </div>
        </div>
        <div class="borrow-confirm-field">
          <textarea id="bcNoteInput" class="input-field borrow-note-textarea" rows="3" maxlength="140" placeholder="${localizedText(lang, 'Kısa bir not ekle (isteğe bağlı)...', 'Add a short note (optional)...')}"></textarea>
          <div class="borrow-note-counter"><span id="bcNoteCount">0</span>/140</div>
        </div>
      </div>
    `,
    footerHtml: `
      <div class="btn-row" style="width:100%;">
        <button type="button" class="btn-secondary" id="bcCancelBtn" style="flex:1;">${localizedText(lang, 'Vazgeç', 'Cancel')}</button>
        <button type="button" class="btn-primary borrow-accent-btn" id="bcSubmitBtn" style="flex:1.2;">${localizedText(lang, 'İsteği Gönder', 'Send Request')}</button>
      </div>
    `,
    onMount: (closeConfirm, modalEl) => {
      const cancelBtn = modalEl.querySelector('#bcCancelBtn');
      const submitBtn = modalEl.querySelector('#bcSubmitBtn');
      const noteEl = modalEl.querySelector('#bcNoteInput');
      const countEl = modalEl.querySelector('#bcNoteCount');

      modalEl.querySelectorAll('[data-bc-dur]').forEach((btn) => {
        btn.addEventListener('click', () => {
          if (submitting) return;
          selectedDuration = btn.dataset.bcDur || '';
          modalEl.querySelectorAll('[data-bc-dur]').forEach((b) => b.classList.toggle('is-selected', b === btn));
        });
      });

      noteEl?.addEventListener('input', () => {
        if (countEl) countEl.textContent = String((noteEl.value || '').length);
      });

      cancelBtn?.addEventListener('click', () => {
        if (!submitting) closeConfirm();
      });

      submitBtn?.addEventListener('click', async () => {
        if (submitting) return;
        submitting = true;
        if (submitBtn) {
          submitBtn.disabled = true;
          submitBtn.innerHTML = `<span class="spinner"></span> ${localizedText(lang, 'Gönderiliyor...', 'Sending...')}`;
        }
        if (cancelBtn) cancelBtn.disabled = true;
        try {
          const created = await sendBorrowRequest({
            myProfile: loadLocalProfile(),
            ownerHeader,
            item: sc,
            durationLabel: selectedDuration,
            note: (noteEl?.value || '').trim()
          });
          showToast(formatBorrowSentToast(ownerHandle, lang));
          closeConfirm();
          onSent?.(created);
        } catch (err) {
          submitting = false;
          if (submitBtn) {
            submitBtn.disabled = false;
            submitBtn.textContent = localizedText(lang, 'İsteği Gönder', 'Send Request');
          }
          if (cancelBtn) cancelBtn.disabled = false;
          if (err?.code === 'USERNAME_REQUIRED' || String(err?.message || '').startsWith('USERNAME_REQUIRED:')) {
            closeConfirm();
            onUsernameRequired?.();
          } else {
            showToast(sanitizeErrorMessage(err));
          }
        }
      });
    }
  });
}

export function openShowcaseInspectModal({
  sc,
  ownerHeader = null,
  viewerUid = '',
  myFollowStatus = null,
  ownerFollowsMeStatus = null,
  isBlockedByMe = false,
  hasBlockedMe = false,
  onFollowOwner = null,
  initialActiveBorrow = null,
  openModal,
  showToast,
  lang,
  S,
  appState,
  photoMap,
  savePhotoDataUrl,
  createId,
  commitState,
  syncPhotosAndPersonalProfile,
  renderCurrentTab,
  onProfileUpdated
}) {
  const likeKey = `sc_${String(sc.ownerUid || '').slice(0, 18)}_${String(sc.itemId || '').slice(0, 40)}`;
  const safePhoto = safeImgSrc(sc.photoBase64);
  const resolvedViewerUid = String(viewerUid || getStoredUid() || '').trim();
  const sectionLabel = formatShowcaseSectionBadge(sc.section, lang);
  const catLabel = sc.category ? displayCategory(sc.category, lang) : '';
  const subLabel = sc.subCategory ? displaySubCategory(sc.subCategory, lang) : '';
  const styleLabel = sc.styleTag ? displayStyle(sc.styleTag, lang) : '';
  const seasonLabels = (sc.seasons || []).filter(Boolean).map((s) => displaySeason(s, lang));
  const colorList = (sc.colors || []).filter(Boolean);

  const ownerBarHtml = ownerHeader ? `
    <div class="sci-owner-head">
      ${avatarCircleHtml(ownerHeader.avatarBase64, ownerHeader.displayName || ownerHeader.username || 'D', 34)}
      <div class="sci-owner-meta">
        <strong>${esc(ownerHeader.displayName || (ownerHeader.username ? `@${ownerHeader.username}` : localizedText(lang, 'Dolap Parçası', 'Wardrobe Piece')))}</strong>
        ${ownerHeader.username ? `<span>@${esc(ownerHeader.username)}</span>` : ''}
      </div>
    </div>
  ` : '';

  openModal({
    title: ownerHeader ? '' : sc.name,
    headerLeftHtml: ownerBarHtml || undefined,
    panelClass: 'sci-detail-modal-panel',
    bodyHtml: `
      <div class="sci-detail-body">
        ${safePhoto ? `
          <button type="button" class="sci-photo-frame" id="sciPhotoZoomBtn" aria-label="${localizedText(lang, 'Görseli büyüt', 'Zoom image')}">
            <img src="${safePhoto}" alt="${esc(sc.name)}" />
            <span class="sci-photo-zoom-pill" aria-hidden="true">${svgIcon('zoomIn', 16)}</span>
          </button>
        ` : ''}

        <div class="sci-title-row">
          <h3 class="sci-item-title">${esc(sc.name)}</h3>
          <button type="button" class="chip-pill sci-like-pill" id="sciLikeBtn">${svgIcon('favoriteBorder', 15)} <span id="sciLikeCnt">0</span></button>
        </div>

        <div class="wrap-row sci-tags-row">
          <span class="sci-section-badge">${esc(sectionLabel)}</span>
          ${catLabel ? `<span class="detail-tag-chip">${esc(catLabel)}</span>` : ''}
          ${subLabel ? `<span class="detail-tag-chip">${esc(subLabel)}</span>` : ''}
          ${styleLabel ? `<span class="detail-tag-chip">${esc(styleLabel)}</span>` : ''}
          ${seasonLabels.map((s) => `<span class="detail-tag-chip">${esc(s)}</span>`).join('')}
        </div>

        ${colorList.length ? `
          <div class="wrap-row sci-colors-row">
            ${colorList.map((cid) => `
              <span class="sci-color-chip">
                <span class="sci-color-dot" style="background:${sanitizeHexColor(getColorHex(cid))};"></span>
                <span>${esc(displayColor(cid, lang))}</span>
              </span>
            `).join('')}
          </div>
        ` : ''}

        ${sc.priceText ? `<div class="sci-price-text">${esc(sc.priceText)}</div>` : ''}
        ${sc.notes ? `<div class="sci-notes-box">${esc(sc.notes)}</div>` : ''}
        ${isSafePublicHttpsUrl(sc.productUrl) ? `<a href="${esc(sc.productUrl)}" target="_blank" rel="noopener noreferrer" class="btn-secondary btn-sm" style="text-decoration:none; width:100%; justify-content:center;">${svgIcon('openInNew', 15)} ${localizedText(lang, 'Mağazada Aç', 'Open Store')}</a>` : ''}

        <div id="sciBorrowMount"></div>
      </div>
    `,
    footerHtml: `
      <div class="btn-row sci-footer-actions">
        <button type="button" class="btn-secondary sci-wish-btn" id="sciWishBtn">${localizedText(lang, 'İstek Listeme Ekle', 'Add to Wishlist')}</button>
        <button type="button" class="btn-primary sci-close-btn" id="sciCloseBtn">${localizedText(lang, 'Kapat', 'Close')}</button>
      </div>
    `,
    onMount: async (close, modalEl) => {
      modalEl.querySelector('#sciCloseBtn')?.addEventListener('click', close);
      modalEl.querySelector('#sciPhotoZoomBtn')?.addEventListener('click', () => {
        if (!safePhoto) return;
        openZoomablePhotoLightbox({
          photos: [safePhoto],
          title: sc.name,
          subtitle: ownerHeader?.username ? `@${ownerHeader.username}` : '',
          lang
        });
      });

      let currentMyFollow = myFollowStatus;
      const currentOwnerFollowsMe = ownerFollowsMeStatus;
      let activeBorrow = initialActiveBorrow || null;
      let loadingBorrow = false;
      let actionBusy = false;
      let followBusy = false;

      const borrowMount = modalEl.querySelector('#sciBorrowMount');
      const renderBorrowSection = () => {
        if (!borrowMount || !ownerHeader) return;
        const elig = evaluateBorrowEligibility({
          viewerUid: resolvedViewerUid,
          ownerUid: sc.ownerUid,
          itemSection: sc.section,
          myFollowStatus: currentMyFollow,
          ownerFollowsMeStatus: currentOwnerFollowsMe,
          isBlockedByMe,
          hasBlockedMe,
          activeRequest: activeBorrow
        });

        if (elig.state === 'hidden_self' || elig.state === 'hidden_blocked') {
          borrowMount.innerHTML = '';
          return;
        }
        if (elig.state === 'wishlist_item') {
          borrowMount.innerHTML = `
            <div class="borrow-info-banner">
              <span class="borrow-info-ico">${svgIcon('infoOutline', 18)}</span>
              <span>${localizedText(lang, 'Bu parça arkadaşının istek listesinde', "This piece is on your friend's wishlist")}</span>
            </div>
          `;
          return;
        }
        if (elig.state === 'not_mutual_friend') {
          let helperHtml = '';
          if (elig.myFollowStatus === 'pending') {
            helperHtml = `<button type="button" class="btn-secondary btn-sm borrow-full-btn" disabled>${localizedText(lang, 'Takip İsteği Gönderildi', 'Follow Request Sent')}</button>`;
          } else if (elig.myFollowStatus !== 'accepted') {
            const label = elig.ownerFollowsMeStatus === 'accepted'
              ? localizedText(lang, 'Geri Takip Et', 'Follow Back')
              : (ownerHeader.isPrivate ? localizedText(lang, 'Takip İsteği Gönder', 'Request Follow') : localizedText(lang, 'Takip Et', 'Follow'));
            helperHtml = `<button type="button" class="btn-primary btn-sm borrow-full-btn" id="sciFollowForBorrowBtn" ${followBusy ? 'disabled' : ''}>${svgIcon('personAdd', 15)} <span>${esc(label)}</span></button>`;
          } else {
            helperHtml = `<div class="borrow-passive-note">${localizedText(lang, 'Sen takip ediyorsun · Karşılıklı takip bekleniyor', 'You are following · Waiting for follow back')}</div>`;
          }
          borrowMount.innerHTML = `
            <div class="borrow-gate-card">
              <div class="borrow-gate-top">
                <span class="borrow-gate-icon">${svgIcon('lock', 18)}</span>
                <p class="borrow-gate-text">${localizedText(
                  lang,
                  'Ödünç isteği gönderebilmek için karşılıklı arkadaş olmalısınız. Birbirinizi takip ettikten sonra bu parçayı isteyebilirsin.',
                  'You need to be mutual friends to send a borrow request. Follow each other first to request this piece.'
                )}</p>
              </div>
              ${helperHtml}
            </div>
          `;
          borrowMount.querySelector('#sciFollowForBorrowBtn')?.addEventListener('click', async () => {
            if (followBusy || !onFollowOwner) return;
            followBusy = true;
            renderBorrowSection();
            try {
              const nextStatus = await onFollowOwner();
              if (nextStatus) currentMyFollow = nextStatus;
              if (isMutualFriend({
                viewerUid: resolvedViewerUid,
                ownerUid: sc.ownerUid,
                myFollowStatus: currentMyFollow,
                ownerFollowsMeStatus: currentOwnerFollowsMe,
                isBlockedByMe,
                hasBlockedMe
              })) {
                loadingBorrow = true;
                renderBorrowSection();
                activeBorrow = await fetchActiveBorrowRequestForItem(sc.ownerUid, sc.itemId).catch(() => null);
                loadingBorrow = false;
              }
            } finally {
              followBusy = false;
              renderBorrowSection();
            }
          });
          return;
        }
        if (elig.state === 'active_accepted') {
          const durTxt = formatBorrowDurationLabel(elig.request?.durationLabel || '', lang);
          borrowMount.innerHTML = `
            <div class="borrow-status-card is-accepted">
              <span class="borrow-status-ico">${svgIcon('checkCircle', 20)}</span>
              <div class="borrow-status-copy">
                <strong>${localizedText(lang, 'Ödünç Onaylandı', 'Borrow Approved')}</strong>
                ${durTxt ? `<span>${localizedText(lang, `Süre: ${durTxt}`, `Duration: ${durTxt}`)}</span>` : ''}
              </div>
            </div>
          `;
          return;
        }
        if (elig.state === 'active_pending') {
          borrowMount.innerHTML = `
            <div class="borrow-status-card is-pending">
              <div class="borrow-pending-head">
                <span class="borrow-status-ico">${svgIcon('schedule', 18)}</span>
                <strong>${localizedText(lang, 'Ödünç İsteği Gönderildi • Yanıt Bekleniyor', 'Borrow Request Sent • Awaiting Response')}</strong>
              </div>
              <button type="button" class="btn-secondary btn-sm borrow-full-btn" id="sciWithdrawBorrowBtn" ${actionBusy ? 'disabled' : ''}>
                ${localizedText(lang, 'İsteği Geri Çek', 'Withdraw Request')}
              </button>
            </div>
          `;
          borrowMount.querySelector('#sciWithdrawBorrowBtn')?.addEventListener('click', async () => {
            if (actionBusy || !elig.request?.reqId) return;
            actionBusy = true;
            renderBorrowSection();
            try {
              await cancelBorrowRequest(elig.request.reqId);
              activeBorrow = null;
              showToast(localizedText(lang, 'Ödünç isteği geri çekildi.', 'Borrow request withdrawn.'));
            } catch (err) {
              showToast(sanitizeErrorMessage(err));
            } finally {
              actionBusy = false;
              renderBorrowSection();
            }
          });
          return;
        }

        // Can request!
        borrowMount.innerHTML = `
          <div class="borrow-cta-card">
            <button type="button" class="btn-primary borrow-accent-btn borrow-full-btn" id="sciRequestBorrowBtn" ${loadingBorrow ? 'disabled' : ''}>
              ${loadingBorrow ? '<span class="spinner"></span>' : svgIcon('swapHoriz', 19)}
              <span>${localizedText(lang, 'Ödünç İste', 'Request to Borrow')}</span>
            </button>
          </div>
        `;
        borrowMount.querySelector('#sciRequestBorrowBtn')?.addEventListener('click', async () => {
          const ok = await requireUsernameOrPrompt(
            { openModal, showToast, lang, appState, photoMap, onProfileUpdated },
            localizedText(lang, 'Ödünç isteği göndermek için önce kullanıcı adı oluşturmalısın.', 'Create a username before sending a borrow request.')
          );
          if (!ok) return;
          openBorrowConfirmModal({
            sc,
            ownerHeader,
            openModal,
            showToast,
            lang,
            onSent: (created) => {
              activeBorrow = created;
              renderBorrowSection();
            },
            onUsernameRequired: () => {
              requireUsernameOrPrompt(
                { openModal, showToast, lang, appState, photoMap, onProfileUpdated },
                localizedText(lang, 'Ödünç isteği göndermek için önce kullanıcı adı oluşturmalısın.', 'Create a username before sending a borrow request.')
              );
            }
          });
        });
      };

      const onBorrowEvent = (ev) => {
        if (!modalEl.isConnected) {
          window.removeEventListener('dolabim-borrow-updated', onBorrowEvent);
          return;
        }
        const req = ev?.detail?.request;
        if (!req || req.ownerUid !== sc.ownerUid || req.itemId !== sc.itemId) return;
        if (req.status === BORROW_STATUS.PENDING || req.status === BORROW_STATUS.ACCEPTED) {
          activeBorrow = req;
        } else if (activeBorrow?.reqId === req.reqId) {
          activeBorrow = null;
        }
        renderBorrowSection();
      };
      window.addEventListener('dolabim-borrow-updated', onBorrowEvent);

      renderBorrowSection();
      if (ownerHeader && !initialActiveBorrow && isMutualFriend({
        viewerUid: resolvedViewerUid,
        ownerUid: sc.ownerUid,
        myFollowStatus: currentMyFollow,
        ownerFollowsMeStatus: currentOwnerFollowsMe,
        isBlockedByMe,
        hasBlockedMe
      }) && String(sc.section || '').toLowerCase() !== 'wishlist') {
        loadingBorrow = true;
        renderBorrowSection();
        activeBorrow = await fetchActiveBorrowRequestForItem(sc.ownerUid, sc.itemId).catch(() => null);
        loadingBorrow = false;
        if (modalEl.isConnected) renderBorrowSection();
      }

      let likeState = await fetchLikeInfo(likeKey).catch(() => ({ liked: false, count: 0 }));
      const syncLikeUi = () => {
        const btn = modalEl.querySelector('#sciLikeBtn');
        if (!btn) return;
        btn.classList.toggle('selected', likeState.liked);
        btn.innerHTML = `${svgIcon(likeState.liked ? 'favoriteFilled' : 'favoriteBorder', 15)} <span>${likeState.count}</span>`;
      };
      syncLikeUi();
      modalEl.querySelector('#sciLikeBtn')?.addEventListener('click', async () => {
        const ok = await requireUsernameOrPrompt(
          { openModal, showToast, lang, appState, photoMap, onProfileUpdated },
          localizedText(lang, 'Beğenmek için önce kullanıcı adı oluşturmalısın.', 'Create a username before liking showcase items.')
        );
        if (!ok) return;
        try {
          likeState = await toggleLike(likeKey);
          syncLikeUi();
        } catch (e) {
          if (e?.code === 'USERNAME_REQUIRED' || String(e?.message || '').startsWith('USERNAME_REQUIRED:')) {
            await requireUsernameOrPrompt({ openModal, showToast, lang, appState, photoMap, onProfileUpdated });
          } else {
            showToast(e?.message || 'Hata');
          }
        }
      });
      modalEl.querySelector('#sciWishBtn')?.addEventListener('click', async () => {
        try {
          await importRemoteGarmentLocally({
            itemData: sc,
            asWishlist: true,
            appState,
            savePhotoDataUrl,
            createId,
            commitState,
            syncPhotosAndPersonalProfile,
            lang
          });
          renderCurrentTab();
          showToast(localizedText(lang, 'İstek listene eklendi', 'Added to wishlist'));
          close();
        } catch (err) {
          showToast(sanitizeErrorMessage(err));
        }
      });
    }
  });
}

function openFollowListModal({ targetUid, followers, openModal, onSelectUser, lang, S }) {
  openModal({
    title: followers ? localizedText(lang, 'Takipçiler', 'Followers') : localizedText(lang, 'Takip Edilenler', 'Following'),
    bodyHtml: `<div id="flListBody" class="muted-note" style="text-align:center; padding:20px;">${localizedText(lang, 'Yükleniyor...', 'Loading...')}</div>`,
    footerHtml: `<button type="button" class="btn-secondary" id="flCloseBtn" style="width:100%;">${esc(S().close)}</button>`,
    onMount: async (close, modalEl) => {
      modalEl.querySelector('#flCloseBtn')?.addEventListener('click', close);
      const box = modalEl.querySelector('#flListBody');
      try {
        const list = await fetchFollowList(targetUid, followers);
        if (!list.length) {
          box.textContent = localizedText(lang, 'Henüz kimse yok.', 'No users yet.');
          return;
        }
        box.style.textAlign = 'left';
        box.innerHTML = `<div style="display:flex; flex-direction:column; gap:8px;">
          ${list.map((u) => `
            <div class="card" data-fl-uid="${esc(u.uid)}" style="padding:10px; display:flex; align-items:center; gap:10px; cursor:pointer;">
              ${avatarCircleHtml(u.avatarBase64, u.username || u.displayName, 36)}
              <div style="min-width:0; flex:1;">
                <strong style="font-size:13px; display:block;">${esc(u.displayName || u.username || 'Kullanıcı')}</strong>
                <span class="muted-note" style="font-size:11px;">${u.username ? `@${esc(u.username)}` : ''}</span>
              </div>
              ${u.isPrivate ? svgIcon('lock', 15) : ''}
            </div>
          `).join('')}
        </div>`;
        box.querySelectorAll('[data-fl-uid]').forEach((row) => {
          row.addEventListener('click', () => {
            close();
            onSelectUser(row.dataset.flUid, false);
          });
        });
      } catch (e) {
        box.textContent = e?.message || 'Hata';
      }
    }
  });
}

// ==========================================
// 5) PUBLIC / OTHER USER PROFILE VIEWER
// ==========================================

export function openPublicProfileModal(ctx) {
  const {
    targetUidOrUsername,
    isUsername = false,
    openModal,
    showToast,
    lang,
    S
  } = ctx;
  const st = S();
  let activeShareUrl = buildShareProfileUrl(
    isUsername ? targetUidOrUsername : '',
    isUsername ? '' : targetUidOrUsername
  );
  const triggerShare = async () => {
    if (!activeShareUrl) return;
    if (navigator.share) {
      try { await navigator.share({ title: localizedText(lang, 'Kullanıcı Profili · Dolabım', 'User Profile · Dolabım'), url: activeShareUrl }); return; } catch {}
    }
    try {
      await navigator.clipboard.writeText(activeShareUrl);
      showToast(localizedText(lang, 'Profil linki kopyalandı', 'Profile link copied'));
    } catch {
      showToast(activeShareUrl);
    }
  };
  const cachedInitialBundle = getCachedProfileBundle(targetUidOrUsername, isUsername);
  const profileSkeletonHtml = `
    <div class="card profile-identity-card profile-skeleton-card" style="display:flex; flex-direction:column; gap:12px;">
      <div style="display:flex; align-items:center; gap:14px;">
        <span class="stat-skeleton" style="width:68px; height:68px; border-radius:50%; flex-shrink:0;"></span>
        <div style="flex:1; display:flex; flex-direction:column; gap:8px;">
          <span class="stat-skeleton" style="width:148px; height:20px;"></span>
          <span class="stat-skeleton" style="width:96px; height:14px;"></span>
          <span class="stat-skeleton" style="width:180px; height:13px;"></span>
        </div>
      </div>
      <div class="profile-follow-counts">
        <div class="profile-count-btn" aria-hidden="true"><span class="stat-skeleton" style="width:32px; height:19px;"></span><span class="stat-skeleton" style="width:48px; height:11px; margin-top:4px;"></span></div>
        <div class="profile-count-btn" aria-hidden="true"><span class="stat-skeleton" style="width:32px; height:19px;"></span><span class="stat-skeleton" style="width:48px; height:11px; margin-top:4px;"></span></div>
      </div>
    </div>
  `;
  openModal({
    title: localizedText(lang, 'Kullanıcı Profili', 'User Profile'),
    headerLeftHtml: `<button type="button" class="btn-icon-ghost" id="ppBackBtn" aria-label="${esc(st.close)}">${svgIcon('arrowBack', 20)}</button>`,
    headerRightHtml: `<button type="button" class="btn-icon-ghost" id="ppTopShareBtn" aria-label="${localizedText(lang, 'Profili Paylaş', 'Share Profile')}">${svgIcon('share', 20)}</button>`,
    centerTitle: true,
    hideCloseX: true,
    fullscreen: true,
    panelClass: 'profile-modal-panel',
    bodyHtml: `<div id="ppMount" style="display:flex; flex-direction:column; gap:12px;">${profileSkeletonHtml}</div>`,
    footerHtml: '',
    onMount: async (close, modalEl) => {
      modalEl.querySelector('#ppBackBtn')?.addEventListener('click', close);
      const topShareBtn = modalEl.querySelector('#ppTopShareBtn');
      topShareBtn?.addEventListener('click', triggerShare);
      const mountEl = modalEl.querySelector('#ppMount');
      let renderedBundle = null;

      const renderBundle = (bundle) => {
        if (!modalEl.isConnected || !mountEl) return;
        renderedBundle = bundle;
        let activeSection = 'all';
        if (!bundle) {
          mountEl.innerHTML = `<div class="card muted-note" style="text-align:center; padding:28px;">${localizedText(lang, 'Bu kullanıcı profili henüz oluşturulmamış veya bulunamadı.', 'User profile not found.')}</div>`;
          return;
        }
        const { header, canViewContent, followStatus, followersCount, followingCount, content, showcaseItems, myUid, isBlockedByMe, hasBlockedMe } = bundle;
        const myLocalProfile = loadLocalProfile();
        const showMessageBtn = shouldShowProfileMessageButton({
          viewerUid: myUid || '',
          targetUid: header.uid || '',
          isBlockedByMe,
          hasBlockedMe,
          viewerUsername: myLocalProfile.username || '',
          targetUsername: header.username || ''
        });
        const isMe = Boolean(
          (myUid && header.uid === myUid) ||
          (normalizeUsername(myLocalProfile.username) && normalizeUsername(myLocalProfile.username) === normalizeUsername(header.username))
        );
        const shareUrl = buildShareProfileUrl(header.username, header.uid);
        activeShareUrl = shareUrl;

        const followBtnLabel = followStatus === 'accepted'
          ? localizedText(lang, 'Takiptesin', 'Following')
          : (followStatus === 'pending'
            ? localizedText(lang, 'İstek Gönderildi', 'Requested')
            : (header.isPrivate ? localizedText(lang, 'Takip İsteği', 'Request') : localizedText(lang, 'Takip Et', 'Follow')));

        const actionButtonsHtml = !isMe ? (
          isBlockedByMe ? `
            <div style="display:flex; flex-direction:column; gap:10px;">
              <button type="button" class="btn-secondary btn-sm" id="ppUnblockBtn" style="width:100%;">${svgIcon('block', 15)} ${localizedText(lang, 'Engeli Kaldır', 'Unblock User')}</button>
              <button type="button" class="btn-secondary btn-sm" id="ppShareProfileBtn" style="width:100%;">${svgIcon('share', 15)} ${localizedText(lang, 'Profili Paylaş', 'Share Profile')}</button>
            </div>
          ` : (!hasBlockedMe ? `
            <div style="display:flex; flex-direction:column; gap:10px;">
              <div class="${showMessageBtn ? 'pp-actions-row-2' : ''}">
                <button type="button" class="${followStatus ? 'btn-secondary' : 'btn-primary'} btn-sm" id="ppFollowActionBtn" style="width:100%;">${svgIcon(followStatus === 'accepted' ? 'check' : 'personAdd', 15)} <span>${esc(followBtnLabel)}</span></button>
                ${showMessageBtn ? `<button type="button" class="btn-accent-outline btn-sm" id="ppMessageBtn">${svgIcon('chatBubble', 15)} <span>${localizedText(lang, 'Mesaj Gönder', 'Message')}</span></button>` : ''}
              </div>
              <div class="pp-actions-row-2">
                <button type="button" class="btn-secondary btn-sm" id="ppShareProfileBtn">${svgIcon('share', 15)} <span>${localizedText(lang, 'Profili Paylaş', 'Share Profile')}</span></button>
                <button type="button" class="btn-danger-outline btn-sm" id="ppBlockBtn">${svgIcon('block', 15)} <span>${localizedText(lang, 'Engelle', 'Block User')}</span></button>
              </div>
              <button type="button" class="btn-danger-outline btn-sm" id="ppReportProfileBtn" style="width:100%;">${svgIcon('flag', 15)} <span>${localizedText(lang, 'Şikayet Et', 'Report')}</span></button>
            </div>
          ` : `
            <button type="button" class="btn-secondary btn-sm" id="ppShareProfileBtn" style="width:100%;">${svgIcon('share', 15)} ${localizedText(lang, 'Profili Paylaş', 'Share Profile')}</button>
          `)
        ) : `
          <button type="button" class="btn-secondary btn-sm" id="ppShareProfileBtn" style="width:100%;">${svgIcon('share', 15)} ${localizedText(lang, 'Profilimi Paylaş', 'Share Profile')}</button>
        `;

        mountEl.innerHTML = `
          <div class="card profile-identity-card" style="display:flex; flex-direction:column; gap:12px;">
            <div style="display:flex; align-items:center; gap:14px;">
              <span class="avatar-clickable-zoom" id="ppAvatarZoomBtn" role="button" tabindex="0" aria-label="${localizedText(lang, 'Profil fotoğrafını büyüt', 'Zoom profile photo')}">${avatarCircleHtml(header.avatarBase64, header.username || header.displayName || 'D', 68)}</span>
              <div style="min-width:0; flex:1; display:flex; flex-direction:column; gap:3px;">
                <strong class="profile-display-name">${esc(header.displayName || (header.username ? `@${header.username}` : localizedText(lang, 'Dolabım Kullanıcısı', 'Dolabım User')))}</strong>
                <div style="display:flex; align-items:center; gap:6px; flex-wrap:wrap;">
                  ${header.username ? `<span class="accent-note" style="font-size:13px;">@${esc(header.username)}</span>` : ''}
                  <span class="privacy-badge">${svgIcon(header.isPrivate ? 'lock' : 'publicGlobe', 12)} ${header.isPrivate ? localizedText(lang, 'Gizli', 'Private') : localizedText(lang, 'Açık', 'Public')}</span>
                </div>
                ${header.bio ? `<p class="profile-bio-text">${esc(header.bio)}</p>` : ''}
              </div>
            </div>
            ${header.styleTags?.length ? `<div class="wrap-row">${header.styleTags.map((t) => `<span class="style-vibe-tag">${esc(t)}</span>`).join('')}</div>` : ''}

            <div class="profile-follow-counts">
              <button type="button" class="profile-count-btn" id="ppFollowersBtn"><strong>${followersCount}</strong><span>${localizedText(lang, 'Takipçi', 'Followers')}</span></button>
              <button type="button" class="profile-count-btn" id="ppFollowingBtn"><strong>${followingCount}</strong><span>${localizedText(lang, 'Takip', 'Following')}</span></button>
            </div>

            ${actionButtonsHtml}
          </div>

          ${!canViewContent ? `
            <div class="card" style="text-align:center; padding:28px 16px; display:flex; flex-direction:column; align-items:center; gap:8px;">
              <span style="color:${(isBlockedByMe || hasBlockedMe) ? 'var(--danger-vivid, #DC2626)' : 'var(--accent)'};">${svgIcon((isBlockedByMe || hasBlockedMe) ? 'block' : 'lock', 32)}</span>
              <strong>${isBlockedByMe
                ? localizedText(lang, 'Bu Kullanıcıyı Engelledin', 'You Blocked This User')
                : (hasBlockedMe
                  ? localizedText(lang, 'Bu Profile Erişilemiyor', 'Profile Unavailable')
                  : localizedText(lang, 'Bu Profil Gizli', 'This Account is Private'))}</strong>
              <p class="muted-note" style="margin:0; font-size:12px;">${isBlockedByMe
                ? localizedText(lang, 'Engeli kaldırdığında profilini ve paylaşımlarını yeniden görebilirsin.', 'Unblock this user to view their profile and posts again.')
                : (hasBlockedMe
                  ? localizedText(lang, 'Kullanıcı içeriği şu anda görüntülenemiyor.', 'This content is currently unavailable.')
                  : localizedText(lang, 'Dolap özetini ve sergilediği parçaları görmek için takip isteği gönder.', 'Send a follow request to view their wardrobe summary and showcase.'))}</p>
            </div>
          ` : `
            ${renderWardrobeSummaryPublicCard(content?.wardrobeSummary, lang, false)}
            <div id="ppShowcaseWrap"></div>
          `}
        `;

        const drawShowcase = () => {
          const scWrap = mountEl.querySelector('#ppShowcaseWrap');
          if (!scWrap) return;
          scWrap.innerHTML = renderShowcaseSectionsHtml(showcaseItems, lang, {
            activeSection,
            isSelf: false
          });
          scWrap.querySelectorAll('[data-sc-filter]').forEach((chip) => {
            chip.addEventListener('click', () => {
              activeSection = chip.dataset.scFilter || 'all';
              drawShowcase();
            });
          });
          bindShowcaseItemClicks(scWrap, showcaseItems, {
            ...ctx,
            ownerHeader: header,
            viewerUid: myUid || '',
            myFollowStatus: followStatus || null,
            ownerFollowsMeStatus: bundle.followsMeStatus || null,
            isBlockedByMe,
            hasBlockedMe,
            onFollowOwner: async () => {
              const ok = await requireUsernameOrPrompt(
                ctx,
                localizedText(lang, 'Takip etmek için önce kullanıcı adı oluşturmalısın.', 'Create a username before following.')
              );
              if (!ok) return null;
              try {
                const rel = await followUser(header);
                showToast(
                  header.isPrivate
                    ? localizedText(lang, 'Takip isteği gönderildi', 'Follow request sent')
                    : localizedText(lang, 'Takip edildi', 'Following')
                );
                await loadAndRender();
                return rel?.status || (header.isPrivate ? 'pending' : 'accepted');
              } catch (err) {
                showToast(sanitizeErrorMessage(err));
                return null;
              }
            }
          });
        };
        drawShowcase();

        mountEl.querySelector('#ppAvatarZoomBtn')?.addEventListener('click', () => {
          openAvatarZoomModal({ avatarSrc: header.avatarBase64, displayName: header.displayName, username: header.username, uid: header.uid, lang });
        });
        mountEl.querySelector('#ppShareProfileBtn')?.addEventListener('click', triggerShare);
        mountEl.querySelector('#ppFollowersBtn')?.addEventListener('click', () => {
          if (!canViewContent || isBlockedByMe || hasBlockedMe) { showToast(localizedText(lang, 'Takipçi listesi şu anda kapalı', 'Followers unavailable')); return; }
          openFollowListModal({ targetUid: header.uid, followers: true, openModal, onSelectUser: (t, isU) => openPublicProfileModal({ ...ctx, targetUidOrUsername: t, isUsername: Boolean(isU) }), lang, S });
        });
        mountEl.querySelector('#ppFollowingBtn')?.addEventListener('click', () => {
          if (!canViewContent || isBlockedByMe || hasBlockedMe) { showToast(localizedText(lang, 'Takip listesi şu anda kapalı', 'Following unavailable')); return; }
          openFollowListModal({ targetUid: header.uid, followers: false, openModal, onSelectUser: (t) => openPublicProfileModal({ ...ctx, targetUidOrUsername: t, isUsername: false }), lang, S });
        });
        mountEl.querySelector('#ppMessageBtn')?.addEventListener('click', async () => {
          const ok = await requireUsernameOrPrompt(
            ctx,
            localizedText(lang, 'Mesaj göndermek için önce kullanıcı adı oluşturmalısın.', 'Create a username before sending messages.')
          );
          if (!ok) return;
          const latestUid = getStoredUid();
          if (latestUid && latestUid === header.uid) {
            await loadAndRender();
            return;
          }
          close();
          ctx.onOpenDmChat?.(header.uid);
        });
        mountEl.querySelector('#ppFollowActionBtn')?.addEventListener('click', async () => {
          if (!followStatus) {
            const ok = await requireUsernameOrPrompt(ctx, localizedText(lang, 'Takip etmek veya istek göndermek için önce kullanıcı adı oluşturmalısın.', 'Create a username before following users.'));
            if (!ok) return;
          }
          try {
            if (followStatus) {
              await unfollowOrCancel(myUid, header.uid);
            } else {
              await followUser(header);
            }
            await loadAndRender();
          } catch (e) {
            if (e?.code === 'USERNAME_REQUIRED' || String(e?.message || '').startsWith('USERNAME_REQUIRED:')) {
              await requireUsernameOrPrompt(ctx, localizedText(lang, 'Takip etmek için önce kullanıcı adı oluşturmalısın.', 'Create a username before following users.'));
            } else {
              showToast(e?.message || 'Hata');
            }
          }
        });
        mountEl.querySelector('#ppReportProfileBtn')?.addEventListener('click', async () => {
          const okUser = await requireUsernameOrPrompt(ctx, localizedText(lang, 'Şikayet göndermek için önce kullanıcı adı oluşturmalısın.', 'Create a username before submitting a report.'));
          if (!okUser) return;
          openReportModal({
            openModal,
            showToast,
            lang,
            targetType: 'profile',
            targetId: header.uid,
            targetOwnerUid: header.uid,
            targetOwnerUsername: header.username || '',
            snapshotText: [header.displayName, header.bio].filter(Boolean).join(' — '),
            onBlocked: () => loadAndRender()
          });
        });
        mountEl.querySelector('#ppBlockBtn')?.addEventListener('click', async () => {
          const label = header.displayName || (header.username ? `@${header.username}` : 'Kullanıcı');
          if (!window.confirm(localizedText(lang, `${label} engellensin mi? Takipler kaldırılır ve birbirinizin içeriklerini göremezsiniz.`, `Block ${label}?`))) return;
          try {
            await blockUser(header.uid);
            showToast(localizedText(lang, 'Kullanıcı engellendi', 'User blocked'));
            await loadAndRender();
          } catch (e) {
            showToast(e?.message || 'Hata');
          }
        });
        mountEl.querySelector('#ppUnblockBtn')?.addEventListener('click', async () => {
          try {
            await unblockUser(header.uid);
            showToast(localizedText(lang, 'Engel kaldırıldı', 'User unblocked'));
            await loadAndRender();
          } catch (e) {
            showToast(e?.message || 'Hata');
          }
        });
      };

      const loadAndRender = async () => {
        try {
          const bundle = await fetchProfileBundle(targetUidOrUsername, isUsername);
          if (!modalEl.isConnected) return;
          renderBundle(bundle);
        } catch (err) {
          if (!modalEl.isConnected || renderedBundle) return;
          mountEl.innerHTML = `
            <div class="card" style="text-align:center; padding:24px; display:flex; flex-direction:column; gap:10px; align-items:center;">
              <div class="muted-note" style="color:var(--danger);">${esc(err?.message || localizedText(lang, 'Profil yüklenemedi', 'Could not load profile'))}</div>
              <button type="button" class="btn-secondary btn-sm" id="ppRetryBtn">${localizedText(lang, 'Tekrar Dene', 'Retry')}</button>
            </div>
          `;
          mountEl.querySelector('#ppRetryBtn')?.addEventListener('click', loadAndRender);
        }
      };

      if (cachedInitialBundle) {
        renderBundle(cachedInitialBundle);
      }
      loadAndRender();
    }
  });
}

export function openDiscoverUsersModal(ctx) {
  const {
    openModal,
    showToast,
    lang = 'TR',
    S,
    onOpenPublicProfile,
    onOpenDeepLink
  } = ctx;
  const st = S();
  let query = '';
  let results = [];
  let loading = true;
  let searchTimer = null;
  let searchSeq = 0;

  openModal({
    title: localizedText(lang, 'Keşfet & Ara', 'Discover & Search'),
    fullscreen: true,
    headerLeftHtml: `<button type="button" class="btn-icon-ghost" id="duBackBtn" aria-label="${esc(st.close)}">${svgIcon('arrowBack', 20)}</button>`,
    hideCloseX: true,
    onClose: () => {
      clearTimeout(searchTimer);
      searchSeq += 1;
    },
    bodyHtml: `
      <div style="display:flex; flex-direction:column; gap:10px;">
        <div style="display:flex; gap:8px; align-items:center;">
          <input type="text" class="input-field" id="duSearchInput" placeholder="${localizedText(lang, 'Kullanıcı adı, ad veya Dolabım linki', 'Search @username, name, or paste link')}" style="flex:1;" />
          <button type="button" class="btn-secondary btn-sm hidden" id="duClearBtn" title="${esc(st.close)}">${svgIcon('close', 16)}</button>
          <button type="button" class="btn-primary btn-sm" id="duSearchBtn" title="${localizedText(lang, 'Ara', 'Search')}">${svgIcon('search', 16)}</button>
        </div>
        <div id="duDeepLinkWrap"></div>
        <div id="duResults" style="display:flex; flex-direction:column; gap:8px;">
          <div class="card muted-note" style="text-align:center; padding:24px;">${localizedText(lang, 'Kullanıcılar yükleniyor...', 'Loading profiles...')}</div>
        </div>
      </div>
    `,
    footerHtml: '',
    onMount: (close, modalEl) => {
      modalEl.querySelector('#duBackBtn')?.addEventListener('click', close);
      const inputEl = modalEl.querySelector('#duSearchInput');
      const clearBtn = modalEl.querySelector('#duClearBtn');
      const linkWrap = modalEl.querySelector('#duDeepLinkWrap');
      const resultsEl = modalEl.querySelector('#duResults');
      const myUid = getStoredUid();

      const drawDeepLinkBtn = () => {
        if (!linkWrap) return;
        const parsed = parseDeepLink(query);
        if (!parsed) {
          linkWrap.innerHTML = '';
          return;
        }
        linkWrap.innerHTML = `<button type="button" class="btn-primary btn-sm" id="duOpenLinkBtn" style="width:100%;">${svgIcon('openInNew', 16)} ${localizedText(lang, 'Yapıştırılan Dolabım Linkini Aç', 'Open Pasted Dolabım Link')}</button>`;
        linkWrap.querySelector('#duOpenLinkBtn')?.addEventListener('click', () => {
          close();
          onOpenDeepLink?.(parsed);
        });
      };

      const drawResults = () => {
        if (!resultsEl) return;
        const visible = results.filter((u) => !myUid || u.uid !== myUid);
        if (loading) {
          resultsEl.innerHTML = `<div class="card muted-note" style="text-align:center; padding:24px;">${localizedText(lang, 'Kullanıcılar aranıyor...', 'Searching profiles...')}</div>`;
          return;
        }
        if (visible.length === 0) {
          resultsEl.innerHTML = `<div class="card muted-note" style="text-align:center; padding:24px;">${localizedText(lang, 'Eşleşen kullanıcı bulunamadı.', 'No matching profiles found.')}</div>`;
          return;
        }
        resultsEl.innerHTML = visible.map((u) => `
          <div class="card" data-du-uid="${esc(u.uid)}" style="padding:12px; display:flex; align-items:center; gap:12px; cursor:pointer;">
            ${avatarCircleHtml(u.avatarBase64, u.displayName || u.username, 46)}
            <div style="min-width:0; flex:1; display:flex; flex-direction:column; gap:2px;">
              <div style="display:flex; align-items:center; gap:5px;">
                <strong style="font-size:14px; white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${esc(u.displayName || (u.username ? `@${u.username}` : 'Kullanıcı'))}</strong>
                ${u.isPrivate ? svgIcon('lock', 13) : ''}
              </div>
              ${u.username ? `<div class="accent-note" style="font-size:12px;">@${esc(u.username)}</div>` : ''}
              ${u.bio ? `<div class="muted-note" style="font-size:11.5px; white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${esc(u.bio)}</div>` : ''}
            </div>
            <span class="muted-note" style="display:inline-flex;">${svgIcon('openInNew', 16)}</span>
          </div>
        `).join('');
        resultsEl.querySelectorAll('[data-du-uid]').forEach((row) => {
          row.addEventListener('click', () => {
            onOpenPublicProfile?.(row.dataset.duUid, false);
          });
        });
      };

      const runSearch = async (qStr) => {
        const seq = ++searchSeq;
        loading = true;
        drawResults();
        try {
          const found = await searchProfiles(qStr || '');
          if (seq !== searchSeq || !modalEl.isConnected) return;
          results = found;
        } catch (e) {
          if (seq !== searchSeq || !modalEl.isConnected) return;
          results = [];
          showToast(e?.message || 'Hata');
        } finally {
          if (seq !== searchSeq || !modalEl.isConnected) return;
          loading = false;
          drawResults();
        }
      };

      inputEl?.addEventListener('input', () => {
        query = inputEl.value || '';
        clearBtn?.classList.toggle('hidden', query.length === 0);
        drawDeepLinkBtn();
        clearTimeout(searchTimer);
        searchTimer = setTimeout(() => runSearch(query), 240);
      });
      inputEl?.addEventListener('keydown', (e) => {
        if (e.key === 'Enter') {
          clearTimeout(searchTimer);
          runSearch(inputEl.value || '');
        }
      });
      clearBtn?.addEventListener('click', () => {
        query = '';
        if (inputEl) inputEl.value = '';
        clearBtn.classList.add('hidden');
        drawDeepLinkBtn();
        runSearch('');
      });
      modalEl.querySelector('#duSearchBtn')?.addEventListener('click', () => runSearch(inputEl?.value || ''));

      drawDeepLinkBtn();
      runSearch('');
    }
  });
}

function renderShowcaseSectionsHtml(showcaseItems, lang, opts = {}) {
  const { activeSection = 'all', isSelf = false } = opts;
  const listAll = showcaseItems || [];
  const secMeta = [
    ['selected', isSelf ? localizedText(lang, 'Seçtiklerim', 'Selected') : localizedText(lang, 'Seçtikleri', 'Selected')],
    ['favorites', localizedText(lang, 'Favoriler', 'Favorites')],
    ['wishlist', localizedText(lang, 'İstek Listesi', 'Wishlist')],
    ['custom', localizedText(lang, 'Özel Parçalar', 'Custom')]
  ];
  const availSections = secMeta.filter(([k]) => listAll.some((s) => s.section === k));
  const filtered = activeSection === 'all' ? listAll : listAll.filter((s) => s.section === activeSection);

  return `
    <div style="display:flex; flex-direction:column; gap:10px;">
      <div style="display:flex; justify-content:space-between; align-items:center; gap:8px;">
        <strong style="font-size:15px;">${localizedText(lang, 'Sergilenen Kıyafetler', 'Wardrobe Showcase')}</strong>
        ${isSelf ? `<button type="button" class="btn-secondary btn-sm" id="phAddCustomShortcutBtn">${svgIcon('add', 14)} ${localizedText(lang, 'Özel Ekle', 'Add Custom')}</button>` : ''}
      </div>
      ${listAll.length > 0 ? `
        <div class="chip-row flush">
          <button type="button" class="chip-pill compact ${activeSection === 'all' ? 'selected' : ''}" data-sc-filter="all">${localizedText(lang, `Tümü (${listAll.length})`, `All (${listAll.length})`)}</button>
          ${availSections.map(([secKey, lbl]) => `
            <button type="button" class="chip-pill compact ${activeSection === secKey ? 'selected' : ''}" data-sc-filter="${esc(secKey)}">${esc(lbl)}</button>
          `).join('')}
        </div>
      ` : ''}
      ${filtered.length === 0 ? `
        <div class="card muted-note" style="text-align:center; padding:20px;">
          ${isSelf
            ? localizedText(lang, "Vitrinin henüz boş. 'Düzenle' sekmesinden favorilerini, istek listeni veya özel seçtiklerini açıp 'Profili Kaydet & Yayınla'ya dokun.", 'Your showcase is empty. Enable Favorites, Wishlist, Selected or Custom items in Edit.')
            : localizedText(lang, 'Henüz vitrinde parça sergilenmiyor.', 'No showcased items yet.')}
        </div>
      ` : `
        <div class="showcase-grid">
          ${filtered.map((sc) => `
            <div class="showcase-tile" data-sc-id="${esc(sc.itemId)}">
              <div class="showcase-thumb">
                ${safeImgSrc(sc.photoBase64) ? `<img src="${safeImgSrc(sc.photoBase64)}" alt="${esc(sc.name)}" />` : svgIcon('checkroom', 28)}
              </div>
              <div class="showcase-caption">
                <span class="showcase-name">${esc(sc.name)}</span>
                ${sc.priceText ? `<span class="showcase-sub">${esc(sc.priceText)}</span>` : ''}
              </div>
            </div>
          `).join('')}
        </div>
      `}
    </div>
  `;
}

function bindShowcaseItemClicks(container, showcaseItems, ctx) {
  container.querySelectorAll('[data-sc-id]').forEach((tile) => {
    tile.addEventListener('click', () => {
      const sc = showcaseItems.find((x) => x.itemId === tile.dataset.scId);
      if (sc) openShowcaseInspectModal({ ...ctx, sc });
    });
  });
}

// ==========================================
// 6) PROFILE HUB MODAL (MY PROFILE + EDIT + DISCOVER)
// ==========================================

function buildLocalPreviewShowcase(items, draft, photoMap, lang) {
  const out = [];
  const secs = draft.showcaseSections || [];
  const resolvePhoto = (it) => {
    const useOrig = it.useOriginalPhotos && it.originalPhotoFileNames?.length === it.photoFileNames?.length && it.originalPhotoFileNames?.length > 0;
    const useCat = !useOrig && it.useCatalogPhotos && Array.isArray(it.catalogPhotoFileNames) && it.catalogPhotoFileNames.length > 0;
    const pid = (useOrig ? it.originalPhotoFileNames?.[0] : useCat ? (it.catalogPhotoFileNames?.[0] || it.photoFileNames?.[0]) : it.photoFileNames?.[0]) || '';
    return pid ? (photoMap?.get(pid) || '') : '';
  };
  if (secs.includes('selected')) {
    const selSet = new Set(draft.selectedShowcaseItemIds || []);
    (items || []).filter((it) => selSet.has(it.id)).forEach((it) => {
      out.push({
        itemId: it.id,
        section: 'selected',
        name: it.name || displaySubCategory(it.subCategory, lang),
        category: it.category || '',
        subCategory: it.subCategory || '',
        priceText: it.priceText || '',
        productUrl: it.productUrl || '',
        notes: it.notes || '',
        photoBase64: resolvePhoto(it)
      });
    });
  }
  if (secs.includes('favorites')) {
    (items || []).filter((it) => it.isFavorite).forEach((it) => {
      out.push({
        itemId: `fav_${it.id}`,
        section: 'favorites',
        name: it.name || displaySubCategory(it.subCategory, lang),
        category: it.category || '',
        subCategory: it.subCategory || '',
        priceText: it.priceText || '',
        productUrl: it.productUrl || '',
        notes: it.notes || '',
        photoBase64: resolvePhoto(it)
      });
    });
  }
  if (secs.includes('wishlist')) {
    (items || []).filter((it) => it.isWishlist).forEach((it) => {
      out.push({
        itemId: `wish_${it.id}`,
        section: 'wishlist',
        name: it.name || displaySubCategory(it.subCategory, lang),
        category: it.category || '',
        subCategory: it.subCategory || '',
        priceText: it.priceText || '',
        productUrl: it.productUrl || '',
        notes: it.notes || '',
        photoBase64: resolvePhoto(it)
      });
    });
  }
  if (secs.includes('custom') || (draft.customShowcaseItems || []).length > 0) {
    (draft.customShowcaseItems || []).forEach((cu) => {
      out.push({
        itemId: `custom_${cu.id}`,
        section: 'custom',
        name: cu.name || localizedText(lang, 'Özel Parça', 'Custom Piece'),
        category: cu.category || '',
        subCategory: '',
        priceText: cu.priceText || '',
        productUrl: cu.productUrl || '',
        notes: cu.notes || '',
        photoBase64: cu.photoBase64 || ''
      });
    });
  }
  return out;
}

export function openProfileHubModal(ctx) {
  const {
    initialTab = 'preview',
    openModal,
    showToast,
    lang,
    S,
    appState,
    photoMap,
    pickFilesFromInput,
    fileToOrientedDataUrl,
    createId,
    unreadActivityCount = 0,
    onOpenActivity = null,
    onProfileUpdated,
    onAccountChanged
  } = ctx;

  trackFeature('profile_open');
  let activeSubTab = initialTab === 'edit' ? 'edit' : 'preview';
  let previewSection = 'all';
  let draft = loadLocalProfile();
  let myBundle = getCachedProfileBundle(getStoredUid(), false);
  let cloudMetaLoaded = Boolean(myBundle);
  let pendingRequests = [];
  let blockedAccounts = [];
  let saving = false;

  const st = S();
  const actCount = Number(unreadActivityCount) || 0;
  const triggerSelfShare = async () => {
    let resolvedUid = myBundle?.myUid || '';
    if (!normalizeUsername(draft.username) && !resolvedUid) {
      const auth = await ensureFirebaseAuth().catch(() => null);
      resolvedUid = auth?.uid || getStoredUid() || '';
      if (!resolvedUid) {
        showToast(localizedText(lang, 'Paylaşmak için sunucuya bağlanılamadı veya bir kullanıcı adı belirle', 'Connect to server or set a username before sharing'));
        return;
      }
    }
    const shareUrl = buildShareProfileUrl(draft.username, resolvedUid);
    trackFeature('profile_share');
    if (navigator.share) {
      try { await navigator.share({ title: `${draft.displayName || 'Dolabım'} · Dolabım`, url: shareUrl }); return; } catch {}
    }
    try {
      await navigator.clipboard.writeText(shareUrl);
      showToast(localizedText(lang, 'Profil linki kopyalandı', 'Profile link copied'));
    } catch {
      showToast(shareUrl);
    }
  };
  openModal({
    title: localizedText(lang, 'Profilim & Dolap Vitrini', 'My Profile & Showcase'),
    fullscreen: true,
    panelClass: 'profile-modal-panel',
    headerLeftHtml: `<button type="button" class="btn-icon-ghost" id="phBackBtn" aria-label="${esc(st.close)}">${svgIcon('arrowBack', 20)}</button>`,
    headerRightHtml: `
      ${onOpenActivity ? `
        <button type="button" class="activity-heart-btn ${actCount > 0 ? 'has-unread' : ''}" id="phActivityBtn" title="${localizedText(lang, 'Hareketler & Takip İstekleri', 'Activity & Requests')}" aria-label="${localizedText(lang, 'Hareketler', 'Activity')}">
          ${svgIcon(actCount > 0 ? 'favoriteFilled' : 'favoriteBorder', 20)}
          ${actCount > 0 ? `<span class="activity-badge">${actCount > 9 ? '9+' : actCount}</span>` : ''}
        </button>
      ` : ''}
      <button type="button" class="btn-icon-ghost" id="phTopShareBtn" style="color:var(--accent);" title="${localizedText(lang, 'Profilimi Paylaş', 'Share Profile')}" aria-label="${localizedText(lang, 'Profilimi Paylaş', 'Share Profile')}">${svgIcon('share', 20)}</button>
    `,
    hideCloseX: true,
    bodyHtml: `
      <div class="seg-toggle" id="phTabs">
        <button type="button" class="seg-btn ${activeSubTab === 'preview' ? 'active' : ''}" data-phtab="preview">${localizedText(lang, 'Profilim', 'My Profile')}</button>
        <button type="button" class="seg-btn ${activeSubTab === 'edit' ? 'active' : ''}" data-phtab="edit">${localizedText(lang, 'Düzenle', 'Edit')}</button>
      </div>
      <div id="phMount" style="display:flex; flex-direction:column; gap:12px;"></div>
    `,
    footerHtml: `<button type="button" class="btn-primary" id="peSaveAllBtn" style="width:100%;">${localizedText(lang, 'Profili Kaydet & Yayınla', 'Save & Publish Profile')}</button>`,
    onMount: (close, modalEl) => {
      modalEl.querySelector('#phBackBtn')?.addEventListener('click', close);
      modalEl.querySelector('#phTopShareBtn')?.addEventListener('click', triggerSelfShare);
      modalEl.querySelector('#phActivityBtn')?.addEventListener('click', () => {
        close();
        onOpenActivity?.();
      });
      const mountEl = modalEl.querySelector('#phMount');
      const modalFooterEl = modalEl.querySelector('.modal-footer');
      const footerSaveBtn = modalEl.querySelector('#peSaveAllBtn');

      const bindDraftInputs = () => {
        const u = mountEl.querySelector('#peUsername')?.value;
        const d = mountEl.querySelector('#peDisplayName')?.value;
        const b = mountEl.querySelector('#peBio')?.value;
        if (u !== undefined) draft.username = normalizeUsername(u);
        if (d !== undefined) draft.displayName = d.slice(0, 50);
        if (b !== undefined) draft.bio = b.slice(0, 220);
      };

      const syncFooterForTab = () => {
        if (modalFooterEl) modalFooterEl.classList.toggle('hidden', activeSubTab !== 'edit');
        if (!footerSaveBtn) return;
        footerSaveBtn.disabled = saving;
        footerSaveBtn.textContent = saving
          ? localizedText(lang, 'Kaydediliyor...', 'Saving...')
          : localizedText(lang, 'Profili Kaydet & Yayınla', 'Save & Publish Profile');
      };

      syncFooterForTab();

      const updateTabBtns = () => {
        modalEl.querySelectorAll('[data-phtab]').forEach((b) => {
          b.classList.toggle('active', b.dataset.phtab === activeSubTab);
        });
        syncFooterForTab();
      };

      const loadCloudState = async () => {
        try {
          const authUid = (await ensureFirebaseAuth())?.uid;
          const [bundleRes, pendingRes, blockedRes] = await Promise.allSettled([
            authUid ? fetchProfileBundle(authUid, false) : Promise.resolve(null),
            fetchPendingFollowRequests(),
            fetchBlockedAccounts()
          ]);
          if (bundleRes.status === 'fulfilled' && bundleRes.value) {
            myBundle = bundleRes.value;
          }
          if (pendingRes.status === 'fulfilled' && Array.isArray(pendingRes.value)) {
            pendingRequests = pendingRes.value;
          }
          if (blockedRes.status === 'fulfilled' && Array.isArray(blockedRes.value)) {
            blockedAccounts = blockedRes.value;
          }
          cloudMetaLoaded = true;
          if (!modalEl.isConnected) return;
          if (activeSubTab === 'edit') bindDraftInputs();
          renderSubTab();
        } catch {
          cloudMetaLoaded = true;
          // keep local preview usable even offline
        }
      };

      const renderPreview = () => {
        const items = appState.items || [];
        const outfits = appState.outfits || [];
        const localSum = computeFilteredWardrobeSummary(items, outfits, draft.statsVisibility || DEFAULT_STATS_VISIBILITY);
        const hasCounts = myBundle !== null || cloudMetaLoaded;
        const followersHtml = hasCounts
          ? `<strong>${myBundle?.followersCount ?? 0}</strong>`
          : `<span class="stat-skeleton" aria-hidden="true"></span>`;
        const followingHtml = hasCounts
          ? `<strong>${myBundle?.followingCount ?? 0}</strong>`
          : `<span class="stat-skeleton" aria-hidden="true"></span>`;
        const uid = myBundle?.myUid || getStoredUid();
        const localShowcase = buildLocalPreviewShowcase(items, draft, photoMap, lang);

        mountEl.innerHTML = `
          <div class="card profile-identity-card" style="display:flex; flex-direction:column; gap:12px;">
            <div style="display:flex; align-items:center; gap:14px;">
              <span class="avatar-clickable-zoom" id="phAvatarZoomBtn" role="button" tabindex="0" aria-label="${localizedText(lang, 'Profil fotoğrafını büyüt', 'Zoom profile photo')}">${avatarCircleHtml(draft.avatarBase64 || draft.avatarThumbBase64, draft.username || draft.displayName || 'D', 68)}</span>
              <div style="min-width:0; flex:1; display:flex; flex-direction:column; gap:3px;">
                <strong class="profile-display-name">${esc(draft.displayName || draft.username || localizedText(lang, 'Profilini Oluştur', 'Set Up Profile'))}</strong>
                <div style="display:flex; align-items:center; gap:6px; flex-wrap:wrap;">
                  ${draft.username ? `<span class="accent-note" style="font-size:13px;">@${esc(draft.username)}</span>` : `<span class="muted-note" style="font-size:12px;">${localizedText(lang, 'Henüz kullanıcı adı yok', 'No username set')}</span>`}
                  <span class="privacy-badge">${svgIcon(draft.isPrivate ? 'lock' : 'publicGlobe', 12)} ${draft.isPrivate ? localizedText(lang, 'Gizli', 'Private') : localizedText(lang, 'Açık', 'Public')}</span>
                </div>
                ${draft.bio ? `<p class="profile-bio-text">${esc(draft.bio)}</p>` : ''}
              </div>
            </div>
            ${draft.styleTags?.length ? `<div class="wrap-row">${draft.styleTags.map((t) => `<span class="style-vibe-tag">${esc(t)}</span>`).join('')}</div>` : ''}

            <div class="profile-follow-counts">
              <button type="button" class="profile-count-btn" id="phFollowersBtn">${followersHtml}<span>${localizedText(lang, 'Takipçi', 'Followers')}</span></button>
              <button type="button" class="profile-count-btn" id="phFollowingBtn">${followingHtml}<span>${localizedText(lang, 'Takip', 'Following')}</span></button>
            </div>

            <div class="pp-actions-row-2">
              <button type="button" class="btn-secondary btn-sm" id="phGoEditBtn">${svgIcon('edit', 15)} ${localizedText(lang, 'Düzenle', 'Edit')}</button>
              <button type="button" class="btn-primary btn-sm" id="phShareProfileBtn">${svgIcon('share', 15)} ${localizedText(lang, 'Profilimi Paylaş', 'Share Profile')}</button>
            </div>
          </div>

          ${renderAccountSecurityCardHtml({ profile: draft, authState: getAuthAccountState(), lang, idPrefix: 'phAcc' })}

          ${pendingRequests.length > 0 ? `
            <div class="card" style="background:var(--accent-soft); border-color:var(--accent); display:flex; flex-direction:column; gap:8px;">
              <strong style="font-size:13px;">${localizedText(lang, `Takip İstekleri (${pendingRequests.length})`, `Follow Requests (${pendingRequests.length})`)}</strong>
              ${pendingRequests.map((rq) => `
                <div style="display:flex; align-items:center; justify-content:space-between; gap:8px;">
                  <div data-ph-req-uid="${esc(rq.uid)}" style="display:flex; align-items:center; gap:8px; min-width:0; flex:1; cursor:pointer;">
                    ${avatarCircleHtml(rq.avatarBase64, rq.username || rq.displayName, 32)}
                    <div style="min-width:0;">
                      <strong style="font-size:13px; display:block;">${esc(rq.displayName || rq.username || 'Kullanıcı')}</strong>
                      ${rq.username ? `<span class="muted-note" style="font-size:11px;">@${esc(rq.username)}</span>` : ''}
                    </div>
                  </div>
                  <div style="display:flex; gap:4px;">
                    <button type="button" class="btn-primary btn-sm" data-acc-req="${esc(rq.uid)}">${localizedText(lang, 'Onayla', 'Accept')}</button>
                    <button type="button" class="btn-danger-outline btn-sm" data-dec-req="${esc(rq.uid)}">${localizedText(lang, 'Reddet', 'Decline')}</button>
                  </div>
                </div>
              `).join('')}
            </div>
          ` : ''}

          ${renderWardrobeSummaryPublicCard(localSum, lang, true)}
          <div id="phShowcaseWrap"></div>
        `;

        const drawSelfShowcase = () => {
          const scWrap = mountEl.querySelector('#phShowcaseWrap');
          if (!scWrap) return;
          scWrap.innerHTML = renderShowcaseSectionsHtml(localShowcase, lang, {
            activeSection: previewSection,
            isSelf: true
          });
          scWrap.querySelectorAll('[data-sc-filter]').forEach((chip) => {
            chip.addEventListener('click', () => {
              previewSection = chip.dataset.scFilter || 'all';
              drawSelfShowcase();
            });
          });
          scWrap.querySelector('#phAddCustomShortcutBtn')?.addEventListener('click', () => {
            if ((draft.customShowcaseItems || []).length >= 8) {
              showToast(localizedText(lang, 'En fazla 8 özel parça eklenebilir', 'Max 8 custom items'));
              return;
            }
            pickFilesFromInput('customShowcaseInput').then(async (files) => {
              const f = files[0];
              if (!f) return;
              try {
                const raw = await fileToOrientedDataUrl(f, 800);
                const compressed = await compressGarmentPhotoForCloud(raw, 680, 210000);
                const nm = window.prompt(localizedText(lang, 'Özel parça adı:', 'Custom piece name:'), localizedText(lang, 'Özel Parçam', 'My Custom Piece'));
                if (nm === null) return;
                const secs = new Set(draft.showcaseSections || []);
                secs.add('custom');
                draft.showcaseSections = [...secs];
                const nextCustomItems = [
                  ...(draft.customShowcaseItems || []),
                  {
                    id: createId('sc'),
                    name: (nm.trim() || localizedText(lang, 'Özel Parçam', 'Custom Piece')).slice(0, 120),
                    category: CATEGORIES[0].id,
                    priceText: '',
                    productUrl: '',
                    notes: '',
                    photoBase64: compressed,
                    createdAtMs: Date.now()
                  }
                ];
                draft = await saveAndSyncProfile(
                  { ...draft, customShowcaseItems: nextCustomItems },
                  appState.items || [],
                  appState.outfits || [],
                  photoMap,
                  lang,
                  { onStatus: (msg) => showToast(msg) }
                );
                onProfileUpdated?.();
                renderPreview();
              } catch (err) {
                showToast(err?.message || localizedText(lang, 'Görsel eklenemedi', 'Could not add image'));
              }
            });
          });
          bindShowcaseItemClicks(scWrap, localShowcase, ctx);
        };
        drawSelfShowcase();

        mountEl.querySelector('#phAvatarZoomBtn')?.addEventListener('click', () => {
          openAvatarZoomModal({ avatarSrc: draft.avatarBase64 || draft.avatarThumbBase64, displayName: draft.displayName, username: draft.username, uid: uid || getStoredUid(), lang });
        });
        mountEl.querySelector('#phGoEditBtn')?.addEventListener('click', () => {
          activeSubTab = 'edit';
          updateTabBtns();
          renderSubTab();
        });
        mountEl.querySelector('#phShareProfileBtn')?.addEventListener('click', triggerSelfShare);
        mountEl.querySelector('#phFollowersBtn')?.addEventListener('click', () => {
          if (!uid) return;
          openFollowListModal({ targetUid: uid, followers: true, openModal, onSelectUser: (t) => openPublicProfileModal({ ...ctx, targetUidOrUsername: t, isUsername: false }), lang, S });
        });
        mountEl.querySelector('#phFollowingBtn')?.addEventListener('click', () => {
          if (!uid) return;
          openFollowListModal({ targetUid: uid, followers: false, openModal, onSelectUser: (t) => openPublicProfileModal({ ...ctx, targetUidOrUsername: t, isUsername: false }), lang, S });
        });
        mountEl.querySelectorAll('[data-ph-req-uid]').forEach((el) => el.addEventListener('click', () => {
          const reqUid = el.dataset.phReqUid;
          if (!reqUid) return;
          openPublicProfileModal({ ...ctx, targetUidOrUsername: reqUid, isUsername: false });
        }));
        mountEl.querySelectorAll('[data-acc-req]').forEach((b) => b.addEventListener('click', async () => {
          const ok = await requireUsernameOrPrompt(ctx, localizedText(lang, 'Takip isteğini onaylamak için önce kullanıcı adı oluşturmalısın.', 'Create a username before accepting follow requests.'));
          if (!ok) return;
          draft = loadLocalProfile();
          await acceptFollowRequest(b.dataset.accReq).catch((e) => showToast(e?.message || 'Hata'));
          await loadCloudState();
        }));
        mountEl.querySelectorAll('[data-dec-req]').forEach((b) => b.addEventListener('click', async () => {
          if (!uid) return;
          await unfollowOrCancel(b.dataset.decReq, uid).catch((e) => showToast(e?.message || 'Hata'));
          await loadCloudState();
        }));
        bindAccountSecurityCardEvents({
          root: mountEl,
          idPrefix: 'phAcc',
          openModal,
          showToast,
          lang,
          appState,
          photoMap,
          onRefresh: () => {
            draft = loadLocalProfile();
            myBundle = null;
            pendingRequests = [];
            blockedAccounts = [];
            onProfileUpdated?.();
            renderSubTab();
            loadCloudState();
          },
          onAccountChanged: () => onAccountChanged?.()
        });
      };

      const renderEdit = () => {
        const vis = draft.statsVisibility || DEFAULT_STATS_VISIBILITY;
        const visRows = [
          ['showTotalItems', localizedText(lang, 'Toplam Kıyafet & Fotoğraf Sayısı', 'Total Clothes & Photos')],
          ['showColorPalette', localizedText(lang, 'Gardırop Renk Paleti', 'Wardrobe Color Palette')],
          ['showFavoriteCount', localizedText(lang, 'Favori Parça Sayısı', 'Favorite Count')],
          ['showWishlistCount', localizedText(lang, 'İstek Listesi Sayısı', 'Wishlist Count')],
          ['showOutfitCount', localizedText(lang, 'Kayıtlı Kombin Sayısı', 'Saved Outfits Count')],
          ['showCategoryBreakdown', localizedText(lang, 'Kategori Dağılımı', 'Category Breakdown')],
          ['showTopColors', localizedText(lang, 'En Baskın Renkler', 'Top Wardrobe Colors')],
          ['showTopSubCategories', localizedText(lang, 'En Çok Bulunan Kıyafet Türleri', 'Top Clothing Types')],
          ['showEstimatedValue', localizedText(lang, 'Tahmini Dolap & İstek Değeri (₺)', 'Estimated Wardrobe Value')]
        ];
        const secRows = [
          ['favorites', localizedText(lang, 'Favorilerim', 'My Favorites')],
          ['wishlist', localizedText(lang, 'İstek Listem', 'My Wishlist')],
          ['selected', localizedText(lang, 'Dolabımdan Seçtiklerim', 'Selected Pieces')],
          ['custom', localizedText(lang, 'Özel Parçalarım', 'Custom Pieces')]
        ];
        const allItems = appState.items || [];

        mountEl.innerHTML = `
          ${renderAccountSecurityCardHtml({ profile: draft, authState: getAuthAccountState(), lang, idPrefix: 'peAcc' })}
          <div class="card" style="display:flex; flex-direction:column; gap:10px;">
            <strong style="font-size:14px;">${localizedText(lang, 'Profil Fotoğrafı & Kimlik', 'Avatar & Identity')}</strong>
            <div style="display:flex; align-items:center; gap:12px;">
              ${avatarCircleHtml(draft.avatarBase64 || draft.avatarThumbBase64, draft.username || draft.displayName || 'D', 60)}
              <div class="wrap-row" style="flex:1;">
                <button type="button" class="btn-secondary btn-sm" id="peAvGal">${svgIcon('photoLibrary', 14)} ${localizedText(lang, 'Galeri', 'Gallery')}</button>
                <button type="button" class="btn-secondary btn-sm" id="peAvCam">${svgIcon('camera', 14)} ${localizedText(lang, 'Kamera', 'Camera')}</button>
                ${(draft.avatarBase64 || draft.avatarThumbBase64) ? `<button type="button" class="btn-danger-outline btn-sm" id="peAvDel">${localizedText(lang, 'Kaldır', 'Remove')}</button>` : ''}
              </div>
            </div>
            <label class="muted-note" style="font-size:11px; font-weight:600;">${localizedText(lang, 'Kullanıcı Adı (@)', 'Username (@)')}</label>
            <div style="display:flex; gap:6px;">
              <input type="text" class="input-field" id="peUsername" value="${esc(draft.username || '')}" placeholder="orn: kerem_style" maxlength="24" autocapitalize="off" spellcheck="false" style="flex:1;" />
              <button type="button" class="btn-secondary btn-sm" id="peCheckUserBtn">${localizedText(lang, 'Kontrol Et', 'Check')}</button>
            </div>
            <div id="peUserStatus" class="muted-note" style="font-size:11px;">${localizedText(lang, '3-24 karakter: a-z, 0-9, _ veya .', '3-24 chars: a-z, 0-9, _ or .')}</div>

            <label class="muted-note" style="font-size:11px; font-weight:600;">${localizedText(lang, 'Görünen Ad', 'Display Name')}</label>
            <input type="text" class="input-field" id="peDisplayName" value="${esc(draft.displayName || '')}" placeholder="Ad Soyad" maxlength="50" />

            <label class="muted-note" style="font-size:11px; font-weight:600;">${localizedText(lang, 'Açıklama (Bio)', 'Bio')}</label>
            <textarea class="input-field" id="peBio" rows="2" maxlength="220" placeholder="${localizedText(lang, 'Stilini veya dolap temanı anlat...', 'Describe your style...')}">${esc(draft.bio || '')}</textarea>

            <label class="muted-note" style="font-size:11px; font-weight:600;">${localizedText(lang, 'Tarz Etiketleri (En fazla 4)', 'Style Tags (Up to 4)')}</label>
            <div class="wrap-row" id="peStyleTags">
              ${STYLE_VIBE_PRESETS.map((tag) => `<button type="button" class="chip-pill compact ${(draft.styleTags || []).includes(tag) ? 'selected' : ''}" data-ptag="${esc(tag)}">${esc(tag)}</button>`).join('')}
            </div>
          </div>

          <div class="card" style="display:flex; flex-direction:column; gap:10px;">
            <strong style="font-size:14px;">${localizedText(lang, 'Gizlilik Ayarı', 'Account Privacy')}</strong>
            <div class="seg-toggle">
              <button type="button" class="seg-btn ${!draft.isPrivate ? 'active' : ''}" id="pePublicBtn">${svgIcon('publicGlobe', 15)} ${localizedText(lang, 'Herkese Açık', 'Public')}</button>
              <button type="button" class="seg-btn ${draft.isPrivate ? 'active' : ''}" id="pePrivateBtn">${svgIcon('lock', 15)} ${localizedText(lang, 'Gizli Profil', 'Private')}</button>
            </div>
            <p class="muted-note" style="margin:0; font-size:11px;">
              ${draft.isPrivate
                ? localizedText(lang, 'Dolap özetin ve sergi parçaların yalnızca onayladığın takipçilere görünür.', 'Only approved followers can view your summary & showcase.')
                : localizedText(lang, 'Profil linkinle herkes dolap özetini ve seçtiğin vitrini görebilir.', 'Anyone with your link or searching can view your profile.')}
            </p>
          </div>

          <div class="card" style="display:flex; flex-direction:column; gap:8px;">
            <strong style="font-size:14px;">${localizedText(lang, 'Paylaşılan İstatistikleri Seç', 'Shared Summary Statistics Visibility')}</strong>
            <p class="muted-note" style="margin:0 0 4px; font-size:11px;">${localizedText(lang, 'Profilinde hangi istatistiklerin görünüp gizleneceğini seç:', 'Choose which stats to show or hide on your shared profile:')}</p>
            ${visRows.map(([k, lbl]) => `
              <label class="profile-toggle-row">
                <span>${esc(lbl)}</span>
                <input type="checkbox" class="dk-switch" data-vis="${esc(k)}" ${vis[k] ? 'checked' : ''} />
              </label>
            `).join('')}
          </div>

          <div class="card" style="display:flex; flex-direction:column; gap:10px;">
            <strong style="font-size:14px;">${localizedText(lang, 'Profilde Sergilenecek Kıyafetler', 'Showcase Sections')}</strong>
            ${secRows.map(([secKey, lbl]) => `
              <label class="profile-toggle-row">
                <span>${esc(lbl)}</span>
                <input type="checkbox" class="dk-switch" data-sec="${esc(secKey)}" ${(draft.showcaseSections || []).includes(secKey) ? 'checked' : ''} />
              </label>
            `).join('')}

            ${(draft.showcaseSections || []).includes('selected') ? `
              <div style="margin-top:6px;">
                <span class="muted-note" style="font-size:11px; font-weight:600; display:block; margin-bottom:6px;">${localizedText(lang, 'Dolabından Sergileyeceğin Parçaları Seç (maks 12):', 'Pick Wardrobe Pieces to Showcase (max 12):')}</span>
                <div class="wrap-row" style="max-height:150px; overflow-y:auto;">
                  ${allItems.map((it) => {
                    const sel = (draft.selectedShowcaseItemIds || []).includes(it.id);
                    return `<button type="button" class="chip-pill compact ${sel ? 'selected' : ''}" data-sel-it="${esc(it.id)}">${esc(it.name || displaySubCategory(it.subCategory, lang))}</button>`;
                  }).join('')}
                </div>
              </div>
            ` : ''}

            ${(draft.showcaseSections || []).includes('custom') ? `
              <div style="margin-top:6px; display:flex; flex-direction:column; gap:8px;">
                <div style="display:flex; justify-content:space-between; align-items:center;">
                  <span class="muted-note" style="font-size:11px; font-weight:600;">${localizedText(lang, 'Özel Parçalar', 'Custom Pieces')} (${(draft.customShowcaseItems || []).length}/8)</span>
                  <button type="button" class="btn-secondary btn-sm" id="peAddCustomBtn">${svgIcon('add', 14)} ${localizedText(lang, 'Fotoğraf Yükle', 'Upload Piece')}</button>
                </div>
                ${(draft.customShowcaseItems || []).map((cu) => `
                  <div style="display:flex; align-items:center; justify-content:space-between; gap:8px; padding:6px 8px; border-radius:10px; background:var(--secondary);">
                    <div style="display:flex; align-items:center; gap:8px; min-width:0;">
                      ${safeImgSrc(cu.photoBase64) ? `<img src="${safeImgSrc(cu.photoBase64)}" style="width:36px; height:36px; border-radius:8px; object-fit:cover;" />` : ''}
                      <span style="font-size:12px; font-weight:600;">${esc(cu.name)}</span>
                    </div>
                    <button type="button" class="btn-icon-ghost" data-del-custom="${esc(cu.id)}" style="color:var(--danger-vivid, #DC2626);">${svgIcon('deleteOutline', 16)}</button>
                  </div>
                `).join('')}
              </div>
            ` : ''}
          </div>

          <div class="card" style="display:flex; flex-direction:column; gap:8px;" id="peBlockedSection">
            <div style="display:flex; align-items:center; gap:6px;">
              <span style="color:var(--danger-vivid, #DC2626); display:inline-flex;">${svgIcon('block', 16)}</span>
              <strong style="font-size:14px;">${localizedText(lang, `Engellenen Hesaplar (${blockedAccounts.length})`, `Blocked Accounts (${blockedAccounts.length})`)}</strong>
            </div>
            ${blockedAccounts.length === 0
              ? `<div class="muted-note" style="font-size:12px;">${localizedText(lang, 'Engellediğin kullanıcı bulunmuyor.', 'You have not blocked anyone.')}</div>`
              : blockedAccounts.map((bl) => `
                <div style="display:flex; align-items:center; justify-content:space-between; gap:8px; padding:6px 8px; border-radius:10px; background:var(--secondary);">
                  <div style="display:flex; align-items:center; gap:8px; min-width:0; flex:1;">
                    ${avatarCircleHtml(bl.avatarBase64, bl.displayName || bl.username, 30)}
                    <div style="min-width:0;">
                      <div style="font-size:12px; font-weight:600; white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${esc(bl.displayName || bl.username || 'Kullanıcı')}</div>
                      ${bl.username ? `<div class="muted-note" style="font-size:11px;">@${esc(bl.username)}</div>` : ''}
                    </div>
                  </div>
                  <button type="button" class="btn-secondary btn-sm" data-unblock-uid="${esc(bl.uid)}">${localizedText(lang, 'Engeli Kaldır', 'Unblock')}</button>
                </div>
              `).join('')}
          </div>
        `;

        const pickAv = (inputId) => {
          bindDraftInputs();
          pickFilesFromInput(inputId).then(async (files) => {
            const f = files[0];
            if (!f) return;
            try {
              await validateSocialImageFile(f, { allowGif: false, lang });
              const raw = await fileToOrientedDataUrl(f, 512);
              const pair = await compressAvatarPair(raw);
              draft = { ...draft, ...pair };
              renderEdit();
            } catch (err) {
              showToast(sanitizeErrorMessage(err, localizedText(lang, 'Fotoğraf yüklenemedi', 'Could not load image')));
            }
          });
        };
        mountEl.querySelector('#peAvGal')?.addEventListener('click', () => pickAv('avatarGalleryInput'));
        mountEl.querySelector('#peAvCam')?.addEventListener('click', () => pickAv('avatarCameraInput'));
        mountEl.querySelector('#peAvDel')?.addEventListener('click', () => {
          bindDraftInputs();
          draft = { ...draft, avatarBase64: '', avatarThumbBase64: '' };
          renderEdit();
        });

        mountEl.querySelector('#peCheckUserBtn')?.addEventListener('click', async () => {
          bindDraftInputs();
          const stEl = mountEl.querySelector('#peUserStatus');
          const norm = normalizeUsername(draft.username);
          if (!isValidUsername(norm)) {
            if (stEl) { stEl.textContent = localizedText(lang, 'Geçersiz format (3-24 karakter: a-z, 0-9, _, .)', 'Invalid format'); stEl.style.color = 'var(--danger)'; }
            return;
          }
          const modCheck = validateUsernameModeration(norm, lang);
          if (!modCheck.allowed) {
            if (stEl) { stEl.textContent = modCheck.message; stEl.style.color = 'var(--danger)'; }
            return;
          }
          try {
            const ok = await checkUsernameAvailable(norm);
            if (stEl) {
              stEl.textContent = ok ? localizedText(lang, `@${norm} uygun!`, `@${norm} is available!`) : localizedText(lang, `@${norm} başka biri tarafından alınmış`, `@${norm} is taken`);
              stEl.style.color = ok ? 'var(--olive)' : 'var(--danger)';
            }
          } catch (e) {
            if (stEl) { stEl.textContent = e?.message || 'Hata'; stEl.style.color = 'var(--danger)'; }
          }
        });

        mountEl.querySelectorAll('[data-ptag]').forEach((b) => b.addEventListener('click', () => {
          bindDraftInputs();
          const tag = b.dataset.ptag;
          const cur = [...(draft.styleTags || [])];
          if (cur.includes(tag)) draft.styleTags = cur.filter((x) => x !== tag);
          else if (cur.length < 4) draft.styleTags = [...cur, tag];
          else showToast(localizedText(lang, 'En fazla 4 tarz etiketi seçebilirsin', 'Up to 4 style tags'));
          renderEdit();
        }));

        mountEl.querySelector('#pePublicBtn')?.addEventListener('click', () => { bindDraftInputs(); draft.isPrivate = false; renderEdit(); });
        mountEl.querySelector('#pePrivateBtn')?.addEventListener('click', () => { bindDraftInputs(); draft.isPrivate = true; renderEdit(); });

        mountEl.querySelectorAll('[data-vis]').forEach((cb) => cb.addEventListener('change', () => {
          draft.statsVisibility = { ...(draft.statsVisibility || DEFAULT_STATS_VISIBILITY), [cb.dataset.vis]: Boolean(cb.checked) };
        }));

        mountEl.querySelectorAll('[data-sec]').forEach((cb) => cb.addEventListener('change', () => {
          bindDraftInputs();
          const sec = cb.dataset.sec;
          const cur = new Set(draft.showcaseSections || []);
          if (cb.checked) cur.add(sec); else cur.delete(sec);
          draft.showcaseSections = [...cur];
          renderEdit();
        }));

        mountEl.querySelectorAll('[data-sel-it]').forEach((b) => b.addEventListener('click', () => {
          bindDraftInputs();
          const id = b.dataset.selIt;
          const cur = [...(draft.selectedShowcaseItemIds || [])];
          if (cur.includes(id)) draft.selectedShowcaseItemIds = cur.filter((x) => x !== id);
          else if (cur.length < 12) draft.selectedShowcaseItemIds = [...cur, id];
          renderEdit();
        }));

        mountEl.querySelector('#peAddCustomBtn')?.addEventListener('click', () => {
          bindDraftInputs();
          if ((draft.customShowcaseItems || []).length >= 8) { showToast(localizedText(lang, 'En fazla 8 özel parça eklenebilir', 'Max 8 custom items')); return; }
          pickFilesFromInput('customShowcaseInput').then(async (files) => {
            const f = files[0];
            if (!f) return;
            try {
              await validateSocialImageFile(f, { allowGif: false, lang });
              const raw = await fileToOrientedDataUrl(f, 800);
              const compressed = await compressGarmentPhotoForCloud(raw, 680, 210000);
              const nm = window.prompt(localizedText(lang, 'Özel parça adı:', 'Custom piece name:'), localizedText(lang, 'Özel Parçam', 'My Custom Piece'));
              if (nm === null) return;
              draft.customShowcaseItems = [
                ...(draft.customShowcaseItems || []),
                {
                  id: createId('sc'),
                  name: (nm.trim() || localizedText(lang, 'Özel Parçam', 'Custom Piece')).slice(0, 120),
                  category: CATEGORIES[0].id,
                  priceText: '',
                  productUrl: '',
                  notes: '',
                  photoBase64: compressed,
                  createdAtMs: Date.now()
                }
              ];
              renderEdit();
            } catch {
              showToast(localizedText(lang, 'Görsel eklenemedi', 'Could not add image'));
            }
          });
        });

        mountEl.querySelectorAll('[data-del-custom]').forEach((b) => b.addEventListener('click', () => {
          bindDraftInputs();
          draft.customShowcaseItems = (draft.customShowcaseItems || []).filter((x) => x.id !== b.dataset.delCustom);
          renderEdit();
        }));

        mountEl.querySelectorAll('[data-unblock-uid]').forEach((b) => b.addEventListener('click', async () => {
          const targetUid = b.dataset.unblockUid;
          b.disabled = true;
          try {
            await unblockUser(targetUid);
            blockedAccounts = blockedAccounts.filter((x) => x.uid !== targetUid);
            renderEdit();
            showToast(localizedText(lang, 'Engel kaldırıldı', 'Unblocked'));
          } catch (e) {
            showToast(e?.message || 'Hata');
            b.disabled = false;
          }
        }));
        bindAccountSecurityCardEvents({
          root: mountEl,
          idPrefix: 'peAcc',
          openModal,
          showToast,
          lang,
          appState,
          photoMap,
          onRefresh: () => {
            draft = loadLocalProfile();
            myBundle = null;
            pendingRequests = [];
            blockedAccounts = [];
            onProfileUpdated?.();
            renderSubTab();
            loadCloudState();
          },
          onAccountChanged: () => onAccountChanged?.()
        });
      };

      footerSaveBtn?.addEventListener('click', async () => {
        if (saving) return;
        bindDraftInputs();
        const prevLocal = loadLocalProfile();
        const cleanNewUser = normalizeUsername(draft.username);
        if (cleanNewUser && !isValidUsername(cleanNewUser)) {
          showToast(localizedText(lang, 'Kullanıcı adı 3-24 karakter olmalı (a-z, 0-9, _, .)', 'Username must be 3-24 chars (a-z, 0-9, _, .)'));
          return;
        }
        if (cleanNewUser && isReservedUsername(cleanNewUser)) {
          showToast(validateUsernameModeration(cleanNewUser, lang).message);
          return;
        }
        const acceptedCg = await ensureCommunityGuidelinesConsent({ openModal, showToast, lang });
        if (!acceptedCg) return;
        if (cleanNewUser && !normalizeUsername(prevLocal.username) && !getAuthAccountState().isEmailLinked) {
          openUsernameRequiredModal({
            openModal,
            showToast,
            lang,
            reasonText: localizedText(
              lang,
              'Yeni kullanıcı adını oluşturmak ve tüm cihazlardan erişmek için e-posta ve şifre belirle.',
              'Set an email and password to claim your new username and access it across devices.'
            ),
            items: appState.items || [],
            outfits: appState.outfits || [],
            photoMap,
            initialMode: 'register',
            prefillUsername: cleanNewUser,
            profileDraft: draft,
            onSuccess: (saved) => {
              draft = saved || loadLocalProfile();
              onProfileUpdated?.();
              activeSubTab = 'preview';
              updateTabBtns();
              renderSubTab();
              loadCloudState();
            },
            onAccountChanged: () => onAccountChanged?.()
          });
          return;
        }
        saving = true;
        syncFooterForTab();
        try {
          draft = await saveAndSyncProfile(
            draft,
            appState.items || [],
            appState.outfits || [],
            photoMap,
            lang,
            {
              onStatus: (msg) => {
                if (footerSaveBtn) footerSaveBtn.textContent = msg;
              }
            }
          );
          onProfileUpdated?.();
          activeSubTab = 'preview';
          updateTabBtns();
          renderSubTab();
          await loadCloudState();
          showToast(localizedText(lang, 'Profilin kaydedildi ve güncellendi', 'Profile saved & published'));
        } catch (e) {
          showToast(e?.message || 'Hata');
        } finally {
          saving = false;
          syncFooterForTab();
          if (activeSubTab === 'edit') renderEdit();
        }
      });

      const renderSubTab = () => {
        if (activeSubTab === 'preview') renderPreview();
        else renderEdit();
      };

      modalEl.querySelectorAll('[data-phtab]').forEach((b) => {
        b.addEventListener('click', () => {
          if (activeSubTab === 'edit') bindDraftInputs();
          activeSubTab = b.dataset.phtab;
          updateTabBtns();
          renderSubTab();
        });
      });

      syncFooterForTab();
      renderSubTab();
      loadCloudState();
    }
  });
}

// ==========================================
// 7) OUTFIT SHARE LINK & VIEWER MODALS
// ==========================================

export async function openShareOutfitModal({
  title,
  pieces,
  harmonyScore = 80,
  harmonyNote = '',
  weatherLabel = '',
  photoMap,
  openModal,
  showToast,
  lang,
  S,
  items,
  outfits,
  onProfileUpdated
}) {
  if (!pieces || !pieces.length) return;
  let profile = loadLocalProfile();
  let shared = null;
  const st = S();
  const outfitTitle = String(title || localizedText(lang, 'Kombinim', 'My Outfit'));

  openModal({
    title: localizedText(lang, 'Kombini Paylaş', 'Share Outfit'),
    subtitle: outfitTitle,
    bodyHtml: `
      <div id="soLoading" class="card" style="text-align:center; padding:26px 14px;">
        <div class="muted-note">${localizedText(lang, 'Kombin paylaşım linki hazırlanıyor...', 'Creating outfit link...')}</div>
      </div>
      <div id="soContent" style="display:none; flex-direction:column; gap:12px;"></div>
    `,
    footerHtml: `<button type="button" class="btn-secondary" id="soCloseBtn" style="width:100%;">${esc(st.close)}</button>`,
    onMount: async (close, modalEl) => {
      modalEl.querySelector('#soCloseBtn')?.addEventListener('click', close);
      const loadingEl = modalEl.querySelector('#soLoading');
      const contentEl = modalEl.querySelector('#soContent');

      const renderSharedBody = () => {
        if (!shared) return;
        const link = buildShareOutfitUrl(shared.shareId);
        const hasUsername = Boolean(normalizeUsername(profile.username));
        const ownerTag = hasUsername ? `@${shared.ownerUsername}` : (shared.ownerDisplayName || localizedText(lang, 'İsimsiz Kullanıcı', 'Anonymous'));

        contentEl.innerHTML = `
          <div class="card" style="display:flex; flex-direction:column; gap:10px;">
            <div style="display:flex; gap:12px; align-items:center;">
              ${avatarCircleHtml(profile.avatarThumbBase64 || profile.avatarBase64, ownerTag, 38)}
              <div style="min-width:0; flex:1;">
                <strong style="font-size:15px; display:block; white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${esc(shared.title)}</strong>
                <div style="font-size:12px; font-weight:600; color:var(--accent); margin-top:2px;">${esc(ownerTag)}</div>
                <div class="muted-note" style="font-size:11px; margin-top:2px;">${shared.pieces.length} ${localizedText(lang, 'parça', 'pieces')} · ${shared.harmonyScore}/100</div>
              </div>
            </div>
            ${Array.isArray(shared.pieces) && shared.pieces.length > 0 ? `
              <div style="display:flex; gap:6px; overflow-x:auto; padding-bottom:2px;">
                ${shared.pieces.map((p) => {
                  const pu = safeImgSrc(p.photoBase64 || '');
                  return `
                    <div style="width:52px; height:52px; border-radius:10px; border:1px solid var(--border); background:var(--secondary); overflow:hidden; display:flex; align-items:center; justify-content:center; flex-shrink:0;" title="${esc(p.name || '')}">
                      ${pu ? `<img src="${pu}" alt="${esc(p.name || '')}" style="width:100%; height:100%; object-fit:cover;" />` : `<span style="color:var(--ink-muted);">${svgIcon('checkroom', 20)}</span>`}
                    </div>
                  `;
                }).join('')}
              </div>
            ` : ''}
          </div>

          <div class="card" style="background:var(--secondary); display:flex; flex-direction:column; gap:8px;">
            <span class="muted-note" style="font-size:11px; font-weight:600;">${localizedText(lang, 'Kombin Bağlantısı (Web & Mobil Uygulamada Açılır)', 'Outfit Link (Opens in Web & Mobile App)')}</span>
            <input type="text" class="input-field" id="soLinkInput" readonly value="${esc(link)}" style="font-size:12px;" />
            <div class="btn-row">
              <button type="button" class="btn-secondary btn-sm" id="soCopyBtn">${svgIcon('contentCopy', 15)} ${localizedText(lang, 'Kopyala', 'Copy')}</button>
              <button type="button" class="btn-primary btn-sm" id="soNativeShareBtn">${svgIcon('share', 15)} ${localizedText(lang, 'Paylaş', 'Share')}</button>
            </div>
          </div>

          ${!hasUsername ? `
            <div class="share-username-callout" id="soQuickUserBox">
              <div style="display:flex; align-items:center; gap:8px;">
                <span style="color:var(--accent);">${svgIcon('personAdd', 18)}</span>
                <strong style="font-size:13px;">${localizedText(lang, 'Henüz bir kullanıcı adın yok', 'No username yet')}</strong>
              </div>
              <p class="muted-note" style="margin:4px 0 8px; font-size:12px;">
                ${localizedText(lang, 'Arkadaşlarının bu kombini senden geldiğini görebilmesi için hemen kullanıcı adı oluşturabilirsin.', 'Create a username right now so friends see this outfit comes from you.')}
              </p>
              <button type="button" class="btn-accent-outline btn-sm" id="soRevealQuickUserBtn" style="width:100%;">${svgIcon('personAdd', 15)} ${localizedText(lang, 'Hemen Kullanıcı Adı Oluştur', 'Create Username Now')}</button>
              <div id="soQuickUserForm" style="display:none; margin-top:10px; flex-direction:column; gap:8px;">
                <input type="text" class="input-field" id="soQuickUserInput" placeholder="${localizedText(lang, 'örn: kerem_style', 'e.g. alex_style')}" maxlength="24" autocapitalize="off" spellcheck="false" />
                <div class="muted-note" id="soQuickUserHint" style="font-size:11px;">${localizedText(lang, '3-24 karakter: küçük harf, rakam, _ veya .', '3-24 chars: lowercase letters, numbers, _ or .')}</div>
                <button type="button" class="btn-primary btn-sm" id="soQuickUserSaveBtn">${svgIcon('check', 15)} ${localizedText(lang, 'Oluştur ve Linke Ekle', 'Create & Attach to Link')}</button>
              </div>
            </div>
          ` : ''}
        `;

        contentEl.querySelector('#soCopyBtn')?.addEventListener('click', async () => {
          try {
            await navigator.clipboard.writeText(link);
            showToast(localizedText(lang, 'Link panoya kopyalandı', 'Link copied to clipboard'));
          } catch {
            contentEl.querySelector('#soLinkInput')?.select();
            showToast(link);
          }
        });

        contentEl.querySelector('#soNativeShareBtn')?.addEventListener('click', async () => {
          if (navigator.share) {
            try {
              await navigator.share({ title: shared.title, text: `${shared.title} - Dolabım`, url: link });
              return;
            } catch {
              // ignore cancel
            }
          }
          try {
            await navigator.clipboard.writeText(link);
            showToast(localizedText(lang, 'Link panoya kopyalandı', 'Link copied to clipboard'));
          } catch {
            showToast(link);
          }
        });

        contentEl.querySelector('#soRevealQuickUserBtn')?.addEventListener('click', () => {
          openUsernameRequiredModal({
            openModal,
            showToast,
            lang,
            reasonText: localizedText(
              lang,
              'Arkadaşlarının bu kombini senden geldiğini görebilmesi için hesabını oluştur veya mevcut hesabına giriş yap.',
              'Create an account or sign in so friends see this outfit comes from you.'
            ),
            items: items || [],
            outfits: outfits || [],
            photoMap,
            onSuccess: async (saved) => {
              profile = saved || loadLocalProfile();
              try {
                shared = await updateSharedOutfitOwner(shared, profile);
              } catch {
                // keep shared link usable even if user switched to another uid
              }
              onProfileUpdated?.();
              renderSharedBody();
            }
          });
        });

        contentEl.querySelector('#soQuickUserSaveBtn')?.addEventListener('click', async () => {
          const raw = contentEl.querySelector('#soQuickUserInput')?.value || '';
          const norm = normalizeUsername(raw);
          const hint = contentEl.querySelector('#soQuickUserHint');
          if (!isValidUsername(norm)) {
            if (hint) { hint.textContent = localizedText(lang, 'Geçersiz kullanıcı adı (3-24 karakter: a-z, 0-9, _, .)', 'Invalid username'); hint.style.color = 'var(--danger)'; }
            return;
          }
          const saveBtn = contentEl.querySelector('#soQuickUserSaveBtn');
          if (saveBtn) saveBtn.disabled = true;
          try {
            const avail = await checkUsernameAvailable(norm);
            if (!avail) {
              if (hint) { hint.textContent = localizedText(lang, `@${norm} başka biri tarafından alınmış`, `@${norm} is taken`); hint.style.color = 'var(--danger)'; }
              if (saveBtn) saveBtn.disabled = false;
              return;
            }
            profile = await saveAndSyncProfile(
              { ...profile, username: norm, displayName: profile.displayName || norm },
              items || [],
              outfits || [],
              photoMap,
              lang
            );
            shared = await updateSharedOutfitOwner(shared, profile);
            onProfileUpdated?.();
            renderSharedBody();
            showToast(localizedText(lang, `@${norm} kullanıcı adı linke eklendi`, `@${norm} attached to link`));
          } catch (err) {
            if (hint) { hint.textContent = err?.message || 'Hata'; hint.style.color = 'var(--danger)'; }
            if (saveBtn) saveBtn.disabled = false;
          }
        });
      };

      const attemptOutfitShare = async () => {
        loadingEl.style.display = '';
        loadingEl.innerHTML = `<div class="muted-note">${localizedText(lang, 'Kombin paylaşım linki hazırlanıyor...', 'Creating outfit link...')}</div>`;
        contentEl.style.display = 'none';
        try {
          shared = await shareOutfit({
            title: outfitTitle,
            pieces,
            harmonyScore,
            harmonyNote,
            weatherLabel,
            profile,
            photoMap,
            lang,
            onStatus: (msg) => {
              if (loadingEl) loadingEl.innerHTML = `<div class="muted-note">${esc(msg)}</div>`;
            }
          });
          loadingEl.style.display = 'none';
          contentEl.style.display = 'flex';
          renderSharedBody();
        } catch (err) {
          loadingEl.innerHTML = `
            <div style="color:var(--danger); font-size:13px; margin-bottom:10px;">${esc(err?.message || localizedText(lang, 'Kombin paylaşılamadı', 'Could not create outfit link'))}</div>
            <button type="button" class="btn-secondary btn-sm" id="soRetryBtn">${localizedText(lang, 'Tekrar Dene', 'Retry')}</button>
          `;
          loadingEl.querySelector('#soRetryBtn')?.addEventListener('click', attemptOutfitShare);
        }
      };
      await attemptOutfitShare();
    }
  });
}

export function openSharedOutfitViewerModal({
  shareId,
  openModal,
  showToast,
  lang,
  S,
  appState,
  photoMap,
  savePhotoDataUrl,
  createId,
  commitState,
  syncPhotosAndPersonalProfile,
  renderCurrentTab,
  onProfileUpdated,
  onOpenPublicProfile
}) {
  const st = S();
  openModal({
    title: localizedText(lang, 'Paylaşılan Kombin', 'Shared Outfit'),
    fullscreen: true,
    bodyHtml: `<div id="sovBody" style="display:flex; flex-direction:column; gap:12px;"><div class="card muted-note" style="text-align:center; padding:28px;">${localizedText(lang, 'Kombin yükleniyor...', 'Loading outfit...')}</div></div>`,
    footerHtml: `<button type="button" class="btn-secondary" id="sovCloseBtn" style="width:100%;">${esc(st.close)}</button>`,
    onMount: async (close, modalEl) => {
      modalEl.querySelector('#sovCloseBtn')?.addEventListener('click', close);
      const bodyEl = modalEl.querySelector('#sovBody');
      try {
        const [shared, likeInit] = await Promise.all([
          fetchSharedOutfit(shareId),
          fetchLikeInfo(`outfit_${shareId}`)
        ]);
        if (!shared) {
          bodyEl.innerHTML = `<div class="card muted-note" style="text-align:center; padding:28px;">${localizedText(lang, 'Paylaşılan kombin bulunamadı veya silinmiş.', 'Shared outfit not found.')}</div>`;
          return;
        }
        let { liked, count } = likeInit;
        const ownerTag = shared.ownerUsername ? `@${shared.ownerUsername}` : (shared.ownerDisplayName || localizedText(lang, 'Dolabım Kullanıcısı', 'Dolabım User'));

        const renderBody = () => {
          bodyEl.innerHTML = `
            <div class="card" id="sovOwnerRow" style="display:flex; align-items:center; justify-content:space-between; gap:10px; cursor:pointer;">
              <div style="display:flex; align-items:center; gap:10px; min-width:0;">
                ${avatarCircleHtml(shared.ownerAvatar, ownerTag, 38)}
                <div style="min-width:0;">
                  <strong style="font-size:14px; display:block;">${esc(shared.ownerDisplayName || ownerTag)}</strong>
                  ${shared.ownerUsername ? `<span class="accent-note" style="font-size:12px;">@${esc(shared.ownerUsername)}</span>` : ''}
                </div>
              </div>
              <span class="chip-pill compact">${localizedText(lang, 'Profile Git >', 'Profile >')}</span>
            </div>

            <div class="card" style="display:flex; flex-direction:column; gap:8px;">
              <div style="display:flex; align-items:center; justify-content:space-between; gap:8px;">
                <strong style="font-size:17px;">${esc(shared.title)}</strong>
                <div style="display:flex; align-items:center; gap:6px;">
                  <span class="chip-pill compact selected">${shared.harmonyScore}/100</span>
                  <button type="button" class="like-pill-btn ${liked ? 'liked' : ''}" id="sovLikeBtn">${svgIcon(liked ? 'favoriteFilled' : 'favoriteBorder', 16)} <span>${count}</span></button>
                </div>
              </div>
              ${shared.harmonyNote ? `<div class="muted-note" style="font-size:12px;">${esc(shared.harmonyNote)}</div>` : ''}
              ${shared.weatherLabel ? `<div class="accent-note" style="font-size:12px;">${localizedText(lang, 'Hava', 'Weather')}: ${esc(shared.weatherLabel)}</div>` : ''}
              <div class="muted-note" style="font-size:11px;">${shared.pieces.length} ${localizedText(lang, 'parça', 'pieces')}</div>
            </div>

            <div style="display:flex; flex-direction:column; gap:8px;">
              ${shared.pieces.map((p, idx) => {
                const ph = safeImgSrc(p.photoBase64 || '');
                return `
                  <div class="card" style="display:flex; align-items:center; gap:10px; padding:10px;">
                    <div style="width:60px; height:60px; border-radius:10px; background:#fff; border:1px solid var(--border); display:flex; align-items:center; justify-content:center; flex-shrink:0; overflow:hidden;">
                      ${ph ? `<img src="${ph}" alt="${esc(p.name)}" style="width:100%; height:100%; object-fit:contain;" />` : svgIcon('checkroom', 24)}
                    </div>
                    <div style="min-width:0; flex:1;">
                      <strong style="font-size:13px; display:block; white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${esc(p.name)}</strong>
                      <div class="muted-note" style="font-size:11px;">${esc(displayCategory(p.category, lang))} · ${esc(displaySubCategory(p.subCategory, lang))}</div>
                      ${p.priceText ? `<div class="accent-note" style="font-size:11px; font-weight:600;">${esc(p.priceText)}</div>` : ''}
                    </div>
                    <button type="button" class="btn-secondary btn-sm" data-sov-wish="${idx}">${localizedText(lang, 'İstek', 'Wish')}</button>
                  </div>
                `;
              }).join('')}
            </div>

            <button type="button" class="btn-primary" id="sovSaveAllBtn" style="width:100%;">${svgIcon('bookmarkAdd', 16)} ${localizedText(lang, 'Kombini Dolabıma Kaydet', 'Save Outfit to Closet')}</button>
          `;

          bodyEl.querySelector('#sovOwnerRow')?.addEventListener('click', () => {
            if (shared.ownerUid) {
              close();
              onOpenPublicProfile?.(shared.ownerUid, false);
            } else if (shared.ownerUsername) {
              close();
              onOpenPublicProfile?.(shared.ownerUsername, true);
            }
          });
          bodyEl.querySelector('#sovLikeBtn')?.addEventListener('click', async () => {
            const ok = await requireUsernameOrPrompt(
              { openModal, showToast, lang, appState, photoMap, onProfileUpdated },
              localizedText(lang, 'Beğenmek için önce kullanıcı adı oluşturmalısın.', 'Create a username before liking outfits.')
            );
            if (!ok) return;
            try {
              const res = await toggleLike(`outfit_${shareId}`);
              liked = res.liked;
              count = res.count;
              renderBody();
            } catch (e) {
              if (e?.code === 'USERNAME_REQUIRED' || String(e?.message || '').startsWith('USERNAME_REQUIRED:')) {
                await requireUsernameOrPrompt({ openModal, showToast, lang, appState, photoMap, onProfileUpdated });
              } else {
                showToast(e?.message || 'Hata');
              }
            }
          });
          bodyEl.querySelectorAll('[data-sov-wish]').forEach((btn) => btn.addEventListener('click', async () => {
            const p = shared.pieces[Number(btn.dataset.sovWish)];
            if (!p) return;
            btn.disabled = true;
            try {
              await importRemoteGarmentLocally({
                itemData: { ...p, photos: p.photoBase64 ? [p.photoBase64] : [] },
                asWishlist: true,
                appState,
                savePhotoDataUrl,
                createId,
                commitState,
                syncPhotosAndPersonalProfile,
                lang
              });
              showToast(localizedText(lang, 'İstek listene eklendi', 'Added to wishlist'));
              renderCurrentTab?.();
            } catch (err) {
              showToast(sanitizeErrorMessage(err));
            } finally {
              btn.disabled = false;
            }
          }));
          bodyEl.querySelector('#sovSaveAllBtn')?.addEventListener('click', async () => {
            const saveBtn = bodyEl.querySelector('#sovSaveAllBtn');
            if (saveBtn) saveBtn.disabled = true;
            try {
              const importedIds = [];
              for (const p of shared.pieces) {
                const it = await importRemoteGarmentLocally({
                  itemData: { ...p, photos: p.photoBase64 ? [p.photoBase64] : [] },
                  asWishlist: false,
                  appState,
                  savePhotoDataUrl,
                  createId,
                  commitState,
                  syncPhotosAndPersonalProfile,
                  lang
                });
                if (it?.id) importedIds.push(it.id);
              }
              const newOutfit = {
                id: createId('outfit'),
                title: (shared.title || localizedText(lang, 'Paylaşılan Kombin', 'Shared Outfit')).slice(0, 120),
                itemIds: importedIds,
                season: 'ALL',
                harmonyScore: shared.harmonyScore,
                harmonyNote: shared.harmonyNote,
                weatherTag: shared.weatherLabel || '',
                notes: shared.notes || '',
                createdAt: Date.now()
              };
              appState.outfits = [newOutfit, ...(appState.outfits || [])];
              commitState();
              trackFeature('shared_outfit_import');
              showToast(localizedText(lang, 'Kombin dolabına kaydedildi', 'Outfit saved to closet'));
              renderCurrentTab?.();
              close();
            } catch (e) {
              showToast(e?.message || 'Hata');
              if (saveBtn) saveBtn.disabled = false;
            }
          });
        };

        renderBody();
      } catch (err) {
        bodyEl.innerHTML = `<div class="card muted-note" style="color:var(--danger);">${esc(err?.message || 'Hata')}</div>`;
      }
    }
  });
}
