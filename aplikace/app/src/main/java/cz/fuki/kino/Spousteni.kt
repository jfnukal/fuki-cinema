package cz.fuki.kino

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.os.Bundle

/** Co se stane po stisku lístku. */
object Spousteni {
    data class Aplikace(val balicek: String, val jmeno: String)

    private const val PLEX = "com.plexapp.android"
    private val YOUTUBE = Regex("youtube|smarttube|liskovsoft|com\\.teamsmart\\.videomanager", RegexOption.IGNORE_CASE)

    /** Všechno, co jde v projektoru otevřít. */
    fun aplikace(c: Context): List<Aplikace> {
        val pm = c.packageManager
        return listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER).flatMap {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(it), 0)
        }.filter { it.activityInfo.packageName != c.packageName }
            .distinctBy { it.activityInfo.packageName }
            .map { Aplikace(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .sortedBy { it.jmeno.lowercase() }
    }

    fun listky(c: Context): List<Listek> = Volby(c).listky.ifEmpty { vychozi(aplikace(c)) }

    /** Plex, YouTube a Xbox na HDMI 3, jak si to Fuki vybral v návrhu 4b. */
    fun vychozi(a: List<Aplikace>): List<Listek> = listOfNotNull(
        Listek("app", PLEX, "Plex", "plex"),
        a.firstOrNull { YOUTUBE.containsMatchIn(it.balicek) }?.let { Listek("app", it.balicek, "YouTube", "youtube") },
        Listek("hdmi", "3", "Xbox", "xbox"),
        Listek("vse", "", "Aplikace", "aplikace"),
        Listek("nastaveni", "", "Nastavení", "nastaveni"))

    /** Nový lístek i s obrázkem, když ho pro tohle jméno máme. */
    fun novy(c: Context, druh: String, cil: String, jmeno: String): Listek {
        val j = jmeno.trim().take(24)
        val obrazek = if (druh == "app" && YOUTUBE.containsMatchIn("$cil $jmeno")) "youtube" else VyberListku.LISTKY.firstOrNull { it.first == j }?.let { c.resources.getResourceEntryName(it.second) }.orEmpty()
        return Listek(druh, cil, j, obrazek)
    }

    /** Kam v nastavení vede podržené OK na lístku a kolikátý lístek to byl. Čte to [Obrazovka]. */
    const val KAM = "kam"
    const val KTERY = "ktery"
    /** Označení aplikace, na které v seznamu Aplikace člověk podržel OK. */
    const val BALICEK = "balicek"

    /**
     * Podržené OK na lístku na ploše otevře nastavení právě toho lístku, ale jen kde je co nastavit (Fuki 20. 12.):
     * lístek pro HDMI má vstup, Televize svoje stanice, Plex řady filmů, Aplikace výběr, co v ní bude. Null = nic takového, podržení je obyčejné OK.
     */
    fun poPodrzeni(l: Listek): String? = when {
        l.druh == "hdmi" -> "listek"
        l.druh == "tv" -> "tv"
        l.druh == "vse" -> "aplikace"
        l.druh == "app" && l.cil == PLEX -> "plex"
        else -> null
    }

    /**
     * Z čeho se naposledy odešlo z plochy a dá se do toho vrátit: vstup HDMI, televize nebo aplikace. Tam vede druhé
     * Domů. Drží se jen v paměti, po restartu Kina se nikam nevrací.
     */
    @Volatile internal var posledni: Listek? = null

    /** Vrátí null, když se povedlo, jinak větu pro člověka. [jak] = odkud se má nová obrazovka rozevřít. */
    fun spust(c: Context, l: Listek, jak: Bundle? = null): String? = pust(c, l, jak).also { if (it == null && l.druh in setOf("app", "hdmi", "tv") && l.cil != Kino.PROJECTIVY) posledni = l }

    private fun pust(c: Context, l: Listek, jak: Bundle?): String? = when (l.druh) {
        "app" -> aplikaci(c, l.cil, jak)
        "hdmi" -> hdmi(c, l.cil.toInt(), jak)
        "vse" -> otevri(c, Intent(c, VsechnyAplikace::class.java), jak)
        "doma" -> otevri(c, Intent(c, DomaObrazovka::class.java), jak)
        // Kdo se dívá na televizi, ten si z plochy něco pustil: probuzení projektoru mu ji plochou nepřekryje.
        "tv" -> otevri(c, Intent(c, TvObrazovka::class.java), jak).also { if (it == null) odchod(c) }
        else -> otevri(c, Intent(c, Obrazovka::class.java), jak)
    }

    fun aplikaci(c: Context, balicek: String, jak: Bundle? = null): String? {
        val pm = c.packageManager
        val z = pm.getLeanbackLaunchIntentForPackage(balicek) ?: pm.getLaunchIntentForPackage(balicek)
            ?: return "Aplikace v projektoru není"
        return otevri(c, z, jak).also {
            if (it != null) return@also
            // Jinou plochu si člověk otevřel schválně, takže ho z ní služba [Domu] nevyhodí.
            if (balicek == Kino.PROJECTIVY || balicek == HlavniPlocha.XIAOMI) Domu.nechat = true
            if (balicek != Kino.PROJECTIVY) odchod(c) else HlavniPlocha.venku(c, true)
        }
    }

    /** Nastavení projektoru a podobné obrazovky systému. Počítají se jako něco puštěného z plochy. */
    fun system(c: Context, z: Intent): String? = otevri(c, z).also { if (it == null) odchod(c) }

    /** Odtud se Domů vrací na plochu Kino. Kdo si otevřel Projectivy, toho tam služba [Domu] nechá. */
    private fun odchod(c: Context) { Domu.spusteno = android.os.SystemClock.uptimeMillis(); HlavniPlocha.venku(c, true) }

    /** Film nebo díl rovnou v aplikaci Plex. Když to neumí, otevře se aspoň Plex. */
    fun plex(c: Context, server: String, klic: String): String? {
        val z = Intent(Intent.ACTION_VIEW, Plex.odkaz(server, klic)).setPackage(PLEX)
        return (if (otevri(c, z) == null) { odchod(c); null } else aplikaci(c, PLEX)).also { if (it == null) posledni = Listek("app", PLEX, "Plex", "plex") }
    }

    /** Jeden ze způsobů, jak přepnout na vstup. [klic] se ukládá do [Volby.hdmiCesta]. */
    class Cesta(val klic: String, val jmeno: String, val zamer: Intent)

    /**
     * Vstup HDMI. Jednotný způsob na Androidu 6 není, proto se zkouší postupně: ten, který si Fuki vybral, pak zkratka
     * Projectivy, televizní rozhraní Androidu a přehrávač Xiaomi.
     */
    fun hdmi(c: Context, cislo: Int, jak: Bundle? = null): String? {
        val vybrana = Volby(c).hdmiCesta
        for (z in cestyHdmi(c, cislo).sortedByDescending { it.klic == vybrana }) if (otevri(c, z.zamer, jak) == null) { odchod(c); return null }
        return "Vstup HDMI $cislo se nepovedlo otevřít"
    }

    /**
     * Zkouška z nastavení: jen ta cesta, která je vybraná (u „samo“ ta první). Kdyby tu zaskočila záložní jako
     * v [hdmi], vypadala by nefunkční cesta jako dobrá a Fuki by přišel o Projectivy, na které to celé stojí.
     */
    fun zkusHdmi(c: Context, cislo: Int): String? {
        val vybrana = Volby(c).hdmiCesta
        val z = cestyHdmi(c, cislo).firstOrNull { vybrana.isEmpty() || it.klic == vybrana } ?: return "Tahle cesta na HDMI v projektoru není, vyber jinou"
        val chyba = otevri(c, z.zamer)
        Zaznam.pis(c, "zkouška HDMI $cislo, ${z.jmeno}: ${if (chyba == null) "otevřelo se" else "nejde"}")
        if (chyba != null) return "HDMI $cislo touhle cestou nejde (${z.jmeno}), vyber jinou"
        odchod(c)
        // Panel a štítek podle toho poznají, že na plátně je vstup, a ne aplikace, ze které se přišlo předtím.
        posledni = listky(c).firstOrNull { it.druh == "hdmi" && it.cil == "$cislo" } ?: Listek("hdmi", "$cislo", "HDMI $cislo")
        return null
    }

    /** Co v projektoru opravdu je. Přehrávač Xiaomi je poslední vždycky, i když se nenajde: chybu řekne až otevření. */
    internal fun cestyHdmi(c: Context, cislo: Int): List<Cesta> {
        val v = ArrayList<Cesta>()
        val zkratka = ComponentName(Kino.PROJECTIVY, "com.spocky.projengmenu.ui.guidedActions.activities.input.SourceHDMI${cislo}Activity")
        try {
            // Vypnutou zkratku Android nevrátí, pak se jde dál.
            c.packageManager.getActivityInfo(zkratka, 0)
            v += Cesta("projectivy", "Projectivy", Intent(Intent.ACTION_MAIN).setComponent(zkratka))
        } catch (e: PackageManager.NameNotFoundException) { /* Projectivy tu není nebo ji má vypnutou */ }
        val vstupy = try {
            (c.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager)?.tvInputList.orEmpty()
                .filter { it.isPassthroughInput && it.type == TvInputInfo.TYPE_HDMI }.sortedBy { it.id }
        } catch (e: RuntimeException) { emptyList() }
        // Číslo vstupu bývá v jeho názvu. Pořadí se použije, jen když v názvech není.
        val podleNazvu = vstupy.firstOrNull { Regex("hdmi\\D?$cislo(\\D|$)", RegexOption.IGNORE_CASE).containsMatchIn("${it.loadLabel(c)} ${it.id}") }
        (podleNazvu ?: vstupy.getOrNull(cislo - 1))?.let { Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(it.id)) }
            ?.takeIf { it.resolveActivity(c.packageManager) != null }?.let { v += Cesta("android", "Android", it) }
        // Přehrávač Xiaomi čísluje vstupy 23, 24, 25, některé kusy 25, 26, 27. Bez CLEAR_TOP jen vytáhne starý vstup a nové číslo zahodí.
        for ((klic, jmeno, od) in listOf(Triple("xiaomi", "přehrávač Xiaomi", 22), Triple("xiaomi25", "přehrávač Xiaomi, druhé číslování", 24)))
            v += Cesta(klic, jmeno, Intent("com.xiaomi.mitv.tvplayer.EXTSRC_PLAY").putExtra("input", od + cislo).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        return v
    }

    private fun otevri(c: Context, z: Intent, jak: Bundle? = null): String? = try {
        // Nový výběr platí víc než předchozí Domů. Jinak by rychlé Domů a Xbox skočilo zpátky do Kina.
        Domu.stisk = 0
        z.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (jak == null) c.startActivity(z) else c.startActivity(z, jak)
        null
    } catch (e: ActivityNotFoundException) { "Nejde otevřít" } catch (e: SecurityException) { "Projektor to nedovolil" }
}
