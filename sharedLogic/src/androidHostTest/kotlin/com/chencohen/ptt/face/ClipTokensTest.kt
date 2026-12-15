package com.chencohen.ptt.face

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/** ClipTokens against transformers' CLIPTokenizer (the face pipeline's, Yntec/DisneyPixarCartoon768), on its merges.txt. */
class ClipTokensTest {
    private val tokens = ClipTokens(javaClass.getResource("/clip/merges.txt")!!.readText().trim().split("\n"))

    private fun check(text: String, expected: IntArray) {
        val got = tokens.ids(text)
        assertEquals(ClipTokens.LENGTH, got.size)
        assertContentEquals(expected, got.copyOf(expected.size), text)
        assertEquals(ClipTokens.END_ID, got.last())
    }

    @Test fun aPrompt() = check(
        "passport photo, head centered, a woman with long red hair, pixar style",
        intArrayOf(49406, 14739, 1125, 267, 1375, 24584, 267, 320, 2308, 593, 1538, 736, 2225, 267, 27493, 1844, 49407, 49407),
    )

    @Test fun punctuationCaseAndDigits() = check(
        "Don't   PANIC: 3d-render's café 42!",
        intArrayOf(49406, 847, 713, 14124, 281, 274, 323, 268, 13024, 568, 15304, 275, 273, 256, 49407, 49407),
    )

    @Test fun hebrewAsBytes() = check(
        "שלום עולם",
        intArrayOf(49406, 147, 102, 147, 250, 147, 243, 147, 507, 147, 95, 147, 243, 147, 250, 147, 507, 49407),
    )

    @Test fun tooLongIsCut() {
        val ids = tokens.ids("red ".repeat(200))
        assertEquals(ClipTokens.LENGTH, ids.size)
        assertEquals(ClipTokens.START_ID, ids[0])
        assertEquals(ClipTokens.END_ID, ids[76])
        assertEquals(ids[1], ids[75])
    }
}

class PortraitPromptTest {
    private val tokens = ClipTokens(javaClass.getResource("/clip/merges.txt")!!.readText().trim().split("\n"))

    @Test fun noWordsNoPrompt() = assertEquals(null, PortraitPrompt.of("  ", tokens::count))

    @Test fun wordsGoBetweenTheFramingAndTheBackground() {
        val p = PortraitPrompt.of("pixar style, red hair", tokens::count)!!
        assertEquals("${PortraitPrompt.FRAMING}, pixar style, red hair, ${PortraitPrompt.BACKGROUND}", p)
    }

    @Test fun aLongTextIsCutToFit() {
        val p = PortraitPrompt.of("a pirate with a big hat ".repeat(20), tokens::count)!!
        kotlin.test.assertTrue(tokens.count(p) <= ClipTokens.LENGTH, "${tokens.count(p)} tokens")
        kotlin.test.assertTrue(p.startsWith(PortraitPrompt.FRAMING) && p.endsWith(PortraitPrompt.BACKGROUND))
    }
}
