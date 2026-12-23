package il.hafgana.engine

import org.junit.Assume
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPInputStream
import kotlin.test.Test

/** Runs the real catalogue once and writes what the app would show. Only when HAFGANA_LIVE names an output file. */
class LiveCheck {
    @Test fun live() {
        val out = System.getenv("HAFGANA_LIVE"); Assume.assumeTrue(out != null)
        val now = File(System.getenv("HAFGANA_LIVE") + ".d").let { if (it.exists()) Instant.ofEpochMilli(it.lastModified()) else Instant.now() }; val report = StringBuilder(); val pool = Executors.newFixedThreadPool(8)
        for (deep in listOf(true, false)) {
            val bytes = AtomicLong(); val last = HashMap<String, Long>()
            val got = Catalog.feeds.filter { !it.rotates || deep && System.getenv("HAFGANA_LIVE_GROUPS") != null }.map { f -> pool.submit<Pair<Feed, Result<List<Post>>>> {
                f to runCatching {
                    val since = if (deep || f.kind != Kind.TELEGRAM) null else Parsers.parse(fetch(f.url, AtomicLong()), f).maxOf { it.url.substringAfterLast('/').toLong() }
                    Parsers.parse(fetch(f.url(deep, since), bytes), f)
                }
            } }.map { it.get() }
            val posts = got.flatMap { it.second.getOrDefault(emptyList()) }
            report.appendLine("== deep=$deep feeds=${got.size} sources=${Catalog.sourceCount} failed=${got.filter { it.second.isFailure }.map { it.first.id to it.second.exceptionOrNull()?.message }} posts=${posts.size} wireKB=${bytes.get() / 1024}")
            if (!deep) break
            report.appendLine("100-item cap: " + got.filter { it.second.getOrNull()?.size == 100 }.map { it.first.id })
            val fresh = posts.filter { it.published > now.minusSeconds(48 * 3600) }.sortedBy { it.published }
            val events = run {
                val names = Catalog.feeds.filter { it.kind == Kind.RSS }.map { it.name }.toSet()
                val read = fresh.filter { it.outlet in names && !it.url.startsWith("https://news.google.com") && Articles.wants(it) }.distinctBy { it.url }.map { p -> p to runCatching { Articles.extract(p, fetch(p.url, bytes)) } }
                read.forEach { (p, r) -> report.appendLine("ARTICLE ${p.outlet}: ${p.text.lineSequence().first().take(90)} -> ${r.exceptionOrNull() ?: r.getOrThrow().map { it.placeId + " " + it.time }}") }
                Merger.merge(emptyList(), fresh.flatMap(Extractor::extract) + read.flatMap { it.second.getOrDefault(emptyList()) }, now)
            }
            val shown = Ranker.sort(events, Sort.SMART, Here(32.084, 34.834), now)
            report.appendLine("fresh=${fresh.size} protestLike=${fresh.count { Extractor.isProtest(Text.normalize(it.text)) }} events=${events.size} by ${events.groupingBy { it.status(now) }.eachCount()}")
            shown.filter { it.status(now) < Status.ENDED }.forEach { e ->
                report.appendLine("\n[${e.status(now)}] ${e.placeId} ${e.date} ${e.time} ${e.types} ${e.reason} ${e.legal} roads=${e.roads} by=${e.organizers} outlets=${e.outlets}")
                e.sources.take(3).forEach { report.appendLine("   - ${it.outlet} ${it.published.let(Instant::ofEpochMilli)}: ${it.snippet.take(170)}") }
            }
        }
        File(out!!).writeText(report.toString())
    }
    /** Answers are kept next to the report so that a rule change can be re-checked at once on the same data. */
    private fun fetch(u: String, n: AtomicLong): String {
        val f = File(System.getenv("HAFGANA_LIVE") + ".d", u.hashCode().toUInt().toString(36))
        if (f.exists()) return f.readText()
        return download(u, n).also { f.parentFile.mkdirs(); f.writeText(it) }
    }
    private fun download(u: String, n: AtomicLong): String {
        val c = URI(u).toURL().openConnection() as HttpURLConnection
        c.connectTimeout = 12000; c.readTimeout = 15000; c.setRequestProperty("Accept-Encoding", "gzip"); c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
        val b = c.inputStream.readBytes(); n.addAndGet(b.size.toLong())
        return (if (c.contentEncoding == "gzip") GZIPInputStream(b.inputStream()).readBytes() else b).decodeToString()
    }
}
