package cz.fuki.kino

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONException

/**
 * Co přibylo v nových verzích (Fuki 20. 12.: „přidáme novinky po každé verzi“). Záznamy jsou v souboru
 * `assets/novinky.json`, nejnovější první, a píšou se s každou změnou, kterou Fuki na projektoru uvidí.
 *
 * Po aktualizaci se na ploše jednou ukáže, co je nového, a jakékoli tlačítko to zavře. Celý seznam je v Nastavení →
 * Aktualizace a telefon. Číslo verze v záznamu není: to dostane aplikace až při sestavení, záznam vzniká dřív.
 */
object Novinky {
    class Zaznam(val cislo: Int, val kdy: String, val co: List<String>)

    /** Kolik řádků se vejde na kartu na ploše. Zbytek je v nastavení. */
    const val NA_KARTE = 7
    private const val VIDEL = "videl"

    /** Zkoušky dosazují vlastní záznamy a to, jestli aplikace přišla aktualizací. */
    @Volatile internal var zdroj: (() -> List<Zaznam>)? = null
    @Volatile internal var aktualizovano: ((Context) -> Boolean)? = null

    /** Záznamy od nejnovějšího. Co nejde přečíst, se přeskočí: novinky nesmějí aplikaci shodit. */
    fun rozbor(text: String): List<Zaznam> {
        val pole = try { JSONArray(text) } catch (e: JSONException) { return emptyList() }
        return (0 until pole.length()).mapNotNull { i ->
            val o = pole.optJSONObject(i) ?: return@mapNotNull null
            val co = o.optJSONArray("co")?.let { r -> (0 until r.length()).map { r.optString(it).trim() }.filter { it.isNotEmpty() } }.orEmpty()
            val cislo = o.optInt("cislo", 0)
            if (cislo <= 0 || co.isEmpty()) null else Zaznam(cislo, o.optString("kdy").trim(), co)
        }.distinctBy { it.cislo }.sortedByDescending { it.cislo }
    }

    fun vse(c: Context): List<Zaznam> = zdroj?.invoke() ?: try { rozbor(c.assets.open("novinky.json").bufferedReader().use { it.readText() }) } catch (e: Exception) { emptyList() }

    /** Záznamy novější než ten, který člověk naposledy viděl. */
    fun nove(vse: List<Zaznam>, videl: Int): List<Zaznam> = vse.filter { it.cislo > videl }

    /**
     * Odkud začít, když se ještě neví, co člověk viděl. Kdo aplikaci právě nainstaloval, nevidí nic: všechno je pro něj
     * nové. Kdo ji měl a přišla mu verze, která novinky poprvé umí, uvidí jen poslední záznam.
     */
    fun zacatek(nejnovejsi: Int, aktualizace: Boolean) = if (aktualizace) nejnovejsi - 1 else nejnovejsi

    private fun pamet(c: Context) = c.getSharedPreferences("novinky", Context.MODE_PRIVATE)

    private fun prislaAktualizaci(c: Context): Boolean = aktualizovano?.invoke(c) ?: try {
        c.packageManager.getPackageInfo(c.packageName, 0).let { it.lastUpdateTime > it.firstInstallTime }
    } catch (e: Exception) { false }

    /** Co člověk ještě neviděl. Prázdné = nic nového. */
    fun neprectene(c: Context): List<Zaznam> {
        val vse = vse(c)
        val nej = vse.firstOrNull()?.cislo ?: return emptyList()
        val p = pamet(c)
        if (!p.contains(VIDEL)) p.edit().putInt(VIDEL, zacatek(nej, prislaAktualizaci(c))).apply()
        return nove(vse, p.getInt(VIDEL, nej))
    }

    fun precteno(c: Context) { vse(c).firstOrNull()?.let { pamet(c).edit().putInt(VIDEL, it.cislo).apply() } }

    /**
     * Karta přes plochu. Plocha pod ní ztmavne, ať se dá číst i přes světlé video. Kliknutí kamkoli (myš, dotyk) ji
     * zavře přes [zavri] a dál neprojde: bez toho by spustilo lístek, který je pod ní.
     */
    fun karta(c: Context, v: Vzhled, nove: List<Zaznam>, zavri: () -> Unit): View = FrameLayout(c).apply {
        setBackgroundColor(0xB8000000.toInt())
        setOnClickListener { zavri() }
        val radky = nove.flatMap { it.co }
        addView(LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = v.px(28).toFloat(); setColor(Vzhled.KARTA); setStroke(v.px(2), 0xFF3A4553.toInt()) }
            setPadding(v.px(64), v.px(48), v.px(64), v.px(48))
            fun pod(nad: Int) = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(nad) }
            addView(v.text(28, Vzhled.DATUM, co = "Verze ${BuildConfig.VERSION_NAME}"))
            addView(v.text(64, tucne = true, co = "Co je nového"), pod(6))
            for ((i, r) in radky.take(NA_KARTE).withIndex()) addView(v.text(30, co = "•  $r").apply { setLineSpacing(0f, 1.25f) }, pod(if (i == 0) 30 else 16))
            if (radky.size > NA_KARTE) addView(v.text(30, Vzhled.TLUMENA, co = "a další"), pod(16))
            addView(v.text(24, Vzhled.TLUMENA, co = "Zavřeš jakýmkoli tlačítkem. Najdeš to i v Nastavení → Aktualizace a telefon → Novinky."), pod(36))
        }, FrameLayout.LayoutParams(v.px(1180), WRAP_CONTENT, Gravity.CENTER))
    }
}
