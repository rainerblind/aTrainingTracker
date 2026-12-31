# Capítulo 5: Mapas, rutas GPX, perfiles de elevación y Strava Live Segments

[Deutsch](../de/05-maps-routes-climbs-segments.md) | [English](../en/05-maps-routes-climbs-segments.md) | [Español](../es/05-maps-routes-climbs-segments.md) | [Français](../fr/05-maps-routes-climbs-segments.md) | [Italiano](../it/05-maps-routes-climbs-segments.md) | [日本語](../ja/05-maps-routes-climbs-segments.md) | [Nederlands](../nl/05-maps-routes-climbs-segments.md) | [Polski](../pl/05-maps-routes-climbs-segments.md) | [Português](../pt/05-maps-routes-climbs-segments.md)

<a id="gpx-import-and-map-navigation"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 5.1 Mapas OpenStreetMap sin conexión, Google Maps y rutas GPX

Navega tus recorridos sobre **Google Maps** o totalmente sin cobertura móvil mediante mapas vectoriales **OpenStreetMap sin conexión**:

- **OpenStreetMap sin conexión y estilos por deporte**:
  - Descarga paquetes regionales `.map` con **sombreado topográfico de relieve (DEM)** directamente en la app para navegar al 100 % sin conexión en montaña.
  - **Ciclismo y gravel (*Cycling & Gravel*)**: Destaca carriles bici, firme asfaltado frente a pistas de tierra y curvas de nivel.
  - **Carrera y senderos (*Running & Trails*)**: Resalta sendas peatonales, caminos forestales y senderos técnicos, con cambio rápido a Google Maps (Mapa, Relieve o Satélite).

- **Importación sencilla de recorridos**:
  - Carga archivos `.gpx` directamente desde Descargas, mensajería o portales (Komoot, Strava, RideWithGPS) en **Rutas**.
  - Selecciona cualquier recorrido importado como ruta activa para tu sesión.
- **Modo seguimiento (*Follow Track*) y navegación**:
  - La ruta planificada se dibuja sobre el mapa mientras tu posición GPS se centra con flecha de rumbo.
  - **Indicaciones de giro (*Turn Prompts*)**: Muestra los próximos giros y cambios de dirección con antelación.
  - **Aviso de desvío (*Tolerancia de desvío de ruta*)**: Si te sales del track, una alerta visual con flecha direccional te guía de vuelta al recorrido.
  - **Regreso seguro**: Funciones como *«Volver al inicio»* o **Llévame a casa** te ayudan a orientarte en todo momento.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/05_map_cockpit.png"><img src="../img/05_map_cockpit.png" width="240" alt="Cabina de mapa y navegación" /></a>
  <br/><sub><em>Cabina de mapa activa con track, perfil de elevación y timbre</em></sub>
</td>
</tr>
</table>

---

<a id="interactive-climb-elevation-profile"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 5.2 Perfil de elevación interactivo y categorías de subida

A lo largo de la ruta seleccionada, **aTrainingTracker** analiza el relieve por adelantado:

- **Perfil altimétrico dinámico**: Visualiza las subidas y bajadas pendientes respecto a la distancia total restante.
- **Código de colores por pendiente**: Los tramos suaves aparecen en verde, las pendientes moderadas en amarillo y las rampas duras en naranja y rojo intenso.
- **Categorías oficiales de montaña**: En los segmentos sincronizados de Strava se importan y marcan automáticamente las categorías ciclistas oficiales (*CAT 4*, *CAT 3*, *CAT 2*, *CAT 1*, *HC*) sobre el perfil.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/05_gpx_routes.png"><img src="../img/05_gpx_routes.png" width="240" alt="Rutas GPX y perfiles de elevación" /></a>
  <br/><sub><em>Resumen de rutas con perfil de elevación por colores</em></sub>
</td>
</tr>
</table>

---

<a id="strava-live-segments"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 5.3 Strava Live Segments en tiempo real

Compite en ruta contra tus propios récords y rivales locales en tiempo real:

- **Aviso automático de proximidad**: Al acercarte a un segmento destacado de Strava, **aTrainingTracker** despliega automáticamente el panel en vivo en la parte inferior (*«Aproximándose»*).
- **Comparativa en vivo**: Sigue segundo a segundo y metro a metro tu ventaja o desventaja frente a tu récord personal (*PR*), el mejor tiempo absoluto (*KOM/QOM*) o tu tiempo objetivo.
- **Perfil del segmento**: Una vista interactiva muestra la distancia restante y la pendiente hasta la línea de meta del segmento.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/05_live_segments.png"><img src="../img/05_live_segments.png" width="240" alt="Strava Live Segments" /></a>
  <br/><sub><em>Vista previa de segmento en vivo con cuenta atrás y altimetría</em></sub>
</td>
</tr>
</table>

---

[Capítulo anterior: Cabina en vivo y pestañas](04-live-cockpit-tabs.md) | [Siguiente capítulo: Rutas favoritas y agrupación](06-automatic-route-clustering.md) | [Volver al índice](index.md)
