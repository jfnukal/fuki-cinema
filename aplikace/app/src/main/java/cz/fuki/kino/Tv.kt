package cz.fuki.kino

import android.content.Context
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/**
 * Živé vysílání ČT. Aplikace zná jen označení stanice. Adresu vysílání si vyžádá, až když ji chce pustit:
 * platí jen chvíli, nikam se neukládá a nesmí se objevit na obrazovce ani v záznamech.
 *
 * Postup je převzatý z doplňku iVysílání pro Kodi (waladir/plugin.video.ivysilani.cz) a ze Streamlinku.
 * ČT k němu žádný veřejný návod nevydala, takže může kdykoli přestat platit.
 */
internal object Tv {
    class Stanice(val id: String, val jmeno: String)

    val STANICE = listOf(Stanice("CH_4", "ČT sport"), Stanice("CH_2", "ČT2"))

    /** [chranene] = ČT přenos označila jako chráněný (DRM). [hls] false = obyčejný soubor, jen ve zkouškách. */
    class Vysilani(val adresa: String, val chranene: Boolean, val hls: Boolean = true)

    /** Vysílání teď pustit nejde a ví se proč. */
    class NejdeException(proc: String) : IOException(proc)

    private const val KDE = "https://api.ceskatelevize.cz/video/v1/playlist-live/v1/stream-data/channel/"
    private const val JAK = "?canPlayDrm=false&quality=web&maxQualityCount=5&streamType=hls"

    /** Zkoušky dosazují vlastní zdroj, na internet nesahají. */
    @Volatile internal var zdroj: ((Stanice) -> Vysilani)? = null

    /** Ptá se po síti, nevolat z hlavního vlákna. */
    fun vysilani(c: Context, s: Stanice): Vysilani = zdroj?.let { it(s) } ?: try {
        rozbor(Kino.sit(c).data(KDE + s.id + JAK, nejvys = 200_000).toString(Charsets.UTF_8))
    } catch (e: NenalezenoException) { throw NejdeException("ČT stanici ${s.jmeno} pod tímhle označením nezná") }

    fun rozbor(odpoved: String): Vysilani {
        val adresy = try { JSONObject(odpoved).optJSONObject("streamUrls") } catch (e: JSONException) { null }
            ?: throw NejdeException("ČT odpověděla jinak, než aplikace čeká")
        if (adresy.optBoolean("isBlocked")) throw NejdeException("ČT tenhle přenos na tomhle připojení nepouští")
        val a = adresy.optString("main").takeIf { it.startsWith("https://") } ?: throw NejdeException("ČT odpověděla jinak, než aplikace čeká")
        // ČT chráněný přenos značí přímo v adrese. Podle názvu pořadu se to nehádá.
        return Vysilani(a, a.substringAfter('?', "").split('&').any { it.equals("drmOnly=true", ignoreCase = true) })
    }
}
