package ar.mateo.ruta

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import java.text.Normalizer
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Sin tildes, en minúscula y sin signos: así «Llamá a Martín» y «llama a martin» son lo mismo. */
fun simple(t: String): String =
    Normalizer.normalize(t.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        .replace(Regex("[^a-z0-9ñ ]"), " ").replace(Regex("\\s+"), " ").trim()

/** Un contacto: nombre, teléfono y (si tiene) su número de WhatsApp. */
data class Contacto(val nombre: String, val numero: String, val wa: String? = null)

/** Lo que entendió Ruta de una orden por voz. */
sealed class Orden {
    data class Llamar(val quien: String) : Orden()
    data class Ir(val donde: String) : Orden()
    data class Audio(val quien: String) : Orden()
    data class Responder(val quien: String) : Orden()
    data class Avisar(val quien: String?) : Orden()
    data class Musica(val app: String?) : Orden()
    object Pausa : Orden()
    object Siguiente : Orden()
    object Anterior : Orden()
    object Mensajes : Orden()
    object Auto : Orden()
    object Mapa : Orden()
    object Terminar : Orden()
    data class NoEntendi(val texto: String) : Orden()
}

object Voz {
    /** Ejemplos que se muestran si Ruta no entiende. */
    val EJEMPLOS = listOf(
        "«Llamá a Juan»", "«Llevame a casa»", "«Mandale un audio a Sofi»", "«Respondele a Juan»",
        "«Avisale a mamá que llego»", "«Poné Spotify» · «Pausa» · «Siguiente»", "«Leé los mensajes»", "«¿Dónde estacioné?»"
    )

    private fun despues(t: String, vararg claves: String): String? {
        for (k in claves) {
            val m = Regex("(?:^| )$k (.+)$").find(t) ?: continue
            return m.groupValues[1].replace(Regex("^(a|al|a la|para|hasta) "), "").trim().ifBlank { null }
        }
        return null
    }

    fun entender(dicho: String): Orden {
        val t = simple(dicho)
        if (t.isBlank()) return Orden.NoEntendi(dicho)
        if ("estacion" in t || "deje el auto" in t || "esta el auto" in t || "deje el coche" in t) return Orden.Auto
        if ("termina" in t && "viaje" in t) return Orden.Terminar
        if ("avis" in t && "lleg" in t) {
            val q = Regex("avisa(?:le|les)? (?:a |al |a la )?(.+?) (?:que|q) (?:ya )?(?:llego|estoy llegando|voy llegando)").find(t)?.groupValues?.get(1)
            return Orden.Avisar(q?.trim()?.ifBlank { null })
        }
        if ("audio" in t) despues(t, "audio a", "audio para", "audio")?.let { return Orden.Audio(it) }
        despues(t, "respondele a", "respondele", "responde a", "responderle a", "contestale a", "contestale", "contesta a")?.let { return Orden.Responder(it) }
        if ("mensaje" in t || "whatsapp" in t || t.startsWith("lee") || t.startsWith("leer")) return Orden.Mensajes
        despues(t, "llamame a", "llamalo a", "llamala a", "llama a", "llamar a", "llamale a", "llama")?.let { return Orden.Llamar(it) }
        despues(t, "llevame a", "llevame", "lleva a", "ir a", "vamos a", "navega a", "navegar a", "como llego a", "ruta a")?.let { return Orden.Ir(it) }
        if (t.startsWith("pausa") || "pausa" in t || "para la musica" in t || "frena la musica" in t || "silencio" in t) return Orden.Pausa
        if ("siguiente" in t || "proxima" in t || "pasa el tema" in t || "otro tema" in t) return Orden.Siguiente
        if ("anterior" in t || "volve el tema" in t) return Orden.Anterior
        if ("abri waze" in t || "abri el mapa" in t || t == "waze" || t == "mapa" || "abri maps" in t) return Orden.Mapa
        val app = when {
            "spotify" in t -> "com.spotify.music"
            "youtube" in t || "yt music" in t -> "com.google.android.apps.youtube.music"
            "deezer" in t -> "deezer.android.app"
            "amazon" in t -> "com.amazon.mp3"
            "apple" in t -> "com.apple.android.music"
            else -> null
        }
        if (app != null || "musica" in t || t.startsWith("pone") || t.startsWith("play") || "reproduc" in t || "segui" in t) return Orden.Musica(app)
        return Orden.NoEntendi(dicho)
    }

    /** Qué tan bien coincide un nombre con lo que se dijo (0 = nada). */
    fun parecido(nombre: String, dicho: String): Int {
        val n = simple(nombre); val d = simple(dicho)
        if (n.isBlank() || d.isBlank()) return 0
        val palabras = n.split(" ")
        return when {
            n == d -> 5
            n.startsWith("$d ") || palabras.first() == d -> 4
            d in palabras -> 3
            n.startsWith(d) || palabras.any { it.startsWith(d) && d.length >= 3 } -> 2
            d.length >= 3 && d in n -> 1
            else -> 0
        }
    }

    /** El mensaje de este viaje que viene de esa persona (si hay). */
    fun mensajeDe(dicho: String): Mensaje? =
        Ruta.mensajes.value.map { it to parecido(it.quien, dicho) }.filter { it.second > 0 }.maxByOrNull { it.second }?.first

    fun tieneContactos(c: Context) = Ruta.tienePerm(c, Manifest.permission.READ_CONTACTS)

    /** Busca a alguien primero en favoritos y después en los contactos del celu. */
    fun buscar(c: Context, dicho: String): Contacto? {
        Ruta.favoritos(c).map { it to parecido(it.nombre, dicho) }.filter { it.second > 0 }.maxByOrNull { it.second }
            ?.takeIf { it.second >= 3 }?.let { return completar(c, Contacto(it.first.nombre, it.first.numero)) }
        if (!tieneContactos(c)) {
            return Ruta.favoritos(c).map { it to parecido(it.nombre, dicho) }.filter { it.second > 0 }.maxByOrNull { it.second }
                ?.first?.let { Contacto(it.nombre, it.numero) }
        }
        var mejor: Pair<Contacto, Int>? = null
        runCatching {
            c.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.STARRED),
                null, null, null)?.use { k ->
                while (k.moveToNext()) {
                    val n = k.getString(0) ?: continue; val num = k.getString(1) ?: continue
                    val p = parecido(n, dicho) * 2 + if (k.getInt(2) == 1) 1 else 0
                    if (p > 1 && (mejor == null || p > mejor!!.second)) mejor = Contacto(n, num) to p
                }
            }
        }
        return mejor?.first?.let { completar(c, it) }
    }

    /** Le suma el número de WhatsApp (sale de la cuenta de WhatsApp del celu; si no, se arma con el teléfono). */
    fun completar(c: Context, k: Contacto): Contacto {
        var wa: String? = null
        if (tieneContactos(c)) runCatching {
            c.contentResolver.query(ContactsContract.Data.CONTENT_URI, arrayOf(ContactsContract.Data.DATA1),
                "${ContactsContract.Data.MIMETYPE}=? AND ${ContactsContract.Data.DISPLAY_NAME}=?",
                arrayOf("vnd.android.cursor.item/vnd.com.whatsapp.profile", k.nombre), null)?.use { q ->
                if (q.moveToFirst()) wa = q.getString(0)?.substringBefore("@")?.filter { it.isDigit() }?.ifBlank { null }
            }
        }
        return k.copy(wa = wa ?: numeroWa(k.numero))
    }

    /** Pasa un teléfono argentino al formato de WhatsApp (54 9 + área + número, sin 0 ni 15). */
    fun numeroWa(numero: String): String? {
        var d = numero.filter { it.isDigit() }
        if (numero.trim().startsWith("+")) return d.let { if (it.startsWith("54") && !it.startsWith("549") && it.length == 12) "549" + it.drop(2) else it }
        if (d.startsWith("00")) d = d.drop(2)
        if (d.startsWith("54")) return if (!d.startsWith("549") && d.length == 12) "549" + d.drop(2) else d
        d = d.removePrefix("0")
        if (d.length == 12) for (i in 2..4) if (d.substring(i, i + 2) == "15") { d = d.removeRange(i, i + 2); break }
        return if (d.length == 10) "549$d" else d.ifBlank { null }
    }

    /** Abre el chat de WhatsApp con esa persona (con un texto ya escrito, si se pasa). */
    fun abrirWhatsApp(c: Context, k: Contacto, texto: String? = null): Boolean {
        val num = k.wa ?: return false
        val u = "https://api.whatsapp.com/send?phone=$num" + (texto?.let { "&text=" + Uri.encode(it) } ?: "")
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val app = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { Ruta.instalada(c, it) }
        if (app != null) i.setPackage(app)
        return runCatching { c.startActivity(i) }.isSuccess
    }

    /** Texto de «Avisar que llego» con la hora que muestra Waze. */
    fun textoLlegada(): String {
        val l = Ruta.llegada.value.orEmpty()
        val hora = Regex("""\b([01]?\d|2[0-3]):[0-5]\d\b""").find(l)?.value
        val faltan = Regex("""\d+\s?(h|hs|min)""").find(l)?.value
        return when {
            hora != null -> "Llego a las $hora 🚗"
            faltan != null -> "Llego en $faltan 🚗"
            else -> "Ya estoy yendo, llego en un rato 🚗"
        }
    }
}

/** Sale y se pone el sol (cálculo de la NOAA, sin internet). Por defecto, Buenos Aires. */
object Sol {
    fun esDeDia(lat: Double = -34.6, lng: Double = -58.4, ahora: Long = System.currentTimeMillis()): Boolean {
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = ahora }
        val dia = cal.get(java.util.Calendar.DAY_OF_YEAR)
        val minUtc = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        val g = 2 * Math.PI / 365 * (dia - 1)
        val eq = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) - 0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
        val decl = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) - 0.006758 * cos(2 * g) + 0.000907 * sin(2 * g) -
            0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
        val la = Math.toRadians(lat)
        val x = (cos(Math.toRadians(90.833)) / (cos(la) * cos(decl)) - tan(la) * tan(decl)).coerceIn(-1.0, 1.0)
        val ha = Math.toDegrees(acos(x))
        val sale = 720 - 4 * (lng + ha) - eq
        val pone = 720 - 4 * (lng - ha) - eq
        // Se compara dando la vuelta al día (en UTC el atardecer de Argentina cae después de medianoche)
        fun norm(v: Double) = ((v % 1440) + 1440) % 1440
        val s = norm(sale); val p = norm(pone); val m = minUtc.toDouble()
        return if (s < p) m in s..p else m >= s || m <= p
    }
}
