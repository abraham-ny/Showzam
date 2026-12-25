plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

/** Environment variable if non-blank, otherwise the Gradle property; blank when unset. */
fun setting(name: String): String =
    (System.getenv(name)?.takeIf { it.isNotBlank() } ?: providers.gradleProperty(name).orNull ?: "").trim()

fun quoted(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val appName = setting("appName").ifEmpty { "Showzam" }
val version = setting("versionName").ifEmpty { "1.0.0" }
val code = version.substringBefore('-').split('.').map { it.toInt() }
    .let { (major, minor, patch) -> major * 10000 + minor * 100 + patch }

// Google's public sample IDs. Release builds use only developer-supplied IDs.
val testApp = "ca-app-pub-3940256099942544~3347511713"
val testBanner = "ca-app-pub-3940256099942544/6300978111"
val testInterstitial = "ca-app-pub-3940256099942544/1033173712"
val testNative = "ca-app-pub-3940256099942544/2247696110"
val keystore = setting("SIGNING_KEYSTORE_FILE")

android {
    namespace = "com.vitalsoft.showzam"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.vitalsoft.showzam"
        minSdk = 26
        targetSdk = 36
        versionCode = code
        versionName = version
        resValue("string", "app_name", appName)
        buildConfigField("String", "APP_NAME", quoted(appName))
        buildConfigField("String", "BACKEND_URL", quoted(setting("BACKEND_URL")))
        buildConfigField("String", "GITHUB_REPO", quoted(setting("GITHUB_REPOSITORY")))
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (keystore.isNotEmpty()) create("release") {
            storeFile = file(keystore)
            storePassword = setting("SIGNING_STORE_PASSWORD")
            keyAlias = setting("SIGNING_KEY_ALIAS")
            keyPassword = setting("SIGNING_KEY_PASSWORD")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            buildConfigField("String", "AD_BANNER_ID", quoted(testBanner))
            buildConfigField("String", "AD_INTERSTITIAL_ID", quoted(testInterstitial))
            buildConfigField("String", "AD_NATIVE_ID", quoted(testNative))
            manifestPlaceholders["adAppId"] = testApp
            buildConfigField("boolean", "ADS_CONFIGURED", "true")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
            val app = setting("ADMOB_APP_ID")
            val banner = setting("ADMOB_BANNER_ID")
            val inter = setting("ADMOB_INTERSTITIAL_ID")
            buildConfigField("String", "AD_BANNER_ID", quoted(banner))
            buildConfigField("String", "AD_INTERSTITIAL_ID", quoted(inter))
            val native = setting("ADMOB_NATIVE_ID")
            buildConfigField("String", "AD_NATIVE_ID", quoted(native))
            // The SDK requires some app ID in the manifest; it is never initialised when unconfigured.
            manifestPlaceholders["adAppId"] = app.ifEmpty { testApp }
            buildConfigField("boolean", "ADS_CONFIGURED", (app.isNotEmpty() && (banner + inter + native).isNotEmpty()).toString())
        }
    }

    buildFeatures { compose = true; buildConfig = true; resValues = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Legal texts are shipped from /legal so the app and repository cannot drift apart.
    sourceSets["main"].assets.srcDir("../legal")
    // Lint reports are uploaded by CI. Turn abortOnError on once the baseline is clean.
    lint { abortOnError = false }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core"))
    val composeBom = platform("androidx.compose:compose-bom:2025.06.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.navigation:navigation-compose:2.9.0")
    implementation("androidx.room:room-runtime:2.7.2")
    implementation("androidx.room:room-ktx:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")
    implementation("androidx.work:work-runtime-ktx:2.10.2")
    implementation("androidx.media3:media3-exoplayer:1.7.1")
    implementation("androidx.media3:media3-ui:1.7.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.android.gms:play-services-ads:24.4.0")
    implementation("com.google.android.ump:user-messaging-platform:3.2.0")

    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
