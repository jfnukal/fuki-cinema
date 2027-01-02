package cz.fuki.kino

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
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

/**
 * Lístek TV na Androidu 6. Místo vysílání ČT hraje krátké video vyrobené v zařízení, na internet se nesahá.
 * Jestli projektor přehraje skutečné vysílání, tahle zkouška neříká.
 */
@RunWith(AndroidJUnit4::class)
class TvObrazovkaTest {
    private val i = InstrumentationRegistry.getInstrumentation()
    private val c: Context = i.targetContext
    private val klip = File(c.cacheDir, "zkouska-tv-30.mp4")
    private val ptali = Collections.synchronizedList(ArrayList<String>())
    private var otevrena: TvObrazovka? = null
    @Volatile private var odpoved: (Tv.Stanice) -> Tv.Vysilani = { hrat() }

    private val OK = KeyEvent.KEYCODE_DPAD_CENTER
    private val DOLU = KeyEvent.KEYCODE_DPAD_DOWN
    private val NAHORU = KeyEvent.KEYCODE_DPAD_UP
    private val ZPET = KeyEvent.KEYCODE_BACK
    private val NAPOVED = "OK stanice      ▲ ▼ přepnout"
    /** Stanice za prvními dvěma, jak jdou v seznamu po sobě. */
    private val DALSI = "|ČT1|ČT24|ČT :D|ČT art"

    private fun hrat() = Tv.Vysilani(Uri.fromFile(klip).toString(), chranene = false, hls = false)
    private fun cisto() = c.getSharedPreferences("volby", Context.MODE_PRIVATE).edit().clear().commit()

    @Before fun priprav() {
        cisto()
        // Prima na porovnání má vlastní zkoušku. Ostatní zkoušejí seznam stanic ČT.
        Volby(c).tvPrima = false
        // Chráněná cesta má taky vlastní zkoušky. Ostatní hrají obyčejné vysílání jako dřív.
        Volby(c).tvChranene = false
        if (!klip.exists()) Klip.vyrob(klip, 30)
        odpoved = { hrat() }
        Tv.zdroj = { s -> ptali += s.id; odpoved(s) }
        TvObrazovka.panelMs = 1_500; TvObrazovka.odkladMs = 300; TvObrazovka.opravaMs = 60_000
        // Program se ve zkouškách ptá a překresluje často, ať se nečeká minutu.
        TvObrazovka.programMs = 300; TvObrazovka.tikMs = 150; TvObrazovka.programPlatiMs = 5 * 60_000
        Domu.spusteno = 0
    }
    @After fun uklid() {
        otevrena?.let { a -> i.runOnMainSync { a.finish() } }
        Tv.zdroj = null; Tv.zdrojChraneny = null; Tv.zdrojProgramu = null; Zaznamy.zdroj = null; Zaznamy.nyni = null; Zaznamy.zdrojDne = null; TvObrazovka.hlas = null; Tv.hledacPrimy = null
        TvObrazovka.panelMs = 3_500; TvObrazovka.posunMs = 500; TvObrazovka.odkladMs = 300; TvObrazovka.opravaMs = 60_000
        TvObrazovka.programMs = 60_000; TvObrazovka.tikMs = 10_000; TvObrazovka.programPlatiMs = 5 * 60_000
        Domu.spusteno = 0
        cisto()
    }

    private fun otevri() = (i.startActivitySync(Intent(c, TvObrazovka::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as TvObrazovka).also { otevrena = it; i.waitForIdleSync() }
    private fun <T> na(co: () -> T): T { var v: T? = null; i.runOnMainSync { v = co() }; @Suppress("UNCHECKED_CAST") return v as T }
    private fun cekej(co: String, kdy: () -> Boolean) { val k = SystemClock.uptimeMillis() + 20_000; while (!kdy()) { assertTrue(co, SystemClock.uptimeMillis() < k); SystemClock.sleep(100) } }
    private fun klavesa(k: Int) { i.sendKeyDownUpSync(k); SystemClock.sleep(400) }
    private fun hraje(a: TvObrazovka, kolikata: Int) = na { a.p?.isPlaying == true && a.kolikata == kolikata }
    private fun hraje(a: TvObrazovka, id: String) = na { a.p?.isPlaying == true && a.ladi == id }
    private fun dolu(n: Int) = repeat(n) { klavesa(DOLU) }
    private fun panel(a: TvObrazovka) = na { a.naPanelu }
    private fun seznam(a: TvObrazovka) = na { a.vSeznamu }
    private fun karta(a: TvObrazovka) = na { a.naKarte }

    @Test fun pustiRovnouPosledniStaniciASipkyPrepinaji() {
        val a = otevri()
        cekej("první je ČT sport a hraje: ${panel(a)}") { hraje(a, 0) }
        cekej("dole je jméno stanice: ${panel(a)}") { panel(a) == "ČT sport|$NAPOVED" }
        assertEquals("", seznam(a)); assertEquals("", karta(a))
        cekej("a samo zmizí, na plátně nic nezůstane") { panel(a) == "" }
        assertEquals("CH_4", Volby(c).tvStanice); assertEquals(listOf("CH_4"), ptali.toList())
        val prvni = na { a.p }
        klavesa(DOLU)
        assertTrue("hned je vidět, kam se ladí: ${panel(a)}", panel(a).startsWith("ČT2|"))
        cekej("ČT2 hraje") { hraje(a, 1) }
        assertNotSame(prvni, na { a.p }); assertEquals("hraje jen jeden", 1, na { a.vzniklo - a.uvolneno })
        cekej("zapamatuje se") { Volby(c).tvStanice == "CH_2" }
        klavesa(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("doleva jen připomene, co hraje", "ČT2|$NAPOVED", panel(a)); assertTrue(hraje(a, 1))
        klavesa(ZPET)
        cekej("Zpět zavře") { a.isDestroyed }
        assertNull("a nic nehraje", na { a.p }); assertEquals(na { a.vzniklo }, na { a.uvolneno })

        // Příště se pustí rovnou ČT2, na ČT sport se nikdo neptá.
        ptali.clear()
        val b = otevri()
        cekej("naposledy sledovaná") { hraje(b, 1) }
        assertEquals(listOf("CH_2"), ptali.toList())
        klavesa(NAHORU)
        cekej("nahoru je zase ČT sport") { hraje(b, 0) }
    }

    @Test fun seznamStanicPresObraz() {
        val a = otevri()
        cekej("hraje") { hraje(a, 0) }
        val prehravac = na { a.p }
        klavesa(OK)
        assertEquals("▶ ČT sport (právě hraje)|ČT2$DALSI", seznam(a)); assertEquals("pruh dole se přes seznam nekreslí", "", panel(a))
        assertTrue("vysílání pod seznamem běží dál", hraje(a, 0)); assertSame(prehravac, na { a.p })
        klavesa(DOLU)
        assertEquals("ČT sport (právě hraje)|▶ ČT2$DALSI", seznam(a)); assertTrue("výběr v seznamu ještě nic nepřepíná", hraje(a, 0))
        klavesa(OK)
        assertEquals("OK přepne a seznam schová", "", seznam(a))
        cekej("ČT2 hraje") { hraje(a, 1) }
        klavesa(OK)
        assertEquals("ČT sport|▶ ČT2 (právě hraje)$DALSI", seznam(a))
        val druhy = na { a.p }
        val dotazu = ptali.size
        klavesa(OK)
        assertEquals("", seznam(a)); assertSame("OK na hrající stanici vysílání nepřeruší", druhy, na { a.p }); assertEquals(dotazu, ptali.size); assertTrue(hraje(a, 1))
        klavesa(OK); klavesa(NAHORU)
        assertEquals("▶ ČT sport|ČT2 (právě hraje)$DALSI", seznam(a))
        // V seznamu se jde dokola: nad první stanicí je poslední.
        klavesa(NAHORU)
        assertEquals("ČT sport|ČT2 (právě hraje)|ČT1|ČT24|ČT :D|▶ ČT art", seznam(a))
        klavesa(OK)
        cekej("ČT art hraje") { hraje(a, "CH_6") }
        assertEquals("CH_6", ptali.last())
        cekej("a pamatuje se jako každá jiná") { Volby(c).tvStanice == "CH_6" }
        klavesa(DOLU)
        cekej("šipka dolů z poslední jde zase na první") { hraje(a, 0) }
        klavesa(DOLU)
        cekej("ČT2") { hraje(a, 1) }
        klavesa(OK)
        klavesa(ZPET)
        assertEquals("Zpět schová jen seznam", "", seznam(a)); assertFalse(a.isFinishing); assertTrue(hraje(a, 1))
        klavesa(ZPET)
        cekej("druhé Zpět vrátí na plochu") { a.isDestroyed }
    }

    @Test fun kdyzToNejdeReknePrcABezAdresy() {
        odpoved = { throw UnknownHostException("https://tajne.priklad.test/vysilani?token=abc") }
        val a = otevri()
        cekej("karta s důvodem: ${karta(a)}") { karta(a) == "ČT sport|Projektor je bez internetu nebo server neodpovídá|▶ Zkusit znovu" }
        assertEquals("", panel(a)); assertNull(na { a.p })
        assertEquals("stanice, která nikdy nehrála, se nepamatuje", "", Volby(c).tvStanice)
        // Zkusit znovu, když už to jde.
        odpoved = { hrat() }
        klavesa(OK)
        cekej("hraje") { hraje(a, 0) }
        assertEquals("", karta(a))

        // Druhá možnost vede do seznamu a z něj na jinou stanici.
        odpoved = { s -> if (s.id == "CH_4") throw Tv.NejdeException("ČT tenhle přenos na tomhle připojení nepouští") else hrat() }
        klavesa(DOLU); klavesa(NAHORU)
        cekej("ČT sport nejde: ${karta(a)}") { karta(a) == "ČT sport|ČT tenhle přenos na tomhle připojení nepouští|▶ Zkusit znovu" }
        klavesa(DOLU)
        assertEquals("ČT sport|ČT tenhle přenos na tomhle připojení nepouští|▶ Jiná stanice", karta(a))
        klavesa(OK)
        assertEquals("▶ ČT sport (nejde naladit)|ČT2$DALSI", seznam(a)); assertEquals("karta se přes seznam nekreslí", "", karta(a))
        klavesa(DOLU); klavesa(OK)
        cekej("ČT2 hraje") { hraje(a, 1) }

        // Chráněný přenos se bez ochrany nepouští a řekne se to. Tady je ochrana v nastavení vypnutá.
        odpoved = { Tv.Vysilani(Uri.fromFile(klip).toString(), chranene = true, hls = false) }
        klavesa(NAHORU)
        cekej("chráněný: ${karta(a)}") { karta(a).startsWith("ČT sport|ČT tenhle přenos pouští jen chráněně a chráněné pořady ČT jsou v nastavení vypnuté") }
        assertNull("nic nehraje", na { a.p })
        klavesa(ZPET)
        cekej("Zpět z karty vrátí na plochu") { a.isDestroyed }
    }

    /** Fuki 18. 12.: po spuštění byl obraz dlouho v nejhorší kvalitě. Přehrávač teď začíná s odhadem, na který stačí 1080p. */
    @Test fun zacinaNejlepsiKvalitou() {
        val m = Tv.meric(c)
        assertEquals(Tv.ODHAD_RYCHLOSTI, m.bitrateEstimate)
        // Vysílání ČT má v plné kvalitě asi 6,5 Mb/s a přehrávač si bere stopu do 70 % odhadu.
        assertTrue(Tv.ODHAD_RYCHLOSTI * 0.7 > 6_500_000 * 1.5)
        val a = otevri()
        cekej("s vlastním měřičem přehrávač hraje") { hraje(a, 0) }
    }

    /** Přehrávač spadne: jednou se zeptá ČT znovu sám, podruhé hned po sobě už ne. */
    @Test fun poPaduPrehravaceSeJednouZkusiSamo() {
        odpoved = { Tv.Vysilani(Uri.fromFile(File(c.cacheDir, "tohle-neexistuje.mp4")).toString(), chranene = false, hls = false) }
        val a = otevri()
        cekej("po dvou pokusech karta: ${karta(a)}") { karta(a).startsWith("ČT sport|Přehrávač hlásí") }
        assertEquals("původní dotaz a jeden samočinný", listOf("CH_4", "CH_4"), ptali.toList())
        assertFalse("adresa ani jméno souboru na plátně nejsou: ${karta(a)}", karta(a).contains("file:") || karta(a).contains("neexistuje"))
        assertNull(na { a.p }); assertEquals(na { a.vzniklo }, na { a.uvolneno })
        SystemClock.sleep(1_500)
        assertEquals("a dál už se samo netočí", 2, ptali.size)
        odpoved = { hrat() }
        klavesa(OK)
        cekej("ručně to jde") { hraje(a, 0) }

        // Po delší době se smí zkusit znovu samo: vysílání se zadrhlo, nová adresa ho spraví.
        TvObrazovka.opravaMs = 0
        ptali.clear()
        na { a.p!!.stop(); a.p!!.setMediaItem(androidx.media3.common.MediaItem.fromUri(Uri.fromFile(File(c.cacheDir, "tohle-neexistuje.mp4")))); a.p!!.prepare() }
        cekej("samo naladí znovu") { ptali.size == 1 && hraje(a, 0) }
        assertEquals("", karta(a)); assertEquals(1, na { a.vzniklo - a.uvolneno })
    }

    /** Držení šipky: ČT se zeptá jen na stanici, na které se zastaví, a hraje jediný přehrávač. */
    @Test fun rychlePrepinaniNevyrobiDvaPrehravace() {
        val a = otevri()
        cekej("hraje") { hraje(a, 0) }
        ptali.clear()
        // Delší odklad, ať zkouška nestojí na rychlosti emulátoru.
        TvObrazovka.odkladMs = 1_500
        for (k in listOf(DOLU, NAHORU, DOLU, NAHORU, DOLU)) i.sendKeyDownUpSync(k)
        cekej("skončí na ČT2") { hraje(a, 1) }
        SystemClock.sleep(1_200)
        assertEquals("zeptalo se jen na poslední volbu", listOf("CH_2"), ptali.toList())
        assertEquals(1, na { a.vzniklo - a.uvolneno }); assertEquals(0, Tv.aktivnich.get())
    }

    /** Dotaz na ČT2 už běží, člověk se mezitím vrátí na ČT sport a ČT2 odpoví pozdě chybou. Platí poslední volba. */
    @Test fun opozdenaOdpovedJineStaniceNicNeprepise() {
        val pustit = java.util.concurrent.CountDownLatch(1)
        odpoved = { s ->
            if (s.id == "CH_2") {
                // Dotaz, který se nenechá zrušit: odpoví, až když ho zkouška pustí.
                while (true) try { pustit.await(); break } catch (e: InterruptedException) { /* čeká dál */ }
                throw Tv.NejdeException("ČT tenhle přenos na tomhle připojení nepouští")
            } else hrat()
        }
        val a = otevri()
        cekej("ČT sport hraje") { hraje(a, 0) }
        ptali.clear()
        klavesa(DOLU)
        cekej("dotaz na ČT2 běží") { ptali.toList() == listOf("CH_2") }
        klavesa(NAHORU)
        SystemClock.sleep(600)
        assertEquals("dokud starý dotaz neskončí, druhý se neptá", listOf("CH_2"), ptali.toList()); assertEquals(1, Tv.aktivnich.get())
        pustit.countDown()
        cekej("hraje ČT sport: ${panel(a)} ${karta(a)}") { hraje(a, 0) }
        SystemClock.sleep(600)
        assertEquals("chyba ČT2 se nikde neukázala", "", karta(a)); assertEquals(listOf("CH_2", "CH_4"), ptali.toList())
        assertEquals(1, na { a.vzniklo - a.uvolneno }); assertEquals("CH_4", Volby(c).tvStanice)
    }

    /** Přidržené OK je jeden stisk: seznam otevře, ale nic v něm nepotvrdí ani nezopakuje. Šipky se opakují dál. */
    @Test fun pridrzeneOkNicNezopakuje() {
        odpoved = { s -> if (s.id == "CH_4") throw Tv.NejdeException("ČT tenhle přenos na tomhle připojení nepouští") else hrat() }
        val a = otevri()
        fun drz(k: Int) { for (n in 0..2) na { a.onKeyDown(k, KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, k, n)) } }
        cekej("karta: ${karta(a)}") { karta(a).endsWith("▶ Zkusit znovu") }
        klavesa(DOLU)
        val dotazu = ptali.size
        drz(OK)
        assertEquals("seznam zůstal otevřený na nefunkční stanici", "▶ ČT sport (nejde naladit)|ČT2$DALSI", seznam(a))
        SystemClock.sleep(600)
        assertEquals("a na ČT se nikdo znovu neptal", dotazu, ptali.size)
        drz(DOLU)
        assertEquals("šipka se při držení opakuje: tři kroky", "ČT sport (nejde naladit)|ČT2|ČT1|▶ ČT24|ČT :D|ČT art", seznam(a))
        klavesa(NAHORU); klavesa(NAHORU)
        klavesa(OK)
        cekej("ČT2 hraje") { hraje(a, 1) }
        val prehravac = na { a.p }
        drz(OK)
        assertEquals("při sledování totéž: otevře a nezavře", "ČT sport|▶ ČT2 (právě hraje)$DALSI", seznam(a)); assertSame(prehravac, na { a.p })
    }

    /** Tlačítko Domů: po odchodu nehraje zvuk a nic neběží, po návratu pokračuje stejná stanice. */
    @Test fun poOdchoduNehrajeAPoNavratuZase() {
        val a = otevri()
        cekej("hraje") { hraje(a, 0) }
        klavesa(DOLU)
        cekej("ČT2") { hraje(a, 1) }
        klavesa(OK)
        na { i.callActivityOnPause(a) }
        assertNull(na { a.p }); assertEquals(na { a.vzniklo }, na { a.uvolneno })
        SystemClock.sleep(800)
        assertEquals(0, Tv.aktivnich.get())
        na { i.callActivityOnResume(a) }
        cekej("po návratu hraje ČT2") { hraje(a, 1) }
        assertEquals("seznam po návratu nezůstal otevřený", "", seznam(a))
    }

    // ---- program ----

    private var ted = System.currentTimeMillis()
    private fun za(minut: Int) = ted + minut * 60_000L
    private fun v(minut: Int) = java.text.SimpleDateFormat("H:mm", java.util.Locale.ROOT).format(java.util.Date(za(minut)))
    private val SPORT = Tv.STANICE[0]
    private val CT2 = Tv.STANICE[1]
    private fun plus(id: String) = Tv.Stanice(id, "ČT sport Plus", true)
    private fun program(a: TvObrazovka) = na { a.programVSeznamu }
    /** ČT1, ČT24 a ČT :D vysílají, ČT art ne. Tak to přes den opravdu bývá. */
    private val OSTATNI = Tv.VSECHNY.filter { it.id in setOf("CH_1", "CH_24", "CH_5") }.map { Tv.Radek(it, Tv.Porad("Pořad ${it.jmeno}", 0, 0), null) }
    private val RADKY_OSTATNICH = " / ČT1 / Pořad ČT1 / \n / ČT24 / Pořad ČT24 / \n / ČT :D / Pořad ČT :D / \n / ČT art / Teď nevysílá / "

    @Test fun programVPruhuAPrenosyPlusVSeznamu() {
        TvObrazovka.panelMs = 6_000
        val bezny = listOf(
            Tv.Radek(SPORT, Tv.Porad("Lyžování", za(-30), za(30)), Tv.Porad("Studio ČT sport", za(30), za(60))),
            Tv.Radek(plus("CH_29"), Tv.Porad("Super G žen", za(-20), za(40)), null),
            Tv.Radek(CT2, Tv.Porad("Film", za(-10), za(50)), null),
            Tv.Radek(plus("CH_27"), Tv.Porad("Skikros", 0, 0), null)) + OSTATNI
        var vysila = bezny
        Tv.zdrojProgramu = { vysila }
        val a = otevri()
        cekej("ČT sport hraje") { hraje(a, 0) }
        cekej("v pruhu je pořad: ${panel(a)}") { panel(a) == "ČT sport|Lyžování  ·  do ${v(30)}" }
        assertEquals("Pak ${v(30)}  Studio ČT sport", na { a.potomNaPanelu })
        assertEquals("pořad je v půlce", 0.5f, na { a.prubehNaPanelu }, 0.05f)
        snimek("92-tv-pruh")
        klavesa(OK)
        // Velké jméno vedle seznamu patří stanici, na které stojí ovladač, a jede s ním.
        fun velke() = na { (0 until a.velke.childCount).map { a.velke.getChildAt(it) as TextView }.filter { it.visibility == View.VISIBLE }.joinToString("|") { it.text } }
        assertEquals("ČT sport|Lyžování  ·  do ${v(30)}|Pak ${v(30)}  Studio ČT sport", velke())
        klavesa(DOLU); assertEquals("ČT2|Film  ·  do ${v(50)}", velke()); snimek("93-tv-seznam"); klavesa(NAHORU)
        assertEquals("▶ ČT sport (právě hraje)|ČT2$DALSI|Super G žen|Skikros", seznam(a))
        assertEquals(" / ČT sport / Lyžování  ·  do ${v(30)} / Pak ${v(30)}  Studio ČT sport\n / ČT2 / Film  ·  do ${v(50)} / \n$RADKY_OSTATNICH\n" +
            "ČT sport Plus / Super G žen / do ${v(40)} / \nČT sport Plus / Skikros /  / ", program(a))

        // Přenos ČT sport Plus se naladí jako každá jiná stanice, jen se nepamatuje na příště.
        dolu(6); klavesa(OK)
        cekej("přenos hraje: ${panel(a)} ${karta(a)}") { hraje(a, "CH_29") }
        assertEquals("CH_29", ptali.last())
        cekej("v pruhu je přenos: ${panel(a)}") { panel(a) == "ČT sport Plus|Super G žen  ·  do ${v(40)}" }
        assertEquals("", na { a.potomNaPanelu })
        SystemClock.sleep(600)
        assertEquals("zítra už pod tím označením poběží něco jiného", "CH_4", Volby(c).tvStanice)

        // Přenos skončil: dokud je naladěný, ze seznamu nezmizí. Po odchodu z něj už ano.
        vysila = bezny.filter { it.stanice.id != "CH_29" }
        klavesa(OK)
        cekej("naladěný přenos zůstal: ${seznam(a)}") { seznam(a) == "ČT sport|ČT2$DALSI|Skikros|▶ ČT sport Plus (právě hraje)" }
        assertTrue(hraje(a, "CH_29"))
        dolu(2)
        assertEquals("ČT sport|▶ ČT2$DALSI|Skikros|ČT sport Plus (právě hraje)", seznam(a))
        klavesa(OK)
        cekej("ČT2 hraje: ${panel(a)}") { hraje(a, 1) }
        klavesa(OK)
        assertEquals("ČT sport|▶ ČT2 (právě hraje)$DALSI|Skikros", seznam(a))
        klavesa(ZPET)

        // Šipky při sledování jdou přes všechno, co vysílá, a za posledním zase od začátku. ČT art, která nevysílá, přeskočí.
        ptali.clear()
        TvObrazovka.odkladMs = 1_500
        for (n in 1..4) i.sendKeyDownUpSync(DOLU)
        cekej("po ČT :D je rovnou přenos: ${panel(a)}") { hraje(a, "CH_27") }
        assertEquals("na ČT art se nikdo neptal", listOf("CH_27"), ptali.toList())
        TvObrazovka.odkladMs = 300
        klavesa(DOLU)
        cekej("a za ním zase ČT sport") { hraje(a, 0) }
        klavesa(NAHORU)
        cekej("nahoru z první je poslední") { hraje(a, "CH_27") }
        klavesa(DOLU)
        cekej("ČT sport") { hraje(a, 0) }

        // V seznamu se na ČT art dojít dá. Když ji člověk pustí, dozví se proč nehraje.
        odpoved = { s -> if (s.id == "CH_6") throw Tv.NejdeException("ČT stanici ČT art pod tímhle označením nezná") else hrat() }
        klavesa(OK); dolu(5)
        assertEquals("ČT sport (právě hraje)|ČT2|ČT1|ČT24|ČT :D|▶ ČT art|Skikros", seznam(a))
        klavesa(OK)
        cekej("důvod z programu: ${karta(a)}") { karta(a) == "ČT art|ČT art teď podle programu nevysílá|▶ Zkusit znovu" }
        odpoved = { hrat() }
        klavesa(DOLU); klavesa(OK)
        assertEquals("ČT sport|ČT2|ČT1|ČT24|ČT :D|▶ ČT art (nejde naladit)|Skikros", seznam(a))
        klavesa(DOLU)

        // Přenos skončí, zatímco je vybraný v otevřeném seznamu: výběr se vrátí na to, co je naladěné.
        assertEquals("ČT sport|ČT2|ČT1|ČT24|ČT :D|ČT art (nejde naladit)|▶ Skikros", seznam(a))
        vysila = bezny.filter { !it.stanice.plus }
        cekej("přenos zmizel: ${seznam(a)}") { seznam(a) == "ČT sport|ČT2|ČT1|ČT24|ČT :D|▶ ČT art (nejde naladit)" }
        // Večer začne ČT art vysílat: v seznamu ožije a jde pustit.
        vysila = bezny.filter { !it.stanice.plus } + Tv.Radek(Tv.VSECHNY[5], Tv.Porad("Koncert", 0, 0), null)
        cekej("ČT art má pořad: ${program(a)}") { program(a).endsWith(" / ČT art / Koncert / ") }
        klavesa(OK)
        cekej("a hraje") { hraje(a, "CH_6") }
    }

    /** ČT u pořadu řekne, že ho na internetu nevysílá. Pruh pak nezmizí a řekne to, jinak by člověk koukal na ceduli a nevěděl proč. */
    /** Vzhled vypnutý v nastavení: seznam je zase jen vlevo a všechno v něm je. */
    @Test fun puvodniVzhledSeznamu() {
        Volby(c).promitani = false
        Tv.zdrojProgramu = { listOf(Tv.Radek(SPORT, Tv.Porad("Lyžování", za(-30), za(30)), Tv.Porad("Studio ČT sport", za(30), za(60)))) }
        val a = otevri()
        cekej("ČT sport hraje") { hraje(a, 0) }
        cekej("v pruhu je pořad: ${panel(a)}") { panel(a) == "ČT sport|Lyžování  ·  do ${v(30)}" }
        klavesa(OK); klavesa(DOLU)
        assertTrue(seznam(a), seznam(a).startsWith("ČT sport (právě hraje)|▶ ČT2"))
        snimek("94-tv-puvodni")
    }

    @Test fun poradKteryCtNaInternetuNevysila() {
        TvObrazovka.panelMs = 500
        var hratelny = false
        Tv.zdrojProgramu = { listOf(Tv.Radek(SPORT, Tv.Porad("Koncert", za(-10), za(20), hratelny), Tv.Porad("Hokej", za(20), za(140))), Tv.Radek(CT2, Tv.Porad("Film", 0, 0), null)) + OSTATNI }
        val a = otevri()
        cekej("hraje") { hraje(a, 0) }
        cekej("pruh: ${panel(a)}") { panel(a) == "ČT sport|Koncert  ·  do ${v(20)}" }
        SystemClock.sleep(1_500)
        assertEquals("pruh zůstal", "ČT sport|Koncert  ·  do ${v(20)}", panel(a))
        assertEquals("Tenhle pořad ČT na internetu nevysílá. Pak ${v(20)}  Hokej", na { a.potomNaPanelu })
        klavesa(OK)
        assertEquals(" / ČT sport / Koncert  ·  do ${v(20)} / Tenhle pořad ČT na internetu nevysílá. Pak ${v(20)}  Hokej\n / ČT2 / Film / \n$RADKY_OSTATNICH", program(a))
        klavesa(ZPET)
        // Další pořad už ČT vysílá: pruh zase zmizí sám.
        hratelny = true
        cekej("pruh zmizel: ${panel(a)}") { panel(a) == "" }
    }

    /** Program, který se dlouho nepodařilo obnovit, už o žádné stanici netvrdí, že nevysílá. Večer by jinak šipky ČT art přeskakovaly dál. */
    @Test fun staryProgramNicNepreskakuje() {
        TvObrazovka.programPlatiMs = 1_500
        var jde = true
        Tv.zdrojProgramu = { if (jde) listOf(Tv.Radek(SPORT, Tv.Porad("Lyžování", 0, 0), null), Tv.Radek(CT2, Tv.Porad("Film", 0, 0), null)) + OSTATNI else throw java.io.IOException("nejde") }
        val a = otevri()
        cekej("hraje") { hraje(a, 0) }
        klavesa(OK)
        cekej("ČT art podle programu nevysílá: ${program(a)}") { program(a).endsWith(" / ČT art / Teď nevysílá / ") }
        klavesa(ZPET)
        klavesa(NAHORU)
        cekej("šipka ji přeskočí, nad první je ČT :D") { hraje(a, "CH_5") }
        klavesa(DOLU)
        cekej("ČT sport") { hraje(a, 0) }
        jde = false
        klavesa(OK)
        cekej("po chvíli bez programu už se to netvrdí: ${program(a)}") { program(a).endsWith(" / ČT art /  / ") }
        assertTrue("ostatní řádky starý program ještě ukazují: ${program(a)}", program(a).contains(" / ČT2 / Film / "))
        klavesa(ZPET)
        klavesa(NAHORU)
        cekej("a šipka na ni zase dojde") { hraje(a, "CH_6") }
    }

    /** Vysílání na programu nestojí. Když se program nenačte, hraje se bez něj, a starý program nová chyba nesmaže. */
    @Test fun bezProgramuSeHrajeAPozdniOdpovedNicNezmeni() {
        val pustit = java.util.concurrent.CountDownLatch(1)
        val dotazu = java.util.concurrent.atomic.AtomicInteger()
        // V programu je jen ČT2. Neúplný program o ostatních stanicích nic neříká: netvrdí se, že nevysílají.
        val film = listOf(Tv.Radek(CT2, Tv.Porad("Film", za(-10), za(50)), null))
        val sFilmem = " / ČT sport /  / \n / ČT2 / Film  ·  do ${v(50)} / \n / ČT1 /  / \n / ČT24 /  / \n / ČT :D /  / \n / ČT art /  / "
        var jak = "chyba"
        Tv.zdrojProgramu = {
            dotazu.incrementAndGet()
            when (jak) {
                "chyba" -> throw java.io.IOException("https://tajne.priklad.test/program?token=abc")
                "pozde" -> { pustit.await(); listOf(Tv.Radek(plus("CH_31"), Tv.Porad("Pozdní přenos", 0, 0), null)) }
                else -> film
            }
        }
        val a = otevri()
        cekej("hraje i bez programu") { hraje(a, 0) }
        assertEquals("ČT sport|$NAPOVED", panel(a)); assertEquals("", karta(a))
        klavesa(OK)
        assertEquals("▶ ČT sport (právě hraje)|ČT2$DALSI", seznam(a))
        assertEquals("bez programu se o žádné stanici netvrdí, že nevysílá", " / ČT sport /  / \n / ČT2 /  / \n / ČT1 /  / \n / ČT24 /  / \n / ČT :D /  / \n / ČT art /  / ", program(a))
        cekej("ptá se znovu") { dotazu.get() >= 3 }
        jak = "ok"
        cekej("program dorazil: ${program(a)}") { program(a) == sFilmem }
        jak = "chyba"
        val pred = dotazu.get()
        cekej("další dotazy selhaly") { dotazu.get() >= pred + 2 }
        assertEquals("starý program zůstal", sFilmem, program(a))

        // Nález GPT k #36: s neúplným programem šipky nic nepřeskakují. Dolů je ČT2, nahoru zase ČT sport.
        klavesa(ZPET)
        ptali.clear()
        klavesa(DOLU)
        cekej("ČT2") { hraje(a, 1) }
        klavesa(NAHORU)
        cekej("zpátky ČT sport: ${panel(a)}") { hraje(a, 0) }
        klavesa(NAHORU)
        cekej("nad první je poslední, i když v programu není") { hraje(a, "CH_6") }
        klavesa(DOLU)
        cekej("ČT sport") { hraje(a, 0) }
        assertEquals(listOf("CH_2", "CH_4", "CH_6", "CH_4"), ptali.toList())
        klavesa(OK)

        // Dotaz na program visí, člověk odejde a vrátí se. Odpověď z minulé návštěvy se zahodí.
        jak = "pozde"
        val visi = dotazu.get()
        cekej("dotaz visí") { dotazu.get() > visi }
        na { i.callActivityOnPause(a) }
        jak = "ok"
        pustit.countDown()
        na { i.callActivityOnResume(a) }
        cekej("po návratu hraje") { hraje(a, 0) }
        val po = dotazu.get()
        cekej("a zeptá se znovu samo") { dotazu.get() > po }
        klavesa(OK)
        assertEquals("pozdní přenos v seznamu není", "▶ ČT sport (právě hraje)|ČT2$DALSI", seznam(a))
    }

    /** Fuki 19. 12.: „Připrav i aplikaci Prima i vlastní a porovnáme.“ */
    /**
     * Fuki 20. 12.: chráněná ČT2 na projektoru hraje v plné kvalitě, ať tak hraje i Televize. Chráněně se hraje pořád,
     * protože cedule o ochraně v obyčejném vysílání není nijak označená. Zkušební klip šifrovaný není, přehrávač si
     * o licenci neřekne; že se o ni řekne u skutečného vysílání, ukázala Zkouška TV na projektoru.
     */
    @Test fun ctHrajeChranenouCestou() {
        cisto()
        assertTrue("zapnuté od začátku", Volby(c).tvChranene)
        Volby(c).tvPrima = true; Tv.hledacPrimy = { null }
        val chranene = Collections.synchronizedList(ArrayList<String>())
        Tv.zdrojChraneny = { s -> chranene += s.id; Tv.Vysilani(Uri.fromFile(klip).toString(), chranene = true, hls = false) }
        val a = otevri()
        cekej("ČT sport hraje") { hraje(a, "CH_4") }
        assertTrue("chráněnou cestou", na { a.sLicenci })
        assertEquals(listOf("CH_4"), chranene.toList()); assertEquals("na obyčejné vysílání se nikdo neptal", emptyList<String>(), ptali.toList())
        klavesa(OK)
        assertTrue("v seznamu nic navíc: ${seznam(a)}", seznam(a).startsWith("▶ ČT sport (právě hraje)|ČT2"))
        klavesa(ZPET)
        klavesa(DOLU)
        cekej("ČT2 taky chráněně") { hraje(a, "CH_2") && na { a.sLicenci } }
        assertEquals(listOf("CH_4", "CH_2"), chranene.toList()); assertEquals(emptyList<String>(), ptali.toList())
        assertEquals("hraje jen jeden", 1, na { a.vzniklo - a.uvolneno })
        cekej("zapamatuje se") { Volby(c).tvStanice == "CH_2" }

        // Prima sport ochranu nemá a na chráněnou adresu se u ní nikdo neptá.
        klavesa(OK); klavesa(NAHORU); klavesa(NAHORU); klavesa(NAHORU)
        assertTrue(seznam(a), seznam(a).contains("▶ Vlastní přehrávání"))
        klavesa(OK)
        cekej("Prima sport hraje") { hraje(a, "PRIMA_SPORT") }
        assertFalse(na { a.sLicenci })
        assertEquals(listOf("CH_4", "CH_2"), chranene.toList()); assertEquals(listOf("PRIMA_SPORT"), ptali.toList())
    }

    /** Když to chráněně nejde, hraje se obyčejné vysílání jako dřív a v seznamu stojí proč. Adresa na plátně není. */
    @Test fun kdyzChraneneNejdeHrajeObycejne() {
        Volby(c).tvChranene = true
        val chranene = Collections.synchronizedList(ArrayList<String>())
        val neni = Uri.fromFile(File(c.cacheDir, "tohle-neexistuje.mp4")).toString()
        // ČT sport: ČT chráněnou adresu nedá. ČT2: dá, ale nejde načíst. ČT1: první adresa nejde, druhá ano.
        Tv.zdrojChraneny = { s -> chranene += s.id; when (s.id) {
            "CH_4" -> throw Tv.NejdeException("ČT odpověděla jinak, než aplikace čeká")
            "CH_2" -> Tv.Vysilani(neni, chranene = true, hls = false)
            else -> Tv.Vysilani(neni, chranene = true, hls = false, zalozni = Uri.fromFile(klip).toString())
        } }
        val a = otevri()
        cekej("ČT sport hraje obyčejně") { hraje(a, "CH_4") }
        assertFalse(na { a.sLicenci })
        assertEquals(listOf("CH_4"), chranene.toList()); assertEquals(listOf("CH_4"), ptali.toList())
        klavesa(OK)
        assertEquals("▶ ČT sport (právě hraje, chráněně ne: ČT odpověděla jinak, než aplikace čeká)|ČT2$DALSI", seznam(a))
        klavesa(ZPET)

        // Nejde načíst: poprvé se zeptá ČT znovu a zkusí to zase chráněně, teprve potom hraje obyčejně.
        ptali.clear(); chranene.clear()
        klavesa(DOLU)
        cekej("ČT2 hraje obyčejně: ${chranene.toList()} ${ptali.toList()}") { hraje(a, "CH_2") }
        assertFalse(na { a.sLicenci })
        assertEquals("chráněně dvakrát", listOf("CH_2", "CH_2"), chranene.toList()); assertEquals("obyčejně jednou", listOf("CH_2"), ptali.toList())
        assertEquals("hraje jen jeden", 1, na { a.vzniklo - a.uvolneno })
        klavesa(OK)
        val s = seznam(a)
        assertTrue(s, s.startsWith("ČT sport|▶ ČT2 (právě hraje, chráněně ne: "))
        assertFalse("adresa na plátně není: $s", s.contains("file:") || s.contains("neexistuje"))
        klavesa(ZPET)

        // Druhá adresa téhož chráněného vysílání: zkusí se dřív než obyčejné.
        ptali.clear(); chranene.clear()
        klavesa(DOLU)
        cekej("ČT1 hraje chráněně z druhé adresy: ${chranene.toList()} ${ptali.toList()}") { hraje(a, "CH_1") && na { a.sLicenci } }
        assertEquals(listOf("CH_1"), chranene.toList()); assertEquals(emptyList<String>(), ptali.toList())
        klavesa(OK)
        assertTrue(seznam(a), seznam(a).contains("▶ ČT1 (právě hraje)"))
        klavesa(ZPET)

        // Přenos, který ČT pouští jen chráněně, se bez ochrany nepustí. Karta řekne, proč to chráněně nešlo.
        odpoved = { Tv.Vysilani(Uri.fromFile(klip).toString(), chranene = true, hls = false) }
        klavesa(NAHORU)
        cekej("ČT2 nejde: ${karta(a)}") { karta(a).startsWith("ČT2|ČT tenhle přenos pouští jen chráněně a to se nepovedlo: ") }
        assertNull("nic nehraje", na { a.p }); assertEquals(na { a.vzniklo }, na { a.uvolneno })
        assertFalse(karta(a), karta(a).contains("file:") || karta(a).contains("neexistuje"))
    }

    @Test fun primaSportNaPorovnani() {
        cisto()
        assertTrue("zapnuté, dokud si Fuki nevybere", Volby(c).tvPrima)
        Volby(c).tvChranene = false
        Tv.hledacPrimy = { null }
        val PRIMA = "|Vlastní přehrávání|Aplikace prima+"
        val a = otevri()
        cekej("hraje ČT sport") { hraje(a, "CH_4") }
        val prehravac = na { a.p }
        klavesa(OK)
        assertEquals("▶ ČT sport (právě hraje)|ČT2$DALSI$PRIMA", seznam(a))
        assertTrue(program(a), program(a).endsWith("Prima sport, na porovnání / Vlastní přehrávání / Bez účtu, střední kvalita (432 řádků) / \nPrima sport, na porovnání / Aplikace prima+ / V projektoru není nainstalovaná / Kvalita podle tarifu prima+"))
        // Nahoru z první stanice je poslední řádek: aplikace. V projektoru není, OK to jen řekne a televize hraje dál.
        klavesa(NAHORU)
        assertEquals("ČT sport (právě hraje)|ČT2$DALSI|Vlastní přehrávání|▶ Aplikace prima+", seznam(a))
        klavesa(OK)
        assertEquals("ČT sport (právě hraje)|ČT2$DALSI|Vlastní přehrávání|▶ Aplikace prima+ (V projektoru není nainstalovaná)", seznam(a))
        assertTrue("důvod je v řádku jen jednou: ${program(a)}", program(a).endsWith("Prima sport, na porovnání / Aplikace prima+ /  / Kvalita podle tarifu prima+"))
        assertSame("vysílání běží dál", prehravac, na { a.p }); assertTrue(hraje(a, "CH_4"))
        // Vlastní přehrávání je stanice jako každá jiná.
        klavesa(NAHORU); klavesa(OK)
        cekej("Prima sport hraje, ptali se $ptali") { hraje(a, "PRIMA_SPORT") }
        assertEquals("", seznam(a)); assertEquals("PRIMA_SPORT", ptali.last())
        cekej("dole je jméno: ${panel(a)}") { panel(a) == "Prima sport|$NAPOVED" || panel(a) == "" }
        cekej("zapamatuje se") { Volby(c).tvStanice == "PRIMA_SPORT" }
        // Šipky při sledování řádek s aplikací přeskakují.
        klavesa(DOLU)
        cekej("dolů z Primy je zase ČT sport") { hraje(a, "CH_4") }
        klavesa(NAHORU)
        cekej("a nahoru Prima, ne aplikace") { hraje(a, "PRIMA_SPORT") }
        klavesa(ZPET)
        cekej("Zpět zavře") { a.isDestroyed }

        // Aplikace v projektoru je: příště hraje naposledy sledovaná Prima a OK na řádku aplikaci otevře.
        Tv.hledacPrimy = { "cz.zkouska.prima" }
        val b = otevri()
        cekej("naposledy sledovaná") { hraje(b, "PRIMA_SPORT") }
        val spusteno = ArrayList<String>()
        var odpovi: String? = null
        na { b.spoustec = { balicek -> spusteno += balicek; odpovi } }
        klavesa(OK)
        assertEquals("ČT sport|ČT2$DALSI|▶ Vlastní přehrávání (právě hraje)|Aplikace prima+", seznam(b))
        assertTrue(program(b), program(b).endsWith("Aplikace prima+ / OK ji otevře, zpátky tlačítkem Domů / Kvalita podle tarifu prima+"))
        klavesa(DOLU); klavesa(OK)
        assertEquals(listOf("cz.zkouska.prima"), spusteno)
        // Když se neotevře, řádek řekne proč.
        odpovi = "Aplikace v projektoru není"
        klavesa(OK)
        assertEquals(2, spusteno.size)
        assertEquals("ČT sport|ČT2$DALSI|Vlastní přehrávání (právě hraje)|▶ Aplikace prima+ (Aplikace v projektoru není)", seznam(b))
        assertTrue(program(b), program(b).endsWith("Aplikace prima+ /  / Kvalita podle tarifu prima+"))
        // Skutečné hledání v zařízení: emulátor prima+ nemá a nic jiného si za ni nevezme.
        Tv.hledacPrimy = null
        assertNull(Tv.primaAplikace(c))

        // Vypnuté v nastavení: seznam je zase jen ČT.
        na { b.finish() }
        cekej("zavřeno") { b.isDestroyed }
        Volby(c).tvPrima = false; Volby(c).tvStanice = "CH_2"
        val d = otevri()
        cekej("ČT2") { hraje(d, "CH_2") }
        klavesa(OK)
        assertEquals("ČT sport|▶ ČT2 (právě hraje)$DALSI", seznam(d))
    }

    // ---- záznamy ----

    private fun snimek(jmeno: String) {
        SystemClock.sleep(1_000)
        val s = File(c.filesDir, "snimky").apply { mkdirs() }
        try { i.uiAutomation.takeScreenshot()?.let { b -> File(s, "$jmeno.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) } } } catch (e: java.io.IOException) { /* nevadí */ }
    }
    private fun den(a: TvObrazovka) = na { a.vDni }
    private fun zaznam(a: TvObrazovka, idec: String) = na { a.p?.isPlaying == true && a.hrajeZaznam == idec }
    /** Zkoušky programu zpětně běží vždycky v poledne. Podle skutečných hodin by se kolem půlnoci z „dnes“ stalo „včera“. */
    private fun vPoledne() { ted = Zaznamy.poledne(0, System.currentTimeMillis()); Zaznamy.nyni = { ted } }
    private fun porad(idec: String, nazev: String, od: Int, minut: Int) = Zaznamy.Porad(idec, nazev, za(od), za(od + minut))

    @Test fun zaznamyZProgramuDne() {
        vPoledne()
        TvObrazovka.panelMs = 60_000; TvObrazovka.posunMs = 200
        val dotazyDne = Collections.synchronizedList(ArrayList<String>()); val chtene = Collections.synchronizedList(ArrayList<String>())
        val vcera = -24 * 60
        Zaznamy.zdrojDne = { s, zpet ->
            dotazyDne += "${s.id} $zpet"
            when (zpet) {
                0 -> listOf(porad("111111", "Dopolední film", -180, 90), porad("", "Bez záznamu", -90, 30), porad("222222", "Zprávy v poledne", -60, 50), porad("333333", "Právě běžící pořad", -10, 60), porad("", "Večer", 50, 60))
                1 -> (0 until 20).map { porad("${400000 + it}", "Včerejší pořad $it", vcera - 600 + it * 40, 40) }
                else -> throw UnknownHostException("https://tajne.priklad.test/program")
            }
        }
        Zaznamy.zdroj = { idec, _ -> chtene += idec; hrat() }
        val a = otevri()
        cekej("ČT sport hraje živě") { hraje(a, 0) }
        klavesa(OK); klavesa(DOLU)
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("program ČT2: ${den(a)}") { den(a) == "ČT2|dnes|${v(-180)} Dopolední film|${v(-90)} Bez záznamu ✕|▶ ${v(-60)} Zprávy v poledne|${v(-10)} Právě běžící pořad (právě běží, OK naladí živě)|${v(50)} Večer ✕" }
        assertEquals("seznam stanic je schovaný", "", seznam(a)); assertTrue("pod programem hraje dál, co hrálo", hraje(a, 0))
        snimek("tv-den")
        klavesa(DOLU); klavesa(DOLU)
        assertTrue("na pořad, který teprve bude, výběr nejde: ${den(a)}", den(a).contains("▶ ${v(-10)} "))
        klavesa(NAHORU); klavesa(NAHORU)
        assertTrue("pořad bez záznamu se přeskočí: ${den(a)}", den(a).contains("▶ ${v(-180)} Dopolední film"))
        klavesa(OK)
        cekej("záznam hraje: ${karta(a)}") { zaznam(a, "111111") }
        assertEquals("", den(a)); assertEquals(listOf("111111"), chtene.toList()); assertEquals("hraje jen jeden", 1, na { a.vzniklo - a.uvolneno })
        assertTrue("dole je jméno pořadu: ${panel(a)}", panel(a).startsWith("Dopolední film|Záznam  ·  ČT2, dnes v ${v(-180)}"))

        // Pauza, posun a pokračování.
        klavesa(OK)
        cekej("stojí: ${panel(a)}") { panel(a).startsWith("Dopolední film|Pozastaveno") && na { a.p?.isPlaying == false } }
        val kde = na { a.p!!.currentPosition }
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("skočilo dopředu z $kde na ${na { a.p!!.currentPosition }}") { na { a.p!!.currentPosition } >= 24_000 }
        snimek("tv-zaznam")
        klavesa(KeyEvent.KEYCODE_DPAD_LEFT)
        cekej("a o deset sekund zpátky") { na { a.p!!.currentPosition } in 13_000..17_000 }
        assertTrue("po posunu pořád stojí", na { !a.p!!.playWhenReady })
        klavesa(OK)
        cekej("hraje dál") { zaznam(a, "111111") }

        // Zpět vede do programu na stejný pořad, pod ním běží stanice živě. Pak na stanice a teprve potom pryč.
        klavesa(ZPET)
        cekej("program: ${den(a)}") { den(a).contains("▶ ${v(-180)} Dopolední film") }
        cekej("živě hraje ČT2") { hraje(a, 1) && na { a.hrajeZaznam } == "" }
        assertEquals("den se podruhé nestahuje", listOf("CH_2 0"), dotazyDne.toList())
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue("za dneškem už nic není", den(a).startsWith("ČT2|dnes|"))
        klavesa(KeyEvent.KEYCODE_DPAD_LEFT)
        cekej("včera: ${den(a)}") { den(a).startsWith("ČT2|včera|") && den(a).split("|").size == 13 && den(a).contains("▶ ") }
        snimek("tv-vcera")
        klavesa(KeyEvent.KEYCODE_DPAD_LEFT)
        cekej("předevčírem se nenačetlo a adresa v tom není: ${den(a)}") { den(a).endsWith("|Projektor je bez internetu nebo server neodpovídá") }
        klavesa(ZPET)
        assertEquals("ČT sport|▶ ČT2 (právě hraje)$DALSI", seznam(a))
        klavesa(ZPET); assertEquals("", seznam(a)); assertFalse(a.isFinishing)
    }

    /** Rozkoukaný pořad pokračuje, kde se skončilo. Dokoukaný vrátí do programu. Co ČT nepustí, řekne proč. */
    @Test fun rozkoukanyDokoukanyANedostupnyZaznam() {
        vPoledne()
        TvObrazovka.panelMs = 60_000
        // Místo ve videu z živého vysílání se nesmí zapsat k pořadu, který se z něj teprve pouští.
        Volby(c).tvRozkoukane = Zaznamy.text(listOf(Zaznamy.Misto("111111", 20_000, 30_000)))
        Zaznamy.zdrojDne = { _, _ -> listOf(porad("555555", "Nejde", -300, 60), porad("111111", "Rozkoukaný", -180, 90)) }
        Zaznamy.zdroj = { idec, _ -> if (idec == "555555") throw Tv.NejdeException("ČT píše: Pořad už není k dispozici") else hrat() }
        val a = otevri()
        cekej("živě") { hraje(a, 0) }
        klavesa(OK); klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("rozkoukaný je označený: ${den(a)}") { den(a).endsWith("▶ ${v(-180)} Rozkoukaný (rozkoukané, 0 z 0 min)") }
        klavesa(OK)
        cekej("hraje") { zaznam(a, "111111") }
        assertTrue("pokračuje, kde skončil: ${na { a.p!!.currentPosition }}", na { a.p!!.currentPosition } >= 19_000)
        cekej("po konci je zpátky program: ${den(a)}") { den(a).contains("▶ ${v(-180)} Rozkoukaný") && na { a.hrajeZaznam } == "" }
        assertFalse("dokoukaný už rozkoukaný není: ${den(a)}", den(a).contains("rozkoukané"))
        klavesa(NAHORU); klavesa(OK)
        cekej("proč nejde: ${karta(a)}") { karta(a) == "Nejde|ČT píše: Pořad už není k dispozici|▶ Zkusit znovu" }
        klavesa(DOLU)
        assertTrue(karta(a).endsWith("▶ Zpátky na program"))
        klavesa(OK)
        cekej("program: ${den(a)}") { den(a).contains("▶ ${v(-300)} Nejde") }
        cekej("a stanice pod ním zase hraje") { hraje(a, 0) }
    }

    /** Codex 22. 12.: pořad bez záznamu skončí, zatímco na něm stojí výběr. OK nesmí pustit živě to, co běží po něm. */
    @Test fun poradSkonciPodVyberem() {
        vPoledne()
        var kolikrat = 0; var idec = ""
        Zaznamy.zdrojDne = { _, _ -> kolikrat++; listOf(porad(idec, "Končící", -30, 40), porad("", "Následující", 10, 60)) }
        Zaznamy.zdroj = { _, _ -> hrat() }
        val a = otevri()
        cekej("živě") { hraje(a, 0) }
        klavesa(OK); klavesa(DOLU); klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("běží: ${den(a)}") { den(a).contains("▶ ${v(-30)} Končící (právě běží, OK naladí živě)") }
        Zaznamy.nyni = { za(11) }
        val dotazu = ptali.size
        klavesa(OK)
        val neni = "ČT2|dnes|▶ ${v(-30)} Končící (skončil, ČT záznam zatím nemá, OK zkusí znovu) ✕|${v(10)} Následující (právě běží, OK naladí živě)"
        cekej("program zůstal a zeptal se znovu: ${den(a)}") { kolikrat == 2 && den(a) == neni }
        assertEquals("stanice se nepřepnula", dotazu, ptali.size); assertEquals("CH_4", na { a.ladi })
        // Obnovení se nepovede: starý program zůstane vidět.
        Zaznamy.zdrojDne = { _, _ -> kolikrat++; throw UnknownHostException("tajne.priklad.test") }
        klavesa(OK)
        cekej("třetí dotaz") { kolikrat == 3 }
        SystemClock.sleep(400); assertEquals(neni, den(a))
        // ČT mezitím záznam přidala.
        idec = "777777"
        Zaznamy.zdrojDne = { _, _ -> kolikrat++; listOf(porad(idec, "Končící", -30, 40), porad("", "Následující", 10, 60)) }
        klavesa(OK)
        cekej("už jde pustit: ${den(a)}") { den(a).contains("▶ ${v(-30)} Končící|") }
        klavesa(OK)
        cekej("hraje záznam") { zaznam(a, "777777") }
    }

    /** Codex 22. 12.: seznam otevřený před půlnocí, záznam puštěný po ní. Zpět musí vést do dne, ze kterého se pustil. */
    @Test fun pulnocPriOtevrenemSeznamu() {
        val pulnoc = Zaznamy.poledne(0, System.currentTimeMillis()) + 12 * 3_600_000L
        val dotazy = Collections.synchronizedList(ArrayList<Int>())
        Zaznamy.nyni = { pulnoc - 60_000 }
        Zaznamy.zdrojDne = { _, zpet -> dotazy += zpet; listOf(Zaznamy.Porad("888888", "Večerní film", pulnoc - 3 * 3_600_000L, pulnoc - 3_600_000L), Zaznamy.Porad("999999", "Noční", pulnoc - 1_800_000L, pulnoc - 600_000L)) }
        Zaznamy.zdroj = { _, _ -> hrat() }
        val a = otevri()
        cekej("živě") { hraje(a, 0) }
        klavesa(OK); klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("dnes: ${den(a)}") { den(a).startsWith("ČT sport|dnes|") && den(a).contains("▶ 23:30 Noční") }
        klavesa(NAHORU)
        Zaznamy.nyni = { pulnoc + 60_000 }
        klavesa(OK)
        cekej("hraje") { zaznam(a, "888888") }
        klavesa(ZPET)
        cekej("stejný program, teď už včerejší: ${den(a)}") { den(a).startsWith("ČT sport|včera|") && den(a).contains("▶ 21:00 Večerní film") }
        assertEquals("na jiný den se nikdo neptal", listOf(0), dotazy.toList())
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("doprava je nový dnešek: ${den(a)}") { den(a).startsWith("ČT sport|dnes|") && dotazy.toList() == listOf(0, 0) }
    }

    @Test fun listekTvSePridaJednouAOtevreTelevizi() {
        val volby = Volby(c)
        fun tv() = Spousteni.listky(c).count { it.druh == "tv" }
        Tv.nabidni(c)
        val l = Spousteni.listky(c)
        assertEquals(1, tv()); assertTrue(volby.tvZna)
        assertTrue("před Aplikace a Nastavení: ${l.map { it.jmeno }}", l.indexOfFirst { it.druh == "tv" } < l.indexOfFirst { it.druh == "vse" || it.druh == "nastaveni" })
        assertEquals("ostatní lístky zůstaly ve svém pořadí", Spousteni.vychozi(Spousteni.aplikace(c)), l.filter { it.druh != "tv" })
        Tv.nabidni(c); assertEquals(1, tv())
        // Kdo lístek odebere, tomu se nevrátí.
        volby.listky = l.filter { it.druh != "tv" }
        Tv.nabidni(c); assertEquals(0, tv())

        // Vlastní pořadí a jména zůstanou, TV jde před Doma.
        val moje = listOf(Listek("hdmi", "3", "Hraní", "xbox"), Doma.LISTEK, Listek("nastaveni", "", "Kolečko", "nastaveni"))
        volby.listky = moje; volby.tvZna = false
        Tv.nabidni(c)
        assertEquals(listOf("Hraní", "Televize", "Doma", "Kolečko"), Spousteni.listky(c).map { it.jmeno })

        // Plná plocha: nepřidá se a zkusí se to příště.
        volby.listky = (1..Listek.NEJVYS).map { Listek("app", "cz.priklad.a$it", "A$it") }; volby.tvZna = false
        Tv.nabidni(c)
        assertEquals(0, tv()); assertFalse(volby.tvZna); assertEquals(Listek.NEJVYS, Spousteni.listky(c).size)
        volby.listky = Spousteni.listky(c).drop(1)
        Tv.nabidni(c)
        assertEquals(1, tv()); assertTrue(volby.tvZna)

        assertEquals("lístek přežije uložení", listOf(Tv.LISTEK), Listek.seznam(org.json.JSONArray().put(Tv.LISTEK.json())))
        val hlidac = i.addMonitor(TvObrazovka::class.java.name, null, true)
        try {
            assertNull(Spousteni.spust(c, Tv.LISTEK))
            assertEquals(1, hlidac.hits)
            assertTrue("kdo se dívá na TV, tomu ji probuzení projektoru plochou nepřekryje", Domu.spusteno != 0L)
        } finally { i.removeMonitor(hlidac) }
    }
}
