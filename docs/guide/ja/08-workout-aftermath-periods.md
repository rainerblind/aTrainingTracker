# 第8章：ワークアウト後分析・期間 2.0＆年間統計

[Deutsch](../de/08-workout-aftermath-periods.md) | [English](../en/08-workout-aftermath-periods.md) | [Español](../es/08-workout-aftermath-periods.md) | [Français](../fr/08-workout-aftermath-periods.md) | [Italiano](../it/08-workout-aftermath-periods.md) | [日本語](../ja/08-workout-aftermath-periods.md) | [Nederlands](../nl/08-workout-aftermath-periods.md) | [Polski](../pl/08-workout-aftermath-periods.md) | [Português](../pt/08-workout-aftermath-periods.md)

<a id="workout-inspection-and-charts"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.1 詳細なワークアウト後分析、ヘッダーアクション＆レーダートラフィック

ワークアウトを終了して保存すると、設定可能なタブ（**概要**、**地図とグラフ**、**ゾーン**、およびデータに応じた *パワーカーブ* や *一時停止*）で詳細な振り返りが開きます：

- **統一されたヘッダーアクションアイコン**：右上の細い区切り線により、全体の表示設定（**`[Tune]`** – *表示とタブ（すべてのワークアウト）*）と現在のワークアウト専用アクション（**`[⇄]`** *お気に入りルートを変更*、**`[Edit]`** *このワークアウトを編集*、**`[Share]`** *このワークアウトを共有*）を明確に分けています。
- **概要と主要指標**：アクティブ／合計時間、距離、獲得標高、WP/RI/Load/VI、EF と Pw:Hr、W' バッテリー、使用装備、メモをひと目で確認できます。
- **レーダートラフィック概要（`RadarTrafficSummaryCard`）**：リアビューレーダーを使ったライドでは専用カードが表示され、追い越し車両数、交通密度（*台/km* および *台/h*）、最大接近・車両速度、高リスク追い越し、さらに V2 レーダーでは最小側方間隔、至近距離追越、大型車両比率を地図上のマーカーとともに集計します。
- **ワークアウト後 ERTS 平滑化**：*エキスパート設定 → センサーとGPS* で有効にすると、保存後に双方向の **拡張 Rauch-Tung-Striebel（ERTS）前後平滑化** が GPS 軌跡と標高プロファイルに自動適用され、位相遅れなくノイズを取り除きます。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_workout_detail.png"><img src="../img/08_workout_detail.png" width="240" alt="ヘッダーアイコンとレーダートラフィック概要付きワークアウト概要" /></a>
  <br/><sub><em>概要タブ（統一ヘッダーアイコン、主要指標、レーダートラフィック概要）</em></sub>
</td>
</tr>
</table>

---

<a id="hrv-and-swim-aftermath"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.2 DFA α1 分析＆スイム振り返り

HRV 対応ベルトまたはスイム記録を行ったワークアウトでは、専用の診断カードが表示されます：

- **3ゾーン DFA α1 グラフ（Y 軸反転）**：グラフスタック内で **DFA α1** は `[0.2 – 1.4]` の範囲に3色帯（緑／オレンジ／赤）と **反転 Y 軸** で描画され、心拍やパワーと同じように高い生理的負荷（低い α1）ほど上向きに表示されます。
- **DFA α1 散布図と閾値推定**：**DFA α1 有酸素閾値ダイナミクス** カードでは、α1 を心拍・パワー・ペースに対してプロットし、線形回帰直線と `T1`/`T2` クロスヘアを描画します。信頼度検証済みの **HRVT1 / HRVT2 推定値** と **自律神経耐久性**（序盤と終盤の DFA α1 ドリフト）も併せて確認できます。
- **スイム振り返り（`SwimmingSection`＆`SwimWorkoutAdjustCard`）**：
  - *エキスパート設定 → 水泳とプール* で *水泳* 種目と既定のプール長（`25 m`、`50 m`、`25 yd`、または *カスタム*）を有効にします。
  - プール練習後（例：*Polar Verity Sense スイムモード* からの同期）は、ワークアウト詳細内の **スイム設定** カードからプール長を切り替えたり **`+`/`-`** でラップ数を補正したりすると、総距離とスイムペースが即座に再計算されます。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_hrv_dfa_aftermath.png"><img src="../img/08_hrv_dfa_aftermath.png" width="240" alt="反転Y軸のDFA α1グラフと散布図" /></a>
  <br/><sub><em>3ゾーン DFA α1 時系列グラフ（反転 Y 軸）と有酸素閾値散布図</em></sub>
</td>
</tr>
</table>

---

<a id="periods-two-point-zero"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.3 期間 2.0：週・月・年ビュー

週単位や月単位のトレーニングサイクルと年間ボリュームを見渡すための機能です：

- **カレンダー集計**：**期間** 画面で *日*、*週*、*月*、*年* の表示をシームレスに切り替えられます。
- **週間・月間カード**：
  - 時間、距離、獲得標高の合計値と日別のミニ棒グラフを表示します。
  - その期間で最長のセッションは、ルート地図プレビューと主要数値付きで強調表示されます。
- **スポーツフィルター**：バイク、ラン、その他の種目で絞り込み、競技ごとのボリュームを個別に把握できます。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_periods_screen.png"><img src="../img/08_periods_screen.png" width="240" alt="期間 2.0 週間ビュー" /></a>
  <br/><sub><em>棒グラフとルート地図付きの週間ビュー</em></sub>
</td>
</tr>
</table>

---

<a id="yearly-activity-grid"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 8.4 年間のアクティビティグリッド

年ビューでは、**年間のアクティビティ** グリッドが1年のすべての日をひと目で可視化します：

- **スポーツ別カラーコーディング**：
  - 各マスはその日の主なスポーツに応じて色分けされます：**青** がバイク、**オレンジ** がラン、**ターコイズ** がその他のアクティビティです。
- **4段階の四分位強度レベル**：
  - 色の濃淡がその日の負荷を表します（淡いパステルから濃い発色まで）。
- **継続のモチベーション**：トレーニングの継続性を促し、休養期間や集中強化期間を直感的に振り返ることができます。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/08_yearly_activity_grid.png"><img src="../img/08_yearly_activity_grid.png" width="240" alt="年間のアクティビティグリッド" /></a>
  <br/><sub><em>種目別4段階カラーコーディングの年間グリッド</em></sub>
</td>
</tr>
</table>

---

[前の章：生理学＆トレーニングゾーン](07-physiology-training-zones.md) | [次の章：データ主権＆エクスポート](09-export-cloud-sync.md) | [目次に戻る](index.md)
