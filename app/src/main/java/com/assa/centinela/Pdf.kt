package com.assa.centinela

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream

object Pdf {
    private class Hojas(private val doc: PdfDocument) : Lienzo {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private var hoja: PdfDocument.Page? = null
        private var n = 0
        private lateinit var c: Canvas
        override fun pagina() {
            cerrar()
            hoja = doc.startPage(PdfDocument.PageInfo.Builder(Informe.ANCHO, Informe.ALTO, ++n).create()).also { c = it.canvas }
        }
        fun cerrar() { hoja?.let(doc::finishPage); hoja = null }
        private fun letra(tam: Float, negrita: Boolean) { p.textSize = tam; p.typeface = if (negrita) Typeface.DEFAULT_BOLD else Typeface.DEFAULT }
        override fun texto(t: String, x: Float, y: Float, tam: Float, negrita: Boolean, color: Int) { letra(tam, negrita); p.color = color; c.drawText(t, x, y, p) }
        override fun caja(x: Float, y: Float, ancho: Float, alto: Float, color: Int) { p.color = color; c.drawRect(x, y, x + ancho, y + alto, p) }
        override fun ancho(t: String, tam: Float, negrita: Boolean): Float { letra(tam, negrita); return p.measureText(t) }
    }

    private fun hacer(d: DatosInforme, paginas: Int): Pair<Int, ByteArray> {
        val doc = PdfDocument()
        try {
            val h = Hojas(doc)
            val n = Informe(d, h, paginas).dibujar()
            h.cerrar()
            return n to ByteArrayOutputStream().also { doc.writeTo(it) }.toByteArray()
        } finally { doc.close() }
    }

    /** La primera pasada solo cuenta las páginas. */
    fun crear(d: DatosInforme): ByteArray = hacer(d, hacer(d, 0).first).second
}
