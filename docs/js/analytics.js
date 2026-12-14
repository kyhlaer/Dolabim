const FIREBASE_PROJECT_ID = 'dolabim-stats';
const FIREBASE_API_KEY = 'AIzaSyDcAnCMY6oXLShrR36brMLr6_d7Dhu1DGQ';
const APP_VERSION = '1.43.299';
const STORAGE_KEY = 'dolabim_telemetry_v1';
const MIN_VALID_EPOCH_MS = 1700000000001;
const MAX_VALID_EPOCH_MS = 4102444800000;
const UID_REGEX = /^[A-Za-z0-9_-]{1,128}$/;

let started = false;
let isOnline = false;
let sessionStartedAtMs = 0;
let lastActiveAtMs = 0;
let sessionId = '';
let baseLifetimeSec = 0;
let entrySource = 'web_load';
let currentTab = 'wardrobe';
let lastTabSwitchAtMs = 0;
let currentTheme = 'MODERN';
let currentLanguage = 'TR';
let wardrobeCounts = { items: 0, wishlist: 0, outfits: 0 };
let heartbeatTimer = null;
let soonFlushTimer = null;
let flushInFlight = false;
let flushQueued = false;
let pendingAuth = null;
let sessionGeneration = 0;
let memStore = {};

const sessionFeatureCounts = Object.create(null);
const sessionTabSeconds = Object.create(null);
const sessionFeatureSeconds = Object.create(null);
const featureTimers = new Map();
const recentEvents = [];

function isLoopbackHost() {
  const h = (window.location?.hostname || '').toLowerCase();
  return h === 'localhost' || h === '127.0.0.1' || h === '[::1]';
}

function clampStr(v, maxLen) {
  return String(v ?? '').slice(0, maxLen);
}

function clampInt(v, minVal, maxVal) {
  const n = Math.trunc(Number(v) || 0);
  return Math.max(minVal, Math.min(maxVal, n));
}

function readLocalStore() {
  try {
    const raw = window.localStorage?.getItem(STORAGE_KEY);
    if (raw === null || raw === undefined) {
      memStore = {};
      return {};
    }
    const parsed = JSON.parse(raw);
    if (parsed && typeof parsed === 'object') {
      memStore = { ...parsed };
      return { ...memStore };
    }
  } catch {
    // Safari Private / restricted WebViews fallback cleanly to memStore
  }
  return { ...memStore };
}

function writeLocalStore(data) {
  const changed = data.uid !== memStore.uid || data.idToken !== memStore.idToken;
  memStore = { ...(data && typeof data === 'object' ? data : {}) };
  try {
    window.localStorage?.setItem(STORAGE_KEY, JSON.stringify(memStore));
    if (changed) window.dispatchEvent(new Event('inbox-session-changed'));
  } catch {
    // ignore storage quota / Safari private errors
  }
}

export function isAnalyticsEnabled() {
  const st = readLocalStore();
  return st.enabled !== false;
}

export function setAnalyticsEnabled(enabled) {
  const st = readLocalStore();
  st.enabled = Boolean(enabled);
  writeLocalStore(st);
  if (!st.enabled) {
    stopWebTelemetry();
  } else if (!started) {
    startWebTelemetry({
      theme: currentTheme,
      language: currentLanguage,
      wardrobeCounts
    });
  }
}

export function storedNotificationSession() {
  const { uid, idToken, refreshToken, expiresAtMs } = readLocalStore();
  return UID_REGEX.test(uid || '') && refreshToken ? { uid, idToken, refreshToken, expiresAtMs, apiKey: FIREBASE_API_KEY } : null;
}

export function getStoredUid() {
  const st = readLocalStore();
  return UID_REGEX.test(st.uid || '') ? st.uid : '';
}

export function getFirebaseApiKey() {
  return FIREBASE_API_KEY;
}

const AUTH_EMAIL_REGEX = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;

export function isValidAuthEmail(raw) {
  const clean = String(raw || '').trim().toLowerCase();
  return clean.length >= 5 && clean.length <= 160 && AUTH_EMAIL_REGEX.test(clean);
}

export function validateAuthPassword(password, confirmPassword = null, lang = 'TR') {
  const pw = String(password || '');
  const isTr = lang === 'TR';
  if (pw.length < 6) {
    return isTr ? 'Şifre en az 6 karakter olmalıdır.' : 'Password must be at least 6 characters.';
  }
  if (pw.length > 128) {
    return isTr ? 'Şifre en fazla 128 karakter olabilir.' : 'Password must be at most 128 characters.';
  }
  if (confirmPassword !== null && pw !== String(confirmPassword || '')) {
    return isTr ? 'Şifreler birbiriyle eşleşmiyor.' : 'Passwords do not match.';
  }
  return '';
}

export function parseLoginIdentifier(raw) {
  const trimmed = String(raw || '').trim();
  if (!trimmed) return { kind: 'invalid', value: '' };
  if (trimmed.startsWith('@') && trimmed.indexOf('@', 1) === -1) {
    return { kind: 'username', value: trimmed.slice(1).trim() };
  }
  if (trimmed.includes('@')) {
    return { kind: 'email', value: trimmed.toLowerCase() };
  }
  return { kind: 'username', value: trimmed };
}

export function translateFirebaseAuthError(rawCodeOrMessage, lang = 'TR') {
  const isTr = lang === 'TR';
  const raw = String(rawCodeOrMessage || '').trim().toUpperCase();
  const code = raw.split(/[\s:]+/)[0] || raw;
  switch (code) {
    case 'EMAIL_EXISTS':
      return isTr
        ? 'Bu e-posta adresi başka bir hesapta zaten kullanılıyor. Giriş yapmayı deneyebilirsin.'
        : 'This email address is already in use by another account. Try signing in instead.';
    case 'INVALID_LOGIN_CREDENTIALS':
    case 'INVALID_PASSWORD':
    case 'WRONG_PASSWORD':
      return isTr
        ? 'Kullanıcı adı/e-posta veya şifre hatalı. Bilgilerini kontrol edip tekrar dene.'
        : 'Incorrect username/email or password. Please check your credentials and try again.';
    case 'EMAIL_NOT_FOUND':
    case 'USER_NOT_FOUND':
      return isTr
        ? 'Bu e-posta adresiyle kayıtlı bir hesap bulunamadı.'
        : 'No account found with this email address.';
    case 'WEAK_PASSWORD':
      return isTr
        ? 'Şifre çok zayıf. En az 6 karakterli daha güçlü bir şifre belirle.'
        : 'Password is too weak. Please use at least 6 characters.';
    case 'TOO_MANY_ATTEMPTS_TRY_LATER':
    case 'RESET_PASSWORD_EXCEED_LIMIT':
      return isTr
        ? 'Çok fazla deneme yapıldı. Lütfen birkaç dakika sonra tekrar dene.'
        : 'Too many attempts. Please wait a few minutes and try again.';
    case 'INVALID_EMAIL':
    case 'MISSING_EMAIL':
      return isTr
        ? 'Geçersiz e-posta adresi. Lütfen doğru bir e-posta gir.'
        : 'Invalid email address. Please enter a valid email.';
    case 'MISSING_PASSWORD':
      return isTr
        ? 'Lütfen şifreni gir.'
        : 'Please enter your password.';
    case 'USER_DISABLED':
      return isTr
        ? 'Bu hesap devre dışı bırakılmış.'
        : 'This account has been disabled.';
    case 'CREDENTIAL_TOO_OLD_LOGIN_AGAIN':
    case 'TOKEN_EXPIRED':
    case 'INVALID_ID_TOKEN':
      return isTr
        ? 'Oturumun yenilenmesi gerekiyor. Lütfen tekrar dene.'
        : 'Your session needs to be refreshed. Please try again.';
    case 'INVALID_OOB_CODE':
    case 'EXPIRED_OOB_CODE':
      return isTr
        ? 'Doğrulama bağlantısı geçersiz veya süresi dolmuş. Yeni bağlantı gönder.'
        : 'The verification link is invalid or has expired. Please request a new one.';
    case 'OPERATION_NOT_ALLOWED':
      return isTr
        ? 'E-posta/şifre girişi sunucuda etkinleştirilmemiş.'
        : 'Email/password sign-in is not enabled on the server.';
    default:
      return isTr
        ? 'Hesap işlemi tamamlanamadı. İnternet bağlantını kontrol edip tekrar dene.'
        : 'Account action could not be completed. Please check your connection and try again.';
  }
}

export const DEFAULT_OTP_COOLDOWN_SEC = 60;
export const DEFAULT_OTP_EXPIRES_SEC = 600;
const OTP_API_BASE = 'https://dolabim-otp.dolabim-api.workers.dev';
const OTP_CODE_REGEX = /^\d{6}$/;

export function sanitizeOtpCode(raw) {
  return String(raw || '').replace(/\D+/g, '').slice(0, 6);
}

export function isValidOtpCode(raw) {
  return OTP_CODE_REGEX.test(String(raw || '').trim());
}

export function remainingOtpCooldownSec(cooldownUntilMs, nowMs = Date.now()) {
  const until = Number(cooldownUntilMs) || 0;
  if (until <= 0) return 0;
  const rem = until - nowMs;
  if (rem <= 0) return 0;
  return Math.max(1, Math.min(600, Math.ceil(rem / 1000)));
}

export function translateOtpError(errorCode, { retryAfterSec = null, attemptsLeft = null, lang = 'TR' } = {}) {
  const isTr = lang === 'TR';
  const norm = String(errorCode || '').trim().toLowerCase();
  const safeRetry = Number.isFinite(Number(retryAfterSec)) && Number(retryAfterSec) > 0
    ? Math.trunc(Number(retryAfterSec))
    : null;
  const safeAttempts = attemptsLeft !== null && attemptsLeft !== undefined && Number.isFinite(Number(attemptsLeft)) && Number(attemptsLeft) >= 0
    ? Math.trunc(Number(attemptsLeft))
    : null;

  switch (norm) {
    case 'invalid_credentials':
      return isTr
        ? 'Kullanıcı adı veya şifre hatalı. Bilgilerini kontrol edip tekrar dene.'
        : 'Incorrect username or password. Please check your credentials and try again.';
    case 'invalid_username':
      return isTr
        ? 'Geçerli bir kullanıcı adı gir (3-24 karakter: a-z, 0-9, _, .).'
        : 'Please enter a valid username (3-24 characters: a-z, 0-9, _, .).';
    case 'cooldown':
      if (safeRetry !== null) {
        return isTr
          ? `Yeni doğrulama kodu istemek için ${safeRetry} saniye bekle.`
          : `Please wait ${safeRetry} seconds before requesting a new code.`;
      }
      return isTr
        ? 'Yeni doğrulama kodu istemeden önce biraz bekle.'
        : 'Please wait a moment before requesting a new code.';
    case 'rate_limited':
      if (safeRetry !== null) {
        return isTr
          ? `Çok fazla istek gönderildi. ${safeRetry} saniye sonra tekrar dene.`
          : `Too many requests. Please try again in ${safeRetry} seconds.`;
      }
      return isTr
        ? 'Çok fazla istek gönderildi. Lütfen birkaç dakika sonra tekrar dene.'
        : 'Too many requests. Please wait a few minutes and try again.';
    case 'invalid_email':
      return isTr
        ? 'Geçersiz e-posta adresi. Lütfen doğru bir e-posta gir.'
        : 'Invalid email address. Please enter a valid email.';
    case 'mail_send_failed':
      return isTr
        ? 'Doğrulama kodu e-postası gönderilemedi. Lütfen biraz sonra tekrar dene.'
        : 'Could not send the verification code email. Please try again shortly.';
    case 'invalid_code_format':
      return isTr
        ? 'Lütfen 6 haneli doğrulama kodunu eksiksiz gir.'
        : 'Please enter the full 6-digit verification code.';
    case 'invalid_code':
      if (safeAttempts !== null) {
        return isTr
          ? `Doğrulama kodu hatalı. Kalan deneme hakkı: ${safeAttempts}`
          : `Invalid verification code. Attempts left: ${safeAttempts}`;
      }
      return isTr
        ? 'Doğrulama kodu hatalı. Kodu kontrol edip tekrar dene.'
        : 'Invalid verification code. Please check the code and try again.';
    case 'expired_or_invalid':
      return isTr
        ? 'Doğrulama kodunun süresi dolmuş veya geçersiz. Yeni kod gönderip tekrar dene.'
        : 'This verification code has expired or is invalid. Please request a new code.';
    case 'too_many_attempts':
      return isTr
        ? 'Çok fazla hatalı deneme yapıldı. Lütfen yeni doğrulama kodu gönder.'
        : 'Too many incorrect attempts. Please request a new verification code.';
    case 'auth_service_unavailable':
      return isTr
        ? 'Kimlik doğrulama servisine şu anda ulaşılamıyor. Lütfen biraz sonra tekrar dene.'
        : 'Authentication service is currently unavailable. Please try again shortly.';
    case 'missing_config':
      return isTr
        ? 'Sunucu yapılandırması tamamlanmamış. Lütfen biraz sonra tekrar dene.'
        : 'Server configuration is incomplete. Please try again shortly.';
    default:
      return isTr
        ? 'Doğrulama servisine bağlanılamadı. İnternet bağlantını kontrol edip tekrar dene.'
        : 'Could not reach the verification service. Please check your connection and try again.';
  }
}

export function parseOtpSendResponse(data) {
  if (!data || typeof data !== 'object') {
    return { ok: false, challengeId: '', expiresInSec: DEFAULT_OTP_EXPIRES_SEC, cooldownSec: DEFAULT_OTP_COOLDOWN_SEC, error: 'network_error', retryAfterSec: null };
  }
  const ok = data.ok === true;
  const challengeId = String(data.challengeId || '').trim();
  const expiresInSec = Math.max(30, Math.min(3600, Math.trunc(Number(data.expiresInSec) || DEFAULT_OTP_EXPIRES_SEC)));
  const cooldownSec = Math.max(1, Math.min(600, Math.trunc(Number(data.cooldownSec) || DEFAULT_OTP_COOLDOWN_SEC)));
  const error = String(data.error || '').trim();
  const retryRaw = Number(data.retryAfterSec);
  const retryAfterSec = Number.isFinite(retryRaw) && retryRaw > 0 ? Math.trunc(retryRaw) : null;
  if (ok && !challengeId) {
    return { ok: false, challengeId: '', expiresInSec, cooldownSec, error: 'invalid_response', retryAfterSec: null };
  }
  return {
    ok,
    challengeId,
    expiresInSec,
    cooldownSec,
    error: ok ? '' : (error || 'unknown_error'),
    retryAfterSec
  };
}

export function parseOtpVerifyResponse(data) {
  if (!data || typeof data !== 'object') {
    return { ok: false, verified: false, error: 'network_error', attemptsLeft: null };
  }
  const verified = data.ok === true && data.verified === true;
  const error = String(data.error || '').trim();
  const attemptsRaw = data.attemptsLeft !== undefined && data.attemptsLeft !== null ? Number(data.attemptsLeft) : NaN;
  const attemptsLeft = Number.isFinite(attemptsRaw) && attemptsRaw >= 0 ? Math.trunc(attemptsRaw) : null;
  return {
    ok: verified,
    verified,
    error: verified ? '' : (error || 'invalid_code'),
    attemptsLeft
  };
}

export function parseUsernameLoginResponse(data) {
  if (!data || typeof data !== 'object') {
    return {
      ok: false,
      challengeId: '',
      maskedEmail: '',
      expiresInSec: DEFAULT_OTP_EXPIRES_SEC,
      cooldownSec: DEFAULT_OTP_COOLDOWN_SEC,
      error: 'network_error',
      retryAfterSec: null
    };
  }
  const ok = data.ok === true;
  const challengeId = String(data.challengeId || '').trim();
  const maskedEmail = String(data.maskedEmail || '').trim();
  const expiresInSec = Math.max(30, Math.min(3600, Math.trunc(Number(data.expiresInSec) || DEFAULT_OTP_EXPIRES_SEC)));
  const cooldownSec = Math.max(1, Math.min(600, Math.trunc(Number(data.cooldownSec) || DEFAULT_OTP_COOLDOWN_SEC)));
  const error = String(data.error || '').trim();
  const retryRaw = Number(data.retryAfterSec);
  const retryAfterSec = Number.isFinite(retryRaw) && retryRaw > 0 ? Math.trunc(retryRaw) : null;
  if (ok && !challengeId) {
    return {
      ok: false,
      challengeId: '',
      maskedEmail: '',
      expiresInSec,
      cooldownSec,
      error: 'invalid_response',
      retryAfterSec: null
    };
  }
  return {
    ok,
    challengeId,
    maskedEmail,
    expiresInSec,
    cooldownSec,
    error: ok ? '' : (error || 'unknown_error'),
    retryAfterSec
  };
}

export function parseUsernameVerifyResponse(data) {
  if (!data || typeof data !== 'object') {
    return {
      ok: false,
      verified: false,
      uid: '',
      email: '',
      idToken: '',
      refreshToken: '',
      expiresInSec: 3600,
      error: 'network_error',
      attemptsLeft: null
    };
  }
  const verified = data.ok === true && data.verified === true;
  const error = String(data.error || '').trim();
  const attemptsRaw = data.attemptsLeft !== undefined && data.attemptsLeft !== null ? Number(data.attemptsLeft) : NaN;
  const attemptsLeft = Number.isFinite(attemptsRaw) && attemptsRaw >= 0 ? Math.trunc(attemptsRaw) : null;
  if (!verified) {
    return {
      ok: false,
      verified: false,
      uid: '',
      email: '',
      idToken: '',
      refreshToken: '',
      expiresInSec: 3600,
      error: error || 'invalid_code',
      attemptsLeft
    };
  }
  const uid = String(data.uid || '').trim();
  const email = String(data.email || '').trim().toLowerCase();
  const idToken = String(data.idToken || '').trim();
  const refreshToken = String(data.refreshToken || '').trim();
  const expiresInSec = Math.max(120, Math.trunc(Number(data.expiresIn) || 3600));
  if (!UID_REGEX.test(uid) || !idToken || !refreshToken || !isValidAuthEmail(email)) {
    return {
      ok: false,
      verified: false,
      uid: '',
      email: '',
      idToken: '',
      refreshToken: '',
      expiresInSec: 3600,
      error: 'invalid_response',
      attemptsLeft
    };
  }
  return {
    ok: true,
    verified: true,
    uid,
    email,
    idToken,
    refreshToken,
    expiresInSec,
    error: '',
    attemptsLeft: null
  };
}

export function parseUsernamePasswordResetResponse(data) {
  if (!data || typeof data !== 'object') {
    return { ok: false, error: 'network_error', retryAfterSec: null };
  }
  const ok = data.ok === true;
  const error = String(data.error || '').trim();
  const retryRaw = Number(data.retryAfterSec);
  const retryAfterSec = Number.isFinite(retryRaw) && retryRaw > 0 ? Math.trunc(retryRaw) : null;
  return {
    ok,
    error: ok ? '' : (error || 'unknown_error'),
    retryAfterSec
  };
}

export async function sendOtpCode({ email, purpose, lang = 'TR' }) {
  const cleanEmail = String(email || '').trim().toLowerCase();
  const cleanPurpose = ['signup', 'link', 'login'].includes(purpose) ? purpose : 'login';
  if (!isValidAuthEmail(cleanEmail)) {
    return { ok: false, challengeId: '', expiresInSec: DEFAULT_OTP_EXPIRES_SEC, cooldownSec: DEFAULT_OTP_COOLDOWN_SEC, error: 'invalid_email', retryAfterSec: null };
  }
  try {
    const res = await fetch(`${OTP_API_BASE}/otp/send`, {
      method: 'POST',
      signal: AbortSignal.timeout(10000),
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        email: cleanEmail,
        purpose: cleanPurpose,
        lang: lang === 'EN' ? 'en' : 'tr'
      })
    });
    let data = null;
    try {
      data = await res.json();
    } catch {
      data = null;
    }
    return parseOtpSendResponse(data);
  } catch {
    return { ok: false, challengeId: '', expiresInSec: DEFAULT_OTP_EXPIRES_SEC, cooldownSec: DEFAULT_OTP_COOLDOWN_SEC, error: 'network_error', retryAfterSec: null };
  }
}

export async function verifyOtpCode({ challengeId, email, purpose, code }) {
  const cleanEmail = String(email || '').trim().toLowerCase();
  const cleanPurpose = ['signup', 'link', 'login'].includes(purpose) ? purpose : 'login';
  const cleanCode = sanitizeOtpCode(code);
  if (!challengeId || !isValidAuthEmail(cleanEmail) || !isValidOtpCode(cleanCode)) {
    return { ok: false, verified: false, error: 'invalid_code', attemptsLeft: null };
  }
  try {
    const res = await fetch(`${OTP_API_BASE}/otp/verify`, {
      method: 'POST',
      signal: AbortSignal.timeout(10000),
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        challengeId: String(challengeId),
        email: cleanEmail,
        purpose: cleanPurpose,
        code: cleanCode
      })
    });
    let data = null;
    try {
      data = await res.json();
    } catch {
      data = null;
    }
    return parseOtpVerifyResponse(data);
  } catch {
    return { ok: false, verified: false, error: 'network_error', attemptsLeft: null };
  }
}

export async function requestUsernameLogin({ username, password, lang = 'TR' }) {
  const cleanUser = String(username || '').trim().replace(/^@+/, '').toLowerCase();
  if (!cleanUser) {
    return parseUsernameLoginResponse({ ok: false, error: 'invalid_username' });
  }
  try {
    const res = await fetch(`${OTP_API_BASE}/auth/username/login`, {
      method: 'POST',
      signal: AbortSignal.timeout(10000),
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        username: cleanUser,
        password: String(password || ''),
        lang: lang === 'EN' ? 'en' : 'tr'
      })
    });
    let data = null;
    try {
      data = await res.json();
    } catch {
      data = null;
    }
    return parseUsernameLoginResponse(data);
  } catch {
    return parseUsernameLoginResponse(null);
  }
}

export async function requestUsernameResend({ challengeId, lang = 'TR' }) {
  const cleanId = String(challengeId || '').trim();
  if (!cleanId) {
    return parseUsernameLoginResponse({ ok: false, error: 'expired_or_invalid' });
  }
  try {
    const res = await fetch(`${OTP_API_BASE}/auth/username/resend`, {
      method: 'POST',
      signal: AbortSignal.timeout(10000),
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        challengeId: cleanId,
        lang: lang === 'EN' ? 'en' : 'tr'
      })
    });
    let data = null;
    try {
      data = await res.json();
    } catch {
      data = null;
    }
    return parseUsernameLoginResponse(data);
  } catch {
    return parseUsernameLoginResponse(null);
  }
}

export async function requestUsernameVerify({ challengeId, code }) {
  const cleanId = String(challengeId || '').trim();
  const cleanCode = sanitizeOtpCode(code);
  if (!cleanId) {
    return parseUsernameVerifyResponse({ ok: false, error: 'expired_or_invalid' });
  }
  if (!isValidOtpCode(cleanCode)) {
    return parseUsernameVerifyResponse({ ok: false, error: 'invalid_code_format' });
  }
  try {
    const res = await fetch(`${OTP_API_BASE}/auth/username/verify`, {
      method: 'POST',
      signal: AbortSignal.timeout(10000),
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        challengeId: cleanId,
        code: cleanCode
      })
    });
    let data = null;
    try {
      data = await res.json();
    } catch {
      data = null;
    }
    return parseUsernameVerifyResponse(data);
  } catch {
    return parseUsernameVerifyResponse(null);
  }
}

export async function requestUsernamePasswordReset({ username, lang = 'TR' }) {
  const cleanUser = String(username || '').trim().replace(/^@+/, '').toLowerCase();
  if (!cleanUser) {
    return parseUsernamePasswordResetResponse({ ok: false, error: 'invalid_username' });
  }
  try {
    const res = await fetch(`${OTP_API_BASE}/auth/username/password-reset`, {
      method: 'POST',
      signal: AbortSignal.timeout(10000),
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        username: cleanUser,
        lang: lang === 'EN' ? 'en' : 'tr'
      })
    });
    let data = null;
    try {
      data = await res.json();
    } catch {
      data = null;
    }
    return parseUsernamePasswordResetResponse(data);
  } catch {
    return parseUsernamePasswordResetResponse(null);
  }
}

export function getAuthAccountState() {
  const st = readLocalStore();
  const uid = UID_REGEX.test(st.uid || '') ? st.uid : '';
  const email = typeof st.authEmail === 'string' && isValidAuthEmail(st.authEmail)
    ? st.authEmail.trim().toLowerCase()
    : '';
  return {
    uid,
    email,
    isEmailLinked: Boolean(email),
    emailVerified: Boolean(email && st.emailVerified !== false)
  };
}

export function setAuthEmailVerified(verified) {
  const st = readLocalStore();
  st.emailVerified = Boolean(verified);
  writeLocalStore(st);
}

export async function ensureFirebaseAuth(forceRefresh = false) {
  return ensureAnonAuth(forceRefresh);
}

async function postIdentityToolkit(endpoint, payload) {
  const res = await fetch(`https://identitytoolkit.googleapis.com/v1/${endpoint}?key=${encodeURIComponent(FIREBASE_API_KEY)}`, {
    method: 'POST',
    signal: AbortSignal.timeout(10000),
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload)
  });
  let data = null;
  try {
    data = await res.json();
  } catch {
    data = null;
  }
  const errCode = String(data?.error?.message || '').trim();
  return { ok: res.ok, status: res.status, data, errCode };
}

export async function refreshFirebaseIdTokenDirect(refreshToken, expectedUid = '') {
  if (!refreshToken) return null;
  try {
    const res = await fetch(`https://securetoken.googleapis.com/v1/token?key=${encodeURIComponent(FIREBASE_API_KEY)}`, {
      method: 'POST',
      signal: AbortSignal.timeout(10000),
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: `grant_type=refresh_token&refresh_token=${encodeURIComponent(refreshToken)}`
    });
    if (!res.ok) return null;
    const d = await res.json();
    const uid = String(d?.user_id || '').trim();
    const idToken = String(d?.id_token || '').trim();
    const nextRefresh = String(d?.refresh_token || '').trim() || String(refreshToken);
    const expiresInSec = Math.max(120, Number(d?.expires_in || 3600) || 3600);
    if (!idToken || !UID_REGEX.test(uid)) return null;
    if (expectedUid && uid !== expectedUid) return null;
    return { uid, idToken, refreshToken: nextRefresh, expiresInSec };
  } catch {
    return null;
  }
}

export function commitVerifiedAuthSession({ uid, idToken, refreshToken = '', expiresInSec = 3600, email = '', emailVerified = true, resetProfileCache = false }) {
  if (!UID_REGEX.test(uid || '') || !idToken) return;
  sessionGeneration += 1;
  const st = readLocalStore();
  const prevUid = st.uid || '';
  const now = clampInt(Date.now(), MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS - 10000);
  const expSec = Math.max(60, (Number(expiresInSec) || 3600) - 90);
  const cleanEmail = String(email || '').trim().toLowerCase();
  const nextRefresh = refreshToken || (prevUid === uid ? (st.refreshToken || '') : '');
  if (prevUid !== uid || resetProfileCache) {
    sessionId = `${uid}_${now}`;
  }
  const nextStore = {
    ...st,
    uid,
    idToken,
    refreshToken: nextRefresh,
    expiresAtMs: Date.now() + expSec * 1000,
    authEmail: cleanEmail,
    emailVerified: Boolean(cleanEmail && emailVerified)
  };
  if (prevUid !== uid || resetProfileCache) {
    nextStore.profileUsername = '';
    nextStore.profileDisplayName = '';
    nextStore.profileAvatar = '';
  }
  writeLocalStore(nextStore);
  if (prevUid !== uid || resetProfileCache) {
    try { window.dispatchEvent(new Event('dolabim-auth-account-changed')); } catch {}
  }
}

export async function linkEmailPasswordToCurrentAccount(email, password, lang = 'TR', emailVerified = true) {
  const cleanEmail = String(email || '').trim().toLowerCase();
  if (!isValidAuthEmail(cleanEmail)) {
    throw new Error(translateFirebaseAuthError('INVALID_EMAIL', lang));
  }
  const pwErr = validateAuthPassword(password, null, lang);
  if (pwErr) throw new Error(pwErr);

  let auth = await ensureAnonAuth(false);
  if (!auth) {
    throw new Error(lang === 'TR' ? 'Sunucuya bağlanılamadı.' : 'Could not connect to server.');
  }
  let res = await postIdentityToolkit('accounts:update', {
    idToken: auth.idToken,
    email: cleanEmail,
    password: String(password),
    returnSecureToken: true
  });
  if (!res.ok && (res.errCode.includes('INVALID_ID_TOKEN') || res.errCode.includes('TOKEN_EXPIRED'))) {
    auth = await ensureAnonAuth(true);
    if (auth) {
      res = await postIdentityToolkit('accounts:update', {
        idToken: auth.idToken,
        email: cleanEmail,
        password: String(password),
        returnSecureToken: true
      });
    }
  }
  if (!res.ok) {
    throw new Error(translateFirebaseAuthError(res.errCode, lang));
  }
  const d = res.data || {};
  const nextUid = UID_REGEX.test(d.localId || '') ? d.localId : auth.uid;
  const nextToken = d.idToken || auth.idToken;
  const st = readLocalStore();
  const nextRefresh = d.refreshToken || st.refreshToken || '';
  const expiresInSec = Math.max(120, Number(d.expiresIn || 3600) || 3600);
  const expSec = Math.max(60, expiresInSec - 90);
  const linkedEmail = String(d.email || cleanEmail).trim().toLowerCase();
  sessionGeneration += 1;
  writeLocalStore({
    ...st,
    uid: nextUid,
    idToken: nextToken,
    refreshToken: nextRefresh,
    expiresAtMs: Date.now() + expSec * 1000,
    authEmail: linkedEmail,
    emailVerified: Boolean(emailVerified)
  });
  return { uid: nextUid, idToken: nextToken, refreshToken: nextRefresh, expiresInSec, email: linkedEmail };
}

export async function signInWithEmailPasswordUncommitted(email, password, lang = 'TR') {
  const cleanEmail = String(email || '').trim().toLowerCase();
  if (!isValidAuthEmail(cleanEmail)) {
    throw new Error(translateFirebaseAuthError('INVALID_EMAIL', lang));
  }
  if (!String(password || '')) {
    throw new Error(translateFirebaseAuthError('MISSING_PASSWORD', lang));
  }
  const res = await postIdentityToolkit('accounts:signInWithPassword', {
    email: cleanEmail,
    password: String(password),
    returnSecureToken: true
  });
  if (!res.ok) {
    throw new Error(translateFirebaseAuthError(res.errCode, lang));
  }
  const d = res.data || {};
  if (!UID_REGEX.test(d.localId || '') || !d.idToken) {
    throw new Error(translateFirebaseAuthError('UNKNOWN', lang));
  }
  const expiresInSec = Math.max(120, Number(d.expiresIn || 3600) || 3600);
  const signedEmail = String(d.email || cleanEmail).trim().toLowerCase();
  return {
    uid: d.localId,
    idToken: d.idToken,
    refreshToken: d.refreshToken || '',
    expiresInSec,
    expiresAtMs: Date.now() + Math.max(60, expiresInSec - 90) * 1000,
    email: signedEmail
  };
}

export async function sendPasswordResetEmail(email, lang = 'TR') {
  const cleanEmail = String(email || '').trim().toLowerCase();
  if (!isValidAuthEmail(cleanEmail)) {
    throw new Error(translateFirebaseAuthError('INVALID_EMAIL', lang));
  }
  const res = await postIdentityToolkit('accounts:sendOobCode', {
    requestType: 'PASSWORD_RESET',
    email: cleanEmail
  });
  if (!res.ok) {
    throw new Error(translateFirebaseAuthError(res.errCode, lang));
  }
  return { email: cleanEmail };
}

export async function signOutAndResetAuthSession() {
  sessionGeneration += 1;
  const st = readLocalStore();
  delete st.uid;
  delete st.idToken;
  delete st.refreshToken;
  delete st.expiresAtMs;
  delete st.authEmail;
  delete st.emailVerified;
  delete st.profileUsername;
  delete st.profileDisplayName;
  delete st.profileAvatar;
  sessionId = '';
  writeLocalStore(st);
  await signUpNewAnonUid().catch(() => null);
  try { window.dispatchEvent(new Event('dolabim-auth-account-changed')); } catch {}
}

export function updateTelemetryProfile({ username, displayName, avatarThumb } = {}) {
  const st = readLocalStore();
  if (typeof username === 'string') st.profileUsername = clampStr(username.trim(), 32);
  if (typeof displayName === 'string') st.profileDisplayName = clampStr(displayName.trim(), 60);
  if (typeof avatarThumb === 'string') {
    st.profileAvatar = (avatarThumb.startsWith('data:image/') && avatarThumb.length <= 35000) ? avatarThumb : '';
  }
  writeLocalStore(st);
  if (started && isOnline && !isLoopbackHost()) {
    flushNow(true, false);
  }
}

export function updateTelemetryContext({ theme, language, itemsCount, wishlistCount, outfitsCount } = {}) {
  if (typeof theme === 'string' && theme) currentTheme = clampStr(theme, 32);
  if (typeof language === 'string' && language) currentLanguage = clampStr(language, 12);
  if (Number.isFinite(itemsCount)) wardrobeCounts.items = clampInt(itemsCount, 0, 100000);
  if (Number.isFinite(wishlistCount)) wardrobeCounts.wishlist = clampInt(wishlistCount, 0, 100000);
  if (Number.isFinite(outfitsCount)) wardrobeCounts.outfits = clampInt(outfitsCount, 0, 100000);
}

function detectPlatform() {
  try {
    if (window.matchMedia?.('(display-mode: standalone)')?.matches || window.navigator?.standalone === true) {
      return 'web_pwa';
    }
  } catch {
    // ignore
  }
  return 'web_browser';
}

function detectDeviceSummary() {
  const ua = navigator.userAgent || '';
  let model = 'Web Browser';
  if (/iPhone/i.test(ua)) model = 'iPhone';
  else if (/iPad/i.test(ua)) model = 'iPad';
  else if (/Android/i.test(ua)) {
    const m = ua.match(/Android[^;]*;\s*([^)]+)\)/);
    model = m ? m[1].split('Build/')[0].trim() : 'Android Web';
  } else if (/Windows/i.test(ua)) model = 'Windows PC';
  else if (/Macintosh/i.test(ua)) model = 'Mac';
  else if (/Linux/i.test(ua)) model = 'Linux';

  let browser = 'Browser';
  if (/Edg\//i.test(ua)) browser = 'Edge';
  else if (/CriOS|Chrome/i.test(ua)) browser = 'Chrome';
  else if (/Safari/i.test(ua) && !/Chrome/i.test(ua)) browser = 'Safari';
  else if (/Firefox/i.test(ua)) browser = 'Firefox';

  let tz = '';
  try {
    tz = Intl.DateTimeFormat().resolvedOptions().timeZone || '';
  } catch {
    tz = '';
  }
  let netType = 'web';
  try {
    netType = navigator.onLine === false ? 'offline' : (navigator.connection?.effectiveType || 'web');
  } catch {
    netType = 'web';
  }

  return {
    deviceModel: clampStr(`${model} (${browser})`, 120),
    osInfo: clampStr(navigator.platform || browser, 100),
    screenSize: clampStr(`${window.screen?.width || window.innerWidth || 0}x${window.screen?.height || window.innerHeight || 0}`, 32),
    timezone: clampStr(tz, 64),
    networkType: clampStr(netType, 32)
  };
}

function accumulateTabSec(nowMs) {
  if (lastTabSwitchAtMs <= 0) {
    lastTabSwitchAtMs = nowMs;
    return;
  }
  const delta = clampInt((nowMs - lastTabSwitchAtMs) / 1000, 0, 7200);
  lastTabSwitchAtMs = nowMs;
  if (delta <= 0) return;
  sessionTabSeconds[currentTab] = (sessionTabSeconds[currentTab] || 0) + delta;
  const st = readLocalStore();
  st.lifeTabSecs = st.lifeTabSecs || {};
  if (Object.keys(st.lifeTabSecs).length < 10 || currentTab in st.lifeTabSecs) {
    st.lifeTabSecs[currentTab] = (Number(st.lifeTabSecs[currentTab]) || 0) + delta;
    writeLocalStore(st);
  }
}

function appendEvent(kind, name, detail = '') {
  const entry = clampStr(`${Date.now()}|${kind}|${name}|${String(detail).replace(/\|/g, '_')}`, 160);
  if (recentEvents.length >= 40) recentEvents.shift();
  recentEvents.push(entry);
}

function scheduleSoonFlush(delayMs = 2000) {
  if (!started || !isOnline || isLoopbackHost()) return;
  if (soonFlushTimer) clearTimeout(soonFlushTimer);
  soonFlushTimer = setTimeout(() => {
    soonFlushTimer = null;
    if (started && isOnline) flushNow(true, false);
  }, delayMs);
}

export function trackTabView(tabName) {
  if (!isAnalyticsEnabled()) return;
  const clean = clampStr(tabName || 'wardrobe', 32);
  if (currentTab === clean) return;
  accumulateTabSec(Date.now());
  currentTab = clean;
  appendEvent('tab', clean);
  scheduleSoonFlush(2000);
}

export function trackFeature(name, detail = '') {
  if (!isAnalyticsEnabled()) return;
  const clean = clampStr(String(name || '').replace(/\|/g, '_'), 40);
  if (!clean) return;
  sessionFeatureCounts[clean] = (sessionFeatureCounts[clean] || 0) + 1;
  const st = readLocalStore();
  st.lifeFeatCounts = st.lifeFeatCounts || {};
  if (Object.keys(st.lifeFeatCounts).length < 50 || clean in st.lifeFeatCounts) {
    st.lifeFeatCounts[clean] = (Number(st.lifeFeatCounts[clean]) || 0) + 1;
    writeLocalStore(st);
  }
  appendEvent('feature', clean, detail);
  scheduleSoonFlush(2200);
}

export function startFeatureTimer(name) {
  const clean = clampStr(name || '', 40);
  if (clean) featureTimers.set(clean, Date.now());
}

export function endFeatureTimer(name) {
  if (!isAnalyticsEnabled()) return;
  const clean = clampStr(name || '', 40);
  const s = featureTimers.get(clean);
  if (!s) return;
  featureTimers.delete(clean);
  const delta = clampInt((Date.now() - s) / 1000, 0, 7200);
  if (delta <= 0) return;
  sessionFeatureSeconds[clean] = (sessionFeatureSeconds[clean] || 0) + delta;
  const st = readLocalStore();
  st.lifeFeatSecs = st.lifeFeatSecs || {};
  if (Object.keys(st.lifeFeatSecs).length < 30 || clean in st.lifeFeatSecs) {
    st.lifeFeatSecs[clean] = (Number(st.lifeFeatSecs[clean]) || 0) + delta;
    writeLocalStore(st);
  }
}

export function trackTelemetryError(tag, message) {
  if (!isAnalyticsEnabled()) return;
  const cleanMsg = clampStr(`${String(tag || 'err').slice(0, 30)}: ${String(message || '').replace(/[\r\n\t]+/g, ' ')}`, 180);
  const st = readLocalStore();
  st.errorCount = clampInt((Number(st.errorCount) || 0) + 1, 0, 100000);
  st.lastError = cleanMsg;
  writeLocalStore(st);
  trackFeature('error', String(tag || 'err').slice(0, 32));
}

function intVal(v) {
  return { integerValue: String(Math.trunc(Number(v) || 0)) };
}

function strVal(v) {
  return { stringValue: String(v ?? '') };
}

function intMapVal(obj, maxEntries) {
  const fields = {};
  let cnt = 0;
  for (const [k, v] of Object.entries(obj || {})) {
    if (cnt >= maxEntries) break;
    const ck = clampStr(k, 40);
    if (!ck) continue;
    fields[ck] = intVal(Math.max(0, Math.trunc(Number(v) || 0)));
    cnt += 1;
  }
  return { mapValue: { fields } };
}

export function buildDeviceFirestoreDoc(input) {
  const first = clampInt(input.firstSeenAtMs, MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS);
  const last = Math.max(first, clampInt(input.lastSeenAtMs, MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS));
  const platform = ['android', 'web_pwa', 'web_browser'].includes(input.platform) ? input.platform : 'web_browser';
  const fields = {
    uid: strVal(clampStr(input.uid, 128)),
    anonTag: strVal(clampStr(input.anonTag || 'W-USER', 24) || 'W-USER'),
    platform: strVal(platform),
    appVersion: strVal(clampStr(input.appVersion || APP_VERSION, 32) || APP_VERSION),
    deviceModel: strVal(clampStr(input.deviceModel, 120)),
    osInfo: strVal(clampStr(input.osInfo, 100)),
    screenSize: strVal(clampStr(input.screenSize, 32)),
    language: strVal(clampStr(input.language || 'TR', 12) || 'TR'),
    theme: strVal(clampStr(input.theme || 'MODERN', 32) || 'MODERN'),
    timezone: strVal(clampStr(input.timezone, 64)),
    country: strVal(clampStr(input.country, 64)),
    city: strVal(clampStr(input.city, 64)),
    region: strVal(clampStr(input.region, 64)),
    firstSeenAtMs: intVal(first),
    lastSeenAtMs: intVal(last),
    sessionCount: intVal(clampInt(input.sessionCount, 1, 1000000)),
    totalDurationSec: intVal(clampInt(input.totalDurationSec, 0, 1000000000)),
    activeSessionId: strVal(clampStr(input.activeSessionId, 160)),
    lastTab: strVal(clampStr(input.lastTab, 32)),
    isOnline: { booleanValue: Boolean(input.isOnline) },
    wardrobeItemCount: intVal(clampInt(input.wardrobeItemCount, 0, 100000)),
    wishlistCount: intVal(clampInt(input.wishlistCount, 0, 100000)),
    outfitCount: intVal(clampInt(input.outfitCount, 0, 100000)),
    lifetimeFeatureCounts: intMapVal(input.lifetimeFeatureCounts, 50),
    lifetimeTabSeconds: intMapVal(input.lifetimeTabSeconds, 10),
    lifetimeFeatureSeconds: intMapVal(input.lifetimeFeatureSeconds, 30),
    errorCount: intVal(clampInt(input.errorCount, 0, 100000)),
    lastError: strVal(clampStr(input.lastError, 180))
  };
  const profUser = clampStr(input.profileUsername || '', 32);
  const profDisp = clampStr(input.profileDisplayName || '', 60);
  const profAv = typeof input.profileAvatar === 'string' && input.profileAvatar.startsWith('data:image/') && input.profileAvatar.length <= 35000
    ? input.profileAvatar
    : '';
  if (profUser) fields.profileUsername = strVal(profUser);
  if (profDisp) fields.profileDisplayName = strVal(profDisp);
  if (profAv) fields.profileAvatar = strVal(profAv);
  return { fields };
}

export function buildSessionFirestoreDoc(input) {
  const start = clampInt(input.startedAtMs, MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS);
  const last = Math.max(start, clampInt(input.lastActiveAtMs, MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS));
  const platform = ['android', 'web_pwa', 'web_browser'].includes(input.platform) ? input.platform : 'web_browser';
  const evValues = (Array.isArray(input.recentEvents) ? input.recentEvents : [])
    .slice(-50)
    .map((e) => strVal(clampStr(e, 180)));
  const fields = {
    uid: strVal(clampStr(input.uid, 128)),
    sessionId: strVal(clampStr(input.sessionId, 160)),
    anonTag: strVal(clampStr(input.anonTag || 'W-USER', 24) || 'W-USER'),
    platform: strVal(platform),
    appVersion: strVal(clampStr(input.appVersion || APP_VERSION, 32) || APP_VERSION),
    deviceModel: strVal(clampStr(input.deviceModel, 120)),
    osInfo: strVal(clampStr(input.osInfo, 100)),
    screenSize: strVal(clampStr(input.screenSize, 32)),
    language: strVal(clampStr(input.language || 'TR', 12) || 'TR'),
    theme: strVal(clampStr(input.theme || 'MODERN', 32) || 'MODERN'),
    timezone: strVal(clampStr(input.timezone, 64)),
    country: strVal(clampStr(input.country, 64)),
    city: strVal(clampStr(input.city, 64)),
    region: strVal(clampStr(input.region, 64)),
    entrySource: strVal(clampStr(input.entrySource || 'web_load', 32) || 'web_load'),
    networkType: strVal(clampStr(input.networkType, 32)),
    startedAtMs: intVal(start),
    lastActiveAtMs: intVal(last),
    durationSec: intVal(clampInt(input.durationSec, 0, 172800)),
    activeTab: strVal(clampStr(input.activeTab, 32)),
    isOnline: { booleanValue: Boolean(input.isOnline) },
    tabSeconds: intMapVal(input.tabSeconds, 10),
    featureCounts: intMapVal(input.featureCounts, 50),
    featureSeconds: intMapVal(input.featureSeconds, 30),
    recentEvents: { arrayValue: { values: evValues } },
    wardrobeStats: intMapVal(input.wardrobeStats, 10)
  };
  const profUser = clampStr(input.profileUsername || '', 32);
  const profDisp = clampStr(input.profileDisplayName || '', 60);
  if (profUser) fields.profileUsername = strVal(profUser);
  if (profDisp) fields.profileDisplayName = strVal(profDisp);
  return { fields };
}

async function signUpNewAnonUid() {
  const startGen = sessionGeneration;
  const res = await fetch(`https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=${encodeURIComponent(FIREBASE_API_KEY)}`, {
    method: 'POST',
    signal: AbortSignal.timeout(9000),
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ returnSecureToken: true })
  });
  if (!res.ok) return null;
  const d = await res.json();
  if (!UID_REGEX.test(d.localId || '') || !d.idToken) return null;
  const st = readLocalStore();
  if (startGen !== sessionGeneration || (UID_REGEX.test(st.uid || '') && st.idToken && st.authEmail)) {
    return UID_REGEX.test(st.uid || '') && st.idToken ? { uid: st.uid, idToken: st.idToken } : null;
  }
  const now = clampInt(Date.now(), MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS - 10000);
  st.uid = d.localId;
  st.idToken = d.idToken;
  st.refreshToken = d.refreshToken || '';
  st.expiresAtMs = now + Math.max(60, Number(d.expiresIn || 3600) - 90) * 1000;
  if (!st.firstSeenAtMs) st.firstSeenAtMs = now;
  if (!st.lastSentSeenAtMs) st.lastSentSeenAtMs = now;
  writeLocalStore(st);
  return { uid: st.uid, idToken: st.idToken };
}

let pendingAuthForced = false;
function ensureAnonAuth(forceRefresh = false) {
  if (pendingAuth && forceRefresh && !pendingAuthForced) {
    return pendingAuth.catch(() => null).then(() => ensureAnonAuth(true));
  }
  if (!pendingAuth) {
    const forced = Boolean(forceRefresh);
    pendingAuthForced = forced;
    const load = () => loadAnonymousSession(forced);
    const request = navigator.locks ? navigator.locks.request('dolabim-social-session', load) : load();
    pendingAuth = request.finally(() => {
      pendingAuth = null;
      pendingAuthForced = false;
    });
  }
  return pendingAuth;
}

async function loadAnonymousSession(forceRefresh) {
  const startGen = sessionGeneration;
  const st = readLocalStore();
  if (!forceRefresh && UID_REGEX.test(st.uid || '') && st.idToken && Date.now() < (Number(st.expiresAtMs) || 0)) {
    return { uid: st.uid, idToken: st.idToken };
  }
  if (UID_REGEX.test(st.uid || '') && st.refreshToken) {
    try {
      const res = await fetch(`https://securetoken.googleapis.com/v1/token?key=${encodeURIComponent(FIREBASE_API_KEY)}`, {
        method: 'POST',
        signal: AbortSignal.timeout(9000),
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
        body: `grant_type=refresh_token&refresh_token=${encodeURIComponent(st.refreshToken)}`
      });
      if (res.ok) {
        const d = await res.json();
        const latest = readLocalStore();
        if (startGen !== sessionGeneration || latest.uid !== st.uid) {
          return UID_REGEX.test(latest.uid || '') && latest.idToken
            ? { uid: latest.uid, idToken: latest.idToken }
            : null;
        }
        if (d.id_token && d.user_id === st.uid) {
          st.uid = d.user_id || st.uid;
          st.idToken = d.id_token;
          st.refreshToken = d.refresh_token || st.refreshToken;
          st.expiresAtMs = Date.now() + Math.max(60, Number(d.expires_in || 3600) - 90) * 1000;
          writeLocalStore({ ...latest, uid: st.uid, idToken: st.idToken, refreshToken: st.refreshToken, expiresAtMs: st.expiresAtMs });
          return { uid: st.uid, idToken: st.idToken };
        }
      }
    } catch {
      // A failed refresh must preserve the account that owns the social data.
    }
  }
  if (startGen !== sessionGeneration) {
    const latest = readLocalStore();
    return UID_REGEX.test(latest.uid || '') && latest.idToken ? { uid: latest.uid, idToken: latest.idToken } : null;
  }
  return (st.uid || st.refreshToken || st.authEmail) ? null : signUpNewAnonUid();
}

async function fetchCoarseGeoIfStale() {
  const st = readLocalStore();
  if (Date.now() - (Number(st.geoFetchedMs) || 0) < 24 * 3600_000) return false;
  let timerId = null;
  try {
    const ctrl = typeof AbortController !== 'undefined' ? new AbortController() : null;
    if (ctrl) timerId = setTimeout(() => ctrl.abort(), 3500);
    const res = await fetch('https://ipwho.is/', ctrl ? { signal: ctrl.signal } : undefined);
    if (!res.ok) return false;
    const j = await res.json();
    if (j?.success) {
      const latest = readLocalStore();
      latest.geoCountry = clampStr(j.country || '', 64);
      latest.geoCity = clampStr(j.city || '', 64);
      latest.geoRegion = clampStr(j.region || '', 64);
      latest.geoFetchedMs = Date.now();
      writeLocalStore(latest);
      return true;
    }
    return false;
  } catch {
    return false;
  } finally {
    if (timerId) clearTimeout(timerId);
  }
}

export function getLocalTelemetrySnapshot(onlineState = isOnline, overrideUid = '', stripProfileFields = false) {
  const st = readLocalStore();
  const uid = (overrideUid && UID_REGEX.test(overrideUid))
    ? overrideUid
    : (UID_REGEX.test(st.uid || '') ? st.uid : 'local_preview_uid');
  const now = clampInt(Date.now(), MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS);
  const firstSeenAtMs = clampInt(st.firstSeenAtMs || sessionStartedAtMs || now, MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS);
  const startMs = clampInt(sessionStartedAtMs || now, MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS);
  const effectiveNow = Math.max(now, firstSeenAtMs, Number(st.lastSentSeenAtMs) || firstSeenAtMs, startMs);
  lastActiveAtMs = Math.max(lastActiveAtMs, effectiveNow);
  const sessSec = clampInt((lastActiveAtMs - startMs) / 1000, 0, 172800);
  const totalDur = clampInt(baseLifetimeSec + sessSec, 0, 1000000000);
  const curSessId = sessionId && sessionId.startsWith(`${uid}_`) ? sessionId : `${uid}_${startMs}`;
  const env = detectDeviceSummary();
  const platform = detectPlatform();
  const anonTag = clampStr(`W-${uid.slice(0, 6).toUpperCase()}`, 24);
  const pUser = stripProfileFields ? '' : (st.profileUsername || '');
  const pDisp = stripProfileFields ? '' : (st.profileDisplayName || '');
  const pAv = stripProfileFields ? '' : (st.profileAvatar || '');

  const devDoc = buildDeviceFirestoreDoc({
    uid,
    anonTag,
    platform,
    appVersion: APP_VERSION,
    deviceModel: env.deviceModel,
    osInfo: env.osInfo,
    screenSize: env.screenSize,
    language: currentLanguage,
    theme: currentTheme,
    timezone: env.timezone,
    country: st.geoCountry || '',
    city: st.geoCity || '',
    region: st.geoRegion || '',
    firstSeenAtMs,
    lastSeenAtMs: lastActiveAtMs,
    sessionCount: Math.max(1, Number(st.sessionCount) || 1),
    totalDurationSec: totalDur,
    activeSessionId: onlineState ? curSessId : '',
    lastTab: currentTab,
    isOnline: onlineState,
    wardrobeItemCount: wardrobeCounts.items,
    wishlistCount: wardrobeCounts.wishlist,
    outfitCount: wardrobeCounts.outfits,
    lifetimeFeatureCounts: st.lifeFeatCounts || {},
    lifetimeTabSeconds: st.lifeTabSecs || {},
    lifetimeFeatureSeconds: st.lifeFeatSecs || {},
    errorCount: Number(st.errorCount) || 0,
    lastError: st.lastError || '',
    profileUsername: pUser,
    profileDisplayName: pDisp,
    profileAvatar: pAv
  });

  const sessDoc = buildSessionFirestoreDoc({
    uid,
    sessionId: curSessId,
    anonTag,
    platform,
    appVersion: APP_VERSION,
    deviceModel: env.deviceModel,
    osInfo: env.osInfo,
    screenSize: env.screenSize,
    language: currentLanguage,
    theme: currentTheme,
    timezone: env.timezone,
    country: st.geoCountry || '',
    city: st.geoCity || '',
    region: st.geoRegion || '',
    entrySource,
    networkType: env.networkType,
    startedAtMs: startMs,
    lastActiveAtMs,
    durationSec: sessSec,
    activeTab: currentTab,
    isOnline: onlineState,
    tabSeconds: sessionTabSeconds,
    featureCounts: sessionFeatureCounts,
    featureSeconds: sessionFeatureSeconds,
    recentEvents,
    wardrobeStats: {
      items: wardrobeCounts.items,
      wishlist: wardrobeCounts.wishlist,
      outfits: wardrobeCounts.outfits
    },
    profileUsername: pUser,
    profileDisplayName: pDisp
  });

  return { uid, sessionId: curSessId, devDoc, sessDoc, lastActiveAtMs, totalDur };
}

async function patchTelemetryPair(auth, snap, useKeepalive) {
  const base = `https://firestore.googleapis.com/v1/projects/${FIREBASE_PROJECT_ID}/databases/(default)/documents`;
  const headers = {
    Authorization: `Bearer ${auth.idToken}`,
    'Content-Type': 'application/json'
  };
  const [devRes, sessRes] = await Promise.all([
    fetch(`${base}/telemetry_devices/${encodeURIComponent(snap.uid)}`, {
      method: 'PATCH',
      headers,
      body: JSON.stringify(snap.devDoc),
      keepalive: Boolean(useKeepalive)
    }),
    fetch(`${base}/telemetry_sessions/${encodeURIComponent(snap.sessionId)}`, {
      method: 'PATCH',
      headers,
      body: JSON.stringify(snap.sessDoc),
      keepalive: Boolean(useKeepalive)
    })
  ]);
  return { devStatus: devRes.status, sessStatus: sessRes.status };
}

async function flushNow(onlineState, useKeepalive = false) {
  if (!isAnalyticsEnabled() || isLoopbackHost()) return;
  if (!useKeepalive && flushInFlight) {
    flushQueued = true;
    return;
  }
  flushInFlight = true;
  try {
    let auth = await ensureAnonAuth(false);
    if (!auth) return;
    let stripProfile = false;
    let snap = getLocalTelemetrySnapshot(onlineState, auth.uid, stripProfile);
    let { devStatus, sessStatus } = await patchTelemetryPair(auth, snap, useKeepalive);

    if ((devStatus === 401 || sessStatus === 401) && !useKeepalive) {
      auth = await ensureAnonAuth(true);
      if (!auth) return;
      snap = getLocalTelemetrySnapshot(onlineState, auth.uid, stripProfile);
      ({ devStatus, sessStatus } = await patchTelemetryPair(auth, snap, false));
    }

    if ((devStatus === 403 || sessStatus === 403) && !stripProfile && !useKeepalive) {
      stripProfile = true;
      snap = getLocalTelemetrySnapshot(onlineState, auth.uid, true);
      ({ devStatus, sessStatus } = await patchTelemetryPair(auth, snap, false));
    }

    if (devStatus >= 200 && devStatus < 300) {
      const st = readLocalStore();
      st.lastSentSeenAtMs = snap.lastActiveAtMs;
      st.totalDurationSec = snap.totalDur;
      writeLocalStore(st);
    }
  } catch {
    // Never interrupt app UX
  } finally {
    flushInFlight = false;
    if (flushQueued && !useKeepalive) {
      flushQueued = false;
      flushNow(isOnline, false);
    }
  }
}

export function stopWebTelemetry() {
  isOnline = false;
  started = false;
  if (heartbeatTimer) {
    clearInterval(heartbeatTimer);
    heartbeatTimer = null;
  }
  if (soonFlushTimer) {
    clearTimeout(soonFlushTimer);
    soonFlushTimer = null;
  }
  accumulateTabSec(Date.now());
  flushNow(false, true);
}

export function startWebTelemetry({ theme, language, wardrobeCounts: wc } = {}) {
  updateTelemetryContext({
    theme,
    language,
    itemsCount: wc?.items,
    wishlistCount: wc?.wishlist,
    outfitsCount: wc?.outfits
  });
  if (!isAnalyticsEnabled() || started) return;
  started = true;
  isOnline = true;
  const now = clampInt(Date.now(), MIN_VALID_EPOCH_MS, MAX_VALID_EPOCH_MS - 10000);
  sessionStartedAtMs = now;
  lastActiveAtMs = now;
  lastTabSwitchAtMs = now;
  entrySource = detectPlatform() === 'web_pwa' ? 'pwa_launch' : 'web_load';

  const st = readLocalStore();
  st.sessionCount = clampInt((Number(st.sessionCount) || 0) + 1, 1, 1000000);
  if (!st.firstSeenAtMs) st.firstSeenAtMs = now;
  baseLifetimeSec = clampInt(st.totalDurationSec || 0, 0, 1000000000);
  if (UID_REGEX.test(st.uid || '')) sessionId = `${st.uid}_${now}`;
  writeLocalStore(st);

  appendEvent('session', entrySource, currentTab);

  if (!isLoopbackHost()) {
    // Send initial visit IMMEDIATELY without blocking on third-party geo
    flushNow(true, false);
    fetchCoarseGeoIfStale().then((updated) => {
      if (updated && started) flushNow(isOnline, false);
    });
    setTimeout(() => {
      if (started && isOnline) flushNow(true, false);
    }, 3500);
  }

  heartbeatTimer = setInterval(() => {
    if (!started || document.visibilityState === 'hidden') return;
    accumulateTabSec(Date.now());
    flushNow(true, false);
  }, 30_000);

  bindTelemetryListenersOnce();
}

let telemetryListenersBound = false;
function bindTelemetryListenersOnce() {
  if (telemetryListenersBound) return;
  telemetryListenersBound = true;
  document.addEventListener('visibilitychange', () => {
    if (!started) return;
    if (document.visibilityState === 'hidden') {
      accumulateTabSec(Date.now());
      flushNow(false, true);
    } else {
      lastTabSwitchAtMs = Date.now();
      flushNow(true, false);
    }
  });
  window.addEventListener('pagehide', () => {
    if (!started) return;
    accumulateTabSec(Date.now());
    flushNow(false, true);
  });
}
