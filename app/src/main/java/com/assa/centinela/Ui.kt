package com.assa.centinela

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

const val AZUL = 0xFF0070F2.toInt(); const val TINTA = 0xFF1D2D3E.toInt(); const val SUAVE = 0xFF556B82.toInt()
const val LINEA = 0xFFD9DFE5.toInt(); const val VERDE = 0xFF256F3A.toInt(); const val ROJO = 0xFFAA0808.toInt()
const val AMBAR = 0xFFA45D00.toInt(); const val VERDE2 = 0xFFF5FAE5.toInt(); const val AMBAR2 = 0xFFFFF8D6.toInt()

/** Base de todas las pantallas: sesión, escáner, trabajo en segundo plano y piezas de interfaz. */
abstract class Pantalla : Activity() {
    companion object { private val hilos = Executors.newFixedThreadPool(3) }

    protected open val nivel = 0 // 0 agente, 1 supervisor, 2 admin, -1 sin sesión
    protected val datos by lazy { Datos.de(this) }
    protected lateinit var config: Config
    protected lateinit var raiz: LinearLayout
    private var receptor: BroadcastReceiver? = null
    var alEscanear: ((String) -> Unit)? = null
    private var espera: AlertDialog? = null

    protected abstract fun armar()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        config = Config(this)
        if (!permitido()) return
        raiz = columna()
        setContentView(raiz)
        armar()
    }

    private fun permitido(): Boolean {
        if (nivel < 0 || (Sesion.vigente() && Sesion.u!!.nivel >= nivel)) return true
        Sesion.u = null
        startActivity(Intent(this, EntrarActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
        return false
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || !permitido()) return
        config = Config(this)
        receptor = Escaner.escuchar(this) { t ->
            if (permitido()) { Sesion.tocar(); sonarLectura(); alEscanear?.invoke(t) }
        }
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        Sonidos.de(this).asegurarVolumen()
        refrescar()
    }

    /** Pitido de cada lectura. El conteo usa los suyos: correcto, repetido, error y completo. */
    protected open fun sonarLectura() = Sonidos.de(this).ok()
    protected open fun refrescar() = Unit
    override fun onPause() { receptor?.let(::unregisterReceiver); receptor = null; super.onPause() }
    override fun onDestroy() { espera?.dismiss(); super.onDestroy() }
    override fun onUserInteraction() { super.onUserInteraction(); if (nivel < 0 || permitido()) Sesion.tocar() }

    protected fun <T> fondo(texto: String?, tarea: () -> T, error: (Exception) -> Unit = { avisar(mensaje(it)) }, listo: (T) -> Unit) {
        if (texto != null) espera = AlertDialog.Builder(this).setMessage(texto).setCancelable(false).show()
        hilos.execute {
            val r = try { Result.success(tarea()) } catch (e: Exception) { Log.w("Centinela", e.javaClass.simpleName); Result.failure(e) }
            runOnUiThread {
                if (texto != null) { espera?.dismiss(); espera = null }
                if (!isDestroyed && !isFinishing) r.fold(listo) { error(it as Exception) }
            }
        }
    }
    protected fun mensaje(e: Exception) = when (e) {
        is ErrorWms, is IllegalArgumentException -> e.message.orEmpty()
        is jcifs.smb.SmbAuthException -> "La carpeta de red rechazó el usuario o la contraseña."
        is jcifs.smb.SmbException -> "No se pudo usar la carpeta de red: ${e.message}"
        is java.io.IOException -> "No hay conexión de red."
        else -> "Algo falló (${e.javaClass.simpleName}). Avisa a IT."
    }

    /** Versiones públicas para las funciones compartidas entre pantallas. */
    fun <T> trabajar(texto: String, tarea: () -> T, error: (Exception) -> Unit = { avisar(mensaje(it)) }, listo: (T) -> Unit) = fondo(texto, tarea, error, listo)
    fun mensajeDe(e: Exception) = mensaje(e)

    val version: String get() = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()

    // ---- Piezas ----
    fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    fun columna(margen: Int = 0) = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; dp(margen).let { setPadding(it, it, it, it) } }
    fun forma(c: Int, borde: Int = c, r: Int = 8) = GradientDrawable().apply { setColor(c); cornerRadius = dp(r).toFloat(); setStroke(dp(1), borde) }
    fun texto(t: CharSequence, tam: Float = 16f, color: Int = TINTA, negrita: Boolean = false) = TextView(this).apply {
        text = t; textSize = tam; setTextColor(color); if (negrita) typeface = Typeface.DEFAULT_BOLD }
    fun boton(t: String, principal: Boolean = false, f: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; textSize = 15f; stateListAnimator = null; minimumWidth = 0; minWidth = 0
        setPadding(dp(8), dp(4), dp(8), dp(4))
        setTextColor(if (principal) Color.WHITE else AZUL)
        background = RippleDrawable(ColorStateList.valueOf(0x330070F2), if (principal) forma(AZUL) else forma(Color.WHITE, 0xFFBCC3CA.toInt()), null)
        setOnClickListener { f() }
    }
    fun campo(pista: String, valor: String = "", clave: Boolean = false, mayus: Boolean = false) = vestir(EditText(this), pista, valor, clave, mayus)
    /** Campo que sugiere mientras se escribe. */
    fun campoSugerido(pista: String, lista: List<String>, mayus: Boolean = false) = (vestir(android.widget.AutoCompleteTextView(this), pista, "", false, mayus) as android.widget.AutoCompleteTextView).apply {
        threshold = 1; setAdapter(android.widget.ArrayAdapter(this@Pantalla, android.R.layout.simple_dropdown_item_1line, lista)) }
    private fun vestir(c: EditText, pista: String, valor: String, clave: Boolean, mayus: Boolean) = c.apply {
        hint = pista; setText(valor); textSize = 16f; setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or when {
            clave -> InputType.TYPE_TEXT_VARIATION_PASSWORD
            mayus -> InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            else -> InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS }
        setPadding(dp(10), dp(10), dp(10), dp(10)); background = forma(Color.WHITE, 0xFF758CA4.toInt(), 6)
        if (clave) isSaveEnabled = false
    }
    fun LinearLayout.mas(v: View, arriba: Int = 8, peso: Float = 0f, alto: Int = WRAP_CONTENT): View {
        val horiz = orientation == LinearLayout.HORIZONTAL
        addView(v, LinearLayout.LayoutParams(if (horiz && peso > 0) 0 else if (horiz) WRAP_CONTENT else MATCH_PARENT, if (!horiz && peso > 0) 0 else alto, peso).apply {
            if (horiz) { if (childCount > 0) leftMargin = dp(6) } else topMargin = dp(arriba) })
        return v
    }
    fun fila(vararg v: View) = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; v.forEach { mas(it, peso = 1f, alto = dp(46)) } }

    fun barra(titulo: String, menu: (() -> Unit)? = null) {
        raiz.mas(LinearLayout(this).apply {
            setBackgroundColor(Color.WHITE); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(4), dp(6), dp(4))
            mas(texto(titulo, 18f, negrita = true), peso = 1f)
            if (menu != null) mas(boton("Menú", f = menu), alto = dp(40))
        }, 0)
        if (!config.real) raiz.mas(texto("Modo práctica: los datos son inventados", 13f, AMBAR).apply { gravity = Gravity.CENTER; setBackgroundColor(AMBAR2); setPadding(0, dp(3), 0, dp(3)) }, 0)
    }
    fun cuerpo(): LinearLayout { val c = columna(12); raiz.mas(ScrollView(this).apply { addView(c) }, 0, 1f); return c }

    fun avisar(t: String, listo: () -> Unit = {}) { AlertDialog.Builder(this).setMessage(t).setPositiveButton("Entendido") { _, _ -> listo() }.show() }
    fun preguntar(t: String, si: String, f: () -> Unit) { AlertDialog.Builder(this).setMessage(t).setNegativeButton("Cancelar", null).setPositiveButton(si) { _, _ -> f() }.show() }

    /** Diálogo con campos; f devuelve true para cerrarlo. */
    fun formulario(titulo: String, si: String, campos: List<View>, f: (AlertDialog) -> Boolean): AlertDialog {
        val c = columna(16); campos.forEach { c.mas(it) }
        val d = AlertDialog.Builder(this).setTitle(titulo).setView(ScrollView(this).apply { addView(c) }).setNegativeButton("Cancelar", null).setPositiveButton(si, null).create()
        d.setOnShowListener { d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { if (f(d)) d.dismiss() } }
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        d.show()
        return d
    }

    inner class Lista<T>(val crear: (T) -> View) : BaseAdapter() {
        var items: List<T> = emptyList()
            set(v) { field = v; notifyDataSetChanged() }
        override fun getCount() = items.size
        override fun getItem(p: Int) = items[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(p: Int, v: View?, g: ViewGroup) = crear(items[p])
    }
    fun renglon(titulo: String, nota: String, derecha: View? = null) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(8))
        mas(columna().apply { mas(texto(titulo, 16f, negrita = true), 0); if (nota.isNotEmpty()) mas(texto(nota, 13f, SUAVE), 0) }, peso = 1f)
        if (derecha != null) mas(derecha)
    }
}

/** La barra se llena bulto por bulto; con más de 40 pasa a ser continua. */
class BarraBultos(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    var lleno = AZUL
    private var n = 0; private var t = 0
    fun poner(n: Int, t: Int, color: Int) { this.n = n; this.t = t; lleno = color; contentDescription = "$n de $t bultos"; invalidate() }
    override fun onDraw(c: Canvas) {
        if (t == 0) return
        val h = height.toFloat(); val w = width.toFloat(); val e = resources.displayMetrics.density * 2
        if (t <= 40) { val a = (w + e) / t; for (i in 0 until t) { p.color = if (i < n) lleno else 0xFFDDE3E9.toInt(); c.drawRoundRect(i * a, 0f, i * a + a - e, h, e, e, p) } }
        else { p.color = 0xFFDDE3E9.toInt(); c.drawRoundRect(0f, 0f, w, h, e, e, p); p.color = lleno; c.drawRoundRect(0f, 0f, w * n / t, h, e, e, p) }
    }
}
