package il.hafgana.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import il.hafgana.app.*
import il.hafgana.app.R
import il.hafgana.engine.*
import kotlinx.coroutines.delay
import java.time.Instant

/** Where a trip ends: a place of the catalogue, or an address found by the server. */
internal class Goal(val label: String, val lat: Double, val lon: Double, val address: Boolean)
internal fun goal(p: Place, he: Boolean) = Goal(p.label(he), p.lat, p.lon, false)

/** Where are you driving? Shows the protests on the way and hands the destination to Waze. Only the address search asks the server; the way is checked on the phone. Nothing is saved. */
@Composable
fun TripDialog(events: List<ProtestEvent>, s: Settings, here: Here?, now: Instant, find: suspend (String) -> Remote.Found, close: () -> Unit, home: () -> Unit, open: (String) -> Unit) {
    var to by rememberSaveable { mutableStateOf<String?>(null) }; val c = LocalContext.current; val he = LocalHe.current
    var address by rememberSaveable(stateSaver = listSaver<Goal?, Any>({ g -> if (g == null) emptyList() else listOf(g.label, g.lat, g.lon) }, { if (it.isEmpty()) null else Goal(it[0] as String, it[1] as Double, it[2] as Double, true) })) { mutableStateOf<Goal?>(null) }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = true)) {
        val goal = address ?: Places[to]?.let { goal(it, he) }
        if (goal == null) TripList(find, close, { address = Goal(it.label, it.lat, it.lon, it.precision != Precision.PLACE) }, { q -> Actions.open(c, TripLinks.search(q), he) }) { to = it }
        else TripResult(events, s, here, goal, now, { to = null; address = null }, home, open)
    }
}

@Composable
internal fun TripList(find: suspend (String) -> Remote.Found, close: () -> Unit, address: (Address) -> Unit, waze: (String) -> Unit, place: (String) -> Unit) =
    PlaceList(t("Where are you driving?", "לאן נוסעים?"), emptySet(), false, close, Places.all.filter { it.id != Places.NATIONWIDE }, t("Address, city or junction", "כתובת, עיר או צומת"), waze, { q -> Suggestions(q, find, address) }, place)

/** Below three letters nothing is asked, and only once the typing pauses: every question counts towards the day's limit. */
internal const val PAUSE = 600L

@Composable
private fun Suggestions(q: String, find: suspend (String) -> Remote.Found, pick: (Address) -> Unit) {
    val text = q.trim(); val soft = MaterialTheme.colorScheme.onSurfaceVariant
    var found by remember { mutableStateOf<Remote.Found?>(null) }; var busy by remember { mutableStateOf(false) }
    LaunchedEffect(text) {
        found = null; busy = false
        if (text.count { it.isLetterOrDigit() } < 3) return@LaunchedEffect
        delay(PAUSE); busy = true; found = find(text); busy = false
    }
    Column(Modifier.fillMaxWidth()) {
        when (val f = found) {
            null -> Text(if (busy) t("Searching addresses…", "מחפש כתובות…") else t("For an address, type street, number and city. The text you type is sent to the app's server and to TomTom to find it, and is not saved.", "לחיפוש כתובת הקלידו רחוב, מספר ועיר. הטקסט שמוקלד נשלח לשרת האפליקציה ול-TomTom לצורך החיפוש ואינו נשמר."), Modifier.padding(20.dp, 12.dp), soft, style = MaterialTheme.typography.bodySmall)
            is Remote.Found.Places -> {
                f.list.forEach { a ->
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { pick(a) }.heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        Glyph(R.drawable.ic_navigate, null, 20.dp, soft)
                        Column(Modifier.weight(1f)) {
                            Text(a.label, style = MaterialTheme.typography.bodyLarge)
                            Text(when (a.precision) { Precision.HOUSE -> t("Address", "כתובת"); Precision.STREET -> t("Street, without a house number", "רחוב, ללא מספר בית"); Precision.PLACE -> t("Town or area", "יישוב או אזור") }, color = soft, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Text(if (f.list.isEmpty()) t("No address found. Check the spelling or add the city.", "לא נמצאה כתובת. בדקו את האיות או הוסיפו עיר.") else t("Addresses: TomTom", "כתובות: TomTom"), Modifier.padding(20.dp, 8.dp), soft, style = MaterialTheme.typography.bodySmall)
            }
            Remote.Found.Full -> Text(t("Address search has reached its limit for today. Choose a city, junction or square.", "חיפוש הכתובות הגיע למגבלה היומית. בחרו עיר, צומת או כיכר."), Modifier.padding(20.dp, 12.dp), soft, style = MaterialTheme.typography.bodySmall)
            Remote.Found.Failed -> Text(t("Address search is not available right now. Choose a city, junction or square.", "חיפוש הכתובות אינו זמין כרגע. בחרו עיר, צומת או כיכר."), Modifier.padding(20.dp, 12.dp), soft, style = MaterialTheme.typography.bodySmall)
        }
    }
}

internal object TripLinks {
    /** Waze takes a destination from outside, but no road to avoid. */
    fun drive(lat: Double, lon: Double) = "https://waze.com/ul?ll=$lat,$lon&navigate=yes"
    fun search(q: String) = "https://waze.com/ul?q=${android.net.Uri.encode(q.trim())}&navigate=yes"
}

@Composable
internal fun TripResult(events: List<ProtestEvent>, s: Settings, here: Here?, to: Goal, now: Instant, back: () -> Unit, home: () -> Unit, open: (String) -> Unit) {
    val c = LocalContext.current; val he = LocalHe.current; val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val found = remember(events, here, to, now) { here?.let { Trip.onTheWay(events, it, Here(to.lat, to.lon), now, to.address) } }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp).heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(back, Modifier.size(48.dp)) { Glyph(R.drawable.ic_back, t("Another destination", "יעד אחר")) }
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text((if (he) "אל " else "To ") + to.label, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    if (here != null) Text(if (s.useGps) t("From your current location", "מהמיקום הנוכחי") else (if (he) "מ" else "From ") + (Places[s.homeCity]?.label(he) ?: t("home", "הבית")), color = soft, style = MaterialTheme.typography.bodySmall)
                }
            }
            LazyColumn(Modifier.weight(1f).widthIn(max = 680.dp), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item("answer") {
                    if (found == null) Notice(R.drawable.ic_home, t("Choose where you live to check the way", "בחרו איפה אתם גרים כדי לבדוק את הדרך"), t("Choose", "בחירה"), Modifier, LocalPalette.current.upcoming, home)
                    else if (found.isEmpty()) Notice(R.drawable.ic_check, t("No protest known along the way right now", "לא ידוע כעת על הפגנה לאורך הדרך"), tone = LocalPalette.current.good)
                    else Notice(R.drawable.ic_warning, if (found.size == 1) t("1 protest may be on your way", "ייתכן שיש הפגנה אחת בדרך") else t("${found.size} protests may be on your way", "ייתכן שיש ${found.size} הפגנות בדרך"))
                }
                items(found.orEmpty(), { it.id }) { e -> EventCard(e, now, here) { open(e.id) } }
                item("note") { Text(t("Checked along the straight line, not the exact route, for protests that are on or start within two hours. Waze chooses its own way round closures it knows about. It cannot be told from here which road to avoid, so look at its route before you drive.",
                    "הבדיקה היא לאורך הקו הישר ולא לפי המסלול המדויק, עבור הפגנות שמתקיימות או שיתחילו בתוך שעתיים. Waze בוחרת בעצמה דרך שעוקפת חסימות שידועות לה. אי אפשר להורות לה מכאן מאיזה כביש להימנע, לכן בדקו את המסלול לפני הנסיעה."), color = soft, style = MaterialTheme.typography.bodySmall) }
            }
            Button({ Actions.open(c, TripLinks.drive(to.lat, to.lon), he) }, Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(16.dp, 10.dp).heightIn(min = 54.dp), shape = MaterialTheme.shapes.medium) { Glyph(R.drawable.ic_navigate, null, 20.dp); Spacer(Modifier.width(8.dp)); Text(t("Drive with Waze", "סע עם Waze")) }
        }
    }
}
