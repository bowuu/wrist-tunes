package io.github.wristtunes.ui.util

import java.util.Locale

data class AlphabetJumpTarget(
    val label: String,
    val itemIndex: Int
)

/**
 * Computes compact A–Z quick-jump anchors for long watch lists (20k+ track libraries).
 */
object AlphabetIndexer {
    const val MIN_ITEMS_FOR_JUMP = 25

    fun letterFor(title: String): String {
        val first = title.trim().firstOrNull() ?: return "#"
        return if (first.isLetter()) {
            first.uppercaseChar().toString()
        } else {
            "#"
        }
    }

    fun buildTargets(
        titles: List<String>,
        headerOffset: Int = 0
    ): List<AlphabetJumpTarget> {
        val firstIndexByLetter = LinkedHashMap<String, Int>()
        titles.forEachIndexed { idx, title ->
            val letter = letterFor(title)
            if (letter !in firstIndexByLetter) {
                firstIndexByLetter[letter] = idx + headerOffset
            }
        }
        return firstIndexByLetter.entries
            .sortedWith(
                compareBy<Map.Entry<String, Int>> { if (it.key == "#") 1 else 0 }
                    .thenBy { it.key.uppercase(Locale.ROOT) }
            )
            .map { (letter, idx) -> AlphabetJumpTarget(label = letter, itemIndex = idx) }
    }
}
