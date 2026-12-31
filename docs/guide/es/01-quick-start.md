# Capítulo 1: Inicio rápido y primer entrenamiento

[Deutsch](../de/01-quick-start.md) | [English](../en/01-quick-start.md) | [Español](../es/01-quick-start.md) | [Français](../fr/01-quick-start.md) | [Italiano](../it/01-quick-start.md) | [日本語](../ja/01-quick-start.md) | [Nederlands](../nl/01-quick-start.md) | [Polski](../pl/01-quick-start.md) | [Português](../pt/01-quick-start.md)

<a id="quick-start-overview"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.1 La pestaña Inicio y selección de deporte

Al abrir **aTrainingTracker**, empiezas directamente en la pestaña **Inicio**: puedes pulsar Play al instante solo con tu teléfono o vincular sensores desde tus primeros rodajes hasta un maratón o un Ironman:

- **Barra de estado de sensores (arriba)**: Te muestra de un vistazo qué fuentes internas y externas están activas (tiempo de entrenamiento, GPS, altitud, almacenamiento y, en cuanto se conecten, velocidad, cadencia, frecuencia cardíaca y potencia).
- **Ubicaciones favoritas**: Si empiezas un entrenamiento en un punto de referencia guardado (p. ej. *«Casa detectado»*), la aplicación calibra automáticamente el altímetro barométrico con la elevación exacta almacenada.
- **Búsqueda de sensores (`Buscar`)**: Si ya tienes sensores ANT+ o Bluetooth LE vinculados, la app los busca automáticamente al abrirse. Con **Buscar** puedes iniciar un nuevo escaneo en cualquier momento.
- **Iniciar entrenamiento**: Un toque en el gran botón azul **Play** inicia tu sesión.
  - *Flujo de permisos:* En el primer inicio, la aplicación solicita paso a paso los permisos necesarios: **Ubicación** (para GPS), **Notificaciones** (para el estado en curso), **Dispositivos cercanos / Bluetooth** (si usas sensores BLE), **Ubicación en segundo plano («Permitir siempre»)** y la exención de **Optimización de batería** para que Android no interrumpa rutas largas con la pantalla apagada.
- **Tipos de deporte (`Carrera`, `Bici`, `Otro`)**: Mientras solo estén activos el GPS o una banda cardíaca, el deporte queda en *Otro*. En cuanto se conecta un sensor de ciclismo (velocidad, cadencia o potenciómetro), la app cambia automáticamente a **Bici**; con un sensor de carrera cambia a **Carrera**. También puedes tocar cualquier deporte manualmente cuando quieras.
- **Seleccionar ruta (abajo)**: Carga de forma opcional una ruta GPX desde tus archivos o historial para navegar con mapa y perfil de elevación.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_control_tracking.png"><img src="../img/01_control_tracking.png" width="240" alt="Pestaña Inicio y selección de deporte" /></a>
  <br/><sub><em>La pestaña Inicio antes de comenzar el entrenamiento</em></sub>
</td>
</tr>
</table>

---

<a id="live-cockpit-overview"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.2 Cabina en vivo e inicio directo

Desliza hacia la izquierda (o toca **Estándar**, **Potencia**, **Mapa** o **Vueltas** en la barra superior) para entrar en las vistas de telemetría en tiempo real:

- **Casillas claras con minigráficos en vivo**: Muestra tiempo activo, distancia, hora, velocidad, cadencia, frecuencia cardíaca y potencia, cada una con una curva de evolución de 5 minutos (*sparkline*) y barra indicadora de zona en color.
- **Inicio directo desde la cabina**: Si entras en la cabina antes de empezar a grabar, un banner compacto **No iniciado** con botón **Empezar** te permite iniciar el registro directamente sin volver a la pestaña *Inicio*.
- **Superposición de radar, luz trasera y timbre**: Un panel lateral opcional muestra los vehículos que se acercan por detrás. En la parte inferior tienes siempre a mano el **botón rápido de luz trasera del radar** (cuando hay un radar compatible conectado) y el botón naranja del **timbre** (un toque corto para un timbre único; mantén pulsado para que suene de forma continua).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_cockpit_standard.png"><img src="../img/01_cockpit_standard.png" width="240" alt="Cabina en vivo estándar" /></a>
  <br/><sub><em>Cabina en vivo activa con barras de zona, gráficos, radar y timbre</em></sub>
</td>
</tr>
</table>

---

<a id="starting-and-pausing-workouts"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.3 Pausa automática, pausa manual y detención

Durante la sesión, **aTrainingTracker** gestiona automáticamente tus paradas en semáforos y descansos:

- **Pausa automática (`Pausa automática`)**: En cuanto te detienes y tu velocidad cae por debajo del umbral configurado, la app activa **Pausa automática** y detiene el tiempo activo. Aparece un banner amarillo en la cabina; si quieres seguir grabando en parado, toca **Reanudar ahora**.
- **Pausar manualmente**: Para detener el registro por tu cuenta, ve a la primera pestaña de la izquierda (llamada **Seguimiento** durante la actividad) y toca el gran icono de **Pausa**.
- **Reanudar o detener (`Detener`)**: En pausa, la primera pestaña pasa a llamarse **Pausa** y muestra dos grandes botones juntos:
  - **Reanudar (Play)**: Continúa la grabación del entrenamiento.
  - **Detener (Cuadrado)**: Finaliza la sesión, guarda el entrenamiento al instante en la base de datos SQLite local e inicia la exportación automática configurada.
- **Estado de sensores y segmentos en vivo**: Incluso durante una pausa, la pestaña *Pausa* muestra de un vistazo tus sensores conectados y la altitud calibrada; en marcha, los Strava Live Segments también aparecen automáticamente en la cabina (consulta el Capítulo 5.3).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_auto_paused.png"><img src="../img/01_auto_paused.png" width="240" alt="Pausa automática y segmento en vivo" /></a>
  <br/><sub><em>Banner de Pausa automática y vista previa de segmento en vivo</em></sub>
</td>
</tr>
</table>

---

[Siguiente capítulo: Sensores y hardware](02-sensors-dual-protocol.md) | [Volver al índice](index.md)
