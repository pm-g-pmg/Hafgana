package il.hafgana.engine

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class Place(val id: String, val en: String, val he: String, val names: List<String>, val lat: Double, val lon: Double, val kind: String, val cityId: String?)
data class PlaceHit(val place: Place, val range: IntRange, val prefixed: Boolean)

object Places {
    const val NATIONWIDE = "nationwide"

    val all: List<Place> = resource("places.tsv").lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.map { l ->
        val c = l.split('\t')
        val names = c[2].split('|').map(Text::normalize)
        Place(c[0], c[1], names[0], names, c[3].toDouble(), c[4].toDouble(), c[5], c.getOrNull(6)?.ifBlank { null })
    }.toList()
    private val byId = all.associateBy { it.id }
    val cities = all.filter { it.kind == "city" }.sortedBy { it.en }
    operator fun get(id: String?): Place? = byId[id]

    /** Hebrew names that are also ordinary words or first names: only accepted after "in/to/from". */
    private val ambiguous = setOf("מודיעין", "אריאל", "ערד", "אפרת", "יבנה", "גדרה", "שוהם", "חריש", "אלעד", "ביתר", "מבשרת", "אילת")
    /** "רחובות" also means streets and "שדרות" boulevard: the next word decides. */
    private val streetLike = setOf("רחובות", "שדרות")
    private const val NOT_STREET = "(?=\\s*(?:$|[,.:;!?)\\n-]|ו?ב?-?\\d|בשעה|היום|הערב|מחר|וב))"

    private val streets = Regex("(?<![א-ת])ה?ו?ש?(אלימות|אלימה|אלימות|והאלימות|שקט|רוחות|זעם|יצא|יצאו|יוצאים|יוצא|לצאת|נצא|צאו|ירדו|לרדת|התפרעויות|כאוס|אנרכיה|המונים|אנשים|העם|עולה|עולים|אש|דם|הולך|קורה|כולם|כולנו|כולן|נשארים|ממשיכים|להיות|נהיה|מפגן|ורציף|ענק|לחץ|לא רק|ביחד,|יחד)\\s+$")
    private val alsoStreets = Regex("^,? ?ו?ב?ה?(צמתים|כיכרות|גשרים)(?![א-ת])")

    /** Everyday short forms that are also surnames or parts of other names, so the words around them must fit. */
    private val short = listOf(
        Triple("ayalon", "ילון", "(?<![א-ת\"'])(ו?[בלמ]|(?<=(?:את|על|חוסמים|חסמו|נתיבי|ירדו) ))אי?ילון(?![א-ת\"'])|(?<![א-ת\"'])(ו?)אי?ילון(?=,? ?(?:דרום|צפון|לשני|לתנועה|ש?נחסמ?|ש?חסו|נפתח))"),
        Triple("habima", "הבימה", "(?<![א-ת\"'])(ו?[בלמ])הבימה(?![א-ת\"'])|(?<=\\| |^|\\n)()הבימה(?= ?(?:\\||ת\"א|תל))"),
        Triple("hashalom", "תחנת השלום", "(?<![א-ת\"'])(ו?[בלמ]?)תחנת השלום(?![א-ת\"'])"),
        Triple("savidor", "סבידור", "(?<![א-ת\"'])(ו?[בלמ]?)סבידור(?![א-ת\"'])"),
    )

    private class Name(val place: Place, pattern: String, val length: Int, /** Must occur for the pattern to match; checking it first saves most of the work. */ val core: String, val english: Boolean) {
        /** Built when the name first turns up; most names never do. */
        val regex by lazy { Regex(pattern) }
    }
    private val names: List<Name> = all.flatMap { p ->
        p.names.map { n ->
            val body = Regex.escape(n.replace('-', ' ')).replace(" ", "\\E[\\s-]+\\Q")
            val rx = when (n) {
                in ambiguous -> "(?<![א-ת\"'])(ו?[במל])$body(?![א-ת\"'])(?!\\s+(?:הצבאי|של|צבאי))"
                in streetLike -> "(?<![א-ת\"'])((?:ו?[במל])?)$body(?![א-ת\"'])$NOT_STREET"
                else -> "(?<![א-ת\"'])([ושכ]?[במלה]?)$body(?![א-ת\"'])"
            }
            Name(p, rx, n.length, n.replace('-', ' ').substringBefore(' '), false)
        } + p.en.substringBefore(" /").substringBefore(",").substringBefore(" (").let { Name(p, "(?i)(?<![a-z])((?:in |at |near )?)" + Regex.escape(it) + "(?![a-z])", p.en.length, it, true) }
    }.plus(short.mapNotNull { (id, core, rx) -> byId[id]?.let { Name(it, rx, core.length, core, false) } }).sortedByDescending { it.length }

    /** Finds places, longest name first, so that "צומת מודיעין" is never also read as the city. */
    fun find(text: String): List<PlaceHit> {
        val taken = BooleanArray(text.length)
        val hits = mutableListOf<PlaceHit>()
        val latin = text.any { it in 'a'..'z' || it in 'A'..'Z' }
        for (n in names) if (if (n.english) latin && text.contains(n.core, ignoreCase = true) else n.core in text) for (m in n.regex.findAll(text)) {
            if (m.range.any { taken[it] }) continue
            if (n.place.id == "shabbat_sq" && Regex("(פורסם|נמסר|אתר|כתב|דיווח|דווח)\\s+$").containsMatchIn(text.substring(0, m.range.first))) continue
            // "The violence in the streets", "people took to the streets" is not the city of Rehovot.
            if (n.place.id == "rehovot" && !n.english && (m.groupValues[1].endsWith("ל") || streets.containsMatchIn(text.substring((m.range.first - 30).coerceAtLeast(0), m.range.first)) || alsoStreets.containsMatchIn(text.substring(m.range.last + 1)))) continue
            m.range.forEach { taken[it] = true }
            // "ו" alone is only "and": in "ירושלים ונהריה חסומות" both names weigh the same.
            hits += PlaceHit(n.place, m.range, m.groupValues[1].any { it in "במלה" || it.isLetter() && it < 'א' } || n.place.kind != "city")
        }
        // "ברחובות, ראשון לציון ובירושלים": the preposition of the first name covers the whole list.
        val ordered = hits.sortedBy { it.range.first }.toMutableList()
        for (i in 1 until ordered.size) {
            val gap = text.substring(ordered[i - 1].range.last + 1, ordered[i].range.first)
            if (ordered[i - 1].prefixed && Regex("\\s*,?\\s*ו?").matches(gap)) ordered[i] = ordered[i].copy(prefixed = true)
        }
        return ordered
    }

    fun distanceKm(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
        val r = Math.PI / 180
        val h = sin((bLat - aLat) * r / 2).pow(2) + cos(aLat * r) * cos(bLat * r) * sin((bLon - aLon) * r / 2).pow(2)
        return 12742 * asin(sqrt(h))
    }

    internal fun resource(name: String): String =
        Places::class.java.getResourceAsStream("/$name")!!.bufferedReader().use { it.readText() }
}

object Text {
    private val marks = Regex("[\\u0591-\\u05BD\\u05BF-\\u05C7\\u200e\\u200f\\u202a-\\u202e\\u2066-\\u2069]")
    fun normalize(s: String) = s.replace(marks, "").replace(Regex("[״“”„]"), "\"").replace(Regex("[׳’‘`]"), "'")
        .replace(Regex("[־–—]"), "-").replace('\u00a0', ' ').replace(Regex("[ \\t]+"), " ").replace(Regex("\\s*\\n\\s*"), "\n").trim()
}
