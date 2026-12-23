plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Identity is opt-in at build time. No issuer/client credential or production
// registration is inferred. Normal CI builds leave the callback disabled.
val identityEnabledFlag = providers.gradleProperty("calendarNativeIdentityEnabled").orElse("false").get()
require(identityEnabledFlag == "true" || identityEnabledFlag == "false") {
    "calendarNativeIdentityEnabled must be true or false"
}
val nativeIdentityEnabled = identityEnabledFlag == "true"
val nativeIdentityClientId = providers.gradleProperty("calendarNativeIdentityClientId").orElse("").get()
require(if (nativeIdentityEnabled) nativeIdentityClientId.matches(Regex("[A-Za-z0-9_-]{8,128}"))
    else nativeIdentityClientId.isEmpty()) {
    "Provide only an explicitly registered public client ID for an enabled identity build"
}

android {
    namespace = "com.grapsee.calendar"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.grapsee.calendar"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("boolean", "CALENDAR_NATIVE_IDENTITY_ENABLED", identityEnabledFlag)
        buildConfigField("String", "CALENDAR_NATIVE_IDENTITY_CLIENT_ID", "\"$nativeIdentityClientId\"")
        manifestPlaceholders["calendarNativeIdentityEnabled"] = identityEnabledFlag
        // Satisfy the library merger placeholder; its generic filter is replaced
        // completely in the app manifest. This scheme is never an app callback.
        manifestPlaceholders["appAuthRedirectScheme"] = "com.grapsee.calendar.identity.disabled"
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.material3:material3")
    implementation("net.openid:appauth:0.11.1")
    implementation("com.nimbusds:nimbus-jose-jwt:10.11.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
