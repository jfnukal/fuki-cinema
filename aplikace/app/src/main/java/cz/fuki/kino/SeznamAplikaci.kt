package cz.fuki.kino

/**
 * Co a v jakém pořadí ukáže lístek Aplikace (Fuki 22. 12.: „Aplikace bych si rád zvolil, které chci vidět primárně,
 * které vůbec“). Hlavní jsou první v ručním pořadí, ostatní pod nimi podle abecedy, skryté v seznamu nejsou.
 * Nová aplikace je vždycky mezi ostatními, ať se neztratí.
 */
internal data class SeznamAplikaci(val hlavni: List<Spousteni.Aplikace>, val ostatni: List<Spousteni.Aplikace>, val skryte: List<Spousteni.Aplikace>) {
    /** Pořadí je i pořadí při přepínání: první OK aplikaci dá dopředu, teprve druhé ji schová. */
    enum class Kde(val popis: String) { OSTATNI("mezi ostatními"), HLAVNI("mezi hlavními"), SKRYTA("nikde, je skrytá") }

    fun kde(balicek: String): Kde = when {
        hlavni.any { it.balicek == balicek } -> Kde.HLAVNI
        skryte.any { it.balicek == balicek } -> Kde.SKRYTA
        else -> Kde.OSTATNI
    }

    companion object {
        /** Kdyby byla aplikace uložená jako hlavní i skrytá, platí hlavní: raději ukázat, než schovat. */
        fun rozdel(vse: List<Spousteni.Aplikace>, hlavni: List<String>, skryte: Set<String>): SeznamAplikaci {
            val h = hlavni.distinct().mapNotNull { b -> vse.firstOrNull { it.balicek == b } }
            val zbytek = vse - h.toSet()
            return SeznamAplikaci(h, zbytek.filter { it.balicek !in skryte }, zbytek.filter { it.balicek in skryte })
        }

        /** Nově hlavní jde na konec hlavních. */
        fun presun(volby: Volby, balicek: String, kam: Kde) {
            volby.aplikaceHlavni = zaraz(volby.aplikaceHlavni, balicek, kam == Kde.HLAVNI)
            volby.aplikaceSkryte = if (kam == Kde.SKRYTA) volby.aplikaceSkryte + balicek else volby.aplikaceSkryte - balicek
        }

        fun zaraz(hlavni: List<String>, balicek: String, je: Boolean): List<String> = when {
            !je -> hlavni - balicek
            balicek in hlavni -> hlavni
            else -> hlavni + balicek
        }

        /**
         * Posune hlavní aplikaci o místo dopředu ([o] = -1) nebo dozadu (1). [jsou] = co je v projektoru: odinstalovaná
         * aplikace v pořadí zůstává, ale místo, které není vidět, by jinak spolklo stisk. Null = dál už to nejde.
         */
        fun posun(hlavni: List<String>, balicek: String, o: Int, jsou: Set<String>): List<String>? {
            val videt = hlavni.distinct().filter { it in jsou }
            val i = videt.indexOf(balicek)
            val soused = videt.getOrNull(i + o)
            if (i < 0 || soused == null) return null
            return hlavni.distinct().map { if (it == balicek) soused else if (it == soused) balicek else it }
        }
    }
}
