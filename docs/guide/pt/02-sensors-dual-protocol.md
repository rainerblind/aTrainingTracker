# Capítulo 2: Sensores, dispositivos e hardware de protocolo duplo (BLE e ANT+)

[Deutsch](../de/02-sensors-dual-protocol.md) | [English](../en/02-sensors-dual-protocol.md) | [Español](../es/02-sensors-dual-protocol.md) | [Français](../fr/02-sensors-dual-protocol.md) | [Italiano](../it/02-sensors-dual-protocol.md) | [日本語](../ja/02-sensors-dual-protocol.md) | [Nederlands](../nl/02-sensors-dual-protocol.md) | [Polski](../pl/02-sensors-dual-protocol.md) | [Português](../pt/02-sensors-dual-protocol.md)

<a id="sensor-pairing-bluetooth-ant"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.1 Emparelhamento Bluetooth LE e ANT+

O **aTrainingTracker** possui um motor multiprotocolo versátil para ligar em simultâneo sensores Bluetooth Low Energy (BLE) e ANT+ nativos:

- **Perfis suportados**:
  - Bandas peitorais e sensores óticos cardíacos (BLE Heart Rate e ANT+ HRM, incluindo intervalos RR batimento a batimento para VFC / DFA α1)
  - Medidores de potência de ciclismo (BLE Cycling Power e ANT+ PWR, incluindo equilíbrio esquerda/direita)
  - Sensores de cadência e velocidade (BLE CSC e ANT+ BSC)
  - Radares traseiros de bicicleta e luzes inteligentes (BLE V1/V2 e ANT+ `0x28`/`0x23`)
  - Dinâmica de corrida e sensores de passada (BLE RSC e ANT+ Stride), sensores de temperatura e sensores BLE iTPMS de pressão dos pneus
- **Procura e gestão**:
  Abre **Todos os sensores** no menu lateral (separadores *Conectados* / *Emparelhados* / *Conhecidos*). A app procura automaticamente transmissores ativos ao alcance e volta a tentar ligar sensores perdidos quando necessário. Com o seletor ligas ou desligas cada sensor facilmente, e com o botão `+` emparelhas novos dispositivos.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_sensor_pairing.png"><img src="../img/02_sensor_pairing.png" width="240" alt="Emparelhamento e vista geral de sensores" /></a>
  <br/><sub><em>Lista de todos os sensores conhecidos e emparelhados</em></sub>
</td>
</tr>
</table>

---

<a id="barometric-altitude-calibration"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.2 Sensores do smartphone, calibração barométrica e Open-Meteo DEM

A altitude apenas por GPS sofre desvios atmosféricos e geométricos ($\pm 15\text{--}30\text{ m}$). Se o teu smartphone incluir barómetro, o **aTrainingTracker** combina este sensor de pressão de alta precisão com modelos topográficos de elevação:

- **Locais favoritos**: Define pontos de referência fixos (como a tua casa ou o início da tua volta habitual) com altitude real conhecida. Na lista surgem com **miniaturas de mapa ampliadas de 175×120 dp**. Ao iniciares um treino aí, a app calibra o altímetro barométrico de forma absoluta e sem deriva inicial.
- **Calibração manual**: A qualquer momento podes abrir o painel **Calibrar altitude** no menu ou no ícone de altitude, introduzir a altitude de referência e guardar o ponto como local favorito.
- **Open-Meteo DEM e fontes de reserva**: Além de barómetro, GPS e Google Fused Location, a fonte *Altitude topográfica (DEM)* cruza a tua posição com modelos digitais de elevação guardados localmente nas rotas ou obtidos online via **Open-Meteo**.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_altitude_calibration.png"><img src="../img/02_altitude_calibration.png" width="240" alt="Calibração barométrica de altitude" /></a>
  <br/><sub><em>Diálogo de calibração manual e por local de referência</em></sub>
</td>
</tr>
</table>

---

<a id="priority-and-failover"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.3 Prioridade de sensores, redundância (failover) e bateria

Quando existem vários sensores para a mesma métrica (ex. potência via BLE e ANT+, ou velocidade por sensor de roda vs. GPS):

1. **Sensor físico supera o GPS**: A leitura direta de rotação na roda tem sempre prioridade sobre a velocidade por satélite (crucial em túneis e florestas densas), com autocalibração contínua da circunferência da roda via GNSS.
2. **Failover sem interrupções**: Se um sinal falhar temporariamente, o protocolo alternativo, o **ATT-Fused** ou o GPS interno assumem de imediato sem deixar falhas no registo.
3. **Lista de protocolo duplo e bateria**: Em **Todos os sensores** identificas de imediato sensores BLE (ícones azuis, ex. *Assioma Duo*, *Garmin Varia RTL515*, *Polar H10*), sensores ANT+ nativos (ícones pretos, ex. *Magene S3+*) e fontes internas/fundidas (*ATT-Fused*), com percentagem de bateria e último contacto.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_dual_protocol.png"><img src="../img/02_dual_protocol.png" width="240" alt="Lista de sensores de protocolo duplo e bateria" /></a>
  <br/><sub><em>Sensores BLE e ANT+, ATT-Fused, radar e estado da bateria</em></sub>
</td>
</tr>
</table>

---

<a id="cycling-radar-and-tail-light"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.4 Radar traseiro de bicicleta e luz inteligente (BLE V1/V2 e ANT+)

A partir da versão 5.0.0, o **aTrainingTracker** integra suporte completo para radares traseiros de ciclismo e luzes inteligentes (ex. Garmin Varia, Magene, Bryton, Wahoo):

- **Ligação em protocolo duplo**: Liga radares tanto por **Bluetooth LE** (telemetria V1 e 2D **V2** com dimensão do veículo e afastamento lateral, incluindo aviso direto de emparelhamento Bluetooth se um radar V2 estiver em modo V1) como nativamente por **ANT+** (perfil Bike Radar `0x28` e luz `0x23`).
- **Sobreposição visual do radar (`RadarEdgeOverlay`)**:
  - **Barra compacta**: Faixa fina na borda esquerda ou direita do ecrã com pontos coloridos por nível de ameaça.
  - **Smart Overlay**: Mostra veículos na borda em radares 1D e faixas 2D completas em radares V2 — selecionável como **Crachá compacto** ou **Vista superior** com silhuetas (veículo ligeiro, carro, camião/autocarro), distância e velocidade de aproximação.
  - **Exibição sem perigo**: Configurável entre *Barra fina*, *Apenas distintivo* ou *Ocultar autom. (3s)*.
- **Alertas sonoros, táteis e silenciamento rápido**:
  - Modos de alerta configuráveis (*Todos*, *Aproximação*, *Apenas rápidos ≥ 30 km/h*, *Silenciado*), **Áudio estéreo espacial 3D** opcional em auscultadores (circulação à direita/esquerda, sinal subtil de mudança de faixa, tom adaptável à velocidade), amplificação do altifalante e vibração tátil.
  - **Silenciar áudio do radar**: No menu rápido podes silenciar os avisos por *15 min*, *30 min*, *Apenas ameaça alta* ou *Silenciar pelo resto do pedal*. A **Sincronização de áudio em modo pelotão** e o **Filtro inteligente de tráfego urbano** evitam avisos repetidos em pelotão ou trânsito lento.
- **Controlo de luz traseira e luz de travão**:
  - Abre **Luz traseira do radar** para escolher entre *Manual*, *Modo fixo* (liga/desliga automaticamente com o treino) e *Automático* (adapta-se à luz natural, túneis, crepúsculo e tráfego), além dos modos *Desligado (Apenas radar)*, *Contínuo*, *Pelotão*, *Flash diurno* e *Flash noturno*.
  - **Modo StVZO**: Oculta automaticamente modos intermitentes em luzes compatíveis com StVZO.
  - **Luz de travão por desaceleração**: Aumenta o brilho da luz traseira durante 2,0 s em travagens fortes detetadas pela IMU/GPS do telemóvel (ignorado automaticamente em radares com sensor de travão próprio como o RearVue 820).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_radar_light_sheet.png"><img src="../img/02_radar_light_sheet.png" width="240" alt="Smart Overlay do radar e controlo da luz traseira" /></a>
  <br/><sub><em>Smart Overlay 2D do radar com painel de luz traseira e silenciamento</em></sub>
</td>
</tr>
</table>

---

<a id="polar-h10-verity-ecosystem"></a>

## 2.5 Ecossistema Polar H10 e Verity Sense

Para **Polar H10** (banda peitoral de ECG) e **Polar Verity Sense** (sensor ótico de braço/natação), o **aTrainingTracker** disponibiliza integração nativa avançada (Android 13+ para memória offline e IMU em tempo real):

- **Backup em memória flash offline e preenchimento automático**: Ativa **Gravação de backup** nas definições do sensor para gravar diretamente na memória interna do sensor (FC + intervalos RR no Polar H10; FC ótica a 1 Hz no Polar Verity Sense). Após quebras BLE ou sessões de piscina sem o telemóvel por perto, a app preenche automaticamente os períodos em falta ao parar — se a sincronização imediata falhar, aparece na análise o botão **Sincronizar agora**.
- **Dinâmica de corrida e cadência IMU a 200 Hz ao vivo**: Numa única ligação Polar, o **Polar H10** transmite dados do acelerómetro peitoral a **200 Hz** para estimar cadência de corrida em tempo real e **Dinâmica de corrida** (*Oscilação vertical*, *Tempo contato solo*, *Equilíbrio de contato E/D*, *Comprimento da passada* e *Taxa vertical*) sem podómetro separado. O **Polar Verity Sense** transmite cadência em tempo real via IMU (ACC/GYRO) no modo azul.
- **Modo natação Polar Verity Sense**: Grava sessões em piscina diretamente no modo natação do Verity Sense. Após nadar, prime o botão do sensor para regressar ao LED azul e sincroniza frequência cardíaca e marcas de viragem diretamente para o teu treino (ver também Capítulo 8.2).

---

<a id="att-fused-odometry-ekf"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.6 Odometria 3D ATT-Fused e EKF barométrico

O sensor virtual 3D **ATT-Fused** unifica odometria horizontal e fusão vertical de altitude e inclinação numa única fonte configurável:

- **Fusão de posição e velocidade (EKF de 5 estados)**: Combina **posições GNSS**, **sensores de roda** ligados (com **autocalibração contínua da roda** por GNSS) e o **giroscópio 3D** do telemóvel para manter o registo contínuo em túneis, zonas urbanas densas e floresta fechada.
- **Fusão de altitude e inclinação (Filtro de Kalman vertical)**: Combina **Altitude barométrica**, **Altitude topográfica (DEM)** (cache local de rotas e Open-Meteo), **Altitude GPS** para correção de deriva a longo prazo e **acoplamento de velocidade** (bloqueio em paragem e $\mathrm{d}h = g \cdot \mathrm{d}s$), eliminando metros fantasmas quando estás parado e mantendo uma inclinação reativa.
- **Controlo fino**: Toca em **ATT-Fused** dentro de **Todos os sensores** para ativar ou desativar separadamente as secções *Fusão de posição e velocidade* e *Fusão de altitude e inclinação* ou cada entrada individual.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_att_fused_config.png"><img src="../img/02_att_fused_config.png" width="240" alt="Configuração 3D ATT-Fused" /></a>
  <br/><sub><em>Configuração do ATT-Fused (Posição, velocidade, altitude e inclinação)</em></sub>
</td>
</tr>
</table>

---

[Capítulo anterior: Início rápido](01-quick-start.md) | [Capítulo seguinte: Equipamento e matriz de sensores](03-equipment-sensor-matrix.md) | [Voltar ao índice](index.md)
