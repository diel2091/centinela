package com.assa.centinela

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

fun fecha(ms: Long = System.currentTimeMillis()): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(ms))

/** Configuración cifrada con una llave del Android Keystore, que no se puede sacar del equipo. */
class Config(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("config", Context.MODE_PRIVATE)
    private val j: JSONObject = leer()

    var pdt by Texto("pdt"); var url by Texto("url"); var usuario by Texto("usuario"); var clave by Texto("clave")
    var almacen by Texto("almacen"); var empresa by Texto("empresa"); var consulta by Texto("consulta")
    var exPlaca by Texto("exPlaca"); var exChofer by Texto("exChofer"); var exSello by Texto("exSello")
    val placa get() = Exigencia.de(exPlaca, Exigencia.OBLIGATORIO)
    val chofer get() = Exigencia.de(exChofer, Exigencia.OBLIGATORIO)
    val sello get() = Exigencia.de(exSello, Exigencia.OPCIONAL)
    var carpeta by Texto("carpeta"); var redUsuario by Texto("redUsuario"); var redClave by Texto("redClave")
    var real: Boolean
        get() = j.optBoolean("real")
        set(v) { j.put("real", v) }

    private var ipImpresora by Texto("impresora")
    /** Se puede cambiar en Ajustes. */
    var impresora: String
        get() = ipImpresora.ifEmpty { "192.168.12.53" }
        set(v) { ipImpresora = v }

    fun fuente(): Fuente = if (real) wms() else Practica()
    fun wms() = Wms(url, almacen, empresa, consulta.ifEmpty { "contenedor" }, Wms.http(usuario, clave))

    fun guardar() {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, llave()) }
        val b = c.iv + c.doFinal(j.toString().toByteArray())
        prefs.edit().putString("v", Base64.encodeToString(b, Base64.NO_WRAP)).commit()
    }

    private fun leer(): JSONObject = try {
        val b = Base64.decode(prefs.getString("v", null) ?: "", Base64.NO_WRAP)
        if (b.isEmpty()) JSONObject() else {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, llave(), GCMParameterSpec(128, b, 0, 12))
            JSONObject(String(c.doFinal(b, 12, b.size - 12)))
        }
    } catch (e: Exception) { JSONObject() } // llave perdida: queda en práctica y hay que configurar de nuevo

    private fun llave(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("centinela", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder("centinela", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }

    private class Texto(val k: String) {
        operator fun getValue(c: Config, p: kotlin.reflect.KProperty<*>): String = c.j.optString(k)
        operator fun setValue(c: Config, p: kotlin.reflect.KProperty<*>, v: String) { c.j.put(k, v.trim()) }
    }
}

class Usuario(val id: Long, val usuario: String, val nombre: String, val rol: String, val activo: Boolean, val cambiar: Boolean) {
    val nivel get() = ROLES.indexOf(rol)
    companion object {
        val ROLES = listOf("agente", "supervisor", "admin")
        val NOMBRES = listOf("Agente", "Supervisor", "Administrador")
    }
}

object Sesion {
    const val MINUTOS = 60
    var u: Usuario? = null
    var ultima = 0L
    fun vigente() = u != null && android.os.SystemClock.elapsedRealtime() - ultima < MINUTOS * 60_000L
    fun tocar() { ultima = android.os.SystemClock.elapsedRealtime() }
}

class Verif(val id: Long, val estado: String, val creada: String, val cerrada: String, val agente: String, val cerro: String,
            val placa: String, val conductor: String, val sello: String, val motivo: String, val reconfirmada: Boolean, val enviada: Boolean,
            val practica: Boolean, val clientes: String, val ordenes: String, val contados: Int, val total: Int) {
    val estadoTexto get() = mapOf("abierta" to "En curso", "completa" to "Completa", "incompleta" to "Incompleta",
        "anulada" to "Anulada")[estado].orEmpty()
}

class Datos private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "centinela.db", null, 4) {
    companion object {
        @Volatile private var i: Datos? = null
        fun de(ctx: Context) = i ?: synchronized(this) { i ?: Datos(ctx.applicationContext).also { i = it } }
    }

    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true); db.enableWriteAheadLogging() }
    override fun onUpgrade(db: SQLiteDatabase, a: Int, b: Int) {
        if (a < 2) db.execSQL("ALTER TABLE orden ADD COLUMN cliente_manual INTEGER NOT NULL DEFAULT 0")
        if (a < 4) db.execSQL("ALTER TABLE verif ADD COLUMN sello TEXT")
        if (a < 3) { db.execSQL("ALTER TABLE bulto ADD COLUMN permitido INTEGER NOT NULL DEFAULT 1"); db.execSQL("ALTER TABLE bulto ADD COLUMN estatus TEXT NOT NULL DEFAULT ''") }
    }
    override fun onCreate(db: SQLiteDatabase) {
        listOf(
            "CREATE TABLE usuario(id INTEGER PRIMARY KEY, usuario TEXT NOT NULL UNIQUE COLLATE NOCASE, nombre TEXT NOT NULL, rol TEXT NOT NULL, clave TEXT NOT NULL, activo INTEGER NOT NULL DEFAULT 1, cambiar INTEGER NOT NULL DEFAULT 1, fallos INTEGER NOT NULL DEFAULT 0, bloqueado INTEGER NOT NULL DEFAULT 0)",
            "CREATE TABLE verif(id INTEGER PRIMARY KEY AUTOINCREMENT, estado TEXT NOT NULL DEFAULT 'abierta', practica INTEGER NOT NULL, agente TEXT NOT NULL, creada TEXT NOT NULL, cerrada TEXT, cerro TEXT, placa TEXT, conductor TEXT, sello TEXT, motivo TEXT, reconfirmada INTEGER NOT NULL DEFAULT 1, enviada INTEGER NOT NULL DEFAULT 0)",
            "CREATE TABLE orden(id INTEGER PRIMARY KEY, verif INTEGER NOT NULL REFERENCES verif(id), numero TEXT NOT NULL, wms TEXT NOT NULL, cliente TEXT NOT NULL, carga TEXT, cliente_manual INTEGER NOT NULL DEFAULT 0, UNIQUE(verif,numero))",
            "CREATE TABLE bulto(orden INTEGER NOT NULL REFERENCES orden(id), lpn TEXT NOT NULL, permitido INTEGER NOT NULL DEFAULT 1, estatus TEXT NOT NULL DEFAULT '', PRIMARY KEY(orden,lpn))",
            "CREATE TABLE lectura(id INTEGER PRIMARY KEY AUTOINCREMENT, verif INTEGER NOT NULL REFERENCES verif(id), lpn TEXT NOT NULL, usuario TEXT NOT NULL, fecha TEXT NOT NULL, manual INTEGER NOT NULL, UNIQUE(verif,lpn))",
            "CREATE TABLE ajeno(id INTEGER PRIMARY KEY, verif INTEGER NOT NULL REFERENCES verif(id), codigo TEXT NOT NULL, usuario TEXT NOT NULL, fecha TEXT NOT NULL)",
            "CREATE TABLE auditoria(id INTEGER PRIMARY KEY AUTOINCREMENT, fecha TEXT NOT NULL, usuario TEXT NOT NULL, accion TEXT NOT NULL, detalle TEXT NOT NULL, huella TEXT NOT NULL)",
            "CREATE TRIGGER aud_u BEFORE UPDATE ON auditoria BEGIN SELECT RAISE(ABORT,'no'); END",
            "CREATE TRIGGER aud_d BEFORE DELETE ON auditoria BEGIN SELECT RAISE(ABORT,'no'); END"
        ).forEach(db::execSQL)
    }

    private fun <T> filas(sql: String, vararg a: Any?, f: (Cursor) -> T): List<T> =
        readableDatabase.rawQuery(sql, a.map { it.toString() }.toTypedArray()).use { c ->
            ArrayList<T>(c.count).apply { while (c.moveToNext()) add(f(c)) } }
    private fun Cursor.s(k: String) = getString(getColumnIndexOrThrow(k)).orEmpty()
    private fun Cursor.n(k: String) = getInt(getColumnIndexOrThrow(k))
    private fun valores(vararg p: Pair<String, Any?>) = ContentValues().apply { p.forEach { (k, v) ->
        when (v) { null -> putNull(k); is Boolean -> put(k, if (v) 1 else 0); is Long -> put(k, v); else -> put(k, v.toString()) } } }
    private fun <T> tx(f: (SQLiteDatabase) -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try { return f(db).also { db.setTransactionSuccessful() } } finally { db.endTransaction() }
    }

    // ---- Auditoría encadenada ----
    private fun huella(vararg t: String) = MessageDigest.getInstance("SHA-256").digest(t.joinToString("\u001f").toByteArray())
        .joinToString("") { "%02x".format(it) }

    fun auditar(accion: String, detalle: String = "", usuario: String = Sesion.u?.usuario.orEmpty()) = tx { db ->
        val ant = filas("SELECT huella FROM auditoria ORDER BY id DESC LIMIT 1") { it.getString(0) }.firstOrNull().orEmpty()
        val f = fecha()
        db.insertOrThrow("auditoria", null, valores("fecha" to f, "usuario" to usuario, "accion" to accion,
            "detalle" to detalle, "huella" to huella(ant, f, usuario, accion, detalle)))
        Unit
    }

    fun auditoriaIntegra(): Boolean {
        var ant = ""
        return filas("SELECT * FROM auditoria ORDER BY id") {
            val h = huella(ant, it.s("fecha"), it.s("usuario"), it.s("accion"), it.s("detalle")); ant = it.s("huella"); h == ant
        }.all { it }
    }
    fun auditoria() = filas("SELECT * FROM auditoria ORDER BY id DESC LIMIT 300") {
        listOf(it.s("accion"), it.s("detalle"), it.s("usuario") + ", " + it.s("fecha")).filter { t -> t.isNotEmpty() }.joinToString("\n") }

    // ---- Usuarios ----
    private fun cifrar(clave: String, sal: ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }): String {
        val k = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(clave.toCharArray(), sal, 120_000, 256)).encoded
        return Base64.encodeToString(sal, Base64.NO_WRAP) + ":" + Base64.encodeToString(k, Base64.NO_WRAP)
    }
    private fun coincide(clave: String, g: String) = MessageDigest.isEqual(
        cifrar(clave, Base64.decode(g.substringBefore(':'), Base64.NO_WRAP)).toByteArray(), g.toByteArray())
    private fun usuario(c: Cursor) = Usuario(c.n("id").toLong(), c.s("usuario"), c.s("nombre"), c.s("rol"), c.n("activo") == 1, c.n("cambiar") == 1)

    fun hayUsuarios() = filas("SELECT 1 FROM usuario LIMIT 1") { 1 }.isNotEmpty()
    fun usuarios() = filas("SELECT * FROM usuario ORDER BY activo DESC,nombre", f = ::usuario)

    /** Devuelve el usuario o null; el mensaje es siempre el mismo para no dar pistas. */
    fun entrar(usuario: String, clave: String): Usuario? {
        val r = filas("SELECT * FROM usuario WHERE usuario=?", usuario) { Triple(usuario(it), it.s("clave"), it.getLong(it.getColumnIndexOrThrow("bloqueado")) to it.n("fallos")) }.firstOrNull()
        val ok = coincide(clave, r?.second ?: cifrar("x"))
        val ahora = System.currentTimeMillis()
        val bloqueado = r != null && r.third.first > ahora
        if (r != null && ok && r.first.activo && !bloqueado) {
            writableDatabase.update("usuario", valores("fallos" to 0, "bloqueado" to 0), "id=?", arrayOf("${r.first.id}"))
            auditar("entrada", usuario = r.first.usuario)
            return r.first
        }
        if (r != null && !bloqueado) {
            val f = r.third.second + 1
            writableDatabase.update("usuario", valores("fallos" to f % 5, "bloqueado" to if (f >= 5) ahora + 15 * 60_000L else 0L), "id=?", arrayOf("${r.first.id}"))
            if (f >= 5) auditar("usuario bloqueado", "5 intentos", r.first.usuario)
        }
        auditar("entrada rechazada", usuario = usuario.take(40))
        return null
    }

    fun crearUsuario(us: String, nombre: String, rol: String, clave: String, cambiar: Boolean): String? {
        if (!Regex("[A-Za-z0-9._-]{3,30}").matches(us)) return "El usuario lleva de 3 a 30 letras o números, sin espacios."
        if (nombre.isBlank()) return "Escribe el nombre completo."
        Claves.debil(clave, us)?.let { return it }
        if (filas("SELECT 1 FROM usuario WHERE usuario=?", us) { 1 }.isNotEmpty()) return "Ese usuario ya existe."
        val h = cifrar(clave)
        tx { it.insertOrThrow("usuario", null, valores("usuario" to us, "nombre" to nombre.trim().take(80), "rol" to rol, "clave" to h, "cambiar" to cambiar))
            auditar("usuario creado", "$us ($rol)", Sesion.u?.usuario ?: us) }
        return null
    }

    fun ponerClave(u: Usuario, clave: String, cambiar: Boolean): String? {
        Claves.debil(clave, u.usuario)?.let { return it }
        val h = cifrar(clave)
        tx { it.update("usuario", valores("clave" to h, "cambiar" to cambiar, "fallos" to 0, "bloqueado" to 0), "id=?", arrayOf("${u.id}"))
            auditar("contraseña cambiada", u.usuario) }
        return null
    }
    fun claveCorrecta(u: Usuario, clave: String) = filas("SELECT clave FROM usuario WHERE id=?", u.id) { it.getString(0) }.any { coincide(clave, it) }

    fun cambiarUsuario(u: Usuario, campo: String, valor: Any) = tx {
        it.update("usuario", valores(campo to valor), "id=?", arrayOf("${u.id}"))
        auditar("usuario modificado", "${u.usuario}: $campo = $valor")
    }

    // ---- Verificaciones ----
    private val resumen = """SELECT v.*,
        (SELECT GROUP_CONCAT(DISTINCT cliente) FROM orden WHERE verif=v.id) clientes,
        (SELECT GROUP_CONCAT(numero,', ') FROM orden WHERE verif=v.id) ordenes,
        (SELECT COUNT(DISTINCT lpn) FROM bulto WHERE permitido=1 AND orden IN(SELECT id FROM orden WHERE verif=v.id)) total,
        (SELECT COUNT(DISTINCT b.lpn) FROM bulto b JOIN orden o ON o.id=b.orden JOIN lectura l ON l.verif=o.verif AND l.lpn=b.lpn WHERE o.verif=v.id AND b.permitido=1) contados
        FROM verif v WHERE """
    private fun verif(c: Cursor) = Verif(c.n("id").toLong(), c.s("estado"), c.s("creada"), c.s("cerrada"), c.s("agente"), c.s("cerro"),
        c.s("placa"), c.s("conductor"), c.s("sello"), c.s("motivo"), c.n("reconfirmada") == 1, c.n("enviada") == 1, c.n("practica") == 1,
        c.s("clientes"), c.s("ordenes"), c.n("contados"), c.n("total"))

    fun verif(id: Long) = filas(resumen + "v.id=?", id, f = ::verif).first()
    fun abiertas(practica: Boolean) = filas(resumen + "v.estado='abierta' AND v.practica=${if (practica) 1 else 0} ORDER BY v.id DESC", f = ::verif)
    fun porEnviar() = filas(resumen + "v.estado IN('completa','incompleta','anulada') AND v.enviada=0 AND v.practica=0 ORDER BY v.id", f = ::verif)
    fun cerradas() = filas(resumen + "v.estado IN('completa','incompleta') ORDER BY v.cerrada DESC LIMIT 15", f = ::verif)
    fun marcarEnviada(id: Long) = writableDatabase.update("verif", valores("enviada" to 1), "id=?", arrayOf("$id"))
    fun historial(q: String): List<Verif> {
        val t = buscable(q)
        return if (t.isEmpty()) filas(resumen + "1=1 ORDER BY v.id DESC LIMIT 200", f = ::verif)
        else filas(resumen + "(instr(v.creada,?)>0 OR instr(IFNULL(v.cerrada,''),?)>0 OR EXISTS(SELECT 1 FROM orden o WHERE o.verif=v.id AND (instr(upper(o.numero),?)>0 OR instr(upper(o.cliente),?)>0 " +
            "OR instr(upper(IFNULL(o.carga,'')),?)>0 OR EXISTS(SELECT 1 FROM bulto b WHERE b.orden=o.id AND ltrim(b.lpn,'0')=ltrim(?,'0'))))) ORDER BY v.id DESC LIMIT 200",
            t, t, t, t, t, t, f = ::verif)
    }

    /** Otras verificaciones de esta PDT con la misma orden. */
    fun previas(o: Orden, practica: Boolean) = filas(resumen + "v.practica=${if (practica) 1 else 0} AND v.estado<>'anulada' AND EXISTS(SELECT 1 FROM orden o WHERE o.verif=v.id AND o.numero=? AND o.wms=?) ORDER BY v.id DESC",
        o.numero, o.wmsId, f = ::verif)

    fun conteo(v: Long): Conteo {
        val lp = filas("SELECT b.orden,b.lpn FROM bulto b JOIN orden o ON o.id=b.orden WHERE o.verif=? AND b.permitido=1", v) { it.getLong(0) to it.getString(1) }
            .groupBy({ it.first }, { it.second })
        val no = filas("SELECT b.orden,b.lpn,b.estatus FROM bulto b JOIN orden o ON o.id=b.orden WHERE o.verif=? AND b.permitido=0", v) { it.getLong(0) to (it.getString(1) to it.getString(2)) }
            .groupBy({ it.first }, { it.second })
        return Conteo(filas("SELECT * FROM orden WHERE verif=? ORDER BY id", v) {
            Orden(it.s("numero"), it.s("wms"), it.s("cliente"), it.s("carga").ifEmpty { null }, lp[it.n("id").toLong()].orEmpty().toSet(), it.n("cliente_manual") == 1, no[it.n("id").toLong()].orEmpty().toMap()) },
            filas("SELECT * FROM lectura WHERE verif=? ORDER BY id", v) { Lectura(it.s("lpn"), it.s("usuario"), it.s("fecha"), it.n("manual") == 1) })
    }

    fun agregarOrdenes(verif: Long?, nuevas: List<Orden>, practica: Boolean): Long = tx { db ->
        val v = verif ?: db.insertOrThrow("verif", null, valores("practica" to practica, "agente" to Sesion.u!!.nombre, "creada" to fecha()))
        nuevas.forEach { o ->
            val id = db.insertOrThrow("orden", null, valores("verif" to v, "numero" to o.numero, "wms" to o.wmsId, "cliente" to o.cliente, "carga" to o.carga, "cliente_manual" to o.clienteManual))
            guardarBultos(db, id, o)
            auditar("orden agregada", "Verificación $v, orden ${o.numero}, ${o.lpns.size} bultos" + (if (o.noCargados.isEmpty()) "" else ", sin cargar en WMS: ${Estatus.resumen(o.noCargados.values)}") + if (o.clienteManual) ", cliente escrito a mano: ${o.cliente}" else "")
        }
        v
    }

    private fun guardarBultos(db: SQLiteDatabase, id: Long, o: Orden) {
        o.lpns.forEach { db.insertOrThrow("bulto", null, valores("orden" to id, "lpn" to it)) }
        o.noCargados.forEach { (l, e) -> db.insertOrThrow("bulto", null, valores("orden" to id, "lpn" to l, "permitido" to false, "estatus" to e)) }
    }

    fun corregirCliente(v: Long, numero: String, cliente: String) = tx {
        it.update("orden", valores("cliente" to cliente), "verif=? AND numero=? AND cliente_manual=1", arrayOf("$v", numero))
        auditar("cliente corregido", "Verificación $v, orden $numero: $cliente")
    }

    fun guardarLpns(v: Long, ordenes: List<Orden>) = tx { db ->
        ordenes.forEach { o ->
            val id = filas("SELECT id FROM orden WHERE verif=? AND numero=?", v, o.numero) { it.getLong(0) }.first()
            db.delete("bulto", "orden=?", arrayOf("$id"))
            guardarBultos(db, id, o)
        }
        auditar("orden cambió en el WMS", "Verificación $v")
    }

    fun leer(v: Long, l: Lectura) = writableDatabase.insertOrThrow("lectura", null, valores("verif" to v, "lpn" to l.lpn, "usuario" to l.usuario, "fecha" to l.fecha, "manual" to l.manual))
    fun ajeno(v: Long, codigo: String) = writableDatabase.insertOrThrow("ajeno", null, valores("verif" to v, "codigo" to codigo, "usuario" to Sesion.u!!.nombre, "fecha" to fecha()))
    fun ajenos(v: Long) = filas("SELECT codigo,MIN(fecha),usuario FROM ajeno WHERE verif=? GROUP BY codigo ORDER BY 2", v) { Triple(it.getString(0), it.getString(1), it.getString(2)) }
    fun quitar(v: Long, lpn: String) = tx { it.delete("lectura", "verif=? AND lpn=?", arrayOf("$v", lpn)); auditar("lectura quitada", "Verificación $v, LPN $lpn") }

    fun cerrar(v: Long, estado: String, placa: String, conductor: String, sello: String, motivo: String, reconfirmada: Boolean) = tx {
        it.update("verif", valores("estado" to estado, "cerrada" to fecha(), "cerro" to Sesion.u!!.nombre, "placa" to Cierre.codigo(placa).take(20), "sello" to Cierre.codigo(sello).take(20),
            "conductor" to conductor.trim().take(80), "motivo" to motivo.trim().take(300), "reconfirmada" to reconfirmada), "id=? AND estado='abierta'", arrayOf("$v"))
        auditar("verificación $estado", "Verificación $v" + if (reconfirmada) "" else ", sin reconfirmar con el WMS")
    }

    /** Un informe por entrega, solo con los LPN de esa entrega. */
    fun informes(v: Verif, pdt: String): List<DatosInforme> {
        val c = conteo(v.id)
        val orden = c.lecturas.reversed()
        return c.ordenes.map { o ->
            val leidos = orden.filter { it.lpn in o.lpns }
            DatosInforme(o.numero, o.cliente, o.clienteManual, o.carga.orEmpty(), o.lpns.size, v.creada, v.cerrada,
                leidos.map { it.usuario }.distinct().joinToString().ifEmpty { v.agente }, v.cerro, v.placa, v.conductor, v.sello, v.motivo,
                leidos, (o.lpns - leidos.map { it.lpn }.toSet()).sorted(), pdt, v.id, v.practica)
        }
    }

    fun csv(v: Verif, pdt: String): String {
        val c = conteo(v.id)
        val leidas = c.lecturas.associateBy { it.lpn }
        val filas = ArrayList<List<Any?>>()
        filas += listOf("PDT", "Verificacion", "Estado", "Cliente", "Orden", "Transporte", "LPN", "Resultado", "Fecha y hora de escaneo", "Agente", "LPN digitado", "Placa o contenedor", "Chofer", "Sello", "Motivo", "Fecha y hora de salida", "Cerro", "Reconfirmada WMS", "Cliente escrito a mano")
        fun fila(cl: String, o: String, t: String?, lpn: String, r: String, h: String?, a: String?, d: String, cm: Boolean = false) {
            filas += listOf(pdt, v.id, v.estadoTexto, cl, o, t, lpn, r, h, a, d, v.placa, v.conductor, v.sello, v.motivo, v.cerrada, v.cerro, if (v.reconfirmada) "Si" else "No", if (cm) "Si" else "")
        }
        c.ordenes.forEach { o -> o.lpns.sorted().forEach { l ->
            val x = leidas[l]
            fila(o.cliente, o.numero, o.carga, l, if (x != null) "Contado" else "Falta", x?.fecha, x?.usuario, if (x?.manual == true) "Si" else "", o.clienteManual)
        } }
        c.ordenes.forEach { o -> o.noCargados.forEach { (l, e) -> fila(o.cliente, o.numero, o.carga, l, "Sin cargar en WMS (${Estatus.nombre(e)})", null, null, "", o.clienteManual) } }
        c.sobrantes.forEach { l -> fila("", "", "", l, "Contado, ya no figura cargado en la orden", leidas[l]?.fecha, leidas[l]?.usuario, "") }
        ajenos(v.id).forEach { (cod, f, u) -> fila("", "", "", cod, if (c.estadoNoCargado(cod) != null) "Escaneado sin estar cargado en WMS" else "No pertenece", f, u, "") }
        return Csv.texto(filas)
    }
}
