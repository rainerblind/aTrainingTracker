# Capítulo 2: Sensores, dispositivos y hardware de doble protocolo (BLE y ANT+)

[Deutsch](../de/02-sensors-dual-protocol.md) | [English](../en/02-sensors-dual-protocol.md) | [Español](../es/02-sensors-dual-protocol.md) | [Français](../fr/02-sensors-dual-protocol.md) | [Italiano](../it/02-sensors-dual-protocol.md) | [日本語](../ja/02-sensors-dual-protocol.md) | [Nederlands](../nl/02-sensors-dual-protocol.md) | [Polski](../pl/02-sensors-dual-protocol.md) | [Português](../pt/02-sensors-dual-protocol.md)

<a id="sensor-pairing-bluetooth-ant"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.1 Vinculación de sensores Bluetooth LE y ANT+

**aTrainingTracker** incorpora un motor multiprotocolo capaz de conectar de forma simultánea sensores Bluetooth Low Energy (BLE) y ANT+ nativos:

- **Perfiles compatibles**:
  - Bandas pectorales y sensores ópticos de frecuencia cardíaca (BLE Heart Rate y ANT+ HRM, incluidos intervalos RR latido a latido para VFC / DFA α1)
  - Potenciómetros ciclistas (BLE Cycling Power y ANT+ PWR, incluido equilibrio izquierda/derecha)
  - Sensores de cadencia y velocidad (BLE CSC y ANT+ BSC)
  - Radares traseros ciclistas y luces inteligentes (BLE V1/V2 y ANT+ `0x28`/`0x23`)
  - Dinámica de carrera y podómetros (BLE RSC y ANT+ Stride), sensores de temperatura y sensores BLE iTPMS de presión de neumáticos
- **Búsqueda y gestión**:
  Abre **Todos los sensores** desde el menú lateral (pestañas *Conectados* / *Vinculados* / *Conocidos*). La app busca automáticamente transmisores activos dentro del alcance y puede reintentar periódicamente la reconexión de sensores perdidos. Con el interruptor activas o desconectas cada sensor al instante, y con el botón `+` vinculas nuevos dispositivos.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_sensor_pairing.png"><img src="../img/02_sensor_pairing.png" width="240" alt="Vinculación y resumen de sensores" /></a>
  <br/><sub><em>Vista general de todos los sensores conocidos y vinculados</em></sub>
</td>
</tr>
</table>

---

<a id="barometric-altitude-calibration"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.2 Sensores del teléfono, calibración barométrica y Open-Meteo DEM

La altitud pura por GPS está sujeta a variaciones atmosféricas y geométricas ($\pm 15\text{--}30\text{ m}$). Si tu smartphone cuenta con barómetro integrado, **aTrainingTracker** combina este sensor de presión de alta precisión con modelos topográficos del terreno:

- **Ubicaciones favoritas**: Guarda puntos de referencia fijos (como tu casa o el inicio de tu ruta habitual) con su altitud real conocida. En la vista general muestran **vistas previas de mapa ampliadas de 175×120 dp**. Al iniciar un entrenamiento allí, la app calibra el altímetro barométrico de forma absoluta y sin deriva inicial.
- **Calibración manual**: En cualquier momento puedes abrir el panel **Calibrar altitud** desde el menú o el icono de altitud, introducir la altura de referencia actual y guardar el punto como ubicación favorita.
- **Open-Meteo DEM y fuentes de respaldo**: Además del barómetro, el GPS y Google Fused Location, la fuente *Altitud topográfica (DEM)* contrasta tu posición con modelos digitales de elevación almacenados en rutas locales o consultados en línea mediante **Open-Meteo**.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_altitude_calibration.png"><img src="../img/02_altitude_calibration.png" width="240" alt="Calibración barométrica de altitud" /></a>
  <br/><sub><em>Diálogo de calibración manual y basada en ubicación</em></sub>
</td>
</tr>
</table>

---

<a id="priority-and-failover"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.3 Prioridad de sensores, protección ante fallos y estado de batería

Cuando hay varios sensores disponibles para la misma magnitud (p. ej. potencia vía BLE y ANT+, o velocidad por sensor de rueda frente a GPS):

1. **El sensor físico supera al GPS**: La medición directa de rotación mediante sensor en rueda siempre tiene prioridad sobre la velocidad por satélite (clave en túneles y bosques cerrados), con autocalibración continua de circunferencia mediante GNSS.
2. **Conmutación sin cortes (*Failover*)**: Si una señal inalámbrica se interrumpe brevemente, el protocolo alternativo, **ATT-Fused** o el GPS interno toman el relevo al instante sin dejar huecos en tu registro.
3. **Lista de doble protocolo y batería**: En **Todos los sensores** distingues de inmediato transmisores BLE (insignias azules, p. ej. *Assioma Duo*, *Garmin Varia RTL515*, *Polar H10*), sensores ANT+ nativos (insignias negras, p. ej. *Magene S3+*) y fuentes internas o fusionadas (*ATT-Fused*), junto con el porcentaje de batería y la última conexión.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_dual_protocol.png"><img src="../img/02_dual_protocol.png" width="240" alt="Lista de sensores de doble protocolo y batería" /></a>
  <br/><sub><em>Sensores BLE y ANT+, ATT-Fused, radar y nivel de batería</em></sub>
</td>
</tr>
</table>

---

<a id="cycling-radar-and-tail-light"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.4 Radar trasero ciclista y luz inteligente (BLE V1/V2 y ANT+)

Desde la versión 5.0.0, **aTrainingTracker** integra soporte completo para radares traseros de bicicleta y luces traseras inteligentes (p. ej. Garmin Varia, Magene, Bryton, Wahoo):

- **Conectividad de doble protocolo**: Conecta radares tanto por **Bluetooth LE** (telemetría V1 y **V2** 2D con tamaño de vehículo y separación lateral, incluyendo aviso directo de emparejamiento Bluetooth cuando un radar V2 opera en modo V1) como por **ANT+** nativo (perfil Bike Radar `0x28` y perfil Bike Light `0x23`).
- **Superposición visual de radar (`RadarEdgeOverlay`)**:
  - **Banda compacta**: Banda lateral estrecha en el borde izquierdo o derecho con puntos codificados por color según el nivel de amenaza.
  - **Smart Overlay**: Muestra vehículos alineados al borde para radares 1D y carriles 2D completos para radares V2, seleccionable como **Insignia compacta** o **Vista superior** con siluetas (vehículo ligero, coche, camión/autobús), distancia y velocidad de aproximación.
  - **Visualización sin peligro**: Configurable como *Banda estrecha*, *Solo insignia* o *Ocultar autom. (3s)*.
- **Alertas sonoras, hápticas y silenciado rápido**:
  - Modos de alerta configurables (*Todas*, *Aproximación*, *Solo rápidas ≥ 30 km/h*, *Silencio*), **Audio estéreo espacial 3D** opcional en auriculares (circulación por la derecha/izquierda, clic de cambio de carril, tono según velocidad), amplificación de altavoz y vibración háptica.
  - **Silenciar audio temporalmente**: Desde el menú rápido puedes silenciar las alertas durante *15 min*, *30 min*, pasar a *Solo amenazas altas* o *Silenciar resto del trayecto*. La **Sincronización de audio en modo pelotón** y el **Filtro inteligente de congestión urbana** evitan pitidos repetitivos en grupeta o tráfico lento.
- **Control de luz trasera y luz de freno**:
  - Abre **Luz trasera radar** para elegir entre *Manual*, *Modo fijo* (encendido/apagado automático con el entreno) y *Automático* (se adapta a luz diurna, túneles, anochecer y tráfico), además de los modos *Apagado (Solo radar)*, *Fijo*, *Pelotón*, *Parpadeo diurno* y *Parpadeo nocturno*.
  - **Modo StVZO**: Desactiva automáticamente los modos intermitentes en luces conformes con StVZO.
  - **Luz de freno por desaceleración**: Aumenta la intensidad de la luz trasera durante 2,0 s ante frenadas bruscas medidas por IMU/GPS del teléfono (omitido automáticamente en radares con sensor de freno propio como RearVue 820).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_radar_light_sheet.png"><img src="../img/02_radar_light_sheet.png" width="240" alt="Smart Overlay del radar y control de luz trasera" /></a>
  <br/><sub><em>Smart Overlay 2D de radar con panel de luz trasera y silenciado</em></sub>
</td>
</tr>
</table>

---

<a id="polar-h10-verity-ecosystem"></a>

## 2.5 Ecosistema Polar H10 y Verity Sense

Para **Polar H10** (banda ECG) y **Polar Verity Sense** (brazalete óptico/natación), **aTrainingTracker** ofrece integración nativa profunda (Android 13+ para memoria sin conexión e IMU en vivo):

- **Memoria flash offline y relleno automático**: Activa **Grabación de respaldo** en los ajustes del sensor para grabar directamente en la memoria interna del sensor (FC + intervalos RR en Polar H10; FC óptica a 1 Hz en Polar Verity Sense). Tras cortes BLE o sesiones de piscina sin el teléfono cerca, la app recupera los tramos faltantes al finalizar; si no alcanza el sensor de inmediato, el análisis posterior muestra un aviso (**Sincronizar ahora**) para descargarlo después.
- **Dinámica de carrera y cadencia IMU a 200 Hz en vivo**: Con una sola conexión Polar, el **Polar H10** transmite datos del acelerómetro pectoral a **200 Hz** para estimar la cadencia de carrera en vivo y métricas de **Dinámica de carrera** (*Oscilación vertical*, *Tiempo contacto suelo*, *Equilibrio de contacto I/D*, *Longitud de zancada* y *Relación vertical*) sin podómetro adicional. El **Polar Verity Sense** transmite cadencia en vivo por IMU (ACC/GYRO) en modo sensor azul.
- **Modo natación de Polar Verity Sense**: Registra largos directamente en el modo natación del Verity Sense. Al salir del agua, pulsa el botón del sensor para volver al LED azul y sincroniza pulso y marcas de viraje directo a tu sesión de natación (ver también el capítulo 8.2).

---

<a id="att-fused-odometry-ekf"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.6 Odometría 3D ATT-Fused y EKF barométrico

El sensor virtual 3D **ATT-Fused** unifica la odometría horizontal y la fusión vertical de altitud y pendiente en una única fuente configurable:

- **Fusión de posición y velocidad (EKF de 5 estados)**: Combina **posiciones GNSS**, **sensores de rueda** vinculados (con **autocalibración de rueda** continua frente al GNSS) y el **giroscopio 3D** del smartphone para mantener el registro continuo en túneles, cañones urbanos y bosque denso.
- **Fusión de altitud y pendiente (Filtro de Kalman vertical)**: Combina **Altitud barométrica**, **Altitud topográfica (DEM)** (caché local de rutas y Open-Meteo), **Altitud GPS** para corrección de deriva a largo plazo y **acoplamiento de velocidad** (fijación en parado y $\mathrm{d}h = g \cdot \mathrm{d}s$), evitando metros de ascenso fantasma al estar detenido y ofreciendo una pendiente ágil y estable.
- **Control granular**: Toca **ATT-Fused** dentro de **Todos los sensores** para activar o desactivar de forma independiente las secciones *Posición y velocidad* y *Altitud y pendiente* o cualquiera de sus sensores de entrada.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_att_fused_config.png"><img src="../img/02_att_fused_config.png" width="240" alt="Configuración 3D ATT-Fused" /></a>
  <br/><sub><em>Configuración de ATT-Fused (Posición, velocidad, altitud y pendiente)</em></sub>
</td>
</tr>
</table>

---

[Capítulo anterior: Inicio rápido](01-quick-start.md) | [Siguiente capítulo: Equipo y matriz de sensores](03-equipment-sensor-matrix.md) | [Volver al índice](index.md)
