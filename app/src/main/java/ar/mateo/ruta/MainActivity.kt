package ar.mateo.ruta

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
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
data class Paleta(val fondo: Color, val tarjeta: Color, val boton: Color, val texto: Color, val suave: Color, val acento: Color)
val Oscuro = Paleta(Color(0xFF0B0C0F), Color(0xFF16181D), Color(0xFF242832), Color.White, Color(0xFF9AA3B5), Color(0xFF6E8BFF))
val Claro = Paleta(Color(0xFFF2F3F6), Color.White, Color(0xFFE8EAF0), Color(0xFF14161B), Color(0xFF6B7385), Color(0xFF4B6BFF))
val Verde = Color(0xFF30A46C)
val Rojo = Color(0xFFE5484D)

class MainActivity : ComponentActivity() {
    private val refresco = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { App(refresco.intValue) }
    }

    override fun onResume() {
        super.onResume()
        Ruta.enApp.value = true
        Ruta.manejando.value = true
        // Vuelve a conectar el lector de música/llamadas/mensajes (al terminar el viaje se desconecta solo)
        if (Ruta.tieneNotif(this)) runCatching { android.service.notification.NotificationListenerService.requestRebind(Ruta.escucha(this)) }
        refresco.intValue++ // vuelve a mirar los permisos al volver de Ajustes
    }

    override fun onPause() { super.onPause(); Ruta.enApp.value = false }
}

@Composable
fun App(refresco: Int) {
    val c = LocalContext.current
    var claro by remember { mutableStateOf(Ruta.claro(c)) }
    val p = if (claro) Claro else Oscuro
    var ajustes by remember { mutableStateOf(false) }
    val llamada by Ruta.llamada.collectAsState()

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
    val faltan = remember(refresco) { !Ruta.tieneNotif(c) || !Ruta.tieneSuperponer(c) || !Ruta.tieneLlamadas(c) }
    var verMensajes by remember { mutableStateOf(false) }
    val pedido by Ruta.abrirMensajes.collectAsState()
    LaunchedEffect(pedido) { if (pedido) { verMensajes = true; Ruta.abrirMensajes.value = false } }
    val terminar = { Ruta.terminar(); (c as? ComponentActivity)?.finishAndRemoveTask(); Unit }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val alto = maxHeight
        when {
            alto < 330.dp -> Compacto(p, { verMensajes = true }, terminar)
            alto < 620.dp -> Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BarraChica(p, abrirAjustes, { verMensajes = true }, terminar)
                Musica(p, Modifier.weight(1f))
                Llamadas(p)
            }
            else -> Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Encabezado(p, abrirAjustes) { verMensajes = true }
                if (faltan) Tarjeta(p, Modifier.clickable { abrirAjustes() }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Cuadradito(R.drawable.ic_gear, Color(0xFFF5A524))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Faltan permisos", color = p.texto, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            Text("Tocá acá para darlos (una sola vez)", color = p.suave, fontSize = 13.sp)
                        }
                    }
                }
                Mapa(p)
                Musica(p, Modifier.weight(1f))
                Llamadas(p)
                Boton("Terminar viaje", p.boton, p.texto, Modifier.fillMaxWidth().height(54.dp)) { terminar() }
            }
        }
        AvisoMensaje(p) { verMensajes = true }
        if (verMensajes) Mensajes(p) { verMensajes = false }
    }
}

/** Franja chica (pantalla dividida con Waze grande): solo lo esencial, en dos filas. */
@Composable
fun Compacto(p: Paleta, abrirMensajes: () -> Unit, terminar: () -> Unit) {
    val c = LocalContext.current
    val t by Ruta.tema.collectAsState()
    val favs = remember { Ruta.favoritos(c) }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(p.boton), contentAlignment = Alignment.Center) {
                val tapa = t?.tapa
                if (tapa != null) Image(tapa.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(painterResource(R.drawable.ic_music), null, tint = p.suave, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(t?.titulo?.ifBlank { null } ?: "Nada sonando", color = p.texto, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t?.artista.orEmpty(), color = p.suave, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Redondo(R.drawable.ic_prev, p.boton, p.texto, 46.dp) { Ruta.anterior() }
            Spacer(Modifier.width(8.dp))
            Redondo(if (t?.sonando == true) R.drawable.ic_pause else R.drawable.ic_play, p.acento, Color.White, 54.dp) { Ruta.playPausa(c) }
            Spacer(Modifier.width(8.dp))
            Redondo(R.drawable.ic_next, p.boton, p.texto, 46.dp) { Ruta.siguiente() }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            favs.take(3).forEach { f ->
                Box(Modifier.size(44.dp).shadow(3.dp, CircleShape).clip(CircleShape).background(Verde).clickable { Ruta.llamar(c, f.numero) }, contentAlignment = Alignment.Center) {
                    Text(iniciales(f.nombre), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
            Redondo(R.drawable.ic_dial, p.boton, p.texto, 44.dp) { Ruta.teclado(c) }
            BotonMensajes(p, 44.dp, abrirMensajes)
            Redondo(R.drawable.ic_flag, p.boton, p.texto, 44.dp) { terminar() }
        }
    }
}

/** Encabezado de la vista media: hora chica + mensajes + terminar + ajustes. */
@Composable
fun BarraChica(p: Paleta, abrirAjustes: () -> Unit, abrirMensajes: () -> Unit, terminar: () -> Unit) {
    var ahora by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { ahora = Date(); delay(10_000) } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(SimpleDateFormat("HH:mm", Locale("es", "AR")).format(ahora), color = p.texto, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        BotonMensajes(p, 44.dp, abrirMensajes)
        Spacer(Modifier.width(8.dp))
        Redondo(R.drawable.ic_flag, p.boton, p.texto, 44.dp) { terminar() }
        Spacer(Modifier.width(8.dp))
        Redondo(R.drawable.ic_gear, p.boton, p.suave, 44.dp) { abrirAjustes() }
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

/** Aviso arriba cuando entra un WhatsApp (dentro de Ruta). Se va solo a los 10 segundos. */
@Composable
fun AvisoMensaje(p: Paleta, abrir: () -> Unit) {
    val m by Ruta.nuevo.collectAsState()
    val actual = m ?: return
    LaunchedEffect(actual) { delay(10_000); if (Ruta.nuevo.value == actual) Ruta.nuevo.value = null }
    Box(Modifier.fillMaxWidth().padding(12.dp)) {
        Row(Modifier.fillMaxWidth().shadow(12.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp)).background(p.tarjeta)
            .clickable { Ruta.nuevo.value = null; abrir() }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Cuadradito(R.drawable.ic_chat, Verde)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(actual.quien, color = p.texto, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(actual.texto, color = p.suave, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Redondo(R.drawable.ic_reply, Verde, Color.White, 46.dp) { Ruta.nuevo.value = null; abrir() }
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
    androidx.activity.compose.BackHandler { if (abierto != null) { abierto = null; dictado = "" } else cerrar() }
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
                            Text(m.quien, color = p.texto, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(SimpleDateFormat("HH:mm", Locale("es", "AR")).format(Date(m.hora)), color = p.suave, fontSize = 13.sp)
                        }
                        Text(m.texto, color = p.texto, fontSize = 16.sp, lineHeight = 21.sp)
                        if (abierto == m) {
                            if (dictado.isNotBlank()) {
                                Text("«$dictado»", color = p.acento, fontSize = 16.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Boton("Otra vez", p.boton, p.texto, Modifier.weight(1f).height(50.dp)) { dictado = "" }
                                    Boton("Enviar", Verde, Color.White, Modifier.weight(1f).height(50.dp)) { enviar(m, dictado) }
                                }
                            } else {
                                RespuestasRapidas.forEach { r -> Opcion(p, r) { enviar(m, r) } }
                                Boton("Dictar respuesta", p.acento, Color.White, Modifier.fillMaxWidth().height(52.dp)) {
                                    runCatching {
                                        dictar.launch(Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "es-AR"))
                                    }
                                }
                            }
                        } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (m.responder != null) Boton("Responder", Verde, Color.White, Modifier.weight(1f).height(50.dp)) { abierto = m; dictado = "" }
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
    var ahora by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { ahora = Date(); delay(10_000) } }
    val hora = SimpleDateFormat("HH:mm", Locale("es", "AR")).format(ahora)
    val fecha = SimpleDateFormat("EEEE d 'de' MMMM", Locale("es", "AR")).format(ahora).replaceFirstChar { it.uppercase() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(hora, color = p.texto, fontSize = 44.sp, fontWeight = FontWeight.Bold, lineHeight = 46.sp)
            Text(fecha, color = p.suave, fontSize = 14.sp)
        }
        BotonMensajes(p, 48.dp, abrirMensajes)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.size(48.dp).shadow(4.dp, CircleShape).clip(CircleShape).background(p.tarjeta).clickable { abrirAjustes() },
            contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_gear), "Ajustes", tint = p.suave, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
fun Mapa(p: Paleta) {
    val c = LocalContext.current
    val principal = Ruta.mapa(c)
    val nombre = if (principal == Ruta.WAZE) "Waze" else "Google Maps"
    val otro = if (principal == Ruta.WAZE) Ruta.MAPS else Ruta.WAZE
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f).height(92.dp).shadow(8.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp))
            .background(p.acento).clickable { Ruta.abrirMapa(c) }.padding(18.dp)) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_nav), null, tint = Color.White, modifier = Modifier.size(34.dp))
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("Abrir $nombre", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text("La barra de Ruta queda flotando", color = Color.White.copy(alpha = .8f), fontSize = 13.sp)
                }
            }
        }
        Box(Modifier.width(84.dp).height(92.dp).shadow(4.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp))
            .background(p.tarjeta).clickable { Ruta.abrirMapa(c, otro) }, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(painterResource(R.drawable.ic_nav), null, tint = p.suave, modifier = Modifier.size(24.dp))
                Spacer(Modifier.height(4.dp))
                Text(if (otro == Ruta.WAZE) "Waze" else "Maps", color = p.suave, fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun Musica(p: Paleta, modifier: Modifier) {
    val c = LocalContext.current
    val t by Ruta.tema.collectAsState()
    Tarjeta(p, modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { t?.app?.let { Ruta.abrirApp(c, it) } ?: Ruta.abrirMusica(c) }) {
                Box(Modifier.size(76.dp).clip(RoundedCornerShape(16.dp)).background(p.boton), contentAlignment = Alignment.Center) {
                    val tapa = t?.tapa
                    if (tapa != null) Image(tapa.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Icon(painterResource(R.drawable.ic_music), null, tint = p.suave, modifier = Modifier.size(32.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(t?.titulo?.ifBlank { null } ?: "Nada sonando", color = p.texto, fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(t?.artista?.ifBlank { null } ?: if (t == null) "Tocá play para abrir tu música" else "",
                        color = p.suave, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                Redondo(R.drawable.ic_prev, p.boton, p.texto, 64.dp) { Ruta.anterior() }
                Redondo(if (t?.sonando == true) R.drawable.ic_pause else R.drawable.ic_play, p.acento, Color.White, 84.dp) { Ruta.playPausa(c) }
                Redondo(R.drawable.ic_next, p.boton, p.texto, 64.dp) { Ruta.siguiente() }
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
                    Box(Modifier.size(56.dp).shadow(3.dp, CircleShape).clip(CircleShape).background(Verde.copy(alpha = .9f)), contentAlignment = Alignment.Center) {
                        Text(iniciales(f.nombre), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(f.nombre.substringBefore(" "), color = p.suave, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (favs.size < 4) Circulo(p, R.drawable.ic_plus, "Agregar") {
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

/** Ventanita que se muestra arriba de toda la pantalla. */
val Dialogo = mutableStateOf<(@Composable () -> Unit)?>(null)

fun iniciales(n: String) = n.split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifBlank { "?" }

// ---------------- Llamada entrante (pantalla completa) ----------------
@Composable
fun PantallaLlamada(p: Paleta, l: Llamada) {
    val c = LocalContext.current
    Box(Modifier.fillMaxSize().background(p.fondo.copy(alpha = .97f)).clickable(enabled = false) {}.padding(24.dp)) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(if (l.entrante) "Te está llamando" else "En llamada", color = p.suave, fontSize = 18.sp)
            Spacer(Modifier.height(10.dp))
            Text(l.nombre, color = p.texto, fontSize = 38.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2)
            Spacer(Modifier.height(70.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(56.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Redondo(R.drawable.ic_end, Rojo, Color.White, 96.dp) { Ruta.cortar(c) }
                    Spacer(Modifier.height(8.dp)); Text("Cortar", color = p.suave, fontSize = 15.sp)
                }
                if (l.entrante) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Redondo(R.drawable.ic_call, Verde, Color.White, 96.dp) { Ruta.atender(c) }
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
    var bt by remember { mutableStateOf(Ruta.btNombre(c)) }
    var elegirBt by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler { cerrar() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Ajustes", color = p.texto, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Box(Modifier.size(48.dp).shadow(4.dp, CircleShape).clip(CircleShape).background(p.tarjeta).clickable { cerrar() }, contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_close), "Cerrar", tint = p.suave, modifier = Modifier.size(22.dp))
            }
        }

        Titulo(p, "Permisos (una sola vez)")
        key(k) {
            Permiso(p, "Música y llamadas", "Para ver qué suena y quién llama", Ruta.tieneNotif(c)) {
                c.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
            Permiso(p, "Mostrar sobre otras apps", "Para la barra flotante arriba de Waze", Ruta.tieneSuperponer(c)) {
                c.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + c.packageName)))
            }
            Permiso(p, "Llamar y atender", "Para los favoritos y el botón Atender", Ruta.tieneLlamadas(c)) {
                permisos.launch(arrayOf(Manifest.permission.CALL_PHONE, Manifest.permission.ANSWER_PHONE_CALLS))
            }
            Permiso(p, "Bluetooth", "Solo si querés que Ruta se abra sola en el auto", Ruta.tienePerm(c, Manifest.permission.BLUETOOTH_CONNECT)) {
                permisos.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
            }
        }
        Tarjeta(p, Modifier.fillMaxWidth()) {
            Text("Si «Música y llamadas» aparece gris o bloqueado: andá a Ajustes del celu › Aplicaciones › Ruta › los tres puntitos ⋮ › «Permitir ajustes restringidos», y volvé a intentar.",
                color = p.suave, fontSize = 13.sp, lineHeight = 18.sp)
        }

        Titulo(p, "Mapa")
        Tarjeta(p, Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pildora(p, "Waze", mapa == Ruta.WAZE, Modifier.weight(1f)) { mapa = Ruta.WAZE; Ruta.setMapa(c, mapa) }
                Pildora(p, "Google Maps", mapa == Ruta.MAPS, Modifier.weight(1f)) { mapa = Ruta.MAPS; Ruta.setMapa(c, mapa) }
            }
        }
        Interruptor(p, "Pantalla dividida (prueba)", "Intenta abrir el mapa al lado de Ruta. Si en tu celu no anda, dejalo apagado y usá la barra flotante.", dividida) {
            dividida = it; Ruta.setDividida(c, it)
        }

        Titulo(p, "Abrir sola en el auto")
        Tarjeta(p, Modifier.fillMaxWidth().clickable {
            if (Ruta.tienePerm(c, Manifest.permission.BLUETOOTH_CONNECT)) elegirBt = true
            else permisos.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
        }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Bluetooth del auto", color = p.texto, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(bt.ifBlank { "Ninguno (se abre a mano)" }, color = p.suave, fontSize = 13.sp)
                }
                Text("Elegir", color = p.acento, fontWeight = FontWeight.SemiBold)
            }
        }

        Titulo(p, "Apariencia")
        Interruptor(p, "Tema claro", "Apagado = tema oscuro (recomendado de noche)", claro, setClaro)
        Spacer(Modifier.height(10.dp))
        Text("Ruta v${BuildConfig.VERSION_NAME}", color = p.suave, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
    }

    if (elegirBt) {
        val lista = remember { runCatching { c.getSystemService(BluetoothManager::class.java).adapter.bondedDevices.toList() }.getOrDefault(emptyList()) }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .5f)).clickable { elegirBt = false }, contentAlignment = Alignment.BottomCenter) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(p.tarjeta)
                .clickable(enabled = false) {}.padding(18.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
}

// ---------------- Piezas ----------------
@Composable
fun Tarjeta(p: Paleta, modifier: Modifier = Modifier, contenido: @Composable () -> Unit) {
    Box(modifier.shadow(6.dp, RoundedCornerShape(20.dp), ambientColor = Color.Black.copy(alpha = .25f))
        .clip(RoundedCornerShape(20.dp)).background(p.tarjeta).padding(16.dp)) { contenido() }
}

@Composable
fun Redondo(icono: Int, fondo: Color, tinte: Color, tam: Dp, accion: () -> Unit) {
    val hf = LocalHapticFeedback.current
    Box(Modifier.size(tam).shadow(6.dp, CircleShape).clip(CircleShape).background(fondo)
        .clickable { hf.performHapticFeedback(HapticFeedbackType.TextHandleMove); accion() }, contentAlignment = Alignment.Center) {
        Icon(painterResource(icono), null, tint = tinte, modifier = Modifier.size(tam * 0.42f))
    }
}

@Composable
fun Circulo(p: Paleta, icono: Int, texto: String, accion: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(62.dp).clickable { accion() }) {
        Box(Modifier.size(56.dp).shadow(3.dp, CircleShape).clip(CircleShape).background(p.boton), contentAlignment = Alignment.Center) {
            Icon(painterResource(icono), null, tint = p.texto, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(4.dp))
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
fun Boton(texto: String, fondo: Color, color: Color, modifier: Modifier, accion: () -> Unit) {
    Box(modifier.shadow(4.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(fondo).clickable { accion() },
        contentAlignment = Alignment.Center) {
        Text(texto, color = color, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Titulo(p: Paleta, t: String) = Text(t, color = p.suave, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp, start = 4.dp))

@Composable
fun Permiso(p: Paleta, t: String, sub: String, ok: Boolean, accion: () -> Unit) {
    Tarjeta(p, Modifier.fillMaxWidth().clickable(enabled = !ok) { accion() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(if (ok) Verde else p.boton), contentAlignment = Alignment.Center) {
                Text(if (ok) "✓" else "!", color = if (ok) Color.White else p.suave, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(t, color = p.texto, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(sub, color = p.suave, fontSize = 13.sp)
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
    Box(modifier.height(46.dp).clip(RoundedCornerShape(23.dp)).background(if (activo) p.acento else p.boton).clickable { accion() },
        contentAlignment = Alignment.Center) {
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
        Column(Modifier.padding(28.dp).clip(RoundedCornerShape(22.dp)).background(p.tarjeta).clickable(enabled = false) {}.padding(20.dp)) {
            Text(texto, color = p.texto, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Boton("Cancelar", p.boton, p.texto, Modifier.weight(1f).height(48.dp), no)
                Boton(si, Rojo, Color.White, Modifier.weight(1f).height(48.dp), ok)
            }
        }
    }
}
