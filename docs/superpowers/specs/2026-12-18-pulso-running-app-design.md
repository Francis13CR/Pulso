# Pulso — app de entrenamiento con banda de frecuencia cardíaca

Fecha: 2026-12-18
Estado: borrador para aprobación
Nombre de trabajo: **Pulso** (se puede cambiar; no afecta el diseño)

## 1. Intención y por qué

App Android personal para correr con una banda Coospo H808S (Bluetooth). El usuario
quiere que la app le hable durante el entrenamiento —aunque el celular esté bloqueado y
esté sonando YouTube Music— cuando se sale de los rangos de frecuencia cardíaca o de
ritmo que fijó, y que le avise cuando completa distancias u objetivos. También necesita
armar entrenamientos por intervalos con trabajos y descansos medidos por tiempo o
distancia, con objetivos de ritmo, FC o RPE, como los que ya hace (VO2, escaleras,
rectas, tramos de Z3 dentro del fondo).

Las apps que probó no le dan avisos en vivo configurables con esta flexibilidad, ni
intervalos a su medida, ni control local de sus datos. No le interesa la nube salvo
poder subir el entrenamiento a Strava. El valor central es: **avisos en vivo confiables
con el celular guardado, objetivos opcionales flexibles, intervalos personalizados,
datos locales y envío a Strava**.

Uso: una sola persona (el usuario), instalada a mano en su Motorola Edge 60 Fusion
(Android 15, capa casi stock). La tableta Xiaomi conectada a la computadora se usa como
equipo de pruebas de UI por adb; la banda y las pruebas de calle se hacen en el Moto.

## 2. Objetivos (MVP)

1. Conectarse a la H808S por BLE (servicio estándar de frecuencia cardíaca) y mostrar
   la FC en vivo; recordar el dispositivo; perder y recuperar la conexión sin romper el
   entrenamiento.
2. Grabar la ruta con GPS en segundo plano: ritmo, distancia y tiempo activo; pausar y
   reanudar sin acumular tiempo ni distancia; guardar el track para Strava. **Sin mapa
   en vivo.**
3. Corrida libre con objetivos opcionales e independientes: distancia, rango de ritmo,
   rango de FC (cualquier combinación, incluso ninguno).
4. Entrenamientos por intervalos armables y editables: lista ordenada de bloques con
   repeticiones, trabajo y descanso, medidos por tiempo o distancia, con objetivo
   opcional por paso (ritmo, FC o RPE) y control opcional de FC al final de cada rep.
5. Alertas por voz (TTS en español) y vibración con histéresis, confirmación y
   anti-repetición; avisos de cambio de paso, resultados de reps, splits por km y
   objetivo de distancia cumplido. Deben funcionar con pantalla bloqueada y sobre
   YouTube Music.
6. Pantalla de entrenamiento mínima: FC, zona, ritmo, distancia y tiempo, más estado
   del objetivo/paso y controles. Notificación persistente con acciones desde la
   pantalla de bloqueo.
7. Datos 100% locales: plantillas, sesiones, track y ajustes; historial y detalle.
   Exportar/compartir TCX y subir a Strava mediante su API (TCX) con OAuth.
8. Ajustes: zonas de FC, alertas, voz de prueba, banda, optimización de batería,
   credenciales de Strava.

## 3. No objetivos y antiobjetivos

**No objetivos (fuera del MVP):** mapa en vivo o navegación; cuentas, backend o sync en
la nube; iOS; ANT+ (la H808S también lo tiene, se ignora); cadencia, zancada o
footpod (no hay sensor); medir RPE automáticamente; controlar YouTube Music o la
música; auto-pausa; planes de entrenamiento o calendario; relojes; exportar FIT;
otras plataformas además de Strava; redes sociales, segmentos o multiusuario; otros
idiomas de interfaz.

**Antiobjetivos (el MVP falla si):** se pierde un entrenamiento en curso o terminado;
los avisos son una máquina de repetir; se necesita internet durante el entrenamiento;
el servicio muere con la pantalla bloqueada en el Moto; la pantalla de carrera está
llena de cosas; los avisos de voz se pisan entre sí o pausan la música en vez de
bajarla sin remedio.

## 4. Restricciones y contexto

- Banda: Coospo H808S, Bluetooth estándar HR (servicio `0x180D`, característica
  `0x2A37`, notificaciones por CCCD `0x2902`). Acepta una sola conexión BLE: cerrar
  Strava, Wahoo o la app de Coospo mientras se usa. No requiere emparejamiento de
  sistema; basta conectar por GATT.
- Teléfono: Moto Edge 60 Fusion, Android 15. Tableta Xiaomi de pruebas con adb;
  versión de Android y Bluetooth sin verificar, no es bloqueante.
- Audio: YouTube Music se reproduce en paralelo; los avisos deben oírse encima. El
  comportamiento de ducking/pausa depende del reproductor y del equipo; hay que
  probarlo en el Moto (riesgo R1).
- GPS: se usa en calle, con árboles y edificios; el ritmo instantáneo es ruidoso y
  necesita suavizado; no hay mapa ni teselas.
- Entorno de desarrollo: Linux con SDK de Android en `/home/francis/Android/Sdk`
  (platforms 35 y 36, build-tools 35/36, platform-tools/adb), JDK 25 del sistema, sin
  Android Studio. Se compila un APK de depuración con Gradle wrapper y se instala por
  adb. No hay backend propio ni Play Store.
- Strava: app de API creada por el usuario (gratis) con Client ID/Secret propios; el
  dominio de callback se registra como `localhost`. Para el flujo sin backend se usa
  un servidor local de un solo uso en `127.0.0.1` y Chrome Custom Tabs.
- El usuario no dio su FC máxima ni zonas; las zonas de FC son editables con valores
  iniciales razonables (sección 7.10).

## 5. Enfoque elegido

Se evaluaron tres caminos:

1. **Kotlin nativo + Jetpack Compose (elegido).** Una app Android; BLE, GPS, servicio
   en primer plano, TTS y vibración directo contra Android. Se compila en esta máquina.
2. **Flutter (descartado).** Serviría para iOS futuro, pero BLE, GPS y segundo plano
   dependen de plugins y configuración nativa igual; más piezas sin beneficio para un
   solo usuario Android.
3. **PWA (descartada).** Web Bluetooth no es confiable en Chrome Android; una web no
   garantiza GPS ni avisos con el celular bloqueado.

Para Strava se eligió hacer **las dos cosas**: siempre guardar un TCX local
exportable/compartible y, si el usuario configura credenciales, subirlo con un botón
desde el resumen (u otra vez desde el historial). Así la app no depende de internet ni
de la API para entregar el entrenamiento.

## 6. Arquitectura y stack (decidido)

- Kotlin, Jetpack Compose + Material 3, un solo módulo `app`, `minSdk 26`,
  `compileSdk`/`targetSdk 35`, package provisional `cr.pulso.app`.
- **El servicio en primer plano es el dueño de la sesión.** Un `ForegroundService`
  (tipos `location` y `connectedDevice`) contiene la máquina de estados del
  entrenamiento, GPS, BLE, motor de alertas, TTS, vibración, adquisición de wakelock
  parcial y persistencia. La UI se enlaza/observa (`StateFlow`) y solo dibuja y manda
  comandos (iniciar, pausar, reanudar, saltar, finalizar). Esto es lo que permite que
  la sesión siga igual con la pantalla apagada o la Activity destruida.
- Persistencia: Room para plantillas, sesiones, pasos y puntos de track; DataStore de
  preferencias para ajustes y tokens de Strava (almacenamiento privado de la app).
- Red: OkHttp; JSON con kotlinx.serialization o equivalente.
- Ubicación: `FusedLocationProviderClient` (Play Services) con prioridad alta, updates
  ~1 s. Dependencia de Play Services aceptada (el Moto los tiene).
- BLE: APIs nativas de Android (`BluetoothLeScanner`, `BluetoothGatt`), sin librerías
  de terceros.
- TTS: `TextToSpeech` del sistema. Vibración: `VibratorManager`.
- Inyección de dependencias manual y simple (contenedor en `Application`); sin Hilt.
- La UI no contiene lógica de entrenamiento ni de alertas; todo lo que debe seguir con
  la pantalla apagada vive en el servicio y se prueba con tests JVM.
- El constructor elige versiones exactas de Gradle/AGP/JDK compatible (ojo: el JDK 25
  del sistema puede no ser compatible con el AGP elegido), librerías de navegación y
  detalles de build; el wrapper de Gradle se agrega al repo.

## 7. Comportamiento y decisiones de producto

### 7.1 Corrida libre y objetivos opcionales

Al iniciar una corrida libre se pueden activar, cada uno de forma independiente y
vacío por defecto:

- **Distancia objetivo** en km (ej. 5). Se puede editar con decimales, mínimo 0.1 km.
- **Rango de ritmo** en min/km: límite rápido (menor) y límite lento (mayor), con
  formato `m:ss` (ej. 5:50–6:05).
- **Rango de FC** en bpm: mínimo y máximo (ej. 140–152).

No hay objetivos obligatorios ni combinaciones excluyentes. Si no hay ninguno, la
corrida libre solo registra. La pantalla de configuración muestra un resumen de los
objetivos activos y los botones para quitarlos. La zona de FC mostrada siempre sale de
las zonas configuradas en Ajustes, independientemente del rango objetivo.

Al terminar, el resumen muestra los totales y el resultado de los objetivos: la
distancia alcanzada y si se cumplió el objetivo de distancia (cumplido/no cumplido), y
para cada rango de ritmo o FC el tiempo y porcentaje del tiempo activo dentro, por
encima y por debajo del rango. Los rangos son una guía en vivo, no un examen: no hay
veredicto cumple/no cumple para ritmo o FC. Esos tiempos dentro/encima/debajo se
acumulan por sesión y por paso (sección 7.8).

### 7.2 Entrenamientos por intervalos

**Modelo.** Una plantilla tiene nombre y una lista ordenada de bloques. Cada bloque:

- `tipo`: calentamiento, trabajo, descanso o enfriamiento (etiquetas en español).
- `medida`: tiempo o distancia; `valor`: segundos (para tiempo) o metros (para
  distancia). Entradas de UI: `mm:ss`/`h:mm:ss` y km o m; se guardan en unidades base.
- `repeticiones`: entero ≥ 1.
- `descanso`: activado/no; si está activo tiene su propia `medida` (tiempo o
  distancia) y `valor`. El descanso se intercala **entre** repeticiones y no se ejecuta
  después de la última. (Para 4×3 min con 2 min de trote: bloque trabajo, reps 4,
  trabajo 3 min, descanso 2 min. El enfriamiento va como bloque siguiente.)
- `objetivo`: ninguno, ritmo, FC o RPE.
  - Ritmo: rango rápido–lento en s/km (misma semántica que corrida libre).
  - FC: rango mín–máx en bpm; mismos avisos que en corrida libre mientras el paso está
    activo.
  - RPE: rango en escala 1–10 (ej. 7–8). Es solo informativo: se muestra y se anuncia
    al empezar la rep; no dispara alertas ni decide el avance.
- `controlFcFinal` (opcional, solo trabajo): rango de FC en bpm que se evalúa con la
  última lectura fresca al terminar cada repetición y se anuncia en el mensaje de
  resultado («FC 183, dentro de 180–186» / «por debajo» / «por encima» / «sin dato»).
  No genera alertas durante la repetición.

**Ejecución.** Al iniciar, los bloques se aplanan a una secuencia de pasos: por cada
bloque, para cada repetición su trabajo y —si corresponde— su descanso. Cada paso sabe
su etiqueta («Calentamiento», «Serie 2 de 4», «Descanso 2 de 4»), medida, objetivo y
si es trabajo o descanso. El avance es automático al cumplirse el tiempo activo o la
distancia del paso (distancia medida por GPS como en la sesión). Si el usuario pulsa
«Saltar/Siguiente», el paso actual termina y se pasa al siguiente; en la notificación
la acción «Saltar descanso» solo aparece durante un descanso. La sesión de intervalos
guarda una copia congelada de la secuencia (editar o borrar la plantilla no altera el
historial).

Al terminar el último paso de la secuencia —por cumplirse su tiempo/distancia o porque
el usuario lo salta— la sesión se finaliza automáticamente, sin pedir confirmación: se
anuncia «Entrenamiento completado», se guarda la sesión, se genera el TCX y se detienen
GPS y BLE. La notificación cambia a «Entrenamiento guardado» y al tocarla se abre el
resumen; si el celular estaba bloqueado, los datos ya quedaron guardados. Finalizar
antes del final sí pide confirmación (secciones 7.3 y 7.7).

Con este modelo se representan los ejemplos del usuario: calentamiento 12–15 min
(elegir un valor, ej. 12 min); VO2 como bloque 4×3 min ritmo 5:50–6:05 con descanso 2
min, control FC final 180–186, y enfriamiento 8–10 min; escaleras 8×(35 s RPE 7–8 +
75 s caminando) con los valores concretos que elija; farmer carry 3×20 m; rectas 4×20
s o 4×60 m; tramos de Z3 como bloques con objetivo de ritmo; «últimos 2 km a 6:35»
como bloque de distancia.

**Plantillas semilla.** Al primer arranque se crean dos plantillas editables de
ejemplo («VO2 4×3 min» y «Escaleras 8×») basadas en los ejemplos del usuario, con
calentamiento y enfriamiento incluidos; se pueden editar, duplicar o borrar. Los
valores concretos de rangos quedan a criterio del constructor y son visibles en el
editor (el usuario los ajusta).

**Editor y lista.** Lista de plantillas con nombre y resumen (ej. «4 reps · 3:00 /
2:00 · ritmo»); crear, duplicar, editar, borrar (con confirmación), iniciar. El editor
arma bloques en orden con los campos anteriores, valida rangos (rápido < lento, mín <
máx, RPE 1–10, valores > 0, ritmo en formato válido) y permite reordenar. En el MVP no
hay objetivos globales adicionales para intervalos: los objetivos viven en cada paso.

### 7.3 Pantallas y flujos

Idioma único: español. Estilo Material 3, alto contraste y números grandes, legibles
al sol y con una mano. La pantalla de carrera no muestra mapa.

1. **Primer arranque (onboarding).** Se muestra solo la primera vez (o si se borran
   los datos de la app). En una pantalla breve explica para qué se piden los permisos
   y ofrece, con botones claros: dispositivos cercanos (Bluetooth), ubicación precisa
   (en uso) y notificaciones; acceso a la exención de optimización de batería
   (recomendado); y, opcional, «Conectar banda» (se puede omitir). «Empezar» lleva a
   Inicio aunque falten permisos. Si algo se omite o se niega, Inicio muestra tarjetas
   de estado y, al intentar iniciar sin permisos requeridos, se explica y se vuelven a
   pedir; nunca se falla en silencio. Las mismas acciones están en Ajustes.
2. **Inicio.** Estado de la banda (conectada / sin conectar; tocar lleva a Banda) y
   del GPS (permiso concedido o no). Botones principales «Correr libre» e
   «Intervalos». Entrenamientos recientes (3–5) y acceso a Historial y Ajustes.
3. **Correr libre (configuración).** Campos opcionales de distancia, rango de ritmo y
   rango de FC, cada uno activable/editable/borrable; atajos simples (presets de
   distancia 5/10 km y "usar zona" para prellenar un rango de FC desde las zonas). Botón
   «Iniciar».
4. **Intervalos.** Lista de plantillas + «Nueva plantilla». Editor de bloques (sección
   7.2). Botón «Iniciar» en cada plantilla.
5. **Entrenamiento activo.** Sin mapa. Contenido mínimo:
   - Avisos discretos de estado solo cuando algo falla (banda perdida, GPS sin señal).
   - FC actual enorme con la zona al lado (ej. «148 · Z2»), y estado del objetivo de FC
     cuando existe.
   - Fila de ritmo, distancia y tiempo activo.
   - En intervalos: tarjeta del paso actual («Serie 2 de 4», tiempo/distancia
     restante, objetivo, y «Siguiente: …»). En corrida libre: estado de objetivos
     activos (distancia restante/objetivo, indicador dentro/fuera de rango).
   - Controles: Pausar/Reanudar grande; «Finalizar», que siempre abre un diálogo de
     confirmación («¿Finalizar y guardar el entrenamiento?»); en intervalos, «Saltar»
     (termina el paso actual). En pausa se congela el tiempo activo y se muestra
     claramente «PAUSADO».
   - No se exige tocar la pantalla para nada durante la corrida; todo lo esencial se
     anuncia por voz y se ve en la notificación.
6. **Resumen.** Totales (tiempo activo, distancia, ritmo medio, FC media/máx), resultado
   de objetivos (distancia cumplida o no; tiempos y porcentajes dentro, encima y debajo
   de cada rango de ritmo/FC) y de los pasos (ritmo medio, FC final y control de FC por
   rep), lista de splits por km, tarjeta de Strava (estado, botón «Subir a Strava»,
   reintentar si falló, abrir actividad si se subió) y «Exportar/compartir TCX».
   «Listo» vuelve a Inicio.
7. **Historial.** Lista de sesiones (fecha, tipo/plantilla, distancia, tiempo, FC
   media). Detalle con los mismos datos del resumen, exportar TCX y subir/reintentar
   Strava; borrar sesión con confirmación (nunca borrar automáticamente).
8. **Banda.** Escanear, listar dispositivos HR con nombre y RSSI, conectar a uno,
   recordarlo, desconectar/olvidar. Nota visible: «La banda acepta una sola conexión;
   cerrá otras apps (Strava, Wahoo, Coospo)». Estado y FC de prueba en vivo al conectar.
9. **Ajustes.** Zonas de FC (tabla Z1–Z5 editable, validada ascendente y sin huecos ni
   solapamientos; por defecto Z1 90–139, Z2 140–152, Z3 153–165, Z4 166–178, Z5
   179–220; por debajo de Z1 se muestra Z1 y por encima de Z5 se muestra Z5). Alertas:
   voz sí/no, vibración sí/no, «repetir aviso mientras siga fuera» 30/60/120 s o nunca
   (por defecto 60 s), «avisos cada kilómetro» sí/no (por defecto sí), «Probar voz».
   Banda (dispositivo recordado, olvidar). Strava (Client ID, Client Secret, conectar/
   desconectar, estado). Optimización de batería (acceso directo al ajuste del sistema
   y estado) y permisos. Acerca de/versión.

### 7.4 Motor de alertas (voz + vibración)

Se evalúa dentro del servicio, con reloj inyectable para tests. La voz usa TTS del
sistema en español (preferencia `es-ES`, si no está disponible cualquier variante
española; si no hay ninguna, avisar en Ajustes y seguir con vibración). Antes de
terminar se valida en el Moto que los números y ritmos suenen naturales (se puede
formatear «5 minutos 50 segundos por kilómetro» o similar en vez de leer «5:50»).

**Reglas generales.**

- Un solo hablante: las alertas se encolan y nunca se pisan. Los avisos de cambio de
  paso, resultado de rep, objetivo cumplido y «Entrenamiento completado» son de
  prioridad alta y no se descartan; las repeticiones de rango (mismo aviso mientras
  sigue fuera) se descartan si hay un aviso de prioridad alta pendiente o sonando, o si
  pasaron menos de 3 s desde él. Los splits son de prioridad normal (ver más abajo).
- Cada aviso de rango/alerta lleva vibración con patrón distinto por tipo (alto, bajo,
  paso, objetivo); vibración y voz se pueden apagar por separado en Ajustes. La
  vibración no depende del foco de audio.
- Las alertas de un objetivo solo se evalúan mientras la sesión está en marcha (no en
  pausa) y solo con datos frescos: FC de los últimos 5 s, GPS/ritmo válido para ritmo.
  Sin datos frescos no hay alertas ni falsos positivos; si la banda se pierde se avisa
  una vez.

**Rango de FC (corrida libre o paso con objetivo FC).**

- Estado: dentro / alto / bajo. «Alto» es FC > máx; «bajo» es FC < mín.
- Confirmación: se debe permanecer fuera del rango 3 s continuos para disparar el
  primer aviso.
- Histéresis: tras un aviso alto queda bloqueado («latched») hasta que FC ≤ máx − 3;
  tras uno bajo, hasta FC ≥ mín + 3. Salir y volver a entrar en el rango no rearma el
  aviso hasta cumplir la histéresis.
- Repetición: mientras siga latched fuera del rango, se repite el aviso cada 60 s
  (configurable 30/60/120/nunca), con mensaje más corto. Entre dos avisos hablados del
  mismo objetivo debe haber al menos 20 s.
- Mensajes de ejemplo: alto «Frecuencia alta: 155, por encima de 152. Baja el ritmo»;
  bajo «Frecuencia baja: 137, por debajo de 140. Subí el ritmo». Aviso de FC fresca
  que vuelve al rango: no hace falta locución.

**Rango de ritmo (corrida libre o paso con objetivo de ritmo).**

- Ritmo es min/km; menor número = más rápido. «Rápido» es ritmo < límite rápido (ej.
  < 5:50); «lento» es ritmo > límite lento (ej. > 6:05).
- Ritmo suavizado = distancia / tiempo activo en una ventana móvil de los últimos 15 s
  (solo puntos GPS aceptados, pausa excluida). Se muestra y se evalúa ese valor; con
  menos de 8 s de datos válidos o menos de 20 m en la ventana se muestra `--:--` y no
  se alerta. El ritmo no se deriva de la velocidad instantánea del GPS.
- Confirmación 10 s continuos fuera; histéresis 5 s/km al rearmar; repetición cada 60 s
  (misma configuración general); separación mínima 20 s entre avisos hablados del
  mismo objetivo.
- Mensajes de ejemplo: rápido «Vas rápido: 5:40. Baja a 5:50–6:05»; lento «Vas lento:
  6:12. Subí a 5:50–6:05».

**Objetivo de distancia (corrida libre).**

- Sin alerta por ir «por debajo»; la distancia es acumulativa. Al cruzar el objetivo se
  anuncia una vez «Objetivo cumplido: 5 kilómetros» y la UI lo marca; la sesión sigue
  hasta que el usuario finalice (no se auto-termina ni se auto-pausa).
- Splits: si «avisos cada kilómetro» está activo, en cada múltiplo de 1000 m de
  distancia acumulada se anuncia número de km, tiempo parcial, ritmo del parcial y FC
  actual si está fresca (ej. «1 kilómetro, 6:05, FC 146»). Aplica tanto en corrida
  libre como en intervalos, incluso durante descansos, siempre que haya distancia GPS
  válida; los splits se guardan y se muestran en el resumen de cualquier sesión. El
  aviso de split es de prioridad normal: si cae a ≤ 3 s de un aviso de paso, resultado
  o meta, se combina con él o se omite la locución del split, pero el split igual se
  registra. Si el objetivo de distancia cae cerca de un km, los dos avisos se combinan
  o se ordenan sin pisarse.

**Pasos de intervalo.**

- Al empezar un paso se anuncia qué es, repetición y objetivo: «Calentamiento, 12
  minutos»; «Serie 1 de 4, 3 minutos a 5:50 a 6:05»; «Serie 3 de 8, subida, 35
  segundos, RPE 7 a 8»; «Descanso, 2 minutos». Los pasos con objetivo de ritmo/FC
  activan las alertas de rango correspondientes durante el paso (con estado reiniciado
  y confirmación normal, sin avisos en los primeros instantes). Los pasos con RPE o
  sin objetivo no alertan.
- Al terminar una repetición de trabajo se anuncia su resultado antes de presentar lo
  que sigue (combinado en un solo mensaje si hay paso siguiente): ritmo medio de la
  rep (distancia/tiempo activo del paso), FC final fresca si existe, y resultado del
  `controlFcFinal` si está configurado. Ej.: «Serie 2 lista: ritmo 5:57, FC 183,
  dentro de 180 a 186. Descanso, 2 minutos».
- Pausar/reanudar: el paso, su tiempo restante y las alertas quedan en pausa; al
  reanudar se retoma el paso en el mismo punto. No se pierde la cuenta de repeticiones.
- «Saltar» termina el paso actual y pasa al siguiente como si hubiera terminado; en un
  descanso se usa para empezar antes la siguiente rep. Si se salta el último paso se
  aplica la finalización automática de 7.2.
- Al cumplirse el último paso (o al saltarlo) la sesión se finaliza sola: se anuncia
  «Entrenamiento completado», se guarda, se genera el TCX y se detienen GPS y BLE, sin
  pedir confirmación. «Finalizar» antes del final pide confirmación y guarda lo
  registrado. La notificación final «Entrenamiento guardado» abre el resumen al
  tocarla; si el celular está bloqueado, los datos ya están a salvo.

### 7.5 Banda BLE (H808S)

- Escaneo filtrando por servicio `0x180D`; lista con nombre y RSSI; conexión explícita
  al elegido y guardado de dirección/nombre. No se requiere vinculación de sistema.
- Al conectar: descubrir servicios, ubicar `0x2A37`, activar notificaciones escribiendo
  `0x01 0x00` en su CCCD `0x2902`. Parseo: `flags = byte[0]`; si `flags & 0x01`,
  FC = uint16 LE de bytes 1–2; si no, uint8 de byte 1. Descartar valores 0 o fuera de
  rango fisiológico (> 250). Llega ~1 vez por segundo.
- La conexión se hace en el servicio/sesión cuando hay entrenamiento, y también se
  puede conectar desde la pantalla Banda para ver la FC en vivo. Al finalizar la
  sesión o al olvidar el dispositivo: desactivar notificaciones, desconectar y cerrar
  el GATT.
- Si la banda se desconecta durante la sesión: marcar FC como no fresca de inmediato
  (sin alertas falsas), anunciar una vez «Se perdió la banda» y reintentar la conexión
  mientras la sesión siga activa (reintentos espaciados, sin bloquear GPS). Al
  reconectar, reanudar notificaciones y avisar una vez que volvió. Si Bluetooth está
  apagado, mostrar estado y guiar a activarlo; la sesión sigue grabando GPS.
- Se puede iniciar una carrera sin banda conectada (con aviso en pantalla de que no
  habrá FC ni alertas de FC); los objetivos de FC quedan inactivos hasta que haya datos.

### 7.6 GPS, ritmo, distancia y tiempo

- Permisos: `ACCESS_FINE_LOCATION` + `ACCESS_COARSE_LOCATION` (en uso), solicitados en
  onboarding/configuración. No se pide ubicación en segundo plano: el servicio en primer
  plano iniciado con la app visible puede usar ubicación con pantalla apagada.
- `FusedLocationProviderClient` con `PRIORITY_HIGH_ACCURACY`, intervalo ~1 s. Se
  descartan puntos sin precisión o con precisión > 30 m. Se descartan saltos
  imposibles: si la velocidad implícita entre puntos aceptados supera 12 m/s se ignora
  el punto; si pasó un hueco > 20 s (pérdida de señal o reanudación) se re-ancla sin
  sumar distancia. Distancia = suma de Haversine entre puntos aceptados.
- **Tiempo mostrado = tiempo activo**, excluye pausas. Se acumula solo en estado
  corriendo. Pausar detiene la acumulación de tiempo y distancia y detiene las
  actualizaciones de ubicación (se ahorra batería); reanudar descarta el ancla anterior
  para no unir el tramo pausado. No hay auto-pausa.
- Ritmo mostrado: suavizado de 15 s de la sección 7.4; `--:--` si no hay datos
  suficientes. Ritmo medio del resumen = distancia total / tiempo activo.
- Track: por cada punto aceptado se guarda en Room (UTC, lat, lon, elevación si existe,
  precisión, distancia acumulada, tiempo activo, FC más reciente si está fresca, índice
  de paso). Escritura incremental en lotes de ≤ 3 s (y flush al pausar/finalizar) para
  tolerar cierres inesperados. No se guardan puntos durante pausa.
- La sesión se inicia al pulsar «Iniciar» aunque el GPS todavía no tenga fix; la pantalla
  muestra «buscando GPS» hasta el primer punto válido. La distancia y el ritmo no
  avanzan hasta tener puntos; el tiempo activo sí corre desde el inicio.

### 7.7 Segundo plano y pantalla bloqueada

- Al pulsar «Iniciar» con la Activity visible se inicia el servicio en primer plano
  (`startForeground` inmediato) con tipos `location` y `connectedDevice`. Permisos:
  `BLUETOOTH_SCAN` y `BLUETOOTH_CONNECT` (Android 12+; en versiones anteriores
  ubicación), `ACCESS_FINE_LOCATION`/`ACCESS_COARSE_LOCATION`, `POST_NOTIFICATIONS`
  (Android 13+), `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`,
  `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `WAKE_LOCK` y
  `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (para ofrecer la exención).
- Se mantiene un wakelock parcial durante la sesión activa y se libera al finalizar.
- Notificación persistente y silenciosa (canal de importancia baja, sin sonido propio
  para no competir con los avisos): muestra estado y métricas básicas, con acciones
  «Pausar»/«Reanudar» y «Finalizar»; durante un descanso, además «Saltar descanso».
  «Pausar»/«Reanudar» y «Saltar descanso» se atienden directo en el servicio vía
  PendingIntent y funcionan con pantalla bloqueada. «Finalizar» no cierra la sesión
  desde la notificación: abre la Activity en el diálogo de confirmación (si el equipo
  está bloqueado, el sistema pide desbloquear antes), para evitar cortes accidentales.
  La notificación se actualiza como máximo ~1 vez por segundo (respetando el throttling
  del sistema). Al finalizar, se reemplaza por la notificación final no ongoing
  «Entrenamiento guardado», que abre el resumen.
- Si el sistema mata el proceso: `START_STICKY` + estado de sesión activa persistido en
  Room. Al reiniciarse el servicio con una sesión activa, retoma el estado
  (corriendo/pausada), reengancha GPS/BLE y sigue grabando; no se pierde más que los
  últimos segundos sin volcar. Si el usuario finalizó, no se reinicia nada.
- La sesión sobrevive a que se cierre la Activity, se apague la pantalla o se bloquee
  el equipo. No se requiere mostrar la app sobre el bloqueo; las alertas son voz +
  vibración y la notificación da el estado/acciones.
- En onboarding y Ajustes se ofrece la exención de optimización de batería
  (`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` o el ajuste correspondiente) y se
  muestra su estado; no es obligatoria para iniciar.

### 7.8 Almacenamiento local e historial

- Room: `WorkoutTemplate` + `WorkoutBlock`, `Session`, `SessionStep` (secuencia
  congelada y resultado por paso), `TrackPoint`. La sesión guarda modo (libre/
  intervalos), nombre, inicio/fin UTC, tiempos (activo y pausado), distancia total,
  FC media/máx, ritmo medio, objetivos de corrida libre, estado del objetivo de
  distancia, tiempos dentro/encima/debajo de cada rango de ritmo o FC (en la sesión y
  en cada paso), resultados por paso (ritmo medio, FC final, resultado del control de
  FC final), splits por km, estado de subida a Strava y ruta del TCX.
- El historial lista todas las sesiones finalizadas; nunca se borra nada
  automáticamente. Borrar una sesión elimina sus puntos y su TCX asociado tras
  confirmación. Datos y tokens viven solo en el dispositivo.
- Ajustes y tokens de Strava en DataStore privado. No hay exportación/importación de
  respaldo en el MVP (salvo TCX por sesión).

### 7.9 TCX y Strava

**TCX.** Al finalizar se escribe un TCX 2.0 válido (Sport `Running`) en almacenamiento
de la app y se actualiza la ruta en la sesión. Incluye: `Activity StartTime` en UTC;
un `Lap` con `StartTime` del primer punto activo, `TotalTimeSeconds` = tiempo
transcurrido real entre el primer y último punto activo (incluye huecos de pausa, que
no tienen trackpoints), `DistanceMeters`, `AverageHeartRateBpm`/`MaximumHeartRateBpm`
si hubo FC, `Intensity` e `TriggerMethod`; `Track` con un `Trackpoint` por punto
aceptado con `Time` UTC, `Position` (LatitudeDegrees/LongitudeDegrees),
`AltitudeMeters` si existe, `DistanceMeters`, `HeartRateBpm` si está fresca y
`Extensions/TPX/Speed` opcional. Sin calorías ni cadencia (no se miden). Los puntos se
escriben en orden cronológico y con timestamps crecientes. El resumen en la app sigue
mostrando el tiempo activo (sin pausas), aunque el Lap del TCX use el transcurrido.
«Exportar/compartir TCX» usa FileProvider + `ACTION_SEND` (y opción de guardar en
Descargas vía MediaStore si el constructor lo considera simple); el archivo también se
puede regenerar desde el historial.

**Conexión con Strava (OAuth 2.0, sin backend).**

- El usuario crea una app en `strava.com/settings/api` con dominio de callback
  `localhost` y copia Client ID y Client Secret en Ajustes (se guardan localmente; no
  se compilan en la app).
- «Conectar Strava»: la app levanta un servidor HTTP local efímero en `127.0.0.1` con
  puerto libre, abre Chrome Custom Tabs en
  `https://www.strava.com/oauth/authorize?client_id=…&redirect_uri=http://localhost:<puerto>/callback&response_type=code&approval_prompt=auto&scope=activity:write&state=<aleatorio>`;
  valida `state`, canjea el `code` en `POST https://www.strava.com/oauth/token` por
  `access_token`, `refresh_token` y `expires_at`, guarda todo y cierra el servidor. La
  página de callback muestra una confirmación simple («Listo, ya podés volver a
  Pulso»). Si el usuario cancela o falla, se informa y se puede reintentar. Al vencer
  el token se refresca con el `refresh_token` y se persiste el nuevo par.

**Subida.**

- Botón explícito «Subir a Strava» en el resumen (no se sube solo). Sin conexión, el
  estado queda pendiente y se puede reintentar desde el resumen o el historial.
- `POST https://www.strava.com/api/v3/uploads` multipart: `file` (TCX), `data_type=tcx`,
  `name` (nombre de la plantilla o «Carrera» + fecha), `activity_type=Run`,
  `external_id` único y estable por sesión (ej. `pulso-<sessionId>`). Leer el `id` de
  subida y hacer polling a `GET /api/v3/uploads/{id}` cada 3 s hasta ~120 s. Si
  aparece `activity_id`, marcar SUBIDA y guardarla; «Abrir en Strava» abre
  `https://www.strava.com/activities/<activityId>` en el navegador. Los errores
  (`error`, duplicado, token inválido, timeout) se muestran con mensaje claro y se
  puede reintentar; un duplicado se trata como informativo (no como fallo grave).
- Estados por sesión: sin subir, subiendo, subida (con activityId), fallida (con
  mensaje). Si no hay credenciales, la tarjeta invita a configurar Strava en Ajustes y
  «Exportar/compartir TCX» siempre está disponible.

### 7.10 Ajustes iniciales y textos

- Zonas por defecto: Z1 90–139, Z2 140–152, Z3 153–165, Z4 166–178, Z5 179–220.
  Editables con validación de orden, sin huecos ni solapamientos; los cambios afectan
  la etiqueta de zona mostrada, no reescriben sesiones pasadas.
- Textos de voz: español claro y corto; el constructor elige una forma consistente
  (tuteo neutro o voseo) y el usuario la ajusta al probar. Los mensajes de ejemplo de
  7.4 son orientativos.
- El formato de ritmo en pantalla es `m:ss` por km; distancias en km con 2 decimales
  (metros durante pasos por distancia); tiempo en `h:mm:ss` o `m:ss`.

## 8. Pruebas y criterios de aceptación

**Tests automáticos (JVM, sin dispositivo).**

- Parser BLE: formato 8 bits y 16 bits, valores inválidos.
- Motor de alertas con reloj simulado: confirmación, histéresis, rearme, repetición,
  cooldown, ausencia de alertas con dato viejo, prioridades/descarte de repetidos,
  rangos de FC y ritmo, objetivo de distancia una sola vez, splits en corrida libre y en
  intervalos (también en descansos, con prioridad y sin duplicar), «Entrenamiento
  completado» y finalización automática al cumplir o saltar el último paso.
- Ritmo suavizado 15 s y filtros de GPS (precisión, saltos, huecos, pausa/reanudación,
  Haversine).
- Aplanado y avance de intervalos: repeticiones, descanso entre reps y no tras la
  última, tiempo vs distancia, RPE sin alertas, saltar, pausa/reanudar, finalizar
  anticipado, control de FC final, finalización automática del último paso.
- Resumen: tiempos y porcentajes dentro/encima/debajo de rangos por sesión y por paso,
  sin veredicto cumple/no cumple para ritmo/FC; distancia objetivo como cumplida/no
  cumplida; splits en ambos modos.
- TCX: XML válido contra esquema/estructura esperada, timestamps, FC, posiciones,
  distancia, medias, sesión con y sin pausas/FC.
- Strava: parseo de respuestas de upload/polling/errores y refresh de token contra un
  servidor falso (MockWebServer).
- Persistencia: guardar/restaurar sesión activa y plantillas, validaciones del editor.

**Pruebas en dispositivos.**

- Tableta Xiaomi por adb (desde esta máquina): instalar APK, recorrer onboarding,
  crear/editar plantillas, iniciar una corrida simulada/detenida, pausar/reanudar,
  finalizar, ver resumen/historial, exportar TCX; verificar que no haya crashes ni
  cortes de layout. (La ubicación real y la banda pueden no estar disponibles en la
  tableta; no es bloqueante.)
- Moto Edge 60 Fusion (con el usuario): conectar la H808S, ver FC real; salir a correr
  con pantalla bloqueada y YouTube Music sonando; confirmar que se oyen los avisos, que
  la música baja sin pausarse (o aplicar el plan de mitigación R1), que vibra, que se
  graba el track completo ~10+ min con pantalla apagada, que pausar/reanudar no suma
  tiempo/distancia, que una rutina de intervalos avanza y se anuncia sola y al terminar
  el último paso queda guardada sin tocar el teléfono, que «Finalizar» en la
  notificación abre la confirmación en vez de cerrar directo, y que el TCX sube a
  Strava y aparece con distancia, ritmo, FC y mapa. También se prueba el onboarding en
  un primer arranque limpio.
- Pruebas de calle con el protocolo del usuario: apagar pantalla, bloquear, usar
  auriculares si aplica, y revisar la actividad en Strava.

**Criterios de aceptación del MVP.**

1. La app conecta a la H808S, muestra FC en vivo y se recupera si la banda se corta.
2. Una sesión con pantalla apagada y bloqueada sigue grabando GPS y tiempo durante al
   menos 15 minutos sin intervención y sin morir en el Moto; los datos quedan locales.
3. Pausar congela tiempo/distancia/avisos; reanudar continúa sin saltos de distancia.
4. Con YouTube Music sonando, los avisos de voz se entienden y la música se atenúa (no
   se pausa de forma permanente) y la vibración funciona con pantalla bloqueada.
5. Los avisos de FC/ritmo respetan confirmación, histéresis, anti-repetición y no
   suenan en pausa ni con sensor perdido; el objetivo de distancia se anuncia una vez.
6. Se pueden crear y ejecutar plantillas de intervalos como los ejemplos del usuario,
   con avance automático, anuncios de paso/resultado y salto manual; al cumplirse (o
   saltarse) el último paso la sesión se guarda sola y se anuncia «Entrenamiento
   completado».
7. Al finalizar se genera un TCX válido, exportable, y la subida a Strava crea una
   actividad con distancia, ritmo, FC y mapa.
8. Historial y ajustes persisten tras cerrar y reabrir la app.

## 9. Riesgos y supuestos a validar

- **R1 — YouTube Music y foco de audio.** Que YTM baje el volumen en vez de pausarse
  ante un foco transitorio `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` no está garantizado;
  varía por versión y equipo. Mitigación a probar en el Moto: pedir el foco solo
  mientras habla el TTS (soltarlo al terminar el utterance o por timeout), usar
  atributos de audio de asistencia/habla, y si YTM pausa igual, probar atributos
  alternativos o alertas por notificación; la vibración siempre funciona. Se valida en
  la primera prueba de calle; si ninguna variante logra ducking, se le informa al
  usuario y se decide juntos (no se promete lo que el equipo no permita).
- **R2 — Voz TTS.** Depende del motor y voces instaladas en el Moto; la lectura de
  números/ritmos puede requerir formateo especial. Probar «Probar voz» y en calle.
- **R3 — GPS.** El ritmo suavizado puede ser lento/lagunoso en arranques de rep; las
  confirmaciones e histéresis están para evitar avisos falsos. Si el ritmo de un rep
  corto (20–30 s) queda impreciso, se confía en el promedio del paso al cerrarlo y en
  las alertas suavizadas.
- **R4 — OAuth local de Strava.** Strava puede cambiar validaciones de `redirect_uri`
  o exigir la app móvil; el flujo `localhost` + Custom Tabs está documentado como
  válido al día de hoy. Si fallara, alternativa: exportar TCX manualmente desde la app
  y subirlo desde la web de Strava (siempre disponible).
- **R5 — Batería/fabricante.** Moto es casi stock, pero su gestor de batería puede
  limitar servicios; se ofrece exención y se valida en calle con pantalla bloqueada.
  Si el wakelock parcial no basta, revisar actualizaciones del servicio/notificación.
- **R6 — Tableta Xiaomi.** Su versión de Android y si tiene BLE/GPS son desconocidas;
  solo se usa para UI por adb. Si no se puede instalar por adb, se prueban pantallas
  con datos simulados y se valida el resto en el Moto.
- **R7 — Entorno de compilación.** JDK 25 + SDK sin Android Studio: el constructor debe
  lograr un APK debug reproducible (AGP/Gradle/JDK compatibles; puede descargar un JDK
  17/21 o usar el wrapper adecuado). No cambia el diseño.
- **R8 — Banda única conexión.** Si otra app retiene la H808S, la conexión falla; la UI
  lo explica y pide cerrar las otras apps.
- **R9 — API de Strava.** Límites 200 req/15 min y 2000/día sobran para uso personal;
  el polling cada 3 s es corto. El error de duplicado se maneja como informativo.

## 10. Llamadas hechas por el diseñador (para que el usuario revise)

1. Nombre de trabajo «Pulso» y package `cr.pulso.app` (cosméticos, cambiables).
2. Ubicación del repo: `/home/francis/pulso`.
3. Stack Kotlin/Compose, un módulo, servicio dueño de la sesión, Room + DataStore,
   FusedLocationProviderClient, OkHttp (aprobado en la conversación).
4. Sin mapa en vivo (decidido por el usuario); pantalla con FC, zona, ritmo,
   distancia, tiempo + estado de paso/objetivo y controles.
5. Corrida libre: ritmo y FC alertan en ambos sentidos (rápido/lento, alto/bajo);
   distancia solo anuncia splits y objetivo cumplido; la corrida libre no se
   auto-termina al cumplir la distancia (se finaliza a mano).
6. Valores de histéresis/confirmación/suavizado (3 bpm/3 s, 5 s/km, 8 s, ventana
   15 s, repetición 60 s configurable, cooldown 20 s) y zona por defecto.
7. El descanso se intercala entre reps y no se ejecuta después de la última.
8. RPE es informativo, no genera alertas; control de FC al final de rep es opcional y
   no alerta durante la rep.
9. Dos plantillas semilla de ejemplo; el usuario puede editarlas/borrarlas.
10. Voz en español, splits cada km activados por defecto (se pueden apagar), subida a
    Strava por botón explícito (sin subida automática), TCX local siempre.
11. El tiempo mostrado y los totales son tiempo activo; el Lap del TCX usa transcurrido
    real entre puntos.
12. Se permite iniciar sin banda conectada, con aviso; objetivos de FC inactivos.
13. Intervalos: al cumplirse (por tiempo/distancia) o al saltar el último paso, la
    sesión se finaliza automáticamente, se anuncia «Entrenamiento completado», se
    guarda y se genera el TCX, sin confirmación. «Finalizar» antes del final, o en
    corrida libre, siempre pide confirmación.
14. Veredicto de objetivos: la distancia tiene cumplido/no cumplido; los rangos de
    ritmo y FC no tienen veredicto, solo tiempo y porcentaje dentro/encima/debajo (por
    sesión y por paso).
15. Splits por km: aplican en corrida libre e intervalos, también durante descansos;
    son de prioridad normal frente a avisos de paso/resultado/meta y se guardan siempre.
16. Acción «Finalizar» en la notificación: abre la app en el diálogo de confirmación
    (pide desbloqueo si el equipo está bloqueado), no finaliza directo. «Pausar/
    Reanudar» y «Saltar descanso» sí actúan directo.
17. Onboarding de primer arranque: una pantalla breve de permisos + exención de batería
    + conectar banda opcional; «Empezar» lleva a Inicio aunque falte algo y desde
    Inicio/Ajustes se guía para completarlo.

## 11. Lo que queda para el constructor

- Diseño visual concreto (tipografía, colores, espaciados, componentes Compose,
  adaptación a tamaños de pantalla de Moto y tableta), manteniendo la simplicidad y
  legibilidad descritas.
- Redacción exacta y consistente de los mensajes de voz y del formateo hablado de
  números/ritmos/tiempos; textos de UI en español.
- Elección y versiones de dependencias, estructura de paquetes y de build (Gradle
  wrapper, AGP, JDK compatible), y cómo se obtiene el APK.
- Detalles de implementación de concurrencia/estado del servicio, reintentos BLE,
  backoff, mapeo de errores de Strava, formato exacto de la hoja XML TCX y
  almacenamiento de archivos (FileProvider/MediaStore).
- Estrategia de pruebas instrumentadas vs manuales en la tableta y plan de pruebas de
  calle en el Moto.
- Cualquier detalle no especificado que no cambie el comportamiento de producto ni
  contradiga las decisiones anteriores.
