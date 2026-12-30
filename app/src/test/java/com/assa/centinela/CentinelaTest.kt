package com.assa.centinela

import org.junit.Assert.*
import org.junit.Test
import java.net.URLDecoder

class CentinelaTest {
    private fun lec(l: String) = Lectura(l, "Ana", "2026-12-29 10:00:00", false)
    private fun falla(f: () -> Unit): Exception { try { f() } catch (e: Exception) { return e }; throw AssertionError("Debió fallar") }

    @Test fun conteoCompleto() {
        val c = Conteo(Practica().abrir("T100"), emptyList())
        assertEquals(16, c.total); assertEquals(2, c.ordenes.size)
        assertEquals(Tipo.AJENO, c.clasificar("XYZ").first)
        c.faltan.forEach { assertEquals(Tipo.OK to it, c.clasificar(" ${it.lowercase()}\n")); c.agregar(lec(it)) }
        assertTrue(c.completo); assertEquals(Tipo.REPETIDO, c.clasificar("LPN000001").first)
        c.quitar("LPN000001"); assertFalse(c.completo); assertEquals(listOf("LPN000001"), c.faltan)
    }

    @Test fun prefijosDeCodigo() {
        val c = Conteo(listOf(Orden("1", "1", "X", null, setOf("123456789012345678", "00A"))), emptyList())
        listOf("123456789012345678", "00123456789012345678", "(00)123456789012345678", "]C100123456789012345678").forEach { assertEquals(it, Tipo.OK, c.clasificar(it).first) }
        assertEquals("00A", c.clasificar("00a").second)
    }

    @Test fun cambioEnWms() {
        val c = Conteo(listOf(Orden("1", "1", "X", null, setOf("A", "B"))), listOf(lec("A"), lec("B")))
        assertTrue(c.completo)
        assertFalse(c.reemplazar(listOf(Orden("1", "1", "X", null, setOf("B", "A")))))
        assertTrue(c.reemplazar(listOf(Orden("1", "1", "X", null, setOf("A")))))
        assertFalse(c.completo); assertEquals(listOf("B"), c.sobrantes); assertEquals(1, c.contados)
    }

    @Test fun wmsPaginasCanceladosYErrores() {
        val urls = ArrayList<String>()
        val w = Wms("https://x.example/amb/", "ALM", "", "contenedor") { u ->
            urls += URLDecoder.decode(u, "UTF-8")
            val p = if ("page=2" in u) 2 else 1
            when { "order_hdr" in u -> 200 to """{"results":[{"id":7,"cust_name":null,"dest_facility_id":{"id":1,"key":"Multibrands"}}]}"""
                else -> 200 to """{"page_count":2,"results":[{"lpn":"a$p","estado":"Shipped"},{"lpn":"c$p","estado":"Cancelled"}]}""" }
        }
        val o = w.abrir("0005").single()
        assertEquals("Multibrands", o.cliente); assertEquals(setOf("A1", "A2"), o.lpns)
        assertEquals("https://x.example/amb/wms/lgfapi/v10/entity/order_hdr?order_nbr=0005&facility_id__code=ALM", urls[0])
        assertTrue("cntr_inv__to_from_inv__order_dtl_id__order_id=7" in urls[1])
        fun con(s: Int, b: String = "") = Wms("https://x/a", "", "", "contenedor") { s to b }
        assertTrue(falla { con(404).abrir("1") } is NoExiste)
        assertTrue("permiso" in falla { con(401).abrir("1") }.message!!)
        assertTrue(falla { con(200, "<html>").abrir("1") } is ErrorWms)
        assertTrue("2 órdenes" in falla { con(200, """{"results":[{"id":1},{"id":2}]}""").abrir("1") }.message!!)
        listOf("http://x/a", "https://u:p@x/a", "", "x").forEach { falla { Wms.direccion(it) } }
        assertEquals("https://x/a", Wms.direccion("https://x/a/wms/"))
        falla { codigoValido("1&b=2") }
    }

    @Test fun transportePorWms() {
        val w = Wms("https://x/a", "", "", "contenedor") { u ->
            if ("order_hdr" in u) { if ("T9" in u) 404 to "" else 200 to """{"results":[{"id":3,"cust_name":"Multi"}]}""" }
            else 200 to """{"results":[{"lpn":"L1","estado":"Loaded","orden":"5"},{"lpn":"L2","estado":"Loaded","orden":"6"}]}"""
        }
        val l = w.abrir("T9")
        assertEquals(listOf("5", "6"), l.map { it.numero }); assertEquals(setOf("L2"), l[1].lpns); assertEquals("T9", l[0].carga)
        assertEquals(setOf("L1"), w.refrescar(l)[0].lpns)
    }

    @Test fun clienteAManoYFechas() {
        val o = Practica().abrir("0008").single()
        assertEquals("", o.cliente)
        val r = Practica().refrescar(listOf(o.conCliente("Tienda Colón"))).single()
        assertEquals("Tienda Colón", r.cliente); assertTrue(r.clienteManual)
        val w = Wms("https://x/a", "", "", "contenedor") { u -> 200 to if ("order_hdr" in u) """{"results":[{"id":3,"cust_name":null,"dest_facility_id":null}]}""" else """{"results":[{"lpn":"L1","estado":"Loaded"}]}""" }
        assertEquals("", w.abrir("5").single().cliente)
        assertEquals("29/12/2026 14:35", fechaVista("2026-12-29 14:35:10")); assertEquals("", fechaVista(""))
        assertEquals("2026-01-05", buscable("5/1/2026")); assertEquals("MULTIBRANDS", buscable(" multibrands "))
    }

    @Test fun cerosALaIzquierda() {
        fun c(vararg l: String) = Conteo(listOf(Orden("1", "1", "X", null, l.toSet())), emptyList())
        assertEquals(Tipo.OK to "000123", c("000123").clasificar("123"))
        assertEquals(Tipo.OK to "123", c("123").clasificar("000123"))
        assertEquals(Tipo.OK to "0123", c("0123", "123").clasificar("0123"))
        assertEquals(Tipo.AJENO, c("0123", "00123").clasificar("123").first)
        assertEquals(Tipo.AJENO, c("1230").clasificar("123").first)
        assertEquals("000", sinCeros("000")); assertEquals("A01", sinCeros("00A01"))
        fun w(existe: String) = Wms("https://x/a", "", "", "contenedor") { u -> when {
            "order_nbr=$existe" in u.split("&")[0].substringAfter("?") && u.substringAfter("order_nbr=").substringBefore("&") == existe -> 200 to """{"results":[{"id":9,"cust_name":"M"}]}"""
            "container?" in u -> 200 to """{"results":[{"lpn":"L1","estado":"Loaded"}]}"""
            else -> 404 to "" } }
        assertEquals("5", w("5").abrir("0005").single().numero)
        assertEquals("0005", w("0005").abrir("0005").single().numero)
        assertEquals("0005", Practica().abrir("5").single().numero)
        falla { w("7").abrir("0005") }
        assertEquals("0012345678", w("0012345678").abrir("12345678").single().numero)
    }

    @Test fun etiquetaConDosCodigos() {
        val c = Conteo(listOf(Orden("0012345678", "1", "X", null, setOf("100000000123456"))), emptyList())
        assertEquals(Tipo.ES_ORDEN, c.clasificar("12345678").first); assertEquals(Tipo.ES_ORDEN, c.clasificar("0012345678").first)
        assertEquals(Tipo.AJENO, c.clasificar("0012345679").first); assertEquals(Tipo.OK, c.clasificar("100000000123456").first)
        assertEquals("123456", numeroGrande("100000000123456")); assertEquals("", numeroGrande("LPN000001"))
    }

    @Test fun soloCargadoOEnviado() {
        listOf("Loaded", "SHIPPED ", "Cargado", "Enviado").forEach { assertTrue(it, Estatus.permite(it)) }
        listOf("Packed", "Picked", "", "Partly Loaded", "Not Loaded").forEach { assertFalse(it, Estatus.permite(it)) }
        val o = Practica().abrir("0009").single()
        assertEquals(4, o.lpns.size); assertEquals(2, o.noCargados.size)
        val c = Conteo(listOf(o), emptyList())
        assertEquals(4, c.total)
        assertEquals(Tipo.NO_CARGADO to "LPN000305", c.clasificar("lpn000305")); assertEquals("Packed", c.estadoNoCargado("LPN000305")!!.second)
        assertEquals(Tipo.OK, c.clasificar("LPN000301").first); assertEquals(Tipo.AJENO, c.clasificar("LPN000999").first)
        assertTrue(c.reemplazar(listOf(Orden(o.numero, o.wmsId, o.cliente, null, o.lpns + o.noCargados.keys)))); assertEquals(6, c.total)
        assertTrue("4 en Packed" in falla { Practica().abrir("0010") }.message!!)
        val w = Wms("https://x/a", "", "", "contenedor") { u -> 200 to if ("order_hdr" in u) """{"results":[{"id":3,"cust_name":"M"}]}"""
            else """{"results":[{"lpn":"L1","estado":"Loaded"},{"lpn":"L2","estado":"Packed"},{"lpn":"L3"}]}""" }
        val x = w.refrescar(w.abrir("5")).single()
        assertEquals(setOf("L1"), x.lpns); assertEquals(mapOf("L2" to "Packed", "L3" to ""), x.noCargados)
    }

    @Test fun soloLecturaEnElWms() {
        val f = java.io.File("src/main/java").walk().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        assertTrue(f.isNotEmpty())
        assertEquals(listOf("GET"), Regex("requestMethod\\s*=\\s*\"(\\w+)\"").findAll(f).map { it.groupValues[1] }.toList())
        listOf("doOutput", "HttpPost", "okhttp", "\"POST\"", "\"PUT\"", "\"PATCH\"", "\"DELETE\"").forEach { assertFalse(it, it in f) }
    }

    @Test fun datosAlCerrar() {
        val ob = Exigencia.OBLIGATORIO; val op = Exigencia.OPCIONAL
        assertNotNull(Cierre.revisar("Placa", " ", ob, true)); assertNull(Cierre.revisar("Placa", " ", op, true))
        listOf("AB1234", "123456", "csqu305438-3", "MSCU 1234567").forEach { assertNull(it, Cierre.revisar("Placa", it, ob, true)) }
        assertNotNull(Cierre.revisar("Placa", "AB#12", op, true)); assertNotNull(Cierre.revisar("Placa", "A1", ob, true))
        assertEquals("CSQU3054383", Cierre.codigo("csqu305438-3"))
        assertNotNull(Cierre.revisar("Chofer", "12345", ob, false)); assertNull(Cierre.revisar("Chofer", "José Díaz", ob, false))
        assertNull(Cierre.revisar("Sello", "", Exigencia.OCULTO, true))
        assertEquals(op, Exigencia.de("", op)); assertEquals(ob, Exigencia.de("OBLIGATORIO", op))
    }

    private class Papel : Lienzo {
        var paginas = 0; val textos = ArrayList<String>(); var maxY = 0f
        override fun pagina() { paginas++ }
        override fun texto(t: String, x: Float, y: Float, tam: Float, negrita: Boolean, color: Int) { textos += t; maxY = maxOf(maxY, y); assertTrue(t, x + ancho(t, tam, negrita) <= Informe.ANCHO) }
        override fun caja(x: Float, y: Float, ancho: Float, alto: Float, color: Int) = Unit
        override fun ancho(t: String, tam: Float, negrita: Boolean) = t.length * tam * 0.55f
    }

    @Test fun informe() {
        val l = (1..130).map { Lectura("1000000001" + it.toString().padStart(5, '0'), "Ana Ruiz", "2026-12-29 10:05:00", false) }
        val d = DatosInforme("0012345678", "CLIENTE DE EJEMPLO CON UN NOMBRE BASTANTE LARGO, S.A.", false, "", 132, "2026-12-29 10:00:00", "2026-12-29 11:00:05", "Ana Ruiz", "Ana Ruiz", "AB1234", "José Díaz", "", "Dos cajas dañadas", l, listOf("F1", "F2"), "SEG-01", 7, false)
        val p = Papel(); assertEquals(p.apply { Informe(d, this, 9).dibujar() }.paginas, Informe(d, Papel(), 0).dibujar())
        l.forEach { x -> assertEquals(1, p.textos.count { it == x.lpn }) }
        assertTrue("F2" in p.textos); assertTrue(p.maxY <= Informe.ALTO - 28)
        assertEquals("Entrega_0012345678_20261229_110005.pdf", d.archivo)
        val x = DatosInforme("5", "C", false, "", 1, d.inicio, d.fin, "Ana", "Ana", "AB1", "Luis", "", "", l.take(1), emptyList(), "P", 1, false, "Autorizó Jefe. Motivo: no salió")
        val q = Papel(); Informe(x, q, 1).dibujar()
        assertTrue("ELIMINADA" in q.textos); assertFalse("COMPLETA" in q.textos); assertTrue(q.textos.any { "SIN VALIDEZ" in it })
    }

    @Test fun impresionPcl() {
        assertEquals("192.168.12.53" to 9100, impresora(" 192.168.12.53 ")); assertEquals("ricoh.local" to 9101, impresora("ricoh.local:9101"))
        listOf("", "192.168.12", "192.168.12.300", "a b", "http://1.1.1.1").forEach { falla { impresora(it) } }
        fun abrir(c: ByteArray): List<Byte> { val r = ArrayList<Byte>(); var i = 0
            while (i < c.size) { val n = c[i++].toInt(); if (n >= 0) { repeat(n + 1) { r += c[i++] } } else { repeat(1 - n) { r += c[i] }; i++ } }; return r }
        val azar = java.util.Random(7)
        repeat(200) { k -> val f = ByteArray(300) { if (k % 2 == 0) azar.nextInt(256).toByte() else (azar.nextInt(8) / 7).toByte() }; assertEquals(f.toList(), abrir(Pcl.comprimir(f, 300))) }
    }

    private fun sin(n: String, d: Int, vararg l: String) = Orden(n, "", "Tienda", null, l.toSet(), true, sinWms = true, declarados = d)
    private val a = "100000000000001"; private val b = "100000000000002"; private val z = "100000000000003"

    @Test fun contarSinWms() {
        assertTrue(falla { Practica().abrir("0099") } is Caido)
        listOf(500, 503, 302, 401).forEach { s -> assertTrue("$s", falla { Wms("https://x/a", "", "", "contenedor") { s to "" }.abrir("1") } is Caido) }
        assertTrue(falla { Wms("https://x/a", "", "", "contenedor") { throw java.io.IOException() }.abrir("1") } is Caido)
        assertFalse(falla { Practica().abrir("7777") } is Caido)
        val c = Conteo(listOf(sin("0012345678", 2), sin("0012345679", 1)), emptyList())
        assertEquals(3, c.total); assertEquals("0012345679", c.activa)
        assertEquals(Tipo.ES_ORDEN, c.clasificar("12345678").first); assertTrue(c.activar("12345678")); assertEquals("0012345678", c.activa)
        assertEquals(Tipo.NO_ES_LPN, c.clasificar("0012345670").first); assertEquals(Tipo.NO_ES_LPN, c.clasificar("7501234567890").first)
        assertEquals(Tipo.OK to a, c.clasificar(a)); assertEquals("0012345678", c.agregar(lec(a)))
        assertEquals(Tipo.REPETIDO, c.clasificar(a).first); assertEquals(2, c.pendientes)
        c.agregar(lec(b)); assertEquals(Tipo.SOBRA, c.clasificar(z).first); assertFalse(c.completo)
        c.activar("0012345679"); assertEquals(Tipo.OK, c.clasificar(z).first); c.agregar(lec(z)); assertTrue(c.completo)
        c.quitar(z); assertFalse(c.completo); assertEquals(0, c.ordenes[1].lpns.size)
        assertTrue(c.conocido(a)); assertTrue(c.conocido("12345678")); assertFalse(c.conocido("555555"))
    }

    private fun wms(vararg l: Pair<String, String>) = Wms("https://x/a", "", "", "contenedor") { u ->
        if ("order_hdr" in u) (if ("order_nbr=0012345678" in u) 200 to """{"results":[{"id":3,"cust_name":"Tienda SA"}]}""" else 404 to "")
        else 200 to """{"results":[${l.joinToString { """{"lpn":"${it.first}","estado":"${it.second}"}""" }}]}""" }

    @Test fun elWmsVuelve() {
        val o = sin("12345678", 2, a, b)
        assertEquals("Coincide con el WMS: 2 bultos. Destino en el WMS: Tienda SA.", wms(a to "Loaded", b to "Shipped").conciliar(o))
        val r = wms(a to "Packed", z to "Loaded").conciliar(o)
        listOf("NO COINCIDE", "No son de esta entrega (1): $b", "Sin cargar ni enviar en el WMS (1): $a", "no contados (1): $z").forEach { assertTrue("$it / $r", it in r) }
        assertTrue("no tiene la entrega" in wms().conciliar(sin("99999999", 1, a)))
        val c = Conteo(listOf(o), listOf(lec(a), lec(b)))
        val n = wms(a to "Loaded", b to "Loaded").refrescar(c.ordenes)
        assertEquals("0012345678", n[0].numero); assertFalse(n[0].sinWms); assertEquals("Tienda SA", n[0].cliente); assertFalse(n[0].clienteManual)
        assertFalse(c.reemplazar(n)); assertTrue(c.completo)
        val e = Conteo(listOf(o), listOf(lec(a), lec(b)))
        assertTrue(e.reemplazar(wms(a to "Loaded", z to "Loaded").refrescar(e.ordenes))); assertEquals(listOf(b), e.sobrantes); assertEquals(listOf(z), e.faltan)
    }

    @Test fun informeSinWms() {
        fun d(n: Int, r: String) = DatosInforme("5", "C", true, "", 2, "2026-12-29 10:00:00", "2026-12-29 11:00:05", "Ana", "Ana", "AB1", "Luis", "", "falta uno", listOf(lec(a), lec(b)).take(n), emptyList(), "P", 1, false, "", "V123", "T456", true, r)
        val p = Papel(); Informe(d(1, ""), p, 1).dibujar()
        listOf("INCOMPLETA", "1 de 2", "V123", "T456", "Pendiente de confirmar con el WMS.").forEach { assertTrue(it, it in p.textos) }
        val q = Papel(); Informe(d(2, "Coincide con el WMS: 2 bultos."), q, 1).dibujar(); assertTrue("COMPLETA" in q.textos)
    }

    /** Forma real de order_hdr en el WMS (30/12/2026), con nombres inventados: tres órdenes, dos países y dos bodegas. */
    @Test fun ordenesDelMismoCliente() {
        val urls = ArrayList<String>()
        fun cab(id: Int, n: String, p: String, b: String) = """{"id":$id,"order_nbr":"$n","status_id":90,"facility_id":{"id":2,"key":"$b","url":"u"},"dest_facility_id":null,"cust_name":"TRADE CORP","cust_country":"$p","cust_nbr":"0080000$id","shipto_name":"(X) TIENDA","ord_date":"2026-12-21","req_ship_date":"2026-12-30","destination_company_id":{"id":9,"key":"0080000$id"}}"""
        fun fila(id: Int, n: String, p: String, b: String, ped: String = "2026-12-30", nom: String = "TRADE CORP") = """{"wms":$id,"orden":"$n","pais":"$p","fecha":"2026-12-21","pedida":"$ped","bodega":"$b","nombre":"$nom"}"""
        fun w(almacen: String = "", nombre: Int = 200, enLote: Int = 200, todoCae: Boolean = false) = Wms("https://x/a", almacen, "", "contenedor") { u0 -> val u = URLDecoder.decode(u0, "UTF-8"); urls += u; when {
            todoCae && "gte" in u -> 503 to ""
            "container?" in u && "order_id__in=" in u -> if (enLote != 200) enLote to "" else 200 to """{"results":[{"lpn":"A1","estado":"Shipped","wms":197},{"lpn":"A2","estado":"Shipped","wms":197},{"lpn":"B1","estado":"Loaded","wms":198},{"lpn":"C1","estado":"Packed","wms":199}]}"""
            "container?" in u -> 200 to """{"results":[{"lpn":"Z${u.substringAfter("order_id=").substringBefore("&")}","estado":"Shipped"}]}"""
            "gte" in u && "cust_name=" in u && nombre != 200 -> nombre to ""
            "order_shipped_ts__gte" in u -> 200 to """{"results":[${fila(150, "0080190150", "Panama", "PA1", "2026-12-24")},${fila(197, "0080190197", "Costa Rica", "PA1")},${fila(196, "0080190196", "Nicaragua", "PA1")},${fila(300, "0080190300", "Peru", "PA1", nom = "OTRO")}]}"""
            "isnull" in u -> 200 to """{"results":[${fila(198, "0080190198", "Costa Rica", "PA2")},${fila(199, "0080190199", "Costa Rica", "PA2")}]}"""
            "facility_id__code=PA1" in u && "0080190198" in u -> 404 to ""
            "order_nbr=0080190196" in u -> 200 to """{"results":[${cab(196, "0080190196", "Nicaragua", "PA1")}]}"""
            "order_nbr=0080190198" in u -> 200 to """{"results":[${cab(198, "0080190198", "Costa Rica", "PA2")}]}"""
            else -> 404 to "" } }
        val f = w(); val o = f.abrir("80190196").single()
        assertEquals("0080190196", o.numero); assertEquals("TRADE CORP, Nicaragua", o.destino); assertEquals("NICARAGUA · 21/12 · Enviado · PA1", o.resumen)
        val l = f.delCliente(f.orden("0080190196"), "2026-12-20", "2026-11-15")
        assertEquals(listOf("0080190197", "0080190198"), l.map { it.numero }) // sin la escaneada, la de otro cliente ni las que no tienen LPN cargados
        assertEquals("COSTA RICA · 21/12 · Enviado · PA1", l[0].resumen); assertEquals("COSTA RICA · 21/12 · Cargado · PA2", l[1].resumen); assertEquals(2, l[0].meta)
        assertTrue(urls.any { "cust_name=TRADE CORP" in it && "order_shipped_ts__gte=2026-12-20T00:00:00" in it }); assertFalse(urls.any { "gte" in it && "facility_id=" in it })
        val sinNombre = w(nombre = 400); assertEquals(listOf("0080190197", "0080190198"), sinNombre.delCliente(sinNombre.orden("0080190196"), "a", "b").map { it.numero })
        val uno = w(enLote = 400); assertEquals("0080190150", uno.delCliente(uno.orden("0080190196"), "a", "b").last().numero)
        assertTrue(falla { val x = w(todoCae = true); x.delCliente(x.orden("0080190196"), "a", "b") } is Caido)
        assertEquals("PA2", w(almacen = "PA1").abrir("80190198").single().bodega) // está en otra bodega
        assertTrue(falla { w().abrir("0080199999") } is NoExiste)
        assertEquals(listOf("0006", "0011"), Practica().let { it.delCliente(it.orden("5"), "", "") }.map { it.numero }.sorted())
    }

    @Test fun versionConNovedades() {
        assertEquals(java.io.File("../version.txt").readText().trim(), Novedades.LISTA.first().first)
        assertTrue(Novedades.LISTA.all { it.second.isNotEmpty() })
    }

    @Test fun csvYClaves() {
        assertEquals("\uFEFF'=1+1;\"a;b\";\r\n", Csv.texto(listOf(listOf("=1+1", "a;b", null))))
        listOf("corta", "12345678", "aaaaaaaa", "Centinela1", "xluisx99").forEach { assertNotNull(it, Claves.debil(it, "luis")) }
        assertNull(Claves.debil("Rampa-7391", "luis"))
    }
}
