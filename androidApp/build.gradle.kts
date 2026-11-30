import groovy.json.JsonSlurper
import java.security.MessageDigest
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_11
    }
}
/** A file's sha256, read in pieces. */
fun sha256Of(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(1 shl 20)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/**
 * [name] in libs/ (not in git), downloaded from [url] and checked against its sha256, at every build (as Audio Logs,
 * transcriptor-kmp, does it: a file that isn't the pinned one is downloaded again).
 */
fun pinned(name: String, url: String, sha256: String): File = file("libs/$name").also { out ->
    if (out.exists() && sha256Of(out) != sha256) out.delete()
    if (!out.exists()) {
        out.parentFile.mkdirs()
        val temp = File(out.path + ".part")
        uri(url).toURL().openStream().use { input -> temp.outputStream().use { input.copyTo(it) } }
        val sha = sha256Of(temp)
        check(sha == sha256) { "$name: unexpected sha256 $sha" }
        temp.renameTo(out)
    }
}

// Missed pushes as text (2026-11-30, hen): sherpa-onnx (Apache-2.0) runs ivrit.ai's Zipformer, on the CPU or on
// Qualcomm's NPU. hen's build of its release 2.0.1 with the QNN backend, the one Audio Logs uses (transcriptor-kmp,
// docs/npu-plan.md there).
val sherpaOnnx = pinned(
    "sherpa-onnx-2.0.1-qnn.aar",
    "https://huggingface.co/hencohen83/sherpa-onnx-qnn-android/resolve/47599a37012cc5457796e059e79909ce547b8095/sherpa-onnx-2.0.1-qnn.aar",
    "8b44fa790a8640cfd4f76ebfcac1dd86fdbaa3bb8922b420ef328bfcb4d347f5",
)

// Qualcomm's runtime for the NPU model, as sherpa-onnx publishes it for QAIRT 2.40 (the version the model is compiled
// with): the CPU side and the Snapdragon 8 Elite's NPU side (Hexagon V79).
val qnnLibs = pinned(
    "qnn-libs-2.40.0.251030.tar.bz2",
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models-qnn/qnn-libs-2.40.0.251030.tar.bz2",
    "1078c0833b1e948518ff433e081eda511475c7fd9a82c7798a862f59b95a7ce5",
)
val qnnJniLibs = layout.buildDirectory.dir("generated/qnn-jni").get().asFile
val unpackQnnLibs = tasks.register<Sync>("unpackQnnLibs") {
    from(tarTree(resources.bzip2(qnnLibs))) {
        include("*/libQnnHtp.so", "*/libQnnSystem.so", "*/libQnnHtpV79Stub.so", "*/libQnnHtpV79Skel.so")
        eachFile { path = "arm64-v8a/$name" }
        includeEmptyDirs = false
    }
    into(qnnJniLibs)
}
tasks.named("preBuild") { dependsOn(unpackQnnLibs) }

dependencies {
    implementation(project(":sharedLogic"))
    implementation(files(sherpaOnnx))

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.play.services.code.scanner)
    implementation(libs.zxing.core)
    // Phase 3: woken by the server's pushes (FCM), and its notifications.
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.androidx.core.ktx)
    implementation(libs.core.telecom)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.car.app)
    implementation(libs.androidx.car.app.projected)
    // libsignal needs it (its AAR asks for core library desugaring).
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.junit)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}

android {
    namespace = "com.chencohen.ptt"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    // AGP strips the native libraries only with an installed NDK; libsignal_jni.so comes with its debug info
    // (130 MB per ABI, 10 MB stripped). This is the NDK on the Mac; CI's SDK installs it on demand.
    // Override with -PndkVersion=<installed version>.
    ndkVersion = findProperty("ndkVersion") as String? ?: "30.0.16248370"

    defaultConfig {
        applicationId = "com.chencohen.ptt"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionName = findProperty("versionName") as String? ?: "1.4.24"
        versionCode = (findProperty("versionCode") as String?)?.toInt() ?: 39
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Firebase's settings from google-services.json, as the resources its own plugin would make (google_app_id
        // and the rest), so Firebase starts by itself without the plugin. They are public identifiers, not secrets.
        googleServices(file("google-services.json"), applicationId!!).forEach { (name, value) -> resValue("string", name, value) }
        // The phones (arm64) and the emulators (x86_64); libsignal and SQLCipher ship more.
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }
    // The message sound stays uncompressed in the APK (2026-11-23, hen: lossless WAV).
    androidResources {
        noCompress += "wav"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // libsignal-client's desktop libraries (macOS, Windows, Linux), for the JVM only; Android uses the AAR's.
            excludes += listOf("**/*.dylib", "**/*.dll", "/libsignal_jni*.so")
        }
        jniLibs {
            excludes += "**/libsignal_jni_testing.so"
            // The NPU's libraries are loaded by the NPU itself from a folder (ADSP_LIBRARY_PATH): they must be files
            // on the phone, not left inside the APK (PushSpeech).
            useLegacyPackaging = true
            // The Skel is a Hexagon library, not ARM: nothing to strip.
            keepDebugSymbols += "**/libQnnHtpV*Skel.so"
        }
    }
    sourceSets.named("main") { jniLibs.srcDir(qnnJniLibs) }
    // The release key, from a keystore.properties outside git (storeFile, storePassword, keyAlias, keyPassword):
    // -PreleaseKeystore=<file>, else keystore.properties here, else ~/.talk-release/keystore.properties; or the
    // TALK_KEYSTORE, TALK_KEYSTORE_PASSWORD, TALK_KEY_ALIAS and TALK_KEY_PASSWORD environment variables. Without
    // one, the release build is unsigned (CI still builds it).
    val releaseKey = releaseKeystore()
    signingConfigs {
        if (releaseKey != null) create("release") {
            storeFile = file(releaseKey.getValue("storeFile"))
            storePassword = releaseKey.getValue("storePassword")
            keyAlias = releaseKey.getValue("keyAlias")
            keyPassword = releaseKey.getValue("keyPassword")
        }
    }
    buildTypes {
        release {
            if (releaseKey != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        // "fast" (2026-11-24, hen): a release build (minified, not debuggable) signed with the debug key, so it installs
        // over a debug install on the S25 without losing its enrollment, to judge smoothness as a release would be.
        create("fast") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures {
        compose = true
        resValues = true
    }
}

/** The values the google-services plugin would put in resources, read from [json] for the app [packageName]. */
@Suppress("UNCHECKED_CAST")
fun googleServices(json: File, packageName: String): List<Pair<String, String>> {
    if (!json.exists()) return emptyList()
    val root = JsonSlurper().parse(json) as Map<String, Any>
    val project = root["project_info"] as Map<String, Any>
    val client = (root["client"] as List<Map<String, Any>>).first {
        ((it["client_info"] as Map<String, Any>)["android_client_info"] as Map<String, Any>)["package_name"] == packageName
    }
    val apiKey = ((client["api_key"] as List<Map<String, Any>>).first())["current_key"] as String
    return listOf(
        "google_app_id" to ((client["client_info"] as Map<String, Any>)["mobilesdk_app_id"] as String),
        "gcm_defaultSenderId" to (project["project_number"] as String),
        "google_api_key" to apiKey,
        "google_crash_reporting_api_key" to apiKey,
        "project_id" to (project["project_id"] as String),
        "google_storage_bucket" to (project["storage_bucket"] as String? ?: ""),
    )
}

/** The release key's settings, or null when this machine has none (see signingConfigs). */
fun releaseKeystore(): Map<String, String>? {
    System.getenv("TALK_KEYSTORE")?.let { store ->
        return mapOf(
            "storeFile" to store,
            "storePassword" to System.getenv("TALK_KEYSTORE_PASSWORD"),
            "keyAlias" to (System.getenv("TALK_KEY_ALIAS") ?: "talk"),
            "keyPassword" to (System.getenv("TALK_KEY_PASSWORD") ?: System.getenv("TALK_KEYSTORE_PASSWORD")),
        )
    }
    val candidates = listOfNotNull(
        (findProperty("releaseKeystore") as String?)?.let(::file),
        rootProject.file("keystore.properties"),
        File(System.getProperty("user.home"), ".talk-release/keystore.properties"),
    )
    val found = candidates.firstOrNull { it.isFile } ?: return null
    val props = Properties().apply { found.inputStream().use(::load) }
    return props.stringPropertyNames().associateWith { props.getProperty(it) }
}

// Release builds go to phones only: the face detector's emulator (x86_64) library, 9.7 MB, stays out of them
// (Follow my face then just doesn't frame on an x86_64 release install). Debug builds keep it for the emulators.
androidComponents {
    onVariants(selector().all()) { variant ->
        if (variant.buildType != "release" && variant.buildType != "fast") return@onVariants
        variant.packaging.jniLibs.excludes.add("lib/x86_64/libface_detector_v2_jni.so")
    }
}
