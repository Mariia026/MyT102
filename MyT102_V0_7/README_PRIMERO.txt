MyT102 - VERSION 0.7 (PROTOTIPO)

Parte de la versión 0.6 que ya fue probada para buscar y conectar con el IT-T102.

Novedades de esta versión:
- Muestra el nivel de batería en la pantalla principal.
- Lee la batería al conectar mediante el servicio estándar 180F / característica 2A19.
- Consulta nuevamente la batería cada 10 minutos mientras la conexión y el proceso de la app sigan activos.
- Guarda la dirección y el nombre del último dispositivo elegido.
- Añade un botón para reconectar al IT-T102 guardado sin buscarlo entre todos los dispositivos.
- Conserva el registro de servicios y las lecturas de hardware, firmware y software.
- No incluye servicio en primer plano ni notificación permanente de "Corriendo".

IMPORTANTE SOBRE SEGUNDO PLANO:
Esta versión NO garantiza que la conexión siga activa después de cerrar o forzar la detención de la app. Android puede detener el proceso y cerrar BLE si no se usa un servicio en primer plano. No se ha añadido una notificación permanente porque se pidió evitarla. El comportamiento al dejar la app en segundo plano debe probarse en el Samsung S20 FE.

La consulta periódica se realiza cada 10 minutos solo mientras el proceso permanece activo. Esta versión aún no activa notificaciones BLE de batería; por ahora usa lecturas periódicas seguras de la característica estándar 2A19.

No se envían comandos propietarios ni se escriben características del reloj.

Compilar: gradle assembleDebug
APK: app/build/outputs/apk/debug/app-debug.apk


NOVEDAD DE ESTA COPIA: COPIAR DATOS GATT
- Se añadió el botón «Copiar todos los datos GATT».
- Copia el contenido actual del registro, incluidos servicios, UUID, propiedades y resultados/errores de lectura que se hayan registrado.
- El botón se habilita cuando termina el descubrimiento de servicios.
- No se añadieron lecturas ni código para la hora del reloj.
