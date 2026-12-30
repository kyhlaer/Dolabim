package com.dresskit.wardrobe.data

import java.util.Locale

data class WhatsNewHighlight(
    val iconKey: String,
    val titleTr: String,
    val descTr: String,
    val titleEn: String,
    val descEn: String
)

/**
 * Single source of truth for the "Yeni Sürümde Neler Var?" / "What's New" modal on Android,
 * kept strictly 1:1 with Web/PWA (`docs/js/constants.js` + `docs/js/icons.js`).
 */
object WhatsNewCatalog {

    const val ACTIVE_VERSION: String = "1.43.310"
    const val ACTIVE_VERSION_TAG: String = "v$ACTIVE_VERSION"
    const val DEFAULT_ICON_KEY: String = "sparkles"

    val ALLOWED_ICON_KEYS: Set<String> = linkedSetOf(
        "shield",
        "sparkles",
        "wardrobe",
        "layout",
        "chat",
        "social",
        "camera",
        "palette",
        "bell",
        "lock",
        "rocket",
        "check"
    )

    val CURRENT_HIGHLIGHTS: List<WhatsNewHighlight> = listOf(
        WhatsNewHighlight(
            iconKey = "shield",
            titleTr = "Güvenli Topluluk & Akıllı İçerik Koruması",
            descTr = "Sosyal akış, yorumlar ve mesajlarda otomatik metin, görsel ve video güvenliği ile tek tıkla şikayet etme özelliği eklendi.",
            titleEn = "Safer Community & Smart Content Protection",
            descEn = "Added automatic text, photo, and video safety checks across the social feed, comments, and messages, along with one-tap reporting."
        ),
        WhatsNewHighlight(
            iconKey = "lock",
            titleTr = "Gizlilik & Hesap Kontrolü",
            descTr = "Paylaşılan fotoğraflardan konum (EXIF) bilgileri otomatik temizleniyor; Ayarlar'a gizlilik rehberi ve kalıcı hesap silme eklendi.",
            titleEn = "Privacy & Account Control",
            descEn = "Location data (EXIF) is now automatically stripped from shared photos, and Settings includes a privacy guide and permanent account deletion."
        ),
        WhatsNewHighlight(
            iconKey = "layout",
            titleTr = "Tablet & PC İçin Yeni Kıyafet Detay Ekranı",
            descTr = "Geniş ekranlarda kıyafet detayları artık arka planı yarı saydam, tam ortalı ve dengeli iki sütunlu modern pencerede açılıyor.",
            titleEn = "New Clothing Detail View for Tablets & PC",
            descEn = "On wide screens, clothing details now open in a centered, balanced two-column floating modal with a soft translucent backdrop."
        ),
        WhatsNewHighlight(
            iconKey = "sparkles",
            titleTr = "Daha Akıcı ve Sorunsuz Deneyim",
            descTr = "Çoklu fotoğraf geçişleri, klavye kısayolları ve genel kararlılık iyileştirmeleri yapıldı.",
            titleEn = "Smoother, More Reliable Experience",
            descEn = "Improved multi-photo transitions, keyboard shortcuts, and overall stability across the app."
        )
    )

    val defaultBulletsTr: List<String>
        get() = CURRENT_HIGHLIGHTS.map { "${it.titleTr}: ${it.descTr}" }

    val defaultBulletsEn: List<String>
        get() = CURRENT_HIGHLIGHTS.map { "${it.titleEn}: ${it.descEn}" }

    /**
     * Resolves any raw icon key against the closed 12-icon catalog.
     * Unknown, misspelled, or blank keys ALWAYS fall back to [DEFAULT_ICON_KEY] ("sparkles").
     */
    fun resolveIconKey(rawKey: String?): String {
        val normalized = rawKey?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return if (normalized in ALLOWED_ICON_KEYS) normalized else DEFAULT_ICON_KEY
    }

    /**
     * Maps a plain-text release bullet (e.g., from a GitHub Release preview) to a valid
     * closed-catalog icon key so remote update previews never render an empty or off-catalog icon.
     */
    fun inferIconKeyFromBullet(rawBullet: String, fallbackIndex: Int = 0): String {
        val lower = rawBullet.lowercase(Locale.ROOT)
        return when {
            lower.contains("güvenli") || lower.contains("koruma") || lower.contains("şikayet") ||
                lower.contains("moderasyon") || lower.contains("safety") || lower.contains("report") ||
                lower.contains("protection") -> "shield"
            lower.contains("gizlilik") || lower.contains("exif") || lower.contains("hesap") ||
                lower.contains("şifre") || lower.contains("privacy") || lower.contains("account") -> "lock"
            lower.contains("tablet") || lower.contains("masaüstü") || lower.contains("ekran") ||
                lower.contains("pencere") || lower.contains("layout") || lower.contains("column") ||
                lower.contains("desktop") || lower.contains("detail") -> "layout"
            lower.contains("mesaj") || lower.contains("sohbet") || lower.contains("dm") ||
                lower.contains("chat") || lower.contains("message") -> "chat"
            lower.contains("sosyal") || lower.contains("topluluk") || lower.contains("takip") ||
                lower.contains("social") || lower.contains("community") -> "social"
            lower.contains("fotoğraf") || lower.contains("kamera") || lower.contains("video") ||
                lower.contains("photo") || lower.contains("camera") -> "camera"
            lower.contains("renk") || lower.contains("tema") || lower.contains("palet") ||
                lower.contains("color") || lower.contains("theme") -> "palette"
            lower.contains("bildirim") || lower.contains("uyarı") || lower.contains("notification") -> "bell"
            lower.contains("dolap") || lower.contains("kıyafet") || lower.contains("kombin") ||
                lower.contains("wardrobe") || lower.contains("outfit") -> "wardrobe"
            lower.contains("hız") || lower.contains("performans") || lower.contains("launch") ||
                lower.contains("faster") -> "rocket"
            else -> {
                val cycle = listOf("shield", "lock", "layout", "sparkles")
                resolveIconKey(cycle.getOrNull(fallbackIndex % cycle.size))
            }
        }
    }
}
