package ar.mateo.ruta

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.net.Uri
import android.provider.Settings
import android.telecom.TelecomManager
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow

data class Tema(val titulo: String, val artista: String, val tapa: Bitmap?, val sonando: Boolean, val app: String)
data class Llamada(val nombre: String, val entrante: Boolean)
data class Favorito(val nombre: String, val numero: String)
/** Mensaje de WhatsApp tomado de su notificación (no se guarda: solo vive mientras Ruta está abierta). */
data class Mensaje(
    val clave: String, val app: String, val quien: String, val texto: String, val hora: Long,
    val responder: android.app.Notification.Action?, val leido: android.app.Notification.Action?
)

/** Estado compartido entre la pantalla, la barra flotante y el lector de notificaciones. */
object Ruta {
    val tema = MutableStateFlow<Tema?>(null)
    val llamada = MutableStateFlow<Llamada?>(null)
    /** Viaje en curso: la barra flotante solo aparece mientras es true. */
    val manejando = MutableStateFlow(false)
    /** La pantalla de Ruta está a la vista (entonces no hace falta la barra flotante). */
    val enApp = MutableStateFlow(false)
    @Volatile var control: MediaController? = null
    val mensajes = MutableStateFlow<List<Mensaje>>(emptyList())
    /** Último mensaje que entró (para el aviso de arriba). */
    val nuevo = MutableStateFlow<Mensaje?>(null)
    /** Pedido de abrir la ventana de mensajes (desde el aviso sobre Waze). */
    val abrirMensajes = MutableStateFlow(false)

    const val WAZE = "com.waze"
    const val MAPS = "com.google.android.apps.maps"

    private fun prefs(c: Context) = c.getSharedPreferences("ruta", Context.MODE_PRIVATE)

    // ---------- Ajustes ----------
    fun mapa(c: Context) = prefs(c).getString("mapa", WAZE)!!
    fun setMapa(c: Context, p: String) = prefs(c).edit().putString("mapa", p).apply()
    fun dividida(c: Context) = prefs(c).getBoolean("dividida", false)
    fun setDividida(c: Context, v: Boolean) = prefs(c).edit().putBoolean("dividida", v).apply()
    fun btAuto(c: Context) = prefs(c).getString("bt", "") ?: ""
    fun btNombre(c: Context) = prefs(c).getString("btn", "") ?: ""
    fun setBt(c: Context, mac: String, nombre: String) = prefs(c).edit().putString("bt", mac).putString("btn", nombre).apply()
    fun claro(c: Context) = prefs(c).getBoolean("claro", false)
    fun setClaro(c: Context, v: Boolean) = prefs(c).edit().putBoolean("claro", v).apply()
    fun ultimaMusica(c: Context) = prefs(c).getString("musica", "") ?: ""
    fun setUltimaMusica(c: Context, p: String) = prefs(c).edit().putString("musica", p).apply()
    fun barraY(c: Context) = prefs(c).getInt("barraY", -1)
    fun setBarraY(c: Context, y: Int) = prefs(c).edit().putInt("barraY", y).apply()

    fun favoritos(c: Context): List<Favorito> =
        (prefs(c).getString("favs", "") ?: "").split("\n").filter { it.contains("|") }
            .map { val (n, t) = it.split("|", limit = 2); Favorito(n, t) }
    fun setFavoritos(c: Context, l: List<Favorito>) =
        prefs(c).edit().putString("favs", l.joinToString("\n") { "${it.nombre.replace("|", " ")}|${it.numero}" }).apply()

    // ---------- Permisos ----------
    fun tieneNotif(c: Context) = NotificationManagerCompat.getEnabledListenerPackages(c).contains(c.packageName)
    fun tieneSuperponer(c: Context) = Settings.canDrawOverlays(c)
    fun tienePerm(c: Context, p: String) = c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    fun tieneLlamadas(c: Context) = tienePerm(c, Manifest.permission.CALL_PHONE) && tienePerm(c, Manifest.permission.ANSWER_PHONE_CALLS)

    fun instalada(c: Context, p: String) = c.packageManager.getLaunchIntentForPackage(p) != null

    // ---------- Acciones ----------
    /** Abre Waze (o Maps). Con pantalla dividida, lo abre al lado de Ruta. */
    fun abrirMapa(c: Context, paquete: String = mapa(c)) {
        val i = c.packageManager.getLaunchIntentForPackage(paquete) ?: return abrirTienda(c, paquete)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (dividida(c)) i.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        manejando.value = true
        c.startActivity(i)
    }

    fun abrirApp(c: Context, paquete: String) {
        val i = c.packageManager.getLaunchIntentForPackage(paquete) ?: return abrirTienda(c, paquete)
        c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun abrirTienda(c: Context, p: String) {
        c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$p")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Vuelve a la pantalla de Ruta desde la barra flotante. */
    fun volver(c: Context) {
        c.startActivity(Intent(c, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    fun playPausa(c: Context) {
        val m = control
        if (m == null) { abrirMusica(c); return }
        if (m.playbackState?.state == PlaybackState.STATE_PLAYING) m.transportControls.pause() else m.transportControls.play()
    }
    fun siguiente() { control?.transportControls?.skipToNext() }
    fun anterior() { control?.transportControls?.skipToPrevious() }

    /** Si no suena nada: abre la última app de música usada (o Spotify / YouTube Music). */
    fun abrirMusica(c: Context) {
        val p = listOf(ultimaMusica(c), "com.spotify.music", "com.google.android.apps.youtube.music")
            .firstOrNull { it.isNotBlank() && instalada(c, it) }
        if (p != null) abrirApp(c, p)
    }

    @SuppressLint("MissingPermission")
    fun llamar(c: Context, numero: String) {
        val u = Uri.parse("tel:" + Uri.encode(numero))
        val i = if (tienePerm(c, Manifest.permission.CALL_PHONE)) Intent(Intent.ACTION_CALL, u) else Intent(Intent.ACTION_DIAL, u)
        c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun teclado(c: Context) = c.startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    @SuppressLint("MissingPermission")
    fun atender(c: Context) {
        if (!tienePerm(c, Manifest.permission.ANSWER_PHONE_CALLS)) return
        runCatching { c.getSystemService(TelecomManager::class.java).acceptRingingCall() }
    }

    @SuppressLint("MissingPermission")
    fun cortar(c: Context) {
        if (!tienePerm(c, Manifest.permission.ANSWER_PHONE_CALLS)) return
        runCatching { c.getSystemService(TelecomManager::class.java).endCall() }
    }

    /** Termina el viaje: saca la barra flotante y el lector de notificaciones se desconecta (no gasta batería). */
    fun terminar() { manejando.value = false; mensajes.value = emptyList(); nuevo.value = null }

    /** Responde un mensaje desde su notificación (como Android Auto). */
    fun responder(c: Context, m: Mensaje, texto: String): Boolean {
        val a = m.responder ?: return false
        val ri = a.remoteInputs?.firstOrNull() ?: return false
        return runCatching {
            val i = Intent()
            android.app.RemoteInput.addResultsToIntent(a.remoteInputs, i, android.os.Bundle().apply { putCharSequence(ri.resultKey, texto) })
            a.actionIntent.send(c, 0, i)
            quitar(m.clave)
        }.isSuccess
    }

    fun marcarLeido(m: Mensaje) {
        runCatching { m.leido?.actionIntent?.send() }
        quitar(m.clave)
    }

    fun quitar(clave: String) {
        mensajes.value = mensajes.value.filter { it.clave != clave }
        if (nuevo.value?.clave == clave) nuevo.value = null
    }

    fun escucha(c: Context) = ComponentName(c, Escucha::class.java)
}
