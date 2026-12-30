# Centinela

App para PDT Zebra MC3300 que verifica la salida de mercancía: escaneas la orden o el transporte, cuentas los LPN y ves la barra llenarse. **Lee Oracle WMS y nunca le escribe.** No necesita servidor.

Este repositorio no lleva usuarios ni contraseñas, ni la dirección del WMS. Sí trae por defecto dos direcciones internas: la impresora y la carpeta de los informes. Se escriben en la PDT y quedan cifrados ahí.

## Publicar

1. **Repositorio:** crea uno en GitHub, **público** (si es privado, el QR pide iniciar sesión), y sube todo el contenido de esta carpeta, incluida `.github`.
2. **Firma, una sola vez:** en Windows, clic derecho en `herramientas/crear_firma.ps1`, *Ejecutar con PowerShell*. Crea dos archivos de texto en `Documentos\Firma Centinela`. En GitHub, entra a *Settings, Secrets and variables, Actions, New repository secret* y crea estos dos, pegando el contenido de cada archivo:
   - `KEYSTORE_BASE64`
   - `KEYSTORE_PASSWORD`
3. **Compilar:** en *Actions, Compilar y publicar APK*, pulsa *Run workflow*. Después, cada cambio que subas publica una versión nueva.
4. **QR:** queda en [Releases](../../releases/latest) como `QR-Centinela.png`. Imprímelo una vez: siempre baja la última versión.

> Guarda copia de `Firma Centinela`. Si se pierde, para actualizar habría que desinstalar la app y se borraría el historial de cada PDT.

## Instalar en la PDT

1. Escanea el QR con ASW Instalador, o con Chrome y DataWedge. La MC3300 necesita lector 2D; si es láser 1D, escribe el enlace en Chrome.
2. Acepta la instalación. Android pide permitir *orígenes desconocidos* la primera vez.
3. Abre Centinela y crea el administrador de esa PDT. Arranca en **modo práctica** con las órdenes 0005, 0006, 0007, 0008 (sin cliente), 0009 (a medio cargar), 0010 (sin cargar, no abre) y el transporte T100. Los LPN van de `LPN000001` a `LPN000016` (0007: del 101 al 148; 0008: del 201 al 205; 0009: del 301 al 306).
4. *Menú, Ajustes*: escribe los datos del WMS y toca **Guardar y probar con una orden**. Elige la consulta solo si la cantidad y los LPN coinciden con el WMS. Eso activa el modo real.
5. Configura la carpeta de red. Ahí llega un informe PDF por entrega (`Informes\\2026-12`) y los datos en CSV (`Datos CSV`); si no hay red, se envían después, al abrir la app.
6. En *Ajustes, Datos que se piden al cerrar* decides si placa o contenedor, chofer y sello son obligatorios, opcionales o no se piden.
7. En *Ajustes, Impresora de informes* está la IP de la Ricoh (puerto 9100). *Guardar e imprimir prueba* saca una hoja.
8. *Menú, Usuarios*: crea a los agentes.

DataWedge se configura solo: la app crea el perfil **Centinela** con la regla `SinCerosIzquierda` (quita los ceros a la izquierda). Cada lectura pita, y la app sube el volumen si está por debajo del 70 %.

## Actualizar sin perder datos

Instala la versión nueva **encima**, con el mismo QR. Se conservan usuarios, ajustes, claves e historial. Se pierden solo si desinstalas la app o borras sus datos. Si la firma cambiara, GitHub no publica la versión.

## Qué bultos se pueden contar

Solo los LPN que el WMS tenga en estatus **Loaded** (cargado) o **Shipped** (enviado). Los demás salen en rojo y no se cuentan.

## Roles

| Rol | Puede |
|---|---|
| Agente | Verificar |
| Supervisor | Lo anterior, historial y anular |
| Administrador | Todo, más usuarios, ajustes y auditoría |

## Anular o eliminar

En curso: *Historial*, tocar la verificación, **Anular**. Ya cerrada: **Opciones, Eliminar**, con motivo y la contraseña de un administrador. Su PDF pasa a `Informes\Eliminadas`, marcado SIN VALIDEZ, y todo queda en la auditoría.

## Órdenes del mismo camión

Al escanear una orden, la app busca las demás con el mismo **nombre** de cliente (`cust_name`), de cualquier país y bodega, con LPN cargados o enviados en los últimos 10 días (configurable). Las del mismo número de transporte (`cust_field_1`, el del visor) salen primero y ya marcadas. El agente confirma las que se van. También se puede escanear el número de transporte. Escanear una orden que no está en la lista la agrega.

## Si el WMS no responde

La app ofrece **Contar sin WMS**: se escribe el destinatario y la cantidad de bultos, y se escanean los LPN. Con varias entregas, el código de cada una cambia a cuál se suman. Cuando el WMS vuelve, la app compara sola y vuelve a mandar el informe con el resultado. Para practicar: entrega 0099. En Ajustes se puede exigir un administrador o prohibirlo.

## Versiones

Cada cambio sube el número en `version.txt` y se anota en `Novedades.kt`; si no coinciden, GitHub no compila. En la app se ve en la entrada, en la pantalla principal y en *Menú, Versión y novedades*.

## Si se pierde una PDT

Cambia la contraseña del API en el WMS y la de la carpeta de red, y actualízalas en las demás PDT.
