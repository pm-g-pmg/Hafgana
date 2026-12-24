package il.hafgana.engine

import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** One test per kind of mistake that was found in real posts. The sentences are made up. */
class AccuracyTest {
    /** Wednesday, 23 December 2026, 12:00 in Israel. */
    private val noon = at(23, 12)
    private fun at(day: Int, hour: Int, minute: Int = 0) = LocalDate.of(2026, 12, day).atTime(hour, minute).atZone(ISRAEL).toInstant()
    private fun post(t: String, w: Instant = noon, outlet: String = "ynet", cat: Category = Category.NEWS) = Post(outlet, cat, "https://e.x/${t.hashCode()}/$outlet", t, w)
    private fun ex(t: String, w: Instant = noon, cat: Category = Category.NEWS, outlet: String = "ynet") = Extractor.extract(post(t, w, outlet, cat))
    private fun one(t: String, w: Instant = noon, cat: Category = Category.NEWS) = ex(t, w, cat).also { assertEquals(1, it.size, "$t -> $it") }.single()
    private fun alerts(t: String, w: Instant = noon, cat: Category = Category.NEWS) = Merger.merge(emptyList(), ex(t, w, cat), w).filter { it.status(w) == Status.LIVE || it.status(w) == Status.UPCOMING }
    private fun quiet(t: String, w: Instant = noon, cat: Category = Category.NEWS) = assertTrue(alerts(t, w, cat).isEmpty(), "$t -> ${alerts(t, w, cat)}")

    @Test fun cancelledOrMoved() {
        assertEquals(Status.CANCELLED, one("ההפגנה בצומת כרכור הערב בוטלה").status(noon))
        val moved = one("ההפגנה בקפלן נדחתה ליום שישי בשעה 18:00")
        assertFalse(moved.cancelled); assertEquals("2026-12-25", moved.date); assertEquals("18:00", moved.time)
        val m = ex("הערב | 20:00 | שער בגין\nשימו לב, אין הערב הפגנה בכיכר הבימה", cat = Category.ACTIVIST).associateBy { it.placeId }
        assertTrue(m.getValue("habima").cancelled); assertFalse(m.getValue("begin_gate").cancelled)
        // A petition that is rejected is not a cancelled protest.
        assertFalse(one("בג\"ץ דחה את העתירה נגד ההפגנה בצומת קפלן הערב").cancelled)
        assertFalse(one("ההפגנה הערב בחיפה לא בוטלה").cancelled)
    }
    @Test fun permits() {
        assertEquals(Legal.UNLICENSED, one("ההפגנה הערב בחיפה: טרם התקבל אישור משטרה").legal)
        assertEquals(Legal.UNLICENSED, one("הפגנה הערב בחיפה, הבקשה לרישיון נדחתה").legal)
        assertEquals(Legal.NOT_STATED, one("הפגנה הערב בחיפה נגד בנייה ללא אישור").legal)
        assertEquals(Legal.NOT_STATED, one("הפגנה הערב בחיפה.\nתושב העיר נעצר בגין שהייה ללא אישור").legal)
    }
    @Test fun accidentsAndOtherClosures() {
        for (t in listOf("כביש 6 נחסם לתנועה בעקבות תאונה", "חפץ חשוד: צומת קפלן חסום", "צומת גהה חסום בשל עבודות תשתית")) assertTrue(ex(t).isEmpty(), t)
        assertEquals(EventType.ROAD_BLOCK, one("מפגינים חסמו את צומת כרכור").types.first())
    }
    @Test fun reopenedRoadEndsIt() {
        val live = ex("מפגינים חוסמים כעת את צומת נהריה", at(23, 20))
        val open = ex("צומת נהריה נפתח מחדש לתנועה לאחר שהמפגינים פונו", at(23, 21), outlet = "Kan")
        assertEquals(Status.LIVE, live.single().status(at(23, 20, 10)))
        assertEquals(Status.ENDED, Merger.merge(live, open, at(23, 21)).single().status(at(23, 21, 1)))
    }
    @Test fun peopleAndInstitutionsAreNoVenue() {
        assertEquals(listOf("kaplan"), ex("תושב חיפה נעצר בהפגנה שמתקיימת כעת בצומת קפלן").map { it.placeId })
        quiet("תושב קריית אתא נעצר בחשד לתקיפת שוטר בהפגנה")
        quiet("ראש עיריית נתניה מגנה את האלימות בהפגנות")
    }
    @Test fun streetsAreNotRehovot() {
        assertTrue(ex("מחר כולם ברחובות, החל מ-7 בבוקר! מחאה בכל רחבי הארץ", cat = Category.ACTIVIST).none { it.placeId == "rehovot" })
        assertEquals("rehovot", one("הפגנה הערב ברחובות").placeId)
        assertEquals(setOf("rehovot", "ashkelon"), ex("הפגנות מחר ברחובות, אשקלון").map { it.placeId }.toSet())
    }
    @Test fun shortNames() {
        for (t in listOf("אלף מפגינים חוסמים את איילון לשני הכיוונים", "עימותים בין שוטרים למפגינים באיילון", "ההפגנה: אילון נחסם בשני הכיוונים", "איילון צפון חסום על ידי מפגינים")) assertEquals(listOf("ayalon"), Places.find(t).map { it.place.id }, t)
        for (t in listOf("עמי איילון בהפגנה", "הפגנה מול קניון איילון", "השר אילון נגד המפגינים")) assertTrue(Places.find(t).isEmpty(), t)
        assertEquals("habima", one("מחר ב-19:30 כולם מגיעים להפגנה בהבימה").placeId)
    }
    /** What the blind audit of unseen posts turned up; worded anew. */
    @Test fun auditFindings() {
        quiet("הערב לא תתקיים הפגנה בבלפור", cat = Category.ACTIVIST)
        quiet("סיום המחאות בחדרה וברעננה: שלושה חשודים נעצרו\nבצומת רעננה חסמו מפגינים את הכביש")
        quiet("שוטרים פיזרו חסימת כביש בכיכר פריז - נעצר חשוד\nהבוקר חסמו מפגינים את הכביש בכיכר פריז בירושלים")
        quiet("יצאנו להפגין הבוקר מול הכנסת. אנחנו נמשיך!", cat = Category.ACTIVIST)
        quiet("הפנינג חנוכה בבאר שבע, כולם מוזמנים!\nיום חמישי בשעה 16:30", cat = Category.ACTIVIST)
        quiet("קמנו הבוקר להפגין מול בית המשפט", cat = Category.ACTIVIST)
        quiet("שוטרים פיזרו חסימת כביש בכיכר פריז - נעצר חשוד\nהבוקר חסמו מפרי סדר את הכביש בכיכר פריז בירושלים, במחאה על מעצר\nהשוטרים ניתקו את השרשראות\nבמקום נעצר חשוד")
        assertTrue(ex("ניפגש מחר ברחובות, בצמתים ובכל הארץ להפגנה!", cat = Category.ACTIVIST).none { it.placeId == "rehovot" })
        assertEquals("2026-12-26", ex("מוצ\"ש 26.12 | 19:30 | הפגנה\nהבוקר ברדיו הודה חבר כנסת שאין תוכנית\nיציאה לצעדה: 19:30 בכיכר הבימה", cat = Category.ACTIVIST).single { it.placeId == "habima" }.date)
        assertEquals("aluf_sade", one("כביש 4 חסום במחלף אלוף שדה עקב מחאה על מעצרו של עריק בנתב\"ג").placeId)
        assertEquals(listOf<String?>("knesset"), ex("בואו להפגין איתנו מחר. 19:30 מול הכנסת, רחוב קפלן בירושלים", cat = Category.ACTIVIST).map { it.placeId })
        assertTrue(ex("הפגנה מחר בכיכר הבימה בעקבות פיטורי ראש השב\"כ").none { it.reason == Reason.LABOUR })
        assertEquals("20:30", ex("מחר\n19:30 צעדה מגשר המיתרים לכיכר פריז\n20:30 הפגנה בכיכר פריז", cat = Category.ACTIVIST).single { it.placeId == "paris_sq" }.time)
        assertTrue(ex("שוטרים פועלים בשלושה מוקדי מחאה\nהפרות סדר וחסימת כביש ברחוב בר אילן\nבמקביל מתקיימת מחאה מאושרת סמוך לכנסת").none { it.placeId == "bar_ilan_j" && it.legal == Legal.LICENSED })
    }
    /** "השבת 48 חטופים" is the return of 48 hostages, not Saturday the 48th. */
    @Test fun returningIsNotSaturday() = assertEquals("2026-12-23", one("19:00 | צעדה הערב בכיכר הבימה למען השבת 48 חטופים", cat = Category.ACTIVIST).date)
    @Test fun slogansAreNotNow() {
        quiet("בחירות עכשיו! תרמו למחאה בכיכר הבימה", cat = Category.ACTIVIST)
        assertEquals(Status.UPCOMING, one("מוצ\"ש 20:00 כיכר הבימה. כולם הביתה עכשיו! בואו להפגנה", cat = Category.ACTIVIST).status(noon))
    }
    @Test fun tomorrowAfterMidnight() {
        // Written at 00:40, "tomorrow" may be today: no date rather than a wrong one.
        assertNull(Extractor.date("הפגנה מחר בחיפה", LocalDate.of(2026, 12, 24), false, 0))
        assertEquals(LocalDate.of(2026, 12, 24), Extractor.date("הפגנה מחר, חמישי, בחיפה", LocalDate.of(2026, 12, 24), false, 0))
        assertEquals(LocalDate.of(2026, 12, 25), Extractor.date("הפגנה מחר בחיפה", LocalDate.of(2026, 12, 24), false, 9))
    }
    @Test fun unclearTomorrowIsKeptWithoutAlert() {
        val night = Instant.parse("2026-12-23T23:10:00Z"); val morning = night.plusSeconds(8 * 3600)
        fun read(s: String, at: Instant, url: String) = Extractor.extract(Post("t", Category.NEWS, url, s, at))
        val first = Merger.merge(emptyList(), read("מחר בשעה 19:00 הפגנה נגד הממשלה בצומת קפלן", night, "https://x/1"), night)
        assertEquals(listOf("kaplan" to null), first.map { it.placeId to it.date }); assertEquals(Status.UNKNOWN, first[0].status(night))
        assertFalse(Ranker.shouldAlert(first[0], null, null, Confidence.LOW, night))
        // A later report with the day completes it.
        val then = Merger.merge(first, read("הפגנה נגד הממשלה היום בשעה 19:00 בצומת קפלן", morning, "https://x/2"), morning).single()
        assertEquals("2026-12-24", then.date); assertEquals(first[0].id, then.id); assertEquals(Status.UPCOMING, then.status(morning))
    }
    @Test fun arabicPlacesAndChristmasParade() {
        assertEquals(listOf("paris_sq"), ex("مظاهرة الليلة الساعة 20:00 في ساحة باريس في القدس ضد الحكومة").map { it.placeId })
        assertTrue(ex("إغلاق شوارع اليوم في الناصرة بسبب مسيرة عيد الميلاد الساعة 15:00").isEmpty())
        assertTrue(ex("כבישים ייחסמו היום בנצרת לרגל תהלוכת חג המולד בשעה 15:00").isEmpty())
        assertEquals("umm_al_fahm", ex("مظاهرة اليوم الساعة 17:00 في أم الفحم ضد الجريمة").single().placeId)
    }
    @Test fun articleTextOutsideParagraphs() {
        val body = "מחר (חמישי) מתוכננות הפגנות נגד הממשלה בצומת כרכור, בצומת רעננה ובצומת פולג. " + "המארגנים קוראים לציבור להגיע בזמן ולשמור על החוק ועל הסדר. ".repeat(4)
        val p = Post("Ice", Category.NEWS, "https://x/9", "אלו הכבישים שעשויים להיחסם מחר בעקבות הפגנות", Instant.parse("2026-12-23T12:00:00Z"))
        val e = Articles.extract(p, "<form><article><div class=text>$body</div></article></form>")
        assertEquals(setOf("karkur", "raanana_j", "poleg"), e.map { it.placeId }.toSet()); assertTrue(e.all { it.time == null }, "no hour is made up")
    }
    @Test fun daysAndRanges() {
        val wed = LocalDate.of(2026, 12, 23)
        assertEquals(LocalDate.of(2026, 12, 26), Extractor.date("ההפגנה במוצ\"ש", wed))
        assertEquals(LocalDate.of(2026, 12, 19), Extractor.date("ההפגנה במוצ\"ש האחרון", wed))
        assertEquals(LocalDate.of(2026, 12, 25), Extractor.date("שישי, 12:00 - כיכר הבימה", wed))
        assertEquals(LocalDate.of(2026, 12, 27), Extractor.date("27-29/12 בכיכר החטופים", wed))
        assertEquals(LocalDate.of(2026, 12, 28), Extractor.date("27-29/12 בכיכר החטופים", LocalDate.of(2026, 12, 28)))
        assertNull(Extractor.date("מחדל 7.10", wed)); assertNull(Extractor.date("שומרים 24/7", wed))
        val e = one("ניפגש להפגין ביום חמישי בצמתים ובמוצאי שבת הקרובה בדרך בגין", cat = Category.ACTIVIST)
        assertEquals("2026-12-26", e.date)
    }
    @Test fun noInventedHours() {
        assertNull(one("הפגנה תתקיים בקפלן במוצ\"ש, בצאת השבת").time)
        assertNull(Extractor.time("נפגשים בשעה 7"))
        assertNull(Extractor.time("עודכן ב-19:42"))
        assertNull(one("הפגנה הערב בחיפה. הרכבת האחרונה תצא ב-23:38 מחיפה").time)
        assertEquals("19:00", Extractor.time("בשעה 7 בערב")!!.start.toString())
    }
    @Test fun tonightLateInTheEvening() {
        assertEquals(Status.UPCOMING, one("הפגנה הערב בנהריה").status(noon))
        quiet("המשטרה עצרה הערב 10 חשודים במהלך המחאה בנהריה", at(23, 22, 50))
        quiet("ההפגנה הערב בירושלים: חבר כנסת הופל לרצפה", at(23, 23, 46))
    }
    @Test fun lateNightIsOneEvent() {
        val a = ex("מפגינים חוסמים כעת את צומת גהה", at(23, 22, 50)); val b = ex("צומת גהה עדיין חסום על ידי מפגינים", at(24, 0, 10), outlet = "Kan")
        val m = Merger.merge(a, b, at(24, 0, 11)).single()
        assertEquals("2026-12-23", m.date); assertEquals(Status.LIVE, m.status(at(24, 0, 12))); assertEquals(a[0].id, m.id)
        assertEquals(listOf(m), Merger.merge(listOf(m), a + b, at(24, 0, 11)))
    }
    @Test fun roundupsDoNotLeak() {
        val e = ex("כותרות הערב:\n1. הפגנה הערב בחיפה\n2. המשטרה הכריזה על התקהלות בלתי חוקית בצומת גהה\n3. עסקת החטופים: דיון בקבינט").first { it.placeId == "haifa" }
        assertEquals(Reason.UNKNOWN, e.reason); assertEquals(Legal.NOT_STATED, e.legal)
        val two = ex("שוטר הדף ילד בהפגנה באילת; מפגינים חסמו את צומת נהריה", at(23, 21)).associateBy { it.placeId }
        assertEquals(Status.LIVE, two.getValue("nahariya").status(at(23, 21))); assertFalse(two["eilat"]?.types.orEmpty().contains(EventType.ROAD_BLOCK))
    }
    @Test fun mentionedIsNotOrganiser() {
        assertTrue(one("הפגנה נגד תנועת אם תרצו הערב בחיפה").organizers.none { "Tirtzu" in it })
        assertTrue(one("תנועת אם תרצו תפגין הערב בצומת קפלן").organizers.any { "Tirtzu" in it })
        assertEquals(Reason.UNKNOWN, one("הפגנה הערב בכיכר החטופים").reason)
    }
    @Test fun listOfJunctions() {
        val l = ex("אלו הצמתים שבהם יפגינו היום בשעה 17:00:\nצומת כרכור\nצומת פולג\nמרכז חורב\nתרמו למאבק בקישור")
        assertEquals(setOf("karkur", "poleg", "horev"), l.map { it.placeId }.toSet()); assertTrue(l.all { it.time == "17:00" })
        assertEquals(listOf<String?>(Places.NATIONWIDE), ex("הערב הפגנות ב-42 צמתים, מצומת גומא בצפון ועד שדרות בדרום").map { it.placeId })
    }
    @Test fun strikesAndFiguresOfSpeech() {
        for (t in listOf("שביתת רעב של אסיר בחיפה", "הפסקת אש: שביתת אש בעזה", "הפגנת יכולת של מכבי נתניה", "Tel Aviv stocks rally as shares jump")) quiet(t)
    }
    @Test fun arabic() {
        val e = ex("مظاهرة اليوم في حيفا الساعة 18:00 ضد الجريمة")
        assertEquals("haifa", e.single().placeId); assertEquals("18:00", e.single().time)
        assertTrue(ex("مظاهرة حاشدة في بيروت").isEmpty())
    }
    @Test fun cityAndSpotAreOneEvent() {
        val city = ex("מפגינים חוסמים כעת כבישים בירושלים", at(23, 20)); val spot = ex("מפגינים חוסמים כעת את גשר המיתרים", at(23, 20, 5), outlet = "Kan")
        for (order in listOf(city + spot, spot + city)) {
            val m = Merger.merge(emptyList(), order, at(23, 20, 6)); assertEquals("chords_bridge", m.single().placeId)
            assertEquals(m, Merger.merge(m, order, at(23, 20, 6)))
        }
        // With two spots nobody knows which one the city report means.
        val other = ex("מפגינים חוסמים כעת את צומת בר אילן בירושלים", at(23, 20, 6), outlet = "Walla")
        assertEquals(3, Merger.merge(emptyList(), spot + other + city, at(23, 20, 7)).size)
    }
    @Test fun roadAndJunctionAreOneEvent() {
        val m = Merger.merge(emptyList(), ex("כביש 4 נחסם על ידי מפגינים", at(23, 1)) + ex("מפגינים חוסמים את כביש 4 במחלף גהה", at(23, 1, 5), outlet = "Kan"), at(23, 1, 6))
        assertEquals("geha", m.single().placeId); assertEquals(2, m.single().outlets)
    }
    @Test fun twoProtestsAtOnePlaceAndDay() {
        val m = Merger.merge(emptyList(), ex("הפגנה בקפלן היום בשעה 13:00") + ex("הפגנה בקפלן היום בשעה 20:00", outlet = "Kan"), noon)
        assertEquals(2, m.size)
        assertEquals(2, Merger.merge(emptyList(), ex("הפגנה בכיכר הבימה: שישי 25.12 12:00\nהפגנה בכיכר הבימה: שבת 26.12 19:00", cat = Category.ACTIVIST), noon).size)
    }
    @Test fun chatsConfirmNothing() {
        val t = "הפגנה הערב בחיפה"
        val chats = ex(t, cat = Category.X, outlet = "WhatsApp group") + ex(t, cat = Category.X, outlet = "Telegram") + ex(t, cat = Category.X, outlet = "X: someone") + ex(t, cat = Category.X, outlet = "X: another")
        val m = Merger.merge(emptyList(), chats, noon).single()
        assertEquals(Confidence.LOW, m.confidence); assertEquals(1, m.outlets)
        val n = Merger.merge(listOf(m), ex(t), noon).single()
        assertEquals(Confidence.LOW, n.confidence); assertEquals(1, n.outlets)
        assertEquals(Confidence.MEDIUM, Merger.merge(listOf(n), ex(t, outlet = "Kan"), noon).single().confidence)
    }
    @Test fun copiesConfirmNothing() {
        val t = "לפני זמן קצר החלה מחאה בצומת בר אילן בירושלים, במהלכה החלו מפגינים לחסום את הצומת ולגרום לשיבושי תנועה במקום. קצין משטרה הודיע למפגינים לפנות את הציר"
        val m = Merger.merge(emptyList(), ex(t, outlet = "Amit Segal") + ex("דוברות המשטרה:\n$t", outlet = "Kan") + ex("$t\nהצטרפו לערוץ", outlet = "Walla"), noon).single()
        assertEquals(1, m.outlets); assertEquals(Confidence.LOW, m.confidence)
    }
    @Test fun feedDates() {
        val f = Catalog.feeds.first { it.kind == Kind.RSS }
        fun at(d: String) = Parsers.rss("<rss><channel><item><title>הפגנה</title><link>l</link><pubDate>$d</pubDate></item></channel></rss>", f).singleOrNull()?.published
        val want = Instant.parse("2026-12-23T23:07:31Z")
        assertEquals(want, at("2026/12/24 01:07:31"))
        assertEquals(want, at("Thu, 24 Dec 2026 01:07:31 IST"))
        assertEquals(want, at("Wed, 23 Dec 2026 23:07:31 GMT")); assertEquals(want, at("Thu, 24 Dec 2026 01:07:31 +0200"))
        assertEquals(want, at("<![CDATA[Thu, 24 Dec 2026 01:07:31 +0200]]>")); assertEquals(want, at("2026-12-24T01:07:31+02:00"))
        assertEquals(Instant.parse("2026-07-01T09:00:00Z"), at("2026/07/01 12:00:00"))
        assertNull(at("yesterday"))
    }
    @Test fun imagesInTextAreRemoved() {
        val f = Catalog.feeds.first { it.kind == Kind.RSS }
        val p = Parsers.rss("<rss><channel><item><title>הפגנה בחיפה</title><link>l</link><description>&amp;lt;img src=\"https://e.x/a.jpg\"&amp;gt; עשרות מפגינים</description><pubDate>Wed, 23 Dec 2026 10:00:00 GMT</pubDate></item></channel></rss>", f).single()
        assertFalse("img" in p.text, p.text)
    }
    @Test fun longInputStaysFast() {
        val worst = listOf("הפגנה ".repeat(3000), "הפגנה בחיפה " + "א".repeat(20000), "מחאה 1".repeat(3000), "<".repeat(9000) + "הפגנה", "הפגנה, ".repeat(3000), "הפגנה בכיכר הבימה 19:00\n".repeat(800), " ".repeat(20000) + "מחאה", "protest at the block the ".repeat(900), "הפגנה\n\n".repeat(3000), "12.12.".repeat(3000) + " מחאה", "מפגינים חוסמים " + "כביש 1, 2, 3, 4 ו-5 ".repeat(900))
        for (c in listOf(Category.NEWS, Category.ACTIVIST)) for (w in worst) {
            val t = System.nanoTime(); Extractor.extract(post(w, cat = c)); val ms = (System.nanoTime() - t) / 1_000_000
            assertTrue(ms < 1500, "${w.take(30)}: $ms ms")
        }
    }
    @Test fun storedEventsStillLoad() {
        val e = one("הפגנה הערב בחיפה בשעה 19:00")
        val j = kotlinx.serialization.json.Json.encodeToString(ProtestEvent.serializer(), e)
        assertFalse("voices" in j); assertEquals(e, kotlinx.serialization.json.Json.decodeFromString(ProtestEvent.serializer(), j)); assertNotNull(e.start)
    }
}
