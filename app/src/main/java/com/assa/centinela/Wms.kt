package com.assa.centinela

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.Base64

/** El mensaje de estos errores se le puede mostrar al usuario. */
open class ErrorWms(m: String) : Exception(m)
class NoExiste(m: String) : ErrorWms(m)
/** El WMS no está disponible: se puede ofrecer contar sin él. */
class Caido(m: String) : ErrorWms(m)

/** campo: el campo del WMS de donde salió el nombre; vacío si no trae nombre y no se puede buscar por él. */
class Cabecera(val numero: String, val id: String, val cliente: String, val campo: String = "",
               val pais: String = "", val fecha: String = "", val bodega: String = "", val pedida: String = "",
               val destinatario: String = "", val transporte: String = "", val numCliente: String = "", val numDestino: String = "")

interface Fuente {
    fun orden(numero: String): Cabecera
    /** LPN -> estatus */
    fun lpns(id: String): Map<String, String>
    /** Orden -> (LPN -> estatus) de un transporte (load). */
    fun carga(numero: String): Map<String, Map<String, String>>
    /**
     * Las demás órdenes del mismo transporte (visor) y las del mismo NOMBRE de cliente, de cualquier país y bodega:
     * enviadas desde una fecha, o todavía sin enviar y creadas desde otra (AAAA-MM-DD). Incluye las que no tienen
     * nada cargado, para poder decir por qué no se pueden escoger.
     */
    fun delCliente(c: Cabecera, enviadas: String, creadas: String): List<Orden>
    /** Órdenes de un número de transporte; vacío si no hay. */
    fun delTransporte(numero: String): List<Orden>
}

private fun armar(h: Cabecera, carga: String?, todos: Map<String, String>): Orden {
    val si = todos.filterValues(Estatus::permite)
    return Orden(h.numero, h.id, h.cliente, carga, si.keys.toSet(), false, todos.filterValues { !Estatus.permite(it) },
        pais = h.pais, fecha = h.fecha, bodega = h.bodega, estado = if (si.isEmpty()) "" else if (si.values.all(Estatus::enviado)) "Enviado" else "Cargado",
        destinatario = h.destinatario, transporte = h.transporte, numCliente = h.numCliente, numDestino = h.numDestino)
}

/** Tal como se leyó y, si no aparece, sin los ceros a la izquierda. */
private fun formas(c: String) = listOf(c, sinCeros(c)).distinct()
/** En las etiquetas la orden lleva 10 dígitos (00XXXXXXXX): también se prueba completando esos ceros. */
fun Fuente.ordenFlexible(codigo: String) = (formas(codigo) + listOf(codigo).filter { c -> c.all { it.isDigit() } }.map { it.padStart(10, '0') })
    .distinct().firstNotNullOfOrNull { try { orden(it) } catch (e: NoExiste) { null } }

/** Busca primero como orden y, si no existe, como transporte. */
fun Fuente.abrir(codigo: String): List<Orden> {
    val o = ordenFlexible(codigo)
    val visor = if (o != null) emptyList() else
        (formas(codigo) + listOf(codigo).filter { c -> c.all { it.isDigit() } }.map { it.padStart(10, '0') }).distinct().firstNotNullOfOrNull { t -> delTransporte(t).ifEmpty { null } }.orEmpty()
            .map { it.copy(visor = sinCeros(codigo)) } // abrieron con el código del visor: ya no hay que pedirlo al cerrar
    val l = if (o != null) listOf(armar(o, null, lpns(o.id))) else if (visor.isNotEmpty()) visor.filter { it.lpns.isNotEmpty() }.ifEmpty { visor } else {
        val (num, m) = formas(codigo).firstNotNullOfOrNull { c -> try { c to carga(c) } catch (e: NoExiste) { null } }
            ?: throw NoExiste("No existe la orden ni el transporte $codigo.")
        m.toSortedMap().map { (n, lp) -> armar(orden(n), num, lp) }
    }
    l.filter { it.lpns.isEmpty() && it.noCargados.isNotEmpty() }.let { m ->
        if (m.isNotEmpty()) throw ErrorWms("No se puede verificar: en el WMS no está cargada ni enviada.\n\n" +
            m.joinToString("\n") { "Orden ${it.numero}: ${Estatus.resumen(it.noCargados.values)}" })
    }
    if (l.any { it.lpns.isEmpty() })
        throw ErrorWms("La orden $codigo existe, pero el WMS todavía no le tiene LPN. Confirma que ya esté empacada.")
    return l
}

/** Vuelve a leer los LPN de las órdenes ya abiertas. */
fun Fuente.refrescar(ordenes: List<Orden>): List<Orden> {
    val cargas = ordenes.mapNotNull { it.carga }.distinct().associateWith {
        try { carga(it) } catch (e: NoExiste) { emptyMap() }
    }
    return ordenes.map {
        if (it.sinWms) conectar(it) else {
            val todos = if (it.carga != null) cargas[it.carga]?.get(it.numero).orEmpty() else lpns(it.wmsId)
            it.copy(lpns = todos.filterValues(Estatus::permite).keys.toSet(), noCargados = todos.filterValues { e -> !Estatus.permite(e) })
        }
    }
}

/** El WMS volvió con el conteo abierto: la entrega pasa a tener su lista real, conservando los LPN tal como se leyeron. */
private fun Fuente.conectar(o: Orden): Orden {
    val h = ordenFlexible(o.numero) ?: throw NoExiste("El WMS ya responde, pero no tiene la entrega ${o.numero}. Revisa el número.")
    val leidos = o.lpns.associateBy(::sinCeros)
    val n = armar(h, null, lpns(h.id).mapKeys { leidos[sinCeros(it.key)] ?: it.key })
    return if (h.cliente.isEmpty()) n.copy(cliente = o.cliente, clienteManual = true) else n
}

/** Compara con el WMS una entrega que se cerró sin él. "Coincide..." es definitivo; lo demás se vuelve a revisar. */
fun Fuente.conciliar(o: Orden): String {
    val h = ordenFlexible(o.numero) ?: return "NO COINCIDE: el WMS no tiene la entrega ${o.numero}."
    val wms = lpns(h.id).mapKeys { sinCeros(it.key) }
    val contados = o.lpns.map(::sinCeros).toSet()
    fun parte(t: String, l: List<String>) = if (l.isEmpty()) null else "$t (${l.size}): " + l.take(10).joinToString() + (if (l.size > 10) " y ${l.size - 10} más" else "") + "."
    val dif = listOfNotNull(
        parte("No son de esta entrega", contados.filter { it !in wms }.sorted()),
        parte("Sin cargar ni enviar en el WMS", contados.filter { it in wms && !Estatus.permite(wms.getValue(it)) }.sorted()),
        parte("Cargados en el WMS y no contados", wms.filter { Estatus.permite(it.value) && it.key !in contados }.keys.sorted()))
    val destino = if (h.cliente.isEmpty()) "" else " Destino en el WMS: ${h.cliente}."
    return (if (dif.isEmpty()) "Coincide con el WMS: ${contados.size} bultos." else "NO COINCIDE con el WMS. " + dif.joinToString(" ")) + destino
}

fun codigoValido(v: String): String {
    val c = v.trim().uppercase()
    if (!Regex("[A-Z0-9][A-Z0-9 ._/-]{0,49}").matches(c)) throw ErrorWms("Ese número tiene caracteres que no son válidos.")
    return c
}

/**
 * Lectura de Oracle WMS Cloud (lgfapi). SOLO LECTURA: el único método HTTP de toda la app es GET.
 */
class Wms(
    url: String, private val almacen: String, private val empresa: String, private val consulta: String,
    private val pedir: (String) -> Pair<Int, String>
) : Fuente {
    private val base = direccion(url) + "/wms/lgfapi/v10/entity/"

    companion object {
        /** Campo donde este WMS guarda el número de transporte que sale en el visor. */
        const val TRANSPORTE = "cust_field_1"
        /** Vistos en order_hdr: ref_nbr (0070...) se repite en todo el cliente y cust_nbr (0080...) cambia con el destinatario. */
        const val NUM_CLIENTE = "ref_nbr"
        const val NUM_DESTINO = "cust_nbr"
        /** entidad, filtro por id de orden, campo del LPN, campo del estado */
        val CONSULTAS = mapOf(
            "contenedor" to listOf("container", "cntr_inv__to_from_inv__order_dtl_id__order_id",
                "container_nbr", "status_id__description"),
            "asignacion" to listOf("allocation", "order_dtl_id__order_id",
                "to_inventory_id__container_id__container_nbr", "to_inventory_id__container_id__status_id__description"))

        fun direccion(url: String): String {
            val u = url.trim().trimEnd('/').removeSuffix("/wms")
            val p = try { URI(u) } catch (e: Exception) { null }
            if (p?.scheme != "https" || p.host.isNullOrEmpty() || p.userInfo != null || p.query != null)
                throw ErrorWms("La dirección debe ser como https://servidor/ambiente")
            return u
        }

        fun http(usuario: String, clave: String): (String) -> Pair<Int, String> = { u ->
            val c = URL(u).openConnection() as HttpURLConnection
            try {
                c.requestMethod = "GET"
                c.instanceFollowRedirects = false // la clave nunca sigue a otro servidor
                c.connectTimeout = 10_000
                c.readTimeout = 30_000
                c.setRequestProperty("Accept", "application/json")
                c.setRequestProperty("Authorization", "Basic " +
                    Base64.getEncoder().encodeToString("$usuario:$clave".toByteArray()))
                val s = c.responseCode
                s to (if (s == 200) c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) } else "")
            } finally {
                c.disconnect()
            }
        }
    }

    private fun todo(entidad: String, params: Map<String, String>): List<JSONObject> {
        val filas = ArrayList<JSONObject>()
        var pagina = 1
        while (true) {
            val p = if (pagina > 1) params + ("page" to "$pagina") else params
            val q = p.entries.joinToString("&") { it.key + "=" + URLEncoder.encode(it.value, "UTF-8") }
            val (estado, cuerpo) = try { pedir("$base$entidad?$q") } catch (e: SocketTimeoutException) {
                throw Caido("El WMS tardó demasiado en responder. Intenta de nuevo.")
            } catch (e: IOException) {
                throw Caido("No hay conexión con el WMS. Revisa el Wi-Fi.")
            }
            when (estado) {
                200 -> Unit
                404 -> return filas
                401, 403 -> throw Caido("El WMS rechazó el usuario del API o le falta permiso. Avisa a IT.")
                400 -> throw ErrorWms("El WMS no entendió la consulta (error 400). Avisa a IT.")
                429 -> throw Caido("El WMS está limitando las consultas. Espera un momento.")
                else -> throw Caido("El WMS respondió con error $estado. Avisa a IT.")
            }
            val d = try { JSONObject(cuerpo) } catch (e: JSONException) {
                throw Caido("El WMS respondió algo que no se pudo leer. Avisa a IT.")
            }
            d.optJSONArray("results")?.let { a -> for (i in 0 until a.length()) filas += a.getJSONObject(i) }
            if (pagina >= d.optInt("page_count", 1)) return filas
            // Nunca devolver una lista cortada: daría un conteo falso.
            if (++pagina > 100) throw ErrorWms("La consulta trae demasiados bultos. Avisa a IT.")
        }
    }

    private fun JSONObject.txt(k: String) = if (isNull(k)) "" else opt(k)?.toString().orEmpty().trim()

    /** Nombre del cliente y el campo de donde salió. */
    private fun cliente(o: JSONObject): Pair<String, String> {
        listOf("cust_name", "shipto_name").forEach { k -> o.txt(k).let { if (it.isNotEmpty()) return it to k } }
        listOf("destination_company_id", "dest_facility_id", "shipto_facility_id").forEach { k ->
            o.optJSONObject(k)?.txt("key")?.let { if (it.isNotEmpty()) return it to "" }
        }
        return "" to "" // se le pide al agente
    }

    private fun limpiar(filas: List<JSONObject>) = filas
        .filter { !it.txt("estado").lowercase().startsWith("cancel") }
        .filter { it.txt("lpn").isNotEmpty() }.associate { it.txt("lpn").uppercase() to it.txt("estado") }.toSortedMap()

    override fun orden(numero: String): Cabecera {
        val p = linkedMapOf("order_nbr" to numero)
        if (empresa.isNotEmpty()) p["company_id__code"] = empresa
        var r = todo("order_hdr", if (almacen.isEmpty()) p else p + ("facility_id__code" to almacen))
        // Un mismo camión lleva órdenes de varias bodegas (PA1, PA2): si no está en la de Ajustes, se busca en todas.
        if (r.isEmpty() && almacen.isNotEmpty()) r = todo("order_hdr", p)
        if (r.isEmpty()) throw NoExiste("El WMS no tiene la orden $numero.")
        if (r.size > 1) throw ErrorWms("Hay ${r.size} órdenes con el número $numero. IT debe fijar almacén y empresa en Ajustes.")
        val o = r[0]; val (nombre, campo) = cliente(o)
        return Cabecera(numero, o.txt("id"), nombre, campo, o.txt("cust_country"), o.txt("ord_date"),
            o.optJSONObject("facility_id")?.txt("key").orEmpty(), o.txt("req_ship_date"), o.txt("shipto_name"), o.txt(TRANSPORTE), o.txt(NUM_CLIENTE), o.txt(NUM_DESTINO))
    }

    override fun delCliente(c: Cabecera, enviadas: String, creadas: String): List<Orden> {
        val visor = if (c.transporte.isEmpty()) emptyList() else todo("order_hdr", filtros(TRANSPORTE to c.transporte) + ("values_list" to campos(c.campo)))
        fun igual(t: String) = t.trim().replace(Regex("\\s+"), " ").uppercase()
        fun pedir(vararg f: Pair<String, String>): List<JSONObject> {
            if (c.campo.isEmpty()) return emptyList()
            val p = filtros(*f) + ("values_list" to campos(c.campo))
            return try { todo("order_hdr", mapOf(c.campo to c.cliente) + p) } catch (e: Caido) { throw e } catch (e: ErrorWms) {
                todo("order_hdr", p) // si no deja buscar por nombre: solo por fecha, y el nombre se filtra aquí
            }.filter { igual(it.txt("nombre")) == igual(c.cliente) }
        }
        val l = (visor + pedir("order_shipped_ts__gte" to "${enviadas}T00:00:00") +
            pedir("order_shipped_ts__isnull" to "true", "create_ts__gte" to "${creadas}T00:00:00"))
            .distinctBy { it.txt("wms") }.filter { it.txt("wms") != c.id && it.txt("orden").isNotEmpty() }.take(300)
        val lp = lpnsDe(l.map { it.txt("wms") })
        // Primero las del mismo visor, después las que piden salir el mismo día y luego las más nuevas.
        return l.sortedWith(compareByDescending<JSONObject> { c.transporte.isNotEmpty() && it.txt("transporte") == c.transporte }.thenByDescending { it.txt("pedida") == c.pedida }.thenByDescending { it.txt("fecha") }.thenBy { it.txt("orden") })
            .map { armar(cabecera(it), null, lp[it.txt("wms")].orEmpty()) }
    }

    override fun delTransporte(numero: String): List<Orden> {
        val l = todo("order_hdr", filtros(TRANSPORTE to numero) + ("values_list" to campos("cust_name"))).filter { it.txt("orden").isNotEmpty() }.take(100)
        val lp = lpnsDe(l.map { it.txt("wms") })
        return l.map { armar(cabecera(it), null, lp[it.txt("wms")].orEmpty()) }
    }

    /** Sin filtro de bodega a propósito: un visor puede llevar órdenes de PA1 a PA4. */
    private fun filtros(vararg f: Pair<String, String>) = linkedMapOf(*f).apply { if (empresa.isNotEmpty()) put("company_id__code", empresa); put("ordering", "-create_ts") }
    private fun campos(nombre: String) = "id:wms,order_nbr:orden,cust_country:pais,ord_date:fecha,req_ship_date:pedida,facility_id__code:bodega,shipto_name:destinatario,$TRANSPORTE:transporte,$NUM_CLIENTE:num_cliente,$NUM_DESTINO:num_destino,${nombre.ifEmpty { "cust_name" }}:nombre"
    private fun cabecera(x: JSONObject) = Cabecera(x.txt("orden").uppercase(), x.txt("wms"), x.txt("nombre"), "", x.txt("pais"), x.txt("fecha"), x.txt("bodega"), x.txt("pedida"), x.txt("destinatario"), x.txt("transporte"), x.txt("num_cliente"), x.txt("num_destino"))

    /** LPN y estatus de varias órdenes en pocas consultas. */
    private fun lpnsDe(ids: List<String>): Map<String, Map<String, String>> {
        val (ent, filtro, campo, estado) = CONSULTAS.getValue(consulta)
        return try {
            ids.chunked(40).flatMap { g -> todo(ent, linkedMapOf("${filtro}__in" to g.joinToString(","),
                "values_list" to "$campo:lpn,$estado:estado,$filtro:wms", "ordering" to campo, "distinct" to "1")) }
                .groupBy { it.txt("wms") }.mapValues { limpiar(it.value) }
        } catch (e: Caido) { throw e } catch (e: ErrorWms) { ids.take(30).associateWith { lpns(it) } }
    }

    override fun lpns(id: String) = lpns(id, consulta)

    fun lpns(id: String, cual: String): Map<String, String> {
        val (ent, filtro, campo, estado) = CONSULTAS.getValue(cual)
        return limpiar(todo(ent, linkedMapOf(filtro to id, "values_list" to "$campo:lpn,$estado:estado",
            "ordering" to campo, "distinct" to "1")))
    }

    override fun carga(numero: String): Map<String, Map<String, String>> {
        val p = linkedMapOf("ob_stop_id__load_id__load_nbr" to numero,
            "values_list" to "container_id__container_nbr:lpn,container_id__status_id__description:estado," +
                "container_id__cntr_inv__to_from_inv__order_dtl_id__order_id__order_nbr:orden",
            "ordering" to "container_id__container_nbr", "distinct" to "1")
        if (almacen.isNotEmpty()) p["ob_stop_id__load_id__facility_id__code"] = almacen
        val r = todo("ob_stop_dtl", p)
        if (r.any { it.txt("orden").isEmpty() })
            throw ErrorWms("El transporte $numero tiene bultos sin orden. Escanea las órdenes una por una.")
        return r.groupBy { it.txt("orden").uppercase() }.mapValues { limpiar(it.value) }.filterValues { it.isNotEmpty() }
            .ifEmpty { throw NoExiste("El WMS no tiene la orden ni el transporte $numero.") }
    }
}

/** Datos inventados para practicar sin tocar el WMS. */
class Practica : Fuente {
    private val datos = mapOf("0005" to Triple("Multibrands", 10, 1), "0006" to Triple("Multibrands", 6, 11),
        "0011" to Triple("Multibrands", 3, 501), "0012" to Triple("Multibrands", 2, 411), "0007" to Triple("Cliente de práctica", 48, 101), "0008" to Triple("", 5, 201),
        "0009" to Triple("Cliente a medio cargar", 6, 301), "0010" to Triple("Cliente sin cargar", 4, 401))

    override fun orden(numero: String) = if (sinCeros(numero) == "99") throw Caido("El WMS no responde (práctica).") else datos.entries.firstOrNull { sinCeros(it.key) == sinCeros(numero) }?.let { cab(it.key) }
        ?: throw NoExiste("No existe la orden $numero.")
    override fun delCliente(c: Cabecera, enviadas: String, creadas: String) = datos.keys
        .filter { it != c.id && c.cliente.isNotEmpty() && datos.getValue(it).first == c.cliente }.map { armar(cab(it), null, lpns(it)) }.sortedByDescending { it.transporte == c.transporte }
    override fun delTransporte(numero: String) = datos.keys.map { armar(cab(it), null, lpns(it)) }.filter { it.transporte.isNotEmpty() && it.transporte == numero }
    private fun cab(n: String) = Cabecera(n, n, datos.getValue(n).first, "nombre", mapOf("0005" to "Costa Rica", "0006" to "Nicaragua", "0011" to "Costa Rica")[n].orEmpty(), "2026-12-21", if (n == "0011") "PA2" else "PA1",
        transporte = mapOf("0005" to "0000000500", "0011" to "0000000500", "0006" to "0000000600", "0012" to "0000000600")[n].orEmpty(),
        numCliente = if (datos.getValue(n).first == "Multibrands") "0070000001" else "", numDestino = mapOf("0005" to "0080000001", "0011" to "0080000001", "0006" to "0080000002", "0012" to "0080000002")[n].orEmpty())
    override fun lpns(id: String) = datos.getValue(id).let { (_, n, ini) ->
        (ini until ini + n).map { "LPN" + it.toString().padStart(6, '0') to (if (it in 305..399 || it in 401..499) "Packed" else "Loaded") }.toMap() }
    override fun carga(numero: String) = if (numero == "T100") listOf("0005", "0006").associateWith { lpns(it) }
        else throw NoExiste("No existe la orden ni el transporte $numero. Para practicar usa 0005, 0006, 0007, 0008, 0009, 0010 o T100.")
}
