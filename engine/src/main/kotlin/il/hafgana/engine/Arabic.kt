package il.hafgana.engine

/**
 * Reads Arabic posts by replacing the few words that matter (arabic.tsv) with their Hebrew counterparts, so that one set of rules
 * serves both languages. Words that are not listed stay as they are and match nothing.
 */
internal object Arabic {
    private val letters = Regex("[\\u0621-\\u064A]{3}")
    private val marks = Regex("[\\u064B-\\u065F\\u0670\\u0640]")

    fun isArabic(s: String) = letters.containsMatchIn(s)

    private fun fold(s: String) = s.replace(marks, "").replace(Regex("[أإآٱ]"), "ا").replace('ى', 'ي').replace('ة', 'ه').replace('ؤ', 'و').replace('ئ', 'ي')
        .map { if (it in '٠'..'٩') '0' + (it - '٠') else it }.joinToString("")

    private class Word(val core: String, pattern: String, val hebrew: String) { val regex by lazy { Regex(pattern) } }

    private val words: List<Word> by lazy {
        Places.resource("arabic.tsv").lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.flatMap { l ->
            val c = l.split('\t')
            val place = if (c[0] == "word") null else Places[c[0]] ?: return@flatMap emptyList<Word>()
            c[1].split('|').map { a ->
                val name = fold(a)
                // و "and", ب "in", ل "to", ال "the" are written together with the word, as in Hebrew.
                if (place == null) Word(name, "(?<![\\u0621-\\u064A])و?(?:ال|ب|ل|لل|بال)?${Regex.escape(name)}(?![\\u0621-\\u064A])", " ${c[2]} ")
                else Word(name, "(?<![\\u0621-\\u064A])(?:(?:في|امام|قرب|عند) (?:مدينه |قريه |بلده )?|و?ب)?${Regex.escape(name)}(?![\\u0621-\\u064A])", " " + (if (place.kind == "city") "ב" else "") + place.he + " ")
            }
        }.sortedByDescending { it.core.length }.toList()
    }

    fun translate(s: String): String {
        if (!isArabic(s)) return s
        var t = fold(s)
        for (w in words) if (w.core in t) t = w.regex.replace(t, Regex.escapeReplacement(w.hebrew))
        return t.replace(Regex("[ \\t]+"), " ").trim()
    }
}
