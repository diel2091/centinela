package com.assa.centinela

/** Qué tan exigido es un dato al cerrar. Lo decide el administrador en Ajustes. */
enum class Exigencia(val texto: String) {
    OBLIGATORIO("Obligatorio"), OPCIONAL("Opcional"), OCULTO("No pedir");
    companion object { fun de(s: String, defecto: Exigencia) = entries.firstOrNull { it.name == s } ?: defecto }
}

object Cierre {
    /** Un camión puede llevar varios visores: se pide uno por cada transporte distinto ("" = órdenes sin transporte). */
    fun transportes(l: List<Orden>) = l.map { it.transporte }.distinct().sorted()
    /** Visor ya conocido de cada transporte, porque se escaneó al abrir. */
    fun visoresConocidos(l: List<Orden>) = l.groupBy { it.transporte }.mapNotNull { (t, g) -> g.firstOrNull { it.visor.isNotEmpty() }?.let { t to it.visor } }.toMap()
    fun visorRepetido(v: Collection<String>) = v.map(::codigo).filter { it.isNotEmpty() }.let { it.size != it.toSet().size }

    /** Placa, contenedor o sello: letras y números. Quita espacios y guiones (CSQU305438-3 -> CSQU3054383). */
    fun codigo(v: String) = v.uppercase().filter { !it.isWhitespace() && it != '-' }

    /** Devuelve el error o null si está bien. */
    fun revisar(nombre: String, valor: String, ex: Exigencia, alfanumerico: Boolean): String? {
        val v = if (alfanumerico) codigo(valor) else valor.trim()
        return when {
            ex == Exigencia.OCULTO -> null
            v.isEmpty() -> if (ex == Exigencia.OBLIGATORIO) "Falta: $nombre." else null
            alfanumerico && !Regex("[A-Z0-9]{3,20}").matches(v) -> "$nombre: usa solo letras y números, mínimo 3."
            !alfanumerico && v.count { it.isLetter() } < 3 -> "$nombre: escribe el nombre."
            else -> null
        }
    }
}

/** Todo lo que lleva el informe de UNA entrega. */
class DatosInforme(
    val entrega: String, val destino: String, val destinoManual: Boolean, val transporte: String,
    val total: Int, val inicio: String, val fin: String, val contadoPor: String, val cerradoPor: String,
    val placa: String, val chofer: String, val sello: String, val motivo: String,
    val leidos: List<Lectura>, val faltan: List<String>, val pdt: String, val verificacion: Long, val practica: Boolean,
    /** Quién, cuándo y por qué la eliminó un administrador; vacío si sigue vigente. */ val eliminada: String = "",
    val visor: String = "", val numTransporte: String = "", val sinWms: Boolean = false, val conciliacion: String = "",
    val cliente: String = "", val numCliente: String = "", val numDestino: String = ""
) {
    val completa get() = leidos.size == total
    val archivo get() = (if (practica) "PRACTICA_" else "") + "Entrega_" + entrega.replace(Regex("[^A-Za-z0-9_-]"), "_") + "_" +
        fin.filter { it.isDigit() }.let { it.take(8) + "_" + it.drop(8) } + ".pdf"
}

/** Superficie de dibujo, separada de Android para poder probar el informe. Medidas en puntos (carta: 612 x 792). */
interface Lienzo {
    fun pagina()
    fun texto(t: String, x: Float, y: Float, tam: Float, negrita: Boolean, color: Int)
    fun caja(x: Float, y: Float, ancho: Float, alto: Float, color: Int)
    fun ancho(t: String, tam: Float, negrita: Boolean): Float
}

class Informe(private val d: DatosInforme, private val l: Lienzo, private val paginas: Int) {
    companion object {
        const val ANCHO = 612; const val ALTO = 792
        private const val M = 42f
        private const val TINTA = 0xFF1D2D3E.toInt(); private const val SUAVE = 0xFF556B82.toInt()
        private const val LINEA = 0xFFD9DFE5.toInt(); private const val VERDE = 0xFF256F3A.toInt(); private const val ROJO = 0xFFAA0808.toInt()
        private val COL = floatArrayOf(M, M + 40, M + 220, M + 360)
    }
    private var y = 0f
    private var n = 0
    private var tabla = false

    private fun nueva() {
        l.pagina(); n++
        l.texto("Centinela, control de salida de mercancía", M, 40f, 9f, false, SUAVE)
        val p = "Entrega ${d.entrega}, página $n de $paginas"
        l.texto(p, ANCHO - M - l.ancho(p, 9f, false), 40f, 9f, false, SUAVE)
        l.caja(M, 48f, ANCHO - 2 * M, 1f, LINEA)
        l.texto("PDT ${d.pdt.ifEmpty { "sin nombre" }}, verificación ${d.verificacion}", M, ALTO - 28f, 8f, false, SUAVE)
        y = 74f
        if (tabla) cabecera()
    }
    private fun espacio(alto: Float) { if (y + alto > ALTO - 48) nueva() }

    private fun partir(t: String, ancho: Float, tam: Float, negrita: Boolean): List<String> {
        val r = ArrayList<String>(); var a = ""
        t.split(' ').forEach { p ->
            val s = if (a.isEmpty()) p else "$a $p"
            if (l.ancho(s, tam, negrita) <= ancho || a.isEmpty()) a = s else { r += a; a = p }
        }
        return r + a
    }

    private fun dato(nombre: String, valor: String, x: Float, ancho: Float): Float {
        l.texto(nombre, x, y, 9f, false, SUAVE)
        val p = partir(valor.ifEmpty { "No registrado" }, ancho, 12f, true)
        p.forEachIndexed { i, s -> l.texto(s, x, y + 15 + i * 14, 12f, true, if (valor.isEmpty()) SUAVE else TINTA) }
        return 15f + p.size * 14 + 9
    }
    private fun par(a: Pair<String, String>, b: Pair<String, String>?) {
        val m = (ANCHO - 2 * M - 20) / 2
        val h = dato(a.first, a.second, M, m)
        y += maxOf(h, if (b != null) dato(b.first, b.second, M + m + 20, m) else 0f)
    }

    private fun cabecera() {
        l.caja(M, y - 12, ANCHO - 2 * M, 18f, 0xFFEFF2F5.toInt())
        listOf("N.º", "LPN", "Fecha y hora", "Contado por").forEachIndexed { i, t -> l.texto(t, COL[i] + 4, y, 9f, true, SUAVE) }
        y += 20
    }

    /** Dibuja y devuelve cuántas páginas usó. */
    fun dibujar(): Int {
        nueva()
        if (d.practica) { l.texto("PRÁCTICA: DATOS INVENTADOS, SIN VALIDEZ", M, y, 11f, true, ROJO); y += 20 }
        l.texto("Informe de salida", M, y, 13f, false, SUAVE); y += 28
        l.texto("Entrega ${d.entrega}", M, y, 24f, true, TINTA)
        val e = if (d.eliminada.isNotEmpty()) "ELIMINADA" else if (d.completa) "COMPLETA" else "INCOMPLETA"
        l.texto(e, ANCHO - M - l.ancho(e, 14f, true), y, 14f, true, if (d.completa && d.eliminada.isEmpty()) VERDE else ROJO); y += 28
        if (d.eliminada.isNotEmpty()) {
            l.texto("SIN VALIDEZ: esta verificación fue eliminada", M, y, 12f, true, ROJO); y += 16
            partir(d.eliminada, ANCHO - 2 * M, 11f, false).forEach { l.texto(it, M, y, 11f, false, ROJO); y += 14 }
            y += 10
        }
        if (d.sinWms) {
            l.texto("CONTADO SIN WMS: destino y cantidad escritos a mano", M, y, 12f, true, ROJO); y += 16
            partir(d.conciliacion.ifEmpty { "Pendiente de confirmar con el WMS." }, ANCHO - 2 * M, 11f, false).forEach { espacio(14f); l.texto(it, M, y, 11f, false, TINTA); y += 14 }
            y += 10
        }
        if (d.cliente.isNotEmpty() && d.destino.substringBefore(",") != d.cliente.substringBefore(",")) par("Cliente" to d.cliente, null)
        par(("Destino" + if (d.destinoManual) " (escrito a mano)" else "") to d.destino, "Cantidad de bultos" to
            if (d.completa) "${d.total}" else "${d.leidos.size} de ${d.total}")
        if (d.numCliente.isNotEmpty() || d.numDestino.isNotEmpty()) par("Número de cliente" to d.numCliente, "Número de destinatario" to d.numDestino)
        par("Hora de inicio" to fechaVista(d.inicio), "Hora final" to fechaVista(d.fin))
        par("Contado por" to d.contadoPor, "Cerrado por" to d.cerradoPor)
        par("Placa o contenedor" to d.placa, "Chofer" to d.chofer)
        par("Número de visor" to d.visor, "Número de transporte" to d.numTransporte)
        par("Número de sello" to d.sello, if (d.transporte.isEmpty()) null else "Carga en el WMS" to d.transporte)
        if (!d.completa) {
            l.texto("Motivo de la diferencia", M, y, 9f, false, SUAVE); y += 15
            partir(d.motivo, ANCHO - 2 * M, 12f, false).forEach { l.texto(it, M, y, 12f, false, ROJO); y += 15 }
            y += 8
        }
        if (d.faltan.isNotEmpty()) {
            espacio(50f)
            l.texto("Bultos que faltaron (${d.faltan.size})", M, y, 13f, true, ROJO); y += 18
            d.faltan.chunked(3).forEach { f -> espacio(15f); f.forEachIndexed { i, t -> l.texto(t, M + i * 176, y, 11f, false, TINTA) }; y += 15 }
            y += 12
        }
        espacio(70f)
        l.texto("LPN escaneados (${d.leidos.size})", M, y, 13f, true, TINTA); y += 22
        cabecera(); tabla = true
        d.leidos.forEachIndexed { i, x ->
            espacio(17f)
            l.texto("${i + 1}", COL[0] + 4, y, 10f, false, SUAVE)
            l.texto(x.lpn + if (x.manual) " (digitado)" else "", COL[1] + 4, y, 11f, true, TINTA)
            l.texto(fechaVista(x.fecha), COL[2] + 4, y, 10f, false, TINTA)
            l.texto(partir(x.usuario, ANCHO - M - COL[3] - 4, 10f, false).first(), COL[3] + 4, y, 10f, false, TINTA)
            l.caja(M, y + 5, ANCHO - 2 * M, 0.5f, LINEA); y += 17
        }
        return n
    }
}
