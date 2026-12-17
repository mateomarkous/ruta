package ar.mateo.ruta

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Deja Waze al tamaño elegido (75% por defecto) en la pantalla dividida vertical.
 * Hace lo mismo que Mateo con el dedo: arrastra la línea divisoria (horizontal) hasta su lugar.
 * Solo actúa cuando Ruta lo pide (al formarse la pantalla dividida con un viaje en curso).
 * No lee lo que se escribe ni guarda nada.
 */
class Divisor : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())
    private var scope: CoroutineScope? = null
    private var ultimoPedido = 0L

    override fun onServiceConnected() {
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main); scope = s
        s.launch {
            Ruta.ajustar.collect { t ->
                if (t > 0 && t != ultimoPedido) {
                    ultimoPedido = t
                    main.removeCallbacksAndMessages(null)
                    main.postDelayed({ intentar(0) }, 900) // espera a que termine la animación de la pantalla dividida
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() { scope?.cancel(); scope = null; main.removeCallbacksAndMessages(null); super.onDestroy() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun pantalla(): Rect {
        val wm = getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= 30) Rect(wm.currentWindowMetrics.bounds)
        else DisplayMetrics().also { @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(it) }.let { Rect(0, 0, it.widthPixels, it.heightPixels) }
    }

    /** Dónde está hoy la línea (en píxeles desde arriba) y si Ruta está abajo. Null si no hay pantalla dividida. */
    private fun medir(): Pair<Int, Boolean>? {
        val ws = runCatching { windows }.getOrNull().orEmpty()
        val alto = pantalla().height()
        val r = Rect()
        val ruta = ws.firstOrNull { w ->
            w.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                runCatching { w.root?.packageName?.toString() == packageName }.getOrDefault(false)
        } ?: return null
        ruta.getBoundsInScreen(r)
        val abajo = r.top > alto * 0.15
        val arriba = r.bottom < alto * 0.85
        if (!abajo && !arriba) return null // Ruta ocupa toda la pantalla: no hay pantalla dividida
        val linea = ws.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER }
        if (linea != null) { val d = Rect(); linea.getBoundsInScreen(d); return d.centerY() to abajo }
        return (if (abajo) r.top - dp(6) else r.bottom + dp(6)) to abajo
    }

    private fun objetivo(rutaAbajo: Boolean): Int {
        val alto = pantalla().height()
        val p = Ruta.porcentaje(this).coerceIn(55, 85)
        // Ruta abajo: Waze arriba ocupa p%. Ruta arriba: Waze abajo ocupa p%.
        return if (rutaAbajo) alto * p / 100 else alto * (100 - p) / 100
    }

    private fun intentar(n: Int) {
        if (!Ruta.manejando.value || !Ruta.auto75(this)) return
        val m = medir()
        if (m == null) { if (n < 4) main.postDelayed({ intentar(n + 1) }, 700); return } // la pantalla dividida todavía se está armando
        val (y0, abajo) = m
        val y1 = objetivo(abajo)
        if (abs(y0 - y1) < pantalla().height() * 0.025) return // ya está en su lugar
        arrastrar(y0, y1, mantener = n >= 2) { main.postDelayed({ if (n < 4) intentar(n + 1) }, 900) }
    }

    /** Arrastra la línea de y0 a y1 por el medio de la pantalla. Con «mantener», primero la deja apretada un instante. */
    private fun arrastrar(y0: Int, y1: Int, mantener: Boolean, listo: () -> Unit) {
        val x = pantalla().width() / 2f
        val g = if (mantener && Build.VERSION.SDK_INT >= 26) {
            val quieto = GestureDescription.StrokeDescription(Path().apply { moveTo(x, y0.toFloat()); lineTo(x, y0 + 1f) }, 0, 300, true)
            val mover = quieto.continueStroke(Path().apply { moveTo(x, y0 + 1f); lineTo(x, y1.toFloat()) }, 0, 600, false)
            listOf(quieto, mover)
        } else listOf(GestureDescription.StrokeDescription(Path().apply { moveTo(x, y0.toFloat()); lineTo(x, y1.toFloat()) }, 0, 650))
        // Los trazos encadenados van uno después del otro
        if (g.size == 1) {
            dispatchGesture(GestureDescription.Builder().addStroke(g[0]).build(), fin(listo), main)
        } else {
            dispatchGesture(GestureDescription.Builder().addStroke(g[0]).build(), object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(d: GestureDescription?) {
                    dispatchGesture(GestureDescription.Builder().addStroke(g[1]).build(), fin(listo), main)
                }
                override fun onCancelled(d: GestureDescription?) = listo()
            }, main)
        }
    }

    private fun fin(listo: () -> Unit) = object : AccessibilityService.GestureResultCallback() {
        override fun onCompleted(d: GestureDescription?) = listo()
        override fun onCancelled(d: GestureDescription?) = listo()
    }
}
