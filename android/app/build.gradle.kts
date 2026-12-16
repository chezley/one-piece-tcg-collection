plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.serialization)
}

// Single version for iOS, Android and web: read from the repo-root VERSION
// file (see tools/version.py). versionCode = major*10000 + minor*100 + patch.
val appVersion: String = rootProject.file("../VERSION").readText().trim()
val appVersionCode: Int = appVersion.split(".").map(String::toInt).let { (major, minor, patch) ->
    major * 10000 + minor * 100 + patch
}

// Google Play builds (.github/workflows/play-internal.yml) set
// ANDROID_VERSION_CODE: Play needs a new, higher versionCode for every upload,
// also when testing moves on without a version bump (e.g. a data refresh).
// CI uses 1_000_000 + the commit count of testing, which only grows and stays
// above any versionCode the formula above can produce (99.99.99 = 999999).
val playVersionCode: Int? = System.getenv("ANDROID_VERSION_CODE")?.takeIf(String::isNotBlank)?.toInt()

// Release signing with the Play upload key, from environment variables (CI
// secrets; see android/README.md → Google Play). Never commit the keystore.
val uploadKeystore: String? = System.getenv("ANDROID_KEYSTORE_PATH")?.takeIf(String::isNotBlank)

android {
    namespace = "com.chezley.onepiecetcg"
    compileSdk = 36

    defaultConfig {
        // The Play Console app is com.logposedeck.android (fixed for good once uploaded).
        // The Kotlin packages / namespace stay com.chezley.onepiecetcg; they are independent.
        applicationId = "com.logposedeck.android"
        minSdk = 26
        targetSdk = 36
        versionCode = playVersionCode ?: appVersionCode
        versionName = appVersion

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (uploadKeystore != null) {
            create("upload") {
                storeFile = file(uploadKeystore)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // Unsigned without the upload key (local builds); Play only takes signed bundles.
            signingConfig = signingConfigs.findByName("upload")
            isMinifyEnabled = false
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

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            all {
                // Robolectric downloads the Android framework jar (android-all) at test
                // time; fetch it from Google's Maven Central mirror, which doesn't
                // rate-limit large files the way Maven Central does (see settings.gradle.kts).
                it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
                it.systemProperty("robolectric.dependency.repo.id", "google-maven-central-mirror")
            }
        }
    }
}

// AGP 9 compiles Kotlin itself (built-in Kotlin, no kotlin-android plugin).
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coil.compose)
    // Collection → Scan (ui/screens/ScanScreen.kt): camera preview and on-device text recognition.
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.text.recognition)
    // Friend QR codes (ui/decks/FriendQr.kt): reading them (ML Kit, on-device) and drawing yours (ZXing).
    implementation(libs.mlkit.barcode.scanning)
    implementation(libs.zxing.core)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)

    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}

// The card catalog, play rates, prices, buy links, price history, tournaments
// and spoilers are the iOS app's bundled data (same files the website syncs in
// web/scripts/sync-data.mjs): copy them into the APK's assets at build time so
// all three platforms always ship identical data. The app downloads newer
// copies from logposedeck.com at runtime (RemoteData.kt).
abstract class SyncCatalogAssets : DefaultTask() {
    @get:InputDirectory abstract val catalogDir: DirectoryProperty
    @get:InputFiles abstract val dataFiles: ConfigurableFileCollection
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun sync() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        val catalogOut = File(out, "catalog").apply { mkdirs() }
        catalogDir.get().asFile.listFiles { f -> f.extension == "json" }!!.forEach {
            it.copyTo(File(catalogOut, it.name), overwrite = true)
        }
        dataFiles.files.forEach { it.copyTo(File(out, it.name), overwrite = true) }
    }
}

val syncCatalogAssets = tasks.register<SyncCatalogAssets>("syncCatalogAssets") {
    val appData = rootProject.layout.projectDirectory.dir("../OnePieceTCG/OnePieceTCG")
    catalogDir.set(appData.dir("CatalogData"))
    dataFiles.from(
        appData.file("PlayRates/playrates.json"),
        appData.file("Prices/prices.json"),
        appData.file("Prices/links.json"),
        appData.file("Prices/price-history.json"),
        appData.file("Tournaments/tournaments.json"),
        appData.file("Spoilers/spoilers.json"),
        appData.file("Rotation/blocks.json"),
    )
    outputDir.set(layout.buildDirectory.dir("generated/catalogAssets"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(syncCatalogAssets, SyncCatalogAssets::outputDir)
    }
}
