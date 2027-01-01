package il.hafgana.server

import kotlinx.serialization.json.*
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.concurrent.TimeUnit

/** Whether an answer really comes from this app on a real phone. */
interface Gate {
    enum class Verdict { REAL, REFUSED, UNKNOWN }
    /** Number of the Google Cloud project; 0 while the check cannot be made. */
    val project: Long
    fun check(token: String, hash: String): Verdict
    fun summary(): String
}

/**
 * Asks Google Play whether a proof is genuine (Play Integrity, standard requests): the app as Google Play delivered it, on a certified phone, made for
 * exactly this answer and not used before. [account] is the key file of a service account; neither it nor a token is ever printed.
 */
class Integrity(account: String, number: String, private val cap: Int = 9_000, private val app: String = "il.hafgana.radar", private val base: String = "https://playintegrity.googleapis.com", private val login: String = "https://oauth2.googleapis.com", private val clock: () -> Long = System::currentTimeMillis) : Gate {
    private class Account(val mail: String, val key: PrivateKey)
    private class Refused(val code: Int, val why: String) : Exception()
    private val http = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    private val account: Account? = account.takeIf { it.isNotEmpty() }?.let { runCatching {
        val o = Json.parseToJsonElement(it).jsonObject; fun s(n: String) = o.getValue(n).jsonPrimitive.content
        val der = Base64.getMimeDecoder().decode(s("private_key").replace(Regex("-----[A-Z ]+-----"), ""))
        Account(s("client_email"), KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(der)))
    }.getOrNull() }
    private val wanted = number.toLongOrNull()?.takeIf { it > 0 } ?: 0
    val configured = this.account != null && wanted > 0
    /** Google answered the last trial as it should. */
    @Volatile var ready = false; private set
    override val project get() = if (ready) wanted else 0
    @Volatile private var problem: String? = when {
        account.isEmpty() && number.isEmpty() -> "not set up"
        this.account == null -> "PLAY_INTEGRITY_KEY is not the key file of a service account"
        wanted == 0L -> "PLAY_PROJECT_NUMBER is not a number"
        else -> "not tried yet"
    }
    private var access = ""; private var accessUntil = 0L
    private var day = -1L; private var used = 0
    private val refusals = java.util.TreeMap<String, Int>()

    /** Sends a proof that cannot be genuine. Google calls it invalid (400) when key, project and API are in order, and refuses (401, 403) when not. */
    fun trial() {
        if (!configured) return
        try { decode("trial"); ready = true; problem = null } catch (e: Exception) { if (e is Refused && e.code == 400 && e.why != LOGIN) { ready = true; problem = null } else fail(e, true) }
    }
    private fun fail(e: Exception, trial: Boolean = false) {
        problem = if (e is Refused) "Google: HTTP ${e.code}${if (e.why.isEmpty()) "" else " ${e.why}"}" else "Google: ${e.javaClass.simpleName}"
        if (trial || e is Refused && e.code in setOf(401, 403)) ready = false
    }

    override fun check(token: String, hash: String): Gate.Verdict {
        if (!ready) return Gate.Verdict.UNKNOWN
        synchronized(this) { val t = clock() / 86_400_000; if (t != day) { day = t; used = 0; refusals.clear() }; if (used >= cap) return Gate.Verdict.UNKNOWN; used++ }
        val v = try { decode(token) } catch (e: Refused) { if (e.code == 400 && e.why != LOGIN) return refuse("invalid proof"); fail(e); return Gate.Verdict.UNKNOWN } catch (e: Exception) { fail(e); return Gate.Verdict.UNKNOWN }
        problem = null
        val asked = v.part("requestDetails"); val made = asked.text("timestampMillis")?.toLongOrNull() ?: 0
        return when {
            asked.text("requestPackageName") != app -> refuse("another app")
            asked.text("requestHash") != hash -> refuse("made for another answer")
            clock() - made !in -5 * 60_000L..10 * 60_000L -> refuse("too old")
            v.part("appIntegrity").text("appRecognitionVerdict") != "PLAY_RECOGNIZED" -> refuse("not the app from Google Play")
            (v.part("deviceIntegrity")["deviceRecognitionVerdict"] as? JsonArray)?.any { (it as? JsonPrimitive)?.content == "MEETS_DEVICE_INTEGRITY" } != true -> refuse("not a certified phone")
            else -> Gate.Verdict.REAL
        }
    }
    private fun refuse(why: String): Gate.Verdict { synchronized(this) { refusals.merge(why, 1, Int::plus) }; return Gate.Verdict.REFUSED }
    private fun JsonObject.part(n: String) = this[n] as? JsonObject ?: JsonObject(emptyMap())
    private fun JsonObject.text(n: String) = (this[n] as? JsonPrimitive)?.content

    private fun decode(token: String): JsonObject {
        val body = JsonObject(mapOf("integrity_token" to JsonPrimitive(token))).toString().toRequestBody("application/json".toMediaType())
        return call(Request.Builder().url("$base/v1/$app:decodeIntegrityToken").header("Authorization", "Bearer ${ticket()}").post(body).build()).part("tokenPayloadExternal")
    }
    /** Google's access tokens hold for an hour. */
    @Synchronized private fun ticket(): String {
        val t = clock(); if (t < accessUntil) return access
        fun enc(s: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(s)
        val a = account!!; val claims = buildJsonObject { put("iss", a.mail); put("scope", "https://www.googleapis.com/auth/playintegrity"); put("aud", "https://oauth2.googleapis.com/token"); put("iat", t / 1000); put("exp", t / 1000 + 3600) }
        val head = enc("""{"alg":"RS256","typ":"JWT"}""".encodeToByteArray()) + "." + enc(claims.toString().encodeToByteArray())
        val sign = Signature.getInstance("SHA256withRSA").run { initSign(a.key); update(head.encodeToByteArray()); enc(sign()) }
        val r = try { call(Request.Builder().url("$login/token").post(FormBody.Builder().add("grant_type", "urn:ietf:params:oauth:grant-type:jwt-bearer").add("assertion", "$head.$sign").build()).build()) } catch (e: Refused) { throw Refused(e.code, LOGIN) }
        access = r.text("access_token") ?: throw Refused(200, LOGIN); accessUntil = t + 50 * 60_000L
        return access
    }
    private fun call(q: Request): JsonObject = http.newCall(q).execute().use { a ->
        val o = runCatching { Json.parseToJsonElement(a.peekBody(200_000).string()).jsonObject }.getOrDefault(JsonObject(emptyMap()))
        // Only Google's fixed word for the error: the message could repeat what was sent.
        if (!a.isSuccessful) throw Refused(a.code, o.part("error").text("status").orEmpty().filter { it in 'A'..'Z' || it == '_' }.take(40))
        o
    }
    override fun summary() = synchronized(this) { "Google Play check: " + (problem ?: "ready") + "; $used today" + refusals.entries.joinToString("") { (w, n) -> ", $n refused: $w" } }
    private companion object { const val LOGIN = "does not accept the service account" }
}
