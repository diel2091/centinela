package com.assa.centinela

/** Cambios de cada versión, la más nueva primero. La primera debe ser igual a version.txt (lo revisa una prueba). */
object Novedades {
    val LISTA = listOf(
        "1.11.0" to listOf("Al escanear una orden salen las demás con el mismo nombre de cliente, de cualquier país y bodega", "Lista nueva con tarjetas grandes: se marca tocando, escaneando o con el teclado", "Agregar otra orden desde la misma lista", "Si la orden no está en el WMS lo avisa y deja seguir en modo manual", "El país sale en la lista y en el informe", "Días de búsqueda configurables en Ajustes"),
        "1.10.0" to listOf("Al abrir una entrega sugiere las que el WMS puso en la misma carga (camión), ya marcadas", "Del mismo cliente solo muestra las recientes: ya no salen las de años atrás", "Avisa si no se pudo buscar otras entregas"),
        "1.9.0" to listOf("La versión se ve en la entrada y en la pantalla principal", "Menú, Versión y novedades: lista de cambios"),
        "1.8.0" to listOf("Contar sin WMS cuando está caído, y comparar solo cuando vuelve", "Muestra las demás entregas del mismo cliente para marcarlas", "Número de visor y número de transporte al cerrar", "Carpeta de informes puesta por defecto"),
        "1.7.0" to listOf("Eliminar verificaciones cerradas con contraseña de administrador"),
        "1.6.0" to listOf("Imprimir el informe directo en la Ricoh"),
        "1.5.0" to listOf("Informe PDF por entrega en la carpeta compartida", "Placa o contenedor y chofer obligatorios", "El administrador decide qué datos son obligatorios"),
        "1.4.0" to listOf("Solo se cuentan los LPN cargados o enviados en el WMS"),
        "1.3.0" to listOf("Avisa si escanean el código de la orden en vez del LPN"),
        "1.2.0" to listOf("No cuenta los ceros a la izquierda", "Pitido en cada lectura"),
        "1.1.0" to listOf("Fecha y hora de cada LPN y de la salida", "Cliente escrito a mano si el WMS no lo trae"),
        "1.0.0" to listOf("Primera versión")
    )
    fun texto() = LISTA.joinToString("\n\n") { (v, c) -> "Versión $v\n" + c.joinToString("\n") { "• $it" } }
}
