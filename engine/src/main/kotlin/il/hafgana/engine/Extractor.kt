package il.hafgana.engine

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/** Turns one post into zero or more events (one per place). Every rule is a plain pattern so that it can be tested. */
object Extractor {
    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)
    /** Hebrew word start, allowing the usual one-letter prefixes. */
    private const val W = "(?<![א-ת])[ושהבלמכ]{0,3}"

    private val protest = rx("$W(הפגנ(ה|ת|ות)|מפגינ(ים|ות)|מוחים|מחאה|מחאת|מחאות|יפגינו|להפגין|הפגינו|משמר(ת|ות) מחאה|תהלוכ(ה|ת)|צעד(ה|ת)|עצר(ת|ות)|שביתה|שיירת)(?![א-ת])|\\b(protest(s|ers|ing)?|demonstrat(ion|ions|ors|ing)|rally|sit-in|general strike)\\b")
    private val blocked = rx("$W(חסימ(ה|ת|ות)|חוסמ(ים|ות)|חסמו|נחסמ?(ה|ו)?|נחסם|חסו(ם|מה|מים)|יחסמו|לחסום)(?![א-ת])|\\bblock(ed|ing)? (the )?(road|highway|route|junction|traffic)")
    private val notGathering = rx("העצרת הכללית|עצרת (ה)?או\"ם|עצרת (ה)?זיכרון|עצרת (ה)?זכרון|שביתת רעב|שביתת אש|הפגנת (יכולת|כוח|עליונות|כדורגל)|הפגנתי|מכתב מחאה|קול מחאה|הצבעת מחאה|(חופש|זכות) (ה)?(מחאה|הפגנה|להפגין)|תהלוכת (ה)?(חג ה?מולד|לפידים|חנוכה|פורים)|מצעד (פורים|עדלאידע)|צעדת ירושלים|in protest (at|over|of)|to protest israel|right to protest|freedom of protest|christmas (march|parade)|protest vote|protest song")
    private val abroad = rx("$W(לונדון|פריז|ביירות|טהרן|איראן|ניו יורק|וושינגטון|ברלין|אמסטרדם|לבנון|טורקיה|איסטנבול|מדריד|ברצלונה|רומא|סידני|אוסטרליה|קולומביה|הרווארד|קהיר|עמאן|גאורגיה|סרביה|צרפת|בריטניה|גרמניה|ספרד|ארה\"ב|אוקראינה|רוסיה|אירוויזיון)(?![א-ת])|\\b(london|paris(?! square)|beirut|tehran|iran|new york|washington|berlin|amsterdam|lebanon|istanbul|madrid|spain|eurovision|sydney|australia|columbia)\\b")
    private val nationwide = rx("ברחבי הארץ|בכל הארץ|\\d+ (צמתים|מוקדים)|עשרות מוקדים|מוקדים ברחבי|across (israel|the country)|nationwide")
    private val cancelledRx = rx("(הפגנה|מחאה|עצרת|תהלוכה|צעדה)[^.\\n]{0,40}(בוטלה|מבוטלת|נדחתה|לא תתקיים)|(ביטול|דחיית) ה?(הפגנה|מחאה|עצרת|תהלוכה)|(protest|rally|march)[^.\\n]{0,30}(cancelled|canceled|postponed|called off)")
    private val endedRx = rx("נפתח(ה|ו)? (מחדש )?לתנועה|הסתיימ(ה|ו)|ההפגנה פוזרה|המפגינים (פונו|התפזרו)|חזרה לשגרה|reopened to traffic|has ended")
    private val nowRx = rx("(?<![א-ת])(כעת|כרגע|עכשיו|בשעה זו|בשעות אלו|בשעות אלה|ברגעים אלו|ברגעים אלה|מתקיימת|מתקיימות|חוסמים|חסום|חסומה|חסומים|חסומות|מפגינים כבר|חסמו|נחסם|נחסמה|נחסמו)(?![א-ת])|right now|currently|under ?way|are blocking|blocking (the )?(entrance|road|route|highway|junction)|is blocked|(protesters|demonstrators|haredim|activists) block ")
    private val futureRx = rx("(?<![א-ת])ו?(ש|ה)?(ת?י?יערך|ת?י?יערכו|ייערכו|תיערך|תתקיים|יתקיימו|יתקיים|צפוי(ה|ים|ות)?|מתוכננ(ת|ות|ים)|יפגינו|יחסמו|יצעדו|תצא|תחל|יתחיל|קוראים|קריאה|הצטרפו|בואו|נפגשים|נפגין|נצעד|להפגין|לקראת|היערכות|נערכת|נערכים|תתגבר|תתוגבר|יתגבר|יתוגבר|ייחסמו|תפעיל|מחר|מחרתיים|הערב|ייצאו)(?![א-ת])|\\b(will|planned|expected|scheduled|ahead of|set to|tonight|tomorrow|join us|to protest)\\b")
    private val pastRx = rx("(?<![א-ת])ו?ש?(אמש|אתמול|שלשום|נערכה|נערכו|התקיימה|התקיימו|השתתפו|הפגינו|נעצרו|פוזרו|הסתיימה|בתום|לאחר ה?(הפגנה|מחאה)|בעקבות ה?(כאוס|הפגנה|הפגנות|מחאה|מחאות)|לפני (שנה|שבוע|חודש))(?![א-ת])|\\b(yesterday|last (night|week|month|year)|took place|was held|were arrested)\\b")
    private val history = rx("לפני (שנה|שנתיים|עשור|\\d+ שנ)|במלאת|יום השנה ל|years ago|anniversary")

    private val types = listOf(
        EventType.PRAYER to rx("עצרת (ה)?(תפילה|תפילות|תהילים)|תפילה המונית|prayer rally"),
        EventType.CONVOY to rx("${W}שייר(ה|ת|ות)(?![א-ת])|convoy"),
        EventType.STRIKE to rx("${W}(שביתה|שביתת|השבתה|השבתת)(?![א-ת])|\\bstrike\\b"),
        EventType.MARCH to rx("$W(תהלוכ(ה|ת|ות)|צעד(ה|ת)|מצעד|יצעדו|צועדים)(?![א-ת])|\\bmarch(ing)?\\b(?! \\d)"),
        EventType.VIGIL to rx("משמר(ת|ות) (ה)?מחאה|\\bvigil|sit-in"),
        EventType.RALLY to rx("${W}עצר(ת|ות)(?![א-ת])|\\brally\\b"),
        EventType.DEMONSTRATION to rx("$W(הפגנ|מפגינ|מחא|מוחים|יפגינו|להפגין)|protest|demonstrat"),
        EventType.CLASHES to rx("עימותים|התפרעו(יות|ת)|מכת\"זית|רימוני הלם|clashes|riot"),
    )

    private val reasons = listOf(
        Reason.DRAFT to rx("חוק (ה)?גיוס|גזירת (ה)?גיוס|גיוס (בני|ה?חרדים)|עריק|משתמט|בן ישיבה|בני (ה)?ישיב|לשכת (ה)?גיוס|כלא (10|4)|אסירי (עולם )?התורה|draft|conscription|yeshiva student"),
        Reason.HOSTAGES to rx("חטופ(ים|ות|י)|להשבת|hostage"),
        Reason.ARAB_CRIME to rx("פשיעה בחברה הערבית|אלימות בחברה הערבית|הפשיעה|מעשי (ה)?רצח בחברה|arab (society|community)|crime wave"),
        Reason.SETTLEMENT to rx("מאחז|פינוי (ה)?(יישוב|מאחז|בתים|גבעה)|התיישבות|הריסת בתים|outpost|settle(r|ment)|demolition"),
        Reason.LABOUR to rx("יוקר המחיה|תנאי (ה)?(שכר|עבודה)|הסתדרות|פיטורי|ועד (ה)?עובדים|עובדי ה|שכר ה|ארגון המורים|cost of living|wages|histadrut|layoffs"),
        Reason.RIGHT to rx("הפגנ(ת|ות) (ה)?ימין|מחאת (ה)?ימין|נגד (ה)?(בג\"ץ|יועמ\"שית|היועצת המשפטית|מערכת המשפט)|תומכי (הממשלה|נתניהו)|right-wing protest"),
        Reason.ANTI_GOV to rx("נגד (ה)?(ממשלה|ממשלת|ראש הממשלה|הפיכה|נתניהו|רפורמה|מהפכה)|הפיכה המשטרית|בחירות עכשיו|ועדת חקירה ממלכתית|anti-government|against (the )?(government|netanyahu)|judicial overhaul"),
        Reason.RELIGION to rx("(נגד|על|עקב|בשל) (ה)?חילול(י)? (ה)?(שבת|קברים|הקודש)|פתיחת .{0,20}בשבת|מצעד הגאווה|חיטוטי שכבי|חפירת קברים|desecration"),
        Reason.POLICE to rx("אלימות (ה)?(משטרה|משטרתית|שוטרים)|נגד (ה)?משטרה|police (brutality|violence)"),
        Reason.WAR to rx("סיום (ה)?מלחמה|נגד (ה)?מלחמה|הפסקת אש|אנטי-?מלחמתית|תושבי (ה)?(צפון|עוטף)|end the war|ceasefire"),
    )

    private data class Org(val name: String, val regex: Regex, val reason: Reason?)
    private val organizers = listOf(
        Org("Peleg Yerushalmi / הפלג הירושלמי", rx("הפלג(?=[\\s,.:]|$)|הפלג הירושלמי|אנשי הפלג|jerusalem faction"), Reason.DRAFT),
        Org("Eda Haredit / העדה החרדית", rx("העדה החרדית|בד\"ץ העדה|edah? ha?charedis|eda haredit"), null),
        Org("Neturei Karta / נטורי קרתא", rx("נטורי קרתא|neturei karta"), null),
        Org("Kaplan Force / כוח קפלן", rx("כוח קפלן|kaplan force"), null),
        Org("Brothers in Arms / אחים לנשק", rx("אחים (ואחיות )?לנשק|brothers in arms"), null),
        Org("Hostages Families Forum / מטה המשפחות", rx("מטה (ה)?משפחות|מטה המשפחות להחזרת|hostages (and missing )?families forum"), Reason.HOSTAGES),
        Org("October Council / מועצת אוקטובר", rx("מועצת אוקטובר|october council"), null),
        Org("Standing Together / עומדים ביחד", rx("עומדים ביחד|standing together"), null),
        Org("Mothers' Front / אימהות בחזית", rx("אי?מהות בחזית|mothers.? (on the )?front"), null),
        Org("Histadrut / ההסתדרות", rx("הסתדרות (החדשה|הכללית)|ההסתדרות|histadrut"), Reason.LABOUR),
        Org("Teachers' Organisation / ארגון המורים", rx("ארגון המורים"), Reason.LABOUR),
        Org("Im Tirtzu / אם תרצו", rx("אם תרצו|im tirtzu"), null),
        Org("Zu Artzeinu / זו ארצנו", rx("זו ארצנו|zu artzeinu"), null),
        Org("Tzav 9 / צו 9", rx("צו 9|tzav 9"), null),
        Org("High Follow-Up Committee / ועדת המעקב", rx("ועדת המעקב( העליונה)?|follow-up committee"), Reason.ARAB_CRIME),
        Org("Crime Minister / קריים מיניסטר", rx("קריים מיניסטר|crime minister"), null),
        Org("Black Flags / הדגלים השחורים", rx("הדגלים השחורים|black flags"), null),
        Org("Lehava / להב\"ה", rx("ארגון להב\"ה|lehava"), null),
    )
    private val publics = listOf(
        "Haredi protesters / מפגינים חרדים" to rx("(מפגינים|מוחים|צעירים|קיצוניים|הפגנת|מאות|אלפי|עשרות) (ה)?חרדים|מחאה חרדית|haredi (protest|demonstrat|men)|ultra-orthodox"),
        "Right-wing activists / פעילי ימין" to rx("פעילי ימין|הפגנ(ת|ות) (ה)?ימין|מחאת (ה)?ימין|right-wing"),
        "Hostage families / משפחות החטופים" to rx("משפחות (ה)?חטופים|hostage families|families of (the )?hostages"),
        "Bereaved families / משפחות שכולות" to rx("משפחות (ה)?שכולות|bereaved families"),
        "Settlers / מתיישבים" to rx("(?<![א-ת])ה?מתיישבים|settlers"),
        "Students / סטודנטים" to rx("סטודנטים|\\bstudents\\b(?! (of|from) yeshiva)"),
        "Ethiopian-Israelis / יוצאי אתיופיה" to rx("יוצאי אתיופיה|ethiopian"),
        "Druze community / העדה הדרוזית" to rx("דרוזים|העדה הדרוזית|druze"),
        "Disabled people's groups / ארגוני הנכים" to rx("ארגוני (ה)?נכים|מחאת (ה)?נכים|disabled"),
        "Reservists / מילואימניקים" to rx("מילואימניקים|reservists"),
    )

    private val legalRules = listOf(
        Legal.DECLARED_ILLEGAL to rx("(הוכרז(ה|ו)?|הכריז(ה|ו)?|הכרזה)[^.\\n]{0,60}(בלתי[ -]חוקית|לא[ -]חוקית|אסורה)|(הפגנה|התקהלות|מחאה) (בלתי[ -]חוקית|לא[ -]חוקית|אסורה)|באופן בלתי חוקי|(declared|unlawful|illegal)[^.\\n]{0,25}(unlawful|illegal|assembly|gathering|protest)"),
        Legal.UNLICENSED to rx("(ללא|בלי|בהיעדר|אין) (כל )?(ה)?(אישור|רישיון|רשיון|תיאום)|לא (אושר(ה)?|תואמ(ה)?|קיבל(ה|ו)? (אישור|רישיון))|(סירב(ה|ו)?|מסרבת) (לאשר|לתת (אישור|רישיון))|without (a |police )?(permit|licen[sc]e|approval)|unlicen[sc]ed|unauthori[sz]ed"),
        Legal.LICENSED to rx("(ב|קיבל(ה|ו)? |ניתן )(אישור|רישיון|רשיון)( ה?משטרה| ממשטרת| משטרתי|(?=[\\s.,]|$))|(ה)?משטרה (אישרה|התירה)|אושרה (על ידי|ע\"י) ה?משטרה|בתיאום (עם )?(ה)?משטרה|(מאושרת|מתואמת)(?![א-ת])|(with|received|granted) (a )?(police )?(permit|licen[sc]e|approval)|police(-| )approved"),
    )

    private val timeRx = Regex("(?<![\\d.:/])([01]?\\d|2[0-3]):([0-5]\\d)(?:\\s*-\\s*([01]?\\d|2[0-3]):([0-5]\\d))?(?![\\d:])")
    private val hourRx = Regex("בשעה\\s+([01]?\\d|2[0-3])(?:\\.([0-5]\\d))?(?![\\d:/])(?:\\s+(בבוקר|בצהריים|אחר הצהריים|אחה\"צ|בערב|בלילה))?|\\b(1[0-2]|[1-9])(?::([0-5]\\d))?\\s?([ap])\\.?m\\b", RegexOption.IGNORE_CASE)
    private val dateRx = Regex("(?<![\\d.:/])([0-3]?\\d)[./](1[0-2]|0?[1-9])(?:[./](20\\d\\d|\\d\\d))?(?![\\d:/])")
    private val months = listOf("ינואר", "פברואר", "מרץ", "אפריל", "מאי", "יוני", "יולי", "אוגוסט", "ספטמבר", "אוקטובר", "נובמבר", "דצמבר")
    private val monthRx = Regex("(?<!\\d)([0-3]?\\d) ב?(${months.joinToString("|")})")
    private val days = mapOf(
        "ראשון|א'" to DayOfWeek.SUNDAY, "שני|ב'" to DayOfWeek.MONDAY, "שלישי|ג'" to DayOfWeek.TUESDAY,
        "רביעי|ד'" to DayOfWeek.WEDNESDAY, "חמישי|ה'" to DayOfWeek.THURSDAY, "שישי|ו'" to DayOfWeek.FRIDAY,
    ).map { (k, v) -> Regex("(?<![א-ת])(?:[בהלו]?יום (?:$k)|ב(?:חמישי|שישי|רביעי)(?<=${k.substringBefore('|')}))(?![א-ת])") to v }
    private val roadRx = Regex("(?<![א-ת])[ובהלמ]{0,2}כביש(?:ים)? (\\d{1,3}(?:(?:, ?| ו-?)\\d{1,3})*)|(?:route|highway|road) (\\d{1,3})\\b", RegexOption.IGNORE_CASE)

    data class Clock(val start: LocalTime, val end: LocalTime?)

    /**
     * Gives each place (by position in [s]) its hour. If an hour comes before the first place the text is written
     * "at 17:00 in A, at 18:00 in B" and a place takes the hour before it; otherwise "A 17:00, B 18:00", the hour after it.
     */
    fun pairTimes(s: String, places: List<Int>): List<Clock?> {
        val at = (timeRx.findAll(s) + hourRx.findAll(s)).map { it.range.first }.distinct().sorted().toList()
        val starts = at.filter { a -> at.none { it < a && a - it < 9 } }
        if (starts.isEmpty() || places.isEmpty()) return places.map { null }
        val clocks = starts.mapIndexed { i, a -> a to time(s.substring(a, starts.getOrElse(i + 1) { s.length })) }
        val leading = clocks.first().first < places.min()
        return places.map { p -> (if (leading) clocks.lastOrNull { it.first < p } else clocks.firstOrNull { it.first > p })?.second }
    }

    fun time(s: String): Clock? {
        timeRx.find(s)?.let { m ->
            val g = m.groupValues
            val pm = Regex("^\\s?pm", RegexOption.IGNORE_CASE).containsMatchIn(s.substring(m.range.last + 1)) && g[1].toInt() < 12
            return Clock(LocalTime.of(g[1].toInt() + if (pm) 12 else 0, g[2].toInt()), if (g[3].isEmpty()) null else LocalTime.of(g[3].toInt(), g[4].toInt()))
        }
        val g = hourRx.find(s)?.groupValues ?: return null
        if (g[1].isNotEmpty()) {
            var h = g[1].toInt()
            when (g[3]) {
                "בערב", "אחר הצהריים", "אחה\"צ" -> if (h < 12) h += 12
                "בצהריים" -> if (h < 5) h += 12
                "בלילה" -> if (h in 7..11) h += 12 else if (h == 12) h = 0
            }
            return Clock(LocalTime.of(h, g[2].ifEmpty { "0" }.toInt()), null)
        }
        return Clock(LocalTime.of(g[4].toInt() % 12 + if (g[6].lowercase() == "p") 12 else 0, g[5].ifEmpty { "0" }.toInt()), null)
    }

    fun date(s: String, posted: LocalDate, past: Boolean = false): LocalDate? {
        fun safe(y: Int, m: Int, d: Int) = runCatching { LocalDate.of(y, m, d) }.getOrNull()
        /** No year given: the occurrence closest to the post, so that 2.1 posted on 30.12 is next year. */
        fun near(m: Int, d: Int) = (-1..1).mapNotNull { safe(posted.year + it, m, d) }.minByOrNull { kotlin.math.abs(it.toEpochDay() - posted.toEpochDay()) }
        dateRx.find(s)?.let { m ->
            val (d, mo, y) = m.destructured
            (if (y.isEmpty()) near(mo.toInt(), d.toInt()) else safe(if (y.length == 2) 2000 + y.toInt() else y.toInt(), mo.toInt(), d.toInt()))?.let { return it }
        }
        monthRx.find(s)?.let { m -> near(months.indexOf(m.groupValues[2]) + 1, m.groupValues[1].toInt())?.let { return it } }
        if (Regex("(?<![א-ת])ו?ש?ה?מחרתיים").containsMatchIn(s)) return posted.plusDays(2)
        if (Regex("(?<![א-ת])[ושלה]?מחר(?![א-ת])|\\btomorrow\\b", RegexOption.IGNORE_CASE).containsMatchIn(s)) return posted.plusDays(1)
        if (Regex("(?<![א-ת])ו?ש?(אמש|אתמול)(?![א-ת])|\\b(yesterday|last night)\\b", RegexOption.IGNORE_CASE).containsMatchIn(s)) return posted.minusDays(1)
        fun day(d: DayOfWeek) = posted.with(if (past) TemporalAdjusters.previousOrSame(d) else TemporalAdjusters.nextOrSame(d))
        if (Regex("מוצ\"ש|מוצאי (ה)?שבת|saturday", RegexOption.IGNORE_CASE).containsMatchIn(s)) return day(DayOfWeek.SATURDAY)
        // "היום (רביעי)" must win over a weekday mentioned elsewhere.
        if (Regex("(?<![א-ת])[ושהמ]?(היום|הערב|הלילה|הבוקר)(?![א-ת])|\\b(today|tonight|this evening)\\b", RegexOption.IGNORE_CASE).containsMatchIn(s)) return posted
        days.firstOrNull { it.first.containsMatchIn(s) }?.let { return day(it.second) }
        listOf("sunday", "monday", "tuesday", "wednesday", "thursday", "friday").firstOrNull { Regex("\\b$it\\b", RegexOption.IGNORE_CASE).containsMatchIn(s) }
            ?.let { return day(DayOfWeek.valueOf(it.uppercase())) }
        return null
    }

    fun legal(s: String): Pair<Legal, String>? = legalRules.firstNotNullOfOrNull { (l, r) -> r.find(s)?.let { l to snippet(s, it.range) } }

    private fun snippet(s: String, r: IntRange): String {
        val a = (r.first - 40).coerceAtLeast(0); val b = (r.last + 40).coerceAtMost(s.length - 1)
        return (if (a > 0) "…" else "") + s.substring(a, b + 1).replace('\n', ' ').trim() + (if (b < s.length - 1) "…" else "")
    }

    fun roads(s: String): List<String> = roadRx.findAll(s).flatMap { m -> Regex("\\d+").findAll(m.value).map { it.value } }.distinct().toList()

    fun isProtest(text: String): Boolean = protest.containsMatchIn(notGathering.replace(text, " "))

    fun extract(post: Post): List<ProtestEvent> {
        val text = Text.normalize(post.text).take(4000)
        if (!isProtest(text) || history.containsMatchIn(text.lineSequence().first())) return emptyList()
        val posted = post.published.atZone(ISRAEL).toLocalDate()
        val lines = text.split('\n').filter { it.isNotBlank() }

        data class Spot(val place: Place, val line: Int, val at: Int, val prefixed: Boolean)
        val found = lines.flatMapIndexed { i, l -> Places.find(l).map { Spot(it.place, i, it.range.first, it.prefixed) } }
        val abroadHit = abroad.containsMatchIn(lines.first())
        if (abroadHit && found.none { it.line == 0 }) return emptyList()
        if (abroad.containsMatchIn(text) && found.isEmpty()) return emptyList()

        // Prefer places tied to the event itself (same line as a protest word, a block or an hour) over places merely mentioned.
        fun tied(s: Spot) = lines[s.line].let { l -> protest.containsMatchIn(l) || blocked.containsMatchIn(l) || time(l) != null }
        var spots = found.filter { (it.prefixed || time(lines[it.line]) != null) && tied(it) }.ifEmpty { found.filter { tied(it) } }.ifEmpty { found }
        val cityOfSub = spots.mapNotNull { it.place.cityId }.toSet()
        spots = spots.filterNot { it.place.id in cityOfSub }.distinctBy { it.place.id }

        val past = pastRx.containsMatchIn(text)
        val future = futureRx.containsMatchIn(text)
        val now = nowRx.containsMatchIn(text)
        val ended = endedRx.containsMatchIn(text)
        val cancelled = cancelledRx.containsMatchIn(text)
        val tense = when { now && !past -> Tense.NOW; past && !future -> Tense.PAST; future -> Tense.FUTURE; now -> Tense.NOW; else -> Tense.UNKNOWN }

        val typeList = buildList {
            if (blocked.containsMatchIn(text)) add(EventType.ROAD_BLOCK)
            types.forEach { (t, r) -> if (r.containsMatchIn(text)) add(t) }
        }.ifEmpty { listOf(EventType.DEMONSTRATION) }
        val orgs = organizers.filter { it.regex.containsMatchIn(text) }
        val scored = reasons.map { (r, x) -> r to x.findAll(text).count() }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
        val reason = scored ?: orgs.firstNotNullOfOrNull { it.reason } ?: Reason.UNKNOWN
        val who = orgs.map { it.name }.ifEmpty { publics.filter { it.second.containsMatchIn(text) }.map { it.first } }
        val source = SourceRef(post.outlet, post.category, post.url, text.replace('\n', ' ').take(280), post.published.toEpochMilli())

        val allRoads = roads(text)
        val textDate = date(text, posted, tense == Tense.PAST)
        val textTime = time(text)
        val anyLineTime = spots.any { time(lines[it.line]) != null }

        fun event(spot: Spot?): ProtestEvent? {
            val line = spot?.let { lines[it.line] }
            val clock = line?.let { pairTimes(it, listOf(spot.at) + found.filter { f -> f.line == spot.line }.map { f -> f.at }).first() } ?: line?.let(::time) ?: if (anyLineTime && lines.size > 1 && spots.size > 1) null else textTime
            val d = line?.let { date(it, posted, tense == Tense.PAST) } ?: textDate ?: if (clock != null || tense == Tense.NOW || ended) posted else null
            // "במוצ\"ש" and weekdays also describe the last one: without an hour or a word about the future they are no plan.
            val stated = dateRx.containsMatchIn(text) || monthRx.containsMatchIn(text)
            if (d != null && d > posted && clock == null && !stated && tense != Tense.FUTURE && !cancelled) return null
            val said = line?.let(::legal) ?: legal(text)
            val vigilOnly = typeList.first() == EventType.VIGIL
            val placeId = spot?.place?.id ?: if (nationwide.containsMatchIn(text)) Places.NATIONWIDE else null
            val live = tense == Tense.NOW && !ended && (d == null || d == posted)
            return ProtestEvent(
                id = "${placeId ?: "none"}|${d ?: posted}|${post.url.hashCode().toUInt().toString(36)}",
                placeId = placeId, date = d?.toString(), time = clock?.start?.toString(), endTime = clock?.end?.toString(),
                types = typeList, reason = reason, organizers = who,
                legal = said?.first ?: if (vigilOnly) Legal.USUALLY_EXEMPT else Legal.NOT_STATED, legalEvidence = said?.second,
                roads = line?.let(::roads)?.ifEmpty { null } ?: allRoads, tense = tense,
                liveSeen = if (live) post.published.toEpochMilli() else null, endedSeen = if (ended) post.published.toEpochMilli() else null,
                cancelled = cancelled, sources = listOf(source), firstSeen = post.published.toEpochMilli(),
            )
        }
        return if (spots.isEmpty()) listOfNotNull(event(null)) else spots.take(40).mapNotNull { event(it) }
    }
}
