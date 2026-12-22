package cz.fuki.kino

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

/** Data pro plochu: kalendář, Plex, počasí, nastavení karet. Bez internetu. */
class PlochaDataTest {
    private val praha = TimeZone.getTimeZone("Europe/Prague")
    private fun ical(vararg u: String) = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\n" + u.joinToString("") { "BEGIN:VEVENT\r\n$it\r\nEND:VEVENT\r\n" } + "END:VCALENDAR\r\n"
    private fun dne(text: String, r: Int, m: Int, d: Int) = Kalendar.udalosti(text, Kalendar.den(r, m, d), praha).map { "${it.cas} ${it.nazev}".trim() }

    /** Fuki 20. 12.: podržené OK na lístku vede do nastavení jen tam, kde je co nastavit. */
    @Test fun kamVedePodrzeneOkNaListku() {
        assertEquals("listek", Spousteni.poPodrzeni(Listek("hdmi", "3", "Xbox", "xbox")))
        assertEquals("listek", Spousteni.poPodrzeni(Listek("hdmi", "1", "HDMI 1", "hdmi1")))
        assertEquals("tv", Spousteni.poPodrzeni(Tv.LISTEK))
        assertEquals("aplikace", Spousteni.poPodrzeni(Listek("vse", "", "Aplikace", "aplikace")))
        assertEquals("plex", Spousteni.poPodrzeni(Listek("app", "com.plexapp.android", "Plex", "plex")))
        for (l in listOf(Listek("app", "com.google.android.youtube.tv", "YouTube", "youtube"), Listek("nastaveni", "", "Nastavení", "nastaveni"), Doma.LISTEK))
            assertNull(l.jmeno, Spousteni.poPodrzeni(l))
    }

    @Test fun denTamAZpet() {
        for (d in -1000..40000) { val (r, m, x) = Kalendar.rozloz(d); assertEquals(d, Kalendar.den(r, m, x)) }
        assertEquals(0, Kalendar.den(1970, 1, 1)); assertEquals(Triple(2024, 2, 29), Kalendar.rozloz(Kalendar.den(2024, 2, 29)))
    }

    /** 400 náhodných opakování spočítala nezávisle knihovna python-dateutil. */
    @Test fun opakovaniSouhlasiSNezavislymVypoctem() {
        val p = JSONArray(javaClass.getResource("/opakovani.json")!!.readText())
        for (i in 0 until p.length()) {
            val o = p.getJSONObject(i)
            val t = ical("UID:$i\r\nSUMMARY:x\r\nDTSTART:${o.getString("start")}\r\nRRULE:${o.getString("rrule")}")
            val (r, m, d) = o.getString("od").split("-").map { it.toInt() }
            val od = Kalendar.den(r, m, d)
            val vyslo = (0 until 70).filter { Kalendar.udalosti(t, od + it, praha).isNotEmpty() }
            assertEquals(o.toString(), (0 until o.getJSONArray("dny").length()).map { o.getJSONArray("dny").getInt(it) }, vyslo)
        }
    }

    @Test fun casovaPasmaACelyDen() {
        val t = ical("UID:1\r\nSUMMARY:Zoubek\\, kontrola\r\nDTSTART:20261216T080000Z", "UID:2\r\nSUMMARY:Trénink\r\nDTSTART;TZID=Europe/Prague:20261216T180000",
            "UID:3\r\nSUMMARY:Prázdniny\r\nDTSTART;VALUE=DATE:20261215\r\nDTEND;VALUE=DATE:20261217", "UID:4\r\nSUMMARY:Let\r\nDTSTART:20261215T230000\r\nDTEND:20261216T000000",
            "UID:5\r\nSUMMARY:Zrušeno\r\nSTATUS:CANCELLED\r\nDTSTART:20261216T100000", "UID:6\r\nSUMMARY:New York\r\nDTSTART;TZID=\"America/New_York\":20261215T190000",
            "UID:7\r\nSUMMARY:Dlouhý ná\r\n zev\r\nDTSTART:20261216T200000\r\nBEGIN:VALARM\r\nSUMMARY:Budík\r\nEND:VALARM")
        assertEquals(listOf("Prázdniny", "1:00 New York", "9:00 Zoubek, kontrola", "18:00 Trénink", "20:00 Dlouhý název"), dne(t, 2026, 12, 16))
        assertEquals(listOf("Prázdniny", "23:00 Let"), dne(t, 2026, 12, 15))
        assertEquals(emptyList<String>(), dne(t, 2026, 12, 17))
    }

    @Test fun vynechanyAPresunutyTermin() {
        val t = ical("UID:a\r\nSUMMARY:Kroužek\r\nDTSTART;TZID=Europe/Prague:20261201T170000\r\nRRULE:FREQ=WEEKLY\r\nEXDATE;TZID=Europe/Prague:20261208T170000",
            "UID:a\r\nSUMMARY:Kroužek jindy\r\nRECURRENCE-ID;TZID=Europe/Prague:20261215T170000\r\nDTSTART;TZID=Europe/Prague:20261216T160000")
        assertEquals(listOf("17:00 Kroužek"), dne(t, 2026, 12, 1)); assertEquals(emptyList<String>(), dne(t, 2026, 12, 8))
        assertEquals(emptyList<String>(), dne(t, 2026, 12, 15)); assertEquals(listOf("16:00 Kroužek jindy"), dne(t, 2026, 12, 16))
        assertEquals(listOf("17:00 Kroužek"), dne(t, 2026, 12, 22))
    }

    @Test fun neznamePravidloRadejiNeukaze() =
        assertEquals(emptyList<String>(), dne(ical("UID:a\r\nSUMMARY:x\r\nDTSTART:20261201T170000\r\nRRULE:FREQ=MONTHLY;BYDAY=MO,TU;BYSETPOS=-1"), 2026, 12, 1))

    @Test fun dnesSchovaCoUzBylo() {
        val t = ical("UID:1\r\nSUMMARY:Ráno\r\nDTSTART:20261216T070000", "UID:2\r\nSUMMARY:Večer\r\nDTSTART:20261216T190000", "UID:3\r\nSUMMARY:Svátek\r\nDTSTART;VALUE=DATE:20261216")
        fun v(h: Int, d: Int = 16) = Dnes.den(t, GregorianCalendar(praha).apply { clear(); set(2026, Calendar.DECEMBER, d, h, 0) })
        assertEquals(listOf("Svátek", "Ráno", "Večer"), v(8).udalosti.map { it.nazev })
        assertEquals(listOf("Svátek", "Večer"), v(12).udalosti.map { it.nazev })
        assertEquals("Nic v plánu", v(12, 17).prazdno)
    }

    @Test fun plexTituly() {
        val t = Plex.precti(JSONObject("""{"MediaContainer":{"Metadata":[
            {"ratingKey":"1","type":"movie","title":"Noční směna","year":2021,"duration":7200000,"viewOffset":3600000,"thumb":"/t1","art":"/a1","summary":"Popis"},
            {"ratingKey":"2","type":"episode","title":"Pilot","grandparentTitle":"Maják","parentIndex":1,"index":3,"duration":3000000,"thumb":"/t2","grandparentThumb":"/g2","art":"/a2"},
            {"ratingKey":"3","type":"season","title":"Season 2","parentTitle":"Ostrov","index":2,"parentThumb":"/p3"},
            {"ratingKey":"4","type":"album","title":"Hudba"},{"type":"movie","title":"Bez klíče"}]}}"""))
        assertEquals(listOf("Noční směna", "Maják", "Ostrov"), t.map { it.nazev })
        assertEquals("2021  •  zbývá 1 h", t[0].radek); assertEquals(.5f, t[0].zhlednuto)
        assertEquals("1. série, 3. díl  •  Pilot  •  50 min", t[1].radek); assertEquals("/g2", t[1].plakat)
        assertEquals("2. série", t[2].radek); assertEquals("/p3", t[2].plakat)
        assertEquals(emptyList<Titul>(), Plex.precti(JSONObject("""{"MediaContainer":{"size":0}}""")))
    }

    @Test fun plexServerJenSifrovaneADomaDriv() {
        val v = Plex.moznosti(JSONArray("""[{"provides":"player","clientIdentifier":"x","accessToken":"k","connections":[{"uri":"https://p"}]},
            {"provides":"server","name":"Cizí","owned":false,"clientIdentifier":"c","accessToken":"k2","connections":[{"uri":"https://cizi:1","local":false}]},
            {"provides":"server","name":"Doma","owned":true,"clientIdentifier":"d","accessToken":"k1","connections":[
              {"uri":"https://relay:8443","relay":true},{"uri":"https://84-1-1-1.abc.plex.direct:32400","address":"84.1.1.1","port":32400,"local":false},
              {"uri":"http://192.168.1.5:32400","address":"192.168.1.5","port":32400,"local":true},
              {"uri":"https://192-168-1-5.abc.plex.direct:32400","address":"192.168.1.5","port":32400,"local":true}]}]"""))
        assertEquals(listOf("https://192-168-1-5.abc.plex.direct:32400", "https://192.168.1.5:32400", "https://84-1-1-1.abc.plex.direct:32400", "https://relay:8443", "https://cizi:1"), v.map { it.adresa })
        assertEquals("192-168-1-5.abc.plex.direct", v[1].jmenoCertifikatu)
        assertTrue(v.all { it.adresa.startsWith("https://") })
    }

    @Test fun pocasi() {
        val s = Pocasi.precti(JSONObject("""{"current":{"temperature_2m":-1.6,"weather_code":73},"daily":{"temperature_2m_max":[0.4],"temperature_2m_min":[-5.5]}}"""))
        assertEquals("−2 °C  sněžení  •  dnes −5 až 0 °C", s.toString())
    }

    @Test fun kartyVNastaveni() {
        assertEquals(mapOf("hdmi3" to "Tunel", "complexappandroid" to "Kinosal"), Vyber.karty(JSONObject("""{"karty":{"HDMI 3":"Tunel","com.plexapp.android":"Kinosal"}}""")))
        assertEquals(emptyMap<String, String>(), Vyber.karty(JSONObject("{}")))
        for (s in listOf("""{"karty":[]}""", """{"karty":{"a":1}}""", """{"karty":{"a":""}}""")) assertThrows(IllegalArgumentException::class.java) { Vyber.karty(JSONObject(s)) }
    }

    @Test fun vlastniTeplomer() {
        val ted = 1_800_000_000_000
        fun t(s: String) = try { Cidlo.precti(JSONObject(s), ted) } catch (e: java.io.IOException) { null }
        assertEquals(-3.4, t("""{"teplota":-3.4,"kdy":${ted - 3_600_000}}""")!!, 0.0)
        assertEquals(21.0, t("""{"teplota":21}""")!!, 0.0)
        for (s in listOf("{}", """{"teplota":null}""", """{"teplota":850}""", """{"teplota":5,"kdy":${ted - 7 * 3_600_000}}""")) assertNull(s, t(s))
        assertEquals("−3,4 °C venku", Cidlo.slovy(-3.44))
        assertEquals("3,4 °C venku  •  zataženo  •  dnes −1 až 5 °C", Pocasi.Stav(4, -1, 5, "zataženo").sCidlem(3.4))
    }

    /** Krátké Domů platí až po puštění, podržené hned po šesti desetinách vteřiny a puštění po něm už nic neudělá. */
    @Test fun kratkeADlouheDomu() {
        val K = Tlacitko.Co.KRATKE; val D = Tlacitko.Co.DLOUHE; val N = Tlacitko.Co.NIC
        Tlacitko().run { stisk(1_000); assertEquals(N, cas(1_300)); assertEquals(K, pusteno(1_150)); assertEquals("časovač po puštění", N, cas(1_700)); assertEquals(N, pusteno(1_800)) }
        Tlacitko().run { stisk(1_000); assertEquals(D, cas(1_600)); assertEquals("puštění po panelu", N, pusteno(2_400)); assertEquals(N, cas(3_000)) }
        // Časovač se zpozdil a puštění přišlo dřív: podle doby držení je to pořád dlouhý stisk, a jen jednou.
        Tlacitko().run { stisk(1_000); assertEquals(D, pusteno(1_700)); assertEquals(N, cas(1_700)) }
        // Puštění bez stisku (služba naběhla uprostřed) a druhý stisk po prvním.
        // Zrušený stisk neudělá nic, ani když časovač doběhne, a další stisk funguje normálně.
        Tlacitko().run { stisk(1_000); zrus(); assertEquals(N, cas(1_700)); assertEquals(N, pusteno(1_800)); stisk(2_000); assertEquals(K, pusteno(2_100)); stisk(3_000); zrus(); stisk(3_100); assertEquals(D, cas(3_700)) }
        Tlacitko().run { assertEquals(N, pusteno(500)); stisk(1_000); assertEquals(K, pusteno(1_100)); stisk(2_000); assertEquals(K, pusteno(2_599)); stisk(3_000); assertEquals(D, pusteno(3_600)) }
    }

    /** Kontrola GPT u #56: první Domů ve tmě jen probudí, úvod a novinky jen zavře. Zpátky vede až běžná plocha. */
    @Test fun coUdelaDomuNaOtevrenePlose() {
        val hra = Listek("hdmi", "1", "Xbox")
        fun co(stiskem: Boolean = true, spi: Boolean = false, uvod: Boolean = false, novinky: Boolean = false, vyber: Boolean = false, zapnuto: Boolean = true, posledni: Listek? = hra) =
            Plocha.poDomu(stiskem, spi, uvod, novinky, vyber, zapnuto, posledni)
        assertEquals(Plocha.PoDomu.ZPET, co())
        assertEquals("klid a tma: jen probudit", Plocha.PoDomu.ZACATEK, co(spi = true))
        assertEquals("i s novinkami pod tmou", Plocha.PoDomu.ZACATEK, co(spi = true, novinky = true))
        assertEquals(Plocha.PoDomu.UVOD, co(uvod = true, novinky = true))
        assertEquals(Plocha.PoDomu.NOVINKY, co(novinky = true))
        assertEquals("otevřený výběr se jen zavře", Plocha.PoDomu.ZACATEK, co(vyber = true))
        assertEquals("vypnuté v nastavení", Plocha.PoDomu.ZACATEK, co(zapnuto = false))
        assertEquals("nic se nepustilo", Plocha.PoDomu.ZACATEK, co(posledni = null))
        // Plochu vrátila služba nebo zapnutí projektoru, ne člověk: nic se nespouští ani nezavírá.
        for (uvod in listOf(false, true)) for (novinky in listOf(false, true)) assertEquals(Plocha.PoDomu.ZACATEK, co(stiskem = false, uvod = uvod, novinky = novinky))
    }

    @Test fun coJeNaPaneluPresHru() {
        val ted = 1_800_000_000_000
        fun doma(vzkazu: Int = 1, nakup: List<String> = listOf("Mléko"), zbyva: Int = nakup.size, naRade: String = "Táta") =
            Doma.Stav((1..vzkazu).map { Doma.Vzkaz("Máma", "Vzkaz $it", ted - it * 60_000L) }, zbyva, nakup, naRade, "", 0)
        fun o(d: Doma.Stav?, pripojeno: Boolean = true, nacita: Boolean = false, chyba: Boolean = false, verze: Int = 0, nase: List<Nase.Stav> = emptyList()) = Panel.obsah(d, pripojeno, nacita, chyba, verze, 178, nase, ted)
        // Bez domácího panelu jen hodiny a novinky.
        o(null, pripojeno = false, verze = 180, nase = listOf(Nase.Stav(Nase.TITULKY, 53, 56), Nase.Stav(Nase.TITULKY, 56, 56))).run {
            assertEquals(listOf("Nová verze Kina 0.180", "TitulkyCZ: nová verze fuki56"), nove); assertEquals("", vzkazy + nakup + mycka + poznamka) }
        assertEquals(emptyList<String>(), o(null, pripojeno = false, verze = 178).nove)
        // Výpadek není prázdná nástěnka.
        assertEquals("Načítám vzkazy a nákup…", o(null, nacita = true).poznamka)
        assertEquals("Domácí panel teď neodpovídá", o(null, chyba = true).run { assertEquals("", vzkazy + nakup); poznamka })
        assertEquals("Panel teď neodpovídá, tohle je starší stav", o(doma(), chyba = true).run { assertEquals("Vzkaz 1  (Máma, před 1 min)", vzkazy); poznamka })
        // Nejvýš tři vzkazy a osm položek, zbytek počtem.
        o(doma(vzkazu = 5, nakup = (1..12).map { "P$it" }, zbyva = 15)).run {
            assertEquals(3, vzkazy.lines().size); assertEquals("P1, P2, P3, P4, P5, P6, P7, P8 a 7 dalších", nakup); assertEquals("Na řadě je Táta", mycka); assertEquals("", poznamka) }
        o(doma(vzkazu = 0, nakup = emptyList(), naRade = "")).run { assertEquals("Žádný vzkaz", vzkazy); assertEquals("Nic nechybí", nakup); assertEquals("", mycka) }
        assertEquals("Mléko a 2 dalších", o(doma(zbyva = 3)).nakup)
    }

    /** Lístky na panelu přes hru: do šesti po třech (0 1 2 / 3 4), víc po čtyřech. */
    @Test fun sipkyMeziListkyNaPanelu() {
        val L = android.view.KeyEvent.KEYCODE_DPAD_LEFT; val P = android.view.KeyEvent.KEYCODE_DPAD_RIGHT
        val N = android.view.KeyEvent.KEYCODE_DPAD_UP; val D = android.view.KeyEvent.KEYCODE_DPAD_DOWN
        fun cesta(od: Int, pocet: Int, vararg k: Int) = k.fold(od) { v, kod -> Panel.posun(v, kod, pocet) }
        assertEquals(2, cesta(0, 5, P, P)); assertEquals("vpravo už není kam", 2, cesta(2, 5, P)); assertEquals(0, cesta(1, 5, L)); assertEquals("vlevo se neskáče na jiný řádek", 3, cesta(3, 5, L))
        assertEquals(3, cesta(0, 5, D)); assertEquals("dole konec", 4, cesta(4, 5, D)); assertEquals(1, cesta(4, 5, N)); assertEquals(0, cesta(0, 5, N))
        // Neúplný poslední řádek: dolů z posledního sloupce na poslední lístek, vpravo od něj nic není.
        assertEquals(4, cesta(2, 5, D)); assertEquals(4, cesta(4, 5, P))
        // Sedm a víc lístků je po čtyřech.
        assertEquals(4, cesta(0, 7, D)); assertEquals(6, cesta(3, 7, D)); assertEquals(11, cesta(3, 12, D, D))
        assertEquals(0, cesta(0, 1, P, D, L, N)); assertEquals(0, Panel.posun(0, D, 0))
        for (pocet in 1..12) {
            for (v in 0 until pocet) for (k in listOf(L, P, N, D)) assertTrue("$pocet $v $k", Panel.posun(v, k, pocet) in 0 until pocet)
            val videl = hashSetOf(0)
            repeat(pocet) { for (v in videl.toList()) for (k in listOf(L, P, N, D)) videl += Panel.posun(v, k, pocet) }
            assertEquals("z prvního lístku se dá dojít na všechny ($pocet)", pocet, videl.size)
        }
    }

    /** Z panelu nad hrou jde otevřít i Nastavení. Panel vyvolaný tam nesmí tvrdit, že se pořád hraje. */
    @Test fun kdeJePanelVyvolany() {
        val xbox = Listek("hdmi", "1", "Xbox"); val tv = Listek("tv", "", "Televize")
        assertEquals("nad hrou", xbox, Panel.kdeJsem(xbox, 1_000, null))
        for (o in listOf(Obrazovka::class.java, DomaObrazovka::class.java, VsechnyAplikace::class.java)) assertNull(o.simpleName, Panel.kdeJsem(xbox, 1_000, o))
        assertEquals("televize je taky obrazovka Kina, ale je to lístek", tv, Panel.kdeJsem(tv, 1_000, TvObrazovka::class.java))
        assertNull(Panel.kdeJsem(xbox, 1_000, TvObrazovka::class.java))
        assertNull("z plochy se nikam neodešlo", Panel.kdeJsem(xbox, 0, null)); assertNull(Panel.kdeJsem(null, 1_000, null))
    }

    @Test fun kdyVratitPlochuPresProjectivy() {
        assertTrue("hned po Domů", Domu.vratit(10_000, 9_800, 0))
        assertTrue("po filmu, i když klávesu dostala Projectivy", Domu.vratit(9_000_000, 0, 10_000))
        assertFalse("přepínání na HDMI", Domu.vratit(11_000, 0, 10_000))
        assertFalse("Fuki si Projectivy otevřel sám", Domu.vratit(9_000_000, 0, 0))
        assertFalse("dávný stisk", Domu.vratit(20_000, 10_000, 0))
        assertTrue("z filmu odešel na Projectivy, i když Domů na plochu nevrací", Domu.odesel(9_000_000, 10_000))
        assertFalse("Projectivy jen problikla při přepnutí na HDMI", Domu.odesel(11_000, 10_000)); assertFalse(Domu.odesel(9_000_000, 0))
    }

    @Test fun poPoslednimVideuZasePrvni() {
        val v = listOf("Dest", "Kinosal", "More", "Tunel")
        assertEquals(listOf("Tunel", "Dest", "Kinosal", "More", "Tunel"), generateSequence("More") { VideoPozadi.poNem(v, it) }.drop(1).take(5).toList())
        assertEquals("co v seznamu není, začne od začátku", "Dest", VideoPozadi.poNem(v, "Zkouska"))
        assertNull(VideoPozadi.poNem(emptyList(), "Dest"))
    }

    @Test fun vlastniVideaZProjektoru() {
        val k = java.nio.file.Files.createTempDirectory("uloziste").toFile()
        fun f(cesta: String, obsah: String = "x") = java.io.File(k, cesta).apply { parentFile!!.mkdirs(); writeText(obsah) }
        f("Movies/Pozadi/b.MP4"); f("Movies/Pozadi/A.mkv"); f("Movies/Pozadi/poznamky.txt"); f("Movies/Pozadi/.skryte.mp4"); f("Movies/Pozadi/prazdne.mp4", "")
        f("Movies/film.avi"); f("Android/data/x/cache.mp4"); f(".kos/y.mp4"); f("Download/jedno.webm"); f("a/b/c/d/e/hluboko.mp4")
        assertEquals(listOf("Download" to 1, "Movies/Pozadi" to 2), Vlastni.slozky(listOf(k)).map { it.cesta.removePrefix("$k/") to it.pocet })
        assertEquals(listOf("A.mkv", "b.MP4"), Vlastni.videa("$k/Movies/Pozadi").map { it.name })
        assertEquals(0, Vlastni.videa("").size + Vlastni.videa("$k/neni").size)
        assertEquals(listOf(1, 10, 2, 20, 3), Vlastni.prolozit(listOf(1, 2, 3), listOf(10, 20)))
        k.deleteRecursively()
    }

    @Test fun znacka4k() {
        fun f(media: String) = Plex.precti(JSONObject("""{"MediaContainer":{"Metadata":[{"ratingKey":"1","type":"movie","title":"F"$media}]}}""")).single().ve4k
        assertTrue(f(""","Media":[{"videoResolution":"1080"},{"videoResolution":"4k"}]"""))
        assertFalse(f(""","Media":[{"videoResolution":"1080"}]""")); assertFalse(f(""","Media":[{}]""")); assertFalse(f(""))
    }

    @Test fun serialJeNaPloseJednou() {
        fun d(k: Int, typ: String, serial: String, pole: String) = """{"ratingKey":"$k","type":"$typ","title":"T$k","$pole":"$serial"}"""
        val t = Plex.precti(JSONObject("""{"MediaContainer":{"Metadata":[${d(1, "episode", "50", "grandparentRatingKey")},${d(2, "episode", "50", "grandparentRatingKey")},${d(3, "season", "50", "parentRatingKey")},${d(4, "movie", "", "x")},${d(5, "movie", "", "x")},${d(6, "episode", "51", "grandparentRatingKey")}]}}"""))
        assertEquals(listOf("1", "4", "5", "6"), t.distinctBy { it.celek }.map { it.klic })
    }

    @Test fun radyZPlexu() {
        val r = Rada.seznam(org.json.JSONArray("""[{"druh":"knihovna","klic":"3","jmeno":"Pohádky"},{"druh":"knihovna","klic":"../x","jmeno":"Zlá"},{"druh":"nove","jmeno":"Novinky"},{"druh":"cizi","jmeno":"X"},{"druh":"nove","jmeno":" "},5]"""))
        assertEquals(listOf(Rada("knihovna", "3", "Pohádky"), Rada("nove", "", "Novinky")), r)
        assertEquals(listOf(Plex.Knihovna("1", "Filmy", true), Plex.Knihovna("2", "Seriály", false)), Plex.prectiKnihovny(JSONObject(
            """{"MediaContainer":{"Directory":[{"key":"1","type":"movie","title":"Filmy"},{"key":"2","type":"show","title":"Seriály"},{"key":"5","type":"artist","title":"Hudba"}]}}""")))
        assertEquals(emptyList<Plex.Knihovna>(), Plex.prectiKnihovny(JSONObject("""{"MediaContainer":{}}""")))
    }

    /** Fuki 18. 12.: „zvolit pořadí… popořadě, náhodně“. */
    @Test fun vlastniPoradiVidei() {
        val v = listOf("A", "B", "C", "D")
        assertEquals("bez vlastního pořadí zůstává, jak přišla", v, Kino.serad(v, emptyList()) { it })
        assertEquals(listOf("C", "A", "B", "D"), Kino.serad(v, listOf("C", "A", "B", "D")) { it })
        assertEquals("nové video jde na konec, smazané v pořadí nevadí", listOf("C", "A", "B", "D"), Kino.serad(v, listOf("C", "X", "A")) { it })
    }

    @Test fun poradiVideiNaPozadi() {
        val v = listOf("A", "B", "C", "D")
        assertEquals(listOf("B", "A"), listOf("A", "D").map { VideoPozadi.dalsi(v, it, false) })
        assertEquals("náhodně je to kterékoli jiné", listOf("B", "C", "D"), (0..2).map { k -> VideoPozadi.dalsi(v, "A", true) { k } })
        for (k in 0..2) assertNotEquals("totéž dvakrát za sebou nehraje", "C", VideoPozadi.dalsi(v, "C", true) { k })
        assertEquals("kostka mimo rozsah nic nerozbije", "D", VideoPozadi.dalsi(v, "A", true) { 99 })
        assertEquals("dvě videa se prostě střídají", "B", VideoPozadi.dalsi(listOf("A", "B"), "A", true) { 0 })
        assertEquals("po videu mimo seznam (pustil ho lístek) se začíná od prvního", "A", VideoPozadi.dalsi(v, "X", true) { 2 })
        assertEquals("A", VideoPozadi.dalsi(listOf("A"), "A", true)); assertNull(VideoPozadi.dalsi(emptyList<String>(), null, true))
    }

    /** Fuki 18. 12.: vybraný lístek natržený se slabou září místo silného rámečku, a nastavení, kde je výsledek hned vidět. */
    @Test fun podobaListku() {
        val p = Podoba()
        assertEquals("výchozí je natržený lístek se slabou září, ostatní ztlumené", Podoba(Podoba.NATRZENY_ZARE, 50, true, 0, 1), p)
        assertEquals("střední lístek je stejně velký jako dřív", Triple(276, 155, 26), Triple(p.sirka, p.vyska, p.mezera))
        assertEquals("natržený útržek potřebuje vlevo místo, rámeček ne", 16 to 0, p.vlevo to p.copy(vyber = Podoba.RAMECEK).vlevo)
        assertTrue(p.natrzeny); assertEquals(0.5f, p.sila, 0.001f); assertEquals(1.06f, p.zvetseni, 0.001f)
        assertEquals("natržený bez záře nesvítí, ať je síla jakákoli", 0f, p.copy(vyber = Podoba.NATRZENY, zare = 100).sila, 0.001f)
        p.copy(vyber = Podoba.RAMECEK, zare = 75).let { assertFalse(it.natrzeny); assertEquals(0.75f, it.sila, 0.001f); assertEquals("rámeček se zvětšuje jako dřív", 1.09f, it.zvetseni, 0.001f) }
        assertEquals(listOf(236 to 132, 276 to 155, 316 to 177), Podoba.VELIKOST.indices.map { p.copy(velikost = it).let { v -> v.sirka to v.vyska } })
        assertEquals("všechny tři způsoby výběru se nabízejí, každý jednou", setOf(Podoba.RAMECEK, Podoba.NATRZENY, Podoba.NATRZENY_ZARE), Podoba.VYBER.map { it.first }.toSet())
        assertEquals(4, Podoba.PRUH.size); assertTrue(p.zare in Podoba.ZARE)
        // Nesmysl v paměti projektoru plochu neshodí.
        assertEquals(Podoba(Podoba.NATRZENY_ZARE, 100, false, 0, 1), Podoba.platna(9, 400, false, -1, 7))
        assertEquals(Podoba(Podoba.RAMECEK, 0, true, 3, 2), Podoba.platna(Podoba.RAMECEK, -5, true, 3, 2))
    }

    /** Fuki 18. 12.: lístků je hodně. Vybral velké lístky a útržky, „ale když dojedu na ty malé, tak se zvětší a ty vlevo se zmenšují“. */
    @Test fun velkeListkyAUtrzky() {
        val p = Podoba()
        assertTrue(p.utrzky); assertEquals(82, p.utrzek)
        assertEquals("pět středních se vejde celých", listOf(1, 2, 4, 5), listOf(1, 2, 4, 5).map { p.velkych(it) })
        assertEquals("čím víc lístků, tím míň velkých, ale všechny jsou vidět", listOf(5, 4, 4, 3), listOf(6, 7, 8, 9).map { p.velkych(it) })
        assertEquals("dva velké zůstanou vždycky", 2, p.velkych(12))
        // Všechny lístky se s tolika velkými opravdu vejdou do pruhu.
        for (v in Podoba.VELIKOST.indices) for (n in 1..12) p.copy(velikost = v).let { q ->
            val k = q.velkych(n)
            val sirka = k * q.sirka + (n - k) * q.utrzek + (n - 1) * q.mezera
            assertTrue("$v $n: $k", k in minOf(2, n)..n)
            if (k > 2) assertTrue("$v $n: $sirka", sirka <= Podoba.MISTO - 68)
            if (k < n) assertTrue("$v $n: o jeden velký víc už se nevejde", sirka + q.sirka - q.utrzek > Podoba.MISTO - 68)
        }
        assertEquals("malých lístků se vejde víc celých", 6, p.copy(velikost = 0).velkych(6))
        // Kontrola GPT u #41: jedenáct a dvanáct velkých lístků se nevejde ani se dvěma celými. Pak se řada posouvá a ví se to.
        p.copy(velikost = 2).let { v ->
            assertEquals(listOf(2, 2), listOf(11, 12).map { v.velkych(it) })
            assertEquals(listOf(1768, 1891), listOf(11, 12).map { v.rada(it, 2) })
            assertEquals(listOf(true, false, false), listOf(10, 11, 12).map { v.vejdouSe(it) })
        }
        for (v in 0..1) for (n in 1..12) assertTrue("$v $n", p.copy(velikost = v).vejdouSe(n))
        assertFalse("bez útržků se devět středních nevejde", p.copy(utrzky = false).vejdouSe(9)); assertTrue(p.copy(utrzky = false).vejdouSe(5))
        assertEquals("bez útržků jsou velké všechny", 12, p.copy(utrzky = false).velkych(12))

        // Řada tří velkých mezi devíti: posune se, až když vybraný vyjede ven.
        assertEquals(listOf(0, 0, 0, 1, 2, 6), listOf(0, 1, 2, 3, 4, 8).runningFold(0) { od, i -> Podoba.okno(od, i, 3, 9) }.drop(1))
        assertEquals("cestou zpátky zůstává, dokud vybraný nevyjede vlevo", listOf(6, 6, 5, 0), listOf(7, 6, 5, 0).runningFold(6) { od, i -> Podoba.okno(od, i, 3, 9) }.drop(1))
        assertEquals("když ubude lístků, řada nezůstane za koncem", 1, Podoba.okno(6, 3, 3, 4))
        assertEquals(0, Podoba.okno(5, 2, 9, 4))
    }

    /** Kontrola GPT u #39: telefon uměl poslat dva lístky na stejný vstup HDMI, ovladač ho přitom přeskočí. */
    @Test fun novaDvojiceNaJednomVstupuHdmi() {
        val xbox = Listek("hdmi", "3", "Xbox", "xbox"); val jedna = Listek("hdmi", "1", "HDMI 1", "hdmi1"); val plex = Listek("app", "com.plexapp.android", "Plex", "plex")
        assertNull("každý vstup jednou", Listek.novaDvojice(listOf(xbox, jedna), listOf(jedna, xbox, plex)))
        assertEquals("Xbox přepnutý na obsazenou jedničku", "1", Listek.novaDvojice(listOf(xbox, jedna), listOf(xbox.copy(cil = "1"), jedna)))
        assertEquals("druhý lístek pro tentýž vstup", "3", Listek.novaDvojice(listOf(xbox), listOf(xbox, Listek("hdmi", "3", "HDMI 3", "hdmi3"))))
        assertNull("po uvolnění jedničky na ni Xbox smí", Listek.novaDvojice(listOf(xbox, jedna), listOf(xbox.copy(cil = "1"))))
        // Dvojice, která na ploše už je, se neodmítá: jinak by nešlo uložit nic jiného. Třetí lístek na tentýž vstup už ne.
        assertNull(Listek.novaDvojice(listOf(jedna, jedna), listOf(jedna, plex, jedna)))
        assertEquals("1", Listek.novaDvojice(listOf(jedna, jedna), listOf(jedna, jedna, jedna)))
        assertNull("stejný balíček aplikace dvakrát se netýká vstupů", Listek.novaDvojice(emptyList(), listOf(plex, plex)))
    }

    /** Kontrola GPT u #39, druhé kolo: projektor má jen HDMI 1 až 3, s obsazenou jedničkou i dvojkou šel Xbox na čtyřku. */
    @Test fun vstupHdmiSePrepinaJenMeziTremi() {
        val xbox = Listek("hdmi", "3", "Xbox", "xbox"); val jedna = Listek("hdmi", "1", "HDMI 1", "hdmi1"); val dva = Listek("hdmi", "2", "HDMI 2", "hdmi2"); val plex = Listek("app", "com.plexapp.android", "Plex", "plex")
        assertEquals(3, Listek.VSTUPU)
        assertNull("všechny tři vstupy obsazené, vpravo není kam", Listek.dalsiVstup(listOf(xbox, jedna, dva), 0, 1))
        assertNull("ani vlevo", Listek.dalsiVstup(listOf(xbox, jedna, dva), 0, -1))
        assertEquals("po uvolnění jedničky z trojky vpravo rovnou na jedničku", "1", Listek.dalsiVstup(listOf(xbox, dva), 0, 1))
        assertEquals("vlevo taky, dvojka je obsazená", "1", Listek.dalsiVstup(listOf(xbox, dva), 0, -1))
        assertEquals("sám na ploše: dokola 3 → 1 → 2 → 3", listOf("1", "2", "3"), generateSequence(xbox) { it.copy(cil = Listek.dalsiVstup(listOf(plex, it), 1, 1)!!) }.drop(1).take(3).map { it.cil }.toList())
        assertEquals("a zpátky 3 → 2 → 1 → 3", listOf("2", "1", "3"), generateSequence(xbox) { it.copy(cil = Listek.dalsiVstup(listOf(plex, it), 1, -1)!!) }.drop(1).take(3).map { it.cil }.toList())
        // Starý lístek se čtyřkou: vpravo jde od jedničky, vlevo od trojky, obsazené přeskočí. Čtyřku nikdy nevrátí.
        val ctyri = Listek("hdmi", "4", "HDMI 4")
        assertEquals("1", Listek.dalsiVstup(listOf(ctyri), 0, 1)); assertEquals("3", Listek.dalsiVstup(listOf(ctyri), 0, -1))
        assertEquals("2", Listek.dalsiVstup(listOf(ctyri, jedna), 0, 1)); assertEquals("2", Listek.dalsiVstup(listOf(ctyri, xbox), 0, -1))
        assertNull(Listek.dalsiVstup(listOf(ctyri, jedna, dva, xbox), 0, 1))
        for (l in listOf(listOf(xbox), listOf(ctyri), listOf(jedna, dva), listOf(ctyri, jedna))) for (o in listOf(-1, 1)) assertTrue("$l $o", Listek.dalsiVstup(l, 0, o) in listOf("1", "2", "3"))

        // Uložení z telefonu: nová čtyřka neprojde, stará zůstat smí a jde opravit.
        assertEquals("4", Listek.novyNeznamyVstup(listOf(xbox), listOf(xbox.copy(cil = "4"))))
        assertEquals("4", Listek.novyNeznamyVstup(listOf(xbox, ctyri), listOf(xbox.copy(cil = "4"), ctyri)))
        assertNull("starý lístek se čtyřkou beze změny", Listek.novyNeznamyVstup(listOf(xbox, ctyri), listOf(ctyri, xbox, plex)))
        assertNull("a po opravě", Listek.novyNeznamyVstup(listOf(xbox, ctyri), listOf(xbox, ctyri.copy(cil = "2"))))
        assertNull(Listek.novyNeznamyVstup(emptyList(), listOf(jedna, dva, xbox, plex)))
        assertEquals("starý lístek se čtyřkou se při čtení neztratí", listOf(ctyri), Listek.seznam(JSONArray("""[{"druh":"hdmi","cil":"4","jmeno":"HDMI 4"}]""")))
    }

    @Test fun nesmyslnyListekSePreskoci() {
        val l = Listek.seznam(JSONArray("""[{"druh":"hdmi","cil":"9","jmeno":"x"},{"druh":"smaz","jmeno":"y"},{"druh":"app","cil":"a.b","jmeno":" "},5,{"druh":"hdmi","cil":"3","jmeno":"Xbox","obrazek":"xbox"}]"""))
        assertEquals(listOf(Listek("hdmi", "3", "Xbox", "xbox")), l)
    }

    private fun cas(r: Int, m: Int, d: Int, h: Int = 12, min: Int = 0) = GregorianCalendar(praha).apply { clear(); set(r, m - 1, d, h, min) }

    @Test fun konecFilmu() {
        val h = 3_600_000L
        assertEquals("skončí ve 22:45", Plex.skonci(2 * h, cas(2026, 12, 17, 20, 45)))
        assertEquals("skončí v 0:05", Plex.skonci(h + h / 12, cas(2026, 12, 17, 23, 0)))
        assertEquals("skončí v 19:30", Plex.skonci(h, cas(2026, 12, 17, 18, 30))); assertEquals("skončí ve 2:00", Plex.skonci(h, cas(2026, 12, 18, 1, 0)))
        val t = Plex.precti(JSONObject("""{"MediaContainer":{"Metadata":[{"ratingKey":"1","type":"movie","title":"A","duration":7200000,"viewOffset":3600000},{"ratingKey":"2","type":"movie","title":"B"},{"ratingKey":"3","type":"season","title":"C","parentTitle":"C","duration":5000}]}}"""))
        assertEquals(listOf(h, 0L, 0L), t.map { it.doKonce })
    }

    @Test fun vanocniObdobiAOdpocet() {
        assertEquals(listOf(false, true, true, true, false), listOf(cas(2026, 11, 30), cas(2026, 12, 1), cas(2026, 12, 31), cas(2027, 1, 6), cas(2027, 1, 7)).map { Vanoce.jsou(it) })
        assertTrue(Obdobi.z("06-01/08-31")!!.obsahuje(cas(2026, 7, 1))); assertFalse(Obdobi.z("06-01/08-31")!!.obsahuje(cas(2026, 12, 1)))
        assertEquals("Do Štědrého dne zbývá 7 dní", Vanoce.veta(cas(2026, 12, 17))); assertEquals("Do Štědrého dne zbývají 2 dny", Vanoce.veta(cas(2026, 12, 22)))
        assertEquals("Zítra je Štědrý den", Vanoce.veta(cas(2026, 12, 23))); assertEquals("Dnes je Štědrý den", Vanoce.veta(cas(2026, 12, 24)))
        assertEquals("Veselé Vánoce", Vanoce.veta(cas(2026, 12, 25)))
        assertNull(Vanoce.veta(cas(2026, 12, 27))); assertNull(Vanoce.veta(cas(2027, 1, 2))); assertNull(Vanoce.veta(cas(2026, 11, 30)))
    }

    @Test fun vanocniFilmy() {
        for (n in listOf("Gremlins", "Sám doma", "Sám doma 2: Ztracen v New Yorku", "Láska nebeská", "Vánoční koleda", "Polární expres", "Mrazík", "Grinch", "Elf", "S čerty nejsou žerty", "Anděl Páně 2", "Tři oříšky pro Popelku")) assertTrue(n, Vanoce.film(n))
        assertTrue("původní název", Vanoce.film("Cokoli", "Home Alone"))
        for (n in listOf("Gremlins 2: The New Batch", "Gremlins 2", "Elfové", "Samotář", "Samet", "Láska", "Pán prstenů", "")) assertFalse(n, Vanoce.film(n))
        val v = Plex.vyberVanocni(JSONArray("""[{"ratingKey":"1","type":"movie","title":"Sám doma","duration":60000,"Role":[{"tag":"x"}],"Media":[{"videoResolution":"4k","Part":[{"file":"/cesta"}]}]},{"ratingKey":"2","title":"Jiný"}]"""))
        assertEquals(1, v.size); assertFalse(v[0].has("Role")); assertFalse("$v".contains("cesta")); assertTrue(Plex.precti(JSONObject().put("MediaContainer", JSONObject().put("Metadata", JSONArray(v))))[0].ve4k)
    }

    @Test fun obdobiVNastaveni() {
        assertEquals(mapOf("Zima" to "12-01/01-06"), Vyber.obdobi(JSONObject("""{"obdobi":{"Zima":"12-01/01-06"}}""")))
        assertEquals(emptyMap<String, String>(), Vyber.obdobi(JSONObject("{}")))
        for (s in listOf("""{"obdobi":[]}""", """{"obdobi":{"a":1}}""", """{"obdobi":{"a":"13-01/01-06"}}""", """{"obdobi":{"a":"zima"}}""")) assertThrows(IllegalArgumentException::class.java) { Vyber.obdobi(JSONObject(s)) }
    }

    @Test fun kalendarZDomacihoPanelu() {
        val t = """{"dny":[{"datum":"2026-12-17","svatek":["Daniel"],"udalosti":[{"cas":"","nazev":"Úklid"},{"cas":"07:30","nazev":"Škola"},{"cas":"17:00","nazev":"Trénink"}]},
            {"datum":"2026-12-18","svatek":["Adam","Eva"],"udalosti":[{"cas":"9:15","nazev":"Zubař"}]}]}"""
        Dnes.den(t, cas(2026, 12, 17)).let { assertEquals(listOf("Úklid", "Trénink"), it.udalosti.map { u -> u.nazev }); assertEquals("17:00", it.udalosti[1].cas); assertEquals("Svátek má Daniel", it.svatek); assertEquals(listOf("9:15"), it.zitra.map { u -> u.cas }) }
        Dnes.den(t, cas(2026, 12, 18)).let { assertEquals("Svátek mají Adam a Eva", it.svatek); assertEquals("Dnes už nic", it.prazdno); assertTrue(it.zitra.isEmpty()) }
        assertEquals("stará odpověď není prázdný den", "Kalendář teď neodpovídá", Dnes.den(t, cas(2026, 12, 20)).prazdno)
    }

    private fun film(n: Int, nazev: String = "Vánoce $n") = Titul("$n", nazev, "", "", "", "", 0f)

    @Test fun plexNaJineAdrese() {
        val r = listOf(Rada("rozkoukane", "", "Rozkoukané"), Rada("vanoce", "", "Vánoční filmy"), Rada("nove", "", "Nové"))
        for (vanocni in listOf(listOf(film(9)), emptyList())) {
            var server = "A"
            var hledal = 0
            val nacti = { x: Rada -> if (x.druh == "vanoce") (if (server == "A") vanocni else emptyList()) else if (server == "A") null else listOf(film(1, server)) }
            val t = Plex.sNahradnim(r, nacti) { hledal++; server = "B"; true }
            assertEquals("uložená vánoční řada nesmí výpadek zakrýt", 1, hledal)
            assertEquals(listOf("B", null, "B"), t.map { it.second?.firstOrNull()?.nazev })
        }
        var hledal = 0
        Plex.sNahradnim(r, { if (it.druh == "nove") listOf(film(1)) else null }) { hledal++; true }
        assertEquals("jedna řada stačí, server žije", 0, hledal)
        val stare = listOf(r[0] to listOf(film(5)))
        val ted = listOf<Pair<Rada, List<Titul>?>>(r[0] to null, r[2] to listOf(film(1)))
        assertEquals(listOf("5", "1"), Plex.sloucit(ted, stare, true).map { it.second[0].klic })
        assertEquals("plakáty z jiného serveru pryč", listOf("1"), Plex.sloucit(ted, stare, false).map { it.second[0].klic })
    }

    @Test fun velkaKnihovnaCela() {
        fun stranka(od: Int, kolik: Int, vsech: Int, celkem: Boolean = true) = JSONObject().put("MediaContainer", JSONObject().apply {
            if (celkem) put("totalSize", vsech).put("offset", od)
            put("Metadata", JSONArray((od until minOf(vsech, od + kolik)).map { JSONObject().put("ratingKey", "$it").put("title", if (it == vsech - 1) "Sám doma" else "Film $it") }))
        })
        var dotazu = 0
        assertEquals("poslední film z 6001", listOf("6000"), Plex.projdi { od -> dotazu++; stranka(od, 200, 6001) }.map { it.getString("ratingKey") })
        assertEquals(31, dotazu)
        assertEquals("server posílá kratší stránky", 1, Plex.projdi { stranka(it, 50, 420) }.size)
        assertEquals("bez totalSize", 1, Plex.projdi { stranka(it, 50, 420, false) }.size)
        assertEquals("server na stránky nedbá", 1, Plex.projdi { stranka(0, 999, 420, false) }.size)
        assertEquals("prázdná knihovna", 0, Plex.projdi { stranka(0, 200, 0) }.size)
        assertThrows("konec dřív", java.io.IOException::class.java) { Plex.projdi { od -> if (od >= 200) stranka(420, 200, 420).also { it.getJSONObject("MediaContainer").put("offset", od) } else stranka(od, 200, 420) } }
        val zamlci = { o: JSONObject -> o.apply { getJSONObject("MediaContainer").remove("totalSize") } }
        assertThrows("druhá stránka prázdná a bez počtu", java.io.IOException::class.java) { Plex.projdi { od -> if (od == 0) stranka(0, 200, 420) else JSONObject("""{"MediaContainer":{"size":0}}""") } }
        assertThrows("druhá stránka stejná a bez počtu", java.io.IOException::class.java) { Plex.projdi { od -> if (od == 0) stranka(0, 200, 420) else zamlci(stranka(0, 200, 420)).also { it.getJSONObject("MediaContainer").remove("offset") } } }
        assertEquals("počet jen na první stránce", 1, Plex.projdi { od -> stranka(od, 200, 420).let { if (od == 0) it else zamlci(it) } }.size)
        assertThrows("pořád první stránka", java.io.IOException::class.java) { Plex.projdi { stranka(0, 200, 420) } }
    }

    @Test fun vadnyKalendarSeNeulozi() {
        val ted = cas(2026, 12, 17)
        val json = """{"dny":[{"datum":"2026-12-17","svatek":[],"udalosti":[{"cas":"","nazev":"Úklid"}]}]}"""
        val ical = ical("UID:a\r\nSUMMARY:Kroužek\r\nDTSTART:20261217T170000")
        Dnes.over(json, ted); Dnes.over(ical, ted); Dnes.over("BEGIN:VCALENDAR\r\nEND:VCALENDAR\r\n", ted)
        Dnes.over("BEGIN:VCALENDAR\nBEGIN:VTIMEZONE\nBEGIN:STANDARD\nEND:STANDARD\nEND:VTIMEZONE\nBEGIN:VEVENT\nSUMMARY:dlouhý\n  název\nDTSTART:20261217T170000\nBEGIN:VALARM\nEND:VALARM\nEND:VEVENT\nEND:VCALENDAR\n", ted)
        for (s in listOf("""{"dny":[null]}""", """{"dny":[]}""", "{}", "", "<html>", json.dropLast(3), json.replace("12-17", "12-10"), json.replace(""""Úklid"""", "null"), json.replace(""""cas":""""", """"cas":5"""), json.replace("[{\"cas\"", "[null,{\"cas\""),
            "BEGIN:VCALENDAR\nEND:VEVENT\nBEGIN:VEVENT\nEND:VCALENDAR", "BEGIN:VCALENDAR2\nEND:VCALENDAR2", "BEGIN:VCALENDAR\nBEGIN:VEVENT\nEND:VCALENDAR\nEND:VEVENT", "BEGIN:VCALENDAR\nBEGIN:VEVENT\nBEGIN:VEVENT\nEND:VEVENT\nEND:VEVENT\nEND:VCALENDAR",
            "BEGIN:VCALENDAR\nBEGIN:VEVENT\nSUMMARY:bez začátku\nEND:VEVENT\nEND:VCALENDAR", "$ical<html>", "BEGIN:VCALENDAR", ical.substringBefore("END:VEVENT"), ical.replace("END:VCALENDAR", ""), ical.replace("END:VEVENT\r\n", ""))) assertThrows(s, Exception::class.java) { Dnes.over(s, ted) }
    }

    @Test fun stihnuDoCasu() {
        val h = 3_600_000L
        val ted = 1_000_000 * h + 7 * 60_000
        assertEquals("za dvě hodiny na celou čtvrthodinu", 1_000_002 * h + 15 * 60_000, Stihnu.navrh(ted))
        assertEquals("nejdřív za půl hodiny", 1_000_000 * h + 45 * 60_000, Stihnu.posun(Stihnu.navrh(ted), -5 * h, ted))
        assertTrue(Stihnu.posun(Stihnu.navrh(ted), 50 * h, ted) <= ted + 12 * h)
        val t = film(1).copy(doKonce = 90 * 60_000)
        assertTrue(Stihnu.vejdeSe(t, ted + 90 * 60_000, ted)); assertFalse(Stihnu.vejdeSe(t, ted + 90 * 60_000 - 1, ted))
        assertFalse("bez délky se nehádá", Stihnu.vejdeSe(film(2), ted + 9 * h, ted))
        assertEquals(listOf("Vejde se 1 film", "Vejdou se 3 filmy", "Vejde se 12 filmů"), listOf(1, 3, 12).map(Stihnu::kolik))
    }

    @Test fun radaStihnuNezakryjeVypadek() {
        var hledal = 0
        val r = listOf(Rada.STIHNU, Rada("nove", "", "Nové"))
        Plex.sNahradnim(r, { if (it.druh == "stihnu") emptyList() else null }) { hledal++; false }
        assertEquals(1, hledal)
        assertTrue("samotná karta s časem na plochu nepatří", Plex.sloucit(listOf(r[0] to emptyList(), r[1] to null), emptyList(), true).isEmpty())
        assertEquals("s filmy zůstane i prázdná", 2, Plex.sloucit(listOf(r[0] to emptyList(), r[1] to listOf(film(1))), emptyList(), true).size)
        // Nic rozkoukaného není výpadek. A karta, která už na ploše je, při výpadku nezmizí.
        val dve = listOf(Rada("rozkoukane", "", "Rozkoukané"), Rada.STIHNU)
        val bezFilmu = Plex.sloucit(listOf(dve[0] to emptyList(), dve[1] to emptyList()), emptyList(), true)
        assertEquals(listOf("stihnu"), bezFilmu.map { it.first.druh })
        assertEquals(listOf("stihnu"), Plex.sloucit(listOf(dve[0] to null, dve[1] to null), bezFilmu, true).map { it.first.druh })
        assertTrue("u jiného účtu ano", Plex.sloucit(listOf(dve[0] to null, dve[1] to null), bezFilmu, false).isEmpty())
        // Kdo jinou řadu nechce, o kartu s časem nepřijde: bez času, po jeho vypršení, ani při výpadku.
        val sama = listOf(Rada.STIHNU)
        hledal = 0
        assertEquals(1, Plex.sloucit(Plex.sNahradnim(sama, { emptyList() }) { hledal++; true }, emptyList(), true).size)
        assertEquals("bez času se server nehledá", 0, hledal)
        assertEquals(1, Plex.sloucit(Plex.sNahradnim(sama, { null }) { hledal++; false }, emptyList(), true).size)
        assertEquals("s časem a bez odpovědi ano", 1, hledal)
        assertEquals("v prosinci taky", listOf("stihnu"), Plex.sloucit(listOf(Rada("vanoce", "", "Vánoční filmy") to emptyList(), r[0] to emptyList()), emptyList(), true).map { it.first.druh })
        assertEquals(listOf("stihnu", "nove"), Rada.seznam(JSONArray(r.map { it.json() } + r[0].json())).map { it.druh })
    }

    @Test fun ceskyZvukAHdr() {
        fun z(stopy: String) = Plex.prectiZnacky(JSONObject("""{"Media":[{"Part":[{"Stream":[{"streamType":1},$stopy]}]}]}"""))!!
        for (s in listOf(""""languageCode":"cze"""", """"languageCode":"ces"""", """"languageTag":"cs"""", """"languageTag":"cs-CZ"""", """"title":"CZ Dabing 5.1"""", """"languageCode":"und","title":"Český dabing"""")) assertTrue(s, z("""{"streamType":2,$s}""").cz)
        for (s in listOf(""""languageCode":"eng"""", """"languageCode":"slo","title":"Slovak"""", """"title":"DTS 5.1"""", """"languageCode":"eng","title":"CZ komentář" """)) assertFalse(s, z("""{"streamType":2,$s}""").cz)
        assertFalse("české titulky nejsou zvuk", z("""{"streamType":3,"languageCode":"cze"}""").cz)
        for (s in listOf(""""colorTrc":"smpte2084"""", """"colorTrc":"arib-std-b67"""", """"DOVIPresent":true""", """"DOVIPresent":1""")) assertTrue(s, z("""{"streamType":1,$s}""").hdr)
        assertFalse(z("""{"streamType":1,"colorTrc":"bt709"}""").hdr)
        assertEquals("seriál soubor nemá", Znacky(false, false), Plex.prectiZnacky(JSONObject("""{"type":"show"}""")))
        for (x in listOf("{}", """{"type":"movie","Media":[{"Part":[{}]}]}""", """{"type":"movie","Media":[{"Part":[{"Stream":[]}]}]}""")) assertNull("bez stop se neví: $x", Plex.prectiZnacky(JSONObject(x)))
    }

    @Test fun dalsiDilSerie() {
        fun f(k: Int, videl: Int = 0, od: Int = 0) = """{"ratingKey":"$k","title":"Díl $k","viewCount":$videl,"viewOffset":$od}"""
        fun dal(klic: String, vararg f: String) = Plex.dalsiDil(JSONArray("[${f.joinToString(",")}]"), klic)?.getString("ratingKey")
        assertEquals("2", dal("1", f(1, 1), f(2), f(3))); assertEquals("už viděný přeskočí", "4", dal("1", f(1, 2), f(2, 1), f(3, 1), f(4)))
        assertNull("předchozí nevnucuje", dal("3", f(1), f(2), f(3, 1))); assertEquals("rozkoukaný už v řadě je", "3", dal("1", f(1, 1), f(2, 0, 500), f(3)))
        assertNull(dal("9", f(1, 1), f(2)))
        assertEquals(listOf("12" to "Série", "34" to "B"), Plex.kolekce(JSONObject("""{"Collection":[{"id":5,"filter":"collection=12","tag":"Série"},{"id":34,"tag":"B"},{"tag":"bez čísla"}]}""")))
        val rozkoukane = listOf(film(1).copy(naposledy = 300), film(2).copy(naposledy = 100))
        assertEquals(listOf("1", "7", "2"), Plex.vlozDalsi(rozkoukane, listOf(film(7).copy(naposledy = 200))).map { it.klic })
        assertEquals(listOf("1", "2", "7"), Plex.vlozDalsi(rozkoukane, listOf(film(7).copy(naposledy = 50), film(2).copy(naposledy = 900))).map { it.klic })
    }

    /** Nález z kontroly PR #21: velikost stránky není velikost kolekce. */
    @Test fun serieSeCteCela() {
        fun kolekce(celkem: Int, strana: Int) = { od: Int -> JSONObject().put("MediaContainer", JSONObject().put("totalSize", celkem).put("offset", od).put("Metadata", JSONArray((od until minOf(od + strana, celkem)).map { JSONObject().put("ratingKey", "$it") }))) }
        assertNull("téma, ne série", Plex.serie(kolekce(100, 10)))
        assertEquals(3, Plex.serie(kolekce(3, 2))!!.length()); assertEquals(20, Plex.serie(kolekce(20, 50))!!.length())
        assertNull(Plex.serie(kolekce(1, 50))); assertNull(Plex.serie(kolekce(21, 50)))
        assertThrows("nedočtená kolekce není malá série", java.io.IOException::class.java) { Plex.serie { od -> kolekce(3, 2)(if (od == 0) 0 else 9).also { it.getJSONObject("MediaContainer").put("offset", od) } } }
    }

    @Test fun zvukAObrazDokola() {
        assertEquals(40, PlynulyPrehravac.rozdil(1_040, 1_000, 8_000)); assertEquals("zvuk už je v dalším kole", 50, PlynulyPrehravac.rozdil(20, 7_970, 8_000))
        assertEquals("obraz už je v dalším kole", -50, PlynulyPrehravac.rozdil(7_970, 20, 8_000)); assertEquals("délka se neví", 300, PlynulyPrehravac.rozdil(400, 100, 0))
    }
}
