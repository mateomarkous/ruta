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
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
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
val Verde = Color(0xFF30A46C)
val Rojo = Color(0xFFE5484D)
val Ambar = Color(0xFFF5A524)

private val R24 = RoundedCornerShape(24.dp)
private val R18 = RoundedCornerShape(18.dp)

class MainActivity : ComponentActivity() {
    private val refresco = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Cuando se arma la pantalla dividida, se le pide al Divisor que deje Waze al 75%
        addOnMultiWindowModeChangedListener { info ->
            Ruta.enDividida.value = info.isInMultiWindowMode
            if (info.isInMultiWindowMode && Ruta.dividida(this)) Ruta.ajustar.value = SystemClock.elapsedRealtime()
        }
        setContent { App(refresco.intValue) }
    }

    override fun onResume() {
        super.onResume()
        Ruta.enApp.value = true
        Ruta.manejando.value = true
        Ruta.enDividida.value = isInMultiWindowMode
        // Vuelve a conectar el lector de música/llamadas/mensajes (al terminar el viaje se desconecta solo)
        if (Ruta.tieneNotif(this)) runCatching { android.service.notification.NotificationListenerService.requestRebind(Ruta.escucha(this)) }
        refresco.intValue++ // vuelve a mirar los permisos al volver de Ajustes
        autoMapa()
    }

    override fun onPause() { super.onPause(); Ruta.enApp.value = false }

    /**
     * Abre Waze solo: al empezar el viaje, y (con pantalla dividida) cada vez que Ruta vuelve a ocupar toda la pantalla,
     * por ejemplo después de ir a WhatsApp. Así no hay que volver a abrir Waze ni acomodarlo al 75%.
     */
    private fun autoMapa() {
        val saltear = Ruta.saltearAuto; Ruta.saltearAuto = false
        if (saltear || !Ruta.wazeSolo(this) || isInMultiWindowMode) return
        if (!Ruta.dividida(this) && Ruta.mapaAbierto) return
        if (SystemClock.elapsedRealtime() - Ruta.ultimoAuto < 6_000) return
        window.decorView.postDelayed({
            if (Ruta.enApp.value && !isInMultiWindowMode && !Ruta.pausaAuto && !isFinishing) {
                Ruta.ultimoAuto = SystemClock.elapsedRealtime()
                Ruta.abrirMapa(this)
            }
        }, 700)
    }
}

@Composable
fun App(refresco: Int) {
    val c = LocalContext.current
    var claro by remember { mutableStateOf(Ruta.claro(c)) }
    val p = if (claro) Claro else Oscuro
    var ajustes by remember { mutableStateOf(false) }
    val llamada by Ruta.llamada.collectAsState()
    DisposableEffect(ajustes) { Ruta.pausaAuto = ajustes; onDispose { Ruta.pausaAuto = false } }

    Box(Modifier.fillMaxSize().background(p.fondo).systemBarsPadding()) {
        if (ajustes) Ajustes(p, refresco, claro, { claro = it; Ruta.setClaro(c, it) }) { ajustes = false }
        else Inicio(p, refresco) { ajustes = true }
        Dialogo.value?.invoke()
        llamada?.let { PantallaLlamada(p, it) }
    }
}

// ---------------- Inicio (se adapta al tamaño: pantalla completa, mitad o franja chica) ----------------
@Composable
fun Inicio(p: Paleta, refresco: Int, abrirAjustes: () -> Unit) {
    val c = LocalContext.current
    val faltan = remember(refresco) { !Ruta.tieneNotif(c) || !Ruta.tieneSuperponer(c) || !Ruta.tieneLlamadas(c) ||
        (Ruta.dividida(c) && Ruta.auto75(c) && !Ruta.tieneAccesibilidad(c)) }
    var verMensajes by remember { mutableStateOf(false) }
    val pedido by Ruta.abrirMensajes.collectAsState()
    LaunchedEffect(pedido) { if (pedido) { verMensajes = true; Ruta.abrirMensajes.value = false } }
    DisposableEffect(verMensajes) { if (verMensajes) Ruta.pausaAuto = true; onDispose { Ruta.pausaAuto = false } }
    val terminar = { Ruta.terminar(); (c as? ComponentActivity)?.finishAndRemoveTask(); Unit }
    val cerrarMensajes = {
        verMensajes = false
        // Si se vino a responder desde Waze, vuelve a dejar Waze al lado
        if (Ruta.dividida(c) && !Ruta.enDividida.value && Ruta.wazeSolo(c) && Ruta.manejando.value) Ruta.abrirMapa(c)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val alto = maxHeight
        when {
            alto < 330.dp -> Compacto(p, { verMensajes = true }, terminar)
            alto < 620.dp -> Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BarraChica(p, abrirAjustes, { verMensajes = true }, terminar)
                Destinos(p, abrirAjustes)
                Musica(p, Modifier.weight(1f))
                Llamadas(p)
            }
            else -> Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Encabezado(p, abrirAjustes) { verMensajes = true }
                if (faltan) Tarjeta(p, Modifier.fillMaxWidth().clickable { abrirAjustes() }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Cuadradito(R.drawable.ic_gear, Ambar)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Faltan permisos", color = p.texto, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            Text("Tocá acá para darlos (una sola vez)", color = p.suave, fontSize = 13.sp)
                        }
                    }
                }
                Mapa(p)
                Destinos(p, abrirAjustes)
                Musica(p, Modifier.weight(1f), fuentes = true)
                Llamadas(p)
                Boton("Terminar viaje", p.tarjeta, Rojo, Modifier.fillMaxWidth().height(54.dp), icono = R.drawable.ic_flag) { terminar() }
            }
        }
        AvisoMensaje(p) { verMensajes = true }
        if (verMensajes) Mensajes(p, cerrarMensajes)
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
            favs.take(3).forEach { f -> Inicial(f.nombre, 44.dp) { Ruta.llamar(c, f.numero) } }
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
    }
}

fun mostrarAviso(c: android.content.Context, t: String) = android.widget.Toast.makeText(c, t, android.widget.Toast.LENGTH_SHORT).show()

@Composable
fun Chip(p: Paleta, icono: Int, texto: String, accion: () -> Unit) {
    val hf = LocalHapticFeedback.current
    Row(Modifier.height(44.dp).shadow(4.dp, RoundedCornerShape(50)).clip(RoundedCornerShape(50)).background(p.tarjeta)
        .border(1.dp, p.borde, RoundedCornerShape(50))
        .clickable { hf.performHapticFeedback(HapticFeedbackType.TextHandleMove); accion() }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icono), null, tint = p.acento, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(texto, color = p.texto, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Aviso arriba cuando entra un WhatsApp (dentro de Ruta). Se va solo a los 10 segundos. */
@Composable
fun AvisoMensaje(p: Paleta, abrir: () -> Unit) {
    val m by Ruta.nuevo.collectAsState()
    val actual = m ?: return
    LaunchedEffect(actual) { delay(10_000); if (Ruta.nuevo.value == actual) Ruta.nuevo.value = null }
    Box(Modifier.fillMaxWidth().padding(12.dp)) {
        Row(Modifier.fillMaxWidth().shadow(16.dp, R24).clip(R24).background(p.tarjeta).border(1.dp, p.borde, R24)
            .clickable { Ruta.nuevo.value = null; abrir() }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Cuadradito(R.drawable.ic_chat, Verde)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(actual.quien, color = p.texto, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(actual.texto, color = p.suave, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Redondo(R.drawable.ic_mic, Verde, Color.White, 48.dp) { Ruta.nuevo.value = null; Ruta.responderA.value = actual.clave; abrir() }
        }
    }
}

val RespuestasRapidas = listOf("Estoy manejando, te escribo después 🚗", "Ya llego", "Ok 👍", "Te llamo en un rato")

/** Mensajes de WhatsApp: ver, responder (rápidas o dictando), marcar leído. */
@Composable
fun Mensajes(p: Paleta, cerrar: () -> Unit) {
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

    Box(Modifier.fillMaxSize().background(p.fondo)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Mensajes", color = p.texto, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Redondo(R.drawable.ic_close, p.tarjeta, p.suave, 46.dp) { cerrar() }
            }
            if (aviso.isNotBlank()) Text(aviso, color = Verde, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            if (lista.isEmpty()) Tarjeta(p, Modifier.fillMaxWidth()) {
                Text("No hay mensajes nuevos de WhatsApp mientras manejás.", color = p.suave, fontSize = 15.sp)
            }
            lista.forEach { m ->
                Tarjeta(p, Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(38.dp).clip(CircleShape).background(Verde.copy(alpha = .18f)), contentAlignment = Alignment.Center) {
                                Text(iniciales(m.quien), color = Verde, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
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
                        } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (m.responder != null) Boton("Responder", Verde, Color.White, Modifier.weight(1f).height(50.dp), icono = R.drawable.ic_mic) {
                                abierto = m; dictado = ""; empezarDictado()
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
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(hora, color = p.texto, fontSize = 48.sp, fontWeight = FontWeight.Bold, lineHeight = 50.sp)
            Text(fecha, color = p.suave, fontSize = 14.sp)
            Spacer(Modifier.height(6.dp))
            Llegada(p)
        }
        BotonMensajes(p, 50.dp, abrirMensajes)
        Spacer(Modifier.width(10.dp))
        Redondo(R.drawable.ic_gear, p.tarjeta, p.suave, 50.dp) { abrirAjustes() }
    }
}

@Composable
fun Mapa(p: Paleta) {
    val c = LocalContext.current
    val principal = Ruta.mapa(c)
    val nombre = if (principal == Ruta.WAZE) "Waze" else "Google Maps"
    val otro = if (principal == Ruta.WAZE) Ruta.MAPS else Ruta.WAZE
    val sub = if (Ruta.dividida(c)) "Arriba, al ${Ruta.porcentaje(c)}% de la pantalla" else "La barra de Ruta queda flotando"
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f).height(96.dp).shadow(12.dp, R24).clip(R24)
            .background(Brush.linearGradient(listOf(p.acento, p.acento2))).clickable { Ruta.abrirMapa(c) }.padding(18.dp)) {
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
        Box(Modifier.width(84.dp).height(96.dp).shadow(6.dp, R24).clip(R24).background(p.tarjeta).border(1.dp, p.borde, R24)
            .clickable { Ruta.abrirMapa(c, otro) }, contentAlignment = Alignment.Center) {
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
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(62.dp)
                    .combinedClickable(onClick = { Ruta.llamar(c, f.numero) },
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
    var m = Modifier.size(tam).shadow(5.dp, CircleShape).clip(CircleShape)
        .background(Brush.linearGradient(listOf(Color(0xFF3CB97C), Verde)))
    if (accion != null) m = m.clickable { accion() }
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
    Box(Modifier.fillMaxSize().background(p.fondo.copy(alpha = .97f)).clickable(enabled = false) {}.padding(24.dp)) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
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

// ---------------- Ajustes ----------------
@SuppressLint("MissingPermission")
@Composable
fun Ajustes(p: Paleta, refresco: Int, claro: Boolean, setClaro: (Boolean) -> Unit, cerrar: () -> Unit) {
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
    BackHandler { if (nuevoDestino) nuevoDestino = false else if (elegirBt) elegirBt = false else cerrar() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
            Permiso(p, "Waze al ${porc}% solo (Accesibilidad)", "En Accesibilidad › Apps instaladas › «Ruta: Waze al 75%» › prender", Ruta.tieneAccesibilidad(c)) {
                Ruta.saltearAuto = true; c.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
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
        Interruptor(p, "Tema claro", "Apagado = tema oscuro (recomendado de noche)", claro, setClaro)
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
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .5f)).clickable { cerrar() }, contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)).background(p.tarjeta)
            .clickable(enabled = false) {}.imePadding().padding(18.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp), content = contenido)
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
    Box(Modifier.size(tam).shadow(if (degradado != null) 10.dp else 6.dp, CircleShape).clip(CircleShape).then(bg)
        .clickable { hf.performHapticFeedback(HapticFeedbackType.TextHandleMove); accion() }, contentAlignment = Alignment.Center) {
        Icon(painterResource(icono), null, tint = tinte, modifier = Modifier.size(tam * 0.42f))
    }
}

@Composable
fun Circulo(p: Paleta, icono: Int, texto: String, accion: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(62.dp).clickable { accion() }) {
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
    Row(modifier.shadow(5.dp, R18).clip(R18).background(fondo).clickable { accion() },
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (icono != null) { Icon(painterResource(icono), null, tint = color, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(texto, color = color, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Titulo(p: Paleta, t: String) = Text(t, color = p.suave, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.padding(top = 10.dp, start = 4.dp))

@Composable
fun Permiso(p: Paleta, t: String, sub: String, ok: Boolean, accion: () -> Unit) {
    Tarjeta(p, Modifier.fillMaxWidth().clickable(enabled = !ok) { accion() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(if (ok) Verde else Ambar.copy(alpha = .2f)), contentAlignment = Alignment.Center) {
                Text(if (ok) "✓" else "!", color = if (ok) Color.White else Ambar, fontWeight = FontWeight.Bold)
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
    Box(modifier.height(46.dp).then(bg).clip(RoundedCornerShape(23.dp)).clickable { accion() }, contentAlignment = Alignment.Center) {
        Text(t, color = if (activo) Color.White else p.texto, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Opcion(p: Paleta, t: String, accion: () -> Unit) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.boton).clickable { accion() }.padding(16.dp)) {
        Text(t, color = p.texto, fontSize = 16.sp)
    }
}

@Composable
fun Confirmar(p: Paleta, texto: String, si: String, no: () -> Unit, ok: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .5f)).clickable { no() }, contentAlignment = Alignment.Center) {
        Column(Modifier.padding(28.dp).clip(R24).background(p.tarjeta).clickable(enabled = false) {}.padding(20.dp)) {
            Text(texto, color = p.texto, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Boton("Cancelar", p.boton, p.texto, Modifier.weight(1f).height(48.dp), accion = no)
                Boton(si, Rojo, Color.White, Modifier.weight(1f).height(48.dp), accion = ok)
            }
        }
    }
}
