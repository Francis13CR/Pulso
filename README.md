# Pulso

[![Licencia: MIT](https://img.shields.io/badge/Licencia-MIT-yellow.svg)](LICENSE)
![Android](https://img.shields.io/badge/Android-8%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)
![Pruebas](https://img.shields.io/badge/pruebas-360%20JVM%20en%20verde-brightgreen)

**Aplicación Android de entrenamiento para correr que te avisa por voz y vibración cuando tu frecuencia cardíaca o tu ritmo se salen de la zona que planificaste.**

## Descripción general

Pulso está pensada para entrenar con una banda de frecuencia cardíaca, música y el celular guardado, sin tener que mirar la pantalla en cada momento. Mientras corrés, la app registra tu ruta por GPS, controla tu pulso y tu ritmo, y te habla cuando conviene bajar o subir el esfuerzo. Si te mantuviste fuera del rango, repite el aviso cada cierto tiempo; cuando volvés a la zona, deja de interrumpir.

Además de la corrida libre con objetivos opcionales, permite armar entrenamientos por intervalos a medida (calentamiento, series, descansos y enfriamiento), medidos por tiempo o distancia, con objetivos de ritmo, frecuencia cardíaca o esfuerzo percibido (RPE). Al terminar, guarda la sesión en el propio dispositivo, muestra un resumen con parciales por kilómetro y genera un archivo TCX que se puede exportar o subir a Strava.

## Características principales

- **Avisos en vivo de frecuencia cardíaca y ritmo:** alertas habladas en español y vibración al salir del rango, con confirmación, histéresis y repetición configurable (30, 60, 120 segundos o nunca).
- **Objetivos opcionales e independientes:** distancia, rango de ritmo y rango de frecuencia cardíaca; podés combinar los que quieras o correr sin ninguno.
- **Entrenamientos por intervalos:** bloques con repeticiones, trabajo y descanso, medidos por tiempo o distancia; objetivos de ritmo, FC o RPE; control opcional de FC al final de cada repetición; atajos para usar tus zonas de FC; avance automático, saltar y, al completar el plan, continuación en modo libre hasta que finalices.
- **Registro GPS en segundo plano:** ritmo suavizado, distancia y tiempo activo; pausa y reanudación sin sumar tiempo ni distancia; sin mapa en vivo (el recorrido se ve luego en Strava).
- **Pensada para pantalla bloqueada:** servicio en primer plano con notificación silenciosa y controles (Pausar/Reanudar, Saltar descanso, Finalizar); pensada para convivir con YouTube Music, atenuando la música solo mientras habla.
- **Información de la banda:** al conectar, muestra la **batería** de la banda y datos estándar de dispositivo (modelo/fabricante y firmware) si la banda expone los servicios Bluetooth correspondientes; en la Coospo H808S se verificó batería y firmware V1.0.4.
- **Cadencia:** pasos por minuto en vivo con el detector de pasos del teléfono (sin accesorios), media por sesión, serie y kilómetro, y aviso opcional si baja de un mínimo.
- **Modo cinta:** corrida libre o intervalos sin GPS, con la distancia calculada por la velocidad de la cinta, que se ajusta durante la sesión y se corrige al finalizar.
- **Cuenta regresiva y pausa automática:** cuenta de 3, 5 o 10 segundos antes de empezar, pitidos al final de cada paso y pausa sola si te quedás quieto más de 20 segundos.
- **Metrónomo opcional:** de 150 a 190 pasos por minuto, encima de tu música y en silencio durante pausas y descansos.
- **Gráficas y análisis de la sesión:** pulso, ritmo y cadencia a lo largo del entrenamiento, tiempo en cada zona, recuperación cardíaca y comparación con la vez anterior que hiciste la misma rutina.
- **Progreso:** kilómetros, tiempo y zonas por semana, y mejores marcas en 1, 5 y 10 km.
- **Respaldo y restauración:** un solo archivo con todos tus entrenamientos, rutinas y ajustes, para guardar donde quieras y recuperar en otro teléfono.
- **Datos 100 % locales:** plantillas, sesiones, recorridos, ajustes y tokens de Strava se guardan en el dispositivo. No hay cuentas, backend ni nube propia.
- **Exportación TCX y Strava:** exportá o compartí el TCX de cada sesión, o conectá tu propia app de API de Strava para que cada entrenamiento se suba solo al terminar (se puede desactivar). Las sesiones ya subidas tienen **«Volver a subir»** para reenviarlas (por ejemplo, tras corregir el TCX o si borraste la actividad anterior en Strava).
- **Análisis inteligente con IA (OpenCode Go):** opcional; elegís el modelo de OpenCode Go y la app envía solo el resumen estructurado de la sesión (sin ruta ni ubicación) para obtener un análisis en español con puntos fuertes, oportunidades y sugerencias. Incluye un perfil opcional (edad, peso, altura y género) como contexto.
- **Resumen e historial:** totales, calorías estimadas, resultados de objetivos y pasos, parciales por km, estado de subida y borrado de sesiones con su archivo TCX.
- **Exportación JSON:** elegí una o varias sesiones del historial y guardalas o compartilas en un solo JSON con el plan, el resumen, los parciales y todos los puntos del recorrido (incluye ubicación).

## Estado del proyecto

Pulso está en **desarrollo activo** y ya es funcional para uso personal. La base está completa, compila y las **360 pruebas JVM pasan**. Se verificaron manualmente flujos de punta a punta en una tableta Android 14 y en un Motorola Edge 60 Fusion con Android 17, incluida una banda Coospo H808S real, GPS real, pausa/reanudación, avisos con la pantalla apagada, atenuación de YouTube Music, resumen y TCX con track y FC.

Próximos pasos del proyecto: validar la subida real a Strava con cuentas propias, sumar más corridas al aire libre, probar la reconexión de la banda y la restauración tras muerte de proceso, y pulir la experiencia con sesiones largas y otros modelos de teléfono.

## Requisitos

**Para usar la app**

- Android 8 o superior (API 26).
- Una banda de frecuencia cardíaca Bluetooth estándar (servicio `0x180D`); se probó con la **Coospo H808S**. La app también funciona sin banda, aunque sin FC ni avisos de frecuencia cardíaca.
- Opcional: cuenta de Strava y una app de API propia (gratuita) para subir directamente desde Pulso. Exportar el TCX siempre está disponible como alternativa.
- Opcional: YouTube Music u otro reproductor para escuchar música durante el entrenamiento.

**Para compilar**

- JDK 17 o superior.
- Android SDK con la plataforma 35 (`compileSdk 35`).

## Instalación

Hay un **APK de depuración** disponible en la sección de releases:

- https://github.com/Francis13CR/Pulso/releases/tag/v0.2.0-pruebas

Desde la 0.2.0 el APK usa otra firma: Android no la instala encima de la 0.1.3 o anteriores. Hay que desinstalar primero la versión vieja, y eso **borra sus entrenamientos**; antes exportá el TCX de los que quieras conservar.

Para instalarlo por adb:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

En dispositivos Xiaomi/MIUI la instalación por streaming puede fallar; en ese caso:

```bash
adb push app/build/outputs/apk/debug/app-debug.apk /data/local/tmp/pulso.apk
adb shell pm install -r -t /data/local/tmp/pulso.apk
```

También podés compilarlo vos mismo:

```bash
export JAVA_HOME=/ruta/a/tu/jdk-17
export ANDROID_HOME=/ruta/a/Android/Sdk
./gradlew assembleDebug
```

El APK queda en `app/build/outputs/apk/debug/app-debug.apk`. No hay versión publicada en Play Store.

## Primeros pasos

1. **Permisos:** en el primer arranque la app explica y solicita **dispositivos cercanos** (Bluetooth), **ubicación precisa** (para el GPS; la ubicación aproximada no alcanza) y **notificaciones**. Al iniciar la primera corrida pide además **actividad física**, que es opcional y solo se usa para la cadencia. También ofrece la **exención de optimización de batería**, recomendada para que el sistema no interrumpa la sesión con la pantalla bloqueada. Todo se puede completar más tarde desde Inicio o Ajustes.
2. **Conectar la banda:** entrá a **Banda** desde Inicio o desde el onboarding, tocá «Buscar banda» y seleccioná tu banda. La H808S admite una sola conexión: cerrá Strava, Wahoo, Coospo u otras apps que puedan estar usándola. La app recuerda el dispositivo y muestra la FC en vivo.
3. **Configurar zonas de FC:** en **Ajustes → Zonas de FC** editá Z1–Z5 (por defecto 90–139, 140–152, 153–165, 166–178 y 179–220 bpm). Deben ser rangos ascendentes, sin huecos ni solapamientos. En **Alertas** podés activar o desactivar voz y vibración, elegir la repetición de avisos, activar los parciales por km y probar la voz con «Probar voz».

## Uso

### Correr libre

Desde Inicio, tocá **Correr libre**. Podés activar de forma independiente un objetivo de distancia (en km), un rango de ritmo (en min/km) o un rango de frecuencia cardíaca (en bpm); también podés usar un atajo para cargar una zona de FC. Si no activás ninguno, la app solo registra. «Iniciar» comienza la sesión aunque el GPS todavía esté buscando señal.

### Correr en cinta

Activá **Correr en cinta** en **Correr libre** o arriba de la lista de **Intervalos** y escribí la velocidad inicial. La app no usa el GPS: suma distancia según la velocidad indicada, así que cada vez que cambiés la de la cinta tocá los botones de ±0,1 o ±0,5 km/h. En los intervalos, cada serie con ritmo objetivo propone su velocidad, y la app recuerda la que uses en cada bloque de series y de descansos. Pulso no controla la cinta.

Al finalizar podés escribir la distancia que marcó la cinta: se corrigen el ritmo, las series, los parciales y los puntos guardados. El TCX lleva tiempo, distancia, FC y cadencia, sin recorrido, y la subida a Strava se marca como entrenamiento en máquina (`trainer`).

En la pantalla activa se muestra lo esencial: FC y zona, ritmo, distancia y tiempo activo, además del estado de los objetivos. Podés pausar y reanudar (en pausa se congela el tiempo y se detienen los avisos) y finalizar, que siempre pide confirmación.

### Intervalos

En **Intervalos** están las plantillas de ejemplo «VO2 4×3 min» y «Escaleras 8×», que podés editar, duplicar, borrar o usar como base. Con «Nueva plantilla» se abre el editor:

- Bloques de calentamiento, trabajo, descanso o enfriamiento.
- Medida por tiempo o distancia, con repeticiones.
- Descanso opcional entre repeticiones (no se ejecuta después de la última).
- Objetivo de ritmo, FC, RPE o ninguno; control opcional de FC al final de cada repetición de trabajo.

Durante el entrenamiento se muestra el paso actual, el tiempo o distancia restante, el objetivo y el paso siguiente. Los bloques avanzan solos al cumplirse su medida; «Saltar» pasa al siguiente. Al terminar el último paso la app avisa que completaste el entrenamiento y sigue en modo libre, sumando tiempo y distancia, hasta que toques «Finalizar»; lo extra aparece aparte en el resumen.

### Cuenta regresiva, pausa automática y metrónomo

Se configuran en **Ajustes → Durante el entrenamiento**:

- **Cuenta regresiva para empezar:** 3, 5 o 10 segundos, o ninguna. El GPS y la banda se encienden al comenzar la cuenta. Si la cancelás no queda ninguna sesión.
- **Pitidos al final de cada paso:** tres cortos y uno largo. En los pasos por distancia, el momento de los cortos se calcula con tu ritmo actual.
- **Pausa automática:** se activa tras 20 segundos sin moverte y se reanuda sola cuando volvés a correr o caminar. Esos 20 segundos sí cuentan en el tiempo activo. No actúa en los descansos ni en cinta, y si se pierde la señal de GPS no pausa. Si pausás a mano, solo se reanuda a mano.
- **Metrónomo:** apagado por defecto. Suena en corrida libre y en las series, el calentamiento y el enfriamiento.

### Resumen e historial

Al terminar una sesión se muestra el resumen con totales, resultados de objetivos o de pasos, parciales por km, tarjeta de Strava y las acciones **Exportar/compartir TCX** y **Listo**. En **Historial** están todas las sesiones; podés abrir su detalle, exportar o subir el TCX, y borrar una sesión con confirmación (también elimina su TCX). Con **Seleccionar** (o manteniendo presionada una sesión) podés marcar una o varias y usar **Guardar JSON** o **Compartir JSON**.

Las **calorías** son una estimación: con FC media, peso, edad y género (masculino o femenino) usan la ecuación de Keytel; si falta alguno de esos datos, el peso y la distancia. Sin peso en el perfil no se muestran. Se calculan con el perfil actual, también para sesiones anteriores, y se incluyen en el TCX que se exporta o se sube a Strava.

El resumen incluye también:

- **Gráficas** de pulso, ritmo y cadencia. Tocá o deslizá sobre una para ver los valores de ese momento en las tres.
- **Tiempo en zonas**, calculado con tus zonas actuales.
- **Recuperación cardíaca:** cuánto baja el pulso en el primer minuto de cada descanso después de una serie. Necesita un descanso de al menos un minuto sin pausas.
- **Comparado con antes:** ritmo, pulso y cadencia de cada serie junto a los de una vez anterior con los mismos bloques, aunque la plantilla haya cambiado de nombre o de objetivos.

### Progreso

**Progreso**, en Inicio, muestra las últimas 8 semanas (de lunes a domingo) y tus mejores marcas en 1, 5 y 10 km. Una marca es el tramo más rápido dentro de cualquier entrenamiento y cuenta el tiempo de las pausas. Las corridas en cinta suman kilómetros, pero no marcas.

### Respaldo

En **Ajustes → Respaldo**, **Guardar respaldo** crea un ZIP con todos los entrenamientos, rutinas y ajustes; al elegir dónde guardarlo podés usar Drive. **Restaurar respaldo** agrega lo que falte, sin borrar ni duplicar entrenamientos, y reemplaza los ajustes. El archivo contiene tus rutas, pero no los tokens de Strava ni la API key de IA: en otro teléfono hay que conectarlos de nuevo.

### Cómo funcionan los avisos

- **FC y ritmo:** la app confirma que te mantuviste fuera del rango (3 segundos en FC, 10 segundos en ritmo) antes de avisar; al volver al rango espera un margen de histéresis para volver a avisar. No alerta en pausa ni con datos viejos de banda o GPS.
- **Cadencia:** cuenta los pasos de ambos pies en los últimos 10 segundos. Depende de dónde lleves el teléfono: conviene un cinturón, brazalete o bolsillo ajustado. El mínimo se configura en **Ajustes → Alertas** y avisa en corrida libre y en las series, no en calentamiento, descansos ni enfriamiento.
- **Ritmo:** se calcula sobre una ventana móvil de 15 segundos con la velocidad que mide el propio receptor GPS (o con las posiciones, si no está disponible), para que un reacomodo de la posición no parezca un cambio de ritmo. Solo se muestra si hubo al menos 8 segundos de datos y 20 metros de movimiento en esa ventana. Caminando muy despacio el ritmo queda en `--:--`, para evitar que el ruido del GPS invente un ritmo estando quieto.
- **Distancia:** el objetivo de distancia se anuncia una sola vez al cumplirse; la corrida sigue hasta que la termines.
- **Parciales:** si están activados, se anuncia y guarda el parcial de cada kilómetro (tiempo, ritmo y FC si está disponible).
- **Intervalos:** RPE es solo informativo (no dispara alertas). Al finalizar una repetición de trabajo se anuncia el ritmo medio, la FC final y el resultado del control de FC si lo configuraste.

## Conectar con Strava

La conexión usa tu propia aplicación de API de Strava; no hay credenciales compartidas ni servidor intermediario. Los pasos son:

1. Iniciá sesión en [Strava](https://www.strava.com/) con tu cuenta.
2. Entrá a **https://www.strava.com/settings/api** y creá una aplicación de API. Completá los datos que pida Strava (nombre, categoría, etc.) y configurá el **dominio de callback** como `localhost`.
3. Copiá el **Client ID** y el **Client Secret** que te muestra Strava. Mantené el secreto en privado; no lo compartas ni lo subas al repositorio.
4. En Pulso abrí **Ajustes → Strava**, pegá el Client ID y el Client Secret, y tocá **Guardar Strava**.
5. Tocá **Conectar Strava**. Se abrirá una pestaña de Chrome con la pantalla de autorización de Strava. Iniciá sesión si hace falta y tocá **Autorizar** (permiso `activity:write`). Strava redirige a `http://localhost:<puerto>/callback`, que la app escucha localmente; al completarse, los tokens se guardan en el almacenamiento privado de la app y el estado cambia a **Conectado**.
6. Con Strava conectado, cada entrenamiento se sube solo al terminar. Si no hay internet, espera a que vuelva, aunque reinicies el teléfono. No se suben solos los de menos de 2 minutos o 200 metros. Podés apagarlo en **Ajustes → Strava → Subir automáticamente** y usar **Subir a Strava** en el resumen o en el detalle del historial. Cuando finaliza, aparece **Ver en Strava**, que abre la actividad en el navegador.
7. La subida incluye recorrido, tiempo, distancia, altitud, FC y cadencia en cada punto, y las calorías estimadas. En el TCX la cadencia va por un solo pie (`RunCadence`), como lo define el formato.
8. Si ya estaba subida y querés reenviarla, tocá **Volver a subir**. Si la actividad anterior sigue en Strava, borrala primero: de lo contrario Strava la marcará como duplicada (la app te muestra el mensaje y podés reintentar).

Notas:

- La conexión necesita internet solo para autorizar y subir; el entrenamiento en sí funciona sin conexión.
- Si cerrás la pestaña o no autorizás, la app mostrará un error o esperará hasta agotar el tiempo; podés intentar «Conectar Strava» de nuevo.
- **Desconectar** borra los tokens de Strava del dispositivo; el Client ID y el Client Secret se conservan para volver a conectar.
- **Alternativa siempre disponible:** «Exportar/compartir TCX» guarda el archivo y abre el menú de compartir de Android; luego podés subirlo manualmente desde la web de Strava. Sirve como respaldo si OAuth o la API fallan.
- Pulso no está afiliado a Strava; el uso de su API está sujeto a sus términos.

## Análisis con IA (OpenCode Go, opcional)

El resumen de cada entrenamiento puede analizarse con un modelo de **OpenCode Go**. La función es opcional y solo se ejecuta cuando tocás el botón: no se envía nada de forma automática.

1. Obtené tu **API key personal de OpenCode Go** desde OpenCode Console (https://opencode.ai, sección de API keys; requiere tu cuenta/suscripción Go).
2. En Pulso abrí **Ajustes → Análisis con IA**, pegá la API key y tocá **Actualizar modelos** para cargar la lista de modelos de OpenCode Go (o usá la lista incluida). Elegí el modelo que prefieras; por defecto queda `deepseek-v4.1-flash`.
3. Opcionalmente completá tu **perfil** en la misma sección: edad, peso, altura y género. Se guarda solo en el teléfono y se incluye como contexto si está presente.
4. Tocá **Guardar IA**. La API key, el modelo y el perfil quedan en el almacenamiento privado de la app.
5. En el **Resumen** o en el **detalle de una sesión** aparece **Análisis con IA → Analizar entrenamiento**. La app envía únicamente el resumen estructurado (totales, objetivos, pasos, parciales, FC/ritmo, zonas y el perfil si lo cargaste), **sin coordenadas, ruta ni ubicación**, y muestra el análisis en español.

El análisis puede contener errores y no sustituye consejo profesional. La conexión con OpenCode Go requiere internet solo en el momento de analizar; tu API key no se comparte con nadie más y no se incluye en el repositorio.

## Datos, privacidad y permisos

- Las plantillas, sesiones, pasos, puntos de ruta, parciales y estado de subida se guardan localmente en **Room**; los ajustes, tokens de Strava, API key de OpenCode Go y perfil opcional en **DataStore**, dentro del almacenamiento privado de la app.
- El **TCX** de cada sesión se escribe en `files/exports/<sesión>.tcx` dentro del almacenamiento privado. Se comparte mediante **FileProvider** y se regenera si el archivo falta.
- No hay cuentas propias, backend, nube ni publicidad. Solo se envía información a servidores externos para lo que vos activás: autorización y subida a Strava (automática mientras esté conectado, salvo que la desactives) y análisis con OpenCode Go (resumen de la sesión y perfil opcional, sin ruta ni ubicación).
- La app no es un dispositivo médico ni reemplaza atención profesional; los datos de frecuencia cardíaca y ritmo son informativos.

## Limitaciones y alcance

- **No incluye** mapas en vivo, control de YouTube Music, soporte iOS, ANT+, exportación FIT ni planes de entrenamiento con calendario.
- La interfaz y los avisos de voz están en español.
- Si el sistema o el usuario hacen un **force-stop** de la app, el servicio no se reinicia solo hasta abrirla de nuevo; la restauración con `START_STICKY` está cubierta por pruebas, pero el force-stop es una limitación de Android.
- La atenuación de YouTube Music depende del reproductor y de la versión de Android. Se verificó en un Motorola Edge 60 Fusion con Android 17 (la música bajó al 20 % y volvió al 100 %); conviene repetir la prueba con sesiones largas y otros equipos.

## Desarrollo y pruebas

Tecnologías: **Kotlin**, **Jetpack Compose (Material 3)**, corrutinas, **Room**, **DataStore**, `FusedLocationProviderClient`, Bluetooth LE nativo, `TextToSpeech`, `VibratorManager`, **OkHttp** y **kotlinx.serialization**. Un solo módulo `app`, `minSdk 26`, `compileSdk`/`targetSdk 35`.

```bash
./gradlew testDebugUnitTest      # 360 pruebas JVM
./gradlew connectedDebugAndroidTest
./gradlew assembleDebug
```

Las pruebas JVM cubren parser BLE, motor de sesión y alertas, filtros de GPS y ritmo, TCX, Strava (MockWebServer y loopback real), capa de datos Room/DataStore con Robolectric, uploader, notificaciones y pruebas Robolectric del servicio. No hay pruebas instrumentadas propias (`connectedDebugAndroidTest` no tiene fuentes, NO-SOURCE); la interfaz y los flujos de hardware se verificaron manualmente con adb.

Estructura del proyecto:

- `app/src/main/java/cr/pulso/app/`: código de la aplicación (BLE, GPS, motor de sesión, datos, Strava, IA y pantallas Compose).
- `app/src/test/java/cr/pulso/app/`: pruebas JVM del motor, datos, TCX, Strava, IA y servicios.
- `README.md` y `LICENSE`: documentación y licencia MIT.

## Contribuciones

Las sugerencias, reportes de errores y pull requests son bienvenidos. Si vas a reportar un problema, incluí el modelo de teléfono, versión de Android y pasos para reproducirlo. Al contribuir aceptás que tu aporte se publique bajo la licencia de este proyecto.

## Licencia

Este proyecto está bajo la **licencia MIT**. Consultá el archivo [`LICENSE`](LICENSE) para el texto completo.

---

Pulso es un proyecto independiente y no está afiliado a Strava, Coospo, Google, YouTube Music ni Motorola.
