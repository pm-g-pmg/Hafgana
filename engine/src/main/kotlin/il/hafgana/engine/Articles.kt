package il.hafgana.engine

import org.jsoup.Jsoup
import java.time.LocalDate
import java.time.LocalTime

/**
 * Reads "these are the junctions" articles. Only sentences that announce something are used, because the same article
 * usually also retells last week's protest.
 */
object Articles {
    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)
    private val headline = rx("אלו ה|איפה|כבישים|צמתים|מוקד|נהגים|צפוי|מחר|הערב|היום|לקראת|היערכות|ייערכו|מתרחבת|חוזרת|ברחבי הארץ")
    private val plan = rx("(?<![א-ת])ו?ש?ה?(מתוכננ(ת|ות|ים)|צפוי(ה|ות|ים)?|תיערך|ייערכו|יתקיימו|יתקיים|תתקיים|יחלו|יפגינו|נקבע(ה|ו)?|יהיו|פורסמו)(?![א-ת])|מוקדי (ה)?(מחאה|הפגנה)|בשעה \\d")
    private val retold = rx("שבוע אחרי|שעבר|שחלף|האחרון|האחרונ|אמש|אתמול|כבר נחסמ?|התקיימ(ה|ו) ב|נעצרו|חשש לעומס|שיבושי תנועה|עומסים")
    private val everywhere = rx("ברחבי הארץ|עשרות (צמתים|מוקדים)|מצפון ועד דרום|ההפגנות צפויות להתחיל|שעת ההתכנסות הארצית")
    private val partly = rx("בחלק מה")

    fun wants(p: Post): Boolean = p.text.lineSequence().first().let { Extractor.isProtest(Text.normalize(it)) && headline.containsMatchIn(it) }

    fun paragraphs(html: String): List<String> {
        val d = Jsoup.parse(html)
        d.select("script,style,nav,header,footer,aside,button").remove()
        return d.select("p, article div").asSequence()
            // Some sites (Ice) put the text straight into a <div>.
            .filter { it.tagName() == "p" || it.ownText().length >= 200 }.map { Text.normalize(it.wholeText().replace(Regex("\\s+"), " ")) }.filter { it.length in 40..12_000 }.distinct().take(60).toList()
    }

    /** Junction names as they appear inside a list, without the word "junction". */
    private val bare: Map<String, Place> = Places.all.filter { it.kind == "junction" }.flatMap { p ->
        p.names.mapNotNull { n -> Regex("^(?:צומת|מחלף) (.+)").find(n)?.let { it.groupValues[1] to p } }
    }.toMap()

    private fun placesIn(s: String): List<PlaceHit> {
        val hits = Places.find(s).toMutableList()
        if (s.count { it == ',' } >= 2) for (m in Regex("[^,:]+").findAll(s)) {
            // The last item also carries "and": "פוריה, גולני ונהלל"
            for (part in Regex("(?:^|\\s)ו(?=[א-ת]{3})").let { and -> listOf(m.value) + m.value.split(and) }) {
                val name = part.substringAfterLast("צמתים ").trim(' ', '.')
                val p = bare[name] ?: continue
                val at = m.range.first + m.value.indexOf(name)
                hits.removeAll { it.place.kind == "city" && it.range.first in at until at + name.length }
                if (hits.none { it.place.id == p.id }) hits += PlaceHit(p, at until at + name.length, true)
            }
        }
        val parents = hits.mapNotNull { it.place.cityId }.toSet()
        return hits.filterNot { it.place.id in parents }.sortedBy { it.range.first }.distinctBy { it.place.id }
    }

    fun extract(post: Post, html: String): List<ProtestEvent> {
        val title = Text.normalize(post.text.lineSequence().first())
        val body = paragraphs(html)
        val posted = post.published.atZone(ISRAEL).toLocalDate()
        val sentences = body.map { it.split(Regex("(?<=[^\\d]\\.)\\s+|(?<=\\d\\.)\\s+(?=[א-ת])")) }
        val announcing = sentences.flatten().filter { plan.containsMatchIn(it) && !retold.containsMatchIn(it) }
        val date: LocalDate = (listOf(title) + announcing + sentences.flatten().filter { plan.containsMatchIn(it) || everywhere.containsMatchIn(it) })
            .firstNotNullOfOrNull { Extractor.date(it, posted) } ?: return emptyList()
        if (date < posted) return emptyList()
        // An hour given for the whole country holds for every place without its own.
        val general: LocalTime? = sentences.flatten().firstOrNull { everywhere.containsMatchIn(it) && Extractor.time(it) != null }?.let { Extractor.time(it.split(partly)[0])?.start }
        val base = Extractor.extract(post.copy(text = title + "\n" + body.joinToString("\n") { it.replace(Regex("[^.]*(שעבר|האחרון)[^.]*\\."), "") })).firstOrNull() ?: return emptyList()
        val out = LinkedHashMap<String, ProtestEvent>()
        for (paragraph in sentences) {
            var before: LocalTime? = null
            for (s in paragraph) {
                val relative = Regex("כ?(חצי שעה|שעה) לאחר מכן").find(s)?.let { r -> before?.plusMinutes(if ("חצי" in r.value) 30 else 60) }
                val hits = placesIn(s)
                val times = Extractor.pairTimes(s, hits.map { it.range.first })
                times.lastOrNull { it != null }?.let { before = it.start }
                if (!plan.containsMatchIn(s) || retold.containsMatchIn(s)) continue
                hits.forEachIndexed { i, h ->
                    val own = times[i]?.start ?: relative
                    val e = base.copy(
                        id = "${h.place.id}|$date|${post.url.hashCode().toUInt().toString(36)}", placeId = h.place.id, date = date.toString(),
                        time = (own ?: general)?.toString(), endTime = null, types = listOf(EventType.DEMONSTRATION), roads = Extractor.roads(s),
                        legal = Extractor.legal(s)?.first ?: Legal.NOT_STATED, legalEvidence = Extractor.legal(s)?.second, tense = Tense.FUTURE, liveSeen = null, endedSeen = null, cancelled = false,
                        sources = listOf(SourceRef(post.outlet, post.category, post.url, s.take(280), post.published.toEpochMilli())),
                    )
                    // A place named twice keeps the mention that has its own hour.
                    if (h.place.id !in out || own != null) out[h.place.id] = e
                }
            }
        }
        val parents = out.keys.mapNotNull { Places[it]?.cityId }.toSet()
        // Fewer than three places is an ordinary story, whose headline was already read as a post.
        return out.values.filterNot { it.placeId in parents }.let { if (it.size >= 3) it else emptyList() }
    }
}
