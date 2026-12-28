package ar.mateo.ruta

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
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
 * Deja Waze al tamaño elegido (75% por defecto) en la pantalla dividida.
 * Hace lo mismo que Mateo con el dedo: arrastra la línea divisoria hasta su lugar.
 * Celu vertical: una app arriba de la otra (línea horizontal). Celu horizontal: una al lado de la otra (línea vertical).
 * Solo actúa cuando Ruta lo pide (al formarse la pantalla dividida con un viaje en curso).
 * No lee lo que se escribe ni guarda nada.
 */
class Divisor : AccessibilityService() {

    companion object {
        /** El servicio conectado ahora (para que Ruta lo apague al terminar el viaje con disableSelf). */
        @Volatile var activo: Divisor? = null
    }

    private val main = Handler(Looper.getMainLooper())
    private var scope: CoroutineScope? = null
    private var ultimoPedido = 0L

    override fun onServiceConnected() {
        // No necesita escuchar nada de lo que pasa en pantalla: así no despierta la app ni gasta batería.
        runCatching { serviceInfo = serviceInfo.apply { eventTypes = 0 } }
        activo = this
        // Mateo la acaba de prender con el botón de Ruta: vuelve solo a Ruta, que abre Waze y lo deja al 75%
        if (Ruta.volverAlPrender && Ruta.manejando.value) {
            Ruta.volverAlPrender = false
            main.postDelayed({ runCatching { Ruta.volver(this) } }, 400)
        }
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main); scope = s
        s.launch {
            Ruta.ajustar.collect { t ->
                if (t > 0 && t != ultimoPedido) {
                    ultimoPedido = t
                    val ahora = SystemClock.elapsedRealtime()
                    if (ahora - t > 120_000) return@collect // pedido viejo (de antes de que el servicio se conectara)
                    if (ahora - ultimaVez < 20_000) return@collect // ya se acomodó hace poco: no insistir
                    main.removeCallbacksAndMessages(null)
                    limite = ahora + 180_000; hastaDividir = 0L; previa = -1
                    main.postDelayed({ empezar() }, 1_200) // espera a que termine la animación de la pantalla dividida
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onUnbind(intent: android.content.Intent?): Boolean { if (activo === this) activo = null; return super.onUnbind(intent) }
    override fun onDestroy() { if (activo === this) activo = null; scope?.cancel(); scope = null; main.removeCallbacksAndMessages(null); super.onDestroy() }

    private var ultimaVez = 0L
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /**
     * [lado] = true cuando el celu está horizontal y las apps quedan una al lado de la otra:
     * ahí «arriba/abajo» son izquierda/derecha, [alto] es el ancho útil y [linea] una x.
     */
    private class Medida(val linea: Int, val rutaAbajo: Boolean, val arriba: Int, val abajo: Int, val lado: Boolean = false) {
        val alto get() = abajo - arriba
    }

    /** Dónde está la línea, de qué lado está Ruta y el alto útil de las dos apps. Null si no hay pantalla dividida. */
    private fun medir(): Medida? {
        val ws = runCatching { windows }.getOrNull().orEmpty()
        val apps = ws.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        val ruta = apps.firstOrNull { w -> runCatching { w.root?.packageName?.toString() == packageName }.getOrDefault(false) } ?: return null
        val otra = apps.firstOrNull { it != ruta } ?: return null
        val r = Rect(); ruta.getBoundsInScreen(r)
        val o = Rect(); otra.getBoundsInScreen(o)
        if (r.height() <= 0 || o.height() <= 0) return null
        val rutaAbajo = r.top > o.top
        val divisor = ws.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER }
        // si alguna ocupa casi todo el alto, no es pantalla dividida vertical
        val arriba = minOf(r.top, o.top); val abajo = maxOf(r.bottom, o.bottom)
        if (r.height() > (abajo - arriba) * 0.9 || o.height() > (abajo - arriba) * 0.9) return medirAlCostado(r, o, divisor)
        val linea = if (divisor != null) Rect().also { divisor.getBoundsInScreen(it) }.centerY()
            else if (rutaAbajo) (o.bottom + r.top) / 2 else (r.bottom + o.top) / 2
        return Medida(linea, rutaAbajo, arriba, abajo)
    }

    /** Celu horizontal: las dos apps una al lado de la otra. Null si tampoco es así. */
    private fun medirAlCostado(r: Rect, o: Rect, divisor: AccessibilityWindowInfo?): Medida? {
        if (r.width() <= 0 || o.width() <= 0) return null
        val rutaDerecha = r.left > o.left
        val izq = minOf(r.left, o.left); val der = maxOf(r.right, o.right)
        if (r.width() > (der - izq) * 0.9 || o.width() > (der - izq) * 0.9) return null
        val linea = if (divisor != null) Rect().also { divisor.getBoundsInScreen(it) }.centerX()
            else if (rutaDerecha) (o.right + r.left) / 2 else (r.right + o.left) / 2
        return Medida(linea, rutaDerecha, izq, der, lado = true)
    }

    private fun objetivo(m: Medida): Int {
        val p = Ruta.porcentaje(this).coerceIn(55, 85)
        // El mapa ocupa p% del alto útil, esté arriba o abajo
        return if (m.rutaAbajo) m.arriba + m.alto * p / 100 else m.arriba + m.alto * (100 - p) / 100
    }

    /** Hasta cuándo se espera en total (celu bloqueado incluido) y hasta cuándo, ya desbloqueado, a que se arme la pantalla dividida. */
    private var limite = 0L
    private var hastaDividir = 0L
    /** Dónde estaba la línea en la medida anterior (-1 = no se midió), para esperar a que quede quieta. */
    private var previa = -1

    private fun bloqueado(): Boolean {
        val km = getSystemService(KeyguardManager::class.java)
        val pm = getSystemService(PowerManager::class.java)
        return km?.isKeyguardLocked == true || pm?.isInteractive == false
    }

    /**
     * Espera con paciencia a que todo esté listo (en el auto el celu suele estar bloqueado y Waze tarda en abrir)
     * y recién ahí acomoda la línea. Solo corre después de que Ruta lo pide y como mucho 3 minutos.
     * Como mucho dos intentos de arrastre y nunca pelea con Mateo:
     * si después del primer arrastre la línea se movió (aunque no quede exacta), se deja así.
     * Solo reintenta si el gesto no movió nada.
     */
    private fun empezar() {
        if (!Ruta.manejando.value || !Ruta.auto75(this) || Ruta.acomodado) return
        val ahora = SystemClock.elapsedRealtime()
        if (ahora > limite) return
        // Celu bloqueado o con la pantalla apagada: no se puede tocar la línea; se espera a que lo desbloquee
        if (bloqueado()) { hastaDividir = 0L; previa = -1; main.postDelayed({ empezar() }, 1_000); return }
        if (hastaDividir == 0L) hastaDividir = ahora + 20_000
        val m = medir() ?: run { previa = -1; if (ahora < hastaDividir) main.postDelayed({ empezar() }, 700); return }
        // La línea tiene que estar quieta (terminó la animación y Waze terminó de abrir) antes de moverla
        if (previa < 0 || abs(m.linea - previa) > m.alto * 0.01) { previa = m.linea; main.postDelayed({ empezar() }, 500); return }
        previa = -1
        ultimaVez = ahora
        Ruta.acomodado = true
        intentar(m, 0)
    }

    private fun intentar(m: Medida, intento: Int) {
        val destino = objetivo(m)
        if (abs(m.linea - destino) < m.alto * 0.04) return // ya está bien
        arrastrar(m.linea, destino, m.lado, quieto = if (intento == 0) 120L else 450L) {
            main.postDelayed({
                val d = medir() ?: return@postDelayed
                val seMovio = abs(d.linea - m.linea) > m.alto * 0.02
                if (!seMovio && intento == 0) intentar(d, 1) // el gesto no agarró: un solo reintento
            }, 1_000)
        }
    }

    /**
     * Apoya el dedo sobre la línea un instante y la lleva suave hasta su lugar.
     * Celu vertical: se mueve en y por el medio de la pantalla. Celu horizontal ([lado]): se mueve en x.
     */
    private fun arrastrar(y0: Int, y1: Int, lado: Boolean, quieto: Long, listo: () -> Unit) {
        val px = pantalla()
        val a: GestureDescription.StrokeDescription
        val b: GestureDescription.StrokeDescription
        if (lado) {
            val y = px.height() / 2f
            a = GestureDescription.StrokeDescription(Path().apply { moveTo(y0.toFloat(), y); lineTo(y0 + 1f, y) }, 0, quieto, true)
            b = a.continueStroke(Path().apply { moveTo(y0 + 1f, y); lineTo(y1.toFloat(), y) }, 0, 750, false)
        } else {
            val x = px.width() / 2f
            a = GestureDescription.StrokeDescription(Path().apply { moveTo(x, y0.toFloat()); lineTo(x, y0 + 1f) }, 0, quieto, true)
            b = a.continueStroke(Path().apply { moveTo(x, y0 + 1f); lineTo(x, y1.toFloat()) }, 0, 750, false)
        }
        dispatchGesture(GestureDescription.Builder().addStroke(a).build(), object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) {
                dispatchGesture(GestureDescription.Builder().addStroke(b).build(), fin(listo), main)
            }
            override fun onCancelled(d: GestureDescription?) = listo()
        }, main)
    }

    private fun pantalla(): Rect {
        val wm = getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= 30) Rect(wm.currentWindowMetrics.bounds)
        else DisplayMetrics().also { @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(it) }.let { Rect(0, 0, it.widthPixels, it.heightPixels) }
    }

    private fun fin(listo: () -> Unit) = object : AccessibilityService.GestureResultCallback() {
        override fun onCompleted(d: GestureDescription?) = listo()
        override fun onCancelled(d: GestureDescription?) = listo()
    }
}
