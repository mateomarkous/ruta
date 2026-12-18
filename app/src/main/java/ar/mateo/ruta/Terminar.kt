package ar.mateo.ruta

import android.app.Activity
import android.app.ActivityManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper

/**
 * «Terminar viaje» sin abrir nada: la usa el atajo de Ruta (Modos y rutinas de Samsung → al desconectar el Bluetooth del auto).
 * Hace lo mismo que el botón Terminar: borra los mensajes, saca la barra flotante, cierra Ruta del todo
 * (también la saca de Recientes) y a los 3 s el lector de notificaciones se desconecta solo.
 */
class Terminar : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ruta.terminar(this)
        // Cierra todas las ventanas de Ruta, incluida la de Recientes
        runCatching { getSystemService(ActivityManager::class.java).appTasks.forEach { it.finishAndRemoveTask() } }
        finishAndRemoveTask()
        // Cuando el lector ya se desconectó, termina el proceso para que no quede nada de Ruta en memoria
        Handler(Looper.getMainLooper()).postDelayed({
            if (!Ruta.manejando.value && !Ruta.tieneAccesibilidad(applicationContext)) android.os.Process.killProcess(android.os.Process.myPid())
        }, 4_000)
    }
}
