package cz.fuki.kino

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.util.concurrent.Executors

/** Načítání obrázků na pozadí. Paměť projektoru je malá, proto jen přesná velikost a pevný strop. */
class Obrazky(private val nacti: (String, Int, Int) -> ByteArray) {
    private val vlakna = Executors.newFixedThreadPool(2)
    private val hlavni = Handler(Looper.getMainLooper())
    private val pamet = object : LruCache<String, Bitmap>(24 * 1024 * 1024) { override fun sizeOf(k: String, v: Bitmap) = v.byteCount }

    /** [hotovo] dostane obrázek, jen když ho [v] pořád chce. */
    fun dej(v: ImageView, cesta: String, sirka: Int, vyska: Int, hotovo: (Bitmap) -> Unit = v::setImageBitmap) {
        val klic = "$sirka:$cesta"
        v.tag = klic
        if (cesta.isEmpty()) return
        pamet.get(klic)?.let { hotovo(it); return }
        if (vlakna.isShutdown) return
        vlakna.execute {
            if (v.tag != klic) return@execute
            val b = try {
                val d = nacti(cesta, sirka, vyska)
                BitmapFactory.decodeByteArray(d, 0, d.size, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 })
            } catch (e: Exception) { null } ?: return@execute
            hlavni.post { pamet.put(klic, b); if (v.tag == klic) hotovo(b) }
        }
    }

    fun konec() { vlakna.shutdownNow(); pamet.evictAll() }
}
