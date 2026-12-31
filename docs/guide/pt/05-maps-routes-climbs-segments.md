# Capítulo 5: Mapas, rotas GPX, perfis de altitude e Strava Live Segments

[Deutsch](../de/05-maps-routes-climbs-segments.md) | [English](../en/05-maps-routes-climbs-segments.md) | [Español](../es/05-maps-routes-climbs-segments.md) | [Français](../fr/05-maps-routes-climbs-segments.md) | [Italiano](../it/05-maps-routes-climbs-segments.md) | [日本語](../ja/05-maps-routes-climbs-segments.md) | [Nederlands](../nl/05-maps-routes-climbs-segments.md) | [Polski](../pl/05-maps-routes-climbs-segments.md) | [Português](../pt/05-maps-routes-climbs-segments.md)

<a id="gpx-import-and-map-navigation"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 5.1 Mapas OpenStreetMap offline, Google Maps e navegação GPX

Segue percursos planeados no **Google Maps** ou totalmente sem rede móvel com mapas vetoriais regionais **OpenStreetMap offline**:

- **OpenStreetMap offline e estilos por modalidade**:
  - Transfere pacotes regionais `.map` com **relevo sombreado topográfico (DEM)** diretamente na app para navegação 100% offline na serra.
  - **Ciclismo e gravel (*Cycling & Gravel*)**: Destaca ciclovias, piso asfaltado face a estradões de terra e curvas de nível.
  - **Corrida e trilhos (*Running & Trails*)**: Realça caminhos pedonais, trilhos florestais e singletracks, permitindo alternar a qualquer momento para o Google Maps (Mapa, Terreno ou Satélite).

- **Importação simples de rotas**:
  - Carrega ficheiros `.gpx` diretamente das Transferências, aplicações de mensagens ou portais (Komoot, Strava, RideWithGPS) para **Rotas**.
  - Seleciona qualquer rota importada como percurso ativo para a sessão.
- **Modo seguir rota (*Follow Track*) e navegação**:
  - O traçado planeado surge sobre o mapa enquanto a tua posição GPS fica centrada com seta de rumo.
  - **Indicações de mudança de direção**: Apresenta com antecedência as próximas viragens.
  - **Aviso fora de rota (*Tolerância de desvio de rota*)**: Se saíres do traçado, uma seta direcional guia-te de volta à rota.
  - **Regresso seguro**: Funções como *«Voltar ao início»* ou **Levar para casa** orientam-te em qualquer momento.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/05_map_cockpit.png"><img src="../img/05_map_cockpit.png" width="240" alt="Cockpit de mapa e navegação" /></a>
  <br/><sub><em>Cockpit de mapa ativo com traçado, perfil de altitude e campainha</em></sub>
</td>
</tr>
</table>

---

<a id="interactive-climb-elevation-profile"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 5.2 Perfil de altitude interativo e categorias de subida

Ao longo da rota escolhida, o **aTrainingTracker** analisa antecipadamente o relevo do terreno:

- **Perfil altimétrico dinâmico**: Visualiza subidas e descidas previstas ao longo da distância restante.
- **Código de cores por inclinação**: Troços planos surgem a verde suave, inclinações moderadas a amarelo e rampas íngremes a laranja e vermelho vivo.
- **Categorias oficiais de montanha**: Nos segmentos Strava sincronizados, as categorias oficiais de ciclismo (*CAT 4*, *CAT 3*, *CAT 2*, *CAT 1*, *HC*) são importadas e marcadas no perfil.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/05_gpx_routes.png"><img src="../img/05_gpx_routes.png" width="240" alt="Rotas GPX e perfis de altitude" /></a>
  <br/><sub><em>Lista de rotas com perfil de altitude colorido por inclinação</em></sub>
</td>
</tr>
</table>

---

<a id="strava-live-segments"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 5.3 Strava Live Segments em tempo real

Compete em direto contra os teus recordes pessoais e rivais locais durante a volta:

- **Alerta automático de aproximação**: Ao aproximares-te de um segmento favorito do Strava, o **aTrainingTracker** abre automaticamente em baixo o cartão Live Segment (*«Aproximando-se»*).
- **Comparação ao vivo**: Acompanha segundo a segundo e metro a metro a tua vantagem ou desvantagem face ao recorde pessoal (*PR*), ao melhor tempo (*KOM/QOM*) ou ao teu objetivo.
- **Perfil do segmento**: Uma barra interativa mostra a distância restante e a inclinação até à meta do segmento.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/05_live_segments.png"><img src="../img/05_live_segments.png" width="240" alt="Strava Live Segments" /></a>
  <br/><sub><em>Pré-visualização Live Segment com contagem decrescente e altimetria</em></sub>
</td>
</tr>
</table>

---

[Capítulo anterior: Cockpit ao vivo e separadores](04-live-cockpit-tabs.md) | [Capítulo seguinte: Trajetos favoritos e agrupamento](06-automatic-route-clustering.md) | [Voltar ao índice](index.md)
