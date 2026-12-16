# Capítulo 8: Análisis post-entreno, Períodos 2.0 y estadísticas anuales

[Deutsch](../de/08-workout-aftermath-periods.md) | [English](../en/08-workout-aftermath-periods.md) | [Español](../es/08-workout-aftermath-periods.md) | [Français](../fr/08-workout-aftermath-periods.md) | [Italiano](../it/08-workout-aftermath-periods.md) | [日本語](../ja/08-workout-aftermath-periods.md) | [Nederlands](../nl/08-workout-aftermath-periods.md) | [Polski](../pl/08-workout-aftermath-periods.md) | [Português](../pt/08-workout-aftermath-periods.md)

<a id="workout-inspection-and-charts"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.1 Análisis post-entreno detallado, acciones de cabecera y tráfico de radar

Tras finalizar y guardar un entrenamiento, se abre el desglose completo en pestañas configurables (**Resumen**, **Mapa y gráficos**, **Zonas**, además de *Curva de potencia* y *Pausas* cuando hay datos):

- **Iconos de acción unificados en cabecera**: Arriba a la derecha, una línea divisoria separa la configuración global de visualización (**`[Tune]`** – *Diseño y pestañas (todos los entrenamientos)*) de las acciones de la sesión actual (**`[⇄]`** *Cambiar ruta favorita*, **`[Edit]`** *Editar este entrenamiento*, **`[Share]`** *Compartir este entrenamiento*).
- **Resumen y métricas clave**: Tiempo activo/total, distancia, desnivel, WP/RI/Load/VI, EF y Pw:Hr, batería W', equipamiento y notas de un vistazo.
- **Resumen de tráfico del radar (`RadarTrafficSummaryCard`)**: En salidas con radar trasero, una tarjeta dedicada resume vehículos adelantados, densidad (*veh/km* y *veh/h*), velocidad máxima y de aproximación, adelantamientos de alto riesgo y, en radares V2, separación lateral mínima, adelantamientos cercanos y porcentaje de vehículos pesados, con marcadores en el mapa.
- **Suavizado ERTS posentrenamiento**: Activado en *Ajustes de experto → Sensores y GPS*, aplica automáticamente tras guardar un suavizado bidireccional **Extended Rauch-Tung-Striebel (ERTS)** a la trayectoria GPS y al perfil de altitud para eliminar ruido sin desfase temporal.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_workout_detail.png"><img src="../img/08_workout_detail.png" width="240" alt="Resumen del entrenamiento con acciones de cabecera y tráfico de radar" /></a>
  <br/><sub><em>Pestaña Resumen con iconos unificados, métricas clave y Resumen de tráfico del radar</em></sub>
</td>
</tr>
</table>

---

<a id="hrv-and-swim-aftermath"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.2 Análisis DFA α1 y retrospectiva de natación

Para entrenamientos grabados con banda pectoral HRV o en piscina, **aTrainingTracker** ofrece tarjetas analíticas especializadas:

- **Gráfico DFA α1 de 3 zonas (eje Y invertido)**: En la pila de gráficos, **DFA α1** se representa en `[0,2 – 1,4]` con bandas de color (verde/naranja/rojo) y **eje Y invertido** para que una mayor carga fisiológica (menor α1) suba visualmente igual que la frecuencia cardíaca y la potencia.
- **Gráfico de dispersión DFA α1 y estimación de umbrales**: La tarjeta **Dinámica de umbrales aeróbicos DFA α1** relaciona α1 con pulso, potencia o ritmo mediante regresión lineal y líneas de cruce `T1`/`T2`, junto con estimaciones **HRVT1 / HRVT2** validadas por confianza y **Durabilidad autonómica** (deriva de DFA α1 entre el inicio y el tramo final).
- **Retrospectiva de natación (`SwimmingSection` y `SwimWorkoutAdjustCard`)**:
  - Activa el deporte *Natación* y tu longitud de piscina predeterminada (`25 m`, `50 m`, `25 yd` o *Personalizado*) en *Ajustes de experto → Natación y piscina*.
  - Después de una sesión en piscina (p. ej. sincronizada desde *Polar Verity Sense*), usa la tarjeta **Ajustes de natación** dentro de los detalles del entrenamiento para cambiar el largo de piscina o corregir el número de largos con **`+`/`-`**, recalculando al instante la distancia total y el ritmo de nado.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_hrv_dfa_aftermath.png"><img src="../img/08_hrv_dfa_aftermath.png" width="240" alt="Gráfico DFA α1 con eje Y invertido y dispersión" /></a>
  <br/><sub><em>Serie temporal DFA α1 de 3 zonas (eje Y invertido) y diagrama de umbrales</em></sub>
</td>
</tr>
</table>

---

<a id="periods-two-point-zero"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.3 Períodos 2.0: vistas por semanas, meses y años

Para analizar tus ciclos de entrenamiento y volumen estacional a lo largo de semanas y meses:

- **Agregación de calendario**: Cambia de forma fluida entre las pestañas *Días*, *Semanas*, *Meses* y *Años* en **Períodos**.
- **Tarjetas semanales y mensuales**:
  - Muestran totales de duración, distancia y desnivel acumulado junto con barras diarias.
  - La sesión más larga del período se destaca con vista previa del mapa y sus datos principales.
- **Filtro por deporte**: Filtra por ciclismo, carrera u otros deportes para aislar el volumen de cada disciplina.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_periods_screen.png"><img src="../img/08_periods_screen.png" width="240" alt="Vista semanal de Períodos 2.0" /></a>
  <br/><sub><em>Vista semanal con gráfico de barras diarias y mapa de ruta</em></sub>
</td>
</tr>
</table>

---

<a id="yearly-activity-grid"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.4 Cuadrícula de actividad anual (*Actividad anual*)

En la vista anual, la cuadrícula de **Actividad anual** muestra cada día del año calendario de un solo vistazo:

- **Código de colores por deporte**:
  - Cada casilla se colorea según tu disciplina principal del día: **Azul** para ciclismo, **Naranja** para carrera y **Turquesa** para otras actividades.
- **4 niveles de intensidad por cuartiles**:
  - La saturación del color refleja la carga diaria (desde pastel suave hasta tono intenso).
- **Motivación continua**: Refuerza tu regularidad y hace visibles de inmediato tus semanas de carga y períodos de descanso.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_yearly_activity_grid.png"><img src="../img/08_yearly_activity_grid.png" width="240" alt="Cuadrícula de actividad anual" /></a>
  <br/><sub><em>Cuadrícula anual con código de colores por deporte en 4 niveles</em></sub>
</td>
</tr>
</table>

---

[Capítulo anterior: Fisiología y zonas](07-physiology-training-zones.md) | [Siguiente capítulo: Soberanía de datos y exportación](09-export-cloud-sync.md) | [Volver al índice](index.md)
