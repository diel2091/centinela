package com.assa.centinela

/** Reglas del conteo, sin nada de Android para poder probarlas solas. */
class Orden(val numero: String, val wmsId: String, val cliente: String, val carga: String?, val lpns: Set<String>,
            /** true si el WMS no traía cliente y lo escribió el agente. */ val clienteManual: Boolean = false) {
    fun conCliente(c: String) = Orden(numero, wmsId, c, carga, lpns, true)
}

/** Los ceros a la izquierda no son significativos. Un código de puros ceros se deja igual. */
fun sinCeros(c: String) = c.trimStart('0').ifEmpty { c }

/** 2026-12-29 14:35:10 -> 29/12/2026 14:35 */
fun fechaVista(f: String) = Regex("(\\d{4})-(\\d\\d)-(\\d\\d)( \\d\\d:\\d\\d)?.*").matchEntire(f)?.destructured
    ?.let { (a, m, d, h) -> "$d/$m/$a$h" } ?: f

/** Permite buscar escribiendo 29/12/2026 o 29-12-2026. */
fun buscable(t: String) = Regex("(\\d{1,2})[/-](\\d{1,2})[/-](\\d{4})").matchEntire(t.trim())?.destructured
    ?.let { (d, m, a) -> "$a-${m.padStart(2, '0')}-${d.padStart(2, '0')}" } ?: t.trim().uppercase()

class Lectura(val lpn: String, val usuario: String, val fecha: String, val manual: Boolean)

enum class Tipo { OK, REPETIDO, AJENO }

class Conteo(ordenes: List<Orden>, lecturas: List<Lectura>) {
    var ordenes: List<Orden> = ordenes
        private set
    private var esperados: Set<String> = unir(ordenes)
    private var cortos = esperados.groupBy(::sinCeros)
    private val leidos = LinkedHashMap<String, Lectura>().apply { lecturas.forEach { put(it.lpn, it) } }

    private fun unir(l: List<Orden>) = l.flatMapTo(HashSet()) { it.lpns }

    val total get() = esperados.size
    val contados get() = leidos.keys.count { it in esperados }
    val faltan get() = esperados.filter { it !in leidos }.sorted()
    /** Contados que el WMS ya sacó de la orden: hay que bajarlos del camión. */
    val sobrantes get() = leidos.keys.filter { it !in esperados }
    val completo get() = total > 0 && contados == total && leidos.size == total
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
            ?: return Tipo.AJENO to c
        return (if (lpn in leidos) Tipo.REPETIDO else Tipo.OK) to lpn
    }

    fun agregar(l: Lectura) { leidos[l.lpn] = l }
    fun quitar(lpn: String) { leidos.remove(lpn) }

    /** Devuelve true si algún LPN cambió. */
    fun reemplazar(nuevas: List<Orden>): Boolean {
        val antes = ordenes.associate { it.numero to it.lpns }
        val cambio = antes != nuevas.associate { it.numero to it.lpns }
        ordenes = nuevas
        esperados = unir(nuevas)
        cortos = esperados.groupBy(::sinCeros)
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
