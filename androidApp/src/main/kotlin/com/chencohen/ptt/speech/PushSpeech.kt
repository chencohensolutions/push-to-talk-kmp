package com.chencohen.ptt.speech

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.system.Os
import android.util.Log
import com.chencohen.ptt.talk.SpeechDownsample
import com.chencohen.ptt.talk.OpusDecoder
import com.chencohen.ptt.talk.SpeechToText
import com.chencohen.ptt.talk.Spoken
import com.chencohen.ptt.talk.SpokenWords
import com.chencohen.ptt.talk.TimedToken
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.QnnConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL
import java.security.MessageDigest

/**
 * My pushes written out on this phone (2026-11-30, hen: "make my voice speech to text so ignored voices i send turn into
 * a text message"), as hen's Audio Logs app does it (transcriptor-kmp, "did it best with zipformer npu"): ivrit.ai's
 * Zipformer2 66M streaming Hebrew model (CC-BY-4.0, by Yakov Kolani) on sherpa-onnx, fed the whole push at once. On
 * the Snapdragon 8 Elite (SM8750, the S25) its NPU build runs on Qualcomm's QNN; anywhere else, or if the NPU fails to
 * load once, the int8 build on the CPU. The model downloads once, on Wi-Fi, from its publisher at a pinned commit,
 * checked against its sha256; nothing is sent anywhere else.
 */
class PushSpeech(private val context: Context) : SpeechToText {
    private class ModelFile(val name: String, val url: String, val sha256: String, val size: Long)
    private class Model(val id: String, val files: List<ModelFile>, val npu: Boolean)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val prefs = context.getSharedPreferences("push_speech", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private var recognizer: OnlineRecognizer? = null
    private var loaded: Model? = null
    private var unload: Job? = null
    private var downloading: Job? = null

    private val onNpuChip: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Build.SOC_MODEL == NPU_CHIP
    private val npuFailed: Boolean get() = prefs.getBoolean(KEY_NPU_FAILED, false)

    /** The model for this phone: the NPU's on its chip until it failed there, else the CPU's. */
    private fun model(): Model = if (onNpuChip && !npuFailed) NPU else CPU

    private fun dir(model: Model) = File(context.noBackupFilesDir, "speech/${model.id}")

    private fun downloaded(model: Model) = model.files.all { File(dir(model), it.name).length() == it.size }

    private fun unmetered(): Boolean = runCatching {
        val c = context.getSystemService(ConnectivityManager::class.java)
        c.getNetworkCapabilities(c.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    }.getOrDefault(false)

    /** Gets this phone's model in the background when it isn't here and the phone is on Wi-Fi. */
    fun prepare() {
        val model = model()
        if (downloaded(model) || !unmetered() || downloading?.isActive == true) return
        downloading = scope.launch {
            runCatching { download(model) }.onFailure { Log.w(TAG, "${model.id} not downloaded", it) }
        }
    }

    private fun download(model: Model) {
        val dir = dir(model).apply { mkdirs() }
        for (f in model.files) {
            val out = File(dir, f.name)
            if (out.length() == f.size) continue
            val part = File(dir, f.name + ".part")
            val digest = MessageDigest.getInstance("SHA-256")
            URL(f.url).openStream().use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        digest.update(buffer, 0, n)
                        output.write(buffer, 0, n)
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
        lock.withLock {
            val recognizer = recognizer() ?: return@withLock null
            val started = System.currentTimeMillis()
            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(samples, SAMPLE_RATE)
                // A chunk and a half of quiet pushes the last words through the model.
                stream.acceptWaveform(FloatArray(SAMPLE_RATE * 3 / 2), SAMPLE_RATE)
                stream.inputFinished()
                while (recognizer.isReady(stream)) recognizer.decode(stream)
                val result = recognizer.getResult(stream)
                val tokens = result.tokens.zip(result.timestamps.toList()).map { (t, s) -> TimedToken(t, s) }
                val spoken = SpokenWords.of(tokens)
                Log.i(TAG, "${samples.size * 1000L / SAMPLE_RATE} ms written out in ${System.currentTimeMillis() - started} ms on ${loaded?.id}: ${spoken.starts.size} words")
                spoken
            } finally {
                stream.release()
                unloadLater()
            }
        }
    }

    /** The push's voice as the model takes it, or null when it can't be decoded. */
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

    /** The loaded recognizer, loading it (and, from the NPU that fails, the CPU's) as needed; null: no model yet. */
    private fun recognizer(): OnlineRecognizer? {
        recognizer?.let { return it }
        val model = model()
        if (!downloaded(model)) {
            prepare()
            return null
        }
        return try {
            load(model)
        } catch (e: Throwable) {
            if (!model.npu) {
                Log.w(TAG, "${model.id} didn't load", e)
                return null
            }
            // Once on this phone: the CPU's build from now on.
            Log.w(TAG, "the NPU build didn't load: the CPU's from now on", e)
            prefs.edit().putBoolean(KEY_NPU_FAILED, true).apply()
            if (downloaded(CPU)) runCatching { load(CPU) }.getOrNull() else {
                prepare()
                null
            }
        }
    }

    private fun load(model: Model): OnlineRecognizer {
        val dir = dir(model)
        val libDir = context.applicationInfo.nativeLibraryDir
        if (model.npu) Os.setenv("ADSP_LIBRARY_PATH", "$libDir;/vendor/dsp/cdsp;/vendor/lib/rfsa/adsp;/system/lib/rfsa/adsp;/dsp", true)
        val transducer = if (model.npu) {
            OnlineTransducerModelConfig(
                qnnConfig = QnnConfig(
                    backendLib = "$libDir/libQnnHtp.so",
                    contextBinary = listOf("encoder", "decoder", "joiner").joinToString(",") { File(dir, "$it.bin").path },
                    systemLib = "$libDir/libQnnSystem.so",
                ),
            )
        } else {
            OnlineTransducerModelConfig(
                encoder = File(dir, "encoder.int8.onnx").path,
                decoder = File(dir, "decoder.int8.onnx").path,
                joiner = File(dir, "joiner.int8.onnx").path,
            )
        }
        val r = OnlineRecognizer(
            config = OnlineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80, dither = 0f),
                modelConfig = OnlineModelConfig(
                    transducer = transducer,
                    tokens = File(dir, "tokens.txt").path,
                    numThreads = 2,
                    provider = if (model.npu) "qnn" else "cpu",
                    modelType = "zipformer2",
                ),
                enableEndpoint = false,
                decodingMethod = "greedy_search",
            ),
        )
        recognizer = r
        loaded = model
        Log.i(TAG, "${model.id} loaded")
        return r
    }

    /** The model stays loaded a while for the next push, then lets its memory go. */
    private fun unloadLater() {
        unload?.cancel()
        unload = scope.launch {
            delay(KEEP_LOADED_MS)
            lock.withLock {
                recognizer?.release()
                recognizer = null
                loaded = null
            }
        }
    }

    private companion object {
        const val TAG = "PushSpeech"
        const val SAMPLE_RATE = 16_000
        const val KEEP_LOADED_MS = 120_000L
        const val NPU_CHIP = "SM8750"
        const val KEY_NPU_FAILED = "npu_failed"

        // ivrit.ai's mirror of zipformer2-66m-streaming-he (CC-BY-4.0), int8, at a pinned commit (as Audio Logs).
        const val CPU_URL = "https://huggingface.co/ivrit-ai/zipformer2-66m-streaming-he/resolve/ee769a2a13b887f91572eec349458bfb0fe79e7a/sherpa-onnx"
        val CPU = Model(
            "ivrit-zipformer2-66m-streaming",
            listOf(
                ModelFile("encoder.int8.onnx", "$CPU_URL/encoder.int8.onnx", "6c6febcb74a09435315a1d872a6539f6e7fc2c333533f14c74edc0e85c49ffcd", 70_478_964),
                ModelFile("decoder.int8.onnx", "$CPU_URL/decoder.int8.onnx", "feb03e7c8aa761593a9284a6fa1e91259be3702de75f630062256c1a59c5a906", 1_049_105),
                ModelFile("joiner.int8.onnx", "$CPU_URL/joiner.int8.onnx", "1d2c6d8e6dabc5eb52de52e95718e9bdfbffbfe7ead3808fb5ffd74e83bd9cae", 771_805),
                ModelFile("tokens.txt", "$CPU_URL/tokens.txt", "e4ebb5e72a6aeef47437a55fa2308ebbedb7c51c557de7a89bf965c23ea9af4a", 17_086),
            ),
            npu = false,
        )

        // The same checkpoint compiled for the Snapdragon 8 Elite's NPU (QAIRT 2.40, 16-bit), published by hen for
        // Audio Logs (Nov 6, 2026).
        const val NPU_URL = "https://huggingface.co/hencohen83/zipformer2-66m-streaming-he-qnn-sm8750/resolve/284f0a333ca456ef9c4cac0c889c0b757355e13f"
        val NPU = Model(
            "ivrit-zipformer2-66m-streaming-npu-sm8750",
            listOf(
                ModelFile("encoder.bin", "$NPU_URL/encoder.bin", "f0bb5dea5abe4d07a81ee14a2b88004a59cd4caa14ba0f3a61700addff82354e", 154_628_096),
                ModelFile("decoder.bin", "$NPU_URL/decoder.bin", "4d35145713eb9c5d1aebfbf5a7843c30eee259e331b0763f20442c5a4d654d0c", 2_179_072),
                ModelFile("joiner.bin", "$NPU_URL/joiner.bin", "1a089ae557b2321812a7dd3bede4346d8ee9ad7bc7d655a00a266364e856b0b9", 1_601_536),
                ModelFile("tokens.txt", "$NPU_URL/tokens.txt", "e4ebb5e72a6aeef47437a55fa2308ebbedb7c51c557de7a89bf965c23ea9af4a", 17_086),
            ),
            npu = true,
        )
    }
}
