package com.assa.centinela

import android.content.Intent
import android.graphics.Color
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.app.AlertDialog

class EntrarActivity : Pantalla() {
    override val nivel = -1
    override fun armar() {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        Escaner.configurar(this)
        if (Sesion.vigente()) { seguir(); return }
        val nuevo = !datos.hayUsuarios()
        val c = cuerpo()
        c.mas(ImageView(this).apply { setImageResource(R.mipmap.icono) }, 16, alto = dp(64))
        c.mas(texto("Centinela", 26f, negrita = true).apply { gravity = Gravity.CENTER }, 4)
        c.mas(texto(if (nuevo) "Crea el administrador de esta PDT" else "Control de salida de mercancía", 15f, SUAVE).apply { gravity = Gravity.CENTER }, 0)
        val us = campo("Usuario"); val nom = campo("Nombre completo"); val cl = campo("Contraseña", clave = true); val rep = campo("Repite la contraseña", clave = true)
        c.mas(us, 16); if (nuevo) c.mas(nom); c.mas(cl); if (nuevo) c.mas(rep)
        fun ir() {
            val u = us.text.toString().trim(); val k = cl.text.toString()
            if (u.isEmpty() || k.isEmpty()) return
            if (nuevo && k != rep.text.toString()) return avisar("Las contraseñas no coinciden.")
            fondo("Entrando…", { (if (nuevo) datos.crearUsuario(u, nom.text.toString(), "admin", k, false) else null) to (if (datos.hayUsuarios()) datos.entrar(u, k) else null) }) { (e, x) ->
                cl.setText(""); rep.setText("")
                if (x == null) avisar(e ?: "Usuario o contraseña incorrectos. Tras 5 intentos fallidos la cuenta se bloquea 15 minutos.")
                else { Sesion.u = x; Sesion.tocar(); if (x.cambiar) cambiarClave(true) { seguir() } else seguir() }
            }
        }
        val b = boton(if (nuevo) "Crear y entrar" else "Entrar", true, ::ir)
        c.mas(b, 14, alto = dp(48))
        (if (nuevo) rep else cl).setOnEditorActionListener { _, _, e -> if (e == null || e.action == KeyEvent.ACTION_DOWN) ir(); true }
        c.mas(texto("Versión $version, compilación ${getString(R.string.compilacion)}", 13f, SUAVE).apply { gravity = Gravity.CENTER }, 16)
    }
    private fun seguir() { startActivity(Intent(this, InicioActivity::class.java)); finish() }
}

/** Compartido por la primera entrada y el menú. */
fun Pantalla.cambiarClave(obligado: Boolean, listo: () -> Unit) {
    val a = campo("Contraseña actual", clave = true); val n = campo("Contraseña nueva (mínimo 8)", clave = true); val r = campo("Repite la nueva", clave = true)
    val u = Sesion.u ?: return
    val d = formulario(if (obligado) "Elige tu contraseña" else "Cambiar contraseña", "Guardar", listOf(a, n, r)) { d ->
        when {
            n.text.toString() != r.text.toString() -> avisar("Las dos contraseñas nuevas no coinciden.")
            n.text.toString() == a.text.toString() -> avisar("La contraseña nueva debe ser distinta.")
            else -> trabajar("Guardando…", { val db = Datos.de(this); if (!db.claveCorrecta(u, a.text.toString())) "La contraseña actual no es correcta." else db.ponerClave(u, n.text.toString(), false) }) { e ->
                if (e != null) avisar(e) else { d.setOnDismissListener(null); d.dismiss(); listo() }
            }
        }
        false
    }
    if (obligado) { d.setCanceledOnTouchOutside(false); d.setOnDismissListener { Sesion.u = null } }
}

class InicioActivity : Pantalla() {
    private val lista = Lista<Verif> { v -> renglon(v.clientes, "Órdenes ${v.ordenes}\n${v.agente}, ${fechaVista(v.creada)}", texto("${v.contados}/${v.total}", 20f, negrita = true)) }
    private lateinit var cod: EditText
    private lateinit var pend: android.widget.TextView
    @Volatile private var malas = ""

    override fun armar() {
        barra("Centinela $version", ::menu)
        val c = columna(12); raiz.mas(c, 0)
        c.mas(texto("Escanea el visor o una orden", 14f, SUAVE), 0)
        cod = campo("Ej. 0005", mayus = true)
        cod.setOnEditorActionListener { _, _, e -> if (e == null || e.action == KeyEvent.ACTION_DOWN) abrir(cod.text.toString()); true }
        c.mas(LinearLayout(this).apply { mas(cod, peso = 1f, alto = dp(48)); mas(boton("Abrir", true) { abrir(cod.text.toString()) }, alto = dp(48)) }, 4)
        pend = texto("", 13f, AMBAR); c.mas(pend)
        c.mas(texto("En curso", 16f, negrita = true), 8)
        val vacio = texto("No hay verificaciones abiertas.", 15f, SUAVE).apply { setPadding(dp(12), 0, dp(12), 0) }
        raiz.mas(vacio, 0)
        raiz.mas(ListView(this).apply { adapter = lista; emptyView = vacio; setOnItemClickListener { _, _, p, _ -> ir(lista.items[p].id) } }, 0, 1f)
        alEscanear = { cod.setText(sinCeros(it)); abrir(it) }
    }

    override fun refrescar() {
        val practica = !config.real; val c = config
        fondo(null, { datos.abiertas(practica) }) { lista.items = it }
        fondo(null, {
            try { Conciliador.revisar(datos, c) } catch (e: Exception) { }
            try { Red.enviar(datos, c) } catch (e: Exception) { }
            malas = datos.porConciliar().filter { "NO COINCIDE" in it.conciliacion }.joinToString { it.ordenes }
            datos.porEnviar().size
        }) {
            pend.text = when { it == 0 -> ""; !c.carpetaLista -> "$it verificaciones guardadas solo en esta PDT: falta el usuario de la carpeta de red"; else -> "$it verificaciones por enviar a la carpeta de red" }
            if (malas.isNotEmpty()) pend.text = "Contadas sin WMS que NO COINCIDEN: $malas. Avisa al supervisor.\n${pend.text}".trim()
            pend.visibility = if (pend.text.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    private fun ir(id: Long) { cod.setText(""); startActivity(Intent(this, ConteoActivity::class.java).putExtra("id", id)) }
    private var buscando = false
    private fun abrir(t: String) {
        if (buscando || t.isBlank()) return
        buscando = true
        abrirOrden(t, null, { buscando = false }) { ir(it) }
    }

    private fun menu() {
        val u = Sesion.u ?: return
        val op = arrayListOf<Pair<String, () -> Unit>>()
        fun pantalla(c: Class<*>): () -> Unit = { startActivity(Intent(this, c)) }
        if (u.nivel >= 1) op += "Historial" to pantalla(HistorialActivity::class.java)
        if (u.nivel >= 2) { op += "Usuarios" to pantalla(UsuariosActivity::class.java); op += "Ajustes" to pantalla(AjustesActivity::class.java) }
        op += "Imprimir informe" to {
            fondo(null, { datos.cerradas() }) { l ->
                if (l.isEmpty()) avisar("Todavía no hay verificaciones cerradas en esta PDT.")
                else AlertDialog.Builder(this).setTitle("¿Cuál imprimir?").setItems(l.map { "${it.ordenes}\n${it.clientes}, ${fechaVista(it.cerrada)}" }.toTypedArray()) { _, i -> imprimirInforme(l[i].id) }.show()
            }
        }
        op += "Versión y novedades" to {
            AlertDialog.Builder(this).setTitle("Centinela $version, compilación ${getString(R.string.compilacion)}").setMessage(Novedades.texto()).setPositiveButton("Listo", null).show()
            Unit
        }
        op += "Cambiar contraseña" to { cambiarClave(false) { avisar("Contraseña cambiada.") } }
        op += "Salir" to { datos.auditar("salida"); Sesion.u = null; startActivity(Intent(this, EntrarActivity::class.java)); finish() }
        AlertDialog.Builder(this).setTitle(u.nombre).setItems(op.map { it.first }.toTypedArray()) { _, i -> op[i].second() }.show()
    }
}

/** Manda a la Ricoh el informe de cada entrega de la verificación. fin: al terminar o al cancelar. */
fun Pantalla.imprimirInforme(id: Long, fin: () -> Unit = {}) {
    val db = Datos.de(this); val cfg = Config(this)
    trabajar("Imprimiendo…", {
        val l = db.informes(db.verif(id), cfg.pdt)
        Impresion.imprimir(cfg.impresora, l)
        db.auditar("informe impreso", "Verificación $id en ${cfg.impresora}")
        l.size
    }, { e ->
        AlertDialog.Builder(this).setMessage(mensajeDe(e)).setCancelable(false).setNegativeButton("Dejarlo así") { _, _ -> fin() }
            .setPositiveButton("Reintentar") { _, _ -> imprimirInforme(id, fin) }.show()
    }) { n -> avisar(if (n == 1) "Informe enviado a la impresora." else "Se enviaron $n informes a la impresora, uno por entrega.", fin) }
}

/** Encabezado de un visor dentro de la lista: al tocarlo marca o desmarca todas sus órdenes. */
private class Grupo(val transporte: String, val l: List<Candidata>) { val libres = l.filter { it.bloqueo.isEmpty() } }

/** Una orden de la lista. previa: cuándo se verificó antes en esta PDT. bloqueo: por qué no se puede escoger, o vacío. */
class Candidata(val o: Orden, val previa: String, var marcada: Boolean, val bloqueo: String = "")
private class Hallazgo(val lista: List<Candidata>, val abierta: Pair<Orden, Verif>?, val fallo: String)

/** Trae del WMS la orden (o transporte) y las demás del mismo nombre de cliente. */
private fun Pantalla.buscarOrden(t: String, error: (Exception) -> Unit, listo: (Hallazgo) -> Unit) {
    val db = Datos.de(this); val cfg = Config(this); val practica = !cfg.real
    fun ver(o: Orden, m: Boolean): Pair<Candidata, Verif?> {
        val p = db.previas(o, practica)
        val a = p.firstOrNull { it.estado == "abierta" }
        val no = when {
            a != null -> "YA ESTÁ EN UN CONTEO EN CURSO (${a.contados}/${a.total})"
            o.lpns.isEmpty() && o.noCargados.isNotEmpty() -> "SIN CARGAR EN EL WMS: ${Estatus.resumen(o.noCargados.values)}"
            o.lpns.isEmpty() -> "SIN LPN EN EL WMS"
            else -> ""
        }
        return Candidata(o, p.firstOrNull { it.cerrada.isNotEmpty() }?.cerrada?.let(::fechaVista).orEmpty(), m && no.isEmpty(), no) to a
    }
    trabajar("Buscando en el WMS…", {
        val f = cfg.fuente(); var fallo = ""
        val suyas = f.abrir(codigoValido(t)).map { ver(it, true) }
        val abierta = suyas.firstOrNull { it.second != null }?.let { (c, v) -> c.o to v!! }
        // Si esta consulta falla no se detiene nada: se avisa en la lista y se agregan a mano.
        val otras = if (suyas[0].first.o.carga != null) emptyList() else try {
            fun hace(d: Int) = fecha(System.currentTimeMillis() - d * 86_400_000L).take(10)
            f.delCliente(f.orden(suyas[0].first.o.numero), hace(cfg.dias), hace(maxOf(45, cfg.dias)))
                .filter { x -> suyas.none { it.first.o.wmsId == x.wmsId } }
                // Las que no tienen ni un LPN solo interesan si son del mismo visor.
                .filter { it.lpns.isNotEmpty() || it.noCargados.isNotEmpty() || (it.transporte.isNotEmpty() && it.transporte == suyas[0].first.o.transporte) }
                .map { ver(it, it.transporte.isNotEmpty() && it.transporte == suyas[0].first.o.transporte && db.previas(it, practica).isEmpty()) }
        } catch (e: ErrorWms) { fallo = e.message.orEmpty(); emptyList() }
        Hallazgo((suyas + otras).map { it.first }, abierta, fallo)
    }, error, listo)
}

/** Consulta el WMS, deja escoger qué órdenes se van y las guarda. Lo usan Inicio y Conteo. */
fun Pantalla.abrirOrden(t: String, verif: Long?, fin: () -> Unit, listo: (Long) -> Unit) {
    val db = Datos.de(this); val practica = !Config(this).real
    var destino = verif
    fun guardar(l: List<Orden>) {
        fun ya(o: List<Orden>) = trabajar("Guardando…", { db.agregarOrdenes(destino, o, practica) }, { avisar(mensajeDe(it)) }, listo)
        val sin = l.filter { it.cliente.isEmpty() }
        if (sin.isEmpty()) ya(l) else pedirCliente(sin.joinToString { it.numero }, "") { c -> ya(l.map { if (it.cliente.isEmpty()) it.conCliente(c) else it }) }
    }
    buscarOrden(t, { e ->
        fin()
        if (e is Caido || e is NoExiste) manual(t, e, verif, listo) { elegirOrdenes(listOf(it), "", verif, ::guardar) } else avisar(mensajeDe(e))
    }) { h ->
        fin()
        val a = h.abierta
        val hay = h.lista.any { it.bloqueo.isEmpty() }
        when {
            a == null -> elegirOrdenes(h.lista, h.fallo, verif, ::guardar)
            verif != null && a.second.id != verif -> avisar("La orden ${a.first.numero} ya está en otra verificación en curso de esta PDT.")
            verif != null && !hay -> avisar("La orden ${a.first.numero} ya está en esta verificación y no hay más órdenes por agregar.")
            verif != null -> elegirOrdenes(h.lista, h.fallo, verif, ::guardar)
            // Antes se iba directo al conteo sin decir nada, y parecía que no había más órdenes.
            else -> AlertDialog.Builder(this).setTitle("Orden ${a.first.numero}")
                .setMessage("Ya está en un conteo en curso: ${a.second.contados} de ${a.second.total} bultos.\nÓrdenes: ${a.second.ordenes}")
                .setPositiveButton("Continuar conteo") { _, _ -> listo(a.second.id) }
                .setNegativeButton("Agregarle más órdenes") { _, _ -> destino = a.second.id; elegirOrdenes(h.lista, h.fallo, destino, ::guardar) }.show()
        }
    }
}

/**
 * Lista a pantalla completa, de una columna, para la MC3300. Se marca tocando la tarjeta, con flechas y Enter,
 * o escaneando la orden. Escanear una que no está la agrega, con las demás de su cliente.
 */
fun Pantalla.elegirOrdenes(inicial: List<Candidata>, fallo: String, verif: Long?, listo: (List<Orden>) -> Unit) {
    val cands = ArrayList(inicial)
    var filas = listOf<Any>() // String = nombre del cliente, Candidata = tarjeta
    val antes = alEscanear
    val d = android.app.Dialog(this, android.R.style.Theme_Material_Light_NoActionBar)
    val caja = columna().apply { setBackgroundColor(0xFFF5F6F7.toInt()) }
    val aviso = texto("", 14f, AMBAR).apply { setBackgroundColor(AMBAR2); setPadding(dp(12), dp(6), dp(12), dp(6)) }
    val total = texto("", 20f, negrita = true).apply { gravity = Gravity.CENTER }

    fun tarjeta(c: Candidata) = columna().apply {
        setPadding(dp(8), dp(3), dp(8), dp(3))
        mas(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(64); setPadding(dp(10), dp(8), dp(12), dp(8))
            background = if (c.bloqueo.isNotEmpty()) forma(0xFFEFF2F5.toInt(), LINEA) else if (c.marcada) forma(0xFFE3F0FF.toInt(), AZUL) else forma(Color.WHITE, LINEA)
            if (c.bloqueo.isEmpty()) mas(texto(if (c.marcada) "✔" else "", 20f, Color.WHITE, true).apply { gravity = Gravity.CENTER; minWidth = dp(32); minHeight = dp(32)
                background = if (c.marcada) forma(AZUL, AZUL, 6) else forma(Color.WHITE, 0xFF758CA4.toInt(), 6) })
            mas(columna().apply {
                mas(LinearLayout(context).apply {
                    mas(texto(c.o.numero, 19f, negrita = true).apply { setSingleLine() }, peso = 1f)
                    if (c.bloqueo.isEmpty()) mas(texto("${c.o.meta} ${if (c.o.meta == 1) "bulto" else "bultos"}", 16f, negrita = true))
                }, 0)
                mas(texto(if (c.o.sinWms) "MANUAL, SIN WMS" else c.o.resumen, 15f, if (c.o.sinWms) AMBAR else SUAVE), 0)
                if (c.o.destinatario.isNotEmpty()) mas(texto(c.o.destinatario + if (c.o.numDestino.isEmpty()) "" else " · ${sinCeros(c.o.numDestino)}", 14f, TINTA), 0)
                if (c.bloqueo.isNotEmpty()) mas(texto(c.bloqueo, 14f, ROJO, true), 0)
                if (c.previa.isNotEmpty()) mas(texto("YA VERIFICADA ${c.previa}", 14f, ROJO, true), 0)
            }, peso = 1f)
        }, 0)
    }
    val adaptador = object : android.widget.BaseAdapter() {
        override fun getCount() = filas.size
        override fun getItem(p: Int) = filas[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun areAllItemsEnabled() = false
        override fun isEnabled(p: Int) = when (val f = filas[p]) { is Candidata -> f.bloqueo.isEmpty(); is Grupo -> f.libres.isNotEmpty(); else -> false }
        override fun getView(p: Int, v: View?, g: android.view.ViewGroup): View = when (val f = filas[p]) {
            is Candidata -> tarjeta(f)
            is Grupo -> texto((if (f.libres.isNotEmpty() && f.libres.all { it.marcada }) "☑" else "☐") + "  Visor, transporte ${sinCeros(f.transporte)} (${f.l.size} ${if (f.l.size == 1) "orden" else "órdenes"})", 16f, AZUL, true).apply { minHeight = dp(44); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(6), dp(12), 0) }
            else -> texto(f.toString(), 17f, negrita = true).apply { setPadding(dp(12), dp(10), dp(12), dp(4)) }
        }
    }
    val lista = ListView(this).apply {
        adapter = adaptador; divider = null; isDrawSelectorOnTop = true
        selector = android.graphics.drawable.ColorDrawable(0x330070F2)
    }
    fun pintar(ver: Candidata? = null) {
        Sesion.tocar()
        filas = cands.groupBy { it.o.cliente }.flatMap { (c, l) -> listOf<Any>(c.ifEmpty { "Cliente por escribir" } + (l.map { it.o.numCliente }.distinct().singleOrNull()?.takeIf { it.isNotEmpty() }?.let { "\nCliente ${sinCeros(it)}" } ?: "")) + l.groupBy { it.o.transporte }.flatMap { (t, g) -> (if (t.isEmpty()) emptyList() else listOf<Any>(Grupo(t, g))) + g.sortedBy { it.bloqueo.isNotEmpty() } } } +
            (if (cands.size == 1 && aviso.visibility == View.GONE) listOf<Any>("No hay más órdenes de este visor ni de este cliente.") else emptyList())
        adaptador.notifyDataSetChanged()
        val m = cands.filter { it.marcada }
        total.text = "${m.size} ${if (m.size == 1) "orden" else "órdenes"} · ${m.sumOf { it.o.meta }} bultos"
        if (ver != null) lista.setSelection(maxOf(0, filas.indexOf(ver) - 1))
    }
    fun avisoDe(f: String) { aviso.text = "No se pudieron buscar las demás órdenes del cliente. Agrégalas escaneándolas.\n$f"; aviso.visibility = if (f.isEmpty()) View.GONE else View.VISIBLE }
    var ocupado = false
    fun sumar(l: List<Candidata>) {
        val nuevas = l.filter { n -> cands.none { sinCeros(it.o.numero) == sinCeros(n.o.numero) } }
        cands += nuevas
        l.filter { it.marcada }.forEach { x -> cands.first { sinCeros(it.o.numero) == sinCeros(x.o.numero) }.marcada = true }
        pintar(cands.lastOrNull { c -> l.any { it.marcada && sinCeros(it.o.numero) == sinCeros(c.o.numero) } })
    }
    fun agregar(t: String) {
        val cod = t.trim().uppercase()
        if (ocupado || cod.isEmpty()) return
        cands.firstOrNull { sinCeros(it.o.numero) == sinCeros(cod) }?.let {
            if (it.bloqueo.isNotEmpty()) { Sonidos.de(this).error(); return avisar("Orden ${it.o.numero}\n\n${it.bloqueo}") }
            it.marcada = true; Sonidos.de(this).ok(); return pintar(it) }
        ocupado = true
        buscarOrden(cod, { e ->
            ocupado = false
            if (e is Caido || e is NoExiste) manual(cod, e, verif, null) { sumar(listOf(it)) } else { Sonidos.de(this).error(); avisar(mensajeDe(e)) }
        }) { h ->
            ocupado = false
            if (h.abierta != null && h.lista.none { it.marcada }) { Sonidos.de(this).error(); avisar("La orden ${h.abierta.first.numero} ya está en una verificación en curso de esta PDT.") }
            else { Sonidos.de(this).ok(); if (h.fallo.isNotEmpty()) avisoDe(h.fallo); sumar(h.lista) }
        }
    }
    fun continuar() {
        val m = cands.filter { it.marcada }
        if (m.isEmpty()) return avisar("Marca al menos una orden.")
        fun seguir() { alEscanear = antes; d.dismiss(); listo(m.map { it.o }) }
        val rep = m.filter { it.previa.isNotEmpty() }
        if (rep.isEmpty()) seguir() else preguntar("Ya se verificaron antes en esta PDT:\n" + rep.joinToString("\n") { "${it.o.numero}, ${it.previa}" } + "\n\n¿Verificar de nuevo?", "Verificar", ::seguir)
    }
    lista.setOnItemClickListener { _, _, p, _ ->
        (filas[p] as? Grupo)?.let { g -> val v = g.libres.any { !it.marcada }; g.libres.forEach { it.marcada = v }; pintar() }
        (filas[p] as? Candidata)?.takeIf { it.bloqueo.isEmpty() }?.let { it.marcada = !it.marcada; pintar() }
    }
    caja.mas(texto("¿Cuáles se van en este camión? Las del mismo visor ya vienen marcadas.", 14f, SUAVE).apply { setPadding(dp(12), dp(8), dp(12), 0) }, 0)
    caja.mas(aviso, 4); avisoDe(fallo)
    caja.mas(lista, 0, 1f)
    caja.mas(columna(8).apply {
        setBackgroundColor(Color.WHITE)
        mas(boton("+ Agregar otra orden (o escanéala)") {
            val o = campo("Número de orden o de transporte", mayus = true)
            val propio = alEscanear
            val f = formulario("Agregar otra orden", "Buscar", listOf(o)) { agregar(o.text.toString()); true }
            alEscanear = { t -> f.dismiss(); agregar(t) }
            f.setOnDismissListener { alEscanear = propio }
        }, 0, alto = dp(48))
        mas(total, 6)
        mas(boton("CONTINUAR", true, ::continuar).apply { textSize = 18f }, 6, alto = dp(56))
    }, 0)
    alEscanear = ::agregar
    d.setOnCancelListener { alEscanear = antes }
    d.setContentView(caja)
    pintar()
    d.show()
    lista.requestFocus()
}

/** La orden no está en el WMS, o el WMS no responde: se cuenta con lo que dice el papel. ir: abrir una que ya estaba en curso. */
fun Pantalla.manual(t: String, e: Exception, verif: Long?, ir: ((Long) -> Unit)?, listo: (Candidata) -> Unit) {
    val db = Datos.de(this); val cfg = Config(this); val practica = !cfg.real
    val num = t.trim().uppercase()
    val error = if (e is NoExiste) "LA ORDEN $num NO ESTÁ EN EL WMS.\n\nRevisa que el número sea el correcto." else e.message.orEmpty()
    Sonidos.de(this).error()
    if (cfg.contingencia == Contingencia.NO) return avisar(error)
    if (num.all { it.isDigit() } && sinCeros(num).length > 10) return avisar("$error\n\nEse código parece un LPN. Escanea el número de orden.")
    fun seguir() {
        val o = Orden(num, "", "", null, emptySet(), true, sinWms = true)
        trabajar("Revisando…", { db.previas(o, practica) }) { prev ->
            val a = prev.firstOrNull { it.estado == "abierta" }
            when {
                a == null -> datosSinWms(num, "", 0) { c, n -> listo(Candidata(o.copy(cliente = c, declarados = n), prev.firstOrNull()?.cerrada?.let(::fechaVista).orEmpty(), true)) }
                a.id == verif -> avisar("La orden $num ya está en esta verificación.")
                ir != null && verif == null -> ir(a.id)
                else -> avisar("La orden $num ya está en otra verificación en curso de esta PDT.")
            }
        }
    }
    preguntar("$error\n\n¿Contarla en MODO MANUAL? Vas a escribir el destinatario y la cantidad de bultos. El informe saldrá marcado y la app la comparará con el WMS después.", "Modo manual") {
        if (cfg.contingencia == Contingencia.ADMIN) autorizar("Contar en modo manual", ::seguir) else seguir()
    }
}

fun Pantalla.datosSinWms(numero: String, cliente: String, bultos: Int, listo: (String, Int) -> Unit) {
    val c = campo("Destinatario", cliente)
    val n = campo("Cantidad de bultos según el papel", if (bultos > 0) "$bultos" else "").apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER }
    val antes = alEscanear
    alEscanear = null
    formulario("Orden $numero, modo manual", "Agregar", listOf(texto("Cópialos del papel o de la etiqueta (Destinatario y \"1 of 8\").", 14f, SUAVE), c, n)) {
        val d = c.text.toString().trim().replace(Regex("\\s+"), " ").take(80); val b = n.text.toString().toIntOrNull() ?: 0
        if (d.length < 2) { avisar("Escribe el destinatario."); false } else if (b !in 1..5000) { avisar("Escribe la cantidad de bultos."); false } else { listo(d, b); true }
    }.setOnDismissListener { alEscanear = antes }
}

/** Pide usuario y contraseña de un administrador de esta PDT. */
fun Pantalla.autorizar(titulo: String, listo: () -> Unit) {
    val us = campo("Usuario administrador"); val k = campo("Contraseña del administrador", clave = true)
    formulario(titulo, "Autorizar", listOf(us, k)) { d ->
        trabajar("Verificando…", { Datos.de(this).entrar(us.text.toString().trim(), k.text.toString(), "autorización: $titulo") }) { a ->
            k.setText("")
            if (a == null || a.nivel < 2 || a.cambiar) avisar("El usuario o la contraseña no son de un administrador de esta PDT.") else { d.dismiss(); listo() }
        }
        false
    }
}

/** El WMS no trae destinatario: lo escribe el agente y queda marcado. */
fun Pantalla.pedirCliente(ordenes: String, actual: String, listo: (String) -> Unit) {
    val n = campo("Cliente o destinatario", actual)
    val antes = alEscanear
    alEscanear = null // mientras escribe, un escaneo no abre otra orden
    formulario("¿Para quién es?", "Guardar", listOf(texto("El WMS no dice el cliente de: $ordenes. Escríbelo como sale en la etiqueta, en Destinatario.", 14f, SUAVE), n)) {
        val c = n.text.toString().trim().replace(Regex("\\s+"), " ").take(80)
        if (c.length < 2) { avisar("Escribe el cliente o destinatario."); false } else { listo(c); true }
    }.setOnDismissListener { alEscanear = antes }
}

class ConteoActivity : Pantalla() {
    private var id = 0L
    private lateinit var c: Conteo
    private val son by lazy { Sonidos.de(this) }
    override fun sonarLectura() = Unit
    private lateinit var panel: LinearLayout
    private lateinit var cliente: android.widget.TextView
    private lateinit var numero: android.widget.TextView
    private lateinit var de: android.widget.TextView
    private lateinit var msg: android.widget.TextView
    private lateinit var barraB: BarraBultos
    private val tabs = ArrayList<android.widget.Button>()
    private var vista = 0
    private var dialogo: AlertDialog? = null
    private var cerrada = false
    private class Item(val t: String, val n: String, val quitar: Boolean = false, val corregir: Orden? = null)
    private val lista = Lista<Item> { i -> renglon(i.t, i.n, if (i.quitar) boton("Quitar") { quitar(i.t) } else i.corregir?.let { o -> boton("Corregir") { corregir(o) } }) }

    override fun armar() {
        id = intent.getLongExtra("id", 0)
        c = datos.conteo(id)
        if (datos.verif(id).estado != "abierta") { finish(); return }
        if (!config.real) raiz.mas(texto("Modo práctica", 12f, AMBAR).apply { gravity = Gravity.CENTER; setBackgroundColor(AMBAR2) }, 0)
        panel = columna(12)
        cliente = texto("", 18f, negrita = true).apply { setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END }
        numero = texto("0", 48f, negrita = true).apply { includeFontPadding = false }; de = texto("", 18f, SUAVE)
        barraB = BarraBultos(this); msg = texto("Escanea el primer LPN", 16f, negrita = true).apply { minLines = 1 }
        panel.mas(cliente, 0)
        panel.mas(LinearLayout(this).apply { gravity = Gravity.BOTTOM; mas(numero); mas(de) }, 0)
        panel.mas(barraB, 4, alto = dp(22)); panel.mas(msg, 6); raiz.mas(panel, 0)
        raiz.mas(fila(boton("+ Orden", f = ::agregar), boton("Digitar LPN", f = ::digitar), boton("Actualizar") { actualizar(null) }).apply { setPadding(dp(8), dp(6), dp(8), 0) }, 0)
        listOf("Contados", "Faltan", "Órdenes").forEachIndexed { i, t -> tabs += boton(t) { vista = i; pintar() } }
        raiz.mas(fila(*tabs.toTypedArray()).apply { setPadding(dp(8), 0, dp(8), 0) }, 4)
        raiz.mas(ListView(this).apply { adapter = lista }, 2, 1f)
        raiz.mas(columna(8).apply { mas(boton("Cerrar verificación", true, ::cerrar), 0, alto = dp(46)) }, 0)
        alEscanear = ::escaneado
        pintar(); estado(null)
        avisarSinCargar()
    }

    private fun avisarSinCargar() {
        val n = c.noCargados
        if (n.isNotEmpty()) avisar("Hay ${n.size} bultos de la orden que el WMS no tiene cargados ni enviados (${Estatus.resumen(n.values)}). No se pueden contar.\n\nSi los cargan en el WMS, toca Actualizar.")
    }

    private fun abierto() = dialogo?.isShowing == true

    private fun pintar() {
        cliente.text = c.ordenes.map { it.cliente }.distinct().joinToString(" / ")
        numero.text = "${c.contados}"; de.text = "de ${c.total} bultos" + c.noCargados.size.let { if (it == 0) "" else "\n$it sin cargar en el WMS" } + if (c.haySinWms) "\nSIN WMS, entrega ${c.activa}" else ""
        val faltan = c.faltan
        tabs[1].text = "Faltan (${c.pendientes})"
        tabs.forEachIndexed { i, b -> b.background = if (i == vista) forma(0xFFE3F0FF.toInt(), AZUL) else forma(Color.WHITE, LINEA) }
        lista.items = when (vista) {
            0 -> c.lecturas.map { val o = c.ordenesDe(it.lpn); Item(it.lpn, (if (o.isEmpty()) "Ya no figura cargado en esta orden: bájalo del camión" else "Orden $o") + (if (it.manual) ", digitado" else "") + "\n" + fechaVista(it.fecha), true) }
            1 -> faltan.map { Item(it, numeroGrande(it).let { g -> if (g.isEmpty()) "" else "Número grande en la etiqueta: $g\n" } + "Orden ${c.ordenesDe(it)}") } +
                c.ordenes.filter { it.sinWms && it.lpns.size < it.declarados }.map { Item("Entrega ${it.numero}: faltan ${it.declarados - it.lpns.size}", "Sin WMS no se sabe cuáles LPN son") }
            else -> c.ordenes.map { o -> val n = c.contadosDe(o); Item("${o.numero}   $n/${o.meta}" + if (n == o.meta) "  ✔" else "", o.destino + (if (o.clienteManual) " (escrito a mano)" else "") + (if (o.sinWms) "\nSin WMS. Para contarla, escanea su código" else "") + (o.carga?.let { ", transporte $it" } ?: "") + (if (o.noCargados.isEmpty()) "" else "\nSin cargar en el WMS: ${Estatus.resumen(o.noCargados.values)}"), corregir = o.takeIf { it.clienteManual }) }
        }
    }

    /** null = reposo; si está completo, reposo es verde. */
    private fun estado(t: Tipo?, m: String? = null) {
        val listo = c.completo && (t == null || t == Tipo.OK)
        val fondo = when { listo -> VERDE; t == Tipo.AJENO || t == Tipo.NO_CARGADO || t == Tipo.SOBRA -> ROJO; t == Tipo.REPETIDO || t == Tipo.ES_ORDEN || t == Tipo.NO_ES_LPN -> AMBAR2; t == Tipo.OK -> VERDE2; else -> Color.WHITE }
        val claro = listo || t == Tipo.AJENO || t == Tipo.NO_CARGADO || t == Tipo.SOBRA
        panel.setBackgroundColor(fondo)
        listOf(cliente, numero, msg).forEach { it.setTextColor(if (claro) Color.WHITE else TINTA) }
        de.setTextColor(if (claro) Color.WHITE else SUAVE)
        if (listo) msg.text = "Completo: ${c.total} de ${c.total}" else if (m != null) msg.text = m
        barraB.poner(c.contados, c.total, if (claro) Color.WHITE else AZUL)
    }

    private fun escaneado(t: String) {
        if (cerrada) return
        if (abierto()) { son.error(); return } // un diálogo abierto no cuenta bultos sin que el agente lo vea
        leer(t, false)
    }

    private fun leer(t: String, manual: Boolean) {
        if (t.isBlank()) return
        val (tipo, lpn) = c.clasificar(t)
        when (tipo) {
            Tipo.OK -> {
                val l = Lectura(lpn, Sesion.u!!.nombre, fecha(), manual)
                datos.leer(id, l, c.agregar(l)); pintar(); estado(Tipo.OK, lpn)
                if (c.completo) son.lista() else son.ok()
            }
            Tipo.REPETIDO -> { son.repetido(); estado(Tipo.REPETIDO, "Repetido: $lpn") }
            Tipo.NO_CARGADO -> { datos.ajeno(id, lpn); son.error(); estado(Tipo.NO_CARGADO, "NO ESTÁ CARGADO EN EL WMS (${Estatus.nombre(c.estadoNoCargado(lpn)?.second.orEmpty())}): ${sinCeros(lpn)}") }
            Tipo.NO_ES_LPN -> { son.repetido(); estado(Tipo.NO_ES_LPN, "Eso no parece un LPN. Escanea el código de abajo de la etiqueta") }
            Tipo.SOBRA -> { datos.ajeno(id, lpn); son.error(); estado(Tipo.SOBRA, "SOBRA: la entrega ${c.activa} ya tiene sus ${c.ordenes.first { it.numero == c.activa }.declarados} bultos") }
            Tipo.ES_ORDEN -> if (c.activar(lpn)) { son.ok(); pintar(); estado(null, "Ahora cuentas la entrega ${c.activa}") } else { son.repetido(); estado(Tipo.ES_ORDEN, "Ese es el código de la orden. Escanea el de abajo: LPN") }
            Tipo.AJENO -> { datos.ajeno(id, lpn); son.error(); estado(Tipo.AJENO, "NO ES DE ESTAS ÓRDENES: ${sinCeros(lpn)}") }
        }
    }

    private fun quitar(lpn: String) = preguntar("¿Quitar $lpn del conteo?", "Quitar") {
        datos.quitar(id, lpn); c.quitar(lpn); pintar(); estado(null, "Quitado: $lpn")
    }

    private fun corregir(o: Orden) = if (o.sinWms) datosSinWms(o.numero, o.cliente, o.declarados) { n, b ->
        if (b < o.lpns.size) avisar("Ya se contaron ${o.lpns.size} bultos. Quita los que sobran primero.")
        else { datos.corregirSinWms(id, o.numero, n, b); c = datos.conteo(id); c.activar(o.numero); pintar(); estado(null, "Corregido") }
    } else pedirCliente(o.numero, o.cliente) { n ->
        datos.corregirCliente(id, o.numero, n); c = datos.conteo(id); pintar()
    }

    private fun agregar() {
        val o = campo("Escanea o escribe la orden", mayus = true)
        var ocupado = false
        fun buscar(t: String, d: AlertDialog) {
            if (ocupado || t.isBlank()) return
            ocupado = true
            abrirOrden(t, id, { ocupado = false }) { d.dismiss(); c = datos.conteo(id); pintar(); estado(null, "Orden agregada") }
        }
        val d = formulario("Agregar orden o transporte", "Agregar", listOf(o)) { d -> buscar(o.text.toString(), d); false }
        dialogo = d
        alEscanear = { son.ok(); o.setText(sinCeros(it)); buscar(it, d) }
        d.setOnDismissListener { alEscanear = ::escaneado }
    }

    private fun digitar() {
        val l = campo("LPN", mayus = true)
        dialogo = formulario("Digitar LPN", "Contar", listOf(texto("Úsalo solo si la etiqueta no se puede leer. Queda marcado como digitado.", 14f, SUAVE), l)) { leer(l.text.toString(), true); true }
    }

    /** Vuelve a leer el WMS. seguir: qué hacer si no cambió. */
    private fun actualizar(seguir: (() -> Unit)?, sinWms: (() -> Unit)? = null) {
        val f = config.fuente(); val ord = c.ordenes
        fondo("Consultando el WMS…", { f.refrescar(ord) }, { e -> if (sinWms != null) preguntar(mensaje(e) + "\n\n¿Cerrar sin reconfirmar con el WMS?", "Cerrar así", sinWms) else avisar(mensaje(e)) }) { n ->
            val volvio = ord.any { it.sinWms }
            val cambio = c.reemplazar(n)
            if (cambio || volvio) datos.guardarLpns(id, ord, n)
            if (cambio) { pintar(); estado(null, "La orden cambió"); avisar("${if (volvio) "El WMS ya responde y no es igual a lo que ibas contando." else "La orden cambió en el WMS."} Ahora son ${c.total} bultos. Revisa Contados y Faltan.") }
            else { pintar(); if (seguir != null) seguir() else avisar(if (volvio) "El WMS ya responde y coincide con lo contado." else "La orden sigue igual en el WMS.") }
        }
    }

    private fun cerrar() = actualizar({ pedirCierre(true) }, { pedirCierre(false) })

    private fun pedirCierre(reconfirmada: Boolean) {
        val ok = c.completo
        val motivo = campo("Motivo de la diferencia"); fun pide(n: String, e: Exigencia) = n + if (e == Exigencia.OBLIGATORIO) " (obligatorio)" else " (opcional)"
        val cfg = config
        val usadas = datos.placas(!cfg.real)
        val placa = campoSugerido(pide("Placa o contenedor", cfg.placa), usadas.map { it.first }, true)
        val cond = campoSugerido(pide("Chofer", cfg.chofer), usadas.map { it.second }.filter { it.isNotEmpty() }.distinct())
        val nota = texto("Es el chofer que vino la última vez con esa placa. Confírmalo.", 13f, AMBAR).apply { visibility = View.GONE }
        fun ponerChofer() {
            val ch = usadas.firstOrNull { it.first == Cierre.codigo(placa.text.toString()) }?.second.orEmpty()
            if (ch.isNotEmpty() && cond.text.isEmpty()) { cond.setText(ch, false); nota.visibility = View.VISIBLE }
        }
        placa.setOnItemClickListener { _, _, _, _ -> ponerChofer() }
        placa.setOnFocusChangeListener { _, f -> if (!f) ponerChofer() }
        cond.setOnItemClickListener { _, _, _, _ -> nota.visibility = View.GONE }
        val sello = campo(pide("Número de sello", cfg.sello), mayus = true)
        val yaVisor = Cierre.visoresConocidos(c.ordenes)
        val visores = Cierre.transportes(c.ordenes).filter { it !in yaVisor }.associateWith { campo("Escanéalo", mayus = true) }
        fun rotulo(t: String) = "Visor" + (if (visores.size + yaVisor.size == 1) "" else if (t.isEmpty()) " de las órdenes sin transporte" else " del transporte ${sinCeros(t)}")
        val transp = campo(pide("Número de transporte", cfg.transporte), mayus = true)
        // El transporte viene del WMS con cada orden; solo se pide si a alguna le falta.
        val exTransp = if (c.ordenes.all { it.transporte.isNotEmpty() }) Exigencia.OCULTO else cfg.transporte
        val puestos = listOfNotNull(yaVisor.values.joinToString().takeIf { it.isNotEmpty() }?.let { "Visor: $it" }, c.ordenes.map { sinCeros(it.transporte) }.filter { it.isNotEmpty() }.distinct().joinToString().takeIf { it.isNotEmpty() }?.let { "Transporte: $it" })
        val t = (if (ok) "${c.total} de ${c.total} bultos." else "") + listOfNotNull(c.pendientes.takeIf { it > 0 }?.let { "Faltan $it de ${c.total} bultos." }, c.sobrantes.size.takeIf { it > 0 }?.let { "$it contados ya no figuran cargados en la orden." }).joinToString(" ") +
            c.noCargados.size.let { if (it == 0) "" else "\n$it bultos sin cargar en el WMS no deben salir en el camión." }
        dialogo = formulario(if (ok) "Conteo completo" else "Hay diferencias", "Cerrar", listOfNotNull(texto(t), texto(puestos.joinToString("\n"), 14f, SUAVE).takeIf { puestos.isNotEmpty() }, motivo.takeIf { !ok }, placa.takeIf { cfg.placa != Exigencia.OCULTO }, cond.takeIf { cfg.chofer != Exigencia.OCULTO }, nota, *(if (cfg.visor == Exigencia.OCULTO) emptyList() else visores.flatMap { (t, x) ->
            listOf(texto(pide(rotulo(t), cfg.visor) + (if (visores.size == 1) "" else ": " + c.ordenes.filter { it.transporte == t }.joinToString { sinCeros(it.numero) }), 14f, SUAVE), x) }).toTypedArray(),
            transp.takeIf { exTransp != Exigencia.OCULTO }, sello.takeIf { cfg.sello != Exigencia.OCULTO })) {
            val m = motivo.text.toString().trim()
            val err = Cierre.revisar("Placa o contenedor", placa.text.toString(), cfg.placa, true)
                ?: Cierre.revisar("Chofer", cond.text.toString(), cfg.chofer, false)
                ?: visores.firstNotNullOfOrNull { (t, x) -> Cierre.revisar(rotulo(t), x.text.toString(), cfg.visor, true) }
                ?: (if (Cierre.visorRepetido(yaVisor.values + visores.values.map { it.text.toString() })) "El mismo número de visor está puesto dos veces." else null)
                ?: Cierre.revisar("Número de transporte", transp.text.toString(), exTransp, true)
                ?: Cierre.revisar("Número de sello", sello.text.toString(), cfg.sello, true)
            if (!ok && m.length < 5) { avisar("Escribe el motivo de la diferencia."); false }
            else if (err != null) { avisar(err); false }
            else {
                datos.cerrar(id, if (ok) "completa" else "incompleta", Salida(placa.text.toString(), cond.text.toString(), sello.text.toString(), yaVisor + visores.mapValues { it.value.text.toString() }, transp.text.toString()), m, reconfirmada)
                cerrada = true
                AlertDialog.Builder(this).setTitle("Verificación cerrada").setMessage("¿Imprimir el informe ahora?").setCancelable(false)
                    .setNegativeButton("No") { _, _ -> finish() }.setPositiveButton("Imprimir") { _, _ -> imprimirInforme(id) { finish() } }.show()
                true
            }
        }.also { d ->
            // El papel del visor se escanea; el código va al visor, salvo que el cursor esté en transporte o sello.
            alEscanear = { t ->
                val x = listOf(transp, sello).firstOrNull { it.hasFocus() } ?:
                    if (cfg.visor == Exigencia.OCULTO || visores.isEmpty()) null else visores.values.firstOrNull { it.hasFocus() } ?: visores.values.firstOrNull { it.text.isEmpty() } ?: visores.values.last()
                if (x == null) son.error()
                else if (c.conocido(t.trim().uppercase())) { son.error(); avisar("Ese código es de un bulto o de la orden, no es el número que se pide.") }
                else {
                    son.ok(); x.setText(sinCeros(t.trim()))
                    // Pasa solo al siguiente visor que falte.
                    if (x in visores.values) visores.values.firstOrNull { it.text.isEmpty() }?.requestFocus()
                }
            }
            d.setOnDismissListener { alEscanear = ::escaneado }
        }
    }
}

class HistorialActivity : Pantalla() {
    override val nivel = 1
    private lateinit var q: EditText
    private val lista = Lista<Verif> { v -> renglon("${v.id}. ${v.clientes}", "Órdenes ${v.ordenes}\n${v.agente}" + (if (v.estado == "abierta") "\nInició ${fechaVista(v.creada)}" else "\n${if (v.estado == "anulada") "Anulada" else "Salida"} ${fechaVista(v.cerrada)}") + if (v.practica) ", práctica" else (if (v.estado != "abierta" && !v.enviada) ", sin enviar" else "") + (if (v.sinWms) "\n" + v.conciliaTexto else ""),
        columna().apply { mas(texto("${v.contados}/${v.total}", 18f, negrita = true), 0); mas(texto(v.estadoTexto, 13f, when (v.estado) { "completa" -> VERDE; "incompleta" -> ROJO; else -> SUAVE }), 0) }) }

    override fun armar() {
        barra("Historial")
        q = campo("Orden, cliente, LPN o fecha 29/12/2026", mayus = true)
        q.setOnEditorActionListener { _, _, e -> if (e == null || e.action == KeyEvent.ACTION_DOWN) refrescar(); true }
        raiz.mas(LinearLayout(this).apply { setPadding(dp(8), dp(8), dp(8), dp(4)); mas(q, peso = 1f, alto = dp(46)); mas(boton("Buscar", true) { refrescar() }, alto = dp(46)) }, 0)
        raiz.mas(columna(8).apply { mas(boton("Enviar pendientes a la carpeta de red", f = ::enviar), 0) }, 0)
        raiz.mas(ListView(this).apply { adapter = lista; setOnItemClickListener { _, _, p, _ -> detalle(lista.items[p]) } }, 0, 1f)
        alEscanear = { q.setText(sinCeros(it)); refrescar() }
    }
    override fun refrescar() { val t = q.text.toString(); fondo(null, { datos.historial(t) }) { lista.items = it } }
    private fun enviar() {
        if (!config.carpetaLista) return avisar("Falta el usuario de la carpeta de red en Ajustes.")
        fondo("Enviando…", { Red.enviar(datos, config) }) { avisar(if (it == 0) "No había nada pendiente." else "Se enviaron $it verificaciones."); refrescar() }
    }
    private fun detalle(v: Verif) = fondo(null, { datos.conteo(v.id) to datos.ajenos(v.id) }) { (c, aj) ->
        val t = buildString {
            appendLine("${v.estadoTexto}: ${v.contados} de ${v.total} bultos")
            appendLine("Inició: ${fechaVista(v.creada)}, ${v.agente}")
            if (v.cerrada.isNotEmpty()) appendLine("${if (v.estado == "anulada") "Anulada" else "Salida"}: ${fechaVista(v.cerrada)}, ${v.cerro}")
            if (v.placa.isNotEmpty()) appendLine("Placa o contenedor: ${v.placa}")
            if (v.conductor.isNotEmpty()) appendLine("Chofer: ${v.conductor}")
            if (v.visor.isNotEmpty()) appendLine("Visor: ${v.visor}")
            if (v.transporte.isNotEmpty()) appendLine("Transporte: ${v.transporte}")
            if (v.sinWms) appendLine("\nContada sin WMS. " + v.conciliacion.ifEmpty { "Por confirmar cuando el WMS responda." } + "\n")
            if (v.sello.isNotEmpty()) appendLine("Sello: ${v.sello}")
            if (v.motivo.isNotEmpty()) appendLine("Motivo: ${v.motivo}")
            if (!v.reconfirmada) appendLine("Se cerró sin reconfirmar con el WMS.")
            c.ordenes.forEach { appendLine("\nOrden ${it.numero}, ${it.cliente}${if (it.clienteManual) " (escrito a mano)" else ""}: ${c.contadosDe(it)}/${it.meta}" + (if (it.transporte.isEmpty()) "" else "\nTransporte ${it.transporte}") + (if (it.numCliente.isEmpty()) "" else "\nCliente ${it.numCliente}, destinatario ${it.numDestino}") + if (it.visor.isEmpty()) "" else ", visor ${it.visor}") }
            if (c.faltan.isNotEmpty()) appendLine("\nFaltan:\n" + c.faltan.joinToString("\n"))
            if (c.sobrantes.isNotEmpty()) appendLine("\nYa no figuran cargados en la orden:\n" + c.sobrantes.joinToString("\n"))
            if (aj.isNotEmpty()) appendLine("\nCódigos rechazados:\n" + aj.joinToString("\n") { it.first + if (c.estadoNoCargado(it.first) != null) " (no estaba cargado en el WMS)" else "" })
            if (c.lecturas.isNotEmpty()) appendLine("\nContados:\n" + c.lecturas.joinToString("\n") { it.lpn + "\n   " + fechaVista(it.fecha) + ", " + it.usuario + if (it.manual) " (digitado)" else "" })
        }
        AlertDialog.Builder(this).setTitle("Verificación ${v.id}").setMessage(t).setPositiveButton("Listo", null).apply {
            if (v.estado == "abierta") setNegativeButton("Anular") { _, _ -> anular(v) }
            else if (v.estado != "anulada") setNegativeButton("Opciones") { _, _ -> opciones(v) } }.show()
    }
    private fun opciones(v: Verif) {
        val op = listOf<Pair<String, () -> Unit>>("Imprimir informe" to { imprimirInforme(v.id) }, "Reenviar informe a la carpeta" to { reenviar(v) },
            "Eliminar (pide administrador)" to { eliminar(v) })
        AlertDialog.Builder(this).setTitle("Verificación ${v.id}").setItems(op.map { it.first }.toTypedArray()) { _, i -> op[i].second() }.setNegativeButton("Volver", null).show()
    }

    /** Siempre pide la contraseña de un administrador, aunque la sesión abierta ya sea de uno. */
    private fun eliminar(v: Verif) {
        val m = campo("Motivo (ej. no salió, se bajó del camión)")
        val us = campo("Usuario administrador", Sesion.u?.takeIf { it.nivel >= 2 }?.usuario.orEmpty()); val k = campo("Contraseña del administrador", clave = true)
        formulario("Eliminar verificación ${v.id}", "Eliminar", listOf(
            texto("Se elimina completa, con sus entregas: ${v.ordenes}. Después se pueden volver a contar. En el WMS no cambia nada.", 14f, SUAVE), m, us, k)) { d ->
            if (m.text.trim().length < 5) avisar("Escribe el motivo.")
            else fondo("Verificando…", {
                val a = datos.entrar(us.text.toString().trim(), k.text.toString(), "autorización para eliminar")
                if (a == null || a.nivel < 2 || a.cambiar) null else datos.eliminar(v.id, a, m.text.toString())
            }) { r ->
                k.setText("")
                if (r == null) avisar("No se eliminó. El usuario o la contraseña no son de un administrador de esta PDT. Tras 5 intentos fallidos la cuenta se bloquea 15 minutos.")
                else { d.dismiss(); refrescar(); avisar(if (r) "Verificación eliminada. Si ya se imprimió el informe, destruye la hoja." else "Esa verificación ya no estaba cerrada.") }
                val c = config
                if (r == true && c.carpetaLista) fondo(null, { try { Red.enviar(datos, c) } catch (e: Exception) { 0 } }) { refrescar() }
            }
            false
        }.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun reenviar(v: Verif) {
        if (!config.carpetaLista) return avisar("Falta el usuario de la carpeta de red en Ajustes.")
        fondo("Enviando…", { Red.reenviar(datos, config, v) }) { avisar("Informe guardado en la carpeta de red."); refrescar() }
    }
    private fun anular(v: Verif) {
        val m = campo("Motivo")
        formulario("Anular verificación ${v.id}", "Anular", listOf(m)) {
            if (m.text.trim().length < 5) { avisar("Escribe el motivo."); false }
            else { datos.cerrar(v.id, "anulada", Salida("", "", "", emptyMap(), ""), m.text.toString(), true); refrescar(); true }
        }
    }
}

class UsuariosActivity : Pantalla() {
    override val nivel = 2
    private val lista = Lista<Usuario> { u -> renglon(u.nombre, u.usuario + ", " + Usuario.NOMBRES[u.nivel] + if (u.activo) "" else ", inactivo") }
    override fun armar() {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        barra("Usuarios de esta PDT")
        raiz.mas(columna(8).apply { mas(boton("Crear usuario", true, ::crear), 0, alto = dp(46)) }, 0)
        raiz.mas(ListView(this).apply { adapter = lista; setOnItemClickListener { _, _, p, _ -> opciones(lista.items[p]) } }, 0, 1f)
    }
    override fun refrescar() { lista.items = datos.usuarios() }
    private fun crear() {
        val us = campo("Usuario"); val n = campo("Nombre completo"); val k = campo("Contraseña temporal", clave = true)
        val r = Spinner(this).apply { adapter = ArrayAdapter(this@UsuariosActivity, android.R.layout.simple_spinner_dropdown_item, Usuario.NOMBRES) }
        formulario("Crear usuario", "Crear", listOf(us, n, r, k)) { d ->
            fondo("Guardando…", { datos.crearUsuario(us.text.toString().trim(), n.text.toString(), Usuario.ROLES[r.selectedItemPosition], k.text.toString(), true) }) { e -> if (e != null) avisar(e) else { d.dismiss(); refrescar() } }
            false
        }
    }
    private fun opciones(u: Usuario) {
        val op = arrayListOf<Pair<String, () -> Unit>>()
        op += "Restablecer contraseña" to {
            val k = campo("Contraseña temporal", clave = true)
            formulario(u.nombre, "Guardar", listOf(k)) { d -> fondo("Guardando…", { datos.ponerClave(u, k.text.toString(), true) }) { e -> if (e != null) avisar(e) else d.dismiss() }; false }
            Unit
        }
        if (u.id != Sesion.u?.id) {
            Usuario.ROLES.forEachIndexed { i, r -> if (r != u.rol) op += "Cambiar a ${Usuario.NOMBRES[i]}" to { datos.cambiarUsuario(u, "rol", r); refrescar() } }
            op += "Desbloquear" to { datos.cambiarUsuario(u, "bloqueado", 0) }
            op += (if (u.activo) "Desactivar" else "Activar") to { datos.cambiarUsuario(u, "activo", if (u.activo) 0 else 1); refrescar() }
        }
        AlertDialog.Builder(this).setTitle(u.nombre).setItems(op.map { it.first }.toTypedArray()) { _, i -> op[i].second() }.show()
    }
}

class AjustesActivity : Pantalla() {
    override val nivel = 2
    private val campos = LinkedHashMap<String, EditText>()
    override fun armar() {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        barra("Ajustes")
        val c = cuerpo()
        fun titulo(t: String) = c.mas(texto(t, 17f, negrita = true), 18)
        fun poner(k: String, etiqueta: String, v: String, clave: Boolean = false) { c.mas(texto(etiqueta, 13f, SUAVE), 8); campos[k] = c.mas(campo("", v, clave), 2) as EditText }
        poner("pdt", "Nombre de esta PDT (ej. SEG-01)", config.pdt)
        titulo("Oracle WMS (solo lectura)")
        poner("url", "Dirección: https://servidor/ambiente", config.url)
        poner("usuario", "Usuario del API", config.usuario)
        poner("clave", if (config.clave.isEmpty()) "Contraseña del API" else "Contraseña del API (vacío = dejar la actual)", "", true)
        poner("almacen", "Código de almacén / facility (opcional)", config.almacen)
        poner("empresa", "Código de empresa / company (opcional)", config.empresa)
        c.mas(boton("Guardar y probar con una orden", true, ::probarWms), 12, alto = dp(46))
        if (config.real) c.mas(boton("Volver a modo práctica") { config.real = false; config.guardar(); datos.auditar("modo práctica activado"); recreate() })
        titulo("Carpeta de red para el historial")
        poner("carpeta", "Ruta: \\\\servidor\\compartida\\Centinela", config.carpeta)
        poner("redUsuario", "Usuario de Active Directory (DOMINIO\\usuario)", config.redUsuario)
        poner("redClave", if (config.redClave.isEmpty()) "Contraseña" else "Contraseña (vacío = dejar la actual)", "", true)
        c.mas(boton("Guardar y probar carpeta", true) { if (guardar()) fondo("Probando…", { Red.probar(config) }) { avisar("La carpeta funciona.") } }, 12, alto = dp(46))
        titulo("Impresora de informes")
        poner("impresora", "IP de la Ricoh", config.impresora)
        c.mas(boton("Guardar e imprimir prueba", true) {
            val ip = v("impresora").trim()
            try { impresora(ip) } catch (e: IllegalArgumentException) { avisar(e.message!!); return@boton }
            config.impresora = ip; config.guardar(); datos.auditar("impresora cambiada", ip)
            fondo("Imprimiendo…", { Impresion.prueba(ip, config.pdt) }) { avisar("Enviado. Revisa que salga la hoja en la impresora.") }
        }, 12, alto = dp(46))
        titulo("Datos que se piden al cerrar")
        val ex = listOf("Placa o contenedor" to config.placa, "Chofer" to config.chofer, "Número de visor" to config.visor, "Número de transporte" to config.transporte, "Número de sello" to config.sello).map { (n, e) ->
            c.mas(texto(n, 13f, SUAVE), 8)
            Spinner(this).also { s ->
                s.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, Exigencia.entries.map { it.texto })
                s.setSelection(e.ordinal); c.mas(s, 0, alto = dp(44))
            }
        }
        titulo("Órdenes del mismo cliente")
        c.mas(texto("Buscar las enviadas en los últimos (días, 1 a 60)", 13f, SUAVE), 8)
        val dias = c.mas(campo("", "${config.dias}").apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER }, 2) as EditText
        titulo("Si el WMS no responde o no tiene la orden")
        c.mas(texto("¿Se puede contar en modo manual?", 13f, SUAVE), 8)
        val cont = Spinner(this).also { s ->
            s.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, Contingencia.entries.map { it.texto })
            s.setSelection(config.contingencia.ordinal); c.mas(s, 0, alto = dp(44))
        }
        c.mas(boton("Guardar estas opciones", true) {
            val dd = dias.text.toString().toIntOrNull()?.takeIf { it in 1..60 } ?: run { avisar("Los días van de 1 a 60."); return@boton }
            config.dias = dd
            val v = ex.map { Exigencia.entries[it.selectedItemPosition].name }
            config.exPlaca = v[0]; config.exChofer = v[1]; config.exVisor = v[2]; config.exTransporte = v[3]; config.exSello = v[4]
            config.contingencia = Contingencia.entries[cont.selectedItemPosition]
            config.guardar(); datos.auditar("datos al cerrar cambiados", "Placa ${v[0]}, chofer ${v[1]}, visor ${v[2]}, transporte ${v[3]}, sello ${v[4]}; manual ${config.contingencia.name}; cliente $dd días")
            avisar("Guardado. Se aplica desde el próximo cierre en esta PDT.")
        }, 12, alto = dp(46))
        titulo("Control")
        c.mas(boton("Ver auditoría") { fondo("Revisando…", { datos.auditoriaIntegra() to datos.auditoria() }) { (ok, l) ->
            AlertDialog.Builder(this).setTitle(if (ok) "Bitácora íntegra" else "¡La bitácora fue alterada!").setItems(l.toTypedArray(), null).setPositiveButton("Listo", null).show() } })
    }
    private fun v(k: String) = campos.getValue(k).text.toString()
    private fun guardar(): Boolean {
        if (v("url").isNotBlank()) try { Wms.direccion(v("url")) } catch (e: ErrorWms) { avisar(e.message!!); return false }
        // Si cambia el origen de datos, hay que volver a probarlo antes de usarlo en serio.
        if (config.real && (v("url").trim() != config.url || v("almacen").trim() != config.almacen || v("empresa").trim() != config.empresa)) config.real = false
        config.pdt = v("pdt"); config.url = v("url"); config.usuario = v("usuario"); config.almacen = v("almacen"); config.empresa = v("empresa")
        config.carpeta = v("carpeta"); config.redUsuario = v("redUsuario")
        if (v("clave").isNotEmpty()) config.clave = v("clave")
        if (v("redClave").isNotEmpty()) config.redClave = v("redClave")
        config.guardar(); datos.auditar("ajustes guardados")
        return true
    }
    private fun probarWms() {
        if (!guardar()) return
        if (config.url.isEmpty() || config.usuario.isEmpty() || config.clave.isEmpty()) return avisar("Completa la dirección, el usuario y la contraseña del API.")
        val o = campo("Orden ya empacada", mayus = true)
        dialogoPrueba(o)
    }
    private fun dialogoPrueba(o: EditText) {
        val d = formulario("Probar con una orden real", "Consultar", listOf(texto("Usa una orden ya empacada y ten a la vista sus LPN en el WMS.", 14f, SUAVE), o)) { d ->
            fondo("Consultando el WMS…", {
                val w = config.wms(); val h = codigoValido(o.text.toString()).let { w.ordenFlexible(it) ?: throw NoExiste("El WMS no tiene la orden $it.") }
                h to Wms.CONSULTAS.keys.associateWith { k -> try { Result.success(w.lpns(h.id, k)) } catch (e: ErrorWms) { Result.failure(e) } }
            }) { (h, r) -> d.dismiss(); resultado(h, r) }
            false
        }
        alEscanear = { o.setText(it.trim()) }
        d.setOnDismissListener { alEscanear = null }
    }
    private fun resultado(h: Cabecera, r: Map<String, Result<Map<String, String>>>) {
        val t = "Orden ${h.numero}\nCliente: ${h.cliente.ifEmpty { "el WMS no lo trae; se escribirá a mano" }}\n\nToca la opción que coincide EXACTO con el WMS. Si ninguna coincide, cancela."
        val c = columna(16); c.mas(texto(t), 0)
        val d = AlertDialog.Builder(this).setTitle("Resultado").setView(android.widget.ScrollView(this).apply { addView(c) }).setNegativeButton("Ninguna coincide", null).create()
        r.forEach { (k, v) ->
            val l = v.getOrNull()
            if (l.isNullOrEmpty()) c.mas(texto("Consulta $k: " + (v.exceptionOrNull()?.message ?: "sin LPN"), 14f, SUAVE), 12)
            else c.mas(boton("Consulta $k: ${l.size} LPN, ${l.values.count(Estatus::permite)} cargados o enviados\n" + l.keys.take(3).joinToString(", ")) {
                config.consulta = k; config.real = true; config.guardar(); datos.auditar("modo real activado", "Consulta $k, orden ${h.numero}, ${l.size} LPN")
                d.dismiss(); avisar("Listo. Centinela ya trabaja con el WMS real, solo lectura.") { recreate() }
            }, 12)
        }
        d.show()
    }
}
