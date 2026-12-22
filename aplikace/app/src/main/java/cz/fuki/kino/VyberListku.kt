package cz.fuki.kino

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Ruční výběr lístku pro kartu v launcheru. Projectivy podle něj zároveň pozná, že aplikace je sada ikon.
 * Nové lístky stačí přidat sem, do drawable.xml a do appfilter.xml.
 */
class VyberListku : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val d = resources.displayMetrics.widthPixels
        val mrizka = GridLayout(this).apply { columnCount = 5 }
        for ((jmeno, obrazek) in LISTKY) mrizka.addView(ImageView(this).apply {
            contentDescription = jmeno
            setImageResource(obrazek)
            isFocusable = true
            isClickable = true
            setPadding(d / 110, d / 110, d / 110, d / 110)
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                    cornerRadius = d / 60f
                    setStroke(d / 400, Color.rgb(255, 176, 87))
                })
            }
            setOnClickListener { vrat(obrazek) }
        }, GridLayout.LayoutParams().apply { width = d / 6; height = d / 6 * 9 / 16; setMargins(d / 160, d / 200, d / 160, d / 200) })
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.nahradni)
            addView(TextView(context).apply { text = "Vyber lístek"; textSize = 32f; setTextColor(Color.WHITE); setPadding(0, 0, 0, d / 70) },
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            addView(mrizka, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        })
        mrizka.getChildAt(0).requestFocusFromTouch()
    }

    /** Launchery si berou obrázek různě, proto všechny tři zavedené způsoby. */
    private fun vrat(obrazek: Int) {
        val cely = BitmapFactory.decodeResource(resources, obrazek)
        // Přes hranici aplikace projde nejvýš asi 1 MB.
        val maly = Bitmap.createScaledBitmap(cely, 480, 270, true)
        setResult(RESULT_OK, Intent()
            .putExtra("icon", maly)
            .putExtra(Intent.EXTRA_SHORTCUT_ICON_RESOURCE, Intent.ShortcutIconResource.fromContext(this, obrazek))
            .setData(Uri.parse("android.resource://$packageName/$obrazek")))
        finish()
    }

    companion object {
        internal val LISTKY = listOf(
            "Plex" to R.drawable.plex,
            "YouTube" to R.drawable.youtube,
            "Xbox" to R.drawable.xbox,
            "Filmy" to R.drawable.filmy,
            "Seriály" to R.drawable.serialy,
            "Hudba" to R.drawable.hudba,
            "Televize" to R.drawable.televize,
            "Doma" to R.drawable.doma,
            "HDMI 1" to R.drawable.hdmi1,
            "HDMI 2" to R.drawable.hdmi2,
            "HDMI 3" to R.drawable.hdmi3,
            "Fotky" to R.drawable.fotky,
            "Prohlížeč" to R.drawable.prohlizec,
            "Soubory" to R.drawable.soubory,
            "Aplikace" to R.drawable.aplikace,
            "Kino" to R.drawable.kino,
            "Nastavení" to R.drawable.nastaveni,
        )
    }
}
