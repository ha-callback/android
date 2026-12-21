plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

import java.util.Properties

// Firebase config: push (FCM), crash reports (Crashlytics), Analytics (active
// users, crash-free stats) and Remote Config (relay_outage). The
// repo has a placeholder google-services.json; put your own from the Firebase
// console over it (see README). With the placeholder the app builds and signs
// in, but can't receive calls, and the rest stays off.
val firebaseConfig = file("google-services.json")
val hasFirebase = firebaseConfig.exists() && !firebaseConfig.readText().contains("YOUR_API_KEY")
if (firebaseConfig.exists()) {
    apply(plugin = libs.plugins.google.services.get().pluginId)
    apply(plugin = libs.plugins.firebase.crashlytics.get().pluginId)
}

// Callback's application id is com.sushant.ha_callback. For your own build,
// put yours in local.properties (not committed), e.g.
// applicationId=com.yourname.callback. It must match google-services.json.
val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.reader()?.use(::load)
}

android {
    namespace = "com.example.hacallback"
    compileSdk = 36

    defaultConfig {
        // Must match the package name registered in Firebase.
        applicationId = localProperties.getProperty("applicationId") ?: "com.sushant.ha_callback"
        minSdk = 28 // Android 9; lock-screen call UI needs 27+
        targetSdk = 36
        // CI sets VERSION_CODE (.github/workflows/release.yml): every upload
        // to Google Play needs a higher one.
        versionCode = System.getenv("VERSION_CODE")?.toInt() ?: 1
        versionName = "1.1.0"
        // Home Assistant tells the app which push relay to use (or none, when
        // it has its own Firebase key). This is only a fallback for when it
        // doesn't say: empty = none.
        buildConfigField("String", "RELAY_URL", "\"\"")
        // Crash reports and analytics only with a real Firebase config.
        manifestPlaceholders["firebaseEnabled"] = hasFirebase.toString()
        buildConfigField("boolean", "FIREBASE", hasFirebase.toString())
    }

    // Release signing with the Google Play upload key, from the environment
    // (CI writes the keystore from a secret; see .github/workflows/release.yml).
    // Without these, release builds come out unsigned; sign them in Android
    // Studio with Build > Generate Signed App Bundle instead.
    val uploadKeystore = System.getenv("UPLOAD_KEYSTORE_FILE")
    signingConfigs {
        if (uploadKeystore != null) {
            create("upload") {
                storeFile = file(uploadKeystore)
                storePassword = System.getenv("UPLOAD_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("UPLOAD_KEY_ALIAS")
                keyPassword = System.getenv("UPLOAD_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            if (uploadKeystore != null) signingConfig = signingConfigs.getByName("upload")
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Upload the R8 mapping so Crashlytics can read stack traces.
            if (firebaseConfig.exists()) {
                configure<com.google.firebase.crashlytics.buildtools.gradle.CrashlyticsExtension> {
                    mappingFileUploadEnabled = hasFirebase
                }
            }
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
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.telecom)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.androidx.browser)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.okhttp)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.crashlytics)
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.config)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
