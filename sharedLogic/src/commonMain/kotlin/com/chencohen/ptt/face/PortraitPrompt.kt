package com.chencohen.ptt.face

/**
 * The portrait's prompt, the whole of it the person's to edit (2026-12-15, hen: "i want to be able to edit the whole
 * prompt"): the box starts with the stored prompt and things to avoid, which the drawing uses as they are (their
 * embeddings are downloaded, so nothing is encoded); anything else is encoded on the phone, cut word by word from the end
 * so it fits CLIP's 77 tokens.
 */
object PortraitPrompt {
    /** The stored prompt (assets/prompts/person_cond.f16 is its embedding). */
    const val PROMPT = "passport photo, head and shoulders portrait, front view, facing the camera, looking straight at the camera, " +
        "head centered, neck and top of the shoulders visible, plain simple crew-neck t-shirt, a person, plain light grey studio " +
        "background, even soft frontal light, subtle 3d render"

    /**
     * The stored things to avoid (assets/prompts/person_uncond.f16), as far as CLIP read them: the stored text went on
     * with "deformed, wrinkles, harsh skin", past the 77 tokens, so those never counted.
     */
    const val NEGATIVE = "room, interior, furniture, objects, window, plants, hand, fingers, collar flap, shirt collar, scarf, " +
        "long neck, turned head, side view, looking away, tilted head, cropped head, dark background, shadow on background, " +
        "big eyes, exaggerated features, younger, smooth plastic skin, moustache, beard, mole, text, extra people, blurry"

    /** The same text with its spaces made single. */
    fun tidy(text: String): String = text.replace(Regex("\\s+"), " ").trim()

    /** [text] cut word by word from the end until [count] (the tokens a text takes) fits CLIP's 77; "" stays "". */
    fun fit(text: String, count: (String) -> Int): String {
        var t = tidy(text)
        while (t.contains(' ') && count(t) > ClipTokens.LENGTH) t = t.substringBeforeLast(' ').trimEnd(',', ' ')
        return t
    }
}
