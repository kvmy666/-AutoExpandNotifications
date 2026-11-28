import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

// Relay placeholders: empty in the committed tree, supplied by gradle properties / env at build
// time. The bot token is a Worker secret and is never a BuildConfig field.
fun buildConfigString(value: String): String =
    "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
val relayUrl = (project.findProperty("RELAY_URL") as String?)
    ?: System.getenv("RELAY_URL").orEmpty()
val relayKey = (project.findProperty("RELAY_KEY") as String?)
    ?: System.getenv("RELAY_KEY").orEmpty()

// Vendor-static probe (TASK MATRIX1): only when the caller supplies a decoded corpus does the
// test JVM receive it. dex2jar output has no StackMapTable, so that probe run needs the legacy
// verifier off; the normal gate passes no property, skips the probe test, and is unchanged.
val vendorProbeDir = (project.findProperty("aeVendorProbeDir") as String?).orEmpty()
val vendorProbeOut = (project.findProperty("aeVendorProbeOut") as String?).orEmpty()

android {
    namespace = "io.github.kvmy666.autoexpand"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.kvmy666.autoexpand"
        minSdk = 35
        targetSdk = 36
        versionCode = 41000
        versionName = "4.1.0"
        buildConfigField("String", "RELAY_URL", buildConfigString(relayUrl))
        buildConfigField("String", "RELAY_KEY", buildConfigString(relayKey))
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        create("release") {
            if (keystorePropertiesFile.exists()) {
                storeFile = file(keystoreProperties.getProperty("storeFile", "../keystore.jks"))
                storePassword = keystoreProperties.getProperty("storePassword", "")
                keyAlias = keystoreProperties.getProperty("keyAlias", "")
                keyPassword = keystoreProperties.getProperty("keyPassword", "")
            } else {
                storeFile = file(System.getenv("KEYSTORE_FILE") ?: "../keystore.jks")
                storePassword = System.getenv("KEYSTORE_PASSWORD") ?: ""
                keyAlias = System.getenv("KEY_ALIAS") ?: ""
                keyPassword = System.getenv("KEY_PASSWORD") ?: ""
            }
        }
    }

    buildTypes {
        debug {
            // Fast iteration: no R8/shrink (seconds instead of minutes), and signed with the
            // release key so it installs *over* an existing release build without uninstalling
            // (which would drop the LSPosed scope + prefs).
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        // The manifest sets extractNativeLibs="true" so DexKit's libdexkit.so is a real file
        // under the module's lib/arm64/. AGP requires legacy packaging for that layout.
        jniLibs {
            useLegacyPackaging = true
        }
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            all {
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("roborazzi.test.record", "true")
                it.maxHeapSize = "1536m"
                it.maxParallelForks = 1
                if (vendorProbeDir.isNotEmpty()) {
                    it.systemProperty("ae.vendor.probe.dir", vendorProbeDir)
                    it.systemProperty("ae.vendor.probe.out", vendorProbeOut)
                    it.jvmArgs("-Xverify:none")
                } else {
                    // The probe needs a machine-local vendor corpus; keep it out of the
                    // normal suite so the gate stays at its 310-test baseline.
                    it.filter.excludeTestsMatching("*VendorProbeTest*")
                }
            }
        }
    }

    // Release lint is the biggest single time sink in a release build and catches nothing we need
    // here. Skipping it cuts the loop from minutes to seconds.
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    compileOnly(libs.xposed.api)
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation("androidx.compose.material:material-icons-extended")
    implementation(libs.activity.compose)
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")
    // Bytecode fallback for OEM ROMs that rename the row/HUD classes. Only initialized when
    // exact-name resolution fails, so the measured OxygenOS path never pays its cost.
    implementation(libs.dexkit)

    // One consented pulse at opt-in, then every 24 h; network + battery-not-low constraints.
    // Pin the cached lifecycle-service line: work-runtime 2.10 requests 2.8.3, which is not in
    // this machine's Gradle cache, while 2.8.7 is. Same API, no runtime change.
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.lifecycle:lifecycle-service:2.8.7")
    // iOS-style monochrome controls (CupertinoSwitch/SegmentedControl) for the redesigned UI.
    // Only the core Cupertino artifact is used; cupertino-adaptive is intentionally not added.
    implementation(libs.cupertino)
    // Airbnb Lottie (not Compottie: Compottie 2.x needs Kotlin 2.3+/Compose 1.10+; the only
    // Kotlin-2.1-compatible Compottie 1.1.2 merely wraps lottie-compose 6.4.0).
    implementation(libs.lottie.compose)

    // JVM unit tests. Robolectric supplies a real SQLite for ClipboardDatabase; the
    // policy tests need none of it and run on plain JUnit.
    testImplementation(libs.junit)
    testImplementation(libs.xposed.api)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    // Roborazzi for Wave-3 screenshot tests. The Gradle plugin is intentionally not applied
    // yet (AGP 8.13 compatibility); the runner/config properties above are enough.
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    debugImplementation(libs.compose.ui.test.manifest)
}
