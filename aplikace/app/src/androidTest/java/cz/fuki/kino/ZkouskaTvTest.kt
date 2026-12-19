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
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLHandshakeException

/**
 * Zkouška TV na Androidu 6. Místo vysílání ČT hraje krátké video vyrobené v zařízení, na internet se nesahá.
 * Jestli projektor přehraje skutečné vysílání, tahle zkouška neříká. To ukáže až obrazovka na projektoru.
 */
@RunWith(AndroidJUnit4::class)
class ZkouskaTvTest {
    private val i = InstrumentationRegistry.getInstrumentation()
    private val c = i.targetContext
    private val klip = File(c.cacheDir, "zkouska-tv-30.mp4")
    private val ptali = Collections.synchronizedList(ArrayList<String>())
    private var otevrena: ZkouskaTv? = null
    @Volatile private var hz = 60f

    private fun hrat() = Tv.Vysilani(Uri.fromFile(klip).toString(), chranene = false, hls = false)
    private fun rezim(id: Int, hz: Float) = ZkouskaTv.Rezim(id, 1920, 1080, hz)

    @Before fun priprav() {
        if (!klip.exists()) Klip.vyrob(klip, 30)
        Tv.zdroj = { s -> ptali += s.id; hrat() }
        // Plátno emulátoru se mezi stroji liší, zkoušky proto mají vlastní: jen 60 Hz.
        ZkouskaTv.rezimyPro = { rezim(1, 60f) to listOf(rezim(1, 60f)) }
        ZkouskaTv.staciMs = 3_000
    }
    @After fun uklid() {
        otevrena?.let { a -> i.runOnMainSync { a.finish() } }
        Tv.zdroj = null; Tv.zdrojChraneny = null; ZkouskaTv.rezimyPro = null; ZkouskaTv.staciMs = 10_000
    }

    private fun otevri() = (i.startActivitySync(Intent(c, ZkouskaTv::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ZkouskaTv).also { otevrena = it; i.waitForIdleSync() }
    private fun <T> na(co: () -> T): T { var v: T? = null; i.runOnMainSync { v = co() }; @Suppress("UNCHECKED_CAST") return v as T }
    private fun cekej(co: String, kdy: () -> Boolean) { val k = SystemClock.uptimeMillis() + 20_000; while (!kdy()) { assertTrue(co, SystemClock.uptimeMillis() < k); SystemClock.sleep(100) } }
    private fun text(a: ZkouskaTv) = na { a.popis.text.toString() }
    private fun hraje(a: ZkouskaTv) = na { a.p?.isPlaying } == true
    private fun klavesa(k: Int) { i.sendKeyDownUpSync(k); SystemClock.sleep(400) }
    private fun zaznam() = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "brief")).inputStream.bufferedReader().use { it.readText() }

    @Test fun prehrajeZmeriAPrepne() {
        val a = otevri()
        cekej("první stanice hraje: ${text(a)}") { hraje(a) && text(a).contains("320×240") }
        cekej("změří obraz, zvuk a plynulost: ${text(a)}") { text(a).let { it.contains("snímků za vteřinu") && it.contains("Zvuk:  AAC") && it.contains("Plynulost:  zahozeno") && it.contains("Přenos:  nechráněný") } }
        cekej("po souvislém hraní zapíše výsledek: ${text(a)}") { text(a).contains("ČT sport:  hraje 320×240") }
        text(a).let { t ->
            assertTrue(t, t.contains("ČT sport  (1 ze 5)")); assertTrue(t, t.contains("Projektor:  Widevine")); assertTrue(t, t.contains("Plátno:  1920×1080 při 60 Hz, jiný režim nenabízí"))
            assertTrue("výsledek nese skutečnou frekvenci plátna: $t", t.contains("zvuková stopa ano, dekodér zvuku běží") && t.contains("plátno 60 Hz"))
            assertFalse("adresa vysílání není vidět: $t", t.contains("file:") || t.contains("http") || t.contains(klip.name))
        }
        val prvni = na { a.p }
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("druhá stanice hraje: ${text(a)}") { text(a).contains("ČT2  (2 ze 5)") && hraje(a) }
        assertNotSame("starý přehrávač je pryč", prvni, na { a.p }); assertEquals(listOf("CH_4", "CH_2"), ptali.toList())
        assertTrue("výsledek první stanice zůstal: ${text(a)}", text(a).contains("ČT sport:  hraje 320×240"))
        klavesa(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(text(a), text(a).contains("Plátno v tomhle rozlišení 50 Hz nenabízí"))
        klavesa(KeyEvent.KEYCODE_BACK)
        cekej("po Zpět je zavřeno") { a.isDestroyed }
        assertNull("a nic nehraje", na { a.p })
    }

    /** Nález 1 z kontroly PR #26: žádost o 50 Hz není 50 Hz. Výsledek nese to, co plátno opravdu dělá. */
    @Test fun zadostO50HzNeniPotvrzeni() {
        ZkouskaTv.rezimyPro = { rezim(if (hz == 50f) 2 else 1, hz) to listOf(rezim(1, 60f), rezim(2, 50f)) }
        val a = otevri()
        cekej("výsledek při 60 Hz: ${text(a)}") { text(a).contains("ČT sport:  hraje 320×240") && text(a).contains("plátno 60 Hz") }
        assertTrue(text(a), text(a).contains("umí i 1920×1080 při 50 Hz"))
        klavesa(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(text(a), text(a).contains("Žádám o 50 Hz…"))
        // Plátno žádost přešlo mlčky a běží dál na 60 Hz.
        cekej("přizná, že se nepřepnulo: ${text(a)}") { text(a).contains("Projektor žádost o 50 Hz nevyslyšel, plátno dál běží na 60 Hz") }
        text(a).let { t -> assertTrue(t, t.contains("plátno 60 Hz")); assertFalse("50 Hz se nikde netvrdí: $t", t.contains("plátno 50 Hz") || t.contains("běží na 50 Hz")) }
        // Přepne se až opožděně. Měření začíná znovu a teprve nové nese 50 Hz.
        hz = 50f
        cekej("pozná skutečné přepnutí: ${text(a)}") { text(a).contains("Plátno běží na 50 Hz") }
        assertTrue("měří se od začátku: ${text(a)}", Regex("měřím [0-2] s").containsMatchIn(text(a)))
        assertTrue("starý výsledek zůstává pravdivý: ${text(a)}", text(a).contains("plátno 60 Hz"))
        cekej("nový výsledek při 50 Hz: ${text(a)}") { text(a).contains("ČT sport:  hraje 320×240") && text(a).contains("plátno 50 Hz") }
        // Další OK žádost vezme zpět.
        klavesa(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(text(a), text(a).contains("Žádost o 50 Hz vzata zpět"))
    }

    /** Nález 3: první snímek a pak stojící obraz není úspěch, ani když přehrávač tvrdí, že je připravený. */
    @Test fun stojiciObrazNeniUspech() {
        ZkouskaTv.staciMs = 4_000
        val a = otevri()
        cekej("první snímek: ${text(a)}") { text(a).contains("Plynulost:") }
        na { a.p!!.pause() }
        SystemClock.sleep(7_000)
        text(a).let { t ->
            assertTrue(t, t.contains("ČT sport:  obraz stojí") && t.contains("souvisle nehrál ani 4 s")); assertTrue(t, Regex("Stav:  .*obraz stojí").containsMatchIn(t))
            assertFalse("úspěch se nepíše: $t", t.contains("ČT sport:  hraje"))
        }
        // Stojící pokus nezůstane jako úspěch ani po přepnutí jinam.
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("druhá hraje") { hraje(a) }
        assertTrue(text(a), text(a).contains("ČT sport:  obraz stojí")); assertFalse(text(a), text(a).contains("ČT sport:  hraje"))
        // Když hraje dost dlouho a zastaví se potom, řádek řekne obojí.
        cekej("druhá má úspěch: ${text(a)}") { text(a).contains("ČT2:  hraje 320×240") }
        na { a.p!!.pause() }
        cekej("zastavení po úspěchu: ${text(a)}") { text(a).contains("ČT2:  obraz stojí") && text(a).contains("předtím hrál 320×240") }
    }

    /** Nález z návrhu v Issue #24: při rychlém A → B platí jen poslední požadavek. */
    @Test fun opozdenaOdpovedPrvniStaniceNicNezmeni() {
        val pustit = CountDownLatch(1)
        // Schválně nejde přerušit: odpověď na první stanici dorazí pozdě, ať se děje cokoli.
        Tv.zdroj = { s -> ptali += s.id; if (s.id == "CH_4") { val konec = SystemClock.uptimeMillis() + 15_000; while (pustit.count > 0 && SystemClock.uptimeMillis() < konec) try { Thread.sleep(50) } catch (e: InterruptedException) { /* čeká dál */ } }; hrat() }
        val a = otevri()
        cekej("ptá se na první") { ptali.contains("CH_4") }
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        SystemClock.sleep(800)
        assertNull("druhý dotaz čeká, až první skončí", na { a.p }); assertEquals(listOf("CH_4"), ptali.toList())
        pustit.countDown()
        cekej("hraje druhá, ne opožděná první: ${text(a)}") { text(a).contains("ČT2  (2 ze 5)") && hraje(a) }
        val druhy = na { a.p }
        SystemClock.sleep(1_000)
        assertSame(druhy, na { a.p }); assertEquals(listOf("CH_4", "CH_2"), ptali.toList())
    }

    /**
     * Druhé kolo kontroly: A → B → A, když původní dotaz na A skončí těsně po návratu. Poslední volbu smí pustit jen jedna cesta,
     * jinak vzniknou dva přehrávače a jeden z nich už nikdo neuvolní.
     */
    @Test fun rychlyNavratNaPrvniStaniciNevyrobiDvaPrehravace() {
        val pustit = CountDownLatch(1)
        val prvni = java.util.concurrent.atomic.AtomicBoolean(true)
        Tv.zdroj = { s -> ptali += s.id; if (prvni.getAndSet(false)) { val konec = SystemClock.uptimeMillis() + 15_000; while (pustit.count > 0 && SystemClock.uptimeMillis() < konec) try { Thread.sleep(20) } catch (e: InterruptedException) { /* čeká dál */ } }; hrat() }
        val a = otevri()
        cekej("ptá se na první") { ptali.size == 1 }
        // Přes 300 ms na druhé stanici: její dotaz už čeká, až první skončí.
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        SystemClock.sleep(200)
        // Zpátky na první a původní dotaz skončí dřív, než uplyne jejích 300 ms.
        i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
        SystemClock.sleep(50)
        pustit.countDown()
        cekej("první stanice hraje: ${text(a)}") { text(a).contains("ČT sport  (1 ze 5)") && hraje(a) }
        SystemClock.sleep(1_500)
        assertEquals("původní dotaz a jeden nový, na druhou stanici se nikdo neptal", listOf("CH_4", "CH_4"), ptali.toList())
        assertEquals("vznikl jediný přehrávač", 1, na { a.vzniklo }); assertEquals(0, na { a.uvolneno }); assertTrue(hraje(a))
        klavesa(KeyEvent.KEYCODE_BACK)
        cekej("po Zpět je zavřeno") { a.isDestroyed }
        assertEquals("a ten jediný se uvolnil", 1, na { a.uvolneno }); assertEquals(1, na { a.vzniklo })
    }

    /** Druhé kolo kontroly: plátno se přepne a hned nato přijde šipka. Co se naměřilo při 60 Hz, nesmí dostat nálepku 50 Hz. */
    @Test fun prepnutiStaniceHnedPoZmeneRezimuNechaStaryVysledek() {
        ZkouskaTv.rezimyPro = { rezim(if (hz == 50f) 2 else 1, hz) to listOf(rezim(1, 60f), rezim(2, 50f)) }
        val a = otevri()
        fun prvni() = text(a).lines().firstOrNull { it.startsWith("ČT sport:") } ?: ""
        cekej("výsledek při 60 Hz: ${text(a)}") { prvni().contains("hraje 320×240") && prvni().contains("plátno 60 Hz") }
        val pred = prvni()
        // Jediný krok na hlavním vlákně: mezi změnou režimu a šipkou se nic nepřekreslí.
        na { hz = 50f; a.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)) }
        assertEquals("výsledek první stanice zůstal, jak byl změřen", pred, prvni())
        cekej("druhá stanice měří už při 50 Hz: ${text(a)}") { text(a).lines().any { it.startsWith("ČT2:") && it.contains("plátno 50 Hz") } }
        assertEquals(pred, prvni())
    }

    /** Nález 4: dotazy na ČT se nehromadí a po odchodu žádný nezůstane viset. */
    @Test fun dotazySeNehromadiAPoOdchoduSkonci() {
        val pustit = CountDownLatch(1)
        val naraz = AtomicInteger()
        val nejvic = AtomicInteger()
        Tv.zdroj = { s ->
            ptali += s.id
            val n = naraz.incrementAndGet()
            synchronized(nejvic) { if (n > nejvic.get()) nejvic.set(n) }
            try { pustit.await(60, TimeUnit.SECONDS) } finally { naraz.decrementAndGet() }
            hrat()
        }
        val pred = Tv.aktivnich.get()
        val a = otevri()
        cekej("první dotaz běží") { ptali.size == 1 }
        repeat(6) { klavesa(KeyEvent.KEYCODE_DPAD_RIGHT) }
        cekej("ptá se na poslední volbu") { ptali.size >= 2 && naraz.get() == 1 }
        assertEquals("vedle sebe běžel nejvýš jeden dotaz", 1, nejvic.get()); assertEquals(pred + 1, Tv.aktivnich.get())
        assertEquals("poslední volba po šesti přepnutích, zkoušek je pět", 1, na { a.kolikata })
        klavesa(KeyEvent.KEYCODE_BACK)
        // Zdroj nikdo nepustil. Dotaz skončil jen proto, že ho odchod zrušil.
        cekej("po Zpět žádný dotaz neběží") { Tv.aktivnich.get() == pred && naraz.get() == 0 }
        cekej("zavřeno") { a.isDestroyed }
        SystemClock.sleep(600)
        assertEquals("a žádný nový nevznikl", pred, Tv.aktivnich.get()); assertNull(na { a.p })
    }

    @Test fun chranenyPrenosNepusti() {
        Tv.zdroj = { Tv.Vysilani("https://vysilani.priklad.test/tajne?drmOnly=true", chranene = true) }
        val a = otevri()
        cekej("řekne, že je chráněný: ${text(a)}") { text(a).contains("ČT tenhle přenos pouští jen chráněně") }
        val t = text(a)
        assertNull(na { a.p }); assertTrue(t, t.contains("Přenos:  chráněný (Widevine)")); assertTrue(t, t.contains("ČT sport:  nejde"))
        assertFalse("obyčejný pokus o licenci nežádá: $t", t.contains("Licence:"))
        assertFalse(t, t.contains("priklad") || t.contains("tajne"))
    }

    /**
     * Chráněná cesta má vlastní dotaz na ČT a vlastní řádky ve výpisu. Emulátor chráněné vysílání nemá, hraje tu obyčejné
     * video: zkouška říká jen to, že se cesty nepletou. Jestli projektor dostane licenci, ukáže až projektor.
     */
    @Test fun chranenyPokusSePtaZvlastAMaVlastniRadky() {
        val chranene = Collections.synchronizedList(ArrayList<String>())
        Tv.zdrojChraneny = { s -> chranene += s.id; if (s.id == "CH_2") throw Tv.NejdeException("ČT tenhle přenos na tomhle připojení nepouští") else Tv.Vysilani(Uri.fromFile(klip).toString(), chranene = true, hls = false) }
        val a = otevri()
        cekej("obyčejně hraje") { hraje(a) }
        assertFalse("obyčejný pokus řádek o licenci nemá: ${text(a)}", text(a).contains("Licence:"))
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("druhá zkouška hraje: ${text(a)}") { text(a).contains("ČT2  (2 ze 5)") && hraje(a) }
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("třetí zkouška je ČT sport chráněně: ${text(a)}") { text(a).contains("ČT sport chráněně  (3 ze 5)") && hraje(a) }
        assertEquals(listOf("CH_4"), chranene.toList()); assertEquals("obyčejný zdroj se na chráněný pokus neptal", listOf("CH_4", "CH_2"), ptali.toList())
        cekej("výpis: ${text(a)}") { text(a).let { it.contains("Přenos:  chráněný (Widevine)") && it.contains("Licence:  zatím žádná, zkouší se bez hlaviček webu, plná kvalita") } }
        cekej("výsledek: ${text(a)}") { text(a).contains("ČT sport chráněně:  hraje 320×240") }
        assertTrue(text(a), text(a).lines().first { it.startsWith("ČT sport chráněně:") }.contains("licence 0× (bez hlaviček webu, plná kvalita)"))
        assertEquals("hraje jen jeden", 1, na { a.vzniklo - a.uvolneno })
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("čtvrtá nejde a řekne proč: ${text(a)}") { text(a).contains("ČT2 chráněně  (4 ze 5)") && text(a).contains("Nejde: ČT tenhle přenos na tomhle připojení nepouští") }
        val t = text(a)
        assertNull(na { a.p }); assertTrue(t, t.contains("ČT2 chráněně:  nejde")); assertTrue("dřívější výsledky zůstaly: $t", t.contains("ČT sport chráněně:  hraje"))
        assertFalse("adresa ani server licencí na plátně nejsou: $t", t.contains("file:") || t.contains("http") || t.contains("o2tv") || t.contains("access_token"))
        // Pátá zkouška je Prima sport. Ptá se obyčejnou cestou, licenci nechce a adresu neukazuje.
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("Prima sport hraje: ${text(a)}") { text(a).contains("Prima sport  (5 ze 5)") && hraje(a) }
        assertEquals("PRIMA_SPORT", ptali.last()); assertEquals(listOf("CH_4", "CH_2"), chranene.toList())
        cekej("výsledek: ${text(a)}") { text(a).contains("Prima sport:  hraje 320×240") }
        text(a).let { p -> assertTrue(p, p.contains("Přenos:  nechráněný")); assertFalse(p, p.contains("Licence:") || p.contains("http") || p.contains("cra.cz") || p.contains("hbb")) }
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("za poslední je zase první: ${text(a)}") { text(a).contains("ČT sport  (1 ze 5)") && hraje(a) }
    }

    /** Jeden nepřetržitý proud MPEG-TS po HTTP, bez udané délky a po částech. Tak vysílá Prima sport pro chytré televize. */
    private class ProudTs(private val data: ByteArray, private val vterin: Int) {
        private val server = java.net.ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1"))
        val adresa get() = "http://127.0.0.1:${server.localPort}/proud"
        val spojeni = AtomicInteger()
        init {
            Thread {
                while (!server.isClosed) try { val s = server.accept(); Thread { obsluz(s) }.apply { isDaemon = true }.start() } catch (e: java.io.IOException) { break }
            }.apply { isDaemon = true }.start()
        }
        private fun obsluz(s: java.net.Socket) = try {
            s.use {
                val vstup = it.getInputStream().bufferedReader()
                while (true) { val radek = vstup.readLine() ?: break; if (radek.isEmpty()) break }
                spojeni.incrementAndGet()
                val ven = it.getOutputStream()
                // Žádná délka a žádné dělení na úseky s délkou: tělo prostě teče, dokud spojení žije.
                ven.write("HTTP/1.1 200 OK\r\nContent-Type: video/mpeg\r\nConnection: close\r\n\r\n".toByteArray()); ven.flush()
                val zaVterinu = data.size / vterin
                var kde = 0
                while (kde < data.size && !server.isClosed) {
                    val kus = minOf(188 * 20, data.size - kde)
                    ven.write(data, kde, kus); ven.flush(); kde += kus
                    // První tři vteřiny hned, ať je co hrát. Zbytek tempem vysílání.
                    if (kde > zaVterinu * 3) Thread.sleep(kus * 1000L / zaVterinu)
                }
                // Vzorek došel, spojení zůstává: živé vysílání taky nekončí.
                val konec = SystemClock.uptimeMillis() + 30_000
                while (!server.isClosed && SystemClock.uptimeMillis() < konec) Thread.sleep(200)
            }
        } catch (e: Exception) { /* přehrávač se odpojil */ }
        fun zavri() = server.close()
    }

    /**
     * Nález GPT k #37: místní MP4 neříká nic o nepřetržitém MPEG-TS po HTTP. Tady hraje vlastní vzorek (zkušební obrazec
     * a tón, 15 vteřin, H.264 a AAC v TS, vyrobený před zkouškami) z tohohle zařízení. Hlídá se, že přibývají snímky, že dekodér zvuku
     * předává zvuk výstupu a že jde přepnout pryč a zpátky.
     */
    @Test fun nepretrzityProudTsPoHttp() {
        // Vzorek v gitu není, před zkouškami ho vyrábí aplikace/vzorek-ts.sh. Bez něj zkouška spadne, nepřeskočí se.
        val vzorek = try { i.context.assets.open("vzorek.ts").use { it.readBytes() } }
            catch (e: java.io.FileNotFoundException) { throw AssertionError("Chybí zkušební vzorek vysílání. Před zkouškami spusť: sh aplikace/vzorek-ts.sh") }
        assertTrue("vzorek je MPEG-TS", vzorek.size > 50_000 && vzorek.size % 188 == 0 && vzorek[0] == 0x47.toByte())
        val proud = ProudTs(vzorek, 15)
        fun snimku(a: ZkouskaTv) = na { a.p?.videoDecoderCounters?.let { it.ensureUpdated(); it.renderedOutputBufferCount } ?: 0 }
        fun zvuku(a: ZkouskaTv) = na { a.p?.audioDecoderCounters?.let { it.ensureUpdated(); it.renderedOutputBufferCount } ?: 0 }
        fun pribyva(a: ZkouskaTv, co: String) {
            val obraz = snimku(a); val zvuk = zvuku(a)
            cekej("$co: přibývají snímky (${snimku(a)}) i zvuk (${zvuku(a)})") { snimku(a) > obraz + 10 && zvuku(a) > zvuk + 5 }
        }
        try {
            Tv.zdroj = { s -> ptali += s.id; if (s.id == "PRIMA_SPORT") Tv.Vysilani(proud.adresa, chranene = false, hls = false) else hrat() }
            val a = otevri()
            klavesa(KeyEvent.KEYCODE_DPAD_LEFT)
            assertTrue("na ČT se kvůli Primě neptá: ${text(a)}", text(a).let { !it.contains("Ptám se ČT") })
            cekej("hraje z proudu: ${text(a)}") { text(a).contains("Prima sport  (5 ze 5)") && hraje(a) && text(a).contains("Obraz:  320×240") }
            pribyva(a, "poprvé")
            cekej("zvuk: ${text(a)}") { text(a).contains("Zvuk:  AAC, 2 kanály, dekodér běží") }
            cekej("výsledek: ${text(a)}") { text(a).lines().any { it.startsWith("Prima sport:  hraje 320×240") && it.contains("zvuková stopa ano, dekodér zvuku běží") } }
            assertEquals("jedno spojení, žádné opakované načítání", 1, proud.spojeni.get())
            // Pryč a zpátky: staré spojení se pustí a otevře se nové.
            klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
            cekej("ČT sport hraje: ${text(a)}") { text(a).contains("ČT sport  (1 ze 5)") && hraje(a) }
            assertTrue("výsledek Primy zůstal: ${text(a)}", text(a).contains("Prima sport:  hraje 320×240"))
            klavesa(KeyEvent.KEYCODE_DPAD_LEFT)
            cekej("zpátky hraje z proudu: ${text(a)}") { text(a).contains("Prima sport  (5 ze 5)") && hraje(a) }
            pribyva(a, "podruhé")
            assertEquals(2, proud.spojeni.get()); assertEquals("hraje jen jeden", 1, na { a.vzniklo - a.uvolneno })
            assertFalse("adresa na plátně není: ${text(a)}", text(a).contains("127.0.0.1") || text(a).contains("http"))
            klavesa(KeyEvent.KEYCODE_BACK)
            cekej("po Zpět je zavřeno") { a.isDestroyed }
            assertNull(na { a.p })
        } finally { proud.zavri() }
    }

    /** Prima sport má adresu pevnou a na nic se neptá. Když zmizí, řekne se proč a adresa na plátně ani v záznamu není. */
    @Test fun primaSportMaPevnouAdresuAChybuBezNi() {
        Tv.zdroj = null
        val v = Tv.vysilani(c, Tv.PRIMA_SPORT)
        assertTrue(v.adresa.startsWith("http://") && v.adresa.contains("prima_sport")); assertFalse(v.chranene); assertFalse(v.hls); assertFalse(v.dash); assertNull(v.zalozni)
        assertEquals("ve Zkoušce TV je jednou, mezi stanice ČT nepatří", 1, ZkouskaTv.POKUSY.count { it.stanice.id == "PRIMA_SPORT" }); assertTrue(Tv.VSECHNY.none { it.id == "PRIMA_SPORT" })
        val neni = Uri.fromFile(File(c.cacheDir, "tohle-neexistuje.ts")).toString()
        Tv.zdroj = { s -> ptali += s.id; Tv.Vysilani(neni, chranene = false, hls = false) }
        val a = otevri()
        klavesa(KeyEvent.KEYCODE_DPAD_LEFT)
        cekej("nejde a řekne proč: ${text(a)}") { text(a).contains("Prima sport  (5 ze 5)") && text(a).contains("Prima sport:  nejde, přehrávač hlásí") }
        val t = text(a)
        assertNull(na { a.p }); assertFalse("adresa na plátně není: $t", t.contains("file:") || t.contains("neexistuje") || t.contains("http"))
        assertFalse("obyčejný pokus se neopakuje jinou cestou: $t", t.contains("Nevyšlo:"))
    }

    /** Chráněné vysílání, které nejde načíst: zkusí se druhá adresa, a když nejde ani ta, zůstane napsané, co všechno nevyšlo. */
    @Test fun chranenyPokusZkusiDruhouAdresu() {
        val neni = Uri.fromFile(File(c.cacheDir, "tohle-neexistuje.mp4")).toString()
        Tv.zdrojChraneny = { s -> if (s.id == "CH_4") Tv.Vysilani(neni, chranene = true, hls = false, zalozni = Uri.fromFile(klip).toString()) else Tv.Vysilani(neni, chranene = true, hls = false, zalozni = neni + "2") }
        val a = otevri()
        // Doleva od první: Prima sport, ČT2 chráněně, ČT sport chráněně. Přes každou se jen projde.
        Tv.zdroj = { s -> ptali += s.id; hrat() }
        for (n in 1..3) i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
        cekej("z druhé adresy hraje: ${text(a)}") { text(a).contains("ČT sport chráněně  (3 ze 5)") && hraje(a) }
        cekej("a je napsané, co nevyšlo: ${text(a)}") { text(a).let { it.contains("Nevyšlo:  bez hlaviček webu, plná kvalita: ") && it.contains("zkouší se bez hlaviček webu, plná kvalita, druhá adresa") } }
        assertEquals("první přehrávač se uvolnil", 1, na { a.vzniklo - a.uvolneno })
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("nejde žádná: ${text(a)}") { text(a).contains("ČT2 chráněně:  nejde") && text(a).contains("(předtím bez hlaviček webu, plná kvalita: ") }
        val t = text(a)
        assertNull(na { a.p }); assertEquals(na { a.vzniklo }, na { a.uvolneno })
        assertFalse("adresa na plátně není: $t", t.contains("file:") || t.contains("neexistuje"))
    }

    @Test fun chybuNapiseBezAdresy() {
        Tv.zdroj = { s -> if (s.id == "CH_4") throw UnknownHostException("tajne.priklad.test") else throw SSLHandshakeException("tajne.priklad.test: Trust anchor not found") }
        val a = otevri()
        cekej("bez internetu: ${text(a)}") { text(a).contains("Nejde: projektor je bez internetu nebo server neodpovídá") }
        klavesa(KeyEvent.KEYCODE_DPAD_RIGHT)
        cekej("certifikát: ${text(a)}") { text(a).contains("Nejde: projektor nevěří certifikátu serveru") }
        val t = text(a)
        assertNull(na { a.p }); assertFalse("žádná adresa na obrazovce: $t", t.contains("tajne") || t.contains("priklad"))
        assertTrue("obě stanice mají výsledek: $t", t.contains("ČT sport:  nejde") && t.contains("ČT2:  nejde"))
    }

    /**
     * Nález 2: vadný seznam vysílání. Media3 do výjimky přidává celý řádek seznamu a ten by se s adresou dostal do záznamu Androidu.
     * Značka v adrese se proto nesmí objevit na obrazovce ani v záznamu.
     */
    @Test fun adresaZVadnehoSeznamuNeniVZaznamu() {
        val znacka = "ZNACKA${SystemClock.elapsedRealtimeNanos()}"
        val seznam = File(c.cacheDir, "vadny.m3u8").apply { writeText("#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"zvuk\",URI=\"https://vysilani.priklad.test/zvuk.m3u8?token=$znacka\"\n" +
            "#EXT-X-STREAM-INF:BANDWIDTH=800000,AUDIO=\"zvuk\"\nhttps://vysilani.priklad.test/obraz.m3u8?token=$znacka\n") }
        Tv.zdroj = { Tv.Vysilani(Uri.fromFile(seznam).toString(), chranene = false) }
        val a = otevri()
        cekej("přehrávač seznam odmítne: ${text(a)}") { text(a).contains("Nejde: ") }
        SystemClock.sleep(500)
        val t = text(a)
        assertFalse("značka není na obrazovce: $t", t.contains(znacka) || t.contains("priklad"))
        val z = zaznam()
        assertTrue("záznam jde číst a chyba v něm je, jen bez textu", z.contains("přehrávač vysílání: "))
        assertFalse("značka není v záznamu Androidu", z.contains(znacka))
    }

    /** Stejná cesta jako u televize: seznam vysílání a úsek, jen z disku a bez obrazu. Ověřuje, že aplikace HLS vůbec umí. */
    @Test fun prehrajeMistniHls() {
        val seznam = Klip.vyrobHls(File(c.cacheDir, "hls"), 8)
        Tv.zdroj = { Tv.Vysilani(Uri.fromFile(seznam).toString(), chranene = false) }
        val a = otevri()
        cekej("HLS hraje: ${text(a)}") { hraje(a) && text(a).contains("Zvuk:  AAC, 1 kanál") }
        val t = text(a)
        assertTrue(t, t.contains("Stav:  Hraje")); assertTrue(t, t.contains("Obraz:  zatím žádný"))
        assertFalse("bez obrazu se úspěch nepíše: $t", t.contains("ČT sport:  hraje"))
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
