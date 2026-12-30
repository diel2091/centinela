package com.assa.centinela

import java.io.ByteArrayOutputStream
import java.io.OutputStream

/**
 * Trabajo de impresión en PCL 5e, el lenguaje de fábrica de la Ricoh IM 3000. Va como imagen a 300 ppp en carta,
 * así que no depende de drivers ni de opciones de la impresora.
 */
class Pcl(private val s: OutputStream) {
    companion object {
        const val PPP = 300
        /** La hoja PCL carta empieza a 1/4 de pulgada del borde. */
        const val IZQUIERDA = 75
        const val ANCHO = 2400; const val ALTO = 3300
        const val BYTES = ANCHO / 8

        /** Compresión TIFF PackBits (método 2). */
        fun comprimir(f: ByteArray, largo: Int): ByteArray {
            val o = ByteArrayOutputStream(); var i = 0
            while (i < largo) {
                var r = 1
                while (i + r < largo && r < 128 && f[i + r] == f[i]) r++
                if (r > 1) { o.write(1 - r); o.write(f[i].toInt()); i += r } else {
                    val ini = i++
                    while (i < largo && i - ini < 128 && !(i + 1 < largo && f[i] == f[i + 1])) i++
                    o.write(i - ini - 1); o.write(f, ini, i - ini)
                }
            }
            return o.toByteArray()
        }
    }

    private fun e(t: String) = s.write(("\u001b$t").toByteArray(Charsets.ISO_8859_1))

    fun iniciar() {
        e("%-12345X@PJL JOB NAME=\"Centinela\"\r\n@PJL ENTER LANGUAGE=PCL\r\n")
        e("E"); e("&l2A"); e("&l0O"); e("&l0E"); e("&l0L"); e("&u${PPP}D"); e("*t${PPP}R")
    }

    /** fila(y, bytes) llena una línea de ANCHO puntos: bit en 1 es negro. */
    fun pagina(fila: (Int, ByteArray) -> Unit) {
        e("*p0x0Y"); e("*r0F"); e("*r${ANCHO}S"); e("*r1A"); e("*b2M")
        val f = ByteArray(BYTES); var vacias = 0
        for (y in 0 until ALTO) {
            f.fill(0); fila(y, f)
            val n = f.indexOfLast { it != 0.toByte() } + 1
            if (n == 0) { vacias++; continue }
            if (vacias > 0) { e("*b${vacias}Y"); vacias = 0 }
            val c = comprimir(f, n)
            e("*b${c.size}W"); s.write(c)
        }
        e("*rC"); s.write(12)
    }

    fun terminar() { e("E"); e("%-12345X@PJL EOJ\r\n"); e("%-12345X"); s.flush() }
}

/** "192.168.1.5" o "192.168.1.5:9100" -> dirección y puerto. */
fun impresora(t: String): Pair<String, Int> {
    val m = Regex("([A-Za-z0-9.-]+)(?::(\\d{1,5}))?").matchEntire(t.trim())
    val h = m?.groupValues?.get(1).orEmpty(); val p = m?.groupValues?.get(2).orEmpty().ifEmpty { "9100" }.toInt()
    val malaIp = Regex("[\\d.]+").matches(h) && !Regex("(\\d{1,3}\\.){3}\\d{1,3}").matches(h)
    if (h.isEmpty() || malaIp || h.split('.').any { (it.toIntOrNull() ?: 0) > 255 } || p !in 1..65535)
        throw IllegalArgumentException("La IP de la impresora debe ser como 192.168.12.53")
    return h to p
}
