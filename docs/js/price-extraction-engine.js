import { isSafePublicHttpsUrl, isSafePublicHttpOrHttpsUrl } from './security.js';
import {
  detectCurrencyCode as baseDetectCurrencyCode,
  formatPrice,
  parseNormalizedPrice as baseParseNormalizedPrice
} from './recommendation-engine.js';

export { formatPrice };

const PRICE_EPSILON = 0.5;

const TRACKING_PARAM_NAMES = new Set([
  'fbclid', 'gclid', 'srsltid', 'yclid', 'dclid', 'wbraid', 'gbraid',
  'mc_cid', 'mc_eid', 'igshid', 'si', '_ga', '_gl', 'ref', 'ref_src',
  'ttclid', 'msclkid', 'gad_source', 'epik', 'fb_action_ids',
  'fb_action_types', 'fb_source', '_hsenc', '_hsmi', 'spm', 'scm',
  'adjust_t', 'adjust_campaign', 'adjust_adgroup', 'adjust_creative'
]);

const MOBILE_HOST_REWRITES = {
  'm.trendyol.com': 'www.trendyol.com',
  'm.zara.com': 'www.zara.com',
  'm.bershka.com': 'www.bershka.com',
  'm.pullandbear.com': 'www.pullandbear.com',
  'm.stradivarius.com': 'www.stradivarius.com',
  'm.massimodutti.com': 'www.massimodutti.com',
  'm.shopier.com': 'www.shopier.com',
  'm.hepsiburada.com': 'www.hepsiburada.com'
};

const SHORTLINK_HOSTS = new Set([
  'ty.gl', 'tyml.gl', 'app.hb.biz', 'bit.ly', 't.co', 'linktr.ee',
  'tinyurl.com', 'ow.ly', 'rb.gy', 'cutt.ly', 'buff.ly', 'goo.gl'
]);

const NON_PRODUCT_PRICE_PHRASE_RX = /(?:taksit|ayl[ıi]k|\/ay\b|vade|pe[şs]in fiyat[ıi]na|installment|per\s*month|\/mo\b|kargo|teslimat|shipping|delivery|[üu]cretsiz|bedava|kupon|coupon|puan|cashback|kazan[çc]|minimum\s*sepet|sepet\s*toplam|cart\s*total|alt\s*limit|ve\s*[üu]zeri|ve\s*[üu]st[üu]|indirim\s*kodu|hediye\s*[çc]eki|kald[ıi]\b)/i;
const INSTALLMENT_MULT_RX = /\b\d{1,2}\s*[x×]\s*(?:₺|tl|try|\$|€|£)?\s*\d/i;
const BOT_CHALLENGE_RX = /(?:cf-browser-verification|challenges\.cloudflare\.com|cf-turnstile|just a moment\.\.\.|attention required!\s*\|\s*cloudflare|captcha-delivery\.com|datadome|px-captcha|_pxhd|perimeterx|h-captcha|verify you are human|verifying your connection|robot olmad[ıi][ğg][ıi]n[ıi]z[ıi]|access denied.*reference\s*#|enable javascript and cookies to continue|request unsuccessful\.?\s*incapsula|bm-verify|sec-if-cpt-container)/i;
const PASSIVE_RECAPTCHA_RX = /\bg-recaptcha\b/i;

const SINGLE_PRODUCT_URL_RX = /(?:\/products\/[^/?#]+|-c\d+p\d+\.html|-p\d{5,}\.html|-p-\d{4,}(?:[/?#]|$)|[?&]contentId=\d{4,}|-pm?-[a-z0-9]+|\/dp\/[a-z0-9]{8,}|shopier\.com\/(?:s\/product\/|\d{5,}))/i;
const INDITEX_CATEGORY_URL_RX = /(?:-(?:c|l|n)\d+\.html(?:[?#]|$)|\/h-(?:man|woman|kids|teen)\.html(?:[?#]|$))/i;
const GENERIC_CATEGORY_PATH_RX = /\/(?:kategori|kategoriler|koleksiyon|koleksiyonlar|collections?|categor(?:y|ies)|catalog|highlight|yeni-gelenler|new-in|tum-urunler|all-products|indirim|sale|kampanya|butik\/liste|marka|search|arama)(?:\/|$)/i;

const INDITEX_HOST_RX = /(?:zara\.com|bershka\.com|pullandbear\.com|stradivarius\.com|massimodutti\.com|oysho\.com)/i;
const SHOPIER_HOST_RX = /shopier\.com/i;
const SHOPIFY_PATH_RX = /^(.+\/products\/([^/?#]+))/i;

const PRICE_TOKEN_RX = /(?:(?:₺|TL|TRY|\$|€|£)\s*([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?|[0-9]+(?:[.,][0-9]{1,2})?)|([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?|[0-9]+(?:[.,][0-9]{1,2})?)\s*(?:₺|TL|TRY|\$|€|£))/gi;
const GLUED_DISCOUNT_PAIR_RX = /%\s*\d{1,2}\s*(?:₺|TL|TRY|\$|€|£)?\s*([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?)\s*(?:₺|TL|TRY|\$|€|£)\s*([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?)/i;

const NAMED_ENTITIES = {
  amp: '&', lt: '<', gt: '>', quot: '"', apos: "'", nbsp: ' ',
  rsquo: "'", lsquo: "'", ldquo: '"', rdquo: '"', ndash: '-', mdash: '-',
  uuml: 'ü', Uuml: 'Ü', ouml: 'ö', Ouml: 'Ö', ccedil: 'ç', Ccedil: 'Ç',
  euro: '€', pound: '£', times: '×', trade: '', reg: '', copy: ''
};

const STORE_TITLE_SUFFIX_RX = /\s*(?:[|\-–—•·]\s*(?:trendyol(?:\.com)?|hepsiburada(?:\.com)?|zara(?:\s+t[üu]rkiye)?|pull&bear(?:\s+t[üu]rkiye)?|bershka(?:\s+t[üu]rkiye)?|stradivarius(?:\s+t[üu]rkiye)?|mavi(?:\.com)?|lc\s*waikiki|lcw(?:\.com)?|koton(?:\.com)?|defacto(?:\.com\.tr)?|boyner(?:\.com\.tr)?|h&m(?:\s+tr)?|nike(?:\s+tr)?|adidas(?:\s+t[üu]rkiye)?|mango(?:\s+t[üu]rkiye)?|flaw\s*wear|thelood|voidtr|slatra|griffyn|shopier|fiyat[ıi],?\s*yorumlar[ıi].*))\s*$/i;

const DOMAIN_BRAND_MAP = [
  ['flawwears.com', 'Flaw Wear'],
  ['flawwear.com', 'Flaw Wear'],
  ['flawwear.com.tr', 'Flaw Wear'],
  ['voidtr.com', 'VOID'],
  ['thelood.com.tr', 'Thelood'],
  ['thelood.com', 'Thelood'],
  ['slatra.com.tr', 'SLATRA'],
  ['slatra.com', 'SLATRA'],
  ['griffynofficial.com', 'Griffyn'],
  ['griffyn.com.tr', 'Griffyn'],
  ['shopier.com', 'Shopier'],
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
  'defacto': 'DeFacto',
  'flaw-wear': 'Flaw Wear',
  'the-lood': 'Thelood'
};

const TR_SLUG_WORD_MAP = {
  tisort: 'Tişört', tshirt: 'Tişört', gomlek: 'Gömlek', esofman: 'Eşofman',
  sort: 'Şort', sapka: 'Şapka', canta: 'Çanta', gozluk: 'Gözlük',
  hirka: 'Hırka', trenckot: 'Trençkot', ayakkabi: 'Ayakkabı', kirmizi: 'Kırmızı',
  yesil: 'Yeşil', sari: 'Sarı', kadin: 'Kadın', erkek: 'Erkek',
  buyuk: 'Büyük', kucuk: 'Küçük', uzun: 'Uzun', kisa: 'Kısa',
  duz: 'Düz', sisme: 'Şişme', yagmurluk: 'Yağmurluk', kurk: 'Kürk',
  yun: 'Yün', orgu: 'Örgü', dokuma: 'Dokuma', cizgili: 'Çizgili',
  cicekli: 'Çiçekli', acik: 'Açık', tas: 'Taş', atki: 'Atkı',
  takim: 'Takım', sal: 'Şal', corap: 'Çorap', gunluk: 'Günlük',
  kislik: 'Kışlık', nakisli: 'Nakışlı', paca: 'Paça'
};

const SUBCAT_KEYWORDS = [
  ['HOODIE', 'TOP', /(?:hoodie|kap[üu][şs]onlu)/i],
  ['SWEATSHIRT', 'TOP', /(?:sweatshirt|sweat\b)/i],
  ['CARDIGAN', 'TOP', /(?:h[ıi]rka|cardigan)/i],
  ['SWEATER', 'TOP', /(?:kazak|triko|sweater|knit|pullover)/i],
  ['POLO', 'TOP', /\bpolo\b/i],
  ['SHIRT', 'TOP', /(?:g[öo]mlek|shirt|blouse|bluz)/i],
  ['CROP_TOP', 'TOP', /(?:crop|bustiyer|b[üu]stiyer)/i],
  ['TANK', 'TOP', /(?:atlet|tank\s*top|ask[ıi]l[ıi])/i],
  ['TSHIRT', 'TOP', /(?:ti[şs][öo]rt|t-?shirt|\btee\b|long\s*sleeve)/i],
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
  ['GREEN', /(?:ye[şs]il|\bgreen\b|z[üu]mr[üu]t|yosun)/i],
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

// ---------------------------------------------------------------------------
// 1. URL Normalization, Tracking Strip & Entity Decoding (1:1 with Android)
// ---------------------------------------------------------------------------

function encodeNonAsciiUrl(url) {
  let out = '';
  for (let i = 0; i < url.length; i++) {
    const code = url.charCodeAt(i);
    if (code < 0x80) {
      out += url[i];
    } else {
      const cp = url.codePointAt(i);
      const ch = String.fromCodePoint(cp);
      if (cp > 0xFFFF) i++;
      out += encodeURIComponent(ch);
    }
  }
  return out;
}

export function stripTrackingParameters(url) {
  const s = String(url || '');
  if (!s || !/^https?:\/\//i.test(s)) return s;
  let u;
  try {
    u = new URL(s);
  } catch {
    return s;
  }
  const rawHost = u.hostname.toLowerCase();
  const rewrittenHost = MOBILE_HOST_REWRITES[rawHost] || rawHost;
  let changed = rewrittenHost !== rawHost;

  const rawQuery = u.search ? u.search.slice(1) : '';
  let cleanedQuery = '';
  if (rawQuery) {
    const parts = rawQuery.split('&').filter((part) => {
      if (!part) return false;
      const key = part.split('=')[0].toLowerCase();
      if (key.startsWith('utm_') || TRACKING_PARAM_NAMES.has(key)) {
        changed = true;
        return false;
      }
      return true;
    });
    cleanedQuery = parts.join('&');
  }
  if (!changed) return s;
  const portPart = u.port && u.port !== '80' && u.port !== '443' ? `:${u.port}` : '';
  const queryPart = cleanedQuery ? `?${cleanedQuery}` : '';
  const hashPart = u.hash || '';
  return `${u.protocol}//${rewrittenHost}${portPart}${u.pathname}${queryPart}${hashPart}`;
}

export function extractProductUrlFromText(raw) {
  const trimmed = String(raw || '').trim();
  if (!trimmed) return '';
  const m = trimmed.match(/https?:\/\/[^\s<>"'`]+/i);
  const candidate = m ? m[0].replace(/[.,;)\]>\?!'"»”]+$/, '') : trimmed;
  return stripTrackingParameters(encodeNonAsciiUrl(candidate));
}

export function normalizeProductUrl(raw) {
  return extractProductUrlFromText(raw);
}

export function isSafeProductUrl(raw) {
  const clean = extractProductUrlFromText(raw);
  return isSafePublicHttpOrHttpsUrl(clean, 1500);
}

export function upgradeHttpToHttps(rawUrl) {
  const clean = extractProductUrlFromText(rawUrl);
  if (!isSafePublicHttpOrHttpsUrl(clean, 1500)) return '';
  return clean.toLowerCase().startsWith('http://') ? 'https://' + clean.slice(7) : clean;
}

export function buildShopifyJsonUrls(rawUrl) {
  const clean = upgradeHttpToHttps(rawUrl);
  if (!clean) return [];
  let u;
  try {
    u = new URL(clean);
  } catch {
    return [];
  }
  const m = u.pathname.match(SHOPIFY_PATH_RX);
  if (!m) return [];
  const basePath = m[1].replace(/\/+$/, '');
  if (/\.(?:js|json)$/i.test(basePath)) return [clean];
  return [`https://${u.hostname}${basePath}.js`, `https://${u.hostname}${basePath}.json`];
}

export function extractQueryParam(urlStr, name) {
  try {
    const u = new URL(urlStr);
    for (const [k, v] of u.searchParams.entries()) {
      if (k.toLowerCase() === name.toLowerCase()) return v;
    }
  } catch {
    // ignore invalid URL
  }
  return null;
}

export function decodeHtmlEntities(input) {
  let s = String(input ?? '');
  if (!s) return '';
  s = s.replace(/\\u([0-9a-fA-F]{4})/g, (_, hex) => {
    const code = parseInt(hex, 16);
    return Number.isNaN(code) ? _ : String.fromCharCode(code);
  });
  s = s.replace(/&#x([0-9a-fA-F]{1,6});/gi, (_, hex) => {
    const code = parseInt(hex, 16);
    return Number.isNaN(code) || code <= 0 ? '' : String.fromCodePoint(code);
  });
  s = s.replace(/&#(\d{1,7});/g, (_, dec) => {
    const code = parseInt(dec, 10);
    return Number.isNaN(code) || code <= 0 ? '' : String.fromCodePoint(code);
  });
  s = s.replace(/&([a-zA-Z]+);/g, (full, name) => (name in NAMED_ENTITIES ? NAMED_ENTITIES[name] : full));
  return s.replace(/\u00A0/g, ' ').replace(/\s+/g, ' ').trim();
}

export function resolveAbsoluteImageUrl(rawUrl, pageUrl = '') {
  const raw = decodeHtmlEntities(String(rawUrl || '')).trim();
  if (!raw || /^(?:data:|javascript:|blob:)/i.test(raw)) return '';
  let candidate = raw;
  if (candidate.startsWith('//')) {
    candidate = 'https:' + candidate;
  } else if (candidate.startsWith('/')) {
    if (/^\/ty\d+\//i.test(candidate) || /^\/mnresize\//i.test(candidate)) {
      candidate = 'https://cdn.dsmcdn.com' + candidate;
    } else if (pageUrl) {
      try { candidate = new URL(candidate, pageUrl).toString(); } catch { return ''; }
    } else {
      return '';
    }
  } else if (!/^https?:\/\//i.test(candidate)) {
    if (/^ty\d+\//i.test(candidate)) {
      candidate = 'https://cdn.dsmcdn.com/' + candidate;
    } else if (pageUrl) {
      try { candidate = new URL(candidate, pageUrl).toString(); } catch { return ''; }
    } else {
      return '';
    }
  }
  if (candidate.toLowerCase().startsWith('http://')) {
    candidate = 'https://' + candidate.slice(7);
  }
  candidate = encodeNonAsciiUrl(candidate.replace(/\s+/g, '%20'));
  return isSafePublicHttpsUrl(candidate, 1500) ? candidate : '';
}

// ---------------------------------------------------------------------------
// 2. Currency & Number Normalization (1:1 with Android)
// ---------------------------------------------------------------------------

export function detectCurrencyCode(text = '', urlHint = '') {
  const s = String(text || '');
  if (/(?:₺|\bTL\b|\bTRY\b)/i.test(s)) return 'TRY';
  if (/(?:\$|\bUSD\b)/i.test(s)) return 'USD';
  if (/(?:€|\bEUR\b)/i.test(s)) return 'EUR';
  if (/(?:£|\bGBP\b)/i.test(s)) return 'GBP';
  const u = String(urlHint || '');
  if (u) {
    if (/(?:\/tr\/|\.com\.tr|\.tr\/|trendyol|hepsiburada|flawwear|voidtr|thelood|slatra|griffyn|shopier|mavi\.com|lcw|koton|defacto|boyner)/i.test(u)) {
      return 'TRY';
    }
    if (/(?:\/en-us\/|\/us\/)/i.test(u)) return 'USD';
    if (/(?:\/de\/|\/fr\/|\/es\/|\/it\/|\/eu\/)/i.test(u)) return 'EUR';
    if (/(?:\/uk\/|\/gb\/|\.co\.uk)/i.test(u)) return 'GBP';
  }
  return baseDetectCurrencyCode(s);
}

export function formatPriceForCurrency(value, currency = 'TRY') {
  const code = String(currency || 'TRY').toUpperCase();
  const tpl = code === 'USD' ? 'USD' : code === 'EUR' ? 'EUR' : code === 'GBP' ? 'GBP' : 'TL';
  return formatPrice(value, tpl);
}

export function parseNormalizedPrice(text, { currencyHint = '', minValue = 1, maxValue = 1000000 } = {}) {
  const cleaned = String(text || '').replace(/\u00A0/g, ' ').replace(/\s+/g, ' ').trim();
  if (!cleaned) return null;
  if (NON_PRODUCT_PRICE_PHRASE_RX.test(cleaned) || INSTALLMENT_MULT_RX.test(cleaned)) {
    return null;
  }
  return baseParseNormalizedPrice(cleaned, { currencyHint, minValue, maxValue });
}

export function parsePrice(text) {
  return parseNormalizedPrice(text)?.value ?? null;
}

export function normalizeMinorUnitPrice(rawMinor, currency = 'TRY') {
  const n = Number(rawMinor);
  if (!Number.isFinite(n) || n <= 0 || n >= 100000000) return null;
  const value = Math.round((n / 100) * 100) / 100;
  if (value < 1 || value >= 1000000) return null;
  const curr = detectCurrencyCode(currency);
  return { value, currency: curr, formatted: formatPriceForCurrency(value, curr) };
}

function roundPrice(v) {
  return Math.round(v * 100) / 100;
}

function validOriginal(current, original) {
  if (current == null || original == null) return null;
  const c = Number(current);
  const o = Number(original);
  if (!Number.isFinite(c) || !Number.isFinite(o) || o <= c + PRICE_EPSILON || o >= 1000000) return null;
  if (o > c * 15) return null;
  return roundPrice(o);
}

export function calculateDiscountPercent(originalPrice, currentPrice) {
  const orig = Number(originalPrice);
  const cur = Number(currentPrice);
  if (!Number.isFinite(orig) || !Number.isFinite(cur) || orig <= 0 || cur <= 0 || cur >= orig - PRICE_EPSILON) {
    return 0;
  }
  return Math.max(0, Math.min(99, Math.round(((orig - cur) / orig) * 100)));
}

// ---------------------------------------------------------------------------
// 3. Bot / WAF Challenge Detection & Safe JSON Helpers
// ---------------------------------------------------------------------------

export function isCategoryPageUrl(rawUrl) {
  const clean = extractProductUrlFromText(rawUrl);
  if (!clean) return false;
  let u;
  try { u = new URL(clean); } catch { return false; }
  const host = u.hostname.toLowerCase().replace(/^www\./, '');
  if (SHORTLINK_HOSTS.has(host)) return false;

  const path = u.pathname || '';
  const pathAndQuery = u.search ? `${path}${u.search}` : path;

  if (SINGLE_PRODUCT_URL_RX.test(pathAndQuery) || SINGLE_PRODUCT_URL_RX.test(clean)) {
    return false;
  }
  if (INDITEX_HOST_RX.test(host) && INDITEX_CATEGORY_URL_RX.test(path)) {
    return true;
  }
  if (host.includes('trendyol.com') && /^\/sr(?:\/|$)/i.test(path)) {
    return true;
  }
  if (GENERIC_CATEGORY_PATH_RX.test(path)) {
    return true;
  }
  const trimmedPath = path.replace(/^\/+|\/+$/g, '');
  if (!trimmedPath || /^(?:tr|en|de|fr|es|us|uk)(?:\/(?:tr|en|kadin|erkek|woman|man|women|men))?$/i.test(trimmedPath)) {
    return true;
  }
  return false;
}

export function isBotChallengeHtml(html, statusCode = 200) {
  if (statusCode === 403 || statusCode === 429 || statusCode === 503 || statusCode === 556) {
    return true;
  }
  const text = String(html || '');
  if (!text) return false;
  const sample = text.slice(0, 60000);
  const lower = text.toLowerCase();

  // Check FULL HTML (Ticimax productDetailModel & JSON-LD often appear past 240 KB!)
  // so valid product pages with passive Cloudflare/reCAPTCHA scripts NEVER false-positive.
  const hasRealProductSignals =
    lower.includes('productdetailmodel') ||
    lower.includes('__next_data__') ||
    lower.includes('__product_detail_app_initial_state__') ||
    lower.includes('__envoy_product-detail__props') ||
    (lower.includes('application/ld+json') && lower.includes('"product')) ||
    lower.includes('product:price:amount') ||
    lower.includes('og:price:amount') ||
    lower.includes('shopier-store--product-price') ||
    lower.includes('woocommerce-price-amount');
  if (hasRealProductSignals) return false;

  if (text.length < 8000 && (
    /bm-verify/i.test(sample) ||
    (/<title>\s*(?:&nbsp;|\u00A0)?\s*<\/title>/i.test(sample) && /http-equiv\s*=\s*["']?refresh/i.test(sample))
  )) {
    return true;
  }
  if (BOT_CHALLENGE_RX.test(sample)) return true;
  if (text.length < 25000 && PASSIVE_RECAPTCHA_RX.test(sample)) return true;
  return false;
}

function safeJsonParse(raw) {
  const s = String(raw || '').trim();
  if (!s) return null;
  try {
    return JSON.parse(s);
  } catch {
    // Sanitize raw unescaped control chars inside CMS JSON-LD strings
    try {
      const sanitized = s.replace(/[\u0000-\u001F]/g, (ch) => (ch === '\n' || ch === '\r' || ch === '\t' ? ' ' : ''));
      return JSON.parse(sanitized);
    } catch {
      return null;
    }
  }
}

function extractBalancedJsonAfter(text, markerIndex, maxLen = 900000) {
  const start = text.indexOf('{', markerIndex);
  if (start < 0 || start - markerIndex > 60) return null;
  let depth = 0;
  let inString = false;
  let escaped = false;
  const limit = Math.min(text.length, start + maxLen);
  for (let i = start; i < limit; i++) {
    const ch = text[i];
    if (inString) {
      if (escaped) escaped = false;
      else if (ch === '\\') escaped = true;
      else if (ch === '"') inString = false;
      continue;
    }
    if (ch === '"') inString = true;
    else if (ch === '{') depth++;
    else if (ch === '}') {
      depth--;
      if (depth === 0) return text.slice(start, i + 1);
    }
  }
  return null;
}

function extractEnclosingJsonObject(text, insidePos, maxBackScan = 25000, maxObjLen = 250000) {
  let depth = 0;
  let inString = false;
  const minStart = Math.max(0, insidePos - maxBackScan);
  let objStart = -1;
  for (let i = insidePos; i >= minStart; i--) {
    const ch = text[i];
    if (ch === '"' && (i === 0 || text[i - 1] !== '\\')) {
      inString = !inString;
    } else if (!inString) {
      if (ch === '}') depth++;
      else if (ch === '{') {
        if (depth === 0) {
          objStart = i;
          break;
        }
        depth--;
      }
    }
  }
  if (objStart < 0) return null;
  return extractBalancedJsonAfter(text, objStart, maxObjLen);
}

// ---------------------------------------------------------------------------
// 4. Platform-Specific Extractors (Shopify, İkas, Ticimax, Woo, Trendyol, Inditex, Shopier)
// ---------------------------------------------------------------------------

export function parseShopifyProductJson(jsonText, pageUrl = '') {
  const layer = parseShopifyJsonLayer(jsonText, pageUrl, 'shopify_json');
  if (!layer) return null;
  return buildResultFromSingleLayer(layer, pageUrl, false);
}

function parseShopifyJsonLayer(jsonText, pageUrl, source) {
  const root = typeof jsonText === 'string' ? safeJsonParse(jsonText) : jsonText;
  if (!root || typeof root !== 'object') return null;
  const isDotJsonWrapped = Boolean(root.product && typeof root.product === 'object');
  const product = isDotJsonWrapped ? root.product : root;

  const variants = Array.isArray(product.variants) ? product.variants.filter((v) => v && typeof v === 'object') : [];
  const requestedVariantId = extractQueryParam(pageUrl, 'variant');

  let chosenVariant = requestedVariantId
    ? variants.find((v) => String(v.id ?? '') === String(requestedVariantId))
    : null;
  if (!chosenVariant) chosenVariant = variants.find((v) => v.available === true) || variants[0] || null;

  const currency = detectCurrencyCode(
    String(chosenVariant?.price_currency || product.currency || ''),
    pageUrl
  );

  const readAmount = (raw) => {
    if (raw == null) return null;
    if (typeof raw === 'number' && Number.isFinite(raw) && raw > 0) {
      // Shopify numeric prices (.js, ShopifyAnalytics meta.product, embedded product JSON)
      // are integer minor units (cents/kuruş, e.g. 174900 -> 1749.00).
      const asMajor = (Number.isInteger(raw) && raw >= 100) ? roundPrice(raw / 100) : roundPrice(raw);
      return asMajor >= 1 && asMajor < 1000000 ? asMajor : null;
    }
    if (typeof raw === 'string') return parseNormalizedPrice(raw, { currencyHint: currency })?.value ?? null;
    return null;
  };

  const currentPrice = readAmount(chosenVariant?.price) ?? readAmount(product.price) ?? readAmount(product.price_min);
  const rawCompare = chosenVariant
    ? readAmount(chosenVariant.compare_at_price)
    : readAmount(product.compare_at_price);
  const originalPrice = validOriginal(currentPrice, rawCompare);

  const title = decodeHtmlEntities(product.title || '');
  const brand = decodeHtmlEntities(product.vendor || '');
  const inStock = chosenVariant?.available ?? product.available ?? null;

  const imageUrls = [];
  const rawImgs = Array.isArray(product.images) ? product.images : [];
  for (const item of rawImgs) {
    const raw = typeof item === 'string' ? item : (item?.src || item?.url || '');
    const resolved = resolveAbsoluteImageUrl(raw, pageUrl);
    if (resolved && !imageUrls.includes(resolved) && imageUrls.length < 5) imageUrls.push(resolved);
  }
  if (typeof product.featured_image === 'string') {
    const resolved = resolveAbsoluteImageUrl(product.featured_image, pageUrl);
    if (resolved && !imageUrls.includes(resolved)) imageUrls.unshift(resolved);
  }

  if (currentPrice == null && !title && imageUrls.length === 0) return null;
  return {
    title,
    brand,
    colorRaw: '',
    price: currentPrice,
    originalPrice,
    currency,
    formattedPrice: currentPrice ? formatPriceForCurrency(currentPrice, currency) : '',
    inStock,
    imageUrls: imageUrls.slice(0, 5),
    source
  };
}

function extractShopifyFromHtml(html, pageUrl) {
  const isShopify = /cdn\.shopify\.com|\/cdn\/shop\/|myshopify\.com|Shopify\.shop|"inventory_management"\s*:\s*"shopify"/i.test(html);
  if (!isShopify) return null;

  const shopifyCurrMatch = html.match(/Shopify\.currency\s*=\s*\{[^}]{0,120}?"active"\s*:\s*"([A-Z]{3})"/i);
  const shopifyCurrency = shopifyCurrMatch ? shopifyCurrMatch[1] : '';

  let urlHandle = '';
  try {
    const p = new URL(pageUrl).pathname || '';
    const hm = p.match(SHOPIFY_PATH_RX);
    if (hm && hm[2]) urlHandle = decodeURIComponent(hm[2]);
  } catch {
    urlHandle = '';
  }
  const markers = [];
  if (urlHandle.length >= 2) markers.push(`"handle":"${urlHandle}"`);
  markers.push('"inventory_management":"shopify"', '"price_varies":', '"compare_at_price_varies":');

  for (const marker of markers) {
    const pos = html.indexOf(marker);
    if (pos < 0) continue;
    const candidate = extractEnclosingJsonObject(html, pos, 12000, 200000);
    if (!candidate) continue;
    const parsed = parseShopifyJsonLayer(candidate, pageUrl, 'shopify_embedded');
    if (parsed?.price != null) {
      const curr = shopifyCurrency || parsed.currency;
      return { ...parsed, currency: curr, formattedPrice: formatPriceForCurrency(parsed.price, curr) };
    }
  }

  const metaIdx = html.indexOf('var meta = {');
  if (metaIdx >= 0) {
    const slice = extractBalancedJsonAfter(html, metaIdx + 10, 80000);
    if (slice) {
      const parsed = parseShopifyJsonLayer(slice, pageUrl, 'shopify_embedded');
      if (parsed?.price != null) {
        const curr = shopifyCurrency || parsed.currency;
        return { ...parsed, currency: curr, formattedPrice: formatPriceForCurrency(parsed.price, curr) };
      }
    }
  }
  return null;
}

function foldTurkishForMatch(input) {
  const lower = String(input || '').toLocaleLowerCase('tr-TR');
  return lower
    .replace(/ç/g, 'c')
    .replace(/ğ/g, 'g')
    .replace(/[ıİ]/g, 'i')
    .replace(/ö/g, 'o')
    .replace(/ş/g, 's')
    .replace(/ü/g, 'u')
    .replace(/\u0307/g, '')
    .trim();
}

function extractIkasProductNodePrices(product, pageUrl) {
  if (!product || typeof product !== 'object') return null;
  const name = decodeHtmlEntities(product.name || product.title || '');
  const brand = decodeHtmlEntities(typeof product.brand === 'string' ? product.brand : (product.brand?.name || ''));
  const variants = Array.isArray(product.variants) ? product.variants.filter((v) => v && typeof v === 'object') : [];

  const qVid = (extractQueryParam(pageUrl, 'vid') || '').trim() || null;
  const qColorRaw = extractQueryParam(pageUrl, 'renk') || extractQueryParam(pageUrl, 'color');
  const qColor = qColorRaw ? foldTurkishForMatch(qColorRaw) : null;
  const qSizeRaw = extractQueryParam(pageUrl, 'beden') || extractQueryParam(pageUrl, 'size');
  const qSize = qSizeRaw ? foldTurkishForMatch(qSizeRaw) : null;

  const selectedValIds = new Set(
    Array.isArray(product.selectedVariantValues)
      ? product.selectedVariantValues
        .map((item) => (typeof item === 'string' ? item.trim() : String(item?.id || '').trim()))
        .filter(Boolean)
      : []
  );

  const variantMatchesQuery = (v) => {
    let score = 0;
    const vid = typeof v.id === 'string' ? v.id.trim() : '';
    if (qVid && vid && vid.toLowerCase() === qVid.toLowerCase()) score += 10;
    const rawVals = Array.isArray(v.variantValues) ? v.variantValues.filter((x) => x && typeof x === 'object') : [];
    const foldedNames = rawVals.map((x) => foldTurkishForMatch(x?.name || '')).filter(Boolean);
    const valIds = new Set(rawVals.map((x) => String(x?.id || '').trim()).filter(Boolean));
    if (qColor && foldedNames.some((x) => x === qColor || x.includes(qColor) || qColor.includes(x))) score += 3;
    if (qSize && foldedNames.some((x) => x === qSize)) score += 2;
    if (score === 0 && selectedValIds.size > 0 && [...valIds].some((id) => selectedValIds.has(id))) score += 1;
    return score;
  };

  const variantStock = (v) => {
    if (Array.isArray(v.stocks)) {
      return v.stocks.reduce((acc, s) => acc + (Number(s?.stockCount) || 0), 0);
    }
    return typeof v.stock === 'number' ? v.stock : 1;
  };

  const readPriceMap = (pm) => {
    if (!pm || typeof pm !== 'object') return null;
    const curr = detectCurrencyCode(String(pm.currencyCode || pm.currency || pm.currencySymbol || ''), pageUrl);
    const numOrStr = (key, fmtKey) => {
      const raw = pm[key];
      if (typeof raw === 'number' && Number.isFinite(raw) && raw > 0 && raw < 1000000) return roundPrice(raw);
      if (typeof raw === 'string') {
        const p = parseNormalizedPrice(raw, { currencyHint: curr })?.value ?? null;
        if (p != null) return p;
      }
      if (fmtKey && typeof pm[fmtKey] === 'string') {
        return parseNormalizedPrice(pm[fmtKey], { currencyHint: curr })?.value ?? null;
      }
      return null;
    };
    // NEVER include `buyPrice` — in İkas schema `buyPrice` is merchant wholesale cost (Alış Fiyatı), NOT retail price!
    const campaign = numOrStr('campaignPrice');
    const discount = numOrStr('discountPrice', 'formattedDiscountPrice');
    const sell = numOrStr('sellPrice', 'formattedSellPrice');
    const allPos = [campaign, discount, sell].filter((x) => x != null && x > 0);
    if (allPos.length === 0) return null;
    const active = Math.min(...allPos);
    const isDefaultPriceList = pm.priceListId == null || String(pm.priceListId).trim() === '';
    return { current: active, original: validOriginal(active, sell), currency: curr, isDefaultPriceList };
  };

  const candidates = [];
  let orderIndex = 0;
  for (const v of variants) {
    if (v.deleted === true) continue;
    if (v.isActive === false) continue;
    const inStock = variantStock(v) > 0 || v.sellIfOutOfStock === true;
    const queryScore = variantMatchesQuery(v);
    const pNodes = [];
    if (Array.isArray(v.prices)) pNodes.push(...v.prices);
    if (v.price && typeof v.price === 'object') pNodes.push(v.price);
    for (const pm of pNodes) {
      const r = readPriceMap(pm);
      if (r) candidates.push({ ...r, inStock, queryScore, orderIndex: orderIndex++ });
    }
  }
  if (product.selectedVariant?.price) {
    const r = readPriceMap(product.selectedVariant.price);
    if (r) candidates.push({ ...r, inStock: true, queryScore: 5, orderIndex: orderIndex++ });
  }
  if (product.price && typeof product.price === 'object') {
    const r = readPriceMap(product.price);
    if (r) candidates.push({ ...r, inStock: true, queryScore: 1, orderIndex: orderIndex++ });
  }

  // Preserve default display variant order when match score & stock are tied (NEVER pick an outlier clearance color via min price!)
  candidates.sort((a, b) => {
    if (b.queryScore !== a.queryScore) return b.queryScore - a.queryScore;
    if (a.isDefaultPriceList !== b.isDefaultPriceList) return a.isDefaultPriceList ? -1 : 1;
    if (a.inStock !== b.inStock) return a.inStock ? -1 : 1;
    return a.orderIndex - b.orderIndex;
  });

  const best = candidates[0];
  if (!best) return null;
  return {
    title: name,
    brand,
    colorRaw: '',
    price: best.current,
    originalPrice: best.original,
    currency: best.currency,
    formattedPrice: formatPriceForCurrency(best.current, best.currency),
    inStock: best.inStock,
    imageUrls: [],
    source: 'ikas_next_data'
  };
}

function extractIkasFromHtml(html, pageUrl) {
  const m = html.match(/<script[^>]*id\s*=\s*["']__NEXT_DATA__["'][^>]*>([\s\S]*?)<\/script>/i);
  if (!m) return null;
  const nextData = m[1] || '';
  if (nextData.length < 40) return null;

  const isIkas = nextData.includes('sellPrice') || nextData.includes('discountPrice') || /myikas\.com/i.test(html);
  if (!isIkas) return null;

  let urlSlug = '';
  try {
    const parts = new URL(pageUrl).pathname.replace(/^\/+|\/+$/g, '').split('/');
    urlSlug = decodeURIComponent(parts[parts.length - 1] || '');
  } catch {
    urlSlug = '';
  }

  // Strategy 1: Standard İkas main product container `pageSpecificData` (handles large 50-variant payloads cleanly!)
  const psdMarker = '"pageSpecificData":{';
  const psdIdx = nextData.indexOf(psdMarker);
  if (psdIdx >= 0) {
    const slice = extractBalancedJsonAfter(nextData, psdIdx + psdMarker.length - 1, 1500000);
    const prod = slice ? safeJsonParse(slice) : null;
    if (prod && prod.variants) {
      const extracted = extractIkasProductNodePrices(prod, pageUrl);
      if (extracted) return extracted;
    }
  }

  // Strategy 2: Match the exact URL slug inside __NEXT_DATA__ (minified or pretty-printed, never a menu/recommended item!)
  if (urlSlug.length >= 3) {
    const escapedSlug = urlSlug.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    const slugRx = new RegExp(`"slug"\\s*:\\s*"${escapedSlug}"`, 'g');
    let sm;
    while ((sm = slugRx.exec(nextData)) !== null) {
      const slugPos = sm.index;
      const openBrace = nextData.lastIndexOf('{', slugPos);
      const parentPos = openBrace > 0 ? openBrace - 1 : slugPos;
      const prodJson =
        extractEnclosingJsonObject(nextData, parentPos, 60000, 1500000) ||
        extractEnclosingJsonObject(nextData, slugPos, 60000, 1500000);
      if (prodJson && prodJson.includes('"variants"')) {
        const prodObj = safeJsonParse(prodJson);
        const extracted = extractIkasProductNodePrices(prodObj, pageUrl);
        if (extracted) return extracted;
      }
    }
  }

  // Strategy 3: Standard Next.js pageProps.product / productDetail
  if (nextData.length <= 450000) {
    const root = safeJsonParse(nextData);
    const pp = root?.props?.pageProps;
    const prod = pp?.pageSpecificData || pp?.product || pp?.productDetail || pp?.pageData?.product;
    if (prod) {
      const extracted = extractIkasProductNodePrices(prod, pageUrl);
      if (extracted) return extracted;
    }
  } else {
    for (const marker of ['"productDetail":{', '"product":{']) {
      const idx = nextData.indexOf(marker);
      if (idx >= 0) {
        const slice = extractBalancedJsonAfter(nextData, idx + marker.length - 1, 600000);
        const prod = slice ? safeJsonParse(slice) : null;
        if (prod && prod.variants) {
          const extracted = extractIkasProductNodePrices(prod, pageUrl);
          if (extracted) return extracted;
        }
      }
    }
  }
  return null;
}

function extractTicimaxFromHtml(html, pageUrl) {
  let searchFrom = 0;
  while (searchFrom < html.length) {
    const pdmIdx = html.indexOf('productDetailModel', searchFrom);
    if (pdmIdx < 0) break;
    searchFrom = pdmIdx + 18;
    const eqIdx = html.indexOf('=', pdmIdx + 18);
    if (eqIdx < pdmIdx + 18 || eqIdx - (pdmIdx + 18) > 36) continue;
    const slice = extractBalancedJsonAfter(html, eqIdx + 1, 600000);
    const root = slice ? safeJsonParse(slice) : null;
    if (root && typeof root === 'object') {
      const products = Array.isArray(root.products) ? root.products.filter((x) => x && typeof x === 'object') : [];
      const chosen =
        products.find((p) => p.anaUrun === true && Number(p.stokAdedi) > 0) ||
        products.find((p) => Number(p.stokAdedi) > 0) ||
        products[0];
      if (chosen) {
        const curr = detectCurrencyCode(String(chosen.paraBirimiKodu || chosen.paraBirimi || ''), pageUrl);
        const parseField = (k) => (typeof chosen[k] === 'string' ? (parseNormalizedPrice(chosen[k], { currencyHint: curr })?.value ?? null) : null);
        const numWithKdv = (baseKey, kdvKey) => {
          const base = Number(chosen[baseKey]) || 0;
          if (base <= 0) return null;
          const kdv = Number(chosen[kdvKey]) || 0;
          return roundPrice(base + kdv);
        };

        // CRITICAL: On Ticimax (e.g. Slatra), `indirimliFiyati` / `indirimliFiyatiStr` is often populated
        // with an INACTIVE / stale discount value even when `indirimOrani == 0` and `urunSepetFiyatiStr == satisFiyatiStr`!
        // `urunSepetFiyatiStr` (and `urunSepetFiyati + urunSepetFiyatiKDV`) is ALWAYS the authoritative live checkout price.
        const sepetVal = parseField('urunSepetFiyatiStr') ?? numWithKdv('urunSepetFiyati', 'urunSepetFiyatiKDV');
        const orjVal = parseField('urunFiyatiOrjinalStr') ?? numWithKdv('urunFiyatiOrjinal', 'urunFiyatiOrjinalKDV');
        const satisVal = parseField('satisFiyatiStr') ?? parseField('satisBirimFiyatiStr') ?? numWithKdv('satisFiyati', 'satisKDV');
        const indVal = parseField('indirimliFiyatiStr') ?? parseField('indirimliBirimFiyatiStr') ?? numWithKdv('indirimliFiyati', 'indirimliKDV');
        const piyasaVal = parseField('piyasaFiyatiStr') ?? numWithKdv('piyasaFiyati', 'piyasaFiyatiKDV');

        const hasExplicitIndirimOrani = Object.prototype.hasOwnProperty.call(chosen, 'indirimOrani') && chosen.indirimOrani != null;
        const indirimOrani = Number(chosen.indirimOrani) || 0;

        let currentPrice = null;
        if (sepetVal != null && sepetVal > 0) {
          currentPrice = sepetVal;
        } else if (orjVal != null && orjVal > 0) {
          currentPrice = orjVal;
        } else if (indVal != null && indVal > 0 && (!hasExplicitIndirimOrani || indirimOrani > 0) && (satisVal == null || indVal <= satisVal)) {
          currentPrice = indVal;
        } else if (satisVal != null && satisVal > 0) {
          currentPrice = satisVal;
        } else {
          currentPrice = indVal;
        }

        const isDiscountActive = (hasExplicitIndirimOrani && indirimOrani <= 0)
          ? ((sepetVal != null && satisVal != null && sepetVal < satisVal - PRICE_EPSILON) ||
              (piyasaVal != null && currentPrice != null && piyasaVal > currentPrice + PRICE_EPSILON))
          : true;

        const listCandidates = isDiscountActive && currentPrice != null
          ? [satisVal, piyasaVal].filter((v) => v != null && v > currentPrice + PRICE_EPSILON)
          : [];
        const originalPrice = validOriginal(currentPrice, listCandidates.length > 0 ? Math.max(...listCandidates) : null);

        const title = decodeHtmlEntities(root.productName || chosen.urunAdi || '');
        const imageUrls = [];
        for (const k of ['spotResimBuyukYolu', 'spotResimYolu']) {
          if (typeof chosen[k] === 'string') {
            const u = resolveAbsoluteImageUrl(chosen[k], pageUrl);
            if (u && !imageUrls.includes(u)) imageUrls.push(u);
          }
        }
        if (currentPrice != null) {
          return {
            title,
            brand: '',
            colorRaw: '',
            price: currentPrice,
            originalPrice,
            currency: curr,
            formattedPrice: formatPriceForCurrency(currentPrice, curr),
            inStock: Number(chosen.stokAdedi) > 0,
            imageUrls,
            source: 'ticimax'
          };
        }
      }
    }
  }

  // Secondary Ticimax / IdeaSoft / T-Soft variables
  // Prefer urunSepetFiyatiStr first and NEVER trust indirimliFiyatiStr when indirimOrani is 0!
  const curr = detectCurrencyCode('', pageUrl);
  const hasZeroDiscountRatio = /"indirimOrani"\s*:\s*0(?:\.0+)?\b/i.test(html);
  const sepetM = html.match(/"urunSepetFiyatiStr"\s*:\s*"([^"]{1,32})"/i);
  const satM = html.match(/"(?:satisFiyatiStr|SatisFiyati|satisFiyat)"\s*:\s*"([^"]{1,32})"/i);
  const indM = !hasZeroDiscountRatio
    ? html.match(/"(?:indirimliFiyatiStr|IndirimliFiyat|indirimliFiyat)"\s*:\s*"([^"]{1,32})"/i)
    : null;
  const ppM = html.match(/(?:product_price|SatisFiyati)\s*[:=]\s*["']?([0-9][0-9.,]{0,12})["']?/i);

  const sepetVal = sepetM ? (parseNormalizedPrice(sepetM[1], { currencyHint: curr })?.value ?? null) : null;
  const satVal = satM ? (parseNormalizedPrice(satM[1], { currencyHint: curr })?.value ?? null) : null;
  const indVal = indM ? (parseNormalizedPrice(indM[1], { currencyHint: curr })?.value ?? null) : null;
  const ppVal = ppM ? (parseNormalizedPrice(ppM[1], { currencyHint: curr })?.value ?? null) : null;

  let active = null;
  if (sepetVal != null) active = sepetVal;
  else if (indVal != null && (satVal == null || indVal < satVal - PRICE_EPSILON)) active = indVal;
  else if (satVal != null) active = satVal;
  else active = ppVal;

  const orig = (active != null && (!hasZeroDiscountRatio || (sepetVal != null && satVal != null && sepetVal < satVal - PRICE_EPSILON)))
    ? validOriginal(active, satVal)
    : null;

  if (active != null) {
    return {
      title: '',
      brand: '',
      colorRaw: '',
      price: active,
      originalPrice: orig,
      currency: curr,
      formattedPrice: formatPriceForCurrency(active, curr),
      imageUrls: [],
      source: 'ticimax_ideasoft'
    };
  }
  return null;
}

function stripNoiseSections(html) {
  let s = String(html || '')
    .replace(/<script[\s\S]*?<\/script>/gi, ' ')
    .replace(/<style[\s\S]*?<\/style>/gi, ' ')
    .replace(/<noscript[\s\S]*?<\/noscript>/gi, ' ')
    .replace(/<svg[\s\S]*?<\/svg>/gi, ' ');
  s = s.replace(
    /<(?:section|aside|div|ul)\b[^>]*(?:class|id)\s*=\s*["'][^"']*(?:related-product|similar-product|benzer-urun|recommend|upsell|cross-sell|mini-cart|cart-drawer|sepetim)[^"']*["'][^>]*>[\s\S]{0,18000}?<\/(?:section|aside|div|ul)>/gi,
    ' '
  );
  return s;
}

function extractWooCommerceFromHtml(html, pageUrl) {
  const isWoo = /woocommerce-Price-amount/i.test(html) || (/woocommerce/i.test(html) && /class=["'][^"']*\bprice\b/i.test(html));
  if (!isWoo) return null;

  const cleaned = stripNoiseSections(html);
  const currHint = detectCurrencyCode('', pageUrl);
  const blockRx = /<(p|div|span)\b[^>]*class\s*=\s*["'][^"']*\bprice\b[^"']*["'][^>]*>([\s\S]{1,1500}?)<\/\1>/gi;
  let block;
  while ((block = blockRx.exec(cleaned)) !== null) {
    const inner = block[2];
    const insM = inner.match(/<ins\b[^>]*>([\s\S]{1,400}?)<\/ins>/i);
    const delM = inner.match(/<del\b[^>]*>([\s\S]{1,400}?)<\/del>/i);
    if (insM) {
      const sale = parseNormalizedPrice(decodeHtmlEntities(insM[1].replace(/<[^>]+>/g, ' ')), { currencyHint: currHint });
      if (sale) {
        const delVal = delM ? (parseNormalizedPrice(decodeHtmlEntities(delM[1].replace(/<[^>]+>/g, ' ')), { currencyHint: sale.currency })?.value ?? null) : null;
        return {
          title: '',
          brand: '',
          colorRaw: '',
          price: sale.value,
          originalPrice: validOriginal(sale.value, delVal),
          currency: sale.currency,
          formattedPrice: sale.formatted,
          imageUrls: [],
          source: 'woocommerce'
        };
      }
    }
    const amtM = inner.match(/class\s*=\s*["'][^"']*woocommerce-Price-amount[^"']*["'][^>]*>([\s\S]{1,200}?)<\/(?:span|bdi)>/i);
    if (amtM) {
      const parsed = parseNormalizedPrice(decodeHtmlEntities(amtM[1].replace(/<[^>]+>/g, ' ')), { currencyHint: currHint });
      if (parsed) {
        return {
          title: '',
          brand: '',
          colorRaw: '',
          price: parsed.value,
          originalPrice: null,
          currency: parsed.currency,
          formattedPrice: parsed.formatted,
          imageUrls: [],
          source: 'woocommerce'
        };
      }
    }
  }
  return null;
}

export function extractTrendyolContentId(urlStr) {
  const s = String(urlStr || '');
  if (!/(?:trendyol\.com|ty\.gl|tyml\.gl)/i.test(s)) return null;
  const pMatch = s.match(/-p-(\d{4,15})(?:[/?#]|$)/i);
  if (pMatch) return pMatch[1];
  const qMatch = s.match(/[?&]contentId=(\d{4,15})(?:&|$)/i);
  return qMatch ? qMatch[1] : null;
}

function readTrendyolPricePair(priceObj) {
  if (!priceObj || typeof priceObj !== 'object') return null;
  const pick = (node) => {
    if (node == null) return null;
    if (typeof node === 'number') return node > 0 && node < 1000000 ? roundPrice(node) : null;
    if (typeof node === 'string') return parseNormalizedPrice(node)?.value ?? null;
    if (typeof node === 'object') {
      if (typeof node.value === 'number' && node.value > 0 && node.value < 1000000) return roundPrice(node.value);
      if (typeof node.text === 'string') return parseNormalizedPrice(node.text)?.value ?? null;
    }
    return null;
  };
  const discounted = pick(priceObj.discountedPrice);
  const selling = pick(priceObj.sellingPrice);
  const buying = pick(priceObj.buyingPrice);
  const original = pick(priceObj.originalPrice);
  const current = [discounted, selling, buying, original].find((v) => v != null && v > 0) ?? null;
  if (current == null) return null;
  const highOrigs = [original, selling].filter((v) => v != null && v > 0);
  const refOrig = validOriginal(current, highOrigs.length > 0 ? Math.max(...highOrigs) : null);
  return { current, original: refOrig };
}

export function parseTrendyolProductJson(jsonText, pageUrl = 'https://www.trendyol.com/') {
  const root = typeof jsonText === 'string' ? safeJsonParse(jsonText) : jsonText;
  if (!root || typeof root !== 'object') return null;
  const product = root.result || root.product || root.data?.product || root;
  if (!product || typeof product !== 'object') return null;

  const title = decodeHtmlEntities(product.name || product.title || '');
  const brand = decodeHtmlEntities(typeof product.brand === 'string' ? product.brand : (product.brand?.name || ''));
  const colorRaw = decodeHtmlEntities(product.color || product.colorName || '');
  const pair =
    readTrendyolPricePair(product.price) ??
    readTrendyolPricePair(product.merchantListing?.price) ??
    readTrendyolPricePair(product.variants?.[0]?.price) ??
    null;

  const imageUrls = [];
  const rawImages = Array.isArray(product.images) ? product.images : [];
  for (const img of rawImages) {
    const raw = typeof img === 'string' ? img : (img?.url || img?.src || '');
    const resolved = resolveAbsoluteImageUrl(raw, 'https://cdn.dsmcdn.com/');
    if (resolved && !imageUrls.includes(resolved) && imageUrls.length < 5) imageUrls.push(resolved);
  }

  if (!title && !brand && !pair && imageUrls.length === 0) return null;
  return {
    title,
    brand,
    colorRaw,
    price: pair?.current ?? null,
    originalPrice: pair?.original ?? null,
    currency: 'TRY',
    formattedPrice: pair?.current ? formatPriceForCurrency(pair.current, 'TRY') : '',
    imageUrls,
    source: 'trendyol_api'
  };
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
    const slice = extractBalancedJsonAfter(html, eqIdx + 1, 600000);
    if (slice) {
      const parsed = parseTrendyolProductJson(slice, pageUrl);
      if (parsed) return { ...parsed, source: 'trendyol_html' };
    }
  }

  const isTrendyol = /(?:trendyol\.com|dsmcdn\.com|__PRODUCT_DETAIL_APP_INITIAL_STATE__|__envoy_product)/i.test(
    pageUrl + ' ' + html.slice(0, 12000)
  );
  if (!isTrendyol) return null;

  const pickRx = (rx) => {
    const m = html.match(rx);
    if (!m) return null;
    const v = parseFloat(m[1]);
    return !Number.isNaN(v) && v > 0 && v < 1000000 ? roundPrice(v) : null;
  };
  const discounted = pickRx(/"discountedPrice"\s*:\s*\{[^}]{0,220}?"value"\s*:\s*([0-9]+(?:\.[0-9]+)?)/i);
  const selling = pickRx(/"sellingPrice"\s*:\s*\{[^}]{0,220}?"value"\s*:\s*([0-9]+(?:\.[0-9]+)?)/i);
  const buying = pickRx(/"buyingPrice"\s*:\s*([0-9]+(?:\.[0-9]+)?)/i);
  const original = pickRx(/"originalPrice"\s*:\s*\{[^}]{0,220}?"value"\s*:\s*([0-9]+(?:\.[0-9]+)?)/i);

  const priceVal = [discounted, selling, buying, original].find((v) => v != null) ?? null;
  const highs = [original, selling].filter((v) => v != null);
  const origVal = validOriginal(priceVal, highs.length > 0 ? Math.max(...highs) : null);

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
    originalPrice: origVal,
    currency: 'TRY',
    formattedPrice: priceVal ? formatPriceForCurrency(priceVal, 'TRY') : '',
    imageUrls,
    source: 'trendyol_html'
  };
}

function scaleInditexInt(rawInt) {
  if (!Number.isFinite(rawInt) || rawInt <= 0 || rawInt > 50000000) return null;
  const scaled = (rawInt >= 10000 || (rawInt >= 1000 && rawInt % 100 === 0))
    ? roundPrice(rawInt / 100)
    : rawInt;
  return scaled >= 5 && scaled < 500000 ? scaled : null;
}

export function parseInditexProductJson(jsonText, pageUrl = '') {
  const layer = parseInditexJsonLayer(jsonText, pageUrl);
  if (!layer) return null;
  return buildResultFromSingleLayer(layer, pageUrl, false);
}

function parseInditexJsonLayer(jsonText, pageUrl) {
  const root = typeof jsonText === 'string' ? safeJsonParse(jsonText) : jsonText;
  if (!root || typeof root !== 'object') return null;
  const curr = detectCurrencyCode(String(root.currency || ''), pageUrl);
  const summary = (Array.isArray(root.bundleProductSummaries) && root.bundleProductSummaries[0]) || root.product || root;
  const detail = summary?.detail || root.detail || null;
  const colors = Array.isArray(detail?.colors) ? detail.colors : [];
  const title = decodeHtmlEntities(summary?.name || root.name || '');

  const readItxPrice = (raw) => {
    if (raw == null) return null;
    if (typeof raw === 'number') return scaleInditexInt(Math.round(raw));
    if (typeof raw === 'string') {
      const t = raw.trim();
      if (/^\d{4,8}$/.test(t)) return scaleInditexInt(parseInt(t, 10));
      return parseNormalizedPrice(t, { currencyHint: curr })?.value ?? null;
    }
    return null;
  };

  let bestPrice = null;
  let bestOld = null;
  for (const color of colors) {
    const sizes = Array.isArray(color?.sizes) ? color.sizes : [];
    for (const sz of sizes) {
      const p = readItxPrice(sz?.price);
      if (p == null) continue;
      const o = readItxPrice(sz?.oldPrice) ?? readItxPrice(sz?.originalPrice);
      if (bestPrice == null || p < bestPrice) {
        bestPrice = p;
        bestOld = validOriginal(p, o);
      }
    }
  }
  if (bestPrice == null) {
    bestPrice = readItxPrice(summary?.price) ?? readItxPrice(root.price);
    bestOld = validOriginal(bestPrice, readItxPrice(summary?.oldPrice) ?? readItxPrice(root.oldPrice));
  }
  if (bestPrice == null && !title) return null;
  return {
    title,
    brand: '',
    colorRaw: '',
    price: bestPrice,
    originalPrice: bestOld,
    currency: curr,
    formattedPrice: bestPrice != null ? formatPriceForCurrency(bestPrice, curr) : '',
    imageUrls: [],
    source: 'inditex_json'
  };
}

function extractInditexFromHtml(html, pageUrl) {
  if (!INDITEX_HOST_RX.test(pageUrl)) return null;
  const curr = detectCurrencyCode('', pageUrl);

  const bIdx = html.indexOf('"bundleProductSummaries"');
  if (bIdx >= 0) {
    const obj = extractEnclosingJsonObject(html, bIdx, 8000, 300000);
    if (obj) {
      const parsed = parseInditexJsonLayer(obj, pageUrl);
      if (parsed?.price != null) return parsed;
    }
  }

  const saleM = html.match(/["']?(?:discountPrice|salePrice|price)["']?\s*:\s*["']?([0-9]{4,8})["']?\b/i);
  if (!saleM) return null;
  const current = scaleInditexInt(parseInt(saleM[1], 10));
  if (current == null) return null;
  const oldM = html.match(/["']?(?:oldPrice|originalPrice|previousPrice)["']?\s*:\s*["']?([0-9]{4,8})["']?\b/i);
  const orig = validOriginal(current, oldM ? scaleInditexInt(parseInt(oldM[1], 10)) : null);
  return {
    title: '',
    brand: '',
    colorRaw: '',
    price: current,
    originalPrice: orig,
    currency: curr,
    formattedPrice: formatPriceForCurrency(current, curr),
    imageUrls: [],
    source: 'inditex_json'
  };
}

function extractShopierFromHtml(html, pageUrl) {
  const isShopier = SHOPIER_HOST_RX.test(pageUrl) || /shopier-store--product-price/i.test(html);
  if (!isShopier) return null;
  const curr = detectCurrencyCode('', pageUrl);

  const priceObjM = html.match(/"price"\s*:\s*\{[^}]{0,450}?"price_legacy_formatted"\s*:\s*"([^"]{1,32})"[^}]{0,300}?\}/i);
  if (priceObjM) {
    const parsed = parseNormalizedPrice(decodeHtmlEntities(priceObjM[1]), { currencyHint: curr });
    if (parsed) {
      const mStart = priceObjM.index ?? 0;
      const localWindow = html.slice(Math.max(0, mStart - 600), Math.min(html.length, mStart + priceObjM[0].length + 600));
      const oldM = localWindow.match(/"(?:old_price|original_price|discount_old_price|before_discount)[^"]*"\s*:\s*"?([0-9][0-9.,]{0,12})"?/i);
      const oldVal = oldM ? (parseNormalizedPrice(oldM[1], { currencyHint: parsed.currency })?.value ?? null) : null;
      return {
        title: '',
        brand: '',
        colorRaw: '',
        price: parsed.value,
        originalPrice: validOriginal(parsed.value, oldVal),
        currency: parsed.currency,
        formattedPrice: parsed.formatted,
        imageUrls: [],
        source: 'shopier'
      };
    }
  }

  const mainCurM = html.match(/class\s*=\s*["'][^"']*shopier-store--product-price-current[^"']*["'][^>]*data-price\s*=\s*["']([^"']+)["']/i);
  if (mainCurM) {
    const parsed = parseNormalizedPrice(decodeHtmlEntities(mainCurM[1]), { currencyHint: curr });
    if (parsed) {
      const mainOldM = html.match(/class\s*=\s*["'][^"']*shopier-store--product-price-old[^"']*["'][^>]*data-price\s*=\s*["']([^"']+)["']/i);
      const oldVal = mainOldM ? (parseNormalizedPrice(decodeHtmlEntities(mainOldM[1]), { currencyHint: parsed.currency })?.value ?? null) : null;
      return {
        title: '',
        brand: '',
        colorRaw: '',
        price: parsed.value,
        originalPrice: validOriginal(parsed.value, oldVal),
        currency: parsed.currency,
        formattedPrice: parsed.formatted,
        imageUrls: [],
        source: 'shopier'
      };
    }
  }
  return null;
}

// ---------------------------------------------------------------------------
// 5. Universal Structured Data Layer (JSON-LD, Meta/Microdata, Smart DOM)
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

function extractOfferPriceCandidates(offersNode, candidates, urlHint) {
  if (!offersNode) return;
  if (Array.isArray(offersNode)) {
    for (const item of offersNode) extractOfferPriceCandidates(item, candidates, urlHint);
    return;
  }
  if (typeof offersNode !== 'object') return;

  const typeStr = Array.isArray(offersNode['@type'])
    ? offersNode['@type'].join(' ')
    : String(offersNode['@type'] || '');
  if (/DeliveryChargeSpecification/i.test(typeStr)) return;

  const avail = String(offersNode.availability || '');
  const inStock = !avail || /InStock|LimitedAvailability|OnlineOnly|PreOrder/i.test(avail);
  const currency = detectCurrencyCode(String(offersNode.priceCurrency || ''), urlHint);
  const qVid = extractQueryParam(urlHint, 'vid') || extractQueryParam(urlHint, 'variant') || '';
  const offerUrl = String(offersNode.url || '');
  const queryMatch = Boolean(qVid && offerUrl.toLowerCase().includes(qVid.toLowerCase()));

  const pushVal = (rawVal, priority, isListPrice = false) => {
    if (rawVal == null) return;
    let num = null;
    if (typeof rawVal === 'number') {
      num = rawVal > 0 && rawVal < 1000000 ? roundPrice(rawVal) : null;
    } else if (typeof rawVal === 'string') {
      num = parseNormalizedPrice(rawVal, { currencyHint: currency })?.value ?? null;
    }
    if (num != null && num > 0) {
      candidates.push({ value: num, currency, inStock, priority, isListPrice, queryMatch, orderIndex: candidates.length });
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
      if (/DeliveryChargeSpecification/i.test(String(spec['@type'] || ''))) continue;
      const specCurr = detectCurrencyCode(String(spec.priceCurrency || currency), urlHint);
      const specVal = spec.price ?? spec.minPrice;
      if (specVal != null) {
        const parsed = typeof specVal === 'number'
          ? (specVal > 0 && specVal < 1000000 ? roundPrice(specVal) : null)
          : (parseNormalizedPrice(String(specVal), { currencyHint: specCurr })?.value ?? null);
        if (parsed != null && parsed > 0) {
          const pt = String(spec.priceType || '');
          const isSale = /SalePrice/i.test(pt);
          const isList = /ListPrice|StrikethroughPrice|MSRP/i.test(pt);
          candidates.push({
            value: parsed,
            currency: specCurr,
            inStock,
            priority: isSale ? 0 : isList ? 5 : 2,
            isListPrice: isList,
            queryMatch,
            orderIndex: candidates.length
          });
        }
      }
    }
  }

  if (offersNode.offers) extractOfferPriceCandidates(offersNode.offers, candidates, urlHint);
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
  if (isProduct) products.push(node);
  if (node['@graph']) collectJsonLdProducts(node['@graph'], products);
  if (node.mainEntity) collectJsonLdProducts(node.mainEntity, products);
  if (node.hasVariant) collectJsonLdProducts(node.hasVariant, products);
}

function extractFromJsonLd(html, pageUrl) {
  const rx = /<script[^>]*type\s*=\s*["']application\/ld\+json[^"']*["'][^>]*>([\s\S]*?)<\/script>/gi;
  const products = [];
  let m;
  while ((m = rx.exec(html)) !== null) {
    const cleaned = m[1].trim().replace(/^\s*<!--/, '').replace(/-->\s*$/, '').trim();
    if (!cleaned) continue;
    const parsed = safeJsonParse(cleaned);
    if (parsed) collectJsonLdProducts(parsed, products);
  }
  if (products.length === 0) return null;

  let bestTitle = '';
  let bestBrand = '';
  let bestColor = '';
  const imageUrls = [];
  const priceCandidates = [];

  for (const prod of products) {
    if (!bestTitle && typeof prod.name === 'string') bestTitle = decodeHtmlEntities(prod.name);
    if (!bestBrand && prod.brand) {
      const b = typeof prod.brand === 'string' ? prod.brand : (prod.brand.name || '');
      bestBrand = decodeHtmlEntities(b);
    }
    if (!bestColor && typeof prod.color === 'string') bestColor = decodeHtmlEntities(prod.color);
    extractImagesFromJsonLdField(prod.image, pageUrl, imageUrls);
    if (prod.offers) extractOfferPriceCandidates(prod.offers, priceCandidates, pageUrl);
  }

  const active = priceCandidates.filter((c) => !c.isListPrice);
  const pool = active.length > 0 ? active : priceCandidates;
  // Preserve document/default variant order among equal-priority in-stock offers (never pick an outlier clearance color via min price!)
  pool.sort((a, b) => {
    if (a.queryMatch !== b.queryMatch) return a.queryMatch ? -1 : 1;
    if (a.inStock !== b.inStock) return a.inStock ? -1 : 1;
    if (a.priority !== b.priority) return a.priority - b.priority;
    return a.orderIndex - b.orderIndex;
  });

  const bestOffer = pool[0] || null;
  const listVals = priceCandidates.filter((c) => c.isListPrice).map((c) => c.value);
  const origPrice = validOriginal(bestOffer?.value, listVals.length > 0 ? Math.max(...listVals) : null);

  if (!bestTitle && !bestBrand && !bestOffer && imageUrls.length === 0) return null;
  return {
    title: bestTitle,
    brand: bestBrand,
    colorRaw: bestColor,
    price: bestOffer?.value ?? null,
    originalPrice: origPrice,
    currency: bestOffer?.currency || detectCurrencyCode('', pageUrl),
    formattedPrice: bestOffer ? formatPriceForCurrency(bestOffer.value, bestOffer.currency) : '',
    inStock: bestOffer?.inStock ?? null,
    imageUrls,
    source: 'json_ld'
  };
}

function parseTagAttributes(tagText) {
  const attrs = {};
  const attrRx = /([a-zA-Z0-9_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))/g;
  let m;
  while ((m = attrRx.exec(tagText)) !== null) {
    attrs[m[1].toLowerCase()] = m[2] ?? m[3] ?? m[4] ?? '';
  }
  return attrs;
}

export function cleanStoreTitle(rawTitle) {
  let t = decodeHtmlEntities(rawTitle || '');
  if (!t) return '';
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
    detectCurrencyCode('', pageUrl);

  const saleRaw = metaValues.get('product:sale_price:amount') || '';
  const regularRaw =
    metaValues.get('product:price:amount') ||
    metaValues.get('og:price:amount') ||
    metaValues.get('product:original_price:amount') ||
    metaValues.get('price') ||
    '';

  const tw1 = metaValues.get('twitter:data1') || '';
  const twLbl1 = metaValues.get('twitter:label1') || '';
  const twitterPriceRaw = (tw1 && (/(?:price|fiyat)/i.test(twLbl1) || /(?:₺|TL|TRY|\$|€|£)/i.test(tw1))) ? tw1 : '';

  const parsedSale = saleRaw ? parseNormalizedPrice(saleRaw, { currencyHint }) : null;
  const parsedRegular = regularRaw ? parseNormalizedPrice(regularRaw, { currencyHint }) : null;
  let parsedPrice = parsedSale || parsedRegular || (twitterPriceRaw ? parseNormalizedPrice(twitterPriceRaw, { currencyHint }) : null);

  if (!parsedPrice) {
    const ip =
      html.match(/itemprop\s*=\s*["']price["'][^>]*content\s*=\s*["']([^"']+)["']/i) ||
      html.match(/content\s*=\s*["']([^"']+)["'][^>]*itemprop\s*=\s*["']price["']/i) ||
      html.match(/itemprop\s*=\s*["']price["'][^>]*>\s*([^<]{1,40})\s*</i) ||
      html.match(/data-product-price\s*=\s*["']([^"']{1,32})["']/i);
    if (ip) {
      parsedPrice = parseNormalizedPrice(decodeHtmlEntities(ip[1]), { currencyHint });
    }
  }

  let origPrice = null;
  if (parsedSale && parsedRegular) {
    origPrice = validOriginal(parsedSale.value, parsedRegular.value);
  } else {
    const expOrig = metaValues.get('product:original_price:amount') || metaValues.get('product:regular_price:amount') || '';
    if (expOrig) {
      origPrice = validOriginal(parsedPrice?.value, parseNormalizedPrice(expOrig, { currencyHint })?.value ?? null);
    }
  }

  let title = metaValues.get('og:title') || metaValues.get('twitter:title') || metaValues.get('name') || '';
  if (!title) {
    const ipName = html.match(/itemprop\s*=\s*["']name["'][^>]*>\s*([^<]{2,140})\s*</i);
    if (ipName) title = decodeHtmlEntities(ipName[1]);
  }
  if (!title) {
    const tMatch = html.match(/<title[^>]*>([\s\S]{1,220}?)<\/title>/i);
    if (tMatch) title = decodeHtmlEntities(tMatch[1]);
  }
  title = cleanStoreTitle(title);

  const brand = decodeHtmlEntities(
    metaValues.get('product:brand') || metaValues.get('og:brand') || metaValues.get('brand') || ''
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
    originalPrice: origPrice,
    currency: parsedPrice?.currency || detectCurrencyCode(currencyHint, pageUrl),
    formattedPrice: parsedPrice?.formatted || '',
    imageUrls,
    source: 'meta'
  };
}

function extractFromSmartDom(html, pageUrl) {
  const currencyHint = detectCurrencyCode('', pageUrl);

  // Do NOT run raw unanchored JSON regexes when İkas __NEXT_DATA__ or Ticimax productDetailModel is present —
  // those contain menu/related-product JSON whose "discountPrice" would hijack the main product!
  const hasStructuredPlatformBlob = /__NEXT_DATA__|productDetailModel/i.test(html);

  const saleJsonM = !hasStructuredPlatformBlob
    ? html.match(/"(?:discountedPrice|discounted_price|discountPrice|salePrice|sale_price|basketPrice|campaignPrice|finalPrice|currentPrice)"\s*:\s*"?([0-9][0-9.,]{0,12})"?/i)
    : null;
  const regJsonM = !hasStructuredPlatformBlob
    ? html.match(/"(?:originalPrice|original_price|oldPrice|old_price|compareAtPrice|compare_at_price|regularPrice|listPrice|sellingPrice|sellPrice|unitPrice|priceAmount|displayPrice|price)"\s*:\s*"?([0-9][0-9.,]{0,12})"?/i)
    : null;
  const saleJson = saleJsonM ? parseNormalizedPrice(saleJsonM[1], { currencyHint, minValue: 10 }) : null;
  const regJson = regJsonM ? parseNormalizedPrice(regJsonM[1], { currencyHint, minValue: 10 }) : null;

  const cleanedHtml = stripNoiseSections(html);

  // Collect strikethrough old-price candidates first
  const strikeCandidates = [];
  const strikeRxes = [
    /<(?:del|s|strike)\b[^>]*>([\s\S]{1,120}?)<\/(?:del|s|strike)>/gi,
    /<(?:span|div|p)\b[^>]*class\s*=\s*["'][^"']*(?:line-through|old-price|oldPrice|compare-at|compare_at|original-price|was-price|price-old|regular-price|strikethrough|eski-fiyat)[^"']*["'][^>]*>([\s\S]{1,120}?)<\/(?:span|div|p)>/gi,
    /~~([^~]{1,60})~~/g
  ];
  for (const rx of strikeRxes) {
    let sm;
    while ((sm = rx.exec(cleanedHtml)) !== null) {
      const txt = decodeHtmlEntities(sm[1].replace(/<[^>]+>/g, ' ')).trim();
      if (!txt || NON_PRODUCT_PRICE_PHRASE_RX.test(txt) || INSTALLMENT_MULT_RX.test(txt)) continue;
      PRICE_TOKEN_RX.lastIndex = 0;
      let tok;
      while ((tok = PRICE_TOKEN_RX.exec(txt)) !== null) {
        const parsed = parseNormalizedPrice(tok[0], { currencyHint, minValue: 15 });
        if (parsed) strikeCandidates.push(parsed.value);
      }
    }
  }

  const activeOnlyText = cleanedHtml
    .replace(/<(?:del|s|strike)\b[^>]*>[\s\S]*?<\/(?:del|s|strike)>/gi, ' ')
    .replace(/<(?:span|div|p)\b[^>]*class\s*=\s*["'][^"']*(?:line-through|old-price|oldPrice|compare-at|compare_at|original-price|was-price|price-old|regular-price|strikethrough|eski-fiyat)[^"']*["'][^>]*>[\s\S]{0,160}?<\/(?:span|div|p)>/gi, ' ')
    .replace(/~~[^~]{1,60}~~/g, ' ')
    .replace(/<[^>]+>/g, '\n');

  const scored = [];
  for (const rawLine of activeOnlyText.split(/\r?\n/)) {
    const line = decodeHtmlEntities(rawLine).trim();
    if (!line || line.length > 260) continue;
    if (NON_PRODUCT_PRICE_PHRASE_RX.test(line) || INSTALLMENT_MULT_RX.test(line)) continue;

    const glued = line.match(GLUED_DISCOUNT_PAIR_RX);
    if (glued) {
      const p1 = parseNormalizedPrice(glued[1], { currencyHint, minValue: 15 });
      const p2 = parseNormalizedPrice(glued[2], { currencyHint, minValue: 15 });
      if (p1 && p2) {
        const low = p1.value <= p2.value ? p1 : p2;
        const high = p1.value > p2.value ? p1.value : p2.value;
        scored.push({ ...low, score: 40, orderIndex: scored.length, pairedOriginal: validOriginal(low.value, high) });
        continue;
      }
    }

    PRICE_TOKEN_RX.lastIndex = 0;
    const tokens = [];
    let tok;
    while ((tok = PRICE_TOKEN_RX.exec(line)) !== null) {
      tokens.push(tok[0]);
    }
    // Handle bare 2-price discount pair lines like "₺ 1,799.00₺ 1,199.20" (e.g. Jina Markdown on İkas/Void)
    if (tokens.length === 2 && line.length <= 42) {
      const p1 = parseNormalizedPrice(tokens[0], { currencyHint, minValue: 15 });
      const p2 = parseNormalizedPrice(tokens[1], { currencyHint, minValue: 15 });
      const leftover = line.replace(tokens[0], '').replace(tokens[1], '').trim();
      if (p1 && p2 && p2.value < p1.value - PRICE_EPSILON && p1.value <= p2.value * 5 && leftover.length <= 4) {
        scored.push({ ...p2, score: 35, orderIndex: scored.length, pairedOriginal: validOriginal(p2.value, p1.value) });
        continue;
      }
    }
    for (const tokText of tokens) {
      const parsed = parseNormalizedPrice(tokText, { currencyHint, minValue: 15 });
      if (!parsed) continue;
      let score = 10;
      if (/(?:indirimli|sepette|g[üu]ncel|sat[ıi][şs]|fiyat|sale|now)/i.test(line)) score += 15;
      if (/(?:eski|liste|normal|original|was)/i.test(line)) score -= 12;
      scored.push({ ...parsed, score, orderIndex: scored.length, pairedOriginal: null });
    }
  }

  if (scored.length > 0) {
    // Preserve document order (main product near top) when score is tied — never pick cheapest accessory at bottom!
    scored.sort((a, b) => (b.score - a.score) || (a.orderIndex - b.orderIndex));
    const best = scored[0];
    const matchingStrikes = strikeCandidates.filter((v) => v > best.value + PRICE_EPSILON && v <= best.value * 5);
    const bestOrig = best.pairedOriginal ?? (matchingStrikes.length > 0 ? Math.min(...matchingStrikes) : null);
    return {
      title: '',
      brand: '',
      colorRaw: '',
      price: best.value,
      originalPrice: validOriginal(best.value, bestOrig),
      currency: best.currency,
      formattedPrice: best.formatted,
      imageUrls: [],
      source: 'smart_dom'
    };
  }

  if (saleJson) {
    return {
      title: '',
      brand: '',
      colorRaw: '',
      price: saleJson.value,
      originalPrice: validOriginal(saleJson.value, regJson?.value ?? null),
      currency: saleJson.currency,
      formattedPrice: saleJson.formatted,
      imageUrls: [],
      source: 'store_pattern'
    };
  }
  if (regJson) {
    const matchingStrikes = strikeCandidates.filter((v) => v > regJson.value + PRICE_EPSILON && v <= regJson.value * 5);
    return {
      title: '',
      brand: '',
      colorRaw: '',
      price: regJson.value,
      originalPrice: validOriginal(regJson.value, matchingStrikes.length > 0 ? Math.min(...matchingStrikes) : null),
      currency: regJson.currency,
      formattedPrice: regJson.formatted,
      imageUrls: [],
      source: 'store_pattern'
    };
  }
  return null;
}

// ---------------------------------------------------------------------------
// 6. URL-Slug, Brand, Category & Color Inference (1:1 with Android)
// ---------------------------------------------------------------------------

function toCleanTitleCase(slug) {
  const words = String(slug || '')
    .replace(/[+_]+/g, ' ')
    .replace(/-+/g, ' ')
    .trim()
    .split(/\s+/)
    .filter((w) => w && !/^\d{4,}$/.test(w) && !/^(?:p|c\d+p\d+|c\d+|l\d+|n\d+|p\d+|pm|hbv\w+|tr|en|urun|product|detail|highlight|null)$/i.test(w));

  return words
    .map((w) => {
      const lower = w.toLocaleLowerCase('tr-TR');
      if (TR_SLUG_WORD_MAP[lower]) return TR_SLUG_WORD_MAP[lower];
      return lower.charAt(0).toLocaleUpperCase('tr-TR') + lower.slice(1);
    })
    .join(' ')
    .trim();
}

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
  try { u = new URL(cleanUrl); } catch {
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
  if (SHORTLINK_HOSTS.has(host)) {
    return { title: '', brand: '', categoryHint: null, subCategoryHint: null, colorHint: null };
  }

  const segments = u.pathname
    .split('/')
    .map((seg) => { try { return decodeURIComponent(seg); } catch { return seg; } })
    .filter(Boolean);

  let productSlug = '';
  if (host.includes('trendyol.com') && segments.length >= 2) {
    const brandSeg = segments[0].toLowerCase();
    if (!/^(?:sr|butik|magaza|p|urun|kadin|erkek|cocuk)$/i.test(brandSeg)) {
      brand = SLUG_BRAND_ALIASES[brandSeg] || toCleanTitleCase(brandSeg);
    }
    productSlug = (segments.find((seg) => /-p-\d+/i.test(seg)) || segments[1] || '').replace(/-p-\d+.*$/i, '');
  } else if (host.includes('hepsiburada.com') && segments.length >= 1) {
    productSlug = (segments.find((seg) => /-p[m]?-/i.test(seg)) || segments[segments.length - 1] || '').replace(/-p[m]?-[a-z0-9]+.*$/i, '');
  } else {
    const filtered = segments
      .filter((seg) => !/^(?:tr|en|de|fr|es|us|uk|p|pd|dp|product|products|urun|item|shop|kadin|erkek|woman|man|men|women|highlight|collections?|categor(?:y|ies)|kategori|koleksiyon|giyim|kiyafetler|null)$/i.test(seg))
      .map((seg) => seg
        .replace(/\.html?$/i, '')
        .replace(/-c\d+p\d+.*$/i, '')
        .replace(/-c\d+$/i, '')
        .replace(/-l\d+$/i, '')
        .replace(/-n\d+$/i, '')
        .replace(/-p-?\d{4,}.*$/i, '')
        .replace(/-\d{5,}$/i, '')
      )
      .filter(Boolean);
    productSlug = filtered.sort((a, b) => b.length - a.length)[0] || '';
  }

  const title = toCleanTitleCase(productSlug);
  const hints = inferGarmentHints(`${brand} ${title} ${u.pathname}`);
  return { title, brand, ...hints };
}

// ---------------------------------------------------------------------------
// 7. Unified Multi-Layer Entrypoint (1:1 with Android PriceExtractionEngine)
// ---------------------------------------------------------------------------

export function buildFriendlyFetchMessage(result, lang = 'TR') {
  const isTr = lang === 'TR';
  if (result.isCategoryPage) {
    return isTr
      ? 'Bu bir kategori sayfası linki görünüyor; fiyat takibi için tekil ürün sayfasının linkini yapıştır.'
      : 'This looks like a category page link; paste a single product page URL for price tracking.';
  }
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

function buildResultFromSingleLayer(layer, pageUrl, botBlocked) {
  const inputUrl = extractProductUrlFromText(pageUrl);
  const resolvedUrl = upgradeHttpToHttps(inputUrl) || inputUrl;
  const slug = extractMetadataFromUrlSlug(resolvedUrl);
  const title = layer.title || slug.title;
  const brand = layer.brand || slug.brand;
  const currency = layer.currency || detectCurrencyCode('', resolvedUrl);
  const formattedPrice = layer.formattedPrice || (layer.price ? formatPriceForCurrency(layer.price, currency) : '');
  const originalPrice = validOriginal(layer.price, layer.originalPrice);
  const hints = inferGarmentHints(`${brand} ${title} ${layer.colorRaw || ''} ${resolvedUrl}`);
  const res = {
    inputUrl,
    resolvedUrl,
    title,
    brand,
    price: layer.price,
    originalPrice,
    currency,
    formattedPrice,
    imageUrls: layer.imageUrls || [],
    colorHint: hints.colorHint || slug.colorHint || null,
    categoryHint: hints.categoryHint || slug.categoryHint || null,
    subCategoryHint: hints.subCategoryHint || slug.subCategoryHint || null,
    source: layer.source,
    partial: layer.price == null,
    botBlocked
  };
  res.userMessageTr = buildFriendlyFetchMessage(res, 'TR');
  res.userMessageEn = buildFriendlyFetchMessage(res, 'EN');
  return res;
}

export function extractMetadataFromHtml(html, pageUrl = '', { statusCode = 200 } = {}) {
  const inputUrl = extractProductUrlFromText(pageUrl);
  const resolvedUrl = upgradeHttpToHttps(inputUrl) || inputUrl;
  const raw = String(html || '');

  const slugFallback = extractMetadataFromUrlSlug(resolvedUrl);
  const layers = [
    extractTrendyolFromHtml(raw, resolvedUrl),
    extractShopifyFromHtml(raw, resolvedUrl),
    extractIkasFromHtml(raw, resolvedUrl),
    extractTicimaxFromHtml(raw, resolvedUrl),
    extractWooCommerceFromHtml(raw, resolvedUrl),
    extractShopierFromHtml(raw, resolvedUrl),
    extractInditexFromHtml(raw, resolvedUrl),
    extractFromJsonLd(raw, resolvedUrl),
    extractFromMetaAndMicrodata(raw, resolvedUrl),
    extractFromSmartDom(raw, resolvedUrl)
  ].filter(Boolean);

  let price = null;
  let originalPrice = null;
  let currency = detectCurrencyCode('', resolvedUrl);
  let formattedPrice = '';
  let title = '';
  let brand = '';
  let colorRaw = '';
  let source = 'none';
  const imageUrls = [];

  const authoritativeSources = new Set([
    'trendyol_html', 'trendyol_api', 'shopify_embedded', 'shopify_json',
    'ikas_next_data', 'ticimax', 'woocommerce', 'shopier', 'inditex_json'
  ]);
  for (const layer of layers) {
    if (price == null && layer.price != null && layer.price > 0) {
      price = layer.price;
      originalPrice = validOriginal(price, layer.originalPrice);
      currency = layer.currency || 'TRY';
      formattedPrice = layer.formattedPrice || formatPriceForCurrency(price, currency);
      source = layer.source;
    } else if (
      price != null &&
      originalPrice == null &&
      layer.originalPrice != null &&
      !authoritativeSources.has(source) &&
      layer.price != null &&
      Math.abs(layer.price - price) <= 1.0 &&
      layer.source !== 'smart_dom' &&
      layer.source !== 'store_pattern'
    ) {
      originalPrice = validOriginal(price, layer.originalPrice);
    }
    if (!title && layer.title) title = layer.title;
    if (!brand && layer.brand) brand = layer.brand;
    if (!colorRaw && layer.colorRaw) colorRaw = layer.colorRaw;
    if (Array.isArray(layer.imageUrls)) {
      for (const img of layer.imageUrls) {
        if (img && !imageUrls.includes(img) && imageUrls.length < 5) imageUrls.push(img);
      }
    }
  }

  const isCategory = price == null && isCategoryPageUrl(resolvedUrl);
  const botBlocked = price == null && !isCategory && isBotChallengeHtml(raw, statusCode);
  if (botBlocked) {
    title = '';
    brand = '';
    imageUrls.length = 0;
    source = 'none';
  }

  if (!title && slugFallback.title) {
    title = slugFallback.title;
    if (source === 'none') source = isCategory ? 'category_url' : 'url_slug';
  }
  if (!brand && slugFallback.brand) {
    brand = slugFallback.brand;
    if (source === 'none') source = isCategory ? 'category_url' : 'url_slug';
  }
  if (isCategory) {
    source = 'category_url';
  }

  const hints = inferGarmentHints(`${brand} ${title} ${colorRaw} ${resolvedUrl}`);
  const result = {
    inputUrl,
    resolvedUrl,
    title,
    brand,
    price,
    originalPrice,
    currency,
    formattedPrice,
    imageUrls,
    colorHint: hints.colorHint || slugFallback.colorHint || null,
    categoryHint: hints.categoryHint || slugFallback.categoryHint || null,
    subCategoryHint: hints.subCategoryHint || slugFallback.subCategoryHint || null,
    source,
    partial: price == null,
    botBlocked,
    isCategoryPage: isCategory
  };
  result.userMessageTr = buildFriendlyFetchMessage(result, 'TR');
  result.userMessageEn = buildFriendlyFetchMessage(result, 'EN');
  return result;
}

export function buildCategoryPageResult(inputUrl, resolvedUrl = inputUrl) {
  const cleanInput = extractProductUrlFromText(inputUrl);
  const cleanResolved = upgradeHttpToHttps(resolvedUrl) || upgradeHttpToHttps(cleanInput) || cleanInput;
  const slug = extractMetadataFromUrlSlug(cleanResolved);
  const currency = detectCurrencyCode('', cleanResolved);
  const res = {
    inputUrl: cleanInput,
    resolvedUrl: cleanResolved,
    title: slug.title,
    brand: slug.brand,
    price: null,
    originalPrice: null,
    currency,
    formattedPrice: '',
    imageUrls: [],
    colorHint: slug.colorHint || null,
    categoryHint: slug.categoryHint || null,
    subCategoryHint: slug.subCategoryHint || null,
    source: 'category_url',
    partial: true,
    botBlocked: false,
    isCategoryPage: true
  };
  res.userMessageTr = buildFriendlyFetchMessage(res, 'TR');
  res.userMessageEn = buildFriendlyFetchMessage(res, 'EN');
  return res;
}

export function extractPriceFromHtml(html, pageUrl = '') {
  return extractMetadataFromHtml(html, pageUrl).price;
}

export function mergeMetadata(primary, secondary) {
  if (!primary) return secondary;
  if (!secondary) return primary;
  const resolvedUrl = primary.resolvedUrl || secondary.resolvedUrl || '';
  const price = primary.price ?? secondary.price ?? null;
  const currency = primary.price != null ? (primary.currency || 'TRY') : (secondary.currency || 'TRY');
  const formattedPrice = primary.price != null
    ? (primary.formattedPrice || formatPriceForCurrency(primary.price, currency))
    : (secondary.formattedPrice || (secondary.price != null ? formatPriceForCurrency(secondary.price, currency) : ''));
  const originalPrice = validOriginal(price, primary.originalPrice ?? secondary.originalPrice ?? null);
  const title = primary.title || secondary.title || '';
  const brand = primary.brand || secondary.brand || '';
  const imageUrls = [...new Set([...(primary.imageUrls || []), ...(secondary.imageUrls || [])])].slice(0, 5);
  const isCategory = price == null && Boolean(primary.isCategoryPage || secondary.isCategoryPage || isCategoryPageUrl(resolvedUrl));
  const botBlocked = price == null && !isCategory && Boolean(primary.botBlocked || secondary.botBlocked);
  const source = primary.price != null
    ? primary.source
    : (secondary.price != null
      ? secondary.source
      : (isCategory ? 'category_url' : (primary.source && primary.source !== 'none' ? primary.source : secondary.source)));
  const hints = inferGarmentHints(`${brand} ${title} ${resolvedUrl}`);
  const res = {
    inputUrl: primary.inputUrl || secondary.inputUrl || '',
    resolvedUrl,
    title,
    brand,
    price,
    originalPrice,
    currency,
    formattedPrice,
    imageUrls,
    colorHint: primary.colorHint || secondary.colorHint || hints.colorHint || null,
    categoryHint: primary.categoryHint || secondary.categoryHint || hints.categoryHint || null,
    subCategoryHint: primary.subCategoryHint || secondary.subCategoryHint || hints.subCategoryHint || null,
    source: source || 'none',
    partial: price == null,
    botBlocked,
    isCategoryPage: isCategory
  };
  res.userMessageTr = buildFriendlyFetchMessage(res, 'TR');
  res.userMessageEn = buildFriendlyFetchMessage(res, 'EN');
  return res;
}

export function parseWorkerProductResponse(payload, fallbackUrl = '') {
  if (!payload || typeof payload !== 'object') return null;
  const resolvedUrl = upgradeHttpToHttps(payload.finalUrl || fallbackUrl) || fallbackUrl;
  const blocked = Boolean(payload.blocked);
  const ok = Boolean(payload.ok);
  const currency = detectCurrencyCode(String(payload.currency || ''), resolvedUrl);

  const readNum = (raw) => {
    if (typeof raw === 'number' && Number.isFinite(raw) && raw > 0 && raw < 1000000) return roundPrice(raw);
    if (typeof raw === 'string' && raw.trim()) return parseNormalizedPrice(raw, { currencyHint: currency })?.value ?? null;
    return null;
  };

  const price = readNum(payload.price);
  const originalPrice = validOriginal(price, readNum(payload.originalPrice) ?? readNum(payload.compareAtPrice) ?? readNum(payload.oldPrice));
  const rawTitleStr = String(payload.title || '');
  const effectiveBlocked = price == null && (blocked || (rawTitleStr.trim().toLowerCase() === '&nbsp;' && INDITEX_HOST_RX.test(resolvedUrl)));
  const rawTitle = effectiveBlocked ? '' : cleanStoreTitle(rawTitleStr);
  const rawBrand = effectiveBlocked ? '' : decodeHtmlEntities(payload.brand || '');

  const imageUrls = [];
  if (!effectiveBlocked) {
    const rawImgs = [];
    if (typeof payload.imageUrl === 'string' && payload.imageUrl.trim()) rawImgs.push(payload.imageUrl);
    if (Array.isArray(payload.imageUrls)) {
      for (const u of payload.imageUrls) if (typeof u === 'string' && u.trim()) rawImgs.push(u);
    }
    for (const img of rawImgs) {
      const abs = resolveAbsoluteImageUrl(img, resolvedUrl);
      if (abs && !imageUrls.includes(abs) && imageUrls.length < 5) imageUrls.push(abs);
    }
  }

  const slug = extractMetadataFromUrlSlug(resolvedUrl);
  const title = rawTitle || slug.title;
  const brand = rawBrand || slug.brand;
  const formattedPrice = price != null ? formatPriceForCurrency(price, currency) : '';
  const rawSource = String(payload.source || '').trim().toLowerCase();
  const source = price != null ? (rawSource ? `worker_${rawSource}` : 'worker') : ((title || brand) ? 'url_slug' : 'none');
  const hints = inferGarmentHints(`${brand} ${title} ${resolvedUrl}`);

  const res = {
    ok,
    inputUrl: fallbackUrl,
    resolvedUrl,
    title,
    brand,
    price,
    originalPrice,
    currency,
    formattedPrice,
    imageUrls,
    colorHint: hints.colorHint || slug.colorHint || null,
    categoryHint: hints.categoryHint || slug.categoryHint || null,
    subCategoryHint: hints.subCategoryHint || slug.subCategoryHint || null,
    source,
    partial: price == null,
    botBlocked: effectiveBlocked
  };
  res.userMessageTr = buildFriendlyFetchMessage(res, 'TR');
  res.userMessageEn = buildFriendlyFetchMessage(res, 'EN');
  return res;
}
