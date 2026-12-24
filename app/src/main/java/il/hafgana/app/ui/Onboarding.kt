package il.hafgana.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import il.hafgana.app.*
import il.hafgana.app.R
import il.hafgana.engine.Catalog

@Composable
fun Onboarding(store: Store) {
    val c = LocalContext.current; val s by store.settings.collectAsState(); val p = LocalPalette.current
    val begin = { store.edit { it.copy(onboarded = true) }; ScanService.start(c, true) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { begin() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp)).background(p.hero).drawBehind {
                    val at = Offset(if (layoutDirection == LayoutDirection.Ltr) 72.dp.toPx() else size.width - 72.dp.toPx(), 118.dp.toPx())
                    for (i in 1..7) drawCircle(p.heroLine, (24 + i * 44).dp.toPx(), at, 1f - i * .11f, Stroke(1.5.dp.toPx()))
                }.statusBarsPadding().padding(24.dp, 8.dp, 24.dp, 24.dp), Arrangement.spacedBy(12.dp)) {
                    TextButton({ store.edit { it.copy(hebrew = !it.hebrew, languageChosen = true) } }, Modifier.align(Alignment.End).heightIn(min = 48.dp), colors = ButtonDefaults.textButtonColors(contentColor = p.onHero)) {
                        Glyph(R.drawable.ic_language, null, 20.dp); Spacer(Modifier.width(8.dp)); Text(if (s.hebrew) "English" else "עברית")
                    }
                    Logo(96.dp, background = p.hero)
                    Text(t("Hafgana Radar", "רדאר הפגנות"), Modifier.semantics { heading() }, p.onHero, style = MaterialTheme.typography.displaySmall)
                    Text(t("When and where there is a hafgana near you.", "מתי ואיפה יש הפגנה קרוב אליכם."), color = p.onHeroSoft, style = MaterialTheme.typography.bodyLarge)
                }
                Column(Modifier.widthIn(max = 600.dp).padding(16.dp), Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), Arrangement.spacedBy(12.dp)) {
                        Point(R.drawable.ic_nav_sources, t("Checks ${Catalog.sourceCount} Israeli websites and channels every 5 minutes", "בודק ${Catalog.sourceCount} אתרים וערוצים ישראליים כל 5 דקות"))
                        Point(R.drawable.ic_type_demonstration, t("Shows type, reason, organiser, legal status and blocked roads, always with the source", "מציג סוג, סיבה, מארגנים, מעמד חוקי וכבישים חסומים, תמיד עם המקור"))
                        Point(R.drawable.ic_verified, t("Neutral and free, no account, and your location never leaves the phone", "ניטרלי ובחינם, בלי חשבון, והמיקום שלכם לא יוצא מהטלפון"))
                    }
                    Panel(Modifier.fillMaxWidth(), pad = PaddingValues(16.dp, 14.dp)) {
                        Text(t("Where do you live?", "איפה אתם גרים?"), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                        HomeRow(store); GpsRow(store); BatteryRow()
                    }
                }
            }
            Surface(color = MaterialTheme.colorScheme.background) {
                Button({ if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else begin() }, Modifier.navigationBarsPadding().widthIn(max = 600.dp).fillMaxWidth().padding(16.dp, 10.dp).heightIn(min = 54.dp), shape = MaterialTheme.shapes.medium) { Text(t("Start", "התחל"), style = MaterialTheme.typography.titleMedium) }
            }
        }
    }
}

@Composable private fun Point(@DrawableRes icon: Int, text: String) = Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
    Glyph(icon, null, 24.dp, MaterialTheme.colorScheme.primary); Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
}
