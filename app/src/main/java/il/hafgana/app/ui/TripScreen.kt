package il.hafgana.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import il.hafgana.app.*
import il.hafgana.app.R
import il.hafgana.engine.*
import java.time.Instant

/** Where are you driving? Shows the protests on the way and hands the destination to Waze. All of it is worked out on the phone. */
@Composable
fun TripDialog(events: List<ProtestEvent>, s: Settings, here: Here?, now: Instant, close: () -> Unit, home: () -> Unit, open: (String) -> Unit) {
    var to by rememberSaveable { mutableStateOf<String?>(null) }; val c = LocalContext.current; val he = LocalHe.current
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = true)) {
        val place = Places[to]
        if (place == null) PlaceList(t("Where are you driving?", "לאן נוסעים?"), emptySet(), false, close, Places.all.filter { it.id != Places.NATIONWIDE }, t("City, junction or square", "עיר, צומת או כיכר"),
            other = { q -> Actions.open(c, TripLinks.search(q), he) }) { to = it }
        else TripResult(events, s, here, place, now, { to = null }, home, open)
    }
}

internal object TripLinks {
    /** Waze takes a destination from outside, but no road to avoid. */
    fun drive(p: Place) = "https://waze.com/ul?ll=${p.lat},${p.lon}&navigate=yes"
    fun search(q: String) = "https://waze.com/ul?q=${android.net.Uri.encode(q.trim())}&navigate=yes"
}

@Composable
internal fun TripResult(events: List<ProtestEvent>, s: Settings, here: Here?, to: Place, now: Instant, back: () -> Unit, home: () -> Unit, open: (String) -> Unit) {
    val c = LocalContext.current; val he = LocalHe.current; val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val found = remember(events, here, to, now) { here?.let { Trip.onTheWay(events, it, to, now) } }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp).heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(back, Modifier.size(48.dp)) { Glyph(R.drawable.ic_back, t("Another destination", "יעד אחר")) }
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text((if (he) "אל " else "To ") + to.label(he), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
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
            Button({ Actions.open(c, TripLinks.drive(to), he) }, Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(16.dp, 10.dp).heightIn(min = 54.dp), shape = MaterialTheme.shapes.medium) { Glyph(R.drawable.ic_navigate, null, 20.dp); Spacer(Modifier.width(8.dp)); Text(t("Drive with Waze", "סע עם Waze")) }
        }
    }
}
