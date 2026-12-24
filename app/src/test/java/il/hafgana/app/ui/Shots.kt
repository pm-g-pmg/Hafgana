package il.hafgana.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.WindowManager
import il.hafgana.engine.*
import java.io.File
import java.time.Instant
import java.time.ZonedDateTime

/** Saves what is on screen, including sheets and dialogs, which live in windows of their own. */
object Shots {
    @Suppress("UNCHECKED_CAST")
    fun take(name: String) {
        val c = Class.forName("android.view.WindowManagerGlobal"); val g = c.getMethod("getInstance").invoke(null)
        val views = c.getDeclaredField("mViews").apply { isAccessible = true }.get(g) as List<View>
        val base = views.first(); val b = Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ARGB_8888); val canvas = Canvas(b)
        for (v in views) if (v.isShown) {
            val p = v.layoutParams as WindowManager.LayoutParams; val at = IntArray(2).also(v::getLocationOnScreen)
            if (v !== base && p.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0) canvas.drawARGB((p.dimAmount * 255).toInt(), 0, 0, 0)
            canvas.save(); if (v !== base) canvas.translate(at[0].toFloat(), at[1].toFloat()); v.draw(canvas); canvas.restore()
        }
        File("build/shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

/** Events for the screens, dated relative to the moment the test runs. */
object Sample {
    val now: Instant = Instant.now()
    private val today = ZonedDateTime.now(ISRAEL).toLocalDate()
    private fun ago(min: Long) = now.minusSeconds(min * 60).toEpochMilli()

    fun event(place: String?, day: Long? = null, time: String? = null, type: List<EventType> = listOf(EventType.DEMONSTRATION), reason: Reason = Reason.ANTI_GOV, by: List<String> = emptyList(),
              legal: Legal = Legal.NOT_STATED, quote: String? = null, roads: List<String> = emptyList(), liveMin: Long? = null, sources: List<SourceRef> = listOf(report("ynet", 30)), end: String? = null, cancelled: Boolean = false, ended: Long? = null, tense: Tense = if (liveMin != null) Tense.NOW else if (day != null) Tense.FUTURE else Tense.UNKNOWN) =
        ProtestEvent("$place-$day-$time-$reason-${type[0]}", place, day?.let { today.plusDays(it).toString() }, time, end, type, reason, by, legal, quote, roads, tense, liveMin?.let(::ago), ended?.let(::ago), cancelled, sources, ago(60))

    fun report(outlet: String, min: Long, category: Category = Category.NEWS, text: String = "הפגנה נגד הממשלה תתקיים מחר בשעה 19:30 בצומת, כך מסרו המארגנים") = SourceRef(outlet, category, "https://example.org/$outlet", text, ago(min))

    val geha = event("geha", type = listOf(EventType.ROAD_BLOCK, EventType.DEMONSTRATION), reason = Reason.DRAFT, by = listOf("Haredi protesters / מפגינים חרדים"), legal = Legal.DECLARED_ILLEGAL,
        quote = "המשטרה הכריזה על ההפגנה כבלתי חוקית והחלה בפינוי המפגינים מכביש 4", roads = listOf("4"), liveMin = 12,
        sources = listOf(report("Police spokesperson", 12, Category.POLICE, "ההפגנה במחלף גהה הוכרזה כבלתי חוקית. כביש 4 חסום לתנועה לשני הכיוונים, הנהגים מתבקשים לבחור בדרכים חלופיות"), report("ynet", 25, text = "מפגינים חרדים חוסמים את כביש 4 במחלף גהה במחאה על מעצר עריק"), report("Kikar HaShabbat", 31, Category.HAREDI, "מחאת ענק במחלף גהה: \"נמות ולא נתגייס\""), report("Times of Israel", 40, text = "Haredi protesters block Route 4 near Bnei Brak over arrest of draft evader")))

    val several = listOf(geha,
        event("kaplan", 1, "19:00", by = listOf("Kaplan Force / כוח קפלן"), legal = Legal.LICENSED, quote = "ההפגנה תתקיים באישור המשטרה", sources = listOf(report("Kaplan Force", 90, Category.ACTIVIST), report("Haaretz", 60)), end = "21:30"),
        event("horev", 1, "20:00", listOf(EventType.VIGIL), Reason.HOSTAGES, listOf("Hostages Families Forum / מטה משפחות החטופים"), Legal.USUALLY_EXEMPT),
        event("chords_bridge", liveMin = 34, type = listOf(EventType.MARCH), reason = Reason.LABOUR, by = listOf("Histadrut / ההסתדרות"), roads = listOf("1", "50"), sources = listOf(report("Kan", 34), report("Walla", 41, text = "אלפי עובדים צועדים כעת בכניסה לירושלים, גשר המיתרים חסום לתנועה"))),
        event("sakhnin", 2, "17:30", listOf(EventType.RALLY), Reason.ARAB_CRIME, sources = listOf(report("Arab48", 200, Category.ARAB), report("Haaretz", 100), report("Walla", 90))),
        event("tapuach", 0, null, listOf(EventType.CLASHES), Reason.SETTLEMENT, legal = Legal.UNLICENSED, tense = Tense.UNKNOWN),
        event("beer_sheva", 3, null, listOf(EventType.STRIKE), Reason.LABOUR), event("shabbat_sq", 3, "12:00", listOf(EventType.PRAYER), Reason.RELIGION), event("paris_sq", 4, "18:00", listOf(EventType.CONVOY), Reason.RIGHT),
        event(null, 1, "08:00", listOf(EventType.CONVOY), Reason.WAR, roads = listOf("1", "6")), event(Places.NATIONWIDE, 5, null, listOf(EventType.STRIKE), Reason.POLICE))

    /** Fifty junctions at the same hour, as on a national protest evening, besides the other events. */
    val many = several + Places.all.filter { it.kind == "junction" && it.id !in setOf("geha", "kaplan", "horev", "chords_bridge", "tapuach") }.take(56).map { event(it.id, 1, "19:30", by = listOf("Kaplan Force / כוח קפלן"), legal = if (it.id == "karkur") Legal.LICENSED else Legal.NOT_STATED) }
}
