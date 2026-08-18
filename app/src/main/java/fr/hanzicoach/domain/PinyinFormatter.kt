package fr.hanzicoach.domain

object PinyinFormatter {
    private val syllable = Regex("([A-Za-züÜvV:]+)([1-5])")
    private val marks = mapOf(
        'a' to "aāáǎà", 'e' to "eēéěè", 'i' to "iīíǐì",
        'o' to "oōóǒò", 'u' to "uūúǔù", 'ü' to "üǖǘǚǜ"
    )

    fun display(value: String): String = syllable.replace(value.replace("u:", "ü").replace('v', 'ü')) { match ->
        val letters = match.groupValues[1]
        val tone = match.groupValues[2].toInt()
        if (tone == 5) return@replace letters
        val lower = letters.lowercase()
        val index = when {
            'a' in lower -> lower.indexOf('a')
            'e' in lower -> lower.indexOf('e')
            "ou" in lower -> lower.indexOf('o')
            else -> lower.indexOfLast { it in "iouü" }
        }
        if (index < 0) letters else letters.replaceRange(index, index + 1, marks[lower[index]]!![tone].toString())
    }
}
