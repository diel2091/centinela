package com.assa.centinela

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import jcifs.config.PropertyConfiguration
import jcifs.context.BaseContext
import jcifs.smb.NtlmPasswordAuthenticator
import jcifs.smb.SmbFile
import java.util.Properties
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/** DataWedge: la app crea su propio perfil y recibe el escaneo por intent. */
object Escaner {
    private const val API = "com.symbol.datawedge.api.ACTION"
    private const val SCAN = "com.assa.centinela.SCAN"
    private const val PERFIL = "Centinela"

    /** Un SET_CONFIG por plugin: así también lo entienden los DataWedge viejos de Android 8.1. */
    fun configurar(ctx: Context) {
        fun enviar(modo: String, extra: Bundle.() -> Unit) {
            val b = Bundle().apply {
                putString("PROFILE_NAME", PERFIL); putString("PROFILE_ENABLED", "true"); putString("CONFIG_MODE", modo); extra()
            }
            ctx.sendBroadcast(Intent(API).putExtra("com.symbol.datawedge.api.SET_CONFIG", b))
        }
        fun plugin(nombre: String, vararg p: Pair<String, String>) = Bundle().apply {
            putString("PLUGIN_NAME", nombre); putString("RESET_CONFIG", "true")
            putBundle("PARAM_LIST", Bundle().apply { p.forEach { putString(it.first, it.second) } })
        }
        enviar("CREATE_IF_NOT_EXIST") {
            putParcelableArray("APP_LIST", arrayOf(Bundle().apply {
                putString("PACKAGE_NAME", ctx.packageName); putStringArray("ACTIVITY_LIST", arrayOf("*")) }))
        }
        enviar("UPDATE") { putBundle("PLUGIN_CONFIG", plugin("INTENT", "intent_output_enabled" to "true", "intent_action" to SCAN, "intent_delivery" to "2")) }
        // Regla: quitar los ceros a la izquierda. El código original también llega a la app (decode_data).
        enviar("UPDATE") {
            fun accion(t: String) = Bundle().apply { putString("type", t) }
            val regla = Bundle().apply {
                putString("name", "SinCerosIzquierda"); putString("enabled", "true"); putString("alldevices", "true")
                putString("string", ""); putString("string_pos", "0"); putString("string_len", "0")
                putParcelableArrayList("ACTIONS", arrayListOf(accion("TRIM_LEFT_ZEROS"), accion("SEND_REMAINING")))
            }
            putBundle("PLUGIN_CONFIG", Bundle().apply {
                putString("PLUGIN_NAME", "ADF"); putString("RESET_CONFIG", "true"); putString("OUTPUT_PLUGIN_NAME", "INTENT")
                putString("adf_enabled", "true"); putParcelableArrayList("PARAM_LIST", arrayListOf(regla))
            })
        }
        enviar("UPDATE") { putBundle("PLUGIN_CONFIG", plugin("KEYSTROKE", "keystroke_output_enabled" to "false")) }
    }

    fun escuchar(ctx: Context, f: (String) -> Unit): BroadcastReceiver {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val dato = i.getStringExtra("com.symbol.datawedge.data_string")?.trim() ?: return
                // Si el WMS guarda la orden o el LPN CON ceros, se necesita el código completo para encontrarlo.
                @Suppress("DEPRECATION")
                val crudo = ((i.getSerializableExtra("com.symbol.datawedge.decode_data") as? List<*>)?.firstOrNull() as? ByteArray)
                    ?.toString(Charsets.ISO_8859_1)?.trim()
                f(if (crudo != null && sinCeros(crudo) == sinCeros(dato)) crudo else dato)
            }
        }
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(r, IntentFilter(SCAN), Context.RECEIVER_EXPORTED)
        else ctx.registerReceiver(r, IntentFilter(SCAN))
        return r
    }
}

/** Tonos propios: no dependen del pitido de DataWedge ni de archivos. */
class Sonidos private constructor(ctx: Context) {
    companion object {
        private var i: Sonidos? = null
        fun de(ctx: Context) = i ?: Sonidos(ctx.applicationContext).also { i = it }
    }
    private val audio = ctx.getSystemService(android.media.AudioManager::class.java)

    /** Que nadie trabaje en silencio sin darse cuenta: sube el volumen si está por debajo del 70 %. */
    fun asegurarVolumen() {
        val m = android.media.AudioManager.STREAM_MUSIC
        val min = audio.getStreamMaxVolume(m) * 7 / 10
        try { if (audio.getStreamVolume(m) < min) audio.setStreamVolume(m, min, 0) } catch (e: SecurityException) { }
    }

    private val vib = ctx.getSystemService(Vibrator::class.java)
    private val ok = pista(2100.0 to 90)
    private val repetido = pista(900.0 to 110, 0.0 to 60, 900.0 to 110)
    private val error = pista(240.0 to 350, 170.0 to 450)
    private val lista = pista(1300.0 to 120, 1700.0 to 120, 2200.0 to 320)

    private fun pista(vararg notas: Pair<Double, Int>): AudioTrack {
        val hz = 22050
        val pcm = notas.flatMap { (f, ms) ->
            val n = hz * ms / 1000
            List(n) { i ->
                val borde = min(1.0, min(i, n - i) / 60.0) // evita chasquidos
                val onda = if (f == 0.0) 0.0 else if (sin(2 * PI * f * i / hz) >= 0) 0.8 else -0.8
                (onda * borde * Short.MAX_VALUE).toInt().toShort()
            }
        }.toShortArray()
        return AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(hz).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build().apply { write(pcm, 0, pcm.size) }
    }

    private fun tocar(t: AudioTrack, ms: Long) {
        try { listOf(ok, repetido, error, lista).forEach { if (it.playState != AudioTrack.PLAYSTATE_STOPPED) it.stop() }; t.reloadStaticData(); t.play() } catch (e: IllegalStateException) { }
        if (vib?.hasVibrator() == true) vib.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
    }
    fun ok() = tocar(ok, 40)
    fun repetido() = tocar(repetido, 150)
    fun error() = tocar(error, 600)
    fun lista() = tocar(lista, 300)
}

/** Copia el informe PDF de cada entrega y los datos en CSV a la carpeta de red. Lo que no salga queda pendiente. */
object Red {
    private val candado = Any()

    private fun carpeta(c: Config): SmbFile {
        val ruta = c.carpeta.replace('\\', '/').trim('/')
        if (ruta.count { it == '/' } < 1) throw IllegalArgumentException("La carpeta debe ser como \\\\servidor\\compartida\\Centinela")
        val p = Properties().apply {
            put("jcifs.smb.client.minVersion", "SMB202"); put("jcifs.smb.client.maxVersion", "SMB311")
            put("jcifs.resolveOrder", "DNS"); put("jcifs.smb.client.responseTimeout", "15000")
            put("jcifs.smb.client.connTimeout", "8000"); put("jcifs.smb.client.soTimeout", "20000")
        }
        // Active Directory: DOMINIO\\usuario o usuario@dominio
        val (dom, us) = c.redUsuario.let { u -> when {
            '\\' in u -> u.substringBefore('\\') to u.substringAfter('\\')
            '@' in u -> u.substringAfter('@') to u.substringBefore('@')
            else -> "" to u } }
        val ctx = BaseContext(PropertyConfiguration(p)).withCredentials(NtlmPasswordAuthenticator(dom, us, c.redClave))
        return SmbFile("smb://$ruta/", ctx)
    }

    private fun escribir(dir: SmbFile, nombre: String, datos: ByteArray) {
        val tmp = SmbFile(dir, "$nombre.tmp")
        tmp.openOutputStream().use { it.write(datos) }
        val fin = SmbFile(dir, nombre)
        if (fin.exists()) fin.delete()
        tmp.renameTo(fin)
    }

    fun probar(c: Config) {
        val d = carpeta(c)
        if (!d.exists()) d.mkdirs()
        val f = SmbFile(d, "prueba_${c.pdt.ifEmpty { "PDT" }}.tmp")
        f.openOutputStream().use { it.write("Centinela".toByteArray()) }
        f.delete()
    }

    /** Devuelve cuántas envió. */
    fun enviar(datos: Datos, c: Config): Int = synchronized(candado) {
        if (!c.carpetaLista) return 0
        val pend = datos.porEnviar()
        if (pend.isEmpty()) return 0
        val d = carpeta(c)
        if (!d.exists()) d.mkdirs()
        pend.forEach { guardar(d, datos, c, it) }
        pend.size
    }

    /** Vuelve a mandar una sola, por ejemplo si borraron el archivo. También sirve para ver un informe de práctica. */
    fun reenviar(datos: Datos, c: Config, v: Verif) = synchronized(candado) {
        val d = carpeta(c)
        if (!d.exists()) d.mkdirs()
        guardar(d, datos, c, v)
    }

    private fun sub(d: SmbFile, nombre: String) = SmbFile(d, "$nombre/").also { if (!it.exists()) it.mkdirs() }

    /** Informes/2026-12/Entrega_0080190676_....pdf y Datos CSV/CENTINELA_....csv */
    private fun guardar(d: SmbFile, datos: Datos, c: Config, v: Verif) {
        if (v.estado != "anulada") {
            val mes = sub(sub(d, "Informes"), v.cerrada.take(7))
            datos.informes(v, c.pdt).forEach {
                if (v.estado == "eliminada") {
                    // El informe válido deja de estar en su mes; queda una copia marcada SIN VALIDEZ.
                    escribir(sub(sub(d, "Informes"), "Eliminadas"), it.archivo, Pdf.crear(it))
                    SmbFile(mes, it.archivo).let { f -> if (f.exists()) f.delete() }
                } else escribir(mes, it.archivo, Pdf.crear(it))
            }
        }
        if (!v.practica) {
            val pdt = c.pdt.ifEmpty { "PDT" }.replace(Regex("[^A-Za-z0-9_-]"), "_")
            escribir(sub(d, "Datos CSV"), "CENTINELA_${pdt}_${v.cerrada.filter { it.isDigit() }}_${v.id}.csv", datos.csv(v, c.pdt).toByteArray())
        }
        datos.marcarEnviada(v.id)
    }
}

/** Cuando el WMS vuelve, compara lo que se cerró sin él. */
object Conciliador {
    private var ultima = 0L
    @Synchronized fun revisar(datos: Datos, c: Config) {
        val ahora = android.os.SystemClock.elapsedRealtime()
        if (!c.real || (ultima != 0L && ahora - ultima < 5 * 60_000L)) return
        val l = datos.porConciliar()
        if (l.isEmpty()) return
        ultima = ahora
        val f = c.fuente()
        l.forEach { v -> datos.conteo(v.id).ordenes.filter { it.sinWms && !it.conciliacion.startsWith("Coincide") }.forEach { o ->
            try { f.conciliar(o).let { if (it != o.conciliacion) datos.conciliada(v.id, o.numero, it) } }
            catch (e: Caido) { return }
            catch (e: ErrorWms) { }
        } }
    }
}
