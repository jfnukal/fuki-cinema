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

    private val spojeni = object : IWallpaperProviderService.Stub() {
        override fun getWallpapers(event: Event?): List<Wallpaper> {
            if (event != null && event !is Event.TimeElapsed) return emptyList()
            Kino.naplanuj(applicationContext)
            val videa = Kino.videa(applicationContext)
            if (videa.isEmpty()) return listOf(Wallpaper(nahradni(), WallpaperType.DRAWABLE))
            return videa.map { Wallpaper(it.toString(), WallpaperType.VIDEO, title = it.lastPathSegment?.substringBefore('.')) }
        }

        // Aplikace nemá nic, co by se zálohovalo s nastavením Projectivy.
        override fun getPreferences(): String = "{}"
        override fun setPreferences(params: String?) = Unit
    }

    private fun nahradni() = Uri.Builder().scheme(ContentResolver.SCHEME_ANDROID_RESOURCE).authority(packageName)
        .appendPath("drawable").appendPath(resources.getResourceEntryName(R.drawable.nahradni)).build().toString()
}
