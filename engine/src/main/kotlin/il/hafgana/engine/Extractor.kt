package il.hafgana.engine

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
import java.util.Optional
import kotlin.math.abs

/** Turns one post into zero or more events (one per place). Every rule is a plain pattern so that it can be tested. */
object Extractor {
    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)
    /** Hebrew word start, allowing the usual one-letter prefixes. */
    private const val W = "(?<![א-ת])[ושהבלמכ]{0,3}"

    private val protest = rx("$W(הפגנ(ה|ת|ות)|מפגינ(ה|ים|ות|י)|מוחים|מוחות|מחאה|מחאת|מחאות|יפגינו|[יתאנ]פגין|תפגינו|להפגין|הפגינו|משמר(ת|ות) מחאה|תהלוכ(ה|ת|ות)|צעד(ה|ת)|עצר(ת|ות)|שביתה|שיירת)(?![א-ת])|\\b(protest(s|ers|ing|er)?|demonstrat(ion|ions|ors|ing)|rally|sit-in|general strike)\\b")
    /** Police wording for a protest that got out of hand; only counts together with a blocked road or a dispersal. */
    private val disorder = rx("$W(הפר(ת|ות) ה?סדר|מפי?רי ה?סדר|פורעים|מתפרעים)(?![א-ת])")
    private val disorderAct = rx("חוסמ(ים|ות)|חסמו|נחסמו?(?![א-ת])|חסימת|צירי (ה)?(תנועה|נסיעה)|לפיזור(ם)?(?![א-ת])|כרז לפנות|בכניסה ל(עיר|ירושלים)")
    private val blocked = rx("$W(חסימ(ה|ת|ות)|חוסמ(ים|ות)|חסמו|נחסמ?(ה|ו)?|נחסם|חסו(ם|מה|מים|מות)|יחסמו|ייחסמו|לחסום)(?![א-ת])|\\b(block(ed|ing|s)?|halt(ed|ing)?) (the )?(entrance|road|highway|route|junction|traffic|street)")
    /** Phrases that contain a protest word without anybody gathering. */
    private val notGathering = rx("(תהלוכ(ה|ת)|מצעד|צעדת) (ל?כבוד )?(ה)?חג המולד|christmas (parade|march)|העצרת הכללית|עצרת (ה)?או\"ם|עצרת (ה)?(זי?כרון|בחירות)|שביתת רעב|שביתת אש|הפגנת (יכולת|כו?ח|עליונות|כדורגל|נוכחות|גמישות|אמון|נחישות|סולידריות|מנהיגות|תמיכה של)|הפגנתי|מכתב(י)? מחאה|קול(ות)? מחאה|הצבעת מחאה|סמל (ה)?מחאה|שיר מחאה|(חופש|זכות|הזכות ל) ?(ה)?(מחאה|הפגנה|הפגנה והמחאה|להפגין)|תהלוכת (ה)?(חג ה?מולד|לפידים|חנוכה|פורים)|מצעד (פורים|עדלאידע)|צעדת ירושלים|(הביע(ה|ו)?|מביע(ים|ה)?|לאות|אות) ([א-ת]+ )?ו?מחאה|in protest (at|over|of)|to protest israel|right to protest|freedom of protest|christmas (march|parade)|protest vote|protest song|(stocks?|shares|markets?) rally")
    private const val FAR = "לונדון|פריז|ביירות|טהרן|איראן|אירן|איראני(ת|ים)?|ניו יורק|וושינגטון|ברלין|אמסטרדם|לבנון|לבנוני(ת|ים)?|טורקיה|איסטנבול|מדריד|ברצלונה|רומא|סידני|מלבורן|אוסטרליה|קולומביה|הרווארד|קהיר|מצרים|עמאן|גאורגיה|סרביה|צרפת|בריטניה|אנגליה|גרמניה|ספרד|איטליה|מילאנו|ליון|יוון|אתונה|קפריסין|ארה\"ב|אוקראינה|רוסיה|מוסקבה|אירוויזיון|בלגיה|בריסל|הולנד|שוודיה|נורווגיה|דנמרק|אירלנד|דבלין|שוויץ|אוסטריה|וינה|פולין|הונגריה|בודפשט|קנדה|טורונטו|מונטריאול|מינסוטה|שיקגו|לוס אנג'לס|טקסס|סוריה|דמשק|סווידא|חלב|עיראק|בגדאד|בחריין|תימן|צנעא|כווית|ירדן|מרוקו|תוניסיה|פקיסטן|הודו|נפאל|בנגלדש|ניגריה|קניה|ונצואלה|ארגנטינה|ברזיל|מקסיקו|צ'ילה|דרום אפריקה|קוריאה|יפן|סין|טיוואן|ח'אן יונס|ח'אן יוניס|דיר אל בלח|רמאללה|ג'נין|טולכרם|קלקיליה"
    private val abroad = rx("(?<![א-ת])[ושהבלמכ]{0,3}($FAR)(?![א-ת])|ברצועת עזה|\\b(london|paris(?! square)|beirut|tehran|iran(ian)?|new york|washington|berlin|amsterdam|lebanon|istanbul|madrid|spain|eurovision|sydney|australia|columbia|bakery|syria|damascus|iraq|rome|italy|dublin|canada|toronto|france|germany)\\b")
    private val abroadProtester = rx("(תומכי|פעילי|אנשי) (חי?זבאללה|חמאס)|משמרות המהפכה|נעים קאסם|נגד חמאס")
    private val nationwide = rx("ברחבי (ה)?ארץ|בכל (רחבי )?הארץ|\\d+ (צמתים|מוקדים|מוקדי)|עשרות (מוקדים|צמתים)|מוקדים ברחבי|across (israel|the country)|nationwide")
    private const val GATHERING = "הפגנה|הפגנת|מחאה|מחאת|עצרת|תהלוכה|תהלוכת|צעדה|צעדת|שביתה|משמרת|התקהלות|שיירה"
    private const val NONE = "(?<![א-ת])(אין|לא (תהיה|תתקיים|תיערך|נקיים|נפגין)) (הערב|היום|מחר|השבוע|במוצ\"ש|בשבת)( [א-ת]+)? ?(הפגנה|מחאה|עצרת|צעדה)?(?![א-ת])|(?<![א-ת])(הערב|היום|מחר|במוצ\"ש|בשבת) (אין|לא (תהיה|תתקיים|תיערך|נקיים)) ה?(הפגנה|מחאה|עצרת|צעדה)(?![א-ת])"
    private val none = rx(NONE)
    private val cancelledRx = rx("(?<![א-ת])ה?($GATHERING)(?![א-ת])[^.\\n]{0,40}(?<!לא )(?<!טרם )(?<![א-ת])ו?(בוטלה|מבוטלת|תבוטל|נדחתה|נדחית|תידחה|לא תתקיים|לא תיערך)(?![א-ת])|(?<![א-ת])(ביטול|דחיית|ביטלו את|דחו את) ה?($GATHERING)(?![א-ת])|(?<![א-ת])(בוטלה|מבוטלת|נדחתה) ה?($GATHERING)(?![א-ת])|$NONE|(protest|rally|march)[^.\\n]{0,30}(cancelled|canceled|postponed|called off)")
    /** "The petition against the march was rejected" uses the same verb as "the march was postponed". */
    private val refused = rx("(?<![א-ת])ה?(בקש(ה|ת)|עתיר(ה|ת)|ערעור|דריש(ה|ת))(?![א-ת])[^.\\n]{0,60}(נדחתה|נדחה|נדחית)|דח(ה|תה|ו) את ה?(בקש|עתיר|ערעור|דריש)")
    /** Postponed to a stated day is a plan for that day, not a cancellation. */
    private val movedRx = rx("(נדחתה|נדחית|תידחה|דחו את [^.\\n]{0,20}|postponed|הועברה|הוקדמה) (ל|עד ל|to )(?=[^.\\n]{0,40}(יום|מחר|מוצ|ראשון|שני|שלישי|רביעי|חמישי|שישי|\\d|sunday|monday|tuesday|wednesday|thursday|friday|saturday|tomorrow))|(הועברה|הועתקה|עברה) ל[^.\\n]{0,40}")
    private val endedRx = rx("נפתח(ה|ו)? (מחדש )?לתנועה|נפתח(ה|ו)? מחדש|(הכבישים|הצירים|הציר|הכביש|הצומת|הכניסה)[^.\\n]{0,40} נפתחו?(?![א-ת])|(איילון|הכביש|הציר|הצומת)[^.\\n]{0,15} נפתח(ו)?(?![א-ת])|(?<![א-ת])(הסתיימ(ה|ו)|הסתיים)(?![א-ת])|פוזר(ה|ו)(?![א-ת])|(המפגינים|מפי?רי הסדר|הפורעים|החוסמים) ([א-ת]+ )?(פונו|התפזרו|פוזרו|הורחקו)|הרחיקו את (מפי?רי הסדר|המפגינים|הפורעים)|(ה)?חסימה[^.\\n]{0,40} הוסרה|חזרה לשגרה|(שב(ה|ו)?|חזר(ה|ו)?) לסדר(ה|ו)|פתוח(ים|ה)? (כעת )?לתנועה|^סיום ה?(מחא|הפגנ|חסימ|עצרת|צעד)[א-ת]*|פיזרו (את )?ה?(חסימ|הפגנ|מפגינ|מחא|מפי?רי|התקהלות)[א-ת]*|reopened|has ended|dispersed")
    private val strongNow = rx("(?<![א-ת])[ושה]{0,2}(כעת|כרגע|בשעה זו|בשעות (אלו|אלה)|ב?רגעים (אלו|אלה)|בדקות (אלו|אלה)|חוסמים|חוסמות|חוסם|חסום|חסומה|חסומים|חסומות|מפגינים כבר|כבר התאספו|פועלים (במקום|בשעה זו|לפיזור|לפיזורם|להשבת|להשיב|למניעת|לפתיחת|לפינוי|בעקבות)|ממשיכ(ים|ות) (לפעול|לחסום|בפעיל|להתעמת|להתגודד|להגיע)[א-ת]*|(הפעילות|האירוע|ההפגנה|המחאה) נמשכ(ת|ים)|נמשכת הפעילות|(החלה|החלו) (כעת |במקום )?(ה?מחאה|ה?הפגנה|הפגנת|מחאת|חסימ[א-ת]*|לחסום)|מתחילים (לחסום|לצעוד)|משתתפים ב(הפגנ|מחא|עצר|צעד|תהלוכ)[א-ת]*|(המחאה|ההפגנה|הפגנת|מחאת)( [א-ת]+){0,2} נמשכת|(משתמש|מפנ|מפזר)(ת|ה|ים) ([א-ת\"'-]+ ){0,3}?(ברימוני הלם|נגד המפגינים|(את )?ה?מפגינים)|יצאה לדרך|שידור (חי|ישיר)|מנסים (כעת )?(ל|לחסום|לרדת|לפרוץ)|מתאספים|מתקהלים|צועדים|מגיעים להפגנה|הצטרפו (למפגינים|אליהם|לאלפים|להמונים)|הצטרפו (עכשיו|כעת) ל(אחת|ה?הפגנה|ה?צעדה|ה?עצרת|אירוע)|לפני שהתחילה ה(הפגנה|צעדה|עצרת))(?![א-ת])|right now|currently|under ?way|are blocking|blocking (the )?(entrance|road|route|highway|junction|traffic)|is blocked|(protesters|demonstrators|haredim|activists|men) (block|halt|clash|march|gather|rally)(?![a-z])")
    /** "Now" that belongs to a slogan, an appeal for money or another subject. */
    private val slogan = rx("(הביתה|בחירות|עסקה|הסכם|ההסכם|החטופים|אותם|כולם|די|להסכם)[\\s,!-]{1,3}עכשיו|עכשיו[\\s,-]{0,3}(הביתה|יותר מתמיד|בקישור)|(תמכו|תרמו|הצטרפו|תומכים|בעד)( [א-ת]+)? עכשיו(?! ל(אחת|ה?הפגנ|ה?צעד|ה?מחא|ה?עצר|אירוע))|שלום עכשיו|נכון ל?(עכשיו|כעת|כרגע)|עד עכשיו|עד כעת|(מפרסם|פורסם|הודיע)[א-ת]* (רק )?(כעת|עכשיו)")
    private val nowWord = rx("(?<![א-ת])ו?ה?עכשיו(?![א-ת])")
    /** News flashes tell what has just happened in the past tense. */
    private val flash = rx("(?<![א-ת])ו?(חסמו|נחסם|נחסמה|נחסמו|ירדו (ל|אל )[א-ת\" ]{0,12}(איילון|מסיל|כביש|ציר)|נכנסו (למסיל|לכביש)|מתקיימת|מתקיימות|הופעלה מכת\"זית|הפעילה (מכת\"זית|רימוני)|מתעמתים|עימותים ([א-ת]+ )?(בין|עם))|^(?:[^\\n]{0,30}?)(?<![א-ת])ה?(עשרות|מאות|אלפי|אלפים|המוני|המונים|רבבות)( מפגינים| מפגיני [א-ת]+| מוחים| חרדים)? (ב|על |כבר )(?![^\\n]*(השתתפ|הפגינו))|נמצאים על (איילון|הכביש)")
    private val futureRx = rx("(?<![א-ת])ו?(ש|ה)?(ת?י?יערך|ת?י?יערכו|ייערכו|תיערך|תתקיים|יתקיימו|יתקיים|צפוי(ה|ים|ות)?|מתוכננ(ת|ות|ים)|יפגינו|[ית]פגין|יחסמו|יצעדו|תצא|תחל|יחלו|יתחיל|יתחדשו|תתחדש|קור(א|את|אים) ל(ה?ציבור|הפגין|הגיע|צאת)|התייצבו|הצטרפו|בואו|תגיעו|מגיעים כולם|נפגשים|ניפגש|נפגש|נפגין|נצעד|נתייצב|מתייצבים|מצטרפים|מתכנסים|נקיים|להפגין|לקראת|היערכות|נערכים|ינאם|תנאם|נוסעים ל[א-ת]+|מתגברת|תתגבר|תתוגבר|יתגבר|יתוגבר|ייחסמו|תפעיל|מחר|מחרתיים|הערב|ייצאו|מוזמנים|יוצאים לרחובות|יוצאת לדרך|ל?דחות את ([א-ת]+ ){0,3}(ההפגנה|עצרת|העצרת|הפגנת|ההפגנות)|מארגני ה?(הפגנ|עצרת|מחא)[א-ת]*)(?![א-ת])|\\b(will|planned|expected|scheduled|ahead of|set to|tonight|tomorrow|join us|to protest)\\b")
    private val yesterday = rx("(?<![א-ת])ו?ש?ה?(אמש|אתמול|שלשום)(?![א-ת])|לפני (שנה|שבוע|שבועיים|חודש|יומיים)|(בשבוע|בחודש|בשנה) שעבר|(שבת|הסופ\"ש|סוף השבוע|השבוע) ה?(אחרו[נן]|שעבר|שחלף)|\\b(yesterday|last (night|week|month|year))\\b")
    private val overRx = rx("(?<![א-ת])ו?(ש|ה|כש)?(נערכ(ה|ו)|התקיימ(ה|ו)|השתתפו|הפגינו|פוזרו|הסתיימה|בתום|בסיום|(ל)?אחרי? (ש|לילה|שעות|יום|ה?(כאוס|הפגנ|מחא|חסימ|עימות))[א-ת]*|במשך (כמה )?(שעות|שעה|כל|\\d+)|לילה (סוער )?של|כל הלילה|עד (ה)?בוקר|עשינו היסטוריה|בעקבות ה?(כאוס|הפגנה|הפגנות|מחאה|מחאות|אירועי)[א-ת]*)(?![א-ת])|\\b(took place|was held|following (the )?(rally|protest)|after (the )?(rally|protest))")
    /** "We turned out to demonstrate this morning" is a report, whatever verb of purpose it holds. */
    private val beenThere = rx("(?<![א-ת])(קמנו|התייצבנו|יצאנו|באנו|הגענו|התכנסנו) (להפגין|למחות|להפגנ[א-ת]*|לעצרת|לצעד[א-ת]*)[^.\\n]{0,15} (הבוקר|היום|אתמול|אמש)(?![א-ת])|(?<![א-ת])(קמנו|התייצבנו|יצאנו|באנו|הגענו) (הבוקר|היום|אתמול|אמש) (להפגין|למחות)")
    private val arrests = rx("(?<![א-ת])ו?ש?(נעצר(ו|ה)?|עצר(ה|ו)|עוכב(ו|ה)?|הוגש(ו|ה)?|יובא(ו)?|הארכת מעצר(ם|ו)?|כתב(י)? אישום|נפצע(ו|ה)?|עצורים|זוהה|נקלע(ו|ה)?|הותקף|הותקפ(ה|ו)|תקפו|תועד(ה|ו)?|תלונה|תלונות|במהלך ה?(הפגנ|מחא)[א-ת]*)(?![א-ת])|\\b(arrested|detained|indicted|injured)\\b")
    /** A headline that reports what somebody thinks about protests. */
    private val opinion = rx("(?<![א-ת])ו?(מגנה|גינה|גינתה|בגינוי|מגנים|תוקף|תקף|תקפה|תקפו|דורש(ת|ים)?|במכתב|מכתב|מתח(ה)? ביקורת|הגיב(ה)?|בתגובה|התייחס(ה)?|ראיון|פרשן|טור|דעה|סערה|קיטוב|מדוע|למה|מי אחראי|מוזר|לדעתי|לטעמי|בעיניי?|ישפיעו|ההתבטאות|הסתה|להשתיק|בימי|מול הפגנות השמאל)(?![א-ת])|(?<![א-ת])על (רקע )?ה?(הפגנ|מחא|אלימות|תקיפ|התקיפ)[א-ת]*|\\bright-wing protests\\b")
    private val history = rx("לפני (שנה|שנתיים|עשור|\\d+ שנ)|במלאת|יום השנה ל|years ago|anniversary|ארכיון")

    private val types = listOf(
        EventType.PRAYER to rx("עצרת (ה)?(תפילה|תפילות|תהילים)|תפילה המונית|prayer rally"),
        EventType.CONVOY to rx("${W}שייר(ה|ת|ות)(?![א-ת])|convoy"),
        EventType.STRIKE to rx("${W}(שביתה|שביתת|השבתה|השבתת)(?![א-ת])|\\bstrike\\b"),
        EventType.MARCH to rx("$W(תהלוכ(ה|ת|ות)|צעד(ה|ת)|מצעד|יצעדו|צועדים|נצעד|צועדות)(?![א-ת])|\\bmarch(ing)?\\b(?! \\d)"),
        EventType.VIGIL to rx("משמר(ת|ות) (ה)?מחאה|\\bvigil|sit-in"),
        EventType.RALLY to rx("${W}עצר(ת|ות)(?![א-ת])|\\brally\\b"),
        EventType.DEMONSTRATION to rx("$W(הפגנ|מפגינ|מחא|מוחים|יפגינו|להפגין)|protest|demonstrat"),
        EventType.CLASHES to rx("עימותים|מתעמתים|התפרעו(יות|ת)|מכת\"זית|רימוני הלם|clash(es)?\\b|\\briot"),
    )

    private val reasons = listOf(
        Reason.DRAFT to rx("חוק (ה)?גיוס|גזירת (ה)?גיוס|חוק (ה)?השתמטות|גיוס (בני|ה?חרדים)|עריק|נגד (ה)?(השתמטות|משתמטים)|בן ישיבה|תלמיד ישיבה|בחור ישיבה|בני (ה)?ישיב|לשכת (ה)?גיוס|כלא (10|4)|אסירי (עולם )?התורה|(military|army) draft|draft (law|evader|bill|dodger|order|refus)|conscription|desert(er|ion)|yeshiva student"),
        Reason.HOSTAGES to rx("(?<!כיכר )(?<!ככר )(?<![א-ת])[ושהלמב]{0,3}חטופ(ים|ות|י|ה|יה)?(?![א-ת])|(מחזירים|להחזיר|תחזירו|החזירו|נחזיר)( [א-ת]+)? כולם|(כולם|כולן) (חוזרים|יחזרו|לחזור) הביתה|\\bhostages?\\b(?! square)"),
        Reason.ARAB_CRIME to rx("פשיעה ב(חברה|מגזר) הערבי|אלימות ב(חברה|מגזר) הערבי|נגד (ה)?פשיעה|מעשי (ה)?רצח בחברה|crime (wave )?in (the )?arab|arab (society|community) (crime|violence|murder)"),
        Reason.SETTLEMENT to rx("(?<![א-ת])ה?מאחז|פינוי (ה)?(יישוב|מאחז|בתים|גבעה)|נגד (ה)?התיישבות|הריס(ת|ות) (ה)?בתים|outpost|settlement|demolition"),
        Reason.LABOUR to rx("יוקר המחיה|תנאי (ה)?(שכר|עבודה|העסקה)|(?<![א-ת])[הלב]?הסתדרות|פיטורי(?! (ראש|היוע|שר|הרמטכ|המפכ|יו\"ר))|ועד (ה)?עובדים|(?<![א-ת])עובדי ה|סכסוך עבודה|(העלאת|הלנת) (ה)?שכר|ארגון המורים|cost of living|wages|histadrut|layoffs|labou?r dispute"),
        Reason.RIGHT to rx("(הפגנ|מחא|עצר|מפגינ)(ת|ות|י) (הענק )?(של )?(ה)?ימין|(ה)?מחנה הלאומי|פעילי (ה)?ימין|הימין יפגין|נגד (ה)?(בג\"ץ|יועמ\"שית|היועצת המשפטית|מערכת המשפט)|תומכי (הממשלה|נתניהו)|right-wing (protest|rally|demonstr)"),
        Reason.ANTI_GOV to rx("נגד (ה)?(ממשלה|ממשלת|ראש הממשלה|הפיכה|נתניהו|רפורמה|מהפכה|שלטון)|הפיכה המשטרית|בחירות עכשיו|ממשלה עם (ה)?(אויב|מחבל|תומכי|מפלג)|(להפיל|הפלת|מפילים) (את )?(ה)?ממשל|anti-government|against (the )?((new|israeli) )?(government|netanyahu)|judicial overhaul"),
        Reason.RELIGION to rx("(נגד|עקב|במחאה על) (ה)?חילול(י)? (ה)?(שבת|קברים|הקודש)|פתיחת .{0,20}בשבת|מצעד הגאווה|חיטוטי שכבי|חפירת קברים|desecration"),
        Reason.POLICE to rx("(נגד|על) (ה)?אלימות (ה)?(משטרה|משטרתית|שוטרים)|נגד (ה)?משטרה|against police|protest.{0,20}police (brutality|violence)"),
        Reason.WAR to rx("לסיים את ה?מלחמה|המלחמה תסתיים|(סיום|סוף ל|די ל|לא ל|עצירת) ?(ה)?מלחמה|נגד (ה)?מלחמה|אנטי-?מלחמתית|(?<!רקטות )תושבי (ה)?(צפון|עוטף) (מוחים|מפגינים|דורשים)|end the war|against the war"),
        Reason.OTHER to rx("(לתמיכה|תמיכה|לתמוך|גיבוי) ב?(ל)?(ה)?ממשל|נגד (ה)?גזענות|against racism"),
    )

    private data class Org(val name: String, val regex: Regex, val reason: Reason?)
    private val organizers = listOf(
        Org("Peleg Yerushalmi / הפלג הירושלמי", rx("(?<![א-ת])[מבו]?הפלג(?=[\\s,.:]|$)|jerusalem faction"), Reason.DRAFT),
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
    /** Named in the text but as the target, or as somebody whose name was used. */
    private val notCaller = rx("(נגד|מיוחס(ת|ים|ות)? ל|כלפי|תוקף את|תקף את|תוקפים את|ביקורת על|מול (משרדי|מטה|בית)|against|attributed to)\\s*(תנועת|ארגון|אנשי|ה)?\\s*\"?$")
    private val ownVoice = rx("(הפגנה|מחאה|צעדה|עצרת|תהלוכה)[א-ת]* שלנו|(?<![א-ת])(נקיים|יזמנו|ארגנו|אנחנו מזמינים|(הצטרפו|תצטרפו|בואו להפגין) (אלינו|איתנו))(?![א-ת])")
    private val voices = mapOf("Im Tirtzu" to "Im Tirtzu / אם תרצו", "Kaplan Force" to "Kaplan Force / כוח קפלן")
    private val publics = listOf(
        "Haredi protesters / מפגינים חרדים" to rx("(מפגינים|מוחים|צעירים|קיצוניים|הפגנת|הפגנות|מאות|אלפי|עשרות) (ה)?חרדים|מחאה חרדית|haredi (protest|demonstrat|men)|ultra-orthodox (protest|demonstrat|men)"),
        "Right-wing activists / פעילי ימין" to rx("פעילי (ה)?ימין|(הפגנ|מחא|עצר|מפגינ)(ת|ות|י) (ה)?ימין|right-wing (protest|rally|activist|demonstr)"),
        "Hostage families / משפחות החטופים" to rx("משפחות (ה)?חטופים|hostage families|families of (the )?hostages"),
        "Bereaved families / משפחות שכולות" to rx("משפחות (ה)?שכולות|bereaved families"),
        "Settlers / מתיישבים" to rx("(?<![א-ת])ה?מתיישבים (חוסמים|מפגינים|מוחים)|settlers (block|protest)"),
        "Students / סטודנטים" to rx("(?<![א-ת])ה?סטודנטים|\\bstudents (protest|demonstr|march|block)"),
        "Ethiopian-Israelis / יוצאי אתיופיה" to rx("יוצאי אתיופיה|ethiopian"),
        "Druze community / העדה הדרוזית" to rx("(מפגינים|מוחים|צעירים|מאות|אלפי) (ה)?דרוזים|(מחאת|הפגנת) (ה)?(עדה הדרוזית|דרוזים)|druze (protest|demonstr)"),
        "Disabled people's groups / ארגוני הנכים" to rx("ארגוני (ה)?נכים|מחאת (ה)?נכים|disabled (protest|activist|people)"),
        "Reservists / מילואימניקים" to rx("מילואימניקים|reservists"),
    )

    private const val PERMIT = "אישור|רישיון|רשיון|תיאום|היתר"
    private val legalRules = listOf(
        Legal.DECLARED_ILLEGAL to rx("(הוכרז(ה|ו)?|הכריז(ה|ו)?|הכרזה|הודיע(ה|ו)?)(?! על שביתה)[^.\\n]{0,60}(בלתי[ -]חוקי(ת)?|לא[ -]חוקי(ת)?|אסורה)(?![א-ת])|(הפגנה|התקהלות|מחאה|תהלוכה) (בלתי[ -]חוקית|לא[ -]חוקית)|(declared|declares|unlawful|illegal)[^.\\n]{0,25}(unlawful|illegal|assembly|gathering|protest)"),
        Legal.UNLICENSED to rx("(?<![א-ת])ו?(ש)?(ללא|בלי|בהיעדר|בהעדר|אין)( ל?ה?(הפגנה|מחאה|תהלוכה|מפגינים))? (כל |שום )?(ה)?($PERMIT)(?![א-ת])|(לא|טרם) (אושר(ה|ו)?|תואמ(ה|ו)|תואם|(הת)?קיבל(ה|ו)? (כל |עדיין )?(ה)?($PERMIT)|התקבל (ה)?($PERMIT)|ניתן (ה)?($PERMIT)|הוגשה בקשה)(?![א-ת])|(סירב(ה|ו)?|מסרב(ת|ים)?) (לאשר|להתיר|לתת (לה(ם)? )?(ה)?($PERMIT))|($PERMIT)[^.\\n]{0,30} (נדחתה|נדחה|סורבה|לא אושרה|בוטל|נשלל)(?![א-ת])|(בקש(ה|ת))[^.\\n]{0,40}(לקיים|לקיום|לקיום של|לרישיון|להפגין)[^.\\n]{0,40}(נדחתה|סורבה|לא אושרה)|(דחתה|סירבה) [^.\\n]{0,15}(ל)?בקש(ה|ת)|לא נתנה (ה)?($PERMIT)|without (a |any |police )*(permit|licen[sc]e|approval|authori[sz]ation)|(permit|licen[sc]e) (was )?(denied|refused)|unlicen[sc]ed|unauthori[sz]ed"),
        Legal.LICENSED to rx("(?<![א-ת])ו?(ש)?(ב|קיבל(ה|ו)? (את )?(ה)?|ניתן (לה )?|התקבל |יש )(אישור|רישיון|רשיון|היתר)( (ה|מ)?ה?משטרה| ממשטרת| (ה)?משטרתי| כדין|(?=\\s*([.,!)|\\n]|$)))|(ה)?משטרה (אישרה|התירה)(?! כי| ש)|(?<!לא )(?<!טרם )(?<![א-ת])(אושרה|תואמה|תואם|מתואמת|מאושרת) (על ידי|ע\"י|עם|מול|ב)\\s?ה?משטרה|(?<!ללא )(?<!בלי )(?<![א-ת])בתיאום (מלא )?(עם )?(ה)?משטר(ה|ת)|(הפגנה|צעדה|תהלוכה|עצרת|מחאה) (מאושרת|מתואמת|חוקית)(?![א-ת])|(with|received|granted) (a )?(police )?(permit|licen[sc]e|approval)|police(-| )approved"),
    )
    /** The permit must be the protest's own, so the sentence has to speak about a gathering. */
    private val assembly = rx("(?<![א-ת])[ושהבלמכ]{0,3}(הפגנ|מפגינ|מחא|מוחים|תהלוכ|צעד(ה|ת)|עצרת|התקהלות|הפרת ה?סדר|מתפרעים|שיירה|התכנסות|האירוע(?![א-ת]))|protest|demonstrat|rally|march|assembly|gathering")
    private val otherIssue = rx("אין צורך|לא נדרש|ללא (תיאום|אישור) (הורים|כניסה|שהייה)|בנייה|חשד ל|מותרת|זכות|חופש")

    private val timeRx = Regex("(?<![\\d.:/])([01]?\\d|2[0-3]):([0-5]\\d)(?:\\s*(?:-|עד)\\s*([01]?\\d|2[0-3]):([0-5]\\d))?(?!\\d|:\\d)")
    private val hourRx = Regex("(?:ב(?:ה)?שעה\\s+|(?<![א-ת])ב-?(?=\\d{1,2}\\s+(?:בבוקר|בצהריים|אחר הצהריים|אחה\"צ|בערב|בלילה)))([01]?\\d|2[0-3])(?:\\.([0-5]\\d))?(?![\\d:/])(?:\\s+(בבוקר|בצהריים|אחר הצהריים|אחה\"צ|בערב|בלילה))?|\\b(1[0-2]|[1-9])(?::([0-5]\\d))?\\s?([ap])\\.?m\\b", RegexOption.IGNORE_CASE)
    private val dateRx = Regex("(?<![\\d.:/])([0-3]?\\d)[./](1[0-2]|0?[1-9])(?:[./](20\\d\\d|\\d\\d))?(?![\\d:/])")
    private val months = listOf("ינואר", "פברואר", "מרץ", "אפריל", "מאי", "יוני", "יולי", "אוגוסט", "ספטמבר", "אוקטובר", "נובמבר", "דצמבר")
    private val monthRx = Regex("(?<!\\d)([0-3]?\\d) ב?(${months.joinToString("|")})")
    private val days = mapOf(
        "ראשון|א'" to DayOfWeek.SUNDAY, "שני|ב'" to DayOfWeek.MONDAY, "שלישי|ג'" to DayOfWeek.TUESDAY,
        "רביעי|ד'" to DayOfWeek.WEDNESDAY, "חמישי|ה'" to DayOfWeek.THURSDAY, "שישי|ו'" to DayOfWeek.FRIDAY,
    ).map { (k, v) ->
        val name = k.substringBefore('|')
        // "ראשון" and "שני" also mean first and second, so alone they need "next", an hour or a separator.
        Regex("(?<![א-ת])(?:[ובהלמ]{0,2}יום (?:$k)|ב${if (v <= DayOfWeek.TUESDAY || v == DayOfWeek.SUNDAY) "$name(?= (?:הקרוב|הבא|בשעה|ב-?\\d|בערב))" else name}|(?<=^|\\n|\\| )$name(?=\\s*[|,(]|,? \\d)|(?:מחר|היום|הערב),? \\(?(?:$k)\\)?)(?![א-ת])") to v
    }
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

    /** Hours that say when something was reported or ends, not when a gathering starts. */
    private val otherHour = Regex("(?:(?:עודכן|פורסם|עדכון|נכון ל)[^\\n.]{0,25}?|(?<![א-ת])עד (?:ה?שעה )?|אחרי (?:ה?שעה )?|מאז )(?:[01]?\\d|2[0-3]):[0-5]\\d|בשעה (?:[01]?\\d|2[0-3]):[0-5]\\d התקבל")

    fun time(s: String): Clock? {
        val t = if (':' in s) otherHour.replace(s) { m -> if (timeRx.containsMatchIn(s.substring((m.range.first - 9).coerceAtLeast(0), m.range.first))) m.value else " ".repeat(m.value.length) } else s
        timeRx.find(t)?.let { m ->
            val g = m.groupValues
            val pm = Regex("^\\s?pm", RegexOption.IGNORE_CASE).containsMatchIn(t.substring(m.range.last + 1)) && g[1].toInt() < 12
            return Clock(LocalTime.of(g[1].toInt() + if (pm) 12 else 0, g[2].toInt()), if (g[3].isEmpty()) null else LocalTime.of(g[3].toInt(), g[4].toInt()))
        }
        val g = hourRx.find(t)?.groupValues ?: return null
        if (g[1].isNotEmpty()) {
            var h = g[1].toInt()
            when (g[3]) {
                "בערב", "אחר הצהריים", "אחה\"צ" -> if (h < 12) h += 12
                "בצהריים" -> if (h < 5) h += 12
                "בלילה" -> if (h in 7..11) h += 12 else if (h == 12) h = 0
                // "at 7" may be morning or evening: rather no hour than a wrong one.
                "" -> if (h in 1..9 && g[2].isEmpty()) return null
            }
            return Clock(LocalTime.of(h, g[2].ifEmpty { "0" }.toInt()), null)
        }
        return Clock(LocalTime.of(g[4].toInt() % 12 + if (g[6].lowercase() == "p") 12 else 0, g[5].ifEmpty { "0" }.toInt()), null)
    }

    private val quantity = Regex("^\\s?(%|אחוז|מיליון|מיליארד|מליון|אלף|ק\"מ|קמ|שעות|שניות|דקות|ש\"ח|שקל|דולר|מטר|בסולם)")
    /** "7.10" is the massacre unless an hour follows. */
    private val appointment = Regex("^[\\s|,)]*(ב-?\\s?|בשעה\\s|החל מ-?\\s?|שעה\\s)?\\d{1,2}:\\d\\d")
    private val span = Regex("(?<![\\d./:])(\\d{1,2})\\s?-\\s?(\\d{1,2})[./](1[0-2]|0?[1-9])(?:[./]\\d{2,4})?(?![\\d:])")
    private val upcoming = rx("(?<![א-ת])ה?(קרובים|קרוב)(?![א-ת])")
    private val dayAfter = rx("(?<![א-ת])ו?ש?ה?מחרתיים")
    private val tomorrow = rx("(?<![א-ת])[ושלה]?מחר(?![א-ת])|\\btomorrow\\b")
    private val dayBefore = rx("(?<![א-ת])ו?ש?(אמש|אתמול)(?![א-ת])|\\b(yesterday|last night)\\b")
    private val saturday = rx("(?<![א-ת])[ושהבלמ]{0,2}(מוצ\"?ש(?![א-ת])|מוצאי (ה)?שבת|(יום )?שבת(?= (הקרוב|הבא|ה?אחרונה|שעבר|בשעה|בערב|בלילה|ב-?\\d|ה?זו|ה?זאת)|[ ,]*\\||,? \\d(?!\\d* ה?חטופ))|(?<=^|\\n)שבת(?=,))|\\bsaturday\\b")
    private val today = rx("(?<!עד )(?<![א-ת])[ושהמל]?(היום|הערב|הלילה|הבוקר)(?![א-ת])(?! (הזה|ההוא|יום))|\\b(today|tonight|this evening)\\b")
    private val evening = rx("(?<![א-ת])[ושל]?(הערב)(?![א-ת])|\\b(tonight|this evening)\\b")
    private val morning = rx("(?<![א-ת])הבוקר(?![א-ת])")
    private val lastOne = Regex("^[\\s,(\\d.)]{0,8}ה?(אחרו[נן]|שעבר|שחלף)")
    private val nextOne = Regex("^\\s*הבאה?(?![א-ת])")
    private val englishDays = DayOfWeek.entries.filter { it != DayOfWeek.SATURDAY }.map { rx("\\b${it.name}\\b") to it }

    /** [hour] is the local hour of the post: "tomorrow" written at one in the night may mean the day that has already begun. */
    fun date(s: String, posted: LocalDate, past: Boolean = false, hour: Int = 12): LocalDate? {
        fun safe(y: Int, m: Int, d: Int) = runCatching { LocalDate.of(y, m, d) }.getOrNull()
        /** No year given: the occurrence closest to the post, so that 2.1 posted on 30.12 is next year. */
        fun near(m: Int, d: Int) = (-1..1).mapNotNull { safe(posted.year + it, m, d) }.minByOrNull { abs(it.toEpochDay() - posted.toEpochDay()) }
            // Far away without a year it is a memory (7.10) or a figure of speech (24/7), not an appointment.
            ?.takeIf { val away = it.toEpochDay() - posted.toEpochDay(); away in -45..75 && !(m == 10 && d == 7 && away < 0) }
        // "27-29/9": the first of these days that is still ahead.
        if (!past) span.find(s)?.let { m ->
            val (a, b, mo) = m.destructured
            val end = near(mo.toInt(), b.toInt()); val start = near(mo.toInt(), a.toInt())
            if (start != null && end != null && start < end && end >= posted) return maxOf(start, posted)
        }
        val given = dateRx.findAll(s).mapNotNull { m ->
            val (d, mo, y) = m.destructured
            if (quantity.containsMatchIn(s.substring(m.range.last + 1)) || y.isEmpty() && d.toInt() == 7 && mo.toInt() == 10 && !appointment.containsMatchIn(s.substring(m.range.last + 1))) null
            else if (y.isEmpty()) near(mo.toInt(), d.toInt()) else safe(if (y.length == 2) 2000 + y.toInt() else y.toInt(), mo.toInt(), d.toInt())
        } + monthRx.findAll(s).mapNotNull { m -> near(months.indexOf(m.groupValues[2]) + 1, m.groupValues[1].toInt()) }
        given.toList().let { l -> (if (past) l.firstOrNull() else l.firstOrNull { it >= posted } ?: l.firstOrNull())?.let { return it } }
        fun day(d: DayOfWeek, rest: String): LocalDate = when {
            lastOne.containsMatchIn(rest) -> posted.with(TemporalAdjusters.previous(d))
            past -> posted.with(TemporalAdjusters.previousOrSame(d))
            nextOne.containsMatchIn(rest) -> posted.with(TemporalAdjusters.next(d))
            else -> posted.with(TemporalAdjusters.nextOrSame(d))
        }
        /** The first day named; [all] includes Saturday. */
        fun weekday(all: Boolean) = (days + englishDays + if (all) listOf(saturday to DayOfWeek.SATURDAY) else emptyList()).mapNotNull { (r, d) -> r.find(s)?.let { it to d } }
            .minByOrNull { it.first.range.first }?.let { (m, d) -> day(d, s.substring(m.range.last + 1)) }
        fun sat() = saturday.find(s)?.let { day(DayOfWeek.SATURDAY, s.substring(it.range.last + 1)) }
        if (dayAfter.containsMatchIn(s)) return posted.plusDays(2)
        if (tomorrow.containsMatchIn(s)) return if (hour >= 4) posted.plusDays(1) else (sat() ?: weekday(false))?.takeIf { it <= posted.plusDays(1) }
        if (dayBefore.containsMatchIn(s)) return posted.minusDays(1)
        if (!today.containsMatchIn(s)) return weekday(true)
        sat()?.let { return it }
        // "היום (רביעי)" must win over a weekday mentioned elsewhere.
        if (hour < 4 && past && evening.containsMatchIn(s)) return posted.minusDays(1)
        if (today.containsMatchIn(s)) return posted
        return weekday(true)
    }

    /** What a text reports about the protest's licence. Sentences about other permits do not count. */
    fun legal(s: String): Pair<Legal, String>? {
        val about = s.split('\n').flatMap { it.split(sentence) }.filter { assembly.containsMatchIn(it) }
        return legalRules.firstNotNullOfOrNull { (l, r) ->
            about.firstNotNullOfOrNull { x -> r.find(x)?.takeIf { m -> !otherIssue.containsMatchIn(x.substring((m.range.first - 25).coerceAtLeast(0), (m.range.last + 12).coerceAtMost(x.length))) }?.let { l to snippet(x, it.range) } }
        }
    }

    private fun snippet(s: String, r: IntRange): String {
        val a = (r.first - 40).coerceAtLeast(0); val b = (r.last + 40).coerceAtMost(s.length - 1)
        return (if (a > 0) "…" else "") + s.substring(a, b + 1).replace('\n', ' ').trim() + (if (b < s.length - 1) "…" else "")
    }

    fun roads(s: String): List<String> = roadRx.findAll(s).flatMap { m -> Regex("\\d+").findAll(m.value).map { it.value } }.distinct().toList()

    fun isProtest(text: String): Boolean = gathers(Arabic.translate(text))

    private fun gathers(s: String): Boolean {
        val t = notGathering.replace(s, " ")
        return protest.containsMatchIn(t) || disorder.containsMatchIn(t) && disorderAct.containsMatchIn(t)
    }

    // ---- cleaning -------------------------------------------------------------------------------------------------

    /** Whatever is not a letter or a digit; \\W would swallow Hebrew. */
    private const val EDGE = "[^א-תa-zA-Z0-9]*"
    private val sentence = Regex("(?<=[^\\d\\s][.!?])\\s+(?=[^\\s])")
    private val tags = Regex("<[^>\\n]{0,600}>")
    private val links = Regex("(https?://|www\\.)\\S+|\\bt\\.me/\\S+|(?<![\\w.])@\\w+")
    private val ornaments = Regex("[*_~•▪▫◾◽●○►▶◀⬅➡\\uFE0F\\u200B-\\u200D\\u2060\\u2600-\\u27BF\\u2B00-\\u2BFF\\u2190-\\u21FF\\u2300-\\u23FF]|[\\x{1F000}-\\x{1FAFF}]")
    /** Lines a channel puts under every post. */
    private val footer = rx("^$EDGE(קישור לכתבה|למבזק המלא|לכתבה המלאה|לשליחת תיעוד|חדשות ישראל בטלגרם|ערוץ הטלגרם|להצטרפות|לתרומ|תרמו|תמכו|לתמיכה ב|למימון|קישור לתרומ|שתפו( |$)|הצטרפו ל(ערוצ|קבוצ)|לעדכונים|לקבוצ|להורדת|להרשמה|הירשמו|מהרו להרשם|לפרטים|צילום|צלם|קרדיט|אבו צאלח הדסק|כוח קפלן$EDGE$|מצילים את ישראל|חדשות בטחון מהשטח|\\d+ תגובות|תגובה אחת|וואטסאפ|טלגרם)")
    /** Sections about getting there: bus stops, car parks, road closures around the venue. */
    private val logistics = rx("^$EDGE[^\\d\\n]{0,40}(הסעות|נקודות איסוף|תחנות איסוף|חניונים|רכזים|חסימות כבישים|הסדרי תנועה)[^\\n]{0,30}$EDGE$")
    private val phone = Regex("(?<!\\d)0\\d{1,2}-?\\d{3}-?\\d{4}(?!\\d)")
    private val label = rx("^$EDGE(דוברות|דובר|הודע(ה|ת)|עדכון|תושבים יקרים|נהגים שימו לב|מבזקן)[^\\n]{0,30}$EDGE$|^$EDGE[א-ת'\"-]+(( [א-ת'\"-]+){1,2}:?|:)$EDGE$")
    private val otherCause = rx("תאונ(ה|ת)|חפץ חשוד|רכב חשוד|שיטפון|שיטפונות|הצפ(ה|ות)|מזג ה?אוויר|עבודות (תשתית|תחזוקה|ה?כביש|ה?רכבת)|ירי רקטות|car accident|suspicious object")

    private fun clean(text: String): List<String> {
        val all = text.replace(tags, " ").replace(links, " ").replace(ornaments, " ").split('\n').map { it.replace(Regex("[ \\t]+"), " ").trim() }.filter { it.any(Char::isLetterOrDigit) }
        val out = ArrayList<String>()
        var skipping = false
        all.forEachIndexed { i, l ->
            if (footer.containsMatchIn(l)) return@forEachIndexed
            if (phone.containsMatchIn(l) || all.getOrNull(i + 1)?.let { phone.containsMatchIn(it) } == true && time(l) == null) return@forEachIndexed
            if (logistics.containsMatchIn(l)) { skipping = true; return@forEachIndexed }
            if (skipping && !(gathers(l) && time(l) != null)) return@forEachIndexed
            skipping = false
            out += if (l.length > 160) l.split(sentence) else listOf(l)
        }
        // A reporter's name or "police spokesperson:" is no headline.
        while (out.size > 1 && label.containsMatchIn(out[0]) && !gathers(out[0]) && out[0].none(Char::isDigit) && Places.find(out[0]).isEmpty()) out.removeAt(0)
        return out.filterNot { otherCause.containsMatchIn(it) && !gathers(it) }
    }

    // ---- places ---------------------------------------------------------------------------------------------------

    private data class Spot(val place: Place, val line: Int, val at: Int, val prefixed: Boolean)
    /** The place describes a person, an institution or a destination, not the venue. */
    private val notVenue = rx("(?<![א-ת])ו?[בהלמש]{0,2}(תושב(י|ת|ים)?|בן \\d+|בת \\d+|עיריית|ראש ה?עיר(יית)?|מועצת|אוניברסיטת|מכללת|מפקד|תחנת( ה?משטרה)?|שוטרי|כתב(נו)?( ב)?|מכבי|הפועל|בית\"ר|עירוני|רב(ה)?( של)?|ישיבת|קהילת|בי\"ח|בית ה?חולים|לבית ה?משפט[א-ת ]{0,18}|שגרירות|הסעות|קו|קווי|נסיעה|יצאו?|הגיעו?|(?<!כולם )(?<!כולנו )(?<!אנחנו )מגיעים|נעצר ב|הועבר(ה|ו)? ל|פונ(ה|ו|תה) ל)\\s*$")
    private val district = rx("(?<![א-ת])ו?[בהלמש]?(מחוז|מרחב|שוטרי|משטרת)\\s*$")
    /** "Over the arrest of a deserter at the airport": where the arrest was, not the protest. */
    private val custody = rx("מעצר(ו|ה|ם)?( של)?( [א-ת]+){0,2}\\s*$")
    private val fromTo = Regex("(?<![א-ת])ו?מ[א-ת-][^.\\n]{3,40} ו?עד [א-ת]")
    private val nearby = rx("(?<![א-ת])(סמוך|בסמוך|ליד|לא רחוק|צמוד|לכיוון|בכיוון|מכיוון|מכביש \\d+ ל|בין)( [א-ת]+)?\\s*$|\\b(near|towards)\\s*$")

    private fun spots(line: String, i: Int): List<Spot> {
        val hits = Places.find(line).filterNot { h -> line.substring((h.range.first - 40).coerceAtLeast(0), h.range.first).let { notVenue.containsMatchIn(it) && !h.isPrefixedIn(line) } }
            .let { all -> all.filterNot { h -> custody.containsMatchIn(line.substring(0, h.range.first)) }.ifEmpty { all } }
            // "Kaplan street in Jerusalem" is not the one in Tel Aviv.
            .let { all -> all.filterNot { h -> h.place.cityId != null && all.any { o -> o.place.kind == "city" && o.place.id != h.place.cityId && o.range.first == h.range.last + 2 && o.textIn(line).startsWith("ב") } } }
        // "At 42 junctions, from Goma in the north to Sderot in the south" names no venue; a march from A to B does.
        if (hits.isNotEmpty() && nationwide.containsMatchIn(line) && fromTo.containsMatchIn(line)) return emptyList()
        val firm = hits.filterNot { h -> line.substring((h.range.first - 40).coerceAtLeast(0), h.range.first).let { nearby.containsMatchIn(it) || district.containsMatchIn(it) } || Regex("^(near|ל)", RegexOption.IGNORE_CASE).containsMatchIn(h.textIn(line)) && nearby.containsMatchIn(line.substring((h.range.first - 40).coerceAtLeast(0), h.range.first) + "ליד") && Regex("(סמוך|בסמוך|צמוד|קרוב)\\s*$").containsMatchIn(line.substring(0, h.range.first)) }
        return firm.ifEmpty { hits.filterNot { h -> district.containsMatchIn(line.substring(0, h.range.first)) && h.place.id != "jerusalem" } }.map { Spot(it.place, i, it.range.first, it.prefixed) }
    }
    private fun PlaceHit.textIn(l: String) = l.substring(range.first, range.last + 1)
    private fun PlaceHit.isPrefixedIn(l: String) = Regex("^ו?ב").containsMatchIn(textIn(l)) && !textIn(l).startsWith(place.he.take(2))

    // ---- when -----------------------------------------------------------------------------------------------------

    private enum class Phase { LIVE, SOON, OVER, CLOSED, OPEN }

    /** Reads whether [s] speaks about something going on, planned, over, or explicitly brought to an end. */
    private fun phase(s: String, late: Boolean = false): Phase {
        if (s.length > 2 && s.none(Char::isLetter)) return Phase.OPEN
        val t = slogan.replace(s, " ")
        val strong = strongNow.findAll(t).lastOrNull()
        val end = endedRx.find(t)
        if (end != null && (strong == null || strong.range.first < end.range.last)) return Phase.CLOSED
        if (beenThere.containsMatchIn(t)) return Phase.OVER
        val old = yesterday.containsMatchIn(t)
        val over = overRx.containsMatchIn(t)
        if (strong != null && !old && !over) return Phase.LIVE
        val plan = futureRx.containsMatchIn(evening.replace(t, " "))
        if (old) return if (plan) Phase.SOON else Phase.OVER
        if (over) return if (plan) Phase.SOON else Phase.OVER
        val arrested = arrests.containsMatchIn(t)
        if (flash.containsMatchIn(t) && !plan) return Phase.LIVE
        if (nowWord.containsMatchIn(t) && gathers(t)) return if (plan && time(t) != null) Phase.SOON else Phase.LIVE
        if (plan) return Phase.SOON
        if (arrested) return Phase.OVER
        // "The protest tonight" is a plan at noon, but no longer at eleven in the evening.
        return if (evening.containsMatchIn(t) && !late) Phase.SOON else Phase.OPEN
    }

    private val transport = rx("(?<![א-ת])[ושהבלמ]{0,2}(רכבת|רכבות|אוטובוסים|קווי|הרק\"ל)(?![א-ת])")
    private val startsAt = rx("(הפגנ|מחא|עצרת|צעד|תהלוכ)[^.\\n]{0,45}\\d{1,2}:\\d\\d")
    /** "Traffic jams from 16:00 on" gives none of the places below their hour. */
    private val fromHour = rx("(פקקים|עומסים|שיבושים)[^\\n]*החל מ-?(ה?שעה )?\\s?\\d{1,2}:\\d\\d")
    private val beside = Regex("[א-ת\"' ]{0,22}\\s*[-/|,(]\\s*(פינת )?")
    private val digestHead = rx("^$EDGE(כותרות|סיכום|מה היה לנו|מבזקי|עיקרי|חדשות (ה)?(בוקר|ערב|יום)|headlines|news roundup)")
    private val numbered = Regex("^$EDGE\\d{1,2}[.)]\\s*\\D")

    /** A hearing with an hour and a town is not yet a protest. */
    private val court = rx("בית ה?משפט|בבי?המ\"?ש|דיון|חקירתו")
    private val invite = rx("(?<![א-ת])(בואו|תבואו|הגיעו|תגיעו|להגיע|הצטרפו|נפגשים|ניפגש|נפגש|מגיעים|מתכנסים|התכנסות|מתייצבים|נתייצב|מתייצבות|כולנו|כולם|צאו|יוצאים|להרעיש|מאבק|שתפו)(?![א-ת])|\\d \\|")

    /** A holiday fair or a lecture on an activist channel. */
    private val festive = rx("חג המולד|כריסמס|christmas|הפנינג|סופגני|הרצא(ה|ת)|סיור|וובינר|מסיב(ה|ת)|פסטיבל|בירה(?![א-ת])")
    /** With several gatherings in one post a licence belongs only to the one it is written next to. */
    private val manySites = rx("(שני|שלושה|ארבעה|חמישה|מספר|כמה|\\d+) (מוקדי|מוקדים|זירות)")

    private val stems = listOf("פגנ", "מפגינ", "פגין", "פגינו", "מחא", "מוחי", "מוחו", "משמר", "תהלוכ", "צעד", "עצר", "שבית", "שייר", "סדר", "פורעים", "תפרעים", "protest", "demonstrat", "rally", "sit-in", "strike")

    fun extract(post: Post): List<ProtestEvent> {
        // Most posts are about something else: leave before the expensive work.
        val foreign = Arabic.isArabic(post.text)
        if (!foreign && post.category != Category.ACTIVIST && stems.none { post.text.contains(it, ignoreCase = true) }) return emptyList()
        val normal = Text.normalize(post.text).take(4000)
        val lines = clean(if (foreign) Arabic.translate(normal) else normal)
        val body = lines.joinToString("\n")
        val call = post.category == Category.ACTIVIST && lines.any { time(it) != null } && lines.any { Places.find(it).isNotEmpty() } && (invite.containsMatchIn(normal) || !court.containsMatchIn(normal)) && !festive.containsMatchIn(normal)
        if (lines.isEmpty() || !gathers(body) && !call || history.containsMatchIn(lines[0])) return emptyList()
        // Unrelated items in one post must not lend each other a place, a reason or a licence.
        val about = lines.filter(::gathers)
        val digest = post.category != Category.ACTIVIST && lines.size >= 3 && (digestHead.containsMatchIn(lines[0]) || lines.count { numbered.containsMatchIn(it) } >= 3 ||
            !gathers(lines[0]) && !disorder.containsMatchIn(lines[0]) && !blocked.containsMatchIn(lines[0]) && about.size == 1 && lines.none { it !== about[0] && (time(it) != null || gathers(it)) } && spots(about[0], 0).isNotEmpty())
        val parts = if (post.category == Category.ACTIVIST || lines.size > 2) emptyList() else lines[0].split("; ").filter { gathers(it) && spots(it, 0).isNotEmpty() }
        val events = if (parts.size > 1) parts.flatMap { read(post, listOf(it), normal, false) }.groupBy { it.placeId to it.date }.map { it.value.firstOrNull { e -> e.tense == Tense.NOW } ?: it.value[0] } else if (digest) about.flatMap { read(post, listOf(it), normal, false) }.distinctBy { it.id } else read(post, lines, normal, call)
        return if (foreign) events.filter { it.placeId != null } else events
    }

    private fun read(post: Post, lines: List<String>, normal: String, call: Boolean): List<ProtestEvent> {
        val text = lines.joinToString("\n")
        val headline = lines.first()
        val local = post.published.atZone(ISRAEL)
        val posted = local.toLocalDate()
        val short = text.length <= 420
        val activist = post.category == Category.ACTIVIST
        val late = local.hour >= 20 || local.hour < 4

        // Of "moved from A at six to B at seven" only what follows counts.
        val moved = lines.map { l -> movedRx.find(l)?.takeIf { gathers(l) && !refused.containsMatchIn(l) }?.let { l.substring(it.range.first) } }
        val found = lines.flatMapIndexed { i, l -> moved[i]?.let { m -> spots(m, i).map { it.copy(at = it.at + l.length - m.length) } }?.ifEmpty { null } ?: spots(l, i) }
        if (abroad.containsMatchIn(headline) && found.none { it.line == 0 }) return emptyList()
        if ((abroad.containsMatchIn(text) || abroadProtester.containsMatchIn(text)) && (found.isEmpty() && !(activist && nationwide.containsMatchIn(text)) || abroadProtester.containsMatchIn(headline))) return emptyList()

        val known = HashMap<String, Boolean>()
        fun meets(l: String) = known.getOrPut(l) { gathers(l) || disorder.containsMatchIn(l) }
        // Prefer places tied to the event itself (same line as a protest word, a block or an hour) over places merely mentioned.
        // Speakers at 20:09 and 20:16, a train at 18:38: a timetable, not the start of a protest (06:29 is a symbol).
        val raw = lines.mapIndexed { i, l -> moved[i]?.let(::time) ?: time(l) }
        val odd = raw.map { it != null && it.start.minute % 5 != 0 && it.start != LocalTime.of(6, 29) }
        val clocks = raw.mapIndexed { i, c -> c.takeIf { !odd[i] && (true !in odd || meets(lines[i]) || found.any { it.line == i }) && (activist || !(fromHour.containsMatchIn(lines[i]) && found.none { it.line == i })) && (activist || !transport.containsMatchIn(lines[i]) || startsAt.containsMatchIn(lines[i])) } }
        // Bare names under "at these junctions:" belong to it.
        val listed = BooleanArray(lines.size)
        for (i in 1..lines.lastIndex) listed[i] = lines[i].length <= 70 && (listed[i - 1] || lines[i - 1].endsWith(":") && (gathers(lines[i - 1]) || gathers(headline)))
        fun tied(s: Spot) = lines[s.line].let { l -> meets(l) || blocked.containsMatchIn(l) || clocks[s.line] != null || listed[s.line] || activist && (futureRx.containsMatchIn(l) || strongNow.containsMatchIn(l)) }
        var spots = found.filter { (it.prefixed || clocks[it.line] != null || listed[it.line]) && tied(it) }.ifEmpty { found.filter { tied(it) } }.ifEmpty { if (activist || lines.size <= 2) found else emptyList() }
        val named = spots
        val cityOfSub = spots.mapNotNull { it.place.cityId }.toSet()
        spots = spots.filterNot { it.place.id in cityOfSub }
        // One place on two days is two events.
        spots = spots.groupBy { it.place.id }.values.flatMap { l -> l.filter { clocks[it.line] != null }.sortedBy { lines[it.line].getOrNull(it.at) == 'ל' }.ifEmpty { listOf(l.first()) }.distinctBy { if (activist) date(lines[it.line], posted, false, local.hour) else null } }
        // "Kaplan / Begin road", "Kaplan, Azrieli": one spot described twice.
        spots = spots.filterNot { b -> b.place.kind != "city" && spots.any { a -> a !== b && a.line == b.line && a.at < b.at && a.place.kind != "city" && beside.matches(lines[a.line].substring((a.at + 3).coerceAtMost(b.at), b.at)) && Places.distanceKm(a.place.lat, a.place.lon, b.place.lat, b.place.lon) < 1.0 } }

        val wide = nationwide.containsMatchIn(text)
        val orgs = organizers.filter { o -> o.regex.findAll(normal).any { !notCaller.containsMatchIn(normal.substring((it.range.first - 25).coerceAtLeast(0), it.range.first)) } }
        val names = orgs.map { it.name }.ifEmpty { listOfNotNull(voices[post.outlet]?.takeIf { ownVoice.containsMatchIn(normal) }) }
        val who = names.ifEmpty { publics.filter { it.second.containsMatchIn(text) }.map { it.first } }
        val source = SourceRef(post.outlet, post.category, post.url, normal.replace('\n', ' ').take(280), post.published.toEpochMilli())
        val at = post.published.toEpochMilli()

        val phases = HashMap<String, Phase>()
        fun phase(s: String): Phase = phases.getOrPut(s) { phase(s, late) }
        fun kinds(scope: String, phase: Phase): List<EventType> = buildList {
            val t = notGathering.replace(scope, " ")
            if (blocked.containsMatchIn(t)) add(EventType.ROAD_BLOCK)
            types.forEach { (k, r) -> if ((k != EventType.CLASHES || phase != Phase.SOON) && r.containsMatchIn(t)) add(k) }
        }.ifEmpty { listOf(EventType.DEMONSTRATION) }
        val inHeadline by lazy { reasons.map { it.second.findAll(headline).count() } }
        val causes = HashMap<String, Optional<Reason>>()
        fun why(scope: String): Reason? = causes.getOrPut(scope) { Optional.ofNullable(reasons.mapIndexed { i, (r, x) -> r to x.findAll(scope).count() + 2 * inHeadline[i] }.filter { it.second > 0 }.maxByOrNull { it.second }?.first) }.orElse(null)

        val days = HashMap<Pair<Int, Boolean>, Optional<LocalDate>>()
        fun dates(l: Int, past: Boolean): LocalDate? = days.getOrPut(l to past) { Optional.ofNullable(moved[l]?.let { date(it, posted, past, local.hour) } ?: date(lines[l], posted, past, local.hour)) }.orElse(null)
        /** The day in the line itself, else in the heading above it, else the closest one. A heading further down starts another day. */
        fun dayOf(i: Int, past: Boolean, live: Boolean): LocalDate? {
            dates(i, past)?.let { return it }
            // "This morning somebody said" between the heading and the place is not the day of the protest.
            for (j in i - 1 downTo 0) if (clocks[j] != null || meets(lines[j]) || !morning.containsMatchIn(lines[j])) dates(j, past)?.let { return it }
            if (live) return null
            for (j in i + 1..lines.lastIndex) dates(j, past)?.let { d -> return if (clocks[i] != null && (j + 1..lines.lastIndex).any { clocks[it] != null && it > j }) null else d }
            return null
        }

        fun event(spot: Spot?): ProtestEvent? {
            // Everything the post says in the sentences that name this place.
            val same = if (spot == null) emptyList() else named.filter { it.place.id == spot.place.id }.map { it.line }.distinct()
            val own = same.joinToString("\n") { lines[it] }
            var phase = if (spot == null) Phase.OPEN else (if (activist) phase(lines[spot.line]).takeIf { it != Phase.OPEN } else null) ?: phase(own)
            val several = spots.map { it.place.id }.distinct().size > 1
            if (phase == Phase.OPEN) phase = phase(if (short || spot == null) text else headline + "\n" + own)
            if (phase == Phase.LIVE && (!several || headline.startsWith("סיום ")) && phase(headline) == Phase.CLOSED) phase = Phase.CLOSED
            if (phase == Phase.OPEN && !short) phase = phase(text).takeIf { it != Phase.LIVE } ?: Phase.OPEN
            val past = phase == Phase.OVER || phase == Phase.CLOSED
            val scope = if (short || spot == null) text else headline + "\n" + own

            val i = spot?.line
            var clock = i?.takeIf { clocks[it] != null }?.let { l -> lines[l].let { s -> if (moved[l] != null) moved[l]?.let(::time) else pairTimes(s, listOf(spot.at) + found.filter { f -> f.line == l }.map { f -> f.at }).first() } ?: clocks[l] }?.takeIf { it.start.minute % 5 == 0 || it.start == clocks[i]?.start }
            // "Habima square / 19:30": the hour stands on a neighbouring line without a place of its own.
            if (clock == null && !past) {
                val free = lines.indices.filter { l -> clocks[l] != null && found.none { it.line == l } && (activist || short || gathers(lines[l]) || futureRx.containsMatchIn(lines[l])) }
                clock = if (i == null) lines.indices.firstOrNull { clocks[it] != null && (found.none { f -> f.line == it }) }?.let { clocks[it] }
                    else if (several && spots.any { clocks[it.line] != null }) null else free.minByOrNull { abs(it - i) * 2 + if (it < i) 1 else 0 }?.let { clocks[it] }
            }
            // A past-tense flash with a weekday looks back; a plan looks ahead.
            val back = past || phase == Phase.LIVE && flash.containsMatchIn(scope) && !strongNow.containsMatchIn(scope)
            // "On Thursday at the junctions and on Saturday at Begin road": the day closest before the place.
            val nearest = if (i != null && moved[i] == null) lines[i].substring(0, spot.at).let { b -> b.lastIndexOf(" וב").takeIf { it > 0 }?.let { date(b.substring(it), posted, back, local.hour) } } else null
            var d = nearest ?: if (i != null) dayOf(i, back, phase == Phase.LIVE) else (0..lines.lastIndex).firstNotNullOfOrNull { dates(it, back) }
            val ambiguous = local.hour < 4 && d == null && tomorrow.containsMatchIn(scope)
            // Cleaned-away lines ("more buses to the march on Saturday") may still hold the day.
            if (d == null && !ambiguous && clock != null && activist && lines.indices.none { dates(it, back) != null }) d = normal.split('\n').firstNotNullOfOrNull { date(it, posted, back, local.hour) }
            if (d == null && !ambiguous && (phase == Phase.LIVE || phase == Phase.CLOSED || clock != null && clock!!.start.atDate(posted) > local.toLocalDateTime().minusHours(3) && !upcoming.containsMatchIn(text))) d = posted
            // A date far ahead is a misprint or a figure in the story, not something to wait for.
            if (d != null && d!! > posted.plusDays(180)) return null
            if (phase == Phase.LIVE && d != null && d!! > posted) phase = Phase.SOON
            if (phase == Phase.LIVE && d != null && d!! < posted) { if (d == posted.minusDays(1) && local.hour < 4) d = posted else phase = Phase.OVER }
            if (d != null && clock != null && phase == Phase.OPEN && clock!!.start.atDate(d) > local.toLocalDateTime()) phase = Phase.SOON
            if (activist && phase == Phase.OPEN && d != null && (d!! > posted || clock == null && d == posted && !late && !morning.containsMatchIn(scope))) phase = Phase.SOON
            if (phase == Phase.SOON && d != null && d!! < posted) phase = Phase.OVER

            // "No protest at A tonight, we all come to B": only the first place after the words is meant.
            val off = lines.withIndex().firstNotNullOfOrNull { (l, x) -> none.find(x)?.let { m -> found.filter { it.line == l && it.at > m.range.first }.minByOrNull { it.at } } }?.place?.id
            val lineCancel = i != null && cancelledRx.containsMatchIn(own) && !refused.containsMatchIn(own) && (off == null || off == spot.place.id)
            val headCancel = off == null && cancelledRx.containsMatchIn(headline) && !refused.containsMatchIn(headline)
            val cancelled = (lineCancel || (headCancel && (i == null || i == 0 || !several))) && moved.none { it != null && (d != null || clock != null) }

            // "במוצ\"ש" and weekdays also describe the last one: without an hour or a word about the future they are no plan.
            val stated = dateRx.containsMatchIn(text) || monthRx.containsMatchIn(text)
            if (d != null && d!! > posted && clock == null && !stated && phase != Phase.SOON && !cancelled) return null
            if (phase == Phase.OPEN && !cancelled && (opinion.containsMatchIn(headline) && legal(headline) == null || spot == null)) return null
            val roads = roads(scope).ifEmpty { if (several) emptyList() else roads(text) }
            // Without a place only the headline itself (or an activist's own line about a gathering) can say that something is going on.
            if (spot == null && phase == Phase.LIVE && roads.isEmpty() && phase(headline) != Phase.LIVE && !(activist && lines.any { gathers(it) && phase(it) == Phase.LIVE })) return null
            if (spot == null && !wide && !cancelled) when (phase) {
                Phase.LIVE -> if (!gathers(headline) || opinion.containsMatchIn(headline)) return null
                Phase.SOON -> if (d == null || !activist && (!gathers(headline) || opinion.containsMatchIn(headline))) return null
                else -> return null
            }
            // A place that is only mentioned while somebody is arrested, quoted or remembered.
            if (phase == Phase.LIVE && spot != null && same.none { meets(lines[it]) || listed[it] || blocked.containsMatchIn(lines[it]) } && !gathers(headline) && !activist) return null

            val kinds = kinds(if (short) text else scope, phase)
            val said = (if (own.isNotEmpty()) legal(own) else null) ?: if (spot != null && manySites.containsMatchIn(headline)) null else legal(if (several) lines.filterIndexed { l, _ -> found.none { it.line == l } || l == 0 }.joinToString("\n") else text)
            val placeId = spot?.place?.id ?: if (wide) Places.NATIONWIDE else null
            val tense = when (phase) { Phase.LIVE -> Tense.NOW; Phase.SOON -> Tense.FUTURE; Phase.OVER, Phase.CLOSED -> Tense.PAST; Phase.OPEN -> Tense.UNKNOWN }
            return ProtestEvent(
                id = "${placeId ?: "none"}|${d ?: posted}|${post.url.hashCode().toUInt().toString(36)}",
                placeId = placeId, date = d?.toString(), time = clock?.start?.toString(), endTime = clock?.end?.toString(),
                types = kinds, reason = why(scope) ?: why(text) ?: orgs.firstNotNullOfOrNull { it.reason } ?: Reason.UNKNOWN, organizers = who,
                legal = said?.first ?: if (kinds.first() == EventType.VIGIL) Legal.USUALLY_EXEMPT else Legal.NOT_STATED, legalEvidence = said?.second,
                roads = roads, tense = tense,
                liveSeen = if (phase == Phase.LIVE) at else null, endedSeen = if (phase == Phase.CLOSED) at else null,
                cancelled = cancelled, sources = listOf(source), firstSeen = at,
            )
        }
        return if (spots.isEmpty()) listOfNotNull(event(null)) else spots.take(40).mapNotNull { event(it) }
    }
}
