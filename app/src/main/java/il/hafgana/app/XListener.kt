package il.hafgana.app

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import il.hafgana.engine.Category
import il.hafgana.engine.Post
import java.net.URLEncoder
import java.time.Instant
import kotlin.concurrent.thread

/** Free way to include X: reads the notifications of the X app on this phone, only while the user has switched it on. */
class XListener : NotificationListenerService() {
    override fun onNotificationPosted(n: StatusBarNotification) {
        if (n.packageName != X_APP || !Store.get(this).settings.value.xNotifications) return
        val post = post(n.notification, n.postTime) ?: return
        thread { (application as App).scanner.ingest(listOf(post)); Notifier.alert(this, Store.get(this)) }
    }

    companion object {
        const val X_APP = "com.twitter.android"
        fun allowed(c: Context) = c.packageName in NotificationManagerCompat.getEnabledListenerPackages(c)

        fun post(n: Notification, at: Long): Post? {
            val x = n.extras
            val text = (x.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: x.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim()
            if (text.isNullOrEmpty()) return null
            val who = x.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty().ifEmpty { "X" }
            // The notification holds no public link, so link to a search for its words.
            val words = text.split(Regex("\\s+")).take(8).joinToString(" ")
            return Post("X: $who", Category.X, "https://x.com/search?q=" + URLEncoder.encode(words, "UTF-8"), text, Instant.ofEpochMilli(at))
        }
    }
}
