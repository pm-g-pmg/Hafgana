package il.hafgana.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class Kind { RSS, TELEGRAM, GOOGLE }

/** One request per scan. A GOOGLE feed covers every site in [covers]. */
data class Feed(val id: String, val name: String, val kind: Kind, val category: Category, val url: String, val covers: List<String>) {
    /** Hourly sweeps look back a day; the scans in between ask only for what is new. */
    fun url(deep: Boolean, lastPost: Long?): String = when {
        kind == Kind.GOOGLE -> url.replace(Catalog.WINDOW, if (deep) "1d" else "3h")
        kind == Kind.TELEGRAM && !deep && lastPost != null -> "$url?after=$lastPost"
        else -> url
    }
}
/** The per-site searches take turns; the all-outlets searches run every time and cover the same sites. */
val Feed.rotates: Boolean get() = kind == Kind.GOOGLE && covers.isNotEmpty()

data class Site(val domain: String, val name: String, val category: Category, val english: Boolean)

object Catalog {
    internal const val WINDOW = "WINDOW"
    private fun rows(f: String) = Places.resource(f).lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }.toList()

    val sites: List<Site> = rows("sites.tsv").map { Site(it[0], it[1], Category.valueOf(it[2]), it[3] == "en") }
    private val direct: List<Feed> = rows("feeds.tsv").map { c ->
        val kind = Kind.valueOf(c[0])
        Feed(c[2], c[1], kind, Category.valueOf(c[3]), if (kind == Kind.TELEGRAM) "https://t.me/s/${c[2]}" else c[4], listOf(c[1]))
    }

    /** Keep queries this small, with "when" first: Google silently ignores the time limit of a longer query. */
    private const val PER_QUERY = 4
    private fun google(id: String, name: String, q: String, covers: List<String> = emptyList(), en: Boolean = false) = Feed(id, name, Kind.GOOGLE, Category.NEWS,
        "https://news.google.com/rss/search?q=when:$WINDOW+" + URLEncoder.encode(q, "UTF-8") + if (en) "&hl=en-IL&gl=IL&ceid=IL:en" else "&hl=he&gl=IL&ceid=IL:he", covers)

    val feeds: List<Feed> = direct + sites.groupBy { it.english }.flatMap { (en, list) ->
        list.chunked(PER_QUERY).mapIndexed { i, g ->
            google((if (en) "e" else "h") + i, "Google News: " + g.joinToString(", ") { it.name },
                (if (en) "(protest OR protesters OR rally)" else "(הפגנה OR מפגינים OR מחאה)") + " (" + g.joinToString(" OR ") { "site:" + it.domain } + ")", g.map { it.name }, en)
        }
    } + listOf(
        google("a1", "Google News, all outlets: demonstrations", "(הפגנה OR מפגינים OR מחאה)"),
        google("a2", "Google News, all outlets: road blocks", "(\"חסימת כביש\" OR \"חסימות כבישים\" OR \"חוסמים את\")"),
        google("a3", "Google News, all outlets: marches and vigils", "(תהלוכה OR \"משמרת מחאה\" OR \"עצרת מחאה\")"),
        google("a4", "Google News, all outlets: draft protests", "(\"הפלג הירושלמי\" OR עריק OR \"עצרת תפילה\")"),
        google("a5", "Google News, all outlets: strikes", "(שביתה OR השבתה)"),
        google("a6", "Google News, all outlets: English", "(protest OR protesters) Israel", en = true),
    )
    /** Distinct websites and channels looked at in one scan (X not included). */
    val sourceCount: Int = feeds.flatMap { it.covers }.distinct().size
}

object Parsers {
    private val local = DateTimeFormatter.ofPattern("yyyy/M/d H:mm[:ss]")
    /** "IST" is Israel here; Java would read it as India. */
    private val israeli = Regex("\\s+(IST|IDT)$")
    private fun instant(s: String): Instant? = s.trim().let { t ->
        // Two feeds state Israeli wall time: "2026/12/24 01:07:31" (Ice) and "Wed, 23 Dec 2026 20:23:00 IST" (Hidabroot).
        if (israeli.containsMatchIn(t)) return runCatching { LocalDateTime.parse(t.replace(israeli, ""), DateTimeFormatter.ofPattern("EEE, d MMM yyyy H:mm:ss", Locale.US)).atZone(ISRAEL).toInstant() }.getOrNull()
        if ('/' in t || t.length <= 19 && 'Z' !in t) runCatching { LocalDateTime.parse(t.replace('-', '/').replace('T', ' '), local).atZone(ISRAEL).toInstant() }.getOrNull()?.let { return it }
        runCatching { ZonedDateTime.parse(t, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(t).toInstant() }.getOrNull()
            ?: runCatching { ZonedDateTime.parse(t, DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm:ss zzz", Locale.US)).toInstant() }.getOrNull()
    }

    private val image = Regex("&lt;(img|a|/a|p|/p|div|/div)\\b.*?&gt;")
    private fun plain(html: String) = Jsoup.parse(html.replace(image, " ").replace(Regex("(?i)<br\\s*/?>|</p>"), "\n")).body().wholeText().replace(Regex("\\s*\\n\\s*"), "\n").trim()

    /** RSS 2.0 and Atom. Items without a readable date are dropped: an undated item must never look current. */
    fun rss(xml: String, feed: Feed): List<Post> = Jsoup.parse(xml, "", Parser.xmlParser()).select("item, entry").mapNotNull { i ->
        fun tag(vararg n: String) = n.firstNotNullOfOrNull { t -> i.children().firstOrNull { it.tagName().equals(t, true) }?.wholeText()?.ifBlank { null } }
        val at = tag("pubDate", "published", "updated", "dc:date")?.let(::instant) ?: return@mapNotNull null
        val link = tag("link") ?: i.selectFirst("link[href]")?.attr("href") ?: tag("guid") ?: return@mapNotNull null
        var title = plain(tag("title") ?: "")
        var outlet = feed.name
        var category = feed.category
        val body = if (feed.kind == Kind.GOOGLE) {
            val src = i.selectFirst("source")
            src?.text()?.ifBlank { null }?.let { outlet = it; title = title.removeSuffix(" - $it") }
            val host = src?.attr("url").orEmpty().substringAfter("//").removePrefix("www.").substringBefore("/")
            Catalog.sites.firstOrNull { it.domain == host }?.let { category = it.category; outlet = it.name }
            ""
        } else plain(tag("description", "summary", "content") ?: "").take(1500)
        Post(outlet, category, link.trim(), "$title\n$body".trim(), at)
    }

    /** Public web preview, https://t.me/s/<channel>. */
    fun telegram(html: String, feed: Feed): List<Post> = Jsoup.parse(html).select(".tgme_widget_message").mapNotNull { m ->
        val id = m.attr("data-post").ifBlank { return@mapNotNull null }
        val text = m.select(".tgme_widget_message_text").lastOrNull()?.html()?.let(::plain) ?: return@mapNotNull null
        val at = m.select("time[datetime]").lastOrNull()?.attr("datetime")?.let(::instant) ?: return@mapNotNull null
        Post(feed.name, feed.category, "https://t.me/$id", text, at)
    }

    /** X API v2 recent search. Author names are there only if they were asked for (and paid). */
    fun x(json: String): List<Post> {
        val root = Json.parseToJsonElement(json).jsonObject
        val users = root["includes"]?.jsonObject?.get("users")?.jsonArray.orEmpty().associate { it.jsonObject["id"]!!.jsonPrimitive.content to it.jsonObject["username"]!!.jsonPrimitive.content }
        return root["data"]?.jsonArray.orEmpty().mapNotNull { e ->
            val o = e.jsonObject
            val user = users[o["author_id"]?.jsonPrimitive?.content]
            val text = o["note_tweet"]?.jsonObject?.get("text")?.jsonPrimitive?.content ?: o["text"]!!.jsonPrimitive.content
            Post(if (user == null) "X" else "X @$user", Category.X, "https://x.com/${user ?: "i"}/status/${o["id"]!!.jsonPrimitive.content}", text, instant(o["created_at"]!!.jsonPrimitive.content) ?: return@mapNotNull null)
        }
    }

    fun parse(body: String, feed: Feed): List<Post> = if (feed.kind == Kind.TELEGRAM) telegram(body, feed) else rss(body, feed)
}
