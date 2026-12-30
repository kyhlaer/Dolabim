// Anti-Spam Rate Limits, Firestore User Quotas, Ban/Mute Guard, UGC Reporting,
// Community Guidelines Consent, Strict Social Media Validation & Account Deletion (Web/PWA)
// Exact 1:1 parity with Android RateLimitGuard.kt / UgcSafetyService.kt and live firestore.rules.

import { localizedText } from './constants.js';
import {
  ensureFirebaseAuth,
  getAuthAccountState,
  getFirebaseApiKey,
  getStoredUid,
  signInWithEmailPasswordUncommitted,
  signOutAndResetAuthSession,
  trackFeature,
  translateFirebaseAuthError
} from './analytics.js';
import { assertTextAllowed } from './content-moderation.js';
import { isSafeId, safeJsonParse } from './security.js';

const FIREBASE_PROJECT_ID = 'dolabim-stats';
const FS_BASE = `https://firestore.googleapis.com/v1/projects/${FIREBASE_PROJECT_ID}/databases/(default)/documents`;
const IDENTITY_BASE = 'https://identitytoolkit.googleapis.com/v1';

const RATE_STORAGE_PREFIX = 'dolabim_rate_guard_v1_';
const GUIDELINES_STORAGE_PREFIX = 'dolabim_guidelines_v1_';
const HIDDEN_REPORTS_STORAGE_KEY = 'dolabim_hidden_reports_v1';
const PROFILE_STORAGE_KEY = 'dolabim_profile_v1';

const MIN_VALID_EPOCH_MS = 1700000000001;
const MAX_VALID_EPOCH_MS = 4102444800000;
const BAN_CACHE_TTL_MS = 60_000;
const QUOTA_CACHE_TTL_MS = 20_000;

export const REPORT_TARGET_TYPES = new Set([
  'post',
  'private_post',
  'comment',
  'profile',
  'dm_message',
  'showcase_item'
]);

export const REPORT_REASONS = [
  { key: 'nudity', tr: 'Çıplaklık veya cinsel içerik', en: 'Nudity or sexual content' },
  { key: 'violence', tr: 'Şiddet veya rahatsız edici görsel', en: 'Violence or graphic content' },
  { key: 'harassment', tr: 'Küfür, hakaret veya taciz', en: 'Profanity, harassment, or abuse' },
  { key: 'spam', tr: 'Spam veya dolandırıcılık', en: 'Spam or scam' },
  { key: 'child_safety', tr: 'Çocuk güvenliği ihlali', en: 'Child safety violation' },
  { key: 'impersonation', tr: 'Taklit hesap', en: 'Impersonation' },
  { key: 'other', tr: 'Diğer', en: 'Other' }
];

export const VALID_REPORT_REASONS = new Set(REPORT_REASONS.map((r) => r.key));

export const RATE_LIMITS = Object.freeze({
  DAILY_POSTS: 3,
  DAILY_VIDEO_POSTS: 1,
  POST_COOLDOWN_MS: 120_000,
  COMMENT_COOLDOWN_MS: 8_000,
  HOURLY_COMMENTS: 25,
  DM_BURST_COUNT: 5,
  DM_BURST_WINDOW_MS: 10_000,
  HOURLY_DMS: 120,
  DM_DUPLICATE_LIMIT: 3,
  DM_MEDIA_COOLDOWN_MS: 10_000,
  FOLLOW_LIKE_DEBOUNCE_MS: 3_000,
  DAILY_BORROWS: 5,
  BORROW_REJECTION_COOLDOWN_MS: 24 * 60 * 60 * 1000,
  DAILY_REPORTS: 15
});

const banCache = new Map();
const quotaCache = new Map();
const debounceMap = new Map();

function safeNowMs() {
  const n = Date.now();
  if (!Number.isFinite(n) || n < MIN_VALID_EPOCH_MS) return MIN_VALID_EPOCH_MS;
  if (n > MAX_VALID_EPOCH_MS - 5000) return MAX_VALID_EPOCH_MS - 5000;
  return Math.trunc(n);
}

export function getUtcDayKey(nowMs = safeNowMs()) {
  const d = new Date(nowMs);
  const y = d.getUTCFullYear();
  const m = String(d.getUTCMonth() + 1).padStart(2, '0');
  const day = String(d.getUTCDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

const strVal = (v) => ({ stringValue: String(v ?? '') });
const intVal = (v) => ({ integerValue: String(Math.max(0, Math.min(MAX_VALID_EPOCH_MS, Math.trunc(Number(v) || 0)))) });
const fsStr = (f, k) => String(f?.[k]?.stringValue ?? '');
const fsInt = (f, k) => Number.parseInt(f?.[k]?.integerValue ?? '0', 10) || 0;

function encPath(path) {
  return String(path || '').split('/').map((s) => encodeURIComponent(s)).join('/');
}

async function execFs(method, path, token, bodyObj = null, query = '') {
  const isPatch = method === 'PATCH';
  const url = `${FS_BASE}/${encPath(path)}${query}`;
  const res = await fetch(url, {
    method: isPatch ? 'POST' : method,
    headers: {
      Authorization: `Bearer ${token}`,
      ...(isPatch ? { 'X-HTTP-Method-Override': 'PATCH' } : {}),
      ...(bodyObj ? { 'Content-Type': 'application/json; charset=UTF-8' } : {})
    },
    ...(bodyObj ? { body: JSON.stringify(bodyObj) } : {})
  });
  const text = await res.text().catch(() => '');
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch { data = null; }
  return { ok: res.ok, status: res.status, data, text };
}

function generateReportId(nowMs = safeNowMs()) {
  const bytes = new Uint8Array(6);
  if (globalThis.crypto?.getRandomValues) globalThis.crypto.getRandomValues(bytes);
  else for (let i = 0; i < bytes.length; i += 1) bytes[i] = Math.floor(Math.random() * 256);
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
  return `rep_${nowMs}_${hex}`.slice(0, 64);
}

export function clearSafetyCaches() {
  banCache.clear();
  quotaCache.clear();
  debounceMap.clear();
}

if (typeof window !== 'undefined' && typeof window.addEventListener === 'function') {
  window.addEventListener('dolabim-auth-account-changed', () => {
    clearSafetyCaches();
  });
}

// ==================== Local Rate State Persistence ====================

function readLocalRateState(uid) {
  const cleanUid = String(uid || getStoredUid() || 'anon').trim();
  const base = {
    dayKey: getUtcDayKey(),
    dailyPostCount: 0,
    dailyVideoPostCount: 0,
    dailyBorrowCount: 0,
    dailyReportCount: 0,
    lastPostAtMs: 0,
    lastCommentAtMs: 0,
    commentTimestamps: [],
    lastCommentByPost: {},
    dmTimestamps: [],
    lastDmMediaAtMs: 0,
    lastDmTextByConv: {},
    borrowRejections: {},
    reportedTargets: []
  };
  try {
    const raw = localStorage.getItem(`${RATE_STORAGE_PREFIX}${cleanUid}`);
    if (!raw) return base;
    const parsed = safeJsonParse(raw);
    if (!parsed || typeof parsed !== 'object') return base;
    const today = getUtcDayKey();
    const sameDay = parsed.dayKey === today;
    return {
      dayKey: today,
      dailyPostCount: sameDay ? Math.max(0, Number(parsed.dailyPostCount) || 0) : 0,
      dailyVideoPostCount: sameDay ? Math.max(0, Number(parsed.dailyVideoPostCount) || 0) : 0,
      dailyBorrowCount: sameDay ? Math.max(0, Number(parsed.dailyBorrowCount) || 0) : 0,
      dailyReportCount: sameDay ? Math.max(0, Number(parsed.dailyReportCount) || 0) : 0,
      lastPostAtMs: Math.max(0, Number(parsed.lastPostAtMs) || 0),
      lastCommentAtMs: Math.max(0, Number(parsed.lastCommentAtMs) || 0),
      commentTimestamps: Array.isArray(parsed.commentTimestamps) ? parsed.commentTimestamps.map(Number).filter(Boolean) : [],
      lastCommentByPost: parsed.lastCommentByPost && typeof parsed.lastCommentByPost === 'object' ? parsed.lastCommentByPost : {},
      dmTimestamps: Array.isArray(parsed.dmTimestamps) ? parsed.dmTimestamps.map(Number).filter(Boolean) : [],
      lastDmMediaAtMs: Math.max(0, Number(parsed.lastDmMediaAtMs) || 0),
      lastDmTextByConv: parsed.lastDmTextByConv && typeof parsed.lastDmTextByConv === 'object' ? parsed.lastDmTextByConv : {},
      borrowRejections: parsed.borrowRejections && typeof parsed.borrowRejections === 'object' ? parsed.borrowRejections : {},
      reportedTargets: Array.isArray(parsed.reportedTargets) ? parsed.reportedTargets.map(String).slice(-200) : []
    };
  } catch {
    return base;
  }
}

function writeLocalRateState(uid, state) {
  const cleanUid = String(uid || getStoredUid() || 'anon').trim();
  try {
    localStorage.setItem(`${RATE_STORAGE_PREFIX}${cleanUid}`, JSON.stringify(state));
  } catch {
    // ignore quota errors
  }
}

// ==================== Ban / Mute Guard (`banned_users/{uid}`, exact 7 fields) ====================

export function parseBanDoc(doc) {
  const f = doc?.fields;
  if (!f) return null;
  const uid = fsStr(f, 'uid') || String(doc?.name || '').split('/').pop() || '';
  const mode = fsStr(f, 'mode');
  if (!uid || (mode !== 'banned' && mode !== 'muted')) return null;
  return {
    uid,
    mode,
    reason: fsStr(f, 'reason').slice(0, 240),
    expiresAtMs: fsInt(f, 'expiresAtMs'),
    createdAtMs: fsInt(f, 'createdAtMs'),
    updatedAtMs: fsInt(f, 'updatedAtMs'),
    bannedBy: fsStr(f, 'bannedBy')
  };
}

export function isBanActive(ban, nowMs = safeNowMs()) {
  if (!ban || (ban.mode !== 'banned' && ban.mode !== 'muted')) return false;
  if (ban.expiresAtMs === 0) return true;
  return nowMs <= ban.expiresAtMs;
}

export function formatBanStatusMessage(ban, lang = 'TR', nowMs = safeNowMs()) {
  if (!ban || !isBanActive(ban, nowMs)) return '';
  const reasonPart = ban.reason ? ` (${ban.reason})` : '';
  const expiryText = ban.expiresAtMs === 0
    ? localizedText(lang, 'Kalıcı', 'Permanent')
    : new Date(ban.expiresAtMs).toLocaleString(lang === 'TR' ? 'tr-TR' : 'en-US', {
        day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit'
      });
  if (ban.mode === 'banned') {
    return localizedText(
      lang,
      `Hesabın sosyal erişime kısıtlandı${reasonPart}. Süre: ${expiryText}.`,
      `Your account is restricted from social actions${reasonPart}. Duration: ${expiryText}.`
    );
  }
  return localizedText(
    lang,
    `Hesabın geçici olarak susturuldu${reasonPart}. Bitiş: ${expiryText}.`,
    `Your account is temporarily muted${reasonPart}. Ends: ${expiryText}.`
  );
}

export async function fetchMyBanStatus({ forceFresh = false } = {}) {
  const auth = await ensureFirebaseAuth().catch(() => null);
  if (!auth?.uid || !auth?.idToken) return null;
  const cached = banCache.get(auth.uid);
  if (!forceFresh && cached && (Date.now() - cached.fetchedAtMs) < BAN_CACHE_TTL_MS) {
    return cached.ban && isBanActive(cached.ban) ? cached.ban : null;
  }
  const res = await execFs('GET', `banned_users/${auth.uid}`, auth.idToken).catch(() => ({ ok: false, status: 0 }));
  if (res.status === 404) {
    banCache.set(auth.uid, { ban: null, fetchedAtMs: Date.now() });
    return null;
  }
  if (!res.ok) {
    return cached?.ban && isBanActive(cached.ban) ? cached.ban : null;
  }
  const parsed = parseBanDoc(res.data);
  banCache.set(auth.uid, { ban: parsed, fetchedAtMs: Date.now() });
  return parsed && isBanActive(parsed) ? parsed : null;
}

export function getCachedActiveBan(uid = getStoredUid()) {
  if (!uid) return null;
  const cached = banCache.get(uid);
  if (!cached || !cached.ban) return null;
  return isBanActive(cached.ban) ? cached.ban : null;
}

export async function assertNotBannedOrMuted({ action = 'social_write', lang = 'TR' } = {}) {
  const ban = await fetchMyBanStatus();
  if (!ban || !isBanActive(ban)) return null;
  const isMutedBlockedAction = ['post', 'comment', 'dm', 'borrow'].includes(action);
  if (ban.mode === 'banned' || (ban.mode === 'muted' && isMutedBlockedAction)) {
    const err = new Error(formatBanStatusMessage(ban, lang));
    err.code = ban.mode === 'banned' ? 'ACCOUNT_BANNED' : 'ACCOUNT_MUTED';
    err.ban = ban;
    throw err;
  }
  return ban;
}

// ==================== Server `user_quotas/{uid}` Sync (Exact 11 fields) ====================

export function buildUserQuotaFields(q) {
  return {
    uid: strVal(q.uid),
    dayKey: strVal(q.dayKey),
    dailyPostCount: intVal(Math.max(0, Math.min(RATE_LIMITS.DAILY_POSTS, q.dailyPostCount || 0))),
    dailyVideoPostCount: intVal(Math.max(0, Math.min(RATE_LIMITS.DAILY_VIDEO_POSTS, q.dailyVideoPostCount || 0))),
    dailyBorrowCount: intVal(Math.max(0, Math.min(RATE_LIMITS.DAILY_BORROWS, q.dailyBorrowCount || 0))),
    dailyReportCount: intVal(Math.max(0, Math.min(RATE_LIMITS.DAILY_REPORTS, q.dailyReportCount || 0))),
    lastPostAtMs: intVal(q.lastPostAtMs || 0),
    lastCommentAtMs: intVal(q.lastCommentAtMs || 0),
    lastDmAtMs: intVal(q.lastDmAtMs || 0),
    communityGuidelinesAcceptedAtMs: intVal(q.communityGuidelinesAcceptedAtMs || 0),
    updatedAtMs: intVal(q.updatedAtMs || safeNowMs())
  };
}

export function parseUserQuotaDoc(doc, fallbackUid = '') {
  const f = doc?.fields;
  if (!f) return null;
  return {
    uid: fsStr(f, 'uid') || fallbackUid,
    dayKey: fsStr(f, 'dayKey') || getUtcDayKey(),
    dailyPostCount: fsInt(f, 'dailyPostCount'),
    dailyVideoPostCount: fsInt(f, 'dailyVideoPostCount'),
    dailyBorrowCount: fsInt(f, 'dailyBorrowCount'),
    dailyReportCount: fsInt(f, 'dailyReportCount'),
    lastPostAtMs: fsInt(f, 'lastPostAtMs'),
    lastCommentAtMs: fsInt(f, 'lastCommentAtMs'),
    lastDmAtMs: fsInt(f, 'lastDmAtMs'),
    communityGuidelinesAcceptedAtMs: fsInt(f, 'communityGuidelinesAcceptedAtMs'),
    updatedAtMs: fsInt(f, 'updatedAtMs')
  };
}

function emptyQuota(uid, nowMs = safeNowMs()) {
  return {
    uid,
    dayKey: getUtcDayKey(nowMs),
    dailyPostCount: 0,
    dailyVideoPostCount: 0,
    dailyBorrowCount: 0,
    dailyReportCount: 0,
    lastPostAtMs: 0,
    lastCommentAtMs: 0,
    lastDmAtMs: 0,
    communityGuidelinesAcceptedAtMs: 0,
    updatedAtMs: nowMs
  };
}

export async function fetchUserQuota({ forceFresh = false } = {}) {
  const auth = await ensureFirebaseAuth().catch(() => null);
  if (!auth?.uid || !auth?.idToken) return null;
  const cached = quotaCache.get(auth.uid);
  if (!forceFresh && cached && (Date.now() - cached.fetchedAtMs) < QUOTA_CACHE_TTL_MS) {
    return cached.quota;
  }
  const res = await execFs('GET', `user_quotas/${auth.uid}`, auth.idToken).catch(() => ({ ok: false, status: 0 }));
  if (res.status === 404) {
    quotaCache.set(auth.uid, { quota: null, exists: false, fetchedAtMs: Date.now() });
    return null;
  }
  if (!res.ok) return cached?.quota || null;
  const parsed = parseUserQuotaDoc(res.data, auth.uid);
  if (parsed?.communityGuidelinesAcceptedAtMs > 0) {
    markGuidelinesAcceptedLocally(auth.uid, parsed.communityGuidelinesAcceptedAtMs);
  }
  quotaCache.set(auth.uid, { quota: parsed, exists: true, fetchedAtMs: Date.now() });
  return parsed;
}

/**
 * Mutates `user_quotas/{uid}` strictly obeying live Firestore rules:
 * - Exact 11 fields.
 * - Day rollover (`today > existing.dayKey`) FIRST writes zeroed daily counters preserving monotonic `last*AtMs`
 *   and immutable `communityGuidelinesAcceptedAtMs`, THEN applies the delta if any.
 * - Monotonic timestamps (`>= existing`).
 */
async function syncUserQuotaUpdate(mutator) {
  const auth = await ensureFirebaseAuth().catch(() => null);
  if (!auth?.uid || !auth?.idToken) return null;
  const { uid, idToken } = auth;
  const nowMs = safeNowMs();
  const today = getUtcDayKey(nowMs);

  const getRes = await execFs('GET', `user_quotas/${uid}`, idToken).catch(() => ({ ok: false, status: 0 }));
  const exists = getRes.ok && Boolean(getRes.data?.fields);
  let current = exists ? parseUserQuotaDoc(getRes.data, uid) : emptyQuota(uid, nowMs);

  // Critical 2-step UTC day rollover: first reset counters to 0 while keeping monotonic timestamps & immutable consent
  if (exists && current.dayKey && today > current.dayKey) {
    const rolled = {
      ...current,
      dayKey: today,
      dailyPostCount: 0,
      dailyVideoPostCount: 0,
      dailyBorrowCount: 0,
      dailyReportCount: 0,
      updatedAtMs: Math.max(nowMs, current.updatedAtMs || 0)
    };
    const rollRes = await execFs('PATCH', `user_quotas/${uid}`, idToken, {
      fields: buildUserQuotaFields(rolled)
    });
    if (rollRes.ok) {
      current = rolled;
    }
  }

  const baseForNext = {
    ...current,
    uid,
    dayKey: current.dayKey && current.dayKey > today ? current.dayKey : today
  };
  const nextRaw = mutator(baseForNext, nowMs);
  const next = {
    uid,
    dayKey: nextRaw.dayKey >= baseForNext.dayKey ? nextRaw.dayKey : baseForNext.dayKey,
    dailyPostCount: Math.max(0, Math.min(RATE_LIMITS.DAILY_POSTS, nextRaw.dailyPostCount || 0)),
    dailyVideoPostCount: Math.max(0, Math.min(RATE_LIMITS.DAILY_VIDEO_POSTS, nextRaw.dailyVideoPostCount || 0)),
    dailyBorrowCount: Math.max(0, Math.min(RATE_LIMITS.DAILY_BORROWS, nextRaw.dailyBorrowCount || 0)),
    dailyReportCount: Math.max(0, Math.min(RATE_LIMITS.DAILY_REPORTS, nextRaw.dailyReportCount || 0)),
    lastPostAtMs: Math.max(current.lastPostAtMs || 0, nextRaw.lastPostAtMs || 0),
    lastCommentAtMs: Math.max(current.lastCommentAtMs || 0, nextRaw.lastCommentAtMs || 0),
    lastDmAtMs: Math.max(current.lastDmAtMs || 0, nextRaw.lastDmAtMs || 0),
    communityGuidelinesAcceptedAtMs: current.communityGuidelinesAcceptedAtMs > 0
      ? current.communityGuidelinesAcceptedAtMs
      : (nextRaw.communityGuidelinesAcceptedAtMs || 0),
    updatedAtMs: Math.max(nowMs, current.updatedAtMs || 0, nextRaw.updatedAtMs || 0)
  };

  const patchRes = await execFs('PATCH', `user_quotas/${uid}`, idToken, {
    fields: buildUserQuotaFields(next)
  });
  if (patchRes.ok) {
    quotaCache.set(uid, { quota: next, exists: true, fetchedAtMs: Date.now() });
    return next;
  }
  return null;
}

// ==================== Community Guidelines Acceptance ====================

function markGuidelinesAcceptedLocally(uid, tsMs) {
  if (!uid || !tsMs) return;
  try {
    localStorage.setItem(`${GUIDELINES_STORAGE_PREFIX}${uid}`, String(Math.trunc(tsMs)));
  } catch {}
}

export function hasAcceptedCommunityGuidelinesLocally(uid = getStoredUid()) {
  if (!uid) return false;
  try {
    const raw = Number(localStorage.getItem(`${GUIDELINES_STORAGE_PREFIX}${uid}`) || '0');
    if (raw > 0) return true;
  } catch {}
  const cached = quotaCache.get(uid)?.quota;
  return Boolean(cached && cached.communityGuidelinesAcceptedAtMs > 0);
}

export async function ensureCommunityGuidelinesAcceptedState() {
  const uid = getStoredUid();
  if (uid && hasAcceptedCommunityGuidelinesLocally(uid)) return true;
  const quota = await fetchUserQuota().catch(() => null);
  if (quota && quota.communityGuidelinesAcceptedAtMs > 0) {
    markGuidelinesAcceptedLocally(quota.uid, quota.communityGuidelinesAcceptedAtMs);
    return true;
  }
  return false;
}

export async function recordCommunityGuidelinesAcceptance() {
  const auth = await ensureFirebaseAuth().catch(() => null);
  const uid = auth?.uid || getStoredUid();
  const nowMs = safeNowMs();
  if (uid) markGuidelinesAcceptedLocally(uid, nowMs);
  await syncUserQuotaUpdate((cur, t) => ({
    ...cur,
    communityGuidelinesAcceptedAtMs: cur.communityGuidelinesAcceptedAtMs > 0 ? cur.communityGuidelinesAcceptedAtMs : t,
    updatedAtMs: t
  })).catch(() => null);
  trackFeature('community_guidelines_accept');
  return nowMs;
}

// ==================== Anti-Spam Rate Limit Guards (1:1 Android) ====================

export async function checkPostRateLimit({ isVideo = false, lang = 'TR' } = {}) {
  const auth = await ensureFirebaseAuth().catch(() => null);
  const uid = auth?.uid || getStoredUid() || 'anon';
  const nowMs = safeNowMs();
  const today = getUtcDayKey(nowMs);
  const local = readLocalRateState(uid);
  const server = await fetchUserQuota().catch(() => null);

  const serverSameDay = server && server.dayKey === today;
  const effPostCount = Math.max(local.dailyPostCount, serverSameDay ? server.dailyPostCount : 0);
  const effVideoCount = Math.max(local.dailyVideoPostCount, serverSameDay ? server.dailyVideoPostCount : 0);
  const effLastPostAtMs = Math.max(local.lastPostAtMs, server?.lastPostAtMs || 0);

  if (effPostCount >= RATE_LIMITS.DAILY_POSTS) {
    throw new Error(localizedText(
      lang,
      `Günlük gönderi limitine (${RATE_LIMITS.DAILY_POSTS}/${RATE_LIMITS.DAILY_POSTS}) ulaştın. Yarın tekrar paylaşabilirsin.`,
      `You reached the daily post limit (${RATE_LIMITS.DAILY_POSTS}/${RATE_LIMITS.DAILY_POSTS}). You can share again tomorrow.`
    ));
  }
  if (isVideo && effVideoCount >= RATE_LIMITS.DAILY_VIDEO_POSTS) {
    throw new Error(localizedText(
      lang,
      `Günde en fazla ${RATE_LIMITS.DAILY_VIDEO_POSTS} video gönderisi paylaşabilirsin. Yarın tekrar dene.`,
      `You can share up to ${RATE_LIMITS.DAILY_VIDEO_POSTS} video post per day. Try again tomorrow.`
    ));
  }
  if (effLastPostAtMs > 0 && (nowMs - effLastPostAtMs) < RATE_LIMITS.POST_COOLDOWN_MS) {
    const remSec = Math.max(1, Math.ceil((RATE_LIMITS.POST_COOLDOWN_MS - (nowMs - effLastPostAtMs)) / 1000));
    throw new Error(localizedText(
      lang,
      `Yeni gönderi paylaşmak için ${remSec} sn bekle.`,
      `Please wait ${remSec}s before sharing another post.`
    ));
  }
  return true;
}

export async function recordPostCreated({ isVideo = false } = {}) {
  const uid = getStoredUid() || 'anon';
  const nowMs = safeNowMs();
  const local = readLocalRateState(uid);
  local.dailyPostCount = Math.min(RATE_LIMITS.DAILY_POSTS, local.dailyPostCount + 1);
  if (isVideo) local.dailyVideoPostCount = Math.min(RATE_LIMITS.DAILY_VIDEO_POSTS, local.dailyVideoPostCount + 1);
  local.lastPostAtMs = Math.max(local.lastPostAtMs, nowMs);
  writeLocalRateState(uid, local);

  await syncUserQuotaUpdate((cur, t) => ({
    ...cur,
    dailyPostCount: Math.min(RATE_LIMITS.DAILY_POSTS, (cur.dailyPostCount || 0) + 1),
    dailyVideoPostCount: isVideo
      ? Math.min(RATE_LIMITS.DAILY_VIDEO_POSTS, (cur.dailyVideoPostCount || 0) + 1)
      : (cur.dailyVideoPostCount || 0),
    lastPostAtMs: Math.max(cur.lastPostAtMs || 0, t),
    updatedAtMs: t
  })).catch(() => null);
}

export function checkCommentRateLimit({ postId, text = '', lang = 'TR' } = {}) {
  const uid = getStoredUid() || 'anon';
  const nowMs = safeNowMs();
  const local = readLocalRateState(uid);
  const hourAgo = nowMs - 3_600_000;
  const recent = local.commentTimestamps.filter((t) => t >= hourAgo);

  if (local.lastCommentAtMs > 0 && (nowMs - local.lastCommentAtMs) < RATE_LIMITS.COMMENT_COOLDOWN_MS) {
    const remSec = Math.max(1, Math.ceil((RATE_LIMITS.COMMENT_COOLDOWN_MS - (nowMs - local.lastCommentAtMs)) / 1000));
    throw new Error(localizedText(
      lang,
      `Yeni yorum göndermek için ${remSec} sn bekle.`,
      `Please wait ${remSec}s before posting another comment.`
    ));
  }
  if (recent.length >= RATE_LIMITS.HOURLY_COMMENTS) {
    throw new Error(localizedText(
      lang,
      `Saatlik yorum limitine (${RATE_LIMITS.HOURLY_COMMENTS}) ulaştın. Biraz sonra tekrar dene.`,
      `You reached the hourly comment limit (${RATE_LIMITS.HOURLY_COMMENTS}). Please try again later.`
    ));
  }
  const cleanTxt = String(text || '').trim().toLowerCase();
  if (postId && cleanTxt && local.lastCommentByPost?.[postId] === cleanTxt) {
    throw new Error(localizedText(
      lang,
      'Aynı yorumu art arda gönderemezsin.',
      'You cannot post the same comment repeatedly.'
    ));
  }
  return true;
}

export async function recordCommentCreated({ postId, text = '' } = {}) {
  const uid = getStoredUid() || 'anon';
  const nowMs = safeNowMs();
  const local = readLocalRateState(uid);
  const hourAgo = nowMs - 3_600_000;
  local.commentTimestamps = [...local.commentTimestamps.filter((t) => t >= hourAgo), nowMs].slice(-40);
  local.lastCommentAtMs = Math.max(local.lastCommentAtMs, nowMs);
  const cleanTxt = String(text || '').trim().toLowerCase();
  if (postId && cleanTxt) {
    local.lastCommentByPost = { ...(local.lastCommentByPost || {}), [postId]: cleanTxt };
  }
  writeLocalRateState(uid, local);

  await syncUserQuotaUpdate((cur, t) => ({
    ...cur,
    lastCommentAtMs: Math.max(cur.lastCommentAtMs || 0, t),
    updatedAtMs: t
  })).catch(() => null);
}

export function checkDmRateLimit({ convId, text = '', isMedia = false, lang = 'TR' } = {}) {
  const uid = getStoredUid() || 'anon';
  const nowMs = safeNowMs();
  const local = readLocalRateState(uid);
  const hourAgo = nowMs - 3_600_000;
  const burstWindow = nowMs - RATE_LIMITS.DM_BURST_WINDOW_MS;
  const recentHour = local.dmTimestamps.filter((t) => t >= hourAgo);
  const recentBurst = recentHour.filter((t) => t >= burstWindow);

  if (recentBurst.length >= RATE_LIMITS.DM_BURST_COUNT) {
    throw new Error(localizedText(
      lang,
      'Çok hızlı mesaj gönderiyorsun, birkaç saniye bekle.',
      'You are sending messages too fast. Please wait a few seconds.'
    ));
  }
  if (recentHour.length >= RATE_LIMITS.HOURLY_DMS) {
    throw new Error(localizedText(
      lang,
      `Saatlik mesaj limitine (${RATE_LIMITS.HOURLY_DMS}) ulaştın. Biraz sonra tekrar dene.`,
      `You reached the hourly message limit (${RATE_LIMITS.HOURLY_DMS}). Please try again later.`
    ));
  }
  if (isMedia && local.lastDmMediaAtMs > 0 && (nowMs - local.lastDmMediaAtMs) < RATE_LIMITS.DM_MEDIA_COOLDOWN_MS) {
    const remSec = Math.max(1, Math.ceil((RATE_LIMITS.DM_MEDIA_COOLDOWN_MS - (nowMs - local.lastDmMediaAtMs)) / 1000));
    throw new Error(localizedText(
      lang,
      `Yeni fotoğraf/video/ses göndermek için ${remSec} sn bekle.`,
      `Please wait ${remSec}s before sending another media message.`
    ));
  }
  const cleanTxt = String(text || '').trim().toLowerCase();
  if (convId && cleanTxt) {
    const prev = local.lastDmTextByConv?.[convId];
    if (prev && prev.text === cleanTxt && (Number(prev.streak) || 0) >= RATE_LIMITS.DM_DUPLICATE_LIMIT) {
      throw new Error(localizedText(
        lang,
        'Aynı mesajı art arda tekrar gönderemezsin.',
        'Please avoid sending the exact same message repeatedly.'
      ));
    }
  }
  return true;
}

export async function recordDmSent({ convId, text = '', isMedia = false } = {}) {
  const uid = getStoredUid() || 'anon';
  const nowMs = safeNowMs();
  const local = readLocalRateState(uid);
  const hourAgo = nowMs - 3_600_000;
  local.dmTimestamps = [...local.dmTimestamps.filter((t) => t >= hourAgo), nowMs].slice(-140);
  if (isMedia) local.lastDmMediaAtMs = Math.max(local.lastDmMediaAtMs, nowMs);
  const cleanTxt = String(text || '').trim().toLowerCase();
  if (convId && cleanTxt) {
    const prev = local.lastDmTextByConv?.[convId];
    const nextStreak = prev && prev.text === cleanTxt ? (Number(prev.streak) || 0) + 1 : 1;
    local.lastDmTextByConv = { ...(local.lastDmTextByConv || {}), [convId]: { text: cleanTxt, streak: nextStreak } };
  }
  writeLocalRateState(uid, local);

  await syncUserQuotaUpdate((cur, t) => ({
    ...cur,
    lastDmAtMs: Math.max(cur.lastDmAtMs || 0, t),
    updatedAtMs: t
  })).catch(() => null);
}

export function checkFollowOrLikeDebounce({ kind = 'like', targetKey = '', lang = 'TR' } = {}) {
  const key = `${kind}:${String(targetKey || '').trim()}`;
  const nowMs = safeNowMs();
  const prev = debounceMap.get(key) || 0;
  if (prev > 0 && (nowMs - prev) < RATE_LIMITS.FOLLOW_LIKE_DEBOUNCE_MS) {
    const remSec = Math.max(1, Math.ceil((RATE_LIMITS.FOLLOW_LIKE_DEBOUNCE_MS - (nowMs - prev)) / 1000));
    throw new Error(localizedText(
      lang,
      `Çok hızlı işlem yapıyorsun, ${remSec} sn bekle.`,
      `Too fast — please wait ${remSec}s.`
    ));
  }
  debounceMap.set(key, nowMs);
  return true;
}

export async function checkBorrowRateLimit({ ownerUid, itemId, lang = 'TR' } = {}) {
  const auth = await ensureFirebaseAuth().catch(() => null);
  const uid = auth?.uid || getStoredUid() || 'anon';
  const nowMs = safeNowMs();
  const today = getUtcDayKey(nowMs);
  const local = readLocalRateState(uid);
  const server = await fetchUserQuota().catch(() => null);
  const serverSameDay = server && server.dayKey === today;
  const effBorrowCount = Math.max(local.dailyBorrowCount, serverSameDay ? server.dailyBorrowCount : 0);

  if (effBorrowCount >= RATE_LIMITS.DAILY_BORROWS) {
    throw new Error(localizedText(
      lang,
      `Günlük ödünç isteği limitine (${RATE_LIMITS.DAILY_BORROWS}/${RATE_LIMITS.DAILY_BORROWS}) ulaştın. Yarın tekrar deneyebilirsin.`,
      `You reached the daily borrow request limit (${RATE_LIMITS.DAILY_BORROWS}/${RATE_LIMITS.DAILY_BORROWS}). Try again tomorrow.`
    ));
  }
  const pairKey = `${ownerUid}_${itemId}`;
  const rejectedAt = Number(local.borrowRejections?.[pairKey] || 0);
  if (rejectedAt > 0 && (nowMs - rejectedAt) < RATE_LIMITS.BORROW_REJECTION_COOLDOWN_MS) {
    const remHours = Math.max(1, Math.ceil((RATE_LIMITS.BORROW_REJECTION_COOLDOWN_MS - (nowMs - rejectedAt)) / 3_600_000));
    throw new Error(localizedText(
      lang,
      `Bu parça için reddedilen/iptal edilen istekten sonra ${remHours} saat beklemelisin.`,
      `Please wait ${remHours}h before requesting this piece again.`
    ));
  }
  return true;
}

export function recordBorrowDeclinedOrCancelled(ownerUid, itemId) {
  if (!ownerUid || !itemId) return;
  const uid = getStoredUid() || 'anon';
  const local = readLocalRateState(uid);
  local.borrowRejections = { ...(local.borrowRejections || {}), [`${ownerUid}_${itemId}`]: safeNowMs() };
  writeLocalRateState(uid, local);
}

export async function recordBorrowCreated() {
  const uid = getStoredUid() || 'anon';
  const local = readLocalRateState(uid);
  local.dailyBorrowCount = Math.min(RATE_LIMITS.DAILY_BORROWS, local.dailyBorrowCount + 1);
  writeLocalRateState(uid, local);

  await syncUserQuotaUpdate((cur, t) => ({
    ...cur,
    dailyBorrowCount: Math.min(RATE_LIMITS.DAILY_BORROWS, (cur.dailyBorrowCount || 0) + 1),
    updatedAtMs: t
  })).catch(() => null);
}

// ==================== Local Hidden Content After Report ====================

function readHiddenReportsSet() {
  try {
    const raw = localStorage.getItem(HIDDEN_REPORTS_STORAGE_KEY);
    const arr = safeJsonParse(raw || '[]');
    return new Set(Array.isArray(arr) ? arr.map(String) : []);
  } catch {
    return new Set();
  }
}

export function hideReportedContent(targetType, targetId) {
  if (!targetType || !targetId) return;
  const set = readHiddenReportsSet();
  set.add(`${targetType}:${targetId}`);
  if (targetType === 'private_post') set.add(`post:${targetId}`);
  try {
    localStorage.setItem(HIDDEN_REPORTS_STORAGE_KEY, JSON.stringify([...set].slice(-400)));
  } catch {}
}

export function isContentHiddenByReport(targetType, targetId) {
  if (!targetType || !targetId) return false;
  const set = readHiddenReportsSet();
  return set.has(`${targetType}:${targetId}`) || (targetType === 'private_post' && set.has(`post:${targetId}`));
}

// ==================== UGC Report Submission (`reports/{reportId}`, exact 14 fields) ====================

export function buildReportFields(r) {
  return {
    reportId: strVal(String(r.reportId || '').slice(0, 64)),
    reporterUid: strVal(String(r.reporterUid || '').slice(0, 128)),
    reporterUsername: strVal(String(r.reporterUsername || '').slice(0, 24)),
    targetType: strVal(r.targetType),
    targetId: strVal(String(r.targetId || '').slice(0, 80)),
    targetOwnerUid: strVal(String(r.targetOwnerUid || '').slice(0, 128)),
    targetOwnerUsername: strVal(String(r.targetOwnerUsername || '').slice(0, 24)),
    convId: strVal(String(r.convId || '').slice(0, 257)),
    reason: strVal(r.reason),
    details: strVal(String(r.details || '').slice(0, 240)),
    snapshotText: strVal(String(r.snapshotText || '').slice(0, 240)),
    status: strVal('open'),
    createdAtMs: intVal(r.createdAtMs),
    updatedAtMs: intVal(Math.max(r.createdAtMs, r.updatedAtMs || r.createdAtMs))
  };
}

export async function submitUgcReport({
  reporterProfile,
  targetType,
  targetId,
  targetOwnerUid,
  targetOwnerUsername = '',
  convId = '',
  reason,
  details = '',
  snapshotText = '',
  lang = 'TR'
}) {
  if (!REPORT_TARGET_TYPES.has(targetType)) {
    throw new Error(localizedText(lang, 'Geçersiz şikayet hedefi.', 'Invalid report target.'));
  }
  if (!VALID_REPORT_REASONS.has(reason)) {
    throw new Error(localizedText(lang, 'Lütfen bir şikayet sebebi seç.', 'Please select a report reason.'));
  }
  const cleanTargetId = String(targetId || '').trim().slice(0, 80);
  const cleanOwnerUid = String(targetOwnerUid || '').trim().slice(0, 128);
  if (!cleanTargetId || !cleanOwnerUid) {
    throw new Error(localizedText(lang, 'Şikayet hedefi eksik.', 'Missing report target information.'));
  }

  const reporterUsername = String(reporterProfile?.username || '').trim().replace(/^@+/, '').toLowerCase().slice(0, 24);
  if (!/^[a-z0-9][a-z0-9_.]{1,22}[a-z0-9]$/.test(reporterUsername)) {
    const err = new Error(localizedText(lang, 'Şikayet göndermek için önce kullanıcı adı oluşturmalısın.', 'Create a username before submitting a report.'));
    err.code = 'USERNAME_REQUIRED';
    throw err;
  }

  await assertNotBannedOrMuted({ action: 'report', lang });

  const auth = await ensureFirebaseAuth();
  if (!auth?.uid || !auth?.idToken) {
    throw new Error(localizedText(lang, 'Sunucuya bağlanılamadı.', 'Connection failed.'));
  }
  if (cleanOwnerUid === auth.uid) {
    throw new Error(localizedText(lang, 'Kendi içeriğini şikayet edemezsin.', 'You cannot report your own content.'));
  }

  const cleanDetails = String(details || '').trim().slice(0, 240);
  if (cleanDetails) {
    assertTextAllowed(cleanDetails, { field: 'report_details', lang });
  }

  const nowMs = safeNowMs();
  const today = getUtcDayKey(nowMs);
  const local = readLocalRateState(auth.uid);
  const dupKey = `${targetType}:${cleanTargetId}`;
  if (local.reportedTargets.includes(dupKey)) {
    throw new Error(localizedText(
      lang,
      'Bu içeriği daha önce şikayet ettin.',
      'You have already reported this content.'
    ));
  }

  const serverQuota = await fetchUserQuota().catch(() => null);
  const serverSameDay = serverQuota && serverQuota.dayKey === today;
  const effReports = Math.max(local.dailyReportCount, serverSameDay ? serverQuota.dailyReportCount : 0);
  if (effReports >= RATE_LIMITS.DAILY_REPORTS) {
    throw new Error(localizedText(
      lang,
      `Günlük şikayet limitine (${RATE_LIMITS.DAILY_REPORTS}/${RATE_LIMITS.DAILY_REPORTS}) ulaştın.`,
      `You reached the daily report limit (${RATE_LIMITS.DAILY_REPORTS}/${RATE_LIMITS.DAILY_REPORTS}).`
    ));
  }

  const reportId = generateReportId(nowMs);
  const reportObj = {
    reportId,
    reporterUid: auth.uid,
    reporterUsername,
    targetType,
    targetId: cleanTargetId,
    targetOwnerUid: cleanOwnerUid,
    targetOwnerUsername: String(targetOwnerUsername || '').trim().replace(/^@+/, '').toLowerCase().slice(0, 24),
    convId: targetType === 'dm_message' ? String(convId || '').trim().slice(0, 257) : '',
    reason,
    details: cleanDetails,
    snapshotText: String(snapshotText || '').trim().slice(0, 240),
    status: 'open',
    createdAtMs: nowMs,
    updatedAtMs: nowMs
  };

  const res = await execFs(
    'PATCH',
    `reports/${reportId}`,
    auth.idToken,
    { fields: buildReportFields(reportObj) },
    '?currentDocument.exists=false'
  );
  if (!res.ok) {
    throw new Error(localizedText(
      lang,
      `Şikayet gönderilemedi (${res.status || 'Ağ hatası'}).`,
      `Could not submit report (${res.status || 'Network error'}).`
    ));
  }

  local.dailyReportCount = Math.min(RATE_LIMITS.DAILY_REPORTS, local.dailyReportCount + 1);
  local.reportedTargets = [...local.reportedTargets, dupKey].slice(-200);
  writeLocalRateState(auth.uid, local);

  if (targetType === 'post' || targetType === 'private_post' || targetType === 'comment') {
    hideReportedContent(targetType, cleanTargetId);
  }

  await syncUserQuotaUpdate((cur, t) => ({
    ...cur,
    dailyReportCount: Math.min(RATE_LIMITS.DAILY_REPORTS, (cur.dailyReportCount || 0) + 1),
    updatedAtMs: t
  })).catch(() => null);

  trackFeature('ugc_report', `${targetType}/${reason}`);
  trackFeature('safety_report_submit', `${targetType}/${reason}`);
  return reportObj;
}

// ==================== Strict Social Image Magic-Byte Validation ====================

export const MAX_SOCIAL_IMAGE_BYTES = 15 * 1024 * 1024; // 15 MB

function readAscii(bytes, offset, len) {
  if (!bytes || offset + len > bytes.length) return '';
  let out = '';
  for (let i = 0; i < len; i += 1) out += String.fromCharCode(bytes[offset + i]);
  return out;
}

export function hasStrictSocialImageMagicBytes(bytes, { allowGif = false } = {}) {
  if (!(bytes instanceof Uint8Array) || bytes.length < 4) return false;
  // Block SVG/HTML/XML/ZIP/PDF/EXE/ELF
  if (bytes[0] === 0x3C) return false;
  if (bytes[0] === 0xEF && bytes[1] === 0xBB && bytes[2] === 0xBF && bytes.length > 3 && bytes[3] === 0x3C) return false;
  if (bytes[0] === 0x50 && bytes[1] === 0x4B) return false;
  if (bytes[0] === 0x25 && bytes[1] === 0x50 && bytes[2] === 0x44 && bytes[3] === 0x46) return false;
  // JPEG: FF D8 FF
  if (bytes[0] === 0xFF && bytes[1] === 0xD8 && bytes[2] === 0xFF) return true;
  // PNG: 89 50 4E 47 0D 0A 1A 0A
  if (
    bytes.length >= 8 &&
    bytes[0] === 0x89 && bytes[1] === 0x50 && bytes[2] === 0x4E && bytes[3] === 0x47 &&
    bytes[4] === 0x0D && bytes[5] === 0x0A && bytes[6] === 0x1A && bytes[7] === 0x0A
  ) return true;
  // WebP: RIFF....WEBP
  if (bytes.length >= 12 && readAscii(bytes, 0, 4) === 'RIFF' && readAscii(bytes, 8, 4) === 'WEBP') return true;
  // GIF: GIF87a / GIF89a
  if (allowGif && bytes.length >= 6) {
    const g = readAscii(bytes, 0, 6);
    if (g === 'GIF87a' || g === 'GIF89a') return true;
  }
  return false;
}

export async function validateSocialImageFile(file, { allowGif = false, lang = 'TR' } = {}) {
  if (!file || typeof file.size !== 'number' || typeof file.slice !== 'function') {
    throw new Error(localizedText(lang, 'Geçersiz görsel dosyası.', 'Invalid image file.'));
  }
  if (file.size <= 0 || file.size > MAX_SOCIAL_IMAGE_BYTES) {
    throw new Error(localizedText(lang, 'Görsel boyutu en fazla 15 MB olabilir.', 'Image file must be 15 MB or smaller.'));
  }
  const mime = String(file.type || '').split(';')[0].trim().toLowerCase();
  const name = String(file.name || '').trim().toLowerCase();
  if (
    mime.includes('svg') || mime.includes('html') || mime.includes('xml') || mime.startsWith('text/') ||
    /\.(?:svgz?|html?|xhtml|xml|js|php|exe|apk|pdf|zip)$/i.test(name)
  ) {
    throw new Error(localizedText(lang, 'Desteklenmeyen veya güvensiz dosya türü.', 'Unsupported or unsafe file type.'));
  }
  const slice = file.slice(0, 32);
  const buf = new Uint8Array(await slice.arrayBuffer());
  if (!hasStrictSocialImageMagicBytes(buf, { allowGif })) {
    throw new Error(localizedText(
      lang,
      allowGif
        ? 'Yalnızca gerçek JPEG, PNG, WebP veya GIF görselleri yüklenebilir.'
        : 'Yalnızca gerçek JPEG, PNG veya WebP görselleri yüklenebilir.',
      allowGif
        ? 'Only genuine JPEG, PNG, WebP, or GIF images are allowed.'
        : 'Only genuine JPEG, PNG, or WebP images are allowed.'
    ));
  }
  return true;
}

// ==================== In-App Permanent Account Deletion ====================

async function queryUserOwnedDocs(token, collectionId, fieldPath, uid) {
  const url = `${FS_BASE}:runQuery`;
  const res = await fetch(url, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${token}`,
      'Content-Type': 'application/json; charset=UTF-8'
    },
    body: JSON.stringify({
      structuredQuery: {
        from: [{ collectionId }],
        where: {
          fieldFilter: {
            field: { fieldPath },
            op: 'EQUAL',
            value: strVal(uid)
          }
        },
        limit: 200
      }
    })
  });
  if (!res.ok) return [];
  const arr = await res.json().catch(() => []);
  return Array.isArray(arr) ? arr.map((r) => r?.document).filter(Boolean) : [];
}

async function listSubDocs(token, path) {
  const res = await execFs('GET', path, token, null, '?pageSize=200').catch(() => ({ ok: false }));
  return res.ok && Array.isArray(res.data?.documents) ? res.data.documents : [];
}

async function deleteDocByFullName(token, docName) {
  const idx = String(docName || '').indexOf('/documents/');
  if (idx < 0) return;
  const relPath = docName.slice(idx + '/documents/'.length);
  if (!relPath) return;
  await execFs('DELETE', relPath, token).catch(() => {});
}

export async function lookupCurrentAccountProviders(idToken) {
  const apiKey = getFirebaseApiKey();
  const res = await fetch(`${IDENTITY_BASE}/accounts:lookup?key=${encodeURIComponent(apiKey)}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ idToken })
  });
  if (!res.ok) return [];
  const data = await res.json().catch(() => null);
  const user = data?.users?.[0];
  const providers = Array.isArray(user?.providerUserInfo)
    ? user.providerUserInfo.map((p) => String(p?.providerId || '')).filter(Boolean)
    : [];
  return providers;
}

export async function deleteCurrentAccountPermanently({
  password = '',
  confirmationText = '',
  lang = 'TR'
} = {}) {
  const auth = await ensureFirebaseAuth(true);
  if (!auth?.uid || !auth?.idToken) {
    throw new Error(localizedText(lang, 'Sunucuya bağlanılamadı.', 'Could not connect to server.'));
  }

  const authState = getAuthAccountState();
  const uid = auth.uid;
  let activeToken = auth.idToken;
  const providers = await lookupCurrentAccountProviders(activeToken).catch(() => []);
  const hasPasswordProvider = providers.includes('password');

  if (hasPasswordProvider && authState.email) {
    if (!String(password || '').trim()) {
      throw new Error(localizedText(
        lang,
        'Hesabını kalıcı silmek için mevcut şifreni girmelisin.',
        'Please enter your current password to permanently delete your account.'
      ));
    }
    const reauth = await signInWithEmailPasswordUncommitted(authState.email, password, lang);
    if (reauth.uid !== uid) {
      throw new Error(localizedText(lang, 'Kimlik doğrulaması eşleşmedi.', 'Authentication mismatch.'));
    }
    activeToken = reauth.idToken;
  } else {
    const cleanConfirm = String(confirmationText || '').trim().toUpperCase();
    if (cleanConfirm !== 'SIL' && cleanConfirm !== 'SİL' && cleanConfirm !== 'DELETE') {
      throw new Error(localizedText(
        lang,
        'Onaylamak için kutuya SİL yazmalısın.',
        'Type DELETE in the confirmation box to continue.'
      ));
    }
  }

  // 1. Best-effort cleanup of user-owned Firestore documents before deleting Firebase Auth identity
  let localProfile = {};
  try {
    localProfile = safeJsonParse(localStorage.getItem(PROFILE_STORAGE_KEY) || '{}') || {};
  } catch {
    localProfile = {};
  }
  const usernameLower = String(localProfile?.username || '').trim().replace(/^@+/, '').toLowerCase();

  // Delete username reservation
  if (usernameLower && isSafeId(usernameLower.replace(/\./g, '_'), 32)) {
    await execFs('DELETE', `usernames/${usernameLower}`, activeToken).catch(() => {});
  }

  // Delete public_posts + subcollections
  const myPublicPosts = await queryUserOwnedDocs(activeToken, 'public_posts', 'ownerUid', uid);
  for (const pDoc of myPublicPosts) {
    const pid = String(pDoc.name || '').split('/').pop();
    if (!pid) continue;
    const comments = await listSubDocs(activeToken, `public_posts/${pid}/comments`);
    for (const c of comments) await deleteDocByFullName(activeToken, c.name);
    const chunks = await listSubDocs(activeToken, `public_posts/${pid}/media_chunks`);
    for (const ch of chunks) await deleteDocByFullName(activeToken, ch.name);
    await execFs('DELETE', `public_posts/${pid}`, activeToken).catch(() => {});
  }

  // Delete private_posts + subcollections
  const myPrivatePosts = await listSubDocs(activeToken, `public_profiles/${uid}/private_posts`);
  for (const pDoc of myPrivatePosts) {
    const pid = String(pDoc.name || '').split('/').pop();
    if (!pid) continue;
    const comments = await listSubDocs(activeToken, `public_profiles/${uid}/private_posts/${pid}/comments`);
    for (const c of comments) await deleteDocByFullName(activeToken, c.name);
    const chunks = await listSubDocs(activeToken, `public_profiles/${uid}/private_posts/${pid}/media_chunks`);
    for (const ch of chunks) await deleteDocByFullName(activeToken, ch.name);
    await execFs('DELETE', `public_profiles/${uid}/private_posts/${pid}`, activeToken).catch(() => {});
  }

  // Delete showcase, content/main, public_profile, dm_presence, notifications
  const showcaseDocs = await listSubDocs(activeToken, `public_profiles/${uid}/showcase`);
  for (const sc of showcaseDocs) await deleteDocByFullName(activeToken, sc.name);
  await execFs('DELETE', `public_profiles/${uid}/content/main`, activeToken).catch(() => {});
  await execFs('DELETE', `public_profiles/${uid}`, activeToken).catch(() => {});
  await execFs('DELETE', `dm_presence/${uid}`, activeToken).catch(() => {});
  const notifDocs = await listSubDocs(activeToken, `notifications/${uid}/items`);
  for (const nf of notifDocs) await deleteDocByFullName(activeToken, nf.name);

  // Delete follows & blocks created by user
  const myFollows = await queryUserOwnedDocs(activeToken, 'follows', 'followerUid', uid);
  for (const fDoc of myFollows) await deleteDocByFullName(activeToken, fDoc.name);
  const myFollowers = await queryUserOwnedDocs(activeToken, 'follows', 'targetUid', uid);
  for (const fDoc of myFollowers) await deleteDocByFullName(activeToken, fDoc.name);
  const myBlocks = await queryUserOwnedDocs(activeToken, 'blocks', 'blockerUid', uid);
  for (const bDoc of myBlocks) await deleteDocByFullName(activeToken, bDoc.name);

  // 2. Permanently delete Firebase Auth user (`accounts:delete`)
  const apiKey = getFirebaseApiKey();
  const delRes = await fetch(`${IDENTITY_BASE}/accounts:delete?key=${encodeURIComponent(apiKey)}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ idToken: activeToken })
  });
  if (!delRes.ok) {
    const errJson = await delRes.json().catch(() => null);
    const errCode = String(errJson?.error?.message || '').trim();
    if (errCode.includes('CREDENTIAL_TOO_OLD_LOGIN_AGAIN')) {
      throw new Error(localizedText(
        lang,
        'Güvenlik gereği oturumunu yenilemen gerekiyor. Lütfen çıkış yapıp tekrar giriş yaptıktan sonra dene.',
        'For security, please sign out and sign in again before deleting your account.'
      ));
    }
    throw new Error(translateFirebaseAuthError(errCode, lang));
  }

  // 3. Clear local social profile, safety caches, and auth session (local wardrobe stays untouched)
  try {
    localStorage.removeItem(PROFILE_STORAGE_KEY);
    localStorage.removeItem(`${RATE_STORAGE_PREFIX}${uid}`);
    localStorage.removeItem(`${GUIDELINES_STORAGE_PREFIX}${uid}`);
  } catch {}
  clearSafetyCaches();
  await signOutAndResetAuthSession();
  return { deletedUid: uid };
}
