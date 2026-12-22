plugins {
    id("com.android.application") version "8.10.1"
    id("org.jetbrains.kotlin.android") version "2.2.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21"
}
android {
    namespace = "weather.sky"
    compileSdk = 35
    defaultConfig {
        val relay = providers.environmentVariable("WEATHER_RELAY_URL").orNull.orEmpty()
        require(relay.matches(Regex("[a-zA-Z0-9:/._-]*"))) { "Invalid WEATHER_RELAY_URL" }
        buildConfigField("String", "DEFAULT_RELAY", "\"${relay}\"")
        applicationId = "weather.sky"
        minSdk = 26
        targetSdk = 35
        versionCode = 38
        versionName = "1.12.4"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    buildTypes.getByName("release") {
        isMinifyEnabled = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "release.pro")
        isDebuggable = false
        // Actions signs the unsigned output once with the existing release certificate.
        if (!providers.gradleProperty("unsignedForRelease").isPresent) {
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    testOptions.unitTests.all { it.systemProperty("user.language", "zh") }
    testBuildType = "release"
    sourceSets["test"].java.srcDir("../../../tests/android")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
}
dependencies {
    implementation("androidx.profileinstaller:profileinstaller:1.4.0")
    implementation("com.google.protobuf:protobuf-javalite:4.33.5")
    implementation("org.shredzone.commons:commons-suncalc:3.11")
    implementation("androidx.collection:collection:1.4.4")
    testImplementation("org.json:json:20240303")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.2.21")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.window:window:1.3.0")
    testImplementation("junit:junit:4.13.2")
}
