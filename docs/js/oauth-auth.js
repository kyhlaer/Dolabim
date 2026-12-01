// Google & Facebook OAuth sign-in via Firebase Auth (ephemeral in-memory persistence)
// SECURITY: OAuth tokens, idToken, refreshToken, and App Secret are NEVER logged,
// NEVER persisted before the mandatory 6-digit email OTP gate succeeds, and NEVER sent to telemetry.

import {
  getFirebaseApiKey,
  isValidAuthEmail
} from './analytics.js';

export const FIREBASE_PROJECT_ID = 'dolabim-stats';
export const FIREBASE_AUTH_DOMAIN = 'dolabim-stats.firebaseapp.com';
// Public client identifier only (App Secret is configured exclusively on Firebase Auth backend)
export const FACEBOOK_APP_ID = '1080127765035635';

const FIREBASE_SDK_VERSION = '10.14.1';
const OAUTH_REDIRECT_PENDING_KEY = 'dolabim_oauth_redirect_pending_v1';
const UID_REGEX = /^[A-Za-z0-9_-]{1,128}$/;

let cachedSdkPromise = null;
let cachedEphemeralAuth = null;

export function normalizeOAuthErrorCode(rawCodeOrMessage) {
  const raw = String(rawCodeOrMessage || '').trim();
  if (!raw) return 'unknown';
  const lower = raw.toLowerCase();
  if (lower.includes('popup-closed-by-user') || lower.includes('cancelled-popup-request') || lower.includes('user_cancelled') || lower.includes('canceled')) {
    return 'popup-closed-by-user';
  }
  if (lower.includes('popup-blocked')) {
    return 'popup-blocked';
  }
  if (
    lower.includes('account-exists-with-different-credential') ||
    lower.includes('credential-already-in-use') ||
    lower.includes('email-already-in-use') ||
    lower.includes('email_exists') ||
    lower.includes('federated_user_id_already_linked') ||
    lower.includes('need_confirmation')
  ) {
    return 'account-exists-with-different-credential';
  }
  if (lower.includes('operation-not-allowed') || lower.includes('operation_not_allowed')) {
    return 'operation-not-allowed';
  }
  if (lower.includes('operation-not-supported-in-this-environment')) {
    return 'operation-not-supported-in-this-environment';
  }
  if (lower.includes('bad-request') || lower.includes('invalid-action') || lower.includes('missing initial state')) {
    return 'bad-request';
  }
  if (lower.includes('invalid-api-key')) {
    return 'invalid-api-key';
  }
  if (lower.includes('unauthorized-domain') || lower.includes('unauthorized_domain')) {
    return 'unauthorized-domain';
  }
  if (lower.includes('invalid-cert-hash') || lower.includes('invalid_cert_hash')) {
    return 'invalid-cert-hash';
  }
  if (lower.includes('oauth-email-required') || lower.includes('missing_email')) {
    return 'oauth-email-required';
  }
  if (lower.includes('user-disabled') || lower.includes('user_disabled')) {
    return 'user-disabled';
  }
  if (lower.includes('network-request-failed') || lower.includes('failed to fetch') || lower.includes('timeout')) {
    return 'network-request-failed';
  }
  return lower.replace(/^auth\//, '').split(/[\s:]+/)[0] || 'unknown';
}

export function translateOAuthError(rawCodeOrMessage, lang = 'TR') {
  const isTr = lang === 'TR';
  const code = normalizeOAuthErrorCode(rawCodeOrMessage);
  switch (code) {
    case 'popup-closed-by-user':
      return isTr
        ? 'Oturum açma penceresi kapatıldı. İstersen tekrar deneyebilirsin.'
        : 'Sign-in window was closed. You can try again.';
    case 'popup-blocked':
      return isTr
        ? 'Tarayıcı oturum açma penceresini engelledi. Açılır pencerelere izin verip tekrar dene.'
        : 'The browser blocked the sign-in popup. Allow popups and try again.';
    case 'account-exists-with-different-credential':
      return isTr
        ? 'Bu e-posta adresi başka bir giriş yöntemiyle zaten kayıtlı. Mevcut verilerin korunuyor; lütfen o yöntemle (e-posta/şifre veya diğer sağlayıcıyla) giriş yap.'
        : 'This email is already registered with a different sign-in method. Your existing data is safe; please sign in using your original method.';
    case 'operation-not-allowed':
      return isTr
        ? 'Bu giriş yöntemi sunucuda etkinleştirilmemiş.'
        : 'This sign-in provider is not enabled on the server.';
    case 'operation-not-supported-in-this-environment':
      return isTr
        ? 'Bu tarayıcı ortamında oturum açma desteklenmiyor. Lütfen standart bir HTTPS/localhost tarayıcı penceresinden tekrar dene.'
        : 'Sign-in is not supported in this browser environment. Please try again in a standard HTTPS or localhost window.';
    case 'bad-request':
      return isTr
        ? 'Oturum açma isteği doğrulanamadı (bad-request). Sayfayı yenileyip açılır pencerelere izin vererek tekrar dene.'
        : 'The sign-in request could not be verified (bad-request). Refresh the page, allow popups, and try again.';
    case 'invalid-api-key':
      return isTr
        ? 'Oturum açma yapılandırma anahtarı doğrulanamadı (invalid-api-key).'
        : 'Sign-in configuration key could not be verified (invalid-api-key).';
    case 'unauthorized-domain':
      return isTr
        ? 'Bu alan adı oturum açma için yetkilendirilmemiş.'
        : 'This domain is not authorized for sign-in.';
    case 'invalid-cert-hash':
      return isTr
        ? 'Uygulama imza doğrulaması eşleşmedi. Lütfen güncel sürümle tekrar dene.'
        : 'App signing certificate verification failed. Please try again with an authorized build.';
    case 'oauth-email-required':
      return isTr
        ? 'Sağlayıcıdan e-posta adresi alınamadı. E-posta paylaşımına izin verip tekrar dene.'
        : 'Could not retrieve an email address from the provider. Allow email access and try again.';
    case 'user-disabled':
      return isTr
        ? 'Bu hesap devre dışı bırakılmış.'
        : 'This account has been disabled.';
    case 'network-request-failed':
      return isTr
        ? 'Oturum açma bağlantısı kurulamadı. İnternet bağlantını kontrol edip tekrar dene.'
        : 'Could not reach the sign-in service. Check your connection and try again.';
    default:
      return isTr
        ? 'Sosyal hesapla giriş tamamlanamadı. Lütfen tekrar dene.'
        : 'Social sign-in could not be completed. Please try again.';
  }
}

export function buildOAuthUsernameBase(preferredUsername = '', displayName = '', email = '') {
  const cleanSlug = (raw) => String(raw || '')
    .trim()
    .replace(/^@+/, '')
    .replace(/[çÇ]/g, 'c')
    .replace(/[ğĞ]/g, 'g')
    .replace(/[ıİ]/g, 'i')
    .replace(/[öÖ]/g, 'o')
    .replace(/[şŞ]/g, 's')
    .replace(/[üÜ]/g, 'u')
    .toLowerCase()
    .replace(/\u0307/g, '')
    .replace(/\s+/g, '_')
    .replace(/[^a-z0-9_.]/g, '')
    .replace(/\.{2,}/g, '.')
    .replace(/^[^a-z0-9]+/, '')
    .replace(/[^a-z0-9]+$/, '');

  const pref = cleanSlug(preferredUsername).slice(0, 24).replace(/[^a-z0-9]+$/, '');
  if (pref.length >= 3 && pref.length <= 24 && !pref.includes('..')) {
    return pref;
  }

  const fromName = cleanSlug(displayName).slice(0, 18).replace(/[^a-z0-9]+$/, '');
  if (fromName.length >= 3) {
    return fromName;
  }

  const emailLocal = String(email || '').split('@')[0] || '';
  const fromEmail = cleanSlug(emailLocal).slice(0, 18).replace(/[^a-z0-9]+$/, '');
  if (fromEmail.length >= 3) {
    return fromEmail;
  }

  return 'dolabim_user';
}

async function loadFirebaseAuthSdk() {
  if (!cachedSdkPromise) {
    cachedSdkPromise = Promise.all([
      import(`https://www.gstatic.com/firebasejs/${FIREBASE_SDK_VERSION}/firebase-app.js`),
      import(`https://www.gstatic.com/firebasejs/${FIREBASE_SDK_VERSION}/firebase-auth.js`)
    ]).then(([appMod, authMod]) => ({ appMod, authMod })).catch((err) => {
      cachedSdkPromise = null;
      throw err;
    });
  }
  return cachedSdkPromise;
}

async function getEphemeralFirebaseAuth(forRedirect = false) {
  const { appMod, authMod } = await loadFirebaseAuthSdk();
  const appName = forRedirect ? 'dolabim-oauth-redirect' : 'dolabim-oauth-ephemeral';
  const existing = appMod.getApps().find((a) => a.name === appName);
  const app = existing || appMod.initializeApp({
    apiKey: getFirebaseApiKey(),
    authDomain: FIREBASE_AUTH_DOMAIN,
    projectId: FIREBASE_PROJECT_ID
  }, appName);

  if (!forRedirect && cachedEphemeralAuth) {
    return { auth: cachedEphemeralAuth, authMod };
  }

  let auth;
  try {
    auth = authMod.initializeAuth(app, {
      persistence: forRedirect ? authMod.browserSessionPersistence : authMod.inMemoryPersistence,
      popupRedirectResolver: authMod.browserPopupRedirectResolver
    });
  } catch {
    auth = authMod.getAuth(app);
  }
  if (!forRedirect) cachedEphemeralAuth = auth;
  return { auth, authMod };
}

function buildProviderInstance(authMod, provider) {
  if (provider === 'facebook') {
    const fb = new authMod.FacebookAuthProvider();
    fb.addScope('email');
    fb.addScope('public_profile');
    fb.setCustomParameters({ display: 'popup' });
    return fb;
  }
  const google = new authMod.GoogleAuthProvider();
  google.addScope('email');
  google.addScope('profile');
  google.setCustomParameters({ prompt: 'select_account' });
  return google;
}

async function extractUncommittedSession(auth, authMod, result, provider, lang) {
  const user = result?.user;
  const uid = String(user?.uid || '').trim();
  const providerEmail = Array.isArray(user?.providerData)
    ? (user.providerData.find((p) => p?.email)?.email || '')
    : '';
  const email = String(user?.email || providerEmail || '').trim().toLowerCase();
  const displayName = String(user?.displayName || '').trim().slice(0, 50);
  const additional = authMod.getAdditionalUserInfo ? authMod.getAdditionalUserInfo(result) : null;
  const isNewUser = Boolean(additional?.isNewUser);
  const idToken = user ? await user.getIdToken(true) : '';
  const refreshToken = String(user?.refreshToken || '');

  // Always sign out the ephemeral Firebase Auth instance immediately so nothing stays active before OTP.
  await authMod.signOut(auth).catch(() => {});

  if (!UID_REGEX.test(uid) || !idToken) {
    throw new Error(translateOAuthError('unknown', lang));
  }
  if (!isValidAuthEmail(email)) {
    throw new Error(translateOAuthError('oauth-email-required', lang));
  }

  return {
    uid,
    email,
    displayName,
    idToken,
    refreshToken,
    expiresInSec: 3600,
    expiresAtMs: Date.now() + 3500_000,
    isNewUser,
    provider
  };
}

export function preloadFirebaseAuthSdk() {
  if (typeof window === 'undefined') return;
  const proto = String(window.location?.protocol || '');
  if (proto !== 'http:' && proto !== 'https:') return;
  getEphemeralFirebaseAuth(false).catch(() => {});
}

export async function signInWithOAuthProviderUncommitted(provider, { lang = 'TR', preferredUsername = '' } = {}) {
  const cleanProvider = provider === 'facebook' ? 'facebook' : 'google';
  if (typeof window !== 'undefined') {
    const proto = String(window.location?.protocol || '');
    if (proto !== 'http:' && proto !== 'https:') {
      throw new Error(translateOAuthError('unauthorized-domain', lang));
    }
  }
  const apiKey = getFirebaseApiKey();
  if (!apiKey) {
    throw new Error(translateOAuthError('invalid-api-key', lang));
  }
  let auth;
  let authMod;
  try {
    ({ auth, authMod } = await getEphemeralFirebaseAuth(false));
  } catch (err) {
    throw new Error(translateOAuthError(err?.code || err?.message || 'network-request-failed', lang));
  }

  const providerObj = buildProviderInstance(authMod, cleanProvider);
  try {
    const result = await authMod.signInWithPopup(auth, providerObj, authMod.browserPopupRedirectResolver);
    return await extractUncommittedSession(auth, authMod, result, cleanProvider, lang);
  } catch (err) {
    const normCode = normalizeOAuthErrorCode(err?.code || err?.message);
    const sameAuthHost = typeof window !== 'undefined' && window.location?.hostname === FIREBASE_AUTH_DOMAIN;
    if (normCode === 'popup-blocked' && sameAuthHost) {
      try {
        const redir = await getEphemeralFirebaseAuth(true);
        sessionStorage.setItem(OAUTH_REDIRECT_PENDING_KEY, JSON.stringify({
          provider: cleanProvider,
          preferredUsername: String(preferredUsername || '').slice(0, 24),
          ts: Date.now()
        }));
        await redir.authMod.signInWithRedirect(redir.auth, buildProviderInstance(redir.authMod, cleanProvider), redir.authMod.browserPopupRedirectResolver);
        return { redirected: true };
      } catch (redirErr) {
        try { sessionStorage.removeItem(OAUTH_REDIRECT_PENDING_KEY); } catch {}
        throw new Error(translateOAuthError(redirErr?.code || redirErr?.message || 'popup-blocked', lang));
      }
    }
    throw new Error(translateOAuthError(err?.code || err?.message, lang));
  }
}

export async function consumePendingWebOAuthRedirectResult(lang = 'TR') {
  let pendingRaw = null;
  try {
    pendingRaw = sessionStorage.getItem(OAUTH_REDIRECT_PENDING_KEY);
  } catch {
    return null;
  }
  if (!pendingRaw) return null;

  let meta = { provider: 'google', preferredUsername: '' };
  try {
    const parsed = JSON.parse(pendingRaw);
    if (parsed && typeof parsed === 'object') {
      meta = {
        provider: parsed.provider === 'facebook' ? 'facebook' : 'google',
        preferredUsername: String(parsed.preferredUsername || '').slice(0, 24),
        ts: Number(parsed.ts) || 0
      };
    }
  } catch {
    // ignore malformed pending metadata
  }
  try { sessionStorage.removeItem(OAUTH_REDIRECT_PENDING_KEY); } catch {}

  if (meta.ts && Date.now() - meta.ts > 10 * 60_000) {
    return null;
  }

  try {
    const { auth, authMod } = await getEphemeralFirebaseAuth(true);
    const result = await authMod.getRedirectResult(auth, authMod.browserPopupRedirectResolver);
    if (!result?.user) return null;
    const session = await extractUncommittedSession(auth, authMod, result, meta.provider, lang);
    return {
      session,
      preferredUsername: meta.preferredUsername
    };
  } catch (err) {
    return {
      error: translateOAuthError(err?.code || err?.message, lang)
    };
  }
}
