package cz.fuki.kino

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** Barvy, písmo a rozměry podle návrhu 4b. Všechny míry jsou v bodech plátna 1920 × 1080. */
class Vzhled(private val c: Context) {
    private val u = c.resources.displayMetrics.widthPixels / 1920f
    fun px(v: Number) = (v.toFloat() * u).roundToInt()

    fun text(velikost: Int, barva: Int = BILA, tucne: Boolean = false, co: String = "") = TextView(c).apply {
        text = co
        typeface = pismo(c, tucne)
        setTextColor(barva)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, velikost * u)
        includeFontPadding = false
        setShadowLayer(8 * u, 0f, 2 * u, 0xB0000000.toInt())
    }

    /** Sklo panelu. [pruh] je odstín podle [Podoba.PRUH], 0 = tmavé jako vždycky. */
    fun sklo(polomer: Number = 38, pruh: Int = 0) = GradientDrawable().apply {
        cornerRadius = polomer.toFloat() * u
        setColor(SKLO[pruh].first)
        setStroke(px(2).coerceAtLeast(1), SKLO[pruh].second)
    }

    /**
     * Zmenšený kus plochy pro Nastavení → Plocha a aplikace → Vzhled plochy. Lístky kreslí stejný kód jako na ploše, takže náhled ukazuje,
     * co tam opravdu bude. Když jsou všechny lístky celé, jsou to první tři a prostřední je vybraný. Když jsou na ploše
     * útržky, je to skutečný výřez kolem přechodu: poslední dva celé (druhý vybraný) a až tři útržky za nimi, jak na
     * ploše stojí po zapnutí. Pod pruhem je jen barevný přechod místo videa: jak moc pruh prosvítá, ukáže přibližně.
     */
    fun nahled(p: Podoba, listky: List<Listek>, ikona: (Listek) -> Drawable?) = FrameLayout(c).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF3A4C6B.toInt(), 0xFF9A6A3A.toInt(), 0xFF1B1511.toInt())).apply { cornerRadius = 24 * u; setStroke(px(2).coerceAtLeast(1), 0x30FFFFFF) }
        clipToOutline = true
        clipChildren = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        // Útržky jsou v náhledu jen tehdy, když budou i na ploše, a jen ty lístky, které jimi opravdu jsou.
        val velkych = p.velkych(listky.size)
        val utrzky = velkych < listky.size
        val od = if (utrzky) maxOf(0, velkych - 2) else 0
        val ukazane = listky.drop(od).take(if (utrzky) 5 else 3)
        addView(LinearLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            background = sklo(38 * NAHLED, p.pruh)
            setPadding(px((34 + p.vlevo) * NAHLED), px(32 * NAHLED), px(34 * NAHLED), px(32 * NAHLED))
            for ((i, l) in ukazane.withIndex()) addView(ListekView(context, l, ikona(l), p).apply { isFocusable = false; isClickable = false; naoko = i == minOf(1, ukazane.size - 1); maly = od + i >= velkych },
                LinearLayout.LayoutParams(px((if (od + i >= velkych) p.utrzek else p.sirka) * NAHLED), px(p.vyska * NAHLED)).apply { if (i < ukazane.size - 1) rightMargin = px(p.mezera * NAHLED) })
        }, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = px(30) })
        addView(text(20, TLUMENA, co = "Náhled"), FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START).apply { leftMargin = px(22); topMargin = px(16) })
    }

    fun tlacitko(popis: String, klik: () -> Unit) = Button(c).apply {
        text = popis
        isAllCaps = false
        typeface = pismo(c, false)
        setTextColor(BILA)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 34 * u)
        stateListAnimator = null
        fun plocha(vybrane: Boolean) = GradientDrawable().apply {
            cornerRadius = 20 * u
            setColor(KARTA)
            setStroke(px(4), if (vybrane) JANTAR else Color.TRANSPARENT)
        }
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), plocha(true))
            addState(intArrayOf(), plocha(false))
        }
        minHeight = 0
        minimumHeight = 0
        setPadding(px(36), px(18), px(36), px(20))
        setOnClickListener { klik() }
    }

    companion object {
        const val BILA = 0xFFF4F6F8.toInt()
        const val TLUMENA = 0xFFC3CBD5.toInt()
        const val JANTAR = 0xFFFFB057.toInt()
        const val DATUM = 0xFFFFCF95.toInt()
        const val KARTA = 0xFF1F2630.toInt()
        /** Kolikrát je náhled v nastavení menší než plocha. */
        const val NAHLED = 0.5f
        /** Výplň a okraj skla podle [Podoba.PRUH]: tmavý, střední, světlý, žádný. */
        private val SKLO = listOf(0xCC090C11.toInt() to 0x1CFFFFFF, 0x80090C11.toInt() to 0x1FFFFFFF, 0x4296A2B4 to 0x38FFFFFF, 0 to 0)

        /**
         * Podle čeho se pozná snímek z videa v paměti i na disku: celá cesta, velikost a čas změny. Stejně pojmenované
         * video v jiné složce nebo přepsaný soubor tak dostane vlastní snímek.
         */
        fun klicNahledu(video: java.io.File): String =
            java.security.MessageDigest.getInstance("SHA-1").digest("${video.absolutePath}|${video.length()}|${video.lastModified()}".toByteArray()).joinToString("") { "%02x".format(it) }.take(24)

        /**
         * Snímek z videa pro nastavení. Z videa se vytáhne jednou a uloží do [slozka], příště se jen načte ze souboru:
         * u 4K videa trvá to první vteřiny.
         */
        fun nahledVidea(slozka: java.io.File, video: java.io.File, klic: String = klicNahledu(video)): Bitmap? {
            val s = java.io.File(slozka, "$klic.jpg")
            if (s.isFile) BitmapFactory.decodeFile(s.path)?.let { return it }
            val b = snimekVidea(video.path) ?: return null
            try {
                slozka.mkdirs()
                val docasny = java.io.File(slozka, s.name + ".tmp")
                docasny.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                if (!docasny.renameTo(s)) docasny.delete()
            } catch (e: java.io.IOException) { android.util.Log.w("FukiKino", "snímek z videa se neuložil: ${e.message}") }
            return b
        }

        /** Smaže uložené snímky videí, která už v projektoru nejsou nebo se změnila. */
        fun uklidNahledu(slozka: java.io.File, videa: List<java.io.File>) {
            val platne = videa.map { klicNahledu(it) + ".jpg" }.toSet()
            slozka.listFiles()?.forEach { if (it.name !in platne) it.delete() }
        }

        /** Zkoušky si místo skutečného čtení snímku dosadí vlastní, třeba pomalé. */
        internal var ctecka: ((String?) -> Bitmap?)? = null

        /**
         * Jeden snímek z videa pro náhled v nastavení, zmenšený. Null, když ho projektor přečíst neumí. Android 6 umí
         * vrátit jen snímek v plné velikosti (u 4K přes 30 MB), proto se hned zmenší a velký zahodí. Volat jen po jednom.
         */
        fun snimekVidea(cesta: String?): Bitmap? {
            ctecka?.let { return it(cesta) }
            return try {
                val m = android.media.MediaMetadataRetriever()
                try {
                    m.setDataSource(cesta)
                    m.getFrameAtTime(2_000_000)?.let { b -> if (b.width <= 640) b else Bitmap.createScaledBitmap(b, 640, (640f * b.height / b.width).roundToInt().coerceAtLeast(1), true).also { if (it !== b) b.recycle() } }
                } finally { m.release() }
            } catch (e: Exception) { android.util.Log.w("FukiKino", "snímek z videa: ${e.javaClass.simpleName} ${e.message}"); null }
            // Snímek ze 4K videa se do paměti vejít nemusí. Náhled pak prostě není, nastavení běží dál.
            catch (e: OutOfMemoryError) { android.util.Log.w("FukiKino", "snímek z videa: málo paměti"); null }
        }

        private val pisma = HashMap<Boolean, Typeface>()
        fun pismo(c: Context, tucne: Boolean): Typeface = pisma.getOrPut(tucne) {
            Typeface.createFromAsset(c.applicationContext.assets, "pismo/antonio-${if (tucne) 600 else 400}.ttf")
        }
    }
}

/**
 * Kinolístek. Hotové lístky jsou obrázky, ostatní aplikace dostanou stejný tvar se svou ikonou a jménem.
 *
 * Jak vypadá vybraný lístek, určuje [podoba]: buď má utržený a pootočený útržek (se září nebo bez), nebo jantarový
 * rámeček jako dřív. Ostatní lístky můžou ztmavnout.
 *
 * [zmensene] = lístek bude malý: obrázek se načte poloviční (v paměti čtvrtina) a zůstane v téhle zásobě.
 */
class ListekView(c: Context, val listek: Listek, ikona: Drawable?, internal val podoba: Podoba = Volby(c).podoba, zmensene: HashMap<Int, Bitmap>? = null) : View(c) {
    private val hotovy = VyberListku.LISTKY.firstOrNull { (_, id) -> listek.obrazek.isNotEmpty() && resources.getResourceEntryName(id) == listek.obrazek }
    private val obrazek: Bitmap? = hotovy
        // Přejmenovaný lístek musí ukázat nové jméno, ne to z obrázku.
        ?.takeIf { it.first == listek.jmeno }?.let { (_, id) ->
            zmensene?.get(id) ?: BitmapFactory.decodeResource(resources, id, BitmapFactory.Options().apply { inScaled = false; if (zmensene != null) inSampleSize = 2 })?.also { zmensene?.put(id, it) }
        }
    /** Přejmenovaný lístek bez vlastní ikony (Doma, Televize, HDMI) si ji vezme aspoň z hotového obrázku. */
    private val ikona = ikona?.mutate() ?: hotovy?.takeIf { obrazek == null }?.let { (_, id) ->
        BitmapFactory.decodeResource(resources, id, BitmapFactory.Options().apply { inScaled = false })?.let { b ->
            // Obrázky jsou poloviční proti mírám lístku. Výřez je přesně místo, kam [nakresli] ikonu dává.
            android.graphics.drawable.BitmapDrawable(resources, Bitmap.createBitmap(b, 38, 125, 110, 110)).apply { isFilterBitmap = true }
        }
    }
    private val plocha = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { color = Vzhled.KARTA }
    private val cara = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pismo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Vzhled.BILA; typeface = Vzhled.pismo(c, true); textAlign = Paint.Align.CENTER }
    private var zare: Bitmap? = null
    /** Lístek jako výplň obou roztržených kusů. Vzniká, až když je lístek poprvé vybraný. */
    private var vypln: Paint? = null

    /**
     * Útržek: z lístku zbyde jen levá část s ikonou a drobným jménem. Šířku mu dává ten, kdo ho pokládá ([Podoba.utrzek]).
     * Vybraný lístek se vždycky kreslí celý.
     */
    var maly = false
        set(v) { if (field != v) { field = v; invalidate() } }

    /** Náhled v nastavení: lístek se tváří vybraně (true) nebo nevybraně (false), i když ho ovladač nedrží. Null = podle ovladače. */
    var naoko: Boolean? = null
        set(v) { field = v; stav(true) }
    internal val vybrany get() = naoko ?: isFocused

    init {
        isFocusable = true
        isClickable = true
        contentDescription = listek.jmeno
        stav(true)
    }

    override fun onFocusChanged(g: Boolean, d: Int, r: android.graphics.Rect?) {
        super.onFocusChanged(g, d, r)
        stav(false)
    }

    /** Kam až se útržek po OK utrhl: 0 = drží jako u každého vybraného lístku, 1 = je pryč. */
    internal var utrzeno = 0f
        private set(v) { if (field != v) { field = v; postInvalidateOnAnimation() } }
    private var trhani: ValueAnimator? = null

    /** Po OK se útržek utrhne a spadne. Spuštění na to nečeká, lístek se vrátí do pořádku sám při návratu, viz [zacel]. */
    fun utrhni() {
        if (!podoba.natrzeny) return
        trhani?.cancel()
        trhani = ValueAnimator.ofFloat(0f, 1f).apply { duration = 280; interpolator = android.view.animation.AccelerateInterpolator(1.4f); addUpdateListener { utrzeno = it.animatedValue as Float }; start() }
    }
    fun zacel() { trhani?.cancel(); trhani = null; utrzeno = 0f }

    private fun stav(hned: Boolean) {
        val v = vybrany
        val z = if (v) podoba.zvetseni else 1f
        val a = if (v || !podoba.tlumit) 1f else TLUMENY
        if (hned) { animate().cancel(); scaleX = z; scaleY = z; alpha = a } else animate().scaleX(z).scaleY(z).alpha(a).setDuration(140).start()
        invalidate()
    }

    override fun onDraw(k: Canvas) {
        // Podle výšky: ta je u celého lístku i u útržku stejná.
        val m = height / VYSKA
        val v = vybrany
        if (v && podoba.sila > 0f) {
            val z = zare ?: vykresliZar().also { zare = it }
            val o = OKRAJ * m
            val kam = RectF(-o, -o, SIRKA * m + o, height + o)
            if (utrzeno == 0f) k.drawBitmap(z, null, kam, plocha) else {
                // S útržkem zmizí i jeho světlo. Jinak by po něm na pruhu zbyla prázdná zářící skvrna.
                fun cast(od: Float, po: Float) { k.save(); k.clipRect(od, -o, po, height + o); k.drawBitmap(z, null, kam, plocha); k.restore() }
                cast(UTRZEK * m, SIRKA * m + o)
                plocha.alpha = ((1f - utrzeno) * 255).roundToInt(); cast(-o, UTRZEK * m); plocha.alpha = 255
            }
        }
        k.save()
        k.scale(m, m)
        if (v && podoba.natrzeny) roztrhni(k)
        else if (maly && !v) utrzek(k)
        else {
            cely(k)
            if (v) { cara.pathEffect = null; cara.color = Vzhled.JANTAR; cara.strokeWidth = 20f; k.drawPath(TVAR, cara) }
        }
        k.restore()
    }

    private fun cely(k: Canvas) { if (obrazek != null) k.drawBitmap(obrazek, null, RectF(0f, 0f, SIRKA, VYSKA), plocha) else nakresli(k) }

    /** Lístek jako výplň, kterou jde vylít jen kus jeho tvaru. Vzniká jednou, až je poprvé potřeba. */
    private fun vypln() = vypln ?: Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        val b = obrazek ?: Bitmap.createBitmap((SIRKA * PODKLAD).toInt(), (VYSKA * PODKLAD).toInt(), Bitmap.Config.ARGB_8888).also { Canvas(it).apply { scale(PODKLAD, PODKLAD); nakresli(this) } }
        shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(SIRKA / b.width, VYSKA / b.height) }) }
    }.also { vypln = it }

    /** Jen utržená levá část s ikonou. Pod ikonu se vejde drobné jméno, ať je poznat i lístek se stejnou ikonou. */
    private fun utrzek(k: Canvas) {
        k.drawPath(KUS, vypln())
        pismo.textSize = 74f; pismo.color = Vzhled.TLUMENA
        val misto = UTRZEK - 70
        val sirka = pismo.measureText(listek.jmeno)
        if (sirka > misto) pismo.textSize = (74f * misto / sirka).coerceAtLeast(54f)
        var t = listek.jmeno
        while (t.length > 2 && pismo.measureText(t) > misto) t = t.dropLast(2).trimEnd() + "…"
        k.drawText(t, UTRZEK / 2 - 6, 648f, pismo)
        pismo.color = Vzhled.BILA
    }

    /** Tělo lístku zůstává na místě, útržek je utržený podél zoubků a pootočený ven. */
    private fun roztrhni(k: Canvas) {
        val p = vypln()
        k.drawPath(TELO, p)
        if (utrzeno >= 1f) return
        k.save()
        if (utrzeno > 0f) { k.translate(-170f * utrzeno, 330f * utrzeno); k.rotate(-26f * utrzeno, UTRZEK / 2, VYSKA / 2); p.alpha = ((1f - utrzeno) * 255).roundToInt() }
        utrhni(k)
        k.drawPath(KUS, p)
        k.restore()
        p.alpha = 255
    }

    private fun nakresli(k: Canvas) {
        k.drawPath(TVAR, plocha)
        cara.color = 0x24FFFFFF; cara.strokeWidth = 6f
        k.drawPath(TVAR, cara)
        plocha.color = 0x80C9D0D9.toInt()
        for (i in 0..11) k.drawCircle(UTRZEK, 122 + i * 43.4f, 7f, plocha)
        plocha.color = Vzhled.KARTA
        ikona?.let { it.setBounds(76, 250, 296, 470); it.draw(k) }
        pismo.textSize = 214f
        val misto = SIRKA - UTRZEK - 110
        val sirka = pismo.measureText(listek.jmeno)
        if (sirka > misto) pismo.textSize = (214f * misto / sirka).coerceAtLeast(96f)
        var t = listek.jmeno
        while (t.length > 2 && pismo.measureText(t) > misto) t = t.dropLast(2).trimEnd() + "…"
        k.drawText(t, UTRZEK + (SIRKA - UTRZEK) / 2 - 8, VYSKA / 2 + pismo.textSize * .37f, pismo)
    }

    /** Záře se spočítá jednou a v malém, jinak by každé překreslení zdržovalo. Kopíruje tvar: u natrženého lístku oba kusy. */
    private fun vykresliZar(): Bitmap {
        val m = 0.2f
        val b = Bitmap.createBitmap(((SIRKA + 2 * OKRAJ) * m).toInt(), ((VYSKA + 2 * OKRAJ) * m).toInt(), Bitmap.Config.ARGB_8888)
        Canvas(b).apply {
            scale(m, m); translate(OKRAJ, OKRAJ)
            // Tvar se před rozmazáním o kousek rozšíří, jinak by záře u okraje lístku byla jen poloviční. Rozmazání se
            // udává v mírách lístku: zmenšení plátna ho zmenší samo. Dřív se násobilo ještě jednou a záře skoro nebyla vidět.
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb((podoba.sila * 255).roundToInt(), 0xFF, 0xA6, 0x46)
                style = Paint.Style.FILL_AND_STROKE; strokeWidth = 36f; strokeJoin = Paint.Join.ROUND
                maskFilter = BlurMaskFilter(60f, BlurMaskFilter.Blur.NORMAL)
            }
            if (podoba.natrzeny) { drawPath(TELO, p); utrhni(this); drawPath(KUS, p) } else drawPath(TVAR, p)
        }
        return b
    }

    companion object {
        private const val SIRKA = 1280f
        private const val VYSKA = 720f
        private const val UTRZEK = 372f
        private const val OKRAJ = 260f
        /** Jak moc ztmavnou lístky, na kterých ovladač nestojí. */
        const val TLUMENY = 0.62f
        /** Lístek bez hotového obrázku se pro roztržení nakreslí jednou, v polovičním rozlišení. */
        private const val PODKLAD = 0.5f
        /** O kolik stupňů se útržek pootočí kolem svého pravého dolního rohu a o kolik poodjede. */
        private const val UHEL = 7f
        private const val POSUN_X = 30f
        private const val POSUN_Y = 24f
        /** Stejná křivka, jakou mají obrázky lístků. */
        private val TVAR = Path().apply {
            moveTo(74f, 6f); lineTo(314f, 6f); arcTo(RectF(314f, -52f, 430f, 64f), 180f, -180f); lineTo(1206f, 6f)
            arcTo(RectF(1138f, 6f, 1274f, 142f), 270f, 90f); lineTo(1274f, 646f); arcTo(RectF(1138f, 578f, 1274f, 714f), 0f, 90f)
            lineTo(430f, 714f); arcTo(RectF(314f, 656f, 430f, 772f), 0f, -180f); lineTo(74f, 714f)
            arcTo(RectF(6f, 578f, 142f, 714f), 90f, 90f); lineTo(6f, 74f); arcTo(RectF(6f, 6f, 142f, 142f), 180f, 90f); close()
        }

        /** Polovina plátna vlevo nebo vpravo od zubaté čáry, která vede po perforaci lístku. */
        private fun pulka(vlevo: Boolean) = Path().apply {
            val kraj = if (vlevo) -400f else SIRKA + 400f
            val zubu = 14
            moveTo(kraj, -400f); lineTo(UTRZEK, -400f)
            for (i in 0..zubu) lineTo(UTRZEK + if (i % 2 == 0) -16f else 16f, VYSKA * i / zubu)
            lineTo(UTRZEK, VYSKA + 400f); lineTo(kraj, VYSKA + 400f); close()
        }
        private val KUS = Path().apply { op(TVAR, pulka(true), Path.Op.INTERSECT) }
        private val TELO = Path().apply { op(TVAR, pulka(false), Path.Op.INTERSECT) }

        private fun utrhni(k: Canvas) { k.rotate(-UHEL, UTRZEK, VYSKA); k.translate(-POSUN_X, -POSUN_Y) }
    }
}
