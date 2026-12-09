plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Firebase plugins are applied only when google-services.json is present (injected by CI / added locally).
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
    apply(plugin = "com.google.firebase.crashlytics")
}

val appIdValue = providers.gradleProperty("userAppId").get()
val keystorePath: String? = System.getenv("KEYSTORE_PATH")
// Maps key comes from env (CI secret) or -PMAPS_API_KEY / local.properties-less gradle property; never committed.
val mapsKey: String = System.getenv("MAPS_API_KEY") ?: providers.gradleProperty("MAPS_API_KEY").orElse("").get()
// T24: host of the shared links (the project's Hosting domain, e.g. my-project.web.app). Not a secret. Blank = sharing is hidden and no link opens the app.
val linkHost: String = (System.getenv("LINK_HOST") ?: providers.gradleProperty("LINK_HOST").orElse("").get()).trim().lowercase()
require(linkHost.isEmpty() || Regex("^[a-z0-9]([a-z0-9.-]{0,251}[a-z0-9])?$").matches(linkHost) && '.' in linkHost) {
    "LINK_HOST must be a bare domain name such as my-project.web.app (no https://, no path)."
}
// Batch 5: address behind «تواصل مع الدعم». Not a secret; blank hides the row (nothing is invented).
val supportEmail: String = (System.getenv("SUPPORT_EMAIL") ?: providers.gradleProperty("SUPPORT_EMAIL").orElse("").get()).trim()
require(supportEmail.isEmpty() || Regex("^[^\\s@\"]+@[^\\s@\"]+\\.[^\\s@\"]+$").matches(supportEmail)) {
    "SUPPORT_EMAIL must be an email address such as help@example.com (or empty)."
}

android {
    namespace = "app.jarrabt.user"
    compileSdk = 36

    defaultConfig {
        applicationId = appIdValue
        minSdk = 26
        targetSdk = 36
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1 // Play needs a higher code on every upload
        versionName = System.getenv("VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "0.1.0" // CI passes the git tag / chosen version
        manifestPlaceholders["MAPS_API_KEY"] = mapsKey
        // The manifest needs some host: `.invalid` can never be a real domain, so with no LINK_HOST no link opens the app.
        manifestPlaceholders["LINK_HOST"] = linkHost.ifEmpty { "links.invalid" }
        buildConfigField("String", "LINK_HOST", "\"$linkHost\"")
        buildConfigField("String", "SUPPORT_EMAIL", "\"$supportEmail\"")
    }

    buildFeatures { buildConfig = true }

    signingConfigs {
                getByName("debug") {
            if (keystorePath != null) {
                // Same key as release (one-release.jks): a single SHA fingerprint set for Firebase.
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            } else {
                // Fallback (forks / no secrets): fixed shared debug key, not for Firebase.
                storeFile = rootProject.file("gradle/debug.keystore")
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystorePath != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // T14: issues present when the baseline was taken are ignored; any new one fails `lintDebug` (and CI).
    // Regenerate with the "Bootstrap" workflow (refresh) (or `./gradlew :user-app:updateLintBaseline`) only after fixing what you can.
    lint {
        checkReleaseBuilds = false
        checkDependencies = true // also lint :shared:* (their issues are recorded in this app's baseline)
        abortOnError = true
        baseline = file("lint-baseline.xml")
    }

    // Firebase classes (e.g. FirebaseFunctionsException.Code) touch android.* stubs in static init; return defaults instead of throwing.
    testOptions { unitTests.isReturnDefaultValues = true }
}

kotlin { jvmToolchain(17) }

tasks.matching { it.name == "preBuild" }.configureEach {
    doFirst {
        require(!appIdValue.startsWith("CHANGE_ME")) {
            "Set userAppId in gradle.properties to your final Application ID before building."
        }
    }
}

dependencies {
    implementation(project(":shared:core"))
    implementation(project(":shared:auth"))
    implementation(project(":shared:data"))
    implementation(project(":shared:maps")) // location picker for place suggestions
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.media3.transformer) // T31: compress videos before upload
    implementation(libs.androidx.media3.effect)
    implementation(libs.androidx.media3.common)
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.play.services) // Task.await() for FCM token and topics
    implementation(libs.coil.compose)
    implementation(libs.coil.network)
    implementation(libs.play.services.maps)
    implementation(libs.play.services.location)
    implementation(libs.maps.compose)
    implementation(libs.maps.compose.utils)

    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    ksp(libs.hilt.compiler)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.storage)
    implementation(libs.firebase.functions)
    implementation(libs.firebase.messaging) // T25: push notifications
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play)
    implementation(libs.googleid)
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.crashlytics)
    implementation(libs.firebase.appcheck)
    implementation(libs.firebase.appcheck.playintegrity)
    debugImplementation(libs.firebase.appcheck.debug)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
