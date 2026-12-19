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

## Estado

Pulso está **en desarrollo**. La base de la app ya está armada y compila; falta terminar la prueba de calle con la banda y la subida real a Strava antes de considerarla lista. No hay versión publicada en Play Store ni APK de descarga por ahora.

## Para desarrolladores

- Android nativo con Kotlin y Jetpack Compose; funciona desde Android 8 (API 26).
- Se compila con Gradle (`./gradlew assembleDebug`) usando el SDK de Android.
- El diseño y el plan de trabajo están en `docs/superpowers/`.

---

Hecho para entrenar sin estar pendiente del reloj.
