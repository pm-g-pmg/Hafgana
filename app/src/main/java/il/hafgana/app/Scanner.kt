package il.hafgana.app

import il.hafgana.engine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** Fetches every feed once and folds the result into the store. */
class Scanner(private val store: Store, cacheDir: File, private val feeds: List<Feed> = Catalog.feeds, private val xBase: String = "https://api.x.com") {
    // The HTTP cache sends If-None-Match / If-Modified-Since, so unchanged feeds cost almost nothing.
    private val http = OkHttpClient.Builder().cache(Cache(File(cacheDir, "http"), 20L shl 20))
        .connectTimeout(12, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(25, TimeUnit.SECONDS).build()
    private val once = Mutex()
    /** Feeds that keep failing are asked less often: 1, 2, 4 … up to 12 scans apart. */
    private val failures = ConcurrentHashMap<String, Int>()
    private val skip = ConcurrentHashMap<String, Int>()

    /** Highest post number seen per Telegram channel, so that only newer posts are downloaded. */
    private val lastPost = ConcurrentHashMap<String, Long>()
    private var lastDeep = 0L
    private var turn = 0
    /** After a refusal Google is left alone for a while instead of being asked again at once. */
    @Volatile private var googlePausedUntil = 0L

    companion object { const val TURNS = 3 }

    data class Result(val fresh: List<ProtestEvent>, val ok: Int, val failed: Int)

    suspend fun scan(force: Boolean = false): Result? {
        if (!once.tryLock()) return null
        store.scanning.value = true
        try {
            return withContext(Dispatchers.IO) { run(force) }
        } finally { store.scanning.value = false; once.unlock() }
    }

    private suspend fun run(force: Boolean): Result = coroutineScope {
        val now = Instant.now()
        val deep = force || now.toEpochMilli() - lastDeep > ProtestEvent.HOUR
        val everything = force || turn == 0
        val group = turn++ % TURNS
        val due = feeds.filterIndexed { i, f -> everything || !f.rotates || i % TURNS == group }
        val gate = Semaphore(8)
        val google = Semaphore(4)
        val health = ConcurrentHashMap<String, Health>()
        val posts = due.map { f ->
            async {
                val left = skip[f.id] ?: 0
                if (left > 0 && !force) { skip[f.id] = left - 1; return@async emptyList() }
                (if (f.kind == Kind.GOOGLE) google else gate).withPermit {
                    if (f.kind == Kind.GOOGLE) delay(Random.nextLong(200, 700))
                    if (f.kind == Kind.GOOGLE && System.currentTimeMillis() < googlePausedUntil) return@withPermit emptyList()
                    try {
                        val list = Parsers.parse(get(f.url(deep, lastPost[f.id])), f)
                        val incremental = !deep && lastPost[f.id] != null
                        if (f.kind == Kind.TELEGRAM) list.mapNotNull { it.url.substringAfterLast('/').toLongOrNull() }.maxOrNull()?.let { lastPost[f.id] = it }
                        failures.remove(f.id); skip.remove(f.id)
                        // A page that loads but holds nothing readable is a failure for direct feeds; an empty search result is normal.
                        health[f.id] = if (list.isEmpty() && f.kind != Kind.GOOGLE && !incremental) Health(false, 0, "No readable posts", now.toEpochMilli()) else Health(true, list.size, null, now.toEpochMilli())
                        list
                    } catch (e: CancellationException) { throw e } catch (e: Exception) {
                        if (f.kind == Kind.GOOGLE && (e.message == "HTTP 429" || e.message == "HTTP 503")) googlePausedUntil = System.currentTimeMillis() + 14 * 60_000
                        val n = (failures[f.id] ?: 0) + 1
                        failures[f.id] = n; skip[f.id] = minOf(12, 1 shl minOf(n - 1, 4)) - 1
                        health[f.id] = Health(false, 0, e.message ?: e.javaClass.simpleName, now.toEpochMilli())
                        emptyList()
                    }
                }
            }
        }.awaitAll().flatten() + x(now, health)

        val articles = read(posts, now)
        val fresh = posts.filter { it.published > now.minusSeconds(48 * 3600) && it.published < now.plusSeconds(3600) }
            .sortedBy { it.published }.flatMap { p -> runCatching { Extractor.extract(p) }.getOrDefault(emptyList()) } + articles
        store.update { it.copy(events = Merger.merge(it.events, fresh, now), health = it.health + health,
            // Only a scan that reached something counts as a scan.
            lastScan = if (health.values.any { h -> h.ok }) now.toEpochMilli() else it.lastScan) }
        if (deep && health.values.any { it.ok }) lastDeep = now.toEpochMilli()
        Result(fresh, health.values.count { it.ok }, health.values.count { !it.ok })
    }

    /** Articles already opened, so that each is downloaded once. */
    private val opened = ConcurrentHashMap.newKeySet<String>()

    /** Opens the few new articles whose headline promises places, on sites whose own feed we read. */
    private suspend fun read(posts: List<Post>, now: Instant): List<ProtestEvent> = coroutineScope {
        val outlets = feeds.filter { it.kind == Kind.RSS }.map { it.name }.toSet()
        posts.filter { it.outlet in outlets && !it.url.startsWith("https://news.google.com") && it.published > now.minusSeconds(24 * 3600) && Articles.wants(it) && it.url !in opened }
            .distinctBy { it.url }.sortedByDescending { it.published }.take(10).map { p ->
                async {
                    try { Articles.extract(p, get(p.url)).also { opened += p.url } }
                    catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
                }
            }.awaitAll().flatten()
    }

    /** Adds posts that arrive outside a scan, such as notifications of the X app. */
    fun ingest(posts: List<Post>) {
        val fresh = posts.flatMap { p -> runCatching { Extractor.extract(p) }.getOrDefault(emptyList()) }
        if (fresh.isNotEmpty()) store.update { it.copy(events = Merger.merge(it.events, fresh, Instant.now())) }
    }

    private fun get(url: String, token: String? = null): String {
        val r = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36")
            .header("Accept-Language", "he,en;q=0.7").apply { token?.let { header("Authorization", "Bearer $it") } }.build()
        http.newCall(r).execute().use { res ->
            if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
            val body = res.body!!
            if (body.contentLength() > 5_000_000) throw IOException("Too large")
            return body.string()
        }
    }

    /** X bills per returned post, so only posts newer than the last one are asked for, up to the daily cap. */
    private fun x(now: Instant, health: MutableMap<String, Health>): List<Post> {
        val s = store.settings.value
        if (s.xToken.isBlank()) { store.update { it.copy(health = it.health - "x") }; return emptyList() }
        val day = now.atZone(ISRAEL).toLocalDate().toString()
        val st = store.state.value
        val used = if (st.xDay == day) st.xCount else 0
        val left = s.xDailyCap - used
        if (left < 10) { health["x"] = Health(true, 0, "Daily limit of ${s.xDailyCap} posts reached", now.toEpochMilli()); return emptyList() }
        return try {
            val url = "$xBase/2/tweets/search/recent".toHttpUrl().newBuilder()
                .addQueryParameter("query", "(הפגנה OR מפגינים OR \"משמרת מחאה\" OR \"חסימת כביש\" OR \"חוסמים את כביש\") lang:he -is:retweet -is:reply")
                .addQueryParameter("max_results", minOf(left, 25).toString()).addQueryParameter("tweet.fields", "created_at,note_tweet")
                .addQueryParameter("expansions", "author_id")
                .apply { if (st.xSince != null && st.lastScan > now.toEpochMilli() - 6 * 24 * ProtestEvent.HOUR) addQueryParameter("since_id", st.xSince) else addQueryParameter("start_time", now.minusSeconds(3 * 3600).toString()) }
                .build().toString()
            val list = Parsers.x(get(url, s.xToken))
            val newest = list.map { it.url.substringAfterLast('/') }.maxWithOrNull(compareBy<String> { it.length }.thenBy { it })
            store.update { it.copy(xSince = newest ?: it.xSince, xDay = day, xCount = used + list.size) }
            health["x"] = Health(true, list.size, null, now.toEpochMilli())
            list
        } catch (e: Exception) {
            health["x"] = Health(false, 0, when (e.message) { "HTTP 401" -> "X rejected the key"; "HTTP 402" -> "No X credit left"; "HTTP 429" -> "X rate limit"; else -> e.message ?: "Error" }, now.toEpochMilli())
            emptyList()
        }
    }
}
