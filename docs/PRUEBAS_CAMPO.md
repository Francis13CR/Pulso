# Pruebas de campo en el Moto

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
