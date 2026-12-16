# Capítulo 7: Fisiología, zonas de entrenamiento y análisis de rendimiento

[Deutsch](../de/07-physiology-training-zones.md) | [English](../en/07-physiology-training-zones.md) | [Español](../es/07-physiology-training-zones.md) | [Français](../fr/07-physiology-training-zones.md) | [Italiano](../it/07-physiology-training-zones.md) | [日本語](../ja/07-physiology-training-zones.md) | [Nederlands](../nl/07-physiology-training-zones.md) | [Polski](../pl/07-physiology-training-zones.md) | [Português](../pt/07-physiology-training-zones.md)

<a id="training-zones-and-power-models"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.1 Modelo de potencia Coggan de 7 zonas, FTP, CP y W'

Una planificación científica del entrenamiento requiere umbrales fisiológicos precisos. En **Perfil y zonas** (dentro de **Forma y fisiología**) ajustas tus zonas de potencia y frecuencia cardíaca:

- **Potencia umbral funcional (FTP)**: Base para las 7 zonas de potencia de Coggan (desde *Z1 Recuperación* pasando por *Z4 Umbral* hasta *Z6/Z7 Capacidad anaeróbica*).
- **Potencia crítica (CP) y capacidad de trabajo anaeróbica (W')**:
  - `CP`: Tu límite de potencia aeróbica sostenible en vatios.
  - `W'`: Tu reserva energética anaeróbica finita por encima de CP en kilojulios (kJ).
  - **Estimador de 2 puntos CP y W' integrado**: Introduce dos esfuerzos máximos (all-out) para calcular CP y W' algebraicamente.
- **Zonas de frecuencia cardíaca**: Cálculo automático según Karvonen teniendo en cuenta tu pulso en reposo y máximo.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_training_zones.png"><img src="../img/07_training_zones.png" width="240" alt="Modelo de potencia Coggan de 7 zonas" /></a>
  <br/><sub><em>Configuración de zonas de potencia Coggan en Perfil y zonas</em></sub>
</td>
</tr>
</table>

---

<a id="scientific-telemetry-metrics"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.2 Métricas científicas de rendimiento e histogramas de zonas

Durante y después de cada sesión, **aTrainingTracker** calcula métricas fisiológicas avanzadas e histogramas de distribución detallados:

- **Potencia ponderada ($\text{WP}$)**: Potencia ponderada que refleja con realismo el coste fisiológico de esfuerzos variables (arrancadas, subidas, bajadas).
- **Intensidad relativa ($\text{RI}$)**: Relación entre WP y tu FTP actual ($\text{RI} = \text{WP} / \text{FTP}$).
- **Carga de entrenamiento ($\text{Load}$)**: Medida de la dosis fisiológica total de la sesión:
  $$\text{Load} = \frac{t \times \text{WP} \times \text{RI}}{\text{FTP} \times 3600} \times 100$$
- **Batería anaeróbica Skiba ($W'_{\text{bal}}$)**: Muestra en tiempo real cuántos kilojulios quedan disponibles en tu reserva anaeróbica y cómo se recarga al rodar por debajo de CP.
- **Factor de eficiencia ($\text{EF}$) y desacoplamiento aeróbico ($\text{Pw:Hr}$)**: Relación entre potencia y pulso. Una deriva $\text{Pw:Hr} > 5\%$ indica fatiga cardiovascular.
- **Histogramas de potencia y frecuencia cardíaca**: En la pestaña **Zonas** alternas entre *Barra*, *Columnas* e *Histograma* de alta resolución para ver la distribución exacta de tiempo por intensidad.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_power_distribution.png"><img src="../img/07_power_distribution.png" width="240" alt="Distribución de potencia y frecuencia cardíaca" /></a>
  <br/><sub><em>Histogramas de frecuencia cardíaca y potencia en la pestaña Zonas</em></sub>
</td>
</tr>
</table>

---

<a id="performance-management-chart"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.3 Carga de entrenamiento y estado (Training Load & Form)

El módulo integrado **Carga de entrenamiento y estado** visualiza tu evolución física a largo plazo según el modelo impulso-respuesta de Banister:

- **Forma física (42d)**: Carga de entrenamiento suavizada exponencialmente durante los últimos 42 días (curva azul).
- **Fatiga (7d)**: Carga aguda acumulada en los últimos 7 días (curva rosa).
- **Estado (Equilibrio)**: Diferencia entre forma física y fatiga ($\text{Form} = \text{Fitness} - \text{Fatigue}$, curva naranja). Valores positivos indican puesta a punto óptima para competir.
- **Ratio de carga (ACWR)** y **tasa de incremento semanal**: Te protegen frente al sobreentrenamiento y guían el afinamiento previo a tus objetivos.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_telemetry_charts.png"><img src="../img/07_telemetry_charts.png" width="240" alt="Carga de entrenamiento y estado" /></a>
  <br/><sub><em>Curvas de carga de entrenamiento (Forma física, Fatiga, Estado)</em></sub>
</td>
</tr>
</table>

---

<a id="hrv-dfa-a1-readiness"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.4 VFC (HRV), DFA α1 en vivo y preparación matutina

Desde la versión 5.0.0, **aTrainingTracker** incluye una suite completa de variabilidad de la frecuencia cardíaca para el control del umbral aeróbico y la recuperación diaria:

- **Transmisión de intervalos RR latido a latido**: Se recomienda una banda pectoral ECG sin suavizado interno (p. ej. *Polar H10*, *Polar H9*, *Garmin HRM-Dual / Pro / Pro Plus*). La app detecta automáticamente sensores con suavizado por firmware y te advierte ante datos RR alterados.
- **Casillas en vivo (`DFA α1`, `rMSSD`, `SDNN`, `Art. %`)**:
  - **DFA α1** se calcula en una ventana móvil de 2 minutos (actualizada cada 5 s) y **rMSSD** sobre 60 segundos.
  - La **barra de 3 zonas** muestra tu carga autonómica al instante: **Base Aeróbica > 0,75** (verde, Zona 2), **Transición de Umbral 0,50–0,75** (naranja, Zona 3) y **Alta Intensidad / Anaeróbico < 0,50** (rojo, Zona 4).
  - Un filtro configurable de artefactos (predeterminado `5,0 %`, ajustable `3,0 %–5,0 %`) descarta automáticamente ventanas con ruido.
- **Pestaña VFC (DFA α1) y prueba de umbral guiada**:
  - En **Perfil y zonas → VFC (DFA α1)** personalizas tus umbrales `T1` (predeterminado `0,75`) y `T2` (`0,50`) y la visualización en cabina.
  - Toca **Iniciar prueba de umbral guiada** para ejecutar una **Prueba de escalones progresivos** (escalones de 3 o 4 minutos) o una **Prueba de rampa continua** (ajustada por MRT) en ciclismo (vatios) o carrera (ritmo). Cuando DFA α1 cae por debajo de `0,45` durante 60 s, la app determina `HRVT1` y `HRVT2` de forma submáxima sin llegar al agotamiento.
- **Chequeo matutino de VFC y Health Connect**:
  - Mide 60 s o 120 s en reposo al despertar (banda ECG o PPI óptico de *Polar Verity Sense* en su línea base óptica separada, con extensión automática si hay artefactos de movimiento) y combínalo con **Sueño y bienestar matutino** (duración del sueño, calidad, energía, estado muscular y etiquetas de contexto).
  - En **Tendencia de preparación VFC** comparas tu media móvil de 7 días frente a tu corredor SWC de 60 días. De forma opcional, la app importa localmente VFC nocturna, pulso en reposo y sueño desde **Android Health Connect**.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_hrv_dfa_a1.png"><img src="../img/07_hrv_dfa_a1.png" width="240" alt="Zonas VFC (DFA α1) y prueba de umbral" /></a>
  <br/><sub><em>Pestaña VFC (DFA α1) en Perfil y zonas con barra de 3 zonas y prueba guiada</em></sub>
</td>
</tr>
</table>

---

[Capítulo anterior: Rutas favoritas](06-automatic-route-clustering.md) | [Siguiente capítulo: Análisis post-entreno y Períodos](08-workout-aftermath-periods.md) | [Volver al índice](index.md)
