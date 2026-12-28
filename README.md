# Ruta

App para manejar con el celu en vertical (tipo Android Auto): abre Waze o Google Maps, deja una barra flotante con la música arriba del mapa, muestra las llamadas en grande con Atender / Cortar y tiene favoritos para llamar con un toque. Se puede abrir sola al conectar el Bluetooth del auto.

Desde V3.2: órdenes por voz (micrófono), botón Audio que abre el chat de WhatsApp, «Avisar que llego» eligiendo a quién, «Dónde estacioné» y tema automático según el sol.

V3.3: Waze se acomoda al 75% también cuando Ruta se abre sola en el auto (si el celu está bloqueado, Ruta pide desbloquearlo, abre Waze al lado y espera a que esté listo).

V3.4: vista horizontal al girar el celu.

V3.5: la Accesibilidad «Ruta: Waze al 75%» se prende sola al empezar el viaje y se apaga al terminar, así las apps del banco no la ven. Necesita un permiso que se da una sola vez desde una compu:

    adb shell pm grant ar.mateo.ruta android.permission.WRITE_SECURE_SETTINGS

Sin ese permiso, Ruta funciona como antes.

V3.6: sin compu. Al terminar el viaje la Accesibilidad se apaga sola; al arrancar, Ruta muestra un botón «Prender» que lleva directo al interruptor y vuelve sola a Ruta para dejar Waze al 75%.

Descargar el APK: https://github.com/mateomarkous/ruta/releases/latest/download/Ruta.apk
