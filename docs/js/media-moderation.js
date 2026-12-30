// Fail-Closed Edge Visual & Video-Frame Moderation Client (Web/PWA)
// 1:1 parity with Android MediaModerationClient.kt and moderation-worker/src/index.js.

import { localizedText } from './constants.js';
import { trackFeature } from './analytics.js';

export const DEFAULT_MODERATION_ENDPOINT = 'https://dolabim-moderation.dolabim-api.workers.dev/moderate';
export const MAX_IMAGES_PER_BATCH = 4;
export const SCAN_MAX_SIDE_PX = 512;
export const SCAN_JPEG_QUALITY = 0.72;
export const SCAN_MAX_DATA_URI_CHARS = 450_000; // <= ~335 KB decoded (Worker cap is 350 KB)
export const MODERATION_TIMEOUT_MS = 15_000;
export const TRANSIENT_RETRY_DELAY_MS = 800;
export const TRANSIENT_RETRY_HTTP_STATUSES = new Set([502, 503, 504]);
export const VIDEO_FRAME_RATIOS = Object.freeze([0.10, 0.50, 0.85]);

export const POLICY_REJECTION_REASONS = new Set([
  'nudity',
  'violence',
  'hate_or_weapon',
  'child_safety',
  'graphic',
  'safety_blocked'
]);

const DATA_URI_IMAGE_RE = /^data:image\/(?:jpeg|jpg|png|webp|gif);base64,[A-Za-z0-9+/=\r\n\s]+$/i;

// Session-only in-memory digest cache (never persisted to localStorage) to avoid
// rescanning already-verified images on repeated bio/profile metadata edits.
const sessionApprovedDigests = new Map(); // uid -> Set<string>

export class MediaModerationError extends Error {
  constructor(message, { code = 'service_unavailable', reason = 'service_unavailable', status = 0 } = {}) {
    super(message);
    this.name = 'MediaModerationError';
    this.code = code;
    this.reason = reason;
    this.status = status;
  }
}

export function getModerationStatusLabel(lang = 'TR') {
  return localizedText(
    lang,
    'İçerik güvenlik kontrolünden geçiriliyor...',
    'Checking media safety...'
  );
}

export function getPolicyRejectionMessage(lang = 'TR') {
  return localizedText(
    lang,
    'Bu görsel topluluk kurallarına aykırı içerik barındırdığı için yüklenemedi.',
    'This media could not be uploaded because it violates our community guidelines.'
  );
}

export function getServiceUnavailableMessage(lang = 'TR') {
  return localizedText(
    lang,
    'Güvenlik kontrolü tamamlanamadığı için görsel yüklenemedi. İnternet bağlantını kontrol edip tekrar dene.',
    'Media could not be uploaded because the safety check could not be completed. Please check your connection and try again.'
  );
}

export function clearMediaModerationSessionCache() {
  sessionApprovedDigests.clear();
}

if (typeof window !== 'undefined' && typeof window.addEventListener === 'function') {
  window.addEventListener('dolabim-auth-account-changed', () => {
    clearMediaModerationSessionCache();
  });
}

function quickDigest(str) {
  const s = String(str || '');
  let h1 = 0x811c9dc5;
  let h2 = 0x9e3779b9;
  for (let i = 0; i < s.length; i += 1) {
    const c = s.charCodeAt(i);
    h1 = Math.imul(h1 ^ c, 16777619) >>> 0;
    h2 = Math.imul(h2 ^ ((c + i) & 0xff), 2246822519) >>> 0;
  }
  return `${s.length}:${h1.toString(16)}:${h2.toString(16)}`;
}

function isApprovedInSession(uid, dataUrl) {
  const cleanUid = String(uid || '').trim();
  if (!cleanUid || !dataUrl) return false;
  return sessionApprovedDigests.get(cleanUid)?.has(quickDigest(dataUrl)) === true;
}

function markApprovedInSession(uid, dataUrls) {
  const cleanUid = String(uid || '').trim();
  if (!cleanUid || !Array.isArray(dataUrls) || !dataUrls.length) return;
  let set = sessionApprovedDigests.get(cleanUid);
  if (!set) {
    set = new Set();
    sessionApprovedDigests.set(cleanUid, set);
  }
  for (const url of dataUrls) {
    if (url) set.add(quickDigest(url));
  }
  if (set.size > 400) {
    const trimmed = [...set].slice(-250);
    sessionApprovedDigests.set(cleanUid, new Set(trimmed));
  }
}

// ==================== Video Timestamp Calculation (1:1 with Android) ====================

export function computeVideoSampleTimesSec(durationSec) {
  const dur = Number(durationSec);
  if (!Number.isFinite(dur) || dur <= 0.05) {
    return [0.05, 0.25, 0.50];
  }
  const maxSafe = Math.max(0.05, dur - 0.05);
  return VIDEO_FRAME_RATIOS.map((ratio) => {
    const raw = dur * ratio;
    const clamped = Math.max(0, Math.min(maxSafe, raw));
    return Math.round(clamped * 1000) / 1000;
  });
}

// ==================== Client-Side Lightweight 512px Scan Copy ====================

function loadImageElement(src) {
  return new Promise((resolve, reject) => {
    const img = new Image();
    img.onload = () => resolve(img);
    img.onerror = () => reject(new Error('Image decode failed'));
    img.src = src;
  });
}

export async function prepareImageForModeration(dataUrl, { maxSide = SCAN_MAX_SIDE_PX, quality = SCAN_JPEG_QUALITY } = {}) {
  const raw = String(dataUrl || '').trim();
  if (!raw || !DATA_URI_IMAGE_RE.test(raw)) {
    throw new Error('Invalid image data URI');
  }
  if (typeof document === 'undefined') {
    // Non-DOM test environment passthrough if already compact
    if (raw.length <= SCAN_MAX_DATA_URI_CHARS) return raw;
    throw new Error('Image exceeds moderation size limit');
  }

  const img = await loadImageElement(raw);
  const srcW = img.naturalWidth || img.width || 0;
  const srcH = img.naturalHeight || img.height || 0;
  if (srcW <= 0 || srcH <= 0) {
    throw new Error('Invalid image dimensions');
  }

  const scale = Math.min(1, maxSide / Math.max(srcW, srcH));
  const targetW = Math.max(1, Math.round(srcW * scale));
  const targetH = Math.max(1, Math.round(srcH * scale));

  const canvas = document.createElement('canvas');
  canvas.width = targetW;
  canvas.height = targetH;
  const ctx = canvas.getContext('2d');
  if (!ctx) throw new Error('Canvas context unavailable');
  ctx.fillStyle = '#FFFFFF';
  ctx.fillRect(0, 0, targetW, targetH);
  ctx.drawImage(img, 0, 0, targetW, targetH);

  const qualities = [quality, 0.60, 0.48, 0.38];
  for (const q of qualities) {
    const encoded = canvas.toDataURL('image/jpeg', q);
    if (encoded && encoded.length <= SCAN_MAX_DATA_URI_CHARS && DATA_URI_IMAGE_RE.test(encoded)) {
      return encoded;
    }
  }
  throw new Error('Could not encode moderation thumbnail within size budget');
}

// ==================== Video Multi-Frame Extractor (10%, 50%, 85%) ====================

function seekVideoTo(video, targetSec, timeoutMs = 4000) {
  return new Promise((resolve) => {
    let settled = false;
    const finish = (ok) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      video.removeEventListener('seeked', onSeeked);
      video.removeEventListener('error', onError);
      resolve(ok);
    };
    const onSeeked = () => finish(true);
    const onError = () => finish(false);
    const timer = setTimeout(() => finish(false), timeoutMs);
    video.addEventListener('seeked', onSeeked);
    video.addEventListener('error', onError);
    try {
      video.currentTime = targetSec;
    } catch {
      finish(false);
    }
  });
}

function captureVideoFrameToJpeg(video, maxSide = SCAN_MAX_SIDE_PX, quality = SCAN_JPEG_QUALITY) {
  const vw = video.videoWidth || 0;
  const vh = video.videoHeight || 0;
  if (vw <= 0 || vh <= 0) return '';
  const scale = Math.min(1, maxSide / Math.max(vw, vh));
  const w = Math.max(1, Math.round(vw * scale));
  const h = Math.max(1, Math.round(vh * scale));
  const canvas = document.createElement('canvas');
  canvas.width = w;
  canvas.height = h;
  const ctx = canvas.getContext('2d');
  if (!ctx) return '';
  ctx.fillStyle = '#000000';
  ctx.fillRect(0, 0, w, h);
  ctx.drawImage(video, 0, 0, w, h);
  const encoded = canvas.toDataURL('image/jpeg', quality);
  return encoded && encoded.length <= SCAN_MAX_DATA_URI_CHARS ? encoded : canvas.toDataURL('image/jpeg', 0.5);
}

export async function extractVideoModerationFrames(videoFile, { posterBase64 = '' } = {}) {
  if (!videoFile || typeof document === 'undefined' || typeof URL === 'undefined') {
    return [];
  }
  const objUrl = URL.createObjectURL(videoFile);
  const video = document.createElement('video');
  video.muted = true;
  video.playsInline = true;
  video.preload = 'auto';
  video.src = objUrl;

  try {
    const loaded = await new Promise((resolve) => {
      let settled = false;
      const done = (ok) => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        video.removeEventListener('loadeddata', onReady);
        video.removeEventListener('canplay', onReady);
        video.removeEventListener('error', onErr);
        resolve(ok);
      };
      const onReady = () => done(true);
      const onErr = () => done(false);
      const timer = setTimeout(() => done(false), 7000);
      video.addEventListener('loadeddata', onReady);
      video.addEventListener('canplay', onReady);
      video.addEventListener('error', onErr);
      try { video.load(); } catch { done(false); }
    });

    if (!loaded || !video.videoWidth || !video.videoHeight) {
      return [];
    }

    const durationSec = Number.isFinite(video.duration) && video.duration > 0 ? video.duration : 0;
    const sampleTimes = computeVideoSampleTimesSec(durationSec);
    const frames = [];

    for (const targetSec of sampleTimes) {
      const ok = await seekVideoTo(video, targetSec);
      const frame = captureVideoFrameToJpeg(video);
      if (ok && frame) {
        frames.push(frame);
      } else if (frame && frames.length === 0) {
        frames.push(frame);
      }
    }

    // Include poster as 4th image in the same single batch if provided
    if (posterBase64 && frames.length < MAX_IMAGES_PER_BATCH) {
      try {
        const posterThumb = await prepareImageForModeration(posterBase64);
        if (posterThumb) frames.push(posterThumb);
      } catch {
        // If poster is malformed, still require valid extracted frames
      }
    }

    return frames.slice(0, MAX_IMAGES_PER_BATCH);
  } finally {
    try {
      video.pause();
      video.removeAttribute('src');
      video.load();
    } catch {}
    try { URL.revokeObjectURL(objUrl); } catch {}
  }
}

// ==================== Core Fail-Closed Worker Call ====================

export function parseModerationHttpResponse(status, json, lang = 'TR') {
  if (status < 200 || status >= 300 || !json || typeof json !== 'object' || typeof json.allowed !== 'boolean') {
    return {
      allowed: false,
      code: 'service_unavailable',
      reason: String(json?.reason || 'service_unavailable'),
      message: getServiceUnavailableMessage(lang)
    };
  }

  if (json.allowed === true) {
    return {
      allowed: true,
      code: 'clean',
      reason: 'clean',
      message: ''
    };
  }

  const reason = String(json.reason || '').trim().toLowerCase();
  if (POLICY_REJECTION_REASONS.has(reason)) {
    return {
      allowed: false,
      code: 'policy_rejected',
      reason,
      message: getPolicyRejectionMessage(lang)
    };
  }

  return {
    allowed: false,
    code: 'service_unavailable',
    reason: reason || 'service_unavailable',
    message: getServiceUnavailableMessage(lang)
  };
}

function defaultSleep(ms) {
  const delayMs = Math.max(0, Number(ms) || 0);
  if (delayMs === 0) return Promise.resolve();
  return new Promise((resolve) => setTimeout(resolve, delayMs));
}

export function isTransientModerationStatus(status) {
  return TRANSIENT_RETRY_HTTP_STATUSES.has(Number(status));
}

async function sendModerationBatch({
  preparedImages,
  context = 'post',
  text = '',
  idToken = '',
  lang = 'TR',
  endpoint = DEFAULT_MODERATION_ENDPOINT,
  fetchImpl = globalThis.fetch,
  retryDelayMs = TRANSIENT_RETRY_DELAY_MS,
  sleepImpl = defaultSleep
}) {
  const cleanToken = String(idToken || '').trim();
  if (!cleanToken) {
    throw new MediaModerationError(getServiceUnavailableMessage(lang), {
      code: 'service_unavailable',
      reason: 'missing_auth_token',
      status: 401
    });
  }

  if (!Array.isArray(preparedImages) || preparedImages.length === 0 || preparedImages.length > MAX_IMAGES_PER_BATCH) {
    throw new MediaModerationError(getServiceUnavailableMessage(lang), {
      code: 'service_unavailable',
      reason: 'invalid_batch_size',
      status: 400
    });
  }

  const requestPayload = JSON.stringify({
    images: preparedImages,
    context: String(context || 'post').trim().toLowerCase(),
    text: String(text || '').trim().slice(0, 1000)
  });

  for (let attempt = 0; attempt < 2; attempt += 1) {
    const controller = typeof AbortController !== 'undefined' ? new AbortController() : null;
    const timer = controller ? setTimeout(() => controller.abort(), MODERATION_TIMEOUT_MS) : null;

    let res;
    try {
      res = await fetchImpl(endpoint, {
        method: 'POST',
        headers: {
          Authorization: `Bearer ${cleanToken}`,
          'Content-Type': 'application/json; charset=UTF-8'
        },
        body: requestPayload,
        ...(controller ? { signal: controller.signal } : {})
      });
    } catch {
      if (timer) clearTimeout(timer);
      if (attempt === 0) {
        await sleepImpl(retryDelayMs);
        continue;
      }
      throw new MediaModerationError(getServiceUnavailableMessage(lang), {
        code: 'service_unavailable',
        reason: 'network_error',
        status: 0
      });
    } finally {
      if (timer) clearTimeout(timer);
    }

    if (attempt === 0 && isTransientModerationStatus(res.status)) {
      await sleepImpl(retryDelayMs);
      continue;
    }

    let json = null;
    try {
      const rawText = await res.text();
      json = rawText ? JSON.parse(rawText) : null;
    } catch {
      json = null;
    }

    const verdict = parseModerationHttpResponse(res.status, json, lang);
    if (!verdict.allowed) {
      if (verdict.code === 'policy_rejected') {
        trackFeature('media_moderation_block', verdict.reason);
      }
      throw new MediaModerationError(verdict.message, {
        code: verdict.code,
        reason: verdict.reason,
        status: res.status
      });
    }
    trackFeature('media_moderation_pass', context);
    return verdict;
  }

  throw new MediaModerationError(getServiceUnavailableMessage(lang), {
    code: 'service_unavailable',
    reason: 'service_unavailable',
    status: 0
  });
}

// ==================== Public High-Level Moderation Gates ====================

/**
 * Moderates 1..N image data URLs (downscaled to 512px JPEG 0.72) in batches of max 4.
 * Strictly FAIL-CLOSED: throws MediaModerationError on policy violation OR any network/server failure.
 */
export async function moderateImagesForCloudUpload({
  images = [],
  context = 'post',
  text = '',
  idToken = '',
  uid = '',
  lang = 'TR',
  onStatus = null,
  skipSessionCache = false,
  endpoint = DEFAULT_MODERATION_ENDPOINT,
  fetchImpl = globalThis.fetch,
  prepareImageImpl = prepareImageForModeration,
  retryDelayMs = TRANSIENT_RETRY_DELAY_MS,
  sleepImpl = defaultSleep
} = {}) {
  const validInputs = (Array.isArray(images) ? images : []).filter((u) => typeof u === 'string' && u.trim().length > 0);
  if (validInputs.length === 0) {
    return { allowed: true, checkedCount: 0 };
  }

  const toScan = skipSessionCache || !uid
    ? validInputs
    : validInputs.filter((img) => !isApprovedInSession(uid, img));

  if (toScan.length === 0) {
    return { allowed: true, checkedCount: 0, cached: true };
  }

  onStatus?.(getModerationStatusLabel(lang));

  const prepared = [];
  for (const rawImg of toScan) {
    try {
      const thumb = await prepareImageImpl(rawImg);
      if (!thumb) throw new Error('Empty scan image');
      prepared.push(thumb);
    } catch {
      throw new MediaModerationError(getServiceUnavailableMessage(lang), {
        code: 'service_unavailable',
        reason: 'image_prepare_failed',
        status: 0
      });
    }
  }

  for (let i = 0; i < prepared.length; i += MAX_IMAGES_PER_BATCH) {
    const batch = prepared.slice(i, i + MAX_IMAGES_PER_BATCH);
    await sendModerationBatch({
      preparedImages: batch,
      context,
      text,
      idToken,
      lang,
      endpoint,
      fetchImpl,
      retryDelayMs,
      sleepImpl
    });
  }

  if (uid) {
    markApprovedInSession(uid, toScan);
  }

  return { allowed: true, checkedCount: prepared.length };
}

/**
 * Extracts 3 frames (10%, 50%, 85%) + optional posterBase64 from a video File and
 * sends them in a single moderation batch. Strictly FAIL-CLOSED if frames cannot be extracted.
 */
export async function moderateVideoForCloudUpload({
  videoFile,
  posterBase64 = '',
  text = '',
  idToken = '',
  lang = 'TR',
  onStatus = null,
  endpoint = DEFAULT_MODERATION_ENDPOINT,
  fetchImpl = globalThis.fetch,
  extractFramesImpl = extractVideoModerationFrames,
  retryDelayMs = TRANSIENT_RETRY_DELAY_MS,
  sleepImpl = defaultSleep
} = {}) {
  onStatus?.(getModerationStatusLabel(lang));

  let frames = [];
  try {
    frames = await extractFramesImpl(videoFile, { posterBase64 });
  } catch {
    frames = [];
  }

  if (!Array.isArray(frames) || frames.length === 0) {
    throw new MediaModerationError(getServiceUnavailableMessage(lang), {
      code: 'service_unavailable',
      reason: 'video_frame_extraction_failed',
      status: 0
    });
  }

  await sendModerationBatch({
    preparedImages: frames.slice(0, MAX_IMAGES_PER_BATCH),
    context: 'video_frames',
    text,
    idToken,
    lang,
    endpoint,
    fetchImpl,
    retryDelayMs,
    sleepImpl
  });

  return { allowed: true, checkedCount: Math.min(frames.length, MAX_IMAGES_PER_BATCH) };
}
