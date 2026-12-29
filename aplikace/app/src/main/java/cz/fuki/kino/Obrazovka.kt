package cz.fuki.kino

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Nastavení ovladačem: vlevo kde jsem, vpravo řádky. Nahoru a dolů se vybírá, vlevo a vpravo se mění krátké volby,
 * OK otevře podrobnosti, Zpět vrací o krok. Nezávisí na ploše, je to záchranná cesta k aktualizaci.
 */
class Obrazovka : Activity() {
    /**
     * [zmen] dostane −1 nebo +1 od šipek. [dal] = řádek otevírá další obrazovku. [video] = stojí-li na řádku ovladač, vlevo je snímek z tohohle videa.
     * [dlazdice] = místo řádku je to dlaždice se snímkem videa, dlaždice jdou vedle sebe do mřížky. [znacka] je číslo v jejím rohu, [tlumene] = video teď nehraje.
     * [klic] = podle čeho se položka najde, když se seznam mezitím změnil nebo přerovnal.
     */
    private class Radek(val popis: String, val hodnota: () -> String = { "" }, val podpis: String = "", val zmen: ((Int) -> Unit)? = null, val dal: Boolean = false, val video: Uri? = null,
        val dlazdice: Boolean = false, val znacka: String = "", val tlumene: Boolean = false, val klic: String = "", val ok: () -> Unit = {})
    /** Řádek nebo dlaždice na obrazovce. */
    private interface Polozka { val r: Radek; fun obnov() }
    /** [nahled] = vlevo pod popisem je zmenšený kus plochy, který ukazuje vzhled lístků. */
    private class Stranka(var nadpis: String, var co: String, val nahled: Boolean = false, val radky: () -> List<Radek>) {
        var misto = 0
        /** [Radek.klic] položky, na které ovladač stojí. Má přednost před [misto]: to po změně seznamu ukazuje jinam. */
        var vybrane: String? = null
    }

    private lateinit var v: Vzhled
    private lateinit var volby: Volby
    private lateinit var nadpis: TextView
    private lateinit var co: TextView
    private lateinit var stav: TextView
    private lateinit var zprava: TextView
    private lateinit var seznam: LinearLayout
    /** Kus plochy na stránce Vzhled plochy. Jinde je schovaný. */
    internal lateinit var nahled: android.widget.FrameLayout
    /** Co náhled zrovna ukazuje: vzhled a lístky, nebo video. */
    private var ukazanyNahled: Any? = null
    /**
     * Posledních pár snímků z videí v paměti, ať se při každém překreslení nečtou znovu. Null = snímek se získat nepovedlo.
     * Klíč je [Vzhled.klicNahledu], stejný jako na disku. Čtou se jeden po druhém: dekódovat několik 4K videí
     * najednou by projektor zahltilo. Na řadě je nejdřív video, na kterém stojí ovladač. Snímek chtějí jen dlaždice,
     * které jsou vidět nebo těsně vedle ([snimkyVDohledu]), ostatní ho pouštějí: s desítkami videí by jinak paměť
     * rostla bez konce. Všechno tohle se děje na hlavním vlákně, kromě čtení samého.
     */
    private val snimky = object : LinkedHashMap<String, android.graphics.Bitmap?>(16, 0.75f, true) {
        override fun removeEldestEntry(nejstarsi: MutableMap.MutableEntry<String, android.graphics.Bitmap?>?) = size > SNIMKU
    }
    /** Klíče snímků, které někdo na obrazovce chce a ještě nejsou. První je na řadě. */
    private val fronta = ArrayList<String>()
    private val soubory = HashMap<String, java.io.File>()
    /** Kdo chce snímek ukázat, až bude. */
    private val zajemci = HashMap<String, ArrayList<(android.graphics.Bitmap?) -> Unit>>()
    private var snimekSeCte: String? = null
    /** Nastavení není vidět (Domů, jiná aplikace): další snímky se nečtou, dokud se Fuki nevrátí. */
    internal var zastaveno = false
        private set
    /** Klíč a obrázek velkého náhledu vlevo. */
    private var nahledKlic: String? = null
    private var nahledObrazek: android.widget.ImageView? = null

    private fun klicSnimku(u: Uri): String? = u.path?.let { Vzhled.klicNahledu(java.io.File(it)) }

    /** [ukaz] dostane snímek hned, když už je, jinak až se přečte. [hned] = na řadu jde jako první. */
    private fun chciSnimek(u: Uri, k: String, hned: Boolean = false, ukaz: (android.graphics.Bitmap?) -> Unit) {
        if (k in snimky) return ukaz(snimky[k])
        zajemci.getOrPut(k) { ArrayList() } += ukaz
        soubory[k] = java.io.File(u.path ?: return)
        // Už se čte: nespouští se podruhé.
        if (k == snimekSeCte) return
        if (hned) { fronta.remove(k); fronta.add(0, k) } else if (k !in fronta) fronta += k
        if (snimekSeCte == null) ctiDalsiSnimek()
    }

    private fun ctiDalsiSnimek() {
        if (zastaveno || fronta.isEmpty()) return
        val k = fronta.removeAt(0)
        val video = soubory[k] ?: return ctiDalsiSnimek()
        snimekSeCte = k
        val slozka = java.io.File(cacheDir, "nahledy")
        Thread {
            val b = try { Vzhled.nahledVidea(slozka, video, k) } catch (e: Exception) { null }
            runOnUiThread {
                snimekSeCte = null
                if (isDestroyed) return@runOnUiThread
                snimky[k] = b
                zajemci.remove(k)?.forEach { it(b) }
                ctiDalsiSnimek()
            }
        }.start()
    }

    /** Obrazovka se staví znovu: snímky pro to, co na ní bylo, už nikdo neuvidí. Rozečtený doběhne a uloží se. */
    private fun zapomenSnimky() { fronta.clear(); zajemci.clear(); soubory.clear(); ukazanyNahled = ZADNY; nahledKlic = null; nahledObrazek = null }

    private val obdelnik = android.graphics.Rect()

    /**
     * Snímek dostanou jen dlaždice, které jsou vidět nebo kousek za okrajem. Ostatní ho pustí a z fronty vypadnou.
     * Volá se po každém rozložení a posunu seznamu.
     */
    private fun snimkyVDohledu() {
        if (posuv.height == 0) return
        val od = posuv.scrollY - v.px(REZERVA)
        val po = posuv.scrollY + posuv.height + v.px(REZERVA)
        val chtene = HashSet<String>()
        for (p in polozky) if (p is DlazdiceView) {
            p.getDrawingRect(obdelnik)
            posuv.offsetDescendantRectToMyCoords(p, obdelnik)
            p.snimek(obdelnik.bottom >= od && obdelnik.top <= po)?.let { chtene += it }
        }
        nahledKlic?.let { chtene += it }
        fronta.retainAll(chtene)
        zajemci.keys.retainAll(chtene)
    }

    /** Pro zkoušky: kolik různých snímků z videí nastavení právě drží, ať v paměti, v dlaždicích nebo v náhledu. */
    internal fun drzenychSnimku(): Int {
        val ruzne = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<android.graphics.Bitmap, Boolean>())
        snimky.values.filterNotNullTo(ruzne)
        for (p in polozky) if (p is DlazdiceView) p.drzi()?.let { ruzne += it }
        (nahledObrazek?.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap?.let { ruzne += it }
        return ruzne.size
    }

    private lateinit var posuv: ScrollView
    /** Řádky a dlaždice právě otevřené stránky, jak jdou za sebou. [Stranka.misto] ukazuje sem. */
    private val polozky = ArrayList<View>()
    private val cesta = ArrayList<Stranka>()
    private val tady get() = cesta.last()
    /** Kolik stránek bylo otevřených, když se sem přišlo rovnou z plochy. 0 = běžná cesta přes hlavní stránku. */
    private var vstup = 0
    private var presun: Poradi<*>? = null

    private var nabidka: Aktualizace.Nova? = null
    private var naseVidet = emptyList<String>()
    private var pracuje = false
    private val aplikace by lazy { Spousteni.aplikace(this) }
    private var knihovny: List<Plex.Knihovna>? = null
    /** Přihlášení, kterému [knihovny] patří. */
    private var knihovnyCi = ""
    private var slozky: List<Vlastni.Slozka>? = null
    private var chybaPlexu = false

    /** Kontrola na pozadí obrazovce nic neříká, proto se stav čte znovu každé dvě vteřiny. */
    private val obnova = object : Runnable { override fun run() { merTeploty(); napisStav(); obnovHodnoty(); stav.postDelayed(this, 2_000) } }

    override fun onResume() { super.onResume(); kresli(); obnova.run(); if (tady.nadpis == ZAZNAM) nactiBehy() }
    override fun onPause() { if (::stav.isInitialized) stav.removeCallbacks(obnova); super.onPause() }

    /**
     * Po zapnutí projektoru Wi-Fi ještě neběží. Jak naběhne, novou verzi si nastavení najde samo. Když hledání skončí
     * bez internetu, zopakuje se: síť bývá hlášená dřív, než přes ni něco projde, a předchozí dotaz mohl skončit až po
     * jejím naběhnutí.
     */
    internal val internet by lazy { Internet(this) { hledejZnovuZa(2_000) } }
    private var nenasel = false
    private var pokusu = POKUSU
    /**
     * Síť naběhla a předchozí hledání ještě běží. Když skončí jakoukoli chybou (i vypršením času), hned se jednou
     * zopakuje: ptalo se ještě bez sítě.
     */
    private var ceka = false
    private val hledejZnovu = Runnable { if (!isDestroyed && !zastaveno) { if (pracuje) ceka = true else hledejPriOtevreni() } }
    private fun hledejZnovuZa(ms: Long) { pokusu = POKUSU; stav.removeCallbacks(hledejZnovu); stav.postDelayed(hledejZnovu, ms) }

    override fun onStart() {
        super.onStart()
        zastaveno = false
        internet.hlidej()
        // Kdo si odskočil připojit Wi-Fi, tomu po návratu nezůstane stará chyba.
        if (nenasel) hledejZnovuZa(0)
    }

    /** Návrat na plochu: Projectivy potřebuje chvilku, než začne upozornění poslouchat. */
    override fun onStop() {
        super.onStop()
        internet.konec()
        // Rozečtený snímek doběhne, další se nezačnou. Po návratu si o ně obrazovka řekne znovu ([onResume] ji staví celou).
        zastaveno = true
        fronta.clear()
        val c = applicationContext
        Handler(Looper.getMainLooper()).postDelayed({ Kino.pripomen(c) }, 3_000)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (b == null && HlavniPlocha.radsiPlochu(this, intent, zKina = referrer?.host == packageName)) { startActivity(HlavniPlocha.otevrit(this)); return finish() }
        v = Vzhled(this)
        volby = Volby(this)
        nadpis = v.text(72, tucne = true)
        co = v.text(30, Vzhled.TLUMENA).apply { setLineSpacing(0f, 1.3f) }
        zprava = v.text(30, Vzhled.JANTAR).apply { setLineSpacing(0f, 1.3f) }
        stav = v.text(24, Vzhled.TLUMENA).apply { setLineSpacing(0f, 1.45f) }
        nahled = android.widget.FrameLayout(this).apply { visibility = View.GONE; clipChildren = false }
        seznam = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, v.px(70), 0, v.px(70)) }
        posuv = ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFocusable = false; isFillViewport = true; addView(LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; addView(seznam, MATCH_PARENT, WRAP_CONTENT) }) }
        // Až po rozložení, ne během něj: nasazení obrázku by si jinak řeklo o další rozložení uprostřed toho běžícího.
        val dohled = Runnable { snimkyVDohledu() }
        fun prepocitej() { posuv.removeCallbacks(dohled); posuv.post(dohled) }
        posuv.setOnScrollChangeListener { _, _, _, _, _ -> prepocitej() }
        seznam.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> prepocitej() }
        setContentView(LinearLayout(this).apply {
            setPadding(v.px(110), 0, v.px(96), 0)
            setBackgroundResource(R.drawable.nahradni)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                for ((i, t) in listOf(nadpis, co, nahled, zprava, stav).withIndex()) addView(t, LinearLayout.LayoutParams(MATCH_PARENT, if (t === nahled) v.px(250) else WRAP_CONTENT).apply { topMargin = v.px(listOf(0, 24, 36, 30, 46)[i]) })
            }, LinearLayout.LayoutParams(v.px(600), MATCH_PARENT).apply { rightMargin = v.px(90) })
            addView(posuv, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        })
        cesta += hlavni()
        rovnouNa(intent.getStringExtra(Spousteni.KAM), intent.getIntExtra(Spousteni.KTERY, -1))
        // Uložené snímky videí, která už v projektoru nejsou, by tu zůstávaly navždy.
        Thread { try { Vzhled.uklidNahledu(java.io.File(cacheDir, "nahledy"), Kino.prehled(applicationContext).mapNotNull { it.video.path }.map { java.io.File(it) }) } catch (e: Exception) { /* nevadí, zkusí se příště */ } }.start()
        Kino.naplanuj(applicationContext)
        // Sem místo plochy poslala pojistka: ať je vidět proč, a ne jen že.
        posledniPad = intent.getStringExtra(Pojistka.PROC)
        hledejPriOtevreni()
    }

    private fun hledejPriOtevreni() = prace("Hledám novou verzi…", hledani = true) { hledejNovou() }
    /** Proč se místo plochy otevřelo nastavení. Null = otevřel ho člověk. */
    private var posledniPad: String? = null

    // ---- stránky ----

    /**
     * Hlavní stránka je po oblastech (Fuki 20. 12., issue #49): pod každým řádkem stojí, co je uvnitř, ať se nic nehledá.
     * Plocha je první: Nastavení je i to, co se otevře z Projectivy jako aplikace Fuki Kino, a jedno OK pak vede na plochu.
     */
    private fun hlavni() = Stranka("Nastavení", "Vyber, čeho se změna týká. U lístku pro HDMI, Televize a Plexu stačí na ploše podržet OK.") { listOfNotNull(
        Radek("Otevřít plochu Kino", dal = true, klic = "kino") { startActivity(HlavniPlocha.otevrit(this)) },
        posledniPad?.let { Radek("Plocha se nerozběhla", podpis = "$it. Podrobnosti jsou v Projektor → Hlavní plocha → Co projektor hlásí, vyfoť je Claudovi.", tlumene = true) },
        instalace(),
        *nase(jenNove = true),
        Radek("Plocha", { pocet(Spousteni.listky(this).size, "lístek", "lístky", "lístků") }, "Lístky a vstupy HDMI, vzhled, pozadí a videa, počasí", dal = true, klic = "plocha") { otevri(plocha()) },
        Radek("Televize", { if (volby.tvPrima) "ČT a Prima" else "ČT" }, "Chráněné pořady ČT, Prima sport, zkouška vysílání", dal = true, klic = "televize") { otevri(televize()) },
        Radek("Filmy z Plexu", { if (volby.plexKlic.isEmpty()) "nepřipojeno" else pocet(volby.rady.size, "řada", "řady", "řad") }, "Řady filmů pod lístky, připojení Plexu", dal = true, klic = "plex") { otevri(filmy.stranka); nactiKnihovny() },
        Radek("Projektor", podpis = "Tlačítko Domů, po zapnutí, zhasnutí, teploty a ladění, návrat k Projectivy", dal = true, klic = "projektor") { otevri(projektor()) },
        Radek("Aktualizace a telefon", { "verze ${BuildConfig.VERSION_NAME}" }, "Nová verze, nová videa, nastavení z telefonu", dal = true, klic = "aktualizace") { otevri(aktualizace()) })
    }

    private fun instalace() = nabidka?.let { n -> Radek("Nainstalovat novou verzi 0.${n.cislo}", klic = "instalace") { prace("Stahuji novou verzi…") {
        val okno = Aktualizace.priprav(applicationContext, n)
        runOnUiThread { instaluj(okno, "Nová verze") }
    } } }

    /**
     * Okno instalátoru Androidu. Stahování trvá: kdo mezitím odešel (třeba na Xbox), tomu instalátor do hry nevyskočí.
     * Stažený a ověřený soubor zůstane a příští OK ho použije hned. Běží na hlavním vlákně, proto si chyby chytá samo.
     */
    private fun instaluj(okno: Intent, co: String) {
        if (zastaveno || isDestroyed) { rekni("$co je stažená. Instalaci pustíš dalším OK."); return }
        try { startActivity(okno) }
        catch (e: android.content.ActivityNotFoundException) { rekni("Instalaci nejde otevřít, projektor na to nic nemá") }
        catch (e: SecurityException) { rekni("Instalaci projektor nedovolil") }
    }

    private fun plocha() = Stranka("Plocha", "Všechno, co je vidět na úvodní obrazovce.") { listOf(
        Radek("Lístky na ploše", { pocet(Spousteni.listky(this).size, "lístek", "lístky", "lístků") }, "Pořadí, přidat, odebrat a vstup HDMI", dal = true) { otevri(listky.stranka) },
        Radek("Seznam aplikací", { seznamAplikaci().let { s -> listOfNotNull(s.hlavni.size.takeIf { it > 0 }?.let { pocet(it, "hlavní", "hlavní", "hlavních") }, s.skryte.size.takeIf { it > 0 }?.let { pocet(it, "skrytá", "skryté", "skrytých") }).joinToString(", ") } }, "Které aplikace jsou v lístku Aplikace první a které vůbec", dal = true) { otevri(aplikaceVse()) },
        Radek("Vzhled plochy", { Podoba.VYBER.first { it.first == volby.podoba.vyber }.second }, "Vybraný lístek, záře, velikost lístků", dal = true) { otevri(vzhled()) },
        Radek("Pozadí a videa", { if (volby.vlastni.isEmpty()) "" else "s vlastními videi" }, "Která videa hrají a v jakém pořadí", dal = true) { otevri(pozadi()) },
        vyber("Střídat videa", STRIDANI, { "po $it s" }, { volby.stridani }) { volby.stridani = it },
        Radek("Počasí a kalendář", { volby.mesto.substringBefore(',') }, dal = true) { otevri(pocasi()) })
    }

    private fun televize() = Stranka("Televize", "Co hraje v lístku Televize. Stanice přepínáš přímo v něm.") { listOf(
        prepinac("Chráněné pořady ČT", "Televize hraje ČT s ochranou, i pořady, kde byla místo obrazu cedule. Když to nejde, hraje obyčejně.", { volby.tvChranene }) { volby.tvChranene = it },
        prepinac("Prima sport v Televizi", "Na porovnání: vlastní přehrávání a aplikace prima+, na konci seznamu stanic", { volby.tvPrima }) { volby.tvPrima = it },
        Radek("Zkouška TV", { "ČT sport a ČT2" }, "Jestli projektor přehraje živé vysílání", dal = true) { startActivity(Intent(this, ZkouskaTv::class.java)) })
    }

    private fun projektor() = Stranka(PROJEKTOR, "Jak se Kino chová k ovladači a k projektoru, když se na nic nesahá.") { listOfNotNull(
        Radek("Hlavní plocha", { HlavniPlocha.stav(this).jmeno }, "Co naběhne po zapnutí projektoru", dal = true, klic = "hlavni") { otevri(hlavniPlocha()) },
        Radek("Tlačítko Domů", { if (!Domu.povolena(this)) "nastavit na Kino" else if (volby.domu) "‹  otevře Kino  ›" else "‹  otevře Projectivy  ›" }, "Na ovladači", zmen = if (Domu.povolena(this)) { _ -> domu() } else null) { domu() },
        prepinac("Druhé Domů vrátí zpět", if (domuBezi()) "Na ploše Kino tě Domů vrátí tam, odkud jsi přišel: do hry, na televizi nebo do aplikace" else DOMU_NEBEZI, { volby.domuZpet }) { volby.domuZpet = it },
        prepinac("Panel přes hru", if (domuBezi()) "Podrž Domů: lístky, hodiny, vzkazy a nákup se ukážou přes obraz a hra běží dál. Šipky a OK přepnou jinam, Zpět zavře." else DOMU_NEBEZI, { volby.panel }) { volby.panel = it },
        Radek("Zkusit panel", podpis = "Ukáže ho na půl minuty i tady. Zavřeš ho tlačítkem Zpět.", klic = "panel") {
            val d = Domu.ziva
            if (d == null) rekni("Nejdřív v Usnadnění zapni „${getString(R.string.domu)}“") else { d.panel.schovej(); d.panel.ukaz() }
        },
        if (HlavniPlocha.zapnuta(this)) null else Radek("Po zapnutí projektoru", { if (volby.poZapnuti) "‹  otevře Kino  ›" else "‹  nechá Projectivy  ›" },
            if (PoZapnuti.vypnulaPojistka(this)) "Vypnulo se samo: plocha se po zapnutí dvakrát nerozběhla" else "Po startu i po probuzení ze spánku", zmen = { PoZapnuti.nastav(this, !volby.poZapnuti) }) { PoZapnuti.nastav(this, !volby.poZapnuti) },
        vyber("Klidová obrazovka", KLID, { "po $it min" }, { volby.klid }) { volby.klid = it },
        vyber("Zhasnout obraz", ZHASNOUT, { "po $it min" }, { volby.zhasnout }, "Černo a tlumené hodiny, video se zastaví") { volby.zhasnout = it },
        Radek(TEPLOTY, { if (cerstve) Teploty.shrnuti(teploty).slovy else "" }, "Laser, barevné kolo, procesor a ventilátor", dal = true, klic = "teploty") { startActivity(Intent(this, TeplotyObrazovka::class.java)) },
        Radek(ZAZNAM, { if (volby.mereni) "" else "vypnuto" }, "Graf každého zapnutí, porovnání s destičkou a bez ní, tabulka do telefonu", dal = true, klic = "zaznam") { otevri(zaznamTeplot()); nactiBehy() },
        Radek("Ladění", { Stitek.ROHY.first { it.first == volby.roh }.let { if (it.first == 0) "" else "teplota ${it.second}" } }, "Teplota laseru, jas a rozlišení v rohu přes hru i film", dal = true, klic = "ladeni") { otevri(ladeni()) },
        Radek("Titulky ke hrám z telefonu", { Titulky.stav(Domu.povolena(this), volby.titulky, Domu.ziva?.titulkyPrijima) },
            "Český překlad z aplikace PlayCaption v telefonu, přes obraz z Xboxu", zmen = if (Domu.povolena(this)) { _ -> titulky() } else null, klic = "titulky") { titulky() },
        Radek("Zkusit titulek", podpis = "Na půl minuty ukáže zkušební text. Přepni mezitím na Xbox a uvidíš, jestli je přes hru.", klic = "titulek") {
            val d = Domu.ziva
            if (d == null) rekni("Nejdřív v Usnadnění zapni „${getString(R.string.domu)}“")
            else { d.ukazTitulek(Titulky.Titulek(0, "Zkušební titulek z Kina.\nKdyž ho vidíš přes hru, půjde to.", 30_000)); rekni("Titulek svítí půl minuty, přepni na Xbox") }
        },
        Radek("Nastavení projektoru", podpis = "Obraz, síť, Usnadnění a servisní menu, bez cesty přes Projectivy", dal = true, klic = "menu") { otevri(menuProjektoru()) },
        Radek("Nouzový návrat k Projectivy", dal = true) { otevri(potvrd("Nouzový návrat", "Kino přestane být hlavní plochou, tlačítko Domů přestane otevírat Kino, po zapnutí zůstane Projectivy a hned se otevře. Nic se nesmaže. Zpátky to zapneš v Nastavení → Projektor.", "Vrátit Projectivy") {
            Kino.nouze(this)
            Spousteni.aplikaci(this, Kino.PROJECTIVY)?.let { rekni("Projectivy: $it") }
        }) })
    }

    // ---- hlavní plocha ----

    private fun hlavniPlocha() = Stranka("Hlavní plocha", "Co projektor ukáže hned po zapnutí. Projectivy ani plocha Xiaomi se tím nemažou, jen se samy neukážou.") {
        val ano = HlavniPlocha.zapnuta(this)
        val s = HlavniPlocha.stav(this)
        listOfNotNull(
            prepinac("Kino jako hlavní plocha", when {
                !ano -> "Projektor naběhne rovnou do Kina a Domů ho otevře vždycky"
                s.kdo == HlavniPlocha.Kdo.KINO -> "Hotovo, Android otevírá Kino"
                s.kdo == HlavniPlocha.Kdo.ZEPTA_SE -> "Ještě ho jednou vyber v okně Androidu, řádek níž"
                else -> "Přednost má v Androidu ${s.jmeno}. Kino se přes ni po zapnutí otevře samo."
            }, { ano }) { HlavniPlocha.nastav(this, it); kresli() },
            if (ano && s.kdo == HlavniPlocha.Kdo.ZEPTA_SE) Radek("Vybrat Kino natrvalo", { "okno Androidu" }, "Označ v něm Kino a zmáčkni pravé tlačítko (Vždy). Levé platí jen jednou.", dal = true, klic = "vybrat") { startActivity(HlavniPlocha.vybrat()) } else null,
            if (ano && !Domu.povolena(this)) Radek("Služba Kina neběží", { "zapnout" }, "V Usnadnění zapni „${getString(R.string.domu)}“", dal = true, klic = "sluzba") { rekni(Domu.otevriNastaveni(this) ?: "Zapni „${getString(R.string.domu)}“") } else null,
            if (ano && HlavniPlocha.projectivyHlida(this)) Radek("Projectivy pořád hlídá Domů", { "vypnout" }, "V Usnadnění vypni Projectivy a nech zapnuté „${getString(R.string.domu)}“", dal = true, klic = "projectivy") { rekni(Domu.otevriNastaveni(this) ?: "Vypni tam Projectivy") } else null,
            vstupPres(),
            Radek("Zkusit vstup HDMI ${vstup()}", podpis = "Přepne tam jen způsobem z řádku nad tím, žádný jiný nezaskočí. Zpátky tlačítkem Domů.", klic = "zkusit") { Spousteni.zkusHdmi(this, vstup())?.let { rekni(it) } },
            Radek("Co projektor hlásí", podpis = "Kdo se o hlavní plochu hlásí. Kdyby něco nesedělo, vyfoť to Claudovi.", dal = true, klic = "plochy") { otevriPlochy() })
    }

    /** Vstup, na který vede první lístek pro HDMI, u Fukiho Xbox. */
    private fun vstup() = Spousteni.listky(this).firstOrNull { it.druh == "hdmi" }?.cil?.toIntOrNull() ?: 1

    /** Bez Projectivy musí na HDMI vést jiná cesta. Která na projektoru funguje, ukáže jen zkouška. */
    private fun vstupPres(): Radek {
        val cesty = Spousteni.cestyHdmi(this, vstup())
        return vyber("Na HDMI přepíná", listOf("" to "samo (${cesty.first().jmeno})") + cesty.map { it.klic to it.jmeno }, { it }, { volby.hdmiCesta }, "Aby to šlo i bez Projectivy, vyber jinou a zkus ji") { volby.hdmiCesta = it }
    }

    private fun otevriPlochy() {
        var ted: List<String>? = null
        val denik = Zaznam.precti(this).takeLast(16)
        val s = Stranka("Co projektor hlásí", "Hlavní plochy a vstupy, jak je vidí Android.") { listOf(Radek("Hlavní plocha", podpis = ted?.joinToString("\n") ?: "Čtu…"),
            Radek("Deník", podpis = denik.ifEmpty { listOf("zatím nic") }.joinToString("\n"))) }
        otevri(s)
        vedle { val t = HlavniPlocha.hlaseni(applicationContext); runOnUiThread { ted = t; if (!isDestroyed && tady === s) kresli() } }
    }

    private fun menuProjektoru() = Stranka("Nastavení projektoru", "Obrazovky samotného projektoru. Zpátky do Kina vede Domů.") {
        MenuProjektoru.nacti(this).map { m -> Radek(m.jmeno, podpis = m.podpis, dal = true) { if (m.zprava) sendBroadcast(m.zamer) else Spousteni.system(this, m.zamer)?.let { rekni("${m.jmeno}: $it") } } }
            .ifEmpty { listOf(Radek("Projektor nic nenabízí", tlumene = true)) }
    }

    // ---- záznam teplot ----

    /** Null = ještě se čte. */
    private var behy: List<Merak.Souhrn>? = null
    private var celkemMs = 0L

    private fun nactiBehy() = vedle {
        val vse = Merak.prehled(applicationContext)
        runOnUiThread { behy = vse.take(BEHU); celkemMs = vse.sumOf { it.provozMs }; if (!isDestroyed && tady.nadpis == ZAZNAM) { tady.co = zaznamCo(vse.size); kresli() } }
    }
    private fun zaznamCo(kolik: Int) = "Dokud projektor svítí, zapíše se každou minutu, jak je teplý." + if (kolik == 0) "" else " Zatím $kolik× zapnutý, dohromady ${Mereni.doba(celkemMs)}."

    private fun zaznamTeplot() = Stranka(ZAZNAM, zaznamCo(0)) { listOfNotNull(
        vyber("Co je teď na projektoru", Mereni.NAZVY.map { it to Mereni.popis(it) }, { it }, { volby.mereniNazev }, "Název dostane tohle zapnutí a všechna další, dokud ho nezměníš") { volby.mereniNazev = it; vedle { Merak.prejmenujBezici(applicationContext); runOnUiThread { nactiBehy() } } },
        Radek("Tabulka do telefonu", { "QR kód" }, "Soubor CSV pro Excel a pro Clauda, jde tam i napsat vlastní název", dal = true, klic = "csv") { startActivity(Intent(this, PresTelefon::class.java).putExtra(PresTelefon.MERENI, true)) },
        prepinac("Zapisovat teploty", "Uložená měření zůstanou, i když to vypneš", { volby.mereni }) { volby.mereni = it },
        if (volby.mereni && !Domu.povolena(this)) Radek("Při hraní se nemusí měřit", { "zapnout" }, "V Usnadnění zapni „${getString(R.string.domu)}“, ať Kino běží pořád", dal = true, klic = "sluzba") { rekni(Domu.otevriNastaveni(this) ?: "Zapni „${getString(R.string.domu)}“") } else null) +
        (behy?.map { b -> Radek("${b.kdy}   ${Mereni.popis(b.nazev)}", { Mereni.doba(b.provozMs) }, b.laser, dal = true, klic = "beh.${b.cislo}") { GrafObrazovka.otevri(this, b.cislo) } }
            ?.ifEmpty { listOf(Radek("Zatím žádné měření", podpis = "První přibude do minuty, když projektor teploty hlásí", tlumene = true)) } ?: listOf(Radek("Čtu uložená měření…", tlumene = true)))
    }

    // ---- ladění ----

    private fun ladeni() = Stranka("Ladění", "Malý štítek v rohu přes cokoli, co je zrovna na plátně. Kreslí ho stejná služba jako panel přes hru.") { listOf(
        if (Domu.povolena(this)) vyber("Zobrazit teplotu", Stitek.ROHY, { "" }, { volby.roh }, "Teplejší z obou laserů, obnovuje se po dvou vteřinách") { volby.roh = it; Domu.ziva?.stitek?.nastav() }
        else Radek("Zobrazit teplotu", { "zapnout službu" }, "Přes obraz smí kreslit jen služba usnadnění") { volby.roh = Stitek.VPRAVO_NAHORE; rekni(Domu.otevriNastaveni(this) ?: "V Usnadnění zapni „${getString(R.string.domu)}“") },
        prepinac("Přidat rozlišení", "Vstup puštěný z Kina ukáže celý signál, třeba 3840 × 2160  60 Hz  HDR. Jinak velikost videa.", { volby.rohRozliseni }) { volby.rohRozliseni = it; Domu.ziva?.stitek?.nastav() },
        prepinac("Přidat jas laseru", "Jak silně projektor zrovna svítí", { volby.rohJas }) { volby.rohJas = it; Domu.ziva?.stitek?.nastav() },
        Radek("Co projektor hlásí", podpis = "Hodnoty obrazu a jasu, jak je projektor dává. Hodí se, když něco nesedí.", dal = true, klic = "hlaseni") { otevriHlaseni() })
    }

    /** Čte se mimo hlavní vlákno. Hodnoty z HDMI jsou z chvíle, kdy byl na plátně vstup: v nastavení už vidět nejsou. */
    private fun otevriHlaseni() {
        var ted: List<String>? = null
        val s = Stranka("Co projektor hlásí", "Na rozlišení z Xboxu zapni „Přidat rozlišení“, přepni na chvilku na Xbox a vrať se sem. Kdyby něco nesedělo, vyfoť to Claudovi.") {
            val mimo = Signal.mimoKino
            listOf(Radek("Teď v Kinu", podpis = ted?.joinToString("\n") ?: "Čtu…"),
                Radek("Naposledy mimo Kino", { mimo?.let { java.text.SimpleDateFormat("H:mm", java.util.Locale.ROOT).format(java.util.Date(it.first)) }.orEmpty() }, mimo?.second?.joinToString("\n") ?: "zatím nic"))
        }
        otevri(s)
        vedle { val t = Signal.syrove(); runOnUiThread { ted = t; if (!isDestroyed && tady === s) kresli() } }
    }

    // ---- teploty ----

    /** Poslední měření pro řádek na stránce Projektor. Čte se mimo hlavní vlákno: pomalý ovladač by jinak zasekl celé nastavení. */
    private var teploty: List<Teploty.Udaj> = emptyList()
    private var meri = false
    /** Kdy přišlo poslední měření podle [Teploty.hodiny]. Nula = ještě žádné. */
    private var zmereno = 0L
    private val cerstve get() = Teploty.cerstve(Teploty.hodiny(), zmereno)

    private fun merTeploty() {
        if (meri || tady.nadpis != PROJEKTOR) return
        meri = true
        vedle {
            val t = Teploty.nacti()
            runOnUiThread {
                meri = false
                if (isDestroyed) return@runOnUiThread
                teploty = t; zmereno = Teploty.hodiny()
                obnovHodnoty()
            }
        }
    }

    /** Vlákno, které aplikaci nebrání skončit, kdyby ho ovladač zdržel. */
    private fun vedle(co: () -> Unit) = Thread({ try { co() } catch (e: Exception) { runOnUiThread { meri = false } } }, "teploty").apply { isDaemon = true }.start()

    private fun aktualizace() = Stranka("Aktualizace a telefon", "Odkazy, město a vlastní jména lístků nastavíš nejlíp telefonem.") { listOfNotNull(
        instalace(),
        *nase(jenNove = false),
        Radek("Zkontrolovat nová videa a verzi", klic = "kontrola") { prace("Kontroluji GitHub…", hledani = true) { Kino.zkontroluj(applicationContext); hledejNovou() } },
        Radek("Nastavit z telefonu", { "QR kód" }, dal = true, klic = "telefon") { naTelefon() },
        Radek("Novinky", podpis = "Co přibylo v posledních verzích", dal = true, klic = "novinky") { otevri(novinky()) },
        Radek("Paměť aplikace", { pamet() }, "Kolik si Kino právě bere z paměti projektoru", klic = "pamet"))
    }

    /** Celá aplikace i s obrazem a videem, a kolik z toho je vlastní paměť programu proti stropu, který jí Android dává. */
    private fun pamet(): String {
        val m = android.os.Debug.MemoryInfo().also { android.os.Debug.getMemoryInfo(it) }
        val r = Runtime.getRuntime()
        return "${m.totalPss / 1024} MB, program ${(r.totalMemory() - r.freeMemory()) shr 20} z ${r.maxMemory() shr 20} MB"
    }

    /** Jeden řádek na záznam: datum a pod ním, co přibylo. Na řádky se jen najíždí, nic nedělají. */
    private fun novinky() = Stranka("Novinky", "Co přibylo v posledních verzích, nejnovější nahoře. Máš verzi ${BuildConfig.VERSION_NAME}.") {
        Novinky.vse(this).map { z -> Radek(z.kdy.ifEmpty { "Novinky" }, podpis = z.co.joinToString("\n") { "•  $it" }) }.ifEmpty { listOf(Radek("Zatím tu nic není")) }
    }

    private val filmy = Poradi("Filmy z Plexu", "Řady pod lístky v tomhle pořadí. Další díl filmové série se ukáže sám mezi rozkoukanými.", { volby.rady }, { f -> f(volby.rady)?.let { volby.rady = it; true } ?: false }, { it.jmeno }, {
        when (it.druh) { "rozkoukane" -> "co máš rozkoukané"; "nove" -> "ze všech knihoven"; "stihnu" -> "podle času"; else -> "novinky z knihovny" }
    }) { listOfNotNull(
        if (volby.rady.size < Rada.NEJVYS) Radek("Přidat řadu", dal = true) { otevri(dalsiRada()); nactiKnihovny() } else null,
        if (volby.plexKlic.isEmpty()) Radek("Připojit Plex", dal = true) { startActivity(Intent(this, PresPlex::class.java)) }
        else Radek("Odpojit Plex", dal = true) { otevri(potvrd("Odpojit Plex", "Filmy z plochy zmizí, dokud se znovu nepřihlásíš kódem.", "Odpojit") { Plex(Kino.sit(this), volby).odhlas(); knihovny = null; zpet(); rekni("Plex je odpojený") }) })
    }

    private fun dalsiRada() = Stranka("Přidat řadu", "Přidá se na konec, pořadí pak změníš.") {
        val je = volby.rady.map { it.druh to it.klic }
        val k = knihovny?.takeIf { knihovnyCi == volby.plexKlic }
        (Rada.VYCHOZI + Rada.STIHNU + k.orEmpty().map { Rada("knihovna", it.klic, it.jmeno.trim().take(40)) }).filter { it.druh to it.klic !in je && it.jmeno.isNotEmpty() }
            .map { r -> Radek(if (r.druh == "knihovna") "Knihovna ${r.jmeno}" else r.jmeno) { volby.rady = volby.rady + r; zpet() } } +
            listOfNotNull(when {
                volby.plexKlic.isEmpty() -> Radek("Knihovny uvidíš po připojení Plexu") { zpet() }
                chybaPlexu -> Radek("Plex neodpovídá, zkusit znovu") { nactiKnihovny() }
                k == null -> Radek("Zjišťuji, co v Plexu je…")
                k.all { ("knihovna" to it.klic) in je } -> Radek("Všechny knihovny už na ploše jsou") { zpet() }
                else -> null
            })
    }

    private val listky = Poradi("Lístky na ploše", "Vstup HDMI změníš přímo u lístku, jméno v telefonu.", { Spousteni.listky(this) }, { f -> synchronized(Volby.LISTKY) { f(Spousteni.listky(this))?.let { volby.listky = it; true } ?: false } }, { it.jmeno }, {
        when (it.druh) { "hdmi" -> "vstup HDMI ${it.cil}"; "vse" -> "všechny aplikace"; "nastaveni" -> "tohle nastavení"; "doma" -> "vzkazy, nákup a myčka"; "tv" -> "živě stanice ČT"; else -> if (aplikace.any { a -> a.balicek == it.cil }) "aplikace" else "v projektoru není" }
    }, { if (it.druh == "nastaveni") "Nastavení pak otevřeš jen z Projectivy jako aplikaci Fuki Kino." else "" },
        { l -> if (l.druh == "hdmi") listOf(Uprava<Listek>("Vstup", { "HDMI ${it.cil}" }, "Na který vstup projektoru lístek přepne", "Jiný volný vstup není, HDMI 1 až ${Listek.VSTUPU} už svůj lístek mají", { if (it.jmeno == "HDMI ${it.cil}") "Lístek teď přepíná na HDMI ${it.cil}" else "${it.jmeno} teď přepíná na HDMI ${it.cil}" }, ::dalsiVstup)) else emptyList() }) { listOfNotNull(
        if (Spousteni.listky(this).size < Listek.NEJVYS) Radek("Přidat lístek", dal = true) { otevri(dalsiListek()) } else null,
        Radek("Vrátit výchozí lístky", dal = true) { otevri(potvrd("Výchozí lístky", "Vrátí se Plex, YouTube, Xbox, Aplikace a Nastavení. Tvoje pořadí a jména se zahodí.", "Vrátit") { synchronized(Volby.LISTKY) { volby.listky = emptyList() }; zpet() }) })
    }

    /**
     * Lístek pro HDMI přepne na další vstup, který ještě svůj lístek nemá ([Listek.dalsiVstup]). Jméno a obrázek
     * zůstávají (Xbox je pořád Xbox), jen lístek pojmenovaný podle vstupu se přejmenuje s ním. Null = volný vstup není.
     */
    private fun dalsiVstup(o: Int, ted: List<Listek>, k: Int): Listek? = Listek.dalsiVstup(ted, k, o)?.let { c ->
        val l = ted[k]
        if (l.jmeno == "HDMI ${l.cil}") Spousteni.novy(this, "hdmi", c, "HDMI $c") else l.copy(cil = c)
    }

    /**
     * Nabídka mohla zestárnout: lístek Doma se přidává sám, ukládá i telefon. Proto se místo i to, jestli lístek na ploše
     * už není, ověřuje znovu těsně před zápisem. Vrací větu pro člověka, prázdnou = přidáno.
     */
    private fun pridejListek(l: Listek): String = synchronized(Volby.LISTKY) {
        val ted = Spousteni.listky(this)
        when {
            ted.any { it.druh == l.druh && it.cil == l.cil } -> "${l.jmeno} už na ploše je"
            ted.size >= Listek.NEJVYS -> "Plocha je plná, víc než ${Listek.NEJVYS} lístků se na ni nevejde"
            else -> { if (l.druh == "doma") volby.domaZna = true; if (l.druh == "tv") volby.tvZna = true; volby.listky = ted + l; "" }
        }
    }

    private fun dalsiListek() = Stranka("Přidat lístek", "Přidá se na konec, pořadí pak změníš.") {
        val je = Spousteni.listky(this).map { it.druh to it.cil }
        ((1..Listek.VSTUPU).map { Spousteni.novy(this, "hdmi", "$it", "HDMI $it") } + Spousteni.novy(this, "vse", "", "Aplikace") + Spousteni.novy(this, "nastaveni", "", "Nastavení") + Tv.LISTEK + listOfNotNull(Doma.LISTEK.takeIf { Doma.pripojeno(this) }) + aplikace.map { Spousteni.novy(this, "app", it.balicek, it.jmeno) })
            .filter { it.druh to it.cil !in je && it.jmeno.isNotEmpty() }
            .map { l -> Radek(l.jmeno, { when (l.druh) { "hdmi" -> "vstup"; "vse" -> "všechny aplikace"; "nastaveni" -> "tohle nastavení"; "doma" -> "vzkazy, nákup a myčka z domácího panelu"; "tv" -> "živě stanice ČT"; else -> "" } }) { pridejListek(l).let { proc -> zpet(); rekni(proc) } } }
            .ifEmpty { listOf(Radek("Všechno už na ploše je") { zpet() }) }
    }

    private fun seznamAplikaci() = SeznamAplikaci.rozdel(aplikace, volby.aplikaceHlavni, volby.aplikaceSkryte)

    /** Podle abecedy, ne v pořadí ze seznamu: řádek by jinak při přepínání utíkal ovladači pod rukama. */
    private fun aplikaceVse() = Stranka("Seznam aplikací", "Co ukáže lístek Aplikace. Šipkami do stran vybereš kde, OK otevře pořadí a lístek na plochu.") {
        aplikace.map { a -> Radek(a.jmeno, { "‹  ${seznamAplikaci().kde(a.balicek).popis}  ›" }, zmen = { o -> presunAplikaci(a, o) }, klic = "aplikace.${a.balicek}") { otevri(aplikaceJedna(a)) } }
    }

    private fun presunAplikaci(a: Spousteni.Aplikace, o: Int) = SeznamAplikaci.Kde.values().let { k -> SeznamAplikaci.presun(volby, a.balicek, k[(seznamAplikaci().kde(a.balicek).ordinal + o + k.size) % k.size]) }

    private fun aplikaceJedna(a: Spousteni.Aplikace) = Stranka(a.jmeno, "Kde bude v seznamu, který otevírá lístek Aplikace.") {
        val s = seznamAplikaci()
        val kde = { o: Int -> presunAplikaci(a, o); rekni(""); kresli() }
        val posun = { o: Int ->
            val n = SeznamAplikaci.posun(volby.aplikaceHlavni, a.balicek, o, aplikace.map { it.balicek }.toSet())
            if (n == null) rekni(if (o < 0) "${a.jmeno} už je první" else "${a.jmeno} už je poslední z hlavních") else { volby.aplikaceHlavni = n; rekni("") }
        }
        listOfNotNull(
            Radek("Ukázat", { "‹  ${seznamAplikaci().kde(a.balicek).popis}  ›" }, "Hlavní jsou nahoře, ostatní pod nimi podle abecedy", zmen = kde, klic = "kde") { kde(1) },
            if (s.kde(a.balicek) == SeznamAplikaci.Kde.HLAVNI) Radek("Pořadí mezi hlavními", { seznamAplikaci().hlavni.let { h -> "‹  ${h.indexOfFirst { it.balicek == a.balicek } + 1}. z ${h.size}  ›" } }, "Vlevo dopředu, vpravo dozadu", zmen = posun, klic = "poradi") { posun(-1) } else null,
            if (Spousteni.listky(this).none { it.druh == "app" && it.cil == a.balicek }) Radek("Přidat i na plochu", podpis = "Vlastní lístek vedle Xboxu a Televize", klic = "plocha") { pridejListek(Spousteni.novy(this, "app", a.balicek, a.jmeno)).let { proc -> kresli(); rekni(proc.ifEmpty { "${a.jmeno} je na ploše" }) } } else null)
    }

    /** Vzhled lístků. Každá změna se hned uloží a náhled vlevo ji ukáže, na plochu se kvůli tomu chodit nemusí. */
    private fun vzhled() = Stranka("Vzhled plochy", "Změnu uvidíš hned v náhledu, dřív než se vrátíš na plochu.", nahled = true) {
        // Popis rozložení závisí na velikosti lístků, proto se po každé změně stránka nakreslí znovu.
        fun zmen(f: (Podoba) -> Podoba) { volby.podoba = f(volby.podoba); rekni(""); kresli() }
        val podoba = volby.podoba
        val listku = Spousteni.listky(this).size
        val velkych = podoba.velkych(listku)
        val zar = { o: Int -> volby.podoba.let { p ->
            if (p.vyber == Podoba.NATRZENY) rekni("Záři má jen volba „natržený a záře“ a „rámeček a záře“")
            else Podoba.ZARE.let { z -> zmen { it.copy(zare = z[((z.indexOf(p.zare).coerceAtLeast(0) + o) % z.size + z.size) % z.size]) } }
        } }
        listOf(
            vyber("Vybraný lístek", Podoba.VYBER, { "" }, { volby.podoba.vyber }, "Jak poznáš, na kterém stojíš") { v -> zmen { it.copy(vyber = v) } },
            Radek("Síla záře", { volby.podoba.let { if (it.vyber == Podoba.NATRZENY) "bez záře" else "‹  ${it.zare} %  ›" } }, "Světlo kolem vybraného lístku", zmen = zar) { zar(1) },
            Radek("Ostatní lístky", { if (volby.podoba.tlumit) "‹  ztlumit  ›" else "‹  nechat svítit  ›" }, "Lístky, na kterých zrovna nestojíš", zmen = { zmen { it.copy(tlumit = !it.tlumit) } }) { zmen { it.copy(tlumit = !it.tlumit) } },
            vyber("Pruh pod lístky", Podoba.PRUH.mapIndexed { i, t -> i to t }, { "" }, { volby.podoba.pruh }, "Sklo kolem lístků. Za ním hraje video.") { v -> zmen { it.copy(pruh = v) } },
            vyber("Velikost lístků", Podoba.VELIKOST.mapIndexed { i, t -> i to t.first }, { "" }, { volby.podoba.velikost }) { v -> zmen { it.copy(velikost = v) } },
            Radek("Rozložení lístků", { if (volby.podoba.utrzky) "‹  velké a útržky  ›" else "‹  všechny stejné  ›" }, when {
                !podoba.utrzky -> "Co se nevejde, je za okrajem a pruh se posouvá"
                velkych >= listku -> "Teď se vejdou všechny celé, útržky nejsou potřeba"
                !podoba.vejdouSe(listku) -> "Teď: ${pocet(velkych, "velký", "velké", "velkých")}, ostatní jako útržek. Ani tak se všechny nevejdou, řada se posouvá."
                else -> "Teď: ${pocet(velkych, "velký", "velké", "velkých")}, ostatní jako útržek s ikonou. Na kterém stojíš, ten se zvětší."
            }, zmen = { zmen { it.copy(utrzky = !it.utrzky) } }) { zmen { it.copy(utrzky = !it.utrzky) } },
            Radek("Vrátit výchozí vzhled") { volby.podoba = Podoba(); kresli(); rekni("Vzhled je zase výchozí") })
    }

    private fun pozadi() = Stranka("Pozadí", "Co hraje za lístky.") { listOf(
        Radek("Videa", { Kino.prehled(this).let { p -> if (p.isEmpty()) "žádná" else "hraje ${p.count { it.hraje }} z ${p.size}" } }, "Prohlédnout, pustit, vypnout, smazat a pořadí", dal = true) { otevri(videa()) },
        Radek("Vlastní videa", { when {
            !Vlastni.povoleno(this) -> "povolit"
            volby.vlastni.isEmpty() -> "nepoužívat"
            else -> Vlastni.videa(volby.vlastni).size.let { if (it == 0) "složka je prázdná" else pocet(it, "video", "videa", "videí") }
        } }, "Ze složky v projektoru", dal = true) {
            if (Vlastni.povoleno(this)) otevriSlozky() else requestPermissions(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE), 1)
        },
        vyber("Zvuk videí", ZVUK, { "na $it %" }, { volby.zvuk }, "Když ho video má. V klidu a u filmů je ticho.") { volby.zvuk = it },
        prepinac("Plynulé opakování", "Vypni, jen kdyby se videa sekala nebo nebyla vidět", { volby.plynule }) { volby.plynule = it },
        prepinac("Video podle lístku", "Vybraný lístek hned pustí svoje video", { volby.podleKarty }) { volby.podleKarty = it },
        prepinac("Vánoce", "Od 1. 12. do 6. 1.: videa, filmy z Plexu a odpočet", { volby.vanoce }) { volby.vanoce = it })
    }

    /** Všechna videa v projektoru jako mřížka snímků. Vlevo je větší snímek toho, na kterém ovladač stojí. */
    private fun videa() = Stranka("Videa na pozadí", "Šipkami vyber video, OK otevře, co s ním jde udělat. Číslo je pořadí, ve kterém se střídají.") {
        val smazana = volby.videaSmazana
        listOf(vyber("Pořadí", listOf(false to "popořadě", true to "náhodně"), { "" }, { volby.videaNahodne }, "Jak se videa na ploše střídají") { volby.videaNahodne = it }) +
            Kino.prehled(this).mapIndexed { i, x -> Radek(x.jmeno, { if (x.zGitHubu) x.stav else "${x.stav}, vlastní" }, video = x.video, dlazdice = true, znacka = "${i + 1}", tlumene = !x.hraje, klic = x.klic) { otevri(video(x)) } }
                .ifEmpty { listOf(Radek("V projektoru zatím žádné video není")) } +
            listOfNotNull(if (smazana.isEmpty()) null else Radek("Vrátit smazaná videa", { smazana.sorted().joinToString() }, "Stáhnou se znovu při příští kontrole") {
                // Čeká na rozdělanou kontrolu videí stejně jako mazání, proto bokem.
                rekni("Vracím smazaná videa…")
                Thread {
                    Kino.vratSmazana(applicationContext)
                    runOnUiThread { if (!isDestroyed) { kresli(); rekni("Smazaná videa se stáhnou při příští kontrole") } }
                }.start()
            })
    }

    private fun video(x: Kino.Polozka) = Stranka(x.jmeno, if (x.zGitHubu) "Video z GitHubu. Teď: ${x.stav}." else "Vlastní video ze složky v projektoru. Teď: ${x.stav}.") { listOfNotNull(
        Radek("Přehrát na ploše", podpis = "Otevře plochu a pustí ho hned, i když je vypnuté", video = x.video) { Plocha.ukazat = x.video; startActivity(HlavniPlocha.otevrit(this)) },
        Radek(if (x.vypnute) "Zapnout" else "Vypnout", podpis = if (x.vypnute) "Bude se zase střídat s ostatními" else "Na ploše nebude hrát, v projektoru zůstane", video = x.video) {
            Kino.vypni(applicationContext, x.klic, !x.vypnute); zpet(); rekni("${x.jmeno}: ${if (x.vypnute) "zapnuto" else "vypnuto"}")
        },
        Radek("Posunout dřív", podpis = "Při střídání popořadě přijde na řadu dřív", video = x.video) { posunVideo(x, -1) },
        Radek("Posunout později", podpis = "Při střídání popořadě přijde na řadu později", video = x.video) { posunVideo(x, 1) },
        // Vlastní videa aplikace jen čte. Mazat je může Fuki ve správci souborů.
        if (!x.zGitHubu) null else Radek("Smazat z projektoru", podpis = "Uvolní místo a znovu se nestáhne, dokud ho nevrátíš", dal = true, video = x.video) {
            otevri(potvrd("Smazat ${x.jmeno}", "Video zmizí z projektoru a přestane hrát. Na GitHubu zůstává, vrátíš ho řádkem Vrátit smazaná videa.", "Smazat") {
                // Mazání čeká na rozdělanou kontrolu videí, proto běží bokem. Vlastní vlákno: společná práce na pozadí
                // by ho potichu zahodila, kdyby zrovna něco dělala.
                rekni("Mažu ${x.jmeno}…")
                Thread {
                    val chyba = try { Kino.smaz(applicationContext, x.klic); null } catch (e: Exception) { e.message ?: e.javaClass.simpleName }
                    runOnUiThread { if (!isDestroyed) {
                        if (chyba == null && tady.nadpis == x.jmeno) zpet()
                        rekni(if (chyba == null) "${x.jmeno}: smazáno" else "Smazat se nepovedlo: $chyba")
                    } }
                }.start()
            })
        })
    }

    /** Zůstává na stránce videa: posunout jde několikrát za sebou. */
    private fun posunVideo(x: Kino.Polozka, o: Int) {
        // Mřížka pod touhle stránkou si pamatuje video, ne místo: po návratu stojí ovladač zase na něm, kamkoli se posunulo.
        val misto = Kino.posun(applicationContext, x.klic, o)
        rekni(if (misto == 0) "${x.jmeno} je už ${if (o < 0) "první" else "poslední"}" else "${x.jmeno}: teď $misto. v pořadí")
    }

    private fun otevriSlozky() {
        slozky = null
        otevri(Stranka("Vlastní videa", "Přehraje se všechno, co ve složce je. Složku s celými filmy nevybírej.") {
            val s = slozky
            fun radek(cesta: String, popis: String, hodnota: String) = Radek(popis, { if (volby.vlastni == cesta) "✓  $hodnota" else hodnota }) { volby.vlastni = cesta; zpet() }
            listOf(radek("", "Nepoužívat", "")) + when {
                s == null -> listOf(Radek("Hledám složky s videi…"))
                s.isEmpty() -> listOf(Radek("V projektoru žádná videa nejsou") { zpet() })
                else -> s.map { radek(it.cesta, Vlastni.jmeno(it.cesta), pocet(it.pocet, "video", "videa", "videí")) }
            }
        })
        Thread { val s = try { Vlastni.slozky() } catch (e: Exception) { emptyList() }; runOnUiThread { slozky = s; if (!isDestroyed && tady.nadpis == "Vlastní videa") kresli() } }.start()
    }

    private fun pocasi() = Stranka("Počasí a kalendář", "Dlouhé odkazy a město se píšou v telefonu, ovladačem by to trvalo věčnost.") { listOf(
        naDalku("Město", "Počasí na ploše", { volby.mesto }, { volby.mesto = ""; volby.poloha = "" }),
        naDalku("Vlastní teploměr", "Skutečná teplota místo předpovědi", { if (volby.cidlo.isEmpty()) "" else "připojený" }, { volby.cidlo = "" }),
        naDalku("Rodinný kalendář", "Svátek, dnešek a zítřek", { if (volby.kalendar.isEmpty()) "" else "připojený" }, { volby.kalendar = "" }))
    }

    private fun naDalku(popis: String, podpis: String, je: () -> String, odpoj: () -> Unit) = Radek(popis, { je().ifEmpty { "nenastaveno" } }, podpis, dal = true) {
        if (je().isEmpty()) naTelefon() else otevri(Stranka(popis, je()) { listOf(
            Radek("Změnit v telefonu", dal = true) { naTelefon() },
            Radek("Odpojit") { odpoj(); zpet(); rekni("$popis: odpojeno") }) })
    }

    private fun domu() {
        if (Domu.povolena(this)) volby.domu = !volby.domu
        else { volby.domu = true; rekni(Domu.otevriNastaveni(this) ?: "V Usnadnění zapni „${getString(R.string.domu)}“") }
    }

    /** Titulky kreslí služba usnadnění. Bez ní to nejde, proto vede nejdřív tam. */
    private fun titulky() {
        if (Domu.povolena(this)) { volby.titulky = !volby.titulky; Domu.ziva?.titulky() }
        else { volby.titulky = true; rekni(Domu.otevriNastaveni(this) ?: "V Usnadnění zapni „${getString(R.string.domu)}“") }
    }

    private fun naTelefon() = startActivity(Intent(this, PresTelefon::class.java))

    /**
     * Vlastnost položky seznamu, která jde měnit šipkami vlevo a vpravo. [dalsi] dostane směr, seznam, jaký je právě
     * teď, a místo položky v něm. Vrátí změněnou položku, nebo null = změnit nejde ([nejde] řekne proč).
     */
    private class Uprava<T>(val popis: String, val hodnota: (T) -> String, val podpis: String, val nejde: String, val hotovo: (T) -> String, val dalsi: (Int, List<T>, Int) -> T?)

    private fun potvrd(nadpis: String, co: String, ano: String, akce: () -> Unit) = Stranka(nadpis, co) { listOf(Radek("Nechat být") { zpet() }, Radek(ano) { zpet(); akce() }) }

    /**
     * Seznam, kterému jde měnit pořadí a odebírat položky. Při přesunu šipky hýbou položkou, OK ji položí a Zpět vrátí.
     *
     * Seznam se může změnit, i když je nabídka otevřená (lístek Doma se přidává sám, ukládá i telefon). Proto se nic
     * neukládá naslepo: [zmen] dostane seznam, jaký je právě teď, a vrátí nový, nebo null = nic neměnit. Čtení i zápis
     * dělá volající v jednom kroku. Vrací true, když se zapsalo.
     */
    private inner class Poradi<T>(nadpis: String, co: String, private val cti: () -> List<T>, private val zmen: ((List<T>) -> List<T>?) -> Boolean, private val jmeno: (T) -> String,
        private val popis: (T) -> String, private val varovani: (T) -> String = { "" }, private val upravy: (T) -> List<Uprava<T>> = { emptyList() }, private val dalsi: () -> List<Radek>) {
        private val zmenilSe = "Seznam se mezitím změnil, zkus to znovu"
        private var prac: MutableList<T>? = null
        /** Seznam ve chvíli, kdy přesun začal. Uloží se jen přes něj. */
        private var puvodni: List<T> = emptyList()
        private var odkud = 0
        val stranka = Stranka(nadpis, co) { radky() }

        /** Stránka položky na místě [i], jako by na ni člověk v seznamu zmáčkl OK. Null = taková tam není. */
        fun polozka(i: Int): Stranka? = cti().let { l -> l.getOrNull(i)?.let { akce(i, it, l) } }

        private fun radky(): List<Radek> {
            val p = prac
            val videl = p ?: cti()
            return videl.mapIndexed { i, x -> Radek("${i + 1}.  ${jmeno(x)}", { if (p == null) popis(x) else if (i == tady.misto) "▲ ▼  přesouváš" else "" }, dal = p == null) { otevri(akce(i, x, videl)) } } + if (p == null) dalsi() else emptyList()
        }

        /**
         * Kde je teď položka, kterou člověk vybral na místě [i] seznamu [videl]. Dokud se seznam nezměnil, platí místo:
         * dvě stejné položky (dvakrát HDMI 1) jinak rozlišit nejde. Po změně se hledá položka sama, a když je jich
         * stejných víc nebo zmizela, je to null = nejde to říct jistě.
         */
        private fun kde(ted: List<T>, videl: List<T>, i: Int, x: T): Int? = when {
            ted == videl -> i
            ted.count { it == x } == 1 -> ted.indexOf(x)
            else -> null
        }

        /**
         * Co s položkou. Úprava (třeba jiný vstup HDMI) položku změní a nabídka zůstane otevřená: [i], [x] a [videl]
         * se proto drží aktuální, ať Přesunout a Odebrat potom míří na tu změněnou.
         */
        private fun akce(i0: Int, x0: T, videl0: List<T>): Stranka {
            var i = i0; var x = x0; var videl = videl0
            lateinit var s: Stranka
            s = Stranka(jmeno(x), popis(x)) { // Co se u položky dá nastavit (vstup HDMI), je první. Kvůli tomu sem člověk nejčastěji jde.
                upravy(x).map { u ->
                    val zmena: (Int) -> Unit = { o ->
                        var nasel = false
                        var po: List<T>? = null
                        var kam = 0
                        zmen { ted -> kde(ted, videl, i, x)?.let { k -> nasel = true; u.dalsi(o, ted, k)?.let { nova -> ted.toMutableList().also { it[k] = nova; po = it; kam = k } } } }
                        val p = po
                        if (p == null) rekni(if (nasel) u.nejde else zmenilSe)
                        else { videl = p; i = kam; x = p[kam]; s.nadpis = jmeno(x); s.co = popis(x); kresli(); rekni(u.hotovo(x)) }
                    }
                    Radek(u.popis, { "‹  ${u.hodnota(x)}  ›" }, u.podpis, zmen = zmena) { zmena(1) }
                } + listOf(
                Radek("Přesunout") {
                    val ted = cti()
                    val k = kde(ted, videl, i, x)
                    zpet()
                    if (k == null) rekni(zmenilSe)
                    else { puvodni = ted; prac = ted.toMutableList(); odkud = k; tady.misto = k; presun = this; rekni("Šipkami nahoru a dolů přesouvej, OK položí, Zpět vrátí."); kresli() }
                },
                Radek("Odebrat", podpis = varovani(x)) {
                    var posledni = false
                    val ok = zmen { ted -> kde(ted, videl, i, x)?.let { k -> if (ted.size < 2) { posledni = true; null } else ted.filterIndexed { n, _ -> n != k } } }
                    if (posledni) rekni("Aspoň jedna položka musí zůstat") else { zpet(); rekni(if (ok) "${jmeno(x)}: odebráno" else zmenilSe) }
                }) }
            return s
        }

        fun klavesa(k: Int) {
            val p = prac ?: return
            val i = tady.misto
            when (k) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    val n = if (k == KeyEvent.KEYCODE_DPAD_UP) i - 1 else i + 1
                    if (n in p.indices) { p.add(n, p.removeAt(i)); tady.misto = n; kresli() }
                }
                // Kdyby se seznam mezitím změnil, uložení staré kopie by změnu zahodilo.
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> konec(if (zmen { ted -> p.toList().takeIf { ted == puvodni } }) "Uloženo" else zmenilSe)
                KeyEvent.KEYCODE_BACK -> { tady.misto = odkud; konec("") }
            }
        }

        fun konec(co: String) { prac = null; presun = null; rekni(co); kresli() }
    }

    // ---- řádky ----

    private fun <T> vyber(popis: String, moznosti: List<Pair<T, String>>, jinak: (T) -> String, cti: () -> T, podpis: String = "", zapis: (T) -> Unit): Radek {
        fun nabidka() = cti().let { t -> if (moznosti.any { it.first == t }) moznosti else listOf(t to jinak(t)) + moznosti }
        val zmen = { o: Int -> nabidka().let { m -> zapis(m[(m.indexOfFirst { it.first == cti() } + o + m.size) % m.size].first) } }
        return Radek(popis, { "‹  ${nabidka().first { it.first == cti() }.second}  ›" }, podpis, zmen = zmen) { zmen(1) }
    }

    /** Návrat tlačítkem Domů i panel přes hru dělá služba usnadnění, a jen když jí tlačítko Domů patří. */
    private fun domuBezi() = Domu.povolena(this) && volby.domu

    private fun prepinac(popis: String, podpis: String, cti: () -> Boolean, zapis: (Boolean) -> Unit) =
        Radek(popis, { if (cti()) "‹  zapnuto  ›" else "‹  vypnuto  ›" }, podpis, zmen = { zapis(!cti()) }) { zapis(!cti()) }

    private inner class RadekView(override val r: Radek, private val kolikaty: Int) : LinearLayout(this@Obrazovka), Polozka {
        private val hodnota = v.text(30, Vzhled.DATUM).apply { maxLines = 1; gravity = Gravity.END }

        init {
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            setPadding(v.px(36), v.px(20), v.px(36), v.px(22))
            minimumHeight = v.px(94)
            fun plocha(vybrane: Boolean) = GradientDrawable().apply { cornerRadius = v.px(20).toFloat(); setColor(if (vybrane) 0xF22B3543.toInt() else 0xD91F2630.toInt()); setStroke(v.px(4), if (vybrane) Vzhled.JANTAR else Color.TRANSPARENT) }
            background = StateListDrawable().apply { addState(intArrayOf(android.R.attr.state_focused), plocha(true)); addState(intArrayOf(), plocha(false)) }
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                addView(v.text(34, co = r.popis))
                if (r.podpis.isNotEmpty()) addView(v.text(23, Vzhled.TLUMENA, co = r.podpis), LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = v.px(8) })
            }, LayoutParams(0, WRAP_CONTENT, 1f))
            addView(hodnota, LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = v.px(30) })
            setOnClickListener { r.ok(); obnovHodnoty() }
            obnov()
        }

        override fun obnov() {
            val h = r.hodnota()
            val t = if (r.dal) "$h   ›".trim() else h
            if (hodnota.text.toString() != t) hodnota.text = t
            contentDescription = listOf(r.popis, h.trim('‹', '›', ' ')).filter { it.isNotEmpty() }.joinToString(": ")
        }

        override fun onFocusChanged(g: Boolean, d: Int, o: android.graphics.Rect?) { super.onFocusChanged(g, d, o); if (g) { tady.misto = kolikaty; tady.vybrane = r.klic.ifEmpty { null }; kresliNahled() } }

        override fun onKeyDown(k: Int, e: KeyEvent): Boolean {
            // Z řádku do mřížky se vchází na začátek řady dlaždic, ne doprostřed, kam by to vzal Android.
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) (polozky.getOrNull(kolikaty + 1) as? DlazdiceView)?.let { it.requestFocus(); return true }
            if (k == KeyEvent.KEYCODE_DPAD_UP) (polozky.getOrNull(kolikaty - 1) as? DlazdiceView)?.let { ((it.parent as android.view.ViewGroup).getChildAt(0) ?: it).requestFocus(); return true }
            val o = if (k == KeyEvent.KEYCODE_DPAD_LEFT) -1 else if (k == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else return super.onKeyDown(k, e)
            r.zmen?.invoke(o)
            obnovHodnoty()
            return true
        }
    }

    /**
     * Video v mřížce: snímek, číslo pořadí, jméno a jestli hraje. Vlevo a vpravo se jde po videích, jak jdou za sebou,
     * i přes konec řady. Nahoru a dolů po řadách.
     */
    private inner class DlazdiceView(override val r: Radek, private val kolikaty: Int) : LinearLayout(this@Obrazovka), Polozka {
        private val obrazek = android.widget.ImageView(context).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP }
        private val stavVidea = v.text(21, Vzhled.TLUMENA).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }

        init {
            orientation = VERTICAL
            isFocusable = true
            isClickable = true
            setPadding(v.px(8), v.px(8), v.px(8), v.px(14))
            fun plocha(vybrane: Boolean) = GradientDrawable().apply { cornerRadius = v.px(20).toFloat(); setColor(if (vybrane) 0xF22B3543.toInt() else 0xD91F2630.toInt()); setStroke(v.px(4), if (vybrane) Vzhled.JANTAR else Color.TRANSPARENT) }
            background = StateListDrawable().apply { addState(intArrayOf(android.R.attr.state_focused), plocha(true)); addState(intArrayOf(), plocha(false)) }
            addView(android.widget.FrameLayout(context).apply {
                background = GradientDrawable().apply { cornerRadius = v.px(14).toFloat(); setColor(0xFF0B0E13.toInt()) }
                clipToOutline = true
                addView(obrazek, MATCH_PARENT, MATCH_PARENT)
                if (r.znacka.isNotEmpty()) addView(v.text(22, tucne = true, co = r.znacka).apply {
                    gravity = Gravity.CENTER
                    minWidth = v.px(40)
                    setPadding(v.px(10), v.px(3), v.px(10), v.px(5))
                    background = GradientDrawable().apply { cornerRadius = v.px(20).toFloat(); setColor(0xCC090C11.toInt()) }
                }, android.widget.FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START).apply { leftMargin = v.px(10); topMargin = v.px(10) })
            }, LayoutParams(MATCH_PARENT, v.px(DLAZDICE)))
            addView(v.text(28, co = r.popis).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(10); leftMargin = v.px(8); rightMargin = v.px(8) })
            addView(stavVidea, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = v.px(2); leftMargin = v.px(8); rightMargin = v.px(8) })
            // Video, které teď nehraje, je v mřížce ztlumené.
            obrazek.alpha = if (r.tlumene) 0.35f else 1f
            setOnClickListener { r.ok(); obnovHodnoty() }
            obnov()
        }

        private val klic = r.video?.let(::klicSnimku)
        private var chce = false

        /** [videt] = dlaždice je na obrazovce nebo těsně vedle. Jinak snímek pustí. Vrací klíč snímku, o který stojí. */
        fun snimek(videt: Boolean): String? {
            val u = r.video
            if (u == null || klic == null) return null
            if (videt != chce) {
                chce = videt
                if (videt) chciSnimek(u, klic) { b -> if (chce) obrazek.setImageBitmap(b) } else obrazek.setImageBitmap(null)
            }
            return klic.takeIf { videt }
        }

        fun drzi() = (obrazek.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap

        override fun obnov() {
            val h = r.hodnota()
            if (stavVidea.text.toString() != h) stavVidea.text = h
            contentDescription = listOf(r.popis, h).filter { it.isNotEmpty() }.joinToString(": ")
        }

        override fun onFocusChanged(g: Boolean, d: Int, o: android.graphics.Rect?) { super.onFocusChanged(g, d, o); if (g) { tady.misto = kolikaty; tady.vybrane = r.klic.ifEmpty { null }; kresliNahled() } }

        override fun onKeyDown(k: Int, e: KeyEvent): Boolean {
            val o = if (k == KeyEvent.KEYCODE_DPAD_LEFT) -1 else if (k == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else return super.onKeyDown(k, e)
            (polozky.getOrNull(kolikaty + o) as? DlazdiceView)?.requestFocus()
            return true
        }
    }

    private fun kresli() {
        val s = tady
        nadpis.text = s.nadpis
        co.text = s.co
        napisStav()
        val radky = s.radky()
        // Seznam se mohl změnit nebo přerovnat: položka se hledá podle klíče, místo je až záloha.
        val misto = s.vybrane?.let { k -> radky.indexOfFirst { it.klic == k }.takeIf { it >= 0 } } ?: s.misto
        seznam.removeAllViews()
        polozky.clear()
        zapomenSnimky()
        // Dlaždice jdou po třech vedle sebe, řádky přes celou šířku.
        var rada: LinearLayout? = null
        // Neúplná řada se doplní prázdnými místy, ať dlaždice nejsou roztažené.
        fun dopln() { rada?.let { x -> while (x.childCount < SLOUPCU) x.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { leftMargin = v.px(MEZERA) }) }; rada = null }
        for ((i, r) in radky.withIndex()) {
            if (!r.dlazdice) {
                dopln()
                seznam.addView(RadekView(r, i).also { polozky += it }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = v.px(12) })
                continue
            }
            if (rada?.childCount == SLOUPCU) dopln()
            val kam = rada ?: LinearLayout(this).also { rada = it; seznam.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = v.px(MEZERA) }) }
            kam.addView(DlazdiceView(r, i).also { polozky += it }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { if (kam.childCount > 0) leftMargin = v.px(MEZERA) })
        }
        dopln()
        s.misto = misto.coerceIn(0, polozky.size - 1)
        polozky[s.misto].requestFocusFromTouch()
        kresliNahled()
    }

    private fun obnovHodnoty() { for (p in polozky) (p as Polozka).obnov(); kresliNahled() }

    /**
     * Vlevo pod popisem je buď zmenšený kus plochy (stránka Vzhled plochy), nebo snímek z videa, na jehož řádku stojí
     * ovladač. Staví se znovu, jen když se změní, co má ukazovat.
     */
    private fun kresliNahled() {
        val p: Any? = if (tady.nahled) volby.podoba to Spousteni.listky(this) else (polozky.getOrNull(tady.misto) as? Polozka)?.r?.video
        nahled.visibility = if (p == null) View.GONE else View.VISIBLE
        if (p == ukazanyNahled) return
        ukazanyNahled = p
        nahled.removeAllViews()
        // Video má poměr stran plátna, kus plochy je nižší.
        nahled.layoutParams = nahled.layoutParams.apply { height = v.px(if (p is Uri) 338 else 250) }
        nahledKlic = null
        nahledObrazek = null
        when (p) {
            is Uri -> nahled.addView(snimekVidea(p))
            is Pair<*, *> -> nahled.addView(v.nahled(p.first as Podoba, Spousteni.listky(this)) { l -> if (l.druh == "app") try { packageManager.getApplicationIcon(l.cil) } catch (e: android.content.pm.PackageManager.NameNotFoundException) { null } else null })
        }
    }

    /** Snímek z videa se čte na pozadí: u velkého videa to chvíli trvá a nastavení mezitím nesmí stát. */
    private fun snimekVidea(u: Uri) = android.widget.FrameLayout(this).apply {
        background = GradientDrawable().apply { cornerRadius = v.px(24).toFloat(); setColor(0xFF0B0E13.toInt()); setStroke(v.px(2).coerceAtLeast(1), 0x30FFFFFF) }
        clipToOutline = true
        val obrazek = android.widget.ImageView(context).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP }
        val popisek = v.text(20, Vzhled.TLUMENA, co = "Načítám náhled…")
        addView(obrazek, MATCH_PARENT, MATCH_PARENT)
        addView(popisek, android.widget.FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START).apply { leftMargin = v.px(22); topMargin = v.px(16) })
        nahledObrazek = obrazek
        nahledKlic = klicSnimku(u)
        // Ovladač na tom videu stojí: jeho snímek jde na řadu před ostatní dlaždice.
        nahledKlic?.let { k -> chciSnimek(u, k, hned = true) { b -> obrazek.setImageBitmap(b); popisek.text = if (b == null) "Náhled se nepovedlo načíst" else "Náhled" } }
    }

    private fun otevri(s: Stranka) { s.misto = 0; s.vybrane = null; cesta += s; rekni(""); kresli(); merTeploty() }
    /**
     * O stránku výš. Jakmile se tím opustí stránka, na kterou se přišlo rovnou z plochy (třeba Přesunout se vrací do
     * seznamu lístků), zkratka končí: další stránky ve stejné hloubce už jsou běžné nastavení a Zpět z nich nezavírá.
     */
    private fun zpet() { if (cesta.size > 1) { cesta.removeAt(cesta.size - 1); if (cesta.size < vstup) vstup = 0; rekni(""); kresli(); merTeploty() } }

    /** Kdo přišel z plochy podržením OK na lístku, toho Zpět vrací rovnou na plochu, ne přes celé nastavení. */
    @Deprecated("Android 6 jiný způsob nemá")
    override fun onBackPressed() { if (cesta.size > 1 && cesta.size != vstup) zpet() else @Suppress("DEPRECATION") super.onBackPressed() }

    /**
     * Podržené OK na lístku na ploše otevírá nastavení právě toho lístku ([Spousteni.poPodrzeni]). Stránky nad ní se
     * poskládají jako při běžné cestě: Přesunout se z ní vrací do seznamu lístků a potřebuje ho pod sebou.
     */
    private fun rovnouNa(kam: String?, ktery: Int) {
        when (kam) {
            "tv" -> cesta += televize()
            "aplikace" -> aplikace.firstOrNull { it.balicek == intent.getStringExtra(Spousteni.BALICEK) }.let { a -> cesta += if (a != null) aplikaceJedna(a) else aplikaceVse() }
            "plex" -> { cesta += filmy.stranka; nactiKnihovny() }
            "listek" -> { cesta += plocha(); cesta += listky.stranka; listky.polozka(ktery)?.let { cesta += it } }
            else -> return
        }
        vstup = cesta.size
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val p = presun ?: return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_DOWN && (e.repeatCount == 0 || e.keyCode in setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN))) p.klavesa(e.keyCode)
        return true
    }

    // ---- práce na pozadí ----

    override fun onRequestPermissionsResult(kod: Int, prava: Array<String>, vysledky: IntArray) =
        if (Vlastni.povoleno(this)) otevriSlozky() else rekni("Bez povolení vlastní videa ukázat nejdou")

    private fun nactiKnihovny() {
        val ci = volby.plexKlic
        if (ci.isEmpty() || knihovny != null && knihovnyCi == ci) return
        knihovny = null
        chybaPlexu = false
        Thread {
            val plex = Plex(Kino.sit(applicationContext), volby)
            val k = try { try { plex.knihovny() } catch (e: java.io.IOException) { plex.najdiServer(); plex.knihovny() } } catch (e: Exception) { null }
            runOnUiThread {
                // Odpověď, která přišla až po odpojení nebo přihlášení jiného účtu, už nepatří sem.
                if (volby.plexKlic != ci) return@runOnUiThread
                knihovny = k; knihovnyCi = ci; chybaPlexu = k == null
                if (!isDestroyed && tady.nadpis == "Přidat řadu") kresli()
            }
        }.start()
    }

    internal fun hledejNovou() {
        val z = Aktualizace.zdroj
        val n = if (z != null) z() else Aktualizace.najdi(Kino.sit(this).vydani(Zdroj(), Zdroj.APLIKACE), BuildConfig.VERSION_CODE)
        Znamky.verze(this, n?.cislo ?: 0)
        Nase.zjisti(this)
        val nase = Nase.stav(this).map { it.popis }
        runOnUiThread {
            // Proti tomu, co se kreslilo naposledy: verze v projektoru se mění i mimo tuhle kontrolu (aplikace se aktualizovala).
            val jinak = nase != naseVidet
            naseVidet = nase
            // Nejen když nabídka přibude: další kontrola může najít novější verzi, nebo už žádnou. Starý řádek by dál
            // nabízel a stahoval tu původní.
            val zmena = nabidka != n
            nabidka = n
            // Řádek je nahoře na hlavní stránce i v oblasti Aktualizace a telefon. Která z nich je právě otevřená, ta se
            // překreslí hned; výběr drží klíč řádku, takže zůstane, kde byl. Ta druhá se nakreslí, až se na ni přijde.
            if ((zmena || jinak) && tady.nadpis in S_VERZI && !isDestroyed) kresli()
        }
    }

    /**
     * Naše další aplikace, které v projektoru jsou. Novou verzi Kino stáhne samo a předá instalátoru Androidu (jako tu svoji),
     * jinak řádek aplikaci jen otevře. [jenNove] = hlavní stránka: řádek tam je, jen když je co aktualizovat.
     */
    private fun nase(jenNove: Boolean) = Nase.stav(this).filter { it.nova || !jenNove }.map { s ->
        if (s.nova) Radek("${s.a.jmeno}: nainstalovat novou verzi", { s.popis }, "Kino ji stáhne a otevře instalaci. Je velká, chvíli to potrvá.", klic = "nase.${s.a.balicek}") {
            prace("Stahuji ${s.a.jmeno}, chvíli to potrvá…") {
                val okno = Nase.priprav(applicationContext, s.a)
                runOnUiThread { instaluj(okno, "Nová verze ${s.a.jmeno}") }
            }
        } else Radek(s.a.jmeno, { s.popis }, "Naše aplikace v projektoru. OK ji otevře.", klic = "nase.${s.a.balicek}") {
            // Stejnou cestou jako lístek, ať Domů i panel vědí, kam se odešlo.
            Spousteni.spust(this, Listek("app", s.a.balicek, s.a.jmeno))?.let { rekni("${s.a.jmeno}: $it") }
        }
    }.toTypedArray()

    /** [hledani] = když to skončí jen proto, že projektor není na internetu, zkusí se to za chvilku znovu. */
    private fun prace(popis: String, hledani: Boolean = false, co: () -> Unit) {
        if (pracuje) return
        pracuje = true
        rekni(popis)
        Thread {
            var bez = false
            val chyba = try { co(); "" } catch (e: Exception) { bez = Kino.bezSite(e); Kino.nepovedlo(e) }
            runOnUiThread {
                pracuje = false
                val cekalo = ceka; ceka = false
                if (isDestroyed) return@runOnUiThread
                if (chyba.isNotEmpty() || zprava.text.toString() == popis) rekni(chyba)
                // Chyba instalace zůstane vidět, hledání by ji přepsalo.
                if (!hledani) return@runOnUiThread
                nenasel = chyba.isNotEmpty()
                stav.removeCallbacks(hledejZnovu)
                // Mimo plátno se neptá, po návratu to zopakuje onStart.
                if (nenasel && cekalo && !zastaveno) hledejPriOtevreni() else if (bez && pokusu > 0) { pokusu--; stav.postDelayed(hledejZnovu, 5_000) }
            }
        }.start()
    }

    private fun rekni(t: String) { zprava.text = t }

    /** Přehled je jen tam, kde k něčemu je. */
    private fun napisStav() {
        stav.text = if (tady.nadpis !in S_VERZI) "" else listOf(
            "Videa: ${Kino.videa(this).joinToString { Video.popis(it.lastPathSegment!!) }.ifEmpty { "zatím nic" }}",
            "Poslední kontrola: ${Kino.posledni(this)}", "Počasí: Open-Meteo.com").joinToString("\n")
    }

    private companion object {
        private const val TEPLOTY = "Teploty projektoru"
        private const val ZAZNAM = "Záznam teplot"
        /** Kolik posledních zapnutí je v seznamu. Starší jsou v grafu (šipka vlevo) a v telefonu. */
        private const val BEHU = 40
        /** Na téhle stránce je teplota laseru vidět taky, proto se na ní měří. */
        private const val PROJEKTOR = "Projektor"
        const val DOMU_NEBEZI = "Funguje, jen když tlačítko Domů otevírá Kino (první řádek)"
        /** Kolikrát se hledání nové verze samo zopakuje, když projektor není na internetu. Každé připojení začíná znovu. */
        const val POKUSU = 3
        /** Stránky, které ukazují verzi a nabídku nové. */
        val S_VERZI = setOf("Nastavení", "Aktualizace a telefon")
        /** Kolik snímků z videí si nastavení drží v paměti. Jeden má necelý megabajt, ostatní se berou ze souboru. */
        const val SNIMKU = 12
        /** Jak daleko za okrajem obrazovky má dlaždice ještě snímek: asi půl řady. */
        const val REZERVA = 150
        /** Mřížka videí: kolik vedle sebe, mezera mezi nimi a výška snímku v dlaždici. */
        const val SLOUPCU = 3
        const val MEZERA = 16
        const val DLAZDICE = 176
        /** Náhled vlevo se má postavit znovu, ať ukazoval cokoli. */
        val ZADNY = Any()
        val STRIDANI = listOf(0 to "až dohrají", 10 to "po 10 sekundách", 20 to "po 20 sekundách", 30 to "po 30 sekundách", 60 to "po 1 minutě", 180 to "po 3 minutách", 300 to "po 5 minutách", 600 to "po 10 minutách", 1800 to "po 30 minutách", 3600 to "po hodině")
        val ZHASNOUT = listOf(0 to "nikdy", 10 to "po 10 minutách", 20 to "po 20 minutách", 30 to "po 30 minutách", 60 to "po hodině", 120 to "po 2 hodinách")
        val ZVUK = listOf(0 to "vypnutý", 30 to "potichu", 60 to "středně", 100 to "naplno")
        val KLID = listOf(0 to "nikdy", 1 to "po 1 minutě", 3 to "po 3 minutách", 5 to "po 5 minutách", 10 to "po 10 minutách")
        fun pocet(n: Int, jeden: String, dva: String, pet: String) = "$n ${if (n == 1) jeden else if (n in 2..4) dva else pet}"
    }
}
