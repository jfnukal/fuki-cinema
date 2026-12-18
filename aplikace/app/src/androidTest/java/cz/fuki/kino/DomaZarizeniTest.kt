package cz.fuki.kino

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
import java.io.IOException

/** Obrazovka Doma a její lístek na Androidu 6. Domácí panel nahrazuje zdroj ve zkoušce, na internet se nesahá. */
@RunWith(AndroidJUnit4::class)
class DomaZarizeniTest {
    private val i = InstrumentationRegistry.getInstrumentation()
    private val c: Context = i.targetContext
    private var otevrena: DomaObrazovka? = null
    @Volatile private var odpoved: Doma.Stav? = null

    private val plna = Doma.Stav(listOf(Doma.Vzkaz("Máma", "Vynést koše", System.currentTimeMillis() - 5 * 60_000), Doma.Vzkaz("", "Zalít kytky", 0)),
        14, listOf("Chleba", "Mléko"), "Táta", "Máma", System.currentTimeMillis() - 26 * 3_600_000)

    @Before fun cisto() {
        c.getSharedPreferences("volby", Context.MODE_PRIVATE).edit().clear().commit()
        odpoved = plna
        Doma.zdroj = { odpoved ?: throw IOException("https://tajne.priklad.test/domaProjektor nejde") }
    }
    @After fun uklid() {
        otevrena?.let { a -> i.runOnMainSync { a.finish() } }
        Doma.zdroj = null
        c.getSharedPreferences("volby", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun otevri() = (i.startActivitySync(Intent(c, DomaObrazovka::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as DomaObrazovka).also { otevrena = it; i.waitForIdleSync() }
    private fun <T> na(co: () -> T): T { var v: T? = null; i.runOnMainSync { v = co() }; @Suppress("UNCHECKED_CAST") return v as T }
    private fun cekej(co: String, kdy: () -> Boolean) { val k = SystemClock.uptimeMillis() + 15_000; while (!kdy()) { assertTrue(co, SystemClock.uptimeMillis() < k); SystemClock.sleep(100) } }
    private fun sloupec(a: DomaObrazovka, n: Int) = na { a.sloupce[n].text.toString() }
    private fun stav(a: DomaObrazovka) = na { a.stav.text.toString() }

    @Test fun ukazeVzkazyNakupAMycku() {
        val a = otevri()
        cekej("načte se: ${stav(a)}") { stav(a).startsWith("načteno v ") }
        assertEquals("Vynést koše\nMáma, před 5 min\n\nZalít kytky", sloupec(a, 0))
        assertEquals("Chleba\nMléko\na 12 dalších", sloupec(a, 1))
        // „včera“ nebo den v týdnu, podle toho, v kolik zkouška běží.
        assertEquals("Na řadě je Táta\n\nNaposledy Máma, " + Doma.kdy(plna.mylKdy, System.currentTimeMillis()), sloupec(a, 2))
    }

    @Test fun prazdnaNastenkaNeniChyba() {
        odpoved = Doma.Stav(emptyList(), 0, emptyList(), "", "", 0)
        val a = otevri()
        cekej("načte se") { stav(a).startsWith("načteno v ") }
        assertEquals(listOf("Žádný vzkaz", "Nic nechybí", "Nikdo není na řadě"), (0..2).map { sloupec(a, it) })
    }

    /** Výpadek se neukáže jako prázdná nástěnka a adresa panelu se na plátno nedostane. */
    @Test fun vypadekNechaStarsiStav() {
        odpoved = null
        val a = otevri()
        cekej("řekne, že panel neodpovídá: ${stav(a)}") { stav(a) == "Domácí panel teď neodpovídá. Zkouším to znovu." }
        assertEquals("", sloupec(a, 0))
        odpoved = plna
        na { a.nacti() }
        cekej("načte se") { stav(a).startsWith("načteno v ") }
        odpoved = null
        na { a.nacti() }
        cekej("přizná starší stav: ${stav(a)}") { stav(a) == "Panel teď neodpovídá, tohle je starší stav" }
        assertTrue("co bylo vidět, zůstalo", sloupec(a, 1).startsWith("Chleba")); assertTrue(sloupec(a, 2).startsWith("Na řadě je Táta"))
        assertFalse((0..2).joinToString { sloupec(a, it) }.plus(stav(a)).contains("priklad"))
    }

    @Test fun listekSeNabidneJednouAAzPanelOdpovi() {
        val volby = Volby(c)
        odpoved = null
        Doma.nabidni(c)
        assertFalse("panel neodpověděl, lístek se nepřidal a zkusí se to příště", volby.domaZna); assertTrue(Spousteni.listky(c).none { it.druh == "doma" })
        odpoved = plna
        Doma.nabidni(c)
        val l = Spousteni.listky(c)
        assertEquals("právě jeden lístek Doma", 1, l.count { it.druh == "doma" }); assertTrue(volby.domaZna)
        assertTrue("před Aplikace a Nastavení: ${l.map { it.jmeno }}", l.indexOfFirst { it.druh == "doma" } < l.indexOfFirst { it.druh == "vse" || it.druh == "nastaveni" })
        assertEquals("ostatní lístky zůstaly ve svém pořadí", Spousteni.vychozi(Spousteni.aplikace(c)), l.filter { it.druh != "doma" })
        Doma.nabidni(c)
        assertEquals(1, Spousteni.listky(c).count { it.druh == "doma" })
        // Kdo lístek odebere, tomu se nevrátí.
        volby.listky = Spousteni.listky(c).filter { it.druh != "doma" }
        Doma.nabidni(c)
        assertTrue(Spousteni.listky(c).none { it.druh == "doma" })
    }

    @Test fun listekOtevreObrazovkuDoma() {
        val hlidac = i.addMonitor(DomaObrazovka::class.java.name, null, true)
        try {
            assertNull(Spousteni.spust(c, Doma.LISTEK))
            assertEquals(1, hlidac.hits)
            assertEquals("lístek přežije uložení", listOf(Doma.LISTEK), Listek.seznam(org.json.JSONArray().put(Doma.LISTEK.json())))
        } finally { i.removeMonitor(hlidac) }
    }
}
