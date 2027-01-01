package il.hafgana.app

import kotlinx.serialization.Serializable
import java.security.MessageDigest

/** What people at a protest answered to "Is it still there?". Never changes whether a protest counts as live, and never causes an alert. */
@Serializable
data class Answers(
    val there: Int = 0, val over: Int = 0,
    /** Seconds since the newest answer; an age, because the clock of the phone may be wrong. */
    val age: Long = 0,
) {
    /** One or two people cannot say for everybody that a protest has ended. */
    val saysOver get() = over >= ENOUGH && over > there
    val saysThere get() = there > 0 && there > over
    companion object { const val ENOUGH = 3 }
}

/** [project]: number of the Google Cloud project that the phone names when it asks Google Play for a proof. */
@Serializable
data class AnswerList(val on: Boolean = false, val project: Long = 0, val places: Map<String, Answers> = emptyMap())

/** [phone]: a number for this protest only, so that one phone counts once. [token]: the proof from Google Play. No position. */
@Serializable
data class AnswerPost(val place: String, val there: Boolean, val phone: String, val token: String) {
    val hash get() = hash(place, there, phone)
    companion object {
        /** Ties the proof to this one answer, so that it cannot be used for another. */
        fun hash(place: String, there: Boolean, phone: String): String = digest("$place|$there|$phone")
        /** Differs for every protest, so that answers at two protests cannot be connected. */
        fun phone(seed: String, place: String, day: String): String = digest("$seed|$place|$day").take(32)
        private fun digest(s: String) = MessageDigest.getInstance("SHA-256").digest(s.encodeToByteArray()).joinToString("") { "%02x".format(it) }
    }
}
