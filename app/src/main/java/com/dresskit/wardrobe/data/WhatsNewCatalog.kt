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

    const val ACTIVE_VERSION: String = "1.43.312"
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
            iconKey = "camera",
            titleTr = "Daha Hızlı & Güvenli Fotoğraf Seçici",
            descTr = "Kıyafet, profil ve gönderi fotoğrafları artık tüm galeri iznine gerek kalmadan sistem Fotoğraf Seçici ile daha hızlı ve güvenli seçilir.",
            titleEn = "Faster & Safer System Photo Picker",
            descEn = "Clothing, profile, and post photos are now selected faster and more safely through the system Photo Picker without requiring broad gallery access."
        ),
        WhatsNewHighlight(
            iconKey = "social",
            titleTr = "Yenilenen Sosyal Menüler & Şikayet Ekranı",
            descTr = "Sosyal akış, yorumlar, mesajlar ve yapay zeka sonuçlarındaki menüler ile şikayet ekranı Web ve mobilde birebir aynı, ferah tasarımla yenilendi.",
            titleEn = "Refreshed Social Menus & Report Screen",
            descEn = "Menus and report screens across the social feed, comments, messages, and AI previews now share an identical, clean, and spacious design on Web and mobile."
        ),
        WhatsNewHighlight(
            iconKey = "layout",
            titleTr = "Tablet & PC İçin Geniş Ekran Deneyimi",
            descTr = "Geniş ekranlarda kıyafet detayları yumuşak yarı saydam arka planlı, tam ortalı ve dengeli iki sütunlu pencerede açılır; Android 16 uyumu eklendi.",
            titleEn = "Wide-Screen Experience for Tablets & PC",
            descEn = "On wide screens, clothing details open in a centered, balanced two-column floating window with a soft translucent backdrop, now ready for Android 16."
        ),
        WhatsNewHighlight(
            iconKey = "shield",
            titleTr = "Güncellenen Güvenlik & Gizlilik Standartları",
            descTr = "Otomatik içerik güvenliği, fotoğraf konum (EXIF) temizliği, kalıcı hesap silme kontrolü ve güncellenen gizlilik standartlarıyla daha güvenli deneyim.",
            titleEn = "Updated Security & Privacy Standards",
            descEn = "A safer experience with automatic content protection, photo location (EXIF) stripping, permanent account deletion controls, and updated privacy standards."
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
                val cycle = listOf("camera", "social", "layout", "shield")
                resolveIconKey(cycle.getOrNull(fallbackIndex % cycle.size))
            }
        }
    }
}
