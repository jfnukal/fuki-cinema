package cz.fuki.kino

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import kotlin.math.roundToInt

/**
 * Vzhled plochy „Promítání“ (Fuki 1. 1. 2027): jméno vybraného lístku přes půl plátna, pod ním, co v něm zrovna je,
 * a barva podle videa. Pruh s lístky zůstává, jaký byl. Vypíná se v Nastavení → Vzhled plochy, viz [Volby.promitani].
 */
internal object Promitani {
    /** Barva světla ve videu. Videu, které tu není, patří jantarová jako lístkům. */
    private val BARVY = mapOf("Kinosal" to 0xFFFFB35C.toInt(), "Tunel" to 0xFF6DFF93.toInt(), "Dest" to 0xFF5FE0D6.toInt(),
        "Krb" to 0xFFFF8659.toInt(), "Zima" to 0xFFFFD98C.toInt(), "More" to 0xFFA9C9FF.toInt())

    fun barva(video: String?): Int = BARVY[video] ?: Vzhled.JANTAR

    /**
     * Rozmazaný obrázek videa pod kartu Dnes. Živé video se v Androidu 6 rozmazat nedá a vytahovat z něj snímek by
     * přehrávači sebralo dekodér, proto je u každého videa maličký hotový (assets/sceny). Null = karta zůstane tmavá.
     */
    fun obrazek(c: Context, video: String?): Bitmap? = if (video == null || video !in BARVY) null else try {
        c.assets.open("sceny/$video.jpg").use(BitmapFactory::decodeStream)
    } catch (e: java.io.IOException) { null }

    /** [hlavni] je věta pod velkým jménem, [vedle] drobný dodatek za ní. Prázdné = není co říct. */
    data class Veta(val hlavni: String = "", val vedle: String = "")

    /** Co plocha ví. Co chybí, to se neřekne. */
    class Data(val rozkoukane: Titul? = null, val nove: Titul? = null, val stanice: String = "", val porad: Pair<String, String> = "" to "",
               val doma: Doma.Stav? = null, val aplikace: List<String> = emptyList(), val teploty: List<Teploty.Udaj> = emptyList())

    /** Jen to, co je opravdu zjištěné. Aplikace, o které nic nevíme, má prostě jen jméno. */
    fun veta(l: Listek, d: Data, ted: Long): Veta = when {
        l.druh == "app" && Spousteni.poPodrzeni(l) == "plex" -> when {
            d.rozkoukane != null -> Veta("Rozkoukané: ${d.rozkoukane.nazev}", if (d.rozkoukane.doKonce > 0) "zbývá ${(d.rozkoukane.doKonce + 59_999) / 60_000} min" else "")
            d.nove != null -> Veta("Nově přidané: ${d.nove.nazev}")
            else -> Veta()
        }
        l.druh == "hdmi" -> Veta(if (Vyber.klic(l.jmeno) == "hdmi${l.cil}") "" else "Vstup HDMI ${l.cil}", "Podržené OK mění vstup")
        l.druh == "tv" -> Veta(if (d.porad.first.isEmpty()) d.stanice else "${d.stanice}: ${d.porad.first}", d.porad.second)
        l.druh == "doma" -> doma(d.doma, ted)
        l.druh == "vse" -> Veta(d.aplikace.joinToString(", "))
        l.druh == "nastaveni" -> Veta(lasery(d.teploty))
        else -> Veta()
    }

    private fun doma(s: Doma.Stav?, ted: Long): Veta {
        if (s == null) return Veta()
        val vzkaz = s.vzkazy.maxByOrNull { it.kdy }?.let { v -> Doma.kdy(v.kdy, ted).takeIf { it.isNotEmpty() }?.let { "Poslední vzkaz: ${listOf(v.kdo, it).filter(String::isNotBlank).joinToString(", ")}" } }
        val nakup = if (s.zbyva > 0) "V nákupu: ${Prochazeni.pocet(s.zbyva, "věc", "věci", "věcí")}" else null
        return Veta(listOfNotNull(nakup, vzkaz).joinToString("  •  "), if (s.naRade.isBlank()) "" else "Myčka: ${s.naRade}")
    }

    /** „Lasery 76 a 77 °C“. Když měří jen jeden, řekne se který, a bez laserů nic: jiné číslo by je zastoupilo mylně. */
    private fun lasery(t: List<Teploty.Udaj>): String {
        val l = t.filter { it.jmeno.startsWith("Laser") && it.stupne != null }
        return when (l.size) { 0 -> ""; 1 -> "${l[0].jmeno}: ${l[0].hodnota}"; else -> "Lasery ${l.joinToString(" a ") { "${Math.round(it.stupne!!)}" }} °C" }
    }

    /** Kolik řádků se vejde do karty Dnes nad velkým jménem. */
    const val RADKU = 4

    /** Karta Dnes: vlevo čas, vpravo co. Zítřek má nejvýš jeden řádek a dnešku nic nebere, když se celý nevejde. */
    fun dnes(d: Dnes.Den): List<Pair<String, String>> {
        fun cas(x: Udalost) = x.cas.ifEmpty { "celý den" }
        fun vejde(u: List<Udalost>, mist: Int) = if (u.size <= mist) u.map { cas(it) to it.nazev } else u.take(mist - 1).map { cas(it) to it.nazev } + ("" to "a ještě ${u.size - mist + 1}")
        val zitra = d.zitra.firstOrNull()?.takeIf { d.udalosti.size < RADKU }
        val dnes = if (d.udalosti.isEmpty()) listOf("" to d.prazdno) else vejde(d.udalosti, RADKU)
        return dnes + listOfNotNull(zitra?.let { "zítra" to listOf(it.cas, it.nazev).filter(String::isNotEmpty).joinToString("  ") + if (d.zitra.size > 1) " a ještě ${d.zitra.size - 1}" else "" })
    }
}

/**
 * Jméno vybraného lístku přes půl plátna. Při změně staré písmeno po písmenu odjede nahoru a nové vyjede zespodu.
 * Každé jméno se nakreslí jednou do obrázku a pak se jen posouvají jeho kusy: projektor tak při pohybu nepočítá písmo.
 */
internal class Napis(c: Context, private val v: Vzhled) : View(c) {
    private class Slovo(val obraz: Bitmap, val kraje: IntArray)
    var text = ""
        private set
    private var nove: Slovo? = null
    private var stare: Slovo? = null
    private var ms = 0f
    private var beh: ValueAnimator? = null
    private val odkud = Rect()
    private val kam = RectF()
    private val barva = Paint(Paint.FILTER_BITMAP_FLAG)
    private val rez = Vzhled.pismo(c, true)
    /** Jména lístků nakreslená předem, viz [priprav]. */
    private val hotova = java.util.concurrent.ConcurrentHashMap<String, Slovo>()
    internal val pripravena: Set<String> get() = hotova.keys.toSet()
    private fun pero() = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Vzhled.BILA; typeface = rez; setShadowLayer(v.px(18).toFloat(), 0f, v.px(4).toFloat(), 0x90000000.toInt()) }
    /** Místo kolem písmen, ať se neuřízne jejich stín. */
    private val okraj = v.px(OKRAJ)

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(s: Int, d: Int) = setMeasuredDimension(v.px(SIRKA), v.px(VYSKA))

    fun ukaz(co: String) {
        if (co == text) return
        text = co
        beh?.cancel()
        // Kdo lístky rychle přejíždí, vidí odjíždět jen to jméno, které bylo naposledy.
        stare = nove
        nove = if (co.isEmpty()) null else hotova[co] ?: nakresli(co)
        val celkem = maxOf(DOLU_MS + (nove?.kraje?.size ?: 0) * PO_MS, NAHORU_MS + (stare?.kraje?.size ?: 0) * PRYC_MS)
        beh = ValueAnimator.ofFloat(0f, celkem).apply {
            duration = celkem.toLong(); interpolator = null
            addUpdateListener { ms = it.animatedValue as Float; if (ms >= celkem) stare = null; postInvalidateOnAnimation() }
            start()
        }
    }

    /**
     * Nakreslí jména lístků předem a mimo hlavní vlákno. Velké písmo se stínem se kreslí desítky milisekund a při
     * přejíždění lístků by o ně pohyb škubl (Fuki 1. 1.: „jednou jsem zaznamenal vyložený sek“).
     */
    fun priprav(jmena: List<String>) {
        hotova.keys.retainAll(jmena.toSet())
        for (j in jmena) if (j.isNotEmpty() && !hotova.containsKey(j)) hotova[j] = nakresli(j)
    }

    private fun nakresli(co: String): Slovo {
        val m = Rect()
        val pismo = pero()
        pismo.textSize = v.px(PISMO).toFloat()
        pismo.getTextBounds(co, 0, co.length, m)
        val misto = v.px(SIRKA)
        // Dlouhé jméno a háčky nad velkým písmenem se zmenší, neuříznou.
        val k = minOf(1f, (misto - 2f * okraj) / pismo.measureText(co).coerceAtLeast(1f), (v.px(VYSKA) - 2f * okraj) / m.height().coerceAtLeast(1))
        if (k < 1f) { pismo.textSize *= k; pismo.getTextBounds(co, 0, co.length, m) }
        val sirka = pismo.measureText(co)
        val b = Bitmap.createBitmap((sirka.roundToInt() + 2 * okraj).coerceAtLeast(1), v.px(VYSKA), Bitmap.Config.ARGB_8888)
        // Písmo má před prvním písmenem kus prázdna. Bez něj stojí jméno přesně nad větou.
        val vlevo = okraj - m.left + v.px(2)
        // Písmena, která sahají pod řádek (p, j, y), by ležela přes větu pod jménem. Jméno se o ně posune nahoru.
        Canvas(b).drawText(co, vlevo.toFloat(), (b.height - okraj - m.bottom.coerceAtLeast(0)).toFloat(), pismo)
        val kraje = IntArray(co.length + 1) { i -> if (i == 0) 0 else if (i == co.length) b.width else vlevo + pismo.measureText(co, 0, i).roundToInt() }
        return Slovo(b, kraje)
    }

    override fun onDraw(k: Canvas) {
        // Písmena vyjíždějí zpod hrany. Rodič kvůli zvětšeným lístkům neořezává, proto si prvek ořeže kresbu sám.
        k.clipRect(0, 0, width, height)
        stare?.let { s -> kresli(k, s) { i -> -ven(((ms - i * PRYC_MS) / NAHORU_MS).coerceIn(0f, 1f)) } }
        nove?.let { s -> kresli(k, s) { i -> 1f - dovnitr(((ms - i * PO_MS) / DOLU_MS).coerceIn(0f, 1f)) } }
    }

    private inline fun kresli(k: Canvas, s: Slovo, posun: (Int) -> Float) {
        for (i in 0 until s.kraje.size - 1) {
            val y = posun(i) * height
            if (y <= -height || y >= height) continue
            odkud.set(s.kraje[i], 0, s.kraje[i + 1], s.obraz.height)
            kam.set(s.kraje[i].toFloat(), y, s.kraje[i + 1].toFloat(), y + s.obraz.height)
            k.drawBitmap(s.obraz, odkud, kam, barva)
        }
    }

    private fun dovnitr(t: Float) = 1f - (1f - t) * (1f - t) * (1f - t) * (1f - t)
    private fun ven(t: Float) = t * t * t

    companion object {
        const val SIRKA = 1660
        const val VYSKA = 360
        /** O kolik bodů od levé a spodní hrany prvku stojí písmo. Je to místo na stín. */
        const val OKRAJ = 24
        /** Fuki na plátně 1. 1.: z původních 310 „bych zmenšil o cca 15 až 20 procent“. */
        private const val PISMO = 255
        private const val DOLU_MS = 520f
        private const val PO_MS = 18f
        private const val NAHORU_MS = 260f
        private const val PRYC_MS = 7f
    }
}

/** Ztmavení vlevo pod velkým jménem a slabé světlo dole v barvě videa. Jedna vrstva, ať projektor nekreslí dvě. */
internal class Svetlo(c: Context) : View(c) {
    private val tma = Paint()
    private val zare = Paint()
    var barva = Vzhled.JANTAR
        set(v) { if (field != v) { field = v; prebarvi(); invalidate() } }

    private fun prebarvi() {
        if (width == 0) return
        val b = barva and 0xFFFFFF
        // Ležatý ovál za lístky, který ke kraji obrazu zhasne. Světlo až do rohu na plátně obkreslilo hranu promítaného obrazu.
        zare.shader = RadialGradient(0f, 0f, 1f, intArrayOf(b or (0x40 shl 24), b or (0x1C shl 24), b), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(width * SIRE, height * VYSE); postTranslate(width * SIRE, height * (1f - VYSE)) }) }
    }

    override fun onSizeChanged(s: Int, v: Int, a: Int, b: Int) {
        tma.shader = LinearGradient(0f, 0f, s * .62f, 0f, intArrayOf(0xA8000000.toInt(), 0x66000000, 0), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
        prebarvi()
    }

    override fun hasOverlappingRendering() = false
    override fun onDraw(k: Canvas) {
        k.drawRect(0f, 0f, width * .62f, height.toFloat(), tma)
        k.drawRect(0f, height * (1f - 2 * VYSE), width * 2 * SIRE, height.toFloat(), zare)
    }

    private companion object { const val SIRE = .34f; const val VYSE = .24f }
}

/**
 * Sklo karty Dnes: rozmazaný kus videa, který je zrovna za ní, přitmavený, se světlou hranou. [x] a [y] je místo karty
 * na plátně, [sirka] a [vyska] velikost plátna. Bez obrázku je to tmavé sklo jako dřív.
 */
internal class SkloVidea(private val v: Vzhled, private val x: Int, private val y: Int, private val sirka: Int, private val vyska: Int) : Drawable() {
    private val kraj = RectF()
    private val podklad = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0B0E13.toInt() }
    private val obraz = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tma = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x9C090C11.toInt() }
    private val hrana = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = v.px(2).coerceAtLeast(1).toFloat() }
    private val r = v.px(30).toFloat()
    private var maObraz = false

    fun obraz(b: Bitmap?) {
        maObraz = b != null
        obraz.shader = b?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(sirka / it.width.toFloat(), vyska / it.height.toFloat()); postTranslate(-x.toFloat(), -y.toFloat()) }) } }
        invalidateSelf()
    }

    override fun onBoundsChange(b: Rect) {
        kraj.set(b); val o = hrana.strokeWidth / 2; kraj.inset(o, o)
        hrana.shader = LinearGradient(0f, 0f, b.width() * .6f, b.height().toFloat(), intArrayOf(0x66FFFFFF, 0x1CFFFFFF), null, Shader.TileMode.CLAMP)
    }

    override fun draw(k: Canvas) {
        if (maObraz) { k.drawRoundRect(kraj, r, r, obraz); k.drawRoundRect(kraj, r, r, tma) }
        else { podklad.alpha = 0xCC; k.drawRoundRect(kraj, r, r, podklad) }
        k.drawRoundRect(kraj, r, r, hrana)
    }

    override fun setAlpha(a: Int) = Unit
    override fun setColorFilter(f: ColorFilter?) = Unit
    @Deprecated("Android 6 to chce") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
