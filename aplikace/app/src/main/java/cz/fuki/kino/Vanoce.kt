package cz.fuki.kino

import java.text.Normalizer
import java.util.Calendar

/** Od 1. prosince do Tří králů: odpočet, řada vánočních filmů z Plexu a videa, která mají v nastaveni.json období. */
object Vanoce {
    private val OBDOBI = Obdobi(1201, 106)

    /** Zkoušky si tu nastaví svoje datum. */
    @Volatile internal var dnes: () -> Calendar = { Calendar.getInstance() }

    fun jsou(c: Calendar = dnes()) = OBDOBI.obsahuje(c)

    /** Věta pod počasí, null = není co odpočítávat. */
    fun veta(c: Calendar = dnes()): String? {
        if (c.get(Calendar.MONTH) != Calendar.DECEMBER) return null
        return when (val d = c.get(Calendar.DAY_OF_MONTH)) {
            in 1..22 -> (24 - d).let { if (it < 5) "Do Štědrého dne zbývají $it dny" else "Do Štědrého dne zbývá $it dní" }
            23 -> "Zítra je Štědrý den"
            24 -> "Dnes je Štědrý den"
            25, 26 -> "Veselé Vánoce"
            else -> null
        }
    }

    private val SLOVA = Regex("vanoc|vianoc|christmas|xmas|santa claus|stedry den|stedry vecer|jezisek")
    /** Stačí začátek názvu, ať se chytí i druhé díly. */
    private val ZACATKY = listOf("sam doma", "home alone", "laska nebeska", "love actually", "polarni expres", "the polar express", "grinch", "jak grinch", "how the grinch",
        "rolnicky kam se podivas", "jingle all the way", "tri orisky pro popelku", "andel pane", "s certy nejsou zerty", "zly santa", "bad santa", "krampus",
        "zazrak v new yorku", "miracle on 34th street", "it s a wonderful life", "santa je usak", "princ a vecernice", "pysna princezna", "byl jednou jeden kral")
    private val PRESNE = setOf("mrazik", "morozko", "pelisky", "klaus", "elf", "the holiday", "gremlins", "smrtonosna past", "smrtonosna past 2", "die hard", "die hard 2", "the santa clause", "last christmas")

    private fun klic(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").replace(Regex("[^a-z0-9]+"), " ").trim()

    fun film(vararg nazvy: String) = nazvy.filter { it.isNotEmpty() }.map(::klic).any { n -> SLOVA.containsMatchIn(n) || n in PRESNE || ZACATKY.any { n == it || n.startsWith("$it ") } }
}

/** Část roku, třeba 1201 až 106 (1. 12. až 6. 1.). Smí jít přes Nový rok. */
data class Obdobi(val od: Int, val po: Int) {
    fun obsahuje(c: Calendar): Boolean {
        val d = (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)
        return if (od <= po) d in od..po else d >= od || d <= po
    }

    companion object {
        private val TVAR = Regex("(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])/(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])")
        /** „12-01/01-06“ */
        fun z(text: String): Obdobi? = TVAR.matchEntire(text)?.destructured?.let { (a, b, c, d) -> Obdobi((a + b).toInt(), (c + d).toInt()) }
    }
}
