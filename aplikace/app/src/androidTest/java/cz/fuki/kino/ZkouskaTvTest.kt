package cz.fuki.kino

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.UnknownHostException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException

/**
 * Zkouška TV na Androidu 6. Místo vysílání ČT hraje krátké video vyrobené v zařízení, na internet se nesahá.
 * Jestli projektor přehraje skutečné vysílání, tahle zkouška neříká. To ukáže až obrazovka na projektoru.
 */
@RunWith(AndroidJUnit4::class)
class ZkouskaTvTest {
    private val i = InstrumentationRegistry.getInstrumentation()
    private val c = i.targetContext
    private val klip = File(c.cacheDir, "zkouska-tv.mp4")
    private val ptali = Collections.synchronizedList(ArrayList<String>())
    private var otevrena: ZkouskaTv? = null

    private fun hrat() = Tv.Vysilani(Uri.fromFile(klip).toString(), chranene = false, hls = false)

    @Before fun priprav() {
        if (!klip.exists()) Klip.vyrob(klip, 12)
        Tv.zdroj = { s -> ptali += s.id; hrat() }
    }
    @After fun uklid() { otevrena?.let { a -> i.runOnMainSync { a.finish() } }; Tv.zdroj = null }

    private fun otevri() = (i.startActivitySync(Intent(c, ZkouskaTv::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ZkouskaTv).also { otevrena = it; i.waitForIdleSync() }
    private fun <T> na(co: () -> T): T { var v: T? = null; i.runOnMainSync { v = co() }; @Suppress("UNCHECKED_CAST") return v as T }
    private fun cekej(co: String, kdy: () -> Boolean) { val k = SystemClock.uptimeMillis() + 20_000; while (!kdy()) { assertTrue(co, SystemClock.uptimeMillis() < k); SystemClock.sleep(100) } }
    private fun text(a: ZkouskaTv) = na { a.popis.text.toString() }
    private fun hraje(a: ZkouskaTv) = na { a.p?.isPlaying } == true
    private fun klavesa(k: Int) { i.sendKeyDownUpSync(k); SystemClock.sleep(400) }

    @Test fun prehrajeZmeriAPrepne() {
        val a = otevri()
        cekej("první stanice hraje: ${text(a)}") { hraje(a) && text(a).contains("320×240") }
        cekej("změří obraz, zvuk a plynulost: ${text(a)}") { text(a).let { it.contains("snímků za vteřinu") && it.contains("Zvuk:  AAC") && it.contains("Plynulost:  zahozeno") && it.contains("Přenos:  nechráněný") } }
        text(a).let { t ->
            assertTrue(t, t.contains("ČT sport  (1 ze 2)")); assertTrue(t, t.contains("Projektor:  Widevine")); assertTrue(t, t.contains("Plátno:  "))
            assertFalse("adresa vysílání není vidět: $t", t.contains("file:") || t.contains("http") || t.contains(klip.name))
        }
        val prvni = na { a.p }
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("druhá stanice hraje: ${text(a)}") { text(a).contains("ČT2  (2 ze 2)") && hraje(a) }
        assertNotSame("starý přehrávač je pryč", prvni, na { a.p }); assertEquals(listOf("CH_4", "CH_2"), ptali.toList())
        klavesa(KeyEvent.KEYCODE_DPAD_LEFT)
        cekej("zpátky na první") { text(a).contains("ČT sport  (1 ze 2)") && hraje(a) }
        // Emulátor má jediný režim plátna, na projektoru se tu zkusí 50 Hz.
        klavesa(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(text(a), text(a).contains("50 Hz"))
        klavesa(KeyEvent.KEYCODE_BACK)
        cekej("po Zpět je zavřeno") { a.isDestroyed }
        assertNull("a nic nehraje", na { a.p })
    }

    /** Nález z návrhu v Issue #24: při rychlém A → B platí jen poslední požadavek. */
    @Test fun opozdenaOdpovedPrvniStaniceNicNezmeni() {
        val pustit = CountDownLatch(1)
        Tv.zdroj = { s -> ptali += s.id; if (s.id == "CH_4") pustit.await(15, TimeUnit.SECONDS); hrat() }
        val a = otevri()
        cekej("ptá se na první") { ptali.contains("CH_4") }
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("druhá hraje: ${text(a)}") { text(a).contains("ČT2  (2 ze 2)") && hraje(a) }
        val druhy = na { a.p }
        pustit.countDown()
        SystemClock.sleep(1_500)
        assertSame(druhy, na { a.p }); assertTrue(hraje(a)); assertTrue(text(a), text(a).contains("ČT2  (2 ze 2)"))
    }

    @Test fun chranenyPrenosNepusti() {
        Tv.zdroj = { Tv.Vysilani("https://vysilani.priklad.test/tajne?drmOnly=true", chranene = true) }
        val a = otevri()
        cekej("řekne, že je chráněný: ${text(a)}") { text(a).contains("chráněný (DRM), zkouška ho nepouští") }
        val t = text(a)
        assertNull(na { a.p }); assertTrue(t, t.contains("Přenos:  chráněný (DRM)")); assertTrue(t, t.contains("ČT sport:  nejde"))
        assertFalse(t, t.contains("priklad") || t.contains("tajne"))
    }

    @Test fun chybuNapiseBezAdresy() {
        Tv.zdroj = { s -> if (s.id == "CH_4") throw UnknownHostException("tajne.priklad.test") else throw SSLHandshakeException("tajne.priklad.test: Trust anchor not found") }
        val a = otevri()
        cekej("bez internetu: ${text(a)}") { text(a).contains("Nejde: projektor je bez internetu nebo server neodpovídá") }
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("certifikát: ${text(a)}") { text(a).contains("Nejde: projektor nevěří certifikátu serveru") }
        // Zdroj odpoví, ale přehrávač vysílání neotevře.
        Tv.zdroj = { Tv.Vysilani("file:///neni/tajne-vysilani.mp4", chranene = false, hls = false) }
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("chyba přehrávače: ${text(a)}") { text(a).contains("Nejde: přehrávač hlásí") }
        val t = text(a)
        assertNull(na { a.p }); assertFalse("žádná adresa na obrazovce: $t", t.contains("tajne") || t.contains("priklad") || t.contains("file:"))
        assertTrue("obě stanice mají výsledek: $t", t.contains("ČT sport:  nejde") && t.contains("ČT2:  nejde"))
    }

    /** Tlačítko Domů a jiná aplikace: zvuk nesmí hrát dál. */
    @Test fun poOdchoduNehrajeAPoNavratuZase() {
        val a = otevri()
        cekej("hraje") { hraje(a) }
        na { i.callActivityOnStop(a) }
        assertNull(na { a.p })
        SystemClock.sleep(800)
        assertNull("opožděně se nic nepustí", na { a.p })
        na { i.callActivityOnStart(a) }
        cekej("po návratu hraje") { hraje(a) }
    }
}
