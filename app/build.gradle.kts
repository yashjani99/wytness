import java.util.Properties

plugins { alias(libs.plugins.android.application); alias(libs.plugins.kotlin.compose) }
android {
    namespace = "com.wytness.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { applicationId = "com.wytness.app"; minSdk = 26; targetSdk = 37; versionCode = 1; versionName = "0.1.0" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    // The release key lives outside the project. Without it, only the test version can be built.
    val keyDir = File(System.getProperty("user.home"), ".wytness-release")
    val keyFile = File(keyDir, "keystore.properties")
    if (keyFile.exists()) {
        val k = Properties().apply { keyFile.inputStream().use(::load) }
        signingConfigs { create("release") { storeFile = File(keyDir, "release.jks"); storePassword = k.getProperty("storePassword"); keyAlias = k.getProperty("keyAlias"); keyPassword = k.getProperty("storePassword") } }
        buildTypes { getByName("release") { signingConfig = signingConfigs.getByName("release") } }
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources.excludes += listOf("META-INF/versions/**", "org/bouncycastle/pqc/crypto/picnic/**", "META-INF/*.md") }
}
dependencies {
    implementation(project(":seal")); implementation(project(":timestamp"))
    implementation(libs.core.ktx); implementation(libs.coroutines.android)
    implementation(libs.camera.core); implementation(libs.camera.camera2); implementation(libs.camera.lifecycle)
    implementation(platform(libs.compose.bom)); implementation(libs.compose.ui); implementation(libs.compose.foundation); implementation(libs.compose.material3)
    implementation(libs.activity.compose); implementation(libs.lifecycle.service); implementation(libs.work.runtime); implementation(libs.play.auth)
    testImplementation(libs.junit)
}
