package il.hafgana.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import il.hafgana.app.R

/** Quotes and snippets follow their own language, whatever the language of the app. */
val TextStyle.asWritten get() = copy(textDirection = TextDirection.Content, textAlign = TextAlign.Start)

/** The app's sign on its own tile. */
@Composable fun Logo(size: Dp, modifier: Modifier = Modifier, background: Color = colorResource(R.color.brand)) =
    Box(modifier.size(size).clip(MaterialTheme.shapes.small).background(background), Alignment.Center) { Image(painterResource(R.drawable.ic_logo), null, Modifier.size(size * .84f)) }


@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, spacing: Dp = 0.dp, pad: PaddingValues = PaddingValues(16.dp), content: @Composable ColumnScope.() -> Unit) {
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .7f)); val c = MaterialTheme.colorScheme.surfaceContainerLowest
    val inner: @Composable () -> Unit = { Column(Modifier.fillMaxWidth().padding(pad), Arrangement.spacedBy(spacing), content = content) }
    if (onClick == null) Surface(modifier, MaterialTheme.shapes.large, c, border = border) { inner() }
    else Surface(onClick, modifier, shape = MaterialTheme.shapes.large, color = c, border = border) { inner() }
}

@Composable fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)

/** Small label: icon, words and tint always together. */
@Composable
fun Badge(@DrawableRes icon: Int, text: String, tone: Tone, modifier: Modifier = Modifier) =
    Row(modifier.clip(MaterialTheme.shapes.extraSmall).background(tone.tint).padding(horizontal = 8.dp, vertical = 4.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
        Glyph(icon, null, 15.dp, tone.ink); Text(text, color = tone.ink, style = MaterialTheme.typography.labelMedium)
    }

/** Quiet fact beside an icon, used on cards. */
@Composable
fun Meta(@DrawableRes icon: Int, text: String, modifier: Modifier = Modifier, maxLines: Int = 1) =
    Row(modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
        val c = MaterialTheme.colorScheme.onSurfaceVariant
        Glyph(icon, null, 16.dp, c); Text(text, color = c, style = MaterialTheme.typography.bodySmall, maxLines = maxLines, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChoiceChips(items: List<T>, selected: (T) -> Boolean, label: (T) -> String, icon: ((T) -> Int)? = null, modifier: Modifier = Modifier, click: (T) -> Unit) =
    FlowRow(modifier, Arrangement.spacedBy(8.dp)) {
        items.forEach { x ->
            val on = selected(x)
            val lead: (@Composable () -> Unit)? = if (icon != null) ({ Glyph(icon(x), null, 18.dp) }) else if (on) ({ Glyph(R.drawable.ic_check, null, 18.dp) }) else null
            val tail: (@Composable () -> Unit)? = if (icon != null && on) ({ Glyph(R.drawable.ic_check, null, 16.dp) }) else null
            FilterChip(on, { click(x) }, { Text(label(x)) }, leadingIcon = lead, trailingIcon = tail)
        }
    }

@Composable
fun SwitchRow(label: String, on: Boolean, @DrawableRes icon: Int? = null, note: String? = null, enabled: Boolean = true, change: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(on, enabled, Role.Switch, change).padding(vertical = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        icon?.let { Glyph(it, null, 22.dp, MaterialTheme.colorScheme.primary) }
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(on, null, enabled = enabled)
    }

@Composable
fun LinkRow(@DrawableRes icon: Int, label: String, value: String?, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(vertical = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Glyph(icon, null, 22.dp, MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            value?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Glyph(R.drawable.ic_chevron, null, 18.dp, MaterialTheme.colorScheme.onSurfaceVariant)
    }

/** Something the user should know before trusting the list, with one way to fix it. */
@Composable
fun Notice(@DrawableRes icon: Int, text: String, action: String? = null, modifier: Modifier = Modifier, tone: Tone = LocalPalette.current.unclear, onClick: () -> Unit = {}) =
    Surface(modifier.fillMaxWidth(), MaterialTheme.shapes.medium, tone.tint, tone.ink) {
        // A long explanation keeps the full width and has its button underneath.
        val below = action != null && (text.length > 90 || LocalDensity.current.fontScale > 1.3f)
        val button = @Composable { TextButton(onClick, Modifier.heightIn(min = 48.dp), colors = ButtonDefaults.textButtonColors(contentColor = tone.ink)) { Text(action.orEmpty(), fontWeight = FontWeight.SemiBold) } }
        Row(Modifier.padding(start = 14.dp, end = if (action == null || below) 14.dp else 4.dp).heightIn(min = 52.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Glyph(icon, null, 20.dp)
            Column(Modifier.weight(1f)) {
                Text(text, Modifier.padding(top = 10.dp, bottom = if (below) 0.dp else 10.dp), style = MaterialTheme.typography.bodyMedium)
                if (below) Box(Modifier.offset(x = (-12).dp)) { button() }
            }
            if (action != null && !below) button()
        }
    }

/** Radar rings, optionally with a turning sweep, around an icon. */
@Composable
fun RadarArt(@DrawableRes icon: Int, sweeping: Boolean, modifier: Modifier = Modifier, size: Dp = 168.dp) {
    val p = LocalPalette.current
    val ring = MaterialTheme.colorScheme.outlineVariant; val beam = if (p.dark) p.signal else MaterialTheme.colorScheme.primary
    val angle: State<Float> = if (sweeping) rememberInfiniteTransition(label = "sweep").animateFloat(0f, 360f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "angle") else remember { mutableFloatStateOf(0f) }
    Box(modifier.size(size), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2
            for ((i, f) in listOf(1f, .74f, .48f).withIndex()) drawCircle(ring, r * f - 1.dp.toPx(), style = Stroke(1.5.dp.toPx()), alpha = .55f + i * .2f)
            if (sweeping) rotate(angle.value) {
                drawArc(Brush.sweepGradient(0f to Color.Transparent, .25f to beam.copy(alpha = .38f), .2501f to Color.Transparent, center = center), 0f, 90f, true)
                drawLine(beam, center, Offset(center.x, center.y + r), 2.dp.toPx())
            }
        }
        Surface(Modifier.size(size * .38f), CircleShape, if (sweeping) p.hero else MaterialTheme.colorScheme.secondaryContainer, if (sweeping) p.signal else MaterialTheme.colorScheme.onSecondaryContainer) {
            Box(contentAlignment = Alignment.Center) { Glyph(icon, null, size * .18f) }
        }
    }
}

@Composable
fun EmptyState(@DrawableRes icon: Int, title: String, text: String, modifier: Modifier = Modifier, sweeping: Boolean = false, action: String? = null, onClick: () -> Unit = {}) =
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        RadarArt(icon, sweeping)
        Text(title, Modifier.padding(top = 22.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(text, Modifier.padding(top = 8.dp).widthIn(max = 360.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        action?.let { Button(onClick, Modifier.padding(top = 18.dp).heightIn(min = 48.dp)) { Text(it) } }
    }
