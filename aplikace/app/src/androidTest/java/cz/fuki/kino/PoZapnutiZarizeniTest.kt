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
        zapnuti = 0; PoZapnuti.beh = { "beh$zapnuti" }
        Domu.spusteno = 0; Vpredu.obrazovka = null
        plocha = i.addMonitor(Plocha::class.java.name, null, true)
    }
    @After fun uklid() {
        i.removeMonitor(plocha)
        PoZapnuti.odStartu = { SystemClock.elapsedRealtime() }
        PoZapnuti.beh = PoZapnuti::znackaBehu
        Domu.spusteno = 0
        for (p in listOf("volby", "pozapnuti")) c.getSharedPreferences(p, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun start() { PoStartu().onReceive(c, Intent(Intent.ACTION_BOOT_COMPLETED)); i.waitForIdleSync(); SystemClock.sleep(300) }
    /** Další zapnutí: Android běží znovu, takže má jinou značku běhu. */
    @Volatile private var zapnuti = 0
    private fun dalsiZapnuti() { zapnuti++ }
    /** Plocha se rozběhla a potvrdila pokus, kterým byla otevřena. */
    private fun potvrd() = PoZapnuti.povedloSe(c, pamet().getLong("cislo", 0))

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
        potvrd()
        dalsiZapnuti()
        assertTrue("při dalším zapnutí zase, tentokrát přes službu Domů", PoZapnuti.poStartu(c))
        start()
        assertEquals("a zpráva o startu už podruhé neotevírá", 2, plocha.hits)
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
        repeat(5) { start(); potvrd(); dalsiZapnuti() }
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
        assertEquals("jen to jedno delší", 1, plocha.hits)
    }

    @Test fun dvaRestartyKratcePoSobeJsouDvaStarty() {
        PoZapnuti.nastav(c, true)
        start(); potvrd()
        // Restart po třech minutách: hodiny ukazují skoro totéž, značka běhu je jiná.
        dalsiZapnuti(); pamet().edit().putLong("start", pamet().getLong("start", 0) - 3 * 60_000).commit()
        start()
        assertEquals(2, plocha.hits)
    }

    @Test fun posunHodinNovyStartNevyrobi() {
        PoZapnuti.nastav(c, true)
        start(); potvrd()
        // Hodiny se během téhož běhu srovnaly o čtvrt hodiny. Druhá zpráva dorazí o minutu později.
        pamet().edit().putLong("start", pamet().getLong("start", 0) - 15 * 60_000).commit()
        PoZapnuti.odStartu = { 120_000 }
        start()
        assertFalse(PoZapnuti.poStartu(c))
        assertEquals("pořád jedno zapnutí, jedno otevření", 1, plocha.hits)
    }

    /** Tma 40 s, probuzení otevře plochu. Hned nato dorazí Projectivy a opožděná zpráva o startu. */
    @Test fun soubezneSignalySdilejiJedenPokus() {
        PoZapnuti.nastav(c, true)
        assertTrue(PoZapnuti.poProbuzeni(c, 40_000))
        PoZapnuti.odStartu = { 63_000 }
        assertFalse("služba Domů u Projectivy", PoZapnuti.poStartu(c))
        start()
        assertFalse("druhé rozsvícení", PoZapnuti.poProbuzeni(c, 40_000))
        i.waitForIdleSync()
        assertEquals("jedno otevření", 1, plocha.hits); assertEquals("a žádný nezdar navíc", 0, pamet().getInt("nezdaru", -1)); assertTrue(Volby(c).poZapnuti)
        // O půl minuty později je to už nový pokus. Ten první nikdo nepotvrdil, takže se počítá jako nezdar.
        PoZapnuti.odStartu = { 100_000 }
        assertTrue(PoZapnuti.poProbuzeni(c, 40_000)); assertEquals(1, pamet().getInt("nezdaru", -1))
    }

    /** Probuzení v 60. vteřině, plocha se potvrdí, člověk si pustí film a teprve pak dorazí první zpráva o startu téhož běhu. */
    @Test fun opozdenaZpravaOStartuNeprekryjeFilm() {
        PoZapnuti.nastav(c, true)
        assertTrue(PoZapnuti.poProbuzeni(c, 40_000))
        PoZapnuti.odStartu = { 65_000 }
        potvrd()
        assertFalse("druhé rozsvícení hned po potvrzení je pořád totéž zapnutí", PoZapnuti.poProbuzeni(c, 40_000))
        PoZapnuti.odStartu = { 68_000 }
        Domu.spusteno = SystemClock.uptimeMillis()
        PoZapnuti.odStartu = { 70_000 }
        start()
        assertFalse("ani přes službu Domů", PoZapnuti.poStartu(c))
        assertEquals("jediné otevření", 1, plocha.hits); assertFalse("a žádný nový čekající pokus", pamet().getBoolean("ceka", true))
        // I kdyby si nic nepustil: tohle zapnutí už svou plochu dostalo, i dlouho po společných 20 vteřinách.
        Domu.spusteno = 0; PoZapnuti.odStartu = { 120_000 }
        start()
        assertEquals(1, plocha.hits)
    }

    /** Projektor, který značku běhu nevydá. Včera se plocha otevřela v 60. vteřině, dnes přijde zpráva v 65. */
    @Test fun bezZnackyBehuSeDalsiDenOtevreZnovu() {
        PoZapnuti.beh = { null }
        fun vcera(vararg co: String) = pamet().edit().apply { for (k in co) putLong(k, pamet().getLong(k, 0) - 24 * 3_600_000L) }.commit()
        PoZapnuti.nastav(c, true)
        start(); potvrd()
        assertEquals(1, plocha.hits)
        vcera("start")
        PoZapnuti.odStartu = { 65_000 }
        start()
        assertEquals("nový den, nové otevření, i když od startu uběhlo skoro stejně", 2, plocha.hits)
        start(); assertFalse(PoZapnuti.poStartu(c))
        assertEquals("opakovaná zpráva už nic", 2, plocha.hits)
        // Totéž, když zpráva o startu nepřijde vůbec a plátno se jen rozsvítí.
        potvrd(); vcera("start", "pokusStart")
        PoZapnuti.odStartu = { 70_000 }
        assertTrue(PoZapnuti.poProbuzeni(c, 40_000)); assertFalse("a hned podruhé ne", PoZapnuti.poProbuzeni(c, 40_000))
        i.waitForIdleSync(); assertEquals(3, plocha.hits)
        // Nezdary se počítají dál: tohle otevření nikdo nepotvrdil, další den je to druhý pokus za sebou a třetí už ne.
        vcera("start", "pokusStart"); start(); assertEquals(4, plocha.hits); assertEquals(1, pamet().getInt("nezdaru", -1))
        vcera("start", "pokusStart"); start(); assertEquals(4, plocha.hits); assertTrue(PoZapnuti.vypnulaPojistka(c))
    }

    /** Zpráva o startu přijde poprvé až ve chvíli, kdy si člověk z plochy něco pustil. */
    @Test fun pozdniStartRespektujePustenouAplikaci() {
        PoZapnuti.nastav(c, true)
        Domu.spusteno = SystemClock.uptimeMillis()
        start()
        assertEquals(0, plocha.hits); assertFalse("nepočítá se to jako pokus", pamet().getBoolean("ceka", false))
        Domu.spusteno = 0
        start()
        assertEquals("start je tím vyřízený, plocha se nevnutí ani potom", 0, plocha.hits)
    }

    @Test fun probuzeniNeprekryjeCoSiClovekPustilZPlochy() {
        PoZapnuti.nastav(c, true)
        Domu.spusteno = SystemClock.uptimeMillis()
        assertFalse(PoZapnuti.poProbuzeni(c, 60_000))
        i.waitForIdleSync()
        assertEquals(0, plocha.hits); assertFalse("a nepočítá se to ani jako pokus", pamet().getBoolean("ceka", false))
        Domu.spusteno = 0
        assertTrue("z plochy nebo z Projectivy se otevře", PoZapnuti.poProbuzeni(c, 60_000))
    }

    /** Kino jako hlavní plocha naběhne dřív, než zpráva o startu dorazí. Podruhé se přes sebe neotevře. */
    @Test fun kdyzUzKinoBeziPoStartuSeNeotevira() {
        try {
            HlavniPlocha.nastav(c, true)
            Vpredu.obrazovka = Plocha::class.java
            start()
            assertEquals(0, plocha.hits); assertFalse("a nepočítá se to jako pokus", pamet().getBoolean("ceka", false))
            // Kdyby po dalším zapnutí vyhrála jiná plocha, záloha Kino otevře.
            Vpredu.obrazovka = null; dalsiZapnuti(); start()
            assertEquals(1, plocha.hits)
        } finally { Vpredu.obrazovka = null; HlavniPlocha.nastav(c, false) }
    }

    /** Zapnutí hlavní plochy si vezme i zálohu po startu a Domů, nouzový návrat vypne všechno. */
    @Test fun hlavniPlochaSeZapneIVypne() {
        try {
            assertFalse("výchozí je vypnuto", HlavniPlocha.zapnuta(c)); assertTrue(HlavniPlocha.kandidati(c).none { it.balicek == c.packageName })
            val puvodni = HlavniPlocha.stav(c); assertEquals("jediná plocha emulátoru", HlavniPlocha.Kdo.JINA, puvodni.kdo)
            Volby(c).domu = false
            HlavniPlocha.nastav(c, true)
            assertTrue(HlavniPlocha.zapnuta(c)); assertTrue(Volby(c).domu); assertTrue(Volby(c).poZapnuti)
            val my = HlavniPlocha.kandidati(c).single { it.balicek == c.packageName }
            assertEquals("cz.fuki.kino.Hlavni", my.trida); assertEquals(Plocha::class.java.name, my.cil); assertEquals(0, my.prednost)
            assertEquals("dvě plochy se stejnou předností", HlavniPlocha.Kdo.ZEPTA_SE, HlavniPlocha.stav(c).kdo)
            assertEquals("dokud Android nerozhodl, otevírá se Kino jmenovitě", Plocha::class.java.name, HlavniPlocha.otevrit(c).component?.className)
            assertTrue(HlavniPlocha.hlaseni(c).toString(), HlavniPlocha.hlaseni(c).any { it == "cz.fuki.kino/Hlavni přednost 0" })
            Kino.nouze(c)
            assertFalse(HlavniPlocha.zapnuta(c)); assertFalse(Volby(c).domu); assertEquals(puvodni.jmeno, HlavniPlocha.stav(c).jmeno)
        } finally { HlavniPlocha.nastav(c, false) }
    }

    /** Podle téhle značky se pozná restart. Emulátor Androidu 6 ji vydá; jestli i projektor, ukáže až projektor. */
    @Test fun znackaBehuSeNaAndroidu6Precte() {
        val z = PoZapnuti.znackaBehu()
        assertNotNull(z); assertEquals("během jednoho běhu se nemění", z, PoZapnuti.znackaBehu())
    }

    @Test fun nouzovyNavratVypneDomuIOtevirani() {
        PoZapnuti.nastav(c, true); Volby(c).domu = true
        Kino.nouze(c)
        assertFalse(Volby(c).domu); assertFalse(Volby(c).poZapnuti)
        dalsiZapnuti(); start()
        assertEquals(0, plocha.hits)
    }
}
