package cz.fuki.kino

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Environment
import java.io.File

/**
 * Videa, která si Fuki nahrál do projektoru sám. Aplikace je jen čte: nekopíruje, nemaže a nikam neposílá.
 * Složku vybírá v telefonu, protože v úložišti bývají i celé filmy a ty na pozadí nepatří.
 */
object Vlastni {
    data class Slozka(val cesta: String, val pocet: Int)

    private val PRIPONY = setOf("mp4", "m4v", "mkv", "webm", "mov")
    private const val HLOUBKA = 4
    private const val NEJVYS_SLOZEK = 1_500

    fun povoleno(c: Context) = c.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /** Vnitřní úložiště a připojené disky. */
    private fun koreny(): List<File> = listOf(Environment.getExternalStorageDirectory()) +
        File("/storage").listFiles().orEmpty().filter { it.name !in setOf("emulated", "self") && it.canRead() }

    fun slozky(koreny: List<File> = koreny()): List<Slozka> {
        val fronta = ArrayDeque(koreny.map { it to 0 })
        val v = ArrayList<Slozka>()
        var proslych = 0
        while (fronta.isNotEmpty() && proslych++ < NEJVYS_SLOZEK) {
            val (s, hloubka) = fronta.removeFirst()
            videa(s.path).size.let { if (it > 0) v += Slozka(s.path, it) }
            if (hloubka < HLOUBKA) s.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") && !(hloubka == 0 && it.name == "Android") }
                .sortedBy { it.name.lowercase() }.forEach { fronta += it to hloubka + 1 }
        }
        return v.distinctBy { File(it.cesta).canonicalPath }.take(40)
    }

    /** Prázdný seznam i tehdy, když složka zmizela nebo ji projektor nepustí. */
    fun videa(slozka: String): List<File> = if (slozka.isEmpty()) emptyList() else File(slozka).listFiles().orEmpty()
        .filter { it.isFile && !it.name.startsWith(".") && it.extension.lowercase() in PRIPONY && it.length() > 0 }
        .sortedBy { it.name.lowercase() }.take(60)

    /** Cesta tak, jak jí rozumí člověk: „Movies/Pozadí“. */
    fun jmeno(cesta: String) = cesta.replace(Regex("^/storage/(emulated/0/?)?"), "").ifEmpty { "Hlavní složka" }

    /** Střídavě z obou seznamů, ať se vlastní a ostatní videa promíchají. */
    internal fun <T> prolozit(a: List<T>, b: List<T>): List<T> = (0 until maxOf(a.size, b.size)).flatMap { listOfNotNull(a.getOrNull(it), b.getOrNull(it)) }
}
