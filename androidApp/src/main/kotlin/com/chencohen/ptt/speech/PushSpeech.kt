package com.chencohen.ptt.speech

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Debug
import android.system.Os
import android.util.Log
import com.chencohen.ptt.talk.LiteRtSpeechDetector
import com.chencohen.ptt.talk.LiteRtTransducer
import com.chencohen.ptt.talk.OpusDecoder
import com.chencohen.ptt.talk.SpeechDownsample
import com.chencohen.ptt.talk.SpeechToText
import com.chencohen.ptt.talk.Spoken
import com.chencohen.ptt.talk.SpokenWords
import com.chencohen.ptt.talk.TransducerGraphs
import com.chencohen.ptt.talk.ZipformerTranscriber
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Voice bubbles written out on this phone (2026-11-30, hen: "make my voice speech to text so ignored voices i send turn
 * into a text message"; 2026-12-01: each phone writes out its own, PushTexts.bubble): ivrit.ai's Zipformer2 66M
 * streaming Hebrew model (CC-BY-4.0, by Yakov Kolani), fed the whole clip at once, with Talk's own features, chunks
 * and greedy search (ZipformerTranscriber, sharedLogic). On the Snapdragon 8 Elite (SM8750, the S25) it runs on the NPU, by one of two engines chosen in Settings to compare them (2026-12-01,
 * hen): Qualcomm's QNN directly (QnnTransducer) or LiteRT (LiteRtNpuTransducer). Anywhere else, or once the NPU
 * engine failed to load here, LiteRT from Play services runs its CPU build (LiteRtTransducer; hen: "support cpu for
 * phones without Qualcomm"). No onnxruntime. A model downloads once, from its publisher at a pinned commit, checked
 * against its sha256: by itself on Wi-Fi, or from Settings' Download button on any network; nothing is sent anywhere
 * else.
 */
class PushSpeech(private val context: Context) : SpeechToText {
    /** What runs the model: Qualcomm's QNN directly, LiteRT on the NPU, or LiteRT on the CPU. */
    enum class Engine(val key: String) { QNN("qnn"), LITERT_NPU("litert_npu"), CPU("cpu") }

    /** The model this phone uses now, for Settings. */
    sealed interface ModelStatus {
        data object NotDownloaded : ModelStatus
        data class Downloading(val done: Long) : ModelStatus
        data object Failed : ModelStatus
        data object Downloaded : ModelStatus
    }

    /** One written-out voice bubble on an engine, to compare them: its voice's length, the model's load (0: it was loaded), the writing out, and the app's memory it added. */
    data class Run(val audioMs: Long, val loadMs: Long, val runMs: Long, val memoryMb: Long)

    data class State(
        /** This phone's chip has an NPU engine: Settings shows the choice. */
        val npuChip: Boolean,
        /** The chosen NPU engine (Settings › Talk › Advanced). */
        val chosen: Engine,
        /** The engine in use: the chosen one, or the CPU's (not this chip, or the chosen one didn't load). */
        val using: Engine,
        /** The size of [using]'s model, in bytes, and where it stands. */
        val size: Long,
        val status: ModelStatus,
        /** Each engine's last written-out voice bubble on this phone. */
        val runs: Map<Engine, Run>,
    )

    private class ModelFile(val name: String, val url: String, val sha256: String, val size: Long)
    private class Model(val id: String, val files: List<ModelFile>, val engine: Engine) {
        val size = files.sumOf { it.size }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val prefs = context.getSharedPreferences("push_speech", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private var graphs: TransducerGraphs? = null
    private var transcriber: ZipformerTranscriber? = null
    private var loaded: Model? = null
    private var memoryAtLoad = 0L
    private var unload: Job? = null
    /** Each model's download, by its id; guarded by itself. */
    private val downloads = HashMap<String, Job>()
    private val progress = ConcurrentHashMap<String, Long>()
    private val failed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val onNpuChip: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Build.SOC_MODEL == NPU_CHIP

    /** This install of the app: another one, even of the same version, gets another (its libraries may differ). */
    private val install: String by lazy {
        context.packageManager.getPackageInfo(context.packageName, 0).let { "${it.longVersionCode}.${it.lastUpdateTime}" }
    }

    /** [engine] failed to load in this install (until the app is installed again, or the engine chosen again). */
    private fun npuFailed(engine: Engine) = prefs.getString(failedKey(engine), null) == install

    private fun failedKey(engine: Engine) = if (engine == Engine.QNN) KEY_QNN_FAILED else KEY_LITERT_NPU_FAILED

    /** The NPU engine chosen in Settings: Qualcomm's directly until another is picked. */
    private val chosen: Engine get() = if (prefs.getString(KEY_ENGINE, null) == Engine.LITERT_NPU.key) Engine.LITERT_NPU else Engine.QNN

    /** Debug builds: an engine by hand (DebugTriggers, comparing them); null: this phone's choice. */
    var forced: Engine? = null

    /** The model for this phone: the chosen NPU engine's on its chip until that failed there, else the CPU's. */
    private fun model(): Model = modelOf(forced ?: if (onNpuChip && !npuFailed(chosen)) chosen else Engine.CPU)

    private fun modelOf(engine: Engine) = when (engine) {
        Engine.QNN -> QNN
        Engine.LITERT_NPU -> LITERT_NPU
        Engine.CPU -> CPU
    }

    private val mutableState = MutableStateFlow(read())
    val state: StateFlow<State> = mutableState.asStateFlow()

    private fun read(): State {
        val model = model()
        val status = when {
            downloaded(model) -> ModelStatus.Downloaded
            synchronized(downloads) { downloads[model.id]?.isActive == true } -> ModelStatus.Downloading(progress[model.id] ?: 0)
            model.id in failed -> ModelStatus.Failed
            else -> ModelStatus.NotDownloaded
        }
        val runs = Engine.entries.mapNotNull { e -> lastRun(e)?.let { e to it } }.toMap()
        return State(onNpuChip, chosen, model.engine, model.size, status, runs)
    }

    /** Reads the state again (Settings coming up: files may have come or gone). */
    fun refresh() {
        mutableState.value = read()
    }

    /** Settings › Talk › Advanced: the NPU engine from now on. Choosing one that didn't load tries it again. */
    fun choose(engine: Engine) {
        require(engine != Engine.CPU)
        prefs.edit().putString(KEY_ENGINE, engine.key).remove(failedKey(engine)).apply()
        scope.launch {
            lock.withLock { release() }
            refresh()
        }
        refresh()
    }

    private fun dir(model: Model) = File(context.noBackupFilesDir, "speech/${model.id}")

    private fun downloaded(model: Model) = model.files.all { File(dir(model), it.name).length() == it.size }

    private fun unmetered(): Boolean = runCatching {
        val c = context.getSystemService(ConnectivityManager::class.java)
        c.getNetworkCapabilities(c.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    }.getOrDefault(false)

    /** Gets this phone's model in the background when it isn't here and the phone is on Wi-Fi. */
    fun prepare() {
        if (OLD_FAILED_KEYS.any(prefs::contains)) prefs.edit().apply { OLD_FAILED_KEYS.forEach(::remove) }.apply()
        // The sherpa-onnx CPU build a first version downloaded (2026-11-30, 72 MB): not used any more.
        File(context.noBackupFilesDir, "speech/ivrit-zipformer2-66m-streaming").takeIf { it.exists() }?.deleteRecursively()
        if (unmetered()) download()
    }

    /** Gets this phone's model now, on any network (Settings' Download button; [prepare] only on Wi-Fi). */
    fun download() {
        val model = model()
        if (downloaded(model)) return refresh()
        synchronized(downloads) {
            if (downloads[model.id]?.isActive == true) return
            failed -= model.id
            progress[model.id] = 0
            downloads[model.id] = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
                runCatching { fetch(model) }.onFailure {
                    Log.w(TAG, "${model.id} not downloaded", it)
                    failed += model.id
                }
                synchronized(downloads) { downloads.remove(model.id) }
                refresh()
            }.also { it.start() }
        }
        refresh()
    }

    private fun fetch(model: Model) {
        val dir = dir(model).apply { mkdirs() }
        var done = 0L
        var shown = 0L
        for (f in model.files) {
            val out = File(dir, f.name)
            if (out.length() == f.size) {
                done += f.size
                continue
            }
            val part = File(dir, f.name + ".part")
            val digest = MessageDigest.getInstance("SHA-256")
            val connection = URL(f.url).openConnection().apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
            }
            connection.getInputStream().use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        digest.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                        done += n
                        if (done - shown >= PROGRESS_STEP) {
                            shown = done
                            progress[model.id] = done
                            refresh()
                        }
                    }
                }
            }
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            if (sha != f.sha256) {
                part.delete()
                throw IllegalStateException("${f.name}: unexpected sha256 $sha")
            }
            check(part.renameTo(out)) { "${f.name}: not kept" }
        }
        Log.i(TAG, "${model.id} downloaded")
    }

    override suspend fun transcribe(opus: List<ByteArray>): Spoken? = withContext(Dispatchers.Default) {
        val samples = decode(opus) ?: return@withContext null
        transcribeSamples(samples)
    }

    /** [samples]: 16 kHz, -1..1. */
    suspend fun transcribeSamples(samples: FloatArray): Spoken? = withContext(Dispatchers.Default) {
        lock.withLock {
            val memoryBefore = if (this@PushSpeech.graphs == null) Debug.getPss() else memoryAtLoad
            val loading = System.currentTimeMillis()
            val wasLoaded = this@PushSpeech.graphs != null
            val graphs = graphs() ?: return@withLock null
            val started = System.currentTimeMillis()
            memoryAtLoad = memoryBefore
            try {
                val tokens = transcriber!!.transcribe(graphs, samples)
                val spoken = SpokenWords.of(tokens)
                val run = Run(
                    audioMs = samples.size * 1000L / SAMPLE_RATE,
                    loadMs = if (wasLoaded) 0 else started - loading,
                    runMs = System.currentTimeMillis() - started,
                    memoryMb = ((Debug.getPss() - memoryBefore) / 1024).coerceAtLeast(0),
                )
                loaded?.let { keepRun(it.engine, run) }
                Log.i(TAG, "${run.audioMs} ms written out in ${run.runMs} ms (loaded in ${run.loadMs} ms, +${run.memoryMb} MB) on ${loaded?.id}: ${spoken.starts.size} words")
                spoken
            } catch (e: Exception) {
                Log.w(TAG, "not written out on ${loaded?.id}", e)
                null
            } finally {
                unloadLater()
            }
        }
    }

    private fun keepRun(engine: Engine, run: Run) {
        prefs.edit().putString("run_${engine.key}", "${run.audioMs},${run.loadMs},${run.runMs},${run.memoryMb}").apply()
        refresh()
    }

    private fun lastRun(engine: Engine): Run? = prefs.getString("run_${engine.key}", null)
        ?.split(',')?.mapNotNull { it.toLongOrNull() }?.takeIf { it.size == 4 }?.let { Run(it[0], it[1], it[2], it[3]) }

    /** The clip's voice as the model takes it, or null when it can't be decoded. */
    private fun decode(opus: List<ByteArray>): FloatArray? = runCatching {
        val decoder = OpusDecoder()
        try {
            val frames = ArrayList<ShortArray>(opus.size + 4)
            for (packet in opus) frames += decoder.decode(packet)
            frames += decoder.finish()
            val pcm = ShortArray(frames.sumOf { it.size })
            var at = 0
            for (f in frames) {
                f.copyInto(pcm, at)
                at += f.size
            }
            SpeechDownsample.from48k(pcm)
        } finally {
            decoder.release()
        }
    }.onFailure { Log.w(TAG, "a push's voice not decoded", it) }.getOrNull()

    /** The loaded graphs, loading them (and, from an NPU engine that fails, the CPU's) as needed; null: no model yet. */
    private fun graphs(): TransducerGraphs? {
        val model = model()
        graphs?.let { if (loaded === model) return it else release() }
        if (!downloaded(model)) {
            prepare()
            return null
        }
        return try {
            load(model)
        } catch (e: Throwable) {
            if (model.engine == Engine.CPU || forced != null) {
                Log.w(TAG, "${model.id} didn't load", e)
                return null
            }
            // Until the engine is chosen again in Settings, or the app is installed again: the CPU's build.
            Log.w(TAG, "${model.id} didn't load, so the CPU's until the app is updated or the engine chosen again: $e", e)
            prefs.edit().putString(failedKey(model.engine), install).apply()
            refresh()
            if (downloaded(CPU)) runCatching { load(CPU) }.onFailure { Log.w(TAG, "${CPU.id} didn't load", it) }.getOrNull() else {
                prepare()
                null
            }
        }
    }

    private fun load(model: Model): TransducerGraphs {
        val dir = dir(model)
        val libDir = context.applicationInfo.nativeLibraryDir
        if (model.engine != Engine.CPU) Os.setenv("ADSP_LIBRARY_PATH", "$libDir;/vendor/dsp/cdsp;/vendor/lib/rfsa/adsp;/system/lib/rfsa/adsp;/dsp", true)
        val g = when (model.engine) {
            Engine.QNN -> QnnTransducer(libDir, dir)
            Engine.LITERT_NPU -> LiteRtNpuTransducer(libDir, dir)
            Engine.CPU -> {
                check(LiteRtSpeechDetector.available) { "no LiteRT in Play services" }
                LiteRtTransducer.open(dir)
            }
        }
        transcriber = ZipformerTranscriber(ZipformerTranscriber.tokens(File(dir, "tokens.txt").readText()))
        graphs = g
        loaded = model
        Log.i(TAG, "${model.id} loaded")
        return g
    }

    /** The model stays loaded a while for the next clip, then lets its memory go. */
    private fun unloadLater() {
        unload?.cancel()
        unload = scope.launch {
            delay(KEEP_LOADED_MS)
            lock.withLock { release() }
        }
    }

    private fun release() {
        graphs?.close()
        graphs = null
        transcriber = null
        loaded = null
    }

    /** Debug builds: lets the loaded model go now (switching NPU and CPU). */
    suspend fun unloadNow() = lock.withLock { release() }

    private companion object {
        const val TAG = "PushSpeech"
        const val SAMPLE_RATE = 16_000
        const val KEEP_LOADED_MS = 120_000L
        const val NPU_CHIP = "SM8750"
        const val KEY_QNN_FAILED = "qnn_failed_install"
        const val KEY_LITERT_NPU_FAILED = "litert_npu_failed_install"

        /** The flags of before 2026-12-01, kept for good: the S25's was set by the first build, which couldn't reach the NPU. */
        val OLD_FAILED_KEYS = listOf("npu_failed", "litert_npu_failed")
        const val KEY_ENGINE = "npu_engine"
        const val TIMEOUT_MS = 30_000
        const val PROGRESS_STEP = 1L shl 20

        // The same checkpoint for LiteRT on the CPU (int8 weights for the encoder), converted with litert-torch and
        // published by hen (2026-11-30): hencohen83/zipformer2-66m-streaming-he-litert, at its first commit.
        const val CPU_URL = "https://huggingface.co/hencohen83/zipformer2-66m-streaming-he-litert/resolve/89f000d28d67a0a08197b0f2eab408828fd0a143"
        val CPU = Model(
            "ivrit-zipformer2-66m-streaming-litert",
            listOf(
                ModelFile("encoder.int8.tflite", "$CPU_URL/encoder.int8.tflite", "1a6d58a9964c57357ea6e9965c5cb190a5816d60755d7ffb226b10b3b7e25a9d", 68_686_448),
                ModelFile("decoder.tflite", "$CPU_URL/decoder.tflite", "9d8ce8926dec084abe5bda2e0cfb8b32fc22374b5761af45a85e02978b72b884", 4_131_564),
                ModelFile("joiner.tflite", "$CPU_URL/joiner.tflite", "39e0f209a9d43bf26a9cd22c10b8645951fef9b313e58351ac73703daa4ee2a9", 3_065_068),
                ModelFile("tokens.txt", "$CPU_URL/tokens.txt", "e4ebb5e72a6aeef47437a55fa2308ebbedb7c51c557de7a89bf965c23ea9af4a", 17_086),
            ),
            engine = Engine.CPU,
        )

        // The same checkpoint compiled for the Snapdragon 8 Elite's NPU (QAIRT 2.40, 16-bit), published by hen for
        // Audio Logs (Nov 6, 2026).
        const val NPU_URL = "https://huggingface.co/hencohen83/zipformer2-66m-streaming-he-qnn-sm8750/resolve/284f0a333ca456ef9c4cac0c889c0b757355e13f"
        val QNN = Model(
            "ivrit-zipformer2-66m-streaming-npu-sm8750",
            listOf(
                ModelFile("encoder.bin", "$NPU_URL/encoder.bin", "f0bb5dea5abe4d07a81ee14a2b88004a59cd4caa14ba0f3a61700addff82354e", 154_628_096),
                ModelFile("decoder.bin", "$NPU_URL/decoder.bin", "4d35145713eb9c5d1aebfbf5a7843c30eee259e331b0763f20442c5a4d654d0c", 2_179_072),
                ModelFile("joiner.bin", "$NPU_URL/joiner.bin", "1a089ae557b2321812a7dd3bede4346d8ee9ad7bc7d655a00a266364e856b0b9", 1_601_536),
                ModelFile("tokens.txt", "$NPU_URL/tokens.txt", "e4ebb5e72a6aeef47437a55fa2308ebbedb7c51c557de7a89bf965c23ea9af4a", 17_086),
            ),
            engine = Engine.QNN,
        )

        // The same checkpoint compiled ahead for the Snapdragon 8 Elite's NPU for LiteRT 2.4.1 (QAIRT 2.52, litert-torch,
        // 2026-11-30), published by hen (2026-12-01): hencohen83/zipformer2-66m-streaming-he-litert-sm8750, at its first
        // upload.
        private const val LITERT_NPU_URL = "https://huggingface.co/hencohen83/zipformer2-66m-streaming-he-litert-sm8750/resolve/c7b9eddef3dbe3ef477cf5e7fd74624e0531bbec"
        private fun npuFile(name: String, sha256: String, size: Long) = ModelFile(name, "$LITERT_NPU_URL/$name", sha256, size)
        val LITERT_NPU = Model(
            "ivrit-zipformer2-66m-streaming-litert-npu-sm8750",
            listOf(
                npuFile("encoder.tflite", "87fd6d5ac2cdaee5cf2b2837a8e2c50bf5a7df6df0c0cb01dc3d1edb16a815d7", 152_220_560),
                npuFile("decoder.tflite", "29ea50cbab09d8daf9650d5875c8234fbe39b0c31ab46a6b929ac9fdfae64c47", 2_184_688),
                npuFile("joiner.tflite", "ba0cff59547d9c151e04fe1192aa7a65661771a4ed1762ad09f57e7a30116410", 1_607_136),
                ModelFile("tokens.txt", "$LITERT_NPU_URL/tokens.txt", "e4ebb5e72a6aeef47437a55fa2308ebbedb7c51c557de7a89bf965c23ea9af4a", 17_086),
            ),
            engine = Engine.LITERT_NPU,
        )
    }
}
