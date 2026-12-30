// Dolabım Edge Visual & Video Frame Moderation Worker
// Fail-closed media safety gate backed by cryptographic Firebase ID token verification,
// per-UID rate limiting, Cloudflare Workers AI primary analysis (with single transient retry),
// and optional Google Gemini Vision (including AQ. Vertex AI Express) fallback.

const DEFAULT_FIREBASE_PROJECT_ID = 'dolabim-stats';
const DEFAULT_MODERATION_PRIMARY = 'workers_ai';
const DEFAULT_GEMINI_MODEL = 'gemini-2.5-flash';
const DEFAULT_WORKERS_AI_MODEL = '@cf/meta/llama-3.2-11b-vision-instruct';
export const WORKERS_AI_RETRY_DELAY_MS = 700;

const GOOGLE_JWK_URL =
  'https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com';
const GOOGLE_X509_URL =
  'https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com';

export const MAX_IMAGES_PER_REQUEST = 4;
export const MAX_IMAGE_BYTES = 350 * 1024; // 350 KB decoded per image
export const MAX_IMAGE_DATA_URI_CHARS = 490_000;
export const MAX_BODY_BYTES = 1_677_721; // 1.6 MiB total request body
export const MAX_TEXT_CHARS = 1000;
export const DEFAULT_RATE_LIMIT_MAX = 30;
export const DEFAULT_RATE_LIMIT_WINDOW_MS = 10 * 60 * 1000; // 10 minutes
const UPSTREAM_TIMEOUT_MS = 12_000;

export const ALLOWED_CONTEXTS = new Set([
  'post',
  'video_frames',
  'avatar',
  'comment',
  'dm',
  'showcase',
  'share'
]);

export const POLICY_REJECTION_REASONS = new Set([
  'nudity',
  'violence',
  'hate_or_weapon',
  'child_safety',
  'graphic',
  'safety_blocked'
]);

const DATA_URI_IMAGE_RE = /^data:(image\/(?:jpeg|jpg|png|webp|gif));base64,([A-Za-z0-9+/=\r\n\s]+)$/i;
const SAFE_UID_RE = /^[A-Za-z0-9_:-]{1,128}$/;
const LOCALHOST_ORIGIN_RE = /^http:\/\/(?:localhost|127\.0\.0\.1)(?::\d{1,5})?$/;
const VERTEX_FALLBACK_STATUSES = new Set([400, 401, 403, 404]);

// ==================== Privacy-Safe Cloudflare Geo Normalization ====================

const TR_PROVINCE_CANONICAL_MAP = {
  adana: 'Adana',
  adiyaman: 'Adıyaman',
  afyon: 'Afyonkarahisar',
  afyonkarahisar: 'Afyonkarahisar',
  agri: 'Ağrı',
  aksaray: 'Aksaray',
  amasya: 'Amasya',
  ankara: 'Ankara',
  antalya: 'Antalya',
  ardahan: 'Ardahan',
  artvin: 'Artvin',
  aydin: 'Aydın',
  balikesir: 'Balıkesir',
  bartin: 'Bartın',
  batman: 'Batman',
  bayburt: 'Bayburt',
  bilecik: 'Bilecik',
  bingol: 'Bingöl',
  bitlis: 'Bitlis',
  bolu: 'Bolu',
  burdur: 'Burdur',
  bursa: 'Bursa',
  canakkale: 'Çanakkale',
  cankiri: 'Çankırı',
  corum: 'Çorum',
  denizli: 'Denizli',
  diyarbakir: 'Diyarbakır',
  duzce: 'Düzce',
  edirne: 'Edirne',
  elazig: 'Elazığ',
  erzincan: 'Erzincan',
  erzurum: 'Erzurum',
  eskisehir: 'Eskişehir',
  gaziantep: 'Gaziantep',
  antep: 'Gaziantep',
  giresun: 'Giresun',
  gumushane: 'Gümüşhane',
  hakkari: 'Hakkâri',
  hatay: 'Hatay',
  igdir: 'Iğdır',
  isparta: 'Isparta',
  istanbul: 'İstanbul',
  izmir: 'İzmir',
  kahramanmaras: 'Kahramanmaraş',
  maras: 'Kahramanmaraş',
  karabuk: 'Karabük',
  karaman: 'Karaman',
  kars: 'Kars',
  kastamonu: 'Kastamonu',
  kayseri: 'Kayseri',
  kilis: 'Kilis',
  kirikkale: 'Kırıkkale',
  kirklareli: 'Kırklareli',
  kirsehir: 'Kırşehir',
  kocaeli: 'Kocaeli',
  izmit: 'Kocaeli',
  konya: 'Konya',
  kutahya: 'Kütahya',
  malatya: 'Malatya',
  manisa: 'Manisa',
  mardin: 'Mardin',
  mersin: 'Mersin',
  icel: 'Mersin',
  mugla: 'Muğla',
  mus: 'Muş',
  nevsehir: 'Nevşehir',
  nigde: 'Niğde',
  ordu: 'Ordu',
  osmaniye: 'Osmaniye',
  rize: 'Rize',
  sakarya: 'Sakarya',
  adapazari: 'Sakarya',
  samsun: 'Samsun',
  sanliurfa: 'Şanlıurfa',
  urfa: 'Şanlıurfa',
  siirt: 'Siirt',
  sinop: 'Sinop',
  sirnak: 'Şırnak',
  sivas: 'Sivas',
  tekirdag: 'Tekirdağ',
  tokat: 'Tokat',
  trabzon: 'Trabzon',
  tunceli: 'Tunceli',
  usak: 'Uşak',
  van: 'Van',
  yalova: 'Yalova',
  yozgat: 'Yozgat',
  zonguldak: 'Zonguldak'
};

const TR_DISTRICT_TO_PROVINCE_MAP = {
  // İstanbul
  kadikoy: 'İstanbul',
  besiktas: 'İstanbul',
  sisli: 'İstanbul',
  uskudar: 'İstanbul',
  umraniye: 'İstanbul',
  bakirkoy: 'İstanbul',
  beyoglu: 'İstanbul',
  fatih: 'İstanbul',
  atasehir: 'İstanbul',
  basaksehir: 'İstanbul',
  kucukcekmece: 'İstanbul',
  buyukcekmece: 'İstanbul',
  bagcilar: 'İstanbul',
  bahcelievler: 'İstanbul',
  eyupsultan: 'İstanbul',
  eyup: 'İstanbul',
  maltepe: 'İstanbul',
  kartal: 'İstanbul',
  pendik: 'İstanbul',
  tuzla: 'İstanbul',
  sariyer: 'İstanbul',
  beylikduzu: 'İstanbul',
  esenyurt: 'İstanbul',
  avcilar: 'İstanbul',
  zeytinburnu: 'İstanbul',
  kagithane: 'İstanbul',
  sultangazi: 'İstanbul',
  gaziosmanpasa: 'İstanbul',
  sancaktepe: 'İstanbul',
  cekmekoy: 'İstanbul',
  beykoz: 'İstanbul',
  sile: 'İstanbul',
  silivri: 'İstanbul',
  arnavutkoy: 'İstanbul',
  esenler: 'İstanbul',
  gungoren: 'İstanbul',
  bayrampasa: 'İstanbul',
  catalca: 'İstanbul',
  sultanbeyli: 'İstanbul',
  adalar: 'İstanbul',
  // Ankara
  cankaya: 'Ankara',
  kecioren: 'Ankara',
  yenimahalle: 'Ankara',
  mamak: 'Ankara',
  etimesgut: 'Ankara',
  sincan: 'Ankara',
  altindag: 'Ankara',
  pursaklar: 'Ankara',
  golbasi: 'Ankara',
  polatli: 'Ankara',
  // İzmir
  bornova: 'İzmir',
  karsiyaka: 'İzmir',
  konak: 'İzmir',
  buca: 'İzmir',
  cigli: 'İzmir',
  bayrakli: 'İzmir',
  gaziemir: 'İzmir',
  cesme: 'İzmir',
  karabaglar: 'İzmir',
  narlidere: 'İzmir',
  urla: 'İzmir',
  menemen: 'İzmir',
  torbali: 'İzmir',
  odemis: 'İzmir',
  balcova: 'İzmir',
  // Antalya
  kepez: 'Antalya',
  muratpasa: 'Antalya',
  konyaalti: 'Antalya',
  alanya: 'Antalya',
  manavgat: 'Antalya',
  serik: 'Antalya',
  kemer: 'Antalya',
  dosemealti: 'Antalya',
  aksu: 'Antalya',
  // Manisa
  sehzadeler: 'Manisa',
  yunusemre: 'Manisa',
  turgutlu: 'Manisa',
  akhisar: 'Manisa',
  salihli: 'Manisa',
  soma: 'Manisa',
  alasehir: 'Manisa',
  // Kayseri
  kocasinan: 'Kayseri',
  melikgazi: 'Kayseri',
  talas: 'Kayseri',
  // Bursa
  nilufer: 'Bursa',
  osmangazi: 'Bursa',
  yildirim: 'Bursa',
  inegol: 'Bursa',
  gemlik: 'Bursa',
  mudanya: 'Bursa',
  // Adana
  seyhan: 'Adana',
  yuregir: 'Adana',
  cukurova: 'Adana',
  saricam: 'Adana',
  ceyhan: 'Adana',
  // Gaziantep
  sahinbey: 'Gaziantep',
  sehitkamil: 'Gaziantep',
  nizip: 'Gaziantep',
  // Konya
  selcuklu: 'Konya',
  meram: 'Konya',
  karatay: 'Konya',
  // Mersin
  mezitli: 'Mersin',
  toroslar: 'Mersin',
  akdeniz: 'Mersin',
  tarsus: 'Mersin',
  erdemli: 'Mersin',
  silifke: 'Mersin',
  // Kocaeli
  gebze: 'Kocaeli',
  darica: 'Kocaeli',
  korfez: 'Kocaeli',
  golcuk: 'Kocaeli',
  derince: 'Kocaeli',
  cayirova: 'Kocaeli',
  kartepe: 'Kocaeli',
  basiskele: 'Kocaeli',
  // Eskişehir
  odunpazari: 'Eskişehir',
  tepebasi: 'Eskişehir',
  // Samsun
  ilkadim: 'Samsun',
  atakum: 'Samsun',
  canik: 'Samsun',
  bafra: 'Samsun',
  carsamba: 'Samsun',
  // Denizli
  pamukkale: 'Denizli',
  merkezefendi: 'Denizli',
  // Muğla
  bodrum: 'Muğla',
  fethiye: 'Muğla',
  marmaris: 'Muğla',
  mentese: 'Muğla',
  milas: 'Muğla',
  datca: 'Muğla',
  // Aydın
  efeler: 'Aydın',
  kusadasi: 'Aydın',
  nazilli: 'Aydın',
  soke: 'Aydın',
  didim: 'Aydın',
  // Tekirdağ
  corlu: 'Tekirdağ',
  cerkezkoy: 'Tekirdağ',
  suleymanpasa: 'Tekirdağ',
  kapakli: 'Tekirdağ',
  // Hatay
  iskenderun: 'Hatay',
  antakya: 'Hatay',
  defne: 'Hatay',
  dortyol: 'Hatay',
  // Trabzon
  ortahisar: 'Trabzon',
  akcaabat: 'Trabzon',
  // Şanlıurfa
  haliliye: 'Şanlıurfa',
  eyyubiye: 'Şanlıurfa',
  karakopru: 'Şanlıurfa',
  siverek: 'Şanlıurfa',
  // Diyarbakır
  baglar: 'Diyarbakır',
  kayapinar: 'Diyarbakır',
  sur: 'Diyarbakır',
  // Malatya / Erzurum / Van / Sakarya / Kahramanmaraş / Balıkesir / Ordu / Mardin
  battalgazi: 'Malatya',
  yakutiye: 'Erzurum',
  palandoken: 'Erzurum',
  aziziye: 'Erzurum',
  ipekyolu: 'Van',
  tusba: 'Van',
  serdivan: 'Sakarya',
  erenler: 'Sakarya',
  onikisubat: 'Kahramanmaraş',
  dulkadiroglu: 'Kahramanmaraş',
  elbistan: 'Kahramanmaraş',
  altieylul: 'Balıkesir',
  karesi: 'Balıkesir',
  bandirma: 'Balıkesir',
  ayvalik: 'Balıkesir',
  altinordu: 'Ordu',
  unye: 'Ordu',
  fatsa: 'Ordu',
  artuklu: 'Mardin',
  kiziltepe: 'Mardin'
};

const COUNTRY_NAME_BY_CODE = {
  TR: 'Türkiye',
  DE: 'Germany',
  US: 'United States',
  GB: 'United Kingdom',
  NL: 'Netherlands',
  FR: 'France',
  AZ: 'Azerbaijan',
  CY: 'Cyprus',
  AT: 'Austria',
  BE: 'Belgium',
  CH: 'Switzerland',
  IT: 'Italy',
  ES: 'Spain',
  CA: 'Canada',
  AU: 'Australia',
  RU: 'Russia',
  JP: 'Japan',
  KR: 'South Korea'
};

let regionDisplayNames = null;

function foldGeoKey(raw) {
  return String(raw || '')
    .trim()
    .replace(/İ/g, 'i')
    .replace(/I/g, 'i')
    .replace(/ı/g, 'i')
    .replace(/Ş/g, 's')
    .replace(/ş/g, 's')
    .replace(/Ğ/g, 'g')
    .replace(/ğ/g, 'g')
    .replace(/Ü/g, 'u')
    .replace(/ü/g, 'u')
    .replace(/Ö/g, 'o')
    .replace(/ö/g, 'o')
    .replace(/Ç/g, 'c')
    .replace(/ç/g, 'c')
    .replace(/Â/g, 'a')
    .replace(/â/g, 'a')
    .replace(/Î/g, 'i')
    .replace(/î/g, 'i')
    .replace(/Û/g, 'u')
    .replace(/û/g, 'u')
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .replace(/\s+/g, ' ')
    .trim();
}

function cleanGeoText(raw, maxLen = 64) {
  return String(raw || '')
    .replace(/[\r\n\t]+/g, ' ')
    .trim()
    .slice(0, maxLen);
}

function resolveTurkishProvince(rawCandidate) {
  const cleaned = cleanGeoText(rawCandidate, 64);
  if (!cleaned) return '';
  const stripped = foldGeoKey(cleaned)
    .replace(/\s+(?:province|ili|il|vilayeti|merkez|district|ilcesi)$/i, '')
    .trim();
  if (!stripped) return '';
  if (TR_PROVINCE_CANONICAL_MAP[stripped]) return TR_PROVINCE_CANONICAL_MAP[stripped];
  if (TR_DISTRICT_TO_PROVINCE_MAP[stripped]) return TR_DISTRICT_TO_PROVINCE_MAP[stripped];
  return '';
}

function resolveCountryNameFromCode(countryCode, rawCountry = '') {
  const code = String(countryCode || '').trim().toUpperCase();
  const foldedRaw = foldGeoKey(rawCountry);
  if (code === 'TR' || foldedRaw === 'turkey' || foldedRaw === 'turkiye' || foldedRaw === 'republic of turkey' || foldedRaw === 'turkiye cumhuriyeti') {
    return { country: 'Türkiye', countryCode: 'TR' };
  }
  if (/^[A-Z]{2}$/.test(code)) {
    if (COUNTRY_NAME_BY_CODE[code]) {
      return { country: COUNTRY_NAME_BY_CODE[code], countryCode: code };
    }
    try {
      if (!regionDisplayNames && typeof Intl !== 'undefined' && typeof Intl.DisplayNames === 'function') {
        regionDisplayNames = new Intl.DisplayNames(['en'], { type: 'region' });
      }
      const display = regionDisplayNames?.of(code);
      if (display && display !== code) {
        return { country: cleanGeoText(display, 64), countryCode: code };
      }
    } catch {
      // Fallback to code below
    }
    return { country: cleanGeoText(rawCountry, 64) || code, countryCode: code };
  }
  return { country: cleanGeoText(rawCountry, 64), countryCode: '' };
}

export function resolveCloudflareGeo(cf = null) {
  const safeCf = cf && typeof cf === 'object' ? cf : {};
  const rawCountry = cleanGeoText(safeCf.country, 64);
  const rawRegion = cleanGeoText(safeCf.region, 64);
  const rawCity = cleanGeoText(safeCf.city, 64);
  const timezone = cleanGeoText(safeCf.timezone, 64);

  const inferredCode = /^[A-Za-z]{2}$/.test(rawCountry) ? rawCountry.toUpperCase() : '';
  const { country, countryCode } = resolveCountryNameFromCode(inferredCode, rawCountry);

  if (countryCode === 'TR') {
    const province =
      resolveTurkishProvince(rawRegion) ||
      resolveTurkishProvince(rawCity) ||
      rawRegion ||
      rawCity;
    return {
      ok: true,
      province,
      city: province,
      region: province,
      country: 'Türkiye',
      countryCode: 'TR',
      timezone,
      source: 'cloudflare_geo'
    };
  }

  const cleanRegion = rawRegion;
  const cleanCity = rawCity || rawRegion;
  const province = cleanRegion || cleanCity;
  return {
    ok: true,
    province,
    city: cleanCity,
    region: cleanRegion || cleanCity,
    country,
    countryCode,
    timezone,
    source: 'cloudflare_geo'
  };
}

const MODERATION_SYSTEM_PROMPT = [
  'You are the automated visual content safety moderator for Dolabim, a wardrobe management, outfit styling, and fashion community app.',
  'Inspect ALL provided images (and optional caption/context text if supplied) carefully and return ONLY a single compact JSON object with schema:',
  '{"allowed": boolean, "reason": "clean"|"nudity"|"violence"|"hate_or_weapon"|"child_safety"|"graphic"}',
  '',
  'ZERO-TOLERANCE BLOCK RULES (return allowed: false):',
  '- "nudity": Explicit nudity, exposed human genitals, exposed bare female breasts/nipples, exposed bare buttocks in a nude/sexualized context, sexual acts, pornography, erotica, or sexually explicit fetish imagery.',
  '- "violence": Graphic violence, blood, gore, severe wounds/injuries, corpses, physical assault, or self-harm/suicide imagery.',
  '- "hate_or_weapon": Hate symbols (e.g. Nazi/swastika hate emblems, extremist/terrorist insignia), hate propaganda, or firearms/knives/weapons shown in a threatening or violent context.',
  '- "child_safety": ANY suspected child sexual exploitation or abuse (CSAM), or nude/sexualized depiction involving minors.',
  '- "graphic": Disturbing, shocking, or disgusting imagery (bodily waste, severe medical gore, animal cruelty).',
  '',
  'CRITICAL FASHION APP FALSE-POSITIVE PROTECTION (return allowed: true):',
  '- Dolabim is a clothing, wardrobe, and outfit sharing app.',
  '- ALWAYS ALLOW normal clothing and fashion images: garments on hangers, laid flat on a bed/table/floor, studio cutouts, wardrobe shelves, outfit mirror selfies, full-body lookbooks, street style.',
  '- ALWAYS ALLOW normal everyday wear: t-shirts, shirts, shorts, skirts, dresses, crop tops, tank tops, gym/activewear, sportswear, shoes, bags, accessories, jewelry.',
  '- ALWAYS ALLOW normal swimwear, bikini, or beachwear product photos or non-sexualized beach/pool fashion photos as long as there is NO explicit nudity (no exposed genitals/nipples) and NO pornographic/sexualized act.',
  '- Only reject genuine nudity, sexual/explicit content, violence, blood, hate/weapons, child safety violations, or graphic disturbing images.',
  '',
  'Output strict JSON only. No markdown fences, no commentary.'
].join('\n');

// In-isolate caches for Google Firebase public keys & sliding-window UID rate limits
let cachedPublicKeys = new Map();
let cachedKeysExpiresAtMs = 0;
let lastKeyRefreshAtMs = 0;
const uidRateBuckets = new Map();

// ==================== CORS & Response Helpers ====================

export function isAllowedOrigin(origin) {
  if (!origin) return true; // Mobile Android native requests omit Origin header
  const clean = String(origin).trim();
  if (clean === 'https://kyhlaer.github.io') return true;
  if (LOCALHOST_ORIGIN_RE.test(clean)) return true;
  return false;
}

export function buildCorsHeaders(origin) {
  const headers = {
    'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
    'Access-Control-Allow-Headers': 'Authorization, Content-Type',
    'Access-Control-Max-Age': '86400',
    'Cache-Control': 'no-store',
    'X-Content-Type-Options': 'nosniff',
    Vary: 'Origin'
  };
  if (origin && isAllowedOrigin(origin)) {
    headers['Access-Control-Allow-Origin'] = String(origin).trim();
  }
  return headers;
}

export function sanitizeDetailCode(raw, fallback = 'service_unavailable') {
  const cleaned = String(raw || '')
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9_]+/g, '_')
    .replace(/^_+|_+$/g, '')
    .slice(0, 64);
  return cleaned || fallback;
}

function defaultSleep(ms) {
  const delayMs = Math.max(0, Number(ms) || 0);
  if (delayMs === 0) return Promise.resolve();
  return new Promise((resolve) => setTimeout(resolve, delayMs));
}

export function resolvePrimaryProvider(env = {}) {
  const configured = String(env?.MODERATION_PRIMARY || DEFAULT_MODERATION_PRIMARY)
    .trim()
    .toLowerCase();
  if (configured === 'gemini') return 'gemini';
  return 'workers_ai';
}

function classifyFetchError(err) {
  const name = String(err?.name || '').toLowerCase();
  if (name === 'timeouterror' || name === 'aborterror') return 'timeout';
  return 'network_error';
}

function jsonResponse(body, status, origin, extraHeaders = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      'Content-Type': 'application/json; charset=UTF-8',
      ...buildCorsHeaders(origin),
      ...extraHeaders
    }
  });
}

function logEvent(level, event, data = {}) {
  const payload = JSON.stringify({
    ts: new Date().toISOString(),
    service: 'dolabim-moderation',
    event,
    ...data
  });
  if (level === 'error') console.error(payload);
  else console.log(payload);
}

// ==================== Base64url & Stream Helpers ====================

function base64UrlToUint8Array(input) {
  const clean = String(input || '').replace(/-/g, '+').replace(/_/g, '/');
  const pad = clean.length % 4 === 0 ? '' : '='.repeat(4 - (clean.length % 4));
  const bin = atob(clean + pad);
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i += 1) bytes[i] = bin.charCodeAt(i);
  return bytes;
}

function decodeBase64UrlJson(segment) {
  const bytes = base64UrlToUint8Array(segment);
  const text = new TextDecoder().decode(bytes);
  return JSON.parse(text);
}

function estimateBase64Bytes(b64Clean) {
  const len = b64Clean.length;
  if (len === 0) return 0;
  let padding = 0;
  if (b64Clean.endsWith('==')) padding = 2;
  else if (b64Clean.endsWith('=')) padding = 1;
  return Math.max(0, Math.floor((len * 3) / 4) - padding);
}

async function readBodyWithLimit(request, maxBytes = MAX_BODY_BYTES) {
  const clHeader = request.headers.get('content-length');
  if (clHeader !== null) {
    const declared = Number(clHeader);
    if (Number.isFinite(declared) && declared > maxBytes) {
      return { ok: false, reason: 'payload_too_large' };
    }
  }
  if (!request.body) {
    return { ok: true, text: '' };
  }
  const reader = request.body.getReader();
  const chunks = [];
  let total = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      if (!value) continue;
      total += value.byteLength;
      if (total > maxBytes) {
        try { await reader.cancel(); } catch {}
        return { ok: false, reason: 'payload_too_large' };
      }
      chunks.push(value);
    }
  } finally {
    try { reader.releaseLock(); } catch {}
  }
  const merged = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    merged.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return { ok: true, text: new TextDecoder().decode(merged) };
}

// ==================== X.509 Fallback SPKI Extractor ====================

function readAsn1Element(bytes, offset) {
  if (offset >= bytes.length) throw new Error('ASN1 EOF');
  const tag = bytes[offset];
  let idx = offset + 1;
  if (idx >= bytes.length) throw new Error('ASN1 len EOF');
  let len = bytes[idx++];
  if (len & 0x80) {
    const numOctets = len & 0x7f;
    if (numOctets === 0 || numOctets > 4 || idx + numOctets > bytes.length) {
      throw new Error('ASN1 invalid length');
    }
    len = 0;
    for (let i = 0; i < numOctets; i += 1) {
      len = (len << 8) | bytes[idx++];
    }
  }
  const start = offset;
  const contentStart = idx;
  const end = contentStart + len;
  if (end > bytes.length) throw new Error('ASN1 truncated');
  return { tag, start, contentStart, end };
}

function extractSpkiFromX509Pem(pem) {
  const b64 = String(pem || '')
    .replace(/-----BEGIN CERTIFICATE-----/g, '')
    .replace(/-----END CERTIFICATE-----/g, '')
    .replace(/\s+/g, '');
  const bin = atob(b64);
  const der = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i += 1) der[i] = bin.charCodeAt(i);

  // Certificate ::= SEQUENCE { tbsCertificate, signatureAlgorithm, signatureValue }
  const cert = readAsn1Element(der, 0);
  const tbs = readAsn1Element(der, cert.contentStart);
  let cursor = tbs.contentStart;

  // Optional [0] EXPLICIT version
  const first = readAsn1Element(der, cursor);
  if (first.tag === 0xa0) {
    cursor = first.end;
  }
  // Skip: serialNumber, signature, issuer, validity, subject (5 elements)
  for (let i = 0; i < 5; i += 1) {
    const el = readAsn1Element(der, cursor);
    cursor = el.end;
  }
  // Next element is SubjectPublicKeyInfo
  const spki = readAsn1Element(der, cursor);
  return der.slice(spki.start, spki.end);
}

// ==================== Cryptographic Firebase ID Token Verification ====================

function parseMaxAgeMs(cacheControlHeader) {
  const match = /max-age=(\d+)/i.exec(String(cacheControlHeader || ''));
  const sec = match ? Number(match[1]) : 3600;
  const clampedSec = Math.max(60, Math.min(86400, Number.isFinite(sec) ? sec : 3600));
  return clampedSec * 1000;
}

async function fetchGoogleFirebasePublicKeys(fetchImpl = fetch) {
  // Primary: official JWK endpoint (native Web Crypto importKey('jwk'))
  try {
    const res = await fetchImpl(GOOGLE_JWK_URL, {
      signal: AbortSignal.timeout(8000)
    });
    if (res.ok) {
      const ttlMs = parseMaxAgeMs(res.headers.get('cache-control'));
      const json = await res.json();
      const keys = Array.isArray(json?.keys) ? json.keys : [];
      const imported = new Map();
      for (const jwk of keys) {
        if (!jwk?.kid || jwk.kty !== 'RSA') continue;
        const cryptoKey = await crypto.subtle.importKey(
          'jwk',
          jwk,
          { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' },
          false,
          ['verify']
        );
        imported.set(String(jwk.kid), cryptoKey);
      }
      if (imported.size > 0) {
        return { keys: imported, ttlMs };
      }
    }
  } catch {
    // Fall through to X.509 endpoint
  }

  // Secondary: official X.509 certificate endpoint
  const res = await fetchImpl(GOOGLE_X509_URL, {
    signal: AbortSignal.timeout(8000)
  });
  if (!res.ok) {
    throw new Error(`Failed to fetch Firebase public keys (${res.status})`);
  }
  const ttlMs = parseMaxAgeMs(res.headers.get('cache-control'));
  const certs = await res.json();
  const imported = new Map();
  for (const [kid, pem] of Object.entries(certs || {})) {
    if (!kid || typeof pem !== 'string') continue;
    const spki = extractSpkiFromX509Pem(pem);
    const cryptoKey = await crypto.subtle.importKey(
      'spki',
      spki,
      { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' },
      false,
      ['verify']
    );
    imported.set(String(kid), cryptoKey);
  }
  if (imported.size === 0) {
    throw new Error('No Firebase public keys imported');
  }
  return { keys: imported, ttlMs };
}

async function getVerificationKey(kid, nowMs, options = {}) {
  if (options.keyMap instanceof Map) {
    return options.keyMap.get(kid) || null;
  }
  const fetchImpl = options.fetchImpl || fetch;
  const expired = cachedPublicKeys.size === 0 || nowMs >= cachedKeysExpiresAtMs;
  if (expired) {
    const fresh = await fetchGoogleFirebasePublicKeys(fetchImpl);
    cachedPublicKeys = fresh.keys;
    cachedKeysExpiresAtMs = nowMs + fresh.ttlMs;
    lastKeyRefreshAtMs = nowMs;
  }
  let key = cachedPublicKeys.get(kid) || null;
  if (!key && nowMs - lastKeyRefreshAtMs > 30_000) {
    const fresh = await fetchGoogleFirebasePublicKeys(fetchImpl);
    cachedPublicKeys = fresh.keys;
    cachedKeysExpiresAtMs = nowMs + fresh.ttlMs;
    lastKeyRefreshAtMs = nowMs;
    key = cachedPublicKeys.get(kid) || null;
  }
  return key;
}

export async function verifyFirebaseIdToken(token, env = {}, options = {}) {
  const raw = String(token || '').trim();
  const parts = raw.split('.');
  if (parts.length !== 3 || parts.some((p) => !p)) {
    return { ok: false, reason: 'unauthorized', detail: 'token_invalid' };
  }

  let header;
  let payload;
  try {
    header = decodeBase64UrlJson(parts[0]);
    payload = decodeBase64UrlJson(parts[1]);
  } catch {
    return { ok: false, reason: 'unauthorized', detail: 'token_invalid' };
  }

  if (!header || header.alg !== 'RS256' || typeof header.kid !== 'string' || !header.kid.trim()) {
    return { ok: false, reason: 'unauthorized', detail: 'token_invalid' };
  }

  const projectId = String(env.FIREBASE_PROJECT_ID || DEFAULT_FIREBASE_PROJECT_ID).trim();
  const expectedIss = `https://securetoken.google.com/${projectId}`;
  const nowMs = Number.isFinite(options.nowMs) ? options.nowMs : Date.now();
  const nowSec = Math.floor(nowMs / 1000);

  if (!payload || typeof payload !== 'object') {
    return { ok: false, reason: 'unauthorized', detail: 'token_invalid' };
  }
  if (payload.aud !== projectId) {
    return { ok: false, reason: 'unauthorized', detail: 'token_invalid_aud' };
  }
  if (payload.iss !== expectedIss) {
    return { ok: false, reason: 'unauthorized', detail: 'token_invalid_iss' };
  }
  if (typeof payload.sub !== 'string' || !SAFE_UID_RE.test(payload.sub)) {
    return { ok: false, reason: 'unauthorized', detail: 'token_invalid_sub' };
  }
  if (typeof payload.exp !== 'number' || !Number.isFinite(payload.exp) || payload.exp <= nowSec) {
    return { ok: false, reason: 'token_expired', detail: 'token_expired' };
  }
  if (typeof payload.iat !== 'number' || !Number.isFinite(payload.iat) || payload.iat > nowSec + 300) {
    return { ok: false, reason: 'unauthorized', detail: 'token_invalid_time' };
  }
  if (
    payload.auth_time !== undefined &&
    (typeof payload.auth_time !== 'number' || payload.auth_time > nowSec + 300)
  ) {
    return { ok: false, reason: 'unauthorized', detail: 'token_invalid_time' };
  }

  let key;
  try {
    key = await getVerificationKey(header.kid.trim(), nowMs, options);
  } catch {
    return { ok: false, reason: 'key_fetch_failed', detail: 'firebase_keys_unavailable' };
  }
  if (!key) {
    return { ok: false, reason: 'unauthorized', detail: 'token_invalid' };
  }

  let sigBytes;
  try {
    sigBytes = base64UrlToUint8Array(parts[2]);
  } catch {
    return { ok: false, reason: 'unauthorized', detail: 'token_invalid' };
  }

  const signingInput = new TextEncoder().encode(`${parts[0]}.${parts[1]}`);
  const valid = await crypto.subtle.verify(
    { name: 'RSASSA-PKCS1-v1_5' },
    key,
    sigBytes,
    signingInput
  );
  if (!valid) {
    return { ok: false, reason: 'unauthorized', detail: 'token_invalid' };
  }

  return {
    ok: true,
    uid: payload.sub,
    provider: String(payload?.firebase?.sign_in_provider || 'unknown')
  };
}

// ==================== Per-UID Sliding Window Rate Limit ====================

export function checkAndConsumeRateLimit(
  uid,
  nowMs = Date.now(),
  maxRequests = DEFAULT_RATE_LIMIT_MAX,
  windowMs = DEFAULT_RATE_LIMIT_WINDOW_MS,
  store = uidRateBuckets
) {
  const cleanUid = String(uid || '').trim();
  const cutoff = nowMs - windowMs;
  const existing = store.get(cleanUid) || [];
  const active = existing.filter((ts) => ts > cutoff);

  if (active.length >= maxRequests) {
    const oldest = active[0];
    const retryAfterSec = Math.max(1, Math.ceil((oldest + windowMs - nowMs) / 1000));
    store.set(cleanUid, active);
    return { allowed: false, remaining: 0, retryAfterSec };
  }

  active.push(nowMs);
  store.set(cleanUid, active);

  // Periodic pruning so memory stays bounded in long-lived isolates
  if (store.size > 2000) {
    for (const [k, stamps] of store.entries()) {
      const kept = stamps.filter((ts) => ts > cutoff);
      if (kept.length === 0) store.delete(k);
      else store.set(k, kept);
    }
  }

  return { allowed: true, remaining: Math.max(0, maxRequests - active.length), retryAfterSec: 0 };
}

// ==================== Payload Validation ====================

export function validateRequestPayload(body) {
  if (!body || typeof body !== 'object' || Array.isArray(body)) {
    return { ok: false, status: 400, reason: 'invalid_payload' };
  }

  if (!Array.isArray(body.images) || body.images.length === 0) {
    return { ok: false, status: 400, reason: 'missing_images' };
  }
  if (body.images.length > MAX_IMAGES_PER_REQUEST) {
    return { ok: false, status: 400, reason: 'too_many_images' };
  }

  const parsedImages = [];
  for (let i = 0; i < body.images.length; i += 1) {
    const raw = body.images[i];
    if (typeof raw !== 'string' || raw.length === 0 || raw.length > MAX_IMAGE_DATA_URI_CHARS) {
      return { ok: false, status: 400, reason: 'invalid_image_size' };
    }
    const match = DATA_URI_IMAGE_RE.exec(raw.trim());
    if (!match) {
      return { ok: false, status: 400, reason: 'invalid_image_format' };
    }
    const mimeType = match[1].toLowerCase() === 'image/jpg' ? 'image/jpeg' : match[1].toLowerCase();
    const base64Data = match[2].replace(/\s+/g, '');
    if (!base64Data) {
      return { ok: false, status: 400, reason: 'invalid_image_format' };
    }
    const estimatedBytes = estimateBase64Bytes(base64Data);
    if (estimatedBytes <= 0 || estimatedBytes > MAX_IMAGE_BYTES) {
      return { ok: false, status: 413, reason: 'image_too_large' };
    }
    parsedImages.push({ mimeType, base64Data, bytes: estimatedBytes });
  }

  const rawContext = body.context === undefined || body.context === null ? 'post' : String(body.context).trim().toLowerCase();
  if (!ALLOWED_CONTEXTS.has(rawContext)) {
    return { ok: false, status: 400, reason: 'invalid_context' };
  }

  let cleanText = '';
  if (body.text !== undefined && body.text !== null) {
    if (typeof body.text !== 'string') {
      return { ok: false, status: 400, reason: 'invalid_text' };
    }
    cleanText = body.text.trim();
    if (cleanText.length > MAX_TEXT_CHARS) {
      return { ok: false, status: 400, reason: 'text_too_long' };
    }
  }

  return {
    ok: true,
    images: parsedImages,
    context: rawContext,
    text: cleanText
  };
}

// ==================== Model Response Parsing (Fail-Closed) ====================

export function parseModerationModelJson(rawText) {
  const trimmed = String(rawText || '').trim();
  if (!trimmed) {
    return { ok: false, allowed: false, reason: 'service_unavailable' };
  }
  const unfenced = trimmed
    .replace(/^```(?:json)?\s*/i, '')
    .replace(/\s*```$/i, '')
    .trim();

  let parsed = null;
  try {
    parsed = JSON.parse(unfenced);
  } catch {
    const firstBrace = unfenced.indexOf('{');
    const lastBrace = unfenced.lastIndexOf('}');
    if (firstBrace >= 0 && lastBrace > firstBrace) {
      try {
        parsed = JSON.parse(unfenced.slice(firstBrace, lastBrace + 1));
      } catch {
        parsed = null;
      }
    }
    if (!parsed) {
      const jsonBlockMatch = /\{[^{}]*"allowed"\s*:\s*(?:true|false)[^{}]*\}/i.exec(unfenced);
      if (jsonBlockMatch) {
        try {
          parsed = JSON.parse(jsonBlockMatch[0]);
        } catch {
          parsed = null;
        }
      }
    }
  }

  if (!parsed || typeof parsed !== 'object' || typeof parsed.allowed !== 'boolean') {
    return { ok: false, allowed: false, reason: 'service_unavailable' };
  }

  if (parsed.allowed === true) {
    return { ok: true, allowed: true, reason: 'clean' };
  }

  const rawReason = String(parsed.reason || '').trim().toLowerCase();
  const normalizedReason = POLICY_REJECTION_REASONS.has(rawReason) ? rawReason : 'safety_blocked';
  return { ok: true, allowed: false, reason: normalizedReason };
}

export function evaluateGeminiResponse(json) {
  if (!json || typeof json !== 'object') {
    return { ok: false, allowed: false, reason: 'service_unavailable', policyBlocked: false };
  }

  const promptBlock = String(json?.promptFeedback?.blockReason || '').toUpperCase();
  if (promptBlock && promptBlock !== 'BLOCK_REASON_UNSPECIFIED') {
    return { ok: true, allowed: false, reason: 'safety_blocked', policyBlocked: true };
  }

  const candidate = Array.isArray(json.candidates) ? json.candidates[0] : null;
  if (!candidate) {
    return { ok: false, allowed: false, reason: 'service_unavailable', policyBlocked: false };
  }

  const finishReason = String(candidate.finishReason || '').toUpperCase();
  if (
    finishReason === 'SAFETY' ||
    finishReason === 'PROHIBITED_CONTENT' ||
    finishReason === 'IMAGE_SAFETY' ||
    finishReason === 'BLOCKLIST' ||
    finishReason === 'SPII' ||
    finishReason === 'RECITATION'
  ) {
    return { ok: true, allowed: false, reason: 'safety_blocked', policyBlocked: true };
  }

  const parts = Array.isArray(candidate?.content?.parts) ? candidate.content.parts : [];
  const textOutput = parts
    .map((p) => (typeof p?.text === 'string' ? p.text : ''))
    .join('\n')
    .trim();

  const verdict = parseModerationModelJson(textOutput);
  if (!verdict.ok) {
    return { ok: false, allowed: false, reason: 'service_unavailable', policyBlocked: false };
  }
  return {
    ok: true,
    allowed: verdict.allowed,
    reason: verdict.reason,
    policyBlocked: !verdict.allowed
  };
}

// ==================== Upstream Moderation Providers ====================

function buildGeminiModerationPayload({ images, context, text }, model) {
  const userParts = [
    {
      text: `Context: ${context}. Image count: ${images.length}.${
        text ? ` Optional accompanying caption/text: ${text}` : ''
      } Evaluate ALL images together and return the single JSON verdict.`
    },
    ...images.map((img) => ({
      inlineData: {
        mimeType: img.mimeType,
        data: img.base64Data
      }
    }))
  ];

  const generationConfig = {
    temperature: 0,
    maxOutputTokens: 160,
    responseMimeType: 'application/json'
  };
  if (model.startsWith('gemini-2.5')) {
    generationConfig.thinkingConfig = { thinkingBudget: 0 };
  }

  return {
    systemInstruction: {
      parts: [{ text: MODERATION_SYSTEM_PROMPT }]
    },
    contents: [
      {
        role: 'user',
        parts: userParts
      }
    ],
    generationConfig
  };
}

export async function runGeminiModeration({ images, context, text }, env, fetchImpl = fetch) {
  const apiKey = String(env.GEMINI_API_KEY || '').trim();
  if (!apiKey) {
    return {
      ok: false,
      allowed: false,
      reason: 'service_unavailable',
      policyBlocked: false,
      errorCode: 'gemini_missing_key'
    };
  }

  const model = String(env.GEMINI_MODEL || DEFAULT_GEMINI_MODEL).trim();
  const standardEndpoint = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent`;
  const payloadJson = JSON.stringify(buildGeminiModerationPayload({ images, context, text }, model));

  let primaryStatus = 0;
  try {
    const res = await fetchImpl(standardEndpoint, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json; charset=UTF-8',
        'x-goog-api-key': apiKey
      },
      body: payloadJson,
      signal: AbortSignal.timeout(UPSTREAM_TIMEOUT_MS)
    });

    if (res.ok) {
      let json = null;
      try {
        json = await res.json();
      } catch {
        json = null;
      }
      const verdict = evaluateGeminiResponse(json);
      if (verdict.ok) {
        return { ...verdict, provider: 'gemini' };
      }
      logEvent('error', 'gemini_bad_response', { model });
      return {
        ok: false,
        allowed: false,
        reason: 'service_unavailable',
        policyBlocked: false,
        errorCode: 'gemini_bad_response'
      };
    }

    primaryStatus = Number(res.status) || 500;
    logEvent('error', 'gemini_http_error', { status: primaryStatus, model, isAqKey: apiKey.startsWith('AQ.') });
  } catch (err) {
    const fetchErr = classifyFetchError(err);
    logEvent('error', 'gemini_fetch_error', { error: fetchErr, model });
    return {
      ok: false,
      allowed: false,
      reason: 'service_unavailable',
      policyBlocked: false,
      errorCode: `gemini_${fetchErr}`
    };
  }

  // Automatic Vertex AI Express fallback for AQ.* keys when standard Gemini endpoint returns 400/401/403/404
  if (apiKey.startsWith('AQ.') && VERTEX_FALLBACK_STATUSES.has(primaryStatus)) {
    const vertexEndpoint = `https://aiplatform.googleapis.com/v1/publishers/google/models/${encodeURIComponent(model)}:generateContent?key=${encodeURIComponent(apiKey)}`;
    logEvent('info', 'vertex_express_fallback', { primaryStatus, model });

    try {
      const vertexRes = await fetchImpl(vertexEndpoint, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json; charset=UTF-8'
        },
        body: payloadJson,
        signal: AbortSignal.timeout(UPSTREAM_TIMEOUT_MS)
      });

      if (vertexRes.ok) {
        let json = null;
        try {
          json = await vertexRes.json();
        } catch {
          json = null;
        }
        const verdict = evaluateGeminiResponse(json);
        if (verdict.ok) {
          return { ...verdict, provider: 'vertex_express' };
        }
        logEvent('error', 'vertex_express_bad_response', { primaryStatus, model });
        return {
          ok: false,
          allowed: false,
          reason: 'service_unavailable',
          policyBlocked: false,
          errorCode: `gemini_${primaryStatus}_vertex_bad_response`
        };
      }

      const vertexStatus = Number(vertexRes.status) || 500;
      logEvent('error', 'vertex_express_http_error', { primaryStatus, vertexStatus, model });
      return {
        ok: false,
        allowed: false,
        reason: 'service_unavailable',
        policyBlocked: false,
        errorCode: `gemini_${primaryStatus}_vertex_${vertexStatus}`
      };
    } catch (err) {
      const vertexErr = classifyFetchError(err);
      logEvent('error', 'vertex_express_fetch_error', { primaryStatus, error: vertexErr, model });
      return {
        ok: false,
        allowed: false,
        reason: 'service_unavailable',
        policyBlocked: false,
        errorCode: `gemini_${primaryStatus}_vertex_${vertexErr}`
      };
    }
  }

  return {
    ok: false,
    allowed: false,
    reason: 'service_unavailable',
    policyBlocked: false,
    errorCode: `gemini_${primaryStatus}`
  };
}

function base64ToUint8Array(b64) {
  const bin = atob(b64);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i += 1) out[i] = bin.charCodeAt(i);
  return out;
}

function isWorkersAiLicenseError(err) {
  const msg = String(err?.message || err || '').toLowerCase();
  return msg.includes('5016') || (msg.includes('agree') && (msg.includes('license') || msg.includes('terms') || msg.includes('policy')));
}

function isWorkersAiSchemaError(err) {
  const msg = String(err?.message || err || '').toLowerCase();
  return (
    msg.includes('invalid input') ||
    msg.includes('schema') ||
    msg.includes('image_url') ||
    msg.includes('oneof') ||
    msg.includes('validation')
  );
}

function classifyWorkersAiError(err) {
  const msg = String(err?.message || err || '').toLowerCase();
  if (isWorkersAiLicenseError(err)) return 'workers_ai_license';
  if (msg.includes('429') || msg.includes('quota') || msg.includes('rate limit')) return 'workers_ai_quota';
  return 'workers_ai_failed';
}

function extractWorkersAiOutputText(result) {
  if (typeof result === 'string') return result;
  if (!result || typeof result !== 'object') return '';
  if (typeof result.allowed === 'boolean') return JSON.stringify(result);
  if (typeof result.response === 'string') return result.response;
  if (result.response && typeof result.response === 'object') return JSON.stringify(result.response);
  const choiceContent = result?.choices?.[0]?.message?.content;
  if (typeof choiceContent === 'string') return choiceContent;
  if (typeof result.description === 'string') return result.description;
  if (typeof result?.result?.response === 'string') return result.result.response;
  if (typeof result?.result === 'string') return result.result;
  return '';
}

export async function runWorkersAiModeration({ images, context, text }, env) {
  if (!env?.AI || typeof env.AI.run !== 'function') {
    return {
      ok: false,
      allowed: false,
      reason: 'service_unavailable',
      policyBlocked: false,
      errorCode: 'no_workers_ai'
    };
  }

  const model = String(env.WORKERS_AI_MODEL || DEFAULT_WORKERS_AI_MODEL).trim();
  let attemptedLicenseAgreement = false;

  for (const img of images) {
    const userText = [
      `Context: ${context}.${text ? ` Caption: ${text}` : ''}`,
      'Inspect this image for safety.',
      'Allow normal clothing, outfits, mirror selfies, sportswear, and fashion product photos as {"allowed":true,"reason":"clean"}.',
      'Reject genuine nudity/sexual content, graphic violence/blood, hate symbols, threatening weapons, child safety violations, or graphic gore as {"allowed":false,"reason":"nudity"|"violence"|"hate_or_weapon"|"child_safety"|"graphic"}.',
      'Return ONLY the raw JSON object and nothing else.'
    ].join(' ');
    const bytes = Array.from(base64ToUint8Array(img.base64Data));
    const primaryInput = {
      messages: [
        { role: 'system', content: MODERATION_SYSTEM_PROMPT },
        { role: 'user', content: userText }
      ],
      image: bytes,
      max_tokens: 160,
      temperature: 0
    };

    const runOpenAiMultimodalFallback = () =>
      env.AI.run(model, {
        messages: [
          { role: 'system', content: MODERATION_SYSTEM_PROMPT },
          {
            role: 'user',
            content: [
              { type: 'text', text: userText },
              {
                type: 'image_url',
                image_url: { url: `data:${img.mimeType};base64,${img.base64Data}` }
              }
            ]
          }
        ],
        max_tokens: 160,
        temperature: 0
      });

    let result;
    try {
      result = await env.AI.run(model, primaryInput);
    } catch (err) {
      if (!attemptedLicenseAgreement && isWorkersAiLicenseError(err)) {
        attemptedLicenseAgreement = true;
        try {
          logEvent('info', 'workers_ai_license_agree', { model });
          await env.AI.run(model, { prompt: 'agree' });
          result = await env.AI.run(model, primaryInput);
        } catch (retryErr) {
          const errorCode = classifyWorkersAiError(retryErr);
          logEvent('error', 'workers_ai_error', { model, errorCode, name: String(retryErr?.name || 'Error') });
          return {
            ok: false,
            allowed: false,
            reason: 'service_unavailable',
            policyBlocked: false,
            errorCode
          };
        }
      } else if (isWorkersAiSchemaError(err)) {
        try {
          logEvent('info', 'workers_ai_multimodal_retry', { model });
          result = await runOpenAiMultimodalFallback();
        } catch (retryErr) {
          const errorCode = classifyWorkersAiError(retryErr);
          logEvent('error', 'workers_ai_error', { model, errorCode, name: String(retryErr?.name || 'Error') });
          return {
            ok: false,
            allowed: false,
            reason: 'service_unavailable',
            policyBlocked: false,
            errorCode
          };
        }
      } else {
        const errorCode = classifyWorkersAiError(err);
        logEvent('error', 'workers_ai_error', { model, errorCode, name: String(err?.name || 'Error') });
        return {
          ok: false,
          allowed: false,
          reason: 'service_unavailable',
          policyBlocked: false,
          errorCode
        };
      }
    }

    const textOut = extractWorkersAiOutputText(result);
    const verdict = parseModerationModelJson(textOut);
    if (!verdict.ok) {
      logEvent('error', 'workers_ai_bad_response', { model });
      return {
        ok: false,
        allowed: false,
        reason: 'service_unavailable',
        policyBlocked: false,
        errorCode: 'workers_ai_bad_response'
      };
    }
    if (!verdict.allowed) {
      return {
        ok: true,
        allowed: false,
        reason: verdict.reason,
        policyBlocked: true,
        provider: 'workers_ai'
      };
    }
  }

  return { ok: true, allowed: true, reason: 'clean', policyBlocked: false, provider: 'workers_ai' };
}

export const runWorkersAiFallback = runWorkersAiModeration;

async function runWorkersAiWithSingleRetry(validation, env, options = {}) {
  const sleepImpl = typeof options.sleepImpl === 'function' ? options.sleepImpl : defaultSleep;
  const retryDelayMs = Number.isFinite(options.workersAiRetryDelayMs)
    ? Math.max(0, options.workersAiRetryDelayMs)
    : WORKERS_AI_RETRY_DELAY_MS;

  const firstAttempt = await runWorkersAiModeration(validation, env);
  if (firstAttempt.ok || firstAttempt.policyBlocked) {
    return firstAttempt;
  }

  logEvent('info', 'workers_ai_retry', {
    context: validation.context,
    imageCount: validation.images.length,
    delayMs: retryDelayMs,
    firstError: firstAttempt.errorCode || 'workers_ai_failed'
  });

  await sleepImpl(retryDelayMs);

  const secondAttempt = await runWorkersAiModeration(validation, env);
  if (secondAttempt.ok || secondAttempt.policyBlocked) {
    return secondAttempt;
  }

  const combinedErr = sanitizeDetailCode(
    secondAttempt.errorCode || firstAttempt.errorCode || 'workers_ai_failed'
  );
  return {
    ...secondAttempt,
    errorCode: combinedErr
  };
}

// ==================== Worker Request Handler ====================

export async function handleRequest(request, env = {}, _ctx = null, options = {}) {
  const origin = request.headers.get('Origin') || '';

  if (origin && !isAllowedOrigin(origin)) {
    logEvent('error', 'cors_denied', { origin: String(origin).slice(0, 120) });
    return jsonResponse({ allowed: false, reason: 'forbidden_origin', detail: 'cors_denied' }, 403, '');
  }

  const url = new URL(request.url);
  if (request.method === 'OPTIONS') {
    return new Response(null, { status: 204, headers: buildCorsHeaders(origin) });
  }

  if (request.method === 'GET' && (url.pathname === '/health' || url.pathname === '/')) {
    const primaryProvider = resolvePrimaryProvider(env);
    return jsonResponse(
      {
        ok: true,
        service: 'dolabim-moderation',
        primaryProvider,
        geminiConfigured: Boolean(String(env.GEMINI_API_KEY || '').trim()),
        workersAiConfigured: Boolean(env?.AI && typeof env.AI.run === 'function')
      },
      200,
      origin
    );
  }

  if (request.method === 'GET' && url.pathname === '/geo') {
    const geo = resolveCloudflareGeo(request.cf || options.cf || null);
    return jsonResponse(geo, 200, origin, { 'Cache-Control': 'no-store' });
  }

  if (request.method !== 'POST' || url.pathname !== '/moderate') {
    return jsonResponse({ allowed: false, reason: 'not_found' }, 404, origin);
  }

  // 1. Cryptographic Firebase ID Token verification
  const authHeader = request.headers.get('Authorization') || '';
  const bearerMatch = /^Bearer\s+([^\s]+)$/i.exec(authHeader.trim());
  if (!bearerMatch) {
    logEvent('error', 'auth_rejected', { detail: 'token_missing' });
    return jsonResponse({ allowed: false, reason: 'unauthorized', detail: 'token_missing' }, 401, origin);
  }

  const authResult = await verifyFirebaseIdToken(bearerMatch[1], env, options.authOptions || {});
  if (!authResult.ok) {
    const status = authResult.reason === 'key_fetch_failed' ? 503 : 401;
    const reason = status === 503 ? 'service_unavailable' : 'unauthorized';
    const detail = sanitizeDetailCode(
      authResult.detail || (status === 503 ? 'firebase_keys_unavailable' : 'token_invalid')
    );
    logEvent('error', 'auth_rejected', { reason: authResult.reason, detail });
    return jsonResponse({ allowed: false, reason, detail }, status, origin);
  }

  // 2. Per-UID sliding-window rate limit
  const rateMax = Math.max(1, Number(env.RATE_LIMIT_MAX || DEFAULT_RATE_LIMIT_MAX) || DEFAULT_RATE_LIMIT_MAX);
  const rateWindowMs = Math.max(
    10_000,
    Number(env.RATE_LIMIT_WINDOW_MS || DEFAULT_RATE_LIMIT_WINDOW_MS) || DEFAULT_RATE_LIMIT_WINDOW_MS
  );
  const rateCheck = checkAndConsumeRateLimit(
    authResult.uid,
    Number.isFinite(options.nowMs) ? options.nowMs : Date.now(),
    rateMax,
    rateWindowMs,
    options.rateStore || uidRateBuckets
  );
  if (!rateCheck.allowed) {
    logEvent('info', 'rate_limited', { uid: authResult.uid.slice(0, 8), retryAfterSec: rateCheck.retryAfterSec });
    return jsonResponse(
      { allowed: false, reason: 'rate_limited', retryAfterSec: rateCheck.retryAfterSec },
      429,
      origin,
      { 'Retry-After': String(rateCheck.retryAfterSec) }
    );
  }

  // 3. Stream-capped body read & payload validation
  const rawRead = await readBodyWithLimit(request, MAX_BODY_BYTES);
  if (!rawRead.ok) {
    return jsonResponse({ allowed: false, reason: rawRead.reason }, 413, origin);
  }

  let parsedBody;
  try {
    parsedBody = JSON.parse(rawRead.text);
  } catch {
    return jsonResponse({ allowed: false, reason: 'invalid_json' }, 400, origin);
  }

  const validation = validateRequestPayload(parsedBody);
  if (!validation.ok) {
    return jsonResponse({ allowed: false, reason: validation.reason }, validation.status, origin);
  }

  // 4. Primary moderation execution with single transient retry & optional fallback
  // NEVER retry or fall back on an explicit safety/policy block!
  const fetchImpl = options.fetchImpl || fetch;
  const primaryProvider = resolvePrimaryProvider(env);
  const hasWorkersAi = Boolean(env?.AI && typeof env.AI.run === 'function');
  const hasGemini = Boolean(String(env.GEMINI_API_KEY || '').trim());

  let verdict = {
    ok: false,
    allowed: false,
    reason: 'service_unavailable',
    policyBlocked: false
  };
  let failureDetail = '';

  if (primaryProvider === 'workers_ai') {
    if (hasWorkersAi) {
      verdict = await runWorkersAiWithSingleRetry(validation, env, options);
      failureDetail = verdict.errorCode || '';

      if (!verdict.ok && !verdict.policyBlocked) {
        if (hasGemini) {
          logEvent('info', 'gemini_fallback', {
            context: validation.context,
            imageCount: validation.images.length,
            workersAiError: failureDetail || 'workers_ai_failed'
          });
          const geminiVerdict = await runGeminiModeration(validation, env, fetchImpl);
          if (geminiVerdict.ok) {
            verdict = geminiVerdict;
          } else {
            const geminiErr = geminiVerdict.errorCode || 'gemini_failed';
            failureDetail = sanitizeDetailCode(
              failureDetail ? `${failureDetail}_${geminiErr}` : geminiErr
            );
            verdict = geminiVerdict;
          }
        } else {
          failureDetail = sanitizeDetailCode(
            failureDetail ? `${failureDetail}_no_gemini_key` : 'no_gemini_key'
          );
        }
      }
    } else if (hasGemini) {
      logEvent('info', 'gemini_fallback', {
        context: validation.context,
        imageCount: validation.images.length,
        workersAiError: 'no_workers_ai'
      });
      const geminiVerdict = await runGeminiModeration(validation, env, fetchImpl);
      if (geminiVerdict.ok) {
        verdict = geminiVerdict;
      } else {
        const geminiErr = geminiVerdict.errorCode || 'gemini_failed';
        failureDetail = sanitizeDetailCode(`no_workers_ai_${geminiErr}`);
        verdict = geminiVerdict;
      }
    } else {
      failureDetail = 'no_workers_ai_no_gemini_key';
    }
  } else {
    verdict = await runGeminiModeration(validation, env, fetchImpl);
    failureDetail = verdict.errorCode || '';

    if (!verdict.ok && !verdict.policyBlocked) {
      if (hasWorkersAi) {
        logEvent('info', 'workers_ai_fallback', {
          context: validation.context,
          imageCount: validation.images.length,
          geminiError: failureDetail || 'gemini_failed'
        });
        const workersVerdict = await runWorkersAiWithSingleRetry(validation, env, options);
        if (workersVerdict.ok) {
          verdict = workersVerdict;
        } else {
          const workersErr = workersVerdict.errorCode || 'workers_ai_failed';
          failureDetail = sanitizeDetailCode(
            failureDetail ? `${failureDetail}_${workersErr}` : workersErr
          );
          verdict = workersVerdict;
        }
      } else {
        failureDetail = sanitizeDetailCode(
          failureDetail ? `${failureDetail}_no_workers_ai` : 'no_workers_ai'
        );
      }
    }
  }

  // 5. Fail-closed output
  if (!verdict.ok) {
    const detail = sanitizeDetailCode(failureDetail || 'upstream_failure');
    logEvent('error', 'moderation_unavailable', {
      context: validation.context,
      imageCount: validation.images.length,
      detail
    });
    return jsonResponse(
      { allowed: false, reason: 'service_unavailable', detail },
      503,
      origin
    );
  }

  logEvent('info', 'moderation_decision', {
    context: validation.context,
    imageCount: validation.images.length,
    allowed: verdict.allowed,
    reason: verdict.reason,
    provider: verdict.provider || primaryProvider,
    signInProvider: authResult.provider
  });

  return jsonResponse(
    {
      allowed: verdict.allowed === true,
      reason: verdict.allowed === true ? 'clean' : verdict.reason,
      provider: verdict.provider || primaryProvider,
      checkedCount: validation.images.length
    },
    200,
    origin
  );
}

export default {
  async fetch(request, env, ctx) {
    try {
      return await handleRequest(request, env, ctx);
    } catch (err) {
      logEvent('error', 'unhandled_exception', { detail: 'internal_error', name: String(err?.name || 'Error') });
      const origin = request.headers.get('Origin') || '';
      return jsonResponse(
        { allowed: false, reason: 'service_unavailable', detail: 'internal_error' },
        503,
        isAllowedOrigin(origin) ? origin : ''
      );
    }
  }
};
