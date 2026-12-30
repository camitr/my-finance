import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The one place the version is kept; scripts/release.sh changes it.
val versionFile = rootProject.file("version.properties")
val semanticVersion = Properties().apply { versionFile.inputStream().use(::load) }.getProperty("version").trim()
val versionParts = Regex("""(\d+)\.(\d{1,2})\.(\d{1,2})""").matchEntire(semanticVersion)?.destructured?.toList()?.map { it.toInt() }
    ?: error("version.properties needs a version like 1.4.0, with minor and patch below 100")

android {
    namespace = "io.github.camitr.myfinance"
    compileSdk = 37
    defaultConfig {
        applicationId = "io.github.camitr.myfinance"
        minSdk = 26
        targetSdk = 36
        // 1.4.2 becomes 10402, so a higher version always has a higher code.
        versionCode = versionParts[0] * 10000 + versionParts[1] * 100 + versionParts[2]
        versionName = semanticVersion
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
}

// Lets scripts/dev-phone.sh rebuild when only the version changes.
tasks.named("preBuild") { inputs.file(versionFile) }
