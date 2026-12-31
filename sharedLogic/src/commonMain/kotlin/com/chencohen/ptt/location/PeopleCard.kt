package com.chencohen.ptt.location

/**
 * The full map's card (2026-12-31, hen: "the list of participants panel is too big, how will it look in a group chat?", and chose
 * "A. Faces in a row"; docs/screens/location.md, "The card"): everyone in the chat as a row of faces, one line for the one chosen, and round
 * buttons at its end. As high for two people as for twenty.
 */
data class PeopleCard(val faces: List<CardFace>, val chosen: ChosenPerson, val buttons: List<CardAction>) {
    companion object {
        /**
         * [wanted]: the face tapped last ("" me); null, or gone from the chat: the nearest who shares, or me when nobody else does.
         * [canMeet], [share]: whether Meet stands there, and which of Stop and Start sharing.
         */
        fun of(view: LocationMapView, wanted: String?, canMeet: Boolean, share: ShareButton): PeopleCard {
            val person = view.people.firstOrNull { it.user == (wanted ?: view.chosen ?: "") } ?: view.people.firstOrNull { it.user == view.chosen } ?: view.people.last()
            val toward = view.toward?.takeIf { it.user == person.user }
            return PeopleCard(
                view.people.map { CardFace(it.user, FaceLabel.of(it), it.path, chosen = it.user == person.user) },
                ChosenPerson(person.user, person.away, toward?.bearing, person.line, person.exact, toward?.closing ?: Closing.Now(Closing.Kind.NEITHER, null)),
                listOfNotNull(
                    // To the one chosen; with me chosen, back to an old place of mine that the map was opened from.
                    CardAction.NAVIGATE.takeIf { view.target != null && person.user == (view.chosen ?: "") },
                    CardAction.MEET.takeIf { canMeet },
                    when (share) {
                        ShareButton.STOP -> CardAction.STOP
                        ShareButton.START -> CardAction.START
                        ShareButton.STARTING -> CardAction.STARTING
                        ShareButton.NONE -> null
                    },
                ),
            )
        }
    }
}

/** A face in the card's row. */
data class CardFace(
    /** "" me. */
    val user: String,
    val label: FaceLabel,
    /** Whether their path is drawn: off, the ring in its colour is dashed; null: they have none. */
    val path: Boolean?,
    val chosen: Boolean,
)

/** The short line under a face. */
sealed interface FaceLabel {
    data object Me : FaceLabel

    /** "400 m", from me. */
    data class Away(val away: HowFar) : FaceLabel

    /** Their name: they share, but where I am isn't known, so neither is how far. */
    data object Name : FaceLabel
    data object NotSharing : FaceLabel

    companion object {
        fun of(person: MapPerson): FaceLabel = when {
            person.user.isEmpty() -> Me
            person.away != null -> Away(person.away)
            person.place != null -> Name
            else -> NotSharing
        }
    }
}

/** The line under the faces: "Sharon · 400 m", and beneath it "38 km/h west · ± 8 m · getting closer · about 4 min", as much of it as fits. */
data class ChosenPerson(
    /** "" me. */
    val user: String,
    val away: HowFar?,
    /** Of the arrow, from north; null: no arrow. */
    val bearing: Float?,
    val line: PersonLine,
    val exact: HowExact?,
    val closing: Closing.Now,
)

/** The round buttons at its end, in this order. */
enum class CardAction { NAVIGATE, MEET, STOP, START, STARTING }

/** What of [ChosenPerson]'s second line stays where not all of it fits: the most first. How exact it is stays longest. */
enum class ChosenWords(val heading: Boolean, val closing: Boolean, val minutes: Boolean) {
    ALL(true, true, true),
    NO_MINUTES(true, true, false),
    NO_CLOSING(true, false, false),

    /** On two lines when it still is too wide. */
    LEAST(false, false, false);

    companion object {
        /** The first one [wide] says fits [width]. */
        fun of(width: Float, wide: (ChosenWords) -> Float): ChosenWords = entries.firstOrNull { wide(it) <= width } ?: LEAST
    }
}
