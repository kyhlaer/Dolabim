# ==============================================================================
# Dolabim (com.dresskit.wardrobe) R8 / ProGuard Rules
# Ensures safe shrinking/obfuscation when release isMinifyEnabled = true
# ==============================================================================

# Preserve annotations, generics, inner classes, and Kotlin metadata
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions,RuntimeVisibleAnnotations,AnnotationDefault
-keep class kotlin.Metadata { *; }
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Application data & JSON models
-keep class com.dresskit.wardrobe.model.** { *; }

# Kotlin Serialization (future-proofed if kotlinx.serialization serializers are generated)
-keepclassmembers class kotlinx.serialization.** { *; }
-keep,includedescriptorclasses class com.dresskit.wardrobe.**$$serializer { *; }
-keepclassmembers class com.dresskit.wardrobe.** {
    *** Companion;
}
-keepclasseswithmembers class com.dresskit.wardrobe.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Analytics, Firebase/Firestore REST clients, Auth, Moderation & Update services
-keep class com.dresskit.wardrobe.data.AnalyticsService { *; }
-keep class com.dresskit.wardrobe.data.AnalyticsService$** { *; }
-keep class com.dresskit.wardrobe.data.AppUpdateManager { *; }
-keep class com.dresskit.wardrobe.data.AppUpdateInfo { *; }
-keep class com.dresskit.wardrobe.data.StoreUpdateNotice { *; }
-keep class com.dresskit.wardrobe.data.UpdateDownloadState { *; }
-keep class com.dresskit.wardrobe.data.UpdateDownloadState$** { *; }
-keep class com.dresskit.wardrobe.data.SafetyAndModerationService { *; }
-keep class com.dresskit.wardrobe.data.SafetyAndModerationService$** { *; }
-keep class com.dresskit.wardrobe.data.BanStatusRecord { *; }
-keep class com.dresskit.wardrobe.data.UserQuotaRecord { *; }
-keep class com.dresskit.wardrobe.data.UgcReportRecord { *; }
-keep class com.dresskit.wardrobe.data.ReportReason { *; }
-keep class com.dresskit.wardrobe.data.AiOutputReportReason { *; }
-keep class com.dresskit.wardrobe.data.MediaModerationClient { *; }
-keep class com.dresskit.wardrobe.data.MediaModerationClient$** { *; }
-keep class com.dresskit.wardrobe.data.RemoteConfigManager { *; }
-keep class com.dresskit.wardrobe.data.RemoteFeatureConfig { *; }
-keep class com.dresskit.wardrobe.data.AccountAuthService { *; }
-keep class com.dresskit.wardrobe.data.OAuthAuthService { *; }
-keep class com.dresskit.wardrobe.data.SocialProfileService { *; }
-keep class com.dresskit.wardrobe.data.SocialFeedService { *; }
-keep class com.dresskit.wardrobe.data.DirectMessageService { *; }
-keep class com.dresskit.wardrobe.data.BorrowRequestService { *; }
-keep class com.dresskit.wardrobe.data.BackupManager { *; }
-keep class com.dresskit.wardrobe.data.BackupPreviewInfo { *; }
-keep class com.dresskit.wardrobe.data.AiStudioService { *; }
-keep class com.dresskit.wardrobe.data.AiStudioService$** { *; }
-keep class com.dresskit.wardrobe.data.PriceTrackerService { *; }
-keep class com.dresskit.wardrobe.data.HiddenWebViewProductFetcher { *; }
-keep class com.dresskit.wardrobe.data.StudioCutoutProcessor { *; }

# Android Components (WorkManager Workers, JobService, BroadcastReceiver)
-keep class com.dresskit.wardrobe.data.PriceCheckJobService { *; }
-keep class com.dresskit.wardrobe.data.BackgroundSyncBootReceiver { *; }
-keep class com.dresskit.wardrobe.data.WishlistPriceCheckWorker { *; }
-keep class com.dresskit.wardrobe.data.SocialNotificationWorker { *; }
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.work.Worker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.work.CoroutineWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# ONNX Runtime native JNI bindings (required for on-device U2-NetP cutout & body segmentation)
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# WebView & JavaScript bridges
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class * extends android.webkit.WebViewClient { *; }
-keepclassmembers class * extends android.webkit.WebChromeClient { *; }

# JSON / OkHttp / Coil / Networking
-keep class org.json.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**
