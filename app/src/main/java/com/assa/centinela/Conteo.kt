package com.assa.centinela

/** Reglas del conteo, sin nada de Android para poder probarlas solas. */
data class Orden(val numero: String, val wmsId: String, val cliente: String, val carga: String?, val lpns: Set<String>,
            /** true si el WMS no traía cliente y lo escribió el agente. */ val clienteManual: Boolean = false,
            /** LPN de la orden que el WMS no tiene cargados ni enviados, con su estatus. No se cuentan. */
            val noCargados: Map<String, String> = emptyMap(),
            /** Abierta con el WMS caído: lpns son los que se van escaneando y declarados, los bultos que dice el papel. */
            val sinWms: Boolean = false, val declarados: Int = 0, val conciliacion: String = "",
            val pais: String = "", val fecha: String = "", val bodega: String = "", val estado: String = "",
            /** Destinatario del visor y número de transporte: las órdenes de un mismo visor comparten transporte. */
            val destinatario: String = "", val transporte: String = "",
            /** Número de visor (SAP) que se escanea al cerrar; uno por transporte. */ val visor: String = "",
            /** Números de SAP del cliente y del destinatario. */ val numCliente: String = "", val numDestino: String = "") {
    fun conCliente(c: String) = copy(cliente = c, clienteManual = true)
    val destino get() = destinatario.ifEmpty { cliente } + if (pais.isEmpty()) "" else ", $pais"
    /** "COSTA RICA · 21/12 · Enviado · PA1" */
    val resumen get() = listOf(pais.uppercase(), fechaVista(fecha).take(5), estado, bodega).filter { it.isNotEmpty() }.joinToString(" · ")
    val meta get() = if (sinWms) declarados else lpns.size
}

/** Sin WMS no hay lista contra qué comparar: al menos se descartan el código de la orden y los de producto (UPC/EAN). */
fun pareceLpn(c: String): Boolean {
    val n = c.all { it.isDigit() }
    return c.length >= 9 && !(n && (sinCeros(c).length <= 10 || c.length in 12..13))
}

/** Los ceros a la izquierda no son significativos. Un código de puros ceros se deja igual. */
fun sinCeros(c: String) = c.trimStart('0').ifEmpty { c }

/** El número grande de la etiqueta son los últimos 6 dígitos del LPN: sirve para ubicar la caja a simple vista. */
fun numeroGrande(lpn: String) = if (lpn.length >= 12 && lpn.all { it.isDigit() }) lpn.takeLast(6) else ""

/** 2026-12-29 14:35:10 -> 29/12/2026 14:35 */
fun fechaVista(f: String) = Regex("(\\d{4})-(\\d\\d)-(\\d\\d)( \\d\\d:\\d\\d)?.*").matchEntire(f)?.destructured
    ?.let { (a, m, d, h) -> "$d/$m/$a$h" } ?: f

/** Permite buscar escribiendo 29/12/2026 o 29-12-2026. */
fun buscable(t: String) = Regex("(\\d{1,2})[/-](\\d{1,2})[/-](\\d{4})").matchEntire(t.trim())?.destructured
    ?.let { (d, m, a) -> "$a-${m.padStart(2, '0')}-${d.padStart(2, '0')}" } ?: t.trim().uppercase()

class Lectura(val lpn: String, val usuario: String, val fecha: String, val manual: Boolean)

/** Seguridad solo verifica lo que el WMS ya tiene cargado o enviado (en inglés o español, según el usuario del API). */
object Estatus {
    private val PERMITIDOS = setOf("loaded", "shipped", "cargado", "cargada", "enviado", "enviada")
    fun permite(e: String) = e.trim().lowercase() in PERMITIDOS
    fun enviado(e: String) = e.trim().lowercase() in setOf("shipped", "enviado", "enviada")
    fun nombre(e: String) = e.ifBlank { "sin estatus" }
    /** "10 en Packed, 2 en Picked" */
    fun resumen(m: Collection<String>) = m.groupingBy(::nombre).eachCount().entries.joinToString { "${it.value} en ${it.key}" }
}

/** NO_CARGADO: es de la orden, pero el WMS no lo tiene cargado ni enviado. ES_ORDEN: leyeron el código de arriba de la etiqueta (la orden) en vez del LPN. */
enum class Tipo { OK, REPETIDO, AJENO, ES_ORDEN, NO_CARGADO, NO_ES_LPN, SOBRA }

class Conteo(ordenes: List<Orden>, lecturas: List<Lectura>) {
    var ordenes: List<Orden> = ordenes
        private set
    private var esperados: Set<String> = unir(ordenes)
    private var cortos = esperados.groupBy(::sinCeros)
    private val leidos = LinkedHashMap<String, Lectura>().apply { lecturas.forEach { put(it.lpn, it) } }

    private fun unir(l: List<Orden>) = l.flatMapTo(HashSet()) { it.lpns }

    /** Entrega sin WMS a la que se suman los LPN. Se cambia escaneando el código de otra entrega. */
    var activa: String? = ultimaSinWms()
        private set
    private fun ultimaSinWms() = ordenes.filter { it.sinWms }.let { l -> l.lastOrNull { it.lpns.size < it.declarados } ?: l.lastOrNull() }?.numero
    fun activar(codigo: String): Boolean {
        activa = ordenes.firstOrNull { it.sinWms && sinCeros(it.numero) == sinCeros(codigo) }?.numero ?: return false
        return true
    }
    val haySinWms get() = ordenes.any { it.sinWms }
    /** El código ya se conoce como LPN u orden: no puede ser un número de visor ni de transporte. */
    fun conocido(codigo: String) = sinCeros(codigo).let { k -> k in cortos || leidos.keys.any { sinCeros(it) == k } ||
        estadoNoCargado(codigo) != null || ordenes.any { sinCeros(it.numero) == k } }

    val total get() = unir(ordenes.filter { !it.sinWms }).size + ordenes.filter { it.sinWms }.sumOf { it.declarados }
    val pendientes get() = maxOf(0, total - contados)
    val contados get() = leidos.keys.count { it in esperados }
    val faltan get() = esperados.filter { it !in leidos }.sorted()
    /** Contados que el WMS ya sacó de la orden: hay que bajarlos del camión. */
    val sobrantes get() = leidos.keys.filter { it !in esperados }
    val completo get() = total > 0 && contados == total && leidos.size == total && ordenes.all { !it.sinWms || it.lpns.size == it.declarados }
    /** Lo último leído primero. */
    val lecturas get() = leidos.values.reversed()

    fun contadosDe(o: Orden) = o.lpns.count { it in leidos }
    fun ordenesDe(lpn: String) = ordenes.filter { lpn in it.lpns }.joinToString { it.numero }

    fun clasificar(codigo: String): Pair<Tipo, String> {
        val c = codigo.filter { it >= ' ' }.trim().uppercase().take(60)
        val sinAim = c.replace(Regex("^][A-Z]\\d"), "")
        val sscc = sinAim.replace(Regex("^\\(?00\\)?(?=\\d{18}$)"), "")
        val lpn = listOf(c, sinAim, sscc).firstOrNull { it in esperados }
            // Sin contar los ceros; si dos LPN solo se distinguen por ceros, no se adivina.
            ?: listOf(c, sinAim, sscc).firstNotNullOfOrNull { cortos[sinCeros(it)]?.singleOrNull() }
            ?: estadoNoCargado(c)?.let { return Tipo.NO_CARGADO to it.first }
            ?: return when {
                ordenes.any { sinCeros(it.numero) == sinCeros(c) } -> Tipo.ES_ORDEN to c
                !haySinWms -> Tipo.AJENO to c
                !pareceLpn(sscc) -> Tipo.NO_ES_LPN to c
                ordenes.first { it.numero == activa }.let { it.lpns.size >= it.declarados } -> Tipo.SOBRA to c
                else -> Tipo.OK to sscc
            }
        return (if (lpn in leidos) Tipo.REPETIDO else Tipo.OK) to lpn
    }

    /** LPN y estatus si el código es de estas órdenes pero no está cargado. */
    fun estadoNoCargado(codigo: String): Pair<String, String>? = ordenes.firstNotNullOfOrNull { o ->
        o.noCargados.entries.firstOrNull { sinCeros(it.key) == sinCeros(codigo) }?.toPair() }
    val noCargados get() = ordenes.flatMap { it.noCargados.entries }.associate { it.toPair() }

    /** Devuelve la entrega sin WMS a la que se sumó, o null si el LPN ya venía del WMS. */
    fun agregar(l: Lectura): String? {
        leidos[l.lpn] = l
        if (l.lpn in esperados) return null
        cambiar { if (it.numero == activa) it.copy(lpns = it.lpns + l.lpn) else it }
        return activa
    }
    fun quitar(lpn: String) { leidos.remove(lpn); cambiar { if (it.sinWms) it.copy(lpns = it.lpns - lpn) else it } }
    private fun cambiar(f: (Orden) -> Orden) { ordenes = ordenes.map(f); esperados = unir(ordenes); cortos = esperados.groupBy(::sinCeros) }

    /** Devuelve true si algún LPN cambió. */
    fun reemplazar(nuevas: List<Orden>): Boolean {
        fun huella(l: List<Orden>) = l.associate { sinCeros(it.numero) to (it.lpns to it.noCargados.keys) }
        val cambio = huella(ordenes) != huella(nuevas)
        ordenes = nuevas
        esperados = unir(nuevas)
        cortos = esperados.groupBy(::sinCeros)
        activa = ultimaSinWms()
        return cambio
    }
}

object Claves {
    fun debil(clave: String, usuario: String): String? {
        val b = clave.lowercase()
        return when {
            clave.length < 8 -> "La contraseña debe tener al menos 8 caracteres."
            b.toSet().size < 4 || b in "01234567890123456789" || b in "98765432109876543210" ||
                listOf("password", "contrase", "centinela", "qwerty").any { b.startsWith(it) } ||
                (usuario.isNotEmpty() && usuario.lowercase() in b) -> "Esa contraseña es fácil de adivinar. Usa otra."
            else -> null
        }
    }
}

object Csv {
    private fun celda(v: Any?): String {
        var s = v?.toString().orEmpty()
        if (s.isNotEmpty() && s[0] in "=+-@\t\r") s = "'$s" // evita que Excel lo ejecute como fórmula
        return if (s.any { it in ";\"\n\r" }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    fun texto(filas: List<List<Any?>>) = "\uFEFF" + filas.joinToString("") { f -> f.joinToString(";") { celda(it) } + "\r\n" }
}
