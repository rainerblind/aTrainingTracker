# Capítulo 1: Início rápido e primeiro treino

[Deutsch](../de/01-quick-start.md) | [English](../en/01-quick-start.md) | [Español](../es/01-quick-start.md) | [Français](../fr/01-quick-start.md) | [Italiano](../it/01-quick-start.md) | [日本語](../ja/01-quick-start.md) | [Nederlands](../nl/01-quick-start.md) | [Polski](../pl/01-quick-start.md) | [Português](../pt/01-quick-start.md)

<a id="quick-start-overview"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.1 O separador Iniciar e seleção de desporto

Quando abres o **aTrainingTracker**, começas logo no separador **Iniciar** — pronto para arrancar de imediato só com o telemóvel ou ligar sensores externos desde os primeiros treinos até à maratona ou ao Ironman:

- **Barra de estado dos sensores (no topo)**: Mostra num instante quais as fontes internas e externas ativas (tempo de treino, GPS, altitude, armazenamento e — assim que ligados — velocidade, cadência, frequência cardíaca e potência).
- **Locais favoritos**: Se iniciares um treino num ponto de referência guardado (ex. *«Casa detetada»*), a app calibra automaticamente o altímetro barométrico para a altitude exata memorizada.
- **Procurar sensores (`Pesquisar`)**: Sempre que tenhas sensores ANT+ ou Bluetooth LE emparelhados, a app procura-os automaticamente ao abrir. Com **Pesquisar** podes iniciar uma nova procura a qualquer momento.
- **Iniciar treino**: Um toque no grande botão azul **Play** inicia a gravação do teu treino.
  - *Fluxo de permissões:* Na primeira abertura, a app pede passo a passo as permissões necessárias: **Localização** (para traçados GPS), **Notificações** (para o estado contínuo), **Dispositivos próximos / Bluetooth** (se usares sensores BLE), **Localização em segundo plano («Permitir sempre»)** e a exceção da **Otimização de bateria** para o Android não interromper voltas longas com o ecrã desligado.
- **Modalidades (`Corrida`, `Bike`, `Outro`)**: Enquanto apenas o GPS ou uma banda cardíaca estiverem ativos, o desporto fica em *Outro*. Assim que um sensor de ciclismo (velocidade, cadência ou potência) se liga, a app muda automaticamente para **Bike**; com um sensor de corrida muda para **Corrida**. Também podes tocar manualmente em qualquer desporto quando quiseres.
- **Selecionar rota (em baixo)**: Carrega opcionalmente um percurso GPX dos teus ficheiros ou histórico para navegar com mapa e perfil de altitude.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_control_tracking.png"><img src="../img/01_control_tracking.png" width="240" alt="Separador Iniciar e seleção de desporto" /></a>
  <br/><sub><em>O separador Iniciar antes do começo do treino</em></sub>
</td>
</tr>
</table>

---

<a id="live-cockpit-overview"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.2 Cockpit ao vivo e início rápido

Desliza para a esquerda (ou toca em **Padrão**, **Potência**, **Mapa** ou **Voltas** na barra superior) para entrares nas vistas de telemetria ao vivo:

- **Blocos limpos com gráficos em tempo real**: Mostra duração ativa, distância, hora atual, velocidade, cadência, frequência cardíaca e potência — cada um com mini-gráfico de 5 minutos (*sparkline*) e barra de zona colorida.
- **Início direto a partir do cockpit**: Se entrares no cockpit antes de iniciar a gravação, aparece no topo uma faixa compacta **Não iniciado** com botão direto **Iniciar**, para não precisares de voltar ao separador *Iniciar*.
- **Sobreposição de radar, luz traseira e buzina**: Uma faixa lateral opcional mostra os veículos em aproximação. Em baixo tens sempre à mão o **botão rápido da luz traseira do radar** (com radar compatível ligado) e o botão laranja da **buzina** (toque curto para um toque único; mantém premido para tocar continuamente).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_cockpit_standard.png"><img src="../img/01_cockpit_standard.png" width="240" alt="Cockpit ao vivo Padrão" /></a>
  <br/><sub><em>Cockpit ativo com barras de zona, sparklines, radar e campainha</em></sub>
</td>
</tr>
</table>

---

<a id="starting-and-pausing-workouts"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 1.3 Pausa automática, pausa manual e paragem

Durante o percurso, o **aTrainingTracker** trata automaticamente de semáforos e paragens:

- **Pausa automática (`Pausa automática`)**: Assim que paras e a velocidade desce abaixo do limiar configurado, a app ativa a **Pausa automática** e suspende o tempo ativo. Surge uma faixa amarela no cockpit — se quiseres continuar a gravar parado, toca em **Retomar agora**.
- **Pausar manualmente**: Para interromperes o registo por tua iniciativa, muda para o primeiro separador à esquerda (chamado **Seguimento** durante o treino) e toca no ícone grande de **Pausa**.
- **Retomar ou parar (`Parar`)**: Em pausa, o primeiro separador chama-se **Pausa** e mostra dois grandes botões lado a lado:
  - **Retomar (Play)**: Retoma a gravação do treino.
  - **Parar (Quadrado)**: Termina a sessão, guarda imediatamente o treino na base SQLite local e inicia a exportação automática configurada.
- **Estado dos sensores e segmentos ao vivo**: Mesmo em pausa, o separador *Pausa* mostra num relance os sensores ligados e a altitude calibrada; na estrada, os Strava Live Segments também surgem automaticamente na base do cockpit (ver Capítulo 5.3).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/01_auto_paused.png"><img src="../img/01_auto_paused.png" width="240" alt="Pausa automática e segmento ao vivo" /></a>
  <br/><sub><em>Faixa de Pausa automática e pré-visualização de segmento ao vivo</em></sub>
</td>
</tr>
</table>

---

[Capítulo seguinte: Sensores e hardware](02-sensors-dual-protocol.md) | [Voltar ao índice](index.md)
