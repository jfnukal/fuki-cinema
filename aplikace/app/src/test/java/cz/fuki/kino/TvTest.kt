package cz.fuki.kino

import org.junit.Assert.*
import org.junit.Test

/** Odpověď ČT na dotaz po živém vysílání. Adresy jsou vymyšlené, skutečná do zkoušek nepatří. */
class TvTest {
    private val adresa = "https://vysilani.priklad.test/get/?token=tajne&streamType=hls&quality=1080p&drmOnly=false&qualityCount=5"
    private fun odpoved(main: String, blok: Boolean = false) = """{"id":402,"streamUrls":{"main":"$main","timeshift":"$main","isBlocked":$blok,"audioTracks":[]},"title":"ČT sport"}"""
    private fun nejde(odpoved: String): String = try { Tv.rozbor(odpoved); fail("mělo to odmítnout: ${odpoved.take(40)}"); "" } catch (e: Tv.NejdeException) { e.message!! }

    @Test fun posledniStanicePodleOznaceni() {
        assertEquals(0, Tv.kolikata("CH_4")); assertEquals(1, Tv.kolikata("CH_2"))
        assertEquals("poprvé a po zmizení stanice se začíná první", 0, Tv.kolikata("")); assertEquals(0, Tv.kolikata("CH_99"))
        assertEquals("jméno, ke kterému je hotový obrázek lístku", Listek("tv", "", "Televize", "televize"), Tv.LISTEK)
    }

    @Test fun nechranenyPrenos() {
        val v = Tv.rozbor(odpoved(adresa))
        assertEquals(adresa, v.adresa); assertFalse(v.chranene); assertTrue(v.hls)
    }

    @Test fun chranenyPrenosPoznaPodleZnackyCt() {
        assertTrue(Tv.rozbor(odpoved(adresa.replace("drmOnly=false", "drmOnly=true"))).chranene)
        assertTrue(Tv.rozbor(odpoved(adresa.replace("drmOnly=false", "drmOnly=TRUE"))).chranene)
        assertFalse("jiný údaj se stejným koncem se neplete", Tv.rozbor(odpoved("https://vysilani.priklad.test/get/?nedrmOnly=true")).chranene)
        assertFalse("bez značky je nechráněný", Tv.rozbor(odpoved("https://vysilani.priklad.test/get/")).chranene)
    }

    @Test fun zablokovanyPrenos() = assertTrue(nejde(odpoved(adresa, blok = true)).contains("nepouští"))

    @Test fun nesmyslnaOdpovedNespadneAAdresuNeprozradi() {
        for (o in listOf("", "[]", "{}", "<html>503</html>", """{"streamUrls":{}}""", """{"streamUrls":{"main":""}}""", odpoved("http://vysilani.priklad.test/tajne"), odpoved("rtmp://vysilani.priklad.test/tajne"))) {
            val proc = nejde(o)
            assertFalse("hláška neobsahuje adresu: $proc", proc.contains("priklad") || proc.contains("tajne"))
        }
    }

    @Test fun zkouskaZnaObeStanice() = assertEquals(listOf("CH_4" to "ČT sport", "CH_2" to "ČT2"), Tv.STANICE.map { it.id to it.jmeno })

    // ---- program ----

    private fun cas(h: Int, m: Int) = java.util.GregorianCalendar(java.util.TimeZone.getTimeZone("UTC")).apply { clear(); set(2026, 11, 18, h, m, 0) }.timeInMillis
    private fun iso(h: Int, m: Int) = String.format(java.util.Locale.ROOT, "2026-12-18T%02d:%02d:00.000Z", h, m)
    private fun porad(kanal: String, jmeno: String, nazev: String, od: String, konec: String, plus: Boolean = false, hrat: Boolean = true) =
        """{"encoder":"$kanal","channelSettings":{"channelName":"$jmeno"},"title":"$nazev","startsAt":"$od","endsAt":"$konec","isExtra":$plus,"isPlayable":$hrat}"""
    private fun program(vararg radky: String) = """{"data":{"liveBroadcastFind":[${radky.joinToString(",")}]}}"""
    private fun vPraze(co: () -> Unit) { val puvodni = java.util.TimeZone.getDefault(); java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Europe/Prague")); try { co() } finally { java.util.TimeZone.setDefault(puvodni) } }

    @Test fun programStanicAPrenosuPlus() {
        val p = Tv.rozborProgramu(program(
            """{"current":${porad("CH_1", "ČT1", "Koncert", iso(9, 29), iso(10, 30), hrat = false)},"next":${porad("CH_1", "ČT1", "AZ-kvíz", iso(10, 30), iso(10, 55))}}""",
            """{"current":${porad("CH_4", "cokoli", "  SP v alpském   lyžování ", iso(9, 27), iso(10, 37))},"next":${porad("CH_4", "ČT sport", "Studio ČT sport", iso(10, 40), iso(11, 0))}}""",
            """{"current":${porad("CH_29", "ČT sport Plus", "Super G žen", iso(9, 24), iso(11, 44), plus = true)},"next":null}""",
            """{"current":${porad("CH_27", "", "Skikros", iso(9, 24), iso(10, 59), plus = true)}}""",
            // Tomuhle aplikace nerozumí a přeskočí to: cizí označení, pořad beze jména, stanice bez pořadu, podruhé totéž.
            """{"current":${porad("../../jinam", "X", "Podvrh", iso(9, 0), iso(10, 0))}}""", """{"current":${porad("CH_5", "ČT :D", "", iso(9, 0), iso(10, 0))}}""",
            """{"current":null,"next":${porad("CH_2", "ČT2", "Později", iso(12, 0), iso(13, 0))}}""", """{"current":${porad("CH_29", "ČT sport Plus", "Dvojník", iso(9, 0), iso(10, 0), plus = true)}}""", "7"))
        assertEquals(listOf("CH_1", "CH_4", "CH_29", "CH_27"), p.map { it.stanice.id })
        val sport = p[1]
        assertEquals("jméno pevné stanice je naše, ne z odpovědi", "ČT sport", sport.stanice.jmeno); assertFalse(sport.stanice.plus)
        assertEquals("SP v alpském lyžování", sport.ted.nazev); assertEquals(cas(9, 27), sport.ted.od); assertEquals(cas(10, 37), sport.ted.konec)
        assertEquals("Studio ČT sport", sport.pak!!.nazev); assertEquals(cas(10, 40), sport.pak!!.od)
        assertFalse("jen v televizním vysílání", p[0].ted.hratelny); assertTrue(p[0].pak!!.hratelny)
        assertTrue(p[2].stanice.plus); assertNull(p[2].pak); assertEquals("přenos beze jména stanice", "ČT sport Plus", p[3].stanice.jmeno)
        assertEquals("dlouhý název se zkrátí", 90, Tv.rozborProgramu(program("""{"current":${porad("CH_2", "ČT2", "x".repeat(300), iso(9, 0), iso(10, 0))}}"""))[0].ted.nazev.length)
    }

    @Test fun vadnyProgramNeniPrazdnyProgram() {
        for (o in listOf("", "[]", "{}", """{"data":null}""", """{"data":{"liveBroadcastFind":null}}""", """{"errors":[{"message":"chyba"}]}""", "<html>503</html>"))
            try { Tv.rozborProgramu(o); fail("prošlo: $o") } catch (e: org.json.JSONException) { /* správně */ }
        assertEquals("prázdný seznam je platná odpověď", 0, Tv.rozborProgramu(program()).size)
    }

    @Test fun casKteryNedavaSmyslSeNeukazuje() {
        assertEquals(cas(9, 27), Tv.cas("2026-12-18T09:27:00.000Z")); assertEquals(cas(9, 27), Tv.cas("2026-12-18T09:27:00Z"))
        for (s in listOf("", "zítra", "2026-12-18T09:27:00", "2026-13-45T99:99:99.000Z", "2026-12-18 09:27:00.000Z")) assertEquals(s, 0L, Tv.cas(s))
        // Konec před začátkem nebo jen půlka údaje: pořad zůstane, časy ne.
        for ((od, konec) in listOf(iso(10, 0) to iso(9, 0), iso(10, 0) to "", "" to iso(9, 0), iso(10, 0) to iso(10, 0))) {
            val r = Tv.rozborProgramu(program("""{"current":${porad("CH_2", "ČT2", "Film", od, konec)}}"""))[0]
            assertEquals(0L, r.ted.od); assertEquals(0L, r.ted.konec)
            vPraze { assertEquals("Film" to "", Tv.popis(r, cas(9, 30))); assertNull(Tv.prubeh(r, cas(9, 30))) }
        }
    }

    @Test fun popisAProbehPoradu() = vPraze {
        val s = Tv.STANICE[0]
        val r = Tv.Radek(s, Tv.Porad("Lyžování", cas(9, 27), cas(10, 37)), Tv.Porad("Studio", cas(10, 40), cas(11, 0)))
        assertEquals("v Praze je o hodinu víc", "Lyžování  ·  do 11:37" to "Pak 11:40  Studio", Tv.popis(r, cas(10, 0)))
        assertEquals(0.5f, Tv.prubeh(Tv.Radek(s, Tv.Porad("A", cas(9, 0), cas(10, 0)), null), cas(9, 30))!!, 0.001f)
        // Program zestárl: co skončilo, se neukazuje. Mezi pořady se neví nic, další nastoupí, až začne.
        assertEquals("" to "", Tv.popis(r, cas(10, 38))); assertNull(Tv.prubeh(r, cas(10, 38)))
        assertEquals("Studio  ·  do 12:00" to "", Tv.popis(r, cas(10, 45)))
        assertEquals("" to "", Tv.popis(r, cas(11, 30))); assertEquals("" to "", Tv.popis(null, cas(10, 0)))
        // Pořad, který ČT na internetu nevysílá.
        val jenTv = Tv.Radek(s, Tv.Porad("Koncert", cas(9, 29), cas(10, 30), hratelny = false), Tv.Porad("AZ-kvíz", cas(10, 30), cas(10, 55)))
        assertEquals("Koncert  ·  do 11:30" to "Tenhle pořad ČT na internetu nevysílá. Pak 11:30  AZ-kvíz", Tv.popis(jenTv, cas(10, 0)))
        assertEquals("AZ-kvíz  ·  do 11:55" to "", Tv.popis(jenTv, cas(10, 31)))
        // Přes půlnoc.
        val noc = Tv.Radek(s, Tv.Porad("Noční film", cas(22, 30), cas(23, 40)), null)
        assertEquals("Noční film  ·  do 0:40" to "", Tv.popis(noc, cas(23, 0)))
    }

    /** Nález GPT k #34: další pořad bez časů se po skončení prvního nesmí vydávat za právě běžící. */
    @Test fun dalsiPoradBezCasuNenastoupi() = vPraze {
        val s = Tv.STANICE[0]
        fun radek(pak: Tv.Porad) = Tv.Radek(s, Tv.Porad("První", cas(9, 0), cas(10, 0)), pak)
        for (pak in listOf(Tv.Porad("Bez časů", 0, 0), Tv.Porad("Bez konce", cas(10, 0), 0), Tv.Porad("Bez začátku", 0, cas(11, 0)), Tv.Porad("Pozpátku", cas(11, 0), cas(10, 0)),
            Tv.Porad("Jen pro televizi", 0, 0, hratelny = false))) {
            assertEquals("dokud běží první, je další vidět jako další", pak.nazev, Tv.aktualni(radek(pak), cas(9, 30))!!.pak!!.nazev)
            for (ted in listOf(cas(10, 0), cas(10, 30), cas(11, 30), Long.MAX_VALUE / 2)) {
                assertNull("${pak.nazev} v $ted", Tv.aktualni(radek(pak), ted))
                assertEquals("" to "", Tv.popis(radek(pak), ted)); assertNull(Tv.prubeh(radek(pak), ted))
            }
        }
        // Z odpovědi ČT: vadné časy dalšího pořadu rozbor vynuluje, takže po konci prvního se neukáže nic.
        val r = Tv.rozborProgramu(program("""{"current":${porad("CH_4", "ČT sport", "První", iso(9, 0), iso(10, 0))},"next":${porad("CH_4", "ČT sport", "Druhý", "nesmysl", "", hrat = false)}}"""))[0]
        assertEquals("Druhý", r.pak!!.nazev); assertNull(Tv.aktualni(r, cas(10, 5)))
        // Pořad, který ČT sama označila za právě běžící, platí i bez časů. A další s platnými časy nastoupí jako dřív.
        assertEquals("Teď", Tv.aktualni(Tv.Radek(s, Tv.Porad("Teď", 0, 0), null), Long.MAX_VALUE / 2)!!.ted.nazev)
        assertEquals("Druhý", Tv.aktualni(radek(Tv.Porad("Druhý", cas(10, 0), cas(11, 0))), cas(10, 30))!!.ted.nazev)
        assertNull("mezi pořady se neví nic", Tv.aktualni(radek(Tv.Porad("Druhý", cas(10, 10), cas(11, 0))), cas(10, 5)))
    }

    @Test fun nabidkaStanic() {
        fun plus(id: String) = Tv.Radek(Tv.Stanice(id, "ČT sport Plus", true), Tv.Porad("Přenos $id", 0, 0), null)
        val sport = Tv.Radek(Tv.STANICE[0], Tv.Porad("Lyžování", 0, 0), null)
        val pevne = listOf("CH_4", "CH_2", "CH_1", "CH_24", "CH_5", "CH_6")
        assertEquals("bez programu jen pevné stanice, sportovní první", pevne, Tv.nabidka(emptyList(), null).map { it.id })
        assertEquals(pevne + listOf("CH_29", "CH_27"), Tv.nabidka(listOf(plus("CH_29"), sport, plus("CH_27")), null).map { it.id })
        assertEquals("naladěný přenos zůstane, i když z programu zmizel", pevne + listOf("CH_27", "CH_29"), Tv.nabidka(listOf(plus("CH_27")), Tv.Stanice("CH_29", "ČT sport Plus", true)).map { it.id })
        assertEquals("pevná stanice se nezdvojí, ani kdyby ji ČT označila za přenos Plus", pevne, Tv.nabidka(listOf(plus("CH_4")), Tv.STANICE[1]).map { it.id })
        // Přenosy stejného jména jsou u sebe, i když je ČT pošle na přeskáčku.
        fun jiny(id: String) = Tv.Radek(Tv.Stanice(id, "ČT24 Plus", true), Tv.Porad("Tiskovka", 0, 0), null)
        assertEquals(pevne + listOf("CH_29", "CH_27", "CH_40"), Tv.nabidka(listOf(plus("CH_29"), jiny("CH_40"), plus("CH_27")), null).map { it.id })
    }

    /** Fuki 19. 12.: Prima sport na porovnání, vlastní přehrávání i oficiální aplikace, na konci seznamu. */
    @Test fun primaNaPorovnani() {
        fun plus(id: String) = Tv.Radek(Tv.Stanice(id, "ČT sport Plus", true), Tv.Porad("Přenos $id", 0, 0), null)
        val pevne = listOf("CH_4", "CH_2", "CH_1", "CH_24", "CH_5", "CH_6")
        val prima = listOf("PRIMA_SPORT", "PRIMA_APLIKACE")
        assertEquals(prima, Tv.NA_POROVNANI.map { it.id })
        assertEquals("na konci, i za běžícími přenosy", pevne + "CH_29" + prima, Tv.nabidka(listOf(plus("CH_29")), null, Tv.NA_POROVNANI).map { it.id })
        assertEquals("naladěná Prima se nezdvojí", pevne + prima, Tv.nabidka(emptyList(), Tv.PRIMA_SPORT, Tv.NA_POROVNANI).map { it.id })
        assertEquals("po vypnutí v nastavení zůstane jen ta, která zrovna hraje", pevne + "PRIMA_SPORT", Tv.nabidka(emptyList(), Tv.PRIMA_SPORT).map { it.id })
        // Naposledy sledovaná stanice: Prima jen když je zapnutá, řádek s aplikací nikdy.
        assertEquals("PRIMA_SPORT", Tv.podleOznaceni("PRIMA_SPORT", Tv.NA_POROVNANI).id)
        assertEquals("CH_4", Tv.podleOznaceni("PRIMA_SPORT").id); assertEquals("CH_4", Tv.podleOznaceni("PRIMA_APLIKACE", Tv.NA_POROVNANI).id)
        assertEquals("CH_24", Tv.podleOznaceni("CH_24").id); assertEquals("CH_4", Tv.podleOznaceni("").id)
        // Šipky při sledování řádek s aplikací přeskočí, v obou směrech.
        val vse = Tv.nabidka(emptyList(), null, Tv.NA_POROVNANI)
        assertEquals("CH_4", Tv.vedle(vse, "PRIMA_SPORT", 1) { it.aplikace }.id); assertEquals("PRIMA_SPORT", Tv.vedle(vse, "CH_4", -1) { it.aplikace }.id)
        assertTrue(Tv.PRIMA_APLIKACE.aplikace); assertFalse(Tv.PRIMA_SPORT.aplikace); assertTrue(Tv.VSECHNY.none { it.aplikace })
    }

    /** Kontrola GPT u #47: aplikace se hledala i podle jména a řádek mohl otevřít cizí „Prima poznámky“. */
    @Test fun primaPlusSePoznaJenPodleOznaceni() {
        // Jména tu schválně nejsou: výběr je vůbec nedostane.
        assertNull("cizí aplikace sama", Tv.vyberPrimu(listOf("example.notes", "com.plexapp.android")))
        assertNull("podobné označení nestačí", Tv.vyberPrimu(listOf("cz.prima.tvapp.fake", "cz.iprima.cnn", "xcz.prima.tvapp", "CZ.PRIMA.TVAPP")))
        assertNull(Tv.vyberPrimu(emptyList()))
        assertEquals("cz.prima.tvapp", Tv.vyberPrimu(listOf("example.notes", "cz.prima.tvapp")))
        assertEquals("verze pro telefony, když televizní není", "cz.iprima.app", Tv.vyberPrimu(listOf("cz.iprima.app", "example.notes")))
        assertEquals("televizní má přednost, ať jsou v seznamu jakkoli", "cz.prima.tvapp", Tv.vyberPrimu(listOf("cz.iprima.app", "example.notes", "cz.prima.tvapp")))
    }

    @Test fun kteraStaniceTedNevysila() {
        val art = Tv.VSECHNY.first { it.id == "CH_6" }
        val decko = Tv.VSECHNY.first { it.id == "CH_5" }
        fun program(vararg id: String) = id.associateWith { Tv.Radek(Tv.VSECHNY.first { s -> s.id == it }, Tv.Porad("Pořad", 0, 0), null) }
        val cely = program("CH_4", "CH_2", "CH_1", "CH_24", "CH_5")
        assertTrue("celý program a ČT art v něm chybí", Tv.nevysila(cely, art)); assertFalse(Tv.nevysila(cely, decko))
        assertTrue("v noci obráceně", Tv.nevysila(program("CH_4", "CH_2", "CH_1", "CH_24", "CH_6"), decko))
        assertFalse("bez programu se netvrdí nic", Tv.nevysila(emptyMap(), art))
        // Nález GPT k #36: neúplný program není pauza ve vysílání. Chybí v něm i stanice, které vysílají pořád.
        assertFalse(Tv.nevysila(program("CH_2"), art)); assertFalse(Tv.nevysila(program("CH_4", "CH_2", "CH_1"), art))
        for (s in Tv.VSECHNY.filter { !it.prestavky }) { assertFalse("${s.jmeno} vysílá pořád", Tv.nevysila(program("CH_2"), s)); assertFalse(Tv.nevysila(cely - s.id, s)) }
        // Druhý nález GPT k #36: čtyři stálé stanice a žádná ze dvou, které se střídají. Jedna z nich vysílat musí,
        // takže program je děravý a šipky nesmí přeskočit ani jednu.
        val bezObou = program("CH_4", "CH_2", "CH_1", "CH_24")
        assertFalse(Tv.nevysila(bezObou, art)); assertFalse(Tv.nevysila(bezObou, decko))
        for (z in listOf("CH_5", "CH_6")) for (krok in listOf(1, -1))
            assertEquals("z hrajícího $z tam a zpátky", z, Tv.vedle(Tv.VSECHNY, Tv.vedle(Tv.VSECHNY, z, krok) { Tv.nevysila(bezObou, it) }.id, -krok) { Tv.nevysila(bezObou, it) }.id)
        // Totéž z odpovědi ČT: Déčko vysílá, ale přišlo bez názvu pořadu, a rozbor jeho řádek vynechal.
        val deravy = Tv.rozborProgramu(this.program(*listOf("CH_4", "CH_2", "CH_1", "CH_24").map { """{"current":${porad(it, "x", "Pořad", iso(9, 0), iso(10, 0))}}""" }.toTypedArray(),
            """{"current":${porad("CH_5", "ČT :D", "   ", iso(9, 0), iso(10, 0))}}""")).associateBy { it.stanice.id }
        assertEquals(setOf("CH_4", "CH_2", "CH_1", "CH_24"), deravy.keys); assertFalse(Tv.nevysila(deravy, decko)); assertFalse(Tv.nevysila(deravy, art))
        assertFalse("přenos, který skončil naladěný, se takhle neoznačuje", Tv.nevysila(cely, Tv.Stanice("CH_29", "ČT sport Plus", true)))
        assertFalse("stanice odjinud, o které program ČT nic neví", Tv.nevysila(cely, Tv.Stanice("JINA", "Jiná stanice")))
        assertEquals(listOf("CH_4" to "ČT sport", "CH_2" to "ČT2", "CH_1" to "ČT1", "CH_24" to "ČT24", "CH_5" to "ČT :D", "CH_6" to "ČT art"), Tv.VSECHNY.map { it.id to it.jmeno })
        assertEquals("přestávky mívají jen tyhle dvě", listOf("CH_5", "CH_6"), Tv.VSECHNY.filter { it.prestavky }.map { it.id })
        assertEquals("naposledy sledovaná se najde i mezi novými", 5, Tv.kolikata("CH_6"))
    }

    @Test fun sousedniStanice() {
        val v = Tv.VSECHNY
        assertEquals("CH_2", Tv.vedle(v, "CH_4", 1).id); assertEquals("za poslední je první", "CH_4", Tv.vedle(v, "CH_6", 1).id); assertEquals("CH_6", Tv.vedle(v, "CH_4", -1).id)
        assertEquals("neznámá se bere jako první", "CH_2", Tv.vedle(v, "CH_99", 1).id)
        val bezArt = { s: Tv.Stanice -> s.id == "CH_6" }
        assertEquals("CH_4", Tv.vedle(v, "CH_5", 1, bezArt).id); assertEquals("CH_5", Tv.vedle(v, "CH_4", -1, bezArt).id); assertEquals("CH_2", Tv.vedle(v, "CH_4", 1, bezArt).id)
        // Nález GPT k #36: ↓ a ↑ se vrátí tam, odkud se vyšlo, ať je program jakýkoli.
        for (mlci in listOf<(Tv.Stanice) -> Boolean>({ false }, bezArt, { it.prestavky })) for (s in v.filter { !mlci(it) })
            assertEquals(s.id, Tv.vedle(v, Tv.vedle(v, s.id, 1, mlci).id, -1, mlci).id)
        // Není kam přepnout: vrátí se stejná stanice a obrazovka pak vysílání nepřerušuje.
        assertEquals("CH_2", Tv.vedle(v, "CH_2", 1) { it.id != "CH_2" }.id); assertEquals("CH_2", Tv.vedle(v, "CH_2", -1) { true }.id)
        assertEquals("CH_4", Tv.vedle(listOf(v[0]), "CH_4", 1).id)
    }

    // ---- chráněné vysílání ----

    @Test fun chraneneVysilaniMaDveAdresy() {
        val dash = "https://vysilani.priklad.test/dash/?token=tajne&drmOnly=true"
        val v = Tv.rozborChraneneho("""{"streamUrls":{"main":"$dash","timeshift":"$dash&posun=1","isBlocked":false}}""")
        assertEquals(dash, v.adresa); assertEquals("$dash&posun=1", v.zalozni); assertTrue(v.chranene); assertTrue(v.dash); assertFalse(v.hls)
        assertNull("stejná adresa není záloha", Tv.rozborChraneneho(odpoved(dash)).zalozni)
        assertNull("nezabezpečená záloha se nebere", Tv.rozborChraneneho("""{"streamUrls":{"main":"$dash","timeshift":"http://vysilani.priklad.test/x"}}""").zalozni)
        for (o in listOf("", "{}", """{"streamUrls":{"main":"http://vysilani.priklad.test/tajne"}}""", odpoved(dash, blok = true)))
            try { Tv.rozborChraneneho(o); fail("mělo to odmítnout") } catch (e: Tv.NejdeException) { assertFalse(e.message!!.contains("priklad")) }
        assertTrue("obyčejné vysílání zálohu ani DASH nemá", Tv.rozbor(odpoved(adresa)).let { it.zalozni == null && !it.dash })
    }

    /** Lístek Televize: co po chybě chráněného vysílání. Za web ČT se nevydává a po výpadku to zkusí jednou znovu. */
    @Test fun coUdelaTelevizePoChybeChranenehoVysilani() {
        val licence = 6004; val system = 6006; val dekoder = 4003; val sit = 2001; val seznam = 3002
        fun krok(jak: Tv.Zpusob, kod: Int, licenci: Int = 0, zaloha: Boolean = false, nedavno: Boolean = false) = Tv.poChraneneChybe(jak, kod, licenci, zaloha, nedavno).let { listOf(it.jinak, it.znovu, it.nikdy) }
        val obycejne = listOf(null, false, false)
        assertEquals("licence nepřišla: hlavičky webu se nezkoušejí, hraje se obyčejně", obycejne, krok(Tv.Zpusob(), licence))
        assertEquals(obycejne, krok(Tv.Zpusob(), licence, licenci = 2, zaloha = true))
        // Licence přišla a přesto to spadlo: nižší kvalita, pod 360 řádků už obyčejně.
        assertEquals(listOf(Tv.Zpusob(false, 720, false), false, false), krok(Tv.Zpusob(), system, licenci = 1))
        assertEquals(listOf(Tv.Zpusob(false, 540, true), false, false), krok(Tv.Zpusob(false, 720, true), dekoder, licenci = 1, zaloha = true))
        assertEquals(obycejne, krok(Tv.Zpusob(false, 360, false), system, licenci = 1))
        assertEquals("bez licence nižší kvalita nepomůže", obycejne, krok(Tv.Zpusob(), system))
        // Nejde načíst: druhá adresa, pak jednou znovu, pak obyčejně.
        assertEquals(listOf(Tv.Zpusob(false, 0, true), false, false), krok(Tv.Zpusob(), sit, zaloha = true))
        assertEquals("druhá adresa už byla: zeptat se znovu", listOf(null, true, false), krok(Tv.Zpusob(false, 0, true), seznam, zaloha = true))
        assertEquals("bez druhé adresy rovnou znovu", listOf(null, true, false), krok(Tv.Zpusob(), sit))
        assertEquals("podruhé krátce po sobě už obyčejně", obycejne, krok(Tv.Zpusob(), sit, nedavno = true))
        assertEquals("chyba dekodéru se opakováním nespraví", obycejne, krok(Tv.Zpusob(), dekoder))
        // Projektor ochranu neumí nebo ho Widevine odmítá: obyčejně a u dalších stanic se už nezkouší.
        for (kod in listOf(6001, 6002, 6007)) assertEquals("$kod", listOf(null, false, true), krok(Tv.Zpusob(), kod, licenci = 1, zaloha = true))
        assertFalse(Tv.bezSite(Tv.NejdeException("ČT odpověděla jinak, než aplikace čeká")))
        assertTrue(Tv.bezSite(java.io.IOException("x", java.net.UnknownHostException("y"))))
    }

    /** Začíná se bez hlaviček webu ČT. Teprve když licence nepřijde, zkusí se s nimi, a nikdy dokola. */
    @Test fun coZkusitPoChybeChranenehoVysilani() {
        val licence = 6004; val system = 6006; val dekoder = 4003; val sit = 2001; val seznam = 3002
        val prvni = Tv.Zpusob()
        assertEquals(Tv.Zpusob(false, 0, false), prvni)
        assertEquals("licence nepřišla: jednou s hlavičkami webu", Tv.Zpusob(true, 0, false), Tv.dalsiZpusob(prvni, licence, 0, true))
        assertNull("podruhé už ne", Tv.dalsiZpusob(Tv.Zpusob(true, 0, false), licence, 0, true))
        assertNull("ani když už nějaká licence přišla", Tv.dalsiZpusob(Tv.Zpusob(true, 720, false), licence, 3, true))
        // Licence přišla a přesto to spadlo: nižší kvalita, postupně až na 360 řádků.
        assertEquals(Tv.Zpusob(false, 720, false), Tv.dalsiZpusob(prvni, system, 1, false))
        assertEquals(Tv.Zpusob(true, 540, true), Tv.dalsiZpusob(Tv.Zpusob(true, 720, true), dekoder, 2, true))
        assertEquals(Tv.Zpusob(false, 360, false), Tv.dalsiZpusob(Tv.Zpusob(false, 540, false), system, 1, false))
        assertNull("pod 360 se nejde", Tv.dalsiZpusob(Tv.Zpusob(false, 360, false), system, 1, false))
        assertNull("bez licence nižší kvalita nepomůže", Tv.dalsiZpusob(prvni, system, 0, false))
        assertNull("projektor ochranu neumí", Tv.dalsiZpusob(prvni, 6001, 0, true))
        // Vysílání nejde načíst: jednou druhá adresa, pokud nějaká je.
        assertEquals(Tv.Zpusob(false, 0, true), Tv.dalsiZpusob(prvni, sit, 0, true))
        assertEquals(Tv.Zpusob(true, 720, true), Tv.dalsiZpusob(Tv.Zpusob(true, 720, false), seznam, 1, true))
        assertNull(Tv.dalsiZpusob(prvni, sit, 0, false)); assertNull(Tv.dalsiZpusob(Tv.Zpusob(false, 0, true), sit, 0, true))
        assertNull("jiná chyba", Tv.dalsiZpusob(prvni, 1002, 5, true))
        // Každá cesta končí: z jakéhokoli stavu je nejvýš pět dalších pokusů.
        for (kody in listOf(listOf(licence, system, system, system, sit, licence, system), listOf(sit, licence, dekoder, dekoder, dekoder, dekoder))) {
            var z: Tv.Zpusob? = prvni; var kroku = 0
            for (k in kody) { z = Tv.dalsiZpusob(z ?: break, k, 1, true); if (z != null) kroku++ }
            assertTrue("$kroku", kroku <= 5)
        }
    }

    @Test fun licenceSeZadaJenUServeruCt() {
        assertTrue(Tv.LICENCE.startsWith("https://")); assertEquals(setOf("Origin", "Referer"), Tv.JAKO_WEB.keys)
        assertTrue(Tv.JAKO_WEB.values.all { it.startsWith("https://www.ceskatelevize.cz") })
    }
}
