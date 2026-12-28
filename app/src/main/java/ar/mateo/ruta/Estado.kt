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

/** Canción que suena. pos/dur en ms; «cuando» = momento (elapsedRealtime) en que se midió pos. */
data class Tema(val titulo: String, val artista: String, val tapa: Bitmap?, val sonando: Boolean, val app: String,
                val pos: Long = 0, val dur: Long = 0, val cuando: Long = 0)
data class Destino(val nombre: String, val direccion: String)
data class Llamada(val nombre: String, val entrante: Boolean)
data class Favorito(val nombre: String, val numero: String)
/** Mensaje de WhatsApp tomado de su notificación (no se guarda: solo vive mientras Ruta está abierta). */
data class Mensaje(
    val clave: String, val app: String, val quien: String, val texto: String, val hora: Long,
    val responder: android.app.Notification.Action?, val leido: android.app.Notification.Action?,
    /** Abre ese chat en WhatsApp (para mandar un audio desde ahí). */
    val abrir: android.app.PendingIntent? = null
)
/** Dónde quedó el auto al terminar el último viaje. */
data class Estacionado(val lat: Double, val lng: Double, val hora: Long)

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

    /** Hora de llegada / tiempo que muestra Waze o Maps en su notificación (null si no está navegando). */
    val llegada = MutableStateFlow<String?>(null)
    /** Ruta está en pantalla dividida. */
    val enDividida = MutableStateFlow(false)
    /** Pedido al servicio Divisor de acomodar la línea (se cambia el número para pedir). */
    val ajustar = MutableStateFlow(0L)
    /** El Divisor ya acomodó la línea en esta pantalla dividida (para no volver a pedirlo ni pelear con Mateo). */
    @Volatile var acomodado = false
    /** Mensaje al que hay que responder dictando apenas se abra la ventana de mensajes. */
    val responderA = MutableStateFlow<String?>(null)
    /** Para no volver a abrir Waze solo cuando Ruta vuelve de algo propio (permisos, dictado, contactos). */
    @Volatile var saltearAuto = false
    @Volatile var ultimoAuto = 0L
    /** Mientras se ven Ajustes o Mensajes, Ruta no reabre Waze sola. */
    @Volatile var pausaAuto = false
    /** Ya se abrió el mapa en este viaje (para no reabrirlo cuando no se usa pantalla dividida). */
    @Volatile var mapaAbierto = false
    /** Pedido de escuchar una orden por voz (se cambia el número para pedir; 0 = nada). */
    val pedirOrden = MutableStateFlow(0L)
    /** Si el celu estaba horizontal la última vez que se armó la pantalla (para notar cuando se gira). */
    @Volatile var estabaHorizontal: Boolean? = null

    val APPS_MUSICA = listOf(
        "com.spotify.music" to "Spotify",
        "com.google.android.apps.youtube.music" to "YT Music",
        "deezer.android.app" to "Deezer",
        "com.amazon.mp3" to "Amazon",
        "com.apple.android.music" to "Apple Music",
    )
    fun nombreApp(p: String) = APPS_MUSICA.firstOrNull { it.first == p }?.second ?: ""

    const val WAZE = "com.waze"
    const val MAPS = "com.google.android.apps.maps"

    private fun prefs(c: Context) = c.getSharedPreferences("ruta", Context.MODE_PRIVATE)

    // ---------- Ajustes ----------
    fun mapa(c: Context) = prefs(c).getString("mapa", WAZE)!!
    fun setMapa(c: Context, p: String) = prefs(c).edit().putString("mapa", p).apply()
    fun dividida(c: Context) = prefs(c).getBoolean("dividida2", true)
    fun setDividida(c: Context, v: Boolean) = prefs(c).edit().putBoolean("dividida2", v).apply()
    fun auto75(c: Context) = prefs(c).getBoolean("auto75", true)
    fun setAuto75(c: Context, v: Boolean) = prefs(c).edit().putBoolean("auto75", v).apply()
    fun porcentaje(c: Context) = prefs(c).getInt("porc", 75)
    fun setPorcentaje(c: Context, v: Int) = prefs(c).edit().putInt("porc", v).apply()
    fun wazeSolo(c: Context) = prefs(c).getBoolean("wazeSolo", true)
    fun setWazeSolo(c: Context, v: Boolean) = prefs(c).edit().putBoolean("wazeSolo", v).apply()
    /** Girar con el celu: horizontal si el celu está horizontal. Apagado = siempre vertical, como antes. */
    fun girar(c: Context) = prefs(c).getBoolean("girar", true)
    fun setGirar(c: Context, v: Boolean) = prefs(c).edit().putBoolean("girar", v).apply()
    fun orientacion(c: Context) = if (girar(c)) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR
        else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    fun leerVoz(c: Context) = prefs(c).getBoolean("voz", true)
    fun setLeerVoz(c: Context, v: Boolean) = prefs(c).edit().putBoolean("voz", v).apply()

    fun destinos(c: Context): List<Destino> =
        (prefs(c).getString("destinos", "") ?: "").split("\n").filter { it.contains("|") }
            .map { val (n, d) = it.split("|", limit = 2); Destino(n, d) }
    fun setDestinos(c: Context, l: List<Destino>) =
        prefs(c).edit().putString("destinos", l.joinToString("\n") { "${it.nombre.replace("|", " ").replace("\n", " ")}|${it.direccion.replace("\n", " ")}" }).apply()
    fun btAuto(c: Context) = prefs(c).getString("bt", "") ?: ""
    fun btNombre(c: Context) = prefs(c).getString("btn", "") ?: ""
    fun setBt(c: Context, mac: String, nombre: String) = prefs(c).edit().putString("bt", mac).putString("btn", nombre).apply()
    /** Tema: "auto" (claro de día, oscuro de noche), "oscuro" o "claro". Antes era solo claro sí/no. */
    fun modoTema(c: Context) = prefs(c).getString("tema", null) ?: if (prefs(c).getBoolean("claro", false)) "claro" else "auto"
    fun setModoTema(c: Context, v: String) = prefs(c).edit().putString("tema", v).apply()
    fun recordarAuto(c: Context) = prefs(c).getBoolean("recordarAuto", true)
    fun setRecordarAuto(c: Context, v: Boolean) = prefs(c).edit().putBoolean("recordarAuto", v).apply()
    fun estacionado(c: Context): Estacionado? = runCatching {
        val (a, b, h) = (prefs(c).getString("auto", "") ?: "").split("|")
        Estacionado(a.toDouble(), b.toDouble(), h.toLong())
    }.getOrNull()
    /** Guarda dónde quedó el auto (última ubicación conocida, sin quedarse escuchando el GPS). */
    @SuppressLint("MissingPermission")
    fun guardarAuto(c: Context) {
        if (!recordarAuto(c) || !tienePerm(c, Manifest.permission.ACCESS_FINE_LOCATION)) return
        runCatching {
            val lm = c.getSystemService(android.location.LocationManager::class.java)
            val l = listOf("fused", android.location.LocationManager.GPS_PROVIDER, android.location.LocationManager.NETWORK_PROVIDER)
                .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
                .maxByOrNull { it.time } ?: return
            if (System.currentTimeMillis() - l.time > 30 * 60_000) return // muy vieja: mejor no guardar algo equivocado
            prefs(c).edit().putString("auto", "${l.latitude}|${l.longitude}|${System.currentTimeMillis()}").apply()
        }
    }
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

    /** Accesibilidad de Ruta prendida (para dejar Waze al 75% solo). */
    fun tieneAccesibilidad(c: Context): Boolean {
        val s = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return s.split(":").any { esDivisor(c, it) }
    }
    private fun esDivisor(c: Context, s: String) = s.startsWith(c.packageName + "/") && s.endsWith("Divisor")

    /**
     * Ruta puede prender y apagar sola su Accesibilidad (V3.5). Es un permiso que se da una sola vez desde una compu:
     * adb shell pm grant ar.mateo.ruta android.permission.WRITE_SECURE_SETTINGS
     * Así la Accesibilidad está prendida solo durante el viaje y las apps del banco no la ven el resto del día.
     */
    fun puedeAccesibilidad(c: Context) = tienePerm(c, "android.permission.WRITE_SECURE_SETTINGS")

    /** Al empezar el viaje: prende la Accesibilidad de Ruta (si hace falta y si hay permiso), sin tocar otros servicios que haya. */
    fun prenderDivisor(c: Context) {
        if (!dividida(c) || !auto75(c) || !puedeAccesibilidad(c) || tieneAccesibilidad(c)) return
        runCatching {
            val cr = c.contentResolver
            val otros = (Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
                .split(":").filter { it.isNotBlank() && !esDivisor(c, it) }
            val todos = otros + ComponentName(c, Divisor::class.java).flattenToString()
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, todos.joinToString(":"))
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        }
    }

    /**
     * Al terminar el viaje: apaga la Accesibilidad de Ruta (deja prendidos los otros servicios que haya).
     * V3.6: sin el permiso de la compu, el propio servicio se apaga (disableSelf), y al empezar el próximo viaje
     * Ruta ofrece prenderla con un botón (ver [faltaAcc]).
     */
    fun apagarDivisor(c: Context) {
        if (!tieneAccesibilidad(c)) return
        if (!puedeAccesibilidad(c)) { runCatching { Divisor.activo?.disableSelf() }; return }
        runCatching {
            val cr = c.contentResolver
            val otros = (Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
                .split(":").filter { it.isNotBlank() && !esDivisor(c, it) }
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, otros.joinToString(":"))
            if (otros.isEmpty()) Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0)
        }
    }

    /** Empieza el viaje (si no estaba en curso): marca el viaje y prende la Accesibilidad para Waze al 75%. */
    fun empezar(c: Context) {
        if (!manejando.value) { prenderDivisor(c); sinAcc.value = false }
        manejando.value = true
    }

    /** Hace falta prender la Accesibilidad a mano para dejar Waze al tamaño elegido (V3.6: está apagada fuera del viaje). */
    fun faltaAcc(c: Context) = dividida(c) && auto75(c) && !tieneAccesibilidad(c) && !puedeAccesibilidad(c)
    /** En este viaje Mateo tocó «Ahora no»: Waze se abre igual, sin acomodar la línea. */
    val sinAcc = MutableStateFlow(false)
    /** Mateo tocó «Prender»: cuando la Accesibilidad se conecta, Ruta vuelve sola a la pantalla. */
    @Volatile var volverAlPrender = false

    /** Lleva directo al interruptor de «Ruta: Waze al 75%» (o a la lista de Accesibilidad si el celu no deja). */
    fun abrirInterruptor(c: Context) {
        volverAlPrender = true
        val detalle = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
            .putExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName(c, Divisor::class.java).flattenToString())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { c.startActivity(detalle) }.isFailure)
            runCatching { c.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun instalada(c: Context, p: String) = c.packageManager.getLaunchIntentForPackage(p) != null

    // ---------- Acciones ----------
    /** Abre Waze (o Maps). Con pantalla dividida, lo abre al lado de Ruta (Waze arriba, Ruta abajo). */
    fun abrirMapa(c: Context, paquete: String = mapa(c)) {
        val i = c.packageManager.getLaunchIntentForPackage(paquete) ?: return abrirTienda(c, paquete)
        lanzarMapa(c, i)
    }

    /** Navega directo a un destino rápido (Casa, Trabajo...). */
    fun navegar(c: Context, d: Destino) {
        val p = mapa(c)
        if (!instalada(c, p)) return abrirTienda(c, p)
        val q = Uri.encode(d.direccion)
        val u = if (p == WAZE) "https://waze.com/ul?q=$q&navigate=yes" else "google.navigation:q=$q"
        lanzarMapa(c, Intent(Intent.ACTION_VIEW, Uri.parse(u)).setPackage(p))
    }

    private fun lanzarMapa(c: Context, i: Intent) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Si ya estamos en pantalla dividida, Waze ya está al lado: solo se lo trae. Si no, se arma la pantalla dividida.
        if (dividida(c) && !enDividida.value) { i.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT); acomodado = false }
        empezar(c)
        mapaAbierto = true
        runCatching { c.startActivity(i) }
        if (dividida(c)) ajustar.value = android.os.SystemClock.elapsedRealtime()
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
        if (m == null) { val u = ultimaMusica(c); if (u.isNotBlank() && instalada(c, u)) reproducirEn(c, u) else abrirMusica(c); return }
        if (m.playbackState?.state == PlaybackState.STATE_PLAYING) m.transportControls.pause() else m.transportControls.play()
    }
    fun pausar() { control?.transportControls?.pause() }
    fun reanudar(c: Context) { if (control?.playbackState?.state != PlaybackState.STATE_PLAYING) playPausa(c) }
    fun siguiente() { control?.transportControls?.skipToNext() }
    fun anterior() { control?.transportControls?.skipToPrevious() }

    /** Hace sonar una app de música sin abrirla (como el botón play del auto). Si no arranca, la abre. */
    fun reproducirEn(c: Context, p: String) {
        if (!instalada(c, p)) return abrirTienda(c, p)
        control?.takeIf { it.packageName != p && it.playbackState?.state == PlaybackState.STATE_PLAYING }?.transportControls?.pause()
        setUltimaMusica(c, p)
        for (a in listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP)) runCatching {
            c.sendBroadcast(Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(p)
                .putExtra(Intent.EXTRA_KEY_EVENT, android.view.KeyEvent(a, android.view.KeyEvent.KEYCODE_MEDIA_PLAY)))
        }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            val t = tema.value
            if (t == null || t.app != p || !t.sonando) abrirApp(c, p)
        }, 2500)
    }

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

    /** Termina el viaje: saca la barra flotante, apaga la Accesibilidad (si hay permiso) y el lector de notificaciones se desconecta (no gasta batería). */
    fun terminar(c: Context) { guardarAuto(c); apagarDivisor(c); volverAlPrender = false; sinAcc.value = false; manejando.value = false; acomodado = false; mensajes.value = emptyList(); nuevo.value = null; mapaAbierto = false; llegada.value = null }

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

    /** Abre el chat de ese mensaje en WhatsApp (para grabar un audio ahí). */
    fun abrirChat(c: Context, m: Mensaje): Boolean {
        val pi = m.abrir ?: return false
        return runCatching {
            val op = if (android.os.Build.VERSION.SDK_INT >= 34) android.app.ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle() else null
            pi.send(c, 0, null, null, null, null, op)
        }.isSuccess
    }

    /** Lleva caminando hasta el auto (Google Maps a pie; si no está, cualquier app de mapas). */
    fun irAlAuto(c: Context): Boolean {
        val e = estacionado(c) ?: return false
        val u = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${e.lat},${e.lng}&travelmode=walking")
        val i = Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (instalada(c, MAPS)) i.setPackage(MAPS)
        return runCatching { c.startActivity(i) }.isSuccess ||
            runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${e.lat},${e.lng}?q=${e.lat},${e.lng}(Mi auto)")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    fun escucha(c: Context) = ComponentName(c, Escucha::class.java)
}
