import { isSafePublicHttpsUrl, isSafePublicHttpOrHttpsUrl } from './security.js';
import {
  detectCurrencyCode,
  extractProductUrlFromText,
  formatPrice,
  normalizeProductUrl,
  parseNormalizedPrice,
  parsePrice
} from './recommendation-engine.js';

export {
  detectCurrencyCode,
  extractProductUrlFromText,
  formatPrice,
  normalizeProductUrl,
  parseNormalizedPrice,
  parsePrice
};

const REMINDER_PREF_KEY = 'dolabim_price_reminder_v1';
const LAST_AUTO_CHECK_KEY = 'dolabim_price_autocheck_ts_v1';
const WORKER_PROXY_ENDPOINT = 'https://dolabim-price.dolabim-api.workers.dev/';
const WORKER_TIMEOUT_MS = 6500;
const FETCH_TIMEOUT_MS = 5500;
const JINA_BULK_MIN_INTERVAL_MS = 1800;

let lastJinaCallMs = 0;

export function isPriceReminderEnabled() {
  try {
    return window.localStorage?.getItem(REMINDER_PREF_KEY) !== '0';
  } catch {
    return true;
  }
}

export function setPriceReminderEnabled(enabled) {
  try {
    window.localStorage?.setItem(REMINDER_PREF_KEY, enabled ? '1' : '0');
  } catch {
    // ignore storage errors
  }
}

// ---------------------------------------------------------------------------
// 1. URL & HTML Sanitization / Decoding Helpers (1:1 with Android)
// ---------------------------------------------------------------------------

export function isSafeProductUrl(raw) {
  const clean = extractProductUrlFromText(raw);
  return isSafePublicHttpOrHttpsUrl(clean, 1500);
}

export function upgradeHttpToHttps(rawUrl) {
  const clean = extractProductUrlFromText(rawUrl);
  if (!isSafePublicHttpOrHttpsUrl(clean, 1500)) return '';
  if (clean.toLowerCase().startsWith('http://')) {
    return 'https://' + clean.slice(7);
  }
  return clean;
}

export function resolveAbsoluteImageUrl(rawUrl, pageUrl = '') {
  const raw = decodeHtmlEntities(String(rawUrl || '')).trim();
  if (!raw || raw.startsWith('data:') || raw.startsWith('javascript:') || raw.startsWith('blob:')) {
    return '';
  }
  let candidate = raw;
  if (candidate.startsWith('//')) {
    candidate = 'https:' + candidate;
  } else if (candidate.startsWith('/')) {
    if (/^\/ty\d+\//i.test(candidate) || /^\/mnresize\//i.test(candidate)) {
      candidate = 'https://cdn.dsmcdn.com' + candidate;
    } else if (pageUrl) {
      try {
        candidate = new URL(candidate, pageUrl).toString();
      } catch {
        return '';
      }
    } else {
      return '';
    }
  } else if (!/^https?:\/\//i.test(candidate)) {
    if (/^ty\d+\//i.test(candidate)) {
      candidate = 'https://cdn.dsmcdn.com/' + candidate;
    } else if (pageUrl) {
      try {
        candidate = new URL(candidate, pageUrl).toString();
      } catch {
        return '';
      }
    } else {
      return '';
    }
  }
  if (candidate.toLowerCase().startsWith('http://')) {
    candidate = 'https://' + candidate.slice(7);
  }
  candidate = candidate.replace(/\s+/g, '%20');
  return isSafePublicHttpsUrl(candidate, 1500) ? candidate : '';
}

const NAMED_ENTITIES = {
  amp: '&',
  lt: '<',
  gt: '>',
  quot: '"',
  apos: "'",
  nbsp: ' ',
  rsquo: "'",
  lsquo: "'",
  ldquo: '"',
  rdquo: '"',
  ndash: '-',
  mdash: '-',
  uuml: 'ü',
  Uuml: 'Ü',
  ouml: 'ö',
  Ouml: 'Ö',
  ccedil: 'ç',
  Ccedil: 'Ç',
  euro: '€',
  pound: '£',
  times: '×',
  trade: '',
  reg: '',
  copy: ''
};

export function decodeHtmlEntities(input) {
  let s = String(input ?? '');
  if (!s) return '';
  // Decode JSON \uXXXX escapes (e.g. \u00fc, \u011f, \u015f, \u0131, \u0130)
  s = s.replace(/\\u([0-9a-fA-F]{4})/g, (_, hex) => {
    const code = parseInt(hex, 16);
    return Number.isNaN(code) ? _ : String.fromCharCode(code);
  });
  // Decode numeric hex entities &#xFC;
  s = s.replace(/&#x([0-9a-fA-F]{1,6});/gi, (_, hex) => {
    const code = parseInt(hex, 16);
    return Number.isNaN(code) || code <= 0 ? '' : String.fromCodePoint(code);
  });
  // Decode numeric decimal entities &#39; &#252;
  s = s.replace(/&#(\d{1,7});/g, (_, dec) => {
    const code = parseInt(dec, 10);
    return Number.isNaN(code) || code <= 0 ? '' : String.fromCodePoint(code);
  });
  // Decode named HTML entities
  s = s.replace(/&([a-zA-Z]+);/g, (full, name) => (name in NAMED_ENTITIES ? NAMED_ENTITIES[name] : full));
  return s.replace(/\u00A0/g, ' ').replace(/\s+/g, ' ').trim();
}

// ---------------------------------------------------------------------------
// 2. Bot / CAPTCHA Wall Detection (never attempts bypass!)
// ---------------------------------------------------------------------------

const BOT_CHALLENGE_RX = /(?:cf-browser-verification|challenges\.cloudflare\.com|cf-turnstile|just a moment\.\.\.|attention required!\s*\|\s*cloudflare|captcha-delivery\.com|datadome|px-captcha|_pxhd|perimeterx|g-recaptcha|h-captcha|verify you are human|robot olmad[ıi][ğg][ıi]n[ıi]z[ıi]|access denied.*reference\s*#|enable javascript and cookies to continue|request unsuccessful\.?\s*incapsula)/i;

export function isBotChallengeHtml(html, statusCode = 200) {
  if (statusCode === 403 || statusCode === 429 || statusCode === 503 || statusCode === 556) {
    return true;
  }
  const text = String(html || '');
  if (!text) return false;
  const sample = text.slice(0, 60000);
  if (!BOT_CHALLENGE_RX.test(sample)) return false;
  // Avoid false positive on normal product pages that merely embed a passive recaptcha script
  const hasRealProductSignals =
    /"@type"\s*:\s*"Product"/i.test(sample) ||
    /property\s*=\s*["'](?:product:price:amount|og:price:amount)["']/i.test(sample) ||
    /__PRODUCT_DETAIL_APP_INITIAL_STATE__/i.test(sample);
  return !hasRealProductSignals;
}

// ---------------------------------------------------------------------------
// 3. Trendyol Dedicated Parser (contentId + API JSON + HTML State)
// ---------------------------------------------------------------------------

export function extractTrendyolContentId(urlStr) {
  const s = String(urlStr || '');
  if (!/(?:trendyol\.com|ty\.gl|tyml\.gl)/i.test(s)) return null;
  const pMatch = s.match(/-p-(\d{4,15})(?:[/?#]|$)/i);
  if (pMatch) return pMatch[1];
  const qMatch = s.match(/[?&]contentId=(\d{4,15})(?:&|$)/i);
  if (qMatch) return qMatch[1];
  return null;
}

function readTrendyolPriceObj(priceObj) {
  if (!priceObj || typeof priceObj !== 'object') return null;
  const pick = (node) => {
    if (node == null) return null;
    if (typeof node === 'number') return node > 0 && node < 1000000 ? node : null;
    if (typeof node === 'string') return parseNormalizedPrice(node)?.value ?? null;
    if (typeof node === 'object') {
      if (typeof node.value === 'number' && node.value > 0 && node.value < 1000000) return node.value;
      if (typeof node.text === 'string') return parseNormalizedPrice(node.text)?.value ?? null;
    }
    return null;
  };
  // Priority: discountedPrice > sellingPrice > buyingPrice > originalPrice
  const candidates = [
    pick(priceObj.discountedPrice),
    pick(priceObj.sellingPrice),
    pick(priceObj.buyingPrice),
    pick(priceObj.originalPrice)
  ].filter((v) => v != null && v > 0);
  return candidates.length > 0 ? candidates[0] : null;
}

export function parseTrendyolProductJson(jsonText, pageUrl = 'https://www.trendyol.com/') {
  let root;
  try {
    root = typeof jsonText === 'string' ? JSON.parse(jsonText) : jsonText;
  } catch {
    return null;
  }
  if (!root || typeof root !== 'object') return null;
  const product = root.result || root.product || root.data?.product || root;
  if (!product || typeof product !== 'object') return null;

  const title = decodeHtmlEntities(product.name || product.title || '');
  const brand = decodeHtmlEntities(
    typeof product.brand === 'string' ? product.brand : (product.brand?.name || '')
  );
  const colorRaw = decodeHtmlEntities(product.color || product.colorName || '');
  const priceVal =
    readTrendyolPriceObj(product.price) ??
    readTrendyolPriceObj(product.merchantListing?.price) ??
    readTrendyolPriceObj(product.variants?.[0]?.price) ??
    null;

  const rawImages = Array.isArray(product.images) ? product.images : [];
  const imageUrls = [];
  for (const img of rawImages) {
    const raw = typeof img === 'string' ? img : (img?.url || img?.src || '');
    const resolved = resolveAbsoluteImageUrl(raw, 'https://cdn.dsmcdn.com/');
    if (resolved && !imageUrls.includes(resolved)) {
      imageUrls.push(resolved);
      if (imageUrls.length >= 5) break;
    }
  }

  if (!title && !brand && priceVal == null && imageUrls.length === 0) return null;
  const currency = 'TRY';
  return {
    title,
    brand,
    colorRaw,
    price: priceVal,
    currency,
    formattedPrice: priceVal ? formatPrice(priceVal, 'TL') : '',
    imageUrls,
    source: 'trendyol_api'
  };
}

function extractBalancedJsonAfter(text, markerIndex) {
  const start = text.indexOf('{', markerIndex);
  if (start < 0 || start - markerIndex > 40) return null;
  let depth = 0;
  let inString = false;
  let escaped = false;
  const limit = Math.min(text.length, start + 600000);
  for (let i = start; i < limit; i++) {
    const ch = text[i];
    if (inString) {
      if (escaped) {
        escaped = false;
      } else if (ch === '\\') {
        escaped = true;
      } else if (ch === '"') {
        inString = false;
      }
      continue;
    }
    if (ch === '"') {
      inString = true;
    } else if (ch === '{') {
      depth++;
    } else if (ch === '}') {
      depth--;
      if (depth === 0) {
        return text.slice(start, i + 1);
      }
    }
  }
  return null;
}

function extractTrendyolFromHtml(html, pageUrl) {
  const markers = [
    'window.__PRODUCT_DETAIL_APP_INITIAL_STATE__',
    'window["__envoy_product-detail__PROPS"]',
    "window['__envoy_product-detail__PROPS']",
    'window.__envoy_product_detail__PROPS'
  ];
  for (const marker of markers) {
    const idx = html.indexOf(marker);
    if (idx < 0) continue;
    const eqIdx = html.indexOf('=', idx + marker.length);
    if (eqIdx < 0) continue;
    const jsonSlice = extractBalancedJsonAfter(html, eqIdx + 1);
    if (jsonSlice) {
      const parsed = parseTrendyolProductJson(jsonSlice, pageUrl);
      if (parsed) return { ...parsed, source: 'trendyol_html' };
    }
  }

  // Targeted regex fallback inside embedded Trendyol script payloads
  const isTrendyol = /(?:trendyol\.com|dsmcdn\.com|__PRODUCT_DETAIL_APP_INITIAL_STATE__|__envoy_product)/i.test(
    pageUrl + ' ' + html.slice(0, 12000)
  );
  if (!isTrendyol) return null;

  const priceOrder = [
    /"discountedPrice"\s*:\s*\{[^}]{0,220}?"value"\s*:\s*([0-9]+(?:\.[0-9]+)?)/i,
    /"sellingPrice"\s*:\s*\{[^}]{0,220}?"value"\s*:\s*([0-9]+(?:\.[0-9]+)?)/i,
    /"buyingPrice"\s*:\s*([0-9]+(?:\.[0-9]+)?)/i,
    /"originalPrice"\s*:\s*\{[^}]{0,220}?"value"\s*:\s*([0-9]+(?:\.[0-9]+)?)/i
  ];
  let priceVal = null;
  for (const rx of priceOrder) {
    const m = html.match(rx);
    if (m) {
      const v = parseFloat(m[1]);
      if (!Number.isNaN(v) && v > 0 && v < 1000000) {
        priceVal = Math.round(v * 100) / 100;
        break;
      }
    }
  }
  const imgMatches = [...html.matchAll(/https:\/\/cdn\.dsmcdn\.com\/[^\s"'<>\\]+\.(?:jpg|jpeg|webp|png)/gi)]
    .map((m) => resolveAbsoluteImageUrl(m[0], pageUrl))
    .filter(Boolean);
  const imageUrls = [...new Set(imgMatches)].slice(0, 5);
  if (priceVal == null && imageUrls.length === 0) return null;
  return {
    title: '',
    brand: '',
    colorRaw: '',
    price: priceVal,
    currency: 'TRY',
    formattedPrice: priceVal ? formatPrice(priceVal, 'TL') : '',
    imageUrls,
    source: 'trendyol_html'
  };
}

// ---------------------------------------------------------------------------
// 4. Structured Multi-Block JSON-LD Parser (1:1 with Android)
// ---------------------------------------------------------------------------

function extractImagesFromJsonLdField(imgNode, pageUrl, out) {
  if (!imgNode || out.length >= 5) return;
  if (typeof imgNode === 'string') {
    const u = resolveAbsoluteImageUrl(imgNode, pageUrl);
    if (u && !out.includes(u)) out.push(u);
    return;
  }
  if (Array.isArray(imgNode)) {
    for (const item of imgNode) {
      extractImagesFromJsonLdField(item, pageUrl, out);
      if (out.length >= 5) break;
    }
    return;
  }
  if (typeof imgNode === 'object') {
    const raw = imgNode.url || imgNode.contentUrl || imgNode['@id'] || '';
    if (typeof raw === 'string') {
      const u = resolveAbsoluteImageUrl(raw, pageUrl);
      if (u && !out.includes(u)) out.push(u);
    }
  }
}

function extractOfferPriceCandidates(offersNode, candidates) {
  if (!offersNode) return;
  if (Array.isArray(offersNode)) {
    for (const item of offersNode) extractOfferPriceCandidates(item, candidates);
    return;
  }
  if (typeof offersNode !== 'object') return;

  const typeStr = Array.isArray(offersNode['@type'])
    ? offersNode['@type'].join(' ')
    : String(offersNode['@type'] || '');
  if (/DeliveryChargeSpecification/i.test(typeStr)) return;

  const avail = String(offersNode.availability || '');
  const inStock = !avail || /InStock|LimitedAvailability|OnlineOnly|PreOrder/i.test(avail);
  const currency = detectCurrencyCode(String(offersNode.priceCurrency || 'TRY'));

  const pushVal = (rawVal, priority) => {
    if (rawVal == null) return;
    let num = null;
    if (typeof rawVal === 'number') {
      num = rawVal > 0 && rawVal < 1000000 ? Math.round(rawVal * 100) / 100 : null;
    } else if (typeof rawVal === 'string') {
      num = parseNormalizedPrice(rawVal, { currencyHint: currency })?.value ?? null;
    }
    if (num != null && num > 0) {
      candidates.push({ value: num, currency, inStock, priority });
    }
  };

  if (offersNode.lowPrice != null) pushVal(offersNode.lowPrice, 1);
  if (offersNode.price != null) pushVal(offersNode.price, 2);

  if (offersNode.priceSpecification) {
    const specs = Array.isArray(offersNode.priceSpecification)
      ? offersNode.priceSpecification
      : [offersNode.priceSpecification];
    for (const spec of specs) {
      if (!spec || typeof spec !== 'object') continue;
      const st = String(spec['@type'] || '');
      if (/DeliveryChargeSpecification/i.test(st)) continue;
      const specCurr = detectCurrencyCode(String(spec.priceCurrency || currency));
      const specVal = spec.price ?? spec.minPrice;
      if (specVal != null) {
        const parsed = typeof specVal === 'number'
          ? (specVal > 0 && specVal < 1000000 ? Math.round(specVal * 100) / 100 : null)
          : (parseNormalizedPrice(String(specVal), { currencyHint: specCurr })?.value ?? null);
        if (parsed != null && parsed > 0) {
          const isSale = /SalePrice/i.test(String(spec.priceType || ''));
          candidates.push({ value: parsed, currency: specCurr, inStock, priority: isSale ? 0 : 2 });
        }
      }
    }
  }

  if (offersNode.offers) {
    extractOfferPriceCandidates(offersNode.offers, candidates);
  }
}

function collectJsonLdProducts(node, products) {
  if (!node) return;
  if (Array.isArray(node)) {
    for (const item of node) collectJsonLdProducts(item, products);
    return;
  }
  if (typeof node !== 'object') return;
  const t = node['@type'];
  const isProduct = typeof t === 'string'
    ? /^Product$/i.test(t) || /ProductGroup/i.test(t)
    : Array.isArray(t) && t.some((x) => /^Product$/i.test(String(x)));
  if (isProduct) {
    products.push(node);
  }
  if (node['@graph']) collectJsonLdProducts(node['@graph'], products);
  if (node.mainEntity) collectJsonLdProducts(node.mainEntity, products);
  if (node.hasVariant) collectJsonLdProducts(node.hasVariant, products);
}

function extractFromJsonLd(html, pageUrl) {
  const rx = /<script[^>]*type\s*=\s*["']application\/ld\+json[^"']*["'][^>]*>([\s\S]*?)<\/script>/gi;
  const products = [];
  let m;
  while ((m = rx.exec(html)) !== null) {
    const rawBlock = m[1].trim();
    if (!rawBlock) continue;
    try {
      const cleaned = rawBlock.replace(/^\s*<!--/, '').replace(/-->\s*$/, '').trim();
      const parsed = JSON.parse(cleaned);
      collectJsonLdProducts(parsed, products);
    } catch {
      // Ignore malformed JSON-LD script blocks cleanly
    }
  }
  if (products.length === 0) return null;

  let bestTitle = '';
  let bestBrand = '';
  let bestColor = '';
  const imageUrls = [];
  const priceCandidates = [];

  for (const prod of products) {
    if (!bestTitle && typeof prod.name === 'string') {
      bestTitle = decodeHtmlEntities(prod.name);
    }
    if (!bestBrand && prod.brand) {
      const b = typeof prod.brand === 'string' ? prod.brand : (prod.brand.name || '');
      bestBrand = decodeHtmlEntities(b);
    }
    if (!bestColor && typeof prod.color === 'string') {
      bestColor = decodeHtmlEntities(prod.color);
    }
    extractImagesFromJsonLdField(prod.image, pageUrl, imageUrls);
    if (prod.offers) {
      extractOfferPriceCandidates(prod.offers, priceCandidates);
    }
  }

  priceCandidates.sort((a, b) => {
    if (a.inStock !== b.inStock) return a.inStock ? -1 : 1;
    if (a.priority !== b.priority) return a.priority - b.priority;
    return a.value - b.value;
  });

  const bestOffer = priceCandidates[0] || null;
  if (!bestTitle && !bestBrand && !bestOffer && imageUrls.length === 0) return null;
  return {
    title: bestTitle,
    brand: bestBrand,
    colorRaw: bestColor,
    price: bestOffer?.value ?? null,
    currency: bestOffer?.currency || 'TRY',
    formattedPrice: bestOffer ? formatPrice(bestOffer.value, bestOffer.currency === 'TRY' ? 'TL' : bestOffer.currency) : '',
    imageUrls,
    source: 'json_ld'
  };
}

// ---------------------------------------------------------------------------
// 5. OpenGraph / Meta / Microdata Parser (1:1 with Android)
// ---------------------------------------------------------------------------

function parseTagAttributes(tagText) {
  const attrs = {};
  const attrRx = /([a-zA-Z0-9_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))/g;
  let m;
  while ((m = attrRx.exec(tagText)) !== null) {
    attrs[m[1].toLowerCase()] = m[2] ?? m[3] ?? m[4] ?? '';
  }
  return attrs;
}

const STORE_TITLE_SUFFIX_RX = /\s*(?:[|\-–—•·]\s*(?:trendyol(?:\.com)?|hepsiburada(?:\.com)?|zara(?:\s+t[üu]rkiye)?|pull&bear(?:\s+t[üu]rkiye)?|bershka(?:\s+t[üu]rkiye)?|stradivarius(?:\s+t[üu]rkiye)?|mavi(?:\.com)?|lc\s*waikiki|lcw(?:\.com)?|koton(?:\.com)?|defacto(?:\.com\.tr)?|boyner(?:\.com\.tr)?|h&m(?:\s+tr)?|nike(?:\s+tr)?|adidas(?:\s+t[üu]rkiye)?|mango(?:\s+t[üu]rkiye)?|fiyat[ıi],?\s*yorumlar[ıi].*))\s*$/i;

export function cleanStoreTitle(rawTitle) {
  let t = decodeHtmlEntities(rawTitle || '');
  t = t.replace(STORE_TITLE_SUFFIX_RX, '').trim();
  t = t.replace(STORE_TITLE_SUFFIX_RX, '').trim();
  return t.slice(0, 140);
}

function extractFromMetaAndMicrodata(html, pageUrl) {
  const metaValues = new Map();
  const metaRx = /<meta\b[^>]*>/gi;
  let m;
  while ((m = metaRx.exec(html)) !== null) {
    const attrs = parseTagAttributes(m[0]);
    const key = (attrs.property || attrs.name || attrs.itemprop || '').toLowerCase().trim();
    const content = attrs.content || '';
    if (key && content && !metaValues.has(key)) {
      metaValues.set(key, decodeHtmlEntities(content));
    }
  }

  const currencyHint =
    metaValues.get('product:price:currency') ||
    metaValues.get('og:price:currency') ||
    metaValues.get('pricecurrency') ||
    '';

  const rawPrice =
    metaValues.get('product:sale_price:amount') ||
    metaValues.get('product:price:amount') ||
    metaValues.get('og:price:amount') ||
    metaValues.get('price') ||
    '';

  let parsedPrice = rawPrice ? parseNormalizedPrice(rawPrice, { currencyHint }) : null;

  // Also check microdata itemprop="price" on span/div/meta tags
  if (!parsedPrice) {
    const ipContent = html.match(/itemprop\s*=\s*["']price["'][^>]*content\s*=\s*["']([^"']+)["']/i)
      || html.match(/content\s*=\s*["']([^"']+)["'][^>]*itemprop\s*=\s*["']price["']/i)
      || html.match(/itemprop\s*=\s*["']price["'][^>]*>\s*([^<]{1,40})\s*</i);
    if (ipContent) {
      parsedPrice = parseNormalizedPrice(decodeHtmlEntities(ipContent[1]), { currencyHint });
    }
  }

  let title =
    metaValues.get('og:title') ||
    metaValues.get('twitter:title') ||
    metaValues.get('name') ||
    '';
  if (!title) {
    const ipName = html.match(/itemprop\s*=\s*["']name["'][^>]*>\s*([^<]{2,140})\s*</i);
    if (ipName) title = decodeHtmlEntities(ipName[1]);
  }
  if (!title) {
    const tMatch = html.match(/<title[^>]*>([\s\S]{2,200}?)<\/title>/i);
    if (tMatch) title = decodeHtmlEntities(tMatch[1]);
  }
  title = cleanStoreTitle(title);

  const brand = decodeHtmlEntities(
    metaValues.get('product:brand') ||
    metaValues.get('og:brand') ||
    metaValues.get('brand') ||
    ''
  );

  const imageUrls = [];
  for (const key of ['og:image:secure_url', 'og:image', 'twitter:image', 'twitter:image:src', 'image']) {
    const raw = metaValues.get(key);
    if (raw) {
      const resolved = resolveAbsoluteImageUrl(raw, pageUrl);
      if (resolved && !imageUrls.includes(resolved)) imageUrls.push(resolved);
    }
  }

  if (!title && !brand && !parsedPrice && imageUrls.length === 0) return null;
  return {
    title,
    brand,
    colorRaw: '',
    price: parsedPrice?.value ?? null,
    currency: parsedPrice?.currency || detectCurrencyCode(currencyHint),
    formattedPrice: parsedPrice?.formatted || '',
    imageUrls,
    source: 'meta'
  };
}

// ---------------------------------------------------------------------------
// 6. Store-Specific & General HTML / Markdown Fallback Patterns
// ---------------------------------------------------------------------------

const INDITEX_HOST_RX = /(?:zara\.com|bershka\.com|pullandbear\.com|stradivarius\.com|massimodutti\.com|oysho\.com)/i;

function extractStoreSpecificPatterns(html, pageUrl) {
  const isInditex = INDITEX_HOST_RX.test(pageUrl);
  const currencyHint = /(?:\/tr\/|\.com\.tr|trendyol|hepsiburada|mavi\.com|lcw\.com|lcwaikiki|koton\.com|defacto|boyner)/i.test(pageUrl)
    ? 'TRY'
    : '';

  // 6a) Inditex cents-encoded JSON (e.g. "price": 129900 -> 1299.00 TL)
  if (isInditex) {
    const inditexRxes = [
      /"(?:discountPrice|salePrice|price)"\s*:\s*([0-9]{4,7})\b/i
    ];
    for (const rx of inditexRxes) {
      const m = html.match(rx);
      if (m) {
        const rawInt = parseInt(m[1], 10);
        const val = rawInt >= 10000 ? Math.round(rawInt) / 100 : rawInt;
        if (val >= 10 && val < 500000) {
          return {
            title: '',
            brand: '',
            colorRaw: '',
            price: val,
            currency: currencyHint || 'TRY',
            formattedPrice: formatPrice(val, 'TL'),
            imageUrls: [],
            source: 'store_pattern'
          };
        }
      }
    }
  }

  // 6b) Embedded JSON price keys across TR/Global storefronts (sale/discounted preferred over original/old)
  const jsonKeyRxes = [
    /"(?:discountedPrice|discounted_price|salePrice|sale_price|basketPrice|campaignPrice|finalPrice|currentPrice)"\s*:\s*"?([0-9][0-9.,]{0,12})"?/i,
    /"(?:sellingPrice|unitPrice|formattedPrice|priceAmount|displayPrice|price)"\s*:\s*"?([0-9][0-9.,]{0,12})"?/i
  ];
  for (const rx of jsonKeyRxes) {
    const m = html.match(rx);
    if (m) {
      const parsed = parseNormalizedPrice(m[1], { currencyHint, minValue: 10 });
      if (parsed) {
        return {
          title: '',
          brand: '',
          colorRaw: '',
          price: parsed.value,
          currency: parsed.currency,
          formattedPrice: parsed.formatted,
          imageUrls: [],
          source: 'store_pattern'
        };
      }
    }
  }

  // 6c) Cleaned visible text / Markdown scan (strips strikethrough <del>/<s>/~~ and excludes installments/shipping)
  const cleaned = html
    .replace(/<script[\s\S]*?<\/script>/gi, ' ')
    .replace(/<style[\s\S]*?<\/style>/gi, ' ')
    .replace(/<noscript[\s\S]*?<\/noscript>/gi, ' ')
    .replace(/<(?:del|s|strike)\b[^>]*>[\s\S]*?<\/(?:del|s|strike)>/gi, ' ')
    .replace(/~~[^~]{1,60}~~/g, ' ')
    .replace(/<[^>]+>/g, '\n');

  const lines = cleaned.split(/\r?\n/);
  const scored = [];
  const priceTokenRx = /(?:(?:₺|TL|TRY|\$|€|£)\s*([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?|[0-9]+(?:[.,][0-9]{1,2})?)|([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?|[0-9]+(?:[.,][0-9]{1,2})?)\s*(?:₺|TL|TRY|\$|€|£))/gi;

  for (const rawLine of lines) {
    const line = decodeHtmlEntities(rawLine).trim();
    if (!line || line.length > 260) continue;
    // If line mentions installment/shipping/coupon, skip whole line
    if (parseNormalizedPrice(line + ' 100 TL') === null && /(?:taksit|kargo|ayl[ıi]k|kupon|puan|ücretsiz|bedava|teslimat|x\s*\d)/i.test(line)) {
      continue;
    }
    let tok;
    priceTokenRx.lastIndex = 0;
    while ((tok = priceTokenRx.exec(line)) !== null) {
      const parsed = parseNormalizedPrice(tok[0], { currencyHint, minValue: 15 });
      if (!parsed) continue;
      let score = 10;
      if (/(?:indirimli|sepette|g[üu]ncel|sat[ıi][şs]|fiyat|sale|now)/i.test(line)) score += 15;
      if (/(?:eski|liste|normal|original|was)/i.test(line)) score -= 12;
      scored.push({ ...parsed, score });
    }
  }

  if (scored.length === 0) return null;
  scored.sort((a, b) => (b.score - a.score) || (a.value - b.value));
  const best = scored[0];
  return {
    title: '',
    brand: '',
    colorRaw: '',
    price: best.value,
    currency: best.currency,
    formattedPrice: best.formatted,
    imageUrls: [],
    source: 'store_pattern'
  };
}

// ---------------------------------------------------------------------------
// 7. Smart URL-Slug, Brand, Category & Color Inference (1:1 with Android)
// ---------------------------------------------------------------------------

const DOMAIN_BRAND_MAP = [
  ['zara.com', 'Zara'],
  ['pullandbear.com', 'Pull&Bear'],
  ['bershka.com', 'Bershka'],
  ['stradivarius.com', 'Stradivarius'],
  ['massimodutti.com', 'Massimo Dutti'],
  ['oysho.com', 'Oysho'],
  ['mavi.com', 'Mavi'],
  ['lcw.com', 'LC Waikiki'],
  ['lcwaikiki.com', 'LC Waikiki'],
  ['koton.com', 'Koton'],
  ['defacto.com.tr', 'DeFacto'],
  ['boyner.com.tr', 'Boyner'],
  ['hm.com', 'H&M'],
  ['nike.com', 'Nike'],
  ['adidas.com', 'Adidas'],
  ['mango.com', 'Mango'],
  ['ipekyol.com.tr', 'Ipekyol'],
  ['ltbjeans.com', 'LTB'],
  ['colins.com.tr', "Colin's"],
  ['beymen.com', 'Beymen'],
  ['vakko.com', 'Vakko'],
  ['network.com.tr', 'NetWork'],
  ['flo.com.tr', 'FLO'],
  ['superstep.com.tr', 'SuperStep'],
  ['sneaksup.com', 'Sneaks Up']
];

const SLUG_BRAND_ALIASES = {
  'pull-bear': 'Pull&Bear',
  'pullandbear': 'Pull&Bear',
  'lc-waikiki': 'LC Waikiki',
  'lcwaikiki': 'LC Waikiki',
  'h-m': 'H&M',
  'hm': 'H&M',
  'massimo-dutti': 'Massimo Dutti',
  'tommy-hilfiger': 'Tommy Hilfiger',
  'calvin-klein': 'Calvin Klein',
  'ralph-lauren': 'Ralph Lauren',
  'the-north-face': 'The North Face',
  'new-balance': 'New Balance',
  'under-armour': 'Under Armour',
  'jack-jones': 'Jack & Jones',
  'marks-spencer': 'Marks & Spencer',
  'us-polo-assn': 'U.S. Polo Assn.',
  'defacto': 'DeFacto'
};

const TR_SLUG_WORD_MAP = {
  tisort: 'Tişört',
  tshirt: 'Tişört',
  gomlek: 'Gömlek',
  esofman: 'Eşofman',
  sort: 'Şort',
  sapka: 'Şapka',
  canta: 'Çanta',
  gozluk: 'Gözlük',
  hirka: 'Hırka',
  trenckot: 'Trençkot',
  ayakkabi: 'Ayakkabı',
  kirmizi: 'Kırmızı',
  yesil: 'Yeşil',
  sari: 'Sarı',
  kadin: 'Kadın',
  erkek: 'Erkek',
  buyuk: 'Büyük',
  kucuk: 'Küçük',
  uzun: 'Uzun',
  kisa: 'Kısa',
  duz: 'Düz',
  sisme: 'Şişme',
  yagmurluk: 'Yağmurluk',
  kurk: 'Kürk',
  yun: 'Yün',
  orgu: 'Örgü',
  dokuma: 'Dokuma',
  cizgili: 'Çizgili',
  cicekli: 'Çiçekli',
  acik: 'Açık',
  tas: 'Taş',
  atki: 'Atkı',
  takim: 'Takım',
  sal: 'Şal',
  corap: 'Çorap',
  gunluk: 'Günlük'
};

function toCleanTitleCase(slug) {
  const words = String(slug || '')
    .replace(/[+_]+/g, ' ')
    .replace(/-+/g, ' ')
    .trim()
    .split(/\s+/)
    .filter((w) => w && !/^\d{5,}$/.test(w) && !/^(?:p|c\d+p\d+|pm|hbv\w+|tr|en|urun|product|detail)$/i.test(w));

  return words
    .map((w) => {
      const lower = w.toLocaleLowerCase('tr-TR');
      if (TR_SLUG_WORD_MAP[lower]) return TR_SLUG_WORD_MAP[lower];
      return lower.charAt(0).toLocaleUpperCase('tr-TR') + lower.slice(1);
    })
    .join(' ')
    .trim();
}

const SUBCAT_KEYWORDS = [
  ['HOODIE', 'TOP', /(?:hoodie|kap[üu][şs]onlu)/i],
  ['SWEATSHIRT', 'TOP', /(?:sweatshirt|sweat\b)/i],
  ['CARDIGAN', 'TOP', /(?:h[ıi]rka|cardigan)/i],
  ['SWEATER', 'TOP', /(?:kazak|triko|sweater|knit|pullover)/i],
  ['POLO', 'TOP', /\bpolo\b/i],
  ['SHIRT', 'TOP', /(?:g[öo]mlek|shirt|blouse|bluz)/i],
  ['CROP_TOP', 'TOP', /(?:crop|bustiyer|b[üu]stiyer)/i],
  ['TANK', 'TOP', /(?:atlet|tank\s*top|ask[ıi]l[ıi])/i],
  ['TSHIRT', 'TOP', /(?:ti[şs][öo]rt|t-?shirt|\btee\b)/i],

  ['JEANS', 'BOTTOM', /(?:jean|kot\s*pantolon|denim\s*pantolon)/i],
  ['CARGO', 'BOTTOM', /(?:kargo|cargo)/i],
  ['SWEATPANTS', 'BOTTOM', /(?:e[şs]ofman\s*alt|jogger|sweatpant)/i],
  ['CHINO', 'BOTTOM', /(?:chino|kuma[şs]\s*pantolon)/i],
  ['SHORTS', 'BOTTOM', /(?:[şs]ort|\bshorts?\b|bermuda)/i],
  ['SKIRT', 'BOTTOM', /(?:etek|\bskirt\b)/i],
  ['PANTS', 'BOTTOM', /(?:pantolon|trouser|pants|tayt|legging)/i],

  ['TRENCH', 'OUTERWEAR', /(?:tren[çc]kot|trench)/i],
  ['BLAZER', 'OUTERWEAR', /(?:blazer)/i],
  ['VEST', 'OUTERWEAR', /(?:yelek|\bvest\b|gilet)/i],
  ['COAT', 'OUTERWEAR', /(?:mont|kaban|palto|puffer|parka|\bcoat\b)/i],
  ['JACKET', 'OUTERWEAR', /(?:ceket|jacket|bomber|biker|deri\s*ceket)/i],

  ['SNEAKER', 'SHOES', /(?:sneaker|spor\s*ayakkab|running\s*shoe|trainer)/i],
  ['BOOT', 'SHOES', /(?:\bbot\b|\bboots?\b|[çc]izme|chelsea)/i],
  ['LOAFER', 'SHOES', /(?:loafer|makosen|oxford|klasik\s*ayakkab)/i],
  ['HEELS', 'SHOES', /(?:topuklu|stiletto|heel)/i],
  ['SLIPPER', 'SHOES', /(?:terlik|sandalet|sandal|slide|mule)/i],

  ['WATCH', 'ACCESSORY', /(?:\bsaat\b|watch)/i],
  ['CAP', 'ACCESSORY', /(?:[şs]apka|bere|\bcap\b|beanie|\bhat\b)/i],
  ['BAG', 'ACCESSORY', /(?:[çc]anta|\bbag\b|tote|backpack|s[ıi]rt\s*[çc]antas)/i],
  ['GLASSES', 'ACCESSORY', /(?:g[öo]zl[üu]k|sunglass|eyewear)/i],
  ['BELT', 'ACCESSORY', /(?:kemer|\bbelt\b)/i],
  ['SCARF', 'ACCESSORY', /(?:atk[ıi]|scarf|[şs]al|fular)/i],

  ['TRACKSUIT', 'SUIT', /(?:e[şs]ofman\s*tak[ıi]m|tracksuit)/i],
  ['SUIT_SET', 'SUIT', /(?:tak[ıi]m\s*elbise|\bsuit\b)/i],
  ['DRESS', 'SUIT', /(?:elbise|\bdress\b|tulum|jumpsuit)/i]
];

const COLOR_KEYWORDS = [
  ['BLACK', /(?:siyah|\bblack\b|noir)/i],
  ['WHITE', /(?:beyaz|\bwhite\b|blanc)/i],
  ['ECRU', /(?:ekru|ecru|krem|cream|off-?white|k[ıi]r[ıi]k\s*beyaz)/i],
  ['BEIGE', /(?:bej|beige|kum|sand)/i],
  ['STONE', /(?:ta[şs]\b|vizon|taupe|stone)/i],
  ['CAMEL', /(?:camel|taba|karamel)/i],
  ['BROWN', /(?:kahverengi|kahve|\bbrown\b|[çc]ikolata)/i],
  ['CHARCOAL', /(?:antrasit|f[üu]me|charcoal|koyu\s*gri)/i],
  ['LIGHT_GRAY', /(?:a[çc][ıi]k\s*gri|light\s*gr[ae]y|melanj)/i],
  ['GRAY', /(?:\bgri\b|\bgr[ae]y\b)/i],
  ['NAVY', /(?:lacivert|\bnavy\b|indigo)/i],
  ['SKY', /(?:a[çc][ıi]k\s*mavi|bebe\s*mavi|sky\s*blue)/i],
  ['COBALT', /(?:saks\s*mavi|cobalt|kobalt)/i],
  ['DENIM', /(?:\bmavi\b|\bblue\b|denim)/i],
  ['TURQUOISE', /(?:turkuaz|turquoise|petrol)/i],
  ['OLIVE', /(?:haki|zeytin|olive|khaki)/i],
  ['MINT', /(?:mint|su\s*ye[şs]ili)/i],
  ['SAGE', /(?:ada[çc]ay[ıi]|sage)/i],
  ['GREEN', /(?:ye[şs]il|\bgreen\b|z[üu]mr[üu]t)/i],
  ['BURGUNDY', /(?:bordo|burgundy|vi[şs]ne|maroon)/i],
  ['TERRACOTTA', /(?:kiremit|terracotta|tar[çc][ıi]n)/i],
  ['RED', /(?:k[ıi]rm[ıi]z[ıi]|\bred\b)/i],
  ['BLUSH', /(?:pudra|blush|som[oa]n)/i],
  ['PINK', /(?:pembe|\bpink\b|fu[şs]ya)/i],
  ['PURPLE', /(?:\bmor\b|lila|purple|lavanta|m[üu]rd[üu]m)/i],
  ['MUSTARD', /(?:hardal|mustard)/i],
  ['YELLOW', /(?:sar[ıi]|\byellow\b)/i],
  ['ORANGE', /(?:turuncu|\borange\b)/i]
];

export function inferGarmentHints(text) {
  const s = String(text || '');
  let subCategoryHint = null;
  let categoryHint = null;
  for (const [sub, cat, rx] of SUBCAT_KEYWORDS) {
    if (rx.test(s)) {
      subCategoryHint = sub;
      categoryHint = cat;
      break;
    }
  }
  let colorHint = null;
  for (const [col, rx] of COLOR_KEYWORDS) {
    if (rx.test(s)) {
      colorHint = col;
      break;
    }
  }
  return { categoryHint, subCategoryHint, colorHint };
}

export function extractMetadataFromUrlSlug(rawUrl) {
  const cleanUrl = extractProductUrlFromText(rawUrl);
  let u;
  try {
    u = new URL(cleanUrl);
  } catch {
    return { title: '', brand: '', categoryHint: null, subCategoryHint: null, colorHint: null };
  }
  const host = u.hostname.toLowerCase().replace(/^www\./, '');
  let brand = '';
  for (const [domain, label] of DOMAIN_BRAND_MAP) {
    if (host === domain || host.endsWith('.' + domain)) {
      brand = label;
      break;
    }
  }

  // Opaque shortlinks (ty.gl, tyml.gl, app.hb.biz) carry no product slug
  if (/^(?:ty\.gl|tyml\.gl|app\.hb\.biz|bit\.ly|t\.co|linktr\.ee)$/i.test(host)) {
    return { title: '', brand: '', categoryHint: null, subCategoryHint: null, colorHint: null };
  }

  const segments = u.pathname
    .split('/')
    .map((seg) => {
      try { return decodeURIComponent(seg); } catch { return seg; }
    })
    .filter(Boolean);

  let productSlug = '';
  if (host.includes('trendyol.com') && segments.length >= 2) {
    const brandSeg = segments[0].toLowerCase();
    if (!/^(?:sr|butik|magaza|p|urun|kadin|erkek|cocuk)$/i.test(brandSeg)) {
      brand = SLUG_BRAND_ALIASES[brandSeg] || toCleanTitleCase(brandSeg);
    }
    productSlug = segments.find((seg) => /-p-\d+/i.test(seg)) || segments[1] || '';
    productSlug = productSlug.replace(/-p-\d+.*$/i, '');
  } else if (host.includes('hepsiburada.com') && segments.length >= 1) {
    productSlug = segments.find((seg) => /-p[m]?-/i.test(seg)) || segments[segments.length - 1] || '';
    productSlug = productSlug.replace(/-p[m]?-[a-z0-9]+.*$/i, '');
  } else {
    // Pick the longest descriptive slug segment
    const filtered = segments
      .filter((seg) => !/^(?:tr|en|de|fr|es|us|uk|p|pd|dp|product|products|urun|item|shop|kadin|erkek|woman|man|men|women)$/i.test(seg))
      .map((seg) => seg.replace(/\.html?$/i, '').replace(/-c\d+p\d+.*$/i, '').replace(/-p\d{5,}.*$/i, '').replace(/-\d{6,}$/i, ''));
    productSlug = filtered.sort((a, b) => b.length - a.length)[0] || '';
  }

  const title = toCleanTitleCase(productSlug);
  const hints = inferGarmentHints(`${brand} ${title} ${u.pathname}`);
  return {
    title,
    brand,
    ...hints
  };
}

// ---------------------------------------------------------------------------
// 8. Unified Multi-Layer HTML/Payload Metadata Extractor (1:1 with Android)
// ---------------------------------------------------------------------------

export function buildFriendlyFetchMessage(result, lang = 'TR') {
  const isTr = lang === 'TR';
  if (result.price != null && result.price > 0) {
    return isTr
      ? `Ürün bilgileri ve fiyat çekildi: ${result.formattedPrice}`
      : `Product details & price fetched: ${result.formattedPrice}`;
  }
  const hasPartialTitle = Boolean((result.title || '').trim() || (result.brand || '').trim());
  if (result.botBlocked && hasPartialTitle) {
    return isTr
      ? 'Site bot koruması nedeniyle fiyat otomatik alınamadı; ürün linki ve adı dolduruldu, fiyatı elle girebilirsin.'
      : 'Price could not be auto-fetched due to store protection; product link and title were filled in, so you can enter the price manually.';
  }
  if (hasPartialTitle) {
    return isTr
      ? 'Fiyat otomatik okunamadı; ürün linki ve adı dolduruldu, fiyatı elle girebilirsin.'
      : 'Price could not be auto-read; product link and title were filled in, so you can enter the price manually.';
  }
  return isTr
    ? 'Site koruması nedeniyle bilgiler otomatik alınamadı; ürün linki kaydedildi, ad ve fiyatı elle girebilirsin.'
    : 'Could not auto-fetch details due to store protection; product link was saved, so you can enter title and price manually.';
}

export function extractMetadataFromHtml(html, pageUrl = '', { statusCode = 200 } = {}) {
  const inputUrl = extractProductUrlFromText(pageUrl);
  const resolvedUrl = upgradeHttpToHttps(inputUrl) || inputUrl;
  const raw = String(html || '');

  const slugFallback = extractMetadataFromUrlSlug(resolvedUrl);
  const layers = [
    extractTrendyolFromHtml(raw, resolvedUrl),
    extractFromJsonLd(raw, resolvedUrl),
    extractFromMetaAndMicrodata(raw, resolvedUrl),
    extractStoreSpecificPatterns(raw, resolvedUrl)
  ].filter(Boolean);

  let price = null;
  let currency = 'TRY';
  let formattedPrice = '';
  let title = '';
  let brand = '';
  let colorRaw = '';
  let source = 'none';
  const imageUrls = [];

  for (const layer of layers) {
    if (price == null && layer.price != null && layer.price > 0) {
      price = layer.price;
      currency = layer.currency || 'TRY';
      formattedPrice = layer.formattedPrice || formatPrice(price, currency === 'TRY' ? 'TL' : currency);
      source = layer.source;
    }
    if (!title && layer.title) title = layer.title;
    if (!brand && layer.brand) brand = layer.brand;
    if (!colorRaw && layer.colorRaw) colorRaw = layer.colorRaw;
    if (Array.isArray(layer.imageUrls)) {
      for (const img of layer.imageUrls) {
        if (img && !imageUrls.includes(img) && imageUrls.length < 5) {
          imageUrls.push(img);
        }
      }
    }
  }

  const botBlocked = price == null && isBotChallengeHtml(raw, statusCode);
  if (botBlocked) {
    title = '';
    brand = '';
    imageUrls.length = 0;
    source = 'none';
  }

  // Fill any missing fields from URL slug (partial recovery: never zero data!)
  if (!title && slugFallback.title) {
    title = slugFallback.title;
    if (source === 'none') source = 'url_slug';
  }
  if (!brand && slugFallback.brand) {
    brand = slugFallback.brand;
    if (source === 'none') source = 'url_slug';
  }
  if (brand && title && !title.toLocaleLowerCase('tr-TR').startsWith(brand.toLocaleLowerCase('tr-TR'))) {
    // Keep title clean without duplicating brand
    title = title.trim();
  }

  const hints = inferGarmentHints(`${brand} ${title} ${colorRaw} ${resolvedUrl}`);
  const result = {
    inputUrl,
    resolvedUrl,
    title,
    brand,
    price,
    currency,
    formattedPrice,
    imageUrls,
    colorHint: hints.colorHint || slugFallback.colorHint || null,
    categoryHint: hints.categoryHint || slugFallback.categoryHint || null,
    subCategoryHint: hints.subCategoryHint || slugFallback.subCategoryHint || null,
    source,
    partial: price == null,
    botBlocked
  };
  result.userMessageTr = buildFriendlyFetchMessage(result, 'TR');
  result.userMessageEn = buildFriendlyFetchMessage(result, 'EN');
  return result;
}

export function extractPriceFromHtml(html, pageUrl = '') {
  return extractMetadataFromHtml(html, pageUrl).price;
}

// ---------------------------------------------------------------------------
// 9. Web Multi-Proxy Resilient Fetch Chain (strict AbortController timeouts)
// ---------------------------------------------------------------------------

async function fetchWithTimeout(url, options = {}, timeoutMs = FETCH_TIMEOUT_MS) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetch(url, {
      ...options,
      signal: controller.signal,
      referrerPolicy: 'no-referrer',
      credentials: 'omit'
    });
  } finally {
    clearTimeout(timer);
  }
}

async function fetchViaMicrolink(targetUrl) {
  const endpoint = `https://api.microlink.io/?url=${encodeURIComponent(targetUrl)}`;
  const res = await fetchWithTimeout(endpoint, { headers: { Accept: 'application/json' } });
  if (!res.ok) {
    return { botBlocked: res.status === 403 || res.status === 429 || res.status === 503, statusCode: res.status };
  }
  const payload = await res.json();
  const data = payload?.data;
  if (!data || typeof data !== 'object') return null;

  const resolvedUrl = upgradeHttpToHttps(data.url || targetUrl) || targetUrl;
  const title = cleanStoreTitle(data.title || '');
  const brand = decodeHtmlEntities(data.publisher || '');
  const description = decodeHtmlEntities(data.description || '');
  const imageUrls = [];
  const rawImg = data.image?.url || data.logo?.url || '';
  if (rawImg) {
    const abs = resolveAbsoluteImageUrl(rawImg, resolvedUrl);
    if (abs) imageUrls.push(abs);
  }

  let priceObj = null;
  if (data.price != null) {
    priceObj = parseNormalizedPrice(String(data.price));
  }
  if (!priceObj && description) {
    const descMeta = extractStoreSpecificPatterns(description, resolvedUrl);
    if (descMeta?.price) {
      priceObj = { value: descMeta.price, currency: descMeta.currency, formatted: descMeta.formattedPrice };
    }
  }

  const botBlocked = !priceObj && isBotChallengeHtml(`${data.title || ''} ${description}`, payload?.statusCode || 200);
  return {
    resolvedUrl,
    title: botBlocked ? '' : title,
    brand: botBlocked ? '' : brand,
    price: priceObj?.value ?? null,
    currency: priceObj?.currency || 'TRY',
    formattedPrice: priceObj?.formatted || '',
    imageUrls: botBlocked ? [] : imageUrls,
    botBlocked,
    source: 'meta'
  };
}

async function fetchViaJina(targetUrl, { bulkMode = false } = {}) {
  if (bulkMode) {
    const waitMs = JINA_BULK_MIN_INTERVAL_MS - (Date.now() - lastJinaCallMs);
    if (waitMs > 0) await new Promise((r) => setTimeout(r, waitMs));
  }
  lastJinaCallMs = Date.now();

  const endpoint = `https://r.jina.ai/${targetUrl}`;
  const res = await fetchWithTimeout(endpoint, {
    headers: { Accept: 'application/json' }
  });
  if (!res.ok) {
    return { botBlocked: res.status === 403 || res.status === 429 || res.status === 503, statusCode: res.status };
  }

  const contentType = String(res.headers.get('content-type') || '').toLowerCase();
  let resolvedUrl = targetUrl;
  let jinaTitle = '';
  let contentText = '';

  if (contentType.includes('application/json')) {
    const json = await res.json();
    const d = json?.data || {};
    if (d.url) {
      const upgraded = upgradeHttpToHttps(d.url);
      if (upgraded) resolvedUrl = upgraded;
    }
    jinaTitle = cleanStoreTitle(d.title || '');
    contentText = String(d.content || '');
  } else {
    contentText = await res.text();
  }

  const parsed = extractMetadataFromHtml(contentText, resolvedUrl);
  // Also extract markdown image links ![alt](https://...)
  const mdImgRx = /!\[[^\]]*\]\((https?:\/\/[^\s)]+)\)/gi;
  const imageUrls = [...parsed.imageUrls];
  let im;
  while ((im = mdImgRx.exec(contentText)) !== null && imageUrls.length < 5) {
    const abs = resolveAbsoluteImageUrl(im[1], resolvedUrl);
    if (abs && !/(?:logo|icon|sprite|badge|flag|pixel)/i.test(abs) && !imageUrls.includes(abs)) {
      imageUrls.push(abs);
    }
  }

  const title = parsed.botBlocked ? '' : (parsed.title || jinaTitle);
  return {
    resolvedUrl,
    title,
    brand: parsed.botBlocked ? '' : parsed.brand,
    price: parsed.price,
    currency: parsed.currency,
    formattedPrice: parsed.formattedPrice,
    imageUrls: parsed.botBlocked ? [] : imageUrls,
    botBlocked: parsed.botBlocked,
    source: parsed.source
  };
}

export function parseWorkerProductResponse(payload, fallbackUrl = '') {
  if (!payload || typeof payload !== 'object') return null;

  const resolvedUrl = upgradeHttpToHttps(payload.finalUrl || fallbackUrl) || fallbackUrl;
  const blocked = Boolean(payload.blocked);
  const ok = Boolean(payload.ok);
  const currency = detectCurrencyCode(String(payload.currency || 'TRY'));

  let price = null;
  if (typeof payload.price === 'number' && Number.isFinite(payload.price) && payload.price > 0 && payload.price < 1000000) {
    price = Math.round(payload.price * 100) / 100;
  } else if (typeof payload.price === 'string' && payload.price.trim()) {
    price = parseNormalizedPrice(payload.price, { currencyHint: currency })?.value ?? null;
  }

  const formattedPrice = price != null
    ? formatPrice(price, currency === 'TRY' ? 'TL' : currency)
    : '';

  const rawTitle = blocked ? '' : cleanStoreTitle(payload.title || '');
  const rawBrand = blocked ? '' : decodeHtmlEntities(payload.brand || '');

  const imageUrls = [];
  if (!blocked) {
    const rawImgs = [];
    if (typeof payload.imageUrl === 'string' && payload.imageUrl.trim()) {
      rawImgs.push(payload.imageUrl);
    }
    if (Array.isArray(payload.imageUrls)) {
      for (const u of payload.imageUrls) {
        if (typeof u === 'string' && u.trim()) rawImgs.push(u);
      }
    }
    for (const img of rawImgs) {
      const abs = resolveAbsoluteImageUrl(img, resolvedUrl);
      if (abs && !imageUrls.includes(abs) && imageUrls.length < 5) {
        imageUrls.push(abs);
      }
    }
  }

  const rawSource = String(payload.source || '').trim().toLowerCase();
  const source = rawSource ? `worker_${rawSource}` : 'worker';

  return {
    ok,
    blocked,
    resolvedUrl,
    title: rawTitle,
    brand: rawBrand,
    price,
    currency,
    formattedPrice,
    imageUrls,
    source
  };
}

async function fetchViaWorker(targetUrl) {
  const endpoint = `${WORKER_PROXY_ENDPOINT}?url=${encodeURIComponent(targetUrl)}`;
  try {
    const res = await fetchWithTimeout(
      endpoint,
      { headers: { Accept: 'application/json' } },
      WORKER_TIMEOUT_MS
    );
    if (!res.ok) {
      return {
        ok: false,
        blocked: res.status === 403 || res.status === 429 || res.status === 503,
        resolvedUrl: targetUrl,
        title: '',
        brand: '',
        price: null,
        currency: 'TRY',
        formattedPrice: '',
        imageUrls: [],
        source: 'worker'
      };
    }
    const payload = await res.json();
    return parseWorkerProductResponse(payload, targetUrl);
  } catch {
    return null;
  }
}

export async function fetchProductMetadata(rawUrl, { bulkMode = false } = {}) {
  const inputUrl = extractProductUrlFromText(rawUrl);
  if (!isSafePublicHttpOrHttpsUrl(inputUrl, 1500)) {
    return null;
  }
  const targetUrl = upgradeHttpToHttps(inputUrl);

  // Tier 0 (Primary Fast Path): Dedicated Dolabım Cloudflare Worker proxy (~6.5s timeout)
  const worker = await fetchViaWorker(targetUrl);
  if (worker && worker.ok && !worker.blocked && worker.price != null && worker.price > 0) {
    const resolvedUrl = worker.resolvedUrl || targetUrl;
    const slugFallback = extractMetadataFromUrlSlug(resolvedUrl);
    const title = worker.title || slugFallback.title || '';
    const brand = worker.brand || slugFallback.brand || '';
    const hints = inferGarmentHints(`${brand} ${title} ${resolvedUrl}`);
    const result = {
      inputUrl,
      resolvedUrl,
      title,
      brand,
      price: worker.price,
      currency: worker.currency || 'TRY',
      formattedPrice: worker.formattedPrice || formatPrice(worker.price, (worker.currency || 'TRY') === 'TRY' ? 'TL' : worker.currency),
      imageUrls: worker.imageUrls,
      colorHint: hints.colorHint || slugFallback.colorHint || null,
      categoryHint: hints.categoryHint || slugFallback.categoryHint || null,
      subCategoryHint: hints.subCategoryHint || slugFallback.subCategoryHint || null,
      source: worker.source || 'worker',
      partial: false,
      botBlocked: false
    };
    result.userMessageTr = buildFriendlyFetchMessage(result, 'TR');
    result.userMessageEn = buildFriendlyFetchMessage(result, 'EN');
    return result;
  }

  // Fallback Tier: Run CORS-verified bridges in parallel with strict 5.5s AbortController caps
  const fallbackTarget = (worker?.resolvedUrl && worker.resolvedUrl !== targetUrl)
    ? worker.resolvedUrl
    : targetUrl;

  const [jinaSettled, microSettled] = await Promise.allSettled([
    fetchViaJina(fallbackTarget, { bulkMode }),
    fetchViaMicrolink(fallbackTarget)
  ]);

  const jina = jinaSettled.status === 'fulfilled' ? jinaSettled.value : null;
  const micro = microSettled.status === 'fulfilled' ? microSettled.value : null;

  const resolvedUrl =
    (worker?.resolvedUrl && worker.resolvedUrl !== targetUrl ? worker.resolvedUrl : null) ||
    (jina?.resolvedUrl && jina.resolvedUrl !== fallbackTarget ? jina.resolvedUrl : null) ||
    (micro?.resolvedUrl && micro.resolvedUrl !== fallbackTarget ? micro.resolvedUrl : null) ||
    fallbackTarget;

  const slugFallback = extractMetadataFromUrlSlug(resolvedUrl);

  const price = worker?.price ?? jina?.price ?? micro?.price ?? null;
  const currency = worker?.price != null
    ? (worker.currency || 'TRY')
    : (jina?.price != null ? (jina.currency || 'TRY') : (micro?.currency || 'TRY'));
  const formattedPrice = price != null
    ? (worker?.formattedPrice || jina?.formattedPrice || micro?.formattedPrice || formatPrice(price, currency === 'TRY' ? 'TL' : currency))
    : '';

  const workerTitle = !worker?.blocked && worker?.title ? worker.title : '';
  const workerBrand = !worker?.blocked && worker?.brand ? worker.brand : '';
  const workerImages = !worker?.blocked && Array.isArray(worker?.imageUrls) ? worker.imageUrls : [];

  const title = workerTitle || (micro?.title && micro.title.length >= 4 ? micro.title : '') || jina?.title || slugFallback.title || '';
  const brand = workerBrand || micro?.brand || jina?.brand || slugFallback.brand || '';

  const imageUrls = [];
  for (const img of [...workerImages, ...(micro?.imageUrls || []), ...(jina?.imageUrls || [])]) {
    if (img && !imageUrls.includes(img) && imageUrls.length < 5) imageUrls.push(img);
  }

  const botBlocked = price == null && Boolean(worker?.blocked || jina?.botBlocked || micro?.botBlocked);
  const source = price != null
    ? (worker?.price != null ? (worker.source || 'worker') : (jina?.price != null ? (jina.source || 'store_pattern') : 'meta'))
    : ((title || brand) ? (workerTitle || workerBrand ? (worker.source || 'worker') : (micro?.title || jina?.title ? 'meta' : 'url_slug')) : 'none');

  const hints = inferGarmentHints(`${brand} ${title} ${resolvedUrl}`);
  const result = {
    inputUrl,
    resolvedUrl,
    title,
    brand,
    price,
    currency,
    formattedPrice,
    imageUrls,
    colorHint: hints.colorHint || slugFallback.colorHint || null,
    categoryHint: hints.categoryHint || slugFallback.categoryHint || null,
    subCategoryHint: hints.subCategoryHint || slugFallback.subCategoryHint || null,
    source,
    partial: price == null,
    botBlocked
  };
  result.userMessageTr = buildFriendlyFetchMessage(result, 'TR');
  result.userMessageEn = buildFriendlyFetchMessage(result, 'EN');
  return result;
}

export async function fetchProductPrice(rawUrl, opts = {}) {
  const meta = await fetchProductMetadata(rawUrl, opts);
  return meta?.price ?? null;
}

// ---------------------------------------------------------------------------
// 10. Wishlist Auto-Check & Notification Helpers
// ---------------------------------------------------------------------------

export const AUTO_PRICE_CHECK_INTERVAL_MS = 45 * 60 * 1000; // 45 minutes (1:1 with Android)
const PRICE_EPSILON = 0.5;
const MAX_PRICE_HISTORY_POINTS = 20;

export function calculateDiscountPercent(originalPrice, currentPrice) {
  const orig = Number(originalPrice);
  const cur = Number(currentPrice);
  if (!Number.isFinite(orig) || !Number.isFinite(cur) || orig <= 0 || cur <= 0 || cur >= orig - PRICE_EPSILON) {
    return 0;
  }
  return Math.max(0, Math.min(99, Math.round(((orig - cur) / orig) * 100)));
}

export function shouldRunAutoPriceCheck(intervalMs = AUTO_PRICE_CHECK_INTERVAL_MS) {
  if (!isPriceReminderEnabled()) return false;
  try {
    const last = Number(window.localStorage?.getItem(LAST_AUTO_CHECK_KEY) || 0);
    return !Number.isFinite(last) || (Date.now() - last) >= intervalMs;
  } catch {
    return false;
  }
}

export function markAutoPriceCheckDone() {
  try {
    window.localStorage?.setItem(LAST_AUTO_CHECK_KEY, String(Date.now()));
  } catch {
    // ignore storage restrictions
  }
}

export async function requestPriceNotificationPermission() {
  if (typeof window === 'undefined' || !('Notification' in window)) return 'unsupported';
  if (Notification.permission === 'granted') return 'granted';
  if (Notification.permission === 'denied') return 'denied';
  try {
    return await Notification.requestPermission();
  } catch {
    return 'default';
  }
}

export function applyFetchedPriceToItem(item, fetchedPrice, _lang = 'TR', nowMs = Date.now()) {
  const newPrice = Number(fetchedPrice);
  if (!item || !Number.isFinite(newPrice) || newPrice <= 0) {
    return {
      updatedItem: item,
      dropped: false,
      priceIncreased: false,
      discountEnded: false,
      changed: false,
      previousPrice: 0,
      newPrice: 0,
      discountPercent: 0,
      formatted: ''
    };
  }
  const currentPrice = Number(item.lastCheckedPrice) > 0
    ? Number(item.lastCheckedPrice)
    : (parsePrice(item.priceText) || 0);
  const hadActiveDiscount = Boolean(item.priceDropped) && Number(item.previousPrice) > currentPrice + PRICE_EPSILON;
  const originalPrice = hadActiveDiscount
    ? Number(item.previousPrice)
    : (currentPrice > 0 ? currentPrice : newPrice);
  const formatted = formatPrice(newPrice, item.priceText || 'TL');

  let dropped = false;
  let priceIncreased = false;
  let discountEnded = false;
  let nextPriceDropped = false;
  let nextPreviousPrice = 0;
  let notifyFromPrice = 0;

  if (currentPrice > 0 && newPrice < currentPrice - PRICE_EPSILON) {
    const refOriginal = Math.max(originalPrice, currentPrice);
    dropped = true;
    notifyFromPrice = currentPrice;
    nextPriceDropped = newPrice < refOriginal - PRICE_EPSILON;
    nextPreviousPrice = nextPriceDropped ? refOriginal : 0;
  } else if (currentPrice > 0 && newPrice > currentPrice + PRICE_EPSILON) {
    priceIncreased = true;
    if (hadActiveDiscount && newPrice < originalPrice - PRICE_EPSILON) {
      // Partial price rise: still discounted vs original pre-discount price
      nextPriceDropped = true;
      nextPreviousPrice = originalPrice;
    } else {
      // Price reached or exceeded pre-discount original price (or non-discounted item rose)
      discountEnded = Boolean(item.priceDropped);
      nextPriceDropped = false;
      nextPreviousPrice = 0;
    }
  } else {
    // Unchanged price or first baseline check: keep only a genuinely valid discount
    const stillValidDiscount = Boolean(item.priceDropped) && Number(item.previousPrice) > newPrice + PRICE_EPSILON;
    discountEnded = Boolean(item.priceDropped) && !stillValidDiscount;
    nextPriceDropped = stillValidDiscount;
    nextPreviousPrice = stillValidDiscount ? Number(item.previousPrice) : 0;
  }

  const discountPercent = nextPriceDropped ? calculateDiscountPercent(nextPreviousPrice, newPrice) : 0;
  const prevHistory = Array.isArray(item.priceHistory) ? item.priceHistory : [];
  const lastRecorded = prevHistory.length > 0 ? prevHistory[prevHistory.length - 1] : null;
  const shouldRecordPoint = !lastRecorded || Math.abs(Number(lastRecorded.price) - newPrice) > PRICE_EPSILON;
  const nextHistory = shouldRecordPoint
    ? [...prevHistory, { price: newPrice, checkedAtMs: nowMs }].slice(-MAX_PRICE_HISTORY_POINTS)
    : prevHistory;

  const changed =
    Math.abs(newPrice - currentPrice) > PRICE_EPSILON ||
    item.priceText !== formatted ||
    Boolean(item.priceDropped) !== nextPriceDropped ||
    Math.abs((Number(item.previousPrice) || 0) - nextPreviousPrice) > PRICE_EPSILON ||
    Number(item.lastCheckedPrice || 0) <= 0;

  return {
    dropped,
    priceIncreased,
    discountEnded,
    changed,
    previousPrice: notifyFromPrice,
    newPrice,
    discountPercent,
    formatted,
    updatedItem: {
      ...item,
      priceText: formatted,
      lastCheckedPrice: newPrice,
      previousPrice: nextPreviousPrice,
      priceDropped: nextPriceDropped,
      priceHistory: nextHistory
    }
  };
}

export function showPriceDropBrowserNotification(title, body) {
  if (!isPriceReminderEnabled()) return;
  if (typeof window === 'undefined' || !('Notification' in window)) return;
  if (Notification.permission !== 'granted') return;
  try {
    if ('serviceWorker' in navigator) {
      navigator.serviceWorker.ready.then((reg) => reg.showNotification(title, { body, icon: './icons/icon-192.png' })).catch(() => {});
      return;
    }
    new Notification(title, {
      body,
      icon: './icons/icon-192.png',
      badge: './icons/icon-192.png'
    });
  } catch {
    // ignore on platforms without direct Notification constructor
  }
}
