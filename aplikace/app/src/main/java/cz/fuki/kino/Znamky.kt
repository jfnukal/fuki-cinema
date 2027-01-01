package cz.fuki.kino

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/**
 * Malé značky vedle hodin: něco přibylo a stojí za to se podívat. Nic neotevírají a ovladačem se na ně nechodí.
 * Další druh = řádek v [Druh], podmínka v [co] a tvar ve [Znamka].
 */
object Znamky {
    enum class Druh(val popis: String) { VERZE("nová verze"), TITULKY("nová verze titulků"), VZKAZ("nový vzkaz"), NAKUP("přibylo v nákupu") }

    /** Co už člověk viděl. [nakup] null = ještě nic, pak se první stav jen zapamatuje a neohlásí. */
    class Videl(val vzkaz: Long, val nakup: Set<String>?, val zbyva: Int)

    /** Zkoušky dosazují, co má u hodin svítit. Na síť se pak nesahá. */
    @Volatile internal var zdroj: ((Context) -> List<Druh>)? = null

    /** Co panel naposledy odpověděl, pro větu u lístku Doma. Null = neodpověděl nebo není připojený. */
    @Volatile internal var doma: Doma.Stav? = null

    private fun pamet(c: Context) = c.getSharedPreferences("znamky", Context.MODE_PRIVATE)

    /** Co je nového proti tomu, co už člověk viděl. Výpadek panelu ([doma] null) nic neohlásí. [titulky] = naše aplikace titulků má venku novější verzi. */
    fun co(verze: Int, mam: Int, doma: Doma.Stav?, videl: Videl, titulky: Boolean = false): List<Druh> = listOfNotNull(
        Druh.VERZE.takeIf { verze > mam },
        Druh.TITULKY.takeIf { titulky },
        Druh.VZKAZ.takeIf { doma != null && doma.vzkazy.any { it.kdy > videl.vzkaz } },
        Druh.NAKUP.takeIf { doma != null && videl.nakup != null && pribylo(doma, videl.nakup, maxOf(videl.zbyva, videl.nakup.size)) })

    /**
     * Panel posílá jen začátek seznamu a celkový počet. Když byl seznam minule zkrácený, nový název nic nedokazuje:
     * stačí jednu položku škrtnout a na její místo se posune další. Pak rozhoduje jen to, že počet vzrostl.
     */
    private fun pribylo(doma: Doma.Stav, videl: Set<String>, pocet: Int) =
        doma.zbyva > pocet || (pocet <= videl.size && doma.nakup.any { it !in videl })

    private fun videl(c: Context) = pamet(c).let { Videl(it.getLong("vzkaz", 0), it.getStringSet("nakup", null), it.getInt("zbyva", 0)) }

    /** Člověk má stav z panelu před očima (obrazovka Doma), nebo ho aplikace vidí poprvé. */
    fun videl(c: Context, s: Doma.Stav) {
        pamet(c).edit().putLong("vzkaz", maxOf(pamet(c).getLong("vzkaz", 0), s.vzkazy.maxOfOrNull { it.kdy } ?: 0))
            .putStringSet("nakup", s.nakup.toSet()).putInt("zbyva", s.zbyva).apply()
    }

    /** Číslo nejnovější vydané verze. Zapisuje ho hodinová kontrola a nastavení, plocha se na GitHub sama neptá. */
    fun verze(c: Context, cislo: Int) = pamet(c).edit().putInt("verze", cislo).apply()

    /** Poslední zapsané číslo vydané verze Kina, 0 = neznámé. */
    fun vydana(c: Context) = pamet(c).getInt("verze", 0)

    /** Ptá se domácího panelu, nevolat z hlavního vlákna. Co se nepovede, to se neohlásí. */
    fun zjisti(c: Context): List<Druh> {
        zdroj?.let { return it(c) }
        val doma = if (Doma.pripojeno(c)) try { Doma.nacti(c) } catch (e: java.io.IOException) { null } else null
        this.doma = doma
        if (doma != null && pamet(c).getStringSet("nakup", null) == null) videl(c, doma)
        return co(pamet(c).getInt("verze", 0), BuildConfig.VERSION_CODE, doma, videl(c), Nase.stav(c).any { it.a === Nase.TITULKY && it.nova })
    }
}

/** Jedna značka. Kreslí se čarou, na Androidu 6 nejsou obrázková písmena, na která by se dalo spolehnout. */
class Znamka(c: Context, private val druh: Znamky.Druh, barva: Int) : View(c) {
    private val cara = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = barva; setShadowLayer(6f, 0f, 2f, 0xC0000000.toInt()) }
    private val tvar = Path()

    init { contentDescription = druh.popis; setLayerType(LAYER_TYPE_SOFTWARE, null) }

    override fun onDraw(k: Canvas) {
        // Tvar je v mřížce 24 × 24.
        val m = width / 24f
        cara.strokeWidth = 2f * m
        fun cesta(vararg b: Float) { tvar.moveTo(b[0] * m, b[1] * m); for (n in 2 until b.size step 2) tvar.lineTo(b[n] * m, b[n + 1] * m) }
        tvar.reset()
        when (druh) {
            // Šipka dolů do misky: ke stažení je nová verze.
            Znamky.Druh.VERZE -> { cesta(12f, 3f, 12f, 15f); cesta(7f, 10f, 12f, 15f, 17f, 10f); cesta(4f, 20f, 20f, 20f) }
            // Bublina titulku se šipkou dolů: novou verzi má aplikace titulků.
            Znamky.Druh.TITULKY -> { cesta(3f, 4f, 21f, 4f, 21f, 16f, 12f, 16f, 8f, 20f, 8f, 16f, 3f, 16f, 3f, 4f); cesta(12f, 6.5f, 12f, 13f); cesta(9f, 10f, 12f, 13f, 15f, 10f) }
            // Obálka.
            Znamky.Druh.VZKAZ -> { cesta(3f, 6f, 21f, 6f, 21f, 18f, 3f, 18f, 3f, 6f, 12f, 13f, 21f, 6f) }
            // Nákupní vozík.
            Znamky.Druh.NAKUP -> { cesta(2f, 4f, 5f, 4f, 8f, 15f, 19f, 15f, 21f, 7f, 6f, 7f); tvar.addCircle(9.5f * m, 19.5f * m, 1.2f * m, Path.Direction.CW); tvar.addCircle(17.5f * m, 19.5f * m, 1.2f * m, Path.Direction.CW) }
        }
        k.drawPath(tvar, cara)
    }
}
