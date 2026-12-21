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
import org.xmlpull.v1.XmlPullParser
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
        // Emulátor se na GitHub vůbec nedostal (DNS stroje, odmítnuté spojení). To není chyba aplikace, zkouška se přeskočí
        // a ve výsledcích je vidět jako přeskočená. Špatný certifikát chyba je a propadne.
        catch (e: java.net.UnknownHostException) { assumeNoException(e) } catch (e: java.net.ConnectException) { assumeNoException(e) }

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

    /**
     * Stránka posledního vydání je na github.com, ne na API. Android 6 se tam musí dostat jen s certifikáty, které
     * aplikace nese, a z přesměrování přečíst číslo verze.
     */
    @Test fun posledniVydaniNasiAplikace() = naSkutecnemGitHubu {
        val sit = Sit(c.resources.openRawResource(R.raw.koreny).use { it.readBytes().toString(Charsets.UTF_8) }, iSystemove = false)
        val kam = sit.kam(Zdroj().posledni(Nase.TITULKY.repo))
        assertTrue("$kam", Nase.cislo(kam) >= 55)
    }

    /** Skutečné TitulkyCZ z GitHubu: Kino je stáhne celé, otisk sedí, Android 6 v souboru pozná správnou aplikaci a instalátor ho přečte. */
    @Test fun pripraviNasiAplikaci() = naSkutecnemGitHubu {
        // Jako by v projektoru byla stará verze.
        Nase.instalace = { "0.20.1-fuki1" }
        try {
            val okno = Nase.priprav(c, Nase.TITULKY)
            val apk = File(okno.data!!.path!!)
            assertEquals("application/vnd.android.package-archive", okno.type)
            assertTrue("${apk.name} ${apk.length()}", apk.name.startsWith("cz.titulky.tv.fuki-") && apk.length() > 50_000_000)
            assertEquals("cz.titulky.tv.fuki", c.packageManager.getPackageArchiveInfo(apk.path, 0)!!.packageName)
            assertEquals("instalátor je jiná aplikace a musí soubor přečíst", "PK", jinaAplikacePrecteZacatek(apk))
            // Aplikace se nainstalovala: další kontrola soubor uklidí.
            Nase.instalace = { "0.20.1-fuki9999" }; Nase.zdroj = { 55 }
            Nase.zjisti(c)
            assertFalse("po instalaci soubor nezůstává", apk.exists())
        } finally { Nase.instalace = null; Nase.zdroj = null; File(c.filesDir, "nase").deleteRecursively() }
    }

    private fun jinaAplikacePrecteZacatek(f: File): String {
        val jina = InstrumentationRegistry.getInstrumentation().context.packageName
        val ven = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("run-as $jina head -c 2 ${f.path}")
        return ParcelFileDescriptor.AutoCloseInputStream(ven).use { it.readBytes().toString(Charsets.ISO_8859_1) }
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

    /** Sadu ikon pozná Projectivy podle ACTION_PICK_ICON, obrázky hledá podle jmen v appfilter.xml a drawable.xml. */
    @Test fun sadaIkonJeUplna() {
        val nalezeno = c.packageManager.queryIntentActivities(Intent("org.adw.launcher.icons.ACTION_PICK_ICON"), 0)
        assertTrue(nalezeno.any { it.activityInfo.packageName == c.packageName })
        for (soubor in listOf(R.xml.appfilter, R.xml.drawable)) {
            val x = c.resources.getXml(soubor)
            val jmena = HashSet<String>()
            while (x.next() != XmlPullParser.END_DOCUMENT) {
                if (x.eventType != XmlPullParser.START_TAG || x.name != "item") continue
                val jmeno = x.getAttributeValue(null, "drawable")
                assertNotEquals(jmeno, 0, c.resources.getIdentifier(jmeno, "drawable", c.packageName))
                jmena += jmeno
            }
            // Projectivy ve svém přehledu nabízí jen to, co je v appfilter.xml. Chyběl tam Xbox.
            assertEquals(VyberListku.LISTKY.map { (_, o) -> c.resources.getResourceEntryName(o) }.toSet(), jmena)
        }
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
        Kino.prijemce = c.packageName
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
            assertTrue(Kino.posledni(c), Kino.zkontroluj(c, Zdroj(g.api)))
            val prvni = sluzba.getWallpapers(Event.TimeElapsed).single()
            assertEquals(WallpaperType.VIDEO, prvni.type)
            assertEquals("Zkouska", prvni.title)
            assertEquals("prvni", File(Uri.parse(prvni.uri).path!!).readText())
            assertEquals("video otevře i jiná aplikace", "prvni", jinaAplikacePrecte(File(Uri.parse(prvni.uri).path!!)))
            assertEquals("záznamy aplikace ne", "", jinaAplikacePrecte(File(slozka, "stav.json")))
            cekejZprav(1)

            assertTrue(Kino.posledni(c), Kino.zkontroluj(c, Zdroj(g.api)))
            cekejZprav(1) // beze změny se nic nehlásí

            g.video = "druhe".toByteArray()
            assertTrue(Kino.posledni(c), Kino.zkontroluj(c, Zdroj(g.api)))
            val druhe = sluzba.getWallpapers(Event.TimeElapsed).single()
            assertNotEquals(prvni.uri, druhe.uri)
            assertTrue("první může ještě dohrávat", File(Uri.parse(prvni.uri).path!!).isFile)
            assertEquals("druhe", File(Uri.parse(druhe.uri).path!!).readText())
            cekejZprav(2)
        }
        // Projectivy zrovna není na obrazovce a nový seznam si nevzala: upozornění se opakuje, dokud si ho nevezme.
        Kino.pripominkaPoMs = 1_000
        NahradniGitHub().use { g -> g.video = "treti".toByteArray(); assertTrue(Kino.posledni(c), Kino.zkontroluj(c, Zdroj(g.api))) }
        val konec = SystemClock.uptimeMillis() + 60_000
        while (zprav.get() < 5 && SystemClock.uptimeMillis() < konec) SystemClock.sleep(200)
        assertTrue("jen ${zprav.get()} upozornění", zprav.get() >= 5)
        assertEquals("treti", File(Uri.parse(sluzba.getWallpapers(Event.TimeElapsed).single().uri).path!!).readText())
        SystemClock.sleep(3_000)
        val naKonci = zprav.get()
        SystemClock.sleep(12_000)
        assertEquals("po převzetí je klid", naKonci, zprav.get())

        // Bez sítě hraje dál poslední video.
        assertFalse(Kino.zkontroluj(c, Zdroj("http://127.0.0.1:1")))
        assertEquals(WallpaperType.VIDEO, sluzba.getWallpapers(Event.TimeElapsed).single().type)
        cekejZprav(naKonci) // po chybě také ne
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
