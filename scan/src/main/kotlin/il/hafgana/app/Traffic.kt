package il.hafgana.app

import kotlinx.serialization.Serializable

/** How the road at a protest moves. [UNSURE]: too little of the reading was measured just now to say anything. */
enum class Flow { UNSURE, NORMAL, SLOW, JAM, CLOSED }

/** One reading of the main road nearest to a place, as the server hands it to phones. */
@Serializable
data class Traffic(
    val flow: Flow = Flow.UNSURE, val kmh: Int = 0,
    /** Speed on the same road when it is clear. Not what is usual at this hour. */
    val clear: Int = 0,
    /** Speed measured here in the hour before the protest began, if the server knew of it in time. */
    val before: Int? = null,
    /** Seconds since the reading; an age, because the clock of the phone may be wrong. */
    val age: Long = 0,
) {
    val held get() = flow == Flow.JAM || flow == Flow.CLOSED
    /** As slow as it already was before the protest. */
    val asBefore get() = flow != Flow.CLOSED && before != null && kmh >= before * 0.8
}

@Serializable
data class TrafficList(val places: Map<String, Traffic> = emptyMap())
