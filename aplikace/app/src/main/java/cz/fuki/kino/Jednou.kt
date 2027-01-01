package cz.fuki.kino

import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Práce na vlastním vlákně, která běží naráz jen jednou. Co se objedná během ní, se po ní udělá jednou znovu, ať se
 * opakované žádosti neřadí za sebe a poslední výsledek je vždycky z doby po poslední žádosti.
 */
internal class Jednou(private val prace: () -> Unit) {
    private val vlakno = Executors.newSingleThreadExecutor()
    private val zadosti = AtomicInteger()

    fun spust() {
        if (zadosti.getAndIncrement() > 0) return
        try { vlakno.execute(::bez) } catch (e: RejectedExecutionException) { /* plocha končí */ }
    }

    private fun bez() {
        do {
            val n = zadosti.get()
            try { prace() } catch (e: Exception) { android.util.Log.w("FukiKino", e.javaClass.simpleName) }
        } while (!vlakno.isShutdown && !zadosti.compareAndSet(n, 0))
    }

    fun konec() { vlakno.shutdownNow() }
}
