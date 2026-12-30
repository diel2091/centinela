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

class Cabecera(val numero: String, val id: String, val cliente: String)

interface Fuente {
    fun orden(numero: String): Cabecera
    /** LPN -> estatus */
    fun lpns(id: String): Map<String, String>
    /** Orden -> (LPN -> estatus) de un transporte (load). */
    fun carga(numero: String): Map<String, Map<String, String>>
}

private fun armar(numero: String, id: String, cliente: String, carga: String?, todos: Map<String, String>, manual: Boolean = false) =
    Orden(numero, id, cliente, carga, todos.filterValues(Estatus::permite).keys.toSet(), manual, todos.filterValues { !Estatus.permite(it) })

/** Tal como se leyó y, si no aparece, sin los ceros a la izquierda. */
private fun formas(c: String) = listOf(c, sinCeros(c)).distinct()
/** En las etiquetas la orden lleva 10 dígitos (00XXXXXXXX): también se prueba completando esos ceros. */
fun Fuente.ordenFlexible(codigo: String) = (formas(codigo) + listOf(codigo).filter { c -> c.all { it.isDigit() } }.map { it.padStart(10, '0') })
    .distinct().firstNotNullOfOrNull { try { orden(it) } catch (e: NoExiste) { null } }

/** Busca primero como orden y, si no existe, como transporte. */
fun Fuente.abrir(codigo: String): List<Orden> {
    val o = ordenFlexible(codigo)
    val l = if (o != null) listOf(armar(o.numero, o.id, o.cliente, null, lpns(o.id))) else {
        val (num, m) = formas(codigo).firstNotNullOfOrNull { c -> try { c to carga(c) } catch (e: NoExiste) { null } }
            ?: throw NoExiste("No existe la orden ni el transporte $codigo.")
        m.toSortedMap().map { (n, lp) -> orden(n).let { armar(n, it.id, it.cliente, num, lp) } }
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
        armar(it.numero, it.wmsId, it.cliente, it.carga,
            if (it.carga != null) cargas[it.carga]?.get(it.numero).orEmpty() else lpns(it.wmsId), it.clienteManual)
    }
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
                throw ErrorWms("El WMS tardó demasiado en responder. Intenta de nuevo.")
            } catch (e: IOException) {
                throw ErrorWms("No hay conexión con el WMS. Revisa el Wi-Fi.")
            }
            when (estado) {
                200 -> Unit
                404 -> return filas
                401, 403 -> throw ErrorWms("El WMS rechazó el usuario del API o le falta permiso. Avisa a IT.")
                429 -> throw ErrorWms("El WMS está limitando las consultas. Espera un momento.")
                else -> throw ErrorWms("El WMS respondió con error $estado. Avisa a IT.")
            }
            val d = try { JSONObject(cuerpo) } catch (e: JSONException) {
                throw ErrorWms("El WMS respondió algo que no se pudo leer. Avisa a IT.")
            }
            d.optJSONArray("results")?.let { a -> for (i in 0 until a.length()) filas += a.getJSONObject(i) }
            if (pagina >= d.optInt("page_count", 1)) return filas
            // Nunca devolver una lista cortada: daría un conteo falso.
            if (++pagina > 100) throw ErrorWms("La consulta trae demasiados bultos. Avisa a IT.")
        }
    }

    private fun JSONObject.txt(k: String) = if (isNull(k)) "" else opt(k)?.toString().orEmpty().trim()

    private fun cliente(o: JSONObject): String {
        listOf("cust_name", "shipto_name", "dest_company_name", "cust_nbr").forEach { k ->
            o.txt(k).let { if (it.isNotEmpty()) return it }
        }
        listOf("dest_facility_id", "shipto_facility_id", "dest_company_id").forEach { k ->
            o.optJSONObject(k)?.txt("key")?.let { if (it.isNotEmpty()) return it }
        }
        return "" // se le pide al agente
    }

    private fun limpiar(filas: List<JSONObject>) = filas
        .filter { !it.txt("estado").lowercase().startsWith("cancel") }
        .filter { it.txt("lpn").isNotEmpty() }.associate { it.txt("lpn").uppercase() to it.txt("estado") }.toSortedMap()

    override fun orden(numero: String): Cabecera {
        val p = linkedMapOf("order_nbr" to numero)
        if (almacen.isNotEmpty()) p["facility_id__code"] = almacen
        if (empresa.isNotEmpty()) p["company_id__code"] = empresa
        val r = todo("order_hdr", p)
        if (r.isEmpty()) throw NoExiste("El WMS no tiene la orden $numero.")
        if (r.size > 1) throw ErrorWms("Hay ${r.size} órdenes con el número $numero. IT debe fijar almacén y empresa en Ajustes.")
        return Cabecera(numero, r[0].txt("id"), cliente(r[0]))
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
        "0007" to Triple("Cliente de práctica", 48, 101), "0008" to Triple("", 5, 201),
        "0009" to Triple("Cliente a medio cargar", 6, 301), "0010" to Triple("Cliente sin cargar", 4, 401))

    override fun orden(numero: String) = datos.entries.firstOrNull { sinCeros(it.key) == sinCeros(numero) }?.let { Cabecera(it.key, it.key, it.value.first) }
        ?: throw NoExiste("No existe la orden $numero.")
    override fun lpns(id: String) = datos.getValue(id).let { (_, n, ini) ->
        (ini until ini + n).map { "LPN" + it.toString().padStart(6, '0') to (if (it in 305..399 || it > 400) "Packed" else "Loaded") }.toMap() }
    override fun carga(numero: String) = if (numero == "T100") listOf("0005", "0006").associateWith { lpns(it) }
        else throw NoExiste("No existe la orden ni el transporte $numero. Para practicar usa 0005, 0006, 0007, 0008, 0009, 0010 o T100.")
}
