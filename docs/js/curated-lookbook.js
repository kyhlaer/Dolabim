// Read-only Firestore REST client & persistent version-controlled IndexedDB cache for live curated_outfits lookbook.
// 1:1 parity with Android CuratedLookbookService.kt.

import { GARMENT_COLORS } from './constants.js';
import { ensureFirebaseAuth } from './analytics.js';
import {
  VERIFIED_MEN_LOOKS,
  VERIFIED_WOMEN_LOOKS,
  VERIFIED_UNISEX_LOOKS,
  INSPIRATION_CATEGORIES
} from './lookbook-data.js';
import { isSafeLookbookImageSource, sanitizeHexColor } from './security.js';

const FIREBASE_PROJECT_ID = 'dolabim-stats';
const FS_BASE = `https://firestore.googleapis.com/v1/projects/${FIREBASE_PROJECT_ID}/databases/(default)/documents`;
const FS_RUN_QUERY_URL = `${FS_BASE}:runQuery`;
const FS_CATALOG_META_URL = `${FS_BASE}/curated_catalog_meta/current`;
const COLLECTION_ID = 'curated_outfits';
export const CURATED_QUERY_LIMIT = 500;

const IDB_NAME = 'dolabim_lookbook_cache_v1';
const IDB_VERSION = 1;
const IDB_STORE = 'cache';
const IDB_KEY = 'curated_outfits_v1';
const LS_FALLBACK_KEY = 'dolabim_curated_lookbook_cache_v1';

const COLOR_MAP = new Map(GARMENT_COLORS.map((c) => [c.id, c]));
const COLOR_RGB_LIST = GARMENT_COLORS.map((c) => {
  const hex = String(c.hex || '#1A1A19').replace('#', '');
  const n = Number.parseInt(hex, 16) || 0;
  return { id: c.id, r: (n >> 16) & 255, g: (n >> 8) & 255, b: n & 255 };
});

let memCache = null;
let metaCheckedThisSession = false;
let inFlightLoadPromise = null;

function normalizeCatalogVersion(raw) {
  if (typeof raw === 'number') {
    return Number.isFinite(raw) && raw >= 0 && Math.floor(raw) === raw && Number.isSafeInteger(raw) ? raw : 0;
  }
  if (typeof raw === 'string') {
    const t = raw.trim();
    if (/^\d+$/.test(t)) {
      const n = Number.parseInt(t, 10);
      if (Number.isSafeInteger(n) && n >= 0) return n;
    }
  }
  return 0;
}

export function isMetaCheckedThisSession() {
  return metaCheckedThisSession;
}

export function resetLookbookSessionStateForTest() {
  metaCheckedThisSession = false;
  inFlightLoadPromise = null;
  memCache = null;
}

export function buildCuratedOutfitsQueryPayload() {
  return {
    structuredQuery: {
      from: [{ collectionId: COLLECTION_ID }],
      where: {
        fieldFilter: {
          field: { fieldPath: 'isHidden' },
          op: 'EQUAL',
          value: { booleanValue: false }
        }
      },
      limit: CURATED_QUERY_LIMIT
    }
  };
}

export function parseStyleTag(raw) {
  const norm = String(raw || '').trim().toLowerCase().replace(/[-\s]+/g, '_');
  switch (norm) {
    case 'smart_casual':
    case 'old_money':
    case 'oldmoney':
    case 'smart':
    case 'classic':
    case 'business_casual':
      return 'SMART_CASUAL';
    case 'minimal':
    case 'minimalist':
    case 'clean':
    case 'casual':
    case 'daily':
    case 'gunluk':
    case 'günlük':
    case 'basic':
      return 'MINIMALIST';
    case 'streetwear':
    case 'street':
    case 'urban':
      return 'STREETWEAR';
    case 'vintage':
    case 'vintage_y2k':
    case 'y2k':
    case 'retro':
    case '90s':
      return 'VINTAGE_Y2K';
    case 'sport':
    case 'sporty':
    case 'sporty_chic':
    case 'athleisure':
    case 'athletic':
      return 'SPORTY_CHIC';
    case 'evening':
    case 'evening_date':
    case 'date':
    case 'night':
    case 'formal':
    case 'chic':
      return 'EVENING_DATE';
    default:
      return 'MINIMALIST';
  }
}

export function parseSeason(raw) {
  const norm = String(raw || '')
    .trim()
    .toLowerCase()
    .replace(/ı/g, 'i')
    .replace(/ş/g, 's')
    .replace(/ö/g, 'o')
    .replace(/ü/g, 'u')
    .replace(/ç/g, 'c')
    .replace(/ğ/g, 'g')
    .replace(/[-\s]+/g, '_');
  switch (norm) {
    case 'ilkbahar':
    case 'spring':
      return 'SPRING';
    case 'yaz':
    case 'summer':
      return 'SUMMER';
    case 'sonbahar':
    case 'autumn':
    case 'fall':
      return 'AUTUMN';
    case 'kis':
    case 'winter':
      return 'WINTER';
    case 'dort_mevsim':
    case 'all':
    case 'all_seasons':
    case 'all_season':
    case '4_mevsim':
      return 'ALL';
    default:
      return 'ALL';
  }
}

export function parseGenderOrNull(raw) {
  const norm = String(raw || '').trim().toLowerCase().replace(/ı/g, 'i').replace(/ş/g, 's');
  if (norm === 'kadin' || norm === 'women' || norm === 'woman' || norm === 'female') {
    return { gender: 'WOMEN', isUnisex: false };
  }
  if (norm === 'erkek' || norm === 'men' || norm === 'man' || norm === 'male') {
    return { gender: 'MEN', isUnisex: false };
  }
  if (norm === 'unisex' || norm === 'all' || norm === 'both') {
    return { gender: 'MEN', isUnisex: true };
  }
  return null;
}

export function parseGender(raw) {
  return parseGenderOrNull(raw) || { gender: 'MEN', isUnisex: true };
}

function nearestGarmentColorId(hexStr) {
  const clean = sanitizeHexColor(hexStr, '').replace('#', '');
  if (clean.length !== 6) return 'BLACK';
  const n = Number.parseInt(clean, 16);
  const r = (n >> 16) & 255;
  const g = (n >> 8) & 255;
  const b = n & 255;
  let best = 'BLACK';
  let bestDist = Infinity;
  for (const c of COLOR_RGB_LIST) {
    const d = Math.abs(r - c.r) + Math.abs(g - c.g) + Math.abs(b - c.b);
    if (d < bestDist) {
      bestDist = d;
      best = c.id;
    }
  }
  return best;
}

function fsStr(fields, key) {
  return String(fields?.[key]?.stringValue ?? '').trim();
}

function fsIntOrNull(fields, key) {
  const obj = fields?.[key];
  if (!obj || typeof obj !== 'object') return null;
  if ('integerValue' in obj && obj.integerValue !== null && obj.integerValue !== undefined) {
    const n = Number.parseInt(String(obj.integerValue).trim(), 10);
    return Number.isFinite(n) ? n : null;
  }
  if ('doubleValue' in obj && obj.doubleValue !== null && obj.doubleValue !== undefined) {
    const d = Number(obj.doubleValue);
    return Number.isFinite(d) ? Math.trunc(d) : null;
  }
  return null;
}

function fsBoolOrNull(fields, key) {
  const obj = fields?.[key];
  if (obj && typeof obj === 'object' && 'booleanValue' in obj && typeof obj.booleanValue === 'boolean') {
    return obj.booleanValue;
  }
  return null;
}

function fsStrArr(fields, key) {
  const vals = fields?.[key]?.arrayValue?.values;
  if (!Array.isArray(vals)) return [];
  return vals.map((v) => String(v?.stringValue ?? '').trim()).filter(Boolean);
}

function fsPiecesList(fields) {
  const piecesObj = fields?.pieces;
  if (!piecesObj || typeof piecesObj !== 'object') return [];
  const mapFields = piecesObj?.mapValue?.fields;
  if (mapFields && typeof mapFields === 'object') {
    const out = [];
    for (const k of ['top', 'bottom', 'outerwear', 'shoes']) {
      const v = fsStr(mapFields, k);
      if (v) out.push(v);
    }
    if (out.length > 0) return out;
  }
  const vals = piecesObj?.arrayValue?.values;
  if (Array.isArray(vals)) {
    return vals.map((v) => String(v?.stringValue ?? '').trim()).filter(Boolean);
  }
  return [];
}

function defaultPaletteText(paletteColors, category, isEn) {
  if (paletteColors.length > 0) {
    return paletteColors
      .slice(0, 3)
      .map((id) => {
        const meta = COLOR_MAP.get(id);
        return meta ? (isEn ? meta.en : meta.tr) : id;
      })
      .join(' + ');
  }
  const cat = INSPIRATION_CATEGORIES.find((c) => c.id === category);
  return cat ? (isEn ? cat.en : cat.tr) : category;
}

export function parseCuratedOutfitDocument(doc) {
  if (!doc || typeof doc !== 'object') return null;
  const fields = doc.fields;
  if (!fields || typeof fields !== 'object') return null;

  // Enforce required 14 schema fields cleanly
  const isHidden = fsBoolOrNull(fields, 'isHidden');
  if (isHidden === null || isHidden === true) return null;

  const outfitId = fsStr(fields, 'outfitId').slice(0, 80);
  if (!outfitId) return null;

  const photoRaw = fsStr(fields, 'photoBase64');
  if (!isSafeLookbookImageSource(photoRaw)) return null;

  const trTitle = fsStr(fields, 'title').slice(0, 140);
  if (!trTitle) return null;
  const enTitle = (fsStr(fields, 'enTitle') || trTitle).slice(0, 140);

  if (!('description' in fields)) return null;
  const trTip = fsStr(fields, 'description').slice(0, 400);
  const enTip = (fsStr(fields, 'enDescription') || trTip).slice(0, 400);

  const rawStyleTag = fsStr(fields, 'styleTag').slice(0, 40);
  if (!rawStyleTag) return null;
  const category = parseStyleTag(rawStyleTag);

  const rawSeason = fsStr(fields, 'season');
  if (!rawSeason) return null;
  const season = parseSeason(rawSeason);

  const parsedGender = parseGenderOrNull(fsStr(fields, 'gender'));
  if (!parsedGender) return null;
  const { gender, isUnisex } = parsedGender;

  const rawMin = fsIntOrNull(fields, 'minTempC');
  const rawMax = fsIntOrNull(fields, 'maxTempC');
  if (rawMin === null || rawMax === null) return null;
  const minTempC = Math.max(-40, Math.min(55, Math.min(rawMin, rawMax)));
  const maxTempC = Math.max(-40, Math.min(55, Math.max(rawMin, rawMax)));

  const trPieces = fsPiecesList(fields);
  const enPiecesRaw = fsStrArr(fields, 'enPieces');
  const enPieces = enPiecesRaw.length > 0 ? enPiecesRaw : trPieces;
  if (trPieces.length === 0 && enPieces.length === 0) return null;

  const sortOrder = fsIntOrNull(fields, 'sortOrder');
  if (sortOrder === null) return null;
  const createdAtMs = fsIntOrNull(fields, 'createdAtMs');
  const updatedAtMs = fsIntOrNull(fields, 'updatedAtMs');
  if (createdAtMs === null || updatedAtMs === null) return null;

  const rawDots = fsStrArr(fields, 'colorDots')
    .map((h) => sanitizeHexColor(h, ''))
    .filter((h) => /^#[0-9A-F]{6}$/.test(h));
  const rawPaletteColors = [...new Set(
    fsStrArr(fields, 'paletteColors')
      .map((c) => c.toUpperCase().replace(/[-\s]+/g, '_'))
      .filter((c) => COLOR_MAP.has(c))
  )];

  const paletteColors = rawPaletteColors.length > 0
    ? rawPaletteColors
    : rawDots.length > 0
      ? [...new Set(rawDots.map(nearestGarmentColorId))]
      : ['BLACK', 'ECRU'];

  const colorDots = rawDots.length > 0
    ? rawDots
    : paletteColors.slice(0, 4).map((c) => COLOR_MAP.get(c)?.hex || '#1A1A19');

  const trPalette = (fsStr(fields, 'trPalette') || defaultPaletteText(paletteColors, category, false)).slice(0, 120);
  const enPalette = (fsStr(fields, 'enPalette') || defaultPaletteText(paletteColors, category, true)).slice(0, 120);

  const rawHarmony = fsIntOrNull(fields, 'harmonyPercent');
  const harmonyPercent = Math.max(50, Math.min(99, rawHarmony !== null ? rawHarmony : 91));
  const sourceId = fsStr(fields, 'sourceId').slice(0, 80);

  return {
    id: outfitId,
    imageUrl: photoRaw,
    category,
    gender,
    isUnisex,
    season,
    harmonyPercent,
    trTitle,
    enTitle,
    trPalette,
    enPalette,
    trPieces: trPieces.length > 0 ? trPieces : enPieces,
    enPieces,
    trTip,
    enTip,
    colorDots,
    paletteColors,
    minTempC,
    maxTempC,
    sortOrder,
    createdAtMs,
    updatedAtMs,
    sourceId,
    rawStyleTag
  };
}

export function sortCuratedItems(items) {
  return [...items].sort((a, b) => {
    const so = (Number(a.sortOrder) || 0) - (Number(b.sortOrder) || 0);
    if (so !== 0) return so;
    const upd = (Number(b.updatedAtMs) || 0) - (Number(a.updatedAtMs) || 0);
    if (upd !== 0) return upd;
    const idA = String(a.id || '');
    const idB = String(b.id || '');
    return idA < idB ? -1 : idA > idB ? 1 : 0;
  });
}

export function parseCuratedOutfitsRunQueryResponse(rows) {
  if (!Array.isArray(rows) || rows.length === 0) {
    return { validResponse: false, items: [] };
  }
  const seen = new Set();
  const parsed = [];
  let sawValidRow = false;
  let sawDocumentRow = false;
  for (const row of rows) {
    if (!row || typeof row !== 'object') {
      return { validResponse: false, items: [] };
    }
    const isFsRow = ('document' in row) || ('readTime' in row) || ('skippedResults' in row) || ('done' in row);
    if (!isFsRow) {
      return { validResponse: false, items: [] };
    }
    sawValidRow = true;
    if ('document' in row) {
      sawDocumentRow = true;
      if (!row.document || typeof row.document !== 'object' || Array.isArray(row.document)) {
        return { validResponse: false, items: [] };
      }
      const item = parseCuratedOutfitDocument(row.document);
      if (!item || seen.has(item.id)) continue;
      seen.add(item.id);
      parsed.push(item);
    }
  }
  if (!sawValidRow) return { validResponse: false, items: [] };
  if (sawDocumentRow && parsed.length === 0) return { validResponse: false, items: [] };
  return {
    validResponse: true,
    items: sortCuratedItems(parsed)
  };
}

export function getBuiltinFallbackLooks() {
  return [...VERIFIED_MEN_LOOKS, ...VERIFIED_WOMEN_LOOKS, ...VERIFIED_UNISEX_LOOKS];
}

function parseNonNegativeVersion(raw) {
  if (typeof raw === 'number') {
    return Number.isFinite(raw) && raw >= 0 && Math.floor(raw) === raw && Number.isSafeInteger(raw) ? raw : null;
  }
  if (typeof raw === 'string') {
    const t = raw.trim();
    if (/^\d+$/.test(t)) {
      const n = Number.parseInt(t, 10);
      if (Number.isSafeInteger(n) && n >= 0) return n;
    }
  }
  return null;
}

export function parseCuratedCatalogMetaResponse(status, data) {
  if (status === 404) {
    return { status: 'NOT_FOUND', version: 0 };
  }
  if (status < 200 || status >= 300 || !data || typeof data !== 'object') {
    return { status: 'ERROR', version: 0 };
  }
  const fields = data.fields;
  if (!fields || typeof fields !== 'object') {
    return { status: 'ERROR', version: 0 };
  }
  const verObj = fields.version;
  if (!verObj || typeof verObj !== 'object') {
    return { status: 'ERROR', version: 0 };
  }
  let parsed = null;
  if ('integerValue' in verObj) parsed = parseNonNegativeVersion(verObj.integerValue);
  else if ('doubleValue' in verObj) parsed = parseNonNegativeVersion(verObj.doubleValue);
  else if ('stringValue' in verObj) parsed = parseNonNegativeVersion(verObj.stringValue);
  if (parsed === null) {
    return { status: 'ERROR', version: 0 };
  }
  return { status: 'OK', version: parsed };
}

export function resolveCatalogSource({
  liveResult = null,
  cached = null,
  fallbackItems = getBuiltinFallbackLooks(),
  nowMs = Date.now(),
  liveCatalogVersion = 0
}) {
  if (liveResult && liveResult.validResponse) {
    return {
      items: liveResult.items,
      origin: 'LIVE',
      fetchedAtMs: nowMs,
      catalogVersion: normalizeCatalogVersion(liveCatalogVersion)
    };
  }
  if (cached && cached.hasLiveSync && Array.isArray(cached.items)) {
    return {
      items: cached.items,
      origin: 'CACHE',
      fetchedAtMs: Number(cached.fetchedAtMs) || 0,
      catalogVersion: normalizeCatalogVersion(cached.catalogVersion)
    };
  }
  return {
    items: fallbackItems,
    origin: 'BUILTIN_FALLBACK',
    fetchedAtMs: 0,
    catalogVersion: 0
  };
}

export function getLooksForGender(allLooks, gender) {
  const target = gender === 'WOMEN' ? 'WOMEN' : 'MEN';
  return (allLooks || []).filter((l) => Boolean(l?.isUnisex) || l?.gender === 'UNISEX' || l?.gender === target);
}

function openCacheDb() {
  return new Promise((resolve, reject) => {
    if (typeof indexedDB === 'undefined') {
      reject(new Error('NO_IDB'));
      return;
    }
    const req = indexedDB.open(IDB_NAME, IDB_VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(IDB_STORE)) {
        db.createObjectStore(IDB_STORE);
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error || new Error('IDB_ERR'));
  });
}

function sanitizeCachedItems(items) {
  if (!Array.isArray(items)) return [];
  return sortCuratedItems(
    items.filter((it) => it && typeof it === 'object' && it.id && it.trTitle && isSafeLookbookImageSource(it.imageUrl))
  );
}

export async function readCachedCuratedCatalog() {
  if (memCache) return memCache;
  let idbCandidate = null;
  let lsCandidate = null;
  try {
    const db = await openCacheDb();
    const raw = await new Promise((resolve) => {
      const tx = db.transaction(IDB_STORE, 'readonly');
      const req = tx.objectStore(IDB_STORE).get(IDB_KEY);
      req.onsuccess = () => resolve(req.result || null);
      req.onerror = () => resolve(null);
      tx.onabort = () => resolve(null);
    });
    try { db.close(); } catch {}
    if (raw && typeof raw === 'object' && raw.hasLiveSync) {
      idbCandidate = {
        fetchedAtMs: Number(raw.fetchedAtMs) || 0,
        hasLiveSync: true,
        catalogVersion: normalizeCatalogVersion(raw.catalogVersion),
        items: sanitizeCachedItems(raw.items)
      };
    }
  } catch {
    // ignore
  }
  try {
    const str = localStorage.getItem(LS_FALLBACK_KEY);
    if (str) {
      const parsed = JSON.parse(str);
      if (parsed && parsed.hasLiveSync) {
        lsCandidate = {
          fetchedAtMs: Number(parsed.fetchedAtMs) || 0,
          hasLiveSync: true,
          catalogVersion: normalizeCatalogVersion(parsed.catalogVersion),
          items: sanitizeCachedItems(parsed.items)
        };
      }
    }
  } catch {
    // ignore
  }
  const winner = (idbCandidate && lsCandidate)
    ? (lsCandidate.fetchedAtMs > idbCandidate.fetchedAtMs ? lsCandidate : idbCandidate)
    : (idbCandidate || lsCandidate);
  if (winner) {
    memCache = winner;
    return memCache;
  }
  return null;
}

async function writeCachedCuratedCatalog(payload) {
  memCache = payload;
  try {
    const db = await openCacheDb();
    await new Promise((resolve, reject) => {
      const tx = db.transaction(IDB_STORE, 'readwrite');
      tx.objectStore(IDB_STORE).put(payload, IDB_KEY);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
      tx.onabort = () => reject(tx.error || new Error('ABORT'));
    });
    try { db.close(); } catch {}
    try { localStorage.removeItem(LS_FALLBACK_KEY); } catch {}
    return;
  } catch {
    // Fall back to localStorage only if compact (< 1.5MB)
  }
  try {
    const serialized = JSON.stringify(payload);
    if (serialized.length < 1_500_000) {
      localStorage.setItem(LS_FALLBACK_KEY, serialized);
    }
  } catch {
    // quota exceeded: memory cache still holds live list for session
  }
}

async function execGetMeta(idToken) {
  const res = await fetch(FS_CATALOG_META_URL, {
    method: 'GET',
    signal: typeof AbortSignal !== 'undefined' && AbortSignal.timeout ? AbortSignal.timeout(10000) : undefined,
    headers: {
      Authorization: `Bearer ${idToken}`
    }
  });
  if (res.status === 404) {
    return { status: 404, data: null };
  }
  const text = await res.text().catch(() => '');
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch { data = null; }
  return { status: res.status, data };
}

async function fetchCatalogMeta() {
  try {
    let auth = await ensureFirebaseAuth(false);
    if (!auth?.idToken) return { status: 'ERROR', version: 0 };
    let res = await execGetMeta(auth.idToken);
    if (res.status === 401) {
      auth = await ensureFirebaseAuth(true);
      if (!auth?.idToken) return { status: 'ERROR', version: 0 };
      res = await execGetMeta(auth.idToken);
    }
    return parseCuratedCatalogMetaResponse(res.status, res.data);
  } catch {
    return { status: 'ERROR', version: 0 };
  }
}

async function execRunQuery(idToken) {
  const res = await fetch(FS_RUN_QUERY_URL, {
    method: 'POST',
    signal: typeof AbortSignal !== 'undefined' && AbortSignal.timeout ? AbortSignal.timeout(15000) : undefined,
    headers: {
      Authorization: `Bearer ${idToken}`,
      'Content-Type': 'application/json; charset=UTF-8'
    },
    body: JSON.stringify(buildCuratedOutfitsQueryPayload())
  });
  const text = await res.text().catch(() => '');
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch { data = null; }
  return { ok: res.ok, status: res.status, data };
}

async function fetchLiveCuratedOutfits() {
  try {
    let auth = await ensureFirebaseAuth(false);
    if (!auth?.idToken) return null;
    let res = await execRunQuery(auth.idToken);
    if (res.status === 401) {
      auth = await ensureFirebaseAuth(true);
      if (!auth?.idToken) return null;
      res = await execRunQuery(auth.idToken);
    }
    if (!res.ok) return null;
    const parsed = parseCuratedOutfitsRunQueryResponse(res.data);
    return parsed.validResponse ? parsed : null;
  } catch {
    return null;
  }
}

export async function loadCuratedLookbook(deps = {}) {
  const {
    readCache = readCachedCuratedCatalog,
    writeCache = writeCachedCuratedCatalog,
    fetchMeta = fetchCatalogMeta,
    fetchLiveOutfits = fetchLiveCuratedOutfits,
    fallbackItems = getBuiltinFallbackLooks(),
    nowMs = () => Date.now()
  } = deps;

  const isDefaultDeps = Object.keys(deps).length === 0;
  if (isDefaultDeps && inFlightLoadPromise) {
    return inFlightLoadPromise;
  }

  const run = async () => {
    const cached = await readCache();
    const hasLiveCache = Boolean(cached && cached.hasLiveSync && Array.isArray(cached.items));
    if (metaCheckedThisSession) {
      return resolveCatalogSource({ liveResult: null, cached, fallbackItems, nowMs: nowMs() });
    }

    const meta = await fetchMeta();
    if (!meta || meta.status === 'ERROR') {
      return resolveCatalogSource({ liveResult: null, cached, fallbackItems, nowMs: nowMs() });
    }

    if (meta.status === 'NOT_FOUND') {
      if (hasLiveCache) {
        metaCheckedThisSession = true;
        return resolveCatalogSource({ liveResult: null, cached, fallbackItems, nowMs: nowMs() });
      }
      const live = await fetchLiveOutfits();
      if (live && live.validResponse) {
        const fetchedAtMs = nowMs();
        const payload = {
          fetchedAtMs,
          hasLiveSync: true,
          catalogVersion: 0,
          items: live.items
        };
        await writeCache(payload);
        metaCheckedThisSession = true;
        return resolveCatalogSource({
          liveResult: live,
          cached: payload,
          fallbackItems,
          nowMs: fetchedAtMs,
          liveCatalogVersion: 0
        });
      }
      return resolveCatalogSource({ liveResult: null, cached, fallbackItems, nowMs: nowMs() });
    }

    const serverVersion = normalizeCatalogVersion(meta.version);
    const localVersion = cached ? normalizeCatalogVersion(cached.catalogVersion) : 0;
    if (hasLiveCache && localVersion === serverVersion) {
      metaCheckedThisSession = true;
      return resolveCatalogSource({ liveResult: null, cached, fallbackItems, nowMs: nowMs() });
    }

    const live = await fetchLiveOutfits();
    if (live && live.validResponse) {
      const fetchedAtMs = nowMs();
      const payload = {
        fetchedAtMs,
        hasLiveSync: true,
        catalogVersion: serverVersion,
        items: live.items
      };
      await writeCache(payload);
      metaCheckedThisSession = true;
      return resolveCatalogSource({
        liveResult: live,
        cached: payload,
        fallbackItems,
        nowMs: fetchedAtMs,
        liveCatalogVersion: serverVersion
      });
    }

    return resolveCatalogSource({ liveResult: null, cached, fallbackItems, nowMs: nowMs() });
  };

  if (isDefaultDeps) {
    inFlightLoadPromise = run().finally(() => {
      inFlightLoadPromise = null;
    });
    return inFlightLoadPromise;
  }
  return run();
}

export function lookIdentityKeys(item) {
  const keys = new Set();
  const cleanId = String(item?.id || '').trim();
  const cleanSource = String(item?.sourceId || '').trim();
  if (cleanId) keys.add(cleanId);
  if (cleanSource) {
    keys.add(cleanSource);
    if (!cleanSource.startsWith('seed_')) keys.add(`seed_${cleanSource}`);
  } else if (cleanId && !cleanId.startsWith('seed_')) {
    keys.add(`seed_${cleanId}`);
  }
  return keys;
}

export function isLookInIdSet(item, idSet) {
  if (!idSet || !idSet.size) return false;
  for (const key of lookIdentityKeys(item)) {
    if (idSet.has(key)) return true;
  }
  return false;
}

export function filterLooksMatchingIds(looks, rawIds) {
  const idSet = rawIds instanceof Set ? rawIds : new Set(Array.isArray(rawIds) ? rawIds : []);
  if (!idSet.size || !Array.isArray(looks) || !looks.length) return [];
  return looks.filter((item) => isLookInIdSet(item, idSet));
}

export function applyLookSwipeToSets(lookId, liked, allLooks, currentLiked, currentDisliked) {
  const cleanId = String(lookId || '').trim();
  const looks = Array.isArray(allLooks) ? allLooks : [];
  const matched = looks.find((it) => it.id === cleanId || (cleanId && lookIdentityKeys(it).has(cleanId))) || null;
  const keysToClear = new Set();
  if (cleanId) {
    keysToClear.add(cleanId);
    if (cleanId.startsWith('seed_')) keysToClear.add(cleanId.slice(5));
    else keysToClear.add(`seed_${cleanId}`);
  }
  if (matched) {
    for (const k of lookIdentityKeys(matched)) keysToClear.add(k);
  }
  const nextLiked = new Set(currentLiked || []);
  const nextDisliked = new Set(currentDisliked || []);
  for (const k of keysToClear) {
    nextLiked.delete(k);
    nextDisliked.delete(k);
  }
  const canonicalId = matched?.id || cleanId;
  if (canonicalId) {
    if (liked === true) nextLiked.add(canonicalId);
    else if (liked === false) nextDisliked.add(canonicalId);
  }
  return {
    likedLookIds: [...nextLiked],
    dislikedLookIds: [...nextDisliked]
  };
}
