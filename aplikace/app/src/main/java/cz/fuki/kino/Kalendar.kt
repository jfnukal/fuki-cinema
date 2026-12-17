package cz.fuki.kino

import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

/** Událost na jeden den. [minuta] od půlnoci, null = celý den. */
data class Udalost(val nazev: String, val minuta: Int?) {
    val cas get() = minuta?.let { "%d:%02d".format(it / 60, it % 60) } ?: ""
}

/**
 * Události ze sdíleného kalendáře (odkaz iCal). Umí běžná opakování: denně, týdně, měsíčně a ročně,
 * s koncem, počtem, vynechanými a přesunutými termíny. Čemu nerozumí, to přeskočí.
 */
object Kalendar {
    /** Den jako pořadové číslo od 1. 1. 1970. Počítá se s ním jednoduše a nezáleží na letním čase. */
    private data class Cas(val den: Int, val minuta: Int?)
    private class Zaznam(val uid: String, val nazev: String, val od: Cas, val doDne: Int, val pravidlo: Map<String, String>?, val vynechat: Set<Int>, val misto: Int?, val zruseno: Boolean)

    fun den(c: Calendar) = den(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))

    fun udalosti(ical: String, den: Int, pasmo: TimeZone = TimeZone.getDefault()): List<Udalost> {
        val vse = precti(ical, pasmo)
        // Přesunutý termín nahrazuje ten původní v řadě.
        val presunute = vse.filter { it.misto != null }.groupBy { it.uid }.mapValues { (_, v) -> v.map { it.misto!! }.toSet() }
        return vse.filter { !it.zruseno }.mapNotNull { z ->
            val delka = z.doDne - z.od.den
            val zacatek = if (z.pravidlo == null) z.od.den.takeIf { den in it..it + delka }
                else (den downTo den - delka).firstOrNull { it !in z.vynechat && it !in presunute[z.uid].orEmpty() && kona(z, it, pasmo) }
            zacatek?.let { Udalost(z.nazev, if (it == den) z.od.minuta else null) }
        }.distinct().sortedWith(compareBy({ it.minuta ?: -1 }, { it.nazev }))
    }

    /** Začátky a konce musí sedět i v pořadí, aspoň jedna z událostí musí jít přečíst. Prázdný kalendář je v pořádku. */
    fun cely(ical: String): Boolean {
        val otevrene = ArrayList<String>()
        var udalosti = 0
        for (radek in radky(ical.trimEnd())) when {
            radek.startsWith("BEGIN:") -> {
                val co = radek.substring(6)
                if (otevrene.isEmpty() != (co == "VCALENDAR")) return false
                if (co == "VEVENT") { if (otevrene.size != 1) return false; udalosti++ }
                otevrene += co
            }
            otevrene.isEmpty() -> return false
            radek.startsWith("END:") -> if (otevrene.removeAt(otevrene.size - 1) != radek.substring(4)) return false
        }
        return otevrene.isEmpty() && ical.isNotBlank() && (udalosti == 0 || precti(ical, TimeZone.getDefault()).isNotEmpty())
    }

    /** Dlouhé řádky jsou zalomené a pokračují mezerou. */
    private fun radky(ical: String) = ical.replace("\r\n", "\n").replace(Regex("\n[ \t]"), "").split("\n")

    private fun kona(z: Zaznam, den: Int, pasmo: TimeZone): Boolean {
        val p = z.pravidlo!!
        if (den < z.od.den || !sedi(z, den)) return false
        p["UNTIL"]?.let {
            val konec = datum(it, pasmo, pasmo) ?: return false
            if (den > konec.den || den == konec.den && (z.od.minuta ?: 0) > (konec.minuta ?: MAX)) return false
        }
        val pocet = p["COUNT"]?.toIntOrNull() ?: return true
        // Počet se odpočítává od začátku řady, vynechané termíny se počítají taky.
        var kolikaty = 0
        for (d in z.od.den..den) if (sedi(z, d)) { kolikaty++; if (kolikaty > pocet) return false }
        return true
    }

    private fun sedi(z: Zaznam, den: Int): Boolean {
        val p = z.pravidlo!!
        val krok = (p["INTERVAL"]?.toIntOrNull() ?: 1).coerceAtLeast(1)
        val (r, m, d) = rozloz(den)
        val (r0, m0, d0) = rozloz(z.od.den)
        val dny = p["BYDAY"]?.split(",")
        val mesice = p["BYMONTH"]?.split(",")?.mapNotNull { it.toIntOrNull() }
        if (mesice != null && m !in mesice) return false
        fun vMesici(): Boolean {
            val posledni = dnuVMesici(r, m)
            val dnyMesice = p["BYMONTHDAY"]?.split(",")?.mapNotNull { it.toIntOrNull() }
            if (dnyMesice != null && d !in dnyMesice && d - posledni - 1 !in dnyMesice) return false
            if (dny != null) return dny.any { b ->
                val n = b.dropLast(2).toIntOrNull() ?: 0
                DNY.indexOf(b.takeLast(2)) == denVTydnu(den) && (n == 0 || n == (d - 1) / 7 + 1 || n == -((posledni - d) / 7 + 1))
            }
            return dnyMesice != null || d == d0
        }
        // BYSETPOS, BYWEEKNO a podobně v rodinném kalendáři nebývají. Raději neukázat než ukázat ve špatný den.
        if (p.keys.any { it in NEUMIM }) return false
        return when (p["FREQ"]) {
            "DAILY" -> (den - z.od.den) % krok == 0 && (dny == null || DNY[denVTydnu(den)] in dny)
            "WEEKLY" -> (dny?.contains(DNY[denVTydnu(den)]) ?: (denVTydnu(den) == denVTydnu(z.od.den))) &&
                (pondeli(den) - pondeli(z.od.den)) / 7 % krok == 0
            "MONTHLY" -> ((r - r0) * 12 + m - m0) % krok == 0 && vMesici()
            "YEARLY" -> (r - r0) % krok == 0 && (mesice != null || m == m0) && vMesici()
            else -> false
        }
    }

    private const val MAX = 24 * 60
    private val DNY = listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")
    private val NEUMIM = setOf("BYSETPOS", "BYWEEKNO", "BYYEARDAY", "BYHOUR", "BYMINUTE", "BYSECOND")

    private fun precti(ical: String, pasmo: TimeZone): List<Zaznam> {
        val v = ArrayList<Zaznam>()
        var pole: HashMap<String, Pair<String, String>>? = null
        val vynechat = HashSet<Int>()
        var vnoreno = 0
        for (radek in radky(ical)) {
            when {
                radek == "BEGIN:VEVENT" -> { pole = HashMap(); vynechat.clear(); vnoreno = 0 }
                pole == null -> Unit
                radek == "END:VEVENT" -> { zaznam(pole, vynechat.toSet(), pasmo)?.let { v += it }; pole = null }
                radek.startsWith("BEGIN:") -> vnoreno++
                radek.startsWith("END:") -> vnoreno--
                vnoreno == 0 -> {
                    val i = dvojtecka(radek)
                    if (i > 0) {
                        val hlava = radek.substring(0, i)
                        val jmeno = hlava.substringBefore(';').uppercase()
                        val parametry = hlava.substringAfter(';', "")
                        val hodnota = radek.substring(i + 1)
                        if (jmeno == "EXDATE") hodnota.split(",").forEach { h -> datum(h, zona(parametry, pasmo), pasmo)?.let { vynechat += it.den } }
                        else pole[jmeno] = parametry to hodnota
                    }
                }
            }
        }
        return v
    }

    /** Dvojtečka uvnitř uvozovek hodnotu neodděluje. */
    private fun dvojtecka(r: String): Int {
        var uvozovky = false
        for ((i, z) in r.withIndex()) { if (z == '"') uvozovky = !uvozovky else if (z == ':' && !uvozovky) return i }
        return -1
    }

    private fun zaznam(p: Map<String, Pair<String, String>>, vynechat: Set<Int>, pasmo: TimeZone): Zaznam? {
        fun cas(k: String) = p[k]?.let { (par, h) -> datum(h, zona(par, pasmo), pasmo) }
        val od = cas("DTSTART") ?: return null
        val konec = cas("DTEND")
        // Konec je první okamžik po události: celý den do půlnoci i akce do 0:00 končí už předchozí den.
        val doDne = when {
            konec == null -> od.den
            konec.minuta == null || konec.minuta == 0 -> maxOf(od.den, konec.den - 1)
            else -> maxOf(od.den, konec.den)
        }
        val pravidlo = p["RRULE"]?.second?.split(";")?.associate { it.substringBefore('=').uppercase() to it.substringAfter('=', "").uppercase() }
        return Zaznam(p["UID"]?.second ?: "", text(p["SUMMARY"]?.second ?: "(bez názvu)"), od, doDne, pravidlo, vynechat,
            cas("RECURRENCE-ID")?.den, p["STATUS"]?.second == "CANCELLED")
    }

    private fun text(s: String) = s.replace(Regex("\\\\([nN,;\\\\])")) { if (it.groupValues[1].lowercase() == "n") " " else it.groupValues[1] }.trim()

    private fun zona(parametry: String, jinak: TimeZone): TimeZone {
        val id = Regex("TZID=\"?([^\";]+)").find(parametry)?.groupValues?.get(1) ?: return jinak
        val t = TimeZone.getTimeZone(id)
        // Neznámé jméno vrátí Java jako GMT. Pak je pravděpodobnější místní čas.
        return if (t.id == "GMT" && id !in setOf("GMT", "UTC", "Etc/UTC", "Etc/GMT")) jinak else t
    }

    private val DATUM = Regex("^(\\d{4})(\\d{2})(\\d{2})(T(\\d{2})(\\d{2})\\d{2}(Z)?)?$")

    private fun datum(s: String, zdroj: TimeZone, cil: TimeZone): Cas? {
        val g = DATUM.find(s.trim())?.groupValues ?: return null
        val (r, m, d) = listOf(g[1].toInt(), g[2].toInt(), g[3].toInt())
        if (g[4].isEmpty()) return Cas(den(r, m, d), null)
        val k = GregorianCalendar(if (g[7] == "Z") TimeZone.getTimeZone("UTC") else zdroj).apply { clear(); set(r, m - 1, d, g[5].toInt(), g[6].toInt()) }
        val u = GregorianCalendar(cil).apply { timeInMillis = k.timeInMillis }
        return Cas(den(u), u.get(Calendar.HOUR_OF_DAY) * 60 + u.get(Calendar.MINUTE))
    }

    /** Převod data na číslo dne a zpět (běžný kalendář, bez časových pásem). */
    internal fun den(rok: Int, mesic: Int, d: Int): Int {
        val r = if (mesic <= 2) rok - 1 else rok
        val e = r.floorDiv(400)
        val y = r - e * 400
        return e * 146097 + y * 365 + y / 4 - y / 100 + (153 * (mesic + (if (mesic > 2) -3 else 9)) + 2) / 5 + d - 1 - 719468
    }

    internal fun rozloz(den: Int): Triple<Int, Int, Int> {
        val z = den + 719468
        val e = z.floorDiv(146097)
        val a = z - e * 146097
        val y = (a - a / 1460 + a / 36524 - a / 146096) / 365
        val b = a - (365 * y + y / 4 - y / 100)
        val m = (5 * b + 2) / 153
        val mesic = if (m < 10) m + 3 else m - 9
        return Triple(y + e * 400 + (if (mesic <= 2) 1 else 0), mesic, b - (153 * m + 2) / 5 + 1)
    }

    private fun dnuVMesici(r: Int, m: Int) = if (m == 12) 31 else den(r, m + 1, 1) - den(r, m, 1)
    /** 0 = pondělí. */
    private fun denVTydnu(den: Int) = (den + 3).mod(7)
    private fun pondeli(den: Int) = den - denVTydnu(den)
}
