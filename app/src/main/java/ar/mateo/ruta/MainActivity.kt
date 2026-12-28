package ar.mateo.ruta

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.ContactsContract
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------- Colores ----------------
data class Paleta(
    val fondo: Color, val tarjeta: Color, val boton: Color, val texto: Color, val suave: Color,
    val acento: Color, val acento2: Color, val borde: Color
)
val Oscuro = Paleta(Color(0xFF0B0C0F), Color(0xFF16181D), Color(0xFF242832), Color.White, Color(0xFF9AA3B5),
    Color(0xFF6E8BFF), Color(0xFF4A63E8), Color(0x14FFFFFF))
val Claro = Paleta(Color(0xFFF2F3F6), Color.White, Color(0xFFE8EAF0), Color(0xFF14161B), Color(0xFF6B7385),
    Color(0xFF4B6BFF), Color(0xFF3550E0), Color(0x12000000))
/** De noche (con tema oscuro): negro total, encandila menos y gasta menos batería. */
val Noche = Paleta(Color.Black, Color(0xFF0F1013), Color(0xFF1C1F26), Color.White, Color(0xFF8E97A8),
    Color(0xFF6E8BFF), Color(0xFF4A63E8), Color(0x12FFFFFF))
val Verde = Color(0xFF30A46C)
val Rojo = Color(0xFFE5484D)
val Ambar = Color(0xFFF5A524)

/** Un color por persona (siempre el mismo para cada nombre), para reconocerla de un vistazo. */
val ColoresContacto = listOf(Color(0xFF30A46C), Color(0xFF5B7CFA), Color(0xFFE59A1A), Color(0xFF12A594),
    Color(0xFFF76B15), Color(0xFF2F9BD6), Color(0xFF6C9A2E), Color(0xFF7C8799))
fun colorDe(nombre: String) = ColoresContacto[(simple(nombre).hashCode() and 0x7fffffff) % ColoresContacto.size]

/** Botones que se achican un poquito al apretarlos (se siente el toque). */
class Presion(val fuente: MutableInteractionSource, val escala: Float)
@Composable
fun rememberPresion(): Presion {
    val f = remember { MutableInteractionSource() }
    val apretado by f.collectIsPressedAsState()
    val e by animateFloatAsState(if (apretado) 0.93f else 1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium), label = "presion")
    return Presion(f, e)
}
fun Modifier.escala(p: Presion) = graphicsLayer { scaleX = p.escala; scaleY = p.escala }
fun Modifier.toque(p: Presion, enabled: Boolean = true, accion: () -> Unit) = clickable(p.fuente, null, enabled = enabled) { accion() }

/** Pide escuchar una orden por voz (la escucha la pantalla principal). */
fun escucharOrden() { Ruta.pedirOrden.value = SystemClock.elapsedRealtime() }
/** Abre la hoja «Avisar que llego». */
val PedirAviso = mutableStateOf(false)

private val R24 = RoundedCornerShape(24.dp)
private val R18 = RoundedCornerShape(18.dp)

class MainActivity : ComponentActivity() {
    private val refresco = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Gira con el celu (vista horizontal) o queda siempre vertical, según Ajustes
        requestedOrientation = Ruta.orientacion(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Si se giró el celu con la pantalla dividida, el Divisor vuelve a dejar el mapa al tamaño elegido
        // (en horizontal Waze queda al costado). Lo pide onResume, una sola vez, como al armarse la pantalla dividida.
        val horizontal = esHorizontal(this)
        if (Ruta.estabaHorizontal != null && Ruta.estabaHorizontal != horizontal && isInMultiWindowMode) Ruta.acomodado = false
        Ruta.estabaHorizontal = horizontal
        // Cuando se arma la pantalla dividida, se le pide al Divisor que deje Waze al 75%
        addOnMultiWindowModeChangedListener { info ->
            Ruta.enDividida.value = info.isInMultiWindowMode
            if (info.isInMultiWindowMode && Ruta.dividida(this)) { Ruta.acomodado = false; Ruta.ajustar.value = SystemClock.elapsedRealtime() }
        }
        setContent { App(refresco.intValue) }
    }

    override fun onResume() {
        super.onResume()
        Ruta.enApp.value = true
        // Empieza el viaje: si Ruta tiene el permiso, prende su Accesibilidad (fuera del viaje queda apagada y el banco no la ve)
        Ruta.empezar(this)
        Ruta.enDividida.value = isInMultiWindowMode
        // Vuelve a conectar el lector de música/llamadas/mensajes (al terminar el viaje se desconecta solo)
        if (Ruta.tieneNotif(this)) runCatching { android.service.notification.NotificationListenerService.requestRebind(Ruta.escucha(this)) }
        refresco.intValue++ // vuelve a mirar los permisos al volver de Ajustes
        // Al armarse la pantalla dividida Ruta se vuelve a crear y puede perderse el aviso de arriba
        // (pasa en el auto: el celu estaba bloqueado y Waze tardó). Si todavía no se acomodó, se pide de nuevo.
        if (isInMultiWindowMode && Ruta.dividida(this) && !Ruta.acomodado) Ruta.ajustar.value = SystemClock.elapsedRealtime()
        autoMapa()
    }

    override fun onPause() {
        super.onPause()
        // Al girar el celu Ruta se vuelve a armar: no cuenta como salir (no aparece la barra ni se reabre Waze)
        if (isChangingConfigurations) Ruta.saltearAuto = true else Ruta.enApp.value = false
    }

    /**
     * Abre Waze solo: al empezar el viaje, y (con pantalla dividida) cada vez que Ruta vuelve a ocupar toda la pantalla,
     * por ejemplo después de ir a WhatsApp. Así no hay que volver a abrir Waze ni acomodarlo al 75%.
     */
    fun autoMapa() {
        val saltear = Ruta.saltearAuto; Ruta.saltearAuto = false
        if (saltear || !Ruta.wazeSolo(this) || isInMultiWindowMode) return
        // V3.6: la Accesibilidad está apagada (así el banco no la ve). Primero se ofrece prenderla con un botón;
        // Waze se abre cuando vuelve prendida o cuando Mateo toca «Ahora no».
        if (Ruta.manejando.value && Ruta.faltaAcc(this) && !Ruta.sinAcc.value) return
        if (!Ruta.dividida(this) && Ruta.mapaAbierto) return
        if (SystemClock.elapsedRealtime() - Ruta.ultimoAuto < 6_000) return
        window.decorView.postDelayed({
            if (Ruta.enApp.value && !isInMultiWindowMode && !Ruta.pausaAuto && !isFinishing) {
                Ruta.ultimoAuto = SystemClock.elapsedRealtime()
                val km = getSystemService(android.app.KeyguardManager::class.java)
                if (km != null && km.isKeyguardLocked) {
                    // Celu bloqueado (al subir al auto): Waze no se puede abrir encima del bloqueo.
                    // Se pide desbloquear y recién ahí se abre al lado, para que quede en pantalla dividida.
                    runCatching {
                        km.requestDismissKeyguard(this, object : android.app.KeyguardManager.KeyguardDismissCallback() {
                            override fun onDismissSucceeded() {
                                if (!isFinishing && !isInMultiWindowMode) Ruta.abrirMapa(this@MainActivity)
                            }
                        })
                    }.onFailure { Ruta.abrirMapa(this) }
                } else Ruta.abrirMapa(this)
            }
        }, 700)
    }
}

/** El celu está horizontal (mira cómo está girada la pantalla, no el tamaño de la ventana de Ruta). */
@Suppress("DEPRECATION")
fun esHorizontal(c: android.content.Context): Boolean {
    val r = runCatching { c.getSystemService(WindowManager::class.java).defaultDisplay.rotation }.getOrDefault(android.view.Surface.ROTATION_0)
    return r == android.view.Surface.ROTATION_90 || r == android.view.Surface.ROTATION_270
}

@Composable
fun celuHorizontal(): Boolean {
    val c = LocalContext.current
    val conf = LocalConfiguration.current
    return remember(conf) { esHorizontal(c) }
}

/** A quién se le avisa que llegás: alguien que te escribió en el viaje, un favorito o un contacto elegido. */
data class Destinatario(val nombre: String, val mensaje: Mensaje? = null, val contacto: Contacto? = null)

@Composable
fun App(refresco: Int) {
    val c = LocalContext.current
    var modo by remember { mutableStateOf(Ruta.modoTema(c)) }
    val ahora = reloj()
    val dia = remember(ahora.time / 60_000) { Ruta.estacionado(c)?.let { Sol.esDeDia(it.lat, it.lng) } ?: Sol.esDeDia() }
    val claro = modo == "claro" || (modo == "auto" && dia)
    val p = when { claro -> Claro; !dia -> Noche; else -> Oscuro }
    var ajustes by rememberSaveable { mutableStateOf(false) }
    val llamada by Ruta.llamada.collectAsState()
    DisposableEffect(ajustes) { Ruta.pausaAuto = ajustes; onDispose { Ruta.pausaAuto = false } }
    // Las barras del celu (hora y botones de abajo) con el mismo fondo que Ruta
    val ventana = (c as? android.app.Activity)?.window
    SideEffect {
        ventana?.let { w ->
            w.statusBarColor = p.fondo.toArgb(); w.navigationBarColor = p.fondo.toArgb()
            androidx.core.view.WindowCompat.getInsetsController(w, w.decorView).apply {
                isAppearanceLightStatusBars = claro; isAppearanceLightNavigationBars = claro
            }
        }
    }

    // ---------- Órdenes por voz ----------
    val ejecutar = remember { arrayOf<(Orden) -> Unit>({}) }
    var pendiente by remember { mutableStateOf<Orden?>(null) }
    var noEntendi by remember { mutableStateOf<String?>(null) }
    var avisarA by remember { mutableStateOf<Destinatario?>(null) }
    val pedirAviso by PedirAviso
    val pedirContactos = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val o = pendiente; pendiente = null
        if (o != null) { if (ok) ejecutar[0](o) else mostrarAviso(c, "Sin permiso de Contactos solo puedo usar tus favoritos") }
    }
    val escuchar = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val t = r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return@rememberLauncherForActivityResult
        ejecutar[0](Voz.entender(t))
    }
    val pedido by Ruta.pedirOrden.collectAsState()
    LaunchedEffect(pedido) {
        if (pedido == 0L) return@LaunchedEffect
        Ruta.pedirOrden.value = 0L
        Ruta.saltearAuto = true
        runCatching {
            escuchar.launch(Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "es-AR")
                .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "¿Qué hacemos?"))
        }.onFailure { mostrarAviso(c, "Este celu no tiene reconocimiento de voz") }
    }
    /** Busca a alguien; si hace falta el permiso de Contactos, lo pide y repite la orden. */
    fun buscarO(o: Orden, quien: String): Contacto? {
        val k = Voz.buscar(c, quien)
        if (k == null && !Voz.tieneContactos(c)) { pendiente = o; Ruta.saltearAuto = true; pedirContactos.launch(Manifest.permission.READ_CONTACTS) }
        else if (k == null) mostrarAviso(c, "No encontré a «$quien» en tus contactos")
        return k
    }
    ejecutar[0] = { o ->
        when (o) {
            is Orden.Llamar -> buscarO(o, o.quien)?.let { mostrarAviso(c, "Llamando a ${it.nombre}"); Ruta.llamar(c, it.numero) }
            is Orden.Ir -> {
                val d = Ruta.destinos(c).map { it to Voz.parecido(it.nombre, o.donde) }.filter { it.second >= 2 }.maxByOrNull { it.second }?.first
                Ruta.navegar(c, d ?: Destino(o.donde, o.donde))
            }
            is Orden.Audio -> {
                val m = Voz.mensajeDe(o.quien)
                if (m == null || !Ruta.abrirChat(c, m)) buscarO(o, o.quien)?.let {
                    if (!Voz.abrirWhatsApp(c, it)) mostrarAviso(c, "No pude abrir el chat de ${it.nombre}")
                }
            }
            is Orden.Responder -> {
                val m = Voz.mensajeDe(o.quien)
                if (m?.responder != null) { Ruta.responderA.value = m.clave; Ruta.abrirMensajes.value = true }
                else buscarO(o, o.quien)?.let {
                    mostrarAviso(c, "No hay mensajes de ${it.nombre} en este viaje: te abro su chat")
                    Voz.abrirWhatsApp(c, it)
                }
            }
            is Orden.Avisar -> {
                val q = o.quien
                if (q == null) { PedirAviso.value = true }
                else {
                    val m = Voz.mensajeDe(q)?.takeIf { Voz.parecido(it.quien, q) >= 3 }
                    if (m != null) { avisarA = Destinatario(m.quien, mensaje = m) }
                    else buscarO(o, q)?.let { avisarA = Destinatario(it.nombre, contacto = it) }
                }
            }
            is Orden.Musica -> o.app?.let { Ruta.reproducirEn(c, it) } ?: Ruta.reanudar(c)
            Orden.Pausa -> Ruta.pausar()
            Orden.Siguiente -> Ruta.siguiente()
            Orden.Anterior -> Ruta.anterior()
            Orden.Mensajes -> { Ruta.abrirMensajes.value = true }
            Orden.Auto -> if (!Ruta.irAlAuto(c)) mostrarAviso(c, "Todavía no sé dónde quedó el auto")
            Orden.Mapa -> Ruta.abrirMapa(c)
            Orden.Terminar -> { Ruta.terminar(c); (c as? ComponentActivity)?.finishAndRemoveTask() }
            is Orden.NoEntendi -> { noEntendi = o.texto }
        }
        Unit
    }

    Box(Modifier.fillMaxSize().background(p.fondo).systemBarsPadding()) {
        AnimatedContent(ajustes, transitionSpec = {
            (fadeIn(tween(240)) + slideInHorizontally(tween(260)) { if (targetState) it / 6 else -it / 6 }) togetherWith fadeOut(tween(160))
        }, label = "pantalla") { verAjustes ->
            if (verAjustes) Ajustes(p, refresco, modo, { modo = it; Ruta.setModoTema(c, it) }) { ajustes = false }
            else Inicio(p, refresco) { ajustes = true }
        }
        Dialogo.value?.invoke()
        if (pedirAviso) ElegirAviso(p, { PedirAviso.value = false }) { PedirAviso.value = false; avisarA = it }
        avisarA?.let { d -> ConfirmarAviso(p, d) { avisarA = null } }
        noEntendi?.let { t -> NoEntendi(p, t, { noEntendi = null }) { noEntendi = null; escucharOrden() } }
        AnimatedContent(llamada, transitionSpec = { (fadeIn(tween(200)) togetherWith fadeOut(tween(200))) using null }, label = "llamada") { l ->
            if (l != null) PantallaLlamada(p, l) else Box(Modifier)
        }
    }
}

/** Hoja «Avisar que llego»: vos elegís a quién. */
@Composable
fun ElegirAviso(p: Paleta, cerrar: () -> Unit, elegido: (Destinatario) -> Unit) {
    val c = LocalContext.current
    val mensajes by Ruta.mensajes.collectAsState()
    val escribieron = mensajes.distinctBy { it.quien }
    val favs = remember { Ruta.favoritos(c) }.filter { f -> escribieron.none { Voz.parecido(it.quien, f.nombre) >= 4 } }
    val otro = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uri = r.data?.data ?: return@rememberLauncherForActivityResult
        c.contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use {
            if (it.moveToFirst()) {
                val k = Voz.completar(c, Contacto(it.getString(0) ?: "", it.getString(1) ?: ""))
                if (k.numero.isNotBlank()) elegido(Destinatario(k.nombre, contacto = k))
            }
        }
    }
    BackHandler { cerrar() }
    Hoja(p, cerrar) {
        Text("Avisar que llego", color = p.texto, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("«${Voz.textoLlegada()}» · Elegí a quién mandárselo", color = p.suave, fontSize = 14.sp)
        if (escribieron.isNotEmpty()) Titulo(p, "TE ESCRIBIERON EN ESTE VIAJE")
        escribieron.forEach { m -> Persona(p, m.quien, "Sale directo desde Ruta") { elegido(Destinatario(m.quien, mensaje = m)) } }
        if (favs.isNotEmpty()) Titulo(p, "FAVORITOS")
        favs.forEach { f -> Persona(p, f.nombre, "Se abre WhatsApp con el texto listo") { elegido(Destinatario(f.nombre, contacto = Voz.completar(c, Contacto(f.nombre, f.numero)))) } }
        Boton("Elegir otro contacto", p.boton, p.texto, Modifier.fillMaxWidth().height(52.dp), icono = R.drawable.ic_plus) {
            Ruta.saltearAuto = true
            otro.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
        }
    }
}

@Composable
fun Persona(p: Paleta, nombre: String, sub: String, accion: () -> Unit) {
    val pr = rememberPresion()
    Row(Modifier.fillMaxWidth().escala(pr).clip(RoundedCornerShape(16.dp)).background(p.boton).toque(pr) { accion() }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Inicial(nombre, 42.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(nombre, color = p.texto, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = p.suave, fontSize = 12.sp)
        }
        Icon(painterResource(R.drawable.ic_send), null, tint = p.acento, modifier = Modifier.size(20.dp))
    }
}

/** Confirmación antes de mandar: Ruta nunca manda nada sola. */
@Composable
fun ConfirmarAviso(p: Paleta, d: Destinatario, cerrar: () -> Unit) {
    val c = LocalContext.current
    val texto = remember { Voz.textoLlegada() }
    BackHandler { cerrar() }
    Confirmar(p, "¿Le mandás «$texto» a ${d.nombre}?", "Enviar", cerrar, colorSi = Verde) {
        val m = d.mensaje ?: Voz.mensajeDe(d.nombre)?.takeIf { Voz.parecido(it.quien, d.nombre) >= 4 }
        if (m?.responder != null && Ruta.responder(c, m, texto)) mostrarAviso(c, "Enviado a ${d.nombre}")
        else {
            val k = d.contacto ?: Voz.buscar(c, d.nombre)
            if (k != null && Voz.abrirWhatsApp(c, k, texto)) mostrarAviso(c, "Tocá Enviar en WhatsApp")
            else mostrarAviso(c, "No pude abrir el chat de ${d.nombre}")
        }
        cerrar()
    }
}

/** Cuando Ruta no entendió la orden: muestra qué escuchó y ejemplos. */
@Composable
fun NoEntendi(p: Paleta, texto: String, cerrar: () -> Unit, otraVez: () -> Unit) {
    BackHandler { cerrar() }
    Hoja(p, cerrar) {
        Text("No te entendí", color = p.texto, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("Escuché «$texto». Probá con algo así:", color = p.suave, fontSize = 14.sp)
        Voz.EJEMPLOS.forEach { Text(it, color = p.texto, fontSize = 15.sp) }
        Spacer(Modifier.height(4.dp))
        Boton("Decilo otra vez", p.acento, Color.White, Modifier.fillMaxWidth().height(54.dp), icono = R.drawable.ic_mic) { otraVez() }
    }
}

// ---------------- Inicio (se adapta al tamaño: pantalla completa, mitad o franja chica) ----------------
@Composable
fun Inicio(p: Paleta, refresco: Int, abrirAjustes: () -> Unit) {
    val c = LocalContext.current
    val faltan = remember(refresco) { !Ruta.tieneNotif(c) || !Ruta.tieneSuperponer(c) || !Ruta.tieneLlamadas(c) ||
        false } // V3.6: la Accesibilidad apagada fuera del viaje es lo normal (se ofrece prenderla con PrenderAcc)
    var verMensajes by rememberSaveable { mutableStateOf(false) }
    val pedido by Ruta.abrirMensajes.collectAsState()
    LaunchedEffect(pedido) { if (pedido) { verMensajes = true; Ruta.abrirMensajes.value = false } }
    DisposableEffect(verMensajes) { if (verMensajes) Ruta.pausaAuto = true; onDispose { Ruta.pausaAuto = false } }
    val terminar = { Ruta.terminar(c); (c as? ComponentActivity)?.finishAndRemoveTask(); Unit }
    val cerrarMensajes = {
        verMensajes = false
        // Si se vino a responder desde Waze, vuelve a dejar Waze al lado
        if (Ruta.dividida(c) && !Ruta.enDividida.value && Ruta.wazeSolo(c) && Ruta.manejando.value) Ruta.abrirMapa(c)
    }

    val horizontal = celuHorizontal()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val alto = maxHeight
        when {
            // Celu horizontal: columna al costado de Waze (pantalla dividida) o tablero en dos columnas (pantalla completa)
            horizontal && alto >= 260.dp && maxWidth < 520.dp -> Columna(p, abrirAjustes, { verMensajes = true }, terminar)
            horizontal && alto >= 260.dp -> Panel(p, faltan, abrirAjustes, { verMensajes = true }, terminar)
            alto < 330.dp -> Compacto(p, { verMensajes = true }, terminar)
            alto < 620.dp -> Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BarraChica(p, abrirAjustes, { verMensajes = true }, terminar)
                Destinos(p, abrirAjustes)
                Musica(p, Modifier.weight(1f))
                Llamadas(p)
            }
            else -> Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Encabezado(p, abrirAjustes) { verMensajes = true }
                if (faltan) FaltanPermisos(p, abrirAjustes)
                Mapa(p)
                Destinos(p, abrirAjustes)
                Musica(p, Modifier.weight(1f), fuentes = true)
                Llamadas(p)
                Boton("Terminar viaje", p.tarjeta, Rojo, Modifier.fillMaxWidth().height(54.dp), icono = R.drawable.ic_flag) { terminar() }
            }
        }
        AvisoMensaje(p) { verMensajes = true }
        PrenderAcc(p, refresco)
        AnimatedVisibility(verMensajes, enter = slideInVertically(tween(280)) { it / 8 } + fadeIn(tween(220)),
            exit = slideOutVertically(tween(200)) { it / 8 } + fadeOut(tween(180))) {
            Mensajes(p, cerrarMensajes) { verMensajes = false }
        }
    }
}

@Composable
fun FaltanPermisos(p: Paleta, abrirAjustes: () -> Unit) {
    Tarjeta(p, Modifier.fillMaxWidth().clickable { abrirAjustes() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Cuadradito(R.drawable.ic_gear, Ambar)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Faltan permisos", color = p.texto, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text("Tocá acá para darlos (una sola vez)", color = p.suave, fontSize = 13.sp)
            }
        }
    }
}

/**
 * Celu horizontal y pantalla completa: tablero en dos columnas.
 * Izquierda: hora, llegada, mapa, destinos y Terminar. Derecha: música grande y llamadas.
 */
@Composable
fun Panel(p: Paleta, faltan: Boolean, abrirAjustes: () -> Unit, abrirMensajes: () -> Unit, terminar: () -> Unit) {
    Row(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Encabezado(p, abrirAjustes, abrirMensajes)
            if (faltan) FaltanPermisos(p, abrirAjustes)
            Mapa(p, horizontal = true)
            Destinos(p, abrirAjustes)
            Boton("Terminar viaje", p.tarjeta, Rojo, Modifier.fillMaxWidth().height(54.dp), icono = R.drawable.ic_flag) { terminar() }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Musica(p, Modifier.weight(1f), fuentes = true)
            Llamadas(p)
        }
    }
}

/**
 * Celu horizontal con pantalla dividida: Waze grande al costado y Ruta en una columna angosta.
 * De arriba a abajo: hora, llegada, música, favoritos y los botones del viaje.
 */
@Composable
fun Columna(p: Paleta, abrirAjustes: () -> Unit, abrirMensajes: () -> Unit, terminar: () -> Unit) {
    val c = LocalContext.current
    val t by Ruta.tema.collectAsState()
    val favs = remember { Ruta.favoritos(c) }
    var verDestinos by remember { mutableStateOf(false) }
    val ahora = reloj()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val b = if (maxWidth < 240.dp) 42.dp else 46.dp
        val bajo = maxHeight < 340.dp
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(SimpleDateFormat("HH:mm", Locale("es", "AR")).format(ahora), color = p.texto, fontSize = 28.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f))
                Redondo(R.drawable.ic_gear, p.tarjeta, p.suave, 38.dp) { abrirAjustes() }
            }
            if (!bajo) Llegada(p)
            // Música: ocupa todo lo que sobra
            Column(Modifier.fillMaxWidth().weight(1f).shadow(8.dp, R24, ambientColor = Color.Black.copy(alpha = .25f)).clip(R24)
                .background(p.tarjeta).border(1.dp, p.borde, R24).padding(12.dp), verticalArrangement = Arrangement.SpaceEvenly) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { t?.app?.let { Ruta.abrirApp(c, it) } ?: Ruta.abrirMusica(c) }) {
                    Tapa(p, t, 44.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t?.titulo?.ifBlank { null } ?: "Nada sonando", color = p.texto, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(t?.artista.orEmpty(), color = p.suave, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Progreso(p, t, mostrarTiempos = false)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    Redondo(R.drawable.ic_prev, p.boton, p.texto, b - 4.dp) { Ruta.anterior() }
                    Redondo(if (t?.sonando == true) R.drawable.ic_pause else R.drawable.ic_play, p.acento, Color.White, b + 8.dp, degradado = p.acento2) { Ruta.playPausa(c) }
                    Redondo(R.drawable.ic_next, p.boton, p.texto, b - 4.dp) { Ruta.siguiente() }
                }
            }
            if (verDestinos) Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Destinos(p, null, alTocar = { verDestinos = false }) }
                Spacer(Modifier.width(6.dp))
                Redondo(R.drawable.ic_close, p.boton, p.suave, 40.dp) { verDestinos = false }
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                favs.take(2).forEach { f -> Inicial(f.nombre, b) { Ruta.llamar(c, f.numero) } }
                Redondo(R.drawable.ic_dial, p.boton, p.texto, b) { Ruta.teclado(c) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                Redondo(R.drawable.ic_mic, p.acento, Color.White, b + 4.dp, degradado = p.acento2) { escucharOrden() }
                BotonMensajes(p, b, abrirMensajes)
                Redondo(R.drawable.ic_pin, if (verDestinos) p.acento else p.boton, if (verDestinos) Color.White else p.texto, b) { verDestinos = !verDestinos }
                Redondo(R.drawable.ic_flag, p.boton, Rojo, b) { terminar() }
            }
        }
    }
}

/** Franja chica (pantalla dividida con Waze grande arriba): solo lo esencial, en dos filas. */
@Composable
fun Compacto(p: Paleta, abrirMensajes: () -> Unit, terminar: () -> Unit) {
    val c = LocalContext.current
    val t by Ruta.tema.collectAsState()
    val favs = remember { Ruta.favoritos(c) }
    var verDestinos by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
        if (verDestinos) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Destinos(p, null, alTocar = { verDestinos = false }) }
                Spacer(Modifier.width(8.dp))
                Redondo(R.drawable.ic_close, p.boton, p.suave, 40.dp) { verDestinos = false }
            }
        } else Row(Modifier.fillMaxWidth().shadow(6.dp, R18).clip(R18).background(p.tarjeta).border(1.dp, p.borde, R18).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Tapa(p, t, 46.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(t?.titulo?.ifBlank { null } ?: "Nada sonando", color = p.texto, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t?.artista.orEmpty(), color = p.suave, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(5.dp))
                Progreso(p, t, mostrarTiempos = false)
            }
            Spacer(Modifier.width(6.dp))
            Redondo(R.drawable.ic_prev, p.boton, p.texto, 42.dp) { Ruta.anterior() }
            Spacer(Modifier.width(6.dp))
            Redondo(if (t?.sonando == true) R.drawable.ic_pause else R.drawable.ic_play, p.acento, Color.White, 50.dp, degradado = p.acento2) { Ruta.playPausa(c) }
            Spacer(Modifier.width(6.dp))
            Redondo(R.drawable.ic_next, p.boton, p.texto, 42.dp) { Ruta.siguiente() }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            favs.take(2).forEach { f -> Inicial(f.nombre, 44.dp) { Ruta.llamar(c, f.numero) } }
            Redondo(R.drawable.ic_mic, p.acento, Color.White, 48.dp, degradado = p.acento2) { escucharOrden() }
            Redondo(R.drawable.ic_dial, p.boton, p.texto, 44.dp) { Ruta.teclado(c) }
            Redondo(R.drawable.ic_pin, if (verDestinos) p.acento else p.boton, if (verDestinos) Color.White else p.texto, 44.dp) { verDestinos = !verDestinos }
            BotonMensajes(p, 44.dp, abrirMensajes)
            Redondo(R.drawable.ic_flag, p.boton, Rojo, 44.dp) { terminar() }
        }
    }
}

/** Encabezado de la vista media: hora + llegada + mensajes + terminar + ajustes. */
@Composable
fun BarraChica(p: Paleta, abrirAjustes: () -> Unit, abrirMensajes: () -> Unit, terminar: () -> Unit) {
    val ahora = reloj()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(SimpleDateFormat("HH:mm", Locale("es", "AR")).format(ahora), color = p.texto, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) { Llegada(p) }
        Redondo(R.drawable.ic_mic, p.acento, Color.White, 44.dp, degradado = p.acento2) { escucharOrden() }
        Spacer(Modifier.width(8.dp))
        BotonMensajes(p, 44.dp, abrirMensajes)
        Spacer(Modifier.width(8.dp))
        Redondo(R.drawable.ic_flag, p.boton, Rojo, 44.dp) { terminar() }
        Spacer(Modifier.width(8.dp))
        Redondo(R.drawable.ic_gear, p.boton, p.suave, 44.dp) { abrirAjustes() }
    }
}

@Composable
fun reloj(): Date {
    var ahora by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { ahora = Date(); delay(10_000) } }
    return ahora
}

/** Píldora con la hora de llegada que muestra Waze (si está navegando). */
@Composable
fun Llegada(p: Paleta) {
    val l by Ruta.llegada.collectAsState()
    val texto = l ?: return
    Row(Modifier.clip(RoundedCornerShape(50)).background(Verde.copy(alpha = .16f)).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_clock), null, tint = Verde, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(texto, color = Verde, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun BotonMensajes(p: Paleta, tam: Dp, abrir: () -> Unit) {
    val lista by Ruta.mensajes.collectAsState()
    Box {
        Redondo(R.drawable.ic_chat, if (lista.isEmpty()) p.boton else Verde, if (lista.isEmpty()) p.texto else Color.White, tam) { abrir() }
        if (lista.isNotEmpty()) Box(Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp).size(20.dp).clip(CircleShape).background(Rojo), contentAlignment = Alignment.Center) {
            Text("${lista.size}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** Destinos rápidos: un toque y Waze arranca a navegar. */
@Composable
fun Destinos(p: Paleta, abrirAjustes: (() -> Unit)?, alTocar: () -> Unit = {}) {
    val c = LocalContext.current
    val lista = remember { Ruta.destinos(c) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (lista.isEmpty()) {
            Chip(p, R.drawable.ic_plus, "Agregar destinos (Casa, Trabajo…)") { abrirAjustes?.invoke() ?: mostrarAviso(c, "Agregalos en Ajustes › Destinos") }
        }
        lista.forEach { d ->
            val casa = d.nombre.lowercase().let { "casa" in it || "home" in it }
            Chip(p, if (casa) R.drawable.ic_home else R.drawable.ic_pin, d.nombre) { Ruta.navegar(c, d); alTocar() }
        }
        val auto = remember { Ruta.estacionado(c)?.takeIf { System.currentTimeMillis() - it.hora < 48 * 3_600_000L } }
        if (auto != null) Chip(p, R.drawable.ic_car, "Mi auto · " + SimpleDateFormat("HH:mm", Locale("es", "AR")).format(Date(auto.hora))) {
            Ruta.irAlAuto(c); alTocar()
        }
    }
}

/** Píldora chica (por ejemplo «Avisar que llego» al lado de la hora de llegada). */
@Composable
fun ChipChico(p: Paleta, icono: Int, texto: String, accion: () -> Unit) {
    val pr = rememberPresion()
    Row(Modifier.escala(pr).clip(RoundedCornerShape(50)).background(p.acento.copy(alpha = .16f)).toque(pr) { accion() }
        .padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icono), null, tint = p.acento, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(texto, color = p.acento, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

fun mostrarAviso(c: android.content.Context, t: String) = android.widget.Toast.makeText(c, t, android.widget.Toast.LENGTH_SHORT).show()

@Composable
fun Chip(p: Paleta, icono: Int, texto: String, accion: () -> Unit) {
    val hf = LocalHapticFeedback.current
    val pr = rememberPresion()
    Row(Modifier.height(44.dp).escala(pr).shadow(4.dp, RoundedCornerShape(50)).clip(RoundedCornerShape(50)).background(p.tarjeta)
        .border(1.dp, p.borde, RoundedCornerShape(50))
        .toque(pr) { hf.performHapticFeedback(HapticFeedbackType.TextHandleMove); accion() }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icono), null, tint = p.acento, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(texto, color = p.texto, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Aviso arriba cuando entra un WhatsApp (dentro de Ruta). Se va solo a los 10 segundos. */
@Composable
fun AvisoMensaje(p: Paleta, abrir: () -> Unit) {
    val c = LocalContext.current
    val m by Ruta.nuevo.collectAsState()
    LaunchedEffect(m) { val actual = m ?: return@LaunchedEffect; delay(10_000); if (Ruta.nuevo.value == actual) Ruta.nuevo.value = null }
    AnimatedContent(m, transitionSpec = {
        ((slideInVertically(tween(300)) { -it } + fadeIn(tween(220))) togetherWith (slideOutVertically(tween(220)) { -it } + fadeOut(tween(180)))) using null
    }, label = "aviso") { actual ->
        if (actual == null) Box(Modifier) else Box(Modifier.fillMaxWidth().padding(12.dp)) {
            val pr = rememberPresion()
            Row(Modifier.fillMaxWidth().escala(pr).shadow(16.dp, R24).clip(R24).background(p.tarjeta).border(1.dp, p.borde, R24)
                .toque(pr) { Ruta.nuevo.value = null; abrir() }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Inicial(actual.quien, 42.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(actual.quien, color = p.texto, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(actual.texto, color = p.suave, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(8.dp))
                if (actual.abrir != null) {
                    Redondo(R.drawable.ic_wave, p.boton, p.texto, 44.dp) { Ruta.nuevo.value = null; Ruta.abrirChat(c, actual) }
                    Spacer(Modifier.width(8.dp))
                }
                Redondo(R.drawable.ic_mic, Verde, Color.White, 48.dp) { Ruta.nuevo.value = null; Ruta.responderA.value = actual.clave; abrir() }
            }
        }
    }
}

val RespuestasRapidas = listOf("Estoy manejando, te escribo después 🚗", "Ya llego", "Ok 👍", "Te llamo en un rato")

/** Mensajes de WhatsApp: ver, responder (rápidas o dictando), marcar leído. */
@Composable
fun Mensajes(p: Paleta, cerrar: () -> Unit, salir: () -> Unit) {
    val c = LocalContext.current
    val lista by Ruta.mensajes.collectAsState()
    var abierto by remember { mutableStateOf<Mensaje?>(null) }
    var dictado by remember { mutableStateOf("") }
    var aviso by remember { mutableStateOf("") }
    val dictar = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        dictado = r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
    }
    val empezarDictado = {
        runCatching {
            dictar.launch(Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "es-AR")
                .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Decí tu respuesta"))
        }
        Unit
    }
    // Vino desde el aviso («Responder»): abre ese mensaje y arranca el dictado directo
    val pedirA by Ruta.responderA.collectAsState()
    LaunchedEffect(pedirA) {
        val k = pedirA ?: return@LaunchedEffect
        Ruta.responderA.value = null
        val m = Ruta.mensajes.value.firstOrNull { it.clave == k }
        if (m != null && m.responder != null) { abierto = m; dictado = ""; empezarDictado() }
    }
    BackHandler { if (abierto != null) { abierto = null; dictado = "" } else cerrar() }
    val enviar = { m: Mensaje, t: String ->
        aviso = if (Ruta.responder(c, m, t)) "Enviado a ${m.quien}" else "No se pudo responder desde acá"
        abierto = null; dictado = ""
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(p.fondo)) {
        // Columna angosta (celu horizontal al lado de Waze): los botones van uno abajo del otro
        val angosto = maxWidth < 330.dp
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = 720.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Mensajes", color = p.texto, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Redondo(R.drawable.ic_close, p.tarjeta, p.suave, 46.dp) { cerrar() }
            }
            Boton("Avisar que llego", p.tarjeta, p.texto, Modifier.fillMaxWidth().height(50.dp), icono = R.drawable.ic_send) { PedirAviso.value = true }
            if (aviso.isNotBlank()) Text(aviso, color = Verde, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            if (lista.isEmpty()) Tarjeta(p, Modifier.fillMaxWidth()) {
                Text("No hay mensajes nuevos de WhatsApp mientras manejás.", color = p.suave, fontSize = 15.sp)
            }
            lista.forEach { m ->
                Tarjeta(p, Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Inicial(m.quien, 40.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(m.quien, color = p.texto, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(SimpleDateFormat("HH:mm", Locale("es", "AR")).format(Date(m.hora)), color = p.suave, fontSize = 13.sp)
                        }
                        Text(m.texto, color = p.texto, fontSize = 16.sp, lineHeight = 21.sp)
                        if (abierto == m) {
                            if (dictado.isNotBlank()) {
                                Text("«$dictado»", color = p.acento, fontSize = 16.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Boton("Otra vez", p.boton, p.texto, Modifier.weight(1f).height(52.dp)) { dictado = ""; empezarDictado() }
                                    Boton("Enviar", Verde, Color.White, Modifier.weight(1f).height(52.dp)) { enviar(m, dictado) }
                                }
                            } else {
                                Boton("Dictar respuesta", p.acento, Color.White, Modifier.fillMaxWidth().height(54.dp), icono = R.drawable.ic_mic) { empezarDictado() }
                                RespuestasRapidas.forEach { r -> Opcion(p, r) { enviar(m, r) } }
                            }
                        } else if (angosto) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (m.responder != null) Boton("Responder", Verde, Color.White, Modifier.fillMaxWidth().height(48.dp), icono = R.drawable.ic_mic) {
                                abierto = m; dictado = ""; empezarDictado()
                            }
                            if (m.abrir != null) Boton("Audio", p.boton, p.texto, Modifier.fillMaxWidth().height(48.dp), icono = R.drawable.ic_wave) {
                                salir(); Ruta.abrirChat(c, m)
                            }
                            Boton("Leído", p.boton, p.texto, Modifier.fillMaxWidth().height(48.dp)) { Ruta.marcarLeido(m) }
                        } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (m.responder != null) Boton("Responder", Verde, Color.White, Modifier.weight(1.3f).height(50.dp), icono = R.drawable.ic_mic) {
                                abierto = m; dictado = ""; empezarDictado()
                            }
                            // Audio: abre ese chat en WhatsApp para grabarlo ahí (WhatsApp no deja mandar audios desde otra app)
                            if (m.abrir != null) Boton("Audio", p.boton, p.texto, Modifier.weight(1f).height(50.dp), icono = R.drawable.ic_wave) {
                                salir(); Ruta.abrirChat(c, m)
                            }
                            Boton("Leído", p.boton, p.texto, Modifier.weight(1f).height(50.dp)) { Ruta.marcarLeido(m) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Encabezado(p: Paleta, abrirAjustes: () -> Unit, abrirMensajes: () -> Unit) {
    val ahora = reloj()
    val hora = SimpleDateFormat("HH:mm", Locale("es", "AR")).format(ahora)
    val fecha = SimpleDateFormat("EEEE d 'de' MMMM", Locale("es", "AR")).format(ahora).replaceFirstChar { it.uppercase() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(hora, color = p.texto, fontSize = 48.sp, fontWeight = FontWeight.Bold, lineHeight = 50.sp)
                Text(fecha, color = p.suave, fontSize = 14.sp)
            }
            Redondo(R.drawable.ic_mic, p.acento, Color.White, 56.dp, degradado = p.acento2) { escucharOrden() }
            Spacer(Modifier.width(10.dp))
            BotonMensajes(p, 50.dp, abrirMensajes)
            Spacer(Modifier.width(10.dp))
            Redondo(R.drawable.ic_gear, p.tarjeta, p.suave, 50.dp) { abrirAjustes() }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Llegada(p)
            Spacer(Modifier.width(8.dp))
            ChipChico(p, R.drawable.ic_send, "Avisar que llego") { PedirAviso.value = true }
        }
    }
}

@Composable
fun Mapa(p: Paleta, horizontal: Boolean = false) {
    val c = LocalContext.current
    val principal = Ruta.mapa(c)
    val nombre = if (principal == Ruta.WAZE) "Waze" else "Google Maps"
    val otro = if (principal == Ruta.WAZE) Ruta.MAPS else Ruta.WAZE
    val sub = if (Ruta.dividida(c)) "${if (horizontal) "Al costado" else "Arriba"}, al ${Ruta.porcentaje(c)}% de la pantalla" else "La barra de Ruta queda flotando"
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val pr = rememberPresion()
        val pr2 = rememberPresion()
        Box(Modifier.weight(1f).height(96.dp).escala(pr).shadow(12.dp, R24).clip(R24)
            .background(Brush.linearGradient(listOf(p.acento, p.acento2))).toque(pr) { Ruta.abrirMapa(c) }.padding(18.dp)) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(Color.White.copy(alpha = .18f)), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_nav), null, tint = Color.White, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("Abrir $nombre", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text(sub, color = Color.White.copy(alpha = .82f), fontSize = 13.sp)
                }
            }
        }
        Box(Modifier.width(84.dp).height(96.dp).escala(pr2).shadow(6.dp, R24).clip(R24).background(p.tarjeta).border(1.dp, p.borde, R24)
            .toque(pr2) { Ruta.abrirMapa(c, otro) }, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(painterResource(R.drawable.ic_nav), null, tint = p.suave, modifier = Modifier.size(24.dp))
                Spacer(Modifier.height(4.dp))
                Text(if (otro == Ruta.WAZE) "Waze" else "Maps", color = p.suave, fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun Tapa(p: Paleta, t: Tema?, tam: Dp) {
    Box(Modifier.size(tam).shadow(4.dp, RoundedCornerShape(tam / 4)).clip(RoundedCornerShape(tam / 4)).background(p.boton), contentAlignment = Alignment.Center) {
        val tapa = t?.tapa
        if (tapa != null) Image(tapa.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(painterResource(R.drawable.ic_music), null, tint = p.suave, modifier = Modifier.size(tam * .45f))
    }
}

/** Barra de avance de la canción (se mueve sola mientras suena). */
@Composable
fun Progreso(p: Paleta, t: Tema?, mostrarTiempos: Boolean = true) {
    var ahora by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(t?.sonando, t?.titulo) { while (t?.sonando == true) { ahora = SystemClock.elapsedRealtime(); delay(1_000) } }
    val dur = t?.dur ?: 0
    val pos = if (t == null) 0L else (t.pos + if (t.sonando) (ahora - t.cuando).coerceAtLeast(0L) else 0L).coerceIn(0L, if (dur > 0) dur else Long.MAX_VALUE)
    val f = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
    Column {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(p.boton)) {
            Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(p.acento))
        }
        if (mostrarTiempos && dur > 0) Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(mmss(pos), color = p.suave, fontSize = 11.sp, modifier = Modifier.weight(1f))
            Text(mmss(dur), color = p.suave, fontSize = 11.sp)
        }
    }
}

fun mmss(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }

@Composable
fun Musica(p: Paleta, modifier: Modifier, fuentes: Boolean = false) {
    val c = LocalContext.current
    val t by Ruta.tema.collectAsState()
    Box(modifier.fillMaxWidth().shadow(10.dp, R24, ambientColor = Color.Black.copy(alpha = .3f)).clip(R24).background(p.tarjeta).border(1.dp, p.borde, R24)) {
        // Fondo con la tapa del disco, muy suave
        t?.tapa?.let {
            Image(it.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alpha = .22f)
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(p.tarjeta.copy(alpha = .35f), p.tarjeta))))
        }
        BoxWithConstraints(Modifier.fillMaxSize().padding(18.dp)) {
            val chico = maxHeight < 230.dp
            val apps = remember { Ruta.APPS_MUSICA.filter { Ruta.instalada(c, it.first) } }
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { t?.app?.let { Ruta.abrirApp(c, it) } ?: Ruta.abrirMusica(c) }) {
                    Tapa(p, t, if (chico) 60.dp else 84.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t?.titulo?.ifBlank { null } ?: "Nada sonando", color = p.texto, fontSize = 19.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(t?.artista?.ifBlank { null } ?: if (t == null) "Tocá play para poner tu música" else "",
                            color = p.suave, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val app = t?.app?.let { Ruta.nombreApp(it) }.orEmpty()
                        if (app.isNotBlank()) Text(app, color = p.acento, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Progreso(p, t, mostrarTiempos = !chico)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    Redondo(R.drawable.ic_prev, p.boton, p.texto, if (chico) 52.dp else 62.dp) { Ruta.anterior() }
                    Redondo(if (t?.sonando == true) R.drawable.ic_pause else R.drawable.ic_play, p.acento, Color.White, if (chico) 66.dp else 82.dp, degradado = p.acento2) { Ruta.playPausa(c) }
                    Redondo(R.drawable.ic_next, p.boton, p.texto, if (chico) 52.dp else 62.dp) { Ruta.siguiente() }
                }
                if (fuentes && !chico && apps.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    apps.forEach { (paquete, nombre) ->
                        val activa = t?.app == paquete
                        Box(Modifier.height(34.dp).clip(RoundedCornerShape(50)).background(if (activa) p.acento.copy(alpha = .2f) else p.boton)
                            .clickable { Ruta.reproducirEn(c, paquete) }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                            Text(nombre, color = if (activa) p.acento else p.texto, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Llamadas(p: Paleta) {
    val c = LocalContext.current
    var favs by remember { mutableStateOf(Ruta.favoritos(c)) }
    var borrar by remember { mutableStateOf<Favorito?>(null) }
    val hf = LocalHapticFeedback.current
    val elegir = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uri = r.data?.data ?: return@rememberLauncherForActivityResult
        c.contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use {
            if (it.moveToFirst()) {
                val nuevo = Favorito(it.getString(0) ?: "", it.getString(1) ?: "")
                if (nuevo.numero.isNotBlank()) { favs = (favs + nuevo).takeLast(4); Ruta.setFavoritos(c, favs) }
            }
        }
    }
    Tarjeta(p, Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            favs.forEach { f ->
                val pr = rememberPresion()
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(62.dp).escala(pr)
                    .combinedClickable(interactionSource = pr.fuente, indication = null, onClick = { Ruta.llamar(c, f.numero) },
                        onLongClick = { hf.performHapticFeedback(HapticFeedbackType.LongPress); borrar = f })) {
                    Inicial(f.nombre, 56.dp, null)
                    Spacer(Modifier.height(5.dp))
                    Text(f.nombre.substringBefore(" "), color = p.suave, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (favs.size < 4) Circulo(p, R.drawable.ic_plus, "Agregar") {
                Ruta.saltearAuto = true
                elegir.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
            }
            repeat((3 - favs.size).coerceAtLeast(0)) { Spacer(Modifier.width(62.dp)) }
            Circulo(p, R.drawable.ic_dial, "Teclado") { Ruta.teclado(c) }
        }
    }
    LaunchedEffect(borrar) {
        val f = borrar ?: return@LaunchedEffect
        Dialogo.value = {
            Confirmar(p, "¿Sacar a ${f.nombre} de favoritos?", "Sacar", { borrar = null; Dialogo.value = null }) {
                favs = favs - f; Ruta.setFavoritos(c, favs); borrar = null; Dialogo.value = null
            }
        }
    }
}

/** Círculo verde con las iniciales de un favorito. */
@Composable
fun Inicial(nombre: String, tam: Dp, accion: (() -> Unit)? = null) {
    val col = colorDe(nombre)
    val pr = rememberPresion()
    var m = Modifier.size(tam).escala(pr).shadow(5.dp, CircleShape).clip(CircleShape)
        .background(Brush.linearGradient(listOf(lerp(col, Color.White, .14f), col)))
    if (accion != null) m = m.toque(pr) { accion() }
    Box(m, contentAlignment = Alignment.Center) {
        Text(iniciales(nombre), color = Color.White, fontSize = (tam.value * .32f).sp, fontWeight = FontWeight.Bold)
    }
}

/** Ventanita que se muestra arriba de toda la pantalla. */
val Dialogo = mutableStateOf<(@Composable () -> Unit)?>(null)

fun iniciales(n: String) = n.split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifBlank { "?" }

// ---------------- Llamada entrante (pantalla completa) ----------------
@Composable
fun PantallaLlamada(p: Paleta, l: Llamada) {
    val c = LocalContext.current
    val horizontal = celuHorizontal()
    BoxWithConstraints(Modifier.fillMaxSize().background(p.fondo.copy(alpha = .97f)).clickable(enabled = false) {}.padding(24.dp)) {
        if (horizontal && maxWidth > maxHeight) {
            // Celu horizontal, pantalla completa: quién llama a la izquierda y los botones a la derecha
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Inicial(l.nombre, 80.dp)
                    Spacer(Modifier.height(14.dp))
                    Text(if (l.entrante) "Te está llamando" else "En llamada", color = p.suave, fontSize = 17.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(l.nombre, color = p.texto, fontSize = 32.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2)
                }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(48.dp, Alignment.CenterHorizontally)) {
                    BotonLlamada(p, R.drawable.ic_end, Rojo, "Cortar", 92.dp) { Ruta.cortar(c) }
                    if (l.entrante) BotonLlamada(p, R.drawable.ic_call, Verde, "Atender", 92.dp) { Ruta.atender(c) }
                }
            }
        } else if (horizontal) {
            // Celu horizontal, columna angosta al lado de Waze: todo más chico y Atender arriba de Cortar
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
                Inicial(l.nombre, 56.dp)
                Text(l.nombre, color = p.texto, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    BotonLlamada(p, R.drawable.ic_end, Rojo, "Cortar", 70.dp) { Ruta.cortar(c) }
                    if (l.entrante) BotonLlamada(p, R.drawable.ic_call, Verde, "Atender", 70.dp) { Ruta.atender(c) }
                }
            }
        } else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Inicial(l.nombre, 88.dp)
            Spacer(Modifier.height(16.dp))
            Text(if (l.entrante) "Te está llamando" else "En llamada", color = p.suave, fontSize = 18.sp)
            Spacer(Modifier.height(6.dp))
            Text(l.nombre, color = p.texto, fontSize = 36.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2)
            Spacer(Modifier.height(56.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(56.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Redondo(R.drawable.ic_end, Rojo, Color.White, 92.dp) { Ruta.cortar(c) }
                    Spacer(Modifier.height(8.dp)); Text("Cortar", color = p.suave, fontSize = 15.sp)
                }
                if (l.entrante) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Redondo(R.drawable.ic_call, Verde, Color.White, 92.dp) { Ruta.atender(c) }
                    Spacer(Modifier.height(8.dp)); Text("Atender", color = p.suave, fontSize = 15.sp)
                }
            }
        }
    }
}

@Composable
fun BotonLlamada(p: Paleta, icono: Int, color: Color, texto: String, tam: Dp, accion: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Redondo(icono, color, Color.White, tam) { accion() }
        Spacer(Modifier.height(8.dp)); Text(texto, color = p.suave, fontSize = 15.sp)
    }
}

// ---------------- Ajustes ----------------
@SuppressLint("MissingPermission")
@Composable
fun Ajustes(p: Paleta, refresco: Int, modo: String, setModo: (String) -> Unit, cerrar: () -> Unit) {
    val c = LocalContext.current
    var r by remember { mutableIntStateOf(0) }
    val permisos = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r++ }
    val k = refresco + r
    var mapa by remember { mutableStateOf(Ruta.mapa(c)) }
    var dividida by remember { mutableStateOf(Ruta.dividida(c)) }
    var auto75 by remember { mutableStateOf(Ruta.auto75(c)) }
    var porc by remember { mutableIntStateOf(Ruta.porcentaje(c)) }
    var wazeSolo by remember { mutableStateOf(Ruta.wazeSolo(c)) }
    var voz by remember { mutableStateOf(Ruta.leerVoz(c)) }
    var destinos by remember { mutableStateOf(Ruta.destinos(c)) }
    var nuevoDestino by remember { mutableStateOf(false) }
    var bt by remember { mutableStateOf(Ruta.btNombre(c)) }
    var elegirBt by remember { mutableStateOf(false) }
    var recordar by remember { mutableStateOf(Ruta.recordarAuto(c)) }
    var girar by remember { mutableStateOf(Ruta.girar(c)) }
    BackHandler { if (nuevoDestino) nuevoDestino = false else if (elegirBt) elegirBt = false else cerrar() }

    Column(Modifier.fillMaxSize().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 720.dp).fillMaxWidth()
        .verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Ajustes", color = p.texto, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Redondo(R.drawable.ic_close, p.tarjeta, p.suave, 48.dp) { cerrar() }
        }

        Titulo(p, "PERMISOS (UNA SOLA VEZ)")
        key(k) {
            Permiso(p, "Música, llamadas y mensajes", "Para ver qué suena, quién llama y los WhatsApp", Ruta.tieneNotif(c)) {
                Ruta.saltearAuto = true; c.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
            Permiso(p, "Mostrar sobre otras apps", "Para la barra y los avisos arriba de Waze", Ruta.tieneSuperponer(c)) {
                Ruta.saltearAuto = true; c.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + c.packageName)))
            }
            Permiso(p, "Llamar y atender", "Para los favoritos y el botón Atender", Ruta.tieneLlamadas(c)) {
                Ruta.saltearAuto = true; permisos.launch(arrayOf(Manifest.permission.CALL_PHONE, Manifest.permission.ANSWER_PHONE_CALLS))
            }
            val sola = Ruta.puedeAccesibilidad(c)
            Permiso(p, "Waze al ${porc}% solo (Accesibilidad)",
                if (sola) "Ruta la prende sola al empezar el viaje y la apaga al terminar"
                else "Se apaga sola al terminar el viaje (así el banco no la ve). Al arrancar, Ruta te ofrece prenderla con un botón",
                sola || Ruta.tieneAccesibilidad(c)) {
                Ruta.saltearAuto = true; Ruta.abrirInterruptor(c)
            }
            Permiso(p, "Contactos", "Para «Llamá a…», los audios y Avisar que llego por voz", Ruta.tienePerm(c, Manifest.permission.READ_CONTACTS)) {
                Ruta.saltearAuto = true; permisos.launch(arrayOf(Manifest.permission.READ_CONTACTS))
            }
            Permiso(p, "Ubicación", "Para recordar dónde estacionaste (solo se mira al terminar el viaje)", Ruta.tienePerm(c, Manifest.permission.ACCESS_FINE_LOCATION)) {
                Ruta.saltearAuto = true; permisos.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }
            Permiso(p, "Bluetooth", "Solo si querés que Ruta se abra sola en el auto", Ruta.tienePerm(c, Manifest.permission.BLUETOOTH_CONNECT)) {
                Ruta.saltearAuto = true; permisos.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
            }
        }
        Tarjeta(p, Modifier.fillMaxWidth()) {
            Text("Si «Música, llamadas y mensajes» o la Accesibilidad aparecen grises o bloqueados: Ajustes del celu › Aplicaciones › Ruta › los tres puntitos ⋮ › «Permitir ajustes restringidos», y volvé a intentar.",
                color = p.suave, fontSize = 13.sp, lineHeight = 18.sp)
        }

        Titulo(p, "MAPA Y PANTALLA")
        Tarjeta(p, Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pildora(p, "Waze", mapa == Ruta.WAZE, Modifier.weight(1f)) { mapa = Ruta.WAZE; Ruta.setMapa(c, mapa) }
                Pildora(p, "Google Maps", mapa == Ruta.MAPS, Modifier.weight(1f)) { mapa = Ruta.MAPS; Ruta.setMapa(c, mapa) }
            }
        }
        Interruptor(p, "Mapa arriba, Ruta abajo", "Pantalla dividida: el mapa arriba y Ruta en la franja de abajo.", dividida) {
            dividida = it; Ruta.setDividida(c, it)
        }
        if (dividida) {
            Interruptor(p, "Dejar el mapa al tamaño elegido", "Ruta mueve sola la línea del medio (necesita el permiso de Accesibilidad).", auto75) {
                auto75 = it; Ruta.setAuto75(c, it)
            }
            if (auto75) Tarjeta(p, Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Tamaño del mapa", color = p.texto, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(65, 70, 75, 80).forEach { v ->
                            Pildora(p, "$v%", porc == v, Modifier.weight(1f)) { porc = v; Ruta.setPorcentaje(c, v) }
                        }
                    }
                }
            }
        }
        Interruptor(p, "Abrir el mapa solo", "Al empezar el viaje y al volver de otra app (por ejemplo WhatsApp).", wazeSolo) {
            wazeSolo = it; Ruta.setWazeSolo(c, it)
        }
        Interruptor(p, "Girar con el celu", "Si ponés el celu horizontal, Ruta pasa a la vista horizontal. Apagado: siempre vertical.", girar) {
            girar = it; Ruta.setGirar(c, it)
            (c as? android.app.Activity)?.requestedOrientation = Ruta.orientacion(c)
        }

        Titulo(p, "DESTINOS RÁPIDOS")
        Tarjeta(p, Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (destinos.isEmpty()) Text("Agregá los lugares a los que vas seguido. Un toque y el mapa arranca a navegar.", color = p.suave, fontSize = 13.sp, lineHeight = 18.sp)
                destinos.forEach { d ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Cuadradito(R.drawable.ic_pin, p.acento)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(d.nombre, color = p.texto, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Text(d.direccion, color = p.suave, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Redondo(R.drawable.ic_trash, p.boton, p.suave, 40.dp) { destinos = destinos - d; Ruta.setDestinos(c, destinos) }
                    }
                }
                if (destinos.size < 6) Boton("Agregar destino", p.boton, p.texto, Modifier.fillMaxWidth().height(48.dp), icono = R.drawable.ic_plus) { nuevoDestino = true }
            }
        }

        Titulo(p, "MENSAJES")
        Interruptor(p, "Leer WhatsApp en voz alta", "Durante el viaje te lee cada mensaje que llega. Para responder, tocá el micrófono.", voz) {
            voz = it; Ruta.setLeerVoz(c, it)
        }

        Titulo(p, "ÓRDENES POR VOZ")
        Tarjeta(p, Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Cuadradito(R.drawable.ic_mic, p.acento)
                    Spacer(Modifier.width(12.dp))
                    Text("Tocá el micrófono y decí, por ejemplo:", color = p.texto, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(2.dp))
                Voz.EJEMPLOS.forEach { Text(it, color = p.suave, fontSize = 14.sp) }
            }
        }

        Titulo(p, "DÓNDE ESTACIONÉ")
        Interruptor(p, "Recordar dónde dejé el auto", "Al terminar el viaje guarda el lugar. Después lo encontrás en «Mi auto», diciendo «¿Dónde estacioné?» o manteniendo apretado el ícono de Ruta.", recordar) {
            recordar = it; Ruta.setRecordarAuto(c, it)
            if (it && !Ruta.tienePerm(c, Manifest.permission.ACCESS_FINE_LOCATION)) {
                Ruta.saltearAuto = true; permisos.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }
        }
        Ruta.estacionado(c)?.let { e ->
            Tarjeta(p, Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Cuadradito(R.drawable.ic_car, Verde)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Último lugar guardado", color = p.texto, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(SimpleDateFormat("EEEE d 'a las' HH:mm", Locale("es", "AR")).format(Date(e.hora)).replaceFirstChar { it.uppercase() }, color = p.suave, fontSize = 13.sp)
                    }
                    Text("Ir", color = p.acento, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { Ruta.irAlAuto(c) }.padding(8.dp))
                }
            }
        }

        Titulo(p, "ABRIR SOLA EN EL AUTO")
        Tarjeta(p, Modifier.fillMaxWidth().clickable {
            if (Ruta.tienePerm(c, Manifest.permission.BLUETOOTH_CONNECT)) elegirBt = true
            else { Ruta.saltearAuto = true; permisos.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT)) }
        }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Bluetooth del auto", color = p.texto, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(bt.ifBlank { "Ninguno (la abre tu rutina de Samsung)" }, color = p.suave, fontSize = 13.sp)
                }
                Text("Elegir", color = p.acento, fontWeight = FontWeight.SemiBold)
            }
        }

        Titulo(p, "APARIENCIA")
        Tarjeta(p, Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Tema", color = p.texto, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pildora(p, "Automático", modo == "auto", Modifier.weight(1.3f)) { setModo("auto") }
                    Pildora(p, "Oscuro", modo == "oscuro", Modifier.weight(1f)) { setModo("oscuro") }
                    Pildora(p, "Claro", modo == "claro", Modifier.weight(1f)) { setModo("claro") }
                }
                Text("Automático: claro de día y oscuro cuando se pone el sol. De noche el fondo pasa a negro total para encandilar menos.",
                    color = p.suave, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Ruta v${BuildConfig.VERSION_NAME}", color = p.suave, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
    }

    if (nuevoDestino) {
        var nombre by remember { mutableStateOf("") }
        var dir by remember { mutableStateOf("") }
        Hoja(p, { nuevoDestino = false }) {
            Text("Nuevo destino", color = p.texto, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Campo(p, nombre, "Nombre (ej: Casa, Trabajo, Mamá)") { nombre = it }
            Campo(p, dir, "Dirección (ej: Av. Corrientes 1234, CABA)") { dir = it }
            Boton("Guardar", p.acento, Color.White, Modifier.fillMaxWidth().height(50.dp)) {
                if (nombre.isNotBlank() && dir.isNotBlank()) {
                    destinos = destinos + Destino(nombre.trim(), dir.trim()); Ruta.setDestinos(c, destinos); nuevoDestino = false
                }
            }
        }
    }

    if (elegirBt) {
        val lista = remember { runCatching { c.getSystemService(BluetoothManager::class.java).adapter.bondedDevices.toList() }.getOrDefault(emptyList()) }
        Hoja(p, { elegirBt = false }) {
            Text("Elegí el Bluetooth del auto", color = p.texto, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Opcion(p, "Ninguno") { Ruta.setBt(c, "", ""); bt = ""; elegirBt = false }
            if (lista.isEmpty()) Text("No hay equipos vinculados. Vinculá el auto desde el Bluetooth del celu.", color = p.suave, fontSize = 13.sp)
            lista.forEach { d ->
                val n = runCatching { d.name }.getOrNull() ?: d.address
                Opcion(p, n) { Ruta.setBt(c, d.address, n); bt = n; elegirBt = false }
            }
        }
    }
}

/** Hoja que sube desde abajo. */
@Composable
fun Hoja(p: Paleta, cerrar: () -> Unit, contenido: @Composable ColumnScope.() -> Unit) {
    val ver = remember { MutableTransitionState(false).apply { targetState = true } }
    var velo by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { velo = true }
    val fondo by animateFloatAsState(if (velo) .5f else 0f, tween(220), label = "velo")
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = fondo)).clickable(remember { MutableInteractionSource() }, null) { cerrar() },
        contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(ver, enter = slideInVertically(tween(300)) { it } + fadeIn(tween(200))) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().shadow(20.dp, RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)).background(p.tarjeta)
                .clickable(enabled = false) {}.imePadding().padding(18.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp), content = contenido)
        }
    }
}

@Composable
fun Campo(p: Paleta, valor: String, pista: String, cambiar: (String) -> Unit) {
    BasicTextField(valor, cambiar, singleLine = true,
        textStyle = TextStyle(color = p.texto, fontSize = 16.sp), cursorBrush = SolidColor(p.acento),
        decorationBox = { campo ->
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.boton).padding(16.dp)) {
                if (valor.isEmpty()) Text(pista, color = p.suave, fontSize = 16.sp)
                campo()
            }
        })
}

// ---------------- Piezas ----------------
@Composable
fun Tarjeta(p: Paleta, modifier: Modifier = Modifier, contenido: @Composable () -> Unit) {
    Box(modifier.shadow(8.dp, R24, ambientColor = Color.Black.copy(alpha = .25f))
        .clip(R24).background(p.tarjeta).border(1.dp, p.borde, R24).padding(16.dp)) { contenido() }
}

@Composable
fun Redondo(icono: Int, fondo: Color, tinte: Color, tam: Dp, degradado: Color? = null, accion: () -> Unit) {
    val hf = LocalHapticFeedback.current
    val bg = if (degradado != null) Modifier.background(Brush.linearGradient(listOf(fondo, degradado))) else Modifier.background(fondo)
    val pr = rememberPresion()
    Box(Modifier.size(tam).escala(pr).shadow(if (degradado != null) 10.dp else 6.dp, CircleShape).clip(CircleShape).then(bg)
        .toque(pr) { hf.performHapticFeedback(HapticFeedbackType.TextHandleMove); accion() }, contentAlignment = Alignment.Center) {
        Icon(painterResource(icono), null, tint = tinte, modifier = Modifier.size(tam * 0.42f))
    }
}

@Composable
fun Circulo(p: Paleta, icono: Int, texto: String, accion: () -> Unit) {
    val pr = rememberPresion()
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(62.dp).escala(pr).toque(pr) { accion() }) {
        Box(Modifier.size(56.dp).shadow(4.dp, CircleShape).clip(CircleShape).background(p.boton), contentAlignment = Alignment.Center) {
            Icon(painterResource(icono), null, tint = p.texto, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(5.dp))
        Text(texto, color = p.suave, fontSize = 12.sp)
    }
}

@Composable
fun Cuadradito(icono: Int, color: Color) {
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(color), contentAlignment = Alignment.Center) {
        Icon(painterResource(icono), null, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun Boton(texto: String, fondo: Color, color: Color, modifier: Modifier, icono: Int? = null, accion: () -> Unit) {
    val pr = rememberPresion()
    val hf = LocalHapticFeedback.current
    Row(modifier.escala(pr).shadow(5.dp, R18).clip(R18).background(fondo).toque(pr) { hf.performHapticFeedback(HapticFeedbackType.TextHandleMove); accion() },
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (icono != null) { Icon(painterResource(icono), null, tint = color, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(texto, color = color, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Titulo(p: Paleta, t: String) = Text(t, color = p.suave, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.padding(top = 10.dp, start = 4.dp))

/**
 * V3.6 «Prender con un botón»: al empezar el viaje, si la Accesibilidad está apagada (Ruta la apaga al terminar
 * para que las apps del banco no la vean), se ofrece prenderla. «Prender» lleva directo al interruptor y,
 * al prenderlo, Ruta vuelve sola y abre Waze al 75%. «Ahora no» abre Waze igual, sin acomodar la línea.
 */
@Composable
fun PrenderAcc(p: Paleta, refresco: Int) {
    val c = LocalContext.current
    val manejando by Ruta.manejando.collectAsState()
    val sinAcc by Ruta.sinAcc.collectAsState()
    val falta = remember(refresco, manejando, sinAcc) { manejando && !sinAcc && Ruta.faltaAcc(c) }
    AnimatedVisibility(falta, enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 6 },
        exit = fadeOut(tween(180))) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .45f)).clickable(remember { MutableInteractionSource() }, null) {}, contentAlignment = Alignment.Center) {
            Column(Modifier.padding(20.dp).widthIn(max = 520.dp).fillMaxWidth().shadow(20.dp, R24).clip(R24).background(p.tarjeta)
                .border(1.dp, p.borde, R24).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Cuadradito(R.drawable.ic_split, p.acento)
                    Spacer(Modifier.width(12.dp))
                    Text("¿Dejo Waze al ${Ruta.porcentaje(c)}%?", color = p.texto, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                Text("Tocá Prender, prendé «Ruta: Waze al 75%» y aceptá. Ruta vuelve sola y acomoda Waze. Al terminar el viaje se apaga sola, así el banco no la ve.",
                    color = p.suave, fontSize = 14.sp, lineHeight = 19.sp)
                Boton("Prender", p.acento, Color.White, Modifier.fillMaxWidth().height(56.dp), icono = R.drawable.ic_check) {
                    val act = c as? android.app.Activity
                    val km = c.getSystemService(android.app.KeyguardManager::class.java)
                    if (act != null && km != null && km.isKeyguardLocked) runCatching {
                        km.requestDismissKeyguard(act, object : android.app.KeyguardManager.KeyguardDismissCallback() {
                            override fun onDismissSucceeded() { Ruta.abrirInterruptor(c) }
                        })
                    }.onFailure { Ruta.abrirInterruptor(c) } else Ruta.abrirInterruptor(c)
                }
                Boton("Ahora no", p.boton, p.texto, Modifier.fillMaxWidth().height(52.dp)) {
                    Ruta.sinAcc.value = true
                    // Abre Waze como siempre (si el celu está bloqueado, primero pide desbloquearlo)
                    (c as? MainActivity)?.autoMapa()
                }
            }
        }
    }
}

@Composable
fun Permiso(p: Paleta, t: String, sub: String, ok: Boolean, accion: () -> Unit) {
    Tarjeta(p, Modifier.fillMaxWidth().clickable(enabled = !ok) { accion() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp).clip(CircleShape).background(if (ok) Verde else Ambar.copy(alpha = .2f)), contentAlignment = Alignment.Center) {
                Icon(painterResource(if (ok) R.drawable.ic_check else R.drawable.ic_alert), null,
                    tint = if (ok) Color.White else Ambar, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(t, color = p.texto, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(sub, color = p.suave, fontSize = 13.sp, lineHeight = 17.sp)
            }
            if (!ok) Text("Dar", color = p.acento, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun Interruptor(p: Paleta, t: String, sub: String, v: Boolean, cambiar: (Boolean) -> Unit) {
    Tarjeta(p, Modifier.fillMaxWidth().clickable { cambiar(!v) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t, color = p.texto, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(sub, color = p.suave, fontSize = 13.sp, lineHeight = 17.sp)
            }
            Spacer(Modifier.width(10.dp))
            Switch(v, cambiar, colors = SwitchDefaults.colors(checkedTrackColor = p.acento))
        }
    }
}

@Composable
fun Pildora(p: Paleta, t: String, activo: Boolean, modifier: Modifier, accion: () -> Unit) {
    val bg = if (activo) Modifier.shadow(6.dp, RoundedCornerShape(23.dp)).background(Brush.linearGradient(listOf(p.acento, p.acento2)), RoundedCornerShape(23.dp))
        else Modifier.background(p.boton, RoundedCornerShape(23.dp))
    val pr = rememberPresion()
    Box(modifier.height(46.dp).escala(pr).then(bg).clip(RoundedCornerShape(23.dp)).toque(pr) { accion() }, contentAlignment = Alignment.Center) {
        Text(t, color = if (activo) Color.White else p.texto, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Opcion(p: Paleta, t: String, accion: () -> Unit) {
    val pr = rememberPresion()
    Box(Modifier.fillMaxWidth().escala(pr).clip(RoundedCornerShape(14.dp)).background(p.boton).toque(pr) { accion() }.padding(16.dp)) {
        Text(t, color = p.texto, fontSize = 16.sp)
    }
}

@Composable
fun Confirmar(p: Paleta, texto: String, si: String, no: () -> Unit, colorSi: Color = Rojo, ok: () -> Unit) {
    val ver = remember { MutableTransitionState(false).apply { targetState = true } }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .5f)).clickable(remember { MutableInteractionSource() }, null) { no() },
        contentAlignment = Alignment.Center) {
        AnimatedVisibility(ver, enter = fadeIn(tween(180)) + androidx.compose.animation.scaleIn(tween(220), initialScale = .92f)) {
        Column(Modifier.padding(28.dp).widthIn(max = 520.dp).shadow(20.dp, R24).clip(R24).background(p.tarjeta).clickable(enabled = false) {}.padding(20.dp)) {
            Text(texto, color = p.texto, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Boton("Cancelar", p.boton, p.texto, Modifier.weight(1f).height(48.dp), accion = no)
                Boton(si, colorSi, Color.White, Modifier.weight(1f).height(48.dp), accion = ok)
            }
        }
        }
    }
}
