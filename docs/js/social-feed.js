// Social Feed, Chunked Videos, 15-Min Caption Editing, Rich Comments (+GIFs), and Notifications (Web/PWA)
// Matches Firestore security rules and Android SocialFeedService.kt 1:1.

import { localizedText } from './constants.js';
import { ensureFirebaseAuth, getStoredUid, trackFeature } from './analytics.js';
import { isSafeGifDataUrl, isSafeExternalGifUrl } from './gif-library.js';
import { computePinExpiresAtMs, getPinDurationOption } from './pin-ui.js';
import { cleanGarmentTitleForName } from './recommendation-engine.js';
import {
  isSafeId,
  isSafeImageDataUrl,
  isSafePublicHttpsUrl,
  sanitizeVideoMime,
  validateUploadedVideoFile
} from './security.js';
import { compressAvatarThumbFromDataUrl, fetchPublicProfileHeaderCached } from './social.js';
import { assertTextAllowed } from './content-moderation.js';
import {
  moderateImagesForCloudUpload,
  moderateVideoForCloudUpload
} from './media-moderation.js';
import {
  assertNotBannedOrMuted,
  checkCommentRateLimit,
  checkFollowOrLikeDebounce,
  checkPostRateLimit,
  isContentHiddenByReport,
  recordCommentCreated,
  recordPostCreated
} from './safety-guard.js';

const FIREBASE_PROJECT_ID = 'dolabim-stats';
const FS_BASE = `https://firestore.googleapis.com/v1/projects/${FIREBASE_PROJECT_ID}/databases/(default)/documents`;
const PROFILE_STORAGE_KEY = 'dolabim_profile_v1';
const SAVED_POSTS_STORAGE_KEY = 'dolabim_saved_posts_v1';
const SHARE_BASE_URL = 'https://kyhlaer.github.io/Dolabim/';
const UID_REGEX = /^[A-Za-z0-9_-]{1,128}$/;
const POST_ID_REGEX = /^[A-Za-z0-9_-]{8,48}$/;
const REPLY_COMMENT_ID_REGEX = /^c_r[A-Za-z0-9]{10}_([A-Za-z0-9_-]{1,48})$/;
const LEADING_MENTION_REGEX = /^@([a-zA-Z0-9][a-zA-Z0-9_.]{1,22}[a-zA-Z0-9])(?:\s+([\s\S]*))?$/;
const REPLY_NONCE_CHARS = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789';
export const COMMENT_REPLY_PREVIEW_PREFIX = '↩ ';
export const COMMENT_LIKE_PREVIEW_PREFIX = '♥ ';
export const AUTO_EXPAND_REPLY_THRESHOLD = 2;
const COMMENT_ID_REGEX = /^[A-Za-z0-9_-]{1,80}$/;
const COMMENT_LIKE_NOTIF_ID_REGEX = /^cl_[0-9a-f]{24}$/;
const MIN_VALID_EPOCH_MS = 1700000000001;
const MAX_VALID_EPOCH_MS = 4102444800000;
const VIDEO_CHUNK_BYTES = 500000;
const MAX_VIDEO_BYTES = 7500000;
const MAX_VIDEO_CHUNKS = 16;

export const POST_EDIT_WINDOW_MS = 900000; // 15 minutes

export const SOCIAL_POST_KINDS = [
  { key: 'outfit', tr: 'Kombin', en: 'Outfit' },
  { key: 'new_piece', tr: 'Yeni Parça', en: 'New Piece' },
  { key: 'look', tr: 'Look / Stil', en: 'Look' },
  { key: 'photo', tr: 'Fotoğraf', en: 'Photo' },
  { key: 'video', tr: 'Video', en: 'Video' },
  { key: 'question', tr: 'Fikir / Soru', en: 'Ask' }
];

function safeNowMs() {
  const n = Date.now();
  if (!Number.isFinite(n) || n < MIN_VALID_EPOCH_MS) return MIN_VALID_EPOCH_MS;
  if (n > MAX_VALID_EPOCH_MS - 5000) return MAX_VALID_EPOCH_MS - 5000;
  return Math.trunc(n);
}

function randomId(prefix = '') {
  const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789_-';
  const arr = new Uint32Array(14);
  if (window.crypto?.getRandomValues) window.crypto.getRandomValues(arr);
  else for (let i = 0; i < 14; i++) arr[i] = Math.floor(Math.random() * 1e9);
  return (prefix + Array.from(arr, (n) => chars[n % chars.length]).join('')).slice(0, 44);
}

function readLocalProfileFallback() {
  try {
    const raw = localStorage.getItem(PROFILE_STORAGE_KEY);
    return raw ? JSON.parse(raw) : {};
  } catch {
    return {};
  }
}

function isValidFeedUsername(u) {
  const n = String(u || '').trim().replace(/^@+/, '').toLowerCase();
  return /^[a-z0-9][a-z0-9_.]{1,22}[a-z0-9]$/.test(n) && !n.includes('..');
}

function throwFeedUsernameRequired(msg) {
  const err = new Error(msg || 'Devam etmek için önce kullanıcı adı oluşturmalısın');
  err.code = 'USERNAME_REQUIRED';
  throw err;
}

function cleanOwnerMeta(profile) {
  const eff = profile && (profile.username || profile.displayName) ? profile : readLocalProfileFallback();
  const cleanUser = String(eff?.username || '').trim().replace(/^@+/, '').toLowerCase().slice(0, 24);
  const cleanDisplay = String(eff?.displayName || '').trim().slice(0, 50) || cleanUser;
  let cleanAvatar = '';
  if (isSafeImageDataUrl(eff?.avatarThumbBase64 || '', 39000)) cleanAvatar = eff.avatarThumbBase64;
  else if (isSafeImageDataUrl(eff?.avatarBase64 || '', 39000)) cleanAvatar = eff.avatarBase64;
  return { cleanUser, cleanDisplay, cleanAvatar, isPrivate: Boolean(eff?.isPrivate) };
}

const strVal = (v) => ({ stringValue: String(v ?? '') });
const intVal = (v) => ({ integerValue: String(Math.trunc(Number(v) || 0)) });
const boolVal = (v) => ({ booleanValue: Boolean(v) });
const strArrVal = (arr) => ({ arrayValue: { values: (arr || []).map((x) => strVal(x)) } });

const fsStr = (f, k) => f?.[k]?.stringValue ?? '';
const fsInt = (f, k) => Number(f?.[k]?.integerValue ?? 0) || 0;
const fsBool = (f, k, def = false) => (f?.[k] && 'booleanValue' in f[k] ? Boolean(f[k].booleanValue) : def);
const fsStrArr = (f, k) => (f?.[k]?.arrayValue?.values || []).map((v) => v?.stringValue ?? '').filter(Boolean);

async function execFs(method, url, idToken, bodyObj = null) {
  const parsed = new URL(url);
  if (parsed.hostname !== 'firestore.googleapis.com') throw new Error('Disallowed host');
  const headers = { Authorization: `Bearer ${idToken}` };
  let effectiveMethod = method;
  if (method === 'PATCH') {
    effectiveMethod = 'POST';
    headers['X-HTTP-Method-Override'] = 'PATCH';
  }
  if (bodyObj != null) headers['Content-Type'] = 'application/json; charset=UTF-8';
  const res = await fetch(url, {
    method: effectiveMethod,
    headers,
    body: bodyObj != null ? JSON.stringify(bodyObj) : undefined
  });
  const text = await res.text().catch(() => '');
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch { data = null; }
  return { ok: res.ok, status: res.status, data, text };
}

function formatFeedFsError(status, dataOrText, actionLabel) {
  let msg = '';
  if (dataOrText && typeof dataOrText === 'object') {
    msg = String(dataOrText?.error?.message || '').trim();
  } else if (typeof dataOrText === 'string') {
    try { msg = String(JSON.parse(dataOrText)?.error?.message || '').trim(); } catch { msg = ''; }
  }
  let friendly = `Kod ${status}`;
  if (!status) friendly = 'Sunucuya bağlanılamadı';
  else if (status === 403 || /insufficient permissions/i.test(msg)) friendly = 'Sunucu erişim izni reddedildi (403)';
  else if (status === 404) friendly = 'Kayıt bulunamadı (404)';
  else if (status === 429) friendly = 'Okuma kotasına ulaşıldı (429). Daha sonra tekrar dene.';
  else if (msg) friendly = msg.slice(0, 120);
  return `${actionLabel}: ${friendly}`;
}

const FEED_BLOCKED_CACHE_TTL_MS = 15000;
const feedBlockedCache = new Map();
const postCommentLikesCache = new Map();
const inFlightCommentLikeKeys = new Set();
const sentCommentLikeNotifs = new Set();
let commentLikeSessionGen = 0;

export function getCommentLikeSessionGeneration() {
  return commentLikeSessionGen;
}

export function acquireCommentLikeLock(uid = '', commentId = '') {
  const cid = String(commentId || '').trim();
  if (!cid) return false;
  const key = `${String(uid || '').trim()}:${cid}`;
  if (inFlightCommentLikeKeys.has(key)) return false;
  inFlightCommentLikeKeys.add(key);
  return true;
}

export function releaseCommentLikeLock(uid = '', commentId = '') {
  inFlightCommentLikeKeys.delete(`${String(uid || '').trim()}:${String(commentId || '').trim()}`);
}

export function isCommentLikeInFlight(uid = '', commentId = '') {
  return inFlightCommentLikeKeys.has(`${String(uid || '').trim()}:${String(commentId || '').trim()}`);
}

export function invalidateFeedBlockedCache() {
  feedBlockedCache.clear();
}

export function getCachedPostCommentLikes(postId) {
  const map = postCommentLikesCache.get(postId);
  if (!map) return null;
  const copy = new Map();
  for (const [k, v] of map.entries()) {
    copy.set(k, { count: Math.max(0, Math.trunc(Number(v?.count) || 0)), likedByMe: Boolean(v?.likedByMe) });
  }
  return copy;
}

export function cachePostCommentLikes(postId, statesMap) {
  if (!postId) return;
  const copy = new Map();
  if (statesMap instanceof Map) {
    for (const [k, v] of statesMap.entries()) {
      copy.set(k, { count: Math.max(0, Math.trunc(Number(v?.count) || 0)), likedByMe: Boolean(v?.likedByMe) });
    }
  } else if (statesMap && typeof statesMap === 'object') {
    for (const [k, v] of Object.entries(statesMap)) {
      copy.set(k, { count: Math.max(0, Math.trunc(Number(v?.count) || 0)), likedByMe: Boolean(v?.likedByMe) });
    }
  }
  postCommentLikesCache.set(postId, copy);
}

export function updateCachedCommentLike(postId, commentId, state) {
  if (!postId || !commentId) return;
  let map = postCommentLikesCache.get(postId);
  if (!map) {
    map = new Map();
    postCommentLikesCache.set(postId, map);
  }
  map.set(commentId, { count: Math.max(0, Math.trunc(Number(state?.count) || 0)), likedByMe: Boolean(state?.likedByMe) });
}

export function removeCachedCommentLike(postId, commentId) {
  postCommentLikesCache.get(postId)?.delete(commentId);
}

export function clearCommentLikeSessionCaches() {
  commentLikeSessionGen += 1;
  postCommentLikesCache.clear();
  inFlightCommentLikeKeys.clear();
  sentCommentLikeNotifs.clear();
}

if (typeof window !== 'undefined' && typeof window.addEventListener === 'function') {
  window.addEventListener('dolabim-auth-account-changed', () => {
    clearCommentLikeSessionCaches();
  });
}

async function fetchFeedBlockedUids(idToken, myUid) {
  const cached = feedBlockedCache.get(myUid);
  if (cached && (Date.now() - cached.fetchedAtMs) < FEED_BLOCKED_CACHE_TTL_MS) {
    return cached.blocked;
  }
  const [byMeDocs, againstMeDocs] = await Promise.all([
    queryBySingleField(idToken, 'blocks', 'blockerUid', myUid),
    queryBySingleField(idToken, 'blocks', 'blockedUid', myUid)
  ]);
  const blocked = new Set();
  byMeDocs.forEach((d) => { const u = fsStr(d?.fields, 'blockedUid'); if (u) blocked.add(u); });
  againstMeDocs.forEach((d) => { const u = fsStr(d?.fields, 'blockerUid'); if (u) blocked.add(u); });
  feedBlockedCache.set(myUid, { blocked, fetchedAtMs: Date.now() });
  return blocked;
}

async function listCollectionPath(idToken, path) {
  const res = await execFs('GET', `${FS_BASE}/${path}?pageSize=120`, idToken);
  if (!res.ok || !res.data) throw new Error(formatFeedFsError(res.status, res.data, 'Gönderiler yüklenemedi'));
  return res.data.documents || [];
}

async function queryBySingleField(idToken, collectionId, fieldPath, stringValue, { limit = 200 } = {}) {
  const res = await execFs('POST', `${FS_BASE}:runQuery`, idToken, {
    structuredQuery: {
      from: [{ collectionId }],
      where: {
        fieldFilter: {
          field: { fieldPath },
          op: 'EQUAL',
          value: strVal(stringValue)
        }
      },
      ...(limit ? { limit } : {})
    }
  });
  const error = Array.isArray(res.data) && res.data.find((row) => row.error)?.error;
  if (!res.ok || !Array.isArray(res.data) || error) {
    throw new Error(formatFeedFsError(error?.code || res.status, res.data, 'Sosyal veriler yüklenemedi'));
  }
  return res.data.map((r) => r?.document).filter(Boolean);
}

function postCollectionPath(ownerUid, isPrivatePost) {
  return isPrivatePost
    ? `public_profiles/${encodeURIComponent(ownerUid)}/private_posts`
    : 'public_posts';
}

function parsePostDoc(doc, isPrivatePost = false) {
  const f = doc?.fields;
  if (!f) return null;
  const docId = (doc.name || '').split('/').pop() || '';
  const postId = fsStr(f, 'postId') || docId;
  const ownerUid = fsStr(f, 'ownerUid');
  if (!postId || !ownerUid) return null;
  return {
    postId,
    ownerUid,
    ownerUsername: fsStr(f, 'ownerUsername'),
    ownerDisplayName: fsStr(f, 'ownerDisplayName'),
    ownerAvatar: fsStr(f, 'ownerAvatar'),
    postKind: fsStr(f, 'postKind') || 'outfit',
    caption: fsStr(f, 'caption'),
    mediaType: fsStr(f, 'mediaType') || 'text',
    photos: fsStrArr(f, 'photos'),
    posterBase64: fsStr(f, 'posterBase64'),
    chunkCount: fsInt(f, 'chunkCount'),
    videoMime: fsStr(f, 'videoMime'),
    videoDurationSec: fsInt(f, 'videoDurationSec'),
    attachedItemName: fsStr(f, 'attachedItemName'),
    attachedCategory: fsStr(f, 'attachedCategory'),
    attachedPriceText: fsStr(f, 'attachedPriceText'),
    attachedProductUrl: fsStr(f, 'attachedProductUrl'),
    createdAtMs: fsInt(f, 'createdAtMs'),
    editedAtMs: fsInt(f, 'editedAtMs'),
    isPrivatePost,
    commentCount: Math.max(0, fsInt(f, 'commentCount'))
  };
}

function buildPostFields(p) {
  return {
    postId: strVal(p.postId),
    ownerUid: strVal(p.ownerUid),
    ownerUsername: strVal(p.ownerUsername),
    ownerDisplayName: strVal(p.ownerDisplayName),
    ownerAvatar: strVal(p.ownerAvatar),
    postKind: strVal(p.postKind),
    caption: strVal(p.caption),
    mediaType: strVal(p.mediaType),
    photos: strArrVal((p.photos || []).slice(0, 4)),
    posterBase64: strVal(p.posterBase64 || ''),
    chunkCount: intVal(p.chunkCount || 0),
    videoMime: strVal(p.videoMime || ''),
    videoDurationSec: intVal(p.videoDurationSec || 0),
    attachedItemName: strVal(p.attachedItemName || ''),
    attachedCategory: strVal(p.attachedCategory || ''),
    attachedPriceText: strVal(p.attachedPriceText || ''),
    attachedProductUrl: strVal(p.attachedProductUrl || ''),
    createdAtMs: intVal(p.createdAtMs),
    editedAtMs: intVal(p.editedAtMs || 0)
  };
}

export function canEditPostCaption(post, nowMs = Date.now()) {
  if (!post || !post.createdAtMs) return false;
  return nowMs <= post.createdAtMs + POST_EDIT_WINDOW_MS;
}

export function editRemainingMinutes(post, nowMs = Date.now()) {
  const rem = (Number(post?.createdAtMs || 0) + POST_EDIT_WINDOW_MS) - nowMs;
  if (rem <= 0) return 0;
  return Math.max(1, Math.min(15, Math.ceil(rem / 60000)));
}

export function buildSharePostUrl(post) {
  const base = `${SHARE_BASE_URL}?post=${encodeURIComponent(post.postId)}`;
  return post.isPrivatePost && post.ownerUid ? `${base}&owner=${encodeURIComponent(post.ownerUid)}` : base;
}

export function getPostPhotoEncodingSpec(photoCount = 1) {
  return Number(photoCount) >= 3
    ? { maxSide: 1200, maxChars: 175000 }
    : { maxSide: 1440, maxChars: 205000 };
}

export async function compressDataUrlForCloud(dataUrl, maxChars = 205000, maxSide = 1440, { forceJpeg = false } = {}) {
  if (typeof dataUrl !== 'string' || !dataUrl.startsWith('data:image/')) return '';
  // Always re-encode through <canvas> so EXIF/GPS metadata is 100% stripped even for small images
  void forceJpeg;
  return new Promise((resolve) => {
    const img = new Image();
    img.onload = () => {
      try {
        const longest = Math.max(img.naturalWidth, img.naturalHeight, 1);
        const canvas = document.createElement('canvas');
        const context = canvas.getContext('2d');
        let scale = Math.min(1, maxSide / longest);
        const primaryQualities = [0.88, 0.82, 0.76, 0.70, 0.64, 0.56, 0.48];
        const downscaleQualities = [0.78, 0.70, 0.62, 0.54, 0.46];
        for (let attempt = 0; attempt < 5; attempt += 1) {
          canvas.width = Math.max(1, Math.round(img.naturalWidth * scale));
          canvas.height = Math.max(1, Math.round(img.naturalHeight * scale));
          context.fillStyle = '#FFFFFF';
          context.fillRect(0, 0, canvas.width, canvas.height);
          context.drawImage(img, 0, 0, canvas.width, canvas.height);
          const qualities = attempt === 0 ? primaryQualities : downscaleQualities;
          for (const quality of qualities) {
            const candidate = canvas.toDataURL('image/jpeg', quality);
            if (candidate.length <= maxChars && candidate.startsWith('data:image/jpeg;')) {
              resolve(candidate);
              return;
            }
          }
          scale *= 0.82;
        }
        const fallback = canvas.toDataURL('image/jpeg', 0.40);
        if (fallback.length <= maxChars && fallback.startsWith('data:image/jpeg;')) {
          resolve(fallback);
          return;
        }
      } catch {}
      resolve('');
    };
    img.onerror = () => resolve('');
    img.src = dataUrl;
  });
}

async function extractVideoPosterAndDuration(file) {
  return new Promise((resolve) => {
    const url = URL.createObjectURL(file);
    const v = document.createElement('video');
    v.muted = true;
    v.playsInline = true;
    v.preload = 'metadata';
    let settled = false;
    let timer = null;
    const done = (poster, dur) => {
      if (settled) return;
      settled = true;
      if (timer) clearTimeout(timer);
      URL.revokeObjectURL(url);
      resolve({ posterBase64: poster, durationSec: dur });
    };
    v.onloadeddata = () => {
      try {
        v.currentTime = Math.min(0.2, (v.duration || 0) * 0.1);
      } catch {
        // ignore seek issue
      }
    };
    v.onseeked = () => {
      try {
        const dur = Math.max(0, Math.min(60, Math.round(v.duration || 0)));
        const maxSide = 600;
        const vw = v.videoWidth || 480;
        const vh = v.videoHeight || 640;
        const sc = Math.min(1, maxSide / Math.max(vw, vh));
        const canvas = document.createElement('canvas');
        canvas.width = Math.max(64, Math.round(vw * sc));
        canvas.height = Math.max(64, Math.round(vh * sc));
        const ctx = canvas.getContext('2d');
        if (!ctx) return done('', dur);
        ctx.drawImage(v, 0, 0, canvas.width, canvas.height);
        let poster = '';
        for (const q of [0.72, 0.52, 0.35]) {
          const candidate = canvas.toDataURL('image/jpeg', q);
          if (isSafeImageDataUrl(candidate) && candidate.length <= 150000) {
            poster = candidate;
            break;
          }
        }
        done(poster, dur);
      } catch {
        done('', 0);
      }
    };
    v.onerror = () => done('', 0);
    timer = setTimeout(() => done('', Math.max(0, Math.min(60, Math.round(v.duration || 0)))), 3500);
    v.src = url;
  });
}

function uint8ToBase64(u8) {
  let bin = '';
  for (let i = 0; i < u8.length; i += 8192) {
    bin += String.fromCharCode(...u8.subarray(i, Math.min(u8.length, i + 8192)));
  }
  return btoa(bin);
}

export async function fetchFeedPosts({ followingOnly = false } = {}) {
  const auth = await ensureFirebaseAuth();
  if (!auth) throw new Error('İnternet bağlantısı kurulamadı');
  const { uid: myUid, idToken } = auth;

  const [followDocs, blockedUids] = await Promise.all([
    queryBySingleField(idToken, 'follows', 'followerUid', myUid),
    fetchFeedBlockedUids(idToken, myUid)
  ]);
  const acceptedFollowingUids = new Set(
    followDocs
      .map((d) => d?.fields)
      .filter((f) => fsStr(f, 'status') === 'accepted')
      .map((f) => fsStr(f, 'targetUid'))
      .filter((u) => Boolean(u) && !blockedUids.has(u))
  );

  const map = new Map();
  const pubDocs = await listCollectionPath(idToken, 'public_posts');
  pubDocs.map((d) => parsePostDoc(d, false))
    .filter((p) => p && !blockedUids.has(p.ownerUid))
    .forEach((p) => map.set(p.postId, p));

  const privOwners = [myUid, ...acceptedFollowingUids]
    .filter((u) => UID_REGEX.test(u) && (u === myUid || !blockedUids.has(u)))
    .slice(0, 40);
  await Promise.all(
    privOwners.map(async (ownerUid) => {
      try {
        const pDocs = await listCollectionPath(idToken, `public_profiles/${encodeURIComponent(ownerUid)}/private_posts`);
        pDocs.map((d) => parsePostDoc(d, true))
          .filter((p) => p && !blockedUids.has(p.ownerUid))
          .forEach((p) => map.set(p.postId, p));
      } catch (err) {
        const msg = String(err?.message || '');
        if (!msg.includes('(403)') && !msg.includes('(404)')) throw err;
      }
    })
  );

  return [...map.values()]
    .filter((p) => !blockedUids.has(p.ownerUid) && !isContentHiddenByReport(p.isPrivatePost ? 'private_post' : 'post', p.postId) && (!followingOnly || p.ownerUid === myUid || acceptedFollowingUids.has(p.ownerUid)))
    .sort((a, b) => (b.createdAtMs || 0) - (a.createdAtMs || 0));
}

export async function fetchSinglePost(postId, ownerUid = '') {
  if (!POST_ID_REGEX.test(postId)) return null;
  const auth = await ensureFirebaseAuth();
  if (!auth) throw new Error('Bağlantı kurulamadı');
  const { uid: myUid, idToken } = auth;
  const blockedUids = await fetchFeedBlockedUids(idToken, myUid);
  if (ownerUid && UID_REGEX.test(ownerUid)) {
    if (ownerUid !== myUid && blockedUids.has(ownerUid)) return null;
    const pRes = await execFs('GET', `${FS_BASE}/public_profiles/${encodeURIComponent(ownerUid)}/private_posts/${encodeURIComponent(postId)}`, idToken);
    const parsedPriv = pRes.ok ? parsePostDoc(pRes.data, true) : null;
    if (parsedPriv && !blockedUids.has(parsedPriv.ownerUid)) return parsedPriv;
  }
  const pubRes = await execFs('GET', `${FS_BASE}/public_posts/${encodeURIComponent(postId)}`, idToken);
  if (pubRes.ok) {
    const parsedPub = parsePostDoc(pubRes.data, false);
    if (parsedPub && !blockedUids.has(parsedPub.ownerUid)) return parsedPub;
  }
  return null;
}

export async function createSocialPost({
  profile,
  postKind,
  caption,
  mediaType, // 'photo' | 'video' | 'text'
  photoDataUrls = [],
  videoFile = null,
  attachedItem = null,
  lang = 'TR',
  onStatus = null
}) {
  await assertNotBannedOrMuted({ action: 'post', lang });
  const cleanCaptionCheck = String(caption || '').trim().slice(0, 800);
  assertTextAllowed(cleanCaptionCheck, { field: 'post_caption', lang });
  await checkPostRateLimit({ isVideo: mediaType === 'video', lang });
  const auth = await ensureFirebaseAuth();
  if (!auth) throw new Error(localizedText(lang, 'Sunucuya bağlanılamadı', 'Connection failed'));
  const { uid: myUid, idToken } = auth;
  const ownerMeta = cleanOwnerMeta(profile);
  const effProfile = profile && (profile.username || profile.displayName) ? profile : readLocalProfileFallback();
  const cleanUser = ownerMeta.cleanUser;
  const cleanDisplay = ownerMeta.cleanDisplay;
  const isPrivate = ownerMeta.isPrivate;
  let cleanAvatar = ownerMeta.cleanAvatar;
  if (!cleanAvatar && isSafeImageDataUrl(effProfile?.avatarBase64 || '', 90000)) {
    cleanAvatar = await compressAvatarThumbFromDataUrl(effProfile.avatarBase64);
  }
  if (!isValidFeedUsername(cleanUser)) {
    throwFeedUsernameRequired('Gönderi paylaşmak için önce bir kullanıcı adı oluşturmalısın');
  }
  const validKind = SOCIAL_POST_KINDS.some((k) => k.key === postKind) ? postKind : 'outfit';
  const cleanCaption = String(caption || '').trim().slice(0, 800);
  const postId = randomId('p_');
  const nowMs = safeNowMs();

  let cleanPhotos = [];
  if (mediaType === 'photo') {
    const rawList = (photoDataUrls || []).slice(0, 4);
    const { maxSide, maxChars } = getPostPhotoEncodingSpec(rawList.length);
    for (const raw of rawList) {
      const comp = await compressDataUrlForCloud(raw, maxChars, maxSide);
      if (comp) cleanPhotos.push(comp);
    }
    if (!cleanPhotos.length) throw new Error('En az 1 fotoğraf gerekli');
    await moderateImagesForCloudUpload({
      images: cleanPhotos,
      context: 'post',
      text: cleanCaption,
      idToken,
      uid: myUid,
      lang,
      onStatus,
      skipSessionCache: true
    });
  } else if (mediaType === 'text' && !cleanCaption) {
    throw new Error('Açıklama boş bırakılamaz');
  }

  let posterBase64 = '';
  let chunkCount = 0;
  let videoMime = '';
  let videoDurationSec = 0;

  if (mediaType === 'video') {
    if (!videoFile || !videoFile.size) throw new Error('Video dosyası bulunamadı');
    if (videoFile.size > MAX_VIDEO_BYTES) throw new Error('Video boyutu en fazla 7.5 MB olabilir');
    await validateUploadedVideoFile(videoFile);
    const meta = await extractVideoPosterAndDuration(videoFile);
    posterBase64 = meta.posterBase64;
    videoDurationSec = meta.durationSec;
    videoMime = sanitizeVideoMime(videoFile.type, 'video/mp4');

    await moderateVideoForCloudUpload({
      videoFile,
      posterBase64,
      text: cleanCaption,
      idToken,
      lang,
      onStatus
    });

    const buf = new Uint8Array(await videoFile.arrayBuffer());
    const chunks = [];
    for (let pos = 0; pos < buf.length && chunks.length < MAX_VIDEO_CHUNKS; pos += VIDEO_CHUNK_BYTES) {
      chunks.push(buf.subarray(pos, Math.min(buf.length, pos + VIDEO_CHUNK_BYTES)));
    }
    if (!chunks.length) throw new Error('Video parça limiti aşıldı');
    const colPath = postCollectionPath(myUid, isPrivate);
    for (let i = 0; i < chunks.length; i += 1) {
      const cRes = await execFs('PATCH', `${FS_BASE}/${colPath}/${encodeURIComponent(postId)}/media_chunks/${i}`, idToken, {
        fields: {
          ownerUid: strVal(myUid),
          index: intVal(i),
          b64: strVal(uint8ToBase64(chunks[i]))
        }
      });
      if (!cRes.ok) throw new Error(formatFeedFsError(cRes.status, cRes.data, 'Video yüklenemedi'));
    }
    chunkCount = chunks.length;
  }

  const itemName = attachedItem ? String(attachedItem.name || cleanGarmentTitleForName(attachedItem.colors?.[0], attachedItem.subCategory, lang)).slice(0, 120) : '';
  const postObj = {
    postId,
    ownerUid: myUid,
    ownerUsername: cleanUser,
    ownerDisplayName: cleanDisplay,
    ownerAvatar: cleanAvatar,
    postKind: validKind,
    caption: cleanCaption,
    mediaType,
    photos: cleanPhotos,
    posterBase64,
    chunkCount,
    videoMime,
    videoDurationSec,
    attachedItemName: itemName,
    attachedCategory: attachedItem ? String(attachedItem.category || 'TOP').slice(0, 32) : '',
    attachedPriceText: attachedItem ? String(attachedItem.priceText || '').slice(0, 40) : '',
    attachedProductUrl: attachedItem && isSafePublicHttpsUrl(attachedItem.productUrl || '', 1000) ? String(attachedItem.productUrl).trim() : '',
    createdAtMs: nowMs,
    editedAtMs: 0,
    isPrivatePost: isPrivate
  };

  const colPath = postCollectionPath(myUid, isPrivate);
  const res = await execFs('PATCH', `${FS_BASE}/${colPath}/${encodeURIComponent(postId)}`, idToken, {
    fields: buildPostFields(postObj)
  });
  if (!res.ok) throw new Error(formatFeedFsError(res.status, res.data, 'Gönderi paylaşılamadı'));
  await recordPostCreated({ isVideo: mediaType === 'video' }).catch(() => {});
  trackFeature('post_create', `${validKind}/${mediaType}`);
  return postObj;
}

const videoBlobCache = new Map();

export async function loadPostVideoBlobUrl(post) {
  if (!POST_ID_REGEX.test(post?.postId || '')) throw new Error('Geçersiz gönderi');
  if (videoBlobCache.has(post.postId)) return videoBlobCache.get(post.postId);
  const safeChunks = Math.min(MAX_VIDEO_CHUNKS, Math.max(0, Math.trunc(Number(post.chunkCount) || 0)));
  if (!safeChunks) throw new Error('Video parçası yok');
  const auth = await ensureFirebaseAuth();
  if (!auth) throw new Error('Bağlantı kurulamadı');
  const { idToken } = auth;
  const colPath = postCollectionPath(post.ownerUid, post.isPrivatePost);

  const byteParts = [];
  for (let i = 0; i < safeChunks; i += 1) {
    const res = await execFs('GET', `${FS_BASE}/${colPath}/${encodeURIComponent(post.postId)}/media_chunks/${i}`, idToken);
    if (!res.ok) throw new Error(`Video indirilemedi (${res.status})`);
    const b64 = fsStr(res.data?.fields, 'b64');
    const bin = atob(b64);
    const arr = new Uint8Array(bin.length);
    for (let j = 0; j < bin.length; j += 1) arr[j] = bin.charCodeAt(j);
    byteParts.push(arr);
  }
  const blob = new Blob(byteParts, { type: sanitizeVideoMime(post.videoMime, 'video/mp4') });
  const blobUrl = URL.createObjectURL(blob);
  if (videoBlobCache.size >= 6) {
    const oldestKey = videoBlobCache.keys().next().value;
    const oldUrl = videoBlobCache.get(oldestKey);
    videoBlobCache.delete(oldestKey);
    if (oldUrl) try { URL.revokeObjectURL(oldUrl); } catch {}
  }
  videoBlobCache.set(post.postId, blobUrl);
  return blobUrl;
}

export async function editPostCaption(post, newCaption) {
  await assertNotBannedOrMuted({ action: 'post' });
  assertTextAllowed(String(newCaption || '').trim().slice(0, 800), { field: 'post_caption' });
  const auth = await ensureFirebaseAuth();
  if (!auth) throw new Error('Bağlantı kurulamadı');
  const { uid: myUid, idToken } = auth;
  if (post.ownerUid !== myUid) throw new Error('Sadece kendi gönderini düzenleyebilirsin');
  const nowMs = safeNowMs();
  if (!canEditPostCaption(post, nowMs)) throw new Error('15 dakikalık düzenleme süresi doldu');
  const cleanCap = String(newCaption || '').trim().slice(0, 800);
  if (post.mediaType === 'text' && !cleanCap) throw new Error('Yazı gönderisi boş olamaz');

  const updated = { ...post, caption: cleanCap, editedAtMs: nowMs };
  const colPath = postCollectionPath(post.ownerUid, post.isPrivatePost);
  const res = await execFs('PATCH', `${FS_BASE}/${colPath}/${encodeURIComponent(post.postId)}`, idToken, {
    fields: buildPostFields(updated)
  });
  if (!res.ok) {
    throw new Error(res.status === 403 ? '15 dakikalık düzenleme süresi dolmuş' : formatFeedFsError(res.status, res.data, 'Düzenlenemedi'));
  }
  trackFeature('post_edit');
  return updated;
}

export async function deleteSocialPost(post) {
  const auth = await ensureFirebaseAuth();
  if (!auth) throw new Error('Bağlantı kurulamadı');
  const { uid: myUid, idToken } = auth;
  if (post.ownerUid !== myUid) throw new Error('Yetkisiz');
  const colPath = postCollectionPath(post.ownerUid, post.isPrivatePost);
  const cDocs = await listCollectionPath(idToken, `${colPath}/${encodeURIComponent(post.postId)}/comments`).catch(() => []);
  for (const c of cDocs) {
    const cid = (c.name || '').split('/').pop();
    if (cid) await execFs('DELETE', `${FS_BASE}/${colPath}/${encodeURIComponent(post.postId)}/comments/${encodeURIComponent(cid)}`, idToken).catch(() => {});
  }
  for (let i = 0; i < (post.chunkCount || 0); i += 1) {
    await execFs('DELETE', `${FS_BASE}/${colPath}/${encodeURIComponent(post.postId)}/media_chunks/${i}`, idToken).catch(() => {});
  }
  const res = await execFs('DELETE', `${FS_BASE}/${colPath}/${encodeURIComponent(post.postId)}`, idToken);
  if (!res.ok && res.status !== 404) throw new Error(`Silinemedi (${res.status})`);
  const cachedVidUrl = videoBlobCache.get(post.postId);
  if (cachedVidUrl) {
    videoBlobCache.delete(post.postId);
    try { URL.revokeObjectURL(cachedVidUrl); } catch {}
  }
  trackFeature('post_delete');
}

export async function migrateMyPostsForPrivacy(myUid, nextIsPrivate) {
  const auth = await ensureFirebaseAuth();
  if (!auth) return;
  const { idToken } = auth;
  const srcDocs = nextIsPrivate
    ? await queryBySingleField(idToken, 'public_posts', 'ownerUid', myUid)
    : await listCollectionPath(idToken, `public_profiles/${encodeURIComponent(myUid)}/private_posts`);

  for (const doc of srcDocs) {
    const post = parsePostDoc(doc, !nextIsPrivate);
    if (!post) continue;
    const srcCol = postCollectionPath(myUid, !nextIsPrivate);
    const dstCol = postCollectionPath(myUid, nextIsPrivate);
    for (let i = 0; i < (post.chunkCount || 0); i += 1) {
      const cRes = await execFs('GET', `${FS_BASE}/${srcCol}/${encodeURIComponent(post.postId)}/media_chunks/${i}`, idToken);
      if (cRes.ok) {
        const b64 = fsStr(cRes.data?.fields, 'b64');
        if (b64) {
          await execFs('PATCH', `${FS_BASE}/${dstCol}/${encodeURIComponent(post.postId)}/media_chunks/${i}`, idToken, {
            fields: { ownerUid: strVal(myUid), index: intVal(i), b64: strVal(b64) }
          }).catch(() => {});
        }
      }
    }
    const wRes = await execFs('PATCH', `${FS_BASE}/${dstCol}/${encodeURIComponent(post.postId)}`, idToken, {
      fields: buildPostFields(post)
    });
    if (wRes.ok) {
      const srcComments = await listCollectionPath(idToken, `${srcCol}/${encodeURIComponent(post.postId)}/comments`).catch(() => []);
      for (const cDoc of srcComments) {
        const cid = (cDoc?.name || '').split('/').pop() || '';
        if (!cid || !cDoc?.fields) continue;
        const cpRes = await execFs(
          'PATCH',
          `${FS_BASE}/${dstCol}/${encodeURIComponent(post.postId)}/comments/${encodeURIComponent(cid)}`,
          idToken,
          { fields: cDoc.fields }
        ).catch(() => ({ ok: false }));
        if (cpRes.ok) {
          await execFs('DELETE', `${FS_BASE}/${srcCol}/${encodeURIComponent(post.postId)}/comments/${encodeURIComponent(cid)}`, idToken).catch(() => {});
        }
      }
      for (let i = 0; i < (post.chunkCount || 0); i += 1) {
        await execFs('DELETE', `${FS_BASE}/${srcCol}/${encodeURIComponent(post.postId)}/media_chunks/${i}`, idToken).catch(() => {});
      }
      await execFs('DELETE', `${FS_BASE}/${srcCol}/${encodeURIComponent(post.postId)}`, idToken).catch(() => {});
    }
  }
}

export async function fetchPostLikeState(postId) {
  const auth = await ensureFirebaseAuth();
  if (!auth) return { count: 0, liked: false };
  const myUid = auth.uid || getStoredUid();
  const uids = await fetchPostLikeUids(auth.idToken, postId);
  return { count: uids.length, liked: Boolean(myUid && uids.includes(myUid)) };
}

async function fetchPostLikeUids(idToken, postId) {
  const docs = await queryBySingleField(idToken, 'item_likes', 'targetKey', `post_${postId}`, { limit: null });
  const likes = docs.map(({ fields }) => ({ uid: fsStr(fields, 'uid'), time: fsInt(fields, 'createdAtMs') }))
    .filter(({ uid }) => uid)
    .sort((a, b) => b.time - a.time || (a.uid < b.uid ? -1 : a.uid > b.uid ? 1 : 0));
  return [...new Set(likes.map(({ uid }) => uid))];
}

export async function fetchPostLikers(postId) {
  const auth = await ensureFirebaseAuth();
  if (!auth) throw new Error('Bağlantı kurulamadı');
  const uids = await fetchPostLikeUids(auth.idToken, postId);
  if (!uids.length) return [];
  const blocked = await fetchFeedBlockedUids(auth.idToken, auth.uid);
  const visible = uids.filter((uid) => !blocked.has(uid));
  const people = [];
  for (let index = 0; index < visible.length; index += 8) {
    const batch = visible.slice(index, index + 8);
    people.push(...await Promise.all(batch.map(async (uid) => {
      const profile = await fetchPublicProfileHeaderCached(auth.idToken, uid).catch(() => null);
      return profile || { uid, username: '', displayName: '', avatarBase64: '' };
    })));
  }
  return people;
}

export async function togglePostLike(post, myProfile) {
  await assertNotBannedOrMuted({ action: 'like' });
  checkFollowOrLikeDebounce({ kind: 'like', targetKey: `post_${post.postId}` });
  const auth = await ensureFirebaseAuth();
  if (!auth) throw new Error('Bağlantı kurulamadı');
  const { uid: myUid, idToken } = auth;
  const targetKey = `post_${post.postId}`;
  const likeId = `${myUid}_${targetKey}`;
  const gRes = await execFs('GET', `${FS_BASE}/item_likes/${encodeURIComponent(likeId)}`, idToken);
  if (gRes.ok) {
    const dRes = await execFs('DELETE', `${FS_BASE}/item_likes/${encodeURIComponent(likeId)}`, idToken);
    if (!dRes.ok && dRes.status !== 404) throw new Error(`Beğeni kaldırılamadı (${dRes.status})`);
    return false;
  }
  const { cleanUser } = cleanOwnerMeta(myProfile);
  if (!isValidFeedUsername(cleanUser)) {
    throwFeedUsernameRequired('Gönderi beğenmek için önce bir kullanıcı adı oluşturmalısın');
  }
  const pRes = await execFs('PATCH', `${FS_BASE}/item_likes/${encodeURIComponent(likeId)}`, idToken, {
    fields: {
      uid: strVal(myUid),
      targetKey: strVal(targetKey),
      createdAtMs: intVal(safeNowMs())
    }
  });
  if (!pRes.ok) throw new Error(`Beğenilemedi (${pRes.status})`);
  trackFeature('post_like', post.postKind);
  if (post.ownerUid !== myUid) {
    await sendNotificationBestEffort({
      targetUid: post.ownerUid,
      type: 'post_like',
      profile: myProfile,
      postId: post.postId,
      postOwnerUid: post.ownerUid,
      previewText: (post.caption || 'Gönderini beğendi').slice(0, 120)
    }).catch(() => {});
  }
  return true;
}

export function resolveCommentCount(storedCount = 0, fetchedCount = null) {
  const base = fetchedCount === null || fetchedCount === undefined ? storedCount : fetchedCount;
  const n = Number(base);
  return Number.isFinite(n) && n > 0 ? Math.trunc(n) : 0;
}

export function adjustCommentCount(currentCount = 0, delta = 0) {
  const n = (Number(currentCount) || 0) + (Number(delta) || 0);
  return Number.isFinite(n) && n > 0 ? Math.trunc(n) : 0;
}

export function parseParentCommentIdFromId(commentId = '') {
  const m = REPLY_COMMENT_ID_REGEX.exec(String(commentId || '').trim());
  return m ? m[1] : '';
}

export function resolveRootCommentId(comment) {
  if (!comment) return '';
  const explicit = String(comment.parentCommentId || '').trim();
  if (explicit) return explicit;
  const fromId = parseParentCommentIdFromId(comment.commentId || '');
  return fromId || String(comment.commentId || '').trim();
}

export function buildReplyCommentId(rootCommentId = '', nonceOverride = null) {
  const trimmed = String(rootCommentId || '').trim();
  const root = parseParentCommentIdFromId(trimmed) || trimmed;
  if (!/^[A-Za-z0-9_-]{1,34}$/.test(root)) return randomId('c_');
  let nonce = '';
  if (typeof nonceOverride === 'string' && /^[A-Za-z0-9]{10}$/.test(nonceOverride)) {
    nonce = nonceOverride;
  } else {
    const arr = new Uint32Array(10);
    if (typeof window !== 'undefined' && window.crypto?.getRandomValues) {
      window.crypto.getRandomValues(arr);
    } else if (typeof globalThis !== 'undefined' && globalThis.crypto?.getRandomValues) {
      globalThis.crypto.getRandomValues(arr);
    } else {
      for (let i = 0; i < 10; i += 1) arr[i] = Math.floor(Math.random() * 1e9);
    }
    nonce = Array.from(arr, (n) => REPLY_NONCE_CHARS[n % REPLY_NONCE_CHARS.length]).join('');
  }
  const candidate = `c_r${nonce}_${root}`;
  return candidate.length <= 48 ? candidate : randomId('c_');
}

export function composeReplyStoredText(rawText = '', replyToUsername = '') {
  const trimmed = String(rawText || '').trim();
  const cleanUser = String(replyToUsername || '').trim().replace(/^@+/, '').toLowerCase().slice(0, 24);
  const mention = cleanUser ? `@${cleanUser}` : '';
  if (!mention) return trimmed.slice(0, 500);
  if (!trimmed) return mention.slice(0, 500);
  const lowerTrimmed = trimmed.toLowerCase();
  const lowerMention = mention.toLowerCase();
  if (
    lowerTrimmed === lowerMention ||
    lowerTrimmed.startsWith(`${lowerMention} `) ||
    lowerTrimmed.startsWith(`${lowerMention}\n`)
  ) {
    return trimmed.slice(0, 500);
  }
  return `${mention} ${trimmed}`.slice(0, 500);
}

export function extractLeadingReplyMention(text = '', isReply = false) {
  const str = String(text || '');
  if (!isReply) return { mention: null, body: str };
  const trimmed = str.trimStart();
  const m = LEADING_MENTION_REGEX.exec(trimmed);
  if (!m) return { mention: null, body: str };
  return {
    mention: `@${m[1]}`,
    body: String(m[2] || '').trim()
  };
}

export function buildCommentThreads(comments = []) {
  if (!Array.isArray(comments) || !comments.length) return [];
  const normalized = comments
    .map((c) => {
      const effectiveParent = String(c.parentCommentId || '').trim() || parseParentCommentIdFromId(c.commentId);
      return effectiveParent === (c.parentCommentId || '') ? c : { ...c, parentCommentId: effectiveParent };
    })
    .sort((a, b) => ((a.createdAtMs || 0) - (b.createdAtMs || 0)) || String(a.commentId || '').localeCompare(String(b.commentId || '')));

  const topLevelIds = new Set(normalized.filter((c) => !c.parentCommentId).map((c) => c.commentId));
  const repliesByParent = new Map();
  const topEntries = [];

  for (const c of normalized) {
    if (c.parentCommentId && topLevelIds.has(c.parentCommentId)) {
      if (!repliesByParent.has(c.parentCommentId)) repliesByParent.set(c.parentCommentId, []);
      repliesByParent.get(c.parentCommentId).push(c);
    } else {
      topEntries.push(c);
    }
  }

  return topEntries.map((parent) => ({
    parent,
    replies: repliesByParent.get(parent.commentId) || []
  }));
}

export function buildSortedCommentThreads(
  comments = [],
  {
    sortMode = 'newest',
    likeCountsByCommentId = new Map(),
    activePinnedCommentId = null,
    freshTopCommentIds = []
  } = {}
) {
  const baseThreads = buildCommentThreads(comments);
  if (!baseThreads.length) return [];

  const getLikes = (cid) => {
    if (likeCountsByCommentId instanceof Map) {
      return Number(likeCountsByCommentId.get(cid) || 0);
    }
    if (likeCountsByCommentId && typeof likeCountsByCommentId === 'object') {
      return Number(likeCountsByCommentId[cid] || 0);
    }
    return 0;
  };

  const cleanPinnedId = String(activePinnedCommentId || '').trim();
  let pinnedThread = null;
  const remaining = [];

  if (cleanPinnedId) {
    for (const thread of baseThreads) {
      if (thread.parent.commentId === cleanPinnedId) {
        pinnedThread = thread;
      } else {
        const pinnedReply = thread.replies.find((r) => r.commentId === cleanPinnedId);
        if (pinnedReply) {
          pinnedThread = { parent: pinnedReply, replies: [] };
          remaining.push({
            parent: thread.parent,
            replies: thread.replies.filter((r) => r.commentId !== cleanPinnedId)
          });
        } else {
          remaining.push(thread);
        }
      }
    }
  } else {
    remaining.push(...baseThreads);
  }

  const freshOrder = new Map();
  if (sortMode === 'popular' && Array.isArray(freshTopCommentIds)) {
    freshTopCommentIds.forEach((cid, idx) => {
      const clean = String(cid || '').trim();
      if (clean && clean !== cleanPinnedId && !freshOrder.has(clean)) {
        freshOrder.set(clean, idx);
      }
    });
  }

  const freshThreads = [];
  const sortableThreads = [];
  for (const thread of remaining) {
    if (freshOrder.has(thread.parent.commentId)) {
      freshThreads.push(thread);
    } else {
      sortableThreads.push(thread);
    }
  }
  freshThreads.sort((a, b) => (freshOrder.get(b.parent.commentId) ?? -1) - (freshOrder.get(a.parent.commentId) ?? -1));

  const descId = (a, b) => String(b.parent.commentId || '').localeCompare(String(a.parent.commentId || ''));
  const sortedRemaining = [...sortableThreads].sort((a, b) => {
    if (sortMode === 'popular') {
      const likeDiff = getLikes(b.parent.commentId) - getLikes(a.parent.commentId);
      if (likeDiff !== 0) return likeDiff;
      const replyDiff = (b.replies?.length || 0) - (a.replies?.length || 0);
      if (replyDiff !== 0) return replyDiff;
    }
    const tsDiff = (Number(b.parent.createdAtMs) || 0) - (Number(a.parent.createdAtMs) || 0);
    if (tsDiff !== 0) return tsDiff;
    return descId(a, b);
  });

  const out = [];
  if (pinnedThread) out.push(pinnedThread);
  out.push(...freshThreads, ...sortedRemaining);
  return out;
}

export function isCommentThreadExpanded(rootCommentId, replyCount, overrides) {
  if (!replyCount || replyCount <= 0) return false;
  if (overrides instanceof Map && overrides.has(rootCommentId)) {
    return Boolean(overrides.get(rootCommentId));
  }
  if (overrides && typeof overrides === 'object' && Object.prototype.hasOwnProperty.call(overrides, rootCommentId)) {
    return Boolean(overrides[rootCommentId]);
  }
  return replyCount <= AUTO_EXPAND_REPLY_THRESHOLD;
}

export function isCommentReplyNotification(type = '', previewText = '') {
  return String(type || '') === 'post_comment' && String(previewText || '').startsWith(COMMENT_REPLY_PREVIEW_PREFIX);
}

export function stripCommentReplyPrefix(previewText = '') {
  const s = String(previewText || '');
  return (s.startsWith(COMMENT_REPLY_PREVIEW_PREFIX) ? s.slice(COMMENT_REPLY_PREVIEW_PREFIX.length) : s).trim();
}

export function isCommentLikeNotification(type = '', previewText = '', notifId = '') {
  const t = String(type || '').trim();
  const id = String(notifId || '').trim();
  if (t === 'comment_like') return true;
  if (COMMENT_LIKE_NOTIF_ID_REGEX.test(id)) return true;
  const p = String(previewText || '');
  return !id && t === 'post_like' && (p.startsWith(COMMENT_LIKE_PREVIEW_PREFIX) || p.trim() === '♥');
}

export function stripCommentLikePrefix(previewText = '') {
  const s = String(previewText || '').trimStart();
  if (s.startsWith(COMMENT_LIKE_PREVIEW_PREFIX)) return s.slice(COMMENT_LIKE_PREVIEW_PREFIX.length).trim();
  if (s.startsWith('♥')) return s.slice(1).trim();
  return s.trim();
}

export function localizeNotificationSnippet(snippet = '', lang = 'TR') {
  const clean = String(snippet || '').trim();
  if (clean === '[Fotoğraf]' || clean === '[Photo]') {
    return lang === 'TR' ? '[Fotoğraf]' : '[Photo]';
  }
  return clean;
}

export function formatCompactLikeCount(count = 0, lang = 'TR') {
  const n = Math.trunc(Number(count) || 0);
  if (!Number.isFinite(n) || n <= 0) return '';
  if (n < 1000) return String(n);
  const isTr = lang === 'TR';
  const sep = isTr ? ',' : '.';
  if (n < 1000000) {
    const suffix = isTr ? 'B' : 'K';
    const tenths = Math.trunc(n / 100);
    const whole = Math.trunc(tenths / 10);
    const frac = tenths % 10;
    return (n < 100000 && frac !== 0) ? `${whole}${sep}${frac}${suffix}` : `${whole}${suffix}`;
  }
  const tenths = Math.trunc(n / 100000);
  const whole = Math.trunc(tenths / 10);
  const frac = tenths % 10;
  return (n < 100000000 && frac !== 0) ? `${whole}${sep}${frac}M` : `${whole}M`;
}

export function buildCommentLikeDocId(uid = '', commentId = '') {
  return `${String(uid || '').trim()}_${String(commentId || '').trim()}`;
}

function fnv1a32Hex(input, seed) {
  let h = seed >>> 0;
  for (let i = 0; i < input.length; i += 1) {
    h = Math.imul((h ^ input.charCodeAt(i)) >>> 0, 16777619) >>> 0;
  }
  return (h >>> 0).toString(16).padStart(8, '0');
}

export function buildCommentLikeNotifId(fromUid = '', commentId = '') {
  const key = `${String(fromUid || '').trim()}|${String(commentId || '').trim()}`;
  const h1 = fnv1a32Hex(key, 0x811c9dc5);
  const h2 = fnv1a32Hex(key, 0x9e3779b9);
  const h3 = fnv1a32Hex(key, 0x517cc1b7);
  return `cl_${h1}${h2}${h3}`;
}

export function shouldSendCommentLikeNotification(actorUid = '', commentAuthorUid = '', alreadySentKeys = new Set(), commentId = '') {
  const cleanActor = String(actorUid || '').trim();
  const cleanAuthor = String(commentAuthorUid || '').trim();
  const cleanCid = String(commentId || '').trim();
  if (!cleanActor || !cleanAuthor || !cleanCid) return false;
  if (cleanActor === cleanAuthor) return false;
  const key = `${cleanActor}_${cleanCid}`;
  return !(alreadySentKeys instanceof Set ? alreadySentKeys.has(key) : Boolean(alreadySentKeys?.[key]));
}

export function applyOptimisticCommentLike(current = { count: 0, likedByMe: false }) {
  const prevLiked = Boolean(current?.likedByMe);
  const prevCount = Math.max(0, Math.trunc(Number(current?.count) || 0));
  const nextLiked = !prevLiked;
  const nextCount = Math.max(0, prevCount + (nextLiked ? 1 : -1));
  return { count: nextCount, likedByMe: nextLiked };
}

export function aggregateCommentLikes(records = [], myUid = '') {
  const uidsByComment = new Map();
  for (const row of (records || [])) {
    const cid = String(row?.commentId || '').trim();
    const uid = String(row?.uid || '').trim();
    if (!cid || !uid) continue;
    let set = uidsByComment.get(cid);
    if (!set) {
      set = new Set();
      uidsByComment.set(cid, set);
    }
    set.add(uid);
  }
  const cleanMe = String(myUid || '').trim();
  const out = new Map();
  for (const [cid, uids] of uidsByComment.entries()) {
    out.set(cid, {
      count: uids.size,
      likedByMe: Boolean(cleanMe && uids.has(cleanMe))
    });
  }
  return out;
}

export async function fetchPostCommentLikes(postId) {
  if (!POST_ID_REGEX.test(postId || '')) return new Map();
  const gen = commentLikeSessionGen;
  const auth = await ensureFirebaseAuth();
  if (!auth) throw new Error('Bağlantı kurulamadı');
  const myUid = auth.uid || getStoredUid();
  const docs = await queryBySingleField(auth.idToken, 'comment_likes', 'postId', postId, { limit: 500 });
  const records = docs.map((doc) => ({
    commentId: fsStr(doc?.fields, 'commentId'),
    uid: fsStr(doc?.fields, 'uid')
  })).filter((r) => r.commentId && r.uid);
  const aggregated = aggregateCommentLikes(records, myUid);
  if (gen === commentLikeSessionGen) {
    cachePostCommentLikes(postId, aggregated);
  }
  return aggregated;
}

export async function setCommentLike({ post, comment, myProfile, desiredLiked }) {
  if (!POST_ID_REGEX.test(post?.postId || '') || !COMMENT_ID_REGEX.test(comment?.commentId || '')) {
    throw new Error('Geçersiz yorum kimliği');
  }
  await assertNotBannedOrMuted({ action: 'like' });
  checkFollowOrLikeDebounce({ kind: 'like', targetKey: `comment_${comment.commentId}` });
  const auth = await ensureFirebaseAuth();
  if (!auth) throw new Error('Bağlantı kurulamadı');
  const { uid: myUid, idToken } = auth;
  const { cleanUser } = cleanOwnerMeta(myProfile);
  if (!isValidFeedUsername(cleanUser)) {
    throwFeedUsernameRequired('Yorum beğenmek için önce bir kullanıcı adı oluşturmalısın');
  }
  const likeId = buildCommentLikeDocId(myUid, comment.commentId);
  if (!desiredLiked) {
    const dRes = await execFs('DELETE', `${FS_BASE}/comment_likes/${encodeURIComponent(likeId)}`, idToken);
    if (!dRes.ok && dRes.status !== 404) {
      throw new Error(formatFeedFsError(dRes.status, dRes.data, 'Beğeni kaldırılamadı'));
    }
    return false;
  }
  const pRes = await execFs('PATCH', `${FS_BASE}/comment_likes/${encodeURIComponent(likeId)}`, idToken, {
    fields: {
      uid: strVal(myUid),
      postId: strVal(post.postId),
      commentId: strVal(comment.commentId),
      createdAtMs: intVal(safeNowMs())
    }
  });
  if (!pRes.ok) {
    throw new Error(formatFeedFsError(pRes.status, pRes.data, 'Yorum beğenilemedi'));
  }
  trackFeature('comment_like', comment.parentCommentId ? 'reply' : 'comment');
  if (shouldSendCommentLikeNotification(myUid, comment.authorUid, sentCommentLikeNotifs, comment.commentId)) {
    const snippet = formatReplyPreviewSnippet(comment, 'TR');
    const preview = `${COMMENT_LIKE_PREVIEW_PREFIX}${snippet}`.slice(0, 160);
    const notifRes = await sendNotificationBestEffort({
      targetUid: comment.authorUid,
      type: 'post_like',
      profile: myProfile,
      postId: post.postId,
      postOwnerUid: post.ownerUid,
      previewText: preview,
      notifId: buildCommentLikeNotifId(myUid, comment.commentId),
      createOnly: true
    }).catch(() => ({ ok: false, status: 0 }));
    if (notifRes?.ok || notifRes?.status === 409 || notifRes?.status === 412) {
      sentCommentLikeNotifs.add(`${myUid}_${comment.commentId}`);
    }
  }
  return true;
}

export function formatReplyPreviewSnippet(comment, lang = 'TR') {
  if (!comment) return '';
  const isReply = Boolean(comment.parentCommentId || parseParentCommentIdFromId(comment.commentId));
  const { body } = extractLeadingReplyMention(comment.text || '', isReply);
  const clean = body.replace(/\s+/g, ' ').trim();
  if (clean) return clean.slice(0, 80);
  if (comment.mediaType === 'gif') return '[GIF]';
  if (comment.mediaType === 'image') return localizedText(lang, '[Fotoğraf]', '[Photo]');
  return '';
}

export async function fetchPostCommentCount(post) {
  const comments = await fetchPostComments(post);
  return comments.length;
}

export async function fetchPostComments(post) {
  const auth = await ensureFirebaseAuth();
  if (!auth) throw new Error('Bağlantı kurulamadı');
  const blockedUids = await fetchFeedBlockedUids(auth.idToken, auth.uid);
  const colPath = postCollectionPath(post.ownerUid, post.isPrivatePost);
  const docs = await listCollectionPath(auth.idToken, `${colPath}/${encodeURIComponent(post.postId)}/comments`);
  return docs.map((doc) => {
    const f = doc.fields;
    if (!f) return null;
    const commentId = fsStr(f, 'commentId') || (doc.name || '').split('/').pop() || '';
    const postId = fsStr(f, 'postId');
    const authorUid = fsStr(f, 'authorUid');
    if (!commentId || !postId || !authorUid || blockedUids.has(authorUid) || isContentHiddenByReport('comment', commentId)) return null;
    const explicitParent = fsStr(f, 'parentCommentId').trim();
    return {
      commentId,
      postId,
      authorUid,
      authorUsername: fsStr(f, 'authorUsername'),
      authorDisplayName: fsStr(f, 'authorDisplayName'),
      authorAvatar: fsStr(f, 'authorAvatar'),
      text: fsStr(f, 'text'),
      mediaType: fsStr(f, 'mediaType') || 'none',
      mediaBase64: fsStr(f, 'mediaBase64'),
      mediaUrl: fsStr(f, 'mediaUrl'),
      createdAtMs: fsInt(f, 'createdAtMs'),
      parentCommentId: explicitParent || parseParentCommentIdFromId(commentId)
    };
  }).filter(Boolean).sort((a, b) => (a.createdAtMs - b.createdAtMs) || String(a.commentId).localeCompare(String(b.commentId)));
}

export async function addPostComment({
  post,
  myProfile,
  text = '',
  mediaType = 'none',
  mediaBase64 = '',
  mediaUrl = '',
  replyToCommentId = '',
  replyToAuthorUid = '',
  replyToUsername = '',
  lang = 'TR',
  onStatus = null
}) {
  await assertNotBannedOrMuted({ action: 'comment' });
  assertTextAllowed(String(text || '').trim().slice(0, 500), { field: 'comment' });
  checkCommentRateLimit({ postId: post?.postId, text });
  const auth = await ensureFirebaseAuth();
  if (!auth) throw new Error('Bağlantı kurulamadı');
  const { uid: myUid, idToken } = auth;
  const ownerMeta = cleanOwnerMeta(myProfile);
  const effProfile = myProfile && (myProfile.username || myProfile.displayName) ? myProfile : readLocalProfileFallback();
  const cleanUser = ownerMeta.cleanUser;
  const cleanDisplay = ownerMeta.cleanDisplay;
  let cleanAvatar = ownerMeta.cleanAvatar;
  if (!cleanAvatar && isSafeImageDataUrl(effProfile?.avatarBase64 || '', 90000)) {
    cleanAvatar = await compressAvatarThumbFromDataUrl(effProfile.avatarBase64);
  }
  if (!isValidFeedUsername(cleanUser)) {
    throwFeedUsernameRequired('Yorum yapmak için önce bir kullanıcı adı oluşturmalısın');
  }
  const rawText = String(text || '').trim();
  let cleanB64 = '';
  let cleanUrl = '';
  let finalType = 'none';

  if (mediaType === 'image' && mediaBase64) {
    cleanB64 = await compressDataUrlForCloud(mediaBase64, 240000, 720);
    if (cleanB64) finalType = 'image';
  } else if (mediaType === 'gif') {
    if (isSafeGifDataUrl(mediaBase64, 255000)) {
      cleanB64 = mediaBase64;
      finalType = 'gif';
    } else if (isSafeExternalGifUrl(mediaUrl)) {
      cleanUrl = mediaUrl.trim().slice(0, 600);
      finalType = 'gif';
    }
  }
  if (!rawText && !cleanB64 && !cleanUrl) {
    throw new Error('Yorum yazısı, fotoğraf veya GIF seçmelisin');
  }

  if ((finalType === 'image' || finalType === 'gif') && cleanB64) {
    await moderateImagesForCloudUpload({
      images: [cleanB64],
      context: 'comment',
      text: rawText,
      idToken,
      uid: myUid,
      lang,
      onStatus,
      skipSessionCache: true
    });
  }

  const cleanTargetCommentId = String(replyToCommentId || '').trim();
  const rootParentId = cleanTargetCommentId
    ? (parseParentCommentIdFromId(cleanTargetCommentId) || cleanTargetCommentId)
    : '';
  const commentId = rootParentId ? buildReplyCommentId(rootParentId) : randomId('c_');
  const effectiveParentId = parseParentCommentIdFromId(commentId);
  const cleanText = effectiveParentId
    ? composeReplyStoredText(rawText, replyToUsername)
    : rawText.slice(0, 500);

  const nowMs = safeNowMs();
  const commentObj = {
    commentId,
    postId: post.postId,
    authorUid: myUid,
    authorUsername: cleanUser,
    authorDisplayName: cleanDisplay,
    authorAvatar: cleanAvatar,
    text: cleanText,
    mediaType: finalType,
    mediaBase64: cleanB64,
    mediaUrl: cleanUrl,
    createdAtMs: nowMs,
    parentCommentId: effectiveParentId
  };

  const colPath = postCollectionPath(post.ownerUid, post.isPrivatePost);
  const res = await execFs('PATCH', `${FS_BASE}/${colPath}/${encodeURIComponent(post.postId)}/comments/${encodeURIComponent(commentId)}`, idToken, {
    fields: {
      commentId: strVal(commentId),
      postId: strVal(post.postId),
      authorUid: strVal(myUid),
      authorUsername: strVal(cleanUser),
      authorDisplayName: strVal(cleanDisplay),
      authorAvatar: strVal(cleanAvatar),
      text: strVal(cleanText),
      mediaType: strVal(finalType),
      mediaBase64: strVal(cleanB64),
      mediaUrl: strVal(cleanUrl),
      createdAtMs: intVal(nowMs)
    }
  });
  if (!res.ok) throw new Error(formatFeedFsError(res.status, res.data, 'Yorum gönderilemedi'));
  await recordCommentCreated({ postId: post.postId, text: cleanText }).catch(() => {});
  trackFeature('post_comment', effectiveParentId ? `reply_${finalType}` : finalType);

  const mediaFallback = finalType === 'gif' ? '[GIF gönderdi]' : '[Fotoğraf gönderdi]';
  const cleanReplyTargetUid = String(replyToAuthorUid || '').trim();
  let notifiedReplyAuthor = false;
  if (effectiveParentId && UID_REGEX.test(cleanReplyTargetUid) && cleanReplyTargetUid !== myUid) {
    const replyPreview = rawText || mediaFallback;
    await sendNotificationBestEffort({
      targetUid: cleanReplyTargetUid,
      type: 'post_comment',
      profile: myProfile,
      postId: post.postId,
      postOwnerUid: post.ownerUid,
      previewText: `${COMMENT_REPLY_PREVIEW_PREFIX}${replyPreview}`.slice(0, 160)
    }).catch(() => {});
    notifiedReplyAuthor = true;
  }
  if (post.ownerUid !== myUid && (!notifiedReplyAuthor || post.ownerUid !== cleanReplyTargetUid)) {
    await sendNotificationBestEffort({
      targetUid: post.ownerUid,
      type: 'post_comment',
      profile: myProfile,
      postId: post.postId,
      postOwnerUid: post.ownerUid,
      previewText: (cleanText || mediaFallback).slice(0, 160)
    }).catch(() => {});
  }
  return commentObj;
}

export async function deletePostComment(post, commentId) {
  if (!POST_ID_REGEX.test(post?.postId || '') || !isSafeId(commentId, 80)) {
    throw new Error('Geçersiz yorum');
  }
  const auth = await ensureFirebaseAuth();
  if (!auth) throw new Error('Bağlantı kurulamadı');
  const colPath = postCollectionPath(post.ownerUid, post.isPrivatePost);
  const res = await execFs('DELETE', `${FS_BASE}/${colPath}/${encodeURIComponent(post.postId)}/comments/${encodeURIComponent(commentId)}`, auth.idToken);
  if (!res.ok && res.status !== 404) throw new Error(`Yorum silinemedi (${res.status})`);
  removeCachedCommentLike(post.postId, commentId);
}

export function buildValidatedCommentPin({
  pinId = 'current',
  postId,
  commentId,
  pinnedByUid,
  durationKey,
  pinnedAtMs,
  expiresAtMs
}) {
  const cleanPinId = String(pinId || 'current').trim() || 'current';
  const cleanPostId = String(postId || '').trim();
  const cleanCommentId = String(commentId || '').trim();
  const cleanUid = String(pinnedByUid || '').trim();
  const opt = getPinDurationOption(durationKey);
  const pMs = Math.trunc(Number(pinnedAtMs) || 0);
  const hasExp = expiresAtMs !== null && expiresAtMs !== undefined && expiresAtMs !== '';
  const eMs = hasExp ? Math.trunc(Number(expiresAtMs)) : -1;
  if (cleanPinId !== 'current' || !opt) return null;
  if (!POST_ID_REGEX.test(cleanPostId) || !COMMENT_ID_REGEX.test(cleanCommentId) || !UID_REGEX.test(cleanUid)) {
    return null;
  }
  if (!Number.isFinite(pMs) || pMs <= 0) return null;
  if (opt.key === 'permanent') {
    if (eMs !== 0) return null;
  } else {
    if (!Number.isFinite(eMs) || eMs <= pMs) return null;
  }
  return {
    pinId: 'current',
    postId: cleanPostId,
    commentId: cleanCommentId,
    pinnedByUid: cleanUid,
    durationKey: opt.key,
    pinnedAtMs: pMs,
    expiresAtMs: eMs
  };
}

export function parseCommentPinDoc(doc, fallbackPostId = '') {
  const f = doc?.fields;
  if (!f) return null;
  const idFromPath = String(doc?.name || '').split('/').pop() || '';
  const expField = f.expiresAtMs;
  const expiresAtMs = expField && 'integerValue' in expField ? Number(expField.integerValue) : -1;
  return buildValidatedCommentPin({
    pinId: fsStr(f, 'pinId') || idFromPath,
    postId: fsStr(f, 'postId') || fallbackPostId,
    commentId: fsStr(f, 'commentId'),
    pinnedByUid: fsStr(f, 'pinnedByUid'),
    durationKey: fsStr(f, 'durationKey'),
    pinnedAtMs: fsInt(f, 'pinnedAtMs'),
    expiresAtMs
  });
}

function commentPinToFields(pin) {
  return {
    pinId: strVal(pin.pinId),
    postId: strVal(pin.postId),
    commentId: strVal(pin.commentId),
    pinnedByUid: strVal(pin.pinnedByUid),
    durationKey: strVal(pin.durationKey),
    pinnedAtMs: intVal(pin.pinnedAtMs),
    expiresAtMs: intVal(pin.expiresAtMs)
  };
}

export async function fetchCommentPin(post) {
  if (!POST_ID_REGEX.test(post?.postId || '')) return null;
  const auth = await ensureFirebaseAuth();
  if (!auth) throw new Error('Bağlantı kurulamadı');
  const colPath = postCollectionPath(post.ownerUid, post.isPrivatePost);
  const res = await execFs('GET', `${FS_BASE}/${colPath}/${encodeURIComponent(post.postId)}/pins/current`, auth.idToken);
  if (res.status === 404) return null;
  if (!res.ok) throw new Error(formatFeedFsError(res.status, res.data, 'Sabitlenmiş yorum okunamadı'));
  return parseCommentPinDoc(res.data, post.postId);
}

export async function pinPostComment(post, commentId, durationKey, nowMs = safeNowMs()) {
  if (!POST_ID_REGEX.test(post?.postId || '') || !COMMENT_ID_REGEX.test(commentId || '')) {
    throw new Error('Geçersiz yorum kimliği');
  }
  const auth = await ensureFirebaseAuth();
  if (!auth) throw new Error('Bağlantı kurulamadı');
  if (post.ownerUid !== auth.uid) {
    throw new Error('Yalnızca gönderi sahibi yorum sabitleyebilir');
  }
  const cleanNow = Math.max(MIN_VALID_EPOCH_MS, Math.trunc(Number(nowMs) || safeNowMs()));
  const expiresAtMs = computePinExpiresAtMs(durationKey, cleanNow);
  const pin = buildValidatedCommentPin({
    pinId: 'current',
    postId: post.postId,
    commentId,
    pinnedByUid: auth.uid,
    durationKey,
    pinnedAtMs: cleanNow,
    expiresAtMs
  });
  if (!pin) throw new Error('Geçersiz sabitleme süresi');
  const colPath = postCollectionPath(post.ownerUid, post.isPrivatePost);
  const res = await execFs(
    'PATCH',
    `${FS_BASE}/${colPath}/${encodeURIComponent(post.postId)}/pins/current`,
    auth.idToken,
    { fields: commentPinToFields(pin) }
  );
  if (!res.ok) throw new Error(formatFeedFsError(res.status, res.data, 'Yorum sabitlenemedi'));
  trackFeature('comment_pin', pin.durationKey);
  return pin;
}

export async function unpinPostComment(post) {
  if (!POST_ID_REGEX.test(post?.postId || '')) {
    throw new Error('Geçersiz gönderi kimliği');
  }
  const auth = await ensureFirebaseAuth();
  if (!auth) throw new Error('Bağlantı kurulamadı');
  if (post.ownerUid !== auth.uid) {
    throw new Error('Yalnızca gönderi sahibi sabitlemeyi kaldırabilir');
  }
  const colPath = postCollectionPath(post.ownerUid, post.isPrivatePost);
  const res = await execFs(
    'DELETE',
    `${FS_BASE}/${colPath}/${encodeURIComponent(post.postId)}/pins/current`,
    auth.idToken
  );
  if (!res.ok && res.status !== 404) {
    throw new Error(formatFeedFsError(res.status, res.data, 'Sabitleme kaldırılamadı'));
  }
}

export async function sendNotificationBestEffort({
  targetUid,
  type,
  profile,
  postId = '',
  postOwnerUid = '',
  previewText = '',
  notifId: notifIdOverride = '',
  createOnly = false
}) {
  if (!UID_REGEX.test(targetUid)) return { ok: false, status: 0 };
  const auth = await ensureFirebaseAuth();
  if (!auth || auth.uid === targetUid) return { ok: false, status: 0 };
  const { uid: myUid, idToken } = auth;
  const { cleanUser, cleanDisplay, cleanAvatar } = cleanOwnerMeta(profile);
  const cleanOverride = String(notifIdOverride || '').trim();
  const notifId = /^[A-Za-z0-9_-]{8,64}$/.test(cleanOverride)
    ? cleanOverride
    : (type === 'follow_request' ? `fr_${myUid}` : randomId('n_'));
  const nowMs = safeNowMs();
  const qs = createOnly ? '?currentDocument.exists=false' : '';
  return execFs('PATCH', `${FS_BASE}/notifications/${encodeURIComponent(targetUid)}/items/${encodeURIComponent(notifId)}${qs}`, idToken, {
    fields: {
      notifId: strVal(notifId),
      targetUid: strVal(targetUid),
      type: strVal(type),
      fromUid: strVal(myUid),
      fromUsername: strVal(cleanUser),
      fromDisplayName: strVal(cleanDisplay),
      fromAvatar: strVal(cleanAvatar),
      postId: strVal(String(postId).slice(0, 48)),
      postOwnerUid: strVal(String(postOwnerUid).slice(0, 128)),
      previewText: strVal(String(previewText).slice(0, 160)),
      read: boolVal(false),
      createdAtMs: intVal(nowMs)
    }
  }).catch(() => ({ ok: false, status: 0 }));
}

export function hydrateNotificationsWithProfiles(notifs = [], profileByUid = new Map()) {
  return (notifs || []).map((n) => {
    if (!n || !n.fromUid) return n;
    const live = profileByUid instanceof Map ? profileByUid.get(n.fromUid) : profileByUid?.[n.fromUid];
    if (!live) return n;
    return {
      ...n,
      fromUsername: live.username || n.fromUsername || '',
      fromDisplayName: live.displayName || live.username || n.fromDisplayName || '',
      fromAvatar: live.avatarBase64 || n.fromAvatar || ''
    };
  });
}

export function resolveNotificationRoute(notif) {
  if (!notif) return { kind: 'none' };
  const fromUid = String(notif.fromUid || '').trim();
  const type = String(notif.type || '').trim();
  if (type === 'dm_message' || type === 'dm_request' || type === 'dm_post_reply' ||
    type === 'borrow_request' || type === 'borrow_accepted' || type === 'borrow_declined') {
    if (fromUid) return { kind: 'dm', uid: fromUid };
  }
  if ((type === 'post_like' || type === 'post_comment' || type === 'comment_like' || notif.postId) && notif.postId) {
    return {
      kind: 'post',
      postId: String(notif.postId),
      postOwnerUid: String(notif.postOwnerUid || notif.targetUid || '').trim(),
      fromUid
    };
  }
  if (fromUid) {
    return { kind: 'profile', uid: fromUid, isUsername: false };
  }
  return { kind: 'none' };
}

export async function fetchMyNotifications() {
  const auth = await ensureFirebaseAuth();
  if (!auth) return [];
  const { uid: myUid, idToken } = auth;
  const docs = await listCollectionPath(idToken, `notifications/${encodeURIComponent(myUid)}/items`);
  const parsed = docs.map((doc) => {
    const f = doc.fields;
    if (!f) return null;
    const notifId = fsStr(f, 'notifId') || (doc.name || '').split('/').pop() || '';
    const targetUid = fsStr(f, 'targetUid');
    const fromUid = fsStr(f, 'fromUid');
    if (!notifId || !targetUid || !fromUid) return null;
    return {
      notifId,
      targetUid,
      type: fsStr(f, 'type'),
      fromUid,
      fromUsername: fsStr(f, 'fromUsername'),
      fromDisplayName: fsStr(f, 'fromDisplayName'),
      fromAvatar: fsStr(f, 'fromAvatar'),
      postId: fsStr(f, 'postId'),
      postOwnerUid: fsStr(f, 'postOwnerUid'),
      previewText: fsStr(f, 'previewText'),
      read: fsBool(f, 'read', false),
      createdAtMs: fsInt(f, 'createdAtMs')
    };
  }).filter(Boolean).sort((a, b) => b.createdAtMs - a.createdAtMs);

  // Refresh live username/displayName/avatar for unique sender UIDs using lightweight cache
  const uniqueFromUids = [...new Set(parsed.map((n) => n.fromUid).filter((u) => UID_REGEX.test(u)))].slice(0, 40);
  if (!uniqueFromUids.length) return parsed;
  const liveByUid = new Map();
  for (let i = 0; i < uniqueFromUids.length; i += 6) {
    const batch = uniqueFromUids.slice(i, i + 6);
    const settled = await Promise.allSettled(
      batch.map((uid) => fetchPublicProfileHeaderCached(idToken, uid))
    );
    settled.forEach((res, idx) => {
      if (res.status === 'fulfilled' && res.value) {
        liveByUid.set(batch[idx], res.value);
      }
    });
  }
  return hydrateNotificationsWithProfiles(parsed, liveByUid);
}

export async function markNotificationRead(n) {
  if (!n || n.read) return;
  const auth = await ensureFirebaseAuth();
  if (!auth || auth.uid !== n.targetUid) return;
  await execFs(
    'PATCH',
    `${FS_BASE}/notifications/${encodeURIComponent(auth.uid)}/items/${encodeURIComponent(n.notifId)}?updateMask.fieldPaths=read`,
    auth.idToken,
    { fields: { read: boolVal(true) } }
  ).catch(() => {});
}

export async function markAllNotificationsRead(list) {
  for (const n of (list || []).filter((x) => !x.read).slice(0, 30)) {
    await markNotificationRead(n);
  }
}

// ==================== Local Saved Posts (Bookmarks, 0 Firestore writes) ====================

function sanitizeSavedPostRef(item) {
  if (!item || typeof item !== 'object') return null;
  const postId = String(item.postId || '').trim();
  if (!POST_ID_REGEX.test(postId)) return null;
  const ownerUid = String(item.ownerUid || '').trim().slice(0, 128);
  const isPrivate = Boolean(item.isPrivate);
  const savedAtMs = Math.max(0, Math.trunc(Number(item.savedAtMs) || 0));
  return { postId, ownerUid, isPrivate, savedAtMs };
}

export function loadSavedPostRefs() {
  try {
    const raw = localStorage.getItem(SAVED_POSTS_STORAGE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    const seen = new Set();
    const out = [];
    for (const row of parsed) {
      const clean = sanitizeSavedPostRef(row);
      if (!clean || seen.has(clean.postId)) continue;
      seen.add(clean.postId);
      out.push(clean);
    }
    return out.sort((a, b) => b.savedAtMs - a.savedAtMs);
  } catch {
    return [];
  }
}

export function saveSavedPostRefs(refs) {
  try {
    const seen = new Set();
    const cleanList = [];
    for (const row of (Array.isArray(refs) ? refs : [])) {
      const clean = sanitizeSavedPostRef(row);
      if (!clean || seen.has(clean.postId)) continue;
      seen.add(clean.postId);
      cleanList.push(clean);
    }
    cleanList.sort((a, b) => b.savedAtMs - a.savedAtMs);
    localStorage.setItem(SAVED_POSTS_STORAGE_KEY, JSON.stringify(cleanList));
    return cleanList;
  } catch {
    return [];
  }
}

export function isPostSaved(postId) {
  if (!postId) return false;
  return loadSavedPostRefs().some((r) => r.postId === postId);
}

export function toggleSavedPost(post) {
  if (!post?.postId || !POST_ID_REGEX.test(post.postId)) return false;
  const current = loadSavedPostRefs();
  const exists = current.some((r) => r.postId === post.postId);
  if (exists) {
    saveSavedPostRefs(current.filter((r) => r.postId !== post.postId));
    return false;
  }
  const next = [
    {
      postId: post.postId,
      ownerUid: String(post.ownerUid || ''),
      isPrivate: Boolean(post.isPrivatePost),
      savedAtMs: Date.now()
    },
    ...current
  ];
  saveSavedPostRefs(next);
  return true;
}

export function removeSavedPostRef(postId) {
  if (!postId) return loadSavedPostRefs();
  return saveSavedPostRefs(loadSavedPostRefs().filter((r) => r.postId !== postId));
}

export async function fetchSavedPostsFresh(cachedPosts = []) {
  const refs = loadSavedPostRefs();
  if (!refs.length) return [];
  const cacheMap = new Map((cachedPosts || []).map((p) => [p.postId, p]));
  const staleIds = new Set();
  const resolved = new Map();

  await Promise.all(
    refs.map(async (ref) => {
      try {
        const live = await fetchSinglePost(ref.postId, ref.ownerUid);
        if (live) {
          resolved.set(ref.postId, live);
        } else {
          staleIds.add(ref.postId);
        }
      } catch {
        const cached = cacheMap.get(ref.postId);
        if (cached) resolved.set(ref.postId, cached);
      }
    })
  );

  if (staleIds.size > 0) {
    saveSavedPostRefs(refs.filter((r) => !staleIds.has(r.postId)));
  }

  return refs
    .slice()
    .sort((a, b) => b.savedAtMs - a.savedAtMs)
    .map((r) => resolved.get(r.postId))
    .filter(Boolean);
}
