package com.chencohen.ptt.face

/**
 * The portrait's prompt, the whole of it the person's to edit (2026-12-15, hen: "i want to be able to edit the whole
 * prompt"): encoded on the phone as written, cut word by word from the end so it fits CLIP's 77 tokens.
 */
object PortraitPrompt {
    /**
     * The boxes' first text (2026-12-15, hen: "make the default prompt \"cartoon [gender (man/woman) according to user
     * gender] cute\"", the negative empty): by the user's own gender (Gender, Settings › Profile); not set, "person".
     */
    fun firstFor(gender: Int): String = "cartoon ${com.chencohen.ptt.messaging.Gender.pick(gender, "man", "woman", "person")} cute"
    const val NEGATIVE = ""

    /**
     * The prompt the downloaded embeddings were made from (assets/prompts/person_cond.f16, person_uncond.f16): drawn with
     * only when the text encoder can't be had. The things to avoid as far as CLIP read them: the stored text went on with
     * "deformed, wrinkles, harsh skin", past the 77 tokens.
     */
    const val STORED_PROMPT = "passport photo, head and shoulders portrait, front view, facing the camera, looking straight at the camera, " +
        "head centered, neck and top of the shoulders visible, plain simple crew-neck t-shirt, a person, plain light grey studio " +
        "background, even soft frontal light, subtle 3d render"
    const val STORED_NEGATIVE = "room, interior, furniture, objects, window, plants, hand, fingers, collar flap, shirt collar, scarf, " +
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
