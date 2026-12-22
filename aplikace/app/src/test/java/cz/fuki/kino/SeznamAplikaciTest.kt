package cz.fuki.kino

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

/** Výběr aplikací pro lístek Aplikace: co je první, co pod tím a co vůbec. */
class SeznamAplikaciTest {
    private val vse = listOf("Alza", "Bombuj", "Cukr", "Drak", "Email").map { Spousteni.Aplikace("cz.${it.lowercase()}", it) }
    private fun jmena(a: List<Spousteni.Aplikace>) = a.joinToString("") { it.jmeno.take(1) }
    private fun rozdel(hlavni: List<String>, skryte: Set<String>) = SeznamAplikaci.rozdel(vse, hlavni, skryte).let { listOf(jmena(it.hlavni), jmena(it.ostatni), jmena(it.skryte)) }

    @Test fun bezVyberuJeVsechnoJakoDriv() = assertEquals(listOf("", "ABCDE", ""), rozdel(emptyList(), emptySet()))

    @Test fun hlavniVeSvemPoradiASkryteNikde() {
        assertEquals(listOf("DA", "CE", "B"), rozdel(listOf("cz.drak", "cz.alza"), setOf("cz.bombuj")))
        // Odinstalovaná aplikace nevadí, nová (Email) je mezi ostatními. Dvojí zápis se nezdvojí.
        assertEquals(listOf("D", "ABCE", ""), rozdel(listOf("cz.neni", "cz.drak", "cz.drak"), setOf("cz.taky.neni")))
        assertEquals("hlavní i skrytá = raději ukázat", listOf("B", "ACDE", ""), rozdel(listOf("cz.bombuj"), setOf("cz.bombuj")))
    }

    @Test fun posunPreskociOdinstalovanou() {
        val h = listOf("a", "neni", "b", "c"); val jsou = setOf("a", "b", "c")
        assertEquals("jeden stisk = o jedno viditelné místo", listOf("b", "neni", "a", "c"), SeznamAplikaci.posun(h, "b", -1, jsou))
        assertEquals(listOf("a", "neni", "c", "b"), SeznamAplikaci.posun(h, "b", 1, jsou))
        assertNull("první už dopředu nejde", SeznamAplikaci.posun(h, "a", -1, jsou))
        assertNull("poslední dozadu taky ne", SeznamAplikaci.posun(h, "c", 1, jsou))
        assertNull("není mezi hlavními", SeznamAplikaci.posun(h, "x", 1, jsou))
    }

    @Test fun zarazeniMeziHlavni() {
        assertEquals("nová jde na konec", listOf("a", "b"), SeznamAplikaci.zaraz(listOf("a"), "b", true))
        assertEquals("podruhé se nepohne", listOf("a", "b"), SeznamAplikaci.zaraz(listOf("a", "b"), "a", true))
        assertEquals(listOf("b"), SeznamAplikaci.zaraz(listOf("a", "b"), "a", false))
    }

    /** Lístek Doma uložený verzí do 0.192 obrázek neměl. Vlastní jméno mu zůstane, jen dostane ikonu. */
    @Test fun ulozenyListekDomaDostaneIkonu() {
        val stare = """[{"druh":"doma","cil":"","jmeno":"Doma","obrazek":""},{"druh":"doma","cil":"","jmeno":"Panel"},{"druh":"app","cil":"cz.x","jmeno":"X","obrazek":""}]"""
        assertEquals(listOf(Doma.LISTEK, Listek("doma", "", "Panel", "doma"), Listek("app", "cz.x", "X", "")), Listek.seznam(JSONArray(stare)))
        assertEquals("doma", Doma.LISTEK.obrazek)
    }
}
