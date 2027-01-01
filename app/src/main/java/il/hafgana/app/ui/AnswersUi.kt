package il.hafgana.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import il.hafgana.app.*
import il.hafgana.app.R
import il.hafgana.engine.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

/** Answers at one place and when the newest was given, by the clock of this phone. */
data class AnswersNow(val a: Answers, val at: Long)
/** [send] is null while the server takes no answers; the question is then not shown at all. */
class Crowd(val places: Map<String, AnswersNow> = emptyMap(), val send: (suspend (ProtestEvent, Place, Boolean) -> AtProtest.Result)? = null)
val LocalCrowd = compositionLocalOf { Crowd() }

private const val OLD = 45 * 60_000L
private const val FAR_KM = 5.0

@Composable
fun answersAt(e: ProtestEvent, now: Instant): AnswersNow? = LocalCrowd.current.places[e.placeId]?.takeIf { e.status(now) == Status.LIVE && now.toEpochMilli() - it.at < OLD && it.a.there + it.a.over > 0 }

/** Asks the server only while the app is on screen. */
@Composable
fun rememberCrowd(store: Store, s: Settings): Crowd {
    val c = LocalContext.current; val owner = LocalLifecycleOwner.current
    var places by remember(s.server, s.serverCode) { mutableStateOf(emptyMap<String, AnswersNow>()) }; var project by remember(s.server, s.serverCode) { mutableLongStateOf(0L) }
    fun since(a: Answers) = AnswersNow(a, System.currentTimeMillis() - a.age * 1000)
    LaunchedEffect(owner, s.server, s.serverCode) {
        if (Remote.address(s.server) == null) return@LaunchedEffect
        val remote = Remote(store)
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { remote.answers()?.let { l -> project = if (l.on) l.project else 0; places = if (l.on) l.places.mapValues { (_, a) -> since(a) } else emptyMap() }; delay(120_000) }
        }
    }
    val at = remember(store) { AtProtest(c, store) }
    return remember(places, project) { Crowd(places, if (project <= 0) null else { e, p, there ->
        at.answer(project, p, there, e.localDate ?: Instant.now().atZone(ISRAEL).toLocalDate()).also { r -> if (r is AtProtest.Result.Thanks) places = places + (p.id to since(r.now)) }
    }) }
}

internal object AnswerWords {
    fun title(a: Answers?, he: Boolean) = when {
        a == null -> if (he) "ההפגנה עדיין שם?" else "Is it still there?"
        a.saysOver -> if (he) "משתמשים: ההפגנה הסתיימה" else "Users say it's over"
        a.saysThere -> if (he) "משתמשים: עדיין שם" else "Users say it's still there"
        else -> if (he) "משתמשים: לא ברור אם עדיין שם" else "Users: unclear if still there"
    }
    fun counts(a: Answers, he: Boolean) = if (he) "עדיין שם: ${a.there} · הסתיימה: ${a.over}" else "Still there: ${a.there} · It's over: ${a.over}"
    /** The text, and whether the phone's settings can help. */
    fun result(r: AtProtest.Result, he: Boolean): String = when (r) {
        is AtProtest.Result.Thanks -> if (he) "תודה! התשובה התקבלה." else "Thank you! Your answer was received."
        AtProtest.Result.NoPosition -> if (he) "לא ניתן לקבוע את המיקום במדויק. ודאו שהמיקום מופעל ונסו שוב." else "Your exact position could not be found. Check that location is on and try again."
        AtProtest.Result.TooFar -> if (he) "אפשר לענות רק במרחק של עד כקילומטר מההפגנה." else "You can only answer within about 1 km of the protest."
        AtProtest.Result.NotConfirmed -> if (he) "Google Play לא אישר את האפליקציה. אפשר לענות רק מאפליקציה שהותקנה מ-Google Play." else "Google Play could not confirm the app. Answers only work in the app installed from Google Play."
        AtProtest.Result.NotLive -> if (he) "ההפגנה כבר לא מופיעה בשרת כפעילה." else "The server no longer lists this protest as live."
        AtProtest.Result.TooMany -> if (he) "יותר מדי תשובות. נסו שוב מאוחר יותר." else "Too many answers. Try again later."
        AtProtest.Result.Failed -> if (he) "השליחה נכשלה. נסו שוב." else "Could not send. Try again."
    }
}

@Composable private fun Answers.tone() = LocalPalette.current.let { if (saysOver) it.ended else if (saysThere) it.live else it.unclear }

/** On cards: only when the answers say something. */
@Composable
fun AnswerBadge(e: ProtestEvent, now: Instant) {
    val a = answersAt(e, now)?.a ?: return
    if (a.saysOver || a.saysThere) Badge(R.drawable.ic_people, AnswerWords.title(a, LocalHe.current), a.tone())
}

@Composable
fun AnswerPanel(e: ProtestEvent, place: Place, store: Store, far: Boolean, now: Instant, modifier: Modifier) {
    val send = LocalCrowd.current.send ?: return; val got = answersAt(e, now); if (far && got == null) return
    val c = LocalContext.current; val he = LocalHe.current; val soft = MaterialTheme.colorScheme.onSurfaceVariant; val scope = rememberCoroutineScope()
    val s by store.settings.collectAsState()
    var asked by rememberSaveable(e.id) { mutableStateOf<Boolean?>(null) }; var explain by rememberSaveable(e.id) { mutableStateOf(false) }
    var busy by remember(e.id) { mutableStateOf(false) }; var result by remember(e.id) { mutableStateOf<AtProtest.Result?>(null) }; var refused by remember(e.id) { mutableStateOf(false) }
    fun go() { val there = asked ?: return; if (busy) return; busy = true; result = null; refused = false; scope.launch { try { result = send(e, place, there) } finally { busy = false } } }
    val permit = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (AtProtest.allowed(c)) go() else refused = true }
    fun start() { if (AtProtest.allowed(c)) go() else permit.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)) }
    fun tap(there: Boolean) { asked = there; if (s.answerSeed.isEmpty()) explain = true else start() }

    Panel(modifier, spacing = 12.dp) {
        Row(Modifier.semantics(true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            val tone = got?.a?.tone() ?: LocalPalette.current.unclear
            Box(Modifier.size(44.dp).clip(MaterialTheme.shapes.small).background(tone.tint), Alignment.Center) { Glyph(R.drawable.ic_people, null, 26.dp, tone.ink) }
            Column(Modifier.weight(1f)) {
                Text(t("From people at the spot", "מאנשים במקום"), color = soft, style = MaterialTheme.typography.labelMedium)
                Text(AnswerWords.title(got?.a, he), style = MaterialTheme.typography.titleMedium)
                if (got != null) Text("${AnswerWords.counts(got.a, he)} · ${Words.ago(got.at, now, he)}", style = MaterialTheme.typography.bodyMedium)
            }
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
        }
        if (!far) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({ tap(true) }, Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp), !busy) { Text(t("Still there", "עדיין שם"), textAlign = TextAlign.Center) }
            OutlinedButton({ tap(false) }, Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp), !busy) { Text(t("It's over", "הסתיימה"), textAlign = TextAlign.Center) }
        }
        val said = if (refused) t("Answering needs your precise location. It is checked on this phone and not sent.", "כדי לענות נדרש מיקום מדויק. הוא נבדק בטלפון הזה ואינו נשלח.") else result?.let { AnswerWords.result(it, he) }
        if (said != null) Text(said, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
        // After two refusals Android no longer asks.
        if (refused) TextButton({ runCatching { c.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}"))) } }) { Text(t("Open settings", "פתח הגדרות")) }
        Text(t("Reported by users, not confirmed. News and police reports come first.", "דיווח של משתמשים, לא מאומת. דיווחי חדשות ומשטרה קודמים לו."), color = soft, style = MaterialTheme.typography.bodySmall)
        if (got != null) TextButton({ Actions.wrongAnswer(c, e, he) }) { Text(t("Report a wrong answer", "דווח על תשובה שגויה")) }
    }
    if (explain) AlertDialog({ explain = false; asked = null }, title = { Text(t("Before your first answer", "לפני התשובה הראשונה")) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
            Text(t("Answer only what you see yourself, at the spot. Do not answer while driving. False answers are not allowed.", "ענו רק על מה שאתם רואים בעצמכם, במקום. אל תענו בזמן נהיגה. אסור לתת תשובות כוזבות."))
            Text(t("What is sent to our server: the name of the place, your answer, a random number for this protest, and a check by Google Play that this is the real app. So the server learns that someone is near this place.", "מה נשלח לשרת שלנו: שם המקום, התשובה, מספר אקראי להפגנה הזאת ואישור של Google Play שזו האפליקציה האמיתית. כך השרת יודע שמישהו נמצא ליד המקום."))
            Text(t("Your exact position is checked on this phone and is not sent. Answers are deleted after 45 minutes.", "המיקום המדויק נבדק בטלפון הזה ואינו נשלח. התשובות נמחקות אחרי 45 דקות."))
        }
    }, confirmButton = { Button({ explain = false; AtProtest.agree(store); start() }) { Text(t("Agree and answer", "אישור ושליחה")) } }, dismissButton = { TextButton({ explain = false; asked = null }) { Text(t("Cancel", "ביטול")) } })
}

/** True when this phone surely is somewhere else, so that the buttons would only lead to a refusal. */
internal fun surelyFar(s: Settings, st: il.hafgana.app.State, e: ProtestEvent, now: Long) = s.useGps && st.gpsLat != null && now - st.gpsAt < 30 * 60_000L && (Ranker.distance(e, Store.here(s, st)) ?: 0.0) > FAR_KM
