package ar.mateo.ruta

import android.app.Activity
import android.os.Bundle

/** Atajo «Dónde estacioné»: abre el mapa caminando hasta el auto, sin empezar un viaje ni abrir Ruta. */
class Auto : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Ruta.irAlAuto(this)) mostrarAviso(this, "Todavía no sé dónde quedó el auto. Se guarda al terminar un viaje.")
        finish()
    }
}
