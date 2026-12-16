# Capítulo 6: Trajetos favoritos e agrupamento automático

[Deutsch](../de/06-automatic-route-clustering.md) | [English](../en/06-automatic-route-clustering.md) | [Español](../es/06-automatic-route-clustering.md) | [Français](../fr/06-automatic-route-clustering.md) | [Italiano](../it/06-automatic-route-clustering.md) | [日本語](../ja/06-automatic-route-clustering.md) | [Nederlands](../nl/06-automatic-route-clustering.md) | [Polski](../pl/06-automatic-route-clustering.md) | [Português](../pt/06-automatic-route-clustering.md)

<a id="automatic-clustering-engine"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 6.1 Motor de reconhecimento automático de percursos

A maioria dos atletas tem voltas habituais, trajetos casa-trabalho ou circuitos regulares. O **aTrainingTracker** reconhece estes padrões de forma autónoma em segundo plano:

- **Agrupamento espacial autónomo**: Após terminar um treino, um algoritmo espacial compara o traçado GPS com o teu histórico.
- **Trajetos favoritos com mapas de 175×120 dp**: Percursos repetidos são agrupados automaticamente em **Trajetos favoritos**, apresentados com **miniaturas de mapa ampliadas de 175×120 dp**, melhor tempo, distância e contagem de repetições.
- **Nomeação automática com numeração sequencial**:
  - Dá um nome a um trajeto favorito uma só vez (ex. *«bike2work Vaihingen»* ou *«Schönbuch-Hausrunde»*) e todos os treinos futuros nesse percurso herdam o mesmo nome.
  - Contadores sequenciais (ex. *«bike2work Vaihingen #46»*) e marcos celebram a tua consistência.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/06_cluster_expanded.png"><img src="../img/06_cluster_expanded.png" width="240" alt="Vista geral de Trajetos favoritos" /></a>
  <br/><sub><em>Lista de Trajetos favoritos com miniaturas 175×120 dp e melhores tempos</em></sub>
</td>
</tr>
</table>

---

<a id="cluster-map-and-history"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 6.2 Detalhes do grupo e evolução do desempenho

Toca em qualquer trajeto favorito para abrir uma análise histórica completa:

- **Evolução do desempenho (Duração vs. Ritmo)**: Compara os teus tempos e velocidades ao longo de todas as repetições desse mesmo percurso.
- **Deteção automática de pontos discrepantes**: Voltas interrompidas por compras ou furos são marcadas automaticamente como **Ponto discrepante** para não distorcerem as tuas médias.
- **Estatísticas acumuladas e sobreposição de traçados**: Consulta melhor tempo, média, distância total e desnível acumulado enquanto todos os traçados são sobrepostos no mapa.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/06_cluster_heatmap.png"><img src="../img/06_cluster_heatmap.png" width="240" alt="Detalhe do cluster e mapa de calor" /></a>
  <br/><sub><em>Curva de desempenho com pontos discrepantes e sobreposição de traçados</em></sub>
</td>
</tr>
</table>

---

[Capítulo anterior: Mapas, rotas e segmentos](05-maps-routes-climbs-segments.md) | [Capítulo seguinte: Fisiologia e zonas](07-physiology-training-zones.md) | [Voltar ao índice](index.md)
