package il.hafgana.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class Kind { RSS, TELEGRAM, GOOGLE }

/** One request per scan. A GOOGLE feed covers every site in [covers]. */
data class Feed(val id: String, val name: String, val kind: Kind, val category: Category, val url: String, val covers: List<String>)
data class Site(val domain: String, val name: String, val category: Category)

object Catalog {
    private fun rows(f: String) = Places.resource(f).lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }.toList()

    val sites: List<Site> = rows("sites.tsv").map { Site(it[0], it[1], Category.valueOf(it[2])) }
    private val direct: List<Feed> = rows("feeds.tsv").map { c ->
        val kind = Kind.valueOf(c[0])
        Feed(c[2], c[1], kind, Category.valueOf(c[3]), if (kind == Kind.TELEGRAM) "https://t.me/s/${c[2]}" else c[4], listOf(c[1]))
    }
    private const val WORDS = "(הפגנה OR הפגנות OR מפגינים OR מחאה OR עצרת OR תהלוכה OR \"חסימת כביש\")"

    private fun google(q: String, he: Boolean = true) = "https://news.google.com/rss/search?q=" + URLEncoder.encode(q, "UTF-8") +
        if (he) "&hl=he&gl=IL&ceid=IL:he" else "&hl=en-IL&gl=IL&ceid=IL:en"

    val feeds: List<Feed> = direct +
        sites.chunked(8).mapIndexed { i, g -> Feed("g$i", "Google News group ${i + 1}", Kind.GOOGLE, Category.NEWS, google("$WORDS (${g.joinToString(" OR ") { "site:" + it.domain }}) when:1d"), g.map { it.name }) } +
        listOf(
            Feed("gall", "Google News: all Hebrew outlets", Kind.GOOGLE, Category.NEWS, google("$WORDS when:12h"), emptyList()),
            Feed("groads", "Google News: road blocks", Kind.GOOGLE, Category.NEWS, google("(\"חסימת כביש\" OR \"חסימות כבישים\" OR \"חוסמים את כביש\") when:12h"), emptyList()),
            Feed("gdraft", "Google News: draft protests", Kind.GOOGLE, Category.NEWS, google("(\"הפלג הירושלמי\" OR עריק OR \"כלא 10\") (הפגנה OR מחאה) when:1d"), emptyList()),
            Feed("gen", "Google News: English", Kind.GOOGLE, Category.NEWS, google("Israel (protest OR protesters OR rally OR demonstration) when:12h", false), emptyList()),
        )
    /** Distinct websites and channels looked at in one scan (X not included). */
    val sourceCount: Int = feeds.flatMap { it.covers }.distinct().size
}

object Parsers {
    private fun instant(s: String): Instant? = s.trim().let { t ->
        runCatching { ZonedDateTime.parse(t, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(t).toInstant() }.getOrNull()
            ?: runCatching { ZonedDateTime.parse(t, DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm:ss zzz", Locale.US)).toInstant() }.getOrNull()
    }

    private fun plain(html: String) = Jsoup.parse(html.replace(Regex("(?i)<br\\s*/?>|</p>"), "\n")).body().wholeText().replace(Regex("\\s*\\n\\s*"), "\n").trim()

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

    /** X API v2 recent search with expansions=author_id. */
    fun x(json: String): List<Post> {
        val root = Json.parseToJsonElement(json).jsonObject
        val users = root["includes"]?.jsonObject?.get("users")?.jsonArray.orEmpty().associate { it.jsonObject["id"]!!.jsonPrimitive.content to it.jsonObject["username"]!!.jsonPrimitive.content }
        return root["data"]?.jsonArray.orEmpty().mapNotNull { e ->
            val o = e.jsonObject
            val user = users[o["author_id"]?.jsonPrimitive?.content] ?: "i"
            val text = o["note_tweet"]?.jsonObject?.get("text")?.jsonPrimitive?.content ?: o["text"]!!.jsonPrimitive.content
            Post("X @$user", Category.X, "https://x.com/$user/status/${o["id"]!!.jsonPrimitive.content}", text, instant(o["created_at"]!!.jsonPrimitive.content) ?: return@mapNotNull null)
        }
    }

    fun parse(body: String, feed: Feed): List<Post> = if (feed.kind == Kind.TELEGRAM) telegram(body, feed) else rss(body, feed)
}
