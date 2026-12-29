# Capítulo 3: Equipo y matriz de sensores

[Deutsch](../de/03-equipment-sensor-matrix.md) | [English](../en/03-equipment-sensor-matrix.md) | [Español](../es/03-equipment-sensor-matrix.md) | [Français](../fr/03-equipment-sensor-matrix.md) | [Italiano](../it/03-equipment-sensor-matrix.md) | [日本語](../ja/03-equipment-sensor-matrix.md) | [Nederlands](../nl/03-equipment-sensor-matrix.md) | [Polski](../pl/03-equipment-sensor-matrix.md) | [Português](../pt/03-equipment-sensor-matrix.md)

<a id="equipment-management"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 3.1 Gestión de bicicletas y zapatillas de correr

Para deportistas con varias bicicletas (carretera, gravel, MTB, contrarreloj) o distintos pares de zapatillas, **aTrainingTracker** ofrece una gestión centralizada bajo **Equipo** (*Bicicletas y zapatillas*):

- **Bicicletas (*Bicis*)**: Registra cada bicicleta con nombre personalizado, disciplinas deportivas asociadas (p. ej. *Bici*, *MTB*, *Time Trial*), ID de equipamiento de Strava opcional y sus sensores vinculados.
- **Zapatillas de correr (*Zapatillas*)**: Organiza tu rotación de calzado por modelo y modalidad.
- **Historial completo de uso**: La app acumula automáticamente distancia total, tiempo activo, desnivel acumulado, número de entrenamientos y fechas de primer y último uso.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/03_equipment_bikes.png"><img src="../img/03_equipment_bikes.png" width="240" alt="Gestión de bicicletas en el garaje" /></a>
  <br/><sub><em>Resumen de bicicletas con kilometraje y horas acumuladas</em></sub>
</td>
</tr>
</table>

---

<a id="sensor-to-gear-matrix"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 3.2 La matriz de sensores y equipamiento

Si tienes potenciómetros o sensores de velocidad dedicados en distintas bicicletas, no necesitas cambiar nada manualmente antes de salir:

- **Detección automática**: Vincula sensores concretos a una bicicleta o par de zapatillas (desde los detalles del sensor o directamente en la **Matriz de sensores**). En cuanto **aTrainingTracker** recibe datos de ese sensor, selecciona automáticamente el material correspondiente.
- **Sin registros erróneos**: Evita que kilómetros de una salida de MTB se sumen por error a tu bici de carretera o a tus zapatillas de asfalto.
- **Sincronización con Strava**: Al subir automáticamente la actividad, se asocia directamente al equipamiento correcto en Strava.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/03_equipment_shoes.png"><img src="../img/03_equipment_shoes.png" width="240" alt="Zapatillas y asignación de deportes" /></a>
  <br/><sub><em>Gestión de zapatillas y asignación de disciplinas</em></sub>
</td>
</tr>
</table>

---

<a id="wheel-sensors-guidance"></a>

## 3.3 ¿Por qué usar 1 o 2 sensores de rueda junto al GPS?

Los smartphones actuales ofrecen posicionamiento GPS, pero la señal satelital sufre retardos de filtrado, atenuación bajo árboles y rebotes multicamino. Vincular sensores físicos de velocidad en rueda (ANT+ o Bluetooth LE) aporta ventajas clave:

- **1 sensor de rueda + GPS**:
  - **Velocidad sin retardo**: Lectura instantánea en arrancadas y esprints sin retraso de suavizado GPS.
  - **Navegación por estima (Dead Reckoning)**: Medición exacta de velocidad y distancia bajo copas densas, en túneles, calles estrechas y descensos revirados con baja visibilidad satelital.
  - **Pendiente en vivo precisa (%)**: Combinar la velocidad instantánea de rueda con la variación barométrica ofrece un porcentaje de pendiente estable y reactivo.
- **2 sensores de rueda (delantera + trasera) + GPS**:
  - **Control indirecto de presión de neumáticos (iTPMS)**: Al perder presión, disminuye el radio efectivo de rodadura y esa rueda gira relativamente más rápido. Comparando las revoluciones relativas entre rueda delantera y trasera en ventanas de 150–250 m, la app detecta pinchazos lentos de forma temprana (distinguiendo rueda delantera vs. trasera).
  - **Calibración independiente de circunferencia**: El GPS calibra automáticamente cada rueda por separado bajo peso real.
  - **Fusión odométrica multisensor**: La redundancia mantiene intacto el registro de distancia ante cortes puntuales de batería o radio en un sensor.
- **Insignias de posición en la matriz**: En la Matriz de sensores, los sensores de rueda muestran una insignia compacta (**D** para rueda delantera, **T** para rueda trasera). Al tocar la celda se abre el selector; reglas integradas evitan asignar por error dos veces la misma posición en la misma bici.

---

[Capítulo anterior: Sensores y hardware](02-sensors-dual-protocol.md) | [Siguiente capítulo: Cabina en vivo y pestañas](04-live-cockpit-tabs.md) | [Volver al índice](index.md)
