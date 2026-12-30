// Borrow Request Service over Firestore REST API (1:1 Android & Web parity)
// Exact 17-field `borrow_requests/{reqId}` schema matching live Firestore Security Rules.

import { ensureFirebaseAuth, trackFeature } from './analytics.js';
import { localizedText } from './constants.js';
import { sendBorrowDmMessage } from './dm-service.js';
import { isSafeImageDataUrl } from './security.js';
import {
  compressGarmentPhotoForCloud,
  isValidUsername,
  loadLocalProfile,
  normalizeUsername
} from './social.js';
import { sendNotificationBestEffort } from './social-feed.js';
import { assertTextAllowed } from './content-moderation.js';
import {
  assertNotBannedOrMuted,
  checkBorrowRateLimit,
  recordBorrowCreated,
  recordBorrowDeclinedOrCancelled
} from './safety-guard.js';

const FS_BASE = 'https://firestore.googleapis.com/v1/projects/dolabim-stats/databases/(default)/documents';
const MIN_VALID_EPOCH_MS = 1700000000001;
const MAX_VALID_EPOCH_MS = 4102444800000;

export const BORROW_STATUS = {
  PENDING: 'pending',
  ACCEPTED: 'accepted',
  DECLINED: 'declined',
  CANCELLED: 'cancelled',
  RETURNED: 'returned'
};

export const VALID_BORROW_STATUSES = new Set(Object.values(BORROW_STATUS));

export const BORROW_DURATION_PRESETS = [
  { key: 'flexible', value: '', labelTr: 'Fark Etmez', labelEn: 'Flexible' },
  { key: '1_2_days', value: '1–2 Gün', labelTr: '1–2 Gün', labelEn: '1–2 Days' },
  { key: 'weekend', value: 'Hafta Sonu', labelTr: 'Hafta Sonu', labelEn: 'Weekend' },
  { key: '1_week', value: '1 Hafta', labelTr: '1 Hafta', labelEn: '1 Week' }
];

export const BORROW_REQ_ID_REGEX = /^[A-Za-z0-9_-]{8,48}$/;
const UID_REGEX = /^[A-Za-z0-9_-]{1,128}$/;
const QUOTED_ITEM_NAME_REGEX = /^"([^"]{1,120})"/;

export const BORROW_EXACT_FIELDS = [
  'reqId',
  'requesterUid',
  'requesterUsername',
  'requesterDisplayName',
  'requesterAvatar',
  'ownerUid',
  'ownerUsername',
  'ownerDisplayName',
  'itemId',
  'itemName',
  'itemThumb',
  'durationLabel',
  'note',
  'status',
  'createdAtMs',
  'respondedAtMs',
  'updatedAtMs'
];

const liveCache = new Map();
const inFlightLocks = new Set();

function safeNowMs() {
  const n = Date.now();
  return Math.max(MIN_VALID_EPOCH_MS, Math.min(MAX_VALID_EPOCH_MS - 5000, n));
}

function encPath(path) {
  return String(path || '').split('/').map((s) => encodeURIComponent(s)).join('/');
}

const fsStr = (v) => ({ stringValue: String(v ?? '') });
const fsInt = (v) => ({ integerValue: String(Math.max(0, Math.trunc(Number(v) || 0))) });
const sVal = (f, k) => String(f?.[k]?.stringValue || '');
const nVal = (f, k) => Number(f?.[k]?.integerValue || 0);

async function fsReq(method, url, token, body = null) {
  const opts = {
    method,
    headers: {
      Authorization: `Bearer ${token}`,
      'Content-Type': 'application/json; charset=UTF-8'
    }
  };
  if (body != null) opts.body = JSON.stringify(body);
  const resp = await fetch(url, opts);
  const text = await resp.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch {}
  return { ok: resp.ok, status: resp.status, text, json };
}

async function queryBySingleField(token, collectionId, fieldName, value, limit = 60) {
  const res = await fsReq('POST', `${FS_BASE}:runQuery`, token, {
    structuredQuery: {
      from: [{ collectionId }],
      where: {
        fieldFilter: {
          field: { fieldPath: fieldName },
          op: 'EQUAL',
          value: fsStr(value)
        }
      },
      limit
    }
  });
  if (!res.ok || !Array.isArray(res.json)) return [];
  return res.json.map((r) => r.document).filter(Boolean);
}

function emitBorrowUpdated(req) {
  if (!req?.reqId) return;
  liveCache.set(req.reqId, req);
  try {
    window.dispatchEvent(new CustomEvent('dolabim-borrow-updated', { detail: { request: req } }));
  } catch {}
}

export function getCachedBorrowRequest(reqId) {
  return liveCache.get(String(reqId || '').trim()) || null;
}

export function clearBorrowRequestCache() {
  liveCache.clear();
  inFlightLocks.clear();
}

export function isValidBorrowReqId(raw) {
  return BORROW_REQ_ID_REGEX.test(String(raw || '').trim());
}

export function generateBorrowReqId(nowMs = safeNowMs(), randHex = '') {
  let suffix = String(randHex || '').replace(/[^A-Za-z0-9_-]/g, '').slice(0, 10);
  if (!suffix) {
    const bytes = new Uint8Array(4);
    if (globalThis.crypto?.getRandomValues) {
      globalThis.crypto.getRandomValues(bytes);
    } else {
      for (let i = 0; i < 4; i++) bytes[i] = Math.floor(Math.random() * 256);
    }
    suffix = Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
  }
  return `brw_${Math.trunc(Number(nowMs) || safeNowMs())}_${suffix}`.slice(0, 48);
}

// ==================== Pure Business Rules (1:1 Android) ====================

export function isMutualFriend({
  viewerUid = '',
  ownerUid = '',
  myFollowStatus = null,
  ownerFollowsMeStatus = null,
  isBlockedByMe = false,
  hasBlockedMe = false
} = {}) {
  const v = String(viewerUid || '').trim();
  const o = String(ownerUid || '').trim();
  if (!v || !o || v === o) return false;
  if (isBlockedByMe || hasBlockedMe) return false;
  return myFollowStatus === 'accepted' && ownerFollowsMeStatus === 'accepted';
}

export function evaluateBorrowEligibility({
  viewerUid = '',
  ownerUid = '',
  itemSection = '',
  myFollowStatus = null,
  ownerFollowsMeStatus = null,
  isBlockedByMe = false,
  hasBlockedMe = false,
  activeRequest = null
} = {}) {
  const v = String(viewerUid || '').trim();
  const o = String(ownerUid || '').trim();
  if (!v || !o || v === o) return { state: 'hidden_self' };
  if (isBlockedByMe || hasBlockedMe) return { state: 'hidden_blocked' };
  if (String(itemSection || '').trim().toLowerCase() === 'wishlist') return { state: 'wishlist_item' };
  if (!isMutualFriend({ viewerUid: v, ownerUid: o, myFollowStatus, ownerFollowsMeStatus, isBlockedByMe, hasBlockedMe })) {
    return {
      state: 'not_mutual_friend',
      myFollowStatus: myFollowStatus || null,
      ownerFollowsMeStatus: ownerFollowsMeStatus || null
    };
  }
  if (activeRequest?.status === BORROW_STATUS.ACCEPTED) {
    return { state: 'active_accepted', request: activeRequest };
  }
  if (activeRequest?.status === BORROW_STATUS.PENDING) {
    return { state: 'active_pending', request: activeRequest };
  }
  return { state: 'can_request' };
}

export function canTransitionBorrowStatus(fromStatus, toStatus, actorUid, requesterUid, ownerUid) {
  const actor = String(actorUid || '').trim();
  if (!actor) return false;
  if (!VALID_BORROW_STATUSES.has(fromStatus) || !VALID_BORROW_STATUSES.has(toStatus)) return false;
  if (fromStatus === BORROW_STATUS.PENDING) {
    if (toStatus === BORROW_STATUS.ACCEPTED || toStatus === BORROW_STATUS.DECLINED) {
      return actor === String(ownerUid || '').trim();
    }
    if (toStatus === BORROW_STATUS.CANCELLED) {
      return actor === String(requesterUid || '').trim();
    }
    return false;
  }
  if (fromStatus === BORROW_STATUS.ACCEPTED) {
    return toStatus === BORROW_STATUS.RETURNED && actor === String(ownerUid || '').trim();
  }
  return false;
}

export function borrowRequestToFields(req) {
  const cleanAvatar = isSafeImageDataUrl(String(req.requesterAvatar || ''), 40000) ? String(req.requesterAvatar) : '';
  const cleanThumb = isSafeImageDataUrl(String(req.itemThumb || ''), 140000) ? String(req.itemThumb) : '';
  const cleanStatus = VALID_BORROW_STATUSES.has(req.status) ? req.status : BORROW_STATUS.PENDING;
  const createdAtMs = Math.max(0, Math.trunc(Number(req.createdAtMs) || 0));
  const respondedAtMs = Math.max(0, Math.trunc(Number(req.respondedAtMs) || 0));
  const updatedAtMs = Math.max(createdAtMs, Math.trunc(Number(req.updatedAtMs) || createdAtMs));
  return {
    reqId: fsStr(String(req.reqId || '').trim().slice(0, 48)),
    requesterUid: fsStr(String(req.requesterUid || '').trim().slice(0, 128)),
    requesterUsername: fsStr(normalizeUsername(req.requesterUsername || '').slice(0, 24)),
    requesterDisplayName: fsStr(String(req.requesterDisplayName || '').trim().slice(0, 50)),
    requesterAvatar: fsStr(cleanAvatar),
    ownerUid: fsStr(String(req.ownerUid || '').trim().slice(0, 128)),
    ownerUsername: fsStr(normalizeUsername(req.ownerUsername || '').slice(0, 24)),
    ownerDisplayName: fsStr(String(req.ownerDisplayName || '').trim().slice(0, 50)),
    itemId: fsStr(String(req.itemId || '').trim().slice(0, 80)),
    itemName: fsStr((String(req.itemName || '').trim() || 'Parça').slice(0, 120)),
    itemThumb: fsStr(cleanThumb),
    durationLabel: fsStr(String(req.durationLabel || '').trim().slice(0, 40)),
    note: fsStr(String(req.note || '').trim().slice(0, 140)),
    status: fsStr(cleanStatus),
    createdAtMs: fsInt(createdAtMs),
    respondedAtMs: fsInt(respondedAtMs),
    updatedAtMs: fsInt(updatedAtMs)
  };
}

export function parseBorrowRequestDoc(doc) {
  const f = doc?.fields;
  if (!f) return null;
  const idFromPath = String(doc?.name || '').split('/').pop() || '';
  const reqId = (sVal(f, 'reqId') || idFromPath).trim();
  const requesterUid = sVal(f, 'requesterUid').trim();
  const ownerUid = sVal(f, 'ownerUid').trim();
  const itemId = sVal(f, 'itemId').trim();
  const itemName = sVal(f, 'itemName').trim();
  if (!isValidBorrowReqId(reqId) || !requesterUid || !ownerUid || !itemId || !itemName) return null;
  const rawStatus = sVal(f, 'status').trim();
  const status = VALID_BORROW_STATUSES.has(rawStatus) ? rawStatus : BORROW_STATUS.PENDING;
  return {
    reqId,
    requesterUid,
    requesterUsername: sVal(f, 'requesterUsername').trim(),
    requesterDisplayName: sVal(f, 'requesterDisplayName').trim(),
    requesterAvatar: sVal(f, 'requesterAvatar'),
    ownerUid,
    ownerUsername: sVal(f, 'ownerUsername').trim(),
    ownerDisplayName: sVal(f, 'ownerDisplayName').trim(),
    itemId: itemId.slice(0, 80),
    itemName: itemName.slice(0, 120),
    itemThumb: sVal(f, 'itemThumb'),
    durationLabel: sVal(f, 'durationLabel').trim().slice(0, 40),
    note: sVal(f, 'note').trim().slice(0, 140),
    status,
    createdAtMs: Math.max(0, nVal(f, 'createdAtMs')),
    respondedAtMs: Math.max(0, nVal(f, 'respondedAtMs')),
    updatedAtMs: Math.max(0, nVal(f, 'updatedAtMs'))
  };
}

// ==================== Formatting & Payload Helpers (TR/EN 1:1) ====================

export function formatBorrowDurationLabel(raw, lang = 'TR') {
  const clean = String(raw || '').trim();
  if (!clean) return '';
  const low = clean.toLowerCase();
  if (low === '1–2 gün' || low === '1-2 gün' || low === '1–2 days' || low === '1-2 days') {
    return localizedText(lang, '1–2 Gün', '1–2 Days');
  }
  if (low === 'hafta sonu' || low === 'weekend') {
    return localizedText(lang, 'Hafta Sonu', 'Weekend');
  }
  if (low === '1 hafta' || low === '1 week') {
    return localizedText(lang, '1 Hafta', '1 Week');
  }
  if (low === 'fark etmez' || low === 'flexible') return '';
  return clean.slice(0, 40);
}

export function formatShowcaseSectionBadge(section, lang = 'TR') {
  switch (String(section || '').trim().toLowerCase()) {
    case 'favorites': return localizedText(lang, 'Favori', 'Favorite');
    case 'selected': return localizedText(lang, 'Seçili', 'Selected');
    case 'wishlist': return localizedText(lang, 'İstek Listesi', 'Wishlist');
    default: return localizedText(lang, 'Dolabından', 'From Closet');
  }
}

export function formatBorrowStatusLabel(status, ownerPerspective = false, lang = 'TR') {
  switch (status) {
    case BORROW_STATUS.PENDING: return localizedText(lang, 'Yanıt Bekleniyor', 'Awaiting Response');
    case BORROW_STATUS.ACCEPTED: return ownerPerspective
      ? localizedText(lang, 'Onayladın', 'Approved')
      : localizedText(lang, 'Onaylandı', 'Approved');
    case BORROW_STATUS.DECLINED: return ownerPerspective
      ? localizedText(lang, 'Reddettin', 'Declined')
      : localizedText(lang, 'Reddedildi', 'Declined');
    case BORROW_STATUS.CANCELLED: return localizedText(lang, 'İptal Edildi', 'Cancelled');
    case BORROW_STATUS.RETURNED: return localizedText(lang, 'İade Edildi', 'Returned');
    default: return '';
  }
}

export function buildBorrowNotificationPayload(type, req) {
  const safeName = (String(req.itemName || '').trim() || 'Parça').slice(0, 96);
  let preview = `"${safeName}" ödünç isteği güncellendi.`;
  if (type === 'borrow_request') preview = `"${safeName}" parçasını ödünç almak istiyor.`;
  else if (type === 'borrow_accepted') preview = `"${safeName}" için ödünç alma isteğini onayladı.`;
  else if (type === 'borrow_declined') preview = `"${safeName}" için ödünç alma isteğini reddetti.`;
  return {
    type,
    postId: String(req.reqId || '').slice(0, 48),
    postOwnerUid: String(req.ownerUid || '').slice(0, 128),
    previewText: preview.slice(0, 160)
  };
}

export function extractBorrowItemNameFromPreview(previewText = '') {
  const clean = String(previewText || '').trim();
  if (!clean) return '';
  const m = QUOTED_ITEM_NAME_REGEX.exec(clean);
  if (m && m[1]) return m[1].trim();
  return clean.slice(0, 80);
}

export function formatBorrowOsNotification(type, actor, previewText = '', lang = 'TR') {
  const isTr = lang !== 'EN';
  const safeActor = String(actor || '').trim() || (isTr ? 'Bir arkadaşın' : 'A friend');
  const itemName = extractBorrowItemNameFromPreview(previewText) || (isTr ? 'parça' : 'piece');
  if (type === 'borrow_request') {
    return isTr
      ? { title: 'Yeni Ödünç İsteği', body: `${safeActor}, "${itemName}" parçasını ödünç almak istiyor. Onaylıyor musun?` }
      : { title: 'New Borrow Request', body: `${safeActor} wants to borrow "${itemName}". Approve or decline?` };
  }
  if (type === 'borrow_accepted') {
    return isTr
      ? { title: 'Ödünç İsteğin Onaylandı', body: `${safeActor}, "${itemName}" için ödünç alma isteğini onayladı!` }
      : { title: 'Borrow Request Approved', body: `${safeActor} approved your borrow request for "${itemName}"!` };
  }
  if (type === 'borrow_declined') {
    return isTr
      ? { title: 'Ödünç İsteğin Reddedildi', body: `${safeActor}, "${itemName}" için ödünç alma isteğini şu an için reddetti.` }
      : { title: 'Borrow Request Declined', body: `${safeActor} declined your borrow request for "${itemName}" for now.` };
  }
  return { title: isTr ? 'Ödünç İsteği' : 'Borrow Request', body: `${safeActor}: ${previewText}` };
}

export function formatBorrowNotificationCardMessage(type, actor, itemName, lang = 'TR') {
  const safeActor = String(actor || '').trim() || localizedText(lang, 'Kullanıcı', 'User');
  const safeItem = String(itemName || '').trim() || localizedText(lang, 'parça', 'piece');
  if (type === 'borrow_request') {
    return localizedText(
      lang,
      `${safeActor}, "${safeItem}" parçasını ödünç almak istiyor.`,
      `${safeActor} wants to borrow "${safeItem}".`
    );
  }
  if (type === 'borrow_accepted') {
    return localizedText(
      lang,
      `${safeActor}, "${safeItem}" için ödünç alma isteğini onayladı!`,
      `${safeActor} approved your borrow request for "${safeItem}"!`
    );
  }
  if (type === 'borrow_declined') {
    return localizedText(
      lang,
      `${safeActor}, "${safeItem}" için ödünç alma isteğini şu an için reddetti.`,
      `${safeActor} declined your borrow request for "${safeItem}" for now.`
    );
  }
  return localizedText(lang, `${safeActor} ödünç isteği güncellendi.`, `${safeActor} updated a borrow request.`);
}

export function buildBorrowRequestDmPayload(req) {
  const safeName = (String(req.itemName || '').trim() || 'Parça').slice(0, 120);
  const safeDur = String(req.durationLabel || '').trim().slice(0, 40);
  const caption = safeDur ? `${safeName} · ${safeDur}` : safeName;
  const note = String(req.note || '').trim();
  const bodyText = note || `"${safeName}" parçasını ödünç almak istiyor.`;
  return {
    msgType: 'borrow_request',
    sharedPostId: String(req.reqId || '').slice(0, 48),
    sharedPostOwnerUid: String(req.ownerUid || '').slice(0, 128),
    sharedPostOwnerUsername: normalizeUsername(req.ownerUsername || '').slice(0, 24),
    sharedPostCaption: caption.slice(0, 220),
    sharedPostThumb: String(req.itemThumb || '').slice(0, 140000),
    text: bodyText.slice(0, 1000),
    lastMessageText: `Ödünç isteği: ${safeName}`.slice(0, 200)
  };
}

export function buildBorrowResponseDmPayload(req, accepted) {
  const safeName = (String(req.itemName || '').trim() || 'Parça').slice(0, 120);
  const prefix = accepted ? 'accepted' : 'declined';
  return {
    msgType: 'borrow_response',
    sharedPostId: String(req.reqId || '').slice(0, 48),
    sharedPostOwnerUid: String(req.ownerUid || '').slice(0, 128),
    sharedPostOwnerUsername: normalizeUsername(req.ownerUsername || '').slice(0, 24),
    sharedPostCaption: `${prefix}|${safeName}`.slice(0, 220),
    sharedPostThumb: String(req.itemThumb || '').slice(0, 140000),
    text: (accepted
      ? `"${safeName}" için ödünç alma isteğini onayladı.`
      : `"${safeName}" için ödünç alma isteğini reddetti.`).slice(0, 1000),
    lastMessageText: (accepted
      ? `Ödünç isteğini onayladı: ${safeName}`
      : `Ödünç isteğini reddetti: ${safeName}`).slice(0, 200)
  };
}

export function parseBorrowResponseCaption(caption = '') {
  const raw = String(caption || '').trim();
  if (raw.startsWith('accepted|')) return { accepted: true, itemName: raw.slice(9).trim() };
  if (raw.startsWith('declined|')) return { accepted: false, itemName: raw.slice(9).trim() };
  return { accepted: false, itemName: raw };
}

export function parseBorrowRequestCaption(caption = '') {
  const raw = String(caption || '').trim();
  const idx = raw.indexOf(' · ');
  if (idx < 0) return { itemName: raw, durationLabel: '' };
  return { itemName: raw.slice(0, idx).trim(), durationLabel: raw.slice(idx + 3).trim() };
}

export function formatBorrowConfirmPrompt(ownerUsername, itemName, lang = 'TR') {
  const handle = String(ownerUsername || '').trim().replace(/^@/, '');
  const cleanName = String(itemName || '').trim();
  return localizedText(
    lang,
    `@${handle} adlı arkadaşına "${cleanName}" için ödünç alma isteği göndermek istediğine emin misin?`,
    `Are you sure you want to send a borrow request to @${handle} for "${cleanName}"?`
  );
}

export function formatBorrowSentToast(ownerUsername, lang = 'TR') {
  const handle = String(ownerUsername || '').trim().replace(/^@/, '');
  return localizedText(
    lang,
    `Ödünç isteğin @${handle} adlı arkadaşına gönderildi.`,
    `Your borrow request was sent to @${handle}.`
  );
}

// ==================== Firestore REST Operations ====================

async function fetchFollowStatusRaw(token, followerUid, targetUid) {
  const res = await fsReq('GET', `${FS_BASE}/${encPath(`follows/${followerUid}_${targetUid}`)}`, token);
  if (!res.ok || !res.json?.fields) return null;
  return sVal(res.json.fields, 'status') || null;
}

async function isPairBlockedRaw(token, uidA, uidB) {
  const [a, b] = await Promise.all([
    fsReq('GET', `${FS_BASE}/${encPath(`blocks/${uidA}_${uidB}`)}`, token),
    fsReq('GET', `${FS_BASE}/${encPath(`blocks/${uidB}_${uidA}`)}`, token)
  ]);
  return Boolean(a.ok || b.ok);
}

export async function fetchBorrowRequest(reqId) {
  const cleanId = String(reqId || '').trim();
  if (!isValidBorrowReqId(cleanId)) return null;
  const auth = await ensureFirebaseAuth().catch(() => null);
  if (!auth?.idToken) return null;
  const res = await fsReq('GET', `${FS_BASE}/${encPath(`borrow_requests/${cleanId}`)}`, auth.idToken);
  if (!res.ok || !res.json) return null;
  const parsed = parseBorrowRequestDoc(res.json);
  if (parsed) liveCache.set(parsed.reqId, parsed);
  return parsed;
}

export async function fetchBorrowRequestsByIds(reqIds = []) {
  const unique = [...new Set((reqIds || []).map((x) => String(x || '').trim()).filter(isValidBorrowReqId))].slice(0, 30);
  const out = new Map();
  if (!unique.length) return out;
  const auth = await ensureFirebaseAuth().catch(() => null);
  if (!auth?.idToken) return out;
  for (let i = 0; i < unique.length; i += 6) {
    const batch = unique.slice(i, i + 6);
    const settled = await Promise.allSettled(
      batch.map((rid) => fsReq('GET', `${FS_BASE}/${encPath(`borrow_requests/${rid}`)}`, auth.idToken))
    );
    settled.forEach((r) => {
      if (r.status === 'fulfilled' && r.value?.ok && r.value?.json) {
        const parsed = parseBorrowRequestDoc(r.value.json);
        if (parsed) {
          liveCache.set(parsed.reqId, parsed);
          out.set(parsed.reqId, parsed);
        }
      }
    });
  }
  return out;
}

export async function fetchActiveBorrowRequestForItem(ownerUid, itemId) {
  const cleanOwner = String(ownerUid || '').trim();
  const cleanItem = String(itemId || '').trim();
  if (!UID_REGEX.test(cleanOwner) || !cleanItem) return null;
  const auth = await ensureFirebaseAuth().catch(() => null);
  if (!auth?.uid || !auth?.idToken) return null;
  const docs = await queryBySingleField(auth.idToken, 'borrow_requests', 'requesterUid', auth.uid, 60);
  const parsed = docs.map(parseBorrowRequestDoc).filter(Boolean);
  parsed.forEach((p) => liveCache.set(p.reqId, p));
  const matches = parsed
    .filter((r) => r.ownerUid === cleanOwner && r.itemId === cleanItem && (r.status === BORROW_STATUS.PENDING || r.status === BORROW_STATUS.ACCEPTED))
    .sort((a, b) => (b.updatedAtMs || 0) - (a.updatedAtMs || 0));
  return matches.find((r) => r.status === BORROW_STATUS.ACCEPTED) || matches[0] || null;
}

export async function sendBorrowRequest({
  myProfile = loadLocalProfile(),
  ownerHeader,
  item,
  durationLabel = '',
  note = ''
}) {
  if (!isValidUsername(myProfile?.username)) {
    const err = new Error('USERNAME_REQUIRED:Ödünç isteği göndermek için önce kullanıcı adı oluşturmalısın.');
    err.code = 'USERNAME_REQUIRED';
    throw err;
  }
  await assertNotBannedOrMuted({ action: 'borrow' });
  if (String(note || '').trim()) {
    assertTextAllowed(String(note || '').trim().slice(0, 140), { field: 'borrow_note' });
  }
  await checkBorrowRateLimit({ ownerUid: String(ownerHeader?.uid || '').trim(), itemId: String(item?.itemId || '').trim() });
  const auth = await ensureFirebaseAuth();
  if (!auth?.uid || !auth?.idToken) throw new Error('Sunucuya bağlanılamadı');
  const myUid = auth.uid;
  const token = auth.idToken;
  const ownerUid = String(ownerHeader?.uid || '').trim();
  if (!ownerUid || ownerUid === myUid) throw new Error('Kendi parçan için ödünç isteği gönderemezsin.');
  if (String(item?.section || '').toLowerCase() === 'wishlist') {
    throw new Error('İstek listesindeki parçalar için ödünç isteği gönderilemez.');
  }

  const lockKey = `send:${myUid}:${ownerUid}:${item.itemId}`;
  if (inFlightLocks.has(lockKey)) throw new Error('İstek gönderiliyor, lütfen bekle.');
  inFlightLocks.add(lockKey);

  try {
    const [blocked, myRel, theirRel] = await Promise.all([
      isPairBlockedRaw(token, myUid, ownerUid),
      fetchFollowStatusRaw(token, myUid, ownerUid),
      fetchFollowStatusRaw(token, ownerUid, myUid)
    ]);
    if (blocked) throw new Error('Bu kullanıcıya ödünç isteği gönderilemez.');
    if (!isMutualFriend({ viewerUid: myUid, ownerUid, myFollowStatus: myRel, ownerFollowsMeStatus: theirRel })) {
      throw new Error('Ödünç isteği gönderebilmek için karşılıklı arkadaş olmalısınız.');
    }

    const existingDocs = await queryBySingleField(token, 'borrow_requests', 'requesterUid', myUid, 60);
    const activeExisting = existingDocs.map(parseBorrowRequestDoc).filter(Boolean).find((r) =>
      r.ownerUid === ownerUid &&
      r.itemId === item.itemId &&
      (r.status === BORROW_STATUS.PENDING || r.status === BORROW_STATUS.ACCEPTED)
    );
    if (activeExisting) {
      emitBorrowUpdated(activeExisting);
      throw new Error(
        activeExisting.status === BORROW_STATUS.ACCEPTED
          ? 'Bu parça için zaten onaylanmış bir ödünç kaydın var.'
          : 'Bu parça için zaten bekleyen bir ödünç isteğin var.'
      );
    }

    const nowMs = safeNowMs();
    const reqId = generateBorrowReqId(nowMs);
    const cleanUser = normalizeUsername(myProfile.username).slice(0, 24);
    const cleanDisplay = String(myProfile.displayName || '').trim().slice(0, 50) || cleanUser;
    const rawAv = String(myProfile.avatarThumbBase64 || myProfile.avatarBase64 || '');
    const cleanAvatar = isSafeImageDataUrl(rawAv, 40000) ? rawAv : '';
    const rawPhoto = String(item.photoBase64 || '');
    let cleanThumb = '';
    if (rawPhoto.startsWith('data:image/')) {
      cleanThumb = rawPhoto.length <= 136000 && isSafeImageDataUrl(rawPhoto, 136000)
        ? rawPhoto
        : ((await compressGarmentPhotoForCloud(rawPhoto, 600, 136000).catch(() => '')) || '');
    }

    const request = {
      reqId,
      requesterUid: myUid,
      requesterUsername: cleanUser,
      requesterDisplayName: cleanDisplay,
      requesterAvatar: cleanAvatar,
      ownerUid,
      ownerUsername: normalizeUsername(ownerHeader.username || '').slice(0, 24),
      ownerDisplayName: (String(ownerHeader.displayName || '').trim() || normalizeUsername(ownerHeader.username || '')).slice(0, 50),
      itemId: String(item.itemId || '').trim().slice(0, 80),
      itemName: (String(item.name || '').trim() || 'Parça').slice(0, 120),
      itemThumb: cleanThumb,
      durationLabel: String(durationLabel || '').trim().slice(0, 40),
      note: String(note || '').trim().slice(0, 140),
      status: BORROW_STATUS.PENDING,
      createdAtMs: nowMs,
      respondedAtMs: 0,
      updatedAtMs: nowMs
    };

    const createRes = await fsReq(
      'PATCH',
      `${FS_BASE}/${encPath(`borrow_requests/${reqId}`)}?currentDocument.exists=false`,
      token,
      { fields: borrowRequestToFields(request) }
    );
    if (!createRes.ok) {
      throw new Error(`Ödünç isteği oluşturulamadı (${createRes.status})`);
    }
    await recordBorrowCreated().catch(() => {});
    emitBorrowUpdated(request);

    const notifPayload = buildBorrowNotificationPayload('borrow_request', request);
    await sendNotificationBestEffort({
      targetUid: ownerUid,
      type: notifPayload.type,
      profile: myProfile,
      postId: notifPayload.postId,
      postOwnerUid: notifPayload.postOwnerUid,
      previewText: notifPayload.previewText
    }).catch(() => {});

    const dmPayload = buildBorrowRequestDmPayload(request);
    await sendBorrowDmMessage({
      partnerUid: ownerUid,
      myProfile,
      payload: dmPayload
    }).catch(() => {});

    trackFeature('borrow_request_send');
    return request;
  } finally {
    inFlightLocks.delete(lockKey);
  }
}

export async function respondToBorrowRequest(reqId, accept, myProfile = loadLocalProfile()) {
  const cleanId = String(reqId || '').trim();
  if (!isValidBorrowReqId(cleanId)) throw new Error('Geçersiz ödünç isteği kimliği');
  const lockKey = `resp:${cleanId}`;
  if (inFlightLocks.has(lockKey)) throw new Error('İşlem zaten devam ediyor.');
  inFlightLocks.add(lockKey);

  try {
    const auth = await ensureFirebaseAuth();
    if (!auth?.uid || !auth?.idToken) throw new Error('Sunucuya bağlanılamadı');
    const myUid = auth.uid;
    const token = auth.idToken;

    const getRes = await fsReq('GET', `${FS_BASE}/${encPath(`borrow_requests/${cleanId}`)}`, token);
    if (!getRes.ok || !getRes.json) throw new Error('Ödünç isteği bulunamadı.');
    const current = parseBorrowRequestDoc(getRes.json);
    if (!current) throw new Error('Ödünç isteği okunamadı.');

    const targetStatus = accept ? BORROW_STATUS.ACCEPTED : BORROW_STATUS.DECLINED;
    if (!canTransitionBorrowStatus(current.status, targetStatus, myUid, current.requesterUid, current.ownerUid)) {
      emitBorrowUpdated(current);
      throw new Error(
        current.status !== BORROW_STATUS.PENDING
          ? 'Bu ödünç isteği zaten yanıtlanmış veya iptal edilmiş.'
          : 'Bu isteği yalnızca parça sahibi yanıtlayabilir.'
      );
    }

    const nowMs = Math.max(safeNowMs(), current.createdAtMs);
    const updated = {
      ...current,
      status: targetStatus,
      respondedAtMs: nowMs,
      updatedAtMs: nowMs
    };

    const patchRes = await fsReq(
      'PATCH',
      `${FS_BASE}/${encPath(`borrow_requests/${cleanId}`)}`,
      token,
      { fields: borrowRequestToFields(updated) }
    );
    if (!patchRes.ok) throw new Error(`Ödünç isteği güncellenemedi (${patchRes.status})`);
    if (!accept) {
      recordBorrowDeclinedOrCancelled(updated.ownerUid, updated.itemId);
    }
    emitBorrowUpdated(updated);

    const notifType = accept ? 'borrow_accepted' : 'borrow_declined';
    const notifPayload = buildBorrowNotificationPayload(notifType, updated);
    await sendNotificationBestEffort({
      targetUid: updated.requesterUid,
      type: notifPayload.type,
      profile: myProfile,
      postId: notifPayload.postId,
      postOwnerUid: notifPayload.postOwnerUid,
      previewText: notifPayload.previewText
    }).catch(() => {});

    const dmPayload = buildBorrowResponseDmPayload(updated, Boolean(accept));
    await sendBorrowDmMessage({
      partnerUid: updated.requesterUid,
      myProfile,
      payload: dmPayload
    }).catch(() => {});

    trackFeature('borrow_request_respond', targetStatus);
    return updated;
  } finally {
    inFlightLocks.delete(lockKey);
  }
}

export async function cancelBorrowRequest(reqId) {
  const cleanId = String(reqId || '').trim();
  if (!isValidBorrowReqId(cleanId)) throw new Error('Geçersiz ödünç isteği kimliği');
  const lockKey = `cancel:${cleanId}`;
  if (inFlightLocks.has(lockKey)) throw new Error('İşlem devam ediyor.');
  inFlightLocks.add(lockKey);

  try {
    const auth = await ensureFirebaseAuth();
    if (!auth?.uid || !auth?.idToken) throw new Error('Sunucuya bağlanılamadı');
    const getRes = await fsReq('GET', `${FS_BASE}/${encPath(`borrow_requests/${cleanId}`)}`, auth.idToken);
    if (!getRes.ok || !getRes.json) throw new Error('Ödünç isteği bulunamadı.');
    const current = parseBorrowRequestDoc(getRes.json);
    if (!current) throw new Error('Ödünç isteği okunamadı.');
    if (!canTransitionBorrowStatus(current.status, BORROW_STATUS.CANCELLED, auth.uid, current.requesterUid, current.ownerUid)) {
      emitBorrowUpdated(current);
      throw new Error('Bu istek artık geri çekilemez.');
    }
    const nowMs = Math.max(safeNowMs(), current.createdAtMs);
    const updated = { ...current, status: BORROW_STATUS.CANCELLED, updatedAtMs: nowMs };
    const patchRes = await fsReq(
      'PATCH',
      `${FS_BASE}/${encPath(`borrow_requests/${cleanId}`)}`,
      auth.idToken,
      { fields: borrowRequestToFields(updated) }
    );
    if (!patchRes.ok) throw new Error(`İstek geri çekilemedi (${patchRes.status})`);
    recordBorrowDeclinedOrCancelled(updated.ownerUid, updated.itemId);
    emitBorrowUpdated(updated);
    trackFeature('borrow_request_cancel');
    return updated;
  } finally {
    inFlightLocks.delete(lockKey);
  }
}

export async function markBorrowReturned(reqId) {
  const cleanId = String(reqId || '').trim();
  if (!isValidBorrowReqId(cleanId)) throw new Error('Geçersiz ödünç isteği kimliği');
  const lockKey = `return:${cleanId}`;
  if (inFlightLocks.has(lockKey)) throw new Error('İşlem devam ediyor.');
  inFlightLocks.add(lockKey);

  try {
    const auth = await ensureFirebaseAuth();
    if (!auth?.uid || !auth?.idToken) throw new Error('Sunucuya bağlanılamadı');
    const getRes = await fsReq('GET', `${FS_BASE}/${encPath(`borrow_requests/${cleanId}`)}`, auth.idToken);
    if (!getRes.ok || !getRes.json) throw new Error('Ödünç kaydı bulunamadı.');
    const current = parseBorrowRequestDoc(getRes.json);
    if (!current) throw new Error('Ödünç kaydı okunamadı.');
    if (!canTransitionBorrowStatus(current.status, BORROW_STATUS.RETURNED, auth.uid, current.requesterUid, current.ownerUid)) {
      emitBorrowUpdated(current);
      throw new Error('Yalnızca onaylı ödünç kayıtları iade olarak işaretlenebilir.');
    }
    const nowMs = Math.max(safeNowMs(), current.updatedAtMs);
    const updated = { ...current, status: BORROW_STATUS.RETURNED, updatedAtMs: nowMs };
    const patchRes = await fsReq(
      'PATCH',
      `${FS_BASE}/${encPath(`borrow_requests/${cleanId}`)}`,
      auth.idToken,
      { fields: borrowRequestToFields(updated) }
    );
    if (!patchRes.ok) throw new Error(`İade durumu kaydedilemedi (${patchRes.status})`);
    emitBorrowUpdated(updated);
    trackFeature('borrow_request_return');
    return updated;
  } finally {
    inFlightLocks.delete(lockKey);
  }
}
