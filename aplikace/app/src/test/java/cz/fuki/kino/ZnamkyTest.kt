package cz.fuki.kino

import cz.fuki.kino.Znamky.Druh.NAKUP
import cz.fuki.kino.Znamky.Druh.VERZE
import cz.fuki.kino.Znamky.Druh.VZKAZ
import org.junit.Assert.assertEquals
import org.junit.Test

/** Značky u hodin: co se má rozsvítit proti tomu, co už člověk viděl. */
class ZnamkyTest {
    private fun doma(vzkazy: List<Long> = emptyList(), nakup: List<String> = emptyList(), zbyva: Int = nakup.size) =
        Doma.Stav(vzkazy.map { Doma.Vzkaz("Máma", "Kup chleba", it) }, zbyva, nakup, "", "", 0)
    private fun videl(vzkaz: Long = 0, nakup: Set<String>? = emptySet(), zbyva: Int = nakup?.size ?: 0) = Znamky.Videl(vzkaz, nakup, zbyva)

    @Test fun novaVerze() {
        assertEquals(listOf(VERZE), Znamky.co(166, 165, null, videl()))
        // Stejná, starší nebo neznámá (0) verze nic nerozsvítí.
        for (v in listOf(165, 164, 0)) assertEquals("$v", emptyList<Znamky.Druh>(), Znamky.co(v, 165, null, videl()))
    }

    @Test fun novyVzkaz() {
        assertEquals(listOf(VZKAZ), Znamky.co(0, 165, doma(vzkazy = listOf(500, 2_000)), videl(vzkaz = 1_000)))
        assertEquals("všechny už viděl", emptyList<Znamky.Druh>(), Znamky.co(0, 165, doma(vzkazy = listOf(500, 1_000)), videl(vzkaz = 1_000)))
        // Vzkaz bez času (0) se za nový nepočítá, jinak by značka svítila pořád.
        assertEquals(emptyList<Znamky.Druh>(), Znamky.co(0, 165, doma(vzkazy = listOf(0)), videl()))
    }

    @Test fun pribyloVNakupu() {
        assertEquals(listOf(NAKUP), Znamky.co(0, 165, doma(nakup = listOf("Mléko", "Máslo")), videl(nakup = setOf("Mléko"))))
        assertEquals("nic nepřibylo", emptyList<Znamky.Druh>(), Znamky.co(0, 165, doma(nakup = listOf("Mléko")), videl(nakup = setOf("Mléko", "Chleba"))))
        // Panel posílá jen začátek seznamu. Co přibylo za ním, pozná se podle počtu.
        assertEquals(listOf(NAKUP), Znamky.co(0, 165, doma(nakup = listOf("Mléko"), zbyva = 14), videl(nakup = setOf("Mléko"), zbyva = 13)))
        assertEquals(emptyList<Znamky.Druh>(), Znamky.co(0, 165, doma(nakup = listOf("Mléko"), zbyva = 13), videl(nakup = setOf("Mléko"), zbyva = 13)))
        // Ještě nic neviděl: první stav se jen zapamatuje.
        assertEquals(emptyList<Znamky.Druh>(), Znamky.co(0, 165, doma(nakup = listOf("Mléko")), videl(nakup = null)))
    }

    @Test fun vypadekPaneluNicNeohlasi() {
        assertEquals(emptyList<Znamky.Druh>(), Znamky.co(0, 165, null, videl(vzkaz = 0, nakup = emptySet())))
        assertEquals("všechno naráz, v pevném pořadí", listOf(VERZE, VZKAZ, NAKUP), Znamky.co(200, 165, doma(listOf(9), listOf("Rohlíky")), videl()))
    }
}
