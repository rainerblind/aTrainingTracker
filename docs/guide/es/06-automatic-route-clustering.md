# Capítulo 6: Rutas favoritas y agrupación automática

[Deutsch](../de/06-automatic-route-clustering.md) | [English](../en/06-automatic-route-clustering.md) | [Español](../es/06-automatic-route-clustering.md) | [Français](../fr/06-automatic-route-clustering.md) | [Italiano](../it/06-automatic-route-clustering.md) | [日本語](../ja/06-automatic-route-clustering.md) | [Nederlands](../nl/06-automatic-route-clustering.md) | [Polski](../pl/06-automatic-route-clustering.md) | [Português](../pt/06-automatic-route-clustering.md)

<a id="automatic-clustering-engine"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 6.1 Motor de reconocimiento automático de recorridos

La mayoría de deportistas tienen circuitos habituales, trayectos diarios al trabajo o vueltas estándar. **aTrainingTracker** detecta y organiza estos patrones de forma autónoma:

- **Agrupación espacial autónoma**: Al guardar un entrenamiento, un algoritmo de coincidencia espacial compara tu track GPS con tu historial previo.
- **Rutas favoritas con mapas de 175×120 dp**: Cuando se repiten recorridos similares, la app los agrupa automáticamente en **Rutas favoritas**, presentados con **vistas previas de mapa ampliadas de 175×120 dp**, mejor tiempo, distancia y contador de repeticiones.
- **Nombrado automático con numeración secuencial**:
  - Nombra una ruta favorita una sola vez (p. ej. *«bike2work Vaihingen»* o *«Schönbuch-Hausrunde»*) y cada futura sesión en ese recorrido heredará el mismo nombre.
  - Contadores consecutivos (p. ej. *«bike2work Vaihingen #46»*) y hitos destacados celebran tu constancia deportiva.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/06_cluster_expanded.png"><img src="../img/06_cluster_expanded.png" width="240" alt="Resumen de Rutas favoritas" /></a>
  <br/><sub><em>Lista de Rutas favoritas con miniaturas 175×120 dp y mejores tiempos</em></sub>
</td>
</tr>
</table>

---

<a id="cluster-map-and-history"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 6.2 Detalle del clúster y evolución del rendimiento

Al tocar cualquier ruta favorita se abre un análisis histórico completo:

- **Evolución del rendimiento (Duración vs. Ritmo)**: Compara tus tiempos y velocidades a lo largo de todas las repeticiones de esa misma vuelta.
- **Detección automática de valores atípicos**: Salidas alteradas por paradas largas, recados o pinchazos se etiquetan automáticamente como **Atípico** para no distorsionar tus promedios de referencia.
- **Estadísticas acumuladas y superposición de tracks**: Consulta mejor tiempo, promedio, distancia total y desnivel acumulado mientras todos los trazados se dibujan superpuestos sobre el mapa.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/06_cluster_heatmap.png"><img src="../img/06_cluster_heatmap.png" width="240" alt="Detalle del clúster y mapa de calor" /></a>
  <br/><sub><em>Curva de rendimiento con valores atípicos y mapa de trazados</em></sub>
</td>
</tr>
</table>

---

[Capítulo anterior: Mapas, rutas y segmentos](05-maps-routes-climbs-segments.md) | [Siguiente capítulo: Fisiología y zonas](07-physiology-training-zones.md) | [Volver al índice](index.md)
