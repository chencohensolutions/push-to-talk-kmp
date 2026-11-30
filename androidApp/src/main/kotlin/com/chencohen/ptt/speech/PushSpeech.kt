package com.chencohen.ptt.speech

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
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
 * a text message"): ivrit.ai's Zipformer2 66M streaming Hebrew model (CC-BY-4.0, by Yakov Kolani), fed the whole push
 * at once, with Talk's own features, chunks and greedy search (ZipformerTranscriber, sharedLogic). On the Snapdragon
 * 8 Elite (SM8750, the S25) its NPU build runs on Qualcomm's QNN directly (QnnTransducer); anywhere else, or once the
 * NPU failed to load here, LiteRT from Play services runs its CPU build (LiteRtTransducer; hen: "support cpu for
 * phones without Qualcomm"). No onnxruntime. The model downloads once, on Wi-Fi, from its publisher at a pinned
 * commit, checked against its sha256; nothing is sent anywhere else.
 */
class PushSpeech(private val context: Context) : SpeechToText {
    private class ModelFile(val name: String, val url: String, val sha256: String, val size: Long)
    private class Model(val id: String, val files: List<ModelFile>, val npu: Boolean)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val prefs = context.getSharedPreferences("push_speech", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private var graphs: TransducerGraphs? = null
    private var transcriber: ZipformerTranscriber? = null
    private var loaded: Model? = null
    private var unload: Job? = null
    private var downloading: Job? = null

    private val onNpuChip: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Build.SOC_MODEL == NPU_CHIP
    private val npuFailed: Boolean get() = prefs.getBoolean(KEY_NPU_FAILED, false)

    /** Debug builds: NPU or CPU by hand (DebugTriggers, comparing them); null: this phone's choice. */
    var forced: Boolean? = null

    /** The model for this phone: the NPU's on its chip until it failed there, else the CPU's. */
    private fun model(): Model = forced?.let { if (it) NPU else CPU } ?: if (onNpuChip && !npuFailed) NPU else CPU

    private fun dir(model: Model) = File(context.noBackupFilesDir, "speech/${model.id}")

    private fun downloaded(model: Model) = model.files.all { File(dir(model), it.name).length() == it.size }

    private fun unmetered(): Boolean = runCatching {
        val c = context.getSystemService(ConnectivityManager::class.java)
        c.getNetworkCapabilities(c.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    }.getOrDefault(false)

    /** Gets this phone's model in the background when it isn't here and the phone is on Wi-Fi. */
    fun prepare() {
        // The sherpa-onnx CPU build a first version downloaded (2026-11-30, 72 MB): not used any more.
        File(context.noBackupFilesDir, "speech/ivrit-zipformer2-66m-streaming").takeIf { it.exists() }?.deleteRecursively()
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
        transcribeSamples(samples)
    }

    /** [samples]: 16 kHz, -1..1. */
    suspend fun transcribeSamples(samples: FloatArray): Spoken? = withContext(Dispatchers.Default) {
        lock.withLock {
            val graphs = graphs() ?: return@withLock null
            val started = System.currentTimeMillis()
            try {
                val tokens = transcriber!!.transcribe(graphs, samples)
                val spoken = SpokenWords.of(tokens)
                Log.i(TAG, "${samples.size * 1000L / SAMPLE_RATE} ms written out in ${System.currentTimeMillis() - started} ms on ${loaded?.id}: ${spoken.starts.size} words")
                spoken
            } catch (e: Exception) {
                Log.w(TAG, "not written out on ${loaded?.id}", e)
                null
            } finally {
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

    /** The loaded graphs, loading them (and, from the NPU that fails, the CPU's) as needed; null: no model yet. */
    private fun graphs(): TransducerGraphs? {
        graphs?.let { return it }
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
            if (downloaded(CPU)) runCatching { load(CPU) }.onFailure { Log.w(TAG, "${CPU.id} didn't load", it) }.getOrNull() else {
                prepare()
                null
            }
        }
    }

    private fun load(model: Model): TransducerGraphs {
        val dir = dir(model)
        val g = if (model.npu) {
            val libDir = context.applicationInfo.nativeLibraryDir
            Os.setenv("ADSP_LIBRARY_PATH", "$libDir;/vendor/dsp/cdsp;/vendor/lib/rfsa/adsp;/system/lib/rfsa/adsp;/dsp", true)
            QnnTransducer(libDir, dir)
        } else {
            check(LiteRtSpeechDetector.available) { "no LiteRT in Play services" }
            LiteRtTransducer.open(dir)
        }
        transcriber = ZipformerTranscriber(ZipformerTranscriber.tokens(File(dir, "tokens.txt").readText()))
        graphs = g
        loaded = model
        Log.i(TAG, "${model.id} loaded")
        return g
    }

    /** The model stays loaded a while for the next push, then lets its memory go. */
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
        const val KEY_NPU_FAILED = "npu_failed"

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
