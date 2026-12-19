# Pulso

**Una app para correr que te habla cuando te sales de tu zona.**

Pulso nació de una necesidad sencilla: salir a entrenar con la banda de pecho puesta, escuchando música y con el celular guardado, sin tener que mirar la pantalla para saber si vas muy rápido, muy lento o si se te pasó la frecuencia cardíaca. Si te sales de lo que planeaste, la app te lo dice por voz y con una vibración; cuando vuelves al rango, deja de molestar.

Está pensada para Android y para usarse con una banda Coospo H808S, aunque usa el estándar Bluetooth de frecuencia cardíaca.

## Qué hace

- **Avisos en vivo:** te avisa cuando tu frecuencia cardíaca o tu ritmo se salen del rango que elegiste.
- **Objetivos opcionales:** puedes ponerte distancia, ritmo, frecuencia cardíaca, o ninguno. Si combinas varios, te avisa por cada uno.
- **Entrenamientos por intervalos:** armas tus propias rutinas con calentamiento, series, descansos y enfriamiento. Cada tramo puede medirse por tiempo o distancia, y tener objetivo de ritmo, frecuencia cardíaca o esfuerzo percibido (RPE). Sirve para VO2, escaleras, rectas, tramos dentro del fondo, etc.
- **Mientras corres:** en pantalla solo lo importante: pulso, zona, ritmo, distancia y tiempo. Sin mapas que te distraigan.
- **Con el celular bloqueado:** la sesión y los avisos siguen funcionando aunque apagues la pantalla y estés escuchando YouTube Music.
- **Tus datos, en tu celular:** el historial y los recorridos se guardan localmente. Puedes exportar tu entrenamiento en formato TCX y, si conectas tu cuenta, subirlo a Strava.
- **Después:** miras el resumen, tus parciales por kilómetro y tus resultados; el mapa lo ves en Strava.

## Cómo funcionan los avisos

- **Frecuencia cardíaca y ritmo:** no avisa por un pico aislado. Primero confirma que te mantuviste fuera del rango unos segundos (3 s en FC, 10 s en ritmo); si vuelves al rango, espera a que te alejes un poco más para volver a avisar. Mientras sigas fuera, puede repetir el aviso cada 30, 60 o 120 segundos, o nunca (por defecto, cada 60 s). No alerta en pausa ni si la banda o el GPS no tienen datos frescos.
- **Distancia objetivo:** anuncia una sola vez cuando la cumples; la corrida sigue hasta que la termines vos.
- **Parciales:** si tenés activados los avisos cada kilómetro, anuncia el parcial (tiempo, ritmo y FC si está disponible) y lo guarda en el resumen, también durante descansos de intervalos.
- **Intervalos:** anuncia cada paso al empezar (calentamiento, «Serie 2 de 4», descanso, etc.), avanza solo al cumplirse el tiempo o la distancia, y al terminar una repetición de trabajo cuenta su ritmo medio, FC final y el resultado del control de FC si lo configuraste. RPE es solo informativo: se muestra y se anuncia al empezar la rep, pero no dispara alertas. «Saltar» pasa al paso siguiente; «Saltar descanso» aparece en la notificación durante un descanso. Al cumplir o saltar el último paso, la sesión se guarda sola y anuncia «Entrenamiento completado». Si finalizás antes, siempre pide confirmación.

## Estado

Pulso está **en desarrollo**. La base de la app ya está armada y compila, y los flujos principales se probaron de punta a punta en una tableta Xiaomi con Android 14 (interfaz, plantillas, sesiones, resumen, historial, exportación TCX, notificaciones y deep links). Falta la prueba de calle en el Moto con la banda, GPS real, pantalla bloqueada, YouTube Music y la conexión/subida real a Strava con credenciales propias. No hay versión publicada en Play Store ni APK de descarga por ahora.

## Requisitos

- **Teléfono Android 8 o superior** (API 26).
- **Banda de frecuencia cardíaca Bluetooth estándar**, como la Coospo H808S. La app también se puede usar sin banda (registra GPS y tiempo), pero sin FC ni avisos de frecuencia cardíaca.
- **Cuenta de Strava y una app de API propia** (gratuita) si querés subir directo a Strava. Es opcional: exportar el TCX siempre está disponible. No hace falta internet durante el entrenamiento.
- **Para compilar:** una computadora con JDK 17 o superior y el SDK de Android con la plataforma 35 (`compileSdk 35`).

## Compilar e instalar

```bash
export JAVA_HOME=/ruta/a/tu/jdk-17
export ANDROID_HOME=/ruta/a/Android/Sdk
./gradlew assembleDebug
```

El APK queda en `app/build/outputs/apk/debug/app-debug.apk`. No hay app publicada en Play Store.

Para instalarlo por adb:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

En algunos celulares Xiaomi/MIUI la instalación por streaming falla; en ese caso se puede copiar el APK y instalar desde el dispositivo:

```bash
adb push app/build/outputs/apk/debug/app-debug.apk /data/local/tmp/pulso.apk
adb shell pm install -r -t /data/local/tmp/pulso.apk
```

También podés copiar el APK al celular y abrirlo para instalarlo.

## Primer uso

1. **Permisos (onboarding):** la primera vez la app explica y pide permisos de **dispositivos cercanos** (Bluetooth), **ubicación precisa** (para grabar la ruta; la aproximada no alcanza) y **notificaciones**. También ofrece la **exención de optimización de batería**, recomendada para que el sistema no interrumpa el entrenamiento con la pantalla bloqueada. Podés omitir lo que quieras y completarlo después desde Inicio o Ajustes; «Empezar» lleva a Inicio igual.
2. **Conectar la banda:** desde Inicio tocá la tarjeta de la banda (o «Conectar banda» en el onboarding) para ir a **Banda**, buscá y tocá tu H808S. La banda acepta una sola conexión: cerrá Strava, Wahoo, Coospo o cualquier otra app que pueda estar usándola. La app recuerda el dispositivo y muestra la FC en vivo al conectar.
3. **Zonas de FC:** en **Ajustes → Zonas de FC** revisá o editá Z1–Z5 (por defecto 90–139, 140–152, 153–165, 166–178, 179–220). Deben ser ascendentes y sin huecos ni superposiciones; los cambios no reescriben sesiones pasadas. En Alertas podés prender/apagar voz y vibración, elegir la repetición de avisos, activar los parciales por km y probar la voz con «Probar voz».
4. **Plantillas:** en **Intervalos** están las plantillas de ejemplo «VO2 4×3 min» y «Escaleras 8×», que podés editar, duplicar, borrar o usar de base. «Nueva plantilla» abre el editor: bloques de calentamiento, trabajo, descanso o enfriamiento; medida por tiempo o distancia; repeticiones; descanso entre repeticiones (no se ejecuta después de la última); objetivo de ritmo, FC, RPE o ninguno; y control opcional de FC al final de cada repetición de trabajo.
5. **Correr libre:** Inicio → «Correr libre». Activá solo los objetivos que quieras (distancia en km, rango de ritmo en min/km o rango de FC; podés usar un atajo de zona) o ninguno. «Iniciar» arranca la sesión aunque el GPS todavía esté buscando señal; la pantalla muestra FC/zona, ritmo, distancia, tiempo y el estado de tus objetivos. Podés pausar/reanudar (en pausa se congela el tiempo y se detienen los avisos), y «Finalizar» siempre pide confirmación.
6. **Intervalos:** en Intervalos tocá «Iniciar» en una plantilla. La pantalla muestra el paso actual, el tiempo/distancia restante, el objetivo y el paso siguiente. Podés pausar/reanudar, «Saltar» el paso actual y «Finalizar» (con confirmación). Al terminar el último paso la sesión se guarda, se genera el TCX y avisa «Entrenamiento guardado»; tocar esa notificación abre el resumen.
7. **Resumen e historial:** al terminar ves totales, resultados de objetivos o de pasos, parciales por km, la tarjeta de Strava y «Exportar/compartir TCX». «Listo» vuelve a Inicio. En Historial están todas las sesiones; podés abrir el detalle, exportar o subir a Strava, y borrar una sesión con confirmación (también borra su TCX).

## Strava (opcional)

1. Entrá a `strava.com/settings/api` y creá una app de API propia con dominio de callback **`localhost`**.
2. Copiá tu **Client ID** y **Client Secret** y pegalos en **Ajustes → Strava**; tocá «Guardar Strava».
3. Tocá **«Conectar Strava»**: se abre el navegador (Custom Tab) con la autorización de Strava (`activity:write`). Al autorizar, Strava vuelve a `localhost` y la app guarda los tokens en el almacenamiento privado del dispositivo.
4. Al terminar un entrenamiento, en el **Resumen** (o en el detalle del historial) tocá **«Subir a Strava»**. La subida no es automática: la decidís vos. El estado se muestra en la tarjeta de Strava y, si se subió, aparece «Ver en Strava».
5. **Alternativa siempre disponible:** «Exportar/compartir TCX» genera el archivo y abre el menú de compartir de Android para guardarlo o enviarlo; después lo podés subir a mano desde la web de Strava. Sirve como respaldo si OAuth o la API fallan.

No hay credenciales reales en el repositorio ni en la app; cada usuario carga las suyas.

## Datos y archivos

- Todo es local: las plantillas, sesiones, pasos, puntos de ruta, parciales y estado de subida se guardan en **Room**; los ajustes y tokens de Strava en **DataStore**, dentro del almacenamiento privado de la app.
- El **TCX** de cada sesión se escribe en `files/exports/<sesión>.tcx` dentro del almacenamiento privado de la app. Se puede compartir con el botón «Exportar/compartir TCX» (vía FileProvider) y se regenera si el archivo falta. Al borrar una sesión se borra su TCX.
- No hay cuentas, backend ni nube propia; no hay exportación/importación de respaldo más allá del TCX por sesión.
- No hay **mapas en vivo** (el mapa del recorrido se ve en Strava), **auto-pausa**, control de **YouTube Music**, soporte **iOS**, **ANT+**, cadencia/FIT ni planes de entrenamiento o calendario. La interfaz y los avisos son solo en español.

## Pantalla bloqueada, YouTube Music y batería

La sesión la maneja un **servicio en primer plano** (tipos ubicación y dispositivo conectado) con un wakelock parcial y una notificación silenciosa de importancia baja, para que siga grabando y avisando aunque apagues la pantalla o cierres la app. La notificación muestra estado y acciones: **Pausar/Reanudar**, **Saltar descanso** (solo durante un descanso) y **Finalizar**. «Finalizar» desde la notificación no cierra la sesión: abre la app en el diálogo de confirmación (si el equipo está bloqueado, el sistema pide desbloquear). Los avisos usan la voz del sistema (TTS en español) y vibración por separado.

- **YouTube Music (riesgo R1):** la app pide foco de audio solo mientras habla y lo suelta al terminar, con atributos pensados para asistencia/voz, para que la música baje de volumen y vuelva en vez de pausarse. Eso depende del reproductor y del equipo y **todavía no está verificado en el Moto**. Si YouTube Music se pausa en lugar de bajar, hay que probar variantes de atributos/foco en `AndroidSpeaker` o documentar la limitación; la vibración funciona igual sin depender del audio. No prometemos ducking hasta probarlo.
- **Batería:** se recomienda conceder la exención de optimización de batería. En algunos fabricantes (por ejemplo MIUI/Xiaomi) el atajo abre los ajustes de segundo plano propios del sistema; conviene revisar ahí que Pulso quede sin restricciones. La exención no es obligatoria para iniciar.
- **Restauración:** la sesión activa se persiste en Room con `START_STICKY` para intentar recuperarla si el sistema mata el proceso. Un **force-stop** (del sistema o del usuario) impide que el servicio se reinicie hasta que se vuelva a abrir la app; es una limitación de Android, no de la sesión guardada.

## Pruebas

```bash
./gradlew testDebugUnitTest
./gradlew connectedDebugAndroidTest
./gradlew assembleDebug
```

- **JVM:** `./gradlew testDebugUnitTest` corre **263 tests** (todos en verde): parser BLE, motor de sesión y alertas, filtros GPS/ritmo/track, TCX, Strava OAuth/upload/polling/errores con MockWebServer, capa de datos Room/DataStore con Robolectric, uploader/connection manager, validadores y helpers de UI.
- **Instrumentados:** el repo no tiene tests instrumentados propios en este momento (`connectedDebugAndroidTest` no tiene fuentes de test, NO-SOURCE). La verificación de UI se hizo manualmente por adb en una tableta Xiaomi con Android 14.
- **Verificado en la tableta (Xiaomi, Android 14):** onboarding y permisos, plantillas semilla, Ajustes (zonas inválidas rechazadas y zonas válidas persistentes tras force-stop, «Probar voz» sin crash, credenciales dummy de Strava guardadas, «Conectar Strava» abre el navegador con la URL de autorización correcta, estado de batería/permisos), crear/editar plantilla, inicio de intervalos con tarjeta de paso, pausa/reanudación, «Saltar», avance automático y auto-finalización, corrida libre con objetivos, pausa con tiempo congelado, diálogo de finalizar (cancelar/confirmar), resumen, exportación TCX (selector de compartir, regeneración si falta el archivo y XML válido), historial/detalle/borrado de sesión y su TCX, notificación final abriendo el resumen en frío y en caliente, deep link por `session_id` en frío y en caliente, «Finalizar» de la notificación abriendo el diálogo de confirmación, rotación sin navegación duplicada y persistencia de historial/plantillas/ajustes. En la tableta no hubo fix de GPS ni banda, así que el TCX quedó con `<Track>` vacío (estructura `Activity/Lap/Track` válida).
- **Verificado en el Moto (Motorola Edge 60 Fusion, Android 17, 2026-12-19):** banda Coospo H808S real emparejada («808S 0023711») con FC en vivo; GPS real con fix y una corrida de 5:37 (con pausa) que grabó 297 puntos y 82,5 m con FC 61/74; la sesión siguió con pantalla apagada y el teléfono desconectado del cable, con avisos de FC cada 60 s; con YouTube Music sonando, el sistema atenuó la música al 20 % y la devolvió al 100 % tras cada aviso (también con pantalla apagada); resumen y TCX real válidos con track, FC y tiempos. Caminando solo 30 m de ida y vuelta el ritmo quedó `--:--` porque la ventana de 15 s no llegó a 20 m (filtro anti-ruido esperado).
- **No verificado todavía (pendiente en el Moto):** OAuth real y subida a Strava con credenciales propias, corrida/trote al aire libre de varios minutos para ver ritmo, splits y alertas de ritmo, corte/reconexión de la banda, sesión larga de 15+ min con pantalla bloqueada, restauración tras muerte de proceso en un equipo real y comportamiento de YouTube Music con avisos repetidos durante más tiempo. Ver la lista de abajo.

## Limitaciones conocidas actuales

- La conexión real a Strava (completar OAuth en el navegador, refrescar tokens, subir y ver la actividad) y los estados con tokens reales están pendientes de probar con credenciales propias. El flujo de desconectar está cubierto por tests JVM; en la UI el botón «Desconectar» solo se habilita con Strava conectado. Exportar/subir el TCX manualmente a la web de Strava siempre es el respaldo.
- En el Moto ya se probaron la banda H808S, el GPS, los avisos con pantalla apagada y la atenuación de YouTube Music (dos avisos atenuaron del 100 % al 20 % y volvieron). Quedan pendientes la prueba de calle larga (15+ min), el corte/reconexión de la banda, la restauración tras muerte de proceso y la subida real a Strava con credenciales propias.
- Si el sistema hace force-stop de la app (o el usuario la fuerza), el servicio no se reinicia solo hasta volver a abrirla. La restauración con `START_STICKY` está cubierta por tests/código, pero no se ejercitó una muerte de proceso real en la tableta (el servicio en primer plano sobrevive a `am kill`).
- En la tableta Xiaomi, el atajo de exención de batería abrió el panel de segundo plano de MIUI en lugar del diálogo estándar de Android; el estado puede variar según el fabricante.
- Sin mapas en vivo, sin auto-pausa, sin control de YouTube Music, sin iOS/ANT+, sin cadencia y sin exportación FIT.
- Solo español; no hay tests instrumentados en el repo.

---

## Lista de verificación para la prueba de calle en el Moto

Esta lista sirve para completar las pruebas de calle en el Moto Edge 60 Fusion con la banda H808S, GPS en calle y YouTube Music. Al 2026-12-19 ya se verificaron en el Moto el emparejamiento de la banda, la FC en vivo, el GPS con fix, la pantalla apagada con avisos, la atenuación de YouTube Music, la pausa/reanudación, el resumen y el TCX real; faltan la corrida larga, los intervalos reales en calle, el corte/reconexión de banda, la restauración tras muerte de proceso y Strava real. Anotá resultado y observaciones de cada punto.

### Antes de salir

- [ ] Instalar el APK en el Moto (por adb o copiándolo al celular).
- [ ] Cerrar Strava, Wahoo, Coospo y cualquier otra app que use la banda (la H808S acepta una sola conexión).
- [ ] Primer arranque: conceder **dispositivos cercanos**, **ubicación precisa** y **notificaciones**; conceder la **exención de optimización de batería** (en MIUI revisar que quede sin restricciones / permitir segundo plano).
- [ ] Ir a **Banda**, encender la H808S, buscar, conectar y confirmar que aparece **FC en vivo** y que la banda queda guardada. Probar «Probar voz» en Ajustes y confirmar que se entiende.
- [ ] En **Ajustes → Zonas de FC**, configurar tus zonas reales (por ejemplo Z2 140–152) y guardar.
- [ ] En **Ajustes → Strava**, cargar Client ID y Client Secret de tu app de API (callback `localhost`), «Guardar Strava», «Conectar Strava», autorizar en el navegador y confirmar «Conectado».
- [ ] Tener al menos una plantilla para probar (por ejemplo «VO2 4×3 min» o «Escaleras 8×») y preparar un objetivo de FC/ritmo para la corrida libre.

### Pruebas en calle

- [ ] **(a) Corrida libre 15+ minutos con YouTube Music y pantalla bloqueada.** Poné música, bloqueá la pantalla y guardá el celular. Con objetivos de FC (140–152) y ritmo (por ejemplo 5:50–6:05): verificar avisos de voz y vibración al salir por arriba y por abajo (y que no repitan sin parar), que los avisos se entiendan sobre la música, que la música **baje de volumen y vuelva** (si YouTube Music se pausa en vez de atenuarse, probar la mitigación R1 en `AndroidSpeaker` y anotar el resultado), que el track/tiempo sigan continuos, que aparezcan los parciales por km y que el objetivo de distancia (si lo ponés) avise una sola vez. Al finalizar, revisar el resumen.
- [ ] **(b) Intervalos.** Probar un VO2 corto o real (por ejemplo 4×3 min con 2 min de descanso) y las **escaleras** («Escaleras 8×»): verificar avisos de inicio de paso y de serie/descanso, resultados de cada repetición (ritmo/FC final/control de FC), avance automático, auto-finalización al terminar el último paso con «Entrenamiento completado», guardado automático, TCX generado y notificación «Entrenamiento guardado».
- [ ] **(c) Pausar y reanudar.** Pausar ~30 s: el tiempo y la distancia no deben avanzar y no debe haber avisos; al reanudar debe seguir sin saltos raros de distancia y el resumen debe mostrar el tiempo en pausa.
- [ ] **(d) Cortar y reconectar la banda.** Durante una corrida, apagar/alejar la banda o desconectarla: debe avisar una vez que se perdió, mostrar `--` sin alertas falsas de FC y reconectar solo al volver, avisando una vez; la sesión debe seguir grabando GPS/tiempo.
- [ ] **(e) Subida real a Strava.** Al terminar, tocar «Subir a Strava»; verificar que se complete y que «Ver en Strava» abra la actividad con **distancia, ritmo, FC y mapa**.
- [ ] **(f) Respaldo manual.** Exportar/compartir el TCX desde el resumen o el historial y subirlo manualmente desde la web de Strava; confirmar que la actividad queda igual.
- [ ] **(g) Notificaciones con pantalla bloqueada.** Durante un descanso de intervalos, probar «Saltar descanso» desde la notificación con la pantalla bloqueada; probar que «Finalizar» desde la notificación abre el diálogo de confirmación (no finaliza directo); después de terminar, tocar «Entrenamiento guardado» y confirmar que abre el resumen.
- [ ] Registrar resultados: qué funcionó, qué falló, versión de Android/YouTube Music, modelo de auriculares/altavoz, duración de batería y cualquier aviso que se haya escuchado raro.

---

Hecho para entrenar sin estar pendiente del reloj.

## Para desarrolladores

- Android nativo con Kotlin y Jetpack Compose (Material 3), un solo módulo `app`, `minSdk 26`, `compileSdk`/`targetSdk 35`; servicio en primer plano `WorkoutService` dueño de la sesión, Room + DataStore, FusedLocationProviderClient, OkHttp + kotlinx.serialization, BLE nativo, TTS del sistema e inyección manual con `AppContainer`.
- Compilar: `./gradlew assembleDebug` (JDK 17+, Android SDK con plataforma 35; APK en `app/build/outputs/apk/debug/app-debug.apk`).
- Tests JVM: `./gradlew testDebugUnitTest` (263 tests). Tests instrumentados: `./gradlew connectedDebugAndroidTest` (sin fuentes instrumentadas propias actualmente).
- El diseño y los planes de trabajo están en `docs/superpowers/`. El estado actual, lo verificado y cómo retomar el proyecto están en `docs/ESTADO.md`.
