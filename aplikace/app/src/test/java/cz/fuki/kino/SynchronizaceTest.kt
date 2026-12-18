package cz.fuki.kino

import com.sun.net.httpserver.HttpServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.security.MessageDigest

/** Náhradní GitHub na tomto počítači. Žádná zkouška tady nejde na internet. */
class SynchronizaceTest {
    @get:Rule val docasna = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var api: String
    private val obsah = mutableMapOf<String, ByteArray>()
    private var soubory: JSONArray? = JSONArray()
    private var nastaveni: String? = "{}"
    private val rozsahy = mutableListOf<String?>()
    private var utni = -1
    private var dotazuApi = 0
    private var limitZa: Long? = null
    private val slozka get() = File(docasna.root, "videa")

    @Before fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        api = "http://127.0.0.1:${server.address.port}"
        server.createContext("/") { v ->
            val cesta = v.requestURI.path
            if (cesta.startsWith("/repos/")) dotazuApi++
            fun posli(kod: Int, b: ByteArray) { v.sendResponseHeaders(kod, if (b.isEmpty()) -1 else b.size.toLong()); v.responseBody.use { it.write(b) } }
            when {
                limitZa != null -> {
                    v.responseHeaders.add("X-RateLimit-Remaining", "0")
                    v.responseHeaders.add("X-RateLimit-Reset", "${System.currentTimeMillis() / 1000 + limitZa!!}")
                    posli(403, "{}".toByteArray())
                }
                cesta.endsWith("/releases/tags/videa") -> if (soubory == null) posli(404, "{}".toByteArray()) else posli(200, JSONObject().put("id", 7).put("assets", strana(1)).toString().toByteArray())
                cesta.endsWith("/releases/7/assets") -> posli(200, strana(v.requestURI.query.substringAfter("&page=").toInt()).toString().toByteArray())
                cesta.endsWith("/main/nastaveni.json") -> nastaveni?.let { posli(200, it.toByteArray()) } ?: posli(404, "{}".toByteArray())
                cesta.startsWith("/v/") -> {
                    val b = obsah.getValue(cesta.removePrefix("/v/"))
                    val r = v.requestHeaders.getFirst("Range"); rozsahy += r
                    val od = r?.let { Regex("bytes=(\\d+)-").find(it)!!.groupValues[1].toInt() } ?: 0
                    if (utni >= 0) { v.sendResponseHeaders(200, b.size.toLong()); v.responseBody.write(b, 0, utni); v.responseBody.flush(); v.close() }
                    else posli(if (od > 0) 206 else 200, b.copyOfRange(od, b.size))
                }
                else -> posli(500, ByteArray(0))
            }
        }
        server.start()
    }

    @After fun konec() = server.stop(0)

    private fun strana(n: Int) = JSONArray().also { p ->
        for (i in (n - 1) * 100 until minOf(n * 100, soubory!!.length())) p.put(soubory!!.get(i))
    }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun video(jmeno: String, data: String, stav: String = "uploaded", otisk: String = sha(data.toByteArray())): JSONObject {
        obsah["$jmeno-$otisk"] = data.toByteArray()
        return JSONObject().put("id", jmeno.hashCode()).put("name", jmeno).put("state", stav).put("size", data.length)
            .put("digest", "sha256:$otisk").put("browser_download_url", "$api/v/$jmeno-$otisk")
    }

    private fun vydani(vararg v: JSONObject) { soubory = JSONArray(v.toList()) }
    private fun sync(volno: Long = Long.MAX_VALUE) = Synchronizace(slozka, Sit(KORENY), Zdroj(api), { volno })
    private fun syncNaDisku(kapacita: Long) = Synchronizace(slozka, Sit(KORENY), Zdroj(api),
        { 300_000_000L + kapacita - (slozka.listFiles()?.sumOf { it.length() } ?: 0L) })
    private fun hraje() = Seznam(slozka).hraje().map { it.name.substringBefore('.') + "=" + it.readText() }

    @Test fun stahneVymeniAUklidi() {
        vydani(video("Storm.mp4", "prvni"))
        assertTrue(sync().spust().zmena)
        assertEquals(listOf("Storm=prvni"), hraje())
        val prvni = Seznam(slozka).hraje().single().name
        assertFalse("bez změny se nic neděje", sync().spust().zmena)
        assertEquals(1, rozsahy.size)

        vydani(video("Storm.mp4", "druhe"))
        assertTrue(sync().spust().zmena)
        assertEquals(listOf("Storm=druhe"), hraje())
        assertNotEquals("nový obsah má nové jméno", prvni, Seznam(slozka).hraje().single().name)
        assertFalse("Projectivy ji nikdy nedostala, nemá proč zůstávat", File(slozka, prvni).exists())
    }

    /** Fuki 18. 12.: video jde v projektoru smazat a kontrola ho znovu nestáhne, dokud ho nevrátí. */
    @Test fun smazaneVideoSeZnovuNestahne() {
        vydani(video("A.mp4", "acko"), video("B-1080p.mp4", "becko"))
        fun bez(vararg n: String) = Synchronizace(slozka, Sit(KORENY), Zdroj(api), vynechat = { n.toSet() })
        assertTrue(sync().spust().zmena); assertEquals(listOf("A=acko", "B-1080p=becko"), hraje())
        val b = Seznam(slozka).hraje().last()
        assertTrue("smazat jde podle názvu bez -1080p", Synchronizace.smaz(slozka, "B"))
        assertEquals(listOf("A=acko"), hraje()); assertFalse("soubor je pryč", b.exists())
        assertFalse("podruhé už není co mazat", Synchronizace.smaz(slozka, "B"))
        val stazeno = rozsahy.size
        bez("B").spust().let { assertFalse(it.zmena); assertEquals("Vše aktuální", it.zprava) }
        assertEquals(listOf("A=acko"), hraje()); assertEquals("nic se nestahovalo", stazeno, rozsahy.size)
        // Smazané video, které v projektoru ještě hraje (zápis o smazání přišel dřív než úklid), kontrola vyřadí sama.
        assertTrue(sync().spust().zmena); assertEquals(listOf("A=acko", "B-1080p=becko"), hraje())
        assertTrue(bez("B").spust().zmena); assertEquals(listOf("A=acko"), hraje())
        // Když Fuki smaže všechno, zůstane prázdný seznam a není to chyba.
        bez("A", "B").spust().let { assertTrue(it.zmena); assertTrue(it.zprava, "smazaná" in it.zprava) }
        assertEquals(emptyList<String>(), hraje()); assertEquals("ani soubor nezbyl", emptyList<String>(), Seznam(slozka).videa())
        assertFalse(bez("A", "B").spust().zmena)
        // Po vrácení se stáhnou znovu.
        assertTrue(sync().spust().zmena); assertEquals(listOf("A=acko", "B-1080p=becko"), hraje())
    }

    /**
     * Kontrola GPT u #42: kontrola, která čekala na zámek, zatímco Fuki video mazal, si nesla starý seznam smazaných
     * a video stáhla znovu. Seznam se teď čte až pod zámkem a zápis o smazání se dělá pod stejným zámkem jako mazání.
     */
    @Test fun cekajiciKontrolaSmazaneVideoNevrati() {
        vydani(video("A.mp4", "acko"))
        var smazana = emptySet<String>()
        // Připravená dřív, než Fuki cokoli smazal.
        val pripravena = Synchronizace(slozka, Sit(KORENY), Zdroj(api), vynechat = { smazana })
        assertTrue(sync().spust().zmena); assertEquals(listOf("A=acko"), hraje())
        val stazeno = rozsahy.size
        // Kontrola se spustí, zatímco mazání drží zámek, a čeká na něj. Zápis o smazání přijde až potom.
        val kontrola = java.util.concurrent.FutureTask { pripravena.spust() }
        assertTrue(Synchronizace.smaz(slozka, "A") { Thread(kontrola).start(); Thread.sleep(400); assertFalse("kontrola čeká na zámek", kontrola.isDone); smazana = smazana + "A" })
        assertFalse(kontrola.get(20, java.util.concurrent.TimeUnit.SECONDS).zmena)
        assertEquals("smazané video se nevrátilo", emptyList<String>(), hraje()); assertEquals("a nestahovalo se podruhé", stazeno, rozsahy.size)
        assertEquals(emptyList<String>(), Seznam(slozka).videa())
        // Dvě mazání za sebou se nepřepíšou: zápis je pod zámkem a čte, co tam už je.
        vydani(video("A.mp4", "acko"), video("B.mp4", "becko"), video("C.mp4", "cecko"))
        smazana = emptySet()
        sync().spust()
        Synchronizace.smaz(slozka, "A") { smazana = smazana + "A" }; Synchronizace.smaz(slozka, "C") { smazana = smazana + "C" }
        assertEquals(setOf("A", "C"), smazana); assertEquals(listOf("B=becko"), hraje())
        assertFalse(pripravena.spust().zmena); assertEquals(listOf("B=becko"), hraje())
        // Vrácení pod stejným zámkem: další kontrola je stáhne.
        Synchronizace.podZamkem { smazana = emptySet() }
        assertTrue(pripravena.spust().zmena); assertEquals(listOf("A=acko", "B=becko", "C=cecko"), hraje().sorted())
    }

    @Test fun nastaveniAVarianty() {
        vydani(video("A-1080p.mp4", "male"), video("A.mp4", "velke"), video("B-1080p.mp4", "jenmale"), video("C.mp4", "ce"), video("čau.mp4", "x"))
        nastaveni = """{"jen":null,"vypnute":["C"]}"""
        sync().spust()
        assertEquals(listOf("A=velke", "B-1080p=jenmale"), hraje())
        nastaveni = """{"jen":"C","vypnute":["C"]}"""
        sync().spust()
        assertEquals(listOf("C=ce"), hraje())
        nastaveni = "{}"
        sync().spust()
        assertEquals(listOf("A=velke", "B-1080p=jenmale", "C=ce"), hraje())
    }

    @Test fun neplatneNastaveniNezapneVypnutaVidea() {
        vydani(video("A.mp4", "aaa"), video("B.mp4", "bbb"))
        nastaveni = """{"vypnute":["B"]}"""
        sync().spust()
        assertEquals(listOf("A=aaa"), hraje())
        for (spatne in listOf("""{"vypnute":null}""", """{"vypnute":"B"}""", """{"vypnute":[1]}""", """{"vypnute":[" "]}""",
            """{"vypnute":[null]}""", """{"jen":" "}""", """{"jen":5}""", "[]", null)) {
            nastaveni = spatne
            assertThrows("$spatne", Exception::class.java) { sync().spust() }
            assertEquals("$spatne", listOf("A=aaa"), hraje())
        }
    }

    @Test fun bezPlatnehoOtiskuSeVideoNepouzije() {
        vydani(video("Storm.mp4", "dobre"))
        sync().spust()
        for (otisk in listOf(null, "", "sha256:abc", "md5:" + "0".repeat(64))) {
            vydani(video("Storm.mp4", "jine!").put("digest", otisk ?: JSONObject.NULL))
            assertThrows("otisk $otisk", Exception::class.java) { sync().spust() }
            assertEquals("otisk $otisk", listOf("Storm=dobre"), hraje())
        }
        assertEquals("nic se ani nestahovalo", 1, rozsahy.size)
        // Vadná menší varianta nevadí, když hraje velká.
        vydani(video("Storm.mp4", "nove"), video("Storm-1080p.mp4", "male").put("digest", JSONObject.NULL))
        assertTrue(sync().spust().zmena)
        assertEquals(listOf("Storm=nove"), hraje())
    }

    @Test fun nedokoncenaVariantaNezastaviOstatni() {
        vydani(video("A.mp4", "aaa"))
        sync().spust()
        vydani(video("A.mp4", "aaa"), video("A-1080p.mp4", "a", stav = "starter"), video("B.mp4", "bbb"))
        assertTrue(sync().spust().zmena)
        assertEquals(listOf("A=aaa", "B=bbb"), hraje())
        // Opačně: nahrazuje se právě ta varianta, která hraje. Na menší se nepřepíná, čeká se.
        vydani(video("A.mp4", "nove", stav = "starter"), video("A-1080p.mp4", "a"), video("B.mp4", "bbb"))
        assertThrows(IllegalStateException::class.java) { sync().spust() }
        assertEquals(listOf("A=aaa", "B=bbb"), hraje())
    }

    @Test fun hrajeMensiAVelkaSeTeprveNahrava() {
        vydani(video("A-1080p.mp4", "male"))
        sync().spust()
        vydani(video("A-1080p.mp4", "male"), video("A.mp4", "velke", stav = "starter"), video("B.mp4", "bbb"))
        assertTrue(sync().spust().zmena)
        assertEquals(2, hraje().size)
        vydani(video("A-1080p.mp4", "jine", stav = "starter"), video("B.mp4", "bbb"))
        assertThrows(IllegalStateException::class.java) { sync().spust() }
    }

    @Test fun opusteneStahovaniNezablokujeMisto() {
        vydani(video("Hraje.mp4", "h"))
        syncNaDisku(150_000).spust()
        vydani(video("A.mp4", "a".repeat(110_000)))
        utni = 100_000
        assertThrows(IOException::class.java) { syncNaDisku(150_000).spust() }
        assertTrue(slozka.listFiles()!!.single { it.name.endsWith(".part") }.length() > 40_000)
        utni = -1
        vydani(video("B.mp4", "b".repeat(120_000)))
        assertTrue(syncNaDisku(150_000).spust().zmena)
        assertEquals(1, hraje().size)
    }

    /** Projectivy si vezme seznam. Vrací totéž, co služba. */
    private fun projectivy() = Seznam(slozka).predej()
    private fun vymen(obsah: String, kapacita: Long = 10_000_000) { vydani(video("V.mp4", obsah)); assertTrue(syncNaDisku(kapacita).spust().zmena) }
    private fun posunHodiny(oMs: Long) = slozka.listFiles()!!.forEach { assertTrue(it.setLastModified(System.currentTimeMillis() + oMs)) }

    @Test fun rychleVymenyNesmazouCoProjectivyDrzi() {
        vymen("A")
        val a = projectivy().single()
        vymen("B"); vymen("C"); vymen("D")
        assertEquals("Projectivy má pořád seznam s A", "A", a.readText())
        assertEquals("B a C nikdo nedostal", 2, slozka.listFiles()!!.count { it.name.endsWith(".mp4") })

        val d = projectivy().single()
        assertEquals("D", d.readText())
        sync().spust()
        assertTrue("A může na plátně ještě dohrávat", a.isFile)
        vymen("E")
        val e = projectivy().single()
        sync().spust()
        assertTrue("ani další rychlá výměna A nesmaže", a.isFile && d.isFile)

        assertEquals(listOf(e), projectivy())
        sync().spust()
        assertEquals("po dalším dotazu je uklizeno", listOf(e.name), slozka.listFiles()!!.map { it.name }.filter { it.endsWith(".mp4") })
    }

    @Test fun hodinyProjektoruNerozhoduji() {
        vymen("a".repeat(50_000))
        val a = projectivy().single()
        vymen("b".repeat(50_000))
        for (posun in listOf(0L, 2 * 3_600_000L, -2 * 3_600_000L, -System.currentTimeMillis() + 1000)) {
            posunHodiny(posun)
            vydani(video("V.mp4", "c".repeat(100_000)))
            val e = assertThrows("posun $posun", IOException::class.java) { syncNaDisku(180_000).spust() }
            assertTrue(e.message!!, e.message!!.startsWith("Málo místa"))
            assertTrue("posun $posun", a.isFile)
        }
        // Jakmile si Projectivy převezme B a zeptá se znovu, A uvolní místo. Trvale to nezablokuje nic.
        projectivy(); projectivy()
        assertTrue(syncNaDisku(180_000).spust().zmena)
        assertFalse(a.exists())
        assertEquals(1, hraje().size)
    }

    /** Nález z kontroly PR #9: video podle karty se předávalo mimo evidenci. */
    @Test fun videoKeKarteSeNesmazeDokudHoMuzeHratProjectivy() {
        fun verze(x: String) { vydani(video("Bezne.mp4", "b$x"), video("Plex.mp4", "p$x"), video("Xbox.mp4", "x$x")); assertTrue(sync().spust().zmena) }
        fun jmeno(v: String) = Seznam(slozka).hraje().single { it.name.startsWith(v) }.name
        fun karta(v: String) = Seznam(slozka).predejKarte(jmeno(v))!!
        verze("1")
        val plex1 = karta("Plex")
        projectivy(); projectivy()
        // Seznam mezitím dvakrát převzala, ale na plátně pořád hraje video karty.
        verze("2"); projectivy(); projectivy(); sync().spust()
        verze("3"); projectivy(); projectivy(); sync().spust()
        assertEquals("p1", plex1.readText())

        // Nová verze předaná kartě dřív, než si Projectivy řekla o seznam.
        verze("4")
        val xbox4 = karta("Xbox")
        verze("5"); sync().spust()
        assertEquals("předaná karta", "x4", xbox4.readText())
        assertEquals("předchozí může ještě dohrávat", "p1", plex1.readText())

        val plex5 = karta("Plex")
        assertEquals("stejná karta nic neuvolní", plex5, karta("Plex"))
        sync().spust()
        assertTrue(plex5.isFile && xbox4.isFile)
        assertFalse("starší už nikdo nehraje", plex1.exists())
        val bezne = karta("Bezne"); val xbox5 = karta("Xbox")
        verze("6"); projectivy(); projectivy(); sync().spust()
        assertTrue(bezne.isFile && xbox5.isFile)
        assertFalse("nic nezůstane navždy", xbox4.exists() || plex5.exists())
    }

    @Test fun kartaSeNepredaKdyzSiNejsmeJisti() {
        vymen("A")
        val a = Seznam(slozka).hraje().single()
        assertNull("co nehraje, to se nepředá", Seznam(slozka).predejKarte("V.cizi.mp4"))
        poskod("vydano.json", "{")
        assertNull("evidence nejde přečíst", Seznam(slozka).predejKarte(a.name))
        // Obnova evidence nesmí zapomenout na video karty, které hraje.
        vymen("B")
        Seznam(slozka).predej(a.name); Seznam(slozka).predej(a.name)
        sync().spust()
        assertTrue(a.isFile)
    }

    @Test fun evidenceStarsiVerzePlatiDal() {
        vymen("A")
        val a = projectivy().single()
        poskod("vydano.json", """{"ted":["${a.name}"],"drive":[],"prevzato":true}""")
        vymen("B")
        assertTrue(a.isFile)
        assertNotNull(Seznam(slozka).predejKarte(Seznam(slozka).hraje().single().name))
        vymen("C")
        assertEquals("A drží seznam, B karta, C platí", 3, slozka.listFiles()!!.count { it.name.endsWith(".mp4") })
    }

    private fun poskod(soubor: String, obsah: String) = File(slozka, soubor).writeText(obsah)

    @Test fun poskozenaEvidencePredanychVideiNicNesmaze() {
        for (smeti in listOf("", "{", "{}", "[]", """{"ted":"A","drive":[],"prevzato":false}""", """{"ted":[],"drive":[1],"prevzato":false}""")) {
            slozka.deleteRecursively()
            vymen("A")
            val a = projectivy().single()
            vymen("B")
            poskod("vydano.json", smeti)
            assertFalse(sync().spust().zmena)
            assertEquals("evidence '$smeti'", "A", a.readText())
            assertEquals("evidence '$smeti'", listOf("V=B"), hraje())

            // Evidence se obnoví opatrně: dokud se Projectivy nezeptá znovu, chrání se všechno.
            assertEquals("B", projectivy().single().readText())
            sync().spust()
            assertTrue("evidence '$smeti'", a.isFile)
            projectivy()
            sync().spust()
            assertFalse("nic nezůstane navždy", a.exists())
        }
    }

    @Test fun poskozenySeznamHrajicichNicNesmaze() {
        vymen("A")
        val a = projectivy().single()
        vymen("B")
        val b = Seznam(slozka).hraje().single()
        poskod("stav.json", "{")
        vydani(video("V.mp4", "podvrh", otisk = "0".repeat(64)))
        assertThrows(IOException::class.java) { sync().spust() }
        assertTrue("nepředaná aktuální sada zůstala", b.isFile)
        assertEquals("Projectivy dostane dál to, co měla", listOf(a), projectivy())
        vydani(video("V.mp4", "nove", stav = "starter"), video("W.mp4", "www"))
        assertThrows("i teď se čeká na dokončení výměny", IllegalStateException::class.java) { sync().spust() }
        vymen("C")
        assertEquals(listOf("V=C"), hraje())
        assertEquals("C", projectivy().single().readText())
    }

    @Test fun priChybeHrajeDalTotez() {
        vydani(video("Storm.mp4", "dobre"))
        sync().spust()
        val zaskodnici = listOf<() -> Unit>(
            { vydani(video("Storm.mp4", "podvrh", otisk = "0".repeat(64))) },
            { vydani(video("Storm.mp4", "nove", stav = "starter")) },
            { vydani(video("Storm.mp4", "nove")); nastaveni = "neni json" },
            { vydani(video("Storm.mp4", "nove")); nastaveni = """{"jen":"Neni"}""" },
            { vydani(video("Storm.mp4", "nove")); nastaveni = """{"jen":5}""" },
            { vydani(video("Storm.mp4", "nove")); nastaveni = """{"vypnute":"Storm"}""" },
        )
        zaskodnici.forEachIndexed { i, pokaz ->
            nastaveni = "{}"; pokaz()
            assertThrows("případ $i", Exception::class.java) { sync().spust() }
            assertEquals("případ $i", listOf("Storm=dobre"), hraje())
        }
        nastaveni = "{}"
        vydani()
        assertFalse(sync().spust().zmena)
        soubory = null
        assertFalse(sync().spust().zmena)
        assertEquals(listOf("Storm=dobre"), hraje())
    }

    @Test fun druheVideoNestazeneNezmeniSeznam() {
        vydani(video("A.mp4", "aaa"))
        sync().spust()
        vydani(video("B.mp4", "bbb"), video("C.mp4", "ccc", otisk = "1".repeat(64)))
        assertThrows(IOException::class.java) { sync().spust() }
        assertEquals(listOf("A=aaa"), hraje())
    }

    @Test fun preruseneStahovaniNavaze() {
        val data = "x".repeat(300_000) + "konec"
        vydani(video("Dlouhe.mp4", data))
        utni = 200_000
        assertThrows(IOException::class.java) { sync().spust() }
        assertEquals(emptyList<String>(), hraje())
        val cast = slozka.listFiles()!!.single { it.name.endsWith(".part") }.length()
        assertTrue("něco zůstalo: $cast", cast > 0)
        utni = -1
        assertTrue(sync().spust().zmena)
        assertEquals("bytes=$cast-", rozsahy.last())
        assertEquals(listOf("Dlouhe=$data"), hraje())
    }

    @Test fun jednaKontrolaStojiJedenDotaz() {
        vydani(video("A.mp4", "aaa"), video("B.mp4", "bbb"))
        sync().spust()
        assertEquals(1, dotazuApi)
        // Přes sto souborů se čte po stránkách, nic se neztratí.
        vydani(*(0 until 130).map { video("V$it.mp4", "v$it") }.toTypedArray())
        sync().spust()
        assertEquals(130, hraje().size)
    }

    @Test fun limitGitHubuSeVysvetli() {
        vydani(video("A.mp4", "aaa"))
        sync().spust()
        limitZa = 23 * 60 + 30
        val e = assertThrows(LimitException::class.java) { sync().spust() }
        assertTrue(e.message!!, e.message!!.endsWith("uvolní se asi za 24 min"))
        assertEquals(listOf("A=aaa"), hraje())
    }

    @Test fun maloMista() {
        vydani(video("Storm.mp4", "data"))
        val e = assertThrows(IOException::class.java) { sync(volno = 1000).spust() }
        assertTrue(e.message!!, e.message!!.startsWith("Málo místa"))
        assertTrue(rozsahy.isEmpty())
    }

    @Test fun novaVerzeAplikace() {
        fun apk(n: String, otisk: String? = "a".repeat(64), stav: String = "uploaded") =
            JSONObject().put("name", n).put("state", stav).put("size", 5).put("browser_download_url", "u/$n").put("digest", otisk?.let { "sha256:$it" })
        val s = JSONArray(listOf(apk("fuki-kino-4.apk"), apk("fuki-kino-12.apk"), apk("fuki-kino-13.apk", null), apk("fuki-kino-14.apk", stav = "starter"), apk("jina-99.apk")))
        assertEquals(12, Aktualizace.najdi(s, 4)!!.cislo)
        assertNull(Aktualizace.najdi(s, 12))
        assertNull(Aktualizace.najdi(null, 1))
    }

    /** Jde na internet: stačí na GitHub jen certifikáty, které si aplikace nese? Android 6 svoje nemá. */
    @Test fun certifikatyStaciNaGitHub() {
        val sit = Sit(KORENY, iSystemove = false)
        for (u in listOf("https://api.github.com/zen", "https://raw.githubusercontent.com/jfnukal/fuki-cinema/main/cinema.json")) {
            try { sit.text(u, "*/*") } catch (e: javax.net.ssl.SSLException) { throw AssertionError("$u: ${e.message}") } catch (e: IOException) { println("$u: ${e.message}") }
        }
    }

    companion object { private val KORENY = File("src/main/res/raw/koreny.pem").readText() }
}
