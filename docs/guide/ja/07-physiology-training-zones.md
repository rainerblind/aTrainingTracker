# 第7章：生理学・トレーニングゾーン＆パフォーマンス分析

[Deutsch](../de/07-physiology-training-zones.md) | [English](../en/07-physiology-training-zones.md) | [Español](../es/07-physiology-training-zones.md) | [Français](../fr/07-physiology-training-zones.md) | [Italiano](../it/07-physiology-training-zones.md) | [日本語](../ja/07-physiology-training-zones.md) | [Nederlands](../nl/07-physiology-training-zones.md) | [Polski](../pl/07-physiology-training-zones.md) | [Português](../pt/07-physiology-training-zones.md)

<a id="training-zones-and-power-models"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.1 コガン 7ゾーンモデル、FTP、CP＆W'

科学的なトレーニング管理には正確な生理学的閾値が欠かせません。**フィットネスと生理学** 内の **プロフィールとゾーン** で、パワーおよび心拍ゾーンを個別に調整できます：

- **機能的作業閾値パワー（FTP）**：コガンの 7段階パワーゾーン（*Z1 回復* から *Z4 閾値*、*Z6/Z7 無酸素運動容量* まで）の基準となります。
- **クリティカルパワー（CP）＆無酸素作業容量（W'）**：
  - `CP`：持続的に維持できる有酸素パワーの上限（ワット）。
  - `W'`：CP を超えた領域で使える有限の無酸素エネルギー予備量（キロジュール kJ）。
  - **内蔵 2点法 CP & W' 推定**：2種類の全力走（オールアウト）記録を入力するだけで CP と W' を数式で正確に算出します。
- **心拍ゾーン**：安静時心拍数と最大心拍数を考慮したカルボーネン法により自動算出します。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_training_zones.png"><img src="../img/07_training_zones.png" width="240" alt="コガン 7段階パワーモデル" /></a>
  <br/><sub><em>プロフィールとゾーンでのコガンパワーゾーン設定画面</em></sub>
</td>
</tr>
</table>

---

<a id="scientific-telemetry-metrics"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.2 科学的パフォーマンス指標＆ゾーンヒストグラム

セッション中および終了後、**aTrainingTracker** は最新の運動生理学指標と高精細な分布ヒストグラムを算出します：

- **加重パワー（$\text{WP}$）**：アタック、登坂、下りなど負荷変動の大きい運動の生理的ストレスを忠実に表す加重ワット数です。
- **相対強度（$\text{RI}$）**：現在の FTP に対する WP の比率（$\text{RI} = \text{WP} / \text{FTP}$）です。
- **トレーニング負荷（$\text{Load}$）**：セッション全体の生理的負荷量を表します：
  $$\text{Load} = \frac{t \times \text{WP} \times \text{RI}}{\text{FTP} \times 3600} \times 100$$
- **Skiba 無酸素バッテリー（$W'_{\text{bal}}$）**：無酸素エネルギーの残量（kJ）と、CP 以下での走行中にどれだけ回復しているかをリアルタイムに表示します。
- **効率係数（$\text{EF}$）＆有酸素デカップリング（$\text{Pw:Hr}$）**：パワーと心拍数の比率です。$\text{Pw:Hr} > 5\%$ のドリフトは循環器系の疲労を示します。
- **パワー＆心拍ヒストグラム**：**ゾーン** タブでは *スタックバー*、*カラム*、詳細な *ヒストグラム* 表示をいつでも切り替え、各強度帯の滞在時間を正確に確認できます。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_power_distribution.png"><img src="../img/07_power_distribution.png" width="240" alt="パワーと心拍の分布" /></a>
  <br/><sub><em>ゾーンタブ内の心拍・パワーゾーンヒストグラム</em></sub>
</td>
</tr>
</table>

---

<a id="performance-management-chart"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.3 トレーニング負荷と調子（Training Load & Form）

内蔵の **トレーニング負荷と調子** は、バニスターのインパルス応答モデルに基づいて長期的なコンディション推移を可視化します：

- **フィットネス (42日)**：直近42日間の指数平滑トレーニング負荷（青線）。
- **疲労 (7日)**：直近7日間の急性疲労（ピンク線）。
- **フォーム（バランス）**：フィットネスと疲労の差（$\text{Form} = \text{Fitness} - \text{Fatigue}$、オレンジ線）。プラスの値はレースに向けた最適な仕上がりを示します。
- **急性慢性負荷比（ACWR）**＆**7日間増加率**：オーバートレーニングを防ぎ、目標大会に向けたテーパリングを的確に導きます。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_telemetry_charts.png"><img src="../img/07_telemetry_charts.png" width="240" alt="トレーニング負荷と調子" /></a>
  <br/><sub><em>フィットネス・疲労・フォームの推移曲線</em></sub>
</td>
</tr>
</table>

---

<a id="hrv-dfa-a1-readiness"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 7.4 HRV、ライブ DFA α1＆朝のコンディション

バージョン 5.0.0 より、**aTrainingTracker** は有酸素閾値のコントロールと日々の回復診断のための本格的な心拍変動（HRV）スイートを搭載しました：

- **拍動ごとの RR 間隔ストリーミング**：内部平滑化のない心電チェストストラップ（例：*Polar H10*、*Polar H9*、*Garmin HRM-Dual / Pro / Pro Plus*）の使用を推奨します。ファームウェア側で平滑化を行うセンサーは自動判別して警告を表示します。
- **ライブコックピットタイル（`DFA α1`、`rMSSD`、`SDNN`、`Art. %`）**：
  - **DFA α1** は 2分間の移動ウィンドウ（5秒ごとに更新）、**rMSSD** は 60秒間で算出されます。
  - **3ゾーンバー** で自律神経負荷を即座に把握できます：**有酸素ベース > 0.75**（緑・ゾーン2）、**閾値移行 0.50–0.75**（オレンジ・ゾーン3）、**高強度 / 無酸素 < 0.50**（赤・ゾーン4）。
  - 設定可能なアーティファクト閾値（デフォルト `5.0 %`、`3.0 %–5.0 %` で調整可）がノイズの多い区間を自動除外します。
- **HRV (DFA α1) タブ＆ガイド付き閾値テスト**：
  - **プロフィールとゾーン → HRV (DFA α1)** タブで個人の閾値 `T1`（デフォルト `0.75`）と `T2`（`0.50`）やゲージ表示を調整できます。
  - **ガイド付き閾値テストを開始** をタップすると、バイク（ワット）またはラン（ペース）向けの **漸進的ステップテスト**（3分または4分ステージ）や **連続ランプテスト**（MRT 補正付き）を実行できます。DFA α1 が 60秒間 `0.45` 未満に留まると、限界まで追い込むことなく `HRVT1` と `HRVT2` を特定します。
- **朝の HRV チェック＆Health Connect**：
  - 起床直後に安静状態で 60秒または 120秒計測し（ECG ベルトまたは独立した光学ベースラインに保存される *Polar Verity Sense* 光学 PPI、体動ノイズ時は自動延長）、必要に応じて **朝の睡眠とウェルネス**（睡眠時間・質、活力、筋肉の張り、コンテキストタグ）を記録します。
  - **HRV回復トレンド** で 7日間移動平均と 60日間 SWC ベースライン帯を比較でき、オプションで **Android Health Connect** から夜間の安静時 HRV・安静時心拍・睡眠データをローカルインポートできます。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/07_hrv_dfa_a1.png"><img src="../img/07_hrv_dfa_a1.png" width="240" alt="HRV (DFA α1) ゾーンと閾値テスト" /></a>
  <br/><sub><em>プロフィールとゾーン内の HRV (DFA α1) タブ（3ゾーンバーとガイドテスト）</em></sub>
</td>
</tr>
</table>

---

[前の章：お気に入りルート](06-automatic-route-clustering.md) | [次の章：ワークアウト後分析＆期間](08-workout-aftermath-periods.md) | [目次に戻る](index.md)
