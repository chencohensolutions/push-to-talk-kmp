package com.chencohen.ptt.face

/**
 * The portrait's prompt with the person's own words (2026-12-14, hen: "yes, add the prompt box"; "but to keep the
 * composition with the face in the center somehow"). Their words go between the passport framing, which comes first
 * (CLIP weighs the first words most, and the canvas puts the face there), and the plain background and light after; a
 * long text is cut, word by word, so the whole prompt fits CLIP's 77 tokens. No words: the stored prompt, unchanged.
 */
object PortraitPrompt {
    const val FRAMING = "passport photo, head and shoulders portrait, front view, facing the camera, looking straight at the camera, head centered"
    const val BACKGROUND = "plain light grey studio background, even soft frontal light"

    /** The prompt for [words]; null when there are none (the stored one is used). [count]: the tokens a text takes. */
    fun of(words: String, count: (String) -> Int): String? {
        var w = words.replace(Regex("\\s+"), " ").trim().trim(',', '.', ' ')
        if (w.isEmpty()) return null
        while (true) {
            val prompt = "$FRAMING, $w, $BACKGROUND"
            if (count(prompt) <= ClipTokens.LENGTH || !w.contains(' ')) return prompt
            w = w.substringBeforeLast(' ').trim(',', ' ')
        }
    }
}
