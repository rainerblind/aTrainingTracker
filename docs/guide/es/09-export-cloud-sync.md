# Capítulo 9: Soberanía de datos, exportación y sincronización en la nube

[Deutsch](../de/09-export-cloud-sync.md) | [English](../en/09-export-cloud-sync.md) | [Español](../es/09-export-cloud-sync.md) | [Français](../fr/09-export-cloud-sync.md) | [Italiano](../it/09-export-cloud-sync.md) | [日本語](../ja/09-export-cloud-sync.md) | [Nederlands](../nl/09-export-cloud-sync.md) | [Polski](../pl/09-export-cloud-sync.md) | [Português](../pt/09-export-cloud-sync.md)

<a id="local-sqlite-data-ownership"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.1 Soberanía local en SQLite al 100 %, código abierto y Free Core

**aTrainingTracker** se basa en privacidad estricta, transparencia open-source (GPLv3) y control digital absoluto:

- **Sin cuenta obligatoria**: No necesitas registrarte, aportar un correo electrónico ni recordar contraseñas.
- **Almacenamiento íntegramente local**: Todas tus sesiones, puntos GPS, calibraciones de sensores y datos de equipamiento permanecen en una base de datos SQLite estándar en tu teléfono.
- **Modelo transparente Free Core y Supporter**: El registro de entrenamientos, los mapas, todos los sensores internos del teléfono (GPS, ATT-Fused, barómetro), 1 sensor externo BLE/ANT+ y la exportación offline (GPX/TCX/FIT) son 100 % gratuitos y sin anuncios. Los planes opcionales *Supporter* («paga lo que quieras») desbloquean sensores externos ilimitados y financian directamente el desarrollo continuo.
- **Importación de entrenamientos previos**: En **Exportar, importar y backup** importas actividades históricas (`.fit`, `.tcx`, `.gpx`, archivos masivos de Strava) así como copias completas `.attbackup` directamente a tu base de datos local.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_backup_sync_tab.png"><img src="../img/09_backup_sync_tab.png" width="240" alt="Resumen de Exportar, importar y backup" /></a>
  <br/><sub><em>Pantalla de copias de seguridad e importación en el menú</em></sub>
</td>
</tr>
</table>

---

<a id="file-formats-fit-tcx-gpx"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.2 Formatos abiertos y exportación sidecar de sensores sin procesar

Tus datos son totalmente portátiles y se pueden exportar desde el diálogo **Exportación**:

- **`.fit` (Flexible and Interoperable Data Transfer)**: Estándar binario de Garmin/Dynastream con telemetría completa de sensores (potencia, cadencia, equilibrio, pulso, dinámica de carrera).
- **`.tcx` (Training Center XML)**: Esquema XML con parciales por vuelta y puntos GPS.
- **`.gpx` (GPS Exchange Format)**: Estándar universal para aplicaciones de mapas y navegadores.
- **`Golden Cheetah JSON`**: Compatibilidad nativa con la suite de escritorio open-source Golden Cheetah.
- **`.csv`**: Exportación tabular de datos brutos para análisis propio en hojas de cálculo o Python.
- **Exportación sidecar sin procesar (`.polar_raw.csv.gz` y `.phone_raw.csv.gz`)**: Los datos brutos de alta frecuencia de Polar PMD (p. ej. IMU a 200 Hz, ECG/RR) y los sensores opcionales del smartphone (IMU, barómetro, GNSS) se comprimen en archivos sidecar aparte sin inflar la base SQLite. En *Ajustes de experto* eliges la retención (*Desactivado*, *7 días*, *30 días*, *Todos*) y exportas los `.polar_raw.csv.gz` directo a Descargas cuando lo necesites.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_fit_export.png"><img src="../img/09_fit_export.png" width="240" alt="Configuración de formatos de exportación" /></a>
  <br/><sub><em>Selección de los formatos de salida activos en Exportación</em></sub>
</td>
</tr>
</table>

---

<a id="cloud-backup-and-strava-sync"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.3 Copias automáticas (Dropbox / Google Drive), Health Connect y Strava

Protege tu historial deportivo frente a pérdidas de dispositivo o cambios de móvil y conecta servicios externos solo cuando tú quieras:

- **Copias de seguridad automáticas en la nube**: Programa respaldos periódicos (p. ej. diarios) directamente en tu almacenamiento personal de **Dropbox** o **Google Drive**.
- **Protección de datos móviles**: Limita las subidas a la nube únicamente a conexiones Wi-Fi activas.
- **Android Health Connect (opcional y local)**: Exporta de forma opcional entrenamientos completados y telemetría a Health Connect, o importa localmente VFC en reposo nocturna, pulso en reposo y sueño para tus tendencias de preparación sin que tus datos salgan del dispositivo.
- **Sincronización con Strava**: Conecta tu cuenta de Strava para subir automáticamente cada sesión al guardarla (con opción de incluir un resumen compacto del tráfico de radar en la descripción de la actividad).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_dropbox_backup.png"><img src="../img/09_dropbox_backup.png" width="240" alt="Configuración de copia en Dropbox" /></a>
  <br/><sub><em>Copia de seguridad automática de la base de datos en Dropbox</em></sub>
</td>
</tr>
</table>

---

[Capítulo anterior: Análisis post-entreno y Períodos](08-workout-aftermath-periods.md) | [Volver al índice](index.md)
