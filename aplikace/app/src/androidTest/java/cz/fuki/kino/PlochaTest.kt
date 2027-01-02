package cz.fuki.kino

import android.app.Instrumentation
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.IBinder
import android.os.SystemClock
import android.util.Base64
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import tv.projectivy.plugin.wallpaperprovider.api.Event
import tv.projectivy.plugin.wallpaperprovider.api.IWallpaperProviderService
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.GregorianCalendar
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Vlastní plocha a nastavení z telefonu na Androidu 6. Plex, počasí i kalendář nahrazuje malý server přímo v projektoru. */
@RunWith(AndroidJUnit4::class)
class PlochaTest {
    private val i: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val c: Context = i.targetContext
    private lateinit var domov: Domov

    @Before fun cisto() {
        for (p in listOf("volby", "pojistka", "kino", "pozapnuti", "znamky", "hlavni")) c.getSharedPreferences(p, Context.MODE_PRIVATE).edit().clear().commit()
        Plocha.drziMs = 8_000; PoZapnuti.odStartu = { SystemClock.elapsedRealtime() }; PoZapnuti.beh = PoZapnuti::znackaBehu; Domu.spusteno = 0
        File(c.filesDir, "kalendar.ics").delete(); Merak.slozka(c).deleteRecursively()
        // Ostatní zkoušky nesmějí záležet na tom, jestli je prosinec a jestli se projektor právě zapnul.
        Volby(c).vanoce = false
        // Lístek TV přidává plocha sama. Ostatní zkoušky počítají s lístky, jaké byly před ním.
        Volby(c).tvZna = true
        Volby(c).rady = Rada.VYCHOZI
        Plex.zapomen()
        Vanoce.dnes = { Calendar.getInstance() }
        Stihnu.ted = { System.currentTimeMillis() }
        Plocha.minuta = 60_000
        VideoPozadi.tovarna = null; VideoPozadi.snimekMs = 10_000; VideoPozadi.restartMs = 3_000; VideoPozadi.stabilniMs = 3_000
        uvod(uzByl = true)
        Kino.slozka(c).deleteRecursively()
        File(c.cacheDir, "nahledy").deleteRecursively()
        bezKontrol(c)
        // Nastavení se po otevření ptá GitHubu na novou verzi. Zkoušky nemají záviset na tom, co zrovna vyšlo.
        Aktualizace.zdroj = { null }
        // Karta s novinkami má vlastní zkoušku. Jinde by spolkla první stisk.
        Novinky.zdroj = { emptyList() }; Novinky.aktualizovano = null
        // Značky u hodin mají vlastní zkoušku. Jinde se na domácí panel kvůli nim neptá.
        Znamky.zdroj = { emptyList() }; Znamky.doma = null
        // Lístek Televize se pro větu pod velkým jménem ptá na program. Zkoušky na internet nesahají.
        Tv.zdrojProgramu = { emptyList() }
        // Naše další aplikace v emulátoru nejsou. Zkouška, která je potřebuje, si je dosadí.
        Nase.instalace = { null }; Nase.zdroj = null
        Spousteni.posledni = null; Panel.dobaMs = 30_000; Domu.nechat = false; HlavniPlocha.navraty = HlavniPlocha.Navraty()
        domov = Domov(i.context)
    }
    companion object {
        /** Skutečná kontrola GitHubu by zkušební videa přepsala. Místa v plánovači obsadí úlohy na zítra. */
        fun bezKontrol(c: Context) {
            val p = c.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            Kino.poAktualizaci(c, p)
            p.cancelAll()
            for (id in listOf(Kino.PRAVIDELNE, Kino.HNED)) p.schedule(JobInfo.Builder(id, ComponentName(c, Kontrola::class.java)).setMinimumLatency(TimeUnit.DAYS.toMillis(1)).build())
        }
    }

    @After fun uklid() { domov.close(); Aktualizace.zdroj = null; Znamky.zdroj = null; Znamky.doma = null; Tv.zdrojProgramu = null; Nase.instalace = null; Nase.zdroj = null; Nase.instalator = null }

    private fun uvod(uzByl: Boolean) = c.getSharedPreferences("uvod", Context.MODE_PRIVATE).edit().putLong("uvodStart", if (uzByl) System.currentTimeMillis() - SystemClock.elapsedRealtime() else 0).commit()

    private fun otevri(): Plocha = (i.startActivitySync(Intent(c, Plocha::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as Plocha).also { i.waitForIdleSync() }
    private val PORADI_TEPLOT = "Laser 1, Laser 2, Barevné kolo, Obrazový čip, Uvnitř projektoru, Procesor, Ventilátor"
    private val JMENA_TEPLOT = PORADI_TEPLOT.split(", ").toSet()
    private fun <T> na(co: () -> T): T { var v: T? = null; i.runOnMainSync { v = co() }; @Suppress("UNCHECKED_CAST") return v as T }
    private fun klavesa(k: Int) { i.sendKeyDownUpSync(k); SystemClock.sleep(500) }
    private fun vybrane(p: Plocha) = na { p.currentFocus?.contentDescription?.toString() }
    private fun texty(v: View): List<String> = if (v is TextView) listOf(v.text.toString()) else if (v is ViewGroup && v.visibility == View.VISIBLE) (0 until v.childCount).flatMap { texty(v.getChildAt(it)) } else emptyList()
    private fun najdi(v: View, text: String): View? = if (v is TextView && v.text.toString() == text) v else (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { najdi(g.getChildAt(it), text) } }
    private fun cekej(co: String, kdy: () -> Boolean) { val k = SystemClock.uptimeMillis() + 15_000; while (!kdy()) { assertTrue(co, SystemClock.uptimeMillis() < k); SystemClock.sleep(100) } }

    /** Snímky si prohlíží člověk, zkouška na nich nestojí. */
    private fun snimek(jmeno: String) {
        SystemClock.sleep(1_500)
        val s = File(c.filesDir, "snimky").apply { mkdirs() }
        try { i.uiAutomation.takeScreenshot()?.let { b -> File(s, "$jmeno.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) } } } catch (e: java.io.IOException) { /* nevadí */ }
    }

    /** Videa do projektoru, jako by je stáhla synchronizace. Obsah dodá zkouška snímků, jinak jen prázdné soubory. */
    private fun videa(vararg jmena: String) {
        val s = Kino.slozka(c)
        Seznam(s).uloz(jmena.map { j ->
            val zdroj = File("/data/local/tmp/fuki-videa/$j.mp4")
            "$j.000000000000.mp4".also { n -> File(s, n).writeBytes(if (zdroj.canRead()) zdroj.readBytes() else j.toByteArray()) }
        })
    }
    private fun karty(vararg k: Pair<String, String>) = c.getSharedPreferences("kino", Context.MODE_PRIVATE).edit().putString("karty", JSONObject(k.toMap()).toString()).commit()

    @Test fun prazdnaPlochaFunguje() {
        videa()
        val p = otevri()
        assertEquals("Plex", vybrane(p))
        snimek("1-prazdna")
        klavesa(KeyEvent.KEYCODE_DPAD_DOWN); assertEquals("bez Plexu není kam dolů", "Plex", vybrane(p))
        repeat(6) { klavesa(KeyEvent.KEYCODE_DPAD_RIGHT) }
        assertEquals("Nastavení", vybrane(p))
        na { p.finish() }
    }

    @Test fun vsechnoPripojene() {
        videa("More", "Kinosal", "Dest", "Tunel")
        karty("complexappandroid" to "Kinosal", "hdmi3" to "Tunel")
        val v = Volby(c)
        // Původní plocha, jak jde vrátit v nastavení. Promítání má vlastní zkoušku.
        v.promitani = false
        v.kalendar = "${domov.adresa}/kal.ics"
        v.mesto = "Brno"
        v.plexKlic = "tajny-klic"
        v.plexServer = Plex.Server("stroj", "Doma", domov.adresa, null, "serverovy-klic").json()
        val p = otevri()
        cekej("filmy se neukázaly") { na { texty(p.window.decorView) }.contains("Rozkoukané") }
        val t = na { texty(p.window.decorView) }
        assertTrue("$t", t.containsAll(listOf("Dnes", "Nově přidané", "a ještě 1")) && t.any { it.endsWith("Pizza s dětmi") })
        fun scena(jmeno: String) = cekej("video k lístku: $jmeno") { na { p.video.scena }?.let { Video.popis(it.lastPathSegment!!) } == jmeno }
        scena("Kinosal")
        snimek("2-plocha")
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        scena("Tunel")
        snimek("3-xbox")
        klavesa(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(vybrane(p)!!, vybrane(p)!!.contains("zbývá") || vybrane(p)!!.contains("min"))
        cekej("popis filmu") { na { texty(p.window.decorView) }.any { it.startsWith("Popis:") } }
        SystemClock.sleep(1_500)
        snimek("4-filmy")
        klavesa(KeyEvent.KEYCODE_DPAD_DOWN); klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        snimek("5-nove")
        klavesa(KeyEvent.KEYCODE_BACK)
        assertEquals("Zpět vede na lístky", "Plex", vybrane(p))
        assertFalse(na { p.isFinishing })
        assertTrue("klíč musí jít v hlavičce", domov.klice.toList().all { it == "serverovy-klic" } && domov.klice.isNotEmpty())
        assertTrue("klíč nesmí být v adrese", domov.cesty.toList().none { "klic" in it })
        na { p.finish() }
    }

    private val LASERY = listOf(2 to "76100", 3 to "77000")

    /** Fuki 1. 1. 2027: „Promítání, ALE spodní lišta naše… a udělat to jako možnost nastavit.“ */
    @Test fun promitani() {
        videa("More", "Kinosal", "Tunel")
        // Skutečná videa má jen pokus se snímky. Jinde je nahradí přehrávač, který řekne, že je video vidět.
        if (!File("/data/local/tmp/fuki-videa/Tunel.mp4").canRead()) nahradni { it.u.pripraveno(); it.u.videt() }
        karty("complexappandroid" to "Kinosal", "hdmi3" to "Tunel")
        val v = Volby(c)
        v.domaZna = true
        v.listky = listOf(devet[0], Listek("hdmi", "3", "Xbox", "xbox"), devet[2], Listek("doma", "", "Doma", "doma"), devet[7], devet[8])
        v.kalendar = "${domov.adresa}/panel#klic-panelu"
        v.plexKlic = "tajny-klic"
        v.plexServer = Plex.Server("stroj", "Doma", domov.adresa, null, "serverovy-klic").json()
        v.tvStanice = Tv.VSECHNY[0].id
        val ted = System.currentTimeMillis()
        Tv.zdrojProgramu = { listOf(Tv.Radek(Tv.VSECHNY[0], Tv.Porad("Lyžování", ted - 60_000, ted + 3_600_000), null)) }
        Znamky.doma = Doma.Stav(emptyList(), 5, emptyList(), "Ema", "", 0)
        val sys = File(c.cacheDir, "promitani-sys"); Teploty.sys = sys
        for ((n, t) in LASERY) File(sys, "class/projector/laser-projector/projector-$n-temp").run { mkdirs(); File(this, "temp").writeText(t) }
        val p = otevri()
        fun videt() = na { "${p.napis.text}|${p.veta.text}|${p.dodatek.text}" }
        fun je(ma: String) = cekej("čekal jsem „$ma“, je „${videt()}“") { videt() == ma }
        fun misto(w: View) = na { IntArray(2).also(w::getLocationOnScreen).let { android.graphics.Rect(it[0], it[1], it[0] + w.width, it[1] + w.height) } }
        cekej("jména lístků jsou nakreslená předem: ${p.napis.pripravena}") { p.napis.pripravena == setOf("Plex", "Xbox", "Televize", "Doma", "Aplikace", "Nastavení") }
        cekej("rozkoukaný film: ${videt()}") { videt().startsWith("Plex|Rozkoukané: Noční směna|") }
        cekej("barva podle videa") { na { p.svetlo.barva } == Promitani.barva("Kinosal") }
        assertTrue("karta Dnes má zítřek na jednom řádku: ${na { texty(p.window.decorView) }}", na { texty(p.window.decorView) }.contains("zítra"))
        // Pruh s lístky zůstal, kde a jaký byl. Věta pod jménem do něj nezasahuje a nic neleží přes sebe.
        val pruh = misto(p.pruh)
        assertTrue("věta ${misto(p.veta)} nad pruhem $pruh", misto(p.veta).bottom <= pruh.top)
        assertEquals(Vzhled(c).px(96 - v.podoba.vlevo), pruh.left)
        snimek("60-promitani-plex")
        val cela = na { android.graphics.Rect().also { p.veta.getGlobalVisibleRect(it) } }
        assertEquals("věta je vidět celá", misto(p.veta).width(), cela.width()); assertEquals(misto(p.veta).height().toFloat(), cela.height().toFloat(), 1f)
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT); je("Xbox|Vstup HDMI 3|Podržené OK mění vstup")
        cekej("barva tunelu") { na { p.svetlo.barva } == Promitani.barva("Tunel") }
        snimek("61-promitani-xbox")
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT); cekej("pořad: ${videt()}") { videt().startsWith("Televize|${Tv.VSECHNY[0].jmeno}: Lyžování  ·  do ") }
        snimek("62-promitani-televize")
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT); je("Doma|V nákupu: 5 věcí|Myčka: Ema"); snimek("63-promitani-doma")
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT); assertEquals("Aplikace", videt().substringBefore('|')); snimek("64-promitani-aplikace")
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT); je("Nastavení|Lasery 76 a 77 °C|"); snimek("65-promitani-nastaveni")
        // Nad filmy a v klidu světlo nesvítí, po návratu zase ano.
        klavesa(KeyEvent.KEYCODE_DPAD_DOWN); cekej("světlo zhaslo") { na { p.svetlo.alpha } == 0f }; snimek("66-promitani-filmy")
        // Velký název, popis i obě řady se vejdou pod sebe a film bez vlastního obrázku má barvu plakátu.
        val hlava = na { (p.barvaFilmu.parent as ViewGroup).let { s -> (0 until s.childCount).map(s::getChildAt).first { it is LinearLayout && it.height < p.window.decorView.height / 2 } } }
        val nadpisRady = na { najdi(p.window.decorView, "Rozkoukané")!! }
        assertTrue("hlava ${misto(hlava)} končí nad řadou ${misto(nadpisRady)}", misto(hlava).bottom <= misto(nadpisRady).top && misto(hlava).top >= 0)
        assertEquals("barva podle plakátu je vidět", View.VISIBLE, na { p.barvaFilmu.visibility })
        klavesa(KeyEvent.KEYCODE_DPAD_DOWN); klavesa(KeyEvent.KEYCODE_DPAD_RIGHT); snimek("69-promitani-nove")
        klavesa(KeyEvent.KEYCODE_BACK); cekej("světlo zase svítí") { na { p.svetlo.alpha } == 1f }
        na { p.klid(true) }; cekej("v klidu zhaslo") { na { p.svetlo.alpha } == 0f }; snimek("67-promitani-klid")
        na { p.klid(false) }; cekej("a zpátky") { na { p.svetlo.alpha } == 1f }

        // OK utrhne lístek a otevře, co má. Po návratu je lístek zase celý.
        repeat(3) { klavesa(KeyEvent.KEYCODE_DPAD_RIGHT) }
        while (vybrane(p) != "Aplikace") klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        fun utrzeno() = na { (p.currentFocus as? ListekView)?.utrzeno ?: -1f }
        assertEquals(0f, utrzeno(), 0f)
        // Jednou se na obrazovku podívá, podruhé ji zavře dřív, než se stihla vykreslit (rychlé Zpět).
        var minule: android.app.Activity? = null
        for (podivaSe in listOf(true, false)) {
            // Dokud Android starou obrazovku neodklidí, hlídač by mohl vrátit ji místo nové.
            minule?.let { stara -> cekej("minulé Aplikace jsou odklizené") { na { stara.isDestroyed } } }
            val hlidac = i.addMonitor(VsechnyAplikace::class.java.name, null, false)
            fun cas(co: String) = android.util.Log.i("FukiCas", "$podivaSe $co")
            cas("OK"); klavesa(OK)
            val vse = i.waitForMonitorWithTimeout(hlidac, 10_000); assertNotNull("otevřely se Aplikace", vse); cas("vytvořené"); assertNotSame(minule, vse); minule = vse
            cekej("útržek je pryč") { utrzeno() == 1f }
            if (podivaSe) { cekej("Aplikace jsou vidět") { na { vse.hasWindowFocus() } }; cas("vidět"); SystemClock.sleep(1_200) }
            na { vse.finish() }; cas("zavřené")
            cekej("po návratu je lístek celý") { utrzeno() == 0f }; cas("lístek celý")
            cekej("a karta pryč") { na { p.rozevreni.visibility } == View.GONE }; cas("karta pryč")
            assertEquals("Aplikace", vybrane(p))
        }

        // V nastavení jde vrátit původní plocha a platí hned po návratu, na stejné otevřené ploše.
        v.promitani = false
        na { i.callActivityOnStop(p); i.callActivityOnStart(p) }
        assertEquals(View.GONE, na { p.napis.visibility }); assertEquals(View.GONE, na { p.svetlo.visibility })
        snimek("68-puvodni-plocha")
        assertEquals("i filmy jsou jako dřív", View.GONE, na { p.barvaFilmu.visibility })
        v.promitani = true
        na { i.callActivityOnStop(p); i.callActivityOnStart(p) }
        assertEquals(View.VISIBLE, na { p.napis.visibility }); assertEquals("Aplikace", na { p.napis.text })
        na { p.finish() }
        Teploty.sys = File("/sys"); sys.deleteRecursively()
    }

    /** Fuki 1. 1.: „Neumíme to obejit? Je to škoda, ztrácí to to kouzlo nového.“ Karta z lístku nesmí nikdy nechat plochu zakrytou. */
    @Test fun kartaZListkuPlochuNezakryje() {
        videa()
        val v = Volby(c); v.domaZna = true; v.listky = listOf(Listek("app", "cz.neni.takova", "Pryč", "filmy"), devet[7], devet[8])
        val p = otevri()
        fun zakryto() = na { p.rozevreni.visibility == View.VISIBLE }
        // Aplikace, která v projektoru není: karta se hned schová a ovladač funguje dál.
        klavesa(OK); cekej("po chybě je plocha odkrytá") { !zakryto() && !na { p.rozevreni.drzi } }
        // Pojistka z nepovedeného spuštění se nesmí ozvat později a zavřít kartu jiného lístku.
        val ceka = Plocha.cekaMs; Plocha.cekaMs = 400
        klavesa(OK); cekej("i podruhé") { !zakryto() && !na { p.rozevreni.drzi } }
        na { p.rozevreni.otevri(android.graphics.RectF(1f, 1f, 9f, 9f), "") {} }; SystemClock.sleep(1_500)
        assertTrue("cizí pojistka kartu nezavřela", na { p.rozevreni.drzi }); na { p.rozevreni.zhasni() }; Plocha.cekaMs = ceka
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT); assertEquals("Aplikace", vybrane(p))
        // Zpět během otevírání ho vzdá a nic se nespustí.
        val hlidac = i.addMonitor(VsechnyAplikace::class.java.name, null, true)
        var spusteno = 0
        try {
            na { p.rozevreni.otevri(android.graphics.RectF(100f, 800f, 400f, 950f), "Zkouška") { spusteno++ } }
            assertTrue("karta drží plochu", na { p.rozevreni.drzi }); assertTrue(zakryto())
            klavesa(KeyEvent.KEYCODE_DPAD_RIGHT); assertEquals("šipky pod kartou nic nemění", "Aplikace", vybrane(p))
            klavesa(KeyEvent.KEYCODE_BACK); cekej("Zpět kartu schová") { !zakryto() }; assertFalse(p.isFinishing)
            // Zrušená karta své spuštění zapomene.
            val pred = spusteno; na { p.rozevreni.otevri(android.graphics.RectF(1f, 1f, 9f, 9f), "") { spusteno += 100 }; p.rozevreni.zhasni() }; SystemClock.sleep(600)
            assertTrue("$pred → $spusteno", spusteno == pred || spusteno == pred + 100); assertFalse(zakryto())
            // OK spustí právě jednou a po návratu je plocha odkrytá a lístek celý.
            klavesa(OK); cekej("spustilo se") { hlidac.hits == 1 }; SystemClock.sleep(500); assertEquals(1, hlidac.hits)
            na { i.callActivityOnPause(p); i.callActivityOnResume(p) }
            cekej("po návratu odkryto") { !zakryto() }; assertEquals(0f, na { (p.currentFocus as ListekView).utrzeno }, 0f)
            // Původní plocha spouští rovnou, bez karty.
            v.promitani = false; na { i.callActivityOnStop(p); i.callActivityOnStart(p); i.callActivityOnResume(p) }
            klavesa(OK); assertFalse(zakryto()); cekej("i původní spouští") { hlidac.hits == 2 }
        } finally { i.removeMonitor(hlidac); na { p.finish() } }
    }

    /** Kontrola Codexu u #74: po probuzení nesmí být vidět staré teploty a pomalý program televize je nesmí zdržet. */
    @Test fun teplotyPoProbuzeniJsouCerstve() {
        videa()
        val v = Volby(c); v.domaZna = true; v.listky = listOf(devet[2], devet[8])
        val sys = File(c.cacheDir, "promitani-sys"); Teploty.sys = sys
        fun lasery(vararg t: Int) { for ((i, x) in t.withIndex()) File(sys, "class/projector/laser-projector/projector-${i + 2}-temp").run { mkdirs(); File(this, "temp").writeText("${x}000") } }
        val pust = CountDownLatch(1); val zacal = CountDownLatch(1); val dotazu = java.util.concurrent.atomic.AtomicInteger()
        Tv.zdrojProgramu = { dotazu.incrementAndGet(); zacal.countDown(); pust.await(40, TimeUnit.SECONDS); emptyList() }
        try {
            lasery(76, 77)
            val p = otevri()
            assertTrue("program ČT se stahuje a neodpovídá", zacal.await(10, TimeUnit.SECONDS))
            while (vybrane(p) != "Nastavení") klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
            fun veta() = na { "${p.veta.text}" }
            cekej("první odečet: ${veta()}") { veta() == "Lasery 76 a 77 °C" }
            na { p.klid(true) }
            lasery(60, 61)
            assertEquals("hned po probuzení staré číslo není", "", na { p.klid(false); "${p.veta.text}" })
            cekej("nový odečet: ${veta()}") { veta() == "Lasery 60 a 61 °C" }
            // Totéž po návratu z jiné obrazovky.
            na { i.callActivityOnStop(p) }; lasery(50, 51)
            assertEquals("", na { i.callActivityOnStart(p); "${p.veta.text}" })
            cekej("po návratu: ${veta()}") { veta() == "Lasery 50 a 51 °C" }
            // Žádosti o program se za zadržený dotaz neřadí: po něm přijde jeden další, ne pět.
            na { repeat(5) { p.nactiNovinky() } }; SystemClock.sleep(1_500)
            assertEquals("program ČT celou dobu neodpověděl", 1L, pust.count); assertEquals(1, dotazu.get())
            pust.countDown(); cekej("dotaz po uvolnění") { dotazu.get() == 2 }; SystemClock.sleep(700); assertEquals(2, dotazu.get())
            na { p.finish() }
        } finally { pust.countDown(); Teploty.sys = File("/sys"); sys.deleteRecursively() }
    }

    /** Fuki: „Škoda, že si nemůžu vybrat, jakou sekci mi bude ukazovat.“ */
    @Test fun vybraneRadyZPlexu() {
        videa()
        val v = Volby(c)
        v.plexKlic = "tajny-klic"
        v.plexServer = Plex.Server("stroj", "Doma", domov.adresa, null, "serverovy-klic").json()
        v.cidlo = "${domov.adresa}/teplota#klic-cidla"
        v.rady = listOf(Rada("knihovna", "3", "Pohádky"), Rada("knihovna", "9", "Rozbitá"), Rada("rozkoukane", "", "Rozkoukané"), Rada("knihovna", "4", "Dokumenty"), Rada("nove", "", "Nově přidané"))
        val p = otevri()
        cekej("řady") { na { texty(p.window.decorView) }.contains("Dokumenty") }
        val nadpisy = setOf("Pohádky", "Rozbitá", "Rozkoukané", "Dokumenty", "Nově přidané")
        assertEquals("pořadí podle Fukiho, rozbitá chybí", listOf("Pohádky", "Rozkoukané", "Dokumenty", "Nově přidané"), na { texty(p.window.decorView) }.filter { it in nadpisy })
        assertTrue(na { texty(p.window.decorView) }.contains("3,4 °C venku"))
        assertEquals("klíč teploměru jde v hlavičce", "Bearer klic-cidla", domov.opravneni)
        assertTrue(domov.cesty.toList().none { "klic-cidla" in it })
        fun videtCela() = na { val r = android.graphics.Rect(); val w = p.currentFocus!!; w.getGlobalVisibleRect(r) && r.height() >= w.height && r.top > p.window.decorView.height / 4 }
        /** Fuki: do popisu filmu byl vepsaný nadpis „4K Filmy“. */
        fun popisNekoliduje() = na {
            fun najdi(w: View, co: (String) -> Boolean): TextView? = if (w is TextView && co("${w.text}")) w else if (w is ViewGroup) (0 until w.childCount).firstNotNullOfOrNull { najdi(w.getChildAt(it), co) } else null
            val dole = najdi(p.window.decorView) { it.startsWith("Popis:") }!!.let { w -> IntArray(2).also(w::getLocationOnScreen)[1] + w.height }
            nadpisy.mapNotNull { n -> najdi(p.window.decorView) { it == n } }.filter { (it.parent as View).alpha == 1f }.forEach { w ->
                val nahore = IntArray(2).also(w::getLocationOnScreen)[1]
                assertTrue("popis končí $dole, nadpis ${w.text} začíná $nahore", nahore >= dole)
            }
        }
        for (n in 1..4) { klavesa(KeyEvent.KEYCODE_DPAD_DOWN); SystemClock.sleep(400); assertTrue("řada $n je celá vidět", videtCela()); popisNekoliduje(); if (n != 2) snimek("11-rada-$n") }
        klavesa(KeyEvent.KEYCODE_DPAD_DOWN); assertTrue("dál už nic není", videtCela())
        repeat(3) { klavesa(KeyEvent.KEYCODE_DPAD_UP) }
        SystemClock.sleep(400); assertTrue(videtCela())
        klavesa(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals("nad první řadou jsou lístky", "Plex", vybrane(p))

        // Výpadek Plexu nic ze země nesmaže.
        domov.vypadek = true
        na { i.callActivityOnStop(p); i.callActivityOnStart(p) }
        SystemClock.sleep(2_500)
        assertEquals(4, na { texty(p.window.decorView) }.count { it in nadpisy })
        na { p.finish() }
    }

    @Test fun obnovaNesaheNaVybranyFilm() {
        videa()
        val v = Volby(c)
        v.plexKlic = "tajny-klic"
        v.plexServer = Plex.Server("stroj", "Doma", domov.adresa, null, "serverovy-klic").json()
        val p = otevri()
        cekej("řady") { na { texty(p.window.decorView) }.contains("Rozkoukané") }
        fun popisky(w: View): List<String> = listOfNotNull(w.contentDescription?.toString()) + if (w is ViewGroup) (0 until w.childCount).flatMap { popisky(w.getChildAt(it)) } else emptyList()
        fun nazvy() = na { popisky(p.window.decorView) }
        domov.rozkoukane = listOf("Úplně nový film"); domov.zdrzeni = 1_500
        na { p.nactiNovinky() }
        // Odpověď je na cestě, Fuki mezitím přejde na druhý film.
        klavesa(KeyEvent.KEYCODE_DPAD_DOWN); klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        val film = na { p.currentFocus!! }
        val jmeno = vybrane(p)
        SystemClock.sleep(3_500)
        assertSame("výběr zůstal na stejném plakátu", film, na { p.currentFocus })
        assertTrue("značky se smějí doplnit, film ne", vybrane(p)!!.startsWith(jmeno!!)); assertTrue("${nazvy()}", nazvy().none { "Úplně nový" in it })
        klavesa(KeyEvent.KEYCODE_BACK)
        assertEquals("Plex", vybrane(p))
        cekej("nové řady po návratu") { nazvy().any { "Úplně nový" in it } }
        assertEquals("Plex", vybrane(p))
        na { p.finish() }
    }

    @Test fun vanoceNaPlose() {
        videa("More", "Zima")
        c.getSharedPreferences("kino", Context.MODE_PRIVATE).edit().putString("obdobi", """{"Zima":"12-01/01-06"}""").commit()
        fun scen() = Kino.pozadi(c).map { Video.popis(it.lastPathSegment!!) }
        val v = Volby(c)
        v.vanoce = true
        v.promitani = false
        Vanoce.dnes = { GregorianCalendar(2026, Calendar.JULY, 1) }; assertEquals(listOf("More"), scen())
        Vanoce.dnes = { GregorianCalendar(2026, Calendar.DECEMBER, 17, 18, 0) }; assertEquals(listOf("More", "Zima"), scen().sorted())
        v.plexKlic = "tajny-klic"
        v.plexServer = Plex.Server("stroj", "Doma", domov.adresa, null, "serverovy-klic").json()
        v.kalendar = "${domov.adresa}/panel#klic-panelu"
        v.cidlo = "${domov.adresa}/teplota#klic-cidla"
        val p = otevri()
        cekej("vánoční řada") { na { texty(p.window.decorView) }.contains("Vánoční filmy") }
        val t = na { texty(p.window.decorView) }
        assertTrue("$t", t.containsAll(listOf("Do Štědrého dne zbývá 7 dní", "Svátek má Daniel", "Zítra", "17:00  Besídka", "23:50  Rodinné kino")))
        assertTrue("klíč kalendáře nejde v adrese", domov.cesty.toList().none { "klic-panelu" in it })
        val filmy = Plex(Kino.sit(c), v).rada(Rada("vanoce", "", "Vánoční filmy")).map { it.nazev }
        assertEquals(setOf("Láska nebeská", "Sám doma", "Vánoční koleda"), filmy.toSet())
        snimek("8-vanoce")
        klavesa(KeyEvent.KEYCODE_DPAD_DOWN); klavesa(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(na { texty(p.window.decorView) }.any { "skončí v" in it })
        snimek("9-vanocni-filmy")
        klavesa(KeyEvent.KEYCODE_BACK)
        na { p.klid(true) }
        snimek("10-klid-vanoce")
        na { p.klid(false); p.finish() }
        v.vanoce = false; assertEquals(listOf("More"), scen())
    }

    /** Plocha potvrzuje právě ten pokus, kterým se po zapnutí sama otevřela. Ruční otevření cizí nezdar nesmaže. */
    @Test fun potvrzujeSeJenSamocinnePusteni() {
        videa()
        val pamet = c.getSharedPreferences("pozapnuti", Context.MODE_PRIVATE)
        Plocha.drziMs = 500
        PoZapnuti.odStartu = { 60_000 }; PoZapnuti.beh = { "prvni" }
        PoZapnuti.nastav(c, true)
        // Samočinné otevření, které se nerozběhlo: hlídač plochu nepustí, takže ji nikdo nepotvrdí.
        val hlidac = i.addMonitor(Plocha::class.java.name, null, true)
        try { assertTrue(PoZapnuti.poStartu(c)); i.waitForIdleSync(); assertEquals(1, hlidac.hits) } finally { i.removeMonitor(hlidac) }
        assertTrue(pamet.getBoolean("ceka", false))
        val p = otevri()
        SystemClock.sleep(2_000)
        assertTrue("člověk plochu otevřel sám a drží, nezdar automatiky ale platí dál", pamet.getBoolean("ceka", false))
        // Plocha je vidět dávno po svém potvrzení. Další samočinný pokus k ní dorazí jen jako nový záměr.
        PoZapnuti.beh = { "druhy" }
        assertTrue(PoZapnuti.poStartu(c))
        assertEquals("než se potvrdí, je to druhý pokus za sebou", 1, pamet.getInt("nezdaru", -1))
        cekej("pokus se potvrdí i bez nového startu plochy") { !pamet.getBoolean("ceka", true) }
        assertEquals(0, pamet.getInt("nezdaru", -1)); assertTrue(Volby(c).poZapnuti)
        na { p.finish() }
    }

    /** Plocha otevřená ručně, těsně před doběhnutím jejího časovače přijde samočinný pokus. Starý časovač ho potvrdit nesmí. */
    @Test fun staryCasovacNovyPokusNepotvrdi() {
        videa()
        val pamet = c.getSharedPreferences("pozapnuti", Context.MODE_PRIVATE)
        Plocha.drziMs = 6_000
        PoZapnuti.odStartu = { 60_000 }; PoZapnuti.beh = { "beh" }
        PoZapnuti.nastav(c, true)
        val p = otevri()
        val otevreno = SystemClock.uptimeMillis()
        // Ruční časovač doběhne nejpozději 6 s po tomhle okamžiku, časovač nového pokusu nejdřív za 8 s.
        SystemClock.sleep(2_000)
        assertTrue(PoZapnuti.poStartu(c))
        SystemClock.sleep(otevreno + 6_700 - SystemClock.uptimeMillis())
        assertTrue("starý časovač doběhl a nový pokus pořád čeká: kdyby plocha teď spadla, pojistka to započítá", pamet.getBoolean("ceka", false))
        cekej("vlastní časovač pokusu ho potvrdí") { !pamet.getBoolean("ceka", true) }
        na { p.finish() }
    }

    /**
     * Z plochy s videem do televize a zpátky. Android 6 má na video jeden dekodér: pozadí se musí zavřít dřív, než začne
     * hrát televize, a televize dřív, než se pozadí vrátí. Nikdy nesmějí hrát oba.
     */
    @Test fun plochaATelevizeSiPredajiPrehravac() {
        videa("More")
        Volby(c).tvZna = false
        val klip = File(c.cacheDir, "zkouska-tv-30.mp4").also { if (!it.exists()) Klip.vyrob(it, 30) }
        val denik = java.util.Collections.synchronizedList(ArrayList<String>())
        val hlavni = android.os.Handler(android.os.Looper.getMainLooper())
        VideoPozadi.tovarna = { _, _, u ->
            denik += "pozadí+"
            object : Prehravac {
                var zavreny = false
                override val hraje get() = !zavreny
                override val delka = 0L
                override var opakuj = false
                override var hlasitost = 0f
                override fun konec() { if (!zavreny) { zavreny = true; denik += "pozadí-" } }
            }.also { n -> hlavni.post { if (!n.zavreny) { u.pripraveno(); u.videt() } } }
        }
        Tv.zdroj = { Tv.Vysilani(Uri.fromFile(klip).toString(), chranene = false, hls = false) }
        TvObrazovka.hlas = { denik += it }
        val hlidac = i.addMonitor(TvObrazovka::class.java.name, null, false)
        try {
            /** Kolik přehrávačů žilo po každé události. */
            fun zivych(d: List<String>) = d.indices.map { n -> d.take(n + 1).sumOf { e -> (if (e.endsWith("+")) 1 else -1).toInt() } }
            val p = otevri()
            cekej("pozadí hraje: $denik") { denik.toList().let { it.lastOrNull() == "pozadí+" && zivych(it).last() == 1 } }
            SystemClock.sleep(500)
            val pred = denik.size
            repeat(8) { if (vybrane(p) != "Televize") klavesa(VPRAVO) }
            assertEquals("lístek Televize je na ploše", "Televize", vybrane(p))
            klavesa(OK)
            val tv = hlidac.waitForActivityWithTimeout(10_000) as TvObrazovka
            cekej("televize hraje: $denik") { na { tv.p?.isPlaying } == true }
            assertEquals("pozadí se zavřelo dřív, než televize začala", listOf("pozadí-", "tv+"), denik.toList().drop(pred))
            SystemClock.sleep(1_500)
            assertEquals("a nevrátilo se, dokud televize hraje", listOf("pozadí-", "tv+"), denik.toList().drop(pred))
            klavesa(ZPET)
            cekej("po návratu hraje zase pozadí: $denik") { denik.toList().lastOrNull() == "pozadí+" }
            SystemClock.sleep(1_000)
            val cele = denik.toList()
            assertEquals("televize se zavřela dřív, než se pozadí vrátilo: $cele", listOf("pozadí-", "tv+", "tv-", "pozadí+"), cele.drop(pred))
            assertTrue("nikdy nehrály dva přehrávače naráz: $cele", zivych(cele).all { it in 0..1 })
            assertEquals("výběr zůstal na lístku, ze kterého se odešlo", "Televize", vybrane(p))
            assertNotNull("pozadí opravdu hraje", na { p.video.hraje })
            na { p.finish() }
        } finally { i.removeMonitor(hlidac); Tv.zdroj = null; TvObrazovka.hlas = null; VideoPozadi.tovarna = null }
    }

    /** Po aktualizaci přibude lístek TV sám, jakmile se plocha otevře. Podruhé už ne. */
    @Test fun listekTvPribudeSPlochou() {
        videa()
        Volby(c).tvZna = false
        val p = otevri()
        cekej("lístek TV je na ploše") { Spousteni.listky(c).count { it.druh == "tv" } == 1 }
        assertEquals(listOf("Plex", "Xbox", "Televize", "Aplikace", "Nastavení"), Spousteni.listky(c).map { it.jmeno }.filter { it != "YouTube" })
        na { p.finish() }
        Volby(c).listky = Spousteni.listky(c).filter { it.druh != "tv" }
        val d = otevri()
        SystemClock.sleep(500)
        assertTrue("odebraný se nevrátil", Spousteni.listky(c).none { it.druh == "tv" })
        na { d.finish() }
    }

    @Test fun uvodJednouZaZapnuti() {
        videa()
        uvod(uzByl = false)
        Uvod.maAnimace = { false }; assertFalse(Uvod.maSeUkazat(c))
        Uvod.maAnimace = { true }
        fun ukazuje(p: Plocha) = na { texty(p.window.decorView).contains("CREATED BY") }
        Uvod.trva = 60_000
        val p = otevri()
        assertTrue(ukazuje(p))
        snimek("11-uvod")
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("úvod zmizí") { !ukazuje(p) }
        assertEquals("přeskočení nic jiného neudělá", "Plex", vybrane(p))
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT); assertNotEquals("Plex", vybrane(p))
        na { p.finish() }
        val d = otevri(); assertFalse("podruhé už ne", ukazuje(d)); na { d.finish() }
        uvod(uzByl = false)
        Uvod.trva = 3_200
        val t = otevri(); cekej("zmizí i samo") { !ukazuje(t) }
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT); assertNotEquals("první stisk už platí", "Plex", vybrane(t))
        na { t.finish() }
    }

    @Test fun domuNaOtevrenePloseVedeNaZacatek() {
        videa()
        val p = otevri()
        repeat(2) { klavesa(KeyEvent.KEYCODE_DPAD_RIGHT) }
        SystemClock.sleep(1_000)
        assertNotEquals("Plex", vybrane(p))
        c.startActivity(Intent(c, Plocha::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        cekej("první lístek") { vybrane(p) == "Plex" }
        na { p.finish() }
    }

    /** Nález z kontroly PR #12: Domů a hned Xbox (nebo Projectivy) nesmí skočit zpátky do Kina. */
    @Test fun rychlyVyberPoDomuSeNevraci() {
        fun vratiSe() = Domu.vratit(SystemClock.uptimeMillis(), Domu.stisk, Domu.spusteno)
        Domu.spusteno = 0
        Domu.stisk = SystemClock.uptimeMillis()
        assertTrue("samotné Domů Kino vrátí", vratiSe())
        Spousteni.hdmi(c, 3)
        assertFalse("HDMI hned po Domů", vratiSe())
        Domu.stisk = SystemClock.uptimeMillis()
        assertNull(Spousteni.spust(c, Listek("app", "com.android.settings", "Zkouška")))
        assertFalse("aplikace hned po Domů", vratiSe())
        Domu.stisk = SystemClock.uptimeMillis()
        assertTrue("z aplikace zase Domů", vratiSe())
        Domu.stisk = 0; Domu.spusteno = 0
        c.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        SystemClock.sleep(1_000)
    }

    @Test fun sluzbaDomuJeSpravneZapsana() {
        val m = c.getSystemService(Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager
        val s = m.installedAccessibilityServiceList.single { it.resolveInfo.serviceInfo.packageName == c.packageName }
        assertEquals(android.accessibilityservice.AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_FILTER_KEY_EVENTS, s.capabilities)
        assertEquals("sleduje jen cizí plochy, nic jiného", listOf(Kino.PROJECTIVY, HlavniPlocha.XIAOMI), s.packageNames.toList())
        assertFalse("sama se zapnout nesmí", Domu.povolena(c))
    }

    @Test fun prvniStiskVKliduJenProbudi() {
        videa()
        val p = otevri()
        na { p.klid(true) }
        snimek("6-klid")
        klavesa(KeyEvent.KEYCODE_DPAD_CENTER)
        assertFalse(na { p.vKlidu })
        assertTrue("stisk v klidu nic nespustil", na { p.hasWindowFocus() })
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertNotEquals("Plex", vybrane(p))
        na { p.finish() }
    }

    @Test fun vypadekKalendareNeniPrazdnyDen() {
        Volby(c).kalendar = "http://127.0.0.1:1/kal.ics"
        assertEquals("Kalendář teď neodpovídá", Dnes.nacti(c)!!.prazdno)
        Volby(c).kalendar = "${domov.adresa}/kal.ics"
        assertTrue(Dnes.nacti(c)!!.udalosti.isNotEmpty())
        domov.vypadek = true
        Dnes.nacti(c)!!.let { assertTrue(it.udalosti.isNotEmpty()); assertTrue(it.nadpis, it.nadpis.contains("kalendář z")) }
        domov.vypadek = false
        for (vadna in listOf("BEGIN:VCALENDAR\r\nBEGIN:VEVENT", """{"dny":[null]}""")) {
            domov.kalendar = vadna
            Dnes.nacti(c)!!.let { assertTrue("vadná odpověď nepřepíše dobrou: $vadna", it.udalosti.isNotEmpty()); assertTrue(it.nadpis, it.nadpis.contains("kalendář z")) }
        }
        domov.kalendar = null
        assertEquals("Dnes", Dnes.nacti(c)!!.nadpis)
        Volby(c).kalendar = "${domov.adresa}/jiny.ics"
        assertTrue("události z odpojeného kalendáře nesmějí zůstat", Dnes.nacti(c)!!.udalosti.isEmpty())
        Volby(c).kalendar = ""
        assertNull(Dnes.nacti(c))
    }

    @Test fun rychleOtevreniAZavreniNeniPad() {
        videa()
        repeat(4) {
            val p = otevri()
            assertEquals("Plex", vybrane(p))
            na { p.finish() }
            cekej("zavřená") { p.isDestroyed }
        }
    }

    @Test fun poTrechPadechSeOtevreNastaveni() {
        repeat(2) { assertFalse(Pojistka.spadlaOpakovane(c)); Pojistka.pad(c, "IllegalStateException v Plocha.kt:1") }
        assertTrue(Pojistka.spadlaOpakovane(c))
        assertFalse("a pak se plocha zkusí znovu", Pojistka.spadlaOpakovane(c))
        Pojistka.vporadku(c)
        repeat(2) { assertFalse(Pojistka.spadlaOpakovane(c)) }
    }

    /** Po startu projektoru může Kino ukončit systém. To není pád, zkouší se to déle. Bez konce ale ne. */
    @Test fun zabitaPlochaMaVicPokusu() {
        repeat(5) { assertFalse(Pojistka.spadlaOpakovane(c)) }
        assertTrue(Pojistka.spadlaOpakovane(c)); assertTrue(Pojistka.proc(c), Pojistka.proc(c).startsWith("Pětkrát"))
        Pojistka.vporadku(c); Pojistka.spadlaOpakovane(c); Pojistka.pad(c, "IOException v Plex.kt:7"); assertEquals("Naposledy spadla: IOException v Plex.kt:7", Pojistka.proc(c))
    }

    /** Kontrola Codexu k #67: pád televize není pád plochy. Do deníku patří, pokusy ploše neubírá. */
    @Test fun padTelevizePlosePokusyNebere() {
        assertFalse(Pojistka.spadlaOpakovane(c)); Pojistka.vporadku(c)
        Pojistka.pad(c, "IllegalStateException v TvObrazovka.kt:1")
        repeat(5) { assertFalse(Pojistka.spadlaOpakovane(c)) }
        assertTrue(Pojistka.spadlaOpakovane(c)); assertTrue(Pojistka.proc(c), Pojistka.proc(c).startsWith("Pětkrát"))
        Pojistka.pad(c, "IOException v Obrazovka.kt:1"); assertTrue("místo plochy už je nastavení", Pojistka.proc(c).startsWith("Pětkrát"))
    }

    /**
     * Fuki 28. 12.: „problém s githubem“. Hledání nové verze se po připojení zopakuje, ať původní dotaz skončí před ním,
     * nebo až po něm (kontrola Codexu k #67), a i když síť ohlásí připojení dřív, než přes ni něco projde.
     */
    @Test fun hledaniVerzeSePoPripojeniZopakuje() {
        // Kontrola Codexu k #67 podruhé: dotaz odeslaný ještě bez sítě může skončit i vypršením času nebo chybou spojení.
        for (chyba in listOf(java.net.SocketTimeoutException("timeout"), java.net.ConnectException("failed to connect to api.github.com"), java.net.UnknownHostException("Unable to resolve host"))) {
            val dotazu = java.util.concurrent.atomic.AtomicInteger(); val pust = java.util.concurrent.CountDownLatch(1)
            Aktualizace.zdroj = { if (dotazu.incrementAndGet() == 1) { pust.await(30, TimeUnit.SECONDS); throw java.io.IOException("obal", chyba) }; null }
            val o = spust(Obrazovka::class.java)
            cekej("první dotaz") { dotazu.get() == 1 }
            na { o.internet.zmena(false); o.internet.zmena(true) }
            SystemClock.sleep(2_600); assertEquals("dotaz ještě běží", 1, dotazu.get()); pust.countDown()
            cekej("${chyba.javaClass.simpleName}: zeptalo se znovu") { dotazu.get() == 2 }
            cekej("a chyba nezůstala") { na { texty(o.window.decorView) }.none { "Nepovedlo se" in it || "Hledám novou" in it } }
            // Povedlo se, dál už se neptá.
            SystemClock.sleep(5_500); assertEquals(2, dotazu.get()); na { o.finish() }
        }

        val dotazu = java.util.concurrent.atomic.AtomicInteger(); val sit = java.util.concurrent.atomic.AtomicBoolean(); val pust = java.util.concurrent.CountDownLatch(1)
        Aktualizace.zdroj = {
            dotazu.incrementAndGet(); val mam = sit.get()
            pust.await(30, TimeUnit.SECONDS)
            if (!mam) throw java.io.IOException("obal", java.net.UnknownHostException("Unable to resolve host \"api.github.com\""))
            null
        }
        val o = spust(Obrazovka::class.java)
        fun hlaska() = na { texty(o.window.decorView) }.any { "projektor teď není na internetu" in it }
        cekej("první dotaz") { dotazu.get() == 1 }
        na { o.internet.zmena(false); o.internet.zmena(true) }; sit.set(true)
        SystemClock.sleep(2_600); assertEquals("dotaz ještě běží, druhý čeká", 1, dotazu.get())
        pust.countDown()
        cekej("zeptalo se znovu") { dotazu.get() == 2 }; cekej("a chyba zmizela") { !hlaska() }

        // Dotaz skončil dřív, než se projektor připojil.
        sit.set(false); na { o.internet.zmena(false); o.internet.zmena(true) }
        cekej("zase bez internetu") { hlaska() }
        sit.set(true); na { o.internet.zmena(false); o.internet.zmena(true) }
        cekej("připojil se") { !hlaska() }

        // Připojit Wi-Fi šel Fuki do nastavení projektoru. Změnu sítě tahle obrazovka mezitím neviděla.
        sit.set(false); na { o.internet.zmena(false); o.internet.zmena(true) }
        cekej("a zase ne") { hlaska() }
        val jinam = spust(TeplotyObrazovka::class.java); cekej("nastavení je pryč z plátna") { Vpredu.obrazovka == TeplotyObrazovka::class.java }
        SystemClock.sleep(1_000); val pred = dotazu.get(); SystemClock.sleep(5_500); assertEquals("mimo plátno se neptá", pred, dotazu.get())
        sit.set(true); na { jinam.finish() }
        cekej("po návratu chyba nezůstala") { dotazu.get() > pred && !hlaska() }
        na { o.finish() }
    }

    /** Kontrola Codexu k #66: ruční zkouška nesmí za nefunkční cestu tiše poslat jinou, jinak by Fuki odinstaloval Projectivy. */
    @Test fun zkouskaHdmiJdeJenVybranouCestou() {
        val v = Volby(c); val zkouselo = ArrayList<Int>()
        // Přehrávač Xiaomi, který umí jen druhé číslování (HDMI 3 = 27).
        val projektor = object : android.content.ContextWrapper(c) {
            override fun startActivity(z: Intent) { val n = z.getIntExtra("input", 0); zkouselo += n; if (n != 27) throw android.content.ActivityNotFoundException() }
        }
        try {
            v.hdmiCesta = "xiaomi"; Spousteni.posledni = Listek("app", "com.plexapp.android", "Plex")
            val chyba = Spousteni.zkusHdmi(projektor, 3)
            assertTrue("$chyba", chyba.orEmpty().contains("přehrávač Xiaomi")); assertEquals(listOf(25), zkouselo); assertEquals("nikam se neodešlo", 0L, Domu.spusteno); assertFalse(HlavniPlocha.venku(c))
            zkouselo.clear(); assertNull("lístek zálohu mít má", Spousteni.hdmi(projektor, 3)); assertEquals(listOf(25, 27), zkouselo)
            zkouselo.clear(); v.hdmiCesta = "xiaomi25"
            assertNull(Spousteni.zkusHdmi(projektor, 3)); assertEquals(listOf(27), zkouselo)
            // Štítek a panel poznají vstup, i když se předtím hrál Plex.
            assertEquals("hdmi", Panel.kdeJsem(Spousteni.posledni, Domu.spusteno, null)?.druh); assertEquals("3", Spousteni.posledni?.cil)
            assertTrue(Zaznam.precti(c).toString(), Zaznam.precti(c).last().endsWith("zkouška HDMI 3, přehrávač Xiaomi, druhé číslování: otevřelo se"))
            v.hdmiCesta = "projectivy"; assertTrue(Spousteni.zkusHdmi(projektor, 3).orEmpty().contains("v projektoru není"))
        } finally { v.hdmiCesta = ""; Domu.spusteno = 0; HlavniPlocha.venku(c, false) }
    }

    /** Kontrola Codexu k #66: nová verze se doinstaluje, když už Fuki hraje. Plocha se přes hru neotevře. */
    @Test fun novaVerzeNeprekryjeHru() {
        val plocha = i.addMonitor(Plocha::class.java.name, null, true)
        fun nova(): Int { val pred = plocha.hits; na { PoInstalaci().onReceive(c, Intent(Intent.ACTION_MY_PACKAGE_REPLACED)) }; return plocha.hits - pred }
        try {
            assertEquals("Kino není hlavní plochou", 0, nova())
            HlavniPlocha.nastav(c, true); assertEquals("instaloval z Kina", 1, nova())
            assertNull(Spousteni.system(c, Intent(android.provider.Settings.ACTION_SETTINGS)))
            // Nový proces: v paměti nezbylo nic.
            Domu.spusteno = 0; assertEquals("pustil si něco jiného", 0, nova())
            val o = spust(Obrazovka::class.java); cekej("vrátil se do Kina") { !HlavniPlocha.venku(c) }; na { o.finish() }
            assertEquals(1, nova())
        } finally { i.removeMonitor(plocha); HlavniPlocha.nastav(c, false); PoZapnuti.nastav(c, false); Domu.spusteno = 0 }
    }

    /** Kontrola Codexu k #66: návrat po startu a návrat přes službu Domů mají dohromady tři pokusy za půl minuty, ne každý tři. */
    @Test fun obaNavratyMajiJednuPojistku() {
        val plocha = i.addMonitor(Plocha::class.java.name, null, true)
        val sluzba = na { Domu() }
        android.content.ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java).apply { isAccessible = true }.invoke(sluzba, c)
        var odStartu = 20_000L
        fun presSluzbu() = na {
            @Suppress("DEPRECATION") sluzba.onAccessibilityEvent(android.view.accessibility.AccessibilityEvent.obtain(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply {
                packageName = Kino.PROJECTIVY; className = "com.spocky.projengmenu.ui.home.MainActivity" })
        }
        fun poStartu(mezitim: () -> Unit = {}) { na { HlavniPlocha.prekryto(c) { odStartu } }; mezitim(); SystemClock.sleep(1_400); i.waitForIdleSync() }
        try {
            // Samočinné otevření po zapnutí má vlastní zkoušku, tady by se do návratů pletlo.
            PoZapnuti.odStartu = { 60 * 60_000 }
            HlavniPlocha.nastav(c, true); na { Vpredu.obrazovka = null }; Domu.stisk = 0
            presSluzbu(); assertEquals(1, plocha.hits); poStartu(); assertEquals(2, plocha.hits); presSluzbu(); assertEquals(3, plocha.hits)
            poStartu(); assertEquals("dohromady už dost", 3, plocha.hits); presSluzbu(); assertEquals(3, plocha.hits)

            HlavniPlocha.navraty = HlavniPlocha.Navraty()
            poStartu { odStartu = 121_000 }; assertEquals("mezitím uplynuly dvě minuty", 3, plocha.hits); odStartu = 20_000
            poStartu { HlavniPlocha.nastav(c, false) }; assertEquals("mezitím ji Fuki vypnul", 3, plocha.hits)
        } finally { i.removeMonitor(plocha); HlavniPlocha.nastav(c, false); PoZapnuti.nastav(c, false); HlavniPlocha.navraty = HlavniPlocha.Navraty() }
    }

    /** Fuki 28. 12.: „Neskončilo to na plochu, ale do nastavení.“ Ikona Fuki Kino vede do nastavení, dokud Kino není hlavní plochou. */
    @Test fun ikonaKinaVedeNaPlochuKdyzJeHlavni() {
        videa()
        val ikona = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER).setClass(c, Obrazovka::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val plocha = i.addMonitor(Plocha::class.java.name, null, false)
        try {
            assertFalse("dokud Kino není hlavní plochou", HlavniPlocha.radsiPlochu(c, ikona, false, 5_000))
            HlavniPlocha.nastav(c, true)
            assertTrue("ikona kdykoli", HlavniPlocha.radsiPlochu(c, ikona, false, 3_600_000))
            val holy = Intent(c, Obrazovka::class.java)
            assertTrue("po startu projektoru i bez ikony", HlavniPlocha.radsiPlochu(c, holy, false, 20_000)); assertFalse("později ji někdo chtěl", HlavniPlocha.radsiPlochu(c, holy, false, 3_600_000))
            assertFalse("z Kina se do nastavení dá dostat pořád", HlavniPlocha.radsiPlochu(c, holy, true, 20_000)); assertFalse(HlavniPlocha.radsiPlochu(c, ikona, true, 20_000))
            // Odesílá zkušební aplikace, ne Kino: jako kdyby ikonu otevřel projektor.
            i.context.startActivity(ikona)
            val p = i.waitForMonitorWithTimeout(plocha, 15_000); assertNotNull("otevřela se plocha", p)
            cekej("a zůstala vepředu") { Vpredu.obrazovka == Plocha::class.java }
            assertTrue(Zaznam.precti(c).toString(), Zaznam.precti(c).any { "nastavení, otevírá" in it })
            na { p!!.finish() }
        } finally { i.removeMonitor(plocha); HlavniPlocha.nastav(c, false); PoZapnuti.nastav(c, false) }
    }

    /** Android při startu projektoru plochu znovu vytvoří, když se změní nastavení systému. Nová nesmí zavřít sama sebe. */
    @Test fun znovuVytvorenaPlochaZustane() {
        videa()
        val p = otevri()
        na { p.recreate() }
        cekej("stará je pryč") { p.isDestroyed }
        var q: Plocha? = null
        cekej("vytvořila se znovu") {
            na { q = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).filterIsInstance<Plocha>().firstOrNull { it !== p } }
            q != null
        }
        SystemClock.sleep(3_000)
        assertFalse("nová se nezavřela", q!!.isFinishing || q!!.isDestroyed); assertEquals(Plocha::class.java, Vpredu.obrazovka)
        na { q!!.finish() }
    }

    /** Kino naběhne dřív než Wi-Fi. Jak se projektor připojí, řekne si o data hned. */
    @Test fun poPripojeniKInternetuSeNacteHned() {
        var kolik = 0
        val n = Internet(c) { kolik++ }
        n.zmena(true); assertEquals("byl i předtím", 0, kolik)
        n.zmena(false); assertEquals(0, kolik); n.zmena(true); assertEquals(1, kolik); n.zmena(true); assertEquals("jednou", 1, kolik)
        assertEquals("Nepovedlo se: projektor teď není na internetu", Kino.nepovedlo(java.io.IOException("x", java.net.UnknownHostException("api.github.com"))))
        assertEquals("Nepovedlo se: jiná", Kino.nepovedlo(java.io.IOException("jiná")))
    }

    @Test fun scenyPodleKarty() {
        videa("More", "Kinosal", "Tunel")
        karty("complexappandroid" to "Kinosal", "hdmi3" to "Tunel", "neco" to "Neexistuje")
        fun jmeno(u: Uri?) = u?.let { Video.popis(it.lastPathSegment!!) }
        assertEquals("Kinosal", jmeno(Kino.scena(c, "com.plexapp.android", "Plex")))
        assertEquals("Tunel", jmeno(Kino.scena(c, null, "HDMI 3")))
        assertNull(Kino.scena(c, "neco")); assertNull(Kino.scena(c, "cizi.aplikace", "Cizí"))
        assertEquals("běžně se střídají jen ostatní", listOf("More"), Kino.pozadi(c).map(::jmeno))
        Volby(c).podleKarty = false
        assertEquals(3, Kino.pozadi(c).size)
    }

    /** Stejnou cestou, jakou se ptá Projectivy: přes službu z manifestu. */
    @Test fun projectivyDostaneVideoPodleKarty() {
        videa("More", "Kinosal", "Tunel")
        karty("complexappandroid" to "Kinosal", "hdmi3" to "Tunel")
        val hotovo = CountDownLatch(1)
        var s: IWallpaperProviderService? = null
        val spojeni = object : ServiceConnection {
            override fun onServiceConnected(n: ComponentName, b: IBinder) { s = IWallpaperProviderService.Stub.asInterface(b); hotovo.countDown() }
            override fun onServiceDisconnected(n: ComponentName) = Unit
        }
        assertTrue(c.bindService(Intent("tv.projectivy.plugin.WALLPAPER_PROVIDER").setPackage(c.packageName), spojeni, Context.BIND_AUTO_CREATE))
        assertTrue(hotovo.await(10, TimeUnit.SECONDS))
        fun ptej(e: Event) = s!!.getWallpapers(e).map { it.title }
        assertEquals("běžně jen videa, která nepatří ke kartám", listOf("More"), ptej(Event.TimeElapsed))
        assertEquals(listOf("Kinosal"), ptej(Event.CardFocused(title = "Plex", packageName = "com.plexapp.android")))
        assertEquals("stejná karta nic nemění", emptyList<String>(), ptej(Event.CardFocused(title = "Plex", packageName = "com.plexapp.android")))
        assertEquals(listOf("Tunel"), ptej(Event.CardFocused(title = "HDMI 3")))
        val vsechna = Seznam(Kino.slozka(c)).hraje().map { it.name }
        Seznam(Kino.slozka(c)).apply { uloz(hraje().map { it.name }.filter { "More" in it }); predej(); predej(); uklid() }
        assertEquals("obě předaná videa ke kartám úklid nechal", 3, Seznam(Kino.slozka(c)).videa().size)
        Seznam(Kino.slozka(c)).uloz(vsechna)
        assertEquals("cizí karta vrátí běžné video", listOf("More"), ptej(Event.CardFocused(title = "Cizí", packageName = "cizi.aplikace")))
        assertEquals("a dál už nic nemění", emptyList<String>(), ptej(Event.CardFocused(title = "Jiná", packageName = "jina.aplikace")))
        Volby(c).podleKarty = false
        assertEquals("vypnuto", emptyList<String>(), ptej(Event.CardFocused(title = "HDMI 3")))
        assertEquals(3, ptej(Event.TimeElapsed).size)
        c.unbindService(spojeni)
    }

    private fun klip() { val s = Kino.slozka(c).apply { mkdirs() }; Klip.vyrob(File(s, "Klip.000000000000.mp4"), 2); Seznam(s).uloz(listOf("Klip.000000000000.mp4")) }

    /** Fuki: „Zlepšení loop u videí“. Dvouvteřinové video se musí opakovat, aniž by se obraz zastavil. */
    @Test fun opakovaniSeNezasekne() {
        klip()
        val p = otevri()
        cekej("video hraje") { na { p.video.hraje } != null }
        assertTrue("${na { p.video.prehravac }}", na { p.video.prehravac } is PlynulyPrehravac)
        val h = na { p.video.prehravac } as PlynulyPrehravac
        val kdy = java.util.Collections.synchronizedList(ArrayList<Long>())
        SystemClock.sleep(2_000)
        na { h.naSnimek = { kdy += it } }
        SystemClock.sleep(9_000)
        val t = synchronized(kdy) { kdy.toList() }
        val mezery = t.zipWithNext { a, b -> (b - a) / 1_000_000 }
        android.util.Log.w("FukiKino", "smycka: ${t.size} snimku, nejdelsi mezery ${mezery.sortedDescending().take(6)} ms")
        assertTrue("snímků ${t.size}", t.size > 100)
        assertTrue("mezery ${mezery.sortedDescending().take(6)}", mezery.max() < 250)
        assertTrue("se zvukem", na { h.maZvuk })
        val o = na { h.rozdil() }; assertTrue("zvuk je od obrazu $o ms", o in -500..500)
        assertSame("pořád tentýž přehrávač", h as Any, na { p.video.prehravac })
        na { p.finish() }
    }

    // ---- nálezy z kontroly PR #23: náhradní přehrávače, které se chovají, jak zkouška potřebuje ----

    private class Nahradni(val video: String, val plynuly: Boolean, val u: Prehravac.Udalosti) : Prehravac {
        var zavreny = false
        override val hraje get() = !zavreny
        override val delka = 0L
        override var opakuj = false
        override var hlasitost = 0f
        override fun konec() { zavreny = true }
    }
    /** [co] říká, jak se přehrávač daného videa zachová hned po otevření. */
    private fun nahradni(co: (Nahradni) -> Unit): MutableList<Nahradni> {
        val vse = java.util.Collections.synchronizedList(ArrayList<Nahradni>())
        val hlavni = android.os.Handler(android.os.Looper.getMainLooper())
        VideoPozadi.tovarna = { v, plynuly, u -> Nahradni(Video.popis(v.lastPathSegment!!), plynuly, u).also { n -> vse += n; hlavni.post { if (!n.zavreny) co(n) } } }
        return vse
    }
    private fun hraje(p: Plocha) = na { (p.video.prehravac as? Nahradni)?.video }

    @Test fun mlciciPrehravacNenechaCerno() {
        videa("More", "Dest")
        Volby(c).stridani = 0
        VideoPozadi.snimekMs = 1_200
        val vse = nahradni { if (it.video == "Dest") { it.u.pripraveno(); it.u.videt() } }
        val p = otevri()
        cekej("po dvou mlčících pokusech hraje druhé video, je ${vse.map { it.video }}") { hraje(p) == "Dest" }
        assertEquals("plynulý, základní, pak další video", listOf("More" to true, "More" to false, "Dest" to true), vse.map { it.video to it.plynuly })
        val dest = na { p.video.prehravac }
        // Opožděná hlášení zavřených přehrávačů.
        na { vse[0].u.chyba(false); vse[1].u.chyba(true); vse[1].u.videt(); vse[0].u.dohralo() }
        SystemClock.sleep(2_500)
        assertSame("druhé video hraje dál", dest, na { p.video.prehravac }); assertEquals(3, vse.size)
        na { p.finish() }
    }

    @Test fun opakovanePadyPrejdouNaDalsiVideo() {
        videa("More", "Dest")
        Volby(c).stridani = 0
        VideoPozadi.restartMs = 250
        for (poSnimku in listOf(true, false)) {
            val vse = nahradni { if (it.video == "Dest") { it.u.pripraveno(); it.u.videt() } else { if (poSnimku) { it.u.pripraveno(); it.u.videt() }; it.u.chyba(true) } }
            val p = otevri()
            cekej("po pádech hraje druhé video (po snímku: $poSnimku), je ${vse.map { it.video }}") { hraje(p) == "Dest" }
            assertEquals("první pokus a tři další, po snímku: $poSnimku", 4, vse.count { it.video == "More" })
            na { p.finish() }; cekej("zavřená") { p.isDestroyed }
        }
    }

    @Test fun odlozenyPokusNepustiOdebraneVideo() {
        videa("More")
        VideoPozadi.restartMs = 1_500
        val vse = nahradni { it.u.chyba(true) }
        val p = otevri()
        cekej("první pád") { vse.size == 1 && na { p.video.prehravac == null } }
        na { p.video.nastav(emptyList()) }
        SystemClock.sleep(3_000)
        assertEquals("žádný další přehrávač nevznikl", 1, vse.size); assertNull(na { p.video.prehravac })
        na { p.finish() }
    }

    /** Nález z druhého kola kontroly PR #23: video vybrané přes lístek se po odebrání nesmí vrátit při probuzení ani s novým plátnem. */
    @Test fun probuzeniNepustiOdebraneVideoListku() {
        videa("More")
        val vse = nahradni { it.u.pripraveno(); it.u.videt() }
        val p = otevri()
        val a = Kino.naPlochu(c).first()
        // Jednou se zhasne hned (přechod do tmy se nedokončí), podruhé až po něm.
        for (hned in listOf(true, false)) {
            na { p.video.nastav(listOf(a)) }
            cekej("hraje, hned: $hned") { hraje(p) == "More" }
            na { p.video.scena(a); p.video.nastav(emptyList()); if (hned) p.video.stoji = true }
            SystemClock.sleep(800)
            na { p.video.stoji = true }
            val pred = vse.size
            na { p.video.stoji = false }
            SystemClock.sleep(1_500)
            assertEquals("probuzení nic nevytvořilo, hned: $hned", pred, vse.size); assertNull(na { p.video.prehravac })
            na { p.video.surfaceCreated(p.video.platno.holder) }
            SystemClock.sleep(500)
            assertEquals("nové plátno taky ne, hned: $hned", pred, vse.size); assertNull(na { p.video.prehravac })
        }
        na { p.finish() }
    }

    /** Fuki: „Ať furt nejede jen video do nekonečna na pozadí.“ */
    @Test fun poDlouheDobeZhasne() {
        klip()
        val v = Volby(c)
        v.klid = 3; v.zhasnout = 10
        Plocha.minuta = 500
        val p = otevri()
        cekej("nejdřív klid") { na { p.vKlidu } }; assertFalse(na { p.zhasnuto }); cekej("video v klidu hraje") { na { p.video.hraje } != null }
        cekej("pak tma a video stojí") { na { p.zhasnuto && p.video.prehravac == null } }
        Plocha.minuta = 60_000
        snimek("35-zhasnuto")
        // Obnova seznamu videí na pozadí video nepustí.
        na { p.nactiNovinky() }; SystemClock.sleep(2_000); assertNull(na { p.video.prehravac })
        // Nález z kontroly PR #23: odchod ze zhasnuté plochy nesmí video na chvíli pustit.
        na { i.callActivityOnStop(p) }; SystemClock.sleep(1_500); assertNull("po odchodu nehraje", na { p.video.prehravac })
        na { i.callActivityOnStart(p) }; cekej("po návratu hraje") { na { p.video.hraje } != null }
        na { p.zhasni(true) }; cekej("znovu zhasnuto") { na { p.video.prehravac == null } }
        klavesa(OK)
        assertFalse(na { p.zhasnuto }); assertFalse(na { p.vKlidu }); assertTrue("první stisk jen probudí", na { p.hasWindowFocus() })
        cekej("video zase hraje") { na { p.video.hraje } != null }
        klavesa(VPRAVO); assertNotEquals("Plex", vybrane(p))
        na { p.zhasni(true) }; SystemClock.sleep(500); na { p.zhasni(false) }; SystemClock.sleep(3_500)
        assertNotNull("rychlé probuzení video nezastaví", na { p.video.prehravac })
        na { p.finish() }
        assertEquals("bez nastavení po půl hodině", 30, Volby(c).apply { c.getSharedPreferences("volby", Context.MODE_PRIVATE).edit().remove("zhasnout").commit() }.zhasnout)
    }

    /** Fuki: „Proč nejde zvuk u filmu“. */
    @Test fun zvukVidei() {
        klip()
        val p = otevri()
        fun hlasitost() = na { p.video.prehravac?.hlasitost }
        cekej("zvuk naplno") { na { (p.video.prehravac as? PlynulyPrehravac)?.maZvuk } == true && hlasitost() == 1f }
        na { p.klid(true) }; cekej("v klidu ticho") { hlasitost() == 0f }
        na { p.klid(false) }; cekej("po probuzení zase") { hlasitost() == 1f }
        Volby(c).zvuk = 30
        na { i.callActivityOnStop(p); i.callActivityOnStart(p) }; cekej("potichu") { hlasitost() == .3f }
        Volby(c).zvuk = 0
        na { i.callActivityOnStop(p); i.callActivityOnStart(p) }
        cekej("vypnutý zvuk se ani nečte") { na { (p.video.prehravac as? PlynulyPrehravac)?.let { it.hraje && !it.maZvuk } } == true }
        Volby(c).zvuk = 100; Volby(c).plynule = false
        na { i.callActivityOnStop(p); i.callActivityOnStart(p) }
        cekej("základní přehrávač") { na { p.video.prehravac is ZakladniPrehravac && p.video.hraje != null } }
        // V emulátoru Androidu 6 systémový přehrávač padá v grafickém ovladači (goldfish_dma_write), tam se opakování zkusit nedá.
        if (android.os.Build.VERSION.SDK_INT > 23) {
            val zakladni = na { p.video.prehravac }
            SystemClock.sleep(5_000)
            assertNotNull("základní taky opakuje", na { p.video.hraje }); assertSame("a je to pořád on", zakladni, na { p.video.prehravac })
        }
        na { p.finish() }
    }

    /** Skutečné úložiště Androidu, skutečné povolení. */
    @Test fun vlastniVideaZUloziste() {
        fun prikaz(p: String) { i.uiAutomation.executeShellCommand(p).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() } }
        val koren = android.os.Environment.getExternalStorageDirectory().path
        prikaz("pm grant ${c.packageName} android.permission.READ_EXTERNAL_STORAGE")
        prikaz("mkdir -p /sdcard/Movies/FukiZkouska")
        for (j in listOf("Jedna", "Dve")) prikaz("dd if=/dev/zero of=/sdcard/Movies/FukiZkouska/$j.mp4 bs=1024 count=50")
        val t = Telefon(c, Pocasi(Kino.sit(c), domov.adresa, domov.adresa)) {}
        try {
            val p = Prohlizec(t.mistni)
            val o = p.zeptej("""{"co":"videa"}""")
            assertTrue("$o", o.getBoolean("povoleno"))
            val s = o.getJSONArray("slozky").let { k -> (0 until k.length()).map { k.getJSONObject(it) } }.single { it.getString("cesta").endsWith("Movies/FukiZkouska") }
            assertEquals(2, s.getInt("pocet"))
            assertTrue("jinam ukázat nejde", p.zeptej("""{"co":"uloz","data":{"vlastni":"/data/data/${c.packageName}"}}""").has("chyba"))
            assertFalse(p.zeptej("""{"co":"uloz","data":{"vlastni":"${s.getString("cesta")}"}}""").has("chyba"))
            videa("More", "Dest", "Tunel")
            assertEquals(listOf("More", "Dve", "Dest", "Jedna", "Tunel"), Kino.naPlochu(c).map { Video.popis(it.lastPathSegment!!) })
            assertEquals("Projectivy vlastní videa nedostane", 3, Kino.predej(c).size)
        } finally { t.konec(); prikaz("rm -r $koren/Movies/FukiZkouska"); prikaz("rm -r /sdcard/Movies/FukiZkouska") }
        assertEquals("složka zmizela, ostatní hrají dál", 3, Kino.naPlochu(c).size)
    }

    @Test fun stridaniVeVterinach() {
        val p = c.getSharedPreferences("volby", Context.MODE_PRIVATE)
        assertEquals("bez nastavení 5 minut", 300, Volby(c).stridani)
        p.edit().putInt("stridani", 10).commit(); assertEquals("starší verze ukládala minuty", 600, Volby(c).stridani)
        p.edit().putInt("stridani", 0).commit(); assertEquals("až dohrají", 0, Volby(c).stridani)
        for ((dej, ma) in listOf(10 to 10, 20 to 20, 0 to 0, 1 to 5, 99_999 to 3_600, -3 to 0)) { Volby(c).stridani = dej; assertEquals(ma, Volby(c).stridani) }
    }

    @Test fun hdmiMaVzdyckyNejakouCestu() {
        for (n in 1..4) assertTrue(Spousteni.cestyHdmi(c, n).isNotEmpty())
        assertEquals("V emulátoru HDMI není, ale nic nespadne", "Vstup HDMI 3 se nepovedlo otevřít", Spousteni.hdmi(c, 3))
        assertNotNull(Spousteni.aplikaci(c, "neni.tu"))
    }

    private fun http(url: String, telo: String? = null): Pair<Int, String> {
        val s = URL(url).openConnection() as HttpURLConnection
        s.connectTimeout = 8_000; s.readTimeout = 8_000
        if (telo != null) { s.requestMethod = "POST"; s.doOutput = true; s.outputStream.use { it.write(telo.toByteArray()) } }
        val k = s.responseCode
        return k to ((if (k < 400) s.inputStream else s.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "")
    }

    /** Telefon: totéž, co dělá assets/telefon.html. */
    private class Prohlizec(mistni: String) {
        val adresa = mistni.substringBefore('#')
        val sifra = Sifra(Base64.decode(mistni.substringAfter('#'), Base64.URL_SAFE))
        fun zavri(dotaz: String) = sifra.zavri("dotaz", dotaz)
        fun otevri(zavreny: String, odpoved: String) = JSONObject(sifra.otevri("odpoved " + zavreny.take(16), odpoved))
    }
    /** Hned po zavření i za chvíli. Viset bez odpovědi (SocketTimeoutException) telefon taky nesmí. */
    private fun neodpovida(p: Prohlizec) = repeat(20) {
        try { http(p.adresa); fail("po odchodu nesmí odpovídat") } catch (e: java.net.SocketTimeoutException) { throw AssertionError("telefon visí", e) } catch (e: java.io.IOException) { /* správně */ }
        SystemClock.sleep(20)
    }
    private fun Prohlizec.zeptej(dotaz: String): JSONObject { val z = zavri(dotaz); val (k, o) = http(adresa, z); assertEquals(200, k); return otevri(z, o) }

    @Test fun nastaveniZTelefonu() {
        val ulozeno = AtomicInteger()
        val t = Telefon(c, Pocasi(Kino.sit(c), domov.adresa, domov.adresa)) { ulozeno.incrementAndGet() }
        val p = Prohlizec(t.mistni)
        val koren = p.adresa.substringBeforeLast('/').substringBeforeLast('/')
        assertEquals(404, http("$koren/").first)
        assertEquals(404, http("$koren/000000000000/").first)
        assertTrue(http(p.adresa).second.contains("<title>Fuki Kino</title>"))
        assertTrue(http("${p.adresa}sifra.js").second.contains("var Sifra="))
        assertEquals(listOf("Plex", "Xbox", "Aplikace", "Nastavení"), Spousteni.vychozi(emptyList()).map { it.jmeno })
        Volby(c).apply { kalendar = "https://tajny.example/abc.ics"; plexKlic = "plexovy-klic" }
        val stav = p.zeptej("""{"co":"stav"}""")
        assertFalse("odkaz ani klíč se nesmí vracet", "tajny.example" in "$stav" || "plexovy-klic" in "$stav")
        assertTrue(stav.getBoolean("kalendar"))
        assertTrue("${p.zeptej("""{"co":"mesto","q":"Brno"}""")}".contains("49.19"))

        Volby(c).plexKlic = ""
        assertFalse(p.zeptej("""{"co":"plex"}""").getBoolean("prihlasen"))
        Volby(c).plexKlic = "plexovy-klic"
        val po = p.zeptej("""{"co":"uloz","data":{"rady":[{"druh":"knihovna","klic":"3","jmeno":"Pohádky"}],"cidlo":"https://doma.example/t#tajny-klic","listky":[{"druh":"hdmi","cil":"3","jmeno":"Xbox Dětský","obrazek":"xbox"}],"mesto":"Brno","poloha":"49.19522,16.60796","stridani":10,"kalendar":"webcal://muj.example/k.ics"}}""")
        assertFalse("$po", po.has("chyba"))
        assertEquals(1, ulozeno.get())
        Volby(c).apply { assertEquals("https://muj.example/k.ics", kalendar); assertEquals(10, stridani); assertEquals("49.19522,16.60796", poloha); assertEquals("Xbox Dětský", listky.single().jmeno); assertEquals("Pohádky", rady.single().jmeno); assertEquals("https://doma.example/t#tajny-klic", cidlo) }
        assertTrue(po.getBoolean("cidlo")); assertFalse("tajny-klic" in "$po")
        Volby(c).plexServer = Plex.Server("stroj", "Doma", domov.adresa, null, "serverovy-klic").json()
        assertEquals("jen filmy a seriály", listOf("Pohádky", "Dokumenty"), p.zeptej("""{"co":"plex"}""").getJSONArray("knihovny").let { k -> (0 until k.length()).map { k.getJSONObject(it).getString("jmeno") } })
        assertEquals("co stránka neposlala, zůstává", "plexovy-klic", Volby(c).plexKlic)
        for (spatne in listOf("""{"kalendar":"http://nezabezpecene.example"}""", """{"listky":[]}""", """{"listky":[${(1..13).joinToString(",") { """{"druh":"app","cil":"cz.priklad.a$it","jmeno":"A$it"}""" }}]}""", """{"rady":[]}""", """{"cidlo":"http://x"}""", """{"mesto":"x","poloha":"nesmysl"}""")) assertTrue(spatne, p.zeptej("""{"co":"uloz","data":$spatne}""").has("chyba"))
        assertEquals("třináct lístků se odmítlo celé, nic se neořízlo", "Xbox Dětský", Volby(c).listky.single().jmeno)
        // Dva lístky na jeden vstup HDMI telefon neuloží a řekne proč. Žádný lístek se potichu neodebere.
        val dvojice = p.zeptej("""{"co":"uloz","data":{"listky":[{"druh":"hdmi","cil":"1","jmeno":"Xbox Dětský","obrazek":"xbox"},{"druh":"hdmi","cil":"1","jmeno":"HDMI 1","obrazek":"hdmi1"}]}}""")
        assertTrue("$dvojice", "Vstup HDMI 1 už má jiný lístek" in dvojice.optString("chyba"))
        assertEquals(Listek("hdmi", "3", "Xbox Dětský", "xbox"), Volby(c).listky.single())
        val ctvrty = p.zeptej("""{"co":"uloz","data":{"listky":[{"druh":"hdmi","cil":"4","jmeno":"Xbox Dětský","obrazek":"xbox"}]}}""")
        assertTrue("$ctvrty", "jen HDMI 1 až 3" in ctvrty.optString("chyba"))
        assertEquals("čtvrtý vstup projektor nemá, lístek zůstal na trojce", "3", Volby(c).listky.single().cil)
        assertEquals(413, http(p.adresa, "x".repeat(70_000)).first)
        assertEquals(1, ulozeno.get())
        // Plná plocha, jeden lístek pryč, místo něj Doma: uloží se všech dvanáct a Doma se už sám nenabízí.
        val dvanact = (2..12).map { Listek("app", "cz.priklad.a$it", "A$it") } + Doma.LISTEK
        assertFalse(p.zeptej("""{"co":"uloz","data":{"listky":${org.json.JSONArray(dvanact.map { it.json() })}}}""").has("chyba"))
        assertEquals(dvanact, Volby(c).listky); assertTrue(Volby(c).domaZna)
        assertEquals(2, ulozeno.get())
        t.konec()
        neodpovida(p)
    }

    /** Nález z kontroly PR #9: kdo v síti jen poslouchá, nesmí vidět odkaz na kalendář ani nic poslat. */
    @Test fun poSitiJdeJenZasifrovanyObsah() {
        val ulozeno = AtomicInteger()
        val t = Telefon(c, Pocasi(Kino.sit(c), domov.adresa, domov.adresa)) { ulozeno.incrementAndGet() }
        val p = Prohlizec(t.mistni)
        val z = p.zavri("""{"co":"uloz","data":{"kalendar":"https://tajny.example/k.ics"}}""")
        val (_, odpoved) = http(p.adresa, z)
        for (x in listOf(z, odpoved)) for (tajne in listOf("tajny", "kalendar", "listky")) assertFalse(tajne in x || tajne in String(Base64.decode(x, 0), Charsets.ISO_8859_1))
        assertEquals("zachycený dotaz podruhé neprojde", 403, http(p.adresa, z).first)
        for (x in listOf(" $z", z.take(3) + "\n" + z.drop(3), z.take(9) + " " + z.drop(9))) assertEquals("ani jinak zapsaný", 403, http(p.adresa, x).first)
        assertEquals("nezašifrovaný", 403, http(p.adresa, """{"co":"uloz","data":{"stridani":1}}""").first)
        assertEquals("cizí klíč", 403, http(p.adresa, Sifra(Sifra.nahoda(16)).zavri("dotaz", """{"co":"stav"}""")).first)
        assertEquals("odpověď není dotaz", 403, http(p.adresa, odpoved).first)
        val zmenene = p.zavri("""{"co":"stav"}""").let { it.dropLast(8) + (if (it[it.length - 8] == 'A') 'B' else 'A') + it.takeLast(7) }
        assertEquals("pozměněný", 403, http(p.adresa, zmenene).first)
        assertEquals(1, ulozeno.get())
        t.konec()
        // Zpráva, kterou zašifrovala knihovna ve stránce (a nezávisle ověřil Python).
        assertEquals("""{"co":"stav","č":"ěščřžýáíé"}""", Sifra(ByteArray(16) { it.toByte() }).otevri("dotaz", "ZGVmZ2hpamtsbW5vYUAtyvk4monvXyEyqujvYRKyWjsJbHyeeaooUgIxSjAbP//nIjpaJ5drs+Q6m07llWbtf0eLGg=="))
    }

    /** Nález z kontroly PR #9: tlačítko Domů obrazovku nezničí, jen schová. */
    @Test fun domuVypneNastaveniHned() {
        val o = i.startActivitySync(Intent(c, PresTelefon::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as PresTelefon
        val prvni = na { o.telefon!!.mistni }
        val p = Prohlizec(prvni)
        assertTrue(p.zeptej("""{"co":"stav"}""").has("listky"))
        // Rozdělaný dotaz: telefon poslal hlavičku a část obsahu.
        val telo = p.zavri("""{"co":"uloz","data":{"stridani":60}}""")
        val rozdelane = java.net.Socket("127.0.0.1", URL(p.adresa).port)
        rozdelane.getOutputStream().apply { write("POST ${URL(p.adresa).path} HTTP/1.1\r\nContent-Length: ${telo.length}\r\n\r\n${telo.take(10)}".toByteArray()); flush() }
        SystemClock.sleep(300)

        i.context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        cekej("server se nevypnul") { na { o.telefon == null } }
        assertFalse("obrazovka jen zmizela, nezanikla", o.isDestroyed)
        neodpovida(p)
        try { rozdelane.getOutputStream().apply { write(telo.drop(10).toByteArray()); flush() } } catch (e: java.io.IOException) { /* přerušeno, správně */ }
        SystemClock.sleep(500)
        assertNotEquals("rozdělaný dotaz nic neuložil", 60, Volby(c).stridani)
        rozdelane.close()

        c.startActivity(Intent(c, PresTelefon::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        cekej("po návratu běží znovu") { na { o.telefon != null } }
        assertNotEquals("s novým klíčem", prvni.substringAfter('#'), na { o.telefon!!.mistni }.substringAfter('#'))
        na { o.finish() }
    }

    private fun <T : android.app.Activity> spust(a: Class<T>): T = @Suppress("UNCHECKED_CAST") (i.startActivitySync(Intent(c, a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as T).also { i.waitForIdleSync() }
    /** Na čem stojí ovladač. Nastavení si výběr drží samo, ostatní obrazovky podle zaměření Androidu. */
    private fun vyber(a: android.app.Activity) = na { (a as? Obrazovka)?.vybrano ?: a.currentFocus?.contentDescription?.toString().orEmpty() }
    /** Hodnota řádku se mění výběrem z nabídky: OK, šipkami na možnost a zase OK. */
    private fun zvol(o: android.app.Activity, hodnota: String) { klavesa(OK); naRadek(o, hodnota); klavesa(OK) }
    private val OK = KeyEvent.KEYCODE_DPAD_CENTER
    private val DOLU = KeyEvent.KEYCODE_DPAD_DOWN
    private val NAHORU = KeyEvent.KEYCODE_DPAD_UP
    private val VPRAVO = KeyEvent.KEYCODE_DPAD_RIGHT
    private val VLEVO = KeyEvent.KEYCODE_DPAD_LEFT
    private val ZPET = KeyEvent.KEYCODE_BACK

    /** Dojde na řádek, který takhle začíná: nejdřív dolů, pak nahoru. Výběr se mění hned, není na co čekat. */
    /** V mřížce videí se šipkou vpravo a vlevo jde po videích, jak jdou za sebou, i přes konec řady. */
    private fun naVideo(o: android.app.Activity, zacatek: String) {
        if (vyber(o).startsWith("Pořadí")) klavesa(DOLU)
        for (k in listOf(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_LEFT)) repeat(12) { if (!vyber(o).startsWith(zacatek)) klavesa(k) }
        assertTrue("video $zacatek, je ${vyber(o)}", vyber(o).startsWith(zacatek))
    }
    private fun naRadek(o: android.app.Activity, zacatek: String) {
        for (smer in listOf(DOLU, NAHORU)) repeat(18) { if (!vyber(o).startsWith(zacatek)) { i.sendKeyDownUpSync(smer); i.waitForIdleSync() } }
        SystemClock.sleep(200)
        assertTrue("řádek $zacatek, je ${vyber(o)}", vyber(o).startsWith(zacatek))
    }

    @Test fun nastaveniOvladacem() {
        val v = Volby(c)
        val o = spust(Obrazovka::class.java)
        fun naRadek(zacatek: String) = naRadek(o, zacatek)
        fun jmena() = Spousteni.listky(c).map { it.jmeno }
        fun napsano() = na { texty(o.window.decorView) }
        // Issue #70: vlevo jsou pořád vidět všechny sekce, vpravo obsah té vybrané.
        for (sekce in "Plocha a aplikace|Pozadí a videa|Televize a Plex|Start a ovladač|HDMI a hry|Teploty|Projektor a síť|Telefon a aktualizace".split("|")) assertTrue("$sekce v ${napsano()}", sekce in napsano())
        naRadek("Start a ovladač"); klavesa(OK); snimek("20-start")
        naRadek("Klidová obrazovka: po 3 minutách"); zvol(o, "po 5 minutách"); assertEquals(5, v.klid); assertEquals("Klidová obrazovka: po 5 minutách", vyber(o))
        naRadek("Zhasnout obraz: po 30 minutách"); zvol(o, "po hodině"); assertEquals(60, v.zhasnout)
        klavesa(ZPET); assertEquals("Zpět vrací na sekci, ze které se šlo", "Start a ovladač", vyber(o))

        naRadek("Plocha a aplikace"); klavesa(OK); assertTrue(vyber(o), vyber(o).startsWith("Lístky na ploše")); klavesa(OK)
        assertEquals(listOf("Plex", "Xbox", "Aplikace", "Nastavení"), jmena())
        snimek("21-listky")
        assertTrue(vyber(o), vyber(o).startsWith("1.  Plex")); klavesa(OK); snimek("22-akce")
        assertEquals("Přesunout", vyber(o)); klavesa(OK); klavesa(DOLU); snimek("23-presun"); klavesa(DOLU)
        assertEquals("dokud neřekne OK, nic se neuloží", "Plex", jmena()[0])
        klavesa(ZPET); assertEquals("Zpět přesun vrátí", "Plex", jmena()[0]); assertTrue(vyber(o), vyber(o).startsWith("1.  Plex"))
        klavesa(OK); klavesa(OK); klavesa(DOLU); klavesa(OK)
        assertEquals(listOf("Xbox", "Plex", "Aplikace", "Nastavení"), jmena()); assertTrue(vyber(o), vyber(o).startsWith("2.  Plex"))
        klavesa(OK); klavesa(DOLU); klavesa(OK); assertEquals(listOf("Xbox", "Aplikace", "Nastavení"), jmena())
        naRadek("Přidat lístek"); klavesa(OK); snimek("24-pridat"); naRadek("HDMI 1"); klavesa(OK)
        assertEquals(Listek("hdmi", "1", "HDMI 1", "hdmi1"), Spousteni.listky(c).last())

        // Poslední odebrat nejde.
        v.listky = listOf(Listek("vse", "", "Aplikace", "aplikace"))
        klavesa(ZPET); assertTrue(vyber(o), vyber(o).startsWith("Lístky na ploše")); klavesa(OK); klavesa(OK); klavesa(DOLU); klavesa(OK)
        assertEquals(listOf("Aplikace"), jmena())
        klavesa(ZPET); klavesa(ZPET); klavesa(ZPET); assertEquals("Plocha a aplikace", vyber(o))
        naRadek("Pozadí a videa"); klavesa(OK); naRadek("Střídat videa: po 5 minutách"); zvol(o, "po 10 minutách"); assertEquals(600, v.stridani); assertEquals("Střídat videa: po 10 minutách", vyber(o))
        naRadek("Zvuk videí: naplno"); zvol(o, "vypnutý"); assertEquals(0, v.zvuk); naRadek("Video podle lístku: zapnuto"); klavesa(OK); assertFalse(v.podleKarty); klavesa(ZPET)
        naRadek("Televize a Plex"); klavesa(OK); assertEquals("Chráněné pořady ČT: zapnuto", vyber(o))
        naRadek("Prima sport v Televizi"); naRadek("Zkouška TV"); klavesa(ZPET)
        naRadek("Telefon a aktualizace"); klavesa(OK); assertEquals("Nastavit z telefonu: QR kód", vyber(o)); naRadek("Zkontrolovat nová videa a verzi")
        // Novinky ze souboru, který jde do aplikace: řádek na záznam, datum a pod ním, co přibylo.
        Novinky.zdroj = null
        naRadek("Novinky"); klavesa(OK); assertTrue("první je datum: ${vyber(o)}", Regex("""\d{1,2}\. \d{1,2}\. \d{4}""").matches(vyber(o)))
        assertTrue(napsano().toString(), napsano().any { it.startsWith("•  ") }); snimek("27-novinky")
        klavesa(ZPET); assertTrue(vyber(o), vyber(o).startsWith("Novinky")); klavesa(ZPET)
        naRadek("Projektor a síť"); klavesa(OK); naRadek("Pokročilé možnosti"); klavesa(OK)
        naRadek("Nouzový návrat"); klavesa(OK); assertEquals("nebezpečné není předvybrané", "Nechat být", vyber(o)); snimek("28-nouze")
        v.domu = true; klavesa(DOLU); klavesa(OK); assertFalse("Domů už Kino neotevře", v.domu)
        klavesa(ZPET); klavesa(ZPET); assertEquals("ze sekce se Zpět vrací na její jméno", "Projektor a síť", vyber(o))
        klavesa(ZPET); SystemClock.sleep(500); assertTrue("Zpět ze sekcí zavře", o.isFinishing || o.isDestroyed)
    }

    /** Fuki 28. 12.: teploty v nastavení Kina místo servisního menu, na vlastní obrazovce s projektorem. */
    @Test fun teplotyProjektoru() {
        val sys = File(c.filesDir, "sys-zkouska").apply { deleteRecursively() }
        fun soubor(cesta: String, co: String) = File(sys, cesta).apply { parentFile!!.mkdirs(); writeText(co) }
        soubor("class/thermal/thermal_zone0/type", "soc_thermal\n"); soubor("class/thermal/thermal_zone0/temp", "61000\n")
        val ovladac = "class/projector/laser-projector"
        listOf("48", "67", "77", "76").forEachIndexed { n, t -> soubor("$ovladac/projector-$n-temp/temp", "$t\n") }
        soubor("$ovladac/fan_level", "5 0\n")
        Teploty.sys = sys
        val okna = i.addMonitor(TeplotyObrazovka::class.java.name, null, false)
        // Seznamy textů jsou schválně až uvnitř cekej, viz AGENTS.md: přímo v těle dlouhé zkoušky z nich emulátor Androidu 6 umí udělat null.
        try {
            val o = spust(Obrazovka::class.java)
            fun vNastaveni() = na { texty(o.window.decorView) }
            naRadek(o, "Teploty")
            cekej("oba lasery jsou vidět už tady: ${vNastaveni()}") { vNastaveni().containsAll(listOf("Laser 1", "77 °C", "Laser 2", "76 °C")) }
            klavesa(OK); assertEquals("Všechna čidla", vyber(o)); klavesa(OK)
            val t = okna.waitForActivityWithTimeout(8_000) ?: throw AssertionError("obrazovka teplot se neotevřela")
            fun napsano() = na { texty(t.window.decorView) }
            fun u(jmeno: String) = napsano().let { it.getOrNull(it.indexOf(jmeno) + 1) }
            cekej("teploty: ${napsano()}") { napsano().containsAll(listOf("Světlo", "Laser 1", "77 °C", "Laser 2", "76 °C", "Barevné kolo", "67 °C", "Obrazový čip", "projektor neměří")) }
            cekej("vzduch: ${napsano()}") { napsano().containsAll(listOf("Vzduch a elektronika", "Uvnitř projektoru", "48 °C", "Procesor", "61 °C", "Ventilátor", "stupeň 5")) }
            assertEquals("pořadí jako cesta světla", PORADI_TEPLOT, napsano().filter { it in JMENA_TEPLOT }.joinToString())
            snimek("29-teploty")
            soubor("$ovladac/projector-2-temp/temp", "81"); soubor("$ovladac/fan_level", "6 0")
            cekej("měří se pořád: ${napsano()}") { u("Laser 1") == "81 °C" && u("Ventilátor") == "stupeň 6" }
            // Čidlo, které přestane odpovídat, o řádek nepřijde.
            File(sys, "$ovladac/projector-3-temp/temp").delete()
            cekej("řekne, že neměří: ${napsano()}") { u("Laser 2") == "neměří" && u("Laser 1") == "81 °C" && u("Barevné kolo") == "67 °C" }
            soubor("$ovladac/projector-3-temp/temp", "76"); cekej("a zase měří: ${napsano()}") { u("Laser 2") == "76 °C" }
            // Totéž procesor a ventilátor: řádek zůstane na svém místě.
            File(sys, "class/thermal/thermal_zone0/temp").delete(); File(sys, "$ovladac/fan_level").delete()
            cekej("procesor a ventilátor mlčí: ${napsano()}") { u("Procesor") == "neměří" && u("Ventilátor") == "neměří" }
            assertEquals("pořadí se nehnulo", PORADI_TEPLOT, napsano().filter { it in JMENA_TEPLOT }.joinToString())
            soubor("class/thermal/thermal_zone0/temp", "61000"); soubor("$ovladac/fan_level", "6 0")
            cekej("a zase měří: ${napsano()}") { u("Procesor") == "61 °C" && u("Ventilátor") == "stupeň 6" }
            // Staré číslo se neukazuje: hodiny, podle kterých je každé měření dávno.
            val skok = java.util.concurrent.atomic.AtomicLong(SystemClock.elapsedRealtime())
            Teploty.hodiny = { skok.addAndGet(20_000) }
            cekej("místo starých čísel tečky: ${napsano()}") { u("Laser 1") == "…" && u("Ventilátor") == "…" && napsano().none { it.endsWith("°C") || it.startsWith("stupeň") } }
            assertEquals("čip se neměří tak jako tak", "projektor neměří", u("Obrazový čip"))
            snimek("29-teploty-stare")
            klavesa(ZPET); cekej("Zpět vrací do nastavení") { t.isFinishing || t.isDestroyed }
            cekej("nastavení jsou zpátky") { !o.zastaveno }; i.waitForIdleSync()
            assertEquals("Všechna čidla", vyber(o)); cekej("ani v nastavení staré číslo není: ${vNastaveni()}") { vNastaveni().count { it == "…" } == 2 && vNastaveni().none { it.endsWith("°C") } }
            Teploty.hodiny = { SystemClock.elapsedRealtime() }
            cekej("s dobrými hodinami je číslo zpátky: ${vNastaveni()}") { "81 °C" in vNastaveni() }
        } finally { i.removeMonitor(okna); Teploty.sys = File("/sys"); Teploty.hodiny = { SystemClock.elapsedRealtime() }; sys.deleteRecursively() }
    }

    /** Projektor podle Fukiho: čidla ve stejných souborech, hodnoty si zkouška mění. */
    private class Cidla(c: Context) : AutoCloseable {
        val sys = File(c.filesDir, "sys-zkouska").apply { deleteRecursively() }
        fun pis(cesta: String, co: String) = File(sys, cesta).apply { parentFile!!.mkdirs(); writeText(co) }
        fun projektor(uvnitr: Int, kolo: Int, laser: Int) {
            val o = "class/projector/laser-projector"
            pis("$o/projector-0-temp/temp", "$uvnitr\n"); pis("$o/projector-1-temp/temp", "$kolo\n"); pis("$o/projector-2-temp/temp", "$laser\n"); pis("$o/projector-3-temp/temp", "${laser - 1}\n")
            pis("$o/fan_level", "5 0\n"); pis("$o/projector-bl/brightness", "100\n"); pis("$o/projector-bl/brightness_max", "100\n")
            pis("class/thermal/thermal_zone0/type", "soc_thermal\n"); pis("class/thermal/thermal_zone0/temp", "${uvnitr + 12}000\n")
        }
        init { projektor(48, 67, 77); Teploty.sys = sys }
        override fun close() { Teploty.sys = File("/sys"); sys.deleteRecursively() }
    }

    /** Nápad Codexu, Fuki 29. 12.: „Odečet teplot každých 60 sekund.“ Měření běží samo, nikdo žádnou obrazovku neotevřel. */
    @Test fun mereniBeziSamo() = Cidla(c).use {
        val konec = SystemClock.elapsedRealtime() + 80_000
        while (Mereni.seznam(Merak.slozka(c)).isEmpty() && SystemClock.elapsedRealtime() < konec) SystemClock.sleep(500)
        val b = Mereni.nacti(Merak.slozka(c), 1) ?: throw AssertionError("za 80 vteřin se nic nezapsalo")
        assertEquals(77.0, b.vzorky.first().hodnoty["projektor2"]!!, 0.0); assertTrue(Merak.bezi(b))
        // Vypnuté zapisování je opravdu vypnuté.
        Volby(c).mereni = false; assertNull(Merak.zmer(c))
    }

    /** Historie zapnutí, graf, názvy a tabulka do telefonu. */
    @Test fun zaznamTeplot() {
        val s = Merak.slozka(c); val min = 60_000L; val den = 24 * 60 * min; val ted = System.currentTimeMillis()
        // Dvě starší zapnutí s náběhem jako na projektoru. Ve druhém projektor deset minut spal.
        fun stare(beh: String, nazev: String, kdy: Long, minut: Int, laser: Double, spal: IntRange = IntRange.EMPTY) {
            for (m in 0..minut) if (m !in spal) {
                val k = 1 - Math.exp(-m / 9.0)
                Mereni.zapis(s, kdy + m * min, 20_000 + m * min, beh, nazev, listOf(
                    Mereni.Hodnota("projektor2", "Laser 1", 34 + (laser - 34) * k + Math.sin(m / 5.0)), Mereni.Hodnota("projektor3", "Laser 2", 33 + (laser - 35) * k + Math.cos(m / 6.0)),
                    Mereni.Hodnota("projektor1", "Barevné kolo", 30 + (laser - 41) * k), Mereni.Hodnota("projektor0", "Uvnitř projektoru", 26 + (laser - 55) * k), Mereni.Hodnota("thermal_zone0", "Procesor", 48 + 13 * k),
                    Mereni.Hodnota(Mereni.VENTILATOR, "Ventilátor", if (m < 12) 3.0 else 5.0), Mereni.Hodnota(Mereni.JAS, "Jas laseru", 100.0)))
            }
        }
        stare("a", "bez destičky", ted - 2 * den, 134, 77.0); stare("b", "", ted - den, 75, 71.0, spal = 40..48)
        val cidla = Cidla(c); val grafy = i.addMonitor(GrafObrazovka::class.java.name, null, false)
        try {
            val kdyBezi = SystemClock.elapsedRealtime()
            assertEquals("restart = nové měření", 3, Merak.zmer(c, ted - 2 * min, kdyBezi - 2 * min)); cidla.projektor(49, 69, 79); assertEquals(3, Merak.zmer(c, ted, kdyBezi))

            val o = spust(Obrazovka::class.java)
            naRadek(o, "Teploty"); klavesa(OK); naRadek(o, "Historie a grafy: 3 měření"); klavesa(OK)
            fun napsano(a: android.app.Activity) = na { texty(a.window.decorView) }
            cekej("seznam zapnutí: ${napsano(o)}") { napsano(o).any { "Zatím 3× zapnutý, dohromady 3 h 2" in it } }
            snimek("50-zaznam-seznam"); klavesa(ZPET)
            naRadek(o, "Označení měření: bez názvu"); zvol(o, "s destičkou"); assertEquals("Označení měření: s destičkou", vyber(o)); assertEquals("s destičkou", Volby(c).mereniNazev)
            cekej("běžící měření má nový název hned") { Mereni.nacti(s, 3)!!.nazev == "s destičkou" }
            assertEquals("stará zůstala, jak byla", "bez destičky" to "", Mereni.nacti(s, 1)!!.nazev to Mereni.nacti(s, 2)!!.nazev)
            naRadek(o, "Historie a grafy"); klavesa(OK)
            cekej("a je vidět v seznamu: ${napsano(o)}") { napsano(o).any { it.endsWith("   s destičkou") } }

            val prvni = Mereni.nacti(s, 1)!!
            naRadek(o, Merak.kdy(prvni)); assertTrue(vyber(o), vyber(o).endsWith("bez destičky: 2 h 14 min")); klavesa(OK)
            val g = grafy.waitForActivityWithTimeout(8_000) ?: throw AssertionError("graf se neotevřel")
            fun nadpis() = napsano(g).first()
            cekej("graf nejstaršího: ${napsano(g)}") { nadpis() == "Bez destičky" && "Barevné kolo" in napsano(g) && napsano(g).any { "svítil 2 h 14 min" in it } }
            // Řádek laseru: jméno a za ním nejmíň, průměr, nejvíc a průměr po zahřátí.
            val laser = napsano(g).let { it.subList(it.indexOf("Laser 1") + 1, it.indexOf("Laser 1") + 5) }
            val x = prvni.cisla("projektor2")!!; assertEquals(listOf(x.nejmin, x.prumer, x.nejvic, x.ustalene!!).map { "${Math.round(it)}" }, laser)
            assertTrue("starší už není: ${napsano(g).last()}", "starší" !in napsano(g).last() && "novější" in napsano(g).last()); snimek("51-graf-bez-desticky")
            klavesa(VPRAVO); cekej("další v pořadí: ${napsano(g)}") { nadpis() == "Bez názvu" }; assertTrue(napsano(g).toString(), napsano(g).any { "svítil 1 h 6 min" in it || "svítil 1 h 5 min" in it }); snimek("52-graf-pauza")
            klavesa(OK); cekej("OK dá název: ${nadpis()}") { Mereni.nacti(s, 2)!!.nazev == "bez destičky" && nadpis() == "Bez destičky" }
            klavesa(VPRAVO); cekej("nejnovější ještě běží: ${napsano(g)}") { nadpis() == "S destičkou" && napsano(g).any { "ještě měřím" in it } }; snimek("53-graf-bezi")
            // Kontrola Codexu k #68: vypnuté zapisování už nic neměří.
            Volby(c).mereni = false; cekej("zapisování je vypnuté: ${napsano(g)}") { napsano(g).none { "ještě měřím" in it } }; Volby(c).mereni = true
            klavesa(VPRAVO); assertEquals("dál už nic", "S destičkou", nadpis())
            klavesa(VLEVO); klavesa(VLEVO); cekej("zpátky na nejstarší") { "starší" !in napsano(g).last() }
            klavesa(ZPET); cekej("zavřený") { g.isFinishing || g.isDestroyed }
            // Nový název z grafu je po návratu vidět i v seznamu.
            cekej("seznam se obnovil: ${napsano(o)}") { napsano(o).count { it.endsWith("   bez destičky") } == 2 }
            na { o.finish() }

            // Z obrazovky teplot vede OK na nejnovější graf.
            val t = spust(TeplotyObrazovka::class.java); klavesa(OK)
            val g2 = grafy.waitForActivityWithTimeout(8_000) ?: throw AssertionError("z teplot se graf neotevřel")
            cekej("nejnovější: ${napsano(g2)}") { napsano(g2).first() == "S destičkou" }; na { g2.finish(); t.finish() }

            // Telefon: stránka, seznam, tabulka a vlastní název.
            val tel = Telefon(c, Pocasi(Kino.sit(c), domov.adresa, domov.adresa)) {}
            try {
                val p = Prohlizec(tel.mistni)
                http(p.adresa + "mereni").let { (k, h) -> assertEquals(200, k); assertTrue("Stáhnout všechno" in h); assertFalse("bez klíče nic neříká", "destičk" in h) }
                val b = p.zeptej("""{"co":"mereni"}""").getJSONArray("behy"); assertEquals(3, b.length()); assertEquals("s destičkou", b.getJSONObject(0).getString("nazev"))
                assertEquals("3 h z větráku", p.zeptej("""{"co":"mereniNazev","cislo":3,"nazev":" 3 h  z větráku;"}""").getString("nazev")); assertEquals("3 h z větráku", Mereni.nacti(s, 3)!!.nazev)
                val csv = p.zeptej("""{"co":"mereniCsv","cislo":0}""").getString("csv").trim().split("\r\n")
                assertTrue(csv[0], csv[0].endsWith("Laser 1 (°C);Laser 2 (°C);Barevné kolo (°C);Uvnitř projektoru (°C);Procesor (°C);Ventilátor (stupeň);Jas laseru (%)"))
                assertTrue("od nejstaršího: ${csv[1]}", csv[1].startsWith("1;bez destičky;")); assertEquals("řádek na minutu", listOf(135, 67), listOf("1", "2").map { n -> csv.count { it.startsWith("$n;") } })
                assertTrue("jen jedno", p.zeptej("""{"co":"mereniCsv","cislo":2}""").getString("csv").trim().split("\r\n").drop(1).all { it.startsWith("2;") })
                assertTrue(p.zeptej("""{"co":"mereniCsv","cislo":99}""").has("chyba")); assertTrue(p.zeptej("""{"co":"mereniNazev","cislo":99,"nazev":"x"}""").has("chyba"))
            } finally { tel.konec() }
            val q = i.startActivitySync(Intent(c, PresTelefon::class.java).putExtra(PresTelefon.MERENI, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as PresTelefon
            assertTrue(napsano(q).toString(), "Teploty do telefonu" in napsano(q)); snimek("54-telefon"); na { q.finish() }
        } finally { i.removeMonitor(grafy); cidla.close() }
    }

    /** Fuki 28. 12.: „Chci mít možnost zobrazit tu teplotu na popředí… a dát ji někam do rohu. Pokud bys uměl i rozlišení.“ */
    @Test fun teplotaVRohu() {
        val sys = File(c.filesDir, "sys-zkouska").apply { deleteRecursively() }
        fun soubor(cesta: String, co: String) = File(sys, cesta).apply { parentFile!!.mkdirs(); writeText(co) }
        val ovladac = "class/projector/laser-projector"
        soubor("$ovladac/projector-1-temp/temp", "66\n"); soubor("$ovladac/projector-2-temp/temp", "77\n"); soubor("$ovladac/projector-3-temp/temp", "76\n")
        soubor("$ovladac/projector-bl/brightness", "192\n"); soubor("$ovladac/projector-bl/brightness_max", "240\n")
        soubor("class/video/frame_width", "1920\n"); soubor("class/video/frame_height", "1080\n")
        soubor("class/hdmirx/hdmirx0/info", "Color Space: 0-RGB\nHactive: 3840\nVactive: 2160\nFrame Rate: 5994\nHDR EOTF: HDR\n")
        Teploty.sys = sys; Signal.mimoKino = null
        val v = Volby(c)
        val stitek = na { Stitek(c, android.view.WindowManager.LayoutParams.TYPE_TOAST) }
        fun napsano() = na { stitek.napsano }
        val posledni = Spousteni.posledni; val spusteno = Domu.spusteno
        try {
            v.roh = 0; v.rohRozliseni = false; v.rohJas = false
            na { stitek.nastav() }; assertNull("vypnutý není nikde", napsano())
            val o = spust(Obrazovka::class.java)
            v.roh = Stitek.VPRAVO_NAHORE; na { stitek.nastav() }
            cekej("teplejší laser: ${napsano()}") { napsano() == "laser 77 °C" }
            v.rohJas = true; v.rohRozliseni = true; na { stitek.nastav() }
            cekej("v Kinu je rozlišení videa, ne Xboxu: ${napsano()}") { napsano() == "laser 77 °C   jas 80 %   video 1920 × 1080" }
            snimek("30-stitek")
            soubor("$ovladac/projector-3-temp/temp", "82"); cekej("měří se pořád: ${napsano()}") { napsano().orEmpty().startsWith("laser 82 °C") }
            v.roh = Stitek.VLEVO_DOLE; na { stitek.nastav() }; cekej("i v jiném rohu: ${napsano()}") { napsano().orEmpty().startsWith("laser 82 °C") }
            // Jako by se z plochy pustil Xbox: Kino je pryč z plátna a ptáme se přijímače HDMI.
            Spousteni.posledni = Listek("hdmi", "1", "Xbox"); Domu.spusteno = SystemClock.uptimeMillis()
            c.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            cekej("na Xboxu jeho signál: ${napsano()}") { napsano() == "laser 82 °C   jas 80 %   3840 × 2160  60 Hz  HDR" }
            // Z Xboxu se odešlo jinudy než přes Kino a běží film. Přijímač si signál Xboxu pamatuje dál.
            soubor("class/video/frame_height", "800"); cekej("nad filmem nesvítí signál Xboxu: ${napsano()}") { napsano() == "laser 82 °C   jas 80 %   video 1920 × 800" }
            soubor("class/video/frame_height", "1080"); Domu.spusteno = 0
            cekej("neznámý zdroj = jen velikost videa: ${napsano()}") { napsano() == "laser 82 °C   jas 80 %   video 1920 × 1080" }
            // Mlčící laser barevné kolo nezastoupí.
            File(sys, "$ovladac/projector-3-temp/temp").delete(); cekej("jeden laser se pojmenuje: ${napsano()}") { napsano().orEmpty().startsWith("laser 1: 77 °C ") }
            File(sys, "$ovladac/projector-2-temp/temp").delete(); cekej("bez laseru pomlčka: ${napsano()}") { napsano().orEmpty().startsWith("laser —  ") }
            snimek("30-stitek-bez-laseru")
            cekej("hodnoty z Xboxu zůstaly k prohlédnutí") { Signal.mimoKino?.second?.contains("Hactive: 3840") == true }
            // Na obrazovce teplot je zbytečný, po návratu zase svítí.
            val t = spust(TeplotyObrazovka::class.java); cekej("na obrazovce teplot se schová") { napsano() == null }
            snimek("30-teploty-jas")
            na { t.finish() }; cekej("a vrátí se: ${napsano()}") { napsano() != null }
            Teploty.sys = File(sys, "neni"); cekej("bez čidel tři tečky: ${napsano()}") { napsano() == "…" }
            v.roh = 0; na { stitek.nastav() }; assertNull("vypnout jde hned", napsano())
            na { o.finish() }
        } finally {
            na { stitek.konec() }; v.roh = 0; v.rohRozliseni = false; v.rohJas = false; Signal.mimoKino = null
            Spousteni.posledni = posledni; Domu.spusteno = spusteno; Teploty.sys = File("/sys"); sys.deleteRecursively()
        }
    }

    /** Fuki 28. 12.: Kino má nabíhat jako jediné. Stránka po zapnutí hned ukáže, co ještě zbývá. */
    @Test fun hlavniPlochaVNastaveni() {
        val v = Volby(c); v.hdmiCesta = ""
        try {
            val o = spust(Obrazovka::class.java)
            naRadek(o, "Start a ovladač"); klavesa(OK); naRadek(o, "Hlavní plocha"); klavesa(OK)
            assertEquals("Kino jako hlavní plocha: vypnuto", vyber(o)); snimek("40-hlavni-vypnuto")
            klavesa(OK); assertTrue(HlavniPlocha.zapnuta(c)); assertEquals("Kino jako hlavní plocha: zapnuto", vyber(o))
            snimek("40-hlavni-zapnuto")
            klavesa(DOLU); assertEquals("Vybrat Kino natrvalo: okno Androidu", vyber(o))
            naRadek(o, "Dostupné plochy"); klavesa(OK)
            cekej("kandidáti jsou vidět") { na { texty(o.window.decorView) }.any { "cz.fuki.kino/Hlavni přednost 0" in it } }; snimek("40-hlaseni")
            repeat(3) { klavesa(ZPET) }; assertEquals("Start a ovladač", vyber(o))
            naRadek(o, "HDMI a hry"); klavesa(OK); naRadek(o, "Na HDMI přepíná"); zvol(o, "přehrávač Xiaomi"); assertEquals("bez Projectivy zbývá přehrávač Xiaomi", "xiaomi", v.hdmiCesta); assertEquals("Na HDMI přepíná: přehrávač Xiaomi", vyber(o)); klavesa(ZPET)
            naRadek(o, "Projektor a síť"); klavesa(OK)
            assertTrue("Android má aspoň svoje nastavení: ${vyber(o)}", vyber(o).startsWith("Hlavní nastavení projektoru")); snimek("40-menu")
            klavesa(ZPET); naRadek(o, "Start a ovladač"); klavesa(OK); naRadek(o, "Hlavní plocha"); klavesa(OK); naRadek(o, "Kino jako hlavní plocha"); klavesa(OK); assertFalse(HlavniPlocha.zapnuta(c)); na { o.finish() }
        } finally { HlavniPlocha.nastav(c, false); v.hdmiCesta = ""; PoZapnuti.nastav(c, false) }
    }

    /** Údaje v rohu a hlášení signálu. Služba usnadnění na emulátoru neběží, první řádek proto vede k jejímu zapnutí. */
    @Test fun udajeVRohuASignal() {
        val v = Volby(c); v.rohRozliseni = false; v.rohJas = false
        val o = spust(Obrazovka::class.java)
        fun napsano() = na { texty(o.window.decorView) }
        naRadek(o, "Teploty"); klavesa(OK); naRadek(o, "Údaje v rohu"); klavesa(OK)
        assertEquals("Zobrazit teplotu: zapnout službu", vyber(o))
        naRadek(o, "Přidat rozlišení: vypnuto"); klavesa(OK); assertTrue(v.rohRozliseni); assertEquals("Přidat rozlišení: zapnuto", vyber(o))
        naRadek(o, "Přidat jas laseru: vypnuto"); klavesa(OK); assertTrue(v.rohJas)
        snimek("30-ladeni")
        klavesa(ZPET); assertEquals("Údaje v rohu: vypnuto", vyber(o)); klavesa(ZPET); naRadek(o, "Projektor a síť"); klavesa(OK); naRadek(o, "Signál HDMI a jas"); klavesa(OK)
        cekej("hodnoty jsou vidět: ${napsano()}") { napsano().any { "frame_width = " in it } && "zatím nic" in napsano() }
        klavesa(ZPET); assertEquals("Signál HDMI a jas", vyber(o))
        v.rohRozliseni = false; v.rohJas = false; na { o.finish() }
    }

    /** Zapomenutá obrazovka teplot nesmí držet laser rozsvícený celou noc. */
    @Test fun teplotyNakonecNechajiProjektorUsnout() {
        fun drzi(a: android.app.Activity) = na { a.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0 }
        assertEquals("tři hodiny", 10_800_000L, TeplotyObrazovka.bdiMs)
        TeplotyObrazovka.bdiMs = 3_000
        try {
            val t = spust(TeplotyObrazovka::class.java)
            assertTrue("napřed drží projektor vzhůru", drzi(t))
            cekej("po čase ho nechá usnout") { !drzi(t) }
            assertFalse("obrazovka sama zůstala", t.isFinishing)
            na { t.finish() }
        } finally { TeplotyObrazovka.bdiMs = TeplotyObrazovka.BDI_MS }
    }

    /** Fuki 22. 12.: „Aplikace bych si rád zvolil, které chci vidět primárně, které vůbec.“ */
    @Test fun aplikaceHlavniASkryte() {
        val v = Volby(c); v.aplikaceHlavni = emptyList(); v.aplikaceSkryte = emptySet()
        val vse = Spousteni.aplikace(c)
        assertTrue("na zkoušku je potřeba víc aplikací: ${vse.map { it.jmeno }}", vse.size >= 4)
        val (a, b) = vse; val posledni = vse.last()
        val nastaveni = i.addMonitor(Obrazovka::class.java.name, null, false)
        i.setInTouchMode(false)
        fun podrz() {
            val t = SystemClock.uptimeMillis()
            i.sendKeySync(KeyEvent(t, t, KeyEvent.ACTION_DOWN, OK, 0))
            SystemClock.sleep(android.view.ViewConfiguration.getLongPressTimeout() + 500L)
            i.sendKeySync(KeyEvent(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, OK, 0)); i.waitForIdleSync()
        }
        try {
            val s = spust(VsechnyAplikace::class.java)
            fun videt() = na { listkyV(s.window.decorView) }.map { it.listek.cil }
            fun napsano(o: android.app.Activity) = na { texty(o.window.decorView) }
            assertEquals("bez výběru je seznam jako dřív", vse.map { it.balicek }, videt())
            assertFalse("Ostatní" in napsano(s)); assertEquals(a.jmeno, vyber(s))

            podrz()
            val o = nastaveni.waitForActivityWithTimeout(8_000) ?: throw AssertionError("podržené OK nastavení neotevřelo")
            i.waitForIdleSync(); SystemClock.sleep(500)
            assertEquals("Ukázat: mezi ostatními", vyber(o)); assertTrue(a.jmeno in napsano(o))
            zvol(o, "mezi hlavními"); assertEquals("Ukázat: mezi hlavními", vyber(o)); assertEquals(listOf(a.balicek), v.aplikaceHlavni)
            assertTrue("přibylo pořadí: ${napsano(o)}", napsano(o).containsAll(listOf("Posunout dopředu", "Posunout dozadu")))
            zvol(o, "nikde, je skrytá"); assertEquals("Ukázat: nikde, je skrytá", vyber(o)); assertEquals(setOf(a.balicek), v.aplikaceSkryte); assertEquals(emptyList<String>(), v.aplikaceHlavni)
            klavesa(ZPET); cekej("zpátky v seznamu") { na { s.hasWindowFocus() } }; i.waitForIdleSync()
            assertEquals("skrytá zmizela", vse.drop(1).map { it.balicek }, videt())
            assertEquals("ovladač zůstal na stejném místě", b.jmeno, vyber(s))
            assertTrue("${napsano(s)}", napsano(s).any { it.endsWith("skryté 1") })
            na { s.finish() }

            // Hlavní nahoře v ručním pořadí, z nastavení jde pořadí měnit.
            v.aplikaceHlavni = listOf(b.balicek, posledni.balicek)
            val n = spust(Obrazovka::class.java)
            naRadek(n, "Plocha"); klavesa(OK); naRadek(n, "Seznam aplikací: 2 hlavní, 1 skrytá"); klavesa(OK)
            assertEquals("${a.jmeno}: nikde, je skrytá", vyber(n))
            klavesa(DOLU); assertEquals("${b.jmeno}: mezi hlavními", vyber(n)); klavesa(OK)
            naRadek(n, "Posunout dozadu"); klavesa(OK); assertTrue("${napsano(n)}", "${b.jmeno}: 2. z 2 hlavních" in napsano(n)); assertEquals(listOf(posledni.balicek, b.balicek), v.aplikaceHlavni)
            klavesa(OK); assertTrue("${napsano(n)}", napsano(n).any { it.endsWith("už je poslední z hlavních") })
            snimek("73-aplikace-nastaveni")
            na { n.finish() }
            val h = spust(VsechnyAplikace::class.java)
            assertEquals(listOf(posledni.balicek, b.balicek), na { listkyV(h.window.decorView) }.take(2).map { it.listek.cil })
            assertEquals("a nic nechybí ani není dvakrát", vse.drop(1).map { it.balicek }.toSet(), na { listkyV(h.window.decorView) }.map { it.listek.cil }.let { assertEquals(it.size, it.toSet().size); it.toSet() })
            assertTrue("Ostatní" in napsano(h)); assertEquals(posledni.jmeno, vyber(h))
            klavesa(DOLU); assertFalse("ovladač přejde k ostatním: ${vyber(h)}", vyber(h) in listOf(posledni.jmeno, b.jmeno))
            snimek("74-aplikace-hlavni")
            na { h.finish() }

            // Všechno skryté: obrazovka nespadne a řekne, kde to vrátit.
            v.aplikaceHlavni = emptyList(); v.aplikaceSkryte = vse.map { it.balicek }.toSet()
            val nic = spust(VsechnyAplikace::class.java)
            assertTrue("${napsano(nic)}", napsano(nic).any { it.startsWith("Všechny aplikace jsou skryté") })
            na { nic.finish() }
        } finally { v.aplikaceHlavni = emptyList(); v.aplikaceSkryte = emptySet(); i.removeMonitor(nastaveni) }
    }

    /** Fuki 22. 12.: „chybí jakákoliv ikonka u Doma“. Ikonu má i přejmenovaný lístek, který jinak ztrácel celý obrázek. */
    @Test fun listekDomaMaIkonu() {
        fun oranzove(l: Listek, ikona: android.graphics.drawable.Drawable? = null) = na {
            val b = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
            ListekView(c, l, ikona).apply { layout(0, 0, 1280, 720) }.draw(android.graphics.Canvas(b))
            val px = IntArray(220 * 220).also { b.getPixels(it, 0, 220, 76, 250, 220, 220) }
            px.count { android.graphics.Color.red(it) > 200 && android.graphics.Color.blue(it) < 130 }
        }
        for (l in listOf(Doma.LISTEK, Doma.LISTEK.copy(jmeno = "Panel"), Tv.LISTEK.copy(jmeno = "Telka"), Listek("hdmi", "2", "Přehrávač", "hdmi2")))
            assertTrue("${l.jmeno}: ${oranzove(l)}", oranzove(l) > 1_500)
        assertEquals("bez obrázku ikona není", 0, oranzove(Listek("doma", "", "Doma", "")))
        // Přejmenovaná aplikace má dál svoji vlastní ikonu, ne tu z obrázku.
        assertEquals(0, oranzove(Listek("app", "cz.x", "Kina", "plex"), android.graphics.drawable.ColorDrawable(android.graphics.Color.BLUE)))
    }

    /**
     * Fuki 20. 12. (issue #49): podržené OK na lístku na ploše otevře nastavení právě toho lístku, ale jen kde je co
     * nastavit. Xbox nenašel, kde se mu mění vstup HDMI. Zpět odtud vede rovnou na plochu, ne přes celé nastavení.
     */
    @Test fun podrzeneOkNaListkuOtevreJehoNastaveni() {
        val v = Volby(c); v.domaZna = true
        val xbox = Listek("hdmi", "3", "Xbox", "xbox"); val aplikace = Listek("vse", "", "Aplikace", "aplikace")
        // Kontrola GPT u #50: Xbox není první. Po změně vstupu se lístky kreslí znovu a výběr musí zůstat na něm.
        v.listky = listOf(aplikace, xbox)
        val VLEVO = KeyEvent.KEYCODE_DPAD_LEFT
        fun podrz() {
            val t = SystemClock.uptimeMillis()
            i.sendKeySync(KeyEvent(t, t, KeyEvent.ACTION_DOWN, OK, 0))
            SystemClock.sleep(android.view.ViewConfiguration.getLongPressTimeout() + 500L)
            i.sendKeySync(KeyEvent(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, OK, 0)); i.waitForIdleSync()
        }
        val nastaveni = i.addMonitor(Obrazovka::class.java.name, null, false)
        val vsechny = i.addMonitor(VsechnyAplikace::class.java.name, null, false)
        // Čerstvý emulátor je v dotykovém režimu a lístek by neměl výběr.
        i.setInTouchMode(false)
        try {
            val p = otevri()
            cekej("první jsou Aplikace: ${vybrane(p)}") { vybrane(p) == "Aplikace" }
            klavesa(VPRAVO)
            cekej("Xbox: ${vybrane(p)}") { vybrane(p) == "Xbox" }
            podrz()
            val o = nastaveni.waitForActivityWithTimeout(8_000) as? Obrazovka ?: throw AssertionError("podržené OK na Xboxu nastavení neotevřelo")
            i.waitForIdleSync(); SystemClock.sleep(500)
            assertEquals("rovnou na vstupu", "Vstup: HDMI 3", vyber(o))
            snimek("71-podrzene-ok")
            // Ovladač při držení posílá OK pořád dokola. Vstup se tím nesmí sám přepnout.
            repeat(3) { n -> i.sendKeySync(KeyEvent(SystemClock.uptimeMillis() - 900, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, OK, n + 5)) }
            i.sendKeySync(KeyEvent(SystemClock.uptimeMillis() - 900, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, OK, 0)); i.waitForIdleSync()
            assertEquals("držené OK nic nepřepnulo", listOf(aplikace, xbox), Spousteni.listky(c))
            assertTrue(na { texty(o.window.decorView) }.toString(), na { texty(o.window.decorView) }.any { it == "Xbox" })
            klavesa(OK)
            assertEquals(listOf(aplikace, Listek("hdmi", "1", "Xbox", "xbox")), Spousteni.listky(c)); assertEquals("Vstup: HDMI 1", vyber(o))
            klavesa(ZPET)
            cekej("Zpět vede rovnou na plochu") { o.isFinishing || o.isDestroyed }
            cekej("plocha je zpátky") { na { p.hasWindowFocus() } }
            SystemClock.sleep(600)
            assertEquals("lístky se překreslily s novým vstupem a výběr zůstal na Xboxu, ne na prvním lístku", "Xbox", vybrane(p))
            assertEquals("1", na { listkyV(p.window.decorView).first { it.listek.jmeno == "Xbox" }.listek.cil })
            assertEquals("krátké OK se tím nespustilo", 0, vsechny.hits)

            // Aplikace: výběr, co v nich bude (Fuki 22. 12.). Do té doby bylo podržení obyčejné OK.
            klavesa(VLEVO)
            cekej("Aplikace: ${vybrane(p)}") { vybrane(p) == "Aplikace" }
            podrz()
            // Počítadlo naskočí už při žádosti o otevření, okno samo vznikne až o chvíli později.
            cekej("nastavení se otevřelo podruhé") { nastaveni.hits == 2 && nastaveni.lastActivity != null }
            assertEquals("seznam aplikací se tím neotevřel", 0, vsechny.hits)
            val s = nastaveni.lastActivity; i.waitForIdleSync()
            cekej("je na seznamu aplikací") { na { texty(s.window.decorView) }.any { it == "Seznam aplikací" } }
            klavesa(ZPET); cekej("Zpět vede rovnou na plochu") { s.isFinishing || s.isDestroyed }
            na { p.finish() }

            // Lístek, kde není co nastavit: podržení je obyčejné OK. U Nastavení to otevře jeho hlavní stránku.
            v.listky = listOf(Listek("nastaveni", "", "Nastavení", "nastaveni"), xbox)
            val p2 = otevri()
            cekej("Nastavení: ${vybrane(p2)}") { vybrane(p2) == "Nastavení" }
            podrz()
            // Dokud nové okno nevznikne, hlídač pořád drží to předchozí.
            cekej("obyčejné OK") { nastaveni.hits == 3 && nastaveni.lastActivity.let { it != null && it !== s } }
            val h = nastaveni.lastActivity; i.waitForIdleSync()
            cekej("první sekce: ${vyber(h)}") { vyber(h) == "Plocha a aplikace" }
            na { h.finish(); p2.finish() }
        } finally { i.removeMonitor(nastaveni); i.removeMonitor(vsechny) }
    }

    /** Fuki 20. 12.: „přidáme novinky po každé verzi“. Po aktualizaci se na ploše jednou ukáže, co přibylo. */
    /** Značky u hodin: první stav z panelu se jen zapamatuje, pak svítí to, co přibylo, a po přečtení zhasnou. */
    @Test fun znamkyUHodin() {
        val v = Volby(c); v.domaZna = true
        val pamet = c.getSharedPreferences("znamky", Context.MODE_PRIVATE)
        var stav = Doma.Stav(listOf(Doma.Vzkaz("Máma", "Kup chleba", 1_000)), 2, listOf("Mléko", "Chleba"), "", "", 0)
        fun svit(p: Plocha) = na { (0 until p.znamky.childCount).map { p.znamky.getChildAt(it).contentDescription.toString() } }
        Znamky.zdroj = null
        Doma.zdroj = { stav }
        try {
            val p = otevri()
            cekej("první stav se zapamatoval") { pamet.getStringSet("nakup", null) == setOf("Mléko", "Chleba") }
            SystemClock.sleep(500); assertEquals("poprvé nic nesvítí", emptyList<String>(), svit(p))
            // Přibyl vzkaz, položka v nákupu a vyšla novější verze.
            stav = Doma.Stav(listOf(Doma.Vzkaz("Táta", "Jsem v garáži", 2_000), Doma.Vzkaz("Máma", "Kup chleba", 1_000)), 3, listOf("Mléko", "Chleba", "Máslo"), "", "", 0)
            Znamky.verze(c, BuildConfig.VERSION_CODE + 1)
            na { p.nactiNovinky() }
            cekej("svítí všechny tři: ${svit(p)}") { svit(p) == listOf("nová verze", "nový vzkaz", "přibylo v nákupu") }
            assertTrue("jsou vlevo od hodin a malé", na { p.znamky.width in 1..p.znamky.rootView.width / 8 && p.znamky.getChildAt(0).height < p.znamky.rootView.height / 20 })
            snimek("80-znamky")
            // Výpadek panelu značky verze nezhasne a nové nepřidá.
            Doma.zdroj = { throw java.io.IOException("panel neodpovídá") }
            na { p.nactiNovinky() }
            cekej("zůstala jen verze: ${svit(p)}") { svit(p) == listOf("nová verze") }
            // Člověk otevřel Doma (to dělá obrazovka Doma sama) a nainstaloval novou verzi.
            Doma.zdroj = { stav }
            Znamky.videl(c, stav); Znamky.verze(c, 0)
            na { p.nactiNovinky() }
            cekej("všechno zhaslo: ${svit(p)}") { svit(p).isEmpty() }
        } finally { Doma.zdroj = null }
    }

    /**
     * Fuki 21. 12.: „naše apky by mohly o sobě vědět“. Kino pozná, že TitulkyCZ v projektoru mají venku novější verzi:
     * u hodin svítí značka a v nastavení je řádek, který aplikaci otevře. Po aktualizaci obojí zmizí samo.
     */
    @Test fun naseAplikace() {
        c.getSharedPreferences("nase", Context.MODE_PRIVATE).edit().clear().commit()
        var mam: String? = "0.20.1-fuki53"
        var venku = 55
        Nase.instalace = { mam }; Nase.zdroj = { venku }
        val zdroj = Nase.zdroj
        // Domácí panel do toho nemluví.
        Znamky.zdroj = null; Doma.zdroj = { throw java.io.IOException("panel neodpovídá") }
        try { naseAplikaceKroky({ mam = it }, { venku = it; Nase.zdroj = zdroj }) } finally { Doma.zdroj = null }
    }

    private fun naseAplikaceKroky(mam: (String?) -> Unit, venku: (Int) -> Unit) {
        val p = otevri()
        fun svit() = na { (0 until p.znamky.childCount).map { p.znamky.getChildAt(it).contentDescription.toString() } }
        fun znovu() { na { p.nactiNovinky() }; SystemClock.sleep(300) }
        SystemClock.sleep(500); assertEquals("dokud se Kino nezeptalo, nesvítí nic", emptyList<String>(), svit())
        // Hodinová kontrola se zeptá, plocha si pak jen přečte, co je zapsané.
        Nase.zjisti(c); znovu()
        cekej("svítí značka titulků: ${svit()}") { svit() == listOf("nová verze titulků") }
        snimek("81-znamka-titulku")
        // Výpadek sítě nebo odpověď bez čísla poslední známou verzi nepřepíše.
        Nase.zdroj = { throw java.io.IOException("bez sítě") }; Nase.zjisti(c)
        Nase.zdroj = { 0 }; Nase.zjisti(c); znovu()
        assertEquals("svítí dál", listOf("nová verze titulků"), svit())
        // Nastavení: tečka u sekce Telefon a aktualizace a řádek v ní. Nikde jinde se kvůli tomu nic neposune.
        venku(55)
        val o = spust(Obrazovka::class.java)
        fun napsano() = na { texty(o.window.decorView) }
        cekej("tečka u sekce") { na { o.stecky } == listOf("Telefon a aktualizace") }
        naRadek(o, "Telefon a aktualizace"); klavesa(OK)
        cekej("řádek v sekci: ${napsano()}") { "TitulkyCZ: nainstalovat novou verzi" in napsano() && "fuki53 → fuki55" in napsano() }
        snimek("82-nase-aplikace")
        // OK na řádku pustí stahování a instalaci právě téhle aplikace. Co se nepovede, řekne.
        val chtel = java.util.Collections.synchronizedList(ArrayList<String>())
        Nase.instalator = { a -> chtel += a.balicek; throw java.io.IOException("zkouška bez sítě") }
        naRadek(o, "TitulkyCZ: nainstalovat novou verzi"); klavesa(OK)
        cekej("instalace se pustila a chyba je napsaná: $chtel") { chtel == listOf("cz.titulky.tv.fuki") && "Nepovedlo se: zkouška bez sítě" in napsano() }
        // Aplikace se aktualizovala: řádek zůstane jen jako odkaz na ni a tečka zhasne.
        mam("0.20.1-fuki55")
        o.hledejNovou(); i.waitForIdleSync()
        cekej("už je aktuální: ${napsano()}") { "TitulkyCZ" in napsano() && "fuki55" in napsano() && napsano().none { it.startsWith("TitulkyCZ:") } }
        cekej("tečka zhasla") { na { o.stecky }.isEmpty() }
        // Vyjde další verze a Kino si toho všimne při kontrole z nastavení.
        venku(56)
        o.hledejNovou(); i.waitForIdleSync()
        cekej("nabídka je zpátky: ${napsano()}") { "fuki55 → fuki56" in napsano() && na { o.stecky }.size == 1 }
        // Aplikace v projektoru není: Kino o ní mlčí, i když si verzi pamatuje.
        mam(null)
        o.hledejNovou(); i.waitForIdleSync()
        cekej("bez aplikace žádný řádek: ${napsano()}") { napsano().none { it.startsWith("TitulkyCZ") } }
        assertEquals(emptyList<Nase.Stav>(), Nase.stav(c))
    }

    /**
     * Fuki 21. 12.: „vždy když jdu z Xboxu na Kino a chci zpět, zas ověřuje HDMI“. Druhé Domů na otevřené ploše vrací
     * tam, odkud se přišlo. Stisk sám jde přes službu usnadnění, kterou emulátor zapnout neumí: zkouška proto plochu
     * otevírá stejným pokynem, jaký po stisku posílá služba.
     * Kontrola GPT: první Domů v klidu a ve tmě plochu jen probudí, u novinek jen zavře kartu, teprve další vrací.
     */
    @Test fun druheDomuVraciZpet() {
        fun pokyn(stiskem: Boolean = true) = c.startActivity(Intent(c, Plocha::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(Domu.STISKEM, if (stiskem) SystemClock.uptimeMillis() else 0L))
        fun domu(stiskem: Boolean = true) { pokyn(stiskem); i.waitForIdleSync(); SystemClock.sleep(500); i.waitForIdleSync() }
        fun vpredu() = Plocha.naPopredi != 0L
        val v = Volby(c)
        val pamet = c.getSharedPreferences("novinky", Context.MODE_PRIVATE)
        pamet.edit().clear().putInt("videl", 4).commit()
        Novinky.zdroj = { listOf(Novinky.Zaznam(5, "21. 12. 2026", listOf("Páté"))) }; Novinky.aktualizovano = { true }
        val hra = Listek("app", "com.android.settings", "Zkouška")
        try {
            val p = otevri()
            cekej("plocha je vpředu s novinkami") { vpredu() && na { p.novinkyVidet } }
            SystemClock.sleep(1_100)
            // Nic se z plochy nepustilo: není kam. Novinky zavře stisk, služba sama ne.
            domu(stiskem = false); assertTrue("služba sama kartu nezavírá", na { p.novinkyVidet })
            Spousteni.posledni = hra
            domu(); assertFalse("první Domů jen zavřelo novinky", na { p.novinkyVidet }); assertTrue(vpredu()); assertEquals(5, pamet.getInt("videl", -1))
            // Klid a tma: první Domů jen probudí.
            na { p.klid(true) }; domu(); assertFalse(na { p.vKlidu }); assertTrue("z klidu jen probudit", vpredu())
            na { p.zhasni(true) }; domu(); assertFalse(na { p.zhasnuto || p.vKlidu }); assertTrue("ze tmy jen probudit", vpredu())
            // Plochu vrací služba sama (Projectivy se ukázala) nebo je návrat vypnutý: nic se nespustí.
            domu(stiskem = false); assertTrue(vpredu())
            v.domuZpet = false; domu(); assertTrue("vypnuté v nastavení", vpredu()); v.domuZpet = true
            // Co už v projektoru není, řekne a plocha zůstane, video na pozadí se nezastaví.
            Spousteni.posledni = Listek("app", "cz.neni.tu", "Pryč")
            domu(); assertTrue(vpredu()); assertFalse(na { p.video.stoji })
            // Běžná plocha: Domů pustí to, z čeho se odešlo, a plocha ustoupí.
            Spousteni.posledni = hra
            domu(); cekej("plocha ustoupila aplikaci") { !vpredu() }
            assertEquals("pamatuje si to dál", hra, Spousteni.posledni)
            // Zpátky na plochu (první Domů): hned po otevření se nevrací, ani když stisk přijde dvakrát.
            pokyn(); pokyn()
            cekej("plocha je zase vpředu") { vpredu() }
            SystemClock.sleep(1_500); assertTrue("dvojí stisk nevrátil hned zpátky", vpredu())
            SystemClock.sleep(1_100)
            domu(); cekej("a druhé Domů zase vrací") { !vpredu() }
            // Nastavení Kina ani seznam aplikací nejsou místo, kam se vracet.
            assertNull(Spousteni.spust(c, Listek("nastaveni", "", "Nastavení"))); assertEquals(hra, Spousteni.posledni)
        } finally {
            v.domuZpet = true; Novinky.zdroj = { emptyList() }; Novinky.aktualizovano = null; pamet.edit().putInt("videl", 1000).commit()
            c.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            SystemClock.sleep(1_000)
        }
    }

    /**
     * Kontrola GPT u #55: stahování trvá a člověk mezitím odejde na Xbox. Instalátor mu do hry vyskočit nesmí, soubor
     * počká na další OK. A okno, které nejde otevřít, nesmí shodit nastavení.
     */
    @Test fun instalatorNevyskociPoOdchodu() {
        c.getSharedPreferences("nase", Context.MODE_PRIVATE).edit().clear().commit()
        Nase.instalace = { "0.20.1-fuki53" }; Nase.zdroj = { 56 }
        val okna = i.addMonitor(VsechnyAplikace::class.java.name, null, false)
        val pust = java.util.concurrent.CountDownLatch(1)
        var okno = Intent(c, VsechnyAplikace::class.java)
        Nase.instalator = { pust.await(30, TimeUnit.SECONDS); okno }
        try {
            val o = spust(Obrazovka::class.java)
            fun napsano() = na { texty(o.window.decorView) }
            naRadek(o, "Telefon a aktualizace"); klavesa(OK)
            cekej("řádek je: ${napsano()}") { "TitulkyCZ: nainstalovat novou verzi" in napsano() }
            naRadek(o, "TitulkyCZ: nainstalovat novou verzi"); klavesa(OK)
            cekej("stahuje: ${napsano()}") { napsano().any { it.startsWith("Stahuji TitulkyCZ") } }
            // Odchod (Domů na jinou plochu) a teprve pak stahování doběhne.
            c.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            cekej("nastavení už není vidět") { o.zastaveno }
            pust.countDown()
            // Zastavenému oknu Android schová kořen, proto se čte až jeho obsah.
            cekej("řeklo, že je staženo") { na { texty(o.findViewById(android.R.id.content)) }.any { it.startsWith("Nová verze TitulkyCZ je stažená") } }
            assertEquals("instalátor po odchodu nevyskočil", 0, okna.hits)
            // Návrat do nastavení a další OK: teď se okno otevře.
            Nase.instalator = { okno }
            c.startActivity(Intent(c, Obrazovka::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            cekej("nastavení jsou zpátky") { !o.zastaveno }; i.waitForIdleSync()
            naRadek(o, "TitulkyCZ: nainstalovat novou verzi"); klavesa(OK)
            // Počítadlo naskočí už při žádosti o otevření, okno samo vznikne až o chvíli později.
            cekej("instalace se otevřela") { okna.hits == 1 && okna.lastActivity != null }
            val instalace = okna.lastActivity
            na { instalace.finish() }
            cekej("instalace je pryč a nastavení zpátky") { instalace.isDestroyed && !o.zastaveno }; i.waitForIdleSync()
            // Okno, které projektor otevřít neumí: řekne to a nastavení běží dál.
            okno = Intent().setClassName("cz.neni.tu", "cz.neni.tu.Instalace")
            naRadek(o, "TitulkyCZ: nainstalovat novou verzi"); klavesa(OK)
            cekej("řekne, že to nejde: ${napsano()}") { napsano().any { it.startsWith("Instalaci nejde otevřít") } }
            assertFalse(o.isDestroyed)
        } finally { pust.countDown(); i.removeMonitor(okna) }
    }

    /**
     * Panel přes hru. Okno přes HDMI smí otevřít jen služba usnadnění, tady se panel otevírá jako obyčejné okno přes
     * plochu: zkouší se, co je na něm napsané, že si řekne domácímu panelu, zhasne značky a sám se schová.
     */
    @Test fun panelPresHru() {
        val ted = System.currentTimeMillis()
        val stav = Doma.Stav(listOf(Doma.Vzkaz("Máma", "Kup chleba", ted - 5 * 60_000), Doma.Vzkaz("Táta", "Jsem v garáži", ted - 40 * 60_000)), 3, listOf("Mléko", "Chleba", "Máslo"), "Táta", "Máma", 0)
        val pamet = c.getSharedPreferences("znamky", Context.MODE_PRIVATE); pamet.edit().clear().commit()
        Nase.instalace = { "0.20.1-fuki53" }; Nase.zdroj = { 56 }; Nase.zjisti(c)
        Znamky.verze(c, BuildConfig.VERSION_CODE + 1)
        Doma.zdroj = { stav }
        val panel = Panel(c, android.view.WindowManager.LayoutParams.TYPE_TOAST)
        try {
            val o = Panel.obsah(stav, true, false, false, Znamky.vydana(c), BuildConfig.VERSION_CODE, Nase.stav(c), ted)
            val napsano = texty(na { Panel.pohled(c, o, ted) })
            val verze = "Nová verze Kina 0." + (BuildConfig.VERSION_CODE + 1)
            val vzkazy = "Kup chleba  (Máma, před 5 min)\nJsem v garáži  (Táta, před 40 min)"
            assertTrue("$verze v $napsano", verze in napsano)
            assertTrue("vzkazy v $napsano", vzkazy in napsano)
            for (t in "TitulkyCZ: nová verze fuki56|Vzkazy|Nákup|Mléko, Chleba, Máslo|Myčka|Na řadě je Táta".split("|")) assertTrue("$t v $napsano", t in napsano)
            otevri()
            na { panel.ukaz() }
            assertTrue(na { panel.videt })
            cekej("zeptal se panelu a značky zhasly") { pamet.getStringSet("nakup", null) == setOf("Mléko", "Chleba", "Máslo") && pamet.getLong("vzkaz", 0) == ted - 5 * 60_000 }
            snimek("83-panel-pres-hru")
            na { panel.ukaz() }; assertTrue("druhé otevření nic nerozbije", na { panel.videt })
            na { panel.schovej() }; assertFalse(na { panel.videt })
            // Výpadek domácího panelu: zůstane starší stav a řekne se to.
            val stary = Panel.obsah(stav, true, false, true, 0, BuildConfig.VERSION_CODE, emptyList(), ted)
            assertEquals("Panel teď neodpovídá, tohle je starší stav", stary.poznamka); assertTrue(stary.vzkazy.startsWith("Kup chleba"))
            // Nikdo ho nezavřel: schová se sám.
            Panel.dobaMs = 400
            na { panel.ukaz() }
            cekej("sám se schoval") { !na { panel.videt } }
        } finally { na { panel.schovej() }; Panel.dobaMs = 30_000; Doma.zdroj = null }
    }

    /**
     * Fuki po zkoušce panelu na projektoru: „čekal jsem, že tam budou i lístky“. Šipky a OK dostává panel od služby
     * usnadnění; tady se mu posílají přímo. OK pustí vybraný lístek. Ten, který pod panelem běží, v nabídce není.
     */
    @Test fun listkyNaPaneluPresHru() {
        val DOLU_ = KeyEvent.ACTION_DOWN; val NAHORU_ = KeyEvent.ACTION_UP
        val v = Volby(c)
        val hra = Listek("app", "com.android.settings", "Xbox")
        v.listky = listOf(hra, Listek("vse", "", "Aplikace", "aplikace"), Listek("nastaveni", "", "Nastavení", "nastaveni"))
        val vsechny = i.addMonitor(VsechnyAplikace::class.java.name, null, false)
        val panel = Panel(c, android.view.WindowManager.LayoutParams.TYPE_TOAST)
        fun stisk(kod: Int) = na { panel.klavesa(kod, DOLU_) && panel.klavesa(kod, NAHORU_) }
        try {
            // Plocha se neotevírá: po aktualizaci by si sama přidala lístek Televize a pořadí by nesedělo.
            assertEquals(listOf("Xbox", "Aplikace", "Nastavení"), Spousteni.listky(c).map { it.jmeno })
            // Jako by pod panelem běžel Xbox, puštěný z plochy.
            Spousteni.posledni = hra; Domu.spusteno = SystemClock.uptimeMillis()
            assertFalse("schovaný panel si klávesy nebere", stisk(KeyEvent.KEYCODE_DPAD_DOWN))
            na { panel.ukaz() }
            val prazdne = Panel.obsah(null, false, false, false, 0, BuildConfig.VERSION_CODE, emptyList(), 0)
            fun napsano(vyber: Int) = texty(na { Panel.pohled(c, prazdne, 0, Panel.Mrizka(c, v.listky, HashMap()).also { it.vyber(vyber) }) })
            for (t in "OK otevře: Aplikace|Šipky a OK: přepnout  •  Zpět: zavřít  •  Domů: plocha Kino".split("|")) assertTrue("$t v ${napsano(1)}", t in napsano(1))
            snimek("85-panel-s-listky")
            // Hlasitost a jiné klávesy panel nechá projít. Šipky si bere.
            assertFalse(na { panel.klavesa(KeyEvent.KEYCODE_VOLUME_UP, DOLU_) })
            // Lístek, který pod panelem běží (Xbox), v nabídce není: zbývají Aplikace a Nastavení.
            assertEquals(listOf("Aplikace", "Nastavení"), na { panel.nabidka })
            assertTrue(stisk(KeyEvent.KEYCODE_DPAD_RIGHT)); assertEquals(1, na { panel.vyber }); assertTrue(stisk(KeyEvent.KEYCODE_DPAD_LEFT)); assertEquals(0, na { panel.vyber })
            // Puštění OK bez stisku (stisk přišel dřív, než panel svítil) nic nespustí.
            assertTrue(na { panel.klavesa(KeyEvent.KEYCODE_DPAD_CENTER, NAHORU_) }); assertTrue(na { panel.videt }); assertEquals(0, vsechny.hits)
            // OK lístek pustí a panel zmizí.
            assertTrue(stisk(KeyEvent.KEYCODE_DPAD_CENTER))
            cekej("seznam aplikací se otevřel") { vsechny.hits == 1 }
            assertFalse(na { panel.videt })
            vsechny.lastActivity?.let { a -> na { a.finish() } }
            // Zpět panel zavře a nic nepustí.
            na { panel.ukaz() }; assertTrue(stisk(KeyEvent.KEYCODE_BACK)); assertFalse(na { panel.videt }); assertEquals(1, vsechny.hits)
            // Rychle zavřít a zase otevřít: starý panel ještě odjíždí, nový svítí a po chvíli tam pořád je.
            na { panel.ukaz(); panel.schovej(); panel.ukaz() }; SystemClock.sleep(600); assertTrue(na { panel.videt })
            na { panel.schovej() }
            // Nastavení otevřené z panelu nad hrou: panel vyvolaný tam ví, že na Xboxu nejsem, a nabídne ho.
            cekej("žádná obrazovka Kina vepředu") { Vpredu.obrazovka == null || Vpredu.obrazovka == VsechnyAplikace::class.java }
            val o = spust(Obrazovka::class.java)
            cekej("nastavení je vepředu") { Vpredu.obrazovka == Obrazovka::class.java }
            na { panel.ukaz() }; assertEquals(listOf("Xbox", "Aplikace", "Nastavení"), na { panel.nabidka })
            na { panel.schovej(); o.finish() }
            cekej("nastavení odešlo") { Vpredu.obrazovka != Obrazovka::class.java }
        } finally { na { panel.schovej(hned = true) }; i.removeMonitor(vsechny); Domu.spusteno = 0 }
    }

    /** Panel se musí vejít na výšku plátna i v nejhorším případě: dvanáct lístků, dlouhé vzkazy, dvě nové verze a výpadek. */
    @Test fun panelSeVejdeNaVysku() {
        val ted = System.currentTimeMillis()
        val stav = Doma.Stav((1..3).map { Doma.Vzkaz("Máma", "Dlouhý vzkaz číslo $it, který se na jeden řádek panelu opravdu nevejde", ted) }, 30, (1..12).map { "Položka nákupu $it" }, "Táta", "Máma", 0)
        val o = Panel.obsah(stav, true, false, true, BuildConfig.VERSION_CODE + 1, BuildConfig.VERSION_CODE, listOf(Nase.Stav(Nase.TITULKY, 53, 56)), ted)
        val u = c.resources.displayMetrics.widthPixels / 1920f
        val obrazky = HashMap<Int, Bitmap>()
        for (pocet in 0..Listek.NEJVYS) {
            val listky = (0 until pocet).map { if (it % 2 == 0) Listek("hdmi", "1", "Xbox", "xbox") else Listek("app", "com.android.settings", "Aplikace číslo $it") }
            val vyska = na { Panel.pohled(c, o, ted, if (pocet == 0) null else Panel.Mrizka(c, listky, obrazky).also { it.vyber(pocet - 1) }).apply {
                measure(View.MeasureSpec.makeMeasureSpec((Panel.SIRKA * u).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)) }.measuredHeight }
            assertTrue("$pocet lístků: ${vyska / u} z 1080", vyska <= 1070 * u)
        }
        assertTrue("obrázek na panelu je zmenšený a načtený jednou", obrazky.size == 1 && obrazky.values.single().width == 320)
    }

    /** Snímek na posouzení: panel s opravdovými lístky přes pestré pozadí. */
    @Test fun panelSObrazky() {
        val v = Volby(c)
        val xbox = Listek("hdmi", "1", "Xbox", "xbox")
        v.listky = listOf(xbox, Listek("tv", "", "Televize", "televize"), Listek("app", "com.android.settings", "Plex", "plex"), Listek("app", "com.android.settings", "YouTube", "youtube"), Listek("doma", "", "Doma"), Listek("nastaveni", "", "Nastavení", "nastaveni"))
        val ted = System.currentTimeMillis()
        Doma.zdroj = { Doma.Stav(listOf(Doma.Vzkaz("Máma", "Kup chleba", ted - 5 * 60_000)), 4, listOf("Eidam", "Mléčná rýže", "Okurky", "Máslo"), "Táta", "Máma", 0) }
        val panel = Panel(c, android.view.WindowManager.LayoutParams.TYPE_TOAST)
        try {
            Spousteni.posledni = xbox; Domu.spusteno = SystemClock.uptimeMillis()
            na { panel.ukaz() }; assertFalse("Xbox" in na { panel.nabidka })
            SystemClock.sleep(1_000); snimek("86-panel-s-obrazky")
            na { panel.klavesa(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.ACTION_DOWN) }; assertEquals(3, na { panel.vyber })
            snimek("87-panel-dalsi-listek")
        } finally { na { panel.schovej(hned = true) }; Doma.zdroj = null; Domu.spusteno = 0 }
    }

    /** Obojí jde v Nastavení → Start a ovladač vypnout. Bez služby usnadnění řádky řeknou, proč nic nedělají. */
    @Test fun prepinaceDomuAPanelu() {
        val v = Volby(c); v.domuZpet = true; v.panel = true
        try {
            val o = spust(Obrazovka::class.java)
            fun napsano() = na { texty(o.window.decorView) }
            naRadek(o, "Start a ovladač"); klavesa(OK)
            naRadek(o, "Druhé Domů vrátí zpět"); assertEquals("Druhé Domů vrátí zpět: zapnuto", vyber(o))
            val nebezi = "Funguje, jen když tlačítko Domů otevírá Kino"
            assertTrue("v emulátoru služba neběží a řádek to dole přizná: ${napsano()}", nebezi in napsano())
            klavesa(OK); cekej("návrat vypnutý: ${vyber(o)}") { !Volby(c).domuZpet && vyber(o) == "Druhé Domů vrátí zpět: vypnuto" }
            naRadek(o, "Podržené Domů ukáže panel"); klavesa(OK); cekej("panel vypnutý: ${vyber(o)}") { !Volby(c).panel && vyber(o) == "Podržené Domů ukáže panel: vypnuto" }
            klavesa(OK); cekej("a zase zapnutý") { Volby(c).panel }
            assertTrue("i tenhle: ${napsano()}", nebezi in napsano())
            naRadek(o, "Zkusit panel"); klavesa(OK)
            cekej("řekne, co chybí: ${napsano()}") { napsano().any { it.startsWith("Nejdřív v Usnadnění zapni") } }
            snimek("84-projektor-domu-a-panel")
        } finally { v.domuZpet = true; v.panel = true }
    }

    @Test fun novinkyPoNoveVerzi() {
        val pamet = c.getSharedPreferences("novinky", Context.MODE_PRIVATE)
        val v = Volby(c); v.domaZna = true
        v.listky = listOf(Listek("vse", "", "Aplikace", "aplikace"), Listek("nastaveni", "", "Nastavení", "nastaveni"))
        Novinky.zdroj = { listOf(Novinky.Zaznam(5, "20. 12. 2026", listOf("Páté A", "Páté B")), Novinky.Zaznam(4, "19. 12. 2026", listOf("Čtvrté"))) }
        val vsechny = i.addMonitor(VsechnyAplikace::class.java.name, null, false)
        // Čerstvý emulátor je v dotykovém režimu a lístek by neměl výběr.
        i.setInTouchMode(false)
        fun zavri(p: Plocha) { na { p.finish() }; cekej("plocha se zavřela") { p.isDestroyed } }
        try {
            // Čistá instalace: všechno je nové, neukáže se nic.
            pamet.edit().clear().commit(); Novinky.aktualizovano = { false }
            val prvni = otevri()
            assertFalse(na { prvni.novinkyVidet }); assertEquals(5, pamet.getInt("videl", -1)); zavri(prvni)

            // Aktualizace na verzi, která novinky poprvé umí: jen poslední záznam.
            pamet.edit().clear().commit(); Novinky.aktualizovano = { true }
            val p = otevri()
            assertTrue(na { p.novinkyVidet })
            val t = na { texty(p.window.decorView) }
            assertTrue(t.toString(), "Co je nového" in t && "•  Páté A" in t && "•  Páté B" in t && t.any { it.startsWith("Verze ") })
            assertFalse("starší záznam ne: $t", t.any { "Čtvrté" in it })
            snimek("70-novinky")
            // Kontrola GPT u #51: klidová a zhasnutá plocha nesmí svítit textem. Karta se schová, ale přečtená není.
            na { p.klid(true) }
            assertFalse("v klidu není na plátně", na { p.novinkyNaPlatne }); assertTrue(na { p.novinkyVidet })
            na { p.zhasni(true) }
            assertTrue(na { p.zhasnuto }); assertFalse("ani ve tmě", na { p.novinkyNaPlatne }); assertEquals(4, pamet.getInt("videl", -1))
            // První stisk jen probudí a kartu vrátí. Teprve další ji zavře a lístek pod ní se nespustí.
            klavesa(OK)
            assertFalse(na { p.zhasnuto }); assertFalse(na { p.vKlidu })
            assertTrue("po probuzení je zpátky", na { p.novinkyNaPlatne }); assertEquals("a pořád nepřečtená", 4, pamet.getInt("videl", -1)); assertEquals(0, vsechny.hits)
            klavesa(OK)
            assertFalse(na { p.novinkyVidet }); assertEquals(0, vsechny.hits); assertEquals(5, pamet.getInt("videl", -1))
            klavesa(OK)
            val a = vsechny.waitForActivityWithTimeout(8_000) ?: throw AssertionError("druhé OK už má lístek otevřít")
            na { a.finish() }; zavri(p)

            // Podruhé už nic. Až přijde další záznam, ukáže se jen ten. I Zpět kartu jen zavře.
            val znovu = otevri(); assertFalse(na { znovu.novinkyVidet }); zavri(znovu)
            Novinky.zdroj = { listOf(Novinky.Zaznam(6, "21. 12. 2026", listOf("Šesté")), Novinky.Zaznam(5, "20. 12. 2026", listOf("Páté A"))) }
            val dalsi = otevri()
            val d = na { texty(dalsi.window.decorView) }
            assertTrue(d.toString(), "•  Šesté" in d && d.none { "Páté" in it })
            klavesa(ZPET)
            assertFalse(na { dalsi.novinkyVidet }); assertFalse("plocha zůstala", dalsi.isFinishing); assertEquals(6, pamet.getInt("videl", -1))
            zavri(dalsi)

            // Kontrola GPT u #51: kliknutí myší v místě lístku kartu zavře a lístek pod ní nespustí.
            Novinky.zdroj = { listOf(Novinky.Zaznam(7, "22. 12. 2026", listOf("Sedmé"))) }
            val mys = otevri()
            assertTrue(na { mys.novinkyNaPlatne })
            val (x, y) = na { listkyV(mys.window.decorView).first().let { l -> IntArray(2).also(l::getLocationOnScreen).let { m -> (m[0] + l.width / 2f) to (m[1] + l.height / 2f) } } }
            val odkdy = SystemClock.uptimeMillis()
            for (akce in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP))
                android.view.MotionEvent.obtain(odkdy, SystemClock.uptimeMillis(), akce, x, y, 0).let { e -> e.source = android.view.InputDevice.SOURCE_MOUSE; i.sendPointerSync(e); e.recycle() }
            i.waitForIdleSync(); SystemClock.sleep(800)
            assertFalse("kliknutí kartu zavřelo", na { mys.novinkyVidet }); assertEquals(7, pamet.getInt("videl", -1))
            assertEquals("a lístek pod ní se neotevřel", 1, vsechny.hits)
        } finally { i.removeMonitor(vsechny); Novinky.zdroj = { emptyList() }; Novinky.aktualizovano = null; pamet.edit().putInt("videl", 1000).commit(); i.setInTouchMode(false) }
    }

    /** Totéž z druhé strany: nastavení otevřené rovnou na Televizi, Plexu a na lístku, a co dělá Zpět. */
    @Test fun nastaveniOtevreneRovnouNaMiste() {
        val v = Volby(c); v.domaZna = true
        val xbox = Listek("hdmi", "3", "Xbox", "xbox"); val aplikace = Listek("vse", "", "Aplikace", "aplikace")
        v.listky = listOf(aplikace, xbox)
        fun rovnou(kam: String, ktery: Int = -1) = (i.startActivitySync(Intent(c, Obrazovka::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(Spousteni.KAM, kam).putExtra(Spousteni.KTERY, ktery)) as Obrazovka).also { i.waitForIdleSync(); SystemClock.sleep(400) }
        fun zavrena(o: Obrazovka) = o.isFinishing || o.isDestroyed

        val tv = rovnou("tv")
        assertEquals("Chráněné pořady ČT: zapnuto", vyber(tv))
        klavesa(ZPET); cekej("z Televize rovnou pryč") { zavrena(tv) }

        val plex = rovnou("plex")
        assertTrue(na { texty(plex.window.decorView) }.toString(), na { texty(plex.window.decorView) }.any { it == "Filmy z Plexu" })
        klavesa(ZPET); cekej("z Plexu rovnou pryč") { zavrena(plex) }

        // Lístek: Přesunout potřebuje pod sebou seznam lístků. Po přesunu se Zpět chová jako v běžném nastavení.
        val l = rovnou("listek", 1)
        assertEquals("Vstup: HDMI 3", vyber(l))
        naRadek(l, "Přesunout"); klavesa(OK); klavesa(NAHORU); klavesa(OK)
        assertEquals(listOf(xbox, aplikace), Spousteni.listky(c)); assertTrue(vyber(l), vyber(l).startsWith("1.  Xbox"))
        // Kontrola GPT u #50: po přesunu je to běžné nastavení. Zpět z jiného lístku vede do seznamu, ne ven.
        naRadek(l, "2.  Aplikace"); klavesa(OK); assertEquals("Přesunout", vyber(l))
        klavesa(ZPET); assertTrue("zpátky v seznamu: ${vyber(l)}", vyber(l).startsWith("2.  Aplikace")); assertFalse(zavrena(l))
        naRadek(l, "1.  Xbox"); klavesa(OK); assertEquals("Vstup: HDMI 3", vyber(l))
        klavesa(ZPET); assertTrue("i z téhož lístku podruhé: ${vyber(l)}", vyber(l).startsWith("1.  Xbox")); assertFalse(zavrena(l))
        klavesa(ZPET); assertTrue("ze seznamu o stránku výš: ${vyber(l)}", vyber(l).startsWith("Lístky na ploše")); assertFalse(zavrena(l))
        klavesa(ZPET); assertEquals("a pak na jméno sekce", "Plocha a aplikace", vyber(l)); assertFalse(zavrena(l))
        klavesa(ZPET); cekej("a ze sekcí ven") { zavrena(l) }

        // Lístek, který tam není (mezitím ho odebral telefon): otevře se seznam lístků, nic nespadne.
        val neni = rovnou("listek", 7)
        assertTrue(vyber(neni), vyber(neni).startsWith("1.  Xbox"))
        klavesa(ZPET); cekej("ze seznamu rovnou pryč") { zavrena(neni) }
    }

    /**
     * Kontrola GPT u #50: nová verze se najde, až když je otevřená sekce Telefon a aktualizace. Řádek instalace má
     * přibýt hned, ne až po návratu, a výběr má zůstat na řádku, na kterém byl. Issue #70: v ostatních sekcích se kvůli
     * tomu nic neposune, jen se vlevo rozsvítí tečka.
     */
    @Test fun novaVerzePribudeIVOtevreneSekci() {
        fun cekaNaVerzi(): java.util.concurrent.CountDownLatch { val pust = java.util.concurrent.CountDownLatch(1); Aktualizace.zdroj = { pust.await(30, java.util.concurrent.TimeUnit.SECONDS); Aktualizace.Nova(999, "https://priklad.test/kino.apk", 1, "00") }; return pust }
        fun napsano(o: android.app.Activity) = na { texty(o.window.decorView) }
        val INSTALACE = "Nainstalovat novou verzi 0.999"

        var pust = cekaNaVerzi()
        val o = spust(Obrazovka::class.java)
        naRadek(o, "Telefon a aktualizace"); klavesa(OK); naRadek(o, "Zkontrolovat nová videa a verzi")
        assertFalse(napsano(o).toString(), INSTALACE in napsano(o)); assertTrue(na { o.stecky }.isEmpty())
        pust.countDown()
        cekej("řádek instalace přibyl bez návratu ze stránky: ${napsano(o)}") { INSTALACE in napsano(o) }
        assertTrue("výběr zůstal na kontrole: ${vyber(o)}", vyber(o).startsWith("Zkontrolovat nová videa a verzi"))
        assertEquals("tečka u sekce", listOf("Telefon a aktualizace"), na { o.stecky }); snimek("27-nova-verze")

        // Kontrola GPT, druhé kolo: další kontrola na téže stránce. Novější verze řádek přepíše, žádná ho sebere.
        fun kontrola(cislo: Int?) { Aktualizace.zdroj = { cislo?.let { Aktualizace.Nova(it, "https://priklad.test/kino.apk", 1, "00") } }; o.hledejNovou(); i.waitForIdleSync() }
        fun nabidky() = napsano(o).filter { it.startsWith("Nainstalovat novou verzi") }
        kontrola(1000)
        cekej("řádek nabízí novější verzi: ${nabidky()}") { nabidky() == listOf("Nainstalovat novou verzi 0.1000") }
        assertTrue("výběr zůstal na kontrole: ${vyber(o)}", vyber(o).startsWith("Zkontrolovat nová videa a verzi"))
        kontrola(null)
        cekej("nabídka zmizela: ${nabidky()}") { nabidky().isEmpty() && na { o.stecky }.isEmpty() }
        assertTrue("výběr zůstal na kontrole: ${vyber(o)}", vyber(o).startsWith("Zkontrolovat nová videa a verzi"))
        // Zmizí i pod rukama: výběr z řádku instalace přejde na řádek, který je teď na jeho místě.
        kontrola(1000); cekej("zase je") { nabidky().size == 1 }
        klavesa(DOLU); assertEquals("instalace je hned pod kontrolou", "Nainstalovat novou verzi 0.1000", vyber(o))
        kontrola(null)
        cekej("nabídka zmizela: ${nabidky()}") { nabidky().isEmpty() }
        assertEquals("Novinky", vyber(o))
        na { o.finish() }

        // Ostatní sekce: přibude jen tečka, řádky ani výběr se nehnou.
        pust = cekaNaVerzi()
        val h = spust(Obrazovka::class.java)
        naRadek(h, "Televize a Plex"); klavesa(OK); klavesa(DOLU)
        fun beze() = napsano(h).filter { !it.startsWith("Hledám novou") }
        val pred = beze(); val misto = na { h.kdeNaPlatne }
        pust.countDown()
        cekej("tečka se rozsvítila") { na { h.stecky } == listOf("Telefon a aktualizace") }
        cekej("jinak je všechno stejné: ${beze()}") { beze() == pred && na { h.kdeNaPlatne } == misto }; assertEquals("Prima sport v Televizi: zapnuto", vyber(h))
        na { h.finish() }
    }

    /** Lístek Doma se přidává sám. Když přibude mezi výběrem lístku a potvrzením, operace se nesmí trefit do jiného. */
    @Test fun listekSeNezameniKdyzSeSeznamZmeniPodRukama() {
        val v = Volby(c)
        val xbox = Listek("hdmi", "3", "Xbox", "xbox"); val aplikace = Listek("vse", "", "Aplikace", "aplikace"); val nastaveni = Listek("nastaveni", "", "Nastavení", "nastaveni")
        fun jmena() = Spousteni.listky(c).map { it.jmeno }
        fun znovu() { v.listky = listOf(xbox, aplikace, nastaveni); v.domaZna = false }
        znovu()
        Doma.zdroj = { Doma.Stav(emptyList(), 0, emptyList(), "", "", 0) }
        try {
            val o = spust(Obrazovka::class.java)
            fun naRadek(zacatek: String) = naRadek(o, zacatek)
            fun rika(co: String) = assertTrue("čekám „$co“ v ${na { texty(o.window.decorView) }}", na { texty(o.window.decorView) }.any { co in it })
            naRadek("Plocha"); klavesa(OK); naRadek("Lístky na ploše"); klavesa(OK)

            // Odebrání: nabídka pro Nastavení na 3. místě, mezitím přibude Doma před Aplikace.
            naRadek("3.  Nastavení"); klavesa(OK); assertEquals("Přesunout", vyber(o))
            Doma.nabidni(c); assertEquals(listOf("Xbox", "Doma", "Aplikace", "Nastavení"), jmena())
            klavesa(DOLU); assertEquals("Odebrat", vyber(o)); klavesa(OK)
            assertEquals("odebralo se Nastavení, ne Aplikace ze starého 3. místa", listOf("Xbox", "Doma", "Aplikace"), jmena()); rika("Nastavení: odebráno")

            // Přesun, nabídka otevřená před změnou: bere se Nastavení, ne to, co teď stojí na jeho starém místě.
            znovu()
            klavesa(ZPET); naRadek("Lístky na ploše"); klavesa(OK)
            naRadek("3.  Nastavení"); klavesa(OK)
            Doma.nabidni(c)
            assertEquals("Přesunout", vyber(o)); klavesa(OK); klavesa(NAHORU); klavesa(OK)
            assertEquals(listOf("Xbox", "Doma", "Nastavení", "Aplikace"), jmena()); rika("Uloženo")

            // Přesun už běží a seznam se změní: stará kopie se neuloží, Doma nezmizí a člověk se to dozví.
            znovu()
            klavesa(ZPET); naRadek("Lístky na ploše"); klavesa(OK)
            naRadek("1.  Xbox"); klavesa(OK); naRadek("Přesunout"); klavesa(OK); klavesa(DOLU)
            Doma.nabidni(c)
            klavesa(OK)
            assertEquals("nic se nepřepsalo", listOf("Xbox", "Doma", "Aplikace", "Nastavení"), jmena()); rika("Seznam se mezitím změnil")
            // A napodruhé už to jde.
            naRadek("1.  Xbox"); klavesa(OK); naRadek("Přesunout"); klavesa(OK); klavesa(DOLU); klavesa(OK)
            assertEquals(listOf("Doma", "Xbox", "Aplikace", "Nastavení"), jmena())

            // Lístek, který mezitím zmizel úplně (odebral ho telefon), se neodebere podruhé ani nic jiného místo něj.
            naRadek("2.  Xbox"); klavesa(OK)
            v.listky = Spousteni.listky(c).filter { it != xbox }
            naRadek("Odebrat"); klavesa(OK)
            assertEquals(listOf("Doma", "Aplikace", "Nastavení"), jmena()); rika("Seznam se mezitím změnil")
            na { o.finish() }
        } finally { Doma.zdroj = null }
    }

    /** Telefon umí uložit dva stejné lístky. Ovladač musí pracovat s tím, který člověk vybral, ne s prvním stejným. */
    @Test fun dvaStejneListkyOvladacNezameni() {
        val v = Volby(c)
        val hdmi = Listek("hdmi", "1", "HDMI 1", "hdmi1"); val aplikace = Listek("vse", "", "Aplikace", "aplikace")
        v.listky = listOf(hdmi, aplikace, hdmi); v.domaZna = true
        val o = spust(Obrazovka::class.java)
        fun naRadek(zacatek: String) = naRadek(o, zacatek)
        fun rika(co: String) = assertTrue("čekám „$co“ v ${na { texty(o.window.decorView) }}", na { texty(o.window.decorView) }.any { co in it })
        naRadek("Plocha"); klavesa(OK); naRadek("Lístky na ploše"); klavesa(OK)
        naRadek("3.  HDMI 1"); klavesa(OK); assertEquals("u lístku pro HDMI je vstup první", "Vstup: HDMI 1", vyber(o)); naRadek("Odebrat"); klavesa(OK)
        assertEquals("odebral se třetí, ne první", listOf(hdmi, aplikace), Spousteni.listky(c))

        v.listky = listOf(hdmi, aplikace, hdmi)
        klavesa(ZPET); naRadek("Lístky na ploše"); klavesa(OK)
        naRadek("3.  HDMI 1"); klavesa(OK); naRadek("Přesunout"); klavesa(OK); klavesa(NAHORU); klavesa(OK)
        assertEquals("přesunul se třetí", listOf(hdmi, hdmi, aplikace), Spousteni.listky(c))

        // Seznam se změnil a stejné lístky jsou dva: který z nich člověk myslel, už říct nejde. Nic se nestane.
        v.listky = listOf(hdmi, aplikace, hdmi)
        klavesa(ZPET); naRadek("Lístky na ploše"); klavesa(OK)
        naRadek("3.  HDMI 1"); klavesa(OK)
        v.listky = listOf(aplikace, hdmi, hdmi)
        naRadek("Odebrat"); klavesa(OK)
        assertEquals(listOf(aplikace, hdmi, hdmi), Spousteni.listky(c)); rika("Seznam se mezitím změnil")
        naRadek("3.  HDMI 1"); klavesa(OK)
        v.listky = listOf(hdmi, hdmi, aplikace)
        naRadek("Přesunout"); klavesa(OK)
        rika("Seznam se mezitím změnil"); assertTrue("přesun ani nezačal: ${vyber(o)}", na { texty(o.window.decorView) }.none { "přesouváš" in it })
        assertEquals(listOf(hdmi, hdmi, aplikace), Spousteni.listky(c))
        na { o.finish() }
    }

    private fun listkyV(v: View): List<ListekView> = if (v is ListekView) listOf(v) else if (v is ViewGroup) (0 until v.childCount).flatMap { listkyV(v.getChildAt(it)) } else emptyList()

    /** Fuki 18. 12.: „nastavení vizuál a tam udělat náhled… a v náhledu hned vidět, jak to bude vypadat. Ať nezkouším naslepo.“ */
    @Test fun vzhledPlochySNahledem() {
        val v = Volby(c); v.domaZna = true
        val o = spust(Obrazovka::class.java)
        fun naRadek(zacatek: String) = naRadek(o, zacatek)
        fun <T> nahled(f: (List<ListekView>) -> T) = na { f(listkyV(o.nahled)) }
        assertEquals("mimo stránku vzhledu náhled není", View.GONE, na { o.nahled.visibility })
        naRadek("Plocha"); klavesa(OK); naRadek("Vzhled plochy: natržený a záře"); klavesa(OK)
        assertEquals(Podoba(), v.podoba)
        assertEquals(View.VISIBLE, na { o.nahled.visibility })
        // Tři lístky z plochy, prostřední vybraný a natržený, krajní ztlumené.
        assertEquals(Spousteni.listky(c).take(3).map { it.jmeno }, nahled { n -> n.map { it.listek.jmeno } })
        assertEquals(listOf(false, true, false), nahled { n -> n.map { it.vybrany } })
        assertEquals(listOf(ListekView.TLUMENY, 1f, ListekView.TLUMENY), nahled { n -> n.map { it.alpha } })
        assertEquals(listOf(1f, 1.06f, 1f), nahled { n -> n.map { it.scaleX } })
        assertEquals("náhled je poloviční", Vzhled(c).px(276 * Vzhled.NAHLED), nahled { it[0].width })
        snimek("40-vzhled")
        // Promítání, nebo původní plocha.
        naRadek("Plocha: promítání"); klavesa(OK); assertEquals("Plocha: původní", vyber(o)); assertFalse(v.promitani); klavesa(OK); assertTrue(v.promitani)
        // V nabídce ukazuje náhled každou možnost, na které ovladač stojí. Uloží se až po OK.
        naRadek("Vybraný lístek"); assertEquals("Vybraný lístek: natržený a záře", vyber(o)); klavesa(OK); assertEquals("natržený a záře: vybráno", vyber(o))
        val moznosti = Podoba.VYBER.map { it.second }
        for (m in moznosti) { while (vyber(o).substringBefore(":") != m) klavesa(if (moznosti.indexOf(vyber(o).substringBefore(":")) < moznosti.indexOf(m)) DOLU else NAHORU)
            assertEquals("náhled ukazuje $m", Podoba.VYBER.first { it.second == m }.first, nahled { it[1].podoba.vyber }) }
        assertEquals("a nic se neuložilo", Podoba(), v.podoba); klavesa(ZPET); assertEquals("Zpět nechá, co bylo", Podoba.NATRZENY_ZARE, nahled { it[1].podoba.vyber })
        fun nastav(popis: String, hodnota: String) { naRadek(popis); klavesa(OK); for (k in listOf(DOLU, NAHORU)) repeat(8) { if (vyber(o).substringBefore(":") != hodnota) klavesa(k) }; assertEquals(hodnota, vyber(o).substringBefore(":")); klavesa(OK); assertEquals("$popis: $hodnota", vyber(o)) }
        val NATRZENY = Podoba.VYBER.first { it.first == Podoba.NATRZENY }.second; val RAMECEK = Podoba.VYBER.first { it.first == Podoba.RAMECEK }.second
        nastav("Vybraný lístek", NATRZENY); assertEquals(Podoba.NATRZENY, v.podoba.vyber); assertEquals(Podoba.NATRZENY, nahled { it[1].podoba.vyber })
        naRadek("Síla záře"); assertEquals("Síla záře: bez záře", vyber(o)); klavesa(OK)
        assertEquals("bez záře není co měnit", 50, v.podoba.zare); assertTrue(na { texty(o.window.decorView) }.any { "Záři má jen" in it })
        nastav("Vybraný lístek", RAMECEK)
        assertTrue("stará hláška po další změně zmizí", na { texty(o.window.decorView) }.none { "Záři má jen" in it })
        assertEquals(Podoba.RAMECEK, v.podoba.vyber); assertEquals("rámeček se zvětší víc", 1.09f, nahled { it[1].scaleX }, 0.001f)
        nastav("Síla záře", "75 %"); assertEquals(75, v.podoba.zare); nastav("Síla záře", "0 %"); assertEquals(0, v.podoba.zare); nastav("Síla záře", "100 %"); assertEquals(100, nahled { it[1].podoba.zare })
        snimek("42-vzhled-ramecek")
        naRadek("Ostatní lístky: ztlumit"); klavesa(OK)
        assertFalse(v.podoba.tlumit); assertEquals(listOf(1f, 1f, 1f), nahled { n -> n.map { it.alpha } }); assertEquals("Ostatní lístky: nechat svítit", vyber(o))
        nastav("Pruh pod lístky", "světlý"); assertEquals(2, v.podoba.pruh)
        nastav("Velikost lístků", "velké"); assertEquals(2, v.podoba.velikost); assertEquals(Vzhled(c).px(316 * Vzhled.NAHLED), nahled { it[0].width })
        snimek("43-vzhled-svetly-velke")
        nastav("Velikost lístků", "malé"); assertEquals(0, v.podoba.velikost); assertEquals(Vzhled(c).px(236 * Vzhled.NAHLED), nahled { it[0].width })
        naRadek("Vrátit výchozí vzhled"); klavesa(OK)
        assertEquals(Podoba(), v.podoba); assertEquals(Podoba(), nahled { it[1].podoba }); assertTrue(na { texty(o.window.decorView) }.any { "zase výchozí" in it })
        // Rozložení: se čtyřmi lístky se všechny vejdou celé, náhled útržky neukazuje a věta dole to říká.
        naRadek("Rozložení lístků: velké a útržky"); assertTrue(na { texty(o.window.decorView) }.any { "vejdou všechny celé" in it })
        // S devíti lístky zůstanou tři velké. Náhled ukáže dva velké a tři útržky, prostřední velký je vybraný.
        v.listky = devet
        klavesa(OK); assertFalse(v.podoba.utrzky); assertEquals("Rozložení lístků: všechny stejné", vyber(o)); assertEquals(listOf(false, false, false), nahled { n -> n.map { it.maly } })
        klavesa(OK); assertTrue(v.podoba.utrzky); assertTrue(na { texty(o.window.decorView) }.any { "Teď: 3 velké" in it })
        assertEquals(listOf(false, false, true, true, true), nahled { n -> n.map { it.maly } }); assertEquals(listOf(false, true, false, false, false), nahled { n -> n.map { it.vybrany } })
        assertEquals(Vzhled(c).px(82 * Vzhled.NAHLED), nahled { it[2].width })
        assertEquals("výřez kolem přechodu: poslední dva celé a útržky za nimi", devet.subList(1, 6).map { it.jmeno }, nahled { n -> n.map { it.listek.jmeno } })
        snimek("50-vzhled-utrzky")
        // Kontrola GPT u #41: šest středních dá na ploše pět celých a jediný útržek. Náhled nesmí ukázat tři.
        v.listky = devet.take(6)
        klavesa(OK); klavesa(OK)
        assertTrue(na { texty(o.window.decorView) }.any { "Teď: 5 velkých" in it })
        assertEquals(devet.subList(3, 6).map { it.jmeno }, nahled { n -> n.map { it.listek.jmeno } })
        assertEquals("jediný útržek je šestý lístek", listOf(false, false, true), nahled { n -> n.map { it.maly } }); assertEquals(listOf(false, true, false), nahled { n -> n.map { it.vybrany } })
        // Dvanáct velkých se nevejde ani se dvěma celými a věta dole to říká.
        v.listky = devet + (1..3).map { Listek("app", "cz.priklad.a$it", "Další $it") }
        nastav("Velikost lístků", "velké"); naRadek("Rozložení lístků")
        assertTrue(na { texty(o.window.decorView) }.any { "Teď: 2 velké" in it && "řada se posouvá" in it })
        assertEquals(listOf(false, false, true, true, true), nahled { n -> n.map { it.maly } }); assertEquals(devet.take(5).map { it.jmeno }, nahled { n -> n.map { it.listek.jmeno } })
        nastav("Velikost lístků", "střední"); naRadek("Rozložení lístků"); assertTrue("dvanáct středních se vejde", na { texty(o.window.decorView) }.none { "řada se posouvá" in it })
        // O stránku výš náhled zmizí.
        klavesa(ZPET); assertEquals(View.GONE, na { o.nahled.visibility }); assertEquals("Vzhled plochy: natržený a záře", vyber(o))
        na { o.finish() }
    }

    /** Plocha se řídí tím, co je v nastavení vzhledu: velikost lístků, pruh, ztlumení a natržený vybraný lístek. */
    @Test fun vzhledNaPlose() {
        videa()
        val v = Volby(c)
        var p = otevri()
        fun <T> l(f: (List<ListekView>) -> T) = na { f(listkyV(p.window.decorView)) }
        cekej("lístky se nenakreslily") { l { it.size } >= 4 }
        assertEquals("Plex", vybrane(p))
        assertEquals(Vzhled(c).px(276) to Vzhled(c).px(155), l { it[0].width to it[0].height })
        // Měří se druhý lístek: vybraný první je zvětšený, jeho okraj je proto o kousek jinde.
        fun vlevo() = l { x -> IntArray(2).also { x[1].getLocationOnScreen(it) }[0] }
        assertEquals("lístky jsou tam, kde bývaly: šipka dolů z prvního musí dál vést na první plakát", Vzhled(c).px(96 + 34 + 276 + 26), vlevo())
        cekej("vybraný lístek se nezvětšil") { l { it[0].scaleX } > 1.05f }
        assertEquals(1.06f, l { it[0].scaleX }, 0.001f); assertEquals(1f, l { it[0].alpha }, 0.001f)
        assertEquals("ostatní jsou ztlumené", ListekView.TLUMENY, l { it[1].alpha }, 0.001f)
        snimek("44-plocha-natrzeny")
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(ListekView.TLUMENY, l { it[0].alpha }, 0.001f); assertEquals(1f, l { it[1].alpha }, 0.001f); assertEquals(1f, l { it[0].scaleX }, 0.001f)
        snimek("45-plocha-druhy")
        na { p.finish() }
        // Jiný vzhled: velké lístky, světlý pruh, rámeček, nic se netlumí.
        v.podoba = Podoba(Podoba.RAMECEK, 75, false, 2, 2)
        p = otevri()
        cekej("lístky se nenakreslily") { l { it.size } >= 4 }
        assertEquals(Vzhled(c).px(316) to Vzhled(c).px(177), l { it[0].width to it[0].height })
        assertEquals("i s rámečkem a velkými lístky", Vzhled(c).px(96 + 34 + 316 + 29), vlevo())
        cekej("vybraný lístek se nezvětšil") { l { it[0].scaleX } > 1.05f }
        assertEquals(1.09f, l { it[0].scaleX }, 0.001f); assertEquals(1f, l { it[1].alpha }, 0.001f)
        snimek("46-plocha-ramecek-velke")
        na { p.finish() }
    }

    private val devet = listOf(Listek("app", "com.plexapp.android", "Plex", "plex"), Listek("hdmi", "1", "Xbox", "xbox"), Listek("tv", "", "Televize", "televize"), Listek("app", "cz.priklad.filmy", "Filmy", "filmy"),
        Listek("app", "cz.priklad.hudba", "Hudba", "hudba"), Listek("app", "cz.priklad.fotky", "Fotky", "fotky"), Listek("hdmi", "2", "HDMI 2", "hdmi2"), Listek("vse", "", "Aplikace", "aplikace"), Listek("nastaveni", "", "Nastavení", "nastaveni"))

    /** Fuki 18. 12.: velké lístky a útržky, „ale když dojedu na ty malé, tak se zvětší a ty vlevo se zmenšují“. */
    @Test fun utrzkyNaPlose() {
        videa()
        val v = Volby(c); v.domaZna = true
        v.listky = devet
        var p = otevri()
        fun <T> l(f: (List<ListekView>) -> T) = na { f(listkyV(p.window.decorView)) }
        val velky = Vzhled(c).px(276); val maly = Vzhled(c).px(82)
        fun mali() = l { x -> x.map { it.maly } }
        fun jen(od: Int) = (0 until 9).map { it !in od until od + 3 }
        cekej("lístky se nenakreslily") { l { it.size } == 9 }
        cekej("první lístek není vybraný") { vybrane(p) == "Plex" }
        assertEquals("tři velké, šest útržků", jen(0), mali())
        assertEquals(l { x -> x.map { it.maly } }.map { if (it) maly else velky }, l { x -> x.map { it.width } })
        // Všech devět je vidět najednou, nic není za okrajem.
        val sirka = c.resources.displayMetrics.widthPixels
        assertTrue(l { x -> x.all { val m = IntArray(2); it.getLocationOnScreen(m); m[0] >= 0 && m[0] + it.width <= sirka } })
        snimek("47-utrzky")
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT); klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("Televize", vybrane(p)); assertEquals("mezi velkými se nic nehýbe", jen(0), mali())
        // Dojedu na útržek: zvětší se a velký vlevo se zmenší. Vybraný je vždycky celý.
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("Filmy", vybrane(p)); assertEquals(jen(1), mali())
        cekej("šířky se nepřepočítaly") { l { it[3].width } == velky && l { it[0].width } == maly }
        assertEquals(1.06f, l { it[3].scaleX }, 0.001f)
        snimek("48-utrzky-posun")
        repeat(5) { klavesa(KeyEvent.KEYCODE_DPAD_RIGHT) }
        assertEquals("Nastavení", vybrane(p)); assertEquals(jen(6), mali())
        cekej("poslední lístek není celý vidět") { l { x -> val m = IntArray(2); x[8].getLocationOnScreen(m); x[8].width == velky && m[0] + x[8].width <= sirka } }
        snimek("49-utrzky-konec")
        // Zpátky doleva se řada posouvá až na kraji.
        klavesa(KeyEvent.KEYCODE_DPAD_LEFT); klavesa(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("HDMI 2", vybrane(p)); assertEquals(jen(6), mali())
        klavesa(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("Fotky", vybrane(p)); assertEquals(jen(5), mali())
        na { p.finish() }
        // Bez útržků jsou všechny lístky velké a pruh se posouvá jako dřív.
        v.podoba = Podoba(utrzky = false)
        p = otevri()
        cekej("lístky se nenakreslily") { l { it.size } == 9 }
        assertEquals(List(9) { false }, mali()); assertEquals(List(9) { velky }, l { x -> x.map { it.width } })
        na { p.finish() }
    }

    /** Kontrola GPT u #41: jedenáct a dvanáct velkých lístků se nevejde ani se dvěma celými. Řada se posouvá a vybraný musí být vždycky celý vidět. */
    @Test fun dvanactVelkychListkuSePosouva() {
        videa()
        val v = Volby(c); v.domaZna = true
        val dvanact = devet + (1..3).map { Listek("app", "cz.priklad.a$it", "Další $it") }
        v.listky = dvanact
        v.podoba = Podoba(velikost = 2)
        assertEquals(2, v.podoba.velkych(12)); assertFalse(v.podoba.vejdouSe(12))
        // Čerstvý emulátor je v dotykovém režimu a první lístek by v něm o výběr hned přišel. Projektor dotyk nemá.
        i.setInTouchMode(false)
        val p = otevri()
        fun <T> l(f: (List<ListekView>) -> T) = na { f(listkyV(p.window.decorView)) }
        val velky = Vzhled(c).px(316)
        cekej("lístky se nenakreslily") { l { it.size } == 12 }
        cekej("první lístek není vybraný") { vybrane(p) == "Plex" }
        assertEquals("na začátku je konec řady za okrajem pruhu", true, l { x -> x[11].right > p.pruh.scrollX + p.pruh.width })
        // Celý vidět = velký, se dvěma celými v řadě a mezi skutečnými okraji posuvného pruhu.
        fun celyVidet(i: Int) = l { x -> !x[i].maly && x[i].width == velky && x.count { !it.maly } == 2 && x[i].left >= p.pruh.scrollX && x[i].right <= p.pruh.scrollX + p.pruh.width }
        assertTrue(celyVidet(0))
        for (i in 1..11) { klavesa(KeyEvent.KEYCODE_DPAD_RIGHT); assertEquals(dvanact[i].jmeno, vybrane(p)); cekej("cestou doprava není lístek ${i + 1} celý vidět") { celyVidet(i) } }
        assertTrue("řada se opravdu posunula", na { p.pruh.scrollX } > 0)
        // Na konci je vidět i okraj pruhu za posledním lístkem. Plynulý posun od šipky ho dřív nechal schovaný.
        cekej("řada nedojela na konec") { l { x -> x[11].right + Vzhled(c).px(34) == p.pruh.scrollX + p.pruh.width } }
        snimek("52-dvanact-konec")
        for (i in 10 downTo 0) { klavesa(KeyEvent.KEYCODE_DPAD_LEFT); assertEquals(dvanact[i].jmeno, vybrane(p)); cekej("cestou zpátky není lístek ${i + 1} celý vidět") { celyVidet(i) } }
        cekej("řada se nevrátila na začátek") { na { p.pruh.scrollX } == 0 }
        snimek("53-dvanact-zacatek")
        na { p.finish() }
    }

    /**
     * Fuki 18. 12.: „zobrazit videa, která běží na pozadí, v náhledu, přehrát je a případně smazat… nebo alespoň určit,
     * která přehrávat a která ne, nebo si zvolit pořadí. Popořadě, náhodně.“
     */
    @Test fun spravaVideiVNastaveni() {
        videa("More", "Kinosal", "Dest")
        val v = Volby(c); v.domaZna = true
        i.setInTouchMode(false)
        val o = spust(Obrazovka::class.java)
        fun naRadek(zacatek: String) = naRadek(o, zacatek)
        fun rika(co: String) = cekej("čekám „$co“") { na { texty(o.window.decorView) }.any { co in it } }
        fun naPlose() = Kino.naPlochu(c).map { Video.popis(it.lastPathSegment!!) }
        val VPRAVO = KeyEvent.KEYCODE_DPAD_RIGHT; val VLEVO = KeyEvent.KEYCODE_DPAD_LEFT
        assertEquals(listOf("More", "Kinosal", "Dest"), naPlose())
        naRadek("Pozadí a videa"); klavesa(OK)
        naRadek("Videa: hraje 3 z 3"); klavesa(OK)
        // Pořadí.
        assertEquals("Pořadí: popořadě", vyber(o)); assertEquals("u pořadí není co ukázat", View.GONE, na { o.nahled.visibility })
        zvol(o, "náhodně"); assertTrue(v.videaNahodne); assertEquals("Pořadí: náhodně", vyber(o)); zvol(o, "popořadě"); assertFalse(v.videaNahodne)
        // Náhled patří řádku, na kterém ovladač stojí. Zkušební soubory nejsou videa, snímek z nich nejde: i to se řekne.
        naVideo(o, "Kinosal: hraje"); assertEquals(View.VISIBLE, na { o.nahled.visibility })
        cekej("náhled nic neřekl") { na { texty(o.nahled) }.any { it == "Náhled" || "nepovedlo" in it } }
        snimek("60-videa")
        // Vypnout a zapnout: video v projektoru zůstává, jen nehraje.
        klavesa(OK); assertEquals("Přehrát na ploše", vyber(o)); naRadek("Vypnout"); klavesa(OK)
        assertEquals(setOf("Kinosal"), v.videaVypnuta); assertEquals(listOf("More", "Dest"), naPlose()); rika("Kinosal: vypnuto")
        assertEquals("zpátky v seznamu na stejném řádku", "Kinosal: vypnuté", vyber(o)); assertEquals(3, Kino.videa(c).size)
        klavesa(ZPET); assertEquals("Videa: hraje 2 z 3", vyber(o)); klavesa(OK); naVideo(o, "Kinosal: vypnuté")
        klavesa(OK); naRadek("Zapnout"); klavesa(OK)
        assertEquals(emptySet<String>(), v.videaVypnuta); assertEquals(listOf("More", "Kinosal", "Dest"), naPlose())
        // Smazat se ptá. „Nechat být“ nic nesmaže.
        naVideo(o, "Dest: hraje"); klavesa(OK); naRadek("Smazat z projektoru"); klavesa(OK); assertEquals("Nechat být", vyber(o)); klavesa(OK)
        assertEquals(3, Kino.videa(c).size); assertEquals(emptySet<String>(), v.videaSmazana)
        naRadek("Smazat z projektoru"); klavesa(OK); klavesa(DOLU); assertEquals("Smazat", vyber(o)); klavesa(OK)
        cekej("video se nesmazalo") { Kino.videa(c).size == 2 }
        assertEquals(setOf("Dest"), v.videaSmazana); assertFalse(File(Kino.slozka(c), "Dest.000000000000.mp4").exists())
        assertEquals(listOf("More", "Kinosal"), naPlose()); rika("Dest: smazáno")
        // Smazané video jde vrátit: příští kontrola ho stáhne znovu.
        naRadek("Vrátit smazaná videa: Dest"); klavesa(OK)
        rika("stáhnou při příští kontrole"); assertEquals(emptySet<String>(), v.videaSmazana)
        // Přehrát na ploše pustí i vypnuté video, hned a jednou.
        v.videaVypnuta = setOf("More")
        naVideo(o, "More"); klavesa(OK); assertEquals("Přehrát na ploše", vyber(o))
        // Zkušební soubory nejsou videa: skutečný přehrávač by ukázku hned vzdal. Tady jde o to, že se pustí.
        nahradni { it.u.pripraveno(); it.u.videt() }
        val hlidac = i.addMonitor(Plocha::class.java.name, null, false)
        klavesa(OK)
        val p = hlidac.waitForActivityWithTimeout(10_000) as Plocha
        i.removeMonitor(hlidac)
        cekej("vypnuté video se na požádání nepustilo") { hraje(p) == "More" && na { p.video.ukazka }?.lastPathSegment?.let(Video::popis) == "More" }
        assertNull("jen jednou", Plocha.ukazat); assertEquals("ve střídání vypnuté video není", listOf("Kinosal"), naPlose())
        // Lístek ho svým videem nepřebije, dokud Fuki nesáhne na ovladač.
        SystemClock.sleep(1_500)
        assertEquals("More", na { p.video.ukazka }?.lastPathSegment?.let(Video::popis))
        na { p.finish(); o.finish() }
    }

    /** Kontrola GPT u #42: ukázka z nastavení hrála donekonečna, když bylo povolené jen jedno video nebo žádné. */
    @Test fun ukazkaHrajeJednouAPakNic() = ukazkaZNastaveni(0)
    @Test fun ukazkaHrajeJednouAPakJedinePovolene() = ukazkaZNastaveni(1)
    @Test fun ukazkaHrajeJednouAPakStridani() = ukazkaZNastaveni(2)

    private fun ukazkaZNastaveni(povolenych: Int) {
        videa("More", "Kinosal", "Dest")
        val v = Volby(c)
        v.stridani = 0
        v.videaVypnuta = setOf("More") + listOf("Kinosal", "Dest").drop(povolenych)
        assertEquals(listOf("Kinosal", "Dest").take(povolenych), Kino.naPlochu(c).map { Video.popis(it.lastPathSegment!!) })
        val vse = nahradni { it.u.pripraveno(); it.u.videt() }
        Plocha.ukazat = Kino.videa(c).first { Video.popis(it.lastPathSegment!!) == "More" }
        val p = otevri()
        cekej("ukázka nehraje, hraje ${hraje(p)}") { hraje(p) == "More" && na { p.video.ukazka } != null }
        val ukazka = na { p.video.prehravac as Nahradni }
        assertFalse("ukázka se neopakuje", na { ukazka.opakuj })
        na { ukazka.u.dohralo() }
        val potom = if (povolenych == 0) null else "Kinosal"
        cekej("po ukázce má hrát $potom, hrálo ${vse.map { it.video }}") { hraje(p) == potom && na { p.video.ukazka } == null }
        assertTrue("přehrávač ukázky je zavřený", ukazka.zavreny)
        // Nic ji nepustí znovu: ani když není co jiného hrát.
        SystemClock.sleep(1_200)
        assertEquals(potom, hraje(p)); assertEquals("More hrálo jednou", 1, vse.count { it.video == "More" })
        if (potom != null) assertEquals("jediné povolené video se opakuje, se dvěma se čeká na konec", povolenych == 1, na { (p.video.prehravac as Nahradni).opakuj })
        na { p.finish() }
    }

    /** Ukázka, kterou projektor přehrát neumí, se nezkouší dokola: plocha se vrátí k povoleným videím. */
    @Test fun ukazkaKteraNejdePrehratSeVzda() {
        videa("More", "Kinosal", "Dest")
        Volby(c).videaVypnuta = setOf("More")
        val vse = nahradni { if (it.video == "More") it.u.chyba(false) else { it.u.pripraveno(); it.u.videt() } }
        Plocha.ukazat = Kino.videa(c).first { Video.popis(it.lastPathSegment!!) == "More" }
        val p = otevri()
        cekej("po vadné ukázce má hrát Kinosal, zkoušelo se ${vse.map { it.video }}") { hraje(p) == "Kinosal" && na { p.video.ukazka } == null }
        SystemClock.sleep(1_200)
        assertEquals("ukázka se zkusila v obou přehrávačích a dost", listOf("More" to true, "More" to false), vse.filter { it.video == "More" }.map { it.video to it.plynuly })
        assertEquals("Kinosal", hraje(p))
        na { p.finish() }
    }

    /** Druhá kontrola GPT u #42: obnova seznamu videí na pozadí (plocha ji dělá sama) ukázku utnula. */
    @Test fun novySeznamVideiUkazkuNeprerusi() {
        videa("More", "Kinosal", "Dest")
        val v = Volby(c)
        v.stridani = 0
        v.videaVypnuta = setOf("More", "Dest")
        val vse = nahradni { it.u.pripraveno(); it.u.videt() }
        Plocha.ukazat = Kino.videa(c).first { Video.popis(it.lastPathSegment!!) == "More" }
        val p = otevri()
        cekej("ukázka nehraje, hraje ${hraje(p)}") { hraje(p) == "More" && na { p.video.ukazka } != null }
        val ukazka = na { p.video.prehravac as Nahradni }
        // Přibylo povolené video. Ukázka hraje dál, tentýž přehrávač.
        val otevreno = vse.size
        v.videaVypnuta = setOf("More")
        na { p.video.nastav(Kino.naPlochu(c)) }
        SystemClock.sleep(1_200)
        assertSame("ukázka hraje dál", ukazka, na { p.video.prehravac }); assertFalse(ukazka.zavreny)
        assertEquals("nic dalšího se neotevřelo", otevreno, vse.size); assertEquals("More", hraje(p)); assertNotNull(na { p.video.ukazka })
        // Až po jejím konci přijde na řadu nový seznam, od prvního videa.
        na { ukazka.u.dohralo() }
        cekej("po ukázce má hrát Kinosal, hrálo ${vse.map { it.video }}") { hraje(p) == "Kinosal" && na { p.video.ukazka } == null }
        assertFalse("se dvěma videi se neopakuje, nový seznam platí", na { (p.video.prehravac as Nahradni).opakuj })
        na { (p.video.prehravac as Nahradni).u.dohralo() }
        cekej("střídá se podle nového seznamu, hrálo ${vse.map { it.video }}") { hraje(p) == "Dest" }
        na { p.finish() }
    }

    /** Druhá kontrola GPT u #42: sezónní video přiřazené lístku hrálo i mimo období. */
    @Test fun listekNepustiVideoMimoObdobi() {
        videa("More", "Zima")
        karty("complexappandroid" to "Zima")
        c.getSharedPreferences("kino", Context.MODE_PRIVATE).edit().putString("obdobi", JSONObject(mapOf("Zima" to "01-01/12-31")).toString()).commit()
        fun jmeno(u: android.net.Uri?) = u?.lastPathSegment?.let(Video::popis)
        val v = Volby(c)
        assertFalse(v.vanoce)
        assertNull("vypnuté Vánoce: sezónní video nepustí ani lístek", Kino.scena(c, "com.plexapp.android", "Plex"))
        assertEquals(listOf("More"), Kino.naPlochu(c).map { jmeno(it) })
        v.vanoce = true
        assertEquals("v období ho lístek pustí", "Zima", jmeno(Kino.scena(c, "com.plexapp.android", "Plex")))
        v.videaVypnuta = setOf("Zima")
        assertNull("vypnuté video lístek nepustí", Kino.scena(c, "com.plexapp.android", "Plex"))
    }

    /** Kontrola GPT u #42: nastavení intervalu střídání přestalo platit za běhu (jeho setter se omylem přilepil k jiné volbě). */
    @Test fun zmenaStridaniPlatiHnedBezNovehoPrehravace() {
        videa("More", "Dest")
        Volby(c).stridani = 300
        val vse = nahradni { it.u.pripraveno(); it.u.videt() }
        val p = otevri()
        cekej("video nehraje") { hraje(p) == "More" }
        val hrac = na { p.video.prehravac as Nahradni }
        assertTrue("při střídání po čase se krátké video opakuje", na { hrac.opakuj })
        na { p.video.stridani = 0 }
        assertFalse("až dohraje: se dvěma videi se neopakuje", na { hrac.opakuj })
        na { p.video.stridani = 300 }
        assertTrue(na { hrac.opakuj })
        na { p.video.nahodne = true }
        assertTrue("pořadí na rozehrané video nesahá", na { hrac.opakuj })
        assertSame(hrac, na { p.video.prehravac }); assertEquals(1, vse.size)
        na { p.finish() }
    }

    /** Kontrola GPT u #42: náhodné pořadí po chybě přeskakovalo mezi dvěma vadnými videi a na jediné dobré nedošlo. */
    @Test fun nahodnePoradiPoChybeZkusiVsechnaVidea() {
        videa("More", "Kinosal", "Dest")
        Volby(c).videaNahodne = true
        VideoPozadi.kostka = { 0 }
        try {
            val vse = nahradni { if (it.video == "Dest") { it.u.pripraveno(); it.u.videt() } else it.u.chyba(false) }
            val p = otevri()
            cekej("na jediné funkční video nedošlo, zkoušelo se ${vse.map { it.video }}") { hraje(p) == "Dest" }
            assertEquals("každé vadné jednou v obou přehrávačích, pak to dobré", listOf("More", "More", "Kinosal", "Kinosal", "Dest"), vse.map { it.video })
            // Když hraje, losuje se zase: první možnost po Dest je More.
            na { (p.video.prehravac as Nahradni).u.dohralo() }
            cekej("po dohrání se nelosovalo: ${vse.map { it.video }}") { vse.size > 5 }
            assertEquals("More", vse[5].video)
            na { p.finish() }
        } finally { VideoPozadi.kostka = { kotlin.random.Random.nextInt(it) }; VideoPozadi.tovarna = null }
    }

    /** Kontrola GPT u #42: přehled říkal „jen k lístku“ o videu, které se na ploše střídá, a počítal i video mimo období. */
    @Test fun prehledVideiSediSTimCoPlochaStrida() {
        fun obdobi(vararg o: Pair<String, String>) = c.getSharedPreferences("kino", Context.MODE_PRIVATE).edit().putString("obdobi", JSONObject(o.toMap()).toString()).commit()
        fun naPlose() = Kino.naPlochu(c).map { Video.popis(it.lastPathSegment!!) }
        fun stavy() = Kino.prehled(c).map { Triple(it.jmeno, it.stav, it.hraje) }
        i.setInTouchMode(false)
        videa("More", "Kinosal", "Zima")
        karty("complexappandroid" to "Kinosal"); obdobi("Zima" to "12-01/01-06")
        val v = Volby(c)
        assertFalse(v.vanoce); assertTrue(v.podleKarty)
        assertEquals(listOf("More", "Kinosal"), naPlose())
        assertEquals(listOf(Triple("More", "hraje", true), Triple("Kinosal", "hraje i u lístku", true), Triple("Zima", "mimo období", false)), stavy())
        assertEquals("počet hrajících je počet toho, co plocha střídá", naPlose().size, Kino.prehled(c).count { it.hraje })
        v.podleKarty = false
        assertEquals("bez videí podle lístku je to obyčejné video", "hraje", stavy()[1].second)
        v.videaVypnuta = setOf("Kinosal")
        assertEquals(Triple("Kinosal", "vypnuté", false), stavy()[1]); assertEquals(listOf("More"), naPlose())
        // Jediné video je mimo období: plocha nemá co hrát a přehled to říká stejně.
        videa("Zima")
        assertEquals(emptyList<String>(), naPlose()); assertEquals(listOf(Triple("Zima", "mimo období", false)), stavy())
        val o = spust(Obrazovka::class.java)
        naRadek(o, "Pozadí a videa"); klavesa(OK)
        naRadek(o, "Videa: hraje 0 z 1")
        na { o.finish() }
    }

    /**
     * Snímky do mřížky videí. Kontrola GPT u #42: čtou se jeden po druhém a žádný dvakrát. Navíc: první je na řadě
     * video, na kterém stojí ovladač, snímek se uloží a příště se z videa nečte, a po odchodu z mřížky se nečte nic dalšího.
     */
    @Test fun snimkyDoMrizkyVidei() {
        val vsechna = listOf("More", "Kinosal", "Dest", "Zima", "Tunel", "Vesmir")
        videa(*vsechna.toTypedArray())
        i.setInTouchMode(false)
        val zamek = Any(); var bezi = 0; var nejvic = 0; var pomalu = 4_000L
        val cteno = java.util.Collections.synchronizedList(ArrayList<String>())
        Vzhled.ctecka = { cesta ->
            synchronized(zamek) { bezi++; nejvic = maxOf(nejvic, bezi) }
            cteno += Video.popis(File(cesta!!).name)
            SystemClock.sleep(if (cteno.size % 6 == 1) pomalu else 500)
            synchronized(zamek) { bezi-- }
            Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888)
        }
        fun dlouho(co: String, kdy: () -> Boolean) { val k = SystemClock.uptimeMillis() + 40_000; while (!kdy()) { assertTrue(co, SystemClock.uptimeMillis() < k); SystemClock.sleep(100) } }
        fun klid() = synchronized(zamek) { bezi } == 0
        // Po otevření stránky chvíli počkat: šipka hned v té chvíli ještě nemá kam jít. První snímek se proto čte dlouho.
        fun doMrizky(o: android.app.Activity) { naRadek(o, "Pozadí a videa"); klavesa(OK); naRadek(o, "Videa"); klavesa(OK) }
        val VPRAVO = KeyEvent.KEYCODE_DPAD_RIGHT
        try {
            var o = spust(Obrazovka::class.java)
            doMrizky(o)
            // Mřížka si řekne o všech šest. Než se přečte první, ovladač dojede na Tunel: ten jde na řadu hned po něm.
            cekej("první snímek se nezačal číst") { cteno.size == 1 }
            for (k in listOf(DOLU, VPRAVO, VPRAVO, VPRAVO, VPRAVO)) i.sendKeyDownUpSync(k)
            assertEquals("Tunel: hraje", vyber(o))
            dlouho("snímky se nedočetly, četlo se $cteno") { cteno.size == 6 && klid() && na { texty(o.nahled) }.contains("Náhled") }
            assertEquals("první je první dlaždice, druhé video pod ovladačem", listOf("More", "Tunel"), cteno.take(2))
            assertEquals("každé video jednou", vsechna.sorted(), cteno.sorted()); assertEquals("čte se vždy jen jeden snímek", 1, synchronized(zamek) { nejvic })
            assertEquals("snímky jsou uložené", 6, File(c.cacheDir, "nahledy").list()!!.size)
            na { o.finish() }
            // Příště se z videí nečte nic: snímky se vezmou ze souborů.
            o = spust(Obrazovka::class.java)
            doMrizky(o); klavesa(DOLU)
            cekej("uložený náhled se neukázal") { na { texty(o.nahled) }.contains("Náhled") }
            SystemClock.sleep(1_500)
            assertEquals("z videí se podruhé nečetlo", 6, cteno.size)
            na { o.finish() }
            // Odchod z mřížky uprostřed čtení: rozečtený snímek doběhne, další se nezačnou.
            File(c.cacheDir, "nahledy").deleteRecursively()
            o = spust(Obrazovka::class.java)
            doMrizky(o)
            cekej("čtení nezačalo") { cteno.size == 7 }
            i.sendKeyDownUpSync(ZPET)
            dlouho("čtení nedoběhlo") { klid() }
            SystemClock.sleep(1_200)
            assertEquals("po odchodu se nic dalšího nečetlo", 7, cteno.size); assertEquals("Videa: hraje 6 z 6", vyber(o))
            // Po návratu se dočte jen to, co chybí.
            pomalu = 500
            klavesa(OK)
            dlouho("zbytek se nedočetl, četlo se $cteno") { cteno.size == 12 && klid() }
            SystemClock.sleep(1_200)
            assertEquals("každé video podruhé jen jednou", vsechna.sorted(), cteno.drop(6).sorted()); assertEquals(1, synchronized(zamek) { nejvic })
            na { o.finish() }
        } finally { Vzhled.ctecka = null }
    }

    /** Kontrola GPT u #44: mřížka držela snímky všech videí, i těch dávno odrolovaných. Se 60 videi to bylo přes 50 MB. */
    @Test fun sedesatVideiNedrziVsechnySnimky() {
        videa(*(1..60).map { "V%02d".format(it) }.toTypedArray())
        i.setInTouchMode(false)
        val cteno = java.util.concurrent.atomic.AtomicInteger()
        Vzhled.ctecka = { cteno.incrementAndGet(); Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888) }
        try {
            val o = spust(Obrazovka::class.java)
            naRadek(o, "Pozadí a videa"); klavesa(OK); naRadek(o, "Videa: hraje 60 z 60"); klavesa(OK)
            var nejvic = 0
            fun krok(k: Int) { i.sendKeyDownUpSync(k); SystemClock.sleep(200); nejvic = maxOf(nejvic, na { o.drzenychSnimku() }) }
            SystemClock.sleep(800)
            assertTrue("na začátku se čte jen to, co je vidět, ne všech 60: ${cteno.get()}", cteno.get() in 1..20)
            // Až na konec a zpátky.
            repeat(20) { krok(DOLU) }
            assertEquals("V58: hraje", vyber(o))
            cekej("poslední řada nemá náhled") { na { texty(o.nahled) }.contains("Náhled") }
            repeat(20) { krok(NAHORU) }
            assertEquals("Pořadí: popořadě", vyber(o))
            SystemClock.sleep(800)
            nejvic = maxOf(nejvic, na { o.drzenychSnimku() })
            assertTrue("cestou se četla většina z 60 videí, bylo jich ${cteno.get()}", cteno.get() >= 45)
            assertTrue("drží se jen snímky kolem obrazovky a pár posledních v paměti, bylo jich až $nejvic", nejvic in 1..31)
            na { o.finish() }
        } finally { Vzhled.ctecka = null }
    }

    /** Kontrola GPT u #44: po stisku Domů se četla další videa dál, i když už běžela plocha. */
    @Test fun mimoNastaveniSeSnimkyNectou() {
        videa("More", "Kinosal", "Dest", "Zima", "Tunel", "Vesmir")
        i.setInTouchMode(false)
        val pust = java.util.concurrent.CountDownLatch(1)
        val cteno = java.util.Collections.synchronizedList(ArrayList<String>())
        Vzhled.ctecka = { cesta -> cteno += Video.popis(File(cesta!!).name); pust.await(30, java.util.concurrent.TimeUnit.SECONDS); Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888) }
        try {
            val o = spust(Obrazovka::class.java)
            naRadek(o, "Pozadí a videa"); klavesa(OK); naRadek(o, "Videa"); klavesa(OK)
            cekej("první snímek se nezačal číst") { cteno.size == 1 }
            // Přes nastavení přijde plocha, jako po stisku Domů. Nastavení zůstává naživu, jen není vidět.
            nahradni { it.u.pripraveno(); it.u.videt() }
            val p = otevri()
            cekej("nastavení se nezastavilo") { na { o.zastaveno } }
            assertFalse("nastavení má zůstat naživu, jinak zkouška nic neříká", na { o.isDestroyed })
            pust.countDown()
            SystemClock.sleep(2_000)
            assertEquals("rozečtený snímek doběhl, další se nezačal", listOf("More"), cteno.toList())
            // Po návratu se dočte zbytek.
            na { p.finish() }
            cekej("po návratu se zbytek nedočetl, četlo se $cteno") { cteno.size == 6 }
            assertEquals("More se nečetlo podruhé", 1, cteno.count { it == "More" })
            na { o.finish() }
        } finally { Vzhled.ctecka = null; VideoPozadi.tovarna = null; pust.countDown() }
    }

    /** Kontrola GPT u #44: stejně pojmenované video v jiné složce nebo přepsaný soubor dostal cizí snímek. */
    @Test fun snimekPatriPresneTomuVideu() {
        fun barva(b: Bitmap?) = b!!.getPixel(b.width / 2, b.height / 2).let { if (Color.red(it) > Color.blue(it)) "červená" else "modrá" }
        fun obrazek(barva: Int) = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888).apply { eraseColor(barva) }
        val nahledy = File(c.cacheDir, "nahledy")
        val a = File(c.cacheDir, "zk-a/film.mp4"); val b = File(c.cacheDir, "zk-b/film.mp4")
        try {
            for (f in listOf(a, b)) { f.parentFile!!.mkdirs(); f.writeBytes(ByteArray(100)); assertTrue(f.setLastModified(1_700_000_000_000)) }
            assertEquals(a.length(), b.length()); assertEquals(a.lastModified(), b.lastModified())
            var cteni = 0
            Vzhled.ctecka = { cesta -> cteni++; obrazek(if ("zk-a" in cesta!!) Color.RED else Color.BLUE) }
            assertEquals("červená", barva(Vzhled.nahledVidea(nahledy, a))); assertEquals("modrá", barva(Vzhled.nahledVidea(nahledy, b)))
            // Podruhé ze souboru, a pořád každé svůj.
            assertEquals("červená", barva(Vzhled.nahledVidea(nahledy, a))); assertEquals("modrá", barva(Vzhled.nahledVidea(nahledy, b)))
            assertEquals(2, cteni)
            // Přepsaný soubor (jiná délka) je jiné video: starý snímek se nepoužije.
            Vzhled.ctecka = { cteni++; obrazek(Color.BLUE) }
            a.writeBytes(ByteArray(250))
            assertEquals("modrá", barva(Vzhled.nahledVidea(nahledy, a))); assertEquals(3, cteni)
            // Totéž v mřížce: snímek v paměti se po přepsání videa nepoužije.
            videa("More", "Kinosal")
            i.setInTouchMode(false)
            val cteno = java.util.Collections.synchronizedList(ArrayList<String>())
            Vzhled.ctecka = { cesta -> cteno += Video.popis(File(cesta!!).name); obrazek(Color.RED) }
            val o = spust(Obrazovka::class.java)
            naRadek(o, "Pozadí a videa"); klavesa(OK); naRadek(o, "Videa"); klavesa(OK)
            cekej("mřížka se nenačetla: $cteno") { cteno.size == 2 }
            klavesa(ZPET)
            File(Kino.slozka(c), "More.000000000000.mp4").appendBytes(ByteArray(50))
            klavesa(OK)
            cekej("přepsané video nedostalo nový snímek: $cteno") { cteno.size == 3 }
            SystemClock.sleep(800)
            assertEquals(3, cteno.size); assertEquals(setOf("More", "Kinosal"), cteno.take(2).toSet()); assertEquals("znovu se četlo jen přepsané video", "More", cteno[2])
            na { o.finish() }
        } finally { Vzhled.ctecka = null; a.parentFile!!.deleteRecursively(); b.parentFile!!.deleteRecursively() }
    }

    /** Kontrola GPT u #44: kontrola GitHubu vymění video mezi dvěma čteními seznamu a z plochy na chvíli zmizí i jediné povolené. */
    @Test fun vymenaVideaBehemCteniHoZPlochyNevyradi() {
        videa("More")
        var vymen = true
        // Po prvním přečtení seznamu přijde nová verze téhož videa: jiné jméno souboru, v seznamu je už jen ta.
        Kino.poCteni = {
            if (vymen) {
                vymen = false
                val s = Kino.slozka(c)
                File(s, "More.111111111111.mp4").writeBytes("More".toByteArray())
                Seznam(s).uloz(listOf("More.111111111111.mp4"))
            }
        }
        try {
            assertEquals("video při výměně nevypadne", listOf("More"), Kino.naPlochu(c).map { Video.popis(it.lastPathSegment!!) })
            vymen = true
            Seznam(Kino.slozka(c)).uloz(listOf("More.000000000000.mp4"))
            assertEquals("a přehled ho nevydává za video mimo období", listOf("More" to "hraje"), Kino.prehled(c).map { it.jmeno to it.stav })
        } finally { Kino.poCteni = null }
    }

    /** Kontrola GPT u #44: seznam se změnil, zatímco byl otevřený detail videa, a po posunu skočil výběr na jiné video. */
    @Test fun poPosunuZustaneVyberNaVideuIKdyzSeSeznamZmenil() {
        videa("More", "Kinosal", "Dest", "Zima")
        i.setInTouchMode(false)
        val o = spust(Obrazovka::class.java)
        naRadek(o, "Pozadí a videa"); klavesa(OK); naRadek(o, "Videa"); klavesa(OK)
        naVideo(o, "Dest"); klavesa(OK); assertEquals("Přehrát na ploše", vyber(o))
        // Mezitím přibylo video na začátek seznamu.
        videa("Aaa", "More", "Kinosal", "Dest", "Zima")
        naRadek(o, "Posunout dřív"); klavesa(OK)
        assertEquals(listOf("Aaa", "More", "Dest", "Kinosal", "Zima"), Kino.naPlochu(c).map { Video.popis(it.lastPathSegment!!) })
        klavesa(ZPET); assertEquals("výběr zůstal na posunutém videu", "Dest: hraje", vyber(o))
        // I bez posunu: seznam se změní, výběr drží video, ne místo.
        klavesa(OK); videa("More", "Kinosal", "Zima", "Dest"); klavesa(ZPET)
        assertEquals("Dest: hraje", vyber(o))
        na { o.finish() }
    }

    /** Fuki 18. 12.: „Proč není přehled pozadí ve formě mřížky? To se bude debilně vybírat.“ Mřížka se snímky a vlastní pořadí. */
    @Test fun mrizkaVideiAPoradi() {
        val vsechna = listOf("More", "Kinosal", "Dest", "Zima", "Tunel")
        videa(*vsechna.toTypedArray())
        i.setInTouchMode(false)
        val v = Volby(c)
        val o = spust(Obrazovka::class.java)
        fun naRadek(zacatek: String) = naRadek(o, zacatek)
        fun rika(co: String) = cekej("čekám „$co“, je ${na { texty(o.window.decorView) }}") { na { texty(o.window.decorView) }.any { co in it } }
        fun naPlose() = Kino.naPlochu(c).map { Video.popis(it.lastPathSegment!!) }
        fun kde() = na { o.kdeNaPlatne }
        val VPRAVO = KeyEvent.KEYCODE_DPAD_RIGHT; val VLEVO = KeyEvent.KEYCODE_DPAD_LEFT
        naRadek("Pozadí a videa"); klavesa(OK); naRadek("Videa: hraje 5 z 5"); klavesa(OK)
        assertEquals("Pořadí: popořadě", vyber(o))
        // Z řádku dolů se vchází na první video. Tři vedle sebe, čtvrté je pod prvním.
        klavesa(DOLU); assertEquals("More: hraje", vyber(o)); val prvni = kde()
        klavesa(VLEVO); assertEquals("před prvním nic není", "More: hraje", vyber(o))
        klavesa(VPRAVO); assertEquals("Kinosal: hraje", vyber(o)); val druhe = kde()
        assertTrue("druhé je vedle prvního: $prvni $druhe", druhe.first > prvni.first + 200 && druhe.second == prvni.second)
        klavesa(VPRAVO); assertEquals("Dest: hraje", vyber(o)); assertTrue(kde().first > druhe.first + 200); assertEquals(prvni.second, kde().second)
        klavesa(VPRAVO); assertEquals("vpravo z konce řady jde na další řadu", "Zima: hraje", vyber(o)); val ctvrte = kde()
        assertTrue("čtvrté je pod prvním: $prvni $ctvrte", ctvrte.first == prvni.first && ctvrte.second > prvni.second + 150)
        klavesa(VLEVO); assertEquals("Dest: hraje", vyber(o))
        klavesa(DOLU); assertTrue("dolů jde do druhé řady, je ${vyber(o)}", vyber(o) in setOf("Zima: hraje", "Tunel: hraje"))
        klavesa(NAHORU); klavesa(NAHORU); assertEquals("nad mřížkou je zase řádek", "Pořadí: popořadě", vyber(o))
        naVideo(o, "Kinosal"); cekej("náhled nic neřekl") { na { texty(o.nahled) }.any { it == "Náhled" || "nepovedlo" in it } }
        snimek("61-videa-mrizka")
        // Vlastní pořadí: Dest o dvě místa dřív.
        naVideo(o, "Dest"); klavesa(OK); assertEquals("Přehrát na ploše", vyber(o))
        naRadek("Posunout dřív"); klavesa(OK); rika("Dest: teď 2. v pořadí")
        assertEquals(listOf("More", "Dest", "Kinosal", "Zima", "Tunel"), v.videaPoradi); assertEquals(v.videaPoradi, naPlose())
        klavesa(OK); rika("Dest: teď 1. v pořadí"); klavesa(OK); rika("Dest je už první")
        assertEquals(listOf("Dest", "More", "Kinosal", "Zima", "Tunel"), naPlose())
        // Po návratu stojí ovladač zase na něm a je první v mřížce.
        klavesa(ZPET); assertEquals("Dest: hraje", vyber(o)); assertEquals(prvni, kde())
        naVideo(o, "Tunel"); klavesa(OK); naRadek("Posunout později"); klavesa(OK); rika("Tunel je už poslední")
        klavesa(NAHORU); assertEquals("Posunout dřív", vyber(o)); klavesa(OK); rika("Tunel: teď 4. v pořadí")
        assertEquals(listOf("Dest", "More", "Kinosal", "Tunel", "Zima"), naPlose())
        // Vypnuté video si místo drží, jen nehraje. Nové video jde na konec.
        v.videaVypnuta = setOf("More")
        assertEquals(listOf("Dest", "Kinosal", "Tunel", "Zima"), naPlose())
        assertEquals(listOf("Dest", "More", "Kinosal", "Tunel", "Zima"), Kino.prehled(c).map { it.jmeno })
        videa(*(vsechna + "Vesmir").toTypedArray())
        assertEquals(listOf("Dest", "Kinosal", "Tunel", "Zima", "Vesmir"), naPlose())
        na { o.finish() }
    }

    /**
     * Fuki 18. 12.: lístek Xbox měl napevno HDMI 3 a jeho Xbox je na HDMI 1. Vstup jde teď změnit přímo u lístku,
     * tlačítkem OK mezi HDMI 1 až 3 (víc jich projektor nemá). Jméno a obrázek lístku zůstávají.
     */
    @Test fun vstupHdmiJdeZmenitUListku() {
        val v = Volby(c)
        val xbox = Listek("hdmi", "3", "Xbox", "xbox"); val aplikace = Listek("vse", "", "Aplikace", "aplikace")
        val jedna = Listek("hdmi", "1", "HDMI 1", "hdmi1"); val dvojka = Listek("hdmi", "2", "HDMI 2", "hdmi2")
        v.listky = listOf(xbox, aplikace, dvojka); v.domaZna = true; v.tvZna = true
        val o = spust(Obrazovka::class.java)
        fun naRadek(zacatek: String) = naRadek(o, zacatek)
        fun rika(co: String) = assertTrue("čekám „$co“ v ${na { texty(o.window.decorView) }}", na { texty(o.window.decorView) }.any { co in it })
        val VPRAVO = KeyEvent.KEYCODE_DPAD_RIGHT; val VLEVO = KeyEvent.KEYCODE_DPAD_LEFT
        naRadek("Plocha"); klavesa(OK); naRadek("Lístky na ploše"); klavesa(OK)
        naRadek("1.  Xbox"); klavesa(OK)
        assertEquals("vstup je první, kvůli němu se sem chodí", "Vstup: HDMI 3", vyber(o)); rika("vstup HDMI 3")
        naRadek("Přesunout"); naRadek("Odebrat"); naRadek("Vstup")
        klavesa(VPRAVO); assertEquals("šipka nic nezmění", "Vstup: HDMI 3", vyber(o)); klavesa(OK)
        assertEquals("za třetím je první, čtvrtý není; jméno a obrázek zůstaly", listOf(Listek("hdmi", "1", "Xbox", "xbox"), aplikace, dvojka), Spousteni.listky(c))
        assertEquals("výběr zůstal na řádku Vstup", "Vstup: HDMI 1", vyber(o)); rika("Xbox teď přepíná na HDMI 1"); rika("vstup HDMI 1")
        // Vstup, který už má jiný lístek, se přeskočí: za jedničkou je trojka, ne dvojka.
        klavesa(OK); assertEquals("3", Spousteni.listky(c)[0].cil); klavesa(OK); assertEquals("1", Spousteni.listky(c)[0].cil)
        // Lístek po změně jde dál přesunout a odebrat: nabídka ví, že je to pořád on.
        naRadek("Odebrat"); klavesa(OK)
        assertEquals(listOf(aplikace, dvojka), Spousteni.listky(c)); rika("Xbox: odebráno")

        // Lístek pojmenovaný podle vstupu se přejmenuje s ním a vezme si jeho obrázek.
        naRadek("2.  HDMI 2"); klavesa(OK); naRadek("Vstup"); klavesa(OK)
        assertEquals(listOf(aplikace, Listek("hdmi", "3", "HDMI 3", "hdmi3")), Spousteni.listky(c)); rika("Lístek teď přepíná na HDMI 3")
        klavesa(ZPET)
        naRadek("2.  HDMI 3")

        // Všechny tři vstupy mají svůj lístek: Xbox zůstane na trojce a obrazovka řekne, že volno není. Na čtyřku nejde.
        val vsechny = listOf(xbox, jedna, dvojka)
        v.listky = vsechny
        klavesa(ZPET); naRadek("Lístky na ploše"); klavesa(OK)
        naRadek("1.  Xbox"); klavesa(OK); naRadek("Vstup"); klavesa(OK)
        assertEquals(vsechny, Spousteni.listky(c)); rika("Jiný volný vstup není"); assertEquals("Vstup: HDMI 3", vyber(o))
        // Jednička se uvolní (třeba z telefonu): z trojky rovnou na jedničku, se stejným jménem a obrázkem.
        v.listky = listOf(xbox, dvojka)
        klavesa(OK)
        assertEquals(listOf(Listek("hdmi", "1", "Xbox", "xbox"), dvojka), Spousteni.listky(c)); assertEquals("Vstup: HDMI 1", vyber(o))
        // Seznam se mezitím změnil a lístek v něm není: nic se nepřepíše.
        v.listky = listOf(aplikace, dvojka)
        klavesa(OK)
        assertEquals(listOf(aplikace, dvojka), Spousteni.listky(c)); rika("Seznam se mezitím změnil")

        // Starý lístek se čtyřkou (dřív šla přidat) nezmizel a jde opravit: OK jde na první volný vstup.
        val ctyri = Listek("hdmi", "4", "HDMI 4")
        v.listky = listOf(ctyri, aplikace, Listek("hdmi", "1", "Xbox", "xbox"))
        klavesa(ZPET); naRadek("1.  HDMI 4"); klavesa(OK); naRadek("Vstup"); assertEquals("Vstup: HDMI 4", vyber(o))
        klavesa(OK)
        assertEquals(Listek("hdmi", "2", "HDMI 2", "hdmi2"), Spousteni.listky(c)[0]); assertEquals(3, Spousteni.listky(c).size)
        klavesa(OK); assertEquals("3", Spousteni.listky(c)[0].cil)
        klavesa(OK); assertEquals("čtyřka se už nevrátí", "2", Spousteni.listky(c)[0].cil)
        // Jiný lístek než HDMI řádek Vstup nemá.
        klavesa(ZPET); naRadek("2.  Aplikace"); klavesa(OK)
        assertEquals("Přesunout", vyber(o)); assertTrue("řádek Vstup tu není", na { texty(o.window.decorView) }.none { it == "Vstup" })
        // Přidat lístek nabízí jen volné z HDMI 1 až 3, čtyřku ne.
        klavesa(ZPET); naRadek("Přidat lístek"); klavesa(OK)
        val nabidka = na { texty(o.window.decorView) }
        assertTrue("$nabidka", "HDMI 3" in nabidka && "HDMI 4" !in nabidka && "HDMI 1" !in nabidka)
        na { o.finish() }
    }

    /** Nabídka Přidat lístek je otevřená a lístek Doma mezitím přibude sám. Třináctý ani druhý Doma se uložit nesmí. */
    @Test fun pridaniListkuOvladacemOveriMistoZnovu() {
        val v = Volby(c)
        fun znovu(kolik: Int) { v.listky = (1..kolik).map { Listek("app", "cz.priklad.a$it", "A$it") }; v.domaZna = false }
        Doma.zdroj = { Doma.Stav(emptyList(), 0, emptyList(), "", "", 0) }
        try {
            znovu(11)
            val o = spust(Obrazovka::class.java)
            fun naRadek(zacatek: String) = naRadek(o, zacatek)
            fun rika(co: String) = assertTrue("čekám „$co“ v ${na { texty(o.window.decorView) }}", na { texty(o.window.decorView) }.any { co in it })
            naRadek("Plocha"); klavesa(OK); naRadek("Lístky na ploše"); klavesa(OK)
            naRadek("Přidat lístek"); klavesa(OK); naRadek("HDMI 2")
            Doma.nabidni(c); assertEquals(12, Spousteni.listky(c).size)
            klavesa(OK)
            assertEquals("třináctý se nepřidal", 12, v.listky.size); assertTrue(v.listky.none { it.druh == "hdmi" }); rika("Plocha je plná")

            znovu(3)
            klavesa(ZPET); naRadek("Lístky na ploše"); klavesa(OK)
            naRadek("Přidat lístek"); klavesa(OK); naRadek("Doma")
            Doma.nabidni(c); assertEquals(1, Spousteni.listky(c).count { it.druh == "doma" })
            klavesa(OK)
            assertEquals("Doma je na ploše jednou", 1, v.listky.count { it.druh == "doma" }); assertEquals(4, v.listky.size); rika("Doma už na ploše je")
            // A bez souběhu přidání funguje jako dřív.
            naRadek("Přidat lístek"); klavesa(OK); naRadek("HDMI 2"); klavesa(OK)
            assertEquals(Listek("hdmi", "2", "HDMI 2", "hdmi2"), v.listky.last()); assertEquals(5, v.listky.size)
            na { o.finish() }
        } finally { Doma.zdroj = null }
    }

    @Test fun radyPlexuOvladacem() {
        val v = Volby(c)
        v.plexKlic = "tajny-klic"
        v.plexServer = Plex.Server("stroj", "Doma", domov.adresa, null, "serverovy-klic").json()
        val o = spust(Obrazovka::class.java)
        naRadek(o, "Televize a Plex"); klavesa(OK); naRadek(o, "Připojení Plexu: připojeno"); naRadek(o, "Řady filmů: 2 řady"); klavesa(OK); snimek("29-filmy")
        repeat(2) { klavesa(DOLU) }; assertEquals("Přidat řadu", vyber(o)); klavesa(OK)
        cekej("knihovny") { na { texty(o.window.decorView) }.contains("Knihovna Pohádky") }
        assertTrue("výběr zůstal", vyber(o).isNotEmpty())
        repeat(2) { klavesa(DOLU) }; klavesa(OK)
        assertEquals(3, v.rady.size); assertTrue("${v.rady}", v.rady.last().druh == "knihovna")
        na { o.finish() }
    }

    @Test fun stihnuDoVecera() {
        videa()
        c.getSharedPreferences("volby", Context.MODE_PRIVATE).edit().remove("rady").remove("stihnuZna").commit()
        val v = Volby(c)
        assertEquals("nová řada se ukáže sama", listOf("rozkoukane", "stihnu", "nove"), v.rady.map { it.druh })
        v.plexKlic = "tajny-klic"
        v.plexServer = Plex.Server("stroj", "Doma", domov.adresa, null, "serverovy-klic").json()
        domov.serie = true
        val p = otevri()
        cekej("řady") { na { texty(p.window.decorView) }.contains("Stihnu do…") }
        cekej("další díl série") { na { texty(p.window.decorView) }.isNotEmpty() && popisky(p).any { "Kletba 2" in it && "Další díl: Kletba" in it } }
        cekej("značky") { popisky(p).any { "český zvuk" in it } && popisky(p).any { "4K, HDR" in it } }
        klavesa(DOLU); snimek("30-znacky")
        klavesa(DOLU); assertTrue(vybrane(p)!!, vybrane(p)!!.startsWith("Stihnu do"))
        snimek("31-stihnu-prazdne")
        klavesa(OK); assertNotNull(na { p.vyberCasu }); snimek("32-cas")
        val prvni = na { p.vyberCasu!!.cas }
        klavesa(NAHORU); assertEquals(prvni + Stihnu.CTVRTHODINA, na { p.vyberCasu!!.cas })
        klavesa(DOLU); klavesa(ZPET); assertNull(na { p.vyberCasu }); assertEquals("Zpět nic neuloží", 0L, v.stihnuDo); assertFalse(na { p.isFinishing })
        klavesa(OK); klavesa(DOLU); klavesa(OK)
        assertTrue(v.stihnuDo > System.currentTimeMillis()); assertNull(na { p.vyberCasu })
        cekej("filmy do času") { popisky(p).any { "Solný zámek" in it } }
        assertTrue("výběr zůstal na čase", vybrane(p)!!.startsWith("Stihnu do"))
        assertTrue(na { texty(p.window.decorView) }.any { it.startsWith("Stihneš do ") })
        assertTrue("moc dlouhý film v nabídce není", popisky(p).none { "Láska nebeská" in it })
        snimek("33-stihnu")
        klavesa(VPRAVO); assertTrue(vybrane(p)!!, "Noční směna" in vybrane(p)!! || "Solný zámek" in vybrane(p)!! || "Sám doma" in vybrane(p)!!)
        na { p.finish() }
    }
    // ---- nálezy z kontroly PR #21 ----

    private fun pripoj(d: Domov = domov, id: String = "stroj"): Volby = Volby(c).apply { plexKlic = "ucet-$id"; plexServer = Plex.Server(id, "Doma", d.adresa, null, "klic-$id").json() }
    private fun plakaty(w: View): List<Plakat> = if (w is Plakat) listOf(w) else if (w is ViewGroup) (0 until w.childCount).flatMap { plakaty(w.getChildAt(it)) } else emptyList()
    private fun plakaty(p: Plocha) = na { plakaty(p.window.decorView) }
    private fun film(k: Int, nazev: String, delka: Long = 6_000_000) = """{"ratingKey":"$k","type":"movie","title":"$nazev","duration":$delka}"""
    private fun seznam(filmy: List<String>, celkem: Int? = null) = """{"MediaContainer":{${if (celkem == null) "" else "\"totalSize\":$celkem,"}"Metadata":[${filmy.joinToString(",")}]}}"""
    private val HODINA = 3_600_000L

    @Test fun odpovedStarehoUctuSeZahodi() {
        val v = pripoj(id = "A")
        val plex = Plex(Kino.sit(c), v)
        val a = plex.server!!
        plex.odhlas(); v.plexKlic = "ucet-B"
        assertThrows(java.io.IOException::class.java) { plex.ulozServer(a, "ucet-A") }
        assertNull("server starého účtu se nevrátí", plex.server)

        fun knihovny(jmeno: String) = """{"MediaContainer":{"Directory":[{"key":"3","type":"movie","title":"$jmeno"}]}}"""
        pripoj(id = "A")
        domov.jinak = { x, _ -> if (x == "/library/sections") { SystemClock.sleep(5_000); knihovny("Stará") } else null }
        Domov(i.context).use { b ->
            b.jinak = { x, _ -> if (x == "/library/sections") knihovny("Nová") else null }
            val o = spust(Obrazovka::class.java)
            naRadek(o, "Televize a Plex"); klavesa(OK); naRadek(o, "Řady filmů"); klavesa(OK)
            pripoj(b, "B")
            klavesa(DOLU); klavesa(DOLU); klavesa(OK)
            cekej("knihovny nového účtu") { na { texty(o.window.decorView) }.contains("Knihovna Nová") }
            SystemClock.sleep(5_500)
            assertTrue("pozdní odpověď nic nepřepsala", na { texty(o.window.decorView) }.let { "Knihovna Nová" in it && "Knihovna Stará" !in it })
            na { o.finish() }
        }
    }

    @Test fun telefonKonciDrivNezSeUkazeDalsiObrazovka() {
        val o = spust(PresTelefon::class.java)
        val p = Prohlizec(na { o.telefon!!.mistni })
        na { i.callActivityOnPause(o) }
        assertNull(na { o.telefon }); neodpovida(p)
        na { i.callActivityOnResume(o) }
        assertNotNull(na { o.telefon })
        na { o.finish() }
    }

    @Test fun jedinaRadaStihnuNezmizi() {
        videa()
        val v = pripoj()
        v.rady = listOf(Rada.STIHNU)
        for (cas in listOf(0L, System.currentTimeMillis() - 60_000)) {
            v.stihnuDo = cas
            val p = otevri()
            cekej("karta s časem, čas $cas") { popisky(p).any { it.startsWith("Stihnu do … nastavit") } }
            naKartuCasu(p)
            na { p.finish() }; cekej("zavřená") { p.isDestroyed }
        }
    }

    @Test fun nedokonceneHledaniNerikaZeNicNeni() {
        val v = pripoj()
        val ted = System.currentTimeMillis()
        val plex = Plex(Kino.sit(c), v)
        fun stihnu() = plex.stihnu(ted + HODINA, ted)
        domov.rozkoukane = emptyList()
        val dlouhe = 9_000_000L
        fun jedna(od: Int) = seznam((od until minOf(od + 200, 3001)).map { film(it + 1, "F$it", if (it == 3000) 1_800_000 else dlouhe) }, 3001)
        domov.jinak = { x, od -> if ("/3/all" in x) jedna(od) else null }
        stihnu().let { assertEquals("film na místě 3001", listOf("3001"), it.filmy.map { f -> f.klic }); assertTrue(it.cele) }

        val dve = """{"MediaContainer":{"Directory":[{"key":"3","type":"movie","title":"Jedna"},{"key":"4","type":"movie","title":"Druhá"}]}}"""
        fun knihovny(prvni: String, druha: String) { domov.jinak = { x, _ -> if (x == "/library/sections") dve else if ("/3/all" in x) prvni else if ("/4/all" in x) druha else null } }
        knihovny(seznam(listOf(film(7, "Krátký", 1_800_000))), "")
        stihnu().let { assertEquals("co se ověřilo, zůstane", listOf("7"), it.filmy.map { f -> f.klic }); assertFalse("ale ví se, že to není všechno", it.cele) }
        for (druha in listOf("", seznam(listOf(film(8, "Dlouhý", dlouhe)), 420), seznam(emptyList(), 420))) {
            knihovny(seznam(listOf(film(7, "Dlouhý", dlouhe))), druha)
            assertThrows("prázdno z půlky není „nic se nevejde“: $druha", java.io.IOException::class.java) { stihnu() }
        }
        knihovny(seznam(listOf(film(7, "Dlouhý", dlouhe))), seznam(emptyList(), 0))
        stihnu().let { assertTrue(it.filmy.isEmpty()); assertTrue(it.cele) }
    }

    @Test fun znackySeUkladajiJenOverene() {
        val v = pripoj()
        val plex = Plex(Kino.sit(c), v)
        val t = (1..20).map { Titul("$it", "F$it", "", "", "", "", 0f, server = "stroj") }
        fun odpoved(klice: List<String>) = seznam(klice.map { """{"ratingKey":"$it","type":"movie","Media":[{"Part":[{${if (it == "5") "" else "\"Stream\":[{\"streamType\":1,\"colorTrc\":\"smpte2084\"},{\"streamType\":2,\"languageCode\":\"cze\"}]"}}]}]}""" })
        val ptal = java.util.Collections.synchronizedList(ArrayList<List<String>>())
        domov.jinak = { x, _ -> if ("/metadata/" in x) x.substringAfter("/metadata/").substringBefore('?').split(",").let { k -> ptal += k; odpoved(if (k.size > 1) k - "20" else k) } else null }
        plex.zjistiZnacky(t)
        assertEquals("co v dávce chybělo, zeptá se zvlášť", listOf(20, 1, 1), ptal.map { it.size })
        assertEquals(Znacky(true, true), plex.znacky(t[19])); assertNull("film bez údajů o stopách není „bez češtiny“", plex.znacky(t[4]))
        assertNull("na jiném serveru je to jiný film", plex.znacky(t[0].copy(server = "jiny")))
        plex.zjistiZnacky(t); assertEquals("hned znovu se neptá", 3, ptal.size)
        domov.jinak = { x, _ -> if ("/metadata/" in x) odpoved(listOf("6")).replace("\"6\"", "\"5\"") else null }
        plex.zjistiZnacky(t, System.currentTimeMillis() + 2 * HODINA)
        assertEquals("později se doplní", Znacky(true, true), plex.znacky(t[4]))
    }

    @Test fun pridanyDilSerieSeObjevi() {
        val v = pripoj()
        val plex = Plex(Kino.sit(c), v)
        domov.serie = true
        val jenPrvni = """{"MediaContainer":{"totalSize":2,"Metadata":[{"ratingKey":"71","type":"movie","title":"Kletba 1","viewCount":1},{"ratingKey":"70","type":"movie","title":"Kletba 0","viewCount":1}]}}"""
        domov.jinak = { x, _ -> if ("collection=900" in x) jenPrvni else null }
        val ted = System.currentTimeMillis()
        fun dalsi() = plex.rada(Rada("rozkoukane", "", "Rozkoukané")).map { it.nazev }.filter { it.startsWith("Kletba") }
        assertFalse(plex.obnovDalsi(ted)); assertEquals(emptyList<String>(), dalsi())
        domov.jinak = { _, _ -> null }
        assertFalse("hned se neptá znovu", plex.obnovDalsi(ted + 60_000))
        assertTrue("díl přibyl bez dalšího přehrání", plex.obnovDalsi(ted + 2 * HODINA)); assertEquals(listOf("Kletba 2"), dalsi())
        assertFalse("beze změny se plocha znovu nenačítá", plex.obnovDalsi(ted + 4 * HODINA)); assertFalse(plex.obnovDalsi(ted + 4 * HODINA + 1))
    }

    /** Šipka dolů může přijít dřív, než se řady rozloží. */
    private fun naKartuCasu(p: Plocha) = cekej("karta s časem, je ${vybrane(p)}") { vybrane(p)?.startsWith("Stihnu do") == true || run { klavesa(DOLU); false } }

    /** Stejný server, jiný člověk: pokračování filmu toho předchozího sem nepatří. */
    @Test fun dalsiDilPatriUctu() {
        val v = pripoj()
        val plex = Plex(Kino.sit(c), v)
        domov.serie = true
        fun dalsi() = plex.rada(Rada("rozkoukane", "", "Rozkoukané")).map { it.nazev }.filter { it.startsWith("Kletba") }
        fun jinyUcet() { v.plexServer = Plex.Server("stroj", "Doma", domov.adresa, null, "klic-druheho").json() }
        assertTrue(plex.obnovDalsi()); assertEquals(listOf("Kletba 2"), dalsi())
        jinyUcet()
        assertEquals("hned po změně účtu", emptyList<String>(), dalsi())
        Plex.zapomen(); pripoj()
        // Účet se změní, zatímco se ještě hledá.
        domov.jinak = { x, _ -> if ("collection=900" in x) jinyUcet(); null }
        assertFalse(plex.obnovDalsi()); assertEquals(emptyList<String>(), dalsi())
        v.vanocniFilmy = "něco"; plex.odhlas(); assertEquals("", v.vanocniFilmy)
    }

    /** Vybere čas ovladačem. Karta s časem už musí být vybraná. */
    private fun nastavCas(vararg sipky: Int) { klavesa(OK); for (s in sipky) klavesa(s); klavesa(OK) }

    @Test fun filmPatriSvemuServeru() {
        videa()
        val v = pripoj(id = "A")
        v.rady = listOf(Rada.STIHNU, Rada("nove", "", "Nově přidané"))
        val p = otevri()
        cekej("řady") { plakaty(p).isNotEmpty() }
        naKartuCasu(p)
        Domov(i.context).use { b ->
            b.jinak = { x, _ -> if ("/3/all" in x) seznam(listOf(film(102, "Film z B"))) else if ("/metadata/" in x) seznam(listOf("""{"ratingKey":"102","type":"movie","Media":[{"Part":[{"Stream":[{"streamType":1,"colorTrc":"smpte2084"}]}]}]}""")) else null }
            b.rozkoukane = emptyList()
            pripoj(b, "B")
            nastavCas()
            cekej("film z B") { plakaty(p).any { it.titul.nazev == "Film z B" } }
            cekej("značky z B") { popisky(p).any { "Film z B" in it && "HDR" in it } }
            for (x in plakaty(p)) assertEquals(x.titul.nazev, if (x.titul.nazev == "Film z B") "B" else "A", x.titul.server)
            val stejne = plakaty(p).filter { it.titul.klic == "102" }
            assertEquals(setOf("A", "B"), stejne.map { it.titul.server }.toSet())
            assertTrue("značka z B nesmí na film z A", popisky(p).none { "Půlnoční expres" in it && "HDR" in it })
            na { p.finish() }
        }
    }

    @Test fun staraObnovaNeprepiseNovyCas() {
        videa()
        val v = pripoj()
        v.rady = listOf(Rada.STIHNU, Rada("rozkoukane", "", "Rozkoukané"))
        v.stihnuDo = Stihnu.navrh(System.currentTimeMillis()) + 4 * HODINA
        val p = otevri()
        fun dlouhy() = plakaty(p).any { it.titul.nazev == "Láska nebeská" }
        cekej("na dlouhý večer se vejde") { dlouhy() }
        naKartuCasu(p)
        domov.zdrzeni = 5_000
        na { p.nactiNovinky() }
        val vlevo = KeyEvent.KEYCODE_DPAD_LEFT
        nastavCas(vlevo, vlevo, vlevo, vlevo, DOLU)
        domov.zdrzeni = 0
        assertTrue(popisky(p).any { it.startsWith("Stihnu do") })
        cekej("nová nabídka") { plakaty(p).any { it.titul.nazev == "Solný zámek" } }
        assertFalse(dlouhy())
        val popis = na { texty(p.window.decorView) }
        assertTrue("$popis", popis.any { it.startsWith("Vejd") })
        klavesa(ZPET); SystemClock.sleep(1_500)
        assertFalse("odložená nabídka je taky k novému času", dlouhy()); assertTrue(plakaty(p).any { it.titul.nazev == "Solný zámek" })
        na { p.finish() }
    }

    @Test fun uplynulyCasSeNepotvrdi() {
        videa()
        val v = pripoj()
        v.rady = listOf(Rada.STIHNU, Rada("nove", "", "Nově přidané"))
        val p = otevri()
        cekej("řady") { plakaty(p).isNotEmpty() }
        naKartuCasu(p); klavesa(OK)
        val stary = na { p.vyberCasu!!.cas }
        Stihnu.ted = { System.currentTimeMillis() + 5 * HODINA }
        klavesa(OK)
        assertEquals("minulost se neuloží", 0L, v.stihnuDo); assertTrue("nabídne se nový čas", na { p.vyberCasu!!.cas } > stary + 2 * HODINA)
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT); klavesa(KeyEvent.KEYCODE_DPAD_RIGHT); klavesa(OK)
        assertTrue(v.stihnuDo > Stihnu.ted()); assertNull(na { p.vyberCasu })
        cekej("filmy") { plakaty(p).any { it.titul.nazev == "Solný zámek" } }
        klavesa(VPRAVO)
        val film = na { p.currentFocus!! }
        assertFalse((film as Plakat).nestihne)
        // Čas uplyne, zatímco je film vybraný.
        Stihnu.ted = { System.currentTimeMillis() + 15 * HODINA }
        na { i.callActivityOnStop(p); i.callActivityOnStart(p) }
        SystemClock.sleep(800)
        assertSame("výběr se nehnul", film, na { p.currentFocus }); assertTrue(na { film.nestihne })
        assertTrue(na { texty(p.window.decorView) }.any { "už ho nestihneš" in it })
        snimek("34-nestihnes")
        klavesa(ZPET); cekej("po návratu k lístkům zmizí") { plakaty(p).none { it.titul.nazev == "Solný zámek" } }
        na { p.finish() }
    }
    private fun popisky(w: View): List<String> = listOfNotNull(w.contentDescription?.toString()) + if (w is ViewGroup) (0 until w.childCount).flatMap { popisky(w.getChildAt(it)) } else emptyList()
    private fun popisky(p: Plocha): List<String> = na { popisky(p.window.decorView) }

    @Test fun obrazovkyJdouOtevrit() {
        for ((jmeno, a) in listOf("7-nastaveni" to Obrazovka::class.java, "8-aplikace" to VsechnyAplikace::class.java, "9-telefon" to PresTelefon::class.java, "10-listky" to VyberListku::class.java)) {
            val o = i.startActivitySync(Intent(c, a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            i.waitForIdleSync()
            assertNotNull(jmeno, na { o.window.decorView.findFocus() ?: o.window.decorView })
            snimek(jmeno)
            na { o.finish() }
        }
    }

    /** Plex, kalendář a hledání města v jednom. */
    private class Domov(private val zkouska: Context) : AutoCloseable {
        private val s = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
        val adresa = "http://127.0.0.1:${s.localPort}"
        val klice = java.util.Collections.synchronizedList(ArrayList<String?>())
        val cesty = java.util.Collections.synchronizedList(ArrayList<String>())
        @Volatile var vypadek = false
        /** Podvržená odpověď místo kalendáře. */
        @Volatile var kalendar: String? = null
        /** Jak dlouho server mlčí, než odpoví na filmy, a co pak pošle jako rozkoukané. */
        @Volatile var zdrzeni = 0L
        /** Vlastní odpověď podle adresy a začátku stránky. Null = běžná, prázdná = chyba serveru. */
        @Volatile var jinak: (String, Int) -> String? = { _, _ -> null }
        /** Poslední dokoukaný film je první díl série. */
        @Volatile var serie = false
        @Volatile var rozkoukane = listOf("Noční směna", "Poslední projekce", "Maják na konci světa", "Tiché moře", "Severní vítr")
        @Volatile var opravneni: String? = null
        // Mimo funkci odpoved: emulátor s Androidem 6 v takhle velké funkci občas ztratí právě vytvořený seznam („length of null array“).
        private val FILMY_1 = listOf("Město v dešti", "Půlnoční expres 9", "Zelená chodba", "Dlouhá cesta domů", "Hvězdný prach", "Sedmé patro", "Stín ve sklepě", "Zimní slunce", "Ztracený signál", "Rybářovy příběhy")
        private val FILMY_2 = listOf("Solný zámek", "Sám doma", "Tajemství staré fabriky", "Vánoční koleda", "Láska nebeská")
        private val FILMY_3 = listOf("O dvanácti zimách", "Solný zámek", "Tři přadleny a drak", "Zlatá ryba", "Kouzelná flétna", "Ledový král", "Perníkový les")
        private val FILMY_4 = listOf("Hlubiny", "Cesta k Měsíci", "Život pod ledem", "Staré dráhy", "Hory světa")
        private val UDALOSTI = listOf("Trénink", "Pizza s dětmi", "Rodinné kino", "Vynést popelnici")

        init { repeat(3) { Thread { while (!s.isClosed) try { s.accept().use { k ->
            val cteni = k.getInputStream().bufferedReader()
            val cesta = cteni.readLine().split(' ')[1]
            var klic: String? = null
            var od = 0
            while (true) { val r = cteni.readLine(); if (r.isNullOrEmpty()) break; if (r.startsWith("X-Plex-Token:")) klic = r.substringAfter(": "); if (r.startsWith("X-Plex-Container-Start:")) od = r.substringAfter(": ").toInt(); if (r.startsWith("Authorization:")) opravneni = r.substringAfter(": ") }
            cesty += cesta
            if (cesta.startsWith("/library") || cesta.startsWith("/photo")) klice += klic
            val vlastni = jinak(cesta, od)
            val mlci = vypadek || vlastni?.isEmpty() == true
            val b = if (mlci) ByteArray(0) else vlastni?.toByteArray() ?: odpoved(cesta)
            k.getOutputStream().apply { write("HTTP/1.1 ${if (mlci) 503 else 200} X\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() }
        } } catch (e: java.io.IOException) { /* konec */ } }.apply { isDaemon = true }.start() } }

        private fun odpoved(cesta: String): ByteArray = when {
            cesta.startsWith("/kal.ics") && kalendar != null -> kalendar!!.toByteArray()
            cesta.startsWith("/kal.ics") -> {
                val d = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
                fun u(n: String, cas: String) = "BEGIN:VEVENT\r\nUID:$n\r\nSUMMARY:$n\r\nDTSTART$cas\r\nEND:VEVENT\r\n"
                ("BEGIN:VCALENDAR\r\n" + u("Svátek má Albína", ";VALUE=DATE:$d") + UDALOSTI.withIndex()
                    .joinToString("") { (n, x) -> u(x, ":${d}T23${50 + n}00") } + "END:VCALENDAR\r\n").toByteArray()
            }
            cesta.startsWith("/library/onDeck") -> { val co = rozkoukane; SystemClock.sleep(zdrzeni); tituly(co, true) }
            cesta.startsWith("/library/recentlyAdded") -> tituly(FILMY_1, false)
            cesta == "/library/sections" -> """{"MediaContainer":{"Directory":[{"key":"3","type":"movie","title":"Pohádky"},{"key":"4","type":"show","title":"Dokumenty"},{"key":"5","type":"artist","title":"Hudba"}]}}""".toByteArray()
            cesta.startsWith("/library/metadata/") -> metadata(cesta)
            "sort=lastViewedAt" in cesta -> if (serie) dily(false) else """{"MediaContainer":{"size":0}}""".toByteArray()
            "collection=900" in cesta -> dily(true)
            "/3/all" in cesta && "type=1" in cesta -> tituly(FILMY_2, false)
            cesta.startsWith("/panel") -> SimpleDateFormat("yyyy-MM-dd", Locale.US).let { f -> """{"dny":[{"datum":"${f.format(Date())}","svatek":["Daniel"],"udalosti":[{"cas":"","nazev":"Vynést popelnici"},{"cas":"23:50","nazev":"Rodinné kino"}]},{"datum":"${f.format(Date(System.currentTimeMillis() + 86_400_000))}","svatek":[],"udalosti":[{"cas":"17:00","nazev":"Besídka"}]}]}""".toByteArray() }
            cesta.startsWith("/library/sections/3/") -> tituly(FILMY_3, false)
            cesta.startsWith("/library/sections/4/") -> tituly(FILMY_4, false)
            cesta.startsWith("/teplota") -> """{"teplota":3.4,"kdy":${System.currentTimeMillis()}}""".toByteArray()
            cesta.startsWith("/photo") -> obraz(Uri.parse(cesta))
            cesta.startsWith("/v1/search") -> """{"results":[{"name":"Brno","latitude":49.19522,"longitude":16.60796,"admin1":"Jihomoravský kraj","country":"Česko"}]}""".toByteArray()
            else -> "nic".toByteArray()
        }

        /** Kdy se film dokoukal. Jedna hodnota na celou zkoušku: s časem dotazu by se dvě odpovědi lišily, kdykoli mezi ně padne celá vteřina. */
        private val videno = System.currentTimeMillis() / 1000
        private fun dily(vsechny: Boolean): ByteArray {
            val jedna = """{"ratingKey":"71","type":"movie","title":"Kletba 1","duration":6000000,"viewCount":1,"lastViewedAt":$videno,"thumb":"/p/3","art":"/a/3"}"""
            val dve = """{"ratingKey":"72","type":"movie","title":"Kletba 2","duration":6600000,"thumb":"/p/4","art":"/a/4"}"""
            return """{"MediaContainer":{"Metadata":[$jedna${if (vsechny) ",$dve" else ""}]}}""".toByteArray()
        }

        /** Každý lichý film má český zvuk, druhý je v HDR. */
        private fun metadata(cesta: String): ByteArray {
            val filmy = cesta.substringAfter("/metadata/").substringBefore('?').split(",").joinToString(",") { k ->
                val barvy = if (k == "2") "smpte2084" else "bt709"
                val zvuk = if (k.toInt() % 2 == 1) "cze" else "eng"
                """{"ratingKey":"$k","Collection":[{"filter":"collection=900","tag":"Kletba"}],"Media":[{"Part":[{"Stream":[{"streamType":1,"colorTrc":"$barvy"},{"streamType":2,"languageCode":"$zvuk"}]}]}]}"""
            }
            return """{"MediaContainer":{"Metadata":[$filmy]}}""".toByteArray()
        }

        private fun tituly(j: List<String>, rozkoukane: Boolean) = ("""{"MediaContainer":{"Metadata":[""" + j.withIndex().joinToString(",") { (n, x) ->
            """{"ratingKey":"${n + if (rozkoukane) 1 else 101}","type":"movie","Media":[{"videoResolution":"${if (n == 1) "4k" else "1080"}"}],"title":"$x","year":${2015 + n},"duration":${6_000_000 + n * 500_000},${if (rozkoukane) "\"viewOffset\":${(n + 1) * 1_000_000}," else ""}"thumb":"/p/${if (rozkoukane) n else n + 5}","art":"/a/${if (rozkoukane) n else n + 5}","summary":"Popis: dva cizinci se jednou v noci potkají v prázdném kině a zjistí, že film na plátně vypráví o nich. Do rána musí přijít na to, jak skončí. Jenže promítač zná konec už dávno a nechce jim ho prozradit. Ve druhé polovině se vydají po stopách ztracené kopie přes celé město, od nádraží až po starý přístav, a s každou další projekcí se příběh na plátně změní. Nakonec musí vybrat, komu z nich bude patřit poslední obraz."}"""
        } + "]}}").toByteArray()

        /** Vymyšlené plakáty: přechod a velké písmeno, aby bylo na snímku vidět rozložení. */
        private fun obraz(u: Uri): ByteArray {
            val w = u.getQueryParameter("width")!!.toInt(); val h = u.getQueryParameter("height")!!.toInt()
            val n = u.getQueryParameter("url")!!.substringAfterLast('/').toInt()
            val hotove = File("/data/local/tmp/fuki-videa/${listOf("more", "kinosal", "dest", "tunel")[n % 4]}.jpg")
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(b).apply {
                val o = n * 47f % 360
                drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, w * .6f, h.toFloat(), Color.HSVToColor(floatArrayOf(o, .55f, .55f)), Color.HSVToColor(floatArrayOf((o + 40) % 360, .8f, .10f)), Shader.TileMode.CLAMP) })
                if (w > h && hotove.canRead()) BitmapFactory.decodeFile(hotove.path)?.let { drawBitmap(it, null, android.graphics.RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG)) }
                if (w < h) drawCircle(w * .5f, h * .42f, w * (.18f + n % 4 * .05f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x50FFFFFF })
            }
            return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
        }

        override fun close() = s.close()
    }
}
