package com.dresskit.wardrobe.data

import com.dresskit.wardrobe.model.AppLanguage
import com.dresskit.wardrobe.model.localizedText
import java.text.Normalizer
import java.util.Locale

data class ModerationResult(
    val allowed: Boolean,
    val category: String = "clean",
    val message: String = ""
)

class ContentModerationException(
    val category: String,
    override val message: String
) : IllegalArgumentException(message)

/**
 * Shared Text Moderation Engine (TR + EN, 1:1 parity with Web `docs/js/content-moderation.js`).
 * Protects against profanity, harassment, hate speech, sexual obscenity, violence/self-harm,
 * spam/phishing, Zalgo attacks, Unicode homoglyph/leetspeak/separator bypasses, and reserved usernames.
 */
object ContentModerationEngine {

    val RESERVED_USERNAMES: Set<String> = setOf(
        "admin",
        "administrator",
        "mod",
        "moderator",
        "dolabim",
        "dresskit",
        "support",
        "destek",
        "official",
        "resmi",
        "system",
        "sistem",
        "root",
        "staff",
        "help",
        "yardim",
        "security",
        "guvenlik",
        "kyhlaer",
        "kyhrae",
        "info",
        "contact",
        "iletisim",
        "privacy",
        "gizlilik",
        "terms",
        "kurallar"
    )

    private val TR_LOCALE = Locale.forLanguageTag("tr-TR")

    private val INVISIBLE_CHARS_REGEX =
        Regex("[\u00AD\u034F\u061C\u115F\u1160\u17B4\u17B5\u180E\u200B-\u200F\u2028-\u202F\u2060-\u206F\u3164\uFEFF\uFFA0]")
    private val COMBINING_MARK_REGEX =
        Regex("[\u0300-\u036F\u0483-\u0489\u1AB0-\u1AFF\u1DC0-\u1DFF\u20D0-\u20FF\uFE20-\uFE2F]")

    private val HOMOGLYPH_MAP: Map<Char, Char> = mapOf(
        // Cyrillic lowercase & uppercase
        'а' to 'a', 'А' to 'a', 'е' to 'e', 'Е' to 'e', 'о' to 'o', 'О' to 'o',
        'р' to 'p', 'Р' to 'p', 'с' to 'c', 'С' to 'c', 'х' to 'x', 'Х' to 'x',
        'і' to 'i', 'І' to 'i', 'ї' to 'i', 'Ї' to 'i', 'у' to 'y', 'У' to 'y',
        'к' to 'k', 'К' to 'k', 'м' to 'm', 'М' to 'm', 'т' to 't', 'Т' to 't',
        'н' to 'h', 'Н' to 'h', 'в' to 'b', 'В' to 'b', 'ѕ' to 's', 'Ѕ' to 's',
        'ј' to 'j', 'Ј' to 'j', 'ԁ' to 'd', 'Ԁ' to 'd', 'ь' to 'b', 'Ь' to 'b',
        'г' to 'r', 'п' to 'n', 'я' to 'r',
        // Greek lowercase & uppercase
        'α' to 'a', 'Α' to 'a', 'β' to 'b', 'Β' to 'b', 'ε' to 'e', 'Ε' to 'e',
        'ι' to 'i', 'Ι' to 'i', 'κ' to 'k', 'Κ' to 'k', 'μ' to 'm', 'Μ' to 'm',
        'ν' to 'v', 'Ν' to 'v', 'ο' to 'o', 'Ο' to 'o', 'ρ' to 'p', 'Ρ' to 'p',
        'ς' to 's', 'σ' to 's', 'τ' to 't', 'Τ' to 't', 'υ' to 'u', 'Υ' to 'u',
        'χ' to 'x', 'Χ' to 'x', 'η' to 'n', 'Η' to 'n', 'ω' to 'w',
        // Latin lookalikes
        'ɡ' to 'g', 'İ' to 'i', 'ſ' to 's', 'ℓ' to 'l'
    )

    private val LEET_MAP: Map<Char, Char> = mapOf(
        '0' to 'o',
        '1' to 'i',
        '3' to 'e',
        '4' to 'a',
        '5' to 's',
        '7' to 't',
        '8' to 'b',
        '@' to 'a',
        '$' to 's',
        '!' to 'i',
        '+' to 't',
        '|' to 'i'
    )

    private val SAFE_WORDS_PREFOLD: Set<String> = setOf(
        "şık", "şıklık", "şıktır", "şıktı", "şıkır", "şıkça", "şıkım", "şıksın", "şıklığı", "şıklığın", "şıklıkla",
        "sık", "sıkı", "sıkıntı", "sıkıntılı", "sıkıntısız", "sıkıcı", "sıkışık", "sıkışma", "sıkışmak",
        "sıkıca", "sıkılık", "sıkılmak", "sıkıldım", "sıkıldık", "sıklık", "sıklıkla", "sıkça", "sıkmak",
        "sıcak", "sıcaklık", "sıcacık", "sıcakça",
        "kısık", "kısıt", "kısıtlı", "kısıtlama", "kısım", "kısmı", "kısmen", "kısa", "kısaca", "kısaltma", "kısmet", "kıskanç",
        "baskı", "baskılı", "baskısız", "baskın", "bastık", "bastır",
        "askı", "askılı", "askılık", "askısız", "askıdan",
        "kasıt", "kasıtlı", "kasıtsız", "kasık", "kasılmak", "kasım",
        "salatalık", "salatalıklı", "salatalıklar",
        "fıstık", "fıstıklı", "yastık", "yastıklı", "mıstık", "lastik", "lastikli", "plastik",
        "gömlek", "gömlekli", "gömlekler", "gömleğim", "etek", "etekli", "etekler", "eteğim",
        "amblem", "amblemli", "ambalaj", "ambalajlı", "ambulans", "amaç", "amaçlı", "aman", "amca", "amcam", "amfi", "amorti", "amonyak",
        "tık", "tıka", "tıkla", "tıklama", "tıklayın", "pık", "pıhtı", "çık", "çıkış", "çıkmak", "çıktı", "yıkama", "yıkadım", "yıkanır",
        "kestik", "giydik", "aldık", "baktık", "yaptık", "çıktık", "taktık", "attık", "sattık", "seçtik", "beğendik", "kombinledik",
        "klasik", "şort", "şapka", "şal", "eşofman", "tişört", "kıyafet", "kıyafetler", "dolap", "dolabım", "kombin", "kombinim",
        "class", "classic", "classical", "classy", "classes", "classify", "classroom", "classmate",
        "cocktail", "cocktails", "peacock", "hancock", "hitchcock", "shuttlecock", "cockpit",
        "scunthorpe", "assassin", "assassins", "assassinate", "assistant", "assistants", "assist",
        "associate", "associated", "association", "assess", "assessment", "asset", "assets", "assign", "assignment",
        "pass", "passed", "passing", "passion", "passionate", "passive", "passport", "password", "compass", "bypass",
        "grass", "brass", "glass", "glasses", "sunglasses", "mass", "massive", "embassy", "harass", "harassment",
        "title", "titles", "subtitle", "entitled", "button", "buttons", "butter", "butterfly", "rebuttal",
        "shell", "shells", "hello", "document", "documentary", "analysis", "analyst", "analytics", "canal", "banal",
        "grape", "grapes", "drape", "draped", "shape", "shaped", "tape", "cape", "escape", "landscape", "scrape", "scrap",
        "dickens", "predict", "prediction", "verdict", "addict", "addiction", "indicate", "indicator", "dictionary", "benedict",
        "shirt", "shirts", "tshirt", "skirt", "skirts", "shorts", "short", "shoes", "swatch", "watch", "patch", "match", "catch", "batch",
        "shitake", "shiitake", "mishit", "pushit", "therapist", "therapists", "basement", "cassette", "casserole", "tassel", "tassels",
        "cumulative", "cucumber", "circumstance", "circumstances", "scuba", "succulent", "succumb"
    )

    private val SAFE_WORDS_FOLDED: Set<String> = setOf(
        "sikinti", "sikintili", "sikintisiz", "sikici", "sikisik", "siklik", "siklikla", "sikca",
        "sicak", "sicaklik", "sicacik", "kisik", "kisit", "kisitli", "kisim", "kismen", "kismet",
        "baski", "baskili", "baskisiz", "aski", "askili", "askilik", "kasit", "kasitli", "kasik",
        "salatalik", "fistik", "yastik", "lastik", "plastik", "gomlek", "etek",
        "amblem", "amblemli", "ambalaj", "ambulans", "amac", "aman", "amca", "amfi",
        "klasik", "tisort", "sort", "sapka", "esofman", "kiyafet", "kombin",
        "class", "classic", "classical", "classy", "cocktail", "peacock", "cockpit",
        "scunthorpe", "assassin", "assistant", "associate", "assess", "asset", "assign",
        "pass", "passion", "passport", "password", "compass", "grass", "brass", "glass", "glasses", "sunglasses",
        "title", "button", "butter", "butterfly", "shell", "hello", "document", "analysis", "analyst",
        "grape", "drape", "shape", "tape", "cape", "escape", "landscape", "scrap", "scrape",
        "dickens", "predict", "verdict", "addict", "indicate", "dictionary", "therapist", "tassel", "tassels",
        "cucumber", "circumstance", "shiitake", "shitake"
    )

    private val SEVERE_EXACT_TOKENS: Set<String> = setOf(
        "amk", "aq", "amq", "amck", "amcik", "amciga", "amcigi", "amcikin", "amcigin",
        "sik", "siki", "sike", "siker", "sikerim", "sikeyim", "siktir", "siktirgit", "siktirin", "siktiret",
        "sikis", "sikismek", "sikiser", "siktim", "siktin", "siktik", "sikiyim", "sikik", "sikko", "sikyim",
        "orospu", "orospucocugu", "orospular", "orosbu", "orospuluk",
        "pic", "pici", "picler", "piclik", "picin",
        "yarrak", "yarak", "yarragi", "yarragini", "yarra",
        "got", "gotu", "gotun", "gotune", "gotunu", "gotveren", "gotlek", "gotluk",
        "pezevenk", "kahpe", "kahpeler", "pust", "ibne", "ibneler", "ibnelik",
        "oc", "oec", "gavat", "tasak", "tassak", "tasakli", "dalyarak", "dallama", "dingil",
        "ananisikeyim", "ananisikim", "anani", "bacini", "sulaleni",
        "mal", "salak", "gerizekali", "aptal", "embesil", "angut", "serefsiz", "haysiyetsiz", "namussuz", "alcak",
        "kaltak", "surtuk", "fahise", "kevase", "yavsak", "yavsaklar", "kodugum", "kodumun", "mk", "mq",
        "porno", "porn", "seks", "sex", "nude", "nudes", "ciplakfoto", "memeni", "azdim", "azgin",
        "fuck", "fuk", "fck", "fack", "fucker", "fucking", "fucked", "fuckoff", "motherfucker", "mf", "wtf", "stfu",
        "shit", "shitty", "bullshit", "bitch", "bitches", "bitching", "bastard", "asshole", "arsehole", "dumbass", "jackass",
        "cunt", "cunts", "dick", "dicks", "dickhead", "cock", "cocks", "cocksucker", "pussy", "pussies",
        "whore", "slut", "sluts", "skank", "hoe", "prostitute", "blowjob", "handjob", "cumshot", "dildo", "hentai",
        "nigger", "nigga", "niggers", "faggot", "fag", "fags", "retard", "retarded", "kike", "chink", "spic", "tranny", "nazi", "hitler"
    )

    private val SEVERE_PREFIXES: List<String> = listOf(
        "siktir", "sikerim", "sikeyim", "sikis", "siktim", "siktin", "sikik", "sikko",
        "orospu", "orosbu", "yarrak", "yarrag", "pezevenk", "amcik", "amcig", "gotveren",
        "kahpe", "yavsak", "surtuk", "fahise", "kevase", "kaltak", "dalyarak", "serefsiz",
        "gerizekal", "motherfuck", "fuckin", "fucker", "fucked", "asshole", "arsehole",
        "bullshit", "cocksuck", "dickhead", "nigger", "faggot", "blowjob", "cumshot", "porno"
    )

    private val VIOLENCE_SELF_HARM_PHRASES: List<String> = listOf(
        "kendini oldur", "kendini as", "intihar et", "bileklerini kes", "canina kiy",
        "seni oldururum", "seni oldurecegim", "geber", "gebersin", "kafana sik", "bomba koy", "silahla vur",
        "kill yourself", "kys", "commit suicide", "hang yourself", "slit your wrists", "cut yourself",
        "i will kill you", "gonna kill you", "shoot you", "bomb the", "rape you", "tecavuz"
    )

    private val SPAM_PHISHING_PHRASES: List<String> = listOf(
        "deneme bonusu", "freespin", "free spin", "canli bahis", "kacak bahis", "bahis sitesi",
        "slot bonusu", "bedava bonus", "casino bonus", "yatirimsiz bonus", "kayip bonusu",
        "telegram yatirim", "whatsapp yatirim", "garanti kazanc", "gunluk kazanc", "kolay para kazan",
        "hesap cal", "hesabini ver", "sifreni gonder", "sifreni yaz", "kredi karti bilgini", "kart numaran",
        "dogrulama kodunu gonder", "otp kodunu gonder",
        "free nitro", "crypto giveaway", "double your btc", "send your password", "dm for sugar",
        "sugar daddy", "onlyfans leak", "click my bio link", "free robux", "free followers"
    )

    private val SHORTENED_SPAM_URL_REGEX = Regex(
        """(?:https?://)?(?:www\.)?(?:bit\.ly|tinyurl\.com|t\.co|goo\.gl|ow\.ly|cutt\.ly|shorturl\.at|rb\.gy|is\.gd|rebrand\.ly|tiny\.cc|clck\.ru|t\.me|wa\.me|discord\.gg)/[A-Za-z0-9_/?=&%-]*""",
        RegexOption.IGNORE_CASE
    )
    private val SHORTENED_SPAM_FALLBACK_REGEX = Regex(
        """(?:bit\.ly|tinyurl|t\.me/|wa\.me/|discord\.gg/)""",
        RegexOption.IGNORE_CASE
    )
    private val GENERAL_URL_REGEX = Regex("""(?:https?://|www\.)\S+""", RegexOption.IGNORE_CASE)
    private val SAFE_TR_PREFIX_REGEX = Regex("""^(?:şık|sık|kısık|baskı|askı|kasıt|salatalık|sıcak)""")
    private val NON_ALNUM_TRIM_REGEX = Regex("""^[^a-zA-ZçğıöşüÇĞİÖŞÜ0-9]+|[^a-zA-ZçğıöşüÇĞİÖŞÜ0-9]+$""")
    private val SPACED_SINGLE_LETTER_REGEX = Regex("""(?:^|\s)([a-z](?:\s+[a-z]){1,14})(?=\s|$)""")

    private fun mapHomoglyphs(input: String): String = buildString(input.length) {
        for (ch in input) {
            append(HOMOGLYPH_MAP[ch] ?: ch)
        }
    }

    private fun foldTurkishChars(input: String): String = buildString(input.length) {
        for (ch in input) {
            when (ch) {
                'ı', 'İ' -> append('i')
                'ş', 'Ş' -> append('s')
                'ğ', 'Ğ' -> append('g')
                'ç', 'Ç' -> append('c')
                'ö', 'Ö' -> append('o')
                'ü', 'Ü' -> append('u')
                '\u0307' -> Unit
                else -> append(ch.lowercaseChar())
            }
        }
    }

    private fun applyLeetspeak(input: String): String = buildString(input.length) {
        for (ch in input) {
            append(LEET_MAP[ch] ?: ch)
        }
    }

    private fun collapseRepeats(input: String, maxKeep: Int = 1): String {
        if (input.isEmpty()) return ""
        val sb = StringBuilder(input.length)
        var runChar = '\u0000'
        var runLen = 0
        for (ch in input) {
            if (ch == runChar) {
                runLen++
                if (runLen <= maxKeep) sb.append(ch)
            } else {
                runChar = ch
                runLen = 1
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun hasZalgoAttack(raw: String): Boolean {
        if (raw.isEmpty()) return false
        var consecutiveMarks = 0
        var totalMarks = 0
        var baseChars = 0
        for (ch in raw) {
            if (COMBINING_MARK_REGEX.matches(ch.toString())) {
                consecutiveMarks++
                totalMarks++
                if (consecutiveMarks >= 3) return true
            } else {
                consecutiveMarks = 0
                if (!ch.isWhitespace()) baseChars++
            }
        }
        return totalMarks >= 10 && baseChars > 0 && (totalMarks.toDouble() / baseChars.toDouble()) > 0.35
    }

    fun hasRepeatedCharFlood(raw: String): Boolean {
        val cleaned = INVISIBLE_CHARS_REGEX.replace(raw, "")
        if (cleaned.length < 12) return false
        var run = 1
        for (i in 1 until cleaned.length) {
            val ch = cleaned[i]
            if (!ch.isWhitespace() && ch.lowercaseChar() == cleaned[i - 1].lowercaseChar()) {
                run++
                if (run >= 12) return true
            } else {
                run = 1
            }
        }
        return false
    }

    fun normalizeForModeration(raw: String): String {
        val stripped = Normalizer.normalize(INVISIBLE_CHARS_REGEX.replace(raw, ""), Normalizer.Form.NFC)
        val homo = mapHomoglyphs(stripped)
        val noMarks = COMBINING_MARK_REGEX.replace(homo, "")
        val folded = foldTurkishChars(noMarks)
        val leet = applyLeetspeak(folded)
        return leet.replace(Regex("\\s+"), " ").trim()
    }

    private fun isSafePrefoldToken(rawToken: String): Boolean {
        val clean = NON_ALNUM_TRIM_REGEX.replace(rawToken, "").lowercase(TR_LOCALE)
        if (clean.isEmpty()) return false
        if (clean in SAFE_WORDS_PREFOLD) return true
        val folded = foldTurkishChars(clean)
        if (folded in SAFE_WORDS_FOLDED) return true
        if (SAFE_TR_PREFIX_REGEX.containsMatchIn(clean)) return true
        return false
    }

    private fun matchesBlockedToken(candidate: String): Boolean {
        if (candidate.length < 2) return false
        if (candidate in SAFE_WORDS_FOLDED) return false
        if (candidate in SEVERE_EXACT_TOKENS) return true
        val singleCollapsed = collapseRepeats(candidate, 1)
        val doubleCollapsed = collapseRepeats(candidate, 2)
        if (singleCollapsed in SAFE_WORDS_FOLDED || doubleCollapsed in SAFE_WORDS_FOLDED) return false
        if (singleCollapsed in SEVERE_EXACT_TOKENS || doubleCollapsed in SEVERE_EXACT_TOKENS) return true
        for (pref in SEVERE_PREFIXES) {
            if (candidate.startsWith(pref) || singleCollapsed.startsWith(pref) || doubleCollapsed.startsWith(pref)) {
                return true
            }
        }
        return false
    }

    fun isReservedUsername(raw: String): Boolean {
        val stripped = INVISIBLE_CHARS_REGEX.replace(raw, "")
        val norm = foldTurkishChars(mapHomoglyphs(stripped))
            .trimStart('@')
            .replace(Regex("[^a-z0-9_.]"), "")
        return norm.isNotEmpty() && norm in RESERVED_USERNAMES
    }

    private fun moderationMessage(category: String, lang: AppLanguage): String = when (category) {
        "reserved_username" -> localizedText(
            lang,
            "Bu kullanıcı adı sistem tarafından ayrılmıştır. Lütfen başka bir kullanıcı adı seç.",
            "This username is reserved. Please choose another username."
        )
        "zalgo" -> localizedText(
            lang,
            "Metinde aşırı özel veya bozuk karakterler var. Lütfen sadeleştirip tekrar dene.",
            "Your text contains excessive special combining characters. Please simplify it and try again."
        )
        "spam" -> localizedText(
            lang,
            "Bu metin spam veya şüpheli bağlantı içeriyor. Lütfen düzenleyip tekrar dene.",
            "This text looks like spam or contains a suspicious link. Please edit it and try again."
        )
        "violence" -> localizedText(
            lang,
            "Şiddet veya kendine zarar verme içeren ifadeler Topluluk Kuralları gereği engellenir.",
            "Content involving violence or self-harm is not allowed under Community Guidelines."
        )
        else -> localizedText(
            lang,
            "Bu metin Topluluk Kurallarına aykırı ifadeler içeriyor. Lütfen düzenleyip tekrar dene.",
            "This text violates Community Guidelines. Please edit it and try again."
        )
    }

    fun moderateText(
        raw: String,
        field: String = "text",
        allowStoreUrls: Boolean = false,
        lang: AppLanguage = AppLanguage.TR
    ): ModerationResult {
        if (raw.isBlank()) return ModerationResult(allowed = true)

        if (hasZalgoAttack(raw)) {
            return ModerationResult(false, "zalgo", moderationMessage("zalgo", lang))
        }
        if (hasRepeatedCharFlood(raw)) {
            return ModerationResult(false, "spam", moderationMessage("spam", lang))
        }

        val stripped = Normalizer.normalize(INVISIBLE_CHARS_REGEX.replace(raw, ""), Normalizer.Form.NFC)
        if (SHORTENED_SPAM_URL_REGEX.containsMatchIn(stripped)) {
            return ModerationResult(false, "spam", moderationMessage("spam", lang))
        }
        if (!allowStoreUrls && field != "product_url" && SHORTENED_SPAM_FALLBACK_REGEX.containsMatchIn(stripped)) {
            return ModerationResult(false, "spam", moderationMessage("spam", lang))
        }

        val homo = COMBINING_MARK_REGEX.replace(mapHomoglyphs(stripped), "")
        val rawTokens = homo.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val filteredTokens = ArrayList<String>(rawTokens.size)
        for (tok in rawTokens) {
            if (allowStoreUrls && GENERAL_URL_REGEX.containsMatchIn(tok)) continue
            if (isSafePrefoldToken(tok)) {
                filteredTokens.add(" ")
                continue
            }
            filteredTokens.add(tok)
        }

        val sanitizedPhrase = applyLeetspeak(foldTurkishChars(filteredTokens.joinToString(" ")))
            .replace(Regex("[^a-z0-9\\s._\\-*•|/\\\\]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        val plainSpacePhrase = sanitizedPhrase
            .replace(Regex("[._\\-*•|/\\\\]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val collapsedPhrase = collapseRepeats(plainSpacePhrase, 2)

        for (phrase in VIOLENCE_SELF_HARM_PHRASES) {
            if (plainSpacePhrase.contains(phrase) || collapsedPhrase.contains(phrase)) {
                return ModerationResult(false, "violence", moderationMessage("violence", lang))
            }
        }
        for (phrase in SPAM_PHISHING_PHRASES) {
            if (plainSpacePhrase.contains(phrase) || collapsedPhrase.contains(phrase)) {
                return ModerationResult(false, "spam", moderationMessage("spam", lang))
            }
        }

        for (rawTok in filteredTokens) {
            val trimmedTok = rawTok.trim()
            if (trimmedTok.isEmpty()) continue
            val foldedTok = applyLeetspeak(foldTurkishChars(trimmedTok))

            val squashed = foldedTok.replace(Regex("[^a-z]+"), "")
            if (squashed.isNotEmpty() && matchesBlockedToken(squashed)) {
                return ModerationResult(false, "profanity", moderationMessage("profanity", lang))
            }

            val subParts = foldedTok.split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
            for (part in subParts) {
                if (matchesBlockedToken(part)) {
                    return ModerationResult(false, "profanity", moderationMessage("profanity", lang))
                }
            }

            if (field == "username" && squashed.length >= 4 && squashed !in SAFE_WORDS_FOLDED) {
                val collapsedU = collapseRepeats(squashed, 1)
                for (stem in SEVERE_PREFIXES) {
                    if (stem.length >= 4 && (squashed.contains(stem) || collapsedU.contains(stem))) {
                        return ModerationResult(false, "profanity", moderationMessage("profanity", lang))
                    }
                }
            }
        }

        for (match in SPACED_SINGLE_LETTER_REGEX.findAll(plainSpacePhrase)) {
            val joined = match.groupValues[1].replace(Regex("\\s+"), "")
            if (joined.length >= 2 && matchesBlockedToken(joined)) {
                return ModerationResult(false, "profanity", moderationMessage("profanity", lang))
            }
        }

        return ModerationResult(allowed = true)
    }

    fun validateUsernameModeration(
        rawUsername: String,
        lang: AppLanguage = AppLanguage.TR
    ): ModerationResult {
        val trimmed = rawUsername.trim()
        if (trimmed.isEmpty()) return ModerationResult(allowed = true)
        if (isReservedUsername(trimmed)) {
            return ModerationResult(false, "reserved_username", moderationMessage("reserved_username", lang))
        }
        return moderateText(trimmed, field = "username", lang = lang)
    }

    fun assertTextAllowed(
        raw: String,
        field: String = "text",
        allowStoreUrls: Boolean = false,
        lang: AppLanguage = AppLanguage.TR
    ) {
        val res = moderateText(raw, field = field, allowStoreUrls = allowStoreUrls, lang = lang)
        if (!res.allowed) throw ContentModerationException(res.category, res.message)
    }

    fun assertUsernameAllowed(
        rawUsername: String,
        lang: AppLanguage = AppLanguage.TR
    ) {
        val res = validateUsernameModeration(rawUsername, lang = lang)
        if (!res.allowed) throw ContentModerationException(res.category, res.message)
    }
}
