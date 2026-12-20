package cz.fuki.kino

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Novinky po nové verzi: soubor se záznamy a co z něj člověk uvidí. */
class NovinkyTest {
    /** Soubor, který jde do aplikace. Kdo do něj přidá záznam špatně, dozví se to tady, ne až na projektoru. */
    @Test fun souborSNovinkamiJeVPoradku() {
        val text = File("src/main/assets/novinky.json").readText()
        val z = Novinky.rozbor(text)
        assertTrue("aspoň jeden záznam", z.isNotEmpty())
        assertEquals("žádný záznam se nezahodil (chybí číslo, řádky, nebo je číslo dvakrát)", org.json.JSONArray(text).length(), z.size)
        assertEquals("v souboru jsou od nejnovějšího a čísla jdou po jedné", (z.size downTo 1).toList(), (0 until z.size).map { org.json.JSONArray(text).getJSONObject(it).getInt("cislo") })
        for (x in z) {
            assertTrue("záznam ${x.cislo} má datum", Regex("""\d{1,2}\. \d{1,2}\. \d{4}""").matches(x.kdy))
            assertTrue("záznam ${x.cislo} má 1 až 5 řádků", x.co.size in 1..5)
            for (r in x.co) {
                assertTrue("řádek se vejde na kartu: $r", r.length in 10..110)
                assertFalse("pro Fukiho, ne pro programátora: $r", Regex("""PR ?#|\bissue\b|#\d+|\.kt\b|commit""", RegexOption.IGNORE_CASE).containsMatchIn(r))
            }
        }
    }

    @Test fun rozborSnesePokazenySoubor() {
        assertEquals(emptyList<Novinky.Zaznam>(), Novinky.rozbor(""))
        assertEquals(emptyList<Novinky.Zaznam>(), Novinky.rozbor("{}"))
        val z = Novinky.rozbor("""[{"cislo":2,"kdy":" 1. 1. 2027 ","co":["  A  ","",7]}, "nic", {"cislo":0,"co":["x"]}, {"cislo":3,"co":[]}, {"cislo":5,"co":["E"]}, {"cislo":2,"co":["podruhé"]}]""")
        assertEquals(listOf(5, 2), z.map { it.cislo })
        assertEquals("1. 1. 2027", z[1].kdy); assertEquals(listOf("A", "7"), z[1].co); assertEquals("", z[0].kdy)
    }

    @Test fun coJeNove() {
        val vse = listOf(5, 4, 3).map { Novinky.Zaznam(it, "", listOf("$it")) }
        assertEquals(listOf(5, 4), Novinky.nove(vse, 3).map { it.cislo })
        assertEquals(emptyList<Int>(), Novinky.nove(vse, 5).map { it.cislo })
        assertEquals("kdo má novější paměť než soubor, nevidí nic", emptyList<Int>(), Novinky.nove(vse, 9).map { it.cislo })
        // Čistá instalace nevidí nic, aktualizace na první verzi s novinkami jen poslední záznam.
        assertEquals(emptyList<Int>(), Novinky.nove(vse, Novinky.zacatek(5, aktualizace = false)).map { it.cislo })
        assertEquals(listOf(5), Novinky.nove(vse, Novinky.zacatek(5, aktualizace = true)).map { it.cislo })
    }
}
