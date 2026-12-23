package il.hafgana.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import il.hafgana.app.R
import il.hafgana.engine.*

private fun <T> Set<T>.flip(x: T) = if (x in this) this - x else this + x

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterSheet(f: Filters, hasHome: Boolean, radiusKm: Int, count: (Filters) -> Int, change: (Filters) -> Unit, close: () -> Unit) =
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) { FilterPanel(f, hasHome, radiusKm, count(f), change, close) }

@Composable
internal fun ColumnScope.FilterPanel(f: Filters, hasHome: Boolean, radiusKm: Int, count: Int, change: (Filters) -> Unit, close: () -> Unit) {
    val he = LocalHe.current
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t("Filters", "סינון"), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        if (f.count > 0) TextButton({ change(Filters()) }) { Text(t("Clear all", "נקה הכול")) }
    }
    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        SwitchRow(t("Within $radiusKm km of me", "עד $radiusKm ק\"מ ממני"), f.nearby, R.drawable.ic_place, if (hasHome) null else t("Choose a home city in Settings first", "בחרו קודם עיר מגורים בהגדרות"), hasHome) { change(f.copy(nearby = it)) }
        SwitchRow(t("Also show ended and cancelled", "הצג גם שהסתיימו ובוטלו"), f.ended, R.drawable.ic_status_ended) { change(f.copy(ended = it)) }
        Head(t("Type", "סוג")); ChoiceChips(EventType.entries, { it in f.types }, { it.label(he) }, { it.icon }) { change(f.copy(types = f.types.flip(it))) }
        Head(t("Reason", "סיבה")); ChoiceChips(Reason.entries, { it in f.reasons }, { it.label(he) }, { it.icon }) { change(f.copy(reasons = f.reasons.flip(it))) }
        Head(t("Legal status, as reported", "מעמד חוקי, לפי הדיווחים")); ChoiceChips(Legal.entries, { it in f.legals }, { it.label(he) }, { it.icon }) { change(f.copy(legals = f.legals.flip(it))) }
        Head(t("Reliability", "אמינות")); ChoiceChips(Confidence.entries, { it == f.min }, { atLeast(it, he) }) { change(f.copy(min = it)) }
        Spacer(Modifier.height(16.dp))
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Button(close, Modifier.fillMaxWidth().padding(20.dp, 8.dp, 20.dp, 16.dp).heightIn(min = 52.dp), shape = MaterialTheme.shapes.medium) { Text(t("Show ", "הצג ") + Words.events(count, he), style = MaterialTheme.typography.titleSmall) }
    }
}

@Composable private fun Head(x: String) = Text(x, Modifier.padding(top = 18.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall)

internal fun atLeast(c: Confidence, he: Boolean) = when (c) {
    Confidence.LOW -> if (he) "כל דיווח" else "Any report"; Confidence.MEDIUM -> if (he) "סביר ומעלה" else "Likely or better"; Confidence.HIGH -> if (he) "מאומת בלבד" else "Confirmed only"
}

/** What is switched on right now, each removable with one touch. */
@Composable
fun ActiveFilters(f: Filters, radiusKm: Int, change: (Filters) -> Unit) {
    val he = LocalHe.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        if (f.nearby) Active(R.drawable.ic_place, t("Within $radiusKm km", "עד $radiusKm ק\"מ")) { change(f.copy(nearby = false)) }
        if (f.ended) Active(R.drawable.ic_status_ended, t("With ended", "כולל שהסתיימו")) { change(f.copy(ended = false)) }
        if (f.min != Confidence.LOW) Active(R.drawable.ic_verified, atLeast(f.min, he)) { change(f.copy(min = Confidence.LOW)) }
        f.types.forEach { x -> Active(x.icon, x.label(he)) { change(f.copy(types = f.types - x)) } }
        f.reasons.forEach { x -> Active(x.icon, x.label(he)) { change(f.copy(reasons = f.reasons - x)) } }
        f.legals.forEach { x -> Active(x.icon, x.label(he)) { change(f.copy(legals = f.legals - x)) } }
    }
}

@Composable private fun Active(@DrawableRes icon: Int, label: String, remove: () -> Unit) {
    val says = t("Remove filter: $label", "הסר סינון: $label")
    InputChip(true, remove, { Text(label) }, Modifier.semantics { contentDescription = says }, leadingIcon = { Glyph(icon, null, 18.dp) }, trailingIcon = { Glyph(R.drawable.ic_close, null, 16.dp) })
}
