package cz.fuki.kino

import android.app.Service
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import tv.projectivy.plugin.wallpaperprovider.api.Event
import tv.projectivy.plugin.wallpaperprovider.api.IWallpaperProviderService
import tv.projectivy.plugin.wallpaperprovider.api.Wallpaper
import tv.projectivy.plugin.wallpaperprovider.api.WallpaperType

/** Tuhle službu volá Projectivy. Vrací jen to, co už je stažené, nikdy nečeká na internet. */
class Tapety : Service() {
    override fun onBind(intent: Intent): IBinder = spojeni

    /** Které video karty je právě na plátně. Null = běžné střídání. */
    @Volatile private var scena: Uri? = null
    /** Soubor, který dostala Projectivy při poslední změně karty. */
    @Volatile private var predana: String? = null

    private val spojeni = object : IWallpaperProviderService.Stub() {
        override fun getWallpapers(event: Event?): List<Wallpaper> {
            if (event is Event.CardFocused) return karta(event)
            // Prázdný seznam = nech na plátně, co tam je.
            if (event != null && event !is Event.TimeElapsed) return emptyList()
            Kino.naplanuj(applicationContext)
            val videa = Kino.bezKaret(applicationContext, Kino.predej(applicationContext, predana))
            if (videa.isEmpty()) return listOf(Wallpaper(nahradni(), WallpaperType.DRAWABLE))
            return videa.map(::video)
        }

        /** Volá se při každém přejetí na jinou kartu, proto jen to, co je v paměti, a změna jen když je potřeba. */
        private fun karta(e: Event.CardFocused): List<Wallpaper> {
            if (!Volby(applicationContext).podleKarty) return emptyList()
            val v = Kino.scena(applicationContext, e.packageName, e.title)
            if (v == scena) return emptyList()
            val dal = v ?: Kino.pozadi(applicationContext).randomOrNull() ?: return emptyList()
            // Co se nepovede zapsat, to se nepředá: úklid by soubor mohl smazat. Zkusí se to při další kartě.
            val predane = Kino.predejKarte(applicationContext, dal) ?: return emptyList()
            scena = v
            predana = predane.lastPathSegment
            return listOf(video(predane))
        }

        // Aplikace nemá nic, co by se zálohovalo s nastavením Projectivy.
        override fun getPreferences(): String = "{}"
        override fun setPreferences(params: String?) = Unit
    }

    private fun video(u: Uri) = Wallpaper(u.toString(), WallpaperType.VIDEO, title = u.lastPathSegment?.let(Video::popis))

    private fun nahradni() = Uri.Builder().scheme(ContentResolver.SCHEME_ANDROID_RESOURCE).authority(packageName)
        .appendPath("drawable").appendPath(resources.getResourceEntryName(R.drawable.nahradni)).build().toString()
}
