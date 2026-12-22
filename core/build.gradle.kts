plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}
// llama.cpp source (pinned commit, see tools/fetch_llama.sh); not part of source.zip.
val llamaCppDir: String = (findProperty("llamaCppDir") as String?) ?: rootProject.file("third_party/llama.cpp").absolutePath
// whisper.cpp source (pinned commit, see tools/fetch_whisper.sh); not part of source.zip.
val whisperCppDir: String = (findProperty("whisperCppDir") as String?) ?: rootProject.file("third_party/whisper.cpp").absolutePath
android {
    namespace = "kz.utebayev.offlineassistant.core"
    compileSdk = 34
    defaultConfig {
        applicationId = "kz.utebayev.offlineassistant.core"
        minSdk = 29
        targetSdk = 34
        versionCode = 24
        versionName = "0.8.3-scam-alert-details"
        // Xiaomi phones are arm64; x86_64 is for the emulator. Drops 32-bit x86 Vosk natives to save space.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Stage 3 offline LLM (llama.cpp via JNI): built only for arm64-v8a (phone) and x86_64 (emulator).
        externalNativeBuild {
            cmake {
                abiFilters("arm64-v8a", "x86_64")
                arguments("-DLLAMA_CPP_DIR=" + llamaCppDir, "-DWHISPER_CPP_DIR=" + whisperCppDir, "-DCMAKE_BUILD_TYPE=Release", "-DANDROID_STL=c++_shared")
                cppFlags("-O3")
            }
        }
    }
    ndkVersion = "27.1.12297006"
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    // The JVM unit tests are pure Kotlin: also run them on a real device/emulator, where Android's ICU regex engine is used.
    sourceSets.getByName("androidTest").java.srcDir("src/test/java")
    // "min": R8 + resource shrinking, debug-signed (same key), not debuggable. Same applicationId as debug.
    buildTypes {
        release { isMinifyEnabled = false }
        create("min") {
            initWith(getByName("release"))
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    // Per-ABI APKs. arm64-v8a = phones (e.g. Xiaomi); x86_64 = emulator smoke test only.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }
    packaging { jniLibs { useLegacyPackaging = true } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}
dependencies {
    implementation(project(":ipc"))
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.fragment:fragment-ktx:1.8.3")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    // Stage 2: offline speech recognition. Vosk needs the JNA AAR (with natives), not the plain JNA jar.
    implementation("com.alphacephei:vosk-android:0.3.75") { exclude(group = "net.java.dev.jna") }
    implementation("net.java.dev.jna:jna:5.18.1@aar")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

// Security rule 2: the offline core must never hold android.permission.INTERNET, not even via a library.
val verifyNoInternetPermission = tasks.register("verifyNoInternetPermission") {
    dependsOn("processDebugMainManifest")
    doLast {
        val dirs = listOf("merged_manifest", "merged_manifests", "packaged_manifests")
            .map { layout.buildDirectory.dir("intermediates/" + it).get().asFile }
        val manifests = dirs.flatMap { d -> d.walkTopDown().filter { it.name == "AndroidManifest.xml" }.toList() }
        if (manifests.isEmpty()) throw GradleException("No merged manifest found to verify")
        val bad = Regex("uses-permission[^>]*android\\.permission\\.INTERNET\"")
        manifests.forEach { m ->
            if (bad.containsMatchIn(m.readText())) throw GradleException("SECURITY: core merged manifest contains INTERNET: " + m)
        }
        println("verifyNoInternetPermission: OK (" + manifests.size + " merged manifests checked)")
    }
}
afterEvaluate { tasks.named("assembleDebug") { dependsOn(verifyNoInternetPermission) } }
