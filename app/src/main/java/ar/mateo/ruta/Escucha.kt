package ar.mateo.ruta

import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Lee la música que está sonando y las llamadas (desde las notificaciones; no guarda nada)
 * y muestra la barra flotante sobre Waze mientras hay un viaje en curso.
 * Sin viaje en curso no hace nada (no gasta batería).
 */
class Escucha : NotificationListenerService() {

    private val main = Handler(Looper.getMainLooper())
    private var scope: CoroutineScope? = null
    private var msm: MediaSessionManager? = null
    private var actual: MediaController? = null
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private var barra: View? = null
    private var tarjeta: View? = null

    private val cbMedia = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = publicar()
        override fun onMetadataChanged(metadata: MediaMetadata?) = publicar()
        override fun onSessionDestroyed() = elegirSesion()
    }
    private val cbSesiones = MediaSessionManager.OnActiveSessionsChangedListener { elegirSesion() }

    override fun onListenerConnected() {
        msm = getSystemService(MediaSessionManager::class.java)
        runCatching { msm?.addOnActiveSessionsChangedListener(cbSesiones, Ruta.escucha(this), main) }
        elegirSesion()
        revisarLlamada()
        runCatching { activeNotifications }.getOrNull().orEmpty().filter { esNavegacion(it) }.forEach { tomarLlegada(it) }
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main); scope = s
        s.launch {
            combine(Ruta.manejando, Ruta.enApp, Ruta.llamada) { m, a, l -> Triple(m, a, l) }
                .collect { (m, a, l) -> pintar(m, a, l) }
        }
        s.launch { Ruta.tema.collect { actualizarBarra() } }
        // Sin viaje en curso: se desconecta solo, así no gasta batería. Ruta lo vuelve a conectar al abrirse.
        s.launch {
            Ruta.manejando.collect { m ->
                if (!m) { kotlinx.coroutines.delay(3_000); if (!Ruta.manejando.value) runCatching { requestUnbind() } }
            }
        }
    }

    override fun onListenerDisconnected() {
        runCatching { msm?.removeOnActiveSessionsChangedListener(cbSesiones) }
        actual?.unregisterCallback(cbMedia); actual = null; Ruta.control = null
        tts?.shutdown(); tts = null; ttsListo = false
        Ruta.llegada.value = null
        scope?.cancel(); scope = null
        sacar()
    }

    // ---------------- Música ----------------
    private fun elegirSesion() {
        val lista = runCatching { msm?.getActiveSessions(Ruta.escucha(this)) }.getOrNull().orEmpty()
        val elegido = lista.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: lista.firstOrNull()
        if (elegido?.sessionToken != actual?.sessionToken) {
            actual?.unregisterCallback(cbMedia)
            actual = elegido
            elegido?.registerCallback(cbMedia, main)
        }
        Ruta.control = actual
        publicar()
    }

    private fun publicar() {
        val m = actual
        if (m == null) { Ruta.tema.value = null; return }
        val md = m.metadata
        val sonando = m.playbackState?.state == PlaybackState.STATE_PLAYING
        if (sonando) Ruta.setUltimaMusica(this, m.packageName)
        val tapa: Bitmap? = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        Ruta.tema.value = Tema(
            titulo = md?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty(),
            artista = (md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty(),
            tapa = tapa?.let { if (it.width > 400) Bitmap.createScaledBitmap(it, 400, 400 * it.height / it.width, true) else it },
            sonando = sonando,
            app = m.packageName,
            pos = m.playbackState?.position ?: 0,
            dur = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0,
            cuando = m.playbackState?.lastPositionUpdateTime ?: android.os.SystemClock.elapsedRealtime()
        )
    }

    // ---------------- Llamadas ----------------
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (esLlamada(sbn)) revisarLlamada()
        if (esMensaje(sbn)) tomarMensaje(sbn)
        if (esNavegacion(sbn)) tomarLlegada(sbn)
    }
    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (esLlamada(sbn)) revisarLlamada()
        if (esMensaje(sbn)) Ruta.quitar(sbn.key) // lo leíste en el celu: se saca de Ruta
        if (esNavegacion(sbn)) Ruta.llegada.value = null
    }

    // ---------------- Hora de llegada (de la notificación de Waze o Maps) ----------------
    private fun esNavegacion(s: StatusBarNotification) =
        (s.packageName == Ruta.WAZE || s.packageName == Ruta.MAPS) && s.isOngoing

    private fun tomarLlegada(s: StatusBarNotification) {
        val ex = s.notification.extras
        val todo = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_SUB_TEXT, Notification.EXTRA_BIG_TEXT)
            .mapNotNull { ex.getCharSequence(it)?.toString() }.joinToString("  ")
        val hora = Regex("""\b([01]?\d|2[0-3]):[0-5]\d\b""").find(todo)?.value
        val faltan = Regex("""\b\d+\s?(h|hs|min)\b""", RegexOption.IGNORE_CASE).find(todo)?.value
        Ruta.llegada.value = when {
            hora != null && faltan != null -> "Llegás $hora · $faltan"
            hora != null -> "Llegás $hora"
            faltan != null -> "Faltan $faltan"
            else -> null
        }
    }

    // ---------------- Leer en voz alta ----------------
    private var tts: android.speech.tts.TextToSpeech? = null
    private var ttsListo = false
    private var pendiente: String? = null
    private var foco: android.media.AudioFocusRequest? = null

    private fun hablar(texto: String) {
        if (Ruta.llamada.value != null) return // en una llamada no se lee
        val t = tts
        if (t == null) {
            pendiente = texto
            tts = android.speech.tts.TextToSpeech(this) { st ->
                if (st == android.speech.tts.TextToSpeech.SUCCESS) {
                    val ok = tts?.setLanguage(java.util.Locale("es", "AR")) ?: -2
                    if (ok < 0) tts?.setLanguage(java.util.Locale("es"))
                    tts?.setAudioAttributes(android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                        override fun onStart(id: String?) {}
                        override fun onDone(id: String?) = soltarFoco()
                        @Deprecated("") override fun onError(id: String?) = soltarFoco()
                    })
                    ttsListo = true
                    pendiente?.let { decir(it) }; pendiente = null
                }
            }
        } else if (ttsListo) decir(texto) else pendiente = texto
    }

    private fun decir(texto: String) {
        val am = getSystemService(android.media.AudioManager::class.java)
        val f = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build()).build()
        runCatching { am.requestAudioFocus(f) }; foco = f
        tts?.speak(texto, android.speech.tts.TextToSpeech.QUEUE_ADD, null, "m" + System.currentTimeMillis())
    }

    private fun soltarFoco() {
        if (tts?.isSpeaking == true) return
        foco?.let { f -> runCatching { getSystemService(android.media.AudioManager::class.java).abandonAudioFocusRequest(f) } }
        foco = null
    }

    // ---------------- WhatsApp ----------------
    private fun esMensaje(s: StatusBarNotification) =
        (s.packageName == "com.whatsapp" || s.packageName == "com.whatsapp.w4b") &&
            (s.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0

    private fun tomarMensaje(s: StatusBarNotification) {
        if (!Ruta.manejando.value) return
        val n = s.notification; val ex = n.extras
        val quien = (ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) ?: ex.getCharSequence(Notification.EXTRA_TITLE) ?: return).toString()
        val texto = (ex.getCharSequence(Notification.EXTRA_TEXT) ?: return).toString()
        val acciones = n.actions.orEmpty()
        val responder = acciones.firstOrNull { !it.remoteInputs.isNullOrEmpty() }
        val leido = acciones.firstOrNull { it.remoteInputs.isNullOrEmpty() && (it.title?.toString()?.lowercase()?.let { t -> "le" in t || "read" in t } == true) }
        val m = Mensaje(s.key, s.packageName, quien, texto, s.postTime, responder, leido, n.contentIntent)
        val previo = Ruta.mensajes.value.firstOrNull { it.clave == m.clave }
        if (previo?.texto == m.texto) return
        Ruta.mensajes.value = (listOf(m) + Ruta.mensajes.value.filter { it.clave != m.clave }).take(15)
        Ruta.nuevo.value = m
        if (barra != null) ponerAviso(m)
        if (Ruta.leerVoz(this)) hablar("Mensaje de ${m.quien}. ${m.texto.take(300)}")
    }

    private var aviso: View? = null
    private val sacarAvisoLuego = Runnable { sacarAviso() }
    private fun sacarAviso() { aviso?.let { runCatching { wm.removeView(it) } }; aviso = null }

    private fun ponerAviso(m: Mensaje) {
        sacarAviso(); main.removeCallbacks(sacarAvisoLuego)
        val caja = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = fondo(0xF5141720.toInt(), 22)
            setPadding(dp(16), dp(12), dp(10), dp(12)); elevation = dp(12).toFloat()
        }
        val textos = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        textos.addView(TextView(this).apply { text = m.quien; setTextColor(0xFFFFFFFF.toInt()); textSize = 16f; maxLines = 1; typeface = android.graphics.Typeface.DEFAULT_BOLD })
        textos.addView(TextView(this).apply { text = m.texto; setTextColor(0xFFB8C0D0.toInt()); textSize = 14f; maxLines = 2 })
        caja.addView(textos)
        if (m.abrir != null) caja.addView(boton(R.drawable.ic_wave, 0xFF2A2F3B.toInt(), 44) {
            sacarAviso(); Ruta.abrirChat(this, m)
        })
        caja.addView(boton(R.drawable.ic_reply, 0xFF30A46C.toInt(), 48) {
            sacarAviso(); Ruta.responderA.value = m.clave; Ruta.abrirMensajes.value = true; Ruta.volver(this)
        })
        caja.addView(boton(R.drawable.ic_close, 0xFF2A2F3B.toInt(), 40) { sacarAviso() })
        // Con el celu horizontal no se estira de punta a punta
        val ancho = minOf(resources.displayMetrics.widthPixels - dp(24), dp(560))
        runCatching { wm.addView(caja, lp(ancho, dp(40))) }.onSuccess { aviso = caja }
        main.postDelayed(sacarAvisoLuego, 12_000)
    }

    private fun esLlamada(s: StatusBarNotification) = s.notification.category == Notification.CATEGORY_CALL

    private fun revisarLlamada() {
        val n = runCatching { activeNotifications }.getOrNull().orEmpty().filter { esLlamada(it) }
            .maxByOrNull { it.postTime }
        if (n == null) { Ruta.llamada.value = null; return }
        val ex = n.notification.extras
        val nombre = (ex.getCharSequence(Notification.EXTRA_TITLE) ?: "Llamada").toString()
        val entrante = if (Build.VERSION.SDK_INT >= 31 && ex.containsKey(Notification.EXTRA_CALL_TYPE))
            ex.getInt(Notification.EXTRA_CALL_TYPE) == 1 // CALL_TYPE_INCOMING
        else n.notification.fullScreenIntent != null || (n.notification.actions?.size ?: 0) >= 2 && !n.isOngoing
        Ruta.llamada.value = Llamada(nombre, entrante)
    }

    /** Al girar el celu, la barra y el cartel de llamada se vuelven a poner para que entren en la pantalla. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (barra == null && tarjeta == null) return
        main.post { sacar(); pintar(Ruta.manejando.value, Ruta.enApp.value, Ruta.llamada.value) }
    }

    // ---------------- Barra flotante ----------------
    private fun pintar(manejando: Boolean, enApp: Boolean, llamada: Llamada?) {
        val ver = manejando && !enApp && Ruta.tieneSuperponer(this)
        if (!ver) { sacar(); return }
        if (barra == null) ponerBarra()
        if (llamada != null) ponerTarjeta(llamada) else sacarTarjeta()
        actualizarBarra()
    }

    private fun sacar() { sacarTarjeta(); sacarAviso(); barra?.let { runCatching { wm.removeView(it) } }; barra = null }
    private fun sacarTarjeta() { tarjeta?.let { runCatching { wm.removeView(it) } }; tarjeta = null }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun fondo(color: Int, radio: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radio).toFloat() }

    private fun boton(icono: Int, color: Int, tam: Int, accion: () -> Unit) = ImageView(this).apply {
        setImageResource(icono)
        setColorFilter(0xFFFFFFFF.toInt())
        background = fondo(color, tam / 2)
        val p = dp(tam / 5); setPadding(p, p, p, p)
        layoutParams = LinearLayout.LayoutParams(dp(tam), dp(tam)).apply { marginStart = dp(6); marginEnd = dp(6) }
        elevation = dp(4).toFloat()
        setOnClickListener { vibrar(); accion() }
    }

    private fun vibrar() = runCatching {
        barra?.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
    }

    private fun lp(ancho: Int, y: Int) = WindowManager.LayoutParams(
        ancho, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; this.y = y }

    private var btnPlay: ImageView? = null

    @SuppressLint("ClickableViewAccessibility")
    private fun ponerBarra() {
        val fila = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = fondo(0xF0141720.toInt(), 30)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            elevation = dp(10).toFloat()
        }
        fila.addView(boton(R.drawable.ic_nav, 0xFF6E8BFF.toInt(), 46) { Ruta.volver(this) })
        fila.addView(boton(R.drawable.ic_mic, 0xFF30A46C.toInt(), 46) {
            Ruta.pedirOrden.value = android.os.SystemClock.elapsedRealtime(); Ruta.volver(this)
        })
        fila.addView(boton(R.drawable.ic_prev, 0xFF2A2F3B.toInt(), 46) { Ruta.anterior() })
        btnPlay = boton(R.drawable.ic_play, 0xFF2A2F3B.toInt(), 52) { Ruta.playPausa(this) }
        fila.addView(btnPlay)
        fila.addView(boton(R.drawable.ic_next, 0xFF2A2F3B.toInt(), 46) { Ruta.siguiente() })

        val alto = resources.displayMetrics.heightPixels
        val y0 = Ruta.barraY(this).takeIf { it >= 0 } ?: (alto - dp(190))
        val params = lp(WindowManager.LayoutParams.WRAP_CONTENT, y0.coerceIn(0, alto - dp(80)))

        // Arrastrar la barra hacia arriba o abajo (mantener y mover)
        var inicioY = 0f; var yIni = 0; var movio = false
        val arrastre = View.OnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { inicioY = e.rawY; yIni = params.y; movio = false; false }
                MotionEvent.ACTION_MOVE -> {
                    val d = (e.rawY - inicioY).toInt()
                    if (abs(d) > dp(12)) movio = true
                    if (movio) { params.y = (yIni + d).coerceIn(0, alto - dp(80)); runCatching { wm.updateViewLayout(fila, params) } }
                    movio
                }
                MotionEvent.ACTION_UP -> { if (movio) { Ruta.setBarraY(this, params.y); v.isPressed = false }; movio }
                else -> false
            }
        }
        fila.setOnTouchListener(arrastre)
        for (i in 0 until fila.childCount) fila.getChildAt(i).setOnTouchListener(arrastre)

        runCatching { wm.addView(fila, params) }.onSuccess { barra = fila }
    }

    private fun actualizarBarra() {
        val sonando = Ruta.tema.value?.sonando == true
        btnPlay?.setImageResource(if (sonando) R.drawable.ic_pause else R.drawable.ic_play)
    }

    private fun ponerTarjeta(l: Llamada) {
        sacarTarjeta()
        val caja = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = fondo(0xF5141720.toInt(), 26)
            setPadding(dp(20), dp(18), dp(20), dp(20))
            elevation = dp(14).toFloat()
        }
        caja.addView(TextView(this).apply {
            text = if (l.entrante) "Te está llamando" else "En llamada"
            setTextColor(0xFF9AA3B5.toInt()); textSize = 14f; gravity = Gravity.CENTER
        })
        caja.addView(TextView(this).apply {
            text = l.nombre; setTextColor(0xFFFFFFFF.toInt()); textSize = 26f
            gravity = Gravity.CENTER; maxLines = 1; setPadding(0, dp(4), 0, dp(16))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fila.addView(boton(R.drawable.ic_end, 0xFFE5484D.toInt(), 72) { Ruta.cortar(this) })
        if (l.entrante) {
            fila.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(40), 1) })
            fila.addView(boton(R.drawable.ic_call, 0xFF30A46C.toInt(), 72) { Ruta.atender(this) })
        }
        caja.addView(fila)
        val ancho = minOf(resources.displayMetrics.widthPixels - dp(32), dp(520))
        runCatching { wm.addView(caja, lp(ancho, dp(70))) }.onSuccess { tarjeta = caja }
    }
}
