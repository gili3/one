plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.jarrabt.core"
    compileSdk = 36
    defaultConfig { minSdk = 24 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    api(platform(libs.compose.bom))
    api(libs.compose.ui)
    api(libs.compose.material3)
    api(libs.compose.ui.tooling.preview)
    api(libs.compose.material.icons)
    api(libs.compose.animation)
    implementation(libs.compose.ui.text.google.fonts)
    api(libs.lottie.compose)
    api(libs.shimmer)
    implementation(libs.coil.compose) // InlineVideo poster image
    api(libs.androidx.splashscreen)
    testImplementation(libs.junit)
}
