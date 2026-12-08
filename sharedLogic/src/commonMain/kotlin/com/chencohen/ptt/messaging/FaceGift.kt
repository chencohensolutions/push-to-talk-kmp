package com.chencohen.ptt.messaging

/**
 * A face made for someone else (2026-12-07, hen: "i want a way to set someone elses face if he hasn't generated one.
 * it should update his app face, he can remove it if he wants and i could set it again. its only for helping them use
 * faces"; Fable's mock, /contact-face/, "Build as mocked"). A paired contact draws a face from a photo of a user who
 * has none and sends it (FaceGiftContent); the user's phone takes it as their own picture and shares it with their
 * contacts and groups, as if they had made it. They are told in the chat, can remove it or make their own, and can turn
 * Let contacts make me a face off. A face they made themselves is never replaced; the one who made a face may send
 * another. The rules both apps draw are here.
 */
object FaceGift {
    /** [TextMessage.faceGift]: mine, a face I made for them. */
    const val SENT = 1

    /** Theirs: their face became this user's picture; the card offers Keep it and Change or remove. */
    const val TAKEN = 2

    /** Theirs: taken, and Keep it was pressed (the card stays, without its buttons). */
    const val KEPT = 3

    /** Theirs: not taken, this user has their own face (or another contact's) or the switch is off. */
    const val NOT_TAKEN = 4

    /** What a contact's page offers about their face (the maker's side). */
    enum class Offer {
        /** Nothing: not paired, blocked, or they have a face of their own (or another contact's). */
        NONE,

        /** "Dana has no face yet": Make a face for Dana. */
        MAKE,

        /** Sent, and their phone hasn't answered yet: "Sent. Waiting for Dana's phone", with Make another. */
        WAITING,

        /** Their face is the one this user made: "You made Dana's face", with Make another. */
        MADE,

        /** They removed the face this user made: "Dana removed the face you made", with Make another face. */
        REMOVED,

        /** They have none and turned the switch off: "Dana keeps her letter", no button. */
        OFF,
    }

    /**
     * What [contact]'s page offers, for this user [me]; [hasFace]: a picture of theirs is on this phone. A face they
     * have that this user didn't make can't be made over (2026-12-08, hen: "don't allow to set face for someone which
     * already have a face that you didn't set"), even when only its id is here yet.
     */
    fun offer(contact: Contact, me: String, hasFace: Boolean): Offer = when {
        !contact.paired || contact.blocked || me.isEmpty() -> Offer.NONE
        hasFace || contact.theirPictureId != null -> if (contact.theirFaceMadeBy == me) Offer.MADE else Offer.NONE
        contact.faceGiftAt > 0 -> Offer.WAITING
        contact.theirFaceGiftsOff -> Offer.OFF
        contact.theirFaceRemovedFrom == me -> Offer.REMOVED
        else -> Offer.MAKE
    }

    /**
     * Whether this user's phone takes a face [from] made: the switch on, and no picture here, or one [from] made
     * ([madeBy]: who made the one here, "" their own; [hasFace]: a picture is here).
     */
    /** Whether this user [me] may send [contact] a face: the page offers to make one. */
    fun mayMake(contact: Contact, me: String, hasFace: Boolean): Boolean = offer(contact, me, hasFace) !in setOf(Offer.NONE, Offer.OFF)

    fun takes(from: String, hasFace: Boolean, madeBy: String, giftsOff: Boolean): Boolean =
        !giftsOff && from.isNotEmpty() && (!hasFace || madeBy == from)
}

/** This user's own face as the screens show it: who made it ([madeBy], null their own or none) and the switch. */
data class MyFace(val madeBy: String? = null, val giftsOff: Boolean = false)
