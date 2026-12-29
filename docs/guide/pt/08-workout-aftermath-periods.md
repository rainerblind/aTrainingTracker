# Capítulo 8: Análise pós-treino, Períodos 2.0 e estatísticas anuais

[Deutsch](../de/08-workout-aftermath-periods.md) | [English](../en/08-workout-aftermath-periods.md) | [Español](../es/08-workout-aftermath-periods.md) | [Français](../fr/08-workout-aftermath-periods.md) | [Italiano](../it/08-workout-aftermath-periods.md) | [日本語](../ja/08-workout-aftermath-periods.md) | [Nederlands](../nl/08-workout-aftermath-periods.md) | [Polski](../pl/08-workout-aftermath-periods.md) | [Português](../pt/08-workout-aftermath-periods.md)

<a id="workout-inspection-and-charts"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.1 Análise pós-treino detalhada, ações do cabeçalho e tráfego do radar

Após terminar e guardar um treino, abre-se a análise completa organizada em separadores configuráveis (**Visão geral**, **Mapa e gráficos**, **Zonas**, além de *Curva de potência* e *Pausas* quando disponíveis):

- **Ícones de ação unificados no cabeçalho**: No topo direito, uma linha divisória separa a configuração global de visualização (**`[Tune]`** – *Exibição e abas (todos os treinos)*) das ações do treino atual (**`[⇄]`** *Alterar rota favorita*, **`[Edit]`** *Editar este treino*, **`[Share]`** *Partilhar este treino*).
- **Visão geral e métricas principais**: Tempo ativo/total, distância, desnível, WP/RI/Load/VI, EF e Pw:Hr, bateria W', equipamento e notas num relance.
- **Resumo de tráfego do radar (`RadarTrafficSummaryCard`)**: Em voltas com radar traseiro, um cartão dedicado resume veículos que ultrapassaram, densidade (*veíc/km* e *veíc/h*), velocidades máximas e de aproximação, ultrapassagens de alto risco e (em radares V2) afastamento mínimo, ultrapassagens próximas e proporção de veículos pesados — com marcadores no mapa.
- **Suavização ERTS pós-treino**: Ativada em *Configurações de especialista → Sensores e GPS*, aplica automaticamente após guardar uma suavização bidirecional **Extended Rauch-Tung-Striebel (ERTS)** à trajetória GPS e ao perfil altimétrico para eliminar ruído sem desfasamento.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_workout_detail.png"><img src="../img/08_workout_detail.png" width="240" alt="Visão geral do treino com ícones e resumo de tráfego do radar" /></a>
  <br/><sub><em>Separador Visão geral com ações do cabeçalho, métricas e Resumo de tráfego do radar</em></sub>
</td>
</tr>
</table>

---

<a id="hrv-and-swim-aftermath"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.2 Análise DFA α1 e retrospetiva de natação

Para treinos gravados com banda HRV ou em natação, o **aTrainingTracker** disponibiliza cartões analíticos especializados:

- **Gráfico DFA α1 de 3 zonas (eixo Y invertido)**: Na pilha de gráficos, **DFA α1** é apresentado em `[0,2 – 1,4]` com faixas coloridas (verde/laranja/vermelho) e **eixo Y invertido**, fazendo com que maior esforço (α1 mais baixo) suba visualmente tal como a frequência cardíaca e a potência.
- **Gráfico de dispersão DFA α1 e limiares**: O cartão **Dinâmica de limiares aeróbios DFA α1** cruza α1 com frequência cardíaca, potência ou ritmo com regressão linear e linhas `T1`/`T2`, complementado por estimativas **HRVT1 / HRVT2** validadas e **Durabilidade autonômica** (deriva de DFA α1 entre o início e o fim).
- **Retrospetiva de natação (`SwimmingSection` e `SwimWorkoutAdjustCard`)**:
  - Ativa a modalidade *Natação* e o comprimento padrão da piscina (`25 m`, `50 m`, `25 yd` ou *Personalizado*) em *Configurações de especialista → Natação e piscina*.
  - Após um treino em piscina (ex. sincronizado a partir do *Polar Verity Sense*), usa o cartão **Configurações de natação** nos detalhes do treino para mudar o comprimento da piscina ou ajustar o número de piscinas com **`+`/`-`** — distância total e ritmo são recalculados de imediato.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_hrv_dfa_aftermath.png"><img src="../img/08_hrv_dfa_aftermath.png" width="240" alt="Gráfico DFA α1 com eixo Y invertido e dispersão" /></a>
  <br/><sub><em>Série temporal DFA α1 de 3 zonas (eixo Y invertido) e gráfico de dispersão</em></sub>
</td>
</tr>
</table>

---

<a id="periods-two-point-zero"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.3 Períodos 2.0: vistas de semanas, meses e anos

Para acompanhar ciclos de treino e volume sazonal ao longo das semanas e meses:

- **Agregação de calendário**: Alterna facilmente entre *Dias*, *Semanas*, *Meses* e *Anos* em **Períodos**.
- **Cartões semanais e mensais**:
  - Apresentam totais de duração, distância e ganho de altitude com barras diárias.
  - O treino mais longo do período é destacado com pré-visualização do mapa e métricas principais.
- **Filtro por modalidade**: Filtra por ciclismo, corrida ou outros desportos para isolar volumes específicos.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_periods_screen.png"><img src="../img/08_periods_screen.png" width="240" alt="Vista semanal Períodos 2.0" /></a>
  <br/><sub><em>Vista semanal com gráfico de barras e mapa do percurso</em></sub>
</td>
</tr>
</table>

---

<a id="yearly-activity-grid"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.4 Grelha anual de atividade (*Atividade anual*)

Na vista anual, a grelha **Atividade anual** apresenta cada dia do ano civil num único olhar:

- **Código de cores por modalidade**:
  - Cada quadrado é colorido consoante o desporto principal do dia: **Azul** para ciclismo, **Laranja** para corrida e **Turquesa** para outras atividades.
- **4 níveis de intensidade por quartis**:
  - A saturação da cor reflete a carga diária (de pastel suave a tom intenso).
- **Motivação contínua**: Incentiva a consistência e torna imediatamente visíveis períodos de carga e fases de descanso.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_yearly_activity_grid.png"><img src="../img/08_yearly_activity_grid.png" width="240" alt="Grelha anual de atividade" /></a>
  <br/><sub><em>Grelha anual com código de cores de 4 níveis por modalidade</em></sub>
</td>
</tr>
</table>

---

[Capítulo anterior: Fisiologia e zonas](07-physiology-training-zones.md) | [Capítulo seguinte: Soberania dos dados e exportação](09-export-cloud-sync.md) | [Voltar ao índice](index.md)
