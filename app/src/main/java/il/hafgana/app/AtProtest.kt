package il.hafgana.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationCompat
import com.google.android.gms.tasks.Task
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.StandardIntegrityManager.PrepareIntegrityTokenRequest
import com.google.android.play.core.integrity.StandardIntegrityManager.StandardIntegrityTokenRequest
import il.hafgana.engine.Place
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.security.SecureRandom
import java.time.LocalDate
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * "Is it still there?", answered by someone who stands at a protest. The position is compared with the place here on the phone and is not sent: the server
 * gets the name of the place, the answer, a number that is another one at every protest, and a proof from Google Play that this is the real app.
 */
class AtProtest(private val store: Store, private val remote: Remote = Remote(store), private val position: suspend () -> Location?, private val proof: suspend (Long, String) -> String?) {
    constructor(c: Context, store: Store) : this(store, position = { fix(c.applicationContext) }, proof = { p, h -> playProof(c.applicationContext, p, h) })

    sealed interface Result {
        data class Thanks(val now: Answers) : Result
        data object NoPosition : Result
        data object TooFar : Result
        /** Google Play did not confirm the app, for example because it was not installed from there. */
        data object NotConfirmed : Result
        data object NotLive : Result
        data object TooMany : Result
        data object Failed : Result
    }

    suspend fun answer(project: Long, place: Place, there: Boolean, day: LocalDate): Result {
        val l = position() ?: return Result.NoPosition
        // Positions set by another app are no proof of being there.
        if (LocationCompat.isMock(l)) return Result.NoPosition
        if (!near(l, place)) return Result.TooFar
        val phone = AnswerPost.phone(store.settings.value.answerSeed.ifEmpty { agree(store); store.settings.value.answerSeed }, place.id, day.toString())
        val token = proof(project, AnswerPost.hash(place.id, there, phone)) ?: return Result.NotConfirmed
        return remote.answer(AnswerPost(place.id, there, phone, token))
    }

    companion object {
        const val METRES = 1_000f
        /** A less exact position could be from another part of town. */
        private const val EXACT = 500f
        private const val FRESH = 2 * 60_000L

        fun near(l: Location, p: Place): Boolean { val d = FloatArray(1); Location.distanceBetween(l.latitude, l.longitude, p.lat, p.lon, d); return d[0] <= METRES + minOf(l.accuracy, EXACT) }
        fun allowed(c: Context) = ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        /** The user has read what is sent. The random number never leaves the phone itself. */
        fun agree(store: Store) = store.edit { if (it.answerSeed.isNotEmpty()) it else it.copy(answerSeed = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { b -> "%02x".format(b) }) }

        private fun good(l: Location) = l.hasAccuracy() && l.accuracy <= EXACT && System.currentTimeMillis() - l.time in -FRESH..FRESH

        /** An exact position of now, or null after 20 seconds. Asked for once, only after a tap. */
        @SuppressLint("MissingPermission")
        suspend fun fix(c: Context): Location? {
            if (!allowed(c)) return null
            val lm = c.getSystemService(LocationManager::class.java)
            lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.filter(::good).maxByOrNull { it.time }?.let { return it }
            return withTimeoutOrNull(20_000) { suspendCancellableCoroutine { k ->
                val ear = object : LocationListener {
                    override fun onLocationChanged(l: Location) { if (good(l) && k.isActive) { lm.removeUpdates(this); k.resume(l) } }
                    @Deprecated("Needed below Android 10") override fun onStatusChanged(p: String?, s: Int, b: android.os.Bundle?) {}
                    override fun onProviderEnabled(p: String) {}
                    override fun onProviderDisabled(p: String) {}
                }
                k.invokeOnCancellation { lm.removeUpdates(ear) }
                lm.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER }.forEach { p -> runCatching { lm.requestLocationUpdates(p, 0L, 0f, ear, Looper.getMainLooper()) } }
            } }
        }

        /** Null when Google Play cannot or will not vouch for this app, for example on a phone without it. */
        suspend fun playProof(c: Context, project: Long, hash: String): String? = try {
            withTimeoutOrNull(30_000) {
                val ready = IntegrityManagerFactory.createStandard(c).prepareIntegrityToken(PrepareIntegrityTokenRequest.builder().setCloudProjectNumber(project).build()).await()
                ready.request(StandardIntegrityTokenRequest.builder().setRequestHash(hash).build()).await().token()
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

        private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { k ->
            addOnSuccessListener { if (k.isActive) k.resume(it) }; addOnFailureListener { if (k.isActive) k.resumeWithException(it) }; addOnCanceledListener { k.cancel() }
        }
    }
}
