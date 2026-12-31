# Capítulo 4: Cabina en vivo personalizable y pestañas de seguimiento

[Deutsch](../de/04-live-cockpit-tabs.md) | [English](../en/04-live-cockpit-tabs.md) | [Español](../es/04-live-cockpit-tabs.md) | [Français](../fr/04-live-cockpit-tabs.md) | [Italiano](../it/04-live-cockpit-tabs.md) | [日本語](../ja/04-live-cockpit-tabs.md) | [Nederlands](../nl/04-live-cockpit-tabs.md) | [Polski](../pl/04-live-cockpit-tabs.md) | [Português](../pt/04-live-cockpit-tabs.md)

<a id="grid-layout-and-widths"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 4.1 Diseños en cuadrícula y configuración de cabina

La cabina en vivo de **aTrainingTracker** se configura de forma muy sencilla e individual para cada deporte según tus preferencias y tu soporte de manillar:

- **Editor de filas y columnas**:
  - Con los **botones `+` azules** añades nuevas filas o divides cualquier fila en 1, 2, 3 o más casillas de datos paralelas.
  - Con el icono de intercambio (**`⇄`**) cambias de sitio dos casillas con un toque.
  - Con la papelera (**`🗑️`**) eliminas al instante los campos que no necesites.
- **Varias pestañas y módulos configurables**:
  - Crea vistas específicas según tu objetivo (p. ej. *Estándar*, *Mapa*, *Vueltas*, *Foco mapa*).
  - Activa o desactiva por pestaña módulos como las **Indicaciones de giro**, el mapa en vivo, el **Botón de vuelta** o Strava Live Segments.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/04_tab_layout_config.png"><img src="../img/04_tab_layout_config.png" width="240" alt="Configuración de cabina y editor visual" /></a>
  <br/><sub><em>Editor visual de diseño con botones de filas y columnas</em></sub>
</td>
</tr>
</table>

---

<a id="cockpit-visuals-and-tts"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 4.2 Modo AMOLED, barras de zona y atenuación inteligente

Para maximizar la autonomía de la batería en rutas largas sin deslumbramientos:

- **Ahorro de batería AMOLED**: Emplea negro puro (`#000000`) en las casillas durante el entrenamiento, reduciendo el consumo en pantallas OLED.
- **Fondos de casilla y barras por zona**: Tu zona actual de frecuencia cardíaca y potencia puede colorear tanto la barra inferior como el **fondo completo de la casilla** (o barras laterales) con la paleta de 7 zonas (**Z1 verde claro, Z2 verde, Z3 ámbar/naranja, Z4 rojo, Z5 morado, Z6 marrón y Z7 negro / blanco en modo oscuro**), ideal para controlar la intensidad de reojo.
- **Atenuación dinámica de pantalla (*Auto-Dimmer*)**:
  - En modo Automático, la pantalla atenúa el brillo en tramos llanos y constantes para ahorrar batería.
  - En cuanto llega un momento clave —como una rampa exigente, superar umbrales altos de FC o vatios, un giro próximo o el inicio de un segmento—, la pantalla vuelve automáticamente al brillo máximo.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/04_cockpit_tuning.png"><img src="../img/04_cockpit_tuning.png" width="240" alt="Ajustes de pantalla y atenuación automática" /></a>
  <br/><sub><em>Ajustes de modo oscuro AMOLED y atenuación dinámica</em></sub>
</td>
</tr>
</table>

---

<a id="electronic-bike-bell"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 4.3 El timbre electrónico de bicicleta integrado

Avisa a peatones y otros ciclistas de forma clara y amable sin montar un timbre mecánico en el manillar:

- **Sonido armónico de dos tonos**: Genera un timbre cálido y nítido a través del altavoz del teléfono.
- **Siempre accesible**: El llamativo botón naranja del timbre permanece fijo en la parte inferior en todos los estados (*Listo*, *Seguimiento*, *Pausa*).
- **Toque corto o continuo**: Un toque corto emite un único sonido; manteniéndolo pulsado suena de forma continua.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_cockpit_standard.png"><img src="../img/01_cockpit_standard.png" width="240" alt="Timbre electrónico integrado" /></a>
  <br/><sub><em>Botón naranja del timbre en la cabina en vivo</em></sub>
</td>
</tr>
</table>

---

[Capítulo anterior: Equipo y matriz de sensores](03-equipment-sensor-matrix.md) | [Siguiente capítulo: Mapas, rutas y segmentos](05-maps-routes-climbs-segments.md) | [Volver al índice](index.md)
