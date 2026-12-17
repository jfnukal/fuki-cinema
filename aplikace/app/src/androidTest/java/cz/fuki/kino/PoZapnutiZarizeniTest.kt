package cz.fuki.kino

import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Plocha Kino po zapnutí projektoru. Emulátor se kvůli zkoušce nerestartuje: zprávu o startu dostane příjemce přímo
 * a plochu místo otevření jen počítá hlídač. Jestli projektor zprávu o startu aplikaci opravdu pošle, ukáže až projektor.
 */
@RunWith(AndroidJUnit4::class)
class PoZapnutiZarizeniTest {
    private val i = InstrumentationRegistry.getInstrumentation()
    private val c: Context = i.targetContext
    private lateinit var plocha: Instrumentation.ActivityMonitor

    private fun pamet() = c.getSharedPreferences("pozapnuti", Context.MODE_PRIVATE)

    @Before fun cisto() {
        for (p in listOf("volby", "pozapnuti")) c.getSharedPreferences(p, Context.MODE_PRIVATE).edit().clear().commit()
        PoZapnuti.odStartu = { 60_000 }
        plocha = i.addMonitor(Plocha::class.java.name, null, true)
    }
    @After fun uklid() {
        i.removeMonitor(plocha)
        PoZapnuti.odStartu = { SystemClock.elapsedRealtime() }
        for (p in listOf("volby", "pozapnuti")) c.getSharedPreferences(p, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun start() { PoStartu().onReceive(c, Intent(Intent.ACTION_BOOT_COMPLETED)); i.waitForIdleSync(); SystemClock.sleep(300) }
    /** Další zapnutí: start, na který se reagovalo, je o hodinu starší. */
    private fun dalsiZapnuti() = pamet().edit().putLong("start", pamet().getLong("start", 0) - 3_600_000).commit()

    @Test fun vypnutoNicNeotevira() {
        assertFalse("výchozí je vypnuto", Volby(c).poZapnuti)
        start()
        assertEquals(0, plocha.hits); assertFalse(PoZapnuti.poProbuzeni(c, 600_000))
    }

    @Test fun poStartuOtevrePlochuJednou() {
        PoZapnuti.nastav(c, true)
        start()
        assertEquals("zpráva o startu otevřela plochu", 1, plocha.hits)
        start()
        assertFalse("služba Domů už na tentýž start nereaguje", PoZapnuti.poStartu(c))
        assertEquals(1, plocha.hits)
        PoZapnuti.povedloSe(c)
        dalsiZapnuti()
        assertTrue("při dalším zapnutí zase, tentokrát přes službu Domů", PoZapnuti.poStartu(c))
        start()
        assertEquals("a zpráva o startu už podruhé neotevírá", 1, plocha.hits)
    }

    @Test fun jinaZpravaNeboPozdePoStartuNeotevre() {
        PoZapnuti.nastav(c, true)
        PoStartu().onReceive(c, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        PoZapnuti.odStartu = { 6 * 60_000 }
        start()
        assertEquals(0, plocha.hits)
    }

    @Test fun kdyzSePlochaDvakratNerozbehneVolbaSeVypne() {
        PoZapnuti.nastav(c, true)
        start(); dalsiZapnuti()
        start(); dalsiZapnuti()
        assertEquals("dvakrát se to zkusilo", 2, plocha.hits); assertTrue(Volby(c).poZapnuti)
        start()
        assertEquals("potřetí už ne", 2, plocha.hits)
        assertFalse(Volby(c).poZapnuti); assertTrue(PoZapnuti.vypnulaPojistka(c))
        assertFalse("ani po probuzení", PoZapnuti.poProbuzeni(c, 600_000))
        PoZapnuti.nastav(c, true)
        assertFalse("ruční zapnutí pojistku smaže", PoZapnuti.vypnulaPojistka(c))
        dalsiZapnuti(); start()
        assertEquals(3, plocha.hits)
    }

    @Test fun potvrzenaPlochaPojistkuNespusti() {
        PoZapnuti.nastav(c, true)
        repeat(5) { start(); PoZapnuti.povedloSe(c); dalsiZapnuti() }
        assertEquals(5, plocha.hits); assertTrue(Volby(c).poZapnuti); assertFalse(PoZapnuti.vypnulaPojistka(c))
    }

    @Test fun probuzeniJenPoDelsiTme() {
        PoZapnuti.nastav(c, true)
        assertFalse("krátké zhasnutí není zapnutí", PoZapnuti.poProbuzeni(c, 5_000))
        assertTrue(PoZapnuti.poProbuzeni(c, 60_000))
        // Skutečný příjemce: zhasnutí a hned rozsvícení plochu neotevře.
        val s = PoZapnuti.Spanek()
        i.runOnMainSync { s.onReceive(c, Intent(Intent.ACTION_SCREEN_OFF)); s.onReceive(c, Intent(Intent.ACTION_SCREEN_ON)) }
        SystemClock.sleep(2_200)
        assertEquals(0, plocha.hits)
    }

    @Test fun nouzovyNavratVypneDomuIOtevirani() {
        PoZapnuti.nastav(c, true); Volby(c).domu = true
        Kino.nouze(c)
        assertFalse(Volby(c).domu); assertFalse(Volby(c).poZapnuti)
        dalsiZapnuti(); start()
        assertEquals(0, plocha.hits)
    }
}
