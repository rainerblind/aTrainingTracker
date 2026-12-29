# 第6章：お気に入りルート＆自動クラスタリング

[Deutsch](../de/06-automatic-route-clustering.md) | [English](../en/06-automatic-route-clustering.md) | [Español](../es/06-automatic-route-clustering.md) | [Français](../fr/06-automatic-route-clustering.md) | [Italiano](../it/06-automatic-route-clustering.md) | [日本語](../ja/06-automatic-route-clustering.md) | [Nederlands](../nl/06-automatic-route-clustering.md) | [Polski](../pl/06-automatic-route-clustering.md) | [Português](../pt/06-automatic-route-clustering.md)

<a id="automatic-clustering-engine"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 6.1 自動ルート認識エンジン

多くのアスリートには決まった練習周回や通勤ルート、定番コースがあります。**aTrainingTracker** はこうした繰り返しパターンをバックグラウンドで完全に自律認識します：

- **自律空間クラスタリング**：ワークアウトを終了すると、空間マッチングアルゴリズムが今回の GPS トラックを過去の記録と比較します。
- **175×120 dp 地図付きお気に入りトラック**：繰り返し走るコースが見つかると、アプリが **お気に入りトラック** のクラスターとして自動整理し、見やすい **175×120 dp 横長地図プレビュー**、ベストタイム、距離、走行回数を一覧表示します。
- **連番付きの自動命名**：
  - お気に入りルートに一度だけ名前（例：「bike2work Vaihingen」や「Schönbuch-Hausrunde」）を付けると、今後同じコースを走ったワークアウトに同じ名前が自動付与されます。
  - 「bike2work Vaihingen #46」のような連番カウントや節目のお祝いが日々の継続を後押しします。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/06_cluster_expanded.png"><img src="../img/06_cluster_expanded.png" width="240" alt="お気に入りトラック一覧" /></a>
  <br/><sub><em>175×120 dp 地図プレビューとベストタイム付きお気に入りトラック一覧</em></sub>
</td>
</tr>
</table>

---

<a id="cluster-map-and-history"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 6.2 クラスター詳細とパフォーマンス推移

お気に入りトラックをタップすると、包括的な履歴分析画面が開きます：

- **パフォーマンス推移（所要時間 vs. ペース）**：同じ定番コースにおける過去の全走行タイムや速度の推移を比較できます。
- **外れ値の自動検出**：買い物立ち寄りやパンクなどで極端に時間がかかった記録は自動で **外れ値** と判定され、平均タイムの歪みを防ぎます。
- **累計統計とトラック重ね合わせ**：ベストタイム、平均タイム、累計距離、累計獲得標高を確認しながら、全走行軌跡を地図上に重ねて表示できます。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/06_cluster_heatmap.png"><img src="../img/06_cluster_heatmap.png" width="240" alt="クラスター詳細とヒートマップ" /></a>
  <br/><sub><em>外れ値表示付きのパフォーマンス推移と軌跡重ね合わせマップ</em></sub>
</td>
</tr>
</table>

---

[前の章：地図・ルート＆セグメント](05-maps-routes-climbs-segments.md) | [次の章：生理学＆トレーニングゾーン](07-physiology-training-zones.md) | [目次に戻る](index.md)
