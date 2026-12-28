plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Release signing comes only from the environment, which the release workflow fills from
// repository secrets. When any part is missing the config is left out, so local and CI
// debug builds never need the key.
val releaseKeystore = providers.environmentVariable("RELEASE_KEYSTORE_PATH").orNull
val releaseKeyPassword = providers.environmentVariable("RELEASE_KEYSTORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("RELEASE_KEY_ALIAS").orNull
val canSignRelease = listOf(releaseKeystore, releaseKeyPassword, releaseKeyAlias)
    .all { !it.isNullOrEmpty() }

android {
    namespace = "io.github.xerootg.gemstone"
    compileSdk = 36
    defaultConfig {
        applicationId = "io.github.xerootg.gemstone"
        minSdk = 28
        targetSdk = 36
        // The release workflow passes both (series from VERSION_SERIES plus its run number);
        // these are the local defaults.
        versionCode = providers.gradleProperty("versionCode").orNull?.toInt() ?: 1
        versionName = providers.gradleProperty("versionName").orNull ?: "0.1.0"
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }
    signingConfigs {
        if (canSignRelease) {
            create("release") {
                storeFile = file(releaseKeystore!!)
                // One password for the store and the key, as the release key was made.
                storePassword = releaseKeyPassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }
    buildTypes {
        release {
            // Turning shrinking on needs the @Keep classes in earbuds/capod left whole: the
            // exemption code reads runtime fields by their declared order.
            isMinifyEnabled = false
            if (canSignRelease) signingConfig = signingConfigs.getByName("release")
        }
        // A second copy that installs beside the everyday one, to try a change on the same phone
        // without replacing the home screen in use. Debuggable and debug-signed like debug, with
        // its own application id (so its own data) and its own label, from src/bench.
        create("bench") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".bench"
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // The stream extractor calls Java library methods that phones only have from Android 13;
        // below that they come from the desugaring library, or the extractor fails at its first call.
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions { jvmTarget = "17" }
    sourceSets["main"].java.srcDirs("src/main/kotlin")
    sourceSets["test"].java.srcDirs("src/test/kotlin")
    // Compose tests run on the JVM under Robolectric, which needs the merged manifest and resources.
    testOptions { unitTests { isIncludeAndroidResources = true } }
}

// Only the one jar is wanted, not what its own description lists.
val robolectricAndroid: Configuration by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    // A server's transcoded video comes as an adaptive (HLS) stream. Apache 2.0.
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    // Streams are read through OkHttp, so the app decides where a redirect may take a sign-in. Apache 2.0.
    implementation("androidx.media3:media3-datasource-okhttp:1.11.1")
    // Server sources: HTTP and JSON. Both Apache 2.0.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    // A streaming JSON reader, so the app catalogue's large index is read one app at a time. Apache 2.0.
    implementation("com.google.code.gson:gson:2.13.1")
    // Finds a playable audio stream for a song from the optional YouTube Music catalogue, as the
    // well-known open-source players do. GPL v3 or later.
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.1")
    // The newer Java library parts the extractor needs, for phones before Android 13. GPL v2 with
    // the Classpath Exception, so it may be linked into a program under any licence.
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    // Argon2id, which makes the key that seals a settings export from the owner's passphrase. Pure
    // Java, so it runs the same on every phone and page size. The Bouncy Castle licence (MIT-style).
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")
    // JNA loads the shared Rust audiodev UniFFI library on Android and in JVM unit tests. Apache 2.0 / LGPL 2.1.
    implementation("net.java.dev.jna:jna:5.17.0@aar")
    // The calculator's arithmetic: an expression evaluator that parses, orders the operators and
    // works out the brackets, so the app writes none of that itself. Apache 2.0.
    implementation("com.ezylang:EvalEx:3.8.0")
    // The calculator's functions beyond the four operators: sine, cosine, tangent, logarithms,
    // roots, powers and factorials to full decimal precision. MIT.
    implementation("ch.obermuhlner:big-math:2.3.2")

    testImplementation("net.java.dev.jna:jna:5.17.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    // Test certificates for local TLS servers. Apache 2.0.
    testImplementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
    // A pull parser for reading feeds in JVM tests, as the phone has its own. MIT-style licence.
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    // Virtual time for coroutine tests, so they never wait on the clock. Apache 2.0.
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    // Lays real Compose nodes out in JVM tests, so a screen that fails to measure fails a test
    // instead of the phone. MIT licence.
    testImplementation("org.robolectric:robolectric:4.16")
    // The Android framework Robolectric runs those tests on, for the SDK they ask for (35). Apache 2.0.
    robolectricAndroid("org.robolectric:android-all-instrumented:15-robolectric-13954326-i7")
}

// Left to itself, Robolectric downloads its framework jar into a folder of its own on the first
// test of every fresh machine. CI keeps Gradle's cache between runs but not that folder, so every
// run downloaded it again and failed whenever the download did. Resolved as a dependency here,
// the jar lives in Gradle's cache, and the tests read it from there without going online. The
// version is tied to the Robolectric version and the test SDK: change those, change it too (a
// mismatch fails at once with "Unable to locate dependency" naming the jar it wanted).
tasks.withType<Test>().configureEach {
    val framework = robolectricAndroid
    val hostAudiodevDir = layout.projectDirectory.dir("audiodev-host-jni")
    inputs.files(framework).withPropertyName("robolectricAndroid").withPathSensitivity(PathSensitivity.NAME_ONLY)
    inputs.dir(hostAudiodevDir).withPropertyName("audiodevHostJni").withPathSensitivity(PathSensitivity.NAME_ONLY).optional()
    systemProperty("robolectric.offline", "true")
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf(
            "-Drobolectric.dependency.dir=${framework.singleFile.parentFile.absolutePath}",
            "-Djna.library.path=${hostAudiodevDir.asFile.absolutePath}",
        )
    })
}
