package il.hafgana.engine

import java.time.Instant
import java.time.LocalDateTime
import kotlin.test.*

class EngineTest {
    // Wednesday 23 December 2026
    private fun at(s: String): Instant = LocalDateTime.parse(s).atZone(ISRAEL).toInstant()
    private val noon = at("2026-12-23T12:00")
    private fun post(t: String, whenAt: Instant = noon, outlet: String = "ynet", cat: Category = Category.NEWS) = Post(outlet, cat, "https://e.x/${t.hashCode()}/$outlet", t, whenAt)
    private fun ex(t: String, w: Instant = noon) = Extractor.extract(post(t, w))
    private fun one(t: String, w: Instant = noon) = ex(t, w).also { assertEquals(1, it.size, "$it") }.first()

    @Test fun planned() {
        val e = one("הפלג הירושלמי יפגין היום בשעה 17:00 בצומת בר אילן בירושלים במחאה על מעצר עריק. ההפגנה ללא אישור המשטרה")
        assertEquals("bar_ilan_j", e.placeId); assertEquals("2026-12-23", e.date); assertEquals("17:00", e.time)
        assertEquals(Reason.DRAFT, e.reason); assertEquals(Legal.UNLICENSED, e.legal); assertTrue("Peleg" in e.organizers.single())
        assertEquals(Status.UPCOMING, e.status(noon)); assertEquals(Status.LIVE, e.status(at("2026-12-23T18:00"))); assertEquals(Status.ENDED, e.status(at("2026-12-23T21:00")))
    }
    @Test fun roadBlockNow() {
        val e = one("כביש 4 נחסם היום (רביעי) לתנועה בשני הכיוונים במחלף גבעת שמואל עקב הפגנת חרדים במחאה על מעצר עריק")
        assertEquals("givat_shmuel", e.placeId); assertEquals(EventType.ROAD_BLOCK, e.types.first()); assertEquals(listOf("4"), e.roads)
        assertEquals(Status.LIVE, e.status(noon)); assertEquals(Status.ENDED, e.status(at("2026-12-23T17:00"))); assertNull(e.time)
    }
    @Test fun roundup() {
        val e = ex("מוקדי המחאה נגד הממשלה במוצ\"ש:\nתל אביב, צומת קפלן 19:00\nחיפה, מרכז חורב 19:30\nצומת כרכור 18:30\nבאר שבע 20:00").associateBy { it.placeId }
        assertEquals(setOf("kaplan", "horev", "karkur", "beer_sheva"), e.keys)
        assertEquals("19:00", e["kaplan"]!!.time); assertEquals("19:30", e["horev"]!!.time); assertEquals("20:00", e["beer_sheva"]!!.time)
        assertTrue(e.values.all { it.date == "2026-12-26" && it.reason == Reason.ANTI_GOV })
    }
    @Test fun oneLineRoundup() {
        val e = ex("הפגנות הערב: צומת קפלן 19:00, מרכז חורב 19:30, צומת כרכור 18:30").associateBy { it.placeId }
        assertEquals(listOf("19:00", "19:30", "18:30"), listOf("kaplan", "horev", "karkur").map { e[it]!!.time })
    }
    @Test fun legalStates() {
        assertEquals(Legal.LICENSED, one("המשטרה אישרה את ההפגנה הערב בצומת קפלן").legal)
        assertEquals(Legal.DECLARED_ILLEGAL, one("המשטרה הכריזה על ההפגנה בכיכר פריז כבלתי חוקית").legal)
        assertEquals(Legal.UNLICENSED, one("הפגנה בחיפה הערב ללא תיאום עם המשטרה").legal)
        assertEquals(Legal.UNLICENSED, one("המשטרה סירבה לאשר את ההפגנה הערב בחיפה").legal)
        assertEquals(Legal.USUALLY_EXEMPT, one("משמרת מחאה הערב מול הכנסת").legal)
        assertEquals(Legal.NOT_STATED, one("הפגנה הערב בחיפה").legal)
    }
    @Test fun rejected() {
        for (t in listOf("אלפים בהפגנה בלונדון נגד ישראל", "עשרות אלפים הפגינו בביירות", "העצרת הכללית של האו\"ם תתכנס בירושלים", "תאונה קשה: כביש 4 חסום לתנועה במחלף גהה",
            "עצרת זיכרון לרבין בכיכר רבין", "לפני שנה: ההפגנה הגדולה בקפלן", "הפגנת יכולת של מכבי חיפה", "Protesters clash in Tehran")) assertTrue(ex(t).isEmpty(), t)
    }
    @Test fun past() {
        assertEquals(Status.ENDED, one("אמש נערכה הפגנה בבני ברק ובמהלכה נעצרו שלושה").status(noon))
        assertEquals("2026-12-22", one("אמש נערכה הפגנה בבני ברק").date)
        assertEquals("2026-12-20", one("ביום ראשון התקיימה הפגנה בבני ברק").date)
    }
    @Test fun cancelledAndReopened() {
        assertEquals(Status.CANCELLED, one("ההפגנה בצומת קפלן הערב בוטלה").status(noon))
        assertEquals(Status.ENDED, one("כביש 4 נפתח מחדש לתנועה במחלף גהה לאחר הפגנה").status(noon))
    }
    @Test fun ambiguousNames() {
        assertEquals(listOf("jerusalem"), Places.find("הפגנה ברחובות ירושלים").map { it.place.id })
        assertEquals(listOf("rehovot"), Places.find("הפגנה ברחובות, הערב").map { it.place.id })
        assertEquals(emptyList(), Places.find("גורמי מודיעין מעריכים"))
        assertEquals(listOf("modiin_j"), Places.find("בצומת מודיעין").map { it.place.id })
        assertEquals(listOf("modiin_illit"), Places.find("במודיעין עילית").map { it.place.id })
        assertEquals(emptyList(), Places.find("נמסר לכיכר השבת, אריאל שרון"))
        assertEquals(listOf("bnei_brak"), Places.find("תושבי בני ברק").map { it.place.id })
        assertEquals(listOf("tel_aviv"), Places.find("הפגנה בת\"א").map { it.place.id })
    }
    @Test fun dates() {
        val d = java.time.LocalDate.of(2026, 12, 30)
        assertEquals("2027-01-02", Extractor.date("הפגנה 2.1", d).toString())
        assertEquals("2026-12-31", Extractor.date("מחר", d).toString())
        assertEquals("2027-01-03", Extractor.date("ביום ראשון", d).toString())
        assertEquals("2027-01-05", Extractor.date("ב-5 בינואר", d).toString())
        assertNull(Extractor.date("בשעה 19:00", d))
        assertEquals("19:30", Extractor.time("בשעה 7:30 pm").toString().substringAfter("start=").take(5))
        assertEquals("19:00", Extractor.time("בשעה 7 בערב")!!.start.toString())
        assertEquals("18:00", Extractor.time("16:00-18:00")!!.end.toString())
    }
    @Test fun english() {
        val e = one("Haredi protesters are blocking Route 4 near Bnei Brak right now over arrest of yeshiva student")
        assertEquals("bnei_brak", e.placeId); assertEquals(Reason.DRAFT, e.reason); assertEquals(listOf("4"), e.roads); assertEquals(Status.LIVE, e.status(noon))
    }
    @Test fun mergeAcrossOutlets() {
        val a = Extractor.extract(post("הפגנה בצומת קפלן הערב", outlet = "ynet"))
        val b = Extractor.extract(post("כוח קפלן: הערב ב-19:00 הפגנה בצומת קפלן נגד הממשלה, באישור המשטרה", noon.plusSeconds(600), "Kaplan Force", Category.ACTIVIST))
        val c = Extractor.extract(post("הפגנה בצומת קפלן הערב", noon.plusSeconds(900), "Walla"))
        val m = Merger.merge(Merger.merge(emptyList(), a, noon), b + c, noon)
        assertEquals(1, m.size); val e = m[0]
        assertEquals(a[0].id, e.id); assertEquals("19:00", e.time); assertEquals(Legal.LICENSED, e.legal); assertEquals(3, e.outlets); assertEquals(Confidence.HIGH, e.confidence)
        assertEquals(m, Merger.merge(m, a + b + c, noon), "rescanning must change nothing")
    }
    @Test fun differentEventsStayApart() {
        val m = Merger.merge(emptyList(), ex("הפגנה נגד הממשלה בירושלים הערב") + ex("הפגנה נגד חוק הגיוס בירושלים הערב") + ex("הפגנה נגד הממשלה בירושלים מחר"), noon)
        assertEquals(3, m.size)
    }
    @Test fun ranking() {
        val l = ex("הפגנה הערב בחיפה") + ex("הפגנה הערב ברמת גן") + ex("מפגינים חוסמים כעת את כביש 1 בכניסה לירושלים")
        val home = Here(32.084, 34.834)
        assertEquals(listOf("ramat_gan", "chords_bridge", "haifa"), Ranker.sort(l, Sort.NEAREST, home, noon).map { it.placeId })
        assertEquals("chords_bridge", Ranker.sort(l, Sort.SMART, home, noon).first().placeId)
        assertTrue(Ranker.shouldAlert(l[1], home, 10, Confidence.LOW, noon)); assertFalse(Ranker.shouldAlert(l[0], home, 10, Confidence.LOW, noon))
        assertFalse(Ranker.shouldAlert(l[1], home, 10, Confidence.HIGH, noon))
    }
    @Test fun parsers() {
        val g = Catalog.feeds.first { it.kind == Kind.GOOGLE }
        val rss = "<rss><channel><item><title>הפגנה בחיפה - כיכר השבת</title><link>https://news.google.com/a</link><pubDate>Wed, 23 Dec 2026 10:00:00 GMT</pubDate><source url=\"https://www.kikar.co.il\">כיכר השבת</source></item><item><title>undated</title><link>x</link></item></channel></rss>"
        val p = Parsers.rss(rss, g).single()
        assertEquals("הפגנה בחיפה", p.text); assertEquals("Kikar HaShabbat", p.outlet); assertEquals(Category.HAREDI, p.category); assertEquals(noon, p.published)
        val t = Catalog.feeds.first { it.kind == Kind.TELEGRAM }
        val tg = Parsers.telegram("<div class='tgme_widget_message' data-post='x/5'><div class='tgme_widget_message_text'>הפגנה<br/>בחיפה</div><time datetime='2026-12-23T10:00:00+00:00'></time></div>", t).single()
        assertEquals("הפגנה\nבחיפה", tg.text); assertEquals("https://t.me/x/5", tg.url)
        val x = Parsers.x("""{"data":[{"id":"9","author_id":"1","text":"הפגנה בחיפה","created_at":"2026-12-23T10:00:00.000Z"}],"includes":{"users":[{"id":"1","username":"abc"}]}}""").single()
        assertEquals("https://x.com/abc/status/9", x.url)
        assertTrue(Parsers.x("""{"meta":{"result_count":0}}""").isEmpty())
    }
    @Test fun catalogue() {
        assertTrue(Catalog.sourceCount >= 100, "${Catalog.sourceCount}")
        assertEquals(Catalog.feeds.size, Catalog.feeds.map { it.id }.toSet().size)
        assertTrue(Places.all.all { it.lat in 29.4..33.4 && it.lon in 34.2..35.9 }); assertEquals(Places.all.size, Places.all.map { it.id }.toSet().size)
        assertTrue(Places.all.all { it.cityId == null || Places[it.cityId] != null })
    }

    // Headlines seen on 23 December 2026
    @Test fun realCommentaryIsNoEvent() {
        val m = Merger.merge(emptyList(), listOf("Spain pulls out of Eurovision 2027 in protest over Israel's participation", "רכבת ישראל הגישה תלונה בגין הפעלת בלמי החירום שלא לצורך בהפגנה במוצ\"ש",
            "Supreme Court President: Right to Protest Is a Fundamental Right", "נצרת: רחובות ייחסמו לקראת תהלוכת חג המולד, עשרות שוטרים ייפרסו",
            "סגן השר שפר במליאה: \"המשטרה מחויבת לאפשר חופש מחאה\"", "What the media is missing about Israel's right-wing protests").flatMap(::ex), noon)
        assertEquals(emptyList(), m.map { it.sources[0].snippet })
    }
    @Test fun realCityList() {
        val e = ex("נהגים שימו לב: הפגנות בחמישי (24.12) ברחובות, ראשון לציון, ירושלים, אשקלון ובמוקדים נוספים")
        assertEquals(setOf("rehovot", "rishon", "jerusalem", "ashkelon"), e.map { it.placeId }.toSet()); assertTrue(e.all { it.date == "2026-12-24" })
    }
    @Test fun realReportsJoin() {
        val m = Merger.merge(emptyList(), ex("שבוע שלישי ברציפות: הפגנת הימין בקפלן תתקיים במוצ\"ש") + ex("לקראת ההפגנה בקפלן: היערכות המשטרה") + ex("הפגנה נגד הממשלה תתקיים במוצ\"ש בצומת קפלן"), noon)
        assertEquals(1, m.size); assertEquals("2026-12-26", m[0].date); assertEquals(3, m[0].sources.size)
    }
    @Test fun realBlockNow() {
        assertEquals(Status.LIVE, one("ירושלים חסומה הערב בהפגנות הימין").status(noon))
        assertEquals(Status.LIVE, one("Police: Protesters blocking entrance to Jerusalem near Chords Bridge").status(noon))
        val r = one("Haredi Protesters Block Route 4, Set Fire to Tree Over Military Deserter's Arrest"); assertEquals(listOf("4"), r.roads); assertEquals(Status.LIVE, r.status(noon))
    }
    @Test fun ownChannelIsNotConfirmation() {
        val m = Merger.merge(emptyList(), Extractor.extract(post("הפגנה הערב בחיפה", outlet = "ynet")) + Extractor.extract(post("הפגנה הערב בחיפה", outlet = "ynet Telegram")), noon)
        assertEquals(1, m.single().outlets)
    }
    @Test fun realUndatedFlash() {
        val e = Merger.merge(emptyList(), ex("תיעוד מההתפרעויות באופקים: מפגינים נגד הממשלה הציתו פחים"), noon).single()
        assertEquals(Status.UNKNOWN, e.status(noon)); assertFalse(Ranker.shouldAlert(e, null, null, Confidence.LOW, noon))
    }
    @Test fun hoursBeforeOrAfterPlaces() {
        val e = ex("הפגנות היום: בשעה 17:00 בצומת כרכור ובשעה 18:00 בצומת רעננה").associate { it.placeId to it.time }
        assertEquals(mapOf<String?, String?>("karkur" to "17:00", "raanana_j" to "18:00"), e)
    }
    // Same structure as the junction articles of 23 December 2026, shortened and reworded.
    @Test fun junctionArticle() {
        val p = post("נהגים שימו לב: אלו הכבישים בהם ייערכו מחאות בחמישי")
        assertTrue(Articles.wants(p))
        val html = "<nav><p>תפריט ארוך מאוד עם הפגנה בצומת גולני מחר בשעה 12:00 שאינו חלק מן הכתבה</p></nav>" + listOf(
            "שבוע אחרי שמפגינים חסמו את הכביש בצומת מגידו, המפגינים צפויים לשוב מחר (ה') במחאה נגד הממשלה.",
            "בתנועת \"אם תרצו\" קראו לציבור לצאת מחר בשעה 19:30 לעשרות צמתים ברחבי הארץ ובחלק מהמוקדים יחלו המחאות מוקדם יותר.",
            "בשעה 17:00 צפויה להתקיים מחאה סמוך למדיטק בחולון ובשעה 18:00 בצומת פארק המדע ברחובות.",
            "בחיפה ובצפון יחלו ההפגנות בשעה 19:00 במרכז חורב בחיפה ובצומת קריית אתא. כחצי שעה לאחר מכן יתקיימו מחאות בצמתים גומא, ראש פינה, כברי, צמח, פוריה, גולני ונהלל.",
            "מוקדי מחאה נוספים מתוכננים בצומת פולג, בצומת רעננה ובכיכר הבימה.").joinToString("") { "<p>$it</p>" }
        val e = Articles.extract(p, html).associateBy { it.placeId }
        assertEquals(setOf("mediatek", "science_park", "horev", "kiryat_ata_j", "gome", "rosh_pina", "kabri", "tzemach", "poria", "golani", "nahalal", "poleg", "raanana_j", "habima"), e.keys)
        assertTrue(e.values.all { it.date == "2026-12-24" && it.status(noon) == Status.UPCOMING && it.reason == Reason.ANTI_GOV && "Im Tirtzu" in it.organizers.single() })
        assertEquals(listOf("17:00", "18:00", "19:00", "19:00", "19:30", "19:30", "19:30"), listOf("mediatek", "science_park", "horev", "kiryat_ata_j", "gome", "nahalal", "habima").map { e[it]!!.time })
    }
}
