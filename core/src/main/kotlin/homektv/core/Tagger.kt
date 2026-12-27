package homektv.core

/**
 * YouTube has no "karaoke version" category, so the only signal is what the uploader wrote in
 * the title. These tags are hints shown next to a result; they never filter anything.
 */
object Tagger {
    const val BACKING = "伴奏"
    const val KTV = "KTV"
    const val ORIGINAL = "原唱"

    private val backingWords = listOf("伴奏", "伴唱", "karaoke", "instrumental", "去人声", "去人聲", "消音", "カラオケ", "off vocal", "純音樂", "纯音乐")
    private val ktvWords = listOf("ktv", "卡拉ok", "卡拉 ok")
    private val originalWords = listOf("official", "官方", " mv", "mv ", "(mv)", "music video", "原唱", "完整版mv")

    fun tag(title: String): String {
        val t = " ${title.lowercase()} "
        return when {
            backingWords.any { it in t } -> BACKING
            ktvWords.any { it in t } -> KTV
            originalWords.any { it in t } -> ORIGINAL
            else -> ""
        }
    }

    /**
     * The three buttons under the search box are search keywords, not filters: picking 伴奏
     * searches for "<what was typed> 伴奏". The keyword is not repeated if already typed.
     */
    fun buildQuery(input: String, mode: String): String {
        val q = input.trim().replace(Regex("\\s+"), " ")
        // English-language songs are uploaded with English labels; "伴奏" finds almost nothing.
        val chinese = q.any { it.code > 0x2E7F }
        val keyword = when (mode) {
            BACKING -> if (chinese) "伴奏" else "karaoke"
            KTV -> if (chinese) "KTV" else "karaoke"
            ORIGINAL -> if (chinese) "原唱" else "official"
            else -> ""
        }
        return if (keyword.isEmpty() || q.contains(keyword, ignoreCase = true)) q else "$q $keyword"
    }
}
