package com.assa.centinela

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import java.io.BufferedOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

object Impresion {
    /** Guarda los trazos y los repite por franjas: una hoja completa no cabe cómoda en la memoria de la MC3300. */
    private class Trazos : Lienzo {
        val hojas = ArrayList<ArrayList<(Canvas) -> Unit>>()
        private val p = Paint().apply { color = Color.BLACK; isAntiAlias = false; isSubpixelText = true }
        private fun letra(tam: Float, negrita: Boolean) { p.textSize = tam; p.typeface = if (negrita) Typeface.DEFAULT_BOLD else Typeface.DEFAULT }
        override fun pagina() { hojas += ArrayList<(Canvas) -> Unit>() }
        override fun texto(t: String, x: Float, y: Float, tam: Float, negrita: Boolean, color: Int) { hojas.last() += { c -> letra(tam, negrita); c.drawText(t, x, y, p) } }
        /** En blanco y negro solo se dibujan las líneas; los fondos grises se omiten. */
        override fun caja(x: Float, y: Float, ancho: Float, alto: Float, color: Int) { if (alto <= 1f) hojas.last() += { c -> c.drawRect(x, y, x + ancho, y + 0.5f, p) } }
        override fun ancho(t: String, tam: Float, negrita: Boolean): Float { letra(tam, negrita); return p.measureText(t) }
    }

    private const val FRANJA = 220

    private fun hoja(pcl: Pcl, trazos: List<(Canvas) -> Unit>) {
        val b = Bitmap.createBitmap(Pcl.ANCHO, FRANJA, Bitmap.Config.ARGB_8888)
        val px = IntArray(Pcl.ANCHO * FRANJA); val esc = Pcl.PPP / 72f
        try {
            pcl.pagina { y, f ->
                if (y % FRANJA == 0) {
                    b.eraseColor(Color.WHITE)
                    val c = Canvas(b)
                    c.translate(-Pcl.IZQUIERDA.toFloat(), -y.toFloat()); c.scale(esc, esc)
                    trazos.forEach { it(c) }
                    b.getPixels(px, 0, Pcl.ANCHO, 0, 0, Pcl.ANCHO, FRANJA)
                }
                val base = (y % FRANJA) * Pcl.ANCHO
                for (x in 0 until Pcl.ANCHO) if ((px[base + x] shr 8 and 255) < 128) f[x shr 3] = (f[x shr 3].toInt() or (128 shr (x and 7))).toByte()
            }
        } finally { b.recycle() }
    }

    private fun mandar(destino: String, trabajos: List<Trazos>) {
        val (ip, puerto) = impresora(destino)
        try {
            Socket().use { s ->
                s.connect(InetSocketAddress(ip, puerto), 6000)
                val o = BufferedOutputStream(s.getOutputStream(), 32768)
                val pcl = Pcl(o)
                pcl.iniciar()
                trabajos.forEach { t -> t.hojas.forEach { hoja(pcl, it) } }
                pcl.terminar()
                s.shutdownOutput()
            }
        } catch (e: IOException) {
            throw IllegalArgumentException("No se pudo imprimir en $ip. Revisa que la impresora esté encendida y que esta PDT llegue a su red.")
        }
    }

    fun imprimir(destino: String, informes: List<DatosInforme>) = mandar(destino, informes.map { d ->
        val n = Informe(d, Trazos(), 0).dibujar()
        Trazos().also { Informe(d, it, n).dibujar() }
    })

    fun prueba(destino: String, pdt: String) = mandar(destino, listOf(Trazos().apply {
        pagina()
        texto("Centinela", 42f, 90f, 26f, true, 0)
        texto("Prueba de impresión desde la PDT ${pdt.ifEmpty { "sin nombre" }}", 42f, 116f, 13f, false, 0)
        texto(fechaVista(fecha()), 42f, 136f, 13f, false, 0)
    }))
}
