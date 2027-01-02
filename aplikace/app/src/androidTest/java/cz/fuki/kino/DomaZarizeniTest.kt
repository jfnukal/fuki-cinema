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
        for (p in listOf("volby", "znamky")) c.getSharedPreferences(p, Context.MODE_PRIVATE).edit().clear().commit()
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
        // Kdo to viděl tady, tomu už značky u hodin na ploše nesvítí.
        val videl = c.getSharedPreferences("znamky", Context.MODE_PRIVATE)
        assertEquals(setOf("Chleba", "Mléko"), videl.getStringSet("nakup", null)); assertEquals(14, videl.getInt("zbyva", 0)); assertEquals(plna.vzkazy[0].kdy, videl.getLong("vzkaz", 0))
        // „včera“ nebo den v týdnu, podle toho, v kolik zkouška běží.
        assertEquals("Na řadě je\nTáta\n\nNaposledy Máma, " + Doma.kdy(plna.mylKdy, System.currentTimeMillis()), sloupec(a, 2))
    }

    /** Vzhled vypnutý v nastavení: obrazovka vypadá a mluví jako dřív. */
    @Test fun puvodniVzhled() {
        Volby(c).promitani = false
        val a = otevri()
        cekej("načte se: ${stav(a)}") { stav(a).startsWith("načteno v ") }
        assertEquals("Vynést koše\nMáma, před 5 min\n\nZalít kytky", sloupec(a, 0)); assertEquals("Chleba\nMléko\na 12 dalších", sloupec(a, 1))
        assertTrue(sloupec(a, 2).startsWith("Na řadě je Táta\n\nNaposledy Máma"))
    }

    /** Snímek pro člověka a k tomu: dlouhé jméno u myčky zůstane na jednom řádku a listovat jde, jen když je čím. */
    @Test fun novyVzhled() {
        val t = System.currentTimeMillis()
        odpoved = Doma.Stav(listOf(Doma.Vzkaz("Máma", "Vyzvednout balík na poště, zavírají v šest", t - 25 * 60_000), Doma.Vzkaz("Ema", "Můžu dneska vybrat film já?", t - 3 * 3_600_000), Doma.Vzkaz("Táta", "Zalít kytky na schodech", t - 27 * 3_600_000)),
            7, listOf("Chleba", "Mléko", "Jablka", "Máslo", "Prášek do myčky"), "Maximiliána", "Táta", t - 26 * 3_600_000)
        Styl.video = "Kinosal"
        val a = otevri()
        cekej("načte se: ${stav(a)}") { stav(a).startsWith("načteno v ") }
        i.waitForIdleSync()
        // Čas se zalomil podle kratšího data a poslední číslice nebyla vidět.
        fun hodiny(w: android.view.View): HodinyVRohu? = w as? HodinyVRohu ?: (w as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { hodiny(g.getChildAt(it)) } }
        na { hodiny(a.window.decorView)!!.cas.run { assertEquals("čas je celý na jednom řádku", 1, lineCount); assertTrue("$text", layout.getLineWidth(0) <= width) } }
        na { a.sloupce[2].layout.let { l -> assertEquals("jméno na jednom řádku", "Maximiliána", l.text.subSequence(l.getLineStart(1), l.getLineEnd(1)).toString().trim()) } }
        assertFalse("krátké vzkazy není čím listovat", na { a.posuvy[0].isFocusable })
        SystemClock.sleep(1_000)
        val s = java.io.File(c.filesDir, "snimky").apply { mkdirs() }
        i.uiAutomation.takeScreenshot()?.let { b -> java.io.File(s, "91-doma.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) } }
        odpoved = Doma.Stav(List(5) { Doma.Vzkaz("Ema", "Dlouhý vzkaz, který se na kartu nevejde celý, protože je v něm opravdu hodně slov a pokračuje ještě dál $it", t) }, 0, emptyList(), "", "", 0)
        na { a.nacti() }
        cekej("dlouhé vzkazy dostanou ovladač") { na { a.posuvy[0].isFocused } }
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
        assertTrue("co bylo vidět, zůstalo", sloupec(a, 1).startsWith("Chleba")); assertTrue(sloupec(a, 2).startsWith("Na řadě je\nTáta"))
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

    /** Panel odpovídá pomalu. Člověk si mezitím Doma sám přidá a zase odebere: po odpovědi se lístek vrátit nesmí. */
    @Test fun listekSeNevratiKdyzHoClovekMezitimOdebral() {
        val volby = Volby(c)
        val ptaSe = java.util.concurrent.CountDownLatch(1); val pust = java.util.concurrent.CountDownLatch(1)
        Doma.zdroj = { ptaSe.countDown(); pust.await(); plna }
        val nabidka = Thread { Doma.nabidni(c) }.apply { start() }
        assertTrue(ptaSe.await(10, java.util.concurrent.TimeUnit.SECONDS))
        // Totéž, co dělá nastavení ovladačem.
        synchronized(Volby.LISTKY) { volby.domaZna = true; volby.listky = Spousteni.listky(c) + Doma.LISTEK }
        val bez = Spousteni.listky(c).filter { it.druh != "doma" }.reversed()
        synchronized(Volby.LISTKY) { volby.listky = bez }
        pust.countDown(); nabidka.join(10_000)
        assertEquals("lístek se nevrátil a pořadí, které si člověk mezitím udělal, zůstalo", bez, Spousteni.listky(c))
    }

    @Test fun naPlnouPlochuSeListekNabidneAzSeUvolniMisto() {
        val volby = Volby(c)
        var dotazu = 0
        Doma.zdroj = { dotazu++; plna }
        volby.listky = (1..Listek.NEJVYS).map { Listek("app", "cz.priklad.a$it", "A$it") }
        Doma.nabidni(c)
        assertFalse("nevešel se, takže nabídka není vyřízená", volby.domaZna); assertEquals("a panelu se zbytečně neptá", 0, dotazu)
        assertEquals(Listek.NEJVYS, Spousteni.listky(c).size)
        volby.listky = Spousteni.listky(c).drop(1)
        Doma.nabidni(c)
        assertEquals(1, Spousteni.listky(c).count { it.druh == "doma" }); assertTrue(volby.domaZna)
    }

    /** Pět nejdelších vzkazů a dvanáct dlouhých položek se na plátno nevejde. Šipkami se dá dojít až na konec. */
    @Test fun dlouhyObsahSeDaDocistOvladacem() {
        odpoved = Doma.Stav((1..5).map { Doma.Vzkaz("Babička z Brna $it", "Vzkaz $it " + "dlouhé povídání ".repeat(13).take(190), System.currentTimeMillis() - it * 60_000) },
            30, (1..12).map { "Položka $it " + "s hodně dlouhým názvem ".repeat(3).take(48) }, "Táta", "Máma", 0)
        val a = otevri()
        cekej("načte se") { stav(a).startsWith("načteno v ") }
        cekej("první sloupec dostane výběr") { na { a.posuvy[0].isFocused } }
        for (n in 0..1) {
            val p = a.posuvy[n]
            assertTrue("sloupec $n se má nevejít, jinak zkouška nic nezkouší", na { p.getChildAt(0).height > p.height })
            cekej("sloupec $n má výběr") { na { p.isFocused } }
            var kroku = 0
            while (na { p.canScrollVertically(1) }) { assertTrue("sloupec $n nejde dočíst", kroku++ < 60); i.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_DOWN); SystemClock.sleep(450) }
            assertTrue(kroku > 0)
            assertTrue("poslední řádek sloupce $n je vidět", na { p.scrollY + p.height >= p.getChildAt(0).bottom })
            if (n == 0) { i.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_RIGHT); SystemClock.sleep(450) }
        }
        assertTrue("konec posledního vzkazu i poslední položka", sloupec(a, 0).contains("Vzkaz 5") && sloupec(a, 1).contains("Položka 12") && sloupec(a, 1).endsWith("a 18 dalších"))
        assertFalse("krátká myčka se nelistuje", na { a.posuvy[2].isFocusable })
        i.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_UP); SystemClock.sleep(450)
        assertTrue("a jde to i zpátky nahoru", na { a.posuvy[1].canScrollVertically(1) })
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
