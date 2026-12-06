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

val appIdValue = providers.gradleProperty("adminAppId").get()
val keystorePath: String? = System.getenv("KEYSTORE_PATH")
// Maps key comes from env (CI secret) or -PMAPS_API_KEY; never committed. Used by the place location picker.
val mapsKey: String = System.getenv("MAPS_API_KEY") ?: providers.gradleProperty("MAPS_API_KEY").orElse("").get()

android {
    namespace = "app.jarrabt.admin"
    compileSdk = 36

    defaultConfig {
        applicationId = appIdValue
        minSdk = 26
        targetSdk = 36
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1 // Play needs a higher code on every upload
        versionName = System.getenv("VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "0.1.0" // CI passes the git tag / chosen version
        manifestPlaceholders["MAPS_API_KEY"] = mapsKey
    }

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
    // Regenerate with the "Bootstrap" workflow (refresh) (or `./gradlew :admin-app:updateLintBaseline`) only after fixing what you can.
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
            "Set adminAppId in gradle.properties to your final Application ID before building."
        }
    }
}

dependencies {
    implementation(project(":shared:core"))
    implementation(project(":shared:auth"))
    implementation(project(":shared:data"))
    implementation(project(":shared:maps"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.work.runtime)
    implementation(libs.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.network)

    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    ksp(libs.hilt.compiler)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.storage)
    implementation(libs.firebase.functions)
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
