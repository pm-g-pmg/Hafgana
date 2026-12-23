package il.hafgana.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import il.hafgana.app.R
import il.hafgana.engine.*

@get:DrawableRes val EventType.icon get() = when (this) {
    EventType.ROAD_BLOCK -> R.drawable.ic_type_road_block; EventType.PRAYER -> R.drawable.ic_type_prayer; EventType.STRIKE -> R.drawable.ic_type_strike
    EventType.CONVOY -> R.drawable.ic_type_convoy; EventType.MARCH -> R.drawable.ic_type_march; EventType.VIGIL -> R.drawable.ic_type_vigil
    EventType.RALLY -> R.drawable.ic_type_rally; EventType.DEMONSTRATION -> R.drawable.ic_type_demonstration; EventType.CLASHES -> R.drawable.ic_type_clashes
}
@get:DrawableRes val Reason.icon get() = when (this) {
    Reason.DRAFT -> R.drawable.ic_reason_draft; Reason.HOSTAGES -> R.drawable.ic_reason_hostages; Reason.ANTI_GOV -> R.drawable.ic_reason_anti_gov
    Reason.RIGHT -> R.drawable.ic_reason_right; Reason.ARAB_CRIME -> R.drawable.ic_reason_arab_crime; Reason.WAR -> R.drawable.ic_reason_war
    Reason.SETTLEMENT -> R.drawable.ic_reason_settlement; Reason.LABOUR -> R.drawable.ic_reason_labour; Reason.RELIGION -> R.drawable.ic_reason_religion
    Reason.POLICE -> R.drawable.ic_reason_police; Reason.OTHER -> R.drawable.ic_reason_other; Reason.UNKNOWN -> R.drawable.ic_reason_unknown
}
@get:DrawableRes val Legal.icon get() = when (this) {
    Legal.DECLARED_ILLEGAL -> R.drawable.ic_legal_illegal; Legal.UNLICENSED -> R.drawable.ic_legal_unlicensed; Legal.LICENSED -> R.drawable.ic_legal_licensed
    Legal.USUALLY_EXEMPT -> R.drawable.ic_legal_exempt; Legal.NOT_STATED -> R.drawable.ic_legal_not_stated
}
@get:DrawableRes val Status.icon get() = when (this) {
    Status.LIVE -> R.drawable.ic_status_live; Status.UPCOMING -> R.drawable.ic_status_upcoming; Status.UNKNOWN -> R.drawable.ic_status_unclear
    Status.ENDED -> R.drawable.ic_status_ended; Status.CANCELLED -> R.drawable.ic_status_cancelled
}

@get:DrawableRes val Confidence.icon get() = when (this) { Confidence.LOW -> R.drawable.ic_trust_1; Confidence.MEDIUM -> R.drawable.ic_trust_2; Confidence.HIGH -> R.drawable.ic_trust_3 }

/** The colour repeats what the icon and the words already say. */
@Composable fun Legal.tone(): Tone = LocalPalette.current.let {
    when (this) { Legal.DECLARED_ILLEGAL -> it.live; Legal.UNLICENSED -> it.unclear; Legal.LICENSED -> it.good; Legal.USUALLY_EXEMPT, Legal.NOT_STATED -> it.ended }
}

@Composable fun Glyph(@DrawableRes id: Int, says: String? = null, size: Dp = 24.dp, tint: Color = LocalContentColor.current, modifier: Modifier = Modifier) =
    Icon(painterResource(id), says, modifier.size(size), tint)

@get:DrawableRes val Category.icon get() = when (this) {
    Category.POLICE -> R.drawable.ic_reason_police; Category.TRAFFIC -> R.drawable.ic_road; Category.ACTIVIST -> R.drawable.ic_type_demonstration
    Category.LOCAL -> R.drawable.ic_place; Category.X -> R.drawable.ic_reason_other; else -> R.drawable.ic_newspaper
}
