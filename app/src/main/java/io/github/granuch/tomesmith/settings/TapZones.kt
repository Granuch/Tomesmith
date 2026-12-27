package io.github.granuch.tomesmith.settings

/** What a tap on the page can do. [step] is not null when it turns the page. Stored by name. */
enum class TapAction(val step: Int? = null) { NEXT_PAGE(1), PREVIOUS_PAGE(-1), MENU, BOOKMARK, CONTENTS, SEARCH, NEXT_CHAPTER, PREVIOUS_CHAPTER, BACK, NOTHING }

/** Ready ways to divide the page, and [OWN] for the one that the user has made. Stored by name. */
enum class TapLayout { SIDES, ONE_HAND, ABOVE_AND_BELOW, OWN }

/** What a tap does and whether it was in the middle, where words are and not only the edge of the page. */
data class TapTarget(val action: TapAction, val inMiddle: Boolean) {
    /** A quote opens in the middle, as always, and elsewhere only where a tap would not turn the page. */
    val opensQuotes: Boolean get() = inMiddle || action.step == null

    /** Such a tap may still become a double tap, which enlarges a finished page. Turning must not wait for that. */
    val waits: Boolean get() = action.step == null
}

/**
 * What a tap on each part of the page does, the same for all books. The page has nine parts, counted in rows from the top
 * left. One of them always opens the menu, because without it nobody would find the way back to these settings.
 */
data class TapZones(val layout: TapLayout = TapLayout.SIDES, val own: List<TapAction> = OWN) {
    val actions: List<TapAction> get() = actionsOf(layout)

    fun actionsOf(layout: TapLayout): List<TapAction> = when (layout) {
        TapLayout.SIDES -> SIDES
        TapLayout.ONE_HAND -> ONE_HAND
        TapLayout.ABOVE_AND_BELOW -> ABOVE_AND_BELOW
        TapLayout.OWN -> own
    }

    /** Whether the own [part] is the only one that opens the menu, so that it cannot do anything else. */
    fun isOnlyMenu(part: Int): Boolean = own[part] == TapAction.MENU && own.count { it == TapAction.MENU } == 1

    /** Gives the own [part] another [action]. The last part with the menu stays as it is. */
    fun with(part: Int, action: TapAction): TapZones = if (isOnlyMenu(part)) this else copy(own = own.mapIndexed { i, old -> if (i == part) action else old })

    /** The part at this place of a page. [mirrored] is true when the next page is on the left, as in a manga. */
    fun at(x: Float, y: Float, width: Int, height: Int, mirrored: Boolean = false): TapTarget {
        val side = if (x < width * EDGE) 0 else if (x > width * (1 - EDGE)) 2 else 1
        val row = if (y < height / 3f) 0 else if (y > height * 2 / 3f) 2 else 1
        return TapTarget(actions[row * 3 + if (mirrored) 2 - side else side], inMiddle = side == 1)
    }

    /** One line of text for the settings and the backup. */
    fun encode(): String = "${layout.name}:${own.joinToString(",")}"

    companion object {
        /** How much of the width the parts at the left and at the right have. */
        const val EDGE = 0.3f

        private val P = TapAction.PREVIOUS_PAGE
        private val N = TapAction.NEXT_PAGE
        private val M = TapAction.MENU
        private val SIDES = listOf(P, M, N, P, M, N, P, M, N)
        private val ONE_HAND = listOf(P, M, N, N, N, N, N, N, N)
        private val ABOVE_AND_BELOW = listOf(P, P, P, N, M, N, N, N, N)

        /** Where somebody begins who makes an own one. */
        private val OWN = listOf(P, TapAction.CONTENTS, TapAction.BOOKMARK, P, M, N, N, N, N)

        /** What is unknown, for example from a newer version, does nothing. What cannot be used is as at the beginning. */
        fun decode(text: String?): TapZones {
            val layout = TapLayout.entries.find { it.name == text?.substringBefore(':') } ?: TapLayout.SIDES
            val own = text?.substringAfter(':', "").orEmpty().split(',').map { name -> TapAction.entries.find { it.name == name } ?: TapAction.NOTHING }
            if (own.size != OWN.size) return TapZones(layout)
            return TapZones(layout, if (M in own) own else own.mapIndexed { i, action -> if (i == own.size / 2) M else action })
        }
    }
}
