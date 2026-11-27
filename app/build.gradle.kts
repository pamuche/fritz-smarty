import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
// local.properties first, then environment (used by CI).
fun prop(key: String): String? = localProps.getProperty(key) ?: System.getenv(key)

// CI passes VERSION_NAME from the git tag (v1.2.3 -> 1.2.3); versionCode = 1_02_03 -> 10203.
val appVersionName = prop("VERSION_NAME") ?: "1.0.0"
val appVersionCode = appVersionName.split("-")[0].split(".").map { it.toInt() }
    .let { (it + listOf(0, 0, 0)).take(3) }.let { (a, b, c) -> a * 10000 + b * 100 + c }

android {
    namespace = "de.smarty.fritz"
    compileSdk = 35

    defaultConfig {
        applicationId = "de.smarty.fritz"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        // Dev-only prefill (from untracked local.properties); the app stores real creds encrypted.
        buildConfigField("String", "DEV_HOST", "\"${localProps.getProperty("FRITZ_HOST", "fritz.box")}\"")
        buildConfigField("String", "DEV_USER", "\"${localProps.getProperty("FRITZ_USER", "")}\"")
        buildConfigField("String", "DEV_PASS", "\"${localProps.getProperty("FRITZ_PASS", "")}\"")
    }

    signingConfigs {
        // Keystore + passwords live in the untracked local.properties or env vars (see README).
        prop("RELEASE_STORE_FILE")?.let { path ->
            create("release") {
                storeFile = file(path)
                storePassword = prop("RELEASE_STORE_PASSWORD")
                keyAlias = prop("RELEASE_KEY_ALIAS")
                keyPassword = prop("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
            buildConfigField("String", "DEV_USER", "\"\"")
            buildConfigField("String", "DEV_PASS", "\"\"")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // real org.json for JVM unit tests (Android stubs throw)
}
