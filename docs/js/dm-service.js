// Instagram-Style Direct Messaging Service over Firestore REST API (v1.43.275)

import { ensureFirebaseAuth, getStoredUid, trackFeature } from './analytics.js';
import { isSafeExternalGifUrl, isSafeGifDataUrl } from './gif-library.js';
import {
  computePinExpiresAtMs,
  getPinDurationOption,
  isPinActive,
  MAX_DM_ACTIVE_PINS,
  VALID_DM_PIN_MSG_TYPES
} from './pin-ui.js';
import {
  isSafeId,
  isSafeImageDataUrl,
  sanitizeAudioMime,
  sanitizeVideoMime,
  validateUploadedVideoFile
} from './security.js';
import {
  isValidUsername,
  loadLocalProfile,
  normalizeUsername
} from './social.js';
import { compressDataUrlForCloud } from './social-feed.js';
import { fileToOrientedDataUrl } from './studio-processor.js';
import { assertTextAllowed } from './content-moderation.js';
import {
  moderateImagesForCloudUpload,
  moderateVideoForCloudUpload
} from './media-moderation.js';
import {
  assertNotBannedOrMuted,
  checkDmRateLimit,
  recordDmSent,
  validateSocialImageFile
} from './safety-guard.js';

const FS_BASE = 'https://firestore.googleapis.com/v1/projects/dolabim-stats/databases/(default)/documents';
const MUTED_KEY = 'dolabim_dm_muted_v1';
const CHUNK_SIZE_CHARS = 480000;
const MAX_CHUNKS = 16;
const DM_EDIT_WINDOW_MS = 15 * 60 * 1000;

export const DM_CHAT_STATES = ['idle', 'typing', 'capturing_photo', 'uploading_photo', 'recording_audio'];
export const DM_MAX_REQUEST_MESSAGES = 3;
export const DM_REQUEST_MSG_IDS = ['req_first', 'req_second', 'req_third'];

export function requestMessageIdForCount(sentCount = 0) {
  const idx = Math.max(0, Math.min(DM_REQUEST_MSG_IDS.length - 1, Math.trunc(Number(sentCount) || 0)));
  return DM_REQUEST_MSG_IDS[idx];
}

export function remainingRequestMessages(conv, myUid) {
  if (!conv || conv.status !== 'request' || conv.requesterUid !== myUid) return 0;
  const sent = Math.max(0, Math.trunc(Number(conv.requestMessageCount) || 0));
  return Math.max(0, Math.min(DM_MAX_REQUEST_MESSAGES, DM_MAX_REQUEST_MESSAGES - sent));
}

export function pairConvId(uidA, uidB) {
  const a = String(uidA || '').trim();
  const b = String(uidB || '').trim();
  return a <= b ? `${a}_${b}` : `${b}_${a}`;
}

export function canEditDmMessage(msg, nowMs = Date.now()) {
  if (!msg || msg.isDeleted) return false;
  if (!['text', 'post_reply', 'shared_post'].includes(msg.msgType)) return false;
  return Number(msg.createdAtMs) > 0 && (nowMs - Number(msg.createdAtMs)) <= DM_EDIT_WINDOW_MS;
}

export function dmEditRemainingMinutes(msg, nowMs = Date.now()) {
  const rem = Math.max(0, DM_EDIT_WINDOW_MS - (nowMs - Number(msg?.createdAtMs || 0)));
  return Math.max(1, Math.ceil(rem / 60000));
}

export function isConversationMuted(partnerUid) {
  if (!partnerUid) return false;
  try {
    const raw = JSON.parse(localStorage.getItem(MUTED_KEY) || '[]');
    return Array.isArray(raw) && raw.includes(partnerUid);
  } catch {
    return false;
  }
}

export function setConversationMuted(partnerUid, muted) {
  if (!partnerUid) return;
  try {
    const raw = JSON.parse(localStorage.getItem(MUTED_KEY) || '[]');
    const set = new Set(Array.isArray(raw) ? raw : []);
    if (muted) set.add(partnerUid);
    else set.delete(partnerUid);
    localStorage.setItem(MUTED_KEY, JSON.stringify([...set]));
    window.dispatchEvent(new Event('inbox-session-changed'));
  } catch {}
}

function encPath(path) {
  return String(path || '').split('/').map((s) => encodeURIComponent(s)).join('/');
}

const fsStr = (v) => ({ stringValue: String(v ?? '') });
const fsInt = (v) => ({ integerValue: String(Math.round(Number(v) || 0)) });
const fsBool = (v) => ({ booleanValue: Boolean(v) });
const fsArr = (arr) => ({ arrayValue: { values: (arr || []).map((x) => fsStr(x)) } });

const sVal = (f, k) => f?.[k]?.stringValue || '';
const nVal = (f, k) => Number(f?.[k]?.integerValue || 0);
const bVal = (f, k) => Boolean(f?.[k]?.booleanValue);
const arrVal = (f, k) => (f?.[k]?.arrayValue?.values || []).map((x) => x.stringValue).filter(Boolean);

function genId(prefix) {
  const bytes = new Uint8Array(4);
  window.crypto?.getRandomValues?.(bytes);
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
  return `${prefix}_${Date.now()}_${hex}`;
}

async function fsReq(method, url, token, body = null, keepalive = false) {
  const opts = {
    method,
    headers: {
      Authorization: `Bearer ${token}`,
      'Content-Type': 'application/json; charset=UTF-8'
    }
  };
  if (keepalive) opts.keepalive = true;
  if (body != null) opts.body = JSON.stringify(body);
  const resp = await fetch(url, opts);
  const text = await resp.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch {}
  return { ok: resp.ok, status: resp.status, text, json };
}

async function queryBySingleField(token, collectionId, fieldName, op, valueObj, limit = 60) {
  const res = await fsReq('POST', `${FS_BASE}:runQuery`, token, {
    structuredQuery: {
      from: [{ collectionId }],
      where: {
        fieldFilter: {
          field: { fieldPath: fieldName },
          op,
          value: valueObj
        }
      },
      limit
    }
  });
  const error = Array.isArray(res.json) && res.json.find((row) => row.error)?.error;
  if (!res.ok || !Array.isArray(res.json) || error) {
    const code = error?.code || res.status;
    const err = new Error(code === 429 ? 'Okuma kotasına ulaşıldı (429). Daha sonra tekrar dene.' : `Sohbet bilgileri yüklenemedi (${code})`);
    err.status = code;
    throw err;
  }
  return res.json.map((r) => r.document).filter(Boolean);
}

async function listSubcollection(token, path, pageSize = 100) {
  const res = await fsReq('GET', `${FS_BASE}/${encPath(path)}?pageSize=${pageSize}`, token);
  if (!res.ok || !res.json) {
    const err = new Error(`Sohbet verisi yüklenemedi (${res.status})`);
    err.status = res.status;
    throw err;
  }
  return Array.isArray(res.json.documents) ? res.json.documents : [];
}

function parseConv(doc) {
  const f = doc?.fields || {};
  const idFromPath = String(doc?.name || '').split('/').pop() || '';
  return {
    convId: sVal(f, 'convId') || idFromPath,
    participantUids: arrVal(f, 'participantUids'),
    uid1: sVal(f, 'uid1'),
    uid2: sVal(f, 'uid2'),
    status: sVal(f, 'status') || 'accepted',
    requesterUid: sVal(f, 'requesterUid'),
    recipientUid: sVal(f, 'recipientUid'),
    requestMessageCount: nVal(f, 'requestMessageCount'),
    lastMessageText: sVal(f, 'lastMessageText'),
    lastMessageType: sVal(f, 'lastMessageType') || 'none',
    lastMessageSenderUid: sVal(f, 'lastMessageSenderUid'),
    lastMessageAtMs: nVal(f, 'lastMessageAtMs'),
    uid1LastReadAtMs: nVal(f, 'uid1LastReadAtMs'),
    uid2LastReadAtMs: nVal(f, 'uid2LastReadAtMs'),
    createdAtMs: nVal(f, 'createdAtMs'),
    updatedAtMs: nVal(f, 'updatedAtMs')
  };
}

function convToFields(c) {
  return {
    convId: fsStr(c.convId),
    participantUids: fsArr(c.participantUids),
    uid1: fsStr(c.uid1),
    uid2: fsStr(c.uid2),
    status: fsStr(c.status),
    requesterUid: fsStr(c.requesterUid),
    recipientUid: fsStr(c.recipientUid),
    requestMessageCount: fsInt(c.requestMessageCount),
    lastMessageText: fsStr(String(c.lastMessageText || '').slice(0, 200)),
    lastMessageType: fsStr(c.lastMessageType || 'none'),
    lastMessageSenderUid: fsStr(c.lastMessageSenderUid || ''),
    lastMessageAtMs: fsInt(c.lastMessageAtMs),
    uid1LastReadAtMs: fsInt(c.uid1LastReadAtMs),
    uid2LastReadAtMs: fsInt(c.uid2LastReadAtMs),
    createdAtMs: fsInt(c.createdAtMs),
    updatedAtMs: fsInt(c.updatedAtMs)
  };
}

function parseMsg(doc) {
  const f = doc?.fields || {};
  const idFromPath = String(doc?.name || '').split('/').pop() || '';
  return {
    msgId: sVal(f, 'msgId') || idFromPath,
    convId: sVal(f, 'convId'),
    senderUid: sVal(f, 'senderUid'),
    senderUsername: sVal(f, 'senderUsername'),
    senderDisplayName: sVal(f, 'senderDisplayName'),
    senderAvatar: sVal(f, 'senderAvatar'),
    msgType: sVal(f, 'msgType') || 'text',
    text: sVal(f, 'text'),
    mediaBase64: sVal(f, 'mediaBase64'),
    mediaUrl: sVal(f, 'mediaUrl'),
    mediaMime: sVal(f, 'mediaMime'),
    mediaDurationSec: nVal(f, 'mediaDurationSec'),
    chunkCount: nVal(f, 'chunkCount'),
    sharedPostId: sVal(f, 'sharedPostId'),
    sharedPostOwnerUid: sVal(f, 'sharedPostOwnerUid'),
    sharedPostOwnerUsername: sVal(f, 'sharedPostOwnerUsername'),
    sharedPostCaption: sVal(f, 'sharedPostCaption'),
    sharedPostThumb: sVal(f, 'sharedPostThumb'),
    isDeleted: bVal(f, 'isDeleted'),
    createdAtMs: nVal(f, 'createdAtMs'),
    editedAtMs: nVal(f, 'editedAtMs')
  };
}

function msgToFields(m) {
  return {
    msgId: fsStr(m.msgId),
    convId: fsStr(m.convId),
    senderUid: fsStr(m.senderUid),
    senderUsername: fsStr(String(m.senderUsername || '').slice(0, 24)),
    senderDisplayName: fsStr(String(m.senderDisplayName || '').slice(0, 50)),
    senderAvatar: fsStr(String(m.senderAvatar || '').slice(0, 40000)),
    msgType: fsStr(m.msgType),
    text: fsStr(String(m.text || '').slice(0, 1000)),
    mediaBase64: fsStr(String(m.mediaBase64 || '').slice(0, 320000)),
    mediaUrl: fsStr(String(m.mediaUrl || '').slice(0, 600)),
    mediaMime: fsStr(String(m.mediaMime || '').slice(0, 64)),
    mediaDurationSec: fsInt(Math.max(0, Math.min(120, Math.round(Number(m.mediaDurationSec) || 0)))),
    chunkCount: fsInt(Math.max(0, Math.min(MAX_CHUNKS, Math.round(Number(m.chunkCount) || 0)))),
    sharedPostId: fsStr(String(m.sharedPostId || '').slice(0, 48)),
    sharedPostOwnerUid: fsStr(String(m.sharedPostOwnerUid || '').slice(0, 128)),
    sharedPostOwnerUsername: fsStr(String(m.sharedPostOwnerUsername || '').slice(0, 24)),
    sharedPostCaption: fsStr(String(m.sharedPostCaption || '').slice(0, 220)),
    sharedPostThumb: fsStr(String(m.sharedPostThumb || '').slice(0, 140000)),
    isDeleted: fsBool(Boolean(m.isDeleted)),
    createdAtMs: fsInt(m.createdAtMs),
    editedAtMs: fsInt(m.editedAtMs)
  };
}

export function convPartnerUid(conv, myUid) {
  return conv.uid1 === myUid ? conv.uid2 : conv.uid1;
}

export function convMyLastRead(conv, myUid) {
  return conv.uid1 === myUid ? conv.uid1LastReadAtMs : conv.uid2LastReadAtMs;
}

export function convPartnerLastRead(conv, myUid) {
  return conv.uid1 === myUid ? conv.uid2LastReadAtMs : conv.uid1LastReadAtMs;
}

export function convHasUnread(conv, myUid) {
  return Boolean(conv.lastMessageSenderUid && conv.lastMessageSenderUid !== myUid && conv.lastMessageAtMs > convMyLastRead(conv, myUid));
}

export function isConvRequestLocked(conv, myUid) {
  return conv?.status === 'request' && conv?.requesterUid === myUid && (Number(conv?.requestMessageCount) || 0) >= DM_MAX_REQUEST_MESSAGES;
}

async function fetchProfileHeaderRaw(token, uid) {
  const res = await fsReq('GET', `${FS_BASE}/${encPath(`public_profiles/${uid}`)}`, token);
  if (!res.ok || !res.json?.fields) return { uid, username: '', displayName: 'Kullanıcı', avatarBase64: '', isPrivate: false };
  const f = res.json.fields;
  return {
    uid: sVal(f, 'uid') || uid,
    username: sVal(f, 'username'),
    displayName: sVal(f, 'displayName') || sVal(f, 'username') || 'Kullanıcı',
    avatarBase64: sVal(f, 'avatarThumbBase64') || sVal(f, 'avatarBase64'),
    isPrivate: bVal(f, 'isPrivate')
  };
}

async function fetchBlockedSets(token, myUid) {
  const [byDocs, agDocs] = await Promise.all([
    queryBySingleField(token, 'blocks', 'blockerUid', 'EQUAL', fsStr(myUid), 80),
    queryBySingleField(token, 'blocks', 'blockedUid', 'EQUAL', fsStr(myUid), 80)
  ]);
  return {
    byMe: new Set(byDocs.map((d) => sVal(d.fields, 'blockedUid')).filter(Boolean)),
    againstMe: new Set(agDocs.map((d) => sVal(d.fields, 'blockerUid')).filter(Boolean))
  };
}

function parseBlockDocGetResult(res) {
  if (res.ok) return true;
  if (res.status === 404) return false;
  const err = new Error(res.status === 429 ? 'Okuma kotasına ulaşıldı (429). Daha sonra tekrar dene.' : `Engel durumu yüklenemedi (${res.status})`);
  err.status = res.status;
  throw err;
}

async function fetchPairBlockStatusRaw(token, myUid, partnerUid) {
  const [byMeRes, againstMeRes] = await Promise.all([
    fsReq('GET', `${FS_BASE}/${encPath(`blocks/${myUid}_${partnerUid}`)}`, token),
    fsReq('GET', `${FS_BASE}/${encPath(`blocks/${partnerUid}_${myUid}`)}`, token)
  ]);
  return {
    isBlockedByMe: parseBlockDocGetResult(byMeRes),
    hasBlockedMe: parseBlockDocGetResult(againstMeRes)
  };
}

export async function fetchPairBlockStatus(partnerUid) {
  if (!isSafeId(partnerUid, 128)) throw new Error('Geçersiz kullanıcı');
  const auth = await ensureFirebaseAuth();
  if (!auth?.uid || !auth?.idToken) throw new Error('Bağlantı yok');
  return fetchPairBlockStatusRaw(auth.idToken, auth.uid, partnerUid);
}

async function checkFollowAcceptedEither(token, uidA, uidB) {
  for (const fid of [`${uidA}_${uidB}`, `${uidB}_${uidA}`]) {
    const res = await fsReq('GET', `${FS_BASE}/${encPath(`follows/${fid}`)}`, token);
    if (res.ok && sVal(res.json?.fields, 'status') === 'accepted') return true;
  }
  return false;
}

export async function fetchUserPresence(uid) {
  const auth = await ensureFirebaseAuth().catch(() => null);
  if (!auth?.idToken || !uid) return { uid, isOnline: false, lastOnlineAtMs: 0, effectiveOnline: false };
  const res = await fsReq('GET', `${FS_BASE}/${encPath(`dm_presence/${uid}`)}`, auth.idToken);
  if (!res.ok || !res.json?.fields) return { uid, isOnline: false, lastOnlineAtMs: 0, effectiveOnline: false };
  const f = res.json.fields;
  const isOnline = bVal(f, 'isOnline');
  const lastOnlineAtMs = nVal(f, 'lastOnlineAtMs');
  const effectiveOnline = isOnline && lastOnlineAtMs > 0 && (Date.now() - lastOnlineAtMs) < 75000;
  return { uid, isOnline, lastOnlineAtMs, effectiveOnline };
}

export async function setMyOnlinePresence(isOnline, { keepalive = false } = {}) {
  const auth = await ensureFirebaseAuth().catch(() => null);
  const uid = auth?.uid || getStoredUid();
  if (!uid || !auth?.idToken) return;
  await fsReq(
    'PATCH',
    `${FS_BASE}/${encPath(`dm_presence/${uid}`)}`,
    auth.idToken,
    { fields: { uid: fsStr(uid), isOnline: fsBool(isOnline), lastOnlineAtMs: fsInt(Date.now()) } },
    keepalive
  ).catch(() => {});
}

export async function setChatActivityState(convId, state = 'idle') {
  if (!convId) return;
  const auth = await ensureFirebaseAuth().catch(() => null);
  if (!auth?.uid || !auth?.idToken) return;
  const safeState = DM_CHAT_STATES.includes(state) ? state : 'idle';
  await fsReq(
    'PATCH',
    `${FS_BASE}/${encPath(`dm_conversations/${convId}/presence/${auth.uid}`)}`,
    auth.idToken,
    { fields: { uid: fsStr(auth.uid), state: fsStr(safeState), updatedAtMs: fsInt(Date.now()) } }
  ).catch(() => {});
}

export async function fetchPartnerActivityState(convId, partnerUid) {
  if (!convId || !partnerUid) return 'idle';
  const auth = await ensureFirebaseAuth().catch(() => null);
  if (!auth?.idToken) return 'idle';
  const res = await fsReq('GET', `${FS_BASE}/${encPath(`dm_conversations/${convId}/presence/${partnerUid}`)}`, auth.idToken);
  if (!res.ok || !res.json?.fields) return 'idle';
  const updated = nVal(res.json.fields, 'updatedAtMs');
  if (Date.now() - updated > 8500) return 'idle';
  return sVal(res.json.fields, 'state') || 'idle';
}

export async function fetchMyConversations() {
  const auth = await ensureFirebaseAuth();
  if (!auth?.uid || !auth?.idToken) throw new Error('Sunucuya bağlanılamadı');
  const myUid = auth.uid;
  const token = auth.idToken;
  const [docs, blocked] = await Promise.all([
    queryBySingleField(token, 'dm_conversations', 'participantUids', 'ARRAY_CONTAINS', fsStr(myUid), 60),
    fetchBlockedSets(token, myUid)
  ]);

  const rows = await Promise.all(docs.map(async (doc) => {
    const conv = parseConv(doc);
    if (!conv.convId) return null;
    if (conv.status === 'declined' && conv.recipientUid === myUid) return null;
    const partnerUid = convPartnerUid(conv, myUid);
    if (!partnerUid) return null;
    const [partner, presence] = await Promise.all([
      fetchProfileHeaderRaw(token, partnerUid),
      fetchUserPresence(partnerUid)
    ]);
    const isMuted = isConversationMuted(partnerUid);
    return {
      conversation: conv,
      partner,
      partnerPresence: presence,
      isBlockedByMe: blocked.byMe.has(partnerUid),
      hasBlockedMe: blocked.againstMe.has(partnerUid),
      isMuted,
      isUnread: convHasUnread(conv, myUid) && !isMuted
    };
  }));
  return rows.filter(Boolean).sort((a, b) => b.conversation.updatedAtMs - a.conversation.updatedAtMs);
}

export async function countUnreadConversations() {
  try {
    const auth = await ensureFirebaseAuth().catch(() => null);
    if (!auth?.uid || !auth?.idToken) return 0;
    const docs = await queryBySingleField(auth.idToken, 'dm_conversations', 'participantUids', 'ARRAY_CONTAINS', fsStr(auth.uid), 50);
    return docs.filter((d) => {
      const c = parseConv(d);
      const partnerUid = convPartnerUid(c, auth.uid);
      return !(c.status === 'declined' && c.recipientUid === auth.uid) &&
        !isConversationMuted(partnerUid) &&
        convHasUnread(c, auth.uid);
    }).length;
  } catch {
    return 0;
  }
}

export async function getOrCreateConversation(partnerUid) {
  const local = loadLocalProfile();
  if (!isValidUsername(local.username)) {
    const err = new Error('USERNAME_REQUIRED:Sohbet başlatmak için önce kullanıcı adı oluşturmalısın.');
    err.code = 'USERNAME_REQUIRED';
    throw err;
  }
  const auth = await ensureFirebaseAuth();
  if (!auth?.uid || !auth?.idToken) throw new Error('Sunucuya bağlanılamadı');
  const myUid = auth.uid;
  const token = auth.idToken;
  if (!partnerUid || partnerUid === myUid) throw new Error('Geçersiz kullanıcı');

  const [partner, pairBlocked] = await Promise.all([
    fetchProfileHeaderRaw(token, partnerUid),
    fetchPairBlockStatusRaw(token, myUid, partnerUid)
  ]);
  if (!isValidUsername(partner.username)) {
    throw new Error('Bu kullanıcının henüz kullanıcı adı yok.');
  }
  const { isBlockedByMe, hasBlockedMe } = pairBlocked;
  const convId = pairConvId(myUid, partnerUid);

  const getRes = await fsReq('GET', `${FS_BASE}/${encPath(`dm_conversations/${convId}`)}`, token);
  let conv = null;
  if (getRes.ok && getRes.json?.fields) {
    conv = parseConv(getRes.json);
  } else {
    if (isBlockedByMe || hasBlockedMe) throw new Error('Engellenen bir hesapla sohbet başlatılamaz.');
    const uid1 = myUid < partnerUid ? myUid : partnerUid;
    const uid2 = myUid < partnerUid ? partnerUid : myUid;
    const linked = await checkFollowAcceptedEither(token, myUid, partnerUid);
    const now = Date.now();
    const next = {
      convId,
      participantUids: [uid1, uid2],
      uid1,
      uid2,
      status: linked ? 'accepted' : 'request',
      requesterUid: myUid,
      recipientUid: partnerUid,
      requestMessageCount: 0,
      lastMessageText: '',
      lastMessageType: 'none',
      lastMessageSenderUid: '',
      lastMessageAtMs: 0,
      uid1LastReadAtMs: uid1 === myUid ? now : 0,
      uid2LastReadAtMs: uid2 === myUid ? now : 0,
      createdAtMs: now,
      updatedAtMs: now
    };
    const putRes = await fsReq(
      'PATCH',
      `${FS_BASE}/${encPath(`dm_conversations/${convId}`)}?currentDocument.exists=false`,
      token,
      { fields: convToFields(next) }
    );
    if (putRes.ok) {
      conv = next;
    } else {
      const retry = await fsReq('GET', `${FS_BASE}/${encPath(`dm_conversations/${convId}`)}`, token);
      if (retry.ok && retry.json?.fields) conv = parseConv(retry.json);
      else throw new Error(`Sohbet oluşturulamadı (${putRes.status})`);
    }
  }
  const presence = await fetchUserPresence(partnerUid);
  const isMuted = isConversationMuted(partnerUid);
  return {
    conversation: conv,
    partner,
    partnerPresence: presence,
    isBlockedByMe,
    hasBlockedMe,
    isMuted,
    isUnread: convHasUnread(conv, myUid) && !isMuted
  };
}

export async function refreshConversation(convId) {
  if (!isSafeId(convId, 260)) return null;
  const auth = await ensureFirebaseAuth().catch(() => null);
  if (!auth?.idToken) return null;
  const res = await fsReq('GET', `${FS_BASE}/${encPath(`dm_conversations/${convId}`)}`, auth.idToken);
  return res.ok && res.json?.fields ? parseConv(res.json) : null;
}

export async function updateMessageRequestStatus(conv, nextStatus) {
  if (!isSafeId(conv?.convId, 260)) throw new Error('Geçersiz sohbet');
  if (nextStatus !== 'accepted' && nextStatus !== 'declined') throw new Error('Geçersiz istek durumu');
  const auth = await ensureFirebaseAuth();
  if (!auth?.uid || !auth?.idToken) throw new Error('Bağlantı yok');
  if (conv.recipientUid !== auth.uid) throw new Error('Yalnızca alıcı yanıtlayabilir');
  const now = Math.max(Date.now(), conv.createdAtMs);
  const updated = {
    ...conv,
    status: nextStatus,
    uid1LastReadAtMs: conv.uid1 === auth.uid ? Math.max(conv.uid1LastReadAtMs, now) : conv.uid1LastReadAtMs,
    uid2LastReadAtMs: conv.uid2 === auth.uid ? Math.max(conv.uid2LastReadAtMs, now) : conv.uid2LastReadAtMs,
    updatedAtMs: now
  };
  const res = await fsReq('PATCH', `${FS_BASE}/${encPath(`dm_conversations/${conv.convId}`)}`, auth.idToken, {
    fields: convToFields(updated)
  });
  if (!res.ok) throw new Error(`İstek güncellenemedi (${res.status})`);
  return updated;
}

export async function markConversationRead(conv) {
  const auth = await ensureFirebaseAuth().catch(() => null);
  if (!auth?.uid || !auth?.idToken) return conv;
  const myUid = auth.uid;
  if (convMyLastRead(conv, myUid) >= conv.lastMessageAtMs) return conv;
  const now = Math.max(Date.now(), conv.createdAtMs);
  const updated = {
    ...conv,
    uid1LastReadAtMs: conv.uid1 === myUid ? Math.max(conv.uid1LastReadAtMs, now) : conv.uid1LastReadAtMs,
    uid2LastReadAtMs: conv.uid2 === myUid ? Math.max(conv.uid2LastReadAtMs, now) : conv.uid2LastReadAtMs,
    updatedAtMs: Math.max(now, conv.updatedAtMs)
  };
  const res = await fsReq('PATCH', `${FS_BASE}/${encPath(`dm_conversations/${conv.convId}`)}`, auth.idToken, {
    fields: convToFields(updated)
  });
  return res.ok ? updated : conv;
}

export async function fetchMessages(convId) {
  if (!isSafeId(convId, 260)) throw new Error('Geçersiz sohbet');
  const auth = await ensureFirebaseAuth();
  if (!auth?.idToken) throw new Error('Bağlantı yok');
  const docs = await listSubcollection(auth.idToken, `dm_conversations/${convId}/messages`, 100);
  return docs.map(parseMsg).sort((a, b) => a.createdAtMs - b.createdAtMs);
}

const dmVideoBlobCache = new Map();

export async function loadDmVideoBlobUrl(convId, msgId, chunkCount, mime = 'video/mp4') {
  if (!isSafeId(convId, 260) || !isSafeId(msgId, 80)) throw new Error('Geçersiz medya isteği');
  const key = `${convId}_${msgId}`;
  if (dmVideoBlobCache.has(key)) return dmVideoBlobCache.get(key);
  const safeCount = Math.min(MAX_CHUNKS, Math.max(0, Math.trunc(Number(chunkCount) || 0)));
  const bytes = await loadDmMediaChunks(convId, msgId, safeCount);
  const safeMime = sanitizeVideoMime(mime, 'video/mp4');
  const url = URL.createObjectURL(new Blob([bytes], { type: safeMime }));
  if (dmVideoBlobCache.size >= 6) {
    const oldestKey = dmVideoBlobCache.keys().next().value;
    const oldUrl = dmVideoBlobCache.get(oldestKey);
    dmVideoBlobCache.delete(oldestKey);
    if (oldUrl) try { URL.revokeObjectURL(oldUrl); } catch {}
  }
  dmVideoBlobCache.set(key, url);
  return url;
}

async function loadDmMediaChunks(convId, msgId, chunkCount) {
  if (!isSafeId(convId, 260) || !isSafeId(msgId, 80)) throw new Error('Geçersiz medya isteği');
  const auth = await ensureFirebaseAuth();
  if (!auth?.idToken) throw new Error('Bağlantı yok');
  const docs = await listSubcollection(auth.idToken, `dm_conversations/${convId}/messages/${msgId}/media_chunks`, 25);
  const count = Math.min(MAX_CHUNKS, chunkCount || docs.length);
  const parts = docs
    .map((d) => ({ index: nVal(d.fields, 'index'), b64: sVal(d.fields, 'b64') }))
    .sort((a, b) => a.index - b.index)
    .slice(0, count);
  if (!count || parts.length !== count || parts.some((part, index) => part.index !== index || !part.b64)) {
    throw new Error('Medya parçaları eksik');
  }
  return decodeMediaBase64(parts.map((p) => p.b64).join(''));
}

function decodeMediaBase64(payload) {
  return Uint8Array.from(atob(payload), (char) => char.charCodeAt(0));
}

export async function loadDmAudioBlob(convId, message) {
  const inline = String(message.mediaBase64 || '');
  const header = /^data:([^;,]+)(?:;[^,]+)?;base64,/i.exec(inline);
  const safeMime = sanitizeAudioMime(header?.[1] || message.mediaMime || 'audio/mp4', 'audio/mp4');
  const bytes = message.chunkCount > 0
    ? await loadDmMediaChunks(convId, message.msgId, Math.min(MAX_CHUNKS, Math.max(0, Math.trunc(Number(message.chunkCount) || 0))))
    : decodeMediaBase64(inline.slice(header?.[0].length || 0));
  if (!bytes.length) throw new Error('Ses verisi boş');
  return new Blob([bytes], { type: safeMime });
}

async function fileToBase64Pure(file) {
  const buf = await file.arrayBuffer();
  const bytes = new Uint8Array(buf);
  let bin = '';
  const step = 0x8000;
  for (let i = 0; i < bytes.length; i += step) {
    bin += String.fromCharCode(...bytes.subarray(i, i + step));
  }
  return btoa(bin);
}

export async function preparePhotoDataUrlForDm(file) {
  await validateSocialImageFile(file, { allowGif: false });
  const oriented = await fileToOrientedDataUrl(file, 960);
  const encoded = await compressDataUrlForCloud(oriented, 290000, 960, { forceJpeg: true });
  if (!encoded) throw new Error('Fotoğraf işlenemedi');
  return encoded;
}

async function sendDmNotificationBestEffort(token, targetUid, fromUid, profile, type, postId, postOwnerUid, previewText) {
  if (!targetUid || targetUid === fromUid) return;
  const now = Date.now();
  const notifId = genId('dm').slice(0, 64);
  await fsReq('PATCH', `${FS_BASE}/${encPath(`notifications/${targetUid}/items/${notifId}`)}`, token, {
    fields: {
      notifId: fsStr(notifId),
      targetUid: fsStr(targetUid),
      type: fsStr(type),
      fromUid: fsStr(fromUid),
      fromUsername: fsStr(normalizeUsername(profile.username).slice(0, 24)),
      fromDisplayName: fsStr(String(profile.displayName || '').slice(0, 50)),
      fromAvatar: fsStr(String(profile.avatarThumbBase64 || '').slice(0, 40000)),
      postId: fsStr(String(postId || '').slice(0, 48)),
      postOwnerUid: fsStr(String(postOwnerUid || '').slice(0, 128)),
      previewText: fsStr(String(previewText || '').slice(0, 150)),
      read: fsBool(false),
      createdAtMs: fsInt(now)
    }
  }).catch(() => {});
}

export async function sendMessage({
  conv,
  myProfile = loadLocalProfile(),
  msgType,
  text = '',
  mediaBase64 = '',
  mediaUrl = '',
  mediaMime = '',
  mediaDurationSec = 0,
  videoFile = null,
  sharedPost = null,
  lang = 'TR',
  onStatus = null
}) {
  if (!isValidUsername(myProfile?.username)) {
    const err = new Error('USERNAME_REQUIRED:Mesaj göndermek için önce kullanıcı adı oluşturmalısın.');
    err.code = 'USERNAME_REQUIRED';
    throw err;
  }
  await assertNotBannedOrMuted({ action: 'dm' });
  const cleanTextCheck = String(text || '').trim().slice(0, 1000);
  if (cleanTextCheck) {
    assertTextAllowed(cleanTextCheck, { field: 'dm_text' });
  }
  const isMediaMsg = msgType === 'photo' || msgType === 'video' || msgType === 'audio';
  checkDmRateLimit({ convId: conv?.convId, text: cleanTextCheck, isMedia: isMediaMsg });
  const auth = await ensureFirebaseAuth();
  if (!auth?.uid || !auth?.idToken) throw new Error('Bağlantı yok');
  const myUid = auth.uid;
  const token = auth.idToken;

  const latest = (await refreshConversation(conv.convId)) || conv;
  if (latest.status === 'declined') throw new Error('Bu mesaj isteği reddedilmiş.');
  if (isConvRequestLocked(latest, myUid)) {
    throw new Error(`Karşı taraf isteğini kabul edene kadar en fazla ${DM_MAX_REQUEST_MESSAGES} mesaj gönderebilirsin.`);
  }
  const partnerUid = convPartnerUid(latest, myUid);
  const pairBlocked = await fetchPairBlockStatusRaw(token, myUid, partnerUid);
  if (pairBlocked.isBlockedByMe || pairBlocked.hasBlockedMe) {
    throw new Error('Engellenmiş kullanıcıya mesaj gönderilemez.');
  }

  const now = Date.now();
  const msgId = latest.status === 'request' ? requestMessageIdForCount(latest.requestMessageCount) : genId('m');
  let finalChunkCount = 0;
  let finalMediaB64 = mediaBase64 || '';
  let finalMime = mediaMime || '';
  let finalDur = Number(mediaDurationSec) || 0;

  const chunkedAudio = msgType === 'audio' && finalMediaB64.length > 315000;
  if ((msgType === 'video' && videoFile) || chunkedAudio) {
    if (msgType === 'video' && videoFile) {
      if (videoFile.size > 7500000) throw new Error('Video boyutu en fazla 7.5 MB olabilir.');
      await validateUploadedVideoFile(videoFile);
      await moderateVideoForCloudUpload({
        videoFile,
        text: cleanTextCheck,
        idToken: token,
        lang,
        onStatus
      });
    }
    const b64All = chunkedAudio ? finalMediaB64.split(';base64,')[1] || '' : await fileToBase64Pure(videoFile);
    const totalChunks = Math.ceil(b64All.length / CHUNK_SIZE_CHARS);
    if (totalChunks < 1 || totalChunks > MAX_CHUNKS) throw new Error('Medya boyutu sınırı aşıldı.');
    for (let idx = 0; idx < totalChunks; idx += 1) {
      const part = b64All.slice(idx * CHUNK_SIZE_CHARS, (idx + 1) * CHUNK_SIZE_CHARS);
      const cRes = await fsReq(
        'PATCH',
        `${FS_BASE}/${encPath(`dm_conversations/${latest.convId}/messages/${msgId}/media_chunks/${idx}`)}`,
        token,
        { fields: { ownerUid: fsStr(myUid), index: fsInt(idx), b64: fsStr(part) } }
      );
      if (!cRes.ok) throw new Error(`Medya yüklenemedi (${cRes.status})`);
    }
    finalChunkCount = totalChunks;
    finalMime = chunkedAudio ? sanitizeAudioMime(finalMime, 'audio/mp4') : sanitizeVideoMime(videoFile.type, 'video/mp4');
    finalMediaB64 = '';
  } else if (msgType === 'photo' && finalMediaB64.length > 315000) {
    throw new Error('Medya boyutu sınırı aşıldı (~300 KB).');
  } else if (msgType === 'photo' && finalMediaB64) {
    await moderateImagesForCloudUpload({
      images: [finalMediaB64],
      context: 'dm',
      text: cleanTextCheck,
      idToken: token,
      uid: myUid,
      lang,
      onStatus,
      skipSessionCache: true
    });
  } else if (msgType === 'post_reply' && finalMediaB64) {
    await moderateImagesForCloudUpload({
      images: [finalMediaB64],
      context: 'dm',
      text: cleanTextCheck,
      idToken: token,
      uid: myUid,
      lang,
      onStatus,
      skipSessionCache: true
    });
  } else if (msgType === 'audio') {
    finalMime = sanitizeAudioMime(finalMime, 'audio/mp4');
  } else if (msgType === 'gif') {
    if (finalMediaB64 && !isSafeGifDataUrl(finalMediaB64, 315000) && !isSafeImageDataUrl(finalMediaB64, 315000)) {
      throw new Error('Geçersiz GIF verisi.');
    }
    if (mediaUrl && !isSafeExternalGifUrl(mediaUrl)) {
      throw new Error('Geçersiz GIF bağlantısı.');
    }
    if (finalMediaB64) {
      await moderateImagesForCloudUpload({
        images: [finalMediaB64],
        context: 'dm',
        text: cleanTextCheck,
        idToken: token,
        uid: myUid,
        lang,
        onStatus,
        skipSessionCache: true
      });
    }
  }

  const rawThumb = sharedPost ? String(sharedPost.photos?.[0] || sharedPost.posterBase64 || '') : '';
  const thumb = rawThumb
    ? ((await compressDataUrlForCloud(rawThumb, 135000, 640, { forceJpeg: true }).catch(() => '')) || '')
    : '';
  const rawSenderAv = String(myProfile.avatarThumbBase64 || myProfile.avatarBase64 || '');
  const cleanSenderAv = isSafeImageDataUrl(rawSenderAv, 40000) ? rawSenderAv : '';
  const cleanMediaUrl = isSafeExternalGifUrl(mediaUrl) ? String(mediaUrl).trim().slice(0, 600) : '';
  const msg = {
    msgId,
    convId: latest.convId,
    senderUid: myUid,
    senderUsername: normalizeUsername(myProfile.username),
    senderDisplayName: String(myProfile.displayName || '').slice(0, 50),
    senderAvatar: cleanSenderAv,
    msgType,
    text: String(text || '').trim().slice(0, 1000),
    mediaBase64: finalMediaB64,
    mediaUrl: cleanMediaUrl,
    mediaMime: String(finalMime || '').slice(0, 64),
    mediaDurationSec: Math.max(0, Math.min(120, Math.round(finalDur))),
    chunkCount: finalChunkCount,
    sharedPostId: String(sharedPost?.postId || '').slice(0, 48),
    sharedPostOwnerUid: String(sharedPost?.ownerUid || '').slice(0, 128),
    sharedPostOwnerUsername: String(sharedPost?.ownerUsername || '').slice(0, 24),
    sharedPostCaption: String(sharedPost?.caption || '').slice(0, 220),
    sharedPostThumb: thumb,
    isDeleted: false,
    createdAtMs: now,
    editedAtMs: 0
  };

  const mRes = await fsReq(
    'PATCH',
    `${FS_BASE}/${encPath(`dm_conversations/${latest.convId}/messages/${msgId}`)}?currentDocument.exists=false`,
    token,
    { fields: msgToFields(msg) }
  );
  if (!mRes.ok) throw new Error(`Mesaj gönderilemedi (${mRes.status})`);

  const previewMap = {
    text: msg.text.slice(0, 120),
    photo: '📷 Fotoğraf',
    video: '🎬 Video',
    audio: '🎤 Sesli mesaj',
    gif: 'GIF',
    shared_post: (msg.text || '📌 Gönderi paylaştı').slice(0, 120),
    post_reply: (msg.text || '↩ Gönderiye yanıt verdi').slice(0, 120),
    borrow_request: `Ödünç isteği: ${(msg.sharedPostCaption.split(' · ')[0] || 'Parça')}`.slice(0, 120),
    borrow_response: (msg.text || 'Ödünç yanıtı').slice(0, 120)
  };
  const preview = previewMap[msgType] || 'Mesaj';

  const updatedConv = {
    ...latest,
    requestMessageCount: latest.status === 'request'
      ? Math.min(DM_MAX_REQUEST_MESSAGES, (Number(latest.requestMessageCount) || 0) + 1)
      : latest.requestMessageCount,
    lastMessageText: preview.slice(0, 200),
    lastMessageType: msgType,
    lastMessageSenderUid: myUid,
    lastMessageAtMs: now,
    uid1LastReadAtMs: latest.uid1 === myUid ? Math.max(latest.uid1LastReadAtMs, now) : latest.uid1LastReadAtMs,
    uid2LastReadAtMs: latest.uid2 === myUid ? Math.max(latest.uid2LastReadAtMs, now) : latest.uid2LastReadAtMs,
    updatedAtMs: Math.max(now, latest.createdAtMs)
  };
  await fsReq('PATCH', `${FS_BASE}/${encPath(`dm_conversations/${latest.convId}`)}`, token, {
    fields: convToFields(updatedConv)
  });

  await recordDmSent({ convId: latest.convId, text: msg.text, isMedia: isMediaMsg }).catch(() => {});

  const notifType = latest.status === 'request' ? 'dm_request' : (msgType === 'post_reply' ? 'dm_post_reply' : 'dm_message');
  await sendDmNotificationBestEffort(token, partnerUid, myUid, myProfile, notifType, msg.sharedPostId, msg.sharedPostOwnerUid, preview);

  return { conversation: updatedConv, message: msg };
}

export async function sendBorrowDmMessage({
  partnerUid,
  myProfile = loadLocalProfile(),
  payload
}) {
  const auth = await ensureFirebaseAuth();
  if (!auth?.uid || !auth?.idToken) throw new Error('Bağlantı yok');
  const myUid = auth.uid;
  const token = auth.idToken;
  if (!partnerUid || partnerUid === myUid) throw new Error('Geçersiz kullanıcı');

  const pairBlocked = await fetchPairBlockStatusRaw(token, myUid, partnerUid);
  if (pairBlocked.isBlockedByMe || pairBlocked.hasBlockedMe) {
    throw new Error('Engellenmiş kullanıcıya mesaj gönderilemez.');
  }

  const convId = pairConvId(myUid, partnerUid);
  const now = Date.now();
  const getRes = await fsReq('GET', `${FS_BASE}/${encPath(`dm_conversations/${convId}`)}`, token);
  let baseConv = null;
  if (getRes.ok && getRes.json?.fields) {
    baseConv = parseConv(getRes.json);
  } else {
    const uid1 = myUid < partnerUid ? myUid : partnerUid;
    const uid2 = myUid < partnerUid ? partnerUid : myUid;
    const created = {
      convId,
      participantUids: [uid1, uid2],
      uid1,
      uid2,
      status: 'accepted',
      requesterUid: myUid,
      recipientUid: partnerUid,
      requestMessageCount: 0,
      lastMessageText: '',
      lastMessageType: 'none',
      lastMessageSenderUid: '',
      lastMessageAtMs: 0,
      uid1LastReadAtMs: uid1 === myUid ? now : 0,
      uid2LastReadAtMs: uid2 === myUid ? now : 0,
      createdAtMs: now,
      updatedAtMs: now
    };
    const putRes = await fsReq(
      'PATCH',
      `${FS_BASE}/${encPath(`dm_conversations/${convId}`)}?currentDocument.exists=false`,
      token,
      { fields: convToFields(created) }
    );
    if (putRes.ok) {
      baseConv = created;
    } else {
      const retry = await fsReq('GET', `${FS_BASE}/${encPath(`dm_conversations/${convId}`)}`, token);
      if (retry.ok && retry.json?.fields) baseConv = parseConv(retry.json);
      else throw new Error(`Sohbet oluşturulamadı (${putRes.status})`);
    }
  }

  const msgId = genId('m');
  const rawSenderAv = String(myProfile?.avatarThumbBase64 || myProfile?.avatarBase64 || '');
  const cleanSenderAv = isSafeImageDataUrl(rawSenderAv, 40000) ? rawSenderAv : '';
  const msg = {
    msgId,
    convId: baseConv.convId,
    senderUid: myUid,
    senderUsername: normalizeUsername(myProfile?.username || ''),
    senderDisplayName: String(myProfile?.displayName || '').slice(0, 50),
    senderAvatar: cleanSenderAv,
    msgType: payload.msgType,
    text: String(payload.text || '').trim().slice(0, 1000),
    mediaBase64: '',
    mediaUrl: '',
    mediaMime: '',
    mediaDurationSec: 0,
    chunkCount: 0,
    sharedPostId: String(payload.sharedPostId || '').slice(0, 48),
    sharedPostOwnerUid: String(payload.sharedPostOwnerUid || '').slice(0, 128),
    sharedPostOwnerUsername: String(payload.sharedPostOwnerUsername || '').slice(0, 24),
    sharedPostCaption: String(payload.sharedPostCaption || '').slice(0, 220),
    sharedPostThumb: String(payload.sharedPostThumb || '').slice(0, 140000),
    isDeleted: false,
    createdAtMs: now,
    editedAtMs: 0
  };

  const mRes = await fsReq(
    'PATCH',
    `${FS_BASE}/${encPath(`dm_conversations/${baseConv.convId}/messages/${msgId}`)}?currentDocument.exists=false`,
    token,
    { fields: msgToFields(msg) }
  );
  if (!mRes.ok) throw new Error(`Ödünç kartı gönderilemedi (${mRes.status})`);

  const updatedConv = {
    ...baseConv,
    lastMessageText: String(payload.lastMessageText || '').slice(0, 200),
    lastMessageType: payload.msgType,
    lastMessageSenderUid: myUid,
    lastMessageAtMs: now,
    uid1LastReadAtMs: baseConv.uid1 === myUid ? Math.max(baseConv.uid1LastReadAtMs, now) : baseConv.uid1LastReadAtMs,
    uid2LastReadAtMs: baseConv.uid2 === myUid ? Math.max(baseConv.uid2LastReadAtMs, now) : baseConv.uid2LastReadAtMs,
    updatedAtMs: Math.max(now, baseConv.createdAtMs)
  };
  await fsReq('PATCH', `${FS_BASE}/${encPath(`dm_conversations/${baseConv.convId}`)}`, token, {
    fields: convToFields(updatedConv)
  });

  return { conversation: updatedConv, message: msg };
}

export async function editDmMessage(conv, msg, newText) {
  await assertNotBannedOrMuted({ action: 'dm' });
  const trimmed = String(newText || '').trim().slice(0, 1000);
  if (!trimmed) throw new Error('Mesaj boş olamaz');
  assertTextAllowed(trimmed, { field: 'dm_text' });
  if (!canEditDmMessage(msg)) throw new Error('15 dakikalık düzenleme süresi doldu');
  const auth = await ensureFirebaseAuth();
  if (!auth?.uid || !auth?.idToken) throw new Error('Bağlantı yok');
  if (msg.senderUid !== auth.uid) throw new Error('Yalnızca kendi mesajını düzenleyebilirsin');

  const now = Math.max(Date.now(), msg.createdAtMs);
  const updated = { ...msg, text: trimmed, editedAtMs: now };
  const res = await fsReq('PATCH', `${FS_BASE}/${encPath(`dm_conversations/${conv.convId}/messages/${msg.msgId}`)}`, auth.idToken, {
    fields: msgToFields(updated)
  });
  if (!res.ok) throw new Error(`Düzenlenemedi (${res.status})`);
  if (conv.lastMessageAtMs <= msg.createdAtMs) {
    await fsReq('PATCH', `${FS_BASE}/${encPath(`dm_conversations/${conv.convId}`)}`, auth.idToken, {
      fields: convToFields({ ...conv, lastMessageText: trimmed.slice(0, 200), updatedAtMs: Math.max(Date.now(), conv.createdAtMs) })
    }).catch(() => {});
  }
  return updated;
}

export async function softDeleteDmMessage(conv, msg) {
  const auth = await ensureFirebaseAuth();
  if (!auth?.uid || !auth?.idToken) throw new Error('Bağlantı yok');
  if (msg.senderUid !== auth.uid) throw new Error('Yalnızca kendi mesajını silebilirsin');

  const now = Math.max(Date.now(), msg.createdAtMs);
  const tombstone = {
    ...msg,
    isDeleted: true,
    text: '',
    mediaBase64: '',
    mediaUrl: '',
    sharedPostThumb: '',
    editedAtMs: now
  };
  const res = await fsReq('PATCH', `${FS_BASE}/${encPath(`dm_conversations/${conv.convId}/messages/${msg.msgId}`)}`, auth.idToken, {
    fields: msgToFields(tombstone)
  });
  if (!res.ok) throw new Error(`Silinemedi (${res.status})`);
  if (conv.lastMessageAtMs <= msg.createdAtMs) {
    await fsReq('PATCH', `${FS_BASE}/${encPath(`dm_conversations/${conv.convId}`)}`, auth.idToken, {
      fields: convToFields({ ...conv, lastMessageType: 'deleted', lastMessageText: 'Bu mesaj silindi', updatedAtMs: Math.max(Date.now(), conv.createdAtMs) })
    }).catch(() => {});
  }
  if (isSafeId(conv.convId, 260) && isSafeId(msg.msgId, 128)) {
    await fsReq('DELETE', `${FS_BASE}/${encPath(`dm_conversations/${conv.convId}/pins/${msg.msgId}`)}`, auth.idToken).catch(() => {});
  }
  return tombstone;
}

export const DM_DOUBLE_TAP_EMOJI = '❤️';
export const DM_QUICK_REACTIONS = ['❤️', '😂', '😮', '😢', '🔥', '👍'];
export const DM_EXTENDED_REACTIONS = ['😍', '👏', '🙏', '💯', '✨', '🫶', '😎', '🤯', '🥳', '👀'];
const DM_REACTIONS_PAGE_SIZE = 300;
const DM_REACTION_MAX_EMOJI_LEN = 16;

export function reactionDocId(msgId, uid) {
  return `${String(msgId || '').trim()}_${String(uid || '').trim()}`;
}

export function isValidReactionEmoji(raw) {
  if (typeof raw !== 'string') return false;
  if (/[\x00-\x1F\x7F<>]/.test(raw)) return false;
  const trimmed = raw.trim();
  return trimmed.length >= 1 && trimmed.length <= DM_REACTION_MAX_EMOJI_LEN;
}

export function canReactToMessage(conv, msg, isBlockedByMe = false, hasBlockedMe = false) {
  if (!conv || !msg) return false;
  if (msg.isDeleted) return false;
  if (conv.status === 'declined') return false;
  if (isBlockedByMe || hasBlockedMe) return false;
  if (!isSafeId(conv.convId, 260) || !isSafeId(msg.msgId, 128)) return false;
  return true;
}

export function parseReactionDoc(doc, fallbackConvId = '') {
  const f = doc?.fields;
  if (!f) return null;
  const idFromPath = String(doc?.name || '').split('/').pop() || '';
  const msgId = sVal(f, 'msgId').trim();
  const uid = sVal(f, 'uid').trim();
  const convId = (sVal(f, 'convId') || fallbackConvId || '').trim();
  const emoji = sVal(f, 'emoji').trim();
  const expectedId = reactionDocId(msgId, uid);
  const reactionId = (sVal(f, 'reactionId') || idFromPath || expectedId).trim();
  if (!isSafeId(convId, 260) || !isSafeId(msgId, 128) || !isSafeId(uid, 128)) return null;
  if (reactionId !== expectedId || !isSafeId(reactionId, 260)) return null;
  if (!isValidReactionEmoji(emoji)) return null;
  return {
    reactionId,
    convId,
    msgId,
    uid,
    emoji,
    updatedAtMs: Math.max(0, nVal(f, 'updatedAtMs'))
  };
}

function reactionToFields(r) {
  return {
    reactionId: fsStr(r.reactionId),
    convId: fsStr(r.convId),
    msgId: fsStr(r.msgId),
    uid: fsStr(r.uid),
    emoji: fsStr(r.emoji),
    updatedAtMs: fsInt(r.updatedAtMs)
  };
}

export function groupReactionsByMsgId(list) {
  const map = new Map();
  if (!Array.isArray(list) || !list.length) return map;
  const dedup = new Map();
  for (const r of list) {
    if (!r || !r.msgId || !r.uid || !isValidReactionEmoji(r.emoji)) continue;
    const key = reactionDocId(r.msgId, r.uid);
    const prev = dedup.get(key);
    if (!prev || Number(r.updatedAtMs || 0) >= Number(prev.updatedAtMs || 0)) {
      dedup.set(key, r);
    }
  }
  for (const r of dedup.values()) {
    const arr = map.get(r.msgId) || [];
    arr.push(r);
    map.set(r.msgId, arr);
  }
  for (const [k, arr] of map.entries()) {
    arr.sort((a, b) => Number(a.updatedAtMs || 0) - Number(b.updatedAtMs || 0));
    map.set(k, arr);
  }
  return map;
}

export function summarizeMessageReactions(reactions, myUid) {
  if (!Array.isArray(reactions) || !reactions.length) return null;
  const dedup = new Map();
  for (const r of reactions) {
    if (!r || !r.uid || !isValidReactionEmoji(r.emoji)) continue;
    const prev = dedup.get(r.uid);
    if (!prev || Number(r.updatedAtMs || 0) >= Number(prev.updatedAtMs || 0)) {
      dedup.set(r.uid, r);
    }
  }
  const list = [...dedup.values()];
  if (!list.length) return null;

  const grouped = new Map();
  for (const r of list) {
    const cur = grouped.get(r.emoji) || { emoji: r.emoji, count: 0, includesMe: false, earliest: Number.MAX_SAFE_INTEGER };
    cur.count += 1;
    if (r.uid === myUid) cur.includesMe = true;
    cur.earliest = Math.min(cur.earliest, Number(r.updatedAtMs || 0));
    grouped.set(r.emoji, cur);
  }
  const groups = [...grouped.values()].sort((a, b) => {
    if (b.count !== a.count) return b.count - a.count;
    if (a.earliest !== b.earliest) return a.earliest - b.earliest;
    return a.emoji.localeCompare(b.emoji);
  });

  const totalCount = list.length;
  const myReaction = list.find((r) => r.uid === myUid) || null;
  let displayText = '';
  if (groups.length === 1 && totalCount === 1) {
    displayText = groups[0].emoji;
  } else if (groups.length === 1) {
    displayText = `${groups[0].emoji} ${totalCount}`;
  } else if (totalCount === groups.length && groups.length <= 3) {
    displayText = groups.map((g) => g.emoji).join(' ');
  } else {
    displayText = `${groups.slice(0, 3).map((g) => g.emoji).join(' ')} ${totalCount}`;
  }
  return {
    groups,
    totalCount,
    hasMine: Boolean(myReaction),
    myEmoji: myReaction?.emoji || null,
    displayText
  };
}

export function applyOptimisticReaction(currentMap, {
  conv,
  msg,
  myUid,
  emoji,
  isBlockedByMe = false,
  hasBlockedMe = false,
  nowMs = Date.now()
}) {
  if (!canReactToMessage(conv, msg, isBlockedByMe, hasBlockedMe)) return null;
  const cleanUid = String(myUid || '').trim();
  const cleanEmoji = String(emoji || '').trim();
  if (!isSafeId(cleanUid, 128) || !isValidReactionEmoji(cleanEmoji)) return null;

  const nextMap = new Map(currentMap);
  const currentList = [...(currentMap.get(msg.msgId) || [])];
  const existing = currentList.find((r) => r.uid === cleanUid) || null;
  const others = currentList.filter((r) => r.uid !== cleanUid);

  if (existing && existing.emoji === cleanEmoji) {
    if (others.length) nextMap.set(msg.msgId, others);
    else nextMap.delete(msg.msgId);
    return {
      nextMap,
      previousReaction: existing,
      targetReaction: null,
      operation: 'delete'
    };
  }
  const nextReaction = {
    reactionId: reactionDocId(msg.msgId, cleanUid),
    convId: conv.convId,
    msgId: msg.msgId,
    uid: cleanUid,
    emoji: cleanEmoji,
    updatedAtMs: Math.max(0, Math.round(Number(nowMs) || Date.now()))
  };
  const nextList = [...others, nextReaction].sort((a, b) => Number(a.updatedAtMs || 0) - Number(b.updatedAtMs || 0));
  nextMap.set(msg.msgId, nextList);
  return {
    nextMap,
    previousReaction: existing,
    targetReaction: nextReaction,
    operation: 'upsert'
  };
}

export function createReactionMutationTracker() {
  const pendingCounts = new Map();
  const latestSeqByMsg = new Map();
  const confirmedSeqByMsg = new Map();
  const confirmedByMsg = new Map();

  return {
    begin(msgId, currentList, myUid) {
      const prevPending = pendingCounts.get(msgId) || 0;
      if (prevPending === 0) {
        const currentMine = (currentList || []).find((r) => r.uid === myUid) || null;
        confirmedByMsg.set(msgId, currentMine);
        confirmedSeqByMsg.set(msgId, 0);
      }
      pendingCounts.set(msgId, prevPending + 1);
      const nextSeq = (latestSeqByMsg.get(msgId) || 0) + 1;
      latestSeqByMsg.set(msgId, nextSeq);
      return nextSeq;
    },
    markSuccess(msgId, seq, confirmedReaction) {
      const prevConfirmedSeq = confirmedSeqByMsg.get(msgId) || 0;
      if (seq > prevConfirmedSeq) {
        confirmedSeqByMsg.set(msgId, seq);
        confirmedByMsg.set(msgId, confirmedReaction || null);
      }
    },
    shouldRollbackOnFailure(msgId, seq) {
      return latestSeqByMsg.get(msgId) === seq;
    },
    confirmedReactionFor(msgId) {
      return confirmedByMsg.get(msgId) || null;
    },
    finish(msgId) {
      const rem = (pendingCounts.get(msgId) || 1) - 1;
      if (rem <= 0) {
        pendingCounts.delete(msgId);
        confirmedByMsg.delete(msgId);
        confirmedSeqByMsg.delete(msgId);
      } else {
        pendingCounts.set(msgId, rem);
      }
    },
    pendingMsgIds() {
      return new Set(pendingCounts.keys());
    }
  };
}

export function rollbackOptimisticReaction(currentMap, msgId, uid, previousReaction) {
  const nextMap = new Map(currentMap);
  const others = (currentMap.get(msgId) || []).filter((r) => r.uid !== uid);
  if (!previousReaction) {
    if (others.length) nextMap.set(msgId, others);
    else nextMap.delete(msgId);
  } else {
    const restored = [...others, previousReaction].sort((a, b) => Number(a.updatedAtMs || 0) - Number(b.updatedAtMs || 0));
    nextMap.set(msgId, restored);
  }
  return nextMap;
}

export function mergeServerReactions(serverList, currentMap, pendingMsgIds, myUid) {
  const merged = groupReactionsByMsgId(serverList);
  if (!pendingMsgIds || !pendingMsgIds.size || !myUid) return merged;
  for (const msgId of pendingMsgIds) {
    const localMine = (currentMap.get(msgId) || []).find((r) => r.uid === myUid) || null;
    const serverOthers = (merged.get(msgId) || []).filter((r) => r.uid !== myUid);
    if (localMine) {
      merged.set(msgId, [...serverOthers, localMine].sort((a, b) => Number(a.updatedAtMs || 0) - Number(b.updatedAtMs || 0)));
    } else if (serverOthers.length) {
      merged.set(msgId, serverOthers);
    } else {
      merged.delete(msgId);
    }
  }
  return merged;
}

export async function fetchReactions(convId) {
  if (!isSafeId(convId, 260)) throw new Error('Geçersiz sohbet');
  const auth = await ensureFirebaseAuth();
  if (!auth?.idToken) throw new Error('Bağlantı yok');
  const docs = await listSubcollection(auth.idToken, `dm_conversations/${convId}/reactions`, DM_REACTIONS_PAGE_SIZE);
  return docs.map((d) => parseReactionDoc(d, convId)).filter(Boolean);
}

export function isHeartReactionEmoji(emoji) {
  const clean = String(emoji || '').trim().replace(/\uFE0F/g, '');
  return clean === '❤';
}

export function buildReactionConversationPreview(emoji, reactedToOwnMessage = false) {
  const cleanEmoji = String(emoji || '').trim();
  if (isHeartReactionEmoji(cleanEmoji)) {
    return reactedToOwnMessage ? '❤️ Bir mesajı beğendi' : '❤️ Mesajını beğendi';
  }
  return reactedToOwnMessage
    ? `Bir mesaja ${cleanEmoji} emojisini bıraktı`
    : `Mesajına ${cleanEmoji} emojisini bıraktı`;
}

export function formatDmConversationPreview(conv, myUid = '', lang = 'TR') {
  const isTr = lang !== 'EN';
  if (!conv) return isTr ? 'Sohbeti aç' : 'Open chat';
  if (conv.lastMessageType === 'deleted') {
    return isTr ? 'Bu mesaj silindi' : 'This message was deleted';
  }
  const raw = String(conv.lastMessageText || '').trim();
  if (raw) {
    const isMine = Boolean(myUid && conv.lastMessageSenderUid && conv.lastMessageSenderUid === myUid);
    if (raw === '❤️ Mesajını beğendi' || raw === '❤ Mesajını beğendi') {
      if (isMine) return isTr ? '❤️ Bir mesajı beğendin' : '❤️ You liked a message';
      return isTr ? '❤️ Mesajını beğendi' : '❤️ Liked your message';
    }
    if (raw === '❤️ Bir mesajı beğendi' || raw === '❤ Bir mesajı beğendi') {
      if (isMine) return isTr ? '❤️ Bir mesajı beğendin' : '❤️ You liked a message';
      return isTr ? '❤️ Bir mesajı beğendi' : '❤️ Liked a message';
    }
    const partnerEmojiMatch = raw.match(/^Mesajına (.+) emojisini bıraktı$/);
    if (partnerEmojiMatch && partnerEmojiMatch[1]) {
      const em = partnerEmojiMatch[1].trim();
      if (isMine) return isTr ? `Bir mesaja ${em} emojisini bıraktın` : `You reacted ${em} to a message`;
      return isTr ? `Mesajına ${em} emojisini bıraktı` : `Reacted ${em} to your message`;
    }
    const ownEmojiMatch = raw.match(/^Bir mesaja (.+) emojisini bıraktı$/);
    if (ownEmojiMatch && ownEmojiMatch[1]) {
      const em = ownEmojiMatch[1].trim();
      if (isMine) return isTr ? `Bir mesaja ${em} emojisini bıraktın` : `You reacted ${em} to a message`;
      return isTr ? `Bir mesaja ${em} emojisini bıraktı` : `Reacted ${em} to a message`;
    }
    if (!isTr) {
      if (raw.startsWith('Ödünç isteği:')) return `Borrow request:${raw.slice('Ödünç isteği:'.length)}`;
      if (raw.startsWith('Ödünç isteğini onayladı:')) return `Approved borrow request:${raw.slice('Ödünç isteğini onayladı:'.length)}`;
      if (raw.startsWith('Ödünç isteğini reddetti:')) return `Declined borrow request:${raw.slice('Ödünç isteğini reddetti:'.length)}`;
    }
    return raw;
  }
  if (conv.status === 'request') {
    return isTr ? 'Mesaj isteği' : 'Message request';
  }
  return isTr ? 'Sohbeti aç' : 'Open chat';
}

export async function upsertReaction(conv, msg, emoji, { isBlockedByMe = false, hasBlockedMe = false, nowMs = Date.now() } = {}) {
  if (!canReactToMessage(conv, msg, isBlockedByMe, hasBlockedMe)) {
    throw new Error('Bu mesaja tepki eklenemez');
  }
  const cleanEmoji = String(emoji || '').trim();
  if (!isValidReactionEmoji(cleanEmoji)) throw new Error('Geçersiz tepki');
  const auth = await ensureFirebaseAuth();
  if (!auth?.uid || !auth?.idToken) throw new Error('Bağlantı yok');
  const reaction = {
    reactionId: reactionDocId(msg.msgId, auth.uid),
    convId: conv.convId,
    msgId: msg.msgId,
    uid: auth.uid,
    emoji: cleanEmoji,
    updatedAtMs: Math.max(0, Math.round(Number(nowMs) || Date.now()))
  };
  if (!isSafeId(reaction.reactionId, 260)) throw new Error('Geçersiz tepki kimliği');
  const res = await fsReq(
    'PATCH',
    `${FS_BASE}/${encPath(`dm_conversations/${conv.convId}/reactions/${reaction.reactionId}`)}`,
    auth.idToken,
    { fields: reactionToFields(reaction) }
  );
  if (!res.ok) {
    const msgErr = res.status === 429
      ? 'Çok fazla istek (429). Biraz sonra tekrar dene.'
      : (res.status === 403 ? 'Bu mesaja tepki izni yok (403)' : `Tepki kaydedilemedi (${res.status})`);
    const err = new Error(msgErr);
    err.status = res.status;
    throw err;
  }
  // Bump conversation to top of inbox with Instagram-style reaction preview (best-effort)
  try {
    const latest = (await refreshConversation(conv.convId)) || conv;
    const bumpNow = Math.max(
      reaction.updatedAtMs || Date.now(),
      (Number(latest.updatedAtMs) || 0) + 1,
      (Number(latest.lastMessageAtMs) || 0) + 1
    );
    const preview = buildReactionConversationPreview(cleanEmoji, msg.senderUid === auth.uid);
    const updatedConv = {
      ...latest,
      lastMessageText: preview.slice(0, 200),
      lastMessageType: 'text',
      lastMessageSenderUid: auth.uid,
      lastMessageAtMs: bumpNow,
      uid1LastReadAtMs: latest.uid1 === auth.uid ? Math.max(Number(latest.uid1LastReadAtMs) || 0, bumpNow) : latest.uid1LastReadAtMs,
      uid2LastReadAtMs: latest.uid2 === auth.uid ? Math.max(Number(latest.uid2LastReadAtMs) || 0, bumpNow) : latest.uid2LastReadAtMs,
      updatedAtMs: Math.max(bumpNow, Number(latest.createdAtMs) || 0)
    };
    const bumpRes = await fsReq(
      'PATCH',
      `${FS_BASE}/${encPath(`dm_conversations/${latest.convId}`)}`,
      auth.idToken,
      { fields: convToFields(updatedConv) }
    );
    if (bumpRes.ok) {
      window.dispatchEvent(new Event('inbox-session-changed'));
    }
  } catch {
    // Reaction already succeeded; do not roll back if conversation bump fails transiently
  }
  return reaction;
}

export async function deleteReaction(conv, msg, { isBlockedByMe = false, hasBlockedMe = false } = {}) {
  if (!canReactToMessage(conv, msg, isBlockedByMe, hasBlockedMe)) {
    throw new Error('Bu mesajın tepkisi değiştirilemez');
  }
  const auth = await ensureFirebaseAuth();
  if (!auth?.uid || !auth?.idToken) throw new Error('Bağlantı yok');
  const reactionId = reactionDocId(msg.msgId, auth.uid);
  if (!isSafeId(reactionId, 260)) throw new Error('Geçersiz tepki kimliği');
  const res = await fsReq(
    'DELETE',
    `${FS_BASE}/${encPath(`dm_conversations/${conv.convId}/reactions/${reactionId}`)}`,
    auth.idToken
  );
  if (!res.ok && res.status !== 404) {
    const msgErr = res.status === 429
      ? 'Çok fazla istek (429). Biraz sonra tekrar dene.'
      : (res.status === 403 ? 'Tepki kaldırma izni yok (403)' : `Tepki kaldırılamadı (${res.status})`);
    const err = new Error(msgErr);
    err.status = res.status;
    throw err;
  }
}

const DM_PINS_PAGE_SIZE = 30;

export function canPinDmMessage(conv, msg, isBlockedByMe = false, hasBlockedMe = false) {
  if (!conv || !msg) return false;
  if (msg.isDeleted) return false;
  if (conv.status === 'declined') return false;
  if (isBlockedByMe || hasBlockedMe) return false;
  if (!isSafeId(conv.convId, 260) || !isSafeId(msg.msgId, 128)) return false;
  if (!VALID_DM_PIN_MSG_TYPES.has(String(msg.msgType || ''))) return false;
  return true;
}

export function buildDmPinPreviewText(msg, lang = 'TR') {
  const isTr = lang === 'TR';
  const clean = String(msg?.text || '').replace(/\s+/g, ' ').trim();
  if (clean) return clean.slice(0, 160);
  switch (msg?.msgType) {
    case 'photo': return isTr ? 'Fotoğraf' : 'Photo';
    case 'video': return 'Video';
    case 'audio': return isTr ? 'Sesli Mesaj' : 'Voice Message';
    case 'gif': return 'GIF';
    case 'shared_post': return isTr ? 'Paylaşılan Gönderi' : 'Shared Post';
    case 'post_reply': return isTr ? 'Gönderi Yanıtı' : 'Post Reply';
    case 'borrow_request': return isTr ? 'Ödünç İsteği' : 'Borrow Request';
    case 'borrow_response': return isTr ? 'Ödünç Yanıtı' : 'Borrow Response';
    default: return isTr ? 'Mesaj' : 'Message';
  }
}

export function buildDmPinActorName(profile, fallbackUid = '') {
  const display = String(profile?.displayName || '').replace(/\s+/g, ' ').trim();
  const user = normalizeUsername(profile?.username || '');
  const raw = display || (user ? `@${user}` : (fallbackUid || 'Kullanıcı'));
  return raw.slice(0, 50);
}

export function buildValidatedDmPin({
  pinId = '',
  convId,
  msgId,
  pinnedByUid,
  pinnedByName,
  previewText,
  msgType,
  durationKey,
  pinnedAtMs,
  expiresAtMs
}) {
  const cleanConvId = String(convId || '').trim();
  const cleanMsgId = String(msgId || '').trim();
  const cleanPinId = String(pinId || cleanMsgId).trim() || cleanMsgId;
  const cleanUid = String(pinnedByUid || '').trim();
  const cleanName = String(pinnedByName || '').replace(/\s+/g, ' ').trim().slice(0, 50);
  const cleanPreview = String(previewText || '').replace(/\s+/g, ' ').trim().slice(0, 160);
  const cleanMsgType = String(msgType || '').trim();
  const opt = getPinDurationOption(durationKey);
  const pMs = Math.trunc(Number(pinnedAtMs) || 0);
  const hasExp = expiresAtMs !== null && expiresAtMs !== undefined && expiresAtMs !== '';
  const eMs = hasExp ? Math.trunc(Number(expiresAtMs)) : -1;
  if (!isSafeId(cleanConvId, 260) || !isSafeId(cleanMsgId, 128) || !isSafeId(cleanUid, 128)) return null;
  if (cleanPinId !== cleanMsgId || !isSafeId(cleanPinId, 128)) return null;
  if (!VALID_DM_PIN_MSG_TYPES.has(cleanMsgType) || !opt) return null;
  if (!cleanName || !cleanPreview) return null;
  if (!Number.isFinite(pMs) || pMs <= 0) return null;
  if (opt.key === 'permanent') {
    if (eMs !== 0) return null;
  } else {
    if (!Number.isFinite(eMs) || eMs <= pMs) return null;
  }
  return {
    pinId: cleanPinId,
    convId: cleanConvId,
    msgId: cleanMsgId,
    pinnedByUid: cleanUid,
    pinnedByName: cleanName,
    previewText: cleanPreview,
    msgType: cleanMsgType,
    durationKey: opt.key,
    pinnedAtMs: pMs,
    expiresAtMs: eMs
  };
}

export function parseDmPinDoc(doc, fallbackConvId = '') {
  const f = doc?.fields;
  if (!f) return null;
  const idFromPath = String(doc?.name || '').split('/').pop() || '';
  const expField = f.expiresAtMs;
  const expiresAtMs = expField && 'integerValue' in expField ? Number(expField.integerValue) : -1;
  return buildValidatedDmPin({
    pinId: sVal(f, 'pinId') || idFromPath,
    convId: sVal(f, 'convId') || fallbackConvId,
    msgId: sVal(f, 'msgId') || idFromPath,
    pinnedByUid: sVal(f, 'pinnedByUid'),
    pinnedByName: sVal(f, 'pinnedByName') || 'Kullanıcı',
    previewText: sVal(f, 'previewText'),
    msgType: sVal(f, 'msgType'),
    durationKey: sVal(f, 'durationKey'),
    pinnedAtMs: nVal(f, 'pinnedAtMs'),
    expiresAtMs
  });
}

function dmPinToFields(pin) {
  return {
    pinId: fsStr(pin.pinId),
    convId: fsStr(pin.convId),
    msgId: fsStr(pin.msgId),
    pinnedByUid: fsStr(pin.pinnedByUid),
    pinnedByName: fsStr(pin.pinnedByName),
    previewText: fsStr(pin.previewText),
    msgType: fsStr(pin.msgType),
    durationKey: fsStr(pin.durationKey),
    pinnedAtMs: fsInt(pin.pinnedAtMs),
    expiresAtMs: fsInt(pin.expiresAtMs)
  };
}

export function filterActiveDmPins(pins = [], deletedMsgIds = new Set(), nowMs = Date.now()) {
  if (!Array.isArray(pins) || !pins.length) return [];
  const delSet = deletedMsgIds instanceof Set ? deletedMsgIds : new Set(deletedMsgIds || []);
  const dedup = new Map();
  for (const pin of pins) {
    if (!pin || !pin.msgId || delSet.has(pin.msgId)) continue;
    if (!isPinActive(pin, nowMs)) continue;
    const prev = dedup.get(pin.msgId);
    if (!prev || Number(pin.pinnedAtMs || 0) >= Number(prev.pinnedAtMs || 0)) {
      dedup.set(pin.msgId, pin);
    }
  }
  return [...dedup.values()].sort((a, b) => {
    const diff = Number(b.pinnedAtMs || 0) - Number(a.pinnedAtMs || 0);
    if (diff !== 0) return diff;
    return String(b.pinId || '').localeCompare(String(a.pinId || ''));
  });
}

export function resolveDmPinEvictions(activePins = [], targetMsgId, nowMs = Date.now()) {
  const cleanTarget = String(targetMsgId || '').trim();
  const active = filterActiveDmPins(activePins, new Set(), nowMs);
  if (active.some((p) => p.msgId === cleanTarget)) return [];
  if (active.length < MAX_DM_ACTIVE_PINS) return [];
  const evictCount = active.length - (MAX_DM_ACTIVE_PINS - 1);
  return [...active]
    .sort((a, b) => {
      const diff = Number(a.pinnedAtMs || 0) - Number(b.pinnedAtMs || 0);
      if (diff !== 0) return diff;
      return String(a.pinId || '').localeCompare(String(b.pinId || ''));
    })
    .slice(0, evictCount);
}

export async function fetchDmPins(convId) {
  if (!isSafeId(convId, 260)) throw new Error('Geçersiz sohbet');
  const auth = await ensureFirebaseAuth();
  if (!auth?.idToken) throw new Error('Bağlantı yok');
  const docs = await listSubcollection(auth.idToken, `dm_conversations/${convId}/pins`, DM_PINS_PAGE_SIZE);
  return docs.map((d) => parseDmPinDoc(d, convId)).filter(Boolean);
}

export async function pinDmMessage(conv, msg, {
  myProfile = null,
  durationKey = 'permanent',
  existingActivePins = [],
  isBlockedByMe = false,
  hasBlockedMe = false,
  lang = 'TR',
  nowMs = Date.now()
} = {}) {
  if (!canPinDmMessage(conv, msg, isBlockedByMe, hasBlockedMe)) {
    throw new Error('Bu mesaj sabitlenemez');
  }
  const auth = await ensureFirebaseAuth();
  if (!auth?.uid || !auth?.idToken) throw new Error('Bağlantı yok');
  const prof = myProfile || loadLocalProfile();
  const cleanNow = Math.max(1700000000001, Math.trunc(Number(nowMs) || Date.now()));
  const expiresAtMs = computePinExpiresAtMs(durationKey, cleanNow);
  const pin = buildValidatedDmPin({
    pinId: msg.msgId,
    convId: conv.convId,
    msgId: msg.msgId,
    pinnedByUid: auth.uid,
    pinnedByName: buildDmPinActorName(prof, auth.uid),
    previewText: buildDmPinPreviewText(msg, lang),
    msgType: msg.msgType,
    durationKey,
    pinnedAtMs: cleanNow,
    expiresAtMs
  });
  if (!pin) throw new Error('Geçersiz sabitleme bilgisi');

  const evictions = resolveDmPinEvictions(existingActivePins, msg.msgId, cleanNow);
  for (const oldPin of evictions) {
    const dRes = await fsReq(
      'DELETE',
      `${FS_BASE}/${encPath(`dm_conversations/${conv.convId}/pins/${oldPin.pinId}`)}`,
      auth.idToken
    );
    if (!dRes.ok && dRes.status !== 404) {
      const err = new Error(
        dRes.status === 429
          ? 'Çok fazla istek (429). Biraz sonra tekrar dene.'
          : (dRes.status === 403 ? 'Eski sabitleme kaldırılamadı (403)' : `Eski sabitleme kaldırılamadı (${dRes.status})`)
      );
      err.status = dRes.status;
      throw err;
    }
  }

  const res = await fsReq(
    'PATCH',
    `${FS_BASE}/${encPath(`dm_conversations/${conv.convId}/pins/${pin.pinId}`)}`,
    auth.idToken,
    { fields: dmPinToFields(pin) }
  );
  if (!res.ok) {
    const err = new Error(
      res.status === 429
        ? 'Çok fazla istek (429). Biraz sonra tekrar dene.'
        : (res.status === 403 ? 'Bu mesajı sabitleme izni yok (403)' : `Mesaj sabitlenemedi (${res.status})`)
    );
    err.status = res.status;
    throw err;
  }
  trackFeature('dm_pin', pin.durationKey);
  return { pin, evictedPinIds: evictions.map((p) => p.pinId) };
}

export async function unpinDmMessage(convId, msgId) {
  if (!isSafeId(convId, 260) || !isSafeId(msgId, 128)) throw new Error('Geçersiz sabitleme kimliği');
  const auth = await ensureFirebaseAuth();
  if (!auth?.idToken) throw new Error('Bağlantı yok');
  const res = await fsReq(
    'DELETE',
    `${FS_BASE}/${encPath(`dm_conversations/${convId}/pins/${msgId}`)}`,
    auth.idToken
  );
  if (!res.ok && res.status !== 404) {
    const err = new Error(
      res.status === 429
        ? 'Çok fazla istek (429). Biraz sonra tekrar dene.'
        : (res.status === 403 ? 'Sabitleme kaldırma izni yok (403)' : `Sabitleme kaldırılamadı (${res.status})`)
    );
    err.status = res.status;
    throw err;
  }
}
