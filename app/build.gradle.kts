import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
}

// API keys live in the git-ignored local.properties (this repo is public). CI passes them as
// environment variables from GitHub Actions secrets instead.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun secret(name: String): String = System.getenv(name)?.takeIf { it.isNotBlank() } ?: localProps.getProperty(name, "")

// Release builds from GitHub Actions set GRITMARK_BUILD_NUMBER (the workflow run number), which
// drives versionCode/versionName (and enables the in-app updater). Every release is tagged
// v0.6.<build>, so a build from that tag (F-Droid) derives the same number from the tag;
// `-PgritmarkBuild=<n>` overrides both. Other local builds use 0.
fun buildNumberFromTag(): Int? = runCatching {
    val out = providers.exec {
        commandLine("git", "describe", "--tags", "--exact-match", "--match", "v0.6.*", "HEAD")
        workingDir = rootDir
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim()
    Regex("""^v0\.6\.(\d+)$""").find(out)?.groupValues?.get(1)?.toInt()
}.getOrNull()
val buildNumber = System.getenv("GRITMARK_BUILD_NUMBER")?.toIntOrNull()
    ?: (findProperty("gritmarkBuild") as String?)?.toIntOrNull()
    ?: buildNumberFromTag()
    ?: 0
val releaseKeystore = System.getenv("GRITMARK_KEYSTORE")?.let { file(it) }?.takeIf { it.exists() }

android {
    namespace = "dev.gritmark"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "dev.gritmark"
        minSdk = 28
        targetSdk = 37
        versionCode = 1000 + buildNumber
        versionName = if (buildNumber > 0) "0.6.$buildNumber" else "0.6.0-dev"
        buildConfigField("String", "USDA_API_KEY", "\"${secret("USDA_API_KEY")}\"")
        buildConfigField("int", "BUILD_NUMBER", "$buildNumber")
        // Where the in-app updater looks for new releases.
        buildConfigField("String", "UPDATE_REPO", "\"DanteArcese/gritmark\"")
    }

    // Two builds of the same app: "github" (GitHub Releases / Obtainium: self-updater, Google's
    // fused location and ML Kit barcodes) and "fdroid" (free software only: Android's GPS provider,
    // ZXing barcodes, no self-updater; F-Droid builds and signs it). A future Play build would be
    // a third flavour without the self-updater.
    flavorDimensions += "store"
    productFlavors {
        create("github") {
            dimension = "store"
            buildConfigField("boolean", "SELF_UPDATE", "true")
        }
        create("fdroid") {
            dimension = "store"
            buildConfigField("boolean", "SELF_UPDATE", "false")
        }
    }

    signingConfigs {
        if (releaseKeystore != null) create("release") {
            storeFile = releaseKeystore
            storePassword = System.getenv("GRITMARK_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("GRITMARK_KEY_ALIAS")
            keyPassword = System.getenv("GRITMARK_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // CI signs with the project key (GitHub secrets) so updates install over each other;
            // local release builds fall back to the debug key.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Exported Room schemas as debug-only assets so Robolectric migration tests can build old
    // versions (Robolectric reads the app variant's assets). Never in release builds.
    sourceSets.getByName("debug").assets.srcDir("$projectDir/schemas")
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }
}

room { schemaDirectory("$projectDir/schemas") }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.health.connect)
    implementation(libs.okhttp)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    "githubImplementation"(libs.mlkit.barcode)
    "githubImplementation"(libs.play.services.location)
    "fdroidImplementation"(libs.zxing.core)
    implementation(libs.osmdroid)
    implementation(libs.work.runtime)
    implementation(libs.androidx.lifecycle.process)

    testImplementation(libs.junit)
    "testFdroidImplementation"(libs.zxing.core)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.room.testing)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.junit)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.hilt.android.testing)
    kspTest(libs.hilt.compiler)
}
