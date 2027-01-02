package cz.fuki.kino

import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Collections

/**
 * Nové nastavení po sekcích a boční menu ☰ přes obraz (issue #70). Vysílání nahrazuje video vyrobené v zařízení, hru
 * a Plex cizí obrazovka Androidu. Jestli ovladač projektoru klávesu ☰ aplikaci opravdu pošle, tahle zkouška neříká.
 */
@RunWith(AndroidJUnit4::class)
class NastaveniTest {
    private val i: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val c: Context = i.targetContext
    private val klip = File(c.cacheDir, "zkouska-tv-30.mp4")
    private var televize: TvObrazovka? = null
    private var sluzba: Domu? = null

    private val OK = KeyEvent.KEYCODE_DPAD_CENTER
    private val DOLU = KeyEvent.KEYCODE_DPAD_DOWN
    private val NAHORU = KeyEvent.KEYCODE_DPAD_UP
    private val VPRAVO = KeyEvent.KEYCODE_DPAD_RIGHT
    private val VLEVO = KeyEvent.KEYCODE_DPAD_LEFT
    private val ZPET = KeyEvent.KEYCODE_BACK
    private val MENU = KeyEvent.KEYCODE_MENU

    @Before fun priprav() {
        for (p in listOf("volby", "pojistka", "kino", "pozapnuti", "znamky", "hlavni")) c.getSharedPreferences(p, Context.MODE_PRIVATE).edit().clear().commit()
        PlochaTest.bezKontrol(c)
        Aktualizace.zdroj = { null }; Znamky.zdroj = { emptyList() }; Nase.instalace = { null }; Nase.zdroj = null
        Domu.spusteno = 0; Spousteni.posledni = null; Domu.nechat = false
        Domu.typOkna = WindowManager.LayoutParams.TYPE_TOAST
        val v = Volby(c); v.vanoce = false; v.tvZna = true; v.domaZna = true; v.tvPrima = false; v.tvChranene = false
        v.listky = listOf(Listek("hdmi", "3", "Xbox", "xbox"), Listek("vse", "", "Aplikace", "aplikace"), Listek("nastaveni", "", "Nastavení", "nastaveni"))
        i.setInTouchMode(false)
    }

    @After fun uklid() {
        na { BocniMenu.zavriOtevrene(); sluzba?.onDestroy(); televize?.finish() }
        Tv.zdroj = null; Zaznamy.zdroj = null; Zaznamy.nyni = null; Zaznamy.zdrojDne = null; TvObrazovka.panelMs = 3_500; TvObrazovka.programMs = 60_000; TvObrazovka.tikMs = 10_000
        Aktualizace.zdroj = null; Znamky.zdroj = null; Nase.instalace = null; Nase.zdroj = null; Nase.instalator = null
        Domu.typOkna = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY; Domu.ziva = null; Domu.spusteno = 0; Spousteni.posledni = null; BocniMenu.dobaMs = 3 * 60_000L; Teploty.sys = File("/sys")
        c.getSharedPreferences("volby", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun <T> na(co: () -> T): T { var v: T? = null; i.runOnMainSync { v = co() }; @Suppress("UNCHECKED_CAST") return v as T }
    private fun klavesa(k: Int) { i.sendKeyDownUpSync(k); SystemClock.sleep(300) }
    private fun cekej(co: String, kdy: () -> Boolean) { val k = SystemClock.uptimeMillis() + 20_000; while (!kdy()) { assertTrue(co, SystemClock.uptimeMillis() < k); SystemClock.sleep(100) } }
    private fun texty(v: View): List<String> = if (v is TextView) (if (v.visibility == View.VISIBLE) listOf(v.text.toString()) else emptyList()) else if (v is ViewGroup && v.visibility == View.VISIBLE) (0 until v.childCount).flatMap { texty(v.getChildAt(it)) } else emptyList()
    private fun snimek(jmeno: String) {
        SystemClock.sleep(900)
        val s = File(c.filesDir, "snimky").apply { mkdirs() }
        try { i.uiAutomation.takeScreenshot()?.let { b -> File(s, "$jmeno.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) } } } catch (e: java.io.IOException) { /* nevadí */ }
    }
    /**
     * Jak světlé je plátno vlevo a u pravého kraje, z jednoho snímku. Dívá se na skutečný obraz, ne na to, co si o něm
     * myslí aplikace. Video ve zkoušce pořád mění jas, proto se čeká na světlý snímek: panel přes něj zůstává tmavý.
     */
    private fun jas(): Pair<Int, Int> = i.uiAutomation.takeScreenshot().let { b ->
        fun v(x: Double) = b.getPixel((b.width * x).toInt(), b.height / 2).let { (Color.red(it) + Color.green(it) + Color.blue(it)) / 3 }
        (v(0.3) to v(0.985)).also { b.recycle() }
    }
    private fun naPlatne(co: String, plati: (Int, Int) -> Boolean) = cekej(co) { jas().let { plati(it.first, it.second) } }
    private fun velke(kam: String? = null) = (i.startActivitySync(Intent(c, Obrazovka::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(Spousteni.KAM, kam)) as Obrazovka).also { i.waitForIdleSync(); SystemClock.sleep(300) }
    private fun Obrazovka.kde() = na { vybrano }
    private fun Obrazovka.napsano() = na { texty(window.decorView) }
    /** Všechno, co si Fuki nastavil. Procházení to nesmí změnit ani o písmeno. */
    private fun volby() = c.getSharedPreferences("volby", Context.MODE_PRIVATE).all.filterKeys { it != "zarizeni" }.toSortedMap().toString()

    /** Čidla jako na projektoru, ať sekce Teploty ukazuje čísla. */
    private fun cidla(): File = File(c.filesDir, "sys-nastaveni").apply {
        deleteRecursively()
        fun pis(cesta: String, co: String) = File(this, cesta).apply { parentFile!!.mkdirs(); writeText(co) }
        for ((n, t) in listOf(48, 67, 77, 76).withIndex()) pis("class/projector/laser-projector/projector-$n-temp/temp", "$t\n")
        pis("class/projector/laser-projector/fan_level", "5 0\n"); pis("class/thermal/thermal_zone0/type", "soc_thermal\n"); pis("class/thermal/thermal_zone0/temp", "61000\n")
        Teploty.sys = this
    }

    // ---- velké nastavení ----

    /** Všech osm sekcí jde projít samotnými šipkami, nic se tím nezmění a nikam se neodejde. */
    @Test fun prochazeniNicNezmeni() {
        cidla(); Volby(c).mereni = false
        val o = velke()
        val jinam = Instrumentation.ActivityMonitor(null as android.content.IntentFilter?, null, true).also { i.addMonitor(it) }
        try {
            val pred = volby()
            assertEquals("kdo přijde z Kina, začíná v první sekci", "Plocha a aplikace", o.kde())
            klavesa(NAHORU); assertEquals("nad ní je cesta na plochu", "Otevřít plochu Kino", o.kde()); snimek("n-0-plocha"); klavesa(NAHORU); klavesa(DOLU)
            val sekce = "Plocha a aplikace|Pozadí a videa|Televize a Plex|Start a ovladač|HDMI a hry|Teploty|Projektor a síť|Telefon a aktualizace".split("|")
            for ((n, s) in sekce.withIndex()) {
                assertEquals(s, o.kde()); assertTrue("obsah vpravo je vidět hned: ${o.napsano()}", o.napsano().count { it == s } == 2)
                snimek("n-${n + 1}-vlevo")
                klavesa(VPRAVO)
                val radky = ArrayList<String>()
                // Dolů až na konec, pak doprava na každém řádku. Doprava nesmí udělat vůbec nic.
                while (true) { val r = o.kde(); if (r in radky) break; radky += r; if (radky.size == 1) snimek("n-${n + 1}-vpravo"); klavesa(VPRAVO); assertEquals("$s: doprava nic nedělá", r, o.kde()); klavesa(DOLU) }
                assertTrue("$s má co nabídnout: $radky", radky.size >= 4)
                assertTrue("sekce vlevo zůstává vidět", na { o.vlevoVybrano } == s)
                klavesa(VLEVO); assertEquals("doleva zpátky na sekci", s, o.kde())
                klavesa(VPRAVO); assertEquals("a znovu na stejný řádek", radky.last(), o.kde()); klavesa(ZPET); assertEquals("Zpět dělá totéž co doleva", s, o.kde())
                klavesa(DOLU)
            }
            assertEquals("procházení nic nezměnilo", pred, volby()); assertEquals("a nikam neodešlo", 0, jinam.hits)
            klavesa(ZPET); cekej("Zpět ze sekcí nastavení zavře") { o.isFinishing || o.isDestroyed }
        } finally { i.removeMonitor(jinam); na { o.finish() } }
    }

    /**
     * Projde úplně všechny stránky, které jdou otevřít beze změny, a hlídá, že se nikde neuřízlo vysvětlení. Hlavička má
     * pevnou výšku a u nouzového návratu z ní konec věty tiše zmizel. V bočním menu je místa ještě míň.
     */
    @Test fun vsechnyTextySeVejdou() {
        cidla()
        // Odchody jinam jen spolkne. Zapíná se až po otevření obrazovky, jinak by spolkl i ji.
        val jinam = Instrumentation.ActivityMonitor(null as android.content.IntentFilter?, null, true)
        // Stránek je přes sto, proto bez čekání, které jinde nechává doběhnout animace.
        fun klavesa(k: Int) { i.sendKeyDownUpSync(k); i.waitForIdleSync(); SystemClock.sleep(40) }
        val vadne = LinkedHashSet<String>(); val prosle = LinkedHashSet<String>()
        fun zmer(w: View, kde: String) { when {
            w.visibility != View.VISIBLE -> Unit
            w is TextView -> w.layout?.let { l -> if (w.text.isNotEmpty() && (l.getEllipsisCount(l.lineCount - 1) > 0 || l.height > w.height - w.paddingTop - w.paddingBottom || (w.parent as View).let { r -> w.bottom > r.height && r is android.widget.LinearLayout })) vadne += "$kde: ${w.text}" }
            w is ViewGroup -> (0 until w.childCount).forEach { zmer(w.getChildAt(it), kde) }
        } }
        /** Stojí na prvním řádku stránky [kde]. Projde ji a otevře každou další, která nikam neodchází. */
        fun projdi(kde: String, koren: () -> View, radek: () -> Radek?, hloubka: Int) {
            val videl = HashSet<String>()
            while (true) {
                val r = na(radek) ?: break
                if (!videl.add("${r.popis} ${r.klic}") || videl.size > 14) break
                na { zmer(koren(), kde) }
                if (r.dal && !r.odchod && hloubka < 5 && prosle.add("$kde / ${r.popis}")) {
                    klavesa(OK); if (na(radek)?.let { it.popis != r.popis || it.klic != r.klic } != false) { projdi("$kde / ${r.popis}", koren, radek, hloubka + 1); klavesa(ZPET) }
                    assertEquals("zpátky na řádku, ze kterého se šlo ($kde)", r.popis, na(radek)?.popis)
                }
                klavesa(DOLU)
            }
        }
        try {
            val o = velke(); i.addMonitor(jinam)
            for (n in 0 until 8) { val s = o.kde(); klavesa(VPRAVO); projdi(s, { o.window.decorView }, { o.radek }, 1); klavesa(VLEVO); assertEquals(s, o.kde()); klavesa(DOLU) }
            assertTrue("prošlo se i do hloubky: $prosle", prosle.any { "Nouzový návrat" in it } && prosle.any { "Vzhled plochy / " in it } && prosle.size > 30)
            na { o.finish() }; i.removeMonitor(jinam)
            val a = tv(); i.addMonitor(jinam); klavesa(MENU); assertTrue(na { a.menu.videt }); prosle.clear()
            projdi("menu", { a.menu.pohled }, { a.menu.radek }, 0)
            assertTrue("i boční menu: $prosle", prosle.any { "Nouzový návrat" in it } && prosle.size > 38)
        } finally { i.removeMonitor(jinam) }
        assertTrue("uříznuté texty (${vadne.size}):\n${vadne.joinToString("\n")}", vadne.isEmpty())
    }

    /** Přepínač vzhledu platí v otevřeném nastavení hned a stránka, na které člověk stojí, se nehne. */
    @Test fun vzhledSePrepneNaMiste() {
        Styl.video = "More"
        val o = velke()
        klavesa(VPRAVO); while (!o.kde().startsWith("Vzhled plochy")) klavesa(DOLU)
        klavesa(OK); assertEquals("Plocha: promítání", o.kde()); snimek("95-nastaveni-nove")
        val misto = na { o.kdeNaPlatne }
        klavesa(OK); assertEquals("Plocha: původní", o.kde()); snimek("96-nastaveni-puvodni")
        assertEquals("řádek zůstal, kde byl", misto, na { o.kdeNaPlatne })
        klavesa(OK); assertEquals("Plocha: promítání", o.kde()); assertEquals(misto, na { o.kdeNaPlatne })
        na { o.finish() }
    }

    /**
     * Kontrola Codexu u #72: po opakovaném pádu plochy stojí vpravo hlášení a OK na „Otevřít plochu Kino“ přitom vedlo
     * na něj, ne na plochu. Jediné OK ji musí zkusit otevřít, hlášení je vidět i bez něj a šipka nic nespustí.
     */
    @Test fun poPaduPlochyJdeZnovuOtevrit() {
        val o = i.startActivitySync(Intent(c, Obrazovka::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(Pojistka.PROC, "NullPointerException")) as Obrazovka
        i.waitForIdleSync()
        val plocha = Instrumentation.ActivityMonitor(null as android.content.IntentFilter?, null, true).also { i.addMonitor(it) }
        try {
            assertEquals("Otevřít plochu Kino", o.kde()); assertTrue("důvod je vidět hned: ${o.napsano()}", o.napsano().any { it.startsWith("NullPointerException.") } && "Plocha se nerozběhla" in o.napsano())
            klavesa(VPRAVO); assertEquals("šipka nic nespustí", 0, plocha.hits); assertEquals("Otevřít plochu Kino", o.kde())
            klavesa(OK); assertEquals("jedno OK, jeden pokus", 1, plocha.hits); assertTrue(o.napsano().any { it.startsWith("NullPointerException.") })
        } finally { i.removeMonitor(plocha); na { o.finish() } }
    }

    /** Hodnota se mění až OK. Nabídka začíná na tom, co platí, a Zpět ji zavře beze změny. */
    @Test fun hodnotyMeniJenOk() {
        val v = Volby(c)
        val o = velke("videa")
        fun naRadek(co: String) { for (k in listOf(DOLU, NAHORU)) repeat(12) { if (!o.kde().startsWith(co)) klavesa(k) }; assertTrue("$co, je ${o.kde()}", o.kde().startsWith(co)) }
        naRadek("Zvuk videí: naplno"); klavesa(OK); assertEquals("naplno: vybráno", o.kde()); snimek("n-vyber")
        klavesa(NAHORU); assertEquals("středně", o.kde()); assertEquals("dokud nezmáčkne OK, platí staré", 100, v.zvuk)
        klavesa(ZPET); assertEquals("Zvuk videí: naplno", o.kde()); assertEquals(100, v.zvuk)
        klavesa(OK); klavesa(NAHORU); klavesa(OK); assertEquals("Zvuk videí: středně", o.kde()); assertEquals(60, v.zvuk)
        // Hodnota z telefonu, kterou nabídka nezná, se neztratí.
        v.zvuk = 45; klavesa(OK); assertEquals("na 45 %: vybráno", o.kde()); klavesa(VLEVO); assertEquals("Zvuk videí: na 45 %", o.kde())
        naRadek("Plynulé opakování: zapnuto"); klavesa(OK); assertEquals("Plynulé opakování: vypnuto", o.kde()); assertFalse(v.plynule); klavesa(OK); assertTrue(v.plynule)
        // Přidržené OK je jeden stisk.
        val t = SystemClock.uptimeMillis(); for (n in 0..4) i.sendKeySync(KeyEvent(t, t + n * 50, KeyEvent.ACTION_DOWN, OK, n)); assertTrue("dokud se drží, nic", v.plynule)
        i.sendKeySync(KeyEvent(t, t + 400, KeyEvent.ACTION_UP, OK, 0)); i.waitForIdleSync(); assertFalse("po puštění jednou", v.plynule)
        na { o.finish() }
    }

    /** Údaje v rohu jsou v Teplotách i v HDMI. Vede to na jednu volbu, ne na dvě. */
    @Test fun udajeVRohuJsouJednaVolba() {
        val o = velke()
        fun naSekci(co: String) { for (k in listOf(DOLU, NAHORU)) repeat(9) { if (o.kde() != co) klavesa(k) }; assertEquals(co, o.kde()); klavesa(OK) }
        fun naRadek(co: String) { for (k in listOf(DOLU, NAHORU)) repeat(12) { if (!o.kde().startsWith(co)) klavesa(k) }; assertTrue("$co, je ${o.kde()}", o.kde().startsWith(co)) }
        naSekci("Teploty"); naRadek("Údaje v rohu: vypnuto"); klavesa(OK); naRadek("Přidat rozlišení: vypnuto"); klavesa(OK); snimek("n-roh")
        assertTrue(Volby(c).rohRozliseni); klavesa(ZPET); assertEquals("Údaje v rohu: vypnuto", o.kde()); klavesa(ZPET)
        Volby(c).roh = Stitek.VLEVO_DOLE
        naSekci("HDMI a hry"); naRadek("Údaje v rohu: vlevo dole"); klavesa(OK); naRadek("Přidat rozlišení: zapnuto")
        na { o.finish() }
    }

    /** Ovladač, jehož ☰ posílá něco jiného: zkouška to ukáže a tlačítko jde použít. */
    @Test fun zkouskaTlacitek() {
        val o = velke("klavesy"); val v = Volby(c)
        assertEquals("Kino v okně dostalo: zatím nic", o.kde())
        klavesa(MENU); assertEquals("Kino v okně dostalo: MENU (82), to je ono", o.kde()); assertTrue(o.napsano().none { it.startsWith("Použít místo") })
        klavesa(KeyEvent.KEYCODE_INFO); assertEquals("Kino v okně dostalo: INFO (165)", o.kde()); snimek("n-klavesy")
        klavesa(KeyEvent.KEYCODE_VOLUME_UP); assertEquals("hlasitost má svou práci", "Kino v okně dostalo: INFO (165)", o.kde())
        klavesa(DOLU); klavesa(DOLU); assertEquals("Použít místo ☰: INFO (165)", o.kde()); klavesa(OK); assertEquals(KeyEvent.KEYCODE_INFO, v.menuKod)
        for (k in listOf(NAHORU, DOLU)) repeat(4) { if (!o.kde().startsWith("Vrátit na ☰")) klavesa(k) }
        klavesa(OK); assertEquals(MENU, v.menuKod)
        klavesa(ZPET); cekej("přišlo se sem rovnou, Zpět vede ven") { o.isFinishing || o.isDestroyed }
    }

    // ---- boční menu v televizi ----

    private fun hrat() = Tv.Vysilani(Uri.fromFile(klip).toString(), chranene = false, hls = false)
    private fun tv(): TvObrazovka {
        if (!klip.exists()) Klip.vyrob(klip, 30)
        Tv.zdroj = { hrat() }; TvObrazovka.panelMs = 1_000; TvObrazovka.programMs = 300; TvObrazovka.tikMs = 150
        return (i.startActivitySync(Intent(c, TvObrazovka::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as TvObrazovka).also { televize = it; i.waitForIdleSync() }
    }
    private fun TvObrazovka.kde() = na { menu.vybrano }
    private fun TvObrazovka.menuNaRadek(co: String) { for (k in listOf(DOLU, NAHORU)) repeat(12) { if (!kde().startsWith(co)) klavesa(k) }; assertTrue("$co, je ${kde()}", kde().startsWith(co)) }

    /** Hlavní přání z issue #70: ☰ při televizi, něco změnit, zavřít a dívat se dál. Přehrávač se přitom nesmí hnout. */
    @Test fun menuPresZivouTelevizi() {
        cidla()
        val a = tv(); val v = Volby(c)
        cekej("hraje") { na { a.p?.isPlaying == true } }
        cekej("pruh zmizel") { na { a.naPanelu } == "" }
        val prehravac = na { a.p }; val vzniklo = na { a.vzniklo }; val uvolneno = na { a.uvolneno }; val stanice = na { a.ladi }
        fun nehnulo(kdy: String) { assertSame("$kdy: pořád tentýž přehrávač", prehravac, na { a.p }); assertTrue("$kdy: hraje", na { a.p!!.isPlaying }); assertEquals(kdy, listOf(vzniklo, uvolneno), na { listOf(a.vzniklo, a.uvolneno) }); assertEquals(kdy, stanice, na { a.ladi }) }

        klavesa(MENU); assertTrue("☰ menu vysune", na { a.menu.videt }); assertEquals("Plocha a aplikace", a.kde())
        // Panel nad videem uměl být otevřený, a přitom neviditelný: na plátně zůstal jen obraz.
        naPlatne("menu je vidět i na plátně a vlevo hraje obraz dál") { vlevo, vpravo -> vlevo > 110 && vpravo < 60 }; snimek("m-1-tv")
        val obraz = na { IntArray(2).also { a.menu.pohled.getLocationOnScreen(it) }[0] }; val u = c.resources.displayMetrics.widthPixels
        assertTrue("menu bere třetinu plátna, ne víc: $obraz z $u", obraz in (u * 0.64).toInt()..(u * 0.68).toInt())
        nehnulo("po otevření"); assertEquals("pruh ani seznam stanic pod ním nejsou", "" to "", na { a.naPanelu to a.vSeznamu })

        // Šipky a OK patří menu, stanice se nepřepíná.
        a.menuNaRadek("Teploty"); klavesa(OK)
        cekej("teploty běží přes obraz: ${na { texty(a.menu.pohled) }}") { na { texty(a.menu.pohled) }.containsAll(listOf("Laser 1", "77 °C", "76 °C")) }; snimek("m-2-teploty")
        a.menuNaRadek("Všechna čidla"); klavesa(OK); cekej("i ostatní čidla bez odchodu") { na { texty(a.menu.pohled) }.containsAll(listOf("Barevné kolo", "67 °C", "Procesor", "Ventilátor", "stupeň 5")) }; snimek("m-3-cidla"); klavesa(ZPET)
        a.menuNaRadek("Údaje v rohu"); klavesa(OK); a.menuNaRadek("Přidat rozlišení: vypnuto"); klavesa(OK); assertTrue("uložilo se hned", v.rohRozliseni); assertEquals("Přidat rozlišení: zapnuto", a.kde())
        nehnulo("po změně údaje v rohu")
        klavesa(ZPET); assertTrue(a.kde(), a.kde().startsWith("Údaje v rohu")); klavesa(VLEVO); assertEquals("doleva je taky krok zpátky", "Teploty", a.kde())

        // Výběr z možností přes obraz.
        a.menuNaRadek("Pozadí a videa"); klavesa(OK); a.menuNaRadek("Zvuk videí: naplno"); klavesa(OK); assertEquals("naplno: vybráno", a.kde()); snimek("m-4-vyber"); klavesa(NAHORU); klavesa(OK); assertEquals(60, v.zvuk); assertEquals("Zvuk videí: středně", a.kde())

        // Další ☰ zavře všechno najednou, i z hloubky. Puštění klávesy už nic neudělá.
        klavesa(MENU); assertFalse(na { a.menu.videt }); nehnulo("po zavření")
        cekej("panel odjel a není v obrazovce") { na { a.menu.pohled.parent == null } }; naPlatne("na plátně je zase celý obraz") { vlevo, vpravo -> vlevo > 110 && vpravo > 110 }; snimek("m-5-zavreno")
        // Ovladač zase patří televizi.
        klavesa(DOLU); cekej("šipka přepnula stanici") { na { a.kolikata } == 1 && na { a.p?.isPlaying == true } }

        // Zpět: o úroveň výš a z první stránky menu zavře. Televize zůstane.
        klavesa(MENU); klavesa(OK); klavesa(ZPET); assertEquals("Plocha a aplikace", a.kde()); klavesa(ZPET); assertFalse(na { a.menu.videt }); assertFalse(a.isFinishing)
        // Změna z menu je vidět i ve velkém nastavení.
        na { a.finish() }; val o = velke("videa"); for (k in 1..6) if (!o.kde().startsWith("Zvuk")) klavesa(DOLU); assertEquals("Zvuk videí: středně", o.kde()); na { o.finish() }
    }

    /** Podržené a předčasně puštěné klávesy, hlasitost, vypnuté ☰ a cesta bez něj. */
    @Test fun klavesyBocnihoMenu() {
        val a = tv(); val v = Volby(c)
        cekej("hraje") { na { a.p?.isPlaying == true } }
        val prehravac = na { a.p }
        fun stisk(akce: Int, k: Int, opakovani: Int = 0) = na { a.dispatchKeyEvent(KeyEvent(0, SystemClock.uptimeMillis(), akce, k, opakovani)) }
        val D = KeyEvent.ACTION_DOWN; val U = KeyEvent.ACTION_UP
        // Podržené ☰ menu otevře jednou, neblikne s ním.
        assertTrue(stisk(D, MENU)); for (n in 1..5) assertTrue(stisk(D, MENU, n)); assertTrue(stisk(U, MENU)); assertTrue(na { a.menu.videt })
        // Hlasitost jde dál, ostatní klávesy se k televizi nedostanou.
        assertFalse("hlasitost řeší Android", stisk(D, KeyEvent.KEYCODE_VOLUME_UP)); stisk(U, KeyEvent.KEYCODE_VOLUME_UP)
        assertTrue(stisk(D, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)); assertTrue(stisk(U, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)); assertTrue(na { a.p!!.isPlaying })
        // OK stisknuté v menu, které se mezitím zavřelo: puštění nesmí otevřít seznam stanic.
        assertTrue(stisk(D, OK)); assertTrue(stisk(D, MENU)); assertFalse(na { a.menu.videt }); assertTrue(stisk(U, MENU)); assertTrue(stisk(U, OK)); assertEquals("", na { a.vSeznamu })
        // Puštění Zpět, jehož stisk menu nevidělo, ho nezavře.
        stisk(D, MENU); stisk(U, MENU); stisk(U, ZPET); assertTrue(na { a.menu.videt })
        // Nikdo na něj nesáhl: samo se zavře.
        na { a.menu.zavri(hned = true) }; BocniMenu.dobaMs = 700; klavesa(MENU); cekej("zapomenuté menu se zavřelo") { !na { a.menu.videt } }; BocniMenu.dobaMs = 60_000

        // ☰ nechat být: menu se neotevře, ale cesta k němu zůstane v seznamu stanic.
        v.menu = Volby.MENU_NIKDE; klavesa(MENU); assertFalse(na { a.menu.videt })
        klavesa(OK); assertTrue(na { a.vSeznamu }.isNotEmpty()); klavesa(VLEVO); assertTrue("šipka vlevo v seznamu stanic", na { a.menu.videt }); assertEquals("", na { a.vSeznamu })
        klavesa(MENU); assertFalse("otevřené menu ☰ zavře vždycky", na { a.menu.videt })
        // Jen v Televizi: tady funguje. Jiné tlačítko místo ☰ taky.
        v.menu = Volby.MENU_TV; klavesa(MENU); assertTrue(na { a.menu.videt }); klavesa(MENU)
        v.menuKod = KeyEvent.KEYCODE_INFO; repeat(3) { klavesa(MENU) }; assertFalse(na { a.menu.videt })
        // Nevyužité ☰ dřív po druhém stisku otevřelo prázdnou nabídku Androidu a ta pak brala všechny klávesy.
        assertTrue("okno Televize má klávesy pořád", na { a.hasWindowFocus() }); klavesa(KeyEvent.KEYCODE_INFO); assertTrue("menu otevřelo INFO", na { a.menu.videt }); klavesa(KeyEvent.KEYCODE_INFO); assertFalse(na { a.menu.videt })
        assertSame("a celou dobu hraje totéž", prehravac, na { a.p })
    }

    /** V záznamu z archivu OK pozastavuje a šipky posouvají. Pod menu nesmí ani jedno. */
    @Test fun menuPresZaznam() {
        val ted = Zaznamy.poledne(0, System.currentTimeMillis()); Zaznamy.nyni = { ted }
        fun za(m: Int) = ted + m * 60_000L
        Zaznamy.zdrojDne = { _, _ -> listOf(Zaznamy.Porad("111111", "Dopolední film", za(-180), za(-90)), Zaznamy.Porad("333333", "Právě běžící pořad", za(-10), za(50))) }
        Zaznamy.zdroj = { _, _ -> hrat() }
        val a = tv()
        cekej("živě") { na { a.p?.isPlaying == true } }
        klavesa(OK); klavesa(VPRAVO); cekej("program dne") { na { a.vDni }.contains("Dopolední film") }; klavesa(NAHORU); klavesa(OK)
        cekej("záznam hraje") { na { a.p?.isPlaying == true && a.hrajeZaznam == "111111" } }
        val prehravac = na { a.p }; val odkud = na { a.p!!.currentPosition }; val zacatek = SystemClock.elapsedRealtime()
        klavesa(MENU); assertTrue(na { a.menu.videt }); snimek("m-6-zaznam")
        klavesa(DOLU); klavesa(OK); klavesa(VPRAVO); klavesa(VPRAVO); klavesa(DOLU); klavesa(ZPET); klavesa(MENU)
        assertFalse(na { a.menu.videt }); assertSame(prehravac, na { a.p }); assertTrue("nezastavil se", na { a.p!!.playWhenReady }); assertEquals("111111", na { a.hrajeZaznam })
        val kde = na { a.p!!.currentPosition }; val uplynulo = SystemClock.elapsedRealtime() - zacatek
        assertTrue("běží dál od $odkud a neskočil: $kde po $uplynulo ms", kde in odkud..odkud + uplynulo + 1_500)
        klavesa(OK); cekej("OK zase pozastavuje") { na { !a.p!!.playWhenReady } }
    }

    /** Odejít od obrazu jde jen po potvrzení, a „Zůstat“ nechá všechno, jak je. */
    @Test fun odchodSeNapredZepta() {
        val a = tv(); cekej("hraje") { na { a.p?.isPlaying == true } }
        val telefon = i.addMonitor(PresTelefon::class.java.name, null, false)
        try {
            klavesa(MENU); a.menuNaRadek("Telefon a aktualizace"); klavesa(OK); a.menuNaRadek("Nastavit z telefonu"); klavesa(OK)
            assertEquals("Odejít od obrazu?", na { a.menu.naNadpisu }); assertEquals("bezpečné je první", "Zůstat", a.kde()); snimek("m-7-odejit")
            klavesa(OK); assertTrue(a.kde(), a.kde().startsWith("Nastavit z telefonu")); assertEquals(0, telefon.hits); assertTrue(na { a.p!!.isPlaying })
            klavesa(OK); klavesa(DOLU); klavesa(OK)
            val t = telefon.waitForActivityWithTimeout(8_000) ?: throw AssertionError("po potvrzení se to neotevřelo")
            cekej("menu se zavřelo a televize nehraje") { na { !a.menu.videt && a.p == null } }
            na { t.finish() }; cekej("po návratu zase hraje") { na { a.p?.isPlaying == true } }
        } finally { i.removeMonitor(telefon) }
    }

    /**
     * Kontrola Codexu u #72: menu zavřené uprostřed přesouvání lístku si nechalo rozdělané pořadí a po otevření ho dál
     * ukazovalo jako přesun, který už neposlouchal.
     */
    @Test fun zavreniUprostredPresunuNicNenecha() {
        val v = Volby(c); val pred = Spousteni.listky(c); val a = tv(); cekej("hraje") { na { a.p?.isPlaying == true } }
        fun napsano() = na { texty(a.menu.pohled) }
        val zavreni = listOf<Pair<String, () -> Unit>>("☰" to { klavesa(MENU) }, "Domů a panel" to { na { BocniMenu.zavriOtevrene() } },
            "čas" to { BocniMenu.dobaMs = 300; klavesa(NAHORU); cekej("samo se zavřelo") { !na { a.menu.videt } }; BocniMenu.dobaMs = 60_000 })
        for ((jak, zavri) in zavreni) {
            klavesa(MENU); a.menuNaRadek("Plocha a aplikace"); klavesa(OK); a.menuNaRadek("Lístky na ploše"); klavesa(OK)
            assertTrue("$jak: ${a.kde()}", a.kde().startsWith("1.  Xbox")); klavesa(OK); a.menuNaRadek("Přesunout"); klavesa(OK); klavesa(DOLU)
            assertTrue("$jak: přesouvá se: ${napsano()}", napsano().any { "přesouváš" in it })
            zavri(); assertFalse(jak, na { a.menu.videt }); assertEquals("$jak: nic se neuložilo", pred, Spousteni.listky(c))
            klavesa(MENU); a.menuNaRadek("Plocha a aplikace"); klavesa(OK); a.menuNaRadek("Lístky na ploše"); klavesa(OK)
            assertTrue("$jak: původní pořadí: ${napsano()}", "1.  Xbox" in napsano() && "Přidat lístek" in napsano() && napsano().none { "přesouv" in it })
            klavesa(DOLU); assertTrue("$jak: šipky zase vybírají: ${a.kde()}", a.kde().startsWith("2.  Aplikace")); klavesa(MENU)
        }
        assertEquals(pred, Spousteni.listky(c)); assertTrue(na { a.p!!.isPlaying }); assertNotNull(v)
    }

    /**
     * Kontrola Codexu u #72: instalace potvrzená v menu, které člověk mezitím zavřel a otevřel znovu, nesmí přerušit
     * televizi. Stažený soubor počká na další vědomé OK.
     */
    @Test fun instalaceZMinulehoOtevreniNeprerusiTelevizi() {
        c.getSharedPreferences("nase", Context.MODE_PRIVATE).edit().clear().commit()
        Nase.instalace = { "0.20.1-fuki53" }; Nase.zdroj = { 56 }
        val pust = java.util.concurrent.CountDownLatch(1); var stazeno = 0
        Nase.instalator = { pust.await(30, java.util.concurrent.TimeUnit.SECONDS); stazeno++; Intent(c, VsechnyAplikace::class.java) }
        val a = tv(); cekej("hraje") { na { a.p?.isPlaying == true } }; val prehravac = na { a.p }
        val okna = i.addMonitor(VsechnyAplikace::class.java.name, null, false)
        fun napsano() = na { texty(a.menu.pohled) }
        fun potvrd() { a.menuNaRadek("TitulkyCZ: nainstalovat"); klavesa(OK); a.menuNaRadek("Odejít a otevřít"); klavesa(OK) }
        try {
            klavesa(MENU); a.menuNaRadek("Telefon a aktualizace"); klavesa(OK); cekej("řádek je: ${napsano()}") { "TitulkyCZ: nainstalovat novou verzi" in napsano() }
            cekej("hledání verze doběhlo") { napsano().none { it.startsWith("Hledám") } }; potvrd(); cekej("stahuje: ${napsano()}") { napsano().any { it.startsWith("Stahuji TitulkyCZ") } }
            klavesa(MENU); assertFalse(na { a.menu.videt }); klavesa(MENU); a.menuNaRadek("Teploty"); klavesa(OK)
            pust.countDown(); cekej("řekne, že je staženo: ${napsano()}") { napsano().any { it.startsWith("Nová verze TitulkyCZ je stažená") } }
            SystemClock.sleep(500); assertEquals("instalátor se sám neotevřel", 0, okna.hits); assertSame("a hraje totéž", prehravac, na { a.p }); assertTrue(na { a.menu.videt && a.p!!.isPlaying })
            klavesa(ZPET); a.menuNaRadek("Telefon a aktualizace"); klavesa(OK); potvrd(); cekej("po dalším OK ano") { okna.hits == 1 && okna.lastActivity != null }; assertEquals(2, stazeno)
            na { okna.lastActivity.finish() }
        } finally { pust.countDown(); i.removeMonitor(okna); Nase.instalator = null }
    }

    /** Kontrola Codexu u #72: ventilátor a jas, které se ozvou až napodruhé, se na stránce doplní, a staré číslo nezůstane. */
    @Test fun cidlaSeDoplniAZestarnou() {
        val sys = cidla(); val laser = File(sys, "class/projector/laser-projector"); val teploty = laser.listFiles()!!.filter { it.name.startsWith("projector-") }; val soc = File(sys, "class/thermal")
        val stranou = File(c.filesDir, "sys-stranou").apply { deleteRecursively(); mkdirs() }
        for (f in teploty + soc + File(laser, "fan_level")) assertTrue(f.renameTo(File(stranou, f.name)))
        val a = tv(); fun napsano() = na { texty(a.menu.pohled) }
        try {
            klavesa(MENU); a.menuNaRadek("Teploty"); klavesa(OK); a.menuNaRadek("Všechna čidla"); klavesa(OK)
            cekej("prázdné první měření to řekne: ${napsano()}") { "Projektor žádnou teplotu neukázal" in napsano() }
            assertTrue(File(stranou, "fan_level").renameTo(File(laser, "fan_level"))); cekej("samotný ventilátor přibyl: ${napsano()}") { napsano().containsAll(listOf("Ventilátor", "stupeň 5")) }
            File(laser, "projector-bl").mkdirs(); File(laser, "projector-bl/brightness_max").writeText("200\n"); File(laser, "projector-bl/brightness").writeText("150\n"); cekej("a jas taky: ${napsano()}") { napsano().containsAll(listOf("Jas laseru", "75 %")) }
            File(laser, "fan_level").delete(); cekej("řádek zůstane a řekne, že neměří: ${napsano()}") { napsano().containsAll(listOf("Ventilátor", "neměří")) }
            val skok = java.util.concurrent.atomic.AtomicLong(SystemClock.elapsedRealtime()); Teploty.hodiny = { skok.addAndGet(20_000) }
            cekej("staré číslo nezůstane: ${napsano()}") { napsano().let { "75 %" !in it && it.count { t -> t == "…" } == 2 } }
        } finally { Teploty.hodiny = { SystemClock.elapsedRealtime() }; stranou.deleteRecursively(); sys.deleteRecursively() }
    }

    // ---- boční menu přes cizí obraz ----

    private fun sluzba(): Domu = na { Domu() }.also { d ->
        android.content.ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java).apply { isAccessible = true }.invoke(d, c)
        sluzba = d; Domu.ziva = d
    }
    private fun Domu.stisk(k: Int): Boolean = na { onKeyEvent(KeyEvent(0, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, k, 0)) } or na { onKeyEvent(KeyEvent(0, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, k, 0)) }

    /** Panel s lístky: šipkou na lístek Nastavení. Počet stisků je omezený, ať se zkouška nikdy nezasekne. */
    private fun Domu.naListekNastaveni() {
        val kam = na { panel.nabidka }.indexOf("Nastavení")
        repeat(12) { if (na { panel.vyber } < kam) stisk(VPRAVO) }
        assertEquals("lístek Nastavení v ${na { panel.nabidka }}, panel svítí: ${na { panel.videt }}", kam, na { panel.vyber }); assertTrue("lístek tam je", kam >= 0)
    }

    /** Kontrola Codexu u #72: když Android okno menu odmítne, panel s lístky zůstane. Jinak by nesvítil žádný. */
    @Test fun odmitnuteOknoNechaPanelSListky() {
        val d = sluzba(); var pustit = false; var odebrano = 0
        val m = na { BocniMenu(c, object : BocniMenu.Misto { override fun pridej(w: View, sirka: Int) = pustit; override fun odeber(w: View) { odebrano++ } }) }
        na { d.panel.ukaz() }; assertFalse("okno nejde přidat", na { m.ukaz() }); assertTrue("lístky svítí dál", na { d.panel.videt && !m.videt }); assertEquals(0, odebrano)
        pustit = true; assertTrue(na { m.ukaz() }); assertTrue("po přidání je menu vystřídá", na { !d.panel.videt && m.videt }); na { m.zavri(hned = true) }; assertEquals(1, odebrano)
    }

    /** Kontrola Codexu u #73: totéž přes podržené Domů → lístek Nastavení → OK. Velké nastavení by hráče odvedlo ze hry. */
    @Test fun odmitnuteOknoPresListekNeodvedeZeHry() {
        c.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); cekej("Kino není vepředu") { Vpredu.obrazovka == null }; SystemClock.sleep(800)
        val velke = i.addMonitor(Obrazovka::class.java.name, null, true); val smi = Domu.typOkna
        try {
            val d = sluzba(); na { d.panel.ukaz() }
            // Okno aplikace bez obrazovky Android opravdu odmítne, panel už svítí v povoleném.
            Domu.typOkna = WindowManager.LayoutParams.TYPE_APPLICATION
            d.naListekNastaveni(); assertTrue("OK patří panelu", d.stisk(OK)); SystemClock.sleep(600)
            assertTrue("lístky svítí dál a menu ne", na { d.panel.videt && !d.menu.videt }); assertEquals("velké nastavení se neotevřelo", 0, velke.hits); assertNull("hra je pořád vepředu", Vpredu.obrazovka)
            assertTrue("a OK jde zkusit znovu", d.stisk(OK)); assertTrue(na { d.panel.videt }); assertEquals(0, velke.hits)
            // Zpět panel zavře a hra má ovladač zpátky.
            d.stisk(KeyEvent.KEYCODE_BACK); assertFalse(na { d.panel.videt }); assertFalse(d.stisk(OK))
        } finally { Domu.typOkna = smi; i.removeMonitor(velke) }
    }

    /** Přes hru nebo Plex kreslí menu služba usnadnění. Klávesy bere, jen dokud svítí, a dva panely přes sebe nikdy. */
    @Test fun menuPresCiziObraz() {
        val v = Volby(c); val d = sluzba()
        // Něco cizího přes celé plátno, tady místo hry nastavení Androidu.
        c.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); cekej("Kino není vepředu") { Vpredu.obrazovka == null }; SystemClock.sleep(800)
        assertFalse("bez menu jdou šipky hře", d.stisk(DOLU))
        v.menu = Volby.MENU_TV; assertFalse("jen v Televizi: ☰ patří hře", d.stisk(MENU)); v.menu = Volby.MENU_VSUDE
        assertTrue(d.stisk(MENU)); assertTrue(na { d.menu.videt }); assertNull("obraz pod ním je pořád ten samý", Vpredu.obrazovka); snimek("m-8-pres-cizi")
        assertTrue(d.stisk(DOLU)); assertEquals("Pozadí a videa", na { d.menu.vybrano }); assertFalse("hlasitost jde dál", d.stisk(KeyEvent.KEYCODE_VOLUME_UP))
        // Panel s lístky menu vystřídá a naopak.
        na { d.panel.ukaz() }; assertTrue(na { d.panel.videt && !d.menu.videt }); assertTrue(d.stisk(MENU)); assertTrue(na { !d.panel.videt && d.menu.videt })
        assertTrue(d.stisk(MENU)); assertFalse(na { d.menu.videt }); assertFalse("a hra má ovladač zpátky", d.stisk(OK))
        // Kontrola Codexu u #72: „jen v Televizi“ nechá ☰ hře, takže ani panel s lístky nesmí zmizet.
        v.menu = Volby.MENU_TV; na { d.panel.ukaz() }; assertFalse("☰ dostane hra", d.stisk(MENU)); assertTrue("a panel svítí dál", na { d.panel.videt && !d.menu.videt }); na { d.panel.schovej(hned = true) }
        // Bez ☰: podržené Domů a lístek Nastavení.
        v.menu = Volby.MENU_NIKDE; assertFalse(d.stisk(MENU))
        na { d.panel.ukaz() }; d.naListekNastaveni()
        d.stisk(OK); assertTrue("lístek Nastavení vysune menu", na { d.menu.videt && !d.panel.videt }); assertNull(Vpredu.obrazovka)
        // Domů menu zavře, ať patří komukoli.
        v.domu = false; assertFalse(d.stisk(KeyEvent.KEYCODE_HOME)); assertFalse(na { d.menu.videt })
    }

    /** V Televizi hlídá ☰ služba i obrazovka sama. Otevřít se smí jen jedno menu a panel s lístky nesmí svítit pod ním. */
    @Test fun vTeleviziSeMenuNeotevreDvakrat() {
        val d = sluzba(); val a = tv(); cekej("hraje") { na { a.p?.isPlaying == true } }
        // Klávesa jde napřed službě a jen když si ji nevezme, dostane ji televize.
        fun ovladac(k: Int) { if (!d.stisk(k)) klavesa(k) else SystemClock.sleep(200) }
        ovladac(MENU); assertTrue("menu Televize", na { a.menu.videt }); assertFalse("a ne ještě jedno ze služby", na { d.menu.videt })
        ovladac(DOLU); assertEquals("Pozadí a videa", a.kde()); ovladac(MENU); assertFalse(na { a.menu.videt || d.menu.videt })
        // Podržené Domů: panel s lístky vystřídá menu Televize.
        ovladac(MENU); na { d.panel.ukaz() }; assertTrue(na { d.panel.videt && !a.menu.videt })
        ovladac(MENU); assertTrue("☰ zase naopak", na { !d.panel.videt && a.menu.videt }); snimek("m-9-tv-po-panelu"); ovladac(MENU)
        na { d.panel.ukaz() }; d.naListekNastaveni(); d.stisk(OK)
        assertTrue("lístek Nastavení na panelu nad televizí", na { a.menu.videt }); assertTrue(na { a.p!!.isPlaying }); ovladac(ZPET); assertFalse(na { a.menu.videt }); assertFalse(a.isFinishing)
    }

    /** Štítek s teplotou v pravém rohu uhne vedle menu a po zavření se vrátí. */
    @Test fun stitekUhneMenu() {
        cidla(); val v = Volby(c); v.roh = Stitek.VPRAVO_NAHORE; val d = sluzba()
        val s = Stitek(c, WindowManager.LayoutParams.TYPE_TOAST)
        try {
            na { s.nastav() }; val doma = na { s.odKraje!! }; na { s.uhni(640) }; assertEquals(doma + 640, na { s.odKraje }); na { s.uhni(0) }; assertEquals(doma, na { s.odKraje })
            v.roh = Stitek.VLEVO_DOLE; na { s.nastav(); s.uhni(640) }; assertEquals("vlevo nepřekáží", doma, na { s.odKraje })
        } finally { na { s.konec() }; assertNotNull(d) }
    }
}
