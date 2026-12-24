package il.hafgana.app

import android.app.Notification
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import il.hafgana.engine.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val c: Context get() = RuntimeEnvironment.getApplication()
    private val now = System.currentTimeMillis()
    private val wa = "com.whatsapp"; private val tg = "org.telegram.messenger"
    private val live = "מפגינים חוסמים כעת את כביש 4 במחלף גהה"

    private fun chat(text: String, group: Boolean, title: String? = "חברים של משה", dismissal: String? = null, at: Long = now, own: Boolean = false, summary: Boolean = false): Notification {
        val style = NotificationCompat.MessagingStyle(Person.Builder().setName("Me").build()).setGroupConversation(group).setConversationTitle(title)
            .addMessage(text, at, if (own) null else Person.Builder().setName("Moshe Private").build())
        return NotificationCompat.Builder(c, "x").setSmallIcon(R.drawable.ic_megaphone).setCategory("msg").setStyle(style).setGroup("g").setGroupSummary(summary)
            .apply { dismissal?.let { extend(NotificationCompat.WearableExtender().setDismissalId(it)) } }.build()
    }

    @Test fun oneToOneChatsAreNeverRead() {
        assertTrue(Chats.posts(wa, chat(live, false, null), now).isEmpty()); assertTrue(Chats.posts(tg, chat(live, false, null), now).isEmpty())
        assertTrue(Chats.posts(tg, chat(live, false, null, "tguser12_3"), now).isEmpty()); assertTrue("secret chat", Chats.posts(tg, chat(live, true, "x", "tgenc1_3"), now).isEmpty())
        // Telegram's own mark wins over the flag.
        assertTrue(Chats.posts(tg, chat(live, true, "x", "tguser12_3"), now).isEmpty())
        assertTrue("several chats mixed", Chats.posts(wa, chat(live, true, summary = true), now).isEmpty()); assertTrue("own message", Chats.posts(wa, chat(live, true, own = true), now).isEmpty())
        assertTrue("plain notification without structure", Chats.posts(wa, NotificationCompat.Builder(c, "x").setContentTitle("Moshe").setContentText(live).build(), now).isEmpty())
        assertTrue("old message", Chats.posts(wa, chat(live, true, at = now - 3_600_000), now).isEmpty()); assertTrue("another app", Chats.posts("com.other", chat(live, true), now).isEmpty())
    }

    @Test @Config(sdk = [27]) fun oldAndroidMarksEveryChatAsGroup() {
        assertTrue(Chats.posts(wa, chat(live, true, "Moshe"), now).isEmpty()); assertTrue(Chats.posts(tg, chat(live, true, "Moshe", "tguser1_1"), now).isEmpty())
        assertEquals(1, Chats.posts(tg, chat(live, true, "Group", "tgchat1_1"), now).size)
    }

    @Test fun groupsWithoutNames() {
        val p = Chats.posts(wa, chat(live, true), now).single(); assertEquals("WhatsApp group", p.outlet); assertFalse(p.toString().contains("Moshe") || p.toString().contains("משה")); assertFalse(Actions.isWeb(p.url))
        assertEquals("Telegram", Chats.posts(tg, chat(live, false, null, "tgchat99_5"), now).single().outlet) // a channel
        assertEquals("the same text is the same post", p.url, Chats.posts(wa, chat(live, true), now).single().url)
    }

    @Test fun onlyEventsAreKeptAndNothingIsLogged() {
        ShadowLog.clear(); val dir = tmp.newFolder(); val store = Store(dir); val s = Scanner(store, tmp.newFolder(), emptyList())
        fun send(t: String) = s.ingest(Chats.posts(wa, chat(t, true), now), strict = true)
        for (t in listOf("משה, מה שלומך? הסיסמה שלי היא 1234", "היתה לי מחאה קטנה אתמול בבית", "הפגנה מחר בשעה 19:00", "הפגנה חשובה בצומת קפלן", "מחר הפגנות ברחבי הארץ בשעה 19:00", "התור לרופא בקפלן מחר בשעה 10:00")) assertFalse(t, send(t))
        assertTrue(store.state.value.events.isEmpty()); assertFalse(File(dir, "state.json").exists())
        assertTrue(send("הפגנה נגד הממשלה מחר (${java.time.LocalDate.now(ISRAEL).plusDays(1).let { "${it.dayOfMonth}.${it.monthValue}" }}) בשעה 19:00 בצומת קפלן, פרטים אצל דני 050-1234567 או dani@mail.com https://chat.whatsapp.com/AbC")); assertTrue(send(live))
        val saved = File(dir, "state.json").readText()
        for (x in listOf("050", "1234567", "dani", "chat.whatsapp", "Moshe", "משה")) assertFalse(x, x in saved)
        assertEquals(setOf("kaplan", "geha"), store.state.value.events.map { it.placeId }.toSet()); assertEquals(Confidence.LOW, store.state.value.events[0].confidence)
        assertTrue(ShadowLog.getLogs().none { l -> listOf("הפגנה", "מפגינים", "1234").any { it in l.msg.orEmpty() } })
    }

    @Test fun phoneNumbers() {
        for (n in listOf("050-1234567", "0501234567", "050 123 4567", "+972 50-123-4567", "+972501234567", "00972-50-1234567", "03-6123456", "077-1234567", "052-12-34-567", "1-700-123-456", "972501234567")) assertEquals(n, "א ב", Chats.clean("א $n ב"))
        for (t in listOf("24.12.2026 בשעה 19:00", "כביש 443 וכביש 1", "02.03.2026 19:00", "19:00-21:30", "צומת 04.05.26 בשעה 18:30")) assertEquals(t, Chats.clean(t))
        assertEquals("שלום לכולם", Chats.clean("שלום @\u2068Moshe Cohen\u2069 לכולם")); assertEquals("שלום", Chats.clean("שלום @972501234567"))
    }

    @Test fun eachSourceHasItsOwnSwitch() {
        assertFalse(XListener.wanted(wa, Settings(xNotifications = true, tgNotifications = true))); assertTrue(XListener.wanted(wa, Settings(waNotifications = true))); assertFalse(XListener.wanted(tg, Settings(waNotifications = true, xNotifications = true)))
        assertTrue(XListener.wanted(tg, Settings(tgNotifications = true))); assertFalse(XListener.wanted(XListener.X_APP, Settings(waNotifications = true, tgNotifications = true))); assertFalse(XListener.wanted("com.bank", Settings(true, waNotifications = true, tgNotifications = true, xNotifications = true)))
    }

    @Test fun directMessagesOfXAreIgnored() {
        assertNull(XListener.post(chat(live, false, null), now)); assertNull(XListener.post(NotificationCompat.Builder(c, "x").setCategory("msg").setContentTitle("a").setContentText(live).build(), now))
        assertNotNull(XListener.post(NotificationCompat.Builder(c, "x").setContentTitle("Reporter").setContentText(live).build(), now))
    }

    /** Anyone in a group can send such a text; it once took half a minute on the main thread. */
    @Test fun hostileTextIsCleanedQuickly() {
        for (x in listOf("a@".repeat(2000), "a".repeat(4000), "a@a.".repeat(1000), "05-".repeat(1333), "+1 ".repeat(1333))) { val t = System.nanoTime(); Chats.clean(x); val ms = (System.nanoTime() - t) / 1_000_000; assertTrue("${x.take(6)}: $ms ms", ms < 2000) }
        for (m in listOf("dani@mail.com", "d.c-1@mail.co.il", "דני@דואר.קום")) assertEquals("א ב", Chats.clean("א $m ב"))
    }

    @Test fun chatsConfirmNothing() {
        val all = Chats.posts(wa, chat(live, true), now) + Chats.posts(tg, chat("כביש 4 חסום כעת במחלף גהה, המון מפגינים במקום", true, "x", "tgchat1"), now)
        val e = event("a").copy(sources = all.map { SourceRef(it.outlet, it.category, it.url, it.text, now) }); assertEquals(2, e.sources.size); assertEquals(Confidence.LOW, e.confidence)
        assertEquals("one newspaper and two chats", Confidence.LOW, e.copy(sources = e.sources + SourceRef("ynet", Category.NEWS, "https://y", "s", now)).confidence)
    }
}
