# Punto de venta para Android

Aplicación en español para llevar inventario y registrar ventas en el dispositivo. Usa pesos mexicanos (MXN), piezas enteras y kilogramos con hasta tres decimales. La base de datos y las fotos se guardan localmente.

## Uso

- Abre el menú de la esquina superior izquierda para desplegar **Inventario**, **Ventas**, **Movimientos**, **Notificaciones**, **Caja** y **Respaldo**.
- En **Inventario**, agrega productos con nombre, descripción, precios de compra y de venta al público, existencia inicial, código de barras y una foto de la galería. La diferencia entre ambos precios se muestra en verde si hay ganancia y en rojo si hay pérdida. Al editar, abre **Unidad de venta** para pasar de pieza a granel o viceversa. Captura la existencia y los precios de la nueva unidad para que el cambio quede en el historial.
- En **Inventario → Exportar Excel**, guarda un archivo `.xlsx` con el catálogo completo y sus existencias actuales. Incluye código de barras, unidad, precios, ganancia bruta unitaria y valor al costo.
- En **Inventario → Exportar como catálogo**, descarga o comparte un PDF de los productos activos con sus nombres, fotos y precios al público por pieza o kilogramo.
- En **Inventario → Editar → Quitar producto**, retira la ficha completa del catálogo. El Excel de inventario conserva la ficha y la fecha del retiro en la hoja **Productos retirados**. Las ventas históricas quedan registradas.
- En el formulario del producto, **Cuadrar imagen** permite arrastrar la foto y ajustar el zoom. Usa **Aplicar recorte** y luego **Guardar** para actualizar la ficha.
- En **Ajustar existencia**, usa las flechas para sumar o restar una pieza o un kilogramo por toque. Mantén una flecha presionada para repetir. También puedes escribir una cantidad positiva para una entrada o negativa para una salida.
- En **Ventas**, crea o abre tickets guardados en el dispositivo. Las flechas de **Venta actual** ajustan una pieza o un kilogramo por toque y **Cambiar** permite capturar una cantidad y confirmar la diferencia. El inventario se descuenta al registrar la venta. Los tickets abiertos conservan sus productos mientras cambias de pantalla o cierras la app.
- En **Notificaciones**, revisa los productos con menos de cinco piezas o kilogramos y los agotados. El amarillo indica existencia baja y el rojo, agotamiento. Ignorar una alerta quita el color del nombre hasta que cambie el nivel de existencia.
- En **Caja**, consulta el saldo y registra entradas y salidas externas con concepto, descripción e importe. La app registra las ventas como entradas y las anulaciones como salidas, incluidas las de versiones anteriores. **Corte de caja** guarda la fecha, el efectivo esperado, el contado y la diferencia, y conserva el saldo.
- En **Caja → Historial de cortes → Excel del corte**, descarga o comparte el archivo de cualquier período. Cada corte tiene su propio archivo con las fechas de inicio y fin y el número de corte, por ejemplo `Corte_2026-11-26_a_2026-11-30_3.xlsx`. La app conserva el historial y las copias archivadas en sus datos locales.
- En **Respaldo → Exportar inventario y caja**, guarda o comparte un archivo `.pdvpack` que contiene el catálogo, las fotos, los movimientos, las ventas, los tickets y el historial de caja. En otro dispositivo con esta versión o una compatible, abre **Respaldo → Importar respaldo**, elige el archivo y confirma el reemplazo de los datos de ese dispositivo. La app valida el archivo y aplica los cambios en una transacción.
- En **Movimientos**, usa **Deshacer venta** para revisar las cantidades que se devolverán al inventario antes de confirmar. Para las ventas antiguas, selecciona los productos correspondientes cuando la venta solo guardó sus nombres. La anulación se registra una sola vez y conserva la venta original.
- **Movimientos → Exportar Excel** genera un `.xlsx` con ambas fechas incluidas. Las hojas **Movimientos** y **Ventas** incluyen las anulaciones con el importe y la ganancia de la venta revertidos. Las ventas sin costo registrado tienen la ganancia en blanco.
- En ambos reportes puedes elegir **Guardar en este dispositivo (Descargas)** o **Compartir**. Android 10 y posteriores guardan directamente en Descargas. En versiones anteriores se abre el selector de archivos. **Compartir** abre las aplicaciones compatibles instaladas, como WhatsApp o correo.
- Para escanear, concede el permiso de cámara. Si no se lee el código en ocho segundos, el escáner sugiere revisar su orientación y ofrece reintentar. También puedes escribir un código o buscarlo con un lector que funcione como teclado.

## Compilar e instalar

Se requiere Android 6.0 o posterior. Para compilar en Linux necesitas JDK 17 o posterior, `zip`, Android SDK Platform 35, Build Tools 35.0.0 y [ZXing Core 3.5.3](https://repo.maven.apache.org/maven2/com/google/zxing/core/3.5.3/).

Con Android SDK Command-line Tools instalado y las licencias aceptadas, ejecuta desde la raíz del repositorio:

```sh
sdkmanager 'platforms;android-35' 'build-tools;35.0.0' 'platform-tools'
curl -fL https://repo.maven.apache.org/maven2/com/google/zxing/core/3.5.3/core-3.5.3.jar \
  -o /tmp/zxing-core-3.5.3.jar
ZXING_JAR=/tmp/zxing-core-3.5.3.jar scripts/build-android.sh
adb install -r build/punto-de-venta.apk
```

Define `ANDROID_HOME` con la ruta del SDK. En el entorno en la nube, el script usa `/workspace/android-sdk` y el JAR de `/workspace/android-deps` como rutas predeterminadas. Para usar el JDK preparado en esta instancia de la nube:

```sh
PATH="/workspace/android-jdk/usr/lib/jvm/java-21-openjdk-amd64/bin:$PATH" scripts/build-android.sh
```

También puedes abrir el APK en Android y permitir la instalación desde la aplicación que lo abre, si el teléfono lo solicita.

El APK lleva una firma de desarrollo. Conserva `build/debug.keystore` para instalar futuras compilaciones sobre la misma aplicación. Puedes actualizar sobre las versiones anteriores para conservar el inventario y las ventas. Desinstalar la app borra sus datos locales. La aplicación registra ventas manualmente.
