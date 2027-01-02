package cz.fuki.kino

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import cz.fuki.kino.Prochazeni.Companion.pocet

/**
 * Co je v nastavení: osm sekcí ve třech skupinách (návrh Codexu v issue #70, Fuki 29. 12.) a všechny stránky pod nimi.
 * Kreslí to velké nastavení ([Obrazovka]) i boční menu přes obraz ([BocniMenu]), volby jsou tak jen jednou.
 *
 * Řádek, který otevírá něco přes celé plátno, má [Radek.odchod]. Pouhé procházení nikdy nic nespustí.
 */
internal class Obsah(private val p: Prochazeni) {
    private val c = p.c
    private val volby = p.volby

    /** Naposledy nalezená nová verze Kina. */
    var nabidka: Aktualizace.Nova? = null
        private set
    private var naseVidet = emptyList<String>()
    private var pracuje = false
    private val aplikace by lazy { Spousteni.aplikace(c) }
    private var knihovny: List<Plex.Knihovna>? = null
    /** Přihlášení, kterému [knihovny] patří. */
    private var knihovnyCi = ""
    private var chybaPlexu = false

    private val sluzba get() = c.getString(R.string.domu)
    private fun jmenoSluzby() = "„$sluzba“"

    // ---- sekce ----

    val sekce = listOf(
        Sekce("plocha", KINO, "Plocha a aplikace", R.drawable.ic_layout_grid, R.drawable.kresba_plocha, plocha()),
        Sekce("videa", KINO, "Pozadí a videa", R.drawable.ic_clapperboard, R.drawable.kresba_videa, pozadi()),
        Sekce("tv", KINO, "Televize a Plex", R.drawable.ic_tv, R.drawable.kresba_tv, televize()),
        Sekce("start", OVLADANI, "Start a ovladač", R.drawable.ic_power, R.drawable.kresba_start, start()),
        Sekce("hdmi", OVLADANI, "HDMI a hry", R.drawable.ic_gamepad_2, R.drawable.kresba_hdmi, hdmi()),
        Sekce("teploty", ZARIZENI, "Teploty", R.drawable.ic_thermometer, R.drawable.kresba_teploty, sekceTeploty()),
        Sekce("projektor", ZARIZENI, "Projektor a síť", R.drawable.ic_projector, R.drawable.kresba_projektor, projektor()),
        Sekce("telefon", ZARIZENI, "Telefon a aktualizace", R.drawable.ic_smartphone, R.drawable.kresba_telefon, telefon()))
    fun sekce(klic: String) = sekce.first { it.klic == klic }

    /** U které sekce má svítit tečka: je v ní nová verze. Řádky se kvůli ní nikde neposouvají. */
    fun maNove(s: Sekce) = s.klic == "telefon" && (nabidka != null || Znamky.vydana(c) > BuildConfig.VERSION_CODE || Nase.stav(c).any { it.nova })

    // ---- Kino: plocha a aplikace ----

    private fun plocha() = Stranka("Plocha a aplikace", "Co je vidět na úvodní obrazovce. U lístku pro HDMI, Televize a Plexu stačí na ploše podržet OK.", klic = "plocha") { listOf(
        Radek("Lístky na ploše", { pocet(Spousteni.listky(c).size, "lístek", "lístky", "lístků") }, "Pořadí, přidat, odebrat a vstup HDMI", R.drawable.ic_ticket, LISTKY, dal = true, klic = "listky") { p.otevri(listky.stranka) },
        Radek("Vzhled plochy", { Podoba.VYBER.first { it.first == volby.podoba.vyber }.second }, "Promítání nebo původní plocha, záře a velikost lístků", R.drawable.ic_palette, LISTKY, dal = true, klic = "vzhled") { p.otevri(vzhled()) },
        Radek("Seznam aplikací", { seznamAplikaci().let { s -> listOfNotNull(s.hlavni.size.takeIf { it > 0 }?.let { pocet(it, "hlavní", "hlavní", "hlavních") }, s.skryte.size.takeIf { it > 0 }?.let { pocet(it, "skrytá", "skryté", "skrytých") }).joinToString(", ") } },
            "Které aplikace jsou v lístku Aplikace první a které vůbec", R.drawable.ic_app_window, "Aplikace", dal = true, klic = "aplikace") { p.otevri(aplikaceVse()) },
        naDalku("Město", "Počasí na ploše. Data dává Open-Meteo.com.", R.drawable.ic_map_pin, { volby.mesto.substringBefore(',') }, { volby.mesto = ""; volby.poloha = "" }),
        naDalku("Vlastní teploměr", "Skutečná teplota místo předpovědi", R.drawable.ic_thermometer, { if (volby.cidlo.isEmpty()) "" else "připojený" }, { volby.cidlo = "" }),
        naDalku("Rodinný kalendář", "Svátek, dnešek a zítřek na ploše", R.drawable.ic_calendar_days, { if (volby.kalendar.isEmpty()) "" else "připojený" }, { volby.kalendar = "" }))
    }

    /** Dlouhé odkazy a město se píšou v telefonu, ovladačem by to trvalo věčnost. */
    private fun naDalku(popis: String, podpis: String, ikona: Int, je: () -> String, odpoj: () -> Unit): Radek {
        val hodnota = { je().ifEmpty { "nenastaveno" } }
        val pocasi = "Počasí a kalendář"
        if (je().isEmpty()) return Radek(popis, hodnota, "$podpis. Vyplní se v telefonu.", ikona, pocasi, dal = true, odchod = true, klic = popis) { naTelefon() }
        return Radek(popis, hodnota, podpis, ikona, pocasi, dal = true, klic = popis) { p.otevri(Stranka(popis, je()) { listOf(
            Radek("Změnit v telefonu", ikona = R.drawable.ic_smartphone, dal = true, odchod = true) { naTelefon() },
            Radek("Odpojit", podpis = "Kino přestane $popis používat. Kdykoli jde nastavit znovu.", ikona = R.drawable.ic_trash_2) { odpoj(); p.zpet(); p.rekni("$popis: odpojeno") }) }) }
    }

    private fun naTelefon(mereni: Boolean = false) { p.spust(Intent(c, PresTelefon::class.java).putExtra(PresTelefon.MERENI, mereni))?.let(p::rekni) }

    // ---- Kino: pozadí a videa ----

    private fun pozadi() = Stranka("Pozadí a videa", "Co hraje za lístky.", klic = "videa") { listOf(
        Radek("Videa", { Kino.prehled(c).let { x -> if (x.isEmpty()) "žádná" else "hraje ${x.count { it.hraje }} z ${x.size}" } }, "Prohlédnout, pustit, vypnout, smazat a pořadí", R.drawable.ic_film, "Výběr", dal = true, klic = "prehled") { p.otevri(videa()) },
        Radek("Vlastní videa", { when {
            !Vlastni.povoleno(c) -> "povolit"
            volby.vlastni.isEmpty() -> "nepoužívat"
            else -> Vlastni.videa(volby.vlastni).size.let { if (it == 0) "složka je prázdná" else pocet(it, "video", "videa", "videí") }
        } }, "Ze složky v projektoru", R.drawable.ic_folder, "Výběr", dal = true, odchod = !Vlastni.povoleno(c), klic = "vlastni") {
            if (Vlastni.povoleno(c)) otevriSlozky()
            // O povolení se umí zeptat jen obrazovka, ne menu přes obraz.
            else (c as? Obrazovka)?.requestPermissions(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE), 1) ?: velke("videa")
        },
        vyber("Střídat videa", STRIDANI, { "po $it s" }, { volby.stridani }, "Jak dlouho jedno video hraje, než přijde další", R.drawable.ic_timer, "Výběr") { volby.stridani = it },
        prepinac("Video podle lístku", "Vybraný lístek hned pustí svoje video", R.drawable.ic_ticket, "Výběr", { volby.podleKarty }) { volby.podleKarty = it },
        prepinac("Vánoce", "Od 1. 12. do 6. 1.: videa, filmy z Plexu a odpočet", R.drawable.ic_snowflake, "Výběr", { volby.vanoce }) { volby.vanoce = it },
        vyber("Zvuk videí", ZVUK, { "na $it %" }, { volby.zvuk }, "Když ho video má. V klidu a u filmů je ticho.", R.drawable.ic_volume_2, "Přehrávání") { volby.zvuk = it },
        prepinac("Plynulé opakování", "Vypni, jen kdyby se videa sekala nebo nebyla vidět", R.drawable.ic_repeat, "Přehrávání", { volby.plynule }) { volby.plynule = it })
    }

    /** Všechna videa v projektoru jako mřížka snímků. Nahoře je větší snímek toho, na kterém ovladač stojí. */
    private fun videa() = Stranka("Videa na pozadí", if (p.pres) "OK otevře, co s videem jde udělat. Číslo je pořadí, ve kterém se střídají." else "Šipkami vyber video, OK otevře, co s ním jde udělat. Číslo je pořadí, ve kterém se střídají.") {
        val smazana = volby.videaSmazana
        listOf(vyber("Pořadí", listOf(false to "popořadě", true to "náhodně"), { "" }, { volby.videaNahodne }, "Jak se videa na ploše střídají", R.drawable.ic_shuffle) { volby.videaNahodne = it }) +
            Kino.prehled(c).mapIndexed { i, x -> Radek(if (p.pres) "${i + 1}.  ${x.jmeno}" else x.jmeno, { if (x.zGitHubu) x.stav else "${x.stav}, vlastní" }, ikona = R.drawable.ic_film, dal = true, video = x.video, dlazdice = true, znacka = "${i + 1}", tlumene = !x.hraje, klic = x.klic) { p.otevri(video(x)) } }
                .ifEmpty { listOf(Radek("V projektoru zatím žádné video není", tlumene = true)) } +
            listOfNotNull(if (smazana.isEmpty()) null else Radek("Vrátit smazaná videa", { smazana.sorted().joinToString() }, "Stáhnou se znovu při příští kontrole", R.drawable.ic_undo_2) {
                // Čeká na rozdělanou kontrolu videí stejně jako mazání, proto bokem.
                p.rekni("Vracím smazaná videa…")
                Thread {
                    Kino.vratSmazana(c.applicationContext)
                    p.ui.post { if (p.zije) { p.kresli(); p.rekni("Smazaná videa se stáhnou při příští kontrole") } }
                }.start()
            })
    }

    private fun video(x: Kino.Polozka) = Stranka(x.jmeno, if (x.zGitHubu) "Video z GitHubu. Teď: ${x.stav}." else "Vlastní video ze složky v projektoru. Teď: ${x.stav}.", klic = "video.${x.klic}") { listOfNotNull(
        Radek("Přehrát na ploše", podpis = "Otevře plochu a pustí ho hned, i když je vypnuté", ikona = R.drawable.ic_play, odchod = true, video = x.video) { Plocha.ukazat = x.video; p.spust(HlavniPlocha.otevrit(c))?.let(p::rekni) },
        Radek(if (x.vypnute) "Zapnout" else "Vypnout", podpis = if (x.vypnute) "Bude se zase střídat s ostatními" else "Na ploše nebude hrát, v projektoru zůstane", ikona = R.drawable.ic_power, video = x.video) {
            Kino.vypni(c.applicationContext, x.klic, !x.vypnute); p.zpet(); p.rekni("${x.jmeno}: ${if (x.vypnute) "zapnuto" else "vypnuto"}")
        },
        Radek("Posunout dřív", podpis = "Při střídání popořadě přijde na řadu dřív", ikona = R.drawable.ic_arrow_up, video = x.video) { posunVideo(x, -1) },
        Radek("Posunout později", podpis = "Při střídání popořadě přijde na řadu později", ikona = R.drawable.ic_arrow_down, video = x.video) { posunVideo(x, 1) },
        // Vlastní videa aplikace jen čte. Mazat je může Fuki ve správci souborů.
        if (!x.zGitHubu) null else Radek("Smazat z projektoru", podpis = "Uvolní místo a znovu se nestáhne, dokud ho nevrátíš", ikona = R.drawable.ic_trash_2, dal = true, video = x.video) {
            p.otevri(potvrd("Smazat ${x.jmeno}", "Video zmizí z projektoru a přestane hrát. Na GitHubu zůstává, vrátíš ho řádkem Vrátit smazaná videa.", "Smazat") {
                // Mazání čeká na rozdělanou kontrolu videí, proto běží bokem. Vlastní vlákno: společná práce na pozadí
                // by ho potichu zahodila, kdyby zrovna něco dělala.
                p.rekni("Mažu ${x.jmeno}…")
                Thread {
                    val chyba = try { Kino.smaz(c.applicationContext, x.klic); null } catch (e: Exception) { e.message ?: e.javaClass.simpleName }
                    p.ui.post { if (p.zije) {
                        if (chyba == null && p.tady.klic == "video.${x.klic}") p.zpet()
                        p.rekni(if (chyba == null) "${x.jmeno}: smazáno" else "Smazat se nepovedlo: $chyba")
                    } }
                }.start()
            })
        })
    }

    /** Zůstává na stránce videa: posunout jde několikrát za sebou. */
    private fun posunVideo(x: Kino.Polozka, o: Int) {
        // Mřížka pod touhle stránkou si pamatuje video, ne místo: po návratu stojí ovladač zase na něm, kamkoli se posunulo.
        val misto = Kino.posun(c.applicationContext, x.klic, o)
        p.rekni(if (misto == 0) "${x.jmeno} je už ${if (o < 0) "první" else "poslední"}" else "${x.jmeno}: teď $misto. v pořadí")
    }

    fun otevriSlozky() {
        var slozky: List<Vlastni.Slozka>? = null
        val s = Stranka("Vlastní videa", "Přehraje se všechno, co ve složce je. Složku s celými filmy nevybírej.", stoji = { volby.vlastni.ifEmpty { "nic" } }) {
            val mam = slozky
            fun radek(cesta: String, popis: String, hodnota: String) = (volby.vlastni == cesta).let { ted ->
                Radek(popis, { if (ted) listOf(hodnota, "vybráno").filter { it.isNotEmpty() }.joinToString(", ") else hodnota }, ikona = if (ted) R.drawable.ic_check else R.drawable.ic_folder, klic = cesta.ifEmpty { "nic" }) { volby.vlastni = cesta; p.zpet() } }
            listOf(radek("", "Nepoužívat", "")) + when {
                mam == null -> listOf(Radek("Hledám složky s videi…", tlumene = true))
                mam.isEmpty() -> listOf(Radek("V projektoru žádná videa nejsou", tlumene = true) { p.zpet() })
                else -> mam.map { radek(it.cesta, Vlastni.jmeno(it.cesta), pocet(it.pocet, "video", "videa", "videí")) }
            }
        }
        p.otevri(s)
        vedle { val x = try { Vlastni.slozky() } catch (e: Exception) { emptyList() }; p.ui.post { slozky = x; if (p.zije && p.tady === s) p.kresli() } }
    }

    // ---- Kino: televize a Plex ----

    private fun televize() = Stranka("Televize a Plex", if (p.pres) "Změna u stanic platí od příštího naladění, běžící přenos se nepřeruší." else "Stanice přepínáš přímo v lístku Televize.", klic = "tv") { listOf(
        prepinac("Chráněné pořady ČT", "Televize hraje ČT s ochranou, i pořady, kde byla místo obrazu cedule. Když to nejde, hraje obyčejně.", R.drawable.ic_shield_check, TELEVIZE, { volby.tvChranene }) { volby.tvChranene = it },
        prepinac("Prima sport v Televizi", "Na porovnání: vlastní přehrávání a aplikace prima+, na konci seznamu stanic", R.drawable.ic_trophy, TELEVIZE, { volby.tvPrima }) { volby.tvPrima = it },
        Radek("Zkouška TV", { "ČT sport a ČT2" }, "Jestli projektor přehraje živé vysílání", R.drawable.ic_activity, TELEVIZE, dal = true, odchod = true, klic = "zkouska") { p.spust(Intent(c, ZkouskaTv::class.java))?.let(p::rekni) },
        Radek("Řady filmů", { if (volby.plexKlic.isEmpty()) "Plex není připojený" else pocet(volby.rady.size, "řada", "řady", "řad") }, "Které řady jsou na ploše pod lístky a v jakém pořadí", R.drawable.ic_film, "Plex", dal = true, klic = "rady") { otevriRady() },
        if (volby.plexKlic.isEmpty()) pripojitPlex("Plex")
        else Radek("Připojení Plexu", { "připojeno" }, "Odpojit tenhle projektor od tvého účtu", R.drawable.ic_link, "Plex", dal = true, klic = "plex") { p.otevri(potvrd("Odpojit Plex", "Filmy z plochy zmizí, dokud se znovu nepřihlásíš kódem.", "Odpojit") {
            Plex(Kino.sit(c), volby).odhlas(); knihovny = null; p.kresli(); p.rekni("Plex je odpojený") }) })
    }

    private fun pripojitPlex(oddil: String = "") = Radek("Připojit Plex", podpis = "Ukáže kód, který opíšeš v telefonu na stránce Plexu", ikona = R.drawable.ic_link, oddil = oddil, dal = true, odchod = true, klic = "plex") { p.spust(Intent(c, PresPlex::class.java))?.let(p::rekni) }

    private val filmy: Poradi<Rada> = Poradi("Filmy z Plexu", "Řady pod lístky v tomhle pořadí. Další díl filmové série se ukáže sám mezi rozkoukanými.", R.drawable.ic_film, { volby.rady }, { f -> f(volby.rady)?.let { volby.rady = it; true } ?: false }, { it.jmeno }, {
        when (it.druh) { "rozkoukane" -> "co máš rozkoukané"; "nove" -> "ze všech knihoven"; "stihnu" -> "podle času"; else -> "novinky z knihovny" }
    }, otevreno = { nactiKnihovny() }) { listOfNotNull(
        if (volby.rady.size < Rada.NEJVYS) Radek("Přidat řadu", ikona = R.drawable.ic_plus, dal = true) { p.otevri(dalsiRada()) } else null,
        if (volby.plexKlic.isEmpty()) pripojitPlex() else null)
    }

    private fun dalsiRada() = Stranka("Přidat řadu", "Přidá se na konec, pořadí pak změníš.", klic = "dalsiRada", otevreno = { nactiKnihovny() }) {
        val je = volby.rady.map { it.druh to it.klic }
        val k = knihovny?.takeIf { knihovnyCi == volby.plexKlic }
        (Rada.VYCHOZI + Rada.STIHNU + k.orEmpty().map { Rada("knihovna", it.klic, it.jmeno.trim().take(40)) }).filter { it.druh to it.klic !in je && it.jmeno.isNotEmpty() }
            .map { r -> Radek(if (r.druh == "knihovna") "Knihovna ${r.jmeno}" else r.jmeno, ikona = R.drawable.ic_plus) { volby.rady = volby.rady + r; p.zpet() } } +
            listOfNotNull(when {
                volby.plexKlic.isEmpty() -> Radek("Knihovny uvidíš po připojení Plexu", tlumene = true) { p.zpet() }
                chybaPlexu -> Radek("Plex neodpovídá, zkusit znovu", ikona = R.drawable.ic_refresh_cw) { nactiKnihovny() }
                k == null -> Radek("Zjišťuji, co v Plexu je…", tlumene = true)
                k.all { ("knihovna" to it.klic) in je } -> Radek("Všechny knihovny už na ploše jsou", tlumene = true) { p.zpet() }
                else -> null
            })
    }

    private fun nactiKnihovny() {
        val ci = volby.plexKlic
        if (ci.isEmpty() || knihovny != null && knihovnyCi == ci) return
        knihovny = null
        chybaPlexu = false
        Thread {
            val plex = Plex(Kino.sit(c.applicationContext), volby)
            val k = try { try { plex.knihovny() } catch (e: java.io.IOException) { plex.najdiServer(); plex.knihovny() } } catch (e: Exception) { null }
            p.ui.post {
                // Odpověď, která přišla až po odpojení nebo přihlášení jiného účtu, už nepatří sem.
                if (volby.plexKlic != ci) return@post
                knihovny = k; knihovnyCi = ci; chybaPlexu = k == null
                if (p.zije && p.tady.klic == "dalsiRada") p.kresli()
            }
        }.start()
    }

    // ---- ovládání: start a ovladač ----

    private fun start() = Stranka("Start a ovladač", "Co naběhne po zapnutí a co dělají tlačítka na ovladači.", klic = "start") { listOfNotNull(
        Radek("Hlavní plocha", { HlavniPlocha.stav(c).jmeno }, "Co projektor ukáže hned po zapnutí", R.drawable.ic_house, ZAPNUTI, dal = true, klic = "hlavni") { p.otevri(hlavniPlocha()) },
        if (HlavniPlocha.zapnuta(c)) null else Radek("Po zapnutí projektoru", { if (volby.poZapnuti) "otevře Kino" else "nechá Projectivy" },
            if (PoZapnuti.vypnulaPojistka(c)) "Vypnulo se samo: plocha se po zapnutí dvakrát nerozběhla" else "Po startu i po probuzení ze spánku. OK přepne.", R.drawable.ic_power, ZAPNUTI, klic = "poZapnuti") { PoZapnuti.nastav(c, !volby.poZapnuti) },
        vyber("Klidová obrazovka", KLID, { "po $it min" }, { volby.klid }, "Po jaké době bez ovladače zůstane jen video a hodiny", R.drawable.ic_moon, NECINNOST) { volby.klid = it },
        vyber("Zhasnout obraz", ZHASNOUT, { "po $it min" }, { volby.zhasnout }, "Černo a tlumené hodiny, video se zastaví", R.drawable.ic_sun_medium, NECINNOST) { volby.zhasnout = it },
        Radek("Tlačítko Domů", { if (!Domu.povolena(c)) "zapnout službu" else if (volby.domu) "otevře Kino" else "otevře Projectivy" }, if (Domu.povolena(c)) "Krátký stisk na ovladači. OK přepne." else "V Usnadnění zapni ${jmenoSluzby()}, bez ní tlačítka Kino nedostane",
            R.drawable.ic_house, TLACITKO_DOMU, odchod = !Domu.povolena(c), klic = "domu") { domu() },
        prepinac("Druhé Domů vrátí zpět", if (domuBezi()) "Na ploše Kino tě Domů vrátí tam, odkud jsi přišel: do hry, na televizi nebo do aplikace" else DOMU_NEBEZI, R.drawable.ic_undo_2, TLACITKO_DOMU, { volby.domuZpet }) { volby.domuZpet = it },
        prepinac("Podržené Domů ukáže panel", if (domuBezi()) "Lístky, hodiny, vzkazy a nákup přes hru i film. Šipky a OK přepnou jinam, Zpět zavře." else DOMU_NEBEZI, R.drawable.ic_panel_right, TLACITKO_DOMU, { volby.panel }) { volby.panel = it },
        Radek("Zkusit panel", podpis = "Ukáže ho na půl minuty i tady. Zavřeš ho tlačítkem Zpět.", ikona = R.drawable.ic_play, oddil = TLACITKO_DOMU, klic = "panel") {
            val d = Domu.ziva
            if (d == null) p.rekni("Nejdřív v Usnadnění zapni ${jmenoSluzby()}") else { d.panel.schovej(); d.panel.ukaz() }
        },
        vyber("Tlačítko ☰", MENU, { "" }, { volby.menu }, when {
            volby.menu == Volby.MENU_NIKDE -> "Kino si ho nebere. Tohle menu otevřeš i podrženým Domů a lístkem Nastavení."
            volby.menu == Volby.MENU_VSUDE && !Domu.povolena(c) -> "Teď jen v Televizi. Přes hru a Plex až se službou ${jmenoSluzby()} v Usnadnění."
            else -> "Vysune nastavení z boku přes obraz, další stisk ho zavře"
        }, R.drawable.ic_menu, TLACITKO_MENU, klic = "menu") { volby.menu = it },
        Radek("Zkouška tlačítek", { if (volby.menuKod == KeyEvent.KEYCODE_MENU) "" else nazevKlavesy(volby.menuKod) }, "Ukáže, co ovladač posílá. Když ☰ nezabere, vybereš tu jiné tlačítko.", R.drawable.ic_keyboard, TLACITKO_MENU, dal = true, odchod = p.pres, klic = "klavesy") {
            if (p.pres) velke("klavesy") else otevriKlavesy()
        })
    }

    fun otevriKlavesy() = p.otevri(klavesy())
    fun otevriRady() = p.otevri(filmy.stranka)

    private fun domu() {
        if (Domu.povolena(c)) volby.domu = !volby.domu
        else { volby.domu = true; usnadneni("V Usnadnění zapni ${jmenoSluzby()}") }
    }

    /** Návrat tlačítkem Domů i panel dělá služba usnadnění, a jen když jí tlačítko Domů patří. */
    private fun domuBezi() = Domu.povolena(c) && volby.domu

    private fun usnadneni(co: String) = p.rekni(Domu.otevriNastaveni(c) ?: if (p.pres) "" else co)

    private fun hlavniPlocha() = Stranka("Hlavní plocha", "Co projektor ukáže hned po zapnutí. Projectivy ani plocha Xiaomi se tím nemažou, jen se samy neukážou.") {
        val ano = HlavniPlocha.zapnuta(c)
        val s = HlavniPlocha.stav(c)
        listOfNotNull(
            prepinac("Kino jako hlavní plocha", when {
                !ano -> "Projektor naběhne rovnou do Kina a Domů ho otevře vždycky"
                s.kdo == HlavniPlocha.Kdo.KINO -> "Hotovo, Android otevírá Kino"
                s.kdo == HlavniPlocha.Kdo.ZEPTA_SE -> "Ještě ho jednou vyber v okně Androidu, řádek níž"
                else -> "Přednost má v Androidu ${s.jmeno}. Kino se přes ni po zapnutí otevře samo."
            }, R.drawable.ic_house, "", { ano }) { HlavniPlocha.nastav(c, it); p.kresli() },
            if (ano && s.kdo == HlavniPlocha.Kdo.ZEPTA_SE) Radek("Vybrat Kino natrvalo", { "okno Androidu" }, "Označ v něm Kino a zmáčkni pravé tlačítko (Vždy). Levé platí jen jednou.", R.drawable.ic_check, dal = true, odchod = true, klic = "vybrat") { p.spust(HlavniPlocha.vybrat())?.let(p::rekni) } else null,
            if (ano && !Domu.povolena(c)) Radek("Služba Kina neběží", { "zapnout" }, "V Usnadnění zapni ${jmenoSluzby()}", R.drawable.ic_accessibility, dal = true, odchod = true, klic = "sluzba") { usnadneni("Zapni ${jmenoSluzby()}") } else null,
            if (ano && HlavniPlocha.projectivyHlida(c)) Radek("Projectivy pořád hlídá Domů", { "vypnout" }, "V Usnadnění vypni Projectivy a nech zapnuté ${jmenoSluzby()}", R.drawable.ic_accessibility, dal = true, odchod = true, klic = "projectivy") { usnadneni("Vypni tam Projectivy") } else null,
            dostupnePlochy())
    }

    // ---- zkouška tlačítek ----

    private var klavesaOkno = 0
    private var klavesaSluzba = 0

    /** Zkouška tlačítek je otevřená. Velké nastavení jí dává klávesy, které samo nepotřebuje. */
    val zkousiKlavesy get() = p.cesta.lastOrNull()?.klic == "klavesy"

    /** [zeSluzby] = viděla ji služba usnadnění, jinak přišla až do okna. */
    fun klavesa(kod: Int, zeSluzby: Boolean) {
        if (!zkousiKlavesy || kod in OBSAZENE) return
        if (zeSluzby) klavesaSluzba = kod else klavesaOkno = kod
        p.kresli()
    }

    private fun klavesy(): Stranka {
        klavesaOkno = 0; klavesaSluzba = 0
        return Stranka("Zkouška tlačítek", "Zmáčkni na ovladači ☰ a sleduj, co se tu změní. Když se nezmění nic, projektor si tlačítko nechal pro sebe.", klic = "klavesy") {
            val nova = listOf(klavesaOkno, klavesaSluzba).firstOrNull { it != 0 && it != volby.menuKod }
            fun co(k: Int) = if (k == 0) "zatím nic" else nazevKlavesy(k) + if (k == volby.menuKod) ", to je ono" else ""
            listOfNotNull(
                Radek("Kino v okně dostalo", { co(klavesaOkno) }, "Stačí pro Televizi", R.drawable.ic_keyboard, klic = "okno"),
                Radek("Služba Kina dostala", { if (Domu.ziva == null) "služba neběží" else co(klavesaSluzba) }, "Potřeba pro hru, Plex a ostatní aplikace", R.drawable.ic_accessibility, klic = "sluzba"),
                nova?.let { Radek("Použít místo ☰: ${nazevKlavesy(it)}", podpis = "Boční menu se bude otevírat tímhle tlačítkem", ikona = R.drawable.ic_check, klic = "pouzit") { volby.menuKod = it; p.kresli(); p.rekni("Boční menu teď otevírá ${nazevKlavesy(it)}") } },
                if (volby.menuKod == KeyEvent.KEYCODE_MENU) null else Radek("Vrátit na ☰", podpis = "Teď ho otevírá ${nazevKlavesy(volby.menuKod)}", ikona = R.drawable.ic_undo_2, klic = "vratit") { volby.menuKod = KeyEvent.KEYCODE_MENU; p.kresli(); p.rekni("Boční menu zase otevírá ☰") },
                Radek("Když ☰ nejde vůbec", text = "V Televizi: OK otevře stanice a šipka vlevo nastavení.\nVe hře a v Plexu: podrž Domů a vyber lístek Nastavení.", klic = "jinak"))
        }
    }

    private fun nazevKlavesy(k: Int) = "${KeyEvent.keyCodeToString(k).removePrefix("KEYCODE_")} ($k)"

    // ---- ovládání: HDMI a hry ----

    private fun hdmi() = Stranka("HDMI a hry", "Xbox a další přístroje na kabelu.", klic = "hdmi") {
        val ted = Spousteni.listky(c)
        listOf(vstupPres(),
            Radek("Zkusit vstup HDMI ${vstup()}", podpis = "Přepne tam jen způsobem z řádku nad tím, žádný jiný nezaskočí. Zpátky tlačítkem Domů.", ikona = R.drawable.ic_play, oddil = VSTUP, odchod = true, klic = "zkusit") { Spousteni.zkusHdmi(c, vstup())?.let(p::rekni) }) +
            ted.withIndex().filter { it.value.druh == "hdmi" }.map { (i, l) -> Radek("Lístek ${l.jmeno}", { "HDMI ${Spousteni.listky(c).getOrNull(i)?.takeIf { it.druh == "hdmi" }?.cil ?: l.cil}" }, "Na který vstup lístek vede. OK přepne na další volný.", R.drawable.ic_ticket, VSTUP, klic = "listek.$i") { listky.uprav(i, l, ted) } } +
            listOf(
                Radek("Titulky ke hrám z telefonu", { Titulky.stav(Domu.povolena(c), volby.titulky, Domu.ziva?.titulkyPrijima) }, "Český překlad z aplikace PlayCaption v telefonu, přes obraz z Xboxu", R.drawable.ic_captions, HRY, odchod = !Domu.povolena(c), klic = "titulky") { titulky() },
                Radek("Zkusit titulek", podpis = "Na půl minuty ukáže zkušební text. Přepni mezitím na Xbox a uvidíš, jestli je přes hru.", ikona = R.drawable.ic_play, oddil = HRY, klic = "titulek") {
                    val d = Domu.ziva
                    if (d == null) p.rekni("Nejdřív v Usnadnění zapni ${jmenoSluzby()}")
                    else { d.ukazTitulek(Titulky.Titulek(0, "Zkušební titulek z Kina.\nKdyž ho vidíš přes hru, půjde to.", 30_000)); p.rekni(if (p.pres) "Titulek svítí půl minuty" else "Titulek svítí půl minuty, přepni na Xbox") }
                },
                udajeVRohu(HRY))
    }

    /** Vstup, na který vede první lístek pro HDMI, u Fukiho Xbox. */
    private fun vstup() = Spousteni.listky(c).firstOrNull { it.druh == "hdmi" }?.cil?.toIntOrNull() ?: 1

    /** Bez Projectivy musí na HDMI vést jiná cesta. Která na projektoru funguje, ukáže jen zkouška. */
    private fun vstupPres(): Radek {
        val cesty = Spousteni.cestyHdmi(c, vstup())
        return vyber("Na HDMI přepíná", listOf("" to "samo (${cesty.first().jmeno})") + cesty.map { it.klic to it.jmeno }, { it }, { volby.hdmiCesta }, "Aby to šlo i bez Projectivy, vyber jinou a zkus ji", R.drawable.ic_cable, VSTUP, klic = "cesta") { volby.hdmiCesta = it }
    }

    /** Titulky kreslí služba usnadnění. Bez ní to nejde, proto vede nejdřív tam. */
    private fun titulky() {
        if (Domu.povolena(c)) { volby.titulky = !volby.titulky; Domu.ziva?.titulky() }
        else { volby.titulky = true; usnadneni("V Usnadnění zapni ${jmenoSluzby()}") }
    }

    // ---- údaje v rohu: vede sem HDMI a hry i Teploty, volba je jedna ----

    private fun udajeVRohu(oddil: String) = Radek("Údaje v rohu", { Stitek.ROHY.first { it.first == volby.roh }.second }, "Teplota laseru, jas a rozlišení malým písmem přes hru i film", R.drawable.ic_gauge, oddil, dal = true, klic = "roh") { p.otevri(roh()) }

    private fun roh() = Stranka("Údaje v rohu", "Malý štítek přes cokoli, co je zrovna na plátně. Kreslí ho stejná služba jako panel.") { listOf(
        if (Domu.povolena(c)) vyber("Zobrazit teplotu", Stitek.ROHY, { "" }, { volby.roh }, "Teplejší z obou laserů, obnovuje se po dvou vteřinách", R.drawable.ic_thermometer) { volby.roh = it; Domu.ziva?.stitek?.nastav() }
        else Radek("Zobrazit teplotu", { "zapnout službu" }, "Přes obraz smí kreslit jen služba usnadnění", R.drawable.ic_thermometer, dal = true, odchod = true) { volby.roh = Stitek.VPRAVO_NAHORE; usnadneni("V Usnadnění zapni ${jmenoSluzby()}") },
        prepinac("Přidat rozlišení", "Vstup puštěný z Kina ukáže celý signál, třeba 3840 × 2160  60 Hz  HDR. Jinak velikost videa.", R.drawable.ic_monitor, "", { volby.rohRozliseni }) { volby.rohRozliseni = it; Domu.ziva?.stitek?.nastav() },
        prepinac("Přidat jas laseru", JAS_OVLADACE, R.drawable.ic_sun_medium, "", { volby.rohJas }) { volby.rohJas = it; Domu.ziva?.stitek?.nastav() })
    }

    // ---- zařízení: teploty ----

    /** Poslední měření. Čte se mimo hlavní vlákno: pomalý ovladač by jinak zasekl celé nastavení. */
    private var teploty: List<Teploty.Udaj> = emptyList()
    private var ventilator: Int? = null
    private var jas: Signal.Jas? = null
    /** Ozvaly se už někdy? Řádek pak zůstane, i když jedno čtení selže, a napíše, že teď neměří. */
    private var bylVentilator = false
    private var bylJas = false
    /** Které řádky stránka Všechna čidla má. Prázdná se liší podle toho, jestli už nějaké měření přišlo. */
    private fun radkyCidel() = teploty.map { it.klic } + listOf("$bylVentilator", "$bylJas", "${zmereno == 0L}")
    private var meri = false
    /** Kdy přišlo poslední měření podle [Teploty.hodiny]. Nula = ještě žádné. */
    private var zmereno = 0L
    private val cerstve get() = Teploty.cerstve(Teploty.hodiny(), zmereno)

    /** Měří se, jen když je otevřená stránka, která teploty ukazuje. */
    fun merTeploty() {
        if (meri || p.cesta.lastOrNull()?.teploty != true) return
        meri = true
        vedle {
            val t = Teploty.nacti(); val f = Teploty.ventilator(); val j = Signal.jas()
            p.ui.post {
                meri = false
                if (!p.zije) return@post
                val pred = radkyCidel()
                teploty = t; ventilator = f; jas = j; zmereno = Teploty.hodiny()
                if (f != null) bylVentilator = true
                if (j != null) bylJas = true
                val jine = radkyCidel() != pred
                // Přibyl jiný řádek: řádky na stránce Všechna čidla se staví znovu. Jinak se mění jen čísla.
                if (jine && p.tady.klic == "cidla") p.kresli() else p.obnov()
            }
        }
    }

    private fun lasery() = listOf("projektor2" to "Laser 1", "projektor3" to "Laser 2").map { (klic, jmeno) ->
        val u = teploty.firstOrNull { it.klic == klic }
        // Staré číslo se neukazuje, vypadalo by jako dnešní teplota. Tři tečky znamenají „čekám na nové“.
        if (!cerstve) Cislo(jmeno, "…", Teploty.NEVIM) else if (u?.stupne == null) Cislo(jmeno, "neměří", Teploty.NEVIM) else Cislo(jmeno, u.hodnota, Teploty.barva(u.stupne))
    }

    private fun sekceTeploty() = Stranka("Teploty", "Jak je projektor teplý právě teď.", klic = "teploty", teploty = true, cisla = ::lasery) { listOfNotNull(
        Radek("Všechna čidla", podpis = "Laser, barevné kolo, procesor a ventilátor", ikona = R.drawable.ic_thermometer, oddil = PREHLED, dal = true, klic = "cidla") {
            if (p.pres) p.otevri(cidla()) else p.spust(Intent(c, TeplotyObrazovka::class.java))?.let(p::rekni)
        },
        udajeVRohu(PREHLED),
        Radek("Historie a grafy", { Mereni.seznam(Merak.slozka(c)).size.let { if (it == 0) "zatím nic" else pocet(it, "měření", "měření", "měření") } }, "Každé zapnutí projektoru zvlášť, porovnání s destičkou a bez ní", R.drawable.ic_chart_line, PREHLED, dal = true, klic = "historie") { p.otevri(historie()) },
        prepinac("Zapisovat každou minutu", "Dokud projektor svítí. Uložená měření zůstanou, i když to vypneš.", R.drawable.ic_timer, ZAZNAM, { volby.mereni }) { volby.mereni = it },
        vyber("Označení měření", Mereni.NAZVY.map { it to Mereni.popis(it) }, { it }, { volby.mereniNazev }, "Název dostane tohle zapnutí a všechna další, dokud ho nezměníš", R.drawable.ic_tag, ZAZNAM, klic = "nazev") { volby.mereniNazev = it; vedle { Merak.prejmenujBezici(c.applicationContext) } },
        exportMereni(ZAZNAM),
        if (volby.mereni && !Domu.povolena(c)) Radek("Při hraní se nemusí měřit", { "zapnout službu" }, "V Usnadnění zapni ${jmenoSluzby()}, ať Kino běží pořád", R.drawable.ic_triangle_alert, ZAZNAM, dal = true, odchod = true, klic = "sluzba") { usnadneni("Zapni ${jmenoSluzby()}") } else null)
    }

    private fun exportMereni(oddil: String) = Radek("Export do telefonu", { "CSV" }, "Tabulka pro Excel a pro Clauda přes QR kód, jde tam i napsat vlastní název", R.drawable.ic_file_spreadsheet, oddil, dal = true, odchod = true, klic = "csv") { naTelefon(mereni = true) }

    /** Totéž co [TeplotyObrazovka], jen jako řádky: v bočním menu se kvůli teplotám od obrazu neodchází. */
    private fun cidla() = Stranka("Všechna čidla", "Obnovuje se po dvou vteřinách.", klic = "cidla", teploty = true) {
        teploty.map { u -> Radek(u.jmeno, { if (!cerstve) "…" else teploty.firstOrNull { it.klic == u.klic }?.takeIf { it.stupne != null }?.hodnota ?: "neměří" }, ikona = R.drawable.ic_thermometer, klic = u.klic) } +
            listOfNotNull(if (bylVentilator) Radek("Ventilátor", { if (!cerstve) "…" else ventilator?.let { "stupeň $it" } ?: "neměří" }, ikona = R.drawable.ic_activity, klic = "ventilator") else null,
                if (bylJas) Radek("Jas laseru", { if (!cerstve) "…" else jas?.slovy ?: "neměří" }, JAS_OVLADACE, R.drawable.ic_sun_medium, klic = "jas") else null)
                .ifEmpty { if (teploty.isEmpty()) listOf(Radek(if (zmereno == 0L) "Čtu čidla…" else "Projektor žádnou teplotu neukázal", tlumene = true)) else emptyList() }
    }

    /** Null = ještě se čte. */
    private var behy: List<Merak.Souhrn>? = null
    private var kolikBehu = 0
    private var celkemMs = 0L

    private fun nactiBehy() = vedle {
        val vse = Merak.prehled(c.applicationContext)
        p.ui.post { behy = vse.take(BEHU); kolikBehu = vse.size; celkemMs = vse.sumOf { it.provozMs }; if (p.zije && p.tady.klic == "historie") p.kresli() }
    }

    private fun historie() = Stranka("Historie a grafy", klic = "historie", otevreno = { nactiBehy() },
        ted = { "Dokud projektor svítí, zapíše se každou minutu, jak je teplý." + if (kolikBehu == 0) "" else " Zatím $kolikBehu× zapnutý, dohromady ${Mereni.doba(celkemMs)}." }) {
        behy?.map { b -> Radek("${b.kdy}   ${Mereni.popis(b.nazev)}", { Mereni.doba(b.provozMs) }, b.laser + ". OK ukáže graf.", R.drawable.ic_chart_line, dal = true, odchod = true, klic = "beh.${b.cislo}") { p.spust(GrafObrazovka.zamer(c, b.cislo))?.let(p::rekni) } }
            ?.ifEmpty { listOf(Radek("Zatím žádné měření", text = "První přibude do minuty, když projektor teploty hlásí.", tlumene = true)) } ?: listOf(Radek("Čtu uložená měření…", tlumene = true))
    }

    // ---- zařízení: projektor a síť ----

    private fun projektor() = Stranka("Projektor a síť", "Obrazovky samotného projektoru. Zpátky do Kina vede Domů.", klic = "projektor") {
        MenuProjektoru.nacti(c).filter { !it.pokrocile }.map { radekProjektoru(it, "Nastavení projektoru") } + listOf(
            dostupnePlochy("Diagnostika"),
            Radek("Signál HDMI a jas", podpis = "Hodnoty obrazu a jasu, jak je projektor dává. Hodí se, když něco nesedí.", ikona = R.drawable.ic_activity, oddil = "Diagnostika", dal = true, klic = "hlaseni") { otevriHlaseni() },
            Radek("Paměť aplikace", { pamet() }, "Kolik si Kino právě bere z paměti projektoru", R.drawable.ic_memory_stick, "Diagnostika", klic = "pamet"),
            Radek("Pokročilé možnosti", podpis = "Servisní menu laseru a nouzový návrat k Projectivy", ikona = R.drawable.ic_wrench, oddil = "Pokročilé", dal = true, klic = "pokrocile") { p.otevri(pokrocile()) })
    }

    private fun radekProjektoru(m: MenuProjektoru.Vstup, oddil: String = "") = Radek(m.jmeno, podpis = m.podpis, ikona = m.ikona, oddil = oddil, dal = true, odchod = true, klic = m.jmeno) { otevriProjektor(m) }
    private fun otevriProjektor(m: MenuProjektoru.Vstup) { if (m.zprava) c.sendBroadcast(m.zamer) else Spousteni.system(c, m.zamer)?.let { p.rekni("${m.jmeno}: $it") } }

    private fun pokrocile() = Stranka("Pokročilé možnosti", "Každá z nich se napřed zeptá.") {
        MenuProjektoru.nacti(c).filter { it.pokrocile }.map { m -> Radek(m.jmeno, podpis = m.podpis, ikona = m.ikona, dal = true, klic = m.jmeno) {
            p.otevri(potvrd(m.jmeno, "${m.podpis} Zpátky do Kina vede Domů.", "Otevřít") { otevriProjektor(m); if (p.zprava.isEmpty()) p.odesel() }) } } +
        Radek("Nouzový návrat k Projectivy", podpis = "Kdyby Kino zlobilo. Nic se nesmaže.", ikona = R.drawable.ic_triangle_alert, dal = true, klic = "nouze") {
            p.otevri(potvrd("Nouzový návrat", "Nic se nesmaže. Kino přestane být hlavní plochou a hned se otevře Projectivy.", "Vrátit Projectivy", "Kino už neotevře ani Domů, ani zapnutí projektoru. Zpátky to zapneš v Nastavení → Start a ovladač.") {
                Kino.nouze(c)
                val chyba = Spousteni.aplikaci(c, Kino.PROJECTIVY)
                if (chyba == null) p.odesel() else p.rekni("Projectivy: $chyba")
            })
        }
    }

    private fun dostupnePlochy(oddil: String = "") = Radek("Dostupné plochy", podpis = "Kdo se o hlavní plochu hlásí a deník startů. Kdyby něco nesedělo, vyfoť to Claudovi.", ikona = R.drawable.ic_info, oddil = oddil, dal = true, klic = "plochy") {
        var ted: List<String>? = null
        val denik = Zaznam.precti(c).takeLast(16)
        val s = Stranka("Dostupné plochy", "Hlavní plochy a vstupy, jak je vidí Android.") { listOf(
            Radek("Hlavní plocha", text = ted?.joinToString("\n") ?: "Čtu…"),
            Radek("Deník", text = denik.ifEmpty { listOf("zatím nic") }.joinToString("\n"))) }
        p.otevri(s)
        vedle { val t = HlavniPlocha.hlaseni(c.applicationContext); p.ui.post { ted = t; if (p.zije && p.tady === s) p.kresli() } }
    }

    /** Čte se mimo hlavní vlákno. Hodnoty z HDMI jsou z chvíle, kdy byl na plátně vstup: v nastavení už vidět nejsou. */
    private fun otevriHlaseni() {
        var ted: List<String>? = null
        val s = Stranka("Signál HDMI a jas", "Na rozlišení z Xboxu zapni v Údajích v rohu „Přidat rozlišení“, přepni na chvilku na Xbox a vrať se sem.") {
            val mimo = Signal.mimoKino
            listOf(Radek(if (p.pres) "Teď" else "Teď v Kinu", text = ted?.joinToString("\n") ?: "Čtu…"),
                Radek("Naposledy mimo Kino", { mimo?.let { java.text.SimpleDateFormat("H:mm", java.util.Locale.ROOT).format(java.util.Date(it.first)) }.orEmpty() }, text = mimo?.second?.joinToString("\n") ?: "zatím nic"))
        }
        p.otevri(s)
        vedle { val t = Signal.syrove(); p.ui.post { ted = t; if (p.zije && p.tady === s) p.kresli() } }
    }

    /** Celá aplikace i s obrazem a videem, a kolik z toho je vlastní paměť programu proti stropu, který jí Android dává. */
    private fun pamet(): String {
        val m = android.os.Debug.MemoryInfo().also { android.os.Debug.getMemoryInfo(it) }
        val r = Runtime.getRuntime()
        return "${m.totalPss / 1024} MB, program ${(r.totalMemory() - r.freeMemory()) shr 20} z ${r.maxMemory() shr 20} MB"
    }

    // ---- zařízení: telefon a aktualizace ----

    private fun telefon() = Stranka("Telefon a aktualizace", klic = "telefon", otevreno = { if (p.pres && nabidka == null) hledejPriOtevreni() },
        ted = { "Máš verzi ${BuildConfig.VERSION_NAME}. Poslední kontrola: ${Kino.posledni(c)}." }) { listOfNotNull(
        Radek("Nastavit z telefonu", { "QR kód" }, "Odkazy, město a vlastní jména lístků nastavíš nejlíp telefonem", R.drawable.ic_qr_code, "Telefon", dal = true, odchod = true, klic = "telefon") { naTelefon() },
        exportMereni("Telefon"),
        Radek("Zkontrolovat nová videa a verzi", podpis = "Videa v projektoru: " + Kino.videa(c).joinToString { Video.popis(it.lastPathSegment!!) }.ifEmpty { "zatím žádná" }, ikona = R.drawable.ic_refresh_cw, oddil = VERZE, klic = "kontrola") {
            prace("Kontroluji GitHub…", hledani = true) { Kino.zkontroluj(c.applicationContext); hledejNovou() } },
        nabidka?.let { n -> Radek("Nainstalovat novou verzi 0.${n.cislo}", podpis = "Kino ji stáhne a otevře instalaci Androidu", ikona = R.drawable.ic_download, oddil = VERZE, odchod = true, klic = "instalace") { val souhlas = p.otevreni; prace("Stahuji novou verzi…") {
            val okno = Aktualizace.priprav(c.applicationContext, n)
            p.ui.post { instaluj(okno, "Nová verze", souhlas) }
        } } },
        *nase(),
        Radek("Novinky", podpis = "Co přibylo v posledních verzích", ikona = R.drawable.ic_sparkles, oddil = VERZE, dal = true, klic = "novinky") { p.otevri(novinky()) })
    }

    /** Jeden řádek na záznam: datum a pod ním, co přibylo. Na řádky se jen najíždí, nic nedělají. */
    private fun novinky() = Stranka("Novinky", "Co přibylo v posledních verzích, nejnovější nahoře. Máš verzi ${BuildConfig.VERSION_NAME}.") {
        Novinky.vse(c).map { z -> Radek(z.kdy.ifEmpty { "Novinky" }, text = z.co.joinToString("\n") { "•  $it" }) }.ifEmpty { listOf(Radek("Zatím tu nic není", tlumene = true)) }
    }

    /**
     * Naše další aplikace, které v projektoru jsou. Novou verzi Kino stáhne samo a předá instalátoru Androidu (jako tu
     * svoji), jinak řádek aplikaci jen otevře.
     */
    private fun nase() = Nase.stav(c).map { s ->
        if (s.nova) Radek("${s.a.jmeno}: nainstalovat novou verzi", { s.popis }, "Kino ji stáhne a otevře instalaci. Je velká, chvíli to potrvá.", R.drawable.ic_download, VERZE, odchod = true, klic = "nase.${s.a.balicek}") {
            val souhlas = p.otevreni
            prace("Stahuji ${s.a.jmeno}, chvíli to potrvá…") {
                val okno = Nase.priprav(c.applicationContext, s.a)
                p.ui.post { instaluj(okno, "Nová verze ${s.a.jmeno}", souhlas) }
            }
        } else Radek(s.a.jmeno, { s.popis }, "Naše aplikace v projektoru. OK ji otevře.", R.drawable.ic_package, VERZE, odchod = true, klic = "nase.${s.a.balicek}") {
            // Stejnou cestou jako lístek, ať Domů i panel vědí, kam se odešlo.
            Spousteni.spust(c, Listek("app", s.a.balicek, s.a.jmeno))?.let { p.rekni("${s.a.jmeno}: $it") }
        }
    }.toTypedArray()

    /**
     * Okno instalátoru Androidu. Stahování trvá: kdo mezitím odešel (třeba na Xbox), tomu instalátor do hry nevyskočí.
     * Stažený a ověřený soubor zůstane a příští OK ho použije hned. [souhlas] = při kterém otevření menu člověk instalaci
     * potvrdil. Zavřené a znovu otevřené menu je nové rozhodnutí, televizi mu instalátor přerušit nesmí.
     */
    private fun instaluj(okno: Intent, co: String, souhlas: Int) {
        if (!p.zije || !p.naPlatne || souhlas != p.otevreni) { p.rekni("$co je stažená. Instalaci pustíš dalším OK."); return }
        try { c.startActivity(if (c is Activity) okno else okno.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); p.odesel() }
        catch (e: android.content.ActivityNotFoundException) { p.rekni("Instalaci nejde otevřít, projektor na to nic nemá") }
        catch (e: SecurityException) { p.rekni("Instalaci projektor nedovolil") }
    }

    // ---- hledání nové verze ----

    private var nenasel = false
    private var pokusu = POKUSU
    /**
     * Síť naběhla a předchozí hledání ještě běží. Když skončí jakoukoli chybou (i vypršením času), hned se jednou
     * zopakuje: ptalo se ještě bez sítě.
     */
    private var ceka = false
    private val hledejZnovu = Runnable { if (p.zije && p.naPlatne) { if (pracuje) ceka = true else hledejPriOtevreni() } }

    /**
     * Po zapnutí projektoru Wi-Fi ještě neběží. Jak naběhne, novou verzi si nastavení najde samo. Když hledání skončí
     * bez internetu, zopakuje se: síť bývá hlášená dřív, než přes ni něco projde, a předchozí dotaz mohl skončit až po
     * jejím naběhnutí.
     */
    fun hledejZnovuZa(ms: Long) { pokusu = POKUSU; p.ui.removeCallbacks(hledejZnovu); p.ui.postDelayed(hledejZnovu, ms) }
    /** Kdo si odskočil připojit Wi-Fi, tomu po návratu nezůstane stará chyba. */
    fun poNavratu() { if (nenasel) hledejZnovuZa(0) }
    fun hledejPriOtevreni() = prace("Hledám novou verzi…", hledani = true) { hledejNovou() }

    internal fun hledejNovou() {
        val z = Aktualizace.zdroj
        val n = if (z != null) z() else Aktualizace.najdi(Kino.sit(c).vydani(Zdroj(), Zdroj.APLIKACE), BuildConfig.VERSION_CODE)
        Znamky.verze(c, n?.cislo ?: 0)
        Nase.zjisti(c)
        val nase = Nase.stav(c).map { it.popis }
        p.ui.post {
            // Proti tomu, co se kreslilo naposledy: verze v projektoru se mění i mimo tuhle kontrolu (aplikace se aktualizovala).
            val jinak = nase != naseVidet
            naseVidet = nase
            // Nejen když nabídka přibude: další kontrola může najít novější verzi, nebo už žádnou. Starý řádek by dál
            // nabízel a stahoval tu původní.
            val zmena = nabidka != n
            nabidka = n
            // Sekce Telefon a aktualizace se překreslí hned, výběr drží klíč řádku, takže zůstane, kde byl. Jinde se jen
            // rozsvítí tečka u sekce, nic neposkočí.
            if ((zmena || jinak) && p.zije) { p.kresliZnacky(); if (p.cesta.lastOrNull()?.klic == "telefon") p.kresli() }
        }
    }

    /** [hledani] = když to skončí jen proto, že projektor není na internetu, zkusí se to za chvilku znovu. */
    private fun prace(popis: String, hledani: Boolean = false, co: () -> Unit) {
        // Na OK má člověk dostat odpověď, i když předchozí stahování ještě běží (třeba od minulého otevření menu).
        if (pracuje) { if (!hledani) p.rekni("Předchozí práce ještě běží, zkus to za chvilku."); return }
        pracuje = true
        p.rekni(popis)
        Thread {
            var bez = false
            val chyba = try { co(); "" } catch (e: Exception) { bez = Kino.bezSite(e); Kino.nepovedlo(e) }
            p.ui.post {
                pracuje = false
                val cekalo = ceka; ceka = false
                if (!p.zije) return@post
                if (chyba.isNotEmpty() || p.zprava == popis) p.rekni(chyba)
                // Chyba instalace zůstane vidět, hledání by ji přepsalo.
                if (!hledani) return@post
                nenasel = chyba.isNotEmpty()
                p.ui.removeCallbacks(hledejZnovu)
                // Mimo plátno se neptá, po návratu to zopakuje [poNavratu].
                if (nenasel && cekalo && p.naPlatne) hledejPriOtevreni() else if (bez && pokusu > 0) { pokusu--; p.ui.postDelayed(hledejZnovu, 5_000) }
            }
        }.start()
    }

    // ---- lístky ----

    val listky: Poradi<Listek> = Poradi("Lístky na ploše", "Vstup HDMI změníš přímo u lístku, jméno v telefonu.", R.drawable.ic_ticket, { Spousteni.listky(c) }, { f -> synchronized(Volby.LISTKY) { f(Spousteni.listky(c))?.let { volby.listky = it; true } ?: false } }, { it.jmeno }, {
        when (it.druh) { "hdmi" -> "vstup HDMI ${it.cil}"; "vse" -> "všechny aplikace"; "nastaveni" -> "tohle nastavení"; "doma" -> "vzkazy, nákup a myčka"; "tv" -> "živě stanice ČT"; else -> if (aplikace.any { a -> a.balicek == it.cil }) "aplikace" else "v projektoru není" }
    }, { if (it.druh == "nastaveni") "Nastavení pak otevřeš jen z Projectivy jako aplikaci Fuki Kino." else "" },
        { l -> if (l.druh == "hdmi") listOf(Uprava<Listek>("Vstup", { "HDMI ${it.cil}" }, "OK přepne lístek na další volný vstup", "Jiný volný vstup není, HDMI 1 až ${Listek.VSTUPU} už svůj lístek mají", { if (it.jmeno == "HDMI ${it.cil}") "Lístek teď přepíná na HDMI ${it.cil}" else "${it.jmeno} teď přepíná na HDMI ${it.cil}" }, ::dalsiVstup)) else emptyList() }) { listOfNotNull(
        if (Spousteni.listky(c).size < Listek.NEJVYS) Radek("Přidat lístek", ikona = R.drawable.ic_plus, dal = true) { p.otevri(dalsiListek()) } else null,
        Radek("Vrátit výchozí lístky", ikona = R.drawable.ic_undo_2, dal = true) { p.otevri(potvrd("Výchozí lístky", "Vrátí se Plex, YouTube, Xbox, Aplikace a Nastavení. Tvoje pořadí a jména se zahodí.", "Vrátit") { synchronized(Volby.LISTKY) { volby.listky = emptyList() }; p.zpet() }) })
    }

    /**
     * Lístek pro HDMI přepne na další vstup, který ještě svůj lístek nemá ([Listek.dalsiVstup]). Jméno a obrázek
     * zůstávají (Xbox je pořád Xbox), jen lístek pojmenovaný podle vstupu se přejmenuje s ním. Null = volný vstup není.
     */
    private fun dalsiVstup(ted: List<Listek>, k: Int): Listek? = Listek.dalsiVstup(ted, k, 1)?.let { n ->
        val l = ted[k]
        if (l.jmeno == "HDMI ${l.cil}") Spousteni.novy(c, "hdmi", n, "HDMI $n") else l.copy(cil = n)
    }

    /**
     * Nabídka mohla zestárnout: lístek Doma se přidává sám, ukládá i telefon. Proto se místo i to, jestli lístek na ploše
     * už není, ověřuje znovu těsně před zápisem. Vrací větu pro člověka, prázdnou = přidáno.
     */
    private fun pridejListek(l: Listek): String = synchronized(Volby.LISTKY) {
        val ted = Spousteni.listky(c)
        when {
            ted.any { it.druh == l.druh && it.cil == l.cil } -> "${l.jmeno} už na ploše je"
            ted.size >= Listek.NEJVYS -> "Plocha je plná, víc než ${Listek.NEJVYS} lístků se na ni nevejde"
            else -> { if (l.druh == "doma") volby.domaZna = true; if (l.druh == "tv") volby.tvZna = true; volby.listky = ted + l; "" }
        }
    }

    private fun dalsiListek() = Stranka("Přidat lístek", "Přidá se na konec, pořadí pak změníš.") {
        val je = Spousteni.listky(c).map { it.druh to it.cil }
        ((1..Listek.VSTUPU).map { Spousteni.novy(c, "hdmi", "$it", "HDMI $it") } + Spousteni.novy(c, "vse", "", "Aplikace") + Spousteni.novy(c, "nastaveni", "", "Nastavení") + Tv.LISTEK + listOfNotNull(Doma.LISTEK.takeIf { Doma.pripojeno(c) }) + aplikace.map { Spousteni.novy(c, "app", it.balicek, it.jmeno) })
            .filter { it.druh to it.cil !in je && it.jmeno.isNotEmpty() }
            .map { l -> Radek(l.jmeno, { when (l.druh) { "hdmi" -> "vstup"; "vse" -> "všechny aplikace"; "nastaveni" -> "tohle nastavení"; "doma" -> "vzkazy, nákup a myčka z domácího panelu"; "tv" -> "živě stanice ČT"; else -> "" } }, ikona = R.drawable.ic_plus) { pridejListek(l).let { proc -> p.zpet(); p.rekni(proc) } } }
            .ifEmpty { listOf(Radek("Všechno už na ploše je", tlumene = true) { p.zpet() }) }
    }

    // ---- aplikace ----

    private fun seznamAplikaci() = SeznamAplikaci.rozdel(aplikace, volby.aplikaceHlavni, volby.aplikaceSkryte)

    /** Podle abecedy, ne v pořadí ze seznamu: řádek by jinak po změně utíkal ovladači pod rukama. */
    fun aplikaceVse() = Stranka("Seznam aplikací", "Co ukáže lístek Aplikace. OK otevře, kde aplikace bude, pořadí a lístek na plochu.") {
        aplikace.map { a -> Radek(a.jmeno, { seznamAplikaci().kde(a.balicek).popis }, ikona = R.drawable.ic_app_window, dal = true, klic = "aplikace.${a.balicek}") { p.otevri(aplikaceJedna(a)) } }
    }

    /** Null = taková aplikace v projektoru není. */
    fun aplikaceJedna(balicek: String?) = aplikace.firstOrNull { it.balicek == balicek }?.let(::aplikaceJedna)

    private fun aplikaceJedna(a: Spousteni.Aplikace) = Stranka(a.jmeno, "Kde bude v seznamu, který otevírá lístek Aplikace.") {
        val s = seznamAplikaci()
        val posun = { o: Int ->
            val n = SeznamAplikaci.posun(volby.aplikaceHlavni, a.balicek, o, aplikace.map { it.balicek }.toSet())
            if (n == null) p.rekni(if (o < 0) "${a.jmeno} už je první" else "${a.jmeno} už je poslední z hlavních")
            else { volby.aplikaceHlavni = n; p.rekni(seznamAplikaci().hlavni.let { h -> "${a.jmeno}: ${h.indexOfFirst { it.balicek == a.balicek } + 1}. z ${pocet(h.size, "hlavní", "hlavních", "hlavních")}" }) }
        }
        val hlavni = s.kde(a.balicek) == SeznamAplikaci.Kde.HLAVNI
        listOfNotNull(
            vyber("Ukázat", SeznamAplikaci.Kde.values().map { it to it.popis }, { "" }, { seznamAplikaci().kde(a.balicek) }, "Hlavní jsou nahoře, ostatní pod nimi podle abecedy", R.drawable.ic_layout_grid, klic = "kde") { SeznamAplikaci.presun(volby, a.balicek, it) },
            if (hlavni) Radek("Posunout dopředu", podpis = "Pořadí mezi hlavními aplikacemi", ikona = R.drawable.ic_arrow_up, klic = "dopredu") { posun(-1) } else null,
            if (hlavni) Radek("Posunout dozadu", podpis = "Pořadí mezi hlavními aplikacemi", ikona = R.drawable.ic_arrow_down, klic = "dozadu") { posun(1) } else null,
            if (Spousteni.listky(c).none { it.druh == "app" && it.cil == a.balicek }) Radek("Přidat i na plochu", podpis = "Vlastní lístek vedle Xboxu a Televize", ikona = R.drawable.ic_plus, klic = "plocha") { pridejListek(Spousteni.novy(c, "app", a.balicek, a.jmeno)).let { proc -> p.kresli(); p.rekni(proc.ifEmpty { "${a.jmeno} je na ploše" }) } } else null)
    }

    // ---- vzhled plochy ----

    /** Vzhled lístků. V nabídce možností náhled ukazuje tu, na které ovladač stojí, uloží se až po OK. */
    private fun vzhled() = Stranka("Vzhled plochy", "V nabídce uvidíš každou možnost hned v náhledu. Uloží se až po OK.", nahled = true) {
        val podoba = volby.podoba
        val listku = Spousteni.listky(c).size
        val velkych = podoba.velkych(listku)
        fun <T> volba(popis: String, moznosti: List<Pair<T, String>>, cti: (Podoba) -> T, podpis: String, ikona: Int, uprav: (Podoba, T) -> Podoba) =
            vyber(popis, moznosti, { "$it %" }, { cti(volby.podoba) }, podpis, ikona, podoba = { uprav(volby.podoba, it) }) { volby.podoba = uprav(volby.podoba, it) }
        fun prepni(popis: String, hodnota: (Podoba) -> String, podpis: String, ikona: Int, uprav: (Podoba) -> Podoba) = Radek(popis, { hodnota(volby.podoba) }, podpis, ikona) { volby.podoba = uprav(volby.podoba); p.rekni(""); p.kresli() }
        listOf(
            Radek("Plocha", { if (volby.promitani) "promítání" else "původní" }, if (volby.promitani) "Velká jména a pozadí z videa, tady i na ostatních obrazovkách Kina. OK vrátí původní vzhled." else "Celé Kino vypadá, jak to bylo dřív. OK zapne promítání.", R.drawable.ic_monitor) { volby.promitani = !volby.promitani; p.rekni(""); p.kresli() },
            volba("Vybraný lístek", Podoba.VYBER, { it.vyber }, "Jak poznáš, na kterém stojíš", R.drawable.ic_ticket) { p, x -> p.copy(vyber = x) },
            if (podoba.vyber == Podoba.NATRZENY) Radek("Síla záře", { "bez záře" }, "Světlo kolem vybraného lístku", R.drawable.ic_sparkles, tlumene = true, klic = "zare") { p.rekni("Záři má jen volba „natržený a záře“ a „rámeček a záře“") }
            else volba("Síla záře", Podoba.ZARE.map { it to "$it %" }, { it.zare }, "Světlo kolem vybraného lístku", R.drawable.ic_sparkles) { p, x -> p.copy(zare = x) },
            prepni("Ostatní lístky", { if (it.tlumit) "ztlumit" else "nechat svítit" }, "Lístky, na kterých zrovna nestojíš. OK přepne.", R.drawable.ic_sun_medium) { it.copy(tlumit = !it.tlumit) },
            volba("Pruh pod lístky", Podoba.PRUH.mapIndexed { i, t -> i to t }, { it.pruh }, "Sklo kolem lístků. Za ním hraje video.", R.drawable.ic_panel_right) { p, x -> p.copy(pruh = x) },
            volba("Velikost lístků", Podoba.VELIKOST.mapIndexed { i, t -> i to t.first }, { it.velikost }, "Větší jsou líp vidět z gauče, menších se vejde víc", R.drawable.ic_layout_grid) { p, x -> p.copy(velikost = x) },
            // Popis rozložení závisí na velikosti a počtu lístků.
            prepni("Rozložení lístků", { if (it.utrzky) "velké a útržky" else "všechny stejné" }, when {
                !podoba.utrzky -> "Co se nevejde, je za okrajem a pruh se posouvá"
                velkych >= listku -> "Teď se vejdou všechny celé, útržky nejsou potřeba"
                !podoba.vejdouSe(listku) -> "Teď: ${pocet(velkych, "velký", "velké", "velkých")}, ostatní jako útržek. Ani tak se všechny nevejdou, řada se posouvá."
                else -> "Teď: ${pocet(velkych, "velký", "velké", "velkých")}, ostatní jako útržek s ikonou. Na kterém stojíš, ten se zvětší."
            }, R.drawable.ic_app_window) { it.copy(utrzky = !it.utrzky) },
            Radek("Vrátit výchozí vzhled", ikona = R.drawable.ic_undo_2) { volby.podoba = Podoba(); volby.promitani = true; p.kresli(); p.rekni("Vzhled je zase výchozí") })
    }

    // ---- společné kusy ----

    /** Velké nastavení na daném místě. Vede tam boční menu, když něco přes obraz nejde. */
    private fun velke(kam: String) { p.spust(Intent(c, Obrazovka::class.java).putExtra(Spousteni.KAM, kam))?.let(p::rekni) }

    private fun potvrd(nadpis: String, co: String, ano: String, dole: String = "", akce: () -> Unit) = Stranka(nadpis, co) { listOf(
        Radek("Nechat být", podpis = dole, ikona = R.drawable.ic_undo_2) { p.zpet() }, Radek(ano, podpis = dole, ikona = R.drawable.ic_check) { p.zpet(); akce() }) }

    /** Vypínač. OK ho přepne. */
    private fun prepinac(popis: String, podpis: String, ikona: Int, oddil: String, cti: () -> Boolean, zapis: (Boolean) -> Unit) =
        Radek(popis, podpis = podpis, ikona = ikona, oddil = oddil, zapnuto = cti, klic = popis) { zapis(!cti()) }

    /**
     * Výběr z několika možností. OK otevře jejich seznam, šipkami se v něm vybírá a teprve OK uloží. Hodnota, kterou
     * nabídka nezná (třeba z telefonu), je v seznamu navíc první. [podoba] = jak by s možností vypadala plocha.
     */
    private fun <T> vyber(popis: String, moznosti: List<Pair<T, String>>, jinak: (T) -> String, cti: () -> T, podpis: String = "", ikona: Int = 0, oddil: String = "", klic: String = popis, podoba: ((T) -> Podoba)? = null, zapis: (T) -> Unit): Radek {
        fun nabidka() = cti().let { t -> if (moznosti.any { it.first == t }) moznosti else listOf(t to jinak(t)) + moznosti }
        return Radek(popis, { nabidka().first { it.first == cti() }.second }, podpis, ikona, oddil, dal = true, klic = klic) {
            p.otevri(Stranka(popis, podpis, nahled = podoba != null, stoji = { "m.${cti()}" }) {
                nabidka().map { (h, t) -> (h == cti()).let { ted -> Radek(t, { if (ted) "vybráno" else "" }, ikona = if (ted) R.drawable.ic_check else 0, podoba = podoba?.invoke(h), klic = "m.$h") { p.zpet(); zapis(h); p.kresli() } } }
            })
        }
    }

    /** Vlákno, které aplikaci nebrání skončit, kdyby ho ovladač zdržel. */
    private fun vedle(co: () -> Unit) { Thread({ try { co() } catch (e: Exception) { p.ui.post { meri = false } } }, "nastaveni").apply { isDaemon = true }.start() }

    /**
     * Vlastnost položky seznamu, kterou OK přepne na další hodnotu. [dalsi] dostane seznam, jaký je právě teď, a místo
     * položky v něm. Vrátí změněnou položku, nebo null = změnit nejde ([nejde] řekne proč).
     */
    class Uprava<T>(val popis: String, val hodnota: (T) -> String, val podpis: String, val nejde: String, val hotovo: (T) -> String, val dalsi: (List<T>, Int) -> T?)

    /**
     * Seznam, kterému jde měnit pořadí a odebírat položky. Při přesunu šipky hýbou položkou, OK ji položí a Zpět vrátí.
     *
     * Seznam se může změnit, i když je nabídka otevřená (lístek Doma se přidává sám, ukládá i telefon). Proto se nic
     * neukládá naslepo: [zmen] dostane seznam, jaký je právě teď, a vrátí nový, nebo null = nic neměnit. Čtení i zápis
     * dělá volající v jednom kroku. Vrací true, když se zapsalo.
     */
    inner class Poradi<T>(nadpis: String, co: String, private val ikona: Int, private val cti: () -> List<T>, private val zmen: ((List<T>) -> List<T>?) -> Boolean, private val jmeno: (T) -> String,
        private val popis: (T) -> String, private val varovani: (T) -> String = { "" }, private val upravy: (T) -> List<Uprava<T>> = { emptyList() }, otevreno: () -> Unit = {}, private val dalsi: () -> List<Radek>) : Presun {
        private val zmenilSe = "Seznam se mezitím změnil, zkus to znovu"
        private var prac: MutableList<T>? = null
        /** Seznam ve chvíli, kdy přesun začal. Uloží se jen přes něj. */
        private var puvodni: List<T> = emptyList()
        private var odkud = 0
        val stranka = Stranka(nadpis, co, otevreno = otevreno) { radky() }

        /** Stránka položky na místě [i], jako by na ni člověk v seznamu zmáčkl OK. Null = taková tam není. */
        fun polozka(i: Int): Stranka? = cti().let { l -> l.getOrNull(i)?.let { akce(i, it, l) } }

        private fun radky(): List<Radek> {
            val r = prac
            val videl = r ?: cti()
            return videl.mapIndexed { i, x -> Radek("${i + 1}.  ${jmeno(x)}", { if (r == null) popis(x) else if (i == p.tady.misto) "▲ ▼  přesouváš" else "" }, "OK otevře, co s tím jde udělat", ikona, dal = r == null) { p.otevri(akce(i, x, videl)) } } + if (r == null) dalsi() else emptyList()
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

        /** Provede úpravu a řekne, jak dopadla. Vrátí nový seznam a místo položky v něm, nebo null = nic se nezměnilo. */
        private fun proved(u: Uprava<T>, i: Int, x: T, videl: List<T>): Pair<List<T>, Int>? {
            var nasel = false
            var po: Pair<List<T>, Int>? = null
            zmen { ted -> kde(ted, videl, i, x)?.let { k -> nasel = true; u.dalsi(ted, k)?.let { nova -> ted.toMutableList().also { it[k] = nova; po = it to k } } } }
            p.kresli()
            p.rekni(po?.let { (l, k) -> u.hotovo(l[k]) } ?: if (nasel) u.nejde else zmenilSe)
            return po
        }

        /** První úprava položky přímo z jiné stránky (vstup HDMI v sekci HDMI a hry). */
        fun uprav(i: Int, x: T, videl: List<T>) { upravy(x).firstOrNull()?.let { proved(it, i, x, videl) } }

        /**
         * Co s položkou. Úprava (třeba jiný vstup HDMI) položku změní a nabídka zůstane otevřená: [i], [x] a [videl]
         * se proto drží aktuální, ať Přesunout a Odebrat potom míří na tu změněnou.
         */
        private fun akce(i0: Int, x0: T, videl0: List<T>): Stranka {
            var i = i0; var x = x0; var videl = videl0
            lateinit var s: Stranka
            s = Stranka(jmeno(x), popis(x)) { // Co se u položky dá nastavit (vstup HDMI), je první. Kvůli tomu sem člověk nejčastěji jde.
                upravy(x).map { u -> Radek(u.popis, { u.hodnota(x) }, u.podpis, R.drawable.ic_cable, klic = u.popis) { proved(u, i, x, videl)?.let { (l, k) -> videl = l; i = k; x = l[k]; s.nadpis = jmeno(x); s.co = popis(x); val co = p.zprava; p.kresli(); p.rekni(co) } } } + listOf(
                Radek("Přesunout", podpis = "Šipkami nahoru a dolů, OK položí a Zpět vrátí", ikona = R.drawable.ic_arrow_up) {
                    val ted = cti()
                    val k = kde(ted, videl, i, x)
                    p.zpet()
                    if (k == null) p.rekni(zmenilSe)
                    else { puvodni = ted; prac = ted.toMutableList(); odkud = k; p.tady.misto = k; p.tady.vybrane = null; p.presun = this; p.kresli(); p.rekni("Šipkami nahoru a dolů přesouvej, OK položí, Zpět vrátí.") }
                },
                Radek("Odebrat", podpis = varovani(x), ikona = R.drawable.ic_trash_2) {
                    var posledni = false
                    val ok = zmen { ted -> kde(ted, videl, i, x)?.let { k -> if (ted.size < 2) { posledni = true; null } else ted.filterIndexed { n, _ -> n != k } } }
                    if (posledni) p.rekni("Aspoň jedna položka musí zůstat") else { p.zpet(); p.rekni(if (ok) "${jmeno(x)}: odebráno" else zmenilSe) }
                }) }
            return s
        }

        override fun klavesa(k: Int) {
            val r = prac ?: return
            val i = p.tady.misto
            when (k) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    val n = if (k == KeyEvent.KEYCODE_DPAD_UP) i - 1 else i + 1
                    if (n in r.indices) { r.add(n, r.removeAt(i)); p.tady.misto = n; p.kresli() }
                }
                // Kdyby se seznam mezitím změnil, uložení staré kopie by změnu zahodilo.
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> konec(if (zmen { ted -> r.toList().takeIf { ted == puvodni } }) "Uloženo" else zmenilSe)
                KeyEvent.KEYCODE_BACK -> { p.tady.misto = odkud; konec("") }
            }
        }

        override fun zrus() { p.tady.misto = odkud; prac = null }

        fun konec(co: String) { prac = null; p.presun = null; p.kresli(); p.rekni(co) }
    }

    companion object {
        private const val KINO = "Kino"
        private const val JAS_OVLADACE = "Kolik hlásí ovladač projektoru. Jestli to sedí s jasem na plátně, ověřené není."
        private const val OVLADANI = "Ovládání"
        private const val ZARIZENI = "Zařízení"
        private const val LISTKY = "Lístky"
        private const val TELEVIZE = "Televize"
        private const val ZAPNUTI = "Po zapnutí"
        private const val NECINNOST = "Když se na nic nesahá"
        private const val TLACITKO_DOMU = "Tlačítko Domů"
        private const val TLACITKO_MENU = "Nastavení přes obraz"
        private const val VSTUP = "Vstup HDMI"
        private const val HRY = "Ve hře"
        private const val PREHLED = "Přehled"
        private const val ZAZNAM = "Záznam teplot"
        private const val VERZE = "Verze a videa"
        /** Kolik posledních zapnutí je v seznamu. Starší jsou v grafu (šipka vlevo) a v telefonu. */
        private const val BEHU = 40
        const val DOMU_NEBEZI = "Funguje, jen když tlačítko Domů otevírá Kino"
        /** Kolikrát se hledání nové verze samo zopakuje, když projektor není na internetu. Každé připojení začíná znovu. */
        private const val POKUSU = 3
        /** Tlačítka, která mají svou práci a boční menu otevírat nesmějí. */
        private val OBSAZENE = setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_POWER)
        private val MENU = listOf(Volby.MENU_VSUDE to "všude přes obraz", Volby.MENU_TV to "jen v Televizi", Volby.MENU_NIKDE to "nechat být")
        private val STRIDANI = listOf(0 to "až dohrají", 10 to "po 10 sekundách", 20 to "po 20 sekundách", 30 to "po 30 sekundách", 60 to "po 1 minutě", 180 to "po 3 minutách", 300 to "po 5 minutách", 600 to "po 10 minutách", 1800 to "po 30 minutách", 3600 to "po hodině")
        private val ZHASNOUT = listOf(0 to "nikdy", 10 to "po 10 minutách", 20 to "po 20 minutách", 30 to "po 30 minutách", 60 to "po hodině", 120 to "po 2 hodinách")
        private val ZVUK = listOf(0 to "vypnutý", 30 to "potichu", 60 to "středně", 100 to "naplno")
        private val KLID = listOf(0 to "nikdy", 1 to "po 1 minutě", 3 to "po 3 minutách", 5 to "po 5 minutách", 10 to "po 10 minutách")
    }
}
