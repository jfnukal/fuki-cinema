package cz.fuki.kino

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress

/** Naše další aplikace v projektoru: číslo verze a dotaz na poslední vydání, který nestojí žádný dotaz na API GitHubu. */
class NaseTest {
    private lateinit var server: HttpServer
    private lateinit var web: String
    private val dotazy = mutableListOf<String>()
    private var kam: String? = null
    private var kod = 302

    @Before fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        web = "http://127.0.0.1:${server.address.port}"
        server.createContext("/") { v ->
            dotazy += "${v.requestMethod} ${v.requestURI.path}"
            // Cíl přesměrování nesmí nikdo navštívit: jde jen o adresu.
            kam?.let { v.responseHeaders.add("Location", it) }
            v.sendResponseHeaders(if (v.requestURI.path.endsWith("/releases/latest")) kod else 500, -1)
            v.close()
        }
        server.start()
    }
    @After fun stop() = server.stop(0)

    @Test fun cisloVerze() {
        assertEquals(55, Nase.cislo("0.20.1-fuki55"))
        assertEquals(55, Nase.cislo("https://github.com/jfnukal/TitulkyCZ_Fuki/releases/tag/v0.20.1-fuki55"))
        assertEquals("zkušební vydání má číslo taky", 53, Nase.cislo("v0.20.1-fuki53-zkouska"))
        // Bez čísla (repozitář bez vydání pošle jen na seznam, původní aplikace číslo nemá) se neohlásí nic.
        for (v in listOf(null, "", "0.20.1", "https://github.com/jfnukal/TitulkyCZ_Fuki/releases")) assertEquals("$v", 0, Nase.cislo(v))
    }

    @Test fun kdyJeNova() {
        fun s(mam: Int, vydana: Int) = Nase.Stav(Nase.TITULKY, mam, vydana)
        assertTrue(s(53, 55).nova); assertEquals("fuki53 → fuki55", s(53, 55).popis)
        // Stejná, starší (zkušební verze napřed) nebo nezjištěná nic nenabízí.
        for (v in listOf(55, 54, 0)) { assertFalse("$v", s(55, v).nova); assertEquals("fuki55", s(55, v).popis) }
    }

    @Test fun posledniVydaniBezApi() {
        val sit = Sit(KORENY)
        val adresa = Zdroj(web).posledni(Nase.TITULKY.repo)
        kam = "$web/jfnukal/TitulkyCZ_Fuki/releases/tag/v0.20.1-fuki55"
        assertEquals(55, Nase.cislo(sit.kam(adresa)))
        assertEquals("jediný dotaz, bez těla a bez cesty na cíl", listOf("HEAD /jfnukal/TitulkyCZ_Fuki/releases/latest"), dotazy)
        // Stránka, která nikam neposílá, a stránka, která není.
        kam = null; kod = 200
        assertNull(sit.kam(adresa))
        kod = 404
        try { sit.kam(adresa); throw AssertionError("má selhat") } catch (e: NenalezenoException) { /* správně */ }
    }

    @Test fun instalacniSoubor() {
        val otisk = "a".repeat(64)
        fun soubor(jmeno: String, digest: String? = "sha256:$otisk", stav: String = "uploaded") = org.json.JSONObject().put("name", jmeno).put("state", stav)
            .put("size", 85_000_000L).put("browser_download_url", "https://priklad.test/$jmeno").apply { if (digest != null) put("digest", digest) }
        fun vydani(znacka: String, vararg s: org.json.JSONObject) = org.json.JSONObject().put("tag_name", znacka).put("assets", org.json.JSONArray(s.toList()))
        val b = Nase.balik(vydani("v0.20.1-fuki56", soubor("poznamky.txt"), soubor("TitulkyCZ_Fuki_0.20.1-fuki56.apk")))!!
        assertEquals(56, b.cislo); assertEquals(85_000_000L, b.velikost); assertEquals(otisk, b.sha256); assertEquals("https://priklad.test/TitulkyCZ_Fuki_0.20.1-fuki56.apk", b.url)
        // Bez otisku, nedonahraný, bez čísla verze, žádný nebo dva instalační soubory: neinstaluje se nic.
        assertNull(Nase.balik(vydani("v0.20.1-fuki56", soubor("a.apk", digest = null))))
        assertNull(Nase.balik(vydani("v0.20.1-fuki56", soubor("a.apk", stav = "starter"))))
        assertNull(Nase.balik(vydani("v0.20.1", soubor("a.apk"))))
        assertNull(Nase.balik(vydani("v0.20.1-fuki56")))
        assertNull(Nase.balik(vydani("v0.20.1-fuki56", soubor("a.apk"), soubor("b.apk"))))
        assertNull(Nase.balik(org.json.JSONObject()))
    }

    @Test fun adresaVydaniSeSoubory() = assertEquals("https://api.github.com/repos/jfnukal/TitulkyCZ_Fuki/releases/latest", Zdroj().posledniVydani(Nase.TITULKY.repo))

    @Test fun ostraAdresa() = assertEquals("https://github.com/jfnukal/TitulkyCZ_Fuki/releases/latest", Zdroj().posledni(Nase.TITULKY.repo))

    companion object { private val KORENY = File("src/main/res/raw/koreny.pem").readText() }
}
