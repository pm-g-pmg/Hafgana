package il.hafgana.app

import il.hafgana.engine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.charset.Charset
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.random.Random

/** The server was reached but its answer is of no use. Any other IOException means that the connection failed. */
open class BadAnswer(message: String) : IOException(message)
class HttpError(val code: Int, val retryAfter: Long?) : BadAnswer("HTTP $code")

/** Fetches every feed once and folds the result into the store. */
class Scanner(
    private val store: ScanStore, cacheDir: File, private val feeds: List<Feed> = Catalog.feeds, private val xBase: String = "https://api.x.com",
    private val online: () -> Boolean = { true }, private val clock: () -> Long = System::currentTimeMillis,
    /** Feeds not finished by then are left for the next scan, first in line, so that slow hosts never cost the results of the others. */
    private val budgetMs: Long = 60_000,
    /** Longest time for one request; a free server with a tenth of a processor needs more. */
    private val callSeconds: Long = 25,
) {
    private val http = OkHttpClient.Builder().cache(Cache(File(cacheDir, "http"), 20L shl 20))
        .dispatcher(Dispatcher().apply { maxRequests = 16; maxRequestsPerHost = 4 })
        .connectTimeout(callSeconds / 2, TimeUnit.SECONDS).readTimeout(callSeconds * 3 / 5, TimeUnit.SECONDS).callTimeout(callSeconds, TimeUnit.SECONDS).build()
    private val once = Mutex()
    /** Feeds that keep failing are asked less often: 1, 2, 4 … up to 12 scans apart. */
    private val failures = ConcurrentHashMap<String, Int>()
    private val skip = ConcurrentHashMap<String, Int>()
    /** What a direct feed held when last read, how often in a row that was nothing new, its size, and at which scan. */
    private class Pace(val mark: Any, val same: Int, val size: Int, val turn: Int)
    private val pace = ConcurrentHashMap<String, Pace>()
    /** When the newest page of a channel was last read whole, and its newest post then. */
    private class Whole(val at: Long, val top: Long)
    private val whole = ConcurrentHashMap<String, Whole>()
    /**
     * A whole page is only needed to notice edited and cancelled posts, and costs a hundred times more than asking for what is new. So channels
     * that report something current ([busy]) are reread every third scan, those with new posts every hour, and silent ones every three hours.
     */
    private fun rereads(f: Feed, last: Long, busy: Boolean, spread: Boolean, deep: Boolean): Boolean {
        val w = whole[f.id] ?: return deep || busy && spread
        val age = clock() - w.at
        return age < 0 || age >= if (busy) TURNS * 5 * MINUTE - MINUTE else if (last > w.top) ProtestEvent.HOUR else 3 * ProtestEvent.HOUR
    }
    /** To save data, channels where nothing happens and very large feeds are read every second or third scan; police and traffic always. */
    private fun rests(f: Feed, turn: Int): Boolean {
        if (f.kind == Kind.GOOGLE || f.category == Category.POLICE || f.category == Category.TRAFFIC) return false
        val p = pace[f.id] ?: return false
        val every = if (p.size > LARGE || p.same >= 8) 3 else if (p.same >= 3) 2 else 1
        return turn - p.turn in 0 until every
    }
    /** Most posts are in the feed again five minutes later. Reading one costs many patterns, so the result is kept. Only used while [once] is held. */
    val extracted = object : LinkedHashMap<String, List<ProtestEvent>>(256, .75f, true) { override fun removeEldestEntry(e: Map.Entry<String, List<ProtestEvent>>) = size > REMEMBERED }
    private fun extract(p: Post) = extracted.getOrPut("${p.outlet}|${p.url}|${p.published}|${p.text.length}|${p.text.hashCode()}") { runCatching { Extractor.extract(p) }.getOrDefault(emptyList()) }

    companion object {
        const val TURNS = 3
        /** Characters; the largest feed is some 55 KB compressed. */
        private const val LARGE = 120_000
        const val MAX_BYTES = 5_000_000
        private const val MINUTE = 60_000L
        /** A Telegram preview page holds up to 20 posts; fewer than this means that there are no more. */
        private const val FULL_PAGE = 15
        private val postId = Regex("data-post=\"[^\"/]+/(\\d+)\"")

        /** Charset from the header, else a byte-order mark, else what the document itself declares, else UTF-8. */
        fun decode(b: ByteArray, header: Charset?): String {
            val mark = b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()
            val declared by lazy { Regex("(?:encoding|charset)\\s*=\\s*[\"']?([A-Za-z0-9_-]+)").find(String(b, 0, minOf(b.size, 1024), Charsets.ISO_8859_1))?.let { runCatching { Charset.forName(it.groupValues[1]) }.getOrNull() } }
            return String(b, if (mark) Charsets.UTF_8 else header ?: declared ?: Charsets.UTF_8).removePrefix("\uFEFF")
        }

        /** Reads at most [max] bytes, whatever length the server announced. */
        fun capped(i: InputStream, max: Int = MAX_BYTES): ByteArray {
            val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16_384)
            while (true) { val n = i.read(buf); if (n < 0) return out.toByteArray(); if (out.size() + n > max) throw BadAnswer("Too large"); out.write(buf, 0, n) }
        }

        private fun site(host: String): String = host.split('.').let { p -> p.takeLast(if (p.size > 2 && p.last().length == 2 && p[p.size - 2].length <= 4) 3 else 2) }.joinToString(".")
        /** Articles are opened only on the site whose feed named them. */
        fun sameSite(a: String, b: String): Boolean { val x = a.toHttpUrlOrNull() ?: return false; val y = b.toHttpUrlOrNull() ?: return false; return site(x.host) == site(y.host) }

        /** A feed is not trusted to keep names and texts short or free of characters that turn the writing direction around. */
        fun tame(p: Post): Post = p.copy(outlet = p.outlet.filter { !it.isISOControl() && Character.getType(it) != Character.FORMAT.toInt() }.trim().take(60), text = p.text.take(MAX_TEXT))
        private const val MAX_TEXT = 5_000
        private const val REMEMBERED = 4_000

        /** A corrected post keeps its address, which the merger takes as "already known". Here the old wording gives way to the new one. */
        fun revise(events: List<ProtestEvent>, fresh: List<ProtestEvent>): List<ProtestEvent> {
            val posts = fresh.filter { it.sources[0].url.startsWith("https://t.me/") }.groupBy { it.sources[0].url }
            if (posts.isEmpty()) return events
            return events.map { o ->
                var r = o
                for (s in o.sources) {
                    // A report about the city may have been joined to a spot inside it.
                    val e = posts[s.url]?.let { l -> l.firstOrNull { it.placeId == o.placeId } ?: l.firstOrNull { it.placeId != null && it.placeId == Places[o.placeId]?.cityId } } ?: continue
                    val n = e.sources[0]
                    if (n.snippet == s.snippet || n.outlet != s.outlet) continue
                    val rest = r.sources.filter { it !== s }
                    r = if (rest.isEmpty()) e.copy(id = o.id, placeId = o.placeId, firstSeen = o.firstSeen) else Merger.join(r.copy(sources = rest), e).let { it.copy(cancelled = it.cancelled || e.cancelled) }
                }
                r
            }
        }
    }

    /** [offline]: nothing could be reached because the phone had no working connection. */
    data class Result(val fresh: List<ProtestEvent>, val ok: Int, val failed: Int, val offline: Boolean = false)

    /** Null when a scan is already running. [quick]: only what is read directly, without the searches on Google. */
    suspend fun scan(force: Boolean = false, quick: Boolean = false): Result? {
        if (!once.tryLock()) return null
        store.scanning.value = true
        try {
            return withContext(Dispatchers.IO) { run(force, quick) }
        } finally { store.scanning.value = false; once.unlock() }
    }

    private class Page(val posts: List<Post>, val cursor: Long? = null)

    private suspend fun run(force: Boolean, quick: Boolean): Result = coroutineScope {
        val t0 = clock()
        fun ended(ok: Int, failed: Int, online: Boolean) = ScanRecord(t0, ok, failed, online, (clock() - t0).coerceAtLeast(0))
        // Only complete checks are listed.
        fun log(s: State, r: ScanRecord) = if (quick) s.scans else s.scans.filter { t0 - it.at in 0..24 * ProtestEvent.HOUR } + r
        if (!online()) { store.update { it.copy(scans = log(it, ended(0, 0, false))) }; return@coroutineScope Result(emptyList(), 0, 0, true) }

        val now = Instant.ofEpochMilli(t0)
        val before = store.state.value
        val mem = before.memory
        /** Also true when the clock was set back. */
        fun older(t: Long, ms: Long) = t0 - t !in 0..ms
        val deep = force || !quick && older(mem.lastDeep, ProtestEvent.HOUR)
        val wide = deep && older(mem.lastWide, 4 * ProtestEvent.HOUR)
        val busy = before.events.filter { it.status(now) != Status.ENDED }.flatMap { e -> e.sources.mapNotNull { s -> s.url.takeIf { it.startsWith("https://t.me/") }?.substring(13)?.substringBefore('/')?.lowercase() } }.toSet()
        // After a break of an hour or more every search is made at once, instead of one third of them.
        val everything = force || !quick && (mem.turn == 0 || older(before.lastScan, ProtestEvent.HOUR))
        val group = mem.turn % TURNS
        val due = feeds.filterIndexed { i, f -> if (quick && f.kind == Kind.GOOGLE) false else everything || (if (f.rotates) i % TURNS == group else deep || !rests(f, mem.turn)) }.sortedBy { mem.read[it.id] ?: 0 }
        val gate = Semaphore(8)
        val google = Semaphore(4)
        val health = ConcurrentHashMap<String, Health>()
        val errors = ConcurrentHashMap<String, Exception>()
        val cursors = ConcurrentHashMap<String, Long>()
        val paused = ConcurrentHashMap(mem.paused.filterValues { it - t0 in 1..ProtestEvent.HOUR })
        fun host(f: Feed) = if (f.kind == Kind.GOOGLE) "google" else f.url.toHttpUrlOrNull()?.host ?: f.id
        fun waiting(f: Feed) = (paused[host(f)] ?: 0) > clock()

        val x = async { x(now, health) }
        val tasks = due.mapIndexed { n, f ->
            async {
                val left = skip[f.id] ?: 0
                if (left > 0 && !force) { skip[f.id] = left - 1; return@async emptyList() }
                withTimeoutOrNull(budgetMs) {
                    (if (f.kind == Kind.GOOGLE) google else gate).withPermit {
                        if (f.kind == Kind.GOOGLE) delay(Random.nextLong(200, 700))
                        if (waiting(f)) return@withPermit emptyList()
                        try {
                            val last = mem.cursors[f.id]
                            val full = last == null || before.health[f.id]?.ok == false || f.kind == Kind.TELEGRAM && rereads(f, last, f.id.lowercase() in busy, (n + mem.turn) % TURNS == 0, deep)
                            var size = 0
                            val page = when (f.kind) {
                                Kind.TELEGRAM -> telegram(f, last, full, now)
                                // A search missed for hours must look back further than the usual three.
                                Kind.GOOGLE -> Page(Parsers.parse(get(f.url(wide || older(mem.read[f.id] ?: 0, 2 * ProtestEvent.HOUR), null)), f))
                                else -> { val body = get(f.url); size = body.length; Page(Parsers.parse(body, f)) }
                            }
                            if (full && f.kind == Kind.TELEGRAM) whole[f.id] = Whole(t0, page.cursor ?: last ?: 0)
                            if (f.kind != Kind.GOOGLE) {
                                val mark: Any = page.cursor ?: last ?: page.posts.map { it.url }.toSet(); val p = pace[f.id]
                                pace[f.id] = Pace(mark, if (p?.mark == mark) p.same + 1 else 0, size, mem.turn)
                            }
                            page.cursor?.let { cursors[f.id] = it }
                            failures.remove(f.id); skip.remove(f.id)
                            // A page that loads but holds nothing readable is a failure for direct feeds; an empty search result is normal.
                            health[f.id] = if (page.posts.isEmpty() && f.kind != Kind.GOOGLE && (f.kind != Kind.TELEGRAM || full)) Health(false, 0, "No readable posts", t0) else Health(true, page.posts.size, null, t0)
                            page.posts
                        } catch (e: CancellationException) { throw e } catch (e: Exception) {
                            if (e is HttpError && (e.code == 429 || f.kind == Kind.GOOGLE && e.code == 503))
                                paused[host(f)] = clock() + if (f.kind == Kind.GOOGLE) 14 * MINUTE else ((e.retryAfter ?: 300) * 1000).coerceIn(MINUTE, 30 * MINUTE)
                            errors[f.id] = e
                            emptyList()
                        }
                    }
                } ?: emptyList()
            }
        }
        val fromX = x.await()
        val posts = (tasks.awaitAll().flatten() + fromX.posts).filter { it.url.length <= 2_000 }.map(::tame)

        // Not one answer of any kind: the connection is at fault, not the sources.
        if (errors.isNotEmpty() && health.values.none { it.ok } && errors.values.all { it is IOException && it !is BadAnswer }) {
            store.update { it.copy(scans = log(it, ended(0, 0, false))) }
            return@coroutineScope Result(emptyList(), 0, 0, true)
        }
        for ((id, e) in errors) {
            val n = (failures[id] ?: 0) + 1
            failures[id] = n; skip[id] = minOf(12, 1 shl minOf(n - 1, 4)) - 1
            health[id] = Health(false, 0, e.message ?: e.javaClass.simpleName, t0)
        }

        val articles = ConcurrentHashMap<String, Int>()
        val listed = read(posts, now, mem.articles, articles)
        val fresh = posts.filter { it.published > now.minusSeconds(48 * 3600) && it.published < now.plusSeconds(3600) && (it.url.startsWith("https://") || it.url.startsWith("http://")) }
            .sortedBy { it.published }.flatMap(::extract) + listed
        val known = feeds.map { it.id }.toSet() + "x"
        val ok = health.filterValues { it.ok }.keys
        // Events and the marks of what has been read are saved in one write.
        store.update { s ->
            val m = s.memory
            s.copy(events = Merger.merge(revise(s.events, fresh), fresh, now), health = (s.health + health).filterKeys { it in known },
                // Only a scan that reached something counts as a scan.
                lastScan = if (ok.isNotEmpty()) t0 else s.lastScan, xSince = fromX.since ?: s.xSince, scans = log(s, ended(ok.size, health.size - ok.size, true)),
                memory = m.copy(lastDeep = if (deep && ok.isNotEmpty()) t0 else m.lastDeep, lastWide = if (wide && ok.isNotEmpty()) t0 else m.lastWide, turn = if (m.turn >= TURNS * 1000 - 1) TURNS else m.turn + 1,
                    cursors = (m.cursors + cursors).filterKeys { it in known }, read = (m.read + ok.associateWith { t0 }).filterKeys { it in known }, paused = paused.toMap(), articles = m.articles + articles))
        }
        Result(fresh, ok.size, health.size - ok.size)
    }

    /**
     * Reads a channel without gaps. In between, only posts after [last] are asked for, page by page. A full read takes the newest
     * page and goes back until [last]; if the numbers have gone down (posts deleted, channel recreated) the mark follows.
     */
    private suspend fun telegram(f: Feed, last: Long?, full: Boolean, now: Instant): Page {
        fun ids(html: String) = postId.findAll(html).mapNotNull { it.groupValues[1].toLongOrNull() }.toList()
        val html = page(f.url(full, last))
        var ids = ids(html)
        val posts = Parsers.parse(html, f).toMutableList()
        if (last == null || ids.isEmpty()) return Page(posts, ids.maxOrNull())
        var top = ids.max()
        if (!full) {
            try {
                repeat(4) {
                    if (ids.size < FULL_PAGE || ids.isEmpty()) return Page(posts, maxOf(top, last))
                    val more = page(f.url(false, top)); ids = ids(more)
                    if ((ids.maxOrNull() ?: 0) <= top) return Page(posts, maxOf(top, last))
                    posts += Parsers.parse(more, f); top = ids.max()
                }
            } catch (e: IOException) { /* what was read so far has no gap; the next scan goes on from there */ }
            return Page(posts, maxOf(top, last))
        }
        try {
            var low = ids.min()
            repeat(4) {
                if (low <= last + 1 || top <= last || posts.any { it.published < now.minusSeconds(48 * 3600) }) return Page(posts, top)
                val more = page("${f.url}?before=$low"); ids = ids(more)
                if ((ids.minOrNull() ?: low) >= low) return Page(posts, top)
                posts += Parsers.parse(more, f); low = ids.min()
            }
        } catch (e: IOException) { return Page(posts, last) }
        return Page(posts, top)
    }

    /** Asked the way the preview page asks for more posts by itself, Telegram sends only these (22 bytes when there are none) instead of a whole page. */
    private suspend fun page(url: String): String {
        val a = get(url, posts = true)
        return if (a.startsWith("\"")) try { Json.decodeFromString<String>(a) } catch (e: IllegalArgumentException) { throw BadAnswer("Unreadable answer") } else a
    }

    /** Opens the few new articles whose headline promises places, on sites whose own feed we read. A page that fails three times is given up. */
    private suspend fun read(posts: List<Post>, now: Instant, known: Map<String, Int>, done: MutableMap<String, Int>): List<ProtestEvent> = coroutineScope {
        val home = feeds.filter { it.kind == Kind.RSS }.groupBy({ it.name }, { it.url })
        posts.filter { p -> home[p.outlet].orEmpty().any { sameSite(it, p.url) } && p.published > now.minusSeconds(24 * 3600) && Articles.wants(p) && known[p.url].let { it == null || it in 1..2 } }
            .distinctBy { it.url }.sortedByDescending { it.published }.take(10).map { p ->
                async {
                    withTimeoutOrNull(20_000) {
                        try { Articles.extract(p, get(p.url)).also { done[p.url] = 0 } }
                        catch (e: CancellationException) { throw e } catch (e: Exception) { done[p.url] = (known[p.url] ?: 0) + 1; emptyList() }
                    } ?: emptyList()
                }
            }.awaitAll().flatten()
    }

    /** Adds posts that arrive outside a scan, such as notifications. [strict]: only a stated place together with a date, an hour or "now". */
    fun ingest(posts: List<Post>, strict: Boolean = false): Boolean {
        val fresh = posts.map(::tame).flatMap { p -> runCatching { Extractor.extract(p) }.getOrDefault(emptyList()) }
            .filter { !strict || Places[it.placeId] != null && (it.date != null || it.liveSeen != null) && it.tense != Tense.PAST }
        if (fresh.isNotEmpty()) Instant.ofEpochMilli(clock()).let { now -> store.update { it.copy(events = Merger.merge(it.events, fresh, now), own = Merger.merge(it.own, fresh, now)) } }
        return fresh.isNotEmpty()
    }

    private suspend fun get(url: String, token: String? = null, posts: Boolean = false): String = suspendCancellableCoroutine { k ->
        val r = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36")
            .header("Accept-Language", "he,en;q=0.7")
            // max-age=0 always asks the server, with If-None-Match / If-Modified-Since, so that a feed is neither stale nor downloaded twice.
            // Answers to the user's own key are not kept on disk.
            .cacheControl(if (token == null) CacheControl.Builder().maxAge(0, TimeUnit.SECONDS).build() else CacheControl.Builder().noStore().build())
            .apply { token?.let { header("Authorization", "Bearer $it") }; if (posts) header("X-Requested-With", "XMLHttpRequest") }.build()
        val call = http.newCall(r)
        k.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = k.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) {
                val text = runCatching {
                    response.use { res ->
                        if (!res.isSuccessful) throw HttpError(res.code, res.header("Retry-After")?.toLongOrNull())
                        val body = res.body!!
                        if (body.contentLength() > MAX_BYTES) throw BadAnswer("Too large")
                        decode(capped(body.byteStream()), body.contentType()?.charset())
                    }
                }
                text.fold({ k.resume(it) }, { k.resumeWithException(it) })
            }
        })
    }

    private class XPage(val posts: List<Post>, val since: String? = null)

    /**
     * X bills per returned post, not per search, so only posts newer than the last one are asked for, and only those that say where or when.
     * Names of the authors would be billed as well and are not asked for. Half of the day's budget is kept for the evening.
     */
    private suspend fun x(now: Instant, health: MutableMap<String, Health>): XPage {
        val c = store.x
        val at = now.toEpochMilli()
        if (c.token.isBlank()) { if ("x" in store.state.value.health) store.update { it.copy(health = it.health - "x") }; return XPage(emptyList()) }
        val local = now.atZone(ISRAEL); val day = local.toLocalDate().toString()
        val st = store.state.value
        var used = if (st.xDay == day) st.xCount else 0
        val allowed = XQuery.allowed(c.dailyCap, local.hour)
        // X returns ten posts at least.
        if (allowed - used < 10) {
            health["x"] = Health(true, 0, if (allowed < c.dailyCap) "Saving the rest of today's posts for the evening" else "Daily limit of ${c.dailyCap} posts reached", at); return XPage(emptyList())
        }
        val all = mutableListOf<Post>()
        fun page() = XPage(all.distinctBy { it.url }, all.map { it.url.substringAfterLast('/') }.maxWithOrNull(compareBy<String> { it.length }.thenBy { it }))
        return try {
            for (q in XQuery.all(c.accounts)) {
                if (allowed - used < 10) break
                val url = "$xBase/2/tweets/search/recent".toHttpUrl().newBuilder().addQueryParameter("query", q)
                    .addQueryParameter("max_results", minOf(allowed - used, 50).toString()).addQueryParameter("tweet.fields", "created_at,note_tweet")
                    .apply { if (st.xSince != null && st.lastScan > at - 6 * 24 * ProtestEvent.HOUR) addQueryParameter("since_id", st.xSince) else addQueryParameter("start_time", now.minusSeconds(3600).truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString()) }
                    .build().toString()
                val list = Parsers.x(get(url, c.token))
                // What was paid for is counted at once; the mark of the newest post is saved later, with the events.
                used += list.size; val n = used; if (list.isNotEmpty()) store.update { it.copy(xDay = day, xCount = n) }
                all += list
            }
            health["x"] = Health(true, all.size, null, at)
            page()
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            // X refuses a mark older than a week, for example when the key was away for some time; without it the next check starts afresh.
            if (e is HttpError && e.code == 400 && st.xSince != null) store.update { it.copy(xSince = null) }
            if (e is HttpError) health["x"] = Health(false, 0, when (e.code) { 401 -> "X rejected the key"; 402 -> "No X credit left"; 429 -> "X rate limit"; else -> e.message ?: "Error" }, at)
            else health["x"] = Health(false, 0, e.message ?: "Error", at)
            // Posts of an earlier query are paid for and kept, but without a mark, so that the failed query misses nothing.
            XPage(all.distinctBy { it.url })
        }
    }
}

object XQuery {
    private const val PROTEST = "(הפגנה OR הפגנות OR מפגינים OR מוחים OR חוסמים OR \"משמרת מחאה\" OR \"חסימת כביש\" OR \"עצרת מחאה\")"
    private const val WHERE_OR_WHEN = "(עכשיו OR כעת OR היום OR הערב OR הלילה OR מחר OR בשעה OR צומת OR בצומת OR כביש OR מחלף OR כיכר OR רחוב OR חסום OR חסומה OR נחסם)"
    /** X accepts no longer query. */
    const val MAX = 512

    fun all(accounts: List<String>): List<String> {
        val names = accounts.map { it.trim().removePrefix("@") }.filter { it.matches(Regex("[A-Za-z0-9_]{1,15}")) }.distinct()
        val out = mutableListOf("$PROTEST $WHERE_OR_WHEN lang:he -is:retweet -is:reply")
        var group = emptyList<String>()
        fun query(g: List<String>) = "(" + g.joinToString(" OR ") { "from:$it" } + ") $PROTEST -is:retweet"
        for (n in names) { if (query(group + n).length > MAX) { out += query(group); group = emptyList() }; group = group + n }
        if (group.isNotEmpty()) out += query(group)
        return out
    }

    /** Most protests are in the evening; a busy morning must not use up the day. */
    fun allowed(cap: Int, hour: Int) = if (hour < 16) maxOf(cap / 2, minOf(cap, 10)) else cap
}
