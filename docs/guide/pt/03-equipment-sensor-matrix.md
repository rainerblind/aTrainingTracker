# Capítulo 3: Equipamento e matriz de sensores

[Deutsch](../de/03-equipment-sensor-matrix.md) | [English](../en/03-equipment-sensor-matrix.md) | [Español](../es/03-equipment-sensor-matrix.md) | [Français](../fr/03-equipment-sensor-matrix.md) | [Italiano](../it/03-equipment-sensor-matrix.md) | [日本語](../ja/03-equipment-sensor-matrix.md) | [Nederlands](../nl/03-equipment-sensor-matrix.md) | [Polski](../pl/03-equipment-sensor-matrix.md) | [Português](../pt/03-equipment-sensor-matrix.md)

<a id="equipment-management"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 3.1 Gestão de bicicletas e sapatilhas de corrida

Para atletas com várias bicicletas (estrada, gravel, BTT, contrarrelógio) ou vários pares de sapatilhas, o **aTrainingTracker** disponibiliza gestão centralizada em **Equipamento** (*Bicicletas e calçado*):

- **Bicicletas (*Bikes*)**: Regista cada bicicleta com nome próprio, modalidades associadas (ex. *Bike*, *MTB*, *Time Trial*), ID de equipamento Strava opcional e os sensores vinculados.
- **Sapatilhas de corrida (*Sapatilhas*)**: Gere todo o teu calçado de treino por modelo e modalidade.
- **Histórico completo**: A app acumula automaticamente distância total, tempo ativo, ganho de altitude, número de treinos e datas da primeira e última utilização.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/03_equipment_bikes.png"><img src="../img/03_equipment_bikes.png" width="240" alt="Gestão de bicicletas na garagem" /></a>
  <br/><sub><em>Resumo de bicicletas com quilometragem e horas acumuladas</em></sub>
</td>
</tr>
</table>

---

<a id="sensor-to-gear-matrix"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 3.2 A matriz de sensores e equipamento

Se tens medidores de potência ou sensores de velocidade dedicados em bicicletas diferentes, não precisas de reconfigurar nada manualmente antes de sair:

- **Deteção automática**: Associa sensores específicos a uma bicicleta ou par de sapatilhas (nos detalhes do sensor ou diretamente na **Matriz de sensores**). Assim que o **aTrainingTracker** recebe sinal desse sensor, seleciona automaticamente o equipamento correto.
- **Sem registos errados**: Evita que quilómetros de uma volta de BTT sejam somados por engano à bicicleta de estrada ou às sapatilhas de competição.
- **Sincronização Strava**: No carregamento automático, a atividade fica associada diretamente ao equipamento certo no Strava.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/03_equipment_shoes.png"><img src="../img/03_equipment_shoes.png" width="240" alt="Sapatilhas e associação de desportos" /></a>
  <br/><sub><em>Gestão de calçado e atribuição de modalidades</em></sub>
</td>
</tr>
</table>

---

<a id="wheel-sensors-guidance"></a>

## 3.3 Porquê usar 1 ou 2 sensores de roda além do GPS?

Os smartphones modernos oferecem posicionamento GPS, mas o sinal de satélite sofre atrasos de filtragem, atenuação sob árvores e reflexões multicaminho. Ligar sensores físicos de velocidade na roda (via ANT+ ou Bluetooth LE) traz vantagens claras:

- **1 sensor de roda + GPS**:
  - **Velocidade sem atraso**: Resposta instantânea em arranques e sprints sem atraso de suavização GPS.
  - **Navegação estimada (Dead Reckoning)**: Medição exata de velocidade e distância sob arvoredo cerrado, em túneis, ruas estreitas e descidas sinuosas.
  - **Inclinação ao vivo precisa (%)**: Combinar a velocidade instantânea da roda com a variação barométrica garante um valor de inclinação estável e reativo.
- **2 sensores de roda (dianteira + traseira) + GPS**:
  - **Monitorização indireta da pressão dos pneus (iTPMS)**: Quando a pressão baixa, o raio efetivo diminui e essa roda roda relativamente mais depressa. Comparando as rotações relativas entre a roda dianteira e a traseira numa janela de 150–250 m, a app deteta furos lentos cedo (distinguindo roda dianteira vs. traseira).
  - **Calibração independente da circunferência**: O GPS calibra automaticamente ambas as rodas em separado sob carga real.
  - **Fusão odométrica multissensor**: A redundância mantém a distância contínua mesmo perante quebras momentâneas de pilha ou ligação num sensor.
- **Crachás de posição na matriz**: Na Matriz de sensores, os sensores de roda mostram um crachá compacto (**D** para Roda dianteira, **T** para Roda traseira). Ao tocar na célula podes reatribuir ou desvincular; proteções internas impedem duplicar a mesma posição na mesma bicicleta.

---

[Capítulo anterior: Sensores e hardware](02-sensors-dual-protocol.md) | [Capítulo seguinte: Cockpit ao vivo e separadores](04-live-cockpit-tabs.md) | [Voltar ao índice](index.md)
