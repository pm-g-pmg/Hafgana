package il.hafgana.app

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import il.hafgana.engine.Category
import il.hafgana.engine.Post
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.Executors

/**
 * Free extra input: reads notifications of X, Telegram and WhatsApp on this phone, each only while the user has switched it on.
 * Nothing is written to the log, and a text that is not recognised as an event is forgotten at once.
 */
class XListener : NotificationListenerService() {
    /** One after another, so that a busy group cannot start dozens of threads. */
    private val worker = Executors.newSingleThreadExecutor()

    override fun onNotificationPosted(n: StatusBarNotification) {
        val store = Store.get(this)
        if (!wanted(n.packageName, store.settings.value)) return
        val chat = n.packageName != X_APP
        // This method runs on the main thread, and the text comes from strangers.
        runCatching { worker.execute { runCatching {
            val posts = if (chat) Chats.posts(n.packageName, n.notification, System.currentTimeMillis()) else listOfNotNull(post(n.notification, n.postTime))
            if (posts.isNotEmpty() && (application as App).scanner.ingest(posts, strict = true)) { Notifier.alert(this, store); Widget.update(this) }
        } } }
    }

    /** Some phones drop the connection after an update; ask for it back while it is still allowed. */
    override fun onListenerDisconnected() { if (allowed(this)) runCatching { requestRebind(ComponentName(this, XListener::class.java)) } }
    override fun onDestroy() { worker.shutdown(); super.onDestroy() }

    companion object {
        const val X_APP = "com.twitter.android"
        fun allowed(c: Context) = c.packageName in NotificationManagerCompat.getEnabledListenerPackages(c)

        fun wanted(app: String, s: Settings) = when (app) { X_APP -> s.xNotifications; in Chats.TELEGRAM -> s.tgNotifications; in Chats.WHATSAPP -> s.waNotifications; else -> false }

        fun post(n: Notification, at: Long): Post? {
            val x = n.extras
            // Direct messages arrive through the same app: they are private and never looked at.
            if (n.category == Notification.CATEGORY_MESSAGE || x.containsKey(Notification.EXTRA_MESSAGES) || x.containsKey(Notification.EXTRA_CONVERSATION_TITLE) || n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
            val text = (x.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: x.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim()
                ?.let { Chats.clean(it.take(4000)) }
            if (text.isNullOrEmpty()) return null
            val who = x.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty().ifEmpty { "X" }
            // The notification holds no public link, so link to a search for its words.
            val words = text.split(Regex("\\s+")).take(8).joinToString(" ")
            return Post("X: $who", Category.X, "https://x.com/search?q=" + URLEncoder.encode(words, "UTF-8"), text, Instant.ofEpochMilli(at))
        }
    }
}

/** Group and channel posts out of messenger notifications. Whatever cannot be shown to be a group is treated as private. */
object Chats {
    val TELEGRAM = setOf("org.telegram.messenger", "org.telegram.messenger.web", "org.telegram.messenger.beta")
    val WHATSAPP = setOf("com.whatsapp", "com.whatsapp.w4b")
    private const val FRESH = 30 * 60_000L

    fun isGroup(app: String, n: Notification): Boolean {
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false // mixes several chats
        val shortcut = n.shortcutId.orEmpty()
        // Below Android 9 messengers mark every chat as a group conversation.
        val marked = Build.VERSION.SDK_INT >= 28 && n.extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
        return when (app) {
            // Telegram names the kind of chat for watches: tgchat = group or channel, tguser = person, tgenc = secret chat.
            in TELEGRAM -> NotificationCompat.WearableExtender(n).dismissalId.let { if (it.isNullOrEmpty()) marked else it.startsWith("tgchat") }
            in WHATSAPP -> !shortcut.endsWith("@s.whatsapp.net") && !shortcut.endsWith("@lid") && (marked || shortcut.endsWith("@g.us"))
            else -> false
        }
    }

    /** Neither the sender nor the name of the group is taken over. */
    fun posts(app: String, n: Notification, now: Long): List<Post> {
        if (!isGroup(app, n)) return emptyList()
        val telegram = app in TELEGRAM
        // Without separate messages the text begins with the sender's name, so it is left alone.
        @Suppress("DEPRECATION") val messages = n.extras.getParcelableArray(Notification.EXTRA_MESSAGES)?.filterIsInstance<Bundle>().orEmpty()
        return messages.mapNotNull { m ->
            val at = m.getLong("time")
            // Messages without a sender are the user's own.
            val own = m.getCharSequence("sender").isNullOrEmpty() && !m.containsKey("sender_person") && !m.containsKey("person")
            if (own || now - at !in -60_000..FRESH) return@mapNotNull null
            val text = clean(m.getCharSequence("text")?.toString().orEmpty().take(4000)).ifEmpty { return@mapNotNull null }
            // There is no public link. The address only serves to recognise the same text again and cannot be opened.
            val id = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
            // Counted like X: a rumour that goes round in chats must not look confirmed by outlets.
            Post(if (telegram) "Telegram" else "WhatsApp group", Category.X, "notification:${if (telegram) "telegram" else "whatsapp"}/$id", text, Instant.ofEpochMilli(at))
        }.distinctBy { it.url }
    }

    private val private = listOf(
        Regex("(?i)\\b(?:https?://|www\\.|wa\\.me/|t\\.me/)\\S+"), Regex("[^\\s@]{1,64}@[^\\s@.]{1,100}\\.[^\\s@]{1,255}"), Regex("(?<!\\S)@\\S+"),
        // International and Israeli numbers, with or without separators.
        Regex("(?<!\\d)(?:\\+|00)\\d(?:[\\s().-]{0,2}\\d){7,14}(?!\\d)"), Regex("(?<!\\d)0(?:[23489]|5\\d|7\\d)[\\s.-]?\\d{3}[\\s.-]?\\d{4}(?!\\d)"), Regex("(?<!\\d)0(?:5\\d|7\\d)[\\s.-]?\\d{2}[\\s.-]?\\d{2}[\\s.-]?\\d{3}(?!\\d)"),
        Regex("(?<![\\d*])1[-\\s]?[78]00(?:[-\\s]?\\d){6}(?!\\d)"), Regex("(?<!\\d)\\d{9,}(?!\\d)"),
    )
    /** Takes out phone numbers, addresses, mentions and links (which may be invitations). */
    fun clean(s: String): String = private.fold(s.replace(Regex("@\\u2068[^\\u2069]*\\u2069"), " ").replace(Regex("[\\u200e\\u200f\\u202a-\\u202e\\u2066-\\u2069]"), "")) { t, r -> r.replace(t, " ") }.replace(Regex("[ \\t]{2,}"), " ").trim()
}
