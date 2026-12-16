# Capítulo 7: Fisiologia, zonas de treino e análise de desempenho

[Deutsch](../de/07-physiology-training-zones.md) | [English](../en/07-physiology-training-zones.md) | [Español](../es/07-physiology-training-zones.md) | [Français](../fr/07-physiology-training-zones.md) | [Italiano](../it/07-physiology-training-zones.md) | [日本語](../ja/07-physiology-training-zones.md) | [Nederlands](../nl/07-physiology-training-zones.md) | [Polski](../pl/07-physiology-training-zones.md) | [Português](../pt/07-physiology-training-zones.md)

<a id="training-zones-and-power-models"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.1 Modelo de potência Coggan de 7 zonas, FTP, CP e W'

Uma gestão científica do treino exige limiares fisiológicos rigorosos. Em **Perfil e zonas** (dentro de **Forma e fisiologia**) personalizas as tuas zonas de potência e frequência cardíaca:

- **Potência de limiar funcional (FTP)**: Base para as 7 zonas de Coggan (de *Z1 Recuperação* passando por *Z4 Limiar* até *Z6/Z7 Capacidade anaeróbica*).
- **Potência crítica (CP) e capacidade de trabalho anaeróbica (W')**:
  - `CP`: Limite de potência aeróbica sustentável em watts.
  - `W'`: A tua reserva energética anaeróbica finita acima de CP em kilojoules (kJ).
  - **Estimador de 2 pontos CP e W' integrado**: Introduz dois esforços máximos (all-out) para calcular CP e W' algebricamente.
- **Zonas de frequência cardíaca**: Cálculo automático segundo Karvonen considerando a tua frequência cardíaca de repouso e máxima.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_training_zones.png"><img src="../img/07_training_zones.png" width="240" alt="Modelo de potência Coggan de 7 zonas" /></a>
  <br/><sub><em>Configuração das zonas de potência Coggan em Perfil e zonas</em></sub>
</td>
</tr>
</table>

---

<a id="scientific-telemetry-metrics"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.2 Métricas científicas e histogramas de zonas

Durante e após os treinos, o **aTrainingTracker** calcula métricas de fisiologia desportiva avançadas e histogramas detalhados:

- **Potência ponderada ($\text{WP}$)**: Potência ponderada que reflete com realismo o desgaste fisiológico de esforços irregulares (arranques, subidas, descidas).
- **Intensidade relativa ($\text{RI}$)**: Relação entre WP e o teu FTP atual ($\text{RI} = \text{WP} / \text{FTP}$).
- **Carga de treino ($\text{Load}$)**: Medida da dose fisiológica total da sessão:
  $$\text{Load} = \frac{t \times \text{WP} \times \text{RI}}{\text{FTP} \times 3600} \times 100$$
- **Bateria anaeróbica Skiba ($W'_{\text{bal}}$)**: Mostra em tempo real quantos kilojoules da tua reserva anaeróbica continuam disponíveis e como recarrega abaixo de CP.
- **Fator de eficiência ($\text{EF}$) e desacoplamento aeróbico ($\text{Pw:Hr}$)**: Relação entre potência e frequência cardíaca. Uma deriva $\text{Pw:Hr} > 5\%$ sinaliza fadiga cardiovascular.
- **Histogramas de potência e FC**: No separador **Zonas** alternas entre *Barra*, *Colunas* e *Histograma* detalhado para analisar a distribuição exata de tempo por zona.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_power_distribution.png"><img src="../img/07_power_distribution.png" width="240" alt="Distribuição de potência e frequência cardíaca" /></a>
  <br/><sub><em>Histogramas de frequência cardíaca e potência no separador Zonas</em></sub>
</td>
</tr>
</table>

---

<a id="performance-management-chart"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.3 Carga de treino e forma (Training Load & Form)

O módulo integrado **Carga de treino e forma** modela a tua evolução atlética a longo prazo segundo o modelo impulso-resposta de Banister:

- **Condição (42d)**: Carga de treino suavizada exponencialmente nos últimos 42 dias (curva azul).
- **Fadiga (7d)**: Fadiga aguda acumulada nos últimos 7 dias (curva cor-de-rosa).
- **Forma (equilíbrio)**: Diferença entre condição e fadiga ($\text{Form} = \text{Fitness} - \text{Fatigue}$, curva laranja). Valores positivos indicam ótima prontidão competitiva.
- **Rácio de carga (ACWR)** e **taxa de aumento semanal**: Protegem contra o sobretreino e orientam o afinamento para os teus objetivos.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_telemetry_charts.png"><img src="../img/07_telemetry_charts.png" width="240" alt="Carga de treino e forma" /></a>
  <br/><sub><em>Curvas de evolução de Condição, Fadiga e Forma</em></sub>
</td>
</tr>
</table>

---

<a id="hrv-dfa-a1-readiness"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.4 VFC (HRV), DFA α1 ao vivo e prontidão matinal

Desde a versão 5.0.0, o **aTrainingTracker** inclui um conjunto completo de variabilidade da frequência cardíaca para controlo do limiar aeróbico e recuperação diária:

- **Transmissão de intervalos RR batimento a batimento**: Recomenda-se uma cinta peitoral ECG sem suavização interna (ex. *Polar H10*, *Polar H9*, *Garmin HRM-Dual / Pro / Pro Plus*). Sensores com suavização de firmware são detetados automaticamente com aviso.
- **Blocos ao vivo (`DFA α1`, `rMSSD`, `SDNN`, `Art. %`)**:
  - **DFA α1** é calculado numa janela deslizante de 2 minutos (atualizada a cada 5 s) e **rMSSD** sobre 60 segundos.
  - A **barra de 3 zonas** mostra de imediato a carga autonómica: **Base Aeróbica > 0,75** (verde, Zona 2), **Transição de Limiar 0,50–0,75** (laranja, Zona 3) e **Alta Intensidade / Anaeróbico < 0,50** (vermelho, Zona 4).
  - O limite de artefactos configurável (padrão `5,0 %`, ajustável `3,0 %–5,0 %`) filtra automaticamente janelas ruidosas.
- **Separador VFC (DFA α1) e teste de limiar guiado**:
  - Em **Perfil e zonas → VFC (DFA α1)** personalizas os teus limiares `T1` (`0,75`) e `T2` (`0,50`) e o estilo dos indicadores.
  - Toca em **Iniciar teste de limiar guiado** para executar um **Teste de degraus progressivos** (degraus de 3 ou 4 minutos) ou um **Teste de rampa contínua** (ajustado por MRT) para Ciclismo (watts) ou Corrida (ritmo). Assim que DFA α1 desce abaixo de `0,45` durante 60 s, `HRVT1` e `HRVT2` são determinados sem chegar à exaustão.
- **Registo matinal de VFC e Health Connect**:
  - Mede 60 s ou 120 s em repouso ao acordar (cinta ECG ou PPI ótico do *Polar Verity Sense* numa linha de base ótica separada, com extensão automática perante artefactos de movimento) e combina opcionalmente com **Sono e bem-estar matinal** (duração e qualidade do sono, energia, sensação muscular e etiquetas).
  - Em **Tendência de prontidão VFC** comparas a tua média móvel de 7 dias com o corredor SWC de 60 dias. Opcionalmente a app importa localmente VFC noturna em repouso, FC de repouso e sono do **Android Health Connect**.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_hrv_dfa_a1.png"><img src="../img/07_hrv_dfa_a1.png" width="240" alt="Zonas VFC (DFA α1) e teste de limiar" /></a>
  <br/><sub><em>Separador VFC (DFA α1) em Perfil e zonas com barra de 3 zonas e teste guiado</em></sub>
</td>
</tr>
</table>

---

[Capítulo anterior: Trajetos favoritos](06-automatic-route-clustering.md) | [Capítulo seguinte: Análise pós-treino e Períodos](08-workout-aftermath-periods.md) | [Voltar ao índice](index.md)
