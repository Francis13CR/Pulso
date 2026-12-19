# Estado del proyecto y cómo retomar

Actualizado: 2026-12-19

## Dónde está todo

- Repositorio público: https://github.com/Francis13CR/Pulso (rama `main`).
- App Android nativa: Kotlin + Jetpack Compose (Material 3), un módulo `app`, `minSdk 26`, `targetSdk 35`.
- Diseño y plan de trabajo: `docs/superpowers/specs/` y `docs/superpowers/plans/`.
- Guía de uso, instalación, Strava y lista de verificación para el Moto: `README.md`.

## Qué está terminado

- Conexión a la banda Coospo H808S por Bluetooth estándar de frecuencia cardíaca (`0x180D` / `0x2A37`) con reconexión mientras la sesión está activa.
- Grabación de ruta por GPS en segundo plano: ritmo suavizado, distancia y tiempo activo; pausa/reanudación sin sumar tiempo ni distancia; sin mapa en vivo.
- Corrida libre con objetivos opcionales e independientes: distancia, rango de ritmo y rango de frecuencia cardíaca; zonas de FC configurables.
- Intervalos a medida: bloques con repeticiones, trabajo y descanso entre reps (no después de la última), medidos por tiempo o distancia; objetivos de ritmo, FC o RPE; control opcional de FC al final de cada rep; avance automático, saltar y auto-finalización al terminar el último paso.
- Alertas por voz (TTS en español) y vibración con confirmación, histéresis, anti-repetición (60 s configurable), splits por km y objetivo de distancia. La voz pide foco de audio con atenuación mientras habla.
- Servicio en primer plano dueño de la sesión: notificación persistente con Pausar/Reanudar/Saltar descanso/Finalizar; «Finalizar» desde la notificación abre la confirmación en la app; guardado por checkpoint y restauración tras muerte de proceso; manejo de inicio encolado durante la finalización.
- Datos 100 % locales (Room + DataStore): plantillas, sesiones, pasos, puntos de ruta y estado de subida; historial y detalle; exportación/comprensión de TCX mediante FileProvider.
- Strava: OAuth 2.0 con servidor local de callback (`127.0.0.1`), estado aleatorio, canje/renovación de tokens, subida de TCX con reclamo atómico en base de datos, polling, reintento y recuperación de subidas atascadas.
- Pantallas: onboarding/permisos, Inicio, Banda, Ajustes, Correr libre, plantillas y editor, carrera activa, resumen, historial y detalle.

## Verificación automatizada

- `./gradlew testDebugUnitTest`: **263 tests JVM en verde** (0 fallos, 0 errores, 0 omitidos). Incluye motor de sesión, alertas, GPS/ritmo, parser BLE, TCX, Strava (MockWebServer + loopback real), Room/DataStore con Robolectric, uploader, conexión Strava, notificaciones y pruebas Robolectric del servicio (incluido el arranque encolado durante la finalización).
- `./gradlew assembleDebug`: compila correctamente. APK: `app/build/outputs/apk/debug/app-debug.apk`.
- `connectedDebugAndroidTest`: sin fuentes instrumentadas propias (NO-SOURCE); la capa de datos se verifica con Robolectric en JVM.

## Verificado en la tableta (Xiaomi, Android 14, 2026-12-19, build de `main`)

- Onboarding con diálogos reales del sistema; ubicación precisa y notificaciones concedidas; exención de batería de MIUI en «Sin restricciones» (Ajustes la muestra «Eximida»).
- Ajustes: un solapamiento de zonas se rechaza con mensaje; Z2 140–152 se guarda y persiste tras `force-stop` y reapertura. «Probar voz» no provoca caídas. Strava: Client ID/Secret de prueba persisten; «Conectar Strava» abre Chrome Custom Tabs en `strava.com` y, al volver, la app muestra «Esperando autorización en el navegador…».
- Plantillas semilla «VO2 4×3 min» y «Escaleras 8×»; creación de una plantilla corta «Prueba» (0:10) desde el editor; inicio, auto-finalización a los 10 s y resumen con pasos completados.
- Corrida libre: pantalla activa con FC `--`, ritmo `--:--`, distancia y tiempo; pausa congela el tiempo y muestra «PAUSADO»; reanudar continúa; finalizar pide confirmación, cancelar mantiene la sesión y confirmar lleva al resumen con tiempo activo y tiempo en pausa correctos.
- Notificaciones: tocar la notificación de entrenamiento en curso abre la pantalla activa (no un resumen vacío); tocar «Entrenamiento guardado» abre el resumen de la sesión finalizada.
- Exportar/compartir TCX abre el selector del sistema; el archivo se extrajo con `run-as` y se validó como XML correcto (`Activity/Lap/Track`). Sin fix de GPS en la tableta quedó sin puntos de ruta y con `TotalTimeSeconds=0`.
- Historial y detalle: borrar una sesión la quita de la lista y elimina su archivo TCX de `files/exports`; la sesión restante y los ajustes persisten tras `force-stop` y reapertura.
- Logcat sin `FATAL EXCEPTION` ni ANR.

## Pendiente de prueba real (requiere el Moto, la banda y credenciales)

Seguir la lista de verificación del `README.md`: conectar la H808S real y ver FC en vivo/reconexión; GPS en calle; pantalla bloqueada y YouTube Music (incluido el riesgo de que la música se pause en vez de atenuarse); avisos de FC/ritmo, intervalos reales, pausa/reanudación y pérdida de banda; OAuth real y subida a Strava con credenciales propias verificando distancia, ritmo, FC y mapa; exportar TCX y subirlo a mano desde la web de Strava como respaldo; restaurar tras muerte de proceso en un equipo real.

## Seguimiento conocido (no bloqueante)

- Mínimo de distancia en corrida libre: la UI acepta valores menores a 0.1 km aunque el diseño pedía 0.1 km como mínimo.
- Un fix de GPS con marca de tiempo más vieja que la evaluación actual podría afectar la monotonía del track o la base de tiempo restaurada.
- Un paso de intervalo interrumpido al finalizar a mano se muestra como «Completado» en vez de «Interrumpido».
- El aviso «Sin banda» podría explicar también que no habrá FC ni alertas de FC.
- El cambio de unidad m↔km en el editor no convierte el valor ya escrito.
- La ventana de «subida atascada» de Strava (3 min) usa reloj de pared; en una red muy degradada una subida viva de más de 3 min podría habilitar un reintento (protegido contra duplicados).
- El README original del proyecto conserva la lista completa de la revisión final y sus detalles menores.

## Cómo retomar desde otra máquina

1. Clonar https://github.com/Francis13CR/Pulso (rama `main`).
2. Instalar JDK 17+ y Android SDK con plataforma 35 (o abrir el proyecto en Android Studio).
3. Ejecutar `./gradlew testDebugUnitTest assembleDebug` (en Windows usar `gradlew.bat`).
4. Para instalar en un equipo: conectar por adb y usar `adb install -r app/build/outputs/apk/debug/app-debug.apk` (si MIUI lo bloquea: `adb push ... /data/local/tmp/pulso.apk` y `adb shell pm install -r -t /data/local/tmp/pulso.apk`).
5. Leer `README.md` para el uso, la configuración de Strava y la lista de prueba en el Moto.
