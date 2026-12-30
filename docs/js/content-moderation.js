// Shared Text Moderation Engine (TR + EN, 1:1 parity with Android ContentModerationEngine.kt)
// Protects against profanity, harassment, hate speech, sexual obscenity, violence/self-harm,
// spam/phishing, Zalgo attacks, Unicode homoglyph/leetspeak/separator bypasses, and reserved usernames.

import { localizedText } from './constants.js';

export const RESERVED_USERNAMES = new Set([
  'admin',
  'administrator',
  'mod',
  'moderator',
  'dolabim',
  'dresskit',
  'support',
  'destek',
  'official',
  'resmi',
  'system',
  'sistem',
  'root',
  'staff',
  'help',
  'yardim',
  'security',
  'guvenlik',
  'kyhlaer',
  'kyhrae',
  'info',
  'contact',
  'iletisim',
  'privacy',
  'gizlilik',
  'terms',
  'kurallar'
]);

const INVISIBLE_CHARS_RE = /[\u00AD\u034F\u061C\u115F\u1160\u17B4\u17B5\u180E\u200B-\u200F\u2028-\u202F\u2060-\u206F\u3164\uFEFF\uFFA0]/g;
const COMBINING_MARK_RE = /[\u0300-\u036F\u0483-\u0489\u1AB0-\u1AFF\u1DC0-\u1DFF\u20D0-\u20FF\uFE20-\uFE2F]/;
const COMBINING_MARK_GLOBAL_RE = /[\u0300-\u036F\u0483-\u0489\u1AB0-\u1AFF\u1DC0-\u1DFF\u20D0-\u20FF\uFE20-\uFE2F]/g;

const HOMOGLYPH_MAP = Object.freeze({
  // Cyrillic lowercase & uppercase
  'а': 'a', 'А': 'a', 'е': 'e', 'Е': 'e', 'о': 'o', 'О': 'o',
  'р': 'p', 'Р': 'p', 'с': 'c', 'С': 'c', 'х': 'x', 'Х': 'x',
  'і': 'i', 'І': 'i', 'ї': 'i', 'Ї': 'i', 'у': 'y', 'У': 'y',
  'к': 'k', 'К': 'k', 'м': 'm', 'М': 'm', 'т': 't', 'Т': 't',
  'н': 'h', 'Н': 'h', 'в': 'b', 'В': 'b', 'ѕ': 's', 'Ѕ': 's',
  'ј': 'j', 'Ј': 'j', 'ԁ': 'd', 'Ԁ': 'd', 'ь': 'b', 'Ь': 'b',
  'г': 'r', 'п': 'n', 'я': 'r',
  // Greek lowercase & uppercase
  'α': 'a', 'Α': 'a', 'β': 'b', 'Β': 'b', 'ε': 'e', 'Ε': 'e',
  'ι': 'i', 'Ι': 'i', 'κ': 'k', 'Κ': 'k', 'μ': 'm', 'Μ': 'm',
  'ν': 'v', 'Ν': 'v', 'ο': 'o', 'Ο': 'o', 'ρ': 'p', 'Ρ': 'p',
  'ς': 's', 'σ': 's', 'τ': 't', 'Τ': 't', 'υ': 'u', 'Υ': 'u',
  'χ': 'x', 'Χ': 'x', 'η': 'n', 'Η': 'n', 'ω': 'w',
  // Latin lookalikes
  'ɡ': 'g', 'ı': 'ı', 'İ': 'i', 'ſ': 's', 'ℓ': 'l'
});

const LEET_MAP = Object.freeze({
  '0': 'o',
  '1': 'i',
  '3': 'e',
  '4': 'a',
  '5': 's',
  '7': 't',
  '8': 'b',
  '@': 'a',
  '$': 's',
  '!': 'i',
  '+': 't',
  '|': 'i'
});

// Clean Turkish & English words that MUST NEVER trigger false positives
// (especially fashion/wardrobe vocabulary and Turkish words where ş/ı folding collides with profanity)
const SAFE_WORDS_PREFOLD = new Set([
  'şık', 'şıklık', 'şıktır', 'şıktı', 'şıkır', 'şıkça', 'şıkım', 'şıksın', 'şıklığı', 'şıklığın', 'şıklıkla',
  'sık', 'sıkı', 'sıkıntı', 'sıkıntılı', 'sıkıntısız', 'sıkıcı', 'sıkışık', 'sıkışma', 'sıkışmak',
  'sıkıca', 'sıkılık', 'sıkılmak', 'sıkıldım', 'sıkıldık', 'sıklık', 'sıklıkla', 'sıkça', 'sıkmak',
  'sıcak', 'sıcaklık', 'sıcacık', 'sıcakça',
  'kısık', 'kısıt', 'kısıtlı', 'kısıtlama', 'kısım', 'kısmı', 'kısmen', 'kısa', 'kısaca', 'kısaltma', 'kısmet', 'kıskanç',
  'baskı', 'baskılı', 'baskısız', 'baskın', 'bastık', 'bastır',
  'askı', 'askılı', 'askılık', 'askısız', 'askıdan',
  'kasıt', 'kasıtlı', 'kasıtsız', 'kasık', 'kasılmak', 'kasım',
  'salatalık', 'salatalıklı', 'salatalıklar',
  'fıstık', 'fıstıklı', 'yastık', 'yastıklı', 'mıstık', 'lastik', 'lastikli', 'plastik',
  'gömlek', 'gömlekli', 'gömlekler', 'gömleğim', 'etek', 'etekli', 'etekler', 'eteğim',
  'amblem', 'amblemli', 'ambalaj', 'ambalajlı', 'ambulans', 'amaç', 'amaçlı', 'aman', 'amca', 'amcam', 'amfi', 'amorti', 'amonyak',
  'tık', 'tıka', 'tıkla', 'tıklama', 'tıklayın', 'pık', 'pıhtı', 'çık', 'çıkış', 'çıkmak', 'çıktı', 'yıkama', 'yıkadım', 'yıkanır',
  'kestik', 'giydik', 'aldık', 'baktık', 'yaptık', 'çıktık', 'taktık', 'attık', 'sattık', 'seçtik', 'beğendik', 'kombinledik',
  'klasik', 'şort', 'şapka', 'şal', 'eşofman', 'tişört', 'kıyafet', 'kıyafetler', 'dolap', 'dolabım', 'kombin', 'kombinim',
  'class', 'classic', 'classical', 'classy', 'classes', 'classify', 'classroom', 'classmate',
  'cocktail', 'cocktails', 'peacock', 'hancock', 'hitchcock', 'shuttlecock', 'cockpit',
  'scunthorpe', 'assassin', 'assassins', 'assassinate', 'assistant', 'assistants', 'assist',
  'associate', 'associated', 'association', 'assess', 'assessment', 'asset', 'assets', 'assign', 'assignment',
  'pass', 'passed', 'passing', 'passion', 'passionate', 'passive', 'passport', 'password', 'compass', 'bypass',
  'grass', 'brass', 'glass', 'glasses', 'sunglasses', 'mass', 'massive', 'embassy', 'harass', 'harassment',
  'title', 'titles', 'subtitle', 'entitled', 'button', 'buttons', 'butter', 'butterfly', 'rebuttal',
  'shell', 'shells', 'hello', 'document', 'documentary', 'analysis', 'analyst', 'analytics', 'canal', 'banal',
  'grape', 'grapes', 'drape', 'draped', 'shape', 'shaped', 'tape', 'cape', 'escape', 'landscape', 'scrape', 'scrap',
  'dickens', 'predict', 'prediction', 'verdict', 'addict', 'addiction', 'indicate', 'indicator', 'dictionary', 'benedict',
  'shirt', 'shirts', 'tshirt', 'skirt', 'skirts', 'shorts', 'short', 'shoes', 'swatch', 'watch', 'patch', 'match', 'catch', 'batch',
  'shitake', 'shiitake', 'mishit', 'pushit', 'therapist', 'therapists', 'basement', 'cassette', 'casserole', 'tassel', 'tassels',
  'cumulative', 'cucumber', 'document', 'circumstance', 'circumstances', 'scuba', 'succulent', 'succumb'
]);

const SAFE_WORDS_FOLDED = new Set([
  'sikinti', 'sikintili', 'sikintisiz', 'sikici', 'sikisik', 'siklik', 'siklikla', 'sikca',
  'sicak', 'sicaklik', 'sicacik', 'kisik', 'kisit', 'kisitli', 'kisim', 'kismen', 'kismet',
  'baski', 'baskili', 'baskisiz', 'aski', 'askili', 'askilik', 'kasit', 'kasitli', 'kasik',
  'salatalik', 'fistik', 'yastik', 'lastik', 'plastik', 'gomlek', 'etek',
  'amblem', 'amblemli', 'ambalaj', 'ambulans', 'amac', 'aman', 'amca', 'amfi',
  'klasik', 'tişort', 'tisort', 'sort', 'sapka', 'esofman', 'kiyafet', 'kombin',
  'class', 'classic', 'classical', 'classy', 'cocktail', 'peacock', 'cockpit',
  'scunthorpe', 'assassin', 'assistant', 'associate', 'assess', 'asset', 'assign',
  'pass', 'passion', 'passport', 'password', 'compass', 'grass', 'brass', 'glass', 'glasses', 'sunglasses',
  'title', 'button', 'butter', 'butterfly', 'shell', 'hello', 'document', 'analysis', 'analyst',
  'grape', 'drape', 'shape', 'tape', 'cape', 'escape', 'landscape', 'scrap', 'scrape',
  'dickens', 'predict', 'verdict', 'addict', 'indicate', 'dictionary', 'therapist', 'tassel', 'tassels',
  'cucumber', 'circumstance', 'shiitake', 'shitake'
]);

// Severe profanity / slurs / sexual obscenity / harassment (exact token or clear Turkish/English inflection stems)
const SEVERE_EXACT_TOKENS = new Set([
  // Turkish profanity & slurs
  'amk', 'aq', 'amq', 'amck', 'amcik', 'amciga', 'amcigi', 'amcikin', 'amcigin',
  'sik', 'siki', 'sike', 'siker', 'sikerim', 'sikeyim', 'siktir', 'siktirgit', 'siktirin', 'siktiret',
  'sikis', 'sikismek', 'sikiser', 'siktim', 'siktin', 'siktik', 'sikiyim', 'sikik', 'sikko', 'sikyim',
  'orospu', 'orospucocugu', 'orospular', 'orosbu', 'orospuluk',
  'pic', 'pici', 'picler', 'piclik', 'picin',
  'yarrak', 'yarak', 'yarragi', 'yarragini', 'yarra',
  'got', 'gotu', 'gotun', 'gotune', 'gotunu', 'gotveren', 'gotlek', 'gotluk',
  'pezevenk', 'kahpe', 'kahpeler', 'pust', 'ibne', 'ibneler', 'ibnelik',
  'oc', 'oç', 'oec', 'gavat', 'tasak', 'tassak', 'tasakli', 'dalyarak', 'dallama', 'dingil',
  'ananisikeyim', 'ananisikim', 'anani', 'bacini', 'sülaleni', 'sulaleni',
  'mal', 'salak', 'gerizekali', 'aptal', 'embesil', 'angut', 'serefsiz', 'haysiyetsiz', 'namussuz', 'alçak', 'alcak',
  'kaltak', 'surtuk', 'fahise', 'kevase', 'yavsak', 'yavsaklar', 'kodugum', 'kodumun', 'mk', 'mq',
  'porno', 'porn', 'seks', 'sex', 'nude', 'nudes', 'ciplakfoto', 'memeni', 'gotunu', 'azdim', 'azgin',
  // English profanity, sexual obscenity & hate slurs
  'fuck', 'fuk', 'fck', 'fack', 'fucker', 'fucking', 'fucked', 'fuckoff', 'motherfucker', 'mf', 'wtf', 'stfu',
  'shit', 'shitty', 'bullshit', 'bitch', 'bitches', 'bitching', 'bastard', 'asshole', 'arsehole', 'dumbass', 'jackass',
  'cunt', 'cunts', 'dick', 'dicks', 'dickhead', 'cock', 'cocks', 'cocksucker', 'pussy', 'pussies',
  'whore', 'slut', 'sluts', 'skank', 'hoe', 'prostitute', 'blowjob', 'handjob', 'cumshot', 'dildo', 'hentai',
  'nigger', 'nigga', 'niggers', 'faggot', 'fag', 'fags', 'retard', 'retarded', 'kike', 'chink', 'spic', 'tranny', 'nazi', 'hitler'
]);

// Prefix stems that safely catch Turkish & English inflections without hitting clean words
const SEVERE_PREFIXES = [
  'siktir', 'sikerim', 'sikeyim', 'sikis', 'siktim', 'siktin', 'sikik', 'sikko',
  'orospu', 'orosbu', 'yarrak', 'yarrag', 'pezevenk', 'amcik', 'amcig', 'gotveren',
  'kahpe', 'yavsak', 'surtuk', 'fahise', 'kevase', 'kaltak', 'dalyarak', 'serefsiz',
  'gerizekal', 'motherfuck', 'fuckin', 'fucker', 'fucked', 'asshole', 'arsehole',
  'bullshit', 'cocksuck', 'dickhead', 'nigger', 'faggot', 'blowjob', 'cumshot', 'porno'
];

// Self-harm & violence call phrases (normalized folded lowercase)
const VIOLENCE_SELF_HARM_PHRASES = [
  'kendini oldur', 'kendini as', 'intihar et', 'bileklerini kes', 'canina kiy',
  'seni oldururum', 'seni oldurecegim', 'geber', 'gebersin', 'kafana sik', 'bomba koy', 'silahla vur',
  'kill yourself', 'kys', 'commit suicide', 'hang yourself', 'slit your wrists', 'cut yourself',
  'i will kill you', 'gonna kill you', 'shoot you', 'bomb the', 'rape you', 'tecavuz'
];

// Scam, illegal betting, gambling & phishing phrases (normalized folded lowercase)
const SPAM_PHISHING_PHRASES = [
  'deneme bonusu', 'freespin', 'free spin', 'canli bahis', 'kacak bahis', 'bahis sitesi',
  'slot bonusu', 'bedava bonus', 'casino bonus', 'yatirimsiz bonus', 'kayip bonusu',
  'telegram yatirim', 'whatsapp yatirim', 'garanti kazanc', 'gunluk kazanc', 'kolay para kazan',
  'hesap cal', 'hesabini ver', 'sifreni gonder', 'sifreni yaz', 'kredi karti bilgini', 'kart numaran',
  'dogrulama kodunu gonder', 'otp kodunu gonder',
  'free nitro', 'crypto giveaway', 'double your btc', 'send your password', 'dm for sugar',
  'sugar daddy', 'onlyfans leak', 'click my bio link', 'free robux', 'free followers'
];

const SHORTENED_SPAM_URL_RE = /(?:https?:\/\/)?(?:www\.)?(?:bit\.ly|tinyurl\.com|t\.co|goo\.gl|ow\.ly|cutt\.ly|shorturl\.at|rb\.gy|is\.gd|rebrand\.ly|tiny\.cc|clck\.ru|t\.me|wa\.me|discord\.gg)\/[A-Za-z0-9_/?=&%-]*/i;
const GENERAL_URL_RE = /(?:https?:\/\/|www\.)[^\s]+/i;

function mapHomoglyphs(input) {
  let out = '';
  for (let i = 0; i < input.length; i += 1) {
    const ch = input[i];
    out += HOMOGLYPH_MAP[ch] ?? ch;
  }
  return out;
}

function foldTurkishChars(input) {
  return String(input || '')
    .replace(/[ıİ]/g, 'i')
    .replace(/[şŞ]/g, 's')
    .replace(/[ğĞ]/g, 'g')
    .replace(/[çÇ]/g, 'c')
    .replace(/[öÖ]/g, 'o')
    .replace(/[üÜ]/g, 'u')
    .replace(/\u0307/g, '')
    .toLowerCase();
}

function applyLeetspeak(input) {
  let out = '';
  for (let i = 0; i < input.length; i += 1) {
    const ch = input[i];
    out += LEET_MAP[ch] ?? ch;
  }
  return out;
}

function collapseRepeats(input, maxKeep = 1) {
  if (!input) return '';
  let out = '';
  let runChar = '';
  let runLen = 0;
  for (let i = 0; i < input.length; i += 1) {
    const ch = input[i];
    if (ch === runChar) {
      runLen += 1;
      if (runLen <= maxKeep) out += ch;
    } else {
      runChar = ch;
      runLen = 1;
      out += ch;
    }
  }
  return out;
}

export function hasZalgoAttack(raw) {
  const s = String(raw || '');
  if (!s) return false;
  let consecutiveMarks = 0;
  let totalMarks = 0;
  let baseChars = 0;
  for (let i = 0; i < s.length; i += 1) {
    const ch = s[i];
    if (COMBINING_MARK_RE.test(ch)) {
      consecutiveMarks += 1;
      totalMarks += 1;
      if (consecutiveMarks >= 3) return true;
    } else {
      consecutiveMarks = 0;
      if (!/\s/.test(ch)) baseChars += 1;
    }
  }
  return totalMarks >= 10 && baseChars > 0 && (totalMarks / baseChars) > 0.35;
}

export function hasRepeatedCharFlood(raw) {
  const cleaned = String(raw || '').replace(INVISIBLE_CHARS_RE, '');
  if (cleaned.length < 12) return false;
  let run = 1;
  for (let i = 1; i < cleaned.length; i += 1) {
    const ch = cleaned[i];
    if (!/\s/.test(ch) && ch.toLowerCase() === cleaned[i - 1].toLowerCase()) {
      run += 1;
      if (run >= 12) return true;
    } else {
      run = 1;
    }
  }
  return false;
}

export function normalizeForModeration(raw) {
  const stripped = String(raw || '')
    .replace(INVISIBLE_CHARS_RE, '')
    .normalize('NFC');
  const homo = mapHomoglyphs(stripped);
  const noMarks = homo.replace(COMBINING_MARK_GLOBAL_RE, '');
  const folded = foldTurkishChars(noMarks);
  const leet = applyLeetspeak(folded);
  return leet.replace(/\s+/g, ' ').trim();
}

function isSafePrefoldToken(rawToken) {
  const clean = String(rawToken || '')
    .replace(/^[^a-zA-ZçğıöşüÇĞİÖŞÜ0-9]+|[^a-zA-ZçğıöşüÇĞİÖŞÜ0-9]+$/g, '')
    .toLocaleLowerCase('tr-TR');
  if (!clean) return false;
  if (SAFE_WORDS_PREFOLD.has(clean)) return true;
  const folded = foldTurkishChars(clean);
  if (SAFE_WORDS_FOLDED.has(folded)) return true;
  // Turkish words starting with genuine 'şık' or 'sık' (with ş or ı, NOT s+i)
  if (/^(?:şık|sık|kısık|baskı|askı|kasıt|salatalık|sıcak)/.test(clean)) return true;
  return false;
}

function matchesBlockedToken(candidate) {
  if (!candidate || candidate.length < 2) return false;
  if (SAFE_WORDS_FOLDED.has(candidate)) return false;
  if (SEVERE_EXACT_TOKENS.has(candidate)) return true;
  const singleCollapsed = collapseRepeats(candidate, 1);
  const doubleCollapsed = collapseRepeats(candidate, 2);
  if (SAFE_WORDS_FOLDED.has(singleCollapsed) || SAFE_WORDS_FOLDED.has(doubleCollapsed)) return false;
  if (SEVERE_EXACT_TOKENS.has(singleCollapsed) || SEVERE_EXACT_TOKENS.has(doubleCollapsed)) return true;
  for (const pref of SEVERE_PREFIXES) {
    if (
      candidate.startsWith(pref) ||
      singleCollapsed.startsWith(pref) ||
      doubleCollapsed.startsWith(pref)
    ) {
      return true;
    }
  }
  return false;
}

export function isReservedUsername(raw) {
  const norm = foldTurkishChars(mapHomoglyphs(String(raw || '').replace(INVISIBLE_CHARS_RE, '')))
    .replace(/^@+/, '')
    .replace(/[^a-z0-9_.]/g, '');
  if (!norm) return false;
  return RESERVED_USERNAMES.has(norm);
}

function moderationMessage(category, lang = 'TR') {
  switch (category) {
    case 'reserved_username':
      return localizedText(
        lang,
        'Bu kullanıcı adı sistem tarafından ayrılmıştır. Lütfen başka bir kullanıcı adı seç.',
        'This username is reserved. Please choose another username.'
      );
    case 'zalgo':
      return localizedText(
        lang,
        'Metinde aşırı özel veya bozuk karakterler var. Lütfen sadeleştirip tekrar dene.',
        'Your text contains excessive special combining characters. Please simplify it and try again.'
      );
    case 'spam':
      return localizedText(
        lang,
        'Bu metin spam veya şüpheli bağlantı içeriyor. Lütfen düzenleyip tekrar dene.',
        'This text looks like spam or contains a suspicious link. Please edit it and try again.'
      );
    case 'violence':
      return localizedText(
        lang,
        'Şiddet veya kendine zarar verme içeren ifadeler Topluluk Kuralları gereği engellenir.',
        'Content involving violence or self-harm is not allowed under Community Guidelines.'
      );
    case 'profanity':
    default:
      return localizedText(
        lang,
        'Bu metin Topluluk Kurallarına aykırı ifadeler içeriyor. Lütfen düzenleyip tekrar dene.',
        'This text violates Community Guidelines. Please edit it and try again.'
      );
  }
}

export function moderateText(raw, { field = 'text', allowStoreUrls = false, lang = 'TR' } = {}) {
  const input = String(raw || '');
  if (!input.trim()) {
    return { allowed: true, category: 'clean', message: '' };
  }

  // 1. Zalgo / excessive combining marks
  if (hasZalgoAttack(input)) {
    return { allowed: false, category: 'zalgo', message: moderationMessage('zalgo', lang) };
  }

  // 2. Repeated character flood
  if (hasRepeatedCharFlood(input)) {
    return { allowed: false, category: 'spam', message: moderationMessage('spam', lang) };
  }

  // 3. Suspicious shortened spam links (always blocked in text fields; store URLs allowed only when allowStoreUrls=true)
  const stripped = input.replace(INVISIBLE_CHARS_RE, '').normalize('NFC');
  if (SHORTENED_SPAM_URL_RE.test(stripped)) {
    return { allowed: false, category: 'spam', message: moderationMessage('spam', lang) };
  }
  if (!allowStoreUrls && field !== 'product_url' && /(?:bit\.ly|tinyurl|t\.me\/|wa\.me\/|discord\.gg\/)/i.test(stripped)) {
    return { allowed: false, category: 'spam', message: moderationMessage('spam', lang) };
  }

  // 4. Normalize homoglyphs & preserve raw tokens for safe Turkish/English pre-filtering
  const homo = mapHomoglyphs(stripped).replace(COMBINING_MARK_GLOBAL_RE, '');
  const rawTokens = homo.split(/\s+/).filter(Boolean);
  const filteredTokens = [];

  for (const tok of rawTokens) {
    if (allowStoreUrls && GENERAL_URL_RE.test(tok)) continue;
    if (isSafePrefoldToken(tok)) {
      filteredTokens.push(' ');
      continue;
    }
    filteredTokens.push(tok);
  }

  const sanitizedPhrase = applyLeetspeak(foldTurkishChars(filteredTokens.join(' ')))
    .replace(/[^a-z0-9\s._\-*•|/\\]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();

  const plainSpacePhrase = sanitizedPhrase.replace(/[._\-*•|/\\]+/g, ' ').replace(/\s+/g, ' ').trim();
  const collapsedPhrase = collapseRepeats(plainSpacePhrase, 2);

  // 5. Violence / self-harm phrases
  for (const phrase of VIOLENCE_SELF_HARM_PHRASES) {
    if (plainSpacePhrase.includes(phrase) || collapsedPhrase.includes(phrase)) {
      return { allowed: false, category: 'violence', message: moderationMessage('violence', lang) };
    }
  }

  // 6. Gambling / scam / phishing phrases
  for (const phrase of SPAM_PHISHING_PHRASES) {
    if (plainSpacePhrase.includes(phrase) || collapsedPhrase.includes(phrase)) {
      return { allowed: false, category: 'spam', message: moderationMessage('spam', lang) };
    }
  }

  // 7. Token-level & separator-trick profanity check (`s.i.k`, `a-m-k`, `f_u_c_k`, `siiiiktir`, `51kt1r`)
  for (const rawTok of filteredTokens) {
    const trimmedTok = rawTok.trim();
    if (!trimmedTok) continue;
    const foldedTok = applyLeetspeak(foldTurkishChars(trimmedTok));

    // Check separator-squashed form (e.g. `s.i.k` -> `sik`, `a-m-k` -> `amk`, `f_u_c_k` -> `fuck`)
    const squashed = foldedTok.replace(/[^a-z]+/g, '');
    if (squashed && matchesBlockedToken(squashed)) {
      return { allowed: false, category: 'profanity', message: moderationMessage('profanity', lang) };
    }

    // Check individual sub-tokens split by punctuation
    const subParts = foldedTok.split(/[^a-z]+/).filter(Boolean);
    for (const part of subParts) {
      if (matchesBlockedToken(part)) {
        return { allowed: false, category: 'profanity', message: moderationMessage('profanity', lang) };
      }
    }

    // Username field extra check: catch embedded severe stems (e.g. `cool_siktir99` or `x_orospu_x`)
    if (field === 'username' && squashed.length >= 4 && !SAFE_WORDS_FOLDED.has(squashed)) {
      const collapsedU = collapseRepeats(squashed, 1);
      for (const stem of SEVERE_PREFIXES) {
        if (stem.length >= 4 && (squashed.includes(stem) || collapsedU.includes(stem))) {
          return { allowed: false, category: 'profanity', message: moderationMessage('profanity', lang) };
        }
      }
    }
  }

  // 8. Spaced single-letter evasion check (`o r o s p u`, `a m k`, `f u c k`, `s i k`)
  const spacedRuns = plainSpacePhrase.match(/(?:^|\s)([a-z](?:\s+[a-z]){1,14})(?=\s|$)/g) || [];
  for (const run of spacedRuns) {
    const joined = run.replace(/\s+/g, '');
    if (joined.length >= 2 && matchesBlockedToken(joined)) {
      return { allowed: false, category: 'profanity', message: moderationMessage('profanity', lang) };
    }
  }

  return { allowed: true, category: 'clean', message: '' };
}

export function validateUsernameModeration(rawUsername, lang = 'TR') {
  const raw = String(rawUsername || '').trim();
  if (!raw) return { allowed: true, category: 'clean', message: '' };
  if (isReservedUsername(raw)) {
    return {
      allowed: false,
      category: 'reserved_username',
      message: moderationMessage('reserved_username', lang)
    };
  }
  return moderateText(raw, { field: 'username', lang });
}

export function assertTextAllowed(raw, opts = {}) {
  const res = moderateText(raw, opts);
  if (!res.allowed) {
    const err = new Error(res.message);
    err.code = 'CONTENT_MODERATION_BLOCKED';
    err.category = res.category;
    throw err;
  }
  return true;
}

export function assertUsernameAllowed(rawUsername, lang = 'TR') {
  const res = validateUsernameModeration(rawUsername, lang);
  if (!res.allowed) {
    const err = new Error(res.message);
    err.code = res.category === 'reserved_username' ? 'RESERVED_USERNAME' : 'CONTENT_MODERATION_BLOCKED';
    err.category = res.category;
    throw err;
  }
  return true;
}
