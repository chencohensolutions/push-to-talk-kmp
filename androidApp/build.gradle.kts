import groovy.json.JsonSlurper
import java.security.MessageDigest
import java.util.zip.Inflater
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

// Missed pushes as text (2026-11-30, hen): ivrit.ai's Zipformer on the Snapdragon 8 Elite's NPU, by Qualcomm's QNN
// directly (src/main/cpp, QnnTransducer) or by LiteRT (LiteRtNpuTransducer), switched in Settings to compare them
// (2026-12-01, hen). Both load one set of Qualcomm's libraries, qnn-runtime's (below): LiteRT 2.4.1 needs QAIRT 2.52,
// and 2.52 also loads the QNN path's 2.40 context binaries. On other phones LiteRT from Play services runs on the CPU.

// LiteRT's NPU side, taken out of its three AARs by hand (2026-12-01): its Kotlin API (com.google.ai.edge.litert) and
// native libraries, without their org.tensorflow.lite classes. As a plain dependency, litert-api 2.4.1 replaces the
// 1.4.1 that Play services' LiteRT is built against, and that one then fails to open any model (NoSuchMethodError
// getAccelerationConfig: the CPU's speech model, Silero and the face models).
val litertVersion = "2.4.1"
fun litertAar(name: String, sha256: String): File = pinned(
    "$name-$litertVersion.aar",
    "https://dl.google.com/dl/android/maven2/com/google/ai/edge/litert/$name/$litertVersion/$name-$litertVersion.aar",
    sha256,
)
val litertApiAar = litertAar("litert-api", "7579c5566f227643990d7d49e9316ab4a9e2732e36842e76d51e7eb32d1eeeaa")
val litertAars = listOf(
    litertApiAar,
    litertAar("litert", "0d49ab9546289cba4fd3124fcb4fdec000b782735e666bed4941968e26e73373"),
    litertAar("litert-npu-runtime-qualcomm", "bcdb085afef54baea3624fa6effc98c0535a06aad97e969f7e87b25303e8599d"),
)
val litertJniLibs = layout.buildDirectory.dir("generated/litert-jni").get().asFile
val unpackLitertLibs = tasks.register<Sync>("unpackLitertLibs") {
    litertAars.forEach { aar ->
        from(zipTree(aar)) {
            // LiteRT's on-phone compiler isn't used: the models come compiled.
            include("jni/arm64-v8a/*.so")
            exclude("**/libLiteRtCompilerPlugin_Qualcomm.so")
            eachFile { path = "arm64-v8a/$name" }
            includeEmptyDirs = false
        }
    }
    into(litertJniLibs)
}
tasks.named("preBuild") { dependsOn(unpackLitertLibs) }
val litertClassesAar = layout.buildDirectory.dir("generated/litert-classes").get().asFile
val unpackLitertApi = tasks.register<Sync>("unpackLitertApi") {
    from(zipTree(litertApiAar)) { include("classes.jar") }
    into(litertClassesAar)
}
val litertKotlinApi = tasks.register<Jar>("litertKotlinApi") {
    archiveFileName.set("litert-kotlin-api-$litertVersion.jar")
    destinationDirectory.set(layout.buildDirectory.dir("generated/litert-api"))
    from(unpackLitertApi.map { zipTree(File(litertClassesAar, "classes.jar")) }) { include("com/google/ai/edge/litert/**") }
}

/**
 * QNN's C headers for the bridge (src/main/cpp), from Qualcomm's public QAIRT 2.40 SDK zip (1.4 GB): only the 34
 * headers are read out of it, by HTTP ranges (the zip's directory at its end, then each file), into libs/ (not in
 * git), and checked together against their pinned sha256 (each file's path, a zero byte and its content, by path).
 */
fun qnnHeaders(): File {
    val url = "https://softwarecenter.qualcomm.com/api/download/software/sdks/Qualcomm_AI_Runtime_Community/All/2.40.0.251030/v2.40.0.251030.zip"
    val sha256 = "4c1685087feedc30ce7d1bc56ff77bee11d014804256ffc167501fe64abe9eea"
    val prefix = "qairt/2.40.0.251030/include/QNN/"
    val dir = file("libs/qnn-include-2.40.0.251030")
    val done = File(dir, ".sha256")
    if (done.exists() && done.readText() == sha256) return dir
    // Qualcomm's server often answers 502: retry each request (IOException, which includes 5xx) after 2, 4 and 8 s.
    fun <T> retry(request: () -> T): T {
        for (delay in longArrayOf(2_000, 4_000, 8_000)) {
            try { return request() } catch (e: java.io.IOException) { Thread.sleep(delay) }
        }
        return request()
    }
    fun range(from: Long, to: Long): ByteArray = retry {
        val c = uri(url).toURL().openConnection() as java.net.HttpURLConnection
        c.instanceFollowRedirects = true
        c.setRequestProperty("Range", "bytes=$from-$to")
        c.inputStream.use { it.readBytes() }.also { check(c.responseCode == 206) { "no range from the QAIRT zip" } }
    }
    fun le(b: ByteArray, at: Int, n: Int): Long = (0 until n).fold(0L) { acc, i -> acc or ((b[at + i].toLong() and 0xff) shl (8 * i)) }
    val total = retry {
        val probe = uri(url).toURL().openConnection() as java.net.HttpURLConnection
        probe.setRequestProperty("Range", "bytes=0-0")
        probe.inputStream.close()
        probe.getHeaderField("Content-Range").substringAfter('/').toLong()
    }
    val tail = range(total - 65_536, total - 1)
    val end = (tail.size - 22 downTo 0).first { le(tail, it, 4) == 0x06054b50L }
    val cdSize = le(tail, end + 12, 4)
    val cdOffset = le(tail, end + 16, 4)
    val cd = range(cdOffset, cdOffset + cdSize - 1)
    val wanted = Regex("(System/|HTP/)?[^/]+\\.h")
    val headers = sortedMapOf<String, ByteArray>()
    var at = 0
    while (at + 46 <= cd.size && le(cd, at, 4) == 0x02014b50L) {
        val method = le(cd, at + 10, 2).toInt()
        val compressed = le(cd, at + 20, 4)
        val size = le(cd, at + 24, 4).toInt()
        val nameLength = le(cd, at + 28, 2).toInt()
        val extra = le(cd, at + 30, 2).toInt()
        val comment = le(cd, at + 32, 2).toInt()
        val local = le(cd, at + 42, 4)
        val name = String(cd, at + 46, nameLength)
        at += 46 + nameLength + extra + comment
        if (!name.startsWith(prefix) || !wanted.matches(name.removePrefix(prefix))) continue
        val header = range(local, local + 29)
        val start = local + 30 + le(header, 26, 2) + le(header, 28, 2)
        val raw = range(start, start + compressed - 1)
        headers[name.removePrefix(prefix)] = when (method) {
            0 -> raw
            8 -> Inflater(true).run { setInput(raw); ByteArray(size).also { inflate(it); end() } }
            else -> error("$name: zip method $method")
        }
    }
    val digest = MessageDigest.getInstance("SHA-256")
    for ((name, bytes) in headers) { digest.update(name.toByteArray()); digest.update(0); digest.update(bytes) }
    val sha = digest.digest().joinToString("") { "%02x".format(it) }
    check(sha == sha256) { "QNN headers: unexpected sha256 $sha (${headers.size} files)" }
    dir.deleteRecursively()
    for ((name, bytes) in headers) File(dir, name).apply { parentFile.mkdirs() }.writeBytes(bytes)
    done.writeText(sha256)
    return dir
}
val qnnInclude = qnnHeaders()

dependencies {
    implementation(project(":sharedLogic"))

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.play.services.code.scanner)
    // The Play build's updates: Play's in-app update screen (PlayUpdates).
    implementation(libs.play.app.update)
    // Onboarding: the invite a Play install carried (InstallInvite).
    implementation(libs.install.referrer)
    implementation(libs.zxing.core)
    // The streets under a location's map, and the plain client that fetches them (ui/location/StreetMaps.kt).
    implementation(libs.maplibre.android)
    implementation(libs.okhttp)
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
    // LiteRT's NPU path for written-out pushes (LiteRtNpuTransducer): its Kotlin API (above), and Qualcomm's QNN
    // runtime (also QnnTransducer's).
    implementation(files(litertKotlinApi))
    implementation(libs.qnn.runtime)

    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    // The photos taken while filming (HeicPhoto).
    implementation(libs.androidx.heifwriter)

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
        // The release workflow passes both. A build without them (a debug build on the Mac) takes the newest release
        // tag in the clone (v1.4.57 -> 1.4.57), or the version below when that is higher or there are no tags, so it
        // shows the version it is built on and offers only a newer release. The workflow reads the quoted default.
        versionName = findProperty("versionName") as String? ?: "1.5.0".let { localVersion(latestReleaseTag(), it) }
        versionCode = (findProperty("versionCode") as String?)?.toInt() ?: versionCodeOf(versionName!!)
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Firebase's settings from google-services.json, as the resources its own plugin would make (google_app_id
        // and the rest), so Firebase starts by itself without the plugin. They are public identifiers, not secrets.
        googleServices(file("google-services.json"), applicationId!!).forEach { (name, value) -> resValue("string", name, value) }
        // Whether the app updates itself from the GitHub releases (AppUpdates): every build but "play".
        resValue("bool", "self_update", "true")
        // The phones (arm64) and the emulators (x86_64); libsignal and SQLCipher ship more.
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake { arguments += "-DQNN_INCLUDE=${qnnInclude.absolutePath}" }
        }
    }
    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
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
            // qnn-runtime ships every Qualcomm backend and chip; only the CPU side and the Snapdragon 8 Elite's NPU
            // side (Hexagon V79) are kept. LiteRT's on-phone compiler isn't used: the models come compiled.
            excludes += listOf("**/libQnnDsp*.so", "**/libQnnGpu.so", "**/libQnnHtpPrepare.so")
            excludes += listOf("68", "69", "73", "75", "81", "85").map { "**/libQnnHtpV$it*.so" }
            // The NPU's libraries are loaded by the NPU itself from a folder (ADSP_LIBRARY_PATH): they must be files
            // on the phone, not left inside the APK (QnnTransducer).
            useLegacyPackaging = true
            // The Skel is a Hexagon library, not ARM: nothing to strip.
            keepDebugSymbols += "**/libQnnHtpV*Skel.so"
        }
    }
    sourceSets.named("main") { jniLibs.srcDir(litertJniLibs) }
    // The release key, from a keystore.properties outside git (storeFile, storePassword, keyAlias, keyPassword):
    // -PreleaseKeystore=<file>, else keystore.properties here, else ~/.talk-release/keystore.properties; or the
    // TALK_KEYSTORE, TALK_KEYSTORE_PASSWORD, TALK_KEY_ALIAS and TALK_KEY_PASSWORD environment variables. Without
    // one, the release build is unsigned (CI still builds it).
    val releaseKey = releaseKeystore()
    signingConfigs {
        // The debug key from TALK_DEBUG_KEYSTORE (CI writes the owner's Mac debug keystore there, so its debug APK
        // installs over a Mac build). AGP's own ~/.android/debug.keystore wasn't picked up on GitHub's runners
        // (2026-12-11: the APK came out signed with another key), so the file is named here. Its passwords and alias
        // stay AGP's debug defaults.
        System.getenv("TALK_DEBUG_KEYSTORE")?.takeIf { File(it).isFile }?.let { store ->
            getByName("debug") { storeFile = file(store) }
        }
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
        // "play" (2026-11-30, hen: Google Play's internal testing): the release build, signed with the release key (as
        // Play's upload key, the app signing key Play keeps), without updating itself: Play updates it, and Play's
        // rules forbid an app from Play to install its own updates. src/play/AndroidManifest.xml takes out the install
        // permissions; `./gradlew :androidApp:bundlePlay` makes the bundle to upload.
        create("play") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            resValue("bool", "self_update", "false")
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

// Test builds update themselves from CI's debug-latest (AppUpdates, 2026-12-12, hen), so main's next build must be
// higher than any build put on a phone by hand: 1000000000 (AppUpdate.TEST_BUILD_BASE) plus ten for each of main's
// commits, and on a branch one more for each commit of its own, nine at most (2026-12-23: a branch's commits used to
// count as main's, so a branch build could hold a phone back for a hundred merges). CI counts every commit it builds
// as main's, so a pull request's run gives the code main's run looks for (build.yml's reuse job). "fast" (signed with
// the debug key, put over a debug install) takes the same. Don't raise a code by hand to install over a higher one:
// `adb install -r -d` keeps the data. A shallow clone can't count, and -PversionCode wins: those keep the release code.
val testBuildCode: Int? = if (findProperty("versionCode") != null) null else runCatching {
    fun git(vararg args: String) = providers.exec {
        commandLine("git", *args)
        workingDir = rootDir
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim()
    fun commits(range: String) = git("rev-list", "--count", range).toIntOrNull()
    val ci = providers.environmentVariable("GITHUB_ACTIONS").orNull == "true"
    val fork = if (ci) "" else git("merge-base", "HEAD", "origin/main")
    if (git("rev-parse", "--is-shallow-repository") != "false") null
    else commits(fork.ifEmpty { "HEAD" })?.let { main ->
        val own = if (fork.isEmpty()) 0 else commits("$fork..HEAD") ?: 0
        1_000_000_000 + main * 10 + own.coerceAtMost(9)
    }
}.getOrNull()

androidComponents {
    onVariants(selector().all()) { variant ->
        if (variant.buildType != "debug" && variant.buildType != "fast") return@onVariants
        val code = testBuildCode ?: return@onVariants
        variant.outputs.forEach { it.versionCode.set(code) }
    }
}

/** The newest `vX.Y.Z` tag in this clone, without the v; null without git or tags. `git fetch --tags` updates them. */
fun latestReleaseTag(): String? = runCatching {
    providers.exec {
        commandLine("git", "tag", "--list", "v*")
        workingDir = rootDir
        isIgnoreExitValue = true
    }.standardOutput.asText.get()
}.getOrNull().orEmpty().lines()
    .map { it.trim().removePrefix("v") }
    .filter { Regex("""\d+\.\d+\.\d+""").matches(it) }
    .maxWithOrNull(compareBy { versionCodeOf(it) })

/** The higher of the tag's version and the build file's. */
fun localVersion(tag: String?, file: String): String =
    listOfNotNull(tag, file).maxBy { versionCodeOf(it) }

/** As the release workflow: major * 1000000 + minor * 1000 + patch. */
fun versionCodeOf(version: String): Int {
    val (major, minor, patch) = version.split(".").map { it.toInt() }
    return major * 1000000 + minor * 1000 + patch
}
