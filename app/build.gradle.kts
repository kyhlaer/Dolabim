import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProperties = Properties().apply {
    val lpFile = rootProject.file("local.properties")
    if (lpFile.isFile) {
        lpFile.inputStream().use { load(it) }
    }
}

fun resolvePlayUploadProperty(key: String): String? =
    System.getenv(key)?.trim()?.takeIf { it.isNotEmpty() }
        ?: localProperties.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }

val playUploadStoreFilePath = resolvePlayUploadProperty("PLAY_UPLOAD_STORE_FILE")
val playUploadStorePassword = resolvePlayUploadProperty("PLAY_UPLOAD_STORE_PASSWORD")
val playUploadKeyAlias = resolvePlayUploadProperty("PLAY_UPLOAD_KEY_ALIAS")
val playUploadKeyPassword = resolvePlayUploadProperty("PLAY_UPLOAD_KEY_PASSWORD")

android {
    namespace = "com.dresskit.wardrobe"
    compileSdk = 36
    buildToolsVersion = "36.1.0"

    sourceSets.getByName("main").assets.srcDir("../docs/data")

    defaultConfig {
        applicationId = "com.dresskit.wardrobe"
        minSdk = 26
        targetSdk = 36
        versionCode = 59
        versionName = "1.43.312"

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        if (file("dolabim-keystore.jks").exists()) {
            create("dolabimKey") {
                storeFile = file("dolabim-keystore.jks")
                storePassword = System.getenv("DOLABIM_STORE_PASSWORD") ?: "android"
                keyAlias = System.getenv("DOLABIM_KEY_ALIAS") ?: "androiddebugkey"
                keyPassword = System.getenv("DOLABIM_KEY_PASSWORD") ?: "android"
            }
        }
        create("playRelease") {
            if (!playUploadStoreFilePath.isNullOrBlank()) {
                storeFile = file(playUploadStoreFilePath)
            }
            storePassword = playUploadStorePassword
            keyAlias = playUploadKeyAlias
            keyPassword = playUploadKeyPassword
        }
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("github") {
            dimension = "distribution"
            buildConfigField("boolean", "ENABLE_SELF_UPDATER", "true")
            buildConfigField("String", "DISTRIBUTION_CHANNEL", "\"github\"")
            signingConfigs.findByName("dolabimKey")?.let { signingConfig = it }
        }
        create("play") {
            dimension = "distribution"
            buildConfigField("boolean", "ENABLE_SELF_UPDATER", "false")
            buildConfigField("String", "DISTRIBUTION_CHANNEL", "\"play\"")
            signingConfig = signingConfigs.getByName("playRelease")
        }
    }

    buildTypes {
        debug {
            signingConfigs.findByName("dolabimKey")?.let { signingConfig = it }
        }
        release {
            isMinifyEnabled = false
            ndk {
                debugSymbolLevel = "SYMBOL_TABLE"
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        noCompress += "onnx"
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

androidComponents {
    onVariants(selector().withFlavor("distribution" to "github")) { variant ->
        // Compress JNI .so libraries (DEFLATED) in universal GitHub APK (~56 MB vs ~113 MB STORED),
        // while preserving play flavor AAB uncompressed 16 KB page alignment (useLegacyPackaging = false).
        variant.packaging.jniLibs.useLegacyPackaging.set(true)
    }
}

gradle.taskGraph.whenReady {
    val requiresPlayReleaseSigning = allTasks.any { task ->
        task.project == project &&
            task.name.contains("PlayRelease", ignoreCase = true) &&
            !task.name.contains("UnitTest", ignoreCase = true)
    }
    if (requiresPlayReleaseSigning) {
        val missing = listOf(
            "PLAY_UPLOAD_STORE_FILE" to playUploadStoreFilePath,
            "PLAY_UPLOAD_STORE_PASSWORD" to playUploadStorePassword,
            "PLAY_UPLOAD_KEY_ALIAS" to playUploadKeyAlias,
            "PLAY_UPLOAD_KEY_PASSWORD" to playUploadKeyPassword
        ).filter { it.second.isNullOrBlank() }.map { it.first }
        if (missing.isNotEmpty()) {
            throw GradleException(
                "Play release signing requires ${missing.joinToString(", ")} in local.properties " +
                    "or environment variables. Refusing to fall back to debug signing."
            )
        }
        val keystoreFile = file(playUploadStoreFilePath!!)
        if (!keystoreFile.isFile) {
            throw GradleException(
                "Play release keystore file not found at PLAY_UPLOAD_STORE_FILE='$playUploadStoreFilePath'. " +
                    "Refusing to fall back to debug signing."
            )
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)

    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.browser:browser:1.8.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.foundation:foundation")

    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.31.1")

    testImplementation("junit:junit:4.13.2")
}
