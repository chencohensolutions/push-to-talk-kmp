package com.chencohen.ptt.face

/**
 * CLIP's tokenizer (byte-level BPE, as transformers' CLIPTokenizer without ftfy), for the portrait's prompt box
 * (2026-12-14, hen: "yes, add the prompt box"). Built from merges.txt alone: CLIP's vocabulary is the 256 byte
 * characters, the same with "</w>", the merges joined, then the two special tokens, in that order.
 */
class ClipTokens(merges: List<String>) {
    private val ranks = HashMap<Pair<String, String>, Int>()
    private val vocab = HashMap<String, Int>()
    private val cache = HashMap<String, List<Int>>()

    init {
        // In bytes_to_unicode()'s order: the printable bytes first, then the rest.
        val bytes = vocabChars
        val used = merges.dropWhile { it.startsWith("#version") }.take(MERGES)
        var id = 0
        for (c in bytes) vocab[c.toString()] = id++
        for (c in bytes) vocab["$c</w>"] = id++
        for ((rank, line) in used.withIndex()) {
            val (a, b) = line.split(' ')
            ranks[a to b] = rank
            vocab[a + b] = id++
        }
        vocab[START] = id++
        vocab[END] = id
    }

    /** [text] as CLIP's [LENGTH] ids: start, the text's tokens (cut to fit), end, then end again as padding. */
    fun ids(text: String): IntArray {
        val clean = text.replace(Regex("\\s+"), " ").trim().lowercase()
        val out = ArrayList<Int>()
        out += START_ID
        for (m in PATTERN.findAll(clean)) {
            val piece = m.value.encodeToByteArray().joinToString("") { byteChars[it.toInt() and 0xff].toString() }
            out += bpe(piece)
            if (out.size >= LENGTH - 1) break
        }
        while (out.size > LENGTH - 1) out.removeAt(out.size - 1)
        out += END_ID
        while (out.size < LENGTH) out += END_ID
        return out.toIntArray()
    }

    /** How many of [LENGTH] ids [text] takes, start and end included. */
    fun count(text: String): Int {
        val clean = text.replace(Regex("\\s+"), " ").trim().lowercase()
        var n = 2
        for (m in PATTERN.findAll(clean)) n += bpe(m.value.encodeToByteArray().joinToString("") { byteChars[it.toInt() and 0xff].toString() }).size
        return n
    }

    private fun bpe(token: String): List<Int> = cache.getOrPut(token) {
        if (token.isEmpty()) return@getOrPut emptyList()
        var word = token.map { it.toString() }.toMutableList()
        word[word.size - 1] = word.last() + "</w>"
        while (word.size > 1) {
            var best = -1
            var bestRank = Int.MAX_VALUE
            for (i in 0 until word.size - 1) {
                val r = ranks[word[i] to word[i + 1]] ?: continue
                if (r < bestRank) { bestRank = r; best = i }
            }
            if (best < 0) break
            val a = word[best]; val b = word[best + 1]
            // Every place this pair stands, left to right, as CLIP's bpe() does.
            val next = ArrayList<String>(word.size)
            var i = 0
            while (i < word.size) {
                if (i < word.size - 1 && word[i] == a && word[i + 1] == b) { next += a + b; i += 2 } else { next += word[i]; i++ }
            }
            word = next
        }
        word.map { vocab[it] ?: END_ID }
    }

    companion object {
        const val LENGTH = 77
        const val START_ID = 49406
        const val END_ID = 49407
        private const val START = "<|startoftext|>"
        private const val END = "<|endoftext|>"
        /** CLIPTokenizer keeps merges.txt's first 49152 - 256 - 2 lines after its header. */
        private const val MERGES = 49152 - 256 - 2

        private val PATTERN = Regex(
            "<\\|startoftext\\|>|<\\|endoftext\\|>|'s|'t|'re|'ve|'m|'ll|'d|[\\p{L}]+|[\\p{N}]|[^\\s\\p{L}\\p{N}]+",
            RegexOption.IGNORE_CASE,
        )

        /** GPT-2's bytes as printable characters, by byte, and in the vocabulary's order. */
        internal lateinit var vocabChars: List<Char>
        internal val byteChars: CharArray = run {
            val bs = ArrayList<Int>()
            bs += ('!'.code..'~'.code); bs += ('¡'.code..'¬'.code); bs += ('®'.code..'ÿ'.code)
            val cs = bs.toMutableList()
            var n = 0
            for (b in 0 until 256) if (b !in bs) { bs += b; cs += 256 + n; n++ }
            val out = CharArray(256)
            for ((i, b) in bs.withIndex()) out[b] = cs[i].toChar()
            vocabChars = cs.map { it.toChar() }
            out
        }
    }
}
