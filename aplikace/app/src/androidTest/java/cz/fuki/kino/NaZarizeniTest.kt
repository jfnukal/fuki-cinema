package cz.fuki.kino

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.net.Uri
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeNoException
import org.junit.Test
import org.junit.runner.RunWith
import tv.projectivy.plugin.wallpaperprovider.api.Event
import tv.projectivy.plugin.wallpaperprovider.api.IWallpaperProviderService
import tv.projectivy.plugin.wallpaperprovider.api.WallpaperProviderContract
import tv.projectivy.plugin.wallpaperprovider.api.WallpaperType
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Zkoušky na Androidu 6, stejném jako v projektoru. */
@RunWith(AndroidJUnit4::class)
class NaZarizeniTest {
    private val c: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun pripoj(): IWallpaperProviderService {
        val hotovo = CountDownLatch(1)
        var sluzba: IWallpaperProviderService? = null
        val spojeni = object : ServiceConnection {
            override fun onServiceConnected(n: ComponentName, b: IBinder) { sluzba = IWallpaperProviderService.Stub.asInterface(b); hotovo.countDown() }
            override fun onServiceDisconnected(n: ComponentName) = Unit
        }
        // Stejně, jak doplněk hledá Projectivy: podle akce z manifestu.
        val zamer = Intent("tv.projectivy.plugin.WALLPAPER_PROVIDER").setPackage(c.packageName)
        assertTrue(c.bindService(zamer, spojeni, Context.BIND_AUTO_CREATE))
        assertTrue(hotovo.await(10, TimeUnit.SECONDS))
        return sluzba!!
    }

    /** Servery GitHubu mají společnou adresu, limit dotazů tam občas vyčerpá někdo cizí. Pak se zkouška přeskočí. */
    private fun naSkutecnemGitHubu(co: () -> Unit) = try { co() } catch (e: LimitException) { assumeNoException(e) }

    /** Skutečný GitHub: zabezpečené spojení i stažení souboru z vydání přes přesměrování. Jen s vlastními certifikáty. */
    @Test fun stahneZeSkutecnehoGitHubu() = naSkutecnemGitHubu {
        val sit = Sit(c.resources.openRawResource(R.raw.koreny).use { it.readBytes().toString(Charsets.UTF_8) }, iSystemove = false)
        val vydani = JSONObject(sit.text("https://api.github.com/repos/cli/cli/releases/latest")).getJSONArray("assets")
        val s = (0 until vydani.length()).map { vydani.getJSONObject(it) }.filter { Vyber.otisk(it) != null }.minByOrNull { it.getLong("size") }!!
        val cil = File(c.cacheDir, "zkouska.bin").apply { delete() }
        sit.stahni(s.getString("browser_download_url"), cil, s.getLong("size"), Vyber.otisk(s)!!)
        assertEquals(s.getLong("size"), cil.length())
    }

    /** Přečte soubor pod jiným uživatelem Androidu, jako to dělá Projectivy. Zkušební balíček je samostatná aplikace. */
    private fun jinaAplikacePrecte(f: File): String {
        val jina = InstrumentationRegistry.getInstrumentation().context.packageName
        assertNotEquals(c.applicationInfo.uid, InstrumentationRegistry.getInstrumentation().context.applicationInfo.uid)
        val ven = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("run-as $jina cat ${f.path}")
        return ParcelFileDescriptor.AutoCloseInputStream(ven).use { it.readBytes().toString(Charsets.ISO_8859_1) }
    }

    /** Skutečná nová verze aplikace z GitHubu: stáhne se, projde kontrolou a instalátor ji přečte. */
    @Test fun pripraviNovouVerziAplikace() = naSkutecnemGitHubu {
        val nova = Aktualizace.najdi(Kino.sit(c).vydani(Zdroj(), Zdroj.APLIKACE), 0)!!
        val apk = File(Aktualizace.priprav(c, nova).data!!.path!!)
        assertEquals(nova.velikost, jinaAplikacePrecte(apk).length.toLong())
    }

    @Test fun novaVerzeZahodiStaryVysledek() {
        val planovac = c.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        val pamet = c.getSharedPreferences("kino", Context.MODE_PRIVATE)
        pamet.edit().putInt("verze", BuildConfig.VERSION_CODE - 1).putLong("kdy", System.currentTimeMillis()).putString("zprava", "stará chyba").commit()
        assertTrue(Kino.posledni(c).contains("stará chyba"))
        Kino.poAktualizaci(c, planovac)
        assertEquals("Ještě neproběhla", Kino.posledni(c))
        assertTrue(planovac.allPendingJobs.isEmpty())
        pamet.edit().putLong("kdy", System.currentTimeMillis()).putString("zprava", "nový výsledek").commit()
        Kino.poAktualizaci(c, planovac)
        assertTrue("jen jednou", Kino.posledni(c).contains("nový výsledek"))
    }

    /** Celá cesta: Projectivy dostane náhradní pozadí, pak první video, pak po výměně druhé. */
    @Test fun vymenaVideaDojdeAzKProjectivy() {
        // Kontroly na pozadí by sem míchaly skutečný GitHub. Místa v plánovači obsadí úlohy na zítra.
        val planovac = c.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        Kino.poAktualizaci(c, planovac)
        planovac.cancelAll()
        for (id in listOf(Kino.PRAVIDELNE, Kino.HNED)) planovac.schedule(
            JobInfo.Builder(id, ComponentName(c, Kontrola::class.java)).setMinimumLatency(TimeUnit.DAYS.toMillis(1)).build())
        val slozka = Kino.slozka(c)
        slozka.deleteRecursively()
        val sluzba = pripoj()
        assertEquals(WallpaperType.DRAWABLE, sluzba.getWallpapers(Event.TimeElapsed).single().type)

        // Zprávy chytá zkouška místo Projectivy. Sama žádnou neposílá.
        val zprav = AtomicInteger()
        fun cekejZprav(kolik: Int) {
            val konec = SystemClock.uptimeMillis() + 10_000
            while (zprav.get() < kolik && SystemClock.uptimeMillis() < konec) SystemClock.sleep(50)
            SystemClock.sleep(1_500) // případná zpráva navíc
            assertEquals(kolik, zprav.get())
        }
        c.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(x: Context, i: Intent) {
                if (i.getStringExtra(WallpaperProviderContract.EXTRA_PROVIDER_ID) == c.getString(R.string.uuid)) zprav.incrementAndGet()
            }
        }, IntentFilter(WallpaperProviderContract.ACTION_WALLPAPER_PROVIDER_UPDATED))

        NahradniGitHub().use { g ->
            g.video = "prvni".toByteArray()
            assertTrue(Kino.posledni(c), Kino.zkontroluj(c, Zdroj(g.api), c.packageName))
            val prvni = sluzba.getWallpapers(Event.TimeElapsed).single()
            assertEquals(WallpaperType.VIDEO, prvni.type)
            assertEquals("Zkouska", prvni.title)
            assertEquals("prvni", File(Uri.parse(prvni.uri).path!!).readText())
            assertEquals("video otevře i jiná aplikace", "prvni", jinaAplikacePrecte(File(Uri.parse(prvni.uri).path!!)))
            assertEquals("záznamy aplikace ne", "", jinaAplikacePrecte(File(slozka, "stav.json")))
            cekejZprav(1)

            assertTrue(Kino.posledni(c), Kino.zkontroluj(c, Zdroj(g.api), c.packageName))
            cekejZprav(1) // beze změny se nic nehlásí

            g.video = "druhe".toByteArray()
            assertTrue(Kino.posledni(c), Kino.zkontroluj(c, Zdroj(g.api), c.packageName))
            val druhe = sluzba.getWallpapers(Event.TimeElapsed).single()
            assertNotEquals(prvni.uri, druhe.uri)
            assertTrue("první může ještě dohrávat", File(Uri.parse(prvni.uri).path!!).isFile)
            assertEquals("druhe", File(Uri.parse(druhe.uri).path!!).readText())
            cekejZprav(2)
        }
        // Bez sítě hraje dál poslední video.
        assertFalse(Kino.zkontroluj(c, Zdroj("http://127.0.0.1:1"), c.packageName))
        assertEquals(WallpaperType.VIDEO, sluzba.getWallpapers(Event.TimeElapsed).single().type)
        cekejZprav(2) // po chybě také ne
    }

    private class NahradniGitHub : AutoCloseable {
        private val s = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val api = "http://127.0.0.1:${s.localPort}"
        @Volatile var video = ByteArray(0)

        init {
            Thread {
                try { while (true) s.accept().use { k ->
                    val cteni = k.getInputStream().bufferedReader()
                    val cesta = cteni.readLine().split(' ')[1]
                    while (cteni.readLine().isNotEmpty()) Unit
                    val sha = MessageDigest.getInstance("SHA-256").digest(video).joinToString("") { "%02x".format(it) }
                    val b = when {
                        cesta.endsWith("/tags/videa") -> JSONObject().put("id", 7).put("assets", JSONArray().put(JSONObject().put("id", 1)
                            .put("name", "Zkouska.mp4").put("state", "uploaded").put("size", video.size).put("digest", "sha256:$sha")
                            .put("browser_download_url", "$api/v"))).toString().toByteArray()
                        cesta.endsWith("/nastaveni.json") -> "{\"jen\":null}".toByteArray()
                        else -> video
                    }
                    k.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush()
                    }
                } } catch (e: java.io.IOException) { /* konec zkoušky */ }
            }.apply { isDaemon = true }.start()
        }

        override fun close() = s.close()
    }
}
