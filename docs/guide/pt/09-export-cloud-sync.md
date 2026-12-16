# Capítulo 9: Soberania dos dados, exportação e sincronização na nuvem

[Deutsch](../de/09-export-cloud-sync.md) | [English](../en/09-export-cloud-sync.md) | [Español](../es/09-export-cloud-sync.md) | [Français](../fr/09-export-cloud-sync.md) | [Italiano](../it/09-export-cloud-sync.md) | [日本語](../ja/09-export-cloud-sync.md) | [Nederlands](../nl/09-export-cloud-sync.md) | [Polski](../pl/09-export-cloud-sync.md) | [Português](../pt/09-export-cloud-sync.md)

<a id="local-sqlite-data-ownership"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.1 Soberania local em SQLite a 100 %, Open Source e Free Core

O **aTrainingTracker** assenta em privacidade rigorosa, transparência open-source (GPLv3) e total autodeterminação digital:

- **Sem conta obrigatória**: Não precisas de registar conta, fornecer e-mail nem memorizar palavras-passe.
- **Armazenamento totalmente local**: Todos os treinos, pontos de rota, calibrações de sensores e dados de equipamento ficam guardados numa base de dados SQLite padrão no teu smartphone.
- **Modelo transparente Free Core e Supporter**: A gravação de treinos, os mapas, todos os sensores internos do telemóvel (GPS, ATT-Fused, barómetro), 1 sensor externo BLE/ANT+ e as exportações offline (GPX/TCX/FIT) são 100 % gratuitos e sem anúncios. Planos opcionais *Supporter* («paga o que quiseres») desbloqueiam sensores externos ilimitados e financiam diretamente a evolução da app.
- **Importação de treinos existentes**: Em **Exportar, importar e backup** importas atividades históricas (`.fit`, `.tcx`, `.gpx`, arquivos em massa do Strava) e backups completos `.attbackup` diretamente para a tua base de dados local.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_backup_sync_tab.png"><img src="../img/09_backup_sync_tab.png" width="240" alt="Visão geral Exportar, importar e backup" /></a>
  <br/><sub><em>Ecrã Exportar, importar e backup no menu</em></sub>
</td>
</tr>
</table>

---

<a id="file-formats-fit-tcx-gpx"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.2 Formatos abertos e exportação sidecar bruta Polar

Os teus dados mantêm-se sempre portáteis através da janela **Exportação**:

- **`.fit` (Flexible and Interoperable Data Transfer)**: Formato binário padrão Garmin/Dynastream com telemetria completa dos sensores (potência, cadência, equilíbrio, frequência cardíaca, dinâmica de corrida).
- **`.tcx` (Training Center XML)**: Formato XML com parciais de volta e pontos GPS.
- **`.gpx` (GPS Exchange Format)**: Norma universal para serviços de mapas e dispositivos de navegação.
- **`Golden Cheetah JSON`**: Compatibilidade direta com o software open-source Golden Cheetah.
- **`.csv`**: Exportação tabular em bruto para análises personalizadas em folhas de cálculo ou Python.
- **Exportação sidecar bruta (`.polar_raw.csv.gz` e `.phone_raw.csv.gz`)**: Dados em bruto de alta frequência Polar PMD (ex. IMU 200 Hz, ECG/RR) e sensores brutos opcionais do telemóvel (IMU, barómetro, GNSS) são comprimidos em ficheiros sidecar separados sem sobrecarregar a base SQLite. Em *Configurações de especialista* escolhes a retenção (*Desativado*, *7 dias*, *30 dias*, *Guardar tudo*) e exportas os ficheiros `.polar_raw.csv.gz` diretamente para Transferências quando necessário.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_fit_export.png"><img src="../img/09_fit_export.png" width="240" alt="Definições de formatos de exportação" /></a>
  <br/><sub><em>Seleção dos formatos de saída ativos no diálogo Exportação</em></sub>
</td>
</tr>
</table>

---

<a id="cloud-backup-and-strava-sync"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.3 Backups automáticos (Dropbox / Google Drive), Health Connect e Strava

Protege o teu histórico de treinos contra perda de dispositivo e liga serviços externos apenas nos teus termos:

- **Backups automáticos na nuvem**: Configura backups periódicos (ex. diários) diretamente para o teu armazenamento pessoal no **Dropbox** ou **Google Drive**.
- **Proteção de dados móveis**: Restringe carregamentos na nuvem apenas a ligações Wi-Fi ativas.
- **Android Health Connect (opcional e local)**: Exporta opcionalmente treinos concluídos e telemetria para o Health Connect ou importa localmente VFC noturna em repouso, FC em repouso e sono para tendências de prontidão — os dados nunca saem do dispositivo.
- **Sincronização com o Strava**: Liga a tua conta Strava para enviar treinos automaticamente após guardar (com opção de incluir um resumo compacto do tráfego do radar na descrição da atividade).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_dropbox_backup.png"><img src="../img/09_dropbox_backup.png" width="240" alt="Configuração de backup no Dropbox" /></a>
  <br/><sub><em>Backup automático da base de dados para o Dropbox</em></sub>
</td>
</tr>
</table>

---

[Capítulo anterior: Análise pós-treino e Períodos](08-workout-aftermath-periods.md) | [Voltar ao índice](index.md)
